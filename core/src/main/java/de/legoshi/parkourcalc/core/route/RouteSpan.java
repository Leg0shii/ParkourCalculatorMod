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
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class RouteSpan implements AngleSolverTable.RouteMarks, InputOverlay.RouteSpanMenu,
        ConstraintKeyController.GoalRow {

    enum End { NONE, REFUSED, STOPPED, EDITED, BROKEN, UNCHANGED, NO_ROUTE, FOUND }

    public enum Run { SEARCH, IMPROVE, SMOOTH }

    enum After { NONE, CHECKING, SAME, MISSED }

    static final int SEARCH = 0;
    static final int SHORTEN = 1;
    static final int SMOOTH = 2;
    static final String SEARCHING = "Route is still searching";
    private static final String SEAM_SLOT = "seam";
    private static final String IN_AIR = "Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it";
    private static final String GOAL_HINT = "Goal";
    private static final String NO_GOAL_HINT = "Not set";
    private static final int LEAST_BUDGET_MS = 1000;
    private static final int NONE = -1;
    private static final int NEVER = -2;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController search;
    private final Settings settings;
    private final SelectionManager selection;
    private final RouteGame game;
    private Run run = Run.SEARCH;
    private boolean range;
    private boolean arrived;
    private boolean undone;
    private boolean loaded;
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
    private int startBeforeKept = NEVER;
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
        search.setBudget(() -> settings.routeBudgetMs);
        search.setOnWritten(this::written);
    }

    @Override
    public boolean shown() {
        return settings.viewRoute;
    }

    public boolean isMarked() {
        follow();
        return range && !arrived && start() >= 0 && end() > start();
    }

    public int rowCount() {
        return inputData.size();
    }

    @Override
    public boolean isRunning() {
        return search.isRunning();
    }

    public boolean isRange() {
        follow();
        return range;
    }

    public String endHint() {
        follow();
        if (search.isRunning()) return begins() && search.foundTicks() == 0 ? GOAL_HINT : null;
        if (range && !keepsGoal) return null;
        return hasPendingGoal() ? GOAL_HINT : NO_GOAL_HINT;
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
        return !range && !search.isRunning();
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
            keepsGoal = true;
            solverState.setRouteEndTick(lastRow());
            startBeforeKept = before == row ? NEVER : before;
        }
        solverState.setRouteStartTick(row);
        if (storedEnd() < row) solverState.setRouteEndTick(Math.max(row, storedEnd() < 0 ? lastRow() : row));
        game.changed();
    }

    private boolean opensGoal() {
        return (!range || keepsGoal && storedEnd() == lastRow()) && hasPendingGoal();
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
    }

    private void leaveExtend() {
        range = true;
        arrived = undone = keepsGoal = loaded = false;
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
        if (start && (!range || keepsGoal) && isLanding(lastRow()) && !search.goal(lastRow()).isEmpty()) game.simulateTo(RouteGame.ALL_ROWS);
        if (start) setStart(row);
        else setEnd(row);
        markedWith = new HashSet<Integer>(selection.getSelected());
        String text = keepsGoal ? String.format(Locale.ROOT, "Route · T%d to the goal", start() + 1)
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
        String at = "";
        if (!seams.isEmpty()) {
            int to = Math.max(0, Math.min(wanted, seams.size() - 1));
            spanOver(seams, to);
            at = String.format(Locale.ROOT, " · seam %d of %d%s", to + 1, seams.size(),
                    wanted < to ? " · no earlier one" : wanted > to ? " · no later one" : "");
        }
        game.say(SEAM_SLOT, "Route · " + ticks() + at, HudMessages.COLOR_DEFAULT);
        return true;
    }

    private boolean hasRoute() {
        return storedEnd() - solverState.getRouteStartTick() > 1 && solverState.getRouteStartTick() >= 0 && !hasPendingGoal();
    }

    private void spanOver(List<int[]> seams, int index) {
        seam = index;
        seamGone = false;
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
        undone = arrived;
        if (keepsGoal && solverState.getRouteStartTick() == startBeforeKept) backToExtend();
    }

    private void backToExtend() {
        range = arrived = undone = keepsGoal = loaded = false;
    }

    public void onTasReplaced() {
        onUndo();
        backToExtend();
        loaded = true;
        markedWith = null;
        searchedFrom = NONE;
    }

    @Override
    public int rowForMark(Set<Integer> selectedRows, boolean plain) {
        if (!shown() || search.isRunning() || blocksMark(selectedRows)) return NONE;
        game.simulateTo(RouteGame.ALL_ROWS);
        follow();
        if (plain && extendsNext()) backToExtend();
        if (range) return end();
        search.forgetResult();
        if (!hasPendingGoal() && !(isLanding(lastRow()) && startsRightBefore(lastRow()))) return nextGoal();
        search.endsAt(lastRow());
        return lastRow();
    }

    private boolean extendsNext() {
        return range && !keepsGoal;
    }

    @Override
    public boolean marksBlocks(boolean plain) {
        follow();
        return shown() && (!range || plain && extendsNext());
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
                : !range ? "Route goal · next" : "Route goal · " + ticks(), HudMessages.COLOR_DEFAULT);
    }

    @Override
    public void nothingToMark() {
        if (shown()) game.say(null, "Route · no block in sight", HudMessageStyle.COLOR_WARN);
    }

    private boolean blocksMark(Set<Integer> selectedRows) {
        if (selectedRows.isEmpty()) return false;
        return range || selectedRows.size() > 1 || !selectedRows.contains(lastRow())
                || !isLanding(lastRow()) || search.goal(lastRow()).isEmpty();
    }

    public boolean isGoal(int row) {
        return search.isEnd(row) || row == end();
    }

    public boolean isOpenGoal(int row) {
        return search.isEnd(row) && row == lastRow() && hasPendingGoal();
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
        if (searchedFrom == NONE && !search.isRunning()) {
            boolean goalGone = keepsGoal && !opensGoal();
            if (goalGone || undone && hasPendingGoal()) backToExtend();
            if (loaded && game.stateAt(lastRow()) != null) showsLastRange();
        }
        if (searchedFrom == NONE) return;
        RouteSearchController.Phase now = search.phase();
        if (now == RouteSearchController.Phase.RUNNING || now == RouteSearchController.Phase.FOUND) solverState.setRouteStartTick(searchedFrom);
        stage = Math.max(stage, reached());
        if (search.isRunning()) return;
        searchedFrom = NONE;
        if (search.foundTicks() == 0 || search.wasEdited() || !begins()) return;
        range = arrived = true;
        keepsGoal = undone = false;
        solverState.setRouteEndTick(first + search.foundTicks());
    }

    private void showsLastRange() {
        loaded = false;
        int start = solverState.getRouteStartTick();
        if (range || start < 0 || storedEnd() <= start || hasPendingGoal()) return;
        range = arrived = true;
    }

    private int reached() {
        if (run == Run.SMOOTH) return SMOOTH;
        boolean remembered = search.isRemembered() && !search.isRunning();
        if (search.foundTicks() == 0) return improves() ? SHORTEN : SEARCH;
        boolean smooths = !improves() || search.isHurried();
        return smooths && (search.isSearched() || remembered) && search.shown().clicks.length == 0 ? SMOOTH : SHORTEN;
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
        return run == Run.IMPROVE;
    }

    boolean smooths() {
        return run == Run.SMOOTH;
    }

    public Run running() {
        return run;
    }

    public Run primary() {
        return range && refusal(Run.IMPROVE) == null ? Run.IMPROVE : Run.SEARCH;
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

    public int budgetMs() {
        return settings.routeBudgetMs;
    }

    public void setBudgetMs(int ms) {
        int kept = Math.max(LEAST_BUDGET_MS, ms);
        if (search.isRunning() || settings.routeBudgetMs == kept) return;
        settings.routeBudgetMs = kept;
        game.settingsChanged();
    }

    String refusal(Run wanted) {
        follow();
        if (!range) return wanted == Run.SEARCH && hasPendingGoal() ? null : "Mark a goal first";
        int ticks = end() - start();
        boolean marked = new ConstraintGoal(search.goal(end())).hasPlace();
        TickState at = game.stateAt(end());
        if (wanted != Run.SEARCH) {
            if (ticks < 2) return "Start and End have to be at least two ticks apart";
            if (at == null) return null;
            if (marked && !(at.onGround && holds(search.goal(end()), at))) return "Your rows do not reach the goal at End. Search can find a way there";
            return marked || at.onGround ? null : IN_AIR;
        }
        if (marked) return null;
        if (ticks < 1) return "End has to be a tick after Start, or needs X or Z constraints";
        return at != null && at.onGround ? null : IN_AIR;
    }

    public boolean can(Run wanted) {
        return !search.isRunning() && refusal(wanted) == null;
    }

    void begin(Run wanted) {
        if (!can(wanted)) return;
        int from = start();
        int end = end();
        run = wanted;
        change = wanted != Run.SEARCH ? RouteSeams.Change.SHORTENED
                : end == lastRow() && hasPendingGoal() ? RouteSeams.Change.BEGUN : RouteSeams.Change.REPLACED;
        first = from;
        before = begins() ? 0 : end - from;
        written = end - from;
        seamsWere = seams();
        stage = SEARCH;
        after = After.NONE;
        checkedFor = NONE;
        if (begins()) seam = NONE;
        groundAfter = new boolean[search.isClosing(end) ? 0 : Math.max(0, inputData.size() - end)];
        for (int i = 0; i < groundAfter.length; i++) groundAfter[i] = lands(end + 1 + i, game.stateAt(end + 1 + i));
        solverState.setRouteStartTick(from);
        solverState.setRouteEndTick(end);
        searchedFrom = from;
        if (wanted == Run.SMOOTH) search.smoothSpan(from, end - 1);
        else if (wanted == Run.IMPROVE && settings.routeButtons && search.pressesIn(from, end - 1)) search.improvePress(from, end - 1);
        else if (wanted == Run.IMPROVE) search.shortenSpan(from, end - 1);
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
        return before > 0 && (run != Run.SEARCH || search.ask().most < RouteAsk.MOST_TICKS) ? End.UNCHANGED : End.NO_ROUTE;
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
