package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.near.PlanReach;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

final class StepJoint {

    private static final int BEFORE = 3;
    private static final int LONGEST = 90;
    private static final int LATER = 28;
    private static final int MOST_TOPS = 60;
    private static final int MOST_AIMS = 4;
    private static final double ROOM_TO_HOP = 1.9;
    private static final double HALF = 0.3;
    private static final double FIRST_NANOS = 1.5e8;
    private static final double MORE = 4.0;
    private static final long MOST_WORK = 4_000_000L;
    private static final long LEAVING_NANOS = 2_500_000_000L;
    private static final int LEAVING_WORK = 10;
    private static final int LATER_PART = 4;
    private static final double NEARLY = 0.01;
    private static final int MOST_AGAIN = 2;

    private final StepBoard board;
    private final Map<RouteChainMap.Node, AABB> pads = new ConcurrentHashMap<RouteChainMap.Node, AABB>();
    private final Map<RouteChainMap.Node, List<AABB>> springs = new ConcurrentHashMap<RouteChainMap.Node, List<AABB>>();

    private final Map<List<Object>, TreeMap<Double, List<Object>>> misses = new ConcurrentHashMap<List<Object>, TreeMap<Double, List<Object>>>();
    private final Set<List<Object>> hopeless = Collections.synchronizedSet(new HashSet<List<Object>>());
    private final Set<List<Object>> tried = Collections.synchronizedSet(new HashSet<List<Object>>());

    StepJoint(StepBoard board) {
        this.board = board;
    }

    static final class Landings {
        final List<StepArrival> arrivals = new ArrayList<StepArrival>();
        private double miss = Double.POSITIVE_INFINITY;
        private double last = Double.POSITIVE_INFINITY;

        boolean nearly() {
            return arrivals.isEmpty() && miss < NEARLY;
        }

        static Landings of(List<StepArrival> arrivals) {
            Landings out = new Landings();
            out.arrivals.addAll(arrivals);
            return out;
        }

        private void flew(RouteTailSpeed run) {
            last = run.miss;
            miss = Math.min(miss, run.miss);
        }
    }

    Landings search(StepArrival via, StepMap.Step step, RouteGoal goal, int seed) {
        List<AABB> ends = step.to.stands() ? ends(step) : Collections.<AABB>emptyList();
        int soonest = board.soonest(step);
        return search(via, step, goal, seed, ends, soonest, soonest == Integer.MAX_VALUE);
    }

    Landings part(StepArrival via, StepMap.Step step, RouteGoal goal) {
        int soonest = board.soonest(step);
        return search(via, step, goal, 0, Collections.singletonList(goal.region()), soonest == Integer.MAX_VALUE ? soonest : soonest + LATER_PART, true);
    }

    private List<AABB> ends(StepMap.Step step) {
        return springs(step.to) ? tops(step.to) : board.ends(step) ? aims(step.to) : Collections.singletonList(board.map.place(step.to));
    }

    private Landings search(StepArrival via, StepMap.Step step, RouteGoal goal, int seed, List<AABB> ends, int soonest, boolean opens) {
        Landings out = new Landings();
        if (step.swims || !step.to.stands()) {
            return out;
        }
        List<AABB[]> targets = targets(step.to, ends);
        int latest = board.latest(step.to, via.tick + step.ticks);
        List<StepArrival> over = new ArrayList<StepArrival>();
        boolean leaves = latest < Integer.MAX_VALUE && opens;
        StepArrival from = via;
        for (int back = 0; back <= BEFORE && from != null && board.begins(from) && via.tick - from.tick <= LONGEST && !board.task.over(); back++) {
            AABB first = from.node.stands() ? pads.computeIfAbsent(from.node, this::draw) : around(from.player);
            int most = Math.min(Math.min(board.best() - 1, latest), soonest == Integer.MAX_VALUE ? via.tick + step.ticks + LATER - 1 : soonest - 1) - from.tick;
            boolean lands = false;
            for (int hop = 0; hop <= (hops(from, first) ? 1 : 0) && most >= 1 && !lands; hop++) {
                List<AABB> all = new ArrayList<AABB>(Collections.nCopies(hop + 1, first));
                for (StepArrival between : over) {
                    all.add(pad(between));
                }
                for (int end = 0; end < targets.size() && !lands; end++) {
                    AABB[] target = targets.get(end);
                    List<AABB> pads = new ArrayList<AABB>(all);
                    pads.add(target[0]);
                    List<Object> place = place(from, over, target, hop);
                    if (hopeless.contains(place) || seed > 0 && opens && !closest(via, step).contains(place)) {
                        continue;
                    }
                    StepArrival lander = lands(from, step, goal, pads, target[1], hop + 1, over, most, seed, out, place, leaves && back > 0 && tried.add(place) ? LEAVING_NANOS : 0L);
                    if (lander == null && seed == 0) {
                        misses.computeIfAbsent(asked(via, step), k -> new TreeMap<Double, List<Object>>()).put(out.last, place);
                    }
                    if (lander != null) {
                        out.arrivals.add(lander);
                        soonest = Math.min(soonest, lander.tick);
                        lands = true;
                    }
                }
            }
            over.add(0, from);
            from = from.before;
            from = leaves && from != null && from.before != null ? board.sooner(from) : from;
        }
        if (leaves && out.arrivals.isEmpty() && soonest == Integer.MAX_VALUE) {
            board.owes(via, step, over);
        }
        return out;
    }

