package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanMedium;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

final class StepBoard {

    static final int FIRST_PART = 100;
    static final int DONE = 199;
    private static final int AIM = -1;
    private static final int BESIDE = -2;
    private static final double GREED = 1.3;
    private static final double AGAIN = 6.0;
    private static final double ROUND = 2.0;
    private static final double LATER = 6.0;
    private static final int NEAR = 45;
    private static final double CROWD = 1.5;
    private static final double TRIED = 1.5;
    private static final double LONG = 0.3;
    private static final int SHORT = 12;
    private static final int PATIENT = 3;
    private static final double EARLY = 0.05;
    private static final double SURELY = 0.8;
    private static final int LATEST = 6;
    private static final int DRIFTS = 2;
    private static final int MOST_RENEWED = 4;
    private static final double DRIFT_SIDE = 10.0;
    private static final double DRIFT_ABOVE = 1.3;
    private static final double DRIFT_BELOW = 12.0;
    private static final double DRIFT_SPEED = 0.25;
    private static final double DRIFT_TICKS = 10.0;
    private static final double LEAST_BOUNCE = 0.1;
    private static final double BOUNCES = 0.6;
    private static final long LOOK_MILLIS = 100L;

    static final class Job {
        final StepArrival from;
        final StepMap.Step step;
        final StepWindows.Window window;

        private Job(StepArrival from, StepMap.Step step) {
            this.from = from;
            this.step = step;
            this.window = null;
        }

        private Job(StepWindows.Window window) {
            this.from = null;
            this.step = null;
            this.window = window;
        }

        boolean drifts() {
            return step == null && window == null;
        }
    }

    private final class Owed {
        private final Job job;
        private final List<StepArrival> over;

        private Owed(Job job, List<StepArrival> over) {
            this.job = job;
            this.over = over;
        }

        private boolean sooner(StepArrival next) {
            return over.stream().anyMatch(known -> known.node == next.node && next.tick < known.tick && next.player.onGround && !worlds.wet(next));
        }
    }

    final RouteEngine.Task task;
    final RouteChainMap map;
    final StepMap steps;
    final StepGround ground;
    final StepWorlds worlds;
    final StepWindows windows;
    final StepArrival start;
    private final RouteEngine.Found found;
    private final int levels;
    final int workers;
    private final List<StepArrival> arrivals = new ArrayList<StepArrival>();
    private final Map<RouteChainMap.Node, List<StepArrival>> at = new HashMap<RouteChainMap.Node, List<StepArrival>>();
    private final List<Owed> owed = new ArrayList<Owed>();
    private final Deque<Job> due = new ArrayDeque<Job>();
    private volatile int best = Integer.MAX_VALUE;
    private StepArrival last;
    private int picks;
    private int turns;
    private int active;
    private int narrowing;
    private int renewed;
    final StepRoom room;

    StepBoard(RouteEngine.Task task, RouteEngine.Found found, RouteChainMap map, PlanMedium.Way out, int levels, int workers) {
        this.task = task;
        this.found = found;
        this.map = map;
        this.levels = levels;
        this.workers = workers;
        this.room = new StepRoom(workers);
        this.worlds = new StepWorlds(task);
        this.steps = new StepMap(map, task.goal.region());
        this.ground = new StepGround(task.world, map);
        this.windows = new StepWindows(this);
        this.start = new StepArrival(map.start, task.origin());
        put(start);
        if (out != null) {
            put(new StepArrival(start, map.start, out.player, out.keys(new int[0]), out.yaws(new float[0])));
        }
    }

    int best() {
        return best;
    }

    synchronized int renewed() {
        return Math.min(MOST_RENEWED, renewed);
    }

