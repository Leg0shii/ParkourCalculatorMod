package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.WorkClock;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

final class RouteTailRun {

    private static final int FORWARD = FastMovement.W;
    private static final int RUN = FORWARD | FastMovement.SPRINT;
    private static final double GRID = 0.25;
    private static final double EDGE_GRID = 0.4;
    private static final double EDGE = 1.3;
    private static final double LONGEST = 7.0;
    private static final int MOST_TURNS = 240;
    private static final int MOST_EDGES = 16;
    private static final int MOST_WAY = 60;
    private static final int MOST_RUN = 45;
    private static final int LONGEST_WAIT = 6;
    private static final int MOST_LEAP = "false".equals(System.getProperty("pkc.route.runLeaps")) ? -1 : 4;
    private static final int LEAP_GAIN = 3;
    private static final double[] BRAKES = {0.3, 0.6, 0.9};
    private static final double[] NONE = {};
    private static final double SPEED = 0.15;
    private static final double TICK = 0.02;
    private static final double APART = 0.4;
    private static final double APART_SPEED = 0.08;
    private static final double RIM = 0.2;
    private static final double SAME = 0.01;
    static final double WEAK = 0.2;
    private static final double STEP_UP = 0.6;
    private static final double STEP_AWAY = 0.35;
    private static final boolean STEPS = !"false".equals(System.getProperty("pkc.route.chainSteps"));
    private static final double LANE = 0.3;
    private static final double PRESS = 0.1;
    private static final double PRESSES = 1.5;
    private static final double REACH = 1.0;
    private static final double CELL = 0.5 / PlanMap.PER_BLOCK;
    private static final double AT_WALL = 0.03;
    private static final int AGAIN = Integer.getInteger("pkc.route.runAgain", 1);
    private static final long AGAIN_NANOS = 8_000_000_000L;
    private static final double[] AHEADS = {WindowRows.AHEAD, 2.0 * WindowRows.AHEAD};
    private static final int MOST_IDLE = 6;
    private static final double LEAST_GAIN = 0.01;
    private static final double HOPELESS = 1.5;
    private static final double GAINED = 0.005;
    private static final double LONGEST_HUNG = 40.0;
    private static final double HELD = 0.01;
    private static final double CAUGHT = 0.05;
    private static final int NEVER = -2;
    private static final int START = -1;
    private static final double ROUND_CORNER = 0.4;
    private static final double STEP = 0.1;
    private static final int MOST_GROUNDS = 1500;
    private static final int MOST_FLIGHT = 90;
    private static final int THROWS = 120;
    private static final int ALOFT_THROWS = 8;
    private static final int LATEST = 5;
    private static final int LONGEST_BEND = 12;
    private static final double WIDE = 40.0;
    private static final double DEGREES = 40.0;
    private static final int FLIGHT_ROUNDS = 40;
    private static final int AFTER = 12;
    private static final boolean LATES = !"false".equals(System.getProperty("pkc.route.runLates"));
    private static final double LATE = 0.1;
    private static final boolean SOON = Boolean.getBoolean("pkc.route.runSoon");
    private static final int QUICK_AFTER = 3;
    private static final boolean THINS = !"false".equals(System.getProperty("pkc.route.runThins"));
    private static final boolean NEARS = !"false".equals(System.getProperty("pkc.route.runNears"));
    private static final int MOST_DIRECT = 80;
    private static final int QUICK_TURNS = 24;
    private static final int QUICK_EDGES = 6;
    private static final int QUICK_ROUNDS = Integer.getInteger("pkc.route.quickRounds", 2);
    private static final int QUICK_ROOTS = Integer.getInteger("pkc.route.quickRoots", 12);
    private static final int QUICK_CHILDREN = Integer.getInteger("pkc.route.quickChildren", 30);
    private static final int QUICK_PARENTS = Integer.getInteger("pkc.route.quickParents", 16);
    private static final int QUICK_THROWS = Integer.getInteger("pkc.route.quickThrows", 60);
    private static final int PARENTS = 40;
    private static final int WARM_PARENTS = 24;
    private static final boolean SOONER = !"false".equals(System.getProperty("pkc.route.runSooner"));
    private static final int SOONER_THROWS = 32;
    private static final long SOONER_WORK = Long.getLong("pkc.route.runSoonerWork", 1_000_000L);
    private static final int WARM_CHILDREN = 40;
    private static final int MOST_ALIKE = 8;
    private static final boolean STRIDES = !"false".equals(System.getProperty("pkc.route.runStrides"));
    private static final int LANDED_ALIKE = 20;
    private static final int LEAST_PAIRS = 6;
    private static final double STRIDE = 2.0;
    private static final double DEEP = 1.0;
    private static final double[] WIDTHS = {0.15, 0.05, 0.015, 0.004};
    private static final int ROOTS = 24;
    private static final int ROUNDS = 4;
    private static final int CHILDREN = 60;
    private static final double BESIDE = 0.12;
    private static final double FARTHER = 4.0;
    private static final int LAST_VEER = 11;
    private static final boolean VEERS = !"false".equals(System.getProperty("pkc.route.runVeers"));
    private static final double CLOSEST = 0.1;
    private static final float SLANT = 45.0F;
    private static final int[] SIDES = {
        FastMovement.S | FastMovement.D, FastMovement.D, FastMovement.W | FastMovement.D, FastMovement.W,
        FastMovement.W | FastMovement.A, FastMovement.A, FastMovement.S | FastMovement.A, FastMovement.S
    };
    private static final double LEAST_RUN = 1.0;
    private static final boolean CROSSING = !"false".equals(System.getProperty("pkc.route.runCrossing"));
    private static final boolean SHORT = !"false".equals(System.getProperty("pkc.route.runShort"));
    private static final double SLOWEST = 0.0;
    private static final double CLOSE = 0.7;
    private static final double INSET = 0.05;

