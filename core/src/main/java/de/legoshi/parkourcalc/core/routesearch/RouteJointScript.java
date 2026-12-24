package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RouteJointScript {

    static final double HALF = MovementRules.HALF_WIDTH;
    private static final double JUMP_RISE = 0.42;
    private static final double WET = HALF - 0.001;
    private static final double WET_LOW = 0.401;
    private static final double WET_HIGH = MovementRules.HEIGHT - 0.401;
    private static final double SAME = 1.0e-7;
    static final double SNEAK_PART = Math.sqrt(2.0) * MovementRules.INPUT_SCALE * MovementRules.SNEAK_SCALE;
    private static final boolean SOFT = !"false".equals(System.getProperty("pkc.route.jointSoft"));
    private static final double W_PART = MovementRules.INPUT_SCALE;
    private static final boolean PASSES = !"false".equals(System.getProperty("pkc.route.jointPasses"));
    private static final boolean KICKS = !"false".equals(System.getProperty("pkc.route.jointKicks"));
    private static final double WATER_KICK = 0.30000001192092896;
    private static final int CLOSED_WITHIN = 40;
    private static final int SLOTS = 8;
    private static final double SIDEWAYS = Math.sqrt(0.5);

    static final class Step {
        double from;
        double to;
        double floor;
        boolean grounded;
        boolean jump;
        boolean stands;
        boolean bumps;
        boolean climbs;
        boolean slips;
        boolean ladder;
        boolean bounces;
        boolean rises;
        boolean wet;
        boolean lifts;
        double driftX;
        double driftZ;
        double[] pool;
        boolean stopX;
        boolean stopZ;
        double wallX;
        double wallZ;
        int signX;
        int signZ;
        double drag;
        double carry;
        double radius;
        double stroll;
        boolean cutX;
        boolean cutZ;
        boolean walks;
        boolean soft;
        boolean sneaks;
        boolean skewed;
        boolean kicks;
        double[] cell;
        double[] cellAfter;
        double[] slime;
        int tick;

        double ground() {
            return skewed ? skewedGround(radius) : (radius - MovementRules.SPRINT_JUMP_PUSH) / MovementRules.INPUT_SCALE;
        }

        Step skewed() {
            Step s = copy();
            double push = SIDEWAYS * ground();
            s.radius = Far.of(MovementRules.SPRINT_JUMP_PUSH + push, push);
            s.skewed = true;
            return s;
        }

        private static double skewedGround(double radius) {
            double b = SIDEWAYS * MovementRules.SPRINT_JUMP_PUSH;
            return Math.sqrt(b * b + radius * radius - (double) MovementRules.SPRINT_JUMP_PUSH * MovementRules.SPRINT_JUMP_PUSH) - b;
        }

        double aside() {
            double push = SIDEWAYS * ground();
            return Angles.deg(Math.atan2(push, MovementRules.SPRINT_JUMP_PUSH + push));
        }

        Step copy() {
            Step s = new Step();
            s.from = from;
            s.to = to;
            s.floor = floor;
            s.grounded = grounded;
            s.jump = jump;
            s.stands = stands;
            s.bumps = bumps;
            s.climbs = climbs;
            s.slips = slips;
            s.ladder = ladder;
            s.bounces = bounces;
            s.rises = rises;
            s.wet = wet;
            s.lifts = lifts;
            s.driftX = driftX;
            s.driftZ = driftZ;
            s.pool = pool;
            s.stopX = stopX;
            s.stopZ = stopZ;
            s.wallX = wallX;
            s.wallZ = wallZ;
            s.signX = signX;
            s.signZ = signZ;
            s.drag = drag;
            s.carry = carry;
            s.radius = radius;
            s.stroll = stroll;
            s.cutX = cutX;
            s.cutZ = cutZ;
            s.walks = walks;
            s.soft = soft;
            s.sneaks = sneaks;
            s.skewed = skewed;
            s.kicks = kicks;
            s.cell = cell;
            s.cellAfter = cellAfter;
            s.slime = slime;
            s.tick = tick;
            return s;
        }

        void sign(StringBuilder out) {
            out.append('|').append(Math.round(from * 1.0e5)).append(',').append(Math.round(to * 1.0e5)).append(',').append(Math.round(floor * 1.0e5))
                    .append(',').append(Math.round(radius * 1.0e5)).append(',').append(Math.round(carry * 1.0e5))
                    .append(grounded ? 'g' : '-').append(jump ? 'j' : '-').append(stands ? 's' : '-').append(bumps ? 'b' : '-').append(climbs ? 'c' : '-').append(sneaks ? 'n' : '-').append(rises ? 'r' : '-');
            if (stopX) {
                out.append('x').append(signX).append(Math.round(wallX * 1.0e4));
            }
            if (stopZ) {
                out.append('z').append(signZ).append(Math.round(wallZ * 1.0e4));
            }
            if (ladder) {
                out.append('l').append((int) cell[0]).append(',').append((int) cell[2]);
            }
            if (climbs) {
                out.append('a').append((int) cellAfter[0]).append(',').append((int) cellAfter[2]);
            }
            if (slips) {
                out.append('e');
            }
            if (wet) {
                out.append(lifts ? 'u' : 'w').append(Math.round(driftX * 1.0e4)).append(',').append(Math.round(driftZ * 1.0e4));
            }
            if (bounces) {
                out.append('o').append((int) slime[0]).append(',').append((int) slime[2]);
            }
        }

        private Map<Long, double[][]>[] known;
        private Map<double[][], double[][][]> roomy;

        @SuppressWarnings("unchecked")
        private Map<Long, double[][]> known(int slot) {
            if (known == null) {
                known = new Map[SLOTS];
            }
            Map<Long, double[][]>[] all = known;
            if (all[slot] == null) {
                all[slot] = new HashMap<Long, double[][]>();
            }
            return all[slot];
        }

        Map<double[][], double[][][]> roomy() {
            if (roomy == null) {
                roomy = new HashMap<double[][], double[][][]>();
            }
            return roomy;
        }
    }

    static final class Stay {
        int first;
        int ticks;
        Step run;
        double height;
        boolean springs;
    }

    final FastWorld world;
    final FastWorld[] worlds;
    final FastPlayer start;
    final Step[] steps;
    final double[][] path;
    final double[][] thrust;
    final int[] stayOf;
    final List<Stay> stays = new ArrayList<Stay>();
    final boolean whole;
    final FastPlayer end;
    Step last;
    private final int[] eras;
    private int offset;
    private List<double[]>[] passing;

    RouteJointScript(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws) {
        this.world = world;
        this.worlds = worlds;
        this.start = start.copy();
        eras = eras(worlds);
        int n = keys.length;
        steps = new Step[n];
        path = new double[n + 1][];
        thrust = new double[n][];
        stayOf = new int[n];
        Movement189 movement = Movement189.on(world);
        FastPlayer p = start.copy();
        FastPlayer b = p.copy();
        boolean collidedEarlier = false;
        boolean dry = true;
        path[0] = new double[]{p.posX, p.posZ};
        for (int i = 0; i < n; i++) {
            b.copyFrom(p);
            p.yaw = yaws[i];
            movement.world(at(i));
            double[] flow = movement.waterPush(b);
            movement.tick(p, keys[i]);
            path[i + 1] = new double[]{p.posX, p.posZ};
            steps[i] = read(i, keys[i], b, p, at(i), i == 0 ? b.jumpMovementFactor < 0.021F : collidedEarlier);
            if (steps[i].wet && Math.abs(flow[0]) + Math.abs(flow[1]) > 1.0e-9) {
                Step before = i == 0 ? null : steps[i - 1];
                double x = before == null ? b.motionX : before.stopX ? 0.0 : before.carry * (path[i][0] - path[i - 1][0]);
                double z = before == null ? b.motionZ : before.stopZ ? 0.0 : before.carry * (path[i][1] - path[i - 1][1]);
                steps[i].driftX = b.motionX + flow[0] - x;
                steps[i].driftZ = b.motionZ + flow[1] - z;
                steps[i].pool = touched(b);
            }
            double[] go = motion(b, flow);
            thrust[i] = new double[]{p.posX - b.posX - go[0], p.posZ - b.posZ - go[1]};
            dry &= (p.medium & Movement189.MEDIUM_LAVA) == 0;
            collidedEarlier = b.collidedHorizontally || steps[i].sneaks || steps[i].soft;
        }
        whole = dry;
        end = p;
        if (p.onGround) {
            Step under = new Step();
            under.from = p.posY;
            under.drag = (double) at(n).at(floor(p.posX), floor(p.posY) - 1, floor(p.posZ)).slipperiness * (double) MovementRules.AIR_DRAG;
            last = run(under, n);
            last.bounces = p.motionY > 0.1;
        }
        for (int i = 0; i < n; ) {
            stayOf[i] = -1;
            if (!steps[i].grounded) {
                i++;
                continue;
            }
            int j = i;
            while (j + 1 < n && steps[j + 1].grounded && steps[j].stands && Math.abs(steps[j].to - steps[j].from) < SAME) {
                j++;
            }
            Stay stay = new Stay();
            stay.first = i;
            stay.ticks = j - i + 1;
            stay.height = steps[i].from;
            stay.springs = i > 0 && steps[i - 1].bounces;
            stay.run = run(steps[i], i);
            for (int k = i; k <= j; k++) {
                stayOf[k] = stays.size();
            }
            stays.add(stay);
            i = j + 1;
        }
    }

    Step[][] plain;
    private static final int MOST_INSIDE = 4;
    private static final boolean BLIPS = !"false".equals(System.getProperty("pkc.route.jointBlips"));
    private static final List<double[]> NONE = new ArrayList<double[]>();
    private List<double[]> inside;

    RouteJointScript(RouteJointPool pool, RouteJointPool.Row row, int lean) {
        world = pool.world;
        worlds = pool.worlds;
        start = pool.start;
        eras = eras(worlds);
        offset = row.offset;
        whole = true;
        end = null;
        int n = row.ticks();
        steps = new Step[n];
        path = new double[n + 1][];
        thrust = new double[n][];
        stayOf = new int[n];
        plain = new Step[row.legs.length][];
        int t = 0;
        double[][] ended = null;
        for (int k = 0; k < row.legs.length; k++) {
            RouteJointPool.Leg leg = row.legs[k];
            double[][][] shape = leg.shapes.get(Math.min(leg.shapes.size() - 1, Math.max(0, lean - RouteJointPool.LEANS + 1)));
            int count = k == 0 ? 0 : row.counts[k - 1];
            if (k > 0) {
                RouteJointPool.Leg before = row.legs[k - 1];
                double[] a = ended[before.steps.length];
                double[] b = shape[0][0];
                Stay stay = new Stay();
                stay.first = t;
                stay.ticks = count;
                stay.height = before.to.height;
                stay.springs = before.to.springs;
                stay.run = before.to.run;
                stays.add(stay);
                double[][][] seen = pool.ground(before, leg);
                int have = seen == null ? 0 : seen[0].length;
                for (int j = 0; j < count - 1; j++) {
                    if (have > 1) {
                        double at = lean == 1 ? Math.min(j, have - 2) : lean == 2 ? Math.max(0, j - count + have) : (double) j * (have - 1) / (count - 1);
                        int low = Math.min(have - 2, (int) at);
                        path[t] = new double[]{seen[0][low][0] + (at - low) * (seen[0][low + 1][0] - seen[0][low][0]), seen[0][low][1] + (at - low) * (seen[0][low + 1][1] - seen[0][low][1])};
                        thrust[t] = seen[1][low].clone();
                        stayOf[t] = k - 1;
                        steps[t++] = stay.run;
                        continue;
                    }
                    double part = lean == 1 ? 0.0 : lean == 2 ? 1.0 : (double) j / (count - 1);
                    path[t] = new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])};
                    double far = Far.of(b[0] - a[0], b[1] - a[1]);
                    double push = far > 1.0e-9 ? stay.run.radius / far : 0.0;
                    thrust[t] = new double[]{push * (b[0] - a[0]), push * (b[1] - a[1])};
                    stayOf[t] = k - 1;
                    steps[t++] = stay.run;
                }
            }
            boolean walks = k > 0 && (ends(row.legs[k - 1].steps) || k == 1 && offset == 0 && row.legs[0].steps.length == 0 && start.collidedHorizontally);
            if (walks && count > 1 && stays.get(k - 1).run.radius > steps[t - count + 1].stroll) {
                steps[t - count + 1] = slowed(stays.get(k - 1).run);
            }
            Step[] own = walks && count == 1 ? leg.walked(start) : leg.steps;
            plain[k] = leg.steps;
            for (int j = 0; j < leg.steps.length; j++) {
                stayOf[t] = k > 0 && j == 0 ? k - 1 : -1;
                path[t] = shape[0][j].clone();
                thrust[t] = shape[1][j].clone();
                steps[t++] = own[j];
            }
            ended = shape[0];
        }
        RouteJointPool.Leg last = row.legs[row.legs.length - 1];
        path[n] = ended[last.steps.length].clone();
        if (offset == 0) {
            path[0] = new double[]{start.posX, start.posZ};
        }
    }

    private static boolean ends(Step[] steps) {
        return steps.length > 0 && (steps[steps.length - 1].stopX || steps[steps.length - 1].stopZ);
    }

    private static int[] eras(FastWorld[] worlds) {
        int[] out = worlds == null ? null : new int[worlds.length];
        for (int i = 1; out != null && i < out.length; i++) {
            out[i] = out[i - 1] + (worlds[i] == worlds[i - 1] ? 0 : 1);
        }
        return out;
    }

    FastWorld at(int tick) {
        return worlds == null ? world : worlds[Math.max(0, Math.min(tick + offset, worlds.length - 1))];
    }

    private int era(int tick) {
        return eras == null ? 0 : eras[Math.min(tick + offset, eras.length - 1)];
    }

    int eraCount() {
        return eras == null ? 1 : eras[eras.length - 1] + 1;
    }

    private static double[] motion(FastPlayer p, double[] flow) {
        double x = p.motionX + flow[0];
        double z = p.motionZ + flow[1];
        return new double[]{Math.abs(x) < MovementRules.SPEED_CUT_1_8 ? 0.0 : x, Math.abs(z) < MovementRules.SPEED_CUT_1_8 ? 0.0 : z};
    }

    private static double[] touched(FastPlayer p) {
        int x0 = floor(p.posX - WET);
        int x1 = floor(p.posX + WET);
        int z0 = floor(p.posZ - WET);
        int z1 = floor(p.posZ + WET);
        return new double[]{Math.max(x0 + WET, x1 - WET), Math.min(x0 + 1 + WET, x1 + 1 - WET), Math.max(z0 + WET, z1 - WET), Math.min(z0 + 1 + WET, z1 + 1 - WET)};
    }

    private Step run(Step like, int tick) {
        return ground(start, like.from, like.drag, tick);
    }

    static Step ground(FastPlayer start, double height, double drag, int tick) {
        Step s = new Step();
        s.from = height;
        s.to = height;
        s.floor = height;
        s.grounded = true;
        s.stands = true;
        s.drag = drag;
        s.carry = drag;
        s.radius = groundPush(start, drag, false);
        s.stroll = W_PART * groundPush(start, drag, true);
        s.tick = tick;
        return s;
    }

    static Step[] paced(FastPlayer start, Step[] steps, boolean walks) {
        if (steps.length == 0 || !steps[0].grounded || steps[0].soft || steps[0].walks == walks) {
            return steps;
        }
        Step[] out = steps.clone();
        Step s = steps[0].copy();
        s.walks = walks;
        s.radius = s.jump && !walks ? W_PART * groundPush(start, s.drag, false) + MovementRules.SPRINT_JUMP_PUSH : groundPush(start, s.drag, walks);
        out[0] = s;
        if (steps.length > 1 && !steps[1].grounded && !steps[1].wet && !steps[1].sneaks) {
            out[1] = steps[1].copy();
            out[1].radius = walks ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        }
        return out;
    }

    private Step slowed(Step run) {
        Step s = run.copy();
        s.walks = true;
        s.radius = groundPush(run.drag, true);
        return s;
    }

    static Step[] soft(FastPlayer start, Step[] steps) {
        if (steps.length < 2 || !steps[0].jump || steps[0].soft || steps[0].wet || steps[0].slips) {
            return null;
        }
        Step[] out = paced(start, paced(start, steps, false), true);
        out[0].soft = true;
        out[0].walks = false;
        return out;
    }

    private double groundPush(double drag, boolean walks) {
        return groundPush(start, drag, walks);
    }

    private static double groundPush(FastPlayer start, double drag, boolean walks) {
        double speed = walks ? 0.10000000149011612 : Movement189.sprintSpeed(start.speed, start.slowness);
        return speed * MovementRules.GROUND_PUSH / (drag * drag * drag);
    }

    private Step read(int i, int keys, FastPlayer b, FastPlayer p, FastWorld w, boolean slowAir) {
        Step s = new Step();
        s.tick = i;
        s.from = b.posY;
        s.to = p.posY;
        s.wet = (p.medium & Movement189.MEDIUM_WATER) != 0;
        s.lifts = s.wet && (keys & FastMovement.JUMP) != 0;
        s.grounded = b.onGround && !s.wet;
        s.stands = p.onGround;
        s.floor = p.posY;
        if (b.onGround && p.onGround && Math.abs(p.posY - b.posY) < SAME && !held(w, b)) {
            s.stands = false;
            s.rises = true;
            s.floor = b.posY + b.motionY;
        }
        if (BLIPS && !b.onGround && p.onGround && b.motionY < 0.0 && !s.wet && Math.abs(p.posY - b.posY) < SAME && !held(w, b) && !held(w, p)) {
            s.stands = false;
            s.rises = true;
            s.floor = Math.max(b.posY + b.motionY, under(w, b));
        }
        s.jump = s.grounded && (keys & FastMovement.JUMP) != 0 && b.jumpTicks <= 1 && !p.onGround;
        s.bumps = p.collidedVertically && !p.onGround;
        s.ladder = !s.wet && (p.medium & Movement189.MEDIUM_LADDER) != 0;
        s.slips = s.bumps && s.jump && !roofed(w, b, p.posY + MovementRules.HEIGHT);
        if (s.slips && Math.abs(s.to - s.from) < SAME && !lowered(w, p, s.to + MovementRules.HEIGHT)) {
            s.slips = false;
            s.bumps = false;
            s.rises = true;
            s.floor = s.from + JUMP_RISE;
        }
        s.bumps &= !s.slips;
        s.bounces = p.onGround && p.motionY > 0.1;
        double wideX = p.posX - b.posX;
        double wideZ = p.posZ - b.posZ;
        s.cutX = b.motionX != 0.0 && Math.abs(b.motionX) < MovementRules.SPEED_CUT_1_8;
        s.cutZ = b.motionZ != 0.0 && Math.abs(b.motionZ) < MovementRules.SPEED_CUT_1_8;
        s.walks = b.collidedHorizontally;
        s.soft = SOFT && s.jump && !s.walks && !p.sprinting;
        double slip = (double) w.at(floor(b.posX), floor(b.posY) - 1, floor(b.posZ)).slipperiness * (double) MovementRules.AIR_DRAG;
        double drag = b.onGround ? slip : (double) MovementRules.AIR_DRAG;
        s.drag = drag;
        s.carry = drag;
        if (p.onGround && !s.bounces) {
            double most = Math.abs(wideX) > Math.abs(wideZ) ? wideX : wideZ;
            double after = Math.abs(wideX) > Math.abs(wideZ) ? p.motionX : p.motionZ;
            if (Math.abs(most) > 1.0e-3 && after != 0.0) {
                s.carry = after / most;
            }
        }
        if (s.wet) {
            s.drag = MovementRules.WATER_DRAG;
            s.carry = MovementRules.WATER_DRAG;
            s.radius = MovementRules.AIR_PUSH;
            s.kicks = KICKS && p.collidedHorizontally && Math.abs(p.motionY - WATER_KICK) < 1.0e-6;
        } else if (s.jump) {
            s.radius = b.collidedHorizontally || s.soft ? groundPush(slip, true) : W_PART * groundPush(slip, false) + MovementRules.SPRINT_JUMP_PUSH;
        } else if (b.onGround) {
            s.radius = groundPush(slip, b.collidedHorizontally);
            s.stroll = W_PART * groundPush(slip, true);
        } else {
            s.radius = slowAir ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        }
        s.sneaks = s.ladder && !p.onGround && !b.onGround && p.posY == b.posY && b.motionY < 0.0;
        if (s.sneaks) {
            s.radius *= SNEAK_PART;
        }
        if (p.collidedHorizontally) {
            s.signX = p.motionX == 0.0 ? touches(w, p, true) : 0;
            s.signZ = p.motionZ == 0.0 ? touches(w, p, false) : 0;
            s.stopX = s.signX != 0;
            s.stopZ = s.signZ != 0;
            s.wallX = p.posX;
            s.wallZ = p.posZ;
        }
        if (s.ladder) {
            s.cell = cell(b.posX, b.posZ);
        }
        s.climbs = !s.wet && p.collidedHorizontally && Math.abs(p.motionY - (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) < 1.0e-9;
        if (s.climbs) {
            s.cellAfter = cell(p.posX, p.posZ);
        }
        if (s.bounces) {
            s.slime = cell(p.posX, p.posZ);
        }
        if (p.onGround && p.posY > b.posY + 1.0e-6) {
            s.floor = b.onGround ? b.posY : under(w, b);
        }
        return s;
    }

    private static boolean roofed(FastWorld w, FastPlayer b, double at) {
        for (double[] box : boxes(w, floor(b.posX), floor(b.posZ), at - 0.1, at + 0.1)) {
            if (Math.abs(box[1] - at) < SAME && b.posX > box[0] - HALF && b.posX < box[3] + HALF && b.posZ > box[2] - HALF && b.posZ < box[5] + HALF) {
                return true;
            }
        }
        return false;
    }

    private static boolean lowered(FastWorld w, FastPlayer p, double head) {
        for (double[] box : boxes(w, floor(p.posX), floor(p.posZ), head - 0.1, head + JUMP_RISE)) {
            if (box[1] > head - SAME && box[1] < head + JUMP_RISE && p.posX > box[0] - HALF && p.posX < box[3] + HALF && p.posZ > box[2] - HALF && p.posZ < box[5] + HALF) {
                return true;
            }
        }
        return false;
    }

    private static boolean held(FastWorld w, FastPlayer b) {
        for (double[] box : boxes(w, floor(b.posX), floor(b.posZ), b.posY - 0.1, b.posY + 0.1)) {
            if (Math.abs(box[4] - b.posY) < SAME && b.posX > box[0] - HALF && b.posX < box[3] + HALF && b.posZ > box[2] - HALF && b.posZ < box[5] + HALF) {
                return true;
            }
        }
        return false;
    }

    private double under(FastWorld w, FastPlayer b) {
        double top = -1.0e9;
        for (double[] box : boxes(w, floor(b.posX), floor(b.posZ), b.posY - 4.0, b.posY + 1.0e-9)) {
            if (box[4] <= b.posY + 1.0e-9 && b.posX > box[0] - HALF && b.posX < box[3] + HALF && b.posZ > box[2] - HALF && b.posZ < box[5] + HALF) {
                top = Math.max(top, box[4]);
            }
        }
        return top;
    }

    private static int touches(FastWorld w, FastPlayer p, boolean alongX) {
        for (double[] r : boxes(w, floor(p.posX), floor(p.posZ), p.posY, p.posY + MovementRules.HEIGHT)) {
            double x0 = r[0] - HALF;
            double x1 = r[3] + HALF;
            double z0 = r[2] - HALF;
            double z1 = r[5] + HALF;
            if (alongX ? p.posZ > z0 - 0.3 && p.posZ < z1 + 0.3 : p.posX > x0 && p.posX < x1) {
                double lo = alongX ? x0 : z0;
                double hi = alongX ? x1 : z1;
                double at = alongX ? p.posX : p.posZ;
                if (Math.abs(at - lo) < SAME) {
                    return 1;
                }
                if (Math.abs(at - hi) < SAME) {
                    return -1;
                }
            }
        }
        return 0;
    }

    boolean rungs(Step s, int tick) {
        return at(tick).at((int) s.cell[0], floor(s.from), (int) s.cell[2]).has(BlockKind.LADDER);
    }

    static double[] cell(double x, double z) {
        int cx = floor(x);
        int cz = floor(z);
        return new double[]{cx, cx + 1, cz, cz + 1};
    }

    static List<double[]> boxes(FastWorld w, int cx, int cz, double low, double high) {
        List<double[]> out = new ArrayList<double[]>();
        for (int x = cx - 3; x <= cx + 3; x++) {
            for (int z = cz - 3; z <= cz + 3; z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind kind = w.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = kind.boxes;
                        int o = 6 * q;
                        double[] box = {x + b[o], y + b[o + 1], z + b[o + 2], x + b[o + 3], y + b[o + 4], z + b[o + 5]};
                        if (box[4] > low - 1.0e-9 && box[1] < high + 1.0e-9) {
                            out.add(box);
                        }
                    }
                }
            }
        }
        return out;
    }

    static double[] wide(double[] box) {
        return new double[]{box[0] - HALF, box[3] + HALF, box[2] - HALF, box[5] + HALF};
    }

    double[][] sweep(Step s, double x, double z, int tick) {
        return around(s, 0, 0, x, z, tick);
    }

    double[][] still(Step s, double x, double z, int tick) {
        return around(s, 1, 1, x, z, tick);
    }

    double[][] tops(Step s, double x, double z, int tick) {
        return around(s, 2, 2, x, z, tick);
    }

    double[][] lids(Step s, double x, double z, int tick) {
        return around(s, 3, 3, x, z, tick);
    }

    double[][] ends(Step s, double x, double z, int tick) {
        return around(s, 4, 4, x, z, tick);
    }

    double[][] edges(Step s, double x, double z, int tick) {
        return around(s, 5, s.to > s.from + SAME ? 4 : 5, x, z, tick);
    }

    double[][] trips(Step s, double x, double z, int tick) {
        return around(s, 6, 7, x, z, tick);
    }

    double[][] pools(Step s, double x, double z, int tick) {
        return around(s, 7, 6, x, z, tick);
    }

    double[][] kicked(Step s, double x, double z, int tick) {
        int cx = floor(x);
        int cz = floor(z);
        FastWorld w = at(tick);
        double low = s.from + MovementRules.STEP_HEIGHT + (s.to - s.from) * MovementRules.WATER_DRAG - 0.02;
        double high = low + MovementRules.HEIGHT;
        List<double[]> out = new ArrayList<double[]>();
        for (double[] b : boxes(w, cx, cz, low, high)) {
            if (b[4] > low + SAME && b[1] < high - SAME) {
                out.add(wide(b));
            }
        }
        for (int bx = cx - 2; bx <= cx + 2; bx++) {
            for (int bz = cz - 2; bz <= cz + 2; bz++) {
                for (int y = floor(low); y <= floor(high); y++) {
                    if (w.at(bx, y, bz).has(BlockKind.WATER)) {
                        out.add(new double[]{bx - HALF, bx + 1 + HALF, bz - HALF, bz + 1 + HALF});
                    }
                }
            }
        }
        return widest(out).toArray(new double[0][]);
    }

    private double[][] around(Step s, int slot, int what, double x, double z, int tick) {
        int cx = floor(x);
        int cz = floor(z);
        List<double[]> through = what < 2 && passing != null && tick >= 0 && tick < passing.length && passing[tick] != null ? passing[tick] : NONE;
        if (!through.isEmpty()) {
            return gather(s, what, cx, cz, at(tick), through);
        }
        List<double[]> free = what < 2 && tick + offset <= MOST_INSIDE ? inside() : NONE;
        long key = ((long) era(tick) << 48) ^ ((long) (cx & 0xffffff) << 24) ^ (cz & 0xffffff) ^ (free.isEmpty() ? 0L : 1L << 62);
        Map<Long, double[][]> known = s.known(slot);
        double[][] out = known.get(key);
        if (out == null) {
            out = gather(s, what, cx, cz, at(tick), free);
            known.put(key, out);
        }
        return out;
    }

    void passes(double[] x, double[] z, Step[] now, int first, int n) {
        passing = null;
        if (!PASSES || eraCount() < 2) {
            return;
        }
        List<double[]> before = NONE;
        for (int t = first; t < n; t++) {
            boolean unknown = t < first + 2;
            if (!unknown && before.isEmpty() && era(t) == era(t - 1)) {
                continue;
            }
            List<double[]> in = overlapped(at(t), x[t], now[t].from, z[t]);
            if (!in.isEmpty()) {
                List<double[]> had = boxes(at(t - (unknown ? CLOSED_WITHIN : 1)), floor(x[t]), floor(z[t]), now[t].from, now[t].from + MovementRules.HEIGHT);
                List<double[]> kept = before;
                in.removeIf(b -> among(had, b) && !among(kept, b));
            }
            before = in;
            if (!in.isEmpty()) {
                if (passing == null) {
                    passing = new List[n];
                }
                passing[t] = in;
            }
        }
    }

    private static List<double[]> overlapped(FastWorld w, double x, double y, double z) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] b : boxes(w, floor(x), floor(z), y, y + MovementRules.HEIGHT)) {
            double[] r = wide(b);
            if (b[4] > y + SAME && b[1] < y + MovementRules.HEIGHT - SAME && r[0] + SAME < x && r[1] - SAME > x && r[2] + SAME < z && r[3] - SAME > z) {
                out.add(b);
            }
        }
        return out;
    }

    private List<double[]> inside() {
        if (inside == null) {
            inside = overlapped(at(-offset), start.posX, start.posY, start.posZ);
        }
        return inside;
    }

    private static boolean among(List<double[]> all, double[] box) {
        for (double[] other : all) {
            if (Arrays.equals(other, box)) {
                return true;
            }
        }
        return false;
    }

    private static double[][] gather(Step s, int what, int cx, int cz, FastWorld w, List<double[]> free) {
        List<double[]> out = new ArrayList<double[]>();
        double low = what == 1 ? s.jump && s.rises ? s.to + MovementRules.STEP_HEIGHT : s.to : Math.min(Math.min(s.from, s.to), s.floor);
        double high = (what == 1 ? s.to : Math.max(s.from, s.to)) + MovementRules.HEIGHT;
        if (what < 2) {
            for (double[] b : boxes(w, cx, cz, low, high)) {
                if (b[4] > low + 1.0e-9 && b[1] < high - 1.0e-9 && !among(free, b)) {
                    out.add(wide(b));
                }
            }
            if (what == 0 && s.slips && s.to <= s.from + SAME) {
                for (double[] b : boxes(w, cx, cz, high - 0.1, high + JUMP_RISE)) {
                    if (b[1] > high - SAME && b[1] < high + JUMP_RISE) {
                        out.add(wide(b));
                    }
                }
            }
            if (what == 0 && !s.wet) {
                out.addAll(waters(w, cx, cz, s.from));
            }
            if (what == 0 && !s.ladder && !s.wet) {
                int y = floor(s.from);
                for (int x = cx - 2; x <= cx + 2; x++) {
                    for (int z = cz - 2; z <= cz + 2; z++) {
                        if (w.at(x, y, z).has(BlockKind.LADDER)) {
                            out.add(new double[]{x, x + 1, z, z + 1});
                        }
                    }
                }
            }
        } else if (what == 7) {
            for (double[] b : boxes(w, cx, cz, Math.min(s.floor, s.from), Math.max(s.floor, s.from))) {
                if (b[4] > s.floor + SAME && b[1] < Math.max(s.floor, s.from) && b[4] <= s.from + MovementRules.STEP_HEIGHT) {
                    out.add(wide(b));
                }
            }
            return out.toArray(new double[0][]);
        } else if (what == 6) {
            return joined(waters(w, cx, cz, s.from)).toArray(new double[0][]);
        } else if (what == 5) {
            for (double[] b : boxes(w, cx, cz, high - 0.1, high + JUMP_RISE)) {
                if (b[1] > high - SAME && b[1] < high + JUMP_RISE) {
                    out.add(wide(b));
                }
            }
            return joined(out).toArray(new double[0][]);
        } else {
            double at = what == 2 ? s.floor : what == 4 ? s.to : s.to + MovementRules.HEIGHT;
            for (double[] b : boxes(w, cx, cz, at - 0.1, at + 0.1)) {
                if (Math.abs((what != 3 ? b[4] : b[1]) - at) < SAME) {
                    out.add(wide(b));
                }
            }
            return joined(out).toArray(new double[0][]);
        }
        return widest(out).toArray(new double[0][]);
    }

    private static List<double[]> waters(FastWorld w, int cx, int cz, double feet) {
        List<double[]> out = new ArrayList<double[]>();
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                for (int y = floor(feet + WET_LOW); y <= floor(feet + WET_HIGH); y++) {
                    if (w.at(x, y, z).has(BlockKind.WATER)) {
                        out.add(new double[]{x - WET, x + 1 + WET, z - WET, z + 1 + WET});
                    }
                }
            }
        }
        return out;
    }

    private static List<double[]> widest(List<double[]> rects) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : rects) {
            boolean inside = false;
            for (int i = out.size() - 1; i >= 0 && !inside; i--) {
                double[] o = out.get(i);
                inside = o[0] <= r[0] && o[1] >= r[1] && o[2] <= r[2] && o[3] >= r[3];
                if (!inside && r[0] <= o[0] && r[1] >= o[1] && r[2] <= o[2] && r[3] >= o[3]) {
                    out.remove(i);
                }
            }
            if (!inside) {
                out.add(r);
            }
        }
        return out;
    }

    static List<double[]> joined(List<double[]> rects) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : rects) {
            for (int first = 0; first < 2; first++) {
                double[] big = r.clone();
                grow(big, rects, first == 0);
                grow(big, rects, first != 0);
                boolean known = false;
                for (double[] o : out) {
                    known |= o[0] <= big[0] + SAME && o[1] >= big[1] - SAME && o[2] <= big[2] + SAME && o[3] >= big[3] - SAME;
                }
                if (!known) {
                    out.add(big);
                }
            }
        }
        return out;
    }

    private static void grow(double[] big, List<double[]> rects, boolean alongX) {
        int a = alongX ? 0 : 2;
        int b = alongX ? 2 : 0;
        for (boolean more = true; more; ) {
            more = false;
            for (double[] r : rects) {
                if (r[b] <= big[b] + SAME && r[b + 1] >= big[b + 1] - SAME && r[a] < big[a + 1] && r[a + 1] > big[a]
                        && (r[a] < big[a] - SAME || r[a + 1] > big[a + 1] + SAME)) {
                    big[a] = Math.min(big[a], r[a]);
                    big[a + 1] = Math.max(big[a + 1], r[a + 1]);
                    more = true;
                }
            }
        }
    }

    static int floor(double v) {
        return (int) Math.floor(v);
    }
}
