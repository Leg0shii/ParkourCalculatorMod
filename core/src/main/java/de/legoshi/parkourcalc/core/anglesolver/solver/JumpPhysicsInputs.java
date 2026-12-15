package de.legoshi.parkourcalc.core.anglesolver.solver;

import de.legoshi.parkourcalc.core.anglesolver.FlowVector;

import de.legoshi.parkourcalc.core.sim.Vec3dCore;

/** MC-free per-tick physics inputs the model's forward reads. Seeded from a selected TAS tick:
 *  startPos / startYaw / initialVelocity are that tick's resume state. The optimizer searches the
 *  per-tick facing F[] that satisfies the constraints. */
public final class JumpPhysicsInputs {

    public enum Axis { X, Y, Z }

    public Vec3dCore startPos = new Vec3dCore(0.5, 100.0, 0.5);
    public float startYaw = 0.0F;
    public Vec3dCore initialVelocity = Vec3dCore.ZERO;

    public StartBox startBox = null;

    /** Primary jump tick (first JUMP in the segment); kept for the block-solver's launch-footprint
     *  placement and as the fallback when {@link #jumpPerTick} is null. Ground/air is no longer derived
     *  from this (that comes from {@link #slipPerTick} per tick). -1 = no jump in the segment. */
    public int jumpTick = 0;

    /** Per-tick jump mask: true on a tick whose row pressed JUMP. A jump only actually fires while that
     *  tick is on the ground (see ExactJumpModel), so this supports any number of jumps per window.
     *  null = fall back to the single {@link #jumpTick}. */
    public boolean[] jumpPerTick = null;

    public int strafeSign = 1;

    public int[] strafeSignPerTick = null;

    /** Per-tick 45-strafe mask; null = no strafe. The jump tick must be false
     *  (it stays W-only so the 0.2 sprintjump boost aligns with travel). */
    public boolean[] strafePerTick = null;

    /** Speed-effect amplifier per tick (TAS value: 0 = none, 1 = Speed I, 2 = Speed II, ...). Only
     *  scales GROUND ticks. null or absent index = 0 (vanilla). */
    public int[] speedAmplifier = null;

    public int[] slownessAmplifier = null;

    /** Per-tick slipperiness factor for ground-contact ticks (0.6 normal, 0.8 slime, 0.98 ice, ...).
     *  A value &lt; 1.0 forces that tick to be a ground-contact tick at that slip; 1.0 (air) keeps the
     *  default ground/air split. null = all default. */
    public double[] slipPerTick = null;

    public SurfaceKind[] surfacePerTick = null;

    public int[] soulsandCellsPerTick = null;

    public FlowVector[] flowPerTick = null;

    public FlowVector[] endFlowPerTick = null;

    public boolean ultrawarm = false;

    public boolean[] sneakPerTick = null;

    public boolean[] dolphinsGracePerTick = null;

    public boolean[] weavingPerTick = null;

    /** Per-tick yaw lock state (unlocked = float delta the game accumulates; locked = absolute facing). */
    public boolean[] yawLockedPerTick = null;

    public boolean freeStartYaw = false;

    public boolean startTurnFree = false;

    /** Per-tick sprint state, derived from the rows by the engine's reduced client sprint machine
     *  (gh-120). Gates the ground 1.3x attribute, the air-accel constant, and the 0.2 jump boost.
     *  null = the legacy assumption: sprinting on every tick. */
    public boolean[] sprintPerTick = null;

    public boolean[] sprintKeyPerTick = null;

    /** Sprint state in force on the tick before this window's first tick. MC snapshots the movement
     *  factor (landMovementFactor / jumpMovementFactor) after the move, so the factor lags isSprinting()
     *  by one tick: tick t's ground/air factor reflects tick t-1's sprint (see {@link #factorSprintAt}).
     *  This seeds that lag for tick 0. null = no seed: tick 0 falls back to its own sprint, preserving the
     *  single-tick model callers' behavior. */
    public Boolean incomingSprint = null;

    public int incomingSprintTap = -1;

    public Boolean incomingForward = null;

    public boolean liveMovementFactor = false;

    public PhysicsVariant variant = PhysicsVariant.VANILLA;

    /** Speed-effect amplifier in force on the tick before this window's first tick. The ground attribute
     *  (getAIMoveSpeed = the movementSpeed snapshot) carries both the sprint and the speed-effect modifier,
     *  so the speed amplifier lags by the same one tick as sprint (see {@link #factorAmpAt}). Air is
     *  unaffected by speed effects. null = no seed: tick 0 falls back to its own amplifier. */
    public Integer incomingAmp = null;

