package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteChainGrab {

    interface Caught {
        void at(FastPlayer player, int[] keys, float[] yaws);
    }

    private static final double HALF = 0.5;
    private static final double LEAST_HIGH = 0.05;
    private static final double JUMP = 0.42;
    private static final double LOWER = 0.1;
    private static final double REACH = 1.2;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double SIDE = 0.24;
    private static final double INSIDE = 0.002;
    private static final double SLIDE = 0.3;
    private static final int SPARE = 14;
    private static final int CLIMBS = 24;

    private final FastWorld[] worlds;
    private final int x;
    private final int y;
    private final int z;
    private final double floor;
    private final double high;

    RouteChainGrab(FastWorld[] worlds, int x, int y, int z, double floor) {
        this(worlds, x, y, z, floor, high(floor - y));
    }

    private RouteChainGrab(FastWorld[] worlds, int x, int y, int z, double floor, double high) {
        this.worlds = worlds;
        this.x = x;
        this.y = y;
        this.z = z;
        this.floor = floor;
        this.high = high;
    }

    RouteChainGrab lower() {
        double low = falling(floor - y);
        boolean lowest = !worlds[0].at(x, y - 1, z).has(BlockKind.LADDER);
        return lowest && low < high - LOWER ? new RouteChainGrab(worlds, x, y, z, floor, low) : null;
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

    PlanSearch search(FastPlayer from, int least, BooleanSupplier stopped, Caught caught) {
        Map<FastWorld, FastWorld> stepped = new IdentityHashMap<FastWorld, FastWorld>();
        FastWorld[] later = new FastWorld[worlds.length];
        for (int i = 0; i < worlds.length; i++) {
            later[i] = stepped.computeIfAbsent(worlds[i], this::stepped);
        }
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = least + (from.onGround ? SPARE : CLIMBS);
        c.cancelled = stopped;
        c.slices = true;
        c.threads = 1;
        c.onRoute = (keys, yaws) -> replay(from, keys, yaws, caught);
        return new PlanSearch(later[0], later, from.copy(), new Rung(from), c);
    }

    private static void tick(Movement189 movement, FastWorld[] worlds, FastPlayer p, int i, int keys, float yaw) {
        p.yaw = yaw;
        movement.world(worlds[Math.min(i, worlds.length - 1)]);
        movement.tick(p, keys);
    }

    private FastWorld stepped(FastWorld world) {
        FastWorld out = world.copy();
        out.set(x, y, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{SIDE, 0, SIDE, 1 - SIDE, high, 1 - SIDE}));
        return out;
    }

    private void replay(FastPlayer from, int[] keys, float[] yaws, Caught caught) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds[0]);
        for (int i = 0; i < keys.length; i++) {
            FastPlayer before = p.copy();
            tick(movement, worlds, p, i, keys[i], yaws[i]);
            if (i > 0 && i + 2 >= keys.length && holds(worlds[Math.min(i, worlds.length - 1)], p)) {
                caught.at(before, Arrays.copyOf(keys, i), Arrays.copyOf(yaws, i));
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
            region = new AABB(new Vec3dCore(x + low(from.posX - x), y + high, z + low(from.posZ - z)),
                    new Vec3dCore(x + 1.0 - low(x + 1.0 - from.posX), y + high, z + 1.0 - low(z + 1.0 - from.posZ)));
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
