package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.RouteWarmupPress;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class RouteWarmup {

    public static final long DEFAULT_NANOS = Long.getLong("pkc.route.warmupMs", 8000L) * 1_000_000L;
    public static final long HELPER_NANOS = Long.getLong("pkc.route.helperWarmupMs", 25_000L) * 1_000_000L;
    public static final long TRAINING_NANOS = Long.MAX_VALUE / 4;
    private static final int TRAINING_ROUNDS = 2;
    private static final long SLICE_NANOS = 100_000_000L;
    private static final long COURSE_NANOS = 800_000_000L;
    private static final long SOLVED_COURSE_NANOS = 1_500_000_000L;
    private static final long IMPROVE_NANOS = 2_500_000_000L;
    private static final boolean PLANS = !"false".equals(System.getProperty("pkc.route.warmPlans"));
    private static final long PLAN_WORK = 1_000_000L;
    private static final long PLAN_CALM_NANOS = 120_000_000L;
    private static final long MIX_WORK = Long.getLong("pkc.route.warmMixWork", 300_000L);
    private static final int MIX_EVERY = Integer.getInteger("pkc.route.warmMixEvery", 4);
    private static final int MIX_APART = 100;
    private static final boolean CHAINS = !"false".equals(System.getProperty("pkc.route.warmChains"));
    private static final boolean WHOLE = !"false".equals(System.getProperty("pkc.route.warmWhole"));
    private static final long WHOLE_NANOS = Long.getLong("pkc.route.warmWholeMs", 6000L) * 1_000_000L;
    private static final WarmCourse.Kind[] PRESSED = {WarmCourse.Kind.CORNERS, WarmCourse.Kind.LADDERS, WarmCourse.Kind.STAIRS, WarmCourse.Kind.POOL};
    private static final int CHAIN_EVERY = 4;
    private static final int CHAIN_FROM = 1;
    private static final long CHAIN_NANOS = 1_500_000_000L;
    private static final long CHAIN_AFTER_NANOS = 500_000_000L;
    private static final int MOST_THREADS = 8;
    private static final int PLAN_PRIORITY = 3;
    private static final int NARROW_BEAM = 100;
    private static final boolean LOG = Boolean.getBoolean("pkc.route.warmupLog");
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind LIP = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0.5, 0, 0, 1, 1, 1});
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

    private enum Course { HOPS, FALL, GAP, LADDER, WATER, LINE }

    private static final Course[] FIRST = {Course.HOPS, Course.FALL, Course.GAP, Course.LADDER, Course.WATER};
    private static final Course[] AGAIN = {Course.LINE, Course.FALL, Course.GAP, Course.LADDER, Course.WATER};

    private RouteWarmup() {
    }

    public static boolean enabled() {
        return !"false".equals(System.getProperty("pkc.route.warmup"));
    }

    public static int threads() {
        return Math.max(1, Math.min(MOST_THREADS, Runtime.getRuntime().availableProcessors() / 2));
    }

    public static int run(long budgetNanos, int threads, AtomicBoolean cancel) {
        return run(MovementRules.V1_8_9, budgetNanos, threads, cancel);
    }

    public static int run(final MovementRules rules, final long budgetNanos, final int threads, final AtomicBoolean cancel) {
        final ThreadGroup group = new ThreadGroup("pkc-route-warmup");
        final int[] found = new int[1];
        Thread driver = new Thread(group, new Runnable() {
            @Override
            public void run() {
                found[0] = courses(group, rules, budgetNanos, Math.max(1, threads), cancel);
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

    private static int courses(ThreadGroup group, MovementRules rules, long budgetNanos, int threads, AtomicBoolean cancel) {
        long end = System.nanoTime() + budgetNanos;
        AtomicBoolean over = new AtomicBoolean();
        int planners = !PLANS ? 0 : threads < 4 ? 1 : threads / 4;
        for (int i = 0; i < planners; i++) {
            plans(new ThreadGroup(group.getParent(), "pkc-route-warmup-plans"), rules, i, end, cancel, over);
        }
        threads = Math.max(1, threads - planners);
        if (WHOLE && budgetNanos >= PRESSED.length * WHOLE_NANOS) {
            int landed = whole(group, rules, end, budgetNanos == TRAINING_NANOS ? TRAINING_ROUNDS : 1, threads, cancel);
            over.set(true);
            return landed;
        }
        int found = 0;
        for (int round = 0; end - System.nanoTime() > SLICE_NANOS && !cancel.get(); round++) {
            Course course = round < FIRST.length ? FIRST[round] : AGAIN[(round - FIRST.length) % AGAIN.length];
            boolean solvable = course == Course.HOPS || course == Course.LINE;
            long share = Math.min(solvable ? SOLVED_COURSE_NANOS : COURSE_NANOS, budgetNanos / FIRST.length);
            long improve = course == Course.LINE ? IMPROVE_NANOS : COURSE_NANOS / 2;
            RouteWarmupPress press = press(group, rules, course, threads);
            if (press.run(Math.min(end, System.nanoTime() + share), improve, end, cancel)) found++;
            if (LOG) System.out.println("WARM " + course + " " + press.describe());
        }
        return found;
    }

    private static int whole(ThreadGroup group, MovementRules rules, long end, int rounds, int threads, AtomicBoolean cancel) {
        int found = 0;
        for (int round = 0; round < rounds * PRESSED.length && end - System.nanoTime() > SLICE_NANOS && !cancel.get(); round++) {
            WarmCourse.Kind kind = PRESSED[round % PRESSED.length];
            RouteWarmupPress press = new WarmCourse(kind, round / PRESSED.length, rules).press(group, threads);
            if (press.run(end, WHOLE_NANOS, end, cancel)) {
                found++;
            }
            if (LOG) {
                System.out.println("WARM " + kind + " " + press.describe());
            }
        }
        return found;
    }

    private static void plans(ThreadGroup group, final MovementRules rules, final int first, final long end, final AtomicBoolean cancel, final AtomicBoolean done) {
        Thread planner = new Thread(group, new Runnable() {
            @Override
            public void run() {
                try {
                    practise();
                } catch (RuntimeException e) {
                    if (!cancel.get()) throw e;
                }
            }

            private void practise() {
                BooleanSupplier over = () -> cancel.get() || done.get() || System.nanoTime() >= end;
                WarmCourse.Kind[] fixed = WarmCourse.Kind.values();
                int known = fixed.length - 1;
                for (int round = 0; !over.getAsBoolean(); round++) {
                    boolean mixed = round >= known && round % MIX_EVERY != 0;
                    int turn = first + round;
                    if (CHAINS && first == 0 && round % CHAIN_EVERY == CHAIN_FROM) {
                        RouteChainWarm chain = new RouteChainWarm(round / CHAIN_EVERY, rules);
                        chain.run(CHAIN_NANOS, CHAIN_AFTER_NANOS, over);
                        if (LOG) System.out.println("WARM " + chain.describe());
                    }
                    WarmCourse course = mixed ? new WarmCourse(WarmCourse.Kind.MIX, first * MIX_APART + round, rules)
                            : new WarmCourse(fixed[turn % known], turn / known, rules);
                    course.run(mixed ? MIX_WORK : PLAN_WORK, PLAN_CALM_NANOS, over);
                    if (LOG) System.out.println("WARM " + course.describe());
                }
            }
        }, "pkc-route-warmup-plans-" + first);
        planner.setDaemon(true);
        planner.setPriority(PLAN_PRIORITY);
        planner.start();
    }

    private static RouteWarmupPress press(ThreadGroup group, MovementRules rules, Course course, int threads) {
        FastWorld world = new FastWorld(-8, 0, -12, 24, 24, 12).play(rules);
        clutter(world);
        fill(world, -2, 1, -2, 1, 1, 2, STONE);
        Vec3dCore start = new Vec3dCore(0.5, 2.0, 0.5);
        int beam = course == Course.HOPS || course == Course.GAP || course == Course.LINE ? 0 : NARROW_BEAM;
        switch (course) {
            case LADDER:
                fill(world, 5, 1, 0, 5, 5, 0, STONE);
                fill(world, 4, 2, 0, 4, 5, 0, LADDER);
                fill(world, 12, 3, 0, 12, 3, 1, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 3, 0, 0.3), threads, beam);
            case WATER:
                fill(world, 4, 1, 0, 4, 5, 1, WATER);
                fill(world, 5, 5, 0, 5, 5, 1, STONE);
                fill(world, 12, 3, 0, 12, 3, 1, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 3, 0, 0.3), threads, beam);
            case GAP:
            case FALL:
                fill(world, 3, 1, 0, 4, 2, 1, STONE);
                fill(world, 10, 0, -1, 10, 0, 0, LIP);
                return new RouteWarmupPress(group, world, course == Course.FALL ? start.add(0.0, 1.5, 0.0) : start,
                        new AABB(new Vec3dCore(10.2, 1.0, -1.3), new Vec3dCore(11.3, 1.0, 1.3)), threads, beam);
            case LINE:
                fill(world, 0, 1, 5, 0, 1, 6, STONE);
                return new RouteWarmupPress(group, world, start, top(0, 1, 6, 0.3), threads, beam);
            default:
                fill(world, 4, 1, 0, 5, 1, 1, STONE);
                fill(world, 8, 2, 2, 9, 2, 3, SLAB);
                fill(world, 12, 2, 1, 13, 2, 2, STONE);
                return new RouteWarmupPress(group, world, start, top(12, 2, 1, 0.3), threads, beam);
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
