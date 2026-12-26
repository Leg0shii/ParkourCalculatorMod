package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopScenes;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.WayOut;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.stream.Collectors;

final class StepBoard {

    static final int FIRST_PART = 100;
    static final int DONE = 199;
    private static final int AIM = -1;
    private static final int BESIDE = -2;
    private static final double GREED = 1.3;
    private static final double AGAIN = 6.0;
    private static final double ROUND = 2.0;
    private static final double LATER = 6.0;
    private static final int FRESH = 3;
    private static final double CROWD = 1.5;
    private static final double TRIED = 1.5;
    private static final double LONG = 0.3;
    private static final int SHORT = 12;
    private static final int TURNS = 3;
    private static final double EARLY = 0.05;
    private static final double ASIDE = 1000.0;
    private static final int LATEST = 6;
    private static final int DRIFTS = 2;
    private static final double FASTER = 0.08;
    private static final long WADING = 5L;
    private static final double WAITS = 1000.0;
    private static final int MOST_RENEWED = 4;
    private static final double DRY = 12.0;
    private static final double DRIFT_SIDE = 10.0;
    private static final double DRIFT_ABOVE = 1.3;
    private static final double DRIFT_BELOW = 12.0;
    private static final double DRIFT_SPEED = 0.25;
    private static final double DRIFT_TICKS = 10.0;
    private static final double LEAST_BOUNCE = 0.1;
    private static final double BOUNCES = 0.6;
    private static final long LOOK_MILLIS = 100L;
    private static final long WILD_QUIET = 2_000_000_000L;
    private static final double LOST_SHARE = 4.0;
    private static final long WILD_AFTER = 50_000_000L;
    private static final double WILD_SHARE = 0.5;

    static final class Job {
        final StepArrival from;
        final StepMap.Step step;
        final StepWindows.Window window;
        private long began;
        private int level;
        private double worth;

        private Job() {
            this(null, null);
        }

        private Job(StepArrival from, StepMap.Step step) {
            this.from = from;
            this.step = step;
            this.window = null;
        }

        private Job(StepArrival from, StepMap.Step step, int level, double worth) {
            this(from, step);
            this.level = level;
            this.worth = worth;
        }

        private Job(StepWindows.Window window) {
            this.from = null;
            this.step = null;
            this.window = window;
        }

        boolean wild() {
            return from == null && window == null;
        }

        boolean drifts() {
            return from != null && step == null;
        }
    }

    private final class Owed {
        private final Job job;

        private Owed(Job job) {
            this.job = job;
        }

        private boolean sooner(StepArrival next) {
            for (StepArrival known = job.from; known != null; known = known.before) {
                if (known.node == next.node && next.tick < known.tick && next.player.onGround && !worlds.wet(next)) {
                    return true;
                }
            }
            return false;
        }
    }

    final RouteEngine.Task task;
    final StepLand map;
    volatile StepMap steps;
    volatile StepGround ground;
    final StepWorlds worlds;
    final HopScenes scenes = new HopScenes();
    final StepWindows windows;
    final StepWild wild;
    final StepArrival start;
    private final RouteEngine.Found found;
    private final int levels;
    final int workers;
    private final List<StepArrival> arrivals = new ArrayList<StepArrival>();
    private final Map<StepLand.Node, List<StepArrival>> at = new HashMap<StepLand.Node, List<StepArrival>>();
    private final Map<StepLand.Node, StepLand.Node> quirks = new HashMap<StepLand.Node, StepLand.Node>();
    private final List<Owed> owed = new ArrayList<Owed>();
    private final Deque<Job> due = new ArrayDeque<Job>();
    private final Deque<Job> ready = new ArrayDeque<Job>();
    private volatile int best = Integer.MAX_VALUE;
    private StepArrival last;
    private int picks;
    private long worked;
    private long waded;
    private int turns;
    private int active;
    private int narrowing;
    private int straying;
    private long strayed;
    private long gained;
    private int renewed;
    private long fresh;
    private final List<StepArrival> aside = new ArrayList<StepArrival>();
    private final Deque<StepArrival> soaked = new ArrayDeque<StepArrival>();
    final StepRoom room;

