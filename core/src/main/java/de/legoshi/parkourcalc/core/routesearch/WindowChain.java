package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.Arrays;

final class WindowChain {

    private static final double DEGREES = 180.0 / Math.PI;
    private static final int ACTIVE_ROUNDS = 12;
    private static final double ACTIVE_EDGE = 1.0e-13;
    private static final int MOST = WindowRollout.MAX_TICKS;
    static final boolean STOPS_HOLD = !"false".equals(System.getProperty("pkc.plan.stopsHold"));

    final double[] carryX = new double[MOST];
    final double[] carryZ = new double[MOST];
    final double[] freeX = new double[MOST];
    final double[] freeZ = new double[MOST];
    final boolean[] pinnedX = new boolean[MOST];
    final boolean[] pinnedZ = new boolean[MOST];
    boolean capped;

    private final WindowRollout rollout;
    private final WindowRows rows;
    private final WindowMath math;
    private final double[] movedX = new double[MOST + 1];
    private final double[] movedZ = new double[MOST + 1];
    double[] value = new double[0];
    int[] tick = new int[0];
    double[] normalX = new double[0];
    double[] normalZ = new double[0];
    double[] lead = new double[0];
    private int[] slot = new int[0];
    private boolean[] active = new boolean[0];
    private int[] index = new int[0];
    private final double[] right = new double[MOST];
    private final double[] step = new double[MOST];
    private final double[] inverse = new double[MOST];
    private final double[] lower = new double[MOST * MOST];
    int count;
    int size;
    double answered;
    private double[][] turns = new double[0][];
    private double[][] gram = new double[0][];
    private int[] reach = new int[0];
    private int slots;

    WindowChain(WindowRollout rollout, WindowRows rows, WindowMath math) {
        this.rollout = rollout;
        this.rows = rows;
        this.math = math;
    }

    void load() {
        size = rollout.length;
        count = rows.count;
        if (value.length < count) {
            int room = Math.max(64, 2 * count);
            value = new double[room];
            tick = new int[room];
            normalX = new double[room];
            normalZ = new double[room];
            lead = new double[room];
            slot = new int[room];
            active = new boolean[room];
            index = new int[room];
        }
        System.arraycopy(rows.value, 0, value, 0, count);
        System.arraycopy(rows.tick, 0, tick, 0, count);
        System.arraycopy(rows.normalX, 0, normalX, 0, count);
        System.arraycopy(rows.normalZ, 0, normalZ, 0, count);
        System.arraycopy(rows.lead, 0, lead, 0, count);
        Arrays.fill(slot, 0, count, -1);
        slots = 0;
    }

    private int slotOf(int row) {
        int place = slot[row];
        if (place >= 0) {
            return place;
        }
        place = slots++;
        if (place >= turns.length) {
            int room = Math.max(32, 2 * place);
            turns = Arrays.copyOf(turns, room);
            gram = Arrays.copyOf(gram, room);
            reach = Arrays.copyOf(reach, room);
        }
        if (turns[place] == null) {
            turns[place] = new double[MOST];
            gram[place] = new double[Math.max(32, 2 * place)];
        }
        if (gram[place].length <= place) {
            gram[place] = new double[2 * place];
        }
        slot[row] = place;
        double[] out = turns[place];
        fill(out, row);
        reach[place] = tick[row];
        double[] products = gram[place];
        for (int other = 0; other <= place; other++) {
            double[] b = turns[other];
            int end = Math.min(reach[place], reach[other]);
            double sum = 0.0;
            for (int j = 0; j < end; j++) {
                sum += out[j] * b[j];
            }
            products[other] = sum;
        }
        math.count((place + 2.0) * reach[place]);
        return place;
    }

