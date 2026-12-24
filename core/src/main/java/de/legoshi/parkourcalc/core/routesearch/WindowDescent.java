package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.DoublePredicate;

final class WindowDescent {

    private static final double HELD_NEAR = Double.parseDouble(System.getProperty("pkc.route.heldNear", "0.05"));
    private static final double SOLVED = 2.0e-9;
    private static final double RADIANS = Math.PI / 180.0;
    private static final double SINE_CELL = 360.0 / 65536.0;
    private static final double POLISH_BELOW = 3.0e-4;
    private static final int POLISH_ROUNDS = 250;
    private static final double FINE = 1.0e-5;
    private static final double FINE_STEP = 5.0e-6;
    private static final int POLISH_STALL = 34;
    private static final int POLISH_CLIMBING = 60;
    private static final int EVOLVE_ROUNDS = 4000;
    private static final int EVOLVE_PATIENCE = 300;
    private static final double EVOLVE_GAIN = 0.8;
    private static final double[] EVOLVE_STEPS = {40, 10, 3, 1, 0.3, 0.05};
    private static final int REFUSED_REPLAYS = 3;
    private static final double INERTIA_EDGE = 0.0056;
    private static final double GATE_SPEED = 0.00525;
    private static final int GATE_ROUNDS = 4;
    private static final boolean RESTS = !"false".equals(System.getProperty("pkc.route.rests"));
    private static final double REST_BELOW = 0.02;
    private static final boolean ANSWERS = !"false".equals(System.getProperty("pkc.plan.answers"));
    private static final double ANSWER_BELOW = 0.01;
    private static final int MOST_ANSWERS = Integer.getInteger("pkc.plan.mostAnswers", 3);
    private static final double ANSWER_TURN = 0.5;
    private static final boolean WEAKER_LEAPS = !"false".equals(System.getProperty("pkc.plan.weakerLeaps"));
    private static final double AGAINST = 90.0;
    private static final double SLANTED_TURN = 27.5;
    private static final double EVOLVE_BELOW = 0.001;
    private static final double EVOLVE_CLIMBING = 0.01;
    private static final int ALONG_ROUNDS = 20;
    private static final int INTO_ROUNDS = 8;
    private static final int POLISH_AGAIN = 8;
    private static final double REST_NEAR = 0.04;
    private static final int MOST_RESTS = 3;
    private static final int RESTS_CLIMBING = 4;
    private static final int MOST_CROSSED = 6;
    private static final int PROBE_ROUNDS = 4;
    private static final double PROBE_FLOOR = 1.0e-3;
    private static final double PROBE_FIRST = 0.5;
    private static final double PROBE_GAIN = 0.3;
    private static final double GATE_GAIN = 0.5;
    private static final double GATE_CLIMBING = 0.97;
    private static final double FREED_BELOW = 3.0e-3;
    private static final double WALL_REACH = 0.4;
    private static final double INTO_REACH = 0.015;
    private static final double ALONG_REACH = 0.12;
    private static final double ALONG_CLIMBING = 0.2;
    private static final double STALL = 20.0;
    private static final double STALL_ABOVE = 0.01;
    private static final double BENT_SHARE = 0.3;
    private static final int MOST_STALLS = 2;
    private static final double SIDE_OPEN = 1.0e-3;
    private static final double DISK_WEIGHT = 6.0;
    private static final int RELAX_OUTER = 3;
    private static final boolean STAYS_CLOSE = !"false".equals(System.getProperty("pkc.route.staysClose"));
    private static final double STRAYS = 0.3;
    private static final int STRAY_ROUNDS = Integer.getInteger("pkc.route.strayRounds", 2);
    private static final int LEAN_OUTER = 2;
    private static final double RELAX_AGAIN = 0.01;
    private static final double RELAX_LOST = 0.2;
    private static final double RELAX_MISSED = 0.17;
    private static final double RELAX_ASKED = 0.25;
    private static final double RELAX_HOPELESS = 0.4;
    private static final int MORE = 3;
    private static final double RELAX_NEAR = 1.0e-3;
    private static final double RELAX_CLOSE = 0.1;
    private static final double RELAX_GAIN = 0.8;
    private static final double RELAX_FAR = 1.0e-2;
    private static final double RELAX_DONE = 1.0e-13;
    private static final double DEAD_END_SHARE = 0.02;
    private static final int SLOW_ROUNDS = 3;
    private static final double SLOW_SHARE = 0.8;
    private static final double SLOW_ABOVE = 3.0e-3;

    interface Replay {
        boolean lands(WindowRollout rollout);

        boolean gained();
    }

    final WindowRollout rollout;
    final WindowRows rows;
    final WindowMath math = new WindowMath();
    final WindowChain chain;
    private final WindowArc arc;
    boolean climbing;
    boolean intoWalls = !"false".equals(System.getProperty("pkc.route.intoWalls"));
    boolean hurried;
    WindowThrift thrift;
    boolean keeps;
    private final double[][] meant = new double[WindowRollout.MAX_TICKS + 1][2];
    DoublePredicate repeats = miss -> false;
    int longest = WindowRollout.MAX_TICKS;
    double worst;
    boolean impossible;
    double relaxedMiss;
    final double[] shares = new double[WindowRollout.MAX_TICKS + 1];
    private double[] relaxedCost = new double[0];
    private boolean solving;
    private boolean polished;
    private final Slopes slopes = new Slopes();
    private double[] right = new double[0];