    public Integer incomingSlowness = null;

    /** Per-tick moveFlying inputs read from the user's rows (gh-102), already at the game's 0.98
     *  scale: forward from W/S, strafe from A/D (positive = A, matching {@link #strafeSign}). Null =
     *  the legacy sprint-jump assumption (W always held, no user strafe). On force-45 ticks the
     *  engine authors the assumption here (forward 0.98, strafe 0) and the strafe comes from
     *  {@link #strafePerTick} instead. */
    public float[] forwardInputPerTick = null;
    public float[] strafeInputPerTick = null;

    public boolean[] damagePerTick = null;
    public boolean[] serverJumpPerTick = null;
    public double[] packetYPerTick = null;

    public Vec3dCore incomingServerVelocity = null;

    public final int numTicks;

    public JumpPhysicsInputs(int numTicks) {
        this.numTicks = numTicks;
    }

    public JumpPhysicsInputs copy() {
        JumpPhysicsInputs c = new JumpPhysicsInputs(numTicks);
        c.startPos = startPos;
        c.startYaw = startYaw;
        c.initialVelocity = initialVelocity;
        c.startBox = startBox;
        c.jumpTick = jumpTick;
        c.jumpPerTick = jumpPerTick;
        c.strafeSign = strafeSign;
        c.strafeSignPerTick = strafeSignPerTick;
        c.strafePerTick = strafePerTick;
        c.speedAmplifier = speedAmplifier;
        c.slownessAmplifier = slownessAmplifier;
        c.slipPerTick = slipPerTick;
        c.surfacePerTick = surfacePerTick;
        c.soulsandCellsPerTick = soulsandCellsPerTick;
        c.flowPerTick = flowPerTick;
        c.endFlowPerTick = endFlowPerTick;
        c.ultrawarm = ultrawarm;
        c.sneakPerTick = sneakPerTick;
        c.dolphinsGracePerTick = dolphinsGracePerTick;
        c.weavingPerTick = weavingPerTick;
        c.yawLockedPerTick = yawLockedPerTick;
        c.freeStartYaw = freeStartYaw;
        c.startTurnFree = startTurnFree;
        c.sprintPerTick = sprintPerTick;
        c.sprintKeyPerTick = sprintKeyPerTick;
        c.incomingSprint = incomingSprint;
        c.incomingSprintTap = incomingSprintTap;
        c.incomingForward = incomingForward;
        c.liveMovementFactor = liveMovementFactor;
        c.variant = variant;
        c.incomingAmp = incomingAmp;
        c.incomingSlowness = incomingSlowness;
        c.forwardInputPerTick = forwardInputPerTick;
        c.strafeInputPerTick = strafeInputPerTick;
        c.damagePerTick = damagePerTick;
        c.serverJumpPerTick = serverJumpPerTick;
        c.packetYPerTick = packetYPerTick;
        c.incomingServerVelocity = incomingServerVelocity;
        return c;
    }

