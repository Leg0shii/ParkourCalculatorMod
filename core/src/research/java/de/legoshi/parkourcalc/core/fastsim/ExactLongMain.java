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

    private static void arrivals(ExactLong one, ProofSearch.Goal goal) {
        double[] all = null;
        for (java.util.Map.Entry<Integer, double[]> e : one.ends.entrySet()) {
            if (all == null) all = e.getValue().clone();
            else ExactLongBox.join(all, e.getValue());
            say("ENDS by tick %d start %s", e.getKey(), told(all, goal));
        }
    }

    private static String told(double[] set, ProofSearch.Goal goal) {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f,%.4f", goal.y, Math.max(goal.minX, -ExactLongBox.support(set, -1, 0, 0, false) - 1.0e-4), Math.min(goal.maxX, ExactLongBox.support(set, 1, 0, 0, false) + 1.0e-4),
                Math.max(goal.minZ, -ExactLongBox.support(set, 0, -1, 0, false) - 1.0e-4), Math.min(goal.maxZ, ExactLongBox.support(set, 0, 1, 0, false) + 1.0e-4)));
        for (int i = 0; i < 16; i++) out.append(String.format(Locale.ROOT, ",%.5f", ExactLongBox.support(set, StrictMath.cos(i * Math.PI / 8), StrictMath.sin(i * Math.PI / 8), 0, true) + 2.0e-5));
        return out.toString();
    }

    private static double fastest(double[] top) {
        double most = top[5];
        for (int i = 6; i < top.length; i++) most = Math.max(most, top[i]);
        return top.length > 6 ? most / StrictMath.cos(Math.PI / 16) : most;
    }

    static boolean still(RouteBenchSuite.Problem p) {
        int whole = Integer.getInteger("pkc.gate.whole", 400);
        for (int i = 0; p.timeline != null && i <= Math.min(whole, p.timeline.length - 1); i++) if (p.timeline[i] != p.timeline[0]) return false;
        return true;
    }

    static double[] numbers(String name) {
        String text = System.getProperty(name);
        if (text == null) return null;
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(parts[i]);
        return out;
    }

    public static void main(String[] args) throws Exception {
        int horizon = Integer.parseInt(args[0]);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        double[] to = numbers("pkc.gate.goal");
        if (to != null) goal = new ProofSearch.Goal(to[1], to[2], to[3], to[4], to[0], ExactCase.GOAL_TOLERANCE);
        double[] top = numbers("pkc.gate.start");
        FastWorld[] timeline = top == null ? p.timeline : null;
        FastWorld base = top == null || p.timeline == null ? p.world : p.timeline[0];
        if (top != null) {
            if (!still(p)) throw new IllegalArgumentException("a block changes on the way, the part has no fixed time");
            ExactStart.top = new ExactStart(top[0], top[1], top[2], top[3], top[4], fastest(top));
            if (!ExactStart.top.plain(base)) throw new IllegalArgumentException("this block top can not be a start");
            ExactStart.top.stand(start);
        }
        ExactLong run = new ExactLong(timeline, base, start, goal, horizon, new ExactLong.Settings());
        run.say = System.out::println;
        Follow follow = new Follow(System.getProperty("pkc.proof.route") != null ? ProofMain.route(p, System.getProperty("pkc.proof.route")) : ProofMain.path(p, Math.max(p.target, 1)));
        run.watch = follow;
        int limit = Integer.getInteger("pkc.long.limit", horizon);
        if (Boolean.getBoolean("pkc.long.blind")) {
            walk(p, run, follow, horizon, ExactLong.NEVER, deadline);
            return;
        }
        long before = System.nanoTime();
        ExactCase known = new ExactCase(timeline, base, start, goal, limit, true);
        double map = (System.nanoTime() - before) / 1e9;
        ProofNode begin = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ExactStart.set(start));
        ExactBackField field = new ExactBackField(known);
        ProofNode begun = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ExactStart.set(start));
        boolean refused = field.dead(begun, limit);
        say("TABLE limit %d %s tops %d of %d map %.1f s table %.1f s", limit, refused ? "refuses the start" : "open", known.map.useful().length, known.map.size(), map, field.seconds);
        if (Boolean.getBoolean("pkc.long.deep")) {
            long since = System.nanoTime();
            int least = Math.max(1, known.least());
            for (; least <= limit; least++) {
                if (field.dead(begun, least)) continue;
                String way = field.way(begun, least);
                if (way.endsWith(" none")) {
                    say("DEEP %d is refused after %.1f s", least, (System.nanoTime() - since) / 1e9);
                    continue;
                }
                say("DEEP way in %d%s", least, way);
                break;
            }
            say("DEEP limit %d at least %d in %.1f s", limit, least, (System.nanoTime() - since) / 1e9);
            return;
        }
        if (refused && Boolean.getBoolean("pkc.long.quick")) return;
        int bound = 0;
        int number = 0;
        for (String text : System.getProperty("pkc.long.rounds", "2:0:").split("/")) {
            ExactLong.Settings settings = new ExactLong.Settings(text);
            ExactLong one = new ExactLong(timeline, base, start, goal, horizon, settings);
            one.known = known;
            one.field = new ExactLongAhead(known, field);
            one.limit = limit;
            one.facts.addAll(ProofMap.FACTS);
            if (Boolean.getBoolean("pkc.long.ends")) one.ends = new java.util.TreeMap<Integer, double[]>();
            if (top != null && top.length > 6) one.ways = java.util.Arrays.copyOfRange(top, 5, 21);
            if (top != null) one.area = new double[] {top[1], top[2], top[3], top[4], ExactStart.speed(start) + 1.0e-6};
            one.through = true;
            one.say = Boolean.getBoolean("pkc.long.told") ? System.out::println : null;
            Follow beside = new Follow(follow.path);
            one.watch = beside;
            long from = System.nanoTime();
            String book = System.getProperty("pkc.long.book");
            if (book != null) {
                one.lines = new ExactLongLines();
                for (String part : book.split(",")) if (new java.io.File(part).exists()) one.lines.load(part);
                say("BOOK %s", one.lines.told());
            }
            int lessons = Integer.getInteger("pkc.long.lessons", 0);
            if (lessons > 0) {
                if (one.lines == null) one.lines = new ExactLongLines();
                one.through = false;
                long end = from + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9);
                for (int i = 0; i < lessons; i++) {
                    Follow near = new Follow(follow.path);
                    one.watch = near;
                    one.run(limit, end);
                    if (one.stopped) break;
                    List<ExactLong.Place> ends = near.landings();
                    if (one.finish != null) ends.add(0, one.finish);
                    long asked = System.nanoTime();
                    int made = one.lines.learn(one, ends, Integer.getInteger("pkc.long.tries", 60));
                    say("LESSON %d goal %d places %d shut %d learned %d in %.1f s, %s, lost %d", i, one.goalTick, one.places.size(), one.shut(), made, (System.nanoTime() - asked) / 1e9, one.lines.told(), near.lost());
                    if (made == 0) break;
                    one.clear();
                }
                String made = System.getProperty("pkc.long.write");
                if (made != null) one.lines.save(made);
                one.clear();
                one.watch = beside;
                one.through = true;
            }
            long until = from + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9);
            int step = Integer.getInteger("pkc.long.step", 0);
            one.through = step == 0;
            int now = step > 0 ? Math.min(limit, Integer.getInteger("pkc.long.first", limit)) : limit;
            boolean whole;
            while (true) {
                long own = System.nanoTime();
                one.limit = now;
                one.run(now, until);
                whole = one.firstWet == ExactLong.NEVER && one.firstLeft == ExactLong.NEVER;
                int found = one.goalTick >= 0 ? one.goalTick : one.stopped ? one.front : now + 1;
                if (whole) bound = Math.max(bound, found);
                say("ROUND %d of %s limit %d at least %d %s places %d in %.1f s lost %d%s", ++number, text, now, found, one.goalTick >= 0 ? "goal met" : one.stopped ? "stopped at tick " + one.tick + "," : "nothing left", one.places.size(), (System.nanoTime() - own) / 1e9, beside.lost(),
                        whole ? "" : " NO BOUND, a way was not followed from tick " + Math.min(one.firstWet, one.firstLeft));
                if (!one.facts.isEmpty()) say("BARRED %d times, odd %d", one.bars, one.odd);
                if (one.ends != null && !one.stopped && whole) arrivals(one, goal);
                if (one.goalTick >= 0 || one.stopped || !whole || now >= limit) break;
                now = Math.min(limit, now + step);
                beside = new Follow(follow.path);
                one.watch = beside;
                one.clear();
            }
            if (one.goalTick < 0 || one.stopped || !whole) {
                run = one;
                follow = beside;
                break;
            }
            ExactLongCheck check = new ExactLongCheck(one, known, settings.threads, System.nanoTime() + Long.getLong("pkc.long.checkSeconds", 60) * 1_000_000_000L, Integer.getInteger("pkc.long.check", 4000), true);
            field = new ExactBackField(known, check);
            say("CHECK %s", check.told());
            run = one;
            follow = beside;
        }
        ProofNode first = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ExactStart.set(start));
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
        if (ExactLongHop.TELL) for (int i = 0; i <= whole; i++) System.out.println("ROW " + i + " " + follow.path.get(i).describe());
        tell(p, run, follow, horizon);
        say("BOUND %s limit %d at least %d, blocks not copied: %s", p.label, limit, bound, known.unseen());
    }

    private static void walk(RouteBenchSuite.Problem p, ExactLong run, Follow follow, int horizon, int limit, long deadline) throws Exception {
        run.limit = limit;
        run.run(horizon, deadline);
        boolean dry = !run.stopped && run.goalTick < 0 && run.open == 0;
        if (run.firstWet < ExactLong.NEVER || run.firstLeft < ExactLong.NEVER) say("NO BOUND, a way was not followed from tick %d", Math.min(run.firstWet, run.firstLeft));
        say("BOUND %s limit %d %s at least %d", p.label, run.limit, dry ? "nothing left" : run.goalTick >= 0 ? "goal met" : "not finished", dry ? run.limit + 1 : run.goalTick >= 0 ? run.goalTick : run.tick + 1);
        tell(p, run, follow, horizon);
    }

    private static void tell(RouteBenchSuite.Problem p, ExactLong run, Follow follow, int horizon) {
        int reached = run.goalTick < 0 ? 0 : run.backward();
        say("RESULT %s horizon %d first goal %d stopped %s at %d places %d blocks %d wet %d first %d left at %d back %d", p.label, horizon, run.goalTick,
                run.stopped, run.tick, run.places.size(), run.blocks(), run.wet, run.firstWet, run.firstLeft, reached);
        if (run.finish != null) {
            java.util.ArrayDeque<ExactLong.Place> chain = new java.util.ArrayDeque<ExactLong.Place>();
            for (ExactLong.Place at = run.finish; at != null && chain.size() < 1000; at = at.came) chain.addFirst(at);
            int q = ExactLongBox.QUARTER;
            int v = ExactLongBox.SPEED;
            for (ExactLong.Place at : chain) {
                double[] s = at.early != null ? at.early : at.set;
                say("STEP %d s" + at.key.scale + " y %.4f..%.4f vy %.4f %s x %.3f..%.3f z %.3f..%.3f vx %.3f..%.3f vz %.3f..%.3f", at.since, at.low, at.high, at.vy, at.key.ground ? "g" : run.climbs(at) ? "l" : "-", -s[2 * q], s[0], -s[3 * q], s[q],
                        -s[v + 2 * q], s[v], -s[v + 3 * q], s[v + q]);
            }
        }
        census(run);
        follow.print();
        for (String at : System.getProperty("pkc.long.show", "").split("/")) {
            if (at.isEmpty()) continue;
            String[] part = at.split(",");
            int from = Integer.parseInt(part[0]);
            double low = Double.parseDouble(part[1]);
            double high = Double.parseDouble(part[2]);
            for (ExactLong.Place place : run.places.values()) {
                if (place.early == null || place.since != from || place.high < low || place.low > high) continue;
                double[] s = place.early;
                int q = ExactLongBox.QUARTER;
                int v = ExactLongBox.SPEED;
                say("SHOW %d y %.4f..%.4f vy %.4f %s x %.3f..%.3f z %.3f..%.3f vx %.3f..%.3f vz %.3f..%.3f", place.since, place.low, place.high, place.vy, place.key.ground ? "g" : "-", -s[2 * q], s[0], -s[3 * q], s[q], -s[v + 2 * q], s[v], -s[v + 3 * q], s[v + q]);
            }
        }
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

        int lost() {
            int lost = 0;
            for (int i = 0; i < path.size(); i++) if (earliest[i] > i) lost++;
            return lost;
        }

        List<ExactLong.Place> landings() {
            List<ExactLong.Place> out = new ArrayList<ExactLong.Place>();
            for (int i = 1; i < path.size(); i++) {
                if (!path.get(i).onGround || path.get(i - 1).onGround) continue;
                for (ExactLong.Place at : holds.get(i)) {
                    if (at.since != earliest[i]) continue;
                    out.add(at);
                    break;
                }
            }
            return out;
        }

        private void hops() {
            List<int[]> found = new ArrayList<int[]>();
            int before = 0;
            for (int i = 1; i < path.size(); i++) {
                boolean lands = path.get(i).onGround && !path.get(i - 1).onGround;
                if (!lands && i + 1 < path.size() || earliest[i] == ExactLong.NEVER) continue;
                found.add(new int[] {before, i, i - earliest[i] - (before - earliest[before])});
                before = i;
            }
            found.sort((a, b) -> b[2] - a[2]);
            for (int[] hop : found.subList(0, Math.min(10, found.size()))) {
                FastPlayer a = path.get(hop[0]);
                FastPlayer b = path.get(hop[1]);
                say("HOP ticks %d to %d, %d more than needed so far, from %.2f %.2f %.2f to %.2f %.2f %.2f", hop[0], hop[1], hop[2], a.posX, a.posY, a.posZ, b.posX, b.posY, b.posZ);
            }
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
            hops();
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
