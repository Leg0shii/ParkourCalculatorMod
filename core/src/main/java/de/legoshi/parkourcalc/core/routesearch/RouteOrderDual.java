package de.legoshi.parkourcalc.core.routesearch;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Locale;

final class RouteOrderDual {

    static final int SIDES = 4;
    static final int STEP = 4;
    static final int SLOTS = 9;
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
    private final int[] first;
    private int[] after = new int[16];
    private int[] order = new int[16];
    private double[][] gain = new double[16][5];
    private final double[] giveX;
    private final double[] giveZ;
    private final double[] giveBoth;
    private final double[] driveX;
    private final double[] driveZ;
    private final double[] goesX;
    private final double[] goesZ;
    private final double[] slowsX;
    private final double[] slowsZ;
    private final double[] heldX;
    private final double[] heldZ;

    RouteOrderDual(int most) {
        push = new double[most + 1];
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
        first = new int[most + 2];
        giveX = new double[most + 1];
        giveZ = new double[most + 1];
        giveBoth = new double[most + 1];
        driveX = new double[most + 1];
        driveZ = new double[most + 1];
        goesX = new double[most + 1];
        goesZ = new double[most + 1];
        slowsX = new double[most + 1];
        slowsZ = new double[most + 1];
        heldX = new double[most + 2];
        heldZ = new double[most + 2];
        forceX = new double[most + 2];
        forceZ = new double[most + 2];
        bound = new double[KINDS * (most + 1)];
        rowOf = new int[KINDS * (most + 1)];
    }

    void begin(int ticks) {
        n = ticks;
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
        order = new int[wide];
        gain = new double[wide][5];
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
        while (lead < n - 1 && push[lead] == 0.0) {
            lead++;
        }
        Arrays.fill(thrustX, 0, lead, 0.0);
        Arrays.fill(thrustZ, 0, lead, 0.0);
        System.arraycopy(freeX, 0, placeX, 0, lead + 1);
        System.arraycopy(freeZ, 0, placeZ, 0, lead + 1);
    }

    double solve(double wishX, double wishZ, double ahead) {
        leads();
        chains();
        levers(n, end, speed, haltX, stillX);
        for (int j = lead; j < n; j++) {
            end[j] += ahead * drag[n - 1] * speed[j];
        }
        levers(n, endZ, speed, haltZ, stillZ);
        for (int j = lead; j < n; j++) {
            endZ[j] += ahead * drag[n - 1] * speed[j];
        }
        if (fresh) {
            ramp(wishX, wishZ, SHORT);
        }
        fresh = false;
        smooth = SMOOTH;
        climb(wishX, wishZ);
        double miss = miss();
        if (patient && !lost && miss > Math.max(SURE, bears)) {
            Arrays.fill(price, 0, rows, 0.0);
            ramp(wishX, wishZ, LONG);
            smooth = SMOOTH;
            climb(wishX, wishZ);
            miss = miss();
            again++;
        }
        return miss;
    }

