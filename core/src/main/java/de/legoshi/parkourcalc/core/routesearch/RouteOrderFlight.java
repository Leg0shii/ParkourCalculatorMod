package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

final class RouteOrderFlight {

    static final double AHEAD = 4.9;
    private static final boolean REACHES = !"false".equals(System.getProperty("pkc.order.reaches"));
    private static final int REACH_TICKS = 4;
    private static final double REACH = 0.9;
    private static final double BODY = WindowScene.BODY;
    private static final double SAME = 1.0e-6;
    private static final boolean STEPS_HOLD = Boolean.parseBoolean(System.getProperty("pkc.order.stepsHold", String.valueOf(RouteOrder.LEDGES)));
    private static final boolean STEPS_CLEAR = !"false".equals(System.getProperty("pkc.order.stepsClear"));
    private static final boolean BUMPS_BORNE = !"false".equals(System.getProperty("pkc.order.bumpsBorne"));
    private static final double LOOSE = 100.0;
    private static final double SURELY = 1.0e-7;
    private static final double CERTAIN = 6.25e-6;
    private static final double HARDLY = 1.1;
    private static final double NEARBY = 0.04;
    private static final double SEEN = 0.25;
    private static final int ANEW = 3;
    private static final double CLOSE = 2.5e-3;
    private static final double FINEST = 2.0e-5;
    private static final double STRAIGHTER = 0.95;
    private static final int QUICKLY = 2;
    private static final boolean KEEPS = !"false".equals(System.getProperty("pkc.order.keepsCrossing"));
    private static final double CLEARLY = 0.25;
    private static final int HOME = 8;
    private static final int PAIRS = Integer.getInteger("pkc.order.pairs", 4);
    private static final int HOMES = Integer.getInteger("pkc.order.homes", 2);
    static final int LATE = 9;
    static final int SLOWS = 10;
    static final int PATH = 12;
    private static final boolean PATHS = !"false".equals(System.getProperty("pkc.order.paths"));
    private static final int MOST_CLAMPS = 3;
    private static final boolean BRUSHES_SLOW = !"false".equals(System.getProperty("pkc.order.brushesSlow"));
    private static final boolean CLAMPS = !"false".equals(System.getProperty("pkc.order.clamps"));
    private static final double SLOWER = 1.0e-3;
    private static final double INSIDE = 1.0e-3;
    private static final double FITS = 2.5e-11;
    private static final double ROOMY = 0.04;
    double fits = FITS;
    private static final int LONGER = 200;
    private static final double STIFFER = 1.0e6;
    private static final int ROUNDS = 30;
    private static final double BURIED = 5.0;
    private static final double DEEP = 0.05;
    private static final double BEYOND = 3.0;
    private static final double WALKING = 0.02 / 0.026;
    private static final double ALIKE = 0.03;
    private static final int AROUND = 3;
    private static final double BESIDES = 1.0;
    private static final double FLOATS = 1.0e-6;
    private static final int WHOLE = 14;
    private static final int WHOLE_ROUNDS = 8;
    private static final double NEARLY = 0.999;
    private static final double HALFWAY = 0.7;
    private static final double NARROW = 4.0e-3;
    static final double STILL = 0.005;
    private static final double WALKS = 0.021;
    private static final boolean GAPS_RUN = Boolean.parseBoolean(System.getProperty("pkc.order.gapsRun", String.valueOf(RouteOrder.LEDGES)));
    private static final double SLANTS = 0.30604;
    private static final boolean TOUCH_WALKS = !"false".equals(System.getProperty("pkc.order.touchWalks"));
    private static final double LEAPS = 0.2;
    private static final boolean TOUCH_SLOWS = Boolean.parseBoolean(System.getProperty("pkc.order.touchSlows", String.valueOf(RouteOrder.LEDGES)));
    private static final int FIRMER = 4;
    private static final int FIRMEST = 8;
    private static final double HEAVIER = 3.0;
    private static final double FIRM = 0.93;
    private static final boolean FITTING = !"false".equals(System.getProperty("pkc.order.fitting"));
    private static final boolean HELD = !"false".equals(System.getProperty("pkc.order.held"));
    private static final double PRESSES = 0.01;
    private static final double WALKED = 0.3;
    private static final boolean KEEPS_WANTED = !"false".equals(System.getProperty("pkc.order.keepsWanted"));
    private static final double WANTS = Double.parseDouble(System.getProperty("pkc.order.wants", "8.0"));
    private static final double LEANS = 1.0;
    private static final boolean BOTH_SIDES = !"false".equals(System.getProperty("pkc.order.bothSides"));
    private static final double STILL_ROOM = 2.0e-4;
    private static final int BUMPS = 3;
    private static final int TURNS = 10;
    private static final int ROUNDED = 5;
    private static final double ROUNDED_FROM = 25.0;
    private static final int CORNERS = 8;
    private static final double LIGHT = 1.0e-3;
    private static final boolean PAID = Boolean.getBoolean("pkc.order.paid");
    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.order.rough", "0.003"));
    private static final boolean LEAST = !"false".equals(System.getProperty("pkc.order.least"));
    private static final double SAME_SPEED = 2.0e-5;
    static final boolean RESTORES = !"false".equals(System.getProperty("pkc.order.restores"));
    private static final boolean CLAMPS_NOW = !"false".equals(System.getProperty("pkc.order.clampsNow"));
    private static final boolean WARM = !"false".equals(System.getProperty("pkc.order.warm"));
    private static final double TURNS_FROM = 1.0;
    private static final int EARLIER = 1;
    private static final double FAR = 0.5;
    private static final double SAME_CATCH = 0.0101;
    private static final double GIVE_UP = 0.0225;
    private static final boolean CHANGES = !"false".equals(System.getProperty("pkc.order.changes"));
    private static final boolean NEARER = !"false".equals(System.getProperty("pkc.order.besides"));
    private static final double LESS = 0.8;
    private static final double PRESSED = 1.0e-6;
    private static final double TOUCHES = 1.0e-5;
    private static final int MOST_TOUCHES = 24;
    private static final int SWEEPS = 60;
    private static final double CELL = 0.501 / PlanMap.PER_BLOCK;
    private static final double STRIDE = 0.55;
    private static final double CLEAR = 5.0e-4;
    private static final double SAME_SIDE = 0.05;
    private static final double SNEAKING = 0.3 * 0.98 * Math.sqrt(2.0);
    private static final double WISH = 0.05;
    double wishes = WISH;
    private static final double STRAIGHT = 0.98;

    static final class Tiles {
        private final double[][] blocks;
        private final Map<Long, List<double[]>> near = new HashMap<Long, List<double[]>>();
        private int gridX;
        private int gridZ;
        private int gridWide;
        private int gridDeep;
        private List<double[]>[] grid;

        private Tiles(double[][] blocks) {
            this.blocks = blocks;
            for (double[] b : blocks) {
                for (int x = (int) Math.floor(b[0]); x <= Math.floor(b[1]); x++) {
                    for (int z = (int) Math.floor(b[2]); z <= Math.floor(b[3]); z++) {
                        near.computeIfAbsent(Scene.key(x, z), k -> new ArrayList<double[]>()).add(b);
                    }
                }
            }
            grid();
        }

        static Tiles of(PlanMap map, PlanMap whole) {
            PlanMap keeper = whole.blocks == map.blocks ? whole : map;
            Tiles known = keeper.tiles;
            if (known == null || known.blocks != map.blocks) {
                known = new Tiles(map.blocks);
                keeper.tiles = known;
            }
            return known;
        }

        @SuppressWarnings("unchecked")
        private void grid() {
            int fromX = Integer.MAX_VALUE;
            int fromZ = Integer.MAX_VALUE;
            int toX = Integer.MIN_VALUE;
            int toZ = Integer.MIN_VALUE;
            for (long key : near.keySet()) {
                fromX = Math.min(fromX, (int) (key >> 32));
                toX = Math.max(toX, (int) (key >> 32));
                fromZ = Math.min(fromZ, (int) key);
                toZ = Math.max(toZ, (int) key);
            }
            if (near.isEmpty() || (toX - (long) fromX + 1) * (toZ - (long) fromZ + 1) > Scene.MOST_CELLS) {
                return;
            }
            gridX = fromX;
            gridZ = fromZ;
            gridWide = toX - fromX + 1;
            gridDeep = toZ - fromZ + 1;
            grid = new List[gridWide * gridDeep];
            near.forEach((key, blocks) -> grid[((int) (key >> 32) - gridX) * gridDeep + (int) (long) key - gridZ] = blocks);
        }
    }

    static final class Scene {
        boolean rich = true;
        private static final int NEARS_MOST = 20000;
        private final Map<Near, List<double[]>> nears = new ConcurrentHashMap<Near, List<double[]>>();

        private List<double[]> near(List<double[]> from, List<double[]> to, int ticks) {
            if (from.isEmpty()) {
                return Collections.<double[]>emptyList();
            }
            if (from.size() == 1) {
                return nearby(from, to, ticks);
            }
            Near key = new Near(from, to, ticks);
            List<double[]> known = nears.get(key);
            if (known == null) {
                if (nears.size() > NEARS_MOST) {
                    nears.clear();
                }
                known = nearby(from, to, ticks);
                List<double[]> other = nears.putIfAbsent(key, known);
                known = other == null ? known : other;
            }
            return known;
        }

        private final Map<Near, List<double[]>> boths = new ConcurrentHashMap<Near, List<double[]>>();

        private List<double[]> both(List<double[]> a, List<double[]> b) {
            Near key = new Near(a, b, 0);
            List<double[]> known = boths.get(key);
            if (known == null) {
                if (boths.size() > NEARS_MOST) {
                    boths.clear();
                }
                known = RouteOrderFlight.both(a, b);
                boths.put(key, known);
            }
            return known;
        }

        private List<double[]> nearby(List<double[]> from, List<double[]> to, int ticks) {
            double far = ticks * map.effects.fastest(REACH);
            List<double[]> out = new ArrayList<double[]>();
            double[] last = from.get(0);
            for (double[] rect : to) {
                if (gap(rect, last) <= far) {
                    out.add(rect);
                    continue;
                }
                for (double[] other : from) {
                    if (gap(rect, other) <= far) {
                        out.add(rect);
                        last = other;
                        break;
                    }
                }
            }
            return out;
        }

        boolean tells;
        final PlanMap map;
        private static final int MOST_CELLS = 1 << 20;
        private final Map<Long, List<double[]>> near;
        private final Map<Long, Set<List<Integer>>> changing = new HashMap<Long, Set<List<Integer>>>();
        IntFunction<FastWorld> worlds;
        private final int gridX;
        private final int gridZ;
        private final int gridWide;
        private final int gridDeep;
        private final List<double[]>[] grid;

        private final Map<PlanLadder, double[]> columns = new ConcurrentHashMap<PlanLadder, double[]>();
        private final Map<Integer, List<double[]>> wide = new ConcurrentHashMap<Integer, List<double[]>>();
        private final Map<Integer, List<double[]>> middles = new ConcurrentHashMap<Integer, List<double[]>>();
        private final Map<Double, List<double[]>> roofs = new ConcurrentHashMap<Double, List<double[]>>();

        Scene(PlanMap map, PlanMap whole) {
            this.map = map;
            Tiles tiles = Tiles.of(map, whole);
            near = tiles.near;
            grid = tiles.grid;
            gridX = tiles.gridX;
            gridZ = tiles.gridZ;
            gridWide = tiles.gridWide;
            gridDeep = tiles.gridDeep;
            for (int[] cell : map.timed == null || !CHANGES ? Collections.<int[]>emptyList() : map.timed.cells()) {
                for (int x = cell[0] - 1; x <= cell[0] + 1; x++) {
                    for (int z = cell[2] - 1; z <= cell[2] + 1; z++) {
                        changing.computeIfAbsent(key(x, z), k -> new LinkedHashSet<List<Integer>>()).add(Arrays.asList(cell[0], cell[1], cell[2]));
                    }
                }
            }
        }

        List<double[]> at(double x, double z, int tick, double beforeX, double beforeY, double beforeZ) {
            Set<List<Integer>> cells = changing.isEmpty() || worlds == null || tick < 1 ? null : changing.get(key(x, z));
            if (cells == null) {
                return at(x, z);
            }
            List<double[]> out = new ArrayList<double[]>(at(x, z));
            FastWorld world = worlds.apply(tick - 1);
            for (List<Integer> cell : cells) {
                BlockKind kind = world.at(cell.get(0), cell.get(1), cell.get(2));
                for (int q = 0; q < kind.boxCount; q++) {
                    double[] r = WindowScene.grown(kind.boxes, q * 6, cell.get(0), cell.get(2));
                    double[] b = {r[0], r[1], r[2], r[3], cell.get(1) + kind.boxes[q * 6 + 1], cell.get(1) + kind.boxes[q * 6 + 4]};
                    if (!inside(b, beforeX, beforeZ) || b[4] >= beforeY + BODY - SAME || b[5] <= beforeY + SAME) {
                        out.add(b);
                    }
                }
            }
            return out;
        }

        static long key(double x, double z) {
            return (long) Math.floor(x) << 32 ^ (int) Math.floor(z) & 0xffffffffL;
        }

        List<double[]> under(double feet) {
            return roofs.computeIfAbsent(feet, k -> {
                List<double[]> out = new ArrayList<double[]>();
                for (double[] b : map.blocks) {
                    if (Math.abs(b[4] - BODY - feet) < SAME) {
                        out.add(b);
                    }
                }
                return out;
            });
        }

        private static boolean met(List<double[]> met, long[] marks, long mark, double[] b) {
            for (int i = 0; i < met.size(); i++) {
                if (marks[i] == mark && same(met.get(i), b)) {
                    return true;
                }
            }
            return false;
        }

        private static long mark(double[] b) {
            long out = 0L;
            for (int i = 0; i < 4; i++) {
                out = out * 0x9E3779B97F4A7C15L + Double.doubleToRawLongBits(b[i] + 0.0);
            }
            return out;
        }

        void spread(RouteOrderLabel.Turn turn, List<RouteOrderLabel.Turn> out) {
            double[] path = turn.block;
            List<double[]> met = new ArrayList<double[]>();
            long[] marks = new long[64];
            for (int dx = -AROUND; dx <= AROUND; dx++) {
                for (int dz = -AROUND; dz <= AROUND; dz++) {
                    double[] rung = Double.isNaN(path[5]) ? null : rung(path[0] + dx, path[1] + dz, path[5]);
                    List<double[]> all = at(path[0] + dx, path[1] + dz);
                    for (int i = 0; i < all.size() + (rung == null ? 0 : 1); i++) {
                        double[] b = i < all.size() ? all.get(i) : rung;
                        if (b[4] >= path[4] + BODY - SAME || b[5] <= path[3] + SAME) {
                            continue;
                        }
                        long mark = mark(b);
                        if (met(met, marks, mark, b)) {
                            continue;
                        }
                        marks = met.size() == marks.length ? Arrays.copyOf(marks, 2 * marks.length) : marks;
                        marks[met.size()] = mark;
                        met.add(b);
                        out.add(new RouteOrderLabel.Turn(turn.tick, b, RouteOrderFlight.nearestSide(b, path)));
                        out.add(new RouteOrderLabel.Turn(turn.tick, b, RouteOrderDual.SIDES + crossing(b, path)));
                    }
                }
            }
        }

        List<RouteOrderLabel.Turn> spread(List<RouteOrderLabel.Turn> turns) {
            List<RouteOrderLabel.Turn> out = new ArrayList<RouteOrderLabel.Turn>();
            for (RouteOrderLabel.Turn turn : turns) {
                if (turn.side == PATH) {
                    spread(turn, out);
                } else {
                    out.add(turn);
                }
            }
            return out;
        }

        double[] rung(double x, double z, double feet) {
            for (PlanLadder ladder : map.ladders) {
                if (!ladder.wet() && ladder.x == (int) Math.floor(x) && ladder.z == (int) Math.floor(z) && ladder.spans(feet)) {
                    return column(ladder);
                }
            }
            return null;
        }

        List<double[]> wide(int surface) {
            return wide.computeIfAbsent(surface, s -> RouteFloors.wide(map.surfaces[s].rects));
        }

        List<double[]> middles(int surface) {
            return middles.computeIfAbsent(surface, s -> {
                List<double[]> out = new ArrayList<double[]>();
                for (double[] r : map.surfaces[s].rects) {
                    out.add(new double[]{r[0] + WindowScene.HALF_WIDTH, r[1] - WindowScene.HALF_WIDTH, r[2] + WindowScene.HALF_WIDTH, r[3] - WindowScene.HALF_WIDTH});
                }
                return out;
            });
        }

        private final Map<PlanLadder, double[]> backs = new ConcurrentHashMap<PlanLadder, double[]>();

        double[] column(PlanLadder ladder) {
            return columns.computeIfAbsent(ladder, l -> new double[]{l.x, l.x + 1.0, l.z, l.z + 1.0, l.low, l.high + 1.0});
        }

        boolean backs(PlanLadder ladder, double feet) {
            double[] spans = backs.computeIfAbsent(ladder, this::backs);
            for (int i = 0; i < spans.length; i += 2) {
                if (feet > spans[i] && feet < spans[i + 1]) {
                    return true;
                }
            }
            return false;
        }

        private double[] backs(PlanLadder ladder) {
            int side = ladder.normalX != 0 ? 0 : 2;
            int along = 2 - side;
            double from = ladder.normalX != 0 ? ladder.z : ladder.x;
            List<double[]> spans = new ArrayList<double[]>();
            for (int step = -1; step <= 1; step++) {
                for (double[] b : at(ladder.x + 0.5 + step * Math.abs(ladder.normalX), ladder.z + 0.5 + step * Math.abs(ladder.normalZ))) {
                    if (b[along] < from + 1.0 && b[along + 1] > from && (Math.abs(b[side] - ladder.wall) < SAME || Math.abs(b[side + 1] - ladder.wall) < SAME)) {
                        spans.add(new double[]{b[4] - WindowScene.BODY + SAME, b[5] - SAME});
                    }
                }
            }
            spans.sort(Comparator.comparingDouble(span -> span[0]));
            List<double[]> joined = new ArrayList<double[]>();
            for (double[] span : spans) {
                double[] last = joined.isEmpty() ? null : joined.get(joined.size() - 1);
                if (last != null && span[0] < last[1]) {
                    last[1] = Math.max(last[1], span[1]);
                } else {
                    joined.add(span);
                }
            }
            return joined.stream().flatMapToDouble(Arrays::stream).toArray();
        }

        List<double[]> at(double x, double z) {
            if (grid != null) {
                int cellX = (int) Math.floor(x) - gridX;
                int cellZ = (int) Math.floor(z) - gridZ;
                List<double[]> blocks = cellX < 0 || cellX >= gridWide || cellZ < 0 || cellZ >= gridDeep ? null : grid[cellX * gridDeep + cellZ];
                return blocks == null ? Collections.<double[]>emptyList() : blocks;
            }
            return near.getOrDefault(key(x, z), Collections.<double[]>emptyList());
        }

        boolean beside(double[] b, double[] path) {
            return b[4] < path[4] + BODY - SAME && b[5] > path[3] + SAME;
        }

