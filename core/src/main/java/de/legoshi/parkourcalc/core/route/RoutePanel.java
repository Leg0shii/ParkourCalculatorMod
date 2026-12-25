package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteSpan.After;
import de.legoshi.parkourcalc.core.route.RouteSpan.End;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.ui.HudMessages;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Mode;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Panel;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Step;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Tone;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.Locale;

public final class RoutePanel {

    private static final double NO_CLOCK = Double.NaN;
    private static final int MOST_CLICKS = 3;
    private static final String NOTHING_TO_PRESS = " No button, lever or wooden trapdoor nearby can move anything.";
    private static final String CANT = "Can't search: ";

    private final RouteSpan span;
    private final RouteSearchController search;
    private final RouteGame game;
    private String turns;
    private int turnsOf = -1;

    RoutePanel(RouteSpan span, RouteSearchController search, RouteGame game) {
        this.span = span;
        this.search = search;
        this.game = game;
    }

    public Panel now() {
        if (search.isStopping()) return stopping();
        if (search.isRunning()) return running(span.stage());
        span.follow();
        switch (span.searchEnd()) {
            case FOUND:
                return found();
            case REFUSED:
                return sentence(new Panel(Tone.WARNING, "Can't search these ticks", NO_CLOCK), search.failure());
            case NONE:
                return ready();
            default:
                return search.phase() == RouteSearchController.Phase.FAILED ? failed(span.searchEnd()) : ready();
        }
    }

    Panel ready() {
        String refusal = span.refusal();
        if (span.mode() == Mode.EXTEND) {
            if (refusal != null) return new Panel(Tone.PLAIN, "No goal yet", NO_CLOCK).text("Route needs a goal block.");
            return new Panel(Tone.PLAIN, "Ready", NO_CLOCK).text(way());
        }
        if (refusal != null) return sentence(new Panel(Tone.PLAIN, "Not ready", NO_CLOCK), refusal);
        int ticks = span.end() - span.start();
        return new Panel(Tone.PLAIN, "Ready", NO_CLOCK)
                .text(span.mode() == Mode.IMPROVE ? count(ticks) + " now. Route looks for fewer." : ticks == 0 ? way()
                        : String.format(Locale.ROOT, "Finds a new route for %s and ignores your rows.", ticks == 1 ? "this tick" : "these " + ticks + " ticks"));
    }

    private String way() {
        return String.format(Locale.ROOT, "Route goes %sfrom tick %d to the goal.",
                !search.goal(span.start()).isEmpty() ? "on " : "", span.start() + 1);
    }

    Panel running(int stage) {
        int ticks = search.foundTicks();
        double seconds = search.elapsedSeconds();
        if (stage == RouteSpan.SEARCH || ticks == 0) {
            String header = stage == RouteSpan.SEARCH ? "Searching" : count(span.before()) + " now";
            return new Panel(Tone.RUNNING, header, seconds).steps(looks(stage, Step.RUNS))
                    .row("Limit", seconds(RouteJob.mostNanos(search.ask())) + " s");
        }
        Panel panel = new Panel(Tone.RUNNING, count(ticks) + (stage == RouteSpan.SMOOTH ? "" : " so far") + fewer(ticks), seconds)
                .steps(looks(stage, Step.RUNS)).row("Turns", turns());
        if (stage == RouteSpan.SMOOTH) {
            double over = search.searchedSeconds() + RouteJob.mostCalmNanos(search.ask(), ticks) / 1.0e9;
            panel.row("Limit", Double.isNaN(over) ? "-" : (int) Math.ceil(over) + " s");
        } else {
            panel.row("Last gain", (int) search.secondsSinceGain() + " s ago");
        }
        return panel;
    }

    private static int seconds(long nanos) {
        return (int) Math.ceil(nanos / 1.0e9);
    }

    private Panel stopping() {
        int ticks = search.foundTicks();
        Panel panel = new Panel(Tone.RUNNING, ticks == 0 ? "Stopping" : "Stopping · " + count(ticks), search.elapsedSeconds())
                .steps(looks(span.stage(), Step.RUNS));
        return ticks == 0 ? panel : panel.row("Turns", turns());
    }

    private static Step[] looks(int stage, Step last) {
        Step[] all = new Step[RouteSpan.SMOOTH + 1];
        for (int i = 0; i < all.length; i++) all[i] = i < stage ? Step.OVER : i == stage ? last : Step.NOT_RUN;
        return all;
    }

