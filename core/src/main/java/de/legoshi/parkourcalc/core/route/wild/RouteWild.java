package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RouteWild implements RouteEngine {

    private static final long SLICE = 20_000_000L;

    private final int[] keys;
    private final float[] yaws;
    private final long seed;

    public RouteWild(int[] keys, float[] yaws, long seed) {
        this.keys = keys;
        this.yaws = yaws;
        this.seed = seed;
    }

    @Override
    public boolean search(Task task, Found found) {
        if (keys.length > WildWay.MOST) {
            return false;
        }
        AtomicBoolean taken = new AtomicBoolean();
        FastWorld[] worlds = task.worlds == null ? new FastWorld[]{task.world} : task.worlds;
        WildSearch search = new WildSearch(worlds, task.origin(), task.goal, new WildSearch.Route() {
            @Override
            public double left(FastPlayer p) {
                return -1.0;
            }

            @Override
            public void takes(WildArrival next, boolean ends) {
                if (ends) {
                    WildWay way = new WildWay();
                    WildSearch.back(next, next.tick).forEach(at -> way.adds(at.keys, at.yaws, at.keys.length));
                    if (found.take(way.keys(way.size), way.yaws(way.size))) {
                        taken.set(true);
                    }
                }
            }
        }, task::bestTicks, task::over);
        follows(search, worlds, task.origin());
        WildRuns runs = new WildRuns(search, seed);
        while (!task.over()) {
            runs.run(SLICE);
        }
        return taken.get();
    }

    private void follows(WildSearch search, FastWorld[] worlds, FastPlayer origin) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(worlds[0]);
        WildArrival at = search.starts(null, origin, 0, new int[0], new float[0], origin, -1.0);
        for (int i = 0; i < keys.length; i++) {
            boolean stood = p.onGround;
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            boolean last = i + 1 == keys.length;
            if (last || p.onGround && !stood) {
                int[] some = Arrays.copyOfRange(keys, at.tick, i + 1);
                float[] turns = Arrays.copyOfRange(yaws, at.tick, i + 1);
                if (last) {
                    search.ends(search.joins(at, p, some, turns));
                } else {
                    at = search.starts(at, p.copy(), i + 1, some, turns, p, -1.0);
                }
            }
        }
    }
}