    private StepArrival lands(StepArrival from, StepMap.Step step, RouteGoal goal, List<AABB> pads, AABB floor, int first, List<StepArrival> over, int most, int seed, Landings all, List<Object> place, long least) {
        StepClock clock = StepClock.after(Math.max(least, (long) (FIRST_NANOS * Math.pow(MORE, seed))));
        RouteChainMap.Node last = over.isEmpty() ? from.node : over.get(over.size() - 1).node;
        RouteTailSpeed run = new RouteTailSpeed(tick -> board.worlds.at(from.tick + tick), from.player, pads, seed, least > 0L ? MOST_WORK * LEAVING_WORK : MOST_WORK, () -> board.task.over() || clock.over())
                .slimy(step.to.bounce > 0.0).over(floor).springs(board.map.least(last, step.to)).until(most);
        bounces(run, first, over);
        StepArrival[] out = {null};
        run.landings(1, got -> {
            FastPlayer end = board.worlds.lands(from, got.keys, got.yaws, goal);
            if (end != null && board.bouncesEnough(step, end)) {
                out[0] = new StepArrival(from, step.to, end, got.keys, got.yaws);
            }
        });
        all.flew(run);
        if (out[0] == null && (run.miss > NEARLY || run.flown == 0 && run.work < MOST_WORK && !clock.over())) {
            hopeless.add(place);
        }
        return out[0];
    }

    Landings catches(StepArrival via, StepMap.Step step, int seed) {
        Landings out = new Landings();
        List<StepArrival> over = new ArrayList<StepArrival>();
        StepArrival from = via;
        for (int back = 0; back <= 1 && from != null && board.begins(from) && via.tick - from.tick <= LONGEST && out.arrivals.isEmpty() && !board.task.over(); back++) {
            AABB first = from.node.stands() ? pads.computeIfAbsent(from.node, this::draw) : around(from.player);
            int most = Math.min(board.best(), via.tick + step.ticks + LATER) - 1 - from.tick;
            for (int hop = 0; hop <= (hops(from, first) ? 1 : 0) && most >= 1 && out.arrivals.isEmpty(); hop++) {
                catches(from, step, first, hop + 1, over, most, seed, out);
            }
            over.add(0, from);
            from = from.before;
        }
        return out;
    }

    private void catches(StepArrival from, StepMap.Step step, AABB first, int hops, List<StepArrival> over, int most, int seed, Landings out) {
        List<AABB> pads = new ArrayList<AABB>(Collections.nCopies(hops, first));
        over.forEach(between -> pads.add(pad(between)));
        pads.add(StepHangs.rungs(board.map, step.to));
        StepClock clock = StepClock.after((long) (FIRST_NANOS * Math.pow(MORE, seed)));
        RouteTailSpeed run = new RouteTailSpeed(tick -> board.worlds.at(from.tick + tick), from.player, pads, seed, MOST_WORK, () -> board.task.over() || clock.over())
                .against(board.map.map.ladders[step.to.ladder]).until(most);
        bounces(run, hops, over);
        run.landings(1, got -> {
            FastPlayer end = board.worlds.plays(from, got.keys, got.yaws);
            if (!end.onGround && StepWorlds.climbs(end, board.worlds.at(from.tick + got.keys.length))) {
                out.arrivals.add(new StepArrival(from, step.to, end, got.keys, got.yaws));
            }
        });
        out.flew(run);
    }

    private static void bounces(RouteTailSpeed run, int first, List<StepArrival> over) {
        for (int i = 0; i < over.size(); i++) {
            if (over.get(i).node.bounce > 0.0) {
                run.bounces(first + i);
            }
        }
    }

