package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.function.BooleanSupplier;

final class ExactDuel implements ExactRun.Decide {

    static final String BOTH = "both";
    static final String WALK = "walk";
    static final String TREE = "tree";
    static final String CHAIN = "chain";
    private static final double PROBED = Double.parseDouble(System.getProperty("pkc.proof.probed", "0.4"));
    private static final double WORTH = 0.9;

    final ExactLandDecide walk;
    final ExactRivalDecide tree;
    private final boolean chain;
    private boolean thinned;
    private volatile boolean settled;

    ExactDuel(ExactCase problem, BooleanSupplier stop, long nanos, String mode) {
        BooleanSupplier over = () -> settled || stop.getAsBoolean();
        walk = TREE.equals(mode) ? null : new ExactLandDecide(problem, over, nanos);
        boolean plain = problem.modes == null && (problem.map == null || !problem.map.webbed()) && (problem.liquids == null);
        tree = WALK.equals(mode) || !plain ? null : new ExactRivalDecide(problem, over, nanos);
        chain = CHAIN.equals(mode);
    }

    List<ExactLand.Move> found() {
        return walk != null && (tree == null || !walk.found.isEmpty()) ? walk.found : tree.found;
    }

    @Override
    public boolean thinned() {
        return thinned;
    }

    private static int places(List<List<ProofSearch.Entry>> open) {
        int n = 0;
        for (List<ProofSearch.Entry> layer : open) for (ProofSearch.Entry e : layer) if (e.alive) n++;
        return n;
    }

    private int chained(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        long begin = System.nanoTime();
        int before = places(open);
        tree.probing = true;
        int answer = tree.decide(trail, open, (long) (PROBED * nanos));
        if (answer != UNKNOWN) return answer;
        thinned = places(open) < WORTH * before;
        if (thinned) return UNKNOWN;
        tree.probing = false;
        return side(trail, open, nanos - (System.nanoTime() - begin));
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        thinned = false;
        if (tree == null) return walk.decide(trail, open, nanos);
        if (walk == null) return tree.decide(trail, open, nanos);
        if (chain) return chained(trail, open, nanos);
        return side(trail, open, nanos);
    }

    private int side(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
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
