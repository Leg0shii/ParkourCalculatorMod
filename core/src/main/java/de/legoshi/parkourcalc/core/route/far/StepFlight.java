package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.hop.HopRunup;
import de.legoshi.parkourcalc.core.route.hop.HopShade;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

final class StepFlight {

    static final double RISE = falling(MovementRules.LADDER_CLIMB);
    static final double DROP = falling(0.0);
    private static final double RUN = 0.36;
    private static final double QUICKER = 0.11;
    private static final double RUN_PUSH = 0.13;
    private static final double GRIP = 0.6 * MovementRules.AIR_DRAG;
    private static final double SWIM = 0.02;
    private static final double SINKS = 0.12;
    private static final double SWUM = 0.2;
    private static final double EDGE = 1.0e-7;
    private static final double SPARE = 0.02;
    private static final double KICK = 0.3;
    static final double LEAP = 0.04;
    static final double DIPS = 0.35;
    private static final double DRIFTS = 0.14;
    private static final double HIGHEST = 0.45;
    private static final double STEADY = 0.15;
    private static final int CARRIED = 8;
    private static final int LONGEST = 64;

    private static final class Leg {
        private final StepPatch cells;
        private double y;
        private double vy;
        private double speed;
        private double drag;
        private double share = 1.0;
        private double lead;
        private int slides;
        private double far;
        private int steps;
        private int tick;
        private boolean runs;
        private boolean wet;
        private boolean swims;
        private double least = Double.NEGATIVE_INFINITY;

        private Leg(StepPatch cells) {
            this.cells = cells;
        }

        private Leg with(StepPatch cells) {
            Leg out = new Leg(cells);
            out.y = y;
            out.vy = vy;
            out.speed = speed;
            out.drag = drag;
            out.slides = slides;
            out.share = share;
            out.lead = lead;
            out.far = far;
            out.steps = steps;
            out.tick = tick;
            out.runs = runs;
            out.wet = wet;
            out.swims = swims;
            out.least = least;
            return out;
        }
    }

    private final StepLand land;
    private final StepBlocks blocks;
    private final StepLand.Node from;
    private final double[][] rects;
    private final double run;
    private final double push;
    private final Deque<Leg> due = new ArrayDeque<Leg>();
    private final Map<StepLand.Node, Integer> bathed = new HashMap<StepLand.Node, Integer>();
    private boolean carried;

    StepFlight(StepLand land, StepLand.Node from, double[][] rects) {
        this.land = land;
        this.blocks = land.blocks;
        this.from = from;
        this.rects = rects;
        this.run = running(land.pace);
        this.push = RUN_PUSH * land.pace;
    }

    static double running(double pace) {
        return RUN + QUICKER * Math.max(0.0, pace - 1.0);
    }

    static int needs(double gap, double pace) {
        double far = SPARE;
        double speed = running(pace) + RUN_PUSH * pace + MovementRules.SPRINT_JUMP_PUSH;
        double drag = GRIP;
        int ticks = 0;
        while (far < gap) {
            far += speed;
            speed = speed * drag + MovementRules.SPRINT_AIR_PUSH;
            drag = MovementRules.AIR_DRAG;
            ticks++;
        }
        return ticks;
    }

    static double kicks(StepLand.Node pool, StepLand.Node next) {
        if (next == null) {
            return Double.NEGATIVE_INFINITY;
        }
        double y = next.height - (next.dips() ? DIPS : next.swims() ? 1.0 : 0.0);
        double vy = KICK + LEAP;
        double far = MovementRules.HALF_WIDTH;
        for (int tick = 0; far < HopRects.gap(pool.region, HopRects.hull(next.rects)) || vy > 0.0; tick++) {
            y -= vy;
            vy = falling(vy);
            far += DRIFTS;
        }
        return Math.min(y, pool.height + HIGHEST);
    }

    static boolean reaches(FastPlayer kicked, StepLand.Node next) {
        return kicked.posY + apex(kicked.motionY + LEAP) >= next.height - (next.dips() ? next.deep + StepBlocks.WET : next.swims() ? StepBlocks.WET : 0.0);
    }

