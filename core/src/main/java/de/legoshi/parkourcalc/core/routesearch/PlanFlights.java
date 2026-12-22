package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

final class PlanFlights {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.sameFlights"));
    private static final long MOST_WORDS = Long.getLong("pkc.route.flightWords", 1_500_000L);
    private static final int OVERHEAD = 40;
    private static final PlanCells START = new PlanCells(0, 0, 0, 0);

    static final class Shelf {
        private final ConcurrentLinkedDeque<PlanFlights> idle = new ConcurrentLinkedDeque<PlanFlights>();

        PlanFlights take(PlanMap map) {
            PlanFlights out = idle.pollFirst();
            return out == null ? new PlanFlights(map) : out;
        }

        void put(PlanFlights flights) {
            idle.addFirst(flights);
        }
    }

    final PlanReach reach;
    private final PlanMap map;
    private Map<Key, Step> known = new HashMap<Key, Step>();
    private Map<Key, Step> older = new HashMap<Key, Step>();
    private long held;

    private PlanFlights(PlanMap map) {
        this.reach = new PlanReach(map, null, true, false);
        this.map = map;
    }

    private static final class Key {
        final PlanCells cells;
        final double height;
        final double motion;
        final double push;
        final double slip;
        final boolean climbed;
        final int hash;

