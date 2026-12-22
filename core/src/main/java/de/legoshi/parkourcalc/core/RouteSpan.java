package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputOverlay;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteSpan implements RouteWindow.Host, AngleSolverTable.RouteMarks, InputOverlay.RouteSpanMenu,
        ConstraintKeyController.GoalRow {

    static final boolean SHOWN = !"false".equals(System.getProperty("pkc.route.ownWindow"));
    static final boolean GOAL_AFTER_GOAL = "true".equals(System.getProperty("pkc.route.goalAfterGoal"));
    private static final int NONE = -1;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController search;
    private final BooleanSupplier open;
    private final IntFunction<Boolean> onGround;
    private final Runnable addEnd;
    private final Runnable changed;
    private int searchedFrom = NONE;
    private boolean improving;
    private int before;
    private boolean[] groundAfter = new boolean[0];
    private Set<Integer> selectedAtSearch = new HashSet<Integer>();

    RouteSpan(InputData inputData, AngleSolverState solverState, RouteSearchController search, BooleanSupplier open,
              IntFunction<Boolean> onGround, Runnable addEnd, Runnable changed) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.search = search;
        this.open = open;
        this.onGround = onGround;
        this.addEnd = addEnd;
        this.changed = changed;
    }

    @Override
    public boolean shown() {
        return open.getAsBoolean();
    }

    @Override
    public int rowCount() {
        return inputData.size();
    }

    @Override
    public int start() {
        keepStart();
        int start = solverState.getRouteStartTick();
        return start >= inputData.size() ? NONE : start;
    }

    @Override
    public int end() {
        int end = solverState.getRouteEndTick();
        return end >= inputData.size() ? NONE : end;
    }

    @Override
    public void setStart(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        keepStart();
        solverState.setRouteStartTick(row);
        if (end() >= 0 && end() < row) solverState.setRouteEndTick(row);
        changed.run();
    }

    @Override
    public void setEnd(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        keepStart();
        solverState.setRouteEndTick(row);
        if (start() < 0 || start() > row) solverState.setRouteStartTick(row);
        changed.run();
    }

    @Override
    public boolean canAddEndRow() {
        return search.canAddEnd();
    }

    @Override
    public void addEndRow() {
        addEnd.run();
        int end = search.endIndex();
        if (end < 0) return;
        solverState.setRouteStartTick(end);
        solverState.setRouteEndTick(end);
        changed.run();
    }

    @Override
    public int rowForMark(Set<Integer> selectedRows) {
        if (!shown() || search.isRunning() || inputData.size() == 0) return NONE;
        if (!selectedRows.isEmpty() && !selectedRows.equals(selectedAtSearch)) return NONE;
        int end = end();
        if (end >= 0 && !hasRowsBetween()) return end;
        return end < 0 || end == inputData.size() - 1 ? nextGoal() : NONE;
    }

    private int nextGoal() {
        int from = inputData.size() - 1;
        boolean landing = search.isBlankLanding(from);
        int end = search.addNextEnd();
        if (end < 0) return NONE;
        solverState.setRouteStartTick(landing ? from : end);
        solverState.setRouteEndTick(end);
        changed.run();
        return end;
    }

    boolean hasRowsBetween() {
        int start = start();
        int ticks = end() - start;
        return ticks > 1 || ticks == 1 && !search.isBlankLanding(start);
    }

    void searchToGoal(Set<Integer> selectedRows) {
        selectedAtSearch = new HashSet<Integer>(selectedRows);
        recalculate();
    }

    private void keepStart() {
        if (searchedFrom == NONE) return;
        RouteSearchController.Phase now = search.phase();
        if (now == RouteSearchController.Phase.RUNNING || now == RouteSearchController.Phase.FOUND) {
            int from = search.insertedAt();
            solverState.setRouteStartTick(from >= 0 && from < searchedFrom ? from : searchedFrom);
        }
        if (!search.isRunning()) searchedFrom = NONE;
    }

    @Override
    public String goalText() {
        int end = end();
        StringBuilder text = new StringBuilder();
        for (Constraint c : goalConstraints(end)) {
            if (text.length() > 0) text.append("\n");
            text.append(ConstraintText.fieldLabel(c)).append(' ').append(ConstraintText.chip(c));
        }
        if (text.length() > 0) return text.toString();
        return end > start() ? "Where your path stands at tick " + (end + 1) : "Put X or Z constraints on tick " + (end + 1);
    }

    @Override
    public boolean ownGoal() {
        return !goalConstraints(end()).isEmpty();
    }

    private List<Constraint> goalConstraints(int end) {
        List<Constraint> own = new java.util.ArrayList<Constraint>();
        TickConstraints at = end < 0 ? null : solverState.tickConstraintsOrNull(end);
        if (at == null) return own;
        for (Constraint c : at.getConstraints()) {
            if (ConstraintGoal.counts(c)) own.add(c);
        }
        return own;
    }

    @Override
    public String cannotImprove() {
        if (end() - start() < 2) return "There are no ticks between Start and End to improve.";
        return search.lacksFastWorld() ? "Improve does not work on this Minecraft version yet." : null;
    }

    @Override
    public String cannotRecalculate() {
        if (new ConstraintGoal(goalConstraints(end())).hasPlace()) return null;
        if (end() == start()) return "Put X or Z constraints on the Route End first.";
        return Boolean.TRUE.equals(onGround.apply(end())) ? null
                : "Your path is in the air at the Route End. Put X or Z constraints on it or choose a tick on the ground.";
    }

    @Override
    public void improve() {
        begin(true);
        search.shortenSpan(searchedFrom, end() - 1);
    }

    @Override
    public void recalculate() {
        begin(false);
        search.recalculate(searchedFrom, end() - 1);
    }

    private void begin(boolean improve) {
        improving = improve;
        before = hasRowsBetween() ? end() - start() : 0;
        int after = end() + 1;
        groundAfter = new boolean[Math.max(0, inputData.size() + 1 - after)];
        for (int i = 0; i < groundAfter.length; i++) groundAfter[i] = Boolean.TRUE.equals(onGround.apply(after + i));
        searchedFrom = start();
    }

    @Override
    public void stop() {
        search.cancel();
    }

    @Override
    public RouteWindow.Phase phase() {
        switch (search.phase()) {
            case RUNNING:
                return search.calmingAfterStop() ? RouteWindow.Phase.CALMING : RouteWindow.Phase.RUNNING;
            case FOUND:
                return RouteWindow.Phase.FOUND;
            case FAILED:
                return search.failure().startsWith("Stopped") ? RouteWindow.Phase.STOPPED : RouteWindow.Phase.FAILED;
            default:
                return RouteWindow.Phase.IDLE;
        }
    }

    @Override
    public boolean improving() {
        return improving;
    }

    @Override
    public int ticksNow() {
        return search.isRunning() ? search.improvingTicks() : search.foundTicks();
    }

    @Override
    public double elapsedSeconds() {
        return search.elapsedSeconds();
    }

    @Override
    public String status() {
        String at = String.format(Locale.ROOT, "Tick %d · %,d states", search.depth(), search.expanded());
        if (before == 0) return at;
        return ticksNow() > 0 ? change() : String.format(Locale.ROOT, "%d ticks now", before);
    }

    private String afterEnd() {
        int steered = search.ticksBack();
        if (steered <= 0) return ticksNow() == before ? "" : ", the rows after End moved " + (ticksNow() < before ? "up" : "down");
        return String.format(Locale.ROOT, ". The first %d ticks after End turn differently now, then your rows run as before.", steered);
    }

    private String change() {
        return String.format(Locale.ROOT, "%d to %d ticks", before, ticksNow());
    }

    @Override
    public String message() {
        if (phase() == RouteWindow.Phase.FOUND) {
            return before == 0 ? String.format(Locale.ROOT, "%d ticks, from tick %d to %d", ticksNow(),
                    search.insertedAt() + 1, search.insertedAt() + ticksNow() + 1)
                    : change() + afterEnd();
        }
        String failure = search.failure();
        if (improving && phase() == RouteWindow.Phase.FAILED && failure.startsWith("No shorter")) {
            return String.format(Locale.ROOT, "Your %d ticks stay as they are.", before);
        }
        return failure;
    }

    @Override
    public String warning() {
        if (phase() != RouteWindow.Phase.FOUND || before == 0) return null;
        int after = end() + 1;
        if (after == 0 || inputData.size() + 1 - after != groundAfter.length) return null;
        for (int i = 0; i < groundAfter.length; i++) {
            Boolean now = onGround.apply(after + i);
            if (now == null) return null;
            if (now != groundAfter[i]) {
                return String.format(Locale.ROOT, "From tick %d on the rows after End %s", after + i + 1,
                        groundAfter[i] ? "miss a landing they made before." : "land where they were in the air before.");
            }
        }
        return null;
    }

    @Override
    public RouteWindow.Path[] paths() {
        RouteSearchController.PathChoice choice = search.pathChoice();
        if (choice == null) return null;
        RouteWindow.Path[] out = new RouteWindow.Path[choice.count()];
        for (int i = 0; i < out.length; i++) out[i] = new RouteWindow.Path(choice.ticks(i), choice.turned(i), choice.largest(i));
        return out;
    }

    @Override
    public int pathShown() {
        RouteSearchController.PathChoice choice = search.pathChoice();
        return choice == null ? 0 : choice.shown();
    }

    @Override
    public void showPath(int path) {
        search.showPath(path);
    }
}
