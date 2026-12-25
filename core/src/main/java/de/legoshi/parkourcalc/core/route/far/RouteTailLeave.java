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
    private static final int MOST_ALONG = 24;
    private static final int LONGEST = 90;
    private static final int LATER = 3;
    private static final int MOST_STEPS = 4;
    private static final double SAME = 0.01;
    private static final double RISES = 0.15;
    private static final double REACH = 0.299;
    private static final double COASTS = 4.0;
    private static final double EDGE = 0.05;
    private static final double[] TURNS = {0.0, 22.5, -22.5, 45.0, -45.0, 67.5, -67.5, 90.0, -90.0};
    private static final double[] LEANS = {1.0, 10.0, -10.0};
    private static final double DEGREES = 180.0 / Math.PI;
    private static final long SOLVE_WORK = 20_000L;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final PlanLadder ladder;
    private final AABB target;
    private final PlanLadder onto;
    private final AABB near;
    private final double away;
    private final long most;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final List<RouteTailSpeed.Arrival> kept = new ArrayList<RouteTailSpeed.Arrival>();
    private double until = LONGEST;
    private int soonest = LONGEST;
    private long work;

    RouteTailLeave(IntFunction<FastWorld> worlds, FastPlayer origin, PlanLadder ladder, AABB target, PlanLadder onto, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.ladder = ladder;
        this.target = target;
        this.onto = onto;
        this.near = onto != null ? target : near();
        this.away = onto == null ? 0.0 : ladder.normalX == 0 ? Integer.signum(ladder.x - onto.x) : Integer.signum(ladder.z - onto.z);
        this.most = most;
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
    }

    RouteTailLeave until(double until) {
        this.until = Math.min(LONGEST, until);
        return this;
    }

    void landings(int count, Consumer<RouteTailSpeed.Arrival> found) {
        FastWorld[] later = new FastWorld[RouteChainHold.MOST];
        Arrays.setAll(later, worlds::apply);
        int[] keys = new int[RouteChainHold.MOST];
        float[] yaws = new float[RouteChainHold.MOST];
        FastPlayer[] states = RouteChainHold.states(later, ladder, origin, keys, yaws);
        int held = 0;
        while (held < states.length && states[held] != null && (held == 0 || !states[held - 1].collidedHorizontally)) {
            held++;
        }
        for (double side : onto == null || away == 0.0 ? new double[]{0.0, 1.0, -1.0} : new double[]{away, 0.0}) {
            climbs(side, held, Arrays.copyOf(keys, held + MOST_CLIMBED + MOST_ALONG), Arrays.copyOf(yaws, held + MOST_CLIMBED + MOST_ALONG));
        }
        kept.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
        kept.stream().limit(count).filter(arrival -> arrival.keys.length <= soonest + LATER).forEach(found);
    }

    private void climbs(double side, int held, int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        for (int at = 0; at < held + MOST_CLIMBED && at < ends() && !stops(); at++) {
            if (at > 0 && ends(p, keys, yaws, at)) {
                return;
            }
            if (p.posY + RISES + Math.max(0.0, p.motionY) >= target.min.y) {
                leaves(p, keys, yaws, at);
            }
            if (at >= held) {
                keys[at] = RUN;
                yaws[at] = climbing(p, side);
            }
            ticks(p, keys[at], yaws[at], at);
        }
    }

    private boolean ends(FastPlayer p, int[] keys, float[] yaws, int at) {
        if (p.onGround) {
            lands(p, keys, yaws, at);
        } else if (!on(p, at)) {
            falls(p, keys, yaws, at);
        }
        return p.onGround || !on(p, at);
    }

    private float climbing(FastPlayer p, double side) {
        boolean alongX = ladder.normalX == 0;
        double off = side * (alongX ? p.posX - ladder.x - 0.5 : p.posZ - ladder.z - 0.5);
        double speed = side * (alongX ? p.motionX : p.motionZ);
        double push = side == 0.0 ? 0.0 : off + speed * COASTS < 0.5 - EDGE ? side : -side;
        return yaw(alongX ? push : ladder.normalX, alongX ? ladder.normalZ : push);
    }

    private void leaves(FastPlayer from, int[] keys, float[] yaws, int at) {
        float onward = yaw((target.min.x + target.max.x) / 2.0 - from.posX, (target.min.z + target.max.z) / 2.0 - from.posZ);
        for (double turn : TURNS) {
            leaves(from.copy(), keys.clone(), yaws.clone(), at, (float) (onward + turn));
        }
        for (double lean : away == 0.0 ? new double[0] : LEANS) {
            double along = -away * StrictMath.cos(lean / DEGREES);
            double inwards = StrictMath.sin(lean / DEGREES);
            leaves(from.copy(), keys.clone(), yaws.clone(), at, ladder.normalX == 0 ? yaw(along, ladder.normalZ * inwards) : yaw(ladder.normalX * inwards, along));
        }
    }

    private void leaves(FastPlayer p, int[] keys, float[] yaws, int from, float yaw) {
        int last = Math.min(from + (onto == null ? MOST_LEAVING : MOST_ALONG), ends());
        for (int at = from; at < last && !stops() && (at == from || !ends(p, keys, yaws, at)); at++) {
            keys[at] = RUN;
            yaws[at] = yaw;
            ticks(p, RUN, yaw, at);
        }
    }

    private void falls(FastPlayer p, int[] keys, float[] yaws, int at) {
        if (p.posY + (onto == null ? RISES : p.motionY) < target.min.y) {
            return;
        }
        Vec3dCore here = new Vec3dCore(p.posX, p.posY, p.posZ);
        RouteTailSpeed run = new RouteTailSpeed(tick -> worlds.apply(at + tick), p, Arrays.asList(new AABB(here, here), near), 0, SOLVE_WORK, stopped).until(ends() - at);
        if (onto != null) {
            run.against(onto);
        }
        run.landings(1, arrival -> {
            int all = at + arrival.keys.length;
            int[] allKeys = Arrays.copyOf(keys, all);
            float[] allYaws = Arrays.copyOf(yaws, all);
            System.arraycopy(arrival.keys, 0, allKeys, at, arrival.keys.length);
            System.arraycopy(arrival.yaws, 0, allYaws, at, arrival.keys.length);
            if (onto == null) {
                lands(arrival.player.copy(), allKeys, allYaws, all);
            } else {
                keeps(arrival.player, allKeys, allYaws, all);
            }
        });
        work += run.work();
    }

    private void lands(FastPlayer p, int[] keys, float[] yaws, int all) {
        int[] allKeys = Arrays.copyOf(keys, all + MOST_STEPS);
        float[] allYaws = Arrays.copyOf(yaws, all + MOST_STEPS);
        int at = all;
        while (at < all + MOST_STEPS && level(p) && !over(target, p) && over(near, p)) {
            allKeys[at] = RUN;
            allYaws[at] = yaw(Math.max(target.min.x, Math.min(target.max.x, p.posX)) - p.posX, Math.max(target.min.z, Math.min(target.max.z, p.posZ)) - p.posZ);
            ticks(p, RUN, allYaws[at], at++);
        }
        if (onto == null && level(p) && over(target, p) && at <= until) {
            keeps(p, allKeys, allYaws, at);
        }
    }

    private void keeps(FastPlayer p, int[] keys, float[] yaws, int all) {
        soonest = Math.min(soonest, all);
        kept.add(new RouteTailSpeed.Arrival(Arrays.copyOf(keys, all), Arrays.copyOf(yaws, all), p.copy()));
    }

    private boolean level(FastPlayer p) {
        return p.onGround && Math.abs(p.posY - target.min.y) < SAME;
    }

    private static boolean over(AABB place, FastPlayer p) {
        return p.posX >= place.min.x && p.posX <= place.max.x && p.posZ >= place.min.z && p.posZ <= place.max.z;
    }

    private AABB near() {
        double top = ladder.high + 1.0;
        BlockKind kind = worlds.apply(0).at(ladder.x, ladder.high, ladder.z);
        List<AABB> tops = new ArrayList<AABB>();
        tops.add(target);
        for (int b = 0; b < kind.boxCount * 6 && Math.abs(top - target.min.y) < SAME; b += 6) {
            tops.add(new AABB(new Vec3dCore(ladder.x + kind.boxes[b] - REACH, target.min.y, ladder.z + kind.boxes[b + 2] - REACH), new Vec3dCore(ladder.x + kind.boxes[b + 3] + REACH, target.min.y, ladder.z + kind.boxes[b + 5] + REACH)));
        }
        return RouteTailSpeed.grown(target, tops);
    }

    private int ends() {
        return (int) Math.min(until, soonest + LATER);
    }

    private static float yaw(double x, double z) {
        return (float) (Math.atan2(-x, z) * DEGREES);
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
