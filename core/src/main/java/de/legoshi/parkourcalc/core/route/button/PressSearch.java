package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.far.RouteSteps;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.hop.HopScenes;
import de.legoshi.parkourcalc.core.route.hop.HopSearch;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.ButtonHint;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class PressSearch implements RoutePresser {

    private static final class Job {
        final PressWay at;
        final PressedBlocks press;
        final List<Target> then;
        final Target to;
        final double rank;
        final int turn;
        Leg leg;

        Job(PressWay at, PressedBlocks press, List<Target> then, Target to, double rank, int turn) {
            this.at = at;
            this.press = press;
            this.then = then;
            this.to = to;
            this.rank = rank;
            this.turn = turn;
        }

        Job later() {
            Job out = new Job(at, press, then, to, rank + LATER, turn + 1);
            out.leg = leg;
            return out;
        }
    }

    private final class Leg {
        private final List<PressWay> places = new ArrayList<PressWay>();
        private final Supplier<HopSearch> fresh;
        private final FastWorld[] worlds;
        private final FastPlayer from;
        private final RouteEngine.Found took;
        private HopSearch hop;
        private Runnable steps;
        private long until;
        private boolean landed;

        Leg(Target to, FastWorld[] worlds, FastPlayer from, RouteEngine.Found found) {
            AABB r = GoalArea.closed(to.goal.region(), from);
            this.worlds = worlds;
            this.from = from;
            took = (keys, yaws) -> {
                boolean takes = found.take(keys, yaws);
                landed |= takes;
                return takes;
            };
            fresh = () -> new HopSearch(scenes, true, worlds, from.copy(), HopGoal.stand(r.min.x, r.max.x, r.min.z, r.max.z, r.min.y), this::stops, (keys, yaws, last) -> took.take(keys, yaws));
        }

        void steps(RouteEngine.Task task, Target to, IntSupplier most, long nanos) {
            until = System.nanoTime() + nanos;
            steps = steps == null ? RouteSteps.paused(task.to(to.goal, worlds, from, () -> Math.max(1, most.getAsInt()), () -> over() || System.nanoTime() >= until), took) : steps;
            steps.run();
        }

        private boolean stops() {
            return over() || places.size() >= PLACES || System.nanoTime() >= until;
        }

        boolean ends(int most, long nanos) {
            hop = hop == null ? fresh.get() : hop;
            until = System.nanoTime() + nanos;
            hop.shorterThan(Math.max(1, most));
            return hop.run(this::stops) || !places.isEmpty();
        }
    }

    private static final class Target {
        final RouteGoal goal;
        final Object spot;
        final int bare;

        Target(RouteGoal goal, Object spot) {
            this(goal, spot, -1);
        }

        Target(RouteGoal goal, Object spot, int bare) {
            this.goal = goal;
            this.spot = spot;
            this.bare = bare;
        }
    }

    private static final int MOST_TICKS = 110;
    private static final long MOST_NODES = 200_000L;
    private static final int MOST_PRESSES = 6;
    private static final int MOST_EACH = 10;
    private static final int AROUND = 16;
    private static final int HANDS = 4;
    private static final double OVER = 0.5;
    private static final Object PART = new Object();
    private static final int DEEP = 3;
    private static final int WIDE = 2;
    private static final int BOTH = 24;
    private static final double PER_BLOCK = 4.0;
    private static final double PER_BLOCK_UP = 8.0;
    private static final double PER_PRESS = 2.0;
    private static final double PER_START = 3.0;
    private static final double LATER = 6.0;
    private static final double SIDE = 0.2999;
    private static final int AGAIN = 8;
    private static final int SLACK = 2;
    private static final int TURNS = 6;
    private static final int STEPS = 3;
    private static final int MOST_STEPS = 12;
    private static final int PLACES = 3;
    private static final int MOST_ALIKE = 3;
    private static final long QUICK_NANOS = 40_000_000L;
    private static final long CALM_NANOS = 300_000_000L;
    private static final double APART = 1.0e-3;
    private static final long AGAIN_NANOS = 100_000_000L;
    private static final long FIRST_NANOS = 50_000_000L;
    private static final long LONG_NANOS = 15_000_000_000L;
    private static final long MOST_NANOS = 60_000_000_000L;
    private static final long SHARED_NANOS = 12_000_000_000L;
    private static final long LEAST_MORE_NANOS = 10_000_000_000L;
    private static final long KNOWN_LEAST_NANOS = 30_000_000_000L;

    private final PriorityQueue<Job> open = new PriorityQueue<Job>((a, b) -> Double.compare(a.rank, b.rank));
    private final Map<Object, List<Integer>> reached = new HashMap<Object, List<Integer>>();
    private final Map<List<Object>, double[]> seen = new ConcurrentHashMap<List<Object>, double[]>();
    private final Map<List<Integer>, PressWay> alike = new LinkedHashMap<List<Integer>, PressWay>();
    private final long began = System.nanoTime();
    private final long mostNodes;
    private final List<ButtonHint> hints;
    private int all;
    private volatile boolean timed;
    private final HopScenes scenes = new HopScenes();
    private RouteEngine.Task task;
    private Target end;
    private AABB region;
    private float pitch;
    private boolean goesOn;
    private Found found;
    private int busy;
    private PressWay start;
    private PressWay best;
    private volatile long gainedAt;
    private long leastNanos;
    private volatile PressedBlocks trying;
    private RuntimeException failure;

    public PressSearch() {
        this(MOST_NODES);
    }

    public PressSearch(int all, List<ButtonHint> hints) {
        this(MOST_NODES, hints);
        this.all = all;
    }

    PressSearch(long mostNodes) {
        this(mostNodes, Collections.<ButtonHint>emptyList());
    }

    private PressSearch(long mostNodes, List<ButtonHint> hints) {
        this.mostNodes = mostNodes;
        this.hints = hints;
    }

    @Override
    public boolean search(RouteEngine.Task task, float pitch, boolean goesOn, Known known, Found found) {
        this.task = task;
        this.goesOn = goesOn;
        this.pitch = pitch;
        this.found = found;
        end = new Target(task.goal, null);
        region = GoalArea.closed(task.goal.region(), task.origin());
        FastWorld[] plain = new FastWorld[Math.max(MOST_TICKS, known == null ? 0 : known.keys.length) + 1];
        for (int i = 0; i < plain.length; i++) {
            plain[i] = task.worlds == null ? task.world : task.worlds[Math.min(i, task.worlds.length - 1)];
        }
        start = new PressWay(task.origin(), plain);
        expand(start);
        if (open.isEmpty()) {
            return false;
        }
        PressWay old = known == null ? null : way(known);
        leastNanos = old == null ? 0L : KNOWN_LEAST_NANOS;
        PressShorten shorter = old == null ? null : new PressShorten(task, start, () -> shortest(old), way -> landed(end, way));
        List<Thread> crew = new ArrayList<Thread>();
        int shortens = shorter == null ? 0 : Math.max(1, task.threads / 2);
        for (int i = 0; i < shortens; i++) {
            boolean stays = i == 0;
            crew.add(task.beside(() -> {
                shorter.work(stays, this::over);
                work();
            }));
        }
        PressTimes times = new PressTimes(plain, task.origin(), task.goal, buttons(plain[0], task.origin()), this::over, this::limit, way -> landed(end, way));
        int beside = times.helps() ? Math.max(1, task.threads - 1 - shortens) : 0;
        timed = beside > 0;
        if (beside > 0) {
            crew.add(task.beside(() -> times.run(() -> needsAll() ? all : beside, Math.max(all, beside), task::beside)));
        }
        for (int i = shortens + Math.max(1, beside); i < task.threads; i++) {
            crew.add(task.beside(this::work));
        }
        work();
        join(crew);
        if (failure != null) {
            throw failure;
        }
        if (best != null && best.presses() > 0) {
            calms(task.until(() -> task.bestTicks() > 0 && task.bestTicks() < best.keys.length), plain);
        }
        return true;
    }

    public boolean needsAll() {
        return timed && gainedAt == 0L && task.bestTicks() == 0 && System.nanoTime() - began > SHARED_NANOS;
    }

    private synchronized PressWay shortest(PressWay old) {
        return best == null || best.keys.length >= old.keys.length ? old : best;
    }

    private PressWay way(Known known) {
        PressWay way = start;
        for (int click : known.clicks) {
            int from = way.keys.length;
            if (click < from) {
                continue;
            }
            int[] keys = Arrays.copyOfRange(known.keys, from, click + 1);
            float[] yaws = Arrays.copyOfRange(known.yaws, from, click + 1);
            FastWorld seen = way.worlds[Math.max(0, click - from - 1)];
            FastPlayer player = PressLook.play(way.worlds, way.player, keys, yaws)[click - from];
            for (PressedBlocks press : buttons(seen, player)) {
                if (click >= way.free(press.button) && ButtonRay.hits(seen, player, known.yaws[click], known.pitches[click], press.button)) {
                    way = way.press(press, click - from, keys, yaws, known.pitches[click]);
                    break;
                }
            }
        }
        way = way.walk(Arrays.copyOfRange(known.keys, way.keys.length, known.keys.length), Arrays.copyOfRange(known.yaws, way.keys.length, known.yaws.length));
        return way.presses() > 0 && GoalReach.of(end.goal).reached(way.player) ? way : null;
    }

    private void calms(RouteEngine.Task task, FastWorld[] plain) {
        List<PressWay> ways = new ArrayList<PressWay>(Arrays.asList(best));
        ways.addAll(alike.values());
        double[] worth = ways.stream().mapToDouble(way -> PressCalm.worth(task, plain, way)).toArray();
        double[] least = {worth[0]};
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < worth.length; i++) {
            order.add(i);
        }
        int lanes = Math.min(task.threads, worth.length);
        for (long nanos : worth.length == 1 ? new long[]{CALM_NANOS} : new long[]{QUICK_NANOS, CALM_NANOS}) {
            AtomicInteger next = new AtomicInteger();
            int most = nanos == CALM_NANOS ? lanes : worth.length;
            Runnable lane = () -> {
                for (int i = next.getAndIncrement(); i < most; i = next.getAndIncrement()) {
                    int which = order.get(i);
                    PressCalm.calm(task, plain, ways.get(which), nanos, way -> calmer(PressCalm.worth(task, plain, way), way, worth, which, least));
                }
            };
            List<Thread> crew = new ArrayList<Thread>();
            while (crew.size() + 1 < lanes) {
                crew.add(task.beside(lane));
            }
            lane.run();
            join(crew);
            order.sort((a, b) -> Double.compare(worth[a], worth[b]));
        }
    }

    private synchronized boolean calmer(double now, PressWay way, double[] worth, int which, double[] least) {
        if (now >= worth[which] || now < least[0] && !found.take(way.pressed(pitch, goesOn))) {
            return false;
        }
        worth[which] = now;
        least[0] = Math.min(least[0], now);
        return true;
    }

    private static void join(List<Thread> crew) {
        for (Thread t : crew) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private boolean over() {
        long now = System.nanoTime();
        long gained = gainedAt;
        return task.over() || gained == 0L && task.bestTicks() > 0 && now - began > MOST_NANOS || gained != 0L && now - gained > Math.max(LEAST_MORE_NANOS, gained - began) && now - began > leastNanos;
    }

    private synchronized int limit() {
        int other = task.bestTicks();
        int own = best == null ? MOST_TICKS : best.keys.length;
        return other > 0 ? Math.min(own, other) : own;
    }

    private synchronized int bar() {
        int most = limit();
        return best != null && best.presses() > 0 && best.keys.length == most ? most + 1 : most;
    }

    private void expand(PressWay at) {
        List<PressedBlocks> presses = buttons(at.worlds[0], at.player);
        List<Job> more = new ArrayList<Job>();
        for (PressedBlocks press : presses.subList(0, Math.min(MOST_EACH, presses.size()))) {
            if (at.holds(press.button)) {
                continue;
            }
            double from = at.keys.length + press.after + PER_PRESS * at.presses() + (press.byHand() ? LATER : 0.0);
            List<Target> all = targets(at, press, press.opened(at.worlds[0]), presses);
            tries(at, press, all, from, presses, more);
            for (Target place : press.byHand() ? around(at.worlds[0], press.button) : Collections.<Target>emptyList()) {
                AABB r = place.goal.region();
                double rank = from + over(at.player, (r.min.x + r.max.x) / 2.0, r.min.y, (r.min.z + r.max.z) / 2.0, end);
                more.add(new Job(at, press, all, new Target(place.goal, null, 0), rank, 0));
                more.add(new Job(at, press, all, place, rank, 0));
            }
            for (int[] hatch : press.hatches) {
                BlockKind closed = at.worlds[0].at(hatch[0], hatch[1], hatch[2]);
                double[] b = closed.boxes;
                double[] seen = closed.boxCount != 1 ? null : seenFrom(at, press.button, hatch, b);
                if (seen != null && !inside(top(hatch, b, seen).region())) {
                    more.add(new Job(at, press, all, new Target(top(hatch, b, seen), null), from + over(at.player, hatch[0] + 0.5, hatch[1] + b[4], hatch[2] + 0.5, end), 0));
                }
            }
        }
        add(more);
    }

    private double[] seenFrom(PressWay at, int[] button, int[] hatch, double[] b) {
        double[] out = seen.computeIfAbsent(Arrays.<Object>asList(at.worlds[0], button[0], button[1], button[2], hatch[0], hatch[1], hatch[2]), key -> {
            double[] spots = PressLook.seenFrom(at.worlds[0], at.player, button, hatch[0] + b[0] - SIDE, hatch[0] + b[3] + SIDE, hatch[1] + b[4], hatch[2] + b[2] - SIDE, hatch[2] + b[5] + SIDE);
            return spots == null ? new double[0] : spots;
        });
        return out.length == 0 ? null : out;
    }

    private static List<Target> around(FastWorld world, int[] hatch) {
        List<Target> out = new ArrayList<Target>();
        for (int y = hatch[1] - DEEP; y <= hatch[1]; y++) {
            for (int x = hatch[0] - WIDE; x <= hatch[0] + WIDE; x++) {
                for (int z = hatch[2] - WIDE; z <= hatch[2] + WIDE; z++) {
                    BlockKind k = world.at(x, y, z);
                    if (k.boxCount == 1 && world.at(x, y + 1, z).boxCount == 0) {
                        double[] b = k.boxes;
                        out.add(new Target(top(new int[]{x, y, z}, b, new double[]{x + b[0] - OVER, x + b[3] + OVER, z + b[2] - OVER, z + b[5] + OVER}), null));
                    }
                }
            }
        }
        return out;
    }

    private List<Target> targets(PressWay at, PressedBlocks press, FastWorld moved, List<PressedBlocks> presses) {
        List<Target> all = new ArrayList<Target>(Arrays.asList(end));
        for (int[] hatch : press.moved()) {
            BlockKind k = moved.at(hatch[0], hatch[1], hatch[2]);
            if (k.boxCount > 0 && at.presses() + 1 < MOST_PRESSES) {
                Target onto = new Target(top(hatch, highest(k.boxes), null), Arrays.asList(hatch[0], hatch[1], hatch[2], k.meta, states(moved, presses)));
                if (!inside(onto.goal.region())) {
                    all.add(onto);
                }
            }
        }
        return all;
    }

    private static double[] highest(double[] boxes) {
        int best = 0;
        for (int i = 6; i < boxes.length; i += 6) {
            best = boxes[i + 4] > boxes[best + 4] ? i : best;
        }
        return Arrays.copyOfRange(boxes, best, best + 6);
    }

    private boolean inside(AABB r) {
        return r.max.y >= region.min.y && r.min.y <= region.max.y && r.max.x >= region.min.x && r.min.x <= region.max.x && r.max.z >= region.min.z && r.min.z <= region.max.z;
    }

    private void tries(PressWay at, PressedBlocks press, List<Target> targets, double from, List<PressedBlocks> presses, List<Job> more) {
        for (Target to : targets) {
            more.add(new Job(at, press, null, to, from + over(at.player, press, to), 0));
        }
        List<PressWay> starts = atOnce(at, press);
        goes(at, press, targets, starts, from, more);
        if (press.byHand() && !starts.isEmpty()) {
            more.add(new Job(at, press, null, null, from + PER_PRESS + over(at.player, press, end), 0));
        }
    }

    private void pairs(PressWay at, PressedBlocks press) {
        List<PressedBlocks> presses = buttons(at.worlds[0], at.player);
        List<Job> more = new ArrayList<Job>();
        double from = at.keys.length + press.after + PER_PRESS * at.presses() + LATER;
        List<PressWay> starts = atOnce(at, press);
        starts.sort((a, b) -> Double.compare(a.keys.length + over(a.player, press, end), b.keys.length + over(b.player, press, end)));
        for (PressedBlocks next : presses) {
            if (!next.byHand() || Arrays.equals(next.button, press.button) || at.holds(next.button)) {
                continue;
            }
            for (PressWay start : starts.subList(0, Math.min(BOTH, starts.size()))) {
                List<PressWay> both = atOnce(start, next);
                if (!both.isEmpty()) {
                    List<Target> all = targets(start, press, both.get(0).worlds[0], presses);
                    List<Target> others = targets(start, next, both.get(0).worlds[0], presses);
                    all.addAll(others.subList(1, others.size()));
                    goes(at, press, all, both.subList(0, Math.min(BOTH, both.size())), from + PER_PRESS, more);
                }
            }
        }
        add(more);
    }

    private static List<PressWay> atOnce(PressWay at, PressedBlocks press) {
        List<PressWay> out = new ArrayList<PressWay>();
        for (PressLook.Start start : PressLook.atOnce(at.worlds, press, at.player)) {
            out.add(at.press(press, start.click, start.keys, start.yaws));
        }
        return out;
    }

    private void goes(PressWay at, PressedBlocks press, List<Target> targets, List<PressWay> starts, double from, List<Job> more) {
        for (Target to : targets) {
            starts.sort((a, b) -> Double.compare(a.keys.length + over(a.player, press, to), b.keys.length + over(b.player, press, to)));
            for (int i = 0; i < starts.size(); i++) {
                PressWay start = starts.get(i);
                more.add(new Job(start, null, null, to, from + 1.0 + start.keys.length - at.keys.length + PER_START * i + over(start.player, press, to), 0));
            }
        }
    }

    private double over(FastPlayer p, PressedBlocks press, Target to) {
        double least = Double.POSITIVE_INFINITY;
        for (int[] hatch : press.moved()) {
            least = Math.min(least, over(p, hatch[0] + 0.5, hatch[1], hatch[2] + 0.5, to));
        }
        return least;
    }

    private synchronized void forgets() {
        List<Job> paused = open.stream().filter(job -> job.leg != null).sorted((a, b) -> Double.compare(a.rank, b.rank)).collect(Collectors.toList());
        long nodes = 0L;
        int steps = 0;
        for (Job job : paused) {
            nodes += job.leg.hop == null ? 0 : job.leg.hop.size();
            steps += job.leg.steps == null ? 0 : 1;
            job.leg.steps = steps > MOST_STEPS ? null : job.leg.steps;
            job.leg.hop = nodes > mostNodes ? null : job.leg.hop;
        }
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
        return on(on[0], on[1], on[2], on[3], at[1] + box[4]);
    }

    private static ConstraintGoal on(double west, double east, double north, double south, double height) {
        return new ConstraintGoal(Arrays.asList(Constraint.range(Constraint.Field.X, west, east, true, true),
                Constraint.range(Constraint.Field.Z, north, south, true, true), Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, height)), height);
    }

    private static List<Integer> states(FastWorld world, List<PressedBlocks> all) {
        List<Integer> out = new ArrayList<Integer>();
        for (PressedBlocks press : all) {
            for (int[] at : press.moved()) {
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
        out = PressedBlocks.hinted(world, out, hints);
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
            } else if (job.at.keys.length + 1 < bar() && !known(job.to, job.at.keys.length)) {
                busy++;
                return job;
            }
        }
        return null;
    }

    private synchronized boolean known(Target to, int ticks) {
        return to != null && to.spot != null && reached.getOrDefault(to.spot, Collections.<Integer>emptyList()).stream().filter(known -> known <= ticks).count() >= PLACES;
    }

    private void work() {
        try {
            for (Job job = next(); job != null; job = next()) {
                try {
                    if (!done(job)) {
                        add(Collections.singletonList(job.later()));
                        forgets();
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

    public PressedBlocks trying() {
        return trying;
    }

    private boolean done(Job job) {
        trying = job.press == null ? trying : job.press;
        PressWay at = job.at;
        if (job.to == null) {
            pairs(at, job.press);
            return true;
        }
        FastWorld[] worlds = job.press == null ? at.worlds : job.then == null ? job.press.openFrom(at.worlds, 1)
                : job.to.bare < 0 ? at.worlds : without(at.worlds, job.press.button, job.to.bare);
        RouteEngine.Found found = job.press == null ? (keys, yaws) -> landed(job.to, at.walk(keys, yaws))
                : job.then == null ? (keys, yaws) -> along(job, worlds, keys, yaws) : (keys, yaws) -> stands(job, worlds, keys, yaws);
        if (job.turn < TURNS) {
            job.leg = job.leg == null ? new Leg(job.to, worlds, at.player, found) : job.leg;
            boolean ends = job.leg.ends(bar() - at.keys.length, FIRST_NANOS << job.turn);
            if (!ends && !job.leg.landed && job.turn >= STEPS && job.press == null) {
                job.leg.steps(task, job.to, () -> limit() - at.keys.length, 2L * FIRST_NANOS << job.turn);
            }
            return ends || (job.press == null || job.press.byHand()) && job.leg.landed || job.turn + 1 == TURNS && (job.then != null || job.leg.landed);
        }
        job.leg.steps(task, job.to, () -> limit() - at.keys.length, LONG_NANOS);
        return true;
    }

    private static FastWorld[] without(FastWorld[] worlds, int[] hatch, int from) {
        FastWorld[] out = worlds.clone();
        for (int t = from; t < out.length; t++) {
            out[t] = out[t].changed(Arrays.asList(hatch[0], hatch[1], hatch[2]), world -> {
                FastWorld open = world.copy();
                open.set(hatch[0], hatch[1], hatch[2], BlockKind.EMPTY);
                return open;
            });
        }
        return out;
    }

    private boolean stands(Job job, FastWorld[] worlds, int[] keys, float[] yaws) {
        PressWay at = job.at;
        PressWay place = at.walk(keys, yaws);
        if (!place.clear) {
            return false;
        }
        for (PressWay o : job.leg.places) {
            if (place.keys.length > o.keys.length + 1 || place.keys.length == o.keys.length && same(place.player, o.player)) {
                return false;
            }
        }
        job.leg.places.add(place);
        List<Job> more = new ArrayList<Job>();
        if (GoalReach.of(job.to.goal).reached(place.player)) {
            tries(place, job.press, job.then, place.keys.length + job.press.after + PER_PRESS * place.presses(), buttons(place.worlds[0], place.player), more);
        }
        if (job.leg.places.size() == 1 && !job.press.byHand() && job.to.spot != PART) {
            for (Target part : parts(job.to)) {
                more.add(new Job(at, job.press, job.then, part, job.rank + LATER, 0));
            }
        }
        int blocked = PressLook.apart(at.worlds, worlds, at.player, keys, yaws);
        if (blocked > job.to.bare) {
            more.add(new Job(at, job.press, job.then, new Target(job.to.goal, null, blocked), job.rank + 1.0, 0));
        }
        for (PressLook.Start start : job.press.byHand() ? PressLook.along(at.worlds, at.worlds, job.press, at.player, keys, yaws, 1, keys.length - 1) : Collections.<PressLook.Start>emptyList()) {
            PressWay next = at.press(job.press, start.click, start.keys, start.yaws);
            for (Target to : job.then) {
                more.add(new Job(next, null, null, to, next.keys.length + PER_PRESS * next.presses() + over(next.player, job.press, to), 0));
            }
        }
        add(more);
        return false;
    }

    private static List<Target> parts(Target whole) {
        AABB r = whole.goal.region();
        double x = (r.min.x + r.max.x) / 2.0;
        double z = (r.min.z + r.max.z) / 2.0;
        return Arrays.asList(new Target(on(r.min.x, x, r.min.z, r.max.z, r.min.y), PART), new Target(on(x, r.max.x, r.min.z, r.max.z, r.min.y), PART),
                new Target(on(r.min.x, r.max.x, r.min.z, z, r.min.y), PART), new Target(on(r.min.x, r.max.x, z, r.max.z, r.min.y), PART));
    }

    private static boolean same(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posX - q.posX) + Math.abs(p.posZ - q.posZ) + Math.abs(p.motionX - q.motionX) + Math.abs(p.motionZ - q.motionZ) < APART;
    }

    private boolean along(Job job, FastWorld[] opened, int[] keys, float[] yaws) {
        PressWay at = job.at;
        List<PressLook.Start> starts = PressLook.along(at.worlds, opened, job.press, at.player, keys, yaws, 1, keys.length - 1);
        for (PressLook.Start start : starts.subList(0, Math.min(AGAIN, starts.size()))) {
            PressWay next = at.press(job.press, start.click, start.keys, start.yaws);
            int from = start.click + 1;
            PressWay same = next.walk(Arrays.copyOfRange(keys, from, keys.length), Arrays.copyOfRange(yaws, from, keys.length));
            if (GoalReach.of(job.to.goal).reached(same.player)) {
                job.leg.landed |= landed(job.to, same);
                break;
            }
            new Leg(job.to, next.worlds, next.player, (k, y) -> job.leg.landed |= landed(job.to, next.walk(k, y)))
                    .ends(Math.min(bar() - next.keys.length, keys.length + SLACK + 1 - from), AGAIN_NANOS);
        }
        return false;
    }

    private boolean landed(Target to, PressWay found) {
        if (!found.clear) {
            return false;
        }
        PressWay way = to == end && found.keys.length < bar() ? found.needed(start, GoalReach.of(end.goal)::reached) : found;
        synchronized (this) {
            if (way.keys.length >= bar() || known(to, way.keys.length)) {
                return false;
            }
            if (to == end && way.keys.length == limit()) {
                if (way.presses() > 0 && !way.clicks().equals(best.clicks()) && alike.size() < MOST_ALIKE) {
                    alike.putIfAbsent(way.clicks(), way);
                }
                return false;
            }
            if (to != end) {
                reached.computeIfAbsent(to.spot, spot -> new ArrayList<Integer>()).add(way.keys.length);
            } else if (this.found.take(way.pressed(pitch, goesOn))) {
                best = way;
                alike.clear();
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