        boolean solid(double x, double z, double low, double high) {
            for (double[] b : at(x, z)) {
                if (inside(b, x, z) && b[4] < high - SAME && b[5] > low + SAME) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean inside(double[] r, double x, double z) {
        return inside(r, x, z, SAME);
    }

    private static boolean inside(double[] r, double x, double z, double off) {
        return x > r[0] + off && x < r[1] - off && z > r[2] + off && z < r[3] - off;
    }

    private final Scene scene;
    private final PlanMap map;
    private final PlanReach reach;
    private final RouteOrderDual relax;
    private final int most;
    private final double[] y;
    private final double[] low;
    private final double[] high;
    private final List<List<double[]>> stands = new ArrayList<List<double[]>>();
    private final int[] hop;
    private final boolean[] jumps;
    private final int[] grips;
    private final boolean[] slips;
    private final boolean[] holds;
    private List<RouteOrderLabel> chain = new ArrayList<RouteOrderLabel>();
    private double[][][] trails = new double[0][][];
    private final Object[][] slots = new Object[12][];
    private int offset;
    private final boolean[] sneaks;
    private final boolean[] runs;
    private final boolean[] lands;
    private final Map<Integer, double[]> lates = new HashMap<Integer, double[]>();
    private final boolean[] bars;
    private final double[][] leapt;
    private final Map<Corner, Integer> sides = new HashMap<Corner, Integer>();
    private final Map<Corner, Integer> turns = new HashMap<Corner, Integer>();
    private double[][] paths = new double[0][];
    private final Map<Integer, Integer> speeds = new HashMap<Integer, Integer>();
    private int n;
    private double worst;
    private boolean shortly;
    boolean presses = true;
    boolean pairs;
    boolean firms = !"false".equals(System.getProperty("pkc.order.firms"));
    long firmed;
    long soft;
    boolean hard = true;
    private double inside = INSIDE;
    private final Map<Integer, double[]> homes = new HashMap<Integer, double[]>();
    private int glideAt;
    private final Map<Integer, Integer> clamps = new HashMap<Integer, Integer>();
    private final Set<Integer> brakes = new HashSet<Integer>();
    private double clear = CLEAR;
    private double[] unspent = {};
    final Set<Integer> slanted = new HashSet<Integer>();
    final Map<Integer, double[]> wanted = new HashMap<Integer, double[]>();
    private double startX;
    private double startZ;
    private double startMoveX;
    private double startMoveZ;
    private final double[][][] walls;
    long solved;
    long wholes;
    private int done;
    double[][] real;
    double[][] follows;
    boolean ties;
    boolean crosses = !"false".equals(System.getProperty("pkc.order.crosses"));

    RouteOrderFlight(Scene scene, int most) {
        this.scene = scene;
        this.map = scene.map;
        this.most = most;
        this.reach = new PlanReach(map, null, false);
        this.relax = new RouteOrderDual(most + 1);
        this.y = new double[most + 2];
        this.low = new double[most + 2];
        this.high = new double[most + 2];
        this.hop = new int[most + 2];
        this.jumps = new boolean[most + 2];
        this.grips = new int[most + 2];
        this.slips = new boolean[most + 2];
        this.holds = new boolean[most + 2];
        this.walls = new double[RouteOrderDual.SIDES][most + 2][];
        this.sneaks = new boolean[most + 2];
        this.runs = new boolean[most + 2];
        this.lands = new boolean[most + 2];
        this.bars = new boolean[most + 2];
        this.leapt = new double[most + 2][];
        for (int i = 0; i < most + 2; i++) {
            stands.add(null);
        }
    }

    private void tick(int k, double nextY, double push, double slows, int leg) {
        y[k + 1] = nextY;
        low[k] = Math.min(y[k], nextY);
        high[k] = Math.max(y[k], nextY);
        relax.push[k] = push;
        relax.drag[k] = slows;
        hop[k] = leg;
        jumps[k] = false;
        grips[k] = PlanMap.NONE;
        slips[k] = false;
        holds[k] = false;
        runs[k] = false;
        lands[k] = false;
    }

    private void legs(List<RouteOrderLabel> chain, int from) {
        int number = 0;
        for (RouteOrderLabel to : chain) {
            number++;
            RouteOrderLabel at = to.before;
            int k = at.tick - from;
            y[k] = at.surface < 0 ? map.origin.posY : map.surfaces[at.surface].height;
            double slip = at.surface < 0 ? 1.0 : map.surfaces[at.surface].slipperiness;
            double push = at.surface < 0 ? PlanReach.AIR_PUSH : map.effects.push(slip);
            for (int i = 0; i < to.run; i++, k++) {
                stands.set(k, floor(at.surface));
                sneaks[k] = false;
                bars[k] = false;
                tick(k, y[k], push, PlanReach.DRAG * slip, number);
                runs[k] = true;
            }
            PlanReach.Leg leg = to.leg;
            int end = to.tick - from;
            int left = k;
            PlanReach.Climb climb = leg.climb;
            int touch = climb == null ? Integer.MAX_VALUE : left + climb.touch - leg.leave;
            int enter = climb == null ? Integer.MAX_VALUE : left + climb.enter - leg.leave;
            int release = climb == null ? Integer.MAX_VALUE : left + climb.release - leg.leave;
            int loose = climb == null || climb.slack == 0 ? Integer.MIN_VALUE : left + climb.slack - leg.leave;
            double caught = climb == null ? 0.0 : PlanReach.height(climb.height, map);
            double vy = at.surface < 0 ? map.origin.motionY : leg.exit == WindowContact.Exit.JUMP ? map.effects.jump : at.bounce > 0.0 ? at.bounce : PlanReach.RESTING;
            boolean bumped = false;
            boolean roofs = roofs(leg, y[k], vy, map);
            int ducks = -1;
            int leaves = left;
            for (; k < end; k++) {
                if (leg.next != null && k == leaves + leg.turns + 1) {
                    leg = leg.next;
                    left = k - 1;
                    climb = leg.climb;
                    touch = left + climb.touch;
                    enter = left + climb.enter;
                    release = left + climb.release;
                    loose = climb.slack == 0 ? Integer.MIN_VALUE : left + climb.slack;
                    caught = PlanReach.height(climb.height, map);
                    bumped = false;
                    roofs = roofs(leg, y[k], vy, map);
                }
                sneaks[k] = false;
                bars[k] = false;
                double move = PlanReach.settled(vy);
                double grown = move;
                sneaks[k] = sneaked(leg, k - left + leg.leave);
                move = brushed(leg, k - left + leg.leave, move);
                double next = y[k] + move;
                boolean hangs = k >= enter && k < touch;
                if (hangs) {
                    bars[k] = true;
                    stands.set(k, Collections.singletonList(scene.column(map.ladders[climb.ladder])));
                    sneaks[k] = (climb.presses >> Math.min(k - enter, 31) & 1) != 0;
                    move = Math.max(move, -PlanReach.SLIDE);
                    move = sneaks[k] && move < 0.0 ? 0.0 : move;
                    next = y[k] + move;
                } else if (k >= touch && k <= release) {
                    move = k == loose ? PlanReach.falling(PlanReach.CLIMB) : PlanReach.CLIMB;
                    next = (k == touch ? caught(y[k], caught) : y[k]) + move;
                } else if (leg.bumped() && !bumped && next > leg.roof && (k > release || climb == null || roofs)) {
                    ducks = leg.floor == PlanHop.ROOF ? k + 1 : -1;
                    stands.set(k, ducks > 0 ? null : scene.under(leg.roof));
                    next = ducks > 0 ? y[k] : leg.roof;
                    move = 0.0;
                    bumped = true;
                }
                if (leg.brushes(k - left + leg.leave) && k > 0) {
                    stands.set(k, Collections.singletonList(scene.column(map.ladders[leg.rung])));
                    bars[k] |= BRUSHES_SLOW;
                }
                if (k >= touch && k <= release) {
                    PlanLadder ladder = map.ladders[on(climb, k - left + leg.leave)];
                    y[k] = k == touch ? caught(y[k], caught) : y[k];
                    stands.set(k, Collections.singletonList(k == loose ? before(ladder) : beyond(ladder)));
                    bars[k] = k != loose;
                    if (k != loose) {
                        relax.halt(ladder.normalX != 0, k, ladder.wall, ladder.normalX + ladder.normalZ);
                    }
                }
                if (k == end - 1 && !to.hangs || leg.floor == PlanVault.LEG) {
                    next = map.surfaces[to.surface].height;
                }
                boolean first = k == leaves && at.surface >= 0;
                tick(k, next, first ? leg.exit == WindowContact.Exit.JUMP ? STRAIGHT * push + PlanReach.SPRINT_JUMP : push : sneaks[k] ? SNEAKING * PlanReach.AIR_PUSH : PlanReach.AIR_PUSH, first ? PlanReach.DRAG * slip : PlanReach.DRAG, number);
                jumps[k] = first && leg.exit == WindowContact.Exit.JUMP;
                slips[k] = grown < -PlanReach.SLIDE && !hangs && !(k >= touch && k <= release) && !leg.brushes(k - left + leg.leave);
                holds[k] = k >= enter && !slips[k] || BRUSHES_SLOW && leg.brushes(k - left + leg.leave);
                grips[k] = k >= touch && k <= release ? on(climb, k - left + leg.leave) : PlanMap.NONE;
                if ((leg.exit == WindowContact.Exit.STEP || leg.floor == PlanVault.LEG) && first) {
                    low[k] = STEPS_CLEAR ? y[k] : Math.max(y[k], next);
                }
                high[k] = ducks == k + 1 ? y[k] + map.effects.jump : high[k];
                vy = PlanReach.falling(move);
            }
            for (RouteOrderLabel.Bump bump : to.bumps) {
                if (BUMPS_BORNE && !to.hangs && leaves + bump.tick == end - 1 && !borne(leg, to, bump.side, bump.wall)) {
                    continue;
                }
                relax.halt(bump.side < 2, leaves + bump.tick, bump.wall, (bump.side & 1) == 0 ? -1 : 1);
            }
            if (to.hangs) {
                PlanLadder ladder = map.ladders[climb.ladder];
                y[end] = caught(y[end], caught);
                stands.set(end, Collections.singletonList(beyond(ladder)));
                relax.halt(ladder.normalX != 0, end, ladder.wall, ladder.normalX + ladder.normalZ);
                continue;
            }
            lands[end - 1] = true;
            boolean stepped = STEPS_HOLD && leg.exit == WindowContact.Exit.STEP && leg.floor < 0 && leaves == end - 1 && at.steps();
            stands.set(end - 1, to.arrives() ? floor(at.surface) : leg.floor >= 0 ? floor(leg.floor) : stepped ? stands.get(end - 1) : leg.exit == WindowContact.Exit.STEP ? null : tops(to));
            if (leg.floor >= 0 || leg.exit == WindowContact.Exit.STEP) {
                stands.set(end, tops(to));
                low[end - 1] = leg.floor >= 0 ? Math.min(y[end - 1], map.surfaces[leg.floor].height) : Math.max(y[end - 1], y[end]);
            }
            if (to.bounce > 0.0) {
                stands.set(end, scene.middles(to.surface));
            }
            if (ducks > 0 && ducks < end) {
                stands.set(ducks, stands.get(ducks) == null ? scene.under(leg.roof) : scene.both(stands.get(ducks), scene.under(leg.roof)));
            }
        }
    }

    private boolean borne(PlanReach.Leg leg, RouteOrderLabel to, int side, double wall) {
        if (leg.floor < 0 && leg.exit == WindowContact.Exit.STEP) {
            return true;
        }
        int low = side < 2 ? 0 : 2;
        for (double[] r : leg.floor >= 0 ? map.surfaces[leg.floor].rects : tops(to)) {
            if (wall > r[low] + SAME && wall < r[low + 1] - SAME) {
                return true;
            }
        }
        return false;
    }

    private List<double[]> tops(RouteOrderLabel to) {
        return to.top == null ? floor(to.surface) : Collections.singletonList(to.top);
    }

    static boolean roofs(PlanReach.Leg leg, double from, double motion, PlanMap map) {
        if (leg.climb == null || !leg.bumped()) {
            return false;
        }
        double caught = PlanReach.height(leg.climb.height, map);
        return Math.abs(fallen(leg, from, motion, leg.roof) - caught) < Math.abs(fallen(leg, from, motion, Double.POSITIVE_INFINITY) - caught);
    }

    boolean roofs(RouteOrderLabel to) {
        RouteOrderLabel at = to.before;
        double from = at.surface < 0 ? map.origin.posY : map.surfaces[at.surface].height;
        return roofs(to.leg, from, at.surface < 0 ? map.origin.motionY : to.leg.exit == WindowContact.Exit.JUMP ? map.effects.jump : at.bounce > 0.0 ? at.bounce : PlanReach.RESTING, map);
    }

    private static boolean sneaked(PlanReach.Leg leg, int tick) {
        return tick < Long.SIZE && (leg.sneaked >> tick & 1L) != 0L;
    }

    private static double brushed(PlanReach.Leg leg, int tick, double move) {
        return sneaked(leg, tick) ? Math.max(0.0, move) : leg.brushes(tick) ? -PlanReach.SLIDE : move;
    }

    private static double fallen(PlanReach.Leg leg, double from, double motion, double roof) {
        PlanReach.Climb climb = leg.climb;
        double y = from;
        double vy = motion;
        boolean bumped = false;
        for (int t = leg.leave; t < climb.touch; t++) {
            double move = brushed(leg, t, PlanReach.settled(vy));
            if (t >= climb.enter) {
                move = PlanHangs.move(vy, (climb.presses >> Math.min(t - climb.enter, 31) & 1) != 0);
            } else if (!bumped && y + move > roof) {
                bumped = true;
                y = roof;
                vy = PlanReach.falling(0.0);
                continue;
            }
            y += move;
            vy = PlanReach.falling(move);
        }
        return y;
    }

    static PlanReach.Climb entersLater(RouteOrderLabel to, PlanMap map) {
        PlanReach.Climb climb = to.leg.climb;
        RouteOrderLabel at = to.before;
        double from = at.surface < 0 ? map.origin.posY : map.surfaces[at.surface].height;
        double motion = at.surface < 0 ? map.origin.motionY : to.leg.exit == WindowContact.Exit.JUMP ? map.effects.jump : at.bounce > 0.0 ? at.bounce : PlanReach.RESTING;
        double height = fallen(to.leg, from, motion, to.leg.roof);
        PlanReach.Climb out = null;
        for (int j = 1; j <= climb.touch - climb.enter && (climb.presses >> j - 1 & 1) == 0; j++) {
            PlanReach.Climb later = climb.entering(climb.enter + j, climb.presses >> j);
            if (Math.abs(fallen(to.leg.on(later), from, motion, to.leg.roof) - height) > SAME) {
                break;
            }
            out = later;
        }
        return out;
    }

    private static double caught(double fallen, double told) {
        return Math.abs(fallen - told) <= SAME_CATCH ? fallen : told;
    }

    private static List<double[]> both(List<double[]> a, List<double[]> b) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] p : a) {
            for (double[] q : b) {
                double[] r = {Math.max(p[0], q[0]), Math.min(p[1], q[1]), Math.max(p[2], q[2]), Math.min(p[3], q[3])};
                if (r[0] < r[1] && r[2] < r[3]) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    static int on(PlanReach.Climb climb, int tick) {
        return climb.then >= 0 && tick >= climb.thenTurn ? climb.then : climb.turn >= 0 && tick >= climb.turn ? climb.beside : climb.ladder;
    }

    private static double[] before(PlanLadder ladder) {
        double[] r = ladder.strip().clone();
        int along = ladder.normalX != 0 ? 0 : 2;
        boolean up = ladder.normalX + ladder.normalZ > 0;
        r[along] = up ? ladder.wall - 1.0 : ladder.wall;
        r[along + 1] = up ? ladder.wall : ladder.wall + 1.0;
        return r;
    }

    private static double[] beyond(PlanLadder ladder) {
        double[] r = ladder.strip().clone();
        int along = ladder.normalX != 0 ? 0 : 2;
        boolean up = ladder.normalX + ladder.normalZ > 0;
        r[along] = up ? ladder.wall : ladder.wall - BEYOND;
        r[along + 1] = up ? ladder.wall + BEYOND : ladder.wall;
        return r;
    }

    boolean solve(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        if (tries(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        if (presses && rounded(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        if (!hard) {
            return false;
        }
        if (presses && turned(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        for (int more = 0; presses && more < BUMPS && label.miss < FAR; more++) {
            List<RouteOrderLabel.Bump> before = label.bumps;
            List<RouteOrderLabel.Bump> best = null;
            double least = LESS * label.miss;
            for (RouteOrderLabel.Bump bump : pressed(label)) {
                label.bumps = new ArrayList<RouteOrderLabel.Bump>(before);
                label.bumps.add(bump);
                if (tries(label, hops, wishX, wishZ, goal, most)) {
                    return true;
                }
                if (label.miss < least) {
                    least = label.miss;
                    best = label.bumps;
                }
            }
            label.bumps = best == null ? before : best;
            tries(label, hops, wishX, wishZ, goal, most);
            if (best == null) {
                return false;
            }
        }
        return false;
    }

    private boolean rounded(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        for (int more = 0; more < ROUNDED && label.miss < ROUNDED_FROM; more++) {
            List<RouteOrderLabel.Turn> before = label.turns;
            double miss = label.miss;
            List<RouteOrderLabel.Turn> now = anew(label);
            if (now == null) {
                return false;
            }
            label.turns = now;
            if (once(label, hops, wishX, wishZ, goal, most)) {
                return true;
            }
            if (label.miss > LESS * miss) {
                label.turns = label.miss > miss ? before : now;
                return label.miss > miss && once(label, hops, wishX, wishZ, goal, most);
            }
        }
        return false;
    }

    private List<RouteOrderLabel.Turn> anew(RouteOrderLabel label) {
        List<RouteOrderLabel.Turn> out = new ArrayList<RouteOrderLabel.Turn>();
        boolean other = false;
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double[] b = walls[side][t];
                int now = b == null ? -1 : along(t, b, true);
                if (now >= 0) {
                    out.add(new RouteOrderLabel.Turn(t + offset - label.leaves(), b, now));
                    other |= now != side;
                }
            }
        }
        return other ? out : null;
    }

    private boolean turned(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        for (int more = 0; more < TURNS && label.miss < TURNS_FROM; more++) {
            List<RouteOrderLabel.Turn> before = label.turns;
            List<RouteOrderLabel.Turn> best = null;
            double least = LESS * label.miss;
            Map<List<RouteOrderLabel.Turn>, Double> tried = new IdentityHashMap<List<RouteOrderLabel.Turn>, Double>();
            for (RouteOrderLabel.Turn turn : corners(label)) {
                label.turns = new ArrayList<RouteOrderLabel.Turn>(before);
                label.turns.add(turn);
                if (once(label, hops, wishX, wishZ, goal, most)) {
                    return true;
                }
                tried.put(label.turns, label.miss);
                if (label.miss < least) {
                    least = label.miss;
                    best = label.turns;
                }
            }
            if (best == null && pairs) {
                List<List<RouteOrderLabel.Turn>> firsts = new ArrayList<List<RouteOrderLabel.Turn>>(tried.keySet());
                firsts.sort(Comparator.comparingDouble(tried::get));
                for (List<RouteOrderLabel.Turn> first : firsts.subList(0, Math.min(PAIRS, firsts.size()))) {
                    label.turns = first;
                    if (once(label, hops, wishX, wishZ, goal, most)) {
                        return true;
                    }
                    for (RouteOrderLabel.Turn turn : corners(label)) {
                        label.turns = new ArrayList<RouteOrderLabel.Turn>(first);
                        label.turns.add(turn);
                        if (once(label, hops, wishX, wishZ, goal, most)) {
                            return true;
                        }
                        if (label.miss < least) {
                            least = label.miss;
                            best = label.turns;
                        }
                    }
                }
            }
            label.turns = best == null ? before : best;
            if (once(label, hops, wishX, wishZ, goal, most)) {
                return true;
            }
            if (best == null) {
                return false;
            }
        }
        return false;
    }

    private List<RouteOrderLabel.Turn> corners(RouteOrderLabel label) {
        int left = label.leaves() - offset;
        List<double[]> loads = new ArrayList<double[]>();
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double[] b = walls[side][t];
                boolean middle = b != null && same(walls[side][t - 1], b) && same(walls[side][t + 1], b);
                if (b != null && !middle && !halted(side < 2, t) && relax.price(t, side) > PRESSED) {
                    loads.add(new double[]{relax.price(t, side), t, side});
                }
            }
        }
        for (int t = 1; t < n && pairs && HOMES > 0; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                if (walls[side][t] == null && stands.get(t) != null && stands.get(t).size() > 1 && relax.price(t, side) > PRESSED) {
                    loads.add(new double[]{relax.price(t, side), t, side});
                }
            }
        }
        loads.sort((a, b) -> Double.compare(b[0], a[0]));
        List<RouteOrderLabel.Turn> out = new ArrayList<RouteOrderLabel.Turn>();
        for (double[] load : loads.subList(0, Math.min(CORNERS, loads.size()))) {
            int t = (int) load[1];
            int side = (int) load[2];
            double[] b = walls[side][t];
            if (b == null) {
                double limit = relax.bound(t, side);
                stands.get(t).stream().filter(rect -> Math.abs((side & 1) == 0 ? -(rect[side] + inside) - limit : rect[side] - inside - limit) > SAME)
                        .sorted(Comparator.comparingDouble(rect -> off(rect, relax.placeX[t], relax.placeZ[t]))).limit(HOMES)
                        .forEach(rect -> out.add(new RouteOrderLabel.Turn(t - left, rect, HOME)));
                continue;
            }
            int across = side < 2 ? 2 : 0;
            double at = side < 2 ? relax.placeZ[t] : relax.placeX[t];
            int near = at > 0.5 * (b[across] + b[across + 1]) ? across : across + 1;
            double face = face(b, near) + ((near & 1) == 0 ? DEEP : -DEEP) * 0.1;
            if (!scene.solid(side < 2 ? relax.placeX[t] : face, side < 2 ? face : relax.placeZ[t], low[t], high[t] + BODY)) {
                out.add(new RouteOrderLabel.Turn(t - left, b, near));
            }
        }
        return out;
    }

    List<RouteOrderLabel.Bump> brakes(RouteOrderLabel to, RouteOrderLabel next, double[] x, double[] z) {
        int last = to.tick - to.leaves();
        Set<List<Double>> seen = new HashSet<List<Double>>();
        List<RouteOrderLabel.Bump> out = new ArrayList<RouteOrderLabel.Bump>();
        if (to.hangs || last < 2 || to.bumps.stream().anyMatch(bump -> bump.tick >= last - 1)) {
            return out;
        }
        List<RouteOrderLabel.Turn> turns = new ArrayList<RouteOrderLabel.Turn>(scene.spread(to.turns));
        turns.removeIf(turn -> turn.tick != last);
        scene.spread(next.turns).stream().filter(turn -> next.leaves() + turn.tick == to.tick).forEach(turns::add);
        double vx = x[to.tick] - x[to.tick - 1];
        double vz = z[to.tick] - z[to.tick - 1];
        for (RouteOrderLabel.Turn turn : turns) {
            if (turn.side >= 2 * RouteOrderDual.SIDES) {
                continue;
            }
            double[] b = turn.block;
            if (!seen.add(Arrays.asList(b[0], b[1], b[2], b[3]))) {
                continue;
            }
            int alongX = vx < 0.0 ? 0 : 1;
            int alongZ = vz < 0.0 ? 2 : 3;
            if (Math.abs(vx) > BRAKED && Math.abs(face(b, alongX) - x[to.tick]) < BRAKES_OFF && z[to.tick] > b[2] - BRAKES_ASIDE && z[to.tick] < b[3] + BRAKES_ASIDE) {
                out.add(new RouteOrderLabel.Bump(last, alongX, face(b, alongX)));
            }
            if (Math.abs(vz) > BRAKED && Math.abs(face(b, alongZ) - z[to.tick]) < BRAKES_OFF && x[to.tick] > b[0] - BRAKES_ASIDE && x[to.tick] < b[1] + BRAKES_ASIDE) {
                out.add(new RouteOrderLabel.Bump(last, alongZ, face(b, alongZ)));
            }
        }
        return out;
    }

    private static final double BRAKED = 0.05;
    private static final double BRAKES_OFF = 1.0;
    private static final double BRAKES_ASIDE = 0.7;

    private List<RouteOrderLabel.Bump> pressed(RouteOrderLabel label) {
        int left = label.leaves() - offset;
        double[] most = new double[RouteOrderDual.SIDES];
        int[] first = new int[RouteOrderDual.SIDES];
        for (int t = left + 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                if (walls[side][t] != null && !halted(side < 2, t) && relax.price(t, side) > PRESSED) {
                    first[side] = first[side] == 0 ? t : first[side];
                    most[side] = Math.max(most[side], relax.price(t, side));
                }
            }
        }
        double[] sorted = most.clone();
        Arrays.sort(sorted);
        List<RouteOrderLabel.Bump> out = new ArrayList<RouteOrderLabel.Bump>();
        for (int side = 0; side < RouteOrderDual.SIDES; side++) {
            for (int t = first[side]; most[side] > 0.0 && most[side] >= sorted[RouteOrderDual.SIDES - 2] && t > left && t >= first[side] - EARLIER; t--) {
                double[] b = walls[side][first[side]];
                boolean stands = b[4] < high[t] + BODY - SAME && b[5] > low[t] + SAME;
                if (stands && !halted(side < 2, t)) {
                    out.add(new RouteOrderLabel.Bump(t - left, side, face(b, side)));
                }
            }
        }
        return out;
    }

    private boolean tries(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        shortly = false;
        relax.hopeless = presses ? ROUNDED_FROM : 2.0 * enough;
        if (once(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        boolean turned = false;
        for (double[][] trail : trails) {
            turned |= trail != null;
        }
        if (!turned) {
            return false;
        }
        double miss = label.miss;
        shortly = true;
        boolean lands = once(label, hops, wishX, wishZ, goal, most);
        if (!lands && miss < label.miss) {
            shortly = false;
            once(label, hops, wishX, wishZ, goal, most);
        }
        return lands;
    }

    boolean laid(RouteOrderLabel label, int hops) {
        List<RouteOrderLabel> chain = label.chain();
        if (hops < chain.size()) {
            chain = chain.subList(chain.size() - hops, chain.size());
        }
        int from = chain.get(0).before.tick;
        n = label.tick - from;
        if (n > this.most) {
            return false;
        }
        for (int i = 0; i <= n + 1; i++) {
            stands.set(i, null);
            for (double[][] wall : walls) {
                wall[i] = null;
            }
        }
        sides.clear();
        this.chain = chain;
        this.offset = from;
        this.trails = new double[chain.size()][][];
        relax.begin(n);
        done = 0;
        legs(chain, from);
        return true;
    }

    private List<double[]> floor(int surface) {
        return chain.isEmpty() || chain.get(0).before.hull == null ? scene.wide(surface) : map.surfaces[surface].rects;
    }

    private boolean ready(RouteOrderLabel label, int hops, List<double[]> goal) {
        RunGroup.check();
        laned = false;
        if (!laid(label, hops)) {
            return false;
        }
        RouteOrderLabel anchor = chain.get(0).before;
        RouteOrderLabel known = label.before.x == null || anchor.hull != null || label.before.hull != null ? anchor : label.before;
        int from = anchor.tick;
        if (goal != null) {
            RouteOrderLabel last = chain.get(chain.size() - 1);
            boolean lifted = last.leg.floor >= 0 || last.leg.exit == WindowContact.Exit.STEP;
            List<double[]> raised = lifted ? both(goal, floor(last.surface)) : goal;
            stands.set(n, raised.isEmpty() ? goal : raised);
        }
        double[] beside = STOOD && anchor.before == null && runs[0] && home(stands.get(0), known.x[from], known.z[from]) == null ? nearest(stands.get(0), known.x[from], known.z[from]) : null;
        if (beside != null && (n < 2 || off(beside, known.x[from], known.z[from]) > BESIDE)) {
            label.miss = UNSTOOD;
            return false;
        }
        if (REACHES) {
            reachable();
        }
        low[n] = y[n];
        high[n] = y[n];
        for (int k = 0; k < n; k++) {
            boolean slow = k == 0 ? anchor.before == null && !anchor.sprints : sneaks[k - 1] || grips[k - 1] >= 0 && (bars[k - 1] || !GAPS_RUN) || halted(true, k - 1) || halted(false, k - 1);
            relax.push[k] *= slow && relax.push[k] <= PlanReach.AIR_PUSH ? WALKING : 1.0;
            relax.push[k] = TOUCH_WALKS && k > 0 && (halted(true, k) || halted(false, k)) ? walked(k, relax.push[k]) : relax.push[k];
        }
        for (int k : slanted) {
            if (k < n && relax.push[k] > SLANTS) {
                relax.push[k] = SLANTS;
            }
        }
        unspent = Arrays.copyOf(relax.push, n);
        speeds.clear();
        clamps.clear();
        brakes.clear();
        turns.clear();
        if (paths.length < n + 1) {
            paths = new double[n + 1][];
        }
        Arrays.fill(paths, null);
        homes.clear();
        lates.clear();
        if (beside != null) {
            lates.put(0, beside);
        }
        for (RouteOrderLabel to : chain) {
            for (RouteOrderLabel.Turn turn : to.turns) {
                int tick = to.leaves() - from + turn.tick;
                if (turn.side == PATH) {
                    if (tick >= 0 && tick < paths.length) {
                        paths[tick] = turn.block;
                    }
                    continue;
                }
                if (turn.side >= SLOWS) {
                    brakes.add(2 * tick + turn.side - SLOWS);
                    continue;
                }
                if (turn.side == LATE) {
                    lates.put(tick, turn.block);
                    continue;
                }
                if (turn.side == HOME) {
                    homes.put(tick, turn.block);
                    continue;
                }
                turns.put(corner(turn.block, turn.side < RouteOrderDual.SIDES ? tick : -tick), turn.side % RouteOrderDual.SIDES);
            }
        }
        for (RouteOrderLabel to : chain) {
            for (int[] stop : to.stops) {
                int tick = to.leaves() - from + stop[0];
                if (tick > 1 && tick < n && !halted(stop[1] == 1, tick)) {
                    relax.still(stop[1] == 1, tick, true);
                    speeds.put(2 * tick + stop[1], 0);
                }
            }
        }
        late(beside != null);
        always();
        warm();
        Arrays.fill(leapt, null);
        leap();
        for (Map.Entry<Integer, double[]> e : wanted.entrySet()) {
            if (e.getKey() < n) {
                relax.leanX[e.getKey()] = WANTS * e.getValue()[0];
                relax.leanZ[e.getKey()] = WANTS * e.getValue()[1];
            }
        }
        startX = anchor.hull != null ? 0.0 : known.x[from];
        startZ = anchor.hull != null ? 0.0 : known.z[from];
        startMoveX = anchor.before == null ? moving(anchor.moveX) : anchor.hull != null ? 0.0 : anchor.moves(known, 0);
        startMoveZ = anchor.before == null ? moving(anchor.moveZ) : anchor.hull != null ? 0.0 : anchor.moves(known, 1);
        if (anchor.hull != null) {
            starts(anchor.hull);
        }
        glide();
        return true;
    }

    private boolean once(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        if (!ready(label, hops, goal)) {
            return false;
        }
        RouteOrderLabel anchor = chain.get(0).before;
        RouteOrderLabel known = label.before.x == null || anchor.hull != null || label.before.hull != null ? anchor : label.before;
        int from = anchor.tick;
        label.miss = settle(wishX, wishZ, most);
        label.miss = label.miss > most || !firms ? label.miss : firm(label.miss, wishX, wishZ, most);
        label.leaps = leaps();
        label.sides = label.ends && anchor.before == null && label.miss <= Math.min(most, SEEN) ? every() : null;
        label.loads = label.sides == null ? label.loads : loads();
        label.rows = label.sides == null ? null : heavy();
        label.worths = label.sides == null ? null : worths();
        label.prices = label.sides == null ? null : paid();
        if (label.miss > most) {
            return false;
        }
        keep(label, known, from);
        return true;
    }

    void sided(int after) {
        List<List<RouteOrderLabel.Turn>> all = sides();
        for (int i = 0; i < chain.size(); i++) {
            RouteOrderLabel to = chain.get(i);
            to.turns = to.tick > after && to.turns.isEmpty() ? all.get(i) : to.turns;
        }
    }

    List<RouteOrderLabel.Turn> lastSides() {
        return sides().get(chain.size() - 1);
    }

    private static final boolean STOOD = !"false".equals(System.getProperty("pkc.order.stood"));
    private static final double UNSTOOD = 1.0e4;
    private static final double BESIDE = Double.parseDouble(System.getProperty("pkc.order.beside", "0.15"));
    private static final int GROWS = 1;
    private static final double GROWS_OFF = 0.09;

    private static final double SETS_HOPELESS = Double.parseDouble(System.getProperty("pkc.order.setsHopeless", "0.0025"));
    private RouteOrderLanes ways;
    private double[] rests = new double[0];
    private static final int LANE_ROUNDS = Integer.getInteger("pkc.order.laneRounds", 8);
    long lays;
    long refusals;

    boolean opens(RouteOrderLabel label, int hops, List<double[]> goal) {
        long t0 = System.nanoTime();
        boolean out = opened(label, hops, goal);
        RouteOrderDual.SPENT[11] += System.nanoTime() - t0;
        RouteOrderDual.SPENT[12]++;
        return out;
    }

    private boolean opened(RouteOrderLabel label, int hops, List<double[]> goal) {
        if (!ready(label, hops, goal)) {
            return false;
        }
        ways = ways == null ? new RouteOrderLanes(most) : ways;
        if (!boxes()) {
            label.miss = UNSTOOD;
            refusals++;
            return false;
        }
        for (int t = 0; t <= n; t++) {
            if (!lanes(t)) {
                label.miss = UNSTOOD;
                refusals++;
                return false;
            }
        }
        rests = rests.length < 4 * (n + 1) ? new double[4 * (n + 9)] : rests;
        for (int t = 0; t <= n; t++) {
            for (int side = 0; side < 4; side++) {
                rests[4 * t + side] = relax.bound(t, side);
            }
        }
        laned = true;
        relax.hopeless = presses && hops == 1 ? SETS_HOPELESS : relax.hopeless;
        return true;
    }

    boolean along(RouteOrderLabel label, int hops, List<double[]> goal, double most) {
        if (!opens(label, hops, goal)) {
            return false;
        }
        double[][] path = new double[n + 1][];
        for (RouteOrderLabel to : chain) {
            int at = to.before.tick - offset;
            double[][] own = to.path;
            for (int t = at; t <= to.tick - offset; t++) {
                path[t] = own == null ? path[at] == null ? new double[]{startX, startZ} : path[at] : own[t - at];
            }
        }
        double miss = chained(most);
        joined = "";
        if (miss > most) {
            miss = Math.min(miss, through(path, 0.0, 0.0, most));
        }
        if (miss <= most) {
            miss = firm(miss, 0.0, 0.0, most);
        }
        label.miss = miss;
        label.leaps = leaps();
        label.sides = every();
        label.loads = loads();
        label.rows = heavy();
        label.worths = worths();
        label.prices = paid();
        keep(label, chain.get(0).before, offset);
        return miss <= most;
    }

    private boolean stays() {
        return runs[0] && chain.get(0).before.hull != null;
    }

    private boolean boxes() {
        double x0 = startX;
        double x1 = startX;
        double z0 = startZ;
        double z1 = startZ;
        double u0 = startMoveX;
        double u1 = startMoveX;
        double w0 = startMoveZ;
        double w1 = startMoveZ;
        for (double[] at : chain.get(0).before.hull == null ? new double[0][] : chain.get(0).before.hull) {
            x0 = Math.min(x0, at[0]);
            x1 = Math.max(x1, at[0]);
            z0 = Math.min(z0, at[1]);
            z1 = Math.max(z1, at[1]);
            u0 = Math.min(u0, at[2]);
            u1 = Math.max(u1, at[2]);
            w0 = Math.min(w0, at[3]);
            w1 = Math.max(w1, at[3]);
        }
        double[] least = new double[2 * (n + 1)];
        double[] most = new double[2 * (n + 1)];
        for (int t = 0; t <= n; t++) {
            if (halted(true, t) && t > 0) {
                x0 = relax.halt(true, t);
                x1 = x0;
                u0 = 0.0;
                u1 = 0.0;
            }
            if (halted(false, t) && t > 0) {
                z0 = relax.halt(false, t);
                z1 = z0;
                w0 = 0.0;
                w1 = 0.0;
            }
            List<double[]> on = stands.get(t);
            if (on != null && !on.isEmpty() && (t > 0 || stays())) {
                double[] all = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
                for (double[] r : on) {
                    all[0] = Math.min(all[0], r[0]);
                    all[1] = Math.max(all[1], r[1]);
                    all[2] = Math.min(all[2], r[2]);
                    all[3] = Math.max(all[3], r[3]);
                }
                if (!halted(true, t)) {
                    x0 = Math.max(x0, all[0]);
                    x1 = Math.min(x1, all[1]);
                }
                if (!halted(false, t)) {
                    z0 = Math.max(z0, all[2]);
                    z1 = Math.min(z1, all[3]);
                }
                if (x0 > x1 + SAME || z0 > z1 + SAME) {
                    return false;
                }
            }
            ways.lowX[t] = x0;
            ways.highX[t] = x1;
            ways.lowZ[t] = z0;
            ways.highZ[t] = z1;
            if (t == n) {
                break;
            }
            double push = relax.push[t];
            double drag = relax.drag[t];
            boolean slow = bars[t] && t > 0;
            least[2 * t] = slow ? -PlanReach.SLIDE : u0 - push;
            most[2 * t] = slow ? PlanReach.SLIDE : u1 + push;
            least[2 * t + 1] = slow ? -PlanReach.SLIDE : w0 - push;
            most[2 * t + 1] = slow ? PlanReach.SLIDE : w1 + push;
            x0 += least[2 * t];
            x1 += most[2 * t];
            z0 += least[2 * t + 1];
            z1 += most[2 * t + 1];
            u0 = drag * least[2 * t];
            u1 = drag * most[2 * t];
            w0 = drag * least[2 * t + 1];
            w1 = drag * most[2 * t + 1];
        }
        for (int t = n - 1; t >= 0; t--) {
            if (!halted(true, t)) {
                ways.lowX[t] = Math.max(ways.lowX[t], ways.lowX[t + 1] - most[2 * t]);
                ways.highX[t] = Math.min(ways.highX[t], ways.highX[t + 1] - least[2 * t]);
            }
            if (!halted(false, t)) {
                ways.lowZ[t] = Math.max(ways.lowZ[t], ways.lowZ[t + 1] - most[2 * t + 1]);
                ways.highZ[t] = Math.min(ways.highZ[t], ways.highZ[t + 1] - least[2 * t + 1]);
            }
            if (ways.lowX[t] > ways.highX[t] + SAME || ways.lowZ[t] > ways.highZ[t] + SAME) {
                return false;
            }
        }
        double before0 = ways.lowZ[0];
        double before1 = ways.highZ[0];
        for (int t = 0; t <= n; t++) {
            double own0 = ways.lowZ[t];
            double own1 = ways.highZ[t];
            if (!halted(false, t) && t > 0) {
                ways.lowZ[t] = Math.min(own0, before0);
                ways.highZ[t] = Math.max(own1, before1);
            }
            before0 = own0;
            before1 = own1;
            if (!halted(true, t) && t < n) {
                ways.lowX[t] = Math.min(ways.lowX[t], ways.lowX[t + 1]);
                ways.highX[t] = Math.max(ways.highX[t], ways.highX[t + 1]);
            }
        }
        return true;
    }

    private boolean lanes(int t) {
        double feet = (t < n ? low[t] : y[n]) + SAME;
        double head = (t < n ? high[t] : y[n]) + BODY - SAME;
        boolean timed = !scene.changing.isEmpty() && t > 0;
        List<double[]> on = stands.get(t);
        on = on == null || (t == 0 ? !stays() : on.size() < 2) ? null : on;
        boolean slides = t < n && slips[t];
        if (!ways.asks(t, timed || slides ? offset + t : -1, feet, slides ? head + y[t] * 1024.0 : head, clear, inside, slides, on)) {
            return ways.opens(t);
        }
        ways.walls();
        for (int x = (int) Math.floor(ways.lowX[t]); x <= (int) Math.floor(ways.highX[t]); x++) {
            for (int z = (int) Math.floor(ways.lowZ[t]); z <= (int) Math.floor(ways.highZ[t]); z++) {
                List<double[]> all = timed ? scene.at(x + 0.5, z + 0.5, offset + t, Double.NaN, 0.0, Double.NaN) : scene.at(x + 0.5, z + 0.5);
                for (int i = 0; i < all.size(); i++) {
                    double[] b = all.get(i);
                    if (b[4] < head && b[5] > feet) {
                        ways.wall(b, t);
                    }
                }
            }
        }
        for (int i = 0; t < n && slips[t] && i < map.ladders.length; i++) {
            if (!map.ladders[i].wet() && map.ladders[i].spans(y[t])) {
                ways.wall(scene.column(map.ladders[i]), t);
            }
        }
        return ways.keeps(t, ways.cut(t, clear, on, inside));
    }

    private void lay() {
        long t0 = System.nanoTime();
        laying();
        RouteOrderDual.SPENT[6] += System.nanoTime() - t0;
    }

    private static final int OPEN = RouteOrderLanes.CORNERS ? 4 : 0;

    private void laying() {
        lays++;
        for (int t = 0; t <= n; t++) {
            double[] r = ways.lane(t);
            double x0 = -rests[4 * t];
            double x1 = rests[4 * t + 1];
            double z0 = -rests[4 * t + 2];
            double z1 = rests[4 * t + 3];
            if (r != null) {
                x0 = Math.max(x0, r[0]);
                x1 = Math.min(x1, r[1]);
                z0 = Math.max(z0, r[2]);
                z1 = Math.min(z1, r[3]);
                double[] was = t == 0 ? null : ways.lane(t - 1);
                if (was != null && was != r && !halted(true, t) && !halted(false, t - 1) && (RouteOrderLanes.CORNERS ? ways.late(t, relax.placeX) : ways.crossesByX(t, relax.placeX, relax.placeZ))) {
                    x0 = Math.max(x0, was[OPEN]);
                    x1 = Math.min(x1, was[OPEN + 1]);
                }
                double[] next = t == n ? null : ways.lane(t + 1);
                if (RouteOrderLanes.CORNERS && next != null && next != r && !halted(true, t) && !halted(true, t + 1) && !halted(false, t) && !ways.late(t + 1, relax.placeX)) {
                    x0 = Math.max(x0, next[OPEN]);
                    x1 = Math.min(x1, next[OPEN + 1]);
                }
                if (next != null && next != r && !halted(true, t + 1) && !halted(false, t) && (RouteOrderLanes.CORNERS || !ways.crossesByX(t + 1, relax.placeX, relax.placeZ))) {
                    z0 = Math.max(z0, next[OPEN + 2]);
                    z1 = Math.min(z1, next[OPEN + 3]);
                }
            }
            if (!halted(true, t)) {
                put(t, 0, -x0);
                put(t, 1, x1);
            }
            if (!halted(false, t)) {
                put(t, 2, -z0);
                put(t, 3, z1);
            }
        }
    }

    double[] laid() {
        double[] out = new double[4 * (n + 1)];
        for (int t = 0; t <= n; t++) {
            for (int side = 0; side < 4; side++) {
                out[4 * t + side] = relax.bound(t, side);
            }
        }
        return out;
    }

    String joined = "";

    private double chained(double most) {
        double[] all = Arrays.copyOf(rests, 4 * (n + 1));
        for (RouteOrderLabel to : chain) {
            int at = to.before.tick - offset;
            for (int i = 0; to.lanes != null && i < to.lanes.length; i++) {
                all[4 * at + i] = Math.min(all[4 * at + i], to.lanes[i]);
            }
        }
        for (int t = 0; t <= n; t++) {
            for (int side = 0; side < 4; side++) {
                if (!halted(side < 2, t)) {
                    put(t, side, all[4 * t + side]);
                }
            }
        }
        return slowly(0.0, 0.0, most);
    }

    private void put(int t, int side, double limit) {
        if (limit < RouteOrderLanes.FAR) {
            relax.row(t, side, limit);
        } else if (relax.bound(t, side) < RouteOrderLanes.FAR) {
            relax.clear(t, side);
        }
    }

    double loosely(double wishX, double wishZ, double most) {
        for (int t = 0; t <= n; t++) {
            for (int side = 0; side < 4; side++) {
                put(t, side, rests[4 * t + side]);
            }
        }
        return slowly(wishX, wishZ, most);
    }

    private double[] aims;

    double[] furthest(RouteOrderLabel label, double[] towards, double most) {
        if (!ready(label, 1, null)) {
            return null;
        }
        laned = true;
        for (int t = 0; t <= n; t++) {
            relax.placeX[t] = label.path[t][0];
            relax.placeZ[t] = label.path[t][1];
            for (int side = 0; side < 4; side++) {
                if (!halted(side < 2, t)) {
                    put(t, side, Math.min(relax.bound(t, side), label.lanes[4 * t + side]));
                }
            }
        }
        double much = Far.of(Far.of(towards[0], towards[1]), Far.of(towards[2], towards[3]) / AHEAD);
        if (!(much > 0.0)) {
            return null;
        }
        aims = new double[4];
        for (int i = 0; i < 4; i++) {
            aims[i] = WISH * towards[i] / much;
        }
        double miss = slowly(0.0, 0.0, most);
        aims = null;
        return miss <= most ? last() : null;
    }

    double restarted(double wishX, double wishZ, double most) {
        relax.starts(chain.get(0).before.hull, startX, startZ, startMoveX, startMoveZ);
        return slowly(wishX, wishZ, most);
    }

    private double slowly(double wishX, double wishZ, double most) {
        long t0 = System.nanoTime();
        double out = slowed(wishX, wishZ, most);
        RouteOrderDual.SPENT[8] += System.nanoTime() - t0;
        RouteOrderDual.SPENT[10] += n;
        RouteOrderDual.SPENT[9]++;
        return out;
    }

    private double slowed(double wishX, double wishZ, double most) {
        double miss = 0.0;
        for (int round = 0; round < 6; round++) {
            solved++;
            miss = aims == null ? relax.solve(WISH * wishX, WISH * wishZ, AHEAD) : relax.solve(aims);
            if (miss > Math.max(GIVE_UP, 9.0 * most)) {
                return miss;
            }
            boolean more = false;
            for (int t = done + 1; t < n; t++) {
                more |= free(t);
                more |= holds[t] && hangs(t) && slowed(t);
            }
            if (!more) {
                return miss;
            }
        }
        return miss;
    }

    double through(double[][] path, double wishX, double wishZ, double most) {
        return through(path, wishX, wishZ, LANE_ROUNDS, most);
    }

    double through(double[][] path, double wishX, double wishZ, int rounds, double most) {
        for (int t = 0; path != null && t <= n; t++) {
            relax.placeX[t] = path[t][0];
            relax.placeZ[t] = path[t][1];
        }
        ways.allow(n);
        Set<Long> seen = new HashSet<Long>();
        double least = Double.POSITIVE_INFINITY;
        for (int round = 0; round < rounds; round++) {
            long t0 = System.nanoTime();
            double cost = ways.choose(0, n, relax.placeX, relax.placeZ);
            RouteOrderDual.SPENT[7] += System.nanoTime() - t0;
            if (cost == Double.POSITIVE_INFINITY) {
                return least;
            }
            if (!seen.add(ways.mark(n))) {
                int heavy = heavy(most);
                if (heavy < 0) {
                    return least;
                }
                ways.ban(heavy);
                continue;
            }
            lay();
            double miss = slowly(wishX, wishZ, most);
            if (miss <= most) {
                return miss;
            }
            least = Math.min(least, miss);
        }
        return least;
    }

    private static final int EASES = Integer.getInteger("pkc.order.setsEases", 4);
    private static final int EASED = Integer.getInteger("pkc.order.setsEased", 4);
    private static final double PUSHED = Double.parseDouble(System.getProperty("pkc.order.setsPushed", "0.5"));
    private static final double GAINS = 0.004;
    int eased;

    void eases(double wishX, double wishZ, double enough, double most) {
        Set<Long> seen = new HashSet<Long>();
        seen.add(ways.mark(n));
        double best = wished(wishX, wishZ);
        double[][] path = path(0);
        int[] lanes = Arrays.copyOf(ways.chosen, n + 1);
        boolean moved = true;
        boolean stands = true;
        for (int round = 0; round < EASES && moved && best < enough; round++) {
            moved = false;
            for (int[] at : tight()) {
                guided(path);
                System.arraycopy(lanes, 0, ways.chosen, 0, n + 1);
                ways.allow(n);
                ways.ban(at[0]);
                double off = ways.choose(0, n, relax.placeX, relax.placeZ);
                ways.allow(n);
                if (off > PUSHED * PUSHED || !seen.add(ways.mark(n))) {
                    continue;
                }
                guided(path);
                lay();
                stands = false;
                eased++;
                if (slowly(wishX, wishZ, most) <= most && wished(wishX, wishZ) > best + GAINS) {
                    best = wished(wishX, wishZ);
                    path = path(0);
                    lanes = Arrays.copyOf(ways.chosen, n + 1);
                    stands = true;
                    moved = true;
                    break;
                }
            }
        }
        if (!stands) {
            guided(path);
            System.arraycopy(lanes, 0, ways.chosen, 0, n + 1);
            lay();
            slowly(wishX, wishZ, most);
        }
    }

    private double wished(double wishX, double wishZ) {
        double[] at = last();
        return wishX * (at[0] + AHEAD * at[2]) + wishZ * (at[1] + AHEAD * at[3]);
    }

    private void guided(double[][] path) {
        for (int t = 0; t <= n; t++) {
            relax.placeX[t] = path[t][0];
            relax.placeZ[t] = path[t][1];
        }
    }

    private int holds(int t, int side) {
        double limit = relax.bound(t, side);
        for (int by : new int[]{t, side < 2 ? t - 1 : t + 1, t + 1}) {
            double[] r = by < 0 || by > n || ways.lanes(by) < 2 ? null : ways.lane(by);
            int at = by == t ? side : OPEN + side;
            if (r != null && Math.abs(((side & 1) == 0 ? -r[at] : r[at]) - limit) < SAME) {
                return by;
            }
        }
        return -1;
    }

    private List<int[]> tight() {
        List<int[]> out = new ArrayList<int[]>();
        List<Double> prices = new ArrayList<Double>();
        for (int t = 0; t <= n; t++) {
            for (int side = 0; side < 4; side++) {
                double price = relax.bound(t, side) < RouteOrderLanes.FAR ? relax.price(t, side) : 0.0;
                int by = price > 1.0e-6 ? holds(t, side) : -1;
                if (by >= 0) {
                    int i = 0;
                    while (i < out.size() && prices.get(i) >= price) {
                        i++;
                    }
                    if (i < EASED) {
                        out.add(i, new int[]{by, side});
                        prices.add(i, price);
                    }
                }
            }
        }
        return out.size() > EASED ? out.subList(0, EASED) : out;
    }

    private int heavy(double most) {
        int out = -1;
        double heaviest = 0.0;
        for (int t = 0; t <= n; t++) {
            double[] r = ways.lane(t);
            if (r == null || ways.lanes(t) < 2) {
                continue;
            }
            for (int side = 0; side < 4; side++) {
                double limit = (side & 1) == 0 ? -r[side] : r[side];
                double price = relax.bound(t, side) >= limit - SAME ? relax.price(t, side) : 0.0;
                if (price > heaviest) {
                    heaviest = price;
                    out = t;
                }
            }
        }
        return out;
    }

    double onward(double wishX, double wishZ, double most) {
        return slowly(wishX, wishZ, most);
    }

    void keeps(RouteOrderLabel label) {
        keep(label, chain.get(0).before, offset);
    }

    double[][] guess(RouteOrderLabel label, double[][] flown) {
        double[][] hull = label.before.hull;
        double x = hull == null ? startX : 0.0;
        double z = hull == null ? startZ : 0.0;
        for (int i = 0; hull != null && i < hull.length; i++) {
            x += hull[i][0] / hull.length;
            z += hull[i][1] / hull.length;
        }
        double[][] out = new double[n + 1][];
        int run = n + 1 - flown.length;
        for (int t = 0; t <= n; t++) {
            double much = run == 0 ? 1.0 : Math.min(1.0, (double) t / run);
            out[t] = t >= run ? flown[t - run] : new double[]{x + much * (flown[0][0] - x), z + much * (flown[0][1] - z)};
        }
        return out;
    }

    long way() {
        return ways.mark(n);
    }

    double[][] path(int hopsBack) {
        int from = hopsBack == 0 ? 0 : chain.get(chain.size() - hopsBack).before.tick - offset;
        double[][] out = new double[n - from + 1][];
        for (int t = from; t <= n; t++) {
            out[t - from] = new double[]{relax.placeX[t], relax.placeZ[t]};
        }
        return out;
    }

    private void starts(double[][] hull) {
        for (double[] one : hull) {
            startX += one[0] / hull.length;
            startZ += one[1] / hull.length;
            startMoveX += one[2] / hull.length;
            startMoveZ += one[3] / hull.length;
        }
        relax.starts(hull, startX, startZ, startMoveX, startMoveZ);
    }

    double[] lands(int k) {
        double drag = relax.drag[k - 1];
        double fromX = halted(true, k - 1) ? relax.halt(true, k - 1) : relax.placeX[k - 1];
        double fromZ = halted(false, k - 1) ? relax.halt(false, k - 1) : relax.placeZ[k - 1];
        return new double[]{relax.placeX[k], relax.placeZ[k], moving(drag * (relax.placeX[k] - fromX)), moving(drag * (relax.placeZ[k] - fromZ))};
    }

    double[] startPull() {
        return relax.startPull();
    }

    double leans(double wishX, double wishZ, double most) {
        return settle(wishX, wishZ, most);
    }

    String told() {
        StringBuilder out = new StringBuilder();
        for (int t = 0; t <= n; t++) {
            if (t < n && hop[t] < chain.size() && t < n) {
                continue;
            }
            out.append(String.format(Locale.ROOT, " | %d y %.2f at %.3f %.3f", t + offset, y[t], relax.placeX[t], relax.placeZ[t]));
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double limit = relax.bound(t, side);
                out.append(limit < 1.0e8 ? String.format(Locale.ROOT, " %s %.3f%s", new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -limit : limit, walls[side][t] == null ? "" : "w") : "");
            }
        }
        return out.toString();
    }

    double[] before() {
        return lands(chain.get(chain.size() - 1).before.tick - offset);
    }

    double[] last() {
        return lands(n);
    }

    void teaches(double apart, int most) {
        for (int i = 0; i + 1 < chain.size(); i++) {
            RouteOrderLabel to = chain.get(i);
            if (to.hull != null) {
                to.teach(lands(to.tick - offset), apart, most);
            }
        }
    }

    private double[][] leaps() {
        double[][] out = new double[chain.size()][];
        for (int i = 0; i < out.length; i++) {
            int k = chain.get(i).leaves() - offset;
            double much = Far.of(relax.thrustX[k], relax.thrustZ[k]);
            out[i] = jumps[k] && much > FIRM ? new double[]{relax.thrustX[k] / much, relax.thrustZ[k] / much} : null;
        }
        return out;
    }

    private void leap() {
        for (RouteOrderLabel to : chain) {
            int k = to.leaves() - offset;
            double[] way = to.jumps;
            if (jumps[k] && real != null && to.leaves() + 1 < real.length && to.leaves() > 0) {
                int t = to.leaves();
                double x = real[t + 1][0] - real[t][0] - (k == 0 ? 0.0 : relax.drag[k - 1]) * (real[t][0] - real[t - 1][0]);
                double z = real[t + 1][2] - real[t][2] - (k == 0 ? 0.0 : relax.drag[k - 1]) * (real[t][2] - real[t - 1][2]);
                double much = Far.of(x, z);
                way = much > FIRM * relax.push[k] && much < 1.01 * relax.push[k] ? new double[]{x / much, z / much} : null;
            }
            if (jumps[k] && way != null) {
                relax.leanX[k] = LEANS * way[0];
                relax.leanZ[k] = LEANS * way[1];
                leapt[k] = way;
            }
        }
    }

    private static final class Near {
        private final List<double[]> from;
        private final List<double[]> to;
        private final int ticks;

        private Near(List<double[]> from, List<double[]> to, int ticks) {
            this.from = from;
            this.to = to;
            this.ticks = ticks;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(from) + System.identityHashCode(to)) + ticks;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Near && ((Near) o).from == from && ((Near) o).to == to && ((Near) o).ticks == ticks;
        }
    }

    private void reachable() {
        for (int pass = 0; pass < 2; pass++) {
            boolean back = pass == 1;
            int last = -1;
            for (int i = 0; i <= n; i++) {
                int t = back ? n - i : i;
                if (stands.get(t) == null) {
                    continue;
                }
                if (last >= 0 && stands.get(t) != stands.get(last) && Math.abs(t - last) <= REACH_TICKS && stands.get(t).size() > 1) {
                    List<double[]> near = scene.near(stands.get(last), stands.get(t), Math.abs(t - last));
                    if (!near.isEmpty() && near.size() < stands.get(t).size()) {
                        stands.set(t, near);
                    }
                }
                last = t;
            }
        }
    }

    private static double gap(double[] a, double[] b) {
        double x = Math.max(0.0, Math.max(a[0] - b[1], b[0] - a[1]));
        double z = Math.max(0.0, Math.max(a[2] - b[3], b[2] - a[3]));
        return Math.sqrt(x * x + z * z);
    }

    private static boolean holds(List<double[]> rects, double[] one) {
        for (double[] rect : rects) {
            if (Arrays.equals(rect, one)) {
                return true;
            }
        }
        return false;
    }

    private static int nearestSide(double[] b, double[] path) {
        int best = clear(b, 1, path[0]) > clear(b, 0, path[0]) ? 1 : 0;
        for (int side = 2; side < RouteOrderDual.SIDES; side++) {
            best = clear(b, side, path[1]) > clear(b, best, best < 2 ? path[0] : path[1]) ? side : best;
        }
        return best;
    }

    private static int crossing(double[] b, double[] path) {
        double alongX = Math.max(clear(b, 0, path[0]), clear(b, 1, path[0]));
        double alongZ = Math.max(clear(b, 2, path[2]), clear(b, 3, path[2]));
        return alongX >= alongZ ? clear(b, 0, path[0]) >= alongX ? 0 : 1 : clear(b, 2, path[2]) >= alongZ ? 2 : 3;
    }

    private static boolean beside(double[] b, double[] path) {
        return b[4] < path[4] + BODY - SAME && b[5] > path[3] + SAME
                && Math.floor(b[0]) <= Math.floor(path[0]) + AROUND && Math.floor(b[1]) >= Math.floor(path[0]) - AROUND
                && Math.floor(b[2]) <= Math.floor(path[1]) + AROUND && Math.floor(b[3]) >= Math.floor(path[1]) - AROUND;
    }

    private Integer turned(double[] b, int t, boolean crosses) {
        Integer seen = !ties || !ROUNDING || t < 1 ? null : crosses ? rounding(t, b) : following(t, b);
        if (seen != null) {
            return seen;
        }
        Integer known = turns.isEmpty() ? null : turns.get(corner(b, crosses ? -t : t));
        double[] path = known != null || t < 0 || t >= paths.length ? null : paths[t];
        return path == null || !beside(b, path) ? known : (Integer) (crosses ? crossing(b, path) : nearestSide(b, path));
    }

    private List<List<RouteOrderLabel.Turn>> every() {
        List<List<RouteOrderLabel.Turn>> out = new ArrayList<List<RouteOrderLabel.Turn>>();
        for (int i = 0; i < chain.size(); i++) {
            out.add(new ArrayList<RouteOrderLabel.Turn>());
        }
        for (int t = 1; t < n; t++) {
            int leg = hop[t] - 1;
            if (leg < 0) {
                continue;
            }
            double[] home = stands.get(t) == null || stands.get(t).size() < 2 ? null : home(stands.get(t), relax.placeX[t], relax.placeZ[t]);
            if (home != null) {
                out.get(leg).add(new RouteOrderLabel.Turn(t + offset - chain.get(leg).leaves(), home, HOME));
            }
            for (int axis = 0; axis < 2; axis++) {
                if (brakes.contains(2 * t + axis)) {
                    out.get(leg).add(new RouteOrderLabel.Turn(t + offset - chain.get(leg).leaves(), new double[6], SLOWS + axis));
                }
            }
            if (lates.containsKey(t)) {
                out.get(leg).add(new RouteOrderLabel.Turn(t + offset - chain.get(leg).leaves(), lates.get(t), LATE));
            }
            double[] path = {relax.placeX[t], relax.placeZ[t], relax.placeZ[t - 1], low[t], high[t], slips[t] ? y[t] : Double.NaN};
            RouteOrderLabel.Turn turn = new RouteOrderLabel.Turn(t + offset - chain.get(leg).leaves(), path, PATH);
            if (PATHS) {
                out.get(leg).add(turn);
            } else {
                scene.spread(turn, out.get(leg));
            }
        }
        return out;
    }

    private List<List<RouteOrderLabel.Turn>> sides() {
        List<List<RouteOrderLabel.Turn>> out = new ArrayList<List<RouteOrderLabel.Turn>>();
        for (int i = 0; i < chain.size(); i++) {
            out.add(new ArrayList<RouteOrderLabel.Turn>());
        }
        for (int t = 1; t < n; t++) {
            int leg = hop[t] - 1;
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                if (walls[side][t] != null && leg >= 0) {
                    out.get(leg).add(new RouteOrderLabel.Turn(t + offset - chain.get(leg).leaves(), walls[side][t], side));
                }
            }
        }
        return out;
    }

    private void always() {
        for (int t = done + 1; t <= n; t++) {
            if (stands.get(t) != null && stands.get(t).size() == 1) {
                double[] rect = stands.get(t).get(0);
                bound(t, 0, -rect[0] - inside);
                bound(t, 1, rect[1] - inside);
                bound(t, 2, -rect[2] - inside);
                bound(t, 3, rect[3] - inside);
            }
        }
        for (RouteOrderLabel to : chain) {
            for (RouteOrderLabel.Bump bump : to.bumps) {
                int t = to.leaves() - offset + bump.tick;
                if (t <= done) {
                    continue;
                }
                bound(t, bump.side ^ 1, (bump.side & 1) == 0 ? bump.wall : -bump.wall);
            }
        }
        for (int t = Math.max(2, done + 2); t <= n; t++) {
            free(true, t);
            free(false, t);
        }
        speeds.forEach((key, way) -> {
            if ((key >> 1) - 1 > done || done == 0) {
                steps((key & 1) != 0, key >> 1, way);
            }
        });
    }

    private void free(boolean alongX, int t) {
        if (halted(alongX, t) && !halted(alongX, t - 1)) {
            boolean up = (alongX ? relax.wayX : relax.wayZ)[t] > 0;
            bound(t - 1, (alongX ? 0 : 2) + (up ? 1 : 0), up ? relax.halt(alongX, t) : -relax.halt(alongX, t));
        }
    }

    private void glide() {
        glideAt = 0;
        glides();
        relax.pinned();
    }

    private void glides() {
        double x = startX;
        double z = startZ;
        double moveX = startMoveX;
        double moveZ = startMoveZ;
        relax.freeX[glideAt] = x;
        relax.freeZ[glideAt] = z;
        for (int t = glideAt; t < n; t++) {
            boolean first = t == glideAt;
            boolean fromX = !first && halted(true, t);
            boolean fromZ = !first && halted(false, t);
            x = fromX ? relax.halt(true, t) : x;
            z = fromZ ? relax.halt(false, t) : z;
            moveX = fromX ? 0.0 : relax.stillX[t] && (!first || relax.keepX[t] != 0.0) ? relax.keepX[t] : first ? moveX : relax.drag[t - 1] * moveX;
            moveZ = fromZ ? 0.0 : relax.stillZ[t] && (!first || relax.keepZ[t] != 0.0) ? relax.keepZ[t] : first ? moveZ : relax.drag[t - 1] * moveZ;
            x += moveX;
            z += moveZ;
            relax.freeX[t + 1] = x;
            relax.freeZ[t + 1] = z;
        }
    }

    double carried(boolean alongX, int t) {
        double[] place = alongX ? relax.placeX : relax.placeZ;
        double before = t < 2 || !halted(alongX, t - 1) ? place[Math.max(0, t - 1)] : relax.halt(alongX, t - 1);
        return t == 0 || halted(alongX, t) || (alongX ? relax.stillX : relax.stillZ)[t] ? 0.0 : relax.drag[t - 1] * (place[t] - before);
    }

    void speed(boolean alongX, int t, int way) {
        int side = RouteOrderDual.STEP + (alongX ? 0 : 2);
        relax.clear(t - 1, side);
        relax.clear(t - 1, side + 1);
        relax.still(alongX, t, way == 0);
        speeds.put(2 * t + (alongX ? 1 : 0), way);
        steps(alongX, t, way);
        glide();
    }

    private void steps(boolean alongX, int t, int way) {
        int side = RouteOrderDual.STEP + (alongX ? 0 : 2);
        double most = (way == 0 ? STILL - STILL_ROOM : -STILL - STILL_ROOM) / relax.drag[t - 1];
        if (way >= 0) {
            bound(t - 1, side, most);
        }
        if (way <= 0) {
            bound(t - 1, side + 1, most);
        }
    }

    private boolean laned;

    private double settle(double wishX, double wishZ, double most) {
        if (laned) {
            return slowly(wishX, wishZ, most);
        }
        double miss = 0.0;
        boolean open = true;
        boolean rough = ROUGH > 0.0 && !relax.patient;
        clamps.clear();
        brakes.forEach(key -> clamps.put(key, MOST_CLAMPS));
        for (int round = 0; round < ROUNDS && open; round++) {
            solved++;
            relax.roughly = rough ? ROUGH : 0.0;
            miss = relax.solve(wishes * wishX, wishes * wishZ, AHEAD);
            relax.roughly = 0.0;
            if (real == null && (miss > Math.max(GIVE_UP, 9.0 * most) || miss > 2.0 * enough)) {
                break;
            }
            open = rows() || rough;
            rough = rough && open && worst > 0.0;
        }
        return open ? miss + worst * worst : miss;
    }

    double nudge(double[] offX, double[] offZ, int until, double wishX, double wishZ, double most) {
        for (int t = 1; t <= n; t++) {
            relax.freeX[t] += offX[Math.min(t, until)];
            relax.freeZ[t] += offZ[Math.min(t, until)];
        }
        double miss = settle(wishX, wishZ, most);
        if (miss <= FITS) {
            return miss;
        }
        relax.open();
        sides.clear();
        Arrays.fill(trails, null);
        always();
        return settle(wishX, wishZ, most);
    }

    int brokenAt() {
        return relax.brokenAt();
    }

    String broken() {
        return relax.broken();
    }

    boolean halted(boolean alongX, int t) {
        return !Double.isNaN(relax.halt(alongX, t));
    }

    double room() {
        return inside;
    }

    void exactly(double room) {
        fits = Math.max(FITS, ROOMY * room * room);
        inside = room;
        clear = room;
        relax.most = LONGER;
        relax.patient = true;
        relax.stiff = STIFFER;
        presses = false;
    }

    void coarse() {
        inside = INSIDE;
        clear = CLEAR;
        relax.most = RouteOrderDual.MOST;
        relax.patient = false;
        relax.stiff = RouteOrderDual.STIFF;
        presses = true;
    }

    boolean proves(RouteOrderLabel label, int hops, List<double[]> goal, double most) {
        return proves(label, hops, 0.0, 0.0, goal, most);
    }

    boolean proves(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        enough = most;
        try {
            return solve(label, hops, wishX, wishZ, goal, most);
        } finally {
            enough = Double.POSITIVE_INFINITY;
        }
    }

    double grown(RouteOrderLabel label, int hops, List<double[]> goal) {
        double least = label.miss;
        List<RouteOrderLabel.Turn> known = label.turns;
        List<RouteOrderLabel.Turn> now = Collections.<RouteOrderLabel.Turn>emptyList();
        RouteOrderLabel anchor = label.before;
        int solves = 0;
        for (int more = 1; more <= hops && anchor != null; more++, anchor = anchor.before) {
            if (anchor.x == null) {
                continue;
            }
            label.turns = now;
            misses(label, more, goal, LOOSE);
            now = lastSides();
            solves++;
            if (label.miss < least) {
                least = label.miss;
                known = now;
            }
            if (least <= SURELY || solves > GROWS && label.miss > GROWS_OFF) {
                break;
            }
        }
        presses = true;
        label.turns = known;
        label.miss = least;
        return least;
    }

    double misses(RouteOrderLabel label, int hops, List<double[]> goal, double cut) {
        presses = false;
        hard = false;
        proves(label, hops, goal, cut);
        return label.miss;
    }

    double bends(RouteOrderLabel label, int hops, List<double[]> goal, double cut) {
        double least = misses(label, hops, goal, cut);
        List<RouteOrderLabel.Turn> before = label.turns;
        turned(label, hops, 0.0, 0.0, goal, LOOSE);
        if (label.miss >= least) {
            label.turns = before;
            return least;
        }
        return label.miss;
    }

    void screen(RouteOrderLabel label, int hops, List<double[]> goal, double cut) {
        enough = cut;
        presses = false;
        hard = false;
        try {
            solve(label, hops, 0.0, 0.0, goal, cut);
        } finally {
            enough = Double.POSITIVE_INFINITY;
            presses = true;
        }
    }

    boolean holds(RouteOrderLabel end, List<double[]> goal, double room) {
        hard = false;
        exactly(room);
        RouteOrderLabel next = end.settled();
        solve(next, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
        boolean out = next.miss <= fits;
        coarse();
        return out;
    }

    RouteOrderLabel whole(RouteOrderLabel end, List<double[]> goal, double cut) {
        enough = cut;
        try {
            RouteOrderLabel out = whole(end, goal);
            out.cut = out.miss > cut ? cut : Double.POSITIVE_INFINITY;
            return out;
        } finally {
            enough = Double.POSITIVE_INFINITY;
        }
    }

    RouteOrderLabel whole(RouteOrderLabel end, List<double[]> goal) {
        presses = false;
        hard = false;
        wholes++;
        solve(end, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
        RouteOrderLabel best = end;
        for (int more = 0; more < ANEW && best.miss > SURELY && best.miss < NEARBY && best.miss <= enough; more++) {
            RouteOrderLabel next = best.settled();
            solve(next, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
            if (next.miss >= LESS * best.miss) {
                break;
            }
            best = next;
        }
        if (best.miss > SURELY && best.miss < CLOSE) {
            exactly(FINEST);
            RouteOrderLabel next = best.settled();
            solve(next, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
            if (next.miss <= FITS) {
                next.miss = 0.0;
                best = next;
            } else {
                best.miss = Math.max(best.miss, CERTAIN * (HARDLY + (2.0 - HARDLY) * Math.min(1.0, Math.sqrt(next.miss / CERTAIN))));
            }
        }
        best.why = scene.tells && best.miss > CERTAIN && best.miss < NEARBY ? prices() + lacking : "";
        coarse();
        return best;
    }

    private List<List<RouteOrderLabel.Turn>> heavy() {
        List<List<RouteOrderLabel.Turn>> out = new ArrayList<List<RouteOrderLabel.Turn>>();
        for (int i = 0; i < chain.size(); i++) {
            out.add(new ArrayList<RouteOrderLabel.Turn>());
        }
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES && hop[t] > 0; side++) {
                if (walls[side][t] != null && relax.price(t, side) > 0.0 && !halted(side < 2, t)) {
                    out.get(hop[t] - 1).add(new RouteOrderLabel.Turn(t + offset - chain.get(hop[t] - 1).leaves(), walls[side][t], side));
                }
            }
        }
        return out;
    }

    private List<List<double[]>> paid() {
        List<List<double[]>> out = new ArrayList<List<double[]>>();
        for (int i = 0; i < chain.size(); i++) {
            out.add(new ArrayList<double[]>());
        }
        for (int t = 1; t <= n; t++) {
            int leg = Math.max(1, hop[Math.min(t, n - 1)]) - 1;
            for (int which = 0; which < 2 * RouteOrderDual.STEP; which++) {
                if (relax.price(t, which) > 0.0) {
                    out.get(leg).add(new double[]{t + offset - chain.get(leg).leaves(), which, relax.price(t, which), relax.stiff});
                }
            }
        }
        return out;
    }

    private void late(boolean first) {
        for (int t = 1; real != null && t < n && offset + t + 1 < real.length; t++) {
            if (runs[t] && home(stands.get(t), real[offset + t][0], real[offset + t][2]) == null && home(stands.get(t), real[offset + t + 1][0], real[offset + t + 1][2]) != null) {
                lates.put(t, stands.get(t).get(0));
            }
        }
        for (RouteOrderLabel to : chain) {
            if (to.leg.floor >= 0 || to.leg.exit == WindowContact.Exit.STEP) {
                lates.remove(to.tick - offset);
            }
        }
        for (int t : new ArrayList<Integer>(lates.keySet())) {
            if (t < (first ? 0 : 1) || t >= n || !runs[t] || stands.get(t) == null || lates.containsKey(t - 1)) {
                lates.remove(t);
                continue;
            }
            stands.set(t + 1, stands.get(t + 1) == null ? stands.get(t) : stands.get(t + 1));
            stands.set(t, null);
        }
    }

    private void warm() {
        for (RouteOrderLabel to : chain) {
            for (RouteOrderLabel.Turn row : WARM ? to.warm : Collections.<RouteOrderLabel.Turn>emptyList()) {
                int t = to.leaves() - offset + row.tick;
                Integer known = t <= done || t >= n ? null : turned(row.block, t, false);
                if (known == null || known != row.side || halted(row.side < 2, t) || row.block[4] >= high[t] + BODY - SAME || row.block[5] <= low[t] + SAME) {
                    continue;
                }
                bound(t, row.side, (row.side & 1) == 0 ? -(face(row.block, row.side) + clear) : face(row.block, row.side) - clear);
                walls[row.side][t] = row.block;
            }
        }
        for (RouteOrderLabel to : chain) {
            for (double[] row : PAID ? to.paid : Collections.<double[]>emptyList()) {
                int t = to.leaves() - offset + (int) row[0];
                if (t > done && t <= n && row[3] == relax.stiff) {
                    relax.pay(t, (int) row[1], row[2]);
                }
            }
        }
    }

    private double[] worths() {
        double[] all = relax.worths();
        double[] out = new double[chain.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = all[chain.get(i).leaves() - offset];
        }
        return out;
    }

    private int[][] loads() {
        List<int[]> all = new ArrayList<int[]>();
        double heaviest = 0.0;
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                boolean stands = runs[t] && walls[side][t] == null && !lates.containsKey(t - 1);
                if ((walls[side][t] != null || stands) && relax.price(t, side) > 0.0) {
                    all.add(new int[]{t + offset, side, stands ? 1 : 0});
                    heaviest = Math.max(heaviest, relax.price(t, side));
                }
            }
        }
        for (int t = 1; t < n; t++) {
            for (int axis = 0; axis < 2; axis++) {
                int way = RouteOrderDual.STEP + (axis == 1 ? 0 : 2);
                for (int side = way; side < way + 2 && relax.kept(axis == 1, t) != 0.0; side++) {
                    if (relax.price(t, side) > 0.0) {
                        all.add(new int[]{t + offset, side, 2 + axis});
                        heaviest = Math.max(heaviest, relax.price(t, side));
                    }
                }
            }
        }
        double least = LIGHT * heaviest;
        all.removeIf(row -> relax.price(row[0] - offset, row[1]) < least);
        all.sort((a, b) -> Double.compare(relax.price(b[0] - offset, b[1]), relax.price(a[0] - offset, a[1])));
        return all.subList(0, Math.min(CORNERS, all.size())).toArray(new int[0][]);
    }

    RouteOrderLabel around(RouteOrderLabel from, List<double[]> goal, BooleanSupplier stopped) {
        RouteOrderLabel best = from;
        for (RouteOrderLabel other : RouteOrderAround.passed(scene, from)) {
            if (stopped.getAsBoolean() || best.miss <= SURELY) {
                break;
            }
            RouteOrderLabel now = whole(other, goal);
            best = now.miss < best.miss ? now : best;
        }
        return best;
    }

    RouteOrderLabel cornered(RouteOrderLabel from, List<double[]> goal, boolean quick, BooleanSupplier stopped) {
        RouteOrderLabel best = from;
        for (int round = 0; round < TURNS && best.miss > SURELY && best.sides != null; round++) {
            RouteOrderLabel next = null;
            List<RouteOrderLabel> others = RouteOrderAround.passed(scene, best);
            others.addAll(RouteOrderCorners.moved(scene, best, quick ? QUICKLY : Integer.MAX_VALUE));
            for (RouteOrderLabel other : others) {
                if (stopped.getAsBoolean()) {
                    return best;
                }
                RouteOrderLabel now = whole(other, goal);
                next = next == null || now.miss < next.miss ? now : next;
                if (now.miss <= SURELY) {
                    return now;
                }
                if (quick && now.miss < CLEARLY * best.miss) {
                    break;
                }
            }
            if (next == null || next.miss >= STRAIGHTER * best.miss) {
                return best;
            }
            best = next;
        }
        return best;
    }

    void lean(int k, double x, double z) {
        relax.leanX[k] = x;
        relax.leanZ[k] = z;
    }

    void pin(int k) {
        relax.pin(k);
    }

    boolean tells() {
        return scene.tells;
    }

    long rounds() {
        return relax.rounds;
    }

    int ticks() {
        return n;
    }

    String lacking = "";
    private double enough = Double.POSITIVE_INFINITY;

    int heaviest() {
        int out = -1;
        double most = 0.0;
        for (int t = 0; t <= n; t++) {
            for (int which = 0; which < 2 * RouteOrderDual.STEP; which++) {
                double price = relax.price(t, which);
                if (price > most) {
                    most = price;
                    out = offset + t;
                }
            }
        }
        return out;
    }

    String prices() {
        StringBuilder out = new StringBuilder();
        List<int[]> all = new ArrayList<int[]>();
        for (int t = 0; t <= n; t++) {
            for (int which = 0; which < 2 * RouteOrderDual.STEP; which++) {
                if (relax.price(t, which) > 0.0) {
                    all.add(new int[]{t, which});
                }
            }
        }
        all.sort((a, b) -> Double.compare(relax.price(b[0], b[1]), relax.price(a[0], a[1])));
        for (int[] row : all.subList(0, Math.min(24, all.size()))) {
            out.append(String.format(Locale.ROOT, " | %d side %d limit %.6f price %.4f%s", offset + row[0], row[1], relax.bound(row[0], row[1]), relax.price(row[0], row[1]), row[1] < RouteOrderDual.SIDES && walls[row[1]][row[0]] != null ? " " + Arrays.toString(walls[row[1]][row[0]]) : ""));
        }
        return out.toString();
    }

    String limits(int t) {
        return String.format(Locale.ROOT, " t %d x %.6f..%.6f z %.6f..%.6f grip %d", offset + t, -relax.bound(t, 0), relax.bound(t, 1), -relax.bound(t, 2), relax.bound(t, 3), grips[t]);
    }

    boolean climbs(int t, double motion) {
        RouteOrderLabel last = chain.get(chain.size() - 1);
        boolean lifted = t + 1 == n && y[n] > y[t] && (last.leg.floor >= 0 || last.leg.exit == WindowContact.Exit.STEP);
        return t < n && !jumps[t] && motion - (lifted ? 0.0 : y[t + 1] - y[t]) > SLOWER;
    }

    boolean sinks(int t, double motion) {
        return t < n && !jumps[t] && y[t + 1] > y[t] && y[t + 1] - y[t] - motion > SLOWER;
    }

    boolean jumps(int k) {
        return jumps[k];
    }

    boolean sneaks(int k) {
        return sneaks[k];
    }

    double height(int k) {
        return y[k];
    }

    double firm(double miss, double wishX, double wishZ, double most) {
        double now = miss;
        double lean = LEANS;
        for (int round = 0; round < (relax.patient ? FIRMEST : FIRMER); round++) {
            boolean weak = false;
            for (int k = done; k < n; k++) {
                double much = jumps[k] && !halted(true, k + 1) && !halted(false, k + 1) ? Far.of(relax.thrustX[k], relax.thrustZ[k]) : 1.0;
                if (much < FIRM && much > WALKED) {
                    weak = true;
                    relax.leanX[k] = lean * (leapt[k] == null ? relax.thrustX[k] / much : leapt[k][0]);
                    relax.leanZ[k] = lean * (leapt[k] == null ? relax.thrustZ[k] / much : leapt[k][1]);
                }
            }
            if (!weak) {
                return now;
            }
            firmed++;
            lean *= relax.patient ? HEAVIER : 1.0;
            now = settle(wishX, wishZ, most);
            if (now > most || relax.lost) {
                soft++;
                return now;
            }
        }
        double lacks = 0.0;
        lacking = "";
        for (int k = done; k < n; k++) {
            double much = jumps[k] && !halted(true, k + 1) && !halted(false, k + 1) ? Far.of(relax.thrustX[k], relax.thrustZ[k]) : 1.0;
            lacks = much < FIRM && much > WALKED ? Math.max(lacks, (FIRM - much) * relax.push[k]) : lacks;
            lacking += scene.tells && much < FIRM && much > WALKED ? String.format(Locale.ROOT, " jump %d much %.3f lean %.2f %.2f thrust %.3f %.3f", offset + k, much, relax.leanX[k], relax.leanZ[k], relax.thrustX[k], relax.thrustZ[k]) : "";
        }
        soft += lacks > 0.0 ? 1 : 0;
        return now + lacks * lacks;
    }

    int slows(int from, int to) {
        for (int t = from; t < Math.min(n, to); t++) {
            for (int axis = 0; axis < 2; axis++) {
                double speed = Math.abs(carried(axis == 1, t));
                if (speed > 1.0e-5 && speed < STILL && !speeds.containsKey(2 * t + axis)) {
                    return 2 * t + axis;
                }
            }
        }
        return -1;
    }

    void slow(boolean alongX, int t, int way) {
        int side = RouteOrderDual.STEP + (alongX ? 0 : 2);
        relax.clear(t - 1, side);
        relax.clear(t - 1, side + 1);
        relax.still(alongX, t, way == 0);
        speeds.put(2 * t + (alongX ? 1 : 0), way);
        steps(alongX, t, way);
    }

    double whole(double miss, double wishX, double wishZ, double most) {
        if (!RESTORES || !BOTH_SIDES || !scene.rich) {
            return whole(miss, wishX, wishZ, most, 1);
        }
        Object[] state = state(9);
        double first = whole(miss, wishX, wishZ, most, 1);
        if (!parted) {
            return first;
        }
        Object[] left = state(10);
        back(state);
        double second = whole(miss, wishX, wishZ, most, -1);
        if (!parted) {
            return second;
        }
        parted = true;
        back(left);
        return first;
    }

    private boolean parted;

    private double whole(double miss, double wishX, double wishZ, double most, int first) {
        int until = Math.min(n, done + WHOLE);
        Object[] before = relax.saved(6);
        double[] wasX = Arrays.copyOf(relax.leanX, n);
        double[] wasZ = Arrays.copyOf(relax.leanZ, n);
        double now = miss;
        Object[] state = RESTORES ? state(4) : null;
        int side = first;
        boolean part = false;
        for (int round = 0; round < WHOLE_ROUNDS; round++) {
            part = false;
            for (int k = done; k < until; k++) {
                if (relax.push[k] == 0.0 || halted(true, k + 1) || halted(false, k + 1) || KEEPS_WANTED && wanted.containsKey(k)) {
                    continue;
                }
                double x = relax.thrustX[k];
                double z = relax.thrustZ[k];
                double much = Far.of(x, z);
                if (jumps[k]) {
                    if (much > STRAIGHTER && much <= NEARLY) {
                        relax.leanX[k] = LEANS * x / much;
                        relax.leanZ[k] = LEANS * z / much;
                        part = true;
                    }
                    continue;
                }
                double turn = much > NEARLY ? 0.0 : side * Math.acos(Math.min(1.0, much)) * (round == 0 ? 1.0 : HALFWAY);
                side = much > NEARLY ? side : -side;
                part |= much <= NEARLY;
                if (much > 1.0e-9) {
                    relax.leanX[k] = LEANS * (x * StrictMath.cos(turn) - z * StrictMath.sin(turn)) / much;
                    relax.leanZ[k] = LEANS * (x * StrictMath.sin(turn) + z * StrictMath.cos(turn)) / much;
                }
            }
            if (!part) {
                break;
            }
            now = again(wishX, wishZ, most);
        }
        parted = part || now > Math.max(fits, miss);
        if (now <= Math.max(fits, miss)) {
            return now;
        }
        if (state != null) {
            back(state);
            return miss;
        }
        System.arraycopy(wasX, 0, relax.leanX, 0, n);
        System.arraycopy(wasZ, 0, relax.leanZ, 0, n);
        relax.back(before);
        return again(wishX, wishZ, most);
    }

    double over(int t, FastPlayer p) {
        double[] rect = stands.get(t) == null ? null : nearest(stands.get(t), p.posX, p.posZ);
        if (lands[t] && stands.get(t) != null && stands.get(t).stream().noneMatch(r -> p.posX > r[0] + FLOATS && p.posX < r[1] - FLOATS && p.posZ > r[2] + FLOATS && p.posZ < r[3] - FLOATS)) {
            return BESIDES;
        }
        double sum = rect == null ? 0.0 : off(rect, p.posX, p.posZ) * off(rect, p.posX, p.posZ);
        for (int side = 0; side < RouteOrderDual.STEP; side++) {
            double at = side < 2 ? p.posX : p.posZ;
            double over = halted(side < 2, t) ? 0.0 : ((side & 1) == 0 ? -at : at) - relax.bound(t, side) - 0.9 * inside;
            sum += over > 0.0 ? over * over : 0.0;
        }
        return sum;
    }

    private double walked(int k, double push) {
        return push <= PlanReach.AIR_PUSH || sneaks[k] ? push : (jumps[k] ? push - LEAPS : push) * WALKING;
    }

    double pushes(int t) {
        return relax.push[t];
    }

    boolean passes(int t, FastPlayer p) {
        double now = t < n ? relax.push[t] : 0.0;
        double next = t + 1 < n ? relax.push[t + 1] : 0.0;
        passed(t, p);
        return (t >= n || relax.push[t] == now) && (t + 1 >= n || relax.push[t + 1] == next);
    }

    void passed(int t, FastPlayer p) {
        done = t;
        if (t > 0) {
            relax.push[t - 1] = 0.0;
        }
        for (int k = 0; k <= t; k++) {
            relax.freeX[k] = k == t ? p.posX : relax.freeX[k];
            relax.freeZ[k] = k == t ? p.posZ : relax.freeZ[k];
            for (int side = 0; side < RouteOrderDual.STEP; side++) {
                relax.clear(k, side);
                if (k < t) {
                    relax.clear(k, RouteOrderDual.STEP + side);
                }
            }
        }
        if (t < n && relax.push[t] > 0.0 && relax.push[t] <= PlanReach.AIR_PUSH) {
            relax.push[t] = PlanReach.AIR_PUSH * (p.jumpMovementFactor < WALKS ? WALKING : 1.0) * (sneaks[t] ? SNEAKING : 1.0);
        }
        if (TOUCH_WALKS && t > 0 && t < n && p.collidedHorizontally && !halted(true, t) && !halted(false, t)) {
            relax.push[t] = walked(t, unspent[t]);
        }
        if (TOUCH_SLOWS && t + 1 < n && unspent[t + 1] <= PlanReach.AIR_PUSH && !halted(true, t) && !halted(false, t) && !sneaks[t]) {
            relax.push[t + 1] = unspent[t + 1] * (p.collidedHorizontally ? WALKING : 1.0);
        }
        startX = p.posX;
        startZ = p.posZ;
        startMoveX = moving(p.motionX);
        startMoveZ = moving(p.motionZ);
        glideAt = t;
        glides();
    }

    @SuppressWarnings("unchecked")
    Object[] state(int slot) {
        Object[] now = {null, relax.placeX, relax.placeZ, relax.thrustX, relax.thrustZ, relax.stillX, relax.stillZ, relax.keepX, relax.keepZ, walls[0], walls[1], walls[2], walls[3], null, null, relax.leanX, relax.leanZ, null, trails};
        Object[] out = slots[slot] == null ? new Object[now.length] : slots[slot];
        slots[slot] = out;
        for (int i = 0; i < now.length; i++) {
            out[i] = now[i] == null ? out[i] : RouteOrderDual.kept(out[i], now[i], Array.getLength(now[i]));
        }
        out[0] = relax.saved(slot);
        out[13] = kept((Map<Corner, Integer>) out[13], sides);
        out[14] = kept((Map<Integer, Integer>) out[14], speeds);
        out[17] = relax.lost;
        return out;
    }

    private static <K> Map<K, Integer> kept(Map<K, Integer> old, Map<K, Integer> now) {
        Map<K, Integer> out = old == null ? new HashMap<K, Integer>() : old;
        out.clear();
        out.putAll(now);
        return out;
    }

    @SuppressWarnings("unchecked")
    void back(Object[] state) {
        relax.back((Object[]) state[0]);
        Object[] now = {null, relax.placeX, relax.placeZ, relax.thrustX, relax.thrustZ, relax.stillX, relax.stillZ, relax.keepX, relax.keepZ, walls[0], walls[1], walls[2], walls[3]};
        for (int i = 1; i < now.length; i++) {
            System.arraycopy(state[i], 0, now[i], 0, Array.getLength(now[i]));
        }
        sides.clear();
        sides.putAll((Map<Corner, Integer>) state[now.length]);
        speeds.clear();
        speeds.putAll((Map<Integer, Integer>) state[now.length + 1]);
        System.arraycopy(state[now.length + 2], 0, relax.leanX, 0, relax.leanX.length);
        System.arraycopy(state[now.length + 3], 0, relax.leanZ, 0, relax.leanZ.length);
        relax.lost = (Boolean) state[now.length + 4];
        System.arraycopy(state[now.length + 5], 0, trails, 0, trails.length);
    }

    void gives(double miss) {
        enough = miss;
        relax.hopeless = 2.0 * miss;
    }

    void bears(double miss) {
        relax.bears = miss;
    }

    boolean flies(RouteOrderLabel label, double[][] path, double wishX, double wishZ, List<double[]> goal, double most) {
        if (!opens(label, Integer.MAX_VALUE, goal)) {
            return false;
        }
        double miss = through(path, wishX, wishZ, fits);
        if (miss > fits) {
            guided(path);
            ways.allow(n);
            ways.choose(0, n, relax.placeX, relax.placeZ);
            lay();
            miss = slowly(wishX, wishZ, fits);
        }
        miss = firm(miss, wishX, wishZ, most);
        label.miss = miss;
        keep(label, chain.get(0).before, offset);
        return miss <= most;
    }

    private double shifts(double miss, double wishX, double wishZ, double most) {
        int[] lanes = Arrays.copyOf(ways.chosen, n + 1);
        long mark = ways.mark(n);
        double[][] path = path(0);
        ways.allow(n);
        ways.choose(0, n, relax.placeX, relax.placeZ);
        if (ways.mark(n) == mark) {
            return miss;
        }
        lay();
        double anew = firm(slowly(wishX, wishZ, most), wishX, wishZ, most);
        if (anew < miss) {
            return anew;
        }
        guided(path);
        System.arraycopy(lanes, 0, ways.chosen, 0, n + 1);
        lay();
        return firm(slowly(wishX, wishZ, most), wishX, wishZ, most);
    }

    double again(double wishX, double wishZ, double most) {
        Object[] before = relax.saved(7);
        double miss = firm(settle(wishX, wishZ, most), wishX, wishZ, most);
        if (miss <= Math.max(fits, relax.bears)) {
            return miss;
        }
        if (laned) {
            return shifts(miss, wishX, wishZ, most);
        }
        boolean lost = relax.lost;
        Object[] known = relax.saved(8);
        Object[] state = RESTORES ? state(5) : null;
        relax.open();
        sides.clear();
        Arrays.fill(trails, null);
        always();
        double anew = firm(settle(wishX, wishZ, most), wishX, wishZ, most);
        if (anew < miss || lost && relax.lost) {
            return anew;
        }
        if (state != null) {
            back(state);
            return miss;
        }
        relax.back(known);
        double again = firm(settle(wishX, wishZ, most), wishX, wishZ, most);
        if (again <= 2.0 * miss) {
            return again;
        }
        relax.back(before);
        return firm(settle(wishX, wishZ, most), wishX, wishZ, most);
    }

    double placeX(int k) {
        return relax.placeX[k];
    }

    double placeZ(int k) {
        return relax.placeZ[k];
    }

    double thrustX(int k) {
        return halted(true, k + 1) ? relax.wayX[k + 1] * rest(relax.thrustX[k], relax.thrustZ[k]) : relax.thrustX[k];
    }

    double thrustZ(int k) {
        return halted(false, k + 1) && !halted(true, k + 1) ? relax.wayZ[k + 1] * rest(relax.thrustZ[k], relax.thrustX[k]) : relax.thrustZ[k];
    }

    private static double rest(double into, double along) {
        return Math.max(Math.abs(into), Math.sqrt(Math.max(0.0, 1.0 - along * along)));
    }

    private void keep(RouteOrderLabel label, RouteOrderLabel known, int from) {
        double[] x = known.x == null ? new double[label.tick + 1] : Arrays.copyOf(known.x, label.tick + 1);
        double[] z = known.z == null ? new double[label.tick + 1] : Arrays.copyOf(known.z, label.tick + 1);
        System.arraycopy(relax.placeX, 0, x, from, n + 1);
        System.arraycopy(relax.placeZ, 0, z, from, n + 1);
        label.drag = relax.drag[n - 1];
        label.moveX = relax.drag[n - 1] * (relax.placeX[n] - relax.placeX[n - 1]);
        label.moveZ = relax.drag[n - 1] * (relax.placeZ[n] - relax.placeZ[n - 1]);
        label.z = z;
        label.x = x;
    }

    private static int landing(double[][] known) {
        int t = 1;
        while (t + 1 < known.length && known[t][3] == 0.0) {
            t++;
        }
        return t;
    }

    double apart(RouteOrderLabel to, double[][] known) {
        laid(to, 1);
        double most = 0.0;
        for (int t = 1; t <= n; t++) {
            most = Math.max(most, offset + t < known.length ? Math.abs(known[offset + t][1] - y[t]) : 1.0);
        }
        return most;
    }

    int alike(double[][] known) {
        RouteOrderLabel last = chain.get(chain.size() - 1);
        PlanReach.Leg leg = last.leg;
        PlanReach.Climb climb = leg.climb;
        for (int t = 1; t <= n; t++) {
            int at = offset + t - last.leaves();
            if (leg.next != null && at > leg.turns) {
                at -= leg.turns;
                climb = leg.next.climb;
            }
            if (offset + t <= last.before.tick || climb != null && at > climb.touch && at <= climb.release && offset + t < known.length) {
                continue;
            }
            if (offset + t >= known.length || Math.abs(known[offset + t][1] - y[t]) > ALIKE) {
                return offset + t;
            }
        }
        return Integer.MAX_VALUE;
    }

    String heights(int from) {
        StringBuilder out = new StringBuilder();
        for (int t = from; t <= n; t++) {
            out.append(String.format(Locale.ROOT, " %.4f", y[t]));
        }
        return out.toString();
    }

    String against(double[][] known) {
        StringBuilder out = new StringBuilder();
        int until = 0;
        while (until < n && offset + until + 1 < known.length && Math.abs(known[offset + until + 1][1] - y[until + 1]) <= ALIKE) {
            until++;
        }
        if (until < n) {
            out.append(String.format(Locale.ROOT, "! same until %d", offset + until));
        }
        for (int t = 1; t <= until; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double at = known[offset + t][side < 2 ? 0 : 2];
                double over = ((side & 1) == 0 ? -at : at) - relax.bound(t, side);
                double place = side < 2 ? relax.placeX[t] : relax.placeZ[t];
                double broken = ((side & 1) == 0 ? -place : place) - relax.bound(t, side);
                if (broken > INSIDE) {
                    out.append(String.format(Locale.ROOT, " | plan breaks tick %d %s %.3f by %.3f real %.3f%s", offset + t, new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -relax.bound(t, side) : relax.bound(t, side), broken, at, halted(side < 2, t) ? " wall" : ""));
                }
                if (over > INSIDE + CLEAR && !halted(side < 2, t)) {
                    out.append(String.format(Locale.ROOT, " | tick %d %s %.3f real %.3f planned %.3f", offset + t, new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -relax.bound(t, side) : relax.bound(t, side), at, side < 2 ? relax.placeX[t] : relax.placeZ[t]));
                }
            }
        }
        for (int leg = 0; leg < trails.length && out.length() > 0; leg++) {
            out.append(String.format(Locale.ROOT, " | trail %d %s:", leg, trails[leg] == null ? "unused" : ""));
            for (int k = 0; trails[leg] != null && k < trails[leg].length; k++) {
                out.append(String.format(Locale.ROOT, " %.2f,%.2f", trails[leg][k][0], trails[leg][k][1]));
            }
        }
        return out.toString();
    }

