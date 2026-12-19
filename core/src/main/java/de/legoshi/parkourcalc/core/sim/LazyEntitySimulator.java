package de.legoshi.parkourcalc.core.sim;

import de.legoshi.parkourcalc.core.DebugFlags;
import de.legoshi.parkourcalc.core.PlaybackController;
import de.legoshi.parkourcalc.core.anglesolver.FlowVector;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Collections;
import java.util.List;

/**
 * Shared lazy-create + pending-start orchestration for Simulator impls that wrap
 * a real MC entity. pendingStart/pendingVelocity/pendingYaw hold the values set
 * before the entity exists; once createEntity runs, the entity owns them.
 */
public abstract class LazyEntitySimulator<E> implements Simulator {

    private E entity;
    private Vec3dCore pendingStart;
    private Vec3dCore pendingVelocity;
    private Float pendingYaw;
    private StartResumeState startResume;
    private int debugTickIndex;
    private List<BlockPatch> blockPatches = Collections.emptyList();
    private boolean hadActiveEffects = true;

    @Override
    public final void resetToStart() {
        resetEntity(ensureEntity(), startResume);
        debugTickIndex = 0;
        hadActiveEffects = true;
    }

    @Override
    public final void applyInput(InputRow row) {
        E e = ensureEntity();
        setInput(e, row);
        boolean rowHas = row.hasEffects();
        if (rowHas || hadActiveEffects || hasActiveEffects(e)) {
            applyTickEffects(e, row.getEffectLevels());
            hadActiveEffects = rowHas;
        }
        if (row.getYaw() != null) {
            if (row.isYawLocked()) {
                setYawAbsolute(e, row.getYaw());
            } else {
                applyYaw(e, row.getYaw());
            }
        }
        setEntityPitch(e, PlaybackController.applyPitch(getEntityPitch(e), row));
    }

    @Override
    public final void teleport(Vec3dCore pos, Vec3dCore velocity) {
        teleportEntity(ensureEntity(), pos, velocity);
    }

    @Override
    public final void setBlockPatches(List<BlockPatch> patches) {
        blockPatches = patches == null ? Collections.<BlockPatch>emptyList() : patches;
    }

    @Override
    public final void tick() {
        E e = ensureEntity();
        Runnable restore = blockPatches.isEmpty() ? null : placeBlockPatches(e, blockPatches);
        try {
            tickEntity(e);
        } finally {
            if (restore != null) restore.run();
        }
        if (DebugFlags.DUMP_TICK_STATE && DebugFlags.simTickSink != null) {
            String dump = formatDebugState(e, debugTickIndex);
            if (dump != null) {
                DebugFlags.simTickSink.add(dump);
            }
        }
        debugTickIndex++;
    }

    protected String formatDebugState(E entity, int tickIndex) {
        return null;
    }

    protected Runnable placeBlockPatches(E entity, List<BlockPatch> patches) {
        return null;
    }

    @Override
    public final Vec3dCore getCurrentPosition() {
        return getPos(ensureEntity());
    }

    @Override
    public final boolean isCurrentOnGround() {
        return isOnGround(ensureEntity());
    }

    @Override
    public final boolean isCurrentSneaking() {
        return isSneaking(ensureEntity());
    }

    @Override
    public final boolean isCurrentSprinting() {
        return isSprinting(ensureEntity());
    }

    @Override
    public final float getCurrentMoveForward() {
        return getMoveForward(ensureEntity());
    }

    @Override
    public final float getCurrentMoveStrafe() {
        return getMoveStrafe(ensureEntity());
    }

    @Override
    public final boolean isCurrentWallCollision() {
        return isWallCollision(ensureEntity());
    }

    @Override
    public final Vec3dCore getCurrentVelocity() {
        return getVelocity(ensureEntity());
    }

    @Override
    public final boolean isCurrentSoftCollision() {
        return isSoftCollision(ensureEntity());
    }

    @Override
    public final double getCurrentCollisionAngleDegrees() {
        return getCollisionAngleDegrees(ensureEntity());
    }

    @Override
    public final Medium getCurrentTickMedium() {
        return getTickMedium(ensureEntity());
    }

    @Override
    public final double getCurrentTickGroundFriction() {
        return getTickGroundFriction(ensureEntity());
    }

    @Override
    public final FlowVector getCurrentTickFlow() {
        return getTickFlow(ensureEntity());
    }

    @Override
    public final boolean isCurrentTickInWater() {
        return isTickInWater(ensureEntity());
    }

    @Override
    public final int getCurrentTickSoulsandCells() {
        return getTickSoulsandCells(ensureEntity());
    }

    @Override
    public final float getCurrentYaw() {
        return getYaw(ensureEntity());
    }

    @Override
    public final List<Vec3dCore> getCurrentSubtickPath() {
        if (entity == null) return Collections.emptyList();
        return getSubtickPath(entity);
    }

    @Override
    public final Vec3dCore getStartPosition() {
        if (entity != null) return getStart(entity);
        return pendingStart != null ? pendingStart : Vec3dCore.ZERO;
    }

