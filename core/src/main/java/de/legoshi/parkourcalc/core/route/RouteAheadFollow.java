package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.WindowScene;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class RouteAheadFollow {

    private static final int WIDTH = 64;
    private static final double[] TURNS = {0.0, 0.01, 0.04, 0.15, 0.5, 1.5, 4.0, 10.0, 25.0};
    private static final double[] LOOKS = {1.0, 3.0, 8.0, 20.0};
    private static final double SAME_HEIGHT = 1.0e-6;

    static final class Step {
        final Step before;
        final FastPlayer player;
        final float yaw;
        final double[] apart;

        Step(Step before, FastPlayer player, float yaw, FastPlayer goal) {
            this.before = before;
            this.player = player;
            this.yaw = yaw;
            this.apart = new double[LOOKS.length];
            for (int i = 0; i < apart.length; i++) {
                apart[i] = Far.of(player.posX - goal.posX + LOOKS[i] * (player.motionX - goal.motionX),
                        player.posZ - goal.posZ + LOOKS[i] * (player.motionZ - goal.motionZ));
            }
        }
    }

    private final RouteMemory.Request request;
    private final Movement189 movement;

    RouteAheadFollow(RouteMemory.Request request) {
        this.request = request;
        this.movement = Movement189.on(request.world);
    }

    List<Step> follow(FastPlayer[] states, int[] keys, float[] yaws, int from) {
        List<Step> now = Collections.singletonList(new Step(null, request.start.copy(), 0.0F, states[from]));
        for (int i = from; i < keys.length; i++) {
            List<Step> next = new ArrayList<Step>();
            movement.world(request.at(i - from));
            for (Step step : now) {
                for (int k = 1 - TURNS.length; k < TURNS.length; k++) {
                    float yaw = (float) (yaws[i] + (k < 0 ? -TURNS[-k] : TURNS[k]));
                    FastPlayer p = step.player.copy();
                    p.yaw = yaw;
                    movement.tick(p, keys[i]);
                    if (like(p, states[i + 1])) {
                        next.add(new Step(step, p, yaw, states[i + 1]));
                    }
                }
            }
            if (next.isEmpty()) {
                return next;
            }
            now = kept(next);
        }
        return now;
    }

    private static List<Step> kept(List<Step> all) {
        if (all.size() <= WIDTH) {
            return all;
        }
        Set<Step> out = new LinkedHashSet<Step>();
        for (int i = 0; i < LOOKS.length; i++) {
            final int look = i;
            all.sort(Comparator.comparingDouble(s -> s.apart[look]));
            out.addAll(all.subList(0, WIDTH / LOOKS.length));
        }
        return new ArrayList<Step>(out);
    }

    private static boolean like(FastPlayer p, FastPlayer goal) {
        return p.onGround == goal.onGround && p.sprinting == goal.sprinting && Math.abs(p.posY - goal.posY) < SAME_HEIGHT
                && WindowScene.holds(p) == WindowScene.holds(goal);
    }
}