    String text() {
        StringBuilder out = new StringBuilder();
        for (int t = 0; t <= n; t++) {
            out.append(String.format(Locale.ROOT, "%n        %3d y %.3f at %.3f %.3f push %.2f", t, y[t], relax.placeX[t], relax.placeZ[t], t < n ? Far.of(relax.thrustX[t], relax.thrustZ[t]) : 0.0));
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double limit = relax.bound(t, side);
                out.append(limit < 1.0e8 ? String.format(Locale.ROOT, " %s %.3f", new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -limit : limit) : "");
            }
        }
        return out.toString();
    }

    private static double clear(double[] b, int side, double at) {
        return (side & 1) == 0 ? at - face(b, side) : face(b, side) - at;
    }

    private int taken(double[] b, int t, int axis, int side, boolean told) {
        for (int k = Math.max(1, t - 1); !told && k <= Math.min(n, t + 1); k++) {
            for (int way = axis; way < axis + 2; way++) {
                if (walls[way][k] != null && same(walls[way][k], b)) {
                    return way;
                }
            }
        }
        return side;
    }

    private int open(int tick, int side, double[] b, double x, double z) {
        int best = side;
        double least = Double.MAX_VALUE;
        for (int way = 0; way < RouteOrderDual.SIDES; way++) {
            double deep = Math.abs(face(b, way) - (way < 2 ? x : z));
            if (way != side && deep < least && !shut(tick, way, b)) {
                least = deep;
                best = way;
            }
        }
        return best;
    }

