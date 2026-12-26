package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteSpan.After;
import de.legoshi.parkourcalc.core.route.RouteSpan.End;
import de.legoshi.parkourcalc.core.route.RouteSpan.Run;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Panel;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.function.LongSupplier;

public final class RouteKeys {

    private static final long NO_STOP_NANOS = 300_000_000L;
    private static final long NO_START_NANOS = 1_000_000_000L;
    private static final long HOLD_NANOS = 150_000_000L;
    private static final long FRAME_NANOS = 1_000_000_000L;

    private final RouteSpan span;
    private final RouteSearchController search;
    private final Settings settings;
    private final SelectionManager selection;
    private final RouteGame game;
    private final RoutePanel panel;
    private final LongSupplier rowsNow;
    private LongSupplier clock = System::nanoTime;
    private boolean searching;
    private End unsaid = End.NONE;
    private long startedAt;
    private long endedAt;
    private boolean guarded;
    private int touches;
    private long selected;
    private long rows;
    private boolean busy;
    private int held;
    private int reached;
    private long reachedAt;
    private Panel shown;
    private long shownAt;
    private String line;

    public RouteKeys(RouteSpan span, RouteSearchController search, Settings settings, SelectionManager selection, LongSupplier rowsNow, RouteGame game) {
        this.span = span;
        this.search = search;
        this.settings = settings;
        this.selection = selection;
        this.rowsNow = rowsNow;
        this.game = game;
        panel = new RoutePanel(span, search, game);
    }

    void setClock(LongSupplier clock) {
        this.clock = clock;
    }

    public RouteSpan span() {
        return span;
    }

    public void press() {
        if (search.isRunning()) stop();
        else if (!guarded || clock.getAsLong() - endedAt >= NO_START_NANOS || touched()) start(span.primary());
    }

    private boolean touched() {
        return touches != span.touches() || selected != selection.revision() || rows != rowsNow.getAsLong();
    }

    public void click(Run run) {
        if (search.isRunning() && run == Run.SMOOTH) search.smoothNow();
        else if (search.isRunning()) stop();
        else if (!guarded || clock.getAsLong() - endedAt >= NO_STOP_NANOS) start(run);
    }

    public boolean can(Run run) {
        return isBusy() ? run == Run.SMOOTH && search.canSmoothNow() : search.isRunning() ? run == span.running() : span.can(run);
    }

    private void stop() {
        if (clock.getAsLong() - startedAt >= NO_STOP_NANOS && !search.isStopping()) search.cancel();
    }

    private void start(Run run) {
        String blocker = game.blocker();
        if (blocker != null) {
            panel.say(blocker, HudMessageStyle.COLOR_WARN);
            return;
        }
        if (!settings.viewRoute) {
            settings.viewRoute = true;
            game.settingsChanged();
        }
        game.wakeHelper();
        game.simulateTo(RouteGame.ALL_ROWS);
        if (unsaid != End.NONE) {
            boolean missed = span.afterEnd() == After.MISSED;
            sayResult();
            if (missed) return;
        }
        String why = panel.whyNot(run);
        if (why != null) {
            panel.say(why, HudMessageStyle.COLOR_WARN);
            return;
        }
        game.storeUndo();
        panel.begins(run);
        span.begin(run);
        if (!search.isRunning()) {
            panel.sayResult(span.searchEnd());
            return;
        }
        searching = true;
        busy = false;
        reached = -1;
        startedAt = clock.getAsLong();
    }

    public void poll() {
        span.follow();
        if (searching && !search.isRunning()) {
            searching = false;
            endedAt = clock.getAsLong();
            guarded = true;
            touches = span.touches();
            selected = selection.revision();
            rows = rowsNow.getAsLong();
            unsaid = span.searchEnd() == End.NONE ? End.EDITED : span.searchEnd();
        }
        if (unsaid == End.FOUND && search.foundTicks() == 0) unsaid = End.NONE;
        if (unsaid == End.NONE || unsaid == End.FOUND && span.afterEnd() == After.CHECKING) return;
        sayResult();
    }

    private void sayResult() {
        End end = unsaid;
        unsaid = End.NONE;
        panel.sayResult(end);
    }

    public void onWorldChange() {
        searching = false;
        guarded = false;
        busy = false;
        unsaid = End.NONE;
        span.onTasReplaced();
    }

    private void look() {
        boolean running = search.isRunning();
        if (!running || search.isStopping()) {
            busy = running;
            held = span.stage();
            reached = held;
            return;
        }
        long now = clock.getAsLong();
        int stage = span.stage();
        if (stage != reached) {
            reached = stage;
            reachedAt = now;
        }
        if (busy && held == stage || now - (busy ? reachedAt : startedAt) < HOLD_NANOS) return;
        busy = true;
        held = stage;
    }

    public boolean isBusy() {
        look();
        return busy || settles();
    }

    private boolean settles() {
        return unsaid == End.FOUND && clock.getAsLong() - endedAt < HOLD_NANOS;
    }

    public boolean isStopping() {
        return search.isStopping();
    }

    public Panel panel() {
        look();
        long now = clock.getAsLong();
        if (settles() && shown != null && now - shownAt <= FRAME_NANOS) {
            shownAt = now;
            return shown;
        }
        if (!busy && search.isRunning()) {
            if (shown == null || now - shownAt > FRAME_NANOS) shown = panel.ready();
        } else {
            shown = busy && !search.isStopping() ? panel.running(held) : panel.now();
        }
        shownAt = now;
        return shown;
    }

    public String status() {
        look();
        if (settles()) return line;
        line = search.isRunning() && busy ? panel.status(held) : null;
        if (search.isRunning()) return line;
        return unsaid == End.FOUND ? "Checking route · " + RoutePanel.count(search.foundTicks()) : null;
    }
}
