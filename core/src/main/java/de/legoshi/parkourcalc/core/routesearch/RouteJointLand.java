package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

final class RouteJointLand {

    private static final double FULL = 0.995;
    private static final boolean SPRINTS_ON = !"false".equals(System.getProperty("pkc.route.jointSprintsOn"));
    private static final double HOPELESS = Double.parseDouble(System.getProperty("pkc.route.jointHopeless", "1.0e-6"));
    private static final int ROUNDS = 160;
    private static final double REST = 0.7;
    private static final int REFINES = 14;
    private static final boolean SCALED = !"false".equals(System.getProperty("pkc.route.jointScaled"));
    private final double broken;
    private final double fine;
    private static final double[] RIM_TRIES = {0.0, 0.002, -0.002, 0.01, -0.01, 0.05, -0.05};
    private static final double[] INNER_TRIES = {1.0, -1.0, 0.0, 0.5, -0.5};
    private static final int AHEAD_PASSES = 3;
    private static final double CLEAN = 1.0e-13;
    private static final double WIDEST = 0.6;
    private static final int NEAR = Integer.getInteger("pkc.route.jointNear", 40);
    private static final int SPREAD_EACH = 8;
    private static final boolean RESUMES = !"false".equals(System.getProperty("pkc.route.jointResumes"));
    private static final boolean KEEPS = !"false".equals(System.getProperty("pkc.route.jointKeeps"));
    static final boolean SLIMS = !"false".equals(System.getProperty("pkc.route.jointSlims"));
    static final double SLIM_FROM = 0.9;
    private static final int LEAST_RESUME = 16;
    private static final boolean TRACE = Boolean.getBoolean("pkc.joint.trace");

    private final RouteJointPlan plan;
    private final RouteJointChain c;
    private final int n;
    final float[] yaws;
    final int[] keys;
    private final double[] bestX;
    private final double[] bestZ;
    private final boolean[] idle;
    private final boolean[] strolls;
    private final boolean[] slims;
    private final double[] heading;
    private final double[] was;
    private final double[] oldX;
    private final double[] oldZ;
    private final double[] oldMoveX;
    private final double[] oldMoveZ;
    private final double[] nowMoveX;
    private final double[] nowMoveZ;
    private final double[] dirX;
    private final double[] dirZ;
    private final boolean[] ownCutX;
    private final boolean[] ownCutZ;
    private final double[] feed;
    private final double[] aheadX;
    private final double[] aheadZ;
    private final boolean[] aheadCutX;
    private final boolean[] aheadCutZ;
    private final double[] sureX;
    private final double[] sureZ;
    private final double[] sureGoneX;
    private final double[] sureGoneZ;
    private final double[] untied = new double[8];
    private final double[][] states;
    int resumed;
    private boolean sure;
    int nearTicks;
    int farTicks;
    double miss;
    boolean landed;
    private boolean hopeless;
    int broke = -1;
    double brokeAt;
    double brokeWide;
    double brokePart;
    boolean brokeRests;
    private static final boolean LOOSENS = !"false".equals(System.getProperty("pkc.route.jointLoosens"));
    private static final double LOOSE_FROM = 1.0e-9;
    int loosened;
    int wrong = -1;
    private int nudgeAt = -1;
    private double nudge;
    final double[] openAt;
    final double[] openWide;
    final boolean[] openRests;
    int rounds;
    String said = "";

    RouteJointLand(RouteJointPlan plan) {
        this.plan = plan;
        fine = SCALED ? Math.min(1.0e-11, 0.25 * plan.margin * plan.margin) : 1.0e-11;
        broken = SCALED ? Math.min(1.0e-10, plan.margin * plan.margin) : 1.0e-10;
        c = plan.chain;
        n = plan.n;
        yaws = new float[n];
        keys = new int[n];
        idle = new boolean[n];
        openAt = new double[n];
        openWide = new double[n];
        openRests = new boolean[n];
        strolls = new boolean[n];
        slims = new boolean[n];
        bestX = new double[n];
        bestZ = new double[n];
        heading = new double[n];
        was = new double[n];
        oldX = new double[n + 1];
        oldZ = new double[n + 1];
        oldMoveX = new double[n];
        oldMoveZ = new double[n];
        nowMoveX = new double[n];
        nowMoveZ = new double[n];
        dirX = new double[n];
        dirZ = new double[n];
        ownCutX = new boolean[n];
        aheadX = new double[n];
        aheadZ = new double[n];
        aheadCutX = new boolean[n];
        aheadCutZ = new boolean[n];
        ownCutZ = new boolean[n];
        feed = new double[5 * n];
        states = new double[n][];
        sureX = new double[n + 1];
        sureZ = new double[n + 1];
        sureGoneX = new double[n + 1];
        sureGoneZ = new double[n + 1];
        int side = 1;
        for (int t = 0; t < n; t++) {
            double ux = c.thrustX[t];
            double uz = c.thrustZ[t];
            double length = Math.sqrt(ux * ux + uz * uz);
            double at = length > 1.0e-9 ? Math.atan2(-ux, uz) : t > 0 ? heading[t - 1] : 0.0;
            double full = plan.steps[t].radius;
            if (length < FULL * full) {
                at += side * Math.acos(Math.max(0.0, length / full));
                side = -side;
            }
            heading[t] = at;
        }
    }

