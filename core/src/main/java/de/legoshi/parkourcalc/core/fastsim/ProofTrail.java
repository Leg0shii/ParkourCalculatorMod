package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ProofTrail {

    private static final int SIDES = 8;
    private static final double[] LEADS = {0.0, 1.0, 2.7361, 6.0, 11.0};
    private static final int WIDTH = LEADS.length + 1;
    private static final double[] DX = {1, 0.5, 0, -0.5, -1, -0.5, 0, 0.5};
    private static final double[] DZ = {0, 0.5, 1, 0.5, 0, -0.5, -1, -0.5};
    private static final double LOOSE = 1.0e-6;
    private static final int MOST = Integer.getInteger("pkc.proof.meets", 64);

    private static final class Mark {
        final double low;
        final double high;
        final double[] bound;
        private final ProofSet set;
        private volatile ProofSet whole;
        private volatile ProofSet boxed;

        Mark(double low, double high, double[] bound, ProofSet set) {
            this.set = set;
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
            if (!(set instanceof ProofBox)) return set;
            ProofSet made = whole;
            if (made == null) whole = made = spread(set);
            return made;
        }
    }

    private static ProofSet spread(ProofSet box) {
        double[] h = new double[ProofSet.ANGLES * ProofSet.WIDTH];
        for (int p = 0; p < ProofSet.ANGLES; p++) {
            int row = p * ProofSet.WIDTH;
            for (int k = 0; k < ProofSet.COUNT; k++) h[row + k] = box.support(ProofSet.PX[p], ProofSet.PZ[p], ProofSet.LEADS[k]);
            h[row + ProofSet.SPEED] = box.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p]);
        }
        return new ProofSet(h);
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

    private final List<Map<Speed, List<Mark>>> ticks = new ArrayList<Map<Speed, List<Mark>>>();
    final List<Integer> kept = new ArrayList<Integer>();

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

    private void mark(List<List<ProofSearch.Entry>> layers) {
        for (List<ProofSearch.Entry> layer : layers) {
            Map<Speed, List<Mark>> marks = new HashMap<Speed, List<Mark>>();
            int n = 0;
            for (ProofSearch.Entry e : layer) {
                if (!e.alive) continue;
                n++;
                Speed key = new Speed(e.node.vy, e.node.ground);
                List<Mark> list = marks.get(key);
                if (list == null) {
                    list = new ArrayList<Mark>();
                    marks.put(key, list);
                }
                list.add(new Mark(e.low, e.high, bounds(e.node.set), e.node.set));
            }
            kept.add(n);
            ticks.add(marks);
        }
    }

    private static double[] bounds(ProofSet set) {
        double[] out = new double[SIDES * WIDTH];
        for (int i = 0; i < SIDES; i++) {
            for (int k = 0; k < LEADS.length; k++) out[i * WIDTH + k] = set.support(DX[i], DZ[i], LEADS[k]);
            out[i * WIDTH + LEADS.length] = set.supportSpeed(DX[i], DZ[i]);
        }
        return out;
    }

    boolean level(int tick, double low, double high, double vy, boolean ground) {
        if (tick >= ticks.size()) return false;
        List<Mark> list = ticks.get(tick).get(new Speed(vy, ground));
        if (list == null) return false;
        for (Mark m : list) if (m.low <= high + LOOSE && m.high >= low - LOOSE) return true;
        return false;
    }

    boolean meets(int tick, double low, double high, double vy, boolean ground, ProofSet set) {
        return !near(tick, low, high, vy, ground, set, true).isEmpty();
    }

    ProofSet within(int tick, double low, double high, double vy, boolean ground, ProofSet set) {
        if (MOST == 0) return meets(tick, low, high, vy, ground, set) ? set : null;
        List<Mark> near = near(tick, low, high, vy, ground, set, false);
        if (near.isEmpty()) return null;
        if (near.size() > MOST) return set;
        ProofSet all = null;
        for (Mark m : near) {
            ProofSet part = set.meet(m.like(set));
            if (part == null) continue;
            if (all == null) all = part;
            else all.join(part);
        }
        return all;
    }

    private List<Mark> near(int tick, double low, double high, double vy, boolean ground, ProofSet set, boolean one) {
        List<Mark> out = new ArrayList<Mark>(4);
        if (tick >= ticks.size()) return out;
        List<Mark> list = ticks.get(tick).get(new Speed(vy, ground));
        if (list == null) return out;
        double[] own = null;
        for (Mark m : list) {
            if (m.low > high + LOOSE || m.high < low - LOOSE) continue;
            if (own == null) own = bounds(set);
            if (!touch(own, m.bound)) continue;
            out.add(m);
            if (one) break;
        }
        return out;
    }

    private static boolean touch(double[] a, double[] b) {
        for (int i = 0; i < SIDES; i++) {
            int j = (i + SIDES / 2) % SIDES;
            for (int k = 0; k < WIDTH; k++) if (a[i * WIDTH + k] + b[j * WIDTH + k] < -LOOSE) return false;
        }
        return true;
    }
}
