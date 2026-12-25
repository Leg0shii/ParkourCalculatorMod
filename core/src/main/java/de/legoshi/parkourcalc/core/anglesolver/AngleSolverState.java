package de.legoshi.parkourcalc.core.anglesolver;

import de.legoshi.parkourcalc.core.anglesolver.graph.SolverGraph;
import de.legoshi.parkourcalc.core.anglesolver.runticks.RunTicksSettings;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Angle Solver's data model: whole-problem inputs, the default per-tick state, and
 * per-tick constraints / overrides keyed by 0-based tick index. This is the feature's own
 * state (the editable InputRow table is left untouched); sample data is seeded by the caller.
 */
public final class AngleSolverState {

    public enum Axis {
        X,
        Z
    }

    public enum Goal {
        MAX,
        MIN
    }

    /** Where the solve's per-tick sprint flag comes from: assumed on, or sampled from the recorded path. */
    public enum SprintMode {
        ALWAYS("Always"),
        DERIVE("Derive");

        public final String label;

        SprintMode(String label) {
            this.label = label;
        }
    }

    public enum InputMode {
        KEEP("Keep"),
        FORCE_45("Force 45");

        public final String label;

        InputMode(String label) {
            this.label = label;
        }
    }

    public enum StrafeSide {
        A("A"),
        D("D"),
        BOTH("Both");

        public final String label;

        StrafeSide(String label) {
            this.label = label;
        }
    }

    public enum SmoothMode {
        TURN("Turn only"),
        INPUTS("Turn and inputs");

        public final String label;

        SmoothMode(String label) {
            this.label = label;
        }
    }

    /** Solve effort. FAST returns the first byte-exact feasible solution (lowest latency). THOROUGH
     *  ("Optimize" in the UI; the constant keeps its name so old saves load) spends a time budget on the
     *  best objective it can find. CUSTOM exposes every knob. */
    public enum Effort {
        FAST("Fast", "First feasible solution"),
        THOROUGH("Optimize", "Best result within the time budget"),
        CUSTOM("Custom", "User graph preset");

        public final String label;
        public final String hint;

        Effort(String label, String hint) {
            this.label = label;
            this.hint = hint;
        }
    }

    public static final int MIN_TIME_BUDGET = 0;
    public static final int MAX_TIME_BUDGET = 600;
    public static final int DEFAULT_TIME_BUDGET = 0;
    public static final int MAX_BUDGET_MS = 600_000;
    public static final int DEFAULT_BUDGET_MS = 0;
    public static final int SLIDER_BUDGET_MS = 10_000;
    public static final int OPTIMIZE_TIER_MS = 1_000;
    public static final int OPTIMIZE_FALLBACK_MS = 10_000;
    public static final int DEFAULT_OPTIMIZE_SECONDS = DEFAULT_BUDGET_MS / 1000;
    public static final int MIN_WINDOW = 6;
    public static final int MAX_WINDOW = 14;
    public static final int DEFAULT_WINDOW = 10;
    public static final int MIN_COMMIT = 1;
    public static final int DEFAULT_COMMIT = 3;

    public static final class SolveBudget {
        private int timeBudgetSeconds = DEFAULT_TIME_BUDGET;
        private int window = DEFAULT_WINDOW;
        private int commit = DEFAULT_COMMIT;
        private boolean useWindowSolver = true;
        private boolean ilsExhaustive = false;

        public int getTimeBudgetSeconds() { return timeBudgetSeconds; }
        public void setTimeBudgetSeconds(int v) { timeBudgetSeconds = clampInt(v, MIN_TIME_BUDGET, MAX_TIME_BUDGET); }

        public int getWindow() { return window; }
        public void setWindow(int v) {
            window = clampInt(v, MIN_WINDOW, MAX_WINDOW);
            if (commit > window - 1) commit = window - 1;
        }

        public int getCommit() { return commit; }
        public void setCommit(int v) { commit = clampInt(v, MIN_COMMIT, Math.max(MIN_COMMIT, window - 1)); }

