package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactCheckMove {

    static final double SIDE = (double) 0.3F;
    static final double TALL = (double) 1.8F;
    static final double LIFT = (double) 0.6F;

    static final class End {
        double x;
        double y;
        double z;
        boolean stopX;
        boolean stopZ;
        double vy;
        boolean ground;
        double keep;
        boolean medium;
    }

    private final FastWorld world;
    private final List<double[]> boxes;

    ExactCheckMove(FastWorld world, List<double[]> boxes) {
        this.world = world;
        this.boxes = boxes;
    }

    private static int down(double v) {
        return (int) Math.floor(v);
    }

    boolean hits(double x, double y, double z) {
        for (double[] b : boxes) {
            if (x + SIDE > b[0] + 1.0e-9 && x - SIDE < b[3] - 1.0e-9 && y + TALL > b[1] + 1.0e-9 && y < b[4] - 1.0e-9 && z + SIDE > b[2] + 1.0e-9 && z - SIDE < b[5] - 1.0e-9) return true;
        }
        return false;
    }

    boolean held(double x, double y, double z) {
        for (double[] b : boxes) {
            if (x + SIDE > b[0] && x - SIDE < b[3] && y - 1.0 + TALL > b[1] && y - 1.0 < b[4] && z + SIDE > b[2] && z - SIDE < b[5]) return true;
        }
        return false;
    }

    private static boolean cross(double[] own, double[] b, int d) {
        return own[d + 3] > b[d] && own[d] < b[d + 3];
    }

    private double go(double[] own, int d, double move) {
        int e = (d + 1) % 3;
        int f = (d + 2) % 3;
        for (double[] b : boxes) {
            if (!cross(own, b, e) || !cross(own, b, f)) continue;
            if (move > 0.0 && own[d + 3] <= b[d]) move = Math.min(move, b[d] - own[d + 3]);
            else if (move < 0.0 && own[d] >= b[d + 3]) move = Math.max(move, b[d + 3] - own[d]);
        }
        return move;
    }

    private static double[] shifted(double[] own, int d, double move) {
        double[] out = own.clone();
        out[d] += move;
        out[d + 3] += move;
        return out;
    }

    private static final class Way {
        double[] own;
        double x;
        double z;
        double fall;
        double sum;
    }

    private Way raised(double[] own, double wx, double wz, boolean wide) {
        double[] feel = own.clone();
        if (wide) {
            if (wx < 0.0) feel[0] += wx; else feel[3] += wx;
            if (wz < 0.0) feel[2] += wz; else feel[5] += wz;
        }
        double up = go(feel, 1, LIFT);
        Way w = new Way();
        w.own = shifted(own, 1, up);
        w.x = go(w.own, 0, wx);
        w.own = shifted(w.own, 0, w.x);
        w.z = go(w.own, 2, wz);
        w.own = shifted(w.own, 2, w.z);
        w.sum = -up;
        return w;
    }

    private static boolean farther(double a, double b) {
        return Math.abs(a) > Math.abs(b) + 1.0e-12;
    }

    void run(double px, double y, double pz, double tx, double tz, double vy, boolean ground, boolean jump, boolean sneak, List<End> out) {
        double wx = tx - px;
        double wz = tz - pz;
        double fall = Math.abs(vy) < 0.005 ? 0.0 : vy;
        if (jump) fall = (double) 0.42F;
        if (world.at(down(px), down(y), down(pz)).has(BlockKind.LADDER)) {
            if (fall < -0.15) fall = -0.15;
            if (sneak && fall < 0.0) fall = 0.0;
        }
        double drag = ground ? (double) (world.at(down(px), down(y) - 1, down(pz)).slipperiness * 0.91F) : (double) 0.91F;
        double[] own = {px - SIDE, y, pz - SIDE, px + SIDE, y + TALL, pz + SIDE};
        double dy = go(own, 1, fall);
        double[] first = shifted(own, 1, dy);
        double dx = go(first, 0, wx);
        first = shifted(first, 0, dx);
        double dz = go(first, 2, wz);
        first = shifted(first, 2, dz);
        boolean may = ground || dy != fall && fall < 0.0;
        boolean plain = true;
        if (may && (dx != wx || dz != wz)) {
            Way a = raised(own, wx, wz, true);
            Way b = raised(own, wx, wz, false);
            boolean aMore = farther(a.x, b.x) || farther(a.z, b.z);
            boolean bMore = farther(b.x, a.x) || farther(b.z, a.z);
            Way[] ways = aMore && bMore ? new Way[] {a, b} : aMore ? new Way[] {a} : new Way[] {b};
            for (Way w : ways) {
                boolean more = farther(w.x, dx) || farther(w.z, dz);
                boolean less = farther(dx, w.x) || farther(dz, w.z);
                if (!more) continue;
                if (!less && ways.length == 1) plain = false;
                double back = go(w.own, 1, w.sum);
                end(shifted(w.own, 1, back), w.x != wx, w.z != wz, back, fall, drag, ground, sneak, out);
            }
        }
        if (plain) end(first, dx != wx, dz != wz, dy, fall, drag, ground, sneak, out);
    }

    private void end(double[] own, boolean stopX, boolean stopZ, double dy, double fall, double drag, boolean before, boolean sneak, List<End> out) {
        End e = new End();
        e.x = (own[0] + own[3]) / 2.0;
        e.z = (own[2] + own[5]) / 2.0;
        e.y = own[1];
        e.stopX = stopX;
        e.stopZ = stopZ;
        e.ground = dy != fall && fall < 0.0;
        double vy = fall;
        double keep = drag;
        if (dy != fall) {
            boolean slime = world.at(down(e.x), down(e.y - 0.20000000298023224), down(e.z)).has(BlockKind.SLIME) && !sneak;
            vy = slime ? Math.abs(fall) : 0.0;
            if (slime && e.ground && Math.abs(vy) < 0.1) keep *= 0.4 + Math.abs(vy) * 0.2;
        }
        for (int x = down(own[0] + 0.001); x <= down(own[3] - 0.001); x++) {
            for (int yy = down(own[1] + 0.001); yy <= down(own[4] - 0.001); yy++) {
                for (int z = down(own[2] + 0.001); z <= down(own[5] - 0.001); z++) if (world.at(x, yy, z).has(BlockKind.SOUL_SAND)) keep *= 0.4;
            }
        }
        for (int x = down(own[0]); x <= down(own[3]); x++) {
            for (int yy = down(own[1]); yy <= down(own[4]); yy++) {
                for (int z = down(own[2]); z <= down(own[5]); z++) if (world.at(x, yy, z).has(BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB)) e.medium = true;
            }
        }
        if ((stopX || stopZ) && world.at(down(e.x), down(e.y), down(e.z)).has(BlockKind.LADDER)) vy = 0.2;
        e.vy = (vy - 0.08) * 0.9800000190734863;
        e.keep = keep;
        out.add(e);
    }
}
