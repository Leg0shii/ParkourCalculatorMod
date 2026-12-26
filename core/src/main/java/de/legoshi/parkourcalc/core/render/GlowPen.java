package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;

public final class GlowPen {

    public interface Tone {
        int rgbAt(int point);
    }

    public interface Share {
        double at(int point);
    }

    private static final int WHITE = 0xFFFFFF;
    private static final int RING_PARTS = 28;
    private static final int DISC_PARTS = 12;
    private static final double LEAST = 0.004;
    private static final double RIM = 0.35;
    private static final double RIM_ALPHA = 0.62;
    private static final double INNER_ALPHA = 0.1;
    private static final double FRAME_WIDTH = 0.025;
    private static final double ABOVE = 0.02;
    private static final double DASH = 0.22;
    private static final double DASH_SHARE = 0.55;
    private static final double LIFT = 0.06;
    private static final int ARC_POINTS = 14;

    private final BoxRenderer faces;
    private final double[] eye;
    private final double mostSq;

    public GlowPen(BoxRenderer faces, double camX, double camY, double camZ, double maxDistanceSq) {
        this.faces = faces;
        eye = new double[]{camX, camY, camZ};
        mostSq = maxDistanceSq;
    }

    public static int mix(int a, int b, double share) {
        double k = clamp(share);
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int from = a >> shift & 0xFF;
            out |= (int) Math.round(from + ((b >> shift & 0xFF) - from) * k) << shift;
        }
        return out;
    }

    public static int whiter(int rgb, double share) {
        return mix(rgb, WHITE, share);
    }

    public static double clamp(double v) {
        return v < 0.0 ? 0.0 : Math.min(1.0, v);
    }

    public static double ease(double v) {
        double k = clamp(v);
        return k * k * (3.0 - 2.0 * k);
    }

    public static double[] lifted(double[] way) {
        double[] out = way.clone();
        for (int i = 1; i < out.length; i += 3) out[i] += LIFT;
        return out;
    }

    public static double[] arc(double[] hop, double upto) {
        double rise = Math.max(0.0, hop[4] - hop[1]) + 0.45 + 0.05 * Math.hypot(hop[3] - hop[0], hop[5] - hop[2]);
        double[] out = new double[3 * ARC_POINTS];
        double top = rise / (rise + Math.sqrt(rise * Math.max(0.01, rise - (hop[4] - hop[1]))));
        for (int i = 0; i < ARC_POINTS; i++) {
            double k = upto * i / (ARC_POINTS - 1);
            double off = (k - top) / top;
            out[3 * i] = hop[0] + (hop[3] - hop[0]) * k;
            out[3 * i + 1] = hop[1] + rise * (1.0 - off * off);
            out[3 * i + 2] = hop[2] + (hop[5] - hop[2]) * k;
        }
        return out;
    }

    private static int argb(int rgb, double alpha) {
        return (int) Math.round(255.0 * clamp(alpha)) << 24 | rgb & WHITE;
    }

    private boolean isNear(double x, double y, double z) {
        double dx = x - eye[0];
        double dy = y - eye[1];
        double dz = z - eye[2];
        return dx * dx + dy * dy + dz * dz <= mostSq;
    }

    private void quad(double[] a, double[] b, double[] c, double[] d, int ca, int cb, int cc, int cd) {
        tri(a, b, c, ca, cb, cc);
        tri(a, c, d, ca, cc, cd);
    }

    public void tri(double[] a, double[] b, double[] c, int ca, int cb, int cc) {
        faces.drawTriangle(a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], ca, cb, cc);
    }

    public void tri(double[] a, double[] b, double[] c, int rgb, double alphaA, double alphaB, double alphaC) {
        if (isNear(a[0], a[1], a[2])) tri(a, b, c, argb(rgb, alphaA), argb(rgb, alphaB), argb(rgb, alphaC));
    }

    private double[] side(double[] way, int i, boolean flat) {
        int last = way.length / 3 - 1;
        int a = 3 * Math.max(0, i - 1);
        int b = 3 * Math.min(last, i + 1);
        double dx = way[b] - way[a];
        double dy = way[b + 1] - way[a + 1];
        double dz = way[b + 2] - way[a + 2];
        if (flat) return unit(-dz, 0.0, dx);
        double ex = eye[0] - way[3 * i];
        double ey = eye[1] - way[3 * i + 1];
        double ez = eye[2] - way[3 * i + 2];
        return unit(dy * ez - dz * ey, dz * ex - dx * ez, dx * ey - dy * ex);
    }

    private static double[] unit(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        return length < 1.0e-9 ? new double[]{1.0, 0.0, 0.0} : new double[]{x / length, y / length, z / length};
    }

    private static double[] off(double[] way, int i, double[] side, double by) {
        return new double[]{way[3 * i] + side[0] * by, way[3 * i + 1] + side[1] * by, way[3 * i + 2] + side[2] * by};
    }

    public void strip(double[] way, double width, Tone tone, Share alpha, boolean soft, boolean flat) {
        double[] sideA = null;
        for (int i = 0; 3 * i + 5 < way.length; i++) {
            double alphaA = alpha.at(i);
            double alphaB = alpha.at(i + 1);
            if (alphaA <= LEAST && alphaB <= LEAST || !isNear(way[3 * i], way[3 * i + 1], way[3 * i + 2])) {
                sideA = null;
                continue;
            }
            sideA = sideA == null ? side(way, i, flat) : sideA;
            double[] sideB = side(way, i + 1, flat);
            int a = argb(tone.rgbAt(i), alphaA);
            int b = argb(tone.rgbAt(i + 1), alphaB);
            double[] a0 = off(way, i, sideA, -width);
            double[] a1 = off(way, i, sideA, width);
            double[] b0 = off(way, i + 1, sideB, -width);
            double[] b1 = off(way, i + 1, sideB, width);
            if (soft) {
                double[] midA = off(way, i, sideA, 0.0);
                double[] midB = off(way, i + 1, sideB, 0.0);
                quad(a0, midA, midB, b0, a & WHITE, a, b, b & WHITE);
                quad(midA, a1, b1, midB, a, a & WHITE, b & WHITE, b);
            } else {
                quad(a0, a1, b1, b0, a, a, b, b);
            }
            sideA = sideB;
        }
    }

    public void strip(double[] way, double width, int rgb, double alpha, boolean soft, boolean flat) {
        strip(way, width, i -> rgb, i -> alpha, soft, flat);
    }

    public void disc(double x, double y, double z, double radius, int rgb, double alpha, boolean soft) {
        if (alpha <= LEAST || !isNear(x, y, z)) return;
        double[] f = unit(eye[0] - x, eye[1] - y, eye[2] - z);
        double[] s = unit(f[2], 0.0, -f[0]);
        double[] u = {f[1] * s[2] - f[2] * s[1], f[2] * s[0] - f[0] * s[2], f[0] * s[1] - f[1] * s[0]};
        double[] mid = {x, y, z};
        int c = argb(rgb, alpha);
        int rim = soft ? c & WHITE : c;
        double[] before = null;
        for (int i = 0; i <= DISC_PARTS; i++) {
            double turn = 2.0 * Math.PI * i / DISC_PARTS;
            double a = Math.cos(turn) * radius;
            double b = Math.sin(turn) * radius;
            double[] now = {x + s[0] * a + u[0] * b, y + s[1] * a + u[1] * b, z + s[2] * a + u[2] * b};
            if (before != null) tri(mid, before, now, c, rim, rim);
            before = now;
        }
    }

    public void ring(double x, double y, double z, double radius, double width, int rgb, double alpha) {
        double[] way = new double[3 * (RING_PARTS + 1)];
        for (int i = 0; i <= RING_PARTS; i++) {
            double turn = 2.0 * Math.PI * i / RING_PARTS;
            way[3 * i] = x + Math.cos(turn) * radius;
            way[3 * i + 1] = y + ABOVE;
            way[3 * i + 2] = z + Math.sin(turn) * radius;
        }
        strip(way, width, rgb, alpha, true, true);
    }

    public void pad(double[] pad, int rgb, double alpha) {
        double x = (pad[0] + pad[1]) / 2.0;
        double z = (pad[2] + pad[3]) / 2.0;
        double y = pad[4] + ABOVE;
        if (alpha <= LEAST || !isNear(x, y, z)) return;
        double wide = (pad[1] - pad[0]) / 2.0;
        double deep = (pad[3] - pad[2]) / 2.0;
        double rim = Math.min(wide, deep) * RIM;
        double[][] out = corners(x, y, z, wide, deep);
        double[][] in = corners(x, y, z, wide - rim, deep - rim);
        double[] mid = {x, y, z};
        int c = argb(rgb, alpha * RIM_ALPHA);
        int m = argb(rgb, alpha * INNER_ALPHA);
        int bright = argb(whiter(rgb, 0.35), alpha * 0.95);
        double[][] edge = corners(x, y + 0.002, z, wide, deep);
        double[][] inner = corners(x, y + 0.002, z, wide - FRAME_WIDTH, deep - FRAME_WIDTH);
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) % 4;
            quad(out[i], out[next], in[next], in[i], c, c, m, m);
            tri(in[i], in[next], mid, m, m, m);
            quad(edge[i], edge[next], inner[next], inner[i], bright, bright, bright, bright);
        }
    }

    private static double[][] corners(double x, double y, double z, double wide, double deep) {
        return new double[][]{{x - wide, y, z - deep}, {x + wide, y, z - deep}, {x + wide, y, z + deep}, {x - wide, y, z + deep}};
    }

    public void dashes(double[] a, double[] b, int rgb, double alpha, double width, double shift) {
        double length = Math.sqrt((b[0] - a[0]) * (b[0] - a[0]) + (b[1] - a[1]) * (b[1] - a[1]) + (b[2] - a[2]) * (b[2] - a[2]));
        int n = Math.min(200, Math.max(1, (int) Math.round(length / DASH)));
        for (int i = -1; i < n; i++) {
            double from = clamp((i + shift) / n);
            double to = clamp((i + shift + DASH_SHARE) / n);
            if (to <= from) continue;
            strip(new double[]{a[0] + (b[0] - a[0]) * from, a[1] + (b[1] - a[1]) * from, a[2] + (b[2] - a[2]) * from,
                    a[0] + (b[0] - a[0]) * to, a[1] + (b[1] - a[1]) * to, a[2] + (b[2] - a[2]) * to}, width, rgb, alpha, false, false);
        }
    }

    public void frame(double[] face, double wide, double high, double width, int rgb) {
        double[] s = Math.abs(face[4]) > 0.5 ? new double[]{1.0, 0.0, 0.0} : new double[]{face[5], 0.0, -face[3]};
        double[] u = Math.abs(face[4]) > 0.5 ? new double[]{0.0, 0.0, 1.0} : new double[]{0.0, 1.0, 0.0};
        double[] way = new double[15];
        double[][] at = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {-1, -1}};
        for (int i = 0; i < at.length; i++) {
            for (int axis = 0; axis < 3; axis++) {
                way[3 * i + axis] = face[axis] + s[axis] * at[i][0] * wide + u[axis] * at[i][1] * high;
            }
        }
        strip(way, width, rgb, 1.0, false, false);
    }
}