    static final class Arrival {
        final int[] keys;
        final float[] yaws;
        final FastPlayer player;

        Arrival(int[] keys, float[] yaws, FastPlayer player) {
            this.keys = keys;
            this.yaws = yaws;
            this.player = player;
        }
    }

    private static final class Way {
        final double[] turn;
        final double brake;
        final double[] edge;
        final int wait;
        final boolean slants;
        final int landings;
        final int leap;
        int veer = NEVER;
        List<double[]> corners;

        Way(double[] turn, double brake, double[] edge, int wait, boolean slants, int landings, int leap) {
            this.landings = landings;
            this.leap = leap;
            this.turn = turn;
            this.brake = brake;
            this.edge = edge;
            this.wait = wait;
            this.slants = slants;
        }

        Way veers(int tick) {
            veer = tick;
            return this;
        }

        private int veered(Random random) {
            return leap < 0 || !VEERS || random.nextInt(3) > 0 ? veer : random.nextInt(4) == 0 ? NEVER : veer == NEVER ? 1 + random.nextInt(LAST_VEER) : Math.max(1, veer + random.nextInt(5) - 2);
        }

        Way beside(Random random, double wide) {
            return new Way(new double[]{turn[0] + random.nextGaussian() * wide, turn[1] + random.nextGaussian() * wide}, Math.max(CLOSEST, brake + random.nextGaussian() * wide),
                    new double[]{edge[0] + random.nextGaussian() * wide, edge[1] + random.nextGaussian() * wide}, random.nextInt(4) == 0 ? Math.max(0, wait + random.nextInt(3) - 1) : wait, slants, landings, leap >= 0 && random.nextInt(4) == 0 ? Math.max(0, leap + random.nextInt(3) - 1) : leap).veers(veered(random));
        }

        Way along(Way a, Way b, double share) {
            return new Way(moved(turn, a.turn, b.turn, share), Math.max(CLOSEST, brake + share * (a.brake - b.brake)), moved(edge, a.edge, b.edge, share), wait, slants, landings, leap).veers(veer);
        }

        private static double[] moved(double[] at, double[] a, double[] b, double share) {
            return new double[]{at[0] + share * (a[0] - b[0]), at[1] + share * (a[1] - b[1])};
        }

        Way until(int landing) {
            Way out = new Way(turn, brake, edge, wait, slants, landing, leap).veers(veer);
            out.corners = corners;
            return out;
        }
    }

    private static final class Mark {
        final Way way;
        final int landings;
        final int ticks;
        final double x;
        final double z;
        final double motionX;
        final double motionZ;
        final double value;

        Mark(Way way, int landings, int ticks, FastPlayer p, double value) {
            this.landings = landings;
            this.way = way;
            this.ticks = ticks;
            this.x = p.posX;
            this.z = p.posZ;
            this.motionX = p.motionX;
            this.motionZ = p.motionZ;
            this.value = value;
        }

        boolean alike(Mark o) {
            return Far.of(x - o.x, z - o.z) < APART && Far.of(motionX - o.motionX, motionZ - o.motionZ) < APART_SPEED;
        }
    }

    static final class Flight {
        private final Way way;
        final int stays;
        final double heading;
        final double bend;
        final int begins;
        final int lasts;
        final boolean slants;
        final double press;
        double miss = Double.POSITIVE_INFINITY;
        int ticks = Integer.MAX_VALUE;
        double hung;

        Flight(Way way, int stays, double heading, double bend, int begins, int lasts, boolean slants, double press) {
            this.press = press;
            this.way = way;
            this.stays = stays;
            this.heading = heading;
            this.bend = bend;
            this.begins = begins;
            this.lasts = lasts;
            this.slants = slants;
        }

        Flight beside(Random random, double wide) {
            boolean runs = random.nextInt(3) > 0;
            return new Flight(runs ? way.beside(random, wide) : way, stepped(stays, random), heading + random.nextGaussian() * wide * DEGREES,
                    bend + random.nextGaussian() * wide * DEGREES * 2.0, stepped(begins, random), Math.max(1, stepped(lasts, random)), random.nextInt(8) == 0 ? !slants : slants, random.nextInt(4) == 0 ? PRESS * Math.exp(PRESSES * random.nextGaussian()) : press * Math.exp(4.0 * wide * random.nextGaussian()));
        }

        Flight along(Flight a, Flight b, double share) {
            return new Flight(way.along(a.way, b.way, share), stays, heading + share * (a.heading - b.heading), bend + share * (a.bend - b.bend), begins, lasts, slants, press * Math.pow(a.press / b.press, share));
        }

        private Flight afresh() {
            Way run = new Way(way.turn, way.brake, way.edge, way.wait, way.slants, way.landings, way.leap).veers(way.veer);
            return new Flight(run, stays, heading, bend, begins, lasts, slants, press);
        }

        private static int stepped(int count, Random random) {
            return random.nextInt(4) == 0 ? Math.max(0, count + random.nextInt(3) - 1) : count;
        }