    private final Replay replay;
    private final BooleanSupplier spent;

    WindowDescent(WindowRollout rollout, WindowRows rows, Replay replay, BooleanSupplier spent) {
        this.rollout = rollout;
        this.rows = rows;
        this.replay = replay;
        this.chain = new WindowChain(rollout, rows, math);
        this.arc = new WindowArc(rollout, math, chain);
        this.spent = spent;
    }

    boolean play(WindowPlan plan, double[] headings) {
        return !spent.getAsBoolean() && rollout.play(plan, headings);
    }

    boolean measure(WindowPlan plan, double[] headings) {
        if (!play(plan, headings)) {
            return false;
        }
        rows.collect(plan);
        return true;
    }

    boolean solve(WindowPlan plan, double[] headings, int rounds) {
        long before = rollout.ticks;
        solving = true;
        polished = false;
        boolean solved = descend(plan, headings, rounds) || !repeats.test(worst) && refine(plan, headings, rounds);
        solving = false;
        polished = false;
        if (thrift != null) {
            thrift.tried(rollout.ticks - before, solved);
        }
        return solved;
    }

    private boolean refine(WindowPlan plan, double[] headings, int rounds) {
        if (ANSWERS && worst > SOLVED && worst < ANSWER_BELOW && !impossible && pays(WindowThrift.ANSWER)) {
            long before = rollout.ticks;
            if (counted(WindowThrift.ANSWER, before, answered(plan, headings, rounds))) {
                return true;
            }
        }
        if (worst < (climbing ? EVOLVE_CLIMBING : EVOLVE_BELOW) && !impossible && pays(WindowThrift.EVOLVE)) {
            long before = rollout.ticks;
            if (counted(WindowThrift.EVOLVE, before, evolve(plan, headings))) {
                return true;
            }
        }
        if (RESTS && worst < REST_BELOW && !impossible && pays(WindowThrift.REST)) {
            long before = rollout.ticks;
            if (counted(WindowThrift.REST, before, restAt(plan, headings, rounds))) {
                return true;
            }
        }
        if (worst < (climbing ? 0.02 : 0.005) && (climbing || worst > POLISH_BELOW || worst <= SOLVED) && !impossible && pays(WindowThrift.CROSS)) {
            long before = rollout.ticks;
            if (counted(WindowThrift.CROSS, before, crossInertia(plan, headings, rounds))) {
                return true;
            }
        }
        if (worst >= WALL_REACH) {
            return false;
        }
        boolean near = worst < INTO_REACH;
        if (worst < (climbing ? ALONG_CLIMBING : ALONG_REACH) && pays(WindowThrift.WALLS)) {
            long before = rollout.ticks;
            if (counted(WindowThrift.WALLS, before, descendAlongWalls(plan, headings, climbing ? rounds : Math.min(ALONG_ROUNDS, rounds)))) {
                return true;
            }
        }
        long before = rollout.ticks;
        return intoWalls && worst < (climbing ? HELD_NEAR : INTO_REACH) && (climbing || near || worst > SOLVED) && pays(WindowThrift.INTO)
                && counted(WindowThrift.INTO, before, descendIntoWalls(plan, headings, climbing ? rounds : Math.min(INTO_ROUNDS, rounds)));
    }

    private boolean pays(int stage) {
        return thrift == null || thrift.pays(stage);
    }

    private boolean counted(int stage, long before, boolean hit) {
        return thrift == null ? hit : thrift.spent(stage, rollout.ticks - before, hit);
    }

    void against(WindowSides.Side side) {
        rollout.stop = side;
        rows.sides.passed = side;
    }

    boolean stopped(WindowPlan plan, double[] headings, int rounds, WindowSides.Side side) {
        rollout.stop = side;
        try {
            return descend(plan, headings, rounds);
        } finally {
            rollout.stop = null;
        }
    }

    private boolean descendIntoWalls(WindowPlan plan, double[] headings, int rounds) {
        if (!measure(plan, headings)) {
            return false;
        }
        double before = worst;
        boolean ruledOut = impossible;
        for (WindowSides.Side side : rows.sides.touched(rows, plan)) {
            double[] through = headings.clone();
            rows.sides.passed = side;
            try {
                if (descend(plan, through, rounds) || !impossible && worst < SIDE_OPEN && stopped(plan, through, rounds, side)) {
                    before = 0.0;
                    System.arraycopy(through, 0, headings, 0, headings.length);
                    return true;
                }
            } finally {
                rows.sides.passed = null;
                worst = before;
                impossible = ruledOut;
            }
        }
        return false;
    }

    boolean solveAlongWalls(WindowPlan plan, double[] headings, int rounds) {
        rollout.realWalls = true;
        try {
            return descend(plan, headings, rounds);
        } finally {
            rollout.realWalls = false;
        }
    }

