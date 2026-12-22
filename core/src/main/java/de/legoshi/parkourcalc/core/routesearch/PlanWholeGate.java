package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

final class PlanWholeGate {

    private static final double POSSIBLE = 1.0e-3;

    final AtomicInteger asked = new AtomicInteger();
    final AtomicInteger refused = new AtomicInteger();
    final AtomicLong nanos = new AtomicLong();
    private final Map<PlanCandidate, Boolean> answers = new ConcurrentHashMap<PlanCandidate, Boolean>();
    private final ThreadLocal<PlanWholeSolver> solvers;

    PlanWholeGate(WindowScene scene, WindowRows.Target target, FastPlayer origin) {
        solvers = ThreadLocal.withInitial(() -> new PlanWholeSolver(scene, target, origin, (keys, yaws) -> false));
    }

    boolean refuses(PlanCandidate c) {
        if (c.held != null || c.grab != null) {
            return false;
        }
        Boolean known = answers.get(c);
        if (known == null) {
            known = solve(c);
            answers.put(c, known);
        }
        return known;
    }

    boolean refused(PlanCandidate c) {
        return Boolean.TRUE.equals(answers.get(c));
    }

    private boolean solve(PlanCandidate c) {
        long began = System.nanoTime();
        PlanWholeSolver solver = solvers.get();
        boolean out = !solver.begin(Collections.singletonList(c)) || solver.relax(POSSIBLE) >= POSSIBLE && solver.proven;
        asked.incrementAndGet();
        refused.addAndGet(out ? 1 : 0);
        nanos.addAndGet(System.nanoTime() - began);
        return out;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "whole gate: %d plans, %d refused, %.2f s", asked.get(), refused.get(), 1.0e-9 * nanos.get());
    }
}
