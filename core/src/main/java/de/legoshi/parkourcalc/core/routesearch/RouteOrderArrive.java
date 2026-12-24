package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Arrays;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteOrderArrive {

    private static final int LONGEST = 30;
    private static final int TRIES = 150_000;
    private static final int QUICK_TRIES = 20_000;
    private static final double CLOSE = 0.3;
    private static final int STARTS = 3;
    private static final double SMALLEST = 0.02;
    private static final double WIDEST = 90.0;
    private static final double INSIDE = 1.0e-4;
    private static final int LOOKS = 255;
    private static final int SIDED = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D | FastMovement.SNEAK | FastMovement.SPRINT;
    private static final int ROUNDS = 40;
    private static final int LOSES = 4;
    private static final double STILL = 0.005;
    private static final double HOPELESS = -0.03;
    private static final double GAINS = 1.0e-5;
    private static final double LEAST_PART = 0.01;
    private static final double FAIR_PART = 0.2;
    private static final double[] RIMS = {1.0e-2, 3.0e-3, 1.0e-3, 2.0e-4, 2.0e-5};
    private static final double PARTS = 0.6;

    private final FastWorld[] worlds;
    private final FastPlayer[] states;
    private final int begins;
    final int[] keys;
    private final int cellX;
    private final int cellZ;
    private final BooleanSupplier over;
    private final FastPlayer[] at;
    private final FastPlayer[] next;
    private final Movement189 movement;
    float[] turned;
    boolean quick;
    private float[] yaws;
    private double miss;
    private int went;
    double first = Double.NaN;
    double left = Double.NaN;
    double solved = Double.NaN;
    double room = Double.NaN;

    RouteOrderArrive(IntFunction<FastWorld> given, FastPlayer[] states, int[] keys, float[] yaws, RouteOrderDives.Fall fall, FastPlayer ladder, BooleanSupplier over) {
        int from = fall.from;
        while (from > 0 && fall.from - from < LONGEST && !states[from - 1].onGround && (climbs(states[from - 1]) || !climbs(states[from]))) {
            from--;
        }
        this.begins = climbs(states[from]) ? from : Math.max(0, from - 1);
        this.worlds = new FastWorld[fall.caught - begins];
        for (int i = 0; i < worlds.length; i++) {
            worlds[i] = given.apply(begins + i);
        }
        this.states = states;
        this.keys = keys.clone();
        this.yaws = yaws.clone();
        this.over = over;
        this.cellX = (int) Math.floor(ladder.posX);
        this.cellZ = (int) Math.floor(ladder.posZ);
        this.at = new FastPlayer[worlds.length + 1];
        this.next = new FastPlayer[at.length];
        for (int i = 0; i < at.length; i++) {
            at[i] = states[begins + i].copy();
            next[i] = states[begins + i].copy();
        }
        this.movement = Movement189.on(worlds[0]);
        crosses(keys, yaws, fall.caught);
    }

    private static boolean climbs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    private void crosses(int[] given, float[] turned, int tick) {
        for (int way = 0; way < (RouteOrder.LEDGES ? 3 : 1); way++) {
            for (int t = begins; t < tick; t++) {
                boolean jumps = (keys[t] & FastMovement.JUMP) != 0 && states[t].onGround;
                if ((keys[t] & SIDED) == (FastMovement.W | FastMovement.SPRINT) && !jumps && way < 2 && (way == 0 || !states[t].onGround)) {
                    keys[t] |= FastMovement.A;
                    yaws[t] += 45.0F;
                }
            }
            miss = Double.POSITIVE_INFINITY;
            if (played(yaws, 0, tick)) {
                return;
            }
            System.arraycopy(given, 0, keys, 0, keys.length);
            yaws = turned.clone();
        }
    }

    float[] by(int tick) {
        float[] start = yaws.clone();
        for (int run = 0; run < (quick ? 1 : STARTS) && tick > begins && !over.getAsBoolean(); run++) {
            yaws = start.clone();
            miss = Double.POSITIVE_INFINITY;
            played(yaws, 0, tick);
            first = Double.isNaN(first) ? miss : first;
            solves(tick);
            solved = miss;
            if (miss > 0.0 && room < HOPELESS) {
                break;
            }
            if (!quick || miss < CLOSE) {
                climbs(new Random(run), tick);
            }
            left = miss;
            if (miss == 0.0) {
                return yaws.clone();
            }
        }
        yaws = start;
        return null;
    }

    double misses() {
        return miss;
    }

    FastPlayer reached(int tick) {
        return at[tick - begins].copy();
    }

    private void solves(int tick) {
        room = Double.NaN;
        boolean gains = true;
        for (int round = 0; round < ROUNDS && gains && miss > 0.0 && !over.getAsBoolean(); round++) {
            gains = false;
            for (int i = 0; i < RIMS.length && !gains && miss > 0.0; i++) {
                double least = i + 1 == RIMS.length ? LEAST_PART : FAIR_PART;
                double before = miss;
                nears(tick, RIMS[i], least, false);
                if (miss == before) {
                    nears(tick, RIMS[i], least, true);
                }
                gains = miss < before - GAINS;
            }
        }
    }

    private void nears(int tick, double rim, double least, boolean stops) {
        double was = miss;
        double[][] seen = steps(tick, rim, least, stops, null, true);
        for (int way = 0; way < 2 && !stops && miss == was; way++) {
            double[][] loses = seen;
            for (int round = 0; round < LOSES && loses != null && miss == was; round++) {
                double[][] now = steps(tick, rim, least, false, loses, way == 0);
                loses = way == 1 || now == null || Arrays.deepEquals(now, loses) ? null : now;
            }
        }
    }

    private double[][] steps(int tick, double rim, double least, boolean stops, double[][] loses, boolean keeps) {
        int length = tick - begins;
        double was = miss;
        float[] now = Arrays.copyOfRange(yaws, begins, tick);
        RouteOrderReach reach = new RouteOrderReach(worlds, at, Arrays.copyOfRange(keys, begins, tick), now, length, rim, stops, loses, keeps);
        float[] wish = reach.towards(cellX + INSIDE, cellX + 1.0 - INSIDE, cellZ + INSIDE, cellZ + 1.0 - INSIDE);
        room = Double.isNaN(room) ? reach.room : Math.max(room, reach.room);
        double[][] seen = null;
        for (double part = 1.0; part > least && miss == was; part *= PARTS) {
            float[] tried = yaws.clone();
            for (int t = 0; t < length; t++) {
                tried[begins + t] = now[t] + (float) (part * Math.IEEEremainder(wish[t] - now[t], 360.0));
            }
            boolean better = played(tried, 0, tick) && miss < was;
            yaws = better ? tried : yaws;
            seen = part == 1.0 && !better ? losses(length, loses) : seen;
        }
        return seen;
    }

    private double[][] losses(int length, double[][] before) {
        double[][] out = new double[2][length];
        boolean any = false;
        for (int t = 0; t < length; t++) {
            out[0][t] = t >= went ? 0.0 : lost(next[t].motionX, before == null ? 0.0 : before[0][t]);
            out[1][t] = t >= went ? 0.0 : lost(next[t].motionZ, before == null ? 0.0 : before[1][t]);
            any |= out[0][t] != 0.0 || out[1][t] != 0.0;
        }
        return any ? out : null;
    }

    private static double lost(double speed, double before) {
        return Math.abs(speed) < STILL ? speed : before == 0.0 ? 0.0 : Math.signum(speed) * STILL;
    }

    private void climbs(Random random, int tick) {
        int length = tick - begins;
        float[] tried = yaws.clone();
        double span = Math.log(WIDEST / SMALLEST);
        for (int i = 0; i < (quick ? QUICK_TRIES : TRIES) && miss > 0.0; i++) {
            if ((i & LOOKS) == 0 && over.getAsBoolean()) {
                return;
            }
            int a = random.nextInt(length);
            int b = random.nextInt(3) == 0 ? a + 1 : Math.min(length, a + 1 + random.nextInt(length));
            float turn = (float) (SMALLEST * Math.exp(span * random.nextDouble()) * (random.nextBoolean() ? 1.0 : -1.0));
            for (int t = a; t < b; t++) {
                tried[begins + t] = yaws[begins + t] + turn;
            }
            boolean better = played(tried, a, tick);
            float[] from = better ? tried : yaws;
            float[] to = better ? yaws : tried;
            System.arraycopy(from, begins + a, to, begins + a, b - a);
        }
    }

    private boolean played(float[] tried, int a, int tick) {
        int length = tick - begins;
        next[a].copyFrom(at[a]);
        for (int t = a; t < length; t++) {
            FastPlayer p = next[t + 1];
            p.copyFrom(next[t]);
            movement.world(worlds[t]);
            p.yaw = tried[begins + t];
            movement.tick(p, keys[begins + t]);
            went = t + 1;
            if (p.onGround != states[begins + t + 1].onGround) {
                return false;
            }
        }
        double now = miss(next[length], worlds[length - 1]);
        if (now > miss) {
            return false;
        }
        miss = now;
        for (int t = a + 1; t <= length; t++) {
            FastPlayer swap = at[t];
            at[t] = next[t];
            next[t] = swap;
        }
        return true;
    }

    private double miss(FastPlayer p, FastWorld world) {
        if (!world.at(cellX, (int) Math.floor(p.posY), cellZ).has(BlockKind.LADDER)) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = Math.max(0.0, Math.max(cellX + INSIDE - p.posX, p.posX - cellX - 1.0 + INSIDE));
        double dz = Math.max(0.0, Math.max(cellZ + INSIDE - p.posZ, p.posZ - cellZ - 1.0 + INSIDE));
        return Far.of(dx, dz);
    }
}