    private boolean descendAlongWalls(WindowPlan plan, double[] headings, int rounds) {
        double before = worst;
        boolean ruledOut = impossible;
        rollout.realWalls = true;
        try {
            if (descend(plan, headings.clone(), rounds)) {
                return true;
            }
        } finally {
            rollout.realWalls = false;
        }
        worst = Math.min(before, worst);
        impossible = ruledOut;
        return false;
    }

    boolean descend(WindowPlan plan, double[] headings, int rounds) {
        impossible = false;
        worst = Double.MAX_VALUE;
        if (!measure(plan, headings)) {
            return false;
        }
        double cost = rows.cost();
        double damping = 1.0e-4;
        double[] best = headings.clone();
        double[] next = headings.clone();
        int stalls = 0;
        boolean retried = false;
        rollout.ignoreInertia = false;
        double[] costs = new double[rounds];
        for (int round = 0; round < rounds; round++) {
            costs[round] = cost;
            if (hurried && round >= SLOW_ROUNDS && cost > SLOW_ABOVE && cost > SLOW_SHARE * costs[round - SLOW_ROUNDS]) {
                break;
            }
            if ((rollout.realWalls || rows.sides.passed != null) && round > 0) {
                double e = Math.sqrt(cost);
                if (e > STALL_ABOVE && e > STALL * (Math.sqrt(costs[round - 1]) - e)) {
                    break;
                }
            }
            int n = rollout.length;
            if (rows.worst() <= SOLVED) {
                if (replay.lands(rollout)) {
                    worst = 0.0;
                    return true;
                }
                if (cost == 0.0) {
                    System.arraycopy(best, 0, headings, 0, headings.length);
                    worst = 0.0;
                    return false;
                }
            }
            rollout.chain(rows.gates, chain);
            boolean bent = solving && !climbing && round > 0 && cost > BENT_SHARE * costs[round - 1];
            chain.load();
            if (!rollout.realWalls && !climbing && chain.ruledOut(rows.margin)) {
                impossible = true;
                break;
            }
            boolean gained = false;
            for (int attempt = 0; attempt < 8 && !gained; attempt++) {
                turn(best, bent ? arc.step(damping) : chain.step(damping), n, climbing ? 0.3 : 0.7, next);
                if (play(plan, next) && (rollout.length == n || climbing && rollout.length <= longest)) {
                    double now = rows.collectUnder(plan, cost * (1.0 - 1.0e-6));
                    if (now < cost * (1.0 - 1.0e-6)) {
                        gained = true;
                        retried = false;
                        if (now > cost * 0.98) {
                            stalls++;
                            rollout.ignoreInertia = climbing && !rollout.ignoreInertia;
                        } else {
                            stalls = 0;
                        }
                        cost = now;
                        double[] left = best;
                        best = next;
                        next = left;
                        damping = Math.max(1.0e-9, damping * 0.2);
                        break;
                    }
                }
                damping *= 6.0;
            }
            if (climbing && !gained && !retried && cost < 1.0e-2) {
                retried = true;
                rollout.ignoreInertia = !rollout.ignoreInertia;
                damping = 1.0e-4;
                if (!measure(plan, best)) {
                    return false;
                }
                continue;
            }
            if (!gained || stalls > (climbing ? 40 : MOST_STALLS)) {
                if (!measure(plan, best)) {
                    return false;
                }
                break;
            }
        }
        System.arraycopy(best, 0, headings, 0, headings.length);
        worst = rows.worst();
        if (impossible) {
            return false;
        }
        if (worst <= SOLVED && replay.lands(rollout)) {
            return true;
        }
        return worst < POLISH_BELOW && polish(plan, headings);
    }

    private static void turn(double[] headings, double[] step, int n, double cap, double[] out) {
        double most = 0.0;
        for (int j = 0; j < n; j++) {
            most = Math.max(most, Math.abs(step[j]));
        }
        double scale = most > cap ? cap / most : 1.0;
        System.arraycopy(headings, 0, out, 0, headings.length);
        for (int j = 0; j < n; j++) {
            out[j] += scale * step[j] / RADIANS;
        }
    }

    private boolean polish(WindowPlan plan, double[] headings) {
        double margin = rows.margin;
        rows.margin = 0.0;
        try {
            double[] best = headings.clone();
            if (!measure(plan, best)) {
                return false;
            }
            double[] next = new double[best.length];
            double cost = rows.cost();
            int n = rollout.length;
            Random random = new Random(7L);
            int since = 0;
            int refused = 0;
            boolean asked = worst <= SOLVED;
            int stall = climbing ? POLISH_CLIMBING : polished ? POLISH_AGAIN : POLISH_STALL;
            polished = solving;
            slopes.take(n);
            for (int round = 0; round < POLISH_ROUNDS; round++) {
                if (slopes.miss <= SOLVED && !asked) {
                    if (replay.lands(rollout)) {
                        System.arraycopy(best, 0, headings, 0, headings.length);
                        worst = 0.0;
                        return true;
                    }
                    if (++refused >= REFUSED_REPLAYS) {
                        return false;
                    }
                    asked = true;
                }
                if (cost == 0.0) {
                    return false;
                }
                System.arraycopy(best, 0, next, 0, best.length);
                if (round % 3 != 2) {
                    newton(next, n, random);
                } else {
                    jitter(next, n, random);
                }
                if (play(plan, next) && rollout.length == n) {
                    double now = rows.collectUnder(plan, cost);
                    if (now <= cost) {
                        since = now < cost ? 0 : since;
                        cost = now;
                        double[] was = best;
                        best = next;
                        next = was;
                        slopes.take(n);
                        worst = Math.min(worst, slopes.miss);
                        asked = false;
                        continue;
                    }
                }
                if (++since > stall) {
                    return false;
                }
            }
            return false;
        } finally {
            rows.margin = margin;
        }
    }

