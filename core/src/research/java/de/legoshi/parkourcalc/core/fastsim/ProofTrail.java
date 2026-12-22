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

    private static final class Mark {
        final double low;
        final double high;
        final double[] bound;

        Mark(double low, double high, double[] bound) {
            this.low = low;
            this.high = high;
            this.bound = bound;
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

    private final List<Map<Speed, List<Mark>>> ticks = new ArrayList<Map<Speed, List<Mark>>>();
    final List<Integer> kept = new ArrayList<Integer>();

    ProofTrail(List<List<ProofSearch.Entry>> layers) {
        for (int t = layers.size() - 1; t >= 0; t--) {
            for (ProofSearch.Entry e : layers.get(t)) {
                if (!e.alive || e.sources == null) continue;
                for (ProofSearch.Entry s : e.sources) s.alive = true;
            }
        }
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
                list.add(new Mark(e.low, e.high, bounds(e.node.set)));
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
        if (tick >= ticks.size()) return false;
        List<Mark> list = ticks.get(tick).get(new Speed(vy, ground));
        if (list == null) return false;
        double[] own = null;
        for (Mark m : list) {
            if (m.low > high + LOOSE || m.high < low - LOOSE) continue;
            if (own == null) own = bounds(set);
            if (touch(own, m.bound)) return true;
        }
        return false;
    }

    private static boolean touch(double[] a, double[] b) {
        for (int i = 0; i < SIDES; i++) {
            int j = (i + SIDES / 2) % SIDES;
            for (int k = 0; k < WIDTH; k++) if (a[i * WIDTH + k] + b[j * WIDTH + k] < -LOOSE) return false;
        }
        return true;
    }
}
