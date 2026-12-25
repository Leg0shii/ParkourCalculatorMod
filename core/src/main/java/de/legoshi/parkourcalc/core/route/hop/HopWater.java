package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

final class HopWater {

    static final int PLACE = -2;
    static final double KICK = 0.3F;
    static final double LIFT = 0.03999999910593033D;
    static final double FLOW = 0.014;
    static final double HOP = 1.1;
    static final double FAR = 5.0;
    static final double SWIM = MovementRules.AIR_PUSH + FLOW;
    static final double IN = 0.4000000059604645D + 0.001D;
    static final double AROUND = MovementRules.HALF_WIDTH - 0.001;
    private static final double HALF = 0.5;
    private static final double EDGE = 1.0e-7;
    private static final double[][] DRY = new double[0][];
    private static final double[] STILL = new double[3];

    static final class Pool {
        final double low;
        final double high;
        final double[][] rects;
        boolean flows;

        private Pool(int first, int last, double[][] rects) {
            this.low = first - MovementRules.HEIGHT + IN;
            this.high = last + 1.0 - IN;
            this.rects = rects;
        }

        double[][] open(HopScene scene) {
            List<double[]> out = new ArrayList<double[]>(Arrays.asList(rects));
            for (double[] wall : scene.body(low)) {
                boolean shut = HopRects.touch(wall, HopRects.hull(rects));
                for (double feet = low + HALF; shut && feet < high; feet += HALF) {
                    shut = HopRects.covered(wall, Arrays.asList(scene.body(feet)));
                }
                out = shut && HopRects.covered(wall, Arrays.asList(scene.body(high))) ? HopRects.without(out, wall) : out;
            }
            return out.isEmpty() ? rects : out.toArray(new double[0][]);
        }

        double[][] shores(HopScene scene, double[][] known) {
            List<double[]> out = new ArrayList<double[]>(Arrays.asList(known));
            for (double feet : new double[]{high, high - MovementRules.STEP_HEIGHT / 2.0}) {
                for (double[] body : scene.body(feet)) {
                    for (int side = 0; side < 4; side++) {
                        double[] wall = body.clone();
                        wall[side ^ 1] = wall[side];
                        for (double[] rect : rects) {
                            if (HopRects.touch(rect, wall)) {
                                out.add(part(rect, wall));
                            }
                        }
                    }
                }
            }
            return HopRects.joined(out);
        }
    }

    final List<Pool> pools = new ArrayList<Pool>();
    private final HopScene scene;
    private final List<int[]> cells;
    private final Map<Long, double[][]> known = new ConcurrentHashMap<Long, double[][]>();

    HopWater(HopScene scene, List<int[]> cells) {
        this.scene = scene;
        this.cells = cells;
        Map<Long, List<double[]>> runs = new TreeMap<Long, List<double[]>>();
        for (int i = 0, from = 0; i < cells.size(); i++) {
            int[] at = cells.get(i);
            int[] next = i + 1 < cells.size() ? cells.get(i + 1) : null;
            if (next == null || next[0] != at[0] || next[2] != at[2] || next[1] != at[1] + 1) {
                runs.computeIfAbsent(key(cells.get(from)[1], at[1]), k -> new ArrayList<double[]>()).add(rect(at, AROUND));
                from = i + 1;
            }
        }
        for (Map.Entry<Long, List<double[]>> run : runs.entrySet()) {
            List<double[]> left = new ArrayList<double[]>(Arrays.asList(HopRects.joined(run.getValue())));
            while (!left.isEmpty()) {
                List<double[]> one = new ArrayList<double[]>();
                one.add(left.remove(0));
                for (int i = 0; i < one.size(); i++) {
                    double[] here = one.get(i);
                    for (int j = left.size() - 1; j >= 0; j--) {
                        if (HopRects.touch(here, left.get(j))) {
                            one.add(left.remove(j));
                        }
                    }
                }
                Pool pool = new Pool((int) (run.getKey() >> 32), run.getKey().intValue(), one.toArray(new double[0][]));
                for (int[] cell : cells) {
                    double y = cell[1] - 1.0;
                    pool.flows = pool.flows || y >= pool.low - 1.0 && y <= pool.high && covers(pool.rects, cell) && isMoved(flow(cell[0] + 0.5, y, cell[2] + 0.5));
                }
                pools.add(pool);
            }
        }
    }