    private static void jitter(double[] out, int n, Random random) {
        int moves = 1 + random.nextInt(3);
        for (int i = 0; i < moves; i++) {
            out[random.nextInt(n)] += (random.nextInt(9) - 4) * SINE_CELL * (random.nextInt(3) == 0 ? 20.0 : 1.0);
        }
    }

    private void newton(double[] out, int n, Random random) {
        double miss = slopes.miss;
        double[] leverage = slopes.leverage;
        double[][] hessian = math.square(n);
        right = right.length == n ? right : new double[n];
        Arrays.fill(right, 0.0);
        double keep = random.nextDouble() * 3.0;
        double beyond = 1.0e-7 + (miss < FINE ? random.nextDouble() * FINE_STEP : 0.0);
        for (int k = 0; k < slopes.count; k++) {
            double[] row = slopes.row[k];
            int t = slopes.tick[k];
            double v = slopes.value[k] + beyond;
            for (int j = 0; j < t; j++) {
                right[j] -= row[j] * v;
                for (int m = 0; m <= j; m++) {
                    hessian[j][m] += row[j] * row[m];
                }
            }
        }
        for (int j = 0; j < n; j++) {
            if (leverage[j] * 9.6e-5 > miss * keep + 1.0e-9 || random.nextInt(4) == 0) {
                right[j] = 0.0;
                for (int m = 0; m < n; m++) {
                    if (m <= j) {
                        hessian[j][m] = 0.0;
                    } else {
                        hessian[m][j] = 0.0;
                    }
                }
            }
        }
        double[] step = math.cholesky(hessian, right, 1.0e-7);
        for (int j = 0; j < n; j++) {
            out[j] += Math.max(-3.0, Math.min(3.0, step[j] / RADIANS));
        }
    }

    private final class Slopes {
        double miss;
        int count;
        double[] leverage = new double[0];
        double[][] row = new double[0][];
        double[] value = new double[0];
        int[] tick = new int[0];

        void take(int n) {
            miss = rows.worst();
            count = 0;
            leverage = leverage.length == n ? leverage : new double[n];
            Arrays.fill(leverage, 0.0);
            rollout.linearise(rows.gates);
            for (int k = 0; k < rows.count; k++) {
                if (rows.value[k] > 0.0) {
                    add(k, n);
                }
            }
        }

        private void add(int k, int n) {
            if (count == row.length) {
                row = Arrays.copyOf(row, 2 * count + 8);
                value = Arrays.copyOf(value, row.length);
                tick = Arrays.copyOf(tick, row.length);
            }
            if (row[count] == null || row[count].length < n) {
                row[count] = new double[n];
            }
            double[] out = row[count];
            tick[count] = rows.tick[k];
            value[count] = rows.value[k];
            for (int j = 0; j < rows.tick[k]; j++) {
                out[j] = rows.turnGain(k, j);
                leverage[j] = Math.max(leverage[j], Math.abs(out[j]));
            }
            count++;
        }
    }

    private boolean answered(WindowPlan plan, double[] headings, int rounds) {
        double reached = worst;
        boolean ruledOut = impossible;
        double[] from = headings.clone();
        byte[] eased = rollout.eased.clone();
        for (int answer = 0; answer < MOST_ANSWERS; answer++) {
            if (!measure(plan, from)) {
                break;
            }
            rollout.chain(rows.gates, chain);
            chain.load();
            int tick = chain.answer(ANSWER_TURN);
            if (tick < 0) {
                break;
            }
            double[] next = from.clone();
            if (!WEAKER_LEAPS || (rollout.keys[tick] & FastMovement.JUMP) == 0 || Math.abs(chain.answered) < AGAINST) {
                next[tick] += chain.answered;
            } else if (!weaker(next, tick)) {
                break;
            }
            if (descend(plan, next, rounds)) {
                System.arraycopy(next, 0, headings, 0, headings.length);
                return true;
            }
            if (impossible || worst >= reached) {
                break;
            }
            reached = worst;
            from = next;
            eased = rollout.eased.clone();
        }
        worst = reached;
        impossible = ruledOut;
        System.arraycopy(eased, 0, rollout.eased, 0, eased.length);
        System.arraycopy(from, 0, headings, 0, headings.length);
        return false;
    }