    private void ramp(double wishX, double wishZ, double[] smooths) {
        double hard = stiff;
        stiff = Math.min(stiff, SOFT);
        for (double wide : smooths) {
            smooth = wide;
            climb(wishX, wishZ);
        }
        smooth = SMOOTH;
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
            for (int i = 0; i < rows; i++) {
                if (tick[i] <= lead) {
                    continue;
                }
                slope[i] = limit[i] - at(i) + price[i] / (2.0 * stiff);
                if (price[i] > 0.0 || slope[i] < 0.0) {
                    open[free++] = i;
                    worst = Math.max(worst, Math.abs(slope[i]));
                }
            }
            if (worst < (roughly > 0.0 ? roughly : patient ? FINE : SETTLED) || base - now > stiff * hopeless) {
                lost = base - now > stiff * hopeless;
                return;
            }
            newton(free);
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
                double then = value(next, wishX, wishZ);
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
        pulls(forceX, forceZ, pullX, pullZ);
        for (int j = lead; j < n; j++) {
            pullX[j] = push[j] * pullX[j] + wishX * end[j] + push[j] * leanX[j];
            pullZ[j] = push[j] * pullZ[j] + wishZ * endZ[j] + push[j] * leanZ[j];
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
        double moveX = 0.0;
        double moveZ = 0.0;
        double sumX = 0.0;
        double sumZ = 0.0;
        for (int j = lead; j < n; j++) {
            boolean later = j > lead;
            moveX = (later ? slowsX[j - 1] * moveX : 0.0) + push[j] * thrustX[j];
            moveZ = (later ? slowsZ[j - 1] * moveZ : 0.0) + push[j] * thrustZ[j];
            sumX = (later ? goesX[j - 1] * sumX : 0.0) + moveX;
            sumZ = (later ? goesZ[j - 1] * sumZ : 0.0) + moveZ;
            placeX[j + 1] = freeX[j + 1] + sumX;
            placeZ[j + 1] = freeZ[j + 1] + sumZ;
        }
    }

    private boolean halts(int i) {
        return !Double.isNaN((side[i] < 2 ? haltX : haltZ)[tick[i] - 1]);
    }

    private void newton(int free) {
        Arrays.fill(first, lead, n + 1, -1);
        for (int a = 0; a < free; a++) {
            int i = open[a];
            solid[a] = false;
            after[a] = first[tick[i]];
            first[tick[i]] = a;
        }
        for (int j = lead; j < n; j++) {
            double length = Math.sqrt(pullX[j] * pullX[j] + pullZ[j] * pullZ[j] + smooth * smooth * push[j] * push[j]);
            double much = length == 0.0 ? 0.0 : push[j] * push[j] / length;
            giveX[j] = much * (1.0 - thrustX[j] * thrustX[j]);
            giveZ[j] = much * (1.0 - thrustZ[j] * thrustZ[j]);
            giveBoth[j] = -much * thrustX[j] * thrustZ[j];
        }
        Arrays.fill(driveX, lead, n, 0.0);
        Arrays.fill(driveZ, lead, n, 0.0);
        int fewest = Integer.MAX_VALUE;
        int since = 0;
        for (int swap = 0; swap < MOST_SWAPS; swap++) {
            sweep(free);
            if (settled(free, since > PATIENCE)) {
                return;
            }
            since = wrong < fewest ? 0 : since + 1;
            fewest = Math.min(fewest, wrong);
            drive(free);
        }
        Arrays.fill(solid, 0, free, false);
        Arrays.fill(driveX, lead, n, 0.0);
        Arrays.fill(driveZ, lead, n, 0.0);
        sweep(free);
    }

    private boolean settled(int free, boolean single) {
        wrong = 0;
        boolean held = false;
        for (int a = 0; a < free; a++) {
            held |= solid[a] || price[open[a]] + step[a] < 0.0;
        }
        if (!held) {
            return true;
        }
        Arrays.fill(heldX, lead, n + 2, 0.0);
        Arrays.fill(heldZ, lead, n + 2, 0.0);
        for (int a = 0; a < free; a++) {
            force(open[a], -step[a], side[open[a]] < 2 ? heldX : heldZ);
        }
        respond();
        double x = 0.0;
        double z = 0.0;
        double u = 0.0;
        double w = 0.0;
        boolean same = true;
        int last = -1;
        for (int j = lead; j < n; j++) {
            boolean later = j > lead;
            u = (later ? slowsX[j - 1] * u : 0.0) + driveX[j];
            w = (later ? slowsZ[j - 1] * w : 0.0) + driveZ[j];
            x = (later ? goesX[j - 1] * x : 0.0) + u;
            z = (later ? goesZ[j - 1] * z : 0.0) + w;
            for (int a = first[j + 1]; a >= 0; a = after[a]) {
                int i = open[a];
                boolean before = solid[a];
                boolean now;
                if (before) {
                    double at = side[i] < 2 ? moves[i] ? u : x : moves[i] ? w : z;
                    now = slope[i] + ((side[i] & 1) == 0 ? -at : at) + step[a] / (2.0 * stiff) >= -TINY;
                } else {
                    now = price[i] + step[a] < -TINY;
                }
                if (before != now) {
                    same = false;
                    wrong++;
                    last = Math.max(last, a);
                    solid[a] = single ? before : now;
                }
            }
        }
        if (single && last >= 0) {
            solid[last] = !solid[last];
        }
        return same;
    }

    private void drive(int free) {
        Arrays.fill(heldX, lead, n + 2, 0.0);
        Arrays.fill(heldZ, lead, n + 2, 0.0);
        for (int a = 0; a < free; a++) {
            if (solid[a]) {
                int i = open[a];
                force(i, price[i], side[i] < 2 ? heldX : heldZ);
            }
        }
        respond();
    }

    private void respond() {
        pulls(heldX, heldZ, driveX, driveZ);
        for (int j = lead; j < n; j++) {
            double x = giveX[j] * driveX[j] + giveBoth[j] * driveZ[j];
            driveZ[j] = giveBoth[j] * driveX[j] + giveZ[j] * driveZ[j];
            driveX[j] = x;
        }
    }

    private void sweep(int free) {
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
        for (int j = lead; j < n; j++) {
            boolean fromX = !Double.isNaN(haltX[j]);
            boolean fromZ = !Double.isNaN(haltZ[j]);
            double onX = j == lead ? 0.0 : slowsX[j - 1];
            double onZ = j == lead ? 0.0 : slowsZ[j - 1];
            if (fromX) {
                x = 0.0;
                xx = 0.0;
                xu = 0.0;
                xz = 0.0;
                xw = 0.0;
            }
            if (fromZ) {
                z = 0.0;
                zz = 0.0;
                zw = 0.0;
                xz = 0.0;
                uz = 0.0;
            }
            u = onX * u + driveX[j];
            w = onZ * w + driveZ[j];
            x += u;
            z += w;
            uu = onX * onX * uu + giveX[j];
            ww = onZ * onZ * ww + giveZ[j];
            uw = onX * onZ * uw + giveBoth[j];
            xu *= onX;
            zw *= onZ;
            xw *= onZ;
            uz *= onX;
            xx += 2.0 * xu + uu;
            zz += 2.0 * zw + ww;
            xz += xw + uz + uw;
            xu += uu;
            zw += ww;
            xw += uw;
            uz += uw;
            for (int a = first[j + 1]; a >= 0; a = after[a]) {
                if (solid[a]) {
                    continue;
                }
                int i = open[a];
                boolean alongX = side[i] < 2;
                double sign = (side[i] & 1) == 0 ? -1.0 : 1.0;
                double gx = alongX ? moves[i] ? xu : xx : moves[i] ? xw : xz;
                double gu = alongX ? moves[i] ? uu : xu : moves[i] ? uw : uz;
                double gz = alongX ? moves[i] ? uz : xz : moves[i] ? zw : zz;
                double gw = alongX ? moves[i] ? uw : xw : moves[i] ? ww : zw;
                double whole = (alongX ? moves[i] ? gu : gx : moves[i] ? gw : gz) + loose;
                double told = alongX ? moves[i] ? u : x : moves[i] ? w : z;
                double off = (-sign * slope[i] - told) / whole;
                told(a, off, gx / whole, gu / whole, gz / whole, gw / whole);
                x += gx * off;
                u += gu * off;
                z += gz * off;
                w += gw * off;
                xx -= gx * gx / whole;
                xu -= gx * gu / whole;
                uu -= gu * gu / whole;
                zz -= gz * gz / whole;
                zw -= gz * gw / whole;
                ww -= gw * gw / whole;
                xz -= gx * gz / whole;
                xw -= gx * gw / whole;
                uz -= gu * gz / whole;
                uw -= gu * gw / whole;
            }
        }
        back(free);
    }

    private void told(int a, double off, double x, double u, double z, double w) {
        double[] row = gain[a];
        row[0] = off;
        row[1] = x;
        row[2] = u;
        row[3] = z;
        row[4] = w;
    }

    private void back(int free) {
        double x = 0.0;
        double u = 0.0;
        double z = 0.0;
        double w = 0.0;
        for (int j = n - 1; j >= lead; j--) {
            int count = 0;
            for (int a = first[j + 1]; a >= 0; a = after[a]) {
                order[count++] = a;
            }
            for (int k = count - 1; k >= 0; k--) {
                int a = order[k];
                int i = open[a];
                if (solid[a]) {
                    step[a] = -price[i];
                    continue;
                }
                double[] row = gain[a];
                double much = row[0] - row[1] * x - row[2] * u - row[3] * z - row[4] * w;
                step[a] = (side[i] & 1) == 0 ? -much : much;
                boolean alongX = side[i] < 2;
                x += alongX && !moves[i] ? much : 0.0;
                u += alongX && moves[i] ? much : 0.0;
                z += !alongX && !moves[i] ? much : 0.0;
                w += !alongX && moves[i] ? much : 0.0;
            }
            u = j == lead ? 0.0 : slowsX[j - 1] * (x + u);
            w = j == lead ? 0.0 : slowsZ[j - 1] * (z + w);
            x = j == lead ? 0.0 : goesX[j - 1] * x;
            z = j == lead ? 0.0 : goesZ[j - 1] * z;
        }
    }

    private void force(int i, double much, double[] force) {
        double signed = (side[i] & 1) == 0 ? -much : much;
        force[tick[i]] -= signed;
        if (moves[i] && !halts(i)) {
            force[tick[i] - 1] += signed;
        }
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
