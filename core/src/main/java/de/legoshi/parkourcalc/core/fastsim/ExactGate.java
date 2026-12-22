package de.legoshi.parkourcalc.core.fastsim;

import java.util.Map;
import java.util.TreeMap;

final class ExactGate {

    static final double REST = (0.0D - 0.08D) * 0.9800000190734863D;
    private static final double LEVEL = 1.0e-9;

    final ProofSearch.Goal top;
    private Map<Integer, ProofSet> now = new TreeMap<Integer, ProofSet>();
    private Map<Integer, ProofSet> whole;
    private boolean strange;

    ExactGate(ProofSearch.Goal top) {
        this.top = top;
    }

    synchronized void begin() {
        now = new TreeMap<Integer, ProofSet>();
        strange = false;
    }

    synchronized void end(boolean complete) {
        if (complete && !strange) whole = now;
    }

    synchronized Map<Integer, ProofSet> arrivals() {
        return whole;
    }

    boolean take(ProofNode node, double low, double high, double slowest, double fastest) {
        if (!node.ground || top.y < low - LEVEL || top.y > high + LEVEL) return false;
        ProofSet part = node.set.cutPlace(ProofSet.X, top.minX, top.maxX);
        if (part != null) part = part.cutPlace(ProofSet.Z, top.minZ, top.maxZ);
        if (part == null || part.empty()) return false;
        boolean still = Math.abs(slowest - REST) < LEVEL && Math.abs(fastest - REST) < LEVEL;
        ProofSet usual = part.in(ExactSetShape.USUAL);
        synchronized (this) {
            strange |= !still;
            ProofSet known = now.get(node.tick);
            if (known == null) now.put(node.tick, usual.copy());
            else known.join(usual);
        }
        return still && high - low < LEVEL && node.set.support(1, 0, 0) <= top.maxX && -node.set.support(-1, 0, 0) >= top.minX
                && node.set.support(0, 1, 0) <= top.maxZ && -node.set.support(0, -1, 0) >= top.minZ;
    }
}