    private boolean weaker(double[] headings, int tick) {
        byte how = rollout.eased[tick];
        if (how != 0 && how != WindowRollout.SLANTED) {
            return false;
        }
        rollout.eased[tick] = how == 0 ? WindowRollout.SLANTED : WindowRollout.SIDEWAYS;
        headings[tick] += how == 0 ? -SLANTED_TURN : SLANTED_TURN;
        return true;
    }

    private boolean evolve(WindowPlan plan, double[] headings) {
        if (!measure(plan, headings)) {
            return false;
        }
        Random random = new Random(7L);
        int n = rollout.length;
        double first = rows.cost();
        double cost = first;
        double[] best = headings.clone();
        double[] next = headings.clone();
        int refused = 0;
        double mark = first;
        int marked = 0;
        int patience = climbing ? EVOLVE_ROUNDS : EVOLVE_PATIENCE;
        for (int round = 0; round - marked <= patience && round < EVOLVE_ROUNDS && !spent.getAsBoolean(); round++) {
            System.arraycopy(best, 0, next, 0, next.length);
            double size = EVOLVE_STEPS[random.nextInt(EVOLVE_STEPS.length)];
            int moves = 1 + random.nextInt(3);
            int at = random.nextInt(n);
            for (int j = 0; j < moves; j++) {
                int t = j == 0 ? at : random.nextInt(3) > 0 ? Math.max(0, Math.min(n - 1, at + random.nextInt(7) - 3))
                        : random.nextInt(n);
                next[t] += random.nextGaussian() * size;
            }
            if (!play(plan, next) || rollout.length != n) {
                continue;
            }
            double now = rows.collectUnder(plan, cost);
            if (now > cost) {
                continue;
            }
            if (now < EVOLVE_GAIN * mark) {
                mark = now;
                marked = round;
            }
            cost = now;
            double[] left = best;
            best = next;
            next = left;
            if (rows.worst() <= SOLVED) {
                if (replay.lands(rollout)) {
                    System.arraycopy(best, 0, headings, 0, headings.length);
                    worst = 0.0;
                    return true;
                }
                if (++refused >= REFUSED_REPLAYS) {
                    break;
                }
            }
        }
        if (cost < first && measure(plan, best)) {
            System.arraycopy(best, 0, headings, 0, headings.length);
            worst = rows.worst();
        }
        return false;
    }

    private boolean restAt(WindowPlan plan, double[] headings, int rounds) {
        double reached = worst;
        boolean ruledOut = impossible;
        if (!play(plan, headings)) {
            return false;
        }
        for (WindowRows.Gate gate : turningTicks()) {
            double[] next = headings.clone();
            push(plan, next, gate);
            rows.gates.add(gate);
            boolean landed;
            try {
                landed = probe(plan, next, rounds, reached);
            } finally {
                rows.gates.clear();
            }
            if (landed) {
                return true;
            }
        }
        worst = reached;
        impossible = ruledOut;
        return false;
    }

    private boolean probe(WindowPlan plan, double[] headings, int rounds, double from) {
        if (climbing) {
            return descend(plan, headings, rounds);
        }
        double most = Math.max(PROBE_FIRST * from, PROBE_FLOOR);
        for (int round = 0; round < rounds; round += PROBE_ROUNDS) {
            if (descend(plan, headings, Math.min(PROBE_ROUNDS, rounds - round))) {
                return true;
            }
            if (impossible || worst < FINE || worst > most) {
                return false;
            }
            most = PROBE_GAIN * worst;
        }
        return false;
    }

    private double speed(WindowRows.Gate gate) {
        FastPlayer player = rollout.states[gate.tick];
        return Math.abs(gate.alongX ? player.motionX : player.motionZ);
    }

    private List<WindowRows.Gate> turningTicks() {
        List<WindowRows.Gate> out = new ArrayList<WindowRows.Gate>();
        for (int t = 1; t < rollout.length; t++) {
            for (int axis = 0; axis < 2; axis++) {
                double v = Math.abs(axis == 0 ? rollout.states[t].motionX : rollout.states[t].motionZ);
                if (v >= WindowRows.REST_SPEED && v < REST_NEAR) {
                    out.add(new WindowRows.Gate(t, axis == 0, 0));
                }
            }
        }
        out.sort(Comparator.comparingDouble(this::speed));
        return out.subList(0, Math.min(climbing ? RESTS_CLIMBING : MOST_RESTS, out.size()));
    }

    private boolean crossInertia(WindowPlan plan, double[] headings, int rounds) {
        double reached = worst;
        List<WindowRows.Gate> held = new ArrayList<WindowRows.Gate>();
        for (int round = 0; round < GATE_ROUNDS; round++) {
            if (!measure(plan, headings)) {
                break;
            }
            double best = round == 0 ? Double.MAX_VALUE : climbing ? GATE_CLIMBING * reached : reached;
            double[] bestHeadings = null;
            WindowRows.Gate bestGate = null;
            for (WindowRows.Gate gate : slowTicks(held)) {
                double[] next = headings.clone();
                double miss;
                rows.gates.addAll(held);
                rows.gates.add(gate);
                push(plan, next, gate);
                boolean landed;
                try {
                    landed = probe(plan, next, rounds, reached);
                    miss = worst;
                } finally {
                    rows.gates.clear();
                }
                if (!landed && miss < FREED_BELOW) {
                    landed = descend(plan, next.clone(), climbing ? rounds : 1);
                }
                if (landed) {
                    worst = 0.0;
                    return true;
                }
                if (miss < best) {
                    best = miss;
                    bestHeadings = next;
                    bestGate = gate;
                }
            }
            if (bestHeadings == null || !climbing && (best > GATE_GAIN * reached || best < POLISH_BELOW)) {
                break;
            }
            held.add(bestGate);
            System.arraycopy(bestHeadings, 0, headings, 0, headings.length);
            reached = best;
        }
        worst = reached;
        impossible = false;
        return false;
    }

