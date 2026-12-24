package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.Arrays;

public final class EvenTurnsFit {

    public static final int MOST = 90;
    static final double LIMIT = 60.0;
    private static final int ROWS = 12;
    private static final int NUDGE = 6;
    private static final int RUN = 8;
    private static final double SPEED = 10.0;
    private static final double SAME = 1.0e-7;
    private static final double CLOSE = 4.0e-4;
    private static final double GOOD = 1.0e-6;
    private static final double STEP = 360.0 / 65536.0;
    static final double STYLE = 30.0;
    private static final double KNEE = 45.0;
    private static final double STEEP = 0.15;
    static final int AROUND = 14;
    private static final double WATCH = 30.0;
    private static final double EVEN = 1.0;
    private static final double BEND = 8.0;
    private static final double LENGTH = 0.3;
    private static final double SWAP = 3.0;
    private static final double ROOM = 2.0e-4;
    private static final double LONGEST = 35.0;
    private static final double HELD = 1.0e9;
    private static final double RAD = Math.PI / 180.0;
    private static final double[] SIDE = {0.0, 0.0, 180.0, 0.0, -90.0, -45.0, -135.0, -90.0, 90.0, 45.0, 135.0, 90.0, 0.0, 0.0, 180.0, 0.0};

    public final FastPlayer[] trace = new FastPlayer[MOST + 1];
    public final int[] keys = new int[MOST];
    public final double[] yaw = new double[MOST];
    public final float[] cast = new float[MOST];
    double cost;
    double lead;
    double[] head = new double[0];
    double[] tail = new double[0];
    double trail;
    public boolean open;
    public int heldFrom = -1;
    public int heldTo = -2;
    public double[] stay;
    public GoalReach goal;
    boolean styled;
    int first;
    double from;
    double came;
    double[] sliceYaw;
    int[] sliceKeys;
    double[][] slicePlace;
    double off;
    int broke;
    int pins;
    private final FastWorld[] worlds;
    private final FastPlayer[] old;
    private final Movement189 movement;
    private final int[] pinned = new int[4];
    private final double[] pinX = new double[4];
    private final double[] pinZ = new double[4];
    private final double[] room = new double[4];
    private final FastPlayer test = new FastPlayer();
    private final double[][] line = new double[ROWS][MOST];
    private final double[] miss = new double[ROWS];
    private final double[] main = new double[MOST];
    private final double[] beside = new double[MOST];
    private final double[] far = new double[MOST];
    private final double[] low1 = new double[MOST];
    private final double[] low2 = new double[MOST];
    private final double[] pivot = new double[MOST];
    private final double[] pull = new double[MOST];
    private final double[][] sent = new double[ROWS + 1][MOST];
    private final double[][] push = new double[2][MOST];
    private final double[][] slow = new double[2][MOST];
    private final boolean[][] stuck = new boolean[2][MOST];
    private final boolean[][] still = new boolean[2][MOST];
    private final double[][] system = new double[ROWS][ROWS + 1];
    private double[] nudges = new double[0];
    private double[] keyed = new double[0];
    private double[] keyedNext = new double[0];
    private int[] pair = new int[0];
    private int[] pairNext = new int[0];
    private double nearest;

    public EvenTurnsFit(FastWorld[] worlds, FastPlayer[] old) {
        this.worlds = worlds;
        this.old = old;
        movement = new Movement189(worlds[0]);
        for (int i = 0; i < trace.length; i++) {
            trace[i] = new FastPlayer();
        }
    }

    public static double side(int keys) {
        return SIDE[keys & 15];
    }

    public static double turn(double from, double to) {
        return FacingTurn.least(to - from);
    }

    static double price(double d) {
        double a = Math.abs(d);
        double over = Math.max(0.0, a - KNEE);
        return LENGTH * a + Math.min(60.0, STEEP * over * over) + (a > LIMIT ? 60.0 + a - LIMIT : 0.0);
    }

    static double watch(double[] turns) {
        return WATCH * WatchScore.ofDeltas(turns).cost;
    }

    static double even(double before, double now) {
        return EVEN * BEND * Math.log(1.0 + Math.abs(now - before) / BEND);
    }

    public static double whole(double first, int[] keys, float[] yaws) {
        double[] turns = new double[keys.length];
        double sum = 0.0;
        for (int i = 0; i < turns.length; i++) {
            turns[i] = turn(i == 0 ? first : yaws[i - 1], yaws[i]);
            sum += price(turns[i]) + even(i == 0 ? 0.0 : turns[i - 1], turns[i]) + (i == 0 ? 0.0 : swap(keys[i - 1], keys[i]));
        }
        return sum + watch(turns);
    }