    RouteJointPlan plan() {
        return plan;
    }

    private void write(int t) {
        RouteJointScript.Step s = plan.steps[t];
        double degrees = Angles.deg(heading[t]);
        if (s.jump) {
            boolean aside = s.skewed || s.radius < MovementRules.SPRINT_JUMP_PUSH;
            keys[t] = s.soft ? FastMovement.A | FastMovement.S | FastMovement.JUMP : FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP | (aside ? FastMovement.A : 0);
            degrees += s.soft ? 135.0 : s.skewed ? s.aside() : aside ? 45.0 : 0.0;
        } else {
            keys[t] = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
            degrees += 45.0;
        }
        if (s.sneaks) {
            keys[t] = FastMovement.W | FastMovement.A | FastMovement.SNEAK;
        }
        if (slims[t]) {
            keys[t] = FastMovement.W | FastMovement.SPRINT;
            degrees = Angles.deg(heading[t]);
        }
        if (strolls[t]) {
            keys[t] = FastMovement.W;
            degrees = Angles.deg(heading[t]);
        }
        if (idle[t]) {
            keys[t] = s.jump ? FastMovement.JUMP : 0;
        }
        if (s.lifts) {
            keys[t] |= FastMovement.JUMP;
        }
        double last = t == 0 ? plan.script.start.yaw : yaws[t - 1];
        yaws[t] = (float) (last + Math.IEEEremainder(degrees - last, 360.0));
    }

    private static double cut(double v) {
        return Math.abs(v) < MovementRules.SPEED_CUT_1_8 ? 0.0 : v;
    }

    private double follow() {
        return follow(-1.0);
    }

