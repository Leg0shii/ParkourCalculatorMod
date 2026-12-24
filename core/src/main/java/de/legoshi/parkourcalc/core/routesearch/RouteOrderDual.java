package de.legoshi.parkourcalc.core.routesearch;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Locale;

final class RouteOrderDual {

    static final int SIDES = 4;
    static final int STEP = 4;
    static final int SLOTS = 12;
    private static final int KINDS = 8;
    private static final double OPEN = 1.0e9;
    static final double STIFF = 1000.0;
    static final int MOST = 40;
    double stiff = STIFF;
    private static final double SMOOTH = 1.0e-3;
    private static final double[] SHORT = {0.03};
    private static final double[] LONG = {0.3, 0.1, 0.03, 0.01, 0.003};
    private static final double SURE = 1.0e-7;
    private static final double SOFT = 1000.0;
    private static final double HARDER = 5.0;
    private static final double SETTLED = 1.0e-4;
    private static final double FINE = 1.0e-6;
    private static final double ARMIJO = 1.0e-4;
    int most = MOST;
    private static final int MOST_SWAPS = 200;
    private static final int PATIENCE = 8;
    private static final double TINY = 1.0e-13;
    private static final boolean PEAKS = !"false".equals(System.getProperty("pkc.order.peaks"));
    private static final int CIRCLES = 30;
    private static final int WALLS = 8;
    private final double[] peakOver = new double[WALLS];
    private final int[] peakRow = new int[WALLS];
    private final int[] peakTick = new int[WALLS];
    private boolean guessing;
    private static final double PROVEN = Double.parseDouble(System.getProperty("pkc.order.proven", "0.999"));
    private static final double PROVEN_FROM = 1.0e-5;
    private boolean proven;
    private int wrong;
    private static final int HALVES = 20;
    private static final double SHORTER = 0.4;

    int n;
    private int lead;
    final double[] push;
    final double[] drag;
    final double[] freeX;
    final double[] freeZ;
    final double[] placeX;
    final double[] placeZ;
    final double[] thrustX;
    final double[] thrustZ;
    private final double[] haltX;
    final int[] wayX;
    final int[] wayZ;
    final boolean[] stillX;
    final boolean[] stillZ;
    final double[] keepX;
    final double[] keepZ;
    private final double[] haltZ;
    private final Object[][] slots = new Object[SLOTS][];
    final double[] leanX;
    final double[] leanZ;
    private final double[] setX;
    private final double[] setZ;
    private final double[] pullX;
    private final double[] pullZ;
    private final double[] bound;
    private final int[] rowOf;
    private final double[] end;
    private final double[] endZ;
    private final double[] speed;
    private int rows;
    private int[] tick = new int[16];
    private int[] side = new int[16];
    private double[] limit = new double[16];
    private double[] price = new double[16];
    private double[] next = new double[16];
    private double[] slope = new double[16];
    private double[] step = new double[16];
    private int[] open = new int[16];
    private boolean[] moves = new boolean[16];
    private final double[] forceX;
    private final double[] forceZ;
    private boolean[] solid = new boolean[16];
    private double smooth;
    boolean fresh = true;
    boolean patient;
    double bears;
    boolean lost;
    double roughly;
    long again;
    double hopeless = Double.POSITIVE_INFINITY;
    long rounds;
    static final long[] SPENT = new long[16];
    private final int[] first;
    private int[] after = new int[16];
    private double[] gain = new double[80];
    private int[] kind = new int[16];
    private double[] sign = new double[16];
    private double[] costs = new double[16];
    private double[] slopes = new double[16];
    private static final int MARKED = 16;
    private static final int MARKS = 14;
    private final double[] marks;
    private int early;
    private final double[] giveX;
    private final double[] giveZ;
    private final double[] giveBoth;
    private final double[] goesX;
    private final double[] goesZ;
    private final double[] slowsX;
    private final double[] slowsZ;

    RouteOrderDual(int most) {
        push = new double[most + 1];
        marks = new double[MARKS * (most / MARKED + 2)];
        drag = new double[most + 1];
        freeX = new double[most + 1];
        freeZ = new double[most + 1];
        placeX = new double[most + 1];
        placeZ = new double[most + 1];
        thrustX = new double[most + 1];
        thrustZ = new double[most + 1];
        haltX = new double[most + 1];
        wayX = new int[most + 1];
        wayZ = new int[most + 1];
        stillX = new boolean[most + 1];
        stillZ = new boolean[most + 1];
        haltZ = new double[most + 1];
        keepX = new double[most + 1];
        keepZ = new double[most + 1];
        leanX = new double[most + 1];
        leanZ = new double[most + 1];
        setX = new double[most + 1];
        setZ = new double[most + 1];
        pullX = new double[most + 1];
        pullZ = new double[most + 1];
        end = new double[most + 1];
        endZ = new double[most + 1];
        speed = new double[most + 1];
        first = new int[most + 3];
        giveX = new double[most + 1];
        giveZ = new double[most + 1];
        giveBoth = new double[most + 1];
        goesX = new double[most + 1];
        goesZ = new double[most + 1];
        slowsX = new double[most + 1];
        slowsZ = new double[most + 1];
        forceX = new double[most + 2];
        forceZ = new double[most + 2];
        bound = new double[KINDS * (most + 1)];
        rowOf = new int[KINDS * (most + 1)];
    }

