package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.PlaybackBridge;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;
import de.legoshi.parkourcalc.core.ui.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class PlaybackController {

    // SimulatorEntity.resetPlayer() does tick(); tick(); before applying inputs.
    private static final int WARMUP_TICKS = 2;

    private static final long TICK_NANOS = 50_000_000L;
    private static final long MIN_TICK_NANOS = 1_000_000L;
    private static final long MAX_TICK_NANOS = 10_000_000_000L;
    private static final float MAX_FRAME_DT_SECONDS = 0.1f;

    private static final long TELEPORT_NOTICE_HOLD_NANOS = 1_000_000_000L;
    private static final long TELEPORT_NOTICE_FADE_NANOS = 500_000_000L;

    private static final InputRow TELEPORT_NOOP_ROW = new InputRow();

    public static final float DEFAULT_PITCH = 40f;

    private final InputData inputData;
    private final SimulationRunner runner;
    private final Settings settings;
    private PlaybackBridge bridge;

    private boolean running;
    private int nextTick;
    private int stopTick;
    private int startTick;
    private int warmupRemaining;
    private int holdRemaining;
    private boolean restorePending;
    private Vec3dCore startPos;
    private Vec3dCore startVel;
    private float startYaw;
    private Checkpoint startCarry;
    private int lastCapturedTick = -1;
    private int[] lastEffectLevels = new int[MovementEffect.count()];

    private Supplier<StartRange> startRangeResolver;
    private IntConsumer onReplayRow = row -> {};
    private Runnable onStart = () -> { };
    private boolean firstTickOnGround;
    private boolean clickAimsWithLastTickYaw;

    // currentTickYaw is the physics yaw, kept bit-identical to the simulator's rotationYaw:
    // the sine table quantizes 45 and -315 into different buckets, so a mod-360 offset
    // drifts the replayed path off the simulated one. The short-way turn on locked rows
    // lives only in the display endpoints below.
    private float currentTickYaw;
    // Lerp endpoints displayedYaw chases; congruent to currentTickYaw mod 360.
    private float prevTickYaw;
    private float displayTargetYaw;
    private long tickEndNanos;
    private long lastTickNanos;
    private long lastIntervalNanos;
    private long prevIntervalNanos;
    private LongSupplier clock = System::nanoTime;

    // displayedYaw is the camera yaw; it equals the ideal lerp value when the
    // recording's angular speed is under the cap, otherwise lags at the cap rate.
    private float displayedYaw;
    private float shownHeadYaw;
    private long lastFrameNanos;

    private float currentTickPitch;
    private float prevTickPitch;
    private float displayedPitch;
    private boolean pitchEngaged;

    // Non-zero while the game sits paused: client ticks keep firing but the world does not advance,
    // so the schedule must freeze with it (gh-106). On resume the lerp clocks shift by the pause.
    private long pausedAtNanos;

    private long teleportNoticeNanos;

    private InputRow pressedRow;
    private float turnYaw;
    private float turnPitch;
    private long appliedTicks;

    private final List<String> simTickDumps = new ArrayList<String>();

    public PlaybackController(InputData inputData, SimulationRunner runner, Settings settings) {
        this.inputData = inputData;
        this.runner = runner;
        this.settings = settings;
    }

    public void setBridge(PlaybackBridge bridge) {
        this.bridge = bridge;
    }

    public void setStartRangeResolver(Supplier<StartRange> resolver) {
        this.startRangeResolver = resolver;
    }

    public static final class StartRange {
        public final int startIndex;
        public final int stopExclusive;
        public final Vec3dCore pos;
        public final Vec3dCore vel;
        public final float yaw;
        public final Checkpoint carry;

        public StartRange(int startIndex, int stopExclusive, Vec3dCore pos, Vec3dCore vel, float yaw, Checkpoint carry) {
            this.startIndex = startIndex;
            this.stopExclusive = stopExclusive;
            this.pos = pos;
            this.vel = vel;
            this.yaw = yaw;
            this.carry = carry;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public int currentTick() {
        if (!running) return -1;
        if (warmupRemaining > 0) return -1;
        if (nextTick <= startTick) return -1;
        return nextTick - 1;
    }

    public boolean isKeyPressed(InputRow.Key key) {
        return running && pressedRow != null && pressedRow.isKeyActive(key);
    }

    public float tickTurnYaw() {
        return running && pressedRow != null ? turnYaw : 0f;
    }

    public float tickTurnPitch() {
        return running && pressedRow != null ? turnPitch : 0f;
    }

    public long appliedTicks() {
        return appliedTicks;
    }

    public boolean firstTickOnGround() {
        return firstTickOnGround;
    }

    public boolean canStart() {
        return bridge != null && (bridge.isSingleplayer() || bridge.supportsMultiplayerPlayback()) && inputData.size() > 0;
    }

    public boolean canTeleportToTick() {
        return bridge != null && bridge.isSingleplayer() && !running;
    }

    public boolean teleportToTick(Vec3dCore pos, float yaw, float pitch) {
        if (!canTeleportToTick()) return false;
        bridge.teleport(pos, Vec3dCore.ZERO, yaw, null);
        bridge.setPitch(pitch);
        return true;
    }

    public void start() {
        StartRange range = startRangeResolver != null ? startRangeResolver.get() : null;
        if (range == null) {
            start(0, inputData.size(), runner.getStartPosition(), runner.getStartVelocity(), runner.getStartYaw(), runner.getCheckpoint(0));
        } else {
            start(range.startIndex, range.stopExclusive, range.pos, range.vel, range.yaw, range.carry);
        }
    }

    public void start(int startIndex, int stopExclusive, Vec3dCore pos, Vec3dCore vel, float yaw) {
        start(startIndex, stopExclusive, pos, vel, yaw, null);
    }

    public void setOnReplayRow(IntConsumer onReplayRow) {
        this.onReplayRow = onReplayRow == null ? row -> {} : onReplayRow;
    }

    public void setOnStart(Runnable onStart) {
        this.onStart = onStart;
    }

    public void setClickAimsWithLastTickYaw(boolean clickAimsWithLastTickYaw) {
        this.clickAimsWithLastTickYaw = clickAimsWithLastTickYaw;
    }

    public void start(int startIndex, int stopExclusive, Vec3dCore pos, Vec3dCore vel, float yaw, Checkpoint carry) {
        if (running) return;
        if (!canStart()) return;
        onStart.run();

        int size = inputData.size();
        int from = clamp(startIndex, 0, size - 1);
        int to = clamp(stopExclusive, from + 1, size);

        bridge.closeUI();
        pausedAtNanos = 0L;
        teleportNoticeNanos = 0L;

        simTickDumps.clear();
        if (DebugFlags.DUMP_TICK_STATE) {
            DebugFlags.simTickSink = simTickDumps;
            try {
                runner.simulate(inputData);
            } finally {
                DebugFlags.simTickSink = null;
            }
        }
        firstTickOnGround = runner.firstTickOnGround();
        onReplayRow.accept(from);
        bridge.beginReplayLockstep();
        bridge.teleport(pos, vel, yaw, carry);
        // Drop any user-held key so the warmup runs with an empty InputRow like the simulator does.
        bridge.releaseAllKeys();
        pressedRow = null;
        startTick = from;
        nextTick = from;
        stopTick = to;
        // A carried checkpoint is already post-settle; warm up only a from-the-top start that has none.
        warmupRemaining = (from == 0 && carry == null) ? WARMUP_TICKS : 0;
        holdRemaining = Math.max(0, settings.replayStartDelayTicks);
        restorePending = holdRemaining > 0;
        startPos = pos;
        startVel = vel;
        startYaw = yaw;
        startCarry = carry;
        prevTickYaw = yaw;
        currentTickYaw = yaw;
        displayTargetYaw = yaw;
        displayedYaw = yaw;
        shownHeadYaw = yaw;
        currentTickPitch = runner.getStartPitch();
        prevTickPitch = runner.getStartPitch();
        displayedPitch = runner.getStartPitch();
        pitchEngaged = true;
        tickEndNanos = 0L;
        lastFrameNanos = 0L;
        resetTickInterval();
        InputRow firstRow = inputData.get(from);
        lastEffectLevels = firstRow.getEffectLevels();
        bridge.applyEffects(lastEffectLevels);
        lastCapturedTick = -1;
        bridge.beginPlaybackCapture();
        if (settings.pairedSimulation) {
            runner.onReplayStart(from);
        }
        running = true;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    public void stop() {
        if (!running) return;
        running = false;
        pressedRow = null;
        warmupRemaining = 0;
        holdRemaining = 0;
        restorePending = false;
        tickEndNanos = 0L;
        lastFrameNanos = 0L;
        pausedAtNanos = 0L;
        resetTickInterval();
        if (bridge != null) {
            bridge.releaseAllKeys();
            onReplayRow.accept(-1);
            bridge.applyEffects(new int[MovementEffect.count()]);
            bridge.finishPlaybackCapture();
            if (settings.pairedSimulation) {
                runner.onReplayEnd();
            }
        }
        lastEffectLevels = new int[MovementEffect.count()];
    }

    public float teleportNoticeAlpha() {
        if (teleportNoticeNanos == 0L) return 0f;
        long age = clock.getAsLong() - teleportNoticeNanos;
        if (age < 0L) {
            teleportNoticeNanos = 0L;
            return 0f;
        }
        if (age <= TELEPORT_NOTICE_HOLD_NANOS) return 1f;
        if (age >= TELEPORT_NOTICE_HOLD_NANOS + TELEPORT_NOTICE_FADE_NANOS) return 0f;
        return 1f - (age - TELEPORT_NOTICE_HOLD_NANOS) / (float) TELEPORT_NOTICE_FADE_NANOS;
    }

    public String statusHint() {
        if (!running) return "";
        boolean fromStart = startTick == 0;
        boolean toEnd = stopTick >= inputData.size();
        if (fromStart && toEnd) return "";
        int firstTick = startTick + 1;
        int lastTick = stopTick;
        if (firstTick == lastTick) return "Replaying tick " + firstTick;
        if (toEnd) return "Replaying from tick " + firstTick;
        return "Replaying ticks " + firstTick + "-" + lastTick;
    }

    /** Loader calls each START_CLIENT_TICK. */
    public void tick() {
        if (!running || bridge == null) return;
        if (bridge.isGamePaused()) {
            // Freeze, don't consume: the paused world ran no physics for this client tick. Keys are
            // dropped once so nothing is held into the pause screen; the next live tick re-applies
            // its row's full key state anyway.
            if (pausedAtNanos == 0L) {
                pausedAtNanos = clock.getAsLong();
                bridge.releaseAllKeys();
                pressedRow = null;
            }
            return;
        }
        if (pausedAtNanos != 0L) {
            long pausedFor = clock.getAsLong() - pausedAtNanos;
            if (tickEndNanos != 0L) tickEndNanos += pausedFor;
            if (lastFrameNanos != 0L) lastFrameNanos += pausedFor;
            if (lastTickNanos != 0L) lastTickNanos += pausedFor;
            pausedAtNanos = 0L;
        }
        measureTickInterval();
        if (settings.disableFlightDuringPlayback) {
            bridge.suppressFlight();
        }
        if (nextTick >= Math.min(stopTick, inputData.size())) {
            // Stop only once the visual has caught up to the final yaw and a tick
            // window has elapsed; a low cap can keep the ease running past the final input.
            boolean caughtUp = displayedYaw == displayTargetYaw;
            boolean windowElapsed = tickEndNanos != 0L && clock.getAsLong() - tickEndNanos >= tickNanos();
            if (caughtUp && windowElapsed) {
                stop();
            } else {
                bridge.releaseAllKeys();
                pressedRow = null;
            }
            return;
        }


        if (holdRemaining > 0) {
            holdRemaining--;
            bridge.releaseAllKeys();
            bridge.teleport(startPos, Vec3dCore.ZERO, startYaw, null);
            bridge.releaseReplayLockstep();
            return;
        }
        if (restorePending) {
            restorePending = false;
            bridge.teleport(startPos, startVel, startYaw, startCarry);
        }

        if (warmupRemaining > 0) {
            bridge.releaseAllKeys();
            warmupRemaining--;
            bridge.releaseReplayLockstep();
            return;
        }

        InputRow row = inputData.get(nextTick);
        boolean teleportTick = row.isTeleportEnabled();
        if (teleportTick) {
            bridge.teleportInPlace(
                    new Vec3dCore(row.getTeleportX(), row.getTeleportY(), row.getTeleportZ()),
                    Vec3dCore.GROUND_REST_VELOCITY, currentTickYaw);
            teleportNoticeNanos = clock.getAsLong();
        }
        InputRow motion = teleportTick ? TELEPORT_NOOP_ROW : row;
        pressedRow = motion;
        for (InputRow.Key key : InputRow.Key.values()) {
            if (key == InputRow.Key.CLOSE_INVENTORY) continue;
            bridge.setKey(key, motion.isKeyActive(key));
        }
        if (motion.isKeyActive(InputRow.Key.CLOSE_INVENTORY)) {
            bridge.closeInventory();
        }
        int[] effectLevels = row.getEffectLevels();
        if (!Arrays.equals(effectLevels, lastEffectLevels)) {
            bridge.applyEffects(effectLevels);
            lastEffectLevels = effectLevels;
        }
        int hotbarSlot = row.getHotbarSlot();
        if (hotbarSlot >= 1) {
            bridge.setHotbarSlot(hotbarSlot - 1);
        }
        Float yaw = motion.getYaw();
        float lastTickYaw = currentTickYaw;
        prevTickYaw = displayTargetYaw;
        if (yaw != null) {
            if (motion.isYawLocked()) {
                // Physics takes the raw target like setYawAbsolute; only the visible head
                // turns the short way (e.g. -170 -> 135 turns -55, not +305).
                currentTickYaw = yaw;
                displayTargetYaw = prevTickYaw + shortestDelta(prevTickYaw, yaw);
            } else if (yaw != 0f) {
                currentTickYaw += yaw;
                displayTargetYaw += yaw;
            }
        }
        bridge.setYaw(currentTickYaw);
        bridge.setHeadYaw(clickAimsWithLastTickYaw ? lastTickYaw : currentTickYaw);
        prevTickPitch = currentTickPitch;
        currentTickPitch = applyPitch(currentTickPitch, motion);
        bridge.setPitch(currentTickPitch);
        if (settings.exactReplayCamera) {
            displayedYaw = displayTargetYaw;
            shownHeadYaw = displayTargetYaw;
            displayedPitch = currentTickPitch;
        }
        onReplayRow.accept(nextTick);
        turnYaw = displayTargetYaw - prevTickYaw;
        turnPitch = currentTickPitch - prevTickPitch;
        appliedTicks++;
        tickEndNanos = clock.getAsLong();
        nextTick++;
        bridge.releaseReplayLockstep();
    }

    public void setClock(LongSupplier clock) {
        this.clock = clock;
    }

    public long tickNanos() {
        if (lastIntervalNanos <= 0L || prevIntervalNanos <= 0L) return TICK_NANOS;
        long interval = Math.min(lastIntervalNanos, prevIntervalNanos);
        return Math.max(MIN_TICK_NANOS, Math.min(MAX_TICK_NANOS, interval));
    }

    private void measureTickInterval() {
        long now = clock.getAsLong();
        if (lastTickNanos != 0L) {
            prevIntervalNanos = lastIntervalNanos;
            lastIntervalNanos = now - lastTickNanos;
        }
        lastTickNanos = now;
    }

    private void resetTickInterval() {
        lastTickNanos = 0L;
        lastIntervalNanos = 0L;
        prevIntervalNanos = 0L;
    }

    private static float clampPitch(float pitch) {
        if (pitch < -90f) return -90f;
        if (pitch > 90f) return 90f;
        return pitch;
    }

    public static float applyPitch(float current, InputRow row) {
        Float pitch = row.getPitch();
        if (pitch == null) return current;
        float next;
        if (row.isPitchLocked()) {
            next = pitch;
        } else if (pitch != 0f) {
            next = current + pitch;
        } else {
            next = current;
        }
        return clampPitch(next);
    }

    /** Signed degrees from -> to taken the short way round, in [-180, 180]. */
    private static float shortestDelta(float from, float to) {
        float d = to - from;
        while (d > 180.0f) d -= 360.0f;
        while (d < -180.0f) d += 360.0f;
        return d;
    }

    /** Loader calls after MC's physics tick so the snap value never reaches a render. */
    public void postTick() {
        if (!running || bridge == null) return;
        if (!settings.exactReplayCamera) {
            bridge.setYaw(displayedYaw);
            bridge.settleHeadYaw(shownHeadYaw, displayedYaw);
            shownHeadYaw = displayedYaw;
            if (pitchEngaged) bridge.setPitch(displayedPitch);
        }
        if (restorePending) return;
        if (DebugFlags.DUMP_TICK_STATE) {
            // Negative index = warmup tick, so state going into tick 0 is visible.
            int t = nextTick - 1 - warmupRemaining;
            if (t >= 0 && t < simTickDumps.size()) {
                System.out.println(simTickDumps.get(t));
            }
            bridge.dumpPlayerState(t);
        }
        int captureTick = nextTick - 1 - warmupRemaining;
        if (captureTick >= 0 && captureTick != lastCapturedTick) {
            lastCapturedTick = captureTick;
            bridge.capturePlaybackSample(captureTick);
        }
    }

    /** Loader calls each render frame. */
    public void renderFrame() {
        if (!running || bridge == null) return;
        if (tickEndNanos == 0L) return;
        // The menu still renders frames while paused; the camera ease must not progress through them.
        if (pausedAtNanos != 0L || bridge.isGamePaused()) return;

        long now = clock.getAsLong();
        float dt;
        if (lastFrameNanos == 0L) {
            dt = 0f;
        } else {
            dt = (now - lastFrameNanos) / 1_000_000_000f;
            if (dt > MAX_FRAME_DT_SECONDS) dt = MAX_FRAME_DT_SECONDS;
        }
        lastFrameNanos = now;

        if (settings.exactReplayCamera) {
            bridge.setYaw(currentTickYaw);
            if (pitchEngaged) bridge.setPitch(currentTickPitch);
            return;
        }

        long elapsed = now - tickEndNanos;
        float partial = elapsed / (float) tickNanos();
        if (partial < 0f) partial = 0f;
        if (partial > 1f) partial = 1f;
        float idealYaw = prevTickYaw + (displayTargetYaw - prevTickYaw) * partial;

        float delta = idealYaw - displayedYaw;
        float maxStep = settings.yawFlickSpeed * dt;
        if (Math.abs(delta) <= maxStep) {
            displayedYaw = idealYaw;
        } else {
            displayedYaw += Math.signum(delta) * maxStep;
        }
        bridge.setYaw(displayedYaw);

        float idealPitch = prevTickPitch + (currentTickPitch - prevTickPitch) * partial;
        float pitchDelta = idealPitch - displayedPitch;
        float maxPitchStep = settings.pitchFlickSpeed * dt;
        if (Math.abs(pitchDelta) <= maxPitchStep) {
            displayedPitch = idealPitch;
        } else {
            displayedPitch += Math.signum(pitchDelta) * maxPitchStep;
        }
        if (pitchEngaged) bridge.setPitch(displayedPitch);
    }
}
