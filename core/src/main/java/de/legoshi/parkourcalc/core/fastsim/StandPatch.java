package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

public final class StandPatch {

    public static final boolean ON = !"false".equals(System.getProperty("pkc.route.standMiss"));

    private static final double HALF = 0.3F;
    private static final double TALL = 1.8F;
    private static final double LEVEL = 1.0e-6;
    private static final double OVERLAP = 1.0e-5;
    private static final double WIDEST = 16.0;
    private static final double FASTEST_FALL = 4.0;
    private static final int MOST_WORLDS = 64;

    private final double[] ceilings;
    private final double[][] rects;

    private StandPatch(double[] ceilings, double[][] rects) {
        this.ceilings = ceilings;
        this.rects = rects;
    }

    public static StandPatch of(FastWorld world, FastWorld[] timeline, double x0, double x1, double z0, double z1, double height) {
        if (Double.isNaN(height) || Double.isInfinite(height) || !(x1 >= x0) || !(z1 >= z0) || x1 - x0 > WIDEST || z1 - z0 > WIDEST) {
            return null;
        }
        List<FastWorld> worlds = new ArrayList<FastWorld>();
        if (timeline == null) {
            worlds.add(world);
        } else {
            for (FastWorld w : timeline) {
                boolean known = false;
                for (FastWorld k : worlds) {
                    known |= k == w;
                }
                if (!known) {
                    worlds.add(w);
                }
                if (worlds.size() > MOST_WORLDS) {
                    return null;
                }
            }
        }
        TreeSet<Double> levels = new TreeSet<Double>();
        for (FastWorld w : worlds) {
            ceilings(w, x0, x1, z0, z1, height, levels);
        }
        double[] ceilings = new double[levels.size()];
        int n = 0;
        for (double level : levels) {
            ceilings[n++] = level;
        }
        double[][] rects = new double[ceilings.length + 1][];
        for (int k = 0; k <= ceilings.length; k++) {
            List<double[]> found = new ArrayList<double[]>();
            for (FastWorld w : worlds) {
                for (double[] r : standable(w, x0, x1, z0, z1, height, k == 0 ? height + TALL : ceilings[k - 1] + LEVEL)) {
                    boolean known = false;
                    for (double[] f : found) {
                        known |= Arrays.equals(f, r);
                    }
                    if (!known) {
                        found.add(r);
                    }
                }
            }
            if (k == 0 && found.isEmpty()) {
                return null;
            }
            rects[k] = new double[found.size() * 4];
            for (int i = 0; i < found.size(); i++) {
                System.arraycopy(found.get(i), 0, rects[k], i * 4, 4);
            }
        }
        return new StandPatch(ceilings, rects);
    }

