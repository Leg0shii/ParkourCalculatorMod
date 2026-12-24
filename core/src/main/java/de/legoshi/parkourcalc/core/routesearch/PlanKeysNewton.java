package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.Arrays;

final class PlanKeysNewton {

    private static final double SOFTEST = 1.0e18;
    private static final double RAD = Math.PI / 180.0;
    private static final double HOPE = 1.0;
    private static final double[][] LOST = {{3.0e5, 9.0e4, 3.0e4, 6.0e3, 900.0, 180.0}, {1.5e4, 3.0e3, 1200.0, 450.0, 150.0, 30.0}};
    private static final double SHORTER = 0.35;
    private static final double FARTHEST = 40.0;

    private final PlanCalmModel model;
    private final int n;
    private final double start;

    private final double[] knownYaw;
    private final int[] knownSet;
    private final double[] knownX;
    private final double[] knownZ;

    private double[] thrustX;
    private double[] thrustZ;
    private double[] nextX;
    private double[] nextZ;
    private double[] turn;
    private double[] nextTurn;
    private double[] root;
    private double[] nextRoot;
    private Spots at;
    private Spots next;
    private double smooth;
    private double nextSmooth;

    private final double[] terms;
    private final double[] pullOf;
    private final double[] weighed;
    private final double[] diagonal;
    private final double[] stiffOn;
    private final double[] pullOn;
    private final double[] pivot;
    private final double[] factor;
    private final double[] beyond;
    private final double[] second;
    private final double[] evens;
    private final double[] evenPull;
    private final double[] base;
    private final double[] gains;
    private final double[] crowds;
    private final double[] move;
    private final double[] two = new double[2];

    private int rows;
    private int all;
    private int[] active = new int[0];
    private int[] ends = new int[0];
    private int[] lead = new int[0];
    private double[] weight = new double[0];
    private double[][] lines = new double[0][];
    private double[][] through = new double[0][];
    private double[][] scaled = new double[0][];
    private double[][] small = new double[0][];
    private double soft;
    private boolean[] still;
    double[] way;
    private boolean[][] gates;
    private boolean guarded;
    private final boolean rungs;
    private final int[][] opened;
    private final double[][] carried;
    private final double[][] steps;
    private int[] spot = new int[0];
    double after = Double.NaN;
    double enough = 1.0e-3;

    private final class Spots {
        final double[] place = new double[2 * n + 2];
        final double[][] goes = new double[2][n];
        final boolean[][] keeps = new boolean[2][n];
        final boolean[][] clamped = new boolean[2][n];
        final double[][] ways = new double[2][n];
        double[] miss = new double[0];
        double over;
    }