    private boolean shut(int tick, int side, double[] b) {
        double limit = (side & 1) == 0 ? -(face(b, side) + clear) : face(b, side) - clear;
        if (limit + relax.bound(tick, side ^ 1) < -SAME) {
            return true;
        }
        boolean none = stands.get(tick) != null && (lands[tick] || runs[tick]);
        for (double[] rect : none ? stands.get(tick) : Collections.<double[]>emptyList()) {
            int low = side < 2 ? 0 : 2;
            none &= (side & 1) == 0 ? rect[low + 1] - inside < -limit : rect[low] + inside > limit;
        }
        return none;
    }

    private List<double[]> near(double x, double z, int t) {
        if (scene.changing.isEmpty() || t < 1) {
            return scene.at(x, z);
        }
        double fromX = halted(true, t - 1) ? relax.halt(true, t - 1) : relax.placeX[t - 1];
        double fromZ = halted(false, t - 1) ? relax.halt(false, t - 1) : relax.placeZ[t - 1];
        return scene.at(x, z, since + offset + t, fromX, y[t - 1], fromZ);
    }

    private boolean beside(int t) {
        if (t - 1 <= done || halted(false, t - 1)) {
            return false;
        }
        double x = relax.halt(true, t);
        double z = relax.placeZ[t - 1];
        for (double[] b : near(x, z, t)) {
            if (inside(b, x, z) && b[4] < y[t] + BODY - SAME && b[5] > y[t] + SAME) {
                Integer known = real == null ? turned(b, t - 1, false) : null;
                double at = real != null && offset + t < real.length ? real[offset + t - 1][2] : z;
                int side = known != null && known >= 2 ? known : at < 0.5 * (b[2] + b[3]) ? 3 : 2;
                double limit = (side & 1) == 0 ? -(face(b, side) + clear) : face(b, side) - clear;
                if (bound(t - 1, side, limit, stands.get(t - 1) == null || !lands[t - 1] && !runs[t - 1])) {
                    walls[side][t - 1] = b;
                    worst = Math.max(worst, -clear(b, side, z));
                    return true;
                }
            }
        }
        return false;
    }

