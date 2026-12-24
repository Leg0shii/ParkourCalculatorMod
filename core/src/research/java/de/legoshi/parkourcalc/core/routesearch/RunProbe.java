package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Collections;
import java.util.Locale;

public final class RunProbe {

    private RunProbe() {
    }

    private static boolean traced;

    private static void trace(FastWorld[] worlds, FastPlayer at, int tick, RouteTailRun.Arrival arrival) {
        FastPlayer p = at.copy();
        for (int t = 0; t < arrival.keys.length; t++) {
            p.yaw = arrival.yaws[t];
            FastWorld now = worlds[Math.min(tick + t, worlds.length - 1)];
            de.legoshi.parkourcalc.core.fastsim.Movement189.on(now).tick(p, arrival.keys[t]);
            System.out.println(String.format(Locale.ROOT, "TRACE %d (%.3f %.3f %.3f) v %.3f %.3f %.3f keys %d yaw %.1f %s %s", t + 1, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, arrival.keys[t], arrival.yaws[t], p.onGround ? "G" : "-", p.collidedHorizontally ? "wall" : ""));
        }
    }

    private static void climb(FastWorld[] worlds, FastPlayer at, String[] box) {
        double[] b = java.util.Arrays.stream(box).mapToDouble(Double::parseDouble).toArray();
        for (int round = 0; round < Integer.getInteger("pkc.run.seeds", 3); round++) {
            long t0 = System.nanoTime();
            StringBuilder out = new StringBuilder();
            RouteChainClimb climb = new RouteChainClimb(worlds, at.copy(), new RouteChain.Landing(new de.legoshi.parkourcalc.core.sim.AABB(new de.legoshi.parkourcalc.core.sim.Vec3dCore(b[0], b[1], b[2]), new de.legoshi.parkourcalc.core.sim.Vec3dCore(b[3], b[1] + 0.1, b[4]))));
            boolean possible = climb.possible();
            out.append(String.format(Locale.ROOT, " fields %.2f s", (System.nanoTime() - t0) / 1.0e9));
            int ticks = possible ? climb.search(RouteChainClimb.MOST, () -> false, (player, keys, yaws) -> out.append(String.format(Locale.ROOT, " %d@%.1fM", keys.length, climb.work() / 1.0e6))) : -1;
            System.out.println(String.format(Locale.ROOT, "CLIMB possible %b: %d ticks, %.2fM in %.2f s:%s", possible, ticks, climb.work() / 1.0e6, (System.nanoTime() - t0) / 1.0e9, out.length() > 300 ? out.substring(0, 300) : out));
        }
    }