        Key(PlanCells cells, double height, double motion, double push, double slip, boolean climbed) {
            this.cells = cells;
            this.height = height;
            this.motion = motion;
            this.push = push;
            this.slip = slip;
            this.climbed = climbed;
            this.hash = 31 * (31 * (31 * Arrays.hashCode(cells.bits) + Double.hashCode(height)) + Double.hashCode(motion)) + Double.hashCode(cells.speed) + 7 * cells.low + (climbed ? 3 : 0);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Key)) {
                return false;
            }
            Key o = (Key) other;
            return hash == o.hash && height == o.height && motion == o.motion && push == o.push && slip == o.slip && climbed == o.climbed && cells.same(o.cells);
        }
    }

    final class Step {
        final double y;
        final double motion;
        final double nextY;
        final double distance;
        final double speed;
        final boolean leaving;
        final PlanCells cells;
        private final boolean climbed;
        private boolean split;
        private PlanCells left;
        private Hang[] hangs;
        private boolean cleared;
        private PlanCells open;
        private Step next;
        private Map<Integer, PlanCells> landed;
        private Map<Integer, PlanCells> lifted;
        private List<PlanCells> bumped;
        private PlanCells[] beside;

        Step(PlanCells cells, double y, double motion, double push, double slip, boolean climbed) {
            this.cells = cells;
            this.y = y;
            this.motion = PlanReach.settled(motion);
            this.nextY = y + this.motion;
            this.leaving = push > 0.0;
            this.distance = cells == null ? 0.0 : cells.speed + (leaving ? push : PlanReach.AIR_PUSH);
            this.speed = distance * PlanReach.DRAG * (leaving ? slip : 1.0);
            this.climbed = climbed;
        }

        private void split() {
            if (split) {
                return;
            }
            split = true;
            left = cells;
            for (int i = 0; i < map.ladders.length && !climbed && !leaving; i++) {
                if (!map.ladders[i].spans(y)) {
                    continue;
                }
                PlanCells inside = reach.within(cells, map.columns[i]);
                if (inside == null) {
                    continue;
                }
                hangs = hangs == null ? new Hang[map.ladders.length] : hangs;
                hangs[i] = new Hang(i, inside, map.hangs(y, motion), y);
                left = motion < -PlanReach.SLIDE ? reach.without(left, map.columns[i]) : PlanReach.slowed(left, PlanReach.SLIDE);
            }
            held += size(left);
        }

        PlanCells left() {
            split();
            return left;
        }

        Hang hang(int ladder) {
            split();
            return hangs == null ? null : hangs[ladder];
        }

        PlanCells open() {
            if (!cleared) {
                cleared = true;
                open = reach.within(left(), map.free(Math.min(y, nextY), Math.max(y, nextY) + WindowScene.BODY));
                held += size(open);
            }
            return open;
        }

        Step next() {
            if (next == null) {
                next = new Step(reach.travelled(open(), distance, speed, nextY, nextY, nextY + WindowScene.BODY), nextY, PlanReach.falling(motion), 0.0, 1.0, climbed);
                held += size(next.cells);
            }
            return next;
        }

        PlanCells landed(int surface) {
            landed = landed == null ? new HashMap<Integer, PlanCells>() : landed;
            if (!landed.containsKey(surface)) {
                landed.put(surface, kept(reach.landing(left(), surface, y, distance, speed)));
            }
            return landed.get(surface);
        }

        PlanCells lifted(int at) {
            lifted = lifted == null ? new HashMap<Integer, PlanCells>() : lifted;
            if (!lifted.containsKey(at)) {
                lifted.put(at, kept(PlanLift.forward(reach, map.lifts[at], left(), y, distance, speed)));
            }
            return lifted.get(at);
        }

        PlanCells bumped(int at, double feet) {
            bumped = bumped == null ? new ArrayList<PlanCells>() : bumped;
            while (bumped.size() <= at) {
                PlanCells below = reach.under(left(), y, feet);
                bumped.add(kept(below == null ? null : reach.travelled(below, distance, speed, feet, feet, feet + WindowScene.BODY)));
            }
            return bumped.get(at);
        }

        PlanCells beside(int ladder) {
            if (cells == null) {
                return null;
            }
            beside = beside == null ? new PlanCells[map.ladders.length] : beside;
            if (beside[ladder] == null) {
                PlanCells touching = reach.within(cells, map.strips[ladder]);
                beside[ladder] = touching == null ? START : kept(touching);
            }
            return beside[ladder] == START ? null : beside[ladder];
        }
    }

    final class Hang {
        final int ladder;
        final PlanHangs ways;
        final Map<Integer, PlanReach.Swing> swings = new HashMap<Integer, PlanReach.Swing>();
        private final double height;
        private final List<PlanCells> inside = new ArrayList<PlanCells>();
        private final List<Boolean> touches = new ArrayList<Boolean>();
        private final Map<Integer, PlanCells> caught = new HashMap<Integer, PlanCells>();

        Hang(int ladder, PlanCells from, PlanHangs ways, double height) {
            this.ladder = ladder;
            this.ways = ways;
            this.height = height;
            this.inside.add(from);
            this.touches.add(false);
            this.swings.put(1, new PlanReach.Swing(ways.height, ways.motion, from, from));
        }

        boolean touches(int ticks) {
            while (touches.size() <= ticks) {
                PlanCells before = inside.get(inside.size() - 1);
                PlanCells after = before == null ? null : reach.hovered(before, height, ways.lowest(touches.size()) + WindowScene.BODY);
                touches.add(after != null && reach.within(after, map.strips[ladder]) != null);
                inside.add(kept(reach.within(after, map.columns[ladder])));
            }
            return touches.get(ticks);
        }

        boolean inside(int ticks) {
            touches(ticks);
            return inside.get(ticks) != null;
        }

        PlanCells caught(PlanHangs.Way way, int ticks) {
            int key = way.presses | 1 << ticks;
            if (!caught.containsKey(key)) {
                PlanCells out = kept(reach.within(reach.swung(swings, ladder, way.presses, ticks).after, map.strips[ladder]));
                if (out != null) {
                    out.height = way.height;
                }
                caught.put(key, out);
            }
            return caught.get(key);
        }
    }

    private static int size(PlanCells cells) {
        return OVERHEAD + (cells == null ? 0 : cells.bits.length);
    }

    private PlanCells kept(PlanCells cells) {
        held += 2 * size(cells);
        return cells;
    }

    Step from(PlanCells cells, double height, double motion, double push, double slip, boolean climbed) {
        Key key = new Key(cells, height, motion, push, slip, climbed);
        Step step = known.get(key);
        if (step == null) {
            if (held > MOST_WORDS) {
                older = known;
                known = new HashMap<Key, Step>();
                held = 0L;
            }
            step = older.get(key);
            PlanCells start = step == null ? cells.copy() : step.cells;
            if (step == null) {
                start.before = START;
                step = new Step(start, height, motion, push, slip, climbed);
            }
            known.put(new Key(start, height, motion, push, slip, climbed), step);
            held += 2 * size(start);
        }
        return step;
    }

    static PlanCells after(PlanCells from, PlanCells cells) {
        PlanCells out = cells.copy();
        PlanCells at = out;
        while (at.before != START) {
            at.before = at.before.linked();
            at = at.before;
        }
        at.before = from.before;
        return out;
    }
}