    private boolean along(int t) {
        double x = relax.placeX[t];
        double z = relax.halt(false, t);
        for (double[] b : near(x, z, t)) {
            if (inside(b, x, z) && b[4] < y[t] + BODY - SAME && b[5] > y[t] + SAME) {
                Integer known = real == null ? turned(b, t, false) : null;
                double at = real != null && offset + t < real.length ? real[offset + t][0] : relax.placeX[t - 1];
                int side = known != null && known < 2 ? known : at < 0.5 * (b[0] + b[1]) ? 1 : 0;
                double limit = (side & 1) == 0 ? -(face(b, side) + clear) : face(b, side) - clear;
                if (bound(t, side, limit)) {
                    walls[side][t] = b;
                    worst = Math.max(worst, -clear(b, side, x));
                    return true;
                }
            }
        }
        return false;
    }

    private boolean crossed(int t) {
        if (NEARER && crosses && t < n && (halted(true, t) || halted(false, t))) {
            return halted(true, t) ? beside(t) : along(t);
        }
        if (!crosses || halted(true, t) || halted(false, t)) {
            return false;
        }
        double x = relax.placeX[t];
        double z = relax.placeZ[t - 1];
        double head = y[t] + BODY - SAME;
        double feet = y[t] + SAME;
        for (double[] b : near(x, z, t)) {
            if (b[4] < head && b[5] > feet && inside(b, x, z) && !(HELD && pressed(t - 1, b)) && !inside(b, x, relax.placeZ[t])) {
                boolean told = real != null && offset + t < real.length && Math.abs(real[offset + t][1] - y[t]) <= ALIKE;
                int alongX = taken(b, t, 0, (told ? real[offset + t][0] : relax.placeX[t - 1]) < 0.5 * (b[0] + b[1]) ? 1 : 0, told);
                int alongZ = taken(b, t, 2, (told ? real[offset + t - 1][2] : relax.placeZ[t]) < 0.5 * (b[2] + b[3]) ? 3 : 2, told);
                Integer knownX = turned(b, t, false);
                Integer knownZ = turned(b, t - 1, false);
                knownX = knownX == null ? following(t, b) : knownX;
                knownZ = knownZ == null ? following(t - 1, b) : knownZ;
                alongX = !told && knownX != null && knownX < 2 ? knownX : alongX;
                alongZ = !told && knownZ != null && knownZ >= 2 ? knownZ : alongZ;
                double deepX = clear(b, alongX, told ? real[offset + t][0] : x);
                double deepZ = clear(b, alongZ, told ? real[offset + t - 1][2] : z);
                boolean first = t - 1 > done && (told || knownX == null || knownZ == null || knownX < 2 == knownZ >= 2 ? deepZ > deepX : knownZ >= 2);
                Integer known = told ? null : turned(b, t, true);
                known = known != null && known >= 2 && t - 1 <= done ? null : known;
                first = known == null ? first : known >= 2;
                alongX = KEEPS && known != null && known < 2 ? known : alongX;
                alongZ = KEEPS && known != null && known >= 2 ? known : alongZ;
                Integer rounds = told || !ties || !ROUNDING ? null : rounding(t, b);
                if (rounds != null && (rounds < 2 || t - 1 > done)) {
                    known = rounds;
                    first = rounds >= 2;
                    alongX = first ? alongX : rounds;
                    alongZ = first ? rounds : alongZ;
                }
                if (FITTING && !told && shut(first ? t - 1 : t, first ? alongZ : alongX, b) && (first || t - 1 > done) && !shut(first ? t : t - 1, first ? alongX : alongZ, b)) {
                    first = !first;
                    known = null;
                }
                int side = known == null ? first ? alongZ : alongX : known;
                double limit = (side & 1) == 0 ? -(face(b, side) + clear) : face(b, side) - clear;
                if (bound(first ? t - 1 : t, side, limit, stands.get(first ? t - 1 : t) == null || !lands[first ? t - 1 : t] && !runs[first ? t - 1 : t])) {
                    walls[side][first ? t - 1 : t] = b;
                    worst = Math.max(worst, -clear(b, side, first ? z : x));
                    return true;
                }
            }
        }
        return false;
    }

