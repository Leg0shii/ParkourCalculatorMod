package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class PlanPress {

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    static final boolean ONE_FLIGHT = !"false".equals(System.getProperty("pkc.plan.pressOneFlight"));
    private static final boolean BEYOND = !"false".equals(System.getProperty("pkc.plan.pressBeyond"));
    private static final boolean PARTS = !"false".equals(System.getProperty("pkc.plan.pressParts"));
    private static final boolean FROM_HIT = !"false".equals(System.getProperty("pkc.plan.pressFromHit"));
    private static final double SAME = 1.0e-7;
    private static final int LATEST = 3;
    private static final int LONGEST = 3;
    private static final int MOST = 3;
    private static final double LATE_WORK = 300.0;
    private static final boolean PRESSES_LATE = !"false".equals(System.getProperty("pkc.plan.pressesLate"));
    private static final boolean AIMS = !"false".equals(System.getProperty("pkc.plan.pressAims"));
    private static final double ASIDE = 0.7;
    private static final double AHEAD = 1.2;
    private static final double INSIDE = 0.05;
    private static final boolean AT_LANDING = !"false".equals(System.getProperty("pkc.plan.landingWalls"));

    static final class Start {
        final double[] headings;
        final double miss;
        final WindowSides.Side side;
        boolean late;

        Start(double[] headings, double miss, WindowSides.Side side) {
            this.side = side;
            this.headings = headings;
            this.miss = miss;
        }
    }

    private final WindowDescent descent;
    private final WindowRollout rollout;
    private final PlanOdds later;
    private boolean others;

    PlanPress(WindowDescent descent, PlanOdds later) {
        this.descent = descent;
        this.later = later;
        rollout = descent.rollout;
    }

    List<Start> starts(PlanCandidate c, double[] free, double below) {
        return starts(c, free, below, null);
    }

    List<Start> lateStarts(PlanCandidate c, double[] free, double below, WindowSides.Side also) {
        return starts(c, free, below, also, true);
    }

    List<Start> starts(PlanCandidate c, double[] free, double below, WindowSides.Side also) {
        return starts(c, free, below, also, false);
    }

    List<Start> otherStarts(PlanCandidate c, double[] free, WindowSides.Side floor, boolean late) {
        others = true;
        try {
            return starts(c, free, Double.MAX_VALUE, floor, late);
        } finally {
            others = false;
        }
    }

    private List<Start> starts(PlanCandidate c, double[] free, double below, WindowSides.Side also, boolean late) {
        List<Start> out = new ArrayList<Start>();
        if (late && (!PRESSES_LATE || !later.worth(0.0))) {
            return out;
        }
        long began = work();
        descent.against(also);
        if (!descent.play(c.plan, free) || rollout.length != c.ticks) {
            descent.against(null);
            return out;
        }
        boolean[] ground = new boolean[c.ticks + 1];
        double[] heights = new double[c.ticks + 1];
        int[] stands = new int[c.ticks + 1];
        for (int t = 0; t <= c.ticks; t++) {
            ground[t] = rollout.states[t].onGround;
            heights[t] = rollout.states[t].posY;
            stands[t] = t == c.ticks ? -1 : rollout.standsOn[t] >= 0 ? rollout.standsOn[t] : rollout.landsLowOn[t];
        }
        try {
            List<Flight> flights = new ArrayList<Flight>();
            int first = c.held == null ? 0 : c.held.release;
            for (int t = first; t < c.ticks; t++) {
                if (!ground[t + 1] && (t == first || ground[t]) || AT_LANDING && t == first && !ground[t]) {
                    int end = t + 1;
                    while (end < c.ticks && !ground[end]) {
                        end++;
                    }
                    for (int[] side : SIDES) {
                        if (others && also.faces(side)) {
                            continue;
                        }
                        Flight flight = new Flight(side, t, end, heights[AT_LANDING ? end : end - 1], stands[end - 1]);
                        press(c, free, flight, Math.min(end, t + LATEST), below, also, out);
                        flights.add(flight);
                    }
                }
            }
            if (late) {
                out.clear();
                for (Flight flight : flights) {
                    if (flight.goesOn) {
                        flight.late = true;
                        press(c, free, flight, flight.end, below, also, out);
                    }
                    if (AIMS && flight.tried == 0) {
                        aim(c, free, flight, below, also, out);
                    }
                }
                later.tell(0.0, false, Math.max(1.0, (work() - began) / LATE_WORK));
            }
        } finally {
            descent.against(null);
        }
        out.sort(Comparator.comparingDouble(s -> s.miss));
        return out.size() > MOST ? out.subList(0, MOST) : out;
    }

    private long work() {
        return rollout.ticks + descent.math.work();
    }

    private static final class Flight {
        final int[] side;
        final int end;
        final int leave;
        final double height;
        final int floor;
        int from;
        int before = -1;
        int tried;
        boolean goesOn = true;
        boolean late;

        Flight(int[] side, int leave, int end, double height, int floor) {
            this.floor = floor;
            this.height = height;
            this.side = side;
            this.from = leave;
            this.leave = leave;
            this.end = end;
        }
    }

    private void press(PlanCandidate c, double[] free, Flight flight, int to, double below, WindowSides.Side also, List<Start> out) {
        int[] side = flight.side;
        int end = flight.end;
        double into = Angles.deg(Math.atan2(-side[0], side[1]));
        int last = AT_LANDING ? end : end - 1;
        while (flight.from < to && flight.tried < LATEST) {
            int from = flight.from++;
            double[] headings = free.clone();
            Arrays.fill(headings, from, end, into);
            descent.against(null);
            rollout.realWalls = true;
            descent.play(c.plan, headings);
            rollout.realWalls = false;
            int reached = Math.min(last, rollout.reached());
            int hit = from + 1;
            while (hit <= reached && !stops(rollout.states[hit], side)) {
                hit++;
            }
            if (hit > reached) {
                flight.goesOn = PRESSES_LATE && (reached < last || passesOver(from, last, flight.height));
                if (flight.goesOn && flight.late) {
                    continue;
                }
                return;
            }
            if (hit == flight.before) {
                continue;
            }
            flight.before = hit;
            flight.tried++;
            FastPlayer p = rollout.states[hit];
            int first = !ONE_FLIGHT ? 0 : FROM_HIT ? hit : flight.leave + 1;
            int until = !ONE_FLIGHT ? Integer.MAX_VALUE : BEYOND && flight.floor >= 0 && beyond(c.plan.contact(flight.floor).rects, side, p) ? end - 2 : end;
            WindowSides.Side wall = side[0] != 0 ? WindowSides.joined(side[0] > 0 ? 0 : 1, p.posX, also, first, until)
                    : WindowSides.joined(side[1] > 0 ? 2 : 3, p.posZ, also, first, until);
            if (wall == also) {
                flight.goesOn = false;
                return;
            }
            descent.against(wall);
            pressed(c, free, headings, flight, hit, wall, below, out);
            Arrays.fill(headings, from, end, into);
        }
    }

    private void pressed(PlanCandidate c, double[] free, double[] into, Flight flight, int hit, WindowSides.Side wall, double below, List<Start> out) {
        for (int off = hit; off == hit || off < Math.min(flight.end, hit + LONGEST); off++) {
            double[] headings = into.clone();
            System.arraycopy(free, off, headings, off, flight.end - off);
            if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                double[] start = descent.relaxQuickly(c.plan, headings, null);
                if (start != null && descent.relaxedMiss < below) {
                    Start press = new Start(start, descent.relaxedMiss, wall);
                    press.late = flight.late;
                    out.add(press);
                }
            }
        }
    }

    private void aim(PlanCandidate c, double[] free, Flight flight, double below, WindowSides.Side also, List<Start> out) {
        descent.against(also);
        if (!descent.play(c.plan, free)) {
            return;
        }
        double[] nearest = null;
        for (int t = flight.leave + 1; t <= Math.min(flight.end, rollout.length); t++) {
            nearest = nearest(rollout.states[t], flight, nearest);
        }
        if (nearest == null) {
            return;
        }
        int[] side = flight.side;
        FastPlayer from = rollout.states[flight.leave];
        double into = Angles.deg(Math.atan2(from.posX - nearest[1], nearest[2] - from.posZ));
        WindowSides.Side wall = side[0] != 0 ? WindowSides.joined(side[0] > 0 ? 0 : 1, nearest[1], also, flight.leave + 1, flight.end)
                : WindowSides.joined(side[1] > 0 ? 2 : 3, nearest[2], also, flight.leave + 1, flight.end);
        if (wall == also) {
            return;
        }
        double[] headings = free.clone();
        Arrays.fill(headings, flight.leave, flight.end, into);
        descent.against(wall);
        if (!descent.play(c.plan, headings)) {
            return;
        }
        int hit = flight.leave + 1;
        while (hit <= rollout.length && hit <= flight.end && !stops(rollout.states[hit], side)) {
            hit++;
        }
        if (hit <= rollout.length && hit <= flight.end) {
            flight.late = true;
            pressed(c, free, headings, flight, hit, wall, below, out);
        }
    }

    private double[] nearest(FastPlayer p, Flight flight, double[] best) {
        int[] side = flight.side;
        boolean alongX = side[0] != 0;
        int sign = side[0] + side[1];
        double front = alongX ? p.posX : p.posZ;
        double across = alongX ? p.posZ : p.posX;
        for (int x = WindowScene.floor(p.posX) - 1; x <= WindowScene.floor(p.posX) + 1; x++) {
            for (int z = WindowScene.floor(p.posZ) - 1; z <= WindowScene.floor(p.posZ) + 1; z++) {
                for (int y = WindowScene.floor(p.posY) - 1; y <= WindowScene.floor(p.posY + WindowScene.BODY); y++) {
                    BlockKind kind = rollout.scene.real.at(x, y, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        if (y + kind.boxes[6 * i + 1] >= p.posY + WindowScene.BODY || y + kind.boxes[6 * i + 4] <= Math.max(p.posY, flight.height + PlanReach.SAME)) {
                            continue;
                        }
                        double face = alongX ? x + kind.boxes[6 * i + (sign > 0 ? 0 : 3)] : z + kind.boxes[6 * i + (sign > 0 ? 2 : 5)];
                        double low = (alongX ? z + kind.boxes[6 * i + 2] : x + kind.boxes[6 * i]) - WindowScene.HALF_WIDTH + INSIDE;
                        double high = (alongX ? z + kind.boxes[6 * i + 5] : x + kind.boxes[6 * i + 3]) + WindowScene.HALF_WIDTH - INSIDE;
                        double stop = face - sign * WindowScene.HALF_WIDTH;
                        double ahead = Math.abs(stop - front);
                        double aside = Math.max(0.0, Math.max(low - across, across - high));
                        double away = Far.of(ahead, aside);
                        if (ahead <= AHEAD && aside <= ASIDE && (best == null || away < best[0])) {
                            double to = Math.max(low, Math.min(high, across));
                            best = new double[]{away, alongX ? stop : to, alongX ? to : stop};
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean beyond(List<double[]> floor, int[] side, FastPlayer p) {
        int across = side[0] != 0 ? 0 : 2;
        int sign = side[0] + side[1];
        double wall = side[0] != 0 ? p.posX : p.posZ;
        boolean past = false;
        for (double[] r : floor) {
            double near = sign * ((sign > 0 ? r[across] : r[across + 1]) - wall);
            double far = sign * ((sign > 0 ? r[across + 1] : r[across]) - wall);
            if (near < -SAME && (!PARTS || far > -SAME)) {
                return false;
            }
            past |= near >= -SAME;
        }
        return past || !PARTS;
    }

    private boolean passesOver(int from, int last, double height) {
        double floor = height + PlanReach.SAME;
        for (int t = from + 1; t <= last; t++) {
            FastPlayer p = rollout.states[t];
            for (int x = WindowScene.floor(p.posX - WindowScene.HALF_WIDTH); x <= WindowScene.floor(p.posX + WindowScene.HALF_WIDTH); x++) {
                for (int z = WindowScene.floor(p.posZ - WindowScene.HALF_WIDTH); z <= WindowScene.floor(p.posZ + WindowScene.HALF_WIDTH); z++) {
                    if (standsUnder(p, x, z, floor)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean standsUnder(FastPlayer p, int x, int z, double floor) {
        for (int y = WindowScene.floor(floor) - 1; y <= WindowScene.floor(p.posY); y++) {
            BlockKind kind = rollout.scene.real.at(x, y, z);
            for (int i = 0; i < kind.boxCount; i++) {
                double top = y + kind.boxes[6 * i + 4];
                boolean under = kind.boxes[6 * i] + x < p.posX + WindowScene.HALF_WIDTH && kind.boxes[6 * i + 3] + x > p.posX - WindowScene.HALF_WIDTH
                        && kind.boxes[6 * i + 2] + z < p.posZ + WindowScene.HALF_WIDTH && kind.boxes[6 * i + 5] + z > p.posZ - WindowScene.HALF_WIDTH;
                if (under && top > floor && top <= p.posY + PlanReach.SAME) {
                    return true;
                }
            }
        }
        return false;
    }

    void gained(Start start) {
        if (start.late) {
            later.gain(0.0);
        }
    }

    boolean solve(PlanCandidate c, Start start, int rounds) {
        descent.against(start.side);
        try {
            return descent.descend(c.plan, start.headings, rounds);
        } finally {
            descent.against(null);
        }
    }

    private static boolean stops(FastPlayer p, int[] side) {
        return p.collidedHorizontally && (side[0] != 0 ? p.motionX : p.motionZ) == 0.0;
    }
}