    public JumpPhysicsInputs slice(int from, double x, double y, double z, double vx, double vy, double vz, float yaw) {
        int m = numTicks - from;
        JumpPhysicsInputs c = new JumpPhysicsInputs(m);
        c.startPos = new Vec3dCore(x, y, z);
        c.startYaw = yaw;
        c.initialVelocity = new Vec3dCore(vx, vy, vz);
        c.startBox = null;
        c.jumpTick = jumpTick < from ? -1 : jumpTick - from;
        c.strafeSign = strafeSign;
        c.liveMovementFactor = liveMovementFactor;
        c.variant = variant;
        c.incomingSprint = from == 0 ? incomingSprint : Boolean.valueOf(sprintAt(from - 1));
        c.incomingSprintTap = from == 0 ? incomingSprintTap : -1;
        c.incomingForward = from == 0 ? incomingForward : null;
        c.incomingAmp = from == 0 ? incomingAmp : Integer.valueOf(speedAmplifierAt(from - 1));
        c.incomingSlowness = from == 0 ? incomingSlowness : Integer.valueOf(slownessAmplifierAt(from - 1));
        c.incomingServerVelocity = from == 0 ? incomingServerVelocity : null;
        boolean[] jump = new boolean[m];
        boolean[] strafe = strafePerTick == null ? null : new boolean[m];
        int[] sides = strafeSignPerTick == null ? null : new int[m];
        int[] amp = speedAmplifier == null ? null : new int[m];
        int[] slow = slownessAmplifier == null ? null : new int[m];
        double[] slip = slipPerTick == null ? null : new double[m];
        SurfaceKind[] surface = surfacePerTick == null ? null : new SurfaceKind[m];
        int[] soulsand = soulsandCellsPerTick == null ? null : new int[m];
        FlowVector[] flow = flowPerTick == null ? null : new FlowVector[m];
        FlowVector[] endFlow = endFlowPerTick == null ? null : new FlowVector[m];
        boolean[] sneak = sneakPerTick == null ? null : new boolean[m];
        boolean[] dolphin = dolphinsGracePerTick == null ? null : new boolean[m];
        boolean[] weaving = weavingPerTick == null ? null : new boolean[m];
        boolean[] locked = yawLockedPerTick == null ? null : new boolean[m];
        boolean[] sprint = new boolean[m];
        boolean[] sprintKey = sprintKeyPerTick == null ? null : new boolean[m];
        float[] fwd = new float[m];
        float[] str = new float[m];
        boolean[] damage = damagePerTick == null ? null : new boolean[m];
        boolean[] serverJump = serverJumpPerTick == null ? null : new boolean[m];
        double[] packetY = packetYPerTick == null ? null : new double[m];
        for (int k = 0; k < m; k++) {
            int i = from + k;
            jump[k] = jumpAt(i);
            if (strafe != null) strafe[k] = strafeAt(i);
            if (sides != null) sides[k] = strafeSignAt(i);
            if (amp != null) amp[k] = speedAmplifierAt(i);
            if (slow != null) slow[k] = slownessAmplifierAt(i);
            if (slip != null) slip[k] = slipAt(i);
            if (surface != null) surface[k] = surfaceAt(i);
            if (soulsand != null) soulsand[k] = soulsandCellsAt(i);
            if (flow != null) flow[k] = flowAt(i);
            if (endFlow != null) endFlow[k] = endFlowAt(i);
            if (sneak != null) sneak[k] = sneakAt(i);
            if (dolphin != null) dolphin[k] = dolphinsGraceAt(i);
            if (weaving != null) weaving[k] = weavingAt(i);
            if (locked != null) locked[k] = i < yawLockedPerTick.length && yawLockedPerTick[i];
            sprint[k] = sprintAt(i);
            if (sprintKey != null) sprintKey[k] = sprintKeyAt(i);
            fwd[k] = forwardAt(i);
            str[k] = strafeInputAt(i);
            if (damage != null) damage[k] = damageAt(i);
            if (serverJump != null) serverJump[k] = serverJumpAt(i);
            if (packetY != null) packetY[k] = packetYAt(i);
        }
        c.jumpPerTick = jump;
        c.strafePerTick = strafe;
        c.strafeSignPerTick = sides;
        c.speedAmplifier = amp;
        c.slownessAmplifier = slow;
        c.slipPerTick = slip;
        c.surfacePerTick = surface;
        c.soulsandCellsPerTick = soulsand;
        c.flowPerTick = flow;
        c.endFlowPerTick = endFlow;
        c.ultrawarm = ultrawarm;
        c.sneakPerTick = sneak;
        c.dolphinsGracePerTick = dolphin;
        c.weavingPerTick = weaving;
        c.yawLockedPerTick = locked;
        c.freeStartYaw = from == 0 && freeStartYaw;
        c.sprintPerTick = sprint;
        c.sprintKeyPerTick = sprintKey;
        c.forwardInputPerTick = fwd;
        c.strafeInputPerTick = str;
        c.damagePerTick = damage;
        c.serverJumpPerTick = serverJump;
        c.packetYPerTick = packetY;
        return c;
    }

    public float lockedFacing(int tick, double abs) {
        return tick == 0 && freeStartYaw ? (float) (abs + Angles.wholeTurns(startYaw)) : (float) abs;
    }

    public float startYawAtTurns(double turnsDeg) {
        return startYaw + (float) (turnsDeg - Angles.wholeTurns(startYaw));
    }

    public JumpPhysicsInputs pinnedAt(double x, double z) {
        JumpPhysicsInputs c = copy();
        c.startPos = new Vec3dCore(x, startPos.y, z);
        c.startBox = StartBox.pinned(x, z, initialVelocity.x, initialVelocity.z);
        return c;
    }

