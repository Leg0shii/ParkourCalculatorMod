package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.RouteWarmupPress;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.concurrent.atomic.AtomicBoolean;

public final class RouteWarmup {

    public static final long DEFAULT_NANOS = Long.getLong("pkc.route.warmupMs", 4000L) * 1_000_000L;
    private static final long SLICE_NANOS = 100_000_000L;
    private static final long IMPROVE_NANOS = 500_000_000L;
    private static final boolean LOG = Boolean.getBoolean("pkc.route.warmupLog");
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);


    private static final BlockKind LIP = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0.2, 0, 0, 1, 1, 1});
    private static final BlockKind[] CLUTTER = {
            STONE, LADDER, SLAB, WATER,
            BlockKind.of("minecraft:oak_stairs", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1}),
            BlockKind.of("minecraft:oak_fence", 0, 0.6F, new double[]{0.375, 0, 0.375, 0.625, 1.5, 0.625}),
            BlockKind.of("minecraft:web", 0, 0.6F, new double[0]),
            BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:ice", 0, 0.98F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[]{0, 0, 0, 1, 0.875, 1}),
            BlockKind.of("minecraft:trapdoor", 0, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1}),
            BlockKind.of("minecraft:skull", 1, 0.6F, new double[]{0.25, 0, 0.25, 0.75, 0.5, 0.75}),
            BlockKind.of("minecraft:glass_pane", 0, 0.6F, new double[]{0.4375, 0, 0, 0.5625, 1, 1, 0, 0, 0.4375, 1, 1, 0.5625})};

    private enum Course { HOPS, FALL, GAP, LADDER, WATER }

    private RouteWarmup() {
    }

    public static boolean enabled() {
        return !"false".equals(System.getProperty("pkc.route.warmup"));
    }

    public static int threads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    public static int run(final long budgetNanos, final int threads, final AtomicBoolean cancel) {
        final ThreadGroup group = new ThreadGroup("pkc-route-warmup");
        final int[] found = new int[1];
        Thread driver = new Thread(group, new Runnable() {
            @Override
            public void run() {
                found[0] = courses(group, budgetNanos, Math.max(1, threads), cancel);
            }
        }, "pkc-route-warmup-driver");
        driver.setDaemon(true);
        driver.start();
        try {
            driver.join();
        } catch (InterruptedException e) {
            cancel.set(true);
            Thread.currentThread().interrupt();
        }
        return found[0];
    }

    private static int courses(ThreadGroup group, long budgetNanos, int threads, AtomicBoolean cancel) {
        long end = System.nanoTime() + budgetNanos;
        int found = 0;
        Course[] all = Course.values();
        for (int round = 0; end - System.nanoTime() > SLICE_NANOS && !cancel.get(); round++) {
            Course course = all[round % all.length];
            long share = (end - System.nanoTime()) / Math.max(1, all.length - round);
            long improve = Math.min(IMPROVE_NANOS, share / 2);
            RouteWarmupPress press = press(group, course, threads);
            if (press.run(Math.min(end, System.nanoTime() + share), improve, cancel)) found++;
            if (LOG) System.out.println("WARM " + course + " " + press.describe());
        }
        return found;
    }

    private static RouteWarmupPress press(ThreadGroup group, Course course, int threads) {
        FastWorld world = new FastWorld(-8, 0, -12, 24, 24, 12);
        clutter(world);
        fill(world, -2, 1, -2, 1, 1, 2, STONE);
        Vec3dCore start = new Vec3dCore(0.5, 2.0, 0.5);
        switch (course) {
            case LADDER:
                fill(world, 5, 1, 0, 5, 5, 0, STONE);
                fill(world, 4, 2, 0, 4, 5, 0, LADDER);
                fill(world, 12, 3, 0, 12, 3, 1, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 3, 0, 0.3), threads);
            case WATER:
                fill(world, 4, 1, 0, 4, 5, 1, WATER);
                fill(world, 5, 5, 0, 5, 5, 1, STONE);
                fill(world, 12, 3, 0, 12, 3, 1, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 3, 0, 0.3), threads);
            case GAP:
                fill(world, 3, 1, 0, 4, 2, 1, STONE);
                fill(world, 11, 0, -1, 11, 0, 0, STONE);
                return new RouteWarmupPress(group, world, start, top(11, 0, -1, 0.3), threads);
            case FALL:
                fill(world, -2, 1, -2, 1, 1, 2, BlockKind.EMPTY);
                fill(world, 2, 2, 0, 2, 2, 0, LIP);
                return new RouteWarmupPress(group, world, start.add(0.0, 6.0, 0.0),
                        new AABB(new Vec3dCore(1.95, 3.0, 0.1), new Vec3dCore(2.4, 3.0, 0.9)), threads);
            default:
                fill(world, 4, 1, 0, 5, 1, 1, STONE);
                fill(world, 8, 2, 2, 9, 2, 3, SLAB);
                fill(world, 12, 2, 1, 13, 2, 2, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 2, 1, 0.3), threads);
        }
    }

    private static void clutter(FastWorld world) {
        int next = 0;
        for (int x = -3; x <= 3; x += 2) {
            for (int side = -1; side <= 1; side += 2) {
                for (int out = 3; out <= 5; out++) {
                    BlockKind kind = CLUTTER[next++ % CLUTTER.length];
                    int y = 1 + (next * 5) % 3;
                    world.set(x, y - 1, side * out, STONE);
                    world.set(x, y, side * out, kind);
                }
            }
        }
    }

    private static AABB top(int x, int y, int z, double reach) {
        return new AABB(new Vec3dCore(x - reach, y + 1.0, z - reach), new Vec3dCore(x + 1.0 + reach, y + 1.0, z + 1.0 + reach));
    }

    private static void fill(FastWorld world, int x0, int y0, int z0, int x1, int y1, int z1, BlockKind kind) {
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) world.set(x, y, z, kind);
            }
        }
    }
}
