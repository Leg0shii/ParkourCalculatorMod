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
    private double[] weight = new double[0];
    private double[][] lines = new double[0][];
    private double[][] through = new double[0][];
    private double[][] scaled = new double[0][];
    private double[][] small = new double[0][];
    private double soft;
    private boolean[] still;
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

    private boolean go(double[] yaw, double[] stiffs, int steps, double bar) {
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
                int count = gather(stiff);
                boolean gained = false;
                double shrink = 1.0;
                double pred = 0.0;
                double drop = 0.0;
                for (int tries = 0; tries < 5 && !gained; tries++) {
                    if (tries == 0 || tries > 2) {
                        solve(count, 2.0 * stiff, damping);
                        double most = most();
                        shrink = most > FARTHEST ? FARTHEST / most : 1.0;
                        pred = dot(pullOn, move, n);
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
        all = guarded ? rows + 2 * n : rows;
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

    private double turns(double[] d, double[] r) {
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
        if (model.held != null || gates != null || rungs) {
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
            boolean keeps = held != null ? held[t] : Math.abs(speed) >= model.inertia;
            double goes = keeps ? speed + thrust[t] : thrust[t];
            keep[t] = keeps;
            moves[t] = goes;
            if (guarded) {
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

    private int gather(double stiff) {
        RunGroup.check();
        double[] d = turn;
        double[] r = root;
        double[] w = weighed;
        double[] pull = pullOf;
        int size = n;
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
        EvenTurn.weigh(d, size, evens, evenPull);
        for (int t = 0; t < size; t++) {
            on[t] -= evenPull[t] - 2.0 * evenPull[t + 1] + evenPull[t + 2];
            diag[t] += evens[t] + 4.0 * evens[t + 1] + evens[t + 2];
            second[t] = w[t + 1] + 2.0 * (evens[t + 1] + evens[t + 2]);
        }
        Arrays.fill(stiffOn, 0.0);
        int count = 0;
        double[] miss = at.miss;
        for (int k = 0; k < all; k++) {
            if (miss[k] > 0.0) {
                active[count++] = k;
            }
        }
        if (lines.length < count) {
            int room = count + 8;
            lines = new double[room][n];
            through = new double[room][n];
            scaled = new double[room][n];
            small = new double[room][room];
            weight = new double[room];
            ends = new int[room];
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
        for (int j = 0; j < count; j++) {
            slope(active[j], j, stiff, miss[active[j]]);
        }
        return count;
    }

    private void slope(int k, int j, double stiff, double miss) {
        boolean gate = k >= rows;
        int i = gate ? (k - rows) / n : model.axis[k];
        int kind = gate ? PlanCalmModel.MOVE : model.kind[k];
        int tick = gate ? (k - rows) % n - 1 : model.tick[k];
        double[] gain = gains;
        double[] share = carried[i];
        double[] own = steps[i];
        int end = kind == PlanCalmModel.PLACE ? tick : tick + 1;
        int from = opened[i][tick];
        ends[j] = end;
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
        double[] line = lines[j];
        double[] along = i == 0 ? thrustX : thrustZ;
        double[] across = i == 0 ? thrustZ : thrustX;
        double[] on = pullOn;
        double[] diag = diagonal;
        double[] firm = stiffOn;
        double unit = (gate ? at.ways[i][tick + 1] : model.sign[k]) * RAD;
        double way = i == 0 ? -unit : unit;
        double pull = 2.0 * stiff * miss;
        double bend = -0.5 * pull * unit * RAD;
        double twice = 2.0 * stiff;
        Arrays.fill(line, 0, from, 0.0);
        for (int s = from; s < end; s++) {
            double v = way * gain[s] * across[s];
            double curve = bend * gain[s] * along[s];
            line[s] = v;
            on[s] -= pull * v;
            diag[s] += curve + Math.abs(curve);
            firm[s] += twice * v * v;
        }
    }

    private void solve(int count, double stiff, double damping) {
        int size = n;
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
        for (int t = size - 1; t >= 0; t--) {
            double beside = t == size - 1 ? 0.0 : second[t];
            double far = t < size - 2 ? -evens[t + 2] : 0.0;
            double farShare = t < size - 2 ? far * inverse[t + 2] : 0.0;
            beside += t < size - 2 ? far * f[t + 1] : 0.0;
            double share = beside * before;
            f[t] = share;
            g[t] = farShare;
            before = 1.0 / (diag[t] * grown + damping * firm[t] - share * beside - farShare * far);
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
                row[j] = dot(over, through[j], Math.min(end, ends[j]));
            }
            row[i] += 1.0 / stiff + 1.0e-14 * row[i];
            double sum = dot(over, from, end);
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
        System.arraycopy(from, 0, out, 0, size);
        for (int i = count - 1; i >= 0; i--) {
            double v = weight[i];
            for (int q = i + 1; q < count; q++) {
                v -= small[q][i] * weight[q];
            }
            v *= small[i][i];
            weight[i] = v;
            double[] to = through[i];
            int end = ends[i];
            for (int t = 0; t < end; t++) {
                out[t] -= to[t] * v;
            }
        }
        for (int t = 0; t < size; t++) {
            out[t] = out[t] * inverse[t] + (t > 0 ? f[t - 1] * out[t - 1] : 0.0) + (t > 1 ? g[t - 2] * out[t - 2] : 0.0);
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
        for (; t >= 0; t--) {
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

    private static double dot(double[] a, double[] b, int size) {
        double p = 0.0;
        double q = 0.0;
        double r = 0.0;
        double s = 0.0;
        int i = 0;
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
