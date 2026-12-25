package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

final class StepWalks {

    private static final float ASIDE = 45.0F;
    private static final int STRIDE = 3;
    private static final int LONGEST_HOP = 14;
    private static final int LONGEST = 60;
    private static final int MOST_PLACES = 1500;
    private static final double PER_TICK = 0.28;
    private static final double AHEAD = 4.0;
    private static final double NEARER = 2.0;
    private static final int MOST_STEPS = 3;
    private static final double DEEP = 3.0;
    private static final int DIRECTIONS = 8;
    private static final double LEVEL = 0.6;

    private static final class Place {
        private final Place before;
        private final RouteChainMap.Node node;
        private final FastPlayer player;
        private final int ticks;
        private final int keys;
        private final float yaw;

        private Place(Place before, RouteChainMap.Node node, FastPlayer player, int ticks, int keys, float yaw) {
            this.before = before;
            this.node = node;
            this.player = player;
            this.ticks = ticks;
            this.keys = keys;
            this.yaw = yaw;
        }
    }

    private final StepBoard board;
    private final Set<StepArrival> known = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<StepArrival, Boolean>()));

    StepWalks(StepBoard board) {
        this.board = board;
    }

    void search(StepArrival from) {
        FastPlayer p = from.player;
        if (from.toward != null || from.crowd > 1 || !from.node.stands() || !p.onGround || p.inWater || !known.add(from)) {
            return;
        }
        List<StepMap.Step> steps = board.leading(from);
        steps = new ArrayList<StepMap.Step>(steps.subList(0, Math.min(MOST_STEPS, steps.size())));
        steps.removeIf(step -> away(step, p) < NEARER);
        if (steps.isEmpty()) {
            return;
        }
        List<Place> places = spread(from);
        Map<Place, Set<StepMap.Step>> toward = new LinkedHashMap<Place, Set<StepMap.Step>>();
        Map<Place, Integer> needed = new HashMap<Place, Integer>();
        for (StepMap.Step step : steps) {
            double enough = away(step, p) - NEARER;
            Place soonest = null;
            Place shortest = null;
            double least = Double.MAX_VALUE;
            double left = Double.MAX_VALUE;
            for (Place place : places) {
                double away = away(step, place.player);
                StepMap.Step next = away < enough ? board.step(place.node, step.to) : null;
                if (next == null) {
                    continue;
                }
                double ends = place.ticks + away / PER_TICK;
                if (ends < least) {
                    least = ends;
                    soonest = place;
                }
                if (next.ticks + ends / LONGEST < left) {
                    left = next.ticks + ends / LONGEST;
                    shortest = place;
                }
            }
            for (Place place : soonest == null ? Collections.<Place>emptyList() : falls(from, step) ? Arrays.asList(soonest, shortest, farthest(places, shortest.node, p)) : Arrays.asList(soonest, shortest)) {
                toward.computeIfAbsent(place, k -> new HashSet<StepMap.Step>()).add(board.step(place.node, step.to));
                needed.merge(place, soonest.ticks, Math::min);
            }
        }
        toward.forEach((place, onward) -> walks(from, place, onward, needed.get(place)));
    }

    private static boolean falls(StepArrival from, StepMap.Step step) {
        return from.node.height - step.to.height > DEEP;
    }

    private static Place farthest(List<Place> places, RouteChainMap.Node node, FastPlayer from) {
        Place out = null;
        double most = -1.0;
        for (Place place : places) {
            double off = Math.hypot(place.player.posX - from.posX, place.player.posZ - from.posZ);
            if (place.node == node && off > most) {
                most = off;
                out = place;
            }
        }
        return out;
    }

    private List<Place> spread(StepArrival from) {
        List<Place> out = new ArrayList<Place>();
        Map<Long, Integer> seen = new HashMap<Long, Integer>();
        PriorityQueue<Place> open = new PriorityQueue<Place>((a, b) -> Integer.compare(a.ticks, b.ticks));
        open.add(new Place(null, from.node, from.player, 0, 0, 0.0F));
        Movement189 movement = new Movement189(board.worlds.at(from.tick));
        while (!open.isEmpty() && out.size() < MOST_PLACES && !board.task.over()) {
            Place at = open.poll();
            if (at.before != null && seen.putIfAbsent(key(at.player), at.ticks) != null) {
                continue;
            }
            out.add(at);
            for (int i = 0; i < StepRuns.HEADINGS; i++) {
                for (int jumps = 0; jumps < 2; jumps++) {
                    Place next = moves(from, movement, at, StepRuns.heading(i), jumps == 1);
                    if (next != null && next.ticks <= LONGEST && !seen.containsKey(key(next.player))) {
                        open.add(next);
                    }
                }
            }
        }
        return out;
    }

    private Place moves(StepArrival from, Movement189 movement, Place at, float heading, boolean jumps) {
        FastPlayer p = at.player.copy();
        int keys = jumps ? StepRuns.RUN | FastMovement.JUMP : StepRuns.RUN | FastMovement.A;
        for (int tick = 0; tick < LONGEST_HOP; tick++) {
            board.worlds.tick(movement, p, from.tick + at.ticks + tick, pressed(keys, tick), faces(keys, heading, tick));
            if (p.onGround ? jumps || tick + 1 >= STRIDE : !jumps) {
                RouteChainMap.Node node = p.onGround ? board.ground.under(p, board.worlds.at(from.tick + at.ticks + tick)) : null;
                return node != null && Math.abs(node.height - from.node.height) < LEVEL ? new Place(at, node, p, at.ticks + tick + 1, keys, heading) : null;
            }
        }
        return null;
    }

    private void walks(StepArrival from, Place last, Set<StepMap.Step> toward, int needed) {
        int[] keys = new int[last.ticks];
        float[] yaws = new float[last.ticks];
        for (Place at = last; at.before != null; at = at.before) {
            for (int tick = 0; tick < at.ticks - at.before.ticks; tick++) {
                keys[at.before.ticks + tick] = pressed(at.keys, tick);
                yaws[at.before.ticks + tick] = faces(at.keys, at.yaw, tick);
            }
        }
        StepArrival out = new StepArrival(from, last.node, last.player, keys, yaws);
        out.toward = toward;
        out.needed = needed;
        board.takes(out);
    }

    private double away(StepMap.Step step, FastPlayer p) {
        RouteGoal goal = step.to.stands() ? board.ground.goal(step.to) : null;
        double x = p.posX + AHEAD * p.motionX;
        double z = p.posZ + AHEAD * p.motionZ;
        if (goal == null) {
            return Math.hypot(step.to.x - x, step.to.z - z);
        }
        AABB pad = goal.region();
        return Math.hypot(Math.max(0.0, Math.max(pad.min.x - x, x - pad.max.x)), Math.max(0.0, Math.max(pad.min.z - z, z - pad.max.z)));
    }

    private static int pressed(int keys, int tick) {
        return (keys & FastMovement.JUMP) == 0 || tick == 0 ? keys : StepRuns.RUN | FastMovement.A;
    }

    private static float faces(int keys, float heading, int tick) {
        return (pressed(keys, tick) & FastMovement.A) == 0 ? heading : heading + ASIDE;
    }

    private static long key(FastPlayer p) {
        long way = Math.floorMod(Math.round(Math.atan2(p.motionZ, p.motionX) * DIRECTIONS / (2.0 * Math.PI)), (long) DIRECTIONS);
        return ((long) Math.floor(p.posX) & 0xFFFFFFL) << 32 | ((long) Math.floor(p.posZ) & 0xFFFFFFL) << 4 | way;
    }
}
