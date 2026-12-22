package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class ExactRival {

    private static final double LOOSE = 1.0e-6;
    private static final double SUNK = 0.0785;
    private static final double ROUNDING = 1.0e-12;
    private static final double SLOW = 0.005;
    private static final double SNEAK = Math.sqrt(2.0) * 0.3 * 0.98 * 1.000001 * 1.00006;
    private static final double[] DX = {1, 0.5, 0, -0.5, -1, -0.5, 0, 0.5};
    private static final double[] DZ = {0, 0.5, 1, 0.5, 0, -0.5, -1, -0.5};
    private static final double[] LEADS = {0.0, 1.0, 2.7361, 6.0, 11.0};

    private static final class Spot {
        final ProofSearch.Entry entry;
        final int id;
        final double[] bound;

        Spot(ProofSearch.Entry entry, int id) {
            this.entry = entry;
            this.id = id;
            this.bound = bounds(entry.node.set);
        }
    }

    private final ExactCase problem;
    private final List<double[]> boxes = new ArrayList<double[]>();
    private final List<Integer> ticks = new ArrayList<Integer>();
    private final List<Boolean> ends = new ArrayList<Boolean>();
    private final List<int[]> links = new ArrayList<int[]>();
    private final List<double[]> rows = new ArrayList<double[]>();
    private final List<double[]> moves = new ArrayList<double[]>();
    private final List<Boolean> softs = new ArrayList<Boolean>();
    private final List<double[]> lifts = new ArrayList<double[]>();
    final List<ExactRivalPlace> places = new ArrayList<ExactRivalPlace>();
    final List<ProofSearch.Entry> entries = new ArrayList<ProofSearch.Entry>();
    private final double originX;
    private final double originZ;
    private ProofRules rules;
    private static final double NEAR = 1.0e-7;
    private static final double TIGHT = 1.0e-6;
    private static final double RUNG = 0.15000000596046448;
    boolean unsure;
    int crept;
    private final boolean wet;

    ExactRival(ExactCase problem) {
        this.problem = problem;
        originX = problem.start.posX;
        originZ = problem.start.posZ;
        wet = problem.liquids != null || problem.map == null || problem.map.webbed();
    }

    private static double[] bounds(ProofSet set) {
        double[] out = new double[DX.length * (LEADS.length + 1)];
        for (int i = 0, n = 0; i < DX.length; i++) {
            for (double lead : LEADS) out[n++] = set.support(DX[i], DZ[i], lead);
            out[n++] = set.supportSpeed(DX[i], DZ[i]);
        }
        return out;
    }

    private static boolean touch(double[] a, double[] b) {
        int width = LEADS.length + 1;
        int half = DX.length / 2;
        for (int i = 0; i < DX.length; i++) {
            int j = (i + half) % DX.length;
            for (int k = 0; k < width; k++) if (a[i * width + k] + b[j * width + k] < -LOOSE) return false;
        }
        return true;
    }

    private double[] box(ProofSet s) {
        return new double[] {
                -s.support(-1, 0, 0) - originX, s.support(1, 0, 0) - originX, -s.support(0, -1, 0) - originZ, s.support(0, 1, 0) - originZ,
                -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1)};
    }

    private int node(double[] box, ExactRivalPlace place) {
        boxes.add(box);
        ticks.add(place.tick);
        ends.add(place.goal);
        places.add(place);
        return boxes.size() - 1;
    }

    ExactRivalField graph(List<List<ProofSearch.Entry>> layers) {
        rules = problem.rules();
        rules.liquids = problem.liquids;
        rules.horizon = problem.horizon;
        List<List<Spot>> spots = new ArrayList<List<Spot>>();
        for (List<ProofSearch.Entry> layer : layers) {
            List<Spot> own = new ArrayList<Spot>();
            for (ProofSearch.Entry e : layer) {
                if (!e.alive) continue;
                unsure |= e.shape != null;
                own.add(new Spot(e, node(box(e.node.set), new ExactRivalPlace(e.node, e.low, e.high, rules.tile(e.node), false))));
                entries.add(e);
            }
            spots.add(own);
        }
        for (int t = 0; t < spots.size(); t++) {
            List<Spot> next = t + 1 < spots.size() ? spots.get(t + 1) : new ArrayList<Spot>();
            for (Spot s : spots.get(t)) expand(s, next);
        }
        unsure |= rules.unsupported || rules.leftRegion;
        return field();
    }

    private void fuse() {
        java.util.Map<String, List<Integer>> alike = new java.util.LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < links.size(); i++) {
            double[] r = rows.get(i);
            StringBuilder key = new StringBuilder();
            key.append(links.get(i)[0]).append(' ').append(links.get(i)[1]).append(' ').append(moves.get(i)[0]).append(' ').append(moves.get(i)[1]).append(' ').append(moves.get(i)[2]).append(' ').append(softs.get(i)).append(' ').append(Math.round(1.0e8 * lifts.get(i)[2])).append(' ').append(lifts.get(i)[3]);
            for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) key.append(' ').append(r[a * ExactRivalField.ROW + k]);
            List<Integer> list = alike.get(key.toString());
            if (list == null) alike.put(key.toString(), list = new ArrayList<Integer>());
            list.add(i);
        }
        List<Integer> keep = new ArrayList<Integer>();
        for (List<Integer> list : alike.values()) {
            boolean more = true;
            while (more) {
                more = false;
                for (int i = 0; i < list.size() && !more; i++) {
                    for (int j = i + 1; j < list.size() && !more; j++) {
                        if (!union(rows.get(list.get(i)), rows.get(list.get(j)), lifts.get(list.get(i)), lifts.get(list.get(j)))) continue;
                        list.remove(j);
                        more = true;
                    }
                }
            }
            keep.addAll(list);
        }
        java.util.Collections.sort(keep);
        List<int[]> l = new ArrayList<int[]>();
        List<double[]> r = new ArrayList<double[]>();
        List<double[]> m = new ArrayList<double[]>();
        List<Boolean> s = new ArrayList<Boolean>();
        List<double[]> h = new ArrayList<double[]>();
        for (int i : keep) {
            l.add(links.get(i));
            r.add(rows.get(i));
            m.add(moves.get(i));
            s.add(softs.get(i));
            h.add(lifts.get(i));
        }
        links.clear();
        rows.clear();
        moves.clear();
        softs.clear();
        lifts.clear();
        links.addAll(l);
        rows.addAll(r);
        moves.addAll(m);
        softs.addAll(s);
        lifts.addAll(h);
    }

    private static boolean union(double[] a, double[] b, double[] up, double[] other) {
        boolean aHolds = up[0] <= other[0] && up[1] >= other[1];
        boolean bHolds = other[0] <= up[0] && other[1] >= up[1];
        int apart = aHolds && bHolds ? 0 : 1;
        int at = -1;
        for (int axis = 0; axis < 2; axis++) {
            for (int k = ExactRivalField.PLACE_LOW; k < ExactRivalField.CREEP; k += 2) {
                int i = axis * ExactRivalField.ROW + k;
                if (a[i] == b[i] && a[i + 1] == b[i + 1]) continue;
                aHolds &= a[i] <= b[i] && a[i + 1] >= b[i + 1];
                bHolds &= b[i] <= a[i] && b[i + 1] >= a[i + 1];
                apart++;
                at = i;
            }
        }
        if (aHolds) return true;
        if (bHolds) {
            System.arraycopy(b, 0, a, 0, a.length);
            System.arraycopy(other, 0, up, 0, 2);
            return true;
        }
        if (apart == 1 && at < 0) {
            if (Math.max(up[0], other[0]) > Math.min(up[1], other[1])) return false;
            up[0] = Math.min(up[0], other[0]);
            up[1] = Math.max(up[1], other[1]);
            return true;
        }
        if (apart != 1 || Math.max(a[at], b[at]) > Math.min(a[at + 1], b[at + 1])) return false;
        a[at] = Math.min(a[at], b[at]);
        a[at + 1] = Math.max(a[at + 1], b[at + 1]);
        return true;
    }

    private ExactRivalField field() {
        fuse();
        int n = boxes.size();
        int m = links.size();
        double[] box = new double[n * 8];
        int[] tick = new int[n];
        boolean[] end = new boolean[n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(boxes.get(i), 0, box, i * 8, 8);
            tick[i] = ticks.get(i);
            end[i] = ends.get(i);
        }
        int[] from = new int[m];
        int[] to = new int[m];
        double[] row = new double[m * 2 * ExactRivalField.ROW];
        double[] push = new double[m];
        double[] clamp = new double[m];
        boolean[] soft = new boolean[m];
        double[] lift = new double[m * ExactRivalField.LIFT];
        for (int i = 0; i < m; i++) {
            from[i] = links.get(i)[0];
            to[i] = links.get(i)[1];
            System.arraycopy(rows.get(i), 0, row, i * 2 * ExactRivalField.ROW, 2 * ExactRivalField.ROW);
            push[i] = moves.get(i)[0];
            clamp[i] = moves.get(i)[1];
            soft[i] = softs.get(i);
            System.arraycopy(lifts.get(i), 0, lift, i * ExactRivalField.LIFT, ExactRivalField.LIFT);
        }
        byte[] strength = new byte[m];
        for (int i = 0; i < m; i++) strength[i] = (byte) moves.get(i)[2];
        return made(box, tick, end, from, to, row, push, clamp, soft, lift, strength);
    }

    static ExactRivalField made(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] row, double[] push, double[] clamp, boolean[] soft, double[] lift, byte[] strength) {
        int[] origin = new int[tick.length];
        for (int n = 0; n < origin.length; n++) origin[n] = n;
        ExactRivalField.More more = ExactRivalField.More.of(from.length);
        more.jump = strength.clone();
        more.whole = push.clone();
        for (int e = 0; e < strength.length; e++) if (strength[e] == ExactRivalCut.SMALL) more.whole[e] = push[e] / ExactRivalCut.LESS;
        return ExactRivalField.of(box, tick, end, from, to, row, push, clamp, soft, origin, more, lift);
    }

    private void expand(Spot from, List<Spot> next) {
        for (int mode : rules.modesOf(from.entry.node)) {
            rules.mode = mode;
            expandIn(from, next);
        }
        unsure |= rules.unsupported || rules.leftRegion;
    }

    private void expandIn(final Spot from, final List<Spot> next) {
        ProofSearch.Entry e = from.entry;
        final ProofNode n = e.node;
        final ProofSet set = ExactLandSet.of(n.set);
        if (e.low == e.high) {
            rules.step(new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, set, n.tile), sink(from, next, n.y, n.y, n.y, null));
            return;
        }
        ProofHeights heights = new ProofHeights(rules.worldAt(n.tick), n.set, e.low, e.high, n.vy, n.vy, n.ground, rules.effects);
        ProofTiles.Tile tile = rules.tile(n);
        for (double[] part : heights.parts(e.low, e.high, n.vy, heights.liquid() ? ExactHeights.pulls(n.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL, rules.water, rules.worldAt(n.tick), n.set, tile) : null)) {
            if (part[1] - part[0] < 1.0e-8 && heights.grazes(tile, part[2])) continue;
            rules.step(new ProofNode(n.tick, part[2], n.vy, n.ground, n.cellX, n.cellZ, n.gait, set, n.tile), sink(from, next, part[0], part[1], part[2], heights));
        }
    }

    private Consumer<ProofNode> sink(final Spot from, final List<Spot> next, final double low, final double high, final double at, final ProofHeights heights) {
        return new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode node) {
                if (node.set == null || node.set.empty()) return;
                double a = node.y;
                double b = node.y;
                if (heights != null && !heights.fixed(node.y, node.byV)) {
                    a = low + (node.y - at) - ROUNDING;
                    b = high + (node.y - at) + ROUNDING;
                }
                boolean fixed = heights == null || heights.fixed(node.y, node.byV);
                double[] lift = {low, high, fixed ? node.y : node.y - at, fixed ? 1 : 0};
                if (problem.goal.possible(node, a, b)) finish(from, node, lift);
                double[] own = null;
                int flags = ExactRivalPlace.flags(node);
                for (Spot s : next) {
                    ProofNode o = s.entry.node;
                    if (ExactRivalPlace.flags(o) != flags || o.vy != node.vy || o.ground != node.ground || s.entry.low > b + LOOSE || s.entry.high < a - LOOSE) continue;
                    if (own == null) own = bounds(ExactLandSet.inner(node.set));
                    if (touch(own, s.bound)) link(from, s.id, node, lift);
                }
            }
        };
    }

    private void finish(Spot from, ProofNode node, double[] lift) {
        double[] own = box(ExactLandSet.inner(node.set));
        ProofSearch.Goal g = problem.goal;
        own[0] = Math.max(own[0], g.minX - originX);
        own[1] = Math.min(own[1], g.maxX - originX);
        own[2] = Math.max(own[2], g.minZ - originZ);
        own[3] = Math.min(own[3], g.maxZ - originZ);
        if (own[0] > own[1] || own[2] > own[3]) return;
        link(from, node(own, new ExactRivalPlace(node, lift[0], lift[1], rules.tile(node), true)), node, lift);
    }

    private void link(Spot from, int to, ProofNode node, double[] lift) {
        double[] own = boxes.get(from.id);
        double[] top = null;
        double[] row = new double[2 * ExactRivalField.ROW];
        ExactLandStep step = ExactLandSet.step(node.set);
        if (wet && !unsure) unsure = !ExactLandWay.plain(rules, from.entry.node, ExactLandWay.unwrapped(node), Math.min(from.entry.low, node.y - from.entry.high + from.entry.low), Math.max(from.entry.high, node.y + from.entry.high - from.entry.low));
        if (step == null || step.unknown) {
            ExactLandStep sneak = ExactLandWay.step(rules, ExactLandWay.wrapped(from.entry.node), ExactLandWay.unwrapped(node));
            unsure |= sneak.unknown && (step != null || !ExactLandWay.plain(rules, from.entry.node, ExactLandWay.unwrapped(node)));
            step = sneak.unknown ? null : sneak;
            if (node.ground && node.y <= from.entry.high + LOOSE) top = top(from.entry.node, node.y, own);
        }
        double[] ends = step == null || step.crept ? box(ExactLandSet.inner(node.set)) : null;
        for (int a = 0; a < 2; a++) {
            int r = a * ExactRivalField.ROW;
            double origin = a == 0 ? originX : originZ;
            boolean flat = ends != null && ends[2 * a + 1] - ends[2 * a] < TIGHT && Math.max(-ends[4 + 2 * a], ends[5 + 2 * a]) < TIGHT;
            boolean free = !flat && (step == null || step.free(a));
            if (flat) crept++;
            row[r + ExactRivalField.HOLD] = free ? 1 : 0;
            row[r + ExactRivalField.GAIN] = free ? 1 : 0;
            row[r + ExactRivalField.SHIFT] = free ? 0 : flat ? 0.5 * (ends[2 * a] + ends[2 * a + 1]) : step.stop[a] - origin;
            row[r + ExactRivalField.KEEP] = !free ? 0 : step == null ? drag(from.entry.node) : step.keep[a];
            row[r + ExactRivalField.PLACE_LOW] = Math.max(own[2 * a], step == null ? Double.NEGATIVE_INFINITY : step.place[2 * a] - origin);
            row[r + ExactRivalField.PLACE_HIGH] = Math.min(own[2 * a + 1], step == null ? Double.POSITIVE_INFINITY : step.place[2 * a + 1] - origin);
            if (top != null) {
                row[r + ExactRivalField.PLACE_LOW] = Math.max(row[r + ExactRivalField.PLACE_LOW], top[2 * a]);
                row[r + ExactRivalField.PLACE_HIGH] = Math.min(row[r + ExactRivalField.PLACE_HIGH], top[2 * a + 1]);
            }
            double low = Double.NEGATIVE_INFINITY;
            double high = Double.POSITIVE_INFINITY;
            if (free && (step == null || step.crept)) {
                low = ends[2 * a] - NEAR;
                high = ends[2 * a + 1] + NEAR;
            } else if (step != null && !flat) {
                low = step.next[2 * a] - origin;
                high = step.next[2 * a + 1] - origin;
                if (free) {
                    low = Math.max(low, step.after[2 * a] - origin);
                    high = Math.min(high, step.after[2 * a + 1] - origin);
                }
            }
            row[r + ExactRivalField.NEXT_LOW] = low;
            row[r + ExactRivalField.NEXT_HIGH] = high;
            row[r + ExactRivalField.CREEP] = own[4 + 2 * a] < SLOW && own[5 + 2 * a] > -SLOW ? SLOW : 0;
        }
        int rungs = step == null ? rungs(from.entry, own) : 0;
        for (int limited = rungs / 2; limited < (rungs > 0 ? 2 : 1); limited++) {
            links.add(new int[] {from.id, to});
            rows.add(row.clone());
            moves.add(step == null ? new double[] {crawl(from.entry.node), limited > 0 ? RUNG : Double.POSITIVE_INFINITY, 0} : new double[] {step.push, step.clamp, step.crept ? 0 : strength(node)});
            softs.add(step == null || step.crept);
            lifts.add(lift.clone());
        }
    }

    private int rungs(ProofSearch.Entry from, double[] own) {
        double push = crawl(from.node) + SLOW;
        double most = 0;
        for (int i = 4; i < 8; i++) most = Math.max(most, Math.abs(own[i]));
        if (most + push < RUNG) return 0;
        FastWorld world = rules.worldAt(from.node.tick);
        int cells = 0;
        int ladders = 0;
        for (int x = ProofRules.floor(own[0] + originX - NEAR); x <= ProofRules.floor(own[1] + originX + NEAR); x++) {
            for (int z = ProofRules.floor(own[2] + originZ - NEAR); z <= ProofRules.floor(own[3] + originZ + NEAR); z++) {
                for (int y = ProofRules.floor(from.low - NEAR); y <= ProofRules.floor(from.high + NEAR); y++) {
                    cells++;
                    if (world.at(x, y, z).has(BlockKind.LADDER)) ladders++;
                }
            }
        }
        return ladders == 0 ? 0 : ladders < cells ? 1 : 2;
    }

    private double[] top(ProofNode from, double y, double[] own) {
        FastWorld world = rules.worldAt(from.tick);
        double push = crawl(from) + SLOW;
        double[] reach = {Math.max(0.0, own[5] + push), Math.max(0.0, push - own[4]), Math.max(0.0, own[7] + push), Math.max(0.0, push - own[6])};
        double half = ProofRuleLines.HALF;
        double[] out = null;
        for (int x = ProofRules.floor(own[0] + originX - half) - 1; x <= ProofRules.floor(own[1] + originX + half) + 1; x++) {
            for (int z = ProofRules.floor(own[2] + originZ - half) - 1; z <= ProofRules.floor(own[3] + originZ + half) + 1; z++) {
                for (int by = ProofRules.floor(y) - 2; by <= ProofRules.floor(y); by++) {
                    BlockKind kind = world.at(x, by, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] b = ProofRuleLines.box(kind, i, x, by, z);
                        if (b[4] > y + LOOSE || b[4] < y - SUNK) continue;
                        double[] near = {Math.max(own[0], b[0] - half - originX - reach[0]), Math.min(own[1], b[3] + half - originX + reach[1]), Math.max(own[2], b[2] - half - originZ - reach[2]), Math.min(own[3], b[5] + half - originZ + reach[3])};
                        if (near[0] > near[1] + LOOSE || near[2] > near[3] + LOOSE) continue;
                        if (out == null) out = near;
                        else for (int k = 0; k < 4; k++) out[k] = k % 2 == 0 ? Math.min(out[k], near[k]) : Math.max(out[k], near[k]);
                    }
                }
            }
        }
        return out;
    }

    private double slip(ProofNode n) {
        ProofTiles.Tile t = rules.tile(n);
        return rules.worldAt(n.tick).at(ProofRules.floor(0.5 * (t.x0 + t.x1)), ProofRules.floor(n.y) - 1, ProofRules.floor(0.5 * (t.z0 + t.z1))).slipperiness * 0.91F;
    }

    private double drag(ProofNode n) {
        return n.ground ? slip(n) : 0.91F;
    }

    private static int strength(ProofNode n) {
        return n.crouching ? ExactRivalCut.SMALL : n.sprung ? ExactRivalCut.JUMP : 0;
    }

    private double crawl(ProofNode n) {
        double keep = slip(n);
        return ExactBlocksEffects.walkSpeed(rules.constants.speed, rules.constants.slowness) * (0.16277136F / (keep * keep * keep)) * SNEAK * 1.0001 + 1.0e-6;
    }
}
