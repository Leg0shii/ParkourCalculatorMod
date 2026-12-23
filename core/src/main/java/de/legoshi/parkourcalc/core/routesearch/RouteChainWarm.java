package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class RouteChainWarm {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final double REST_FALL = -0.0784000015258789;
    private static final int[] SEEDS = {0, 4, 8, 9, 13};
    private static final int STOPS = 11;
    private static final int THREADS = 2;
    private static final int LADDER_EVERY = 4;

    final FastWorld world = new FastWorld(-8, -4, -16, 60, 28, 16);
    final FastPlayer start = new FastPlayer();
    final ConstraintGoal goal;
    RouteChain.Result result;

    RouteChainWarm(int round) {
        this(round, MovementRules.V1_8_9);
    }

    RouteChainWarm(int round, MovementRules rules) {
        world.play(rules);
        Random random = new Random(SEEDS[round % SEEDS.length]);
        int x = 0;
        int y = 0;
        int z = 0;
        fill(-2, 0, -1, 1, 0, 1, STONE);
        for (int i = 1; i <= STOPS; i++) {
            x += i % LADDER_EVERY == 1 && i > 1 ? 3 : 4;
            z = Math.max(-10, Math.min(10, z + random.nextInt(3) - 1));
            if (i % LADDER_EVERY == 0) {
                fill(x + 1, y, z, x + 1, y + 2, z, STONE);
                fill(x, y, z, x, y + 2, z, LADDER);
                x++;
                y += 2;
            } else {
                y += random.nextInt(2);
                fill(x, y, z, x + 1, y, z + 1, random.nextInt(4) == 0 && i < STOPS ? SLAB : STONE);
            }
            fill(x, 0, z + 5, x, 1 + random.nextInt(5), z + 5, STONE);
        }
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 2.3, true, true));
        box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 2.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y + 1.0));
        goal = new ConstraintGoal(box, y + 1.0);
        Movement189.on(world).setPosition(start, 0.5, 1.0, 0.5);
        start.motionY = REST_FALL;
        start.onGround = true;
    }

    boolean run(long nanos, long after, BooleanSupplier cancelled) {
        long[] until = {System.nanoTime() + nanos};
        RouteChain.Config config = new RouteChain.Config();
        config.threads = THREADS;
        config.heads = 1;
        config.cancelled = () -> cancelled.getAsBoolean() || System.nanoTime() > until[0];
        config.onRoute = (keys, yaws) -> until[0] = Math.min(until[0], System.nanoTime() + after);
        result = new RouteChain(world, null, start.copy(), goal, config).run();
        return result.found();
    }

    String describe() {
        return String.format(Locale.ROOT, "CHAIN %s ticks, left %.0f, %d windows", result.found() ? result.keys.length : "no", result.left, result.windows);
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
