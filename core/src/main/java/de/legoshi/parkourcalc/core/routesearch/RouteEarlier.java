package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class RouteEarlier {

    public static final class Config {
        public int threads = 2;
        public long firstWork = 100_000L;
        public int[] near = {4, 8};
        public int mostContacts = 3;
        public int mostTicks = 72;
        public boolean plans = true;
        public boolean swaps = true;
        public BooleanSupplier cancelled = () -> false;
        public Consumer<Offer> onOffer;
    }

    public static final class Offer {
        public final int rowsBack;
        public final int sooner;
        public final int[] keys;
        public final float[] yaws;

        Offer(int rowsBack, int sooner, int[] keys, float[] yaws) {
            this.rowsBack = rowsBack;
            this.sooner = sooner;
            this.keys = keys;
            this.yaws = yaws;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "arrives %d %s sooner when it starts %d %s earlier", sooner, sooner == 1 ? "tick" : "ticks",
                    rowsBack, rowsBack == 1 ? "row" : "rows");
        }
    }

    private final class Hunt {
        final int rowsBack;
        final FastPlayer start;
        PlanSearch search;
        int target;
        long used;
        boolean busy;
        boolean done;
        String end = "";

        Hunt(int rowsBack, FastPlayer start) {
            this.rowsBack = rowsBack;
            this.start = start;
        }

        double rank() {
            double size = (rowsBack + routeTicks) / (double) routeTicks;
            return Math.max(used, config.firstWork) * size * size;
        }

        int most() {
            return rowsBack + routeTicks - gained() - 1;
        }

        boolean fits() {
            return most() + SPARE <= config.mostTicks;
        }

        PlanSearch.Result slice() {
            int most = most();
            if (most < 1) {
                done = true;
                return null;
            }
            if (search == null || target != most) {
                target = most;
                open();
            }
            search.shorterThan(most + SPARE + 1);
            long before = search.work();
            PlanSearch.Result hit = search.slice(Math.max(config.firstWork, used));
            used += Math.max(1L, search.work() - before);
            if (!hit.found && search.idle()) {
                done = true;
                end = hit.covered ? " dry" : " " + hit.note;
                search = null;
            }
            return hit;
        }

        private void open() {
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxWork = Long.MAX_VALUE;
            c.slices = true;
            c.maxTicks = target + SPARE;
            c.extraTicks = config.mostTicks;
            c.leastTicks = target;
            c.cancelled = RouteEarlier.this::stopped;
            FastWorld[] later = Arrays.copyOfRange(worlds, Math.min(olderRows - rowsBack, worlds.length - 1), worlds.length);
            search = new PlanSearch(later[0], later, start, goal, c);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d back %.1fM%s", rowsBack, used / 1.0e6, done || fits() ? end : " too long");
        }
    }

    private static final int SPARE = 1;

    private final FastWorld[] worlds;
    private final FastPlayer past;
    private final int[] keys;
    private final float[] yaws;
    private final int olderRows;
    private final int routeTicks;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final List<Hunt> hunts = new ArrayList<Hunt>();
    private Offer best;
    private Offer shared;
    private String swapNote = "";
    private String failed = "";
    private int busy;
    private volatile Throwable failure;
    private volatile boolean swapping;

    public RouteEarlier(FastWorld[] worlds, FastPlayer past, int[] keys, float[] yaws, int olderRows, RouteGoal goal, Config config) {
        this.worlds = worlds;
        this.past = past;
        this.keys = keys;
        this.yaws = yaws;
        this.olderRows = olderRows;
        this.routeTicks = keys.length - olderRows;
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
    }

    public Offer search() {
        FastPlayer[] states = play();
        if (!reach.reached(states[keys.length])) {
            failed = "the older rows with the route do not land";
            return null;
        }
        if (config.plans) {
            for (int back : starts(states)) {
                hunts.add(new Hunt(back, states[olderRows - back]));
            }
        }
        int swapThreads = config.swaps ? config.plans ? Math.max(1, config.threads / 2) : config.threads : 0;
        int planThreads = config.plans ? Math.max(1, config.threads - swapThreads) : 0;
        swapping = config.swaps;
        List<Thread> crew = new ArrayList<Thread>();
        if (config.swaps) {
            crew.add(started(() -> {
                try {
                    swap(swapThreads);
                } finally {
                    swapping = false;
                }
            }));
        }
        for (int i = 0; i < planThreads; i++) {
            crew.add(started(this::hunt));
        }
        for (Thread t : crew) {
            finish(t);
        }
        if (failure != null) {
            throw new IllegalStateException("earlier start search failed", failure);
        }
        return best;
    }

    public synchronized boolean covers() {
        return failed.isEmpty();
    }

    public synchronized String brief() {
        return !failed.isEmpty() ? failed : best == null ? "nothing sooner" : best.toString();
    }

    public synchronized String note() {
        return brief() + ", plans " + hunts + swapNote;
    }

    public synchronized int[] keys(Offer offer) {
        int[] out = Arrays.copyOf(keys, olderRows - offer.rowsBack + offer.keys.length);
        System.arraycopy(offer.keys, 0, out, olderRows - offer.rowsBack, offer.keys.length);
        return out;
    }

    public synchronized float[] yaws(Offer offer) {
        float[] out = Arrays.copyOf(yaws, olderRows - offer.rowsBack + offer.yaws.length);
        System.arraycopy(offer.yaws, 0, out, olderRows - offer.rowsBack, offer.yaws.length);
        return out;
    }

    public int skipped(Offer offer) {
        Set<List<Integer>> before = places(keys, yaws, olderRows - offer.rowsBack);
        before.removeAll(places(keys(offer), yaws(offer), olderRows - offer.rowsBack));
        return before.size();
    }

    private Set<List<Integer>> places(int[] k, float[] y, int from) {
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = past.copy();
        Set<List<Integer>> out = new LinkedHashSet<List<Integer>>();
        boolean stood = true;
        for (int i = 0; i < k.length; i++) {
            tick(movement, p, i, k[i], y[i]);
            boolean stands = p.onGround || WindowScene.holds(p);
            if (i >= from && stands && !stood) {
                out.add(Arrays.asList((int) Math.floor(p.posX), (int) Math.floor(p.posY - (p.onGround ? 0.01 : 0.0)), (int) Math.floor(p.posZ)));
            }
            stood = stands;
        }
        return out;
    }

    public WaveRoute changed(Offer offer, InputRow template) {
        int first = olderRows - offer.rowsBack;
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = past.copy();
        for (int i = 0; i < first; i++) {
            tick(movement, p, i, keys[i], yaws[i]);
        }
        FastWorld[] later = Arrays.copyOfRange(worlds, Math.min(first, worlds.length - 1), worlds.length);
        return new WaveRoute(later[0], new FastSimulator.State(p), goal, null, template).timeline(later.length > 1 ? later : null);
    }

    private Thread started(Runnable work) {
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (RuntimeException | Error e) {
                synchronized (this) {
                    failure = e;
                    notifyAll();
                }
            }
        }, "pkc-route-earlier-search");
        t.setDaemon(true);
        t.setPriority(Thread.currentThread().getPriority());
        t.start();
        return t;
    }

    private static void finish(Thread t) {
        boolean interrupted = false;
        while (t.isAlive()) {
            try {
                t.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean stopped() {
        return failure != null || config.cancelled.getAsBoolean();
    }

    private synchronized int gained() {
        return best == null ? 0 : best.sooner;
    }

    private FastPlayer[] play() {
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = past.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            tick(movement, p, i, keys[i], yaws[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private void tick(Movement189 movement, FastPlayer p, int row, int key, float yaw) {
        p.yaw = yaw;
        movement.world(worlds[Math.min(row, worlds.length - 1)]);
        movement.tick(p, key);
    }

    private List<Integer> starts(FastPlayer[] states) {
        List<Integer> out = new ArrayList<Integer>();
        for (int back : config.near) {
            if (back <= olderRows) {
                out.add(back);
            }
        }
        int contacts = 0;
        for (int t = olderRows - 1; t > 0 && contacts < config.mostContacts; t--) {
            FastPlayer a = states[t - 1];
            FastPlayer b = states[t];
            boolean grabs = !b.onGround && WindowScene.holds(b) && !WindowScene.holds(a);
            if (a.onGround != b.onGround || grabs) {
                contacts++;
                if (!out.contains(olderRows - t)) {
                    out.add(olderRows - t);
                }
            }
        }
        if (contacts < config.mostContacts && olderRows > 0 && !out.contains(olderRows)) {
            out.add(olderRows);
        }
        return out;
    }

    private void swap(int threads) {
        ContactSwap.Config c = new ContactSwap.Config();
        c.threads = threads;
        c.maxWork = Long.MAX_VALUE;
        c.cancelled = this::stopped;
        c.fromBefore = olderRows;
        c.onRoute = this::swapped;
        c.stay = () -> !stopped() && active();
        c.routes = to -> {
            Offer fresh = unshared();
            if (fresh != null) {
                to.add(keys(fresh), yaws(fresh));
            }
        };
        ContactSwap.Result r = new ContactSwap(worlds[0], worlds, past, goal, c).improve(keys, yaws);
        synchronized (this) {
            swapNote = String.format(Locale.ROOT, ", contact swap %.1fM", r.work / 1.0e6);
        }
    }

    private synchronized Offer unshared() {
        if (best == shared) {
            return null;
        }
        shared = best;
        return best;
    }

    private void swapped(int[] shorterKeys, float[] shorterYaws) {
        Offer made = trimmed(shorterKeys, shorterYaws);
        synchronized (this) {
            if (made.sooner > gained()) {
                shared = made;
            }
        }
        offer(made);
    }

    private Offer trimmed(int[] shorterKeys, float[] shorterYaws) {
        int same = 0;
        while (same < olderRows && same < shorterKeys.length && shorterKeys[same] == keys[same] && shorterYaws[same] == yaws[same]) {
            same++;
        }
        return new Offer(olderRows - same, keys.length - shorterKeys.length,
                Arrays.copyOfRange(shorterKeys, same, shorterKeys.length), Arrays.copyOfRange(shorterYaws, same, shorterYaws.length));
    }

    private void offer(Offer made) {
        synchronized (this) {
            if (made.sooner <= gained() || !lands(made)) {
                return;
            }
            best = made;
        }
        if (config.onOffer != null) {
            config.onOffer.accept(made);
        }
    }

    private boolean lands(Offer made) {
        Movement189 movement = new Movement189(worlds[0]);
        FastPlayer p = past.copy();
        int[] k = keys(made);
        float[] y = yaws(made);
        for (int i = 0; i < k.length; i++) {
            tick(movement, p, i, k[i], y[i]);
        }
        return reach.reached(p);
    }

    private void hunt() {
        for (Hunt h = take(); h != null; h = take()) {
            PlanSearch.Result hit = null;
            try {
                hit = h.slice();
            } finally {
                finished(h, hit);
            }
        }
    }

    private synchronized boolean active() {
        boolean fits = false;
        for (Hunt h : hunts) {
            fits |= !h.done && h.fits();
        }
        return busy > 0 || fits;
    }

    private boolean waiting() {
        for (Hunt h : hunts) {
            if (!h.done) {
                return true;
            }
        }
        return false;
    }

    private synchronized Hunt take() {
        while (!stopped()) {
            Hunt next = null;
            for (Hunt h : hunts) {
                if (!h.busy && !h.done && h.fits() && (next == null || h.rank() < next.rank())) {
                    next = h;
                }
            }
            if (next != null) {
                next.busy = true;
                busy++;
                return next;
            }
            if (busy == 0 && (!swapping || !waiting())) {
                return null;
            }
            try {
                wait(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private void finished(Hunt h, PlanSearch.Result hit) {
        try {
            if (hit != null && hit.found && hit.keys != null) {
                Offer made = new Offer(h.rowsBack, h.rowsBack + routeTicks - hit.keys.length, hit.keys, hit.yaws);
                offer(trimmed(keys(made), yaws(made)));
            }
        } finally {
            synchronized (this) {
                busy--;
                h.busy = false;
                notifyAll();
            }
        }
    }
}
