package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.render.ConstraintShapes;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.HudMessages;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputOverlay;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class RouteSpan implements AngleSolverTable.RouteMarks, InputOverlay.RouteSpanMenu,
        ConstraintKeyController.GoalRow {

    enum End { NONE, REFUSED, STOPPED, EDITED, BROKEN, UNCHANGED, NO_ROUTE, FOUND }

    enum After { NONE, CHECKING, SAME, MISSED }

    static final int SEARCH = 0;
    static final int SHORTEN = 1;
    static final int SMOOTH = 2;
    static final String SEARCHING = "Route is still searching";
    private static final String SEAM_SLOT = "seam";
    private static final int NONE = -1;
    private static final int NEVER = -2;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController search;
    private final Settings settings;
    private final SelectionManager selection;
    private final RouteGame game;
    private RouteWindow.Mode mode = RouteWindow.Mode.EXTEND;
    private RouteWindow.Mode searched = RouteWindow.Mode.EXTEND;
    private RouteSeams.Change change = RouteSeams.Change.BEGUN;
    private List<int[]> seamsWere = Collections.emptyList();
    private Set<Integer> markedWith;
    private int searchedFrom = NONE;
    private int first;
    private int before;
    private int written;
    private int stage;
    private int seam = NONE;
    private boolean seamGone;
    private boolean keepsGoal;
    private boolean recalculated;
    private int startBeforeKept = NEVER;
    private boolean extendedLast;
    private boolean stoodOnGoal = true;
    private int touches;
    private boolean[] groundAfter = new boolean[0];
    private int checkedFor = NONE;
    private int checkedTo;
    private After after = After.NONE;

    public RouteSpan(InputData inputData, AngleSolverState solverState, RouteSearchController search, Settings settings,
                     SelectionManager selection, RouteGame game) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.search = search;
        this.settings = settings;
        this.selection = selection;
        this.game = game;
        search.setPressesButtons(() -> settings.routeButtons, game::pitchAt);
        search.setOnWritten(this::written);
    }

    @Override
    public boolean shown() {
        return settings.viewRoute;
    }

    public int rowCount() {
        return inputData.size();
    }

    @Override
    public boolean isRunning() {
        return search.isRunning();
    }

    public RouteWindow.Mode mode() {
        return mode;
    }

    public void setMode(RouteWindow.Mode wanted) {
        if (search.isRunning() || wanted == mode && !keepsGoal && !recalculated) return;
        dropResult();
        mode = wanted;
        keepsGoal = recalculated = false;
        if (mode == RouteWindow.Mode.IMPROVE && extendedLast) {
            List<int[]> seams = seams();
            if (!seams.isEmpty()) spanOver(seams, seams.size() - 1);
        }
        if (mode == RouteWindow.Mode.EXTEND || storedEnd() >= 0) return;
        solverState.setRouteStartTick(0);
        solverState.setRouteEndTick(inputData.size() - 1);
        game.changed();
    }

    @Override
    public int start() {
        follow();
        if (automatic()) return hasPendingGoal() ? pendingStart() : isLanding(lastRow()) ? lastRow() : inputData.size();
        int start = solverState.getRouteStartTick();
        if (start < 0 && storedEnd() >= 0) return 0;
        return start >= inputData.size() ? NONE : start;
    }

    @Override
    public int end() {
        if (automatic()) return hasPendingGoal() ? lastRow() : start() + 1;
        return storedEnd();
    }

    private int storedEnd() {
        int end = solverState.getRouteEndTick();
        return end >= inputData.size() ? NONE : end;
    }

    private boolean automatic() {
        return mode == RouteWindow.Mode.EXTEND && !search.isRunning();
    }

    private int lastRow() {
        return inputData.size() - 1;
    }

    private boolean isLanding(int row) {
        return row >= 0 && search.isBlankLanding(row);
    }

    private boolean hasPendingGoal() {
        int last = lastRow();
        return isLanding(last) && new ConstraintGoal(search.goal(last)).hasPlace() && !standsOnGoal(last);
    }

    private boolean standsOnGoal(int row) {
        TickState at = game.stateAt(row);
        if (at != null) stoodOnGoal = at.onGround && holds(search.goal(row), at);
        return stoodOnGoal;
    }

    private static boolean holds(List<Constraint> goal, TickState at) {
        for (Constraint c : goal) {
            if (!ConstraintShapes.satisfied(c, at.position)) return false;
        }
        return true;
    }

    private int pendingStart() {
        int last = lastRow();
        return startsRightBefore(last) || last > 0 && isLanding(last - 1) ? last - 1 : last;
    }

    private boolean startsRightBefore(int end) {
        return end > 0 && solverState.getRouteEndTick() == end && solverState.getRouteStartTick() == end - 1 && search.isIdle(end - 1);
    }

    @Override
    public void setStart(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        boolean keeps = opensGoal();
        int before = keepsGoal ? startBeforeKept : solverState.getRouteStartTick();
        choosesTicks();
        if (keeps) {
            mode = RouteWindow.Mode.RECALCULATE;
            keepsGoal = true;
            solverState.setRouteEndTick(lastRow());
            startBeforeKept = before == row ? NEVER : before;
        }
        solverState.setRouteStartTick(row);
        if (storedEnd() < row) solverState.setRouteEndTick(Math.max(row, storedEnd() < 0 ? lastRow() : row));
        game.changed();
    }

    private boolean opensGoal() {
        return (mode == RouteWindow.Mode.EXTEND || keepsGoal && storedEnd() == lastRow()) && hasPendingGoal();
    }

    @Override
    public void setEnd(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        choosesTicks();
        solverState.setRouteEndTick(row);
        int start = solverState.getRouteStartTick();
        if (start < 0 || start > row) solverState.setRouteStartTick(start < 0 ? 0 : row);
        game.changed();
    }

    @Override
    public void setSpan(int first, int last) {
        if (search.isRunning() || first < 0 || last < first || last >= inputData.size()) return;
        choosesTicks();
        solverState.setRouteStartTick(first);
        solverState.setRouteEndTick(last);
        game.changed();
    }

    private void choosesTicks() {
        dropResult();
        leaveExtend();
        seam = NONE;
        extendedLast = false;
    }

    private void leaveExtend() {
        if (mode == RouteWindow.Mode.EXTEND || keepsGoal) mode = RouteWindow.Mode.IMPROVE;
        keepsGoal = recalculated = false;
    }

    private void dropResult() {
        follow();
        search.forgetResult();
    }

    public void markStart() {
        mark(true);
    }

    public void markEnd() {
        mark(false);
    }

    private void mark(boolean start) {
        if (search.isRunning()) {
            game.say(null, SEARCHING, HudMessageStyle.COLOR_WARN);
            return;
        }
        touches++;
        game.wakeHelper();
        int row = markedRow(start);
        if (row >= inputData.size() || row < 0 && !overSeam(start ? -1 : 1)) {
            game.say(null, "No tick selected", HudMessageStyle.COLOR_WARN);
            return;
        }
        if (!settings.viewRoute) {
            settings.viewRoute = true;
            game.settingsChanged();
        }
        if (row < 0) return;
        if (start && (mode == RouteWindow.Mode.EXTEND || keepsGoal) && isLanding(lastRow()) && !search.goal(lastRow()).isEmpty()) game.simulateTo(RouteGame.ALL_ROWS);
        if (start) setStart(row);
        else setEnd(row);
        markedWith = new HashSet<Integer>(selection.getSelected());
        String text = keepsGoal ? String.format(Locale.ROOT, "Route recalculate · T%d to the goal", start() + 1)
                : String.format(Locale.ROOT, "Route %s · %s", start ? "start" : "end", ticks());
        game.say(null, text, HudMessages.COLOR_DEFAULT);
    }

    private int markedRow(boolean start) {
        if (selection.isEmpty()) return NONE;
        Set<Integer> rows = selection.getSelectedRows();
        return rows.isEmpty() ? 0 : start ? Collections.min(rows) : Collections.max(rows);
    }

    private String ticks() {
        return String.format(Locale.ROOT, "T%d-T%d", start() + 1, end() + 1);
    }

    private List<int[]> seams() {
        return RouteSeams.sorted(solverState.getRouteSeams(), inputData.size());
    }

    private boolean overSeam(int by) {
        List<int[]> seams = seams();
        if (seams.isEmpty() && !hasRoute()) return false;
        follow();
        int wanted = seam == NONE ? seams.size() - 1 : by > 0 && seamGone ? seam : Math.min(seam, seams.size()) + by;
        dropResult();
        leaveExtend();
        extendedLast = false;
        String at = "";
        if (!seams.isEmpty()) {
            int to = Math.max(0, Math.min(wanted, seams.size() - 1));
            spanOver(seams, to);
            at = String.format(Locale.ROOT, " · seam %d of %d%s", to + 1, seams.size(),
                    wanted < to ? " · no earlier one" : wanted > to ? " · no later one" : "");
        }
        game.say(SEAM_SLOT, "Route " + mode.name().toLowerCase(Locale.ROOT) + " · " + ticks() + at, HudMessages.COLOR_DEFAULT);
        return true;
    }

    private boolean hasRoute() {
        return storedEnd() - solverState.getRouteStartTick() > 1 && solverState.getRouteStartTick() >= 0 && !hasPendingGoal();
    }

    private void spanOver(List<int[]> seams, int index) {
        seam = index;
        seamGone = false;
        extendedLast = false;
        int[] span = RouteSeams.span(seams.get(index), hasPendingGoal() ? pendingStart() : lastRow(), this::simulatedOnGround);
        solverState.setRouteStartTick(span[0]);
        solverState.setRouteEndTick(span[1]);
        game.changed();
    }

    private boolean simulatedOnGround(int row) {
        game.simulateTo(row);
        return grounded(row);
    }

    public void onUndo() {
        seam = NONE;
        seamGone = false;
        extendedLast = false;
        if (keepsGoal && !recalculated && solverState.getRouteStartTick() == startBeforeKept) backToExtend();
    }

    private void backToExtend() {
        mode = RouteWindow.Mode.EXTEND;
        keepsGoal = recalculated = false;
    }

    public void onTasReplaced() {
        onUndo();
        if (keepsGoal) backToExtend();
        recalculated = false;
        markedWith = null;
        searchedFrom = NONE;
    }

    @Override
    public int rowForMark(Set<Integer> selectedRows, boolean plain) {
        if (!shown() || search.isRunning() || blocksMark(selectedRows)) return NONE;
        game.simulateTo(RouteGame.ALL_ROWS);
        follow();
        if (plain && extendsNext()) {
            backToExtend();
        }
        if (mode != RouteWindow.Mode.EXTEND) return end();
        search.forgetResult();
        if (!hasPendingGoal() && !(isLanding(lastRow()) && startsRightBefore(lastRow()))) return nextGoal();
        search.endsAt(lastRow());
        return lastRow();
    }

    private boolean extendsNext() {
        return mode == RouteWindow.Mode.IMPROVE || mode == RouteWindow.Mode.RECALCULATE && recalculated;
    }

    @Override
    public boolean marksBlocks(boolean plain) {
        follow();
        return shown() && (mode == RouteWindow.Mode.EXTEND || plain && extendsNext());
    }

    @Override
    public boolean refusesMark(Set<Integer> selectedRows) {
        if (!search.isRunning()) return false;
        boolean locked = selectedRows.isEmpty();
        for (int row : selectedRows) locked |= row >= start() && row <= end();
        if (locked) game.say(null, SEARCHING, HudMessageStyle.COLOR_WARN);
        return locked;
    }

    @Override
    public void marked(boolean goal, int row) {
        touches++;
        if (!shown()) return;
        game.say(null, !goal ? "Constraint · T" + (row + 1)
                : mode == RouteWindow.Mode.EXTEND ? "Route goal · next" : "Route goal · " + ticks(), HudMessages.COLOR_DEFAULT);
    }

    @Override
    public void nothingToMark() {
        if (shown()) game.say(null, "Route · no block in sight", HudMessageStyle.COLOR_WARN);
    }

    private boolean blocksMark(Set<Integer> selectedRows) {
        if (selectedRows.isEmpty()) return false;
        return mode != RouteWindow.Mode.EXTEND || selectedRows.size() > 1 || !selectedRows.contains(lastRow())
                || !isLanding(lastRow()) || search.goal(lastRow()).isEmpty();
    }

    boolean marksSelection() {
        return !selection.isEmpty();
    }

    String deselectHint() {
        Set<Integer> rows = selection.getSelectedRows();
        return !blocksMark(rows) ? "" : rows.size() > 1 ? "deselect your ticks, then "
                : "deselect tick " + (rows.iterator().next() + 1) + ", then ";
    }

    public boolean isGoal(int row) {
        return search.isEnd(row) || row == end();
    }

    private int nextGoal() {
        int from = inputData.size() == 0 ? firstRow() : isLanding(lastRow()) ? lastRow() : search.addNextEnd();
        int end = search.addNextEnd();
        if (end < 0) return NONE;
        solverState.setRouteStartTick(from);
        solverState.setRouteEndTick(end);
        game.changed();
        return end;
    }

    private int firstRow() {
        inputData.addRowAt(0);
        return 0;
    }

    void follow() {
        if (searchedFrom == NONE && keepsGoal && !recalculated && !search.isRunning() && !opensGoal()) backToExtend();
        if (searchedFrom == NONE) return;
        RouteSearchController.Phase now = search.phase();
        if (now == RouteSearchController.Phase.RUNNING || now == RouteSearchController.Phase.FOUND) solverState.setRouteStartTick(searchedFrom);
        stage = Math.max(stage, reached());
        if (search.isRunning()) return;
        searchedFrom = NONE;
        boolean routed = search.foundTicks() > 0 && !search.wasEdited();
        extendedLast = routed && change == RouteSeams.Change.BEGUN;
        recalculated = routed || searchEnd() == End.UNCHANGED;
    }

    private int reached() {
        boolean remembered = search.isRemembered() && !search.isRunning();
        if (search.foundTicks() == 0) return searched == RouteWindow.Mode.IMPROVE ? SHORTEN : SEARCH;
        return (search.isSearched() || remembered) && search.shown().clicks.length == 0 ? SMOOTH : SHORTEN;
    }

    int stage() {
        follow();
        return stage;
    }

    int startedFrom() {
        return first;
    }

    int before() {
        return before;
    }

    int touches() {
        return touches;
    }

    boolean begins() {
        return change == RouteSeams.Change.BEGUN;
    }

    boolean improves() {
        return searched == RouteWindow.Mode.IMPROVE;
    }

    boolean extended() {
        return searched == RouteWindow.Mode.EXTEND;
    }

    boolean recalculatesOverSeams() {
        return mode == RouteWindow.Mode.RECALCULATE && !keepsGoal;
    }

    int seamsBehindKey() {
        int count = seams().size();
        return seam == NONE ? count : Math.min(seam, count);
    }

    boolean isAtSeam() {
        return seam != NONE;
    }

    public boolean hasGoal() {
        return !search.goal(goalRow()).isEmpty();
    }

    private int goalRow() {
        return automatic() && !hasPendingGoal() ? NONE : end();
    }

    public String[] goalLines() {
        int row = goalRow();
        List<Constraint> goal = search.goal(row);
        if (goal.isEmpty() && row >= 0 && row > start()) return new String[]{"Where your path stands", "at tick " + (row + 1)};
        String unset = goal.isEmpty() ? "not set" : "free";
        String height = part(goal, Constraint.Field.Y, "");
        return new String[]{part(goal, Constraint.Field.X, "X " + unset),
                part(goal, Constraint.Field.Z, "Z " + unset) + (height.isEmpty() ? "" : "  " + height)};
    }

    private static String part(List<Constraint> goal, Constraint.Field field, String none) {
        StringBuilder text = new StringBuilder();
        for (Constraint c : goal) {
            if (c.getField() != field) continue;
            if (text.length() > 0) text.append(", ");
            text.append(ConstraintText.fieldLabel(c)).append(' ');
            if (!c.isRange() && c.getOp() != Constraint.Op.EQ) text.append(c.getOp().glyph).append(' ');
            text.append(ConstraintText.chip(c));
        }
        return text.length() == 0 ? none : text.toString();
    }

    public void setPressesButtons(boolean presses) {
        if (search.isRunning() || settings.routeButtons == presses) return;
        dropResult();
        settings.routeButtons = presses;
        game.settingsChanged();
    }

    String refusal() {
        if (mode == RouteWindow.Mode.EXTEND) return hasPendingGoal() ? null : "Mark a goal first";
        int ticks = end() - start();
        if (mode == RouteWindow.Mode.IMPROVE) return ticks < 2 ? "Improve needs at least two ticks from Start to End" : null;
        if (new ConstraintGoal(search.goal(end())).hasPlace()) return null;
        if (ticks < 1) return "End has to be a tick after Start, or needs X or Z constraints";
        return grounded(end()) ? null : "Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it";
    }

    public boolean canSearch() {
        return !search.isRunning() && refusal() == null;
    }

    public void search() {
        if (!canSearch()) return;
        int from = start();
        int end = end();
        searched = mode;
        change = mode == RouteWindow.Mode.IMPROVE ? RouteSeams.Change.SHORTENED
                : end == lastRow() && hasPendingGoal() ? RouteSeams.Change.BEGUN : RouteSeams.Change.REPLACED;
        first = from;
        before = begins() ? 0 : end - from;
        written = end - from;
        seamsWere = seams();
        stage = SEARCH;
        recalculated = extendedLast = false;
        after = After.NONE;
        checkedFor = NONE;
        if (begins()) seam = NONE;
        groundAfter = new boolean[search.isClosing(end) ? 0 : Math.max(0, inputData.size() - end)];
        for (int i = 0; i < groundAfter.length; i++) groundAfter[i] = lands(end + 1 + i, game.stateAt(end + 1 + i));
        solverState.setRouteStartTick(from);
        solverState.setRouteEndTick(end);
        searchedFrom = from;
        if (mode == RouteWindow.Mode.IMPROVE && settings.routeButtons && search.pressesIn(from, end - 1)) search.improvePress(from, end - 1);
        else if (mode == RouteWindow.Mode.IMPROVE) search.shortenSpan(from, end - 1);
        else search.searchSpan(from, end - 1);
        if (!search.isRunning()) return;
        if (selection.getSelected().equals(markedWith)) selection.clear();
        markedWith = null;
    }

    private void written(int ticks) {
        int old = search.ask().old.size();
        if (change == RouteSeams.Change.REPLACED && seam != NONE && seam < seamsWere.size()) {
            int at = seamsWere.get(seam)[0];
            if (at > first && at < first + old) {
                seamGone = true;
                seam = 0;
                for (int[] s : seamsWere) if (s[0] <= first) seam++;
            }
        }
        selection.adjustForReplacedRows(first, written, ticks);
        written = ticks;
        solverState.setRouteSeams(RouteSeams.after(seamsWere, first, old, ticks, change));
    }

    private boolean grounded(int row) {
        TickState at = game.stateAt(row);
        return at != null && at.onGround;
    }

    private boolean lands(int row, TickState at) {
        return at != null && at.onGround && (row != lastRow() || holds(search.goal(row), at));
    }

    End searchEnd() {
        switch (search.phase()) {
            case FOUND:
                return End.FOUND;
            case FAILED:
                return failure();
            default:
                return search.wasEdited() ? End.EDITED : End.NONE;
        }
    }

    private End failure() {
        String failure = search.failure();
        if (search.refused()) return End.REFUSED;
        if (search.wasEdited()) return End.EDITED;
        if (failure.startsWith("Stopped")) return End.STOPPED;
        if (failure.contains("failed: ")) return End.BROKEN;
        return before > 0 && (improves() || search.ask().most < RouteAsk.MOST_TICKS) ? End.UNCHANGED : End.NO_ROUTE;
    }

    After afterEnd() {
        if (search.phase() != RouteSearchController.Phase.FOUND || begins() || groundAfter.length == 0) return After.NONE;
        if (checkedFor != search.written()) {
            checkedFor = search.written();
            checkedTo = 0;
            after = After.CHECKING;
        }
        int from = first + search.foundTicks() + 1;
        if (inputData.size() + 1 - from != groundAfter.length) return After.NONE;
        while (after == After.CHECKING) {
            TickState now = game.stateAt(from + checkedTo);
            if (now == null) break;
            if (lands(from + checkedTo, now) != groundAfter[checkedTo]) after = After.MISSED;
            else if (++checkedTo == groundAfter.length) after = After.SAME;
        }
        return after;
    }

    int missedRow() {
        return first + search.foundTicks() + 1 + checkedTo;
    }

    boolean landsTooEarly() {
        return !groundAfter[checkedTo];
    }
}