    private double follow(double size) {
        c.placeX[0] = c.startX;
        c.placeZ[0] = c.startZ;
        double x = c.startX;
        double z = c.startZ;
        double vx = c.moveX;
        double vz = c.moveZ;
        double sum = 0.0;
        double mx = c.moveX;
        double mz = c.moveZ;
        for (int t = 0; t < n; t++) {
            RouteJointScript.Step s = plan.steps[t];
            nowMoveX[t] = mx;
            nowMoveZ[t] = mz;
            vx += s.driftX;
            vz += s.driftZ;
            if (size >= 0.0) {
                int f = 5 * t;
                double v = -size * feed[f] - feed[f + 1] * (x - oldX[t]) - feed[f + 2] * (mx - oldMoveX[t])
                        - feed[f + 3] * (z - oldZ[t]) - feed[f + 4] * (mz - oldMoveZ[t]);
                heading[t] = was[t] + Math.max(-WIDEST, Math.min(WIDEST, v));
            }
            write(t);
            ownCutX[t] = Math.abs(vx) < MovementRules.SPEED_CUT_1_8;
            ownCutZ[t] = Math.abs(vz) < MovementRules.SPEED_CUT_1_8;
            if (ownCutX[t]) {
                vx = 0.0;
            }
            if (ownCutZ[t]) {
                vz = 0.0;
            }
            float yaw = yaws[t];
            if (s.jump && s.radius > 0.2) {
                float f = yaw * 0.017453292F;
                vx -= (double) (sin(f) * MovementRules.SPRINT_JUMP_PUSH);
                vz += (double) (cos(f) * MovementRules.SPRINT_JUMP_PUSH);
            }
            float forward = idle[t] ? 0.0F : s.soft ? -MovementRules.INPUT_SCALE : MovementRules.INPUT_SCALE;
            float strafe = s.jump && !s.skewed && s.radius > MovementRules.SPRINT_JUMP_PUSH || idle[t] || strolls[t] || slims[t] ? 0.0F : MovementRules.INPUT_SCALE;
            if (s.sneaks) {
                forward *= MovementRules.SNEAK_SCALE;
                strafe *= MovementRules.SNEAK_SCALE;
            }
            float push = (float) (strolls[t] ? s.stroll / MovementRules.INPUT_SCALE : s.jump ? (s.radius > 0.2 ? s.ground() : s.radius) : s.sneaks ? c.radius[t] / RouteJointScript.SNEAK_PART : plan.slim(t) ? c.radius[t] / RouteJointPlan.SLIM_PART : c.radius[t]);
            float f = (float) Math.sqrt((double) (strafe * strafe + forward * forward));
            f = push / Math.max(1.0F, f);
            strafe *= f;
            forward *= f;
            float rad = yaw * (float) Math.PI / 180.0F;
            float f1 = sin(rad);
            float f2 = cos(rad);
            vx += (double) (strafe * f2 - forward * f1);
            vz += (double) (forward * f2 + strafe * f1);
            c.heldX[t] = s.ladder && Math.abs(vx) > RouteJointChain.CLAMP;
            c.heldZ[t] = s.ladder && Math.abs(vz) > RouteJointChain.CLAMP;
            if (s.ladder) {
                vx = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vx));
                vz = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vz));
            }
            double arm = idle[t] ? 0.0 : strolls[t] ? s.stroll : slims[t] && !plan.slim(t) ? RouteJointPlan.SLIM_PART * c.radius[t] : c.radius[t];
            dirX[t] = -arm * StrictMath.cos(heading[t]);
            dirZ[t] = -arm * StrictMath.sin(heading[t]);
            x += vx;
            z += vz;
            int k = 2 * (t + 1);
            c.meantX[t + 1] = x;
            c.meantZ[t + 1] = z;
            c.goneX[t + 1] = vx;
            c.goneZ[t + 1] = vz;
            sum += square(over(x, c.low[k], c.high[k])) + square(over(z, c.low[k + 1], c.high[k + 1]))
                    + square(over(vx, c.lowMove[k], c.highMove[k])) + square(over(vz, c.lowMove[k + 1], c.highMove[k + 1]));
            if (c.lead[t + 1] != 0.0) {
                sum += square(c.leadMiss(t, true)) + square(c.leadMiss(t, false));
            }
            if (s.stopX) {
                x = s.wallX;
                vx = 0.0;
            }
            if (s.stopZ) {
                z = s.wallZ;
                vz = 0.0;
            }
            c.placeX[t + 1] = x;
            c.placeZ[t + 1] = z;
            mx = vx;
            mz = vz;
            vx *= s.carry;
            vz *= s.carry;
        }
        return sum;
    }

    private static double square(double v) {
        return v * v;
    }

    private static double over(double at, double low, double high) {
        return at < low ? at - low : at > high ? at - high : 0.0;
    }

    private static float sin(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F) & 65535];
    }

    private static float cos(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535];
    }

    private double cost() {
        c.hold = 0.0;
        return c.follow();
    }

    private double ahead(int t, double[] state, int till) {
        c.from = t;
        c.n = till;
        c.startX = state[0];
        c.startZ = state[1];
        RouteJointScript.Step s = plan.steps[t];
        c.moveX = t == 0 && s.driftX != 0.0 ? state[2] : cut(state[2] + s.driftX);
        c.moveZ = t == 0 && s.driftZ != 0.0 ? state[3] : cut(state[3] + s.driftZ);
        plan.carries();
        tie(till);
        double best = cost();
        for (int i = 0; i < AHEAD_PASSES && best > CLEAN; i++) {
            if (KEEPS) {
                keep(t);
            }
            c.newton(1.0e-5, 1.0e-6, 8);
            if (KEEPS) {
                double now = cost();
                if (now < best) {
                    best = now;
                    keep(t);
                }
            }
            plan.cutsAsMoved();
            untie(till);
            plan.carries();
            tie(till);
            double now = cost();
            if (KEEPS && now > best) {
                back(t);
                untie(till);
                plan.carries();
                tie(till);
                best = cost();
                break;
            }
            best = now;
        }
        if (LOOSENS && best > fine && best > LOOSE_FROM) {
            best = loose(t, till, best);
        }
        untie(till);
        c.n = n;
        return best;
    }

    private double loose(int t, int till, double best) {
        boolean any = false;
        for (int k = t + 1; k < till; k++) {
            any |= plan.cutX[k] || plan.cutZ[k];
        }
        if (!any) {
            return best;
        }
        keep(t);
        for (int k = t + 1; k < till; k++) {
            plan.cutX[k] = false;
            plan.cutZ[k] = false;
        }
        double now = best;
        for (int i = 0; i < AHEAD_PASSES; i++) {
            untie(till);
            plan.carries();
            tie(till);
            c.newton(i == 0 ? 1.0e-3 : 1.0e-5, 1.0e-6, 8);
            plan.cutsAsMoved();
            untie(till);
            plan.carries();
            tie(till);
            now = cost();
            if (now < fine) {
                break;
            }
        }
        if (now < best) {
            loosened++;
            return now;
        }
        back(t);
        untie(till);
        plan.carries();
        tie(till);
        return cost();
    }

    private void keep(int t) {
        System.arraycopy(c.thrustX, t, aheadX, t, n - t);
        System.arraycopy(c.thrustZ, t, aheadZ, t, n - t);
        System.arraycopy(plan.cutX, t, aheadCutX, t, n - t);
        System.arraycopy(plan.cutZ, t, aheadCutZ, t, n - t);
    }

    private void back(int t) {
        System.arraycopy(aheadX, t, c.thrustX, t, n - t);
        System.arraycopy(aheadZ, t, c.thrustZ, t, n - t);
        System.arraycopy(aheadCutX, t, plan.cutX, t, n - t);
        System.arraycopy(aheadCutZ, t, plan.cutZ, t, n - t);
    }

    private void tie(int till) {
        if (till == n) {
            return;
        }
        int k = 2 * till;
        for (int i = 0; i < 2; i++) {
            untied[i] = c.low[k + i];
            untied[2 + i] = c.high[k + i];
            untied[4 + i] = c.lowMove[k + i];
            untied[6 + i] = c.highMove[k + i];
        }
        if (!plan.steps[till - 1].stopX) {
            c.low[k] = c.high[k] = sureX[till];
            c.lowMove[k] = c.highMove[k] = sureGoneX[till];
        }
        if (!plan.steps[till - 1].stopZ) {
            c.low[k + 1] = c.high[k + 1] = sureZ[till];
            c.lowMove[k + 1] = c.highMove[k + 1] = sureGoneZ[till];
        }
    }

    private void untie(int till) {
        if (till == n) {
            return;
        }
        int k = 2 * till;
        for (int i = 0; i < 2; i++) {
            c.low[k + i] = untied[i];
            c.high[k + i] = untied[2 + i];
            c.lowMove[k + i] = untied[4 + i];
            c.highMove[k + i] = untied[6 + i];
        }
    }

    private double before(int t, double[] state, int till) {
        c.from = t;
        c.n = till;
        plan.toRim();
        double before = ahead(t, state, till);
        if (till < n) {
            return before;
        }
        if (t % SPREAD_EACH == 0) {
            c.newton(1.0e-4, 1.0e-6, 6);
            before = cost();
        }
        System.arraycopy(c.meantX, t + 1, sureX, t + 1, n - t);
        System.arraycopy(c.meantZ, t + 1, sureZ, t + 1, n - t);
        System.arraycopy(c.goneX, t + 1, sureGoneX, t + 1, n - t);
        System.arraycopy(c.goneZ, t + 1, sureGoneZ, t + 1, n - t);
        sure = before < fine;
        return before;
    }

    boolean walk(RouteGoal goal) {
        return walk(goal, null);
    }

    private int resumes(RouteJointLand last) {
        int from = !RESUMES || last == null ? 0 : nudgeAt >= 0 ? nudgeAt : last.broke < 0 ? 0 : last.broke - NEAR;
        if (from < LEAST_RESUME || last.states[from] == null) {
            return 0;
        }
        double[] thrustX = c.thrustX.clone();
        double[] thrustZ = c.thrustZ.clone();
        double[] radius = c.radius.clone();
        System.arraycopy(last.c.radius, 0, c.radius, 0, from + 1);
        if (before(from, last.states[from], n) > fine) {
            System.arraycopy(thrustX, 0, c.thrustX, 0, n);
            System.arraycopy(thrustZ, 0, c.thrustZ, 0, n);
            System.arraycopy(radius, 0, c.radius, 0, radius.length);
            sure = false;
            return 0;
        }
        System.arraycopy(last.heading, 0, heading, 0, from);
        System.arraycopy(last.yaws, 0, yaws, 0, from);
        System.arraycopy(last.keys, 0, keys, 0, from);
        System.arraycopy(last.idle, 0, idle, 0, from);
        System.arraycopy(last.strolls, 0, strolls, 0, from);
        System.arraycopy(last.slims, 0, slims, 0, from);
        System.arraycopy(last.states, 0, states, 0, from);
        System.arraycopy(last.openAt, 0, openAt, 0, from);
        System.arraycopy(last.openWide, 0, openWide, 0, from);
        System.arraycopy(last.openRests, 0, openRests, 0, from);
        return from;
    }

    boolean walk(RouteGoal goal, RouteJointLand last) {
        double startX = c.startX;
        double startZ = c.startZ;
        double moveX = c.moveX;
        double moveZ = c.moveZ;
        double[] state = {startX, startZ, moveX, moveZ};
        double worst = 0.0;
        boolean far = false;
        sure = false;
        resumed = resumes(last);
        if (resumed > 0) {
            state = last.states[resumed].clone();
        }
        for (int t = resumed; t < n; t++) {
            states[t] = state.clone();
            double before = 0.0;
            int till = NEAR > 0 && sure && !far && t % SPREAD_EACH != 0 ? Math.min(n, t + NEAR) : n;
            if (t < n - 1 || t == 0) {
                before = before(t, state, till);
                if (till < n && before > CLEAN) {
                    till = n;
                    before = before(t, state, till);
                }
                worst = Math.max(worst, before);
            }
            if (sure && NEAR > 0 && !far) {
                till = Math.min(n, t + NEAR);
            }
            double ux = c.thrustX[t];
            double uz = c.thrustZ[t];
            double length = Math.sqrt(ux * ux + uz * uz);
            boolean slim = plan.slim(t);
            slims[t] = slim;
            double full = slim ? RouteJointPlan.SLIM_PART * plan.steps[t].radius : plan.steps[t].radius;
            double at = length > 1.0e-9 ? Math.atan2(-ux, uz) : t > 0 ? heading[t - 1] : 0.0;
            boolean rim = length > FULL * full;
            if (t == n - 1) {
                heading[t] = at;
                go(t, state);
                continue;
            }
            double wide = Math.acos(Math.max(0.0, Math.min(1.0, length / full)));
            double[] keptX = c.thrustX.clone();
            double[] keptZ = c.thrustZ.clone();
            double[] first = null;
            double best = Double.MAX_VALUE;
            double chosen = at;
            boolean rests = false;
            boolean walks = false;
            boolean mayStroll = plan.steps[t].stroll > 0.0 && !plan.steps[t].jump && !plan.steps[t].sneaks && length < 0.9 * full && slowed(t);
            double slow = mayStroll ? Math.acos(Math.max(0.0, Math.min(1.0, length / plan.steps[t].stroll))) : 0.0;
            boolean mayRest = (!plan.steps[t].jump || plan.steps[t].soft) && !plan.steps[t].stopX && !plan.steps[t].stopZ && !plan.steps[t].sneaks && length < REST * full;
            double after = c.radius[t + 1];
            double afterRest = !plan.steps[t + 1].grounded && !plan.steps[t + 1].sneaks ? Math.min(after, plan.slim(t + 1) ? RouteJointPlan.SLIM_PART * MovementRules.AIR_PUSH : MovementRules.AIR_PUSH) : after;
            boolean maySlim = SLIMS && !slim && !rim && !plan.steps[t].jump && !plan.steps[t].sneaks && length > SLIM_FROM * full;
            double slimWide = Math.acos(Math.min(1.0, length / (RouteJointPlan.SLIM_PART * full)));
            boolean thins = slim;
            double[] tries = rim ? RIM_TRIES : INNER_TRIES;
            for (int i = 0; i < tries.length + 1 + INNER_TRIES.length + 2; i++) {
                boolean rest = i == tries.length;
                boolean narrow = i > tries.length + INNER_TRIES.length;
                boolean stroll = i > tries.length && !narrow;
                if (narrow && !maySlim || c.radius[t] == 0.0 && !rest || rest && !mayRest || stroll && !mayStroll || best < fine || rim && i > 0 && best < Math.max(fine, 4.0 * before)) {
                    continue;
                }
                System.arraycopy(keptX, 0, c.thrustX, 0, n);
                System.arraycopy(keptZ, 0, c.thrustZ, 0, n);
                double[] next = state.clone();
                idle[t] = rest;
                strolls[t] = stroll;
                slims[t] = narrow || slim;
                c.radius[t + 1] = rest || stroll ? afterRest : after;
                heading[t] = rest ? at : narrow ? at + (i == tries.length + INNER_TRIES.length + 1 ? slimWide : -slimWide) : stroll ? at + INNER_TRIES[i - tries.length - 1] * slow : at + tries[i] * (rim ? 1.0 : wide);
                double cost = go(t, next);
                cost += ahead(t + 1, next, till);
                if (cost < best) {
                    best = cost;
                    chosen = heading[t];
                    first = next;
                    rests = rest;
                    walks = stroll;
                    thins = narrow || slim;
                    System.arraycopy(c.thrustX, 0, bestX, 0, n);
                    System.arraycopy(c.thrustZ, 0, bestZ, 0, n);
                }
            }
            if (till < n && best > fine && best > 2.0 * before) {
                System.arraycopy(keptX, 0, c.thrustX, 0, n);
                System.arraycopy(keptZ, 0, c.thrustZ, 0, n);
                c.radius[t + 1] = after;
                idle[t] = false;
                strolls[t] = false;
                far = true;
                t--;
                continue;
            }
            farTicks += till == n ? 1 : 0;
            nearTicks += till == n ? 0 : 1;
            sure &= till < n;
            far = false;
            double step = rim ? 0.02 : Math.max(0.02, 0.5 * wide);
            for (int i = 0; i < REFINES && best > fine && c.radius[t] > 0.0 && !rests && best > 2.0 * before; i++) {
                double middle = chosen;
                boolean gained = false;
                for (int side = -1; side <= 1; side += 2) {
                    System.arraycopy(bestX, 0, c.thrustX, 0, n);
                    System.arraycopy(bestZ, 0, c.thrustZ, 0, n);
                    double[] next = state.clone();
                    idle[t] = false;
                    strolls[t] = walks;
                    slims[t] = thins;
                    c.radius[t + 1] = walks ? afterRest : after;
                    heading[t] = middle + side * step;
                    double cost = go(t, next);
                    cost += ahead(t + 1, next, till);
                    if (cost < best) {
                        best = cost;
                        chosen = heading[t];
                        first = next;
                        gained = true;
                        System.arraycopy(c.thrustX, 0, bestX, 0, n);
                        System.arraycopy(c.thrustZ, 0, bestZ, 0, n);
                        break;
                    }
                }
                step *= gained ? 1.3 : 0.4;
            }
            System.arraycopy(bestX, 0, c.thrustX, 0, n);
            System.arraycopy(bestZ, 0, c.thrustZ, 0, n);
            idle[t] = rests;
            strolls[t] = walks;
            slims[t] = thins;
            c.radius[t + 1] = rests || walks ? afterRest : after;
            heading[t] = chosen;
            state = first;
            if (broke < 0 && best > broken && best > 4.0 * before && !c.full[t]) {
                broke = t;
                brokeAt = at;
                brokeWide = rim ? 0.0 : wide;
                brokePart = length / full;
                brokeRests = (!plan.steps[t].jump || plan.steps[t].soft) && !plan.steps[t].stopX && !plan.steps[t].stopZ && !plan.steps[t].sneaks && !plan.steps[t].ladder && !plan.steps[t].wet;
            }
            if (t == nudgeAt && c.radius[t] > 0.0 && !rests) {
                heading[t] = chosen + nudge;
                state = states[t].clone();
                go(t, state);
            }
            openAt[t] = at;
            openWide[t] = rim || c.full[t] ? 0.0 : wide;
            openRests[t] = mayRest && !rests;
            if (TRACE && best > Math.max(1.0e-11, 1.5 * before)) {
                RouteJointScript.Step s = plan.steps[t];
                System.out.println(String.format(java.util.Locale.ROOT, "  walk %d %.2e > %.2e push %.4f of %.4f rest %b ladder %b climbs %b jump %b stop %b %b at %.5f %.5f move %.5f %.5f next x %.5f %.5f z %.5f %.5f", t, Math.sqrt(before), Math.sqrt(best), length, full, rests, s.ladder, s.climbs, s.jump, s.stopX, s.stopZ, state[0], state[1], state[2], state[3], c.low[2 * t + 2], c.high[2 * t + 2], c.low[2 * t + 3], c.high[2 * t + 3]) + plan.where(4));
            }
            if (HOPELESS > 0.0 && broke >= 0 && best > HOPELESS) {
                hopeless = true;
                miss = Math.sqrt(best);
                break;
            }
        }
        c.from = 0;
        c.startX = startX;
        c.startZ = startZ;
        c.moveX = moveX;
        c.moveZ = moveZ;
        plan.carries();
        if (hopeless) {
            return false;
        }
        double end = follow();
        miss = Math.sqrt(end);
        wrong = worst();
        said = "walked";
        return replays(goal);
    }

    boolean nudged(RouteGoal goal, RouteJointLand last, int at, double by) {
        nudgeAt = at;
        nudge = by;
        return walk(goal, last);
    }

    private int worst() {
        int at = -1;
        double most = 0.0;
        for (int t = 1; t <= n; t++) {
            int k = 2 * t;
            double off = Math.max(Math.max(Math.abs(over(c.meantX[t], c.low[k], c.high[k])), Math.abs(over(c.meantZ[t], c.low[k + 1], c.high[k + 1]))),
                    Math.max(Math.abs(over(c.goneX[t], c.lowMove[k], c.highMove[k])), Math.abs(over(c.goneZ[t], c.lowMove[k + 1], c.highMove[k + 1]))));
            if (off > most) {
                most = off;
                at = t;
            }
        }
        return at;
    }

    double turned(int t) {
        return idle[t] || strolls[t] || slims[t] ? Double.NaN : heading[t];
    }

    private boolean slowed(int t) {
        if (SPRINTS_ON && t == 0) {
            return !plan.script.start.sprinting;
        }
        return !SPRINTS_ON || idle[t - 1] || strolls[t - 1] || plan.steps[t - 1].stopX || plan.steps[t - 1].stopZ;
    }

    private double go(int t, double[] state) {
        RouteJointScript.Step s = plan.steps[t];
        write(t);
        double vx = cut(state[2] + s.driftX);
        double vz = cut(state[3] + s.driftZ);
        float yaw = yaws[t];
        if (s.jump && s.radius > 0.2) {
            float f = yaw * 0.017453292F;
            vx -= (double) (sin(f) * MovementRules.SPRINT_JUMP_PUSH);
            vz += (double) (cos(f) * MovementRules.SPRINT_JUMP_PUSH);
        }
        float forward = idle[t] ? 0.0F : s.soft ? -MovementRules.INPUT_SCALE : MovementRules.INPUT_SCALE;
        float strafe = s.jump && !s.skewed && s.radius > MovementRules.SPRINT_JUMP_PUSH || idle[t] || strolls[t] || slims[t] ? 0.0F : MovementRules.INPUT_SCALE;
        if (s.sneaks) {
            forward *= MovementRules.SNEAK_SCALE;
            strafe *= MovementRules.SNEAK_SCALE;
        }
        float push = (float) (strolls[t] ? s.stroll / MovementRules.INPUT_SCALE : s.jump ? (s.radius > 0.2 ? s.ground() : s.radius) : s.sneaks ? c.radius[t] / RouteJointScript.SNEAK_PART : plan.slim(t) ? c.radius[t] / RouteJointPlan.SLIM_PART : c.radius[t]);
        float f = (float) Math.sqrt((double) (strafe * strafe + forward * forward));
        f = push / Math.max(1.0F, f);
        strafe *= f;
        forward *= f;
        float rad = yaw * (float) Math.PI / 180.0F;
        float f1 = sin(rad);
        float f2 = cos(rad);
        vx += (double) (strafe * f2 - forward * f1);
        vz += (double) (forward * f2 + strafe * f1);
        if (s.ladder) {
            vx = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vx));
            vz = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vz));
        }
        int k = 2 * (t + 1);
        double off = square(over(state[0] + vx, c.low[k], c.high[k])) + square(over(state[1] + vz, c.low[k + 1], c.high[k + 1]))
                + square(over(vx, c.lowMove[k], c.highMove[k])) + square(over(vz, c.lowMove[k + 1], c.highMove[k + 1]));
        double by = c.lead[t + 1];
        if (by != 0.0) {
            off += s.stopX ? 0.0 : square(over(state[0] + vx + by * vx, c.lowLead[k], c.highLead[k]));
            off += s.stopZ ? 0.0 : square(over(state[1] + vz + by * vz, c.lowLead[k + 1], c.highLead[k + 1]));
        }
        state[0] = s.stopX ? s.wallX : state[0] + vx;
        state[1] = s.stopZ ? s.wallZ : state[1] + vz;
        state[2] = s.stopX ? 0.0 : vx * s.carry;
        state[3] = s.stopZ ? 0.0 : vz * s.carry;
        return off;
    }

    private void turn(double hold) {
        double p00 = 0.0;
        double p01 = 0.0;
        double p02 = 0.0;
        double p03 = 0.0;
        double p11 = 0.0;
        double p12 = 0.0;
        double p13 = 0.0;
        double p22 = 0.0;
        double p23 = 0.0;
        double p33 = 0.0;
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        for (int j = n - 1; j >= 0; j--) {
            RouteJointScript.Step s = plan.steps[j];
            if (s.stopX) {
                p00 = p01 = p02 = p03 = p11 = p12 = p13 = 0.0;
                q0 = q1 = 0.0;
            }
            if (s.stopZ) {
                p02 = p03 = p12 = p13 = p22 = p23 = p33 = 0.0;
                q2 = q3 = 0.0;
            }
            int k = 2 * (j + 1);
            double a = over(c.meantX[j + 1], c.low[k], c.high[k]);
            double b = over(c.meantZ[j + 1], c.low[k + 1], c.high[k + 1]);
            double d = over(c.goneX[j + 1], c.lowMove[k], c.highMove[k]);
            double e = over(c.goneZ[j + 1], c.lowMove[k + 1], c.highMove[k + 1]);
            if (a != 0.0) {
                p00 += 1.0;
                q0 += a;
            }
            if (b != 0.0) {
                p22 += 1.0;
                q2 += b;
            }
            if (d != 0.0) {
                p11 += 1.0;
                q1 += d;
            }
            if (e != 0.0) {
                p33 += 1.0;
                q3 += e;
            }
            double by = c.lead[j + 1];
            double m = by == 0.0 ? 0.0 : c.leadMiss(j, true);
            double o = by == 0.0 ? 0.0 : c.leadMiss(j, false);
            if (m != 0.0) {
                p00 += 1.0;
                p01 += by;
                p11 += by * by;
                q0 += m;
                q1 += by * m;
            }
            if (o != 0.0) {
                p22 += 1.0;
                p23 += by;
                p33 += by * by;
                q2 += o;
                q3 += by * o;
            }
            double bx = c.heldX[j] ? 0.0 : dirX[j];
            double bz = c.heldZ[j] ? 0.0 : dirZ[j];
            double cx = c.heldX[j] || ownCutX[j] ? 0.0 : j == 0 ? 1.0 : plan.steps[j - 1].carry;
            double cz = c.heldZ[j] || ownCutZ[j] ? 0.0 : j == 0 ? 1.0 : plan.steps[j - 1].carry;
            double s0 = bx * (p00 + p01) + bz * (p02 + p03);
            double s1 = bx * (p01 + p11) + bz * (p12 + p13);
            double s2 = bx * (p02 + p12) + bz * (p22 + p23);
            double s3 = bx * (p03 + p13) + bz * (p23 + p33);
            double h = hold + bx * (s0 + s1) + bz * (s2 + s3);
            double g = bx * (q0 + q1) + bz * (q2 + q3);
            double y0 = s0;
            double y1 = cx * (s0 + s1);
            double y2 = s2;
            double y3 = cz * (s2 + s3);
            int f = 5 * j;
            double inverse = 1.0 / h;
            feed[f] = g * inverse;
            feed[f + 1] = y0 * inverse;
            feed[f + 2] = y1 * inverse;
            feed[f + 3] = y2 * inverse;
            feed[f + 4] = y3 * inverse;
            double n01 = cx * (p00 + p01);
            double n11 = cx * cx * (p00 + 2.0 * p01 + p11);
            double n03 = cz * (p02 + p03);
            double n12 = cx * (p02 + p12);
            double n13 = cx * cz * (p02 + p03 + p12 + p13);
            double n23 = cz * (p22 + p23);
            double n33 = cz * cz * (p22 + 2.0 * p23 + p33);
            double m1 = cx * (q0 + q1);
            double m3 = cz * (q2 + q3);
            p00 -= y0 * y0 * inverse;
            p01 = n01 - y0 * y1 * inverse;
            p02 -= y0 * y2 * inverse;
            p03 = n03 - y0 * y3 * inverse;
            p11 = n11 - y1 * y1 * inverse;
            p12 = n12 - y1 * y2 * inverse;
            p13 = n13 - y1 * y3 * inverse;
            p22 -= y2 * y2 * inverse;
            p23 = n23 - y2 * y3 * inverse;
            p33 = n33 - y3 * y3 * inverse;
            q0 -= y0 * feed[f];
            q1 = m1 - y1 * feed[f];
            q2 -= y2 * feed[f];
            q3 = m3 - y3 * feed[f];
        }
    }

    boolean land(RouteGoal goal) {
        if (hopeless) {
            return false;
        }
        double hold = 1.0e-4;
        double now = follow();
        double kept = plan.margin;
        for (rounds = 0; rounds < ROUNDS; rounds++) {
            if (now < 1.0e-9 && replays(goal)) {
                miss = Math.sqrt(now);
                plan.margin = kept;
                return true;
            }
            if (TRACE && (rounds < 20 || rounds % 20 == 0)) {
                System.out.println(String.format(java.util.Locale.ROOT, "  round %d miss %.7f hold %.1e%s", rounds, Math.sqrt(now), hold, plan.where(6)));
            }
            turn(hold);
            System.arraycopy(heading, 0, was, 0, n);
            System.arraycopy(c.placeX, 0, oldX, 0, n + 1);
            System.arraycopy(c.placeZ, 0, oldZ, 0, n + 1);
            System.arraycopy(nowMoveX, 0, oldMoveX, 0, n);
            System.arraycopy(nowMoveZ, 0, oldMoveZ, 0, n);
            double size = 1.0;
            boolean better = false;
            for (int line = 0; line < 8; line++) {
                double next = follow(size);
                if (next < now) {
                    now = next;
                    better = true;
                    break;
                }
                size *= 0.35;
            }
            if (!better) {
                System.arraycopy(was, 0, heading, 0, n);
                now = follow();
                hold *= 10.0;
                if (hold > 1.0) {
                    hold = 1.0e-7;
                }
            } else {
                hold = Math.max(1.0e-9, hold * 0.4);
            }
        }
        miss = Math.sqrt(now);
        plan.margin = kept;
        return false;
    }

    boolean replays(RouteGoal goal) {
        Movement189 movement = Movement189.on(plan.script.world);
        FastPlayer p = plan.script.start.copy();
        for (int t = 0; t < n; t++) {
            RouteJointScript.Step s = plan.steps[t];
            if (Math.abs(p.posY - s.from) > 1.0e-6) {
                said = "tick " + t + " height " + p.posY + " wants " + s.from + " at " + p.posX + " " + p.posZ + " plan " + c.placeX[t] + " " + c.placeZ[t];
                return false;
            }
            p.yaw = yaws[t];
            movement.world(plan.script.at(t));
            movement.tick(p, keys[t]);
            if (Math.abs(p.posX - c.placeX[t + 1]) > 1.0e-5 || Math.abs(p.posZ - c.placeZ[t + 1]) > 1.0e-5) {
                said = "tick " + t + " stay " + plan.stayAt[t] + " place " + p.posX + " " + p.posY + " " + p.posZ + " plan " + c.placeX[t + 1] + " " + s.to + " " + c.placeZ[t + 1];
                return false;
            }
        }
        said = "end";
        landed = WaveRoute.reach(goal).reached(p) && ends(p);
        return landed;
    }

    private boolean ends(FastPlayer p) {
        double[] g = plan.goal;
        return g.length <= 4 || within(p.posX, g[0], g[1]) && within(p.posZ, g[2], g[3]) && within(p.motionX, g[4], g[5]) && within(p.motionZ, g[6], g[7]);
    }

    private static boolean within(double v, double low, double high) {
        return v >= low - 1.0e-6 && v <= high + 1.0e-6;
    }
}
