package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

final class RouteFlowBench {

    private RouteFlowBench() {
    }

    private static final class Way {
        final int[] keys;
        final float[] yaws;
        final double at;
        double[] path;
        double rate;

        Way(int[] keys, float[] yaws, double at) {
            this.keys = keys;
            this.yaws = yaws;
            this.at = at;
        }
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p, long budget) throws Exception {
        final long began = System.nanoTime();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        int ticks = Integer.getInteger("pkc.calm.only");
        int most = Integer.getInteger("pkc.flow.most", 60);
        double apart = Double.parseDouble(System.getProperty("pkc.flow.apart", "0.3"));
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.maxWork = 1_000_000_000L;
        c.siblings = true;
        c.leastTicks = ticks;
        c.maxTicks = ticks;
        c.cancelled = () -> System.nanoTime() - began > budget;
        List<Way> all = new ArrayList<Way>();
        c.onRoute = (keys, yaws) -> {
            Way way = new Way(keys.clone(), yaws.clone(), (System.nanoTime() - began) / 1e9);
            synchronized (all) {
                all.add(way);
            }
        };
        new PlanSearch(world, p.timeline, start, p.goal, c).run();
        WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        List<Way> ways = new ArrayList<Way>(all);
        ways.sort(Comparator.comparingDouble(w -> w.at));
        List<Way> kept = new ArrayList<Way>();
        for (Way w : ways) {
            w.path = wave.path(wave.rows(w.keys, w.yaws));
            if (kept.stream().noneMatch(k -> WaveRoute.gap(k.path, w.path) < apart)) {
                kept.add(w);
            }
        }
        System.out.printf(Locale.ROOT, "FLOW %s routes %d apart %d%n", p.label, ways.size(), kept.size());
        int step = Math.max(1, kept.size() / most);
        List<Way> shown = new ArrayList<Way>();
        for (int i = 0; i < kept.size(); i++) {
            if (i < most / 2 || i % step == 0) {
                shown.add(kept.get(i));
            }
        }
        IntStream.range(0, shown.size()).parallel().forEach(i -> {
            Way w = shown.get(i);
            PlanCalm.Config look = new PlanCalm.Config();
            look.nanos = Long.getLong("pkc.calm.ms", 250L) * 1_000_000L;
            look.threads = 1;
            PlanCalm.Result r = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).planCalm(w.keys, w.yaws, look);
            w.rate = r.found ? PlanCalm.rate(start.yaw, r.yaws) : 999.0;
        });
        int place = 0;
        for (Way w : shown) {
            System.out.printf(Locale.ROOT, "WAY %d calm %.0f at %.1f%n", place, w.rate, w.at);
            PlanCalmBench.save(Paths.get("/tmp/s/flow-" + p.label + "-" + place++ + ".route"), w.keys, w.yaws);
        }
        return new RouteBenchSuite.Result();
    }
}