    void begin(int ticks) {
        n = ticks;
        starts = 0;
        open();
        Arrays.fill(leanX, 0.0);
        Arrays.fill(leanZ, 0.0);
        Arrays.fill(setX, 0.0);
        Arrays.fill(setZ, 0.0);
        Arrays.fill(haltX, Double.NaN);
        Arrays.fill(stillX, false);
        Arrays.fill(stillZ, false);
        Arrays.fill(keepX, 0.0);
        Arrays.fill(keepZ, 0.0);
        Arrays.fill(haltZ, Double.NaN);
    }

    private int starts;
    private double[] startAt = new double[4 * 32];
    private double[] startShare = new double[32];
    private final double[] middle = new double[4];
    private final double[] wide = new double[10];
    private final double[] startPull = new double[4];
    private final double[] aim = new double[4];
    private double startWide;

    void starts(double[][] states, double x, double z, double u, double w) {
        starts = states.length;
        if (startShare.length < starts) {
            startShare = new double[starts];
            startAt = new double[4 * starts];
        }
        startWide = 1.0e-3;
        for (int i = 0; i < starts; i++) {
            double[] at = states[i];
            startAt[4 * i] = at[0] - x;
            startAt[4 * i + 1] = at[1] - z;
            startAt[4 * i + 2] = at[2] - u;
            startAt[4 * i + 3] = at[3] - w;
            startWide = Math.max(startWide, Math.abs(at[0] - x) + Math.abs(at[1] - z));
        }
    }

    double[] startPull() {
        return startPull;
    }

