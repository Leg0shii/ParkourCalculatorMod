package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class RouteAtlasProbe {

    private RouteAtlasProbe() {
    }

    private static double[][] places(String file, FastWorld world, FastWorld[] timeline, FastPlayer start) {
        try {
            return RouteOrderProbe.places(world, timeline, start, RouteOrderProbe.read(file));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static RouteOrderLabel traced(RouteOrder search, String file, FastWorld world, FastWorld[] timeline, FastPlayer start) {
        try {
            return search.trace(RouteOrderProbe.places(world, timeline, start, RouteOrderProbe.read(file)));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void run(RouteChainMap map, RouteGoal goal, FastWorld world, FastWorld[] timeline, FastPlayer start) {
        long t0 = System.nanoTime();
        long until = t0 + Integer.getInteger("pkc.order.seconds", 40) * 1_000_000_000L;
        RouteOrder.Config config = new RouteOrder.Config();
        config.target = Integer.getInteger("pkc.order.target", 400);
        config.threads = 1;
        config.stopped = () -> System.nanoTime() > until;
        AABB region = PlanArea.closed(goal.region(), start);
        if (Boolean.getBoolean("pkc.atlas.traces")) {
            config.note = text -> System.out.println("  " + text);
        }
        RouteOrder search = new RouteOrder(map, region, config);
        search.from = map.map.origin;
        search.scene.worlds = t -> timeline == null ? world : timeline[Math.min(t, timeline.length - 1)];
        RouteAtlasClimb climb = new RouteAtlasClimb(search, map);
        climb.stopped = config.stopped;
        if (Boolean.getBoolean("pkc.atlas.note")) {
            climb.note = text -> System.out.println(String.format(Locale.ROOT, "  [%.2f] %s", (System.nanoTime() - t0) / 1.0e9, text));
        }
        List<double[]> rects = Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
        PlanSearch.Given[] way = new PlanSearch.Given[1];
        int[] tries = {0};
        climb.ends = end -> {
            List<RouteOrderLabel> chain = end.settled().chain();
            RouteOrderFlight flight = new RouteOrderFlight(search.scene, search.longest);
            flight.shuns = true;
            flight.follows = new double[end.tick + 1][];
            for (int t = 0; t <= end.tick; t++) {
                flight.follows[t] = new double[]{end.x[t], end.z[t]};
            }
            RouteOrderExact exact = new RouteOrderExact(flight, search.scene.worlds, goal, rects);
            exact.stopped = config.stopped;
            way[0] = exact.land(start, 0, chain.get(0).before, chain);
            System.out.println(String.format(Locale.ROOT, "END [%.2f] %d miss %.5f %s | %s%s | %s", (System.nanoTime() - t0) / 1.0e9, end.tick, Math.sqrt(end.miss), way[0] == null ? "NOT LANDED" : "LANDED " + way[0].keys.length, search.ticks(end), search.order(end), climb.text()));
            System.out.println("   " + exact.note());
            return way[0] != null || ++tries[0] > 6;
        };
        String known = System.getProperty("pkc.atlas.real", "");
        if (!known.isEmpty()) {
            climb.note = text -> System.out.println("  " + text);
            climb.places = places(known, world, timeline, start);
            climb.replays(traced(search, known, world, timeline, start));
            return;
        }
        RouteOrderLabel end = climb.run();
        System.out.println(String.format(Locale.ROOT, "ATLAS %s in %.2f s, %s", way[0] == null ? "nothing" : way[0].keys.length + " ticks", (System.nanoTime() - t0) / 1.0e9, climb.text()));
        System.out.println("WAYS" + climb.ways());
    }
}