    private List<WindowRows.Gate> slowTicks(List<WindowRows.Gate> held) {
        List<WindowRows.Gate> out = new ArrayList<WindowRows.Gate>();
        for (int t = rollout.length - 1; t >= 1; t--) {
            for (int axis = 0; axis < 2; axis++) {
                double v = axis == 0 ? rollout.states[t].motionX : rollout.states[t].motionZ;
                WindowRows.Gate along = new WindowRows.Gate(t, axis == 0, v > 0.0 ? 1 : -1);
                boolean known = v == 0.0 || Math.abs(v) >= INERTIA_EDGE;
                for (WindowRows.Gate g : held) {
                    known |= g.sameAxis(along);
                }
                if (!known) {
                    out.add(along);
                    out.add(new WindowRows.Gate(t, axis == 0, -along.sign));
                }
            }
        }
        if (climbing || rows.worst() <= SOLVED) {
            return out;
        }
        return out.subList(0, Math.min(2 * MOST_CROSSED, out.size()));
    }

    private void push(WindowPlan plan, double[] headings, WindowRows.Gate gate) {
        int turned = gate.tick - 1;
        double before = headings[turned];
        rollout.begin(plan);
        for (int t = 0; t < turned; t++) {
            if (!rollout.step(plan, headings[t])) {
                return;
            }
        }
        WindowRollout.Mark mark = rollout.mark();
        for (int i = 0; i <= 60; i++) {
            double heading = before + (i + 1) / 2 * 2 * (i % 2 == 0 ? 1.0 : -1.0);
            rollout.resume(mark);
            if (rollout.step(plan, heading)) {
                double v = gate.alongX ? rollout.player().motionX : rollout.player().motionZ;
                if (gate.sign == 0 ? Math.abs(v) < WindowRows.REST_SPEED : v * gate.sign > GATE_SPEED) {
                    headings[turned] = heading;
                    if (play(plan, headings) && gate.tick < rollout.length) {
                        return;
                    }
                }
            }
        }
        headings[turned] = before;
    }

    PlanRelax quick;

    double[] relaxQuickly(WindowPlan plan, double[] headings, double[][] trail) {
        double[] first = relaxOnce(plan, headings, trail);
        return first == null ? null : relaxFurther(plan, headings, trail, first, relaxedMiss);
    }

    double[] relaxFurther(WindowPlan plan, double[] headings, double[][] trail, double[] first, double firstMiss) {
        double[] best = relaxTwice(plan, headings, trail, first, firstMiss);
        double miss = relaxedMiss;
        for (int more = 0; more < MORE && best != null && miss > RELAX_NEAR && miss < RELAX_CLOSE; more++) {
            quick.hurry(true);
            double[] next = relaxOnce(plan, best, null);
            quick.hurry(false);
            if (next == null || relaxedMiss > RELAX_GAIN * miss) {
                break;
            }
            miss = relaxedMiss;
            best = next;
        }
        relaxedMiss = miss;
        return best;
    }

    double[] relaxRoughly(WindowPlan plan, double[] headings) {
        quick.hurry(true);
        double[] out = relaxOnce(plan, headings, null);
        quick.hurry(false);
        return out;
    }

    private double[] relaxTwice(WindowPlan plan, double[] headings, double[][] trail, double[] first, double miss) {
        relaxedMiss = miss;
        if (miss <= RELAX_AGAIN || (trail == null ? miss > RELAX_LOST : missesForSure(miss))) {
            return first;
        }
        quick.hurry(true);
        double[] second = relaxOnce(plan, headings, trail);
        quick.hurry(false);
        if (second != null && relaxedMiss < miss) {
            return second;
        }
        relaxedMiss = miss;
        return first;
    }

    private boolean slipped;

    boolean mayPass(double miss) {
        return !missesForSure(miss);
    }

    private boolean missesForSure(double miss) {
        return !slipped && (miss > RELAX_MISSED && miss < RELAX_ASKED || miss > RELAX_HOPELESS);
    }

    private boolean strays() {
        for (int t = 1; t <= rollout.length; t++) {
            if (Math.abs(rollout.states[t].posX - meant[t][0]) > STRAYS || Math.abs(rollout.states[t].posZ - meant[t][1]) > STRAYS) {
                return true;
            }
        }
        return false;
    }

    private final PlanOdds close = new PlanOdds();