    PlanKeysNewton(PlanCalmModel model, double start) {
        this.model = model;
        this.start = start;
        n = model.n;
        high = n;
        knownYaw = new double[n];
        knownSet = new int[n];
        Arrays.fill(knownSet, -1);
        knownX = new double[n];
        knownZ = new double[n];
        thrustX = new double[n];
        thrustZ = new double[n];
        nextX = new double[n];
        nextZ = new double[n];
        turn = new double[n + 1];
        nextTurn = new double[n + 1];
        root = new double[n + 1];
        nextRoot = new double[n + 1];
        boolean any = false;
        for (int t = 0; t < n; t++) {
            any |= model.rung[t] || model.stuck[0][t] || model.stuck[1][t] || model.slows[t] != 1.0;
        }
        rungs = any;
        carried = new double[2][n];
        opened = new int[2][n + 1];
        steps = new double[2][n];
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                steps[i][t] = model.stuck[i][t] ? 0.0 : model.slows[t];
                opened[i][t + 1] = model.hit[i][t] != 0 ? t + 1 : opened[i][t];
            }
        }
        at = new Spots();
        next = new Spots();
        terms = new double[n + 1];
        pullOf = new double[n + 1];
        weighed = new double[n + 1];
        diagonal = new double[n];
        stiffOn = new double[n];
        pullOn = new double[n];
        pivot = new double[n];
        factor = new double[n];
        beyond = new double[n];
        second = new double[n];
        evens = new double[n + 2];
        evenPull = new double[n + 2];
        base = new double[n];
        gains = new double[n];
        crowds = new double[model.n + PlanCalm.CROWD_TICKS];
        move = new double[n];
        goesBy = new double[2][n];
        placeBy = new double[2][n + 1];
        onPlace = new double[2][n + 1];
        onPlacePull = new double[2][n + 1];
        onStep = new double[2][7 * n];
        back = new double[7 * n];
        forces = new double[2 * n + 2];
    }

    boolean refine(double[] yaw, int[] set, double[] stiffs, int steps, double bar, double soft, boolean[] still) {
        return refine(yaw, set, stiffs, steps, bar, soft, still, null, false);
    }

    boolean refine(double[] yaw, int[] set, double[] stiffs, int steps, double bar, double soft, boolean[] still, boolean[][] gates, boolean guarded) {
        this.gates = gates;
        this.guarded = guarded;
        this.soft = soft;
        this.still = still;
        begin(yaw, set);
        return go(yaw, stiffs, steps, bar);
    }

    private static final int TRIES = Integer.getInteger("pkc.dual.tries", 15);
    private double firmer;

    private boolean goes(double[] yaw, double[] stiffs, int steps) {
        firmer = 0.0;
        freeze();
        double known = 0.0;
        for (double wished : stiffs) {
            double stiff = Math.min(wished, STIFFEST);
            if (SHIFTS && known > 0.0) {
                shifts(known / stiff);
            }
            known = stiff;
            double cost = smooth + stiff * at.over;
            for (int step = 0; step < steps; step++) {
                smooths();
                boolean gained = false;
                double drop = 0.0;
                double shrink = 1.0;
                double far = 1.0;
                for (int tries = 0; tries < TRIES && !gained; tries++) {
                    if (tries % 3 == 0) {
                        if (tries > 0) {
                            firmer = Math.max(30.0 * firmer, 0.3 * cost / (far * far));
                        }
                        lean(stiff, tries > 0);
                        for (int pass = 0; pass < AHEAD && ahead(pass > 1); pass++) {
                            lean(stiff, true);
                        }
                        far = Math.max(1.0e-3, most());
                        shrink = far > FARTHEST ? FARTHEST / far : 1.0;
                    } else {
                        shrink *= SHORTER;
                    }
                    double now = advance(shrink, stiff, cost - 1.0e-9);
                    if (now < cost - 1.0e-9) {
                        drop = cost - now;
                        cost = now;
                        swap();
                        for (int t = 0; t < n; t++) {
                            yaw[t] += shrink * move[t];
                        }
                        firmer = tries == 0 && shrink == 1.0 ? 0.1 * firmer : tries == 0 ? firmer : Math.max(firmer, 1.0e-3) * 2.0;
                        gained = true;
                    }
                }
                boolean flipped = gained && frozen != null && flips();
                if (flipped) {
                    cost = smooth + stiff * at.over;
                }
                if (!gained || !flipped && drop < enough * cost) {
                    break;
                }
            }
        }
        firmer = 0.0;
        frozen = null;
        shift = null;
        return true;
    }

    private final double[][] onPlace;
    private final double[][] onPlacePull;
    private final double[][] onStep;
    private final double[] back;

    private void lean(double stiff, boolean known) {
        int size = n;
        double w = 2.0 * stiff;
        double[] miss = at.miss;
        if (taken.length < rows) {
            taken = new boolean[rows + 16];
        }
        for (int i = 0; i < 2; i++) {
            Arrays.fill(onPlace[i], 0.0);
            Arrays.fill(onPlacePull[i], 0.0);
            Arrays.fill(onStep[i], 0.0);
        }
        double[] force = forces;
        Arrays.fill(force, 0.0);
        for (int k = 0; k < all; k++) {
            boolean gate = k >= rows;
            int t = gate ? (k - rows) % n - 1 : model.tick[k];
            boolean takes = known && !gate ? taken[k] : miss[k] > 0.0;
            takes &= t >= low;
            if (!gate) {
                taken[k] = takes;
            }
            if (!takes) {
                continue;
            }
            int i = gate ? (k - rows) / n : model.axis[k];
            int kind = gate ? PlanCalmModel.MOVE : model.kind[k];
            double sign = gate ? at.ways[i][t + 1] : model.sign[k];
            double pull = w * miss[k] * sign;
            double lean = w * sign * (gate || !known ? miss[k] : sees[k]);
            if (kind == PlanCalmModel.PLACE) {
                onPlace[i][t] += w;
                onPlacePull[i][t] += pull;
                force[i * (n + 1) + t] += lean;
                continue;
            }
            double slow = rungs && at.clamped[i][t] ? 0.0 : model.slows[t];
            double ofPlace = 1.0;
            double ofStep;
            if (kind == PlanCalmModel.RAW) {
                ofStep = slow;
            } else if (kind == PlanCalmModel.REACH) {
                boolean hit = model.hit[i][t] != 0;
                ofPlace = hit ? 0.0 : 1.0;
                ofStep = (hit || model.stuck[i][t] ? 0.0 : slow) + model.drag[t] * slow;
            } else {
                ofPlace = 0.0;
                ofStep = 1.0;
            }
            double[] on = onStep[i];
            int at = 7 * t;
            on[at] += w * ofPlace * ofPlace;
            on[at + 1] += w * ofPlace * ofStep;
            on[at + 2] += w * ofStep * ofStep;
            on[at + 3] += pull * ofPlace;
            on[at + 4] += pull * ofStep;
            on[at + 5] += lean * ofPlace;
            on[at + 6] += lean * ofStep;
        }
        double xx = 0.0;
        double xu = 0.0;
        double xz = 0.0;
        double xw = 0.0;
        double xa = 0.0;
        double xb = 0.0;
        double uu = 0.0;
        double uz = 0.0;
        double uw = 0.0;
        double ua = 0.0;
        double ub = 0.0;
        double zz = 0.0;
        double zw = 0.0;
        double za = 0.0;
        double zb = 0.0;
        double ww = 0.0;
        double wa = 0.0;
        double wb = 0.0;
        double aa = 0.0;
        double ab = 0.0;
        double bb = 0.0;
        double qx = 0.0;
        double qu = 0.0;
        double qz = 0.0;
        double qw = 0.0;
        double qa = 0.0;
        double qb = 0.0;
        double fx = 0.0;
        double fu = 0.0;
        double fz = 0.0;
        double fw = 0.0;
        boolean[] keepsX = at.keeps[0];
        boolean[] keepsZ = at.keeps[1];
        double[] onX = onStep[0];
        double[] onZ = onStep[1];
        double[] rule = back;
        for (int t = size - 1; t >= low; t--) {
            xx += onPlace[0][t + 1];
            qx += onPlacePull[0][t + 1];
            zz += onPlace[1][t + 1];
            qz += onPlacePull[1][t + 1];
            fx += force[t + 1];
            fz += force[size + t + 2];
            double slowX = rungs && at.clamped[0][t] ? 0.0 : model.slows[t];
            double slowZ = rungs && at.clamped[1][t] ? 0.0 : model.slows[t];
            double hx = model.hit[0][t] != 0 ? 0.0 : 1.0;
            double hz = model.hit[1][t] != 0 ? 0.0 : 1.0;
            double ex = model.stuck[0][t] ? 0.0 : hx * slowX;
            double ez = model.stuck[1][t] ? 0.0 : hz * slowZ;
            double dx = hx * model.drag[t] * slowX;
            double dz = hz * model.drag[t] * slowZ;
            int at7 = 7 * t;
            double pp = hx * xx + onX[at7];
            double pg = hx * (ex * xx + dx * xu) + onX[at7 + 1];
            double gg = ex * ex * xx + 2.0 * ex * dx * xu + dx * dx * uu + onX[at7 + 2];
            double rr = hz * zz + onZ[at7];
            double rs = hz * (ez * zz + dz * zw) + onZ[at7 + 1];
            double ss = ez * ez * zz + 2.0 * ez * dz * zw + dz * dz * ww + onZ[at7 + 2];
            double pr = hx * hz * xz;
            double ps = hx * (ez * xz + dz * xw);
            double gr = hz * (ex * xz + dx * uz);
            double gs = ex * ez * xz + ex * dz * xw + dx * ez * uz + dx * dz * uw;
            double pm = hx * xa;
            double gm = ex * xa + dx * ua;
            double pa = hx * xb;
            double ga = ex * xb + dx * ub;
            double rm = hz * za;
            double sm = ez * za + dz * wa;
            double ra = hz * zb;
            double sa = ez * zb + dz * wb;
            double lp = hx * qx + onX[at7 + 3];
            double lg = ex * qx + dx * qu + onX[at7 + 4];
            double lr = hz * qz + onZ[at7 + 3];
            double ls = ez * qz + dz * qw + onZ[at7 + 4];
            double goX = ex * fx + dx * fu + onX[at7 + 6];
            double goZ = ez * fz + dz * fw + onZ[at7 + 6];
            fx = hx * fx + onX[at7 + 5];
            fz = hz * fz + onZ[at7 + 5];
            double kx = keepsX[t] ? 1.0 : 0.0;
            double kz = keepsZ[t] ? 1.0 : 0.0;
            fu = kx * goX;
            fw = kz * goZ;
            boolean moves = t < high;
            double nx = moves ? -RAD * thrustZ[t] : 0.0;
            double nz = moves ? RAD * thrustX[t] : 0.0;
            double hp = pm + nx * pg + nz * ps;
            double hu = kx * (gm + nx * gg + nz * gs);
            double hr = rm + nz * rs + nx * gr;
            double hw = kz * (sm + nz * ss + nx * gs);
            xx = pp;
            xu = kx * pg;
            xz = pr;
            xw = kz * ps;
            uu = kx * gg;
            uz = kx * gr;
            uw = kx * kz * gs;
            zz = rr;
            zw = kz * rs;
            ww = kz * ss;
            qx = lp;
            qu = kx * lg;
            qz = lr;
            qw = kz * ls;
            if (!moves) {
                xa = 0.0;
                xb = 0.0;
                ua = 0.0;
                ub = 0.0;
                za = 0.0;
                zb = 0.0;
                wa = 0.0;
                wb = 0.0;
                continue;
            }
            double bends = -RAD * RAD * (thrustX[t] * goX + thrustZ[t] * goZ);
            double mm = aa + 2.0 * (nx * gm + nz * sm) + nx * nx * gg + nz * nz * ss + 2.0 * nx * nz * gs + diagonal[t] + firmer + (bends > 0.0 ? bends : 0.0);
            double ha = ab + nx * ga + nz * sa - (t > 0 ? second[t - 1] : 0.0);
            double hb = evens[t];
            double lm = qa + nx * lg + nz * ls - pullOn[t];
            double one = 1.0 / mm;
            double rp = hp * one;
            double ru = hu * one;
            double rz = hr * one;
            double rw = hw * one;
            double ro = ha * one;
            double rb = hb * one;
            int at8 = 7 * t;
            rule[at8] = rp;
            rule[at8 + 1] = ru;
            rule[at8 + 2] = rz;
            rule[at8 + 3] = rw;
            rule[at8 + 4] = ro;
            rule[at8 + 5] = rb;
            rule[at8 + 6] = lm * one;
            aa = bb - ha * ro;
            ab = -ha * rb;
            bb = -hb * rb;
            xa = pa - hp * ro;
            ua = kx * ga - hu * ro;
            za = ra - hr * ro;
            wa = kz * sa - hw * ro;
            xb = -hp * rb;
            ub = -hu * rb;
            zb = -hr * rb;
            wb = -hw * rb;
            xx -= hp * rp;
            xu -= hp * ru;
            xz -= hp * rz;
            xw -= hp * rw;
            uu -= hu * ru;
            uz -= hu * rz;
            uw -= hu * rw;
            zz -= hr * rz;
            zw -= hr * rw;
            ww -= hw * rw;
            qa = qb - lm * ro;
            qb = -lm * rb;
            qx -= lm * rp;
            qu -= lm * ru;
            qz -= lm * rz;
            qw -= lm * rw;
        }
        double[] out = move;
        Arrays.fill(out, 0, low, 0.0);
        Arrays.fill(out, high, size, 0.0);
        double px = 0.0;
        double vx = 0.0;
        double pz = 0.0;
        double vz = 0.0;
        double a = 0.0;
        double b = 0.0;
        for (int t = low; t < high; t++) {
            int at8 = 7 * t;
            double m = -(rule[at8] * px + rule[at8 + 1] * vx + rule[at8 + 2] * pz + rule[at8 + 3] * vz + rule[at8 + 4] * a + rule[at8 + 5] * b + rule[at8 + 6]);
            out[t] = m;
            b = a;
            a = m;
            double slowX = rungs && at.clamped[0][t] ? 0.0 : model.slows[t];
            double slowZ = rungs && at.clamped[1][t] ? 0.0 : model.slows[t];
            double goX = slowX * ((keepsX[t] ? vx : 0.0) - RAD * thrustZ[t] * m);
            double goZ = slowZ * ((keepsZ[t] ? vz : 0.0) + RAD * thrustX[t] * m);
            boolean wallX = model.hit[0][t] != 0;
            boolean wallZ = model.hit[1][t] != 0;
            px = wallX ? 0.0 : model.stuck[0][t] ? px : px + goX;
            pz = wallZ ? 0.0 : model.stuck[1][t] ? pz : pz + goZ;
            vx = wallX ? 0.0 : model.drag[t] * goX;
            vz = wallZ ? 0.0 : model.drag[t] * goZ;
        }
    }

    private final double[] forces;
    private static final int FLIPS = Integer.getInteger("pkc.dual.flipped", 3);
    private boolean[][] frozen;
    private boolean[][] pins;
    private int[][] flipped;
    private boolean freely;

    private static final double STIFFEST = Double.parseDouble(System.getProperty("pkc.dual.stiffest", "1e10"));
    private static final boolean SHIFTS = !"false".equals(System.getProperty("pkc.dual.shifts"));
    private double[] shift;

    private void shifts(double by) {
        for (int k = 0; k < all; k++) {
            shift[k] = Math.max(0.0, at.miss[k]) * by;
        }
        walk(thrustX, thrustZ, at, 1.0, Double.POSITIVE_INFINITY);
    }

    private void freeze() {
        frozen = new boolean[][]{at.keeps[0].clone(), at.keeps[1].clone()};
        pins = new boolean[2][n];
        flipped = new int[2][n];
        rows();
        shift = new double[all];
        walk(thrustX, thrustZ, at, 1.0, Double.POSITIVE_INFINITY);
    }

    private boolean flips() {
        boolean any = false;
        for (boolean again = true; again; ) {
            again = false;
            freely = true;
            walk(thrustX, thrustZ, next, 1.0, Double.POSITIVE_INFINITY);
            freely = false;
            for (int i = 0; i < 2; i++) {
                for (int t = low; t < n; t++) {
                    if (next.keeps[i][t] != frozen[i][t] && ++flipped[i][t] > FLIPS) {
                        pins[i][t] = true;
                        again = true;
                    }
                }
            }
            if (!again) {
                for (int i = 0; i < 2; i++) {
                    any |= !Arrays.equals(next.keeps[i], frozen[i]);
                    System.arraycopy(next.keeps[i], 0, frozen[i], 0, n);
                }
            }
            any |= again;
        }
        if (any) {
            walk(thrustX, thrustZ, at, 1.0, Double.POSITIVE_INFINITY);
        }
        return any;
    }

    private boolean go(double[] yaw, double[] stiffs, int steps, double bar) {
        if (styled && AHEAD > 0 && bar >= SOFTEST) {
            return goes(yaw, stiffs, steps);
        }
        boolean barred = bar < SOFTEST;
        double damping = 1.0e-3;
        for (int stage = 0; stage < stiffs.length; stage++) {
            double stiff = stiffs[stage];
            double cost = smooth + stiff * at.over;
            double[] lost = LOST[Math.min(stage, LOST.length - 1)];
            for (int step = 0; step < steps; step++) {
                if (barred && cost - bar > lost[Math.min(step, lost.length - 1)]) {
                    return false;
                }
                int count = gather(stiff, false);
                boolean gained = false;
                double shrink = 1.0;
                double pred = 0.0;
                double drop = 0.0;
                for (int tries = 0; tries < 5 && !gained; tries++) {
                    if (tries == 0 || tries > 2) {
                        solve(count, 2.0 * stiff, damping);
                        double most = most();
                        shrink = most > FARTHEST ? FARTHEST / most : 1.0;
                        pred = dot(pullOn, move, low, high);
                        if (tries == 0 && barred && cost - HOPE * pred > bar) {
                            return false;
                        }
                    } else {
                        shrink *= SHORTER;
                    }
                    double now = advance(shrink, stiff, cost - 1.0e-9);
                    if (now < cost - 1.0e-9) {
                        drop = cost - now;
                        cost = now;
                        swap();
                        for (int t = 0; t < n; t++) {
                            yaw[t] += shrink * move[t];
                        }
                        damping = Math.max(1.0e-6, damping * 0.2);
                        gained = true;
                    } else {
                        damping = tries < 2 ? damping : Math.max(1.0e-3, damping) * 10.0;
                    }
                }
                if (!gained || drop < enough * cost) {
                    break;
                }
            }
            if (cost > bar) {
                return false;
            }
        }
        return true;
    }

    private double most() {
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            double far = Math.abs(move[t]);
            if (far > most) {
                most = far;
            }
        }
        return most;
    }

    private void begin(double[] yaw, int[] set) {
        boolean fast = model.sprintsAtStart;
        double before = start;
        for (int t = 0; t < n; t++) {
            int key = 2 * set[t] + (fast ? 1 : 0);
            if (knownYaw[t] != yaw[t] || knownSet[t] != key) {
                model.thrust(t, yaw[t], set[t], fast, two);
                knownYaw[t] = yaw[t];
                knownSet[t] = key;
                knownX[t] = two[0];
                knownZ[t] = two[1];
            }
            thrustX[t] = knownX[t];
            thrustZ[t] = knownZ[t];
            turn[t] = PlanCalm.wrap(yaw[t] - before);
            before = yaw[t];
            fast = model.sprintsAfter(t, set[t], fast);
        }
        turn[n] = Double.isNaN(after) ? 0.0 : PlanCalm.wrap(after - before);
        rows();
        smooth = turns(turn, root);
        walk(thrustX, thrustZ, at, 1.0, Double.POSITIVE_INFINITY);
    }

    private void rows() {
        rows = model.count;
        all = guarded || frozen != null ? rows + 2 * n : rows;
        if (active.length < all) {
            int size = all + 16;
            active = new int[size];
            spot = new int[size];
        }
        if (at.miss.length < all) {
            at.miss = new double[active.length];
        }
        if (next.miss.length < all) {
            next.miss = new double[active.length];
        }
        for (int k = 0; k < rows; k++) {
            spot[k] = model.kind[k] == PlanCalmModel.PLACE ? model.axis[k] * (n + 1) + model.tick[k] : -1;
        }
    }

    private void swap() {
        double[] old = thrustX;
        thrustX = nextX;
        nextX = old;
        old = thrustZ;
        thrustZ = nextZ;
        nextZ = old;
        old = turn;
        turn = nextTurn;
        nextTurn = old;
        old = root;
        root = nextRoot;
        nextRoot = old;
        Spots spots = at;
        at = next;
        next = spots;
        smooth = nextSmooth;
    }

    private double advance(double scale, double stiff, double most) {
        RunGroup.check();
        double[] m = move;
        double[] x = thrustX;
        double[] z = thrustZ;
        double[] toX = nextX;
        double[] toZ = nextZ;
        double[] from = turn;
        double[] to = nextTurn;
        double angle = scale * RAD;
        int size = n;
        for (int t = 0; t < size; t++) {
            double a = m[t] * angle;
            double q = a * a;
            double sin = a * (1.0 + q * (-1.0 / 6.0 + q * (1.0 / 120.0 + q * (-1.0 / 5040.0 + q * (1.0 / 362880.0
                    + q * (-1.0 / 39916800.0 + q * (1.0 / 6227020800.0 - q * (1.0 / 1307674368000.0))))))));
            double cos = 1.0 + q * (-0.5 + q * (1.0 / 24.0 + q * (-1.0 / 720.0 + q * (1.0 / 40320.0
                    + q * (-1.0 / 3628800.0 + q * (1.0 / 479001600.0 + q * (-1.0 / 87178291200.0 + q * (1.0 / 20922789888000.0))))))));
            toX[t] = x[t] * cos - z[t] * sin;
            toZ[t] = z[t] * cos + x[t] * sin;
        }
        to[0] = from[0] + scale * m[0];
        for (int t = 1; t < size; t++) {
            to[t] = from[t] + scale * (m[t] - m[t - 1]);
        }
        for (int t = 0; t < size; t++) {
            if (Math.abs(to[t]) > 180.0) {
                to[t] = PlanCalm.wrap(to[t]);
            }
        }
        to[size] = Double.isNaN(after) ? 0.0 : PlanCalm.wrap(from[size] - scale * m[size - 1]);
        walk(toX, toZ, next, stiff, most);
        double missed = stiff * next.over;
        if (missed >= most) {
            return missed;
        }
        nextSmooth = turns(to, nextRoot);
        return nextSmooth + missed;
    }

    boolean styled;
    private int low;
    private int high;

    void window(int first, int until) {
        low = first;
        high = until;
    }
    static final double SQUARE = Double.parseDouble(System.getProperty("pkc.dual.square", "0.012"));
    static final double TRAVEL = Double.parseDouble(System.getProperty("pkc.dual.travel", "0.15"));
    static final double JERK = Double.parseDouble(System.getProperty("pkc.dual.jerk", "0.024"));
    static final double CHANGE = Double.parseDouble(System.getProperty("pkc.dual.change", "0.6"));
    static final double HEAVY = Double.parseDouble(System.getProperty("pkc.dual.heavy", "0.04"));
    static final double HEAVY_FROM = 30.0;
    private static final double EDGE = 1.0;

    private double styles(double[] d, double[] r) {
        double sum = 0.0;
        double before = 0.0;
        for (int t = 0; t < n; t++) {
            double v = d[t];
            double far = Math.sqrt(v * v + EDGE);
            r[t] = far;
            if (still != null && still[t] || way != null && way[t] * v < 0.0) {
                sum += PlanCalm.PIN * v * v;
            } else {
                double over = Math.max(0.0, Math.abs(v) - HEAVY_FROM);
                sum += SQUARE * v * v + TRAVEL * (far - 1.0) + HEAVY * over * over;
            }
            double change = v - before;
            sum += JERK * change * change + CHANGE * (Math.sqrt(change * change + EDGE) - 1.0);
            before = v;
        }
        return sum;
    }

    private void styles() {
        double[] d = turn;
        double before = 0.0;
        for (int t = 0; t < n; t++) {
            double v = d[t];
            if (still != null && still[t] || way != null && way[t] * v < 0.0) {
                weighed[t] = 2.0 * PlanCalm.PIN;
            } else {
                double far = Math.abs(v);
                weighed[t] = 2.0 * SQUARE + TRAVEL / root[t] + (far > HEAVY_FROM ? 2.0 * HEAVY * (far - HEAVY_FROM) / far : 0.0);
            }
            double change = v - before;
            evens[t] = 2.0 * JERK + CHANGE / Math.sqrt(change * change + EDGE);
            evenPull[t] = evens[t] * change;
            before = v;
        }
        evens[n] = 0.0;
        evens[n + 1] = 0.0;
        evenPull[n] = 0.0;
        evenPull[n + 1] = 0.0;
    }

    private double turns(double[] d, double[] r) {
        if (styled) {
            return styles(d, r);
        }
        double[] out = terms;
        double edge = soft;
        double edge2 = edge * edge;
        int size = n;
        for (int t = 0; t < size; t++) {
            double v = d[t];
            double over = Math.abs(v) - PlanCalm.KNEE;
            double wild = Math.abs(v) - PlanCalm.BAR;
            over = 0.5 * (over + Math.abs(over));
            wild = 0.5 * (wild + Math.abs(wild));
            double far = Math.sqrt(v * v + edge2);
            r[t] = far;
            out[t] = far - edge + PlanCalm.STEEP * over * over + PlanCalm.WILD * wild * wild;
        }
        if (still != null) {
            for (int t = 0; t < n; t++) {
                if (still[t]) {
                    out[t] = PlanCalm.PIN * d[t] * d[t];
                }
            }
        }
        double[] only = way;
        if (only != null) {
            for (int t = 0; t < n; t++) {
                if (only[t] * d[t] < 0.0) {
                    out[t] = PlanCalm.PIN * d[t] * d[t];
                }
            }
        }
        double sum = 0.0;
        for (int t = 0; t < size; t++) {
            sum += out[t];
        }
        if (!Double.isNaN(after)) {
            r[size] = Math.sqrt(d[size] * d[size] + edge2);
            sum += r[size] - edge + PlanCalm.steep(d[size]);
        }
        sum += EvenTurn.cost(d, size);
        return PlanCalm.CROWD > 0.0 ? sum + PlanCalm.crowd(d, size) : sum;
    }

    private void crowd(double[] d, double[] r, double[] w) {
        int size = n;
        int wide = PlanCalm.CROWD_TICKS;
        double sum = 0.0;
        double price = 0.0;
        for (int t = 0; t < size + wide - 1; t++) {
            sum += t < size ? Math.abs(d[t]) : 0.0;
            sum -= t >= wide ? Math.abs(d[t - wide]) : 0.0;
            crowds[t] = 2.0 * PlanCalm.CROWD * Math.max(0.0, sum - PlanCalm.CROWD_EASE);
        }
        for (int t = 0; t < wide - 1; t++) {
            price += crowds[t];
        }
        for (int t = 0; t < size; t++) {
            price += crowds[t + wide - 1];
            w[t] += Math.max(0.0, price) / r[t];
            price -= crowds[t];
        }
    }

    private void walk(double[] x, double[] z, Spots out, double stiff, double most) {
        if (model.held != null || gates != null || rungs || frozen != null) {
            walk(x, 0, out);
            walk(z, 1, out);
        } else {
            stride(x, z, out);
        }
        double[] miss = out.miss;
        double[] sign = model.sign;
        double[] limit = model.limit;
        double[] place = out.place;
        int[] where = spot;
        double sum = 0.0;
        for (int k = 0; k < rows; k++) {
            int index = where[k];
            double spot = index >= 0 ? place[index] : spot(model.kind[k], model.axis[k], model.tick[k], out);
            double m = limit[k] + sign[k] * spot;
            if (index >= 0 && m > 0.0 && Math.abs(spot - model.rest[k]) < PlanCalmModel.SAME
                    && out.goes[model.axis[k]][model.tick[k] - 1] == 0.0) {
                m = 0.0;
            } else if (shift != null) {
                m += shift[k];
            }
            miss[k] = m;
            if (m > 0.0) {
                sum += m * m;
                if (stiff * sum >= most) {
                    break;
                }
            }
        }
        for (int k = rows; k < all; k++) {
            sum += miss[k] > 0.0 ? miss[k] * miss[k] : 0.0;
        }
        out.over = sum;
    }

    private double spot(int kind, int i, int t, Spots out) {
        double move = out.goes[i][t];
        double goes = model.slows[t] * (out.clamped[i][t] ? Math.signum(move) * PlanCalmModel.RUNG_SPEED : move);
        return kind == PlanCalmModel.RAW ? out.place[i * (n + 1) + t] + goes
                : kind == PlanCalmModel.REACH ? out.place[i * (n + 1) + t + 1] + model.drag[t] * goes + model.kick[i][t] : move;
    }

    private void stride(double[] thrustsX, double[] thrustsZ, Spots out) {
        double[] place = out.place;
        double[] goesX = out.goes[0];
        double[] goesZ = out.goes[1];
        boolean[] keepsX = out.keeps[0];
        boolean[] keepsZ = out.keeps[1];
        double[] pushX = model.push[0];
        double[] pushZ = model.push[1];
        double[] kickX = model.kick[0];
        double[] kickZ = model.kick[1];
        double[] trimX = model.trim[0];
        double[] trimZ = model.trim[1];
        double[] biasX = model.bias[0];
        double[] biasZ = model.bias[1];
        int[] hitX = model.hit[0];
        int[] hitZ = model.hit[1];
        double[] drag = model.drag;
        double x = model.trace[0].posX;
        double z = model.trace[0].posZ;
        double speedX = model.trace[0].motionX;
        double speedZ = model.trace[0].motionZ;
        int size = n;
        int beside = size + 1;
        place[0] = x;
        place[beside] = z;
        for (int t = 0; t < size; t++) {
            speedX += pushX[t];
            speedZ += pushZ[t];
            boolean keepX = Math.abs(speedX) >= model.inertia;
            boolean keepZ = Math.abs(speedZ) >= model.inertia;
            keepsX[t] = keepX;
            keepsZ[t] = keepZ;
            double moveX = keepX ? speedX + thrustsX[t] : thrustsX[t];
            double moveZ = keepZ ? speedZ + thrustsZ[t] : thrustsZ[t];
            goesX[t] = moveX;
            goesZ[t] = moveZ;
            double slip = drag[t];
            if (hitX[t] != 0) {
                x = model.wall[0][t];
                speedX = 0.0;
            } else {
                x += moveX + trimX[t] + biasX[t];
                speedX = slip * moveX + kickX[t];
            }
            if (hitZ[t] != 0) {
                z = model.wall[1][t];
                speedZ = 0.0;
            } else {
                z += moveZ + trimZ[t] + biasZ[t];
                speedZ = slip * moveZ + kickZ[t];
            }
            place[t + 1] = x;
            place[beside + t + 1] = z;
        }
    }

    private void walk(double[] thrust, int i, Spots out) {
        double[] place = out.place;
        int line = i * (n + 1);
        double[] moves = out.goes[i];
        double[] push = model.push[i];
        double[] drag = model.drag;
        double[] slows = model.slows;
        double[] kick = model.kick[i];
        double[] trim = model.trim[i];
        boolean[] stays = model.stuck[i];
        double[] bias = model.bias[i];
        double[] wall = model.wall[i];
        int[] hit = model.hit[i];
        boolean[] rung = model.rung;
        boolean[] held = gates != null ? gates[i] : model.held == null ? null : model.held[i];
        boolean[] keep = out.keeps[i];
        boolean[] clamped = out.clamped[i];
        double p = i == 0 ? model.trace[0].posX : model.trace[0].posZ;
        double speed = i == 0 ? model.trace[0].motionX : model.trace[0].motionZ;
        place[line] = p;
        for (int t = 0; t < n; t++) {
            speed += push[t];
            boolean keeps = frozen != null && (!freely || pins[i][t]) ? frozen[i][t] : held != null ? held[t] : Math.abs(speed) >= model.inertia;
            double goes = keeps ? speed + thrust[t] : thrust[t];
            keep[t] = keeps;
            moves[t] = goes;
            if (frozen != null) {
                out.miss[rows + i * n + t] = !pins[i][t] || PlanKeysRelax.shut(model, i, t) ? 0.0 : PlanKeysRelax.slip(model.inertia, speed, keeps, drag[t - 1]) + (shift == null ? 0.0 : shift[rows + i * n + t]);
                out.ways[i][t] = keeps == speed < 0.0 ? 1.0 : -1.0;
            } else if (guarded) {
                out.miss[rows + i * n + t] = PlanKeysRelax.shut(model, i, t) ? 0.0 : PlanKeysRelax.slip(model.inertia, speed, keeps, drag[t - 1]);
                out.ways[i][t] = keeps == speed < 0.0 ? 1.0 : -1.0;
            }
            boolean stuck = rung[t] && Math.abs(goes) > PlanCalmModel.RUNG_SPEED;
            clamped[t] = stuck;
            if (stuck) {
                goes = Math.signum(goes) * PlanCalmModel.RUNG_SPEED;
            }
            goes *= slows[t];
            if (hit[t] != 0) {
                p = wall[t];
                speed = 0.0;
            } else {
                p += stays[t] ? 0.0 : goes + trim[t] + bias[t];
                speed = drag[t] * goes + kick[t];
            }
            place[line + t + 1] = p;
        }
    }

    private static final int AHEAD = Integer.getInteger("pkc.dual.ahead", 5);
    private boolean[] taken = new boolean[0];
    private double[] sees = new double[0];
    private final double[][] goesBy;
    private final double[][] placeBy;

    private boolean ahead(boolean onlyMore) {
        if (sees.length < rows) {
            sees = new double[rows + 16];
        }
        for (int i = 0; i < 2; i++) {
            double[] across = i == 0 ? thrustZ : thrustX;
            double way = i == 0 ? -RAD : RAD;
            double[] go = goesBy[i];
            double[] to = placeBy[i];
            boolean[] keeps = at.keeps[i];
            boolean[] clamped = at.clamped[i];
            boolean[] stays = model.stuck[i];
            int[] hit = model.hit[i];
            double speed = 0.0;
            double p = 0.0;
            to[low] = 0.0;
            for (int t = low; t < n; t++) {
                double by = (keeps[t] ? speed : 0.0) + way * across[t] * move[t];
                go[t] = by;
                by = rungs && clamped[t] ? 0.0 : by * model.slows[t];
                if (hit[t] != 0) {
                    p = 0.0;
                    speed = 0.0;
                } else {
                    p += stays[t] ? 0.0 : by;
                    speed = model.drag[t] * by;
                }
                to[t + 1] = p;
            }
        }
        boolean changed = false;
        double[] miss = at.miss;
        for (int k = 0; k < rows; k++) {
            int t = model.tick[k];
            if (t < low) {
                continue;
            }
            int i = model.axis[k];
            int kind = model.kind[k];
            double by;
            if (kind == PlanCalmModel.PLACE) {
                by = placeBy[i][t];
            } else {
                double go = goesBy[i][t];
                double slow = rungs && at.clamped[i][t] ? 0.0 : go * model.slows[t];
                by = kind == PlanCalmModel.RAW ? placeBy[i][t] + slow : kind == PlanCalmModel.REACH ? placeBy[i][t + 1] + model.drag[t] * slow : go;
            }
            double now = miss[k] + model.sign[k] * by;
            boolean takes = now > 0.0 || onlyMore && taken[k];
            sees[k] = Math.max(0.0, now);
            changed |= takes != taken[k];
            taken[k] = takes;
        }
        return changed;
    }

    private int gather(double stiff, boolean known) {
        smooths();
        return active(stiff, known);
    }

    private void smooths() {
        RunGroup.check();
        double[] d = turn;
        double[] r = root;
        double[] w = weighed;
        double[] pull = pullOf;
        int size = n;
        if (styled) {
            styles();
        } else {
            for (int t = 0; t < size; t++) {
                w[t] = 1.0 / r[t];
            }
            for (int t = 0; t < size; t++) {
                double far = Math.abs(d[t]);
                if (far > PlanCalm.KNEE) {
                    w[t] += 2.0 * (PlanCalm.STEEP * (far - PlanCalm.KNEE) + PlanCalm.WILD * Math.max(0.0, far - PlanCalm.BAR)) / far;
                }
            }
            if (PlanCalm.CROWD > 0.0) {
                crowd(d, r, w);
            }
            if (still != null) {
                for (int t = 0; t < size; t++) {
                    if (still[t]) {
                        w[t] = 2.0 * PlanCalm.PIN;
                    }
                }
            }
            if (way != null) {
                for (int t = 0; t < size; t++) {
                    if (way[t] * d[t] < 0.0) {
                        w[t] = 2.0 * PlanCalm.PIN;
                    }
                }
            }
        }
        if (!Double.isNaN(after)) {
            double far = Math.abs(d[size]);
            w[size] = 1.0 / r[size] + (far > PlanCalm.KNEE ? 2.0 * (PlanCalm.STEEP * (far - PlanCalm.KNEE) + PlanCalm.WILD * Math.max(0.0, far - PlanCalm.BAR)) / far : 0.0);
            pull[size] = w[size] * d[size];
        }
        for (int t = 0; t < size; t++) {
            pull[t] = w[t] * d[t];
        }
        double[] on = pullOn;
        double[] diag = diagonal;
        for (int t = 0; t < size; t++) {
            on[t] = pull[t + 1] - pull[t];
            diag[t] = w[t + 1] + w[t];
        }
        if (!styled) {
            EvenTurn.weigh(d, size, evens, evenPull);
        }
        for (int t = 0; t < size; t++) {
            on[t] -= evenPull[t] - 2.0 * evenPull[t + 1] + evenPull[t + 2];
            diag[t] += evens[t] + 4.0 * evens[t + 1] + evens[t + 2];
            second[t] = w[t + 1] + 2.0 * (evens[t + 1] + evens[t + 2]);
        }
    }

    private int active(double stiff, boolean known) {
        int size = n;
        Arrays.fill(stiffOn, 0.0);
        int count = 0;
        double[] miss = at.miss;
        if (taken.length < rows) {
            taken = new boolean[rows + 16];
        }
        for (int k = 0; k < all; k++) {
            boolean takes = known && k < rows ? taken[k] : miss[k] > 0.0;
            takes &= low == 0 || k >= rows || model.tick[k] >= low;
            if (k < rows) {
                taken[k] = takes;
            }
            if (takes) {
                active[count++] = k;
            }
        }
        looked = known;
        if (lines.length < count) {
            int room = count + 8;
            lines = new double[room][n];
            through = new double[room][n];
            scaled = new double[room][n];
            small = new double[room][room];
            weight = new double[room];
            ends = new int[room];
            lead = new int[room];
        }
        double[] drag = model.drag;
        for (int i = 0; i < 2; i++) {
            double[] to = carried[i];
            boolean[] keeps = at.keeps[i];
            boolean[] clamped = at.clamped[i];
            for (int t = 0; t < size - 1; t++) {
                to[t] = keeps[t + 1] && !clamped[t + 1] ? drag[t] : 0.0;
            }
        }
        if (high == n) {
            for (int j = 0; j < count; j++) {
                slope(active[j], j, stiff, miss[active[j]], false);
            }
            return count;
        }
        int lone = 0;
        int groups = 0;
        for (int j = 0; j < count; j++) {
            int k = active[j];
            boolean gate = k >= rows;
            int i = gate ? (k - rows) / n : model.axis[k];
            int tick = gate ? (k - rows) % n - 1 : model.tick[k];
            if (gate || tick < high) {
                slope(k, lone++, stiff, miss[k], false);
                continue;
            }
            int bin = Math.min(GROUPS - 1, (tick - high) / GROUP_TICKS);
            int key = 2 * (2 * bin + (model.kind[k] == PlanCalmModel.MOVE ? 1 : 0)) + i;
            int g = 0;
            while (g < groups && (groupKey[g] != key || groupOpen[g] != opened[i][tick])) {
                g++;
            }
            if (g < groups) {
                slope(k, groupLine[g], stiff, miss[k], true);
                groupSize[g]++;
            } else if (g == groupKey.length) {
                slope(k, lone++, stiff, miss[k], false);
            } else {
                groupKey[g] = key;
                groupOpen[g] = opened[i][tick];
                groupLine[g] = lone;
                groupSize[g] = 1;
                groups++;
                slope(k, lone++, stiff, miss[k], false);
            }
        }
        for (int g = 0; g < groups; g++) {
            if (groupSize[g] > 1) {
                double by = 1.0 / Math.sqrt(groupSize[g]);
                double[] line = lines[groupLine[g]];
                for (int t = low; t < high; t++) {
                    line[t] *= by;
                }
            }
        }
        return lone;
    }

    private static final int GROUPS = 4;
    private static final int GROUP_TICKS = 4;
    private final int[] groupKey = new int[48];
    private final int[] groupOpen = new int[48];
    private final int[] groupLine = new int[48];
    private final int[] groupSize = new int[48];

    private boolean looked;

    private void slope(int k, int j, double stiff, double miss, boolean adds) {
        boolean gate = k >= rows;
        int i = gate ? (k - rows) / n : model.axis[k];
        int kind = gate ? PlanCalmModel.MOVE : model.kind[k];
        int tick = gate ? (k - rows) % n - 1 : model.tick[k];
        double[] gain = gains;
        double[] share = carried[i];
        double[] own = steps[i];
        int end = kind == PlanCalmModel.PLACE ? tick : tick + 1;
        int from = Math.max(low, opened[i][tick]);
        double place = kind == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double g = 0.0;
        int t = tick - 1;
        if (kind == PlanCalmModel.PLACE) {
            if (t >= from) {
                g = own[t];
                gain[t--] = g;
            }
        } else {
            g = kind == PlanCalmModel.REACH ? own[tick] + model.drag[tick] : kind == PlanCalmModel.RAW ? model.slows[tick] : 1.0;
            gain[tick] = g;
        }
        if (kind == PlanCalmModel.MOVE && t >= from && at.keeps[i][tick]) {
            g = model.drag[t];
            gain[t--] = g;
        }
        for (; t >= from; t--) {
            g = place * own[t] + share[t] * g;
            gain[t] = g;
        }
        if (rungs) {
            boolean[] clamped = at.clamped[i];
            for (int s = from; s < end; s++) {
                if (clamped[s] && (s < tick || kind != PlanCalmModel.MOVE)) {
                    gain[s] = 0.0;
                }
            }
        }
        end = Math.max(low, Math.min(end, high));
        ends[j] = end;
        double[] line = lines[j];
        double[] along = i == 0 ? thrustX : thrustZ;
        double[] across = i == 0 ? thrustZ : thrustX;
        double[] on = pullOn;
        double[] diag = diagonal;
        double[] firm = stiffOn;
        double unit = (gate ? at.ways[i][tick + 1] : model.sign[k]) * RAD;
        double way = i == 0 ? -unit : unit;
        double pull = 2.0 * stiff * miss;
        double bend = -0.5 * (gate || !looked ? pull : 2.0 * stiff * sees[k]) * unit * RAD;
        double twice = 2.0 * stiff;
        double under = adds ? unit * model.sign[lead[j]] : 1.0;
        if (!adds) {
            lead[j] = gate ? 0 : k;
            Arrays.fill(line, 0, from, 0.0);
        }
        for (int s = from; s < end; s++) {
            double v = way * gain[s] * across[s];
            double curve = bend * gain[s] * along[s];
            line[s] = adds ? line[s] + (under < 0.0 ? -v : v) : v;
            on[s] -= pull * v;
            diag[s] += curve + Math.abs(curve);
            firm[s] += twice * v * v;
        }
    }

    private void solve(int count, double stiff, double damping) {
        int size = high;
        int least = low;
        double[] diag = diagonal;
        double[] firm = stiffOn;
        double[] on = pullOn;
        double[] f = factor;
        double[] g = beyond;
        double[] inverse = pivot;
        double[] from = base;
        double grown = 1.0 + damping;
        double before = 0.0;
        double value = 0.0;
        double beyondValue = 0.0;
        for (int t = size - 1; t >= least; t--) {
            double beside = t == size - 1 ? 0.0 : second[t];
            double far = t < size - 2 ? -evens[t + 2] : 0.0;
            double farShare = t < size - 2 ? far * inverse[t + 2] : 0.0;
            beside += t < size - 2 ? far * f[t + 1] : 0.0;
            double share = beside * before;
            f[t] = share;
            g[t] = farShare;
            before = 1.0 / (diag[t] * grown + firmer + damping * firm[t] - share * beside - farShare * far);
            double now = on[t] + share * value + farShare * beyondValue;
            beyondValue = value;
            value = now;
            inverse[t] = before;
            from[t] = value;
        }
        for (int i = 0; i < count - 1; i += 2) {
            carry(i, i + 1);
        }
        if (count % 2 != 0) {
            carry(count - 1, count - 1);
        }
        for (int i = 0; i < count; i++) {
            double[] over = scaled[i];
            int end = ends[i];
            double[] row = small[i];
            for (int j = 0; j <= i; j++) {
                row[j] = dot(over, through[j], least, Math.min(end, ends[j]));
            }
            row[i] += 1.0 / stiff + 1.0e-14 * row[i];
            double sum = dot(over, from, least, end);
            for (int j = 0; j < i; j++) {
                double[] other = small[j];
                double left = row[j];
                for (int q = 0; q < j; q++) {
                    left -= row[q] * other[q];
                }
                left *= other[j];
                row[j] = left;
                sum -= left * weight[j];
            }
            double rest = row[i];
            for (int q = 0; q < i; q++) {
                rest -= row[q] * row[q];
            }
            rest = 1.0 / Math.sqrt(Math.max(rest, 1.0e-3 / stiff));
            row[i] = rest;
            weight[i] = sum * rest;
        }
        double[] out = move;
        Arrays.fill(out, 0, least, 0.0);
        Arrays.fill(out, size, n, 0.0);
        System.arraycopy(from, least, out, least, size - least);
        for (int i = count - 1; i >= 0; i--) {
            double v = weight[i];
            for (int q = i + 1; q < count; q++) {
                v -= small[q][i] * weight[q];
            }
            v *= small[i][i];
            weight[i] = v;
            double[] to = through[i];
            int end = ends[i];
            for (int t = least; t < end; t++) {
                out[t] -= to[t] * v;
            }
        }
        for (int t = least; t < size; t++) {
            out[t] = out[t] * inverse[t] + (t > least ? f[t - 1] * out[t - 1] : 0.0) + (t > least + 1 ? g[t - 2] * out[t - 2] : 0.0);
        }
    }

    private void carry(int i, int j) {
        int a = ends[i] >= ends[j] ? i : j;
        int b = i + j - a;
        double[] f = factor;
        double[] g = beyond;
        double[] inverse = pivot;
        double[] lineA = lines[a];
        double[] lineB = lines[b];
        double[] toA = through[a];
        double[] toB = through[b];
        double[] overA = scaled[a];
        double[] overB = scaled[b];
        double v = 0.0;
        double w = 0.0;
        double farV = 0.0;
        double farW = 0.0;
        int t = ends[a] - 1;
        for (int until = ends[b]; t >= until; t--) {
            double now = lineA[t] + f[t] * v + g[t] * farV;
            farV = v;
            v = now;
            toA[t] = v;
            overA[t] = v * inverse[t];
        }
        for (int least = low; t >= least; t--) {
            double share = f[t];
            double part = inverse[t];
            double beyondShare = g[t];
            double nowV = lineA[t] + share * v + beyondShare * farV;
            double nowW = lineB[t] + share * w + beyondShare * farW;
            farV = v;
            farW = w;
            v = nowV;
            w = nowW;
            toA[t] = v;
            toB[t] = w;
            overA[t] = v * part;
            overB[t] = w * part;
        }
    }

    private static double dot(double[] a, double[] b, int from, int size) {
        double p = 0.0;
        double q = 0.0;
        double r = 0.0;
        double s = 0.0;
        int i = from;
        for (; i < size - 3; i += 4) {
            p += a[i] * b[i];
            q += a[i + 1] * b[i + 1];
            r += a[i + 2] * b[i + 2];
            s += a[i + 3] * b[i + 3];
        }
        for (; i < size; i++) {
            p += a[i] * b[i];
        }
        return p + q + (r + s);
    }
}
