package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.List;

final class LadderEntry {

    static final class Way {
        final int[] keys;
        final FastPlayer[] trace;
        final int sneaks;
        final int mask;

        private Way(int[] keys, FastPlayer[] trace, int mask) {
            this.keys = keys;
            this.trace = trace;
            this.mask = mask;
            sneaks = Integer.bitCount(mask);
        }
    }

    private static final double INSIDE = 0.02;
    private static final double FAR = 0.6;
    private static final int NEARING = 4;
    private static final double PACE = 0.1;
    private static final double REACHES = 0.15;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98F;
    private static final int MOST_SLIDES = 7;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final WaveSearch.Goal goal;
    private final FastPlayer[] trace;
    private final int[] keys;
    private final float[] yaws;

    LadderEntry(FastWorld world, FastWorld[] worlds, WaveSearch.Goal goal, FastPlayer[] trace, int[] keys, float[] yaws) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.trace = trace;
        this.keys = keys;
        this.yaws = yaws;
    }

    List<Way> moved(int shift, int touch, int most) {
        for (int t = 2; t + 1 < trace.length; t++) {
            if (on(trace[t]) && !on(trace[t - 1]) && !trace[t].onGround && !trace[t - 1].onGround) {
                int wall = t;
                while (wall < trace.length && on(trace[wall]) && !RouteTrend.climbs(trace[wall])) {
                    wall++;
                }
                if (wall == trace.length || !on(trace[wall]) || wall + touch <= t + shift) {
                    continue;
                }
                for (int at = t - 1; at <= t; at++) {
                    FastPlayer[] known = known(at, shift, wall, touch);
                    List<Way> out = known == null ? new ArrayList<Way>() : slides(known, t + shift, wall + touch, most);
                    if (!out.isEmpty()) {
                        return out;
                    }
                }
            }
        }
        return new ArrayList<Way>();
    }

    private FastPlayer[] known(int at, int shift, int wall, int touch) {
        FastPlayer[] out = new FastPlayer[trace.length];
        for (int t = 0; t < trace.length; t++) {
            out[t] = trace[t].copy();
        }
        if (shift != 0) {
            int axis = cell(at, 0) != cell(at - 1, 0) ? 0 : cell(at, 1) != cell(at - 1, 1) ? 1 : -1;
            if (axis < 0) {
                return null;
            }
            double edge = Math.max(cell(at, axis), cell(at - 1, axis));
            double in = cell(at, axis) > cell(at - 1, axis) ? INSIDE : -INSIDE;
            for (int t = Math.min(at, at + shift); t < Math.max(at, at + shift); t++) {
                if (t < 1 || trace[t].onGround || shift > 0 && trace[t].collidedHorizontally) {
                    return null;
                }
                LadderHandover.put(out[t], axis, shift > 0 ? edge - in : edge + in, LadderHandover.speed(trace[t], axis));
            }
        }
        if (touch != 0) {
            int axis = trace[wall].motionX == 0.0 ? 0 : 1;
            double near = LadderHandover.at(trace[wall], axis);
            double away = Math.signum(LadderHandover.at(trace[wall - 1], axis) - near);
            for (int t = wall + touch; t < wall; t++) {
                LadderHandover.put(out[t], axis, near, 0.0);
                out[t].collidedHorizontally = true;
                out[t].medium |= Movement189.MEDIUM_LADDER;
                out[t].motionY = trace[wall].motionY;
            }
            for (int t = wall; t < wall + touch; t++) {
                if (!RouteTrend.climbs(trace[t])) {
                    return null;
                }
                LadderHandover.put(out[t], axis, near + away * INSIDE * (wall + touch - t), -away * INSIDE);
                out[t].collidedHorizontally = false;
            }
            for (int t = Math.max(1, wall + touch - NEARING); t < wall + touch; t++) {
                double far = Math.abs(LadderHandover.at(out[t], axis) - near);
                LadderHandover.put(out[t], axis, near + away * Math.min(far, PACE * (wall + touch - t)), -away * REACHES);
            }
        }
        return out;
    }

    private List<Way> slides(FastPlayer[] known, int entry, int until, int most) {
        List<Way> all = new ArrayList<Way>();
        int slides = Math.min(MOST_SLIDES, until - entry);
        for (int mask = 0; mask < 1 << slides; mask++) {
            int[] set = keys.clone();
            for (int t = Math.min(entry, until); t < Math.max(until, keys.length); t++) {
                boolean slid = t < until;
                if (slid) {
                    set[t - 1] = set[t - 1] & ~FastMovement.SNEAK | (t - entry < slides && (mask >> t - entry & 1) != 0 ? FastMovement.SNEAK : 0);
                } else if (RouteTrend.climbs(known[t])) {
                    set[t - 1] &= ~FastMovement.SNEAK;
                }
            }
            FastPlayer[] played = play(known, set, entry);
            if (played != null) {
                all.add(new Way(set, played, mask));
            }
        }
        all.sort((a, b) -> a.sneaks != b.sneaks ? Integer.compare(a.sneaks, b.sneaks) : Integer.compare(b.mask, a.mask));
        return all.size() <= most ? all : new ArrayList<Way>(all.subList(0, most));
    }

    private FastPlayer[] play(FastPlayer[] around, int[] set, int entry) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = trace[0].copy();
        FastPlayer[] out = new FastPlayer[trace.length];
        out[0] = p.copy();
        for (int i = 0; i < set.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)]);
            double y = p.posY;
            movement.tick(p, set[i]);
            FastPlayer known = around[i + 1];
            if (p.onGround != known.onGround || Math.abs(known.posX - p.posX) > FAR || Math.abs(known.posZ - p.posZ) > FAR) {
                return null;
            }
            LadderHandover.put(p, 0, known.posX, known.motionX);
            LadderHandover.put(p, 1, known.posZ, known.motionZ);
            if (RouteTrend.climbs(known) && !p.collidedHorizontally && on(p)) {
                p.collidedHorizontally = true;
                p.motionY = known.motionY;
            }
            if (!known.collidedHorizontally && p.collidedHorizontally && on(p) && !p.onGround) {
                p.collidedHorizontally = false;
                p.motionY = (p.posY - y - GRAVITY) * DRAG;
            }
            out[i + 1] = p.copy();
            if (goal.reached(p) != (i + 1 == set.length)) {
                return null;
            }
        }
        return on(out[entry]) && !on(out[entry - 1]) ? out : null;
    }

    private int cell(int t, int axis) {
        return (int) Math.floor(axis == 0 ? trace[t].posX : trace[t].posZ);
    }

    private static boolean on(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }
}