        public boolean getUseWindowSolver() { return useWindowSolver; }
        public void setUseWindowSolver(boolean v) { useWindowSolver = v; }

        public boolean isIlsExhaustive() { return ilsExhaustive; }
        public void setIlsExhaustive(boolean v) { ilsExhaustive = v; }

        public void resetToDefaults() {
            timeBudgetSeconds = DEFAULT_TIME_BUDGET;
            window = DEFAULT_WINDOW;
            commit = DEFAULT_COMMIT;
            useWindowSolver = true;
            ilsExhaustive = false;
        }
    }

    private static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public enum CustomAngleType {
        POSITION("Pos"),
        MOTION("Mot");

        public final String label;

        CustomAngleType(String label) {
            this.label = label;
        }
    }

    private int startTick;
    private int landingTick;
    private int objectiveTick = -1;
    private int routeStartTick = -1;
    private int routeEndTick = -1;
    private int[] routeSeams = {};
    private Axis axis = Axis.X;
    private Goal goal = Goal.MAX;
    private boolean customAngle = false;
    private double customAngleDeg = 0.0;
    private CustomAngleType customAngleType = CustomAngleType.POSITION;
    private Effort effort = Effort.FAST;
    private boolean stopOnFeasible = true;
    private boolean legalMode;
    private boolean fullTurnStart;
    private int budgetMs = DEFAULT_BUDGET_MS;
    private double smoothLambda;
    private double smoothGiveBack = 1.0;
    private boolean repeatable;
    private long seed;
    private final SolveBudget solveBudget = new SolveBudget();
    private final RunTicksSettings runTicks = new RunTicksSettings();
    private String graphPresetName;
    private SolverGraph customGraph;

    private InputMode defaultInputs = InputMode.FORCE_45;
    private StrafeSide strafeSide = StrafeSide.A;
    private SmoothMode smoothMode = SmoothMode.TURN;
    private boolean smoothKeepSprint;
    private SprintMode defaultSprint = SprintMode.ALWAYS;
    private Slipperiness defaultSlipperiness = Slipperiness.AIR;

    private final Map<Integer, TickConstraints> ticks = new LinkedHashMap<>();

    private final List<BlockSelection> momentumBlocks = new ArrayList<>();
    private final List<BlockSelection> collisionBlocks = new ArrayList<>();
    private final List<BlockSelection> landBlocks = new ArrayList<>();

    /** Why the resimmed path left the solved path; picks the explanation tooltip in the result panel. */
    public enum DeviationKind { WALL, SNEAK, OTHER }

    private SolveResult result;
    private String applyDeviation;
    private DeviationKind applyDeviationKind;
    private int applyDeviationTick = -1;

    public int getStartTick() {
        return startTick;
    }

    public void setStartTick(int tick) {
        startTick = tick;
    }

    public int getLandingTick() {
        return landingTick;
    }

    public void setLandingTick(int tick) {
        landingTick = tick;
    }

    public boolean hasObjectiveTick() {
        return objectiveTick >= 0;
    }

    public int getObjectiveTick() {
        return objectiveTick;
    }

    public int effectiveObjectiveTick() {
        return hasObjectiveTick() ? objectiveTick : landingTick;
    }

    public void setObjectiveTick(int tick) {
        objectiveTick = tick < 0 ? -1 : tick;
    }

    public void clearObjectiveTick() {
        objectiveTick = -1;
    }

    public int getRouteStartTick() {
        return routeStartTick;
    }

    public void setRouteStartTick(int tick) {
        routeStartTick = Math.max(-1, tick);
    }

    public int getRouteEndTick() {
        return routeEndTick;
    }

    public void setRouteEndTick(int tick) {
        routeEndTick = Math.max(-1, tick);
    }

    public int[] getRouteSeams() {
        return routeSeams;
    }

