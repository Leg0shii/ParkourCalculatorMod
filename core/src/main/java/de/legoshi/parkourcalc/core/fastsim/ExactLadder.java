package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactLadder {

    interface Heard {
        void atLeast(int ticks, double seconds);
    }

    private static final double EASY = 0.4;
    private static final double LIGHT = 1.5;
    private static final int STRIDE = 4;

    private final FastWorld[] timeline;
    private final FastWorld world;
    private final FastPlayer start;
    private final ProofSearch.Goal goal;
    final List<ExactLookAhead> ahead = new ArrayList<ExactLookAhead>();
    int threads = 1;
    Heard heard;
    Consumer<String> say;
    BooleanSupplier stopped;
    ExactReport last;
    int atLeast;
    int openAt = -1;
    boolean certain = true;

    ExactLadder(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal) {
        this.timeline = timeline;
        this.world = world;
        this.start = start;
        this.goal = goal;
    }

    boolean climb(int best, long nanos) throws Exception {
        long begin = System.nanoTime();
        long deadline = begin + nanos;
        int known = 0;
        int stride = STRIDE;
        int bar = best;
        while (known + 1 < bar && System.nanoTime() < deadline && (stopped == null || !stopped.getAsBoolean())) {
            int horizon = Math.min(bar - 1, known + stride);
            long from = System.nanoTime();
            ExactCase problem = new ExactCase(timeline, world, start, goal, horizon, true);
            ExactReport report;
            if (problem.least() > horizon) {
                report = new ExactReport();
                report.refused = horizon;
                horizon = Math.min(bar - 1, Math.max(horizon, problem.least() - 1));
            } else {
                ExactRun run = new ExactRun(problem);
                run.ahead.addAll(ahead);
                run.threads = threads;
                run.say = say;
                run.stopped = stopped;
                report = run.run(deadline - System.nanoTime());
            }
            last = report;
            double took = (System.nanoTime() - from) / 1e9;
            if (report.refused < 0) {
                if (report.stopped || !report.certain()) {
                    certain &= report.certain();
                    if (report.stopped && System.nanoTime() >= deadline) break;
                }
                openAt = horizon;
                bar = horizon;
                stride = 1;
                continue;
            }
            known = horizon;
            atLeast = known + 1;
            if (heard != null) heard.atLeast(atLeast, (System.nanoTime() - begin) / 1e9);
            stride = took < EASY ? STRIDE : took < LIGHT ? 2 : 1;
        }
        return atLeast >= best;
    }
}