        float yaw(int flown) {
            return (float) (heading + bend * Math.max(0.0, Math.min(1.0, (flown - begins) / (double) lasts)));
        }

        boolean lands() {
            return miss == 0.0;
        }

        double value() {
            return lands() ? ticks - 1.0e6 + Math.min(LONGEST_HUNG, hung) / LONGEST_HUNG : miss + (hung > 0.0 ? HELD * hung / (1.0 + hung) : TICK * TICK * ticks);
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final List<AABB> tops;
    private final double[] target;
    private final AABB region;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final int[] keys = new int[MOST_WAY + MOST_RUN + MOST_FLIGHT];
    private final float[] yaws = new float[keys.length];
    long work;
    private long most = Long.MAX_VALUE;
    private int again = AGAIN;
    private double needed = Double.NEGATIVE_INFINITY;
    private final boolean raised;
    private final boolean aloft;
    private final double lowest;
    private int after = AFTER;
    private Consumer<Arrival> soon;
    private double last = Double.POSITIVE_INFINITY;
    private boolean thin;
    private boolean tiny;
    private final int seed;
    private double ahead;
    private double price = 1.0;
    double miss = Double.POSITIVE_INFINITY;
    private final List<double[]> grounds = new ArrayList<double[]>();
    private final Map<Integer, List<double[]>> pulled = new HashMap<Integer, List<double[]>>();
    private int[] parents;
    private Supplier<List<Flight>> known = Collections::emptyList;
    private boolean cold;
    private boolean only;
    private List<Flight> landed = new ArrayList<Flight>();

    RouteTailRun(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> tops, AABB target, int seed, BooleanSupplier stopped) {
        this.seed = seed;
        this.worlds = worlds;
        this.origin = origin;
        this.tops = tops;
        double x = (target.min.x + target.max.x) / 2.0;
        double z = (target.min.z + target.max.z) / 2.0;
        this.region = target;
        this.lowest = tops.stream().mapToDouble(top -> top.min.y).min().orElse(origin.posY);
        this.target = new double[]{x, z};
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
        this.raised = STEPS && origin.onGround && origin.motionY <= PlanReach.BOUNCE && origin.posY > tops.get(0).min.y + SAME;
        this.aloft = raised || !origin.onGround || origin.motionY > PlanReach.BOUNCE;
        if (!aloft) {
            explore();
        }
    }

    RouteTailRun springs(double bounce) {
        this.needed = bounce;
        return this;
    }

    RouteTailRun until(double last) {
        this.last = LATES ? last : Double.POSITIVE_INFINITY;
        return this;
    }

    RouteTailRun quick(long most, boolean tiny) {
        this.most = most;
        this.tiny = tiny && THINS;
        this.again = 0;
        this.after = QUICK_AFTER;
        this.thin = THINS;
        return this;
    }

    RouteTailRun knows(Supplier<List<Flight>> flights, boolean only) {
        this.known = flights;
        this.only = only;
        return this;
    }

    List<Flight> landed() {
        return landed;
    }

    boolean warm(int most, Consumer<Arrival> found) {
        List<Flight> flights = known.get();
        if (flights.isEmpty()) {
            return false;
        }
        Random random = new Random(seed);
        List<Flight> first = new ArrayList<Flight>();
        for (Flight flight : flights) {
            Flight same = flight.afresh();
            first.add(flown(same));
            for (int i = 0; i < WARM_CHILDREN && !stops(); i++) {
                first.add(flown(same.beside(random, WIDTHS[i % WIDTHS.length])));
            }
        }
        List<Flight> best = grown(nearest(first, WARM_PARENTS), WARM_PARENTS, WARM_CHILDREN, random);
        miss = best.isEmpty() ? miss : Math.min(miss, best.get(0).miss);
        tell(best, most, Integer.MAX_VALUE, found);
        boolean lands = !best.isEmpty() && best.get(0).lands();
        if (lands && only && SOONER) {
            sooner(best, most, found, random);
        }
        return lands;
    }

    private void sooner(List<Flight> flights, int most, Consumer<Arrival> found, Random random) {
        Flight least = flights.get(0);
        int stood = stood(least);
        ahead = AHEADS[0];
        long before = this.most;
        this.most = Math.min(before, work + SOONER_WORK);
        List<Flight> first = new ArrayList<Flight>();
        for (Mark mark : marks()) {
            for (int i = 0; mark.ticks < stood && i < SOONER_THROWS && !stops(); i++) {
                Flight like = flights.get(i % flights.size());
                first.add(flown(new Flight(mark.way.until(mark.landings), like.stays, like.heading, like.bend, like.begins, like.lasts, like.slants, like.press).beside(random, WIDTHS[i % WIDTHS.length])));
            }
        }
        tell(grown(nearest(first, WARM_PARENTS), WARM_PARENTS, WARM_CHILDREN, random), most, least.ticks, found);
        this.most = before;
    }

    private int stood(Flight flight) {
        FastPlayer p = origin.copy();
        return run(p, walk(p, flight.way), Integer.MAX_VALUE, flight.way, null);
    }

    private boolean stops() {
        return work > most || stopped.getAsBoolean() || cold && landed.isEmpty() && !known.get().isEmpty();
    }

    List<Arrival> landings(int most) {
        List<Arrival> out = new ArrayList<Arrival>();
        landings(most, out::add);
        out.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
        return out;
    }

    void landings(int most, Consumer<Arrival> found) {
        if (warm(most, found) || only) {
            return;
        }
        cold = known.get().isEmpty();
        soon = SOON && !tiny ? found : null;
        search(most, found);
        soon = null;
        if (cold && landed.isEmpty() && !stopped.getAsBoolean() && !known.get().isEmpty()) {
            cold = false;
            warm(most, found);
        }
    }

    private void search(int most, Consumer<Arrival> found) {
        Random random = new Random(seed);
        long began = WorkClock.nanos();
        List<Flight> best = new ArrayList<Flight>();
        for (int i = 0; i < AHEADS.length && (i == 0 || !best.isEmpty() && !best.get(0).lands() && best.get(0).miss < HOPELESS) && !stops(); i++) {
            ahead = AHEADS[i];
            best = flights(marks(), random);
        }
        miss = best.isEmpty() ? miss : best.get(0).miss;
        tell(best, most, Integer.MAX_VALUE, found);
        for (int i = 0; i < again && miss == 0.0 && WorkClock.nanos() - began < AGAIN_NANOS && !stops(); i++) {
            int least = best.get(0).ticks;
            price *= 2.0;
            List<Flight> all = flights(marks(), random);
            tell(all, most, least, found);
            all.addAll(best);
            best = nearest(all, tiny ? QUICK_PARENTS : PARENTS);
        }
    }

    private void tell(List<Flight> flights, int most, int under, Consumer<Arrival> found) {
        for (Flight flight : nearest(flights, most)) {
            if (flight.lands() && flight.ticks < under) {
                landed.add(flight);
                FastPlayer p = origin.copy();
                fly(p, flight, null);
                found.accept(new Arrival(Arrays.copyOf(keys, flight.ticks), Arrays.copyOf(yaws, flight.ticks), p));
            }
        }
    }

    private List<Flight> flights(List<Mark> marks, Random random) {
        List<Flight> best = new ArrayList<Flight>();
        for (Mark mark : marks) {
            for (int i = 0; i < (aloft ? ALOFT_THROWS : 1) * (tiny ? QUICK_THROWS : THROWS) && !stops(); i++) {
                double heading = Angles.deg(Math.atan2(mark.x - target[0], target[1] - mark.z)) + WIDE * random.nextGaussian();
                best.add(flown(new Flight(mark.way.until(mark.landings), random.nextInt(3), heading, WIDE * random.nextGaussian(), random.nextInt(LATEST), 1 + random.nextInt(LONGEST_BEND), random.nextBoolean(), PRESS * Math.exp(random.nextGaussian()))));
            }
        }
        return grown(nearest(best, tiny ? QUICK_PARENTS : PARENTS), tiny ? QUICK_PARENTS : PARENTS, tiny ? QUICK_CHILDREN : CHILDREN, random);
    }

    private List<Flight> grown(List<Flight> first, int parents, int children, Random random) {
        List<Flight> best = first;
        int landed = 0;
        double least = Double.POSITIVE_INFINITY;
        int idle = 0;
        for (int round = 0; round < FLIGHT_ROUNDS && landed < after && idle < MOST_IDLE && !best.isEmpty() && best.get(0).miss < HOPELESS && !stops(); round++) {
            double before = best.get(0).miss;
            List<Flight> more = new ArrayList<Flight>(best);
            int lands = STRIDES ? landing(best) : 0;
            int pairs = lands < LEAST_PAIRS ? best.size() : lands;
            double most = lands < LEAST_PAIRS ? 1.0 : STRIDE;
            for (Flight flight : best) {
                for (int i = 0; i < children; i++) {
                    boolean steps = i % 2 == 0;
                    more.add(flown(steps ? flight.beside(random, WIDTHS[i / 2 % WIDTHS.length]) : flight.along(best.get(random.nextInt(pairs)), best.get(random.nextInt(pairs)), most * random.nextDouble())));
                }
            }
            best = nearest(more, parents);
            landed = !best.get(0).lands() ? 0 : best.get(0).value() < least - GAINED ? 1 : landed + 1;
            if (landed == 1 && soon != null) {
                Consumer<Arrival> found = soon;
                soon = null;
                tell(best, 1, Integer.MAX_VALUE, found);
            }
            least = landed == 1 ? best.get(0).value() : least;
            idle = best.get(0).lands() || before - best.get(0).miss > LEAST_GAIN * before ? 0 : idle + 1;
        }
        return best;
    }

    private static int landing(List<Flight> best) {
        int lands = 0;
        while (lands < best.size() && best.get(lands).lands()) {
            lands++;
        }
        return lands;
    }

    private static List<Flight> nearest(List<Flight> flights, int most) {
        flights.sort((a, b) -> Double.compare(a.value(), b.value()));
        List<Flight> out = new ArrayList<Flight>();
        Map<Object, Integer> known = new HashMap<Object, Integer>();
        for (int i = 0; i < flights.size() && out.size() < most; i++) {
            Flight flight = flights.get(i);
            Object place = Arrays.<Object>asList(Math.round(flight.way.edge[0]), Math.round(flight.way.edge[1]), flight.way.landings);
            if (known.merge(place, 1, Integer::sum) <= (STRIDES && flight.lands() ? LANDED_ALIKE : MOST_ALIKE)) {
                out.add(flight);
            }
        }
        return out;
    }

    static boolean steps(FastPlayer p, AABB top, double away, FastWorld world) {
        if (!STEPS || !p.onGround || p.posY < top.min.y + SAME || p.posY > top.min.y + STEP_UP || away > STEP_AWAY) {
            return false;
        }
        FastPlayer still = p.copy();
        Movement189.on(world).tick(still, 0);
        return still.posY < p.posY;
    }

    private Flight flown(Flight flight) {
        double[] miss = {Double.POSITIVE_INFINITY, 0.0};
        int ticks = fly(origin.copy(), flight, miss);
        flight.miss = ticks > 0 ? 0.0 : Math.max(SAME, miss[0]);
        flight.ticks = Math.abs(ticks);
        flight.hung = miss[1];
        return flight;
    }

    private int fly(FastPlayer p, Flight flight, double[] miss) {
        int ticks = walk(p, flight.way);
        if (ticks < 0) {
            return -keys.length;
        }
        ticks = run(p, ticks, Integer.MAX_VALUE, flight.way, null);
        if (ticks < 0) {
            return -keys.length;
        }
        double low = Math.min(p.posY, region.min.y) - DEEP;
        int stays = raised ? 0 : aloft ? -1 : flight.stays;
        boolean above = false;
        double before = Double.POSITIVE_INFINITY;
        float held = Float.NaN;
        int holds = RUN;
        for (int i = 0; i < MOST_FLIGHT && ticks < keys.length; i++) {
            boolean jumps = i == stays && p.onGround;
            boolean slants = flight.slants && !jumps && Float.isNaN(held);
            float yaw = Float.isNaN(held) ? flight.yaw(i - stays) : held;
            float wall = climb(p, ticks, p.collidedHorizontally ? Math.min(flight.press, AT_WALL) : flight.press);
            boolean climbs = i > stays && !Float.isNaN(wall);
            if (climbs) {
                if (miss != null && outside(p) < REACH) {
                    miss[1] += p.collidedHorizontally ? 0.0 : gap(p, ticks);
                    miss[0] = Math.min(miss[0], p.collidedHorizontally ? HELD * (1.0 + Math.max(0.0, region.min.y - p.posY)) : HELD + CAUGHT * (1.0 + gap(p, ticks)));
                }
                int side = side(wall, ticks);
                int sneaks = p.collidedHorizontally || p.posY - MovementRules.LADDER_FALL >= Math.floor(p.posY) ? 0 : FastMovement.SNEAK;
                held = wall + side * SLANT;
                holds = SIDES[side + 3] | FastMovement.SPRINT;
                tick(p, ticks++, holds | sneaks, held);
            } else {
                tick(p, ticks++, jumps ? RUN | FastMovement.JUMP : slants ? RUN | FastMovement.A : holds, slants ? yaw + SLANT : yaw);
            }
            if (i <= stays) {
                if (i < stays && !p.onGround) {
                    return -keys.length;
                }
                continue;
            }
            double away = outside(p);
            double under = Math.max(0.0, region.min.y - p.posY);
            double late = Math.max(0.0, LATE * (ticks - last));
            if (miss != null && !CROSSING) {
                miss[0] = Math.min(miss[0], away + under + late);
            } else if (miss != null) {
                boolean over = p.posY > region.min.y + SAME;
                if (p.onGround) {
                    miss[0] = Math.min(over || above ? Double.POSITIVE_INFINITY : miss[0], away + late + Math.abs(p.posY - region.min.y));
                } else if (over) {
                    miss[0] = above ? miss[0] : Double.POSITIVE_INFINITY;
                } else {
                    miss[0] = Math.min(miss[0], above ? before : away + under + late);
                }
                above = over;
                before = outside(p, CELL) + late;
            }
            if (p.onGround) {
                if (away < CELL && p.motionY < needed && Math.abs(p.posY - region.min.y) < SAME) {
                    if (miss != null) {
                        miss[0] = WEAK * (1.0 + needed - p.motionY);
                    }
                    return -ticks;
                }
                boolean lands = away < CELL && Math.abs(p.posY - region.min.y) < SAME || needed == Double.NEGATIVE_INFINITY && steps(p, region, away, worlds.apply(ticks));
                return lands ? ticks : -ticks;
            }
            if (p.posY < low) {
                return -ticks;
            }
        }
        return -ticks;
    }

    private List<Mark> marks() {
        if (aloft) {
            Way way = new Way(target, CLOSEST, target, 0, false, 0, -1);
            return Collections.singletonList(new Mark(way, 0, 0, origin, 0.0));
        }
        List<double[]> edges = edges();
        List<Mark> marks = marks(edges);
        if (marks.isEmpty() && SHORT) {
            marks = standing(turns());
        }
        if (thin) {
            List<double[]> direct = points(EDGE_GRID);
            if (NEARS && direct.size() > MOST_DIRECT) {
                direct.sort((a, b) -> Double.compare(away(a), away(b)));
                direct = new ArrayList<double[]>(direct.subList(0, MOST_DIRECT));
            }
            direct.add(new double[]{origin.posX, origin.posZ});
            marks.addAll(standing(direct));
        }
        Random random = new Random(marks.size() + Double.hashCode(price));
        List<Mark> best = apart(marks, tiny ? QUICK_ROOTS : ROOTS);
        for (int round = 0; round < (tiny ? QUICK_ROUNDS : ROUNDS) && !stops(); round++) {
            List<Mark> more = new ArrayList<Mark>(best);
            for (Mark mark : best) {
                for (int i = 0; i < (tiny ? QUICK_CHILDREN : CHILDREN); i++) {
                    Way way = mark.way.beside(random, BESIDE * (VEERS && i % 4 == 3 ? FARTHER : 1.0));
                    FastPlayer p = origin.copy();
                    int ticks = walk(p, way);
                    if (ticks >= 0 && mark.landings == 0) {
                        stands(way, ticks, p, more);
                    } else if (ticks >= 0) {
                        run(p, ticks, Integer.MAX_VALUE, way, more);
                    }
                }
            }
            best = apart(more, tiny ? QUICK_ROOTS : ROOTS);
        }
        return best;
    }

    private List<Mark> standing(List<double[]> turns) {
        List<Mark> marks = new ArrayList<Mark>();
        for (double[] turn : turns) {
            for (double brake : NEARS && stops() ? NONE : BRAKES) {
                FastPlayer p = origin.copy();
                Way way = new Way(turn, brake, turn, 0, false, NEVER, -1);
                int ticks = walk(p, way);
                if (ticks >= 0) {
                    stands(way, ticks, p, marks);
                }
            }
        }
        return marks;
    }

    private void stands(Way way, int ticks, FastPlayer p, List<Mark> marks) {
        double away = Math.max(SAME, away(new double[]{p.posX, p.posZ}));
        double speed = ((target[0] - p.posX) * p.motionX + (target[1] - p.posZ) * p.motionZ) / away;
        if (p.onGround && on(p) && speed > SLOWEST) {
            marks.add(new Mark(way, 0, ticks, p, -away(new double[]{p.posX + ahead * p.motionX, p.posZ + ahead * p.motionZ}) - price * TICK * AHEADS[0] * AHEADS[0] / (ahead * ahead) * ticks));
        }
    }

    private List<Mark> marks(List<double[]> edges) {
        List<Mark> marks = new ArrayList<Mark>();
        for (double[] turn : turns()) {
            for (double brake : BRAKES) {
                int leap = leap(turn, brake);
                FastPlayer p = origin.copy();
                int ticks = walk(p, new Way(turn, brake, turn, 0, false, NEVER, leap));
                for (double[] edge : ticks < 0 || stops() ? new ArrayList<double[]>() : edges) {
                    if (Far.of(edge[0] - p.posX, edge[1] - p.posZ) < LEAST_RUN) {
                        continue;
                    }
                    for (int wait = 0; wait <= LONGEST_WAIT; wait++) {
                        run(p.copy(), ticks, Integer.MAX_VALUE, new Way(turn, brake, edge, wait, wait % 2 == 1, NEVER, leap), marks);
                    }
                }
            }
        }
        return marks;
    }

    private List<Mark> apart(List<Mark> marks, int most) {
        marks.sort((a, b) -> Double.compare(b.value, a.value));
        List<Mark> chosen = new ArrayList<Mark>();
        Map<Long, Integer> lanes = new HashMap<Long, Integer>();
        for (int each = 1; each <= most && chosen.size() < most; each++) {
            int before = chosen.size();
            for (int i = 0; i < marks.size() && chosen.size() < most; i++) {
                Mark mark = marks.get(i);
                if (lanes.getOrDefault(lane(mark), 0) < each && chosen.stream().noneMatch(mark::alike)) {
                    lanes.merge(lane(mark), 1, Integer::sum);
                    chosen.add(mark);
                }
            }
            if (chosen.size() == before) {
                break;
            }
        }
        return chosen;
    }

    private long lane(Mark mark) {
        double x = 0.0;
        double z = 0.0;
        for (AABB top : tops) {
            x += (top.min.x + top.max.x) / 2.0 / tops.size();
            z += (top.min.z + top.max.z) / 2.0 / tops.size();
        }
        double away = Math.max(SAME, Far.of(target[0] - x, target[1] - z));
        return Math.round(((target[0] - x) * (mark.z - z) - (target[1] - z) * (mark.x - x)) / away / LANE);
    }

    private void tick(FastPlayer p, int tick, int key, float yaw) {
        keys[tick] = key;
        yaws[tick] = yaw;
        p.yaw = yaw;
        movement.world(worlds.apply(tick));
        movement.tick(p, key);
        work++;
    }

    private double outside(FastPlayer p) {
        return outside(p, 0.0);
    }

    private double outside(FastPlayer p, double inset) {
        return Far.of(Math.max(0.0, Math.max(region.min.x + inset - p.posX, p.posX - region.max.x + inset)), Math.max(0.0, Math.max(region.min.z + inset - p.posZ, p.posZ - region.max.z + inset)));
    }

    private double gap(FastPlayer p, int tick) {
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        BlockKind kind = worlds.apply(tick).at(x, (int) Math.floor(p.posY), z);
        double onX = Math.max(kind.boxes[0] + x - p.posX, p.posX - kind.boxes[3] - x);
        double onZ = Math.max(kind.boxes[2] + z - p.posZ, p.posZ - kind.boxes[5] - z);
        return Math.max(0.0, Math.max(onX, onZ));
    }

    private float climb(FastPlayer p, int tick, double press) {
        BlockKind kind = worlds.apply(tick).at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ));
        if (!kind.has(BlockKind.LADDER) || kind.boxCount == 0) {
            return Float.NaN;
        }
        double x = (kind.boxes[0] + kind.boxes[3]) / 2.0 - 0.5;
        double z = (kind.boxes[2] + kind.boxes[5]) / 2.0 - 0.5;
        double away = Math.max(SAME, Far.of(x, z));
        double along = (x * p.motionX + z * p.motionZ) / away;
        double sideX = p.motionX - along * x / away;
        double sideZ = p.motionZ - along * z / away;
        return (float) Angles.deg(Math.atan2(sideX - press * x / away, press * z / away - sideZ));
    }

