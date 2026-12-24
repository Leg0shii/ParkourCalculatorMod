package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Collections;
import java.util.Locale;

public final class SwimProbe {

    private SwimProbe() {
    }

    public static void run(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal) {
        String states = System.getProperty("pkc.swim.states", "");
        if (states.isEmpty()) {
            look(world, timeline, start, goal);
            return;
        }
        for (String state : states.split(";")) {
            String[] q = state.split(",");
            FastPlayer at = start.copy();
            at.posX = Double.parseDouble(q[0]);
            at.posY = Double.parseDouble(q[1]);
            at.posZ = Double.parseDouble(q[2]);
            at.minX = at.posX - 0.30000001192092896;
            at.maxX = at.posX + 0.30000001192092896;
            at.minZ = at.posZ - 0.30000001192092896;
            at.maxZ = at.posZ + 0.30000001192092896;
            at.minY = at.posY;
            at.maxY = at.posY + 1.7999999523162842;
            at.motionX = Double.parseDouble(q[3]);
            at.motionY = -0.0784000015258789;
            at.motionZ = Double.parseDouble(q[4]);
            at.onGround = true;
            System.out.println("STATE " + state);
            look(world, timeline, at, goal);
        }
    }

    private static void look(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal) {
        String kick = System.getProperty("pkc.swim.kick", "");
        if (!kick.isEmpty()) {
            for (String cap : kick.split(",")) {
                kick(timeline != null ? timeline : new FastWorld[]{world}, start, goal, Integer.parseInt(cap));
            }
            return;
        }
        RouteChainMap map = new RouteChainMap(world, start, Collections.singletonList(goal.region()), 4, () -> false);
        map.aim(goal.region());
        RouteChainMap.Node from = start.onGround ? map.on(map.map.surfaceUnder(start), start.posX, start.posZ) : map.start;
        RouteChainMap.Hop hop = null;
        for (RouteChainMap.Hop h : from.hops.values()) {
            hop = (h.swims || Boolean.getBoolean("pkc.swim.leg")) && h.to.stands() && map.name(h.to).contains(System.getProperty("pkc.swim.to", "")) && (hop == null || map.cost(h) + h.to.left < map.cost(hop) + hop.to.left) ? h : hop;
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
        if (Boolean.getBoolean("pkc.swim.leg")) {
            leg(world, timeline, start, map, from, hop.to, seconds);
            return;
        }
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

    private static void leg(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteChainMap map, RouteChainMap.Node from, RouteChainMap.Node to, double seconds) {
        for (int tier = 0; tier <= Integer.getInteger("pkc.swim.tier", 0); tier++) {
            long t0 = System.nanoTime();
            RouteChainKick kick = RouteChainSwim.kick(world, timeline, start, RouteChain.springy(map, from, to), tier, new java.util.concurrent.ConcurrentHashMap<java.util.List<Object>, RouteChainKick>());
            StringBuilder out = new StringBuilder();
            if (kick != null && System.getProperty("pkc.swim.watch") != null) {
                kick.trace = new StringBuilder();
                kick.watch = watched(timeline == null ? new FastWorld[]{world} : timeline, start, System.getProperty("pkc.swim.watch"));
            }
            while (kick != null && RouteChainSwim.slice(kick, tier, () -> System.nanoTime() - t0 > seconds * 1.0e9, (p, keys, yaws) -> out.append(String.format(Locale.ROOT, " [%d at %.2f s, %.2fM, %.2f %.2f v %.3f]", keys.length, (System.nanoTime() - t0) / 1.0e9, kick.work() / 1.0e6, p.posX, p.posZ, p.motionY)))) {
                if (System.nanoTime() - t0 > seconds * 1.0e9) {
                    break;
                }
            }
            if (kick != null && kick.trace != null) {
                System.out.println(kick.trace);
            }
            System.out.println(String.format(Locale.ROOT, "LEG tier %d to %s:%s total %.2f s, %.2fM", tier, map.name(to), out, (System.nanoTime() - t0) / 1.0e9, kick == null ? 0.0 : kick.work() / 1.0e6));
        }
    }

    private static FastPlayer[] watched(FastWorld[] worlds, FastPlayer start, String file) {
        try {
            java.util.List<String> text = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file.split("@")[0]), java.nio.charset.StandardCharsets.UTF_8);
            FastPlayer[] out = new FastPlayer[Math.min(text.size(), Integer.parseInt(file.split("@")[1])) + 1];
            FastPlayer p = start.copy();
            de.legoshi.parkourcalc.core.fastsim.Movement189 movement = de.legoshi.parkourcalc.core.fastsim.Movement189.on(worlds[0]);
            out[0] = p.copy();
            for (int t = 0; t + 1 < out.length; t++) {
                String[] q = text.get(t).trim().split(" ");
                p.yaw = Float.parseFloat(q[q.length - 1]);
                movement.world(worlds[Math.min(t, worlds.length - 1)]);
                movement.tick(p, Integer.parseInt(q[0]));
                out[t + 1] = p.copy();
            }
            return out;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void kick(FastWorld[] worlds, FastPlayer start, RouteGoal goal, int cap) {
        String file = System.getProperty("pkc.swim.replay", "");
        if (!file.isEmpty()) {
            replay(worlds, start, goal, file);
        }
        long t0 = System.nanoTime();
        RouteChainKick search = new RouteChainKick(worlds, start, goal, cap, RouteChainSwim.TURNS);
        double looked = (System.nanoTime() - t0) / 1.0e9;
        long looks = search.work();
        System.out.println("KICK start " + start.describe());
        System.out.println("KICK look " + looked + " s, " + looks + " ticks" + (Boolean.getBoolean("pkc.swim.trace") ? search.seen() : ""));
        search.trace = new StringBuilder();
        double seconds = Double.parseDouble(System.getProperty("pkc.swim.seconds", "6"));
        int[] best = {0, 0};
        int[][] keys = new int[1][];
        float[][] yaws = new float[1][];
        int ticks = search.search(RouteChainSwim.MOST_TICKS, () -> System.nanoTime() - t0 > seconds * 1.0e9, (p, k, y) -> {
            best[0] = k.length;
            best[1]++;
            keys[0] = k;
            yaws[0] = y;
        });
        if (Boolean.getBoolean("pkc.swim.trace")) {
            System.out.println(search.trace);
        }
        System.out.println(String.format(Locale.ROOT, "KICK cap %d: %d ticks, %d replayed at %d, %.2f s, %.2fM", cap, ticks, best[1], best[0], (System.nanoTime() - t0) / 1.0e9, search.work() / 1.0e6));
        if (keys[0] != null) {
            show(worlds, start, goal, keys[0], yaws[0]);
        }
    }

    private static void replay(FastWorld[] worlds, FastPlayer start, RouteGoal goal, String file) {
        try {
            com.google.gson.JsonArray rows = new com.google.gson.JsonParser().parse(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(file)))).getAsJsonObject().getAsJsonArray("rows");
            int[] keys = new int[rows.size()];
            float[] yaws = new float[rows.size()];
            for (int i = 0; i < keys.length; i++) {
                for (com.google.gson.JsonElement key : rows.get(i).getAsJsonObject().getAsJsonArray("keys")) {
                    keys[i] |= key.getAsString().equals("W") ? 1 : key.getAsString().equals("S") ? 2 : key.getAsString().equals("A") ? 4 : key.getAsString().equals("D") ? 8
                            : key.getAsString().equals("JUMP") ? 16 : key.getAsString().equals("SNEAK") ? 32 : 64;
                }
                yaws[i] = (i == 0 ? start.yaw : yaws[i - 1]) + rows.get(i).getAsJsonObject().get("yaw").getAsFloat();
            }
            show(worlds, start, goal, keys, yaws);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void show(FastWorld[] worlds, FastPlayer start, RouteGoal goal, int[] keys, float[] yaws) {
        FastPlayer p = start.copy();
        de.legoshi.parkourcalc.core.fastsim.Movement189 movement = de.legoshi.parkourcalc.core.fastsim.Movement189.on(worlds[0]);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            System.out.println(String.format(Locale.ROOT, "%d keys %d yaw %.1f: %.4f %.4f %.4f v %.4f %.4f %.4f%s%s%s medium %d", i, keys[i], yaws[i], p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ,
                    p.onGround ? " ground" : "", p.collidedHorizontally ? " wall" : "", p.inWater ? " water" : "", p.medium));
        }
        System.out.println("REACHED " + goal.reached(new RouteProbe(new de.legoshi.parkourcalc.core.sim.Vec3dCore(p.posX, p.posY, p.posZ), new de.legoshi.parkourcalc.core.sim.Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, null, p.yaw)));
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
