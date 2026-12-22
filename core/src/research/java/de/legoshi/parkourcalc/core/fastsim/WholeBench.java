package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanWhole;
import de.legoshi.parkourcalc.core.routesearch.PlanWholeProbe;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;

final class WholeBench {

    private WholeBench() {
    }

    static RouteBenchSuite.Result rows(RouteBenchSuite.Problem p) throws Exception {
        String path = System.getProperty("pkc.suite.rows");
        List<InputRow> rows = path == null ? p.reference.subList(0, p.target) : RouteBenchSuite.loadRows(path.replace("{label}", p.label));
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
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        PlanWholeProbe.explain(world, p.timeline, start(p), p.goal, keys, yaws);
        RouteBenchSuite.Result out = new RouteBenchSuite.Result();
        if (PlanWholeProbe.foundKeys != null) {
            out.rows = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(PlanWholeProbe.foundKeys, PlanWholeProbe.foundYaws);
            out.found = out.rows != null;
            out.ticks = PlanWholeProbe.foundKeys.length;
            out.valid = out.found && p.replays(out.rows);
            System.out.println("replayed " + out.valid);
        }
        return out;
    }

    static RouteBenchSuite.Result search(RouteBenchSuite.Problem p, long budget) {
        RouteBenchSuite.Result out = new RouteBenchSuite.Result();
        long began = System.nanoTime();
        long until = began + budget;
        PlanWhole.Config config = new PlanWhole.Config();
        config.cancelled = () -> System.nanoTime() > until;
        StringBuilder steps = new StringBuilder();
        config.onRoute = (keys, yaws) -> steps.append(" [").append(keys.length).append(" at ").append((System.nanoTime() - began) / 1000000L).append(" ms]");
        config.leastTicks = Integer.getInteger("pkc.whole.least", 1);
        config.maxTicks = Integer.getInteger("pkc.whole.most", 72);
        config.onlyWithLadder = false;
        config.lands = !Boolean.getBoolean("pkc.whole.count");
        config.mostTouches = Integer.getInteger("pkc.whole.touches", 3);
        config.leastTouches = Integer.getInteger("pkc.whole.fewest", 1);
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        PlanWhole.Result found = new PlanWhole(world, p.timeline, start(p), p.goal, config).run();
        for (String note : found.notes) {
            System.out.println(note);
        }
        out.total = (System.nanoTime() - began) / 1.0e9;
        if (found.ticks > 0) {
            out.rows = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(found.keys, found.yaws);
            out.found = out.rows != null;
            out.ticks = found.ticks;
            out.first = out.total;
            out.best = out.total;
            out.valid = out.found && p.replays(out.rows);
        }
        System.out.println("WHOLE " + p.label + " " + found.ticks + " ticks after " + (System.nanoTime() - began) / 1000000L + " ms, replayed " + out.valid + steps);
        return out;
    }

    static FastPlayer start(RouteBenchSuite.Problem p) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        return start;
    }
}
