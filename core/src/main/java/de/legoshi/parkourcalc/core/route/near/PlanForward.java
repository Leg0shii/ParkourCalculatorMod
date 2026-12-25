package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;

public final class PlanForward implements PlanReach.Landings {

    private static final int MOST_ALOFT = 60_000;
    private static final double BOUNCES = PlanReach.BOUNCES;
    private static final int AHEAD = 8;
    private static final Comparator<Drop> IN_TIME = Comparator.<Drop>comparingInt(d -> d.ticks).thenComparingInt(d -> d.surface).thenComparingDouble(d -> d.bounce);
    private static final int STRIDE = 4;

    public final PlanMap map;
    public volatile int firstGoalTick = PlanMap.NONE;
    private final PlanReach reach;
    public final int limit;
    volatile int asked;
    private final Fallen shared;
    private final boolean[] stands;
    private final PlanMap falling;
    private final PlanCrew crew;
    private final ConcurrentLinkedQueue<Walk> walks = new ConcurrentLinkedQueue<Walk>();
    private final List<Walk> resting = new ArrayList<Walk>();
    private final List<List<PlanReach.Flight>> flights = new ArrayList<List<PlanReach.Flight>>();
    private volatile Tables around;
    private volatile Tables straight;
    private final PlanCells[][] nodes;
    private final PlanBackward backward;
    private final PlanBackward direct;
    private final PlanBackward wading;
    final PlanClimbs climbs;
    private final PlanClimbs none;
    private final Map<PlanClimbs.Node, Drops> drops = new ConcurrentHashMap<PlanClimbs.Node, Drops>();
    private final Map<Long, Drops> begun = new ConcurrentHashMap<Long, Drops>();
    private final PlanClimbs.Arrivals arrived = new PlanClimbs.Arrivals();
    private final List<Drops> open = new ArrayList<Drops>();
    private final Map<Drop, Drop> alike = new HashMap<Drop, Drop>();
    private final Map<PlanFalls.Outline, PlanCells> shapes = new HashMap<PlanFalls.Outline, PlanCells>();
    private final Map<Integer, Map<List<Number>, PlanCells>> bounces = new HashMap<Integer, Map<List<Number>, PlanCells>>();
    private volatile BooleanSupplier stopped;
    private boolean broken;
    private long extraWork;
    private volatile long doneWork;
    private static final double SPEEDS = 2000.0;
    private static final double SPILLS = 4.0;
    private static final double LAGS = 20.0;
    private final Launch[] lately;
    private double speed;
    private int next;

    int limit() {
        return limit;
    }

