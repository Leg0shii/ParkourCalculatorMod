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
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteEarlierPress {

    private static final int OLDER_ROWS = Integer.getInteger("pkc.route.earlierRows", 80);
    private static final int LEAST_ROWS = 10;
    private static final int PLACE_STEP = 4;
    private static final long QUIET_NANOS = (long) (Double.parseDouble(System.getProperty("pkc.route.earlierSeconds", "30")) * 1.0e9);
    private static final long MOST_NANOS = (long) (Double.parseDouble(System.getProperty("pkc.route.earlierMostSeconds", "120")) * 1.0e9);

    private final MinecraftAccess mc;
    private final Simulator simulator;
    private final IntFunction<Checkpoint> checkpointAt;
    private volatile Run run;
    boolean calms = true;
    boolean quickCalm;

    RouteEarlierPress(MinecraftAccess mc, Simulator simulator, IntFunction<Checkpoint> checkpointAt) {
        this.mc = mc;
        this.simulator = simulator;
        this.checkpointAt = checkpointAt;
    }

    void start(List<InputRow> rows, int routeRow, int routeTicks, ConstraintGoal goal, RouteSearch.Patches patches, int threads, Consumer<RouteEarlier.Offer> onOffer) {
        stop();
        List<InputRow> played = new ArrayList<InputRow>();
        for (int i = 0; i < Math.min(rows.size(), routeRow + routeTicks); i++) {
            played.add(i < routeRow - OLDER_ROWS ? null : rows.get(i).copy());
        }
        Run fresh = new Run(played, routeRow, goal, patches, threads, onOffer);
        run = fresh;
        if (routeTicks < 1 || played.size() < routeRow + routeTicks) {
            fresh.note = "no route in the rows";
            return;
        }
        int first = Math.max(routeRow - OLDER_ROWS, firstFree(played, routeRow));
        while (first < routeRow && checkpointAt.apply(first) == null) {
            first++;
        }
        if (first == routeRow) {
            fresh.note = "no older rows";
            return;
        }
        fresh.region = around(goal.region(), first, routeRow);
        for (int older = routeRow - first; older > 0; older = older / 2 < LEAST_ROWS ? 0 : older / 2) {
            Checkpoint at = checkpointAt.apply(routeRow - older);
            if (at != null) {
                fresh.starts.put(routeRow - older, mc.runOnServerThread(() -> FastRoute.Start.read(simulator, at)));
            }
        }
        fresh.thread.start();
    }

    void stop() {
        Run now = run;
        if (now != null) {
            now.stopped = true;
            WaveRoute calming = now.calming;
            if (calming != null) {
                calming.cancel();
            }
        }
    }

    boolean running() {
        Run now = run;
        return now != null && now.thread.isAlive();
    }

    String note() {
        Run now = run;
        return now == null ? "" : now.note;
    }

    int startRow() {
        Run now = run;
        Found found = now == null ? null : now.found;
        return found == null ? -1 : found.startRow;
    }

    List<InputRow> rows() {
        Run now = run;
        Found found = now == null ? null : now.found;
        return found == null ? null : found.rows;
    }

    private static int firstFree(List<InputRow> rows, int routeRow) {
        InputRow like = rows.get(routeRow);
        for (int i = routeRow; i < rows.size(); i++) {
            if (!free(rows.get(i), like)) {
                return routeRow;
            }
        }
        int first = routeRow;
        while (first > 0 && rows.get(first - 1) != null && free(rows.get(first - 1), like)) {
            first--;
        }
        return first;
    }

    private static boolean free(InputRow row, InputRow like) {
        return !row.isKeyActive(InputRow.Key.LEFT_CLICK) && !row.isKeyActive(InputRow.Key.RIGHT_CLICK) && !row.isKeyActive(InputRow.Key.CLOSE_INVENTORY)
                && !row.isTeleportEnabled() && row.sameEffects(like) && row.getHotbarSlot() == like.getHotbarSlot();
    }

    private AABB around(AABB goal, int first, int last) {
        double x0 = goal.min.x, y0 = goal.min.y, z0 = goal.min.z, x1 = goal.max.x, y1 = goal.max.y, z1 = goal.max.z;
        for (int i = first; i <= last; i += PLACE_STEP) {
            Checkpoint at = checkpointAt.apply(i);
            if (at == null) {
                continue;
            }
            Vec3dCore p = mc.runOnServerThread(() -> {
                simulator.restoreCheckpoint(at);
                return simulator.getCurrentPosition();
            });
            x0 = Math.min(x0, p.x);
            y0 = Math.min(y0, p.y);
            z0 = Math.min(z0, p.z);
            x1 = Math.max(x1, p.x);
            y1 = Math.max(y1, p.y);
            z1 = Math.max(z1, p.z);
        }
        return new AABB(new Vec3dCore(x0, y0, z0), new Vec3dCore(x1, y1, z1));
    }

    private static final class Found {
        final int startRow;
        final List<InputRow> rows;

        Found(int startRow, List<InputRow> rows) {
            this.startRow = startRow;
            this.rows = rows;
        }
    }

    private static final class Course {
        final FastRoute fast;
        final int first;
        final List<InputRow> rows;

        Course(FastRoute fast, int first, List<InputRow> rows) {
            this.fast = fast;
            this.first = first;
            this.rows = rows;
        }
    }

    private final class Run {
        final List<InputRow> rows;
        final int routeRow;
        final ConstraintGoal goal;
        final RouteSearch.Patches patches;
        final int threads;
        final Consumer<RouteEarlier.Offer> onOffer;
        final Thread thread;
        final Map<Integer, FastRoute.Start> starts = new TreeMap<Integer, FastRoute.Start>();
        AABB region;
        volatile Found found;
        volatile RouteEarlier.Offer made;
        volatile WaveRoute calming;
        volatile boolean stopped;
        volatile String note = "";
        private volatile long gainedAt;
        private int sooner;

        Run(List<InputRow> rows, int routeRow, ConstraintGoal goal, RouteSearch.Patches patches, int threads, Consumer<RouteEarlier.Offer> onOffer) {
            this.rows = rows;
            this.routeRow = routeRow;
            this.goal = goal;
            this.patches = patches;
            this.threads = threads;
            this.onOffer = onOffer;
            this.thread = new Thread(this::search, "pkc-route-earlier");
            this.thread.setDaemon(true);
            this.thread.setPriority(Thread.MIN_PRIORITY);
        }

        private void search() {
            try {
                for (Map.Entry<Integer, FastRoute.Start> at : starts.entrySet()) {
                    Course course = stopped ? null : course(at.getKey(), at.getValue());
                    if (course == null) {
                        note = sooner > 0 || stopped ? note : "no fast simulation";
                        return;
                    }
                    RouteEarlier search = prepared(course);
                    search.search();
                    if (sooner == 0) {
                        note = search.brief();
                    }
                    if (search.covers()) {
                        calm(search);
                        return;
                    }
                }
            } catch (RuntimeException | Error e) {
                note = sooner > 0 ? note : "failed: " + e;
            }
        }

        private void calm(RouteEarlier search) {
            Found raw = found;
            RouteEarlier.Offer offer = made;
            if (raw == null || offer == null || stopped || !calms) {
                return;
            }
            WaveRoute tail = search.changed(offer, raw.rows.get(0)).threads(threads);
            calming = tail;
            if (!stopped) {
                tail.calm(raw.rows, quickCalm);
            }
            calming = null;
            for (List<InputRow> calm : tail.calmChoices) {
                if (!stopped && calm.size() == raw.rows.size() && tail.lands(calm)) {
                    found = new Found(raw.startRow, new ArrayList<InputRow>(calm));
                    return;
                }
            }
        }

        private Course course(int first, FastRoute.Start start) {
            int count = rows.size() - first;
            FastRoute fast = mc.runOnServerThread(() -> FastRoute.build(mc, start, region, patches, first, count));
            return fast == null ? null : new Course(fast, first, rows.subList(first, rows.size()));
        }

        private RouteEarlier prepared(Course course) {
            List<InputRow> played = course.rows;
            FastWorld[] timeline = course.fast.timeline(patches, course.first, played.size());
            FastWorld[] worlds = timeline == null ? new FastWorld[]{course.fast.world} : timeline;
            int[] keys = new int[played.size()];
            float[] yaws = new float[played.size()];
            InputRow template = played.get(0);
            WaveRoute build = new WaveRoute(worlds[0], course.fast.start, goal, null, template).timeline(timeline);
            build.played(played, keys, yaws);
            FastPlayer start = ((FastSimulator.State) course.fast.start).player.copy();
            start.speed = template.getSpeedAmplifier();
            start.jumpBoost = template.getJumpBoostAmplifier();
            start.slowness = template.getSlownessAmplifier();
            final long began = System.nanoTime();
            RouteEarlier.Config c = new RouteEarlier.Config();
            c.threads = threads;
            gainedAt = began;
            c.cancelled = () -> stopped || System.nanoTime() - gainedAt > QUIET_NANOS || System.nanoTime() - began > MOST_NANOS;
            RouteEarlier[] search = new RouteEarlier[1];
            int older = routeRow - course.first;
            c.onOffer = made -> {
                List<InputRow> whole = build.rows(search[0].keys(made), search[0].yaws(made));
                if (whole != null && build.lands(whole)) {
                    offered(made, whole.subList(older - made.rowsBack, whole.size()), search[0].skipped(made));
                }
            };
            search[0] = new RouteEarlier(worlds, start, keys, yaws, older, goal, c);
            return search[0];
        }

        private synchronized void offered(RouteEarlier.Offer made, List<InputRow> changed, int skipped) {
            if (made.sooner <= sooner || stopped) {
                return;
            }
            sooner = made.sooner;
            gainedAt = System.nanoTime();
            this.made = made;
            found = new Found(routeRow - made.rowsBack, new ArrayList<InputRow>(changed));
            note = "arrives " + made.sooner + (made.sooner == 1 ? " tick" : " ticks") + " sooner when it starts at row " + (routeRow - made.rowsBack + 1)
                    + (skipped == 0 ? "" : ", without " + skipped + " of the old landings");
            if (onOffer != null) {
                onOffer.accept(made);
            }
        }
    }
}