    private double settleClose(WindowPlan plan) {
        quick.take(rollout);
        quick.afresh();
        for (int t = 1; t <= rollout.length; t++) {
            rollout.states[t].posX = meant[t][0];
            rollout.states[t].posZ = meant[t][1];
        }
        double[] stages = quick.stages();
        quick.stayFirm();
        double cost = quick.settle(plan, rows, rollout, rollout.length, Double.MAX_VALUE);
        quick.stages(stages);
        rows.until = Integer.MAX_VALUE;
        return cost;
    }

    double[] relaxFirmly(WindowPlan plan, double[] headings, double[][] trail) {
        quick.stayFirm();
        double[] out = relaxOnce(plan, headings, trail);
        quick.hurry(false);
        return out;
    }

    double[] relaxOnce(WindowPlan plan, double[] headings, double[][] trail) {
        double[] kept = null;
        double[] now = headings;
        slipped = false;
        int longer = 0;
        for (int outer = 0; outer < RELAX_OUTER + longer; outer++) {
            if (!play(plan, now)) {
                return kept;
            }
            boolean follows = trail != null && outer == 0 && trail.length > rollout.length;
            boolean strays = keeps && outer > 0 && strays();
            longer += strays && longer < STRAY_ROUNDS ? 1 : 0;
            rollout.ignoreInertia = follows;
            quick.take(rollout);
            rollout.ignoreInertia = false;
            if (follows || strays) {
                quick.along(follows ? trail : meant, rollout);
                for (int t = 1; follows && quick.firm() && t <= rollout.length; t++) {
                    rollout.states[t].posX = trail[t][0];
                    rollout.states[t].posZ = trail[t][1];
                }
            }
            if (quick.sameChain() && outer > 0) {
                break;
            }
            quick.afresh();
            quick.mayGiveUp(outer == 0, trail != null);
            rows.sides.relaxed = true;
            double cost = quick.settle(plan, rows, rollout, rollout.length, Double.MAX_VALUE);
            rows.sides.relaxed = false;
            rows.until = Integer.MAX_VALUE;
            if (STAYS_CLOSE && !climbing && outer > 0 && !strays && cost > RELAX_FAR && close.worth(1.0) && play(plan, now)) {
                cost = settleClose(plan);
                close.tell(1.0, cost <= RELAX_FAR);
            }
            relaxedMiss = Math.sqrt(cost);
            now = quick.headings(headings);
            kept = now;
            for (int t = 0; t <= rollout.length; t++) {
                meant[t][0] = quick.placeX[t];
                meant[t][1] = quick.placeZ[t];
            }
            for (int j = 0; j < rollout.length; j++) {
                shares[j] = Math.min(1.0, Far.of(quick.thrustX[j], quick.thrustZ[j]) / Math.max(1.0e-9, quick.radius[j]));
            }
            if (cost > RELAX_FAR) {
                slipped = outer > 0;
                break;
            }
        }
        return kept;
    }

    double[] lean(WindowPlan plan, double[] headings, double x, double z) {
        double[] now = headings;
        for (int outer = 0; outer < LEAN_OUTER; outer++) {
            if (!play(plan, now)) {
                return null;
            }
            quick.take(rollout);
            quick.afresh();
            quick.lean(plan, rows, rollout, x, z);
            now = quick.headings(headings);
        }
        return now;
    }

    private int deadEndQuickly(WindowPlan plan, double[] headings, double most, int before) {
        if (relaxedMiss <= most || !play(plan, headings)) {
            return WindowRollout.NONE;
        }
        int last = Math.min(rollout.length, before) - 1;
        if (last < 1) {
            return WindowRollout.NONE;
        }
        quick.take(rollout);
        int open = 0;
        int dead = last + 1;
        while (dead - open > 1) {
            int t = dead > last ? last : (open + dead) >>> 1;
            quick.afresh();
            rollout.places(quick);
            boolean refused = quick.settle(plan, rows, rollout, t, most * most) > most * most;
            if (!refused && t == last) {
                break;
            }
            open = refused ? open : t;
            dead = refused ? t : dead;
        }
        rows.until = Integer.MAX_VALUE;
        return dead > last ? WindowRollout.NONE : dead;
    }

    double[] relax(WindowPlan plan, double[] headings, int rounds) {
        if (quick != null) {
            return relaxQuickly(plan, headings, null);
        }
        double[] kept = null;
        double[] now = headings.clone();
        for (int outer = 0; outer < RELAX_OUTER; outer++) {
            if (!play(plan, now)) {
                return kept;
            }
            rollout.linearise(rows.gates);
            Relaxation relaxation = new Relaxation(plan, rollout.length);
            relaxation.run(rounds);
            rows.until = Integer.MAX_VALUE;
            relaxedCost = new double[rollout.length + 1];
            for (int k = 0; k < rows.count; k++) {
                relaxedCost[rows.tick[k]] += rows.value[k] > 0.0 ? rows.value[k] * rows.value[k] : 0.0;
            }
            relaxedMiss = Math.sqrt(relaxation.cost);
            now = relaxation.headings(now);
            kept = now;
            if (relaxation.cost > RELAX_FAR || relaxation.cost < RELAX_DONE) {
                break;
            }
        }
        return kept;
    }

