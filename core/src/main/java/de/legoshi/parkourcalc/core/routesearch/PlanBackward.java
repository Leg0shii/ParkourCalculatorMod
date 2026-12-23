package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanBackward {

    private static final class Flight {
        final double[] from;
        final double[] to;
        final double[] distance;
        final int[][] landsOn;
        final PlanLift[][] lifts;
        final Flight[][] bumps;
        int earliest = Integer.MAX_VALUE;
        PlanCells[] now;
        PlanCells[] later;

        Flight(int ticks) {
            from = new double[ticks];
            to = new double[ticks];
            distance = new double[ticks];
            landsOn = new int[ticks][];
            lifts = new PlanLift[ticks][];
            bumps = new Flight[ticks][];
            now = new PlanCells[ticks + 1];
            later = new PlanCells[ticks + 1];
        }
    }

    private static final boolean LIDS = !"false".equals(System.getProperty("pkc.route.lids"));
    private static final double SPARE_SPILL = 2.0;
    static final int SPARE_TICKS = 6;

    private final PlanMap map;
    private final PlanBackward whole;
    private PlanClimbs.Ends basis;
    private final PlanReach reach;
    private final Map<List<Object>, Flight> flights = new HashMap<List<Object>, Flight>();
    private final List<Flight> ordered = new ArrayList<Flight>();
    private final List<PlanCells[]> layers = new ArrayList<PlanCells[]>();
    private final Map<Integer, PlanCells[][]> handed = new HashMap<Integer, PlanCells[][]>();
    private PlanClimbs climbs;
    private PlanClimbs.Ends ends;
    private int[][] climbing;
    private final Map<List<Object>, PlanCells> grabs = new HashMap<List<Object>, PlanCells>();
    private PlanCells[][] standing;
    private int horizon = -1;
    private double groundSpeed;
    private double airSpeed;

    PlanBackward(PlanMap map) {
        this(map, null);
    }

    PlanBackward(PlanMap map, PlanBackward whole) {
        this.map = map;
        this.whole = whole;
        this.reach = new PlanReach(map, null, false);
    }

    long work() {
        return reach.work();
    }

    void idle() {
        reach.idle();
    }

    PlanCells[][] upTo(int ticks, double speed, PlanCells[][] reached, PlanClimbs climbs) {
        if (whole == null ? ticks > horizon : basis != whole.ends) {
            this.climbs = climbs;
            basis = whole == null ? null : whole.ends;
            ends = climbs.ends(basis);
            restart(ticks, Math.max(speed, groundSpeed), reached);
        }
        while (layers.size() <= ticks) {
            layers.add(layers.isEmpty() ? goal() : layer(layers.size(), layers.get(layers.size() - 1)));
        }
        return handed.computeIfAbsent(ticks, k -> layers.subList(0, k + 1).toArray(new PlanCells[0][]));
    }

    private void restart(int ticks, double speed, PlanCells[][] reached) {
        groundSpeed = speed;
        horizon = whole == null ? Math.min(ticks + SPARE_TICKS, reached.length - 1) : whole.horizon;
        layers.clear();
        handed.clear();
        flights.clear();
        grabs.clear();
        ordered.clear();
        airSpeed = 0.0;
        for (PlanSurface s : map.surfaces) {
            airSpeed = Math.max(airSpeed, (speed + map.effects.push(s.slipperiness) + PlanReach.SPRINT_JUMP) * PlanReach.DRAG * s.slipperiness);
        }
        standing = new PlanCells[horizon + 1][map.surfaces.length];
        for (int s = 0; s < map.surfaces.length; s++) {
            PlanCells all = null;
            for (int t = 0; t <= horizon; t++) {
                if (reached[t][s] != null) {
                    if (all == null) {
                        start(flight(s, true), t);
                        start(flight(s, false), t);
                        all = reached[t][s].copy();
                    } else {
                        all = all.copy();
                        all.add(reached[t][s]);
                    }
                }
                standing[t][s] = all;
            }
        }
    }

    private static void start(Flight flight, int tick) {
        if (tick >= flight.earliest) {
            return;
        }
        flight.earliest = tick;
        for (int i = 0; i < flight.bumps.length; i++) {
            for (Flight fall : flight.bumps[i]) {
                start(fall, tick + i + 1);
            }
        }
    }

    private PlanCells[] goal() {
        PlanCells[] out = new PlanCells[map.surfaces.length];
        for (int s = 0; s < out.length; s++) {
            if (whole == null && map.goals[s] && standing[horizon][s] != null) {
                out[s] = spare(reach.within(standing[horizon][s], map.goalCells));
            }
        }
        return out;
    }

    private static PlanCells spare(PlanCells cells) {
        if (cells != null) {
            cells.spill = SPARE_SPILL;
        }
        return cells;
    }

    private PlanCells[] layer(int left, PlanCells[] later) {
        for (Flight f : ordered) {
            PlanCells[] swap = f.later;
            f.later = f.now;
            f.now = swap;
        }
        for (Flight f : ordered) {
            for (int i = 0; i < f.from.length; i++) {
                reach.back(f.now[i]);
                f.now[i] = f.earliest > horizon - left - i ? null : airborne(f, i, later);
            }
        }
        climbing = climbs.from(ends, later);
        PlanCells[] out = new PlanCells[later.length];
        for (int s = 0; s < out.length; s++) {
            out[s] = standing[horizon - left][s] == null ? null : standing(s, later, standing[horizon - left][s]);
        }
        return out;
    }

    private PlanCells standing(int surface, PlanCells[] later, PlanCells possible) {
        RunGroup.check();
        PlanSurface s = map.surfaces[surface];
        if (s.bouncy) {
            return spare(possible.copy());
        }
        PlanCells grabbing = null;
        for (int i = 0; climbing[surface] != null && i < map.ladders.length; i++) {
            if (climbing[surface][i] > 0) {
                if (!PlanClimbs.PLACES || map.ladders[i].wet()) {
                    return spare(possible.copy());
                }
                grabbing = joined(grabbing, grabs(s, i, climbing[surface][i]));
            }
        }
        double distance = groundSpeed + map.effects.push(s.slipperiness);
        PlanCells out = s.perch ? null : before(later[surface], distance);
        for (int other = 0; other < later.length; other++) {
            double up = map.surfaces[other].height - s.height;
            if (other != surface && !s.perch && !map.surfaces[other].perch && up > -Math.max(PlanReach.SAME, PlanMovesHeights.HELD) && up <= PlanReach.STEP) {
                out = reach.joined(out, spent(reach.within(later[other], map.support[other]), distance));
                if (layers.size() >= PlanVault.TICKS && PlanVault.fits(map, surface, other)) {
                    out = reach.joined(out, PlanVault.backward(reach, surface, other, layers.get(layers.size() - PlanVault.TICKS)[other], groundSpeed));
                }
            }
        }
        out = joined(out, s.perch ? null : PlanVault.twiceBackward(reach, surface, layers, groundSpeed));
        out = joined(out, flight(surface, true).now[0]);
        PlanCells walked = flight(surface, false).now[0];
        out = s.perch ? joined(out, walked) : reach.joined(out, reach.without(walked, map.solid[surface]));
        PlanCells all = joined(out, grabbing);
        PlanCells grips = all == null ? null : reach.gripping(surface, all);
        PlanCells left = reach.within(grips, possible);
        if (all != grips) {
            reach.back(grips);
        }
        reach.back(all);
        return left;
    }

    private PlanCells grabs(PlanSurface from, int ladder, int ticks) {
        return grabs.computeIfAbsent(Arrays.<Object>asList(from.slipperiness, ladder, ticks), k -> {
            double moved = groundSpeed + map.effects.push(from.slipperiness) + PlanReach.SPRINT_JUMP;
            double kept = moved * PlanReach.DRAG * from.slipperiness;
            double far = moved;
            for (int t = 1; t < ticks; t++) {
                moved = kept + PlanReach.AIR_PUSH;
                kept = moved * PlanReach.DRAG;
                far += moved;
            }
            return before(spare(map.strip(ladder, 0.0)), far);
        });
    }

    private PlanCells airborne(Flight f, int i, PlanCells[] later) {
        double y = f.from[i];
        double next = f.to[i];
        PlanCells out = spent(reach.within(f.later[i + 1], map.free(next, next + WindowScene.BODY)), f.distance[i]);
        out = reach.kept(out, map.free(Math.min(y, next), Math.max(y, next) + WindowScene.BODY));
        for (int s : f.landsOn[i]) {
            double top = map.surfaces[s].height;
            PlanCells on = spent(reach.within(later[s], map.free(top, top + WindowScene.BODY)), f.distance[i]);
            out = reach.joined(out, reach.kept(reach.kept(on, map.support[s]), map.free(top, y + WindowScene.BODY)));
        }
        for (PlanLift lift : f.lifts[i]) {
            out = reach.joined(out, PlanLift.backward(reach, lift, later[lift.onto], y, f.distance[i]));
        }
        for (Flight fall : f.bumps[i]) {
            double feet = fall.from[0];
            PlanCells under = spent(reach.within(fall.later[0], map.free(feet, feet + WindowScene.BODY)), f.distance[i]);
            boolean bumps = LIDS && feet > y + 2.0 * PlanReach.SAME;
            out = reach.joined(out, bumps ? reach.under(under, y, feet) : reach.within(under, map.free(y, feet + WindowScene.BODY)));
            reach.back(under);
        }
        return out;
    }

    private PlanCells spent(PlanCells cells, double distance) {
        return cells == null ? null : reach.movedOn(cells, distance, 0.0, 0.0);
    }

    private PlanCells before(PlanCells cells, double distance) {
        return cells == null ? null : reach.moved(cells, distance, 0.0, 0.0);
    }

    private static PlanCells joined(PlanCells a, PlanCells b) {
        if (a == null) {
            return b == null ? null : b.copy();
        }
        if (b != null) {
            a.add(b);
        }
        return a;
    }

    private Flight flight(int surface, boolean jumps) {
        PlanSurface s = map.surfaces[surface];
        double first = groundSpeed + map.effects.push(s.slipperiness) + (jumps ? PlanReach.SPRINT_JUMP : 0.0);
        return flight(Arrays.<Object>asList(s.height, s.slipperiness, jumps), s.height, jumps ? map.effects.jump : PlanReach.RESTING,
                first, first * PlanReach.DRAG * s.slipperiness, true);
    }

    private Flight fall(double feet) {
        double first = airSpeed + PlanReach.AIR_PUSH;
        return flight(Arrays.<Object>asList(feet), feet, PlanReach.RESTING, first, first * PlanReach.DRAG, false);
    }

    private Flight flight(List<Object> key, double height, double motion, double first, double speed, boolean leaves) {
        Flight known = flights.get(key);
        if (known != null) {
            return known;
        }
        List<double[]> steps = new ArrayList<double[]>();
        double y = height;
        double vy = motion;
        double distance = first;
        double kept = speed;
        while (y >= map.lowest - PlanReach.DEPTH && steps.size() < WindowRollout.MAX_TICKS) {
            vy = PlanReach.settled(vy);
            steps.add(new double[]{y, y + vy, distance, vy});
            y += vy;
            vy = PlanReach.falling(vy);
            distance = kept + PlanReach.AIR_PUSH;
            kept = distance * PlanReach.DRAG;
        }
        Flight out = new Flight(steps.size());
        flights.put(key, out);
        for (int i = 0; i < steps.size(); i++) {
            double[] step = steps.get(i);
            out.from[i] = step[0];
            out.to[i] = step[1];
            out.distance[i] = step[2];
            out.landsOn[i] = step[3] > 0.0 ? new int[0] : map.landings(step[0], step[1], leaves && i == 0);
            out.lifts[i] = step[3] > 0.0 || leaves && i == 0 ? new PlanLift[0] : map.liftsBetween(step[0], step[1]);
            double[] feet = step[3] > 0.0 ? map.ceilingsBetween(step[0], step[1]) : new double[0];
            boolean ducks = i == 0 && leaves && motion > 0.0 && map.keepsHeight(height, step[1]);
            out.bumps[i] = new Flight[feet.length + (ducks ? 1 : 0)];
            if (ducks) {
                out.bumps[i][feet.length] = fall(height);
            }
            for (int k = 0; k < feet.length; k++) {
                out.bumps[i][k] = fall(feet[k]);
            }
        }
        ordered.add(out);
        return out;
    }
}
