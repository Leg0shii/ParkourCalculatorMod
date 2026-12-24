package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.WindowScene;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ThrustCatch {

    static final class Way {
        final FastPlayer[] trace;
        final int[] keys;
        final String name;
        double[] yaw;
        int[] set;
        double value = Double.MAX_VALUE;

        Way(FastPlayer[] trace, int[] keys, String name) {
            this.trace = trace;
            this.keys = keys;
            this.name = name;
        }
    }

    private static final double SLIDE = 0.15;
    private static final double LIFTS = (0.2 - 0.08) * 0.9800000190734863;
    private static final double SAME = 1.0e-6;
    private static final double STEP = 0.13;
    private static final double INSIDE = 0.02;
    private static final int[] SHIFTS = {1, -1, 0, 2, -2, 3};
    private static final int[] SNEAKS = {0, 1, -1, 2, -2, 3, -3};

    private static final int ROOFS = 6;
    private static final int[] ONE_HAND = {0};
    private static final int[] HANDS = {0, 1, 2, 3, -1, 4, -2, 5};
    private static final double BODY = 1.8;
    private static final double NEAR = 0.5;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer[] trace;
    private final int[] keys;
    private final int n;
    private final Set<String> known = new HashSet<String>();
    private final List<Way> ways = new ArrayList<Way>();

    ThrustCatch(FastWorld world, FastWorld[] worlds, FastPlayer[] trace, int[] keys) {
        this.world = world;
        this.worlds = worlds;
        this.trace = trace;
        this.keys = keys;
        n = keys.length;
    }

    List<Way> ways(int most) {
        known.add(heights(trace) + 0);
        for (int shift : SHIFTS) {
            for (int more : SNEAKS) {
                for (int t = 1; t < n; t++) {
                    if (onLadder(t) && !onLadder(t - 1)) {
                        for (int bumps = 0; bumps <= ROOFS; bumps++) {
                            for (int hand : bumps == 0 ? ONE_HAND : HANDS) {
                                Way way = way(t, shift, more, bumps, hand);
                                if (way != null && known.add(heights(way.trace) + bumps) && ways.size() < most) {
                                    ways.add(way);
                                }
                            }
                        }
                    }
                }
            }
        }
        return ways;
    }

    private static String heights(FastPlayer[] trace) {
        long[] out = new long[trace.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = Math.round(trace[t].posY * 1.0e4);
        }
        return Arrays.toString(out);
    }

    private boolean onLadder(int t) {
        return (trace[t + 1].medium & Movement189.MEDIUM_LADDER) != 0;
    }

    private boolean lifts(int t) {
        return trace[t + 1].collidedHorizontally && Math.abs(trace[t + 1].motionY - LIFTS) < SAME;
    }

    private Way way(int first, int shift, int more, int bumps, int hand) {
        int climbs = first;
        while (climbs < n && onLadder(climbs) && !lifts(climbs)) {
            climbs++;
        }
        int touch = first + shift;
        if (climbs == first || climbs >= n || !onLadder(climbs) && !lifts(climbs) || touch < 1 || touch >= climbs || trace[touch].onGround || trace[touch + 1].onGround) {
            return null;
        }
        int sneaks = more;
        for (int t = first; t <= climbs; t++) {
            sneaks += (keys[t] & FastMovement.SNEAK) != 0 ? 1 : 0;
        }
        if (sneaks < 0 || sneaks > climbs + 1 - touch) {
            return null;
        }
        FastPlayer[] out = new FastPlayer[n + 1];
        for (int t = 0; t <= n; t++) {
            out[t] = trace[t].copy();
        }
        int[] pressed = keys.clone();
        int roofs = 0;
        int bump = -1;
        double[] roof = null;
        int bx = PlanCalmModel.floor(trace[first].posX);
        int bz = PlanCalmModel.floor(trace[first].posZ);
        pressed[climbs] = pressed[climbs] & ~FastMovement.SNEAK | (sneaks > 0 ? FastMovement.SNEAK : 0);
        for (int t = Math.min(first, touch); t < climbs; t++) {
            pressed[t] = pressed[t] & ~FastMovement.SNEAK | (t > climbs - sneaks ? FastMovement.SNEAK : 0);
            boolean on = t >= touch;
            out[t + 1].medium = on ? trace[first + 1].medium : trace[first].medium;
            if (on && t < first) {
                into(out[t], bx, bz);
            }
        }
        for (int t = Math.min(first, touch); t < n; t++) {
            FastPlayer a = out[t];
            FastPlayer b = out[t + 1];
            double fall = a.motionY;
            boolean on = (b.medium & Movement189.MEDIUM_LADDER) != 0;
            if (on) {
                if (t < climbs && !world(t).at(bx, PlanCalmModel.floor(a.posY), bz).has(BlockKind.LADDER)) {
                    return null;
                }
                fall = Math.max(fall, -SLIDE);
                if ((pressed[t] & FastMovement.SNEAK) != 0 && fall < 0.0) {
                    fall = 0.0;
                }
            }
            double y = a.posY + fall;
            if (trace[t + 1].collidedVertically) {
                if (y > trace[t + 1].posY + SAME || a.posY < trace[t + 1].posY - SAME) {
                    return null;
                }
                return done(out, pressed, "touch " + first + (shift < 0 ? "" : "+") + shift + " sneaks " + sneaks + (bumps > 0 ? " roof " + bumps : "") + (hand == 0 ? "" : " hand " + hand), bump, roof, hand);
            }
            if (roofs < bumps && t >= climbs && fall > 0.0) {
                List<double[]> all = roofs(t, a, fall);
                if (roofs + all.size() >= bumps) {
                    roof = all.get(bumps - roofs - 1);
                    bump = t;
                    y = roof[4] - BODY;
                    fall = 0.0;
                    b.collidedVertically = true;
                }
                roofs += all.size();
            }
            boolean ladder = t < climbs || world(t).at(PlanCalmModel.floor(b.posX), PlanCalmModel.floor(y), PlanCalmModel.floor(b.posZ)).has(BlockKind.LADDER);
            boolean lifted = lifts(t) && ladder;
            if (t >= climbs && t + 1 < n) {
                out[t + 2].medium = ladder ? out[t + 2].medium | Movement189.MEDIUM_LADDER : out[t + 2].medium & ~Movement189.MEDIUM_LADDER;
            }
            double next = ((lifted ? 0.2 : fall) - 0.08) * 0.9800000190734863;
            lift(b, y, next);
            if (t >= climbs && Math.abs(y - trace[t + 1].posY) < 1.0e-9 && Math.abs(next - trace[t + 1].motionY) < 1.0e-9) {
                return done(out, pressed, "touch " + first + (shift < 0 ? "" : "+") + shift + " sneaks " + sneaks + (bumps > 0 ? " roof " + bumps : "") + (hand == 0 ? "" : " hand " + hand), bump, roof, hand);
            }
        }
        return null;
    }

    private FastWorld world(int t) {
        return worlds == null || worlds.length == 0 ? world : worlds[Math.min(t, worlds.length - 1)];
    }

    private static Way done(FastPlayer[] out, int[] keys, String name, int bump, double[] roof, int hand) {
        FastPlayer[] trace = hand == 0 ? out : LadderHandover.moved(out, hand);
        if (trace == null || roof == null) {
            return trace == null || name.contains(" roof ") ? null : new Way(trace, keys, name);
        }
        FastPlayer at = trace[bump];
        if (at.collidedHorizontally && (at.motionX == 0.0 && (at.posX <= roof[0] || at.posX >= roof[1]) || at.motionZ == 0.0 && (at.posZ <= roof[2] || at.posZ >= roof[3]))) {
            return null;
        }
        for (int axis = 0; axis < 2; axis++) {
            double low = roof[2 * axis] + INSIDE;
            double high = roof[2 * axis + 1] - INSIDE;
            double was = at(at, axis);
            double edge = Math.max(low, Math.min(high, was));
            if (edge == was) {
                continue;
            }
            for (int t = bump; t > 0 && (edge - was) * (edge - at(trace[t], axis)) > 0.0; t--) {
                move(trace[t], axis, edge);
            }
            int until = bump + 1;
            while (until < trace.length && !held(trace[until], axis)) {
                until++;
            }
            if (until == trace.length) {
                continue;
            }
            double step = (at(trace[until], axis) - edge) / (until - bump);
            if (Math.abs(step) > STEP) {
                return null;
            }
            for (int t = bump + 1; t < until; t++) {
                move(trace[t], axis, edge + step * (t - bump));
            }
        }
        for (int t = 1; t + 1 < trace.length; t++) {
            for (int axis = 0; axis < 2; axis++) {
                double gap = at(trace[t + 1], axis) - at(trace[t], axis);
                if (held(trace[t + 1], axis) && !held(trace[t], axis) && gap != 0.0) {
                    speed(trace[t], axis, 1.5 * gap);
                }
            }
        }
        return new Way(trace, keys, name);
    }

    private static boolean held(FastPlayer p, int axis) {
        return p.collidedHorizontally && (axis == 0 ? p.motionX : p.motionZ) == 0.0;
    }

    private static double at(FastPlayer p, int axis) {
        return axis == 0 ? p.posX : p.posZ;
    }

    private static void speed(FastPlayer p, int axis, double speed) {
        if (axis == 0) {
            p.motionX = speed;
        } else {
            p.motionZ = speed;
        }
    }

    private static void move(FastPlayer p, int axis, double to) {
        shift(p, axis == 0 ? to : p.posX, axis == 0 ? p.posZ : to);
    }

    private List<double[]> roofs(int t, FastPlayer a, double fall) {
        double head = a.posY + BODY;
        List<double[]> out = new ArrayList<double[]>();
        for (int bx = PlanCalmModel.floor(a.posX) - 1; bx <= PlanCalmModel.floor(a.posX) + 1; bx++) {
            for (int bz = PlanCalmModel.floor(a.posZ) - 1; bz <= PlanCalmModel.floor(a.posZ) + 1; bz++) {
                for (int by = PlanCalmModel.floor(head) - 1; by <= PlanCalmModel.floor(head + fall); by++) {
                    BlockKind block = world(t).at(bx, by, bz);
                    for (int q = 0; q < block.boxCount; q++) {
                        double low = by + block.boxes[q * 6 + 1];
                        double[] rect = WindowScene.grown(block.boxes, q * 6, bx, bz);
                        double away = Math.max(Math.max(rect[0] - a.posX, a.posX - rect[1]), Math.max(rect[2] - a.posZ, a.posZ - rect[3]));
                        if (low >= head - 1.0e-7 && low < head + fall - 1.0e-7 && away < NEAR) {
                            out.add(new double[]{rect[0], rect[1], rect[2], rect[3], low});
                        }
                    }
                }
            }
        }
        return out;
    }

    private static void lift(FastPlayer p, double y, double speed) {
        double by = y - p.posY;
        p.posY = y;
        p.minY += by;
        p.maxY += by;
        p.motionY = speed;
    }

    private static void into(FastPlayer p, int bx, int bz) {
        double x = Math.max(bx + INSIDE, Math.min(bx + 1.0 - INSIDE, p.posX));
        double z = Math.max(bz + INSIDE, Math.min(bz + 1.0 - INSIDE, p.posZ));
        shift(p, x, z);
    }

    private static void shift(FastPlayer p, double x, double z) {
        p.minX += x - p.posX;
        p.maxX += x - p.posX;
        p.posX = x;
        p.minZ += z - p.posZ;
        p.maxZ += z - p.posZ;
        p.posZ = z;
    }
}
