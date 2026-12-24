package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.Arrays;

abstract class WholeCalmBand {

    static final int TAIL = 7;
    static final int KINDS = 8;
    static final int TURN = 8;
    static final int CHANGE = 9;
    static final double RAD = Math.PI / 180.0;
    private static final int LINES = 6;
    private static final double SMALL = 1.0e-12;

    static final class Pace {
        double cap = 1.0e4;
        double first = 1.0;
        double falls = 0.2;
        double end = 1.0e-5;
        double close = 1.0e-7;
        double still = 0.01;
        double damp = 1.0e-6;
        int steps = 60;
    }

    final PlanCalmModel model;
    final int n;
    PlanCalmModel.Path path;
    PlanCalmModel.Path next;
    int steps;
    double missed;
    double damping;

    int rows;
    int open;
    int shut;
    int[] id = new int[0];
    int[] rowSlot = new int[0];
    int[] rowTick = new int[0];
    double[] rowSign = new double[0];
    double[] miss = new double[0];
    double[] tailCost;
    double[] tailPull;
    final double[] tailOff = new double[TAIL];
    private double[] slack = new double[0];
    private double[] spare = new double[0];
    private double[] force = new double[0];
    private double[] stiff = new double[0];
    private double[] gives = new double[0];
    private double[] caps = new double[0];

    final double[][] hes;
    final double[][] gra;
    final double[][] act;
    final double[][] costate;
    final double[] onto = new double[2];
    final double[] fast = new double[2];

    WholeCalmBand(PlanCalmModel model, int slots) {
        this.model = model;
        n = model.n;
        path = model.new Path();
        next = model.new Path();
        hes = new double[slots][n + 1];
        gra = new double[slots][n + 1];
        act = new double[slots][n + 1];
        costate = new double[2][n + 1];
        shut = n;
    }

    static int slot(int kind, int axis) {
        return 2 * kind + axis;
    }

    abstract void measure();

    abstract boolean idle(int k);

    abstract int slotOf(int k);

    abstract int tickOf(int k);

    abstract double signOf(int k);

    double capOf(int k, double cap) {
        return cap;
    }

    abstract int extra();

    abstract void backward();

    abstract double forward();

    abstract double most();

    abstract void keep();

    abstract void step(double share);

    abstract void turned();

    abstract double slope();

    abstract double cost();

    boolean solve(Pace pace) {
        gather();
        measure();
        for (int k = 0; k < rows; k++) {
            caps[k] = capOf(id[k], pace.cap);
        }
        double mu = pace.first;
        rooms(mu);
        for (int k = 0; k < rows; k++) {
            force[k] = mu / slack[k];
        }
        damping = pace.damp;
        turned();
        double now = merit(mu);
        for (steps = 1; steps <= pace.steps; steps++) {
            RunGroup.check();
            barrier(mu);
            costates();
            backward();
            double most = forward();
            double go = Math.min(1.0, most() / Math.max(SMALL, most));
            double falls = falls(mu);
            boolean moved = false;
            double then = now;
            keep();
            for (int line = 0; line < LINES && !moved; line++, go *= moved ? 1.0 : 0.4) {
                step(go);
                measure();
                then = merit(mu);
                moved = then <= now + 1.0e-4 * go * falls + 1.0e-9 * Math.abs(now);
            }
            if (!moved) {
                step(0.0);
                measure();
                damping = Math.max(1.0e-4, damping) * 10.0;
                if (damping > 1.0e4) {
                    break;
                }
                continue;
            }
            duals(mu, go);
            turned();
            damping = go < 0.3 ? Math.max(1.0e-5, damping) * 4.0 : go < 0.99 ? damping : damping * 0.3;
            if (mu <= pace.end * 1.01 && most < pace.still && go > 0.9 && (damping < 0.3 || falls > -1.0e-4)) {
                break;
            }
            mu = Math.max(pace.end, go > 0.9 ? mu * pace.falls : go > 0.3 ? mu * 0.5 : mu);
            now = merit(mu);
            for (int k = 0; k < rows; k++) {
                force[k] = Math.max(0.1 * mu / slack[k], Math.min(10.0 * mu / slack[k], force[k]));
                force[k] = Math.min(force[k], caps[k] - 0.1 * mu / spare[k]);
            }
        }
        rooms(pace.end);
        barrier(pace.end);
        costates();
        missed = missed();
        return missed < pace.close;
    }

