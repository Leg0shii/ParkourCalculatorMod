package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class HopTree {

    static final double RUN_PUSH = 0.13;
    private static final double AIR = MovementRules.AIR_DRAG;
    static final double SCALE = MovementRules.INPUT_SCALE;
    private static final double STILL = 0.6;
    private static final double SNEAK = Math.sqrt(2.0) * MovementRules.SNEAK_SCALE * MovementRules.INPUT_SCALE;
    private static final double SOFT = 0.4;
    private static final double INSIDE = 0.3;
    private static final double GRIP = 0.14;
    private static final double FLUSH = 1.0e-7;
    static final double WEB = 0.25;
    private static final double WEB_FALL = 0.05F;
    private static final double NEAR_TOP = 0.4;
    private static final int ODD = 2;
    private static final int LATE = 4;
    private static final int AGAIN = 3;
    private static final int MOST_BUMPS = 2;
    private static final double[] NO_WALL = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};

    private final Map<List<Double>, HopPad> edges = new ConcurrentHashMap<List<Double>, HopPad>();
    private final HopGoal goal;
    private final FastPlayer start;
    private final double jump;
    private final double run;
    private final double walk;

    HopTree(HopGoal goal, FastPlayer start) {
        this.goal = goal;
        this.start = start;
        this.jump = Movement189.jumpMotion(start.jumpBoost);
        this.run = Movement189.sprintSpeed(start.speed, start.slowness);
        this.walk = run / 1.3;
    }

    static double scale(double run) {
        return (run + MovementRules.SPRINT_JUMP_PUSH) / (RUN_PUSH + MovementRules.SPRINT_JUMP_PUSH);
    }

    HopNode root(HopScene scene) {
        HopNode out = new HopNode(null, HopNode.Kind.START, start.posY, start.motionY, start.onGround, below(scene), rung(scene, start.posY),
                new HopShade(start.posX, start.posZ, start.motionX, start.motionZ).slowed(start.inWeb ? WEB : 1.0));
        out.hits = start.collidedHorizontally;
        out.caught = start.inWeb;
        out.slow = start.jumpMovementFactor < 0.025F;
        return out;
    }

    private HopPad below(HopScene scene) {
        double[] box = {start.posX, start.posX, start.posZ, start.posZ};
        HopPad best = start.onGround ? new HopPad(start.posY, new double[][]{box}, null, (float) STILL, false, false) : null;
        double near = Double.POSITIVE_INFINITY;
        for (HopPad pad : scene.pads) {
            if (start.onGround && pad.height == start.posY) {
                for (double[] top : pad.rects()) {
                    if (HopRects.gap(top, box) < near) {
                        near = HopRects.gap(top, box);
                        best = pad;
                    }
                }
            }
        }
        return best;
    }

    private HopRung rung(HopScene scene, double y) {
        for (HopRung rung : scene.rungs) {
            if (rung.spans(y) && start.posX >= rung.x && start.posX < rung.x + 1.0 && start.posZ >= rung.z && start.posZ < rung.z + 1.0) {
                return rung;
            }
        }
        return null;
    }

    void grow(HopNode node, HopScene scene, Consumer<HopNode> out) {
        HopScene was = node.before == null ? null : node.before.scene;
        if (was != null && was.world == scene.world && !was.misses()) {
            node.scene = was;
        } else {
            node.scene = scene;
            List<double[]> shut = was == null ? Collections.<double[]>emptyList() : scene.closed(was, node.y);
            for (double[] rect : shut) {
                HopShade caught = node.shade.within(rect);
                double[][] into = node.into == null ? new double[][]{rect} : HopRects.meet(node.into, rect);
                if (caught != null && into != null) {
                    HopNode inside = node.copy(caught);
                    inside.into = into;
                    inside.score = node.score;
                    inside.scene = scene.without(was, node.y);
                    grows(inside, inside.scene, out);
                }
            }
            for (HopNode clear : beside(node, shut)) {
                grows(clear, scene, out);
            }
            return;
        }
        grows(node, node.scene, out);
    }

    private void grows(HopNode node, HopScene scene, Consumer<HopNode> out) {
        List<double[]> pools = node.caught ? Collections.<double[]>emptyList() : scene.water.around(node.shade.box(), node.y);
        for (double[] pool : pools) {
            HopShade inside = node.shade.within(pool);
            if (inside != null) {
                double[] flow = scene.water.flow(inside.box(), node.y);
                for (int rises = 1; rises >= 0; rises--) {
                    HopStep step = new HopStep(node, scene, inside, MovementRules.AIR_PUSH, MovementRules.WATER_DRAG, node.hits, null);
                    step.pool = pool;
                    step.flow = flow;
                    step.rises = rises > 0;
                    step.go(HopWater.settled(node.vy + flow[1]) + rises * HopWater.LIFT, HopNode.Kind.SWIM, out);
                }
            }
        }
        for (HopNode dry : beside(node, pools)) {
            walks(dry, scene, out);
        }
    }

    private static List<HopNode> beside(HopNode node, List<double[]> pools) {
        List<HopNode> out = Collections.singletonList(node);
        for (double[] pool : pools) {
            List<HopNode> next = new ArrayList<HopNode>();
            for (HopNode one : out) {
                for (int side = 0; side < 4; side++) {
                    double[] half = NO_WALL.clone();
                    half[side ^ 1] = pool[side];
                    HopShade part = one.shade.within(half);
                    double[][] into = one.into == null ? new double[][]{half} : HopRects.meet(one.into, half);
                    if (part != null && into != null) {
                        HopNode cut = one.copy(part);
                        cut.into = into;
                        cut.sides = one.sides;
                        cut.near = one.near;
                        cut.score = one.score;
                        cut.late = node.late + (node.flow == null ? 0 : 1);
                        next.add(cut);
                    }
                }
            }
            out = next;
        }
        return out;
    }

    private void walks(HopNode node, HopScene scene, Consumer<HopNode> out) {
        double vy = Math.abs(node.vy) < MovementRules.SPEED_CUT_1_8 ? 0.0 : node.vy;
        boolean sprints = !node.hits;
        double friction = node.ground ? (node.pad == null ? STILL : node.pad.slip) * AIR : AIR;
        double push = node.ground ? (sprints ? run : walk) * MovementRules.GROUND_PUSH / (friction * friction * friction)
                : (node.slow ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH);
        if (node.caught) {
            sinks(node, scene, vy, push, sprints, out);
            return;
        }
        boolean surely = false;
        double[] box = node.shade.box();
        for (HopRung rung : scene.rungs) {
            if (rung != node.left && rung.spans(node.y) && HopRects.touch(rung.cell(), box)) {
                HopShade inside = node.shade.within(rung.cell());
                if (inside != null) {
                    HopStep step = new HopStep(node, scene, inside, push, friction, !sprints, rung);
                    step.go(Math.max(vy, -MovementRules.LADDER_FALL), HopNode.Kind.SLIDE, out);
                    if (vy < 0.0 && !node.ground) {
                        HopStep holds = new HopStep(node, scene, inside, push * SNEAK, friction, true, rung);
                        holds.holds = true;
                        holds.go(0.0, HopNode.Kind.HANG, out);
                    }
                    surely |= HopRects.inside(box, rung.cell());
                }
            }
        }
        if (surely && !node.ground) {
            return;
        }
        HopStep step = new HopStep(node, scene, node.shade, push, friction, !sprints, null);
        if (node.ground && (node.before != null || start.jumpTicks <= 1)) {
            HopStep leap = new HopStep(node, scene, node.shade, push * SCALE + (sprints ? MovementRules.SPRINT_JUMP_PUSH : 0.0), friction, !sprints, null);
            leap.jumps = true;
            leap.calm = push * (sprints ? walk / run : 1.0);
            leap.go(jump, HopNode.Kind.JUMP, out);
            leap.ducks(out);
        }
        step.go(vy, HopNode.Kind.FLY, out);
    }

    private void sinks(HopNode node, HopScene scene, double vy, double push, boolean sprints, Consumer<HopNode> out) {
        if (node.ground) {
            HopStep leap = new HopStep(node, scene, node.shade, (push * SCALE + (sprints ? MovementRules.SPRINT_JUMP_PUSH : 0.0)) * WEB, 0.0, !sprints, null);
            leap.jumps = true;
            leap.calm = push * WEB * (sprints ? walk / run : 1.0);
            leap.go(jump * WEB_FALL, HopNode.Kind.JUMP, out);
        }
        new HopStep(node, scene, node.shade, push * WEB, 0.0, !sprints, null).go(vy * WEB_FALL, HopNode.Kind.FLY, out);
    }

    private final class HopStep {

        private final HopNode node;
        private final HopScene scene;
        private final HopShade shade;
        private final double push;
        private final double drag;
        private final boolean slow;
        private final HopRung rung;
        private double calm;
        private boolean jumps;
        private boolean holds;
        private boolean rises;
        private double[] pool;
        private double[] flow;

        private HopStep(HopNode node, HopScene scene, HopShade shade, double push, double drag, boolean slow, HopRung rung) {
            this.node = node;
            this.scene = scene;
            this.shade = shade;
            this.push = push;
            this.drag = drag;
            this.slow = slow;
            this.rung = rung;
        }

        private void go(double vy, HopNode.Kind kind, Consumer<HopNode> out) {
            double y = node.y + vy;
            double[] box = shade.box();
            boolean surely = false;
            boolean landed = false;
            if (vy < 0.0) {
                for (List<HopPad> level : scene.floors(y, node.y)) {
                    boolean over = surely;
                    for (HopPad pad : level) {
                        HopShade on = over ? null : on(pad);
                        if (on != null) {
                            boolean lands = kind != HopNode.Kind.SLIDE || pad.height >= y;
                            child(lands ? HopNode.Kind.LAND : kind, pad.height, bounce(pad, vy), true, pad, on, pad.tops, out);
                            surely |= pad.surely(box);
                            landed = true;
                            if (!node.ground && rung == null) {
                                steps(on, pad.tops, node.y, out);
                            }
                            if (kind == HopNode.Kind.FLY && node.y > pad.height) {
                                edges(on, pad, out);
                            }
                        }
                    }
                }
                if (node.ground) {
                    steps(shade, null, landed ? node.y : y, out);
                }
            } else if (vy > 0.0) {
                Map.Entry<Double, double[][]> roof = scene.roof(node.y, y, box);
                if (node.ground) {
                    steps(shade, null, roof == null ? y : roof.getKey() - HopScene.TALL, out);
                }
                if (roof != null) {
                    HopShade under = shade.within(HopRects.hull(Arrays.stream(roof.getValue()).filter(rect -> HopRects.touch(rect, box)).toArray(double[][]::new)));
                    if (under != null) {
                        child(HopNode.Kind.BUMP, roof.getKey() - HopScene.TALL, fall(0.0), false, null, under, roof.getValue(), out);
                    }
                    for (double[] rect : roof.getValue()) {
                        surely |= HopRects.across(rect, box) && HopRects.inside(box, rect);
                    }
                }
            }
            if (!surely) {
                child(kind, y, fall(vy), false, null, shade, null, out);
            }
        }

        private double bounce(HopPad pad, double vy) {
            return pad.slime ? (Math.abs(vy) - MovementRules.GRAVITY) * MovementRules.FALL_DRAG : fall(0.0);
        }

        private double fall(double vy) {
            return pool == null ? ((node.caught ? 0.0 : vy) - MovementRules.GRAVITY) * MovementRules.FALL_DRAG : HopWater.sinks(vy);
        }

        private double wide() {
            return pool == null ? push : push + HopWater.FLOW;
        }

        private HopShade on(HopPad pad) {
            double[] box = shade.box();
            double flush = node.times == null ? 0.0 : FLUSH;
            if (box[1] < pad.hull[0] + flush || box[0] > pad.hull[1] - flush || box[3] < pad.hull[2] + flush || box[2] > pad.hull[3] - flush) {
                return null;
            }
            return shade.within(pad.hull);
        }

        private void steps(HopShade from, double[][] over, double above, Consumer<HopNode> out) {
            for (List<HopPad> level : scene.floors(above + 0.001, node.y + MovementRules.STEP_HEIGHT)) {
                for (HopPad pad : level) {
                    HopShade after = scene.isGone(pad) ? null : from.moved(wide(), drag).within(HopRects.hull(pad.rects()));
                    if (after != null) {
                        HopNode next = next(HopNode.Kind.STEP, pad.height, fall(0.0), !jumps, jumps ? null : pad, after);
                        next.over = pool == null ? over : new double[][]{pool};
                        next.into = pad.rects();
                        give(next, out);
                    }
                }
            }
        }

        private void edges(HopShade from, HopPad pad, Consumer<HopNode> out) {
            HopShade after = from.moved(push, drag);
            for (List<HopPad> level : scene.floors(pad.height + 0.001, node.y + MovementRules.STEP_HEIGHT)) {
                for (HopPad wall : level) {
                    for (double[] rect : wall.tops) {
                        for (int side = 0; side < 4 && HopRects.touch(rect, after.box()); side++) {
                            if (wall.height > node.y) {
                                corner(from, pad, rect, side % 2, side / 2, out);
                            } else {
                                double[] beside = NO_WALL.clone();
                                beside[side ^ 1] = rect[side];
                                edge(from, pad, beside, rect, out);
                            }
                        }
                    }
                }
            }
        }

        private void ducks(Consumer<HopNode> out) {
            HopShade after = shade.moved(push, drag);
            for (double[][] roof : scene.roofs(node.y, node.y + jump)) {
                for (double[] rect : roof) {
                    for (int side = 0; side < 4 && HopRects.touch(rect, after.box()); side++) {
                        double[] beside = NO_WALL.clone();
                        beside[side ^ 1] = rect[side];
                        edge(shade, null, beside, rect, out);
                    }
                }
            }
        }

        private void corner(HopShade from, HopPad pad, double[] rect, int east, int south, Consumer<HopNode> out) {
            double x = rect[east];
            double z = rect[2 + south];
            double[] beside = {x - 1 + east, x + east, z - south, z + 1 - south};
            double[] past = {x - east, x + 1 - east, z - 1 + south, z + south};
            edge(from, pad, beside, past, out);
        }

        private void edge(HopShade from, HopPad pad, double[] beside, double[] past, Consumer<HopNode> out) {
            HopShade before = from.within(beside);
            HopShade there = before == null ? null : before.moved(push, drag).within(past);
            double[][] over = pad == null ? new double[][]{beside} : HopRects.meet(pad.tops, beside);
            if (there == null || over == null) {
                return;
            }
            HopPad edge = pad == null ? null : edges.computeIfAbsent(Arrays.asList(node.y, past[0], past[2]), key -> new HopPad(node.y, new double[][]{past}, null, (float) STILL, false, false));
            HopNode next = next(HopNode.Kind.EDGE, node.y, fall(0.0), pad != null, edge, there);
            if (pad != null) {
                edge.id = pad.id;
            }
            next.over = over;
            next.into = new double[][]{past};
            next.late += ODD;
            give(next, out);
        }

        private HopNode next(HopNode.Kind kind, double y, double vy, boolean ground, HopPad pad, HopShade after) {
            HopNode next = new HopNode(node, kind, y, vy, ground, pad, rung, after);
            next.push = push;
            next.calm = calm;
            next.drag = drag;
            next.slow = slow;
            next.jumps = jumps;
            next.holds = holds;
            next.rises = rises;
            next.flow = flow;
            next.clamps = rung != null;
            if (!ground) {
                next.left = rung == null && node.rung != null ? node.rung : node.left;
                next.climbed = rung != null && (node.climbed || kind == HopNode.Kind.HANG);
                next.coasts = rung != null && (node.coasts || node.climbed && kind == HopNode.Kind.SLIDE && node.y < rung.top - NEAR_TOP);
            }
            next.bumps = node.bumps;
            next.late = node.late + odd(kind);
            next.fresh = ground && node.pad != pad || rung != null && node.rung == null || kind == HopNode.Kind.BUMP;
            return next;
        }

        private int odd(HopNode.Kind kind) {
            boolean held = kind == HopNode.Kind.HANG && node.kind != HopNode.Kind.HANG;
            if (held && node.climbed) {
                return AGAIN;
            }
            boolean coasts = kind == HopNode.Kind.SLIDE && node.kind == HopNode.Kind.CLIMB && node.y < rung.top - NEAR_TOP;
            boolean turns = pool != null && node.flow != null && node.rises != rises;
            return held || coasts || turns ? ODD : 0;
        }

        private void child(HopNode.Kind kind, double y, double vy, boolean ground, HopPad pad, HopShade from, double[][] over, Consumer<HopNode> out) {
            HopShade after = rung == null ? from.moved(wide(), drag) : from.clamped(push, drag, MovementRules.LADDER_SPEED);
            for (double[] room : HopRects.rooms(from.box(), after.box(), scene.body(y))) {
                child(kind, y, vy, ground, pad, from, after, room, over, out);
            }
        }

        private void child(HopNode.Kind kind, double y, double vy, boolean ground, HopPad pad, HopShade from, HopShade after, double[] room, double[][] over, Consumer<HopNode> out) {
            double damp = pad != null && pad.slime && Math.abs(vy) < 0.1 ? SOFT + Math.abs(vy) * 0.2 : pad != null && pad.slows ? SOFT : 1.0;
            double[][] core = pad == null ? null : pad.core;
            HopShade open = after.within(room);
            open = open == null || rung == null ? open : open.within(walled(y));
            if (core != null && open != null) {
                open = open.within(HopRects.hull(core));
            }
            HopNode next = next(kind, y, vy, ground, pad, open);
            next.over = over;
            next.into = core;
            if (damp < 1.0) {
                next.drag = drag * damp;
            }
            double[] cell = rung == null ? pool : rung.cell();
            if (cell != null) {
                next.over = new double[][]{cell};
                if (over != null) {
                    next.over = HopRects.meet(over, cell);
                    if (next.over == null) {
                        return;
                    }
                }
            }
            if (open != null) {
                give(next, out);
            }
            for (HopRung to : scene.rungs) {
                if (pool == null && to != next.left && to.spans(y) && HopRects.touch(to.cell(), after.box())) {
                    presses(next, from, after, room, to, out);
                }
            }
            if ((rung == null || !rung.spans(y)) && node.bumps < MOST_BUMPS) {
                double[][] walls = scene.body(node.ground ? node.y + MovementRules.STEP_HEIGHT : ground ? y + MovementRules.STEP_HEIGHT : y);
                for (double[] rect : walls) {
                    for (int side = 0; side < 4 && HopRects.touch(rect, after.box()); side++) {
                        bumps(next, from, after, room, rect, side, out);
                    }
                }
            }
        }

        private void bumps(HopNode like, HopShade from, HopShade after, double[] room, double[] rect, int side, Consumer<HopNode> out) {
            int axis = side / 2;
            boolean up = side % 2 == 1;
            double wall = rect[axis * 2 + (up ? 0 : 1)];
            double[] here = from.box();
            double[] there = after.box();
            if (up ? here[axis * 2] > wall || there[axis * 2 + 1] <= wall : here[axis * 2 + 1] < wall || there[axis * 2] >= wall) {
                return;
            }
            double[] over = NO_WALL.clone();
            over[axis * 2 + (up ? 1 : 0)] = up ? wall + INSIDE : wall - INSIDE;
            double[] into = NO_WALL.clone();
            into[axis * 2] = wall - 1.0;
            into[axis * 2 + 1] = wall + 1.0;
            double[] beside = axis == 0 ? over : into;
            beside[2 - axis * 2] = rect[2 - axis * 2];
            beside[3 - axis * 2] = rect[3 - axis * 2];
            HopShade cut = after.within(axis == 0 ? NO_WALL : beside);
            double[][] ends = like.into == null ? new double[][]{into} : HopRects.meet(like.into, into);
            if (cut == null || ends == null || !HopRects.touch(here, over)) {
                return;
            }
            if (pool == null) {
                pressed(like, like.vy, cut.pinned(axis, wall).within(room), rect, side, wall, over, ends, null, here, there, out);
                return;
            }
            for (int kicks = 0; kicks < 2; kicks++) {
                for (double[] shore : scene.water.shores(wall, axis, node.y + like.vy + MovementRules.STEP_HEIGHT, kicks > 0)) {
                    HopShade next = cut.heading(1 - axis, shore[0], shore[1]);
                    if (next == null) {
                        continue;
                    }
                    pressed(like, kicks > 0 ? HopWater.KICK : like.vy, next.pinned(axis, wall).within(room), rect, side, wall, over, ends, shore, here, there, out);
                }
            }
        }

        private void pressed(HopNode like, double vy, HopShade pinned, double[] rect, int side, double wall, double[] over, double[][] into, double[] shore, double[] here, double[] there, Consumer<HopNode> out) {
            int axis = side / 2;
            boolean up = side % 2 == 1;
            if (pinned == null) {
                return;
            }
            HopNode next = new HopNode(node, HopNode.Kind.PRESS, like.y, vy, like.ground, like.pad, rung, pinned);
            next.rises = rises;
            next.flow = flow;
            next.shore = shore;
            next.push = push;
            next.calm = calm;
            next.drag = like.drag;
            next.slow = slow;
            next.jumps = jumps;
            next.hits = true;
            next.clamps = like.clamps;
            next.left = like.left;
            next.bumps = node.bumps + (node.hits || pool != null ? 0 : 1);
            boolean must = (up ? there[axis * 2] >= wall : there[axis * 2 + 1] <= wall) && HopRects.within(axis == 0 ? here : there, rect, 1 - axis);
            next.late = like.late + (must || node.hits || pool != null ? 0 : LATE);
            next.fresh = !node.hits || like.fresh || pool == null != (node.flow == null) || next.vy == HopWater.KICK && node.vy != HopWater.KICK;
            next.side = side;
            next.wall = wall;
            next.into = into;
            next.over = like.over == null ? new double[][]{over} : HopRects.meet(like.over, over);
            if (next.over != null) {
                give(next, out);
            }
        }

        private double[] walled(double y) {
            double[] out = NO_WALL.clone();
            for (int side = 0; side < 4; side++) {
                double wall = scene.wall(rung, side, y);
                out[side] = wall == wall ? wall : out[side];
            }
            return out;
        }

        private void presses(HopNode like, HopShade from, HopShade after, double[] room, HopRung to, Consumer<HopNode> out) {
            HopShade into = after.within(to.cell());
            if (into == null) {
                return;
            }
            for (int side = 0; side < 4; side++) {
                double wall = scene.wall(to, side, like.y);
                if (!(wall == wall)) {
                    continue;
                }
                int axis = side / 2;
                double sign = side % 2 == 0 ? -1.0 : 1.0;
                double[] close = NO_WALL.clone();
                close[axis * 2 + (sign > 0.0 ? 1 : 0)] = wall + sign * INSIDE;
                if (rung != null) {
                    close[axis * 2 + (sign > 0.0 ? 0 : 1)] = wall - sign * GRIP;
                }
                double[] box = after.box();
                if (sign > 0.0 ? box[axis * 2 + 1] < wall : box[axis * 2] > wall) {
                    continue;
                }
                HopShade held = into.pinned(axis, wall).within(room);
                if (held == null) {
                    continue;
                }
                HopNode next = new HopNode(node, HopNode.Kind.CLIMB, like.y, RISE, like.ground, like.pad, to, held);
                next.push = push;
                next.calm = calm;
                next.drag = like.drag;
                next.slow = slow;
                next.jumps = jumps;
                next.holds = holds;
                next.clamps = rung != null;
                next.hits = true;
                next.climbed = true;
                next.bumps = node.bumps;
                next.late = node.late + (node.coasts ? AGAIN : 0);
                next.left = like.left;
                next.fresh = node.rung == null || !node.climbed;
                next.side = side;
                next.wall = wall;
                double[] cell = to.cell();
                cell[axis * 2] = wall - 1.0;
                cell[axis * 2 + 1] = wall + 1.0;
                next.into = like.into == null ? new double[][]{cell} : HopRects.meet(like.into, cell);
                next.over = like.over == null ? new double[][]{close} : HopRects.meet(like.over, close);
                if (next.over != null && next.into != null) {
                    give(next, out);
                }
            }
        }

        private void give(HopNode next, Consumer<HopNode> out) {
            double[][] webs = scene.webs(next.y);
            boolean surely = false;
            for (double[] web : webs) {
                HopShade caught = next.shade.within(web);
                double[][] into = caught == null ? null : next.into == null ? new double[][]{web} : HopRects.meet(next.into, web);
                if (into != null) {
                    HopNode stuck = next.copy(caught.slowed(WEB));
                    stuck.caught = true;
                    stuck.into = into;
                    free(stuck, out);
                }
                surely |= HopRects.inside(next.shade.box(), web);
            }
            if (!surely) {
                free(next, out);
            }
        }

        private void free(HopNode next, Consumer<HopNode> out) {
            if (goal.ends(next)) {
                HopShade there = goal.within(next);
                double[][] into = next.into == null ? new double[][]{goal.box} : HopRects.meet(next.into, goal.box);
                if (there != null && into != null) {
                    HopNode end = next.copy(there);
                    end.into = into;
                    end.shore = goal.beyond(next);
                    end.ends = true;
                    out.accept(end);
                }
            }
            out.accept(next);
        }
    }

    private static final double RISE = (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
}
