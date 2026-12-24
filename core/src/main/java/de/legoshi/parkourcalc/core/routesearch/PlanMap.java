package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class PlanMap implements Cloneable {

    static final int PER_BLOCK = 10;
    private static final double FIRMLY = 1.0e-6;
    private static final boolean START_KICKS = !"false".equals(System.getProperty("pkc.plan.startKicks"));
    private static final PlanLift[] NO_LIFTS = new PlanLift[0];
    static final int NONE = -1;
    private static final double LADDERS_BELOW = Integer.getInteger("pkc.route.laddersBelow", 3);
    private static final double PERCH_REACH = 0.05;
    private static final int SIDE = 6;
    private static final int BELOW = 4;
    private static final double START_EDGE = 1.0e-4;
    private static final int ABOVE = 4;
    private static final int BORDER = 3;
    private static final double TALLEST = 3.0;
    private static final double SAME = 1.0e-6;
    private static final double HAIR = 1.0e-9;
    private static final double ROUNDING = 1.0e-12;
    private static final double START_REACH = 0.75;
    private static final double START_SPILL = 1.0;
    private static final double START_AREA = 0.05;
    private static final double CARRIED = 1.0;
    private static final double KICKED_SPEED = 0.26;
    private static final int ANY_TICK = -1;

    FastPlayer origin;
    final PlanEffects effects;
    PlanReach.Climb held;
    private volatile int[] kin;
    PlanTimed timed;
    private final long[][] grips;
    final FastWorld ground;
    private final BitSet[] present;
    private int since;
    PlanCells anywhere;
    private static final boolean OWN_GROUND = !"false".equals(System.getProperty("pkc.route.ownGround"));
    final PlanSurface[] surfaces;
    private final List<Map<List<double[]>, List<double[]>>> standing = new ArrayList<Map<List<double[]>, List<double[]>>>();
    PlanLift[] lifts;
    private PlanShelf shelf;
    private PlanShelf liftShelf;
    PlanLadder[] ladders;
    PlanPool[] pools;
    PlanCells[] columns;
    PlanCells[] strips;
    PlanCells[] faces;
    private AtomicReferenceArray<PlanCells> still;
    PlanCells[] support;
    PlanCells[] inner;
    final PlanCells[] solid;
    final PlanCells[][] parts;
    long[] goalCells;
    boolean[] goals;
    private final double[] ceilings;
    final int[] low;
    final int spring;
    final int springsFrom;
    final int[] high;
    double goalX;
    double goalZ;
    double lowest;
    double zero;
    double bottom;
    final PlanHop[] hops;
    int start;
    final int rows;
    final int words;
    private final int cornerX;
    private final int cornerZ;
    final double[][] blocks;
    volatile RouteOrderFlight.Tiles tiles;
    private final double[][][] levels;
    final boolean slows;
    private final double[] bottoms;
    private final double[] tops;
    private double[] floors;
    private boolean[] kept;
    private final AtomicReferenceArray<AtomicReferenceArray<long[]>> open;
    private final Map<Integer, long[]> alike = new ConcurrentHashMap<Integer, long[]>();
    private PlanFalls.Ground[] falls = new PlanFalls.Ground[1];

    static final boolean ROUGH = "true".equals(System.getProperty("pkc.plan.rough"));
    private static final double SAME_HANG = 1.0e4;
    private static final long MOTIONS = 1L << 24;
    private Map<Long, PlanHangs> hangs = new ConcurrentHashMap<Long, PlanHangs>();
    final boolean rare;
    volatile int sneaks = PlanMovesSneaks.LONGEST;
    int plain;
    private Map<PlanAcross.Hover, PlanAcross.Hover> hovers = new ConcurrentHashMap<PlanAcross.Hover, PlanAcross.Hover>();

    PlanMap(FastWorld world, FastPlayer origin, AABB goal, boolean swims) {
        this(world, null, origin, goal, swims, PlanStop.NEVER);
    }

    PlanMap(FastWorld first, PlanTimed timed, FastPlayer origin, AABB goal, boolean swims, PlanStop stop) {
        this(first, timed, origin, goal, swims, 0, stop);
    }

    PlanMap(FastWorld first, PlanTimed timed, FastPlayer origin, AABB goal, boolean swims, int wider, PlanStop stop) {
        this(first, timed, origin, goal, swims, wider, wider, false, false, stop);
    }

    PlanMap(FastWorld first, PlanTimed timed, FastPlayer origin, AABB goal, boolean swims, int wider, int deeper, boolean springs, boolean rare, PlanStop stop) {
        this(first, timed, origin, goal, swims, wider, deeper, springs, rare, Collections.<PlanSurface>emptyList(), goal, stop);
    }

    PlanMap(FastWorld first, PlanTimed timed, FastPlayer origin, AABB goal, boolean swims, int wider, int deeper, boolean springs, boolean rare, List<PlanSurface> more, AABB toward, PlanStop stop) {
        this.timed = timed;
        this.rare = rare;
        FastWorld world = timed == null ? first : timed.loose;
        this.ground = world;
        this.origin = origin;
        effects = new PlanEffects(origin);
        AABB area = PlanArea.closed(goal, origin);
        double x0 = area.min.x;
        double x1 = area.max.x;
        double y0 = area.min.y;
        double y1 = area.max.y;
        double z0 = area.min.z;
        double z1 = area.max.z;
        goalX = (x0 + x1) / 2.0;
        goalZ = (z0 + z1) / 2.0;
        low = new int[]{WindowScene.floor(Math.min(x0, origin.posX)) - SIDE - wider, WindowScene.floor(Math.min(y0, origin.posY)) - BELOW - deeper,
                WindowScene.floor(Math.min(z0, origin.posZ)) - SIDE - wider};
        high = new int[]{WindowScene.floor(Math.max(x1, origin.posX)) + SIDE + wider, WindowScene.floor(Math.max(y1, origin.posY)) + ABOVE + wider,
                WindowScene.floor(Math.max(z1, origin.posZ)) + SIDE + wider};
        int[] near = low.clone();
        spring = PlanSprings.deepest(world, low, high, Math.min(y0, origin.posY), Math.max(y1, origin.posY + PlanSprings.fallen(origin.motionY)));
        low[1] = springs ? spring : low[1];
        Map<double[], BitSet> times = new IdentityHashMap<double[], BitSet>();
        List<PlanSurface> stands = PlanSurface.collect(timed == null ? Collections.singletonList(world) : timed.versions(), world, low, high, times, stop);
        List<PlanSurface> deep = PlanSprings.below(stands, near[1]);
        stands.removeIf(s -> s.height <= near[1]);
        cornerX = low[0] - BORDER;
        cornerZ = low[2] - BORDER;
        rows = (high[2] + BORDER + 1 - cornerZ) * PER_BLOCK;
        words = ((high[0] + BORDER + 1 - cornerX) * PER_BLOCK + 63) / 64;
        blocks = blocks(world, low, high);
        levels = Arrays.stream(blocks).collect(Collectors.groupingBy(b -> (int) Math.floor(b[4]), TreeMap::new, Collectors.toList())).values().stream()
                .map(level -> level.toArray(new double[0][])).toArray(double[][][]::new);
        slows = slows(world, near, high);
        stop.check();
        stands.addAll(PlanLift.perches(stands, blocks, new double[]{origin.posX, origin.posY, origin.posZ}, new double[]{(toward.min.x + toward.max.x) / 2.0, toward.min.y, (toward.min.z + toward.max.z) / 2.0}, effects.jump, PlanMovesRests.falls(world, origin)));
        stands.addAll(more);
        if (origin.onGround && under(stands, origin, world) < 0) {
            double[] here = {origin.posX - START_AREA, origin.posX + START_AREA, origin.posZ - START_AREA, origin.posZ + START_AREA};
            stands.add(PlanSurface.perch(origin.posY, new BitSet(), Collections.singletonList(here)));
        }
        springsFrom = stands.size();
        stands.addAll(deep);
        surfaces = stands.toArray(new PlanSurface[0]);
        for (int s = 0; s < surfaces.length; s++) {
            standing.add(shared(s) ? new HashMap<List<double[]>, List<double[]>>() : null);
        }
        present = timed == null ? null : present(surfaces, times);
        lifts = PlanLift.collect(surfaces, stop);
        shelf = new PlanShelf(Arrays.stream(surfaces).mapToDouble(s -> s.height).toArray());
        liftShelf = shelved(lifts);
        floors = Arrays.stream(surfaces).mapToDouble(s -> s.height).sorted().toArray();
        bottoms = heights(4);
        tops = heights(5);
        ceilings = bottoms.clone();
        open = new AtomicReferenceArray<AtomicReferenceArray<long[]>>(bottoms.length + 1);
        for (int i = 0; i < ceilings.length; i++) {
            ceilings[i] -= WindowScene.BODY;
        }
        hold(near, swims);
        support = new PlanCells[surfaces.length];
        solid = new PlanCells[surfaces.length];
        parts = new PlanCells[surfaces.length][];
        goalCells = new long[size()];
        goals = new boolean[surfaces.length];
        fill(goalCells, new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z}, true);
        PlanLift.each(surfaces.length).forEach(i -> {
            stop.check();
            PlanSurface s = surfaces[i];
            support[i] = spot(s.rects, true);
            solid[i] = s.perch ? null : spot(s.rects, false);
            parts[i] = new PlanCells[s.parts.size()];
            for (int k = 0; k < parts[i].length; k++) {
                parts[i][k] = spot(s.parts.get(k), true);
            }
            goals[i] = s.height >= goal.min.y - SAME && s.height <= goal.max.y + SAME && near(s.rects, goal);
        });
        deepen();
        grips = grips(world, low, high);
        hops = PlanHop.collect(this, stop);
        int ground = origin.onGround ? under(stands, origin, world) : NONE;
        start = origin.onGround && ground < 0 ? surfaces.length - 1 : ground;
        held = held(origin);
    }

    private void hold(int[] near, boolean swims) {
        List<PlanLadder> holds = PlanLadder.collect(ground, near, high, rare);
        plain = rare ? PlanMovesRare.plain(holds) : holds.size();
        pools = swims ? PlanPool.collect(ground, near, high).toArray(new PlanPool[0]) : new PlanPool[0];
        for (int i = 0; i < pools.length; i++) {
            pools[i].floor(ground);
            List<PlanLadder> wet = PlanLadder.wet(pools[i], i, blocks);
            pools[i].walls = new int[wet.size()];
            for (int k = 0; k < wet.size(); k++) {
                pools[i].walls[k] = holds.size();
                holds.add(wet.get(k));
            }
            pools[i].outer = new long[size()];
            pools[i].inner = new long[size()];
            fill(pools[i].outer, pools[i].rect(), true);
            fill(pools[i].inner, pools[i].rect(), false);
            pools[i].core = new long[size()];
            fill(pools[i].core, pools[i].coreRect(), false);
        }
        ladders = holds.toArray(new PlanLadder[0]);
        columns = new PlanCells[ladders.length];
        strips = new PlanCells[ladders.length];
        still = new AtomicReferenceArray<PlanCells>(ladders.length);
        faces = new PlanCells[ladders.length];
        for (int i = 0; i < ladders.length; i++) {
            columns[i] = spot(Collections.singletonList(ladders[i].column()), true);
            strips[i] = spot(Collections.singletonList(ladders[i].strip()), true);
            faces[i] = spot(Collections.singletonList(ladders[i].wholeStrip()), true);
        }
    }

    private void deepen() {
        double floor = Arrays.stream(surfaces).mapToDouble(s -> s.height).min().orElse(Double.MAX_VALUE);
        double deepest = floor;
        for (PlanLadder ladder : ladders) {
            deepest = Math.min(deepest, ladder.low);
        }
        bottom = deepest;
        lowest = floor - Math.min(LADDERS_BELOW, Math.ceil(floor - bottom));
        zero = lowest;
    }

    PlanMap wet() {
        try {
            PlanMap out = (PlanMap) clone();
            out.base = null;
            out.hold(low, true);
            out.deepen();
            out.hangs = new ConcurrentHashMap<Long, PlanHangs>();
            out.hovers = new ConcurrentHashMap<PlanAcross.Hover, PlanAcross.Hover>();
            out.falls = new PlanFalls.Ground[1];
            out.held = out.held(origin);
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    PlanFalls.Ground ground() {
        synchronized (falls) {
            falls[0] = falls[0] == null ? new PlanFalls.Ground(this) : falls[0];
            return falls[0];
        }
    }

    private PlanReach.Climb held(FastPlayer player) {
        int ladder = !player.onGround && (WindowScene.holds(player) || START_KICKS && WindowScene.kicked(player)) ? ladderUnder(player) : NONE;
        return ladder < 0 ? null : grip(player, ladder);
    }

    List<double[]> standsOn(int surface, List<double[]> rects) {
        Map<List<double[]>, List<double[]>> known = standing.get(surface);
        if (known == null) {
            return rects;
        }
        synchronized (known) {
            return known.computeIfAbsent(rects, k -> withoutOthers(surface, k));
        }
    }

    private boolean shared(int surface) {
        boolean shared = false;
        for (int s = 0; OWN_GROUND && s < surfaces.length && !shared; s++) {
            shared = level(s, surface);
        }
        return shared;
    }

    private boolean level(int other, int surface) {
        return other != surface && !surfaces[other].perch && Math.abs(surfaces[other].height - surfaces[surface].height) < SAME;
    }

    private List<double[]> withoutOthers(int surface, List<double[]> rects) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] rect : rects) {
            boolean elsewhere = false;
            for (int s = 0; s < surfaces.length && !elsewhere; s++) {
                elsewhere = level(s, surface) && holds(surfaces[s], rect);
            }
            if (!elsewhere || holds(surfaces[surface], rect)) {
                out.add(rect);
            }
        }
        return out.isEmpty() || out.size() == rects.size() ? rects : out;
    }

    private static boolean holds(PlanSurface surface, double[] rect) {
        for (double[] own : surface.rects) {
            if (Arrays.equals(own, rect)) {
                return true;
            }
        }
        return false;
    }

    private static BitSet[] present(PlanSurface[] surfaces, Map<double[], BitSet> times) {
        BitSet[] out = new BitSet[surfaces.length];
        for (int s = 0; s < out.length; s++) {
            for (double[] rect : surfaces[s].rects) {
                BitSet at = surfaces[s].perch ? null : times.get(rect);
                if (at != null) {
                    out[s] = out[s] == null ? new BitSet() : out[s];
                    out[s].or(at);
                }
            }
        }
        return out;
    }

    private long[][] grips(FastWorld world, int[] low, int[] high) {
        long[][] out = new long[surfaces.length][];
        Map<Integer, Map<Float, long[]>> levels = new HashMap<Integer, Map<Float, long[]>>();
        Set<Integer> changing = IntStream.range(0, surfaces.length).filter(this::changes).mapToObj(s -> PlanGrip.cell(surfaces[s].height)).collect(Collectors.toSet());
        for (int s = 0; s < surfaces.length; s++) {
            Map<Float, long[]> level = levels.computeIfAbsent(PlanGrip.cell(surfaces[s].height), cell -> level(world, cell, low, high));
            out[s] = surfaces[s].perch || changing.contains(PlanGrip.cell(surfaces[s].height)) ? null : level.get(surfaces[s].slipperiness);
        }
        return out;
    }

    private Map<Float, long[]> level(FastWorld world, int cell, int[] low, int[] high) {
        Map<Float, long[]> out = new HashMap<Float, long[]>();
        if (!PlanGrip.mixed(world, cell, low, high, BORDER)) {
            return out;
        }
        for (int x = low[0] - BORDER; x <= high[0] + BORDER; x++) {
            for (int z = low[2] - BORDER; z <= high[2] + BORDER; z++) {
                fill(out.computeIfAbsent(world.at(x, cell, z).slipperiness, k -> new long[size()]), new double[]{x, x + 1.0, z, z + 1.0}, true);
            }
        }
        return out;
    }

    long[] grip(int surface) {
        return grips[surface];
    }

    boolean landsAt(int surface, int tick) {
        return present == null || since == ANY_TICK || present[surface] == null || present[surface].get(timed.version(since + tick - 1));
    }

    boolean changes(int surface) {
        return present != null && present[surface] != null && present[surface].cardinality() < timed.versions().size();
    }

    List<Integer> goalLeaves(int from, int until) {
        List<Integer> out = new ArrayList<Integer>();
        for (int tick = from; tick < until && present != null; tick++) {
            boolean leaves = false;
            for (int s = 0; s < goals.length; s++) {
                leaves |= goals[s] && landsAt(s, tick) && !landsAt(s, tick + 1);
            }
            if (leaves) {
                out.add(tick);
            }
        }
        return out;
    }

    boolean presentIn(int surface, int version) {
        return present == null || present[surface] == null || present[surface].get(version);
    }

    List<PlanSurface> tops() {
        List<PlanSurface> out = new ArrayList<PlanSurface>();
        for (int i = 0; i < springsFrom && !surfaces[i].perch; i++) {
            out.add(surfaces[i]);
        }
        return out;
    }

    PlanMap atAnyTick() {
        return since(ANY_TICK);
    }

    PlanMap at(PlanTimed times) {
        PlanMap out = from(origin, held, start);
        out.timed = times;
        return out.since(0);
    }

    PlanMap begins(int tick) {
        timed = timed == null ? null : timed.later(tick);
        return since(0);
    }

    PlanMap since(int tick) {
        since = tick;
        return this;
    }

    boolean rough() {
        return ROUGH || pools.length > 0;
    }

    PlanHangs hangs(double height, double motion) {
        return hangs.computeIfAbsent(Math.round(height * SAME_HANG) * MOTIONS + Math.round(motion * SAME_HANG), k -> new PlanHangs(height, motion));
    }

    PlanMap holding(FastPlayer player, int ladder) {
        FastPlayer hanging = player.onGround ? player.copy() : player;
        hanging.onGround = false;
        return from(hanging, grip(hanging, ladder), NONE);
    }

    PlanMap standing(FastPlayer player, int surface) {
        return from(player, null, surface);
    }

    private PlanMap from(FastPlayer player, PlanReach.Climb grip, int surface) {
        try {
            PlanMap out = (PlanMap) clone();
            out.base = SHARED_ROOMS ? base == null ? this : base : null;
            out.origin = player;
            out.held = grip;
            out.start = surface;
            out.since = ANY_TICK;
            out.anywhere = null;
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    PlanMap window(FastPlayer player, AABB goal, boolean[] stands, boolean[] holds) {
        try {
            PlanMap out = (PlanMap) clone();
            out.base = null;
            PlanCells none = new PlanCells(0, 0, 0, 0);
            out.support = support.clone();
            out.columns = columns.clone();
            out.strips = strips.clone();
            out.still = new AtomicReferenceArray<PlanCells>(ladders.length);
            out.lowest = player.posY;
            for (int i = 0; i < surfaces.length; i++) {
                out.support[i] = stands[i] ? support[i] : none;
                out.lowest = stands[i] ? Math.min(out.lowest, surfaces[i].height) : out.lowest;
            }
            for (int i = 0; i < ladders.length; i++) {
                out.columns[i] = holds[i] ? columns[i] : none;
                out.strips[i] = holds[i] ? strips[i] : none;
                out.lowest = holds[i] ? Math.min(out.lowest, ladders[i].low) : out.lowest;
            }
            out.kept = stands.clone();
            out.hovers = new ConcurrentHashMap<PlanAcross.Hover, PlanAcross.Hover>();
            out.floors = IntStream.range(0, surfaces.length).filter(i -> stands[i]).mapToDouble(i -> surfaces[i].height).sorted().toArray();
            out.lifts = Arrays.stream(lifts).filter(lift -> stands[lift.floor] && stands[lift.onto]).toArray(PlanLift[]::new);
            out.liftShelf = shelved(out.lifts);
            out.goalX = (goal.min.x + goal.max.x) / 2.0;
            out.goalZ = (goal.min.z + goal.max.z) / 2.0;
            out.goalCells = area(new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z});
            out.goals = new boolean[surfaces.length];
            for (int i = 0; i < surfaces.length; i++) {
                out.goals[i] = stands[i] && surfaces[i].height >= goal.min.y - SAME && surfaces[i].height <= goal.max.y + SAME && near(surfaces[i].rects, goal);
            }
            out.origin = player;
            out.start = player.onGround ? out.surfaceUnder(player) : NONE;
            out.held = out.held(player);
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    PlanMap along(PlanReach.Climb climb, double height) {
        FastPlayer player = origin.copy();
        player.onGround = false;
        player.posY = height;
        PlanMap out = holding(player, climb.ladder);
        out.held = new PlanReach.Climb(climb.ladder, 0, 0, 0, climb.height, PlanReach.NEVER);
        out.anywhere = strip(climb.ladder, height);
        return out;
    }

    Map<PlanAcross.Hover, PlanAcross.Hover> hovers() {
        return hovers;
    }

    double lowestBeside(int face) {
        double low = Double.MAX_VALUE;
        for (PlanLadder ladder : ladders) {
            if (!ladder.wet() && !ladder.sameColumn(ladders[face]) && PlanAcross.ticks(ladders[face], ladder) > 0) {
                low = Math.min(low, ladder.low);
            }
        }
        return low;
    }

    private PlanReach.Climb grip(FastPlayer player, int ladder) {
        int height = ladders[ladder].wet() ? PlanPool.height(player.posY) : PlanReach.rounded(player.posY, this);
        return new PlanReach.Climb(ladder, 0, 0, 0, height, PlanReach.NEVER);
    }

    int surfaceUnder(FastPlayer player) {
        int out = under(Arrays.asList(surfaces), player, ground);
        double nearest = out < 0 ? PERCH_REACH : 0.0;
        for (int i = 0; i < surfaces.length; i++) {
            double off = Math.abs(surfaces[i].height - player.posY);
            if (surfaces[i].perch && off < nearest) {
                for (double[] rect : surfaces[i].rects) {
                    if (WindowScene.distance(rect, player.posX, player.posZ) < START_REACH) {
                        out = i;
                        nearest = off;
                    }
                }
            }
        }
        return out;
    }

    PlanLadder[] sides(int ladder) {
        List<PlanLadder> out = new ArrayList<PlanLadder>();
        for (PlanLadder o : ladders) {
            if (o.sameColumn(ladders[ladder])) {
                out.add(o);
            }
        }
        return out.toArray(new PlanLadder[0]);
    }

    int kin(int contact) {
        return contact > PlanOrders.ladder(0) ? contact : PlanOrders.ladder(kin()[PlanOrders.ladderOf(contact)]);
    }

    private int[] kin() {
        int[] out = kin;
        if (out == null) {
            out = new int[ladders.length];
            for (int i = 0; i < out.length; i++) {
                while (out[i] < i && !ladders[i].kin(ladders[out[i]])) {
                    out[i]++;
                }
            }
            kin = out;
        }
        return out;
    }

    int ladderUnder(FastPlayer player) {
        for (int i = 0; i < ladders.length; i++) {
            if (ladders[i].holds(player)) {
                return i;
            }
        }
        return NONE;
    }

    int size() {
        return rows * words;
    }

    long[] area(double[] rect) {
        RunGroup.check();
        long[] out = new long[size()];
        fill(out, rect, true);
        return out;
    }

    boolean kicks() {
        for (PlanPool pool : pools) {
            if (pool.walls.length > 0) {
                return true;
            }
        }
        return false;
    }

    boolean hasGoal() {
        for (boolean g : goals) {
            if (g) {
                return true;
            }
        }
        return false;
    }

    private static boolean slows(FastWorld world, int[] low, int[] high) {
        for (int x = low[0] - BORDER; x <= high[0] + BORDER; x++) {
            for (int z = low[2] - BORDER; z <= high[2] + BORDER; z++) {
                for (int y = low[1] - 2; y <= high[1]; y++) {
                    if (world.at(x, y, z).has(BlockKind.SOUL_SAND)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static double[][] blocks(FastWorld world, int[] low, int[] high) {
        List<double[]> out = new ArrayList<double[]>();
        for (int x = low[0] - BORDER; x <= high[0] + BORDER; x++) {
            for (int z = low[2] - BORDER; z <= high[2] + BORDER; z++) {
                for (int y = low[1] - 2; y <= high[1] + BELOW; y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] r = WindowScene.grown(kind.boxes, q * 6, x, z);
                        out.add(new double[]{r[0], r[1], r[2], r[3], y + kind.boxes[q * 6 + 1], y + kind.boxes[q * 6 + 4]});
                    }
                }
            }
        }
        return out.toArray(new double[0][]);
    }

    private double[] heights(int index) {
        TreeSet<Double> found = new TreeSet<Double>();
        for (double[] b : blocks) {
            found.add(b[index]);
        }
        double[] out = new double[found.size()];
        int n = 0;
        for (double v : found) {
            out[n++] = v;
        }
        return out;
    }

    private static int under(List<PlanSurface> surfaces, FastPlayer p, FastWorld world) {
        float slip = PlanGrip.under(world, WindowScene.floor(p.posX), p.posY, WindowScene.floor(p.posZ));
        int found = NONE;
        double best = START_REACH;
        for (int i = 0; i < surfaces.size(); i++) {
            if (surfaces.get(i).perch || Math.abs(surfaces.get(i).height - p.posY) > SAME) {
                continue;
            }
            for (double[] rect : surfaces.get(i).rects) {
                double d = WindowScene.distance(rect, p.posX, p.posZ) + (surfaces.get(i).slipperiness == slip ? 0.0 : SAME);
                if (d < best) {
                    best = d;
                    found = i;
                }
            }
        }
        return found;
    }

    PlanCells spot(List<double[]> rects, boolean outer) {
        int[] all = {Integer.MAX_VALUE, -1, Integer.MAX_VALUE, -1};
        List<int[]> boxes = new ArrayList<int[]>(rects.size());
        for (double[] rect : rects) {
            int[] box = box(rect, outer);
            if (box[0] <= box[1] && box[2] <= box[3]) {
                boxes.add(box);
                all = new int[]{Math.min(all[0], box[0]), Math.max(all[1], box[1]), Math.min(all[2], box[2]), Math.max(all[3], box[3])};
            }
        }
        PlanCells out = boxes.isEmpty() ? new PlanCells(0, 0, 0, 0) : new PlanCells(all[2], all[3], all[0] >> 6, all[1] >> 6);
        for (int[] box : boxes) {
            for (int z = box[2]; z <= box[3]; z++) {
                mark(out.bits, out.row(z), box[0], box[1]);
            }
        }
        out.leads = true;
        return out;
    }

    private void fill(long[] cells, double[] rect, boolean outer) {
        int[] box = box(rect, outer);
        for (int z = box[2]; z <= box[3]; z++) {
            mark(cells, z * words, box[0], box[1]);
        }
    }

    private static void mark(long[] cells, int row, int west, int east) {
        for (int w = west >> 6; w <= east >> 6; w++) {
            cells[row + w] |= -1L << Math.max(0, west - w * 64) & -1L >>> 63 - Math.min(63, east - w * 64);
        }
    }

    private int[] box(double[] rect, boolean outer) {
        int west = outer ? floorCell(rect[0], cornerX) : ceilCell(rect[0], cornerX);
        int east = (outer ? ceilCell(rect[1], cornerX) : floorCell(rect[1], cornerX)) - 1;
        int north = outer ? floorCell(rect[2], cornerZ) : ceilCell(rect[2], cornerZ);
        int south = (outer ? ceilCell(rect[3], cornerZ) : floorCell(rect[3], cornerZ)) - 1;
        if (outer) {
            east = Math.max(west, east);
            south = Math.max(north, south);
        }
        return new int[]{Math.max(0, west), Math.min(words * 64 - 1, east), Math.max(0, north), Math.min(rows - 1, south)};
    }

    private static int floorCell(double v, int corner) {
        return (int) Math.floor((v - corner) * PER_BLOCK + SAME);
    }

    private static int ceilCell(double v, int corner) {
        return (int) Math.ceil((v - corner) * PER_BLOCK - SAME);
    }

    private static boolean near(List<double[]> rects, AABB goal) {
        for (double[] r : rects) {
            if (r[0] - CARRIED <= goal.max.x && r[1] + CARRIED >= goal.min.x && r[2] - CARRIED <= goal.max.z && r[3] + CARRIED >= goal.min.z) {
                return true;
            }
        }
        return false;
    }

    boolean keeps(int surface) {
        return kept == null || kept[surface];
    }

    private volatile PlanRoom.Stock rooms;

    private static final boolean SHARED_ROOMS = !"false".equals(System.getProperty("pkc.plan.sharedRooms"));
    private PlanMap base;

    PlanRoom.Stock rooms() {
        return base == null ? own() : base.own();
    }

    private PlanRoom.Stock own() {
        PlanRoom.Stock known = rooms;
        if (known == null || known.map != this) {
            synchronized (this) {
                known = rooms;
                if (known == null || known.map != this) {
                    known = new PlanRoom.Stock(this);
                    rooms = known;
                }
            }
        }
        return known;
    }

    int[] landings(double from, double to, boolean leaving) {
        return shelf.between(to - HAIR, from + HAIR, s -> keeps(s) && !surfaces[s].perch && !(leaving && surfaces[s].height >= from - HAIR));
    }

    PlanLift[] liftsBetween(double from, double to) {
        int[] fitting = liftShelf.between(to - HAIR, from + SAME, i -> lifts[i].fits(surfaces, from, to));
        PlanLift[] out = fitting.length == 0 ? NO_LIFTS : new PlanLift[fitting.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = lifts[fitting[i]];
        }
        return out;
    }

    private PlanShelf shelved(PlanLift[] all) {
        return new PlanShelf(Arrays.stream(all).mapToDouble(lift -> surfaces[lift.floor].height).toArray());
    }

    boolean topBetween(double above, double upTo) {
        for (int i = 0; i < surfaces.length; i++) {
            PlanSurface s = surfaces[i];
            if (keeps(i) && !s.perch && s.height > above && s.height <= upTo) {
                return true;
            }
        }
        return false;
    }

    boolean keepsHeight(double from, double to) {
        boolean out = ceilingsBetween(from + 2.0 * SAME, to).length > 0;
        for (PlanHop hop : hops) {
            out |= surfaces[hop.surface].height == from;
        }
        return out;
    }

    double[] ceilingsBetween(double from, double to) {
        int low = rank(ceilings, from - SAME);
        return Arrays.copyOfRange(ceilings, low, Math.max(low, rank(ceilings, to - SAME)));
    }

    private static int rank(double[] sorted, double v) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (sorted[middle] < v) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private long openKey(double from, double to) {
        return (long) rank(bottoms, to - SAME) << 32 | rank(tops, from + SAME + ROUNDING);
    }

    boolean opensAlike(double from, double to, double from2, double to2) {
        return openKey(from, to) == openKey(from2, to2);
    }

    boolean sameStep(double y, double other, double motion) {
        double next = y + motion;
        double after = other + motion;
        return openKey(Math.min(y, next), Math.max(y, next) + WindowScene.BODY) == openKey(Math.min(other, after), Math.max(other, after) + WindowScene.BODY)
                && openKey(next, next + WindowScene.BODY) == openKey(after, after + WindowScene.BODY)
                && (motion > 0.0 ? sameRank(ceilings, y - SAME, other - SAME) && sameRank(ceilings, next - SAME, after - SAME)
                : sameFloors(y, other) && sameFloors(next, after) && sameRank(floors, y + PlanReach.STEP, other + PlanReach.STEP));
    }

    private boolean sameFloors(double y, double other) {
        return sameRank(floors, y - SAME, other - SAME) && sameRank(floors, y - HAIR, other - HAIR) && sameRank(floors, y - PlanLift.HAIR, other - PlanLift.HAIR)
                && sameRank(floors, y + HAIR, other + HAIR) && sameRank(floors, y + SAME, other + SAME);
    }

    private static boolean sameRank(double[] sorted, double a, double b) {
        return rank(sorted, a) == rank(sorted, b) && rank(sorted, Math.nextUp(a)) == rank(sorted, Math.nextUp(b));
    }

    long[] free(double from, double to) {
        int under = rank(bottoms, to - SAME);
        AtomicReferenceArray<long[]> level = open.get(under);
        if (level == null) {
            open.compareAndSet(under, null, new AtomicReferenceArray<long[]>(tops.length + 1));
            level = open.get(under);
        }
        int over = rank(tops, from + SAME + ROUNDING);
        long[] out = level.get(over);
        if (out == null) {
            level.compareAndSet(over, null, shared(freeBetween(from + SAME, to - SAME)));
            out = level.get(over);
        }
        return out;
    }

    private long[] shared(long[] made) {
        long[] known = alike.putIfAbsent(Arrays.hashCode(made), made);
        return known != null && Arrays.equals(known, made) ? known : made;
    }

    private long[] freeBetween(double low, double high) {
        long[] out = new long[size()];
        for (double[][] level : levels) {
            double bottom = Math.floor(level[0][4]);
            for (double[] b : bottom < high && bottom + TALLEST > low ? level : new double[0][]) {
                if (b[4] < high && b[5] > low) {
                    fill(out, b, false);
                }
            }
        }
        for (int i = 0; i < out.length; i++) {
            out[i] = ~out[i];
        }
        return out;
    }

    double x(double column) {
        return cornerX + (column + 0.5) / PER_BLOCK;
    }

    double z(double row) {
        return cornerZ + (row + 0.5) / PER_BLOCK;
    }

    int column(double x, double extra) {
        return (int) Math.floor((x - cornerX) * PER_BLOCK + extra);
    }

    int row(double z, double extra) {
        return (int) Math.floor((z - cornerZ) * PER_BLOCK + extra);
    }

    PlanCells origin() {
        if (anywhere != null) {
            return anywhere.copy();
        }
        return at(origin);
    }

    boolean standsFirmly() {
        for (int i = 0; anywhere == null && timed == null && origin.onGround && i < surfaces.length; i++) {
            for (double[] r : surfaces[i].perch || Math.abs(surfaces[i].height - origin.posY) > SAME ? Collections.<double[]>emptyList() : surfaces[i].rects) {
                if (origin.posX > r[0] + FIRMLY && origin.posX < r[1] - FIRMLY && origin.posZ > r[2] + FIRMLY && origin.posZ < r[3] - FIRMLY) {
                    return true;
                }
            }
        }
        return false;
    }

    PlanCells at(FastPlayer origin) {
        int west = column(origin.posX, -START_EDGE);
        int east = column(origin.posX, START_EDGE);
        int far = row(origin.posZ, START_EDGE);
        PlanCells out = new PlanCells(row(origin.posZ, -START_EDGE), far, west >> 6, east >> 6);
        for (int z = out.low; z <= far; z++) {
            out.bits[out.row(z) + (west >> 6)] |= 1L << west;
            out.bits[out.row(z) + (east >> 6)] |= 1L << east;
        }
        out.speed = Far.of(origin.motionX, origin.motionZ);
        out.spill = START_SPILL;
        out.height = origin.posY;
        out.drift = slows ? null : PlanDrift.at(origin.posX, origin.posZ, origin.motionX, origin.motionZ);
        return out;
    }


    PlanCells strip(int ladder, double height) {
        return grasped(strips[ladder], ladder, height);
    }

    PlanCells held(int ladder, double height) {
        if (ladders[ladder].wet()) {
            return strip(ladder, height);
        }
        PlanCells known = still.get(ladder);
        if (known == null) {
            known = strip(ladder, height);
            still.set(ladder, known);
        }
        PlanCells out = new PlanCells(known);
        out.height = height;
        return out;
    }

    PlanCells face(int ladder, double height) {
        return grasped(faces[ladder], ladder, height);
    }

    private PlanCells grasped(PlanCells mask, int ladder, double height) {
        PlanCells out = mask.copy();
        out.speed = ladders[ladder].wet() ? KICKED_SPEED : PlanReach.SLIDE;
        out.spill = START_SPILL;
        out.height = height;
        return out;
    }

    PlanCells only(double x, double z) {
        int column = (int) Math.round((x - cornerX) * PER_BLOCK - 0.5);
        int row = (int) Math.round((z - cornerZ) * PER_BLOCK - 0.5);
        PlanCells out = new PlanCells(row, row, column >> 6, column >> 6);
        out.bits[0] = 1L << (column & 63);
        return out;
    }

    double[] nearest(PlanCells cells, PlanCells mask, double x, double z) {
        double[] out = new double[3];
        return nearest(cells, mask, x, z, out) ? out : null;
    }

    boolean nearest(PlanCells cells, PlanCells mask, double x, double z, double[] out) {
        double column = (x - cornerX) * PER_BLOCK - 0.5;
        double row = (z - cornerZ) * PER_BLOCK - 0.5;
        int middle = Math.max(cells.low, Math.min(cells.high, (int) Math.round(row)));
        double best = Double.MAX_VALUE;
        int bestColumn = NONE;
        int bestRow = NONE;
        for (int away = 0; away <= cells.high - cells.low; away++) {
            boolean open = false;
            for (int side = away == 0 ? 1 : -1; side <= 1; side += 2) {
                int r = middle + side * away;
                if (r < cells.low || r > cells.high || (r - row) * (r - row) >= best) {
                    continue;
                }
                open = true;
                int c = nearestColumn(cells, mask, r, column);
                double d = (r - row) * (r - row) + (c - column) * (c - column);
                if (c >= 0 && d < best) {
                    best = d;
                    bestColumn = c;
                    bestRow = r;
                }
            }
            if (!open && away > 0 && bestRow >= 0) {
                break;
            }
        }
        if (bestRow < 0) {
            return false;
        }
        out[0] = cornerX + (bestColumn + 0.5) / PER_BLOCK;
        out[1] = cornerZ + (bestRow + 0.5) / PER_BLOCK;
        out[2] = cells.height;
        return true;
    }

    private int nearestColumn(PlanCells cells, PlanCells mask, int z, double column) {
        int from = Math.max(cells.west * 64, Math.min(cells.east * 64 + 63, (int) Math.round(column)));
        int left = NONE;
        int right = NONE;
        for (int w = from >> 6; w >= cells.west && left < 0; w--) {
            long v = word(cells, mask, z, w);
            if (w == from >> 6) {
                v &= -1L >>> (63 - (from & 63));
            }
            left = v == 0L ? NONE : (w << 6) + 63 - Long.numberOfLeadingZeros(v);
        }
        for (int w = from >> 6; w <= cells.east && right < 0; w++) {
            long v = word(cells, mask, z, w);
            if (w == from >> 6) {
                v &= -1L << (from & 63);
            }
            right = v == 0L ? NONE : (w << 6) + Long.numberOfTrailingZeros(v);
        }
        if (left < 0 || right < 0) {
            return Math.max(left, right);
        }
        return Math.abs(left - column) <= Math.abs(right - column) ? left : right;
    }

    private long word(PlanCells cells, PlanCells mask, int z, int w) {
        return cells.bits[cells.row(z) + w] & (mask == null ? -1L : mask.at(z, w));
    }

    PlanMap rimmed() {
        try {
            PlanMap out = (PlanMap) clone();
            out.base = null;
            out.inner = support;
            out.support = new PlanCells[surfaces.length];
            out.anywhere = null;
            for (int i = 0; i < surfaces.length; i++) {
                out.support[i] = spot(surfaces[i].rects.stream().map(PlanRim::around).collect(Collectors.toList()), true);
            }
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean outside(PlanMap inner, int surface, PlanCells cells) {
        double height = surfaces[surface].height;
        if (height < inner.low[1] || height > inner.high[1] + 1.0) {
            return cells.count() > 0;
        }
        int west = (inner.low[0] - cornerX) * PER_BLOCK;
        int east = (inner.high[0] + 1 - cornerX) * PER_BLOCK;
        int north = (inner.low[2] - cornerZ) * PER_BLOCK;
        int south = (inner.high[2] + 1 - cornerZ) * PER_BLOCK;
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = cells.west; w <= cells.east; w++) {
                for (long left = cells.bits[cells.row(z) + w]; left != 0L; left &= left - 1L) {
                    int x = w * Long.SIZE + Long.numberOfTrailingZeros(left);
                    if (z < north || z >= south || x < west || x >= east) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
