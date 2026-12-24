package de.legoshi.parkourcalc.core.fastsim;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class RowsReturn {

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public int ticks;
        public double off = Double.POSITIVE_INFINITY;
        public String note = "";
        int[] closeKeys;
        float[] closeYaws;
        double closeOff = BESIDE;
    }

    static final double SAME = 1.0e-6;
    private static final double BESIDE = Double.parseDouble(System.getProperty("pkc.join.close", "1.0e-4"));
    private static final boolean CLEARS = !"false".equals(System.getProperty("pkc.route.chainJoins"));
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean TRACE = Boolean.getBoolean("pkc.return.trace");
    private static final double CLOSE = 5.0e-6;
    private static final int CLOSER_STEPS = 3;
    private static final int CLOSER_TICKS = 24;
    private static final int CLOSER_REACH = 6;
    private static final double NEARLY = 2.0e-4;
    private static final int ROWS = 20;
    private static final int TRIES = 30;
    private static final int OUTER = 7;
    private static final int BREAKS = 14;
    private static final int RESETS = 2;
    private static final double MARGIN = 2.0e-5;
    private static final int LEFT = FastMovement.W | FastMovement.A;
    private static final int SIDES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;
    private static final double SPEED = 8.0;
    private static final double HEIGHT = 1.0e-9;
    private static final double BUDGE = 1.0e-5;
    private static final double FAR = 0.01;
    private static final double AWAY = 4.0e-7;
    private static final int AFTER = 100;
    private static final double INSIDE = 1.0e-4;
    private static final double CELL = 360.0 / 65536.0;
    private static final double BIN = 2.0e-6;
    private static final int BINS = 1 << 16;
    private static final ThreadLocal<RowsReturn> OWN = new ThreadLocal<RowsReturn>();

    private final int size;
    private final Movement189 movement = new Movement189(null);
    private final FastPlayer[] sim;
    private final double[][] kin;
    private final double[][] gain;
    private final double[][] damp;
    private final boolean[][] hit;
    private final double[][] coef;
    private final int[] axis = new int[ROWS];
    private final int[] rowAt = new int[ROWS];
    private final double[] shift = new double[ROWS];
    private int rows;
    private final int[] sign = new int[ROWS];
    private final boolean[] through = new boolean[ROWS];
    private final boolean[] live = new boolean[ROWS];
    private final double[] drifted = new double[ROWS];
    private final double[] tight = new double[ROWS];
    private final double[] atPlace = new double[ROWS];
    private final double[] atDrift = new double[ROWS];
    private final boolean[][] free;
    private boolean flip;
    private boolean loose;
    private boolean must;
    private final double[] want = new double[ROWS];
    private final double[] uoX;
    private final double[] uoZ;
    private final double[] ux;
    private final double[] uz;
    private final double[] most;
    private final double[] owned;
    private final int[] strong;
    private final int[] keys;
    private final double[] turn;
    private final float[] yaws;
    private final double[] side;
    private final double[] front;
    private final double[] lambda = new double[ROWS];
    private final FastPlayer ahead = new FastPlayer();
    private final double[] left = new double[ROWS];
    private final double[] trial = new double[ROWS];
    private final double[] slope = new double[ROWS];
    private final double[] step = new double[ROWS];
    private final double[][] square = new double[ROWS][ROWS];
    private final double[] local = new double[2];
    private final double[] pair = new double[2];

    private FastWorld[] timeline;
    private FastPlayer from;
    private int[] oldKeys;
    private float[] oldYaws;
    private FastPlayer[] old;
    private int broken;
    private long nanos;

    private RowsReturn(int size) {
        this.size = size;
        sim = new FastPlayer[size + 1];
        for (int i = 0; i <= size; i++) {
            sim[i] = new FastPlayer();
        }
        kin = new double[2][size];
        gain = new double[2][size];
        damp = new double[2][size];
        hit = new boolean[2][size];
        free = new boolean[2][size];
        coef = new double[ROWS][size];
        uoX = new double[size];
        uoZ = new double[size];
        ux = new double[size];
        uz = new double[size];
        most = new double[size];
        owned = new double[size];
        strong = new int[size];
        keys = new int[size];
        turn = new double[size];
        yaws = new float[size];
        side = new double[size];
        front = new double[size];
    }

    public static Result back(FastWorld[] timeline, FastPlayer from, int[] oldKeys, float[] oldYaws, FastPlayer[] oldStates, int least, int most) {
        return back(timeline, from, oldKeys, oldYaws, oldStates, least, most, Long.MAX_VALUE);
    }

    static Result back(FastWorld[] timeline, FastPlayer from, int[] oldKeys, float[] oldYaws, FastPlayer[] oldStates, int least, int most, long nanos) {
        int end = Math.min(Math.min(most, oldKeys.length), Math.min(timeline.length, oldStates.length - 1));
        RowsReturn own = OWN.get();
        if (own == null || own.size < end) {
            own = new RowsReturn(Math.max(end, 200));
            OWN.set(own);
        }
        own.timeline = timeline;
        own.from = from;
        own.oldKeys = oldKeys;
        own.oldYaws = oldYaws;
        own.old = oldStates;
        own.nanos = nanos;
        return own.run(Math.max(1, least), end);
    }

    private Result run(int least, int end) {
        Result out = new Result();
        if (least > end) {
            out.note = "no ticks";
            return out;
        }
        prepare(end);
        rows = 4;
        flip = false;
        loose = false;
        Arrays.fill(free[0], 0, end, false);
        Arrays.fill(free[1], 0, end, false);
        int low = least;
        int skip = 1;
        int resets = 0;
        String last = "";
        long began = cpu();
        for (int k = 0; k < TRIES && (k == 0 || cpu() - began < nanos); k++) {
            int m = low > end ? -1 : first(low, end);
            if (m < 0) {
                if (rows == 4 || resets == RESETS) {
                    out.note = (k == 0 ? "out of reach" : "out of reach with contacts") + last;
                    return out;
                }
                resets++;
                flip = resets == 1;
                loose = resets == 2;
                rows = 4;
                low = least;
                skip = 1;
                Arrays.fill(free[0], 0, end, loose);
                Arrays.fill(free[1], 0, end, loose);
                m = first(low, end);
                if (m < 0) {
                    out.note = "out of reach without walls" + last;
                    return out;
                }
            }
            double off = attempt(m);
            if (off <= SAME) {
                out.keys = Arrays.copyOf(keys, m);
                out.yaws = Arrays.copyOf(yaws, m);
                out.ticks = m;
                out.off = off;
                out.note = "tries " + (k + 1) + " contacts " + (rows - 4);
                return out;
            }
            if (off < out.closeOff && flags(m) && runs(m)) {
                out.closeOff = off;
                out.closeKeys = Arrays.copyOf(keys, m);
                out.closeYaws = Arrays.copyOf(yaws, m);
            }
            last = ", at " + m + (broken >= 0 ? " contact " + broken : " off " + off);
            low = m + skip;
            skip += low > m + 1 || k > 2 ? 1 : 0;
        }
        out.note = "no match" + last;
        return out;
    }

    public static long cpu() {
        return THREADS.getCurrentThreadCpuTime();
    }

    private void release(int since) {
        int kept = 4;
        for (int j = 4; j < rows; j++) {
            if (through[j] && rowAt[j] > since) {
                free[axis[j]][rowAt[j] - 1] = true;
                continue;
            }
            axis[kept] = axis[j];
            rowAt[kept] = rowAt[j];
            shift[kept] = shift[j];
            sign[kept] = sign[j];
            tight[kept] = tight[j];
            through[kept] = through[j];
            kept++;
        }
        rows = kept;
    }

    private boolean linear(int m, int since) {
        gates(old, 0, m);
        gates(sim, 0, since);
        for (int t = 0; t < since; t++) {
            hit[0][t] = sim[t + 1].collidedHorizontally && sim[t + 1].motionX == 0.0;
            hit[1][t] = sim[t + 1].collidedHorizontally && sim[t + 1].motionZ == 0.0;
        }
        coefficients(m, since);
        wanted(since);
        return project(m);
    }

    private int first(int low, int end) {
        if (!reaches(end)) {
            return -1;
        }
        int no = low - 1;
        int yes = end;
        int stride = 4;
        while (no + stride < yes) {
            if (reaches(no + stride)) {
                yes = no + stride;
                break;
            }
            no += stride;
            stride *= 2;
        }
        while (yes - no > 1) {
            int mid = (yes + no) >>> 1;
            if (reaches(mid)) {
                yes = mid;
            } else {
                no = mid;
            }
        }
        return yes;
    }

    private boolean reaches(int m) {
        for (int j = 4; j < rows; j++) {
            if (rowAt[j] > m) {
                return false;
            }
        }
        gates(old, 0, m);
        sim[0].copyFrom(from);
        coefficients(m, 0);
        wanted(0);
        return project(m);
    }

    private void prepare(int end) {
        boolean ran = from.sprinting;
        for (int t = 0; t < end; t++) {
            FastPlayer p = old[t];
            FastPlayer q = old[t + 1];
            local(oldKeys[t], t, p.jumpMovementFactor, q.sprinting);
            push(oldYaws[t], local[0], local[1]);
            uoX[t] = pair[0];
            uoZ[t] = pair[1];
            owned[t] = Far.of(local[0], local[1]);
            most[t] = owned[t];
            strong[t] = oldKeys[t];
            int key = oldKeys[t];
            if ((key & FastMovement.SNEAK) != 0) {
                continue;
            }
            boolean forward = (key & SIDES) == FastMovement.W;
            boolean loses = (key & FastMovement.W) != 0 && (key & FastMovement.S) == 0 && !q.sprinting;
            boolean fits = t + 1 < end && ((oldKeys[t + 1] & FastMovement.SPRINT) != 0 || (oldKeys[t + 1] & FastMovement.W) == 0 || (oldKeys[t + 1] & FastMovement.S) != 0);
            if (forward || !loses && !q.sprinting && fits && !(p.onGround && (key & FastMovement.JUMP) != 0)) {
                int other = key & ~SIDES | LEFT | (forward ? 0 : FastMovement.SPRINT);
                local(other, t, p.jumpMovementFactor, forward ? q.sprinting : true);
                double r = Far.of(local[0], local[1]);
                if (r > most[t]) {
                    most[t] = r;
                    strong[t] = other;
                }
            }
        }
    }

    private void local(int key, int t, float air, boolean sprint) {
        FastPlayer p = old[t];
        float forward = ((key & FastMovement.W) != 0 ? 1.0F : 0.0F) - ((key & FastMovement.S) != 0 ? 1.0F : 0.0F);
        float strafe = ((key & FastMovement.A) != 0 ? 1.0F : 0.0F) - ((key & FastMovement.D) != 0 ? 1.0F : 0.0F);
        if ((key & FastMovement.SNEAK) != 0) {
            forward *= 0.3F;
            strafe *= 0.3F;
        }
        forward *= 0.98F;
        strafe *= 0.98F;
        double length = Math.sqrt(forward * forward + strafe * strafe);
        int medium = old[t + 1].medium;
        double power;
        if ((medium & (Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA)) != 0) {
            power = 0.02F;
        } else if (p.onGround) {
            boolean jumps = (key & FastMovement.JUMP) != 0 && p.jumpTicks <= 1;
            double slip = slip(p, t) * 0.91;
            power = 0.1 * (sprint ? 1.3 : 1.0) * (1.0 + 0.2 * p.speed) * (1.0 - 0.15 * p.slowness) * 0.16277136 / (slip * slip * slip);
            power /= Math.max(1.0, length);
            local[0] = strafe * power;
            local[1] = forward * power + (jumps && sprint ? 0.2 : 0.0);
            return;
        } else {
            power = air;
        }
        power /= Math.max(1.0, length);
        local[0] = strafe * power;
        local[1] = forward * power;
    }

    private double slip(FastPlayer p, int t) {
        return timeline[t].at((int) Math.floor(p.posX), (int) Math.floor(p.minY) - 1, (int) Math.floor(p.posZ)).slipperiness;
    }

    private void push(float yaw, double strafe, double forward) {
        float rad = yaw * (float) Math.PI / 180.0F;
        double s = Sines.sin(rad);
        double c = Sines.cos(rad);
        pair[0] = strafe * c - forward * s;
        pair[1] = forward * c + strafe * s;
    }

    private void gates(FastPlayer[] states, int since, int m) {
        for (int t = since; t < m; t++) {
            FastPlayer p = states[t];
            FastPlayer q = states[t + 1];
            double f = 0.91;
            if ((q.medium & Movement189.MEDIUM_WATER) != 0) {
                f = 0.8;
            } else if ((q.medium & Movement189.MEDIUM_LAVA) != 0) {
                f = 0.5;
            } else if (p.onGround) {
                f = slip(p, t) * 0.91;
            }
            if ((q.medium & Movement189.MEDIUM_SOUL_SAND) != 0) {
                f *= 0.4;
            }
            for (int a = 0; a < 2; a++) {
                double v = a == 0 ? p.motionX : p.motionZ;
                double after = a == 0 ? q.motionX : q.motionZ;
                double moved = a == 0 ? q.posX - p.posX : q.posZ - p.posZ;
                boolean held = (q.medium & Movement189.MEDIUM_LADDER) != 0 && Math.abs(moved) > 0.1499999;
                kin[a][t] = Math.abs(v) < 0.005 ? 0.0 : 1.0;
                gain[a][t] = held ? 0.0 : p.inWeb ? 0.25 : 1.0;
                damp[a][t] = held || p.inWeb ? 0.0 : f;
                hit[a][t] = q.collidedHorizontally && after == 0.0 && !free[a][t];
            }
        }
    }

    private void coefficients(int m, int since) {
        for (int j = 0; j < rows; j++) {
            boolean speed = j == 2 || j == 3;
            if (j < 4) {
                axis[j] = j & 1;
                rowAt[j] = m;
                sign[j] = 0;
                through[j] = false;
                shift[j] = 0.0;
            }
            int a = axis[j];
            int base = Math.min(since, rowAt[j] - (through[j] ? 1 : 0));
            double place = speed ? 0.0 : 1.0;
            double drift = speed ? SPEED : 0.0;
            double[] c = coef[j];
            for (int t = m - 1; t >= 0; t--) {
                if (t >= rowAt[j]) {
                    c[t] = 0.0;
                    continue;
                }
                if (t + 1 == base) {
                    atPlace[j] = place;
                    atDrift[j] = drift;
                }
                if (hit[a][t] && !(through[j] && t == rowAt[j] - 1)) {
                    place = 0.0;
                    drift = 0.0;
                }
                c[t] = place * gain[a][t] + drift * damp[a][t];
                drift = kin[a][t] * c[t];
            }
            if (base == 0) {
                atPlace[j] = place;
                atDrift[j] = drift;
            }
        }
    }

    private void wanted(int since) {
        for (int j = 0; j < rows; j++) {
            int a = axis[j];
            int base = Math.min(since, rowAt[j] - (through[j] ? 1 : 0));
            FastPlayer p = sim[base];
            FastPlayer q = old[base];
            double dp = a == 0 ? p.posX - q.posX : p.posZ - q.posZ;
            double dv = a == 0 ? p.motionX - q.motionX : p.motionZ - q.motionZ;
            double sum = -atPlace[j] * dp - atDrift[j] * dv;
            double[] before = a == 0 ? ux : uz;
            double[] after = a == 0 ? uoX : uoZ;
            for (int t = 0; t < rowAt[j]; t++) {
                sum += coef[j][t] * (t < base ? before[t] : after[t]);
            }
            want[j] = sum + shift[j] - sign[j] * MARGIN;
        }
    }

    private double away(int j) {
        FastPlayer p = sim[rowAt[j]];
        FastPlayer q = old[rowAt[j]];
        if (j == 2) {
            return SPEED * (p.motionX - q.motionX);
        }
        if (j == 3) {
            return SPEED * (p.motionZ - q.motionZ);
        }
        return axis[j] == 0 ? p.posX - q.posX : p.posZ - q.posZ;
    }

    private double value(double[] at, int m, boolean slopes) {
        double total = 0.0;
        double sure = 0.0;
        if (slopes) {
            for (int j = 0; j < rows; j++) {
                slope[j] = -want[j];
                Arrays.fill(square[j], 0, rows, 0.0);
            }
        }
        for (int t = 0; t < m; t++) {
            double gx = 0.0;
            double gz = 0.0;
            for (int j = 0; j < rows; j++) {
                double c = coef[j][t] * at[j];
                if (axis[j] == 0) {
                    gx += c;
                } else {
                    gz += c;
                }
            }
            double r = most[t];
            sure += r * Math.sqrt(gx * gx + gz * gz);
            double x = uoX[t] + gx;
            double z = uoZ[t] + gz;
            double n = Math.sqrt(x * x + z * z);
            double xx = 1.0;
            double xz = 0.0;
            double zz = 1.0;
            if (n <= r) {
                total += 0.5 * n * n;
            } else {
                total += r * n - 0.5 * r * r;
                double s = r / n;
                double ex = x / n;
                double ez = z / n;
                xx = s * (1.0 - ex * ex);
                xz = -s * ex * ez;
                zz = s * (1.0 - ez * ez);
                x *= s;
                z *= s;
            }
            if (!slopes) {
                continue;
            }
            ux[t] = x;
            uz[t] = z;
            for (int j = 0; j < rows; j++) {
                double c = coef[j][t];
                if (c == 0.0) {
                    continue;
                }
                slope[j] += c * (axis[j] == 0 ? x : z);
                for (int i = 0; i <= j; i++) {
                    square[j][i] += c * coef[i][t] * (axis[i] != axis[j] ? xz : axis[j] == 0 ? xx : zz);
                }
            }
        }
        for (int j = 0; j < rows; j++) {
            total -= at[j] * want[j];
            sure -= at[j] * want[j];
        }
        return sure < -1.0e-12 ? Double.NEGATIVE_INFINITY : total;
    }

    private boolean project(int m) {
        Arrays.fill(lambda, 0.0);
        double now = value(lambda, m, true);
        for (int it = 0; it < 40; it++) {
            double worst = 0.0;
            for (int j = 0; j < rows; j++) {
                live[j] = sign[j] == 0 || lambda[j] != 0.0 || sign[j] * slope[j] > 0.0;
                worst = live[j] ? Math.max(worst, Math.abs(slope[j])) : worst;
            }
            if (worst < 1.0e-6) {
                return true;
            }
            solve(square, slope, step, 1.0e-10);
            double down = 0.0;
            for (int j = 0; j < rows; j++) {
                down += step[j] * slope[j];
            }
            double scale = 1.0;
            boolean moved = false;
            for (int cut = 0; cut < 20; cut++) {
                for (int j = 0; j < rows; j++) {
                    trial[j] = lambda[j] - scale * step[j];
                    trial[j] = sign[j] * trial[j] > 0.0 ? 0.0 : trial[j];
                }
                double next = value(trial, m, false);
                if (next == Double.NEGATIVE_INFINITY) {
                    return false;
                }
                if (next <= now - 1.0e-4 * scale * down) {
                    moved = true;
                    break;
                }
                scale *= 0.4;
            }
            if (!moved) {
                return worst < 1.0e-4;
            }
            System.arraycopy(trial, 0, lambda, 0, rows);
            now = value(lambda, m, true);
        }
        return false;
    }

    private void solve(double[][] a, double[] b, double[] x, double ease) {
        double most = 0.0;
        for (int j = 0; j < rows; j++) {
            most = Math.max(most, a[j][j]);
        }
        double add = ease * most + 1.0e-14;
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < j; i++) {
                a[j][i] = live[i] && live[j] ? a[j][i] : 0.0;
            }
            a[j][j] = live[j] ? a[j][j] + add : 1.0;
            for (int i = 0; i <= j; i++) {
                double sum = a[j][i];
                for (int k = 0; k < i; k++) {
                    sum -= a[j][k] * a[i][k];
                }
                a[j][i] = i == j ? Math.sqrt(Math.max(sum, add)) : sum / a[i][i];
            }
        }
        for (int j = 0; j < rows; j++) {
            double sum = live[j] ? b[j] : 0.0;
            for (int k = 0; k < j; k++) {
                sum -= a[j][k] * x[k];
            }
            x[j] = sum / a[j][j];
        }
        for (int j = rows - 1; j >= 0; j--) {
            double sum = x[j];
            for (int k = j + 1; k < rows; k++) {
                sum -= a[k][j] * x[k];
            }
            x[j] = sum / a[j][j];
        }
    }

    private double attempt(int m) {
        double off = Double.POSITIVE_INFINITY;
        double before = Double.POSITIVE_INFINITY;
        int breaks = 0;
        if (!loose) {
            Arrays.fill(free[0], 0, m, false);
            Arrays.fill(free[1], 0, m, false);
        }
        begin(m);
        for (int it = 0; it < OUTER; it++) {
            boolean bent = bend(m);
            if (!bent && it == 0) {
                pick(m, 0.0);
                bent = bend(m);
            }
            if (!bent) {
                return off;
            }
            settle(m, it > 0);
            broken = -1;
            boolean whole = replay(m);
            int since = whole ? m : broken - 1;
            boolean fresh = false;
            if (!whole) {
                tell("breaks", m);
            }
            must = !whole;
            int missed = missed(whole ? m : broken);
            if (!whole) {
                if (missed < 0 && !contact(m) || breaks++ == BREAKS) {
                    return Double.POSITIVE_INFINITY;
                }
                fresh = true;
            }
            if (missed >= 0) {
                since = missed;
                fresh = true;
            }
            if (fresh) {
                if (!linear(m, since)) {
                    int known = rows;
                    if (whole) {
                        release(0);
                    }
                    if (known == rows || !linear(m, whole ? m : broken - 1)) {
                        return Double.POSITIVE_INFINITY;
                    }
                }
                begin(m);
                it = -1;
                breaks += whole ? 1 : 0;
                if (breaks > BREAKS) {
                    return Double.POSITIVE_INFINITY;
                }
                before = Double.POSITIVE_INFINITY;
                continue;
            }
            off = off(m);
            if (TRACE) {
                System.out.println("    m " + m + " it " + it + " off " + off);
            }
            gates(sim, 0, m);
            coefficients(m, m);
            wanted(m);
            if (off < NEARLY) {
                if (off > SAME) {
                    fine(m, 0.0, 0.0);
                    if (!replay(m)) {
                        tell("fine breaks", m);
                        contact(m);
                        return Double.POSITIVE_INFINITY;
                    }
                    off = off(m);
                }
                if (off <= SAME) {
                    if (!flags(m)) {
                        broken = m;
                        tell("flags", m);
                        broken = -1;
                        return Double.POSITIVE_INFINITY;
                    }
                    for (int k = 0; k < 5; k++) {
                        if (off <= SAME && runs(m)) {
                            return off;
                        }
                        if (k == 4) {
                            return Double.POSITIVE_INFINITY;
                        }
                        fine(m, (k & 1) == 0 ? AWAY : -AWAY, (k & 2) == 0 ? AWAY : -AWAY);
                        if (!replay(m)) {
                            return Double.POSITIVE_INFINITY;
                        }
                        off = off(m);
                    }
                }
                wanted(m);
            }
            if (off == before || it > 2 && off > 0.5 * before) {
                return off;
            }
            before = off;
        }
        return off;
    }

    private void begin(int m) {
        pick(m, 0.3);
        for (int t = 0; t < m; t++) {
            yaws[t] = keys[t] == oldKeys[t] && Math.abs(turn[t]) < 1.0e-9 ? oldYaws[t] : (float) Math.toDegrees(turn[t]);
        }
    }

    private void tell(String what, int m) {
        if (TRACE) {
            StringBuilder sb = new StringBuilder("    m " + m + " " + what + " " + broken + " rows");
            for (int j = 4; j < rows; j++) {
                sb.append(' ').append(axis[j] == 0 ? "x" : "z").append(rowAt[j]).append(through[j] ? "through" : "").append(sign[j] > 0 ? "<" : ">").append(String.format(Locale.ROOT, "%.5f", shift[j]));
            }
            System.out.println(sb);
            for (int t = Math.max(0, broken - 2); t <= broken; t++) {
                System.out.println("      old " + t + " " + old[t].describe());
                System.out.println("      new " + t + " " + sim[t].describe());
            }
        }
    }

    private int missed(int since) {
        int out = -1;
        for (int t = 0; t < since; t++) {
            for (int a = 0; a < 2; a++) {
                FastPlayer q = old[t + 1];
                FastPlayer s = sim[t + 1];
                boolean kept = q.collidedHorizontally && (a == 0 ? q.motionX : q.motionZ) == 0.0;
                boolean held = s.collidedHorizontally && (a == 0 ? s.motionX : s.motionZ) == 0.0;
                if (!kept || held || free[a][t] && !(must && t + 2 >= since)) {
                    continue;
                }
                double v = a == 0 ? old[t].motionX : old[t].motionZ;
                double over = (a == 0 ? old[t].posX - q.posX + uoX[t] : old[t].posZ - q.posZ + uoZ[t]) + (Math.abs(v) < 0.005 ? 0.0 : v);
                boolean known = false;
                for (int j = 4; j < rows; j++) {
                    known |= through[j] && axis[j] == a && rowAt[j] == t + 1;
                }
                free[a][t] = false;
                if (known || Math.abs(over) < 1.0e-7 || rows == ROWS) {
                    drop(a, t);
                    continue;
                }
                through[rows] = true;
                axis[rows] = a;
                rowAt[rows] = t + 1;
                sign[rows] = over > 0.0 ? -1 : 1;
                shift[rows] = -over;
                tight[rows] = MARGIN;
                rows++;
                out = out < 0 ? t : out;
            }
        }
        return out;
    }

    private void drop(int a, int t) {
        free[a][t] = true;
        for (int j = 4; j < rows; j++) {
            if (through[j] && axis[j] == a && rowAt[j] == t + 1) {
                rows--;
                axis[j] = axis[rows];
                rowAt[j] = rowAt[rows];
                sign[j] = sign[rows];
                shift[j] = shift[rows];
                tight[j] = tight[rows];
                through[j] = through[rows];
                return;
            }
        }
    }

    private void pick(int m, double least) {
        boolean sprint = from.sprinting;
        double sign = 1.0;
        for (int t = 0; t < m; t++) {
            double n = Far.of(ux[t], uz[t]);
            boolean swap = strong[t] != oldKeys[t] && t < m - 1 && n > owned[t] * 1.0001 + 1.0e-7 && n > least * most[t];
            keys[t] = swap ? strong[t] : oldKeys[t];
            boolean ran = old[t + 1].sprinting || swap && (keys[t] & FastMovement.SPRINT) != 0;
            float air = t > 0 && sprint ? (float) (0.02F + 0.02F * 0.3) : t > 0 ? 0.02F : from.jumpMovementFactor;
            local(keys[t], t, air, ran);
            sprint = ran;
            side[t] = local[0];
            front[t] = local[1];
            double r = Far.of(local[0], local[1]);
            if (r < 1.0e-9) {
                turn[t] = Math.toRadians(oldYaws[t]);
                continue;
            }
            double wide = n >= r ? 0.0 : Math.acos(n / r);
            wide = wide < 1.0e-3 ? 0.0 : wide;
            double heading = Math.atan2(-ux[t], uz[t]) + Math.atan2(side[t], front[t]) + sign * wide;
            if (wide > 0.0) {
                sign = -sign;
            }
            double near = Math.toRadians(oldYaws[t]);
            turn[t] = heading + 2.0 * Math.PI * Math.rint((near - heading) / (2.0 * Math.PI));
        }
    }

    private boolean bend(int m) {
        double last = Double.POSITIVE_INFINITY;
        double ease = 1.0e-7;
        for (int j = 0; j < rows; j++) {
            live[j] = sign[j] == 0;
        }
        for (int it = 0; it < 40; it++) {
            for (int j = 0; j < rows; j++) {
                trial[j] = want[j];
                Arrays.fill(square[j], 0, rows, 0.0);
            }
            for (int t = 0; t < m; t++) {
                double s = StrictMath.sin(turn[t]);
                double c = StrictMath.cos(turn[t]);
                double x = side[t] * c - front[t] * s;
                double z = front[t] * c + side[t] * s;
                for (int j = 0; j < rows; j++) {
                    double k = coef[j][t];
                    if (k == 0.0) {
                        continue;
                    }
                    trial[j] -= k * (axis[j] == 0 ? x : z);
                    double g = k * (axis[j] == 0 ? -z : x);
                    for (int i = 0; i <= j; i++) {
                        square[j][i] += g * coef[i][t] * (axis[i] == 0 ? -z : x);
                    }
                }
            }
            double worst = 0.0;
            for (int j = 0; j < rows; j++) {
                live[j] |= sign[j] * trial[j] < -1.0e-9;
                worst = live[j] ? Math.max(worst, Math.abs(trial[j])) : worst;
            }
            if (worst < 1.0e-9) {
                return true;
            }
            ease = worst > 0.7 * last ? Math.min(1.0e-2, ease * 10.0) : Math.max(1.0e-10, ease * 0.1);
            last = worst;
            solve(square, trial, step, ease);
            double far = 0.0;
            for (int pass = 0; pass < 2; pass++) {
                double scale = far > 0.35 ? 0.35 / far : 1.0;
                for (int t = 0; t < m; t++) {
                    double s = StrictMath.sin(turn[t]);
                    double c = StrictMath.cos(turn[t]);
                    double x = side[t] * c - front[t] * s;
                    double z = front[t] * c + side[t] * s;
                    double d = 0.0;
                    for (int j = 0; j < rows; j++) {
                        d += coef[j][t] * step[j] * (axis[j] == 0 ? -z : x);
                    }
                    if (pass == 0) {
                        far = Math.max(far, Math.abs(d));
                    } else {
                        turn[t] += scale * d;
                    }
                }
            }
        }
        return last < 1.0e-6;
    }

    private void settle(int m, boolean chained) {
        if (chained) {
            for (int j = 0; j < rows; j++) {
                left[j] = want[j];
            }
            for (int t = 0; t < m; t++) {
                track(t);
                add(t, -1.0);
            }
        }
        boolean open = chained;
        for (int t = 0; t < m; t++) {
            if (chained) {
                add(t, 1.0);
            }
            yaws[t] = middle(Math.toDegrees(turn[t]));
            turn[t] = Math.toRadians(yaws[t]);
            push(yaws[t], side[t], front[t]);
            ux[t] = pair[0];
            uz[t] = pair[1];
            if (!chained) {
                continue;
            }
            add(t, -1.0);
            if (!open || t + 3 >= m) {
                continue;
            }
            for (int j = 0; j < rows; j++) {
                Arrays.fill(square[j], 0, rows, 0.0);
            }
            for (int s = t + 1; s < m; s++) {
                for (int j = 0; j < rows; j++) {
                    double g = coef[j][s] * (axis[j] == 0 ? -uz[s] : ux[s]);
                    if (g == 0.0) {
                        continue;
                    }
                    for (int i = 0; i <= j; i++) {
                        square[j][i] += g * coef[i][s] * (axis[i] == 0 ? -uz[s] : ux[s]);
                    }
                }
            }
            solve(square, left, step, 1.0e-9);
            double far = 0.0;
            for (int s = t + 1; s < m; s++) {
                far = Math.max(far, Math.abs(bent(s)));
            }
            if (far > FAR) {
                open = t + 12 < m;
                continue;
            }
            for (int s = t + 1; s < m; s++) {
                double d = bent(s);
                add(s, 1.0);
                turn[s] += d;
                track(s);
                add(s, -1.0);
            }
        }
    }

    private double bent(int t) {
        double d = 0.0;
        for (int j = 0; j < rows; j++) {
            d += coef[j][t] * step[j] * (axis[j] == 0 ? -uz[t] : ux[t]);
        }
        return d;
    }

    private void track(int t) {
        double s = StrictMath.sin(turn[t]);
        double c = StrictMath.cos(turn[t]);
        ux[t] = side[t] * c - front[t] * s;
        uz[t] = front[t] * c + side[t] * s;
    }

    private void add(int t, double sign) {
        for (int j = 0; j < rows; j++) {
            left[j] += sign * coef[j][t] * (axis[j] == 0 ? ux[t] : uz[t]);
        }
    }

    private static float middle(double degrees) {
        return (float) ((Math.floor(degrees / CELL) + 0.5) * CELL);
    }

    private boolean replay(int m) {
        sim[0].copyFrom(from);
        int bump = -1;
        for (int t = 0; t < m; t++) {
            FastPlayer q = sim[t + 1];
            q.copyFrom(sim[t]);
            q.yaw = yaws[t];
            movement.world(timeline[t]);
            movement.tick(q, keys[t]);
            FastPlayer o = old[t + 1];
            if (other(q, o) || q.inWater != o.inWater || q.sprinting != o.sprinting && keys[t] == oldKeys[t]) {
                broken = bump > 0 ? bump : t + 1;
                return false;
            }
            if (bump < 0 && q.collidedHorizontally && !o.collidedHorizontally) {
                bump = t + 1;
            }
            if (bump == t && o.sprinting != q.sprinting) {
                broken = bump;
                return false;
            }
        }
        return true;
    }

    private boolean contact(int m) {
        int at = broken - 1;
        FastPlayer q = sim[broken];
        FastPlayer o = old[broken];
        FastPlayer s = sim[at];
        double dx = s.posX - old[at].posX;
        double dz = s.posZ - old[at].posZ;
        for (int a = 0; a < 2; a++) {
            boolean stopped = q.collidedHorizontally && (a == 0 ? q.motionX == 0.0 && o.motionX != 0.0 : q.motionZ == 0.0 && o.motionZ != 0.0);
            double go = a == 0 ? o.posX - old[at].posX : o.posZ - old[at].posZ;
            double left = a == 0 ? q.posX - o.posX : q.posZ - o.posZ;
            if (stopped && (left * go >= 0.0 || flip || at == 0)) {
                double beside = a == 0 ? q.posZ - o.posZ : q.posX - o.posX;
                double kept = CLEARS && beside != 0.0 && !flip ? clear(at, a, beside) : -1.0;
                if (kept >= 0.0 && (1.0 - kept) * Math.abs(beside) < Math.abs(left)) {
                    return limit(1 - a, broken, beside > 0.0 ? 1 : -1, kept * beside);
                }
                return limit(a, broken, go > 0.0 ? 1 : -1, left);
            }
        }
        if (Math.abs(q.posY - o.posY) <= HEIGHT && q.onGround == o.onGround && Math.abs(q.motionY - o.motionY) > HEIGHT) {
            boolean moved = false;
            for (int a = 0; a < 2; a++) {
                double now = a == 0 ? q.posX : q.posZ;
                double then = a == 0 ? o.posX : o.posZ;
                if (Math.floor(now) != Math.floor(then)) {
                    moved |= limit(a, broken, now > then ? 1 : -1, Math.floor(then) + (now > then ? 1.0 : 0.0) - then);
                }
            }
            if (moved) {
                return true;
            }
        }
        boolean onlyX = at > 0 && fits(at, 0.0, dz);
        boolean onlyZ = at > 0 && fits(at, dx, 0.0);
        double keptX = onlyX ? border(at, 0.0, dz, dx, dz) : 0.0;
        double keptZ = onlyZ ? border(at, dx, 0.0, dx, dz) : 0.0;
        if (onlyX && (!onlyZ || flip != (1.0 - keptX) * Math.abs(dx) <= (1.0 - keptZ) * Math.abs(dz))) {
            return limit(0, at, dx > 0.0 ? 1 : -1, keptX * dx);
        }
        if (onlyZ) {
            return limit(1, at, dz > 0.0 ? 1 : -1, keptZ * dz);
        }
        if (at > 0 && fits(at, 0.0, 0.0)) {
            boolean first = limit(0, at, dx > 0.0 ? 1 : -1, border(at, 0.0, 0.0, dx, 0.0) * dx);
            return limit(1, at, dz > 0.0 ? 1 : -1, border(at, 0.0, 0.0, 0.0, dz) * dz) | first;
        }
        double ex = q.posX - o.posX;
        double ez = q.posZ - o.posZ;
        boolean first = limit(0, broken, ex > 0.0 ? 1 : -1, 0.5 * ex);
        return limit(1, broken, ez > 0.0 ? 1 : -1, 0.5 * ez) | first;
    }

    private boolean limit(int a, int at, int way, double bound) {
        if (at <= 0) {
            return false;
        }
        for (int j = 4; j < rows; j++) {
            if (!through[j] && axis[j] == a && rowAt[j] == at && sign[j] == way) {
                double tighter = shift[j] - way * tight[j];
                tight[j] *= 3.0;
                if (way * bound < way * tighter) {
                    tighter = bound;
                }
                shift[j] = tighter;
                return true;
            }
        }
        if (rows == ROWS) {
            return false;
        }
        through[rows] = false;
        axis[rows] = a;
        rowAt[rows] = at;
        sign[rows] = way;
        shift[rows] = bound;
        tight[rows] = 2.0 * MARGIN;
        rows++;
        return true;
    }

    private double clear(int at, int stopped, double beside) {
        if (!passes(at, stopped, 0.0 - beside)) {
            return -1.0;
        }
        double good = 0.0;
        double wrong = 1.0;
        for (int k = 0; k < 16; k++) {
            double mid = 0.5 * (good + wrong);
            if (passes(at, stopped, (mid - 1.0) * beside)) {
                good = mid;
            } else {
                wrong = mid;
            }
        }
        return good;
    }

    private boolean passes(int at, int stopped, double shift) {
        FastPlayer p = ahead;
        p.copyFrom(sim[at]);
        movement.setPosition(p, p.posX + (stopped == 0 ? 0.0 : shift), p.posY, p.posZ + (stopped == 0 ? shift : 0.0));
        p.yaw = yaws[at];
        movement.world(timeline[at]);
        movement.tick(p, keys[at]);
        return !other(p, old[at + 1]) && (stopped == 0 ? p.motionX : p.motionZ) != 0.0;
    }

    private double border(int at, double x0, double z0, double x1, double z1) {
        double good = 0.0;
        double wrong = 1.0;
        for (int k = 0; k < 16; k++) {
            double mid = 0.5 * (good + wrong);
            if (fits(at, x0 + mid * (x1 - x0), z0 + mid * (z1 - z0))) {
                good = mid;
            } else {
                wrong = mid;
            }
        }
        return good;
    }

    private boolean fits(int at, double x, double z) {
        FastPlayer o = old[at + 1];
        FastPlayer p = ahead;
        p.copyFrom(sim[at]);
        movement.setPosition(p, old[at].posX + x, p.posY, old[at].posZ + z);
        p.yaw = yaws[at];
        movement.world(timeline[at]);
        movement.tick(p, keys[at]);
        return !other(p, o) && p.inWater == o.inWater && (keys[at] != oldKeys[at] || p.sprinting == o.sprinting) && (!p.collidedHorizontally || o.collidedHorizontally);
    }

    private static boolean other(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posY - q.posY) > HEIGHT || p.onGround != q.onGround || Math.abs(p.motionY - q.motionY) > HEIGHT;
    }

    private double off(int m) {
        FastPlayer p = sim[m];
        FastPlayer q = old[m];
        return Math.max(Math.max(Math.abs(p.posX - q.posX), Math.abs(p.posZ - q.posZ)), Math.max(Math.abs(p.motionX - q.motionX), Math.abs(p.motionZ - q.motionZ)));
    }

    private boolean flags(int m) {
        FastPlayer p = sim[m];
        FastPlayer q = old[m];
        return p.sprinting == q.sprinting && p.sneaking == q.sneaking && p.jumpTicks == q.jumpTicks && p.medium == q.medium && Math.abs(p.motionY - q.motionY) < HEIGHT
                && p.collidedHorizontally == q.collidedHorizontally && p.collidedVertically == q.collidedVertically && p.inWeb == q.inWeb
                && p.jumpMovementFactor == q.jumpMovementFactor && p.prevSneak == q.prevSneak && p.prevMoveForward == q.prevMoveForward;
    }

    private static final int MOST = 60000;
    private static final int FEW = 4096;
    private double[] listX = new double[FEW];
    private double best;
    private int one;
    private int two;
    private double[] listZ = new double[FEW];
    private double[] listVx = new double[FEW];
    private double[] listVz = new double[FEW];
    private long[] made = new long[FEW];
    private int[] next = new int[FEW];
    private final int[] head = new int[BINS];

    private boolean runs(int m) {
        ahead.copyFrom(sim[m]);
        int until = Math.min(Math.min(oldKeys.length, timeline.length), m + AFTER);
        for (int t = m; t < until; t++) {
            ahead.yaw = oldYaws[t];
            movement.world(timeline[t]);
            movement.tick(ahead, oldKeys[t]);
            if (other(ahead, old[t + 1]) || ahead.sprinting != old[t + 1].sprinting) {
                if (TRACE) {
                    System.out.println("    m " + m + " rest breaks at " + (t + 1));
                    System.out.println("      old " + old[t + 1].describe());
                    System.out.println("      new " + ahead.describe());
                }
                return false;
            }
        }
        return true;
    }

    private void fine(int m, double awayX, double awayZ) {
        double[] miss = new double[4];
        for (int j = 0; j < 4; j++) {
            miss[j] = -away(j) + (j == 0 ? awayX : j == 1 ? awayZ : 0.0);
        }
        int[] ticks = new int[m];
        int count = 0;
        for (int t = m - 1; t >= 0; t--) {
            if (owned[t] > 1.0e-6 && side[t] * side[t] + front[t] * front[t] > 1.0e-6) {
                ticks[count++] = t;
            }
        }
        Arrays.fill(drifted, 0.0);
        for (int k = 0; CLEARS && k < CLOSER_STEPS && closer(ticks, Math.min(count, CLOSER_TICKS), miss); k++) {
            continue;
        }
        for (int round = 0; round < 3; round++) {
            int used = Math.min(count, round == 0 ? 20 : round == 1 ? 34 : 44);
            int reach = count < 9 ? 5 + round : count < 14 ? 3 + round : round == 0 ? 2 : 3;
            if (join(ticks, used, reach, miss)) {
                return;
            }
        }
    }

    private double[][] moves(int[] ticks, int used, int reach) {
        int wide = 2 * reach + 1;
        double[][] move = new double[used * wide][rows];
        for (int i = 0; i < used; i++) {
            int t = ticks[i];
            push(yaws[t], side[t], front[t]);
            double x = pair[0];
            double z = pair[1];
            for (int k = 0; k < wide; k++) {
                push((float) (yaws[t] + (k - reach) * CELL), side[t], front[t]);
                double[] d = move[i * wide + k];
                d[0] = coef[0][t] * (pair[0] - x);
                d[1] = coef[1][t] * (pair[1] - z);
                d[2] = coef[2][t] * (pair[0] - x);
                d[3] = coef[3][t] * (pair[1] - z);
                for (int j = 4; j < rows; j++) {
                    d[j] = coef[j][t] * (axis[j] == 0 ? pair[0] - x : pair[1] - z);
                }
            }
        }
        return move;
    }

    private boolean closer(int[] ticks, int used, double[] miss) {
        double now = worst(miss, null, null);
        if (now < CLOSE) {
            return false;
        }
        int wide = 2 * CLOSER_REACH + 1;
        double[][] move = moves(ticks, used, CLOSER_REACH);
        double[] room = room();
        int one = -1;
        int two = -1;
        for (int i = 0; i < used; i++) {
            for (int o = i + 1; o < used; o++) {
                for (int k = 0; k < wide; k++) {
                    double[] a = move[i * wide + k];
                    for (int l = 0; l < wide; l++) {
                        double[] b = move[o * wide + l];
                        double off = worst(miss, a, b);
                        if (off < now && calm(a, b, room)) {
                            now = off;
                            one = i * wide + k;
                            two = o * wide + l;
                        }
                    }
                }
            }
        }
        if (one < 0) {
            return false;
        }
        for (int j = 0; j < rows; j++) {
            double d = move[one][j] + move[two][j];
            drifted[j] += d;
            if (j < 4) {
                miss[j] -= d;
            }
        }
        apply(ticks, (long) one << 32 | two, wide, CLOSER_REACH);
        return true;
    }

    private static double worst(double[] miss, double[] a, double[] b) {
        double out = 0.0;
        for (int j = 0; j < 4; j++) {
            out = Math.max(out, Math.abs(miss[j] - (a == null ? 0.0 : a[j] + b[j])));
        }
        return out;
    }

    private boolean calm(double[] a, double[] b, double[] room) {
        for (int j = 4; j < rows; j++) {
            double d = a[j] + b[j];
            if (sign[j] * d >= room[j] || !through[j] && sign[j] * d <= -0.01) {
                return false;
            }
        }
        return true;
    }

    private double[] room() {
        double[] room = new double[rows];
        for (int j = 4; j < rows; j++) {
            room[j] = through[j] ? BUDGE - sign[j] * drifted[j] : Math.max(BUDGE, 0.5 * sign[j] * (shift[j] - away(j))) - sign[j] * drifted[j];
        }
        return room;
    }

    private boolean join(int[] ticks, int used, int reach, double[] miss) {
        int wide = 2 * reach + 1;
        double[][] move = moves(ticks, used, reach);
        double[] room = room();
        Arrays.fill(head, -1);
        best = 0.6 * SAME;
        one = -1;
        two = -1;
        int n = 0;
        for (int i = 0; i < used; i++) {
            for (int o = i + 1; o < used; o++) {
                for (int k = 0; k < wide; k++) {
                    double[] a = move[i * wide + k];
                    for (int l = 0; l < wide && n < MOST; l++) {
                        double[] b = move[o * wide + l];
                        if (!calm(a, b, room)) {
                            continue;
                        }
                        if (n == made.length) {
                            roomier();
                        }
                        listX[n] = a[0] + b[0];
                        listZ[n] = a[1] + b[1];
                        listVx[n] = a[2] + b[2];
                        listVz[n] = a[3] + b[3];
                        made[n] = (long) (i * wide + k) << 32 | o * wide + l;
                        meet(n, miss, wide);
                        int h = bin(floor(listX[n]), floor(listZ[n]));
                        next[n] = head[h];
                        head[h] = n++;
                    }
                }
            }
        }
        if (one < 0) {
            return false;
        }
        apply(ticks, made[one], wide, reach);
        apply(ticks, made[two], wide, reach);
        return true;
    }

    private void roomier() {
        int most = Math.min(MOST, 2 * made.length);
        listX = Arrays.copyOf(listX, most);
        listZ = Arrays.copyOf(listZ, most);
        listVx = Arrays.copyOf(listVx, most);
        listVz = Arrays.copyOf(listVz, most);
        made = Arrays.copyOf(made, most);
        next = Arrays.copyOf(next, most);
    }

    private void meet(int i, double[] miss, int wide) {
        double x = miss[0] - listX[i];
        double z = miss[1] - listZ[i];
        int lastX = floor(x + best);
        int lastZ = floor(z + best);
        for (int bx = floor(x - best); bx <= lastX; bx++) {
            for (int bz = floor(z - best); bz <= lastZ; bz++) {
                for (int e = head[bin(bx, bz)]; e >= 0; e = next[e]) {
                    if (Math.abs(listX[e] - x) < best) {
                        meets(i, e, x, z, miss, wide);
                    }
                }
            }
        }
    }

    private void meets(int i, int e, double x, double z, double[] miss, int wide) {
        double off = Math.max(Math.abs(listX[e] - x), Math.abs(listZ[e] - z));
        off = Math.max(off, 0.5 * Math.max(Math.abs(listVx[e] - (miss[2] - listVx[i])), Math.abs(listVz[e] - (miss[3] - listVz[i]))));
        if (off < best && apart(made[i], made[e], wide)) {
            best = off;
            one = i;
            two = e;
        }
    }

    private static int floor(double v) {
        return (int) Math.floor(v / BIN);
    }

    private static int bin(int x, int z) {
        int h = x * 73856093 ^ z * 19349663;
        return (h ^ h >>> 15) & BINS - 1;
    }

    private static boolean apart(long a, long b, int wide) {
        int a0 = (int) (a >> 32) / wide;
        int a1 = (int) a / wide;
        int b0 = (int) (b >> 32) / wide;
        int b1 = (int) b / wide;
        return a0 != b0 && a0 != b1 && a1 != b0 && a1 != b1;
    }

    private void apply(int[] ticks, long code, int wide, int reach) {
        for (int part : new int[]{(int) (code >> 32), (int) code}) {
            int t = ticks[part / wide];
            yaws[t] = (float) (yaws[t] + (part % wide - reach) * CELL);
            turn[t] = Math.toRadians(yaws[t]);
            push(yaws[t], side[t], front[t]);
            ux[t] = pair[0];
            uz[t] = pair[1];
        }
    }
}
