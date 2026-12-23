package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

final class ExactWater {

    static final boolean ON = !"false".equals(System.getProperty("pkc.exact.water"));
    static final double PUSH = 0.0342D;
    static final double THRUST = 0.02F;
    static final double SWIM = 0.03999999910593033D;
    static final double SINK = 0.02D;
    static final double HOP = 0.30000001192092896D;
    static final double LIFT = 0.6000000238418579D;
    static final double FLOW = 0.014D;
    static final double TIE = 2.0e-9;
    private static final double HEIGHT = 1.8F;
    private static final double HALF = ProofRuleLines.HALF;
    private static final double INSET = ProofRuleLines.INSET;
    private static final double SLACK = 1.0e-7;
    private static final double DEEP = 0.4000000059604645D;
    static final double LAVA_INSET = 0.10000000149011612D;
    private static final double[] STILL = {0.0D, 0.0D, 0.0D};
    static final Medium DRY = new Medium(1.0D, 1.0D, STILL);

    static final int IN_AIR = 1;
    static final int IN_WATER = 2;
    static final int IN_LAVA = 4;

    static final class Medium {
        final double keep;
        final double gain;
        final double[] flow;

        Medium(double keep, double gain, double[] flow) {
            this.keep = keep;
            this.gain = gain;
            this.flow = flow;
        }

        boolean wet() {
            return gain < 1.0D;
        }

        boolean flows() {
            return flow[0] != 0.0D || flow[2] != 0.0D;
        }

        double sinks(double vy) {
            return vy * gain - SINK;
        }

        boolean same(Medium o) {
            return keep == o.keep && gain == o.gain && Arrays.equals(flow, o.flow);
        }
    }

    static final class Piece {
        final ProofSet set;
        final Medium medium;

        Piece(ProofSet set, Medium medium) {
            this.set = set;
            this.medium = medium;
        }
    }

    static final class Run {
        final int axis;
        final double low;
        final double high;
        final boolean hop;

        Run(int axis, double low, double high, boolean hop) {
            this.axis = axis;
            this.low = low;
            this.high = high;
            this.hop = hop;
        }

        ProofSet cut(ProofSet set) {
            return axis < 0 || set == null ? set : set.cutNext(axis, low, high);
        }
    }

    static final double TALL = HEIGHT;

    private final Map<FastWorld, Movement189> flows = new IdentityHashMap<FastWorld, Movement189>();

    private final List<FastWorld> worlds;

    ExactWater(List<FastWorld> worlds) {
        this.worlds = worlds;
    }

    boolean near(double[] low, double[] high, double bottom, double top) {
        for (FastWorld world : worlds) {
            if ((world.near(floor(low[0] - HALF), floor(bottom) - 1, floor(low[1] - HALF), floor(high[0] + HALF), floor(top) + 1, floor(high[1] + HALF)) & (BlockKind.WATER | BlockKind.LAVA)) != 0) return true;
        }
        return false;
    }

    static boolean holdsLiquid(List<FastWorld> worlds, double[] region) {
        for (FastWorld world : worlds) {
            for (int x = floor(region[0]); x <= region[3]; x++) {
                for (int z = floor(region[2]); z <= region[5]; z++) {
                    for (int y = floor(region[1]) - 2; y <= region[4] + 2; y++) {
                        if (world.at(x, y, z).has(BlockKind.WATER | BlockKind.LAVA)) return true;
                    }
                }
            }
        }
        return false;
    }

    List<Piece> pieces(FastWorld world, ProofSet set, double[] cellX, double[] cellZ, double[] low, double[] high, double feet, double body) {
        List<Piece> out = new ArrayList<Piece>(2);
        double[] cutsX = strips(cellX[0], cellX[1]);
        double[] cutsZ = strips(cellZ[0], cellZ[1]);
        for (int i = 0; i + 1 < cutsX.length; i++) {
            ProofSet row = cutsX.length == 2 ? set : set.cutPlace(ProofSet.X, cutsX[i] - SLACK, cutsX[i + 1] + SLACK);
            if (row == null) continue;
            for (int j = 0; j + 1 < cutsZ.length; j++) {
                ProofSet part = cutsZ.length == 2 ? row : row.cutPlace(ProofSet.Z, cutsZ[j] - SLACK, cutsZ[j + 1] + SLACK);
                if (part == null) continue;
                double x = ProofRuleLines.within(cutsX[i], cutsX[i + 1], low[0], high[0]);
                double z = ProofRuleLines.within(cutsZ[j], cutsZ[j + 1], low[1], high[1]);
                Medium under = medium(world, x, z, feet - TIE, body);
                Medium over = medium(world, x, z, feet + TIE, body);
                add(out, part, under);
                if (!over.same(under)) add(out, part, over);
            }
        }
        return out;
    }

