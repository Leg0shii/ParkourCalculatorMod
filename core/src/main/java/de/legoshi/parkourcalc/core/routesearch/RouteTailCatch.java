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

final class RouteTailCatch {

    static final double[] HEIGHTS = {0.1, 0.35, 0.6, 0.85};
    private static final double EDGE = 0.02;
    private static final double SIDE = 0.31;
    private static final double LEVEL = 1.0e-3;
    private static final int REST_TICKS = 2;

    private final FastWorld[] worlds;
    private final int x;
    private final int y;
    private final int z;
    private final double high;

    RouteTailCatch(FastWorld[] worlds, int x, int y, int z, double high) {
        this.worlds = worlds;
        this.x = x;
        this.y = y;
        this.z = z;
        this.high = high;
    }

    PlanSearch search(FastPlayer from, int most, BooleanSupplier stopped, RouteChainGrab.Caught caught) {
        Map<FastWorld, FastWorld> stepped = new IdentityHashMap<FastWorld, FastWorld>();
        FastWorld[] later = new FastWorld[Math.min(worlds.length, most + REST_TICKS)];
        for (int i = 0; i < later.length; i++) {
            later[i] = stepped.computeIfAbsent(worlds[i], this::stepped);
        }
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = most;
        c.cancelled = stopped;
        c.pauses = true;
        c.threads = 1;
        c.maxWork = Long.MAX_VALUE;
        c.accepts = (keys, yaws) -> {
            replay(from, keys, yaws, caught);
            return false;
        };
        return new PlanSearch(later[0], later, from.copy(), new Rung(), c);
    }

    private FastWorld worldAt(int tick) {
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    private FastWorld stepped(FastWorld world) {
        FastWorld out = world.copy();
        out.set(x, y, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{SIDE, 0, SIDE, 1 - SIDE, high, 1 - SIDE}));
        return out;
    }

    private void replay(FastPlayer from, int[] keys, float[] yaws, RouteChainGrab.Caught caught) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worldAt(0));
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            if (holds(worldAt(i), p)) {
                caught.at(p.copy(), Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1));
                return;
            }
        }
    }

    private boolean holds(FastWorld world, FastPlayer p) {
        return !p.onGround && p.posX > x && p.posX < x + 1.0 && p.posZ > z && p.posZ < z + 1.0 && world.at(x, (int) Math.floor(p.posY), z).has(BlockKind.LADDER);
    }

    private final class Rung implements RouteGoal {
        private final AABB region = new AABB(new Vec3dCore(x + EDGE, y + high, z + EDGE), new Vec3dCore(x + 1.0 - EDGE, y + high, z + 1.0 - EDGE));

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - y - high) < LEVEL && probe.position.x >= region.min.x && probe.position.x <= region.max.x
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