    private boolean rows() {
        boolean more = false;
        worst = 0.0;
        more |= CLAMPS_NOW && done > 0 && done < n && holds[done] && hangs(done) && slowed(done);
        for (int t = done + 1; t <= n; t++) {
            double x = relax.placeX[t];
            double z = relax.placeZ[t];
            double[] rect = stands.get(t) == null ? null : nearest(stands.get(t), x, z);
            rect = rect == null ? null : home(t, rect);
            if (rect != null) {
                boolean added = x < rect[0] && bound(t, 0, -rect[0] - inside);
                added |= x > rect[1] && bound(t, 1, rect[1] - inside);
                added |= z < rect[2] && bound(t, 2, -rect[2] - inside);
                added |= z > rect[3] && bound(t, 3, rect[3] - inside);
                if (added) {
                    worst = Math.max(worst, off(rect, x, z));
                    more = true;
                    continue;
                }
            }
            more |= t < n && free(t);
            double from = t < n ? low[t] : y[n];
            double to = (t < n ? high[t] : y[n]) + BODY;
            double[] rung = t < n && slips[t] ? scene.rung(x, z, y[t]) : null;
            if (rung != null) {
                more |= out(t, rung, x, z);
                continue;
            }
            more |= t < n && holds[t] && hangs(t) && slowed(t);
            double off = t < n && holds[t] && !bars[t] && hangs(t) ? -0.5 * inside : SAME;
            double head = to - SAME;
            double feet = from + SAME;
            for (double[] b : halted(true, t) || halted(false, t) ? Collections.<double[]>emptyList() : near(x, z, t)) {
                if (b[4] < head && b[5] > feet && inside(b, x, z, off)) {
                    more |= out(t, b, x, z);
                    break;
                }
            }
            more |= crossed(t);
        }
        return more;
    }