    void price(Pace pace) {
        gather();
        measure();
        for (int k = 0; k < rows; k++) {
            caps[k] = capOf(id[k], pace.cap);
        }
        rooms(pace.end);
        for (int k = 0; k < rows; k++) {
            force[k] = pace.end / slack[k];
        }
        damping = pace.damp;
        barrier(pace.end);
        costates();
        backward();
        missed = missed();
    }

    private void gather() {
        int all = model.count + extra();
        size(all);
        rows = 0;
        for (int k = 0; k < all; k++) {
            int t = tickOf(k);
            if (idle(k) || t < open || t >= shut && shut < n || t == open && open > 0 && k < model.count && model.kind[k] == PlanCalmModel.PLACE) {
                continue;
            }
            id[rows] = k;
            rowSlot[rows] = slotOf(k);
            rowTick[rows] = t;
            rowSign[rows++] = signOf(k);
        }
    }

    private double missed() {
        double sum = 0.0;
        for (int k = 0; k < rows; k++) {
            sum += id[k] < model.count && miss[k] > 0.0 ? miss[k] * miss[k] : 0.0;
        }
        return Math.sqrt(sum);
    }

    private void rooms(double mu) {
        for (int k = 0; k < rows; k++) {
            double cap = caps[k];
            double c = cap * miss[k];
            double root = Math.sqrt(c * c + 4.0 * mu * mu);
            spare[k] = c > 0.0 ? (c + 2.0 * mu + root) / (2.0 * cap) : (2.0 * mu + 4.0 * mu * mu / (root - c)) / (2.0 * cap);
            slack[k] = c < 0.0 ? (2.0 * mu - c + root) / (2.0 * cap) : (2.0 * mu + 4.0 * mu * mu / (root + c)) / (2.0 * cap);
        }
    }

    private double merit(double mu) {
        rooms(mu);
        double sum = 0.0;
        double product = 1.0;
        for (int k = 0; k < rows; k++) {
            sum += caps[k] * spare[k];
            product *= slack[k] * spare[k];
            if (product < 1.0e-200) {
                sum -= mu * Math.log(product);
                product = 1.0;
            }
        }
        return cost() + sum - mu * Math.log(product);
    }

    private double falls(double mu) {
        double sum = slope();
        for (int k = 0; k < rows; k++) {
            sum += mu / slack[k] * rowSign[k] * act[rowSlot[k]][rowTick[k]];
        }
        return Math.min(0.0, sum);
    }

    private void duals(double mu, double go) {
        for (int k = 0; k < rows; k++) {
            double cap = caps[k];
            double wanted = gives[k] + stiff[k] * rowSign[k] * act[rowSlot[k]][rowTick[k]];
            double moved = force[k] + go * (wanted - force[k]);
            force[k] = Math.max(0.05 * force[k], Math.min(cap - 0.05 * (cap - force[k]), moved));
        }
    }

    private void size(int count) {
        if (slack.length < count) {
            int size = count + 64;
            slack = new double[size];
            spare = new double[size];
            force = new double[size];
            miss = new double[size];
            stiff = new double[size];
            gives = new double[size];
            caps = new double[size];
            id = new int[size];
            rowSlot = new int[size];
            rowTick = new int[size];
            rowSign = new double[size];
        }
    }

    private void barrier(double mu) {
        for (int f = 0; f < hes.length; f++) {
            Arrays.fill(hes[f], open, shut + 1, 0.0);
            Arrays.fill(gra[f], open, shut + 1, 0.0);
        }
        for (int k = 0; k < rows; k++) {
            double d = 1.0 / (slack[k] / force[k] + spare[k] / (caps[k] - force[k]));
            stiff[k] = d;
            gives[k] = mu / slack[k];
            int f = rowSlot[k];
            int t = rowTick[k];
            hes[f][t] += d;
            gra[f][t] += rowSign[k] * gives[k];
        }
    }

    double tail(int r) {
        double sum = tailPull[r];
        for (int c = 0; c < TAIL; c++) {
            sum += tailCost[r * TAIL + c] * tailOff[c];
        }
        return sum;
    }

    double tail() {
        double sum = 0.0;
        for (int r = 0; r < TAIL; r++) {
            sum += 0.5 * tailOff[r] * (tail(r) + tailPull[r]);
        }
        return sum;
    }

