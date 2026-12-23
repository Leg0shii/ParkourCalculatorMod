package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ExactWorldsSight {

    private static final double[] CUBE = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};
    private static final double[] EYES = {1.54, 1.62};
    private static final double[] LATER_EYES = {1.27, 1.62};
    private static final double ARM = 5.1;
    private static final double CELL = 1.0 / 32.0;
    private static final int[] COARSE = {8, 2, 1};
    private static final double SURE = 1.0e-6;
    private static final double FLAT = 1.0e-9;
    private static final double SLANT = 1.0e-3;
    private static final double NEAR_EDGE = 0.02;
    private static final int AROUND = 7;
    private static final int DEEPEST = 12;
    private static final int DEEPER = 60;
    private static final int MOST_LOOKS = 3000;
    private static final double FINEST = CELL / 32.0;
    private static final double MARGIN = 2.0e-5;
    private static final int SHUT = 5;
    private static final int HALVES = 10;
    private static final int PIECES = 4;
    private static final int NARROWS = 6;
    private static final boolean TRUE_VIEW = !"false".equals(System.getProperty("pkc.press.trueView"));
    private static final boolean TRUE_EDGE = !"false".equals(System.getProperty("pkc.press.trueEdge"));
    private static final boolean SHARP = !"false".equals(System.getProperty("pkc.press.sharp"));
    private static final double[] NONE = {};
    private static final int MOST_CELLS = 60000;
    private static final int MOST_BOXES = 8;
    private static final int[][] ORDERS = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};

    private final double[] eyes;
    private final double[] target;
    private final double[][] walls;
    private final double[][] rims;
    private final Map<String, double[]> views = new ConcurrentHashMap<String, double[]>();
    private final Map<Double, Map<Long, double[]>> sharp = new ConcurrentHashMap<Double, Map<Long, double[]>>();
    private final Map<Long, Boolean> known = new ConcurrentHashMap<Long, Boolean>();

    ExactWorldsSight(Collection<FastWorld> worlds, int[] button) {
        eyes = worlds.iterator().next().rules() == MovementRules.V26_3 ? LATER_EYES : EYES;
        target = target(worlds, button);
        walls = walls(worlds, button);
        rims = rims(walls, target);
    }

    double[] target() {
        return target;
    }

    double[][] places(double minX, double minFeet, double minZ, double maxX, double maxFeet, double maxZ) {
        int[] low = {cell(minX), cell(minZ)};
        int[] high = {cell(maxX), cell(maxZ)};
        double cells = (high[0] - low[0] + 1.0) * (high[1] - low[1] + 1.0) * eyes.length * ((maxFeet - minFeet) / CELL + 2.0);
        if (!(cells <= MOST_CELLS)) return new double[][] {{minX, maxX, minZ, maxZ}};
        double[][][] cell = new double[high[0] - low[0] + 1][high[1] - low[1] + 1][];
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[1]; z <= high[1]; z++) {
                double[] own = place(x, z, minFeet, maxFeet);
                if (own != null && own[0] <= maxX && own[1] >= minX && own[2] <= maxZ && own[3] >= minZ) cell[x - low[0]][z - low[1]] = own;
            }
        }
        List<double[]> alongX = new ArrayList<double[]>();
        for (double[][] row : cell) add(alongX, row);
        List<double[]> alongZ = new ArrayList<double[]>();
        for (int z = 0; z < cell[0].length; z++) {
            double[][] row = new double[cell.length][];
            for (int x = 0; x < row.length; x++) row[x] = cell[x][z];
            add(alongZ, row);
        }
        merge(alongX);
        merge(alongZ);
        return (area(alongX) <= area(alongZ) ? alongX : alongZ).toArray(new double[0][]);
    }

    private static void add(List<double[]> rows, double[][] cells) {
        double[] out = null;
        double[] last = null;
        for (double[] own : cells) {
            if (own == null) continue;
            boolean whole = area(own) >= CELL * CELL;
            if (!whole || last == null) out = out == null ? own : joined(out, own);
            if (whole) last = own;
        }
        if (out != null) rows.add(last == null || last == out ? out : joined(out, last));
    }

    private static void merge(List<double[]> places) {
        List<Double> more = new ArrayList<Double>();
        for (int i = 0; i + 1 < places.size(); i++) more.add(more(places, i));
        while (places.size() > 1) {
            int best = 0;
            for (int i = 1; i < more.size(); i++) if (more.get(i) < more.get(best)) best = i;
            if (more.get(best) > SURE && places.size() <= MOST_BOXES) return;
            places.set(best, joined(places.get(best), places.remove(best + 1)));
            more.remove(best);
            if (best > 0) more.set(best - 1, more(places, best - 1));
            if (best < more.size()) more.set(best, more(places, best));
        }
    }

    private static double more(List<double[]> places, int i) {
        return area(joined(places.get(i), places.get(i + 1))) - area(places.get(i)) - area(places.get(i + 1));
    }

    private static double[] joined(double[] a, double[] b) {
        double[] points = Arrays.copyOf(a, a.length + b.length - 4);
        System.arraycopy(b, 4, points, a.length, b.length - 4);
        return hull(points);
    }

    private static double[] hull(double[] all) {
        double[][] points = new double[all.length / 2 - 2][];
        for (int i = 0; i < points.length; i++) points[i] = new double[] {all[4 + 2 * i], all[5 + 2 * i]};
        Arrays.sort(points, (p, q) -> p[0] == q[0] ? Double.compare(p[1], q[1]) : Double.compare(p[0], q[0]));
        double[][] round = new double[2 * points.length + 1][];
        int n = 0;
        for (int side = 0; side < 2; side++) {
            int first = n;
            for (int i = 0; i < points.length; i++) {
                double[] next = points[side == 0 ? i : points.length - 1 - i];
                while (n >= first + 2 && turn(round[n - 2], round[n - 1], next) <= 0.0) n--;
                round[n++] = next;
            }
            n--;
        }
        n = Math.max(1, n);
        double[] out = new double[4 + 2 * n];
        out[0] = Double.POSITIVE_INFINITY;
        out[1] = Double.NEGATIVE_INFINITY;
        out[2] = Double.POSITIVE_INFINITY;
        out[3] = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            out[4 + 2 * i] = round[i][0];
            out[5 + 2 * i] = round[i][1];
            out[0] = Math.min(out[0], round[i][0]);
            out[1] = Math.max(out[1], round[i][0]);
            out[2] = Math.min(out[2], round[i][1]);
            out[3] = Math.max(out[3], round[i][1]);
        }
        return out;
    }

    private static double turn(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    private static double area(double[] place) {
        double out = 0.0;
        int n = place.length / 2 - 2;
        for (int i = 0; i < n; i++) {
            int next = (i + 1) % n;
            out += (place[4 + 2 * i] - place[0]) * (place[5 + 2 * next] - place[2]) - (place[4 + 2 * next] - place[0]) * (place[5 + 2 * i] - place[2]);
        }
        return 0.5 * out;
    }

    private static double area(List<double[]> boxes) {
        double out = 0.0;
        for (double[] box : boxes) out += area(box);
        return out;
    }

    private double[] place(int x, int z, double minFeet, double maxFeet) {
        if (!seen(x, z, minFeet, maxFeet)) return null;
        double[] whole = square(x * CELL - SURE, (x + 1) * CELL + SURE, z * CELL - SURE, (z + 1) * CELL + SURE);
        if (!SHARP || minFeet != maxFeet) return whole;
        double[] out = sharp.computeIfAbsent(minFeet, any -> new ConcurrentHashMap<Long, double[]>()).computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, any -> sharp(x, z, minFeet));
        return out.length == 0 ? null : out;
    }

    private double[] sharp(int x, int z, double feet) {
        double[] out = parted(null, x * CELL, z * CELL, CELL, feet);
        return out == null ? NONE : TRUE_EDGE ? cut(out, feet) : out;
    }

    private double[] cut(double[] whole, double feet) {
        if (area(whole) >= CELL * CELL) return whole;
        double[] out = whole;
        for (double[] rim : rims) {
            for (int side = -1; side <= 1 && out.length > 0; side += 2) out = cut(out, side * rim[0], side * rim[1], side * rim[2] + MARGIN, feet);
        }
        for (int i = 0; i < 4 && out.length > 0; i++) {
            double x = i < 2 ? 2 * i - 1 : 0.0;
            double z = i < 2 ? 0.0 : 2 * i - 5;
            double top = i < 2 ? x * out[i] : z * out[i];
            double shift = 2.0 * FINEST;
            for (int half = 0; half < HALVES && out.length > 0; half++) {
                double[] next = cut(out, x, z, top - shift, feet);
                if (next != out) {
                    out = next;
                    top -= shift;
                }
                shift *= 0.5;
            }
        }
        return out;
    }

    private double[] cut(double[] place, double x, double z, double most, double feet) {
        double[] over = side(place, -x, -z, -most);
        if (over.length == 0 || !shut(over, feet)) return place;
        return side(place, x, z, most);
    }

    private static double[] side(double[] place, double x, double z, double most) {
        int n = place.length / 2 - 2;
        double[] points = new double[4 + 4 * n];
        int size = 4;
        for (int i = 0; i < n; i++) {
            int next = (i + 1) % n;
            double x0 = place[4 + 2 * i];
            double z0 = place[5 + 2 * i];
            double x1 = place[4 + 2 * next];
            double z1 = place[5 + 2 * next];
            double a = x * x0 + z * z0 - most;
            double b = x * x1 + z * z1 - most;
            if (a <= 0.0) {
                points[size++] = x0;
                points[size++] = z0;
            }
            if (a < 0.0 && b > 0.0 || a > 0.0 && b < 0.0) {
                double share = a / (a - b);
                points[size++] = x0 + share * (x1 - x0);
                points[size++] = z0 + share * (z1 - z0);
            }
        }
        return size < 10 ? NONE : hull(Arrays.copyOf(points, size));
    }

    double[] views(double[] place, double[] room, double feet, double middle) {
        if (!TRUE_VIEW || place.length <= 4) return null;
        String key = Arrays.toString(place) + Arrays.toString(room) + feet;
        double[] out = views.computeIfAbsent(key, any -> range(place, room, feet, middle));
        return out.length == 0 ? null : out;
    }

    private double[] range(double[] place, double[] room, double feet, double middle) {
        double[] own = place;
        for (int i = 0; i < 4 && own.length > 0; i++) {
            double way = (i & 1) == 0 ? -1.0 : 1.0;
            own = side(own, i < 2 ? way : 0.0, i < 2 ? 0.0 : way, way * room[i] + SURE);
        }
        if (own.length == 0) return NONE;
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        double[] all = own;
        for (int i = 0; i < PIECES * PIECES; i++) {
            double[] piece = all;
            for (int axis = 0; axis < 2 && piece.length > 0; axis++) {
                int at = axis == 0 ? i % PIECES : i / PIECES;
                double step = (all[2 * axis + 1] - all[2 * axis]) / PIECES;
                piece = side(piece, axis == 0 ? -1.0 : 0.0, axis == 0 ? 0.0 : -1.0, -all[2 * axis] - at * step + SURE);
                if (piece.length > 0) piece = side(piece, axis == 0 ? 1.0 : 0.0, axis == 0 ? 0.0 : 1.0, all[2 * axis] + (at + 1) * step + SURE);
            }
            if (piece.length == 0) continue;
            double[] aim = target.clone();
            for (int side = 0; side < 4 && aim != null; side++) aim = narrowed(piece, feet, aim, side < 2 ? 0 : 2, (side & 1) != 0);
            if (aim == null) continue;
            for (int k = 4; k < piece.length; k += 2) {
                for (int corner = 0; corner < 4; corner++) {
                    double x = aim[(corner & 1) == 0 ? 0 : 3] - piece[k];
                    double z = aim[(corner & 2) == 0 ? 2 : 5] - piece[k + 1];
                    if (x * StrictMath.cos(middle) + z * StrictMath.sin(middle) <= 0.0) return NONE;
                    double turn = Math.IEEEremainder(StrictMath.atan2(z, x) - middle, 2.0 * Math.PI);
                    low = Math.min(low, turn);
                    high = Math.max(high, turn);
                }
            }
        }
        if (low > high) return NONE;
        return new double[] {middle + 0.5 * (low + high), 0.5 * (high - low)};
    }

    private double[] narrowed(double[] place, double feet, double[] aim, int axis, boolean top) {
        double shut = 0.0;
        double open = 1.0;
        for (int i = 0; i <= NARROWS; i++) {
            double share = i == 0 ? 1.0 : 0.5 * (shut + open);
            double[] slab = aim.clone();
            double size = share * (aim[axis + 3] - aim[axis]);
            if (top) slab[axis] = aim[axis + 3] - size;
            else slab[axis + 3] = aim[axis] + size;
            boolean hidden = true;
            for (double height : eyes) hidden = hidden && shut(place, feet + height, slab, 2);
            if (hidden && i == 0) return null;
            if (hidden) shut = share;
            else open = share;
        }
        double[] out = aim.clone();
        double size = shut * (aim[axis + 3] - aim[axis]);
        if (top) out[axis + 3] -= size;
        else out[axis] += size;
        return out;
    }

    private boolean shut(double[] place, double feet) {
        for (double height : eyes) if (!shut(place, feet + height, target, SHUT)) return false;
        return true;
    }

    private boolean shut(double[] place, double eye, double[] aim, int left) {
        for (double[] wall : walls) if (hides(wall, place, eye, aim)) return true;
        if (left == 0) return false;
        int axis = 0;
        for (int i = 1; i < 3; i++) if (aim[i + 3] - aim[i] > aim[axis + 3] - aim[axis]) axis = i;
        double[] lower = aim.clone();
        double[] upper = aim.clone();
        lower[axis + 3] = 0.5 * (aim[axis] + aim[axis + 3]);
        upper[axis] = lower[axis + 3];
        return shut(place, eye, lower, left - 1) && shut(place, eye, upper, left - 1);
    }

    private static boolean hides(double[] wall, double[] place, double eye, double[] aim) {
        double[] from = new double[3];
        double[] to = new double[3];
        for (int i = 4; i < place.length; i += 2) {
            from[0] = place[i];
            from[2] = place[i + 1];
            for (int side = -1; side <= 1; side += 2) {
                from[1] = eye + side * SURE;
                for (int corner = 0; corner < 8; corner++) {
                    for (int axis = 0; axis < 3; axis++) to[axis] = aim[(corner >> axis & 1) == 0 ? axis : axis + 3];
                    if (!through(wall, from, to)) return false;
                }
            }
        }
        return true;
    }

    private static boolean through(double[] wall, double[] from, double[] to) {
        double in = 0.0;
        double out = 1.0;
        for (int axis = 0; axis < 3; axis++) {
            double low = wall[axis] + SURE - from[axis];
            double high = wall[axis + 3] - SURE - from[axis];
            double way = to[axis] - from[axis];
            if (Math.abs(way) < FLAT) {
                if (low >= 0.0 || high <= 0.0) return false;
                continue;
            }
            in = Math.max(in, Math.min(low / way, high / way));
            out = Math.min(out, Math.max(low / way, high / way));
        }
        return in < out;
    }

    private static double[][] rims(double[][] walls, double[] target) {
        Map<String, double[]> out = new LinkedHashMap<String, double[]>();
        for (double[] wall : walls) {
            for (int i = 0; i < 16; i++) {
                double x = wall[(i & 1) == 0 ? 0 : 3];
                double z = wall[(i & 2) == 0 ? 2 : 5];
                double toX = target[(i & 4) == 0 ? 0 : 3] - x;
                double toZ = target[(i & 8) == 0 ? 2 : 5] - z;
                double size = Math.hypot(toX, toZ);
                if (size < SLANT) continue;
                double[] rim = {-toZ / size, toX / size, (-toZ * x + toX * z) / size};
                out.put(Arrays.toString(new double[] {x, z, toX, toZ}), rim);
            }
        }
        return out.values().toArray(new double[0][]);
    }

    private double[] parted(double[] found, double x, double z, double side, double feet) {
        if (!part(x, z, side, feet)) return found;
        double[] own = square(x - SURE, x + side + SURE, z - SURE, z + side + SURE);
        double far = side - FINEST;
        if (side <= FINEST || part(x, z, FINEST, feet) && part(x + far, z, FINEST, feet) && part(x, z + far, FINEST, feet) && part(x + far, z + far, FINEST, feet)) return found == null ? own : joined(found, own);
        double half = 0.5 * side;
        double[] out = found;
        for (int i = 0; i < 4; i++) out = parted(out, x + (i & 1) * half, z + (i >> 1) * half, half, feet);
        return out;
    }

    private boolean part(double x, double z, double side, double feet) {
        for (double height : eyes) {
            double y = feet + height;
            double[] eye = {x - SURE, y - SURE, z - SURE, x + side + SURE, y + SURE, z + side + SURE};
            if (open(eye, target, DEEPER, new int[] {MOST_LOOKS})) return true;
        }
        return false;
    }

    private static double[] square(double lowX, double highX, double lowZ, double highZ) {
        return new double[] {lowX, highX, lowZ, highZ, lowX, lowZ, highX, lowZ, highX, highZ, lowX, highZ};
    }

    private boolean seen(int x, int z, double minFeet, double maxFeet) {
        for (double eye : eyes) {
            for (int y = cell(minFeet + eye - SURE); y <= cell(maxFeet + eye + SURE); y++) if (seen(x, y, z, 0)) return true;
        }
        return false;
    }

    private boolean seen(int x, int y, int z, int level) {
        int many = COARSE[level];
        int i = Math.floorDiv(x, many);
        int j = Math.floorDiv(y, many);
        int k = Math.floorDiv(z, many);
        double wide = many * CELL;
        double[] eye = {i * wide, j * wide, k * wide, (i + 1) * wide, (j + 1) * wide, (k + 1) * wide};
        double far = 0.0;
        for (int axis = 0; axis < 3; axis++) {
            double gap = Math.max(0.0, Math.max(target[axis] - eye[axis + 3], eye[axis] - target[axis + 3]));
            far += gap * gap;
        }
        if (far > ARM * ARM) return false;
        long key = (long) level << 60 | (i - Math.floorDiv(cell(target[0]), many) + 1024L) << 40 | (j - Math.floorDiv(cell(target[1]), many) + 1024L) << 20 | k - Math.floorDiv(cell(target[2]), many) + 1024L;
        if (!known.computeIfAbsent(key, any -> open(eye, target, DEEPEST, new int[] {Integer.MAX_VALUE}))) return false;
        return level + 1 == COARSE.length || seen(x, y, z, level + 1);
    }

    private boolean open(double[] eye, double[] aim, int left, int[] looks) {
        boolean clear = true;
        for (double[] wall : walls) {
            if (crosses(eye, aim, wall, 1.0)) return false;
            if (clear && crosses(eye, aim, wall, 0.0)) clear = false;
        }
        if (clear || left == 0 || looks[0]-- <= 0) return true;
        int longest = 0;
        double most = -1.0;
        for (int i = 0; i < 6; i++) {
            double[] box = i < 3 ? eye : aim;
            double length = box[i % 3 + 3] - box[i % 3];
            if (length > most) {
                most = length;
                longest = i;
            }
        }
        double[] split = longest < 3 ? eye : aim;
        int axis = longest % 3;
        double middle = 0.5 * (split[axis] + split[axis + 3]);
        double[] lower = split.clone();
        double[] upper = split.clone();
        lower[axis + 3] = middle;
        upper[axis] = middle;
        if (longest < 3) return open(lower, aim, left - 1, looks) || open(upper, aim, left - 1, looks);
        return open(eye, lower, left - 1, looks) || open(eye, upper, left - 1, looks);
    }

    private static boolean crosses(double[] eye, double[] aim, double[] wall, double all) {
        double in = 0.0;
        double out = 1.0;
        for (int axis = 0; axis < 3; axis++) {
            double from = 0.5 * (eye[axis] + eye[axis + 3]);
            double way = 0.5 * (aim[axis] + aim[axis + 3]) - from;
            double room = all * 0.5 * (eye[axis + 3] - eye[axis]);
            double more = all * 0.5 * (aim[axis + 3] - aim[axis]) - room;
            double[] constant = {from - room - wall[axis] - SURE, wall[axis + 3] - from - room - SURE};
            double[] slope = {way - more, -way - more};
            for (int side = 0; side < 2; side++) {
                if (slope[side] == 0.0) {
                    if (constant[side] < 0.0) return false;
                } else if (slope[side] > 0.0) {
                    in = Math.max(in, -constant[side] / slope[side]);
                } else {
                    out = Math.min(out, constant[side] / -slope[side]);
                }
            }
        }
        return in < out;
    }

    private static double[] target(Collection<FastWorld> worlds, int[] button) {
        double[] out = {1.0, 1.0, 1.0, 0.0, 0.0, 0.0};
        for (FastWorld world : worlds) {
            double[] sight = world.at(button[0], button[1], button[2]).sight;
            double[] boxes = sight.length < 6 ? CUBE : sight;
            for (int i = 0; i + 5 < boxes.length; i += 6) {
                for (int axis = 0; axis < 3; axis++) {
                    out[axis] = Math.min(out[axis], boxes[i + axis]);
                    out[axis + 3] = Math.max(out[axis + 3], boxes[i + axis + 3]);
                }
            }
        }
        for (int i = 0; i < 6; i++) out[i] += button[i % 3];
        return out;
    }

    static boolean inside(double[][] places, double x, double z) {
        for (double[] place : places) if (deep(place, x, z) >= 0.0) return true;
        return false;
    }

    static void aim(double[][] places, double[] spot, double[] room) {
        double[] best = null;
        double most = Double.NEGATIVE_INFINITY;
        for (double[] place : places) {
            double own = deep(place, spot[0], spot[1]);
            if (own <= most) continue;
            most = own;
            best = place;
        }
        if (best == null) return;
        int n = best.length / 2 - 2;
        double turn = area(best) < 0.0 ? -1.0 : 1.0;
        for (int i = 0; i < 2; i++) {
            room[2 * i] = Math.max(room[2 * i], best[2 * i] + ProofSet.INWARD);
            room[2 * i + 1] = Math.min(room[2 * i + 1], best[2 * i + 1] - ProofSet.INWARD);
        }
        for (int i = 0; i < n; i++) {
            double[] out = edge(best, i, turn);
            if (out == null) continue;
            double left = out[2] - ProofSet.INWARD - out[0] * spot[0] - out[1] * spot[1];
            boolean both = Math.abs(out[0]) > FLAT && Math.abs(out[1]) > FLAT;
            for (int axis = 0; axis < 2; axis++) {
                if (!both) continue;
                double way = left < 0.0 ? left / (Math.abs(out[0]) + Math.abs(out[1])) : left / (2.0 * Math.abs(out[axis]));
                if (out[axis] > 0.0) room[2 * axis + 1] = Math.min(room[2 * axis + 1], spot[axis] + way);
                else room[2 * axis] = Math.max(room[2 * axis], spot[axis] - way);
            }
        }
    }

    static List<double[]> edges(Collection<double[]> places) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] own : places) {
            if (own.length <= 4) return new ArrayList<double[]>();
            double turn = area(own) < 0.0 ? -1.0 : 1.0;
            for (int i = 0; i < own.length / 2 - 2; i++) {
                double[] edge = edge(own, i, turn);
                if (edge == null) continue;
                for (double[] place : places) {
                    for (int k = 4; k < place.length; k += 2) edge[2] = Math.max(edge[2], edge[0] * place[k] + edge[1] * place[k + 1]);
                }
                out.add(edge);
            }
        }
        return out;
    }

    static double[] inner(double[][] places, double[] spot, double by) {
        double[] best = null;
        double most = Double.NEGATIVE_INFINITY;
        for (double[] place : places) {
            double own = deep(place, spot[0], spot[1]);
            if (own <= most) continue;
            most = own;
            best = place;
        }
        double[] out = spot.clone();
        if (best == null || best.length <= 4) return out;
        double turn = area(best) < 0.0 ? -1.0 : 1.0;
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < best.length / 2 - 2; i++) {
                double[] edge = edge(best, i, turn);
                if (edge == null || Math.abs(edge[0]) < SLANT || Math.abs(edge[1]) < SLANT) continue;
                double over = edge[0] * out[0] + edge[1] * out[1] - edge[2] + by;
                if (over <= 0.0) continue;
                out[0] -= over * edge[0];
                out[1] -= over * edge[1];
            }
        }
        return out;
    }

    static double[] along(double[][] places, double[] spot) {
        double[] best = null;
        double most = Double.NEGATIVE_INFINITY;
        for (double[] place : places) {
            double own = deep(place, spot[0], spot[1]);
            if (own <= most) continue;
            most = own;
            best = place;
        }
        if (best == null) return null;
        double turn = area(best) < 0.0 ? -1.0 : 1.0;
        double least = NEAR_EDGE;
        double[] out = null;
        for (int i = 0; i < best.length / 2 - 2; i++) {
            double[] edge = edge(best, i, turn);
            if (edge == null || Math.abs(edge[0]) < SLANT || Math.abs(edge[1]) < SLANT) continue;
            double left = Math.abs(edge[2] - edge[0] * spot[0] - edge[1] * spot[1]);
            if (left >= least) continue;
            least = left;
            out = new double[] {-edge[1], edge[0]};
        }
        return out;
    }

    private static double deep(double[] place, double x, double z) {
        double out = Math.min(Math.min(x - place[0], place[1] - x), Math.min(z - place[2], place[3] - z));
        if (place.length > 4) {
            double turn = area(place) < 0.0 ? -1.0 : 1.0;
            for (int i = 0; i < place.length / 2 - 2; i++) {
                double[] edge = edge(place, i, turn);
                if (edge != null) out = Math.min(out, edge[2] - edge[0] * x - edge[1] * z);
            }
        }
        return out - ProofSet.INWARD;
    }

    private static double[] edge(double[] place, int i, double turn) {
        int n = place.length / 2 - 2;
        int next = (i + 1) % n;
        double x = place[4 + 2 * next] - place[4 + 2 * i];
        double z = place[5 + 2 * next] - place[5 + 2 * i];
        double size = Math.hypot(x, z);
        if (size < 1.0e-12) return null;
        double outX = turn * z / size;
        double outZ = -turn * x / size;
        return new double[] {outX, outZ, outX * place[4 + 2 * i] + outZ * place[5 + 2 * i]};
    }

    private static double[][] walls(Collection<FastWorld> worlds, int[] button) {
        Map<String, double[]> out = new LinkedHashMap<String, double[]>();
        int side = 2 * AROUND + 1;
        boolean[][][] solid = new boolean[side][side][side];
        for (int x = 0; x < side; x++) {
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    boolean all = x != AROUND || y != AROUND || z != AROUND;
                    for (FastWorld world : worlds) all = all && cube(world, button[0] + x - AROUND, button[1] + y - AROUND, button[2] + z - AROUND);
                    solid[x][y][z] = all;
                }
            }
        }
        for (int x = 0; x < side; x++) {
            for (int y = 0; y < side; y++) {
                for (int z = 0; z < side; z++) {
                    if (!solid[x][y][z]) continue;
                    for (int[] order : ORDERS) {
                        int[] box = {x, y, z, x, y, z};
                        for (int axis : order) grow(solid, box, axis);
                        double[] wall = new double[6];
                        for (int i = 0; i < 6; i++) wall[i] = button[i % 3] + box[i] - AROUND + (i < 3 ? 0 : 1);
                        out.put(Arrays.toString(box), wall);
                    }
                }
            }
        }
        List<double[]> walls = new ArrayList<double[]>(out.values());
        walls.sort((a, b) -> Double.compare(room(b), room(a)));
        return walls.toArray(new double[0][]);
    }

    private static double room(double[] box) {
        return (box[3] - box[0]) * (box[4] - box[1]) * (box[5] - box[2]);
    }

    private static void grow(boolean[][][] solid, int[] box, int axis) {
        while (box[axis + 3] + 1 < solid.length && filled(solid, box, axis, box[axis + 3] + 1)) box[axis + 3]++;
        while (box[axis] > 0 && filled(solid, box, axis, box[axis] - 1)) box[axis]--;
    }

    private static boolean filled(boolean[][][] solid, int[] box, int axis, int at) {
        int[] low = {box[0], box[1], box[2]};
        int[] high = {box[3], box[4], box[5]};
        low[axis] = at;
        high[axis] = at;
        for (int x = low[0]; x <= high[0]; x++) {
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) if (!solid[x][y][z]) return false;
            }
        }
        return true;
    }

    private static boolean cube(FastWorld world, int x, int y, int z) {
        if (!world.contains(x, y, z)) return false;
        BlockKind kind = world.at(x, y, z);
        return kind.boxCount == 1 && Arrays.equals(kind.sight, CUBE) && kind.has(BlockKind.FULL_SIDE);
    }

    private static int cell(double v) {
        return (int) Math.floor(v / CELL);
    }
}
