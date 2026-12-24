package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

final class RouteOrderExact {

    private static final boolean RESTS = !"false".equals(System.getProperty("pkc.order.rests"));
    private static final double TOUCHES = 1.0e-4;
    private static final double STILL = 0.005;
    private static final double NEARLY = 0.005;
    private static final double LEANS = Double.parseDouble(System.getProperty("pkc.order.leans", "0.5"));
    private static final double[] LEANINGS = {1.0, -1.0, 4.0, -4.0, 16.0, -16.0, 48.0, -48.0};
    private static final int LEANINGS_ALWAYS = 4;
    private static final boolean SINKS = !"false".equals(System.getProperty("pkc.order.sinks"));
    private static final double SAME_HEIGHT = 1.0e-3;
    private static final double WALKING = 0.021;
    private static final double GOAL_ROOM = 1.0e-3;
    private static final double DRIFTS = 5.0e-4;
    private static final double SLACK = 0.05;
    private static final double[] ROOMS = {5.0e-4, 1.0e-4, 2.0e-5};
    private static final int[] TRIES = {0, 2, 4, 1, 3, 5};
    private static final double HOPELESS = 1.0e-4;
    private static final double MISS = 1.0e-7;
    private static final double[] WAYS = {0.0, 0.0, 1.0, -1.0, 0.5, -0.5, 0.0, 0.0, 0.0, 1.0, -1.0, 0.0, 0.0, 0.0, 0.0};
    private static final int[] PLAIN = {0, 1, 2, 3, 4, 5, 6, 7, 11, 12, 13, 14};
    private static final int[] SLIM = {8, 0, 1, 2, 3, 4, 5, 6, 7, 11, 12, 13, 14};
    private static final int BESIDE = 11;
    private static final double SLANTS_FROM = 0.8;
    private static final int WANTED = Integer.getInteger("pkc.order.wanted", RouteOrder.LEDGES ? 12 : 0);
    private static final boolean BESIDES = Boolean.parseBoolean(System.getProperty("pkc.order.besides", String.valueOf(RouteOrder.LEDGES)));
    private static final boolean CAPS = !"false".equals(System.getProperty("pkc.order.caps"));
    private static final int[] STROLL = {9, 10, 0, 1, 2, 3, 4, 5, 6, 7};
    private static final int SLIMMED = 8;
    private static final double STROLLS = "false".equals(System.getProperty("pkc.order.strolls")) ? 0.0 : 0.6;
    private static final double STROLL_PUSH = 0.098;
    private static final double SLIM_FROM = Double.parseDouble(System.getProperty("pkc.order.slim", "0.94"));
    private static final double SLIM_TO = 0.995;
    private static final int SLANTED = 6;
    private static final double SLANT = Angles.deg(Math.atan2(0.13 * Math.sqrt(0.5), 0.2 + 0.13 * Math.sqrt(0.5)));
    private static final double HALF = 0.5;
    private static final double WHOLE = 0.999;
    private static final int SLOWS = 6;
    private static final boolean REAIMS = !"false".equals(System.getProperty("pkc.order.reaims"));
    private static final double HOLDS = Double.parseDouble(System.getProperty("pkc.order.holds", "1.0e-6"));
    private static final int ENDS = 2;
    private static final int PARTS = Integer.getInteger("pkc.order.parts", 6);
    private static final int AHEAD = 14;
    private static final double STRAYS = 3.0e-4;
    private static final double LOST_WAY = 4.0e-4;
    private static final double STRAYED = 1.0;
    private static final double BEARS = Double.parseDouble(System.getProperty("pkc.order.bears", "4"));
    private static final double GIVES = Double.parseDouble(System.getProperty("pkc.order.gives", "2.0e-6"));
    private static final int[] RESUMES = "false".equals(System.getProperty("pkc.order.resumes")) ? new int[0] : new int[]{16, 48};
    private static final int STRIDES = Integer.getInteger("pkc.order.strides", 8);
    private static final double CLOSE = Double.parseDouble(System.getProperty("pkc.order.close", "2.0e-5"));
    private static final boolean GIVES_UP = !"false".equals(System.getProperty("pkc.order.givesUp"));
    private static final double CLOSE_ROOM = 0.1;
    private static final double BEARS_FROM = 1.0e-7;
    private static final double BEARS_MOST = 1.0e-4;
    private static final double ENOUGH = Double.parseDouble(System.getProperty("pkc.order.enough", "2"));