    private void fill(double[] out, int row) {
        int t = tick[row];
        double nx = normalX[row];
        double nz = normalZ[row];
        double later = 1.0 - lead[row];
        Arrays.fill(out, 0, size, 0.0);
        if (nx != 0.0) {
            double gain = 0.0;
            double past = later;
            for (int j = t - 1; j >= 0; j--) {
                gain = j == t - 1 ? 1.0 : past + carryX[j + 1] * gain;
                out[j] -= nx * freeX[j] * gain * rollout.thrustZ[j];
                if (STOPS_HOLD && pinnedX[j]) {
                    past = j == t - 1 ? later - 1.0 : 0.0;
                }
            }
        }
        if (nz != 0.0) {
            double gain = 0.0;
            double past = later;
            for (int j = t - 1; j >= 0; j--) {
                gain = j == t - 1 ? 1.0 : past + carryZ[j + 1] * gain;
                out[j] += nz * freeZ[j] * gain * rollout.thrustX[j];
                if (STOPS_HOLD && pinnedZ[j]) {
                    past = j == t - 1 ? later - 1.0 : 0.0;
                }
            }
        }
    }

    int answer(double least) {
        double[] pullX = new double[size + 1];
        double[] pullZ = new double[size + 1];
        for (int k = 0; k < count; k++) {
            if (value[k] > 0.0) {
                int t = tick[k];
                pullX[t] += value[k] * normalX[k];
                pullZ[t] += value[k] * normalZ[k];
                pullX[t - 1] -= value[k] * lead[k] * normalX[k];
                pullZ[t - 1] -= value[k] * lead[k] * normalZ[k];
            }
        }
        double laterX = 0.0;
        double laterZ = 0.0;
        double gainX = 0.0;
        double gainZ = 0.0;
        double most = 0.0;
        double turned = 0.0;
        int at = -1;
        for (int j = size - 1; j >= 0; j--) {
            laterX += pullX[j + 1];
            laterZ += pullZ[j + 1];
            gainX = laterX + (j + 1 < size ? carryX[j + 1] * gainX : 0.0);
            gainZ = laterZ + (j + 1 < size ? carryZ[j + 1] * gainZ : 0.0);
            double x = -freeX[j] * gainX;
            double z = -freeZ[j] * gainZ;
            double tx = rollout.thrustX[j];
            double tz = rollout.thrustZ[j];
            double along = tx * x + tz * z;
            double lost = Far.of(x, z) * Far.of(tx, tz) - along;
            double turn = StrictMath.atan2(tx * z - tz * x, along);
            if (lost > most && Math.abs(turn) > least) {
                most = lost;
                turned = turn;
                at = j;
            }
            if (STOPS_HOLD && pinnedX[j]) {
                laterX = 0.0;
                gainX = 0.0;
            }
            if (STOPS_HOLD && pinnedZ[j]) {
                laterZ = 0.0;
                gainZ = 0.0;
            }
        }
        math.count(8.0 * size);
        answered = turned * DEGREES;
        return at;
    }

    double[] step(double damping) {
        for (int k = 0; k < count; k++) {
            active[k] = value[k] > 0.0;
        }
        for (int round = 0; round < ACTIVE_ROUNDS; round++) {
            int most = 0;
            for (int k = 0; k < count; k++) {
                if (active[k]) {
                    index[most++] = k;
                }
            }
            Arrays.fill(step, 0, size, 0.0);
            if (most > size) {
                primal(step, most, damping);
            } else if (most > 0) {
                dual(step, most, damping);
            }
            carry(step);
            boolean changed = false;
            for (int k = 0; k < count; k++) {
                int t = tick[k];
                double after = value[k] + normalX[k] * movedX[t] + normalZ[k] * movedZ[t];
                if (lead[k] != 0.0) {
                    after -= lead[k] * (normalX[k] * movedX[t - 1] + normalZ[k] * movedZ[t - 1]);
                }
                boolean now = after > ACTIVE_EDGE;
                changed |= now != active[k];
                active[k] = now;
            }
            math.count(2.0 * count + 4.0 * size);
            if (!changed) {
                break;
            }
        }
        return step;
    }

    private void carry(double[] step) {
        double x = 0.0;
        double z = 0.0;
        double moveX = 0.0;
        double moveZ = 0.0;
        for (int j = 0; j < size; j++) {
            moveX = carryX[j] * moveX - freeX[j] * rollout.thrustZ[j] * step[j];
            moveZ = carryZ[j] * moveZ + freeZ[j] * rollout.thrustX[j] * step[j];
            x = STOPS_HOLD && pinnedX[j] ? 0.0 : x + moveX;
            z = STOPS_HOLD && pinnedZ[j] ? 0.0 : z + moveZ;
            movedX[j + 1] = x;
            movedZ[j + 1] = z;
        }
    }