    static double swap(int before, int after) {
        return ((before ^ after) & 15) != 0 ? SWAP : 0.0;
    }

    private void forward(int a, int n) {
        broke = -1;
        for (int t = 0; t < n; t++) {
            FastPlayer p = trace[t + 1];
            p.copyFrom(trace[t]);
            cast[t] = (float) yaw[t];
            p.yaw = cast[t];
            movement.world(worlds[a + t]);
            movement.tick(p, keys[t]);
            FastPlayer o = old[a + t + 1];
            if (Math.abs(p.posY - o.posY) > SAME || p.onGround != o.onGround) {
                broke = t + 1;
                return;
            }
        }
        off = apart(trace[n], old[a + n]);
    }

    static double apart(FastPlayer p, FastPlayer o) {
        return Math.max(Math.max(Math.abs(p.posX - o.posX), Math.abs(p.posZ - o.posZ)), 5.0 * Math.max(Math.abs(p.motionX - o.motionX), Math.abs(p.motionZ - o.motionZ)));
    }

    static boolean like(FastPlayer p, FastPlayer o) {
        return p.onGround == o.onGround && p.sprinting == o.sprinting && p.sneaking == o.sneaking && p.jumpTicks == o.jumpTicks
                && p.jumpMovementFactor == o.jumpMovementFactor && Math.abs(p.posY - o.posY) < SAME && Math.abs(p.motionY - o.motionY) < SAME
                && p.inWater == o.inWater && p.inWeb == o.inWeb && p.sprintToggleTimer == o.sprintToggleTimer
                && p.collidedHorizontally == o.collidedHorizontally && p.prevSneak == o.prevSneak;
    }

    private void read(int n) {
        for (int t = 0; t < n; t++) {
            FastPlayer p = trace[t];
            FastPlayer q = trace[t + 1];
            read(0, t, q.posX - p.posX, p.motionX, q.motionX, q.collidedHorizontally);
            read(1, t, q.posZ - p.posZ, p.motionZ, q.motionZ, q.collidedHorizontally);
            for (int x = 0; x < 2; x++) {
                slow[x][t] = slow[x][t] < 0.0 ? slow[1 - x][t] >= 0.0 && !stuck[1 - x][t] ? slow[1 - x][t] : 0.91 : slow[x][t];
            }
            double way = (yaw[t] + side(keys[t])) * RAD;
            double sin = -Math.sin(way);
            double cos = Math.cos(way);
            if ((keys[t] & 15) == 0) {
                push[0][t] = 0.0;
                push[1][t] = 0.0;
            } else if (stuck[0][t]) {
                push[0][t] = Math.abs(cos) > 0.1 && !stuck[1][t] ? push[1][t] / cos * sin : 0.025 * sin;
            } else if (stuck[1][t]) {
                push[1][t] = Math.abs(sin) > 0.1 ? push[0][t] / sin * cos : 0.025 * cos;
            }
        }
    }

    private void read(int x, int t, double step, double before, double after, boolean collided) {
        still[x][t] = Math.abs(before) < 0.005;
        stuck[x][t] = after == 0.0 && collided;
        push[x][t] = step - (still[x][t] ? 0.0 : before);
        slow[x][t] = Math.abs(step) > 1.0e-6 ? Math.max(0.0, Math.min(1.0, after / step)) : -1.0;
    }

    private void slope(int row, int axis, boolean speed, int at) {
        double[] out = line[row];
        Arrays.fill(out, 0.0);
        double later = speed ? 1.0 : 0.0;
        for (int t = at - 1; t >= 0; t--) {
            double here = stuck[axis][t] ? 0.0 : (speed ? 0.0 : 1.0) + slow[axis][t] * later;
            out[t] = here * (axis == 0 ? -push[1][t] : push[0][t]) * RAD * (speed ? SPEED : 1.0);
            later = still[axis][t] ? 0.0 : here;
        }
    }

    private double styled(int n) {
        for (int t = 0; t < n; t++) {
            sliceYaw[first + t] = yaw[t];
            sliceKeys[first + t] = keys[t];
            slicePlace[0][first + t + 1] = trace[t + 1].posX;
            slicePlace[1][first + t + 1] = trace[t + 1].posZ;
        }
        return STYLE * RouteStyle.cost(from, came, sliceYaw, sliceKeys, slicePlace);
    }

