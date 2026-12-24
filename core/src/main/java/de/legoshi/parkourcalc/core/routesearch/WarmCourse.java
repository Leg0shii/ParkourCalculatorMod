package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.RouteWarmupPress;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class WarmCourse {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind FENCE = BlockKind.of("minecraft:oak_fence", 0, 0.6F, new double[]{0.375, 0, 0.375, 0.625, 1.5, 0.625});
    private static final BlockKind EAST_LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final BlockKind SOUTH_LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.EMPTY;
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind[] TOPS = {
            STONE, SLAB, FENCE, STONE,
            BlockKind.of("minecraft:oak_stairs", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1}),
            BlockKind.of("minecraft:glass_pane", 0, 0.6F, new double[]{0.4375, 0, 0, 0.5625, 1, 1, 0, 0, 0.4375, 1, 1, 0.5625}),
            BlockKind.of("minecraft:skull", 1, 0.6F, new double[]{0.25, 0, 0.25, 0.75, 0.5, 0.75}),
            BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[]{0, 0, 0, 1, 0.875, 1}),
            BlockKind.of("minecraft:ice", 0, 0.98F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:trapdoor", 0, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1}),
            BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1}),
            BlockKind.of("minecraft:carpet", 0, 0.6F, new double[]{0, 0, 0, 1, 0.0625, 1})};
    private static final BlockKind[] RUNGS = {
            SOUTH_LADDER, EAST_LADDER,
            BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125}),
            BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0, 0, 0, 0.125, 1, 1})};
    private static final int[] RUNG_X = {0, 1, 0, -1};
    private static final int[] RUNG_Z = {1, 0, -1, 0};
    private static final int MIX_CLUTTER = 30;
    private static final long ORDERS_FROM = 2_000L;
    private static final double REST_FALL = -0.0784000015258789;
    private static final double[] SHIFTS = {0.0, -0.2, 0.25, -0.35, 0.1};

    enum Kind { CORNERS, LADDERS, TOWN, POOL, STAIRS, MIX }

    private final Kind kind;
    private final FastWorld world = new FastWorld(-10, -4, -12, 26, 24, 14);
    private final FastPlayer start = new FastPlayer();
    private final ConstraintGoal goal;
    private PlanSearch.Result plan;
    private PlanCalm.Result calm;

    WarmCourse(Kind kind, int round) {
        this(kind, round, MovementRules.V1_8_9);
    }

    WarmCourse(Kind kind, int round, MovementRules rules) {
        this.kind = kind;
        world.play(rules);
        double shift = SHIFTS[round % SHIFTS.length];
        fill(-3, 0, 0, 1, 0, 0, STONE);
        switch (kind) {
            case CORNERS:
                fill(4, 0, 1, 5, 0, 1, STONE);
                fill(3, 1, -1, 3, 3, -1, STONE);
                fill(7, 0, -2, 8, 0, -2, STONE);
                fill(8, 1, 3, 9, 1, 3, STONE);
                fill(7, 2, 1, 7, 4, 1, STONE);
                fill(12, 1, 1, 12, 1, 1, STONE);
                fill(11, 0, 5, 11, 0, 5, FENCE);
                goal = top(12, 1, 2.0);
                break;
            case LADDERS:
                fill(4, 1, 0, 4, 3, 0, STONE);
                fill(3, 1, 0, 3, 3, 0, EAST_LADDER);
                fill(3, 0, 3, 3, 0, 3, STONE);
                fill(4, 1, 3, 4, 2, 3, STONE);
                fill(7, 3, 1, 8, 3, 1, STONE);
                goal = top(7, 1, 4.0);
                break;
            case TOWN:
                for (int x = -6; x <= 14; x += 4) {
                    for (int z = -8; z <= 10; z += 3) {
                        int y = ((x * 5 + z * 3) % 7 + 7) % 3;
                        fill(x, 0, z, x + (z & 1), y, z, (x + z) % 5 == 0 ? SLAB : STONE);
                        fill(x + 2, y + 1, z + 1, x + 2, y + 4, z + 1, z % 2 == 0 ? STONE : FENCE);
                    }
                }
                fill(10, 1, 0, 10, 1, 0, STONE);
                fill(9, 1, 0, 9, 1, 0, EAST_LADDER);
                fill(10, 2, 0, 10, 4, 1, AIR);
                goal = top(10, 0, 2.0);
                break;
            case POOL:
                fill(5, 1, 0, 5, 1, 0, WATER);
                fill(5, 1, -1, 5, 1, -1, STONE);
                fill(8, 1, 0, 8, 1, 0, STONE);
                goal = top(8, 0, 2.0);
                break;
            case MIX:
                goal = mix(new Random(round));
                break;
            default:
                for (int i = 0; i < 3; i++) {
                    fill(4 + 4 * i, i + 1, i % 2, 4 + 4 * i, i + 1, i % 2, STONE);
                    fill(3 + 4 * i, i, 3 - i % 2, 3 + 4 * i, i, 3 - i % 2, i == 1 ? SLAB : STONE);
                }
                goal = top(12, 0, 4.0);
        }
        Movement189 movement = Movement189.on(world);
        movement.setPosition(start, 0.5 + shift, 1.0, 0.5 - shift / 2.0);
        start.motionY = REST_FALL;
        start.onGround = true;
    }

    private ConstraintGoal mix(Random random) {
        for (int i = 0; i < MIX_CLUTTER; i++) {
            world.set(2 + random.nextInt(14), random.nextInt(6), random.nextInt(11) - 5, TOPS[random.nextInt(TOPS.length)]);
        }
        int x = 1;
        int y = 0;
        int z = 0;
        int stops = 2 + random.nextInt(2);
        for (int i = 0; i < stops; i++) {
            boolean last = i == stops - 1;
            boolean climbs = random.nextInt(3) == 0;
            x += climbs ? 3 : 3 + random.nextInt(2);
            z += random.nextInt(4) - 1;
            y += random.nextInt(2);
            fill(x - 1, y + 1, z - 1, x + 1, y + 5, z + 1, AIR);
            if (climbs) {
                int side = random.nextInt(RUNGS.length);
                int height = 2 + random.nextInt(2);
                fill(x + RUNG_X[side], y, z + RUNG_Z[side], x + RUNG_X[side], y + height, z + RUNG_Z[side], STONE);
                fill(x, y, z, x, y + height, z, RUNGS[side]);
                x += RUNG_X[side];
                z += RUNG_Z[side];
                y += height;
            } else {
                BlockKind wet = random.nextInt(4) == 0 ? WATER : AIR;
                fill(x, y + 1, z, x, y + 1, z, last ? AIR : wet);
                fill(x, y, z, x, y, z, last ? STONE : TOPS[random.nextInt(TOPS.length)]);
                if (random.nextInt(4) == 0) {
                    fill(x, y + 3, z, x, y + 3, z, STONE);
                }
            }
        }
        return top(x, z, y + 1.0);
    }

    boolean run(long work, long calmNanos, BooleanSupplier cancelled) {
        PlanSearch.Config search = new PlanSearch.Config();
        search.maxWork = work;
        search.waterWork = work;
        search.orderFrom = ORDERS_FROM;
        search.cancelled = cancelled;
        plan = new PlanSearch(world, null, start.copy(), goal, search).run();
        if (!plan.found || cancelled.getAsBoolean()) {
            return plan.found;
        }
        AABB r = goal.region();
        PlanCalm.Config quiet = new PlanCalm.Config();
        quiet.nanos = calmNanos;
        quiet.cancelled = cancelled;
        calm = PlanCalm.solve(world, null, start.copy(), plan.keys, plan.yaws, WaveRoute.reach(goal),
                new double[]{r.min.x, r.max.x, r.min.z, r.max.z}, quiet);
        return true;
    }

    RouteWarmupPress press(ThreadGroup group, int threads) {
        return new RouteWarmupPress(group, world, new Vec3dCore(start.posX, start.posY, start.posZ), goal.region(), threads, 0);
    }

    String describe() {
        return String.format(Locale.ROOT, "%s %d ticks, %.2fM work, %s | calm %s", kind, plan.ticks, plan.work / 1.0e6, plan.note,
                calm == null ? "none" : calm.found + " " + calm.note);
    }

    private static ConstraintGoal top(int x, int z, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockKind block) {
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    world.set(x, y, z, block);
                }
            }
        }
    }
}