    private int side(float heading, int ticks) {
        int best = 0;
        for (int side = -3; side <= 4 && ticks > 0; side++) {
            if (Math.abs(turned(heading + side * SLANT - yaws[ticks - 1])) < Math.abs(turned(heading + best * SLANT - yaws[ticks - 1]))) {
                best = side;
            }
        }
        return best;
    }

    private static float turned(float degrees) {
        return degrees - 360.0F * Math.round(degrees / 360.0F);
    }

    private static float toward(FastPlayer p, double[] at) {
        return (float) Angles.deg(Math.atan2(p.posX - at[0], at[1] - p.posZ));
    }

    private int leap(double[] turn, double brake) {
        int walked = walk(origin.copy(), new Way(turn, brake, turn, 0, false, NEVER, -1));
        int least = walked < 0 ? Integer.MAX_VALUE : walked - LEAP_GAIN + 1;
        int best = -1;
        for (int leap = 0; leap <= MOST_LEAP; leap++) {
            int ticks = leaps(origin.copy(), turn, brake, leap, Integer.MAX_VALUE, turn);
            if (ticks >= 0 && ticks < least) {
                least = ticks;
                best = leap;
            }
        }
        return best;
    }

    private int leaps(FastPlayer p, double[] to, double brake, int leap, int veer, double[] edge) {
        boolean leapt = false;
        for (int t = 0; t < MOST_WAY; t++) {
            if (leapt && p.onGround && (t > veer || Far.of(to[0] - p.posX, to[1] - p.posZ) < brake)) {
                return t;
            }
            boolean jumps = t == leap && p.onGround;
            leapt |= jumps;
            if (t >= leap && !leapt) {
                return -1;
            }
            tick(p, t, jumps ? RUN | FastMovement.JUMP : RUN, toward(p, t >= veer ? edge : to));
            if (p.posY < Math.min(origin.posY, lowest) - SAME && !on(p)) {
                return -1;
            }
        }
        return -1;
    }