    StepBoard(RouteEngine.Task task, RouteEngine.Found found, StepLand map, WayOut out, int levels, int workers) {
        this.task = task;
        this.found = found;
        this.map = map;
        this.levels = levels;
        this.workers = workers;
        this.room = new StepRoom(workers);
        this.worlds = new StepWorlds(task);
        this.steps = new StepMap(map, task.goal.region());
        this.ground = new StepGround(map, false);
        this.windows = new StepWindows(this);
        this.wild = new StepWild(this);
        this.start = new StepArrival(map.start, task.origin());
        put(start);
        if (out != null) {
            put(new StepArrival(start, map.start, out.player, out.keys(new int[0]), out.yaws(new float[0])));
        }
    }

    int best() {
        return best;
    }

    synchronized StepArrival soaked() {
        return soaked.poll();
    }

    synchronized int renewed() {
        return Math.min(MOST_RENEWED, renewed);
    }

    synchronized Job next() {
        while (!task.over()) {
            boolean full = active > 0 && active >= Math.min(task.hands(), room.crew());
            Job job = full ? null : chosen();
            if (job != null) {
                active++;
                job.began = StepClock.nanos();
                if (job.window != null) {
                    narrowing++;
                } else if (job.wild()) {
                    return strays(job);
                } else if (job.drifts()) {
                    job.from.drifting = true;
                } else {
                    job.from.busy.add(slot(job.step));
                    job.from.tried += job.from.levels.getOrDefault(slot(job.step), 0) < StepSearch.QUICK ? 0 : 1;
                }
                return job;
            }
            if (!full && active == narrowing + straying && (active == straying || renewed < MOST_RENEWED)) {
                if (best < Integer.MAX_VALUE && renewed >= MOST_RENEWED && strayed - gained >= WILD_QUIET) {
                    notifyAll();
                    return null;
                }
                renew();
            }
            if (!full) {
                active++;
                return strays(new Job());
            }
            try {
                wait(LOOK_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    synchronized void done(Job job) {
        active--;
        narrowing -= job.window == null ? 0 : 1;
        long nanos = StepClock.nanos() - job.began;
        if (job.wild()) {
            straying--;
            strayed += nanos;
            notifyAll();
            return;
        }
        worked += nanos;
        steps.worked(worked);
        waded += job.drifts() && dry(job.from) ? nanos : 0L;
        notifyAll();
    }

    private Job chosen() {
        if (strays()) {
            return new Job();
        }
        boolean narrow = last != null && narrowing * 2 < active + turns++ % 2;
        Job job = narrow ? window() : null;
        job = job == null ? overdue() : job;
        job = job == null ? pick() : job;
        return job == null && !narrow ? window() : job;
    }

    private Job strays(Job job) {
        straying++;
        job.began = StepClock.nanos();
        return job;
    }

    private boolean strays() {
        boolean lost = best == Integer.MAX_VALUE && !map.leads();
        return worked > WILD_AFTER && strayed < (lost ? LOST_SHARE : WILD_SHARE) * worked && (lost || straying * 2 < Math.max(2, workers));
    }

    private Job window() {
        StepWindows.Window window = last == null ? null : windows.pick(last);
        return window == null ? null : new Job(window);
    }

    private void renew() {
        renewed++;
        if (best < Integer.MAX_VALUE) {
            steps.forgets();
        }
        for (StepArrival from : arrivals) {
            from.levels.replaceAll((slot, level) -> level >= levels ? StepSearch.QUICK : level);
        }
    }

    private Job overdue() {
        for (Iterator<Job> all = due.iterator(); all.hasNext(); ) {
            Job job = all.next();
            if (!job.from.busy.contains(slot(job.step))) {
                all.remove();
                int level = job.from.levels.getOrDefault(slot(job.step), 0);
                if (!open(job.step, level)) {
                    continue;
                }
                if (level < FIRST_PART && level >= StepSearch.QUICK) {
                    job.from.levels.put(slot(job.step), 0);
                }
                return job;
            }
        }
        return null;
    }

    private Job pick() {
        while (!ready.isEmpty()) {
            Job job = ready.poll();
            StepArrival from = job.from;
            if (job.drifts() ? !from.drifting : !from.busy.contains(slot(job.step)) && from.levels.getOrDefault(slot(job.step), 0) == job.level) {
                return job;
            }
        }
        if (worked > 2L * fresh) {
            fresh = worked;
            aside.stream().filter(one -> one.tick + steps.sure(one.node) < best && at.get(one.node).stream().noneMatch(known -> known.covers(one))).forEach(this::put);
            aside.clear();
        }
        for (PriorityQueue<Job> most = ranked(); !most.isEmpty(); ) {
            ready.push(most.poll());
        }
        return ready.poll();
    }

    private PriorityQueue<Job> ranked() {
        PriorityQueue<Job> out = new PriorityQueue<Job>(Comparator.comparingDouble((Job job) -> -job.worth));
        double greed = best == Integer.MAX_VALUE ? GREED : 1.0;
        int turn = best == Integer.MAX_VALUE ? ++picks % TURNS : TURNS;
        boolean patient = turn == 0;
        boolean near = turn == 1;
        for (StepArrival from : arrivals) {
            from.sure = (near ? 0 : from.tick) + (StepWebs.near(from, worlds) ? 0.0 : steps.left(from.node) + (patient ? EARLY * from.tick : CROWD * from.crowd + TRIED * from.tried));
        }
        List<StepArrival> order = new ArrayList<StepArrival>(arrivals);
        order.sort(Comparator.comparingDouble(from -> from.sure));
        for (StepArrival from : order) {
            if (from.sure >= least(out)) {
                break;
            }
            if (StepWebs.near(from, worlds) && from.drifts < DRIFTS + renewed && !from.drifting) {
                double ends = beyondWebs(from);
                double worth = from.tick + greed * (ends - from.tick) + AGAIN * from.drifts + CROWD * from.crowd + (dry(from) ? DRY * (1 + from.drifts) + (waded * WADING > worked ? WAITS : 0.0) : 0.0);
                if (ends < best) {
                    offers(out, new Job(from, null, 0, worth));
                }
            }
            if (from.tick + steps.sure(from.node) >= best || !leads(from.node, from.tick) || from.node == map.start && from.player.inWeb) {
                continue;
            }
            for (StepMap.Step step : steps.from(from.node)) {
                int slot = slot(step);
                int level = from.levels.getOrDefault(slot, 0);
                if (step.beside && from.levels.getOrDefault(AIM, 0) < StepSearch.QUICK || !from.leadsTo(step) || !open(step, level) || from.busy.contains(slot) || from.node.bounce > 0.0 && !step.carried(from.player.motionY)) {
                    continue;
                }
                int opens = opens(from, step);
                double there = Math.max(opens, from.tick + caught(from, step) + Math.max(Math.max(step.cost(from.player.motionY, from.expected.getOrDefault(slot, 0)) - (from.runsUp && level <= FRESH || from.crowd == 0 && level < FRESH ? step.paid() : 0.0), step.flies(from.player.motionY)), from.possible.getOrDefault(slot, 0)));
                double ends = steps.ends(step, there);
                double tries = again(from, step, level) + CROWD * from.crowd + TRIED * from.tried;
                double worth = near ? there - from.tick + steps.left(step.to) + tries
                        : patient ? ends + rounds(level) + EARLY * from.tick + (steps.onward(step) ? 0.0 : ASIDE)
                        : there + greed * (ends - there) + tries + LONG * Math.max(0, step.ticks - SHORT);
                if (Math.max(opens, from.tick + Math.max(step.ticks, from.possible.getOrDefault(slot, 0))) + steps.sure(step.to) < best && opens < StepMap.GONE) {
                    offers(out, new Job(from, step, level, worth));
                }
            }
        }
        return out;
    }

    private int caught(StepArrival from, StepMap.Step step) {
        return from.player.inWeb ? from.caught.computeIfAbsent(slot(step), k -> StepWebs.leaves(from, step.to, worlds)) : 0;
    }

    private double least(PriorityQueue<Job> known) {
        return known.size() < workers ? StepMap.NEVER : known.peek().worth;
    }

    private void offers(PriorityQueue<Job> known, Job job) {
        if (job.worth < least(known)) {
            known.add(job);
            if (known.size() > workers) {
                known.poll();
            }
        }
    }

    private boolean dry(StepArrival from) {
        return from.player.onGround && !from.player.inWeb && !worlds.wet(from);
    }

    private int opens(StepArrival from, StepMap.Step step) {
        int out = steps.opens(step, from.tick);
        return out == StepMap.GONE && leads(step.to, from.tick + step.atLeast()) ? from.tick + step.atLeast() : out;
    }

    private boolean leads(StepLand.Node node, double tick) {
        return steps.leads(node, tick) || renewed > 0 && best == Integer.MAX_VALUE && steps.left(node) < StepMap.NEVER;
    }

    private double again(StepArrival from, StepMap.Step step, int level) {
        return level >= FIRST_PART && step.bounce > 0.0 ? rounds(level - 1) : rounds(level) + (level >= StepSearch.QUICK && level < FIRST_PART ? LATER : 0.0);
    }

    private static double rounds(int level) {
        if (level < StepSearch.QUICK) {
            return ROUND * level;
        }
        return AGAIN * (level >= FIRST_PART - 1 ? level - FIRST_PART + 1 : level - StepSearch.QUICK);
    }

    private boolean open(StepMap.Step step, int level) {
        int parts = step.to.stands() || step.to.dips() ? StepGoals.MOST_PARTS + (step.bounce > 0.0 ? 1 : 0) : step.to.swims() ? step.to.sides.length : 1;
        return level < levels || level >= FIRST_PART && level < FIRST_PART + parts;
    }

    private double beyondWebs(StepArrival from) {
        double out = StepMap.UNKNOWN;
        FastPlayer p = from.player;
        if (from.around == null) {
            from.around = map.nodes.stream().filter(node -> node != from.node && Far.of(node.x - p.posX, node.z - p.posZ) < DRIFT_SIDE
                    && node.height < p.posY + DRIFT_ABOVE && node.height > p.posY - DRIFT_BELOW).collect(Collectors.toList());
        }
        for (StepLand.Node node : from.around) {
            if (steps.left(node) < StepMap.NEVER) {
                out = Math.min(out, steps.ends(node, from.tick + DRIFT_TICKS + Far.of(node.x - p.posX, node.z - p.posZ) / DRIFT_SPEED));
            }
        }
        for (StepMap.Step step : steps.from(from.node)) {
            if (step.swims || !step.to.stands()) {
                out = Math.min(out, steps.ends(step, from.tick + step.cost()));
            }
        }
        return out;
    }

    double leastBounce(StepMap.Step step) {
        return step.to.aim || !step.to.slime ? Double.NEGATIVE_INFINITY : Math.max(LEAST_BOUNCE, BOUNCES * step.bounce);
    }

    boolean ends(StepMap.Step step) {
        return step.to.aim && !step.beside;
    }

    int slot(StepMap.Step step) {
        return step.beside ? BESIDE : ends(step) ? AIM : step.to.id;
    }

    synchronized int soonest(StepMap.Step step) {
        int out = Integer.MAX_VALUE;
        for (StepArrival there : ends(step) ? Collections.<StepArrival>emptyList() : at.getOrDefault(step.to, Collections.<StepArrival>emptyList())) {
            if (step.bounce <= 0.0 || there.player.motionY >= step.bounce - StepMap.STRONGER) {
                out = Math.min(out, there.tick);
            }
        }
        return out;
    }

    synchronized StepLand.Node after(StepLand.Node node, int tick) {
        StepLand.Node out = null;
        double least = StepMap.NEVER;
        for (StepMap.Step step : (node.stands() || node.boosts() || node.dips()) && !node.aim ? steps.from(node) : Collections.<StepMap.Step>emptyList()) {
            double ends = steps.ends(step, tick + step.cost());
            if (ends < least) {
                least = ends;
                out = step.to;
            }
        }
        return out;
    }

    synchronized List<FastPlayer> landed(StepArrival via, StepMap.Step step) {
        return at.getOrDefault(step.to, Collections.<StepArrival>emptyList()).stream().filter(known -> known.before == via).map(known -> known.player).collect(Collectors.toList());
    }

    synchronized StepMap.Step step(StepLand.Node from, StepLand.Node to) {
        for (StepMap.Step step : steps.from(from)) {
            if (step.to == to) {
                return step;
            }
        }
        return null;
    }

    synchronized List<StepMap.Step> leading(StepArrival from) {
        List<StepMap.Step> out = new ArrayList<StepMap.Step>();
        for (StepMap.Step step : from.node.aim ? Collections.<StepMap.Step>emptyList() : steps.from(from.node)) {
            if (opens(from, step) < StepMap.GONE) {
                out.add(step);
            }
        }
        out.sort(Comparator.comparingDouble(step -> steps.ends(step, from.tick + step.cost())));
        return out;
    }

    synchronized List<StepMap.Step> leading(StepLand.Node pool) {
        List<StepMap.Step> out = new ArrayList<StepMap.Step>(steps.from(pool));
        out.sort(Comparator.comparingDouble(step -> step.cost() + steps.left(step.to)));
        return out;
    }

    synchronized void wantsParts(StepArrival from, StepMap.Step step) {
        if (from.asked == null || soonest(step) < Integer.MAX_VALUE) {
            return;
        }
        Job job = new Job(from.askedFrom, from.asked);
        int slot = slot(job.step);
        if (job.from.levels.getOrDefault(slot, 0) < FIRST_PART && !job.from.busy.contains(slot)) {
            job.from.levels.put(slot, FIRST_PART);
        }
        int level = job.from.levels.getOrDefault(slot, 0);
        if (level >= FIRST_PART && open(job.step, level) && due.stream().noneMatch(known -> known.from == job.from && known.step == job.step)) {
            due.add(job);
        }
    }

    synchronized void owes(StepArrival from, StepMap.Step step) {
        owed.add(new Owed(new Job(from, step)));
    }

    synchronized int latest(StepLand.Node node) {
        return steps.latest(node);
    }

    synchronized void drifted(StepArrival from) {
        from.drifts++;
        from.drifting = false;
        notifyAll();
    }

    boolean plays(StepArrival from, int[] keys, float[] yaws) {
        FastPlayer p = worlds.plays(from, keys, yaws);
        StepLand.Node node = ground.under(p, worlds.at(from.tick + keys.length - 1));
        StepArrival next = node == null ? null : new StepArrival(from, node, p, keys, yaws);
        return next != null && (node != from.node || node.stands() && (!from.near(p) || worlds.wet(from) && !worlds.wet(next))) && takes(next);
    }

    synchronized boolean takes(StepArrival next) {
        if (next.node.aim && worlds.lands(next.before, next.keys, next.yaws, task.goal) != null) {
            return finishes(next);
        }
        if (!leads(next.node, next.tick) || next.tick + steps.sure(next.node) >= best) {
            return false;
        }
        List<StepArrival> there = at.getOrDefault(next.node, Collections.<StepArrival>emptyList());
        for (StepArrival known : there) {
            if (known.covers(next)) {
                return false;
            }
            if (!next.further && next.toward == null && known.toward == null && next.tick > known.tick + LATEST && known.near(next.player) && worlds.wet(known) == worlds.wet(next) && next.player.motionY < known.player.motionY + StepMap.STRONGER && pace(next) < pace(known) + FASTER) {
                aside.add(next);
                return false;
            }
        }
        put(next);
        learns(next);
        notifyAll();
        return true;
    }

    private void learns(StepArrival next) {
        for (StepMap.Step step : next.before == null ? Collections.<StepMap.Step>emptyList() : steps.from(next.before.node)) {
            if (step.to == next.node && !step.beside && (step.bounce <= 0.0 || next.player.motionY >= step.bounce - StepMap.STRONGER)) {
                step.lands(next.tick - next.before.tick);
            }
        }
    }

    private static double pace(StepArrival at) {
        return Math.hypot(at.player.motionX, at.player.motionZ);
    }

    private void put(StepArrival next) {
        List<StepArrival> there = at.computeIfAbsent(next.node, k -> new ArrayList<StepArrival>());
        for (StepArrival known : there) {
            if (known.toward == null && next.toward == null && known.near(next.player)) {
                boolean weaker = next.node.slime && known.player.motionY < next.player.motionY - StepMap.STRONGER;
                (weaker || known.tick > next.tick ? known : next).crowd++;
            }
        }
        fresh = there.isEmpty() ? worked : fresh;
        there.add(next);
        arrivals.add(next);
        wild.starts(next);
        if (next.node.dips()) {
            soaked.add(next);
        }
        for (Iterator<Owed> all = owed.iterator(); all.hasNext(); ) {
            Owed one = all.next();
            if (one.sooner(next)) {
                due.add(one.job);
                all.remove();
            }
        }
    }

    synchronized List<StepArrival> arrivals() {
        return new ArrayList<StepArrival>(arrivals);
    }

    synchronized StepArrival last() {
        return last;
    }

    synchronized boolean ends(StepArrival from, int[] keys, float[] yaws) {
        return finishes(new StepArrival(from, map.aims.get(0), worlds.plays(from, keys, yaws), keys, yaws));
    }

    synchronized void joins(StepLand.Node from, StepLand.Node to, int ticks) {
        if (best < Integer.MAX_VALUE || steps.left(to) < StepMap.NEVER) {
            return;
        }
        map.joins(from, to, ticks, task::over);
        quirks.put(to, from);
        steps = new StepMap(map, task.goal.region());
        ground = new StepGround(map, false);
        ready.clear();
        for (StepArrival known : arrivals) {
            known.levels.remove(AIM);
            known.levels.remove(BESIDE);
        }
    }

    synchronized void shows(StepSight sight) {
        for (Map.Entry<StepLand.Node, List<StepArrival>> there : at.entrySet()) {
            StepArrival first = Collections.min(there.getValue(), Comparator.comparingInt((StepArrival known) -> known.tick));
            sight.reaches(first, steps.left(first.node), first.before != null && quirks.get(first.node) == first.before.node);
            for (StepMap.Step step : steps.known(first.node)) {
                if (!at.containsKey(step.to)) {
                    sight.misses(first, step, steps.left(step.to));
                }
            }
        }
        for (StepArrival from : arrivals) {
            for (StepMap.Step step : from.busy.isEmpty() ? Collections.<StepMap.Step>emptyList() : steps.known(from.node)) {
                if (from.busy.contains(slot(step))) {
                    sight.tries(from, step);
                }
            }
        }
    }

    private boolean finishes(StepArrival last) {
        if (last.tick >= best || !found.take(last.allKeys(), last.allYaws())) {
            return false;
        }
        best = last.tick;
        gained = strayed;
        renewed = 0;
        fresh = worked;
        ready.clear();
        this.last = last;
        wild.ends(last);
        return true;
    }

    synchronized void seeds(StepArrival next, boolean ends) {
        StepMap.Step step = steps.into(next.before.node, next.node, !ends);
        if (step != null) {
            step.lands(next.keys.length);
        }
        if (ends) {
            best = next.tick;
            last = next;
        } else {
            put(next);
        }
        steps.respread();
    }
}
