package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PlanReach {

    private static final int TURNING = 5;

    static final class Leg {
        final int from;
        final int leave;
        final WindowContact.Exit exit;
        final double roof;
        final Climb climb;
        final Climb grab;
        final int floor;

        Leg(int from, int leave, WindowContact.Exit exit) {
            this(from, leave, exit, Double.NaN, null, null, PlanMap.NONE);
        }

        private Leg(int from, int leave, WindowContact.Exit exit, double roof, Climb climb, Climb grab, int floor) {
            this.from = from;
            this.leave = leave;
            this.exit = exit;
            this.roof = roof;
            this.climb = climb;
            this.grab = grab;
            this.floor = floor;
        }

        boolean bumped() {
            return !Double.isNaN(roof);
        }

        Leg under(double feet) {
            return new Leg(from, leave, exit, feet, climb, grab, floor);
        }

        Leg on(Climb climb) {
            return new Leg(from, leave, exit, roof, climb, grab, floor);
        }

        Leg over(int floor) {
            return new Leg(from, leave, exit, roof, climb, grab, floor);
        }

        Leg into(Climb grab) {
            return new Leg(from, leave, exit, roof, climb, grab, floor);
        }

        boolean same(Leg o) {
            return from == o.from && leave == o.leave && exit == o.exit && Double.compare(roof, o.roof) == 0 && floor == o.floor
                    && (climb == null ? o.climb == null : o.climb != null && climb.same(o.climb));
        }
    }

    static final class Climb {
        final int ladder;
        final int enter;
        final int presses;
        final int touch;
        final int height;
        final int release;
        final int kicks;
        final int beside;
        final int turn;
        final int slack;

        Climb(int ladder, int enter, int presses, int touch, int height, int release) {
            this(ladder, enter, presses, touch, height, release, 0, NEVER, NEVER, 0);
        }

        private Climb(int ladder, int enter, int presses, int touch, int height, int release, int kicks, int beside, int turn, int slack) {
            this.beside = beside;
            this.turn = turn;
            this.ladder = ladder;
            this.enter = enter;
            this.presses = presses;
            this.touch = touch;
            this.height = height;
            this.release = release;
            this.kicks = kicks;
            this.slack = slack;
        }

        Climb until(int tick) {
            return until(tick, presses, kicks);
        }

        Climb until(int tick, int presses, int kicks) {
            return new Climb(ladder, enter, presses, touch, height, tick, kicks, beside, turn, 0);
        }

        Climb turning(int beside, int tick) {
            return new Climb(ladder, enter, presses, touch, height, release, kicks, beside, tick, slack);
        }

        Climb slackAt(int tick) {
            return new Climb(ladder, enter, presses, touch, height, tick + PlanSlack.TICKS, kicks, beside, turn, tick + 1);
        }

        boolean same(Climb o) {
            return ladder == o.ladder && enter == o.enter && presses == o.presses && touch == o.touch && kicks == o.kicks && beside == o.beside && turn == o.turn && slack == o.slack;
        }
    }

    private static final class Stroke {
        final PlanCells cells;
        final double y;
        final double vy;
        final int presses;
        final int kicks;

        Stroke(PlanCells cells, double y, double vy, int presses, int kicks) {
            this.kicks = kicks;
            this.cells = cells;
            this.y = y;
            this.vy = vy;
            this.presses = presses;
        }
    }

    interface Landings {
        default boolean bindsTouchToLeave() {
            return false;
        }

        default boolean expects(Climb climb) {
            return true;
        }

        default long[] later(int ladder, int height) {
            return null;
        }

        default boolean wants(int contact, int tick) {
            return true;
        }

        default double lowest(int tick) {
            return Double.NEGATIVE_INFINITY;
        }

        default boolean falls(Leg leg, PlanCells cells, int tick, double height) {
            return false;
        }

        default boolean had(Leg leg, Climb climb) {
            return false;
        }

        boolean touch(Leg leg, Climb climb, PlanCells cells);

        void land(Leg leg, int surface, int tick, PlanCells cells, double bounce);
    }

    static final double BOUNCE = 0.1;
    private static final long PHASES = 64L;
    static final double DEPTH = 0.1;
    private static final double GRAVITY = 0.08;
    private static final double VERTICAL_DRAG = 0.9800000190734863;
    static final double RESTING = -GRAVITY * VERTICAL_DRAG;
    static final double JUMP = 0.42F;
    static final double SPRINT_JUMP = 0.2;
    static final double AIR_PUSH = 0.026;
    static final double DRAG = 0.91;
    private static final double STILL = 0.005;
    static final double STEP = 0.6;
    private static final double GAP_STEP = 0.52;
    static final double ROUNDING = 0.5;
    static final double SAME = 1.0e-6;
    private static final double LID = 2.0e-3;
    static final double SLIDE = 0.15F;
    private static final double HANGING_REACH = SLIDE * Math.sqrt(2.0);
    private static final double SNEAKING = 0.416;
    static final int NEVER = -1;
    static final int ALL = -1;
    private static final int MOST_SURGES = 3;
    private static final double[] NO_CEILINGS = new double[0];
    private static final double SWUM = 0.5;
    private static final double MOST_FALL = 4.0;
    private static final double HEIGHT_SPAN = 60.0;
    private static final int EARLY_RELEASES = 3;
    private static final boolean TURNS = !"false".equals(System.getProperty("pkc.plan.turns"));
    private static final int TURN_STEP = 2;
    static final double CLIMB = falling(0.2);
    static final double PEAK = CLIMB + falling(CLIMB) + SAME;
    private static final double HEIGHTS = 50.0;
    private static final double SAME_HEIGHTS = 1000.0;
    private static final int WORDS_PER_TICK = 2000;


    final PlanMap map;
    private final Landings landings;
    private final boolean linked;
    private final int words;
    private final long[] scratch;
    private final Map<PlanHangs, Map<Integer, List<List<Hold>>>> holds = new IdentityHashMap<PlanHangs, Map<Integer, List<List<Hold>>>>();
    private final PlanQuickGrow grow;
    private final Map<List<Object>, BitSet> hung = new HashMap<List<Object>, BitSet>();
    private final Map<Long, PlanCells> climbed = new HashMap<Long, PlanCells>();
    private final boolean shares;
    private PlanFlights flights;
    private long before;
    private long touched;

    PlanReach(PlanMap map, Landings landings, boolean linked) {
        this(map, landings, linked, linked && PlanFlights.ON && map.pools.length == 0);
    }

    PlanReach(PlanMap map, Landings landings, boolean linked, boolean shares) {
        this.map = map;
        this.landings = landings;
        this.linked = linked;
        this.words = map.words;
        this.scratch = new long[map.size()];
        this.grow = new PlanQuickGrow(map.rows, map.words);
        this.shares = shares;
    }

    long work() {
        return (touched + (flights == null ? 0L : flights.reach.touched - before)) / WORDS_PER_TICK;
    }

    void done() {
        if (flights != null) {
            touched += flights.reach.touched - before;
            map.flights.put(flights);
            flights = null;
        }
    }

    static double push(double slipperiness) {
        double f = slipperiness * DRAG;
        return 0.13 * 0.16277136 / (f * f * f);
    }

    static double settled(double motion) {
        return Math.abs(motion) < STILL ? 0.0 : motion;
    }

    static double falling(double motion) {
        return (motion - GRAVITY) * VERTICAL_DRAG;
    }

    PlanCells within(PlanCells cells, long[] mask) {
        return cells == null ? null : both(cells, mask, 0L);
    }

    PlanCells without(PlanCells cells, long[] mask) {
        return cells == null ? null : both(cells, mask, -1L);
    }

    PlanCells within(PlanCells cells, PlanCells mask) {
        if (cells == null || mask == null) {
            return null;
        }
        int low = Math.max(cells.low, mask.low);
        int high = Math.min(cells.high, mask.high);
        int west = Math.max(cells.west, mask.west);
        int east = Math.min(cells.east, mask.east);
        return low > high || west > east ? null
                : cut(cells, low, high, west, east, mask.bits, (low - mask.low) * mask.width() + west - mask.west, mask.width(), 0L);
    }

    private PlanCells both(PlanCells cells, long[] mask, long flip) {
        return cut(cells, cells.low, cells.high, cells.west, cells.east, mask, cells.low * words + cells.west, words, flip);
    }

    private PlanCells cut(PlanCells cells, int low, int high, int west, int east, long[] mask, int start, int step, long flip) {
        int width = east - west + 1;
        int from = (low - cells.low) * cells.width() + west - cells.west;
        int fromStep = cells.width();
        int n = 0;
        if (width == 1) {
            for (int a = from, b = start; n <= high - low; a += fromStep, b += step) {
                scratch[n++] = cells.bits[a] & (mask[b] ^ flip);
            }
        } else {
            for (int z = low, a = from, b = start; z <= high; z++, a += fromStep, b += step) {
                for (int w = 0; w < width; w++) {
                    scratch[n++] = cells.bits[a + w] & (mask[b + w] ^ flip);
                }
            }
        }
        return trimmed(cells, low, high, west, east);
    }

    private PlanCells trimmed(PlanCells source, int fromRow, int toRow, int fromWord, int toWord) {
        int width = toWord - fromWord + 1;
        int size = (toRow - fromRow + 1) * width;
        touched += size;
        int first = 0;
        while (first < size && scratch[first] == 0L) {
            first++;
        }
        if (first == size) {
            return null;
        }
        int last = size - 1;
        while (scratch[last] == 0L) {
            last--;
        }
        int low = first / width;
        int high = last / width;
        int west = 0;
        int east = width - 1;
        while (west < east && blank(west, low, high, width)) {
            west++;
        }
        while (east > west && blank(east, low, high, width)) {
            east--;
        }
        PlanCells out = new PlanCells(fromRow + low, fromRow + high, fromWord + west, fromWord + east);
        if (west == 0 && east == width - 1) {
            System.arraycopy(scratch, low * width, out.bits, 0, out.bits.length);
        } else {
            int n = 0;
            for (int z = low; z <= high; z++) {
                for (int w = west; w <= east; w++) {
                    out.bits[n++] = scratch[z * width + w];
                }
            }
        }
        out.describe(source);
        return out;
    }

    private boolean blank(int word, int low, int high, int width) {
        for (int z = low; z <= high; z++) {
            if (scratch[z * width + word] != 0L) {
                return false;
            }
        }
        return true;
    }

    PlanCells moved(PlanCells cells, double distance, double speed, double height) {
        return moved(cells, distance, speed, height, null);
    }

    PlanCells moved(PlanCells cells, double distance, double speed, double height, long[] mask) {
        double cover = cells.spill + distance * PlanMap.PER_BLOCK;
        int radius = (int) Math.floor(cover);
        int margin = (radius >> 6) + 1;
        long width = Math.min(words - 1, cells.east + margin) - Math.max(0, cells.west - margin) + 1;
        touched += (cells.high - cells.low + 1L) * width * (3L * radius + 3L);
        if (mask != null) {
            touched += (Math.min(map.rows - 1, cells.high + radius) - Math.max(0, cells.low - radius) + 1L) * width;
        }
        PlanCells out = grow.grown(cells, radius, mask);
        if (out == null) {
            return null;
        }
        out.speed = speed;
        out.spill = cover - radius;
        out.height = height;
        out.before = linked ? cells : null;
        out.drift = drifting(cells, distance, speed, PlanDrift.ANY);
        return out;
    }

    PlanCells standing(PlanCells cells, int surface) {
        PlanCells out = within(cells, map.support[surface]);
        if (out == null || out.drift == null) {
            return out;
        }
        PlanDrift drift = null;
        for (double[] rect : map.surfaces[surface].rects) {
            PlanDrift part = out.drift.inside(rect[0], rect[1], rect[2], rect[3]);
            drift = drift == null ? part : part == null ? drift : PlanDrift.joined(drift, part);
        }
        if (drift == null) {
            return null;
        }
        out.drift = drift;
        return out;
    }

    static PlanCells slowed(PlanCells cells, double most) {
        if (cells == null || cells.drift == null) {
            return cells;
        }
        PlanCells out = cells.copy();
        out.drift = cells.drift.slowedTo(most);
        return out;
    }

    private static PlanDrift drifting(PlanCells cells, double distance, double speed, int walls) {
        return cells.drift == null || distance <= 0.0 ? null : cells.drift.moved(Math.max(0.0, distance - cells.speed), speed / distance, walls);
    }

    PlanCells travelled(PlanCells cells, double distance, double speed, double height, double from, double to) {
        long[] open = map.free(from, to);
        PlanCells wide = moved(cells, distance, speed, height, open);
        if (cells.drift == null || wide == null) {
            return wide;
        }
        PlanCells swept = clipped(wide, PlanDrift.joined(cells.drift, wide.drift));
        if (swept == null) {
            return null;
        }
        PlanDrift drift = drifting(cells, distance, speed, walls(swept, open));
        PlanCells out = clipped(swept, drift);
        if (out != null) {
            out.drift = drift;
        }
        return out;
    }


    private int walls(PlanCells cells, long[] open) {
        int found = 0;
        for (int z = cells.low; z <= cells.high; z++) {
            int row = cells.row(z);
            for (int w = cells.west; w <= cells.east; w++) {
                long v = cells.bits[row + w];
                if (v == 0L) {
                    continue;
                }
                int at = z * words + w;
                long here = ~open[at];
                long next = here >>> 1 | (w < words - 1 ? ~open[at + 1] : 0L) << 63;
                long last = here << 1 | (w > 0 ? ~open[at - 1] : 0L) >>> 63;
                found |= (v & next) != 0L ? PlanDrift.EAST : 0;
                found |= (v & last) != 0L ? PlanDrift.WEST : 0;
                found |= z < map.rows - 1 && (v & ~open[at + words]) != 0L ? PlanDrift.SOUTH : 0;
                found |= z > 0 && (v & ~open[at - words]) != 0L ? PlanDrift.NORTH : 0;
            }
        }
        touched += cells.bits.length;
        return found;
    }

    private PlanCells clipped(PlanCells cells, PlanDrift drift) {
        if (cells == null || drift == null) {
            return cells;
        }
        int west = map.column(drift.west, -cells.spill);
        int east = map.column(drift.east, cells.spill);
        int north = Math.max(cells.low, map.row(drift.north, -cells.spill));
        int south = Math.min(cells.high, map.row(drift.south, cells.spill));
        if (north > south || west > east) {
            return null;
        }
        int width = cells.width();
        for (int z = north; z <= south; z++) {
            int row = cells.row(z);
            for (int w = cells.west; w <= cells.east; w++) {
                long mask = between(west - w * 64, east - w * 64);
                scratch[(z - north) * width + w - cells.west] = cells.bits[row + w] & mask;
            }
        }
        return trimmed(cells, north, south, cells.west, cells.east);
    }

    private static long between(int from, int to) {
        if (from > 63 || to < 0) {
            return 0L;
        }
        return -1L << Math.max(0, from) & -1L >>> 63 - Math.min(63, to);
    }

    void start(int limit) {
        Leg leg = new Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP);
        if (map.held != null) {
            climb(leg, map.held, map.origin(), 0, map.origin.posY, limit);
        } else {
            fly(leg, map.origin(), 0, map.origin.posY, map.origin.motionY, 0.0, limit);
        }
    }

    void climb(Climb at, double height, int limit) {
        climb(new Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP), new Climb(at.ladder, 0, 0, 0, at.height, NEVER), map.strip(at.ladder, height), 0, height, limit);
    }

    void bounce(int surface, int tick, PlanCells cells, double motion, int limit) {
        double push = push(map.surfaces[surface].slipperiness);
        double height = map.surfaces[surface].height;
        fly(new Leg(surface, tick, WindowContact.Exit.JUMP), cells, tick, height, JUMP, push + SPRINT_JUMP, limit);
        fly(new Leg(surface, tick, WindowContact.Exit.WALK), cells, tick, height, motion, push, limit);
    }

    void leave(int surface, int tick, PlanCells cells, int limit) {
        double height = map.surfaces[surface].height;
        double push = push(map.surfaces[surface].slipperiness);
        fly(new Leg(surface, tick, WindowContact.Exit.JUMP), cells, tick, height, JUMP, push + SPRINT_JUMP, limit);
        PlanCells edge = map.surfaces[surface].perch ? cells : without(cells, map.solid[surface]);
        if (edge != null) {
            fly(new Leg(surface, tick, WindowContact.Exit.WALK), edge, tick, height, RESTING, push, limit);
        }
        if (map.surfaces[surface].perch) {
            return;
        }
        for (int i = 0; i < map.hops.length; i++) {
            PlanCells hopped = map.hops[i].surface != surface || tick + PlanHop.TICKS > limit || !landings.wants(surface, tick + PlanHop.TICKS) ? null : map.hops[i].forward(this, cells);
            if (hopped != null) {
                landings.land(new Leg(surface, tick, WindowContact.Exit.JUMP).over(PlanHop.LEG - i), surface, tick + PlanHop.TICKS, hopped, 0.0);
            }
        }
        PlanCells on = standing(cells, surface);
        PlanCells off = without(edge, map.support[surface]);
        Leg step = new Leg(surface, tick, WindowContact.Exit.STEP);
        for (int other = 0; other < map.surfaces.length; other++) {
            double up = map.surfaces[other].height - height;
            if (other == surface || map.surfaces[other].perch || up < -SAME || up > STEP || !landings.wants(other, tick + 1) && !landings.wants(other, tick + PlanVault.TICKS)) {
                continue;
            }
            PlanCells vaulted = tick + PlanVault.TICKS <= limit && PlanVault.fits(map, surface, other) ? PlanVault.forward(this, surface, other, cells) : null;
            if (vaulted != null) {
                landings.land(new Leg(surface, tick, WindowContact.Exit.JUMP).over(PlanVault.LEG), other, tick + PlanVault.TICKS, vaulted, 0.0);
            }
            if (on != null && up > SAME) {
                step(step, on, other, push, tick);
            }
            if (off != null && up <= GAP_STEP) {
                step(step, off, other, push, tick);
            }
        }
    }

    private void step(Leg leg, PlanCells from, int to, double push, int tick) {
        double height = map.surfaces[to].height;
        double distance = from.speed + push;
        PlanCells out = moved(from, distance, distance * DRAG * map.surfaces[leg.from].slipperiness, height);
        out = within(standing(out, to), map.free(height, height + WindowScene.BODY));
        if (out != null) {
            landings.land(leg, to, tick + 1, out, 0.0);
        }
    }

    PlanCells stay(int surface, PlanCells cells) {
        if (map.surfaces[surface].perch) {
            return null;
        }
        double height = map.surfaces[surface].height;
        double distance = cells.speed + push(map.surfaces[surface].slipperiness);
        double speed = distance * DRAG * map.surfaces[surface].slipperiness;
        PlanCells on = standing(cells, surface);
        PlanCells off = without(cells, map.support[surface]);
        PlanCells out = on == null ? null : travelled(map.surfaces[surface].bouncy ? slowed(on, 0.0) : on, distance, speed, height, height, height + WindowScene.BODY);
        PlanCells back = off == null ? null : standing(travelled(off, distance, speed, height, height, height + WindowScene.BODY), surface);
        if (out == null) {
            out = back;
        } else if (back != null) {
            out.add(back);
        }
        return within(out, map.free(height, height + WindowScene.BODY));
    }

    void fly(Leg leg, PlanCells from, int tick, double height, double motion, double push, int limit) {
        if (shares) {
            flown(leg, from, tick, height, motion, push, limit);
            return;
        }
        PlanCells cells = from;
        double y = height;
        double vy = motion;
        double first = push;
        for (int t = tick; cells != null && t < limit && goesOn(y, vy, t + 1); t++) {
            vy = settled(vy);
            if (first == 0.0) {
                cells = grab(leg, cells, t, y, vy, limit);
                if (cells == null) {
                    return;
                }
            }
            double nextY = y + vy;
            double distance = cells.speed + (first > 0.0 ? first : AIR_PUSH);
            double speed = distance * DRAG * (first > 0.0 ? map.surfaces[leg.from].slipperiness : 1.0);
            if (vy > 0.0) {
                if (!leg.bumped()) {
                    bump(leg, cells, t, y, nextY, distance, speed, limit);
                }
                cells = within(cells, map.free(y, nextY + WindowScene.BODY));
            } else {
                land(leg, cells, t, y, nextY, vy, distance, speed, first > 0.0);
                if (first == 0.0 && !leg.bumped()) {
                    lift(leg, cells, t, y, nextY, distance, speed);
                }
                cells = within(cells, map.free(nextY, y + WindowScene.BODY));
            }
            if (cells == null) {
                return;
            }
            cells = travelled(cells, distance, speed, nextY, nextY, nextY + WindowScene.BODY);
            y = nextY;
            vy = falling(vy);
            first = 0.0;
            touchWalls(leg, cells, t + 1, y, limit);
        }
    }

    private boolean goesOn(double y, double motion, int tick) {
        return motion > 0.0 || y >= Math.max(map.lowest - DEPTH, landings.lowest(tick) - STEP);
    }

    private void flown(Leg leg, PlanCells from, int tick, double height, double motion, double push, int limit) {
        if (flights == null) {
            flights = map.flights.take(map);
            before = flights.reach.touched;
        }
        PlanFlights.Step step = flights.from(from, height, motion, push, push > 0.0 ? map.surfaces[leg.from].slipperiness : 1.0, leg.climb != null);
        for (int t = tick; step.cells != null && t < limit && goesOn(step.y, step.motion, t + 1); t++) {
            for (int i = 0; i < map.ladders.length && !step.leaving && leg.climb == null; i++) {
                PlanFlights.Hang hang = landings.wants(PlanOrders.ladder(i), t + 1) ? step.hang(i) : null;
                if (hang != null) {
                    hung(leg, hang, from, t, limit);
                }
            }
            if (step.left() == null) {
                return;
            }
            if (step.motion > 0.0) {
                double[] ceilings = leg.bumped() ? NO_CEILINGS : map.ceilingsBetween(step.y, step.nextY);
                for (int i = 0; i < ceilings.length; i++) {
                    PlanCells below = step.bumped(i, ceilings[i]);
                    if (below != null) {
                        fly(leg.under(ceilings[i]), PlanFlights.after(from, below), t + 1, ceilings[i], RESTING, 0.0, limit);
                    }
                }
            } else {
                alight(leg, step, from, t);
            }
            if (step.open() == null) {
                return;
            }
            step = step.next();
            for (int i = 0; i < map.ladders.length && leg.climb == null; i++) {
                PlanCells touching = map.ladders[i].wet() || !map.ladders[i].spans(step.y) || !landings.wants(PlanOrders.ladder(i), t + 1) ? null : step.beside(i);
                if (touching != null) {
                    climb(leg, new Climb(i, t + 1, 0, t + 1, rounded(step.y), NEVER), PlanFlights.after(from, touching), t + 1, step.y, limit);
                }
            }
        }
    }

    private void alight(Leg leg, PlanFlights.Step step, PlanCells from, int t) {
        for (int s : map.landings(step.y, step.nextY, step.leaving)) {
            PlanCells out = landings.wants(s, t + 1) ? step.landed(s) : null;
            if (out != null) {
                landings.land(leg, s, t + 1, PlanFlights.after(from, out), map.surfaces[s].bouncy ? bounce(step.motion) : 0.0);
            }
        }
        for (int i = 0; i < map.lifts.length && !step.leaving; i++) {
            PlanLift lift = map.lifts[i];
            PlanCells out = landings.wants(lift.onto, t + 1) && lift.fits(map.surfaces, step.y, step.nextY) ? step.lifted(i) : null;
            if (out != null) {
                landings.land(leg.over(lift.floor), lift.onto, t + 1, PlanFlights.after(from, out), 0.0);
            }
        }
    }

    private void hung(Leg leg, PlanFlights.Hang hang, PlanCells from, int tick, int limit) {
        List<List<PlanHangs.Way>> wanted = wanted(hang.ladder, hang.ways, tick, limit);
        for (int n = 1; n <= wanted.size() && hang.inside(n - 1); n++) {
            for (PlanHangs.Way way : wanted.get(n - 1).isEmpty() || !hang.touches(n) ? Collections.<PlanHangs.Way>emptyList() : wanted.get(n - 1)) {
                PlanCells caught = hang.caught(way, n);
                if (caught != null) {
                    climb(leg, new Climb(hang.ladder, tick, way.presses, tick + n, rounded(way.height), NEVER), PlanFlights.after(from, caught), tick + n, way.height, limit);
                }
            }
        }
    }

    private List<List<PlanHangs.Way>> wanted(int ladder, PlanHangs hangs, int tick, int limit) {
        int most = Math.min(limit - tick, PlanHangs.MOST_TICKS);
        int last = 0;
        List<List<PlanHangs.Way>> wanted = new ArrayList<List<PlanHangs.Way>>();
        for (int n = 1; n <= most; n++) {
            List<PlanHangs.Way> ways = new ArrayList<PlanHangs.Way>();
            for (Hold hold : holds(ladder, hangs, n)) {
                if (hold.later == null || tick + n <= limit && PlanTicks.has(hold.later, limit - tick - n)) {
                    ways.add(hold.way);
                }
            }
            wanted.add(ways);
            last = ways.isEmpty() ? last : n;
        }
        return wanted.subList(0, last);
    }

    private void touchWalls(Leg leg, PlanCells cells, int tick, double height, int limit) {
        for (int i = 0; i < map.ladders.length && leg.climb == null; i++) {
            PlanCells touching = map.ladders[i].wet() || !map.ladders[i].spans(height) || !landings.wants(PlanOrders.ladder(i), tick) ? null : within(cells, map.strips[i]);
            if (touching != null) {
                climb(leg, new Climb(i, tick, 0, tick, rounded(height), NEVER), touching, tick, height, limit);
            }
        }
    }

    private PlanCells grab(Leg leg, PlanCells cells, int t, double y, double vy, int limit) {
        PlanCells left = cells;
        for (int i = 0; i < map.ladders.length && (leg.climb == null || map.ladders[leg.climb.ladder].wet()); i++) {
            if (map.ladders[i].wet() || !map.ladders[i].spans(y)) {
                continue;
            }
            PlanCells inside = within(cells, map.columns[i]);
            if (inside == null) {
                continue;
            }
            if (landings.wants(PlanOrders.ladder(i), t + 1)) {
                hang(leg, i, inside, t, y, vy, limit);
            }
            if (vy < -SLIDE) {
                left = without(left, map.columns[i]);
            } else {
                left = slowed(left, SLIDE);
            }
        }
        for (int i = 0; i < map.pools.length; i++) {
            PlanPool pool = map.pools[i];
            if (!pool.spans(y) || leg.climb != null && map.ladders[leg.climb.ladder].pool == i) {
                continue;
            }
            PlanCells inside = within(cells, pool.outer);
            if (inside != null) {
                swim(leg, i, inside, t, y, vy, limit);
                left = without(left, pool.inner);
            }
        }
        return left;
    }

    private void hang(Leg leg, int ladder, PlanCells from, int tick, double height, double motion, int limit) {
        if (leg.climb != null && known(ladder, 0, tick, height, from)) {
            return;
        }
        PlanHangs hangs = map.hangs(height, motion);
        List<List<PlanHangs.Way>> wanted = wanted(ladder, hangs, tick, limit);
        int last = wanted.size();
        boolean bound = landings.bindsTouchToLeave();
        BitSet at = linked ? null : told(leg.climb != null, ladder, hangs, bound ? leg.leave : -1, tick, bound ? leg.from : PlanMap.NONE);
        BitSet by = linked || bound ? at : told(leg.climb != null, ladder, hangs, tick - leg.leave, PlanMap.NONE, leg.from);
        while (at != null && last > 0 && (at.get(last) && by.get(last) || wanted.get(last - 1).isEmpty())) {
            last--;
        }
        PlanCells cells = from;
        Map<Integer, Swing> swings = new HashMap<Integer, Swing>();
        swings.put(1, new Swing(hangs.height, hangs.motion, from, from));
        for (int n = 1; n <= last && cells != null; n++) {
            cells = hovered(cells, height, hangs.lowest(n) + WindowScene.BODY);
            PlanCells touching = wanted.get(n - 1).isEmpty() || at != null && at.get(n) && by.get(n) ? null : within(cells, map.strips[ladder]);
            boolean ends = touching != null && at != null;
            for (PlanHangs.Way way : touching == null ? Collections.<PlanHangs.Way>emptyList() : wanted.get(n - 1)) {
                Climb climb = new Climb(ladder, tick, way.presses, tick + n, rounded(way.height), NEVER);
                if (linked && landings.had(leg, climb)) {
                    continue;
                }
                PlanCells caught = linked ? within(swung(swings, ladder, way.presses, n).after, map.strips[ladder]) : touching.copy();
                if (caught != null) {
                    caught.height = way.height;
                    ends &= !climb(leg, climb, caught, tick + n, way.height, limit);
                }
            }
            if (ends) {
                at.set(n);
                by.set(n);
            }
            cells = within(cells, map.columns[ladder]);
        }
    }

    private BitSet told(boolean climbs, int ladder, PlanHangs hangs, int flown, int tick, int from) {
        return hung.computeIfAbsent(Arrays.<Object>asList(climbs, ladder, hangs, flown, tick, from), k -> new BitSet());
    }

    private static final class Hold {
        final PlanHangs.Way way;
        final long[] later;

        Hold(PlanHangs.Way way, long[] later) {
            this.way = way;
            this.later = later;
        }
    }

    private List<Hold> holds(int ladder, PlanHangs hangs, int ticks) {
        List<List<Hold>> known = holds.computeIfAbsent(hangs, k -> new HashMap<Integer, List<List<Hold>>>()).computeIfAbsent(ladder, k -> new ArrayList<List<Hold>>());
        while (known.size() <= ticks) {
            List<Hold> out = new ArrayList<Hold>();
            Set<Integer> heights = new HashSet<Integer>();
            for (PlanHangs.Way way : hangs.ways(known.size())) {
                if (!linked && !heights.add(rounded(way.height))) {
                    continue;
                }
                long[] later = map.ladders[ladder].spans(way.height) ? landings.later(ladder, rounded(way.height)) : PlanTicks.none();
                if (later == null || PlanTicks.first(later) >= 0) {
                    out.add(new Hold(way, later));
                }
            }
            known.add(out);
        }
        return known.get(ticks);
    }

    PlanCells hovered(PlanCells cells, double low, double high) {
        long[] free = high - low > SAME ? map.free(low, high) : null;
        PlanCells open = free == null ? cells : within(cells, free);
        if (open == null) {
            return null;
        }
        double distance = Math.min(cells.speed + AIR_PUSH, HANGING_REACH);
        PlanCells out = moved(open, distance, distance * DRAG, low);
        out.drift = null;
        return free == null ? out : within(out, free);
    }

    static final class Swing {
        final double y;
        final double motion;
        final PlanCells after;
        PlanCells held;

        Swing(double y, double motion, PlanCells after, PlanCells held) {
            this.y = y;
            this.motion = motion;
            this.after = after;
            this.held = held;
        }
    }

    Swing swung(Map<Integer, Swing> swings, int ladder, int presses, int ticks) {
        int key = presses | 1 << ticks;
        Swing known = swings.get(key);
        if (known == null) {
            int last = ticks - 1;
            Swing before = swung(swings, ladder, presses & (1 << last) - 1, last);
            boolean sneaks = (presses >> last & 1) != 0;
            double move = PlanHangs.move(before.motion, sneaks);
            PlanCells after = before.held == null ? null : crept(before.held, before.y, before.y + move, sneaks ? AIR_PUSH * SNEAKING : AIR_PUSH, HANGING_REACH);
            known = new Swing(before.y + move, falling(move), after, within(after, map.columns[ladder]));
            swings.put(key, known);
        }
        return known;
    }

    private void swim(Leg leg, int index, PlanCells from, int tick, double height, double motion, int limit) {
        if (leg.climb != null && known(map.ladders.length + index, 0, tick, height + Math.round((motion + MOST_FALL) * HEIGHTS) * HEIGHT_SPAN, from)) {
            return;
        }
        PlanPool pool = map.pools[index];
        PlanCells wide = moved(from, from.speed / (1.0 - PlanPool.DRAG) + SWUM, 0.0, height);
        PlanPool.Kick[][] kicks = pool.kicksByWall(map.ladders, height, motion);
        for (int i = 0; i < kicks.length; i++) {
            int wall = pool.walls[i];
            if (kicks[i].length == 0 || within(wide, map.strips[wall]) == null) {
                continue;
            }
            boolean back = turnsBack(leg, map.ladders[wall]);
            for (PlanPool.Kick kick : kicks[i]) {
                Climb climb = new Climb(kick.wall, tick, kick.presses, tick + kick.ticks, PlanPool.height(kick.y), NEVER);
                if (climb.touch > limit || kick.ticks < TURNING && back || !landings.expects(climb)) {
                    continue;
                }
                PlanCells cells = linked ? swum(pool, kick, from, height, motion) : new PlanCells(0, 0, 0, 0);
                if (cells != null) {
                    cells.height = kick.y;
                    landings.touch(leg, climb, cells);
                }
            }
        }
    }

    private boolean turnsBack(Leg leg, PlanLadder wall) {
        if (!wall.dry()) {
            return false;
        }
        boolean alongZ = wall.normalX != 0;
        if (leg.climb != null) {
            PlanLadder left = map.ladders[leg.climb.ladder];
            double[] along = left.tangent();
            return (left.normalX != 0) == alongZ ? wall.behind(along[0], along[1]) : wall.behind(left.wall, left.wall);
        }
        if (leg.from < 0) {
            return false;
        }
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        for (double[] r : map.surfaces[leg.from].rects) {
            low = Math.min(low, r[alongZ ? 2 : 0]);
            high = Math.max(high, r[alongZ ? 3 : 1]);
        }
        return wall.behind(low, high);
    }

    private static boolean beside(PlanLadder wall, PlanCells before, PlanCells after, double feet) {
        PlanDrift at = wall.normalX != 0 ? before.drift : after.drift;
        if (at == null) {
            return true;
        }
        double[] whole = wall.wholeAt(feet);
        return wall.normalX != 0 ? at.north < whole[1] && at.south > whole[0] : at.west < whole[1] && at.east > whole[0];
    }

    private PlanCells swum(PlanPool pool, PlanPool.Kick kick, PlanCells from, double height, double motion) {
        PlanCells cells = from;
        double y = height;
        double vy = motion;
        for (int n = 0; n < kick.ticks && cells != null; n++) {
            double v = settled(vy) + (kick.presses >> n & 1) * PlanPool.LIFT;
            PlanCells before = within(cells, pool.outer);
            cells = drifted(before, y, y + v);
            y += v;
            vy = PlanPool.sinking(v);
            if (n == kick.ticks - 1) {
                cells = within(cells, map.strips[kick.wall]);
                cells = pool.blocksKick(y, v) ? without(cells, pool.core) : cells;
                cells = cells != null && beside(map.ladders[kick.wall], before, cells, y) ? cells : null;
            }
        }
        return cells;
    }

    private void surge(Leg leg, int index, Climb held, PlanCells from, int tick, double height, int limit) {
        PlanPool pool = map.pools[index];
        List<Stroke> now = new ArrayList<Stroke>();
        now.add(new Stroke(from, height, PlanPool.KICK, 0, 0));
        for (int n = 0; n < MOST_SURGES && tick + n < limit && !now.isEmpty(); n++) {
            Map<List<Long>, Stroke> next = new LinkedHashMap<List<Long>, Stroke>();
            for (Stroke s : now) {
                for (int jump = 0; jump < 2; jump++) {
                    double v = settled(s.vy) + jump * PlanPool.LIFT;
                    double y = s.y + v;
                    PlanCells out = drifted(s.cells, s.y, y);
                    if (out == null) {
                        continue;
                    }
                    int presses = s.presses | jump << n;
                    PlanCells touching = map.ladders[held.ladder].touches(y) ? within(out, map.faces[held.ladder]) : null;
                    touching = pool.blocksKick(y, v) ? without(touching, pool.core) : touching;
                    if (touching != null && beside(map.ladders[held.ladder], s.cells, out, y)) {
                        add(next, new Stroke(touching, y, PlanPool.KICK, presses, s.kicks | 1 << n));
                    }
                    add(next, new Stroke(out, y, PlanPool.sinking(v), presses, s.kicks));
                }
            }
            now = new ArrayList<Stroke>();
            for (Stroke s : next.values()) {
                emerge(leg, index, held.until(tick + n + 1, s.presses, s.kicks), s, tick + n + 1, limit);
                PlanCells inside = pool.spans(s.y) ? within(s.cells, pool.outer) : null;
                if (inside != null) {
                    now.add(new Stroke(inside, s.y, s.vy, s.presses, s.kicks));
                }
            }
        }
    }

    private void emerge(Leg leg, int index, Climb held, Stroke s, int tick, int limit) {
        PlanPool pool = map.pools[index];
        PlanCells outside = pool.spans(s.y) ? without(s.cells, pool.inner) : s.cells;
        if (outside != null) {
            fly(leg.on(held), outside, tick, s.y, s.vy, 0.0, limit);
        }
    }

    private static void add(Map<List<Long>, Stroke> to, Stroke s) {
        List<Long> key = Arrays.asList(Math.round(s.y * HEIGHTS), Math.round(s.vy * HEIGHTS));
        Stroke known = to.putIfAbsent(key, new Stroke(s.cells.copy(), s.y, s.vy, s.presses, s.kicks));
        if (known != null) {
            known.cells.add(s.cells);
        }
    }

    private PlanCells drifted(PlanCells cells, double y, double nextY) {
        if (cells == null) {
            return null;
        }
        double distance = cells.speed + PlanPool.PUSH;
        PlanCells open = within(cells, map.free(Math.min(y, nextY), Math.max(y, nextY) + WindowScene.BODY));
        return open == null ? null : travelled(open, distance, distance * PlanPool.DRAG, nextY, nextY, nextY + WindowScene.BODY);
    }

    private boolean climb(Leg leg, Climb held, PlanCells from, int tick, double height, int limit) {
        if (!landings.touch(leg, held, from) || known(held.ladder, 2, tick, height, from)) {
            return false;
        }
        PlanLadder ladder = map.ladders[held.ladder];
        if (ladder.wet()) {
            emerge(leg, ladder.pool, held.until(tick, 0, 0), new Stroke(from, height, PlanPool.KICK, 0, 0), tick, limit);
            PlanCells inside = map.pools[ladder.pool].spans(height) ? within(from, map.pools[ladder.pool].outer) : null;
            if (inside != null) {
                surge(leg, ladder.pool, held, inside, tick, height, limit);
            }
            return true;
        }
        rise(leg, held, held.ladder, from, tick, height, limit);
        return true;
    }

    private void rise(Leg leg, Climb held, int face, PlanCells from, int tick, double height, int limit) {
        PlanCells cells = from;
        double y = height;
        int turns = 0;
        for (int t = tick; cells != null && t < limit; t++) {
            boolean ends = !map.ladders[face].spans(y + CLIMB);
            if (ends || t - tick < EARLY_RELEASES || map.topBetween(y + falling(CLIMB), y + PEAK)) {
                drop(leg.on(held.until(t)), cells, t, y, limit);
            }
            if (t + PlanSlack.TICKS < limit) {
                PlanSlack.leave(this, leg, held, face, cells, t, y, limit);
            }
            PlanCells next = crept(cells, y, y + CLIMB, AIR_PUSH, SLIDE);
            y += CLIMB;
            for (int i = 0; TURNS && i < map.ladders.length && held.turn < 0; i++) {
                PlanCells corner = i != face && map.ladders[i].besides(map.ladders[face]) && map.ladders[i].spans(y) ? within(next, map.strips[i]) : null;
                if (corner != null && turns++ % TURN_STEP == 0) {
                    rise(leg, held.turning(i, t + 1), i, corner, t + 1, y, limit);
                }
            }
            if (ends) {
                return;
            }
            cells = within(next, map.strips[face]);
        }
    }

    void drop(Leg leg, PlanCells cells, int tick, double height, int limit) {
        if (!landings.falls(leg, cells, tick, height)) {
            fly(leg, cells, tick, height, CLIMB, 0.0, limit);
        }
    }

    private int rounded(double height) {
        return rounded(height, map.lowest);
    }

    static int rounded(double height, double lowest) {
        return (int) Math.round((height - lowest + DEPTH) * SAME_HEIGHTS);
    }

    private boolean known(int ladder, int phase, int tick, double height, PlanCells cells) {
        if (linked) {
            return false;
        }
        long key = ((ladder * PHASES + phase) * 1000L + tick) * 100_000_000L + rounded(height);
        PlanCells before = climbed.get(key);
        if (before != null && cells.inside(before)) {
            return true;
        }
        if (before == null) {
            climbed.put(key, cells.copy());
        } else {
            before.add(cells);
        }
        return false;
    }

    PlanCells crept(PlanCells cells, double y, double nextY, double push, double most) {
        double distance = Math.min(cells.speed + push, most);
        PlanCells open = within(cells, map.free(Math.min(y, nextY), Math.max(y, nextY) + WindowScene.BODY));
        if (open == null) {
            return null;
        }
        PlanCells out = moved(open, distance, distance * DRAG, nextY, map.free(nextY, nextY + WindowScene.BODY));
        if (out != null) {
            out.drift = null;
        }
        return out;
    }

    PlanCells under(PlanCells cells, double y, double feet) {
        return without(within(cells, map.free(y, feet + WindowScene.BODY)), map.free(y, feet + WindowScene.BODY + LID));
    }

    PlanCells landing(PlanCells cells, int surface, double y, double distance, double speed) {
        double top = map.surfaces[surface].height;
        PlanCells on = within(standing(cells, surface), map.free(top, y + WindowScene.BODY));
        PlanCells out = on == null ? null : travelled(on, distance, speed, top, top, top + WindowScene.BODY);
        return map.surfaces[surface].bouncy ? slowed(out, 0.0) : out;
    }

    static double bounce(double vy) {
        return vy < -BOUNCE ? (-vy - GRAVITY) * VERTICAL_DRAG : 0.0;
    }

    private void bump(Leg leg, PlanCells cells, int t, double y, double nextY, double distance, double speed, int limit) {
        for (double feet : map.ceilingsBetween(y, nextY)) {
            PlanCells below = under(cells, y, feet);
            if (below == null) {
                continue;
            }
            below = travelled(below, distance, speed, feet, feet, feet + WindowScene.BODY);
            fly(leg.under(feet), below, t + 1, feet, RESTING, 0.0, limit);
        }
    }

    private void lift(Leg leg, PlanCells cells, int t, double y, double nextY, double distance, double speed) {
        for (PlanLift lift : map.lifts) {
            PlanCells out = landings.wants(lift.onto, t + 1) && lift.fits(map.surfaces, y, nextY) ? PlanLift.forward(this, lift, cells, y, distance, speed) : null;
            if (out != null) {
                landings.land(leg.over(lift.floor), lift.onto, t + 1, out, 0.0);
            }
        }
    }

    private void land(Leg leg, PlanCells cells, int t, double y, double nextY, double vy, double distance, double speed, boolean leaving) {
        for (int s : map.landings(y, nextY, leaving)) {
            PlanCells out = landings.wants(s, t + 1) ? landing(cells, s, y, distance, speed) : null;
            if (out != null) {
                landings.land(leg, s, t + 1, out, map.surfaces[s].bouncy ? bounce(vy) : 0.0);
            }
        }
    }
}
