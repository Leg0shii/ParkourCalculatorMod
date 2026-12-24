package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class PlanLadder {

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final double SAME = 1.0e-9;
    private static final double STRIP = 0.12;
    private static final double PRESS = 0.03;
    private static final double INSET = 0.03;
    private static final double PIECE = 0.5;
    private static final double DRIFT = 0.25;
    static final double GLIDE = 0.2;
    private static final int BODY_CELLS = 2;
    private static final boolean BESIDE = !"false".equals(System.getProperty("pkc.plan.beside"));

    final int x;
    final int z;
    final int low;
    final int high;
    final int normalX;
    final int normalZ;
    final double wall;
    final int pool;
    double bottom;
    double top;
    int usual = Integer.MIN_VALUE;
    private double from;
    private double to;
    private double first;
    private double last;
    private boolean dry;
    private boolean floored;
    private double[] region;
    private final double[] cell;
    private List<PlanLadder> faces;

    private PlanLadder(int x, int z, int low, int high, int normalX, int normalZ, double wall, int pool) {
        this.x = x;
        this.z = z;
        this.low = low;
        this.high = high;
        this.normalX = normalX;
        this.normalZ = normalZ;
        this.wall = wall;
        this.pool = pool;
        this.cell = normalX != 0 ? new double[]{z, z + 1} : new double[]{x, x + 1};
    }

    static List<PlanLadder> collect(FastWorld world, int[] low, int[] high, boolean rare) {
        List<PlanLadder> out = new ArrayList<PlanLadder>();
        List<PlanLadder> corners = new ArrayList<PlanLadder>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                int from = Integer.MAX_VALUE;
                for (int y = low[1]; y <= high[1] + 1; y++) {
                    boolean rung = y <= high[1] && world.at(x, y, z).has(BlockKind.LADDER);
                    if (rung) {
                        from = Math.min(from, y);
                    } else if (from < y) {
                        for (int[] side : SIDES) {
                            faces(world, x, z, from, y - 1, side[0], side[1], rare, out);
                            if (rare) {
                                PlanMovesCorners.faces(world, x, z, from, y - 1, side[0], side[1], corners);
                            }
                        }
                        from = Integer.MAX_VALUE;
                    }
                }
            }
        }
        out.addAll(corners);
        return out;
    }

    private static void faces(FastWorld world, int x, int z, int from, int to, int nx, int nz, boolean rare, List<PlanLadder> out) {
        double wall = Double.NaN;
        double plate = Double.NaN;
        int first = from;
        for (int y = from; y <= to + BODY_CELLS + 1; y++) {
            double here = y > to + BODY_CELLS ? Double.NaN : y <= to ? wall(world, x, y, z, nx, nz) : BESIDE ? behind(world, x, y, z, nx, nz) : Double.NaN;
            if (y <= to && !Double.isNaN(here)) {
                plate = Double.isNaN(plate) ? here : (nx + nz) * (here - plate) < 0.0 ? here : plate;
            }
            if (y > to && !Double.isNaN(here) && (nx + nz) * (here - plate) > SAME) {
                here = Double.NaN;
            }
            if (Math.abs(here - wall) < SAME) {
                continue;
            }
            if (!Double.isNaN(wall)) {
                PlanLadder face = new PlanLadder(x, z, BESIDE ? Math.max(from, PlanMovesRare.lowest(first, rare)) : first, Math.min(to, y - 1), nx, nz, wall, PlanMap.NONE);
                face.usual = BESIDE ? Math.max(from, PlanMovesRare.lowest(first, false)) : first;
                face.bottom = BESIDE ? first : -Double.MAX_VALUE;
                face.top = y;
                out.add(face);
            }
            first = y;
            wall = here;
        }
    }

    static PlanLadder narrow(int x, int z, int from, int to, int nx, int nz, double wall, int first, int end, double[] along) {
        PlanLadder face = new PlanLadder(x, z, Math.max(from, WindowScene.floor(first - WindowScene.BODY + SAME)), Math.min(to, end - 1), nx, nz, wall, PlanMap.NONE);
        face.bottom = first;
        face.top = end;
        face.from = along[0];
        face.to = along[1];
        return face;
    }

    boolean narrow() {
        return !wet() && to > from;
    }

    static List<PlanLadder> wet(PlanPool pool, int index, double[][] blocks) {
        List<PlanLadder> out = new ArrayList<PlanLadder>();
        double[] r = pool.rect();
        for (double[] b : blocks) {
            for (int[] side : SIDES) {
                boolean alongX = side[0] != 0;
                double wall = alongX ? side[0] > 0 ? b[0] : b[1] : side[1] > 0 ? b[2] : b[3];
                double from = alongX ? Math.max(r[2], b[2]) - DRIFT : Math.max(r[0] - DRIFT, b[0]);
                double to = alongX ? Math.min(r[3], b[3]) + DRIFT : Math.min(r[1] + DRIFT, b[1]);
                if (wall <= (alongX ? r[0] : r[2]) || wall >= (alongX ? r[1] : r[3]) || to - from < SAME) {
                    continue;
                }
                if (b[4] > pool.high + 1 + WindowScene.BODY || b[5] < pool.low - WindowScene.BODY) {
                    continue;
                }
                PlanLadder same = null;
                for (PlanLadder o : out) {
                    if (o.normalX == side[0] && o.normalZ == side[1] && Math.abs(o.wall - wall) < SAME && Math.abs(o.from - from) < SAME
                            && Math.abs(o.to - to) < SAME && b[4] <= o.top + SAME && b[5] >= o.bottom - SAME) {
                        same = o;
                    }
                }
                if (same == null) {
                    same = new PlanLadder(pool.west, pool.north, pool.low, pool.high, side[0], side[1], wall, index);
                    same.bottom = b[4];
                    same.top = b[5];
                    same.from = from;
                    same.to = to;
                    same.first = alongX ? b[2] : b[0];
                    same.last = alongX ? b[3] : b[1];
                    same.region = r;
                    out.add(same);
                }
                same.bottom = Math.min(same.bottom, b[4]);
                same.top = Math.max(same.top, b[5]);
            }
        }
        joinBeside(out);
        List<PlanLadder> pieces = new ArrayList<PlanLadder>();
        for (PlanLadder l : out) {
            double low = l.normalX != 0 ? r[2] : r[0];
            double high = l.normalX != 0 ? r[3] : r[1];
            List<double[]> parts = parts(Math.max(l.from, low), Math.min(l.to, high));
            int wet = parts.size();
            parts.addAll(parts(l.from, Math.min(l.to, low + GLIDE)));
            parts.addAll(parts(Math.max(l.from, high - GLIDE), l.to));
            for (int i = 0; i < parts.size(); i++) {
                double[] part = parts.get(i);
                PlanLadder piece = new PlanLadder(l.x, l.z, l.low, l.high, l.normalX, l.normalZ, l.wall, index);
                piece.bottom = l.bottom;
                piece.top = l.top;
                piece.from = part[0];
                piece.to = part[1];
                piece.dry = i >= wet;
                piece.floored = pool.floored();
                piece.first = l.first;
                piece.last = l.last;
                piece.region = r;
                piece.faces = out;
                pieces.add(piece);
            }
        }
        return pieces;
    }

    private static void joinBeside(List<PlanLadder> faces) {
        for (int i = 0; i < faces.size(); i++) {
            PlanLadder a = faces.get(i);
            for (int j = faces.size() - 1; j > i; j--) {
                PlanLadder b = faces.get(j);
                if (a.beside(b) && Math.abs(a.bottom - b.bottom) < SAME && Math.abs(a.top - b.top) < SAME) {
                    a.from = Math.min(a.from, b.from);
                    a.to = Math.max(a.to, b.to);
                    a.first = Math.min(a.first, b.first);
                    a.last = Math.max(a.last, b.last);
                    faces.remove(j);
                    j = faces.size();
                }
            }
        }
    }

    private boolean beside(PlanLadder o) {
        return normalX == o.normalX && normalZ == o.normalZ && Math.abs(wall - o.wall) < SAME && first <= o.last + SAME && last >= o.first - SAME;
    }

    double[] wholeAt(double feet) {
        double[] out = whole();
        for (boolean grown = wet(); grown; ) {
            grown = false;
            for (PlanLadder o : faces) {
                if (normalX == o.normalX && normalZ == o.normalZ && Math.abs(wall - o.wall) < SAME && o.touches(feet)
                        && o.first <= out[1] && o.last >= out[0] && (o.first < out[0] || o.last > out[1])) {
                    out = new double[]{Math.min(out[0], o.first), Math.max(out[1], o.last)};
                    grown = true;
                }
            }
        }
        return out;
    }

    private static List<double[]> parts(double from, double to) {
        List<double[]> out = new ArrayList<double[]>();
        int n = to - from < SAME ? 0 : Math.max(1, (int) Math.round((to - from) / PIECE));
        for (int i = 0; i < n; i++) {
            out.add(new double[]{from + (to - from) * i / n, from + (to - from) * (i + 1) / n});
        }
        return out;
    }

    boolean behind(double low, double high) {
        boolean enters = from + to < (normalX != 0 ? region[2] + region[3] : region[0] + region[1]);
        return enters ? high < (normalX != 0 ? region[2] : region[0]) : low > (normalX != 0 ? region[3] : region[1]);
    }

    boolean floored() {
        return floored;
    }

    boolean dry() {
        return dry;
    }

    boolean wet() {
        return pool >= 0;
    }

    boolean inReach(FastPlayer from, int ticks) {
        double left = normalX != 0 ? normalX * (wall - from.posX) : normalZ * (wall - from.posZ);
        return Math.abs(left) <= ticks * PlanReach.SLIDE + 1.0e-3;
    }

    boolean besides(PlanLadder o) {
        return !wet() && !o.wet() && x == o.x && z == o.z && (normalX != 0) != (o.normalX != 0);
    }

    boolean sameFace(PlanLadder o) {
        return wet() && pool == o.pool && normalX == o.normalX && normalZ == o.normalZ && wall == o.wall && first == o.first && last == o.last && bottom == o.bottom && top == o.top;
    }

    double[] dryFor(double feet, double motion) {
        double raised = feet - motion + PlanPool.sinking(motion) + PlanPool.RAISED;
        double wider = WindowScene.HALF_WIDTH - PlanPool.REACH;
        return WindowScene.floor(raised) > high || WindowScene.floor(raised + WindowScene.BODY) < low ? null
                : new double[]{region[0] - wider, region[1] + wider, region[2] - wider, region[3] + wider};
    }

    boolean floods(double feet) {
        return pool >= 0 && WindowScene.floor(feet + PlanPool.INSET) <= high && WindowScene.floor(feet + WindowScene.BODY - PlanPool.INSET) >= low;
    }

    boolean kin(PlanLadder o) {
        return sameColumn(o) || wet() && pool == o.pool;
    }

    boolean sameColumn(PlanLadder o) {
        return !wet() && !o.wet() && x == o.x && z == o.z;
    }

    boolean touches(double feet) {
        return feet + WindowScene.BODY > bottom && feet < top;
    }

    double[] tangent() {
        return wet() || narrow() ? new double[]{from, to} : cell();
    }

    double[] cell() {
        return cell;
    }

    double[] whole() {
        return wet() ? new double[]{first, last} : tangent();
    }

    double[] wholeStrip() {
        return strip(wet() ? new double[]{first - DRIFT, last + DRIFT} : tangent());
    }

    static double wall(FastWorld world, int x, int y, int z, int nx, int nz) {
        BlockKind rung = world.at(x, y, z);
        if (!rung.has(BlockKind.LADDER)) {
            return Double.NaN;
        }
        if (rung.boxCount > 0) {
            double own = face(rung.boxes, x, z, nx, nz);
            double middle = nx != 0 ? x + 0.5 : z + 0.5;
            if ((own + (nx + nz) * WindowScene.HALF_WIDTH - middle) * (nx + nz) > 0.0) {
                return own;
            }
        }
        return behind(world, x, y, z, nx, nz);
    }

    private static double behind(FastWorld world, int x, int y, int z, int nx, int nz) {
        BlockKind behind = world.at(x + nx, y, z + nz);
        if (behind.boxCount == 0) {
            return Double.NaN;
        }
        double at = face(behind.boxes, x + nx, z + nz, nx, nz);
        double inside = nx != 0 ? at - x : at - z;
        return inside < 0.0 || inside > 1.0 ? Double.NaN : at;
    }

    static double face(double[] box, int x, int z, int nx, int nz) {
        double half = WindowScene.HALF_WIDTH;
        return nx > 0 ? x + box[0] - half : nx < 0 ? x + box[3] + half : nz > 0 ? z + box[2] - half : z + box[5] + half;
    }

    boolean spans(double feet) {
        int cell = WindowScene.floor(feet + SAME);
        return cell >= low && cell <= high && (wet() || touches(feet));
    }

    double inside(double feet) {
        return Math.max(low, Math.min(high + 1 - PRESS, feet));
    }

    boolean holds(FastPlayer p) {
        if (Math.abs((normalX != 0 ? p.posX : p.posZ) - wall) >= SAME) {
            return false;
        }
        if (wet()) {
            double along = normalX != 0 ? p.posZ : p.posX;
            return WindowScene.kicked(p) && along > from - SAME && along < to + SAME && touches(p.posY);
        }
        if (narrow() && !PlanMovesCorners.presses(this, p)) {
            return false;
        }
        return WindowScene.holds(p) && spans(p.posY) && WindowScene.floor(p.posX) == x && WindowScene.floor(p.posZ) == z;
    }

    boolean covers(FastPlayer p) {
        int cell = WindowScene.floor(p.posY);
        return cell >= low && cell <= high && WindowScene.floor(p.posX) == x && WindowScene.floor(p.posZ) == z;
    }

    boolean within(FastPlayer p, double push) {
        double at = normalX != 0 ? p.posX + p.motionX : p.posZ + p.motionZ;
        return (normalX + normalZ) * (at - wall) + 0.9 * push > 0.0 && touches(p.posY + p.motionY);
    }

    boolean climbsAt(FastPlayer p, double pushX, double pushZ) {
        double x = p.posX + p.motionX + pushX;
        double z = p.posZ + p.motionZ + pushZ;
        double over = normalX != 0 ? normalX * (x - wall) : normalZ * (z - wall);
        double before = normalX != 0 ? normalX * (p.posX - wall) : normalZ * (p.posZ - wall);
        if (narrow() && !PlanMovesCorners.inside(this, normalX != 0 ? p.posZ : x)) {
            return false;
        }
        return over > 0.0 && before < SAME && spans(p.posY + p.motionY) && (normalX != 0 ? WindowScene.floor(z) == this.z : WindowScene.floor(x) == this.x);
    }

    double[] column() {
        return wet() ? region : new double[]{x, x + 1, z, z + 1};
    }

    double[] strip() {
        return strip(PlanMovesCorners.pressesBefore(this) ? PlanMovesCorners.reaches(this) : tangent());
    }

    private double[] strip(double[] t) {
        double near = normalX + normalZ > 0 ? wall - STRIP : wall;
        double far = near + STRIP;
        return normalX != 0 ? new double[]{near, far, t[0], t[1]} : new double[]{t[0], t[1], near, far};
    }

    double[] pressed(double[] at) {
        double[] t = tangent();
        double px = normalX != 0 ? wall + PRESS * normalX : Math.max(t[0] + INSET, Math.min(t[1] - INSET, at[0]));
        double pz = normalZ != 0 ? wall + PRESS * normalZ : Math.max(t[0] + INSET, Math.min(t[1] - INSET, at[1]));
        return new double[]{px, pz, at[2]};
    }
}
