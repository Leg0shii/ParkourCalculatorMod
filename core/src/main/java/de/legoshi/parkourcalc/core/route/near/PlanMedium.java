package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

public final class PlanMedium {

    private static final int HEADINGS = 24;
    private static final int[] KEYS = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP};
    private static final int MOST_WAYS = 8;
    private static final int NEARER = 4;
    private static final double FASTEST = 0.3;
    private static final double CLIMBING = 6.0;
    private static final int LONGEST_FALL = 60;

    public static final class Way {
        public final FastPlayer player;
        public final int ticks;
        final int keys;
        final double heading;
        final double rank;

        Way(FastPlayer player, int ticks, int keys, double heading, double rank) {
            this.player = player;
            this.ticks = ticks;
            this.keys = keys;
            this.heading = heading;
            this.rank = rank;
        }

        public int[] keys(int[] after) {
            int[] all = new int[ticks + after.length];
            Arrays.fill(all, 0, ticks, keys);
            System.arraycopy(after, 0, all, ticks, after.length);
            return all;
        }

        public float[] yaws(float[] after) {
            float[] all = new float[ticks + after.length];
            Arrays.fill(all, 0, ticks, (float) heading);
            System.arraycopy(after, 0, all, ticks, after.length);
            return all;
        }
    }

    private final WindowScene.Timeline world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final PlanSearch.Config config;
    private final PlanSearch.Result result;
    private final IntSupplier shorterThan;
    private int limit;

    PlanMedium(WindowScene.Timeline world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, PlanSearch.Config config, PlanSearch.Result result, IntSupplier shorterThan) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin;
        this.goal = goal;
        this.config = config;
        this.result = result;
        this.shorterThan = shorterThan;
        this.limit = config.maxTicks;
    }

    public static boolean holds(FastPlayer p) {
        return p.inWeb || (p.medium & Movement189.MEDIUM_LAVA) != 0;
    }

    public static Way nearest(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal) {
        PlanSearch.Config config = new PlanSearch.Config();
        WindowScene.Timeline worlds = t -> timeline == null ? world : timeline[Math.min(t, timeline.length - 1)];
        PlanMedium medium = new PlanMedium(worlds, timeline, origin, goal, config, null, null);
        Way best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Way way : medium.ways()) {
            double rank = medium.landing(way);
            if (best == null || rank < least) {
                best = way;
                least = rank;
            }
        }
        return best;
    }

    private List<Way> ways() {
        List<Way> ways = new ArrayList<Way>();
        for (int keys : KEYS) {
            for (int i = 0; i < HEADINGS; i++) {
                add(ways, keys, i * 360.0 / HEADINGS - 180.0);
            }
        }
        return ways;
    }

    void run() {
        List<Way> ways = ways();
        result.covered = !ways.isEmpty();
        result.note = ways.isEmpty() ? "not covered: no way out of the web or lava" : "";
        Way best = tried(ways, null);
        if (best != null) {
            List<Way> near = new ArrayList<Way>();
            double step = 360.0 / HEADINGS / (NEARER + 1);
            for (int i = 1; i <= NEARER; i++) {
                add(near, best.keys, best.heading + i * step);
                add(near, best.keys, best.heading - i * step);
            }
            tried(near, best);
        }
    }

    private Way tried(List<Way> ways, Way best) {
        ways.sort(Comparator.comparingDouble(w -> w.rank));
        Way out = best;
        for (int i = 0; i < Math.min(MOST_WAYS, ways.size()) && !config.cancelled.getAsBoolean(); i++) {
            out = search(ways.get(i)) ? ways.get(i) : out;
        }
        return out;
    }

    private void add(List<Way> ways, int keys, double heading) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(world.at(0));
        for (int t = 0; t < limit; t++) {
            p.yaw = (float) heading;
            movement.world(world.at(t));
            movement.tick(p, keys);
            if (!holds(p)) {
                p.medium &= ~Movement189.MEDIUM_WEB;
                ways.add(new Way(p, t + 1, keys, heading, t + 1 + left(p) / FASTEST));
                return;
            }
        }
    }

    private double landing(Way way) {
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < HEADINGS; i++) {
            FastPlayer p = way.player.copy();
            Movement189 movement = Movement189.on(world.at(way.ticks));
            p.yaw = (float) (i * 360.0 / HEADINGS - 180.0);
            for (int t = 0; t < LONGEST_FALL && !p.onGround && !p.inWater; t++) {
                movement.world(world.at(way.ticks + t));
                movement.tick(p, KEYS[0]);
                if (p.onGround || p.inWater) {
                    least = Math.min(least, way.ticks + t + left(p) / FASTEST + Math.max(0.0, goal.region().min.y - p.posY) * CLIMBING);
                }
            }
        }
        return least;
    }

    private double left(FastPlayer p) {
        AABB r = goal.region();
        return Far.of(outside(p.posX, r.min.x, r.max.x), outside(p.posZ, r.min.z, r.max.z)) + Math.max(0.0, r.min.y - p.posY);
    }

    private static double outside(double v, double low, double high) {
        return Math.max(0.0, Math.max(low - v, v - high));
    }

    private boolean search(Way way) {
        limit = Math.min(limit, shorterThan.getAsInt() - 1);
        if (way.ticks >= limit) {
            return false;
        }
        AtomicBoolean gained = new AtomicBoolean();
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = config.maxWork / MOST_WAYS;
        c.threads = config.threads;
        c.cancelled = config.cancelled;
        c.maxTicks = limit - way.ticks;
        c.onRoute = (keys, yaws) -> {
            gained.set(true);
            take(way, keys, yaws);
        };
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(way.ticks, timeline.length - 1), timeline.length);
        PlanSearch.Result r = new PlanSearch(world.at(way.ticks), later, way.player, goal, c).run();
        result.work += r.work;
        result.sims += r.sims;
        result.note += way.ticks + " out: " + r.note + " / ";
        return gained.get();
    }

    private synchronized void take(Way way, int[] keys, float[] yaws) {
        int n = way.ticks + keys.length;
        if (n > limit || result.found && n >= result.ticks) {
            return;
        }
        int[] allKeys = way.keys(keys);
        float[] allYaws = way.yaws(yaws);
        result.found = true;
        result.ticks = n;
        result.keys = allKeys;
        result.yaws = allYaws;
        limit = n - 1;
        if (config.onRoute != null) {
            config.onRoute.accept(allKeys, allYaws);
        }
    }
}