    private double startWorth() {
        double soft = smooth * startWide;
        double most = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < starts; i++) {
            double worth = startPull[0] * startAt[4 * i] + startPull[1] * startAt[4 * i + 1] + startPull[2] * startAt[4 * i + 2] + startPull[3] * startAt[4 * i + 3];
            startShare[i] = worth;
            most = Math.max(most, worth);
        }
        double sum = 0.0;
        for (int i = 0; i < starts; i++) {
            double below = (startShare[i] - most) / soft;
            startShare[i] = below < -40.0 ? 0.0 : RouteOrderSoft.exp(below);
            sum += startShare[i];
        }
        double x = 0.0;
        double z = 0.0;
        double u = 0.0;
        double w = 0.0;
        for (int i = 0; i < starts; i++) {
            startShare[i] /= sum;
            x += startShare[i] * startAt[4 * i];
            z += startShare[i] * startAt[4 * i + 1];
            u += startShare[i] * startAt[4 * i + 2];
            w += startShare[i] * startAt[4 * i + 3];
        }
        middle[0] = x;
        middle[1] = z;
        middle[2] = u;
        middle[3] = w;
        return most + soft * RouteOrderSoft.log(sum);
    }

    private void widens() {
        double soft = smooth * startWide;
        Arrays.fill(wide, 0.0);
        for (int i = 0; i < starts; i++) {
            double share = startShare[i] / soft;
            if (share == 0.0) {
                continue;
            }
            double x = startAt[4 * i] - middle[0];
            double z = startAt[4 * i + 1] - middle[1];
            double u = startAt[4 * i + 2] - middle[2];
            double w = startAt[4 * i + 3] - middle[3];
            wide[0] += share * x * x;
            wide[1] += share * x * u;
            wide[2] += share * u * u;
            wide[3] += share * z * z;
            wide[4] += share * z * w;
            wide[5] += share * w * w;
            wide[6] += share * x * z;
            wide[7] += share * x * w;
            wide[8] += share * u * z;
            wide[9] += share * u * w;
        }
    }

    void halt(boolean alongX, int at, double wall, int way) {
        (alongX ? wayX : wayZ)[at] = way;
        (alongX ? haltX : haltZ)[at] = wall;
    }

    double halt(boolean alongX, int at) {
        return (alongX ? haltX : haltZ)[at];
    }

    double bound(int at, int which) {
        return bound[KINDS * at + which];
    }

    double price(int at, int which) {
        int row = rowOf[KINDS * at + which];
        return row < 0 ? 0.0 : price[row];
    }

    void row(int at, int which, double most) {
        int key = KINDS * at + which;
        bound[key] = most;
        if (rowOf[key] >= 0) {
            limit[rowOf[key]] = most;
            return;
        }
        if (rows == tick.length) {
            grow();
        }
        rowOf[key] = rows;
        boolean steps = which >= STEP;
        tick[rows] = steps ? at + 1 : at;
        side[rows] = which % STEP;
        moves[rows] = steps;
        limit[rows] = most;
        price[rows] = 0.0;
        rows++;
    }

    void open() {
        rows = 0;
        fresh = true;
        Arrays.fill(bound, 0, KINDS * (n + 1), OPEN);
        Arrays.fill(rowOf, 0, KINDS * (n + 1), -1);
    }

    Object[] saved(int slot) {
        Object[] out = slots[slot] == null ? new Object[8] : slots[slot];
        slots[slot] = out;
        out[0] = rows;
        out[1] = kept(out[1], tick, rows);
        out[2] = kept(out[2], side, rows);
        out[3] = kept(out[3], moves, rows);
        out[4] = kept(out[4], limit, rows);
        out[5] = kept(out[5], price, rows);
        out[6] = kept(out[6], bound, KINDS * (n + 1));
        out[7] = kept(out[7], rowOf, KINDS * (n + 1));
        return out;
    }

    static Object kept(Object old, Object now, int count) {
        Object out = old != null && Array.getLength(old) >= count ? old : Array.newInstance(now.getClass().getComponentType(), Math.min(Array.getLength(now), count + count / 2));
        System.arraycopy(now, 0, out, 0, count);
        return out;
    }

    void back(Object[] state) {
        rows = (Integer) state[0];
        System.arraycopy(state[1], 0, tick, 0, rows);
        System.arraycopy(state[2], 0, side, 0, rows);
        System.arraycopy(state[3], 0, moves, 0, rows);
        System.arraycopy(state[4], 0, limit, 0, rows);
        System.arraycopy(state[5], 0, price, 0, rows);
        System.arraycopy(state[6], 0, bound, 0, KINDS * (n + 1));
        System.arraycopy(state[7], 0, rowOf, 0, KINDS * (n + 1));
        fresh = false;
    }

    boolean pay(int at, int which, double worth) {
        int row = rowOf[KINDS * at + which];
        if (row < 0) {
            return false;
        }
        price[row] = worth;
        fresh = false;
        return true;
    }

    void clear(int at, int which) {
        int key = KINDS * at + which;
        bound[key] = OPEN;
        if (rowOf[key] >= 0) {
            limit[rowOf[key]] = OPEN;
            price[rowOf[key]] = 0.0;
        }
    }

    void still(boolean alongX, int at, boolean yes) {
        (alongX ? stillX : stillZ)[at] = yes;
        (alongX ? keepX : keepZ)[at] = 0.0;
    }

    void keep(boolean alongX, int at, double speed) {
        (alongX ? stillX : stillZ)[at] = true;
        (alongX ? keepX : keepZ)[at] = speed;
    }

    double kept(boolean alongX, int at) {
        return (alongX ? keepX : keepZ)[at];
    }

    private void grow() {
        int wide = 2 * tick.length;
        tick = Arrays.copyOf(tick, wide);
        side = Arrays.copyOf(side, wide);
        moves = Arrays.copyOf(moves, wide);
        limit = Arrays.copyOf(limit, wide);
        price = Arrays.copyOf(price, wide);
        next = new double[wide];
        slope = new double[wide];
        step = new double[wide];
        open = new int[wide];
        after = new int[wide];
        gain = new double[5 * wide];
        kind = new int[wide];
        sign = new double[wide];
        costs = new double[wide];
        slopes = new double[wide];
        solid = new boolean[wide];
    }

    private void levers(int at, double[] out, double[] last, double[] halt, boolean[] still) {
        double carried = 1.0;
        double sum = 0.0;
        for (int j = at - 1; j >= lead; j--) {
            if (j < at - 1 && !Double.isNaN(halt[j + 1])) {
                Arrays.fill(out, 0, j + 1, 0.0);
                if (last != null) {
                    Arrays.fill(last, 0, j + 1, 0.0);
                }
                break;
            }
            boolean goesOn = j < at - 1 && !still[j + 1];
            sum = 1.0 + (goesOn ? drag[j] * sum : 0.0);
            carried *= goesOn ? drag[j] : j < at - 1 ? 0.0 : 1.0;
            out[j] = push[j] * sum;
            if (last != null) {
                last[j] = push[j] * carried;
            }
        }
        Arrays.fill(out, at, n, 0.0);
    }

    void pin(int at) {
        setX[at] = push[at] * thrustX[at];
        setZ[at] = push[at] * thrustZ[at];
        fix(at, setX[at], freeX, haltX, stillX);
        fix(at, setZ[at], freeZ, haltZ, stillZ);
        push[at] = 0.0;
    }

    void pinned() {
        for (int t = 0; t < n; t++) {
            if (setX[t] != 0.0 || setZ[t] != 0.0) {
                fix(t, setX[t], freeX, haltX, stillX);
                fix(t, setZ[t], freeZ, haltZ, stillZ);
            }
        }
    }

    private void fix(int at, double moved, double[] places, double[] halt, boolean[] still) {
        double speed = moved;
        double sum = moved;
        for (int t = at + 1; t <= n; t++) {
            places[t] += sum;
            if (t == n || !Double.isNaN(halt[t])) {
                return;
            }
            speed = still[t] ? 0.0 : drag[t - 1] * speed;
            sum += speed;
        }
    }

    private void leads() {
        lead = 0;
        while (starts == 0 && lead < n - 1 && push[lead] == 0.0) {
            lead++;
        }
        Arrays.fill(thrustX, 0, lead, 0.0);
        Arrays.fill(thrustZ, 0, lead, 0.0);
        System.arraycopy(freeX, 0, placeX, 0, lead + 1);
        System.arraycopy(freeZ, 0, placeZ, 0, lead + 1);
    }

    double solve(double[] towards) {
        SPENT[5]++;
        leads();
        chains();
        System.arraycopy(towards, 0, aim, 0, 4);
        return solved(0.0, 0.0);
    }

    double solve(double wishX, double wishZ, double ahead) {
        leads();
        chains();
        if (starts > 0) {
            aim[0] = wishX;
            aim[1] = wishZ;
            aim[2] = ahead * wishX;
            aim[3] = ahead * wishZ;
            return solved(0.0, 0.0);
        }
        levers(n, end, speed, haltX, stillX);
        for (int j = lead; j < n; j++) {
            end[j] += ahead * drag[n - 1] * speed[j];
        }
        levers(n, endZ, speed, haltZ, stillZ);
        for (int j = lead; j < n; j++) {
            endZ[j] += ahead * drag[n - 1] * speed[j];
        }
        return solved(wishX, wishZ);
    }

    private double solved(double wishX, double wishZ) {
        if (fresh) {
            ramp(wishX, wishZ, SHORT);
        }
        fresh = false;
        smooth = finest();
        climb(wishX, wishZ);
        double miss = miss();
        if (patient && !lost && !proven && miss > Math.max(SURE, bears)) {
            Arrays.fill(price, 0, rows, 0.0);
            ramp(wishX, wishZ, LONG);
            smooth = SMOOTH;
            climb(wishX, wishZ);
            miss = miss();
            again++;
        }
        return miss;
    }

    private static final double SETS_SMOOTH = Double.parseDouble(System.getProperty("pkc.order.setsSmooth", "0.001"));
    private static final double SETS_SETTLED = Double.parseDouble(System.getProperty("pkc.order.setsSettled", "1.0e-4"));

    private double finest() {
        return starts > 0 && !patient ? SETS_SMOOTH : SMOOTH;
    }

    private void ramp(double wishX, double wishZ, double[] smooths) {
        double hard = stiff;
        stiff = Math.min(stiff, SOFT);
        for (double wide : smooths) {
            smooth = wide;
            climb(wishX, wishZ);
        }
        smooth = finest();
        for (stiff = SOFT; stiff < hard; stiff *= HARDER) {
            climb(wishX, wishZ);
        }
        stiff = hard;
    }

    private double miss() {
        follow();
        double miss = 0.0;
        for (int i = 0; i < rows; i++) {
            double over = at(i) - limit[i];
            miss += over > 0.0 ? over * over : 0.0;
        }
        return miss;
    }

    private void climb(double wishX, double wishZ) {
        lost = false;
        Arrays.fill(next, 0, rows, 0.0);
        double base = value(next, wishX, wishZ);
        double now = value(price, wishX, wishZ);
        for (int round = 0; round < most; round++) {
            rounds++;
            follow();
            int free = 0;
            double worst = 0.0;
            double miss = 0.0;
            for (int i = 0; i < rows; i++) {
                if (tick[i] < lead || tick[i] == lead && starts == 0) {
                    continue;
                }
                double spare = limit[i] - at(i);
                miss += spare < 0.0 ? spare * spare : 0.0;
                slope[i] = spare + price[i] / (2.0 * stiff);
                if (price[i] > 0.0 || slope[i] < 0.0) {
                    open[free++] = i;
                    worst = Math.max(worst, Math.abs(slope[i]));
                }
            }
            proven = proves(base - now, miss);
            if (proven) {
                return;
            }
            if (worst < (roughly > 0.0 ? roughly : patient ? FINE : starts > 0 ? SETS_SETTLED : SETTLED) || base - now > stiff * hopeless) {
                lost = base - now > stiff * hopeless;
                return;
            }
            long t0 = System.nanoTime();
            newton(free);
            SPENT[0] += System.nanoTime() - t0;
            SPENT[1] += free;
            SPENT[2]++;
            double size = 1.0;
            boolean fell = false;
            for (int half = 0; half < HALVES && !fell; half++) {
                double fall = 0.0;
                System.arraycopy(price, 0, next, 0, rows);
                for (int k = 0; k < free; k++) {
                    int i = open[k];
                    next[i] = Math.max(0.0, price[i] + size * step[k]);
                    fall += slope[i] * (next[i] - price[i]);
                }
                long t1 = System.nanoTime();
                double then = value(next, wishX, wishZ);
                SPENT[3] += System.nanoTime() - t1;
                SPENT[4]++;
                fell = fall < 0.0 && then <= now + ARMIJO * fall;
                if (fell) {
                    now = then;
                    System.arraycopy(next, 0, price, 0, rows);
                }
                size *= SHORTER;
            }
            if (!fell) {
                value(price, wishX, wishZ);
                trouble("stuck", round, worst, now, free);
                return;
            }
        }
        trouble("long", most, 0.0, now, 0);
    }

    private boolean proves(double paid, double miss) {
        return patient && PROVEN > 0.0 && smooth == SMOOTH && stiff > SOFT && miss > Math.max(PROVEN_FROM, bears) && paid >= PROVEN * stiff * miss;
    }

    private void trouble(String how, int round, double worst, double now, int free) {
        if (patient && System.getProperty("pkc.order.trouble") != null) {
            System.out.println(String.format(Locale.ROOT, "TROUBLE %s after %d of n %d rows %d free %d worst %.6f value %.6f smooth %.4f stiff %.0f miss %.6f", how, round, n, rows, free, worst, now, smooth, stiff, Math.sqrt(miss())));
        }
    }

    private void chains() {
        for (int j = 0; j < n; j++) {
            boolean last = j + 1 >= n;
            boolean onX = last || Double.isNaN(haltX[j + 1]);
            boolean onZ = last || Double.isNaN(haltZ[j + 1]);
            goesX[j] = onX ? 1.0 : 0.0;
            goesZ[j] = onZ ? 1.0 : 0.0;
            slowsX[j] = last || !onX || stillX[j + 1] ? 0.0 : drag[j];
            slowsZ[j] = last || !onZ || stillZ[j + 1] ? 0.0 : drag[j];
        }
    }

    private void pulls(double[] alongX, double[] alongZ, double[] outX, double[] outZ) {
        double x = 0.0;
        double u = 0.0;
        double z = 0.0;
        double w = 0.0;
        for (int j = n - 1; j >= lead; j--) {
            x = alongX[j + 1] + goesX[j] * x;
            z = alongZ[j + 1] + goesZ[j] * z;
            u = x + slowsX[j] * u;
            w = z + slowsZ[j] * w;
            outX[j] = u;
            outZ[j] = w;
        }
        startPull[0] = x + alongX[lead];
        startPull[1] = z + alongZ[lead];
        startPull[2] = u;
        startPull[3] = w;
    }

    double[] worths() {
        double[] out = new double[n + 1];
        Arrays.fill(forceX, 0, n + 2, 0.0);
        Arrays.fill(forceZ, 0, n + 2, 0.0);
        for (int i = 0; i < rows; i++) {
            if (!moves[i]) {
                (side[i] < 2 ? forceX : forceZ)[tick[i]] += (side[i] & 1) == 0 ? price[i] : -price[i];
            }
        }
        double x = 0.0;
        double z = 0.0;
        for (int t = n; t > 0; t--) {
            x = Double.isNaN(haltX[t]) ? x + forceX[t] : 0.0;
            z = Double.isNaN(haltZ[t]) ? z + forceZ[t] : 0.0;
            out[t - 1] = x * (placeX[t] - placeX[t - 1]) + z * (placeZ[t] - placeZ[t - 1]);
        }
        return out;
    }

    private double value(double[] prices, double wishX, double wishZ) {
        double sum = 0.0;
        Arrays.fill(forceX, lead, n + 2, 0.0);
        Arrays.fill(forceZ, lead, n + 2, 0.0);
        for (int i = 0; i < rows; i++) {
            double p = prices[i];
            if (p == 0.0) {
                continue;
            }
            double signed = (side[i] & 1) == 0 ? -p : p;
            boolean alongX = side[i] < 2;
            double[] force = alongX ? forceX : forceZ;
            force[tick[i]] -= signed;
            if (moves[i] && Double.isNaN((alongX ? haltX : haltZ)[tick[i] - 1])) {
                force[tick[i] - 1] += signed;
            }
            sum += p * limit[i] - signed * from(i, alongX ? freeX : freeZ) + p * p / (4.0 * stiff);
        }
        if (starts > 0) {
            forceX[n] += aim[0] + drag[n - 1] * aim[2];
            forceZ[n] += aim[1] + drag[n - 1] * aim[3];
            forceX[n - 1] -= Double.isNaN(haltX[n - 1]) ? drag[n - 1] * aim[2] : 0.0;
            forceZ[n - 1] -= Double.isNaN(haltZ[n - 1]) ? drag[n - 1] * aim[3] : 0.0;
        }
        pulls(forceX, forceZ, pullX, pullZ);
        sum += starts > 0 ? startWorth() : 0.0;
        for (int j = lead; j < n; j++) {
            pullX[j] = push[j] * pullX[j] + (starts > 0 ? 0.0 : wishX * end[j]) + push[j] * leanX[j];
            pullZ[j] = push[j] * pullZ[j] + (starts > 0 ? 0.0 : wishZ * endZ[j]) + push[j] * leanZ[j];
        }
        for (int j = lead; j < n; j++) {
            double length = Math.sqrt(pullX[j] * pullX[j] + pullZ[j] * pullZ[j] + smooth * smooth * push[j] * push[j]);
            sum += length;
            thrustX[j] = length == 0.0 ? 0.0 : pullX[j] / length;
            thrustZ[j] = length == 0.0 ? 0.0 : pullZ[j] / length;
        }
        return sum;
    }

    private double from(int i, double[] places) {
        int at = tick[i];
        if (!moves[i]) {
            return places[at];
        }
        double wall = (side[i] < 2 ? haltX : haltZ)[at - 1];
        return places[at] - (Double.isNaN(wall) ? places[at - 1] : wall);
    }

    private double at(int i) {
        double place = from(i, side[i] < 2 ? placeX : placeZ);
        return (side[i] & 1) == 0 ? -place : place;
    }

    private void follow() {
        double moveX = starts > 0 ? middle[2] : 0.0;
        double moveZ = starts > 0 ? middle[3] : 0.0;
        double sumX = starts > 0 ? middle[0] : 0.0;
        double sumZ = starts > 0 ? middle[1] : 0.0;
        placeX[lead] = freeX[lead] + sumX;
        placeZ[lead] = freeZ[lead] + sumZ;
        for (int j = lead; j < n; j++) {
            boolean later = j > lead;
            moveX = (later ? slowsX[j - 1] : 1.0) * moveX + push[j] * thrustX[j];
            moveZ = (later ? slowsZ[j - 1] : 1.0) * moveZ + push[j] * thrustZ[j];
            sumX = (later ? goesX[j - 1] : 1.0) * sumX + moveX;
            sumZ = (later ? goesZ[j - 1] : 1.0) * sumZ + moveZ;
            placeX[j + 1] = freeX[j + 1] + sumX;
            placeZ[j + 1] = freeZ[j + 1] + sumZ;
        }
    }

    private void newton(int free) {
        sorted(free);
        gives();
        int fewest = Integer.MAX_VALUE;
        int since = 0;
        for (int swap = 0; swap < MOST_SWAPS; swap++) {
            guessing = PEAKS && swap == 0;
            sweep(swap == 0 ? lead : early);
            guessing = false;
            if (back(since > (PEAKS ? CIRCLES : PATIENCE))) {
                return;
            }
            since = wrong < fewest ? 0 : since + 1;
            fewest = Math.min(fewest, wrong);
        }
        Arrays.fill(solid, 0, free, false);
        sweep(lead);
        back(false);
    }

    private void sorted(int free) {
        Arrays.fill(first, lead, n + 2, 0);
        for (int a = 0; a < free; a++) {
            first[tick[open[a]]]++;
        }
        int sum = 0;
        for (int t = lead; t <= n + 1; t++) {
            int here = first[t];
            first[t] = sum;
            sum += here;
        }
        for (int a = 0; a < free; a++) {
            int i = open[a];
            int at = first[tick[i]]++;
            after[at] = a;
            solid[at] = false;
            kind[at] = (side[i] < 2 ? 0 : 2) + (moves[i] ? 1 : 0);
            sign[at] = (side[i] & 1) == 0 ? -1.0 : 1.0;
            costs[at] = price[i];
            slopes[at] = slope[i];
        }
        for (int t = n + 1; t > lead; t--) {
            first[t] = first[t - 1];
        }
        first[lead] = 0;
    }

    private void gives() {
        if (starts > 0) {
            widens();
        }
        for (int j = lead; j < n; j++) {
            double length = Math.sqrt(pullX[j] * pullX[j] + pullZ[j] * pullZ[j] + smooth * smooth * push[j] * push[j]);
            double much = length == 0.0 ? 0.0 : push[j] * push[j] / length;
            giveX[j] = much * (1.0 - thrustX[j] * thrustX[j]);
            giveZ[j] = much * (1.0 - thrustZ[j] * thrustZ[j]);
            giveBoth[j] = -much * thrustX[j] * thrustZ[j];
        }
    }

    private void sweep(int from) {
        double loose = 1.0 / (2.0 * stiff);
        double x = 0.0;
        double z = 0.0;
        double u = 0.0;
        double w = 0.0;
        double xx = 0.0;
        double xu = 0.0;
        double uu = 0.0;
        double zz = 0.0;
        double zw = 0.0;
        double ww = 0.0;
        double xz = 0.0;
        double xw = 0.0;
        double uz = 0.0;
        double uw = 0.0;
        if (starts > 0) {
            xx = wide[0];
            xu = wide[1];
            uu = wide[2];
            zz = wide[3];
            zw = wide[4];
            ww = wide[5];
            xz = wide[6];
            xw = wide[7];
            uz = wide[8];
            uw = wide[9];
        }
        int begins = lead + (from - lead) / MARKED * MARKED;
        if (begins > lead) {
            int at = MARKS * ((begins - lead) / MARKED);
            x = marks[at];
            z = marks[at + 1];
            u = marks[at + 2];
            w = marks[at + 3];
            xx = marks[at + 4];
            xu = marks[at + 5];
            uu = marks[at + 6];
            zz = marks[at + 7];
            zw = marks[at + 8];
            ww = marks[at + 9];
            xz = marks[at + 10];
            xw = marks[at + 11];
            uz = marks[at + 12];
            uw = marks[at + 13];
        }
        for (int j = starts > 0 && begins == lead ? lead - 1 : begins; j < n; j++) {
            if (j >= lead && (j - lead) % MARKED == 0) {
                int at = MARKS * ((j - lead) / MARKED);
                marks[at] = x;
                marks[at + 1] = z;
                marks[at + 2] = u;
                marks[at + 3] = w;
                marks[at + 4] = xx;
                marks[at + 5] = xu;
                marks[at + 6] = uu;
                marks[at + 7] = zz;
                marks[at + 8] = zw;
                marks[at + 9] = ww;
                marks[at + 10] = xz;
                marks[at + 11] = xw;
                marks[at + 12] = uz;
                marks[at + 13] = uw;
            }
            if (j >= lead) {
                double onX = j == lead ? 1.0 : slowsX[j - 1];
                double onZ = j == lead ? 1.0 : slowsZ[j - 1];
                double restX = j == lead ? 1.0 : goesX[j - 1];
                double restZ = j == lead ? 1.0 : goesZ[j - 1];
                u *= onX;
                w *= onZ;
                x = restX * x + u;
                z = restZ * z + w;
                xz *= restX * restZ;
                xu *= restX * onX;
                xw *= restX * onZ;
                uz *= restZ * onX;
                zw *= restZ * onZ;
                uu = onX * onX * uu + giveX[j];
                ww = onZ * onZ * ww + giveZ[j];
                uw = onX * onZ * uw + giveBoth[j];
                xx = restX * xx + 2.0 * xu + uu;
                zz = restZ * zz + 2.0 * zw + ww;
                xz += xw + uz + uw;
                xu += uu;
                zw += ww;
                xw += uw;
                uz += uw;
            }
            for (int a = first[j + 1]; a < first[j + 2]; a++) {
                double gx;
                double gu;
                double gz;
                double gw;
                double own;
                double told;
                switch (kind[a]) {
                    case 0:
                        gx = xx;
                        gu = xu;
                        gz = xz;
                        gw = xw;
                        own = xx;
                        told = x;
                        break;
                    case 1:
                        gx = xu;
                        gu = uu;
                        gz = uz;
                        gw = uw;
                        own = uu;
                        told = u;
                        break;
                    case 2:
                        gx = xz;
                        gu = uz;
                        gz = zz;
                        gw = zw;
                        own = zz;
                        told = z;
                        break;
                    default:
                        gx = xw;
                        gu = uw;
                        gz = zw;
                        gw = ww;
                        own = ww;
                        told = w;
                        break;
                }
                int at = 5 * a;
                if (guessing) {
                    solid[a] = costs[a] - (slopes[a] + sign[a] * told) / (own + loose) < 0.0;
                }
                if (solid[a]) {
                    double much = -sign[a] * costs[a];
                    gain[at] = told + own * much;
                    gain[at + 1] = gx;
                    gain[at + 2] = gu;
                    gain[at + 3] = gz;
                    gain[at + 4] = gw;
                    x += gx * much;
                    u += gu * much;
                    z += gz * much;
                    w += gw * much;
                    continue;
                }
                double part = 1.0 / (own + loose);
                double off = (-sign[a] * slopes[a] - told) * part;
                double px = gx * part;
                double pu = gu * part;
                double pz = gz * part;
                double pw = gw * part;
                gain[at] = off;
                gain[at + 1] = px;
                gain[at + 2] = pu;
                gain[at + 3] = pz;
                gain[at + 4] = pw;
                x += gx * off;
                u += gu * off;
                z += gz * off;
                w += gw * off;
                xx -= gx * px;
                xu -= gx * pu;
                uu -= gu * pu;
                zz -= gz * pz;
                zw -= gz * pw;
                ww -= gw * pw;
                xz -= gx * pz;
                xw -= gx * pw;
                uz -= gu * pz;
                uw -= gu * pw;
            }
        }
    }

    private boolean back(boolean single) {
        wrong = 0;
        early = n;
        Arrays.fill(peakRow, -1);
        double loose = 1.0 / (2.0 * stiff);
        double x = 0.0;
        double u = 0.0;
        double z = 0.0;
        double w = 0.0;
        int last = -1;
        for (int j = n - 1; j >= (starts > 0 ? lead - 1 : lead); j--) {
            for (int a = first[j + 2] - 1; a >= first[j + 1]; a--) {
                int at = 5 * a;
                double sum = gain[at + 1] * x + gain[at + 2] * u + gain[at + 3] * z + gain[at + 4] * w;
                boolean before = solid[a];
                boolean now;
                double much;
                double over = 0.0;
                if (before) {
                    much = -sign[a] * costs[a];
                    step[after[a]] = -costs[a];
                    over = slopes[a] + sign[a] * (gain[at] + sum) - costs[a] * loose;
                    now = over >= -TINY;
                } else {
                    much = gain[at] - sum;
                    step[after[a]] = sign[a] * much;
                    now = costs[a] + sign[a] * much < -TINY;
                }
                switch (kind[a]) {
                    case 0:
                        x += much;
                        break;
                    case 1:
                        u += much;
                        break;
                    case 2:
                        z += much;
                        break;
                    default:
                        w += much;
                        break;
                }
                if (before != now) {
                    wrong++;
                    last = last < 0 || after[a] > after[last] ? a : last;
                    if (!single) {
                        turn(a, j, now, over);
                    }
                }
            }
            if (j < lead) {
                break;
            }
            u = (j == lead ? 1.0 : slowsX[j - 1]) * (x + u);
            w = (j == lead ? 1.0 : slowsZ[j - 1]) * (z + w);
            x = j == lead ? x : goesX[j - 1] * x;
            z = j == lead ? z : goesZ[j - 1] * z;
        }
        for (int wall = 0; wall < WALLS; wall++) {
            loosen(wall);
        }
        if (single && last >= 0) {
            solid[last] = !solid[last];
            early = tick[open[after[last]]] - 1;
        }
        return wrong == 0;
    }

    private void turn(int a, int j, boolean now, double over) {
        if (now || !PEAKS) {
            solid[a] = now;
            early = Math.min(early, j);
            return;
        }
        int wall = 2 * kind[a] + (sign[a] > 0.0 ? 1 : 0);
        if (peakTick[wall] > j + 1) {
            loosen(wall);
        }
        peakTick[wall] = j;
        if (peakRow[wall] < 0 || over < peakOver[wall]) {
            peakRow[wall] = a;
            peakOver[wall] = over;
        }
    }

    private void loosen(int wall) {
        int a = peakRow[wall];
        if (a < 0) {
            return;
        }
        solid[a] = false;
        early = Math.min(early, tick[open[after[a]]] - 1);
        peakRow[wall] = -1;
    }

    private int worst() {
        int worst = -1;
        double most = 0.0;
        for (int i = 0; i < rows; i++) {
            double over = at(i) - limit[i];
            worst = over > most ? i : worst;
            most = Math.max(most, over);
        }
        return worst;
    }

    int brokenAt() {
        int worst = worst();
        return worst < 0 ? 0 : tick[worst];
    }

    String broken() {
        int worst = worst();
        return worst < 0 ? "none" : String.format(Locale.ROOT, "row %d side %d %s limit %.3f over %.4f", tick[worst], side[worst], moves[worst] ? "step" : "", limit[worst], at(worst) - limit[worst]);
    }
}
