package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteEarlier;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteEarlierPress {

    private static final int OLDER_ROWS = Integer.getInteger("pkc.route.earlierRows", 80);
    private static final long NANOS = (long) (Double.parseDouble(System.getProperty("pkc.route.earlierSeconds", "30")) * 1.0e9);

    private final MinecraftAccess mc;
    private final Simulator simulator;
    private final IntFunction<Checkpoint> checkpointAt;
    private volatile boolean stopped;
    private volatile RouteEarlier.Offer offer;
    private volatile int startRow = -1;
    private volatile String note = "";
    private Thread thread;

    RouteEarlierPress(MinecraftAccess mc, Simulator simulator, IntFunction<Checkpoint> checkpointAt) {
        this.mc = mc;
        this.simulator = simulator;
        this.checkpointAt = checkpointAt;
    }

    void start(List<InputRow> rows, int routeRow, int routeTicks, ConstraintGoal goal, RouteSearch.Patches patches, int threads, Consumer<RouteEarlier.Offer> onOffer) {
        stop();
        stopped = false;
        offer = null;
        startRow = -1;
        note = "";
        int from = Math.max(0, routeRow - OLDER_ROWS);
        while (from < routeRow && checkpointAt.apply(from) == null) {
            from++;
        }
        if (from >= routeRow || rows.size() < routeRow + routeTicks) {
            note = "no older rows";
            return;
        }
        final int first = from;
        final Checkpoint checkpoint = checkpointAt.apply(first);
        final InputRow[] played = new InputRow[routeRow + routeTicks - first];
        for (int i = 0; i < played.length; i++) {
            played[i] = rows.get(first + i).copy();
        }
        thread = new Thread(() -> {
            try {
                search(checkpoint, java.util.Arrays.asList(played), first, routeRow, goal, patches, threads, onOffer);
            } catch (RuntimeException | Error e) {
                note = "failed: " + e;
            }
        }, "pkc-route-earlier");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    void stop() {
        stopped = true;
    }

    boolean running() {
        Thread t = thread;
        return t != null && t.isAlive();
    }

    String note() {
        RouteEarlier.Offer made = offer;
        return made == null ? note : "arrives " + made.sooner + (made.sooner == 1 ? " tick" : " ticks") + " sooner when it starts at row " + (startRow + 1);
    }

    private void search(Checkpoint checkpoint, List<InputRow> rows, int first, int routeRow, ConstraintGoal goal, RouteSearch.Patches patches, int threads, Consumer<RouteEarlier.Offer> onOffer) {
        final AABB region = goal.region();
        FastRoute fast = mc.runOnServerThread(() -> FastRoute.build(mc, simulator, checkpoint, region, patches, first, rows.size()));
        if (fast == null || stopped) {
            note = "no fast simulation";
            return;
        }
        FastWorld[] timeline = fast.timeline(patches, first, rows.size());
        FastWorld[] worlds = timeline == null ? new FastWorld[]{fast.world} : timeline;
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        InputRow template = rows.get(0);
        new WaveRoute(worlds[0], fast.start, goal, null, template).timeline(timeline).played(rows, keys, yaws);
        FastPlayer start = ((FastSimulator.State) fast.start).player.copy();
        start.speed = template.getSpeedAmplifier();
        start.jumpBoost = template.getJumpBoostAmplifier();
        start.slowness = template.getSlownessAmplifier();
        final long began = System.nanoTime();
        RouteEarlier.Config c = new RouteEarlier.Config();
        c.threads = threads;
        c.cancelled = () -> stopped || System.nanoTime() - began > NANOS;
        c.onOffer = made -> {
            startRow = routeRow - made.rowsBack;
            offer = made;
            if (onOffer != null) {
                onOffer.accept(made);
            }
        };
        RouteEarlier search = new RouteEarlier(worlds, start, keys, yaws, routeRow - first, goal, c);
        search.search();
        note = search.brief();
    }
}
