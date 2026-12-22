package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class ExactBack {

    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    private static final double STEP = 0.6F;
    private static final double SINE = 1.00006;
    private static final double AIR_KEEP = 0.91F;
    private static final double AIR_PUSH = 0.0260000006 * SINE + 1.0e-7;
    private static final double SNEAK = Math.sqrt(2.0) * 0.3 * 0.98 * 1.00001;
    private static final double SPRINT = 1.0D + 0.30000001192092896D;
    private static final double LEAP = 0.42F;
    private static final double LOOSE = 1.0e-6;
    private static final int ANY = -1;

    private static final class Wall {
        final int axis;
        final double at;
        final double from;
        final double to;

        Wall(int axis, double at, double from, double to) {
            this.axis = axis;
            this.at = at;
            this.from = from;
            this.to = to;
        }
    }

    private static final class Target {
        final double low;
        final double high;
        final double vy;
        final boolean ground;
        final int gait;
        final double[] need;
        List<Wall> walls;

        Target(double low, double high, double vy, boolean ground, int gait, double[] need) {
            this.gait = gait;
            this.low = low;
            this.high = high;
            this.vy = vy;
            this.ground = ground;
            this.need = need;
        }
    }

    private final ProofRules rules;
    private final ProofSearch.Goal goal;
    private final ExactBackPull pull = new ExactBackPull();
    final List<Integer> linked = new ArrayList<Integer>();
    final List<Integer> kept = new ArrayList<Integer>();
    long edges;
    int open;

    ExactBack(ProofRules rules, ProofSearch.Goal goal) {
        this.rules = rules;
        this.goal = goal;
    }

    boolean tighten(List<List<ProofSearch.Entry>> layers, boolean unsupported) {
        linked.clear();
        kept.clear();
        for (int t = 0; t < layers.size(); t++) {
            linked.add(0);
            kept.add(0);
        }
        Map<ProofSearch.Entry, List<Target>> children = new IdentityHashMap<ProofSearch.Entry, List<Target>>();
        for (int t = layers.size() - 1; t >= 0; t--) {
            Map<ProofSearch.Entry, List<Target>> parents = new IdentityHashMap<ProofSearch.Entry, List<Target>>();
            int links = 0;
            int left = 0;
            for (ProofSearch.Entry e : layers.get(t)) {
                List<Target> targets = children.get(e);
                boolean ends = e.alive;
                e.alive = false;
                if (targets == null && !ends) continue;
                links++;
                double[] own = ExactBackPull.read(e.node.set);
                double[] need = ends && unsupported ? own : back(e, ends, own, targets);
                if (need == null) continue;
                e.alive = true;
                left++;
                e.node.set = new ProofSet(need);
                Target target = new Target(e.low, e.high, e.node.vy, e.node.ground, e.node.gait, need);
                if (e.sources == null) continue;
                ProofSearch.Entry last = null;
                for (ProofSearch.Entry s : e.sources) {
                    if (s == null || s == last) continue;
                    last = s;
                    List<Target> to = parents.get(s);
                    if (to == null) {
                        to = new ArrayList<Target>(4);
                        parents.put(s, to);
                    }
                    if (to.isEmpty() || to.get(to.size() - 1) != target) to.add(target);
                }
            }
            linked.set(t, links);
            kept.set(t, left);
            children = parents;
        }
        for (List<ProofSearch.Entry> layer : layers) {
            for (ProofSearch.Entry e : layer) if (e.alive && e.sources != null) e.sources.removeIf(s -> s == null || !s.alive);
        }
        return !kept.isEmpty() && kept.get(0) > 0;
    }

    private double[] back(ProofSearch.Entry e, boolean ends, double[] own, List<Target> targets) {
        ProofNode node = e.node;
        FastWorld world = rules.worldAt(node.tick);
        int x0 = floor(ExactBackPull.low(own, 0, ExactBackPull.ZERO));
        int x1 = floor(ExactBackPull.high(own, 0, ExactBackPull.ZERO));
        int z0 = floor(ExactBackPull.low(own, 1, ExactBackPull.ZERO));
        int z1 = floor(ExactBackPull.high(own, 1, ExactBackPull.ZERO));
        int near = world.near(x0 - 2, floor(e.low + Math.min(0.0, node.vy)) - 2, z0 - 2, x1 + 2, floor(e.high + HEIGHT + STEP + Math.max(0.0, node.vy)) + 1, z1 + 2);
        if ((near & BlockKind.SOUL_SAND) != 0) {
            open++;
            return own;
        }
        boolean ladder = false;
        List<Double> keeps = new ArrayList<Double>(2);
        if (!node.ground) keeps.add(AIR_KEEP);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = floor(e.low); y <= floor(e.high); y++) {
                    if (world.at(x, y, z).has(BlockKind.LADDER)) ladder = true;
                    if (!node.ground) continue;
                    double keep = world.at(x, y - 1, z).slipperiness * 0.91F;
                    if (!keeps.contains(keep)) keeps.add(keep);
                }
            }
        }
        double vy = Math.abs(node.vy) < 0.005D ? 0.0D : node.vy;
        double[] sum = ExactBackPull.nothing();
        boolean any = false;
        for (double ground : keeps) {
            double stroll = node.ground ? walk(ground) : AIR_PUSH;
            double walk = node.ground && !node.contact() ? stroll * SPRINT : stroll;
            double creep = node.ground ? stroll * SNEAK : 0.0;
            double leap = node.ground && !node.contact() ? Math.max(walk, Math.max(0.2000001 + 0.98 * walk, Math.sqrt(0.04000001 + walk * walk + 0.4000001 * walk * Math.sqrt(0.5)))) * SINE : walk;
            double[] factors = (near & BlockKind.SLIME) != 0 && Math.abs(vy) < 0.1D ? new double[] {1.0, 0.4D + Math.abs(vy) * 0.2D} : new double[] {1.0};
            for (double factor : factors) {
                double keep = ground * factor;
                if (targets != null) {
                    for (Target t : targets) {
                        boolean plain = t.ground || t.vy == (vy - 0.08D) * 0.9800000190734863D && vy != LEAP;
                        link(sum, own, e, world, t, keep, plain ? walk : leap, creep, ladder);
                        any = true;
                    }
                }
                if (ends) {
                    link(sum, own, e, world, goal(own, keep, walk), keep, walk, creep, ladder);
                    any = true;
                }
            }
        }
        if (!any) return null;
        for (int i = 0; i < sum.length; i++) sum[i] = Math.min(sum[i], own[i]);
        if (ExactBackPull.hollow(sum)) return null;
        ProofSet close = new ProofSet(sum);
        return close.tighten((1 << ExactBackPull.HALF) - 1, (1L << ExactBackPull.WIDTH) - 1, 0) ? sum : null;
    }

    private double walk(double keep) {
        int speed = Math.max(0, Math.min(rules.constants.speed, 15));
        int slow = Math.max(0, Math.min(rules.constants.slowness, 15));
        double value = 0.10000000149011612D * (1.0D + 0.20000000298023224D * speed) * (1.0D - 0.15000000596046448D * slow);
        return Math.max(0.0D, value) * 0.1627714 / (keep * keep * keep) * SINE + 1.0e-7;
    }

    private Target goal(double[] own, double keep, double push) {
        double[] need = new double[ExactBackPull.SIZE];
        for (int p = 0; p < ExactBackPull.ANGLES; p++) {
            int row = p * ExactBackPull.WIDTH;
            double place = Math.max(ProofSet.PX[p] * goal.minX, ProofSet.PX[p] * goal.maxX) + Math.max(ProofSet.PZ[p] * goal.minZ, ProofSet.PZ[p] * goal.maxZ) + LOOSE;
            for (int k = 0; k < ExactBackPull.COUNT; k++) {
                double lead = ProofSet.LEADS[k];
                int q = lead >= 0 ? p : (p + ExactBackPull.HALF) % ExactBackPull.ANGLES;
                need[row + k] = place + Math.abs(lead) * keep * (own[q * ExactBackPull.WIDTH + ExactBackPull.SPEED] + push);
            }
            need[row + ExactBackPull.SPEED] = keep * (own[row + ExactBackPull.SPEED] + push);
        }
        return new Target(goal.y - goal.tolerance, goal.y + goal.tolerance, 0.0, true, ANY, need);
    }

    private void link(double[] sum, double[] own, ProofSearch.Entry e, FastWorld world, Target t, double keep, double push, double sneak, boolean ladder) {
        edges++;
        boolean slow = t.gait == ANY || (t.gait & ProofNode.SLOW) != 0;
        double creep = slow ? sneak : 0.0;
        if (t.gait == ANY || (t.gait & ProofNode.CONTACT) == 0) {
            pull.free(sum, own, t.need, keep, push, ladder);
            if (creep > 0.0) pull.crept(sum, own, t.need, keep, creep);
            if (t.gait != ANY) return;
        }
        boolean restX = ExactBackPull.low(t.need, 0, ExactBackPull.SPEED) <= LOOSE && ExactBackPull.high(t.need, 0, ExactBackPull.SPEED) >= -LOOSE;
        boolean restZ = ExactBackPull.low(t.need, 1, ExactBackPull.SPEED) <= LOOSE && ExactBackPull.high(t.need, 1, ExactBackPull.SPEED) >= -LOOSE;
        if (!restX && !restZ) return;
        if (t.walls == null) t.walls = walls(world, t);
        List<Double> stopsX = new ArrayList<Double>(2);
        List<Double> stopsZ = new ArrayList<Double>(2);
        for (Wall w : t.walls) {
            if (w.axis == 0 ? !restX : !restZ) continue;
            double[] cross = w.axis == 0 ? own : t.need;
            int beside = 1 - w.axis;
            if (ExactBackPull.low(cross, beside, ExactBackPull.ZERO) > w.to + LOOSE || ExactBackPull.high(cross, beside, ExactBackPull.ZERO) < w.from - LOOSE) continue;
            List<Double> into = w.axis == 0 ? stopsX : stopsZ;
            if (!into.contains(w.at)) into.add(w.at);
        }
        for (double x : stopsX) {
            pull.blocked(sum, own, t.need, keep, push, creep, ladder, x, Double.NaN);
            for (double z : stopsZ) pull.blocked(sum, own, t.need, keep, push, creep, ladder, x, z);
        }
        for (double z : stopsZ) pull.blocked(sum, own, t.need, keep, push, creep, ladder, Double.NaN, z);
    }

    private List<Wall> walls(FastWorld world, Target t) {
        List<Wall> out = new ArrayList<Wall>();
        double[] low = {ExactBackPull.low(t.need, 0, ExactBackPull.ZERO), ExactBackPull.low(t.need, 1, ExactBackPull.ZERO)};
        double[] high = {ExactBackPull.high(t.need, 0, ExactBackPull.ZERO), ExactBackPull.high(t.need, 1, ExactBackPull.ZERO)};
        int y0 = floor(t.low) - 1;
        int y1 = floor(t.high + HEIGHT + STEP + LOOSE);
        for (int x = floor(low[0] - 1.6); x <= floor(high[0] + 1.6); x++) {
            for (int z = floor(low[1] - 1.6); z <= floor(high[1] + 1.6); z++) {
                for (int y = y0; y <= y1; y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = ProofRuleLines.box(kind, q, x, y, z);
                        if (b[4] <= t.low || b[1] >= t.high + HEIGHT + STEP + LOOSE) continue;
                        for (int axis = 0; axis < 2; axis++) {
                            int side = 2 * axis;
                            int cross = 2 - side;
                            for (int face = 0; face < 2; face++) {
                                double at = face == 0 ? b[side] - HALF : b[side + 3] + HALF;
                                if (at < low[axis] - LOOSE || at > high[axis] + LOOSE) continue;
                                out.add(new Wall(axis, at, b[cross] - HALF, b[cross + 3] + HALF));
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
