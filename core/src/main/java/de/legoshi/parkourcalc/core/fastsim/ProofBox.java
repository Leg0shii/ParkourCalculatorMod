package de.legoshi.parkourcalc.core.fastsim;

final class ProofBox extends ProofSet {

    private static final int SIDES = 8;
    private static final double HALF_ROOT = StrictMath.sqrt(0.5);
    private static final double[] DX = {1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT, 0, HALF_ROOT};
    private static final double[] DZ = {0, HALF_ROOT, 1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT};
    private static final double ROOT = StrictMath.sqrt(2.0);
    private static final double PAD = 1.0e-10;
    private static final double GAP = 1.0e-8;

    private static final boolean SHARED = !"false".equals(System.getProperty("pkc.proof.sharedBoxes"));
    private static final ThreadLocal<ProofBox> DRAFT = ThreadLocal.withInitial(ProofBox::fresh);

    private double[] place;
    private double[] next;
    private double[] speed;

    private ProofBox(double[] place, double[] next, double[] speed) {
        super(null);
        this.place = place;
        this.next = next;
        this.speed = speed;
    }

    private static ProofBox fresh() {
        return new ProofBox(new double[SIDES], new double[SIDES], new double[SIDES]);
    }

    private ProofBox draft() {
        ProofBox out = SHARED ? DRAFT.get() : fresh();
        System.arraycopy(place, 0, out.place, 0, SIDES);
        System.arraycopy(next, 0, out.next, 0, SIDES);
        System.arraycopy(speed, 0, out.speed, 0, SIDES);
        return out;
    }

    private ProofBox kept(ProofBox draft) {
        if (!SHARED || draft == null) return draft;
        return new ProofBox(same(place, draft.place), same(next, draft.next), same(speed, draft.speed));
    }

    private static double[] same(double[] old, double[] now) {
        for (int d = 0; d < SIDES; d++) if (Double.doubleToRawLongBits(old[d]) != Double.doubleToRawLongBits(now[d])) return now.clone();
        return old;
    }

    static ProofBox at(double x, double z, double vx, double vz) {
        return hull(new double[] {x, z}, new double[] {vx, vz}, 1.0);
    }

    static ProofBox hull(double[] places, double[] moves, double keep) {
        ProofBox out = fresh();
        for (int d = 0; d < SIDES; d++) {
            out.place[d] = most(places, d) + PAD;
            out.speed[d] = keep * most(moves, d) + PAD;
            out.next[d] = out.place[d] + out.speed[d];
        }
        return out;
    }

    @Override
    ProofSet cutAlong(int up, double top, double bottom) {
        return this;
    }

