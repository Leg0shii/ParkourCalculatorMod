package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class RouteOrderProbe {

    private RouteOrderProbe() {
    }

    public static void run(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal) throws IOException {
        if (Integer.getInteger("pkc.order.from") != null) {
            part(world, timeline, start);
            return;
        }
        if (System.getProperty("pkc.order.engine") != null) {
            engine(world, timeline, start, goal);
            return;
        }
        long t0 = System.nanoTime();
        RouteChainMap map = RouteChainMap.withPerches(world, timeline, start, Collections.singletonList(goal.region()), 4, () -> false);
        map.aim(goal.region());
        System.out.println(String.format(Locale.ROOT, "MAP %s left %.0f in %.1f s", map, map.start.left, (System.nanoTime() - t0) / 1.0e9));
        if (Boolean.getBoolean("pkc.atlas")) {
            RouteAtlasProbe.run(map, goal, world, timeline, start);
            return;
        }
        double[] there = there(map);
        for (int slack : new int[]{0, 5, 10, 20, 30, 40, 60}) {
            Set<Integer> surfaces = new HashSet<Integer>();
            Set<Integer> parts = new HashSet<Integer>();
            int nodes = 0;
            int ladders = 0;
            int hops = 0;
            for (RouteChainMap.Node n : map.nodes) {
                if (there[n.id] + n.left <= map.start.left + slack) {
                    nodes++;
                    ladders += n.stands() ? 0 : 1;
                    surfaces.add(n.surface);
                    parts.add(n.part);
                    for (RouteChainMap.Hop h : n.hops.values()) {
                        hops += there[n.id] + h.ticks + h.to.left <= map.start.left + slack ? 1 : 0;
                    }
                }
            }
            System.out.println("SLACK " + slack + " nodes " + nodes + " ladder " + ladders + " parts " + parts.size() + " hops " + hops);
        }
        if (Integer.getInteger("pkc.order.lane", 0) > 0) {
            lane(map, goal, world, timeline, start);
        }
        if (Integer.getInteger("pkc.order.target", 0) > 0) {
            orders(map, goal, world, timeline, start);
        }
        for (String file : System.getProperty("pkc.order.routes", "").split(",")) {
            if (!file.isEmpty()) {
                route(map, world, timeline, start, file);
            }
        }
    }

    private static void engine(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal) {
        long t0 = System.nanoTime();
        double cpu = cpu();
        long until = t0 + Integer.getInteger("pkc.order.seconds", 60) * 1_000_000_000L;
        int[] best = {Integer.getInteger("pkc.order.best", 0)};
        RouteEngine.Task task = new RouteEngine.Task(world, timeline, start, goal, Integer.getInteger("pkc.order.threads", 1), () -> best[0], () -> System.nanoTime() > until, work -> new Thread(work));
        if ("true".equals(System.getProperty("pkc.order.notes"))) {
            RouteSets.note = text -> System.out.println(String.format(Locale.ROOT, "LANE [%.1f] ", (System.nanoTime() - t0) / 1.0e9) + text);
        }
        boolean out = RouteParts.named(System.getProperty("pkc.order.engine"), RouteEngine.class).get().search(task, (keys, yaws) -> {
            FastPlayer[] states = play(world, timeline, start, keys, yaws);
            boolean lands = WaveRoute.reach(goal).reached(states[keys.length]);
            System.out.println(String.format(Locale.ROOT, "ROUTE %d at %.1f s, %.1f core s, %s", keys.length, (System.nanoTime() - t0) / 1.0e9, cpu() - cpu, lands ? "lands" : "DOES NOT LAND"));
            best[0] = best[0] == 0 ? keys.length : Math.min(best[0], keys.length);
            return true;
        });
        System.out.println(String.format(Locale.ROOT, "ENGINE %s best %d in %.1f s, %.1f core s", out, best[0], (System.nanoTime() - t0) / 1.0e9, cpu() - cpu));
    }

    private static double cpu() {
        return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1.0e9;
    }

    private static void improve(String how, FastWorld world, FastWorld[] later, FastPlayer start, RouteGoal goal, int[] keys, float[] yaws) {
        long t0 = System.nanoTime();
        double cpu = cpu();
        double seconds = Integer.getInteger("pkc.order.seconds", 40);
        int threads = Integer.getInteger("pkc.probe.threads", 2);
        StringBuffer gains = new StringBuffer();
        int[] best = {keys.length};
        java.util.function.BiConsumer<int[], float[]> found = (k, y) -> {
            if (k.length < best[0]) {
                best[0] = k.length;
                gains.append(String.format(Locale.ROOT, " %d at %.1f s, %.1f core s", k.length, (System.nanoTime() - t0) / 1.0e9, cpu() - cpu));
            }
        };
        if (how.equals("chain")) {
            RouteChain.Config c = new RouteChain.Config();
            c.threads = threads;
            c.onlyGiven = true;
            c.dry = Math.min(6.0, 0.05 * keys.length);
            c.cancelled = () -> System.nanoTime() - t0 > seconds * 1.0e9;
            c.onRoute = found;
            RouteChain chain = new RouteChain(world, later, start, goal, c);
            chain.shorten(keys, yaws);
            RouteChain.Result shorter = chain.run();
            for (String line : shorter.note.split("\n")) {
                if (line.contains("parts ") || line.contains("orders asked") || line.contains("cut ")) {
                    System.out.println("  " + line);
                }
            }
        } else if (how.equals("rows")) {
            WaveRoute build = new WaveRoute(world, new de.legoshi.parkourcalc.core.fastsim.FastSimulator.State(start.copy()), goal, null, new de.legoshi.parkourcalc.core.ui.InputRow()).timeline(later);
            RowsPlan.Config c = new RowsPlan.Config();
            c.threads = threads;
            c.cancelled = () -> System.nanoTime() - t0 > seconds * 1.0e9;
            c.onRoute = rows -> found.accept(new int[rows.size()], null);
            List<de.legoshi.parkourcalc.core.ui.InputRow> old = build.rows(keys, yaws);
            if (old == null) {
                System.out.println("IMPROVE rows can not be read");
                return;
            }
            RowsPlan plan = new RowsPlan(world, later, start, goal, build, c);
            plan.run(old);
            System.out.println("NOTE " + plan.note());
        } else {
            PlanSearch.Config c = new PlanSearch.Config();
            c.threads = threads;
            c.maxWork = 60_000_000L;
            c.maxTicks = Math.min(keys.length - 1, 110);
            c.extraTicks = Math.max(c.extraTicks, c.maxTicks);
            c.proves = true;
            c.siftsGuided = false;
            c.given.add(new PlanSearch.Given(keys, yaws));
            c.cancelled = () -> System.nanoTime() - t0 > seconds * 1.0e9;
            c.onRoute = found;
            new PlanSearch(world, later, start, goal, c).run();
        }
        System.out.println(String.format(Locale.ROOT, "IMPROVE %s %d to %d, ends at %.1f s, %.1f core s:%s", how, keys.length, best[0], (System.nanoTime() - t0) / 1.0e9, cpu() - cpu, gains));
    }

    private static void part(FastWorld world, FastWorld[] timeline, FastPlayer start) throws IOException {
        PlanSearch.Given real = read(System.getProperty("pkc.order.follow"));
        FastPlayer[] all = play(world, timeline, start, real.keys, real.yaws);
        int from = Integer.getInteger("pkc.order.from");
        int to = Integer.getInteger("pkc.order.to");
        double side = Double.parseDouble(System.getProperty("pkc.order.side", "0.15"));
        FastPlayer end = all[to];
        RouteGoal goal = new RouteChainSeams.Landing(new de.legoshi.parkourcalc.core.sim.AABB(new de.legoshi.parkourcalc.core.sim.Vec3dCore(end.posX - side, end.posY, end.posZ - side), new de.legoshi.parkourcalc.core.sim.Vec3dCore(end.posX + side, end.posY, end.posZ + side)));
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
        FastPlayer[] states = Arrays.copyOfRange(all, from, to + 1);
        FastWorld now = later == null ? world : later[0];
        String how = System.getProperty("pkc.order.improve");
        if (how != null) {
            for (String each : how.split(",")) {
                improve(each, now, later, states[0], goal, Arrays.copyOfRange(real.keys, from, to), Arrays.copyOfRange(real.yaws, from, to));
            }
            return;
        }
        long t0 = System.nanoTime();
        RouteChainMap map = RouteChainMap.withPerches(now, later, states[0], Collections.singletonList(goal.region()), 1, () -> false);
        map.aim(goal.region());
        System.out.println(String.format(Locale.ROOT, "MAP %s left %.0f of %d in %.1f s", map, map.start.left, to - from, (System.nanoTime() - t0) / 1.0e9));
        System.out.println("PART start " + map.map.start + " under " + map.map.surfaceUnder(states[0]) + " motion " + states[0].motionY + " ground " + states[0].onGround + " origin same " + (map.map.origin == states[0]) + (map.map.start < 0 ? "" : " bouncy " + map.map.surfaces[map.map.start].bouncy));
        long t1 = System.nanoTime();
        long until = t1 + Integer.getInteger("pkc.order.seconds", 100) * 1_000_000_000L;
        RouteOrderLane lane = new RouteOrderLane(t -> later == null ? now : later[Math.min(t, later.length - 1)], goal, map, Integer.getInteger("pkc.order.threads", 1), () -> System.nanoTime() > until);
        lane.config.note = text -> System.out.println(String.format(Locale.ROOT, "  [%.1f] ", (System.nanoTime() - t1) / 1.0e9) + text);
        lane.note = text -> System.out.println(String.format(Locale.ROOT, "LANE [%.1f] ", (System.nanoTime() - t1) / 1.0e9) + text);
        lane.wide = !"false".equals(System.getProperty("pkc.order.wide"));
        lane.states = states;
        double[][] places = new double[states.length][];
        for (int t = 0; t < states.length; t++) {
            places[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
        }
        lane.found = way -> {
            FastPlayer[] walked = play(now, later, states[0], way.keys, way.yaws);
            FastPlayer q = walked[walked.length - 1];
            int[] keys = Arrays.copyOf(real.keys, from + way.keys.length);
            float[] yaws = Arrays.copyOf(real.yaws, keys.length);
            System.arraycopy(way.keys, 0, keys, from, way.keys.length);
            System.arraycopy(way.yaws, 0, yaws, from, way.yaws.length);
            de.legoshi.parkourcalc.core.fastsim.RowsJoin.Result back = de.legoshi.parkourcalc.core.fastsim.RowsJoin.join(t -> timeline == null ? world : timeline[Math.min(t, timeline.length - 1)], all, real.keys, real.yaws, q, keys.length, to, all.length - 1);
            System.out.println(String.format(Locale.ROOT, "LANDED %d at %.1f s, off %.3f %.3f speed %.3f %.3f of %.3f %.3f %s", way.keys.length, (System.nanoTime() - t1) / 1.0e9, q.posX - end.posX, q.posZ - end.posZ, q.motionX, q.motionZ, end.motionX, end.motionZ, back.keys != null ? "JOINS" : "no join"));
        };
        PlanSearch.Given best = lane.better(states[0], places);
        System.out.println(String.format(Locale.ROOT, "LANE best %d of %d in %.1f s, solves %d tuned %d, not modelled %s", best == null ? 0 : best.keys.length, to - from, (System.nanoTime() - t1) / 1.0e9, lane.search.solves(), lane.search.tuned, lane.search.skipped));
    }

    private static void lane(RouteChainMap map, RouteGoal goal, FastWorld world, FastWorld[] timeline, FastPlayer start) throws IOException {
        long t0 = System.nanoTime();
        long until = t0 + Integer.getInteger("pkc.order.seconds", 100) * 1_000_000_000L;
        RouteOrderLane lane = new RouteOrderLane(t -> timeline == null ? world : timeline[Math.min(t, timeline.length - 1)], goal, map, Integer.getInteger("pkc.order.threads", 4), () -> System.nanoTime() > until);
        lane.config.width = Integer.getInteger("pkc.order.width", lane.config.width);
        lane.config.most = Integer.getInteger("pkc.order.most", lane.config.most);
        lane.config.miss = Double.parseDouble(System.getProperty("pkc.order.miss", "" + lane.config.miss));
        lane.config.fill = Integer.getInteger("pkc.order.fill", lane.config.fill);
        lane.config.late = Integer.getInteger("pkc.order.late", lane.config.late);
        lane.config.runs = Integer.getInteger("pkc.order.runs", lane.config.runs);
        lane.config.enough = Integer.getInteger("pkc.order.enough", lane.config.enough);
        lane.config.note = text -> System.out.println(String.format(Locale.ROOT, "  [%.1f] ", (System.nanoTime() - t0) / 1.0e9) + text);
        lane.note = text -> System.out.println(String.format(Locale.ROOT, "LANE [%.1f] ", (System.nanoTime() - t0) / 1.0e9) + text);
        lane.found = way -> {
            System.out.println(String.format(Locale.ROOT, "LANDED %d at %.1f s", way.keys.length, (System.nanoTime() - t0) / 1.0e9));
            write(way);
        };
        String follow = System.getProperty("pkc.order.follow", "");
        if (!follow.isEmpty()) {
            PlanSearch.Given real = read(follow);
            FastPlayer[] states = play(world, timeline, start, real.keys, real.yaws);
            lane.states = states;
            lane.known = new double[states.length][];
            for (int t = 0; t < states.length; t++) {
                lane.known[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
                if (t < Integer.getInteger("pkc.order.real", 0)) {
                    System.out.println(String.format(Locale.ROOT, "REAL %d %.6f %.4f %.6f medium %d hits %s ground %s sprints %s push %.3f", t, states[t].posX, states[t].posY, states[t].posZ, states[t].medium, states[t].collidedHorizontally, states[t].onGround, states[t].sprinting, states[t].jumpMovementFactor));
                }
            }
        }
        String other = System.getProperty("pkc.order.other", "");
        if (!other.isEmpty()) {
            alike(map, goal, start, lane, places(world, timeline, start, read(other)));
            return;
        }
        lane.wide = !"false".equals(System.getProperty("pkc.order.wide"));
        PlanSearch.Given best = Boolean.getBoolean("pkc.order.trace") ? lane.better(start, lane.known) : lane.within(start, Integer.getInteger("pkc.order.lane"));
        for (RouteOrderLabel end : lane.search.ends) {
            System.out.println(String.format(Locale.ROOT, "ORDER %d%s |%s", end.tick, lane.search.ticks(end), lane.search.order(end)));
        }
        System.out.println(lane.search.setsTold());
        if (lane.known != null && lane.search.known != null) {
            System.out.println(lane.search.compared(lane.known));
        }
        System.out.println(String.format(Locale.ROOT, "LANE best %d in %.1f s, %d orders, made %d tried %d cut %d landed %d kept %d solves %d rounds %d tuned %d, not modelled %s", best == null ? 0 : best.keys.length, (System.nanoTime() - t0) / 1.0e9,
                lane.search.ends.size(), lane.search.made, lane.search.tried, lane.search.cut, lane.search.landed, lane.search.kept, lane.search.solves(), lane.search.rounds(), lane.search.tuned, lane.search.skipped));
    }

    static double[][] places(FastWorld world, FastWorld[] timeline, FastPlayer start, PlanSearch.Given real) {
        FastPlayer[] states = play(world, timeline, start, real.keys, real.yaws);
        double[][] out = new double[states.length][];
        for (int t = 0; t < states.length; t++) {
            out[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
        }
        return out;
    }

    private static void alike(RouteChainMap map, RouteGoal goal, FastPlayer start, RouteOrderLane lane, double[][] other) {
        de.legoshi.parkourcalc.core.sim.AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = java.util.Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
        lane.config.target = Math.max(other.length, lane.known.length) + 4;
        RouteOrder search = new RouteOrder(map, region, lane.config);
        RouteOrderLabel first = search.trace(lane.known).settled();
        RouteOrderLabel second = search.trace(other).settled();
        List<RouteOrderLabel> a = first.chain();
        List<RouteOrderLabel> b = second.chain();
        System.out.println("ALIKE" + search.ticks(first));
        System.out.println("ALIKE" + search.ticks(second));
        for (int part = 0; part < 3; part++) {
            RouteOrderLabel at = b.get(0).before;
            for (int i = 0; i < b.size(); i++) {
                RouteOrderLabel to = b.get(i);
                RouteOrderLabel next = new RouteOrderLabel(at, to.surface, to.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
                next.turns = part == 1 ? to.turns : a.get(i).turns;
                next.jumps = part == 2 ? to.jumps : a.get(i).jumps;
                next.node = to.node;
                next.left = to.left;
                at = next;
            }
            RouteOrderFlight flight = new RouteOrderFlight(search.scene, lane.config.target);
            RouteOrderLabel end = flight.whole(at, rects);
            System.out.println("CROSS " + part + " miss " + Math.sqrt(end.miss) + " " + flight.broken() + (part == 0 ? flight.prices() + flight.against(other) : ""));
        }
        for (int i = 0; i < b.size(); i++) {
            for (RouteOrderLabel.Turn t : b.get(i).turns) {
                String mine = "";
                boolean same = false;
                for (RouteOrderLabel.Turn u : a.get(i).turns) {
                    if (u.tick == t.tick && Arrays.equals(u.block, t.block) && u.side / 4 == t.side / 4) {
                        same |= u.side == t.side;
                        mine += u.side + " ";
                    }
                }
                if (!same) {
                    System.out.println(String.format(Locale.ROOT, "SIDE hop %d leaves %d tick %d %s side %d instead of %s", i, b.get(i).leaves(), b.get(i).leaves() + t.tick, Arrays.toString(t.block), t.side, mine.isEmpty() ? "none" : mine));
                }
            }
        }
    }

    private static void write(PlanSearch.Given way) {
        String out = System.getProperty("pkc.order.out", "");
        List<String> rows = new ArrayList<String>();
        for (int t = 0; t < way.keys.length; t++) {
            rows.add(way.keys[t] + " " + way.yaws[t]);
        }
        try {
            Files.write(Paths.get(out + "-" + rows.size() + "-orders.txt"), rows, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.out.println("not written " + e);
        }
    }

    private static void orders(RouteChainMap map, RouteGoal goal, FastWorld world, FastWorld[] timeline, FastPlayer start) throws IOException {
        long t0 = System.nanoTime();
        RouteOrder.Config config = new RouteOrder.Config();
        config.target = Integer.getInteger("pkc.order.target");
        config.runs = Integer.getInteger("pkc.order.runs", config.runs);
        config.width = Integer.getInteger("pkc.order.width", config.width);
        config.most = Integer.getInteger("pkc.order.most", config.most);
        config.hops = Integer.getInteger("pkc.order.hops", config.hops);
        config.threads = Integer.getInteger("pkc.order.threads", 4);
        long until = t0 + Integer.getInteger("pkc.order.seconds", 100) * 1_000_000_000L;
        config.note = text -> System.out.println("  " + text);
        config.stopped = () -> System.nanoTime() > until;
        RouteOrder search = new RouteOrder(map, goal.region(), config);
        search.from = map.map.origin;
        search.search();
        System.out.println(String.format(Locale.ROOT, "ORDERS %d in %.1f s, made %d cut %d landed %d kept %d solves %d, not modelled %s", search.ends.size(), (System.nanoTime() - t0) / 1.0e9,
                search.made, search.cut, search.landed, search.kept, search.solves(), search.skipped));
        int walks = Integer.getInteger("pkc.order.walks", 0);
        Set<String> seen = new HashSet<String>();
        for (RouteOrderLabel end : search.ends) {
            if (seen.size() < 20 && seen.add(search.order(end))) {
                System.out.println(String.format(Locale.ROOT, "ORDER %d miss %.4f%s%n     %s", end.tick, Math.sqrt(Math.max(0.0, end.miss)), search.ticks(end), search.order(end)));
                if (seen.size() <= walks) {
                    long t1 = System.nanoTime();
                    RouteOrderWalk walk = new RouteOrderWalk(t -> timeline == null ? world : timeline[Math.min(t, timeline.length - 1)],
                            t -> timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(t, timeline.length - 1), timeline.length), goal, search.scene, end, config.threads, 4.0, () -> false);
                    PlanSearch.Given found = walk.run(start);
                    if (found != null) {
                        write(found);
                    }
                    System.out.println(String.format(Locale.ROOT, "WALKED %d for %d in %.1f s:%s", found == null ? 0 : found.keys.length, end.tick, (System.nanoTime() - t1) / 1.0e9, walk.note()));
                }
                if (seen.size() == 1) {
                    for (RouteOrderLabel at : end.chain()) {
                        System.out.println(String.format(Locale.ROOT, "   %4d %s at %.2f %.2f moved %.3f", at.tick, map.name(at.node), end.x[at.tick], end.z[at.tick], Math.hypot(end.x[at.tick] - end.x[at.tick - 1], end.z[at.tick] - end.z[at.tick - 1])));
                    }
                }
            }
        }
    }

    private static boolean ladder(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    private static int keys(String names) {
        int out = 0;
        for (String name : names.split("\\+")) {
            out |= name.equals("W") ? FastMovement.W : name.equals("A") ? FastMovement.A : name.equals("S") ? FastMovement.S : name.equals("D") ? FastMovement.D
                    : name.equals("SPRINT") ? FastMovement.SPRINT : name.equals("SNEAK") ? FastMovement.SNEAK : name.equals("JUMP") ? FastMovement.JUMP : 0;
        }
        return out;
    }

    static double[] there(RouteChainMap map) {
        double[] out = new double[map.nodes.size()];
        Arrays.fill(out, Double.POSITIVE_INFINITY);
        java.util.PriorityQueue<double[]> queue = new java.util.PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        out[map.start.id] = 0.0;
        queue.add(new double[]{0.0, map.start.id});
        while (!queue.isEmpty()) {
            double[] top = queue.poll();
            for (RouteChainMap.Hop h : map.nodes.get((int) top[1]).hops.values()) {
                if (top[0] + h.ticks < out[h.to.id]) {
                    out[h.to.id] = top[0] + h.ticks;
                    queue.add(new double[]{out[h.to.id], h.to.id});
                }
            }
        }
        return out;
    }

    static FastPlayer[] play(FastWorld world, FastWorld[] timeline, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer p = start.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < keys.length; i++) {
            movement.world(timeline == null ? world : timeline[Math.min(i, timeline.length - 1)]);
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    static PlanSearch.Given read(String file) throws IOException {
        List<String> text = Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8);
        int[] keys = new int[text.size()];
        float[] yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            int gap = text.get(i).indexOf(' ');
            String held = text.get(i).substring(0, gap);
            keys[i] = Character.isDigit(held.charAt(0)) ? Integer.parseInt(held) : keys(held);
            yaws[i] = Float.parseFloat(text.get(i).substring(gap + 1));
        }
        return new PlanSearch.Given(keys, yaws);
    }

    private static void route(RouteChainMap map, FastWorld world, FastWorld[] timeline, FastPlayer start, String file) throws IOException {
        PlanSearch.Given real = read(file);
        int[] keys = real.keys;
        float[] yaws = real.yaws;
        FastPlayer[] states = play(world, timeline, start, keys, yaws);
        StringBuilder out = new StringBuilder("ROUTE " + file + " " + keys.length);
        RouteChainMap.Node before = map.start;
        int last = 0;
        int leave = 0;
        for (int t = 1; t <= keys.length; t++) {
            FastPlayer p = states[t];
            leave = states[t - 1].onGround && !p.onGround ? t - 1 : leave;
            boolean lands = p.onGround && !states[t - 1].onGround || p.motionY > 0.1 && states[t - 1].motionY < -0.1 && !ladder(p);
            boolean ladder = ladder(p) && !ladder(states[t - 1]);
            if (lands) {
                RouteChainMap.Node at = map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
                RouteChainMap.Hop hop = at == null ? null : before.hops.get(at);
                double left = at == null ? Double.NaN : at.left;
                out.append(String.format(Locale.ROOT, "%n %4d +%2d (run %d) %s #%d at %.2f %.2f v %.3f %.3f = %.3f hop %s left %.0f sum %.0f", t, t - last, leave - last, at == null ? "?" : map.name(at), at == null ? -1 : at.part,
                        p.posX, p.posZ, p.motionX, p.motionZ, Math.hypot(p.motionX, p.motionZ), hop == null ? "-" : "" + hop.ticks, left, t + left));
                before = at == null ? before : at;
                last = t;
            } else if (ladder) {
                out.append(String.format(Locale.ROOT, "%n %4d      ladder at %.2f %.2f %.2f", t, p.posX, p.posY, p.posZ));
            }
        }
        System.out.println(out);
    }
}
