package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.far.RouteSteps;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.route.near.RouteSolo;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

public final class PressSearch implements RoutePresser {

    private static final class Job {
        final PressWay at;
        final PressedBlocks press;
        final List<Target> then;
        final Target to;
        final double rank;
        final int turn;

        Job(PressWay at, PressedBlocks press, List<Target> then, Target to, double rank, int turn) {
            this.at = at;
            this.press = press;
            this.then = then;
            this.to = to;
            this.rank = rank;
            this.turn = turn;
        }

        Job later(double more, int turn) {
            return new Job(at, press, then, to, rank + more, turn);
        }
    }

    private static final class Target {
        final RouteGoal goal;
        final Object spot;

        Target(RouteGoal goal, Object spot) {
            this.goal = goal;
            this.spot = spot;
        }
    }

    private static final int MOST_TICKS = 110;
    private static final int MOST_PRESSES = 6;
    private static final int MOST_EACH = 10;
    private static final int AROUND = 16;
    private static final int HANDS = 4;
    private static final double PER_BLOCK = 4.0;
    private static final double PER_BLOCK_UP = 8.0;
    private static final double PER_PRESS = 2.0;
    private static final double PER_START = 3.0;
    private static final double LATER = 12.0;
    private static final double SIDE = 0.2999;
    private static final int AGAIN = 8;
    private static final int SLACK = 2;
    private static final int TURNS = 5;
    private static final int SHORT_TURNS = 3;
    private static final int PLACES = 3;
    private static final double APART = 1.0e-3;
    private static final BooleanSupplier NEVER = () -> false;
    private static final long AGAIN_NANOS = 200_000_000L;
    private static final long FIRST_NANOS = 300_000_000L;
    private static final long MOST_NANOS = 60_000_000_000L;
    private static final long LEAST_MORE_NANOS = 6_000_000_000L;

    private final PriorityQueue<Job> open = new PriorityQueue<Job>((a, b) -> Double.compare(a.rank, b.rank));
    private final Map<Object, Integer> reached = new HashMap<Object, Integer>();
    private final long began = System.nanoTime();
    private RouteEngine.Task task;
    private Target end;
    private AABB region;
    private float pitch;
    private boolean goesOn;
    private Found found;
    private int busy;
    private PressWay best;
    private volatile long gainedAt;
    private RuntimeException failure;