    public boolean damageAt(int tick) {
        return damagePerTick != null && tick >= 0 && tick < damagePerTick.length && damagePerTick[tick];
    }

    public int lastDamageTick() {
        if (damagePerTick == null) return -1;
        for (int t = Math.min(damagePerTick.length, numTicks) - 1; t >= 0; t--) {
            if (damagePerTick[t]) return t;
        }
        return -1;
    }

    public boolean contactAt(int tick) {
        return !Double.isNaN(slipAt(tick));
    }

    public boolean serverBoostAt(int tick) {
        if (serverJumpPerTick != null) return serverJumpAt(tick) && sprintAt(tick);
        if (!jumpAt(tick) || !contactAt(tick) || contactAt(tick + 1) || !sprintAt(tick)) return false;
        SurfaceKind kind = surfaceAt(tick);
        return kind != SurfaceKind.WATER && kind != SurfaceKind.LAVA;
    }

    public boolean serverJumpAt(int tick) {
        return serverJumpPerTick != null && tick >= 0 && tick < serverJumpPerTick.length && serverJumpPerTick[tick];
    }

    public double packetYAt(int tick) {
        if (packetYPerTick == null || tick < 0 || tick >= packetYPerTick.length) return Double.NaN;
        return packetYPerTick[tick];
    }

    public double packetYOrRestAt(int tick) {
        double y = packetYAt(tick);
        return Double.isNaN(y) ? Vec3dCore.GROUND_REST_VELOCITY.y : y;
    }

    public float serverFrictionAt(int tick) {
        return contactAt(tick + 1) ? (float) slipAt(tick + 1) * 0.91F : 0.91F;
    }

    public double incomingServerX() {
        return incomingServerVelocity == null ? 0.0 : incomingServerVelocity.x;
    }

    public double incomingServerZ() {
        return incomingServerVelocity == null ? 0.0 : incomingServerVelocity.z;
    }

    public int speedAmplifierAt(int tick) {
        if (speedAmplifier == null || tick < 0 || tick >= speedAmplifier.length) return 0;
        return speedAmplifier[tick];
    }

    public int slownessAmplifierAt(int tick) {
        if (slownessAmplifier == null || tick < 0 || tick >= slownessAmplifier.length) return 0;
        return slownessAmplifier[tick];
    }

    public int factorSlownessAt(int tick) {
        if (liveMovementFactor) return slownessAmplifierAt(tick);
        if (tick == 0) return incomingSlowness != null ? incomingSlowness : slownessAmplifierAt(0);
        return slownessAmplifierAt(tick - 1);
    }

    public boolean strafeAt(int tick) {
        return strafePerTick != null && tick >= 0 && tick < strafePerTick.length && strafePerTick[tick];
    }

    public int strafeSignAt(int tick) {
        if (strafeSignPerTick == null || tick < 0 || tick >= strafeSignPerTick.length) return strafeSign;
        return strafeSignPerTick[tick];
    }

    /** moveFlying forward input at a tick (W/S at the 0.98 scale); the legacy W-held assumption when unset. */
    public float forwardAt(int tick) {
        if (forwardInputPerTick == null || tick < 0 || tick >= forwardInputPerTick.length) return 1.0F * 0.98F;
        return forwardInputPerTick[tick];
    }

    /** moveFlying strafe input at a tick (A/D at the 0.98 scale, positive = A); 0 when unset. The
     *  force-45 assumption ({@link #strafeAt}) takes precedence in the models. */
    public float strafeInputAt(int tick) {
        if (strafeInputPerTick == null || tick < 0 || tick >= strafeInputPerTick.length) return 0.0F;
        return strafeInputPerTick[tick];
    }

    /** Sprint state at a tick; the legacy always-sprinting assumption when unset. */
    public boolean sprintAt(int tick) {
        if (sprintPerTick == null) return true;
        return tick >= 0 && tick < sprintPerTick.length && sprintPerTick[tick];
    }

    public boolean sprintKeyAt(int tick) {
        if (sprintKeyPerTick == null) return true;
        return tick >= 0 && tick < sprintKeyPerTick.length && sprintKeyPerTick[tick];
    }