    public PlanForward(PlanMap map, int limit, BooleanSupplier stopped) {
        this(map, limit, stopped, new PlanCrew(null));
    }

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped, PlanCrew crew) {
        this(map, limit, stopped, crew, null, null, null);
    }

    public PlanForward(PlanMap map, int limit, BooleanSupplier stopped, PlanCrew crew, Fallen fallen, boolean[] stands, boolean[] holds) {
        this.shared = fallen;
        this.stands = stands;
        this.falling = fallen == null ? map : fallen.map;
        this.map = map;
        this.crew = crew;
        this.stopped = stopped;
        this.limit = limit;
        this.asked = limit;
        this.lately = new Launch[map.surfaces.length];
        this.climbs = new PlanClimbs(map);
        this.reach = new PlanReach(map, this, false);
        this.backward = new PlanBackward(map);
        this.direct = new PlanBackward(map);
        this.wading = new PlanBackward(map, backward);
        this.none = new PlanClimbs(map);
        this.nodes = new PlanCells[limit + 1][map.surfaces.length];
        for (int t = 0; t <= limit; t++) {
            flights.add(new ArrayList<PlanReach.Flight>());
        }
        reach.aloft = new ArrayList<PlanReach.Flight>();
        if (map.start >= 0) {
            nodes[0][map.start] = map.origin();
        } else if (!map.origin.onGround) {
            reach.start(limit);
            launch(reach);
        }
        doneWork = counted();
    }

    public int last() {
        return limit;
    }

    public static int spared(int ticks) {
        return ticks + PlanBackward.SPARE_TICKS;
    }

    public long work() {
        return Thread.holdsLock(this) ? counted() : doneWork;
    }

    private long counted() {
        long out = extraWork + reach.work() + backward.work() + direct.work() + wading.work();
        for (Walk walk : resting) {
            out += walk.reach.work();
        }
        return out;
    }

    void serves(BooleanSupplier now) {
        BooleanSupplier was = stopped;
        if (was != now) {
            stopped = was.getAsBoolean() ? now : () -> was.getAsBoolean() && now.getAsBoolean();
        }
    }

    public synchronized boolean handed(BooleanSupplier now) {
        if (!broken) {
            serves(now);
        }
        return !broken;
    }

    public synchronized boolean whole() {
        return !broken;
    }

    public int seekGoal() {
        while (firstGoalTick < 0 && next <= limit && !stopped.getAsBoolean()) {
            advance(next, limit);
        }
        return firstGoalTick;
    }

    synchronized boolean seeks() {
        if (firstGoalTick < 0 && next <= limit) {
            advance(next, limit);
        }
        return firstGoalTick < 0 && next <= limit;
    }

    public synchronized PlanCells[] reached(int tick) {
        advance(tick);
        return nodes[tick];
    }

    private final class Tables {
        final PlanCells[][] layers;
        final Map<Integer, PlanCells[][]> handed = new ConcurrentHashMap<Integer, PlanCells[][]>();

        Tables(PlanCells[][] layers) {
            this.layers = layers;
        }

        PlanCells[][] upTo(int target) {
            return target + 1 == layers.length ? layers : handed.computeIfAbsent(target, k -> climbs.shorter(layers, Arrays.copyOf(layers, k + 1)));
        }
    }

    public PlanCells[][] remaining(int target) {
        Tables known = around;
        return known != null && known.layers.length > target ? known.upTo(target) : grown(target);
    }

    synchronized PlanCells[][] remainingByWater(int target) {
        PlanCells[][] whole = remaining(target);
        PlanCells[][] out = wading.upTo(target, speed, nodes, climbs);
        climbs.partOf(whole, out);
        doneWork = counted();
        idle();
        return out;
    }

    PlanCells[][] remainingWithoutLadders(int target) {
        if (map.ladders.length == 0) {
            return remaining(target);
        }
        Tables known = straight;
        return known != null && known.layers.length > target ? known.upTo(target) : straight(target);
    }

    private synchronized PlanCells[][] grown(int target) {
        if (around == null || around.layers.length <= target) {
            advance(target + PlanBackward.SPARE_TICKS);
            around = new Tables(backward.upTo(target, speed, nodes, climbs));
            doneWork = counted();
            idle();
        }
        return around.upTo(target);
    }

    private synchronized PlanCells[][] straight(int target) {
        if (straight == null || straight.layers.length <= target) {
            advance(target + PlanBackward.SPARE_TICKS);
            straight = new Tables(direct.upTo(target, speed, nodes, none));
            doneWork = counted();
            idle();
        }
        return straight.upTo(target);
    }

    private synchronized void advance(int target) {
        advance(target, target);
    }

    private synchronized void advance(int target, int ahead) {
        for (; next <= Math.min(target, limit); next++) {
            BooleanSupplier held = stopped;
            if (next > 0) {
                fly(next - 1, Math.min(Math.min(limit, Math.max(next, ahead)), (next - 1) / STRIDE * STRIDE + STRIDE));
            }
            arrive(next);
            for (Map.Entry<List<Number>, PlanCells> e : bounces.getOrDefault(next, Collections.<List<Number>, PlanCells>emptyMap()).entrySet()) {
                reach.bounce(e.getKey().get(0).intValue(), next, e.getValue(), e.getKey().get(1).doubleValue(), limit);
            }
            launch(reach);
            bounces.remove(next);
            List<Integer> on = new ArrayList<Integer>();
            for (int s = 0; s < map.surfaces.length; s++) {
                PlanCells cells = nodes[next][s];
                if (cells == null) {
                    continue;
                }
                speed = Math.max(speed, cells.speed);
                if (map.goals[s] && firstGoalTick < 0 && reach.within(cells, map.goalCells) != null) {
                    firstGoalTick = next;
                }
                if (next == limit) {
                    continue;
                }
                if (next == 0 && s == map.start && map.origin.motionY > PlanReach.BOUNCE) {
                    reach.bounce(s, 0, cells, map.origin.motionY, limit);
                    launch(reach);
                    continue;
                }
                on.add(s);
            }
            leave(on, next);
            broken |= held.getAsBoolean() || stopped.getAsBoolean();
            doneWork = counted();
        }
        climbs.settle(next - 1);
        doneWork = counted();
        idle();
    }

    private void idle() {
        reach.idle();
        backward.idle();
        direct.idle();
        wading.idle();
        for (Walk walk : resting) {
            walk.reach.idle();
        }
    }

    private static final class Told {
        final PlanReach.Leg leg;
        final int surface;
        final int tick;
        final PlanCells cells;
        final double bounce;

        Told(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            this.leg = leg;
            this.surface = surface;
            this.tick = tick;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private static final class Grip {
        final int from;
        final int leave;
        final PlanReach.Climb climb;
        final double height;
        final long[] ticks = PlanTicks.none();
        final long[] plunged = PlanTicks.none();
        final Drops known;

        Grip(PlanReach.Leg leg, PlanReach.Climb climb, double height, Drops known) {
            this.known = known;
            this.from = leg.from;
            this.leave = leg.leave;
            this.climb = climb;
            this.height = height;
        }

        boolean fits(PlanReach.Leg leg, int ladder, int height) {
            return leg.from == from && leg.leave == leave && ladder == climb.ladder && height == climb.height;
        }
    }

    private static final class Launch {
        final int tick;
        final PlanCells cells;
        final Tale told = new Tale();
        int[] echoes = new int[4];
        int count;

        Launch(int tick, PlanCells cells) {
            this.tick = tick;
            this.cells = cells;
        }

        void echo(int shift) {
            echoes = count == echoes.length ? Arrays.copyOf(echoes, 2 * count) : echoes;
            echoes[count++] = shift;
        }

        boolean covers(PlanCells o) {
            return o.speed <= cells.speed && o.spill <= cells.spill && o.lag <= cells.lag && PlanDrift.covers(cells.drift, o.drift);
        }

        boolean alike(PlanCells o) {
            return o.alike(cells);
        }
    }

    private static double up(double v, double steps) {
        return Math.ceil(v * steps) / steps;
    }

    private Launch launch(int surface, int tick) {
        PlanCells cells = nodes[tick][surface];
        Launch last = lately[surface];
        if (last == null || !last.alike(cells)) {
            return lately[surface] = new Launch(tick, cells);
        }
        if (last.covers(cells)) {
            last.echo(tick - last.tick);
            tell(last, last.told, tick - last.tick);
            return null;
        }
        PlanCells wide = cells.copy();
        wide.speed = up(cells.speed, SPEEDS);
        wide.spill = up(cells.spill, SPILLS);
        wide.lag = up(cells.lag, LAGS);
        return lately[surface] = new Launch(tick, wide);
    }

    private void tell(Launch launch, Tale tale, int shift) {
        for (Grip grip : tale.grips) {
            arrived.add(climbs.node(grip.climb), grip.ticks, grip.leave + shift);
        }
        for (Told t : tale.told) {
            if (t.cells == null || t.tick + shift > limit || !map.landsAt(t.surface, t.tick + shift)) {
                continue;
            }
            if (t.leg != null) {
                rebound(t.surface, t.tick + shift, t.cells, t.bounce);
            }
            PlanCells at = nodes[t.tick + shift][t.surface];
            if (at == null) {
                nodes[t.tick + shift][t.surface] = t.cells.copy();
            } else {
                at.add(t.cells);
            }
        }
    }

    private static final class Tale {
        Launch launch;
        final List<Told> told;
        final List<Grip> grips = new ArrayList<Grip>();

        Tale() {
            this(new ArrayList<Told>());
        }

        Tale(List<Told> told) {
            this.told = told;
        }
    }

    private final class Walk implements PlanReach.Landings {
        final PlanReach reach = new PlanReach(map, this, false);
        final PlanKeyed<Grip> known = new PlanKeyed<Grip>();
        Tale tale;
        Grip last;

        Walk() {
            reach.aloft = new ArrayList<PlanReach.Flight>();
        }

        private void begin() {
            tale = new Tale();
            known.clear();
            last = null;
        }

        @Override
        public boolean sharesTouch() {
            return true;
        }

        @Override
        public boolean bindsTouchToLeave() {
            return true;
        }

        Tale leave(int surface, int tick, PlanCells cells, Launch launch) {
            begin();
            tale.launch = launch;
            int before = reach.aloft.size();
            tale.told.add(new Told(null, surface, tick + 1, reach.stay(surface, cells), 0.0));
            reach.leave(surface, tick, cells, limit);
            for (int i = before; i < reach.aloft.size(); i++) {
                reach.aloft.get(i).launch = launch;
            }
            return tale;
        }

        Tale fly(PlanReach.Flight flight, int to) {
            begin();
            tale.launch = (Launch) flight.launch;
            while (flight.tick < to && reach.flies(flight)) {
                reach.step(flight);
            }
            return tale;
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (last == null || !last.fits(leg, climb.ladder, climb.height)) {
                last = known.get(PlanClimbs.key(climb));
                if (last == null || !last.fits(leg, climb.ladder, climb.height)) {
                    last = new Grip(leg, climb, cells.height, begun.get(PlanClimbs.key(climb)));
                    known.put(PlanClimbs.key(climb), last);
                    tale.grips.add(last);
                }
            }
            grips(leg, climb.touch);
            return false;
        }

        private void grips(PlanReach.Leg leg, int touch) {
            PlanTicks.set(last.ticks, touch - leg.leave);
            if (PlanMovesPlunges.plunges(leg)) {
                PlanTicks.set(last.plunged, touch - leg.leave);
            }
        }

        @Override
        public boolean tells(PlanReach.Leg leg, int ladder, int touch, int height) {
            if (last == null || !last.fits(leg, ladder, height)) {
                Grip other = known.get(PlanClimbs.key(ladder, height));
                if (other == null || !other.fits(leg, ladder, height)) {
                    return false;
                }
                last = other;
            }
            grips(leg, touch);
            return true;
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            tale.told.add(new Told(leg, surface, tick, cells, bounce));
        }
    }

    private void launch(PlanReach from) {
        for (PlanReach.Flight flight : from.aloft) {
            if (reach.flies(flight)) {
                flights.get(flight.tick).add(flight);
            }
        }
        from.aloft.clear();
    }

    private void fly(int from, int to) {
        List<PlanReach.Flight> now = new ArrayList<PlanReach.Flight>();
        now.addAll(flights.set(from, new ArrayList<PlanReach.Flight>()));
        if (now.isEmpty() && to - from <= STRIDE) {
            return;
        }
        for (int t = from + 1; t < to; t++) {
            now.addAll(flights.set(t, new ArrayList<PlanReach.Flight>()));
        }
        while (now.size() > MOST_ALOFT && map.rare && map.sneaks > 0) {
            map.sneaks /= 2;
            now.removeIf(flight -> Long.bitCount(flight.leg.sneaked) > map.sneaks);
            broken = true;
        }
        walk(now.size(), (walk, i) -> walk.fly(now.get(i), to));
        for (PlanReach.Flight flight : now) {
            if (reach.flies(flight)) {
                flights.get(flight.tick).add(flight);
            }
        }
    }

    private void leave(List<Integer> on, int tick) {
        List<Integer> fresh = new ArrayList<Integer>();
        for (int s : on) {
            if (launch(s, tick) != null) {
                fresh.add(s);
            }
        }
        walk(fresh.size(), (walk, i) -> walk.leave(fresh.get(i), tick, lately[fresh.get(i)].cells, lately[fresh.get(i)]));
    }

    private interface Step {
        Tale by(Walk walk, int piece);
    }

    private void walk(int pieces, Step step) {
        Tale[] told = new Tale[pieces];
        walks.addAll(resting);
        ConcurrentLinkedQueue<Walk> out = new ConcurrentLinkedQueue<Walk>();
        crew.each(pieces, () -> {
            Walk known = walks.poll();
            Walk walk = known == null ? new Walk() : known;
            out.add(walk);
            return i -> told[i] = step.by(walk, i);
        });
        resting.clear();
        resting.addAll(walks);
        resting.addAll(out);
        walks.clear();
        for (Walk walk : out) {
            launch(walk.reach);
        }
        for (Tale tale : told) {
            for (Grip grip : tale.grips) {
                if (grip.known == null) {
                    open(grip.climb, grip.height);
                }
                PlanClimbs.Node node = grip.known == null ? climbs.node(grip.climb) : grip.known.node;
                climbs.grabbed(grip.from, node, grip.ticks);
                climbs.plunged(grip.from, node, grip.plunged);
                arrived.add(node, grip.ticks, grip.leave);
            }
            if (tale.launch != null) {
                tell(tale.launch, new Tale(tale.told), 0);
                for (int i = 0; i < tale.launch.count; i++) {
                    tell(tale.launch, tale, tale.launch.echoes[i]);
                }
                tale.launch.told.told.addAll(tale.told);
                tale.launch.told.grips.addAll(tale.grips);
                continue;
            }
            for (Told t : tale.told) {
                if (t.leg == null) {
                    merge(t.surface, t.tick, t.cells);
                } else {
                    settle(t.surface, t.tick, t.cells, t.bounce);
                }
            }
        }
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        touched(leg, climb, cells.height);
        return false;
    }

    @Override
    public boolean sharesTouch() {
        return true;
    }

    private void touched(PlanReach.Leg leg, PlanReach.Climb climb, double height) {
        open(climb, height);
        climbs.grabbed(leg, climb);
        arrived.add(climbs.node(climb), climb.touch);
    }

    boolean knows(PlanReach.Climb climb) {
        return begun.containsKey(PlanClimbs.key(climb));
    }

    double height(PlanReach.Climb climb) {
        return drops.get(climbs.node(climb)).height;
    }

    private void open(PlanReach.Climb climb, double height) {
        PlanClimbs.Node node = climbs.node(climb);
        if (!drops.containsKey(node)) {
            Drops made = new Drops(node, climb, height);
            node.exact = height;
            drops.put(node, made);
            begun.put(PlanClimbs.key(climb), made);
            open.add(made);
        }
    }

    private void arrive(int tick) {
        RunGroup.check();
        List<Drops> fresh = new ArrayList<Drops>();
        for (Drops from : open) {
            if (!from.told && arrived.has(from.node, tick)) {
                fresh.add(from);
            }
        }
        for (Drops from : fresh) {
            if (!from.fallen && !from.known()) {
                fly(tick, Math.min(limit, tick + AHEAD));
                together(shared == null ? limit - tick : shared.limit);
                break;
            }
        }
        for (Drops from : fresh) {
            from.tell();
        }
        Map<Integer, List<PlanCells>> settling = new LinkedHashMap<Integer, List<PlanCells>>();
        for (int i = 0; i < open.size() && !stopped.getAsBoolean(); i++) {
            Drops from = open.get(i);
            if (!arrived.has(from.node, tick)) {
                continue;
            }
            for (Drop drop : from.all) {
                if (drop.passed != tick && tick + drop.ticks <= limit && (stands == null || stands[drop.surface])) {
                    drop.passed = tick;
                    rebound(drop.surface, tick + drop.ticks, drop.cells, drop.bounce);
                    settling.computeIfAbsent((tick + drop.ticks) * map.surfaces.length + drop.surface, k -> new ArrayList<PlanCells>()).add(drop.cells);
                }
            }
            arrived.pass(from.node, tick);
        }
        List<Map.Entry<Integer, List<PlanCells>>> places = new ArrayList<Map.Entry<Integer, List<PlanCells>>>(settling.entrySet());
        crew.each(places.size(), () -> i -> {
            int place = places.get(i).getKey();
            PlanCells[] at = nodes[place / map.surfaces.length];
            int surface = place % map.surfaces.length;
            for (PlanCells cells : places.get(i).getValue()) {
                if (at[surface] == null) {
                    at[surface] = cells.copy();
                } else {
                    at[surface].add(cells);
                }
            }
        });
    }

    public synchronized boolean meets(PlanCells a, PlanCells b) {
        PlanCells both = reach.within(a, b);
        boolean out = both != null;
        reach.back(both);
        doneWork = counted();
        return out;
    }

    private void together(int left) {
        List<Drops> fresh = new ArrayList<Drops>();
        for (Drops from : open) {
            if (!from.fallen && !from.known()) {
                fresh.add(from);
            }
        }
        Map<PlanFalls.Outline, PlanFalls.Group> groups = new ConcurrentHashMap<PlanFalls.Outline, PlanFalls.Group>();
        crew.each(fresh.size(), () -> i -> {
            if (!stopped.getAsBoolean()) {
                fresh.get(i).fall(left, groups);
            }
        });
        List<PlanFalls.Group> alike = new ArrayList<PlanFalls.Group>();
        for (Drops from : fresh) {
            PlanFalls.gather(from.falls, alike);
        }
        ConcurrentLinkedQueue<PlanFalls> fallen = new ConcurrentLinkedQueue<PlanFalls>();
        crew.each(alike.size(), () -> {
            PlanFalls together = new PlanFalls(falling, left);
            fallen.add(together);
            return i -> {
                if (!stopped.getAsBoolean()) {
                    together.fall(alike.get(i));
                }
            };
        });
        for (PlanFalls together : fallen) {
            extraWork += together.work();
            together.idle();
        }
        crew.each(fresh.size(), () -> {
            PlanFalls.Shores shores = new PlanFalls.Shores(falling, left);
            return i -> {
                if (!stopped.getAsBoolean()) {
                    fresh.get(i).dive(shores);
                }
            };
        });
        Map<PlanCells, PlanCells> seen = new IdentityHashMap<PlanCells, PlanCells>();
        for (Drops from : fresh) {
            from.all.sort(IN_TIME);
            from.all.replaceAll(d -> shared(d, seen));
            if (shared != null && !stopped.getAsBoolean()) {
                shared.known.put(PlanClimbs.key(from.climb), new Fell(from.all, from.links, from.banks, from.caught));
            }
        }
    }

    private static final class Fell {
        final List<Drop> all;
        final Map<Long, Link> links;
        final List<Bank> banks;
        final Map<Integer, long[]> caught;

        Fell(List<Drop> all, Map<Long, Link> links, List<Bank> banks, Map<Integer, long[]> caught) {
            this.all = all;
            this.links = links;
            this.banks = banks;
            this.caught = caught;
        }
    }

    public static final class Fallen {
        public final PlanMap map;
        final int limit;
        private final Map<Long, Fell> known = new ConcurrentHashMap<Long, Fell>();

        public Fallen(PlanMap map, int limit) {
            this.map = map;
            this.limit = limit;
        }
    }

    private Drop shared(Drop drop, Map<PlanCells, PlanCells> seen) {
        PlanCells cells = drop.cells;
        PlanCells shape = seen.get(cells);
        if (shape == null) {
            shape = shapes.computeIfAbsent(new PlanFalls.Outline(cells), k -> cells);
            shape = shape.height == cells.height ? shape : cells;
            seen.put(cells, shape);
        }
        drop.cells = shape;
        Drop known = alike.putIfAbsent(drop, drop);
        return known == null ? drop : known;
    }

    private static final class Drop {
        final int surface;
        final int ticks;
        final double bounce;
        PlanCells cells;
        private boolean own;
        private int passed = -1;

        Drop(int surface, int ticks, PlanCells cells, double bounce) {
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }

        void add(PlanCells more) {
            if (more == cells) {
                return;
            }
            if (!own) {
                cells = cells.copy();
                own = true;
            }
            cells.add(more);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * System.identityHashCode(cells) + surface) + ticks) + Double.hashCode(bounce);
        }

        @Override
        public boolean equals(Object other) {
            Drop o = other instanceof Drop ? (Drop) other : null;
            return o != null && o.cells == cells && o.surface == surface && o.ticks == ticks && o.bounce == bounce;
        }
    }

    private final class Drops implements PlanReach.Landings {
        final PlanClimbs.Node node;
        final List<Drop> all = new ArrayList<Drop>();
        final List<PlanFalls.Fall> falls = new ArrayList<PlanFalls.Fall>();
        private Map<PlanFalls.Outline, PlanFalls.Group> groups;
        private Map<Long, Link> links = new LinkedHashMap<Long, Link>();
        private List<Bank> banks = Collections.emptyList();
        private Map<Integer, long[]> caught = new TreeMap<Integer, long[]>();
        private final PlanReach.Climb climb;
        private final double height;
        private final List<PlanReach> reaches = new ArrayList<PlanReach>();
        private boolean fallen;
        private boolean told;
        private long work;

        Drops(PlanClimbs.Node node, PlanReach.Climb climb, double height) {
            this.node = node;
            this.climb = climb;
            this.height = height;
        }

        boolean known() {
            Fell other = shared == null ? null : shared.known.get(PlanClimbs.key(climb));
            if (other != null) {
                Map<PlanCells, PlanCells> seen = new IdentityHashMap<PlanCells, PlanCells>();
                for (Drop drop : other.all) {
                    all.add(shared(new Drop(drop.surface, drop.ticks, drop.cells, drop.bounce), seen));
                }
                links.putAll(other.links);
                banks = other.banks;
                caught = other.caught;
                fallen = true;
            }
            return other != null;
        }

        void fall(int left, Map<PlanFalls.Outline, PlanFalls.Group> groups) {
            fallen = true;
            this.groups = groups;
            for (double from : map.ladders[climb.ladder].wet() ? PlanPool.edges(climb.height) : new double[]{height}) {
                if (!map.ladders[climb.ladder].wet() && !map.ladders[climb.ladder].spans(from)) {
                    continue;
                }
                PlanReach fall = new PlanReach(falling, this, false);
                fall.climb(climb, from, left);
                fall.rest();
                reaches.add(fall);
            }
        }

        void dive(PlanFalls.Shores shores) {
            for (PlanFalls.Fall fall : falls) {
                fall.dive(shores);
            }
            falls.clear();
            groups = null;
            List<Bank> found = new ArrayList<Bank>();
            shores.hand((wall, lowest, ticks) -> found.add(new Bank(wall, lowest, ticks)));
            banks = found;
            for (PlanReach fall : reaches) {
                work += fall.work();
            }
            reaches.clear();
        }

        @Override
        public synchronized void catches(PlanAcross.Catches found, int tick, int limit) {
            found.addLater(caught.computeIfAbsent(found.ladder, k -> new long[PlanAcross.places(map, k) * PlanTicks.WORDS]), tick, limit);
        }

        private void link(Bank bank) {
            for (int at = 0; at < bank.ticks.length; at += PlanTicks.WORDS) {
                long[] ticks = Arrays.copyOfRange(bank.ticks, at, at + PlanTicks.WORDS);
                if (PlanTicks.first(ticks) >= 0) {
                    PlanReach.Climb kicked = new PlanReach.Climb(bank.wall, 0, 0, 0, bank.lowest + at / PlanTicks.WORDS, PlanReach.NEVER);
                    open(kicked, PlanPool.level(kicked.height));
                    climbs.chained(node, climbs.node(kicked), ticks);
                }
            }
        }

        private void link(int ladder, long[] found) {
            for (int at = 0; at < found.length; at += PlanTicks.WORDS) {
                long[] ticks = Arrays.copyOfRange(found, at, at + PlanTicks.WORDS);
                if (PlanTicks.first(ticks) >= 0) {
                    PlanReach.Climb grip = new PlanReach.Climb(ladder, 0, 0, 0, PlanAcross.height(map, ladder, at / PlanTicks.WORDS), PlanReach.NEVER);
                    open(grip, map.ladders[ladder].inside(PlanReach.height(grip.height, map)));
                    climbs.chained(node, climbs.node(grip), ticks);
                }
            }
        }

        void tell() {
            told = true;
            extraWork += work;
            for (Drop drop : all) {
                climbs.landed(node, drop.surface, drop.ticks, drop.cells);
            }
            for (Link link : links.values()) {
                open(link.climb, link.height);
                climbs.chained(node, climbs.node(link.climb), link.ticks);
            }
            for (Bank bank : banks) {
                link(bank);
            }
            banks = Collections.emptyList();
            caught.forEach((ladder, found) -> link(ladder, found));
            caught = Collections.emptyMap();
            links = Collections.emptyMap();
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb == null) {
                return true;
            }
            Link link = links.computeIfAbsent(PlanClimbs.key(climb), k -> new Link(climb, cells.height));
            PlanTicks.set(link.ticks, climb.touch);
            return false;
        }

        @Override
        public boolean sharesTouch() {
            return true;
        }

        @Override
        public boolean tells(PlanReach.Leg leg, int ladder, int touch, int height) {
            Link link = leg.climb == null ? null : links.get(PlanClimbs.key(ladder, height));
            if (link != null) {
                PlanTicks.set(link.ticks, touch);
            }
            return link != null;
        }

        @Override
        public boolean falls(PlanReach reach, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion) {
            falls.add(new PlanFalls.Fall(map, leg, PlanFalls.group(groups, cells), tick, height, motion, this));
            return true;
        }

        @Override
        public synchronized void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            for (Drop o : all) {
                if (o.surface == surface && o.ticks == tick && o.bounce == bounce) {
                    o.add(cells);
                    return;
                }
            }
            all.add(new Drop(surface, tick, cells, bounce));
        }
    }

    private static final class Bank {
        final int wall;
        final int lowest;
        final long[] ticks;

        Bank(int wall, int lowest, long[] ticks) {
            this.wall = wall;
            this.lowest = lowest;
            this.ticks = ticks;
        }
    }

    private static final class Link {
        final PlanReach.Climb climb;
        final double height;
        final long[] ticks = PlanTicks.none();

        Link(PlanReach.Climb climb, double height) {
            this.climb = climb;
            this.height = height;
        }
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        settle(surface, tick, cells, bounce);
    }

    private void settle(int surface, int tick, PlanCells cells, double bounce) {
        if (tick > limit || !map.landsAt(surface, tick) || stopped.getAsBoolean()) {
            return;
        }
        rebound(surface, tick, cells, bounce);
        merge(surface, tick, cells);
    }

    private void rebound(int surface, int tick, PlanCells cells, double bounce) {
        if (bounce > 0.0 && tick < limit) {
            Map<List<Number>, PlanCells> later = bounces.computeIfAbsent(tick, k -> new LinkedHashMap<List<Number>, PlanCells>());
            PlanCells known = later.putIfAbsent(Arrays.<Number>asList(surface, Math.round(bounce * BOUNCES) / BOUNCES), cells.copy());
            if (known != null) {
                known.add(cells);
            }
        }
    }

    private void merge(int surface, int tick, PlanCells cells) {
        if (cells == null || tick > limit || !map.landsAt(surface, tick)) {
            return;
        }
        if (nodes[tick][surface] == null) {
            nodes[tick][surface] = cells;
        } else {
            nodes[tick][surface].add(cells);
        }
    }
}
