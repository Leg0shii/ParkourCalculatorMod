package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class PlanCalmTail {

    private static final int MOVES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D | FastMovement.SPRINT;
    private static final double[][] TURNS = {{0}, {0, -3, 3, -10, 10}, {0, -3, 3, -8, 8, -18, 18, -30, 30, -45, 45}};
    private static final int[] WIDTHS = {150, 250, 600};
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final double PLACES = 40.0;
    private static final double SPEEDS = 80.0;
    private static final double YAWS = 0.25;
    private static final double AWAY = 25.0;
    private static final double NEW_TURN = 3.0;
    private static final double REVERSAL = 8.0;

    private static final class Node {
        final Node before;
        final FastPlayer player;
        final int keys;
        final double yaw;
        final double turn;
        final double cost;
        double rank;

        Node(Node before, FastPlayer player, int keys, double yaw, double turn, double cost) {
            this.before = before;
            this.player = player;
            this.keys = keys;
            this.yaw = yaw;
            this.turn = turn;
            this.cost = cost;
        }
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final WaveSearch.Goal goal;
    private final BooleanSupplier spent;
    double cost;

    PlanCalmTail(FastWorld world, FastWorld[] worlds, WaveSearch.Goal goal, BooleanSupplier spent) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.spent = spent;
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    boolean calm(FastPlayer origin, int[] keys, float[] yaws, int from) {
        for (int level = 0; level < TURNS.length; level++) {
            if (calm(origin, keys, yaws, from, TURNS[level], WIDTHS[level])) {
                return true;
            }
        }
        return false;
    }

    private boolean calm(FastPlayer origin, int[] keys, float[] yaws, int from, double[] turns, int width) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        FastPlayer[] route = new FastPlayer[keys.length + 1];
        route[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            route[i + 1] = p.copy();
        }
        double yaw = from > 0 ? yaws[from - 1] : origin.yaw;
        double turn = from > 1 ? PlanCalm.wrap(yaws[from - 1] - yaws[from - 2]) : 0.0;
        List<Node> layer = Collections.singletonList(new Node(null, route[from], from > 0 ? keys[from - 1] & MOVES : 0, yaw, turn, 0.0));
        Node best = null;
        for (int t = from; t < keys.length; t++) {
            Map<Long, Node> next = new HashMap<Long, Node>();
            movement.world(worldAt(t));
            boolean last = t == keys.length - 1;
            for (Node node : layer) {
                if (spent.getAsBoolean()) {
                    return false;
                }
                for (int set = 0; set < PlanCalm.SETS.length; set++) {
                    int moves = PlanCalm.SETS[set];
                    double held = node.cost + PlanCalm.SET_COST[set] + (moves == node.keys ? 0.0 : PlanCalm.SWAP);
                    for (double d : turns) {
                        if (moves == 0 && d != 0.0) {
                            break;
                        }
                        double now = held + PlanCalm.turnCost(Math.abs(d)) + (d != 0.0 && node.turn == 0.0 ? NEW_TURN : 0.0)
                                + (d * node.turn < 0.0 ? REVERSAL : 0.0);
                        p.copyFrom(node.player);
                        p.yaw = (float) (node.yaw + d);
                        movement.tick(p, keys[t] & ~MOVES | moves);
                        FastPlayer want = route[t + 1];
                        if (last) {
                            if (goal.reached(p) && (best == null || now < best.cost)) {
                                best = new Node(node, null, keys[t] & ~MOVES | moves, node.yaw + d, d, now);
                            }
                            continue;
                        }
                        if (Math.abs(p.posY - want.posY) > SAME_HEIGHT || p.onGround != want.onGround
                                || Math.abs(p.motionY - want.motionY) > SAME_HEIGHT || goal.reached(p)) {
                            continue;
                        }
                        double off = Math.hypot(p.posX - want.posX, p.posZ - want.posZ);
                        long place = place(p, node.yaw + d);
                        Node known = next.get(place);
                        if (known == null || now < known.cost) {
                            Node kept = new Node(node, p.copy(), moves, node.yaw + d, d, now);
                            kept.rank = now + AWAY * off;
                            next.put(place, kept);
                        }
                    }
                }
            }
            if (!last) {
                layer = narrowed(next.values(), width);
            }
        }
        if (best == null) {
            return false;
        }
        cost = best.cost;
        Node at = best;
        for (int t = keys.length - 1; t >= from; t--) {
            keys[t] = t == keys.length - 1 ? at.keys : keys[t] & ~MOVES | at.keys;
            yaws[t] = (float) at.yaw;
            at = at.before;
        }
        return true;
    }

    private static List<Node> narrowed(Collection<Node> nodes, int width) {
        List<Node> out = new ArrayList<Node>(nodes);
        if (out.size() > width) {
            Collections.sort(out, Comparator.comparingDouble((Node o) -> o.rank));
            out = new ArrayList<Node>(out.subList(0, width));
        }
        return out;
    }

    private static long place(FastPlayer p, double yaw) {
        long hash = Math.round(p.posX * PLACES);
        hash = hash * 1000003L + Math.round(p.posZ * PLACES);
        hash = hash * 1000003L + Math.round(p.motionX * SPEEDS);
        hash = hash * 1000003L + Math.round(p.motionZ * SPEEDS);
        hash = hash * 1000003L + Math.round(yaw * YAWS);
        return hash * 4L + (p.sprinting ? 1L : 0L) + (p.jumpMovementFactor > 0.021F ? 2L : 0L);
    }
}
