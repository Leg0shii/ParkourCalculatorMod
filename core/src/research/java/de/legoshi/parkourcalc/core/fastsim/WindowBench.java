package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.WindowProbe;
import de.legoshi.parkourcalc.core.ui.InputRow;

final class WindowBench {

    private WindowBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        int n = Math.min(p.target > 0 ? p.target : Integer.getInteger("pkc.window.ticks", 150), p.reference.size());
        int[] keys = new int[n];
        float[] yaws = new float[n];
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        for (int i = 0; i < n; i++) {
            InputRow row = p.reference.get(i);
            for (InputRow.Key key : InputRow.Key.values()) {
                keys[i] |= row.isKeyActive(key) ? OrderBench.bit(key.name()) : 0;
            }
            sim.applyInput(row);
            yaws[i] = sim.player().yaw;
            sim.tick();
        }
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        new WindowProbe(world, p.timeline, start, p.goal.region(), keys, yaws).run();
        return new RouteBenchSuite.Result();
    }
}
