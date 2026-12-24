package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleBinaryOperator;
import java.util.function.IntFunction;

final class RouteChainKick {

    static final double KICK = 0.30000001192092896D;
    private static final double FEET_IN = 0.4000000059604645D + 0.001D;
    private static final double HEAD_IN = MovementRules.HEIGHT - FEET_IN;
    private static final double SIDE_IN = MovementRules.HALF_WIDTH - 0.001D;
    private static final double SWIM_UP = 0.03999999910593033D;
    static final double NEVER = 1.0e6;
    private static final double AFTER_KICK = 12.0;
    private static final double FARTHEST = 4.0;
    private static final double HALF = 0.5;
    private static final double STEP = 0.6000000238418579D;
    private static final double BAND = 0.2;
    private static final double RUN = 0.3;
    private static final double DRIFT = 0.1;
    private static final double CARRY = 4.0;
    private static final double LEAP = 0.327;
    private static final double GRIP = 0.546;
    private static final double STRIDE = 0.127;
    private static final int RUNS = 8;
    private static final int SHARES = 4;
    private static final int HALVES = 8;
    private static final double LATE = 10.0;
    private static final double HASTE = 40.0;
    private static final double STAND = 1.0;
    private static final double EDGE = 1.0e-4;
    private static final double PIECE = 0.25;
    private static final double JUMP_HIGH = 1.3;
    private static final double TAKEOFF = 9.0;
    private static final double GRID = 0.1;
    private static final double PUSH = 0.1;
    private static final double SLIP = 0.08;
    private static final double MARGIN = 5.0;
    private static final int AHEAD = 26;
    private static final int FAR = 40;
    private static final long SECOND_WORK = 1_250_000L;
    private static final int PACES = 121;
    private static final double PACE = 0.005;
    private static final double NARROW = 0.05;
    private static final int LEVELS = 320;
    private static final int SPEEDS = 97;
    private static final double FINE = 0.01;
    private static final double FASTEST = 0.6;
    private static final int DOTS = 16;
    private static final double CROSSING = 0.24;
    private static final double EVEN = 10.0;
    private static final double SWIMMING = 0.12;
    private static final double JUMP_FAR = 4.5;
    private static final double SINKING = 0.4;
    private static final double CELLS = 16.0;
    private static final int CROWD = 6;
    private static final double BEHIND = 8.0;
    private static final double SPARE = 2.0;
    private static final int WIDE = 2;
    private static final int DROPS = 4;
    private static final boolean WADES = !"false".equals(System.getProperty("pkc.route.chainWades"));
    private static final int TALL = 2;
    private static final boolean LEAN = "true".equals(System.getProperty("pkc.route.chainLeanSwims"));
    private static final int[] LEAN_ROOM = {3, 10, 20, 3, 15, 20};
    private static final int[] LEAN_DIVE = {10, 10, 10, 5, 20, 20};
    private static final double LEAN_MOST = 20.0;
    private static final int LEAN_PARTS = 40;
    private static final double LEAN_GROUND = 7.0;
    private static final double LEAN_DRY = 12.0;
    private static final int LEAN_TICKS = 20;
    private static final double RUN_IN = 0.1;
    private static final double DRIFTS = 14.0;
    private static final double DRIFTS_DRY = 8.0;
    private static final double DRIFTS_FAR = 30.0;
    private static final double SOONEST = 2.5;
    private static final double TOUCH = 0.02;
    private static final double QUICKER = 5.0;
    private static final int SEEN = 8;
    private static final int MOST_POOLS = 3;
    private static final int MOST_KNOWN = 8;
    private static final int ALIKE = 8;
    private static final int LATER = 4;
    private static final double SPRING_PUSH = 0.0548;
    private static final double SPRING_DRAG = 0.728;
    private static final double SLACK_TICKS = 1.0e-6;
    private static final double TIGHT = 2.0;
    private static final double SPARE_ROOM = 0.5;
    private static final double MOST_TIGHT = 8.0;
    private static final int MOST_ENDS = 24;
    private static final int LONGER = 36;
    private static final int ROOM = 18;
    private static final int BESIDE = 200;
    private static final int BESIDE_CROWD = 3;
    private static final int LEADS = 8;
    private static final double BESIDE_ROOM = 3.0;
    private static final double PLACE_TICKS = 4.0;
    private static final double SPEED_TICKS = 10.0;
    private static final int FEW = 8;
    private static final int PART = 16;
    private static final int MOST_TAKEOFFS = 200_000;
    private static final double PLACES = 50.0;
    private static final double HEIGHTS = 16.0;
    private static final double SPEED_GRID = 100.0;
    private static final double SPARES = 16.0;
    private static final double GAINS = 32.0;
    private static final int SIDES = 4;
    private static final double[] FAN = {-9.0, -3.0, 3.0, 9.0};
    private static final double SEEN_PLACES = 100.0;
    private static final double SEEN_HEIGHTS = 200.0;
    private static final double SEEN_SPEEDS = 200.0;
    private static final double SEEN_PUSHES = 10000.0;
    private static final long MIX = 0x9E3779B97F4A7C15L;
    private static final int MOST_ESTIMATES = 1000000;
    private static final double SLACK = Double.parseDouble(System.getProperty("pkc.kick.slack", "1000000"));
    private static final int STAGES = 6;
    private static final int GROUPS = 5;
    private static final int GROUNDED = 4;
    private static final int BEYOND = 5;
    private static final int BOTH = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    private static final int FORWARD = FastMovement.W | FastMovement.SPRINT;

    private static final int[] SLIPS = {0, -1, 1};
    private static final Spot[] NONE = new Spot[0];

    private final FastWorld[] worlds;
    private final FastPlayer from;
    private final RouteGoal goal;
    private final AABB region;
    private final int full;
    private int cap;
    private final int turns;
    private final double[] place;
    private final double fall;
    private final List<double[]> beyond;
    private final double rim;
    private List<double[]> pools = new ArrayList<double[]>();
    private List<Spot> kicks = new ArrayList<Spot>();
    private List<double[]> posts = new ArrayList<double[]>();
    private Map<List<Object>, float[]> tables = new ConcurrentHashMap<List<Object>, float[]>();
    private List<Way> ways = new ArrayList<Way>();
    private Map<double[], Way> shores = new ConcurrentHashMap<double[], Way>();
    private Map<Integer, Spot[]> bands = new HashMap<Integer, Spot[]>();
    private Shelf[] shelves = new Shelf[0];
    private Shelf shelf;
    private int walks;
    private double walked;
    private double pace;
    private double way;
    private Side[] sides = new Side[0];
    private Spot[] walls = NONE;
    private int lowest;
    private List<double[]> ladders = new ArrayList<double[]>();
    private final Movement189 movement;
    private final double[] aimed = new double[2];
    private final double[] after = new double[2];
    private final double[] entry = new double[2];
    private final Node leaping = new Node();
    private List<Node> layer;
    private int tick;
    private int until;
    private double hoped = NEVER;
    private double hopeful = NEVER;
    private boolean over;
    private long helped;
    private long work;
    private final double[] nows = new double[LEAN_TICKS];
    boolean quick;
    boolean twice = true;
    int more;
    boolean loose;
    double phase;
    private int room = ROOM;
    private int ashore;
    private FastPlayer[] guide = new FastPlayer[0];
    private int[] guideKeys;
    private float[] guideYaws;
    private Node guided;
    private boolean exact;
    RouteChainCrew crew;
    private final ArrayDeque<RouteChainKick> helpers = new ArrayDeque<RouteChainKick>();
    private double first;
    private double bottom;
    private int[] clearFrom;
    private int[] clearSize;
    private boolean[] clear;
    private AtomicReferenceArray<double[]> solid;
    private Map<Long, double[]> takeoffs = new ConcurrentHashMap<Long, double[]>();
    private Map<Long, double[]> estimates = new ConcurrentHashMap<Long, double[]>();
    private double[] only;
    private final Map<List<Object>, RouteChainKick> known;
    private double wetLow;
    private double wetHigh;
    private double latest = NEVER;
    private double[] limits = {NEVER, NEVER, NEVER, NEVER};

    RouteChainKick(FastWorld[] worlds, FastPlayer from, RouteGoal goal, int cap, int turns) {
        this(worlds, from, goal, cap, turns, new ConcurrentHashMap<List<Object>, RouteChainKick>());
    }

    RouteChainKick(FastWorld[] worlds, FastPlayer from, RouteGoal goal, int cap, int turns, Map<List<Object>, RouteChainKick> known) {
        this.worlds = worlds;
        this.from = from;
        this.goal = goal;
        this.region = goal.region();
        this.fall = goal instanceof RouteChain.Landing ? ((RouteChain.Landing) goal).fall : 0.0;
        this.rim = goal instanceof RouteChain.Landing ? ((RouteChain.Landing) goal).rim : 0.0;
        this.beyond = goal instanceof RouteChain.Landing ? ((RouteChain.Landing) goal).beyond : Collections.<double[]>emptyList();
        this.full = cap;
        this.cap = cap;
        this.turns = turns;
        this.place = new double[]{region.min.x + EDGE, region.max.x - EDGE, region.min.y, region.max.y, region.min.z + EDGE, region.max.z - EDGE};
        this.movement = Movement189.on(worlds[0]);
        this.exact = fall > 0.0;
        this.known = known;
        looks();
    }

    private RouteChainKick(RouteChainKick by) {
        this.worlds = new FastWorld[]{by.worlds[0]};
        this.from = by.from;
        this.goal = by.goal;
        this.region = by.region;
        this.fall = by.fall;
        this.rim = by.rim;
        this.beyond = by.beyond;
        this.full = by.full;
        this.cap = by.cap;
        this.turns = by.turns;
        this.place = by.place;
        this.movement = Movement189.on(worlds[0]);
        this.exact = by.exact;
        this.known = null;
        look();
    }

    private void looks() {
        List<Object> spot = spot();
        RouteChainKick seen = known.get(spot);
        if (seen == null) {
            seen = new RouteChainKick(this);
            if (known.size() >= MOST_KNOWN) {
                known.clear();
            }
            known.put(spot, seen);
        }
        sees(seen);
        work += seen.work;
    }