    static ProofBox around(ProofSet set) {
        ProofBox out = fresh();
        for (int d = 0; d < SIDES; d++) {
            out.place[d] = set.support(DX[d], DZ[d], 0.0) + PAD;
            out.next[d] = set.support(DX[d], DZ[d], 1.0) + PAD;
            out.speed[d] = set.supportSpeed(DX[d], DZ[d]) + PAD;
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
        return SHARED ? new ProofBox(place, next, speed) : new ProofBox(place.clone(), next.clone(), speed.clone());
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
    boolean holds(ProofSet other) {
        ProofBox o = (ProofBox) other;
        for (int d = 0; d < SIDES; d++) if (o.place[d] > place[d] || o.next[d] > next[d] || o.speed[d] > speed[d]) return false;
        return true;
    }

    @Override
    ProofSet loosened(double grid) {
        ProofBox out = fresh();
        for (int d = 0; d < SIDES; d++) {
            out.place[d] = Math.ceil(place[d] / grid) * grid;
            out.next[d] = Math.ceil(next[d] / grid) * grid;
            out.speed[d] = Math.ceil(speed[d] / grid) * grid;
        }
        return out;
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
        ProofBox o = (ProofBox) other;
        double[] a = grown(place, o.place);
        double[] b = grown(next, o.next);
        double[] c = grown(speed, o.speed);
        boolean grew = a != place || b != next || c != speed;
        place = a;
        next = b;
        speed = c;
        return grew;
    }

    private static double[] grown(double[] a, double[] b) {
        double[] out = a;
        for (int d = 0; d < SIDES; d++) {
            if (b[d] <= a[d]) continue;
            out = out == a ? a.clone() : out;
            out[d] = b[d];
        }
        return out;
    }

    @Override
    ProofSet stopSlow(double limit) {
        return slowed(X, limit).slowed(Z, limit);
    }

    private ProofBox slowed(int axis, double limit) {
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
        ProofBox flat = new ProofBox(place, flatNext, flatSpeed);
        if (low < -limit || high > limit) flat.join(this);
        return flat;
    }

    @Override
    ProofSet push(double radius) {
        double[] then = next.clone();
        double[] fast = speed.clone();
        for (int d = 0; d < SIDES; d++) {
            then[d] += radius + PAD;
            fast[d] += radius + PAD;
        }
        return new ProofBox(place, then, fast);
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
        return new ProofBox(place, then, slow);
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
        double[] a = column == 0 ? place : column == 1 ? next : speed;
        int up = side(axis, 1);
        int down = side(axis, -1);
        double most = Math.min(a[up], high);
        double least = Math.min(a[down], -low);
        if (most == a[up] && least == a[down]) return copy();
        if (most + least < -GAP) return null;
        ProofBox out = draft();
        a = column == 0 ? out.place : column == 1 ? out.next : out.speed;
        a[up] = most;
        a[down] = least;
        return kept(out.settled());
    }

    @Override
    ProofSet cutPlaces(double lowX, double highX, double lowZ, double highZ) {
        double east = Math.min(place[0], highX);
        double west = Math.min(place[4], -lowX);
        double south = Math.min(place[2], highZ);
        double north = Math.min(place[6], -lowZ);
        if (east == place[0] && west == place[4] && south == place[2] && north == place[6]) return this;
        if (east + west < -GAP || south + north < -GAP) return null;
        ProofBox out = draft();
        out.place[0] = east;
        out.place[4] = west;
        out.place[2] = south;
        out.place[6] = north;
        return kept(out.settled());
    }

    private ProofBox settled() {
        for (int round = 0; round < 2; round++) {
            around(place);
            around(next);
            around(speed);
            for (int d = 0; d < SIDES; d++) {
                int b = back(d);
                double p = place[d];
                double n = next[d];
                double s = speed[d];
                p = Math.min(p, n + speed[b] + PAD);
                n = Math.min(n, p + s + PAD);
                s = Math.min(s, n + place[b] + PAD);
                place[d] = p;
                next[d] = n;
                speed[d] = s;
            }
            if (empty()) return null;
        }
        return this;
    }

    @Override
    ProofSet meet(ProofSet other) {
        ProofBox o = (ProofBox) other;
        ProofBox out = draft();
        boolean less = lower(out.place, o.place);
        less |= lower(out.next, o.next);
        less |= lower(out.speed, o.speed);
        return less ? kept(out.settled()) : copy();
    }

    private static boolean lower(double[] a, double[] b) {
        boolean less = false;
        for (int d = 0; d < SIDES; d++) {
            if (b[d] + PAD >= a[d]) continue;
            a[d] = b[d] + PAD;
            less = true;
        }
        return less;
    }

    private static void around(double[] a) {
        double a0 = a[0];
        double a2 = a[2];
        double a4 = a[4];
        double a6 = a[6];
        double a1 = Math.min(a[1], HALF_ROOT * (a0 + a2) + PAD);
        double a3 = Math.min(a[3], HALF_ROOT * (a2 + a4) + PAD);
        double a5 = Math.min(a[5], HALF_ROOT * (a4 + a6) + PAD);
        double a7 = Math.min(a[7], HALF_ROOT * (a6 + a0) + PAD);
        a[1] = a1;
        a[3] = a3;
        a[5] = a5;
        a[7] = a7;
        a1 *= ROOT;
        a3 *= ROOT;
        a5 *= ROOT;
        a7 *= ROOT;
        a0 = Math.min(a0, Math.min(a1 + a6, a7 + a2) + PAD);
        a2 = Math.min(a2, Math.min(a3 + a0, a1 + a4) + PAD);
        a4 = Math.min(a4, Math.min(a5 + a2, a3 + a6) + PAD);
        a6 = Math.min(a6, Math.min(a7 + a4, a5 + a0) + PAD);
        a[0] = a0;
        a[2] = a2;
        a[4] = a4;
        a[6] = a6;
    }

    @Override
    ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
        boolean freeX = Double.isNaN(stopX);
        boolean freeZ = Double.isNaN(stopZ);
        if (!freeX && !freeZ) return at(stopX, stopZ, 0, 0);
        ProofBox out = fresh();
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