    List<Medium> media(FastWorld world, double[] cellX, double[] cellZ, double[] low, double[] high, double feet, double body) {
        List<Medium> out = new ArrayList<Medium>(2);
        double[] cutsX = strips(cellX[0], cellX[1]);
        double[] cutsZ = strips(cellZ[0], cellZ[1]);
        for (int i = 0; i + 1 < cutsX.length; i++) {
            if (cutsX.length > 2 && (cutsX[i] - SLACK > high[0] || cutsX[i + 1] + SLACK < low[0])) continue;
            for (int j = 0; j + 1 < cutsZ.length; j++) {
                if (cutsZ.length > 2 && (cutsZ[j] - SLACK > high[1] || cutsZ[j + 1] + SLACK < low[1])) continue;
                double x = ProofRuleLines.within(cutsX[i], cutsX[i + 1], low[0], high[0]);
                double z = ProofRuleLines.within(cutsZ[j], cutsZ[j + 1], low[1], high[1]);
                for (int side = -1; side <= 1; side += 2) {
                    Medium own = medium(world, x, z, feet + side * TIE, body);
                    boolean known = false;
                    for (Medium m : out) known |= m.same(own);
                    if (!known) out.add(own);
                }
            }
        }
        return out;
    }

    private static void add(List<Piece> out, ProofSet set, Medium medium) {
        for (int i = 0; i < out.size(); i++) {
            Piece p = out.get(i);
            if (!p.medium.same(medium) || set instanceof ExactLandSet) continue;
            ProofSet all = p.set.copy();
            all.join(set);
            out.set(i, new Piece(all, medium));
            return;
        }
        out.add(new Piece(set, medium));
    }

    private static boolean whole(double v) {
        return Math.abs(Math.rint(v) - v) < SLACK;
    }

    private static double[] strips(double low, double high) {
        double a = low + INSET;
        double b = high - INSET;
        boolean cutLow = !Double.isInfinite(low) && (whole(low + HALF) || whole(low - HALF)) && a < high;
        boolean cutHigh = !Double.isInfinite(high) && (whole(high + HALF) || whole(high - HALF)) && b > low;
        if (cutLow && cutHigh && a < b) return new double[] {low, a, b, high};
        if (cutLow) return new double[] {low, a, high};
        if (cutHigh) return new double[] {low, b, high};
        return new double[] {low, high};
    }

    List<double[]> entries(FastWorld world, double[] spanX, double[] spanZ, double atX, double atZ, double low, double body) {
        List<double[]> out = new ArrayList<double[]>(1);
        double[] cutsX = strips(spanX[0], spanX[1]);
        double[] cutsZ = strips(spanZ[0], spanZ[1]);
        for (int i = 0; i + 1 < cutsX.length; i++) {
            for (int j = 0; j + 1 < cutsZ.length; j++) {
                for (int side = -1; side <= 1; side += 2) {
                    double[] flow = flow(world, ProofRuleLines.within(cutsX[i], cutsX[i + 1], atX, atX), ProofRuleLines.within(cutsZ[j], cutsZ[j + 1], atZ, atZ), low + side * TIE, body);
                    double[] own = flow == null ? STILL : flow;
                    boolean known = false;
                    for (double[] o : out) known |= Arrays.equals(o, own);
                    if (!known) out.add(own);
                }
            }
        }
        return out;
    }

    private Medium medium(FastWorld world, double x, double z, double feet, double body) {
        double[] flow = flow(world, x, z, feet, body);
        if (flow != null) return new Medium((double) 0.8F, 0.800000011920929D, flow);
        return inLava(world, x, z, feet, body) ? new Medium(0.5D, 0.5D, STILL) : DRY;
    }

    private double[] flow(FastWorld world, double x, double z, double feet, double body) {
        double half = HALF - INSET;
        int y0 = floor(feet + DEEP + INSET);
        int y1 = floor(feet + body - DEEP - INSET + 1.0D) - 1;
        int x0 = floor(x - half);
        int x1 = floor(x + half);
        int z0 = floor(z - half);
        int z1 = floor(z + half);
        if ((world.near(x0, y0, z0, x1, y1, z1) & BlockKind.WATER) == 0) return null;
        boolean found = false;
        double vx = 0.0D;
        double vy = 0.0D;
        double vz = 0.0D;
        Movement189 model = null;
        for (int bx = x0; bx <= x1; bx++) {
            for (int y = y0; y <= y1; y++) {
                for (int bz = z0; bz <= z1; bz++) {
                    if (!world.at(bx, y, bz).has(BlockKind.WATER)) continue;
                    found = true;
                    if (model == null) model = model(world);
                    double[] own = model.flowVector(bx, y, bz, BlockKind.WATER);
                    vx += own[0];
                    vy += own[1];
                    vz += own[2];
                }
            }
        }
        if (!found) return null;
        double n = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        return n < 1.0E-4D ? STILL : new double[] {vx / n * FLOW, vy / n * FLOW, vz / n * FLOW};
    }

