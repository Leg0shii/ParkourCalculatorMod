package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public final class FastSimulator implements Simulator {

    private final FastMovement model;
    private final FastPlayer player = new FastPlayer();
    private Vec3dCore startPosition = Vec3dCore.ZERO;
    private Vec3dCore startVelocity = Vec3dCore.ZERO;
    private float startYaw;
    private int keys;
    private Consumer<List<BlockPatch>> patchHandler;

    public FastSimulator(FastMovement model) {
        this.model = model;
    }

    public FastPlayer player() {
        return player;
    }

    public FastMovement model() {
        return model;
    }

    public void setPatchHandler(Consumer<List<BlockPatch>> handler) {
        patchHandler = handler;
    }

    @Override
    public void setBlockPatches(List<BlockPatch> patches) {
        if (patchHandler != null) patchHandler.accept(patches);
    }

    @Override
    public void resetToStart() {
        model.reset(player, startPosition.x, startPosition.y, startPosition.z,
                startVelocity.x, startVelocity.y, startVelocity.z, startYaw);
    }

    @Override
    public void applyInput(InputRow row) {
        int k = 0;
        if (row.isKeyActive(InputRow.Key.W)) k |= FastMovement.W;
        if (row.isKeyActive(InputRow.Key.S)) k |= FastMovement.S;
        if (row.isKeyActive(InputRow.Key.A)) k |= FastMovement.A;
        if (row.isKeyActive(InputRow.Key.D)) k |= FastMovement.D;
        if (row.isKeyActive(InputRow.Key.JUMP)) k |= FastMovement.JUMP;
        if (row.isKeyActive(InputRow.Key.SNEAK)) k |= FastMovement.SNEAK;
        if (row.isKeyActive(InputRow.Key.SPRINT)) k |= FastMovement.SPRINT;
        keys = k;
        player.speed = row.getSpeedAmplifier();
        player.jumpBoost = row.getJumpBoostAmplifier();
        player.slowness = row.getSlownessAmplifier();
        Float yaw = row.getYaw();
        if (yaw != null) {
            if (row.isYawLocked()) {
                player.yaw = yaw;
            } else {
                player.yaw += yaw;
            }
        }
    }

    public void applyKeys(int mask, float yawDelta, int speed, int jumpBoost, int slowness) {
        keys = mask;
        player.speed = speed;
        player.jumpBoost = jumpBoost;
        player.slowness = slowness;
        if (yawDelta != 0f) {
            player.yaw += yawDelta;
        }
    }

    int keys() {
        return keys;
    }

    @Override
    public void tick() {
        model.tick(player, keys);
    }

    @Override
    public Vec3dCore getCurrentPosition() {
        return new Vec3dCore(player.posX, player.posY, player.posZ);
    }

    @Override
    public boolean isCurrentOnGround() {
        return player.onGround;
    }

    @Override
    public boolean isCurrentSneaking() {
        return player.sneaking;
    }

    @Override
    public boolean isCurrentSprinting() {
        return player.sprinting;
    }

    @Override
    public float getCurrentMoveForward() {
        return player.moveForward;
    }

    @Override
    public float getCurrentMoveStrafe() {
        return player.moveStrafe;
    }

    @Override
    public boolean isCurrentWallCollision() {
        return player.collidedHorizontally;
    }

    @Override
    public Vec3dCore getCurrentVelocity() {
        return new Vec3dCore(player.motionX, player.motionY, player.motionZ);
    }

    @Override
    public boolean isCurrentSoftCollision() {
        return false;
    }

    @Override
    public double getCurrentCollisionAngleDegrees() {
        return Double.NaN;
    }

    @Override
    public Medium getCurrentTickMedium() {
        int m = player.medium;
        return Medium.fromFlags((m & Movement189.MEDIUM_WEB) != 0, (m & Movement189.MEDIUM_WATER) != 0,
                (m & Movement189.MEDIUM_LAVA) != 0, (m & Movement189.MEDIUM_LADDER) != 0,
                (m & Movement189.MEDIUM_SOUL_SAND) != 0);
    }

    @Override
    public boolean isCurrentTickInWater() {
        return player.inWater;
    }

    @Override
    public float getCurrentYaw() {
        return player.yaw;
    }

    @Override
    public List<Vec3dCore> getCurrentSubtickPath() {
        return Collections.emptyList();
    }

    @Override
    public Vec3dCore getStartPosition() {
        return startPosition;
    }

    @Override
    public void setStartPosition(Vec3dCore pos) {
        startPosition = pos;
    }

    @Override
    public Vec3dCore getStartVelocity() {
        return startVelocity;
    }

    @Override
    public void setStartVelocity(Vec3dCore vel) {
        startVelocity = vel;
    }

    @Override
    public float getStartYaw() {
        return startYaw;
    }

    @Override
    public void setStartYaw(float yaw) {
        startYaw = yaw;
    }

    @Override
    public Checkpoint saveCheckpoint() {
        return new State(player.copy());
    }

    @Override
    public StartResumeState describeCheckpoint(Checkpoint checkpoint) {
        if (!(checkpoint instanceof State)) return null;
        FastPlayer p = ((State) checkpoint).player;
        StartResumeState r = new StartResumeState();
        r.onGround = p.onGround;
        r.wallContact = p.collidedHorizontally;
        r.sprinting = p.sprinting;
        r.jumpCooldown = p.jumpTicks;
        r.airSprintFactor = p.jumpMovementFactor;
        if (p.inWeb) r.stuckMultiplier = new Vec3dCore(0.25, 0.05, 0.25);
        r.sprintWindow = p.sprintToggleTimer;
        r.sprintTicksLeft = p.sprintingTicksLeft;
        if (p.prevSneak) r.heldLastTick.add(InputRow.Key.SNEAK);
        if (p.prevMoveForward > 0.0F) r.heldLastTick.add(InputRow.Key.W);
        if (p.prevMoveForward < 0.0F) r.heldLastTick.add(InputRow.Key.S);
        return r;
    }

    @Override
    public void restoreCheckpoint(Checkpoint checkpoint) {
        player.copyFrom(((State) checkpoint).player);
    }

    @Override
    public void invalidate() {
    }

    public static final class State implements Checkpoint {
        public final FastPlayer player;

        public State(FastPlayer player) {
            this.player = player;
        }
    }
}
