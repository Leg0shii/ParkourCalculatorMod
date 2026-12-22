package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactLongMain {

    private ExactLongMain() {
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }

    public static void main(String[] args) throws Exception {
        int horizon = Integer.parseInt(args[0]);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        ExactLong run = new ExactLong(p.timeline, p.world, start, goal, horizon, new ExactLong.Settings());
        run.say = System.out::println;
        Follow follow = new Follow(System.getProperty("pkc.proof.route") != null ? ProofMain.route(p, System.getProperty("pkc.proof.route")) : ProofMain.path(p, Math.max(p.target, 1)));
        run.watch = follow;
        int limit = Integer.getInteger("pkc.long.limit", horizon);
        if (Boolean.getBoolean("pkc.long.blind")) {
            walk(p, run, follow, horizon, ExactLong.NEVER, deadline);
            return;
        }
        long before = System.nanoTime();
        ExactCase known = new ExactCase(p.timeline, p.world, start, goal, limit, true);
        double map = (System.nanoTime() - before) / 1e9;
        ProofNode begin = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ));
        int rounds = Integer.getInteger("pkc.long.hops", 0);
        for (int round = 0; round < rounds; round++) {
            long from = System.nanoTime();
            ExactLongAhead ahead = new ExactLongAhead(known, new ExactBackField(known));
            ExactLongHops hops = new ExactLongHops(run, known.map, ahead, limit);
            int pads = known.map.useful().length;
            hops.measure(run.settings.threads, System.nanoTime() + Long.getLong("pkc.long.hopSeconds", 60) * 1_000_000_000L);
            double walked = (System.nanoTime() - from) / 1e9;
            known.map.limit(limit, begin);
            say("HOPS round %d pads %d measured %d risky %d dropped %d strange %d closed %d turns %d walked %.1f s then pads %d in %.1f s places %d", round, pads, hops.measured.get(), hops.unknown.get(), hops.dropped.get(), hops.strange.get(), hops.closed, hops.turns, walked,
                    known.map.useful().length, (System.nanoTime() - from) / 1e9 - walked, run.places.size());
        }
        int patience = Integer.getInteger("pkc.long.check", 0);
        ExactLongCheck check = null;
        if (patience > 0) {
            ExactLong.Settings plain = new ExactLong.Settings();
            plain.root = 0.0;
            long end = System.nanoTime() + Long.getLong("pkc.long.checkSeconds", 60) * 1_000_000_000L;
            ExactLong wide = new ExactLong(p.timeline, p.world, start, goal, horizon, plain);
            boolean full = false;
            long firstSeconds = Long.getLong("pkc.long.first", 0);
            if (firstSeconds > 0) {
                wide.known = known;
                wide.field = new ExactLongAhead(known, new ExactBackField(known));
                wide.limit = limit;
                wide.through = true;
                wide.say = System.out::println;
                wide.run(limit, System.nanoTime() + firstSeconds * 1_000_000_000L);
                full = !wide.stopped && wide.firstWet == ExactLong.NEVER && wide.firstLeft == ExactLong.NEVER;
                say("FIRST goal %d places %d stopped %s wet %d left %d", wide.goalTick, wide.places.size(), wide.stopped, wide.firstWet, wide.firstLeft);
                end = System.nanoTime() + Long.getLong("pkc.long.checkSeconds", 60) * 1_000_000_000L;
            }
            check = new ExactLongCheck(wide, known, run.settings.threads, end, patience, full);
        }
        ExactBackField field = new ExactBackField(known, check);
        if (check != null) say("CHECK %s", check.told());
        ProofNode first = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ));
        say("FIELD limit %d pads %d options %d map %.1f s field %.1f s liquids %s start %s", limit, field.pads.length, field.options, map, field.seconds, known.liquids != null,
                field.dead(first, limit) ? "refused" : "open");
        StringBuilder left = new StringBuilder("LEFT rest/map/field");
        int whole = 0;
        while (whole < follow.path.size() && !goal(goal, follow.path.get(whole))) whole++;
        for (int i = 0; i <= whole; i += i == whole ? 1 : Math.min(8, whole - i)) {
            FastPlayer q = follow.path.get(i);
            ProofNode at = new ProofNode(i, q.posY, q.motionY, q.onGround, 0, 0, ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ));
            int k = 0;
            while (k < limit && !known.map.alive(at.set, q.posY, q.posY, q.motionY, q.onGround, k)) k++;
            left.append(String.format(Locale.ROOT, " %d/%d", whole - i, k));
            while (k < limit && field.dead(at, k)) k++;
            left.append("/").append(k);
            if (i % 24 == 0) System.out.println("WAY from tick " + i + " y " + q.posY + " in " + k + field.way(at, k));
        }
        System.out.println(left);
        if (Boolean.getBoolean("pkc.long.only")) return;
        deadline = Math.max(deadline, System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9));
        run.known = known;
        run.field = new ExactLongAhead(known, field);
        walk(p, run, follow, horizon, limit, deadline);
    }

    private static void walk(RouteBenchSuite.Problem p, ExactLong run, Follow follow, int horizon, int limit, long deadline) throws Exception {
        run.limit = limit;
        run.run(horizon, deadline);
        boolean dry = !run.stopped && run.goalTick < 0 && run.open == 0;
        if (run.firstWet < ExactLong.NEVER || run.firstLeft < ExactLong.NEVER) say("NO BOUND, a way was not followed from tick %d", Math.min(run.firstWet, run.firstLeft));
        say("BOUND %s limit %d %s at least %d", p.label, run.limit, dry ? "nothing left" : run.goalTick >= 0 ? "goal met" : "not finished", dry ? run.limit + 1 : run.goalTick >= 0 ? run.goalTick : run.tick + 1);
        int reached = run.goalTick < 0 ? 0 : run.backward();
        say("RESULT %s horizon %d first goal %d stopped %s at %d places %d blocks %d wet %d first %d left at %d back %d", p.label, horizon, run.goalTick,
                run.stopped, run.tick, run.places.size(), run.blocks(), run.wet, run.firstWet, run.firstLeft, reached);
        if (run.finish != null) {
            java.util.ArrayDeque<ExactLong.Place> chain = new java.util.ArrayDeque<ExactLong.Place>();
            for (ExactLong.Place at = run.finish; at != null && chain.size() < 1000; at = at.came) chain.addFirst(at);
            int q = ExactLongBox.QUARTER;
            int v = ExactLongBox.SPEED;
            for (ExactLong.Place at : chain) {
                double[] s = at.set;
                say("STEP %d y %.4f..%.4f vy %.4f %s x %.3f..%.3f z %.3f..%.3f vx %.3f..%.3f vz %.3f..%.3f", at.since, at.low, at.high, at.vy, at.key.ground ? "g" : run.climbs(at) ? "l" : "-", -s[2 * q], s[0], -s[3 * q], s[q],
                        -s[v + 2 * q], s[v], -s[v + 3 * q], s[v + q]);
            }
        }
        census(run);
        follow.print();
    }

    private static ProofTiles.Tile point(FastPlayer q) {
        return new ProofTiles.Tile(0, q.posX, q.posX, q.posZ, q.posZ);
    }

    private static boolean goal(ProofSearch.Goal goal, FastPlayer q) {
        return q.onGround && Math.abs(q.posY - goal.y) < 1.0e-6 && q.posX >= goal.minX && q.posX <= goal.maxX && q.posZ >= goal.minZ && q.posZ <= goal.maxZ;
    }

    static final class Follow implements ExactLong.Watch {
        final List<FastPlayer> path;
        final int[] earliest;
        final List<List<ExactLong.Place>> holds = new ArrayList<List<ExactLong.Place>>();
        private final java.util.Map<Long, List<Integer>> bySpeed = new java.util.HashMap<Long, List<Integer>>();

        Follow(List<FastPlayer> path) {
            this.path = path;
            earliest = new int[path.size()];
            for (int i = 0; i < path.size(); i++) {
                earliest[i] = ExactLong.NEVER;
                holds.add(new ArrayList<ExactLong.Place>());
                long vy = Double.doubleToLongBits(path.get(i).motionY + 0.0);
                List<Integer> list = bySpeed.get(vy);
                if (list == null) bySpeed.put(vy, list = new ArrayList<Integer>());
                list.add(i);
            }
        }

        @Override
        public void layer(int tick, List<ExactLong.Place> entries) {
            for (ExactLong.Place h : entries) {
                List<Integer> list = bySpeed.get(h.key.vy);
                if (list == null) continue;
                for (int i : list) {
                    FastPlayer q = path.get(i);
                    if (h.key.ground != q.onGround || q.posY < h.low || q.posY > h.high || (h.gait & ~ProofNode.gait(q)) != 0) continue;
                    if (!ExactLongBox.contains(h.set, q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-7)) continue;
                    earliest[i] = Math.min(earliest[i], tick);
                    holds.get(i).add(h);
                }
            }
            if (tick < path.size() && earliest[tick] > tick) say("LOST at %d %s", tick, path.get(tick).describe());
        }

        void print() {
            StringBuilder out = new StringBuilder("ALONG tick/earliest/need");
            int lost = 0;
            for (int i = 0; i < path.size(); i++) {
                if (earliest[i] > i) lost++;
                boolean lands = i > 0 && path.get(i).onGround != path.get(i - 1).onGround;
                if (i % 10 != 0 && !lands && i + 1 < path.size()) continue;
                int need = ExactLong.NEVER;
                for (ExactLong.Place h : holds.get(i)) need = Math.min(need, h.need);
                out.append(String.format(Locale.ROOT, " %d/%d/%d%s", i, earliest[i] == ExactLong.NEVER ? -1 : earliest[i], need == ExactLong.NEVER ? -1 : need, path.get(i).onGround ? "g" : ""));
            }
            System.out.println(out);
            say("ROUTE ticks %d lost %d", path.size() - 1, lost);
        }
    }

    private static void census(ExactLong run) {
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<String, Integer>();
        java.util.Set<String> levels = new java.util.HashSet<String>();
        java.util.Set<String> cells = new java.util.HashSet<String>();
        java.util.Set<Long> speeds = new java.util.HashSet<Long>();
        int reached = 0;
        for (ExactLong.Place place : run.places.values()) {
            if (place.set == null) continue;
            ExactLong.Key k = place.key;
            reached++;
            levels.add(k.y + " " + k.vy + " " + k.ground);
            speeds.add(k.vy);
            cells.add(k.block + " " + k.cell);
            kinds.merge(k.ground ? "ground" : "air " + k.scale, 1, Integer::sum);
        }
        java.util.Map<String, Integer> chains = new java.util.HashMap<String, Integer>();
        java.util.Map<Double, java.util.Set<Long>> exact = new java.util.TreeMap<Double, java.util.Set<Long>>();
        for (ExactLong.Place place : run.places.values()) {
            if (place.set == null) continue;
            chains.merge(String.format(Locale.ROOT, "%.4f%s%s", place.vy, place.key.scale == 0 ? "" : place.key.scale == 1 ? "r" : "b", place.key.ground ? "g" : ""), 1, Integer::sum);
            if (place.key.scale != 0) continue;
            java.util.Set<Long> set = exact.get(place.vy);
            if (set == null) exact.put(place.vy, set = new java.util.HashSet<Long>());
            set.add(place.key.y);
        }
        List<java.util.Map.Entry<String, Integer>> list = new ArrayList<java.util.Map.Entry<String, Integer>>(chains.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        System.out.println("CHAINS " + list.subList(0, Math.min(40, list.size())));
        StringBuilder count = new StringBuilder("EXACT heights per speed");
        for (java.util.Map.Entry<Double, java.util.Set<Long>> e : exact.entrySet()) count.append(String.format(Locale.ROOT, " %.4f:%d", e.getKey(), e.getValue().size()));
        System.out.println(count);
        java.util.Map<Integer, java.util.Set<String>> per = new java.util.HashMap<Integer, java.util.Set<String>>();
        java.util.Map<Integer, Integer> sum = new java.util.HashMap<Integer, Integer>();
        java.util.Map<Integer, Integer> floors = new java.util.TreeMap<Integer, Integer>();
        long opened = 0;
        for (ExactLong.Place place : run.places.values()) {
            if (place.set == null) continue;
            java.util.Set<String> set = per.get(place.key.cell);
            if (set == null) per.put(place.key.cell, set = new java.util.HashSet<String>());
            set.add(place.key.y + " " + place.key.scale + " " + place.vy + " " + place.key.ground);
            sum.merge(place.key.cell, 1, Integer::sum);
            floors.merge((int) Math.floor(place.low), 1, Integer::sum);
            opened += place.opened;
        }
        List<java.util.Map.Entry<Integer, Integer>> most = new ArrayList<java.util.Map.Entry<Integer, Integer>>(sum.entrySet());
        most.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder text = new StringBuilder("CELLS x z places heights");
        for (int i = 0; i < Math.min(12, most.size()); i++) {
            int cell = most.get(i).getKey();
            text.append(String.format(Locale.ROOT, " (%.0f %.0f %d %d)", (cell >> 16) * run.settings.grid, (cell & 0x7FFF) * run.settings.grid, most.get(i).getValue(), per.get(cell).size()));
        }
        System.out.println(text + " opened " + opened + " floors " + floors);
        say("CENSUS reached %d heights %d speeds %d cells %d kinds %s", reached, levels.size(), speeds.size(), cells.size(), kinds);
    }
}