    private Movement189 model(FastWorld world) {
        Movement189 model = flows.get(world);
        if (model == null) {
            model = Movement189.on(world);
            flows.put(world, model);
        }
        return model;
    }

    private static boolean inLava(FastWorld world, double x, double z, double feet, double body) {
        double half = HALF - LAVA_INSET;
        int y0 = floor(feet + DEEP);
        int y1 = floor(feet + body - DEEP + 1.0D) - 1;
        for (int bx = floor(x - half); bx <= floor(x + half); bx++) {
            for (int bz = floor(z - half); bz <= floor(z + half); bz++) {
                for (int y = y0; y <= y1; y++) if (world.at(bx, y, bz).has(BlockKind.LAVA)) return true;
            }
        }
        return false;
    }

    int media(FastWorld world, double lowX, double highX, double lowZ, double highZ, double low, double high, double body) {
        double half = HALF - INSET;
        double deep = DEEP + INSET;
        double tall = body - DEEP - INSET;
        int out = 0;
        boolean sure = false;
        for (int x = floor(lowX - half - TIE); x <= floor(highX + half + TIE); x++) {
            for (int z = floor(lowZ - half - TIE); z <= floor(highZ + half + TIE); z++) {
                for (int y = floor(low + deep - TIE); y <= floor(high + tall + TIE); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.LAVA)) out |= IN_LAVA;
                    if (!kind.has(BlockKind.WATER)) continue;
                    out |= IN_WATER;
                    sure |= lowX + half - TIE >= x && highX - half + TIE < x + 1 && lowZ + half - TIE >= z && highZ - half + TIE < z + 1
                            && high + deep + TIE < y + 1 && low + tall - TIE >= y;
                }
            }
        }
        return sure ? IN_WATER : out | IN_AIR;
    }

    boolean flowing(FastWorld world, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    if (!world.at(x, y, z).has(BlockKind.WATER)) continue;
                    double[] own = model(world).flowVector(x, y, z, BlockKind.WATER);
                    if (own[0] != 0.0D || own[1] != 0.0D || own[2] != 0.0D) return true;
                }
            }
        }
        return false;
    }

    List<Run> runs(FastWorld world, List<double[]> boxes, double[] lowest, double[] highest, double bottom, double body) {
        List<Run> out = new ArrayList<Run>(2);
        boolean freeX = highest[0] > lowest[0];
        boolean freeZ = highest[1] > lowest[1];
        if (freeX && freeZ) {
            if (clear(world, boxes, lowest, highest, bottom, body, true)) out.add(new Run(-1, 0.0D, 0.0D, true));
            if (!clear(world, boxes, lowest, highest, bottom, body, false)) out.add(new Run(-1, 0.0D, 0.0D, false));
            return out;
        }
        int axis = freeX ? 0 : 1;
        double[] cuts = cuts(boxes, axis, lowest, highest, bottom, body);
        for (int i = 0; i < cuts.length; i++) {
            check(out, world, boxes, axis, lowest, cuts[i], cuts[i], bottom, body);
            if (i + 1 < cuts.length) check(out, world, boxes, axis, lowest, cuts[i], cuts[i + 1], bottom, body);
        }
        return out;
    }

    private static void check(List<Run> out, FastWorld world, List<double[]> boxes, int axis, double[] place, double low, double high, double bottom, double body) {
        double[] at = place.clone();
        at[axis] = (low + high) / 2;
        boolean free = clear(world, boxes, at, at, bottom, body, true);
        boolean shut = !clear(world, boxes, at, at, bottom, body, false);
        if (free) grow(out, axis, low, high, true);
        if (shut) grow(out, axis, low, high, false);
    }

    private static void grow(List<Run> out, int axis, double low, double high, boolean hop) {
        for (int i = out.size() - 1; i >= 0; i--) {
            Run r = out.get(i);
            if (r.hop != hop || r.high < low - 3 * SLACK) continue;
            out.set(i, new Run(axis, r.low, high + SLACK, hop));
            return;
        }
        out.add(new Run(axis, low - SLACK, high + SLACK, hop));
    }

    private static double[] cuts(List<double[]> boxes, int axis, double[] lowest, double[] highest, double bottom, double body) {
        double low = lowest[axis];
        double high = highest[axis];
        TreeSet<Double> found = new TreeSet<Double>();
        found.add(low);
        found.add(high);
        int side = axis == 0 ? 0 : 2;
        for (double[] b : boxes) {
            if (b[1] > bottom + body + TIE || b[4] < bottom - TIE) continue;
            inside(found, low, high, b[side] - HALF);
            inside(found, low, high, b[side + 3] + HALF);
        }
        for (int n = floor(low - HALF); n <= floor(high + HALF) + 1; n++) {
            inside(found, low, high, n - HALF);
            inside(found, low, high, n + HALF);
        }
        double[] out = new double[found.size()];
        int n = 0;
        for (double v : found) out[n++] = v;
        return out;
    }

    private static void inside(TreeSet<Double> found, double low, double high, double at) {
        if (at > low && at < high) found.add(at);
    }

    private static boolean clear(FastWorld world, List<double[]> boxes, double[] from, double[] to, double bottom, double body, boolean anywhere) {
        double pad = anywhere ? -TIE : TIE;
        double x0 = anywhere ? to[0] : from[0];
        double x1 = anywhere ? from[0] : to[0];
        double z0 = anywhere ? to[1] : from[1];
        double z1 = anywhere ? from[1] : to[1];
        double minX = x0 - HALF - pad;
        double maxX = x1 + HALF + pad;
        double minZ = z0 - HALF - pad;
        double maxZ = z1 + HALF + pad;
        double minY = bottom - pad;
        double maxY = bottom + body + pad;
        for (double[] b : boxes) {
            if (maxX > b[0] && minX < b[3] && maxY > b[1] && minY < b[4] && maxZ > b[2] && minZ < b[5]) return false;
        }
        for (int x = floor(minX); x <= floor(maxX); x++) {
            for (int y = floor(minY); y <= floor(maxY); y++) {
                for (int z = floor(minZ); z <= floor(maxZ); z++) {
                    if (world.at(x, y, z).has(BlockKind.WATER | BlockKind.LAVA)) return false;
                }
            }
        }
        return true;
    }

    static List<double[]> pools(List<FastWorld> worlds, double[] region) {
        List<double[]> out = new ArrayList<double[]>();
        double half = HALF + SLACK;
        for (int x = floor(region[0]); x <= region[3]; x++) {
            for (int z = floor(region[2]); z <= region[5]; z++) {
                for (int y = floor(region[1]) - 1; y <= region[4] + 2; y++) {
                    boolean wet = false;
                    for (FastWorld world : worlds) wet |= world.at(x, y, z).has(BlockKind.WATER | BlockKind.LAVA);
                    if (wet) out.add(new double[] {x - half, y - HEIGHT + DEEP, z - half, x + 1 + half, y + 1 - DEEP + SLACK, z + 1 + half});
                }
            }
        }
        return out;
    }

    static double[] soar(int ticks, double start, double cut) {
        double first = Math.max(0.3332D, start) + SWIM + 2.0 * FLOW + SLACK;
        return thrown(ticks, first, Math.max(HOP, first * 0.800000011920929D - SINK), cut);
    }

    static double[] sink(int ticks, double start, double cut) {
        double first = start - 2.0 * FLOW;
        return thrown(ticks, first, first * 0.800000011920929D - SINK - SLACK, cut);
    }

    private static double[] thrown(int ticks, double first, double then, double cut) {
        double[] out = new double[ticks + 1];
        double v = first;
        for (int n = 1; n <= ticks; n++) {
            out[n] = out[n - 1] + v;
            v = n == 1 ? then : (v - 0.08D) * 0.9800000190734863D;
            if (n > 1 && Math.abs(v) < cut) v = 0.0D;
        }
        return out;
    }

    static double[] rebounds(double speed) {
        double[] out = new double[4];
        for (int i = 0; i < out.length; i++) out[i] = -(speed + i / 2 * SWIM) * (i % 2 == 0 ? 0.800000011920929D : 0.5D) - SINK + LIFT;
        return out;
    }

    static double[] moves(double speed) {
        double[] thrown = {speed, speed + SWIM};
        double[] out = new double[thrown.length * 3 + 2];
        int n = 0;
        for (double m : thrown) {
            out[n++] = m;
            out[n++] = m * 0.800000011920929D - SINK + LIFT;
            out[n++] = m * 0.5D - SINK + LIFT;
        }
        out[n++] = LIFT - SINK;
        out[n] = LIFT;
        return out;
    }

    private static int floor(double v) {
        return ProofRules.floor(v);
    }
}