    private final RouteOrderFlight flight;
    private final boolean tells;
    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final List<double[]> goalRects;
    private double off;
    private String note = "";
    int reached;
    private int ended;
    private boolean strayed;
    private int brokeAt = -1;
    private FastPlayer[] walked = new FastPlayer[0];
    private int walkedTo;
    private boolean unfit;
    private int[] pressed;
    private float[] faced;
    private double brokeX;
    private double brokeZ;
    int[] tries = TRIES;
    boolean ends;
    BooleanSupplier stopped = () -> false;
    IntPredicate quits = tick -> false;

    RouteOrderExact(RouteOrderFlight flight, IntFunction<FastWorld> worlds, RouteGoal goal, List<double[]> goalRects) {
        this.flight = flight;
        this.tells = flight.tells();
        this.worlds = worlds;
        this.goal = goal;
        this.goalRects = Collections.singletonList(shrunk(goalRects.get(0)));
    }

    static int[][] shares(int threads) {
        return threads < 2 ? new int[][]{TRIES} : threads < 3 ? new int[][]{{0, 4, 1}, {2, 3, 5}} : new int[][]{{0, 1}, {2, 3}, {4, 5}};
    }

    PlanSearch.Given land(FastPlayer from, int begins, RouteOrderLabel start, List<RouteOrderLabel> chain) {
        RouteOrderLabel at = new RouteOrderLabel(null, start.surface, 0, 0, null, start.cells, start.bounce, false);
        at.x = new double[]{from.posX};
        at.z = new double[]{from.posZ};
        at.moveX = from.motionX;
        at.moveZ = from.motionZ;
        at.sprints = from.jumpMovementFactor > WALKING;
        RouteOrderLabel last = at;
        for (RouteOrderLabel to : chain) {
            last = new RouteOrderLabel(last, to.surface, last.tick + to.tick - to.before.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
        }
        double[] r = goalRects.get(0);
        double wishX = 0.5 * (r[0] + r[1]) - from.posX;
        double wishZ = 0.5 * (r[2] + r[3]) - from.posZ;
        double far = Math.max(1.0e-9, Far.of(wishX, wishZ));
        int due = last.tick;
        StringBuilder text = new StringBuilder();
        int same = 0;
        int before = -1;
        for (int k = 0; k < tries.length && same < ENDS && !stopped.getAsBoolean(); k++) {
            int i = tries[k];
            double room = ROOMS[i / 2];
            double wish = (1.0 - i % 2) / far;
            flight.exactly(room);
            flight.bears(0.0);
            boolean solves = last.flown != null && last.flown.length == last.tick + 1 ? flight.flies(last, last.flown, wish * wishX, wish * wishZ, goalRects, SLACK) : flight.solve(last, Integer.MAX_VALUE, wish * wishX, wish * wishZ, goalRects, SLACK);
            text.append(String.format(Locale.ROOT, " | %d for %d, room %.5f wish %b miss %.6f", last.tick, due, room, wish > 0.0, Math.sqrt(last.miss)));
            boolean clean = solves && last.miss <= 0.25 * room * room;
            if (!clean && (i < 2 * ROOMS.length - 1 || last.miss > HOPELESS)) {
                text.append(" [" + flight.broken() + "]");
                reached = Math.max(reached, flight.brokenAt());
                continue;
            }
            long t0 = System.nanoTime();
            flight.gives(GIVES);
            PlanSearch.Given steered = steer(from, begins, 0, last.tick, wish * wishX, wish * wishZ, Math.max(flight.fits, ENOUGH * last.miss), text);
            steered = steered == null ? wanted(from, begins, last, room, wish * wishX, wish * wishZ, text) : steered;
            flight.gives(Double.POSITIVE_INFINITY);
            text.append(String.format(Locale.ROOT, " in %.2f s", (System.nanoTime() - t0) / 1.0e9));
            if (steered != null) {
                note = text.toString();
                return steered;
            }
            if (strayed && i / 2 == ROOMS.length - 1 || quits.test(ended)) {
                ends = !stopped.getAsBoolean();
                reached = quits.test(ended) ? ended : reached;
                break;
            }
            same = ended == before ? same + 1 : 0;
            before = ended;
        }
        note = text.toString();
        return null;
    }

    private PlanSearch.Given wanted(FastPlayer from, int begins, RouteOrderLabel last, double room, double wishX, double wishZ, StringBuilder text) {
        PlanSearch.Given out = null;
        boolean further = true;
        for (int asked = 0; further && out == null && brokeAt >= 0 && asked < WANTED; ) {
            int at = brokeAt;
            double x = brokeX;
            double z = brokeZ;
            further = false;
            for (int way = 0; way < 5 && out == null && !further && asked < WANTED && !stopped.getAsBoolean(); way++, asked++) {
                boolean slants = flight.jumps(at) && x * x + z * z > SLANTS_FROM && way == 0;
                flight.wanted.put(at, full(x, z, slants ? 4 : way));
                if (slants) {
                    flight.slanted.add(at);
                } else {
                    flight.slanted.remove(at);
                }
                boolean solves = false;
                unfit = true;
                for (int i = 0; i <= RESUMES.length && unfit && (i == 0 || solves); i++) {
                    int back = i < RESUMES.length ? RESUMES[i] : last.tick;
                    if (i < RESUMES.length && Math.min(at, walkedTo) <= back) {
                        solves = true;
                        continue;
                    }
                    solves = anew(last, room, wishX, wishZ);
                    out = solves ? steer(from, begins, Math.max(0, Math.min(at, walkedTo) - back), last.tick, wishX, wishZ, Math.max(flight.fits, ENOUGH * last.miss), text) : null;
                }
                further = solves && (REAIMS ? ended - 1 != at : ended - 1 > at);
                text.append(String.format(Locale.ROOT, " WANTED %d way %d solves %s to %d", at, way, solves, out == null ? ended : last.tick));
            }
        }
        flight.wanted.clear();
        flight.slanted.clear();
        return out;
    }

    private boolean anew(RouteOrderLabel last, double room, double wishX, double wishZ) {
        flight.exactly(room);
        flight.bears(0.0);
        flight.gives(Double.POSITIVE_INFINITY);
        boolean solves = flight.solve(last, Integer.MAX_VALUE, wishX, wishZ, goalRects, SLACK) && last.miss <= 0.25 * room * room;
        flight.gives(GIVES);
        return solves;
    }

    private static double[] full(double x, double z, int way) {
        double much = Math.sqrt(x * x + z * z);
        double side = (way & 1) == 0 ? 1.0 : -1.0;
        boolean along = way == 4;
        boolean keepsZ = way < 2;
        double other = side * Math.sqrt(Math.max(0.0, 1.0 - (keepsZ ? z * z : x * x)));
        return along ? new double[]{x / much, z / much} : keepsZ ? new double[]{other, z} : new double[]{x, other};
    }

    private boolean near(int k, FastPlayer p) {
        return (!flight.halted(true, k) || Math.abs(p.posX - flight.placeX(k)) < NEARLY) && (!flight.halted(false, k) || Math.abs(p.posZ - flight.placeZ(k)) < NEARLY);
    }

    private boolean rests(int k, FastPlayer p) {
        return RESTS && (!flight.halted(true, k) || Math.abs(p.posX - flight.placeX(k)) < TOUCHES && Math.abs(p.motionX) < STILL) && (!flight.halted(false, k) || Math.abs(p.posZ - flight.placeZ(k)) < TOUCHES && Math.abs(p.motionZ) < STILL);
    }

    private PlanSearch.Given steer(FastPlayer from, int begins, int first, int n, double wishX, double wishZ, double enough, StringBuilder text) {
        brokeAt = -1;
        unfit = false;
        Movement189 movement = Movement189.on(worlds.apply(begins));
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        FastPlayer at = first == 0 ? from.copy() : walked[first];
        int[] keys = first == 0 ? new int[n] : pressed;
        float[] yaws = first == 0 ? new float[n] : faced;
        double worst = 0.0;
        int worstAt = 0;
        int asked = 0;
        begun(first, n, at, keys, yaws);
        double opens = slowed(first, at, flight.again(wishX, wishZ, SLACK), wishX, wishZ);
        if (first > 0 && opens > Math.pow(flight.room() + STRAYS, 2)) {
            unfit = true;
            return null;
        }
        double known = 0.0;
        int strides = 0;
        String was = "";
        String last = "";
        for (int k = first; k < n; k++) {
            walked[k] = at;
            walkedTo = k;
            if (stopped.getAsBoolean()) {
                return null;
            }
            movement.world(worlds.apply(begins + k));
            was = !tells ? "" : flight.limits(k + 1) + around(k, n) + String.format(Locale.ROOT, " plan %.6f %.6f to %.6f %.6f thrust %.4f %.4f", flight.placeX(k), flight.placeZ(k), flight.placeX(k + 1), flight.placeZ(k + 1), flight.thrustX(k), flight.thrustZ(k));
            if (strides == 0 && part(k, Math.min(n, k + PARTS))) {
                known = flight.whole(known, wishX, wishZ, SLACK);
            }
            double x = flight.thrustX(k);
            double z = flight.thrustZ(k);
            double much = Far.of(x, z);
            boolean must = flight.jumps(k);
            boolean leads = HOLDS > 0.0 && k + 1 < n && flight.wanted.containsKey(k + 1);
            double bears = BEARS > 0.0 ? Math.min(BEARS_MOST, Math.max(BEARS_FROM, BEARS * known)) : 0.0;
            flight.bears(BEARS > 0.0 ? BEARS_MOST : 0.0);
            boolean careful = BEARS <= 0.0;
            double allowed = Math.pow(flight.room() + STRAYS, 2);
            FastPlayer best = null;
            double least = Double.MAX_VALUE;
            double cheapest = Double.MAX_VALUE;
            String refused = "";
            Object[] state = null;
            Object[] fresh = null;
            int tried = 0;
            int bestTried = 0;
            double bestSolved = 0.0;
            int[] ways = !must && much >= SLIM_FROM && much <= SLIM_TO ? SLIM : must && much > 0.0 && much <= STROLLS ? STROLL : PLAIN;
            for (int next = 0; next < 2 * ways.length && cheapest > enough; next++) {
                int way = ways[next % ways.length];
                boolean slim = way == SLIMMED;
                boolean strolls = way > SLIMMED && way < BESIDE;
                boolean beside = way >= BESIDE;
                if (beside && (!BESIDES || must || much >= SLIM_TO || cheapest <= (CAPS && (at.medium & Movement189.MEDIUM_LADDER) != 0 || leads ? enough : allowed))) {
                    continue;
                }
                if (next == ways.length) {
                    if (careful || cheapest <= bears || GIVES_UP && least > BEARS_MOST) {
                        break;
                    }
                    careful = true;
                    cheapest = Double.MAX_VALUE;
                    best = null;
                    flight.bears(bears);
                }
                boolean goes = way == 0 ? must || much > HALF : way != 1 || !must && much <= HALF;
                if (way >= SLANTED && !slim && !strolls && !beside && !(must && much > HALF) || must && way == 1 && much > HALF || goes && much == 0.0 && way > 1) {
                    continue;
                }
                if (RouteOrderFlight.RESTORES && tried > 0) {
                    flight.back(fresh);
                }
                double turn = WAYS[way] * Math.acos(Math.min(1.0, strolls ? much * flight.pushes(k) / STROLL_PUSH : much));
                double toX = x * StrictMath.cos(turn) - z * StrictMath.sin(turn);
                double toZ = x * StrictMath.sin(turn) + z * StrictMath.cos(turn);
                if (beside) {
                    double other = (way & 1) == 0 ? 1.0 : -1.0;
                    boolean keepsX = way < BESIDE + 2;
                    toX = keepsX ? x : other * Math.sqrt(Math.max(0.0, 1.0 - z * z));
                    toZ = keepsX ? other * Math.sqrt(Math.max(0.0, 1.0 - x * x)) : z;
                }
                int press = strolls ? FastMovement.JUMP | FastMovement.A : must ? FastMovement.JUMP | (goes ? FastMovement.W | FastMovement.SPRINT : 0) : goes ? FastMovement.W | FastMovement.SPRINT | (slim ? 0 : FastMovement.A) : 0;
                press |= flight.sneaks(k) ? FastMovement.SNEAK : 0;
                float yaw = goes ? (float) (Angles.deg(Math.atan2(-toX, toZ)) + WindowRollout.turn(press)) : at.yaw;
                if (way >= SLANTED && !slim && !strolls && !beside) {
                    press |= way == SLANTED ? FastMovement.A : FastMovement.D;
                    yaw = (float) (Angles.deg(Math.atan2(-x, z)) + (way == SLANTED ? SLANT : -SLANT));
                }
                FastPlayer p = at.copy();
                p.yaw = yaw;
                movement.tick(p, press);
                boolean halts = flight.halted(true, k + 1) || flight.halted(false, k + 1);
                boolean sinks = SINKS && !p.collidedHorizontally && !p.onGround && flight.sinks(k + 1, p.motionY);
                for (int lean = 0; LEANS > 0.0 && lean < (sinks ? LEANINGS.length : LEANINGS_ALWAYS) && goes && halts && !p.collidedHorizontally && near(k + 1, p); lean++) {
                    FastPlayer leaned = at.copy();
                    leaned.yaw = yaw + (float) (LEANS * LEANINGS[lean]);
                    movement.tick(leaned, press);
                    p = leaned.collidedHorizontally ? leaned : p;
                }
                yaw = p.yaw;
                if (reach.reached(p)) {
                    keys[k] = press;
                    yaws[k] = yaw;
                    text.append(String.format(Locale.ROOT, " | steered, worst %.5f at %d, asked %d", Math.sqrt(worst), worstAt, asked));
                    return new PlanSearch.Given(Arrays.copyOf(keys, k + 1), Arrays.copyOf(yaws, k + 1));
                }
                if (Math.abs(p.posY - flight.height(k + 1)) > SAME_HEIGHT || halts && !p.collidedHorizontally && (sinks || !rests(k + 1, p)) || p.collidedHorizontally && !p.onGround && flight.climbs(k + 1, p.motionY)) {
                    refused += !tells ? "" : String.format(Locale.ROOT, " way %d y %.4f for %.4f at %.4f %.4f planned %.4f %.4f halts %s hits %s", way, p.posY, flight.height(k + 1), p.posX, p.posZ, flight.placeX(k + 1), flight.placeZ(k + 1), halts, p.collidedHorizontally);
                    continue;
                }
                asked++;
                double drift = Far.of(p.posX - flight.placeX(k + 1), p.posZ - flight.placeZ(k + 1));
                if (tells && next == 0 && drift > DRIFTS) {
                    text.append(String.format(Locale.ROOT, " | tick %d much %.3f drifts %.4f hits %s halts %s at %.4f %.4f %.4f planned %.4f %.4f from %.4f %.4f keys %d factor %.3f medium %d", k + 1, much, drift, p.collidedHorizontally, halts, p.posX, p.posY, p.posZ, flight.placeX(k + 1), flight.placeZ(k + 1), at.posX, at.posZ, press, at.jumpMovementFactor, p.medium));
                }
                fresh = RouteOrderFlight.RESTORES && tried == 0 ? flight.state(0) : fresh;
                double over = flight.over(k + 1, p);
                boolean near = !leads && strides < STRIDES && next == 0 && goes && !halts && !p.collidedHorizontally && much >= WHOLE && over == 0.0 && known <= enough && k + 1 < n && drift < Math.min(CLOSE, CLOSE_ROOM * flight.room());
                boolean same = flight.passes(k + 1, p) && near;
                strides = same ? strides + 1 : 0;
                double solved = same ? known : k + 1 == n ? 0.0 : flight.again(wishX, wishZ, SLACK);
                double miss = over + solved;
                double lacks = leads ? Math.max(0.0, WHOLE - Far.of(flight.thrustX(k + 1), flight.thrustZ(k + 1))) : 0.0;
                double cost = miss + HOLDS * lacks * lacks + (p.collidedHorizontally && !halts ? LOST_WAY : 0.0) + (miss > allowed ? STRAYED : 0.0);
                refused += !tells ? "" : String.format(Locale.ROOT, " way %d keys %d yaw %.3f to %.6f %.6f over %.6f rest %.6f %s", way, press, yaw, p.posX, p.posZ, Math.sqrt(over), Math.sqrt(solved), flight.broken());
                tried++;
                if (cost < cheapest) {
                    bestTried = tried;
                    bestSolved = solved;
                    state = RouteOrderFlight.RESTORES && cost > enough ? flight.state(1) : null;
                    cheapest = cost;
                    least = miss;
                    best = p;
                    keys[k] = press;
                    yaws[k] = yaw;
                }
            }
            if (best == null || least > allowed) {
                ended = k + 1;
                brokeAt = much >= SLIM_TO || much == 0.0 ? -1 : k;
                brokeX = x;
                brokeZ = z;
                strayed = best != null && least > 2.0 * GIVES;
                reached = Math.max(reached, ended);
                if (tells) {
                    refused += String.format(Locale.ROOT, " at %.6f %.4f %.6f hits %s%s%s was%s", at.posX, at.posY, at.posZ, at.collidedHorizontally, flight.limits(k), flight.limits(k + 1), last);
                    refused += " NOW" + was;
                    refused += best == null ? "" : String.format(Locale.ROOT, " PLAYED %.6f %.6f moves %.6f %.6f factor %.4f keys %d known %.6f room %.6f", best.posX, best.posZ, best.motionX, best.motionZ, best.jumpMovementFactor, keys[k], Math.sqrt(known), flight.room());
                    text.append(String.format(Locale.ROOT, " | steering ends at %d of %d, much %.3f, miss %.5f worst %.5f at %d%s [%s]", k + 1, n, much, best == null ? -1.0 : Math.sqrt(least), Math.sqrt(worst), worstAt, refused, flight.broken()));
                }
                return null;
            }
            last = was;
            flight.bears(bears);
            if (state != null && tried > bestTried) {
                flight.back(state);
            }
            if (!RouteOrderFlight.RESTORES) {
                flight.passed(k + 1, best);
            }
            if (k + 1 < n) {
                known = slowed(k + 1, best, RouteOrderFlight.RESTORES ? bestSolved : flight.again(wishX, wishZ, SLACK), wishX, wishZ);
            }
            worstAt = least > worst ? k + 1 : worstAt;
            worst = Math.max(worst, least);
            at = best;
        }
        text.append(String.format(Locale.ROOT, " | steered past the goal at %.4f %.4f %.4f", at.posX, at.posY, at.posZ));
        return null;
    }

    private void begun(int first, int n, FastPlayer at, int[] keys, float[] yaws) {
        walked = walked.length < n ? Arrays.copyOf(walked, n) : walked;
        pressed = keys;
        faced = yaws;
        for (int k = 0; k < first; k++) {
            flight.passed(k, walked[k]);
        }
        flight.passed(first, at);
    }

    private String around(int k, int n) {
        StringBuilder out = new StringBuilder(" PLACE");
        for (int t = Math.max(0, k - 2); t < Math.min(n, k + 6); t++) {
            out.append(String.format(Locale.ROOT, " [%d %.4f %.4f %.4f push %.4f%s%s]", t, flight.placeX(t), flight.height(t), flight.placeZ(t), flight.pushes(t), flight.halted(true, t) ? " x" : "", flight.halted(false, t) ? " z" : ""));
        }
        return out.toString();
    }

    private boolean part(int from, int until) {
        for (int k = from; k < until; k++) {
            if (Far.of(flight.thrustX(k), flight.thrustZ(k)) < WHOLE) {
                return true;
            }
        }
        return false;
    }

    private double slowed(int from, FastPlayer p, double miss, double wishX, double wishZ) {
        double now = miss;
        for (int more = 0; more < SLOWS; more++) {
            int key = flight.slows(from + 1, from + AHEAD);
            if (key < 0) {
                return now;
            }
            boolean alongX = (key & 1) != 0;
            int ahead = flight.carried(alongX, key >> 1) < 0.0 ? -1 : 1;
            int best = 0;
            double fewest = Double.MAX_VALUE;
            Object[] first = RouteOrderFlight.RESTORES ? flight.state(2) : null;
            Object[] state = null;
            for (int way : new int[]{0, ahead, -ahead}) {
                if (fewest > flight.fits) {
                    if (first != null) {
                        flight.back(first);
                    }
                    flight.slow(alongX, key >> 1, way);
                    flight.passed(from, p);
                    double off = flight.again(wishX, wishZ, SLACK);
                    state = first != null && off < fewest ? flight.state(3) : state;
                    best = off < fewest ? way : best;
                    fewest = Math.min(fewest, off);
                }
            }
            if (state != null) {
                flight.back(state);
                now = fewest;
                continue;
            }
            flight.slow(alongX, key >> 1, best);
            flight.passed(from, p);
            now = flight.again(wishX, wishZ, SLACK);
        }
        return now;
    }

    private static double[] shrunk(double[] r) {
        double alongX = Math.min(GOAL_ROOM, 0.4 * (r[1] - r[0]));
        double alongZ = Math.min(GOAL_ROOM, 0.4 * (r[3] - r[2]));
        return new double[]{r[0] + alongX, r[1] - alongX, r[2] + alongZ, r[3] - alongZ};
    }

    String note() {
        return note;
    }
}