    @Override
    public final void setStartPosition(Vec3dCore pos) {
        if (entity != null) {
            setStart(entity, pos);
        } else {
            pendingStart = pos;
        }
    }

    @Override
    public final Vec3dCore getStartVelocity() {
        if (entity != null) return getStartVel(entity);
        return pendingVelocity != null ? pendingVelocity : Vec3dCore.GROUND_REST_VELOCITY;
    }

    @Override
    public final void setStartVelocity(Vec3dCore vel) {
        if (entity != null) {
            setStartVel(entity, vel);
        } else {
            pendingVelocity = vel;
        }
    }

    @Override
    public final float getStartYaw() {
        if (entity != null) return getStartYawValue(entity);
        return pendingYaw != null ? pendingYaw : 0.0F;
    }

    @Override
    public final void setStartYaw(float yaw) {
        if (entity != null) {
            setStartYawValue(entity, yaw);
        } else {
            pendingYaw = yaw;
        }
    }

    @Override
    public final StartResumeState getStartResumeState() {
        return startResume;
    }

    @Override
    public final void setStartResumeState(StartResumeState resume) {
        startResume = resume;
    }

    @Override
    public final StartResumeState describeCheckpoint(Checkpoint checkpoint) {
        return checkpoint == null ? null : describeResume(checkpoint);
    }

    @Override
    public final Checkpoint saveCheckpoint() {
        return saveCheckpoint(ensureEntity());
    }

    @Override
    public final void restoreCheckpoint(Checkpoint checkpoint) {
        restoreCheckpoint(ensureEntity(), checkpoint);
        hadActiveEffects = true;
    }

    @Override
    public final void invalidate() {
        onInvalidate();
        entity = null;
        pendingStart = null;
        pendingVelocity = null;
        pendingYaw = null;
        startResume = null;
        hadActiveEffects = true;
    }

    protected void onInvalidate() {
    }

    private E ensureEntity() {
        if (entity != null && isEntityStale(entity)) {
            pendingStart = getStart(entity);
            pendingVelocity = getStartVel(entity);
            pendingYaw = getStartYawValue(entity);
            entity = null;
        }
        if (entity == null) {
            entity = createEntity(pendingStart, pendingVelocity, pendingYaw);
        }
        return entity;
    }

    protected boolean isEntityStale(E entity) {
        return false;
    }

    /** Any of pendingStart/pendingVelocity/pendingYaw may be null; subclass falls back to defaults. */
    protected abstract E createEntity(Vec3dCore pendingStart, Vec3dCore pendingVelocity, Float pendingYaw);

    protected abstract void resetEntity(E entity, StartResumeState resume);

    protected abstract StartResumeState describeResume(Checkpoint checkpoint);

    protected abstract void setInput(E entity, InputRow row);

    protected abstract void teleportEntity(E entity, Vec3dCore pos, Vec3dCore velocity);

    protected abstract void applyYaw(E entity, float yaw);

    protected abstract void setYawAbsolute(E entity, float yaw);

    protected float getEntityPitch(E entity) {
        return 0f;
    }

    protected void setEntityPitch(E entity, float pitch) {
    }

    protected boolean hasActiveEffects(E entity) {
        return false;
    }

    protected abstract void applyTickEffects(E entity, int[] effectLevels);

    protected abstract void tickEntity(E entity);

    protected abstract Vec3dCore getPos(E entity);

    protected abstract boolean isOnGround(E entity);

    protected abstract boolean isSneaking(E entity);

    protected abstract boolean isSprinting(E entity);

    protected abstract float getMoveForward(E entity);

    protected abstract float getMoveStrafe(E entity);

    protected abstract boolean isWallCollision(E entity);

    protected abstract Vec3dCore getVelocity(E entity);

    protected abstract boolean isSoftCollision(E entity);

    protected abstract double getCollisionAngleDegrees(E entity);

    protected abstract Medium getTickMedium(E entity);

    protected abstract double getTickGroundFriction(E entity);

    protected abstract int getTickSoulsandCells(E entity);

    protected FlowVector getTickFlow(E entity) {
        return FlowVector.NONE;
    }

    protected boolean isTickInWater(E entity) {
        return false;
    }

    protected abstract float getYaw(E entity);

    protected abstract List<Vec3dCore> getSubtickPath(E entity);

    protected abstract Vec3dCore getStart(E entity);

    protected abstract void setStart(E entity, Vec3dCore pos);

    protected abstract Vec3dCore getStartVel(E entity);

    protected abstract void setStartVel(E entity, Vec3dCore vel);

    protected abstract float getStartYawValue(E entity);

    protected abstract void setStartYawValue(E entity, float yaw);

    /** Capture all loader-specific entity state needed to resume ticking. */
    protected abstract Checkpoint saveCheckpoint(E entity);

    /** Restore a checkpoint previously taken by saveCheckpoint(E). */
    protected abstract void restoreCheckpoint(E entity, Checkpoint checkpoint);
}
