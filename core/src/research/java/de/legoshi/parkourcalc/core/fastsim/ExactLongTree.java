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
    private static final Pattern PASS = Pattern.compile("PASS .* first (-?\\d+) stopped false .*");
    private static final double SPEED = 0.68;
    private static final double DRY = Double.parseDouble(System.getProperty("pkc.tree.dry", "0.41"));
    private static final double FAR = 9.5;
    private static final double WIDEST = Double.parseDouble(System.getProperty("pkc.tree.widest", "8"));
    private static final int WIDE = Integer.getInteger("pkc.tree.tops", 16);
    private static final int ROUNDS = Integer.getInteger("pkc.tree.rounds", 5);
    private static final double ASK = Double.parseDouble(System.getProperty("pkc.tree.ask", "20"));
    private static final int EARLY = Integer.getInteger("pkc.tree.early", 25);
    private static final int CLASSES = Integer.getInteger("pkc.tree.classes", 2);
    private static final boolean TOLD = Boolean.getBoolean("pkc.tree.told");
    private static final int SMALL = Integer.getInteger("pkc.tree.small", 1000);
    private static final int ALONE = Integer.getInteger("pkc.tree.alone", 2);
    private static final int LATE = Integer.getInteger("pkc.tree.late", 10);

    private final FastWorld world;
    private final FastPlayer start;
    private final ProofSearch.Goal goal;
    private final int most;
    private final long deadline;
    private final long begin = System.nanoTime();
    private final Map<String, Part> known = new HashMap<String, Part>();
    private final java.util.TreeSet<String> unseen = new java.util.TreeSet<String>();
    private final List<Hint> hints = new ArrayList<Hint>();
    private int number;
    private int sets;

    private static final class Stop {
        final int tick;
        final double[] top;

        Stop(int tick, double[] top) {
            this.tick = tick;
            this.top = top;
        }
    }

    private static final class Hint {
        final int tick;
        final double x;
        final double y;
        final double z;

        Hint(int tick, double x, double y, double z) {
            this.tick = tick;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static final class From {
        final double[] top;
        final ProofSet set;
        final String name;
        final double speed;

        From(double[] top, ProofSet set, String name, double speed) {
            this.speed = speed;
            this.top = top;
            this.set = set;
            this.name = name;
        }

        ExactStart stand() {
            return set == null ? new ExactStart(top[0], top[1], top[2], top[3], top[4], speed) : new ExactStart(top[0], set);
        }
    }

    private static final class Late {
        final int tick;
        final Part part;

        Late(int tick, Part part) {
            this.tick = tick;
            this.part = part;
        }
    }

    private static final class Cut {
        final double[] top;
        final Part first;
        final Part any;
        final List<Late> late = new ArrayList<Late>();
        int reach;
        int turn = 1;
        boolean refined;

        Cut(double[] top, Part first, Part any) {
            this.top = top;
            this.first = first;
            this.any = any;
        }

        int value() {
            int plain = first.value() + any.value();
            if (late.isEmpty()) return plain;
            int out = reach + 1 + any.value();
            for (Late l : late) out = Math.min(out, Math.max(l.tick, first.value()) + l.part.value());
            return Math.max(plain, out);
        }
    }

    private static final class Part {
        int id;
        From from;
        double[] to;
        List<double[]> bans;
        int limit;
        int table;
        int exact;
        int step;
        int cap = Integer.MAX_VALUE;
        boolean over;
        boolean asked;
        boolean walked;
        boolean split;
        List<Stop> way = new ArrayList<Stop>();
        String told = "";
        final List<Stop> tops = new ArrayList<Stop>();
        final List<Stop> band = new ArrayList<Stop>();
        Part without;
        final List<Cut> cuts = new ArrayList<Cut>();

        int own() {
            return Math.max(table, exact);
        }

        int over() {
            int out = Integer.MAX_VALUE;
            for (Cut c : cuts) out = Math.min(out, c.value());
            return out;
        }

        int value() {
            return without == null ? own() : Math.max(own(), Math.min(without.value(), over()));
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

    private static String told(From from) {
        return from == null ? "-" : from.name;
    }

    private Part part(From from, double[] to, List<double[]> bans, int limit) {
        StringBuilder key = new StringBuilder(from == null ? "-" : from.set == null ? java.util.Arrays.toString(from.top) : from.name).append(">").append(java.util.Arrays.toString(to));
        List<String> names = new ArrayList<String>();
        for (double[] b : bans) names.add(java.util.Arrays.toString(b));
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
        ExactStart.top = p.from == null ? null : p.from.stand();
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
        String sides = given.unseen();
        if (!sides.isEmpty()) unseen.add(sides);
        p.way.clear();
        int k = given.least();
        String way = "";
        long mapped = System.nanoTime();
        long built = mapped;
        if (k <= p.limit) {
            ExactBackField field = new ExactBackField(given);
            built = System.nanoTime();
            ProofNode at = node(own);
            while (k <= p.limit && field.dead(at, k)) k++;
            int above = p.limit + 1;
            for (int next = p.limit; k < above; next = (k + above) / 2) {
                String found = field.dead(at, next) ? " none" : field.way(at, next);
                if (found.endsWith(" none")) {
                    k = next + 1;
                    continue;
                }
                above = next;
                way = found;
            }
        }
        long tried = System.nanoTime();
        p.told = way;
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
        if (p.way.isEmpty() && !p.over) guess(p, given);
        if (!p.over) tops(p, given);
        say("TABLE %d from %s to %s bans %d limit %d at least %d%s stops %d in %.1f s (map %.1f, table %.1f, tries %.1f, cut %.1f), places %d, map says %d", p.id, told(p.from), told(p.to), p.bans.size(), p.limit, p.table, p.over ? " or more" : "", p.way.size(), (System.nanoTime() - since) / 1e9, (mapped - since) / 1e9, (built - mapped) / 1e9, (tried - built) / 1e9, (System.nanoTime() - tried) / 1e9, given.map.useful().length, given.least());
        if (TOLD && !p.over) say("  TOLD %d: %s", p.id, p.told);
    }

    private void tops(Part p, ExactCase given) {
        p.tops.clear();
        p.band.clear();
        ExactLongCut graph = new ExactLongCut(p.limit);
        for (ProofMap.Pad q : given.map.useful()) {
            int whole = Math.max(1, q.fromStart + q.toGoal);
            int tick = p.table * q.fromStart / whole;
            int own = -1;
            if (!q.touch() && !q.slime && !q.goal) {
                for (int i = 0; i < p.tops.size() && own < 0; i++) {
                    Stop o = p.tops.get(i);
                    if (Math.abs(o.top[0] - q.low) >= 0.001 || q.x0 < o.top[1] || q.x1 > o.top[2] || q.z0 < o.top[3] || q.z1 > o.top[4]) continue;
                    own = i;
                    if (Math.abs(2 * tick - p.table) < Math.abs(2 * o.tick - p.table)) p.tops.set(i, new Stop(tick, o.top));
                }
                double[] top = own < 0 && p.tops.size() < 400 ? gate(given, q.low, q.x0, q.x1, q.z0, q.z1) : null;
                if (top != null && apart(p, top)) {
                    own = p.tops.size();
                    p.tops.add(new Stop(tick, top));
                }
            }
            graph.add(new ExactLongCut.Spot(q.x0, q.x1, q.z0, q.z1, q.low, q.high, q.slime, q.goal, own, q.fromStart, q.toGoal));
        }
        if (graph.size() > 3000) {
            say("  GRAPH of %d has %d places, too many", p.id, graph.size());
            return;
        }
        int[] price = new int[p.tops.size()];
        for (int i = 0; i < price.length; i++) {
            double off = Math.abs(2.0 * p.tops.get(i).tick / Math.max(1, p.table) - 1);
            price[i] = off > 0.8 ? ExactLongCut.NEVER : 10 + (int) (60 * off * off);
            double own = hinted(p, p.tops.get(i).top);
            if (own < 0.9) price[i] = 1 + (int) (12 * own * own);
        }
        double[] here = middle(p, true);
        double half = p.from == null ? 0.01 : 0.5 * (p.from.top[2] - p.from.top[1]);
        double deep = p.from == null ? 0.01 : 0.5 * (p.from.top[4] - p.from.top[3]);
        int[] cut = graph.cut(new ExactLongCut.Spot(here[0] - half, here[0] + half, here[2] - deep, here[2] + deep, here[1], here[1], p.from == null && !start.onGround, false, -1, 0, 0), price);
        if (cut != null) for (int i : cut) p.band.add(p.tops.get(i));
        Matcher m = STEP.matcher(p.told);
        ExactLongCut.Spot last = null;
        while (m.find()) {
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(m.group(4 + i));
            ExactLongCut.Spot spot = new ExactLongCut.Spot(v[0], v[1], v[4], v[5], v[2], v[3], m.group(3).equals("slime"), false, -1, 0, 0);
            if (last != null && !graph.reaches(last, spot)) say("  LINK missing in %s: %s", m.group(2), m.group() + " after " + last);
            last = spot;
        }
        say("  GRAPH of %d places %d tops %d cut %s", p.id, graph.size(), price.length, cut == null ? "none" : String.valueOf(cut.length));
        for (Stop b : p.band) say("    AT %s tick %d known %.2f", told(b.top), b.tick, hinted(p, b.top));
    }

    private static boolean on(double[] top, Hint h) {
        return Math.abs(top[0] - h.y) < 1.0e-6 && h.x >= top[1] && h.x <= top[2] && h.z >= top[3] && h.z <= top[4];
    }

    private double hinted(Part p, double[] top) {
        if (hints.isEmpty()) return 1.0;
        int begin = 0;
        int end = hints.get(hints.size() - 1).tick;
        if (p.from != null) for (Hint h : hints) if (begin == 0 && on(p.from.top, h)) begin = h.tick;
        if (p.to != null) for (Hint h : hints) if (h.tick > begin && on(p.to, h)) {
            end = h.tick;
            break;
        }
        double out = 1.0;
        for (Hint h : hints) if (h.tick > begin && h.tick < end && on(top, h)) out = Math.min(out, Math.abs(2.0 * h.tick - begin - end) / (end - begin));
        return out;
    }

    private void hint(List<FastPlayer> route) {
        for (int i = 1; i < route.size(); i++) {
            FastPlayer at = route.get(i);
            if (at.onGround) hints.add(new Hint(i, at.posX, at.posY, at.posZ));
        }
        FastPlayer last = route.get(route.size() - 1);
        hints.add(new Hint(route.size() - 1, last.posX, last.posY, last.posZ));
    }

    private void guess(Part p, ExactCase given) {
        List<ProofMap.Pad> pads = new ArrayList<ProofMap.Pad>();
        for (ProofMap.Pad q : given.map.useful()) {
            int whole = q.fromStart + q.toGoal;
            if (!q.touch() && !q.slime && !q.goal && 4 * q.fromStart > whole && 4 * q.toGoal > whole) pads.add(q);
        }
        pads.sort((a, b) -> Integer.compare(a.fromStart + a.toGoal, b.fromStart + b.toGoal));
        for (int i = 0; i < pads.size() && p.way.size() < 6; i++) {
            ProofMap.Pad q = pads.get(i);
            double[] top = gate(given, q.low, q.x0, q.x1, q.z0, q.z1);
            if (top == null || !apart(p, top)) continue;
            boolean same = false;
            for (Stop o : p.way) same |= told(o.top).equals(told(top));
            if (!same) p.way.add(new Stop(p.table * q.fromStart / Math.max(1, q.fromStart + q.toGoal), top));
        }
    }

    private boolean apart(Part p, double[] top) {
        if (p.from != null && meets(p.from.top, top)) return false;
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
        return !foot(exact) && new From(exact, null, "", SPEED).stand().plain(world) ? exact : null;
    }

    private ExactGate ask(Part p, int limit, double seconds) {
        long since = System.nanoTime();
        prepare(p);
        FastPlayer own = begin(p);
        ProofSearch.Goal to = goal(p);
        final int[] first = {0};
        ExactCase given = new ExactCase(null, world, own, to, limit, true);
        String sides = given.unseen();
        if (!sides.isEmpty()) unseen.add(sides);
        ExactRun run = new ExactRun(given);
        run.gate = new ExactGate(to);
        run.gate.barred = new ProofSearch.Goal[p.bans.size()];
        for (int i = 0; i < p.bans.size(); i++) {
            double[] b = p.bans.get(i);
            run.gate.barred[i] = new ProofSearch.Goal(b[1], b[2], b[3], b[4], b[0], ExactCase.GOAL_TOLERANCE);
        }
        run.say = text -> {
            Matcher m = PASS.matcher(text);
            if (TOLD && text.startsWith("PASS")) say("  %s", text.substring(0, Math.min(170, text.length())));
            if (m.matches()) first[0] = Math.max(first[0], Integer.parseInt(m.group(1)));
        };
        ExactReport report;
        try {
            report = run.run((long) (Math.min(seconds, Math.max(1.0, (deadline - System.nanoTime()) / 1e9)) * 1e9));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        boolean sure = !report.unsupported && !report.leftRegion;
        boolean none = sure && report.refused >= limit;
        if (none) p.exact = Math.max(p.exact, limit + 1);
        else if (sure) p.exact = Math.max(p.exact, Math.min(first[0], limit));
        say("ASK %d from %s to %s bans %d limit %d at least %d %s edge '%s' passes %d nodes %d in %.1f s", p.id, told(p.from), told(p.to), p.bans.size(), limit, p.exact, none ? "refused" : !sure ? "NO BOUND" : report.stopped ? "stopped" : "open", sides, report.passes, report.nodes, (System.nanoTime() - since) / 1e9);
        return none || !sure ? null : run.gate;
    }

    private void exact(Part p) {
        int before = p.own();
        if (p.step == 0) p.step = Math.max(2, before / 12);
        int limit = Math.max(before, Math.min(Math.min(p.cap, most), before + p.step - 1));
        ask(p, limit, ASK);
        if (p.exact > limit) p.step = Math.min(24, 3 * p.step);
        else if (limit > before) p.step = Math.max(1, (limit - before + 1) / 4);
        else p.asked = true;
    }

    private void walk(Part p) {
        long since = System.nanoTime();
        prepare(p);
        FastPlayer own = begin(p);
        int before = p.own();
        int limit = Math.min(most, before + Math.max(6, before / 4));
        ExactCase given = new ExactCase(null, world, own, goal(p), limit, true);
        ExactLong one = new ExactLong(null, world, own, goal(p), limit, new ExactLong.Settings("2:0:"));
        one.known = given;
        one.field = new ExactLongAhead(given, new ExactBackField(given));
        one.limit = limit;
        one.through = false;
        one.facts.addAll(ProofMap.FACTS);
        if (p.from != null) {
            double[] area = p.from.top;
            one.area = new double[] {area[1], area[2], area[3], area[4], ExactStart.speed(own) + 1.0e-6};
            if (p.from.set != null) {
                ProofSet set = p.from.set;
                one.area = new double[] {-set.support(-1, 0, 0), set.support(1, 0, 0), -set.support(0, -1, 0), set.support(0, 1, 0), ExactStart.speed(own) + 1.0e-6};
                one.ways = new double[16];
                for (int i = 0; i < 16; i++) one.ways[i] = set.supportSpeed(StrictMath.cos(i * Math.PI / 8), StrictMath.sin(i * Math.PI / 8)) + 1.0e-9;
            }
        }
        long from = System.nanoTime();
        try {
            one.run(limit, Math.min(deadline, from + (long) (3 * ASK * 1e9)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        boolean whole = one.firstWet == ExactLong.NEVER && one.firstLeft == ExactLong.NEVER && one.odd == 0;
        int found = one.goalTick >= 0 ? one.goalTick : one.stopped ? one.front : limit + 1;
        if (whole) p.exact = Math.max(p.exact, found);
        p.walked = !whole || one.goalTick >= 0 || one.stopped || limit >= most;
        say("WALK %d limit %d at least %d %s places %d in %.1f and %.1f s", p.id, limit, p.own(), !whole ? "NO BOUND" : one.goalTick >= 0 ? "goal met" : one.stopped ? "stopped" : "nothing left", one.places.size(), (from - since) / 1e9, (System.nanoTime() - from) / 1e9);
        one.clear();
    }

    private double[] middle(Part p, boolean begin) {
        double[] t = begin ? p.from == null ? null : p.from.top : p.to;
        if (t != null) return new double[] {(t[1] + t[2]) / 2, t[0], (t[3] + t[4]) / 2};
        return begin ? new double[] {start.posX, start.posY, start.posZ} : new double[] {(goal.minX + goal.maxX) / 2, goal.y, (goal.minZ + goal.maxZ) / 2};
    }

    private static void middle(Part p, List<Stop> way, List<Stop> out) {
        Stop best = null;
        for (Stop s : way) if (best == null || Math.abs(2 * s.tick - p.table) < Math.abs(2 * best.tick - p.table)) best = s;
        if (best != null) out.add(best);
    }

    private boolean join(Part p, List<Stop> clear, Stop s) {
        double[] top = s.top;
        int tick = s.tick;
        List<Stop> gone = new ArrayList<Stop>();
        for (int i = 0; i < clear.size(); i++) {
            Stop o = clear.get(i);
            if (gone.contains(o) || !meets(o.top, top)) continue;
            top = new double[] {top[0], Math.min(top[1], o.top[1]), Math.max(top[2], o.top[2]), Math.min(top[3], o.top[3]), Math.max(top[4], o.top[4])};
            tick = Math.abs(2 * o.tick - p.table) < Math.abs(2 * tick - p.table) ? o.tick : tick;
            gone.add(o);
            i = -1;
        }
        if (!gone.isEmpty()) {
            if (top[2] - top[1] > 2 * WIDEST || top[4] - top[3] > 2 * WIDEST || !apart(p, top) || foot(top) || !new From(top, null, "", SPEED).stand().plain(world)) return false;
            clear.removeAll(gone);
        }
        clear.add(new Stop(tick, top));
        return true;
    }

    private double fastest(double[] top) {
        for (int x = Math.max(world.minX(), (int) Math.floor(top[1] - FAR)); x <= Math.min(world.maxX(), (int) Math.floor(top[2] + FAR)); x++) {
            for (int z = Math.max(world.minZ(), (int) Math.floor(top[3] - FAR)); z <= Math.min(world.maxZ(), (int) Math.floor(top[4] + FAR)); z++) {
                for (int y = world.minY(); y <= world.maxY(); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.SLIME) || kind.slipperiness > 0.61F) return SPEED;
                }
            }
        }
        return DRY;
    }

    private boolean foot(double[] top) {
        for (int x = (int) Math.floor(top[1]); x <= (int) Math.floor(top[2]); x++) {
            for (int z = (int) Math.floor(top[3]); z <= (int) Math.floor(top[4]); z++) if (world.at(x, (int) Math.floor(top[0]), z).has(BlockKind.LADDER)) return true;
        }
        return false;
    }

    private void split(Part p) {
        p.split = true;
        List<Stop> band = new ArrayList<Stop>(p.band);
        if (band.size() > WIDE) band.clear();
        if (band.isEmpty()) middle(p, p.way, band);
        if (band.isEmpty()) band.addAll(p.tops.subList(0, Math.min(1, p.tops.size())));
        if (band.isEmpty()) return;
        List<Stop> clear = new ArrayList<Stop>();
        for (Stop s : band) join(p, clear, s);
        Part without = null;
        for (int round = 0; round < ROUNDS && System.nanoTime() < deadline; round++) {
            List<double[]> bans = new ArrayList<double[]>(p.bans);
            for (Stop s : clear) bans.add(s.top);
            without = part(p.from, p.to, bans, clear.size() <= ALONE ? p.from == null && p.to == null ? most : Math.min(most, 2 * p.own() + 20) : Math.min(most, p.own() + Math.max(8, p.own() / 4)));
            without.exact = Math.max(without.exact, p.own());
            if (without.over) break;
            List<Stop> next = new ArrayList<Stop>(without.band);
            if (next.isEmpty() || clear.size() + next.size() > WIDE) {
                next.clear();
                middle(p, without.way, next);
            }
            boolean more = false;
            for (Stop s : next) more |= join(p, clear, s);
            if (more) continue;
            say("  WAY past the band %d: %s", without.id, without.told);
            break;
        }
        if (without == null) return;
        say("BAND %d tops %d of %d without %d%s (%d)", p.id, clear.size(), p.tops.size(), without.value(), without.over ? " or more" : "", without.id);
        for (Stop s : clear) {
            if (System.nanoTime() > deadline) {
                p.cuts.clear();
                return;
            }
            List<double[]> bans = new ArrayList<double[]>(p.bans);
            for (Stop o : clear) if (o != s) bans.add(o.top);
            int left = s.tick + s.tick / 4 + 8;
            int right = Math.max(0, p.table - s.tick) + p.table / 4 + 8;
            Part first = part(p.from, s.top, bans, Math.min(p.limit, left));
            Part any = part(new From(s.top, null, "any " + told(s.top), fastest(s.top)), p.to, p.bans, Math.min(p.limit, right));
            p.cuts.add(new Cut(s.top, first, any));
            say("  CUT %s tick %d: %d%s + %d%s (%d, %d)", told(s.top), s.tick, first.value(), first.over ? "+" : "", any.value(), any.over ? "+" : "", first.id, any.id);
        }
        p.without = without;
        say("SPLIT %d now %d", p.id, p.value());
    }

    private void refine(Part p, Cut c) {
        c.refined = true;
        int from = c.first.value();
        int limit = Math.min(most, Math.max(from + 2, Math.min(p.without.value() - c.any.value(), from + LATE * c.turn)));
        ExactGate gate = ask(c.first, limit, 2 * ASK);
        if (gate == null) {
            c.refined = c.first.exact <= limit;
            return;
        }
        Map<Integer, java.util.TreeMap<Double, ProofSet>> found = gate.arrivals();
        if (found == null || found.isEmpty()) return;
        int least = Integer.MAX_VALUE;
        for (Map.Entry<Integer, java.util.TreeMap<Double, ProofSet>> e : found.entrySet()) {
            least = Math.min(least, e.getKey());
            for (double rise : e.getValue().keySet()) if (Math.abs(rise - ExactGate.REST) > 1.0e-9) return;
        }
        c.first.exact = Math.max(c.first.exact, least);
        double[] ends = new double[CLASSES];
        for (int i = 0; i < CLASSES; i++) ends[i] = least + (limit - least + 1) * (i + 1) / (double) CLASSES;
        List<Late> late = new ArrayList<Late>();
        for (int i = 0; i < CLASSES; i++) {
            ProofSet all = null;
            int tick = Integer.MAX_VALUE;
            for (Map.Entry<Integer, java.util.TreeMap<Double, ProofSet>> e : found.entrySet()) {
                if (e.getKey() >= ends[i] || i > 0 && e.getKey() < ends[i - 1]) continue;
                tick = Math.min(tick, e.getKey());
                for (ProofSet set : e.getValue().values()) {
                    if (all == null) all = set.copy();
                    else all.join(set);
                }
            }
            if (all == null) continue;
            From own = new From(c.top, all, "set" + ++sets + " " + told(c.top), SPEED);
            if (!own.stand().plain(world)) return;
            say("SET %d of part %d from tick %d: %s", sets, p.id, tick, ExactGateChain.describe(all));
            late.add(new Late(tick, part(own, p.to, p.bans, c.any.limit)));
        }
        c.late.clear();
        c.late.addAll(late);
        c.reach = limit;
        say("LATE %d by %d now %d", p.id, limit, p.value());
    }

    private boolean work(Part p) {
        if (p.without != null && p.own() < Math.min(p.without.value(), p.over())) return deeper(p);
        if (p.over && p.table >= p.exact && p.limit < most) {
            p.limit = Math.min(most, p.limit + Math.max(6, p.limit / 4));
            table(p);
            return true;
        }
        if (!p.split && p.own() > SMALL) {
            split(p);
            return true;
        }
        if (!p.asked) {
            exact(p);
            return true;
        }
        if (!p.walked && p.own() > EARLY && p.own() < most) {
            walk(p);
            return true;
        }
        if (!p.split) {
            split(p);
            return true;
        }
        return p.without != null && deeper(p);
    }

    private boolean deeper(Part p) {
        if (p.without.value() <= p.over()) return work(p.without);
        Cut c = p.cuts.get(0);
        for (Cut o : p.cuts) if (o.value() < c.value()) c = o;
        if (c.first.over && c.first.table >= c.first.exact || c.any.over && c.any.table >= c.any.exact) {
            boolean left = c.first.over && c.first.table >= c.first.exact && (c.first.limit <= c.any.limit || !c.any.over);
            if (work(left ? c.first : c.any)) return true;
        }
        if (!c.refined) {
            refine(p, c);
            return true;
        }
        if (c.late.isEmpty()) return c.any.value() >= c.first.value() ? work(c.any) || work(c.first) : work(c.first) || work(c.any);
        Part hold = c.any;
        int least = c.reach + 1 + c.any.value();
        for (Late l : c.late) {
            int here = Math.max(l.tick, c.first.value()) + l.part.value();
            if (here >= least) continue;
            least = here;
            hold = l.part;
        }
        if (work(hold)) return true;
        if (hold == c.any && c.turn < 4) {
            c.turn++;
            refine(p, c);
            return true;
        }
        return work(c.first);
    }

    private void musts(List<FastPlayer> route, int least) {
        for (int stop : stops(route, least)) {
            if (stop == route.size() - 1 || System.nanoTime() > deadline) return;
            List<double[]> bans = new ArrayList<double[]>();
            bans.add(block(route.get(stop)));
            Part p = part(null, null, bans, most);
            say("MUST tick %d top %s: without it at least %d of %d%s", stop, told(bans.get(0)), p.value(), most + 1, p.over ? ", needed" : "");
        }
    }

    private void alive(List<FastPlayer> route) {
        ProofMap.FACTS.clear();
        ExactStart.top = null;
        int last = route.size() - 1;
        int skip = Integer.getInteger("pkc.tree.skip", -1);
        if (skip >= 0) {
            alive(route, skip, last, goal);
            return;
        }
        List<Integer> stops = stops(route, 9);
        stops.add(0, 0);
        for (int i = 0; i + 1 < stops.size() && System.nanoTime() < deadline; i++) {
            int end = stops.get(Math.min(stops.size() - 1, i + 2));
            double[] top = block(route.get(end));
            alive(route, stops.get(i), end, end == last ? goal : new ProofSearch.Goal(top[1], top[2], top[3], top[4], top[0], ExactCase.GOAL_TOLERANCE));
        }
    }

    private void alive(List<FastPlayer> route, int skip, int best, ProofSearch.Goal to) {
        ExactCase given = new ExactCase(null, world, route.get(skip).copy(), to, best - skip, true);
        ExactBackField field = new ExactBackField(given);
        int wrong = 0;
        for (int i = skip; i < best; i++) {
            FastPlayer at = route.get(i);
            ProofNode one = new ProofNode(0, at.posY, at.motionY, at.onGround, 0, 0, ExactStart.set(at));
            boolean far = !given.map.alive(ExactStart.set(at), at.posY, at.posY, at.motionY, at.onGround, best - i);
            boolean dead = field.dead(one, best - i);
            if (!far && !dead) continue;
            wrong++;
            say("WRONG at %d of %d map %s table %s x %.3f y %.3f z %.3f vy %.4f ground %s", i, best, far, dead, at.posX, at.posY, at.posZ, at.motionY, at.onGround);
        }
        say("ALIVE from %d to %d, wrong %d, places %d, map says %d", skip, best, wrong, given.map.useful().length, given.least());
    }

    private static double[] block(FastPlayer at) {
        double x = Math.floor(at.posX);
        double z = Math.floor(at.posZ);
        return new double[] {at.posY, x - 0.3, x + 1.3, z - 0.3, z + 1.3};
    }

    private List<Integer> stops(List<FastPlayer> route, int least) {
        List<Integer> stops = new ArrayList<Integer>();
        for (int i = 1; i < route.size(); i++) {
            FastPlayer at = route.get(i);
            boolean lands = at.onGround && !route.get(i - 1).onGround;
            if (!lands && i < route.size() - 1) continue;
            if (!stops.isEmpty() && i - stops.get(stops.size() - 1) < least) {
                if (i < route.size() - 1) continue;
                stops.remove(stops.size() - 1);
            }
            if (i < route.size() - 1 && (foot(block(at)) || !new From(block(at), null, "", SPEED).stand().plain(world))) continue;
            stops.add(i);
        }
        return stops;
    }

    private void hops(List<FastPlayer> route, int least, double seconds) {
        List<Integer> stops = stops(route, least);
        int before = 0;
        for (int stop : stops) {
            Part p = new Part();
            p.id = stop;
            if (before > 0) {
                double[] from = block(route.get(before));
                p.from = new From(from, null, "any " + told(from), fastest(from));
            }
            p.to = stop == route.size() - 1 ? null : block(route.get(stop));
            p.bans = new ArrayList<double[]>();
            int ticks = stop - before;
            p.limit = Math.max(4, ticks - 1);
            p.cap = ticks - 1;
            table(p);
            for (int round = 0; round < 6 && p.own() < ticks && !p.asked; round++) exact(p);
            int own = Math.min(ticks, p.own());
            say("HOP %d to %d ticks %d at least %d room %d", before, stop, stop - before, own, stop - before - own);
            before = stop;
        }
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
        String route = System.getProperty("pkc.tree.route");
        if (route != null) tree.hint(ProofMain.route(p, route));
        List<double[]> bans = new ArrayList<double[]>();
        for (String ban : System.getProperty("pkc.tree.bans", "").split("/")) {
            if (ban.isEmpty()) continue;
            String[] f = ban.split(",");
            double[] b = new double[5];
            for (int i = 0; i < 5; i++) b[i] = Double.parseDouble(f[i]);
            bans.add(b);
        }
        String to = System.getProperty("pkc.tree.goal");
        double[] end = null;
        if (to != null) {
            end = new double[5];
            for (int i = 0; i < 5; i++) end[i] = Double.parseDouble(to.split(",")[i]);
        }
        String from = System.getProperty("pkc.tree.from");
        double[] begin = null;
        if (from != null) {
            begin = new double[5];
            for (int i = 0; i < 5; i++) begin[i] = Double.parseDouble(from.split(",")[i]);
        }
        if (Boolean.getBoolean("pkc.tree.once")) {
            Part one = new Part();
            one.id = 1;
            one.to = end;
            one.bans = bans;
            one.limit = most;
            one.from = begin == null ? null : new From(begin, null, "any " + told(begin), tree.fastest(begin));
            tree.ask(one, most, Double.parseDouble(System.getProperty("pkc.long.seconds", "150")));
            return;
        }
        if (Boolean.getBoolean("pkc.tree.alive")) {
            tree.alive(ProofMain.route(p, route));
            return;
        }
        if (System.getProperty("pkc.tree.hops") != null) {
            tree.hops(ProofMain.route(p, route), Integer.getInteger("pkc.tree.hops"), ASK);
            return;
        }
        if (Boolean.parseBoolean(System.getProperty("pkc.tree.shared", "true"))) {
            long since = System.nanoTime();
            ProofMap.FACTS.clear();
            ExactStart.top = null;
            ProofMap.shared = null;
            int whole = Integer.getInteger("pkc.tree.whole", most);
            ProofMap.share = true;
            ProofSearch.Goal last = end == null ? goal : new ProofSearch.Goal(end[1], end[2], end[3], end[4], end[0], ExactCase.GOAL_TOLERANCE);
            new ExactCase(null, tree.world, start.copy(), last, Math.max(most, whole), true);
            ProofMap.share = false;
            say("HEIGHTS for every part up to tick %d in %.1f s, highest %.2f", whole, (System.nanoTime() - since) / 1e9, ProofMap.shared == null ? Double.NaN : ProofMap.shared.highest);
        }
        if (System.getProperty("pkc.tree.musts") != null) {
            tree.musts(ProofMain.route(p, route), Integer.getInteger("pkc.tree.musts"));
            return;
        }
        Part root = tree.part(begin == null ? null : new From(begin, null, "any " + told(begin), tree.fastest(begin)), end, bans, Math.min(most, Integer.getInteger("pkc.tree.first", most)));
        int shown = 0;
        while (System.nanoTime() < deadline) {
            if (root.value() > shown) {
                shown = root.value();
                say("AT LEAST %d of %d after %.1f s, parts %d", shown, most + 1, (System.nanoTime() - tree.begin) / 1e9, tree.number);
            }
            if (shown > most) break;
            if (!tree.work(root)) break;
        }
        say("BOUND %s at least %d of %d after %.1f s", p.label, root.value(), most + 1, (System.nanoTime() - tree.begin) / 1e9);
        say("NOT COPIED %s", tree.unseen);
        tree.tell(root, "");
    }

    private void tell(Part p, String in) {
        if (in.length() > 24) return;
        say("%sPART %d %d (table %d exact %d) %s to %s bans %d%s", in, p.id, p.value(), p.table, p.exact, told(p.from), told(p.to), p.bans.size(), p.without == null ? "" : " cuts " + p.cuts.size());
        if (p.without == null) return;
        tell(p.without, in + "  ");
        for (Cut c : p.cuts) {
            say("%s CUT %s %d", in, told(c.top), c.value());
            tell(c.first, in + "  ");
            for (Late l : c.late) tell(l.part, in + "  ");
            tell(c.any, in + "  ");
        }
    }
}
