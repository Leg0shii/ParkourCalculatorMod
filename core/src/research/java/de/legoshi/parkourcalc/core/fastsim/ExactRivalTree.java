package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactRivalTree {

    private static final double REFUSED = -1.0e-6;
    private static final double RARE = 0.002;
    private static final double SLOW = 0.005;
    private static final int DIG = 60;
    private static final int WIDE = Integer.getInteger("pkc.rival.wide", 16);
    private static final double NEAR = 1.0e-6;
    private static final double BOOST = 0.2;
    private static final double WALK = 0.02001;

    private static final class Leaf {
        ExactRivalField field;
        final int depth;
        final String path;
        ExactRivalCone.Memo memo;
        double part = -1;
        int level = ExactRivalJoin.LEVELS - 1;
        boolean flat;

        Leaf(ExactRivalField field, int depth, String path) {
            this.field = field;
            this.depth = depth;
            this.path = path;
        }
    }

    private final ArrayDeque<Leaf> open = new ArrayDeque<Leaf>();
    private final List<String> names;
    private final long begin = System.nanoTime();
    private final long deadline;
    private final double enough;
    private final int trace;
    private final double warm = Double.parseDouble(System.getProperty("pkc.rival.warm", "2"));
    private int busy;
    private int solved;
    private int refused;
    private int rounds;
    private double closed;
    private int chains;
    private int empty;
    private int odd;
    private int again;
    private int stuck;
    private int unsure;
    private double[][] truth;
    private int deepest = -1;
    private int faults;
    private int dug;
    private int deeper;
    private final ExactRivalJoin join;
    private double least = Double.POSITIVE_INFINITY;
    private boolean halt;
    private String chain;

    private ExactRivalTree(List<String> names, double seconds) {
        this.names = names;
        join = new ExactRivalJoin(names);
        deadline = begin + (long) (seconds * 1e9);
        enough = Double.parseDouble(System.getProperty("pkc.rival.enough", "2e-5"));
        trace = Integer.getInteger("pkc.rival.trace", 6);
    }

    private double seconds() {
        return (System.nanoTime() - begin) / 1e9;
    }

    private void work() {
        while (true) {
            Leaf leaf;
            synchronized (this) {
                while (open.isEmpty() && busy > 0 && !halt) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (halt || open.isEmpty()) {
                    notifyAll();
                    return;
                }
                leaf = open.pollLast();
                busy++;
            }
            List<Leaf> more = null;
            try {
                more = settle(leaf);
            } catch (RuntimeException e) {
                e.printStackTrace(System.out);
                halt = true;
            }
            synchronized (this) {
                busy--;
                if (more == null || System.nanoTime() > deadline) halt = true;
                else if (more.isEmpty()) {
                    refused++;
                    closed += leaf.part;
                } else open.addAll(more);
                notifyAll();
            }
        }
    }

    private boolean holds(ExactRivalField f) {
        if (truth == null) return false;
        java.util.Set<Integer> now = new java.util.HashSet<Integer>();
        now.add(0);
        int last = truth.length - 1;
        for (int t = 0; t < last && !now.isEmpty(); t++) {
            java.util.Set<Integer> next = new java.util.HashSet<Integer>();
            for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && now.contains(f.from[e]) && f.end[f.to[e]] == (t + 1 == last) && takes(f, e, truth[t], truth[t + 1])) next.add(f.to[e]);
            if (next.isEmpty() && t > deepest) deepest = t;
            now = next;
        }
        return !now.isEmpty();
    }

    private boolean takes(ExactRivalField f, int e, double[] s, double[] o) {
        int t = f.to[e];
        if (!f.nodeOpen[t] || !f.nodeOpen[f.from[e]]) return false;
        for (int d = 0; d < 4; d++) {
            if (s[d] < f.box[2 * (4 * f.from[e] + d)] - NEAR || s[d] > f.box[2 * (4 * f.from[e] + d) + 1] + NEAR) return false;
            if (!(f.end[t] && d > 1) && (o[d] < f.box[2 * (4 * t + d)] - NEAR || o[d] > f.box[2 * (4 * t + d) + 1] + NEAR)) return false;
        }
        if (!f.end[t]) {
            String[] w = names.get(f.origin[t]).trim().split("\\s+");
            int at = java.util.Arrays.asList(w).indexOf("cell");
            String[] y = w[at - 4].split("\\.\\.");
            if (o[4] < Double.parseDouble(y[0]) - 1.0e-4 || o[4] > Double.parseDouble(y[y.length - 1]) + 1.0e-4 || Math.abs(o[5] - Double.parseDouble(w[at - 2])) > 1.0e-4 || w[at - 1].startsWith("g") != o[6] > 0) return false;
        }
        double[] u = new double[2];
        boolean free = !f.soft[e];
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ExactRivalField.ROW;
            if (s[a] < f.rows[r + ExactRivalField.PLACE_LOW] - NEAR || s[a] > f.rows[r + ExactRivalField.PLACE_HIGH] + NEAR) return false;
            if (f.soft[e]) continue;
            if (f.rows[r + ExactRivalField.GAIN] == 0) {
                free = false;
                if (Math.abs(o[a] - f.rows[r + ExactRivalField.SHIFT] - f.rows[r + ExactRivalField.HOLD] * s[a]) > NEAR) return false;
                continue;
            }
            double raw = o[a] - f.rows[r + ExactRivalField.SHIFT];
            if (raw < f.rows[r + ExactRivalField.NEXT_LOW] - NEAR || raw > f.rows[r + ExactRivalField.NEXT_HIGH] + NEAR) return false;
            double v = Math.abs(s[2 + a]) < f.rows[r + ExactRivalField.CREEP] ? 0 : s[2 + a];
            if (raw - s[a] >= f.clamp[e] - NEAR || raw - s[a] <= -f.clamp[e] + NEAR) {
                free = false;
                continue;
            }
            u[a] = raw - s[a] - v;
            if (Math.abs(u[a]) > f.push[e] + NEAR) return false;
        }
        if (!free) return true;
        double size = Math.hypot(u[0], u[1]);
        if (size > f.push[e] + NEAR) return false;
        if (!f.ringed(e)) return true;
        double off = Math.IEEEremainder(Math.atan2(u[1], u[0]) - f.arc[3 * e], 2 * Math.PI);
        return size > f.arc[3 * e + 2] - NEAR && Math.abs(off) < f.arc[3 * e + 1] + 1.0e-5;
    }

    private List<Leaf> settle(Leaf leaf) {
        boolean true0 = holds(leaf.field);
        List<Leaf> out = close(leaf);
        if (!true0 || out == null) return out;
        boolean any = false;
        for (Leaf l : out) any |= holds(l.field);
        if (!any) {
            faults++;
            ExactRival.say("FAULT depth %d %s%s", leaf.depth, leaf.path, out.isEmpty() ? " REFUSED WITH THE TRUE ROUTE INSIDE" : " SPLIT LOST THE TRUE ROUTE to" + out.get(0).path.substring(leaf.path.length()));
        }
        return out;
    }

    private List<Leaf> close(Leaf leaf) {
        List<Leaf> out = new ArrayList<Leaf>();
        if (leaf.field.openEdges() == 0) return out;
        if (leaf.field.openEdges() < 0.6 * leaf.field.edges) {
            leaf.field = leaf.field.compact();
            leaf.memo = null;
            if (leaf.field.openEdges() == 0) return out;
        }
        if (!leaf.flat) {
            for (int l = 0; l < leaf.level; l++) if (join.width(leaf.field, l) <= WIDE) leaf.level = l;
            if (leaf.level == 0) {
                leaf.field = join.join(leaf.field, 0);
                leaf.memo = null;
                leaf.flat = true;
                if (leaf.field.openEdges() == 0) return out;
            }
        }
        int level = leaf.level;
        ExactRivalField f = level == 0 ? leaf.field : join.join(leaf.field, level);
        if (f.openEdges() == 0) return out;
        ExactRivalCone cone = new ExactRivalCone(f, level == 0 ? leaf.memo : null);
        boolean told;
        synchronized (this) {
            told = solved++ < trace;
        }
        boolean shut = false;
        double v = Double.NaN;
        boolean cold = false;
        ExactRivalCone.Memo memo = null;
        for (int i = 0; i < 110 && System.nanoTime() < deadline; i++) {
            boolean moved = cone.round();
            if (memo == null && warm > 0 && cone.gap() < warm && cone.miss < 1.0e-4) memo = cone.memo();
            if (cone.bound > 1.0e-6 && (i % 2 == 1 || !moved)) v = cone.check();
            if (told) ExactRival.say("  ROUND %d cost %.6f bound %.6f miss %.2e gap %.2e value %.6f steps %.3f %.3f sigma %.4f at %.1f s", cone.rounds, cone.cost, cone.bound, cone.miss, cone.gap(), v, cone.first, cone.second, cone.centre, seconds());
            if (cone.value < REFUSED) {
                shut = true;
                break;
            }
            if (cone.cost < enough && cone.miss < 1.0e-5) break;
            if (!moved || cone.gap() < 1.0e-7 || level == 0 && leaf.memo != null && !cold && i == 45) {
                if (level > 0 || leaf.memo == null || cold) break;
                cold = true;
                i = -1;
                cone = new ExactRivalCone(f, null);
                again++;
            }
        }
        synchronized (this) {
            rounds += cone.rounds;
            if (!shut && cone.cost >= enough) stuck++;
        }
        if (!shut && cone.cost >= enough && stuck < 12) ExactRival.say("STUCK depth %d edges %d rounds %d cost %.7f bound %.7f gap %.2e miss %.2e value %.7f steps %.3f %.3f", leaf.depth, f.openEdges(), cone.rounds, cone.cost, cone.bound, cone.gap(), cone.miss, v, cone.first, cone.second);
        if (told || solved % 20 == 0) ExactRival.say("LEAF %d depth %d level %d %s nodes %d edges %d rounds %d cost %.6f bound %.6f value %.6f %s closed %.5f open %d at %.1f s", solved, leaf.depth, level, leaf.path.length() > 60 ? "..." + leaf.path.substring(leaf.path.length() - 60) : leaf.path,
                f.openNodes(), f.openEdges(), cone.rounds, cone.cost, cone.bound, v, shut ? "REFUSED" : "OPEN", closed, open.size(), seconds());
        if (shut) return out;
        double[] flow = cone.flow();
        List<Leaf> split = sort(leaf, f, flow, cone.pushes());
        if (level > 0) {
            if (split == null) {
                leaf.level--;
                deeper++;
                split = new ArrayList<Leaf>();
                split.add(leaf);
                return split;
            }
            for (Leaf l : split) {
                l.level = level;
                l.part = leaf.part / split.size();
            }
            return split;
        }
        List<Leaf> forced = new ArrayList<Leaf>();
        if (follow(f, flow, cone.arrivals(), leaf, split == null, forced)) return null;
        if (split == null && !forced.isEmpty()) split = forced;
        if (split == null) split = branch(leaf, flow);
        if (split != null) for (Leaf l : split) {
            l.memo = memo;
            l.level = 0;
            l.flat = true;
            l.part = leaf.part / split.size();
        }
        return split != null ? split : fail(leaf, flow);
    }

    private List<Leaf> sort(Leaf leaf, ExactRivalField f, double[] flow, double[] pushes) {
        double[] key = new double[f.edges];
        int last = 0;
        for (int n = 0; n < f.nodes; n++) {
            if (!f.nodeOpen[n]) continue;
            last = Math.max(last, f.tick[n]);
        }
        double most = 0.004;
        double heavy = 1;
        int bestTick = -1;
        int bestAxis = -1;
        double bestCut = 0;
        for (int t = f.tick[0] + 1; t < last; t++) {
            for (int axis = 0; axis < 4; axis++) {
                java.util.TreeSet<Double> cuts = new java.util.TreeSet<Double>();
                for (int e = 0; e < f.edges; e++) {
                    if (!f.edgeOpen[e] || f.tick[f.from[e]] != t) continue;
                    key[e] = axis < 3 ? kind(f, f.from[e], axis, leaf.level) : way(f, e);
                    if (flow[5 * e] > 1.0e-6) cuts.add(key[e]);
                }
                for (double cut : cuts) {
                    double[][] side = new double[2][5];
                    for (int e = 0; e < f.edges; e++) {
                        if (!f.edgeOpen[e] || f.tick[f.from[e]] != t || flow[5 * e] <= 1.0e-9) continue;
                        double[] own = side[(axis < 2 ? key[e] >= cut : key[e] == cut) ? 1 : 0];
                        for (int d = 0; d < 5; d++) own[d] += flow[5 * e + d];
                    }
                    double all = side[0][0] + side[1][0];
                    if (side[0][0] < 1.0e-6 || side[1][0] < 1.0e-6) continue;
                    double far = axis < 2 ? 0.05 : axis == 2 ? 0.3 : 0.02;
                    for (int d = 1; d < 5; d++) far += (d < 3 ? 1.0 : 6.0) * Math.abs(side[0][d] / side[0][0] - side[1][d] / side[1][0]);
                    double worth = side[0][0] * side[1][0] / (all * all) * Math.min(1.0, far);
                    if (worth <= most) continue;
                    most = worth;
                    bestTick = t;
                    bestAxis = axis;
                    bestCut = cut;
                    heavy = side[1][0] - side[0][0];
                }
            }
        }
        List<Leaf> truer = real(leaf, f, flow, pushes, most, last);
        if (truer != null) return truer;
        if (bestTick < 0) return null;
        List<Leaf> split = new ArrayList<Leaf>();
        for (int side = 0; side < 2; side++) {
            ExactRivalField g = leaf.field;
            boolean[] kept = new boolean[g.edges];
            for (int e = 0; e < g.edges; e++) {
                kept[e] = g.edgeOpen[e];
                if (!kept[e] || g.tick[g.from[e]] != bestTick) continue;
                double own = bestAxis < 3 ? kind(g, g.from[e], bestAxis, leaf.level) : way(g, e);
                kept[e] = (bestAxis < 2 ? own >= bestCut : own == bestCut) == (side == 1);
            }
            split.add(side == 1 && heavy < 0 ? 0 : split.size(), new Leaf(g.along(kept), leaf.depth + 1, leaf.path + String.format(Locale.ROOT, " t%d%s%s", bestTick, new String[] {"x", "z", "y", "e"}[bestAxis], side == 0 ? bestAxis < 2 ? "<" : "!" : bestAxis < 2 ? ">" : "=")
                    + (bestAxis < 2 ? String.format(Locale.ROOT, "%.1f", bestCut % 100) : "")));
        }
        return split;
    }

    private static double lack(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (f.jump == null || !f.jump[e] || y < 1.0e-9 || !f.ringed(e) && f.push[e] < BOOST) return 0;
        return Math.max(0.0, inner(f.push[e]) - Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y);
    }

    private static double run(double push) {
        return (push - BOOST) / 0.98;
    }

    private static double inner(double push) {
        double p = run(push);
        return 0.998 * Math.sqrt(BOOST * BOOST + p * p + 2 * BOOST * p * Math.sqrt(0.5));
    }

    private List<Leaf> real(Leaf leaf, ExactRivalField f, double[] flow, double[] pushes, double most, int last) {
        int first = f.tick[0];
        double[] ring = new double[last - first + 1];
        double[][] stop = new double[2][last - first + 1];
        double[][] aim = new double[last - first + 1][2];
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            int t = f.tick[f.from[e]] - first;
            double lack = lack(f, flow, pushes, e);
            ring[t] += 3 * flow[5 * e] * lack;
            if (lack > 0) for (int a = 0; a < 2; a++) aim[t][a] += pushes[4 * e + a];
            for (int a = 0; a < 2; a++) stop[a][t] += 12 * pushes[4 * e + 2 + a];
        }
        int tick = -1;
        int kind = 0;
        for (int t = 0; t < ring.length; t++) {
            for (int k = 0; k < 3; k++) {
                double worth = k == 0 ? ring[t] : stop[k - 1][t];
                if (worth <= most) continue;
                most = worth;
                tick = first + t;
                kind = k;
            }
        }
        if (tick < 0) return null;
        List<Leaf> split = new ArrayList<Leaf>();
        ExactRivalField g = leaf.field;
        if (kind > 0) {
            double[][] cut = {{Double.NEGATIVE_INFINITY, -SLOW}, {-SLOW, SLOW}, {SLOW, Double.POSITIVE_INFINITY}};
            for (int side = 0; side < 3; side++) {
                double[] box = g.box.clone();
                boolean[] shut = new boolean[g.nodes];
                boolean any = false;
                for (int n = 0; n < g.nodes; n++) {
                    if (g.tick[n] != tick || !g.nodeOpen[n]) continue;
                    int i = 2 * (n * 4 + 1 + kind);
                    box[i] = Math.max(box[i], cut[side][0]);
                    box[i + 1] = Math.min(box[i + 1], cut[side][1]);
                    if (box[i] > box[i + 1]) {
                        shut[n] = true;
                        box[i] = box[i + 1];
                    } else any = true;
                }
                if (any) split.add(new Leaf(g.only(shut, box), leaf.depth + 1, leaf.path + " t" + tick + (kind == 1 ? "vx" : "vz") + "-0+".charAt(side)));
            }
            return split;
        }
        double angle = Math.atan2(aim[tick - first][1], aim[tick - first][0]);
        double middle = 0;
        double half = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || f.tick[f.from[e]] != tick || !f.jump[e] || !f.ringed(e)) continue;
            middle = f.arc[3 * e];
            half = f.arc[3 * e + 1];
        }
        int many = half > 0 ? 2 : 5;
        double off = half > 0 ? Math.max(-0.6 * half, Math.min(0.6 * half, Math.IEEEremainder(angle - middle, 2 * Math.PI))) : 0;
        for (int i = 0; i < many; i++) {
            double[] arcs = g.arc == null ? new double[3 * g.edges] : g.arc.clone();
            double[] push = g.push.clone();
            boolean[] kept = new boolean[g.edges];
            java.util.Arrays.fill(kept, true);
            boolean walk = i == 4;
            double own = half > 0 ? 0.5 * (half + (i == 0 ? off : -off)) : 0.25 * Math.PI;
            double at = half > 0 ? middle + (i == 0 ? -half + own : half - own) : angle + (i + 0.5) * 0.5 * Math.PI;
            boolean[] mixed = new boolean[g.nodes];
            boolean[] leapt = new boolean[g.nodes];
            for (int e = 0; e < g.edges; e++) {
                if (!g.edgeOpen[e] || g.tick[g.from[e]] != tick) continue;
                boolean jump = g.jump[e] && g.push[e] > BOOST;
                if (jump) leapt[g.to[e]] = true;
                else mixed[g.to[e]] = true;
                kept[e] = walk || jump;
                if (!jump) continue;
                if (walk) push[e] = run(g.push[e]) / 1.3 * 1.0002;
                else {
                    arcs[3 * e] = at;
                    arcs[3 * e + 1] = own + 1.0e-6;
                    arcs[3 * e + 2] = inner(g.push[e]);
                }
            }
            if (walk) for (int e = 0; e < g.edges; e++) if (g.edgeOpen[e] && leapt[g.from[e]] && !mixed[g.from[e]]) push[e] = Math.min(push[e], WALK);
            split.add(new Leaf(g.pushed(kept, push, arcs), leaf.depth + 1, leaf.path + " t" + tick + (walk ? "walk" : String.format(Locale.ROOT, "jump%.0f+%.0f", Math.toDegrees(at), Math.toDegrees(own)))));
        }
        java.util.Collections.reverse(split);
        return split;
    }

    private double kind(ExactRivalField f, int n, int axis, int level) {
        return axis < 2 ? join.cell[f.origin[n]][axis] : join.kind(f, n, level);
    }

    private static double way(ExactRivalField f, int e) {
        long h = Double.doubleToLongBits(f.push[e]) + (f.soft[e] ? 17 : 0);
        if (!f.soft[e]) for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) h = 31 * h + Double.doubleToLongBits(f.rows[(2 * e + a) * ExactRivalField.ROW + k]);
        return (double) (h >> 12);
    }

    private List<Leaf> branch(Leaf leaf, double[] flow) {
        ExactRivalField f = leaf.field;
        int last = 0;
        for (int n = 0; n < f.nodes; n++) last = Math.max(last, f.tick[n]);
        double best = 1.0e-7;
        int bestTick = -1;
        int bestKey = 0;
        double bestCut = 0;
        double heavy = 0;
        List<List<Integer>> at = new ArrayList<List<Integer>>();
        for (int t = 0; t <= last; t++) at.add(new ArrayList<Integer>());
        for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && flow[5 * e] > 1.0e-9) at.get(f.tick[f.from[e]]).add(e);
        for (int t = 0; t <= last; t++) {
            List<Integer> own = at.get(t);
            for (int k = 0; k < 10 && own.size() > 1; k++) {
                java.util.TreeSet<Double> cuts = new java.util.TreeSet<Double>();
                for (int e : own) cuts.add(trait(f, e, k));
                cuts.pollFirst();
                for (double cut : cuts) {
                    double[][] side = new double[2][5];
                    for (int e : own) for (int d = 0; d < 5; d++) side[trait(f, e, k) >= cut ? 1 : 0][d] += flow[5 * e + d];
                    double all = side[0][0] + side[1][0];
                    double far = 0.02;
                    for (int d = 1; d < 5; d++) far += (d < 3 ? 1.0 : 6.0) * Math.abs(side[0][d] / side[0][0] - side[1][d] / side[1][0]);
                    double worth = side[0][0] * side[1][0] / (all * all) * Math.min(1.0, far);
                    if (worth <= best) continue;
                    best = worth;
                    bestTick = t;
                    bestKey = k;
                    bestCut = cut;
                    heavy = side[1][0] - side[0][0];
                }
            }
        }
        if (bestTick < 0) return null;
        List<Leaf> split = new ArrayList<Leaf>();
        for (int side = 0; side < 2; side++) {
            boolean[] kept = new boolean[f.edges];
            for (int e = 0; e < f.edges; e++) kept[e] = f.edgeOpen[e] && (f.tick[f.from[e]] != bestTick || trait(f, e, bestKey) >= bestCut == (side == 1));
            split.add(side == 1 && heavy < 0 ? 0 : split.size(), new Leaf(f.along(kept), leaf.depth + 1, leaf.path + String.format(Locale.ROOT, " t%d#%d%s%.3f", bestTick, bestKey, side == 0 ? "<" : ">", bestCut)));
        }
        return split;
    }

    private static double trait(ExactRivalField f, int e, int k) {
        if (k == 8) return f.from[e];
        if (k == 9) return f.to[e];
        return f.rows[(2 * e + (k & 1)) * ExactRivalField.ROW + ExactRivalField.PLACE_LOW + (k >> 1)];
    }

    private static boolean[] chain(ExactRivalField f, double[] flow, double[] in) {
        double[] cost = new double[f.edges];
        int[] next = new int[f.edges];
        java.util.Arrays.fill(cost, Double.POSITIVE_INFINITY);
        java.util.Arrays.fill(next, -1);
        List<List<Integer>> out = new ArrayList<List<Integer>>();
        for (int n = 0; n < f.nodes; n++) out.add(new ArrayList<Integer>());
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            out.get(f.from[e]).add(e);
        }
        int first = -1;
        for (int e = f.edges - 1; e >= 0; e--) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            double y = flow[5 * e];
            double best = f.end[f.to[e]] ? 0.0 : Double.POSITIVE_INFINITY;
            for (int o : out.get(f.to[e])) {
                double sum = cost[o];
                for (int d = 1; d < 5; d++) sum += (d < 3 ? 1.0 : 12.0) * Math.abs(in[5 * e + d] / y - flow[5 * o + d] / flow[5 * o]);
                if (sum >= best) continue;
                best = sum;
                next[e] = o;
            }
            cost[e] = best - RARE * Math.log(Math.min(1.0, y));
            if (f.from[e] == 0 && (first < 0 || cost[e] < cost[first])) first = e;
        }
        boolean[] kept = new boolean[f.edges];
        if (first < 0 || cost[first] == Double.POSITIVE_INFINITY) return kept;
        for (int e = first; e >= 0; e = next[e]) kept[e] = true;
        return kept;
    }

    private boolean follow(ExactRivalField f, double[] flow, double[] in, Leaf leaf, boolean pure, List<Leaf> forced) {
        ExactRivalField one = f.along(chain(f, flow, in));
        if (one.openEdges() == 0) {
            synchronized (this) {
                empty++;
                if (pure && odd++ < 6) ExactRival.say("EMPTY depth %d %s", leaf.depth, one.why);
            }
            return false;
        }
        int last = 0;
        for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
        ArrayDeque<Leaf> stack = new ArrayDeque<Leaf>();
        double nearest = Double.POSITIVE_INFINITY;
        stack.add(new Leaf(one, 0, ""));
        for (int count = 0; count < DIG && !stack.isEmpty(); count++) {
            Leaf own = stack.pollLast();
            if (own.field.openEdges() == 0) continue;
            ExactRivalCone cone = new ExactRivalCone(own.field, null);
            while (cone.rounds < 80) {
                if (!cone.round() || cone.cost < 1.0e-8 && cone.miss < 1.0e-8 || cone.bound > 1.0e-5 && cone.gap() < 0.3 * cone.bound) break;
            }
            synchronized (this) {
                chains++;
            }
            nearest = Math.min(nearest, cone.cost);
            if (cone.miss > 1.0e-6 || cone.cost > 1.0e-6) continue;
            double[] way = cone.flow();
            double[] pushes = cone.pushes();
            List<Leaf> more = real(own, own.field, way, pushes, 0.002, last);
            if (more != null) {
                if (count == 0) forced.addAll(real(leaf, own.field, way, pushes, 0.002, last));
                stack.addAll(more);
                continue;
            }
            synchronized (this) {
                least = cone.cost;
                ExactRival.say("CHAIN cost %.7f bound %.7f gap %.1e depth %d dug %d %s at %.1f s", cone.cost, cone.bound, cone.gap(), leaf.depth, count, own.path, seconds());
                if (chain == null) chain = "OPEN CHAIN depth " + leaf.depth + leaf.path + own.path + "\n" + tell(own.field, way);
            }
            return true;
        }
        if (dug++ % 40 == 0) ExactRival.say("DUG depth %d left %d best %.7f forced %d sorted %s first %s", leaf.depth, stack.size(), nearest, forced.size(), !pure, one.openEdges());
        if (!stack.isEmpty()) synchronized (this) {
            unsure++;
        }
        return false;
    }

    private String tell(ExactRivalField f, double[] flow) {
        StringBuilder b = new StringBuilder();
        double high = 0;
        for (int t = 0; t < f.nodes; t++) {
            int best = -1;
            for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == f.tick[0] + t && (best < 0 || flow[5 * e] > flow[5 * best])) best = e;
            if (best < 0) break;
            double y = flow[5 * best];
            int lift = ExactRivalField.LIFT * best;
            if (t == 0 && f.lift != null) high = f.lift[lift];
            StringBuilder own = new StringBuilder();
            for (int a = 0; a < 2; a++) for (int i = 0; i < ExactRivalField.ROW; i++) own.append(String.format(Locale.ROOT, " %.4f", f.rows[(2 * best + a) * ExactRivalField.ROW + i]));
            b.append(String.format(Locale.ROOT, "STEP %d push %.4f clamp %.4f rows%s%n", t, f.push[best], f.clamp[best], own));
            b.append(String.format(Locale.ROOT, "CHAIN %d share %.3f x %.9f z %.9f vx %.9f vz %.9f h %.9f%s %s%n", t, y, flow[5 * best + 1] / y, flow[5 * best + 2] / y, flow[5 * best + 3] / y, flow[5 * best + 4] / y, high,
                    f.soft[best] ? " SNEAK" : "", names.get(f.origin[f.from[best]])));
            if (f.lift != null) high = f.lift[lift + 3] > 0 ? f.lift[lift + 2] : high + f.lift[lift + 2];
        }
        return b.toString();
    }

    private String states(String text) {
        StringBuilder b = new StringBuilder();
        for (String line : text.split("\n")) {
            if (!line.startsWith("CHAIN ")) continue;
            String[] w = line.trim().split("\\s+");
            int at = 0;
            while (!w[at].equals("cell")) at++;
            b.append(w[5]).append(' ').append(w[7]).append(' ').append(w[9]).append(' ').append(w[11]).append(' ').append(w[13]).append(' ').append(w[at - 2]).append(' ').append(w[at - 1].startsWith("g") ? 1 : 0).append('\n');
        }
        return b.toString();
    }

    private List<Leaf> fail(Leaf leaf, double[] flow) {
        synchronized (this) {
            if (chain == null) chain = "OPEN CHAIN depth " + leaf.depth + leaf.path + "\n" + tell(leaf.field, flow);
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        List<String> names = new ArrayList<String>();
        boolean[] unsupported = new boolean[1];
        ExactRivalField f = ExactRival.read(args[0], names, unsupported);
        ExactRival.say("GRAPH nodes %d edges %d open nodes %d edges %d unsupported %s", f.nodes, f.edges, f.openNodes(), f.openEdges(), unsupported[0]);
        f.jump = new boolean[f.edges];
        for (int e = 0; e < f.edges; e++) {
            if (f.soft[e] || f.end[f.to[e]]) continue;
            String[] w = names.get(f.from[e]).trim().split("\\s+");
            String[] next = names.get(f.to[e]).trim().split("\\s+");
            int at = java.util.Arrays.asList(w).indexOf("cell");
            int then = java.util.Arrays.asList(next).indexOf("cell");
            f.jump[e] = w[at - 1].startsWith("g") && Double.parseDouble(next[then - 2]) > 0.2 && f.push[e] > 0.25;
        }
        final ExactRivalTree tree = new ExactRivalTree(names, Double.parseDouble(args[1]));
        java.nio.file.Path known = java.nio.file.Paths.get(args[0] + ".truth");
        if (java.nio.file.Files.exists(known)) {
            List<String> lines = java.nio.file.Files.readAllLines(known);
            tree.truth = new double[lines.size()][7];
            for (int i = 0; i < lines.size(); i++) for (int k = 0; k < 7; k++) tree.truth[i][k] = Double.parseDouble(lines.get(i).split(" ")[k]);
            boolean inside = tree.holds(f);
            ExactRival.say("TRUTH ticks %d in the graph %s%s", lines.size() - 1, inside, inside ? "" : " lost after tick " + tree.deepest);
        }
        Leaf root = new Leaf(f, 0, "");
        root.part = 1;
        tree.open.add(root);
        Thread[] crew = new Thread[Integer.getInteger("pkc.rival.threads", 1)];
        for (int i = 0; i < crew.length; i++) {
            crew[i] = new Thread() {
                @Override
                public void run() {
                    tree.work();
                }
            };
            crew[i].start();
        }
        for (Thread t : crew) t.join();
        ExactRival.say("%s faults %d deeper %d again %d stuck %d chains %d empty %d unsure %d leaves %d refused %d rounds %d closed %.6f open %d unsupported %s seconds %.2f", tree.chain != null ? "OPEN" : tree.halt ? "STOPPED" : "REFUSED", tree.faults, tree.deeper, tree.again, tree.stuck, tree.chains, tree.empty, tree.unsure, tree.solved, tree.refused, tree.rounds, tree.closed,
                tree.open.size(), unsupported[0], tree.seconds());
        if (tree.chain == null) return;
        System.out.println(tree.chain);
        java.nio.file.Files.write(java.nio.file.Paths.get(args[0] + ".chain"), tree.states(tree.chain).getBytes("UTF-8"));
    }
}