    private void dual(double[] step, int most, double damping) {
        for (int i = 0; i < most; i++) {
            int a = slotOf(index[i]);
            right[i] = value[index[i]];
            double[] own = gram[a];
            for (int j = 0; j <= i; j++) {
                int b = slot[index[j]];
                lower[i * MOST + j] = a >= b ? own[b] : gram[b][a];
            }
        }
        solve(most, damping);
        for (int i = 0; i < most; i++) {
            int a = slot[index[i]];
            double[] row = turns[a];
            double factor = right[i];
            int end = reach[a];
            for (int j = 0; j < end; j++) {
                step[j] -= factor * row[j];
            }
        }
        math.count(2.0 * most * size);
    }

    private void primal(double[] step, int most, double damping) {
        for (int j = 0; j < size; j++) {
            Arrays.fill(lower, j * MOST, j * MOST + j + 1, 0.0);
        }
        Arrays.fill(right, 0, size, 0.0);
        for (int i = 0; i < most; i++) {
            int a = slotOf(index[i]);
            double[] row = turns[a];
            double v = value[index[i]];
            int end = reach[a];
            for (int j = 0; j < end; j++) {
                double u = row[j];
                right[j] -= u * v;
                int line = j * MOST;
                for (int l = 0; l <= j; l++) {
                    lower[line + l] += u * row[l];
                }
            }
        }
        math.count(0.5 * most * size * size);
        solve(size, damping);
        System.arraycopy(right, 0, step, 0, size);
    }

    private void solve(int n, double damping) {
        for (int i = 0; i < n; i++) {
            int row = i * MOST;
            double r = right[i];
            for (int j = 0; j < i; j++) {
                int other = j * MOST;
                double sum = lower[row + j];
                for (int l = 0; l < j; l++) {
                    sum -= lower[row + l] * lower[other + l];
                }
                sum *= inverse[j];
                lower[row + j] = sum;
                r -= sum * right[j];
            }
            double pivot = lower[row + i] + damping;
            for (int l = 0; l < i; l++) {
                pivot -= lower[row + l] * lower[row + l];
            }
            inverse[i] = 1.0 / Math.sqrt(Math.max(pivot, 1.0e-300));
            right[i] = r * inverse[i];
        }
        for (int i = n - 1; i >= 0; i--) {
            double y = right[i] * inverse[i];
            right[i] = y;
            int row = i * MOST;
            for (int l = 0; l < i; l++) {
                right[l] -= y * lower[row + l];
            }
        }
        math.count(n * n * n / 6.0 + n * n);
    }

    boolean ruledOut(double margin) {
        if (capped) {
            return false;
        }
        double[] pullX = new double[size + 1];
        double[] pullZ = new double[size + 1];
        double total = 0.0;
        for (int k = 0; k < count; k++) {
            double v = value[k];
            if (v <= 0.0) {
                continue;
            }
            total += v * (v - margin);
            int t = tick[k];
            double back = lead[k];
            pullX[t] += v * normalX[k];
            pullZ[t] += v * normalZ[k];
            pullX[t - 1] -= v * back * normalX[k];
            pullZ[t - 1] -= v * back * normalZ[k];
        }
        double laterX = 0.0;
        double laterZ = 0.0;
        double gainX = 0.0;
        double gainZ = 0.0;
        for (int j = size - 1; j >= 0; j--) {
            laterX += pullX[j + 1];
            laterZ += pullZ[j + 1];
            gainX = laterX + (j + 1 < size ? carryX[j + 1] * gainX : 0.0);
            gainZ = laterZ + (j + 1 < size ? carryZ[j + 1] * gainZ : 0.0);
            double x = freeX[j] * gainX;
            double z = freeZ[j] * gainZ;
            double tx = rollout.thrustX[j];
            double tz = rollout.thrustZ[j];
            total -= x * tx + z * tz + Far.of(x, z) * Far.of(tx, tz);
            if (STOPS_HOLD && pinnedX[j]) {
                laterX = 0.0;
                gainX = 0.0;
            }
            if (STOPS_HOLD && pinnedZ[j]) {
                laterZ = 0.0;
                gainZ = 0.0;
            }
        }
        math.count(8.0 * size);
        return total > 0.0;
    }
}
