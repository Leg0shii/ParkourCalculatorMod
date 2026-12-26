package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class HopGuide {

    static final int NEVER = 1000;
    private static final int LONGEST = 100;
    private static final double LEVEL = 1.0e-3;
    private static final double BOUNCE = 0.05;
    private static final int DETOUR = 2;
    private static final double OUT = 0.2;
    private static final double BUMPED = 2.0;
    private static final int[] NOWHERE = {};
    private static final double RUN = 0.36;
    private static final double WALK = 0.3;
    private static final double RISE = (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    static final double[] LEAD = new double[LONGEST];
    static final double[] PUSH = new double[LONGEST];
    private static final double[] GLIDE = new double[LONGEST];
    private static final double[] SWIM = new double[LONGEST];
    private static final double[] DRIFT = new double[LONGEST];
    private static final int[] CLIMBS = new int[LONGEST];
    private static final double[] LEAPS = new double[41];
    private static final double WIDE = 2.0;
    private static final double INCH = 0.05;
    private static final double BLIP = 0.55;
    private static final int BLIPS = 8;
    private static final double WALL = 0.5;
    private static final double SUNK = 0.8;
    private static final double SURGE = 0.3;
    private static final double SLOPE = 0.6 * MovementRules.AIR_DRAG;
    private static final double OVER = 1.25;
    static final int PARTS = 4;
    private static final int MISSED = 6;
    private static final int HEIGHTS = 4;
    private static final int SLIDES = 3;
    private static final int DEEPER = 4;
    private static final int SLACK = 6;
    private static final int MOST_WORK = 100000;
    private static final double PART = 1.0 / PARTS;
    private static final double[] SINK = new double[LONGEST];

    static {
        double air = MovementRules.SPRINT_AIR_PUSH;
        for (int k = 1; k < LONGEST; k++) {
            LEAD[k] = 1.0 + LEAD[k - 1] * MovementRules.AIR_DRAG;
            PUSH[k] = PUSH[k - 1] + air * LEAD[k];
            GLIDE[k] = 1.0 + GLIDE[k - 1] * MovementRules.WATER_DRAG;
            SWIM[k] = SWIM[k - 1] + MovementRules.AIR_PUSH * GLIDE[k];
            DRIFT[k] = DRIFT[k - 1] + HopWater.SWIM * GLIDE[k];
        }
        Arrays.fill(CLIMBS, NEVER);
        double leap = HopWater.KICK + HopWater.LIFT;
        double up = HopWater.KICK;
        for (int k = 1; k < LEAPS.length; k++) {
            LEAPS[k] = LEAPS[k - 1] + leap;
            leap = up;
            up = (up - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        for (int k = LEAPS.length - 2; k >= 0; k--) {
            LEAPS[k] = Math.max(LEAPS[k], LEAPS[k + 1]);
        }
        CLIMBS[0] = 0;
        for (double kick = 0.01; kick <= HopWater.KICK; kick += 0.01) {
            double y = 0.0;
            int ticks = 1;
            for (double v = kick; v > 0.0; v = (v - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) {
                y += v;
                ticks++;
            }
            for (int i = 1; i * INCH < y + INCH; i++) {
                CLIMBS[i] = Math.min(CLIMBS[i], ticks);
            }
        }
        for (int i = 1; i < LONGEST; i++) {
            CLIMBS[i] = Math.min(CLIMBS[i], i > (int) (HopWater.KICK / INCH) ? 1 + CLIMBS[i - (int) Math.round(HopWater.KICK / INCH)] : NEVER);
        }
        double vy = RISE;
        for (int k = 1; k < LONGEST; k++) {
            SINK[k] = SINK[k - 1] + vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
    }

    private static final class Spot {
        private final double low;
        private final double high;
        private final double[][] rects;
        private final double[] hull;
        private final boolean climbs;
        private final boolean slime;
        private final boolean wide;
        private double lands;
        private boolean swims;
        private boolean flows;
        private int left = NEVER;
        private int slow = NEVER;
        private int up = NEVER;
        private int down = NEVER;
        private int above = NEVER;
        private int below = NEVER;
        private int first;
        private int last;
        private final double[] walls = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        private final double[] stops;
        private int[] next;
        private List<Roof> roofs = Collections.emptyList();
        private double[] dip;
        private Object place;
        private double[][] shores = {};
        private double[][] exits;

        private Spot(Spot known) {
            this(known.low, known.high, known.rects, known.climbs, known.slime);
            this.lands = known.lands;
            this.swims = known.swims;
            this.flows = known.flows;
            this.first = known.first;
            this.last = known.last;
            this.roofs = known.roofs;
            this.dip = known.dip;
            this.place = known.place;
            this.shores = known.shores;
            this.exits = known.exits;
            System.arraycopy(known.walls, 0, walls, 0, walls.length);
            System.arraycopy(known.stops, 0, stops, 0, stops.length);
        }

        private Spot(double low, double high, double[][] rects, boolean climbs, boolean slime) {
            this.low = low;
            this.high = high;
            this.rects = rects;
            this.hull = HopRects.hull(rects);
            this.stops = hull.clone();
            this.climbs = climbs;
            this.slime = slime;
            this.wide = !climbs && Math.max(hull[1] - hull[0], hull[3] - hull[2]) > WIDE;
        }
    }

    private static final class Floor {
        private final int[][] touch;
        private final int[][] grip;

        private Floor(int n) {
            this.touch = new int[2][n];
            this.grip = new int[2][n];
        }

        private void raise(boolean calm, int[][] to) {
            for (int i = 0; i < to[0].length; i++) {
                touch[calm ? 1 : 0][i] = Math.max(touch[calm ? 1 : 0][i], to[0][i]);
                grip[calm ? 1 : 0][i] = Math.max(grip[calm ? 1 : 0][i], to[1][i]);
            }
        }
    }

    private static final class Roof {
        private final double feet;
        private final double[] rect;

        private Roof(double feet, double[] rect) {
            this.feet = feet;
            this.rect = rect;
        }

        private boolean over(double[] a, double[] b) {
            return HopRects.across(rect, HopRects.hull(new double[][]{a, b})) && HopRects.gap(rect, a) < BUMPED && HopRects.gap(rect, b) < BUMPED;
        }
    }

    private final List<Roof> roofs;
    private final List<Spot> spots;
    private final int[] places;
    private final HopGoal goal;
    private final Map<Object, Map<Object, Integer>> leaps;
    private final HopRunup.Floors runs;
    private final double[][] flown = new double[3][LONGEST];
    private final double[][] flights = {{Double.NaN, 0.0, 0.0}, {Double.NaN, 0.0, 0.0}, {Double.NaN, 0.0, 0.0}};
    private double[] heights = flown[0];
    private final double jump;
    private final double rises;
    private final double top;
    private final double past;
    private final double fastest;
    private final double run;
    private final double quick;
    private int[] every;
    private boolean aims;
    private boolean sorted;
    private int work;
    private final Floor[] floors;
    private final int[][] quicks;
    private final int[][] calms;

    HopGuide(Map<Object, Map<Object, Integer>> leaps, Collection<HopScene> scenes, int ids, HopGoal goal, double jump, double run, double top, double vy, double past) {
        this.spots = new ArrayList<Spot>();
        this.roofs = new ArrayList<Roof>();
        this.goal = goal;
        this.past = past;
        this.jump = jump;
        this.rises = rises(jump) + LEVEL;
        this.run = run;
        this.quick = RUN * HopTree.scale(run);
        this.top = top;
        this.fastest = Math.abs(vy);
        Map<String, Spot> pools = new HashMap<String, Spot>();
        this.places = new int[ids];
        Arrays.fill(places, -1);
        for (HopScene scene : scenes) {
            scene.roofs.forEach((level, rects) -> Arrays.stream(rects).forEach(rect -> roofs.add(new Roof(level - HopScene.TALL, rect))));
            for (HopPad pad : scene.pads) {
                if (places[pad.id] < 0) {
                    places[pad.id] = spots.size();
                    spots.add(new Spot(pad.height, pad.height, pad.rects(), false, pad.slime));
                }
                stops(scene, spots.get(places[pad.id]));
            }
            for (HopRung rung : scene.rungs) {
                int parts = (rung.top - rung.low) * PARTS;
                if (places[rung.id] < 0) {
                    places[rung.id] = spots.size();
                    for (int part = 0; part < parts; part++) {
                        double y = rung.low + part * PART;
                        spots.add(new Spot(y, y + PART, new double[][]{rung.cell()}, true, false));
                    }
                }
                int first = places[rung.id];
                for (int part = 0; part < parts; part++) {
                    Spot spot = spots.get(first + part);
                    spot.first = first;
                    spot.last = first + parts - 1;
                    walls(scene, rung, spot.low, spot.walls);
                }
            }
            for (HopWater.Pool pool : scene.water.pools) {
                String key = "water " + pool.low + " " + pool.high + Arrays.deepToString(pool.rects);
                Spot spot = pools.computeIfAbsent(key, k -> new Spot(pool.low, pool.high, pool.open(scene), true, false));
                if (!spot.swims) {
                    spot.swims = true;
                    spot.flows = pool.flows;
                    spots.add(spot);
                }
                spot.shores = pool.shores(scene, spot.shores);
            }
        }
        if (!goal.climbs && (goal.rises > 0.0 || spots.stream().noneMatch(spot -> goal.level(spot.low)))) {
            Spot aim = new Spot(goal.height, goal.height, new double[][]{goal.box}, false, false);
            aim.lands = goal.rises > 0.0 ? goal.rises / MovementRules.FALL_DRAG + MovementRules.GRAVITY - LEVEL : 0.0;
            spots.add(aim);
        }
        this.leaps = leaps;
        this.runs = HopRunup.floors(run);
        List<Integer> among = scenes.stream().map(scene -> scene.id).collect(Collectors.toList());
        for (Spot spot : spots) {
            spot.place = Arrays.asList(among, jump, run, past, spot.low, spot.high, Arrays.deepToString(spot.rects), spot.swims, spot.lands);
            spot.roofs = spot.climbs ? spot.roofs : roofs(spot.low, jump);
            double[][] dips = spot.roofs.stream().filter(roof -> roof.feet < spot.low + jump && roof.over(spot.hull, spot.hull)).map(roof -> roof.rect).toArray(double[][]::new);
            spot.dip = dips.length == 0 ? null : HopRects.hull(dips);
        }
        spots.stream().filter(spot -> spot.swims).forEach(spot -> spot.exits = exits(spot));
        this.floors = new Floor[spots.size()];
        this.quicks = new int[spots.size()][];
        this.calms = new int[spots.size()][];
        spread();
        sort();
    }

    HopGuide(HopGuide known) {
        this(known, known.spots, known.floors, known.quicks, known.calms);
        this.every = known.every;
        this.aims = known.aims;
        this.sorted = known.sorted;
    }

    private HopGuide(HopGuide known, List<Spot> spots, Floor[] floors, int[][] quicks, int[][] calms) {
        this.spots = spots;
        this.floors = floors;
        this.quicks = quicks;
        this.calms = calms;
        this.leaps = known.leaps;
        this.runs = known.runs;
        this.roofs = known.roofs;
        this.places = known.places;
        this.goal = known.goal;
        this.jump = known.jump;
        this.rises = known.rises;
        this.top = known.top;
        this.fastest = known.fastest;
        this.past = known.past;
        this.run = known.run;
        this.quick = known.quick;
    }

    HopGuide exact(Collection<HopScene> scenes, FastPlayer start, HopNode root, HopLeap.Effort effort, int most, BooleanSupplier stopped) {
        int n = spots.size();
        List<Spot> fresh = new ArrayList<Spot>();
        spots.forEach(spot -> fresh.add(new Spot(spot)));
        HopGuide sharp = new HopGuide(this, fresh, new Floor[n], copy(quicks), copy(calms));
        sharp.spread();
        boolean sure = effort != HopLeap.Effort.QUICK;
        int[][] done = new int[2][n];
        for (int[] vague = sharp.vague(root, done, sure); vague.length > 0 && sharp.left(root) < most && sharp.work < MOST_WORK && !stopped.getAsBoolean(); vague = sharp.vague(root, done, sure)) {
            for (int at : vague) {
                Spot spot = sharp.spots.get(at);
                int[] left = {spot.left, spot.slow};
                boolean one = spot.climbs || !sure;
                for (int calm = 0; calm < (one ? 1 : 2); calm++) {
                    if (left[calm] <= done[calm][at] || left[calm] >= NEVER) {
                        continue;
                    }
                    done[calm][at] = sure ? left[calm] + DEEPER : NEVER;
                    int[][] floor = sure ? sharp.floor(scenes, start, at, calm == 1, effort, done[calm][at], stopped) : sharp.known(scenes, start, at, stopped);
                    if (floor == null || stopped.getAsBoolean()) {
                        continue;
                    }
                    sharp.floors[at] = sharp.floors[at] == null ? new Floor(n) : sharp.floors[at];
                    sharp.floors[at].raise(calm == 1, floor);
                    if (one) {
                        sharp.floors[at].raise(true, floor);
                    }
                }
                done[1][at] = one ? done[0][at] : done[1][at];
            }
            sharp.spread();
        }
        sharp.sort();
        return sharp.left(root) < NEVER ? sharp : this;
    }

    private void sort() {
        for (Spot spot : spots) {
            spot.next = Arrays.stream(spot.next).mapToLong(id -> (long) spots.get(id).left << 32 | id).sorted().mapToInt(key -> (int) key).toArray();
        }
        sorted = true;
    }

    private static int[][] copy(int[][] of) {
        return Arrays.stream(of).map(row -> row == null ? null : row.clone()).toArray(int[][]::new);
    }

    private int[][] known(Collection<HopScene> scenes, FastPlayer start, int at, BooleanSupplier stopped) {
        Map<Object, Integer> known = leaps.get(spots.get(at).place);
        int[][] out = known == null ? floor(scenes, start, at, false, HopLeap.Effort.QUICK, NEVER, stopped) : new int[2][spots.size()];
        Map<Object, Integer> fresh = new HashMap<Object, Integer>();
        for (int to = 0; to < out[0].length; to++) {
            if (known == null) {
                fresh.put(spots.get(to).place, out[0][to]);
            } else {
                out[0][to] = known.getOrDefault(spots.get(to).place, 0);
                opens(at, to, out[0][to] == 0 ? NEVER : out[0][to], false);
            }
        }
        if (known == null && !stopped.getAsBoolean()) {
            leaps.put(spots.get(at).place, fresh);
        }
        return out;
    }

    private void opens(int from, int to, int ticks, boolean calm) {
        if (quicks[to] != null) {
            quicks[to][from] = calm || quicks[to][from] < NEVER ? quicks[to][from] : ticks;
            calms[to][from] = spots.get(from).climbs || calms[to][from] < NEVER ? calms[to][from] : ticks;
        }
    }

    private int[][] floor(Collection<HopScene> scenes, FastPlayer start, int at, boolean calm, HopLeap.Effort effort, int most, BooleanSupplier stopped) {
        boolean sure = effort != HopLeap.Effort.QUICK;
        Spot spot = spots.get(at);
        int[][] out = new int[2][spots.size()];
        Arrays.fill(out[0], NEVER);
        Arrays.fill(out[1], sure ? NEVER : 0);
        HopLeap.Hope hope = new HopLeap.Hope() {
            @Override
            public int left(HopNode node) {
                return sure ? HopGuide.this.left(node) : 0;
            }

            @Override
            public int left(HopNode node, double y, boolean grips) {
                int to = part(node, y);
                return to < 0 ? NEVER : !sure ? 0 : grips ? spots.get(to).up : spots.get(to).left;
            }

            @Override
            public void arrived(HopNode node, double y, int ticks, boolean grips) {
                int to = part(node, y);
                out[grips ? 1 : 0][to] = Math.min(out[grips ? 1 : 0][to], ticks);
                opens(at, to, ticks, calm);
            }
        };
        int seen = NEVER;
        for (HopScene scene : scenes) {
            for (HopPad pad : scene.pads) {
                if (places[pad.id] == at) {
                    HopLeap leap = new HopLeap(scene, start, goal, pad, null, effort, most, past > 0.0, hope, stopped);
                    seen = Math.min(seen, leap.stand(calm, HopTree.scale(run)));
                    work += leap.work;
                }
            }
            for (HopRung rung : scene.rungs) {
                int part = at - places[rung.id];
                if (sure && spot.climbs && part >= 0 && part < (rung.top - rung.low) * PARTS) {
                    HopLeap leap = new HopLeap(scene, start, goal, null, rung, effort, most, past > 0.0, hope, stopped);
                    for (int i = 0; i < HEIGHTS; i++) {
                        seen = Math.min(seen, leap.hang(spot.high - LEVEL - i * PART / HEIGHTS, RISE));
                    }
                    seen = Math.min(seen, leap.hang(spot.low, -(MovementRules.LADDER_FALL + MovementRules.GRAVITY) * MovementRules.FALL_DRAG));
                    work += leap.work;
                }
            }
        }
        if (seen == NEVER && sure) {
            return null;
        }
        if (sure) {
            int hops = calm ? hops(spot) : NEVER;
            for (int to = 0; to < spots.size(); to++) {
                Spot b = spots.get(to);
                Floor known = calm ? floors[at] : null;
                out[0][to] = b.left >= NEVER ? 0 : Math.min(least(out[0][to], seen, most, b.left), known == null ? NEVER : hops + known.touch[0][to]);
                out[1][to] = b.left >= NEVER ? 0 : Math.min(least(out[1][to], seen, most, b.up), known == null ? NEVER : hops + known.grip[0][to]);
            }
        }
        for (int to = 0; to < spots.size() && spot.slime; to++) {
            int bounces = bounces(spot, spots.get(to), HopRects.gap(spot.rects, spots.get(to).rects), calm ? MovementRules.LADDER_SPEED : quick);
            out[0][to] = Math.min(out[0][to], bounces);
            out[1][to] = Math.min(out[1][to], bounces);
        }
        return out;
    }

    private static int least(int found, int seen, int most, int left) {
        return Math.min(found, seen > most ? Math.max(0, most + 1 - left) : seen);
    }

    private int hops(Spot spot) {
        int best = hops(spot, Double.POSITIVE_INFINITY);
        for (Roof roof : spot.roofs) {
            best = roof.over(spot.hull, spot.hull) ? Math.min(best, hops(spot, roof.feet)) : best;
        }
        return best;
    }

    private int hops(Spot spot, double roof) {
        int flight = flight(spot.low, jump, roof);
        int out = 1;
        while (out < flight && heights[out] > spot.low) {
            out++;
        }
        return out;
    }

    private int[] vague(HopNode root, int[][] done, boolean sure) {
        int[] way = new int[spots.size()];
        Arrays.fill(way, NEVER);
        PriorityQueue<int[]> open = new PriorityQueue<int[]>((a, b) -> Integer.compare(a[0], b[0]));
        int here = root.rung != null ? cell(root) : root.ground ? place(root.pad) : HopPad.NONE;
        int flight = here == HopPad.NONE ? flight(root.y, root.vy, Double.POSITIVE_INFINITY) : 0;
        int best = NEVER;
        for (int i = 0; i < way.length; i++) {
            Spot spot = spots.get(i);
            int ticks = here == i ? 0 : here != HopPad.NONE ? NEVER : spot.swims ? (int) (gap(root.shade.box(), spot) / quick) : ticks(root, spot, flight);
            if (ticks < NEVER) {
                way[i] = ticks;
                best = Math.min(best, ticks + spot.left);
                open.add(new int[]{ticks, i});
            }
        }
        while (!open.isEmpty()) {
            int[] at = open.poll();
            if (at[0] > way[at[1]]) {
                continue;
            }
            for (int to : spots.get(at[1]).next) {
                int ticks = at[0] + cost(at[1], to, false);
                if (ticks < way[to]) {
                    way[to] = ticks;
                    open.add(new int[]{ticks, to});
                }
            }
        }
        int least = NEVER;
        int[] all = new int[way.length];
        for (int i = 0; i < way.length; i++) {
            Spot spot = spots.get(i);
            boolean fresh = spot.left > done[0][i] || spot.slow > done[1][i] && spot.slow < NEVER;
            all[i] = fresh && !spot.swims && spot.left > 0 ? way[i] + spot.left : NEVER;
            least = Math.min(least, all[i]);
        }
        int late = best + SLACK;
        int most = sure ? Math.min(least, late) : late;
        return best >= NEVER ? new int[0] : IntStream.range(0, way.length).filter(i -> all[i] <= most).toArray();
    }

    private boolean isCalm(HopNode node) {
        double most = HopLeap.CALM * HopTree.scale(run);
        for (int way = 0; way < HopShade.WAYS; way++) {
            if (node.shade.fastest(way) > most * (way < 2 ? 1.0 : Math.sqrt(2.0))) {
                return false;
            }
        }
        return true;
    }

    private int leaps(int from, int to, int cost, boolean calm) {
        Spot a = spots.get(from);
        Spot b = spots.get(to);
        if (floors[from] == null || cost == NEVER || same(a, b) || isStep(a, b)) {
            return cost;
        }
        int floor = floors[from].touch[calm ? 1 : 0][to];
        return floor == NEVER ? Math.min(NEVER, cost + MISSED) : Math.max(cost, floor);
    }

    private int cost(int from, int to, boolean calm) {
        return leaps(from, to, (calm ? calms : quicks)[to][from], calm);
    }

    private static boolean isStep(Spot a, Spot b) {
        double rise = b.low - a.low;
        return !a.climbs && !b.climbs && rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT && HopRects.gap(a.hull, b.hull) == 0.0;
    }

    private static void stops(HopScene scene, Spot spot) {
        for (double[] rect : scene.sweep(spot.low, spot.low + OVER)) {
            for (int axis = 0; axis < 4; axis += 2) {
                boolean beside = rect[2 - axis] < spot.hull[3 - axis] && rect[3 - axis] > spot.hull[2 - axis];
                if (beside && rect[axis] > spot.hull[axis] && rect[axis] <= spot.hull[axis + 1]) {
                    spot.stops[axis + 1] = Double.POSITIVE_INFINITY;
                }
                if (beside && rect[axis + 1] < spot.hull[axis + 1] && rect[axis + 1] >= spot.hull[axis]) {
                    spot.stops[axis] = Double.NEGATIVE_INFINITY;
                }
            }
        }
    }

    private static void walls(HopScene scene, HopRung rung, double y, double[] out) {
        for (int side = 0; side < out.length; side++) {
            for (double feet = y; feet <= y + PART; feet += PART) {
                double wall = scene.wall(rung, side, feet);
                if (wall == wall && !(side % 2 == 0 ? out[side] > wall : out[side] < wall)) {
                    out[side] = wall;
                }
            }
        }
    }

    private void spread() {
        int n = spots.size();
        every = IntStream.range(0, n).toArray();
        ArrayDeque<Integer> open = new ArrayDeque<Integer>();
        boolean[] leads = new boolean[n];
        for (int i = 0; i < n; i++) {
            Spot spot = spots.get(i);
            boolean ends = spot.climbs == goal.climbs && spot.swims == goal.swims && (goal.swims ? spot.high > goal.low() && spot.low < goal.high() : goal.level(spot.low) && (goal.rises <= 0.0 || spot.lands > 0.0)) && HopRects.gap(spot.hull, goal.box) <= HopRunup.PAST;
            spot.left = ends ? 0 : NEVER;
            spot.slow = spot.left;
            spot.below = spot.left;
            spot.above = NEVER;
            spot.up = NEVER;
            spot.down = ends && spot.climbs ? 0 : NEVER;
            if (ends) {
                leads[i] = true;
                open.add(i);
            }
        }
        aims = !open.isEmpty();
        while (!open.isEmpty()) {
            int to = open.poll();
            if (quicks[to] == null) {
                between(to);
            }
            for (int from = 0; from < n; from++) {
                if (!leads[from] && quicks[to][from] < NEVER) {
                    leads[from] = true;
                    open.add(from);
                }
            }
        }
        for (int i = 0; i < n; i++) {
            int from = i;
            spots.get(i).next = IntStream.range(0, n).filter(to -> leads[to] && quicks[to][from] < NEVER).toArray();
        }
        for (boolean moved = true; moved; ) {
            moved = false;
            for (int i = 0; i < n; i++) {
                moved |= spots.get(i).climbs ? climbs(i) : leaves(i);
            }
        }
    }

    private void between(int to) {
        int n = spots.size();
        Spot b = spots.get(to);
        quicks[to] = new int[n];
        calms[to] = new int[n];
        for (int i = 0; i < n; i++) {
            Spot from = spots.get(i);
            quicks[to][i] = i == to ? NEVER : between(from, b, quick);
            calms[to][i] = quicks[to][i] == NEVER || from.climbs ? NEVER : between(from, b, MovementRules.LADDER_SPEED);
        }
    }

    private int after(int from, int to, boolean calm) {
        return after(from, to, (calm ? calms : quicks)[to][from], 0, calm);
    }

    private int after(int from, int to, int ticks, int gone, boolean calm) {
        Spot b = spots.get(to);
        int cost = Math.max(ticks, leaps(from, to, ticks, calm) - gone);
        Spot at = spots.get(from);
        if (at.climbs && !at.swims && (!b.climbs || b.swims)) {
            return Math.max(cost + b.slow, enters(new HopShade(at.hull, MovementRules.LADDER_SPEED), at.hull, to, cost, NEVER));
        }
        if (!b.climbs || b.swims) {
            return Math.max(cost + (at.climbs ? b.slow : b.left), enters(at.hull, to, cost + gone) - gone);
        }
        int grips = floors[from] == null ? cost : Math.max(cost, floors[from].grip[calm ? 1 : 0][to] - gone);
        return Math.min(cost + b.down, grips + b.up);
    }

    private int enters(double[] box, int id, int ticks) {
        Spot at = spots.get(id);
        if (!at.wide || at.left >= NEVER) {
            return ticks + at.left;
        }
        if (at.left == 0) {
            return Math.max(ticks, (int) (gap(box, new double[][]{goal.box}) / quick));
        }
        int best = NEVER;
        for (int to : at.next) {
            Spot b = spots.get(to);
            int hop = cost(id, to, false);
            int least = ticks + hop + b.left;
            if (least < best) {
                double walks = hop > LONGEST ? 0.0 : gap(box, b) - past - quick * lead(hop, jump) - push(hop, jump);
                best = Math.min(best, Math.max(least, (int) (walks / quick) + hop + b.left));
            }
        }
        return Math.max(ticks + at.left, best);
    }

    private int enters(HopShade from, double[] box, int id, int ticks, int most) {
        Spot at = spots.get(id);
        int known = enters(box, id, ticks);
        if (!at.wide || at.left == 0 || known >= most || ticks >= LONGEST) {
            return known;
        }
        double[] own = heights;
        int best = most;
        for (int to : at.next) {
            Spot b = spots.get(to);
            if (ticks + b.left < best) {
                best = Math.min(best, ticks + Math.max(cost(id, to, false), crosses(from, ticks, at, b, best - ticks)) + b.left);
            }
        }
        heights = own;
        return Math.max(known, best);
    }

    private int crosses(HopShade from, int gone, Spot at, Spot b, int most) {
        double rise = b.low - at.low;
        if (b.climbs || b.swims || rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT) {
            return 0;
        }
        return Math.min(ticks(from, gone, at.low, at, b, jump, most), rise < 0.0 ? ticks(from, gone, at.low, at, b, 0.0, most) : NEVER);
    }

    private boolean leaves(int id) {
        Spot from = spots.get(id);
        int left = from.left;
        int slow = from.slow;
        for (int to : from.next) {
            if (spots.get(to).left < NEVER) {
                left = Math.min(left, after(id, to, false));
                slow = Math.min(slow, after(id, to, true));
            }
        }
        boolean moved = left < from.left || slow < from.slow;
        from.left = left;
        from.slow = slow;
        return moved;
    }

    private boolean climbs(int id) {
        Spot from = spots.get(id);
        int up = from.up;
        int down = from.down;
        for (int next : from.next) {
            Spot to = spots.get(next);
            boolean rises = to.low >= from.high;
            if (to.left >= NEVER) {
                continue;
            }
            if (same(from, to)) {
                int cost = cost(id, next, false);
                up = rises ? Math.min(up, cost + Math.min(to.up, to.down)) : up;
                down = rises ? down : Math.min(down, cost + to.down);
                continue;
            }
            int after = after(id, next, false);
            if (rises) {
                from.above = Math.min(from.above, after);
                up = Math.min(up, after);
            } else {
                from.below = Math.min(from.below, after);
                down = Math.min(down, after);
            }
        }
        boolean moved = up < from.up || down < from.down;
        from.up = up;
        from.down = down;
        from.left = Math.min(from.left, Math.min(up, down));
        from.slow = from.left;
        return moved;
    }

    private static boolean same(Spot a, Spot b) {
        return a.climbs && b.climbs && !a.swims && !b.swims && a.hull[0] == b.hull[0] && a.hull[2] == b.hull[2];
    }

    private int between(Spot a, Spot b, double speed) {
        if (!a.climbs && !a.slime && b.low > a.low + rises + (b.climbs ? 0.0 : BLIP)) {
            return NEVER;
        }
        double gap = HopRects.gap(a.rects, b.rects);
        if (a.swims) {
            double up = b.low - a.high;
            if (b.swims && gap > 0.0) {
                up = Math.max(up, WALL);
            }
            return up > HopWater.HOP || gap > HopWater.FAR ? NEVER : 1 + Math.max(Math.max((int) (gap / quick), b.swims && gap > 0.0 ? CLIMBS[(int) (WALL / INCH)] : climbs(up, b)), sinks(a.low, -SUNK, b.high));
        }
        if (same(a, b)) {
            return a.high == b.low ? (int) (PART / RISE) : b.high == a.low ? (int) (PART / MovementRules.LADDER_FALL) : NEVER;
        }
        if (a.climbs) {
            return off(a.low, a.high, spots.get(a.last).high, b, gap, gap, 0);
        }
        double rise = b.low - a.low;
        if (b.lands == 0.0 && rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT && gap == 0.0) {
            return 1;
        }
        int best = Math.min(leaves(a, jump, b, gap, speed), rise < 0.0 ? leaves(a, 0.0, b, gap, speed) : NEVER);
        if (best == NEVER && !b.climbs && b.lands == 0.0 && rise > MovementRules.STEP_HEIGHT && rise < BLIP + OVER) {
            best = Math.min(NEVER, BLIPS + leaves(a, jump, new Spot(b.low - BLIP, b.high - BLIP, b.rects, false, false), gap, speed));
        }
        return Math.min(best, bounces(a, b, gap, speed));
    }

    private int bounces(Spot a, Spot b, double gap, double speed) {
        int best = NEVER;
        double most = a.slime ? Math.max(fastest, fallen(top - a.low)) : 0.0;
        for (double up = jump + BOUNCE; up < most + BOUNCE; up += BOUNCE) {
            best = Math.min(best, leaves(a, up, b, gap, speed));
        }
        return best;
    }

    private double[][] exits(Spot pool) {
        return spots.stream().filter(to -> to != pool).map(to -> new double[]{to.low, between(pool, to, quick)}).filter(exit -> exit[1] < NEVER).toArray(double[][]::new);
    }

    private static int dives(Spot pool, double y, double vy, int wall) {
        int best = NEVER;
        for (double[] exit : pool.exits) {
            best = Math.min(best, Math.max(0, HopWater.rises(y, vy, wall, pool.high, exit[0]) - (int) exit[1]));
        }
        return best;
    }

    private int dives(Spot from, Spot pool, int k, double up) {
        double gap = Double.POSITIVE_INFINITY;
        for (double[] rect : from.rects) {
            gap = Math.min(gap, gap(rect, pool.shores));
        }
        int wall = 1;
        while (k + wall < LONGEST - 1 && gap > past + quick * lead(k + wall, up) + push(k + wall, up)) {
            wall++;
        }
        return dives(pool, heights[k], heights[k + 1] - heights[k], wall);
    }

    private static double fallen(double deep) {
        double vy = 0.0;
        for (double y = 0.0; y < deep; y += vy) {
            vy = (vy + MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        return vy;
    }

    private static int off(double low, double high, double top, Spot b, double gap, double least, int wall) {
        int best = NEVER;
        for (int k = 1; k < LONGEST - 1 && k < best; k++) {
            double reach = MovementRules.LADDER_SPEED * LEAD[k] + PUSH[k];
            if (least > reach || b.low - SINK[k] > top + OUT || low + SINK[b.climbs ? k : k + 1] >= b.high + (b.climbs ? 0.0 : LEVEL)) {
                continue;
            }
            double climbs = Math.max(0.0, Math.ceil((b.low - high - SINK[k]) / RISE - LEVEL));
            if (!b.climbs && low + climbs * RISE + SINK[k + 1] >= b.high + LEVEL) {
                climbs += DETOUR;
            }
            double waits = Math.max(wall + climbs, (gap - reach) / MovementRules.LADDER_SPEED);
            best = Math.min(best, (int) Math.max(0.0, Math.ceil(waits - LEVEL)) + k + (b.climbs ? 0 : 1));
        }
        return best;
    }

    private static double rises(double up) {
        double out = 0.0;
        for (double vy = up; vy > 0.0; vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) {
            out += vy;
        }
        return out;
    }

    private List<Roof> roofs(double y, double up) {
        double top = y + rises(up);
        List<Roof> out = new ArrayList<Roof>();
        for (Roof roof : roofs) {
            if (roof.feet > y && roof.feet < top) {
                out.add(roof);
            }
        }
        return out;
    }

    private int leaves(Spot a, double up, Spot b, double gap, double speed) {
        int best = leaves(a, up, Double.POSITIVE_INFINITY, b, gap, speed);
        double last = Double.NaN;
        for (Roof roof : up == jump ? a.roofs : Collections.<Roof>emptyList()) {
            if (roof.feet != last && roof.feet >= b.low && roof.over(a.hull, b.hull)) {
                last = roof.feet;
                best = Math.min(best, leaves(a, up, roof.feet, b, gap, speed));
            }
        }
        return best;
    }

    private int leaves(Spot a, double up, double roof, Spot b, double gap, double speed) {
        int flight = flight(a.low, up, roof);
        for (int k = 1; k < flight; k++) {
            if (gap <= past + quick * lead(k, up) + push(k, up) && meets(b, k)) {
                int ticks = HopRunup.NEVER;
                for (double[] edge : a.rects) {
                    ticks = Math.min(ticks, HopShade.runup(a.hull, edge, b.hull, lead(k, up), push(k, up), speed, run, up > 0.0 && a.dip != null));
                }
                if (ticks < HopRunup.NEVER) {
                    return Math.min(NEVER, ticks + k + (b.swims ? dives(a, b, k, up) : b.climbs ? 0 : 1));
                }
            }
        }
        return NEVER;
    }

    private static double lead(int k, double up) {
        return up > 0.0 ? 1.0 + SLOPE * LEAD[k - 1] : 1.0 + SLOPE * LEAD[k - 1];
    }

    private double push(int k, double up) {
        return (run + (up > 0.0 ? MovementRules.SPRINT_JUMP_PUSH : 0.0)) * lead(k, up) + PUSH[k - 1];
    }

    private int flight(double y, double vy, double roof) {
        return flight(vy > 0.0 ? 1 : 0, y, vy, roof);
    }

    private int flight(int slot, double y, double vy, double roof) {
        double[] last = flights[slot];
        heights = flown[slot];
        if (last[0] == y && last[1] == vy && last[2] == roof) {
            return LONGEST - 1;
        }
        flights[slot] = new double[]{y, vy, roof};
        heights[0] = y;
        for (int k = 1; k < LONGEST; k++) {
            heights[k] = heights[k - 1] + vy;
            if (vy > 0.0 && heights[k] > roof) {
                heights[k] = roof;
                vy = 0.0;
            }
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        return LONGEST - 1;
    }

    private boolean meets(Spot b, int k) {
        if (b.climbs) {
            double before = heights[Math.max(0, k - 1)];
            return Math.max(before, heights[k]) >= b.low && Math.min(before, heights[k]) < b.high;
        }
        return heights[k + 1] <= b.low && heights[k] >= b.low && heights[k] - heights[k + 1] > b.lands;
    }

    boolean aims() {
        return aims;
    }

    int left(HopNode node) {
        double[] box = node.shade.box();
        if (goal.kicks() && !node.ground && node.y < goal.low()) {
            for (Spot pool : spots) {
                if (pool.swims && node.y >= pool.low && node.y <= pool.high && gap(box, pool) == 0.0) {
                    return Math.max(HopWater.rises(node.y, node.vy, NEVER, pool.high, goal.low()), kicks(node, box));
                }
            }
        }
        if (goal.swims && !node.ground && goal.level(node.y)) {
            return Math.max((int) (HopRects.gap(box, goal.box) / quick), goal.kicks() ? kicks(node, box) : node.rung == null ? flies(node) : 0);
        }
        if (goal.climbs ? !goal.swims && node.rung != null && goal.level(node.y) : node.ground && goal.level(node.y)) {
            double gap = HopRects.gap(box, goal.box);
            int id = node.ground ? place(node.pad) : cell(node);
            if (id == HopPad.NONE || node.kind == HopNode.Kind.EDGE || spots.get(id).left == 0) {
                return (int) (gap / quick);
            }
        }
        if (node.caught || node.ground && node.pad.id == HopPad.NONE) {
            return drifts(node, box);
        }
        return node.ground ? stands(node, box) : node.rung != null ? Math.min(hangs(node, box), leaving(node)) : flies(node);
    }

    private int kicks(HopNode node, double[] box) {
        int best = NEVER;
        for (Spot pool : spots) {
            if (pool.swims && node.y >= pool.low && node.y <= pool.high && gap(box, pool) == 0.0) {
                int wall = NEVER;
                for (double[] shore : pool.shores) {
                    wall = Math.min(wall, reaches(node, pool, shore));
                }
                best = Math.min(best, Math.max(wall, reaches(node, pool, goal.rim()) - 1));
            }
        }
        return best < NEVER ? best : 0;
    }

    private int rims(HopNode node, Spot pool, int k) {
        double keeps = Math.pow(MovementRules.AIR_DRAG, k);
        double pace = PUSH[k + 1] - PUSH[k];
        int out = 0;
        while (out < LONGEST - 1 && !node.shade.reaches(goal.rim(), LEAD[k] + keeps * GLIDE[out], PUSH[k] + pace * GLIDE[out] + (pool.flows ? DRIFT[out] : SWIM[out]))) {
            out++;
        }
        return Math.max(0, out - 1);
    }

    private static int leaving(HopNode node) {
        HopNode at = node;
        for (int i = 0; i < SLIDES && at.kind == HopNode.Kind.SLIDE && at.before != null; i++) {
            at = at.before;
        }
        return at != node && at.kind == HopNode.Kind.CLIMB && node.before.score >= node.tick ? node.before.score - node.tick : NEVER;
    }

    private int place(HopPad pad) {
        return pad.id == HopPad.NONE ? HopPad.NONE : places[pad.id];
    }

    private int drifts(HopNode node, double[] box) {
        int best = NEVER;
        double most = node.y + jump;
        for (int k = 1, flight = node.caught ? 0 : flight(node.y, jump, Double.POSITIVE_INFINITY); k < flight; k++) {
            most = Math.max(most, heights[k]);
        }
        for (Spot b : spots) {
            if (b.left < NEVER && b.low <= most) {
                best = Math.min(best, 1 + (int) (gap(box, b) / quick) + b.left);
            }
        }
        return best;
    }

    private int stands(HopNode node, double[] box) {
        Spot at = spots.get(place(node.pad));
        boolean calm = isCalm(node);
        boolean over = Arrays.stream(at.rects).noneMatch(rect -> HopRects.inside(box, rect));
        int best = NEVER;
        for (int id : at.next) {
            Spot b = spots.get(id);
            if (b.left >= best) {
                if (sorted) {
                    break;
                }
                continue;
            }
            double gap = gap(box, b);
            double rise = b.low - at.low;
            int ticks = Math.min(ticks(node.shade, 0, node.y, at, b, jump, best), rise <= 0.0 ? ticks(node.shade, 0, node.y, at, b, 0.0, best) - (over ? 1 : 0) : NEVER);
            if (b.lands == 0.0 && rise >= 0.0 && rise <= MovementRules.STEP_HEIGHT) {
                ticks = Math.min(ticks, 1 + (int) (gap / (WALK * HopTree.scale(run))));
            }
            best = Math.min(best, after(place(node.pad), id, ticks, 0, calm));
            best = node.vy > 0.0 ? Math.min(best, ticks(node.shade, 0, node.y, at, b, node.vy, best) + b.left) : best;
        }
        return best;
    }

    private int ticks(HopShade from, int gone, double y, Spot at, Spot b, double up, int most) {
        int best = ticks(from, gone, y, at, b, up, Double.POSITIVE_INFINITY, most);
        double last = Double.NaN;
        for (Roof roof : up == jump ? at.roofs : Collections.<Roof>emptyList()) {
            if (roof.feet != last && roof.feet >= b.low && roof.over(at.hull, b.hull)) {
                last = roof.feet;
                best = Math.min(best, ticks(from, gone, y, at, b, up, roof.feet, most));
            }
        }
        return best;
    }

    private int ticks(HopShade from, int gone, double y, Spot at, Spot b, double up, double roof, int most) {
        int flight = flight(gone > 0 ? 2 : up > 0.0 ? 1 : 0, y, up, roof);
        int best = NEVER;
        for (int k = 1; k < flight && k + b.left < most && k < best; k++) {
            if (meets(b, k)) {
                int ticks = NEVER;
                for (double[] edge : at.rects) {
                    ticks = Math.min(ticks, from.runup(gone, at.hull, edge, b.hull, lead(k, up), push(k, up), runs, up > 0.0 ? at.dip : null, ticks));
                }
                best = Math.min(best, ticks + k + (b.swims ? dives(at, b, k, up) : b.climbs ? 0 : 1));
            }
        }
        return best;
    }

    private static double gap(double[] box, Spot b) {
        return gap(box, b.rects);
    }

    private static double gap(double[] box, double[][] rects) {
        double out = Double.POSITIVE_INFINITY;
        for (double[] rect : rects) {
            out = Math.min(out, HopRects.gap(box, rect));
        }
        return out;
    }

    private int part(HopNode node, double y) {
        return node.ground ? place(node.pad) : cell(node.rung, y);
    }

    private int cell(HopNode node) {
        return cell(node.rung, node.y);
    }

    private int cell(HopRung rung, double y) {
        return places[rung.id] + Math.max(0, Math.min((rung.top - rung.low) * PARTS - 1, (int) ((y - rung.low) * PARTS)));
    }

    private int hangs(HopNode node, double[] box) {
        int best = NEVER;
        Spot at = spots.get(cell(node));
        int flight = flight(node.y, node.vy, Double.POSITIVE_INFINITY);
        double top = node.y;
        for (int k = 1; heights[k] > top; k++) {
            top = heights[k];
        }
        int wall = node.side >= 0 ? 0 : wall(node, at, 0);
        best = climbs(node, cell(node), node.y, node.y, 0, wall, best);
        for (int id : at.next) {
            Spot b = spots.get(id);
            if (sorted && b.left >= best) {
                break;
            }
            if (b.slow >= best || same(at, b)) {
                continue;
            }
            int ticks = Math.min(ticks(node, b, flight), off(node.y, node.y, spots.get(at.last).high, b, gap(box, b), 0.0, b.low > top ? wall : 0));
            int cost = leaps(cell(node), id, Math.max(1, ticks), false);
            best = Math.min(best, Math.max(cost + b.slow, enters(node.shade, box, id, cost, best)));
        }
        return best;
    }

    private static int climbs(double up, Spot b) {
        return up <= 0.0 ? 0 : b.climbs ? (int) (up / HopWater.KICK) : CLIMBS[Math.min(LONGEST - 1, (int) (up / INCH))];
    }

    private static int sinks(double y, double vy, double to) {
        int out = 0;
        while (y > to && out < NEVER) {
            y += vy;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            out++;
        }
        return out;
    }

    private static int reaches(HopNode node, Spot pool, double[] to) {
        int ticks = 0;
        while (ticks < LONGEST - 1 && !node.shade.reaches(to, GLIDE[ticks], pool.flows ? DRIFT[ticks] : SWIM[ticks])) {
            ticks++;
        }
        return ticks;
    }

    private int swims(HopNode node, Spot pool, double[] box) {
        int best = NEVER;
        int wall = LONGEST;
        for (double[] shore : pool.shores) {
            wall = Math.min(wall, reaches(node, pool, shore));
        }
        for (int id : pool.next) {
            Spot b = spots.get(id);
            double wide = Double.POSITIVE_INFINITY;
            for (double[] rect : pool.rects) {
                wide = Math.min(wide, gap(rect, b));
            }
            double[] to = {b.hull[0] - wide, b.hull[1] + wide, b.hull[2] - wide, b.hull[3] + wide};
            int ticks = Math.max(HopWater.rises(node.y, node.vy, wall, pool.high, b.low), sinks(node.y, node.vy, b.high) - strides(wide));
            while (ticks + b.left < best && ticks < LONGEST - 1 && !node.shade.reaches(to, GLIDE[ticks], pool.flows ? DRIFT[ticks] : SWIM[ticks])) {
                ticks++;
            }
            if (!b.climbs || b.swims && wide > 0.0) {
                ticks = Math.max(ticks, (b.climbs ? CLIMBS[(int) (WALL / INCH)] : climbs(b.low - pool.high, b)) + reaches(node, pool, to));
            }
            best = Math.min(best, Math.max(ticks + strides(wide), leaves(node, pool, b, wall, best - b.left)) + b.left);
        }
        return best;
    }

    private static int leaves(HopNode node, Spot pool, Spot to, int wall, int most) {
        if (node.vy > HopWater.KICK) {
            return 0;
        }
        double y = node.y;
        double vy = node.vy;
        int flight = LEAPS.length - 1;
        for (int wet = 0; wet < LONGEST - 1 && wet < most; wet++) {
            double keeps = Math.pow(MovementRules.WATER_DRAG, wet);
            double[] swum = pool.flows ? DRIFT : SWIM;
            double pace = swum[wet + 1] - swum[wet];
            while (flight > 0 && node.shade.reaches(to.hull, GLIDE[wet] + keeps * LEAD[flight - 1], swum[wet] + pace * LEAD[flight - 1] + PUSH[flight - 1])) {
                flight--;
            }
            if (y + LEAPS[flight] >= to.low) {
                return wet + flight - (pool.flows ? 1 : 0);
            }
            y = Math.min(pool.high, y + vy + HopWater.LIFT);
            vy = wet + 1 >= wall ? HopWater.KICK : HopWater.sinks(vy + HopWater.LIFT);
        }
        return most;
    }

    private static int strides(double wide) {
        int out = 0;
        while (out < LONGEST - 1 && wide > SURGE * LEAD[out] + PUSH[out]) {
            out++;
        }
        return out;
    }

    private int flies(HopNode node) {
        double[] box = node.shade.box();
        int wet = NEVER;
        for (Spot pool : spots) {
            if (pool.swims && pool.left < NEVER && node.y >= pool.low && node.y <= pool.high) {
                boolean surely = false;
                boolean touches = false;
                for (double[] rect : pool.rects) {
                    surely |= HopRects.inside(box, rect);
                    touches |= HopRects.touch(rect, box);
                }
                wet = touches ? Math.min(wet, goal.swims && pool.left == 0 ? 0 : swims(node, pool, box)) : wet;
                if (surely) {
                    return wet;
                }
            }
        }
        int flight = flight(node.y, node.vy, Double.POSITIVE_INFINITY);
        int[] from = node.before != null && node.before.near != null && node.kind == HopNode.Kind.FLY ? node.before.near : every;
        int[] near = new int[from.length];
        HopNode pad = node.before;
        while (pad != null && !pad.ground && pad.rung == null) {
            pad = pad.before;
        }
        int off = pad == null || !pad.ground ? HopPad.NONE : place(pad.pad);
        boolean calm = off != HopPad.NONE && isCalm(pad);
        int count = 0;
        int best = NEVER;
        for (int id : from) {
            Spot b = spots.get(id);
            boolean here = b.swims && node.y >= b.low && node.y <= b.high && gap(box, b) == 0.0;
            int ticks = b.left < NEVER && !here ? ticks(node, b, flight) : NEVER;
            int after = off == HopPad.NONE || ticks == NEVER ? 0 : after(off, id, ticks, node.tick - pad.tick, calm);
            ticks = off == HopPad.NONE || ticks == NEVER ? ticks : Math.max(ticks, leaps(off, id, ticks, calm) - node.tick + pad.tick);
            if (ticks < NEVER) {
                near[count++] = id;
                if (b.climbs && !b.swims) {
                    ticks = Math.max(after, climbs(node, id, b.low, b.high, ticks, wall(node, b, ticks), best)) - b.left;
                }
                best = Math.min(best, enters(node.shade, box, id, ticks, best));
            }
        }
        node.near = Arrays.copyOf(near, count);
        for (Roof roof : node.vy > 0.0 ? roofs(node.y, node.vy) : Collections.<Roof>emptyList()) {
            flight(node.y, node.vy, roof.feet);
            int bump = 1;
            while (heights[bump] < roof.feet && bump < flight) {
                bump++;
            }
            for (int id : node.shade.reaches(roof.rect, LEAD[bump - 1], PUSH[bump - 1]) ? node.near : NOWHERE) {
                Spot b = spots.get(id);
                if (!b.climbs && roof.feet >= b.low && b.left < best && roof.over(box, b.hull)) {
                    best = Math.min(best, ticks(node, b, flight) + b.left);
                }
            }
        }
        return Math.min(best, wet);
    }

    private int climbs(HopNode node, int id, double low, double high, int ticks, int wall, int most) {
        Spot at = spots.get(id);
        int best = Math.min(most, ticks + at.below);
        int time = ticks + wall;
        best = Math.min(best, time + at.above);
        for (int i = id + 1; i <= at.last && time < best; i++) {
            Spot up = spots.get(i);
            time = Math.max(ticks + wall + (int) Math.max(0.0, (up.low - high) / RISE), pressed(node, up));
            best = Math.min(best, time + Math.min(up.above, up.below));
        }
        for (int i = id - 1; i >= at.first; i--) {
            Spot down = spots.get(i);
            int slide = ticks + (int) Math.max(0.0, (low - down.high) / MovementRules.LADDER_FALL);
            best = Math.min(best, slide + Math.min(down.above, down.below));
        }
        return best;
    }

    private static int pressed(HopNode node, Spot b) {
        return wall(node, b, 0);
    }

    private static int wall(HopNode node, Spot b, int ticks) {
        int best = NEVER;
        int reach = Math.min(ticks, LONGEST - 1);
        for (int side = 0; side < b.walls.length; side++) {
            if (b.walls[side] == b.walls[side]) {
                best = Math.min(best, node.shade.presses(side / 2, side % 2 == 0 ? -1.0 : 1.0, b.walls[side], LEAD[reach], PUSH[reach], reach));
            }
        }
        return best;
    }

    private int ticks(HopNode node, Spot b, int flight) {
        int best = NEVER;
        for (int k = 0; k < flight && k < best && (heights[k] >= b.low || heights[k + 1] > heights[k]); k++) {
            if (meets(b, k) && node.shade.reaches(node.before == null ? b.stops : b.hull, LEAD[k], PUSH[k])) {
                if (b.swims && goal.kicks() && b.left == 0) {
                    best = Math.min(best, k + rims(node, b, k));
                    continue;
                }
                return k + (b.swims ? dives(node, b, k) : b.climbs ? 0 : 1);
            }
        }
        return best;
    }

    private int dives(HopNode node, Spot pool, int k) {
        double y = heights[k];
        double vy = heights[k + 1] - y;
        int wall = LONGEST - 1;
        for (double[] shore : pool.shores) {
            int at = k;
            while (at < wall && !node.shade.reaches(shore, LEAD[at], PUSH[at])) {
                at++;
            }
            wall = Math.min(wall, at);
        }
        return dives(pool, y, vy, wall - k);
    }
}