    private Panel found() {
        int ticks = search.foundTicks();
        int from = span.startedFrom();
        After after = span.afterEnd();
        Tone tone = after == After.MISSED ? Tone.WARNING : after == After.CHECKING ? Tone.PLAIN : Tone.OK;
        Panel panel = new Panel(tone, foundHeader(ticks), search.elapsedSeconds()).steps(looks(span.stage(), Step.OVER)).row("Turns", turns());
        if (span.extended()) panel.row("Ticks", String.format(Locale.ROOT, "%d to %d", from + 1, from + ticks + 1));
        if (search.shown().lead > 0) panel.row("Before", count(search.shown().lead) + (search.shown().lead == 1 ? " differs" : " differ"));
        if (search.shown().clicks.length > 0) panel.row("Clicks", clicks(from, search.shown().clicks));
        if (search.rough()) panel.warn("Smoothing", "No calmer turns, as searched");
        if (after == After.CHECKING) return panel.muted("After End", "Checking");
        if (after == After.MISSED) return panel.warn("After End", "Tick " + (span.missedRow() + 1) + missed());
        if (after == After.SAME) {
            int back = search.shown().back;
            panel.row("After End", back == 0 ? "Runs as before" : count(back) + (back == 1 ? " differs" : " differ") + ", then the same");
        }
        return panel;
    }

    private String foundHeader(int ticks) {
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
        double seconds = search.elapsedSeconds();
        if (end == End.STOPPED || end == End.EDITED) {
            Panel panel = new Panel(Tone.PLAIN, "Stopped", seconds);
            if (span.improves()) panel.steps(looks(RouteSpan.SHORTEN, Step.OVER));
            if (end == End.EDITED) return panel.text("The TAS changed.");
            return panel.text(span.improves() ? unchanged() : "No route yet. Your rows are unchanged.");
        }
        if (end == End.BROKEN) return new Panel(Tone.FAILED, "Route search failed", seconds).steps(looks(span.stage(), Step.FAILED))
                .text(failure.substring(failure.indexOf("failed: ") + "failed: ".length()));
        if (end == End.UNCHANGED) {
            return new Panel(Tone.PLAIN, "Nothing shorter found", seconds).steps(looks(Math.max(RouteSpan.SHORTEN, span.stage()), Step.OVER))
                    .text(search.missed() == 0 ? unchanged() : String.format(Locale.ROOT,
                            "%s There is a way in %s, but your rows after End miss their landing then.", unchanged(), count(search.missed())));
        }
        Panel panel = new Panel(Tone.FAILED, "No route found", seconds).steps(looks(RouteSpan.SEARCH, Step.FAILED));
        int tick = search.ask().first + 1;
        if (search.ask().startsInAir) return panel.text("The search starts in the air at tick " + tick + ". Check the row before it.");
        return panel.text("Nothing lands on the goal from tick " + tick + "." + (search.nothingToPress() ? NOTHING_TO_PRESS : ""));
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
        if (turnsOf == search.written()) return turns;
        int from = span.startedFrom();
        double all = 0.0;
        double largest = 0.0;
        for (int i = Math.max(0, from); i < from + search.foundTicks(); i++) {
            TickState a = game.stateAt(i);
            TickState b = game.stateAt(i + 1);
            if (a == null || b == null) return "-";
            double turn = Math.abs(Math.IEEEremainder(b.yaw - a.yaw, 360.0));
            all += turn;
            largest = Math.max(largest, turn);
        }
        turnsOf = search.written();
        turns = String.format(Locale.ROOT, "%.0f° in all, largest %.0f°", all, largest);
        return turns;
    }

    String whyNot() {
        String refusal = span.refusal();
        if (refusal == null) return null;
        if (span.mode() == Mode.EXTEND) return "Route · no goal yet";
        return cant(refusal);
    }

    static String cant(String reason) {
        int first = reason.indexOf(". ");
        String why = first < 0 ? reason : reason.substring(0, first);
        if (why.startsWith("End ") || why.startsWith("Improve ")) return CANT + why;
        return CANT + Character.toLowerCase(why.charAt(0)) + why.substring(1);
    }

    void sayResult(End end) {
        switch (end) {
            case FOUND:
                sayFound();
                return;
            case REFUSED:
                say(cant(search.failure()), HudMessageStyle.COLOR_WARN);
                return;
            case STOPPED:
                say("Route stopped · your rows are unchanged", HudMessageStyle.COLOR_WARN);
                return;
            case UNCHANGED:
                say("Route · nothing shorter found", HudMessages.COLOR_DEFAULT);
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
        double seconds = search.elapsedSeconds();
        if (stage == RouteSpan.SEARCH) return String.format(Locale.ROOT, "Searching route %.1fs", seconds);
        int ticks = search.foundTicks() > 0 ? search.foundTicks() : span.before();
        return String.format(Locale.ROOT, "%s route %.1fs · %s", stage == RouteSpan.SHORTEN ? "Shortening" : "Smoothing", seconds, count(ticks));
    }
}