    public void setRouteSeams(int[] tickAndLength) {
        routeSeams = tickAndLength == null ? new int[0] : tickAndLength;
    }

    private void remapSeams(java.util.function.IntUnaryOperator mapper) {
        int[] next = new int[routeSeams.length];
        int size = 0;
        for (int i = 0; i + 1 < routeSeams.length; i += 2) {
            int tick = mapper.applyAsInt(routeSeams[i]);
            if (tick < 0) continue;
            next[size++] = tick;
            next[size++] = routeSeams[i + 1];
        }
        routeSeams = java.util.Arrays.copyOf(next, size);
    }

    public Axis getAxis() {
        return axis;
    }

    public void setAxis(Axis axis) {
        this.axis = axis;
    }

    public Goal getGoal() {
        return goal;
    }

    public void setGoal(Goal goal) {
        this.goal = goal;
    }

    public void setGoalFromYaw(double yaw) {
        double facing = Angles.wrap(yaw);
        customAngle = false;
        if (facing > -45.0 && facing <= 45.0) {
            axis = Axis.Z;
            goal = Goal.MAX;
        } else if (facing > 45.0 && facing <= 135.0) {
            axis = Axis.X;
            goal = Goal.MIN;
        } else if (facing > -135.0 && facing <= -45.0) {
            axis = Axis.X;
            goal = Goal.MAX;
        } else {
            axis = Axis.Z;
            goal = Goal.MIN;
        }
    }

    public String goalLabel() {
        if (customAngle) return String.format(java.util.Locale.ROOT, "angle %.2f", customAngleDeg);
        return (goal == Goal.MAX ? "+" : "-") + axis.name();
    }

    public boolean isCustomAngle() {
        return customAngle;
    }

    public void setCustomAngle(boolean customAngle) {
        this.customAngle = customAngle;
    }

    public double getCustomAngleDeg() {
        return customAngleDeg;
    }

    public void setCustomAngleDeg(double customAngleDeg) {
        this.customAngleDeg = Angles.wrap(customAngleDeg);
    }

    public CustomAngleType getCustomAngleType() {
        return customAngleType;
    }

    public void setCustomAngleType(CustomAngleType type) {
        this.customAngleType = type != null ? type : CustomAngleType.POSITION;
    }

    public Effort getEffort() {
        return effort;
    }

    public void setEffort(Effort effort) {
        this.effort = effort;
        if (effort == Effort.FAST && budgetMs >= OPTIMIZE_TIER_MS) budgetMs = 0;
        if (effort == Effort.THOROUGH && budgetMs < OPTIMIZE_TIER_MS) budgetMs = OPTIMIZE_FALLBACK_MS;
    }

    public boolean isCustomBudget() {
        return effort == Effort.CUSTOM;
    }

    public void setCustomBudget(boolean custom) {
        effort = custom ? Effort.CUSTOM : tierFor(budgetMs);
    }

    public int getBudgetMs() {
        return budgetMs;
    }

    public void setBudgetMs(int ms) {
        budgetMs = clampInt(ms, 0, MAX_BUDGET_MS);
        if (effort != Effort.CUSTOM) effort = tierFor(budgetMs);
    }

    private static Effort tierFor(int ms) {
        return ms >= OPTIMIZE_TIER_MS ? Effort.THOROUGH : Effort.FAST;
    }

    public boolean isStopOnFeasible() {
        return stopOnFeasible;
    }

    public void setStopOnFeasible(boolean stopOnFeasible) {
        this.stopOnFeasible = stopOnFeasible;
    }

    public boolean isLegalMode() {
        return legalMode;
    }

    public void setLegalMode(boolean legalMode) {
        this.legalMode = legalMode;
    }

    public boolean isFullTurnStart() {
        return fullTurnStart;
    }

    public void setFullTurnStart(boolean fullTurnStart) {
        this.fullTurnStart = fullTurnStart;
    }

    public int getOptimizeSeconds() {
        return budgetMs / 1000;
    }