    int deadEnd(WindowPlan plan, double[] headings, int rounds, double most, int before) {
        if (quick != null) {
            return deadEndQuickly(plan, headings, most, before);
        }
        double[] later = relaxedCost;
        double whole = relaxedMiss * relaxedMiss;
        double sum = 0.0;
        int found = WindowRollout.NONE;
        for (int t = 1; t < Math.min(later.length - 1, before) && found < 0; t++) {
            sum += later[t];
            if (sum < most * most || later[t] < DEAD_END_SHARE * whole) {
                continue;
            }
            if (!play(plan, headings)) {
                break;
            }
            rollout.linearise(rows.gates);
            Relaxation opening = new Relaxation(plan, t);
            opening.run(rounds);
            if (opening.cost > most * most) {
                found = t;
            }
        }
        rows.until = Integer.MAX_VALUE;
        return found;
    }

    private final class Relaxation {
        final WindowPlan plan;
        final int n;
        final double[] radius;
        final double[] fromX;
        final double[] fromZ;
        final double[] placeX;
        final double[] placeZ;
        double[] thrustX;
        double[] thrustZ;
        double cost;

        Relaxation(WindowPlan plan, int ticks) {
            this.plan = plan;
            n = ticks;
            rows.until = ticks;
            radius = new double[n];
            fromX = Arrays.copyOf(rollout.thrustX, n);
            fromZ = Arrays.copyOf(rollout.thrustZ, n);
            placeX = new double[n + 1];
            placeZ = new double[n + 1];
            thrustX = fromX.clone();
            thrustZ = fromZ.clone();
            for (int t = 0; t <= n; t++) {
                placeX[t] = rollout.states[t].posX;
                placeZ[t] = rollout.states[t].posZ;
            }
            for (int j = 0; j < n; j++) {
                radius[j] = Far.of(fromX[j], fromZ[j]);
            }
        }

        void run(int rounds) {
            cost = evaluate(thrustX, thrustZ);
            double damping = 1.0e-3;
            for (int round = 0; round < rounds && cost > RELAX_DONE && !spent.getAsBoolean(); round++) {
                int size = rows.count + n;
                double[] values = Arrays.copyOf(rows.value, size);
                double[][] matrix = new double[size][2 * n];
                for (int k = 0; k < rows.count; k++) {
                    for (int j = 0; j < rows.tick[k]; j++) {
                        matrix[k][2 * j] = rows.gainX(k, j);
                        matrix[k][2 * j + 1] = rows.gainZ(k, j);
                    }
                }
                for (int j = 0; j < n; j++) {
                    double length = Math.max(1.0e-9, Far.of(thrustX[j], thrustZ[j]));
                    double[] row = matrix[rows.count + j];
                    row[2 * j] = thrustX[j] / length * DISK_WEIGHT;
                    row[2 * j + 1] = thrustZ[j] / length * DISK_WEIGHT;
                    values[rows.count + j] = (length - radius[j]) * DISK_WEIGHT;
                }
                WindowMath.Rows prepared = math.rows(matrix, size, 2 * n);
                boolean gained = false;
                for (int attempt = 0; attempt < 6 && !gained; attempt++) {
                    double[] step = math.hingeStep(prepared, values, damping);
                    double[] nextX = thrustX.clone();
                    double[] nextZ = thrustZ.clone();
                    for (int j = 0; j < n; j++) {
                        nextX[j] += step[2 * j];
                        nextZ[j] += step[2 * j + 1];
                    }
                    double now = evaluate(nextX, nextZ);
                    if (now < cost * (1.0 - 1.0e-4)) {
                        cost = now;
                        thrustX = nextX;
                        thrustZ = nextZ;
                        damping = Math.max(1.0e-8, damping * 0.2);
                        gained = true;
                    } else {
                        damping *= 8.0;
                    }
                }
                if (!gained) {
                    break;
                }
            }
        }

        double evaluate(double[] x, double[] z) {
            for (int t = 1; t <= n; t++) {
                double px = placeX[t];
                double pz = placeZ[t];
                for (int j = 0; j < t; j++) {
                    px += rollout.gainX[t][j] * (x[j] - fromX[j]);
                    pz += rollout.gainZ[t][j] * (z[j] - fromZ[j]);
                }
                rollout.states[t].posX = px;
                rollout.states[t].posZ = pz;
            }
            rows.collect(plan);
            double sum = rows.cost();
            for (int j = 0; j < n; j++) {
                double over = (Far.of(x[j], z[j]) - radius[j]) * DISK_WEIGHT;
                if (over > 0.0) {
                    sum += over * over;
                }
            }
            return sum;
        }

        double[] headings(double[] base) {
            double[] out = base.clone();
            int side = 1;
            for (int j = 0; j < n; j++) {
                double share = Math.min(1.0, Far.of(thrustX[j], thrustZ[j]) / radius[j]);
                shares[j] = share;
                double heading = Angles.deg(Math.atan2(-thrustX[j], thrustZ[j]));
                if (share < 0.995) {
                    heading += side * Angles.deg(Math.acos(share));
                    side = -side;
                }
                out[j] = heading;
            }
            return out;
        }
    }
}
