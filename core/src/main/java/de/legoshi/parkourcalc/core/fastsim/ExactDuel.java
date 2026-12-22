package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.function.BooleanSupplier;

final class ExactDuel implements ExactRun.Decide {

    static final String BOTH = "both";
    static final String WALK = "walk";
    static final String TREE = "tree";

    final ExactLandDecide walk;
    final ExactRivalDecide tree;
    private volatile boolean settled;

    ExactDuel(ExactCase problem, BooleanSupplier stop, long nanos, String mode) {
        BooleanSupplier over = () -> settled || stop.getAsBoolean();
        boolean fits = problem.modes == null && problem.world.rules() == MovementRules.V1_8_9;
        walk = fits && TREE.equals(mode) ? null : new ExactLandDecide(problem, over, nanos);
        tree = !fits || WALK.equals(mode) ? null : new ExactRivalDecide(problem, over, nanos);
    }

    List<ExactLand.Move> found() {
        return walk != null && (tree == null || !walk.found.isEmpty()) ? walk.found : tree.found;
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        if (tree == null) return walk.decide(trail, open, nanos);
        if (walk == null) return tree.decide(trail, open, nanos);
        settled = false;
        int[] answers = new int[2];
        Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                answers[1] = tree.decide(trail, open, nanos);
            } catch (Throwable e) {
                failed[0] = e;
            }
            if (answers[1] != UNKNOWN) settled = true;
        }, "route-exact-tree");
        other.setDaemon(true);
        other.setPriority(Thread.currentThread().getPriority());
        other.start();
        try {
            answers[0] = walk.decide(trail, open, nanos);
            if (answers[0] != UNKNOWN) settled = true;
        } catch (Throwable e) {
            settled = true;
            throw e;
        } finally {
            other.join();
        }
        if (failed[0] != null && answers[0] == UNKNOWN) throw new IllegalStateException(failed[0]);
        if (answers[0] == FOUND || answers[1] == FOUND) return FOUND;
        return answers[0] == REFUSED || answers[1] == REFUSED ? REFUSED : UNKNOWN;
    }
}
