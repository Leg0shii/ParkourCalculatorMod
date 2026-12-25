package de.legoshi.parkourcalc.core.route.hop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class HopDesk {

    static final int MOST = 100;
    private static final double[] PARTS = {0.3, 0.15, 0.07, 0.03, 0.01, 0.003};
    private static final double START = 0.1;
    private static final double FINEST = 2.0e-8;
    private static final double SHARPER = 0.15;
    private static final double INSIDE = 0.97;
    private static final double WIDE = 3.0;
    private static final double CENTRED = 0.99;
    private static final double LEAN = 0.05;
    private static final double SETTLED = 1.0e-3;
    private static final double ROUND = 1.0e-14;
    private static final double PRESSED = 2.0e-5;
    private static final int MOST_STEPS = 80;
    private static final double NONE = Double.POSITIVE_INFINITY;

    int ticks;
    final double[] push = new double[MOST];
    final double[][] drag = new double[2][MOST];
    final double[][] more = new double[2][MOST];
    final double[][] pin = new double[2][MOST];
    final double[][] toward = new double[2][MOST];
    final double[][] cap = new double[2][MOST];
    final double[][] edge = new double[2][MOST];
    final double[][] side = new double[2][MOST];
    final double[][] low = new double[2][MOST + 1];
    final double[][] high = new double[2][MOST + 1];
    final double[][] nextLow = new double[2][MOST + 1];
    final double[][] nextHigh = new double[2][MOST + 1];
    final double[][] at = new double[2][MOST + 1];
    final double[][] speed = new double[2][MOST + 1];
    final double[][] input = new double[2][MOST];
    final double[][] aim = new double[2][MOST];
    final double[][] chord = new double[2][MOST];
    final double[] far = new double[MOST];
    final double[][] worth = new double[2][MOST + 1];
    boolean refuted;
    double margin;
    private double weight;
    long steps;

    private final double[][] gain = new double[MOST][10];
    private final double[][] rest = new double[MOST][2];
    private final double[] p = new double[25];
    private final double[] q = new double[5];
    private final double[][] turn = new double[2][MOST];
    private final double[][] lows = new double[2][MOST + 1];
    private final double[][] highs = new double[2][MOST + 1];
    private final double[][] pasts = new double[2][MOST];
    private final double[][] nextLows = new double[2][MOST + 1];
    private final double[][] nextHighs = new double[2][MOST + 1];

    void clear(int count) {
        ticks = count;
        Arrays.fill(far, 0, count, Double.NaN);
        for (int axis = 0; axis < 2; axis++) {
            Arrays.fill(more[axis], 0, count, 0.0);
            Arrays.fill(pin[axis], 0, count, Double.NaN);
            Arrays.fill(cap[axis], 0, count, Double.NaN);
            Arrays.fill(edge[axis], 0, count, Double.NaN);
            Arrays.fill(low[axis], 0, count + 1, -NONE);
            Arrays.fill(high[axis], 0, count + 1, NONE);
            Arrays.fill(nextLow[axis], 0, count + 1, -NONE);
            Arrays.fill(nextHigh[axis], 0, count + 1, NONE);
        }
    }

    void weigh() {
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 0; i <= ticks; i++) {
                lows[axis][i] = i > 0 && low[axis][i] > -NONE ? 1.0 / (at[axis][i] - low[axis][i] - margin) : 0.0;
                highs[axis][i] = i > 0 && high[axis][i] < NONE ? 1.0 / (high[axis][i] - at[axis][i] - margin) : 0.0;
                double next = at[axis][i] + speed[axis][i];
                nextLows[axis][i] = i > 0 && nextLow[axis][i] > -NONE ? 1.0 / (next - nextLow[axis][i] - margin) : 0.0;
                nextHighs[axis][i] = i > 0 && nextHigh[axis][i] < NONE ? 1.0 / (nextHigh[axis][i] - next - margin) : 0.0;
                if (i < ticks) {
                    pasts[axis][i] = pushes(axis, i) ? 1.0 / (past(axis, i) - margin) : 0.0;
                }
            }
        }
    }

    double bound() {
        double all = 0.0;
        double sum = 0.0;
        double[] byAt = new double[2];
        double[] bySpeed = new double[2];
        for (int i = ticks; i >= 0; i--) {
            double square = 0.0;
            for (int axis = 0; axis < 2; axis++) {
                if (i < ticks) {
                    double edged = pushes(axis, i) ? pasts[axis][i] : 0.0;
                    double by = edged * way(axis, i);
                    all += edged;
                    double pushed = by;
                    if (pinned(axis, i)) {
                        sum += byAt[axis] * pin[axis][i] - by * pin[axis][i] - edged * PRESSED;
                        byAt[axis] = by;
                    } else {
                        double carried = byAt[axis] + drag[axis][i] * bySpeed[axis];
                        sum -= edged == 0.0 ? 0.0 : by * edge[axis][i];
                        if (capped(axis, i)) {
                            sum += carried * cap[axis][i];
                        } else {
                            pushed += carried;
                        }
                    }
                    sum += pushed * more[axis][i];
                    bySpeed[axis] = pushed;
                    square += pushed * pushed * push[i] * push[i];
                }
                if (i > 0 && low[axis][i] > -NONE) {
                    all += lows[axis][i];
                    sum -= lows[axis][i] * low[axis][i];
                    byAt[axis] += lows[axis][i];
                }
                if (i > 0 && high[axis][i] < NONE) {
                    all += highs[axis][i];
                    sum += highs[axis][i] * high[axis][i];
                    byAt[axis] -= highs[axis][i];
                }
                if (nextLows[axis][i] > 0.0) {
                    all += nextLows[axis][i];
                    sum -= nextLows[axis][i] * nextLow[axis][i];
                    byAt[axis] += nextLows[axis][i];
                    bySpeed[axis] += nextLows[axis][i];
                }
                if (nextHighs[axis][i] > 0.0) {
                    all += nextHighs[axis][i];
                    sum += nextHighs[axis][i] * nextHigh[axis][i];
                    byAt[axis] -= nextHighs[axis][i];
                    bySpeed[axis] -= nextHighs[axis][i];
                }
            }
            sum += Math.sqrt(square);
            worth[0][i] = bySpeed[0];
            worth[1][i] = bySpeed[1];
        }
        for (int i = 0; i <= ticks; i++) {
            worth[0][i] /= all;
            worth[1][i] /= all;
        }
        for (int axis = 0; axis < 2; axis++) {
            sum += byAt[axis] * at[axis][0] + bySpeed[axis] * speed[axis][0];
        }
        weight = all;
        return all > 0.0 ? sum / all : NONE;
    }

    double[][] proof(double least) {
        double[][][] all = {lows, highs, pasts, nextLows, nextHighs};
        double[][][] kept = new double[all.length][2][];
        double top = 0.0;
        for (int k = 0; k < all.length; k++) {
            for (int axis = 0; axis < 2; axis++) {
                kept[k][axis] = Arrays.copyOf(all[k][axis], ticks + 1 < all[k][axis].length ? ticks + 1 : all[k][axis].length);
                for (int i = 0; i <= ticks; i++) {
                    top = Math.max(top, weight(kept, k, axis, i));
                }
            }
        }
        boolean holds = false;
        for (int part = 0; part < PARTS.length && !holds; part++) {
            for (int k = 0; k < all.length; k++) {
                for (int axis = 0; axis < 2; axis++) {
                    for (int i = 0; i <= ticks; i++) {
                        all[k][axis][i] = weight(kept, k, axis, i) < PARTS[part] * top ? 0.0 : kept[k][axis][i];
                    }
                }
            }
            holds = bound() < least;
        }
        if (!holds) {
            return null;
        }
        for (int i = ticks; i >= 0; i--) {
            for (int k = 0; k < all.length; k++) {
                for (int axis = 0; axis < 2; axis++) {
                    double was = weight(all, k, axis, i);
                    if (was > 0.0) {
                        all[k][axis][i] = 0.0;
                        all[k][axis][i] = bound() < least ? 0.0 : was;
                    }
                }
            }
        }
        double spare = least - bound();
        List<double[]> out = new ArrayList<double[]>();
        double last = 0.0;
        for (int i = 0; i <= ticks; i++) {
            for (int axis = 0; axis < 2; axis++) {
                if (weight(all, 0, axis, i) > 0.0) {
                    out.add(new double[]{axis, i, 1.0, low[axis][i] - spare});
                    last = Math.max(last, i);
                }
                if (weight(all, 1, axis, i) > 0.0) {
                    out.add(new double[]{axis, i, -1.0, -high[axis][i] - spare});
                    last = Math.max(last, i);
                }
                last = weight(all, 2, axis, i) > 0.0 ? Math.max(last, i + 1) : last;
                last = weight(all, 3, axis, i) + weight(all, 4, axis, i) > 0.0 ? Math.max(last, i) : last;
            }
        }
        out.add(0, new double[]{last});
        return out.toArray(new double[0][]);
    }

    private double weight(double[][][] all, int k, int axis, int i) {
        if (k == 2 ? i >= ticks || !pushes(axis, i) : i == 0) {
            return 0.0;
        }
        return k == 0 && low[axis][i] == -NONE || k == 1 && high[axis][i] == NONE || k == 3 && nextLow[axis][i] == -NONE || k == 4 && nextHigh[axis][i] == NONE ? 0.0 : all[k][axis][i];
    }

    boolean widest(double most, double enough, double least) {
        refuted = false;
        for (int i = 0; i < ticks; i++) {
            for (int axis = 0; axis < 2; axis++) {
                input[axis][i] = arced(i) ? chord[axis][i] * (1.0 + far[i]) * 0.5 : 0.0;
            }
        }
        roll();
        margin = Math.min(most, slack()) - 1.0;
        int limits = 1 + 2 * ticks;
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 1; i <= ticks; i++) {
                limits += (pushes(axis, i - 1) ? 1 : 0) + (low[axis][i] > -NONE ? 1 : 0) + (high[axis][i] < NONE ? 1 : 0);
            }
        }
        double mu = START;
        for (int step = 0; step < MOST_STEPS; step++) {
            double moved = step(mu, most, 0.0, true);
            if (margin >= enough) {
                return true;
            }
            if (moved != moved) {
                break;
            }
            weigh();
            double bound = bound();
            if (bound < least) {
                refuted = true;
                return false;
            }
            double lid = 1.0 / (most - margin);
            bound = weight > 0.0 ? (weight * bound + lid * most) / (weight + lid) : most;
            if (moved > CENTRED && bound - margin < WIDE * mu * limits) {
                if (mu <= FINEST) {
                    break;
                }
                mu *= SHARPER;
            }
        }
        return margin >= least;
    }

    void lean(double kept, double finest) {
        margin = kept;
        double mu = LEAN * SETTLED;
        for (int step = 0; step < MOST_STEPS; step++) {
            double moved = step(mu, NONE, LEAN, false);
            if (moved != moved) {
                return;
            }
            if (moved > CENTRED) {
                if (mu <= finest) {
                    return;
                }
                mu *= SHARPER;
            }
        }
    }

    private boolean arced(int i) {
        return far[i] == far[i];
    }

    private double inside(int i) {
        return chord[0][i] * input[0][i] + chord[1][i] * input[1][i] - far[i];
    }

    private boolean capped(int axis, int i) {
        return cap[axis][i] == cap[axis][i];
    }

    void roll() {
        for (int axis = 0; axis < 2; axis++) {
            double[] x = at[axis];
            double[] v = speed[axis];
            for (int i = 0; i < ticks; i++) {
                if (pinned(axis, i)) {
                    x[i + 1] = pin[axis][i];
                    v[i + 1] = 0.0;
                } else {
                    double w = capped(axis, i) ? cap[axis][i] : v[i] + push[i] * input[axis][i] + more[axis][i];
                    x[i + 1] = x[i] + w;
                    v[i + 1] = w * drag[axis][i];
                }
            }
        }
    }

    private boolean pinned(int axis, int i) {
        return pin[axis][i] == pin[axis][i];
    }

    private boolean pushes(int axis, int i) {
        return pinned(axis, i) || edge[axis][i] == edge[axis][i];
    }

    private double way(int axis, int i) {
        return pinned(axis, i) ? toward[axis][i] : side[axis][i];
    }

    private double past(int axis, int i) {
        if (!pinned(axis, i)) {
            return (speed[axis][i] + push[i] * input[axis][i] + more[axis][i] - edge[axis][i]) * way(axis, i);
        }
        return (at[axis][i] + speed[axis][i] + push[i] * input[axis][i] + more[axis][i] - pin[axis][i]) * toward[axis][i] - PRESSED;
    }

    double slack() {
        double out = NONE;
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 0; i < ticks; i++) {
                out = pushes(axis, i) ? Math.min(out, past(axis, i)) : out;
            }
            for (int i = 1; i <= ticks; i++) {
                out = Math.min(out, Math.min(at[axis][i] - low[axis][i], high[axis][i] - at[axis][i]));
                double next = at[axis][i] + speed[axis][i];
                out = Math.min(out, Math.min(next - nextLow[axis][i], nextHigh[axis][i] - next));
            }
        }
        return out;
    }

    private void state(int i, double mu, boolean moves) {
        for (int axis = 0; axis < 2; axis++) {
            next(axis, nextLow[axis][i], -1.0, i, mu, moves);
            next(axis, nextHigh[axis][i], 1.0, i, mu, moves);
            double least = low[axis][i];
            double most = high[axis][i];
            if (least > -NONE) {
                double r = 1.0 / (at[axis][i] - least - margin);
                double g = mu * r;
                double h = g * r;
                q[axis] -= g;
                p[axis * 6] += h;
                if (moves) {
                    q[4] += g;
                    p[axis * 5 + 4] -= h;
                    p[20 + axis] -= h;
                    p[24] += h;
                }
            }
            if (most < NONE) {
                double r = 1.0 / (most - at[axis][i] - margin);
                double g = mu * r;
                double h = g * r;
                q[axis] += g;
                p[axis * 6] += h;
                if (moves) {
                    q[4] += g;
                    p[axis * 5 + 4] += h;
                    p[20 + axis] += h;
                    p[24] += h;
                }
            }
        }
    }

    private void next(int axis, double limit, double sign, int i, double mu, boolean moves) {
        if (Math.abs(limit) == NONE) {
            return;
        }
        double r = 1.0 / (sign * (limit - at[axis][i] - speed[axis][i]) - margin);
        double g = mu * r;
        double h = g * r;
        for (int a = axis; a < 4; a += 2) {
            q[a] += sign * g;
            for (int b = axis; b < 4; b += 2) {
                p[a * 5 + b] += h;
            }
            if (moves) {
                p[a * 5 + 4] += sign * h;
                p[20 + a] += sign * h;
            }
        }
        if (moves) {
            q[4] += g;
            p[24] += h;
        }
    }

    private double step(double mu, double most, double lean, boolean moves) {
        steps++;
        Arrays.fill(p, 0.0);
        Arrays.fill(q, 0.0);
        if (moves) {
            double r = 1.0 / (most - margin);
            q[4] += mu * r - 1.0;
            p[24] += mu * r * r;
        }
        state(ticks, mu, moves);
        for (int i = ticks - 1; i >= 0; i--) {
            back(i, mu, lean, moves);
            if (i > 0) {
                state(i, mu, moves);
            }
        }
        double up = moves ? -q[4] / p[24] : 0.0;
        return forward(up, most);
    }

    private void back(int i, double mu, double lean, boolean moves) {
        double ux = input[0][i];
        double uz = input[1][i];
        double t = 1.0 / Math.max(ROUND, 1.0 - ux * ux - uz * uz);
        double g = 2.0 * mu * t;
        double h = 2.0 * g * t;
        double hx = g + h * ux * ux;
        double hz = g + h * uz * uz;
        double hc = h * ux * uz;
        double gx = g * ux - (lean > 0.0 ? lean * aim[0][i] : 0.0);
        double gz = g * uz - (lean > 0.0 ? lean * aim[1][i] : 0.0);
        if (arced(i)) {
            double r = 1.0 / inside(i);
            double w = mu * r * r;
            gx -= mu * r * chord[0][i];
            gz -= mu * r * chord[1][i];
            hx += w * chord[0][i] * chord[0][i];
            hz += w * chord[1][i] * chord[1][i];
            hc += w * chord[0][i] * chord[1][i];
        }
        boolean freeX = !pinned(0, i);
        boolean freeZ = !pinned(1, i);
        double wayX = way(0, i);
        double wayZ = way(1, i);
        double cross = moves ? 1.0 : 0.0;
        double tx = 0.0;
        double wx = 0.0;
        double tz = 0.0;
        double wz = 0.0;
        if (pushes(0, i)) {
            double r = 1.0 / (past(0, i) - margin);
            tx = mu * r * wayX;
            wx = mu * r * r;
            gx -= tx * push[i];
            hx += wx * push[i] * push[i];
        }
        if (pushes(1, i)) {
            double r = 1.0 / (past(1, i) - margin);
            tz = mu * r * wayZ;
            wz = mu * r * r;
            gz -= tz * push[i];
            hz += wz * push[i] * push[i];
        }
        double ax = wx > 0.0 ? -wx * wayX * cross : 0.0;
        double az = wz > 0.0 ? -wz * wayZ * cross : 0.0;
        double fx = drag[0][i];
        double fz = drag[1][i];
        double c = push[i];
        double b0 = p[0] + fx * p[10];
        double b1 = p[1] + fx * p[11];
        double b2 = p[2] + fx * p[12];
        double b3 = p[3] + fx * p[13];
        double b4 = p[4] + fx * p[14];
        double d0 = p[5] + fz * p[15];
        double d1 = p[6] + fz * p[16];
        double d2 = p[7] + fz * p[17];
        double d3 = p[8] + fz * p[18];
        double d4 = p[9] + fz * p[19];
        double kx = freeX ? 1.0 : 0.0;
        double kz = freeZ ? 1.0 : 0.0;
        double ex = 1.0 - kx;
        double ez = 1.0 - kz;
        double lx = freeX && !capped(0, i) ? 1.0 : 0.0;
        double lz = freeZ && !capped(1, i) ? 1.0 : 0.0;
        double cx = c * lx;
        double cz = c * lz;
        double xx = b0 + fx * b2;
        double xz = b1 + fz * b3;
        double zz = d1 + fz * d3;
        double sx = q[0] + fx * q[2];
        double sz = q[1] + fz * q[3];
        double m00 = hx + cx * cx * xx;
        double m01 = hc + cx * cz * xz;
        double m11 = hz + cz * cz * zz;
        double[] k = gain[i];
        double g0 = cx * b0 * kx + c * wx * ex;
        double g1 = cx * b1 * kz;
        double g2 = cx * xx * lx + c * wx;
        double g3 = cx * xz * lz;
        double g4 = cx * b4 + c * ax;
        double e0 = cz * d0 * kx;
        double e1 = cz * d1 * kz + c * wz * ez;
        double e2 = cz * xz * lx;
        double e3 = cz * zz * lz + c * wz;
        double e4 = cz * d4 + c * az;
        double r0 = gx + cx * sx;
        double r1 = gz + cz * sz;
        double det = 1.0 / (m00 * m11 - m01 * m01);
        double i00 = -m11 * det;
        double i01 = m01 * det;
        double i11 = -m00 * det;
        k[0] = i00 * g0 + i01 * e0;
        k[1] = i00 * g1 + i01 * e1;
        k[2] = i00 * g2 + i01 * e2;
        k[3] = i00 * g3 + i01 * e3;
        k[4] = i00 * g4 + i01 * e4;
        k[5] = i01 * g0 + i11 * e0;
        k[6] = i01 * g1 + i11 * e1;
        k[7] = i01 * g2 + i11 * e2;
        k[8] = i01 * g3 + i11 * e3;
        k[9] = i01 * g4 + i11 * e4;
        double k0 = i00 * r0 + i01 * r1;
        double k1 = i01 * r0 + i11 * r1;
        rest[i][0] = k0;
        rest[i][1] = k1;
        double p00 = kx * p[0] + wx * ex;
        double p01 = kx * kz * p[1];
        double p02 = kx * lx * b0 + wx * ex;
        double p03 = kx * lz * d0;
        double p04 = kx * p[4] + ax * ex;
        double p11 = kz * p[6] + wz * ez;
        double p12 = lx * kz * b1;
        double p13 = kz * lz * d1 + wz * ez;
        double p14 = kz * p[9] + az * ez;
        double p22 = lx * xx + wx;
        double p23 = lx * lz * xz;
        double p24 = lx * b4 + ax;
        double p33 = lz * zz + wz;
        double p34 = lz * d4 + az;
        double p44 = p[24] + (wx + wz) * cross;
        double q4 = q[4] + g4 * k0 + e4 * k1 + (tx == 0.0 ? 0.0 : tx * wayX) * cross + (tz == 0.0 ? 0.0 : tz * wayZ) * cross;
        set(0, 0, p00 + g0 * k[0] + e0 * k[5]);
        set(0, 1, p01 + g0 * k[1] + e0 * k[6]);
        set(0, 2, p02 + g0 * k[2] + e0 * k[7]);
        set(0, 3, p03 + g0 * k[3] + e0 * k[8]);
        set(0, 4, p04 + g0 * k[4] + e0 * k[9]);
        set(1, 1, p11 + g1 * k[1] + e1 * k[6]);
        set(1, 2, p12 + g1 * k[2] + e1 * k[7]);
        set(1, 3, p13 + g1 * k[3] + e1 * k[8]);
        set(1, 4, p14 + g1 * k[4] + e1 * k[9]);
        set(2, 2, p22 + g2 * k[2] + e2 * k[7]);
        set(2, 3, p23 + g2 * k[3] + e2 * k[8]);
        set(2, 4, p24 + g2 * k[4] + e2 * k[9]);
        set(3, 3, p33 + g3 * k[3] + e3 * k[8]);
        set(3, 4, p34 + g3 * k[4] + e3 * k[9]);
        set(4, 4, p44 + g4 * k[4] + e4 * k[9]);
        double q0 = kx * q[0] + g0 * k0 + e0 * k1 - tx * ex;
        double q1 = kz * q[1] + g1 * k0 + e1 * k1 - tz * ez;
        q[2] = lx * sx + g2 * k0 + e2 * k1 - tx;
        q[3] = lz * sz + g3 * k0 + e3 * k1 - tz;
        q[0] = q0;
        q[1] = q1;
        q[4] = q4;
    }

    private void set(int i, int j, double v) {
        p[i * 5 + j] = v;
        p[j * 5 + i] = v;
    }

    private double forward(double up, double most) {
        double x = 0.0;
        double z = 0.0;
        double vx = 0.0;
        double vz = 0.0;
        double sum = up;
        double longest = up > 0.0 ? (most - margin) / up : NONE;
        for (int i = 0; i < ticks; i++) {
            double[] k = gain[i];
            double tx = rest[i][0] + k[0] * x + k[1] * z + k[2] * vx + k[3] * vz + k[4] * up;
            double tz = rest[i][1] + k[5] * x + k[6] * z + k[7] * vx + k[8] * vz + k[9] * up;
            turn[0][i] = tx;
            turn[1][i] = tz;
            double ux = input[0][i];
            double uz = input[1][i];
            double tt = tx * tx + tz * tz;
            double ut = ux * tx + uz * tz;
            sum += tt;
            double left = Math.max(ROUND, 1.0 - ux * ux - uz * uz);
            if (tt > 0.0) {
                double root = Math.sqrt(ut * ut + tt * left);
                longest = Math.min(longest, ut > 0.0 ? left / (ut + root) : (root - ut) / tt);
            }
            if (arced(i)) {
                double in = chord[0][i] * tx + chord[1][i] * tz;
                longest = in < 0.0 ? Math.min(longest, inside(i) / -in) : longest;
            }
            longest = Math.min(longest, pressed(0, i, x + vx + push[i] * tx, vx + push[i] * tx, up));
            longest = Math.min(longest, pressed(1, i, z + vz + push[i] * tz, vz + push[i] * tz, up));
            double wx = capped(0, i) ? 0.0 : vx + push[i] * tx;
            double wz = capped(1, i) ? 0.0 : vz + push[i] * tz;
            x = pinned(0, i) ? 0.0 : x + wx;
            z = pinned(1, i) ? 0.0 : z + wz;
            vx = pinned(0, i) ? 0.0 : wx * drag[0][i];
            vz = pinned(1, i) ? 0.0 : wz * drag[1][i];
            longest = Math.min(longest, room(low[0][i + 1], high[0][i + 1], at[0][i + 1], x, up));
            longest = Math.min(longest, room(low[1][i + 1], high[1][i + 1], at[1][i + 1], z, up));
            longest = Math.min(longest, room(nextLow[0][i + 1], nextHigh[0][i + 1], at[0][i + 1] + speed[0][i + 1], x + vx, up));
            longest = Math.min(longest, room(nextLow[1][i + 1], nextHigh[1][i + 1], at[1][i + 1] + speed[1][i + 1], z + vz, up));
        }
        double part = Math.min(1.0, INSIDE * longest);
        if (!(sum + part < NONE)) {
            return Double.NaN;
        }
        for (int i = 0; i < ticks; i++) {
            input[0][i] += part * turn[0][i];
            input[1][i] += part * turn[1][i];
        }
        margin += part * up;
        roll();
        return part;
    }

    private double pressed(int axis, int i, double to, double by, double up) {
        if (!pushes(axis, i)) {
            return NONE;
        }
        double way = (pinned(axis, i) ? to : by) * way(axis, i) - up;
        return way < 0.0 ? (past(axis, i) - margin) / -way : NONE;
    }

    private double room(double least, double most, double now, double by, double up) {
        double out = NONE;
        if (least > -NONE && by - up < 0.0) {
            out = (now - least - margin) / (up - by);
        }
        if (most < NONE && -by - up < 0.0) {
            out = Math.min(out, (most - now - margin) / (up + by));
        }
        return out;
    }
}