    private boolean slowed(int t) {
        boolean added = slowed(true, t, relax.placeX);
        return slowed(false, t, relax.placeZ) || added;
    }

    private boolean slowed(boolean alongX, int t, double[] place) {
        double move = place[t + 1] - (halted(alongX, t) ? relax.halt(alongX, t) : place[t]);
        double most = PlanReach.SLIDE + inside;
        int way = RouteOrderDual.STEP + (alongX ? 0 : 2);
        boolean brakes = !clamps.containsKey(2 * t + (alongX ? 1 : 0)) && relax.kept(alongX, t) == 0.0 && relax.price(t, way) + relax.price(t, way + 1) > 0.0;
        double comes = comes(alongX, t, place);
        double kept = Math.signum(relax.kept(alongX, t));
        if (LEAST && kept != 0.0 && (comes * kept < PlanReach.SLIDE || move * kept < PlanReach.SLIDE - SAME_SPEED)) {
            if (comes * kept - relax.push[t] >= PlanReach.SLIDE) {
                return bound(t, way + (kept > 0.0 ? 0 : 1), -PlanReach.SLIDE);
            }
            clamps.put(2 * t + (alongX ? 1 : 0), MOST_CLAMPS);
            relax.still(alongX, t, false);
            glides();
            return true;
        }
        if (Math.abs(move) <= most && !brakes) {
            return false;
        }
        int side = way + (move > 0.0 ? 1 : 0);
        int key = 2 * t + (alongX ? 1 : 0);
        if (CLAMPS && relax.kept(alongX, t) == 0.0 && comes * Math.signum(move) + (LEAST ? 0.0 : relax.push[t]) >= PlanReach.SLIDE && clamps.getOrDefault(key, 0) < MOST_CLAMPS && !speeds.containsKey(key)) {
            clamps.merge(key, 1, Integer::sum);
            relax.keep(alongX, t, Math.signum(move) * PlanReach.SLIDE);
            glides();
            relax.row(t, side, PlanReach.SLIDE);
            return true;
        }
        return Math.abs(move) > most && bound(t, side, PlanReach.SLIDE);
    }

    private boolean hangs(int t) {
        return bars[t] || scene.rung(relax.placeX[t], relax.placeZ[t], y[t]) != null;
    }

    private double comes(boolean alongX, int t, double[] place) {
        if (t == glideAt || halted(alongX, t)) {
            return t == glideAt ? alongX ? startMoveX : startMoveZ : 0.0;
        }
        return relax.drag[t - 1] * (place[t] - (halted(alongX, t - 1) ? relax.halt(alongX, t - 1) : place[t - 1]));
    }

    private boolean free(int t) {
        boolean more = false;
        for (int axis = 0; axis < 2; axis++) {
            boolean alongX = axis == 0;
            double kept = relax.kept(alongX, t);
            if (kept != 0.0 && (!hangs(t) || comes(alongX, t, alongX ? relax.placeX : relax.placeZ) * Math.signum(kept) + relax.push[t] < PlanReach.SLIDE - inside)) {
                relax.still(alongX, t, false);
                relax.clear(t, RouteOrderDual.STEP + (alongX ? 0 : 2) + (kept > 0.0 ? 0 : 1));
                glides();
                more = true;
            }
        }
        return more;
    }

    private static double moving(double speed) {
        return Math.abs(speed) < STILL ? 0.0 : speed;
    }

    private boolean bound(int tick, int side, double limit) {
        return bound(tick, side, limit, stands.get(tick) == null || !lands[tick] && !runs[tick]);
    }

    private boolean bound(int tick, int side, double limit, boolean narrow) {
        double room = limit + relax.bound(tick, side ^ 1);
        limit = narrow && side < RouteOrderDual.STEP && room < 0.0 && room > -NARROW ? -relax.bound(tick, side ^ 1) : limit;
        if (relax.bound(tick, side) <= limit + SAME) {
            return false;
        }
        relax.row(tick, side, limit);
        return true;
    }

    private static double off(double[] r, double x, double z) {
        double alongX = Math.max(0.0, Math.max(r[0] - x, x - r[1]));
        double alongZ = Math.max(0.0, Math.max(r[2] - z, z - r[3]));
        return Math.sqrt(alongX * alongX + alongZ * alongZ);
    }

    private double[] home(int t, double[] nearest) {
        double[] known = homes.get(t);
        if (real != null && offset + t < real.length && Math.abs(real[offset + t][1] - y[t]) <= ALIKE) {
            known = home(stands.get(t), real[offset + t][0], real[offset + t][2]);
        }
        if (known == null && real == null && follows != null && offset + t < follows.length && follows[offset + t] != null) {
            known = home(stands.get(t), follows[offset + t][0], follows[offset + t][1]);
            double[] before = shuns && known == null && lands[t] && offset + t > 0 ? follows[offset + t - 1] : null;
            known = before == null ? known : home(stands.get(t), before[0], before[1]);
        }
        return known == null || REACHES && !holds(stands.get(t), known) ? nearest : known;
    }

    private static double[] home(List<double[]> rects, double x, double z) {
        double[] best = null;
        double most = -NARROW;
        for (double[] r : rects) {
            double room = Math.min(Math.min(x - r[0], r[1] - x), Math.min(z - r[2], r[3] - z));
            if (room > most) {
                most = room;
                best = r;
            }
        }
        return best;
    }

    private static double[] nearest(List<double[]> rects, double x, double z) {
        double[] best = null;
        double least = Double.MAX_VALUE;
        for (double[] r : rects) {
            if (x >= r[0] && x <= r[1] && z >= r[2] && z <= r[3]) {
                return null;
            }
            double off = off(r, x, z);
            if (off < least) {
                least = off;
                best = r;
            }
        }
        return best;
    }

    RouteOrderLabel touching(RouteOrderLabel label, double[][] known, List<double[]> goal, double most, long until) {
        if (once(label, Integer.MAX_VALUE, 0.0, 0.0, goal, most)) {
            return label;
        }
        Map<Object, RouteOrderLabel> touches = touches(label.chain(), known);
        RouteOrderLabel all = touched(label, touches);
        if (touches.isEmpty() || solve(all, Integer.MAX_VALUE, 0.0, 0.0, goal, most)) {
            return touches.isEmpty() ? null : all;
        }
        double miss = label.miss;
        Map<Object, RouteOrderLabel> taken = new LinkedHashMap<Object, RouteOrderLabel>();
        List<Object> late = new ArrayList<Object>(touches.keySet());
        for (int i = late.size() - 1; i >= 0 && late.size() - i <= MOST_TOUCHES && System.nanoTime() < until; i--) {
            taken.put(late.get(i), touches.get(late.get(i)));
            RouteOrderLabel now = touched(label, taken);
            if (solve(now, Integer.MAX_VALUE, 0.0, 0.0, goal, most)) {
                return now;
            }
            if (now.miss < LESS * miss) {
                miss = now.miss;
            } else {
                taken.remove(late.get(i));
            }
        }
        return null;
    }

    private boolean passes(double[][] known, int t, int side) {
        int axis = side < 2 ? 0 : 2;
        double moved = known[t][axis] - known[t - 1][axis];
        if (moved * ((side & 1) == 0 ? -1.0 : 1.0) < 0.0) {
            return true;
        }
        double next = t + 1 < known.length ? known[t + 1][axis] - known[t][axis] : 0.0;
        double push = relax.push[t - offset] + SAME_SPEED;
        return Math.abs(next) > push && Math.abs(next - relax.drag[t - offset - 1] * moved) <= push;
    }

    private double[] against(double[][] known, int t, int side) {
        double into = (side & 1) == 0 ? -DEEP : DEEP;
        double x = side < 2 ? known[t][0] + into : known[t][0];
        double z = side < 2 ? known[t - 1][2] : known[t][2] + into;
        for (double[] b : scene.at(x, z, t, known[t - 1][0], known[t - 1][1], known[t - 1][2])) {
            if (inside(b, x, z) && b[4] < known[t][1] + BODY - SAME && b[5] > known[t][1] + SAME && Math.abs(known[t][side < 2 ? 0 : 2] - face(b, side)) < TOUCHES) {
                return b;
            }
        }
        return null;
    }

