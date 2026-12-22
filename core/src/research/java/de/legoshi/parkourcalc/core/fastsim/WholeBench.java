package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanWhole;
import de.legoshi.parkourcalc.core.routesearch.PlanWholeProbe;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;

final class WholeBench {

    private WholeBench() {
    }

    static RouteBenchSuite.Result rows(RouteBenchSuite.Problem p) throws Exception {
        List<InputRow> rows = RouteBenchSuite.loadRows(System.getProperty("pkc.suite.rows").replace("{label}", p.label));
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        int[] keys = new int[rows.size()];
        float[] yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            for (InputRow.Key key : InputRow.Key.values()) {
                keys[i] |= rows.get(i).isKeyActive(key) ? OrderBench.bit(key.name()) : 0;
            }
            if (p.patches != null) {
                sim.setBlockPatches(p.patches.at(p.startRow + i));
            }
            sim.applyInput(rows.get(i));
            yaws[i] = sim.player().yaw;
            sim.tick();
        }
        PlanWholeProbe.explain(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start(p), p.goal, keys, yaws);
        return new RouteBenchSuite.Result();
    }

    static RouteBenchSuite.Result search(RouteBenchSuite.Problem p, long budget) {
        long until = System.nanoTime() + budget;
        long began = System.nanoTime();
        PlanWhole.Config config = new PlanWhole.Config();
        config.cancelled = () -> System.nanoTime() > until;
        config.leastTicks = Integer.getInteger("pkc.whole.least", 1);
        config.maxTicks = Integer.getInteger("pkc.whole.most", 72);
        config.lands = !Boolean.getBoolean("pkc.whole.count");
        config.mostTouches = Integer.getInteger("pkc.whole.touches", 3);
        PlanWhole.Result found = new PlanWhole(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start(p), p.goal, config).run();
        for (String note : found.notes) {
            System.out.println(note);
        }
        System.out.println("WHOLE " + p.label + " " + found.ticks + " ticks after " + (System.nanoTime() - began) / 1000000L + " ms");
        return new RouteBenchSuite.Result();
    }

    static FastPlayer start(RouteBenchSuite.Problem p) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        return start;
    }
}
