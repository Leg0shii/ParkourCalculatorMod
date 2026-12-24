package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteTailLeave {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int MOST_CLIMBED = 60;
    private static final int MOST_LEAVING = 8;
    private static final int HEADINGS = 16;
    private static final int LONGEST = 90;
    private static final int LATER = 3;
    private static final double WIDE = 100.0;
    private static final double SAME = 0.01;
    private static final double RISES = 0.15;
    private static final int MOST_STEPS = 4;
    private static final double REACH = 0.299;
    private static final double LETS_GO = 0.36;
    private static final double[] SIDES = {90.0, -90.0, 180.0};
    private static final double[] LEANS = {0.0, 45.0, -45.0};
    private static final double DEGREES = 180.0 / Math.PI;
    private static final long SOLVE_WORK = 20_000L;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final PlanLadder ladder;
    private final AABB target;
    private final AABB near;
    private final long most;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final List<RouteTailRun.Arrival> kept = new ArrayList<RouteTailRun.Arrival>();
    private double needed = Double.NEGATIVE_INFINITY;
    private double until = LONGEST;
    private int soonest = Integer.MAX_VALUE;
    long work;
    double bound = Double.POSITIVE_INFINITY;

    RouteTailLeave(IntFunction<FastWorld> worlds, FastPlayer origin, PlanLadder ladder, AABB target, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.ladder = ladder;
        this.target = target;
        this.near = near();
        this.most = most;
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
    }

    RouteTailLeave springs(double bounce) {
        this.needed = bounce;
        return this;
    }

    RouteTailLeave until(double until) {
        this.until = Math.min(LONGEST, until);
        return this;
    }

    void landings(int count, Consumer<RouteTailRun.Arrival> found) {
        double wall = Math.atan2(-ladder.normalX, ladder.normalZ) * DEGREES;
        int[] keys = new int[RouteChainHold.MOST + MOST_CLIMBED + MOST_LEAVING];
        float[] yaws = new float[keys.length];
        FastWorld[] later = new FastWorld[RouteChainHold.MOST];
        for (int i = 0; i < later.length; i++) {
            later[i] = worlds.apply(i);
        }
        int[] heldKeys = new int[RouteChainHold.MOST];
        float[] heldYaws = new float[RouteChainHold.MOST];
        FastPlayer[] states = RouteChainHold.states(later, ladder, origin, heldKeys, heldYaws);
        work += RouteChainHold.MOST;
        System.arraycopy(heldKeys, 0, keys, 0, heldKeys.length);
        System.arraycopy(heldYaws, 0, yaws, 0, heldYaws.length);
        int all = 0;
        int touches = 0;
        while (all < states.length && states[all] != null) {
            touches = touches == 0 && states[all].collidedHorizontally ? all + 1 : touches;
            all++;
        }
        climbs((float) wall, keys.clone(), yaws.clone(), Math.min(states.length, all + 1));
        for (double lean : LEANS) {
            climbs((float) (wall + lean), keys.clone(), yaws.clone(), touches);
        }
        kept.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
        for (int i = 0; i < kept.size() && i < count && kept.get(i).keys.length <= soonest + LATER; i++) {
            found.accept(kept.get(i));
        }
    }

    private void climbs(float facing, int[] keys, float[] yaws, int held) {
        FastPlayer p = origin.copy();
        for (int climbed = 0; climbed < held + MOST_CLIMBED && climbed < Math.min(until, soonest) && !stops(); climbed++) {
            if (!on(p, climbed)) {
                falls(p, keys, yaws, climbed);
                return;
            }
            turns(p, keys.clone(), yaws.clone(), climbed);
            if (p.posY < target.min.y && p.posY + LETS_GO >= target.min.y) {
                letsGo(p, facing, keys.clone(), yaws.clone(), climbed);
            }
            if (climbed >= held) {
                keys[climbed] = RUN;
                yaws[climbed] = facing;
            }
            ticks(p, keys[climbed], yaws[climbed], climbed);
            if (p.onGround) {
                lands(p, keys, yaws, climbed + 1);
                return;
            }
        }
    }

    private void letsGo(FastPlayer from, float facing, int[] keys, float[] yaws, int climbed) {
        for (double side : SIDES) {
            FastPlayer p = from.copy();
            keys[climbed] = RUN;
            yaws[climbed] = (float) (facing + side);
            ticks(p, RUN, yaws[climbed], climbed);
            for (int at = climbed + 1; at < climbed + MOST_LEAVING && !p.onGround && !p.collidedHorizontally; at++) {
                if (!on(p, at)) {
                    falls(p, keys, yaws, at);
                    break;
                }
                keys[at] = RUN;
                yaws[at] = facing;
                ticks(p, RUN, facing, at);
                if (p.onGround) {
                    lands(p, keys, yaws, at + 1);
                }
            }
        }
    }

    private void turns(FastPlayer from, int[] keys, float[] yaws, int climbed) {
        if (from.posY + RISES < target.min.y) {
            return;
        }
        double onward = Math.atan2(-((target.min.x + target.max.x) / 2.0 - from.posX), (target.min.z + target.max.z) / 2.0 - from.posZ) * DEGREES;
        for (int i = 0; i < HEADINGS && !stops(); i++) {
            double turn = 360.0 * ((i + 1) / 2) / HEADINGS * (i % 2 == 0 ? 1.0 : -1.0);
            if (Math.abs(turn) > WIDE) {
                return;
            }
            float yaw = (float) (onward + turn);
            FastPlayer p = from.copy();
            int at = climbed;
            while (at < climbed + MOST_LEAVING && at < Math.min(until, soonest) && !p.onGround && on(p, at)) {
                keys[at] = RUN;
                yaws[at] = yaw;
                ticks(p, RUN, yaw, at++);
            }
            if (p.onGround) {
                lands(p, keys, yaws, at);
            } else if (at > climbed && !on(p, at) && p.posY + RISES >= target.min.y) {
                falls(p, keys, yaws, at);
            }
        }
    }

    private void falls(FastPlayer p, int[] keys, float[] yaws, int at) {
        Vec3dCore here = new Vec3dCore(p.posX, p.posY, p.posZ);
        RouteTailSpeed run = new RouteTailSpeed(tick -> worlds.apply(at + tick), p, Arrays.asList(new AABB(here, here), near), 0, SOLVE_WORK, stopped).springs(needed).until(Math.min(until, soonest + (double) LATER) - at);
        run.landings(1, arrival -> {
            int all = at + arrival.keys.length;
            int[] allKeys = Arrays.copyOf(keys, all);
            float[] allYaws = Arrays.copyOf(yaws, all);
            System.arraycopy(arrival.keys, 0, allKeys, at, arrival.keys.length);
            System.arraycopy(arrival.yaws, 0, allYaws, at, arrival.keys.length);
            lands(arrival.player.copy(), allKeys, allYaws, all);
        });
        work += run.work;
        bound = Math.min(bound, run.bound);
    }

    private void lands(FastPlayer p, int[] keys, float[] yaws, int all) {
        int[] allKeys = Arrays.copyOf(keys, all + MOST_STEPS);
        float[] allYaws = Arrays.copyOf(yaws, all + MOST_STEPS);
        int at = all;
        while (at < all + MOST_STEPS && p.onGround && level(p) && !over(target, p) && over(near, p)) {
            allKeys[at] = RUN;
            allYaws[at] = (float) (Math.atan2(-(Math.max(target.min.x, Math.min(target.max.x, p.posX)) - p.posX), Math.max(target.min.z, Math.min(target.max.z, p.posZ)) - p.posZ) * DEGREES);
            ticks(p, RUN, allYaws[at], at++);
        }
        if (p.onGround && level(p) && over(target, p) && p.motionY >= needed && at <= until) {
            keeps(new RouteTailRun.Arrival(Arrays.copyOf(allKeys, at), Arrays.copyOf(allYaws, at), p.copy()));
        }
    }

    private boolean level(FastPlayer p) {
        return Math.abs(p.posY - target.min.y) < SAME;
    }

    private static boolean over(AABB place, FastPlayer p) {
        return p.posX >= place.min.x && p.posX <= place.max.x && p.posZ >= place.min.z && p.posZ <= place.max.z;
    }

    private AABB near() {
        double top = ladder.high + 1.0;
        BlockKind kind = worlds.apply(0).at(ladder.x, ladder.high, ladder.z);
        List<AABB> tops = new ArrayList<AABB>();
        tops.add(target);
        for (int b = 0; b < kind.boxCount && Math.abs(top - target.min.y) < SAME; b++) {
            double[] box = Arrays.copyOfRange(kind.boxes, b * 6, b * 6 + 6);
            tops.add(new AABB(new Vec3dCore(ladder.x + box[0] - REACH, target.min.y, ladder.z + box[2] - REACH), new Vec3dCore(ladder.x + box[3] + REACH, target.min.y, ladder.z + box[5] + REACH)));
        }
        return RouteTailSpeed.grown(target, tops);
    }

    private void keeps(RouteTailRun.Arrival arrival) {
        bound = 0.0;
        soonest = Math.min(soonest, arrival.keys.length);
        kept.add(arrival);
    }

    private void ticks(FastPlayer p, int key, float yaw, int tick) {
        p.yaw = yaw;
        movement.world(worlds.apply(tick));
        movement.tick(p, key);
        work++;
    }

    private boolean on(FastPlayer p, int tick) {
        return worlds.apply(tick).at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
    }

    private boolean stops() {
        return work > most || stopped.getAsBoolean();
    }
}
