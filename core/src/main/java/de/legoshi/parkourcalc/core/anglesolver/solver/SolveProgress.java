package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class SolveProgress {

    public static final class Sample {

        public final long elapsedNanos;
        public final double objective;
        public final double violation;
        public final boolean feasible;
        public final String stage;
        public final String node;

        Sample(long elapsedNanos, double objective, double violation, boolean feasible, String stage, String node) {
            this.elapsedNanos = elapsedNanos;
            this.objective = objective;
            this.violation = violation;
            this.feasible = feasible;
            this.stage = stage;
            this.node = node;
        }
    }

    private static final int MAX_SAMPLES = 4096;

    private final boolean maximize;
    private final boolean stopOnFeasible;
    private final double smoothLambda;
    private final double anchorYaw;
    private final long startNanos = System.nanoTime();
    private final List<Sample> samples = new ArrayList<>();

    private double[] bestYaws;
    private double bestObjective;
    private double bestScored;
    private double bestViolation;
    private boolean bestFeasible;
    private boolean haveBest;
    private double bestStartX = Double.NaN;
    private double bestStartZ = Double.NaN;
    private boolean bestHasStart;
    private int version;
    private String stage;
    private String bestSolver;
    private Supplier<String> activeNodeSource;
    private Supplier<double[]> startSource;

    public SolveProgress(boolean maximize, boolean stopOnFeasible) {
        this(maximize, stopOnFeasible, 0.0, 0.0);
    }

    public SolveProgress(boolean maximize, boolean stopOnFeasible, double smoothLambda) {
        this(maximize, stopOnFeasible, smoothLambda, 0.0);
    }

    public SolveProgress(boolean maximize, boolean stopOnFeasible, double smoothLambda, double anchorYaw) {
        this.maximize = maximize;
        this.stopOnFeasible = stopOnFeasible;
        this.smoothLambda = smoothLambda;
        this.anchorYaw = anchorYaw;
    }

    public synchronized void setActiveNodeSource(Supplier<String> source) {
        this.activeNodeSource = source;
    }

    public synchronized void setStartSource(Supplier<double[]> source) {
        this.startSource = source;
    }

    public boolean stopOnFeasible() {
        return stopOnFeasible;
    }

    public synchronized void setStage(String stage) {
        this.stage = stage;
    }

    public synchronized String bestSolver() {
        return bestSolver;
    }

    public synchronized void report(double[] absWrappedYaws, double objective, double violation, boolean feasible) {
        if (absWrappedYaws == null) return;
        String node = activeNodeSource != null ? activeNodeSource.get() : null;
        accept(absWrappedYaws, objective, violation, feasible, stage, node);
    }

    public synchronized void reportAt(double[] absWrappedYaws, double objective, double violation, boolean feasible,
                                      String fromStage, String node, double startX, double startZ) {
        if (absWrappedYaws == null) return;
        if (!accept(absWrappedYaws, objective, violation, feasible, fromStage, node)) return;
        bestStartX = startX;
        bestStartZ = startZ;
        bestHasStart = true;
    }

    private boolean accept(double[] yaws, double objective, double violation, boolean feasible,
                           String fromStage, String node) {
        double scored = scoredOf(objective, yaws);
        if (haveBest && !isBetter(feasible, scored)) return false;
        bestYaws = yaws.clone();
        bestObjective = objective;
        bestScored = scored;
        bestViolation = violation;
        bestFeasible = feasible;
        bestSolver = fromStage;
        double[] start = startSource != null ? startSource.get() : null;
        if (start != null && start.length >= 2) {
            bestStartX = start[0];
            bestStartZ = start[1];
            bestHasStart = true;
        } else {
            bestStartX = Double.NaN;
            bestStartZ = Double.NaN;
            bestHasStart = false;
        }
        haveBest = true;
        version++;
        if (samples.size() >= MAX_SAMPLES) {
            int keep = 0;
            int n = samples.size();
            for (int i = 0; i < n; i += 2) {
                samples.set(keep++, samples.get(i));
            }
            if ((n - 1) % 2 != 0) {
                samples.set(keep++, samples.get(n - 1));
            }
            samples.subList(keep, n).clear();
        }
        samples.add(new Sample(System.nanoTime() - startNanos, objective, violation, feasible, fromStage, node));
        return true;
    }

    private double scoredOf(double objective, double[] yaws) {
        if (smoothLambda <= 0.0 || yaws == null || yaws.length < 2) return objective;
        double pen = smoothLambda * Angles.turnCost(anchorYaw, yaws);
        return maximize ? objective - pen : objective + pen;
    }

    public synchronized List<Sample> samples() {
        return new ArrayList<>(samples);
    }

    public synchronized int version() {
        return version;
    }

    private boolean isBetter(boolean feasible, double scored) {
        if (feasible != bestFeasible) return feasible;
        return maximize ? scored > bestScored : scored < bestScored;
    }

    public synchronized boolean haveBest() {
        return haveBest;
    }

    public synchronized boolean isBestFeasible() {
        return bestFeasible;
    }

    public synchronized double bestObjective() {
        return bestObjective;
    }

    public synchronized double bestViolation() {
        return bestViolation;
    }

    public synchronized double[] bestYaws() {
        return bestYaws == null ? null : bestYaws.clone();
    }

    public synchronized boolean hasBestStart() {
        return bestHasStart;
    }

    public synchronized double bestStartX() {
        return bestStartX;
    }

    public synchronized double bestStartZ() {
        return bestStartZ;
    }
}
