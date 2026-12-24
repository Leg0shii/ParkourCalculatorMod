package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteChainGrab {

    interface Caught {
        void at(FastPlayer player, int[] keys, float[] yaws);

        default void held(FastPlayer player, int[] keys, float[] yaws) {
        }
    }

    private static final double HALF = 0.5;
    private static final double REST = 0.3;
    private static final double LEAST_HIGH = 0.05;
    private static final double JUMP = 0.42;
    private static final double LOWER = 0.1;
    private static final double REACH = 1.2;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double NARROWER = 0.75;
    private static final double NARROWEST = 0.01;
    private static final int WEST = 0;
    private static final int EAST = 1;
    private static final int NORTH = 2;
    private static final int SOUTH = 3;
    private static final int MOST_TIMES = 6;
    private static final double INSIDE = 0.002;
    private static final double SLIDE = 0.3;
    static final double QUARTER = 0.25;
    private static final int SPARE = 14;
    private static final int LATER = 14;
    private static final int CLIMBS = 24;
    private static final int REST_TICKS = 2;

    private final FastWorld[] worlds;
    private final int x;
    private final int y;
    private final int z;
    private final double floor;
    private final double high;
    private final double[] open;
    private final int times;
    private final int extra;
    private final double[] spot;
    private double[] seen;
    private boolean stands;

    RouteChainGrab(FastWorld[] worlds, int x, int y, int z, double floor) {
        this(worlds, x, y, z, floor, null);
    }

    RouteChainGrab(FastWorld[] worlds, int x, int y, int z, double floor, double[] spot) {
        this(worlds, x, y, z, floor, high(floor - y), new double[]{REST, REST, REST, REST}, 0, 0, spot);
    }

    private RouteChainGrab(FastWorld[] worlds, int x, int y, int z, double floor, double high, double[] open, int times, int extra, double[] spot) {
        this.worlds = worlds;
        this.x = x;
        this.y = y;
        this.z = z;
        this.floor = floor;
        this.high = high;
        this.open = open;
        this.times = times;
        this.extra = extra;
        this.spot = spot;
    }

    RouteChainGrab narrower() {
        return seen == null || times >= MOST_TIMES ? null : new RouteChainGrab(worlds, x, y, z, floor, high, seen, times + 1, extra, spot);
    }

    RouteChainGrab after(PlanSearch search) {
        boolean early = stands && seen == null && times == 0 && extra < LATER && search.sims() == 0L;
        return early ? new RouteChainGrab(worlds, x, y, z, floor, high, open, 0, LATER, spot) : narrower();
    }

    RouteChainGrab lower() {
        double low = falling(floor - y);
        boolean lowest = !worlds[0].at(x, y - 1, z).has(BlockKind.LADDER);
        return lowest && low < high - LOWER ? new RouteChainGrab(worlds, x, y, z, floor, low, open, 0, 0, spot) : null;
    }

    static boolean above(double floor) {
        return floor + REACH < HALF;
    }

    static double high(double floor) {
        return above(floor) || past(floor) ? falling(floor) : HALF;
    }

    private static boolean past(double floor) {
        double height = floor;
        double speed = JUMP;
        while (speed > 0.0 || height >= HALF) {
            height += speed;
            speed = (speed - GRAVITY) * DRAG;
        }
        return height < 0.0;
    }

    private static double falling(double floor) {
        double height = floor;
        double speed = JUMP;
        while (speed > 0.0 || height + speed >= 0.0) {
            double next = (speed - GRAVITY) * DRAG;
            if (speed < 0.0 && height + speed < 1.0 && height + speed + next < 0.0) {
                return Math.max(LEAST_HIGH, Math.min(1.0 - LEAST_HIGH, height + HALF * speed));
            }
            height += speed;
            speed = next;
        }
        return HALF;
    }

    PlanSearch search(FastPlayer from, int least, boolean lands, BooleanSupplier stopped, Caught caught) {
        Map<FastWorld, FastWorld> stepped = new IdentityHashMap<FastWorld, FastWorld>();
        PlanSearch.Config c = new PlanSearch.Config();
        stands = lands;
        c.maxTicks = least + (lands ? SPARE + extra : CLIMBS);
        FastWorld[] later = new FastWorld[Math.min(worlds.length, c.maxTicks + REST_TICKS)];
        for (int i = 0; i < later.length; i++) {
            later[i] = stepped.computeIfAbsent(worlds[i], this::stepped);
        }
        c.cancelled = stopped;
        c.slices = true;
        c.threads = 1;
        c.onRoute = (keys, yaws) -> {
            if (!replay(from, keys, yaws, caught)) {
                miss(later, from, keys, yaws);
            }
        };
        return new PlanSearch(later[0], later, from.copy(), new Rung(from), c);
    }

    private static void tick(Movement189 movement, FastWorld[] worlds, FastPlayer p, int i, int keys, float yaw) {
        p.yaw = yaw;
        movement.world(worlds[Math.min(i, worlds.length - 1)]);
        movement.tick(p, keys);
    }

    private FastWorld stepped(FastWorld world) {
        FastWorld out = world.copy();
        out.set(x, y, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{REST - open[WEST], 0, REST - open[NORTH], 1 - REST + open[EAST], high, 1 - REST + open[SOUTH]}));
        return out;
    }

    private boolean replay(FastPlayer from, int[] keys, float[] yaws, Caught caught) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds[0]);
        for (int i = 0; i < keys.length; i++) {
            FastPlayer before = p.copy();
            tick(movement, worlds, p, i, keys[i], yaws[i]);
            if (i > 0 && i + 2 >= keys.length && holds(worlds[Math.min(i, worlds.length - 1)], p)) {
                caught.at(before, Arrays.copyOf(keys, i), Arrays.copyOf(yaws, i));
                caught.held(p, Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1));
                return true;
            }
        }
        return false;
    }

    private void miss(FastWorld[] plates, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(plates[0]);
        for (int i = 0; i < keys.length; i++) {
            double[] off = {x - p.posX, p.posX - x - 1.0, z - p.posZ, p.posZ - z - 1.0};
            tick(movement, plates, p, i, keys[i], yaws[i]);
            if (p.onGround && Math.abs(p.posY - y - high) < 1.0e-3) {
                double[] less = open.clone();
                boolean outside = false;
                for (int side = 0; side < less.length; side++) {
                    if (off[side] > NARROWEST) {
                        less[side] = Math.min(less[side], NARROWER * off[side]);
                        outside = true;
                    }
                }
                seen = outside ? less : null;
                return;
            }
        }
    }

    private boolean holds(FastWorld world, FastPlayer p) {
        return p.posX > x + INSIDE && p.posX < x + 1.0 - INSIDE && p.posZ > z + INSIDE && p.posZ < z + 1.0 - INSIDE && !p.onGround
                && world.at(x, (int) Math.floor(p.posY), z).has(BlockKind.LADDER);
    }

    private final class Rung implements RouteGoal {
        private final AABB region;

        Rung(FastPlayer from) {
            boolean all = spot == null;
            region = new AABB(new Vec3dCore(x + (all ? low(from.posX - x) : Math.max(INSIDE, spot[0] - QUARTER)), y + high, z + (all ? low(from.posZ - z) : Math.max(INSIDE, spot[1] - QUARTER))),
                    new Vec3dCore(x + 1.0 - (all ? low(x + 1.0 - from.posX) : Math.max(INSIDE, 1.0 - spot[0] - QUARTER)), y + high, z + 1.0 - (all ? low(z + 1.0 - from.posZ) : Math.max(INSIDE, 1.0 - spot[1] - QUARTER))));
        }

        private double low(double from) {
            return from > 1.0 ? SLIDE : INSIDE;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - y - high) < 1.0e-3 && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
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
}