    static double falling(double vy) {
        return (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    }

    static double apex(double vy) {
        double out = 0.0;
        for (double up = vy; up > 0.0; up = falling(up)) {
            out += up;
        }
        return out;
    }

    void walks(StepPatch cells, double y) {
        Leg leg = new Leg(cells);
        leg.y = y;
        leg.vy = DROP;
        leg.runs = true;
        leg.speed = run + push;
        leg.drag = GRIP;
        leg.tick = 1;
        flies(leg);
    }

    void jumps(StepPatch cells, double y, double jump) {
        Leg leg = new Leg(cells);
        leg.y = y;
        leg.vy = jump;
        leg.runs = true;
        leg.speed = run;
        leg.drag = 1.0;
        leg.slides = 1;
        drifts(leg);
        leg.speed = run + push + MovementRules.SPRINT_JUMP_PUSH;
        leg.drag = GRIP;
        rises(leg);
    }

    void leaps(StepPatch cells, double y, double vy, double speed, boolean swims) {
        Leg leg = new Leg(cells);
        leg.y = y;
        leg.vy = vy;
        leg.speed = speed + MovementRules.SPRINT_AIR_PUSH;
        leg.drag = MovementRules.AIR_DRAG;
        leg.swims = swims;
        rises(leg);
    }

    private void rises(Leg leg) {
        if (!leg.cells.empty()) {
            climbs(leg);
            flies(leg);
        }
    }

    private void flies(Leg first) {
        due.add(first);
        while (!due.isEmpty()) {
            Leg leg = due.poll();
            while (!leg.cells.empty() && leg.tick <= LONGEST && (leg.vy > 0.0 || leg.y >= leg.least)) {
                drifts(leg);
                climbs(leg);
            }
        }
    }

    private void climbs(Leg leg) {
        leg.tick++;
        double next = leg.y + leg.vy;
        if (leg.vy > 0.0) {
            for (double roof : blocks.roofs(leg.y, next)) {
                StepPatch hit = leg.cells.copy().keep(blocks.walls(leg.y, roof + 2 * EDGE));
                if (!hit.empty()) {
                    leg.cells.drop(hit);
                    Leg low = leg.with(hit);
                    low.y = Math.max(leg.y, roof - StepBlocks.TALL);
                    low.vy = DROP;
                    due.add(low);
                }
            }
        } else {
            for (StepLand.Node to : land.standing(next, leg.y + EDGE)) {
                int ticks = to == from || to.part == from.part || !leg.cells.meets(to.cells) || leg.far + SPARE < gap(to) ? HopRunup.NEVER : runup(leg, to);
                if (ticks < HopRunup.NEVER) {
                    land.hop(from, to, leg.tick + ticks, leg.swims, to.slime && leg.vy < DROP - EDGE ? falling(-leg.vy) : 0.0, carried);
                }
                blips(leg, to);
            }
        }
        leg.cells.drop(blocks.walls(Math.min(leg.y, next), Math.max(leg.y, next) + StepBlocks.TALL));
        leg.y = next;
        leg.vy = leg.wet ? leg.vy * MovementRules.WATER_DRAG - MovementRules.WATER_GRAVITY : falling(leg.vy);
    }

    private void blips(Leg leg, StepLand.Node to) {
        if (leg.least > Double.NEGATIVE_INFINITY || leg.wet || leg.y < to.height + EDGE || !leg.cells.meets(to.cells)) {
            return;
        }
        double low = to.height + land.apex;
        double high = leg.y + land.apex;
        if (!land.within(to, low, high)) {
            return;
        }
        double over = leg.y + MovementRules.STEP_HEIGHT;
        StepPatch beside = blocks.walls(to.height, over).copy().drop(blocks.walls(over, over + StepBlocks.TALL));
        beside.widen(true, null);
        Leg up = leg.with(leg.cells.copy().keep(to.cells).keep(beside));
        if (!up.cells.empty()) {
            up.vy = land.jump;
            up.speed = Math.max(leg.speed, run) + MovementRules.SPRINT_JUMP_PUSH;
            up.drag = GRIP;
            up.runs = false;
            up.least = low;
            due.add(up);
        }
    }

    private int runup(Leg leg, StepLand.Node to) {
        carried = false;
        if (!leg.runs || leg.wet) {
            return 0;
        }
        double lead = leg.lead - leg.slides;
        double reach = leg.far + SPARE - run * leg.lead;
        int calm = HopShade.runup(from.floor, to.floor, lead, reach, STEADY, push);
        int fast = calm < HopRunup.NEVER ? calm : HopShade.runup(from.floor, to.floor, lead, reach, run, push);
        carried = calm >= HopRunup.NEVER;
        return !carried ? calm : fast < HopRunup.NEVER ? CARRIED + fast : fast;
    }

    private double gap(StepLand.Node to) {
        return HopRects.gap(rects, to.rects);
    }

    private void drifts(Leg leg) {
        leg.far += leg.speed;
        leg.lead += leg.share;
        leg.share *= leg.wet ? MovementRules.WATER_DRAG : leg.drag;
        leg.speed = leg.wet ? leg.speed * MovementRules.WATER_DRAG + SWIM : leg.speed * leg.drag + MovementRules.SPRINT_AIR_PUSH;
        leg.drag = MovementRules.AIR_DRAG;
        StepPatch walls = blocks.walls(leg.y, leg.y + StepBlocks.TALL);
        leg.cells.drop(walls);
        for (int most = (int) Math.round(leg.far / StepPatch.SIZE); leg.steps < most; leg.steps++) {
            leg.cells.widen(leg.steps % 2 == 0, walls);
        }
        for (StepLand.Node rung : land.hanging((int) Math.floor(leg.y))) {
            int ticks = leg.cells.meets(rung.rects[0]) ? runup(leg, rung) : HopRunup.NEVER;
            if (ticks < HopRunup.NEVER) {
                if (rung != from && (from.stands() || rung.group != from.group)) {
                    land.hop(from, rung, leg.tick + ticks, leg.swims, 0.0, carried);
                }
                leg.cells.drop(rung.rects[0]);
            }
        }
        StepPatch water = blocks.water(leg.y);
        if (leg.wet) {
            Leg out = leg.with(leg.cells.copy());
            out.wet = false;
            if (water != null) {
                out.cells.drop(water);
                leg.cells.keep(water);
            }
            due.add(out);
            if (water == null || !bathes(leg, leg.cells) && leg.vy > -SINKS) {
                leg.tick = LONGEST + 1;
            }
        } else if (water != null && leg.cells.meets(water)) {
            Leg in = leg.with(leg.cells.copy().keep(water));
            leg.cells.drop(water);
            in.wet = true;
            in.swims = true;
            in.speed = Math.min(in.speed, SWUM);
            if (bathes(leg, in.cells) && in.vy < -SINKS) {
                due.add(in);
            }
        }
    }

    private boolean bathes(Leg leg, StepPatch cells) {
        boolean out = false;
        for (int[] at : blocks.pools(leg.y)) {
            StepLand.Node pool = cells.meets(StepBlocks.around(at[0], at[2])) ? land.pool(at) : from;
            int ticks = pool == from ? HopRunup.NEVER : runup(leg, pool);
            if (ticks < HopRunup.NEVER && leg.tick + ticks < bathed.getOrDefault(pool, Integer.MAX_VALUE)) {
                out |= bathed.put(pool, leg.tick + ticks) == null;
                if (!from.swims() || Math.abs(from.height - pool.height) > 1.0 || !blocks.connected(new int[]{(int) Math.floor(from.x), (int) from.height, (int) Math.floor(from.z)}, at)) {
                    land.hop(from, pool, leg.tick + ticks, true, 0.0);
                }
            }
        }
        return out;
    }
}