    synchronized Job next() {
        while (!task.over()) {
            boolean full = active > 0 && active >= room.crew();
            Job job = full ? null : chosen();
            if (job != null) {
                active++;
                if (job.window != null) {
                    narrowing++;
                } else if (job.drifts()) {
                    job.from.drifting = true;
                } else {
                    job.from.busy.add(slot(job.step));
                    job.from.tried += job.from.levels.getOrDefault(slot(job.step), 0) < StepSearch.QUICK ? 0 : 1;
                }
                return job;
            }
            if (active == 0) {
                if (best < Integer.MAX_VALUE && renewed >= MOST_RENEWED) {
                    notifyAll();
                    return null;
                }
                renew();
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
        notifyAll();
    }

    private Job chosen() {
        boolean narrow = last != null && narrowing * 2 < active + turns++ % 2;
        Job job = narrow ? window() : null;
        job = job == null ? overdue() : job;
        job = job == null ? pick() : job;
        return job == null && !narrow ? window() : job;
    }

    private Job window() {
        StepWindows.Window window = last == null ? null : windows.pick(last);
        return window == null ? null : new Job(window);
    }

    private void renew() {
        renewed++;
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
        Job out = null;
        double least = StepMap.NEVER;
        double greed = best == Integer.MAX_VALUE ? GREED : 1.0;
        boolean patient = best == Integer.MAX_VALUE && ++picks % PATIENT == 0;
        for (StepArrival from : arrivals) {
            boolean webs = StepWebs.near(from, worlds);
            if (webs && from.drifts < DRIFTS + renewed && !from.drifting) {
                double ends = beyondWebs(from);
                double worth = from.tick + greed * (ends - from.tick) + AGAIN * from.drifts + CROWD * from.crowd;
                if (ends < best && worth < least) {
                    least = worth;
                    out = new Job(from, null);
                }
            }
            if (from.tick + steps.left(from.node) * SURELY >= best || !leads(from.node, from.tick) || from.node == map.start && from.player.inWeb) {
                continue;
            }
            for (StepMap.Step step : steps.from(from.node)) {
                int level = from.levels.getOrDefault(slot(step), 0);
                if (step.beside && from.levels.getOrDefault(AIM, 0) < StepSearch.QUICK || !from.leadsTo(step) || !open(step, level) || from.busy.contains(slot(step)) || from.node.bounce > 0.0 && !step.carried(from.player.motionY)) {
                    continue;
                }
                double there = from.tick + step.cost(from.player.motionY);
                double ends = steps.ends(step, there);
                double worth = patient ? ends + rounds(level) + EARLY * from.tick : there + greed * (ends - there) + again(from, step, level) + CROWD * from.crowd
                        + TRIED * from.tried + LONG * Math.max(0, step.ticks - SHORT);
                if (ends < best && worth < least && leads(step.to, from.tick + step.atLeast())) {
                    least = worth;
                    out = new Job(from, step);
                }
            }
        }
        return out;
    }

    private boolean leads(RouteChainMap.Node node, double tick) {
        return steps.leads(node, tick) || renewed > 0 && best == Integer.MAX_VALUE && steps.left(node) < StepMap.NEVER;
    }

    boolean begins(StepArrival from) {
        FastPlayer p = from.player;
        boolean aloft = from.node == map.start && !p.onGround && !StepWorlds.climbs(p, worlds.at(from.tick));
        return (p.onGround || aloft) && !worlds.wet(from) && (from.node.stands() || from.node == map.start);
    }

    boolean quick(StepArrival from, StepMap.Step step) {
        if (step.swims || step.ticks > NEAR || !step.to.stands() && map.map.ladders[step.to.ladder].wet()) {
            return false;
        }
        PlanLadder own = holding(from);
        return own == null ? begins(from) : step.to.stands() || map.map.ladders[step.to.ladder] != own;
    }

    PlanLadder holding(StepArrival from) {
        if (from.hangs == null) {
            FastPlayer p = from.player;
            int x = (int) Math.floor(p.posX);
            int z = (int) Math.floor(p.posZ);
            double y = Math.floor(p.posY);
            if (!p.onGround && !worlds.wet(from) && StepWorlds.climbs(p, worlds.at(from.tick))) {
                from.holds = Arrays.stream(map.map.ladders).filter(ladder -> ladder.x == x && ladder.z == z && y >= ladder.low && y <= ladder.high && !ladder.wet()).findFirst().orElse(null);
            }
            from.hangs = from.holds != null;
        }
        return from.holds;
    }

    private double again(StepArrival from, StepMap.Step step, int level) {
        return rounds(level) + (level >= StepSearch.QUICK && level < FIRST_PART && quick(from, step) ? LATER : 0.0);
    }

    private static double rounds(int level) {
        if (level < StepSearch.QUICK) {
            return ROUND * level;
        }
        return AGAIN * (level >= FIRST_PART ? level - FIRST_PART + 1 : level - StepSearch.QUICK);
    }

    private boolean open(StepMap.Step step, int level) {
        int parts = step.to.stands() ? StepGoals.HALVES : StepTrial.SPOTS.length;
        return level < levels || level >= FIRST_PART && level < FIRST_PART + parts;
    }

    private double beyondWebs(StepArrival from) {
        double out = StepMap.UNKNOWN;
        FastPlayer p = from.player;
        for (RouteChainMap.Node node : map.nodes) {
            double off = Math.hypot(node.x - p.posX, node.z - p.posZ);
            if (node != from.node && steps.left(node) < StepMap.NEVER && off < DRIFT_SIDE && node.height < p.posY + DRIFT_ABOVE && node.height > p.posY - DRIFT_BELOW) {
                out = Math.min(out, steps.ends(node, from.tick + DRIFT_TICKS + off / DRIFT_SPEED));
            }
        }
        for (StepMap.Step step : steps.from(from.node)) {
            if (step.swims || !step.to.stands()) {
                out = Math.min(out, steps.ends(step, from.tick + step.cost()));
            }
        }
        return out;
    }

    boolean bouncesEnough(StepMap.Step step, FastPlayer landed) {
        return map.aims.contains(step.to) || !map.map.surfaces[step.to.surface].bouncy || landed.motionY >= Math.max(LEAST_BOUNCE, BOUNCES * step.bounce);
    }

    boolean ends(StepMap.Step step) {
        return map.aims.contains(step.to) && !step.beside;
    }

    int slot(StepMap.Step step) {
        return step.beside ? BESIDE : ends(step) ? AIM : step.to.id;
    }

    synchronized int soonest(StepMap.Step step) {
        int out = Integer.MAX_VALUE;
        for (StepArrival there : ends(step) ? Collections.<StepArrival>emptyList() : at.getOrDefault(step.to, Collections.<StepArrival>emptyList())) {
            out = Math.min(out, there.tick);
        }
        return out;
    }

    synchronized StepArrival sooner(StepArrival than) {
        StepArrival out = than;
        for (StepArrival there : at.getOrDefault(than.node, Collections.<StepArrival>emptyList())) {
            out = there.tick < out.tick && there.player.onGround == than.player.onGround && !worlds.wet(there) ? there : out;
        }
        return out;
    }

    synchronized RouteChainMap.Node after(RouteChainMap.Node node, int tick) {
        RouteChainMap.Node out = null;
        double least = StepMap.NEVER;
        for (StepMap.Step step : node.stands() && !map.aims.contains(node) ? steps.from(node) : Collections.<StepMap.Step>emptyList()) {
            double ends = steps.ends(step, tick + step.cost());
            if (ends < least) {
                least = ends;
                out = step.to;
            }
        }
        return out;
    }

    synchronized StepMap.Step step(RouteChainMap.Node from, RouteChainMap.Node to) {
        for (StepMap.Step step : steps.from(from)) {
            if (step.to == to) {
                return step;
            }
        }
        return null;
    }

    synchronized List<StepMap.Step> leading(StepArrival from) {
        List<StepMap.Step> out = new ArrayList<StepMap.Step>();
        for (StepMap.Step step : map.aims.contains(from.node) ? Collections.<StepMap.Step>emptyList() : steps.from(from.node)) {
            if (leads(step.to, from.tick + step.atLeast())) {
                out.add(step);
            }
        }
        out.sort(Comparator.comparingDouble(step -> steps.ends(step, from.tick + step.cost())));
        return out;
    }

    synchronized void wantsParts(StepArrival from, StepMap.Step step) {
        if (from.asked == null || soonest(step) < Integer.MAX_VALUE) {
            return;
        }
        Job job = new Job(from.askedFrom, from.asked);
        int slot = slot(job.step);
        if (job.from.known.containsKey(slot) && job.from.levels.getOrDefault(slot, 0) < FIRST_PART && !job.from.busy.contains(slot)) {
            job.from.levels.put(slot, FIRST_PART);
        }
        int level = job.from.levels.getOrDefault(slot, 0);
        if (level >= FIRST_PART && open(job.step, level) && due.stream().noneMatch(known -> known.from == job.from && known.step == job.step)) {
            due.add(job);
        }
    }

    synchronized void owes(StepArrival from, StepMap.Step step, List<StepArrival> over) {
        owed.add(new Owed(new Job(from, step), over));
    }

    synchronized int latest(RouteChainMap.Node node) {
        return steps.latest(node);
    }

    synchronized int latest(RouteChainMap.Node node, int soonest) {
        return steps.latest(node, soonest);
    }

    synchronized void drifted(StepArrival from) {
        from.drifts++;
        from.drifting = false;
        notifyAll();
    }

    boolean plays(StepArrival from, int[] keys, float[] yaws) {
        FastPlayer p = worlds.plays(from, keys, yaws);
        RouteChainMap.Node node = ground.under(p, worlds.at(from.tick + keys.length - 1));
        StepArrival next = node == null ? null : new StepArrival(from, node, p, keys, yaws);
        return next != null && (node != from.node || node.stands() && (!from.near(p) || worlds.wet(from) && !worlds.wet(next))) && takes(next);
    }

    synchronized boolean takes(StepArrival next) {
        if (map.aims.contains(next.node) && worlds.lands(next.before, next.keys, next.yaws, task.goal) != null) {
            return finishes(next);
        }
        if (!leads(next.node, next.tick) || steps.ends(next.node, next.tick) >= best) {
            return false;
        }
        List<StepArrival> there = at.getOrDefault(next.node, Collections.<StepArrival>emptyList());
        for (StepArrival known : there) {
            if (known.covers(next) || next.toward == null && known.toward == null && next.tick > known.tick + LATEST && known.near(next.player) && worlds.wet(known) == worlds.wet(next) && next.player.motionY < known.player.motionY + StepMap.STRONGER) {
                return false;
            }
        }
        put(next);
        notifyAll();
        return true;
    }

    private void put(StepArrival next) {
        List<StepArrival> there = at.computeIfAbsent(next.node, k -> new ArrayList<StepArrival>());
        next.crowd = next.toward != null ? 0 : (int) there.stream().filter(known -> known.toward == null && known.near(next.player)).count();
        there.add(next);
        arrivals.add(next);
        for (Iterator<Owed> all = owed.iterator(); all.hasNext(); ) {
            Owed one = all.next();
            if (one.sooner(next)) {
                due.add(one.job);
                all.remove();
            }
        }
    }

    private boolean finishes(StepArrival last) {
        if (last.tick >= best || !found.take(last.allKeys(), last.allYaws())) {
            return false;
        }
        best = last.tick;
        this.last = last;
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
