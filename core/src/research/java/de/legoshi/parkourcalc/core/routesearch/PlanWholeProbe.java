package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class PlanWholeProbe {

    public static int[] foundKeys;
    public static float[] foundYaws;

    private PlanWholeProbe() {
    }

    public static void explain(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, int[] keys, float[] yaws) {
        int n = keys.length;
        PlanMap dry = new PlanMap(world, origin, goal.region(), false);
        PlanForward walks = new PlanForward(dry, n + 4, () -> false);
        boolean swims = walks.seekGoal() < 0;
        PlanMap map = swims ? new PlanMap(world, origin, goal.region(), true) : dry;
        PlanForward forward = swims ? new PlanForward(map, n + 4, () -> false) : walks;
        System.out.println("first possible " + forward.seekGoal() + " route " + n);
        java.util.function.IntFunction<FastWorld> worlds = t -> timeline == null || timeline.length == 0 ? world : timeline[Math.min(t, timeline.length - 1)];
        FastPlayer[] states = new FastPlayer[n + 1];
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        states[0] = p.copy();
        for (int t = 0; t < n; t++) {
            p.yaw = yaws[t];
            movement.world(worlds.apply(t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        List<int[]> contacts = new ArrayList<int[]>();
        PlanLadder on = null;
        List<int[]> touched = new ArrayList<int[]>(PlanOrders.contacts(map, world, worlds, origin, keys, yaws));
        for (int t = 1; t < n; t++) {
            int wet = WindowScene.kicked(states[t]) ? map.ladderUnder(states[t]) : PlanMap.NONE;
            if (wet >= 0 && map.ladders[wet].wet()) {
                touched.add(new int[]{PlanOrders.ladder(wet), t});
            }
        }
        touched.sort((x, y) -> Integer.compare(x[1], y[1]));
        for (int[] c : touched) {
            PlanLadder next = c[0] >= 0 ? null : map.ladders[PlanOrders.ladderOf(c[0])];
            if (on == null || next == null || !on.sameColumn(next) && !(on.wet() && on.pool == next.pool)) {
                contacts.add(c);
            }
            on = next;
        }
        if (!contacts.isEmpty() && contacts.get(0)[0] < 0 && contacts.get(0)[1] <= 1) {
            contacts.remove(0);
        }
        if (Integer.getInteger("pkc.whole.order", 0) > 0) {
            shorten(world, worlds, origin, goal, map, forward, PlanOrders.order(contacts), n);
            return;
        }
        StringBuilder text = new StringBuilder("contacts");
        for (int[] c : contacts) {
            text.append(c[0] < 0 ? " ladder" + PlanOrders.ladderOf(c[0]) : " s" + c[0]).append("@").append(c[1]);
        }
        System.out.println(text);
        List<Integer> order = PlanOrders.order(contacts);
        FastPlayer low = origin.copy();
        FastPlayer high = origin.copy();
        AABB r = goal.region();
        for (FastPlayer s : states) {
            low.posX = Math.min(low.posX, s.posX);
            low.posY = Math.min(low.posY, s.posY);
            low.posZ = Math.min(low.posZ, s.posZ);
            high.posX = Math.max(high.posX, s.posX);
            high.posY = Math.max(high.posY, s.posY);
            high.posZ = Math.max(high.posZ, s.posZ);
        }
        WindowScene scene = new WindowScene(worlds::apply, new FastPlayer[]{low, high});
        WindowRows.Target target = new WindowRows.Target(PlanWhole.rect(goal, origin));
        PlanWholeMap whole = new PlanWholeMap(map, forward, () -> false);
        List<List<PlanDraft>> pieces = new ArrayList<List<PlanDraft>>();
        List<PlanMap> maps = new ArrayList<PlanMap>();
        int from = 0;
        int depth = 0;
        PlanMap at = map;
        for (int c = 0; c <= contacts.size(); c++) {
            boolean end = c == contacts.size();
            if (!end && contacts.get(c)[0] >= 0) {
                continue;
            }
            int to = end ? n : contacts.get(c)[1];
            PlanTree tree = whole.tree(at, n - from, new PlanOrders.Guide(order, depth), new java.util.HashSet<List<Object>>(), 100000, 40_000_000L);
            List<PlanDraft> same = new ArrayList<PlanDraft>();
            double nearest = 1.0e9;
            for (PlanDraft d : end ? tree.plans : tree.grabs) {
                if (d.ticks != to - from) {
                    continue;
                }
                d.place(at);
                double off = 0.0;
                for (int t = 0; t <= d.ticks; t++) {
                    off = Math.max(off, Math.abs(d.trail[t][2] - states[from + t].posY));
                }
                if (off < nearest && Boolean.getBoolean("pkc.whole.trails")) {
                    StringBuilder heights = new StringBuilder("   trail ladder ").append(d.grab == null ? -1 : d.grab.ladder).append(String.format(Locale.ROOT, " off %.4f |", off));
                    for (int t = 0; t <= d.ticks; t++) {
                        heights.append(String.format(Locale.ROOT, " %.4f/%.4f", d.trail[t][2], states[from + t].posY));
                    }
                    System.out.println(heights);
                }
                nearest = Math.min(nearest, off);
                if (off < 2.0e-3) {
                    same.add(d);
                }
            }
            System.out.println(String.format(Locale.ROOT, "piece %d..%d: %d plans %d grabs listed%s, %d fit, nearest %.4f", from, to, tree.plans.size(), tree.grabs.size(), tree.cut ? " (cut)" : "", same.size(), nearest));
            pieces.add(same);
            maps.add(at);
            depth = c + 1;
            if (!end) {
                int ladder = PlanOrders.ladderOf(contacts.get(c)[0]);
                at = whole.along(ladder, states[to].posY);
                from = to;
                System.out.println("   touch " + states[to].describe());
            }
        }
        final Movement189 replay = new Movement189(world);
        final WaveSearch.Goal reach = WaveRoute.reach(goal);
        final int[] landed = {0};
        final PlanWholeSolver[] own = new PlanWholeSolver[1];
        PlanWholeSolver solver = new PlanWholeSolver(scene, target, origin, (k, y) -> {
            FastPlayer q = origin.copy();
            boolean apart = false;
            for (int i = 0; i < k.length; i++) {
                q.yaw = y[i];
                replay.world(worlds.apply(i));
                replay.tick(q, k[i]);
                FastPlayer m = own[0].at(i + 1);
                if (!apart && !own[0].touchAt(i + 1) && Math.abs(m.posX - q.posX) + Math.abs(m.posY - q.posY) + Math.abs(m.posZ - q.posZ) > 1.0e-6) {
                    apart = true;
                    System.out.println("APART " + (i + 1) + " real " + q.describe().substring(0, 150) + " model " + m.describe().substring(0, 150));
                }
                if (reach.reached(q)) {
                    landed[0] = i + 1;
                    return true;
                }
            }
            return false;
        });
        own[0] = solver;
        solver.stops = Boolean.getBoolean("pkc.whole.walls");
        PlanSolver single = new PlanSolver(scene, origin, target, null, () -> false);
        if (Boolean.getBoolean("pkc.whole.trace")) {
            for (int t = 0; t <= n; t++) {
                System.out.println("known " + t + String.format(Locale.ROOT, " %.4f %.4f %.4f", states[t].posX, states[t].posY, states[t].posZ) + (states[t].onGround ? " g" : ""));
            }
        }
        double[] known = new double[n];
        for (int t = 0; t < n; t++) {
            int side = ((keys[t] & FastMovement.A) != 0 ? 1 : 0) - ((keys[t] & FastMovement.D) != 0 ? 1 : 0);
            int ahead = ((keys[t] & FastMovement.W) != 0 ? 1 : 0) - ((keys[t] & FastMovement.S) != 0 ? 1 : 0);
            known[t] = yaws[t] + Math.toDegrees(Math.atan2(-side, side == 0 && ahead == 0 ? 1 : ahead));
        }
        solver.known = Boolean.getBoolean("pkc.whole.known") ? known : null;
        combine(pieces, maps, new ArrayList<PlanCandidate>(), scene, single, solver, landed, new int[]{Integer.getInteger("pkc.whole.tries", 24)}, 0);
    }

    private static void shorten(FastWorld world, java.util.function.IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, PlanMap map, PlanForward forward, List<Integer> order, int n) {
        FastPlayer low = origin.copy();
        FastPlayer high = origin.copy();
        AABB r = goal.region();
        low.posX = Math.min(low.posX, r.min.x);
        low.posY = Math.min(low.posY, r.min.y);
        low.posZ = Math.min(low.posZ, r.min.z);
        high.posX = Math.max(high.posX, r.max.x);
        high.posY = Math.max(high.posY, r.max.y);
        high.posZ = Math.max(high.posZ, r.max.z);
        WindowScene scene = new WindowScene(worlds::apply, new FastPlayer[]{low, high});
        Movement189 replay = new Movement189(world);
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        PlanWholeSolver solver = new PlanWholeSolver(scene, new WindowRows.Target(PlanWhole.rect(goal, origin)), origin, (k, y) -> {
            FastPlayer q = origin.copy();
            for (int i = 0; i < k.length; i++) {
                q.yaw = y[i];
                replay.world(worlds.apply(i));
                replay.tick(q, k[i]);
                if (reach.reached(q)) {
                    foundKeys = java.util.Arrays.copyOf(k, i + 1);
                    foundYaws = java.util.Arrays.copyOf(y, i + 1);
                    return true;
                }
            }
            return false;
        });
        PlanWholeMap whole = new PlanWholeMap(map, forward, () -> false);
        int first = 0;
        while (order.get(first) >= 0) {
            first++;
        }
        long began = System.nanoTime();
        int from = Integer.getInteger("pkc.whole.order", 0);
        long listed = 0L;
        PlanWholeTrunks trunks = new PlanWholeTrunks(solver, 1.0e-3, () -> false);
        whole.trunks = trunks;
        whole.whole = d -> {
            WindowPlan plan = PlanCandidate.plan(d, map, scene);
            return plan == null ? null : new PlanCandidate(plan, d, map);
        };
        java.util.Map<Object, Double> alone = new java.util.HashMap<Object, Double>();
        for (int ticks = from; ticks <= n; ticks++) {
            long start = System.nanoTime();
            PlanTree tree = whole.tree(map, ticks, new PlanOrders.Guide(order, 0), new java.util.HashSet<List<Object>>(), 200000, 400_000_000L);
            listed += System.nanoTime() - start;
            int fits = 0;
            int ways = 0;
            int open = 0;
            boolean lands = false;
            List<Object[]> found = new ArrayList<Object[]>();
            java.util.Map<Object, PlanMap> maps = new java.util.HashMap<Object, PlanMap>();
            java.util.Map<Object, List<PlanCandidate>> rests = new java.util.HashMap<Object, List<PlanCandidate>>();
            for (PlanDraft d : tree.grabs) {
                Object key = java.util.Arrays.<Object>asList(d.grab.ladder, d.trail[d.ticks][2], ticks - d.ticks);
                Object place = java.util.Arrays.<Object>asList(d.grab.ladder, d.trail[d.ticks][2]);
                PlanMap at = maps.computeIfAbsent(place, k -> whole.along(d.grab.ladder, d.trail[d.ticks][2]));
                int depth = first + 1;
                List<PlanCandidate> rest = rests.get(key);
                if (rest == null) {
                    rest = new ArrayList<PlanCandidate>();
                    PlanTree later = whole.tree(at, ticks - d.ticks, new PlanOrders.Guide(order, depth), new java.util.HashSet<List<Object>>(), 20000, 2_000_000L);
                    for (PlanDraft l : later.plans) {
                        WindowPlan plan = PlanCandidate.plan(l, at, scene);
                        if (plan != null) {
                            rest.add(new PlanCandidate(plan, l, at));
                        }
                    }
                    rests.put(key, rest);
                }
                if (rest.isEmpty()) {
                    continue;
                }
                WindowPlan plan = PlanCandidate.plan(d, map, scene);
                if (plan == null) {
                    continue;
                }
                PlanCandidate head = new PlanCandidate(plan, d, map);
                if (trunks.refuses(head)) {
                    continue;
                }
                Double miss = alone.computeIfAbsent(PlanDeadEnds.whole(d.path), k -> solver.begin(Collections.singletonList(head)) ? solver.relax(1.0e-3) : 1.0);
                if (miss > 1.0e-3) {
                    continue;
                }
                fits++;
                for (PlanCandidate l : rest) {
                    ways++;
                    List<PlanCandidate> way = java.util.Arrays.asList(head, l);
                    double both = solver.begin(way) ? solver.relax(1.0e-3) : 1.0;
                    if (both < 1.0e-3) {
                        open++;
                        found.add(new Object[]{both, way});
                    }
                }
            }
            long relaxed = System.nanoTime();
            found.sort(java.util.Comparator.comparingDouble(o -> (Double) o[0]));
            int tries = 0;
            for (Object[] o : found) {
                if (tries++ > 40 || lands) {
                    break;
                }
                @SuppressWarnings("unchecked") List<PlanCandidate> way = (List<PlanCandidate>) o[1];
                solver.begin(way);
                solver.relax();
                String shape = tries <= Integer.getInteger("pkc.whole.shapes", 0) ? solver.describe(false) : "";
                lands = solver.land(40);
                if (tries < 5 || lands) {
                    System.out.println(String.format(Locale.ROOT, "   %d miss %.2e worst %.2e%s | %s %s", ticks, (Double) o[0], solver.worst, lands ? " LANDS" : "", way.get(0).plan.text(), way.get(1).plan.text()));
                }
                if (!shape.isEmpty()) {
                    System.out.println(shape + "exact" + solver.trace() + "\n" + solver.describe(true));
                }
            }
            System.out.println(String.format(Locale.ROOT, "ORDER %d: %d touches, %d fit, %d ways, %d open, lands %b | %.2f s in all, land %.2f, list %.2f, alone %d, trunks %d shut %d", ticks, tree.grabs.size(), fits, ways, open, lands,
                    1.0e-9 * (System.nanoTime() - began), 1.0e-9 * (System.nanoTime() - relaxed), 1.0e-9 * listed, alone.size(), trunks.size(), trunks.shut()));
            if (lands || System.nanoTime() - began > 20_000_000_000L) {
                return;
            }
        }
    }

    private static void combine(List<List<PlanDraft>> pieces, List<PlanMap> maps, List<PlanCandidate> chosen, WindowScene scene, PlanSolver single, PlanWholeSolver solver, int[] landed, int[] left, int offset) {
        int at = chosen.size();
        if (at == pieces.size()) {
            if (left[0]-- <= 0) {
                return;
            }
            long before = System.nanoTime();
            double[] alone = new double[chosen.size()];
            for (int i = 0; i < alone.length; i++) {
                alone[i] = chosen.get(i).miss;
            }
            if (!solver.begin(chosen)) {
                System.out.println("no begin " + solver.failed);
            }
            double miss = solver.relax();
            String trace = solver.trace();
            if (Boolean.getBoolean("pkc.whole.trace")) {
                System.out.println(trace);
                left[0] = 0;
            }
            long relaxed = System.nanoTime();
            landed[0] = 0;
            boolean ok = solver.land(60);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < alone.length; i++) {
                text.append(" ").append(chosen.get(i).plan.text()).append(String.format(Locale.ROOT, " (alone %.4g start %.4g)", alone[i], chosen.get(i).miss));
                chosen.get(i).miss = alone[i];
            }
            if (!ok && solver.worst > 1.0e9) {
                System.out.println("FAILED " + solver.failed);
            }
            for (PlanCandidate c : chosen) {
                text.append(c.held == null ? "" : " [release " + c.held.release + " turn " + c.held.turn + " slack " + c.held.slack + "]");
            }
            System.out.println(String.format(Locale.ROOT, "whole miss %.6g in %d us %d nodes %b, exact %s worst %.3g in %d us |%s |%s", miss, (relaxed - before) / 1000L, solver.nodes, solver.proven, ok ? "LANDED " + landed[0] : "no", solver.worst,
                    (System.nanoTime() - relaxed) / 1000L, text, trace));
            return;
        }
        for (PlanDraft d : pieces.get(at)) {
            for (PlanCandidate c : new PlanWholePiece(d, maps.get(at), 0.0).candidates(scene)) {
                single.startAt(maps.get(at).origin, offset);
                single.screen(c);
                chosen.add(c);
                combine(pieces, maps, chosen, scene, single, solver, landed, left, offset + d.ticks);
                chosen.remove(chosen.size() - 1);
            }
        }
    }
}
