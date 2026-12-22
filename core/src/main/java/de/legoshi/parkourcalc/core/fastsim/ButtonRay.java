package de.legoshi.parkourcalc.core.fastsim;

public final class ButtonRay {

    public static final double NO = Double.NaN;
    private static final double REACH = 4.45;
    private static final double EYE = 1.62;
    private static final double SNEAK = 1.54;
    private static final int SAMPLES = 24;
    private static final double SURE = 0.15;
    private static final double[] FULL = {0.0, 0.0, 0.0, 1.0, 1.0, 1.0};
    private static final double[] NONE = new double[0];
    private static final double WIDE = 0.1875;
    private static final double DEEP = 0.125;

    private ButtonRay() {
    }

    public static boolean near(FastPlayer p, int[] button, double room) {
        double dx = p.posX - button[0] - 0.5;
        double dy = p.posY + EYE - button[1] - 0.5;
        double dz = p.posZ - button[2] - 0.5;
        double far = REACH + 0.6 + room;
        return dx * dx + dy * dy + dz * dz < far * far;
    }

    public static double pitch(FastWorld world, FastPlayer p, int[] button, float before, float now) {
        if (!near(p, button, 0.0)) {
            return NO;
        }
        double[] eye = eye(p);
        double[] a = range(world, eye, button, before);
        double[] b = range(world, eye, button, now);
        if (a == null || b == null) {
            return NO;
        }
        double low = Math.max(a[0], b[0]);
        double high = Math.min(a[1], b[1]);
        double step = (high - low) / SAMPLES;
        double best = NO;
        int most = 0;
        int run = 0;
        for (int i = 0; i <= SAMPLES && high - low > SURE; i++) {
            double pitch = low + i * step;
            boolean ok = hits(world, eye, before, pitch, button) && (before == now || hits(world, eye, now, pitch, button));
            run = ok ? run + 1 : 0;
            if (run > most) {
                most = run;
                best = pitch - (run - 1) * step / 2.0;
            }
        }
        return (most - 1) * step > SURE ? best : NO;
    }

    public static boolean hits(FastWorld world, FastPlayer p, float yaw, double pitch, int[] button) {
        return hits(world, eye(p), yaw, pitch, button);
    }

    static double[] facing(FastWorld world, FastPlayer p, int[] button) {
        double[] shape = shape(world.at(button[0], button[1], button[2]));
        double middle = Math.toDegrees(Math.atan2(-(button[0] + 0.5 - p.posX), button[2] + 0.5 - p.posZ));
        double low = 0.0;
        double high = 0.0;
        for (int corner = 0; corner < 4; corner++) {
            double dx = button[0] + shape[(corner & 1) == 0 ? 0 : 3] - p.posX;
            double dz = button[2] + shape[(corner & 2) == 0 ? 2 : 5] - p.posZ;
            double off = Math.IEEEremainder(Math.toDegrees(Math.atan2(-dx, dz)) - middle, 360.0);
            low = Math.min(low, off);
            high = Math.max(high, off);
        }
        return new double[]{middle + low, middle + high};
    }

    private static double[] eye(FastPlayer p) {
        return new double[]{p.posX, p.posY + (p.sneaking ? SNEAK : EYE), p.posZ};
    }

    private static double[] range(FastWorld world, double[] eye, int[] at, double yaw) {
        double[] b = shape(world.at(at[0], at[1], at[2]));
        double wx = -Math.sin(Math.toRadians(yaw));
        double wz = Math.cos(Math.toRadians(yaw));
        double in = 0.0;
        double out = REACH;
        double[] way = {wx, 0.0, wz};
        for (int i = 0; i < 3; i += 2) {
            double lo = at[i] + b[i] - eye[i];
            double hi = at[i] + b[i + 3] - eye[i];
            if (Math.abs(way[i]) < 1.0e-12) {
                if (lo > 0.0 || hi < 0.0) {
                    return null;
                }
                continue;
            }
            in = Math.max(in, Math.min(lo / way[i], hi / way[i]));
            out = Math.min(out, Math.max(lo / way[i], hi / way[i]));
        }
        if (in >= out) {
            return null;
        }
        double low = 90.0;
        double high = -90.0;
        for (int corner = 0; corner < 4; corner++) {
            double pitch = -Math.toDegrees(Math.atan2(at[1] + b[(corner & 1) == 0 ? 1 : 4] - eye[1], (corner & 2) == 0 ? in : out));
            low = Math.min(low, pitch);
            high = Math.max(high, pitch);
        }
        return new double[]{low, high};
    }