    @Override
    public boolean search(RouteEngine.Task task, float pitch, boolean goesOn, Found found) {
        this.task = task;
        this.goesOn = goesOn;
        this.pitch = pitch;
        this.found = found;
        end = new Target(task.goal, null);
        region = GoalArea.closed(task.goal.region(), task.origin());
        FastWorld[] plain = new FastWorld[MOST_TICKS + 1];
        for (int i = 0; i < plain.length; i++) {
            plain[i] = task.worlds == null ? task.world : task.worlds[Math.min(i, task.worlds.length - 1)];
        }
        expand(new PressWay(task.origin(), plain));
        if (open.isEmpty()) {
            return false;
        }
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 1; i < task.threads; i++) {
            crew.add(task.beside(this::work));
        }
        work();
        for (Thread t : crew) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (failure != null) {
            throw failure;
        }
        if (best != null) {
            PressCalm.calm(task.until(() -> task.bestTicks() > 0 && task.bestTicks() < best.keys.length), plain, best, way -> found.take(way.pressed(pitch, goesOn)));
        }
        return true;
    }

    private boolean over() {
        long now = System.nanoTime();
        long gained = gainedAt;
        return task.over() || gained == 0L && task.bestTicks() > 0 && now - began > MOST_NANOS || gained != 0L && now - gained > Math.max(LEAST_MORE_NANOS, gained - began);
    }

    private synchronized int limit() {
        int other = task.bestTicks();
        int own = best == null ? MOST_TICKS : best.keys.length;
        return other > 0 ? Math.min(own, other) : own;
    }

    private void expand(PressWay at) {
        List<PressedBlocks> presses = buttons(at.worlds[0], at.player);
        List<Job> more = new ArrayList<Job>();
        for (PressedBlocks press : presses.subList(0, Math.min(MOST_EACH, presses.size()))) {
            if (at.holds(press.button)) {
                continue;
            }
            double from = at.keys.length + press.after + PER_PRESS * at.presses() + (press.byHand() ? LATER : 0.0);
            FastWorld moved = press.opened(at.worlds[0]);
            List<Target> all = new ArrayList<Target>(Arrays.asList(end));
            for (int[] hatch : press.hatches) {
                BlockKind k = moved.at(hatch[0], hatch[1], hatch[2]);
                if (k.boxCount == 1 && at.presses() + 1 < MOST_PRESSES) {
                    Target onto = new Target(top(hatch, k.boxes, null), Arrays.asList(hatch[0], hatch[1], hatch[2], k.meta, states(moved, presses)));
                    if (!inside(onto.goal.region())) {
                        all.add(onto);
                    }
                }
            }
            tries(at, press, all, from, more);
            for (int[] hatch : press.hatches) {
                BlockKind closed = at.worlds[0].at(hatch[0], hatch[1], hatch[2]);
                double[] b = closed.boxes;
                double[] seen = closed.boxCount != 1 ? null : PressLook.seenFrom(at.worlds[0], at.player, press.button, hatch[0] + b[0] - SIDE, hatch[0] + b[3] + SIDE,
                        hatch[1] + b[4], hatch[2] + b[2] - SIDE, hatch[2] + b[5] + SIDE);
                if (seen != null && !inside(top(hatch, b, seen).region())) {
                    more.add(new Job(at, press, all, new Target(top(hatch, b, seen), null), from + over(at.player, hatch[0] + 0.5, hatch[1] + b[4], hatch[2] + 0.5, end), 0));
                }
            }
        }
        add(more);
    }

    private boolean inside(AABB r) {
        return r.max.y >= region.min.y && r.min.y <= region.max.y && r.max.x >= region.min.x && r.min.x <= region.max.x && r.max.z >= region.min.z && r.min.z <= region.max.z;
    }

    private void tries(PressWay at, PressedBlocks press, List<Target> targets, double from, List<Job> more) {
        List<PressWay> starts = new ArrayList<PressWay>();
        for (PressLook.Start start : PressLook.atOnce(at.worlds, press, at.player)) {
            starts.add(at.press(press, start.click, start.keys, start.yaws));
        }
        for (Target to : targets) {
            more.add(new Job(at, press, null, to, from + over(at.player, press, to), 0));
            starts.sort((a, b) -> Double.compare(a.keys.length + over(a.player, press, to), b.keys.length + over(b.player, press, to)));
            for (int i = 0; i < starts.size(); i++) {
                PressWay start = starts.get(i);
                more.add(new Job(start, null, null, to, from + 1.0 + start.keys.length - at.keys.length + PER_START * i + over(start.player, press, to), 0));
            }
        }
    }

    private double over(FastPlayer p, PressedBlocks press, Target to) {
        double least = Double.POSITIVE_INFINITY;
        for (int[] hatch : press.hatches) {
            least = Math.min(least, over(p, hatch[0] + 0.5, hatch[1], hatch[2] + 0.5, to));
        }
        return least;
    }

    private synchronized void add(List<Job> more) {
        open.addAll(more);
        notifyAll();
    }

    private double over(FastPlayer p, double x, double y, double z, Target to) {
        AABB r = to.goal.region();
        double first = apart(x - p.posX, y - p.posY, z - p.posZ);
        return to == end ? first + ahead(x, y, z) : first + apart((r.min.x + r.max.x) / 2.0 - x, r.max.y - y, (r.min.z + r.max.z) / 2.0 - z)
                + ahead((r.min.x + r.max.x) / 2.0, r.max.y, (r.min.z + r.max.z) / 2.0);
    }

    private double ahead(double x, double y, double z) {
        return apart(Math.max(0.0, Math.max(region.min.x - x, x - region.max.x)), Math.max(region.min.y - y, Math.min(0.0, region.max.y - y)),
                Math.max(0.0, Math.max(region.min.z - z, z - region.max.z)));
    }

    private static double apart(double x, double up, double z) {
        return PER_BLOCK * Math.hypot(x, z) + (up > 0.0 ? PER_BLOCK_UP * up : -PER_BLOCK * up);
    }

    private static ConstraintGoal top(int[] at, double[] box, double[] seen) {
        double[] on = seen != null ? seen : new double[]{at[0] + box[0] - SIDE, at[0] + box[3] + SIDE, at[2] + box[2] - SIDE, at[2] + box[5] + SIDE};
        return new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, on[0], on[1], true, true),
                Constraint.range(Constraint.Field.Z, on[2], on[3], true, true), Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, at[1] + box[4])), at[1] + box[4]);
    }

    private static List<Integer> states(FastWorld world, List<PressedBlocks> all) {
        List<Integer> out = new ArrayList<Integer>();
        for (PressedBlocks press : all) {
            for (int[] at : press.hatches) {
                out.addAll(Arrays.asList(at[0], at[1], at[2], world.at(at[0], at[1], at[2]).meta));
            }
        }
        return out;
    }

    private List<PressedBlocks> buttons(FastWorld world, FastPlayer from) {
        int[] low = {floor(Math.min(from.posX, region.min.x)), floor(Math.min(from.posY, region.min.y)), floor(Math.min(from.posZ, region.min.z))};
        int[] high = {floor(Math.max(from.posX, region.max.x)), floor(Math.max(from.posY, region.max.y)), floor(Math.max(from.posZ, region.max.z))};
        for (int i = 0; i < 3; i++) {
            low[i] -= AROUND;
            high[i] += AROUND;
        }
        List<PressedBlocks> out = PressedBlocks.findSwitches(world, low, high);
        out.addAll(PressedBlocks.findReleases(world, low, high));
        List<PressedBlocks> hands = PressedBlocks.findByHand(world, low, high);
        hands.sort((a, b) -> Double.compare(detour(a, from), detour(b, from)));
        out.addAll(hands.subList(0, Math.min(HANDS, hands.size())));
        return out;
    }

    private double detour(PressedBlocks press, FastPlayer from) {
        return over(from, press.button[0] + 0.5, press.button[1] + 0.5, press.button[2] + 0.5, end);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private synchronized Job next() throws InterruptedException {
        while (failure == null && !over()) {
            Job job = open.poll();
            if (job == null && busy == 0) {
                return null;
            }
            if (job == null) {
                wait(20L);
            } else if (job.at.keys.length + 1 < limit() && !known(job.to, job.at.keys.length)) {
                busy++;
                return job;
            }
        }
        return null;
    }

    private synchronized boolean known(Target to, int ticks) {
        Integer known = to.spot == null ? null : reached.get(to.spot);
        return known != null && known <= ticks;
    }

    private void work() {
        try {
            for (Job job = next(); job != null; job = next()) {
                try {
                    long until = System.nanoTime() + (FIRST_NANOS << 2 * job.turn);
                    boolean landed = run(job, until);
                    if (!landed && System.nanoTime() >= until && job.turn + 1 < TURNS) {
                        add(Arrays.asList(job.later(LATER, job.turn + 1)));
                    }
                } finally {
                    synchronized (this) {
                        busy--;
                        notifyAll();
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            synchronized (this) {
                failure = e;
                notifyAll();
            }
        }
    }

    private boolean run(Job job, long until) {
        PressWay at = job.at;
        if (job.press == null) {
            return search(job.turn, job.to.goal, at.worlds, at, MOST_TICKS, until, NEVER, (keys, yaws) -> landed(job.to, at.walk(keys, yaws)));
        }
        if (job.then != null) {
            List<PressWay> places = new ArrayList<PressWay>();
            search(job.turn, job.to.goal, at.worlds, at, MOST_TICKS, until, () -> places.size() >= PLACES, (keys, yaws) -> stands(job, places, at.walk(keys, yaws)));
            return !places.isEmpty();
        }
        FastWorld[] opened = job.press.openFrom(at.worlds, 1);
        return search(job.turn, job.to.goal, opened, at, MOST_TICKS, until, NEVER, (keys, yaws) -> along(job, opened, keys, yaws));
    }

    private boolean search(int turn, RouteGoal to, FastWorld[] worlds, PressWay at, int most, long until, BooleanSupplier enough,
                           RouteEngine.Found found) {
        RouteEngine.Task leg = task.to(to, worlds, at.player, () -> Math.max(1, Math.min(limit() - at.keys.length, most)), () -> over() || enough.getAsBoolean() || System.nanoTime() >= until);
        return (turn < SHORT_TURNS ? new RouteSolo() : new RouteSteps()).search(leg, found);
    }

    private boolean stands(Job job, List<PressWay> places, PressWay place) {
        for (PressWay o : places) {
            FastPlayer p = place.player;
            FastPlayer q = o.player;
            if (place.keys.length > o.keys.length + 1 || place.keys.length == o.keys.length && Math.abs(p.posX - q.posX) + Math.abs(p.posZ - q.posZ)
                    + Math.abs(p.motionX - q.motionX) + Math.abs(p.motionZ - q.motionZ) < APART) {
                return false;
            }
        }
        places.add(place);
        List<Job> more = new ArrayList<Job>();
        tries(place, job.press, job.then, place.keys.length + job.press.after + PER_PRESS * place.presses(), more);
        add(more);
        return false;
    }

    private boolean along(Job job, FastWorld[] opened, int[] keys, float[] yaws) {
        PressWay at = job.at;
        boolean[] landed = new boolean[1];
        List<PressLook.Start> starts = PressLook.along(at.worlds, opened, job.press, at.player, keys, yaws);
        for (PressLook.Start start : starts.subList(0, Math.min(AGAIN, starts.size()))) {
            PressWay next = at.press(job.press, start.click, start.keys, start.yaws);
            int from = start.click + 1;
            PressWay same = next.walk(Arrays.copyOfRange(keys, from, keys.length), Arrays.copyOfRange(yaws, from, keys.length));
            if (GoalReach.of(job.to.goal).reached(same.player)) {
                landed[0] |= landed(job.to, same);
                break;
            }
            long until = System.nanoTime() + AGAIN_NANOS;
            search(0, job.to.goal, next.worlds, next, keys.length + SLACK + 1 - from, until, NEVER, (k, y) -> landed[0] |= landed(job.to, next.walk(k, y)));
        }
        return landed[0];
    }

    private boolean landed(Target to, PressWay way) {
        synchronized (this) {
            if (way.keys.length >= limit() || known(to, way.keys.length)) {
                return false;
            }
            if (to != end) {
                reached.put(to.spot, way.keys.length);
            } else if (found.take(way.pressed(pitch, goesOn))) {
                best = way;
                gainedAt = System.nanoTime();
                return true;
            } else {
                return false;
            }
        }
        if (!GoalReach.of(end.goal).reached(way.player) || !landed(end, way)) {
            add(Arrays.asList(new Job(way, null, null, end, way.keys.length + PER_PRESS * way.presses() + ahead(way.player.posX, way.player.posY, way.player.posZ), 0)));
        }
        expand(way);
        return true;
    }
}
