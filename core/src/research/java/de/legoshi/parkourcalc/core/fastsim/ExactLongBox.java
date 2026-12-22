package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongBox extends ProofSet {

    private static final int SIDES = 8;
    private static final double HALF_ROOT = StrictMath.sqrt(0.5);
    private static final double[] DX = {1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT, 0, HALF_ROOT};
    private static final double[] DZ = {0, HALF_ROOT, 1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT};
    private static final double PAD = 1.0e-10;
    private static final double GAP = 1.0e-8;

    private final double[] place;
    private final double[] next;
    private final double[] speed;

    private ExactLongBox(double[] place, double[] next, double[] speed) {
        super(null);
        this.place = place;
        this.next = next;
        this.speed = speed;
    }

    static ExactLongBox at(double x, double z, double vx, double vz) {
        return hull(new double[] {x, z}, new double[] {vx, vz}, 1.0);
    }

    static ExactLongBox of(ProofSet set) {
        if (set instanceof ExactLongBox) return (ExactLongBox) set;
        ExactLongBox out = new ExactLongBox(new double[SIDES], new double[SIDES], new double[SIDES]);
        for (int d = 0; d < SIDES; d++) {
            out.place[d] = set.support(DX[d], DZ[d], 0.0) + PAD;
            out.next[d] = set.support(DX[d], DZ[d], 1.0) + PAD;
            out.speed[d] = set.supportSpeed(DX[d], DZ[d]) + PAD;
        }
        return out;
    }

    ExactLongBox inflated(double slop, double slip) {
        ExactLongBox out = (ExactLongBox) copy();
        for (int d = 0; d < SIDES; d++) {
            out.place[d] += slop;
            out.next[d] += slop + slip;
            out.speed[d] += slip;
        }
        return out;
    }

    double over(ExactLongBox other, double slop, double slip) {
        double most = 0.0;
        for (int d = 0; d < SIDES; d++) {
            most = Math.max(most, Math.max((place[d] - other.place[d]) / slop, Math.max((next[d] - other.next[d]) / (slop + slip), (speed[d] - other.speed[d]) / slip)));
        }
        return most;
    }

    static ExactLongBox hull(double[] places, double[] moves, double keep) {
        ExactLongBox out = new ExactLongBox(new double[SIDES], new double[SIDES], new double[SIDES]);
        for (int d = 0; d < SIDES; d++) {
            out.place[d] = most(places, d) + PAD;
            out.speed[d] = keep * most(moves, d) + PAD;
            out.next[d] = out.place[d] + out.speed[d];
        }
        return out;
    }

    private static double most(double[] points, int d) {
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < points.length; i += 2) most = Math.max(most, DX[d] * points[i] + DZ[d] * points[i + 1]);
        return most;
    }

    private static int back(int d) {
        return d + SIDES / 2 & SIDES - 1;
    }

    private static int side(int axis, double sign) {
        return axis == X ? sign >= 0 ? 0 : 4 : sign >= 0 ? 2 : 6;
    }

    @Override
    ProofSet copy() {
        return new ExactLongBox(place.clone(), next.clone(), speed.clone());
    }

    @Override
    boolean empty() {
        return hollow(place) || hollow(next) || hollow(speed);
    }

    private static boolean hollow(double[] a) {
        for (int d = 0; d < SIDES / 2; d++) if (a[d] + a[d + SIDES / 2] < -GAP) return true;
        return false;
    }

    @Override
    boolean contains(double x, double z, double vx, double vz, double tolerance) {
        for (int d = 0; d < SIDES; d++) {
            double p = DX[d] * x + DZ[d] * z;
            double v = DX[d] * vx + DZ[d] * vz;
            if (p > place[d] + tolerance || v > speed[d] + tolerance || p + v > next[d] + 2 * tolerance) return false;
        }
        return true;
    }

    private double value(int d, double lead) {
        if (lead == 0.0) return place[d];
        if (lead == 1.0) return next[d];
        if (lead < 0.0) return place[d] - lead * speed[back(d)];
        double own = place[d] + lead * speed[d];
        if (lead > 1.0) return Math.min(own, next[d] + (lead - 1.0) * speed[d]);
        return Math.min(own, Math.min((1.0 - lead) * place[d] + lead * next[d], next[d] + (1.0 - lead) * speed[back(d)]));
    }

    @Override
    double support(double dx, double dz, double lead) {
        return mixed(dx, dz, lead, false) + PAD;
    }

    @Override
    double supportSpeed(double dx, double dz) {
        return mixed(dx, dz, 0.0, true);
    }

    private double mixed(double dx, double dz, double lead, boolean onlySpeed) {
        double ax = Math.abs(dx);
        double az = Math.abs(dz);
        double both = Math.min(ax, az);
        double sum = 0.0;
        if (ax > both) sum += (ax - both) * one(dx > 0 ? 0 : 4, lead, onlySpeed);
        if (az > both) sum += (az - both) * one(dz > 0 ? 2 : 6, lead, onlySpeed);
        if (both > 0) sum += both / HALF_ROOT * one(dx > 0 ? dz > 0 ? 1 : 7 : dz > 0 ? 3 : 5, lead, onlySpeed);
        return sum;
    }

    private double one(int d, double lead, boolean onlySpeed) {
        return onlySpeed ? speed[d] : value(d, lead);
    }

    @Override
    double at(int p, double lead) {
        return support(PX[p], PZ[p], lead);
    }

    @Override
    boolean join(ProofSet other) {
        ExactLongBox o = of(other);
        boolean grew = grow(place, o.place);
        grew |= grow(next, o.next);
        return grew | grow(speed, o.speed);
    }

    private static boolean grow(double[] a, double[] b) {
        boolean grew = false;
        for (int d = 0; d < SIDES; d++) {
            if (b[d] <= a[d]) continue;
            a[d] = b[d];
            grew = true;
        }
        return grew;
    }

    @Override
    ProofSet stopSlow(double limit) {
        return slowed(X, limit).slowed(Z, limit);
    }

    private ExactLongBox slowed(int axis, double limit) {
        double high = speed[side(axis, 1)];
        double low = -speed[side(axis, -1)];
        if (low >= limit || high <= -limit) return this;
        double[] flatNext = new double[SIDES];
        double[] flatSpeed = new double[SIDES];
        for (int d = 0; d < SIDES; d++) {
            double own = Math.abs(axis == X ? DX[d] : DZ[d]);
            double other = axis == X ? DZ[d] : DX[d];
            flatSpeed[d] = Math.abs(other) * speed[side(1 - axis, other)] + PAD;
            flatNext[d] = Math.min(next[d] + own * limit, place[d] + flatSpeed[d]) + PAD;
        }
        ExactLongBox flat = new ExactLongBox(place.clone(), flatNext, flatSpeed);
        if (low < -limit || high > limit) flat.join(this);
        return flat;
    }

    @Override
    ProofSet push(double radius) {
        ExactLongBox out = (ExactLongBox) copy();
        for (int d = 0; d < SIDES; d++) {
            out.next[d] += radius + PAD;
            out.speed[d] += radius + PAD;
        }
        return out;
    }

    @Override
    ProofSet clampSpeed(double limit) {
        double[] slow = new double[SIDES];
        double[] then = new double[SIDES];
        for (int d = 0; d < SIDES; d += 2) slow[d] = Math.max(-limit, Math.min(limit, speed[d]));
        for (int d = 0; d < SIDES; d++) {
            if ((d & 1) == 1) slow[d] = HALF_ROOT * (slow[side(X, DX[d])] + slow[side(Z, DZ[d])]) + PAD;
            then[d] = place[d] + slow[d] + PAD;
        }
        return new ExactLongBox(place.clone(), then, slow);
    }

    @Override
    ProofSet cutPlace(int axis, double low, double high) {
        return cut(axis, 0, low, high);
    }

    @Override
    ProofSet cutNext(int axis, double low, double high) {
        return cut(axis, 1, low, high);
    }

    @Override
    ProofSet cutSpeed(int axis, double low, double high) {
        return cut(axis, 2, low, high);
    }

    private ProofSet cut(int axis, int column, double low, double high) {
        ExactLongBox out = (ExactLongBox) copy();
        double[] a = column == 0 ? out.place : column == 1 ? out.next : out.speed;
        int up = side(axis, 1);
        int down = side(axis, -1);
        if (a[up] <= high && a[down] <= -low) return out;
        a[up] = Math.min(a[up], high);
        a[down] = Math.min(a[down], -low);
        if (a[up] + a[down] < -GAP) return null;
        for (int round = 0; round < 2; round++) {
            around(out.place);
            around(out.next);
            around(out.speed);
            for (int d = 0; d < SIDES; d++) {
                int b = back(d);
                out.place[d] = Math.min(out.place[d], out.next[d] + out.speed[b] + PAD);
                out.next[d] = Math.min(out.next[d], out.place[d] + out.speed[d] + PAD);
                out.speed[d] = Math.min(out.speed[d], out.next[d] + out.place[b] + PAD);
            }
        }
        return out.empty() ? null : out;
    }

    private static void around(double[] a) {
        for (int d = 1; d < SIDES; d += 2) {
            a[d] = Math.min(a[d], HALF_ROOT * (a[d - 1] + a[d + 1 & SIDES - 1]) + PAD);
        }
        for (int d = 0; d < SIDES; d += 2) {
            double first = a[d + 1] / HALF_ROOT + a[d + 6 & SIDES - 1];
            double second = a[d + 7 & SIDES - 1] / HALF_ROOT + a[d + 2 & SIDES - 1];
            a[d] = Math.min(a[d], Math.min(first, second) + PAD);
        }
    }

    @Override
    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        if (!freeX && !freeZ) return at(stopX, stopZ, 0, 0);
        ExactLongBox out = new ExactLongBox(new double[SIDES], new double[SIDES], new double[SIDES]);
        if (freeX && freeZ && keepX == keepZ) {
            for (int d = 0; d < SIDES; d++) {
                out.place[d] = next[d] + PAD;
                out.next[d] = value(d, 1.0 + keepX) + PAD;
                out.speed[d] = keepX * speed[d] + PAD;
            }
            return out;
        }
        for (int d = 0; d < SIDES; d++) {
            int alongX = side(X, DX[d]);
            int alongZ = side(Z, DZ[d]);
            double shareX = Math.abs(DX[d]);
            double shareZ = Math.abs(DZ[d]);
            double p = 0.0;
            double n = 0.0;
            double s = 0.0;
            if (shareX > 0.0) {
                p += freeX ? shareX * next[alongX] : DX[d] * stopX;
                n += freeX ? shareX * value(alongX, 1.0 + keepX) : DX[d] * stopX;
                s += freeX ? shareX * keepX * speed[alongX] : 0.0;
            }
            if (shareZ > 0.0) {
                p += freeZ ? shareZ * next[alongZ] : DZ[d] * stopZ;
                n += freeZ ? shareZ * value(alongZ, 1.0 + keepZ) : DZ[d] * stopZ;
                s += freeZ ? shareZ * keepZ * speed[alongZ] : 0.0;
            }
            out.place[d] = p + PAD;
            out.next[d] = n + PAD;
            out.speed[d] = s + PAD;
        }
        return out;
    }
}
