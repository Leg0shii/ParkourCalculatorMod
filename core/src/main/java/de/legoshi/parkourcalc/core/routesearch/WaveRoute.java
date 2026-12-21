package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.TurnTrack;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class WaveRoute {

    public static final int NO_BOUND = Integer.MAX_VALUE;

    private static final int HOLD = 0;
    private static final int TURN = 1;
    private static final int LOCKED = 2;
    private static final int MOVE_KEYS = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D;
    private static final int NUDGES = 3;
    private static final double EDGE = 1.0e-6;
    private static final double HEIGHT_SLACK = 0.01;
    private static final double UNRANKED = 1.0e6;
    private static final double[][] GUIDES = {
            {0.75, 8, 40_000, 1.0 / 64.0, 1.0 / 128.0},
            {1.0, 10, 80_000, 1.0 / 256.0, 1.0 / 512.0},
            {3.0, 16, 80_000, 1.0 / 64.0, 1.0 / 128.0}};
    private static final double GUIDE_CELL = 1.0 / 16.0;
    private static final long SETTLE_NANOS = 500_000_000L;
    private static final long TRACK_NANOS = 12_000_000_000L;
    private static final long QUICK_NANOS = 4_000_000_000L;
    private static final double GUIDE_SPECIAL_CELL = 1.0 / 32.0;

    private final FastWorld world;
    private final Checkpoint start;
    private final ConstraintGoal goal;
    private final DistanceField field;
    private final InputRow template;
    private Consumer<WaveSearch.Config> tuning;
    private FastWorld[] worlds;
    private volatile WaveSearch search;
    private volatile TurnTrack.Config tracking;
    private double[][] guides = GUIDES;
    private int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
    private volatile boolean cancelled;
    private volatile int depth;
    private volatile WaveSearch.Result last;

    public WaveRoute(FastWorld world, Checkpoint start, ConstraintGoal goal, DistanceField field, InputRow template) {
        this.world = world;
        this.start = start;
        this.goal = goal;
        this.field = field;
        this.template = template;
    }

    public WaveRoute timeline(FastWorld[] worlds) {
        this.worlds = worlds;
        return this;
    }

    private FastWorld worldAt(int tick) {
        if (worlds == null) {
            return world;
        }
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    public WaveRoute tune(Consumer<WaveSearch.Config> tuning) {
        this.tuning = tuning;
        return this;
    }

    public void cancel() {
        cancelled = true;
        WaveSearch s = search;
        if (s != null) {
            s.cancel();
        }
        TurnTrack.Config t = tracking;
        if (t != null) {
            t.stop = true;
        }
    }

    public WaveRoute guides(double[][] steps) {
        this.guides = steps;
        return this;
    }

    public WaveRoute threads(int count) {
        this.threads = count;
        return this;
    }

    public int depth() {
        return depth;
    }

    public WaveSearch.Result last() {
        return last;
    }

    public List<InputRow> run(int bound, int threads, long budgetNanos) throws Exception {
        if (cancelled || budgetNanos <= 0L || bound <= 1) {
            return null;
        }
        FastPlayer origin = origin();
        WaveSearch.Config config = new WaveSearch.Config();
        config.threads = Math.max(1, threads);
        config.bound = bound;
        config.listener = new WaveSearch.Listener() {
            @Override
            public void layer(int layerDepth, int size) {
                depth = layerDepth;
            }
        };
        if (field != null) {
            config.rank = new WaveSearch.Rank() {
                @Override
                public double remaining(FastPlayer p) {
                    double v = field.distance(probe(p));
                    return Double.isNaN(v) ? UNRANKED : v;
                }
            };
        }
        config.worlds = worlds;
        if (tuning != null) {
            tuning.accept(config);
        }
        WaveSearch s = new WaveSearch(world, origin, reach(), box(origin), config);
        search = s;
        if (cancelled) {
            return null;
        }
        WaveSearch.Result result = s.run(budgetNanos);
        last = result;
        if (!result.found || cancelled) {
            return null;
        }
        int[] keys = new int[result.ticks];
        float[] yaws = new float[result.ticks];
        System.arraycopy(result.keys, 0, keys, 0, result.ticks);
        System.arraycopy(result.yaws, 0, yaws, 0, result.ticks);
        return rows(keys, yaws);
    }

    public List<InputRow> guided(List<InputRow> incumbent, int threads, long budgetNanos) throws Exception {
        if (cancelled || budgetNanos <= 0L || incumbent == null || incumbent.size() <= 1) {
            return null;
        }
        long end = System.nanoTime() + budgetNanos;
        FastPlayer origin = origin();
        double[][] tube = trace(incumbent);
        int bound = incumbent.size();
        int[] keys = null;
        float[] yaws = null;
        int guide = 0;
        StringBuilder note = new StringBuilder();
        guideNote = "";
        guideProfile = "";
        while (guide < guides.length && !cancelled) {
            long left = end - System.nanoTime();
            if (left <= 0L) {
                break;
            }
            WaveSearch.Config config = new WaveSearch.Config();
            config.threads = Math.max(1, threads);
            config.bound = bound;
            config.records = true;
            config.recordCell = GUIDE_CELL;
            config.recordSpecialCell = GUIDE_SPECIAL_CELL;
            config.recordPositionGain = guides[guide][3];
            config.recordVelocityGain = guides[guide][4];
            config.tube = tube;
            config.tubeRadius = guides[guide][0];
            config.tubeAhead = (int) guides[guide][1];
            config.layerCap = (int) guides[guide][2];
            config.listener = new WaveSearch.Listener() {
                @Override
                public void layer(int layerDepth, int size) {
                    depth = layerDepth;
                }
            };
            config.worlds = worlds;
            if (tuning != null) {
                tuning.accept(config);
            }
            WaveSearch s = new WaveSearch(world, origin, reach(), box(origin), config);
            search = s;
            if (cancelled) {
                break;
            }
            long began = System.nanoTime();
            WaveSearch.Result result = s.run(left);
            last = result;
            note.append(String.format(Locale.ROOT, "%sg%d %d to %s in %.1fs %.0fM", note.length() == 0 ? "" : ", ", guide,
                    bound, result.found ? String.valueOf(result.ticks) : "none", (System.nanoTime() - began) / 1e9,
                    result.sims / 1e6));
            guideNote = note.toString();
            guideProfile = guideProfile + (guideProfile.isEmpty() ? "" : " | ") + "g" + guide + " " + result.profile();
            if (!result.found) {
                guide++;
                continue;
            }
            keys = result.keys;
            yaws = result.yaws;
            bound = result.ticks;
            tube = trace(origin, keys, yaws);
        }
        if (keys == null) {
            return null;
        }
        WaveYaw.Result smooth = WaveYaw.smooth(world, worlds, origin, keys, yaws, reach());
        if (smooth.reached) {
            TurnSmooth.Result settled = TurnSmooth.smooth(world, worlds, origin, smooth.keys, smooth.yaws, reach(),
                    SETTLE_NANOS);
            if (settled.watchAfter < settled.watchBefore) {
                List<InputRow> rows = rows(settled.keys, settled.yaws);
                if (rows != null) {
                    return rows;
                }
            }
            List<InputRow> rows = rows(smooth.keys, smooth.yaws);
            if (rows != null) {
                return rows;
            }
        }
        return rows(keys, yaws);
    }

    public volatile String calmNote = "";
    public volatile List<List<InputRow>> calmChoices = new ArrayList<List<InputRow>>();
    public volatile String guideNote = "";
    public volatile String guideProfile = "";

    public List<InputRow> calm(List<InputRow> rows) {
        return calm(rows, false);
    }

    public List<InputRow> tidy(List<InputRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        if (WaveYaw.dropIdleJumps(world, worlds, origin(), keys, yaws) == 0) {
            return null;
        }
        return rows(keys, yaws);
    }

    private void played(List<InputRow> rows, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        for (int i = 0; i < rows.size(); i++) {
            InputRow row = rows.get(i);
            sim.applyInput(row);
            keys[i] = pressed(row);
            yaws[i] = sim.player().yaw;
            movement.world(worldAt(i));
            sim.tick();
        }
    }

    public List<InputRow> calm(List<InputRow> rows, boolean quick) {
        calmChoices = new ArrayList<List<InputRow>>();
        if (cancelled || rows == null || rows.isEmpty()) {
            calmNote = cancelled ? "cancelled" : "no rows";
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        FastPlayer origin = origin();
        WaveSearch.Goal reach = reach();
        if (!WaveYaw.replay(world, worlds, origin, keys, yaws, reach)) {
            calmNote = "replay of the route misses the goal";
            return null;
        }
        double firstWatch = TurnSmooth.watch(origin.yaw, yaws);
        double firstTravel = WaveYaw.travel(origin.yaw, yaws);
        List<int[]> keySteps = new ArrayList<int[]>();
        List<float[]> yawSteps = new ArrayList<float[]>();
        StringBuilder note = new StringBuilder();
        int[] nowKeys = keys;
        float[] nowYaws = yaws;
        double nowWatch = firstWatch;
        int[] idleKeys = keys.clone();
        if (WaveYaw.dropIdleJumps(world, worlds, origin, idleKeys, yaws) > 0) {
            keySteps.add(idleKeys);
            yawSteps.add(yaws);
        }
        WaveYaw.Result smooth = WaveYaw.smooth(world, worlds, origin, keys, yaws, reach);
        note.append(String.format(Locale.ROOT, "swap reached=%b idle=%d before=%.3f after=%.3f plan=%b tries=%d landed=%d relax=%.0fms",
                smooth.reached, smooth.idle, smooth.before, smooth.after, smooth.planLanded, smooth.tries, smooth.landed, smooth.relaxNanos / 1e6));
        if (smooth.reached && (smooth.idle > 0 || smooth.after < smooth.before)) {
            nowKeys = smooth.keys;
            nowYaws = smooth.yaws;
            nowWatch = TurnSmooth.watch(origin.yaw, nowYaws);
            keySteps.add(nowKeys);
            yawSteps.add(nowYaws);
        }
        if (!cancelled) {
            TurnTrack.Config config = new TurnTrack.Config();
            config.threads = Math.max(1, threads);
            config.worlds = worlds;
            config.nanos = quick ? QUICK_NANOS : TRACK_NANOS;
            if (quick) {
                config.passes = 1;
            }
            tracking = config;
            long began = System.nanoTime();
            try {
                TurnTrack.Result tracked = TurnTrack.run(world, origin, nowKeys, nowYaws, reach, config);
                double watch = TurnSmooth.watch(origin.yaw, tracked.yaws);
                note.append(String.format(Locale.ROOT, " | track found=%b cost=%.0f to %.0f watch=%.2f to %.2f sims=%.1fM in %.1fs",
                        tracked.found, tracked.before, tracked.after, nowWatch, watch, tracked.sims / 1e6,
                        (System.nanoTime() - began) / 1e9));
                if (tracked.found && watch <= nowWatch) {
                    nowKeys = tracked.keys;
                    nowYaws = tracked.yaws;
                    nowWatch = watch;
                    keySteps.add(nowKeys);
                    yawSteps.add(nowYaws);
                }
            } catch (Exception e) {
                note.append(" | track threw ").append(e);
            } finally {
                tracking = null;
            }
        }
        if (!cancelled && !quick) {
            TurnSmooth.Result settled = TurnSmooth.smooth(world, worlds, origin, nowKeys, nowYaws, reach, SETTLE_NANOS);
            note.append(String.format(Locale.ROOT, " | solve watch=%.2f to %.2f steps=%d", settled.watchBefore,
                    settled.watchAfter, settled.steps));
            if (settled.watchAfter < settled.watchBefore) {
                nowKeys = settled.keys;
                nowYaws = settled.yaws;
                keySteps.add(nowKeys);
                yawSteps.add(nowYaws);
            }
        }
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        for (int i = keySteps.size() - 1; i >= 0; i--) {
            List<InputRow> calm = rows(keySteps.get(i), yawSteps.get(i));
            if (calm == null) {
                continue;
            }
            if (choices.isEmpty()) {
                calmNote = String.format(Locale.ROOT, "ok step=%d/%d watch=%.2f to %.2f travel=%.0f to %.0f | %s", i + 1,
                        keySteps.size(), firstWatch, TurnSmooth.watch(origin.yaw, yawSteps.get(i)), firstTravel,
                        WaveYaw.travel(origin.yaw, yawSteps.get(i)), note);
            }
            choices.add(calm);
        }
        calmChoices = choices;
        if (!choices.isEmpty()) {
            return choices.get(0);
        }
        calmNote = String.format(Locale.ROOT, "no gain steps=%d watch=%.2f travel=%.0f | %s", keySteps.size(), firstWatch,
                firstTravel, note);
        return null;
    }

    private static int pressed(InputRow row) {
        int k = 0;
        if (row.isKeyActive(InputRow.Key.W)) {
            k |= FastMovement.W;
        }
        if (row.isKeyActive(InputRow.Key.S)) {
            k |= FastMovement.S;
        }
        if (row.isKeyActive(InputRow.Key.A)) {
            k |= FastMovement.A;
        }
        if (row.isKeyActive(InputRow.Key.D)) {
            k |= FastMovement.D;
        }
        if (row.isKeyActive(InputRow.Key.JUMP)) {
            k |= FastMovement.JUMP;
        }
        if (row.isKeyActive(InputRow.Key.SNEAK)) {
            k |= FastMovement.SNEAK;
        }
        if (row.isKeyActive(InputRow.Key.SPRINT)) {
            k |= FastMovement.SPRINT;
        }
        return k;
    }

    private double[][] trace(List<InputRow> rows) {
        Movement189 tracer = new Movement189(world);
        FastSimulator sim = new FastSimulator(tracer);
        sim.restoreCheckpoint(start);
        double[][] out = new double[rows.size() + 1][];
        out[0] = new double[]{sim.player().posX, sim.player().posY, sim.player().posZ};
        for (int i = 0; i < rows.size(); i++) {
            sim.applyInput(rows.get(i));
            tracer.world(worldAt(i));
            sim.tick();
            out[i + 1] = new double[]{sim.player().posX, sim.player().posY, sim.player().posZ};
        }
        return out;
    }

    private double[][] trace(FastPlayer origin, int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        Movement189 movement = new Movement189(world);
        double[][] out = new double[keys.length + 1][];
        out[0] = new double[]{p.posX, p.posY, p.posZ};
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            out[i + 1] = new double[]{p.posX, p.posY, p.posZ};
        }
        return out;
    }

    public List<InputRow> rows(int[] keys, float[] yaws) {
        float startYaw = origin().yaw;
        for (int mode = HOLD; mode <= LOCKED; mode++) {
            List<InputRow> rows = build(keys, yaws, startYaw, mode);
            if (lands(rows)) {
                return rows;
            }
        }
        return null;
    }

    public boolean lands(List<InputRow> rows) {
        Movement189 movement = new Movement189(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        int tick = 0;
        for (InputRow row : rows) {
            sim.applyInput(row);
            movement.world(worldAt(tick++));
            sim.tick();
        }
        return goal.reached(RouteProbe.read(sim));
    }

    private FastPlayer origin() {
        FastPlayer p = ((FastSimulator.State) start).player.copy();
        if (template != null) {
            p.speed = template.getSpeedAmplifier();
            p.jumpBoost = template.getJumpBoostAmplifier();
            p.slowness = template.getSlownessAmplifier();
        }
        return p;
    }

    private WaveSearch.Goal reach() {
        AABB r = goal.region();
        final double x0 = r.min.x - EDGE;
        final double x1 = r.max.x + EDGE;
        final double z0 = r.min.z - EDGE;
        final double z1 = r.max.z + EDGE;
        final double y0 = r.min.y - HEIGHT_SLACK;
        final double y1 = r.max.y + HEIGHT_SLACK;
        return new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer p) {
                if (!p.onGround || p.posX < x0 || p.posX > x1 || p.posZ < z0 || p.posZ > z1 || p.posY < y0 || p.posY > y1) {
                    return false;
                }
                return goal.reached(probe(p));
            }
        };
    }

    private double[] box(FastPlayer origin) {
        AABB r = goal.region();
        double x0 = finite(r.min.x, origin.posX);
        double x1 = finite(r.max.x, origin.posX);
        double z0 = finite(r.min.z, origin.posZ);
        double z1 = finite(r.max.z, origin.posZ);
        double low = finite(r.min.y, origin.posY);
        double high = finite(r.max.y, origin.posY);
        double y = origin.posY < low ? low : (origin.posY > high ? high : origin.posY);
        return new double[]{x0, x1, z0, z1, y};
    }

    private static double finite(double v, double fallback) {
        return Double.isInfinite(v) || Double.isNaN(v) ? fallback : v;
    }

    private static RouteProbe probe(FastPlayer p) {
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, null, p.yaw);
    }

    private List<InputRow> build(int[] keys, float[] yaws, float startYaw, int mode) {
        List<InputRow> rows = new ArrayList<InputRow>(keys.length);
        float facing = startYaw;
        for (int i = 0; i < keys.length; i++) {
            InputRow row = new InputRow();
            if (template != null) {
                row.copyEffectsFrom(template);
                row.setHotbarSlot(template.getHotbarSlot());
            }
            int k = keys[i];
            row.setKeyActive(InputRow.Key.W, (k & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.S, (k & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.A, (k & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.D, (k & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (k & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SNEAK, (k & FastMovement.SNEAK) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (k & FastMovement.SPRINT) != 0);
            if (mode == LOCKED) {
                row.setYaw(Float.valueOf(yaws[i]));
                row.setYawLocked(true);
            } else if (mode == TURN || (k & MOVE_KEYS) != 0) {
                float delta = turn(facing, yaws[i]);
                row.setYaw(delta == 0f ? null : Float.valueOf(delta));
                facing += delta;
            }
            rows.add(row);
        }
        return rows;
    }

    private static float turn(float facing, float target) {
        double want = target;
        while (want - facing > 180.0) {
            want -= 360.0;
        }
        while (want - facing < -180.0) {
            want += 360.0;
        }
        float goalYaw = (float) want;
        float delta = (float) (want - facing);
        if (facing + delta == goalYaw) {
            return delta;
        }
        float up = delta;
        float down = delta;
        for (int i = 0; i < NUDGES; i++) {
            up = Math.nextUp(up);
            if (facing + up == goalYaw) {
                return up;
            }
            down = Math.nextAfter(down, Double.NEGATIVE_INFINITY);
            if (facing + down == goalYaw) {
                return down;
            }
        }
        return delta;
    }
}
