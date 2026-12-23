package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactLandCone {

    static final double MOST_ROOM = 0.05;
    private static final double DONE = 2.0e-8;
    private static final double FIRST_GAP = 0.3;
    private static final double FIRST_PUSH = 0.5;
    private static final double FIRST_PULL = 1.1;
    private static final double SHORT_OF = 0.95;
    private static final double NEARLY = 0.999;
    private static final double CENTRED = 0.3;
    private static final double SLOWS = 0.7;
    private static final double NOISE = 1.0e-6;
    private static final int MOST_STEPS = 60;
    private static final int STUCK = 4;
    private static final int STATE = 4;
    private static final int GAINS = 8;

    final int n;
    final double[] radius;
    final double[] start = new double[2];
    final double[] speed = new double[2];
    final double[][] keep;
    final boolean[][] stop;
    final double[][] wall;
    final double[][] slide;
    final double[][] back;
    final double[][] share;
    final double[][] thrust;
    final double[][] aim;
    final double[][] centre;
    double bound;
    double mostRoom = MOST_ROOM;
    double room;
    int steps;
    boolean gaveUp;

    int rows;
    int[] tick = new int[64];
    int[] axis = new int[64];
    boolean[] onMove = new boolean[64];
    double[] lead = new double[64];
    double[] sign = new double[64];
    double[] limit = new double[64];
    double[] weight = new double[64];

    private final double[][] place;
    private final double[][] move;
    private final double[] keepX;
    private final double[] keepZ;
    private final double[] pushX;
    private final double[] pushZ;
    private final double[] bestX;
    private final double[] bestZ;
    private final double[] pullX;
    private final double[] pullZ;
    private final double[] pullOut;
    private final double[] stepX;
    private final double[] stepZ;
    private final double[] turnX;
    private final double[] turnZ;
    private final double[] sideX;
    private final double[] sideZ;
    private final double[] sideOut;
    private final double[] bendX;
    private final double[] bendZ;
    private final double[] bendOut;
    private final double[] diskXX;
    private final double[] diskXZ;
    private final double[] diskZZ;
    private final double[] diskX;
    private final double[] diskZ;
    private final double[] whole;
    private final double[] wholeX;
    private final double[] wholeZ;
    private final double[] wholeScale;
    private final double[] gain;
    private final double[] backXX;
    private final double[] backXZ;
    private final double[] backZZ;
    private final double[] leadX;
    private final double[] leadZ;
    private final double[] state;
    private final double[] change;
    private final double[] swing;
    private final double[] stiff;
    private final double[] tilt;
    private final double[] cross;
    private final double[] load;
    private final int[] holder;

    private int held;
    private double first;
    private double firstPrice;
    private boolean aims;
    private double mostNow;
    private int[] own = new int[64];
    private int[] slot = new int[64];
    private double[] side = new double[64];
    private double[] fore = new double[64];
    private double[] base = new double[64];
    private double[] slack = new double[64];
    private double[] price = new double[64];
    private double[] bestPrice = new double[64];
    private double[] ratio = new double[64];
    private double[] slackStep = new double[64];
    private double[] priceStep = new double[64];
    private double[] wish = new double[64];

    ExactLandCone(int ticks) {
        n = ticks;
        radius = new double[n];
        keep = new double[2][n];
        stop = new boolean[2][n];
        wall = new double[2][n];
        slide = new double[2][n];
        back = new double[2][n];
        share = new double[2][n];
        Arrays.fill(share[0], 1.0);
        Arrays.fill(share[1], 1.0);
        thrust = new double[2][n];
        aim = new double[2][n];
        centre = new double[2][n];
        place = new double[2][n + 1];
        move = new double[2][n + 1];
        keepX = new double[n];
        keepZ = new double[n];
        pushX = new double[n];
        pushZ = new double[n];
        bestX = new double[n];
        bestZ = new double[n];
        pullX = new double[n];
        pullZ = new double[n];
        pullOut = new double[n];
        stepX = new double[n];
        stepZ = new double[n];
        turnX = new double[n];
        turnZ = new double[n];
        sideX = new double[n];
        sideZ = new double[n];
        sideOut = new double[n];
        bendX = new double[n];
        bendZ = new double[n];
        bendOut = new double[n];
        diskXX = new double[n];
        diskXZ = new double[n];
        diskZZ = new double[n];
        diskX = new double[n];
        diskZ = new double[n];
        whole = new double[n];
        wholeX = new double[n];
        wholeZ = new double[n];
        wholeScale = new double[n];
        gain = new double[GAINS * n];
        backXX = new double[n];
        backXZ = new double[n];
        backZZ = new double[n];
        leadX = new double[n];
        leadZ = new double[n];
        state = new double[STATE * (n + 1)];
        change = new double[STATE * (n + 1)];
        swing = new double[STATE * (n + 1)];
        stiff = new double[STATE * (n + 1)];
        tilt = new double[STATE * (n + 1)];
        cross = new double[STATE * (n + 1)];
        load = new double[STATE * (n + 1)];
        holder = new int[2 * STATE * (n + 1)];
    }

    void begin() {
        rows = 0;
    }

    void row(int atTick, int alongAxis, boolean moves, double side, double most) {
        row(atTick, alongAxis, moves, 0.0, side, most);
    }

    void ahead(int atTick, int alongAxis, double keeps, double side, double most) {
        row(atTick, alongAxis, false, keeps, side, most);
    }

    private void row(int atTick, int alongAxis, boolean moves, double keeps, double side, double most) {
        if (rows == limit.length) {
            int size = 2 * rows;
            tick = Arrays.copyOf(tick, size);
            axis = Arrays.copyOf(axis, size);
            onMove = Arrays.copyOf(onMove, size);
            lead = Arrays.copyOf(lead, size);
            sign = Arrays.copyOf(sign, size);
            limit = Arrays.copyOf(limit, size);
            weight = Arrays.copyOf(weight, size);
        }
        tick[rows] = atTick;
        axis[rows] = alongAxis;
        onMove[rows] = moves;
        lead[rows] = keeps;
        sign[rows] = side;
        limit[rows++] = most;
    }

    void walk(double[][] by, double[][] places, double[][] moves) {
        for (int a = 0; a < 2; a++) {
            double p = start[a];
            double v = 0.0;
            places[a][0] = p;
            moves[a][0] = 0.0;
            for (int g = 0; g < n; g++) {
                if (stop[a][g]) {
                    p = wall[a][g];
                    v = 0.0;
                } else if (slide[a][g] != 0.0) {
                    p += slide[a][g] - v;
                    v = slide[a][g];
                }
                v = (g == 0 ? speed[a] : keep[a][g] * v) + centre[a][g] + by[a][g];
                p += share[a][g] == 0.0 ? 0.0 : share[a][g] * v - back[a][g];
                places[a][g + 1] = p;
                moves[a][g + 1] = v;
            }
        }
    }

    private void gather() {
        if (slot.length < rows) {
            int size = limit.length;
            own = new int[size];
            slot = new int[size];
            side = new double[size];
            fore = new double[size];
            base = new double[size];
            slack = new double[size];
            price = new double[size];
            bestPrice = new double[size];
            ratio = new double[size];
            slackStep = new double[size];
            priceStep = new double[size];
            wish = new double[size];
        }
        Arrays.fill(holder, -1);
        held = 0;
        for (int k = 0; k < rows; k++) {
            int at = STATE * tick[k] + 2 * axis[k] + (onMove[k] ? 1 : 0);
            double left = limit[k] - sign[k] * (onMove[k] ? move : place)[axis[k]][tick[k]];
            if (lead[k] != 0.0) {
                left -= sign[k] * lead[k] * move[axis[k]][tick[k]];
                slot[held] = at;
                side[held] = sign[k];
                fore[held] = lead[k];
                base[held] = left;
                own[held++] = k;
                continue;
            }
            int hold = 2 * at + (sign[k] > 0.0 ? 1 : 0);
            int h = holder[hold];
            if (h < 0 || side[h] != sign[k]) {
                h = held++;
                holder[hold] = h;
                slot[h] = at;
                side[h] = sign[k];
                fore[h] = 0.0;
                base[h] = left;
                own[h] = k;
            } else if (left < base[h]) {
                base[h] = left;
                own[h] = k;
            }
        }
        for (int g = 0; g < n; g++) {
            keepX[g] = g == 0 ? 0.0 : keep[0][g];
            keepZ[g] = g == 0 ? 0.0 : keep[1][g];
        }
    }

    private void respond(double[] byX, double[] byZ, double[] out) {
        double px = 0.0;
        double vx = 0.0;
        double pz = 0.0;
        double vz = 0.0;
        boolean[] stopX = stop[0];
        boolean[] stopZ = stop[1];
        for (int g = 0, at = STATE; g < n; g++, at += STATE) {
            if (stopX[g]) {
                px = 0.0;
                vx = 0.0;
            } else if (slide[0][g] != 0.0) {
                px -= vx;
                vx = 0.0;
            }
            vx = keepX[g] * vx + byX[g];
            px += share[0][g] * vx;
            if (stopZ[g]) {
                pz = 0.0;
                vz = 0.0;
            } else if (slide[1][g] != 0.0) {
                pz -= vz;
                vz = 0.0;
            }
            vz = keepZ[g] * vz + byZ[g];
            pz += share[1][g] * vz;
            out[at] = px;
            out[at + 1] = vx;
            out[at + 2] = pz;
            out[at + 3] = vz;
        }
    }

    private void pull(double[] prices) {
        Arrays.fill(load, 0.0);
        for (int k = 0; k < held; k++) {
            load[slot[k]] += side[k] * prices[k];
            if (fore[k] != 0.0) load[slot[k] + 1] += fore[k] * side[k] * prices[k];
        }
        double px = 0.0;
        double vx = 0.0;
        double pz = 0.0;
        double vz = 0.0;
        for (int g = n - 1, at = STATE * n; g >= 0; g--, at -= STATE) {
            px += load[at];
            vx += load[at + 1];
            pz += load[at + 2];
            vz += load[at + 3];
            double bothX = share[0][g] * px + vx;
            pullX[g] = bothX - aim[0][g];
            vx = keepX[g] * bothX;
            if (stop[0][g]) {
                px = 0.0;
                vx = 0.0;
            } else if (slide[0][g] != 0.0) {
                vx = -px;
            }
            double bothZ = share[1][g] * pz + vz;
            pullZ[g] = bothZ - aim[1][g];
            vz = keepZ[g] * bothZ;
            if (stop[1][g]) {
                pz = 0.0;
                vz = 0.0;
            } else if (slide[1][g] != 0.0) {
                vz = -pz;
            }
        }
    }

    double solve(double giveUpUnder) {
        Arrays.fill(thrust[0], 0.0);
        Arrays.fill(thrust[1], 0.0);
        walk(thrust, place, move);
        gather();
        double swayed = sways();
        begins();
        double now = first;
        double topSlack = mostRoom - now;
        double topPrice = firstPrice;
        double bestLow = -Double.MAX_VALUE;
        double bestHigh = Double.MAX_VALUE;
        int stuck = 0;
        gaveUp = false;
        for (int round = 0; ; round++) {
            double gap = product(topSlack, topPrice);
            double high = highest(topPrice);
            double low = lowest();
            double wide = bestHigh - bestLow;
            if (low > bestLow) {
                bestLow = low;
                room = mostNow;
                System.arraycopy(pushX, 0, bestX, 0, n);
                System.arraycopy(pushZ, 0, bestZ, 0, n);
            }
            if (high < bestHigh) {
                bestHigh = high;
                System.arraycopy(price, 0, bestPrice, 0, held);
            }
            gaveUp = bestHigh + swayed < giveUpUnder;
            stuck = bestHigh - bestLow > SLOWS * wide ? stuck + 1 : 0;
            if (gaveUp || bestHigh - bestLow < DONE || round >= MOST_STEPS || stuck >= STUCK && bestHigh - bestLow < NOISE) {
                break;
            }
            steps++;
            double even = gap / (held + n + 1);
            scale();
            double topRatio = topPrice / topSlack;
            double sway = ratios(topRatio);
            factor();
            solves(tilt, null, null, turnX, turnZ);
            respond(turnX, turnZ, swing);
            sway = adds(sway, 1.0, swing);
            double byRoom = guess(sway);
            slackSteps(byRoom, false);
            double topBy = -byRoom;
            double topPriceBy = -topPrice - topRatio * topBy;
            sides(false);
            double partIn = Math.min(1.0, reachIn(topSlack, topBy));
            double partOut = Math.min(1.0, reachOut(topPrice, topPriceBy));
            double share = Math.max(0.0, after(partIn, partOut, (topSlack + partIn * topBy) * (topPrice + partOut * topPriceBy)) / gap);
            double goal = even * share * share;
            double close = SHORT_OF + (NEARLY - SHORT_OF) * Math.min(partIn, partOut);
            double topWish = (goal - topBy * topPriceBy) / topSlack;
            double lift = wishes(goal, 1.0 - topWish);
            correct(goal);
            byRoom = corrected(lift, sway);
            slackSteps(byRoom, true);
            topBy = -byRoom;
            topPriceBy = -topPrice + topWish - topRatio * topBy;
            partIn = Math.min(1.0, close * reachIn(topSlack, topBy));
            partOut = Math.min(1.0, close * reachOut(topPrice, topPriceBy));
            if (!(partIn >= 0.0) || !(partOut >= 0.0)) {
                break;
            }
            now += partIn * byRoom;
            topSlack = mostRoom - now;
            topPrice += partOut * topPriceBy;
            advance(partIn, partOut, now);
            pull(price);
            keepIn(CENTRED * product(topSlack, topPrice) / (held + n + 1));
        }
        ends(bestHigh);
        return room;
    }

    private void ends(double high) {
        System.arraycopy(bestX, 0, thrust[0], 0, n);
        System.arraycopy(bestZ, 0, thrust[1], 0, n);
        walk(thrust, place, move);
        for (int a = 0; a < 2; a++) {
            for (int g = 0; g < n; g++) {
                thrust[a][g] += centre[a][g];
            }
        }
        bound = high;
        weigh();
    }

    private double sways() {
        aims = false;
        double swayed = 0.0;
        for (int g = 0; g < n; g++) {
            aims |= aim[0][g] != 0.0 || aim[1][g] != 0.0;
            swayed += radius[g] * Math.sqrt(aim[0][g] * aim[0][g] + aim[1][g] * aim[1][g]);
        }
        return swayed;
    }

    private double highest(double topPrice) {
        double high = topPrice * mostRoom;
        double sum = topPrice;
        double most = mostRoom;
        for (int k = 0; k < held; k++) {
            high += price[k] * base[k];
            sum += price[k];
            most = Math.min(most, base[k] - side[k] * along(state, k));
        }
        high /= sum;
        mostNow = most;
        for (int g = 0; g < n; g++) {
            high += radius[g] * Math.sqrt(pullX[g] * pullX[g] + pullZ[g] * pullZ[g]);
        }
        return high;
    }

    private double lowest() {
        double low = mostNow;
        for (int g = 0; g < n; g++) {
            low += aim[0][g] * pushX[g] + aim[1][g] * pushZ[g];
        }
        return low;
    }

    private double ratios(double topRatio) {
        double sway = topRatio;
        Arrays.fill(stiff, 0.0);
        Arrays.fill(tilt, 0.0);
        Arrays.fill(cross, 0.0);
        for (int k = 0; k < held; k++) {
            double d = price[k] / slack[k];
            ratio[k] = d;
            stiff[slot[k]] += side[k] * side[k] * d;
            tilt[slot[k]] += side[k] * d;
            if (fore[k] != 0.0) {
                stiff[slot[k] + 1] += fore[k] * fore[k] * d;
                cross[slot[k]] += fore[k] * d;
                tilt[slot[k] + 1] += fore[k] * side[k] * d;
            }
            sway += d;
        }
        return sway;
    }

    private double adds(double sum, double sign, double[] by) {
        for (int at = STATE; at < by.length; at++) {
            sum += sign * (tilt[at] * by[at]);
        }
        return sum;
    }

    private double guess(double sway) {
        double lift = 1.0;
        if (aims) {
            for (int g = 0; g < n; g++) {
                bendX[g] = -aim[0][g];
                bendZ[g] = -aim[1][g];
            }
            Arrays.fill(load, 0.0);
            solves(load, bendX, bendZ, stepX, stepZ);
            respond(stepX, stepZ, change);
            lift = adds(lift, -1.0, change);
        } else {
            Arrays.fill(stepX, 0.0);
            Arrays.fill(stepZ, 0.0);
            Arrays.fill(change, 0.0);
        }
        double byRoom = lift / sway;
        turns(byRoom);
        return byRoom;
    }

    private void turns(double byRoom) {
        for (int g = 0; g < n; g++) {
            stepX[g] += byRoom * turnX[g];
            stepZ[g] += byRoom * turnZ[g];
        }
        for (int at = STATE; at < change.length; at++) {
            change[at] += byRoom * swing[at];
        }
    }

    private double corrected(double lift, double sway) {
        for (int g = 0; g < n; g++) {
            leadX[g] = -aim[0][g] - bendX[g];
            leadZ[g] = -aim[1][g] - bendZ[g];
        }
        solves(load, leadX, leadZ, stepX, stepZ);
        respond(stepX, stepZ, change);
        double byRoom = adds(lift, -1.0, change) / sway;
        turns(byRoom);
        sides(true);
        return byRoom;
    }

    private void slackSteps(double byRoom, boolean wished) {
        for (int k = 0; k < held; k++) {
            double by = -side[k] * along(change, k) - byRoom;
            slackStep[k] = by;
            priceStep[k] = (wished ? -price[k] + wish[k] : -price[k]) - ratio[k] * by;
        }
    }

    private void sides(boolean bent) {
        for (int g = 0; g < n; g++) {
            double o = bent ? -pullOut[g] + bendOut[g] : -pullOut[g];
            double x = bent ? -pullX[g] + bendX[g] : -pullX[g];
            double z = bent ? -pullZ[g] + bendZ[g] : -pullZ[g];
            sideOut[g] = o - diskX[g] * stepX[g] - diskZ[g] * stepZ[g];
            sideX[g] = x - diskXX[g] * stepX[g] - diskXZ[g] * stepZ[g];
            sideZ[g] = z - diskXZ[g] * stepX[g] - diskZZ[g] * stepZ[g];
        }
    }

    private double after(double partIn, double partOut, double after) {
        for (int k = 0; k < held; k++) {
            after += (slack[k] + partIn * slackStep[k]) * (price[k] + partOut * priceStep[k]);
        }
        for (int g = 0; g < n; g++) {
            after += radius[g] * (pullOut[g] + partOut * sideOut[g])
                    + (pushX[g] + partIn * stepX[g]) * (pullX[g] + partOut * sideX[g])
                    + (pushZ[g] + partIn * stepZ[g]) * (pullZ[g] + partOut * sideZ[g]);
        }
        return after;
    }

    private double wishes(double goal, double lift) {
        Arrays.fill(load, 0.0);
        for (int k = 0; k < held; k++) {
            double e = (goal - slackStep[k] * priceStep[k]) / slack[k];
            wish[k] = e;
            lift -= e;
            load[slot[k]] += side[k] * e;
            if (fore[k] != 0.0) load[slot[k] + 1] += fore[k] * side[k] * e;
        }
        return lift;
    }

    private void advance(double partIn, double partOut, double now) {
        for (int g = 0; g < n; g++) {
            pushX[g] += partIn * stepX[g];
            pushZ[g] += partIn * stepZ[g];
            pullOut[g] += partOut * sideOut[g];
        }
        respond(pushX, pushZ, state);
        for (int k = 0; k < held; k++) {
            slack[k] = Math.max(1.0e-16, base[k] - now - side[k] * along(state, k));
            price[k] += partOut * priceStep[k];
        }
    }

    private void keepIn(double even) {
        for (int g = 0; g < n; g++) {
            double left = radius[g] * radius[g] - pushX[g] * pushX[g] - pushZ[g] * pushZ[g];
            double size = pullX[g] * pullX[g] + pullZ[g] * pullZ[g];
            pullOut[g] = Math.max(pullOut[g], Math.sqrt(size + even * even / left) * (1.0 + 1.0e-14));
        }
    }

    private double along(double[] by, int k) {
        return fore[k] == 0.0 ? by[slot[k]] : by[slot[k]] + fore[k] * by[slot[k] + 1];
    }

    private void weigh() {
        double sum = 0.0;
        for (int k = 0; k < held; k++) {
            sum += bestPrice[k];
        }
        Arrays.fill(weight, 0, rows, 0.0);
        for (int k = 0; k < held; k++) {
            weight[own[k]] = bestPrice[k] / sum;
        }
    }

    private double product(double topSlack, double topPrice) {
        double sum = topSlack * topPrice;
        for (int k = 0; k < held; k++) {
            sum += slack[k] * price[k];
        }
        for (int g = 0; g < n; g++) {
            sum += radius[g] * pullOut[g] + pushX[g] * pullX[g] + pushZ[g] * pullZ[g];
        }
        return sum;
    }

    private void begins() {
        Arrays.fill(state, 0.0);
        opens();
        pull(price);
        for (int g = 0; g < n; g++) {
            double size = Math.sqrt(pullX[g] * pullX[g] + pullZ[g] * pullZ[g]);
            double part = size > 0.0 ? -FIRST_PUSH * radius[g] / size : 0.0;
            pushX[g] = part * pullX[g];
            pushZ[g] = part * pullZ[g];
        }
        respond(pushX, pushZ, state);
        double even = opens();
        pull(price);
        for (int g = 0; g < n; g++) {
            pullOut[g] = Math.max(even / radius[g], FIRST_PULL * Math.sqrt(pullX[g] * pullX[g] + pullZ[g] * pullZ[g]));
        }
    }

    private double opens() {
        double least = mostRoom;
        for (int k = 0; k < held; k++) {
            slack[k] = base[k] - side[k] * along(state, k);
            least = Math.min(least, slack[k]);
        }
        first = least - FIRST_GAP;
        double sum = 1.0 / (mostRoom - first);
        for (int k = 0; k < held; k++) {
            slack[k] -= first;
            sum += 1.0 / slack[k];
        }
        firstPrice = 1.0 / (sum * (mostRoom - first));
        for (int k = 0; k < held; k++) {
            price[k] = 1.0 / (sum * slack[k]);
        }
        return 1.0 / sum;
    }

    private void scale() {
        for (int g = 0; g < n; g++) {
            double x = pushX[g];
            double z = pushZ[g];
            double r = radius[g];
            double size = Math.sqrt(x * x + z * z);
            double in = Math.sqrt((r - size) * (r + size));
            double pullSize = Math.sqrt(pullX[g] * pullX[g] + pullZ[g] * pullZ[g]);
            double out = Math.sqrt((pullOut[g] - pullSize) * (pullOut[g] + pullSize));
            double byIn = 1.0 / in;
            double byOut = 1.0 / out;
            double close = 1.0 + (r * pullOut[g] + x * pullX[g] + z * pullZ[g]) * byIn * byOut;
            double part = 1.0 / Math.sqrt(2.0 * close);
            double wo = (r * byIn + pullOut[g] * byOut) * part;
            double wx = (x * byIn - pullX[g] * byOut) * part;
            double wz = (z * byIn - pullZ[g] * byOut) * part;
            double eta = out * byIn;
            diskXX[g] = eta * (1.0 + 2.0 * wx * wx);
            diskXZ[g] = eta * 2.0 * wx * wz;
            diskZZ[g] = eta * (1.0 + 2.0 * wz * wz);
            diskX[g] = -eta * 2.0 * wo * wx;
            diskZ[g] = -eta * 2.0 * wo * wz;
            whole[g] = wo;
            wholeX[g] = wx;
            wholeZ[g] = wz;
            wholeScale[g] = eta;
        }
    }

    private void correct(double goal) {
        for (int g = 0; g < n; g++) {
            double wo = whole[g];
            double wx = wholeX[g];
            double wz = wholeZ[g];
            double eta = Math.sqrt(1.0 / wholeScale[g]);
            double byEta = 1.0 / eta;
            double fold = 1.0 / (1.0 + wo);
            double sx = stepX[g];
            double sz = stepZ[g];
            double along = wx * sx + wz * sz;
            double ao = -along * byEta;
            double ax = (sx + wx * along * fold) * byEta;
            double az = (sz + wz * along * fold) * byEta;
            double qo = sideOut[g];
            double qx = sideX[g];
            double qz = sideZ[g];
            along = wx * qx + wz * qz;
            double bo = (wo * qo + along) * eta;
            double bx = (qx + wx * (qo + along * fold)) * eta;
            double bz = (qz + wz * (qo + along * fold)) * eta;
            double co = goal - ao * bo - ax * bx - az * bz;
            double cx = -ao * bx - bo * ax;
            double cz = -ao * bz - bo * az;
            double x = pushX[g];
            double z = pushZ[g];
            double r = radius[g];
            along = wx * x + wz * z;
            double lo = (wo * r - along) * byEta;
            double lx = (x + wx * (along * fold - r)) * byEta;
            double lz = (z + wz * (along * fold - r)) * byEta;
            double det = (r * r - x * x - z * z) * byEta * byEta;
            double ko = (lo * co - lx * cx - lz * cz) / det;
            double kx = (cx - lx * ko) / lo;
            double kz = (cz - lz * ko) / lo;
            along = wx * kx + wz * kz;
            bendOut[g] = (wo * ko - along) * byEta;
            bendX[g] = (kx + wx * (along * fold - ko)) * byEta;
            bendZ[g] = (kz + wz * (along * fold - ko)) * byEta;
        }
    }

    private double reachIn(double top, double topBy) {
        double worst = Math.max(1.0e-9, -topBy / top);
        for (int k = 0; k < held; k++) {
            worst = Math.max(worst, -slackStep[k] / slack[k]);
        }
        double part = 1.0 / worst;
        for (int g = 0; g < n; g++) {
            double x = pushX[g];
            double z = pushZ[g];
            part = Math.min(part, reach(stepX[g] * stepX[g] + stepZ[g] * stepZ[g], x * stepX[g] + z * stepZ[g], radius[g] * radius[g] - x * x - z * z));
        }
        return part;
    }

    private double reachOut(double top, double topBy) {
        double worst = Math.max(1.0e-9, -topBy / top);
        for (int k = 0; k < held; k++) {
            worst = Math.max(worst, -priceStep[k] / price[k]);
        }
        double part = 1.0 / worst;
        for (int g = 0; g < n; g++) {
            double o = pullOut[g];
            double x = pullX[g];
            double z = pullZ[g];
            double by = sideOut[g];
            if (by < 0.0) {
                part = Math.min(part, -o / by);
            }
            part = Math.min(part, reach(sideX[g] * sideX[g] + sideZ[g] * sideZ[g] - by * by, x * sideX[g] + z * sideZ[g] - o * by, o * o - x * x - z * z));
        }
        return part;
    }

    private static double reach(double a, double b, double c) {
        double under = b * b + a * c;
        if (under < 0.0) {
            return Double.MAX_VALUE;
        }
        double root = Math.sqrt(under);
        double down = b + root;
        return down > 0.0 ? c / down : Double.MAX_VALUE;
    }

    private void factor() {
        int at = STATE * n;
        double aa = stiff[at];
        double ab = cross[at];
        double ac = 0.0;
        double ad = 0.0;
        double bb = stiff[at + 1];
        double bc = 0.0;
        double bd = 0.0;
        double cc = stiff[at + 2];
        double cd = cross[at + 2];
        double dd = stiff[at + 3];
        for (int g = n - 1; g >= 0; g--) {
            double kx = keepX[g];
            double kz = keepZ[g];
            double goX = share[0][g];
            double goZ = share[1][g];
            double xa = goX * aa + ab;
            double xb = goX * (xa + ab) + bb;
            double xc = goX * ac + bc;
            double xd = goZ * xc + goX * ad + bd;
            double za = goZ * ac + ad;
            double zc = goZ * cc + cd;
            double zd = goZ * (zc + cd) + dd;
            double xx = diskXX[g] + xb;
            double xz = diskXZ[g] + xd;
            double zz = diskZZ[g] + zd;
            double by = 1.0 / (xx * zz - xz * xz);
            double ixx = zz * by;
            double ixz = -xz * by;
            double izz = xx * by;
            double zb = kx * xd;
            double fab = kx * xa;
            double fbb = kx * kx * xb;
            double fad = kz * za;
            double fbc = kx * xc;
            double fbd = kx * kz * xd;
            double fcd = kz * zc;
            double fdd = kz * kz * zd;
            xb *= kx;
            xd *= kz;
            zd *= kz;
            double kxa = -(ixx * xa + ixz * za);
            double kxb = -(ixx * xb + ixz * zb);
            double kxc = -(ixx * xc + ixz * zc);
            double kxd = -(ixx * xd + ixz * zd);
            double kza = -(ixz * xa + izz * za);
            double kzb = -(ixz * xb + izz * zb);
            double kzc = -(ixz * xc + izz * zc);
            double kzd = -(ixz * xd + izz * zd);
            int to = GAINS * g;
            gain[to] = kxa;
            gain[to + 1] = kxb;
            gain[to + 2] = kxc;
            gain[to + 3] = kxd;
            gain[to + 4] = kza;
            gain[to + 5] = kzb;
            gain[to + 6] = kzc;
            gain[to + 7] = kzd;
            backXX[g] = ixx;
            backXZ[g] = ixz;
            backZZ[g] = izz;
            at -= STATE;
            aa += xa * kxa + za * kza;
            ab = fab + xa * kxb + za * kzb;
            ac += xa * kxc + za * kzc;
            ad = fad + xa * kxd + za * kzd;
            bb = fbb + xb * kxb + zb * kzb;
            bc = fbc + xb * kxc + zb * kzc;
            bd = fbd + xb * kxd + zb * kzd;
            cc += xc * kxc + zc * kzc;
            cd = fcd + xc * kxd + zc * kzd;
            dd = fdd + xd * kxd + zd * kzd;
            if (stop[0][g]) {
                aa = ab = ac = ad = bb = bc = bd = 0.0;
            } else if (slide[0][g] != 0.0) {
                ab = -aa;
                bb = aa;
                bc = -ac;
                bd = -ad;
            }
            if (stop[1][g]) {
                cc = cd = dd = ac = ad = bc = bd = 0.0;
            } else if (slide[1][g] != 0.0) {
                cd = -cc;
                dd = cc;
                ad = -ac;
                bd = -bc;
            }
            aa += stiff[at];
            bb += stiff[at + 1];
            cc += stiff[at + 2];
            dd += stiff[at + 3];
            ab += cross[at];
            cd += cross[at + 2];
        }
    }

    private void solves(double[] onState, double[] onX, double[] onZ, double[] outX, double[] outZ) {
        int at = STATE * n;
        double a = onState[at];
        double b = onState[at + 1];
        double c = onState[at + 2];
        double d = onState[at + 3];
        for (int g = n - 1; g >= 0; g--) {
            double x = share[0][g] * a + b;
            double z = share[1][g] * c + d;
            b = keepX[g] * x;
            d = keepZ[g] * z;
            if (onX != null) {
                x += onX[g];
                z += onZ[g];
            }
            outX[g] = -(backXX[g] * x + backXZ[g] * z);
            outZ[g] = -(backXZ[g] * x + backZZ[g] * z);
            int from = GAINS * g;
            at -= STATE;
            a += gain[from] * x + gain[from + 4] * z;
            b += gain[from + 1] * x + gain[from + 5] * z;
            c += gain[from + 2] * x + gain[from + 6] * z;
            d += gain[from + 3] * x + gain[from + 7] * z;
            if (stop[0][g]) {
                a = b = 0.0;
            } else if (slide[0][g] != 0.0) {
                b = -a;
            }
            if (stop[1][g]) {
                c = d = 0.0;
            } else if (slide[1][g] != 0.0) {
                d = -c;
            }
            a += onState[at];
            b += onState[at + 1];
            c += onState[at + 2];
            d += onState[at + 3];
        }
        a = b = c = d = 0.0;
        for (int g = 0; g < n; g++) {
            if (stop[0][g]) {
                a = b = 0.0;
            } else if (slide[0][g] != 0.0) {
                a -= b;
                b = 0.0;
            }
            if (stop[1][g]) {
                c = d = 0.0;
            } else if (slide[1][g] != 0.0) {
                c -= d;
                d = 0.0;
            }
            int from = GAINS * g;
            double x = outX[g] + gain[from] * a + gain[from + 1] * b + gain[from + 2] * c + gain[from + 3] * d;
            double z = outZ[g] + gain[from + 4] * a + gain[from + 5] * b + gain[from + 6] * c + gain[from + 7] * d;
            outX[g] = x;
            outZ[g] = z;
            b = keepX[g] * b + x;
            a += share[0][g] * b;
            d = keepZ[g] * d + z;
            c += share[1][g] * d;
        }
    }

    double[][] pulls() {
        double[][] out = new double[2][n];
        double[][] onPlace = new double[2][n + 1];
        double[][] onSpeed = new double[2][n + 1];
        for (int k = 0; k < rows; k++) {
            (onMove[k] ? onSpeed : onPlace)[axis[k]][tick[k]] -= sign[k] * weight[k];
            if (lead[k] != 0.0) onSpeed[axis[k]][tick[k]] -= lead[k] * sign[k] * weight[k];
        }
        for (int a = 0; a < 2; a++) {
            double p = 0.0;
            double v = 0.0;
            for (int g = n - 1; g >= 0; g--) {
                p += onPlace[a][g + 1];
                v += onSpeed[a][g + 1];
                double both = share[a][g] * p + v;
                out[a][g] = both;
                v = (g == 0 ? 0.0 : keep[a][g]) * both;
                if (stop[a][g]) {
                    p = 0.0;
                    v = 0.0;
                } else if (slide[a][g] != 0.0) {
                    v = -p;
                }
            }
        }
        return out;
    }

    double[][] places() {
        return place;
    }

    double[][] moves() {
        return move;
    }
}
