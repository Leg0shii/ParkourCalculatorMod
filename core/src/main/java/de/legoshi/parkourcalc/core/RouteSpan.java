package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputOverlay;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteSpan implements RouteWindow.Host, AngleSolverTable.RouteMarks, InputOverlay.RouteSpanMenu {

    static final boolean SHOWN = Boolean.getBoolean("pkc.route.window");
    private static final int NONE = -1;
    private static final int FIRST_ROW = -2;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController search;
    private final BooleanSupplier open;
    private final IntFunction<Boolean> onGround;
    private final Runnable addEnd;
    private int startId = NONE;
    private int beforeStartId = NONE;
    private int endId = NONE;
    private boolean improving;
    private int before;
    private boolean[] groundAfter = new boolean[0];

    RouteSpan(InputData inputData, AngleSolverState solverState, RouteSearchController search, BooleanSupplier open,
              IntFunction<Boolean> onGround, Runnable addEnd) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.search = search;
        this.open = open;
        this.onGround = onGround;
        this.addEnd = addEnd;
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
        int start = indexOf(startId);
        if (start >= 0) return start;
        int row = beforeStartId == FIRST_ROW ? 0 : indexOf(beforeStartId) + 1;
        if (startId == NONE || beforeStartId == NONE || row == 0 && beforeStartId != FIRST_ROW || row >= inputData.size()) return end();
        startId = inputData.get(row).getId();
        return row;
    }

    @Override
    public int end() {
        int end = indexOf(endId);
        return end < 0 ? search.endIndex() : end;
    }

    @Override
    public void setStart(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        int end = end();
        markStart(row);
        if (end >= 0 && end < row) endId = startId;
    }

    @Override
    public void setEnd(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        int start = start();
        endId = inputData.get(row).getId();
        if (start < 0 || start > row) markStart(row);
    }

    @Override
    public void addEndRow() {
        addEnd.run();
        int end = search.endIndex();
        if (end < 0) return;
        endId = inputData.get(end).getId();
        markStart(end);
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
        return end() - start() < 2 ? "There are no ticks between Start and End to improve." : null;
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
        search.shortenSpan(start(), end() - 1);
    }

    @Override
    public void recalculate() {
        begin(false);
        search.recalculate(start(), end() - 1);
    }

    private void begin(boolean improve) {
        markStart(start());
        endId = inputData.get(end()).getId();
        improving = improve;
        before = end() - start();
        int after = end() + 1;
        groundAfter = new boolean[Math.max(0, inputData.size() + 1 - after)];
        for (int i = 0; i < groundAfter.length; i++) groundAfter[i] = Boolean.TRUE.equals(onGround.apply(after + i));
    }

    private void markStart(int row) {
        startId = inputData.get(row).getId();
        beforeStartId = row == 0 ? FIRST_ROW : inputData.get(row - 1).getId();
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

    private String change() {
        return String.format(Locale.ROOT, "%d to %d ticks", before, ticksNow());
    }

    @Override
    public String message() {
        if (phase() == RouteWindow.Phase.FOUND) {
            return before == 0 ? String.format(Locale.ROOT, "%d ticks, from tick %d to %d", ticksNow(), start() + 1, end() + 1)
                    : change() + ", the rows after End moved up";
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

    private int indexOf(int id) {
        if (id == NONE) return NONE;
        List<InputRow> rows = inputData.getRows();
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).getId() == id) return i;
        }
        return NONE;
    }
}
