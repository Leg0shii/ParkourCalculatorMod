package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class PlanPool {

    static final double KICK = 0.30000001192092896;
    static final double LIFT = 0.03999999910593033;
    static final double PUSH = 0.02;
    static final double DRAG = 0.8F;
    static final double SINK = 0.02;
    private static final int MOST_STROKES = 30;
    private static final double STEPS = 10.0;
    private static final double EDGE = 0.499;
    private static final long MIXING = 0x9E3779B97F4A7C15L;
    static final double RAISED = 0.6000000238418579;
    static final double INSET = 0.4000000059604645 + 0.001;
    static final double REACH = WindowScene.HALF_WIDTH - 0.001;

    final int west;
    final int east;
    final int north;
    final int south;
    final int low;
    final int high;
    long[] outer;
    long[] inner;
    long[] core;
    int[] walls = new int[0];
    private double floor = -Double.MAX_VALUE;
    private final Map<Entry, Kick[][]> kicks = new ConcurrentHashMap<Entry, Kick[][]>();
    private final Map<Entry, Swims> swims = new ConcurrentHashMap<Entry, Swims>();
    private final Map<Integer, PlanCells[]> near = new ConcurrentHashMap<Integer, PlanCells[]>();
    private volatile Kinds kinds;

    static final class Swims {
        final int[][] heights;
        final int[][] ticks;

        private Swims(int kinds) {
            this.heights = new int[kinds][];
            this.ticks = new int[kinds][];
        }
    }

    private static final class Kinds {
        final int[] of;
        final PlanLadder[] each;

        Kinds(int[] of, PlanLadder[] each) {
            this.of = of;
            this.each = each;
        }
    }

    static final class Kick {
        final int wall;
        final double y;
        final int presses;
        final int ticks;

        Kick(int wall, double y, int presses, int ticks) {
            this.wall = wall;
            this.y = y;
            this.presses = presses;
            this.ticks = ticks;
        }
    }

    private static final class Stroke {
        final double y;
        final int presses;
        final int ticks;
        final int key;
        final boolean blocked;

        Stroke(double y, int presses, int ticks, boolean blocked) {
            this.y = y;
            this.presses = presses;
            this.ticks = ticks;
            this.key = height(y) * MOST_STROKES + ticks - 1;
            this.blocked = blocked;
        }
    }

    private static final class Entry {
        final double height;
        final double motion;

        Entry(double height, double motion) {
            this.height = height;
            this.motion = motion;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Entry && ((Entry) o).height == height && ((Entry) o).motion == motion;
        }

        @Override
        public int hashCode() {
            long mixed = (Double.doubleToLongBits(height) * MIXING ^ Double.doubleToLongBits(motion)) * MIXING;
            return (int) (mixed >>> 32);
        }
    }

    private PlanPool(int west, int east, int north, int south, int low, int high) {
        this.west = west;
        this.east = east;
        this.north = north;
        this.south = south;
        this.low = low;
        this.high = high;
    }

    static List<PlanPool> collect(FastWorld world, int[] low, int[] high) {
        List<PlanPool> out = new ArrayList<PlanPool>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                int from = Integer.MIN_VALUE;
                for (int y = low[1]; y <= high[1] + 1; y++) {
                    boolean wet = y <= high[1] && world.at(x, y, z).has(BlockKind.WATER);
                    if (wet && from == Integer.MIN_VALUE) {
                        from = y;
                    }
                    if (!wet && from != Integer.MIN_VALUE) {
                        out.add(new PlanPool(x, x, z, z, from, y - 1));
                        from = Integer.MIN_VALUE;
                    }
                }
            }
        }
        for (boolean joined = true; joined; ) {
            joined = false;
            for (int i = 0; i < out.size() && !joined; i++) {
                for (int j = i + 1; j < out.size() && !joined; j++) {
                    PlanPool both = out.get(i).joined(out.get(j));
                    if (both != null) {
                        out.set(i, both);
                        out.remove(j);
                        joined = true;
                    }
                }
            }
        }
        return out;
    }

    private PlanPool joined(PlanPool o) {
        if (low != o.low || high != o.high) {
            return null;
        }
        boolean beside = north == o.north && south == o.south && (east + 1 == o.west || o.east + 1 == west);
        boolean behind = west == o.west && east == o.east && (south + 1 == o.north || o.south + 1 == north);
        return !beside && !behind ? null : new PlanPool(Math.min(west, o.west), Math.max(east, o.east),
                Math.min(north, o.north), Math.max(south, o.south), low, high);
    }

    int[] kinds(PlanLadder[] all) {
        return kindsOf(all).of;
    }

    private Kinds kindsOf(PlanLadder[] all) {
        Kinds known = kinds;
        if (known == null) {
            int[] of = new int[walls.length];
            List<PlanLadder> each = new ArrayList<PlanLadder>();
            for (int i = 0; i < of.length; i++) {
                PlanLadder wall = all[walls[i]];
                of[i] = -1;
                for (int k = 0; k < each.size() && of[i] < 0; k++) {
                    of[i] = alike(each.get(k), wall) ? k : -1;
                }
                if (of[i] < 0) {
                    of[i] = each.size();
                    each.add(wall);
                }
            }
            known = new Kinds(of, each.toArray(new PlanLadder[0]));
            kinds = known;
        }
        return known;
    }

    private static boolean alike(PlanLadder a, PlanLadder b) {
        return a.bottom == b.bottom && a.top == b.top && a.dry() == b.dry();
    }

    Swims swims(PlanLadder[] all, double height, double motion) {
        Entry entry = new Entry(height, motion);
        Swims known = swims.get(entry);
        if (known == null) {
            known = swimsFrom(kindsOf(all).each, height, motion);
            swims.put(entry, known);
        }
        return known;
    }

    private static final ThreadLocal<Strokes> STROKES = ThreadLocal.withInitial(Strokes::new);

    private static final class Strokes {
        final double[] ys = new double[MOST_STROKES * (MOST_STROKES + 1)];
        final int[] ticks = new int[ys.length];
        final int[] heights = new int[ys.length];
        final boolean[] blocked = new boolean[ys.length];
    }

    private Swims swimsFrom(PlanLadder[] kinds, double height, double motion) {
        Strokes strokes = STROKES.get();
        double[] ys = strokes.ys;
        int[] ticks = strokes.ticks;
        int[] heights = strokes.heights;
        boolean[] blocked = strokes.blocked;
        int n = 0;
        double deepest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        for (int first = 0; first < 2; first++) {
            double y = height;
            double vy = motion;
            for (int change = 1; change <= MOST_STROKES && spans(y); change++) {
                double turnedY = y;
                double turnedVy = vy;
                for (int t = change; t <= MOST_STROKES && spans(turnedY); t++) {
                    double v = PlanReach.settled(turnedVy) + (t == change ? first : 1 - first) * LIFT;
                    turnedVy = sinks(turnedY, v) ? sinking(v) : sinking(0.0);
                    v = sunk(turnedY, v);
                    turnedY += v;
                    ys[n] = turnedY;
                    ticks[n] = t;
                    blocked[n++] = blocksKick(turnedY, v);
                    deepest = Math.min(deepest, turnedY);
                    highest = Math.max(highest, turnedY);
                    if (t == change) {
                        y = turnedY;
                        vy = turnedVy;
                    }
                }
            }
        }
        int low = n == 0 ? 0 : height(deepest);
        int[] at = new int[n == 0 ? 0 : height(highest) - low + 1];
        for (int i = 0; i < n; i++) {
            heights[i] = height(ys[i]) - low;
        }
        Swims out = new Swims(kinds.length);
        for (int k = 0; k < kinds.length; k++) {
            if (highest + WindowScene.BODY <= kinds[k].bottom || deepest >= kinds[k].top) {
                continue;
            }
            boolean dry = kinds[k].dry();
            for (int i = 0; i < n; i++) {
                if ((dry || !blocked[i]) && kinds[k].touches(ys[i])) {
                    at[heights[i]] |= 1 << ticks[i];
                }
            }
            int found = 0;
            for (int h : at) {
                found += h == 0 ? 0 : 1;
            }
            if (found > 0) {
                out.heights[k] = new int[found];
                out.ticks[k] = new int[found];
                for (int h = at.length - 1; h >= 0; h--) {
                    if (at[h] != 0) {
                        out.heights[k][--found] = low + h;
                        out.ticks[k][found] = at[h];
                        at[h] = 0;
                    }
                }
            }
        }
        return out;
    }

    double[] shores() {
        return new double[]{high + 1 - INSET, low - WindowScene.BODY + INSET};
    }

    PlanCells[] near(int radius, PlanMap map, PlanQuickGrow grow) {
        PlanCells[] known = near.get(radius);
        if (known == null) {
            known = new PlanCells[walls.length];
            PlanCells[] bare = radius == 0 ? new PlanCells[known.length] : near(0, map, grow);
            for (int i = 0; i < known.length; i++) {
                PlanCells strip = bare[i];
                if (radius == 0) {
                    strip = new PlanCells(0, map.rows - 1, 0, map.words - 1);
                    strip.bits = map.strips[walls[i]];
                }
                known[i] = strip == null ? null : grow.grown(strip, radius, null);
            }
            near.put(radius, known);
        }
        return known;
    }

    Kick[][] kicksByWall(PlanLadder[] all, double height, double motion) {
        Entry entry = new Entry(height, motion);
        Kick[][] known = kicks.get(entry);
        if (known == null) {
            known = kicksFrom(all, height, motion);
            kicks.put(entry, known);
        }
        return known;
    }

    private Kick[][] kicksFrom(PlanLadder[] all, double height, double motion) {
        List<Stroke> strokes = strokes(height, motion);
        Kick[][] out = new Kick[walls.length][];
        for (int i = 0; i < walls.length; i++) {
            PlanLadder wall = all[walls[i]];
            for (int k = 0; k < i && out[i] == null; k++) {
                PlanLadder other = all[walls[k]];
                if (other.bottom == wall.bottom && other.top == wall.top && other.dry() == wall.dry()) {
                    out[i] = moved(out[k], walls[i]);
                }
            }
            if (out[i] == null) {
                Map<Integer, Kick> best = new LinkedHashMap<Integer, Kick>();
                for (Stroke s : strokes) {
                    if (wall.touches(s.y) && (wall.dry() || !s.blocked)) {
                        Kick known = best.get(s.key);
                        if (known == null || s.y > known.y) {
                            best.put(s.key, new Kick(walls[i], s.y, s.presses, s.ticks));
                        }
                    }
                }
                out[i] = best.values().toArray(new Kick[0]);
            }
        }
        return out;
    }

    private static Kick[] moved(Kick[] kicks, int wall) {
        Kick[] out = new Kick[kicks.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = new Kick(wall, kicks[i].y, kicks[i].presses, kicks[i].ticks);
        }
        return out;
    }

    private List<Stroke> strokes(double height, double motion) {
        List<Stroke> out = new ArrayList<Stroke>();
        for (int first = 0; first < 2; first++) {
            for (int change = 1; change <= MOST_STROKES; change++) {
                double y = height;
                double vy = motion;
                int presses = 0;
                for (int n = 0; n < MOST_STROKES && spans(y); n++) {
                    int jump = n < change ? first : 1 - first;
                    double v = PlanReach.settled(vy) + jump * LIFT;
                    vy = sinks(y, v) ? sinking(v) : sinking(0.0);
                    v = sunk(y, v);
                    y += v;
                    presses |= jump << n;
                    if (n >= change - 1) {
                        out.add(new Stroke(y, presses, n + 1, blocksKick(y, v)));
                    }
                }
            }
        }
        return out;
    }

    void floor(FastWorld world) {
        for (int x = west; x <= east; x++) {
            for (int z = north; z <= south; z++) {
                BlockKind under = world.at(x, low - 1, z);
                if (!under.has(BlockKind.FULL_SIDE) || under.has(BlockKind.SLIME | BlockKind.SOUL_SAND)) {
                    return;
                }
            }
        }
        floor = low;
    }

    boolean floored() {
        return floor == low;
    }

    boolean sinks(double feet, double motion) {
        return feet + motion >= floor;
    }

    double sunk(double feet, double motion) {
        return Math.max(motion, floor - feet);
    }

    static double level(int height) {
        return height / STEPS;
    }

    static int height(double y) {
        return (int) Math.round(y * STEPS);
    }

    static double[] edges(int height) {
        return new double[]{(height + EDGE) / STEPS, (height - EDGE) / STEPS};
    }

    static double sinking(double motion) {
        return motion * DRAG - SINK;
    }

    boolean spans(double feet) {
        return side(feet) == 0;
    }

    int side(double feet) {
        return WindowScene.floor(feet + INSET) > high ? 1 : WindowScene.floor(feet + WindowScene.BODY - INSET) < low ? -1 : 0;
    }

    boolean blocksKick(double feet, double motion) {
        double raised = feet - motion + sinking(motion) + RAISED;
        return WindowScene.floor(raised) <= high && WindowScene.floor(raised + WindowScene.BODY) >= low;
    }

    double[] rect() {
        return new double[]{west - REACH, east + 1 + REACH, north - REACH, south + 1 + REACH};
    }

    double[] coreRect() {
        double[] r = rect();
        return new double[]{r[0] + PlanLadder.GLIDE, r[1] - PlanLadder.GLIDE, r[2] + PlanLadder.GLIDE, r[3] - PlanLadder.GLIDE};
    }

    double[] dryRect() {
        double half = WindowScene.HALF_WIDTH;
        return new double[]{west - half, east + 1 + half, north - half, south + 1 + half};
    }
}
