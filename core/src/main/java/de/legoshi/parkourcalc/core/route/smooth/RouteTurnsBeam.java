package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

final class RouteTurnsBeam {

    private static final int WIDTH = 60;
    private static final int WIDER = 8;
    private static final int WIDEST = 3840;
    private static final int CELLS = 4;
    private static final int BACK = 30;
    private static final double DRIFT = 1.0e-3;
    private static final double SPEED_WEIGHT = 6.0;
    private static final double OTHER_AXIS = 0.02;
    private static final int RANKS = 3;
    private static final int MOVES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;

    private static final class Node {
        final FastPlayer player;
        final Node before;
        final int cell;
        final double[] off;
        boolean kept;

        Node(FastPlayer player, Node before, int cell, double x, double z) {
            this.player = player;
            this.before = before;
            this.cell = cell;
            this.off = new double[]{Far.of(x, z), x + OTHER_AXIS * z, z + OTHER_AXIS * x};
        }

        boolean same(Node o) {
            FastPlayer a = player;
            FastPlayer b = o.player;
            return a.posX == b.posX && a.posZ == b.posZ && a.motionX == b.motionX && a.motionZ == b.motionZ;
        }
    }

    private final FastWorld world;
    private final FastWorld[] later;
    private final Movement189 movement;
    private final int[] keys;
    private final float[] yaws;
    private final GoalReach goal;
    private final BooleanSupplier stop;
    private final FastPlayer origin;
    private final FastPlayer[] path;
    private long left;
    int reached;

    RouteTurnsBeam(FastWorld world, FastWorld[] later, FastPlayer origin, int[] keys, float[] yaws, GoalReach goal, long mostTicks,
                   BooleanSupplier stop) {
        this.world = world;
        this.later = later;
        this.movement = Movement189.on(world);
        this.keys = keys;
        this.yaws = yaws;
        this.goal = goal;
        this.stop = stop;
        this.left = mostTicks;
        this.origin = origin.copy();
        this.path = new FastPlayer[keys.length];
        FastPlayer p = origin.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            tick(p, i);
            path[i] = p.copy();
        }
    }

    float[] settle() {
        int n = keys.length;
        List<List<Node>> layers = new ArrayList<List<Node>>(n + 1);
        layers.add(Collections.singletonList(new Node(origin.copy(), null, 0, 0.0, 0.0)));
        int width = WIDTH;
        int stuck = 0;
        while (layers.size() <= n) {
            int i = layers.size() - 1;
            List<Node> next = next(layers.get(i), i, width);
            if (!next.isEmpty()) {
                layers.add(next);
                if (i > stuck) {
                    width = WIDTH;
                }
                continue;
            }
            reached = Math.max(reached, i);
            width = i > stuck ? WIDTH * WIDER : width * WIDER;
            stuck = Math.max(stuck, i);
            if (width > WIDEST || left <= 0L || stop.getAsBoolean()) {
                return null;
            }
            int back = Math.max(0, stuck - BACK);
            while (layers.size() > back + 1) {
                layers.remove(layers.size() - 1);
            }
        }
        float[] out = new float[n];
        Node at = layers.get(n).get(0);
        for (int i = n - 1; i >= 0; i--) {
            out[i] = target(i, at.cell);
            at = at.before;
        }
        return out;
    }

    private List<Node> next(List<Node> from, int i, int width) {
        int cells = (keys[i] & MOVES) == 0 ? 0 : CELLS;
        FastPlayer want = path[i];
        List<Node> all = new ArrayList<Node>(from.size() * (2 * cells + 1));
        for (Node node : from) {
            if (left <= 0L || stop.getAsBoolean()) {
                break;
            }
            for (int c = -cells; c <= cells; c++) {
                FastPlayer p = node.player.copy();
                p.yaw += FacingTurn.to(p.yaw, target(i, c));
                tick(p, i);
                double far = Math.max(Math.abs(p.posX - want.posX), Math.max(Math.abs(p.posY - want.posY), Math.abs(p.posZ - want.posZ)));
                if (p.onGround != want.onGround || far >= DRIFT || i == keys.length - 1 && !goal.reached(p)) {
                    continue;
                }
                all.add(new Node(p, node, c, Math.abs(p.posX - want.posX) + SPEED_WEIGHT * Math.abs(p.motionX - want.motionX),
                        Math.abs(p.posZ - want.posZ) + SPEED_WEIGHT * Math.abs(p.motionZ - want.motionZ)));
            }
        }
        List<Node> kept = new ArrayList<Node>(Math.min(width, all.size()));
        for (int by = 0; by < RANKS; by++) {
            final int rank = by;
            all.sort((a, b) -> Double.compare(a.off[rank], b.off[rank]));
            int most = (by + 1) * width / RANKS;
            Node last = null;
            for (int k = 0; k < all.size() && kept.size() < most; k++) {
                Node node = all.get(k);
                if (!node.kept && (last == null || !last.same(node))) {
                    node.kept = true;
                    kept.add(node);
                }
                last = node;
            }
        }
        return kept;
    }

    private float target(int i, int cell) {
        return cell == 0 ? yaws[i] : (float) (yaws[i] + cell * FacingTurn.CELL);
    }

    private void tick(FastPlayer p, int i) {
        movement.world(later == null ? world : later[Math.min(i, later.length - 1)]);
        movement.tick(p, keys[i]);
        left--;
    }
}
