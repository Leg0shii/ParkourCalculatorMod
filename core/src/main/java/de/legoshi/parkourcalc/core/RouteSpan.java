package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.fastsim.ExactLane;
import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.render.ConstraintShapes;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.ui.ConstraintKeyController;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputOverlay;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverTable;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Supplier;

final class RouteSpan implements RouteWindow.Host, AngleSolverTable.RouteMarks, InputOverlay.RouteSpanMenu,
        ConstraintKeyController.GoalRow {

    private static final int NONE = -1;
    private static final double NO_CLOCK = Double.NaN;
    private static final String NOTHING_TO_PRESS = " No button, lever or wooden trapdoor nearby can move anything.";

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController search;
    private final Settings settings;
    private final IntFunction<TickState> states;
    private final Supplier<String> markKey;
    private final Runnable changed;
    private final Runnable settingsChanged;
    private RouteWindow.Mode mode = RouteWindow.Mode.EXTEND;
    private RouteWindow.Mode searched = RouteWindow.Mode.EXTEND;
    private int searchedFrom = NONE;
    private boolean stoodOnGoal = true;
    private int before;
    private boolean[] groundAfter = new boolean[0];
    private Supplier<Set<Integer>> selection = Collections::emptySet;

    RouteSpan(InputData inputData, AngleSolverState solverState, RouteSearchController search, Settings settings,
              IntFunction<TickState> states, IntFunction<Float> pitches, Supplier<String> markKey, Runnable changed, Runnable settingsChanged) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.search = search;
        this.settings = settings;
        this.states = states;
        this.markKey = markKey;
        this.changed = changed;
        this.settingsChanged = settingsChanged;
        search.setPrefersCalmer(() -> settings.routeCalmer);
        search.setPressesButtons(() -> settings.routeButtons, pitches);
    }

    @Override
    public boolean shown() {
        return settings.viewRoute;
    }

    @Override
    public int rowCount() {
        return inputData.size();
    }

    @Override
    public boolean isRunning() {
        return search.isRunning();
    }

    @Override
    public RouteWindow.Mode mode() {
        return mode;
    }

    @Override
    public void setMode(RouteWindow.Mode mode) {
        if (search.isRunning() || mode == this.mode) return;
        keepStart();
        this.mode = mode;
        if (mode == RouteWindow.Mode.EXTEND || storedEnd() >= 0) return;
        solverState.setRouteStartTick(0);
        solverState.setRouteEndTick(inputData.size() - 1);
        changed.run();
    }

    @Override
    public int start() {
        keepStart();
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
        return isLanding(last) && new ConstraintGoal(goalConstraints(last)).hasPlace() && !standsOnGoal(last);
    }

    private boolean standsOnGoal(int row) {
        TickState at = states.apply(row);
        if (at != null) stoodOnGoal = at.onGround && holds(goalConstraints(row), at);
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
        chooseTicks();
        solverState.setRouteStartTick(row);
        if (storedEnd() < row) solverState.setRouteEndTick(Math.max(row, storedEnd() < 0 ? lastRow() : row));
        changed.run();
    }

    @Override
    public void setEnd(int row) {
        if (search.isRunning() || row < 0 || row >= inputData.size()) return;
        chooseTicks();
        solverState.setRouteEndTick(row);
        int start = solverState.getRouteStartTick();
        if (start < 0 || start > row) solverState.setRouteStartTick(start < 0 ? 0 : row);
        changed.run();
    }

    private void chooseTicks() {
        keepStart();
        if (mode == RouteWindow.Mode.EXTEND) mode = RouteWindow.Mode.IMPROVE;
    }

    @Override
    public int rowForMark(Set<Integer> selectedRows) {
        if (!shown() || search.isRunning()) return NONE;
        if (keepsSelection(selectedRows)) return NONE;
        if (mode != RouteWindow.Mode.EXTEND) return end();
        if (!hasPendingGoal() && !(isLanding(lastRow()) && startsRightBefore(lastRow()))) return nextGoal();
        search.endsAt(lastRow());
        return lastRow();
    }

    @Override
    public boolean marksBlocks() {
        return shown() && mode == RouteWindow.Mode.EXTEND;
    }

    private boolean keepsSelection(Set<Integer> selectedRows) {
        if (selectedRows.isEmpty()) return false;
        return mode != RouteWindow.Mode.EXTEND || selectedRows.size() > 1 || !selectedRows.contains(lastRow())
                || !isLanding(lastRow()) || goalConstraints(lastRow()).isEmpty();
    }

    void setSelection(Supplier<Set<Integer>> selection) {
        this.selection = selection;
    }

    boolean isGoal(int row) {
        return search.isEnd(row) || row == end();
    }

    private int nextGoal() {
        keepStart();
        int from = inputData.size() == 0 ? firstRow() : isLanding(lastRow()) ? lastRow() : search.addNextEnd();
        int end = search.addNextEnd();
        if (end < 0) return NONE;
        solverState.setRouteStartTick(from);
        solverState.setRouteEndTick(end);
        changed.run();
        return end;
    }

    private int firstRow() {
        inputData.addRowAt(0);
        return 0;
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
    public boolean hasGoal() {
        return !goalConstraints(goalRow()).isEmpty();
    }

    private int goalRow() {
        return automatic() && !hasPendingGoal() ? NONE : end();
    }

    @Override
    public String[] goalLines() {
        int row = goalRow();
        List<Constraint> goal = goalConstraints(row);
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

    private List<Constraint> goalConstraints(int row) {
        List<Constraint> own = new ArrayList<Constraint>();
        TickConstraints at = row < 0 || row >= inputData.size() ? null : solverState.tickConstraintsOrNull(row);
        if (at == null) return own;
        for (Constraint c : at.getConstraints()) {
            if (ConstraintGoal.counts(c)) own.add(c);
        }
        return own;
    }

    @Override
    public boolean calmer() {
        return settings.routeCalmer;
    }

    @Override
    public void setCalmer(boolean calmer) {
        if (settings.routeCalmer != calmer) {
            settings.routeCalmer = calmer;
            settingsChanged.run();
        }
        search.showPath(calmer ? 1 : 0);
    }

    @Override
    public boolean pressesButtons() {
        return settings.routeButtons;
    }

    @Override
    public void setPressesButtons(boolean presses) {
        if (settings.routeButtons == presses) return;
        settings.routeButtons = presses;
        settingsChanged.run();
    }

    private String refusal() {
        if (mode == RouteWindow.Mode.EXTEND) return hasPendingGoal() ? null : "Mark a goal first.";
        int ticks = end() - start();
        if (mode == RouteWindow.Mode.IMPROVE) {
            if (ticks < 2) return "Improve needs at least two ticks from Start to End.";
            return search.lacksFastWorld() ? "Improve does not work on this Minecraft version yet." : null;
        }
        if (new ConstraintGoal(goalConstraints(end())).hasPlace()) return null;
        if (ticks < 1) return "End has to be a tick after Start, or needs X or Z constraints.";
        TickState at = states.apply(end());
        return at != null && at.onGround ? null
                : "Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it.";
    }

    @Override
    public boolean canSearch() {
        return !search.isRunning() && refusal() == null;
    }

    @Override
    public void search() {
        if (!canSearch()) return;
        int from = start();
        int end = end();
        searched = mode;
        before = mode == RouteWindow.Mode.EXTEND ? 0 : end - from;
        groundAfter = new boolean[Math.max(0, inputData.size() - end)];
        for (int i = 0; i < groundAfter.length; i++) groundAfter[i] = grounded(end + 1 + i);
        solverState.setRouteStartTick(from);
        solverState.setRouteEndTick(end);
        searchedFrom = from;
        if (mode == RouteWindow.Mode.IMPROVE && settings.routeButtons && search.pressesIn(from, end - 1)) search.improvePress(from, end - 1);
        else if (mode == RouteWindow.Mode.IMPROVE) search.shortenSpan(from, end - 1);
        else search.searchSpan(from, end - 1);
    }

    private boolean grounded(int row) {
        TickState at = states.apply(row);
        return at != null && at.onGround;
    }

    @Override
    public void stop() {
        search.cancel();
    }

    @Override
    public RouteWindow.Panel panel() {
        switch (search.phase()) {
            case RUNNING:
                return running();
            case FOUND:
                return found();
            case FAILED:
                return failed();
            default:
                return ready();
        }
    }

    private RouteWindow.Panel ready() {
        String refusal = refusal();
        if (mode == RouteWindow.Mode.EXTEND) {
            if (refusal != null) return new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "No goal yet", NO_CLOCK).next(markHint("", "look at the goal block and press %s."));
            return new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "Ready", NO_CLOCK).text(way());
        }
        if (refusal != null) return new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "Not ready", NO_CLOCK).text(refusal);
        int ticks = end() - start();
        return new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "Ready", NO_CLOCK).text(mode == RouteWindow.Mode.IMPROVE
                ? String.format(Locale.ROOT, "%d ticks now. Route looks for fewer.", ticks)
                : ticks == 0 ? way() : String.format(Locale.ROOT, "Finds a new route for %s and ignores your rows.", these(ticks)));
    }

    private String way() {
        return String.format(Locale.ROOT, "Route goes %sfrom tick %d to the goal.",
                startsOnAGoal() ? "on " : "", start() + 1);
    }

    private boolean startsOnAGoal() {
        return !goalConstraints(start()).isEmpty();
    }

    private static String these(int ticks) {
        return ticks == 1 ? "this tick" : "these " + ticks + " ticks";
    }

    private String markHint(String lead, String text) {
        String key = markKey.get();
        Set<Integer> rows = selection.get();
        String deselect = !keepsSelection(rows) ? ""
                : rows.size() > 1 ? "deselect your ticks, then " : "deselect tick " + (rows.iterator().next() + 1) + ", then ";
        String hint = lead + deselect + String.format(Locale.ROOT, text, key == null || key.isEmpty() ? "the constraint key" : key);
        return Character.toUpperCase(hint.charAt(0)) + hint.substring(1);
    }

    private RouteWindow.Panel running() {
        int ticks = search.improvingTicks();
        double seconds = search.elapsedSeconds();
        if (search.calmingAfterStop()) {
            return new RouteWindow.Panel(RouteWindow.Tone.RUNNING, ticks > 0 ? count(ticks) + saved(ticks) : "Stopping", seconds)
                    .text("Smooths the turns. Press Stop again to end now.");
        }
        if (ticks <= 0) {
            return new RouteWindow.Panel(RouteWindow.Tone.RUNNING, "Searching", seconds).text(before == 0 ? way()
                    : searched == RouteWindow.Mode.IMPROVE ? String.format(Locale.ROOT, "Your %s stay until a shorter route is found.", count(before))
                    : "Your rows stay until a route is found.");
        }
        return new RouteWindow.Panel(RouteWindow.Tone.RUNNING, count(ticks) + " so far" + saved(ticks), seconds)
                .row("Turns", turns(search.insertedAt(), ticks))
                .row("Last gain", String.format(Locale.ROOT, "%.1f s ago", search.secondsSinceGain()))
                .text("Stop keeps this route.");
    }

    private void length(RouteWindow.Panel panel, int ticks) {
        if (search.turnedBefore() > 0) return;
        String text = ExactLane.WORDS ? lengthWords(search.exactVerdict(), search.shortestPossible(ticks), search.checksLength(), ticks) : null;
        if (text != null) panel.row("Length", text);
    }

    static String lengthWords(ExactVerdict verdict, boolean settled, boolean asking, int ticks) {
        if (settled) return "Shortest possible";
        if (verdict == null || verdict.state == ExactVerdict.State.NOT_COVERED || verdict.overtaken(ticks)) return null;
        if (verdict.refused <= 0) return null;
        return String.format(Locale.ROOT, "At least %s%s", count(verdict.atLeast()), asking ? ", still checking" : "");
    }

    private RouteWindow.Panel found() {
        int ticks = search.foundTicks();
        int from = search.insertedAt();
        boolean extended = searched == RouteWindow.Mode.EXTEND;
        String header = before == 0 ? "Route found · " + count(ticks) : count(ticks) + (ticks == before ? " · same length" : saved(ticks));
        RouteWindow.Panel panel = new RouteWindow.Panel(RouteWindow.Tone.OK, header, search.elapsedSeconds());
        if (before == 0) panel.row("Ticks", String.format(Locale.ROOT, "%d to %d", from + 1, from + ticks));
        length(panel, ticks);
        panel.row("Turns", turns(from, ticks));
        if (search.turnedBefore() > 0) panel.row("Before", count(search.turnedBefore()) + " turn differently");
        if (search.pressedAt() >= 0) panel.row("Button", clicks(search.pressedTicks()));
        if (settings.routeCalmer && search.pressedAt() < 0 && search.pathChoice() == null && !search.lookingForCalmer()) panel.row("Path", "No calmer one found");
        if (extended) {
            return mode == RouteWindow.Mode.EXTEND ? panel.next(markHint("Next: ", "look at a block and press %s.")) : panel;
        }
        String missed = missedLanding(from + ticks + 1);
        if (missed != null) panel.warn("After End", missed);
        else if (search.ticksBack() > 0) {
            panel.row("After End", String.format(Locale.ROOT, "%s turn differently, then your rows run as before", count(search.ticksBack())));
        }
        return panel;
    }

    private String missedLanding(int after) {
        if (before == 0 || inputData.size() + 1 - after != groundAfter.length) return null;
        for (int i = 0; i < groundAfter.length; i++) {
            TickState now = states.apply(after + i);
            if (now == null) return null;
            if (now.onGround != groundAfter[i]) {
                return String.format(Locale.ROOT, groundAfter[i] ? "Tick %d misses its landing now" : "Tick %d lands too early now", after + i + 1);
            }
        }
        return null;
    }

    static String clicks(int[] ticks) {
        StringBuilder out = new StringBuilder(ticks.length == 1 ? "Click at tick " : "Clicks at ");
        for (int i = 0; i < ticks.length; i++) {
            out.append(i == 0 ? "" : i == ticks.length - 1 ? " and " : ", ").append(ticks[i] + 1);
        }
        return out.toString();
    }

    private RouteWindow.Panel failed() {
        String failure = search.failure();
        double seconds = search.elapsedSeconds();
        if (search.refused()) return new RouteWindow.Panel(RouteWindow.Tone.WARNING, "Can't search these ticks", NO_CLOCK).text(sentence(failure));
        if (failure.startsWith("Stopped")) {
            int why = failure.indexOf(": ");
            return new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "Stopped", seconds)
                    .text(why < 0 ? "No route yet. Your rows are unchanged."
                            : sentence(Character.toUpperCase(failure.charAt(why + 2)) + failure.substring(why + 3)));
        }
        if (failure.contains("failed: ")) return new RouteWindow.Panel(RouteWindow.Tone.FAILED, "Route search failed", seconds).text(failure);
        if (before > 0 && (searched == RouteWindow.Mode.IMPROVE || search.keepsOldRows())) {
            RouteWindow.Panel panel = new RouteWindow.Panel(RouteWindow.Tone.PLAIN, "Nothing shorter found", seconds)
                    .text(String.format(Locale.ROOT, "Your %s %s unchanged.", count(before), before == 1 ? "is" : "are"));
            length(panel, before);
            return panel;
        }
        return new RouteWindow.Panel(RouteWindow.Tone.FAILED, "No route found", seconds).text(search.startsInAir()
                ? String.format(Locale.ROOT, "The search starts in the air at tick %d. Check the row before it.", search.startTick())
                : String.format(Locale.ROOT, "Nothing lands on the goal from tick %d. Try another block, or Recalculate from an earlier tick.", search.startTick())
                + (search.nothingToPress() ? NOTHING_TO_PRESS : ""));
    }

    private static String sentence(String text) {
        return text.endsWith(".") ? text : text + ".";
    }

    private static String count(int ticks) {
        return ticks == 1 ? "1 tick" : ticks + " ticks";
    }

    private String saved(int ticks) {
        return before <= ticks ? "" : String.format(Locale.ROOT, " · %d fewer", before - ticks);
    }

    private String turns(int from, int ticks) {
        double all = 0.0;
        double largest = 0.0;
        for (int i = Math.max(0, from); i < from + ticks; i++) {
            TickState a = states.apply(i);
            TickState b = states.apply(i + 1);
            if (a == null || b == null) return "-";
            double turn = Math.abs(Math.IEEEremainder(b.yaw - a.yaw, 360.0));
            all += turn;
            largest = Math.max(largest, turn);
        }
        return String.format(Locale.ROOT, "%.0f° in all, largest %.0f°", all, largest);
    }
}
