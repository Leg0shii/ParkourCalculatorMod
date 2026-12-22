package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PlanWholeSides {

    static final class Choice {
        final int tick;
        final double[] rect;
        final int side;
        double[] aim;
        boolean feet;
        boolean stops;
        boolean met;

        Choice(int tick, double[] aim) {
            this(tick, null, 0);
            this.aim = aim;
        }

        Choice(int tick, double[] rect, int side) {
            this.tick = tick;
            this.rect = rect;
            this.side = side;
        }

        long key() {
            long key = 31L * (31L * tick + side) + (stops ? 7L : 0L) + (feet ? 13L : 0L);
            key = mixed(mixed(key, rect), aim);
            key = (key ^ key >>> 30) * 0xBF58476D1CE4E5B9L;
            key = (key ^ key >>> 27) * 0x94D049BB133111EBL;
            return key ^ key >>> 31;
        }

        private static long mixed(long key, double[] values) {
            long mixed = key * 1000003L + (values == null ? 1L : 2L);
            for (int k = 0; values != null && k < values.length; k++) {
                mixed = mixed * 1000003L + Double.doubleToLongBits(values[k]);
            }
            return mixed;
        }

        private boolean on(int tick, double[] rects, int at) {
            return this.tick == tick && side != STAND && rect[0] == rects[at] && rect[1] == rects[at + 1] && rect[2] == rects[at + 2] && rect[3] == rects[at + 3];
        }
    }

    static final int WEST = 0;
    static final int EAST = 1;
    static final int NORTH = 2;
    static final int SOUTH = 3;
    static final int STAND = 4;
    private static final boolean TURNS = !"false".equals(System.getProperty("pkc.whole.turns"));
    private static final boolean JOINS = !"false".equals(System.getProperty("pkc.whole.joins"));
    private static final double TURNED = 1.0e-5;
    private static final double HAIR = 1.0e-9;
    private static final double BESIDE = "false".equals(System.getProperty("pkc.whole.pinched")) ? 0.0 : 2.0e-3;

    boolean open;
    int from;
    final List<Choice> made = new ArrayList<Choice>();
    final boolean[] asked = new boolean[WindowRollout.MAX_TICKS + 1];
    double deepest;
    int deepestTick;
    private boolean deepestFeet;
    private boolean deepestStuck;
    final double[] deepestRect = new double[4];
    final double[] ways = new double[4];
    private final double[] now = new double[4];
    final PlanWholeStands stands = new PlanWholeStands();
    private PlanWholeStands.Union outside;
    private Choice[] here = new Choice[16];
    private int hereCount;
    private int hereTick = -1;
    private final Standing[] standings = new Standing[WindowRollout.MAX_TICKS + 1];

    void forget() {
        deepest = -Double.MAX_VALUE;
        Arrays.fill(asked, false);
        hereTick = -1;
        stands.forget();
        for (Choice c : made) {
            c.met = false;
        }
    }

    boolean takes(WindowRows rows, int t, FastPlayer p, double[] rects, int at, boolean atFeet, double[] box) {
        gather(from + t);
        for (int i = 0; i < hereCount; i++) {
            Choice c = here[i];
            if (c.on(from + t, rects, at)) {
                c.feet = atFeet;
                limit(rows, t, p, c, atFeet, box);
                return true;
            }
        }
        if (!open) {
            return false;
        }
        now[WEST] = p.posX - rects[at];
        now[EAST] = rects[at + 1] - p.posX;
        now[NORTH] = p.posZ - rects[at + 2];
        now[SOUTH] = rects[at + 3] - p.posZ;
        double depth = Math.min(Math.min(now[WEST], now[EAST]), Math.min(now[NORTH], now[SOUTH])) + rows.margin;
        boolean stuck = false;
        if (TURNS && atFeet && (t > 1 || from == 0) && rows.xFirst()) {
            double before = rows.before(t).posZ;
            double north = before - rects[at + 2];
            double south = rects[at + 3] - before;
            double turned = Math.min(Math.min(now[WEST], now[EAST]), Math.min(north, south));
            if (turned > TURNED && turned + rows.margin > depth) {
                depth = turned + rows.margin;
                now[NORTH] = Math.max(now[NORTH], north);
                now[SOUTH] = Math.max(now[SOUTH], south);
                stuck = t == 1;
            }
        }
        if (depth > deepest) {
            deepest = depth;
            deepestTick = from + t;
            deepestFeet = atFeet;
            deepestStuck = stuck;
            outside = null;
            System.arraycopy(rects, at, deepestRect, 0, 4);
            System.arraycopy(now, 0, ways, 0, 4);
        }
        return true;
    }

    List<double[]> stands(int t, FastPlayer p, List<double[]> rects, double inset) {
        return stands(t, p, rects, inset, false);
    }

    List<double[]> stands(int t, FastPlayer p, List<double[]> all, double inset, boolean steps) {
        List<double[]> rects = JOINS ? stands.joined(t, all) : all;
        if (rects.size() < 2) {
            return rects;
        }
        gather(from + t);
        for (int i = 0; i < hereCount; i++) {
            Choice c = here[i];
            if (c.side == STAND && (!JOINS || c.rect == PlanWholeStands.ANYWHERE)) {
                return Collections.singletonList(c.rect);
            }
            if (c.side == STAND) {
                rects = PlanWholeStands.inside(rects, c.rect);
                steps = false;
            }
        }
        if (rects.size() < 2) {
            return rects;
        }
        if (!open) {
            return rects;
        }
        PlanWholeStands.Union union = stands.of(t, rects, steps && !steppedBeside(from + t));
        double out = union.outside(p.posX, p.posZ, inset);
        if (out > deepest) {
            deepest = out;
            deepestTick = from + t;
            outside = union;
        }
        return union.hull;
    }

    private boolean steppedBeside(int tick) {
        for (Choice c : made) {
            if (c.rect == PlanWholeStands.ANYWHERE && Math.abs(c.tick - tick) == 1) {
                return true;
            }
        }
        return false;
    }

    private void gather(int tick) {
        if (hereTick == tick) {
            return;
        }
        hereTick = tick;
        hereCount = 0;
        for (int i = made.size() - 1; i >= 0; i--) {
            Choice c = made.get(i);
            if (c.tick == tick) {
                here = hereCount == here.length ? Arrays.copyOf(here, 2 * hereCount) : here;
                here[hereCount++] = c;
            }
        }
    }

    private static final class Standing {
        List<double[]> support;
        double[] rects;
        int count;
        Choice[] choices;
        List<double[]> left;

        boolean same(List<double[]> support, double[] rects, int count, Choice[] here, int hereCount) {
            boolean out = this.support == support && this.rects == rects && this.count == count && choices.length == hereCount;
            for (int i = 0; out && i < hereCount; i++) {
                out = choices[i] == here[i];
            }
            return out;
        }
    }

    List<double[]> standing(int t, List<double[]> support, double[] rects, int count, boolean kept) {
        if (!kept) {
            return standing(t, support, rects, count);
        }
        gather(from + t);
        Standing known = standings[t];
        if (known == null || !known.same(support, rects, count, here, hereCount)) {
            known = new Standing();
            known.support = support;
            known.rects = rects;
            known.count = count;
            known.choices = Arrays.copyOf(here, hereCount);
            known.left = standing(t, support, rects, count);
            standings[t] = known;
        }
        return known.left;
    }

    List<double[]> standing(int t, List<double[]> support, double[] rects, int count) {
        List<double[]> out = null;
        for (int k = 0; k < support.size(); k++) {
            double[] was = support.get(k);
            double[] left = left(from + t, was, rects, count);
            if (left != was && out == null) {
                out = new ArrayList<double[]>(support.subList(0, k));
            }
            if (left != null && out != null) {
                out.add(left);
            }
        }
        return out == null ? support : out;
    }

    private double[] left(int tick, double[] was, double[] rects, int count) {
        double[] r = without(was, rects, count);
        gather(tick);
        for (int i = 0; i < hereCount; i++) {
            Choice c = here[i];
            if (r != null && (c.side == WEST && r[0] >= c.rect[0] - HAIR || c.side == EAST && r[1] <= c.rect[1] + HAIR
                    || c.side == NORTH && r[2] >= c.rect[2] - HAIR || c.side == SOUTH && r[3] <= c.rect[3] + HAIR)) {
                return null;
            }
        }
        return r;
    }

    static double[] without(double[] was, double[] rects, int count) {
        double[] r = was;
        for (int i = 0; i < count && r != null; i++) {
            r = cut(r, rects, 4 * i);
        }
        return r;
    }

    private static double[] cut(double[] r, double[] rects, int at) {
        for (int axis = 0; axis < 4; axis += 2) {
            int across = 2 - axis;
            if (rects[at + across] > r[across] + HAIR || rects[at + across + 1] < r[across + 1] - HAIR || rects[at + axis] >= r[axis + 1] || rects[at + axis + 1] <= r[axis]) {
                continue;
            }
            boolean low = rects[at + axis] <= r[axis] + HAIR;
            boolean high = rects[at + axis + 1] >= r[axis + 1] - HAIR;
            if (low && high) {
                return null;
            }
            if (low || high) {
                double[] out = r.clone();
                out[low ? axis : axis + 1] = rects[at + (low ? axis + 1 : axis)];
                return out;
            }
        }
        return r;
    }

    private static void stop(WindowRows rows, int t, FastPlayer p, Choice c) {
        c.met = true;
        double[] r = c.rect;
        FastPlayer from = rows.before(t);
        boolean alongX = c.side < NORTH;
        int way = c.side % 2 == 0 ? 1 : -1;
        double past = way * ((alongX ? from.posX : from.posZ) - r[c.side]);
        if (t > 1) {
            rows.add(t - 1, alongX ? way : 0, alongX ? 0 : way, past);
        }
        FastPlayer q = c.side < NORTH ? rows.before(t) : p;
        double at = c.side < NORTH ? q.posZ : q.posX;
        int across = c.side < NORTH ? 2 : 0;
        int tick = c.side < NORTH ? t - 1 : t;
        if (tick > 0) {
            rows.add(tick, across == 0 ? 1 : 0, across / 2, at - r[across + 1]);
            rows.add(tick, across == 0 ? -1 : 0, -across / 2, r[across] - at);
        }
    }

    void stops(WindowRows rows, FastPlayer[] states) {
        for (Choice c : made) {
            if (c.stops && !c.met) {
                stop(rows, c.tick - from, states[c.tick - from], c);
            }
        }
    }

    private static void limit(WindowRows rows, int t, FastPlayer p, Choice c, boolean atFeet, double[] box) {
        double[] r = c.rect;
        if (c.side == WEST) {
            box[1] = Math.min(box[1], r[0]);
        } else if (c.side == EAST) {
            box[0] = Math.max(box[0], r[1]);
        } else if (c.side == NORTH) {
            box[3] = Math.min(box[3], r[2]);
        } else {
            box[2] = Math.max(box[2], r[3]);
        }
        if (c.stops) {
            stop(rows, t, p, c);
        }
        if (c.side >= NORTH && atFeet && t > 1 && p.posX > r[0] - BESIDE && p.posX < r[1] + BESIDE) {
            double before = rows.before(t).posZ;
            rows.add(t - 1, 0, c.side == NORTH ? 1 : -1, (c.side == NORTH ? before - r[2] : r[3] - before) + HAIR);
        }
    }

    static boolean fits(int side, double[] rect, double west, double east, double north, double south) {
        return side == WEST ? west <= rect[0] : side == EAST ? east >= rect[1] : side == NORTH ? north <= rect[2] : south >= rect[3];
    }

    Choice[] children() {
        int tick = deepestTick;
        double[] rect = deepestRect.clone();
        final double[] ways = this.ways.clone();
        if (outside != null) {
            return outside.children(tick);
        }
        Integer[] order = {WEST, EAST, NORTH, SOUTH};
        Arrays.sort(order, (a, b) -> Double.compare(ways[a], ways[b]));
        List<Choice> out = new ArrayList<Choice>();
        for (int side : order) {
            if (!deepestStuck || side < NORTH || ways[side] <= TURNED) {
                Choice c = new Choice(tick, rect, side);
                c.feet = deepestFeet;
                out.add(c);
            }
        }
        return out.toArray(new Choice[0]);
    }
}
