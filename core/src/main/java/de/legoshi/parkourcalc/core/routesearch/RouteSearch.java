package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.InputRow.Key;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RouteSearch {

    public enum Status { RUNNING, FOUND, EXHAUSTED, LIMIT, CANCELLED }

    public interface Patches {
        Patches NONE = new Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return Collections.emptyList();
            }
        };

        List<BlockPatch> at(int row);
    }

    private static final Comparator<Node> BY_SCORE = new Comparator<Node>() {
        @Override
        public int compare(Node a, Node b) {
            int c = Double.compare(a.score, b.score);
            if (c != 0) return c;
            return Long.compare(a.seq, b.seq);
        }
    };

    private final Simulator sim;
    private final RouteGoal goal;
    private final RouteSearchConfig config;
    private final List<RouteAction> actions;
    private final InputRow scratch;
    private final InputRow template;
    private final int startRow;
    private final Patches patches;
    private final double floorY;
    private final Set<Cell> visited = new HashSet<Cell>();
    private final Map<Long, Integer> spreadSeen = new HashMap<Long, Integer>();

    private List<Node> layer = new ArrayList<Node>();
    private Map<Cell, Node> next = new HashMap<Cell, Node>();
    private int layerIndex;
    private int depth;
    private Node goalHit;
    private Status status = Status.RUNNING;
    private Node found;
    private long seq;
    private long expanded;
    private long simTicks;
    private long elapsedNanos;
    private volatile boolean cancelRequested;

    public RouteSearch(Simulator sim, Checkpoint start, int startRow, InputRow template,
                       RouteGoal goal, RouteSearchConfig config, Patches patches) {
        this.sim = sim;
        this.goal = goal;
        this.config = config;
        this.actions = config.actions();
        this.template = template;
        this.startRow = startRow;
        this.patches = patches == null ? Patches.NONE : patches;
        this.scratch = new InputRow();
        if (template != null) {
            scratch.copyEffectsFrom(template);
            scratch.setHotbarSlot(template.getHotbarSlot());
        }
        sim.restoreCheckpoint(start);
        RouteProbe probe = RouteProbe.read(sim);
        this.floorY = probe.position.y - config.maxDrop;
        Node root = new Node(start, null, null, 0f, 0.0, probe, seq++);
        if (goal.reached(probe)) {
            found = root;
            status = Status.FOUND;
        } else if (config.maxTicks <= 0) {
            status = Status.EXHAUSTED;
        } else {
            layer.add(root);
            visited.add(cellOf(probe));
        }
    }

    public Status status() {
        return status;
    }

    public void cancel() {
        cancelRequested = true;
    }

    public long expanded() {
        return expanded;
    }

    public long simTicks() {
        return simTicks;
    }

    public int depth() {
        return depth;
    }

    public int layerSize() {
        return layer.size();
    }

    public long elapsedNanos() {
        return elapsedNanos;
    }

    public int bestTicks() {
        return found == null ? -1 : chainLength(found);
    }

    public Status step(long budgetNanos) {
        if (status != Status.RUNNING) return status;
        long begin = System.nanoTime();
        long end = begin + budgetNanos;
        try {
            while (status == Status.RUNNING) {
                if (cancelRequested) {
                    status = Status.CANCELLED;
                    break;
                }
                if (layerIndex < layer.size()) {
                    expand(layer.get(layerIndex++));
                    if (System.nanoTime() >= end) break;
                    continue;
                }
                advance();
            }
        } finally {
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.onPassEnd();
            elapsedNanos += System.nanoTime() - begin;
        }
        return status;
    }

    public Status run(long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        while (status == Status.RUNNING) {
            long left = end - System.nanoTime();
            if (left <= 0) break;
            step(Math.min(left, 50_000_000L));
        }
        return status;
    }

    public List<InputRow> rows() {
        if (found == null) return Collections.emptyList();
        List<Node> chain = new ArrayList<Node>();
        for (Node n = found; n.parent != null; n = n.parent) {
            chain.add(n);
        }
        Collections.reverse(chain);
        List<InputRow> out = new ArrayList<InputRow>();
        for (Node n : chain) {
            out.add(buildRow(n.action.keys(), n.yawDelta));
        }
        return out;
    }

    private static int chainLength(Node n) {
        int len = 0;
        for (Node c = n; c.parent != null; c = c.parent) len++;
        return len;
    }

    private void advance() {
        layer = Collections.emptyList();
        layerIndex = 0;
        if (goalHit != null) {
            found = goalHit;
            status = Status.FOUND;
            return;
        }
        depth++;
        if (next.isEmpty() || depth >= config.maxTicks) {
            next = new HashMap<Cell, Node>();
            status = Status.EXHAUSTED;
            return;
        }
        List<Node> candidates = new ArrayList<Node>(next.values());
        next = new HashMap<Cell, Node>();
        Collections.sort(candidates, BY_SCORE);
        Map<Long, Integer> spread = new HashMap<Long, Integer>();
        List<Node> chosen = new ArrayList<Node>();
        int greedy = (int) Math.round(config.beamWidth * (1.0 - config.noveltyShare));
        List<Node> rest = new ArrayList<Node>();
        for (Node n : candidates) {
            if (chosen.size() < greedy && admit(n, spread)) {
                chosen.add(n);
            } else {
                rest.add(n);
            }
        }
        Collections.sort(rest, new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                int c = Integer.compare(timesSeen(a), timesSeen(b));
                if (c != 0) return c;
                return BY_SCORE.compare(a, b);
            }
        });
        for (Node n : rest) {
            if (chosen.size() < config.beamWidth && admit(n, spread)) {
                chosen.add(n);
            } else {
                n.checkpoint = null;
            }
        }
        for (Node n : chosen) {
            visited.add(n.cell);
            Long key = spreadKey(n.probe);
            Integer seen = spreadSeen.get(key);
            spreadSeen.put(key, seen == null ? 1 : seen + 1);
        }
        layer = chosen;
        layerIndex = 0;
    }

    private InputRow buildRow(Set<Key> keys, float yawDelta) {
        InputRow row = new InputRow();
        if (template != null) {
            row.copyEffectsFrom(template);
            row.setHotbarSlot(template.getHotbarSlot());
        }
        for (Key k : keys) row.setKeyActive(k, true);
        row.setYaw(yawDelta == 0f ? null : Float.valueOf(yawDelta));
        return row;
    }

    private void expand(Node n) {
        expanded++;
        Checkpoint cp = n.checkpoint;
        n.checkpoint = null;
        int row = startRow + depth;
        for (RouteAction a : actions) {
            float delta = a.facesGoal() ? faceGoalDelta(n.probe) : a.turn();
            if (a.facesGoal() && Math.abs(delta) < 0.5f) continue;
            sim.restoreCheckpoint(cp);
            setScratch(a.keys(), delta);
            sim.setBlockPatches(patches.at(row));
            sim.applyInput(scratch);
            sim.tick();
            simTicks++;
            RouteProbe p = RouteProbe.read(sim);
            double turnCost = n.turnCost + Math.abs(delta) * config.turnCostPerDegree;
            if (goal.reached(p)) {
                if (goalHit == null || turnCost < goalHit.turnCost) {
                    goalHit = new Node(null, n, a, delta, turnCost, p, seq++);
                }
                continue;
            }
            if (p.position.y < floorY) continue;
            Cell c = cellOf(p);
            if (visited.contains(c)) continue;
            Node prev = next.get(c);
            if (prev != null && prev.turnCost <= turnCost) continue;
            Node child = new Node(sim.saveCheckpoint(), n, a, delta, turnCost, p, seq++);
            child.cell = c;
            child.score = lowerBound(p) + turnCost;
            if (prev != null) prev.checkpoint = null;
            next.put(c, child);
        }
    }

    private boolean admit(Node n, Map<Long, Integer> spread) {
        Long key = spreadKey(n.probe);
        Integer count = spread.get(key);
        int c = count == null ? 0 : count;
        if (c >= config.perSpreadCell) return false;
        spread.put(key, c + 1);
        return true;
    }

    private int timesSeen(Node n) {
        Integer seen = spreadSeen.get(spreadKey(n.probe));
        return seen == null ? 0 : seen;
    }

    private long spreadKey(RouteProbe p) {
        long x = (long) Math.floor(p.position.x / config.spreadCell) & 0x1FFFFF;
        long y = (long) Math.floor(p.position.y / config.spreadCell) & 0xFFFFF;
        long z = (long) Math.floor(p.position.z / config.spreadCell) & 0x1FFFFF;
        return (x << 42) | (z << 21) | (y << 1) | (p.onGround ? 1L : 0L);
    }

    private void setScratch(Set<Key> keys, float yawDelta) {
        for (Key k : Key.ALL) scratch.setKeyActive(k, keys.contains(k));
        scratch.setYaw(yawDelta == 0f ? null : Float.valueOf(yawDelta));
    }

    private float faceGoalDelta(RouteProbe p) {
        AABB r = goal.region();
        double dx = (r.min.x + r.max.x) * 0.5 - p.position.x;
        double dz = (r.min.z + r.max.z) * 0.5 - p.position.z;
        if (dx * dx + dz * dz < 1.0e-8) return 0f;
        double want = StrictMath.toDegrees(StrictMath.atan2(-dx, dz));
        return (float) wrapDegrees(want - p.yaw);
    }

    static double wrapDegrees(double d) {
        double w = d % 360.0;
        if (w >= 180.0) w -= 360.0;
        if (w < -180.0) w += 360.0;
        return w;
    }

    double lowerBound(RouteProbe p) {
        AABB r = goal.region();
        Vec3dCore pos = p.position;
        double gx = gap(pos.x, r.min.x - RouteProbe.HALF_WIDTH, r.max.x + RouteProbe.HALF_WIDTH);
        double gz = gap(pos.z, r.min.z - RouteProbe.HALF_WIDTH, r.max.z + RouteProbe.HALF_WIDTH);
        double horizontal = Math.sqrt(gx * gx + gz * gz);
        double up = Math.max(0.0, r.min.y - RouteProbe.HEIGHT - pos.y);
        if (r.min.y == r.max.y) up = Math.max(0.0, r.min.y - pos.y);
        return horizontal / config.topHorizontalSpeed + up / config.topClimbSpeed;
    }

    private static double gap(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    private Cell cellOf(RouteProbe p) {
        Vec3dCore pos = p.position;
        Vec3dCore vel = p.velocity;
        int flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.sneaking ? 4 : 0) | (p.medium.ordinal() << 3);
        return new Cell(
                (int) Math.floor(pos.x / config.cellSize),
                (int) Math.floor(pos.y / config.cellSize),
                (int) Math.floor(pos.z / config.cellSize),
                (int) Math.floor(vel.x / config.horizontalVelocityCell),
                (int) Math.floor(vel.y / config.verticalVelocityCell),
                (int) Math.floor(vel.z / config.horizontalVelocityCell),
                flags);
    }

    private static final class Node {
        Checkpoint checkpoint;
        final Node parent;
        final RouteAction action;
        final float yawDelta;
        final double turnCost;
        final RouteProbe probe;
        final long seq;
        Cell cell;
        double score;

        Node(Checkpoint checkpoint, Node parent, RouteAction action, float yawDelta, double turnCost,
             RouteProbe probe, long seq) {
            this.checkpoint = checkpoint;
            this.parent = parent;
            this.action = action;
            this.yawDelta = yawDelta;
            this.turnCost = turnCost;
            this.probe = probe;
            this.seq = seq;
        }
    }

    private static final class Cell {
        final int x;
        final int y;
        final int z;
        final int vx;
        final int vy;
        final int vz;
        final int flags;
        final int hash;

        Cell(int x, int y, int z, int vx, int vy, int vz, int flags) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.flags = flags;
            int h = x;
            h = 31 * h + y;
            h = 31 * h + z;
            h = 31 * h + vx;
            h = 31 * h + vy;
            h = 31 * h + vz;
            h = 31 * h + flags;
            this.hash = h;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Cell)) return false;
            Cell c = (Cell) o;
            return x == c.x && y == c.y && z == c.z && vx == c.vx && vy == c.vy && vz == c.vz && flags == c.flags;
        }
    }
}