    /** Sprint state that drives this tick's ground/air movement factor. MC recomputes the factor after
     *  the move, so it lags isSprinting() by one tick: tick t uses tick t-1's sprint. {@link #incomingSprint}
     *  seeds the pre-window tick; a null seed falls back to this tick's own sprint (single-tick callers). */
    public boolean factorSprintAt(int tick) {
        if (tick == 0) return incomingSprint != null ? incomingSprint : sprintAt(0);
        return sprintAt(tick - 1);
    }

    public boolean airFactorSprintAt(int tick) {
        return liveMovementFactor || variant.liveAirSprintFactor ? sprintAt(tick) : factorSprintAt(tick);
    }

    /** Speed amplifier that drives this tick's ground movement factor, lagged one tick like the sprint
     *  factor (same snapshotted attribute). {@link #incomingAmp} seeds the pre-window tick; a null seed
     *  falls back to this tick's own amplifier. */
    public int factorAmpAt(int tick) {
        if (liveMovementFactor) return speedAmplifierAt(tick);
        if (tick == 0) return incomingAmp != null ? incomingAmp : speedAmplifierAt(0);
        return speedAmplifierAt(tick - 1);
    }

    /** Whether the row at this tick pressed JUMP. Uses the per-tick mask when present, else the single
     *  {@link #jumpTick}. The model still only fires the impulse if the tick is also on the ground. */
    public boolean jumpAt(int tick) {
        if (jumpPerTick != null) return tick >= 0 && tick < jumpPerTick.length && jumpPerTick[tick];
        return jumpTick >= 0 && tick == jumpTick;
    }

    /** Effective slip for a tick, or NaN when the tick has no surface override (use the default split). */
    public double slipAt(int tick) {
        if (slipPerTick == null || tick < 0 || tick >= slipPerTick.length) return Double.NaN;
        return slipPerTick[tick];
    }

    public SurfaceKind surfaceAt(int tick) {
        if (surfacePerTick == null || tick < 0 || tick >= surfacePerTick.length) return SurfaceKind.NORMAL;
        SurfaceKind kind = surfacePerTick[tick];
        return kind == null ? SurfaceKind.NORMAL : kind;
    }

    public int soulsandCellsAt(int tick) {
        if (soulsandCellsPerTick == null || tick < 0 || tick >= soulsandCellsPerTick.length) return 1;
        return Math.max(1, soulsandCellsPerTick[tick]);
    }

    public FlowVector flowAt(int tick) {
        if (flowPerTick == null || tick < 0 || tick >= flowPerTick.length) return FlowVector.NONE;
        FlowVector flow = flowPerTick[tick];
        return flow == null ? FlowVector.NONE : flow;
    }

    public FlowVector endFlowAt(int tick) {
        if (endFlowPerTick == null || tick < 0 || tick >= endFlowPerTick.length) return FlowVector.NONE;
        FlowVector flow = endFlowPerTick[tick];
        return flow == null ? FlowVector.NONE : flow;
    }

    public boolean sneakAt(int tick) {
        return sneakPerTick != null && tick >= 0 && tick < sneakPerTick.length && sneakPerTick[tick];
    }

    public boolean dolphinsGraceAt(int tick) {
        return dolphinsGracePerTick != null && tick >= 0 && tick < dolphinsGracePerTick.length && dolphinsGracePerTick[tick];
    }

    public boolean weavingAt(int tick) {
        return weavingPerTick != null && tick >= 0 && tick < weavingPerTick.length && weavingPerTick[tick];
    }

    /** Exact float32 facings the game runs: mirrors Apply's float deltas + the sim's float accumulation,
     *  so the solver scores what the game executes (a (float) cast of the absolute facing drifts from this). */
    public double[] toGameFacings(double[] absWrapped) {
        double[] g = new double[absWrapped.length];
        toGameFacingsInto(absWrapped, 0, absWrapped.length, g, startYaw, (double) startYaw);
        return g;
    }

    public void toGameFacingsInto(double[] absWrapped, int from, int to, double[] gOut, float seedEntity, double seedPrevAbs) {
        float entity = seedEntity;
        double prevAbs = seedPrevAbs;
        for (int k = from; k < to; k++) {
            double abs = absWrapped[k];
            boolean locked = yawLockedPerTick != null && k < yawLockedPerTick.length && yawLockedPerTick[k];
            if (locked) {
                entity = lockedFacing(k, abs);
            } else {
                double delta = abs - prevAbs;
                delta = Angles.wrapDelta(delta);
                entity = entity + (float) delta;
            }
            gOut[k] = entity;
            prevAbs = abs;
        }
    }
}
