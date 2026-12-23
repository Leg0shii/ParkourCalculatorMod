package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.function.BooleanSupplier;

final class ExactDuel implements ExactRun.Decide {

    static final String BOTH = "both";
    static final String WALK = "walk";
    static final String TREE = "tree";
    static final String CHAIN = "chain";
    private static final double SHORT_SHARE = Double.parseDouble(System.getProperty("pkc.proof.shortWalk", "0.35"));
    private static final int SHORT_MOST = 6000;
    private static final int TREE_MOST = Integer.getInteger("pkc.proof.treeMost", 600);
    private static final double PACE = Double.parseDouble(System.getProperty("pkc.proof.pace", "1"));

    final ExactLandDecide walk;
    final ExactRivalDecide tree;
    private final boolean chain;
    private boolean thinned;
    private double pace;
    private volatile boolean settled;
    private volatile BooleanSupplier halt;
    private volatile BooleanSupplier walking;
    private final ExactCase problem;
    private ExactLandDecide aside;
    private ExactLearn below;

    ExactDuel(ExactCase problem, BooleanSupplier stop, long nanos, String mode) {
        this.problem = problem;
        BooleanSupplier over = () -> settled || stop.getAsBoolean() || halted();
        boolean fits = problem.world.rules() == MovementRules.V1_8_9;
        walk = fits && TREE.equals(mode) ? null : new ExactLandDecide(problem, over, nanos);
        tree = !fits || WALK.equals(mode) ? null : new ExactRivalDecide(problem, over, nanos);
        chain = CHAIN.equals(mode);
    }

    private boolean halted() {
        BooleanSupplier own = halt;
        return own != null && own.getAsBoolean();
    }

    @Override
    public void halt(BooleanSupplier over) {
        halt = over;
    }

    @Override
    public void beside(BooleanSupplier own) {
        walking = own;
    }

    private boolean walked() {
        BooleanSupplier own = walking;
        return own != null && own.getAsBoolean();
    }

    @Override
    public ExactRun.Decide aside(BooleanSupplier over, long nanos) {
        if (!chain || walk == null) return null;
        aside = new ExactLandDecide(problem, over, nanos);
        aside.say = walk.say;
        aside.before = walk.before;
        aside.below = below;
        return aside;
    }

    void below(ExactLearn shorter) {
        below = shorter;
        if (walk != null) walk.below = shorter;
    }

    ExactLearn last() {
        ExactLearn own = aside != null && aside.last != null ? aside.last : walk == null ? null : walk.last;
        if (own == null) return below;
        for (ExactLearn l = own; l != null; l = l.older) l.below = null;
        return own;
    }

    ExactLearn lines() {
        if (walk != null && walk.last != null) return walk.last;
        return aside == null ? null : aside.last;
    }

    List<ExactLand.Move> found() {
        if (aside != null && !aside.found.isEmpty()) return aside.found;
        return walk != null && (tree == null || !walk.found.isEmpty()) ? walk.found : tree.found;
    }

    @Override
    public void pace(double seconds) {
        pace = Math.max(1.0, seconds);
    }

    @Override
    public boolean thinned() {
        return thinned;
    }

    @Override
    public int thin(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        thinned = false;
        if (!chain || tree == null) return UNKNOWN;
        settled = false;
        tree.probing = true;
        int answer = tree.decide(trail, open, walk == null || walked() ? nanos : (long) ((1.0 - SHORT_SHARE) * nanos));
        thinned = answer == UNKNOWN && tree.thinned();
        if (answer != UNKNOWN || walk == null || walked() || places(open) > SHORT_MOST) return answer;
        return walk.decide(trail, open, (long) Math.min(SHORT_SHARE * nanos, PACE * 1.0e9 * pace));
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        thinned = false;
        if (tree == null) return walk.decide(trail, open, nanos);
        if (walk == null) return tree.decide(trail, open, nanos);
        boolean small = !chain || places(open) <= TREE_MOST;
        if (!small) return walked() ? UNKNOWN : walk.decide(trail, open, nanos);
        tree.probing = false;
        if (walked()) return tree.decide(trail, open, nanos);
        return side(trail, open, nanos);
    }

    private static int places(List<List<ProofSearch.Entry>> open) {
        int out = 0;
        for (List<ProofSearch.Entry> layer : open) for (ProofSearch.Entry e : layer) if (e.alive) out++;
        return out;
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