    private void costates() {
        for (int i = 0; i < 2; i++) {
            double place = shut < n ? tail(2 * i) : gra[slot(PlanCalmModel.PLACE, i)][n];
            double speed = shut < n ? tail(2 * i + 1) : 0.0;
            for (int t = shut - 1; t >= open; t--) {
                boolean hit = model.hit[i][t] != 0;
                double goes = path.clamped[i][t] ? 0.0 : model.slows[t];
                double reach = gra[slot(PlanCalmModel.REACH, i)][t];
                double raw = gra[slot(PlanCalmModel.RAW, i)][t];
                double after = hit ? 0.0 : place + reach;
                double later = hit ? 0.0 : speed + reach;
                double moved = goes * ((model.stuck[i][t] ? 0.0 : after) + model.drag[t] * later + raw) + gra[slot(PlanCalmModel.MOVE, i)][t];
                costate[i][t] = moved;
                place = after + raw + gra[slot(PlanCalmModel.PLACE, i)][t];
                speed = path.keeps[i][t] ? moved : 0.0;
            }
        }
    }

    void gains(int t) {
        for (int i = 0; i < 2; i++) {
            double goes = model.hit[i][t] != 0 || path.clamped[i][t] ? 0.0 : model.slows[t];
            onto[i] = model.stuck[i][t] ? 0.0 : goes;
            fast[i] = goes * model.drag[t];
        }
    }

    void onRows(int t, int i, double[] h, double[] g, int wide, int control, double lean) {
        int px = 2 * i;
        int vx = px + 1;
        double keep = path.keeps[i][t] ? 1.0 : 0.0;
        double goes = path.clamped[i][t] ? 0.0 : model.slows[t];
        int f = slot(PlanCalmModel.PLACE, i);
        h[px * wide + px] += hes[f][t];
        g[px] += gra[f][t];
        f = slot(PlanCalmModel.RAW, i);
        if (hes[f][t] != 0.0) {
            add(h, g, wide, px, vx, control, 1.0, goes * keep, goes * lean, hes[f][t], gra[f][t]);
        }
        f = slot(PlanCalmModel.MOVE, i);
        if (hes[f][t] != 0.0) {
            add(h, g, wide, px, vx, control, 0.0, keep, lean, hes[f][t], gra[f][t]);
        }
        f = slot(PlanCalmModel.REACH, i);
        if (hes[f][t] != 0.0 && model.hit[i][t] == 0) {
            double lift = goes * ((model.stuck[i][t] ? 0.0 : 1.0) + model.drag[t]);
            add(h, g, wide, px, vx, control, 1.0, lift * keep, lift * lean, hes[f][t], gra[f][t]);
        }
    }

    private static void add(double[] h, double[] g, int wide, int px, int vx, int u, double onPlace, double onSpeed, double onControl, double d, double r) {
        h[px * wide + px] += d * onPlace * onPlace;
        h[px * wide + vx] += d * onPlace * onSpeed;
        h[vx * wide + px] += d * onPlace * onSpeed;
        h[px * wide + u] += d * onPlace * onControl;
        h[u * wide + px] += d * onPlace * onControl;
        h[vx * wide + vx] += d * onSpeed * onSpeed;
        h[vx * wide + u] += d * onSpeed * onControl;
        h[u * wide + vx] += d * onSpeed * onControl;
        h[u * wide + u] += d * onControl * onControl;
        g[px] += r * onPlace;
        g[vx] += r * onSpeed;
        g[u] += r * onControl;
    }

    void follow(int t, int i, double[] state, double pushed) {
        double place = state[2 * i];
        double goes = path.clamped[i][t] ? 0.0 : model.slows[t];
        double moved = (path.keeps[i][t] ? state[2 * i + 1] : 0.0) + pushed;
        boolean hit = model.hit[i][t] != 0;
        double to = hit ? 0.0 : place + (model.stuck[i][t] ? 0.0 : goes * moved);
        double later = hit ? 0.0 : model.drag[t] * goes * moved;
        act[slot(PlanCalmModel.PLACE, i)][t] = place;
        act[slot(PlanCalmModel.RAW, i)][t] = place + goes * moved;
        act[slot(PlanCalmModel.MOVE, i)][t] = moved;
        act[slot(PlanCalmModel.REACH, i)][t] = hit ? 0.0 : to + later;
        state[2 * i] = to;
        state[2 * i + 1] = later;
    }

    void swap() {
        PlanCalmModel.Path was = path;
        path = next;
        next = was;
    }
}
