package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteChain;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Locale;

final class ChainBench {

    private ChainBench() {
    }

    static RouteBenchSuite.Result run(final RouteBenchSuite.Problem p, final long budget) {
        final RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        if (Boolean.getBoolean("pkc.chain.hand")) {
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            StringBuilder way = new StringBuilder("HAND " + p.label);
            boolean ground = true;
            for (int i = 0; i < Math.min(p.target, p.reference.size()); i++) {
                sim.applyInput(p.reference.get(i));
                sim.tick();
                FastPlayer at = sim.player();
                if (at.onGround && !ground) {
                    way.append(String.format(Locale.ROOT, "  %d:(%.1f %.2f %.1f)", i + 1, at.posX, at.posY, at.posZ));
                }
                ground = at.onGround;
            }
            System.out.println(way);
        }
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        RouteChain.Config c = new RouteChain.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.windowWork = Long.getLong("pkc.chain.window", c.windowWork);
        c.greed = Double.parseDouble(System.getProperty("pkc.chain.greed", "" + c.greed));
        c.again = Double.parseDouble(System.getProperty("pkc.chain.again", "" + c.again));
        c.crowd = Double.parseDouble(System.getProperty("pkc.chain.crowd", "" + c.crowd));
        c.firstOnly = Boolean.getBoolean("pkc.chain.first");
        c.cancelled = () -> System.nanoTime() - t0 > budget;
        c.onRoute = (keys, yaws) -> {
            double at = (System.nanoTime() - t0) / 1e9;
            res.first = res.found ? res.first : at;
            res.found = true;
            res.best = at;
            steps.append(String.format(Locale.ROOT, " [%d at %.1f s]", keys.length, at));
            if (System.getProperty("pkc.chain.out") != null) {
                SwapBench.save(java.nio.file.Paths.get(System.getProperty("pkc.chain.out").replace("{label}", p.label) + "." + keys.length), keys, yaws);
            }
        };
        RouteChain.Result hit = new RouteChain(w0, p.timeline, start, p.goal, c).run();
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = steps + String.format(Locale.ROOT, " %d windows, %.1fM work", hit.windows, hit.work / 1e6) + (Boolean.getBoolean("pkc.chain.note") ? hit.note : "");
        if (hit.found()) {
            res.rows = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
            res.found = res.rows != null;
            res.ticks = hit.keys.length;
            res.valid = res.found && p.replays(res.rows);
        }
        return res;
    }
}
