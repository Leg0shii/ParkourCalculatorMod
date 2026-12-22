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
    private static final int MOST_STROKES = 12;
    private static final double STEPS = 10.0;
    private static final double EDGE = 0.499;
    private static final long MIXING = 0x9E3779B97F4A7C15L;
    private static final double RAISED = 0.6000000238418579;
    private static final double INSET = 0.4000000059604645 + 0.001;
    private static final double REACH = WindowScene.HALF_WIDTH - 0.001;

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
    private final Map<Entry, Kick[][]> kicks = new ConcurrentHashMap<Entry, Kick[][]>();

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
                    y += v;
                    vy = sinking(v);
                    presses |= jump << n;
                    if (n >= change - 1) {
                        out.add(new Stroke(y, presses, n + 1, blocksKick(y, v)));
                    }
                }
            }
        }
        return out;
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
