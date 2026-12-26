package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteSpan.After;
import de.legoshi.parkourcalc.core.route.RouteSpan.End;
import de.legoshi.parkourcalc.core.route.RouteSpan.Run;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.ui.HudMessages;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Panel;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Tone;
import de.legoshi.parkourcalc.core.ui.anglesolver.RunLook;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class RoutePanel {

    private static final String[] STAGES = {"Search", "Improve", "Smooth"};
    private static final int MOST_CLICKS = 3;
    private static final String NOTHING_TO_PRESS = "No button, lever or wooden trapdoor nearby can move anything.";
    private static final int LONG_TICKS = 150;

    private final RouteSpan span;
    private final RouteSearchController search;
    private final RouteGame game;
    private String turns;
    private List<Integer> turnsOf;
    private String turnsBefore;

    RoutePanel(RouteSpan span, RouteSearchController search, RouteGame game) {
        this.span = span;
        this.search = search;
        this.game = game;
    }

    void begins(Run run) {
        turnsOf = null;
        turnsBefore = run == Run.SMOOTH ? turns(span.start(), span.end() - span.start()) : null;
    }

    public Panel now() {
        if (search.isStopping()) return stopping();
        if (search.isRunning()) return running(span.stage());
        span.follow();
        switch (span.searchEnd()) {
            case FOUND:
                return found();
            case REFUSED:
                return sentence(new Panel(Tone.WARNING, "Can't " + verb(span.running()) + " these ticks"), search.failure());
            case NONE:
                return ready();
            default:
                return search.phase() == RouteSearchController.Phase.FAILED ? failed(span.searchEnd()) : ready();
        }
    }

    private static String verb(Run run) {
        return run.name().toLowerCase(Locale.ROOT);
    }

    Panel ready() {
        Run run = span.primary();
        String refusal = span.refusal(run);
        if (!span.isRange()) {
            if (refusal != null) return new Panel(Tone.PLAIN, "No goal yet").text("Route needs a goal block.");
            return new Panel(Tone.PLAIN, "Ready").text(way());
        }
        if (refusal != null) return sentence(new Panel(Tone.PLAIN, "Not ready"), refusal);
        int ticks = span.end() - span.start();
        Panel panel = new Panel(Tone.PLAIN, "Ready");
        if (run == Run.IMPROVE) panel.text(count(ticks) + " now.");
        else if (ticks <= 1) panel.text(way());
        else panel.text(String.format(Locale.ROOT, "Finds a new route for these %d ticks and ignores your rows.", ticks));
        return ticks <= LONG_TICKS ? panel : panel.warn(null, String.format(Locale.ROOT, "Route rarely finds anything %sabove %d ticks.", run == Run.IMPROVE ? "shorter " : "", LONG_TICKS));
    }

    private String way() {
        return String.format(Locale.ROOT, "Route goes %sfrom tick %d to the goal.",
                !search.goal(span.start()).isEmpty() ? "on " : "", span.start() + 1);
    }

    Panel running(int stage) {
        Panel panel = running(RunLook.running(STAGES[stage]), stage);
        int ticks = search.foundTicks();
        if (ticks == 0 && !span.smooths()) {
            panel.muted("Found", stage == RouteSpan.SEARCH ? "Nothing yet" : "Nothing shorter yet");
            return stage == RouteSpan.SEARCH ? closest(panel) : panel;
        }
        int size = ticks == 0 ? span.before() : ticks;
        panel.row("Found", count(size) + fewer(size)).row("Turns", turns());
        if (ticks == 0) return panel;
        return panel.row("Last gain", ago(stage == RouteSpan.SMOOTH ? search.secondsSinceTaken() : search.secondsSinceGain()));
    }

    private static String ago(double seconds) {
        return (int) seconds + "s ago";
    }

    private Panel closest(Panel panel) {
        if (search.sight() != null && search.sight().reached > 0) panel.row("Reached", blocks(search.sight().reached));
        if (Double.isNaN(search.closest())) return panel;
        return panel.row("Closest", far() + " from the goal").row("Last gain", ago(search.secondsSinceGain()));
    }

    private String far() {
        return String.format(Locale.ROOT, search.closest() < 0.1 ? "%.2fb" : "%.1fb", search.closest());
    }

    private Panel stopping() {
        Panel panel = running("Stopping", span.stage());
        int ticks = search.foundTicks();
        return ticks == 0 ? panel : panel.row("Found", count(ticks) + fewer(ticks)).row("Turns", turns());
    }

    private Panel running(String name, int stage) {
        double now = search.elapsedSeconds();
        double limit = search.limitSeconds();
        double[] from = {0.0, or(search.firstSeconds(), 0.0), or(search.searchedSeconds(), now)};
        StringBuilder stages = new StringBuilder();
        int first = span.smooths() ? RouteSpan.SMOOTH : span.improves() ? RouteSpan.SHORTEN : RouteSpan.SEARCH;
        from[first] = 0.0;
        for (int i = first; i <= stage; i++) {
            if (i > first) stages.append('\n');
            stages.append(i - first + 1).append(". ").append(STAGES[i]).append("  ")
                    .append(i < stage ? RunLook.seconds(from[i + 1] - from[i]) : RunLook.clock(now - from[i], limit - from[i]));
        }
        double room = limit - from[stage];
        float share = room <= 0.0 ? 0f : (float) ((now - from[stage]) / room);
        return Panel.running(name, share, RunLook.clock(now, limit), stages.toString());
    }

    private static double or(double value, double other) {
        return Double.isNaN(value) ? other : value;
    }

    private Panel runtime(Panel panel) {
        return panel.row("Runtime", ConstraintText.duration((long) (search.elapsedSeconds() * 1.0e9)));
    }

    private Panel found() {
        int ticks = search.foundTicks();
        int from = span.startedFrom();
        After after = span.afterEnd();
        Tone tone = after == After.MISSED ? Tone.WARNING : after == After.CHECKING ? Tone.PLAIN : Tone.OK;
        Panel panel = new Panel(tone, foundHeader(ticks)).row("Turns", turns());
        if (turnsBefore != null) panel.row("Before", turnsBefore);
        if (search.shown().lead > 0) panel.row("Start", String.format(Locale.ROOT, "%s before it %s", count(search.shown().lead), search.shown().lead == 1 ? "differs" : "differ"));
        if (search.shown().clicks.length > 0) panel.row("Clicks", clicks(from, search.shown().clicks));
        if (search.failure() != null) panel.warn("Search", reason(search.failure()));
        boolean smooths = !span.improves() || search.isHurried();
        if (search.wasStopped() && smooths && search.shown().clicks.length == 0) panel.warn("Smoothing", "Stopped");
        else if (search.rough() && smooths) panel.warn("Smoothing", "No calmer turns, as searched");
        if (after == After.CHECKING) panel.muted("After End", "Checking");
        if (after == After.MISSED) panel.warn("After End", "Tick " + (span.missedRow() + 1) + missed());
        if (after == After.SAME) {
            int back = search.shown().back;
            panel.row("After End", back == 0 ? "Runs as before" : count(back) + (back == 1 ? " differs" : " differ") + ", then the same");
        }
        return runtime(panel);
    }

    private String foundHeader(int ticks) {
        if (span.smooths()) return "Smoothed · " + count(ticks);
        if (span.before() == 0 || ticks > span.before()) return "Route found · " + count(ticks);
        return count(ticks) + (ticks == span.before() ? " · same length" : fewer(ticks));
    }

    private String missed() {
        return span.landsTooEarly() ? " lands too early" : " misses its landing";
    }

    private static String clicks(int from, int[] ticks) {
        if (ticks.length > MOST_CLICKS) return String.format(Locale.ROOT, "%d clicks, first at tick %d", ticks.length, from + ticks[0] + 1);
        StringBuilder out = new StringBuilder(ticks.length == 1 ? "At tick " : "At ticks ");
        for (int i = 0; i < ticks.length; i++) {
            out.append(i == 0 ? "" : i == ticks.length - 1 ? " and " : ", ").append(from + ticks[i] + 1);
        }
        return out.toString();
    }

    private Panel failed(End end) {
        String failure = search.failure();
        if (end == End.EDITED) return runtime(new Panel(Tone.PLAIN, "Stopped").text("The TAS changed."));
        if (end == End.STOPPED) {
            Panel panel = new Panel(Tone.PLAIN, "Stopped");
            return runtime(span.running() != Run.SEARCH ? panel.text(unchanged()) : closest(panel.text("No route yet. Your rows are unchanged.")));
        }
        if (end == End.BROKEN) {
            return runtime(new Panel(Tone.FAILED, "Route search failed").text(reason(failure)));
        }
        if (end == End.UNCHANGED && span.smooths()) return runtime(new Panel(Tone.PLAIN, "Nothing smoother found").text(unchanged()));
        if (end == End.UNCHANGED) {
            return runtime(new Panel(Tone.PLAIN, "Nothing shorter found").text(search.missed() == 0 ? unchanged() : String.format(Locale.ROOT,
                    "%s There is a way in %s, but your rows after End miss their landing then.", unchanged(), count(search.missed()))));
        }
        int tick = search.ask().first + 1;
        Panel panel = new Panel(Tone.FAILED, "No route found");
        if (search.ask().startsInAir) panel.text("The search starts in the air at tick " + tick + ". Check the row before it.");
        else if (search.nothingToPress()) panel.text(NOTHING_TO_PRESS);
        return runtime(closest(panel));
    }

    private static String reason(String failure) {
        return failure.substring(failure.indexOf("failed: ") + "failed: ".length());
    }

    private String unchanged() {
        return String.format(Locale.ROOT, "Your %s %s unchanged.", count(span.before()), span.before() == 1 ? "is" : "are");
    }

    private static Panel sentence(Panel panel, String text) {
        return panel.text(text.endsWith(".") ? text : text + ".");
    }

    static String count(int ticks) {
        return ticks == 1 ? "1 tick" : ticks + " ticks";
    }

    private String fewer(int ticks) {
        return span.before() <= ticks ? "" : String.format(Locale.ROOT, " · %d fewer", span.before() - ticks);
    }

    private String turns() {
        int from = span.startedFrom();
        int ticks = search.foundTicks() == 0 ? span.before() : search.foundTicks();
        List<Integer> of = Arrays.asList(search.written(), from, ticks);
        if (of.equals(turnsOf)) return turns;
        String now = turns(from, ticks);
        if (now == null) return "-";
        turnsOf = of;
        turns = now;
        return turns;
    }

    private String turns(int from, int ticks) {
        double all = 0.0;
        double largest = 0.0;
        for (int i = Math.max(0, from); i < from + ticks; i++) {
            TickState a = game.stateAt(i);
            TickState b = game.stateAt(i + 1);
            if (a == null || b == null) return null;
            double turn = Math.abs(Math.IEEEremainder(b.yaw - a.yaw, 360.0));
            all += turn;
            largest = Math.max(largest, turn);
        }
        return String.format(Locale.ROOT, "%.0f° in all, largest %.0f°", all, largest);
    }

    String whyNot(Run run) {
        String refusal = span.refusal(run);
        if (refusal == null) return null;
        return span.isRange() ? cant(run, refusal) : "Route · no goal yet";
    }

    static String cant(Run run, String reason) {
        int first = reason.indexOf(". ");
        String why = first < 0 ? reason : reason.substring(0, first);
        boolean name = why.startsWith("End ") || why.startsWith("Start ");
        return "Can't " + verb(run) + ": " + (name ? why : Character.toLowerCase(why.charAt(0)) + why.substring(1));
    }

    void sayResult(End end) {
        switch (end) {
            case FOUND:
                sayFound();
                return;
            case REFUSED:
                say(cant(span.running(), search.failure()), HudMessageStyle.COLOR_WARN);
                return;
            case STOPPED:
                say("Route stopped · your rows are unchanged", HudMessageStyle.COLOR_WARN);
                return;
            case UNCHANGED:
                say(span.smooths() ? "Route · nothing smoother found" : "Route · nothing shorter found", HudMessages.COLOR_DEFAULT);
                return;
            case NO_ROUTE:
                say("No route found from T" + (search.ask().first + 1), HudMessageStyle.COLOR_DANGER);
                return;
            case BROKEN:
                say("Route search failed", HudMessageStyle.COLOR_DANGER);
                return;
            default:
                say("Route stopped · the TAS changed", HudMessageStyle.COLOR_WARN);
        }
    }

    String foundMessage() {
        int ticks = search.foundTicks();
        int from = span.startedFrom();
        if (span.smooths()) return "Route smoothed · " + count(ticks);
        String text = "Route " + (ticks < span.before() ? "shortened" : "found") + " · " + count(ticks);
        if (span.before() == 0 || ticks > span.before()) return text + String.format(Locale.ROOT, " · T%d-T%d", from + 1, from + ticks + 1);
        return text + (ticks == span.before() ? " · same length" : fewer(ticks));
    }

    private void sayFound() {
        boolean missed = span.afterEnd() == After.MISSED;
        say(foundMessage() + (missed ? " · T" + (span.missedRow() + 1) + missed() : ""), missed ? HudMessageStyle.COLOR_WARN : HudMessageStyle.COLOR_OK);
    }

    void say(String text, int color) {
        game.say(null, text, color);
    }

    String status(int stage) {
        if (search.isStopping()) return "Stopping route";
        int seconds = (int) search.elapsedSeconds();
        if (stage == RouteSpan.SEARCH) return searching(search.sight(), seconds);
        int ticks = search.foundTicks() > 0 ? search.foundTicks() : span.before();
        return String.format(Locale.ROOT, "%s route %ds · %s%s", stage == RouteSpan.SHORTEN ? "Improving" : "Smoothing", seconds, count(ticks), fewer(ticks));
    }

    private String searching(RouteSight sight, int seconds) {
        if (sight == null) return "Searching route " + seconds + "s";
        if (sight.stage == RouteSight.Stage.JUMPS) return "Trying jumps " + seconds + "s" + near();
        if (sight.stage == RouteSight.Stage.BUTTONS) return "Pressing a button " + seconds + "s" + near();
        return "Searching blocks " + seconds + "s · " + blocks(sight.reached) + " reached" + (sight.stuck == null ? "" : " · a jump keeps failing");
    }

    private String near() {
        return Double.isNaN(search.closest()) ? "" : " · closest " + far();
    }

    private static String blocks(int count) {
        return count == 1 ? "1 block" : count + " blocks";
    }
}
