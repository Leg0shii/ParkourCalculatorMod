package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RouteWarmup {

    public static final long DEFAULT_NANOS = 4_000_000_000L;
    private static final long SLICE_NANOS = 100_000_000L;
    private static final int[][] COURSES = {{4, 0, 1}, {6, 1, 2}, {9, 3, 3}};
    private static final int FIELDS = 12;

    private RouteWarmup() {
    }

    public static boolean enabled() {
        return !"false".equals(System.getProperty("pkc.route.warmup"));
    }

    public static int threads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    public static int run(long budgetNanos, int threads, AtomicBoolean cancel) {
        long end = System.nanoTime() + budgetNanos;
        int found = 0;
        fields(end, cancel);
        for (int round = 0; System.nanoTime() < end && !cancel.get(); round++) {
            int[] course = COURSES[round % COURSES.length];
            long share = Math.max(SLICE_NANOS, (end - System.nanoTime()) / Math.max(1, COURSES.length - round));
            try {
                if (once(course, Math.min(end, System.nanoTime() + share), Math.max(1, threads), cancel)) {
                    found++;
                }
            } catch (Exception e) {
                return found;
            }
        }
        return found;
    }

    private static void fields(long end, AtomicBoolean cancel) {
        int[] course = COURSES[0];
        BlockGrid grid = grid(world(course));
        AABB goal = new AABB(new Vec3dCore(course[0], course[1] + 1.0, course[2]), new Vec3dCore(course[0] + 1.0, course[1] + 1.0, course[2] + 1.0));
        for (int i = 0; i < FIELDS && System.nanoTime() < end && !cancel.get(); i++) {
            DistanceField.build(grid, new Vec3dCore(0.5, 1.0, 0.5), goal, 16, 24, new DistanceField.Costs());
        }
    }

    private static boolean once(int[] course, long end, int threads, final AtomicBoolean cancel) throws Exception {
        FastWorld world = world(course);
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(0.5, 1.0, 0.5));
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        Checkpoint start = sim.saveCheckpoint();
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, course[0] - 0.3, course[0] + 1.3, false, false));
        rows.add(Constraint.range(Constraint.Field.Z, course[2] - 0.3, course[2] + 1.3, false, false));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, course[1] + 1.0));
        ConstraintGoal goal = new ConstraintGoal(rows, course[1] + 1.0);
        DistanceField field = DistanceField.build(grid(world), new Vec3dCore(0.5, 1.0, 0.5), goal.region(), 8, 4,
                new DistanceField.Costs());
        RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = 120;
        config.beamWidth = 400;
        config.holdTicks = new int[]{4, 8};
        config.groupMargin = 15.0;
        config.nearMisses = 200;
        config.nearMissRadius = 0.5;
        config.field = field;
        InputRow template = new InputRow();
        RouteSearch search = new RouteSearch(sim, start, 0, template, goal, config, null);
        List<Simulator> workers = new ArrayList<Simulator>();
        for (int i = 0; i < threads; i++) {
            workers.add(new FastSimulator(new Movement189(world)));
        }
        search.setWorkers(workers);
        final WaveRoute wave = new WaveRoute(world, start, goal, field, template).threads(threads);
        RouteLander lander = new RouteLander(wave, Math.min(3, threads));
        final long hardEnd = end;
        final AtomicBoolean done = new AtomicBoolean();
        Thread watch = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!done.get()) {
                    if (cancel.get() || System.nanoTime() >= hardEnd) {
                        wave.cancel();
                        return;
                    }
                    try {
                        Thread.sleep(20L);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "pkc-route-warmup-watch");
        watch.setDaemon(true);
        watch.start();
        try {
            return course(search, lander, wave, end, threads, cancel);
        } finally {
            done.set(true);
            watch.interrupt();
        }
    }

    private static boolean course(RouteSearch search, RouteLander lander, WaveRoute wave, long end, int threads,
                                  AtomicBoolean cancel) throws Exception {
        List<InputRow> route = null;
        try {
            long searchEnd = System.nanoTime() + (end - System.nanoTime()) / 2;
            while (System.nanoTime() < searchEnd && !cancel.get()) {
                RouteSearch.Status status = search.run(SLICE_NANOS);
                lander.offer(search.nearMisses());
                if (status == RouteSearch.Status.FOUND) {
                    route = search.rows();
                    break;
                }
                if (status != RouteSearch.Status.RUNNING) {
                    break;
                }
            }
            if (route == null) {
                route = lander.best();
            }
        } finally {
            search.cancel();
            search.run(1_000_000L);
            lander.close();
        }
        if (route == null || cancel.get()) {
            return false;
        }
        long left = end - System.nanoTime();
        if (left > SLICE_NANOS) {
            List<InputRow> cut = wave.unloop(route, threads, left / 6);
            if (cut != null) {
                route = cut;
            }
        }
        left = end - System.nanoTime();
        if (left > SLICE_NANOS && !cancel.get()) {
            List<InputRow> shorter = wave.guided(route, threads, left * 2 / 3);
            if (shorter != null) {
                route = shorter;
            }
        }
        if (System.nanoTime() < end && !cancel.get()) {
            wave.calm(route, true);
        }
        return true;
    }

    private static FastWorld world(int[] course) {
        FastWorld world = new FastWorld(-6, 0, -10, 18, 12, 10);
        BlockKind stone = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
        BlockKind slab = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
        BlockKind ladder = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
        BlockKind water = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
        for (int x = -6; x <= 18; x++) {
            for (int z = -10; z <= 10; z++) {
                world.set(x, 0, z, stone);
            }
        }
        for (int x = 2; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                world.set(x, 0, z, water);
            }
        }
        world.set(5, 1, 1, slab);
        world.set(5, 1, -1, stone);
        int gx = course[0];
        int gy = course[1];
        int gz = course[2];
        for (int y = 1; y <= gy; y++) {
            world.set(gx, y, gz, stone);
            world.set(gx - 1, y, gz, ladder);
        }
        world.set(gx - 3, Math.max(1, gy - 1), gz, stone);
        return world;
    }

    private static BlockGrid grid(final FastWorld world) {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                if (k.has(BlockKind.LADDER)) return Kind.CLIMB;
                if (k.has(BlockKind.LAVA)) return Kind.SOLID;
                List<AABB> b = boxes(x, y, z);
                if (!b.isEmpty()) return BlockGrid.classify(b, x, y, z);
                if (k.has(BlockKind.WATER)) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                List<AABB> out = new ArrayList<AABB>();
                for (int i = 0; i < k.boxCount; i++) {
                    out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                            new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
                }
                return out;
            }
        };
    }
}
