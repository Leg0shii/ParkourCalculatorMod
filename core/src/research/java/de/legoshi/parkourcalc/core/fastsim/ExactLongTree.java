package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ExactLongTree {

    private static final Pattern STEP = Pattern.compile(" ([jw])(\\d+)>([a-zA-Z]*)\\[(-?[\\d.]+?)\\.\\.(-?[\\d.]+) (-?[\\d.]+?)\\.\\.(-?[\\d.]+) (-?[\\d.]+?)\\.\\.(-?[\\d.]+)\\]");
    private static final double SPEED = 0.68;
    private static final double WIDEST = Double.parseDouble(System.getProperty("pkc.tree.widest", "8"));
    private static final int CANDIDATES = Integer.getInteger("pkc.tree.candidates", 2);
    private static final double WALK = Double.parseDouble(System.getProperty("pkc.tree.walk", "25"));
    private static final int THREADS = Integer.getInteger("pkc.long.threads", 4);

    private final FastWorld world;
    private final FastPlayer start;
    private final ProofSearch.Goal goal;
    private final int most;
    private final long deadline;
    private final long begin = System.nanoTime();
    private final Map<String, Part> known = new HashMap<String, Part>();
    private int number;

    private static final class Stop {
        final int tick;
        final double[] top;

        Stop(int tick, double[] top) {
            this.tick = tick;
            this.top = top;
        }
    }

    private static final class Part {
        int id;
        double[] from;
        double[] to;
        List<double[]> bans;
        int limit;
        int table;
        int walked;
        boolean over;
        boolean walkedOut;
        boolean split;
        List<Stop> way = new ArrayList<Stop>();
        double[] gate;
        Part without;
        Part first;
        Part second;

        int own() {
            return Math.max(table, walked);
        }

        int value() {
            if (gate == null) return own();
            return Math.max(own(), Math.min(without.value(), first.value() + second.value()));
        }
    }

    private ExactLongTree(FastWorld world, FastPlayer start, ProofSearch.Goal goal, int most, long deadline) {
        this.world = world;
        this.start = start;
        this.goal = goal;
        this.most = most;
        this.deadline = deadline;
    }

    private static String told(double[] top) {
        return top == null ? "-" : String.format(Locale.ROOT, "%.1f,%.2f,%.2f,%.2f,%.2f", top[0], top[1], top[2], top[3], top[4]);
    }

    private static void say(String form, Object... args) {
        System.out.println(String.format(Locale.ROOT, form, args));
    }

    private Part part(double[] from, double[] to, List<double[]> bans, int limit) {
        StringBuilder key = new StringBuilder(told(from)).append(">").append(told(to));
        List<String> names = new ArrayList<String>();
        for (double[] b : bans) names.add(told(b));
        java.util.Collections.sort(names);
        key.append(names);
        Part p = known.get(key.toString());
        if (p != null) return p;
        p = new Part();
        p.id = ++number;
        p.from = from;
        p.to = to;
        p.bans = bans;
        p.limit = Math.max(4, Math.min(most, limit));
        known.put(key.toString(), p);
        table(p);
        return p;
    }

    private void prepare(Part p) {
        ProofMap.FACTS.clear();
        for (double[] b : p.bans) ProofMap.FACTS.add(new double[] {b[1], b[2], b[3], b[4], b[0], ProofMap.NEVER});
        ExactStart.top = p.from == null ? null : new ExactStart(p.from[0], p.from[1], p.from[2], p.from[3], p.from[4], SPEED);
    }

    private FastPlayer begin(Part p) {
        FastPlayer own = start.copy();
        if (p.from != null) ExactStart.top.stand(own);
        return own;
    }

    private ProofSearch.Goal goal(Part p) {
        return p.to == null ? goal : new ProofSearch.Goal(p.to[1], p.to[2], p.to[3], p.to[4], p.to[0], ExactCase.GOAL_TOLERANCE);
    }

    private static ProofNode node(FastPlayer own) {
        return new ProofNode(0, own.posY, own.motionY, own.onGround, 0, 0, ExactStart.set(own));
    }

    private void table(Part p) {
        long since = System.nanoTime();
        prepare(p);
        FastPlayer own = begin(p);
        ExactCase given = new ExactCase(null, world, own, goal(p), p.limit, true);
        p.way.clear();
        int k = given.least();
        String way = "";
        if (k <= p.limit) {
            ExactBackField field = new ExactBackField(given);
            ProofNode at = node(own);
            while (k <= p.limit && field.dead(at, k)) k++;
            if (k <= p.limit) way = field.way(at, k);
        }
        p.over = k > p.limit;
        p.table = Math.max(p.table, Math.min(k, p.limit + 1));
        Matcher m = STEP.matcher(way);
        int tick = 0;
        while (m.find()) {
            tick += Integer.parseInt(m.group(2));
            double low = Double.parseDouble(m.group(6));
            double[] top = m.group(3).isEmpty() ? gate(given, low, Double.parseDouble(m.group(4)), Double.parseDouble(m.group(5)), Double.parseDouble(m.group(8)), Double.parseDouble(m.group(9))) : null;
            if (top != null && apart(p, top)) p.way.add(new Stop(tick, top));
        }
        say("TABLE %d from %s to %s bans %d limit %d at least %d%s stops %d in %.1f s", p.id, told(p.from), told(p.to), p.bans.size(), p.limit, p.table, p.over ? " or more" : "", p.way.size(), (System.nanoTime() - since) / 1e9);
    }

    private boolean apart(Part p, double[] top) {
        if (p.from != null && meets(p.from, top)) return false;
        double[] end = p.to != null ? p.to : new double[] {goal.y, goal.minX, goal.maxX, goal.minZ, goal.maxZ};
        if (meets(end, top)) return false;
        for (double[] b : p.bans) if (meets(b, top)) return false;
        return p.from != null || start.posY != top[0] || start.posX < top[1] || start.posX > top[2] || start.posZ < top[3] || start.posZ > top[4];
    }

    private static boolean meets(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) < 1.0e-6 && a[1] <= b[2] && b[1] <= a[2] && a[3] <= b[4] && b[3] <= a[4];
    }

    private double[] gate(ExactCase given, double y, double x0, double x1, double z0, double z1) {
        double past = given.map.past() + 0.02;
        double[] out = {y, x0, x1, z0, z1};
        boolean more = true;
        while (more) {
            more = false;
            for (ProofMap.Pad q : given.map.useful()) {
                if (q.touch() || q.slime || Math.abs(q.low - y) > 0.001) continue;
                if (q.x0 > out[2] + 0.41 || q.x1 < out[1] - 0.41 || q.z0 > out[4] + 0.41 || q.z1 < out[3] - 0.41) continue;
                if (q.x0 >= out[1] && q.x1 <= out[2] && q.z0 >= out[3] && q.z1 <= out[4]) continue;
                out[0] = q.low;
                out[1] = Math.min(out[1], q.x0);
                out[2] = Math.max(out[2], q.x1);
                out[3] = Math.min(out[3], q.z0);
                out[4] = Math.max(out[4], q.z1);
                more = true;
            }
            if (out[2] - out[1] > WIDEST || out[4] - out[3] > WIDEST) return null;
        }
        double[] exact = {Double.NaN, out[1] - past, out[2] + past, out[3] - past, out[4] + past};
        for (ProofMap.Pad q : given.map.useful()) if (!q.touch() && Math.abs(q.low - y) < 0.001) exact[0] = q.low;
        if (Double.isNaN(exact[0])) return null;
        return new ExactStart(exact[0], exact[1], exact[2], exact[3], exact[4], SPEED).plain(world) ? exact : null;
    }

    private void walk(Part p) {
        long since = System.nanoTime();
        prepare(p);
        FastPlayer own = begin(p);
        int limit = Math.min(most, p.own() + Math.max(8, p.own() / 5));
        ExactCase given = new ExactCase(null, world, own, goal(p), limit, true);
        ExactBackField field = new ExactBackField(given);
        ExactLong one = new ExactLong(null, world, own, goal(p), limit, new ExactLong.Settings("2:0:"));
        one.known = given;
        one.field = new ExactLongAhead(given, field);
        one.limit = limit;
        one.through = false;
        one.facts.addAll(ProofMap.FACTS);
        if (p.from != null) one.area = new double[] {p.from[1], p.from[2], p.from[3], p.from[4], ExactStart.speed(own) + 1.0e-6};
        long end = Math.min(deadline, System.nanoTime() + (long) (WALK * 1e9));
        try {
            one.run(limit, end);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        boolean whole = one.firstWet == ExactLong.NEVER && one.firstLeft == ExactLong.NEVER && one.odd == 0;
        int found = one.goalTick >= 0 ? one.goalTick : one.stopped ? one.front : limit + 1;
        if (whole) p.walked = Math.max(p.walked, found);
        p.walkedOut = one.goalTick >= 0 || one.stopped || !whole;
        say("WALK %d limit %d at least %d %s%s in %.1f s", p.id, limit, p.walked, one.goalTick >= 0 ? "goal met" : one.stopped ? "stopped at tick " + one.tick : "nothing left", whole ? "" : " NO BOUND", (System.nanoTime() - since) / 1e9);
        one.clear();
    }

    private void split(Part p) {
        p.split = true;
        int middle = p.table / 2;
        List<Stop> near = new ArrayList<Stop>();
        for (Stop s : p.way) {
            boolean same = false;
            for (Stop o : near) same |= told(o.top).equals(told(s.top));
            if (!same) near.add(s);
        }
        near.sort((a, b) -> Integer.compare(Math.abs(a.tick - middle), Math.abs(b.tick - middle)));
        Part best = null;
        Stop chosen = null;
        for (int i = 0; i < Math.min(CANDIDATES, near.size()) && System.nanoTime() < deadline; i++) {
            List<double[]> bans = new ArrayList<double[]>(p.bans);
            bans.add(near.get(i).top);
            Part without = part(p.from, p.to, bans, p.limit);
            if (best != null && without.value() <= best.value()) continue;
            best = without;
            chosen = near.get(i);
        }
        if (best == null || best.value() <= p.own()) return;
        int left = chosen.tick + chosen.tick / 3 + 8;
        int right = p.table - chosen.tick + (p.table - chosen.tick) / 3 + 8;
        Part first = part(p.from, chosen.top, p.bans, Math.min(p.limit, left));
        Part second = part(chosen.top, p.to, p.bans, Math.min(p.limit, right));
        p.without = best;
        p.first = first;
        p.second = second;
        p.gate = chosen.top;
        say("SPLIT %d at %s: without %d (%d), %d + %d (%d, %d), now %d", p.id, told(p.gate), best.value(), best.id, first.value(), second.value(), first.id, second.id, p.value());
    }

    private Part next(Part p) {
        if (p.gate != null && p.own() < Math.min(p.without.value(), p.first.value() + p.second.value())) {
            if (p.without.value() <= p.first.value() + p.second.value()) return next(p.without);
            Part a = p.first.value() >= p.second.value() ? p.first : p.second;
            Part b = a == p.first ? p.second : p.first;
            Part found = next(a);
            return found != null ? found : next(b);
        }
        if (p.over && p.limit < most || !p.split || !p.walkedOut) return p;
        return null;
    }

    private void improve(Part p) {
        if (p.over && p.table >= p.walked && p.limit < most) {
            p.limit = Math.min(most, p.limit + Math.max(6, p.limit / 4));
            table(p);
        } else if (!p.split && (p.table > 40 || p.walkedOut)) split(p);
        else if (!p.walkedOut) walk(p);
        else split(p);
    }

    public static void main(String[] args) throws Exception {
        int most = Integer.parseInt(args[0]);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "150")) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        if (!ExactLongMain.still(p)) throw new IllegalArgumentException("a block changes on the way, the parts have no fixed time");
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        ExactLongTree tree = new ExactLongTree(p.timeline == null ? p.world : p.timeline[0], start, goal, most, deadline);
        Part root = tree.part(null, null, new ArrayList<double[]>(), Math.min(most, Integer.getInteger("pkc.tree.first", most)));
        int shown = 0;
        while (System.nanoTime() < deadline) {
            if (root.value() > shown) {
                shown = root.value();
                say("AT LEAST %d of %d after %.1f s, parts %d", shown, most + 1, (System.nanoTime() - tree.begin) / 1e9, tree.number);
            }
            if (shown > most) break;
            Part now = tree.next(root);
            if (now == null) break;
            tree.improve(now);
        }
        say("BOUND %s at least %d of %d after %.1f s", p.label, root.value(), most + 1, (System.nanoTime() - tree.begin) / 1e9);
        tree.tell(root, "");
    }

    private void tell(Part p, String in) {
        if (in.length() > 24) return;
        say("%sPART %d %d (table %d walk %d) %s to %s bans %d%s", in, p.id, p.value(), p.table, p.walked, told(p.from), told(p.to), p.bans.size(), p.gate == null ? "" : " gate " + told(p.gate));
        if (p.gate == null) return;
        tell(p.without, in + "  ");
        tell(p.first, in + "  ");
        tell(p.second, in + "  ");
    }
}
