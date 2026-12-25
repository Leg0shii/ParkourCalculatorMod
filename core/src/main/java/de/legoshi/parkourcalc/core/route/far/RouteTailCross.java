package de.legoshi.parkourcalc.core.route.far;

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

final class RouteTailCross {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int MOST_CLIMBED = 60;
    private static final int MOST_RUNNING = 24;
    private static final int LATER = 3;
    private static final double COASTS = 4.0;
    private static final double EDGE = 0.05;
    private static final double[] LEANS = {1.0, 10.0, -10.0, -45.0};
    private static final double DEGREES = 180.0 / Math.PI;
    private static final long SOLVE_WORK = 20_000L;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final PlanLadder ladder;
    private final PlanLadder target;
    private final AABB rungs;
    private final long most;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final double away;
    private final List<RouteTailSpeed.Arrival> kept = new ArrayList<RouteTailSpeed.Arrival>();
    private double until = Double.POSITIVE_INFINITY;
    private int soonest = Integer.MAX_VALUE;
    long work;
    double bound = Double.POSITIVE_INFINITY;

    RouteTailCross(IntFunction<FastWorld> worlds, FastPlayer origin, PlanLadder ladder, PlanLadder target, AABB rungs, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.ladder = ladder;
        this.target = target;
        this.rungs = rungs;
        this.most = most;
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
        this.away = ladder.normalX == 0 ? Integer.signum(ladder.x - target.x) : Integer.signum(ladder.z - target.z);
    }

    RouteTailCross until(double until) {
        this.until = until;
        return this;
    }

    void landings(int count, Consumer<RouteTailSpeed.Arrival> found) {
        int[] keys = new int[RouteChainHold.MOST + MOST_CLIMBED + MOST_RUNNING];
        float[] yaws = new float[keys.length];
        FastWorld[] later = new FastWorld[RouteChainHold.MOST];
        for (int i = 0; i < later.length; i++) {
            later[i] = worlds.apply(i);
        }
        int[] heldKeys = new int[RouteChainHold.MOST];
        float[] heldYaws = new float[RouteChainHold.MOST];
        FastPlayer[] states = RouteChainHold.states(later, ladder, origin, heldKeys, heldYaws);
        work += RouteChainHold.MOST;
        int touches = 0;
        while (touches < states.length && states[touches] != null && !states[touches].collidedHorizontally) {
            touches++;
        }
        if (touches == states.length || states[touches] == null) {
            return;
        }
        System.arraycopy(heldKeys, 0, keys, 0, touches + 1);
        System.arraycopy(heldYaws, 0, yaws, 0, touches + 1);
        climbs(away, touches + 1, keys.clone(), yaws.clone());
        if (away != 0.0) {
            climbs(0.0, touches + 1, keys.clone(), yaws.clone());
        }
        kept.sort((a, b) -> Integer.compare(a.keys.length, b.keys.length));
        for (int i = 0; i < kept.size() && i < count && kept.get(i).keys.length <= soonest + LATER; i++) {
            found.accept(kept.get(i));
        }
    }

    private void climbs(double side, int held, int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        for (int at = 0; at < held + MOST_CLIMBED && at < ends() && !stops(); at++) {
            if (at >= held && !beside(p) || p.onGround) {
                return;
            }
            if (at >= held) {
                for (double lean : LEANS) {
                    runs(p, lean, keys.clone(), yaws.clone(), at);
                }
                keys[at] = RUN;
                yaws[at] = climbing(p, side);
            }
            ticks(p, keys[at], yaws[at], at);
        }
    }

    private float climbing(FastPlayer p, double side) {
        boolean alongX = ladder.normalX == 0;
        double off = side * (alongX ? p.posX - ladder.x - 0.5 : p.posZ - ladder.z - 0.5);
        double speed = side * (alongX ? p.motionX : p.motionZ);
        double push = side == 0.0 ? 0.0 : off + speed * COASTS < 0.5 - EDGE ? side : -side;
        return yaw(alongX ? push : ladder.normalX, alongX ? ladder.normalZ : push);
    }

    private void runs(FastPlayer from, double lean, int[] keys, float[] yaws, int at) {
        double x = target.x + 0.5 - from.posX;
        double z = target.z + 0.5 - from.posZ;
        float yaw;
        if (away == 0.0 || lean == LEANS[LEANS.length - 1]) {
            yaw = yaw(x, z);
        } else {
            double tilt = lean / DEGREES;
            double along = -away * StrictMath.cos(tilt);
            double inwards = StrictMath.sin(tilt);
            yaw = ladder.normalX == 0 ? yaw(along, ladder.normalZ * inwards) : yaw(ladder.normalX * inwards, along);
        }
        FastPlayer p = from.copy();
        int end = Math.min(at + MOST_RUNNING, (int) Math.min(keys.length, ends()));
        while (at < end && !p.onGround && beside(p)) {
            keys[at] = RUN;
            yaws[at] = yaw;
            ticks(p, RUN, yaw, at++);
        }
        if (at < end && !p.onGround && !beside(p) && p.posY + p.motionY >= rungs.min.y) {
            falls(p, keys, yaws, at);
        }
    }

    private void falls(FastPlayer p, int[] keys, float[] yaws, int at) {
        Vec3dCore here = new Vec3dCore(p.posX, p.posY, p.posZ);
        RouteTailSpeed run = new RouteTailSpeed(tick -> worlds.apply(at + tick), p, Arrays.asList(new AABB(here, here), rungs), 0, SOLVE_WORK, stopped).against(target).until(ends() - at);
        run.landings(1, arrival -> {
            int all = at + arrival.keys.length;
            int[] allKeys = Arrays.copyOf(keys, all);
            float[] allYaws = Arrays.copyOf(yaws, all);
            System.arraycopy(arrival.keys, 0, allKeys, at, arrival.keys.length);
            System.arraycopy(arrival.yaws, 0, allYaws, at, arrival.keys.length);
            soonest = Math.min(soonest, all);
            kept.add(new RouteTailSpeed.Arrival(allKeys, allYaws, arrival.player.copy()));
        });
        work += run.work;
        bound = Math.min(bound, kept.isEmpty() ? run.bound : 0.0);
    }

    private double ends() {
        return Math.min(until, soonest == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : soonest + LATER);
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

    private boolean beside(FastPlayer p) {
        return (int) Math.floor(p.posX) == ladder.x && (int) Math.floor(p.posZ) == ladder.z && p.posY >= ladder.low;
    }

    private boolean stops() {
        return work > most || stopped.getAsBoolean();
    }
}
