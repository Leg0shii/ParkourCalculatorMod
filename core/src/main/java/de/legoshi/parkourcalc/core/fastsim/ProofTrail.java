package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ProofTrail {

    private static final int SIDES = 8;
    private static final double[] LEADS = {0.0, 1.0, 2.7361, 6.0, 11.0};
    private static final int WIDTH = LEADS.length + 1;
    private static final double[] DX = {1, 0.5, 0, -0.5, -1, -0.5, 0, 0.5};
    private static final double[] DZ = {0, 0.5, 1, 0.5, 0, -0.5, -1, -0.5};
    private static final double LOOSE = 1.0e-6;
    private static final int FEW = 8;
    private static final int EAST = 0;
    private static final int SOUTH = 2 * WIDTH;
    private static final int WEST = SIDES / 2 * WIDTH;
    private static final int NORTH = 6 * WIDTH;
    private static final boolean CHEAP = !"false".equals(System.getProperty("pkc.proof.cheapMeet"));
    private static final double SAME = 1.0e-9;
    private static final int MOST = Integer.getInteger("pkc.proof.meets", 64);

    private static final class Mark {
        final double low;
        final double high;
        double slow = Double.NEGATIVE_INFINITY;
        double fast = Double.POSITIVE_INFINITY;
        boolean ground;
        final double[] bound;
        private final ProofSet set;
        private final ProofTiles.Tile tile;
        int index;
        int from;
        int until = Integer.MAX_VALUE;
        private volatile ProofSet whole;
        private volatile ProofSet boxed;

        Mark(double low, double high, double[] bound, ProofNode node) {
            this.set = node.set;
            this.tile = node.tile;
            this.low = low;
            this.high = high;
            this.bound = bound;
        }

        ProofSet like(ProofSet other) {
            if (other instanceof ProofBox) {
                if (set instanceof ProofBox) return set;
                ProofSet box = boxed;
                if (box == null) boxed = box = ProofBox.around(set);
                return box;
            }
            if (!(set instanceof ProofBox) && set.shape == other.shape) return set;
            ProofSet made = whole;
            if (made == null || made.shape != other.shape) whole = made = set.in(other.shape);
            return made;
        }
    }

    private static final class Shelf extends ArrayList<Mark> {
        private static final long serialVersionUID = 1L;
        private transient volatile Mark[] sorted;
        private transient double[] west;
        private transient double widest;

        private Mark[] sorted() {
            Mark[] out = sorted;
            if (out != null) return out;
            synchronized (this) {
                if (sorted != null) return sorted;
                out = toArray(new Mark[0]);
                for (int i = 0; i < out.length; i++) out[i].index = i;
                java.util.Arrays.sort(out, (a, b) -> Double.compare(-a.bound[WEST], -b.bound[WEST]));
                double[] least = new double[out.length];
                double most = 0.0;
                for (int i = 0; i < out.length; i++) {
                    least[i] = -out[i].bound[WEST];
                    most = Math.max(most, out[i].bound[EAST] - least[i]);
                }
                west = least;
                widest = most;
                sorted = out;
                return out;
            }
        }

        int first(double from) {
            sorted();
            double at = from - widest - 2.0 * LOOSE;
            int low = 0;
            int high = west.length;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (west[middle] < at) low = middle + 1;
                else high = middle;
            }
            return low;
        }
    }

    private static final class Speed {
        final long vy;
        final boolean ground;

        Speed(double vy, boolean ground) {
            this.vy = Double.doubleToLongBits(vy + 0.0);
            this.ground = ground;
        }

        @Override
        public boolean equals(Object o) {
            Speed s = (Speed) o;
            return vy == s.vy && ground == s.ground;
        }

        @Override
        public int hashCode() {
            return (int) (vy ^ vy >>> 32) * 31 + (ground ? 1 : 0);
        }
    }

    private static final class Chart {
        static final int CELLS = 96;
        private final double y0;
        private final double v0;
        private final double perY;
        private final double perV;
        private final int[][] sums = new int[CELLS + 1][CELLS + 1];
        private final boolean none;

        Chart(List<double[]> spans) {
            double yMost = Double.NEGATIVE_INFINITY;
            double vMost = Double.NEGATIVE_INFINITY;
            double yLeast = Double.POSITIVE_INFINITY;
            double vLeast = Double.POSITIVE_INFINITY;
            for (double[] s : spans) {
                yLeast = Math.min(yLeast, s[0]);
                yMost = Math.max(yMost, s[1]);
                vLeast = Math.min(vLeast, s[2]);
                vMost = Math.max(vMost, s[3]);
            }
            none = spans.isEmpty();
            y0 = yLeast;
            v0 = vLeast;
            perY = (CELLS - 1) / Math.max(yMost - yLeast, 1.0e-3);
            perV = (CELLS - 1) / Math.max(vMost - vLeast, 1.0e-3);
            for (double[] s : spans) {
                int yTo = cell(s[1], y0, perY);
                int vTo = cell(s[3], v0, perV);
                for (int i = cell(s[0], y0, perY); i <= yTo; i++) for (int k = cell(s[2], v0, perV); k <= vTo; k++) sums[i + 1][k + 1] = 1;
            }
            for (int i = 1; i <= CELLS; i++) for (int k = 1; k <= CELLS; k++) sums[i][k] += sums[i - 1][k] + sums[i][k - 1] - sums[i - 1][k - 1];
        }

        private static int cell(double v, double from, double per) {
            return (int) Math.max(0.0, Math.min(CELLS - 1, Math.floor((v - from) * per)));
        }

        boolean any(double low, double high, double slow, double fast) {
            if (none || high < y0 || fast < v0) return false;
            if ((low - y0) * perY >= CELLS || (slow - v0) * perV >= CELLS) return false;
            int a = cell(low, y0, perY);
            int b = cell(high, y0, perY) + 1;
            int c = cell(slow, v0, perV);
            int d = cell(fast, v0, perV) + 1;
            return sums[b][d] - sums[a][d] - sums[b][c] + sums[a][c] > 0;
        }
    }

    private final Map<Integer, Chart> charts = new ConcurrentHashMap<Integer, Chart>();

    boolean level(int tick, double low, double high, double slow, double fast, boolean ground) {
        if (tick > last) return true;
        if (tick >= ticks.size()) return false;
        int key = 2 * tick + (ground ? 1 : 0);
        Chart chart = charts.get(key);
        if (chart == null) {
            List<double[]> spans = new ArrayList<double[]>();
            for (Map.Entry<Speed, List<Mark>> e : ticks.get(tick).entrySet()) {
                if (e.getKey().ground != ground) continue;
                double vy = Double.longBitsToDouble(e.getKey().vy);
                for (Mark m : e.getValue()) spans.add(new double[] {m.low - LOOSE, m.high + LOOSE, vy - SAME, vy + SAME});
            }
            for (Mark m : wide.get(tick)) if (m.ground == ground) spans.add(new double[] {m.low - LOOSE, m.high + LOOSE, m.slow - SAME, m.fast + SAME});
            charts.put(key, chart = new Chart(spans));
        }
        return chart.any(low, high, slow, fast);
    }

    private final List<Map<Speed, List<Mark>>> ticks = new ArrayList<Map<Speed, List<Mark>>>();
    private final List<List<Mark>> wide = new ArrayList<List<Mark>>();
    boolean rounded = ExactRun.ROUNDED;
    boolean loose;
    int last = Integer.MAX_VALUE;
    private int horizon;
    final List<Integer> kept = new ArrayList<Integer>();
    final List<Integer> level = new ArrayList<Integer>();

    static void revive(List<List<ProofSearch.Entry>> layers) {
        for (List<ProofSearch.Entry> layer : layers) for (ProofSearch.Entry e : layer) e.alive = e.hit;
        for (int t = layers.size() - 1; t >= 0; t--) {
            for (ProofSearch.Entry e : layers.get(t)) {
                if (!e.alive || e.sources == null) continue;
                for (ProofSearch.Entry s : e.sources) s.alive = true;
            }
        }
    }

    ProofTrail(List<List<ProofSearch.Entry>> layers) {
        revive(layers);
        mark(layers);
    }

    ProofTrail(List<List<ProofSearch.Entry>> layers, boolean marked) {
        if (!marked) revive(layers);
        mark(layers);
    }

    private ProofTrail(int horizon) {
        this.horizon = horizon;
    }

    static ProofTrail once(List<List<ProofSearch.Entry>> layers, int horizon) {
        ArrayDeque<ProofSearch.Entry> open = new ArrayDeque<ProofSearch.Entry>();
        for (List<ProofSearch.Entry> layer : layers) {
            for (ProofSearch.Entry e : layer) {
                e.alive = false;
                e.toGoal = e.hit ? 1 : 0;
                if (e.hit) open.add(e);
            }
        }
        while (!open.isEmpty()) {
            ProofSearch.Entry e = open.poll();
            e.alive = e.node.tick + e.toGoal <= horizon;
            for (int side = 0; side < 2; side++) {
                List<ProofSearch.Entry> from = side == 0 ? e.sources : e.late;
                if (from == null) continue;
                for (ProofSearch.Entry s : from) {
                    if (s == null || s.toGoal > 0) continue;
                    s.toGoal = e.toGoal + 1;
                    open.add(s);
                }
            }
        }
        ProofTrail out = new ProofTrail(horizon);
        out.mark(layers);
        Map<Speed, List<Mark>> all = new HashMap<Speed, List<Mark>>();
        for (Map<Speed, List<Mark>> marks : out.ticks) {
            for (Map.Entry<Speed, List<Mark>> m : marks.entrySet()) {
                List<Mark> list = all.get(m.getKey());
                if (list == null) all.put(m.getKey(), list = new Shelf());
                list.addAll(m.getValue());
            }
        }
        List<Mark> ranged = new Shelf();
        for (List<Mark> marks : out.wide) ranged.addAll(marks);
        out.ticks.clear();
        out.wide.clear();
        for (int t = 0; t <= horizon; t++) {
            out.ticks.add(all);
            out.wide.add(ranged);
        }
        return out;
    }

    private void mark(List<List<ProofSearch.Entry>> layers) {
        for (List<ProofSearch.Entry> layer : layers) {
            Map<Speed, List<Mark>> marks = new HashMap<Speed, List<Mark>>();
            List<Mark> ranged = new Shelf();
            int n = 0;
            int flat = 0;
            for (ProofSearch.Entry e : layer) {
                if (!e.alive) continue;
                n++;
                if (e.level()) flat++;
                if (e.shape != null) {
                    Mark mark = new Mark(e.low, e.high, bounds(e.node.set), e.node);
                    mark.slow = e.shape.slowest();
                    mark.fast = e.shape.fastest();
                    mark.ground = e.node.ground;
                    timed(mark, e);
                    ranged.add(mark);
                    continue;
                }
                Speed key = new Speed(e.node.vy, e.node.ground);
                List<Mark> list = marks.get(key);
                if (list == null) {
                    list = new Shelf();
                    marks.put(key, list);
                }
                Mark mark = new Mark(e.low, e.high, bounds(e.node.set), e.node);
                timed(mark, e);
                list.add(mark);
            }
            kept.add(n);
            level.add(flat);
            ticks.add(marks);
            wide.add(ranged);
        }
    }

    private void timed(Mark mark, ProofSearch.Entry e) {
        if (horizon == 0) return;
        mark.from = e.node.tick;
        mark.until = horizon - e.toGoal;
    }

    private static double[] bounds(ProofSet set) {
        double[] out = new double[SIDES * WIDTH];
        for (int i = 0; i < SIDES; i++) {
            for (int k = 0; k < LEADS.length; k++) out[i * WIDTH + k] = set.support(DX[i], DZ[i], LEADS[k]);
            out[i * WIDTH + LEADS.length] = set.supportSpeed(DX[i], DZ[i]);
        }
        return out;
    }

    boolean timeless() {
        return horizon > 0;
    }

    int size() {
        int n = 0;
        for (int k : kept) n += k;
        return n;
    }

    private boolean timely(Mark m, int tick) {
        return m.until >= tick && (loose || m.from <= tick);
    }

    boolean level(int tick, double low, double high, double vy, boolean ground) {
        if (tick > last) return true;
        if (tick >= ticks.size()) return false;
        List<Mark> list = ticks.get(tick).get(new Speed(vy, ground));
        if (list != null) for (Mark m : list) if (timely(m, tick) && m.low <= high + LOOSE && m.high >= low - LOOSE) return true;
        for (Mark m : wide.get(tick)) if (timely(m, tick) && m.ground == ground && m.low <= high + LOOSE && m.high >= low - LOOSE && m.slow <= vy + SAME && m.fast >= vy - SAME) return true;
        return false;
    }

    boolean meets(int tick, double low, double high, double vy, boolean ground, ProofSet set) {
        return tick > last || !near(tick, low, high, vy, vy, ground, set, null, true).isEmpty();
    }

    ProofSet within(int tick, double low, double high, double slow, double fast, boolean ground, ProofSet set, ProofTiles.Tile tile) {
        if (tick > last) return set;
        List<Mark> near = near(tick, low, high, slow, fast, ground, set, tile, MOST == 0);
        if (MOST == 0) return near.isEmpty() ? null : set;
        if (near.isEmpty()) return null;
        if (near.size() > MOST) return set;
        if (CHEAP && !(set instanceof ProofBox)) {
            List<ProofSet> others = new ArrayList<ProofSet>(near.size());
            for (Mark m : near) others.add(m.like(set));
            return set.meetAny(others);
        }
        ProofSet all = null;
        for (Mark m : near) {
            ProofSet part = set.meet(m.like(set));
            if (part == null) continue;
            if (all == null) all = part;
            else all.join(part);
        }
        return all;
    }

    private List<Mark> near(int tick, double low, double high, double slow, double fast, boolean ground, ProofSet set, ProofTiles.Tile tile, boolean one) {
        List<Mark> out = new ArrayList<Mark>(4);
        if (tick >= ticks.size()) return out;
        double[] own = null;
        if (slow == fast && !rounded) {
            List<Mark> list = ticks.get(tick).get(new Speed(slow, ground));
            if (list != null) own = near(out, list, false, tick, low, high, slow, fast, set, tile, own, one);
        } else {
            for (Map.Entry<Speed, List<Mark>> e : ticks.get(tick).entrySet()) {
                double vy = Double.longBitsToDouble(e.getKey().vy);
                if (e.getKey().ground == ground && vy >= slow - SAME && vy <= fast + SAME) own = near(out, e.getValue(), false, tick, low, high, slow, fast, set, tile, own, one);
            }
        }
        near(out, wide.get(tick), ground, tick, low, high, slow, fast, set, tile, own, one);
        return out;
    }

    private double[] near(List<Mark> out, List<Mark> list, boolean ground, int tick, double low, double high, double slow, double fast, ProofSet set, ProofTiles.Tile tile, double[] own, boolean one) {
        if (list.size() > FEW && !one) {
            if (own == null) own = bounds(set);
            Shelf shelf = (Shelf) list;
            Mark[] marks = shelf.sorted();
            int had = out.size();
            for (int i = shelf.first(-own[WEST]); i < marks.length; i++) {
                Mark m = marks[i];
                if (-m.bound[WEST] > own[EAST] + 2.0 * LOOSE) break;
                if (own[SOUTH] + m.bound[NORTH] < -LOOSE || own[NORTH] + m.bound[SOUTH] < -LOOSE) continue;
                if (!timely(m, tick) || m.low > high + LOOSE || m.high < low - LOOSE || m.slow > fast + SAME || m.fast < slow - SAME || m.ground != ground) continue;
                if (touch(own, m.bound) && !ProofTiles.apart(tile, m.tile)) out.add(m);
            }
            if (out.size() > had + 1) out.subList(had, out.size()).sort((a, b) -> Integer.compare(a.index, b.index));
            return own;
        }
        for (Mark m : list) {
            if (one && !out.isEmpty()) return own;
            if (!timely(m, tick) || m.low > high + LOOSE || m.high < low - LOOSE || m.slow > fast + SAME || m.fast < slow - SAME || m.ground != ground) continue;
            if (own == null) own = bounds(set);
            if (touch(own, m.bound) && !ProofTiles.apart(tile, m.tile)) out.add(m);
        }
        return own;
    }

    private static boolean touch(double[] a, double[] b) {
        for (int i = 0; i < SIDES; i++) {
            int j = (i + SIDES / 2) % SIDES;
            for (int k = 0; k < WIDTH; k++) if (a[i * WIDTH + k] + b[j * WIDTH + k] < -LOOSE) return false;
        }
        return true;
    }
}
