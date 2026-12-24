package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class TailAim {

    public static final int MAX_TICKS = 128;

    private static final double GROUND_THRUST = 0.13;
    private static final double JUMP_THRUST = 0.1974;
    private static final double AIR_THRUST = 0.026;
    private static final double GROUND_FRICTION = 0.546;
    private static final double AIR_FRICTION = 0.91;
    private static final double STANDING_FALL = -0.0784;
    private static final double SPEED_PER_LEVEL = 0.2;
    private static final double SLOWNESS_PER_LEVEL = 0.15;
    private static final double LIFT = 0.42;
    private static final double LIFT_PER_LEVEL = 0.1;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final double INERTIA = 0.005;
    private static final double LEVEL = 1.0e-6;
    private static final double REACH_SLACK = 0.35;
    private static final double AIM_INSET = 0.03;
    private static final double INSET_SHARE = 0.25;
    private static final double CORRECTABLE = 0.6;
    private static final double STRAFE = 45.0;
    private static final int LONGEST_RUN = 11;
    private static final int LONGEST_AIR = 40;
    private static final int CORRECTIONS = 3;
    private static final int[] LEAD_RUNS = {0, 1, 2, 4, 6, 8, 11};
    private static final int[] AIR_LEAD = {-1};
    private static final int LEAD_TICKS = 30;
    private static final double LEAD_DROP = 6.0;
    private static final double TAIL_DROP = 3.0;
    private static final int LADDER_BELOW = 4;
    private static final int CLIMB_TICKS = 60;

    public static final class Tail {
        public int ticks = Integer.MAX_VALUE;
        public double miss = Double.POSITIVE_INFINITY;
        public int[] keys;
        public float[] yaws;

        public boolean landed() {
            return miss == 0.0;
        }

        boolean improvedBy(int otherTicks, double otherMiss) {
            if (otherMiss == 0.0) return miss != 0.0 || otherTicks < ticks;
            return miss != 0.0 && otherMiss < miss - 1.0e-9;
        }
    }

    private static final class Box {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double y;
        final double insetX;
        final double insetZ;

        Box(double x0, double x1, double z0, double z1, double y) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.y = y;
            this.insetX = Math.min(AIM_INSET, (x1 - x0) * INSET_SHARE);
            this.insetZ = Math.min(AIM_INSET, (z1 - z0) * INSET_SHARE);
        }

        double nearX(double x) {
            return clamp(x, x0, x1);
        }

        double nearZ(double z) {
            return clamp(z, z0, z1);
        }

        double insideX(double x) {
            return clamp(x, x0 + insetX, x1 - insetX);
        }

        double insideZ(double z) {
            return clamp(z, z0 + insetZ, z1 - insetZ);
        }

        double distance(double x, double z) {
            double dx = nearX(x) - x;
            double dz = nearZ(z) - z;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final Movement189 movement;
    private final Box goal;
    private final Box[] boxes;

    private final int[] keys = new int[MAX_TICKS];
    private final float[] yaws = new float[MAX_TICKS];
    private final double[] weight = new double[MAX_TICKS + 2];
    private final FastPlayer walker = new FastPlayer();
    private final FastPlayer climber = new FastPlayer();
    private final FastPlayer leader = new FastPlayer();
    private final FastPlayer landing = new FastPlayer();

    private Box target;
    private boolean ladder;
    private final int[] leadKeys = new int[LEAD_TICKS];
    private final float[] leadYaws = new float[LEAD_TICKS];
    private int lead;
    private double driftX;
    private double driftZ;
    private double reach;
    private int groundTicks;
    private int offAt;
    private int crossedAt;
    private double crossedX;
    private double crossedZ;
    private long ticks;

    public TailAim(FastWorld world, FastWorld[] timeline, AABB region) {
        this.world = world;
        this.timeline = timeline;
        this.movement = Movement189.on(world);
        this.goal = new Box(region.min.x, region.max.x, region.min.z, region.max.z, region.min.y);
        this.target = goal;
        this.boxes = boxes();
    }

    public long ticks() {
        return ticks;
    }

    public void oneHop(FastPlayer from, int tick, int limit, Tail best) {
        lead = 0;
        hop(from, tick, limit, best);
    }

    public void twoHops(FastPlayer from, int tick, int limit, int headings, Tail best) {
        if (from.inWater || from.inWeb) return;
        double toward = Angles.deg(Math.atan2(-((goal.x0 + goal.x1) * 0.5 - from.posX), (goal.z0 + goal.z1) * 0.5 - from.posZ));
        for (int h = 0; h < headings; h++) {
            float yaw = (float) (toward + 360.0 * h / headings);
            for (int run : from.onGround ? LEAD_RUNS : AIR_LEAD) {
                if (lead(from, tick, yaw, run)) {
                    hop(landing, tick + lead, limit, best);
                }
            }
        }
    }

    private Box[] boxes() {
        List<Box> out = new ArrayList<Box>();
        out.add(goal);
        FastWorld w = worldAt(0);
        for (int x = (int) Math.floor(goal.x0 - 1.0); x <= (int) Math.floor(goal.x1 + 1.0); x++) {
            for (int z = (int) Math.floor(goal.z0 - 1.0); z <= (int) Math.floor(goal.z1 + 1.0); z++) {
                for (int y = (int) Math.floor(goal.y) - LADDER_BELOW; y <= (int) Math.floor(goal.y); y++) {
                    if (w.at(x, y, z).has(BlockKind.LADDER)) {
                        out.add(new Box(x + 0.02, x + 0.98, z + 0.02, z + 0.98, y + 0.01));
                    }
                }
            }
        }
        return out.toArray(new Box[0]);
    }

    private FastWorld worldAt(int tick) {
        return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private void play(FastPlayer p, int tick, int key, float yaw) {
        p.yaw = yaw;
        movement.world(worldAt(tick));
        movement.tick(p, key);
        ticks++;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private static double heading(double dx, double dz) {
        return Angles.deg(Math.atan2(-dx, dz));
    }

    private static int ticksToCross(double y, double motionY, double level) {
        boolean above = y >= level;
        for (int k = 1; k <= LONGEST_AIR; k++) {
            if (Math.abs(motionY) < INERTIA) motionY = 0.0;
            y += motionY;
            motionY = (motionY - GRAVITY) * DRAG;
            if (y >= level) above = true;
            else if (above) return k;
            else if (motionY <= 0.0) return -1;
        }
        return -1;
    }

    private boolean lead(FastPlayer from, int tick, float yaw, int run) {
        leader.copyFrom(from);
        boolean aired = !from.onGround;
        double lowest = Math.min(from.posY, goal.y) - LEAD_DROP;
        for (int i = 0; i < LEAD_TICKS; i++) {
            if (i <= run && !leader.onGround) {
                return false;
            }
            leadKeys[i] = FastMovement.W | FastMovement.SPRINT | (i == run ? FastMovement.JUMP : 0);
            leadYaws[i] = yaw;
            play(leader, tick + i, leadKeys[i], yaw);
            if (leader.posY < lowest || leader.inWater) {
                return false;
            }
            if (!leader.onGround) {
                aired = true;
            } else if (aired) {
                landing.copyFrom(leader);
                lead = i + 1;
                return true;
            }
        }
        return false;
    }

    private void hop(FastPlayer from, int tick, int limit, Tail best) {
        if ((from.medium & Movement189.MEDIUM_WATER) != 0 || from.inWater || from.inWeb) return;
        for (int i = 0; i < boxes.length; i++) {
            target = boxes[i];
            ladder = i > 0;
            if (from.onGround) {
                hopTo(from, tick, limit, best);
            } else {
                int air = ticksToCross(from.posY, from.motionY, target.y);
                if (air > 0) aim(from, tick, limit, 0, air, false, best);
            }
        }
    }

    private void hopTo(FastPlayer from, int tick, int limit, Tail best) {
        int jumped = ticksToCross(from.posY, LIFT + LIFT_PER_LEVEL * from.jumpBoost, target.y);
        int fallen = from.posY > target.y + LEVEL ? ticksToCross(from.posY, STANDING_FALL, target.y) : -1;
        int run = jumped > 0 ? from.jumpTicks > 1 ? 1 : 0 : LONGEST_RUN + 1;
        int last = fallen > 0 ? 2 * LONGEST_RUN : LONGEST_RUN;
        for (; run <= last; run++) {
            boolean jump = run <= LONGEST_RUN;
            int on = jump ? run : run - LONGEST_RUN;
            aim(from, tick, limit, on, on + (jump ? jumped : fallen), jump, best);
        }
    }

    private void aim(FastPlayer from, int tick, int limit, int run, int total, boolean jump, Tail best) {
        if (total < 2 || total + 2 + lead >= MAX_TICKS || tick + total > limit) {
            return;
        }
        if (best.landed() && lead + total >= best.ticks) {
            return;
        }
        double ground = GROUND_THRUST * (1.0 + SPEED_PER_LEVEL * from.speed) * Math.max(0.0, 1.0 - SLOWNESS_PER_LEVEL * from.slowness);
        int last = total - 2;
        double carried = 0.0;
        reach = 0.0;
        for (int i = last; i >= 0; i--) {
            boolean running = i < run;
            boolean jumping = jump && i == run;
            carried = i == last ? 1.0 : 1.0 + (running || jumping ? GROUND_FRICTION : AIR_FRICTION) * carried;
            weight[i] = carried * (running ? ground : jumping ? ground + JUMP_THRUST : AIR_THRUST);
            reach += weight[i];
        }
        driftX = from.posX + from.motionX * carried;
        driftZ = from.posZ + from.motionZ * carried;
        if (target.distance(driftX, driftZ) - reach > REACH_SLACK) {
            return;
        }
        groundTicks = jump ? run + 1 : 0;
        boolean canHold = jump && run >= 2;
        for (int side = 1; side >= -1; side -= 2) {
            if (!bend(from, tick, run, total, jump, evenSplit(total), true, side, best)) {
                if (canHold && side == 1 && offAt >= run - 1) hold(from, tick, run, total, best);
                return;
            }
        }
        if (!jump || run >= total - 2) return;
        for (int side = 1; side >= -1; side -= 2) {
            if (!bend(from, tick, run, total, true, run + 1, false, side, best)) return;
        }
    }

    private int evenSplit(int total) {
        double before = 0.0;
        int split = 0;
        while (split < total - 2 && before < reach * 0.5) before += weight[split++];
        return split;
    }

    private boolean bend(FastPlayer from, int tick, int run, int total, boolean jump, int split, boolean stretch, int side,
                         Tail best) {
        double firstReach = 0.0;
        for (int i = 0; i < split; i++) firstReach += weight[i];
        double secondReach = reach - firstReach;
        double aimX = target.insideX(driftX);
        double aimZ = target.insideZ(driftZ);
        for (int pass = 0; pass < CORRECTIONS; pass++) {
            double dx = aimX - driftX;
            double dz = aimZ - driftZ;
            double distance = Math.sqrt(dx * dx + dz * dz);
            double base = distance < 1.0e-9 ? 0.0 : heading(dx, dz);
            double first = base;
            double second = base;
            boolean straight = distance >= reach;
            if (!straight) {
                double shortest = Math.abs(firstReach - secondReach);
                if (distance < shortest) {
                    if (!stretch) return true;
                    distance = shortest + 1.0e-9;
                }
                first = base + side * corner(firstReach, distance, secondReach);
                second = base - side * corner(secondReach, distance, firstReach);
            }
            for (int i = 0; i < total + 2; i++) press(lead + i, i < split ? first : second, jump && i == run);
            double miss = roll(from, tick, total + 2);
            if (offAt >= 0) return false;
            keep(miss, best);
            if (miss == 0.0) return false;
            if (straight) return false;
            if (miss > CORRECTABLE) return true;
            aimX += target.insideX(crossedX) - crossedX;
            aimZ += target.insideZ(crossedZ) - crossedZ;
        }
        return true;
    }

    private static double corner(double beside, double base, double opposite) {
        return Angles.deg(Math.acos(clamp((beside * beside + base * base - opposite * opposite) / (2.0 * beside * base), -1.0, 1.0)));
    }

    private void hold(FastPlayer from, int tick, int run, int total, Tail best) {
        for (int side = 1; side >= -1; side -= 2) {
            double heading = heading(target.insideX(driftX) - driftX, target.insideZ(driftZ) - driftZ);
            for (int pass = 0; pass < CORRECTIONS; pass++) {
                double held = run;
                double free = 0.0;
                boolean stands = true;
                int halvings = pass == 0 ? 8 : 12;
                for (int k = 0; k <= halvings && stands; k++) {
                    double mid = k == 0 ? held : 0.5 * (free + held);
                    pressHeld(run, total, heading, mid, side);
                    walker.copyFrom(from);
                    boolean on = true;
                    for (int i = 0; i < run && on; i++) {
                        play(walker, tick + i, keys[lead + i], yaws[lead + i]);
                        on = walker.onGround;
                    }
                    if (on) {
                        held = mid;
                    } else if (k > 0) {
                        free = mid;
                    } else {
                        stands = false;
                    }
                }
                if (!stands) {
                    break;
                }
                pressHeld(run, total, heading, held, side);
                double miss = roll(from, tick, total + 2);
                keep(miss, best);
                if (miss == 0.0) return;
                if (miss > CORRECTABLE) break;
                double errorX = target.insideX(crossedX) - crossedX;
                double errorZ = target.insideZ(crossedZ) - crossedZ;
                double alongX = -StrictMath.sin(Angles.rad(heading));
                double alongZ = StrictMath.cos(Angles.rad(heading));
                heading += Angles.deg((errorZ * alongX - errorX * alongZ) / Math.max(0.5, reach));
            }
        }
    }

    private void press(int at, double heading, boolean jump) {
        keys[at] = FastMovement.W | FastMovement.SPRINT | (jump ? FastMovement.JUMP : FastMovement.A);
        yaws[at] = (float) (jump ? heading : heading + STRAFE);
    }

    private void pressHeld(int run, int total, double heading, double held, int side) {
        for (int i = 0; i < total + 2; i++) {
            double turn = i < run ? clamp(held - i, 0.0, 1.0) * 180.0 * side : 0.0;
            press(lead + i, heading + turn, i == run);
        }
    }

    private void keep(double miss, Tail best) {
        if (miss == Double.POSITIVE_INFINITY || ladder && miss != 0.0) return;
        int length = lead + crossedAt;
        if (!best.improvedBy(length, miss)) return;
        best.ticks = length;
        best.miss = miss;
        best.keys = Arrays.copyOf(keys, length);
        best.yaws = Arrays.copyOf(yaws, length);
        if (lead > 0) {
            System.arraycopy(leadKeys, 0, best.keys, 0, lead);
            System.arraycopy(leadYaws, 0, best.yaws, 0, lead);
        }
    }

    private double roll(FastPlayer from, int tick, int count) {
        offAt = -1;
        crossedAt = 0;
        walker.copyFrom(from);
        for (int i = 0; i < count; i++) {
            double beforeX = walker.posX;
            double beforeY = walker.posY;
            double beforeZ = walker.posZ;
            boolean wasGrounded = walker.onGround;
            if (i < groundTicks && !wasGrounded) {
                offAt = i;
                return Double.POSITIVE_INFINITY;
            }
            int key = keys[lead + i];
            play(walker, tick + i, key, yaws[lead + i]);
            crossedAt = i + 1;
            if (ladder) {
                if (i >= groundTicks && (walker.medium & Movement189.MEDIUM_LADDER) != 0) {
                    int climb = climb(walker, tick + i + 1, lead + i + 1);
                    crossedAt += Math.max(0, climb);
                    return climb < 0 ? Double.POSITIVE_INFINITY : 0.0;
                }
            }
            if (walker.onGround && Math.abs(walker.posY - target.y) < LEVEL) return crossed(walker.posX, walker.posZ, !ladder);
            if (beforeY >= target.y && walker.posY < target.y && walker.motionY < 0.0 && !walker.onGround) {
                return crossed(beforeX, beforeZ, false);
            }
            if (!wasGrounded && walker.onGround && (key & FastMovement.JUMP) == 0) return Double.POSITIVE_INFINITY;
            if (walker.posY < target.y - TAIL_DROP) return Double.POSITIVE_INFINITY;
        }
        return Double.POSITIVE_INFINITY;
    }

    private double crossed(double x, double z, boolean lands) {
        crossedX = x;
        crossedZ = z;
        double miss = target.distance(x, z);
        return lands && miss == 0.0 ? 0.0 : Math.max(LEVEL, miss);
    }

    private int climb(FastPlayer from, int tick, int at) {
        int longest = Math.min(CLIMB_TICKS, MAX_TICKS - at - 2);
        for (int side = 0; side < 4; side++) {
            float yaw = 90f * side;
            climber.copyFrom(from);
            for (int i = 0; i < longest; i++) {
                play(climber, tick + i, FastMovement.W, yaw);
                if (climber.onGround && Math.abs(climber.posY - goal.y) < LEVEL && goal.distance(climber.posX, climber.posZ) == 0.0) {
                    Arrays.fill(keys, at, at + i + 1, FastMovement.W);
                    Arrays.fill(yaws, at, at + i + 1, yaw);
                    return i + 1;
                }
                if (climber.posY < from.posY - 0.4 || climber.posY > goal.y + 1.5) break;
                if (i == 7 && climber.posY < from.posY + 0.1) break;
            }
        }
        return -1;
    }
}
