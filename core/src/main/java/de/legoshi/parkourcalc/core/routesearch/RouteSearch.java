package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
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
import java.util.LinkedHashMap;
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
    private final Set<Long> seenAreas = new HashSet<Long>();
    private final Map<Long, Integer> areaVisits = new HashMap<Long, Integer>();
    private final List<RouteProbe> referenceProbes = new ArrayList<RouteProbe>();
    private final List<Double> referenceTurn = new ArrayList<Double>();
    private final List<ReferenceSample> referenceSamples = new ArrayList<ReferenceSample>();
    private int referenceGoalTick = -1;
    private RouteProbe layerBest;
    private double layerBestScore = Double.NaN;

    private List<Node> layer = new ArrayList<Node>();
    private Map<Cell, Node> next = new HashMap<Cell, Node>();
    private final Map<Integer, Map<Cell, Node>> later = new HashMap<Integer, Map<Cell, Node>>();
    private final List<RouteAction> holds;
    private List<Node> lastCandidates = Collections.emptyList();
    private int layerIndex;
    private int depth;
    private Node goalHit;
    private volatile Status status = Status.RUNNING;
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
        this.holds = config.holdActions();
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
        Node root = new Node(start, null, null, 0f, 0.0, probe, seq++, 1);
        if (config.reference != null && !config.reference.isEmpty()) {
            traceReference(start, config.reference);
        }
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

    public List<RouteProbe> layerProbes() {
        List<Node> nodes = layer;
        List<RouteProbe> out = new ArrayList<RouteProbe>(nodes.size());
        for (Node n : nodes) out.add(n.probe);
        return out;
    }

    public double[] candidateStats(Medium medium) {
        int count = 0;
        double best = Double.POSITIVE_INFINITY;
        for (Node n : lastCandidates) {
            if (n.probe.medium != medium) continue;
            count++;
            best = Math.min(best, n.score);
        }
        return new double[]{lastCandidates.size(), count, best};
    }

    public RouteProbe layerBest() {
        return layerBest;
    }

    public double layerBestScore() {
        return layerBestScore;
    }

    public int referenceGoalTick() {
        return referenceGoalTick;
    }

    public List<RouteProbe> referenceProbes() {
        return Collections.unmodifiableList(referenceProbes);
    }

    public List<ReferenceSample> referenceSamples() {
        return Collections.unmodifiableList(referenceSamples);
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
            int creep = n.hold - n.climbAfter;
            for (int i = 1; i < creep; i++) out.add(buildRow(n.action.keys(), 0f));
            for (int i = 0; i < n.climbAfter; i++) out.add(buildRow(RouteAction.combo(Key.W), 0f));
        }
        return out;
    }

    private static int chainLength(Node n) {
        int len = 0;
        for (Node c = n; c.parent != null; c = c.parent) len += c.hold;
        return len;
    }

    private void advance() {
        layer = Collections.emptyList();
        layerIndex = 0;
        if (goalHit != null && chainLength(goalHit) <= depth + 1) {
            found = goalHit;
            status = Status.FOUND;
            return;
        }
        depth++;
        Map<Cell, Node> due = later.remove(depth);
        if (due != null) {
            for (Map.Entry<Cell, Node> e : due.entrySet()) {
                Node prev = next.get(e.getKey());
                if (prev == null || e.getValue().turnCost < prev.turnCost) {
                    if (prev != null) prev.checkpoint = null;
                    next.put(e.getKey(), e.getValue());
                }
            }
        }
        if (goalHit != null && chainLength(goalHit) <= depth) {
            found = goalHit;
            status = Status.FOUND;
            return;
        }
        if ((next.isEmpty() && later.isEmpty()) || depth >= config.maxTicks) {
            next = new HashMap<Cell, Node>();
            if (goalHit != null) {
                found = goalHit;
                status = Status.FOUND;
                return;
            }
            status = Status.EXHAUSTED;
            return;
        }
        List<Node> candidates = new ArrayList<Node>(next.values());
        lastCandidates = candidates;
        next = new HashMap<Cell, Node>();
        Collections.sort(candidates, BY_SCORE);
        List<Node> chosen = new ArrayList<Node>();
        int novelSlots = (int) Math.round(config.beamWidth * config.noveltyShare);
        Set<Long> novelTaken = new HashSet<Long>();
        for (Node n : candidates) {
            if (chosen.size() >= novelSlots) break;
            Long key = noveltyKey(n.probe);
            if (seenAreas.contains(key) || !novelTaken.add(key)) continue;
            n.chosen = true;
            chosen.add(n);
        }
        Map<Long, List<Node>> groups = new LinkedHashMap<Long, List<Node>>();
        for (Node n : candidates) {
            if (n.chosen) continue;
            Long key = spreadKey(n.probe);
            List<Node> group = groups.get(key);
            if (group == null) {
                group = new ArrayList<Node>();
                groups.put(key, group);
            }
            group.add(n);
        }
        double bestScore = candidates.isEmpty() ? 0.0 : candidates.get(0).score;
        List<List<Node>> near = new ArrayList<List<Node>>();
        List<List<Node>> far = new ArrayList<List<Node>>();
        for (List<Node> group : groups.values()) {
            if (group.get(0).score <= bestScore + config.groupMargin) {
                near.add(group);
            } else {
                far.add(group);
            }
        }
        roundRobin(near, chosen);
        roundRobin(far, chosen);
        double cutoff = Double.NaN;
        Set<Long> areas = new HashSet<Long>();
        for (Node n : chosen) {
            n.chosen = true;
            visited.add(n.cell);
            areas.add(spreadKey(n.probe));
            seenAreas.add(noveltyKey(n.probe));
            if (Double.isNaN(cutoff) || n.score > cutoff) cutoff = n.score;
        }
        for (Node n : candidates) {
            if (!n.chosen) n.checkpoint = null;
        }
        for (Long area : areas) {
            Integer seen = areaVisits.get(area);
            areaVisits.put(area, seen == null ? 1 : seen + 1);
        }
        Collections.sort(chosen, BY_SCORE);
        layer = chosen;
        layerIndex = 0;
        layerBest = chosen.isEmpty() ? null : chosen.get(0).probe;
        layerBestScore = chosen.isEmpty() ? Double.NaN : chosen.get(0).score;
        sampleReference(candidates, chosen, cutoff);
    }

    private void roundRobin(List<List<Node>> groups, List<Node> chosen) {
        for (int round = 0; chosen.size() < config.beamWidth; round++) {
            boolean any = false;
            for (List<Node> group : groups) {
                if (round >= group.size()) continue;
                any = true;
                if (chosen.size() < config.beamWidth) chosen.add(group.get(round));
            }
            if (!any) break;
        }
    }

    private void traceReference(Checkpoint start, List<InputRow> rows) {
        sim.restoreCheckpoint(start);
        double turn = 0.0;
        try {
            for (int i = 0; i < rows.size(); i++) {
                InputRow r = rows.get(i);
                sim.setBlockPatches(patches.at(startRow + i));
                sim.applyInput(r);
                sim.tick();
                Float yaw = r.getYaw();
                if (yaw != null && !r.isYawLocked()) turn += Math.abs(yaw) * config.turnCostPerDegree;
                RouteProbe p = RouteProbe.read(sim);
                referenceProbes.add(p);
                referenceTurn.add(turn);
                if (goal.reached(p)) {
                    referenceGoalTick = i + 1;
                    break;
                }
            }
        } finally {
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.restoreCheckpoint(start);
        }
    }

    private void sampleReference(List<Node> candidates, List<Node> chosen, double cutoff) {
        int index = depth - 1;
        if (index < 0 || index >= referenceProbes.size()) return;
        RouteProbe ref = referenceProbes.get(index);
        double refScore = estimate(ref) + referenceTurn.get(index);
        int rank = 0;
        for (Node n : candidates) {
            if (n.score < refScore) rank++;
        }
        double nearest = Double.POSITIVE_INFINITY;
        for (Node n : chosen) {
            double dx = n.probe.position.x - ref.position.x;
            double dy = n.probe.position.y - ref.position.y;
            double dz = n.probe.position.z - ref.position.z;
            nearest = Math.min(nearest, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        referenceSamples.add(new ReferenceSample(depth, ref, refScore, rank, candidates.size(), chosen.size(),
                cutoff, nearest));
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
        expandHolds(n, cp);
        expandLadderApproach(n, cp);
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
                if (goalHit == null || chainLength(goalHit) > depth + 1 || turnCost < goalHit.turnCost) {
                    goalHit = new Node(null, n, a, delta, turnCost, p, seq++, 1);
                }
                continue;
            }
            if (p.position.y < floorY) continue;
            Cell c = cellOf(p);
            if (visited.contains(c)) continue;
            Node prev = next.get(c);
            if (prev != null && prev.turnCost <= turnCost) continue;
            Node child = new Node(sim.saveCheckpoint(), n, a, delta, turnCost, p, seq++, 1);
            child.cell = c;
            child.score = estimate(p) + turnCost + config.revisitCost * visits(p);
            if (prev != null) prev.checkpoint = null;
            next.put(c, child);
        }
    }

    private void expandHolds(Node n, Checkpoint cp) {
        for (RouteAction a : holds) {
            float delta = a.facesGoal() ? faceGoalDelta(n.probe) : a.turn();
            for (int ticks : config.holdTicks) {
                if (depth + ticks > config.maxTicks) continue;
                sim.restoreCheckpoint(cp);
                RouteProbe p = null;
                boolean dead = false;
                for (int t = 0; t < ticks; t++) {
                    setScratch(a.keys(), t == 0 ? delta : 0f);
                    sim.setBlockPatches(patches.at(startRow + depth + t));
                    sim.applyInput(scratch);
                    sim.tick();
                    simTicks++;
                    p = RouteProbe.read(sim);
                    if (goal.reached(p)) {
                        double turnCost = n.turnCost + Math.abs(delta) * config.turnCostPerDegree;
                        int length = chainLength(n) + t + 1;
                        if (goalHit == null || length < chainLength(goalHit)
                                || (length == chainLength(goalHit) && turnCost < goalHit.turnCost)) {
                            goalHit = new Node(null, n, a, delta, turnCost, p, seq++, t + 1);
                        }
                        dead = true;
                        break;
                    }
                    if (p.position.y < floorY) {
                        dead = true;
                        break;
                    }
                }
                if (dead) continue;
                Cell c = cellOf(p);
                if (visited.contains(c)) continue;
                int at = depth + ticks;
                Map<Cell, Node> bucket = later.get(at);
                if (bucket == null) {
                    bucket = new HashMap<Cell, Node>();
                    later.put(at, bucket);
                }
                double turnCost = n.turnCost + Math.abs(delta) * config.turnCostPerDegree;
                Node prev = bucket.get(c);
                if (prev != null && prev.turnCost <= turnCost) continue;
                Node child = new Node(sim.saveCheckpoint(), n, a, delta, turnCost, p, seq++, ticks);
                child.cell = c;
                child.score = estimate(p) + turnCost + config.revisitCost * visits(p);
                if (prev != null) prev.checkpoint = null;
                bucket.put(c, child);
            }
        }
    }


    private void expandLadderApproach(Node n, Checkpoint cp) {
        if (config.ladderApproachTicks <= 0 || config.field == null || !config.allowSneak) return;
        if (n.probe.medium != Medium.LADDER || n.probe.wallCollision) return;
        int[] wall = config.field.climbWall(n.probe.position);
        if (wall == null) return;
        for (double heading : approachHeadings(wall, n.probe.velocity)) {
            for (int side = -1; side <= 1; side++) {
                Set<Key> creep = side == 0 ? RouteAction.combo(Key.W, Key.SNEAK)
                        : side > 0 ? RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK)
                        : RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK);
                float delta = (float) wrapDegrees(heading + 45.0 * side - n.probe.yaw);
                creepAndClimb(n, cp, creep, delta);
            }
        }
    }

    private List<Double> approachHeadings(int[] wall, Vec3dCore velocity) {
        List<Double> out = new ArrayList<Double>();
        out.add(StrictMath.toDegrees(StrictMath.atan2(-wall[0], wall[1])));
        double toward = velocity.x * wall[0] + velocity.z * wall[1];
        double ax = velocity.x - toward * wall[0];
        double az = velocity.z - toward * wall[1];
        double along = StrictMath.sqrt(ax * ax + az * az);
        if (along < 1.0e-4) return out;
        ax /= along;
        az /= along;
        for (double k : config.ladderCounterDrift) {
            out.add(StrictMath.toDegrees(StrictMath.atan2(-(wall[0] - k * ax), wall[1] - k * az)));
        }
        return out;
    }

    private void creepAndClimb(Node n, Checkpoint cp, Set<Key> creep, float delta) {
        RouteAction action = new RouteAction(creep, delta);
        sim.restoreCheckpoint(cp);
        RouteProbe p = null;
        int ticks = 0;
        boolean contact = false;
        while (ticks < config.ladderApproachTicks && depth + ticks < config.maxTicks) {
            setScratch(creep, ticks == 0 ? delta : 0f);
            sim.setBlockPatches(patches.at(startRow + depth + ticks));
            sim.applyInput(scratch);
            sim.tick();
            simTicks++;
            ticks++;
            p = RouteProbe.read(sim);
            if (p.medium != Medium.LADDER) break;
            if (p.wallCollision) {
                contact = true;
                break;
            }
        }
        if (!contact) return;
        Checkpoint atWall = sim.saveCheckpoint();
        Set<Key> climb = RouteAction.combo(Key.W);
        for (int extra : config.ladderClimbTicks) {
            if (depth + ticks + extra > config.maxTicks) continue;
            sim.restoreCheckpoint(atWall);
            RouteProbe q = p;
            for (int t = 0; t < extra; t++) {
                setScratch(climb, 0f);
                sim.setBlockPatches(patches.at(startRow + depth + ticks + t));
                sim.applyInput(scratch);
                sim.tick();
                simTicks++;
                q = RouteProbe.read(sim);
            }
            Node child = offerLater(n, action, delta, ticks + extra, n.turnCost + Math.abs(delta) * config.turnCostPerDegree, q);
            if (child != null) child.climbAfter = extra;
        }
    }

    private Node offerLater(Node n, RouteAction action, float delta, int total, double turnCost, RouteProbe p) {
        Node child = new Node(sim.saveCheckpoint(), n, action, delta, turnCost, p, seq++, total);
        if (goal.reached(p)) {
            child.checkpoint = null;
            int length = chainLength(n) + total;
            if (goalHit == null || length < chainLength(goalHit)) goalHit = child;
            return child;
        }
        Cell c = cellOf(p);
        if (visited.contains(c)) return null;
        int at = depth + total;
        Map<Cell, Node> bucket = later.get(at);
        if (bucket == null) {
            bucket = new HashMap<Cell, Node>();
            later.put(at, bucket);
        }
        Node prev = bucket.get(c);
        if (prev != null && prev.turnCost <= turnCost) return null;
        child.cell = c;
        child.score = estimate(p) + turnCost + config.revisitCost * visits(p);
        if (prev != null) prev.checkpoint = null;
        bucket.put(c, child);
        return child;
    }

    private int visits(RouteProbe p) {
        Integer seen = areaVisits.get(spreadKey(p));
        return seen == null ? 0 : seen;
    }

    private long noveltyKey(RouteProbe p) {
        long x = (long) Math.floor(p.position.x / config.noveltyCell) & 0x1FFFFF;
        long z = (long) Math.floor(p.position.z / config.noveltyCell) & 0x1FFFFF;
        long y = (long) Math.floor(p.position.y / config.noveltyCell) & 0xFFFFL;
        long medium = p.medium.ordinal() & 0xFL;
        return (x << 43) | (z << 22) | (y << 6) | (medium << 2) | (p.wallCollision ? 2L : 0L) | (p.onGround ? 1L : 0L);
    }

    private long spreadKey(RouteProbe p) {
        long x = (long) Math.floor(p.position.x / config.spreadCell) & 0x1FFFFF;
        long z = (long) Math.floor(p.position.z / config.spreadCell) & 0x1FFFFF;
        long y = (long) Math.floor(p.position.y / config.spreadCell) & 0xFFFFL;
        long medium = p.medium.ordinal() & 0xFL;
        return (x << 43) | (z << 22) | (y << 6) | (medium << 2) | (p.wallCollision ? 2L : 0L) | (p.onGround ? 1L : 0L);
    }

    private void setScratch(Set<Key> keys, float yawDelta) {
        for (Key k : Key.ALL) scratch.setKeyActive(k, keys.contains(k));
        scratch.setYaw(yawDelta == 0f ? null : Float.valueOf(yawDelta));
    }

    private float faceGoalDelta(RouteProbe p) {
        AABB r = goal.region();
        double dx = clamp(p.position.x, r.min.x, r.max.x) - p.position.x;
        double dz = clamp(p.position.z, r.min.z, r.max.z) - p.position.z;
        double[] waypoint = config.field != null && config.useField ? config.field.waypoint(p) : null;
        if (waypoint != null) {
            dx = waypoint[0] - p.position.x;
            dz = waypoint[1] - p.position.z;
        }
        if (dx * dx + dz * dz < 1.0e-8) return 0f;
        double want = StrictMath.toDegrees(StrictMath.atan2(-dx, dz));
        return (float) wrapDegrees(want - p.yaw);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    static double wrapDegrees(double d) {
        double w = d % 360.0;
        if (w >= 180.0) w -= 360.0;
        if (w < -180.0) w += 360.0;
        return w;
    }

    double estimate(RouteProbe p) {
        double straight = lowerBound(p);
        DistanceField field = config.field;
        if (field == null || !config.useField) return straight;
        double v = field.distance(p);
        if (Double.isNaN(v)) return straight + field.maxFinite();
        if (Double.isInfinite(v)) return straight + field.maxFinite() + config.unreachableCost;
        return Math.max(v, straight);
    }

    double lowerBound(RouteProbe p) {
        AABB r = goal.region();
        Vec3dCore pos = p.position;
        double gx = gap(pos.x, r.min.x, r.max.x);
        double gz = gap(pos.z, r.min.z, r.max.z);
        double horizontal = Math.sqrt(gx * gx + gz * gz);
        double up = Math.max(0.0, r.min.y - pos.y);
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

    public static final class ReferenceSample {
        public final int depth;
        public final RouteProbe reference;
        public final double score;
        public final int rank;
        public final int candidates;
        public final int kept;
        public final double greedyCutoff;
        public final double nearestKept;

        ReferenceSample(int depth, RouteProbe reference, double score, int rank, int candidates, int kept,
                        double greedyCutoff, double nearestKept) {
            this.depth = depth;
            this.reference = reference;
            this.score = score;
            this.rank = rank;
            this.candidates = candidates;
            this.kept = kept;
            this.greedyCutoff = greedyCutoff;
            this.nearestKept = nearestKept;
        }
    }

    private static final class Node {
        Checkpoint checkpoint;
        final Node parent;
        final RouteAction action;
        final float yawDelta;
        final double turnCost;
        final RouteProbe probe;
        final long seq;
        final int hold;
        int climbAfter;
        Cell cell;
        double score;
        boolean chosen;

        Node(Checkpoint checkpoint, Node parent, RouteAction action, float yawDelta, double turnCost,
             RouteProbe probe, long seq, int hold) {
            this.checkpoint = checkpoint;
            this.parent = parent;
            this.action = action;
            this.yawDelta = yawDelta;
            this.turnCost = turnCost;
            this.probe = probe;
            this.seq = seq;
            this.hold = hold;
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