    private static boolean covers(double[][] rects, int[] cell) {
        for (double[] rect : rects) {
            if (HopRects.inside(new double[]{cell[0] + 0.5, cell[0] + 0.5, cell[2] + 0.5, cell[2] + 0.5}, rect)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMoved(double[] flow) {
        return Math.abs(flow[0]) + Math.abs(flow[2]) > EDGE;
    }

    private static long key(int low, int high) {
        return (long) low << 32 | high & 0xFFFFFFFFL;
    }

    static double[] rect(int[] cell, double wide) {
        return new double[]{cell[0] - wide, cell[0] + 1.0 + wide, cell[2] - wide, cell[2] + 1.0 + wide};
    }

    static double settled(double v) {
        return Math.abs(v) < MovementRules.SPEED_CUT_1_8 ? 0.0 : v;
    }

    static int rises(double y, double vy, int wall, double high, double to) {
        int out = 0;
        while (y < to && out < HopDesk.MOST) {
            boolean wet = y <= high;
            y += wet ? vy + LIFT : vy;
            vy = wet ? sinks(vy + LIFT) : (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            out++;
            vy = wet && out >= wall ? KICK : vy;
        }
        return y < to ? HopGuide.NEVER : out;
    }

    static double sinks(double v) {
        return v * MovementRules.WATER_DRAG - MovementRules.WATER_GRAVITY;
    }

    double[][] at(double feet) {
        return cells.isEmpty() ? DRY : between(feet + IN, feet + MovementRules.HEIGHT - IN, AROUND);
    }

    private double[][] between(double low, double high, double wide) {
        int first = (int) Math.floor(low);
        int last = (int) Math.floor(high);
        return known.computeIfAbsent(key(first, last) * (wide == AROUND ? 1 : -1), k -> {
            List<double[]> out = new ArrayList<double[]>();
            for (int[] cell : cells) {
                if (cell[1] >= first && cell[1] <= last) {
                    out.add(rect(cell, wide));
                }
            }
            return HopRects.joined(out);
        });
    }

    List<double[]> around(double[] box, double feet) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] pool : at(feet)) {
            double[] part = HopRects.touch(pool, box) ? part(pool, box) : null;
            boolean more = part != null;
            for (int i = out.size() - 1; i >= 0 && more; i--) {
                more = !HopRects.inside(part, out.get(i));
                if (more && HopRects.inside(part(out.get(i), box), pool)) {
                    out.remove(i);
                }
            }
            if (more) {
                out.add(pool);
            }
        }
        return out;
    }

    private static double[] part(double[] a, double[] b) {
        return new double[]{Math.max(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.min(a[3], b[3])};
    }

    double[] flow(double[] box, double feet) {
        return flow((box[0] + box[1]) / 2.0, feet, (box[2] + box[3]) / 2.0);
    }

    double[] flow(double x, double feet, double z) {
        FastPlayer probe = new FastPlayer();
        Movement189 movement = Movement189.on(scene.world);
        movement.setPosition(probe, x, feet, z);
        movement.tick(probe, 0);
        double drag = MovementRules.WATER_DRAG;
        double[] out = {probe.motionX / drag, (probe.motionY + MovementRules.WATER_GRAVITY) / drag, probe.motionZ / drag};
        return probe.inWater ? out : STILL;
    }

    double[][] shores(double wall, int axis, double feet, boolean clear) {
        List<double[]> shut = new ArrayList<double[]>();
        for (double[][] rects : new double[][][]{scene.body(feet), between(feet, feet + MovementRules.HEIGHT, MovementRules.HALF_WIDTH)}) {
            for (double[] r : rects) {
                if (wall > r[axis * 2] + EDGE && wall < r[axis * 2 + 1] - EDGE) {
                    shut.add(new double[]{r[2 - axis * 2], r[3 - axis * 2]});
                }
            }
        }
        shut.sort((p, q) -> Double.compare(p[0], q[0]));
        List<double[]> out = new ArrayList<double[]>();
        double from = Double.NEGATIVE_INFINITY;
        double to = Double.NEGATIVE_INFINITY;
        shut.add(new double[]{Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY});
        for (double[] part : shut) {
            if (part[0] > to + EDGE) {
                double[] shore = {clear ? to : from, clear ? part[0] : to};
                if (shore[0] < shore[1]) {
                    out.add(shore);
                }
                from = part[0];
            }
            to = Math.max(to, part[1]);
        }
        return out.toArray(new double[0][]);
    }
}
