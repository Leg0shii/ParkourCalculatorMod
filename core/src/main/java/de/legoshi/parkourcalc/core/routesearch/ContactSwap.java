package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class ContactSwap {

    private static final boolean FRESH_TAIL = !"false".equals(System.getProperty("pkc.route.swapFreshTail"));
    private static final boolean DROPS_IDLE = !"false".equals(System.getProperty("pkc.route.swapDropsIdle"));

    public static final class Config {
        public long maxWork = 60_000_000L;
        public long firstWork = 50_000L;
        public int longest = 72;
        public int quickTicks = 12;
        public int threads = 1;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
        public Consumer<ContactSwap> routes;
        public int lines = 3;
        public int fromBefore = Integer.MAX_VALUE;
        public double dive = Double.parseDouble(System.getProperty("pkc.route.swapDive", "0.5"));
        public double diveRank = Double.parseDouble(System.getProperty("pkc.route.swapDiveRank", "2"));
        public double lastRank = Double.parseDouble(System.getProperty("pkc.route.swapLastRank", "0.3"));
        public long lastAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapLastAfter", "6")));
        public long mostHeld = Long.getLong("pkc.route.swapHeld", Math.min(HELD_MOST_BYTES, Runtime.getRuntime().maxMemory() / 4L) / HELD_BYTES);
        public int keeps = Integer.getInteger("pkc.route.swapKeeps", 2);
        public double twinRank = Double.parseDouble(System.getProperty("pkc.route.swapTwinRank", "4"));
        public double keepShare = Double.parseDouble(System.getProperty("pkc.route.swapKeepShare", "0.75"));
        public boolean keepCatch = !"false".equals(System.getProperty("pkc.route.swapKeepCatch"));
        public long catchAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapCatchAfter", "0.5")));
        public double shiftRank = Double.parseDouble(System.getProperty("pkc.route.swapShift", "0.01"));
        public double keepRank = Double.parseDouble(System.getProperty("pkc.route.swapKeepRank", shiftRank > 0.0 ? "0.3" : "0.03"));
        public long keepAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapKeepAfter", "2")));
        public boolean shiftInner = !"false".equals(System.getProperty("pkc.route.swapShiftInner"));
        public long shiftAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapShiftAfter", "12")));
        public long shiftInnerAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapShiftInnerAfter", "13")));
        public long shiftLongAfterNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapShiftLongAfter", "16")));
        public long aheadNanos = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.route.swapAhead", "1")));
        public long shiftWork = Long.getLong("pkc.route.swapShiftWork", 400_000L);
        public boolean guides = !"false".equals(System.getProperty("pkc.route.swapGuides"));
        public double vainRank = Double.parseDouble(System.getProperty("pkc.route.swapVainRank", "8"));
        public int shiftLongest = Integer.getInteger("pkc.route.swapShiftLongest", 120);
        public int shiftWide = Integer.getInteger("pkc.route.swapShiftWide", 2);
        public double shiftInnerRank = Double.parseDouble(System.getProperty("pkc.route.swapShiftInnerRank", "0.1"));
        public double shiftWideRank = Double.parseDouble(System.getProperty("pkc.route.swapShiftWideRank", "3"));
        public int diveSpan = Integer.getInteger("pkc.route.swapDiveSpan", 8);
        public int leadsFrom = Integer.getInteger("pkc.route.swapLeads", 73);
        public BooleanSupplier stay;
        public BooleanSupplier rests = () -> false;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long work;
        public long sims;
        public String note = "";
    }

    private static final int MOST_BROKEN = 20;
    private static final int SHORTEST = 4;
    private static final long HELD_BYTES = 1800L;
    private static final long HELD_MOST_BYTES = 500_000_000L;
    private static final int FIRST_JOINT = 2;
    private static final int LEAD_HOPS = 3;
    private static final int LEAD_LEVELS = 3;
    private static final double STANDS = 0.3;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private final Config config;
    private final StringBuilder note = new StringBuilder();
    private final AtomicLong work = new AtomicLong();
    private final AtomicLong sims = new AtomicLong();
    private final List<Line> lines = new ArrayList<Line>();
    private Route best;
    private long gainedAt;
    private long gainedNanos;
    private long jumpedNanos;
    private long trimmedAhead;
    private final Set<List<Object>> vain = ConcurrentHashMap.newKeySet();
    private long keptNanos;
    private int keptBusy;
    private final AtomicLong nanosUsed = new AtomicLong();
    private volatile boolean resting;
    private final List<Thread> crew = new ArrayList<Thread>();
    private ThreadGroup home;
    private int most = 1;
    private boolean over;
    private int busy;
    private Throwable failure;
    private int broken;

    public ContactSwap(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.config = config;
    }

    private static final class Route {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;

        Route(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
        }

        int ticks() {
            return keys.length;
        }
    }

    public Result improve(int[] keys, float[] yaws) {
        best = play(keys, yaws);
        if (best != null) {
            lines.add(new Line(best));
            home = Thread.currentThread().getThreadGroup();
            threads(config.threads);
            work(0);
            for (Thread t = helper(); t != null; t = helper()) {
                join(t);
            }
        }
        if (failure != null) {
            throw new IllegalStateException("contact swap failed", failure);
        }
        for (Line line : lines) {
            for (Hunt h : line.hunts.values()) {
                h.describe();
            }
            for (Hunt h : line.dives) {
                h.describe();
            }
        }
        Result result = new Result();
        result.keys = best == null ? keys : best.keys;
        result.yaws = best == null ? yaws : best.yaws;
        result.work = work.get();
        result.sims = sims.get();
        result.note = best == null ? "does not land" : note.toString().trim();
        return result;
    }

    public synchronized boolean add(int[] keys, float[] yaws) {
        Route route = play(keys, yaws);
        if (route == null) {
            return false;
        }
        for (Line line : lines) {
            if (Arrays.equals(line.route.keys, route.keys) && Arrays.equals(line.route.yaws, route.yaws)) {
                return false;
            }
        }
        Line fresh = new Line(route);
        for (Line line : new ArrayList<Line>(lines)) {
            if (line.hunts.isEmpty()) {
                lines.remove(line);
            }
        }
        lines.add(fresh);
        gainedAt = work.get();
        resting = false;
        if (route.ticks() < best.ticks()) {
            best = route;
        }
        while (lines.size() > config.lines) {
            drop();
        }
        notifyAll();
        return true;
    }

    private void drop() {
        Line longest = null;
        for (int i = 1; i < lines.size() - 1; i++) {
            Line line = lines.get(i);
            if (longest == null || line.route.ticks() >= longest.route.ticks()) {
                longest = line;
            }
        }
        lines.remove(longest == null ? lines.get(0) : longest);
    }

    public boolean resting() {
        return resting;
    }

    public long worked() {
        return work.get();
    }

    public long simmed() {
        return sims.get();
    }

    private boolean spent() {
        return work.get() - (config.stay == null ? 0L : gainedAt) >= config.maxWork;
    }

    public synchronized void threads(int wanted) {
        most = Math.max(1, wanted);
        while (!over && crew.size() < most - 1) {
            int index = crew.size() + 1;
            Thread t = new Thread(home, () -> work(index), "pkc-route-swap-" + index);
            t.setDaemon(true);
            crew.add(t);
            t.start();
        }
        notifyAll();
    }

    private synchronized Thread helper() {
        over = true;
        return crew.isEmpty() ? null : crew.remove(crew.size() - 1);
    }

    private void work(int index) {
        for (Hunt h = take(index); h != null; h = take(index)) {
            PlanSearch.Result hit = null;
            Throwable problem = null;
            try {
                hit = h.slice();
            } catch (RuntimeException | Error e) {
                problem = e;
            }
            finished(h, hit, problem);
        }
    }

    private synchronized Hunt take(int index) {
        while (failure == null && !config.cancelled.getAsBoolean()) {
            if (index >= most || config.rests.getAsBoolean()) {
                if (over) {
                    return null;
                }
                try {
                    wait(100L);
                    continue;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            if (config.routes != null) {
                config.routes.accept(this);
            }
            Hunt next = null;
            Hunt early = null;
            Hunt anew = null;
            long still = nanosUsed.get() - gainedNanos;
            long settled = nanosUsed.get() - jumpedNanos;
            Line shortest = shortest();
            Map<List<Object>, Integer> alike = new HashMap<List<Object>, Integer>();
            for (Line line : lines) {
                line.behind = Math.pow(config.twinRank, alike.merge(line.contacts, 1, Integer::sum) - 1);
            }
            for (Line line : spent() ? new ArrayList<Line>() : lines) {
                for (Hunt h : line.hunts.values()) {
                    if (!h.busy && !h.done) {
                        next = lower(next, h);
                        anew = lower(anew, h);
                    }
                }
                for (Hunt h : line.dives) {
                    if (h.shifts && !h.busy && !h.done && (h.after == null || h.after.done) && (early == null || h.rank() < early.rank())) {
                        early = h;
                    }
                    if (!h.busy && !h.done && (h.after == null || h.after.done) && (h.shifts || h.kept != null || (!h.below.done || h.below.shed) && h.below.searched()) && (h.shifts ? settled >= h.shiftAfter() : h.share < 1.0 || line == shortest && (h.kept == null ? still >= config.lastAfterNanos : still >= (h.caught == null ? config.keepAfterNanos : config.catchAfterNanos) && keptBusy < Math.max(1, most - 1) && keptNanos <= config.keepShare * still))) {
                        next = lower(next, h);
                        anew = h.trims() ? anew : lower(anew, h);
                    }
                }
                for (Hunt h : line.leads) {
                    if (!h.busy && !h.done) {
                        next = lower(next, h);
                        anew = lower(anew, h);
                    }
                }
            }
            next = next == null ? early : inTurn(next, anew);
            if (next != null) {
                resting = false;
                next.busy = true;
                busy++;
                keptBusy += next.kept == null || next.shifts ? 0 : 1;
                return next;
            }
            if (busy == 0) {
                resting = true;
                if (config.stay == null || !config.stay.getAsBoolean()) {
                    return null;
                }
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

    private static Hunt lower(Hunt a, Hunt b) {
        return a == null || b != null && b.rank() < a.rank() ? b : a;
    }

    private Hunt inTurn(Hunt next, Hunt anew) {
        boolean waits = config.aheadNanos > 0L && next != null && next.trims() && next.line.route.ticks() < config.leadsFrom && trimmedAhead > 0L;
        return waits && anew != null ? anew : next;
    }

    private Line shortest() {
        Line out = null;
        for (Line line : lines) {
            if (out == null || line.route.ticks() < out.route.ticks()) {
                out = line;
            }
        }
        return out;
    }

    private synchronized void finished(Hunt h, PlanSearch.Result hit, Throwable problem) {
        busy--;
        h.busy = false;
        if (h.kept != null && !h.shifts) {
            keptBusy--;
            keptNanos += h.sliceNanos;
        }
        trimmedAhead = Math.max(-config.aheadNanos, trimmedAhead + (h.trims() ? h.sliceNanos : -h.sliceNanos));
        shed();
        if (problem != null) {
            broken++;
            h.done = true;
            h.search = null;
            failure = problem instanceof Error || broken >= MOST_BROKEN ? problem : failure;
            note(String.format(Locale.ROOT, "%n broken: %s by %s", problem, h));
        } else if (hit != null && hit.found && lines.contains(h.line) && h.loose) {
            if (h.line.hunts.get(h.name) == h) {
                h.line.lead(h, hit);
            }
        } else if (hit != null && hit.found && lines.contains(h.line) && (h.below != null ? h.line.dives.contains(h) : h.lead == null ? h.line.hunts.get(h.name) == h : h.line.leads.contains(h))) {
            Route shorter = joined(h, hit);
            if (shorter != null && shorter.ticks() < h.line.route.ticks()) {
                h.line.route = shorter;
                note(String.format(Locale.ROOT, "%n -> %d at %.1fM work by %s", shorter.ticks(), work.get() / 1.0e6, h));
                gainedAt = work.get();
                gainedNanos = nanosUsed.get();
                jumpedNanos = h.shifts ? jumpedNanos : gainedNanos;
                keptNanos = 0L;
                if (shorter.ticks() < best.ticks()) {
                    best = shorter;
                    if (config.onRoute != null) {
                        config.onRoute.accept(best.keys.clone(), best.yaws.clone());
                    }
                }
                h.line.plan();
            }
        }
        notifyAll();
    }

    private void shed() {
        List<Hunt> holding = new ArrayList<Hunt>();
        long held = 0L;
        for (Line line : lines) {
            for (List<Hunt> hunts : Arrays.asList(new ArrayList<Hunt>(line.hunts.values()), line.dives, line.leads)) {
                for (Hunt h : hunts) {
                    h.heldNow = h.held();
                    held += h.heldNow;
                    holding.add(h);
                }
            }
        }
        holding.sort((a, b) -> Long.compare(b.heldNow, a.heldNow));
        for (int i = 0; i < holding.size() && held > config.mostHeld && !holding.get(i).busy; i++) {
            Hunt h = holding.get(i);
            held -= h.heldNow;
            note(String.format(Locale.ROOT, "%n given up for its %d catches: %s", h.heldNow, h));
            h.done = true;
            h.shed = true;
            h.search = null;
        }
    }

    private Route joined(Hunt h, PlanSearch.Result hit) {
        int joint = h.from + hit.keys.length;
        int tail = h.landed == null ? 0 : h.landed.landedKeys.length;
        int[] keys = Arrays.copyOf(h.lead == null ? h.line.route.keys : h.lead.keys, joint + tail);
        float[] yaws = Arrays.copyOf(h.lead == null ? h.line.route.yaws : h.lead.yaws, joint + tail);
        System.arraycopy(hit.keys, 0, keys, h.from, hit.keys.length);
        System.arraycopy(hit.yaws, 0, yaws, h.from, hit.yaws.length);
        if (tail > 0) {
            System.arraycopy(h.landed.landedKeys, 0, keys, joint, tail);
            System.arraycopy(h.landed.landedYaws, 0, yaws, joint, tail);
        }
        return play(keys, yaws);
    }

    private static void join(Thread t) {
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

    private final class Line {
        Route route;
        double behind = 1.0;
        List<Object> contacts;
        Map<List<Object>, Hunt> hunts = new LinkedHashMap<List<Object>, Hunt>();
        List<Hunt> leads = new ArrayList<Hunt>();
        List<Hunt> dives = new ArrayList<Hunt>();

        Line(Route route) {
            this.route = route;
            plan();
        }

        private void plan() {
            Map<List<Object>, Hunt> next = new LinkedHashMap<List<Object>, Hunt>();
            List<Integer> joints = joints();
            contacts = contacts();
            for (int hops = 2; hops < joints.size(); hops++) {
                for (int i = 0; i + hops < joints.size() && joints.get(i) < config.fromBefore; i++) {
                    int from = joints.get(i);
                    int to = joints.get(i + hops);
                    boolean whole = to == route.ticks();
                    if (to - from >= SHORTEST && to - from <= config.longest && (whole || route.states[to].onGround)) {
                        boolean climbs = false;
                        for (int t = from; t <= to; t++) {
                            climbs |= WindowScene.holds(route.states[t]);
                        }
                        add(next, from, to, climbs, false);
                        if (hops == 2 && !whole && route.ticks() >= config.leadsFrom) {
                            add(next, from, to, climbs, true);
                        }
                    }
                }
            }
            leads.clear();
            dives.clear();
            for (Hunt h : next.values()) {
                if (config.dive > 0.0 && !h.loose) {
                    Hunt dive = new Hunt(this, h.name, h.from, h.to, h.climbs);
                    dive.below = h;
                    dive.route = route;
                    dives.add(dive);
                    shift(h);
                    if (config.lastRank > 0.0 && config.fromBefore == Integer.MAX_VALUE && h.to == route.ticks()) {
                        Hunt last = new Hunt(this, h.name, h.from, h.to, h.climbs);
                        last.below = h;
                        last.route = route;
                        last.share = 1.0;
                        dives.add(last);
                        List<PlanKept.Contact> landings = landings(h.from, h.to);
                        for (int k = 1; k <= Math.min(config.keeps, landings.size()); k++) {
                            Hunt keeps = new Hunt(this, h.name, h.from, h.to, h.climbs);
                            keeps.below = h;
                            keeps.route = route;
                            keeps.share = 1.0;
                            keeps.kept = landings.subList(0, k);
                            dives.add(keeps);
                        }
                        PlanKept.Contact caught = config.keepCatch ? caught(h.from, h.to) : null;
                        if (caught != null) {
                            Hunt keeps = new Hunt(this, h.name, h.from, h.to, h.climbs);
                            keeps.below = h;
                            keeps.route = route;
                            keeps.share = 1.0;
                            keeps.kept = landings;
                            keeps.caught = caught;
                            dives.add(keeps);
                        }
                    }
                }
            }
            for (Hunt h : hunts.values()) {
                if (next.get(h.name) != h && !h.busy) {
                    h.describe();
                }
            }
            hunts = next;
        }

        private void shift(Hunt h) {
            if (config.shiftRank <= 0.0 || h.to < route.ticks() && !config.shiftInner || wet(h.from, h.to)) {
                return;
            }
            List<PlanKept.Contact> order = order(h.from, h.to);
            Hunt narrow = null;
            int legs = order.size() - (route.states[h.to].onGround ? 1 : 0);
            for (int wide = 0; legs > 0 && wide <= config.shiftWide; wide += Math.max(1, config.shiftWide)) {
                Hunt shift = new Hunt(this, h.name, h.from, h.to, h.climbs);
                shift.below = h;
                shift.route = route;
                shift.share = 1.0;
                shift.kept = order;
                shift.shifts = true;
                shift.wide = wide;
                shift.after = narrow;
                dives.add(shift);
                narrow = shift;
            }
        }

        private void add(Map<List<Object>, Hunt> next, int from, int to, boolean climbs, boolean loose) {
            FastPlayer a = route.states[from];
            FastPlayer b = route.states[to];
            List<Object> name = new ArrayList<Object>(Arrays.<Object>asList(loose, from, a.posX, a.posY, a.posZ, a.motionX, a.motionZ, a.yaw));
            if (to < route.ticks()) {
                name.addAll(Arrays.<Object>asList(b.posX, b.posY, b.posZ, b.motionX, b.motionZ, b.yaw));
            }
            Hunt known = hunts.get(name);
            for (Line line : known == null ? lines : new ArrayList<Line>()) {
                Hunt other = line.hunts.get(name);
                if (known == null && other != null && !other.busy && to <= other.to) {
                    known = other;
                    line.hunts.remove(name);
                    known.line = this;
                }
            }
            Hunt hunt = known == null ? new Hunt(this, name, from, to, climbs) : known;
            hunt.loose = loose;
            hunt.shorterThan(to);
            next.put(name, hunt);
        }

        private void lead(Hunt h, PlanSearch.Result hit) {
            int tick = h.from + hit.keys.length;
            int[] keys = Arrays.copyOf(route.keys, tick);
            float[] yaws = Arrays.copyOf(route.yaws, tick);
            System.arraycopy(hit.keys, 0, keys, h.from, hit.keys.length);
            System.arraycopy(hit.yaws, 0, yaws, h.from, hit.yaws.length);
            Lead lead = new Lead(keys, yaws);
            note(String.format(Locale.ROOT, "%n lead %d for %d by %s", tick, h.to, h));
            List<Integer> joints = joints();
            int at = joints.indexOf(h.to);
            for (int i = at + 1; at >= 0 && i < joints.size() && i <= at + LEAD_HOPS; i++) {
                int to = joints.get(i);
                if (to - tick >= SHORTEST && to - tick <= config.longest && (to == route.ticks() || route.states[to].onGround)) {
                    Hunt next = new Hunt(this, h.name, tick, to, h.climbs);
                    next.lead = lead;
                    next.least = Math.max(1, to - h.to - LEAD_LEVELS);
                    next.route = route;
                    leads.add(next);
                }
            }
        }

        private List<Object> contacts() {
            List<Object> out = new ArrayList<Object>();
            for (int t = 1; t <= route.ticks(); t++) {
                FastPlayer a = route.states[t - 1];
                FastPlayer b = route.states[t];
                boolean holds = !b.onGround && WindowScene.holds(b);
                if (a.onGround != b.onGround || holds != (!a.onGround && WindowScene.holds(a))) {
                    out.addAll(Arrays.<Object>asList(t, b.onGround, holds, b.onGround ? b.posY : 0.0));
                }
            }
            return out;
        }

        private List<PlanKept.Contact> landings(int from, int to) {
            List<PlanKept.Contact> out = new ArrayList<PlanKept.Contact>();
            for (int t = from, leave = from; route.states[from].onGround && t < to - SHORTEST; t++) {
                FastPlayer at = route.states[t];
                if (at.inWater || !at.onGround && WindowScene.holds(at)) {
                    break;
                }
                if (at.onGround && t - leave > 1) {
                    out.add(new PlanKept.Contact(leave - from, t - from, at));
                }
                leave = at.onGround ? t : leave;
            }
            return out;
        }

        private boolean wet(int from, int to) {
            boolean out = false;
            for (int t = from; t <= to; t++) {
                out |= route.states[t].inWater;
            }
            return out;
        }

        private List<PlanKept.Contact> order(int from, int to) {
            List<PlanKept.Contact> out = new ArrayList<PlanKept.Contact>();
            FastPlayer held = !route.states[from].onGround && WindowScene.holds(route.states[from]) ? route.states[from] : null;
            for (int t = from, leave = from; t <= to; t++) {
                FastPlayer at = route.states[t];
                boolean holds = !at.onGround && WindowScene.holds(at);
                if (at.onGround && (t - leave > 1 || held != null) || holds && (held == null || Math.floor(held.posX) != Math.floor(at.posX) || Math.floor(held.posZ) != Math.floor(at.posZ))) {
                    out.add(new PlanKept.Contact(leave - from, t - from, at));
                }
                held = at.onGround ? null : holds ? at : held;
                leave = at.onGround ? t : leave;
            }
            return out;
        }

        private PlanKept.Contact caught(int from, int to) {
            for (int t = from, leave = from; route.states[from].onGround && t < to - SHORTEST; t++) {
                FastPlayer at = route.states[t];
                if (at.inWater) {
                    return null;
                }
                if (!at.onGround && WindowScene.holds(at)) {
                    return new PlanKept.Contact(leave - from, t - from, at);
                }
                leave = at.onGround ? t : leave;
            }
            return null;
        }

        private List<Integer> joints() {
            List<Integer> joints = new ArrayList<Integer>();
            joints.add(0);
            for (int t = 1; t < route.ticks(); t++) {
                FastPlayer a = route.states[t - 1];
                FastPlayer b = route.states[t];
                boolean lands = b.onGround && !a.onGround && !b.inWater && (b.medium & ~Movement189.MEDIUM_LADDER) == 0;
                boolean grabs = !b.onGround && WindowScene.holds(b) && !WindowScene.holds(a);
                if (lands && t > FIRST_JOINT || grabs) {
                    joints.add(t);
                }
            }
            joints.add(route.ticks());
            return joints;
        }
    }

    private final class Lead {
        final int[] keys;
        final float[] yaws;
        final FastPlayer state;

        Lead(int[] keys, float[] yaws) {
            this.keys = keys;
            this.yaws = yaws;
            Movement189 movement = Movement189.on(world);
            state = origin.copy();
            for (int i = 0; i < keys.length; i++) {
                state.yaw = yaws[i];
                movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
                movement.tick(state, keys[i]);
                work.incrementAndGet();
            }
        }
    }

    private final class Hunt {
        boolean loose;
        Lead lead;
        int least = 1;
        Hunt below;
        List<PlanKept.Contact> kept;
        PlanKept.Contact caught;
        boolean shifts;
        int wide;
        Hunt after;
        double share = config.dive;
        long nanos;
        long sliceNanos;
        int lowest;
        Line line;
        final List<Object> name;
        final int from;
        final boolean climbs;
        Route route;
        int to;
        PlanSearch search;
        WindowTail tail;
        volatile WindowTail fresh;
        volatile WindowTail landed;
        long used;
        boolean busy;
        boolean done;
        boolean shed;
        long heldNow;
        volatile PlanForward forward;
        volatile boolean shut;
        private List<Object> likeness;

        Hunt(Line line, List<Object> name, int from, int to, boolean climbs) {
            this.line = line;
            this.name = name;
            this.from = from;
            this.to = to;
            this.climbs = climbs;
        }

        boolean trims() {
            return below != null && share == 1.0;
        }

        boolean searched() {
            return lowest > 0 && to - from - lowest >= config.diveSpan;
        }

        long held() {
            PlanSearch s = search;
            return s == null ? 0L : s.grabs();
        }

        double rank() {
            int size = caught != null ? 1 : (to - from) / config.quickTicks;
            return Math.max(used, config.firstWork * (double) (size * size)) * line.behind * (vain() ? config.vainRank : 1.0) * (below == null ? 1.0 : shifts ? shiftRank() : kept != null ? config.keepRank : share == 1.0 ? config.lastRank : config.diveRank);
        }

        private boolean vain() {
            if (config.vainRank == 1.0 || loose || lead != null || route == null) {
                return false;
            }
            if (likeness == null) {
                List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(to - from, to == route.ticks(), below != null, share, shifts, wide, kept == null ? 0 : kept.size(), caught != null));
                for (PlanKept.Contact contact : line.order(from, to)) {
                    FastPlayer at = contact.landed;
                    out.addAll(Arrays.<Object>asList(contact.leave, contact.tick, at.onGround, Math.floor(at.posX), Math.floor(at.posY), Math.floor(at.posZ)));
                }
                likeness = out;
            }
            return vain.contains(likeness);
        }

        private boolean inner() {
            return to < route.ticks();
        }

        long shiftAfter() {
            return line.route.ticks() >= config.shiftLongest ? 0L : line.route.ticks() >= config.leadsFrom ? config.shiftLongAfterNanos : inner() ? config.shiftInnerAfterNanos : config.shiftAfterNanos;
        }

        private double shiftRank() {
            return used > (inner() ? config.shiftWork / 4L : config.shiftWork) ? 1.0 : (inner() ? config.shiftInnerRank : config.shiftRank) * (wide > 0 ? config.shiftWideRank : 1.0);
        }

        void shorterThan(int tick) {
            to = tick;
            if (FRESH_TAIL && tail != null && route != line.route && tick < line.route.ticks()) {
                fresh = rest(line.route, tick);
            }
            route = line.route;
            likeness = null;
            forward = null;
            shut = false;
            if (search != null) {
                search.shorterThan(to - from);
            }
        }

        PlanSearch.Result slice() {
            long began = System.nanoTime();
            sliceNanos = 0L;
            if (search == null && (below != null && below.shut && below.to == to || !open())) {
                done = true;
                return null;
            }
            long before = tailTicks();
            long worked = search.work();
            long simmed = search.sims();
            PlanSearch.Result hit = search.slice(Math.max(config.firstWork, used));
            long cost = search.work() - worked + (tailTicks() - before);
            used += Math.max(1L, cost);
            work.addAndGet(cost);
            sims.addAndGet(search.sims() - simmed);
            sliceNanos = System.nanoTime() - began;
            nanos += sliceNanos;
            nanosUsed.addAndGet(sliceNanos);
            lowest = Math.max(lowest, search.firstPossibleTick());
            done = !hit.found && search.idle();
            if (shifts && below.to == to) {
                below.forward = done && wide == config.shiftWide ? null : search.ways();
                below.shut = done && search.ways() == null;
            }
            if (done) {
                if (likeness != null) {
                    vain.add(likeness);
                }
                describe();
                search = null;
            }
            return hit;
        }

        private long tailTicks() {
            WindowTail now = fresh;
            return (tail == null ? 0L : tail.ticks) + (now == null ? 0L : now.ticks);
        }

        private WindowTail rest(Route route, int to) {
            AABB r = goal.region();
            double wide = 1.0e6;
            return new WindowTail(world, worlds, route.states[to], Arrays.copyOfRange(route.keys, to, route.ticks()),
                    Arrays.copyOfRange(route.yaws, to, route.ticks()), reach,
                    new double[]{finite(r.min.x, -wide), finite(r.max.x, wide), finite(r.min.z, -wide), finite(r.max.z, wide)}, r.min.y, config.cancelled);
        }

        private boolean finishes(FastPlayer player, int tick) {
            WindowTail now = fresh;
            if (now != null && now.finish(player, tick)) {
                landed = now;
                return true;
            }
            if (!tail.finish(player, tick) || now != null && tick + tail.landedKeys.length >= route.ticks()) {
                return false;
            }
            landed = tail;
            return true;
        }

        private boolean open() {
            int end = route.ticks();
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxWork = config.maxWork;
            c.threads = 1;
            c.eager = true;
            c.slices = true;
            c.waterWork = 0L;
            c.maxTicks = to - from - 1;
            c.cancelled = config.cancelled;
            PlanSearch under = below == null ? null : below.search;
            c.kept = shifts ? null : kept;
            c.shifted = shifts ? kept : null;
            c.guide = shifts && config.guides ? new PlanGuide(Arrays.copyOfRange(route.states, from, to + 1), Arrays.copyOfRange(route.keys, from, to), Arrays.copyOfRange(route.yaws, from, to), kept) : null;
            c.shiftedWide = wide;
            c.shiftedOpen = shifts && !route.states[to].onGround;
            c.keptCatch = caught;
            c.byOrder &= kept == null;
            c.mapped = under != null ? under.ways() : below == null ? null : below.forward;
            c.leastTicks = below == null ? least : Math.min(to - from - 1, below.lowest + (int) Math.round(share * (to - from - below.lowest)));
            RouteGoal aim = goal;
            if (loose) {
                FastPlayer at = route.states[to];
                double x = Math.floor(at.posX);
                double z = Math.floor(at.posZ);
                double[] rect = {x - STANDS, x + 1.0 + STANDS, z - STANDS, z + 1.0 + STANDS};
                aim = new Joint(new AABB(new Vec3dCore(rect[0], at.posY, rect[2]), new Vec3dCore(rect[1], at.posY, rect[3])));
                c.end = new Onto(new WindowRows.Target(rect), at.posY);
            } else if (to < end) {
                tail = rest(route, to);
                WindowRows.Target target = tail.target(to - 1);
                work.addAndGet(tail.ticks);
                if (target == null) {
                    return false;
                }
                double[] rect = target.rects.get(0);
                double height = route.states[to].posY;
                FastPlayer last = route.states[to - 1];
                aim = new Joint(new AABB(new Vec3dCore(Math.min(rect[0], last.posX), height, Math.min(rect[2], last.posZ)),
                        new Vec3dCore(Math.max(rect[1], last.posX), height, Math.max(rect[3], last.posZ))));
                c.end = new Into(this, target, from);
            }
            FastWorld[] later = worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(from, worlds.length - 1), worlds.length);
            search = new PlanSearch(world, later, lead == null ? route.states[from] : lead.state, aim, c);
            return true;
        }

        void describe() {
            if (search != null) {
                note(String.format(Locale.ROOT, "%n [%s %s]", this, search.note() + ((tail == null ? "" : tail.note()) + (fresh == null ? "" : ", newer rest" + fresh.note()))));
            }
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s%d-%d%s %.1fM", kept != null ? (shifts ? wide > 0 ? "wide " : "shift " : "keep ") + kept.size() + (caught == null ? "" : "+ladder") + " " : below != null ? share == 1.0 ? "last " : "dive " : loose ? "loose " : lead == null ? "" : "lead ", from, to, climbs ? " climbs" : "", used / 1.0e6) + String.format(Locale.ROOT, " %.2fs", nanos / 1.0e9);
        }
    }

    private synchronized void note(String text) {
        note.append(text);
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }

    private static final class Joint implements RouteGoal {
        private final AABB region;

        Joint(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return false;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }

    private static final class Onto implements PlanSearch.End {
        private final WindowRows.Target target;
        private final double height;

        Onto(WindowRows.Target target, double height) {
            this.target = target;
            this.height = height;
        }

        @Override
        public WindowRows.Target target() {
            return target;
        }

        @Override
        public boolean finish(FastPlayer player, int tick) {
            return player.onGround && player.posY == height;
        }
    }

    private static final class Into implements PlanSearch.End {
        private final Hunt hunt;
        private final WindowRows.Target target;
        private final int offset;

        Into(Hunt hunt, WindowRows.Target target, int offset) {
            this.hunt = hunt;
            this.target = target;
            this.offset = offset;
        }

        @Override
        public WindowRows.Target target() {
            return target;
        }

        @Override
        public synchronized boolean finish(FastPlayer player, int tick) {
            return hunt.finishes(player, offset + tick);
        }
    }

    private Route play(int[] pressed, float[] yaws) {
        int[] keys = pressed.clone();
        if (DROPS_IDLE && config.fromBefore == Integer.MAX_VALUE) {
            WaveYaw.dropIdleJumps(world, worlds, origin, keys, yaws);
        }
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        List<FastPlayer> states = new ArrayList<FastPlayer>();
        states.add(p.copy());
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            work.incrementAndGet();
            states.add(p.copy());
            if (reach.reached(p)) {
                return new Route(Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1), states.toArray(new FastPlayer[0]));
            }
        }
        return null;
    }
}