    public double distance(double x, double feet, double z) {
        double[] r = rectsAt(feet);
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < r.length; i += 4) {
            best = Math.min(best, apart(r, i, x, z));
        }
        return Math.sqrt(best);
    }

    public double[] nearest(double x, double feet, double z) {
        double[] r = rectsAt(feet);
        double best = Double.POSITIVE_INFINITY;
        double[] out = null;
        for (int i = 0; i < r.length; i += 4) {
            double d = apart(r, i, x, z);
            if (d < best) {
                best = d;
                out = new double[]{r[i], r[i + 1], r[i + 2], r[i + 3]};
            }
        }
        return out;
    }

    private double[] rectsAt(double feet) {
        int k = 0;
        while (k < ceilings.length && ceilings[k] < feet + TALL - LEVEL) {
            k++;
        }
        return rects[k];
    }

    private static double apart(double[] r, int i, double x, double z) {
        double dx = x < r[i] ? r[i] - x : x > r[i + 1] ? x - r[i + 1] : 0.0;
        double dz = z < r[i + 2] ? r[i + 2] - z : z > r[i + 3] ? z - r[i + 3] : 0.0;
        return dx * dx + dz * dz;
    }

    @Override
    public String toString() {
        return Arrays.toString(ceilings) + " " + Arrays.deepToString(rects);
    }

    private static void ceilings(FastWorld world, double x0, double x1, double z0, double z1, double height, TreeSet<Double> levels) {
        for (int x = floor(x0 - HALF); x <= floor(x1 + HALF); x++) {
            for (int z = floor(z0 - HALF); z <= floor(z1 + HALF); z++) {
                for (int y = floor(height + TALL) - 1; y <= floor(height + TALL + FASTEST_FALL); y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int o = 0; o < kind.boxCount * 6; o += 6) {
                        double low = y + kind.boxes[o + 1];
                        if (low >= height + TALL) {
                            levels.add(low);
                        }
                    }
                }
            }
        }
    }

    private static List<double[]> standable(FastWorld world, double x0, double x1, double z0, double z1, double height, double head) {
        List<double[]> supports = new ArrayList<double[]>();
        List<double[]> walls = new ArrayList<double[]>();
        for (int x = floor(x0 - HALF) - 1; x <= floor(x1 + HALF) + 1; x++) {
            for (int z = floor(z0 - HALF) - 1; z <= floor(z1 + HALF) + 1; z++) {
                for (int y = floor(height) - 2; y <= floor(head); y++) {
                    BlockKind kind = world.at(x, y, z);
                    double[] b = kind.boxes;
                    for (int o = 0; o < kind.boxCount * 6; o += 6) {
                        double low = y + b[o + 1];
                        double top = y + b[o + 4];
                        double shrink = Math.abs(top - height) < LEVEL ? OVERLAP : 0.0;
                        double[] rect = {x + b[o] - HALF + shrink, x + b[o + 3] + HALF - shrink, z + b[o + 2] - HALF + shrink,
                                z + b[o + 5] + HALF - shrink};
                        if (shrink > 0.0) {
                            supports.add(rect);
                        } else if (top > height && low < head) {
                            walls.add(rect);
                        }
                    }
                }
            }
        }
        List<double[]> out = new ArrayList<double[]>();
        if (supports.isEmpty()) {
            return out;
        }
        double[] xs = cuts(x0, x1, supports, walls, 0);
        double[] zs = cuts(z0, z1, supports, walls, 2);
        for (int j = 0; j < Math.max(1, zs.length - 1); j++) {
            double lowZ = zs[j];
            double highZ = zs[Math.min(j + 1, zs.length - 1)];
            double[] open = null;
            for (int i = 0; i < Math.max(1, xs.length - 1); i++) {
                double lowX = xs[i];
                double highX = xs[Math.min(i + 1, xs.length - 1)];
                double mx = 0.5 * (lowX + highX);
                double mz = 0.5 * (lowZ + highZ);
                if (!inside(supports, mx, mz) || inside(walls, mx, mz)) {
                    open = null;
                } else if (open != null) {
                    open[1] = highX;
                } else {
                    open = new double[]{lowX, highX, lowZ, highZ};
                    out.add(open);
                }
            }
        }
        for (int i = 0; i < out.size(); i++) {
            for (int j = out.size() - 1; j > i; j--) {
                double[] a = out.get(i);
                double[] b = out.get(j);
                if (a[0] == b[0] && a[1] == b[1] && (a[3] == b[2] || a[2] == b[3])) {
                    a[2] = Math.min(a[2], b[2]);
                    a[3] = Math.max(a[3], b[3]);
                    out.remove(j);
                    j = out.size();
                }
            }
        }
        return out;
    }

    private static double[] cuts(double low, double high, List<double[]> supports, List<double[]> walls, int axis) {
        TreeSet<Double> set = new TreeSet<Double>();
        set.add(low);
        set.add(high);
        for (int k = 0; k < 2; k++) {
            for (double[] r : k == 0 ? supports : walls) {
                for (int e = axis; e < axis + 2; e++) {
                    if (r[e] > low && r[e] < high) {
                        set.add(r[e]);
                    }
                }
            }
        }
        double[] out = new double[set.size()];
        int n = 0;
        for (double v : set) {
            out[n++] = v;
        }
        return out;
    }

    private static boolean inside(List<double[]> rects, double x, double z) {
        for (double[] r : rects) {
            if (x > r[0] && x < r[1] && z > r[2] && z < r[3]) {
                return true;
            }
        }
        return false;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