    private int walk(FastPlayer p, Way way) {
        if (aloft) {
            return 0;
        }
        if (way.leap >= 0) {
            return leaps(p, way.turn, way.brake, way.leap, way.veer < 0 ? Integer.MAX_VALUE : way.leap + way.veer, way.edge);
        }
        int t = 0;
        way.corners = way.corners == null ? corners(way.turn) : way.corners;
        for (double[] corner : way.corners) {
            t = walk(p, t, corner, ROUND_CORNER);
            if (t < 0) {
                return -1;
            }
        }
        return walk(p, t, way.turn, way.brake);
    }

    private int walk(FastPlayer p, int from, double[] to, double brake) {
        for (int t = from; t < MOST_WAY; t++) {
            if (Far.of(to[0] - p.posX, to[1] - p.posZ) < brake) {
                return t;
            }
            tick(p, t, RUN, toward(p, to));
            if (p.posY < Math.min(origin.posY, lowest) - SAME && !on(p)) {
                return -1;
            }
        }
        return -1;
    }

    private List<double[]> corners(double[] to) {
        int nearest = -1;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < grounds.size(); i++) {
            double[] at = grounds.get(i);
            double off = parents[i] == NEVER ? least : squared(at[0] - to[0], at[1] - to[1]);
            if (off < least) {
                least = off;
                nearest = i;
            }
        }
        if (nearest < 0) {
            return Collections.emptyList();
        }
        List<double[]> known = pulled.get(nearest);
        if (known == null) {
            known = pulled(nearest);
            pulled.put(nearest, known);
        }
        return known;
    }

    private List<double[]> pulled(int last) {
        LinkedList<double[]> path = new LinkedList<double[]>();
        for (int i = last; i >= 0; i = parents[i]) {
            path.addFirst(grounds.get(i));
        }
        List<double[]> out = new ArrayList<double[]>();
        double[] at = {origin.posX, origin.posZ};
        for (int i = 1; i < path.size(); i++) {
            if (!straight(at, path.get(i))) {
                at = path.get(i - 1);
                out.add(at);
            }
        }
        return out;
    }

    private void explore() {
        for (double[] at : points(GRID)) {
            if (RouteChainKick.free(worlds.apply(0), at[0], at[2], at[1])) {
                grounds.add(at);
            }
        }
        if (grounds.size() > MOST_GROUNDS) {
            grounds.sort((a, b) -> Double.compare(squared(a[0] - origin.posX, a[1] - origin.posZ), squared(b[0] - origin.posX, b[1] - origin.posZ)));
            grounds.subList(MOST_GROUNDS, grounds.size()).clear();
        }
        parents = new int[grounds.size()];
        double[] ways = new double[grounds.size()];
        boolean[] done = new boolean[grounds.size()];
        for (int i = 0; i < parents.length; i++) {
            double away = Far.of(grounds.get(i)[0] - origin.posX, grounds.get(i)[1] - origin.posZ);
            parents[i] = away < 2.0 * GRID ? START : NEVER;
            ways[i] = away < 2.0 * GRID ? away : Double.POSITIVE_INFINITY;
        }
        for (int next = least(ways, done); next >= 0; next = least(ways, done)) {
            done[next] = true;
            double[] at = grounds.get(next);
            for (int i = 0; i < parents.length; i++) {
                double[] to = grounds.get(i);
                if (done[i] || Math.abs(to[0] - at[0]) >= 1.6 * GRID || Math.abs(to[1] - at[1]) >= 1.6 * GRID) {
                    continue;
                }
                double step = Far.of(to[0] - at[0], to[1] - at[1]);
                if (step < 1.6 * GRID && ways[next] + step < ways[i]) {
                    ways[i] = ways[next] + step;
                    parents[i] = next;
                }
            }
        }
    }

    private static double squared(double x, double z) {
        return x * x + z * z;
    }

    private static int least(double[] ways, boolean[] done) {
        int best = -1;
        for (int i = 0; i < ways.length; i++) {
            if (!done[i] && ways[i] < Double.POSITIVE_INFINITY && (best < 0 || ways[i] < ways[best])) {
                best = i;
            }
        }
        return best;
    }

    private boolean straight(double[] from, double[] to) {
        int steps = (int) Math.ceil(Far.of(to[0] - from[0], to[1] - from[1]) / STEP);
        for (int i = 1; i < steps; i++) {
            double x = from[0] + (to[0] - from[0]) * i / steps;
            double z = from[1] + (to[1] - from[1]) * i / steps;
            double y = level(x, z);
            if (Double.isNaN(y) || !RouteChainKick.free(worlds.apply(0), x, y, z)) {
                return false;
            }
        }
        return true;
    }

    private int run(FastPlayer p, int from, int until, Way way, List<Mark> marks) {
        if (way.landings == 0) {
            return from;
        }
        double[] edge = way.edge;
        double low = Math.min(p.posY, lowest);
        int stood = 0;
        int landings = 0;
        float yaw = toward(p, edge);
        double aheadX = target[0] - edge[0];
        double aheadZ = target[1] - edge[1];
        double away = Math.max(SAME, Far.of(aheadX, aheadZ));
        for (int t = from; t < Math.min(until, from + MOST_RUN); t++) {
            yaw = Far.of(edge[0] - p.posX, edge[1] - p.posZ) < CLOSE ? yaw : toward(p, edge);
            boolean jumps = p.onGround && stood++ >= way.wait;
            tick(p, t, jumps ? RUN | FastMovement.JUMP : way.slants ? RUN | FastMovement.A : RUN, !jumps && way.slants ? yaw + SLANT : yaw);
            if (p.posY < low - SAME && !on(p)) {
                return -1;
            }
            if (p.onGround && on(p) && t > from) {
                if (++landings == way.landings) {
                    return t + 1;
                }
                double speed = (aheadX * p.motionX + aheadZ * p.motionZ) / away;
                if (marks != null && speed > SPEED) {
                    marks.add(new Mark(way, landings, t + 1, p, -away(new double[]{p.posX + ahead * p.motionX, p.posZ + ahead * p.motionZ}) - price * TICK * AHEADS[0] * AHEADS[0] / (ahead * ahead) * (t + 1)));
                }
            }
        }
        return -1;
    }

    private boolean on(FastPlayer p) {
        return on(p.posX, p.posY, p.posZ);
    }

    private boolean on(double x, double y, double z) {
        for (AABB top : tops) {
            if (Math.abs(top.min.y - y) < SAME && x >= top.min.x - RIM && x <= top.max.x + RIM && z >= top.min.z - RIM && z <= top.max.z + RIM) {
                return true;
            }
        }
        return false;
    }

    private double level(double x, double z) {
        double out = Double.NaN;
        for (AABB top : tops) {
            if (on(x, top.min.y, z) && !(top.min.y < out)) {
                out = top.min.y;
            }
        }
        return out;
    }

    private List<double[]> points(double grid) {
        List<double[]> out = new ArrayList<double[]>();
        for (AABB top : tops) {
            for (double x : along(top.min.x + INSET, top.max.x - INSET, grid)) {
                for (double z : along(top.min.z + INSET, top.max.z - INSET, grid)) {
                    out.add(new double[]{x, z, top.min.y});
                }
            }
        }
        return out;
    }

    private static double[] along(double low, double high, double grid) {
        int steps = (int) Math.max(1.0, Math.ceil((high - low) / grid));
        double[] out = new double[steps + 1];
        for (int i = 0; i <= steps; i++) {
            out[i] = low + (high - low) * i / steps;
        }
        return out;
    }

    private double away(double[] at) {
        return Far.of(at[0] - target[0], at[1] - target[1]);
    }

    private List<double[]> thinned(List<double[]> all, int quick) {
        if (!thin || all.size() <= quick) {
            return all;
        }
        List<double[]> out = new ArrayList<double[]>();
        for (int i = 0; i < quick; i++) {
            out.add(all.get(i * all.size() / quick));
        }
        return out;
    }

    private List<double[]> turns() {
        List<double[]> out = points(GRID);
        double least = out.stream().mapToDouble(this::away).min().orElse(0.0);
        out.removeIf(at -> away(at) > least + LONGEST);
        out.sort((a, b) -> Double.compare(away(b), away(a)));
        return thinned(out.subList(0, Math.min(MOST_TURNS, out.size())), QUICK_TURNS);
    }

    private List<double[]> edges() {
        List<double[]> out = points(EDGE_GRID);
        out.sort((a, b) -> Double.compare(away(a), away(b)));
        double least = out.isEmpty() ? 0.0 : away(out.get(0));
        out.removeIf(at -> away(at) > least + EDGE);
        return thinned(out.subList(0, Math.min(MOST_EDGES, out.size())), QUICK_EDGES);
    }
}