    private Map<Object, RouteOrderLabel> touches(List<RouteOrderLabel> hops, double[][] known) {
        Map<Object, RouteOrderLabel> out = new LinkedHashMap<Object, RouteOrderLabel>();
        for (RouteOrderLabel to : hops) {
            for (int t = Math.max(2, to.before.tick); t <= to.tick && t < known.length; t++) {
                for (int axis = 0; axis < 2 && t < to.tick; axis++) {
                    boolean free = !halted(axis == 1, t - offset) && !halted(axis == 1, t - offset - 1);
                    double came = free ? Math.abs(relax.drag[t - offset - 1] * (known[t][2 - 2 * axis] - known[t - 1][2 - 2 * axis])) : 0.0;
                    if (came > TOUCHES && came < STILL) {
                        out.put(new int[]{t - to.leaves(), axis}, to);
                    }
                }
                for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                    if (passes(known, t, side)) {
                        continue;
                    }
                    double[] b = walls[side][t - offset];
                    if (b != null && !halted(side < 2, t - offset) && Math.abs(known[t][side < 2 ? 0 : 2] - face(b, side)) < TOUCHES) {
                        out.put(new RouteOrderLabel.Bump(t - to.leaves(), side, face(b, side)), to);
                    } else if (b == null && !halted(side < 2, t - offset)) {
                        double[] wall = against(known, t, side);
                        if (wall != null) {
                            out.put(new RouteOrderLabel.Bump(t - to.leaves(), side, face(wall, side)), to);
                        }
                    }
                }
            }
        }
        return out;
    }

    private static RouteOrderLabel touched(RouteOrderLabel label, Map<Object, RouteOrderLabel> touches) {
        RouteOrderLabel at = label.chain().get(0).before;
        for (RouteOrderLabel to : label.chain()) {
            RouteOrderLabel next = new RouteOrderLabel(at, to.surface, to.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
            next.bumps = new ArrayList<RouteOrderLabel.Bump>(to.bumps);
            next.stops = new ArrayList<int[]>(to.stops);
            next.node = to.node;
            next.left = to.left;
            for (Map.Entry<Object, RouteOrderLabel> touch : touches.entrySet()) {
                if (touch.getValue() == to && touch.getKey() instanceof int[]) {
                    next.stops.add((int[]) touch.getKey());
                } else if (touch.getValue() == to) {
                    next.bumps.add((RouteOrderLabel.Bump) touch.getKey());
                }
            }
            at = next;
        }
        return at;
    }

    static double face(double[] b, int side) {
        return side == 0 ? b[1] : side == 1 ? b[0] : side == 2 ? b[3] : b[2];
    }

    double[][] led(RouteOrderLabel label) {
        if (n < 1 || label.before.x == null) {
            return null;
        }
        int leg = chain.size() - 1;
        int from = label.before.tick - offset;
        int until = label.tick - offset;
        boolean was = shortly;
        shortly = true;
        double[] start = {label.before.x[label.before.tick], label.before.z[label.before.tick]};
        double[][] found = trail(chain.get(leg), from, until, start, start);
        shortly = was;
        if (found == null) {
            return null;
        }
        double[][] out = new double[label.tick + 1][];
        for (int t = label.before.tick + 1; t <= label.tick; t++) {
            out[t] = found[t - label.before.tick];
        }
        return out;
    }

    int since;
    double swept;

    private static final int SWEEP_TICKS = Integer.getInteger("pkc.atlas.sweepTicks", 28);

    double[][] swept(RouteOrderLabel label, double wishX, double wishZ) {
        swept = Double.POSITIVE_INFINITY;
        if (n < 1 || label.before.x == null) {
            return null;
        }
        RouteOrderLabel at = label.before;
        while (label.tick - at.tick < SWEEP_TICKS && at.before != null && at.before.x != null && at.before.tick >= offset) {
            at = at.before;
        }
        return new RouteAtlasSweep(this, at.tick - offset, label.tick - offset).run(at.x[at.tick], at.z[at.tick], at.moveX, at.moveZ, wishX, wishZ, offset, label.tick);
    }

    String costs(RouteOrderLabel label, double[][] real) {
        return new RouteAtlasSweep(this, 0, label.tick - offset).costs(real, offset);
    }

    String near(int tick, double x, double z) {
        int t = tick - offset;
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, " y %.2f body %.2f %.2f%s", y[t], low(t), high(t), runs[t] ? " runs" : lands[t] ? " lands" : ""));
        for (double[] r : stands.get(t) == null ? Collections.<double[]>emptyList() : stands.get(t)) {
            out.append(gap(r, new double[]{x, x, z, z}) < 1.0 ? String.format(Locale.ROOT, " on[%.2f %.2f %.2f %.2f]", r[0], r[1], r[2], r[3]) : "");
        }
        for (double[] b : scene.at(x, z)) {
            out.append(b[4] < high(t) - SAME && b[5] > low(t) + SAME ? String.format(Locale.ROOT, " %s[%.2f %.2f %.2f %.2f, %.1f %.1f]", inside(b, x, z) ? "IN" : "", b[0], b[1], b[2], b[3], b[4], b[5]) : "");
        }
        return out.toString();
    }

    double push(int t) {
        return relax.push[t];
    }

    double drag(int t) {
        return relax.drag[t];
    }

    double halt(boolean alongX, int t) {
        return relax.halt(alongX, t);
    }

    boolean slows(int t) {
        return holds[t] || grips[t] >= 0;
    }

    List<double[]> stands(int t) {
        return stands.get(t);
    }

    double low(int t) {
        return t < n ? low[t] : y[n];
    }

    double high(int t) {
        return (t < n ? high[t] : y[n]) + BODY;
    }

    List<double[]> blocks(double x, double z) {
        return scene.at(x, z);
    }

    private double[][] trail(int leg) {
        RouteOrderLabel to = chain.get(leg);
        if (trails[leg] == null) {
            trails[leg] = new double[0][];
            int from = to.before.tick - offset;
            int until = to.tick - offset;
            double[] start = {relax.placeX[from], relax.placeZ[from]};
            double[] end = {relax.placeX[until], relax.placeZ[until]};
            double[][] found = trail(to, from, until, start, end);
            trails[leg] = found == null ? trails[leg] : found;
        }
        return trails[leg];
    }

    private double[][] trail(RouteOrderLabel to, int from, int until, double[] start, double[] end) {
        List<PlanCells> made = new ArrayList<PlanCells>();
        try {
            return trail(to, from, until, start, end, made);
        } finally {
            for (PlanCells cells : made) {
                reach.back(cells);
            }
        }
    }

    private static PlanCells made(List<PlanCells> made, PlanCells next, PlanCells from) {
        if (next != null && next != from) {
            made.add(next);
        }
        return next;
    }

    private double[][] trail(RouteOrderLabel to, int from, int until, double[] start, double[] end, List<PlanCells> made) {
        PlanCells[] layers = new PlanCells[until - from + 1];
        PlanCells cells = to.before.cells;
        for (int k = from; k < until && cells != null; k++) {
            if (k < from + to.run) {
                cells = made(made, reach.within(cells, map.support[to.before.surface]), cells);
            }
            if (grips[k] >= 0) {
                PlanCells held = cells == null ? null : made(made, reach.within(cells, map.strips[grips[k]]), cells);
                cells = held == null && shuns && cells != null && k > from && grips[k - 1] >= 0 ? map.strip(grips[k], y[k]) : held;
            }
            for (int i = 0; slips[k] && i < map.ladders.length; i++) {
                cells = cells == null || map.ladders[i].wet() || !map.ladders[i].spans(y[k]) ? cells : made(made, reach.off(cells, map.columns[i]), cells);
            }
            if (k == until - 1 && !to.hangs && to.leg.floor < 0 && to.leg.exit != WindowContact.Exit.STEP) {
                cells = cells == null ? null : made(made, reach.within(cells, map.support[to.surface]), cells);
            }
            PlanCells open = cells == null ? null : made(made, reach.within(cells, map.free(low[k], high[k] + BODY)), cells);
            layers[k - from] = open;
            if (open == null) {
                return null;
            }
            double distance = (grips[k] >= 0 ? 0.0 : cells.speed) + relax.push[k];
            cells = made(made, reach.travelled(open, distance, distance * relax.drag[k], y[k + 1], y[k + 1], y[k + 1] + BODY), open);
        }
        layers[until - from] = cells;
        if (cells == null) {
            return null;
        }
        double[] via = to.via;
        int bend = via == null ? 0 : bend(layers, via, start, end);
        double[][] out = new double[until - from + 1][];
        end = shortly ? map.nearest(cells, null, start[0], start[1]) : end;
        double[] at = end;
        for (int k = until - from; k >= 0; k--) {
            double part = 1.0 / (k + 1);
            double aimX = k == until - from ? end[0] : at[0] + part * (start[0] - at[0]);
            double aimZ = k == until - from ? end[1] : at[1] + part * (start[1] - at[1]);
            if (via != null && k >= bend && k < until - from) {
                double much = 1.0 / (k - bend + 1);
                aimX = at[0] + much * (via[0] - at[0]);
                aimZ = at[1] + much * (via[1] - at[1]);
            }
            PlanCells around = k == until - from ? null : reach.moved(map.only(at[0], at[1]), STRIDE, 0.0, 0.0);
            PlanCells near = around == null ? null : reach.within(around, layers[k]);
            at = map.nearest(near == null ? layers[k] : near, null, aimX, aimZ);
            if (at == null) {
                return null;
            }
            out[k] = at;
            if (near != around && near != null) {
                reach.back(near);
            }
            if (around != null) {
                reach.back(around);
            }
        }
        double[] cell = new double[3];
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            for (int k = 0; k < (shortly ? out.length : out.length - 1); k++) {
                double[] last = k == 0 ? start : out[k - 1];
                double[] next = k + 1 == out.length ? last : out[k + 1];
                double x = k == 0 ? start[0] : 0.5 * (last[0] + next[0]);
                double z = k == 0 ? start[1] : 0.5 * (last[1] + next[1]);
                map.nearest(layers[k], null, x, z, cell);
                boolean close = Math.abs(cell[0] - x) < CELL && Math.abs(cell[1] - z) < CELL;
                out[k][0] = close ? x : cell[0];
                out[k][1] = close ? z : cell[1];
            }
        }
        return out;
    }

    private int bend(PlanCells[] layers, double[] via, double[] start, double[] end) {
        double before = Far.of(via[0] - start[0], via[1] - start[1]);
        double after = Far.of(via[0] - end[0], via[1] - end[1]);
        int wished = (int) Math.round((layers.length - 1) * before / Math.max(1.0e-9, before + after));
        double[] cell = new double[3];
        int best = wished;
        double least = Double.POSITIVE_INFINITY;
        for (int k = 1; k + 1 < layers.length; k++) {
            map.nearest(layers[k], null, via[0], via[1], cell);
            double off = Far.of(cell[0] - via[0], cell[1] - via[1]) + 0.02 * Math.abs(k - wished);
            best = off < least ? k : best;
            least = Math.min(least, off);
        }
        return best;
    }

    List<double[]> vias() {
        Map<List<Double>, double[]> out = new LinkedHashMap<List<Double>, double[]>();
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES && hop[t] == chain.size(); side++) {
                double[] b = walls[side][t];
                for (int corner = 0; corner < 4 && b != null; corner++) {
                    double x = (corner & 1) == 0 ? b[0] - VIA : b[1] + VIA;
                    double z = (corner & 2) == 0 ? b[2] - VIA : b[3] + VIA;
                    out.put(Arrays.asList(x, z), new double[]{x, z});
                }
            }
        }
        return new ArrayList<double[]>(out.values());
    }

    private static final double VIA = 0.1;

    String around(double[] via, Set<List<Double>> blocks) {
        int leg = chain.size() - 1;
        RouteOrderLabel to = chain.get(leg);
        to.via = via;
        double[][] known = trails[leg];
        trails[leg] = null;
        double[][] now = trail(leg);
        trails[leg] = known;
        StringBuilder out = new StringBuilder();
        for (List<Double> one : blocks) {
            out.append(Arrays.toString(around(now, new double[]{one.get(0), one.get(1), one.get(2), one.get(3)}))).append(' ');
        }
        return now.length == 0 ? null : out.toString();
    }

    Set<List<Double>> hits() {
        Set<List<Double>> out = new java.util.LinkedHashSet<List<Double>>();
        for (int t = 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES && hop[t] == chain.size(); side++) {
                double[] b = walls[side][t];
                if (b != null) {
                    out.add(Arrays.asList(b[0], b[1], b[2], b[3]));
                }
            }
        }
        return out;
    }

    private int along(int tick, double[] b, boolean anew) {
        int leg = hop[Math.min(tick, n - 1)] - 1;
        int[] order = around(trail(leg), b);
        if (order.length == 0) {
            return -1;
        }
        int first = tick;
        int last = tick;
        while (first > 1 && hop[first - 1] - 1 == leg && meets(first - 1, b)) {
            first--;
        }
        while (last < n - 1 && hop[last + 1] - 1 == leg && meets(last + 1, b)) {
            last++;
        }
        double[][] cost = new double[last - first + 1][order.length];
        int[][] from = new int[last - first + 1][order.length];
        for (int t = first; t <= last; t++) {
            int known = -1;
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                known = !anew && same(walls[side][t], b) ? side : known;
            }
            for (int i = 0; i < order.length; i++) {
                double off = Math.max(0.0, ((order[i] & 1) == 0 ? 1.0 : -1.0) * (face(b, order[i]) - (order[i] < 2 ? relax.placeX[t] : relax.placeZ[t])));
                int best = t > first && i > 0 && cost[t - first - 1][i - 1] <= cost[t - first - 1][i] ? i - 1 : i;
                from[t - first][i] = best;
                cost[t - first][i] = (t > first ? cost[t - first - 1][best] : 0.0) + off * off + (known >= 0 && known != order[i] ? BURIED : 0.0) + (shuns && buried(t, b, order[i]) ? BURIED : 0.0);
            }
        }
        int at = 0;
        for (int i = 1; i < order.length; i++) {
            at = cost[last - first][i] < cost[last - first][at] ? i : at;
        }
        for (int t = last; t > tick; t--) {
            at = from[t - first][at];
        }
        return order[at];
    }

    boolean shuns;

    private boolean buried(int t, double[] b, int side) {
        double face = face(b, side) + ((side & 1) == 0 ? DEEP : -DEEP) * 0.1;
        double x = relax.placeX[t];
        double z = relax.placeZ[t];
        return scene.solid(side < 2 ? face : x, side < 2 ? z : face, t < n ? low[t] : y[n], (t < n ? high[t] : y[n]) + BODY);
    }

    private static Corner corner(double[] b, int tick) {
        return new Corner(b, tick);
    }

    private static final class Corner {
        private final int tick;
        private final double[] block;
        private final int hash;

        private Corner(double[] block, int tick) {
            this.tick = tick;
            this.block = block;
            long mixed = 31L * (31L * (31L * Double.doubleToLongBits(block[0]) + Double.doubleToLongBits(block[1])) + Double.doubleToLongBits(block[2])) + Double.doubleToLongBits(block[3]);
            this.hash = (int) ((mixed ^ mixed >>> 32) * 0x9E3779B9L >>> 7) + tick * 0x61C88647;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Corner && ((Corner) o).tick == tick && (((Corner) o).block == block || same(((Corner) o).block, block));
        }
    }

    private static boolean same(double[] a, double[] b) {
        return a != null && a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3];
    }

    private boolean meets(int t, double[] b) {
        for (double[][] wall : walls) {
            if (same(wall[t], b)) {
                return true;
            }
        }
        return b[4] < high[t] + BODY - SAME && b[5] > low[t] + SAME && inside(b, relax.placeX[t], relax.placeZ[t]);
    }

    private static int[] around(double[][] trail, double[] b) {
        int[] out = new int[trail.length];
        int count = 0;
        for (double[] q : trail) {
            int best = -1;
            double most = -SAME_SIDE;
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double clear = ((side & 1) == 0 ? 1.0 : -1.0) * ((side < 2 ? q[0] : q[1]) - face(b, side));
                if (clear > most) {
                    most = clear;
                    best = side;
                }
            }
            if (best >= 0 && (count == 0 || out[count - 1] != best)) {
                out[count++] = best;
            }
        }
        return Arrays.copyOf(out, count);
    }

    private Integer following(int tick, double[] b) {
        int t = offset + tick;
        if (follows == null || real != null || t >= follows.length || follows[t] == null) {
            return null;
        }
        Integer best = null;
        double most = -SAME_SIDE;
        for (int side = 0; side < RouteOrderDual.SIDES; side++) {
            double at = follows[t][side < 2 ? 0 : 1];
            double clear = (side & 1) == 0 ? at - face(b, side) : face(b, side) - at;
            if ((clear > most || ties && clear > most - ALIKE_CLEAR && best != null && clear > -SAME_SIDE && onward(t, b, side) > onward(t, b, best)) && !(ties && best != null && clear < most + ALIKE_CLEAR && onward(t, b, side) < onward(t, b, best)) && !(shuns && best != null && buried(tick, b, side))) {
                most = Math.max(most, clear);
                best = side;
            }
        }
        return best;
    }

    private static final boolean ROUNDING = !"false".equals(System.getProperty("pkc.order.rounding"));

    private Integer rounding(int tick, double[] b) {
        int t = offset + tick;
        if (follows == null || real != null || t < 1 || t >= follows.length || follows[t] == null || follows[t - 1] == null) {
            return null;
        }
        Integer best = null;
        double most = -SAME_SIDE;
        for (int side = 0; side < RouteOrderDual.SIDES; side++) {
            double at = side < 2 ? follows[t][0] : follows[t - 1][1];
            double clear = (side & 1) == 0 ? at - face(b, side) : face(b, side) - at;
            if (clear > most) {
                most = clear;
                best = side;
            }
        }
        return best;
    }

    private static final double ALIKE_CLEAR = Double.parseDouble(System.getProperty("pkc.order.alikeClear", "0.002"));

    private double onward(int t, double[] b, int side) {
        if (t + 1 >= follows.length || follows[t + 1] == null) {
            return 0.0;
        }
        double at = follows[t + 1][side < 2 ? 0 : 1];
        return (side & 1) == 0 ? at - face(b, side) : face(b, side) - at;
    }

    private Integer really(int tick, double[] b) {
        int t = offset + tick;
        if (t >= real.length || Math.abs(real[t][1] - y[tick]) > ALIKE) {
            return null;
        }
        Integer best = null;
        double most = Double.NEGATIVE_INFINITY;
        for (int side = 0; side < RouteOrderDual.SIDES; side++) {
            double at = real[t][side < 2 ? 0 : 2];
            double clear = (side & 1) == 0 ? at - face(b, side) : face(b, side) - at;
            if (clear > most) {
                most = clear;
                best = side;
            }
        }
        return best;
    }

    private boolean pressed(int tick, double[] b) {
        return halted(false, tick) && Math.min(Math.abs(relax.halt(false, tick) - face(b, 2)), Math.abs(relax.halt(false, tick) - face(b, 3))) < PRESSES;
    }

    private int held(int tick, double[] b) {
        for (int t = Math.max(1, tick - 1); t <= Math.min(n, tick + 1); t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                if (t != tick && halted(side < 2, t) && Math.abs(relax.halt(side < 2, t) - face(b, side)) < PRESSES) {
                    return side;
                }
            }
        }
        return -1;
    }

    private boolean out(int tick, double[] b, double x, double z) {
        Integer side = real == null ? turned(b, tick, false) : really(tick, b);
        side = side == null ? following(tick, b) : side;
        int held = real == null && HELD ? held(tick, b) : -1;
        side = held >= 0 ? (Integer) held : side == null ? (Integer) along(tick, b, false) : side;
        side = side < 0 ? sides.get(corner(b, hop[Math.min(tick, n - 1)])) : side;
        if (side == null) {
            side = side(tick, b);
            sides.put(corner(b, hop[Math.min(tick, n - 1)]), side);
        }
        if (FITTING && real == null && shut(tick, side, b)) {
            side = open(tick, side, b, x, z);
        }
        double face = face(b, side);
        double deep = side < 2 ? Math.abs(face - x) : Math.abs(face - z);
        double limit = (side & 1) == 0 ? -(face + clear) : face - clear;
        if (!bound(tick, side, limit)) {
            return false;
        }
        walls[side][tick] = b;
        worst = Math.max(worst, deep);
        return true;
    }

    private int side(int tick, double[] b) {
        double[] cost = new double[4];
        int leg = hop[Math.min(tick, n - 1)];
        for (int t = tick; t <= n && hop[Math.min(t, n - 1)] == leg; t++) {
            double from = t < n ? low[t] : y[n];
            double to = (t < n ? high[t] : y[n]) + BODY;
            double x = relax.placeX[t];
            double z = relax.placeZ[t];
            if (!inside(b, x, z) || b[4] >= to - SAME || b[5] <= from + SAME) {
                break;
            }
            for (int side = 0; side < 4; side++) {
                double face = face(b, side) + ((side & 1) == 0 ? DEEP : -DEEP) * 0.1;
                boolean buried = scene.solid(side < 2 ? face : x, side < 2 ? z : face, from, to);
                cost[side] = Math.max(cost[side], Math.abs(face - (side < 2 ? x : z)) + (buried ? BURIED : 0.0));
            }
        }
        int best = 0;
        for (int side = 1; side < 4; side++) {
            best = cost[side] < cost[best] ? side : best;
        }
        return best;
    }
}
