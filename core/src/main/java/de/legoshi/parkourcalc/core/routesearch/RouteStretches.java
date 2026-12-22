package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

final class RouteStretches {

    private static final int SHORTEST = 5;
    private static final int LONGEST = Integer.getInteger("pkc.route.stretchLongest", 48);
    private static final int MOST_HOPS = 4;
    private static final long SLICE_WORK = Long.getLong("pkc.route.stretchWork", 50_000L);
    private static final long MOST_WORK = 1_000_000_000L;
    private static final int TRIES = 8;
    private static final double WIDE = 1.0e6;
    private static final double STILL = 5.0;
    private static final boolean TALKS = Boolean.getBoolean("pkc.route.stretchNote");

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final RouteGoal goal;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] states;
    private final BooleanSupplier over;
    private final BiConsumer<int[], float[]> onRoute;
    private final List<Stretch> stretches = new ArrayList<Stretch>();

    RouteStretches(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, int[] keys, float[] yaws, BooleanSupplier over, BiConsumer<int[], float[]> onRoute) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.keys = keys;
        this.yaws = yaws;
        this.over = over;
        this.onRoute = onRoute;
        states = play(origin);
        double[] rough = new double[keys.length + 1];
        float before = origin.yaw;
        for (int t = 0; t < keys.length; t++) {
            rough[t + 1] = rough[t] + Math.abs(PlanCalm.wrap(yaws[t] - before));
            before = yaws[t];
        }
        List<Integer> joints = joints();
        for (int i = 0; i < joints.size(); i++) {
            for (int j = i + 1; j < joints.size() && j <= i + MOST_HOPS; j++) {
                int from = joints.get(i);
                int to = joints.get(j);
                double turn = rough[to] - rough[from];
                if (to - from >= SHORTEST && to - from <= LONGEST && turn > STILL && (to == keys.length || states[to].onGround)) {
                    stretches.add(new Stretch(from, to, turn));
                }
            }
        }
    }

    boolean step() {
        Stretch next = null;
        for (Stretch s : stretches) {
            next = !s.done && (next == null || s.rank() < next.rank()) ? s : next;
        }
        if (next == null) {
            return false;
        }
        next.slice();
        return true;
    }

    String note() {
        StringBuilder out = new StringBuilder();
        int landed = 0;
        for (Stretch s : stretches) {
            landed += s.landed;
            if (TALKS) {
                out.append(String.format(Locale.ROOT, "%n [%d-%d turn %.0f%s: %d land in %.2f s%s %d tries; %s]", s.from, s.to, s.turn, s.done ? " done" : "", s.landed, s.nanos / 1.0e9,
                        s.tail == null ? "" : " " + s.reach, s.tries, s.search == null ? "" : s.search.note()));
            }
        }
        return String.format(Locale.ROOT, "%d stretches %d land%s", stretches.size(), landed, out);
    }

    private FastWorld worldAt(int tick) {
        return worlds == null || worlds.length == 0 ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private FastPlayer[] play(FastPlayer origin) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private List<Integer> joints() {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0);
        for (int t = 1; t < keys.length; t++) {
            boolean lands = states[t].onGround && !states[t - 1].onGround;
            boolean grabs = !states[t].onGround && hangs(states[t]) && !hangs(states[t - 1]);
            if (lands || grabs) {
                out.add(t);
            }
        }
        out.add(keys.length);
        return out;
    }

    private static boolean hangs(FastPlayer p) {
        return WindowScene.holds(p) || WindowScene.kicked(p);
    }

    private final class Stretch {
        final int from;
        final int to;
        final double turn;
        PlanSearch search;
        WindowTail tail;
        String reach = "";
        long nanos;
        long used;
        int landed;
        int tries;
        boolean done;

        Stretch(int from, int to, double turn) {
            this.from = from;
            this.to = to;
            this.turn = turn;
        }

        double rank() {
            return (nanos + 1.0e6 * (to - from)) / turn;
        }

        void slice() {
            long began = System.nanoTime();
            if (search == null && !open()) {
                done = true;
            } else {
                long worked = search.work();
                PlanSearch.Result hit = search.slice(Math.max(SLICE_WORK, used));
                used += search.work() - worked;
                done = !hit.found && search.idle();
            }
            nanos += System.nanoTime() - began;
        }

        private boolean open() {
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxWork = MOST_WORK;
            c.slices = true;
            c.siblings = true;
            c.leastTicks = to - from;
            c.maxTicks = to - from;
            c.cancelled = over;
            c.onRoute = this::joined;
            RouteGoal aim = goal;
            if (to < keys.length) {
                tail = tail();
                WindowRows.Target target = tail.target(to);
                if (target == null) {
                    return false;
                }
                double[] rect = target.rects.get(0);
                reach = String.format(Locale.ROOT, "reach %.3f %.3f push %.3f %.3f", rect[1] - rect[0], rect[3] - rect[2], target.motion[1] - target.motion[0], target.motion[3] - target.motion[2]);
                FastPlayer last = states[to - 1];
                double height = states[to].posY;
                aim = new Joint(new AABB(new Vec3dCore(Math.min(rect[0], last.posX), height, Math.min(rect[2], last.posZ)),
                        new Vec3dCore(Math.max(rect[1], last.posX), height, Math.max(rect[3], last.posZ))));
                c.end = new Onto(this, target);
            }
            FastWorld[] later = worlds == null || worlds.length == 0 ? null : Arrays.copyOfRange(worlds, Math.min(from, worlds.length - 1), worlds.length);
            search = new PlanSearch(worldAt(from), later, states[from], aim, c);
            return true;
        }

        private WindowTail tail() {
            AABB r = goal.region();
            return new WindowTail(world, worlds, states[to], Arrays.copyOfRange(keys, to, keys.length), Arrays.copyOfRange(yaws, to, keys.length), WaveRoute.reach(goal),
                    new double[]{finite(r.min.x, -WIDE), finite(r.max.x, WIDE), finite(r.min.z, -WIDE), finite(r.max.z, WIDE)}, r.min.y, over);
        }

        private boolean closes(FastPlayer player) {
            tries++;
            tail = tries % TRIES == 0 ? tail() : tail;
            return tail.finish(player, to);
        }

        private void joined(int[] between, float[] turns) {
            landed++;
            int rest = tail == null ? 0 : tail.landedKeys.length;
            if (from + between.length + rest != keys.length) {
                return;
            }
            int[] outKeys = Arrays.copyOf(keys, keys.length);
            float[] outYaws = Arrays.copyOf(yaws, keys.length);
            System.arraycopy(between, 0, outKeys, from, between.length);
            System.arraycopy(turns, 0, outYaws, from, between.length);
            if (rest > 0) {
                System.arraycopy(tail.landedKeys, 0, outKeys, to, rest);
                System.arraycopy(tail.landedYaws, 0, outYaws, to, rest);
            }
            onRoute.accept(outKeys, outYaws);
        }
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private static final class Joint implements RouteGoal {
        private final AABB region;

        Joint(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return false;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private static final class Onto implements PlanSearch.End {
        private final Stretch stretch;
        private final WindowRows.Target target;

        Onto(Stretch stretch, WindowRows.Target target) {
            this.stretch = stretch;
            this.target = target;
        }

        @Override
        public WindowRows.Target target() {
            return target;
        }

        @Override
        public boolean finish(FastPlayer player, int tick) {
            return stretch.from + tick == stretch.to && stretch.closes(player);
        }
    }
}