    public static void run(FastWorld world, FastWorld[] timeline, FastPlayer at, int tick, RouteGoal goal, String to) {
        if (!System.getProperty("pkc.run.climb", "").isEmpty()) {
            climb(timeline == null ? new FastWorld[]{world} : java.util.Arrays.copyOfRange(timeline, tick, timeline.length), at, System.getProperty("pkc.run.climb").split(","));
            return;
        }
        RouteChainMap map = new RouteChainMap(timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)], at, Collections.singletonList(goal.region()), 4, () -> false);
        map.aim(goal.region());
        RouteChainMap.Node from = map.on(map.map.surfaceUnder(at), at.posX, at.posZ);
        RouteChainMap.Node end = null;
        for (RouteChainMap.Node node : map.nodes) {
            end = node.stands() && map.name(node).contains(to) ? node : end;
        }
        System.out.println(String.format(Locale.ROOT, "RUN from %s (%.3f %.3f) v %.3f %.3f to %s", map.name(from), at.posX, at.posZ, at.motionX, at.motionZ, end == null ? "nothing" : map.name(end)));
        if (Boolean.getBoolean("pkc.run.way")) {
            way(map, from);
        }
        if (Boolean.getBoolean("pkc.run.hops")) {
            hops(map, from);
        }
        String over = System.getProperty("pkc.run.over", "");
        if (over.contains("|") && end != null) {
            java.util.List<java.util.List<de.legoshi.parkourcalc.core.sim.AABB>> places = new java.util.ArrayList<java.util.List<de.legoshi.parkourcalc.core.sim.AABB>>();
            for (String name : over.split("\\|")) {
                for (RouteChainMap.Node node : map.nodes) {
                    if (node.stands() && map.name(node).contains(name)) {
                        places.add(map.together(node));
                        System.out.println("PLACE " + map.name(node) + " " + box(map.together(node).get(0)) + " of " + map.together(node).size());
                        break;
                    }
                }
            }
            for (int seed = 0; Boolean.getBoolean("pkc.run.speed") && seed < Integer.getInteger("pkc.run.seeds", 3); seed++) {
                long t0 = System.nanoTime();
                StringBuilder out = new StringBuilder();
                java.util.List<de.legoshi.parkourcalc.core.sim.AABB> pads = new java.util.ArrayList<de.legoshi.parkourcalc.core.sim.AABB>();
                pads.add(RouteTailSpeed.grown(map.whole(from), map.together(from)));
                places.forEach(place -> pads.add(RouteTailSpeed.grown(place.get(0), place)));
                pads.add(map.place(end));
                RouteTailSpeed run = new RouteTailSpeed(t -> timeline == null ? world : timeline[Math.min(tick + t, timeline.length - 1)], at.copy(), pads, seed, Long.getLong("pkc.run.work", 4_000_000L), () -> false);
                run.landings(3, a -> out.append(String.format(Locale.ROOT, "%n   %d at %.2f s:%s", a.keys.length, (System.nanoTime() - t0) / 1.0e9, grounds(timeline == null ? new FastWorld[]{world} : timeline, at, tick, a))));
                System.out.println(String.format(Locale.ROOT, "OVER %d places seed %d %.2f s %.2fM miss %.5f%s", places.size(), seed, (System.nanoTime() - t0) / 1.0e9, run.work / 1.0e6, run.miss, out) + String.format(Locale.ROOT, " bound %.4f asked %d flown %d", run.bound, run.asked, run.flown));
            }
            for (int seed = 0; !Boolean.getBoolean("pkc.run.speed") && seed < Integer.getInteger("pkc.run.seeds", 3); seed++) {
                long t0 = System.nanoTime();
                StringBuilder out = new StringBuilder();
                RouteTailHops run = RouteTailHops.over(t -> timeline == null ? world : timeline[Math.min(tick + t, timeline.length - 1)], at.copy(), places, map.place(end), seed, Long.getLong("pkc.run.work", 4_000_000L), () -> false);
                run.landings(3, a -> out.append(String.format(Locale.ROOT, "%n   %d at %.2f s:%s", a.keys.length, (System.nanoTime() - t0) / 1.0e9, grounds(timeline == null ? new FastWorld[]{world} : timeline, at, tick, a))));
                System.out.println(String.format(Locale.ROOT, "OVER %d places seed %d %.2f s %.2fM miss %.5f%s", places.size(), seed, (System.nanoTime() - t0) / 1.0e9, run.work / 1.0e6, run.miss, out));
            }
            return;
        }
        for (RouteChainMap.Node node : map.nodes) {
            for (int seed = 0; end != null && !over.isEmpty() && node.stands() && map.name(node).contains(over) && seed < Integer.getInteger("pkc.run.seeds", 3); seed++) {
                long t0 = System.nanoTime();
                StringBuilder out = new StringBuilder();
                RouteTailHops run = new RouteTailHops(t -> timeline == null ? world : timeline[Math.min(tick + t, timeline.length - 1)], at.copy(), map.together(node), map.place(end), rung(), Integer.getInteger("pkc.run.leaps", 2), seed, Long.getLong("pkc.run.work", 4_000_000L), () -> false);
                de.legoshi.parkourcalc.core.sim.AABB cell = rung();
                for (PlanLadder ladder : map.map.ladders) {
                    if (cell != null && ladder.x == cell.min.x && ladder.z == cell.min.z && ladder.low <= cell.min.y && ladder.high >= cell.min.y) {
                        run.against(ladder);
                    }
                }
                run.landings(3, a -> out.append(String.format(Locale.ROOT, "%n   %d at %.2f s:%s", a.keys.length, (System.nanoTime() - t0) / 1.0e9, grounds(timeline == null ? new FastWorld[]{world} : timeline, at, tick, a))));
                System.out.println(String.format(Locale.ROOT, "HOPS over %s seed %d %.2f s %.2fM miss %.5f%s", map.name(node), seed, (System.nanoTime() - t0) / 1.0e9, run.work / 1.0e6, run.miss, out));
                if (Boolean.getBoolean("pkc.run.closest") && run.closest != null) {
                    FastPlayer p = at.copy();
                    for (int i = 0; i < run.closest.keys.length; i++) {
                        p.yaw = run.closest.yaws[i];
                        de.legoshi.parkourcalc.core.fastsim.Movement189.on(timeline == null ? world : timeline[Math.min(tick + i, timeline.length - 1)]).tick(p, run.closest.keys[i]);
                        System.out.println(String.format(Locale.ROOT, "  %d key %d yaw %.1f (%.4f %.4f %.4f) v %.3f %.3f %b", tick + i + 1, run.closest.keys[i], run.closest.yaws[i], p.posX, p.posY, p.posZ, p.motionX, p.motionZ, p.onGround));
                    }
                    de.legoshi.parkourcalc.core.sim.AABB onto = map.place(end);
                    System.out.println("  place " + onto.min.x + " " + onto.max.x + " " + onto.min.z + " " + onto.max.z + " y " + onto.min.y);
                }
            }
        }
        if (!over.isEmpty()) {
            return;
        }
        for (int seed = 0; end != null && seed < Integer.getInteger("pkc.run.seeds", 3); seed++) {
            long t0 = System.nanoTime();
            StringBuilder out = new StringBuilder();
            RouteTailRun run = new RouteTailRun(t -> timeline == null ? world : timeline[Math.min(tick + t, timeline.length - 1)], at.copy(), map.together(from), map.place(end), seed, () -> false).until(Integer.getInteger("pkc.run.last", 100000) - tick);
            if (Boolean.getBoolean("pkc.run.quick")) {
                run.quick(Long.getLong("pkc.route.chainQuickWork", 1_000_000L), !Boolean.getBoolean("pkc.run.medium"));
            }
            if (Boolean.getBoolean("pkc.run.warm")) {
                run.knows(() -> KNOWN, Boolean.getBoolean("pkc.run.only") && !KNOWN.isEmpty());
            }
            run.landings(8, a -> out.append(String.format(Locale.ROOT, "%n   %d at %.2f s:%s", a.keys.length, (System.nanoTime() - t0) / 1.0e9, grounds(timeline == null ? new FastWorld[]{world} : timeline, at, tick, a))));
            if (Boolean.getBoolean("pkc.run.trace") && !traced) {
                traced = true;
                run.landings(1, arrival -> trace(timeline == null ? new FastWorld[]{world} : timeline, at, tick, arrival));
            }
            KNOWN.addAll(run.landed());
            System.out.println(String.format(Locale.ROOT, "RUN seed %d %.2f s %.2fM miss %.2f%s", seed, (System.nanoTime() - t0) / 1.0e9, run.work / 1.0e6, run.miss, out));
        }
    }

    private static void way(RouteChainMap map, RouteChainMap.Node from) {
        java.util.Set<RouteChainMap.Node> seen = new java.util.HashSet<RouteChainMap.Node>();
        for (RouteChainMap.Node at = from; at != null && seen.add(at);) {
            RouteChainMap.Hop best = null;
            for (RouteChainMap.Hop hop : at.hops.values()) {
                best = best == null || map.cost(hop) + hop.to.left < map.cost(best) + best.to.left ? hop : best;
            }
            System.out.println(String.format(Locale.ROOT, "WAY %s left %.0f%s", map.name(at), at.left, best == null ? "" : String.format(Locale.ROOT, " next %d%s", best.ticks, best.swims ? " swims" : "")));
            at = best == null || best.to.left == Double.POSITIVE_INFINITY ? null : best.to;
        }
    }

    private static void hops(RouteChainMap map, RouteChainMap.Node from) {
        System.out.println(String.format(Locale.ROOT, "HOPS of %s left %.0f bare %.0f latest %.0f", map.name(from), from.left, from.bare, from.latest));
        for (RouteChainMap.Hop hop : from.hops.values()) {
            RouteChainMap.Node to = hop.to;
            System.out.println(String.format(Locale.ROOT, "HOP %s %d left %.0f bare %.0f bounce %.2f of %.2f fall %.2f%s%s%s box %s", map.name(to), hop.ticks, to.left, to.bare, hop.bounce, to.bounce, map.fall(to, from), hop.swims ? " swims" : "", map.slow(from, to) ? " slow" : "", map.weakly(from, to) ? " weakly" : "", to.stands() ? box(map.whole(to)) : ""));
        }
    }

    private static de.legoshi.parkourcalc.core.sim.AABB rung() {
        String[] at = System.getProperty("pkc.run.rung", "").split(",");
        if (at.length < 3) {
            return null;
        }
        double x = Double.parseDouble(at[0]);
        double y = Double.parseDouble(at[1]);
        double z = Double.parseDouble(at[2]);
        return new de.legoshi.parkourcalc.core.sim.AABB(new de.legoshi.parkourcalc.core.sim.Vec3dCore(x, y, z), new de.legoshi.parkourcalc.core.sim.Vec3dCore(x + 1, y + (at.length > 3 ? Double.parseDouble(at[3]) : 1.0), z + 1));
    }

    private static String box(de.legoshi.parkourcalc.core.sim.AABB box) {
        return String.format(Locale.ROOT, "x %.2f %.2f y %.2f z %.2f %.2f", box.min.x, box.max.x, box.min.y, box.min.z, box.max.z);
    }

    private static final java.util.List<RouteTailRun.Flight> KNOWN = new java.util.ArrayList<RouteTailRun.Flight>();

    private static String grounds(FastWorld[] worlds, FastPlayer start, int tick, RouteTailRun.Arrival a) {
        FastPlayer p = start.copy();
        de.legoshi.parkourcalc.core.fastsim.Movement189 movement = de.legoshi.parkourcalc.core.fastsim.Movement189.on(worlds[0]);
        StringBuilder out = new StringBuilder();
        boolean ground = p.onGround;
        for (int t = 0; t < a.keys.length; t++) {
            p.yaw = a.yaws[t];
            movement.world(worlds[Math.min(worlds.length - 1, tick + t)]);
            movement.tick(p, a.keys[t]);
            if (p.onGround != ground) {
                out.append(String.format(Locale.ROOT, " %s%d(%.2f %.2f)", p.onGround ? "+" : "-", t + 1, p.posX, p.posZ));
            }
            ground = p.onGround;
            if (Integer.getInteger("pkc.run.trace", Integer.MAX_VALUE) <= t + 1) {
                out.append(String.format(Locale.ROOT, "%n      %d %.2f %.2f %.2f (%.3f %.3f %.3f) keys %d yaw %.0f%s", t + 1, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, a.keys[t], a.yaws[t], p.collidedHorizontally ? " wall" : ""));
            }
        }
        return out.toString();
    }
}
