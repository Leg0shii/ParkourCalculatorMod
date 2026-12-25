package de.legoshi.parkourcalc.core.route.model;

import java.util.Arrays;
import java.util.function.BooleanSupplier;

public final class RowsReturn {

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public int ticks;
    }

    public static final double SAME = 1.0e-6;
    private static final double NEARLY = 2.0e-4;
    private static final int ENDS = 4;
    private static final int ROWS = 20;
    private static final int TRIES = 30;
    private static final int OUTER = 7;
    private static final int BREAKS = 14;
    private static final double MARGIN = 2.0e-5;
    private static final double SPEED = 8.0;
    private static final double HEIGHT = 1.0e-9;
    private static final double BUDGE = 1.0e-5;
    private static final double FAR = 0.01;
    private static final double AWAY = 4.0e-7;
    private static final int AFTER = 100;
    private static final int HALVINGS = 16;
    private static final int JOINED = 20;
    private static final int PAIRS = 1 << 13;
    private static final double BIN = 2.0e-6;

    private final int end;
    private final FastWorld[] timeline;
    private final FastPlayer from;
    private final int[] keys;
    private final float[] oldYaws;
    private final FastPlayer[] old;
    private final int joint;
    private final FastPlayer came;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final FastPlayer ahead = new FastPlayer();
    private final FastPlayer[] sim;
    private int broken;

    private final double[] side;
    private final double[] front;
    private final double[] reach;
    private final double[][] oldPush;
    private final double[][] push;
    private final double[] turn;
    private final float[] yaws;

    private final double[][] kin;
    private final double[][] gain;
    private final double[][] damp;
    private final boolean[][] hit;

    private int rows = ENDS;
    private final int[] axis = new int[ROWS];
    private final int[] rowAt = new int[ROWS];
    private final int[] sign = new int[ROWS];
    private final double[] shift = new double[ROWS];
    private final double[] tight = new double[ROWS];
    private final double[] want = new double[ROWS];
    private final double[][] coef;
    private final double[] atPlace = new double[ROWS];
    private final double[] atDrift = new double[ROWS];
    private final double[] jointPlace = new double[ROWS];
    private final double[] jointDrift = new double[ROWS];

    private final boolean[] live = new boolean[ROWS];
    private final double[] lambda = new double[ROWS];
    private final double[] left = new double[ROWS];
    private final double[] trial = new double[ROWS];
    private final double[] slope = new double[ROWS];
    private final double[] step = new double[ROWS];
    private final double[][] square = new double[ROWS][ROWS];

    private RowsReturn(FastWorld[] timeline, FastPlayer from, int[] keys, float[] oldYaws, FastPlayer[] old, int joint, FastPlayer came, int end, BooleanSupplier stopped) {
        this.end = end;
        this.timeline = timeline;
        this.from = from;
        this.keys = keys;
        this.oldYaws = oldYaws;
        this.old = old;
        this.joint = came == null ? 0 : joint;
        this.came = came;
        this.stopped = stopped;
        movement = Movement189.on(timeline[0]);
        sim = new FastPlayer[end + 1];
        for (int i = 0; i <= end; i++) sim[i] = new FastPlayer();
        side = new double[end];
        front = new double[end];
        reach = new double[end];
        oldPush = new double[2][end];
        push = new double[2][end];
        turn = new double[end];
        yaws = new float[end];
        kin = new double[2][end];
        gain = new double[2][end];
        damp = new double[2][end];
        hit = new boolean[2][end];
        coef = new double[ROWS][end];
    }

    public static Result back(FastWorld[] timeline, FastPlayer from, int[] oldKeys, float[] oldYaws, FastPlayer[] oldStates, int least, int most) {
        return back(timeline, from, oldKeys, oldYaws, oldStates, 0, null, least, most, () -> false);
    }

    public static Result back(FastWorld[] timeline, FastPlayer from, int[] oldKeys, float[] oldYaws, FastPlayer[] oldStates, int joint, FastPlayer came,
                              int least, int most, BooleanSupplier stopped) {
        int end = Math.min(Math.min(most, oldKeys.length), Math.min(timeline.length, oldStates.length - 1));
        if (Math.max(1, least) > end) return new Result();
        return new RowsReturn(timeline, from, oldKeys, oldYaws, oldStates, joint, came, end, stopped).run(Math.max(1, least));
    }

    private Result run(int least) {
        Result out = new Result();
        pushes();
        int low = least;
        int skip = 1;
        for (int k = 0; k < TRIES && low <= end && !stopped.getAsBoolean(); k++) {
            int m = first(low);
            if (m < 0) return out;
            if (attempt(m)) {
                out.keys = Arrays.copyOf(keys, m);
                out.yaws = Arrays.copyOf(yaws, m);
                out.ticks = m;
                return out;
            }
            low = m + skip;
            if (skip > 1 || k > 2) skip++;
        }
        return out;
    }

    private int first(int low) {
        if (!reaches(end)) return -1;
        int no = low - 1;
        int yes = end;
        for (int stride = 4; no + stride < yes; stride *= 2) {
            if (reaches(no + stride)) {
                yes = no + stride;
            } else {
                no += stride;
            }
        }
        while (yes - no > 1) {
            int mid = (yes + no) >>> 1;
            if (reaches(mid)) {
                yes = mid;
            } else {
                no = mid;
            }
        }
        reaches(yes);
        return yes;
    }

    private boolean reaches(int m) {
        for (int j = ENDS; j < rows; j++) {
            if (rowAt[j] > m) return false;
        }
        sim[0].copyFrom(from);
        return linear(m, 0);
    }

    private boolean linear(int m, int since) {
        gates(old, 0, m);
        gates(sim, 0, since);
        coefficients(m, since);
        wanted(since);
        return project(m);
    }

    private void pushes() {
        for (int t = 0; t < end; t++) {
            FastPlayer p = old[t];
            int key = keys[t];
            float scale = (key & FastMovement.SNEAK) != 0 ? 0.3F : 1.0F;
            float forward = (((key & FastMovement.W) != 0 ? 1.0F : 0.0F) - ((key & FastMovement.S) != 0 ? 1.0F : 0.0F)) * scale * 0.98F;
            float strafe = (((key & FastMovement.A) != 0 ? 1.0F : 0.0F) - ((key & FastMovement.D) != 0 ? 1.0F : 0.0F)) * scale * 0.98F;
            boolean sprint = old[t + 1].sprinting;
            double leap = 0.0;
            double power = p.jumpMovementFactor;
            if ((old[t + 1].medium & (Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA)) != 0) {
                power = 0.02F;
            } else if (p.onGround) {
                double slip = slip(p, t) * 0.91;
                power = 0.1 * (sprint ? 1.3 : 1.0) * (1.0 + 0.2 * p.speed) * (1.0 - 0.15 * p.slowness) * 0.16277136 / (slip * slip * slip);
                leap = (key & FastMovement.JUMP) != 0 && p.jumpTicks <= 1 && sprint ? 0.2 : 0.0;
            }
            power /= Math.max(1.0, Far.of(forward, strafe));
            side[t] = strafe * power;
            front[t] = forward * power + leap;
            push(oldPush, t, oldYaws[t]);
            reach[t] = Far.of(side[t], front[t]);
        }
    }

    private void push(double[][] into, int t, float yaw) {
        float rad = yaw * (float) Math.PI / 180.0F;
        double s = Sines.sin(rad);
        double c = Sines.cos(rad);
        into[0][t] = side[t] * c - front[t] * s;
        into[1][t] = front[t] * c + side[t] * s;
    }

    private double slip(FastPlayer p, int t) {
        return timeline[t].at((int) Math.floor(p.posX), (int) Math.floor(p.minY) - 1, (int) Math.floor(p.posZ)).slipperiness;
    }

    private static double place(FastPlayer p, int a) {
        return a == 0 ? p.posX : p.posZ;
    }

    private static double speed(FastPlayer p, int a) {
        return a == 0 ? p.motionX : p.motionZ;
    }

    private static boolean held(FastPlayer p, int a) {
        return p.collidedHorizontally && speed(p, a) == 0.0;
    }

    private void gates(FastPlayer[] states, int since, int m) {
        for (int t = since; t < m; t++) {
            FastPlayer p = states[t];
            FastPlayer q = states[t + 1];
            double f = (q.medium & Movement189.MEDIUM_WATER) != 0 ? 0.8 : (q.medium & Movement189.MEDIUM_LAVA) != 0 ? 0.5 : p.onGround ? slip(p, t) * 0.91 : 0.91;
            if ((q.medium & Movement189.MEDIUM_SOUL_SAND) != 0) f *= 0.4;
            for (int a = 0; a < 2; a++) {
                boolean clings = (q.medium & Movement189.MEDIUM_LADDER) != 0 && Math.abs(place(q, a) - place(p, a)) > 0.1499999;
                kin[a][t] = Math.abs(speed(p, a)) < 0.005 ? 0.0 : 1.0;
                gain[a][t] = clings ? 0.0 : p.inWeb ? 0.25 : 1.0;
                damp[a][t] = clings || p.inWeb ? 0.0 : f;
                hit[a][t] = held(q, a);
            }
        }
    }

    private void coefficients(int m, int since) {
        for (int j = 0; j < rows; j++) {
            if (j < ENDS) {
                axis[j] = j & 1;
                rowAt[j] = m;
            }
            int a = axis[j];
            int base = Math.min(since, rowAt[j]);
            double place = j == 2 || j == 3 ? 0.0 : 1.0;
            double drift = j == 2 || j == 3 ? SPEED : 0.0;
            double[] c = coef[j];
            Arrays.fill(c, rowAt[j], end, 0.0);
            for (int t = rowAt[j]; t >= 0; t--) {
                if (t == joint) {
                    jointPlace[j] = place;
                    jointDrift[j] = drift;
                }
                if (t == base) {
                    atPlace[j] = place;
                    atDrift[j] = drift;
                }
                if (t == 0) break;
                if (hit[a][t - 1]) {
                    place = 0.0;
                    drift = 0.0;
                }
                c[t - 1] = place * gain[a][t - 1] + drift * damp[a][t - 1];
                drift = kin[a][t - 1] * c[t - 1];
            }
        }
    }

    private void wanted(int since) {
        for (int j = 0; j < rows; j++) {
            int a = axis[j];
            int base = Math.min(since, rowAt[j]);
            double sum = shift[j] - sign[j] * MARGIN - apart(j, sim[base], old[base], atPlace[j], atDrift[j]);
            for (int t = 0; t < rowAt[j]; t++) {
                sum += coef[j][t] * (t < base ? push[a][t] : oldPush[a][t]);
            }
            if (joint > base && rowAt[j] >= joint) sum -= apart(j, came, old[joint], jointPlace[j], jointDrift[j]);
            want[j] = sum;
        }
    }

    private double apart(int j, FastPlayer p, FastPlayer q, double place, double drift) {
        return place * (place(p, axis[j]) - place(q, axis[j])) + drift * (speed(p, axis[j]) - speed(q, axis[j]));
    }

    private double away(int j) {
        boolean speed = j == 2 || j == 3;
        return apart(j, sim[rowAt[j]], old[rowAt[j]], speed ? 0.0 : 1.0, speed ? SPEED : 0.0);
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
            double r = reach[t];
            sure += r * Far.of(gx, gz);
            double x = oldPush[0][t] + gx;
            double z = oldPush[1][t] + gz;
            double n = Far.of(x, z);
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
            if (!slopes) continue;
            push[0][t] = x;
            push[1][t] = z;
            for (int j = 0; j < rows; j++) {
                double c = coef[j][t];
                if (c == 0.0) continue;
                slope[j] += c * push[axis[j]][t];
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
                if (live[j]) worst = Math.max(worst, Math.abs(slope[j]));
            }
            if (worst < 1.0e-6) return true;
            solve(slope, 1.0e-10);
            double down = 0.0;
            for (int j = 0; j < rows; j++) down += step[j] * slope[j];
            double next = Double.POSITIVE_INFINITY;
            double scale = 1.0;
            for (int cut = 0; cut < 20 && !(next <= now - 1.0e-4 * scale * down); cut++) {
                scale = cut == 0 ? 1.0 : scale * 0.4;
                for (int j = 0; j < rows; j++) {
                    trial[j] = lambda[j] - scale * step[j];
                    if (sign[j] * trial[j] > 0.0) trial[j] = 0.0;
                }
                next = value(trial, m, false);
                if (next == Double.NEGATIVE_INFINITY) return false;
            }
            if (!(next <= now - 1.0e-4 * scale * down)) return worst < 1.0e-4;
            System.arraycopy(trial, 0, lambda, 0, rows);
            now = value(lambda, m, true);
        }
        return false;
    }

    private void solve(double[] b, double ease) {
        double[][] a = square;
        double[] x = step;
        double most = 0.0;
        for (int j = 0; j < rows; j++) most = Math.max(most, a[j][j]);
        double add = ease * most + 1.0e-14;
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < j; i++) {
                if (!live[i] || !live[j]) a[j][i] = 0.0;
            }
            a[j][j] = live[j] ? a[j][j] + add : 1.0;
            for (int i = 0; i <= j; i++) {
                double sum = a[j][i];
                for (int k = 0; k < i; k++) sum -= a[j][k] * a[i][k];
                a[j][i] = i == j ? Math.sqrt(Math.max(sum, add)) : sum / a[i][i];
            }
        }
        for (int j = 0; j < rows; j++) {
            double sum = live[j] ? b[j] : 0.0;
            for (int k = 0; k < j; k++) sum -= a[j][k] * x[k];
            x[j] = sum / a[j][j];
        }
        for (int j = rows - 1; j >= 0; j--) {
            double sum = x[j];
            for (int k = j + 1; k < rows; k++) sum -= a[k][j] * x[k];
            x[j] = sum / a[j][j];
        }
    }

    private boolean attempt(int m) {
        double before = Double.POSITIVE_INFINITY;
        int breaks = 0;
        aim(m);
        for (int it = 0; it < OUTER && !stopped.getAsBoolean(); it++) {
            if (!bend(m)) return false;
            settle(m, it > 0);
            if (!replay(m)) {
                if (!contact() || breaks++ == BREAKS || !linear(m, broken - 1)) return false;
                aim(m);
                it = -1;
                before = Double.POSITIVE_INFINITY;
                continue;
            }
            double off = off(m);
            gates(sim, 0, m);
            coefficients(m, m);
            wanted(m);
            if (off < NEARLY) {
                if (off > SAME) {
                    join(m, 0.0, 0.0);
                    if (!replay(m)) {
                        contact();
                        return false;
                    }
                    off = off(m);
                }
                if (off <= SAME) return lands(m);
                wanted(m);
            }
            if (off == before || it > 2 && off > 0.5 * before) return false;
            before = off;
        }
        return false;
    }

    private boolean lands(int m) {
        if (!flags(sim[m], old[m])) return false;
        for (int k = 0; k < 5; k++) {
            if (off(m) <= SAME && runs(m)) return true;
            join(m, (k & 1) == 0 ? AWAY : -AWAY, (k & 2) == 0 ? AWAY : -AWAY);
            if (!replay(m)) return false;
        }
        return false;
    }

    private void aim(int m) {
        double way = 1.0;
        for (int t = 0; t < m; t++) {
            double near = Math.toRadians(oldYaws[t]);
            turn[t] = near;
            yaws[t] = oldYaws[t];
            if (reach[t] < 1.0e-9) continue;
            double n = Far.of(push[0][t], push[1][t]);
            double wide = n >= reach[t] ? 0.0 : Math.acos(n / reach[t]);
            if (wide < 1.0e-3) wide = 0.0;
            double heading = Math.atan2(-push[0][t], push[1][t]) + Math.atan2(side[t], front[t]) + way * wide;
            if (wide > 0.0) way = -way;
            turn[t] = heading + 2.0 * Math.PI * Math.rint((near - heading) / (2.0 * Math.PI));
        }
    }

    private void track(int t) {
        double s = StrictMath.sin(turn[t]);
        double c = StrictMath.cos(turn[t]);
        push[0][t] = side[t] * c - front[t] * s;
        push[1][t] = front[t] * c + side[t] * s;
    }

    private double swing(int j, int t) {
        return coef[j][t] * (axis[j] == 0 ? -push[1][t] : push[0][t]);
    }

    private void squares(int first, int m) {
        for (int j = 0; j < rows; j++) Arrays.fill(square[j], 0, rows, 0.0);
        for (int t = first; t < m; t++) {
            for (int j = 0; j < rows; j++) {
                double g = swing(j, t);
                for (int i = 0; g != 0.0 && i <= j; i++) square[j][i] += g * swing(i, t);
            }
        }
    }

    private double bent(int t) {
        double d = 0.0;
        for (int j = 0; j < rows; j++) d += step[j] * swing(j, t);
        return d;
    }

    private double widest(int first, int m) {
        double far = 0.0;
        for (int t = first; t < m; t++) far = Math.max(far, Math.abs(bent(t)));
        return far;
    }

    private void add(double[] sum, int t, double sign) {
        for (int j = 0; j < rows; j++) sum[j] += sign * coef[j][t] * push[axis[j]][t];
    }

    private boolean bend(int m) {
        double last = Double.POSITIVE_INFINITY;
        double ease = 1.0e-7;
        for (int j = 0; j < rows; j++) live[j] = sign[j] == 0;
        for (int it = 0; it < 40; it++) {
            System.arraycopy(want, 0, trial, 0, rows);
            for (int t = 0; t < m; t++) {
                track(t);
                add(trial, t, -1.0);
            }
            double worst = 0.0;
            for (int j = 0; j < rows; j++) {
                live[j] |= sign[j] * trial[j] < -1.0e-9;
                if (live[j]) worst = Math.max(worst, Math.abs(trial[j]));
            }
            if (worst < 1.0e-9) return true;
            ease = worst > 0.7 * last ? Math.min(1.0e-2, ease * 10.0) : Math.max(1.0e-10, ease * 0.1);
            last = worst;
            squares(0, m);
            solve(trial, ease);
            double scale = Math.min(1.0, 0.35 / widest(0, m));
            for (int t = 0; t < m; t++) turn[t] += scale * bent(t);
        }
        return last < 1.0e-6;
    }

    private void settle(int m, boolean chained) {
        System.arraycopy(want, 0, left, 0, rows);
        for (int t = 0; t < m; t++) {
            track(t);
            add(left, t, -1.0);
        }
        boolean open = chained;
        for (int t = 0; t < m; t++) {
            add(left, t, 1.0);
            yaws[t] = (float) ((Math.floor(Math.toDegrees(turn[t]) / FacingTurn.CELL) + 0.5) * FacingTurn.CELL);
            turned(t);
            add(left, t, -1.0);
            if (!open || t + 3 >= m) continue;
            squares(t + 1, m);
            solve(left, 1.0e-9);
            if (widest(t + 1, m) > FAR) {
                open = t + 12 < m;
                continue;
            }
            for (int s = t + 1; s < m; s++) {
                add(left, s, 1.0);
                turn[s] += bent(s);
                track(s);
                add(left, s, -1.0);
            }
        }
    }

    private void turned(int t) {
        turn[t] = Math.toRadians(yaws[t]);
        push(push, t, yaws[t]);
    }

    private boolean replay(int m) {
        sim[0].copyFrom(from);
        int bump = -1;
        for (int t = 0; t < m; t++) {
            FastPlayer q = sim[t + 1];
            FastPlayer o = old[t + 1];
            q.copyFrom(sim[t]);
            play(q, t, yaws[t]);
            if (other(q, o) || q.inWater != o.inWater || q.sprinting != o.sprinting) {
                broken = bump > 0 ? bump : t + 1;
                return false;
            }
            if (bump < 0 && q.collidedHorizontally && !o.collidedHorizontally) bump = t + 1;
        }
        return true;
    }

    private void play(FastPlayer p, int t, float yaw) {
        p.yaw = yaw;
        movement.world(timeline[t]);
        movement.tick(p, keys[t]);
    }

    private boolean contact() {
        int at = broken - 1;
        FastPlayer q = sim[broken];
        FastPlayer o = old[broken];
        for (int a = 0; a < 2; a++) {
            double go = place(o, a) - place(old[at], a);
            double left = place(q, a) - place(o, a);
            if (held(q, a) && speed(o, a) != 0.0 && (left * go >= 0.0 || at == 0)) return limit(a, broken, go, left);
        }
        if (Math.abs(q.posY - o.posY) <= HEIGHT && q.onGround == o.onGround && Math.abs(q.motionY - o.motionY) > HEIGHT) {
            boolean moved = false;
            for (int a = 0; a < 2; a++) {
                double now = place(q, a);
                double then = place(o, a);
                if (Math.floor(now) != Math.floor(then)) {
                    moved |= limit(a, broken, now - then, Math.floor(then) + (now > then ? 1.0 : 0.0) - then);
                }
            }
            if (moved) return true;
        }
        double dx = place(sim[at], 0) - place(old[at], 0);
        double dz = place(sim[at], 1) - place(old[at], 1);
        boolean onlyX = at > 0 && fits(at, 0.0, dz);
        boolean onlyZ = at > 0 && fits(at, dx, 0.0);
        double keptX = onlyX ? border(at, 0.0, dz, dx, dz) : 0.0;
        double keptZ = onlyZ ? border(at, dx, 0.0, dx, dz) : 0.0;
        if (onlyX && (!onlyZ || (1.0 - keptX) * Math.abs(dx) <= (1.0 - keptZ) * Math.abs(dz))) return limit(0, at, dx, keptX * dx);
        if (onlyZ) return limit(1, at, dz, keptZ * dz);
        if (at > 0 && fits(at, 0.0, 0.0)) {
            boolean first = limit(0, at, dx, border(at, 0.0, 0.0, dx, 0.0) * dx);
            return limit(1, at, dz, border(at, 0.0, 0.0, 0.0, dz) * dz) | first;
        }
        double ex = place(q, 0) - place(o, 0);
        double ez = place(q, 1) - place(o, 1);
        return limit(0, broken, ex, 0.5 * ex) | limit(1, broken, ez, 0.5 * ez);
    }

    private boolean limit(int a, int at, double toward, double bound) {
        int way = toward > 0.0 ? 1 : -1;
        if (at <= 0) return false;
        for (int j = ENDS; j < rows; j++) {
            if (axis[j] != a || rowAt[j] != at || sign[j] != way) continue;
            double tighter = shift[j] - way * tight[j];
            tight[j] *= 3.0;
            shift[j] = way * bound < way * tighter ? bound : tighter;
            return true;
        }
        if (rows == ROWS) return false;
        axis[rows] = a;
        rowAt[rows] = at;
        sign[rows] = way;
        shift[rows] = bound;
        tight[rows++] = 2.0 * MARGIN;
        return true;
    }

    private double border(int at, double x0, double z0, double x1, double z1) {
        double good = 0.0;
        double wrong = 1.0;
        for (int k = 0; k < HALVINGS; k++) {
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
        play(p, at, yaws[at]);
        return !other(p, o) && p.inWater == o.inWater && p.sprinting == o.sprinting && (!p.collidedHorizontally || o.collidedHorizontally);
    }

    private static boolean other(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posY - q.posY) > HEIGHT || p.onGround != q.onGround || Math.abs(p.motionY - q.motionY) > HEIGHT;
    }

    private double off(int m) {
        double out = 0.0;
        for (int a = 0; a < 2; a++) {
            out = Math.max(out, Math.max(Math.abs(place(sim[m], a) - place(old[m], a)), Math.abs(speed(sim[m], a) - speed(old[m], a))));
        }
        return out;
    }

    private static boolean flags(FastPlayer p, FastPlayer q) {
        return p.sprinting == q.sprinting && p.sneaking == q.sneaking && p.jumpTicks == q.jumpTicks && p.medium == q.medium && Math.abs(p.motionY - q.motionY) < HEIGHT
                && p.collidedHorizontally == q.collidedHorizontally && p.collidedVertically == q.collidedVertically && p.inWeb == q.inWeb
                && p.jumpMovementFactor == q.jumpMovementFactor && p.prevSneak == q.prevSneak && p.prevMoveForward == q.prevMoveForward;
    }

    private boolean runs(int m) {
        ahead.copyFrom(sim[m]);
        int until = Math.min(Math.min(keys.length, timeline.length), m + AFTER);
        for (int t = m; t < until; t++) {
            play(ahead, t, oldYaws[t]);
            if (other(ahead, old[t + 1]) || ahead.sprinting != old[t + 1].sprinting) return false;
        }
        return true;
    }

    private void join(int m, double awayX, double awayZ) {
        int[] ticks = new int[JOINED];
        int count = 0;
        for (int t = m - 1; t >= 0 && count < JOINED; t--) {
            if (reach[t] > 1.0e-3) ticks[count++] = t;
        }
        int cells = count < 9 ? 5 : count < 14 ? 3 : 2;
        int wide = 2 * cells + 1;
        double[][] move = new double[count * wide][rows];
        for (int i = 0; i < move.length; i++) {
            int t = ticks[i / wide];
            push(push, t, (float) (yaws[t] + (i % wide - cells) * FacingTurn.CELL));
            for (int j = 0; j < rows; j++) move[i][j] = coef[j][t] * push[axis[j]][t];
            turned(t);
            for (int j = 0; j < rows; j++) move[i][j] -= coef[j][t] * push[axis[j]][t];
        }
        double[] room = new double[rows];
        for (int j = ENDS; j < rows; j++) room[j] = Math.max(BUDGE, 0.5 * sign[j] * (shift[j] - away(j)));
        double[] miss = {awayX - away(0), awayZ - away(1), -away(2), -away(3)};
        double[][] pairs = new double[PAIRS][];
        int[] made = new int[PAIRS];
        int[] next = new int[PAIRS];
        int[] head = new int[PAIRS];
        double best = 0.6 * SAME;
        long found = -1L;
        int n = 0;
        for (int a = 0; a < move.length; a++) {
            for (int b = (a / wide + 1) * wide; b < move.length; b++) {
                if (!calm(move[a], move[b], room)) continue;
                double[] d = new double[ENDS];
                for (int j = 0; j < ENDS; j++) d[j] = move[a][j] + move[b][j];
                int one = a << 16 | b;
                for (int cell = 0; cell < 4; cell++) {
                    for (int e = head[bin(miss[0] - d[0], miss[1] - d[1], cell)]; e > 0; e = next[e]) {
                        double off = 0.0;
                        for (int j = 0; j < ENDS; j++) off = Math.max(off, (j < 2 ? 1.0 : 0.5) * Math.abs(miss[j] - d[j] - pairs[e][j]));
                        if (off < best && apart(one, made[e], wide)) {
                            best = off;
                            found = (long) one << 32 | made[e];
                        }
                    }
                }
                pairs[++n] = d;
                made[n] = one;
                int bin = bin(d[0] + 0.5 * BIN, d[1] + 0.5 * BIN, 0);
                next[n] = head[bin];
                head[bin] = n;
            }
        }
        for (int k = 0; found >= 0L && k < 64; k += 16) {
            int part = (int) (found >> k & 0xFFFF);
            int t = ticks[part / wide];
            yaws[t] = (float) (yaws[t] + (part % wide - cells) * FacingTurn.CELL);
            turned(t);
        }
    }

    private static int bin(double x, double z, int cell) {
        int h = (int) (Math.floor(x / BIN) + (cell & 1)) * 73856093 ^ (int) (Math.floor(z / BIN) + (cell >> 1)) * 19349663;
        return (h ^ h >>> 15) & PAIRS - 1;
    }

    private boolean calm(double[] a, double[] b, double[] room) {
        for (int j = ENDS; j < rows; j++) {
            double sum = sign[j] * (a[j] + b[j]);
            if (sum >= room[j] || sum <= -0.01) return false;
        }
        return true;
    }

    private static boolean apart(int one, int two, int wide) {
        int a = (one >> 16) / wide;
        int b = (one & 0xFFFF) / wide;
        int c = (two >> 16) / wide;
        int d = (two & 0xFFFF) / wide;
        return a != c && a != d && b != c && b != d;
    }
}