    double score(int n, double before, int keysBefore, double after, int keysAfter) {
        if (styled) {
            return styled(n);
        }
        double sum = 0.0;
        double last = before;
        int held = keysBefore;
        double way = lead;
        double[] turns = new double[head.length + n + (open ? 0 : 1 + tail.length)];
        System.arraycopy(head, 0, turns, 0, head.length);
        if (!open) {
            System.arraycopy(tail, 0, turns, head.length + n + 1, tail.length);
        }
        for (int t = 0; t < n; t++) {
            double d = turn(last, yaw[t]);
            turns[head.length + t] = d;
            sum += price(d) + even(way, d) + swap(held, keys[t]);
            way = d;
            last = yaw[t];
            held = keys[t];
        }
        if (open) {
            return sum + watch(turns);
        }
        double d = turn(last, after);
        turns[head.length + n] = d;
        return sum + watch(turns) + price(d) + even(way, d) + even(d, trail) + swap(held, keysAfter);
    }

    public boolean fit(int a, int n, double before, int keysBefore, double after, int keysAfter, double bar, int steps) {
        pins = 0;
        double best = Double.POSITIVE_INFINITY;
        int slack = 0;
        boolean free = open && goal != null;
        boolean holding = false;
        double safeX = old[a + n].posX;
        double safeZ = old[a + n].posZ;
        for (int step = 0; step < steps; step++) {
            forward(a, n);
            if (broke > 0) {
                int at = broke - 1;
                boolean again = known(at);
                if (at < 1 || !again && pins >= pinned.length) {
                    return false;
                }
                if (!again) {
                    pinned[pins] = at;
                    room[pins] = ROOM;
                    aim(a, pins++);
                } else if (!wider(a, at)) {
                    return false;
                }
            }
            read(broke > 0 ? broke - 1 : n);
            int rows = 0;
            for (int i = 0; i < pins; i++) {
                if (broke > 0 && pinned[i] >= broke) {
                    continue;
                }
                slope(rows, 0, false, pinned[i]);
                miss[rows++] = trace[pinned[i]].posX - pinX[i];
                slope(rows, 1, false, pinned[i]);
                miss[rows++] = trace[pinned[i]].posZ - pinZ[i];
            }
            if (broke < 0) {
                if (free) {
                    boolean in = goal.reached(trace[n]);
                    off = in ? 0.0 : 1.0;
                    if (in && !holding) {
                        safeX = trace[n].posX;
                        safeZ = trace[n].posZ;
                    }
                    holding |= !in;
                }
                cost = score(n, before, keysBefore, after, keysAfter);
                if (off < CLOSE) {
                    if (cost > best - 0.5) {
                        slack++;
                    }
                    best = Math.min(best, cost);
                    if (slack > 1 || step + 1 >= steps || step > 6 && cost > bar + 60.0) {
                        break;
                    }
                }
                if (!free || holding) {
                    slope(rows, 0, false, n);
                    miss[rows++] = trace[n].posX - safeX;
                    slope(rows, 1, false, n);
                    miss[rows++] = trace[n].posZ - safeZ;
                }
                if (!free) {
                    slope(rows, 0, true, n);
                    miss[rows++] = SPEED * (trace[n].motionX - old[a + n].motionX);
                    slope(rows, 1, true, n);
                    miss[rows++] = SPEED * (trace[n].motionZ - old[a + n].motionZ);
                }
            }
            if (step + 1 >= steps || !move(n, rows, before, after)) {
                return false;
            }
        }
        if (free) {
            return broke < 0 && off == 0.0 && cost < bar;
        }
        if (broke > 0 || off > CLOSE || cost >= bar || !like(trace[n], old[a + n])) {
            return false;
        }
        finish(a, n);
        cost = score(n, before, keysBefore, after, keysAfter);
        return broke < 0 && off < GOOD && cost < bar && like(trace[n], old[a + n]);
    }

    private boolean wider(int a, int at) {
        for (int i = 0; i < pins; i++) {
            if (pinned[i] == at && Math.max(Math.abs(trace[at].posX - pinX[i]), Math.abs(trace[at].posZ - pinZ[i])) < 0.5 * room[i]) {
                room[i] *= 4.0;
                aim(a, i);
                return room[i] < 0.02;
            }
        }
        return true;
    }

