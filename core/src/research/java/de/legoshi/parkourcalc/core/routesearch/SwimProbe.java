package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Collections;
import java.util.Locale;

public final class SwimProbe {

    private SwimProbe() {
    }

    public static void run(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal) {
        RouteChainMap map = new RouteChainMap(world, start, Collections.singletonList(goal.region()), 4, () -> false);
        map.aim(goal.region());
        RouteChainMap.Node from = start.onGround ? map.on(map.map.surfaceUnder(start), start.posX, start.posZ) : map.start;
        RouteChainMap.Hop hop = null;
        for (RouteChainMap.Hop h : from.hops.values()) {
            hop = h.swims && h.to.stands() && (hop == null || map.cost(h) + h.to.left < map.cost(hop) + hop.to.left) ? h : hop;
        }
        for (RouteChainMap.Node end : map.aims) {
            StringBuilder way = new StringBuilder("WAY " + map.name(from));
            for (RouteChainMap.Hop h : map.between(map.start, end)) {
                way.append(" > ").append(h.swims ? "swim " : "").append(map.name(h.to)).append(" +").append(h.ticks);
            }
            System.out.println(way);
        }
        if (hop == null) {
            System.out.println("PROBE no swim from " + map.name(from));
            return;
        }
        double seconds = Double.parseDouble(System.getProperty("pkc.swim.seconds", "6"));
        for (String way : System.getProperty("pkc.swim.ways", "bcad").split("")) {
            long t0 = System.nanoTime();
            double[] first = {0.0};
            StringBuilder out = new StringBuilder();
            PlanSearch[] search = new PlanSearch[1];
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxTicks = RouteChainSwim.MOST_TICKS;
            c.threads = Integer.getInteger("pkc.swim.threads", 1);
            c.cancelled = () -> System.nanoTime() - t0 > seconds * 1.0e9 || first[0] > 0.0 && System.nanoTime() - first[0] > 1.0e9;
            c.onRoute = (keys, yaws) -> {
                first[0] = first[0] == 0.0 ? System.nanoTime() : first[0];
                out.append(String.format(Locale.ROOT, " [%d at %.2f s, %.2fM]", keys.length, (System.nanoTime() - t0) / 1.0e9, search[0].work() / 1.0e6));
            };
            c.slices = "cdefg".contains(way);
            if ("g".equals(way)) {
                c.ways = true;
                c.spread = 1.0;
                c.eagerMiss = 0.05;
                c.dive = 0.1;
                c.shares = true;
            }
            c.eagerMiss = "e".equals(way) ? 0.05 : c.eagerMiss;
            AabbGoal to = new AabbGoal(map.whole(hop.to));
            if (!"ad".contains(way)) {
                c.mapped = "fg".contains(way) ? new PlanForward(new PlanMap(world, start, to.region(), true), RouteChainSwim.MOST_TICKS, c.cancelled) : map.swimmable(start, from, hop.to, to.region(), c.cancelled);
                c.mapped.seekGoal();
            }
            double mapped = (System.nanoTime() - t0) / 1.0e9;
            search[0] = new PlanSearch(world, timeline, start.copy(), to, c);
            if (c.slices) {
                while (!c.cancelled.getAsBoolean()) {
                    search[0].slice(RouteChainSwim.SLICE);
                    if (search[0].idle()) {
                        out.append(" idle");
                        break;
                    }
                }
            } else {
                search[0].run();
            }
            System.out.println(String.format(Locale.ROOT, "PROBE %s map %.2f to %s first possible %d:%s total %.2f s %.2fM", way, mapped, map.name(hop.to), search[0].firstPossibleTick(), out, (System.nanoTime() - t0) / 1.0e9, search[0].work() / 1.0e6));
        }
    }

    private static final class AabbGoal implements RouteGoal {
        private final de.legoshi.parkourcalc.core.sim.AABB region;

        AabbGoal(de.legoshi.parkourcalc.core.sim.AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - region.min.y) < 1.0e-3 && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public de.legoshi.parkourcalc.core.sim.AABB region() {
            return region;
        }
    }
}