    private static boolean hits(FastWorld world, double[] eye, double yaw, double pitch, int[] button) {
        double a = Math.toRadians(yaw);
        double b = Math.toRadians(pitch);
        double[] way = {-Math.sin(a) * Math.cos(b), -Math.sin(b), Math.cos(a) * Math.cos(b)};
        double most = enter(eye, way, button[0], button[1], button[2], shape(world.at(button[0], button[1], button[2])), 0);
        if (!(most <= REACH)) {
            return false;
        }
        int[] low = new int[3];
        int[] high = new int[3];
        for (int i = 0; i < 3; i++) {
            low[i] = (int) Math.floor(Math.min(eye[i], eye[i] + most * way[i]));
            high[i] = (int) Math.floor(Math.max(eye[i], eye[i] + most * way[i]));
        }
        for (int x = low[0]; x <= high[0]; x++) {
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) {
                    if (x == button[0] && y == button[1] && z == button[2] || !world.contains(x, y, z)) {
                        continue;
                    }
                    double[] boxes = shape(world.at(x, y, z));
                    for (int i = 0; i + 5 < boxes.length; i += 6) {
                        if (enter(eye, way, x, y, z, boxes, i) <= most) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static double enter(double[] eye, double[] way, int x, int y, int z, double[] b, int i) {
        double in = 0.0;
        double out = REACH;
        for (int a = 0; a < 3; a++) {
            double cell = (a == 0 ? x : a == 1 ? y : z) - eye[a];
            double lo = cell + b[i + a];
            double hi = cell + b[i + 3 + a];
            if (Math.abs(way[a]) < 1.0e-12) {
                if (lo > 0.0 || hi < 0.0) {
                    return Double.POSITIVE_INFINITY;
                }
                continue;
            }
            double p = lo / way[a];
            double q = hi / way[a];
            in = Math.max(in, Math.min(p, q));
            out = Math.min(out, Math.max(p, q));
        }
        return in <= out ? in : Double.POSITIVE_INFINITY;
    }

    private static double[] shape(BlockKind k) {
        if (PressedBlocks.isButton(k)) {
            return button(k.meta & 7);
        }
        if (k.has(BlockKind.AIR | BlockKind.WATER | BlockKind.LAVA)) {
            return NONE;
        }
        return k.boxes.length == 0 ? FULL : k.boxes;
    }

    private static double[] button(int side) {
        switch (side) {
            case 1:
                return new double[]{0.0, 0.375, 0.5 - WIDE, DEEP, 0.625, 0.5 + WIDE};
            case 2:
                return new double[]{1.0 - DEEP, 0.375, 0.5 - WIDE, 1.0, 0.625, 0.5 + WIDE};
            case 3:
                return new double[]{0.5 - WIDE, 0.375, 0.0, 0.5 + WIDE, 0.625, DEEP};
            case 4:
                return new double[]{0.5 - WIDE, 0.375, 1.0 - DEEP, 0.5 + WIDE, 0.625, 1.0};
            case 5:
                return new double[]{0.5 - WIDE, 0.0, 0.375, 0.5 + WIDE, DEEP, 0.625};
            default:
                return new double[]{0.5 - WIDE, 1.0 - DEEP, 0.375, 0.5 + WIDE, 1.0, 0.625};
        }
    }
}