    private void aim(int a, int pin) {
        int row = a + pinned[pin];
        FastPlayer from = old[row];
        FastPlayer to = old[row + 1];
        double x = 0.0;
        double z = 0.0;
        for (int i = 0; i < 8; i++) {
            double dx = Math.rint(Math.cos(i * Math.PI / 4.0));
            double dz = Math.rint(Math.sin(i * Math.PI / 4.0));
            test.copyFrom(from);
            movement.setPosition(test, from.posX + room[pin] * dx, from.posY, from.posZ + room[pin] * dz);
            test.yaw = to.yaw;
            movement.world(worlds[row]);
            movement.tick(test, keys[pinned[pin]]);
            if (Math.abs(test.posY - to.posY) <= SAME && test.onGround == to.onGround) {
                x += dx;
                z += dz;
            }
        }
        pinX[pin] = from.posX + room[pin] * Math.max(-1.0, Math.min(1.0, x));
        pinZ[pin] = from.posZ + room[pin] * Math.max(-1.0, Math.min(1.0, z));
    }

    private boolean known(int at) {
        for (int i = 0; i < pins; i++) {
            if (pinned[i] == at) {
                return true;
            }
        }
        return false;
    }

    private boolean move(int n, int rows, double before, double after) {
        Arrays.fill(main, 0, n, 2.0e-4);
        Arrays.fill(beside, 0, n, 0.0);
        Arrays.fill(pull, 0, n, 0.0);
        for (int t = 0; t < (open ? n : n + 1); t++) {
            double d = turn(t == 0 ? before : yaw[t - 1], t == n ? after : yaw[t]);
            double size = Math.abs(d);
            double over = Math.max(0.0, size - KNEE);
            double w = LENGTH / Math.sqrt(d * d + 1.0) + (over > 0.0 ? 2.0 * STEEP * over / size : 0.0);
            if (styled) {
                w = STYLE * (2.0 * RouteStyle.SQUARE + (RouteStyle.TRAVEL + (size > RouteStyle.HEAVY ? RouteStyle.HEAVY_WORTH : 0.0) + (size > RouteStyle.MOST ? RouteStyle.MOST_WORTH : 0.0)) / Math.sqrt(d * d + 0.1));
            }
            if (t < n) {
                main[t] += w;
                pull[t] -= w * d;
            }
            if (t > 0) {
                main[t - 1] += w;
                pull[t - 1] += w * d;
            }
            if (t > 0 && t < n) {
                beside[t] = -w;
            }
        }
        Arrays.fill(far, 0, n, 0.0);
        for (int t = 0; stay != null && t < n; t++) {
            main[t] = 1.0;
            beside[t] = 0.0;
            pull[t] = turn(stay[t], yaw[t]);
        }
        double way = lead;
        for (int t = -1; stay == null && t < (open ? n - 1 : n + 1); t++) {
            double next = t == n ? trail : turn(t < 0 ? before : yaw[t], t + 1 >= n ? after : yaw[t + 1]);
            if (t == -1) {
                next = turn(before, yaw[0]);
            }
            double e = next - way;
            way = next;
            double w = styled ? STYLE * (2.0 * RouteStyle.JERK + RouteStyle.CHANGE / Math.sqrt(e * e + 0.1)) : EVEN * BEND / ((BEND + Math.abs(e)) * Math.sqrt(e * e + 1.0));
            if (t - 1 >= 0) {
                main[t - 1] += w;
                pull[t - 1] -= w * e;
            }
            if (t >= 0 && t < n) {
                main[t] += 4.0 * w;
                pull[t] += 2.0 * w * e;
                if (t > 0) {
                    beside[t] -= 2.0 * w;
                }
            }
            if (t + 1 < n) {
                main[t + 1] += w;
                pull[t + 1] -= w * e;
                if (t >= 0) {
                    beside[t + 1] -= 2.0 * w;
                }
                if (t > 0) {
                    far[t + 1] += w;
                }
            }
        }
        for (int t = Math.max(0, heldFrom); t <= Math.min(heldTo, n - 1); t++) {
            main[t] += HELD;
            pull[t] = 0.0;
        }
        factor(n);
        solve(n, pull, sent[rows]);
        for (int k = 0; k < rows; k++) {
            solve(n, line[k], sent[k]);
        }
        double[][] m = system;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < rows; j++) {
                m[i][j] = dot(line[i], sent[j], n);
            }
            m[i][i] += 1.0e-12 + 1.0e-7 * m[i][i];
            m[i][rows] = dot(line[i], sent[rows], n) + miss[i];
        }
        if (!eliminate(m, rows)) {
            return false;
        }
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            double d = sent[rows][t];
            for (int k = 0; k < rows; k++) {
                d -= m[k][rows] * sent[k][t];
            }
            main[t] = d;
            most = Math.max(most, Math.abs(d));
        }
        if (Double.isNaN(most) || most > 5000.0) {
            return false;
        }
        double share = most > LONGEST ? LONGEST / most : 1.0;
        for (int t = 0; t < n; t++) {
            yaw[t] += share * main[t];
        }
        return true;
    }

    private static double dot(double[] a, double[] b, int n) {
        double out = 0.0;
        for (int i = 0; i < n; i++) {
            out += a[i] * b[i];
        }
        return out;
    }

    private void factor(int n) {
        for (int t = 0; t < n; t++) {
            low2[t] = t > 1 ? far[t] / pivot[t - 2] : 0.0;
            low1[t] = t > 0 ? (beside[t] - (t > 1 ? low2[t] * pivot[t - 2] * low1[t - 1] : 0.0)) / pivot[t - 1] : 0.0;
            pivot[t] = main[t] - (t > 0 ? low1[t] * low1[t] * pivot[t - 1] : 0.0) - (t > 1 ? low2[t] * low2[t] * pivot[t - 2] : 0.0);
        }
    }

    private void solve(int n, double[] right, double[] out) {
        for (int t = 0; t < n; t++) {
            out[t] = right[t] - (t > 0 ? low1[t] * out[t - 1] : 0.0) - (t > 1 ? low2[t] * out[t - 2] : 0.0);
        }
        for (int t = 0; t < n; t++) {
            out[t] /= pivot[t];
        }
        for (int t = n - 1; t >= 0; t--) {
            out[t] -= (t + 1 < n ? low1[t + 1] * out[t + 1] : 0.0) + (t + 2 < n ? low2[t + 2] * out[t + 2] : 0.0);
        }
    }

    private static boolean eliminate(double[][] m, int n) {
        for (int i = 0; i < n; i++) {
            int top = i;
            for (int r = i + 1; r < n; r++) {
                top = Math.abs(m[r][i]) > Math.abs(m[top][i]) ? r : top;
            }
            if (Math.abs(m[top][i]) < 1.0e-14) {
                return false;
            }
            double[] swap = m[i];
            m[i] = m[top];
            m[top] = swap;
            for (int r = 0; r < n; r++) {
                if (r == i) {
                    continue;
                }
                double f = m[r][i] / m[i][i];
                for (int c = i; c <= n; c++) {
                    m[r][c] -= f * m[i][c];
                }
            }
        }
        for (int i = 0; i < n; i++) {
            m[i][n] /= m[i][i];
        }
        return true;
    }

    private void finish(int a, int n) {
        double[] keep = Arrays.copyOf(yaw, n);
        double least = off;
        for (int round = 0; round < 4 && least > 1.5e-7; round++) {
            read(n);
            for (int k = 0; k < 4; k++) {
                slope(k, k & 1, k > 1, n);
            }
            FastPlayer p = trace[n];
            FastPlayer o = old[a + n];
            double[] r = {p.posX - o.posX, p.posZ - o.posZ, SPEED * (p.motionX - o.motionX), SPEED * (p.motionZ - o.motionZ)};
            int reach = off > 5.0e-5 ? 40 : off > 1.0e-5 ? 12 : 4;
            int width = 2 * reach + 1;
            int stride = Math.max(1, n * width / 64);
            int count = 0;
            if (nudges.length < NUDGE * n * width) {
                nudges = new double[NUDGE * n * width];
            }
            double[] lists = nudges;
            for (int c = 0; c < n * width; c += stride) {
                int at = (c + round) % (n * width);
                int t = at / width;
                double s = (at % width - reach) * STEP;
                int put = NUDGE * count++;
                lists[put] = s * line[0][t];
                lists[put + 1] = s * line[1][t];
                lists[put + 2] = s * line[2][t];
                lists[put + 3] = s * line[3][t];
                lists[put + 4] = t;
                lists[put + 5] = s;
            }
            int[] best = pairs(lists, count, r);
            for (int k : best) {
                yaw[(int) lists[NUDGE * k + 4]] += lists[NUDGE * k + 5];
            }
            forward(a, n);
            if (broke > 0 || off >= least) {
                System.arraycopy(keep, 0, yaw, 0, n);
                forward(a, n);
                if (round > 0 && broke < 0 && least < GOOD) {
                    return;
                }
                int t = (round * 7 + 3) % n;
                yaw[t] += STEP;
                forward(a, n);
                if (broke > 0) {
                    System.arraycopy(keep, 0, yaw, 0, n);
                    forward(a, n);
                }
                continue;
            }
            least = off;
            System.arraycopy(yaw, 0, keep, 0, n);
        }
        System.arraycopy(keep, 0, yaw, 0, n);
        forward(a, n);
    }

    private int[] pairs(double[] lists, int count, double[] r) {
        int size = count * (count + 1) / 2;
        if (pair.length < size) {
            keyed = new double[size];
            keyedNext = new double[size];
            pair = new int[size];
            pairNext = new int[size];
        }
        int at = 0;
        for (int i = 0; i < count; i++) {
            double first = lists[NUDGE * i];
            for (int j = i; j < count; j++) {
                keyed[at] = first + lists[NUDGE * j];
                pair[at++] = i << 16 | j;
            }
        }
        sort(size);
        double best = Double.POSITIVE_INFINITY;
        int one = 0;
        int two = 0;
        int step = Math.max(1, size / 500);
        for (int i = 0; i < size; i += step) {
            int u = pair[i];
            double wanted = -r[0] - keyed[i];
            double need1 = r[1] + sum(lists, u, 1);
            double need2 = r[2] + sum(lists, u, 2);
            double need3 = r[3] + sum(lists, u, 3);
            int low = below(size, wanted);
            for (int way = -1; way <= 1; way += 2) {
                int v = nearest(lists, size, way > 0 ? low : low - 1, low, way, wanted, need1, need2, need3, best);
                if (v >= 0) {
                    best = nearest;
                    one = u;
                    two = pair[v];
                }
            }
        }
        return new int[]{one >>> 16, one & 0xFFFF, two >>> 16, two & 0xFFFF};
    }

    private int nearest(double[] lists, int size, int from, int low, int way, double wanted, double need1, double need2, double need3, double bar) {
        double best = bar;
        int out = -1;
        for (int j = from; j >= 0 && j < size && Math.abs(j - low) < 100; j += way) {
            double e0 = keyed[j] - wanted;
            if (e0 * e0 >= best) {
                break;
            }
            int v = pair[j];
            double e1 = need1 + sum(lists, v, 1);
            double e2 = need2 + sum(lists, v, 2);
            double e3 = need3 + sum(lists, v, 3);
            double e = e0 * e0 + e1 * e1 + 0.3 * (e2 * e2 + e3 * e3);
            if (e < best) {
                best = e;
                out = j;
            }
        }
        nearest = best;
        return out;
    }

    private static double sum(double[] lists, int pair, int column) {
        return lists[NUDGE * (pair >>> 16) + column] + lists[NUDGE * (pair & 0xFFFF) + column];
    }

    private int below(int size, double wanted) {
        int low = 0;
        int high = size;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (keyed[mid] < wanted) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private void sort(int size) {
        for (int from = 0; from < size; from += RUN) {
            insert(from, Math.min(size, from + RUN));
        }
        for (int width = RUN; width < size; width *= 2) {
            for (int from = 0; from < size; from += 2 * width) {
                merge(from, Math.min(size, from + width), Math.min(size, from + 2 * width));
            }
            double[] keys = keyed;
            keyed = keyedNext;
            keyedNext = keys;
            int[] pairs = pair;
            pair = pairNext;
            pairNext = pairs;
        }
    }

    private void insert(int from, int to) {
        for (int i = from + 1; i < to; i++) {
            double key = keyed[i];
            int own = pair[i];
            int j = i - 1;
            while (j >= from && Double.compare(keyed[j], key) > 0) {
                keyed[j + 1] = keyed[j];
                pair[j + 1] = pair[j];
                j--;
            }
            keyed[j + 1] = key;
            pair[j + 1] = own;
        }
    }

    private void merge(int from, int middle, int to) {
        double[] keys = keyed;
        double[] outKeys = keyedNext;
        int a = from;
        int b = middle;
        for (int i = from; i < to; i++) {
            int take = b >= to || a < middle && Double.compare(keys[a], keys[b]) <= 0 ? a++ : b++;
            outKeys[i] = keys[take];
            pairNext[i] = pair[take];
        }
    }
}
