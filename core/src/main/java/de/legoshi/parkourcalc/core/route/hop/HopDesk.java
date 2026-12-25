package de.legoshi.parkourcalc.core.route.hop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class HopDesk {

    static final int MOST = 100;
    private static final double[] PARTS = {0.3, 0.15, 0.07, 0.03, 0.01, 0.003};
    private static final double START = 0.1;
    private static final double INSIDE = 0.97;
    private static final double CENTRED = 0.9;
    private static final double CALM = 0.1;
    private static final double ROUGH = 0.5;
    private static final double LEAN = 0.05;
    private static final double SETTLED = 1.0e-3;
    private static final double SURE = 1.0e-3;
    private static final double SAME = 1.0e-8;
    private static final double ROUND = 1.0e-14;
    private static final double PRESSED = 2.0e-5;
    private static final int MOST_STEPS = 50;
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
    long steps;

    private static final class Row {
        int axis;
        double onAt;
        double onSpeed;
        double onInput;
        double sign;
        double limit;
        double room;
        double by;
        double force;
    }

    private final Row[] rows = new Row[10 * MOST + 10];
    private final int[] first = new int[MOST + 2];
    private final int[] free = new int[MOST + 1];
    private final double[][] gain = new double[MOST][12];
    private final double[][] turn = new double[2][MOST];
    private final double[] round = new double[MOST];
    private final double[] arc = new double[MOST];
    private double lid;
    private double up;
    private double part;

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

    private void list() {
        int count = 0;
        for (int i = 0; i <= ticks; i++) {
            first[i] = count;
            for (int axis = 0; axis < 2; axis++) {
                if (i < ticks && pinned(axis, i)) {
                    row(count++, axis, 1.0, 1.0, push[i], toward[axis][i], pin[axis][i] - more[axis][i] + toward[axis][i] * PRESSED);
                } else if (i < ticks && edge[axis][i] == edge[axis][i]) {
                    row(count++, axis, 0.0, 1.0, push[i], side[axis][i], edge[axis][i] - more[axis][i]);
                }
            }
            free[i] = count;
            for (int axis = 0; axis < 2 && i > 0; axis++) {
                count = pair(count, axis, 0.0, low[axis][i], high[axis][i]);
                count = pair(count, axis, 1.0, nextLow[axis][i], nextHigh[axis][i]);
            }
        }
        first[ticks + 1] = count;
    }

    private int pair(int count, int axis, double onSpeed, double least, double most) {
        int out = count;
        if (least > -NONE) {
            row(out++, axis, 1.0, onSpeed, 0.0, 1.0, least);
        }
        if (most < NONE) {
            row(out++, axis, 1.0, onSpeed, 0.0, -1.0, most);
        }
        return out;
    }

    private void row(int k, int axis, double onAt, double onSpeed, double onInput, double sign, double limit) {
        Row row = rows[k] == null ? new Row() : rows[k];
        rows[k] = row;
        row.axis = axis;
        row.onAt = onAt;
        row.onSpeed = onSpeed;
        row.onInput = onInput;
        row.sign = sign;
        row.limit = limit;
    }

    private double rooms() {
        double least = NONE;
        for (int i = 0; i <= ticks; i++) {
            for (int k = first[i]; k < first[i + 1]; k++) {
                Row row = rows[k];
                double value = row.onAt * at[row.axis][i] + row.onSpeed * speed[row.axis][i] + (i < ticks ? row.onInput * input[row.axis][i] : 0.0);
                row.room = row.sign * (value - row.limit);
                least = Math.min(least, row.room);
            }
        }
        return least;
    }

    double bound() {
        double all = 0.0;
        double sum = 0.0;
        double atX = 0.0;
        double atZ = 0.0;
        double speedX = 0.0;
        double speedZ = 0.0;
        for (int i = ticks; i >= 0; i--) {
            double inX = 0.0;
            double inZ = 0.0;
            if (i < ticks) {
                double byX = atX + drag[0][i] * speedX;
                double byZ = atZ + drag[1][i] * speedZ;
                sum += pinned(0, i) ? atX * pin[0][i] : capped(0, i) ? byX * cap[0][i] : byX * more[0][i];
                sum += pinned(1, i) ? atZ * pin[1][i] : capped(1, i) ? byZ * cap[1][i] : byZ * more[1][i];
                speedX = pinned(0, i) || capped(0, i) ? 0.0 : byX;
                speedZ = pinned(1, i) || capped(1, i) ? 0.0 : byZ;
                atX = pinned(0, i) ? 0.0 : atX;
                atZ = pinned(1, i) ? 0.0 : atZ;
                inX = speedX * push[i];
                inZ = speedZ * push[i];
            }
            for (int k = first[i]; k < first[i + 1]; k++) {
                Row row = rows[k];
                double by = row.force * row.sign;
                all += row.force;
                sum -= by * row.limit;
                if (row.axis == 0) {
                    atX += by * row.onAt;
                    speedX += by * row.onSpeed;
                    inX += by * row.onInput;
                } else {
                    atZ += by * row.onAt;
                    speedZ += by * row.onSpeed;
                    inZ += by * row.onInput;
                }
            }
            if (i < ticks && arced(i)) {
                inX += arc[i] * chord[0][i];
                inZ += arc[i] * chord[1][i];
                sum -= arc[i] * far[i];
            }
            sum += Math.sqrt(inX * inX + inZ * inZ);
            worth[0][i] = speedX;
            worth[1][i] = speedZ;
        }
        for (int i = 0; i <= ticks; i++) {
            worth[0][i] /= all;
            worth[1][i] /= all;
        }
        sum += atX * at[0][0] + speedX * speed[0][0] + atZ * at[1][0] + speedZ * speed[1][0];
        return all > 0.0 ? sum / all : NONE;
    }

    double[][] proof(double least) {
        Arrays.fill(arc, 0, ticks, 0.0);
        int count = first[ticks + 1];
        double[] kept = new double[count];
        double top = 0.0;
        for (int k = 0; k < count; k++) {
            kept[k] = rows[k].force;
            top = Math.max(top, kept[k]);
        }
        boolean holds = false;
        for (int part = 0; part < PARTS.length && !holds; part++) {
            for (int k = 0; k < count; k++) {
                rows[k].force = kept[k] < PARTS[part] * top ? 0.0 : kept[k];
            }
            holds = bound() < least;
        }
        if (!holds) {
            return null;
        }
        for (int k = count - 1; k >= 0; k--) {
            double was = rows[k].force;
            if (was > 0.0) {
                rows[k].force = 0.0;
                rows[k].force = bound() < least ? 0.0 : was;
            }
        }
        double spare = least - bound();
        List<double[]> out = new ArrayList<double[]>();
        double last = 0.0;
        for (int i = 0; i <= ticks; i++) {
            for (int k = first[i]; k < first[i + 1]; k++) {
                Row row = rows[k];
                if (row.force > 0.0) {
                    last = Math.max(last, k < free[i] ? i + 1 : i);
                    if (k >= free[i] && row.onSpeed == 0.0) {
                        out.add(new double[]{row.axis, i, row.sign, row.sign * row.limit - spare});
                    }
                }
            }
        }
        out.add(0, new double[]{last});
        return out.toArray(new double[0][]);
    }

    boolean widest(double most, double enough, double least) {
        refuted = false;
        for (int i = 0; i < ticks; i++) {
            for (int axis = 0; axis < 2; axis++) {
                input[axis][i] = arced(i) ? chord[axis][i] * (1.0 + far[i]) * 0.5 : 0.0;
            }
        }
        roll();
        list();
        margin = Math.min(most, rooms()) - 1.0;
        spread(START, most);
        double best = NONE;
        double share = CALM;
        for (int step = 0; step < MOST_STEPS; step++) {
            steps++;
            back(share * gap(most), 0.0, most);
            double moved = forward(share * gap(most), most, true);
            if (margin >= enough) {
                return true;
            }
            if (moved != moved) {
                break;
            }
            best = Math.min(best, bound());
            if (best < least) {
                refuted = true;
                return false;
            }
            if (Math.min(best, most) - margin < Math.max(SAME, SURE * Math.abs(margin))) {
                break;
            }
            share = moved > CENTRED ? CALM : ROUGH;
        }
        return margin >= least;
    }

    void lean(double kept, double finest) {
        margin = kept;
        list();
        rooms();
        spread(LEAN * SETTLED, NONE);
        double share = 1.0;
        for (int step = 0; step < MOST_STEPS; step++) {
            steps++;
            double mu = Math.max(finest, share * gap(NONE));
            back(mu, LEAN, NONE);
            double moved = forward(mu, NONE, false);
            if (moved != moved || moved > CENTRED && mu <= finest) {
                return;
            }
            share = moved > CENTRED ? CALM : ROUGH;
        }
    }

    private void spread(double mu, double most) {
        for (int k = 0; k < first[ticks + 1]; k++) {
            rows[k].force = mu / (rows[k].room - margin);
        }
        for (int i = 0; i < ticks; i++) {
            round[i] = mu / left(i);
            arc[i] = arced(i) ? mu / inside(i) : 0.0;
        }
        lid = mu / (most - margin);
    }

    private double gap(double most) {
        int count = first[ticks + 1];
        double sum = 0.0;
        for (int k = 0; k < count; k++) {
            sum += rows[k].force * (rows[k].room - margin);
        }
        for (int i = 0; i < ticks; i++) {
            sum += round[i] * left(i);
            count++;
            if (arced(i)) {
                sum += arc[i] * inside(i);
                count++;
            }
        }
        if (most < NONE) {
            sum += lid * (most - margin);
            count++;
        }
        return sum / count;
    }

    private double left(int i) {
        return Math.max(ROUND, 1.0 - input[0][i] * input[0][i] - input[1][i] * input[1][i]);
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

    private void back(double mu, double lean, double most) {
        double xx = 0.0;
        double xz = 0.0;
        double xa = 0.0;
        double xb = 0.0;
        double xm = 0.0;
        double zz = 0.0;
        double za = 0.0;
        double zb = 0.0;
        double zm = 0.0;
        double aa = 0.0;
        double ab = 0.0;
        double am = 0.0;
        double bb = 0.0;
        double bm = 0.0;
        double mm = most < NONE ? lid / (most - margin) : 0.0;
        double qx = 0.0;
        double qz = 0.0;
        double qa = 0.0;
        double qb = 0.0;
        double qm = most < NONE ? mu / (most - margin) - 1.0 : -1.0;
        for (int i = ticks; i >= 0; i--) {
            double huu = 0.0;
            double huw = 0.0;
            double hww = 0.0;
            double ru = 0.0;
            double rw = 0.0;
            double ux = 0.0;
            double uz = 0.0;
            double ua = 0.0;
            double ub = 0.0;
            double um = 0.0;
            double wx = 0.0;
            double wz = 0.0;
            double wa = 0.0;
            double wb = 0.0;
            double wm = 0.0;
            if (i < ticks) {
                double kx = pinned(0, i) ? 0.0 : 1.0;
                double kz = pinned(1, i) ? 0.0 : 1.0;
                double lx = capped(0, i) ? 0.0 : kx;
                double lz = capped(1, i) ? 0.0 : kz;
                double fx = drag[0][i];
                double fz = drag[1][i];
                double c = push[i];
                double nxa = lx * (xx + fx * xa);
                double nza = lx * kz * (xz + fx * za);
                double nxb = lz * kx * (xz + fz * xb);
                double nzb = lz * (zz + fz * zb);
                double nab = lx * lz * (xz + fz * xb + fx * (za + fz * ab));
                aa = lx * (xx + fx * (2.0 * xa + fx * aa));
                bb = lz * (zz + fz * (2.0 * zb + fz * bb));
                am = lx * (xm + fx * am);
                bm = lz * (zm + fz * bm);
                qa = lx * (qx + fx * qa);
                qb = lz * (qz + fz * qb);
                ab = nab;
                xa = nxa;
                za = nza;
                xb = nxb;
                zb = nzb;
                xx *= kx;
                xz *= kx * kz;
                xm *= kx;
                zz *= kz;
                zm *= kz;
                qx *= kx;
                qz *= kz;
                ux = c * xa;
                uz = c * za;
                ua = c * aa;
                ub = c * ab;
                um = c * am;
                wx = c * xb;
                wz = c * zb;
                wa = c * ab;
                wb = c * bb;
                wm = c * bm;
                ru = c * qa;
                rw = c * qb;
                double x = input[0][i];
                double z = input[1][i];
                double t = 1.0 / left(i);
                double g = 2.0 * mu * t;
                double h = 4.0 * round[i] * t;
                huu = c * ua + 2.0 * round[i] + h * x * x;
                huw = c * ub + h * x * z;
                hww = c * wb + 2.0 * round[i] + h * z * z;
                ru += g * x;
                rw += g * z;
                if (lean > 0.0) {
                    ru -= lean * aim[0][i];
                    rw -= lean * aim[1][i];
                }
                if (arced(i)) {
                    double r = 1.0 / inside(i);
                    double w = arc[i] * r;
                    ru -= mu * r * chord[0][i];
                    rw -= mu * r * chord[1][i];
                    huu += w * chord[0][i] * chord[0][i];
                    huw += w * chord[0][i] * chord[1][i];
                    hww += w * chord[1][i] * chord[1][i];
                }
            }
            for (int k = first[i]; k < first[i + 1]; k++) {
                Row row = rows[k];
                double r = 1.0 / (row.room - margin);
                double g = mu * r * row.sign;
                double h = row.force * r;
                double n = -h * row.sign;
                double onX = row.onAt;
                double onV = row.onSpeed;
                double onU = row.onInput;
                mm += h;
                qm += mu * r;
                if (row.axis == 0) {
                    xx += h * onX;
                    xa += h * onX * onV;
                    aa += h * onV;
                    xm += n * onX;
                    am += n * onV;
                    qx -= g * onX;
                    qa -= g * onV;
                    if (onU > 0.0) {
                        ux += h * onU * onX;
                        ua += h * onU;
                        um += n * onU;
                        huu += h * onU * onU;
                        ru -= g * onU;
                    }
                } else {
                    zz += h * onX;
                    zb += h * onX * onV;
                    bb += h * onV;
                    zm += n * onX;
                    bm += n * onV;
                    qz -= g * onX;
                    qb -= g * onV;
                    if (onU > 0.0) {
                        wz += h * onU * onX;
                        wb += h * onU;
                        wm += n * onU;
                        hww += h * onU * onU;
                        rw -= g * onU;
                    }
                }
            }
            if (i < ticks) {
                double det = -1.0 / (huu * hww - huw * huw);
                double iu = hww * det;
                double ic = -huw * det;
                double iw = huu * det;
                double[] k = gain[i];
                double k0 = iu * ux + ic * wx;
                double k1 = iu * uz + ic * wz;
                double k2 = iu * ua + ic * wa;
                double k3 = iu * ub + ic * wb;
                double k4 = iu * um + ic * wm;
                double k5 = ic * ux + iw * wx;
                double k6 = ic * uz + iw * wz;
                double k7 = ic * ua + iw * wa;
                double k8 = ic * ub + iw * wb;
                double k9 = ic * um + iw * wm;
                double su = iu * ru + ic * rw;
                double sw = ic * ru + iw * rw;
                k[0] = k0;
                k[1] = k1;
                k[2] = k2;
                k[3] = k3;
                k[4] = k4;
                k[5] = k5;
                k[6] = k6;
                k[7] = k7;
                k[8] = k8;
                k[9] = k9;
                k[10] = su;
                k[11] = sw;
                xx += ux * k0 + wx * k5;
                xz += ux * k1 + wx * k6;
                xa += ux * k2 + wx * k7;
                xb += ux * k3 + wx * k8;
                xm += ux * k4 + wx * k9;
                zz += uz * k1 + wz * k6;
                za += uz * k2 + wz * k7;
                zb += uz * k3 + wz * k8;
                zm += uz * k4 + wz * k9;
                aa += ua * k2 + wa * k7;
                ab += ua * k3 + wa * k8;
                am += ua * k4 + wa * k9;
                bb += ub * k3 + wb * k8;
                bm += ub * k4 + wb * k9;
                mm += um * k4 + wm * k9;
                qx += ux * su + wx * sw;
                qz += uz * su + wz * sw;
                qa += ua * su + wa * sw;
                qb += ub * su + wb * sw;
                qm += um * su + wm * sw;
            }
        }
        up = -qm / mm;
    }

    private double forward(double mu, double most, boolean moves) {
        double rise = moves ? up : 0.0;
        double x = 0.0;
        double z = 0.0;
        double vx = 0.0;
        double vz = 0.0;
        double sum = rise;
        double longest = rise > 0.0 ? (most - margin) / rise : NONE;
        double shrinks = 0.0;
        double lids = 0.0;
        if (most < NONE) {
            double r = 1.0 / (most - margin);
            lids = mu * r - lid + lid * r * rise;
            shrinks = Math.max(shrinks, -lids / lid);
        }
        for (int i = 0; i <= ticks; i++) {
            double tx = 0.0;
            double tz = 0.0;
            if (i < ticks) {
                double[] k = gain[i];
                tx = k[10] + k[0] * x + k[1] * z + k[2] * vx + k[3] * vz + k[4] * rise;
                tz = k[11] + k[5] * x + k[6] * z + k[7] * vx + k[8] * vz + k[9] * rise;
                turn[0][i] = tx;
                turn[1][i] = tz;
                double tt = tx * tx + tz * tz;
                double ut = input[0][i] * tx + input[1][i] * tz;
                double left = left(i);
                sum += tt;
                if (tt > 0.0) {
                    double root = Math.sqrt(ut * ut + tt * left);
                    longest = Math.min(longest, ut > 0.0 ? left / (ut + root) : (root - ut) / tt);
                }
                shrinks = Math.max(shrinks, 1.0 - (mu / round[i] + 2.0 * ut) / left);
                if (arced(i)) {
                    double in = chord[0][i] * tx + chord[1][i] * tz;
                    double inside = inside(i);
                    longest = in < 0.0 ? Math.min(longest, inside / -in) : longest;
                    shrinks = Math.max(shrinks, 1.0 - (mu / arc[i] - in) / inside);
                }
            }
            for (int k = first[i]; k < first[i + 1]; k++) {
                Row row = rows[k];
                double by = row.axis == 0 ? row.onAt * x + row.onSpeed * vx + row.onInput * tx : row.onAt * z + row.onSpeed * vz + row.onInput * tz;
                by = row.sign * by - rise;
                row.by = by;
                double room = row.room - margin;
                longest = by < 0.0 ? Math.min(longest, room / -by) : longest;
                shrinks = Math.max(shrinks, 1.0 - (mu / row.force - by) / room);
            }
            if (i < ticks) {
                double wx = capped(0, i) ? 0.0 : vx + push[i] * tx;
                double wz = capped(1, i) ? 0.0 : vz + push[i] * tz;
                x = pinned(0, i) ? 0.0 : x + wx;
                z = pinned(1, i) ? 0.0 : z + wz;
                vx = pinned(0, i) ? 0.0 : wx * drag[0][i];
                vz = pinned(1, i) ? 0.0 : wz * drag[1][i];
            }
        }
        part = Math.min(1.0, INSIDE * longest);
        double less = Math.min(1.0, INSIDE / shrinks);
        if (!(sum + part + less < NONE)) {
            return Double.NaN;
        }
        lid += less * lids;
        for (int k = 0; k < first[ticks + 1]; k++) {
            Row row = rows[k];
            row.force += less * ((mu - row.force * row.by) / (row.room - margin) - row.force);
        }
        for (int i = 0; i < ticks; i++) {
            double tx = turn[0][i];
            double tz = turn[1][i];
            round[i] += less * ((mu + 2.0 * round[i] * (input[0][i] * tx + input[1][i] * tz)) / left(i) - round[i]);
            if (arced(i)) {
                arc[i] += less * ((mu - arc[i] * (chord[0][i] * tx + chord[1][i] * tz)) / inside(i) - arc[i]);
            }
        }
        for (int i = 0; i < ticks; i++) {
            input[0][i] += part * turn[0][i];
            input[1][i] += part * turn[1][i];
        }
        margin += part * rise;
        roll();
        rooms();
        return Math.min(part, less);
    }
}