    private static boolean hops(StepArrival from, AABB pad) {
        return from.node.stands() && Math.max(pad.max.x - pad.min.x, pad.max.z - pad.min.z) >= ROOM_TO_HOP;
    }

    private List<Object> asked(StepArrival via, StepMap.Step step) {
        return Arrays.<Object>asList(System.identityHashCode(via), board.slot(step));
    }

    private Collection<List<Object>> closest(StepArrival via, StepMap.Step step) {
        return misses.getOrDefault(asked(via, step), new TreeMap<Double, List<Object>>()).entrySet().stream().limit(MOST_AGAIN).map(Map.Entry::getValue).collect(Collectors.toList());
    }

    private static List<Object> place(StepArrival from, List<StepArrival> over, AABB[] target, int hop) {
        AABB end = target[0];
        AABB floor = target[1];
        List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(System.identityHashCode(from), end.min.x, end.min.z, end.max.x, end.max.z, end.min.y, hop));
        if (floor != null) {
            out.addAll(Arrays.<Object>asList(floor.min.x, floor.min.z, floor.max.x, floor.max.z));
        }
        over.forEach(at -> out.add(at.node.id));
        return out;
    }

    private List<AABB[]> targets(RouteChainMap.Node to, List<AABB> ends) {
        List<AABB[]> out = new ArrayList<AABB[]>();
        BitSet floors = board.map.map.surfaces[to.surface].floors;
        for (AABB end : ends) {
            if (!board.map.map.surfaces[to.surface].perch) {
                out.add(new AABB[]{end, null});
                continue;
            }
            for (int f = floors.nextSetBit(0); f >= 0; f = floors.nextSetBit(f + 1)) {
                for (double[] r : board.map.map.surfaces[f].rects) {
                    if (r[0] < end.max.x + PlanReach.STEP && r[1] > end.min.x - PlanReach.STEP && r[2] < end.max.z + PlanReach.STEP && r[3] > end.min.z - PlanReach.STEP) {
                        out.add(new AABB[]{end, new AABB(new Vec3dCore(r[0], end.min.y, r[2]), new Vec3dCore(r[1], end.min.y, r[3]))});
                    }
                }
            }
        }
        return out;
    }

    private boolean springs(RouteChainMap.Node node) {
        return board.map.map.surfaces[node.surface].bouncy && !board.map.aims.contains(node);
    }

    private List<AABB> tops(RouteChainMap.Node node) {
        return springs.computeIfAbsent(node, k -> StepGoals.springs(board.task.world, board.map.map, k));
    }

    private List<AABB> aims(RouteChainMap.Node to) {
        AABB own = board.map.place(to);
        List<AABB> all = new ArrayList<AABB>();
        for (RouteChainMap.Node aim : board.map.aims) {
            all.add(board.map.place(aim));
        }
        all.sort(Comparator.comparingDouble(top -> -(top.max.x - top.min.x) * (top.max.z - top.min.z)));
        List<AABB> out = new ArrayList<AABB>(Collections.singletonList(own));
        for (AABB top : all) {
            if (out.size() < MOST_AIMS && out.stream().skip(1).noneMatch(known -> inside(top, known)) && !inside(top, own)) {
                out.add(top);
            }
        }
        return out;
    }

    private static boolean inside(AABB a, AABB b) {
        return a.min.y == b.min.y && a.min.x >= b.min.x && a.max.x <= b.max.x && a.min.z >= b.min.z && a.max.z <= b.max.z;
    }

    private AABB pad(StepArrival at) {
        if (!at.node.stands()) {
            return around(at.player);
        }
        if (!springs(at.node)) {
            return pads.computeIfAbsent(at.node, this::draw);
        }
        List<AABB> all = tops(at.node);
        FastPlayer p = at.player;
        return all.stream().filter(pad -> p.posX >= pad.min.x && p.posX <= pad.max.x && p.posZ >= pad.min.z && p.posZ <= pad.max.z).findFirst().orElse(all.get(0));
    }

    private AABB draw(RouteChainMap.Node node) {
        AABB own = board.map.place(node);
        List<AABB> tops = board.map.together(node);
        return tops.size() > MOST_TOPS ? own : RouteTailSpeed.grown(own, tops);
    }

    private static AABB around(FastPlayer p) {
        return new AABB(new Vec3dCore(p.posX - HALF, p.posY, p.posZ - HALF), new Vec3dCore(p.posX + HALF, p.posY, p.posZ + HALF));
    }
}
