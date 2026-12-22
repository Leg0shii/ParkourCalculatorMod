package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.function.BooleanSupplier;

final class WindowTail {

    private static final double[] SHIFTS = {0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.2, 0.3};
    private static final double[] PUSHES = {0.002, 0.005, 0.01, 0.02, 0.05, 0.1};
    private static final double SAFE = Double.parseDouble(System.getProperty("pkc.route.tailSafe", "0.6"));
    private static final double LEARN = Double.parseDouble(System.getProperty("pkc.route.tailLearn", "0.7"));
    private static final double CLOSEST = 1.0e-4;
    private static final double FAR = 1.0e6;
    private static final int REPAIRS = Integer.getInteger("pkc.route.tailRepairs", 8);
    private static final long REPAIR_REPLAYS = Long.getLong("pkc.route.tailReplays", 5000L);
    private static final long REPAIR_NANOS = 2_000_000_000L;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer start;
    private final int[] keys;
    private final float[] yaws;
    private final WaveSearch.Goal goal;
    private final double[] goalRect;
    private final double goalHeight;
    private final BooleanSupplier cancelled;
    private final Movement189 movement;
    private WindowRows.Target target;
    private int repairs;
    int asked;
    int fits;
    int mended;
    int refused;
    int learned;
    long ticks;
    int[] landedKeys;
    float[] landedYaws;

    WindowTail(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal,
               double[] goalRect, double goalHeight, BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.start = start;
        this.keys = keys;
        this.yaws = yaws;
        this.goal = goal;
        this.goalRect = goalRect;
        this.goalHeight = goalHeight;
        this.cancelled = cancelled;
        this.movement = Movement189.on(world);
    }

    WindowRows.Target target(int tick) {
        if (!lands(start, tick)) {
            return null;
        }
        double[] place = {reach(tick, -1, 0, false), reach(tick, 1, 0, false), reach(tick, 0, -1, false), reach(tick, 0, 1, false)};
        double[] push = {reach(tick, -1, 0, true), reach(tick, 1, 0, true), reach(tick, 0, -1, true), reach(tick, 0, 1, true)};
        target = new WindowRows.Target(new double[]{start.posX - place[0], start.posX + place[1],
                start.posZ - place[2], start.posZ + place[3]});
        target.motion = new double[]{start.motionX - push[0], start.motionX + push[1],
                start.motionZ - push[2], start.motionZ + push[3]};
        if (!start.onGround) {
            int axis = start.motionX == 0.0 ? 0 : 2;
            double[] rect = target.rects.get(0);
            rect[axis] = -FAR;
            rect[axis + 1] = FAR;
            target.motion[axis] = -FAR;
            target.motion[axis + 1] = FAR;
        }
        return target;
    }

    private double reach(int tick, int dx, int dz, boolean motion) {
        double kept = 0.0;
        for (double size : motion ? PUSHES : SHIFTS) {
            FastPlayer p = start.copy();
            if (motion) {
                p.motionX += dx * size;
                p.motionZ += dz * size;
            } else {
                movement.setPosition(p, p.posX + dx * size, p.posY, p.posZ + dz * size);
            }
            if (!lands(p, tick)) {
                break;
            }
            kept = size;
        }
        return Math.max(SHIFTS[0], SAFE * kept);
    }

    private boolean lands(FastPlayer from, int tick) {
        FastPlayer p = from.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(tick + i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            ticks++;
            if (goal.reached(p)) {
                landedKeys = Arrays.copyOf(keys, i + 1);
                landedYaws = Arrays.copyOf(yaws, i + 1);
                return true;
            }
        }
        return false;
    }

    String note() {
        return asked == 0 ? "" : ", tail asked " + asked + " fits " + fits + " mended " + mended + " refused " + refused + " learned " + learned;
    }

    private void learn(FastPlayer from, int tick) {
        if (target == null || LEARN <= 0.0) {
            return;
        }
        double[] rect = target.rects.get(0);
        double[] was = {start.posX, start.posZ, start.motionX, start.motionZ};
        double[] now = {from.posX, from.posZ, from.motionX, from.motionZ};
        boolean one = false;
        for (int k = 0; k < 4; k++) {
            FastPlayer p = from.copy();
            if (k < 2) {
                movement.setPosition(p, k == 0 ? was[0] : p.posX, p.posY, k == 1 ? was[1] : p.posZ);
            } else if (k == 2) {
                p.motionX = was[2];
            } else {
                p.motionZ = was[3];
            }
            if (lands(p, tick)) {
                one = true;
                tighten(k < 2 ? rect : target.motion, 2 * (k % 2), was[k], now[k]);
            }
        }
        if (!one) {
            for (int k = 0; k < 4; k++) {
                tighten(k < 2 ? rect : target.motion, 2 * (k % 2), was[k], now[k]);
            }
        }
        learned++;
    }

    private static void tighten(double[] box, int side, double was, double now) {
        double gap = Math.max(CLOSEST, LEARN * Math.abs(now - was));
        if (now < was) {
            box[side] = Math.max(box[side], was - gap);
        } else {
            box[side + 1] = Math.min(box[side + 1], was + gap);
        }
    }

    boolean finish(FastPlayer from, int tick) {
        if (from.onGround != start.onGround || !from.onGround && !WindowScene.holds(from)) {
            return false;
        }
        asked++;
        if (lands(from, tick)) {
            fits++;
            return true;
        }
        learn(from, tick);
        if (repairs++ >= REPAIRS || cancelled.getAsBoolean()) {
            refused++;
            return false;
        }
        LandRepair.Config config = new LandRepair.Config();
        config.x0 = goalRect[0];
        config.x1 = goalRect[1];
        config.z0 = goalRect[2];
        config.z1 = goalRect[3];
        config.height = goalHeight;
        config.maxReplays = REPAIR_REPLAYS;
        config.budgetNanos = REPAIR_NANOS;
        config.cancelled = cancelled;
        FastWorld[] later = worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(tick, worlds.length - 1), worlds.length);
        LandRepair.Result result = LandRepair.repair(later == null ? world : later[0], later, from, keys, yaws, goal, config);
        ticks += result.ticksRun;
        if (!result.landed) {
            return false;
        }
        mended++;
        landedKeys = result.keys;
        landedYaws = result.yaws;
        return true;
    }
}
