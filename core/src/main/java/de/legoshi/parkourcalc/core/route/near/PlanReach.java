package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PlanReach {

    static final int TURNING = 5;

    public static final class Leg {
        final int from;
        public final int leave;
        public final WindowContact.Exit exit;
        public final double roof;
        public final Climb climb;
        final Climb grab;
        public final int floor;
        public final long brushed;
        public final long sneaked;
        public final int rung;
        public Leg next;
        public int turns;

        public Leg(int from, int leave, WindowContact.Exit exit) {
            this(from, leave, exit, Double.NaN, null, null, PlanMap.NONE, 0L, 0L, PlanMap.NONE);
        }

        private Leg(int from, int leave, WindowContact.Exit exit, double roof, Climb climb, Climb grab, int floor, long brushed, long sneaked, int rung) {
            this.sneaked = sneaked;
            this.brushed = brushed;
            this.rung = rung;
            this.from = from;
            this.leave = leave;
            this.exit = exit;
            this.roof = roof;
            this.climb = climb;
            this.grab = grab;
            this.floor = floor;
        }

        public boolean plunges() {
            return PlanMovesPlunges.plunges(this);
        }

        public boolean bumped() {
            return !Double.isNaN(roof);
        }

        public Leg under(double feet) {
            return new Leg(from, leave, exit, feet, climb, grab, floor, brushed, sneaked, rung);
        }

        public Leg on(Climb climb) {
            return new Leg(from, leave, exit, roof, climb, grab, floor, brushed, sneaked, rung);
        }

        public Leg over(int floor) {
            return new Leg(from, leave, exit, roof, climb, grab, floor, brushed, sneaked, rung);
        }

        Leg into(Climb grab) {
            return new Leg(from, leave, exit, roof, climb, grab, floor, brushed, sneaked, rung);
        }

        public Leg brushing(int ladder, int tick) {
            return new Leg(from, leave, exit, roof, climb, grab, floor, brushed | 1L << tick, sneaked, ladder);
        }

        public Leg fallen(double roof, int ladder, int first, int ticks, int floor) {
            long mask = brushed;
            for (int t = first; t < first + ticks; t++) {
                mask |= 1L << t;
            }
            return new Leg(from, leave, exit, roof, climb, grab, floor, mask, sneaked, ticks > 0 ? ladder : rung);
        }

        public Leg sneaking(int ladder, int tick) {
            return new Leg(from, leave, exit, roof, climb, grab, floor, brushed | 1L << tick, sneaked | 1L << tick, ladder);
        }

        public Leg then(Leg next, int turns) {
            Leg out = new Leg(from, leave, exit, roof, climb, grab, floor, brushed, sneaked, rung);
            out.next = next;
            out.turns = turns;
            return out;
        }

        public Leg last() {
            return next == null ? this : next;
        }

        public boolean brushes(int tick) {
            return tick < Long.SIZE && (brushed >> tick & 1L) != 0L;
        }

        public boolean same(Leg o) {
            return brushed == o.brushed && sneaked == o.sneaked && rung == o.rung && from == o.from && leave == o.leave && exit == o.exit && Double.compare(roof, o.roof) == 0 && floor == o.floor
                    && turns == o.turns && (next == null ? o.next == null : o.next != null && next.same(o.next)) && (climb == null ? o.climb == null : o.climb != null && climb.same(o.climb));
        }
    }

    public static final class Climb {
        public final int ladder;
        public final int enter;
        public final int presses;
        public final int touch;
        public final int height;
        public final int release;
        public final int kicks;
        public final int beside;
        public final int turn;
        public final int slack;
        public final boolean across;
        public final int then;
        public final int thenTurn;

        public Climb(int ladder, int enter, int presses, int touch, int height, int release) {
            this(ladder, enter, presses, touch, height, release, 0, NEVER, NEVER, 0, false, NEVER, NEVER);
        }

        private Climb(int ladder, int enter, int presses, int touch, int height, int release, int kicks, int beside, int turn, int slack, boolean across, int then, int thenTurn) {
            this.then = then;
            this.thenTurn = thenTurn;
            this.across = across;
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
            return new Climb(ladder, enter, presses, touch, height, tick, kicks, beside, turn, slips() ? slack : 0, false, then, thenTurn);
        }

        Climb acrossAt(int tick) {
            return new Climb(ladder, enter, presses, touch, height, tick, kicks, beside, turn, slips() ? slack : 0, true, then, thenTurn);
        }

        public Climb turning(int beside, int tick) {
            return new Climb(ladder, enter, presses, touch, height, release, kicks, beside, tick, slack, false, NEVER, NEVER);
        }

        public Climb entering(int tick, int strokes) {
            return new Climb(ladder, tick, strokes, touch, height, release, kicks, beside, turn, slack, across, then, thenTurn);
        }

        Climb turningAgain(int then, int tick) {
            return new Climb(ladder, enter, presses, touch, height, release, kicks, beside, turn, slack, false, then, tick);
        }

        Climb slipping(int beside, int tick, int free) {
            return new Climb(ladder, enter, presses, touch, height, release, kicks, beside, tick, tick - free, false, NEVER, NEVER);
        }

        public boolean slips() {
            return slack > 0 && slack < turn;
        }

        Climb slackAt(int tick) {
            return new Climb(ladder, enter, presses, touch, height, tick + PlanSlack.TICKS, kicks, beside, turn, tick + 1, false, then, thenTurn);
        }

        public boolean same(Climb o) {
            return ladder == o.ladder && enter == o.enter && presses == o.presses && touch == o.touch && kicks == o.kicks && beside == o.beside && turn == o.turn && slack == o.slack && across == o.across && then == o.then && thenTurn == o.thenTurn;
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

    public interface Landings {
        default boolean sharesTouch() {
            return false;
        }

        default boolean bindsTouchToLeave() {
            return false;
        }

        default boolean keepsLanded() {
            return true;
        }

        default boolean tells(Leg leg, int ladder, int touch, int height) {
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

        default boolean falls(PlanReach reach, Leg leg, PlanCells cells, int tick, double height, double motion) {
            return false;
        }

        default boolean had(Leg leg, Climb climb) {
            return false;
        }

        default void plunging(boolean on) {
        }

        default void catches(PlanAcross.Catches caught, int tick, int limit) {
        }

        default boolean over() {
            return false;
        }

        boolean touch(Leg leg, Climb climb, PlanCells cells);

        void land(Leg leg, int surface, int tick, PlanCells cells, double bounce);
    }

    public static final double BOUNCE = 0.1;
    static final double BOUNCES = 1.0e6;
    private static final long PHASES = 64L;
    static final double DEPTH = 0.1;
    private static final double GRAVITY = 0.08;
    private static final int THINNEST = 6;
    private static final int CELLS_NEAR = 3;
    private static final double VERTICAL_DRAG = 0.9800000190734863;
    public static final double RESTING = -GRAVITY * VERTICAL_DRAG;
    public static final double SPRINT_JUMP = 0.2;
    public static final double AIR_PUSH = 0.026;
    public static final double DRAG = 0.91;
    private static final double STILL = 0.005;
    public static final double STEP = 0.6;
    static final double ROUNDING = 0.5;
    public static final double SAME = 1.0e-6;
    private static final double LID = 2.0e-3;
    public static final double SLIDE = 0.15F;
    private static final double HANGING_REACH = SLIDE * Math.sqrt(2.0);
    private static final double SNEAKING = 0.416;
    public static final int NEVER = -1;
    private static final int MOST_SURGES = 3;
    private static final int STEADY_SURGES = 6;
    private static final double SWUM = 2.6;
    private static final double MOST_FALL = 4.0;
    private static final double HEIGHT_SPAN = 60.0;
    private static final int EARLY_RELEASES = 6;
    static final int TURN_STEP = 2;
    private static final int ACROSS_TICKS = PlanAcross.TICKS_HELD;
    private static final int COARSE = 20;
    public static final double CLIMB = falling(0.2);
    private static final double LATE = 2 * CLIMB;
    static final double PEAK = CLIMB + falling(CLIMB) + SAME;
    private static final double HEIGHTS = 50.0;
    private static final double SAME_HEIGHTS = 1000.0;
    private static final int WORDS_PER_TICK = 2000;


    final PlanMap map;
    final Landings landings;
    private final boolean linked;
    private final int words;
    private PlanRoom room;
    private long[] scratch;
    public boolean catchesUp;
    public boolean onward;
    private final Map<PlanHangs, List<List<List<Hold>>>> holds = new IdentityHashMap<PlanHangs, List<List<List<Hold>>>>();
    private PlanQuickGrow grow;
    private final PlanCells blank = new PlanCells(0, 0, 0, 0);
    private final Map<List<Object>, BitSet> hung = new HashMap<List<Object>, BitSet>();
    private final PlanKeyed<PlanCells> climbed = new PlanKeyed<PlanCells>();
    private long touched;
    List<Flight> aloft;

    public PlanReach(PlanMap map, Landings landings, boolean linked) {
        this.map = map;
        this.landings = landings;
        this.linked = linked;
        this.words = map.words;
    }

    private void wake() {
        if (room == null) {
            room = map.rooms().take();
            scratch = room.scratch;
            grow = room.grow;
        }
    }

    public void back(PlanCells cells) {
        if (cells != null && !cells.leads) {
            wake();
            room.back(cells);
        }
    }

    void freed(PlanCells cells) {
        if (aloft == null) {
            back(cells);
        }
    }

    PlanCells copied(PlanCells cells) {
        wake();
        return room.copy(cells);
    }

    PlanCells kept(PlanCells spent, long[] mask) {
        PlanCells out = within(spent, mask);
        back(spent);
        return out;
    }

    PlanCells kept(PlanCells spent, PlanCells spot) {
        PlanCells out = on(spent, spot);
        back(spent);
        return out;
    }

    PlanCells movedOn(PlanCells spent, double distance, double speed, double height) {
        PlanCells out = moved(spent, distance, speed, height);
        back(spent);
        return out;
    }

    PlanCells joined(PlanCells all, PlanCells spent) {
        if (all == null) {
            return spent;
        }
        if (spent != null) {
            wake();
            all.add(spent, room);
            back(spent);
        }
        return all;
    }

    public void idle() {
        if (room != null) {
            map.rooms().back(room);
            room = null;
            scratch = null;
            grow = null;
        }
    }

    void rest() {
        if (room != null && !linked) {
            climbed.each(room::back);
            climbed.clear();
        }
        holds.clear();
        idle();
    }

    public long work() {
        return touched / WORDS_PER_TICK;
    }

    public static double settled(double motion) {
        return Math.abs(motion) < STILL ? 0.0 : motion;
    }

    public static double falling(double motion) {
        return (motion - GRAVITY) * VERTICAL_DRAG;
    }

    public PlanCells within(PlanCells cells, long[] mask) {
        return cells == null ? null : both(cells, mask, 0L);
    }

    PlanCells without(PlanCells cells, long[] mask) {
        return cells == null ? null : both(cells, mask, -1L);
    }

    public PlanCells within(PlanCells cells, PlanCells mask) {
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

    PlanCells on(PlanCells cells, PlanCells spot) {
        if (cells == null) {
            return null;
        }
        int low = Math.max(cells.low, spot.low);
        int high = Math.min(cells.high, spot.high);
        int west = Math.max(cells.west, spot.west);
        int east = Math.min(cells.east, spot.east);
        long whole = cells.size();
        if (low > high || west > east) {
            touched += whole;
            return null;
        }
        touched += whole - (high - low + 1L) * (east - west + 1L);
        return cut(cells, low, high, west, east, spot.bits, spot.row(low) + west, spot.width(), 0L);
    }

    public PlanCells off(PlanCells cells, PlanCells spot) {
        if (cells == null) {
            return null;
        }
        wake();
        System.arraycopy(cells.bits, 0, scratch, 0, cells.size());
        int west = Math.max(cells.west, spot.west);
        int east = Math.min(cells.east, spot.east);
        for (int z = Math.max(cells.low, spot.low); z <= Math.min(cells.high, spot.high); z++) {
            int here = cells.row(z);
            int there = spot.row(z);
            for (int w = west; w <= east; w++) {
                scratch[here + w] &= ~spot.bits[there + w];
            }
        }
        return trimmed(cells, cells.low, cells.high, cells.west, cells.east);
    }

    private PlanCells both(PlanCells cells, long[] mask, long flip) {
        return cut(cells, cells.low, cells.high, cells.west, cells.east, mask, cells.low * words + cells.west, words, flip);
    }

    private PlanCells cut(PlanCells cells, int low, int high, int west, int east, long[] mask, int start, int step, long flip) {
        wake();
        int width = east - west + 1;
        int from = (low - cells.low) * cells.width() + west - cells.west;
        int fromStep = cells.width();
        int n = 0;
        if (width == 1) {
            for (int a = from, b = start; n <= high - low; a += fromStep, b += step) {
                scratch[n++] = cells.bits[a] & (mask[b] ^ flip);
            }
        } else if (width <= 3) {
            long[] bits = cells.bits;
            long[] out = scratch;
            for (int z = low, a = from, b = start; z <= high; z++, a += fromStep, b += step, n += width) {
                out[n] = bits[a] & (mask[b] ^ flip);
                out[n + 1] = bits[a + 1] & (mask[b + 1] ^ flip);
                if (width == 3) {
                    out[n + 2] = bits[a + 2] & (mask[b + 2] ^ flip);
                }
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
        PlanCells out = room.cells(fromRow + low, fromRow + high, fromWord + west, fromWord + east);
        if (west == 0 && east == width - 1) {
            System.arraycopy(scratch, low * width, out.bits, 0, out.size());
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

    public PlanCells moved(PlanCells cells, double distance, double speed, double height) {
        return moved(cells, distance, speed, height, null);
    }

    PlanCells moved(PlanCells cells, double distance, double speed, double height, long[] mask) {
        wake();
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
        if (mask != null && radius > THINNEST) {
            connected(out, cells, mask);
        }
        out.speed = speed;
        out.spill = cover - radius;
        out.lag = PlanQuickGrow.lag(radius, cells.lag);
        out.height = height;
        out.before = linked ? cells : null;
        cells.leads |= linked;
        out.drift = drifting(cells, distance, speed, PlanDrift.ANY);
        return out;
    }

    private void connected(PlanCells out, PlanCells from, long[] mask) {
        PlanCells near = grow.grown(from, CELLS_NEAR, mask);
        if (near == null) {
            return;
        }
        int width = out.width();
        long[] in = new long[out.size()];
        boolean any = false;
        for (int z = Math.max(out.low, near.low); z <= Math.min(out.high, near.high); z++) {
            for (int w = Math.max(out.west, near.west); w <= Math.min(out.east, near.east); w++) {
                int at = out.row(z) + w;
                in[at] = near.bits[near.row(z) + w] & out.bits[at];
                any |= in[at] != 0L;
            }
        }
        back(near);
        if (!any) {
            return;
        }
        int height = in.length / width;
        boolean more = true;
        while (more) {
            more = false;
            for (int pass = 0; pass < 2; pass++) {
                for (int k = 0; k < height; k++) {
                    int row = (pass == 0 ? k : height - 1 - k) * width;
                    for (int w = 0; w < width; w++) {
                        long can = out.bits[row + w] & ~in[row + w];
                        if (can == 0L) {
                            continue;
                        }
                        long v = 0L;
                        for (int d = -width; d <= width; d += width) {
                            int r = row + d;
                            if (r < 0 || r >= in.length) {
                                continue;
                            }
                            long m = in[r + w];
                            v |= m | m << 1 | m >>> 1 | (w > 0 ? in[r + w - 1] >>> 63 : 0L) | (w < width - 1 ? in[r + w + 1] << 63 : 0L);
                        }
                        v &= can;
                        if (v != 0L) {
                            in[row + w] |= v;
                            more = true;
                        }
                    }
                }
            }
        }
        for (int i = 0; i < in.length; i++) {
            out.bits[i] = in[i];
        }
    }

    PlanCells standing(PlanCells cells, int surface) {
        PlanCells out = PlanRim.standing(this, map, cells, surface);
        if (out == null && cells != null && (cells.drift != null || catchesUp) && cells.spill > 0.0) {
            PlanCells caught = caughtUp(cells);
            out = caught == null ? null : PlanRim.standing(this, map, caught, surface);
            if (out != caught) {
                back(caught);
            }
        }
        if (out == null || out.drift == null) {
            return out;
        }
        PlanDrift drift = out.drift.inside(map.surfaces[surface].rects);
        if (drift == null) {
            if (out != cells) {
                back(out);
            }
            return null;
        }
        out.drift = drift;
        return out;
    }

    private PlanCells caughtUp(PlanCells cells) {
        wake();
        PlanCells out = grow.grown(cells, 1, null);
        if (out == null) {
            return null;
        }
        out.describe(cells);
        out.spill = Math.max(0.0, cells.spill - 1.0);
        PlanCells left = clipped(out, cells.drift);
        if (left != out) {
            back(out);
        }
        return left;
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

    public PlanCells travelled(PlanCells cells, double distance, double speed, double height, double from, double to) {
        long[] open = free(from, to);
        PlanCells wide = moved(cells, distance, speed, height, open);
        if (cells.drift == null || wide == null) {
            return wide;
        }
        PlanCells swept = clipped(wide, PlanDrift.joined(cells.drift, wide.drift));
        if (swept != wide) {
            back(wide);
        }
        if (swept == null) {
            return null;
        }
        int asked = distance <= 0.0 ? 0 : cells.drift.turning(Math.max(0.0, distance - cells.speed));
        PlanDrift drift = drifting(cells, distance, speed, walls(swept, open, asked));
        PlanCells out = clipped(swept, drift);
        if (out != swept) {
            back(swept);
        }
        if (out != null) {
            out.drift = drift;
        }
        return out;
    }


    private int walls(PlanCells cells, long[] open, int asked) {
        int found = 0;
        int width = cells.width();
        for (int z = cells.low, n = 0; asked != 0 && z <= cells.high; z++) {
            int at = z * words + cells.west;
            for (int w = 0; w < width; w++, at++) {
                long v = cells.bits[n++];
                if (v == 0L) {
                    continue;
                }
                int word = cells.west + w;
                long here = ~open[at];
                long next = here >>> 1 | (word < words - 1 ? ~open[at + 1] : 0L) << 63;
                long last = here << 1 | (word > 0 ? ~open[at - 1] : 0L) >>> 63;
                found |= (v & next) != 0L ? PlanDrift.EAST : 0;
                found |= (v & last) != 0L ? PlanDrift.WEST : 0;
                found |= z < map.rows - 1 && (v & ~open[at + words]) != 0L ? PlanDrift.SOUTH : 0;
                found |= z > 0 && (v & ~open[at - words]) != 0L ? PlanDrift.NORTH : 0;
            }
            if ((found & asked) == asked) {
                break;
            }
        }
        touched += cells.size();
        return found;
    }

    private PlanCells clipped(PlanCells cells, PlanDrift drift) {
        if (cells == null || drift == null) {
            return cells;
        }
        double before = Math.min(0.0, cells.spill - 1.0);
        double behind = Math.max(0.0, 1.0 - cells.spill);
        int west = map.column(drift.west, before);
        int east = map.column(drift.east, behind);
        int north = Math.max(cells.low, map.row(drift.north, before));
        int south = Math.min(cells.high, map.row(drift.south, behind));
        if (north > south || west > east) {
            return null;
        }
        int width = cells.width();
        if (north == cells.low && south == cells.high && !cuts(cells, west, east)) {
            touched += cells.size();
            return cells;
        }
        wake();
        for (int z = north; z <= south; z++) {
            int row = cells.row(z);
            for (int w = cells.west; w <= cells.east; w++) {
                long mask = between(west - w * 64, east - w * 64);
                scratch[(z - north) * width + w - cells.west] = cells.bits[row + w] & mask;
            }
        }
        return trimmed(cells, north, south, cells.west, cells.east);
    }

    private static boolean cuts(PlanCells cells, int west, int east) {
        int width = cells.width();
        for (int w = 0; w < width; w++) {
            long gone = ~between(west - (cells.west + w) * 64, east - (cells.west + w) * 64);
            for (int i = w, size = cells.size(); gone != 0L && i < size; i += width) {
                if ((cells.bits[i] & gone) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    private PlanCells open(PlanCells cells, long[] mask) {
        int width = cells.width();
        for (int z = cells.low, n = 0; z <= cells.high; z++) {
            int at = z * words + cells.west;
            for (int w = 0; w < width; w++) {
                if ((cells.bits[n++] & ~mask[at + w]) != 0L) {
                    return both(cells, mask, 0L);
                }
            }
        }
        touched += cells.size();
        return cells;
    }

    private long[] free(double from, double to) {
        RunGroup.check();
        wake();
        int slot = slot(from, to);
        if (room.frees[slot] == null || room.freeFrom[slot] != from || room.freeTo[slot] != to) {
            room.frees[slot] = map.free(from, to);
            room.freeFrom[slot] = from;
            room.freeTo[slot] = to;
        }
        return room.frees[slot];
    }

    private int[] landings(double from, double to) {
        wake();
        int slot = slot(from, to);
        if (room.lands[slot] == null || room.landFrom[slot] != from || room.landTo[slot] != to) {
            room.lands[slot] = map.landings(from, to, false);
            room.landFrom[slot] = from;
            room.landTo[slot] = to;
        }
        return room.lands[slot];
    }

    private PlanLift[] lifts(double from, double to) {
        wake();
        int slot = slot(from, to);
        if (room.lifts[slot] == null || room.liftFrom[slot] != from || room.liftTo[slot] != to) {
            room.lifts[slot] = map.liftsBetween(from, to);
            room.liftFrom[slot] = from;
            room.liftTo[slot] = to;
        }
        return room.lifts[slot];
    }

    private static int slot(double from, double to) {
        long mixed = (Double.doubleToRawLongBits(from) * 31L + Double.doubleToRawLongBits(to)) * 0x9E3779B97F4A7C15L;
        return (int) (mixed >>> 64 - PlanRoom.SLOT_BITS);
    }

    private static long between(int from, int to) {
        if (from > 63 || to < 0) {
            return 0L;
        }
        return -1L << Math.max(0, from) & -1L >>> 63 - Math.min(63, to);
    }

    public void start(int limit) {
        Leg leg = new Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP);
        if (map.held != null) {
            climb(leg, map.held, map.origin(), 0, map.origin.posY, limit);
        } else {
            fly(leg, map.origin(), 0, map.origin.posY, map.origin.motionY, 0.0, limit);
        }
    }

    public void climb(Climb at, double height, int limit) {
        climb(new Leg(PlanMap.NONE, 0, WindowContact.Exit.JUMP), new Climb(at.ladder, 0, 0, 0, at.height, NEVER), map.held(at.ladder, height), 0, height, limit);
    }

    public void bounce(int surface, int tick, PlanCells cells, double motion, int limit) {
        double push = map.effects.push(map.surfaces[surface].slipperiness);
        double height = map.surfaces[surface].height;
        fly(new Leg(surface, tick, WindowContact.Exit.JUMP), cells, tick, height, map.effects.jump, push + SPRINT_JUMP, limit);
        fly(new Leg(surface, tick, WindowContact.Exit.WALK), cells, tick, height, motion, push, limit);
    }

    PlanCells gripping(int surface, PlanCells cells) {
        return map.grip(surface) == null ? cells : within(cells, map.grip(surface));
    }

    public void leave(int surface, int tick, PlanCells from, int limit) {
        PlanCells cells = gripping(surface, from);
        if (cells == null) {
            return;
        }
        double height = map.surfaces[surface].height;
        double push = map.effects.push(map.surfaces[surface].slipperiness);
        fly(new Leg(surface, tick, WindowContact.Exit.JUMP), cells, tick, height, map.effects.jump, push + SPRINT_JUMP, limit);
        PlanCells edge = map.surfaces[surface].perch ? cells : !onward && tick == 0 && surface == map.start && map.standsFirmly() ? null : off(cells, map.solid[surface]);
        if (edge != null) {
            fly(new Leg(surface, tick, WindowContact.Exit.WALK), edge, tick, height, RESTING, push, limit);
        }
        if (map.surfaces[surface].perch) {
            if (aloft == null && cells != from) {
                back(cells);
            }
            return;
        }
        PlanVault.twice(this, landings, new Leg(surface, tick, WindowContact.Exit.JUMP), cells, limit);
        PlanCells on = standing(cells, surface);
        PlanCells off = on == null ? edge : off(edge, map.support[surface]);
        Leg step = new Leg(surface, tick, WindowContact.Exit.STEP);
        for (int other = 0; other < map.surfaces.length; other++) {
            double up = map.surfaces[other].height - height;
            if (other == surface || !map.keeps(other) || map.surfaces[other].perch || up < (off == null ? -SAME : -PlanMovesHeights.HELD) || up > STEP || !landings.wants(other, tick + 1) && !landings.wants(other, tick + PlanVault.TICKS)) {
                continue;
            }
            PlanCells vaulted = tick + PlanVault.TICKS <= limit && PlanVault.fits(map, surface, other) ? PlanVault.forward(this, surface, other, cells) : null;
            if (vaulted != null) {
                landings.land(new Leg(surface, tick, WindowContact.Exit.JUMP).over(PlanVault.LEG), other, tick + PlanVault.TICKS, vaulted, 0.0);
                if (!landings.keepsLanded()) {
                    back(vaulted);
                }
            }
            if (on != null && (up > SAME || PlanMovesGrips.changes(map, surface, other))) {
                step(step, on, other, push, tick);
            }
            if (off != null && up <= PlanMovesHeights.STEP_FROM_EDGE) {
                step(step, off, other, push, tick);
            }
        }
        if (off != edge) {
            back(off);
        }
        back(on);
        if (aloft == null) {
            if (edge != cells) {
                back(edge);
            }
            if (cells != from) {
                back(cells);
            }
        }
    }

    private void step(Leg leg, PlanCells from, int to, double push, int tick) {
        RunGroup.check();
        double height = map.surfaces[to].height;
        double distance = from.speed + push;
        PlanCells far = moved(from, distance, distance * DRAG * map.surfaces[leg.from].slipperiness, height);
        PlanCells there = standing(far, to);
        if (there != far) {
            back(far);
        }
        PlanCells out = kept(there, map.free(height, height + WindowScene.BODY));
        out = out != null && PlanMovesGrips.changes(map, leg.from, to) ? gripping(to, out) : out;
        if (out != null) {
            PlanMovesHovers.land(map, landings, leg, to, tick + 1, out, 0.0);
            if (!landings.keepsLanded()) {
                back(out);
            }
        }
    }

    public PlanCells stay(int surface, PlanCells from) {
        PlanCells cells = map.surfaces[surface].perch ? null : gripping(surface, from);
        if (cells == null) {
            return null;
        }
        double height = map.surfaces[surface].height;
        double distance = cells.speed + map.effects.push(map.surfaces[surface].slipperiness);
        double speed = distance * DRAG * map.surfaces[surface].slipperiness;
        speed = PlanMovesHovers.lifts(map, surface) ? Math.max(speed, (cells.speed + AIR_PUSH) * DRAG) : speed;
        PlanCells on = standing(cells, surface);
        PlanCells off = on == null ? cells : off(cells, map.support[surface]);
        PlanCells out = on == null ? null : travelled(map.surfaces[surface].bouncy ? slowed(on, 0.0) : on, distance, speed, height, height, height + WindowScene.BODY);
        PlanCells gone = off == null ? null : travelled(off, distance, speed, height, height, height + WindowScene.BODY);
        PlanCells back = standing(gone, surface);
        back(gone);
        back(on);
        if (off != cells) {
            back(off);
        }
        if (out == null) {
            out = back;
        } else if (back != null) {
            out.add(back);
            back(back);
        }
        PlanCells open = within(out, map.free(height, height + WindowScene.BODY));
        back(out);
        return open;
    }

    static final class Flight {
        final Leg leg;
        final int limit;
        PlanCells cells;
        int tick;
        double y;
        double vy;
        double first;
        boolean own;
        Object launch;

        private Flight(Leg leg, PlanCells from, int tick, double height, double motion, double push, int limit) {
            this.leg = leg;
            this.cells = from;
            this.tick = tick;
            this.y = height;
            this.vy = motion;
            this.first = push;
            this.limit = limit;
        }
    }

    public void fly(Leg leg, PlanCells from, int tick, double height, double motion, double push, int limit) {
        fly(new Flight(leg, from, tick, height, motion, push, limit));
    }

    private void glide(Leg leg, PlanCells own, int tick, double height, double motion, double push, int limit) {
        Flight flight = new Flight(leg, own, tick, height, motion, push, limit);
        flight.own = true;
        fly(flight);
    }

    private void fly(Flight flight) {
        if (aloft != null) {
            aloft.add(flight);
            return;
        }
        while (flies(flight)) {
            step(flight);
        }
        if (flight.own) {
            back(flight.cells);
        }
    }

    boolean flies(Flight f) {
        return f.cells != null && f.tick < f.limit && !landings.over() && (f.vy > 0.0 || f.y >= Math.max(deepest(f.leg), landings.lowest(f.tick + 1) - STEP));
    }

    void step(Flight f) {
        RunGroup.check();
        PlanCells cells = f.cells;
        PlanCells own = f.own ? cells : null;
        f.cells = null;
        int t = f.tick;
        double vy = settled(f.vy);
        if (f.first == 0.0) {
            PlanCells left = grab(f.leg, cells, t, f.y, vy, f.limit);
            if (left == null) {
                back(own);
                return;
            }
            if (left != cells) {
                back(own);
                own = left;
            }
            cells = left;
        }
        PlanCells whole = cells;
        double nextY = f.y + vy;
        double distance = cells.speed + (f.first > 0.0 ? f.first : AIR_PUSH);
        double speed = distance * DRAG * (f.first > 0.0 ? map.surfaces[f.leg.from].slipperiness : 1.0);
        if (vy > 0.0) {
            if (!f.leg.bumped()) {
                bump(f.leg, cells, t, f.y, nextY, distance, speed, f.limit);
                if (f.first > 0.0) {
                    duck(f.leg, cells, t, f.y, nextY, distance, speed, f.limit);
                }
            }
            cells = cells == null ? null : open(cells, free(f.y, nextY + WindowScene.BODY));
        } else {
            land(f.leg, cells, t, f.y, nextY, vy, distance, speed, f.first > 0.0);
            if (f.first == 0.0 && PlanMovesHopLifts.lifts(f.leg.floor)) {
                lift(f.leg, cells, t, f.y, nextY, distance, speed);
            }
            cells = cells == null ? null : open(cells, free(nextY, f.y + WindowScene.BODY));
        }
        if (cells != whole) {
            back(own);
            own = cells;
        }
        if (cells == null) {
            return;
        }
        cells = travelled(cells, distance, speed, nextY, nextY, nextY + WindowScene.BODY);
        back(own);
        f.own = true;
        f.cells = cells;
        f.tick = t + 1;
        f.y = nextY;
        f.vy = falling(vy);
        f.first = 0.0;
        touchWalls(f.leg, cells, t + 1, nextY, f.limit);
    }

    private void touchWalls(Leg leg, PlanCells cells, int tick, double height, int limit) {
        for (int i = 0; i < map.ladders.length && (leg.climb == null || crosses(leg) || leaves(leg)); i++) {
            if (free(leg, i) && !map.ladders[i].wet() && map.ladders[i].spans(height) && landings.wants(PlanOrders.ladder(i), tick)) {
                touchWall(leg, i, cells, tick, height, limit);
            }
        }
    }

    private void touchWall(Leg leg, int ladder, PlanCells cells, int tick, double height, int limit) {
        PlanCells touching = on(cells, map.strips[ladder]);
        int rounded = rounded(height, crosses(leg));
        if (touching == null) {
            return;
        }
        boolean rose = (linked || !landings.tells(leg, ladder, tick, rounded)) && climb(leg, new Climb(ladder, tick, 0, tick, rounded, NEVER), touching, tick, height, limit);
        if (landings.sharesTouch() && (!rose || aloft == null)) {
            back(touching);
        }
    }

    private boolean crosses(Leg leg) {
        return leg.climb != null && !map.ladders[leg.climb.ladder].wet();
    }

    private boolean leaves(Leg leg) {
        return leg.climb != null && map.ladders[leg.climb.ladder].wet();
    }

    private boolean free(Leg leg, int ladder) {
        return leg.climb == null || map.ladders[leg.climb.ladder].wet() || !map.ladders[leg.climb.ladder].sameColumn(map.ladders[ladder]);
    }

    boolean meetsLadder(Leg leg, PlanCells cells, int i, double low, double high) {
        PlanLadder ladder = map.ladders[i];
        return (crosses(leg) || leaves(leg)) && !ladder.wet() && free(leg, i) && low < ladder.high + 1 && high >= ladder.low;
    }

    private boolean across(int face, int tick, double y) {
        PlanLadder from = map.ladders[face];
        for (int i = 0; i < map.ladders.length; i++) {
            PlanLadder ladder = map.ladders[i];
            int ticks = ladder.wet() || ladder.sameColumn(from) ? PlanMap.NONE : PlanAcross.ticks(from, ladder);
            if (ticks > 0 && y + PlanAcross.fallen(ticks) >= ladder.low && landings.wants(PlanOrders.ladder(i), tick + ticks)) {
                return true;
            }
        }
        return false;
    }

    double deepest(Leg leg) {
        if (leg.climb != null && leg.climb.across) {
            return map.lowestBeside(leg.climb.ladder);
        }
        return (leg.climb == null && leg.from < 0 ? map.bottom : map.lowest) - DEPTH;
    }

    private PlanCells grab(Leg leg, PlanCells cells, int t, double y, double vy, int limit) {
        if (leg.brushes(t)) {
            return cells;
        }
        PlanCells left = cells;
        boolean crosses = crosses(leg);
        for (int i = 0; i < map.ladders.length; i++) {
            if (!free(leg, i) || map.ladders[i].wet() || !map.ladders[i].spans(y)) {
                continue;
            }
            PlanCells caught = catchesUp && cells.spill > 0.0 ? caughtUp(cells) : null;
            PlanCells inside = on(caught == null ? cells : caught, map.columns[i]);
            back(caught);
            if (inside == null) {
                continue;
            }
            if (landings.wants(PlanOrders.ladder(i), t + 1) && !PlanMovesRungs.repeats(map, leg, map.ladders[i])) {
                hang(leg, i, inside, t, y, vy, limit);
            }
            if (!crosses && vy < -SLIDE) {
                brush(leg, i, inside, t, y, limit);
                PlanCells rest = off(left, map.columns[i]);
                if (left != cells) {
                    back(left);
                }
                left = rest;
            } else if (!crosses) {
                PlanCells slowed = slowed(left, SLIDE);
                if (left != cells && left != slowed) {
                    back(left);
                }
                left = slowed;
            }
            back(inside);
        }
        for (int i = 0; i < map.pools.length; i++) {
            PlanPool pool = map.pools[i];
            if (!pool.spans(y) || leg.climb != null && map.ladders[leg.climb.ladder].pool == i) {
                continue;
            }
            PlanCells inside = within(cells, pool.outer);
            if (inside != null) {
                swim(leg, i, inside, reached(i, inside), t, y, vy, limit);
                PlanMovesPlunges.fall(this, leg, i, inside, t, y, vy, limit);
                back(inside);
                PlanCells last = left;
                left = without(last, pool.inner);
                if (last != cells) {
                    back(last);
                }
            }
        }
        return left;
    }

    private void brush(Leg leg, int ladder, PlanCells inside, int tick, double height, int limit) {
        boolean holds = PlanMovesSneaks.over(this, leg, tick, height);
        if (!holds && !PlanMovesRungs.asks(map, leg, tick, map.ladders[ladder], height) || leg.rung >= 0 && !map.ladders[leg.rung].sameColumn(map.ladders[ladder])) {
            return;
        }
        for (int i = 0; i < ladder; i++) {
            if (!map.ladders[i].wet() && map.ladders[i].sameColumn(map.ladders[ladder]) && map.ladders[i].spans(height)) {
                return;
            }
        }
        if (holds) {
            PlanMovesSneaks.hold(this, leg, ladder, inside, tick, height, limit);
        }
        Flight slowed = new Flight(leg.brushing(ladder, tick), inside, tick, height, -SLIDE, 0.0, limit);
        step(slowed);
        if (aloft != null) {
            aloft.add(slowed);
            return;
        }
        while (flies(slowed)) {
            step(slowed);
        }
        if (slowed.own) {
            back(slowed.cells);
        }
    }

    private void hang(Leg leg, int ladder, PlanCells from, int tick, double height, double motion, int limit) {
        if (leg.climb != null && known(ladder, 0, tick, height, from)) {
            return;
        }
        PlanHangs hangs = map.hangs(height, motion);
        boolean crosses = crosses(leg);
        int left = limit - tick;
        int last = Math.min(left, crosses ? ACROSS_TICKS : PlanHangs.MOST_TICKS);
        List<List<Hold>> wanted = holds(ladder, hangs, last, crosses);
        while (last > 0 && none(wanted.get(last), left - last)) {
            last--;
        }
        boolean bound = landings.bindsTouchToLeave();
        BitSet at = linked ? null : told(leg.climb != null, ladder, hangs, bound ? leg.leave : -1, tick, bound ? leg.from : PlanMap.NONE);
        BitSet by = linked || bound ? at : told(leg.climb != null, ladder, hangs, tick - leg.leave, PlanMap.NONE, leg.from);
        while (at != null && last > 0 && (at.get(last) && by.get(last) || none(wanted.get(last), left - last))) {
            last--;
        }
        if (last > 0) {
            hangs(leg, ladder, hangs, wanted, last, from, tick, height, at, by, limit);
        }
    }

    private void hangs(Leg leg, int ladder, PlanHangs hangs, List<List<Hold>> wanted, int last, PlanCells from, int tick, double height, BitSet at, BitSet by, int limit) {
        PlanCells cells = from;
        Map<Integer, Swing> swings = linked ? new HashMap<Integer, Swing>() : null;
        if (linked) {
            swings.put(1, new Swing(hangs.height, hangs.motion, from, from));
        }
        for (int n = 1; n <= last && cells != null; n++) {
            PlanCells held = cells;
            cells = hovered(held, height, hangs.lowest(n) + WindowScene.BODY);
            if (held != from) {
                back(held);
            }
            PlanCells touching = none(wanted.get(n), limit - tick - n) || at != null && at.get(n) && by.get(n) ? null : on(cells, map.strips[ladder]);
            if (touching != null) {
                boolean ends = caught(leg, ladder, wanted.get(n), touching, swings, tick, n, limit);
                if (ends && at != null) {
                    at.set(n);
                    by.set(n);
                }
                if (at != null && landings.sharesTouch() && (ends || aloft == null)) {
                    back(touching);
                }
            }
            PlanCells hovered = cells;
            cells = on(hovered, map.columns[ladder]);
            back(hovered);
        }
        if (cells != from) {
            back(cells);
        }
        for (Swing swing : linked ? swings.values() : Collections.<Swing>emptyList()) {
            if (swing.after != from) {
                back(swing.after);
                back(swing.held);
            }
        }
    }

    private boolean caught(Leg leg, int ladder, List<Hold> holds, PlanCells touching, Map<Integer, Swing> swings, int tick, int ticks, int limit) {
        boolean ends = true;
        int left = limit - tick - ticks;
        int last = holds.size() - 1;
        while (!holds.get(last).open(left)) {
            last--;
        }
        for (int i = 0; i <= last; i++) {
            if (!holds.get(i).open(left)) {
                continue;
            }
            PlanHangs.Way way = holds.get(i).way;
            double high = holds.get(i).height;
            int height = rounded(high, crosses(leg));
            if (!linked && landings.tells(leg, ladder, tick + ticks, height)) {
                continue;
            }
            Climb climb = new Climb(ladder, tick, way.presses, tick + ticks, height, NEVER);
            if (linked && landings.had(leg, climb)) {
                continue;
            }
            PlanCells caught = linked ? on(swung(swings, ladder, way.presses, ticks).after, map.strips[ladder]) : i == last || landings.sharesTouch() ? touching : touching.copy();
            if (caught != null) {
                caught.height = high;
                boolean rose = climb(leg, climb, caught, tick + ticks, high, limit);
                ends &= !rose;
                if (linked && landings.sharesTouch() && (!rose || aloft == null)) {
                    back(caught);
                }
            }
        }
        return ends;
    }

    private static boolean none(List<Hold> holds, int left) {
        for (int i = 0; i < holds.size(); i++) {
            if (holds.get(i).open(left)) {
                return false;
            }
        }
        return true;
    }

    private BitSet told(boolean climbs, int ladder, PlanHangs hangs, int flown, int tick, int from) {
        return hung.computeIfAbsent(Arrays.<Object>asList(climbs, ladder, hangs, flown, tick, from), k -> new BitSet());
    }

    private static final List<Hold> NO_HOLDS = new ArrayList<Hold>(0);

    private static final class Hold {
        final PlanHangs.Way way;
        final double height;
        final long[] later;

        Hold(PlanHangs.Way way, double height, long[] later) {
            this.way = way;
            this.height = height;
            this.later = later;
        }

        boolean open(int left) {
            return later == null || PlanTicks.has(later, left);
        }
    }

    private List<List<Hold>> holds(int ladder, PlanHangs hangs, int most, boolean crosses) {
        List<List<List<Hold>>> all = holds.get(hangs);
        if (all == null) {
            all = new ArrayList<List<List<Hold>>>(Collections.<List<List<Hold>>>nCopies(2 * map.ladders.length, null));
            holds.put(hangs, all);
        }
        int key = crosses ? map.ladders.length + ladder : ladder;
        List<List<Hold>> known = all.get(key);
        if (known == null) {
            known = new ArrayList<List<Hold>>(most + 1);
            all.set(key, known);
        }
        while (known.size() <= most) {
            known.add(crosses && !linked ? apart(ladder, hangs, known.size()) : near(ladder, hangs, known.size(), crosses));
        }
        return known;
    }

    private List<Hold> apart(int ladder, PlanHangs hangs, int ticks) {
        List<Hold> out = new ArrayList<Hold>();
        for (PlanHangs.Way way : hangs.apart(ticks, map.zero)) {
            if (map.ladders[ladder].spans(way.height)) {
                out.add(new Hold(way, way.height, null));
            }
        }
        return out.isEmpty() ? NO_HOLDS : out;
    }

    private List<Hold> near(int ladder, PlanHangs hangs, int ticks, boolean crosses) {
        int[] places = linked ? hangs.every(ladder, ticks, map) : hangs.spanning(ladder, ticks, map);
        if (places.length == 0) {
            return NO_HOLDS;
        }
        List<Hold> out = new ArrayList<Hold>(places.length);
        for (int at : places) {
            PlanHangs.Way way = hangs.raised(ticks, at);
            near(ladder, way, hangs.height + way.height, crosses, out);
        }
        return out.isEmpty() ? NO_HOLDS : out;
    }

    private void near(int ladder, PlanHangs.Way way, double height, boolean crosses, List<Hold> out) {
        long[] later = landings.later(ladder, rounded(height, crosses));
        if (later == null || PlanTicks.first(later) >= 0) {
            out.add(new Hold(way, height, later));
        }
    }

    private PlanCells hovered(PlanCells cells, double low, double high) {
        return hovered(cells, high - low > SAME ? map.free(low, high) : null, low);
    }

    PlanCells hovered(PlanCells cells, long[] free, double low) {
        PlanCells open = free == null ? cells : within(cells, free);
        if (open == null) {
            return null;
        }
        double distance = Math.min(cells.speed + AIR_PUSH, HANGING_REACH);
        PlanCells out = moved(open, distance, distance * DRAG, low);
        if (open != cells) {
            back(open);
        }
        out.drift = null;
        if (free == null) {
            return out;
        }
        PlanCells left = within(out, free);
        back(out);
        return left;
    }

    private static final class Swing {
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

    private Swing swung(Map<Integer, Swing> swings, int ladder, int presses, int ticks) {
        int key = presses | 1 << ticks;
        Swing known = swings.get(key);
        if (known == null) {
            int last = ticks - 1;
            Swing before = swung(swings, ladder, presses & (1 << last) - 1, last);
            boolean sneaks = (presses >> last & 1) != 0;
            double move = PlanHangs.move(before.motion, sneaks);
            PlanCells after = before.held == null ? null : crept(before.held, before.y, before.y + move, sneaks ? AIR_PUSH * SNEAKING : AIR_PUSH, HANGING_REACH);
            known = new Swing(before.y + move, falling(move), after, on(after, map.columns[ladder]));
            swings.put(key, known);
        }
        return known;
    }

    boolean[] reached(int index, PlanCells from) {
        wake();
        PlanPool pool = map.pools[index];
        int radius = (int) Math.floor(from.spill + (from.speed / (1.0 - PlanPool.DRAG) + SWUM) * PlanMap.PER_BLOCK);
        PlanCells[] near = pool.near(radius, map, grow);
        boolean[] out = new boolean[near.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = near[i] != null && meets(from, near[i]);
        }
        return out;
    }

    private boolean meets(PlanCells a, PlanCells b) {
        int low = Math.max(a.low, b.low);
        int high = Math.min(a.high, b.high);
        int west = Math.max(a.west, b.west);
        int east = Math.min(a.east, b.east);
        for (int z = low; z <= high; z++) {
            int here = a.row(z);
            int there = b.row(z);
            for (int w = west; w <= east; w++) {
                touched++;
                if ((a.bits[here + w] & b.bits[there + w]) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean[] turnedBack(Leg leg, PlanPool pool) {
        boolean[] out = new boolean[pool.walls.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = turnsBack(leg, map.ladders[pool.walls[i]]);
        }
        return out;
    }

    void swim(Leg leg, int index, PlanCells from, boolean[] reached, int tick, double height, double motion, int limit) {
        if (leg.climb != null && known(map.ladders.length + index, 0, tick, Math.round(height * HEIGHTS) / HEIGHTS + Math.round((motion + MOST_FALL) * HEIGHTS) * HEIGHT_SPAN, from)) {
            return;
        }
        PlanPool pool = map.pools[index];
        PlanPool.Kick[][] kicks = pool.kicksByWall(map.ladders, height, motion);
        for (int i = 0; i < kicks.length; i++) {
            int wall = pool.walls[i];
            if (kicks[i].length == 0 || !reached[i]) {
                continue;
            }
            boolean back = turnsBack(leg, map.ladders[wall]);
            for (PlanPool.Kick kick : kicks[i]) {
                int touch = tick + kick.ticks;
                int level = PlanPool.height(kick.y);
                if (touch > limit || kick.ticks < TURNING && back || !linked && landings.tells(leg, wall, touch, level)) {
                    continue;
                }
                Climb climb = new Climb(wall, tick, kick.presses, touch, level, NEVER);
                if (!landings.expects(climb)) {
                    continue;
                }
                PlanCells cells = linked ? swum(pool, kick, wall, from, height, motion) : landings.sharesTouch() ? blank : new PlanCells(0, 0, 0, 0);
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

    private PlanCells blocked(PlanCells cells, PlanPool pool, double y, double v) {
        if (cells == null || !pool.blocksKick(y, v)) {
            return cells;
        }
        PlanCells out = without(cells, pool.core);
        back(cells);
        return out;
    }

    private PlanCells swum(PlanPool pool, PlanPool.Kick kick, int wall, PlanCells from, double height, double motion) {
        PlanCells cells = from;
        double y = height;
        double vy = motion;
        for (int n = 0; n < kick.ticks && cells != null; n++) {
            double v = settled(vy) + (kick.presses >> n & 1) * PlanPool.LIFT;
            PlanCells before = within(cells, pool.outer);
            if (cells != from) {
                back(cells);
            }
            vy = PlanPool.sinking(pool.sinks(y, v) ? v : 0.0);
            v = pool.sunk(y, v);
            cells = drifted(before, y, y + v);
            y += v;
            if (n == kick.ticks - 1) {
                cells = cells == null ? null : kept(cells, map.strips[wall]);
                cells = blocked(cells, pool, y, v);
                if (cells != null && !beside(map.ladders[wall], before, cells, y)) {
                    back(cells);
                    cells = null;
                }
            }
            back(before);
        }
        return cells;
    }

    private void surge(Leg leg, int index, Climb held, PlanCells from, int tick, double height, int limit) {
        PlanPool pool = map.pools[index];
        List<Stroke> now = new ArrayList<Stroke>();
        now.add(new Stroke(from, height, PlanPool.KICK, 0, 0));
        for (int n = 0; n < STEADY_SURGES && tick + n < limit && !now.isEmpty(); n++) {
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
                    PlanCells touching = map.ladders[held.ladder].touches(y) ? on(out, map.faces[held.ladder]) : null;
                    touching = blocked(touching, pool, y, v);
                    if (touching != null && beside(map.ladders[held.ladder], s.cells, out, y)) {
                        add(next, new Stroke(touching, y, PlanPool.KICK, presses, s.kicks | 1 << n));
                    }
                    add(next, new Stroke(out, y, PlanPool.sinking(v), presses, s.kicks));
                    back(touching);
                    back(out);
                }
                if (s.cells != from) {
                    back(s.cells);
                }
            }
            now = new ArrayList<Stroke>();
            for (Stroke s : next.values()) {
                emerge(leg, index, held.until(tick + n + 1, s.presses, s.kicks), s, tick + n + 1, limit);
                boolean goesOn = n + 1 < MOST_SURGES || Integer.bitCount(s.kicks) >= n;
                PlanCells inside = goesOn && pool.spans(s.y) ? within(s.cells, pool.outer) : null;
                if (inside != null) {
                    now.add(new Stroke(inside, s.y, s.vy, s.presses, s.kicks));
                }
                freed(s.cells);
            }
        }
    }

    private void emerge(Leg leg, int index, Climb held, Stroke s, int tick, int limit) {
        PlanPool pool = map.pools[index];
        PlanCells outside = pool.spans(s.y) ? without(s.cells, pool.inner) : s.cells;
        if (outside != null) {
            drop(leg.on(held), outside, tick, s.y, s.vy, limit);
            if (outside != s.cells) {
                freed(outside);
            }
        }
    }

    private void add(Map<List<Long>, Stroke> to, Stroke s) {
        List<Long> key = Arrays.asList(Math.round(s.y * HEIGHTS), Math.round(s.vy * HEIGHTS));
        Stroke known = to.get(key);
        if (known != null) {
            known.cells.add(s.cells);
        } else {
            to.put(key, new Stroke(copied(s.cells), s.y, s.vy, s.presses, s.kicks));
        }
    }

    PlanCells drifted(PlanCells cells, double y, double nextY) {
        if (cells == null) {
            return null;
        }
        double distance = cells.speed + PlanPool.PUSH;
        PlanCells open = within(cells, map.free(Math.min(y, nextY), Math.max(y, nextY) + WindowScene.BODY));
        PlanCells out = open == null ? null : travelled(open, distance, distance * PlanPool.DRAG, nextY, nextY, nextY + WindowScene.BODY);
        back(open);
        return out;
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
                back(inside);
            }
            return true;
        }
        rise(leg, held, held.ladder, from, tick, height, limit);
        return true;
    }

    void rise(Leg leg, Climb held, int face, PlanCells from, int tick, double height, int limit) {
        PlanCells cells = from;
        double y = height;
        int turns = 0;
        int slips = 0;
        for (int t = tick; cells != null && t < limit && !landings.over(); t++) {
            boolean ends = !map.ladders[face].spans(y + CLIMB);
            if (ends || t - tick < EARLY_RELEASES || PlanMovesHalfway.leaves(t - tick) || map.topBetween(y + falling(CLIMB) - LATE, y + PEAK)) {
                drop(leg.on(held.until(t)), cells, t, y, limit);
            } else if (across(face, t, y)) {
                drop(leg.on(held.acrossAt(t)), cells, t, y, limit);
            }
            if (t + PlanSlack.TICKS < limit && !held.slips()) {
                PlanSlack.leave(this, leg, held, face, cells, t, y, limit);
            }
            PlanMovesSneaks.leave(this, leg, held, face, cells, t, y, limit);
            PlanCells next = crept(cells, y, y + CLIMB, AIR_PUSH, SLIDE);
            y += CLIMB;
            for (int i = 0; i < map.ladders.length && held.turn < 0; i++) {
                PlanCells corner = i != face && map.ladders[i].besides(map.ladders[face]) && map.ladders[i].spans(y) ? on(next, map.strips[i]) : null;
                if (corner != null && nears(held, i, t + 1) && turns++ % TURN_STEP == 0) {
                    rise(leg, held.turning(i, t + 1), i, corner, t + 1, y, limit);
                }
                freed(corner);
                if (next != null && i != face && map.ladders[i].besides(map.ladders[face])) {
                    slips = PlanMovesSlips.slip(this, leg, held, face, i, next, t + 1, y, limit, slips);
                }
            }
            if (PlanMovesTwice.turns(map, held, face)) {
                PlanMovesTwice.turn(this, leg, held, face, next, t + 1, y, limit);
            }
            if (cells != from) {
                freed(cells);
            }
            cells = ends ? null : on(next, map.strips[face]);
            back(next);
        }
        if (cells != from) {
            freed(cells);
        }
    }

    boolean nears(Climb held, int face, int tick) {
        boolean start = map.held != null && held.touch == 0 && held.ladder == map.held.ladder && held.height == map.held.height;
        return map.rare && !start || map.ladders[face].inReach(map.origin, tick);
    }

    void drop(Leg leg, PlanCells cells, int tick, double height, int limit) {
        drop(leg, cells, tick, height, CLIMB, limit);
    }

    void drop(Leg leg, PlanCells cells, int tick, double height, double motion, int limit) {
        if (!landings.falls(this, leg, cells, tick, height, motion)) {
            fly(leg, cells, tick, height, motion, 0.0, limit);
        }
    }

    private int rounded(double height) {
        return rounded(height, map);
    }

    private int rounded(double height, boolean crosses) {
        return crosses ? roughly(height, map) : rounded(height);
    }

    static int roughly(double height, PlanMap map) {
        return map.rough() ? rounded(height, map) : Math.round(rounded(height, map) / (float) COARSE) * COARSE;
    }

    static int grain(PlanMap map) {
        return map.rough() ? 1 : COARSE;
    }

    static int coarse(double height, double lowest) {
        return (int) Math.round((height - lowest) * HEIGHTS);
    }

    static double rough(double height, PlanMap map) {
        return Math.round((height - map.zero) * HEIGHTS) / HEIGHTS + map.zero;
    }

    public static int rounded(double height, PlanMap map) {
        return (int) Math.round((height - map.zero + DEPTH) * (map.rough() ? HEIGHTS : SAME_HEIGHTS));
    }

    public static double height(int rounded, PlanMap map) {
        return rounded / (map.rough() ? HEIGHTS : SAME_HEIGHTS) + map.zero - DEPTH;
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
            wake();
            climbed.put(key, room.copy(cells));
        } else {
            wake();
            before.add(cells, room);
        }
        return false;
    }

    public PlanCells crept(PlanCells cells, double y, double nextY, double push, double most) {
        double distance = Math.min(cells.speed + push, most);
        PlanCells open = within(cells, map.free(Math.min(y, nextY), Math.max(y, nextY) + WindowScene.BODY));
        if (open == null) {
            return null;
        }
        PlanCells out = moved(open, distance, distance * DRAG, nextY, map.free(nextY, nextY + WindowScene.BODY));
        back(open);
        if (out != null) {
            out.drift = null;
        }
        return out;
    }

    PlanCells under(PlanCells cells, double y, double feet) {
        PlanCells open = within(cells, map.free(y, feet + WindowScene.BODY));
        PlanCells out = without(open, map.free(y, feet + WindowScene.BODY + LID));
        back(open);
        return out;
    }

    PlanCells landing(PlanCells cells, int surface, double y, double distance, double speed) {
        double top = map.surfaces[surface].height;
        PlanCells standing = standing(cells, surface);
        if (standing == null) {
            return null;
        }
        PlanCells on = within(standing, map.free(top, y + WindowScene.BODY));
        back(standing);
        PlanCells out = on == null ? null : travelled(on, distance, speed, top, top, top + WindowScene.BODY);
        back(on);
        return map.surfaces[surface].bouncy ? slowed(out, 0.0) : out;
    }

    double bounce(int surface, double y, double vy) {
        return map.surfaces[surface].bouncy && vy < -BOUNCE ? Math.rint(map.ground.rules().slimeSpeed(vy, (map.surfaces[surface].height - y) / vy) * BOUNCES) / BOUNCES : 0.0;
    }

    private void bump(Leg leg, PlanCells cells, int t, double y, double nextY, double distance, double speed, int limit) {
        for (double feet : map.ceilingsBetween(y, nextY)) {
            PlanCells below = under(cells, y, feet);
            if (below == null) {
                continue;
            }
            PlanCells bumped = travelled(below, distance, speed, feet, feet, feet + WindowScene.BODY);
            back(below);
            below = bumped;
            glide(leg.under(feet), below, t + 1, feet, RESTING, 0.0, limit);
        }
    }

    private void duck(Leg leg, PlanCells cells, int t, double y, double nextY, double distance, double speed, int limit) {
        for (double feet : map.ceilingsBetween(y + 2.0 * SAME, nextY)) {
            PlanCells open = within(cells, map.free(y, nextY + WindowScene.BODY));
            PlanCells ahead = open == null ? null : travelled(open, distance, speed, y, y, y + WindowScene.BODY);
            back(open);
            PlanCells ducked = ahead == null ? null : under(ahead, y, feet);
            PlanCells past = PlanMovesDucks.past(this, ahead, ducked, distance);
            back(ahead);
            if (ducked == null) {
                continue;
            }
            glide(leg.under(feet).over(PlanHop.ROOF), ducked, t + 1, y, RESTING, 0.0, limit);
            if (past != null) {
                glide(leg.under(feet).over(PlanMovesDucks.PAST), past, t + 1, y, RESTING, 0.0, limit);
            }
        }
        for (int i = 0; i < map.hops.length; i++) {
            PlanCells past = map.hops[i].surface == leg.from ? map.hops[i].forward(this, cells, distance, speed) : null;
            if (past != null) {
                glide(leg.over(PlanHop.LEG - i), past, t + 1, y, RESTING, 0.0, limit);
            }
        }
    }

    private void lift(Leg leg, PlanCells cells, int t, double y, double nextY, double distance, double speed) {
        if (leg.climb != null && leg.climb.across) {
            return;
        }
        for (PlanLift lift : lifts(y, nextY)) {
            PlanCells out = landings.wants(lift.onto, t + 1) ? PlanLift.forward(this, lift, cells, y, distance, speed) : null;
            if (out != null) {
                landings.land(leg.over(PlanMovesHopLifts.onto(leg.floor, lift.floor)), lift.onto, t + 1, out, 0.0);
                if (!landings.keepsLanded()) {
                    back(out);
                }
            }
        }
    }

    private void land(Leg leg, PlanCells cells, int t, double y, double nextY, double vy, double distance, double speed, boolean leaving) {
        if (leg.climb != null && leg.climb.across) {
            return;
        }
        for (int s : leaving ? map.landings(y, nextY, true) : landings(y, nextY)) {
            PlanCells out = landings.wants(s, t + 1) ? landing(cells, s, y, distance, speed) : null;
            if (out != null) {
                PlanMovesHovers.land(map, landings, leaving && !map.surfaces[s].bouncy ? new Leg(leg.from, leg.leave, WindowContact.Exit.STEP) : leg, s, t + 1, out, bounce(s, y, vy));
                if (!landings.keepsLanded()) {
                    back(out);
                }
            }
        }
    }
}