    public void setOptimizeSeconds(int v) {
        budgetMs = clampInt(v, 0, MAX_BUDGET_MS / 1000) * 1000;
    }

    public double getSmoothLambda() {
        return smoothLambda;
    }

    public void setSmoothLambda(double v) {
        smoothLambda = Math.max(0.0, v);
    }

    public double getSmoothGiveBack() {
        return smoothGiveBack;
    }

    public void setSmoothGiveBack(double v) {
        smoothGiveBack = Double.isNaN(v) ? 1.0 : Math.max(0.0, Math.min(1.0, v));
    }

    public boolean isRepeatable() {
        return repeatable;
    }

    public void setRepeatable(boolean repeatable) {
        this.repeatable = repeatable;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public SolveBudget getSolveBudget() {
        return solveBudget;
    }

    public RunTicksSettings getRunTicks() {
        return runTicks;
    }

    public String getGraphPresetName() {
        return graphPresetName;
    }

    public void setGraphPresetName(String name) {
        this.graphPresetName = name;
    }

    public SolverGraph getCustomGraph() {
        return customGraph;
    }

    public void setCustomGraph(SolverGraph graph) {
        this.customGraph = graph;
    }

    public boolean isStart(int tick) {
        return tick == startTick;
    }

    public boolean isLanding(int tick) {
        return tick == landingTick;
    }

    /** Keep the start/landing indices inside the current route. */
    public void clampTicks(int rowCount) {
        if (rowCount <= 0) return;
        startTick = clamp(startTick, rowCount);
        landingTick = clamp(landingTick, rowCount);
        if (hasObjectiveTick()) objectiveTick = clamp(objectiveTick, rowCount);
        if (routeStartTick >= rowCount) routeStartTick = rowCount - 1;
        if (routeEndTick >= rowCount) routeEndTick = rowCount - 1;
    }

    private static int clamp(int tick, int rowCount) {
        if (tick < 0) return 0;
        if (tick > rowCount - 1) return rowCount - 1;
        return tick;
    }

    public InputMode getDefaultInputs() {
        return defaultInputs;
    }

    public StrafeSide getStrafeSide() {
        return strafeSide;
    }

    public void setStrafeSide(StrafeSide side) {
        this.strafeSide = side;
    }

    public SmoothMode getSmoothMode() {
        return smoothMode;
    }

    public void setSmoothMode(SmoothMode mode) {
        this.smoothMode = mode == null ? SmoothMode.TURN : mode;
    }

    public boolean isSmoothKeepSprint() {
        return smoothKeepSprint;
    }

    public void setSmoothKeepSprint(boolean keep) {
        this.smoothKeepSprint = keep;
    }

    public void setDefaultInputs(InputMode mode) {
        this.defaultInputs = mode;
    }

    public SprintMode getDefaultSprint() {
        return defaultSprint;
    }

    public void setDefaultSprint(SprintMode mode) {
        this.defaultSprint = mode;
    }

    public Slipperiness getDefaultSlipperiness() {
        return defaultSlipperiness;
    }

    public void setDefaultSlipperiness(Slipperiness slip) {
        this.defaultSlipperiness = slip;
    }

    /** Clears any per-tick override facet that now matches the default state, so changing a default drops the overrides it makes redundant. */
    public void pruneRedundantOverrides() {
        for (TickConstraints tc : ticks.values()) {
            StateOverride ov = tc.getOverride();
            if (ov.overridesInputs() && ov.getInputs() == defaultInputs) ov.clearInputs();
            if (ov.overridesSprint() && ov.getSprint() == defaultSprint) ov.clearSprint();
            if (ov.overridesSlipperiness() && ov.getSlipperiness() == defaultSlipperiness) ov.clearSlipperiness();
            if (ov.overridesMedium() && ov.getMedium() == Medium.NONE) ov.clearMedium();
        }
    }

    // ---- row edits: tick-anchored data follows its rows (gh-89) ----------------

    /** Rows inserted at {@code index}: constraints/overrides and the start/landing flags at or past
     *  it slide down with their rows. */
    public void onRowsInserted(int index, int count, int rowCount) {
        if (count <= 0) return;
        if (rowCount == count) {
            startTick = 0;
            landingTick = count - 1;
            objectiveTick = -1;
            routeStartTick = -1;
            routeEndTick = -1;
            routeSeams = new int[0];
            return;
        }
        onRowsInserted(index, count);
    }

    public void onRowsInserted(int index, int count) {
        if (count <= 0) return;
        remapTicks(t -> t >= index ? t + count : t);
        if (startTick >= index) startTick += count;
        if (landingTick >= index) landingTick += count;
        if (objectiveTick >= index) objectiveTick += count;
        if (routeStartTick >= index) routeStartTick += count;
        if (routeEndTick >= index) routeEndTick += count;
        remapSeams(t -> t >= index ? t + count : t);
    }

    /** Rows removed at {@code descendingIndices} (the shape InputData.removeRows consumes): their
     *  tick entries die with the rows, everything below slides up. The start/landing flags slide to
     *  the row that takes the removed index's place (clamped by the per-frame clampTicks). */
    public void onRowsRemoved(List<Integer> descendingIndices) {
        if (descendingIndices.isEmpty()) return;
        final List<Integer> asc = new ArrayList<>(descendingIndices);
        Collections.sort(asc);
        remapTicks(t -> Collections.binarySearch(asc, t) >= 0 ? -1 : t - countBelow(asc, t));
        startTick -= countBelow(asc, startTick);
        landingTick -= countBelow(asc, landingTick);
        if (hasObjectiveTick()) objectiveTick -= countBelow(asc, objectiveTick);
        if (routeStartTick >= 0) routeStartTick -= countBelow(asc, routeStartTick);
        if (routeEndTick >= 0) routeEndTick -= countBelow(asc, routeEndTick);
        remapSeams(t -> Collections.binarySearch(asc, t) >= 0 ? -1 : t - countBelow(asc, t));
    }

    /** The row at {@code sourceIndex} was duplicated onto {@code sourceIndex + 1}: slide everything
     *  past the copy, then deep-copy the source tick's constraints and override onto it (gh-111). */
    public void onRowDuplicated(int sourceIndex) {
        onRowsInserted(sourceIndex + 1, 1);
        TickConstraints src = ticks.get(sourceIndex);
        if (src == null) return;
        TickConstraints dst = tickConstraints(sourceIndex + 1);
        for (Constraint c : src.getConstraints()) dst.getConstraints().add(c.copy());
        dst.getOverride().copyFrom(src.getOverride());
    }

    /** A row moved with InputData.moveRow's drop-line semantics: {@code to} is the gap index, a no-op
     *  when it neighbors {@code from}; otherwise list-remove at {@code from} + insert at the effective
     *  destination. Tick data rotates the same way. */
    public void onRowMoved(int from, int to) {
        if (from < 0 || to < 0 || from == to || from == to - 1) return;
        final int dest = from < to ? to - 1 : to;
        remapTicks(t -> mapMove(t, from, dest));
        startTick = mapMove(startTick, from, dest);
        landingTick = mapMove(landingTick, from, dest);
        if (hasObjectiveTick()) objectiveTick = mapMove(objectiveTick, from, dest);
        if (routeStartTick >= 0) routeStartTick = mapMove(routeStartTick, from, dest);
        if (routeEndTick >= 0) routeEndTick = mapMove(routeEndTick, from, dest);
        remapSeams(t -> mapMove(t, from, dest));
    }

    /** {@link #onRowMoved}'s index mapping for a single row-keyed value (same drop-line no-op semantics). */
    public static int mapRowMove(int t, int from, int to) {
        if (from < 0 || to < 0 || from == to || from == to - 1) return t;
        return mapMove(t, from, from < to ? to - 1 : to);
    }

    private static int mapMove(int t, int from, int dest) {
        if (t == from) return dest;
        if (from < dest) return (t > from && t <= dest) ? t - 1 : t;
        return (t >= dest && t < from) ? t + 1 : t;
    }

    private static int countBelow(List<Integer> ascending, int t) {
        int n = 0;
        for (int r : ascending) {
            if (r < t) n++;
            else break;
        }
        return n;
    }

    /** Rebuilds the tick map through {@code mapper} (a negative result drops the entry). Monotone
     *  shifts and rotations are bijective, so keys cannot collide. */
    private void remapTicks(java.util.function.IntUnaryOperator mapper) {
        Map<Integer, TickConstraints> next = new LinkedHashMap<>();
        for (Map.Entry<Integer, TickConstraints> e : ticks.entrySet()) {
            int t = mapper.applyAsInt(e.getKey());
            if (t >= 0) next.put(t, e.getValue());
        }
        ticks.clear();
        ticks.putAll(next);
    }

    public TickConstraints tickConstraints(int tick) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) {
            tc = new TickConstraints();
            ticks.put(tick, tc);
        }
        return tc;
    }

    public TickConstraints tickConstraintsOrNull(int tick) {
        return ticks.get(tick);
    }

    /** Tick indices that currently hold constraints or an override, in insertion order. */
    public List<Integer> populatedTicks() {
        return new ArrayList<>(ticks.keySet());
    }

    public Map<Integer, TickConstraints> ticksView() {
        return Collections.unmodifiableMap(ticks);
    }

    public boolean hasConstraints() {
        for (TickConstraints tc : ticks.values()) {
            if (!tc.getConstraints().isEmpty()) return true;
        }
        return false;
    }

    public void addConstraint(int tick) {
        tickConstraints(tick).getConstraints().add(Constraint.scalar(Constraint.Field.X, Constraint.Op.GT, 0.0));
    }

    /** Keep in sync with BoxStyle.HITBOX_HALF_WIDTH / AngleSolverEngine#HALF / ConstraintDeriver.HALF. */
    public static final double HITBOX_HALF_WIDTH = ConstraintDeriver.HALF;

    public void setFootprint(int tick, double xLo, double xHi, double zLo, double zHi) {
        setFootprint(tick, xLo, xHi, zLo, zHi, Double.NaN);
    }

    public void setFootprint(int tick, double xLo, double xHi, double zLo, double zHi, double surfaceY) {
        if (tick < 0) return;
        List<Constraint> list = tickConstraints(tick).getConstraints();
        list.removeIf(c -> c.isRange() && !c.isRelative()
                && (c.getField() == Constraint.Field.X || c.getField() == Constraint.Field.Z));
        list.add(Constraint.range(Constraint.Field.X, xLo, xHi, true, true));
        list.add(Constraint.range(Constraint.Field.Z, zLo, zHi, true, true));
        list.removeIf(AngleSolverState::isFootprintHeight);
        if (Double.isNaN(surfaceY)) return;
        list.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, surfaceY));
    }

    private static boolean isFootprintHeight(Constraint c) {
        return c.getField() == Constraint.Field.Y && !c.isRelative() && !c.isRange() && c.getOp() == Constraint.Op.EQ;
    }

    public double[] footprintOrNull(int tick) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return null;
        double xLo = Double.POSITIVE_INFINITY, xHi = Double.NEGATIVE_INFINITY;
        double zLo = Double.POSITIVE_INFINITY, zHi = Double.NEGATIVE_INFINITY;
        for (Constraint c : tc.getConstraints()) {
            if (!c.isRange() || c.isRelative()) continue;
            if (c.getField() == Constraint.Field.X) {
                xLo = Math.min(xLo, c.getLo());
                xHi = Math.max(xHi, c.getHi());
            } else if (c.getField() == Constraint.Field.Z) {
                zLo = Math.min(zLo, c.getLo());
                zHi = Math.max(zHi, c.getHi());
            }
        }
        if (xLo > xHi || zLo > zHi) return null;
        return new double[] {xLo, xHi, zLo, zHi};
    }

    public void clearFootprint(int tick) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return;
        tc.getConstraints().removeIf(c -> (c.isRange() && !c.isRelative()
                && (c.getField() == Constraint.Field.X || c.getField() == Constraint.Field.Z)) || isFootprintHeight(c));
    }

    public void putScalarReplacingDirection(int tick, Constraint wall) {
        if (tick < 0 || wall == null) return;
        List<Constraint> list = tickConstraints(tick).getConstraints();
        Constraint.Field field = wall.getField();
        boolean lower = isLowerBound(wall.getOp());
        list.removeIf(c -> !c.isRange() && !c.isRelative() && c.getField() == field
                && isWallOp(c.getOp()) && isLowerBound(c.getOp()) == lower);
        list.add(wall);
    }

    public void mergeWall(int tick, Constraint wall) {
        if (tick < 0 || wall == null) return;
        List<Constraint> list = tickConstraints(tick).getConstraints();
        Constraint.Field field = wall.getField();
        boolean lower = isLowerBound(wall.getOp());
        double finalVal = wall.getValue();

        for (int i = list.size() - 1; i >= 0; i--) {
            Constraint c = list.get(i);
            if (!c.isRange() && !c.isRelative() && c.getField() == field
                    && isWallOp(c.getOp()) && isLowerBound(c.getOp()) == lower) {
                if (lower) {
                    finalVal = Math.min(finalVal, c.getValue());
                } else {
                    finalVal = Math.max(finalVal, c.getValue());
                }
                list.remove(i);
            }
        }
        wall.setValue(finalVal);
        list.add(wall);
    }

    public void clearWall(int tick, Constraint.Field field, boolean lower) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return;
        tc.getConstraints().removeIf(c -> !c.isRange() && !c.isRelative() && c.getField() == field
                && isWallOp(c.getOp()) && isLowerBound(c.getOp()) == lower);
    }

    private static boolean isWallOp(Constraint.Op op) {
        return op == Constraint.Op.GE || op == Constraint.Op.GT
                || op == Constraint.Op.LE || op == Constraint.Op.LT;
    }

    private static boolean isLowerBound(Constraint.Op op) {
        return op == Constraint.Op.GE || op == Constraint.Op.GT;
    }

    /** Drops every constraint on ticks in [fromTick, toTick] (state overrides are left intact). Used by the
     *  block generator, which authors the segment from scratch on each run. */
    public void clearConstraintsInRange(int fromTick, int toTick) {
        for (Map.Entry<Integer, TickConstraints> e : ticks.entrySet()) {
            int t = e.getKey();
            if (t >= fromTick && t <= toTick) e.getValue().getConstraints().clear();
        }
    }

    public void deleteConstraint(int tick, int index) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return;
        List<Constraint> list = tc.getConstraints();
        if (index >= 0 && index < list.size()) list.remove(index);
    }

    public void moveConstraint(int fromTick, int index, int toTick) {
        Constraint c = removeAt(fromTick, index);
        if (c != null) tickConstraints(toTick).getConstraints().add(c);
    }

    public void copyConstraint(int fromTick, int index, int toTick) {
        TickConstraints src = ticks.get(fromTick);
        if (src == null) return;
        List<Constraint> list = src.getConstraints();
        if (index < 0 || index >= list.size()) return;
        tickConstraints(toTick).getConstraints().add(list.get(index).copy());
    }

    public void duplicateConstraint(int tick, int index) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return;
        List<Constraint> list = tc.getConstraints();
        if (index >= 0 && index < list.size()) list.add(list.get(index).copy());
    }

    private Constraint removeAt(int tick, int index) {
        TickConstraints tc = ticks.get(tick);
        if (tc == null) return null;
        List<Constraint> list = tc.getConstraints();
        if (index < 0 || index >= list.size()) return null;
        return list.remove(index);
    }

    public List<BlockSelection> getMomentumBlocks() {
        return momentumBlocks;
    }

    public List<BlockSelection> getCollisionBlocks() {
        return collisionBlocks;
    }

    public List<BlockSelection> getLandBlocks() {
        return landBlocks;
    }

    private List<BlockSelection> blocksFor(BlockSelection.Kind kind) {
        switch (kind) {
            case MOMENTUM: return momentumBlocks;
            case LAND: return landBlocks;
            case COLLISION:
            default: return collisionBlocks;
        }
    }

    public void addBlock(BlockSelection block) {
        if (block != null) blocksFor(block.kind).add(block);
    }

    public void toggleBlock(BlockSelection block) {
        if (block == null) return;
        boolean alreadySameRole = containsAt(blocksFor(block.kind), block.x, block.y, block.z);
        removeBlockAt(block.x, block.y, block.z);
        if (!alreadySameRole) blocksFor(block.kind).add(block);
    }

    private static boolean containsAt(List<BlockSelection> list, int x, int y, int z) {
        for (BlockSelection b : list) {
            if (b.x == x && b.y == y && b.z == z) return true;
        }
        return false;
    }

    public void removeBlockAt(int x, int y, int z) {
        momentumBlocks.removeIf(b -> b.x == x && b.y == y && b.z == z);
        collisionBlocks.removeIf(b -> b.x == x && b.y == y && b.z == z);
        landBlocks.removeIf(b -> b.x == x && b.y == y && b.z == z);
    }

    public boolean hasAnyBlocks() {
        return !momentumBlocks.isEmpty() || !collisionBlocks.isEmpty() || !landBlocks.isEmpty();
    }

    public void clearBlocks() {
        momentumBlocks.clear();
        collisionBlocks.clear();
        landBlocks.clear();
    }

    public SolveResult getResult() {
        return result;
    }

    public void clearResult() {
        result = null;
        applyDeviation = null;
        applyDeviationKind = null;
        applyDeviationTick = -1;
    }

    public void setResult(SolveResult result) {
        this.result = result;
    }

    /** Post-apply check: where the resimmed path first left the solved path, null = matched (or no apply yet). */
    public String getApplyDeviation() {
        return applyDeviation;
    }

    public DeviationKind getApplyDeviationKind() {
        return applyDeviationKind;
    }

    public int getApplyDeviationTick() {
        return applyDeviationTick;
    }

    public void setApplyDeviation(String message, DeviationKind kind) {
        setApplyDeviation(message, kind, -1);
    }

    public void setApplyDeviation(String message, DeviationKind kind, int tick) {
        this.applyDeviation = message;
        this.applyDeviationKind = message == null ? null : kind;
        this.applyDeviationTick = message == null ? -1 : tick;
    }

    /** Wipes all state back to construction defaults; used before loading a saved problem. */
    public void reset() {
        startTick = 0;
        landingTick = 0;
        objectiveTick = -1;
        routeStartTick = -1;
        routeEndTick = -1;
        routeSeams = new int[0];
        axis = Axis.X;
        goal = Goal.MAX;
        customAngle = false;
        customAngleDeg = 0.0;
        customAngleType = CustomAngleType.POSITION;
        effort = Effort.FAST;
        stopOnFeasible = true;
        legalMode = false;
        fullTurnStart = false;
        budgetMs = DEFAULT_BUDGET_MS;
        solveBudget.resetToDefaults();
        graphPresetName = null;
        customGraph = null;
        defaultInputs = InputMode.FORCE_45;
        strafeSide = StrafeSide.A;
        defaultSprint = SprintMode.ALWAYS;
        defaultSlipperiness = Slipperiness.AIR;
        ticks.clear();
        clearBlocks();
        clearResult();
        runTicks.resetToDefaults();
        smoothLambda = 0.0;
        smoothGiveBack = 1.0;
        repeatable = false;
        seed = 0L;
    }

}
