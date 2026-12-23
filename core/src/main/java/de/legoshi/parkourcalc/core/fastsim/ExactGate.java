package de.legoshi.parkourcalc.core.fastsim;

import java.util.Map;
import java.util.TreeMap;

final class ExactGate {

    static final double REST = (0.0D - 0.08D) * 0.9800000190734863D;
    private static final double LEVEL = 1.0e-9;

    final ProofSearch.Goal top;
    ProofSearch.Goal banned;
    ProofSearch.Goal[] barred = {};
    ProofSearch.Goal pinned;
    int pinTick = -1;
    final TreeMap<Integer, ProofSearch.Goal> pins = new TreeMap<Integer, ProofSearch.Goal>();
    int only = -1;
    final Map<Integer, double[]> heights = new TreeMap<Integer, double[]>();
    final Map<Integer, double[]> allowed = new TreeMap<Integer, double[]>();
    private Map<Integer, TreeMap<Double, ProofSet>> now = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
    private Map<Integer, TreeMap<Double, ProofSet>> whole;
    private boolean strange;

    ExactGate(ProofSearch.Goal top) {
        this.top = top;
    }

    static ExactGate pinned(ExactGate from) {
        if (from == null || from.pins.isEmpty() && from.heights.isEmpty() && from.allowed.isEmpty() && from.only < 0) return null;
        ExactGate out = new ExactGate(null);
        out.pins.putAll(from.pins);
        out.heights.putAll(from.heights);
        out.allowed.putAll(from.allowed);
        out.only = from.only;
        out.banned = from.banned;
        out.barred = from.barred;
        return out;
    }

    boolean due(int tick) {
        return (only < 0 || tick == only) && (pins.isEmpty() || tick > pins.lastKey());
    }

    synchronized void begin() {
        now = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
        strange = false;
    }

    synchronized void end(boolean complete) {
        if (complete && !strange) whole = now;
    }

    synchronized Map<Integer, TreeMap<Double, ProofSet>> arrivals() {
        return whole;
    }

    private static boolean on(ProofSearch.Goal top, ProofNode node, double low, double high) {
        return node.ground && top.y >= low - LEVEL && top.y <= high + LEVEL;
    }

    private static boolean inside(ProofSearch.Goal top, ProofNode node, double low, double high) {
        return high - low < LEVEL && node.set.support(1, 0, 0) <= top.maxX && -node.set.support(-1, 0, 0) >= top.minX
                && node.set.support(0, 1, 0) <= top.maxZ && -node.set.support(0, -1, 0) >= top.minZ;
    }

    boolean bans(ProofNode node, double low, double high) {
        for (ProofSearch.Goal b : barred) if (on(b, node, low, high) && inside(b, node, low, high)) return true;
        return banned != null && on(banned, node, low, high) && inside(banned, node, low, high);
    }

    ProofNode pin(ProofNode node, double low, double high) {
        double[] level = heights.get(node.tick);
        if (level != null && (high < level[0] || low > level[1])) return null;
        double[] kept = allowed.get(node.tick);
        if (kept != null) {
            boolean any = false;
            for (int i = 0; i < kept.length; i += 2) any |= high >= kept[i] && low <= kept[i + 1];
            if (!any) return null;
        }
        ProofSearch.Goal here = pinned != null && node.tick == pinTick ? pinned : pins.get(node.tick);
        if (here == null) return node;
        if (!on(here, node, low, high)) return null;
        ProofSet part = node.set.cutPlace(ProofSet.X, here.minX, here.maxX);
        if (part != null) part = part.cutPlace(ProofSet.Z, here.minZ, here.maxZ);
        if (part == null || part.empty()) return null;
        ProofTiles.Tile own = node.tile == null ? new ProofTiles.Tile(-1, here.minX, here.maxX, here.minZ, here.maxZ)
                : new ProofTiles.Tile(node.tile.id, Math.max(node.tile.x0, here.minX), Math.min(node.tile.x1, here.maxX), Math.max(node.tile.z0, here.minZ), Math.min(node.tile.z1, here.maxZ));
        return new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, node.gait, part, own);
    }

    boolean take(ProofNode node, double low, double high, double slowest, double fastest) {
        if (top == null || !on(top, node, low, high)) return false;
        ProofSet part = node.set.cutPlace(ProofSet.X, top.minX, top.maxX);
        if (part != null) part = part.cutPlace(ProofSet.Z, top.minZ, top.maxZ);
        if (part == null || part.empty()) return false;
        boolean single = fastest - slowest < LEVEL;
        ProofSet usual = part.in(ExactSetShape.USUAL);
        synchronized (this) {
            strange |= !single;
            TreeMap<Double, ProofSet> tick = now.get(node.tick);
            if (tick == null) now.put(node.tick, tick = new TreeMap<Double, ProofSet>());
            ProofSet known = tick.get(node.vy);
            if (known == null) tick.put(node.vy, usual.copy());
            else known.join(usual);
        }
        return single && inside(top, node, low, high);
    }
}
