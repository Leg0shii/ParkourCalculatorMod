package de.legoshi.parkourcalc.core.route.model;

import java.util.ArrayList;
import java.util.List;

public final class Ledge {

    private static final double HALF = 0.30000001192092896;
    private static final double SPAN = 0.01;
    private static final double SAME = 1.0e-6;

    private Ledge() {
    }

    public static double[] under(FastWorld world, FastPlayer after, FastPlayer before) {
        double[] out = top(after, world);
        if (out == null) {
            FastPlayer p = after.copy();
            p.posX = before.posX;
            p.posZ = before.posZ;
            out = top(p, world);
        }
        if (out != null) {
            out[0] = Math.min(out[0], after.posX);
            out[1] = Math.max(out[1], after.posX);
            out[2] = Math.min(out[2], after.posZ);
            out[3] = Math.max(out[3], after.posZ);
        }
        return out;
    }

    private static double[] top(FastPlayer p, FastWorld world) {
        double y = p.posY;
        List<double[]> near = new ArrayList<double[]>();
        int bx = (int) Math.floor(p.posX);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(p.posZ);
        for (int x = bx - 3; x <= bx + 3; x++) {
            for (int z = bz - 3; z <= bz + 3; z++) {
                for (int h = by - 2; h <= by + 2; h++) {
                    BlockKind k = world.at(x, h, z);
                    for (int i = 0; i < k.boxCount; i++) {
                        near.add(new double[]{x + k.boxes[6 * i], h + k.boxes[6 * i + 1], z + k.boxes[6 * i + 2],
                                x + k.boxes[6 * i + 3], h + k.boxes[6 * i + 4], z + k.boxes[6 * i + 5]});
                    }
                }
            }
        }
        double most = 0.0;
        double[] under = null;
        for (double[] b : near) {
            double wide = Math.min(p.posX + HALF, b[3]) - Math.max(p.posX - HALF, b[0]);
            double deep = Math.min(p.posZ + HALF, b[5]) - Math.max(p.posZ - HALF, b[2]);
            if (Math.abs(b[4] - y) < SAME && wide > 0.0 && deep > 0.0 && wide * deep > most) {
                most = wide * deep;
                under = b;
            }
        }
        if (under == null) {
            return null;
        }
        double[] r = {under[0] - HALF, under[3] + HALF, under[2] - HALF, under[5] + HALF};
        for (double[] b : near) {
            if (b[4] > y + SAME && b[1] < y + 1.8) {
                clip(r, b, p);
            }
        }
        return r;
    }

    private static void clip(double[] r, double[] b, FastPlayer p) {
        double x0 = b[0] - HALF;
        double x1 = b[3] + HALF;
        double z0 = b[2] - HALF;
        double z1 = b[5] + HALF;
        if (x0 >= r[1] || x1 <= r[0] || z0 >= r[3] || z1 <= r[2]) {
            return;
        }
        boolean acrossX = x0 <= r[0] + SPAN && x1 >= r[1] - SPAN;
        boolean acrossZ = z0 <= r[2] + SPAN && z1 >= r[3] - SPAN;
        double best = Double.NEGATIVE_INFINITY;
        int side = -1;
        double[] cut = {x1, x0, z1, z0};
        double[] left = {r[1] - x1, x0 - r[0], r[3] - z1, z0 - r[2]};
        boolean[] can = {acrossZ && p.posX >= x1 - SAME, acrossZ && p.posX <= x0 + SAME,
                acrossX && p.posZ >= z1 - SAME, acrossX && p.posZ <= z0 + SAME};
        for (int i = 0; i < 4; i++) {
            if (can[i] && left[i] > best) {
                best = left[i];
                side = i;
            }
        }
        if (side >= 0) {
            r[side] = cut[side];
        }
    }
}