    private List<Object> spot() {
        List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(worlds[0], exact, fall, rim, region.min.x, region.min.y, region.min.z, region.max.x, region.max.y, region.max.z));
        for (int side : around()) {
            out.add(side);
        }
        for (double[] to : beyond) {
            for (double edge : to) {
                out.add(edge);
            }
        }
        return out;
    }

    private int[] around() {
        FastWorld world = worlds[0];
        return new int[]{(int) Math.floor(Math.max(world.minX(), Math.min(from.posX, region.min.x) - MARGIN)), (int) Math.floor(Math.min(world.maxX(), Math.max(from.posX, region.max.x) + MARGIN)),
                (int) Math.floor(Math.max(world.minY(), Math.min(from.posY, region.min.y) - MARGIN)), (int) Math.floor(Math.min(world.maxY(), Math.max(from.posY, region.max.y) + MARGIN)),
                (int) Math.floor(Math.max(world.minZ(), Math.min(from.posZ, region.min.z) - MARGIN)), (int) Math.floor(Math.min(world.maxZ(), Math.max(from.posZ, region.max.z) + MARGIN))};
    }

    private void sees(RouteChainKick seen) {
        pools = seen.pools;
        kicks = seen.kicks;
        posts = seen.posts;
        tables = seen.tables;
        ways = seen.ways;
        shores = seen.shores;
        bands = seen.bands;
        shelves = seen.shelves;
        shelf = seen.shelf;
        sides = new Side[seen.sides.length];
        for (int i = 0; i < sides.length; i++) {
            sides[i] = new Side(seen.sides[i].spot);
        }
        walls = seen.walls;
        lowest = seen.lowest;
        ladders = seen.ladders;
        first = seen.first;
        bottom = seen.bottom;
        clearFrom = seen.clearFrom;
        clearSize = seen.clearSize;
        clear = seen.clear;
        solid = seen.solid;
        wetLow = seen.wetLow;
        wetHigh = seen.wetHigh;
        takeoffs = seen.takeoffs;
    }

    boolean possible() {
        return !kicks.isEmpty() && !ladders.isEmpty();
    }

    boolean chained() {
        return kicks.stream().anyMatch(kick -> kick.chained != null && kick.rise == kick.chained);
    }

    boolean dives() {
        return fall > 0.0;
    }

    long work() {
        return work;
    }

    int tick() {
        return tick;
    }

    String seen() {
        StringBuilder out = new StringBuilder();
        for (double[] pool : pools) {
            out.append("\npool ").append(Arrays.toString(pool));
        }
        for (Spot kick : kicks) {
            out.append("\nkick ").append(Arrays.toString(kick.rect)).append(" lift ").append(kick.lift).append(" after ").append(kick.after).append(" falling ").append(kick.after(kick.rect[2], -GRID));
        }
        for (double[] ladder : ladders) {
            out.append("\nladder ").append(Arrays.toString(ladder));
        }
        return out.toString();
    }

    private void look() {
        FastWorld world = worlds[0];
        int[] around = around();
        int west = around[0];
        int east = around[1];
        int low = around[2];
        int high = around[3];
        int north = around[4];
        int south = around[5];
        clear(west, low, north, east, high, south);
        Map<Long, TreeSet<Double>> touched = new HashMap<Long, TreeSet<Double>>();
        for (int x = west; x <= east; x++) {
            for (int z = north; z <= south; z++) {
                for (int y = low; y <= high; y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.WATER)) {
                        pool(x, y, z);
                        if (open(world, x, y, z)) {
                            kicks(world, x, y, z, touched);
                        }
                    }
                    if (kind.has(BlockKind.LADDER) && !world.at(x, y - 1, z).has(BlockKind.LADDER)) {
                        int top = y + 1;
                        while (world.at(x, top, z).has(BlockKind.LADDER)) {
                            top++;
                        }
                        ladders.add(hold(kind, x, y, top, z));
                    }
                }
            }
        }
        beside();
        for (double[] ladder : ladders) {
            boolean near = pools.stream().anyMatch(pool -> off(ladder, Math.max(pool[0], Math.min(pool[1], ladder[0])), Math.max(pool[4], Math.min(pool[5], ladder[4]))) < FARTHEST);
            ways.add(near ? new Way(world, ladder, ladder[6] == STAND && drops(pools.stream().mapToDouble(pool -> pool[2]).max().orElse(-NEVER))) : null);
        }
        for (Map.Entry<Long, TreeSet<Double>> e : touched.entrySet()) {
            double wall = (e.getKey() >> 16) / 1000.0;
            boolean alongX = (e.getKey() >> 15 & 1L) == 0L;
            boolean over = (e.getKey() >> 13 & 1L) == 0L;
            double height = ((e.getKey() & 0x1FFFL) + HALF) * BAND;
            double first = NEVER;
            double last = NEVER;
            for (double at : e.getValue()) {
                if (last != NEVER && (!over || (at > last + GRID * 1.5 || at > first + PIECE))) {
                    kick(alongX, over, wall, height, first, last);
                    first = NEVER;
                }
                first = first == NEVER ? at : first;
                last = at;
            }
            kick(alongX, over, wall, height, first, last);
        }
        onwards();
        Map<List<Double>, double[]> same = new LinkedHashMap<List<Double>, double[]>();
        for (Spot kick : kicks) {
            double[] at = kick.rect;
            double[] post = same.computeIfAbsent(Arrays.asList(at[0], at[1], at[4], at[5]), k -> new double[]{at[0], at[1], at[2], NEVER, at[4], at[5]});
            post[2] = Math.min(post[2], at[2]);
            post[3] = Math.min(post[3], kick.after(at[2], -KICK));
        }
        posts.addAll(same.values());
        first = kicks.stream().mapToDouble(kick -> kick.least).min().orElse(0.0) - SPARE * CROSSING;
        bottom = Math.min(region.min.y, Math.min(pools.stream().mapToDouble(pool -> pool[2]).min().orElse(NEVER), ladders.stream().mapToDouble(ladder -> ladder[2]).min().orElse(NEVER))) - 1.0;
        Map<List<Object>, Spot> sides = new LinkedHashMap<List<Object>, Spot>();
        for (Spot kick : kicks) {
            if (kick.lift == -NEVER && kick.pool != null) {
                sides.putIfAbsent(Arrays.<Object>asList(kick.alongX, kick.rect[0], kick.rect[4], System.identityHashCode(kick.pool)), kick);
            }
        }
        walls = sides.values().toArray(NONE);
        sided();
        if (!bands.isEmpty()) {
            lowest = Collections.min(bands.keySet());
        }
        int shelved = bands.isEmpty() ? 0 : Collections.max(bands.keySet()) - lowest + 1;
        shelves = new Shelf[pools.size() + 1];
        for (int p = 0; p <= pools.size(); p++) {
            shelves[p] = new Shelf(p == pools.size() ? null : pools.get(p), shelved);
        }
        shelf = shelves[pools.size()];
        wetLow = pools.stream().mapToDouble(pool -> pool[2]).min().orElse(NEVER);
        wetHigh = pools.stream().mapToDouble(pool -> pool[3]).max().orElse(-NEVER);
    }

    private void sided() {
        Map<List<Object>, Side> same = new LinkedHashMap<List<Object>, Side>();
        for (Spot kick : kicks) {
            if (kick.lift == -NEVER) {
                Side side = same.get(kick.side());
                if (side == null) {
                    side = new Side(kick);
                    kick.side = same.size();
                    same.put(kick.side(), side);
                }
                kick.side = side.spot.side;
            }
        }
        sides = same.values().toArray(new Side[0]);
    }

    private boolean drops(double low) {
        return region.min.y + JUMP_HIGH < low;
    }

    private void beside() {
        double least = FARTHEST;
        double[] stand = null;
        for (double[] pool : pools) {
            int wide = drops(pool[2]) ? DROPS : WIDE;
            double[] rect = {Math.max(region.min.x, pool[0] - wide), Math.min(region.max.x, pool[1] + wide), region.min.y, region.min.y + JUMP_HIGH,
                    Math.max(region.min.z, pool[4] - wide), Math.min(region.max.z, pool[5] + wide), STAND};
            if (rect[0] <= rect[1] && rect[4] <= rect[5]) {
                double apart = off(rect, Math.max(pool[0], Math.min(pool[1], rect[0])), Math.max(pool[4], Math.min(pool[5], rect[4])));
                if (apart < least) {
                    least = apart;
                    stand = rect;
                }
            }
        }
        if (stand != null) {
            ladders.add(stand);
        }
    }

    private void kick(boolean alongX, boolean over, double wall, double y, double first, double last) {
        double a = over ? first - GRID / 2 : first;
        double b = over ? last + GRID / 2 : last;
        double lift = over ? Math.round(y + STEP) - STEP : -NEVER;
        Spot spot = new Spot(alongX ? new double[]{wall, wall, y, y, a, b} : new double[]{a, b, y, y, wall, wall}, alongX, lift);
        for (double[] ladder : ladders) {
            double apart = off(ladder, Math.max(spot.rect[0], Math.min(spot.rect[1], ladder[0])), Math.max(spot.rect[4], Math.min(spot.rect[5], ladder[4])));
            if (ladder[6] == STAND && y > ladder[2] + JUMP_HIGH) {
                spot.after = Math.min(spot.after, dropped(y + 2 * BAND, apart));
            } else if (apart < FARTHEST && ladder[3] > y) {
                spot.after = Math.min(spot.after, AFTER_KICK + apart / DRIFT + Math.max(0.0, ladder[2] - y) / KICK);
            }
        }
        spot.pool = pool(spot);
        spot.runs = fall > 0.0;
        rise(spot);
        kicks.add(spot);
    }

    private double[] pool(Spot spot) {
        for (double[] pool : pools) {
            if (off(pool, (spot.rect[0] + spot.rect[1]) / 2, (spot.rect[4] + spot.rect[5]) / 2) < GRID && spot.rect[2] > pool[2] - BAND && spot.rect[2] < pool[3] + BAND) {
                return pool;
            }
        }
        return null;
    }

    private void onwards() {
        List<Spot> known = new ArrayList<Spot>();
        for (Spot kick : kicks) {
            if (kick.rise != null) {
                kick.soonest();
                known.add(kick);
            }
        }
        for (int hop = 0; hop < MOST_POOLS; hop++) {
            List<Spot> found = new ArrayList<Spot>();
            for (Spot kick : kicks) {
                if (kick.rise == null && kick.pool != null && onward(kick, known)) {
                    found.add(kick);
                }
            }
            for (Spot kick : found) {
                kick.rise = kick.chained;
                kick.soonest();
            }
            known.addAll(found);
        }
        for (int i = kicks.size() - 1; i >= 0; i--) {
            Spot kick = kicks.get(i);
            if (kick.after >= NEVER && kick.rise == null) {
                kicks.remove(i);
                continue;
            }
            kick.least();
            Spot[] same = bands.getOrDefault(band(kick.rect[2]), NONE);
            same = Arrays.copyOf(same, same.length + 1);
            same[same.length - 1] = kick;
            bands.put(band(kick.rect[2]), same);
        }
    }

    private float[] onward(Spot kick, Spot next, Spot other, int ticks, int later, int longer, double lift) {
        return tables.computeIfAbsent(Arrays.<Object>asList(next.rise, other == null ? null : other.rise, ticks, later, longer, lift, kick.pool[2], kick.pool[3]),
                k -> table((y, vy) -> Math.min(flight(y, vy, ticks, next, later), other == null ? NEVER : flight(y, vy, ticks, other, longer)), lift, kick.pool[2], kick.pool[3]));
    }

    private boolean onward(Spot kick, List<Spot> known) {
        Spot to = null;
        int ticks = AHEAD;
        int wading = 0;
        double least = NEVER;
        double x = (kick.rect[0] + kick.rect[1]) / 2;
        double z = (kick.rect[4] + kick.rect[5]) / 2;
        for (Spot other : known) {
            double apart = off(other.rect, x, z);
            if (other.pool == kick.pool || apart >= FARTHEST) {
                continue;
            }
            int flight = flown(across(other.pool, x, z), CROSSING);
            double all = flight + other.waded((other.pool[2] + other.pool[3]) / 2, 0.0, Math.round((apart - off(other.pool, x, z)) / SWIMMING));
            if (flight < AHEAD && all < least) {
                least = all;
                to = other;
                ticks = flight;
                wading = (int) Math.round((apart - off(other.pool, x, z)) / SWIMMING);
            }
        }
        if (to == null) {
            return false;
        }
        Spot next = to;
        Spot second = null;
        int flight = ticks;
        int later = wading;
        int waits = 0;
        least = NEVER;
        for (Spot other : known) {
            double apart = off(other.rect, x, z) - off(other.pool, x, z);
            double all = other.waded((other.pool[2] + other.pool[3]) / 2, 0.0, apart / SWIMMING);
            if (other.pool == next.pool && other.lift == -NEVER != (next.lift == -NEVER) && all < least) {
                least = all;
                second = other;
                waits = (int) Math.round(apart / SWIMMING);
            }
        }
        Spot instead = exact ? second : null;
        int longer = waits;
        kick.crossX = Math.max(next.rect[0], Math.min(next.rect[1], x)) - x;
        kick.crossZ = Math.max(next.rect[4], Math.min(next.rect[5], z)) - z;
        kick.way = Math.sqrt(kick.crossX * kick.crossX + kick.crossZ * kick.crossZ);
        kick.low = kick.pool[2];
        outwards(kick);
        kick.flown = ticksLater -> onward(kick, next, instead, ticksLater, later, longer, exact ? kick.again() : kick.lift);
        kick.chained = onward(kick, next, instead, flight, later, longer, kick.lift);
        kick.rest = Math.min(next.soonest + later, instead == null ? NEVER : instead.soonest + longer);
        kick.open = across(next.pool, x, z);
        double way = Math.max(0.0, kick.open - NARROW);
        for (int i = 0; i < kick.flights.length; i++) {
            kick.flights[i] = flown(way, i * PACE);
        }
        return true;
    }

    private double across(double[] pool, double x, double z) {
        double straight = off(pool, x, z);
        double way = fall == 0.0 ? NEVER : shores.computeIfAbsent(pool, k -> new Way(worlds[0], k, false)).at(x, z);
        return way < NEVER ? Math.max(straight, way) : straight;
    }

    private static int flown(double way, double speed) {
        int ticks = 0;
        for (double reach = 0.0; reach < way && ticks < AHEAD; ticks++) {
            speed += MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            speed *= MovementRules.AIR_DRAG;
        }
        return ticks;
    }

    private static void outwards(Spot spot) {
        if (spot.lift == -NEVER) {
            double x = (spot.rect[0] + spot.rect[1]) / 2;
            double z = (spot.rect[4] + spot.rect[5]) / 2;
            spot.outX = spot.alongX ? 0.0 : Math.signum(x - (spot.pool[0] + spot.pool[1]) / 2);
            spot.outZ = spot.alongX ? Math.signum(z - (spot.pool[4] + spot.pool[5]) / 2) : 0.0;
        }
    }

    private static final double[] COASTED = new double[AHEAD + 1];
    private static final double[] PUSHED = new double[AHEAD + 1];

    static {
        double drag = 1.0;
        double pace = 0.0;
        for (int n = 0; n < AHEAD; n++) {
            COASTED[n + 1] = COASTED[n] + drag;
            pace += n == 1 ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
            PUSHED[n + 1] = PUSHED[n] + pace;
            pace *= MovementRules.AIR_DRAG;
            drag *= MovementRules.AIR_DRAG;
        }
    }

    static int crosses(double gap, double pace) {
        if (gap <= 0.0) {
            return 0;
        }
        int low = 0;
        int high = AHEAD;
        while (high - low > 1) {
            int middle = (low + high) >>> 1;
            if (pace * COASTED[middle] + PUSHED[middle] >= gap) {
                high = middle;
            } else {
                low = middle;
            }
        }
        return high;
    }

    private static final class Spot {
        final double[] rect;
        final boolean alongX;
        final double lift;
        double after = NEVER;
        double low;
        double outX;
        double outZ;
        double least = NEVER;
        double soonest = NEVER;
        float[] rise;
        float[] chained;
        IntFunction<float[]> flown;
        final int[] flights = new int[PACES];
        double open;
        final AtomicReferenceArray<float[]> paced = new AtomicReferenceArray<float[]>(AHEAD);
        private volatile int[] lost;
        double rest;
        private final double[] swift = new double[AHEAD];
        int side;
        double[] pool;
        double crossX;
        double crossZ;
        double way;
        boolean runs;

        Spot(double[] rect, boolean alongX, double lift) {
            this.rect = rect;
            this.alongX = alongX;
            this.lift = lift;
        }

        List<Object> side() {
            return Arrays.<Object>asList(rect[0], rect[1], rect[4], rect[5], alongX, System.identityHashCode(pool), System.identityHashCode(rise), System.identityHashCode(chained), flown == null, crossX, crossZ, way, open, low, outX, outZ, runs);
        }

        double again() {
            return lift == -NEVER ? NEVER : lift;
        }

        void soonest() {
            soonest = after;
            for (int i = 0; rise != null && i < rise.length; i++) {
                soonest = i == 0 ? rise[i] : Math.min(soonest, rise[i]);
            }
        }

        void least() {
            soonest();
            least = soonest;
            least -= rise != null && rise == chained ? QUICKER : 0.0;
        }

        double behind(double x, double z, double reach) {
            double aside = way == 0.0 ? 0.0 : Math.min(reach, Math.max(0.0, Math.abs(crossX * (rect[4] - z) - crossZ * (rect[0] - x)) / way));
            double off = way == 0.0 ? 0.0 : (crossX * (rect[0] - x) + crossZ * (rect[4] - z)) / way - Math.sqrt(reach * reach - aside * aside);
            return off > 0.0 ? BEHIND * off / CROSSING : SPARE * Math.max(-CROSSING, off);
        }

        double after(double y, double vy, double vx, double vz, double gained, double x, double z, double reach, double lastX, double lastZ, double last) {
            if (flown == null || rise != chained) {
                return after(y, vy);
            }
            double pace = pace(vx, vz, gained, lastX, lastZ, last);
            double uneven = EVEN * Math.max(0.0, CROSSING - pace);
            double gap = gap(x, z, reach, lastX, lastZ, last);
            int row = vy == KICK ? (int) Math.round((y - low) / FINE) : -1;
            int late = row < 0 || row >= LEVELS || pace < 0.0 ? AHEAD : lost(row);
            if (late < 2 ? late == 0 || gap > 0.0 : pace >= 0.0 && pace * COASTED[late - 1] + PUSHED[late - 1] < gap) {
                return NEVER;
            }
            int ticks = crosses(gap, pace);
            if (ticks >= AHEAD) {
                return NEVER;
            }
            double rest = read(paced(ticks), low, y, vy);
            if (rest >= NEVER && late > ticks && pace >= 0.0 && row >= 0 && row < LEVELS) {
                lost[row] = Math.min(late, ticks);
            }
            return rest + uneven;
        }

        private float[] paced(int ticks) {
            float[] table = paced.get(ticks);
            if (table == null) {
                table = flown.apply(ticks);
                paced.set(ticks, table);
            }
            return table;
        }

        boolean late(double room, double vx, double vz, double gained, double x, double z, double reach, double lastX, double lastZ, double last) {
            if (flown == null || rise != chained) {
                return false;
            }
            double ticks = room - rest + SLACK_TICKS;
            if (ticks <= 0.0) {
                return true;
            }
            if (ticks >= AHEAD || way == 0.0) {
                return false;
            }
            int most = (int) Math.ceil(ticks);
            double far = (gained + Math.max(0.0, (vx * crossX + vz * crossZ) / way)) * COASTED[most] + PUSHED[most];
            return far + EDGE < gap(x, z, reach, lastX, lastZ, last);
        }

        double pace(double vx, double vz, double gained, double lastX, double lastZ, double last) {
            double back = way == 0.0 || last <= 0.0 ? 0.0 : Math.max(0.0, Math.min(1.0, (crossX * (lastX - rect[0]) + crossZ * (lastZ - rect[4])) / way / last));
            return way == 0.0 ? CROSSING : gained * (runs ? run(way, lastX, lastZ, last) : 1.0 - 2.0 * back) + (vx * crossX + vz * crossZ) / way;
        }

        double gap(double x, double z, double reach, double lastX, double lastZ, double last) {
            double past = way == 0.0 ? 0.0 : Math.min((crossX * (x - rect[0]) + crossZ * (z - rect[4])) / way + reach, (crossX * (x - lastX) + crossZ * (z - lastZ)) / way + reach - last);
            return open - Math.max(0.0, past);
        }

        double swift(int ticks) {
            double known = swift[ticks];
            if (known == 0.0) {
                known = kicked(paced(ticks));
                swift[ticks] = known;
            }
            return known;
        }

        double kicked(float[] table) {
            float least = (float) NEVER;
            int k = (int) Math.round((KICK + FASTEST) / FINE);
            for (int i = 0; i < LEVELS; i++) {
                least = Math.min(least, table[i * SPEEDS + k]);
            }
            return least;
        }

        private int lost(int row) {
            int[] rows = lost;
            if (rows == null) {
                rows = new int[LEVELS];
                Arrays.fill(rows, AHEAD);
                lost = rows;
            }
            return rows[row];
        }

        private double run(double way, double lastX, double lastZ, double last) {
            double part = last <= 0.0 ? 1.0 : Math.max(-1.0, Math.min(1.0, (crossX * (rect[0] - lastX) + crossZ * (rect[4] - lastZ)) / way / last));
            return Math.sqrt(2.0 * (1.0 + part)) - 1.0;
        }

        double after(double y, double vy, double vx, double vz, double gained) {
            if (flown == null || rise != chained) {
                return after(y, vy);
            }
            double pace = way == 0.0 ? CROSSING : gained + (vx * crossX + vz * crossZ) / way;
            int ticks = flights[Math.max(0, Math.min(PACES - 1, (int) Math.ceil(pace / PACE)))];
            if (ticks >= AHEAD) {
                return NEVER;
            }
            return read(paced(ticks), low, y, vy) + EVEN * Math.max(0.0, CROSSING - pace);
        }

        double waded(double y, double vy, double wading) {
            return WADES ? Math.max(after(y, vy), wading + soonest) : wading + after(y, vy);
        }

        double after(double y, double vy) {
            return rise == null ? after + (lift > -NEVER ? 1 : 0) : read(rise, low, y, vy);
        }
    }

    private static int band(double y) {
        return (int) Math.floor(y / BAND);
    }

    private static boolean open(FastWorld world, int x, int y, int z) {
        return !world.at(x, y + 1, z).has(BlockKind.WATER) || !world.at(x + 1, y, z).has(BlockKind.WATER) || !world.at(x - 1, y, z).has(BlockKind.WATER)
                || !world.at(x, y, z + 1).has(BlockKind.WATER) || !world.at(x, y, z - 1).has(BlockKind.WATER);
    }

    private void pool(int x, int y, int z) {
        double[] own = {x - SIDE_IN, x + 1.0 + SIDE_IN, y - HEAD_IN, y + 1.0 - FEET_IN, z - SIDE_IN, z + 1.0 + SIDE_IN};
        for (int i = pools.size() - 1; i >= 0; i--) {
            double[] other = pools.get(i);
            if (own[0] < other[1] - 2 * SIDE_IN + GRID && own[1] > other[0] + 2 * SIDE_IN - GRID && own[2] < other[3] && own[3] > other[2]
                    && own[4] < other[5] - 2 * SIDE_IN + GRID && own[5] > other[4] + 2 * SIDE_IN - GRID) {
                for (int k = 0; k < 6; k++) {
                    own[k] = (k & 1) == 0 ? Math.min(own[k], other[k]) : Math.max(own[k], other[k]);
                }
                pools.remove(i);
            }
        }
        pools.add(own);
    }

    private static double[] hold(BlockKind kind, int x, int y, int top, int z) {
        double[] out = {x, x + 1.0, y, top, z, z + 1.0, 0.0};
        double half = MovementRules.HALF_WIDTH;
        for (int i = 0; i < kind.boxCount; i++) {
            double[] b = kind.boxes;
            int o = i * 6;
            if (b[o + 3] - b[o] < 0.5) {
                if (b[o] > 0.5) {
                    out[1] = Math.min(out[1], x + b[o] - half);
                } else {
                    out[0] = Math.max(out[0], x + b[o + 3] + half);
                }
            }
            if (b[o + 5] - b[o + 2] < 0.5) {
                if (b[o + 2] > 0.5) {
                    out[5] = Math.min(out[5], z + b[o + 2] - half);
                } else {
                    out[4] = Math.max(out[4], z + b[o + 5] + half);
                }
            }
        }
        return out;
    }

    private void kicks(FastWorld world, int x, int y, int z, Map<Long, TreeSet<Double>> touched) {
        FastPlayer p = new FastPlayer();
        movement.world(world);
        for (double dy = GRID / 2 - HEAD_IN; dy < 1.0 - FEET_IN; dy += 2 * GRID) {
            for (double dx = GRID / 2 - SIDE_IN; dx < 1.0 + SIDE_IN; dx += GRID) {
                for (double dz = GRID / 2 - SIDE_IN; dz < 1.0 + SIDE_IN; dz += GRID) {
                    if (!free(world, x + dx, y + dy, z + dz)) {
                        continue;
                    }
                    for (int side = 0; side < 4; side++) {
                        boolean alongX = side < 2;
                        double push = (side & 1) == 0 ? PUSH : -PUSH;
                        for (int slip : SLIPS) {
                            movement.setPosition(p, x + dx, y + dy, z + dz);
                            p.motionX = alongX ? push : slip * SLIP;
                            p.motionZ = alongX ? slip * SLIP : push;
                            p.motionY = slip == 0 ? 0.0 : -SINKING;
                            p.onGround = false;
                            movement.tick(p, 0);
                            work++;
                            if (p.motionY != KICK || (alongX ? p.motionX : p.motionZ) != 0.0) {
                                continue;
                            }
                            boolean over = slip == 0;
                            double wall = alongX ? p.posX : p.posZ;
                            double own = alongX ? z : x;
                            double at = over ? own + (alongX ? dz : dx) : slip < 0 ? own - SIDE_IN : own + 1.0 + SIDE_IN;
                            touched.computeIfAbsent((Math.round(wall * 1000.0) * 4L + side) << 14 | (over ? 0L : 1L << 13) | band(y + dy), k -> new TreeSet<Double>()).add(at);
                        }
                    }
                }
            }
        }
    }

    private void clear(int west, int low, int north, int east, int high, int south) {
        clearFrom = new int[]{west, low, north};
        clearSize = new int[]{east - west + 1, high - low + 1, south - north + 1};
        clear = new boolean[clearSize[0] * clearSize[1] * clearSize[2]];
        solid = new AtomicReferenceArray<double[]>(clear.length);
        for (int y = low; y <= high; y++) {
            for (int z = north; z <= south; z++) {
                for (int x = west; x <= east; x++) {
                    boolean none = true;
                    for (int up = -1; up <= TALL; up++) {
                        none &= worlds[0].at(x, y + up, z).boxCount == 0;
                    }
                    clear[((y - low) * clearSize[2] + z - north) * clearSize[0] + x - west] = none;
                }
            }
        }
    }

    private boolean free(double px, double py, double pz) {
        int west = (int) Math.floor(px - MovementRules.HALF_WIDTH) - clearFrom[0];
        int east = (int) Math.floor(px + MovementRules.HALF_WIDTH) - clearFrom[0];
        int north = (int) Math.floor(pz - MovementRules.HALF_WIDTH) - clearFrom[2];
        int south = (int) Math.floor(pz + MovementRules.HALF_WIDTH) - clearFrom[2];
        int y = (int) Math.floor(py) - clearFrom[1];
        if (west >= 0 && north >= 0 && y >= 0 && east < clearSize[0] && south < clearSize[2] && y < clearSize[1]) {
            int row = (y * clearSize[2] + north) * clearSize[0];
            int next = (y * clearSize[2] + south) * clearSize[0];
            if (clear[row + west] && clear[row + east] && clear[next + west] && clear[next + east]) {
                return true;
            }
        }
        return apart(px, py, pz);
    }

    private boolean apart(double px, double py, double pz) {
        double half = MovementRules.HALF_WIDTH;
        int west = (int) Math.floor(px - half) - clearFrom[0];
        int north = (int) Math.floor(pz - half) - clearFrom[2];
        int y = (int) Math.floor(py) - clearFrom[1];
        if (west < 0 || north < 0 || y < 0 || west >= clearSize[0] || north >= clearSize[2] || y >= clearSize[1]) {
            return free(worlds[0], px, py, pz);
        }
        int at = (y * clearSize[2] + north) * clearSize[0] + west;
        double[] boxes = solid.get(at);
        if (boxes == null) {
            boxes = boxes(west + clearFrom[0], y + clearFrom[1], north + clearFrom[2]);
            solid.set(at, boxes);
        }
        for (int o = 0; o < boxes.length; o += 6) {
            if (px + half > boxes[o] && px - half < boxes[o + 3] && py + MovementRules.HEIGHT > boxes[o + 1] && py < boxes[o + 4] && pz + half > boxes[o + 2] && pz - half < boxes[o + 5]) {
                return false;
            }
        }
        return true;
    }

    private double[] boxes(int west, int low, int north) {
        double[] out = new double[0];
        for (int x = west; x <= west + 1; x++) {
            for (int y = low - 1; y <= low + TALL; y++) {
                for (int z = north; z <= north + 1; z++) {
                    BlockKind kind = worlds[0].at(x, y, z);
                    int had = out.length;
                    out = Arrays.copyOf(out, had + 6 * kind.boxCount);
                    for (int i = 0; i < 6 * kind.boxCount; i++) {
                        out[had + i] = (i % 3 == 0 ? x : i % 3 == 1 ? y : z) + kind.boxes[i];
                    }
                }
            }
        }
        return out;
    }

    static boolean free(FastWorld world, double px, double py, double pz) {
        double half = MovementRules.HALF_WIDTH;
        for (int x = (int) Math.floor(px - half); x <= Math.floor(px + half); x++) {
            for (int y = (int) Math.floor(py) - 1; y <= Math.floor(py + MovementRules.HEIGHT); y++) {
                for (int z = (int) Math.floor(pz - half); z <= Math.floor(pz + half); z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] b = kind.boxes;
                        int o = i * 6;
                        if (px + half > x + b[o] && px - half < x + b[o + 3] && py + MovementRules.HEIGHT > y + b[o + 1] && py < y + b[o + 4]
                                && pz + half > z + b[o + 2] && pz - half < z + b[o + 5]) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static boolean near(double[] rect, double x, double z, double reach) {
        double dx = x < rect[0] ? rect[0] - x : x > rect[1] ? x - rect[1] : 0.0;
        double dz = z < rect[4] ? rect[4] - z : z > rect[5] ? z - rect[5] : 0.0;
        return dx * dx + dz * dz <= reach * reach;
    }

    private static boolean apart(double[] rect, double x, double z, double wide) {
        return rect[0] - x > wide || x - rect[1] > wide || rect[4] - z > wide || z - rect[5] > wide;
    }

    private static double off(double[] rect, double x, double z) {
        double dx = x < rect[0] ? rect[0] - x : x > rect[1] ? x - rect[1] : 0.0;
        double dz = z < rect[4] ? rect[4] - z : z > rect[5] ? z - rect[5] : 0.0;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean lands(float[] table, double[] pool) {
        for (double y = pool[2]; y < pool[3]; y += FINE) {
            if (read(table, pool[2], y, KICK) < NEVER) {
                return true;
            }
        }
        return false;
    }

    private void rise(Spot spot) {
        if (spot.after >= NEVER && fall == 0.0 || spot.pool == null) {
            return;
        }
        double x = (spot.rect[0] + spot.rect[1]) / 2;
        double z = (spot.rect[4] + spot.rect[5]) / 2;
        spot.low = spot.pool[2];
        outwards(spot);
        for (int l = 0; l < ladders.size(); l++) {
            int flight = ways.get(l) == null ? AHEAD : flown(ways.get(l).at(x, z), fall > 0.0 ? RUN_IN : 0.0);
            if (flight < AHEAD) {
                double[] ladder = ladders.get(l);
                float[] table = tables.computeIfAbsent(Arrays.<Object>asList(l, flight, spot.lift, spot.pool[2], spot.pool[3]),
                        k -> table((y, vy) -> flight(y, vy, flight, ladder), spot.lift, spot.pool[2], spot.pool[3]));
                if (fall == 0.0 || lands(table, spot.pool)) {
                    spot.rise = spot.rise == null ? table : least(spot.rise, table);
                }
            }
        }
    }

    private static float[] least(float[] a, float[] b) {
        float[] out = new float[a.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.min(a[i], b[i]);
        }
        return out;
    }

    private float[] table(DoubleBinaryOperator flight, double lift, double low, double high) {
        float[] out = new float[LEVELS * SPEEDS];
        for (int i = 0; i < LEVELS; i++) {
            for (int k = 0; k < SPEEDS; k++) {
                out[i * SPEEDS + k] = (float) flight.applyAsDouble(low + i * FINE, k * FINE - FASTEST);
            }
        }
        boolean changed = true;
        for (int sweep = 0; changed && sweep < 3 * AHEAD; sweep++) {
            changed = false;
            for (int i = LEVELS - 1; i >= 0; i--) {
                RunGroup.check();
                double y = low + i * FINE;
                for (int k = 0; k < SPEEDS; k++) {
                    double vy = k * FINE - FASTEST;
                    float least = out[i * SPEEDS + k];
                    if (y < high) {
                        for (int press = 0; press < 2; press++) {
                            double up = vy + press * SWIM_UP;
                            double next = up * MovementRules.WATER_FALL_DRAG - MovementRules.WATER_GRAVITY;
                            least = Math.min(least, 1.0F + read(out, low, y + up, next));
                            if (y + next >= lift) {
                                least = Math.min(least, 1.0F + read(out, low, y + up, KICK));
                            }
                        }
                    } else {
                        least = Math.min(least, 1.0F + read(out, low, y + vy, (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG));
                    }
                    if (least < out[i * SPEEDS + k]) {
                        out[i * SPEEDS + k] = least;
                        changed = true;
                    }
                }
            }
        }
        return out;
    }

    private static float read(float[] table, double low, double y, double vy) {
        int i = (int) Math.round((y - low) / FINE);
        int k = (int) Math.round((vy + FASTEST) / FINE);
        return i < 0 || i >= LEVELS || k >= SPEEDS ? (float) NEVER : table[i * SPEEDS + Math.max(0, k)];
    }

    private double flight(double y, double vy, int least, double[] ladder) {
        for (int n = 0; n < AHEAD; n++) {
            if (n >= least && y >= ladder[2] && y < ladder[3]) {
                return n + climb(y, vy, ladder);
            }
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        return NEVER;
    }

    private static double flight(double y, double vy, int least, Spot next, int wading) {
        for (int n = 0; n < AHEAD && y > next.pool[2]; n++) {
            if (n >= least && y < next.pool[3]) {
                return n + next.waded(y, vy, wading);
            }
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        return NEVER;
    }

    private static final class Line {
        private int[] places;
        private double[] ways;
        private int first;
        private int end;

        Line(int size) {
            places = new int[size];
            ways = new double[size];
        }

        boolean empty() {
            return first == end;
        }

        double next() {
            return first == end ? Double.POSITIVE_INFINITY : ways[first];
        }

        int take() {
            return places[first++];
        }

        void add(int place, double way) {
            if (end == places.length) {
                places = Arrays.copyOf(places, 2 * end);
                ways = Arrays.copyOf(ways, 2 * end);
            }
            places[end] = place;
            ways[end++] = way;
        }
    }

    private static final class Way {
        private static final double SLANT = Math.sqrt(2.0);

        private final double west;
        private final double north;
        private final int size;
        private final double[] far;

        Way(FastWorld world, double[] ladder, boolean drop) {
            int wide = drop ? DROPS : WIDE;
            size = (2 * wide + 1) * DOTS + 1;
            far = new double[size * size];
            west = Math.floor(ladder[0]) - wide;
            north = Math.floor(ladder[4]) - wide;
            Arrays.fill(far, NEVER);
            boolean[] free = new boolean[far.length];
            Line straight = new Line(far.length);
            Line slant = new Line(far.length);
            for (int i = 0; i < size; i++) {
                for (int k = 0; k < size; k++) {
                    double x = west + (double) i / DOTS;
                    double z = north + (double) k / DOTS;
                    free[i * size + k] = drop || free(world, x, ladder[2], z);
                    if (free[i * size + k] && off(ladder, x, z) == 0.0) {
                        far[i * size + k] = 0.0;
                        straight.add(i * size + k, 0.0);
                    }
                }
            }
            while (!straight.empty() || !slant.empty()) {
                Line open = straight.next() <= slant.next() ? straight : slant;
                double way = open.next();
                spreads(open.take(), way, free, straight, slant);
            }
        }

        private void spreads(int at, double way, boolean[] free, Line straight, Line slant) {
            if (way > far[at]) {
                return;
            }
            int row = at / size;
            int column = at % size;
            for (int i = Math.max(0, row - 1); i <= Math.min(size - 1, row + 1); i++) {
                for (int k = Math.max(0, column - 1); k <= Math.min(size - 1, column + 1); k++) {
                    boolean turns = i != row && k != column;
                    double next = way + (turns ? SLANT : 1.0) / DOTS;
                    if (free[i * size + k] && next < far[i * size + k]) {
                        far[i * size + k] = next;
                        (turns ? slant : straight).add(i * size + k, next);
                    }
                }
            }
        }

        double at(double x, double z) {
            int i = (int) Math.round((x - west) * DOTS);
            int k = (int) Math.round((z - north) * DOTS);
            double best = NEVER;
            for (int a = Math.max(0, i - 1); a <= Math.min(size - 1, i + 1); a++) {
                for (int b = Math.max(0, k - 1); b <= Math.min(size - 1, k + 1); b++) {
                    double there = far[a * size + b];
                    if (there < best) {
                        double dx = west + (double) a / DOTS - x;
                        double dz = north + (double) b / DOTS - z;
                        best = Math.min(best, there + Math.sqrt(dx * dx + dz * dz));
                    }
                }
            }
            return best;
        }
    }

    private boolean wet(double x, double y, double z, double reach) {
        if (y <= wetLow || y >= wetHigh) {
            return false;
        }
        for (double[] pool : pools) {
            if (y > pool[2] && y < pool[3] && (only == null || only == pool) && near(pool, x, z, reach) && (reach == 0.0 || inside(pool, x, y, z, reach))) {
                return true;
            }
        }
        return false;
    }

    private double enter(double x, double y, double z, double reach) {
        double best = NEVER;
        for (double[] pool : pools) {
            if (y <= pool[2] || y >= pool[3] || only != null && only != pool || off(pool, x, z) > reach) {
                continue;
            }
            double inX = Math.max(pool[0] + EDGE, Math.min(pool[1] - EDGE, x));
            double inZ = Math.max(pool[4] + EDGE, Math.min(pool[5] - EDGE, z));
            if (free(inX, y, inZ)) {
                best = enter(best, inX - x, inZ - z);
                continue;
            }
            double sideX = Math.sqrt(Math.max(0.0, reach * reach - (inZ - z) * (inZ - z)));
            double sideZ = Math.sqrt(Math.max(0.0, reach * reach - (inX - x) * (inX - x)));
            for (int side = -1; side <= 1; side += 2) {
                if (fits(pool, x + side * sideX, y, inZ)) {
                    double low = 0.0;
                    double high = sideX;
                    for (int i = 0; i < HALVES; i++) {
                        double middle = (low + high) / 2;
                        boolean fits = fits(pool, x + side * middle, y, inZ);
                        low = fits ? low : middle;
                        high = fits ? middle : high;
                    }
                    best = enter(best, side * high, inZ - z);
                }
                if (fits(pool, inX, y, z + side * sideZ)) {
                    best = enter(best, inX - x, side * sideZ);
                }
            }
        }
        return best;
    }

    private double enter(double best, double dx, double dz) {
        double way = Math.sqrt(dx * dx + dz * dz);
        if (way < best) {
            entry[0] = dx;
            entry[1] = dz;
        }
        return Math.min(best, way);
    }

    private boolean inside(double[] pool, double x, double y, double z, double reach) {
        double inX = Math.max(pool[0] + EDGE, Math.min(pool[1] - EDGE, x));
        double inZ = Math.max(pool[4] + EDGE, Math.min(pool[5] - EDGE, z));
        if (free(inX, y, inZ)) {
            return true;
        }
        double sideX = Math.sqrt(Math.max(0.0, reach * reach - (inZ - z) * (inZ - z)));
        double sideZ = Math.sqrt(Math.max(0.0, reach * reach - (inX - x) * (inX - x)));
        return fits(pool, x - sideX, y, inZ) || fits(pool, x + sideX, y, inZ) || fits(pool, inX, y, z - sideZ) || fits(pool, inX, y, z + sideZ);
    }

    private boolean fits(double[] pool, double x, double y, double z) {
        return free(Math.max(pool[0] + EDGE, Math.min(pool[1] - EDGE, x)), y, Math.max(pool[4] + EDGE, Math.min(pool[5] - EDGE, z)));
    }

    void along(FastPlayer[] states, int[] keys, float[] yaws) {
        guide = states;
        guideKeys = keys;
        guideYaws = yaws;
    }

    private void guided() {
        if (guided == null || tick + 1 >= guide.length) {
            return;
        }
        FastPlayer p = guide[tick + 1];
        Node node = new Node();
        node.player.copyFrom(p);
        node.before = guided;
        node.keys = guideKeys[tick];
        node.yaw = guideYaws[tick];
        node.kicked = guided.kicked || p.motionY == KICK && p.collidedHorizontally;
        node.bathed = guided.bathed || p.inWater;
        node.held = guided.held || holds(p) && node.kicked;
        node.push = p.jumpMovementFactor;
        node.later = p.collidedHorizontally ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        node.left = left(p, node);
        node.left = Math.min(node.left, guide.length - tick - 2);
        node.aimX = aimed[0];
        node.aimZ = aimed[1];
        guided = node;
        layer.add(node);
    }

    private List<Node> beside(Map<Long, Node> next) {
        List<Node> out = new ArrayList<Node>();
        if (guide.length == 0) {
            return out;
        }
        Map<Node, Double> values = new HashMap<Node, Double>();
        List<Node> near = new ArrayList<Node>();
        for (Node node : next.values()) {
            double value = behind(node.player);
            if (value < guide.length - tick - 1 + BESIDE_ROOM) {
                values.put(node, value);
                near.add(node);
            }
        }
        near.sort((a, b) -> Double.compare(values.get(a), values.get(b)));
        Map<List<Long>, int[]> crowds = new HashMap<List<Long>, int[]>();
        for (Node node : near) {
            FastPlayer p = node.player;
            int[] crowd = crowds.computeIfAbsent(Arrays.asList(Math.round(p.posX * 8.0), Math.round(p.posY * 8.0), Math.round(p.posZ * 8.0), Math.round(p.motionX * 16.0), Math.round(p.motionZ * 16.0)), k -> new int[1]);
            if (crowd[0]++ < BESIDE_CROWD) {
                out.add(node);
            }
            if (out.size() == BESIDE) {
                break;
            }
        }
        return out;
    }

    private double behind(FastPlayer p) {
        double best = NEVER;
        for (int j = Math.max(0, tick); j < Math.min(guide.length, tick + 2 + LEADS); j++) {
            FastPlayer q = guide[j];
            double dx = p.posX - q.posX;
            double dy = p.posY - q.posY;
            double dz = p.posZ - q.posZ;
            double vx = p.motionX - q.motionX;
            double vy = p.motionY - q.motionY;
            double vz = p.motionZ - q.motionZ;
            double value = guide.length - j + PLACE_TICKS * Math.sqrt(dx * dx + dy * dy + dz * dz) + SPEED_TICKS * Math.sqrt(vx * vx + vy * vy + vz * vz);
            best = Math.min(best, value);
        }
        return best;
    }

    double hoped(FastPlayer p) {
        return left(p, new Node());
    }

    private double left(FastPlayer p, Node node, double most) {
        if (fall == 0.0) {
            return fresh(p, node, most);
        }
        long key = Math.round(p.posX * SEEN_PLACES);
        key = key * MIX + Math.round(p.posY * SEEN_HEIGHTS);
        key = key * MIX + Math.round(p.posZ * SEEN_PLACES);
        key = key * MIX + Math.round(p.motionX * SEEN_SPEEDS);
        key = key * MIX + Math.round(p.motionY * SEEN_SPEEDS);
        key = key * MIX + Math.round(p.motionZ * SEEN_SPEEDS);
        key = key * MIX + Math.round(node.push * SEEN_PUSHES);
        key = key * MIX + ((node.kicked ? 1 : 0) | (node.bathed ? 2 : 0) | (node.held ? 4 : 0) | (p.onGround ? 8 : 0) | (p.collidedHorizontally ? 16 : 0));
        double[] known = estimates.get(key);
        if (known != null && (known[0] < NEVER || most <= known[1])) {
            aimed[0] = known[2];
            aimed[1] = known[3];
            node.near = known[4] > 0.0;
            return known[0] < most ? known[0] : NEVER;
        }
        double ticks = fresh(p, node, most);
        if (estimates.size() >= MOST_ESTIMATES) {
            estimates.clear();
        }
        estimates.put(key, new double[]{ticks, most, aimed[0], aimed[1], node.near ? 1.0 : 0.0});
        return ticks;
    }

    private double fresh(FastPlayer p, Node node, double most) {
        aimed[0] = 0.0;
        aimed[1] = 0.0;
        if (most >= NEVER) {
            return left(p, node);
        }
        double best = ahead(p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, 0.0, p.onGround, node, most);
        if (best < most) {
            return best;
        }
        if (node.held || node.kicked || node.bathed) {
            return NEVER;
        }
        double stands = stands(p);
        if (stands >= most) {
            return NEVER;
        }
        double x = aimed[0];
        double z = aimed[1];
        if (ahead(p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, 0.0, p.onGround, node, NEVER) < NEVER) {
            return NEVER;
        }
        aimed[0] = x;
        aimed[1] = z;
        return stands;
    }

    private double left(FastPlayer p, Node node) {
        double best = ahead(p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, 0.0, p.onGround, node, NEVER);
        return best >= NEVER && !node.held && !node.kicked && !node.bathed ? stands(p) : best;
    }

    private double takeoff(double x, double y, double z, double vx, double vz, double spare, double gained) {
        long atX = Math.round(x * PLACES);
        long atZ = Math.round(z * PLACES);
        long atY = Math.round(y * HEIGHTS);
        long toX = Math.round(vx * SPEED_GRID);
        long toZ = Math.round(vz * SPEED_GRID);
        long wide = Math.round(spare * SPARES);
        long fast = Math.round(gained * GAINS);
        long key = ((((((atX & 0x1FFFL) << 13 | atZ & 0x1FFFL) << 10 | atY & 0x3FFL) << 8 | toX & 0xFFL) << 8 | toZ & 0xFFL) << 7 | wide & 0x7FL) << 4 | fast & 0xFL;
        double[] known = takeoffs.get(key);
        if (known == null) {
            double ticks = leaves(atX / PLACES, y, atZ / PLACES, toX / SPEED_GRID, toZ / SPEED_GRID, wide / SPARES, fast / GAINS);
            known = new double[]{ticks, aimed[0], aimed[1]};
            if (takeoffs.size() >= MOST_TAKEOFFS) {
                takeoffs.clear();
            }
            takeoffs.put(key, known);
        }
        aimed[0] = known[1];
        aimed[1] = known[2];
        return known[0];
    }

    private double leaves(double x, double y, double z, double vx, double vz, double spare, double gained) {
        double far = onward(x + CARRY * vx, y, z + CARRY * vz, spare);
        double dx = aimed[0] + CARRY * vx;
        double dz = aimed[1] + CARRY * vz;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (far >= NEVER || length == 0.0) {
            return far;
        }
        vx += dx / length * gained;
        vz += dz / length * gained;
        for (int part = SHARES; spare > 0.0 && part > 0; part--) {
            double way = spare * part / SHARES;
            if (!free(x + dx / length * way, y - FINE, z + dz / length * way) && free(x + dx / length * way, y + FINE, z + dz / length * way)) {
                x += dx / length * way;
                z += dz / length * way;
                break;
            }
        }
        double best = NEVER;
        for (int run = 0; run <= RUNS && run < best; run++) {
            double mx = vx + dx / length * LEAP;
            double mz = vz + dz / length * LEAP;
            best = Math.min(best, run + ahead(x + mx, y + MovementRules.JUMP_SPEED, z + mz, mx * GRIP, (MovementRules.JUMP_SPEED - MovementRules.GRAVITY) * MovementRules.FALL_DRAG, mz * GRIP, 0.0, false, leaping, best - run));
            if (free(x, y - FINE, z)) {
                break;
            }
            vx += dx / length * STRIDE;
            vz += dz / length * STRIDE;
            x += vx;
            z += vz;
            vx *= GRIP;
            vz *= GRIP;
            if (!free(x, y + FINE, z)) {
                break;
            }
        }
        return 1.0 + (best < NEVER ? best : far + LATE);
    }

    private double ahead(double x, double y, double z, double vx, double vy, double vz, double reach, boolean grounded, Node node, double best) {
        if (fall == 0.0 || pools.size() < 2) {
            return roll(x, y, z, vx, vy, vz, reach, grounded, node, best);
        }
        boolean near = false;
        double[] outer = only;
        for (int p = 0; p < pools.size(); p++) {
            only = pools.get(p);
            shelf = shelves[p];
            double ticks = roll(x, y, z, vx, vy, vz, reach, grounded, node, best);
            near = ticks < best ? node.near : near;
            best = Math.min(best, ticks);
        }
        only = outer;
        shelf = shelves[outer == null ? pools.size() : pools.indexOf(outer)];
        node.near = near;
        return best;
    }

    private double roll(double x, double y, double z, double vx, double vy, double vz, double reach, boolean grounded, Node node, double best) {
        double fromX = x;
        double fromZ = z;
        double speedX = vx;
        double speedZ = vz;
        double speed = 0.0;
        double soonest = node.kicked || node.held || y >= region.min.y ? 0.0 : first - SOONEST;
        double before = y;
        double lastX = x;
        double lastZ = z;
        double last = reach;
        boolean wet = false;
        double spare = 0.0;
        boolean enters = false;
        double enterX = 0.0;
        double enterZ = 0.0;
        node.near = false;
        if (region.min.y < wetLow && !grounded && !wet(x, y, z, 0.0)) {
            best = falls(x, y, z, vx, vy, vz, node, best);
        }
        double gap = only == null || node.held || off(only, x, z) == 0.0 ? 0.0 : across(only, x, z);
        double went = 0.0;
        walks = -1;
        walked = 0.0;
        pace = 0.0;
        way = 0.0;
        boolean swims = !node.held && !grounded;
        double deep = y;
        double sink = vy;
        double shallow = y;
        double crest = y;
        double climbed = y;
        for (int n = 0; n < (exact ? FAR : AHEAD) && n + soonest < best && (y > bottom || vy > 0.0); n++) {
            if (node.kicked || node.held) {
                best = climbs(n, x, y, z, vy, reach, speed, fromX, fromZ, speedX, speedZ, node, best);
            }
            boolean bathes = !node.held && went + reach >= gap && wet(x, y, z, reach);
            boolean under = wet && deep < y && !node.held && went + reach >= gap && wet(x, deep, z, reach);
            if (wet && bathes != under) {
                for (; under && y > deep && !wet(x, y, z, reach); y -= BAND) {
                    vy = Math.min(vy, 0.0);
                }
                for (; bathes && deep < y && !wet(x, deep, z, reach); deep += BAND) {
                    sink = Math.max(sink, 0.0);
                }
                y = under ? Math.max(y, deep) : y;
                deep = Math.min(y, deep);
                bathes = true;
            }
            deep = bathes && wet ? deep : y;
            sink = bathes && wet ? sink : vy;
            if (bathes && !wet && n > 0) {
                double apart = enter(x, y, z, reach);
                spare = SPARE * Math.max(0.0, Math.min(CROSSING, reach - apart));
                enters = apart < NEVER;
                enterX = entry[0];
                enterZ = entry[1];
            }
            if (exact && swims && wet && n - spare - SOONEST + shelf.leastEdge < best && edges(n, spare, x, z, vx, vz, speed, reach, lastX, lastZ, last, best)) {
                best = edges(n, spare, x, y, z, vx, vz, speed, reach, crest, climbed, shallow, node, best, enters, enterX, enterZ);
            }
            if (!exact && swims && wet) {
                best = plain(n, spare, x, y, z, vx, vz, speed, reach, lastX, lastZ, last, climbed, shallow, node, best, enters, enterX, enterZ);
            }
            if (swims && bathes) {
                best = lifts(n, spare, x, y, z, vx, vy, vz, speed, reach, lastX, lastZ, last, deep, sink, node, best, enters, enterX, enterZ);
            }
            wet = bathes;
            if (before >= region.min.y && y < region.min.y && before - y >= fall || n == 0 && grounded && y == region.min.y) {
                best = lands(n, x, z, vx, vz, reach, speed, before - y, lastX, lastZ, last, node, best);
            }
            climbed = exact ? crest : y;
            boolean climbs = exact && swims && bathes && touches(x, crest, z, reach);
            before = y;
            shallow = deep;
            lastX = x;
            lastZ = z;
            last = reach;
            speed += bathes ? 0.02 : n == 0 ? node.push : n == 1 ? node.later : MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            went += gap == 0.0 ? 0.0 : Math.sqrt(vx * vx + vz * vz);
            x += vx;
            z += vz;
            double drag = bathes ? MovementRules.WATER_DRAG : MovementRules.AIR_DRAG;
            speed *= drag;
            vx *= drag;
            vz *= drag;
            walked += pace;
            pace *= drag;
            if (bathes) {
                y += vy + SWIM_UP;
                vy = (vy + SWIM_UP) * MovementRules.WATER_FALL_DRAG - MovementRules.WATER_GRAVITY;
                deep += sink;
                sink = sink * MovementRules.WATER_FALL_DRAG - MovementRules.WATER_GRAVITY;
            } else {
                y += vy;
                vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            }
            crest = climbs ? Math.max(y, climbed + KICK + SWIM_UP) : y;
            if (swims && n < SEEN && blocked(x, y, z, reach)) {
                boolean alongX = free(x, y, lastZ);
                boolean alongZ = !alongX && free(lastX, y, z);
                if (alongX || alongZ || free(lastX, y, lastZ)) {
                    vx = alongX ? vx : 0.0;
                    vz = alongZ ? vz : 0.0;
                    x = alongX ? x : lastX;
                    z = alongZ ? z : lastZ;
                }
            }
        }
        return best;
    }

    private double climbs(int n, double x, double y, double z, double vy, double reach, double speed, double fromX, double fromZ, double speedX, double speedZ, Node node, double best) {
        for (int l = 0; l < ladders.size(); l++) {
            double[] ladder = ladders.get(l);
            if (y >= ladder[2] && y < ladder[3]) {
                double miss = off(ladder, x, z);
                if (miss <= reach && !node.held && walks != l && ways.get(l) != null) {
                    walks = l;
                    way = ways.get(l).at(fromX, fromZ);
                    double length = Math.sqrt(speedX * speedX + speedZ * speedZ);
                    double later = length == 0.0 ? way : ways.get(l).at(fromX + speedX / length / DOTS, fromZ + speedZ / length / DOTS);
                    pace = Math.max(0.0, Math.min(1.0, (way - later) * DOTS)) * length;
                    walked = 0.0;
                    for (int i = 0; i < n; i++) {
                        walked += pace;
                        pace *= MovementRules.AIR_DRAG;
                    }
                }
                if (miss <= reach && (node.held || walks != l || way <= walked + reach)) {
                    miss = node.held || walks != l ? miss : Math.max(miss, way - walked);
                    double ticks = n - part(reach, miss, speed) + climb(y, vy, ladder);
                    if (ticks < best) {
                        best = ticks;
                        node.near = true;
                        aim(ladder, x, z);
                    }
                }
            }
        }
        return best;
    }

    private double plain(int n, double spare, double x, double y, double z, double vx, double vz, double speed, double reach, double lastX, double lastZ, double last, double climbed, double shallow, Node node, double best, boolean enters, double enterX, double enterZ) {
        for (double down = 0.0; n - spare - SOONEST + shelf.leastEdge < best && (down == 0.0 || climbed - down > shallow); down += BAND) {
            for (Spot kick : at(shelf.edges, climbed - down)) {
                if (n - spare - SOONEST + kick.least >= best) {
                    break;
                }
                double wide = reach + speed;
                double toX = kick.alongX ? x : outside(x + vx, kick.rect[0], kick.outX);
                double toZ = kick.alongX ? outside(z + vz, kick.rect[4], kick.outZ) : z;
                if (apart(kick.rect, toX, toZ, wide)) {
                    continue;
                }
                double miss = off(kick.rect, toX, toZ);
                if (miss <= wide && n - spare - SOONEST + 1.0 - part(wide, miss, speed) + kick.least < best && (fall == 0.0 || kick.pool == null || off(kick.pool, lastX, lastZ) <= last)) {
                    double after = kick.after(y - down, KICK, vx, vz, speed);
                    if (n - spare - part(wide, miss, speed) + after - SPARE * CROSSING - 1.0 >= best) {
                        continue;
                    }
                    double ticks = n - spare - part(wide, miss, speed) + after + kick.behind(x, z, reach) - Math.max(0.0, Math.min(1.0, HASTE * (kick.outX * vx + kick.outZ * vz)));
                    ticks += ticks < best ? leap(kick, x, y - down, z, vx, vz, reach, speed) : 0.0;
                    if (ticks < best) {
                        best = ticks;
                        aimed(node, kick, x, z, enters, enterX, enterZ);
                    }
                }
            }
        }
        return best;
    }

    private double lifts(int n, double spare, double x, double y, double z, double vx, double vy, double vz, double speed, double reach, double lastX, double lastZ, double last, double deep, double sink, Node node, double best, boolean enters, double enterX, double enterZ) {
        for (double down = 0.0; n - spare - SOONEST + shelf.leastLift < best && (down == 0.0 || y - down > deep); down += BAND) {
            Spot[] here = at(shelf.lifts, y - down);
            if (here.length == 0 || n - spare - SOONEST + here[0].least >= best) {
                continue;
            }
            double falls = down == 0.0 ? vy : vy + (sink - vy) * down / (y - deep);
            for (Spot kick : here) {
                if (n - spare - SOONEST + kick.least >= best) {
                    break;
                }
                if (y - down + (falls + SWIM_UP) * MovementRules.WATER_FALL_DRAG - MovementRules.WATER_GRAVITY < kick.lift || apart(kick.rect, x, z, reach)) {
                    continue;
                }
                double miss = off(kick.rect, x, z);
                double part = part(reach, miss, speed);
                if (miss > reach || n - spare - SOONEST + 1.0 - part + kick.least >= best || exact && kick.late(best - (n - spare - part), vx, vz, speed, x, z, reach, lastX, lastZ, last)) {
                    continue;
                }
                double ticks = n - spare - part + (exact ? kick.after(y - down, falls, vx, vz, speed, x, z, reach, lastX, lastZ, last) : kick.after(y - down, falls, vx, vz, speed));
                ticks += ticks < best ? leap(kick, x, Math.max(y - down, kick.lift), z, vx, vz, reach, speed) : 0.0;
                if (ticks < best) {
                    best = ticks;
                    aimed(node, kick, x, z, enters, enterX, enterZ);
                }
            }
        }
        return best;
    }

    private double lands(int n, double x, double z, double vx, double vz, double reach, double speed, double down, double lastX, double lastZ, double last, Node node, double best) {
        double miss = off(place, x, z);
        double room = miss <= reach && off(place, lastX, lastZ) <= last + rim && n < best ? springs(x, z, vx, vz, reach, speed, (down - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) : -NEVER;
        double ticks = n - part(reach, miss, speed) + tight(room);
        if (room >= 0.0 && ticks < best) {
            best = ticks;
            node.near = true;
            aim(place, x, z, reach - miss, room);
        }
        return best;
    }

    private boolean edges(int n, double spare, double x, double z, double vx, double vz, double speed, double reach, double lastX, double lastZ, double last, double best) {
        boolean open = false;
        for (Side side : sides) {
            side.open = (only == null || side.spot.pool == only) && opens(side, n, spare, x, z, vx, vz, speed, reach, lastX, lastZ, last, best);
            open |= side.open;
        }
        return open;
    }

    private boolean opens(Side side, int n, double spare, double x, double z, double vx, double vz, double speed, double reach, double lastX, double lastZ, double last, double best) {
        Spot kick = side.spot;
        double toX = kick.alongX ? x : outside(x, kick.rect[0], kick.outX);
        double toZ = kick.alongX ? outside(z, kick.rect[4], kick.outZ) : z;
        if (apart(kick.rect, toX, toZ, reach)) {
            return false;
        }
        double miss = off(kick.rect, toX, toZ);
        if (miss > reach || kick.pool != null && off(kick.pool, lastX, lastZ) > last) {
            return false;
        }
        side.part = part(reach, miss, speed);
        if (kick.late(best - (n - spare - side.part) + SPARE * CROSSING + 1.0, vx, vz, speed, x, z, reach, lastX, lastZ, last)) {
            return false;
        }
        side.uneven = 0.0;
        side.table = kick.rise;
        double least = kick.rise == null ? kick.after : side.least;
        if (kick.flown != null && kick.rise == kick.chained) {
            double pace = kick.pace(vx, vz, speed, lastX, lastZ, last);
            int ticks = crosses(kick.gap(x, z, reach, lastX, lastZ, last), pace);
            if (ticks >= AHEAD) {
                return false;
            }
            side.uneven = EVEN * Math.max(0.0, CROSSING - pace);
            side.table = kick.paced(ticks);
            least = kick.swift(ticks);
        }
        return kick.rise == null || n - spare - side.part + (least + side.uneven) - SPARE * CROSSING - 1.0 < best;
    }

    private double edges(int n, double spare, double x, double y, double z, double vx, double vz, double speed, double reach, double crest, double climbed, double shallow, Node node, double best, boolean enters, double enterX, double enterZ) {
        for (double down = 0.0; n - spare - SOONEST + shelf.leastEdge < best && (down == 0.0 || climbed - down > shallow); down += BAND) {
            for (Spot kick : at(shelf.edges, climbed - down)) {
                if (n - spare - SOONEST + kick.least >= best) {
                    break;
                }
                Side side = sides[kick.side];
                if (!side.open || n - spare - SOONEST + 1.0 - side.part + kick.least >= best) {
                    continue;
                }
                double after = side.table == null ? kick.after(crest - down, KICK) : read(side.table, kick.low, crest - down, KICK) + side.uneven;
                if (n - spare - side.part + after - SPARE * CROSSING - 1.0 >= best) {
                    continue;
                }
                double ticks = n - spare - side.part + after + kick.behind(x, z, reach) - Math.max(0.0, Math.min(1.0, HASTE * (kick.outX * vx + kick.outZ * vz)));
                ticks += ticks < best ? leap(kick, x, y - down, z, vx, vz, reach, speed) : 0.0;
                if (ticks < best) {
                    best = ticks;
                    aimed(node, kick, x, z, enters, enterX, enterZ);
                }
            }
        }
        return best;
    }

    private void aimed(Node node, Spot kick, double x, double z, boolean enters, double enterX, double enterZ) {
        node.near = false;
        aim(kick.rect, x, z);
        if (enters && node.kicked) {
            aimed[0] = enterX;
            aimed[1] = enterZ;
        }
    }

    private boolean touches(double x, double y, double z, double reach) {
        for (Spot wall : walls) {
            if ((only == null || wall.pool == only) && y > wall.pool[2] && y < wall.pool[3] && (wall.alongX ? Math.abs(x - wall.rect[0]) : Math.abs(z - wall.rect[4])) <= reach + TOUCH && off(wall.pool, x, z) <= reach) {
                return true;
            }
        }
        return false;
    }

    private static double outside(double at, double edge, double side) {
        return side * (at - edge) > 0.0 ? edge : at;
    }

    private boolean blocked(double x, double y, double z, double reach) {
        return !free(x, y, z) && !free(x + reach, y, z) && !free(x - reach, y, z) && !free(x, y, z + reach) && !free(x, y, z - reach);
    }

    private static final class Side {
        final Spot spot;
        final double least;
        boolean open;
        double part;
        double uneven;
        float[] table;

        Side(Spot spot) {
            this.spot = spot;
            this.least = spot.rise == null ? 0.0 : spot.kicked(spot.rise);
        }
    }

    private final class Shelf {
        final Spot[][] edges;
        final Spot[][] lifts;
        final double leastEdge;
        final double leastLift;

        Shelf(double[] pool, int high) {
            edges = new Spot[high][];
            lifts = new Spot[high][];
            for (int i = 0; i < high; i++) {
                Spot[] all = bands.getOrDefault(lowest + i, NONE);
                edges[i] = Arrays.stream(all).filter(kick -> (pool == null || kick.pool == pool) && kick.lift == -NEVER).sorted(Comparator.comparingDouble(kick -> kick.least)).toArray(Spot[]::new);
                lifts[i] = Arrays.stream(all).filter(kick -> (pool == null || kick.pool == pool) && kick.lift > -NEVER).sorted(Comparator.comparingDouble(kick -> kick.least)).toArray(Spot[]::new);
            }
            leastEdge = kicks.stream().filter(kick -> (pool == null || kick.pool == pool) && kick.lift == -NEVER).mapToDouble(kick -> kick.least).min().orElse(NEVER);
            leastLift = kicks.stream().filter(kick -> (pool == null || kick.pool == pool) && kick.lift > -NEVER).mapToDouble(kick -> kick.least).min().orElse(NEVER);
        }
    }

    private Spot[] at(Spot[][] spots, double y) {
        int band = band(y) - lowest;
        return band < 0 || band >= spots.length ? NONE : spots[band];
    }

    private void aim(double[] rect, double x, double z) {
        aimed[0] = Math.max(rect[0], Math.min(rect[1], x)) - x;
        aimed[1] = Math.max(rect[4], Math.min(rect[5], z)) - z;
    }

    private static double part(double reach, double miss, double speed) {
        return speed <= 0.0 ? 0.0 : Math.min(1.0, (reach - miss) / (speed + 0.1));
    }

    private double dropped(double y, double apart) {
        double vy = KICK;
        double pace = MovementRules.SPRINT_AIR_PUSH + RUN_IN;
        double at = 0.0;
        double down = 0.0;
        int ticks = 0;
        while (y >= region.min.y && ticks < FAR) {
            down = -vy;
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            at += pace;
            pace = pace * MovementRules.AIR_DRAG + MovementRules.SPRINT_AIR_PUSH;
            ticks++;
        }
        return down < fall || at < apart ? NEVER : ticks;
    }

    private double falls(double x, double y, double z, double vx, double vy, double vz, Node node, double best) {
        double speed = 0.0;
        double reach = 0.0;
        for (int n = 0; n < best && n < FAR; n++) {
            double before = y;
            double last = reach;
            double lastX = x;
            double lastZ = z;
            speed += n == 0 ? node.push : n == 1 ? node.later : MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            x += vx;
            z += vz;
            y += vy;
            speed *= MovementRules.AIR_DRAG;
            vx *= MovementRules.AIR_DRAG;
            vz *= MovementRules.AIR_DRAG;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (before >= region.min.y && y < region.min.y) {
                double miss = off(place, x, z);
                double spare = before - y < fall || miss > reach || off(place, lastX, lastZ) > last + rim ? -NEVER : springs(x, z, vx, vz, reach, speed, (before - y - MovementRules.GRAVITY) * MovementRules.FALL_DRAG);
                if (spare < 0.0) {
                    return best;
                }
                double ticks = n + 1 - part(reach, miss, speed) + tight(spare);
                if (ticks >= best) {
                    return best;
                }
                node.near = true;
                aim(place, x, z, reach - miss, spare);
                return ticks;
            }
        }
        return best;
    }

    private double climb(double y, double vy, double[] ladder) {
        double floor = region.min.y;
        int ticks = 0;
        while (y < ladder[3] && ladder[6] != STAND) {
            y += Math.max(vy, -MovementRules.LADDER_FALL);
            vy = (Math.max(vy, MovementRules.LADDER_CLIMB) - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            ticks++;
        }
        if (y < floor && y + Math.max(0.0, vy) * CARRY < floor) {
            return NEVER;
        }
        double down = 0.0;
        while ((y >= floor || vy > 0.0) && ticks < AHEAD) {
            down = -vy;
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            ticks++;
        }
        if (fall > 0.0 && down < fall) {
            return NEVER;
        }
        double dx = Math.max(0.0, Math.max(region.min.x - ladder[1], ladder[0] - region.max.x));
        double dz = Math.max(0.0, Math.max(region.min.z - ladder[5], ladder[4] - region.max.z));
        return Math.max(ticks, Math.sqrt(dx * dx + dz * dz) / RUN);
    }

    private double springs(double x, double z, double vx, double vz, double reach, double speed, double vy) {
        if (beyond.isEmpty()) {
            return NEVER;
        }
        double best = -NEVER;
        double y = region.min.y;
        double push = SPRING_PUSH;
        double drag = SPRING_DRAG;
        for (int n = 0; n < AHEAD && y >= region.min.y; n++) {
            double before = y;
            speed += push;
            reach += speed;
            x += vx;
            z += vz;
            y += vy;
            speed *= drag;
            vx *= drag;
            vz *= drag;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            push = MovementRules.SPRINT_AIR_PUSH;
            drag = MovementRules.AIR_DRAG;
            for (double[] to : beyond) {
                boolean there = to[2] == to[3] ? before >= to[2] && y < to[2] : y >= to[2] && y < to[3];
                double spare = there ? reach + FINE - off(to, x, z) : -NEVER;
                if (spare > best) {
                    best = spare;
                    after[0] = Math.max(to[0], Math.min(to[1], x)) - x;
                    after[1] = Math.max(to[4], Math.min(to[5], z)) - z;
                }
            }
        }
        return best;
    }

    private double leap(Spot kick, double x, double y, double z, double vx, double vz, double reach, double speed) {
        if (beyond.isEmpty() || kick.rise == null || kick.rise == kick.chained) {
            return 0.0;
        }
        double sx = Math.max(kick.rect[0], Math.min(kick.rect[1], x));
        double sz = Math.max(kick.rect[4], Math.min(kick.rect[5], z));
        double wide = Math.max(0.0, reach - off(kick.rect, x, z));
        double gained = speed;
        double sideX = kick.alongX ? 0.0 : vx;
        double sideZ = kick.alongX ? vz : 0.0;
        double vy = KICK;
        for (int n = 0; n < FAR; n++) {
            double before = y;
            gained += MovementRules.SPRINT_AIR_PUSH;
            wide += gained;
            sx += sideX;
            sz += sideZ;
            y += vy;
            gained *= MovementRules.AIR_DRAG;
            sideX *= MovementRules.AIR_DRAG;
            sideZ *= MovementRules.AIR_DRAG;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (before >= region.min.y && y < region.min.y) {
                double miss = off(place, sx, sz);
                return before - y < fall || miss > wide ? MOST_TIGHT : tight(springs(sx, sz, sideX, sideZ, wide, gained, (before - y - MovementRules.GRAVITY) * MovementRules.FALL_DRAG));
            }
        }
        return MOST_TIGHT;
    }

    private static double tight(double spare) {
        return Math.min(MOST_TIGHT, TIGHT * (1.0 - Math.min(1.0, spare / SPARE_ROOM)));
    }

    private void aim(double[] rect, double x, double z, double here, double there) {
        if (there < here && (after[0] != 0.0 || after[1] != 0.0)) {
            aimed[0] = after[0];
            aimed[1] = after[1];
        } else {
            aim(rect, x, z);
        }
    }

    private double stands(FastPlayer p) {
        double x = p.posX;
        double y = p.posY;
        double z = p.posZ;
        double vx = p.motionX;
        double vy = p.motionY;
        double vz = p.motionZ;
        double reach = 0.0;
        double speed = 0.0;
        if (p.onGround) {
            return takeoff(x, y, z, vx, vz, 0.0, 0.0);
        }
        for (int n = 1; n < AHEAD; n++) {
            double before = y;
            double lastX = x;
            double lastZ = z;
            double last = reach;
            speed += MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            speed *= MovementRules.AIR_DRAG;
            x += vx;
            z += vz;
            vx *= MovementRules.AIR_DRAG;
            vz *= MovementRules.AIR_DRAG;
            y += vy;
            double down = vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (down >= 0.0) {
                continue;
            }
            if (before < lowest * BAND - JUMP_HIGH) {
                return NEVER;
            }
            double least = NEVER;
            double[] stand = null;
            double wide = last + MovementRules.HALF_WIDTH;
            FastWorld world = worlds[0];
            for (int by = (int) Math.floor(y) - 1; by < before; by++) {
                for (int bx = (int) Math.floor(lastX - wide); bx <= Math.floor(lastX + wide); bx++) {
                    for (int bz = (int) Math.floor(lastZ - wide); bz <= Math.floor(lastZ + wide); bz++) {
                        BlockKind kind = world.at(bx, by, bz);
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = kind.boxes;
                            int o = i * 6;
                            double top = by + b[o + 4];
                            if (top > before || top < y) {
                                continue;
                            }
                            double[] rect = {bx + b[o] - MovementRules.HALF_WIDTH, bx + b[o + 3] + MovementRules.HALF_WIDTH, top, top,
                                    bz + b[o + 2] - MovementRules.HALF_WIDTH, bz + b[o + 5] + MovementRules.HALF_WIDTH};
                            double miss = off(rect, x, z);
                            if (off(rect, lastX, lastZ) <= last && clear(rect, lastX, lastZ)) {
                                double sx = Math.max(rect[0], Math.min(rect[1], x));
                                double sz = Math.max(rect[4], Math.min(rect[5], z));
                                double spare = Math.max(0.0, reach - miss);
                                double ticks = onward(sx + CARRY * vx, top, sz + CARRY * vz, spare);
                                if (ticks < least) {
                                    least = ticks;
                                    stand = new double[]{sx, top, sz, spare};
                                }
                            }
                        }
                    }
                }
            }
            if (stand != null) {
                return n + takeoff(stand[0], stand[1], stand[2], vx, vz, stand[3], speed);
            }
        }
        return NEVER;
    }

    private boolean clear(double[] rect, double x, double z) {
        return free(Math.max(rect[0] + FINE, Math.min(rect[1] - FINE, x)), rect[2], Math.max(rect[4] + FINE, Math.min(rect[5] - FINE, z)));
    }

    private double onward(double x, double y, double z, double spare) {
        double best = NEVER;
        double nearest = NEVER;
        for (double[] kick : posts) {
            nearest = kick[2] > y + JUMP_HIGH || kick[3] >= NEVER ? nearest : Math.min(nearest, off(kick, x, z));
        }
        for (double[] kick : posts) {
            if (kick[2] > y + JUMP_HIGH || kick[3] >= NEVER || off(kick, x, z) > Math.max(JUMP_FAR, nearest + STAND)) {
                continue;
            }
            double ticks = Math.max(TAKEOFF, Math.max(0.0, off(kick, x, z) - spare) / RUN) + kick[3];
            if (ticks < best) {
                best = ticks;
                aim(kick, x, z);
            }
        }
        return best;
    }

    private static final class Node {
        final FastPlayer player = new FastPlayer();
        Node before;
        int keys;
        float yaw;
        boolean kicked;
        boolean bathed;
        boolean held;
        boolean near;
        boolean beyond;
        double[] pool;
        double push = MovementRules.SPRINT_AIR_PUSH;
        double later = MovementRules.SPRINT_AIR_PUSH;
        double left;
        double aimX;
        double aimZ;

        int stage() {
            return held ? 3 : kicked ? near ? 2 : beyond ? BEYOND : 1 : player.onGround ? GROUNDED : 0;
        }
    }

    StringBuilder trace;
    FastPlayer[] watch;

    boolean over() {
        return over;
    }

    private void start(int most) {
        layer = new ArrayList<Node>();
        Node start = new Node();
        start.player.copyFrom(from);
        layer.add(start);
        guided = guide.length > 0 && guideKeys != null ? start : null;
        until = most;
    }

    private void again() {
        estimates.clear();
        looks();
    }

    void narrow() {
        cap = full / 2;
    }

    private boolean wider(int most) {
        if (cap == full) {
            return exactly(most);
        }
        cap = full;
        hoped = NEVER;
        start(most);
        tick = -1;
        return true;
    }

    private boolean exactly(int most) {
        if (!quick || !twice || exact || work >= SECOND_WORK || !chained()) {
            return false;
        }
        exact = true;
        hoped = NEVER;
        again();
        start(most);
        tick = -1;
        return true;
    }

    private void expand(List<Node> nodes, Map<Long, Node> next, List<Node> ends) {
        Node child = new Node();
        aimed[0] = 0.0;
        aimed[1] = 0.0;
        entry[0] = 0.0;
        entry[1] = 0.0;
        movement.world(worlds[Math.min(tick, worlds.length - 1)]);
        for (Node node : nodes) {
            FastPlayer p = node.player;
            boolean wet = wet(p.posX, p.posY, p.posZ, 0.0);
            boolean jumps = p.onGround && p.jumpTicks <= 1;
            boolean narrow = quick && tick > 0 && !node.bathed && !node.kicked && !node.held;
            double turn = (tick * 137.508 + phase) % (360.0 / turns);
            for (int i = -3; i < turns + SIDES + FAN.length; i++) {
                double heading = i >= turns + SIDES ? Angles.deg(StrictMath.atan2(-node.aimX, node.aimZ)) + FAN[i - turns - SIDES] : i >= turns ? (i - turns) * 360.0 / SIDES : i >= 0 ? turn + i * 360.0 / turns
                        : i == -1 ? Angles.deg(StrictMath.atan2(-node.aimX, node.aimZ)) : i == -2 ? Angles.deg(StrictMath.atan2(p.motionX, -p.motionZ)) : 0.0;
                float yaw = (float) (heading + 45.0);
                if (i == -3) {
                    step(node, child, 0, p.yaw, next, ends);
                    if (wet) {
                        step(node, child, FastMovement.JUMP, p.yaw, next, ends);
                    }
                    continue;
                }
                if (narrow && i >= 0 && i < turns && i % (turns / FEW) != 0) {
                    continue;
                }
                if (wet || jumps) {
                    step(node, child, BOTH | FastMovement.JUMP, yaw, next, ends);
                }
                if (jumps) {
                    step(node, child, FORWARD | FastMovement.JUMP, (float) heading, next, ends);
                }
                if (!wet && !narrow || i >= turns || i % (turns / FEW) == 0) {
                    step(node, child, BOTH, yaw, next, ends);
                }
            }
        }
    }

    long helped() {
        return helped;
    }

    private RouteChainKick helper() {
        RouteChainKick helper;
        synchronized (helpers) {
            helper = helpers.pollLast();
        }
        if (helper == null || helper.exact != exact) {
            helper = new RouteChainKick(worlds, from, goal, full, turns, known);
            if (exact && !helper.exact) {
                helper.exact = true;
                helper.again();
            }
            helper.takeoffs = takeoffs;
            helper.estimates = estimates;
        }
        helper.quick = quick;
        helper.phase = phase;
        helper.tick = tick;
        helper.latest = latest;
        helper.limits = limits;
        return helper;
    }

    private List<Node> part(int part) {
        return layer.subList(part * PART, Math.min(layer.size(), (part + 1) * PART));
    }

    private RouteChainCrew.Hand hand(RouteChainKick by, List<Map<Long, Node>> found, List<List<Node>> done, AtomicLong more) {
        return new RouteChainCrew.Hand() {
            @Override
            public void take(int part) {
                long before = by.work;
                by.expand(part(part), found.get(part), done.get(part));
                if (by != RouteChainKick.this) {
                    more.addAndGet(by.work - before);
                }
            }

            @Override
            public void rest() {
                if (by != RouteChainKick.this) {
                    synchronized (helpers) {
                        helpers.addLast(by);
                    }
                }
            }
        };
    }

    private void expand(Map<Long, Node> next, List<Node> ends) {
        int parts = (layer.size() + PART - 1) / PART;
        List<Map<Long, Node>> found = new ArrayList<Map<Long, Node>>();
        List<List<Node>> done = new ArrayList<List<Node>>();
        for (int i = 0; i < parts; i++) {
            found.add(new LinkedHashMap<Long, Node>());
            done.add(new ArrayList<Node>());
        }
        if (parts > 1 && crew != null && crew.rests()) {
            AtomicLong more = new AtomicLong();
            crew.all(parts, hand(this, found, done, more), () -> hand(helper(), found, done, more));
            work += more.get();
            helped += more.get();
        } else {
            for (int i = 0; i < parts; i++) {
                expand(part(i), found.get(i), done.get(i));
            }
        }
        for (int i = 0; i < parts; i++) {
            for (Map.Entry<Long, Node> e : found.get(i).entrySet()) {
                Node known = next.get(e.getKey());
                if (known == null || e.getValue().left < known.left) {
                    next.put(e.getKey(), e.getValue());
                }
            }
            ends.addAll(done.get(i));
        }
    }

    int search(int most, BooleanSupplier stopped, RouteChainGrab.Caught landed) {
        if (layer == null) {
            start(most);
        }
        for (; !over && !stopped.getAsBoolean(); tick++) {
            if (tick >= until || layer.isEmpty()) {
                over = ashore > 0 || !wider(most);
                continue;
            }
            Map<Long, Node> next = new HashMap<Long, Node>();
            List<Node> ends = new ArrayList<Node>();
            latest = tick == 0 || guide.length > 0 ? NEVER : until - tick - 1 + room + FINE;
            limits = limits();
            expand(next, ends);
            if (!ends.isEmpty()) {
                Set<List<Long>> told = new HashSet<List<Long>>();
                for (Node end : ends) {
                    FastPlayer p = end.player;
                    if (told.size() < MOST_ENDS && told.add(Arrays.asList(Math.round(p.posX * 4.0), Math.round(p.posZ * 4.0), Math.round(p.motionX * 10.0), Math.round(p.motionZ * 10.0)))) {
                        offer(end, tick + 1, landed);
                    }
                }
                ashore = ashore == 0 ? tick + 1 : ashore;
                until = ashore + more;
                if (tick + 1 >= until || next.isEmpty()) {
                    over = true;
                    return ashore;
                }
            }
            if (tick == 0) {
                int horizon = (int) Math.min(NEVER, Math.ceil(next.values().stream().mapToDouble(node -> node.left).min().orElse(0.0)) + LONGER);
                until = Math.min(most, horizon);
                room = loose ? Math.max(ROOM, horizon - until + ROOM) : ROOM;
            }
            List<Node> beside = beside(next);
            double last = until - tick - 1 + room;
            next.values().removeIf(node -> node.left > last);
            layer = keep(next);
            if (trace != null && watch != null && tick + 1 < watch.length) {
                watched(new ArrayList<Node>(next.values()), last);
            }
            guided();
            Set<Node> had = beside.isEmpty() ? null : new HashSet<Node>(layer);
            for (Node node : beside) {
                if (had.add(node)) {
                    layer.add(node);
                }
            }
            double now = NEVER;
            boolean swum = false;
            boolean holds = false;
            for (Node node : layer) {
                now = Math.min(now, tick + 1 + node.left);
                swum |= node.bathed;
                holds |= LEAN && node.held;
            }
            hoped = lean() ? recent(now) : Math.min(hoped, now);
            hopeful = tick == 0 ? now : Math.min(hopeful, now);
            if (lean() && now > hopeful + LEAN_MOST || now > hoped + (fall > 0.0 || holds ? DRIFTS_FAR : swum ? DRIFTS : LEAN ? LEAN_DRY : DRIFTS_DRY)) {
                over = ashore > 0 || !swum && cap == full || !wider(most);
                continue;
            }
            if (trace != null) {
                int[] of = new int[STAGES];
                double least = NEVER;
                for (Node node : layer) {
                    of[node.stage()]++;
                    least = Math.min(least, node.left);
                }
                trace.append(String.format(java.util.Locale.ROOT, "%n%d: %d of %d stages %s least %.2f work %.2fM", tick + 1, layer.size(), next.size(), Arrays.toString(of), tick + 1 + least, work / 1.0e6));
                boolean[] told = new boolean[STAGES];
                for (Node node : layer) {
                    if (!told[node.stage()]) {
                        told[node.stage()] = true;
                        FastPlayer p = node.player;
                        trace.append(String.format(java.util.Locale.ROOT, "%n   %d: %.2f at %.3f %.3f %.3f v %.3f %.3f %.3f", node.stage(), node.left, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ));
                    }
                }
            }
        }
        return over && ashore > 0 ? ashore : -1;
    }

    private void step(Node node, Node child, int keys, float yaw, Map<Long, Node> next, List<Node> ends) {
        FastPlayer p = child.player;
        p.copyFrom(node.player);
        p.yaw = yaw;
        movement.tick(p, keys);
        work++;
        child.kicked = node.kicked || p.motionY == KICK && p.collidedHorizontally;
        child.bathed = node.bathed || p.inWater;
        child.held = node.held || holds(p) && child.kicked;
        child.pool = fall > 0.0 && p.inWater ? bath(p, node.pool) : node.pool;
        child.beyond = node.beyond || node.pool != null && child.pool != node.pool;
        child.push = p.jumpMovementFactor;
        child.later = p.collidedHorizontally ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        boolean done = p.onGround && reached(p);
        if (p.onGround && (child.bathed || child.held) && !done) {
            return;
        }
        long key = key(p, child);
        Node known = next.get(key);
        double most = Math.min(latest, limits[kind(child)]);
        child.left = done ? 0.0 : left(p, child, known == null ? most : Math.min(most, known.left));
        if (child.left >= NEVER || !done && known != null && known.left <= child.left) {
            return;
        }
        Node kept = new Node();
        kept.player.copyFrom(p);
        kept.before = node;
        kept.keys = keys;
        kept.yaw = yaw;
        kept.kicked = child.kicked;
        kept.bathed = child.bathed;
        kept.held = child.held;
        kept.near = child.near;
        kept.pool = child.pool;
        kept.beyond = child.beyond;
        kept.left = child.left;
        kept.aimX = aimed[0];
        kept.aimZ = aimed[1];
        if (done) {
            ends.add(kept);
        } else {
            next.put(key, kept);
        }
    }

    private void watched(List<Node> all, double last) {
        FastPlayer q = watch[tick + 1];
        Node own = new Node();
        own.player.copyFrom(q);
        for (int i = 1; i <= tick + 1; i++) {
            own.kicked |= watch[i].motionY == KICK && watch[i].collidedHorizontally;
            own.bathed |= watch[i].inWater;
            own.pool = fall > 0.0 && watch[i].inWater ? bath(watch[i], own.pool) : own.pool;
        }
        own.push = q.jumpMovementFactor;
        own.later = q.collidedHorizontally ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        own.left = left(q, own);
        trace.append(String.format(java.util.Locale.ROOT, "%nWATCH %d stage %d left %.2f truly %d, cut at %.2f, at %.2f %.2f %.2f v %.3f %.3f %.3f", tick + 1, own.stage(), own.left, watch.length - tick - 2, last, q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ));
        Set<Node> kept = new HashSet<Node>(layer);
        for (int round = 0; round < 2; round++) {
            Node near = null;
            double least = NEVER;
            for (Node node : round == 0 ? all : layer) {
                FastPlayer p = node.player;
                double away = Math.abs(p.posX - q.posX) + Math.abs(p.posY - q.posY) + Math.abs(p.posZ - q.posZ) + 5.0 * (Math.abs(p.motionX - q.motionX) + Math.abs(p.motionY - q.motionY) + Math.abs(p.motionZ - q.motionZ));
                if (away < least) {
                    least = away;
                    near = node;
                }
            }
            if (near != null) {
                int rank = 0;
                for (Node node : all) {
                    rank += node.left < near.left && node.stage() == near.stage() ? 1 : 0;
                }
                trace.append(String.format(java.util.Locale.ROOT, "%n   %s %.3f off, left %.2f, stage %d rank %d of %d, %s", round == 0 ? "found" : "kept", least, near.left, near.stage(), rank, all.size(), kept.contains(near) ? "kept" : "dropped"));
            }
        }
    }

    private boolean lean() {
        return LEAN && fall == 0.0;
    }

    private double recent(double now) {
        nows[tick % LEAN_TICKS] = now;
        double least = now;
        for (int i = 0; i < Math.min(tick, LEAN_TICKS); i++) {
            least = Math.min(least, nows[i]);
        }
        return least;
    }

    private static int kind(Node node) {
        return node.held ? 0 : node.kicked ? 1 : node.player.onGround ? 2 : 3;
    }

    private double[] limits() {
        double[] out = {NEVER, NEVER, NEVER, NEVER};
        if (tick == 0 || guide.length > 0) {
            return out;
        }
        for (Node node : layer) {
            out[kind(node)] = Math.min(out[kind(node)], node.left - 1.0 + SLACK);
        }
        return out;
    }

    private double[] bath(FastPlayer p, double[] last) {
        for (double[] pool : pools) {
            if (p.posY > pool[2] && p.posY < pool[3] && near(pool, p.posX, p.posZ, BAND)) {
                return pool;
            }
        }
        return last;
    }

    private boolean holds(FastPlayer p) {
        for (double[] ladder : ladders) {
            if (ladder[6] != STAND && p.posY >= ladder[2] && p.posY < ladder[3] && off(ladder, p.posX, p.posZ) == 0.0) {
                return true;
            }
        }
        return false;
    }

    private boolean reached(FastPlayer p) {
        return p.posX >= region.min.x && p.posX <= region.max.x && p.posZ >= region.min.z && p.posZ <= region.max.z && (fall == 0.0 || springs(p.posX, p.posZ, p.motionX, p.motionZ, 0.0, 0.0, p.motionY) >= 0.0)
                && goal.reached(new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ), p.onGround, p.sprinting, p.sneaking,
                p.collidedHorizontally, null, p.yaw));
    }

    private static long key(FastPlayer p, Node node) {
        long h = Math.round(p.posX * 32.0);
        h = h * 0x9E3779B97F4A7C15L + Math.round(p.posZ * 32.0);
        h = h * 0x9E3779B97F4A7C15L + Math.round(p.posY * 16.0);
        h = h * 0x9E3779B97F4A7C15L + Math.round(p.motionX * 50.0);
        h = h * 0x9E3779B97F4A7C15L + Math.round(p.motionZ * 50.0);
        h = h * 0x9E3779B97F4A7C15L + Math.round(p.motionY * 32.0);
        h ^= h >>> 29;
        return h * 16L + (p.onGround ? 1 : 0) + (node.kicked ? 2 : 0) + (node.held ? 4 : 0) + (node.push + node.later > 2 * MovementRules.AIR_PUSH + MovementRules.AIR_PUSH / 2 ? 8 : 0);
    }

    private List<Node> keep(Map<Long, Node> next) {
        List<Node> all = new ArrayList<Node>(next.values());
        all.sort((a, b) -> Double.compare(a.left, b.left));
        int[] kept = new int[STAGES];
        int[] phases = new int[STAGES];
        Map<Integer, int[]> alike = new HashMap<Integer, int[]>();
        for (Node node : all) {
            alike.computeIfAbsent(phase(node), k -> {
                phases[node.stage()]++;
                return new int[1];
            });
        }
        List<Node> out = new ArrayList<Node>();
        Map<Long, int[]> crowds = new HashMap<Long, int[]>();
        double[] least = new double[STAGES];
        Arrays.fill(least, NEVER);
        int[][] late = new int[STAGES][LATER];
        boolean[] taken = new boolean[all.size()];
        int[] room = new int[STAGES];
        Arrays.fill(room, cap);
        if (quick && all.stream().noneMatch(node -> node.bathed)) {
            room[0] = cap / 2;
            room[GROUNDED] = cap / 2;
        } else if (all.stream().anyMatch(node -> node.kicked)) {
            room[0] = quick ? cap / 2 : cap;
            room[GROUNDED] = cap / LATER;
        }
        if (LEAN && quick) {
            for (int i = 0; i < STAGES; i++) {
                room[i] = Math.min(room[i], cap * (fall > 0.0 ? LEAN_DIVE : LEAN_ROOM)[i] / LEAN_PARTS);
            }
        }
        if (lean() && quick && !all.isEmpty()) {
            double most = all.get(0).left + LEAN_GROUND;
            for (int i = 0; i < taken.length; i++) {
                taken[i] = all.get(i).left > most && all.get(i).stage() == GROUNDED;
            }
        }
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < taken.length; i++) {
                Node node = all.get(i);
                int stage = node.stage();
                least[stage] = Math.min(least[stage], node.left);
                int[] behind = late[stage];
                int by = (int) Math.min(LATER - 1, node.left - least[stage]);
                int[] same = alike.get(phase(node));
                int[] near = crowds.computeIfAbsent(place(node), k -> new int[1]);
                if (taken[i] || kept[stage] >= room[stage] || round == 0 && behind[by] >= room[stage] / LATER || same[0] >= cap / Math.min(ALIKE, phases[stage]) || near[0] >= CROWD) {
                    continue;
                }
                taken[i] = true;
                behind[by]++;
                near[0]++;
                same[0]++;
                kept[stage]++;
                out.add(node);
            }
        }
        return out;
    }

    private static long place(Node node) {
        return ((Math.round(node.player.posX * CELLS) & 0xFFFFFL) << 20 | Math.round(node.player.posZ * CELLS) & 0xFFFFFL) << 20 | phase(node) & 0xFFFFFL;
    }

    private static int phase(Node node) {
        return (int) (Math.round(node.player.posY * 8.0) * 256 + Math.round(node.player.motionY * 8.0) * GROUPS + node.stage());
    }

    private void offer(Node end, int ticks, RouteChainGrab.Caught landed) {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        Node at = end;
        for (int i = ticks - 1; i >= 0; i--) {
            keys[i] = at.keys;
            yaws[i] = at.yaw;
            at = at.before;
        }
        FastPlayer p = from.copy();
        Movement189 again = Movement189.on(worlds[0]);
        for (int i = 0; i < ticks; i++) {
            p.yaw = yaws[i];
            again.world(worlds[Math.min(i, worlds.length - 1)]);
            again.tick(p, keys[i]);
        }
        if (p.onGround && reached(p)) {
            landed.at(p, keys, yaws);
        }
    }
}
