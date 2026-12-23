package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

public final class ExactAttack {

    private static final double TOLERANCE = 1.0e-7;
    private static final String[] PLANS = {"b1:0.02:4:2 1:0.02:1:2 4:0.01:1:2 p4:0.004:1:1", "b1:0.02:4:2 1:0.02:1:2", "1:0.02:4:2 1:0.02:1:2 4:0.004:1:1",
            "b1:0.02:4:2 p4:0.001:1:1", "p1:0.02:1:2 p2:0.02:1:1", "1:0.02:1:1"};

    private final long begin = System.nanoTime();
    private long end;
    private ExactAttackCases cases;
    private final double each = Double.parseDouble(System.getProperty("pkc.attack.each", "3"));
    private final int show = Integer.getInteger("pkc.attack.show", 3);
    private final boolean shrink = !"false".equals(System.getProperty("pkc.attack.shrink"));
    private final String looks = System.getProperty("pkc.attack.look", "");
    private final String back = System.getProperty("pkc.attack.back", "");
    private final boolean edges = Boolean.getBoolean("pkc.attack.edges");
    private final boolean quick = Boolean.getBoolean("pkc.attack.quick");
    private final String passes = System.getProperty("pkc.attack.passes", "");
    private final Map<String, Long> notes = new TreeMap<String, Long>();
    private final Map<String, Integer> shown = new TreeMap<String, Integer>();
    private final List<String> bank = new ArrayList<String>();
    private final AtomicLong states = new AtomicLong();
    private final AtomicLong nodes = new AtomicLong();
    private final ProofWalks.Counters events = new ProofWalks.Counters();

    private ExactAttack(double seconds) {
        end = begin + (long) (seconds * 1e9);
    }

    public static void main(String[] args) throws Exception {
        final ExactAttack attack = new ExactAttack(Double.parseDouble(System.getProperty("pkc.attack.seconds", "60")));
        final long seed = Long.getLong("pkc.attack.seed", 1L);
        if (args.length > 0 && args[0].equals("bank")) {
            for (int i = 1; i < args.length; i++) for (ExactAttackWitness w : ExactAttackWitness.read(Paths.get(args[i]))) attack.one(w, Long.getLong("pkc.attack.choice", 0L));
        } else {
            if (args.length > 0 && args[0].equals("cases")) {
                Path data = Paths.get(System.getProperty("pkc.attack.data", "/mnt/project-files/route-search/global/data"));
                attack.cases = new ExactAttackCases(data.resolve("cases.tsv"), data.resolve("best"), System.getProperty("pkc.attack.cases", ""));
                attack.end = System.nanoTime() + (attack.end - attack.begin);
            }
            int threads = Integer.getInteger("pkc.attack.threads", 3);
            List<Thread> all = new ArrayList<Thread>();
            for (int i = 0; i < threads; i++) {
                final Random random = new Random(seed * 1000003L + i);
                Thread t = new Thread(() -> attack.loop(random));
                t.start();
                all.add(t);
            }
            for (Thread t : all) t.join();
        }
        attack.report();
    }

    private void loop(Random random) {
        ExactAttackMaker maker = new ExactAttackMaker(random, System.getProperty("pkc.attack.worlds", "arena,thin,posts,traps,traps,gaps,gaps,ladders,bounce,changing"),
                Integer.getInteger("pkc.attack.ticks", 14), Integer.getInteger("pkc.attack.climbs", 8000));
        while (System.nanoTime() < end) {
            ExactAttackWitness w = cases == null ? maker.next() : cases.next(random, Integer.getInteger("pkc.attack.least", 5), Integer.getInteger("pkc.attack.ticks", 14));
            if (cases != null && w != null) w = maker.pushed(w);
            if (w == null) {
                count("no route made");
                continue;
            }
            one(w, random.nextLong());
        }
    }

    private void one(ExactAttackWitness w, long choice) {
        if (!w.lands()) {
            count("witness does not land");
            return;
        }
        count("witnesses " + w.label.split(" ")[0]);
        if (w.presses != null) for (ExactWorldsModes.Press press : w.presses) {
            if (press instanceof ExactAttackPress && ((ExactAttackPress) press).faces()) count("clicks with the view on the button");
        }
        synchronized (events) {
            List<FastPlayer> path = w.path();
            for (int t = 0; t < w.ticks(); t++) events.observe(w.at(t), path.get(t), w.keys[t], path.get(t + 1));
        }
        String fault = tried(w, choice, true);
        if (fault == null) return;
        String kind = kind(fault);
        synchronized (this) {
            Integer n = shown.get(kind);
            shown.put(kind, n == null ? 1 : n + 1);
            if (n != null && n >= show) return;
        }
        ExactAttackWitness small = shrink && cases == null && w.presses == null ? shrink(w, choice, kind) : w;
        String now = tried(small, choice, false);
        show(small, now == null ? fault : now, choice);
    }

    private static String kind(String fault) {
        int end = fault.indexOf(':');
        return end < 0 ? fault.replaceAll("[0-9]+", "n") : fault.substring(0, end);
    }

    private String tried(ExactAttackWitness w, long choice, boolean count) {
        try {
            return test(w, new Random(choice), count);
        } catch (Throwable e) {
            StackTraceElement[] at = e.getStackTrace();
            return "THROWN " + e.getClass().getSimpleName() + " " + (at.length == 0 ? "" : at[0].toString()) + ": " + e.getMessage();
        }
    }

    private List<ExactLookAhead> looks(ExactCase c) throws Exception {
        List<ExactLookAhead> out = new ArrayList<ExactLookAhead>();
        for (String name : looks.split(",")) {
            if (name.isEmpty()) continue;
            java.lang.reflect.Constructor<?> made = Class.forName("de.legoshi.parkourcalc.core.fastsim." + name).getDeclaredConstructor(ExactCase.class);
            made.setAccessible(true);
            out.add((ExactLookAhead) made.newInstance(c));
        }
        return out;
    }

    private static final boolean TREE = Boolean.getBoolean("pkc.attack.tree");
    private static final boolean WAIST = Boolean.getBoolean("pkc.attack.waist");
    private static final long WAIST_LEAST = Integer.getInteger("pkc.attack.waistSeconds", 12) * 1_000_000_000L;
    private static final boolean WALK = !"false".equals(System.getProperty("pkc.attack.walk"));
    private final AtomicLong walks = new AtomicLong();

    private String test(ExactAttackWitness w, Random random, boolean count) throws Exception {
        final List<FastPlayer> path = w.path();
        final int last = w.ticks();
        final ExactCase c = w.problem();
        List<ExactLookAhead> ahead = looks(c);
        ProofRules rules = c.rules();
        ProofSearch search = new ProofSearch(c::rules, c.reach, c.goal, last, 1, 1, 0.0, true, 1L, null);
        String fault = null;
        for (int t = last; t >= 0 && fault == null; t--) {
            FastPlayer q = path.get(t);
            states.incrementAndGet();
            ProofSet point = ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ);
            ProofNode node = new ProofNode(t, q.posY, q.motionY, q.onGround, rules.cellX(q), rules.cellZ(q), ProofNode.gait(q), point, null);
            boolean wet = c.liquids != null && c.liquids.possible(node, q.posY, q.posY, last - t);
            boolean beside = c.liquids != null && c.liquids.beside(point, q.posY, q.posY, q.motionY, q.motionY, last - t);
            if (!beside && c.map != null && !c.map.alive(point, q.posY, q.posY, q.motionY, q.onGround, last - t)) fault = "MAP CALLS IT DEAD: " + (last - t) + " ticks left";
            else if (!wet && !search.alive(node, c.reach.ways(last - t, q.posY, q.posY, q.motionY, q.onGround))) fault = "REACH CALLS IT DEAD: " + (last - t) + " ticks left";
            for (ExactLookAhead a : ahead) {
                if (fault != null || wet && !a.swims()) continue;
                if (a.dead(node, last - t)) fault = "AHEAD " + a.getClass().getSimpleName() + " CALLS IT DEAD: " + (last - t) + " ticks left";
                node.low -= 0.3 * random.nextDouble();
                node.high += 0.3 * random.nextDouble();
                node.slow -= 0.2 * random.nextDouble();
                node.fast += 0.2 * random.nextDouble();
                if (fault == null && a.dead(node, last - t)) fault = "AHEAD " + a.getClass().getSimpleName() + " CALLS A RANGE DEAD: " + (last - t) + " ticks left";
                node.low = node.high = q.posY;
                node.slow = node.fast = q.motionY;
            }
            if (wet) count("wet states asked");
        }
        if (fault != null) return fault;
        fault = walled(c, path);
        if (fault != null) return fault;
        if (edges) {
            long[] seen = new long[2];
            fault = ExactAttackEdges.wrong(c, path, random, seen);
            count("edge rows checked", seen[0]);
            count("edge rows without a record", seen[1]);
            if (fault != null) return fault;
        }
        if (quick) return null;
        ExactRun run = new ExactRun(c);
        run.ahead.addAll(ahead);
        run.threads = 1 + random.nextInt(2);
        run.passes = plan(random);
        final int[] pass = {-1};
        final int[] lost = {-1, -1};
        final String[] why = {""};
        run.watch = new ProofSearch.Watch() {
            @Override
            public void layer(int tick, Collection<ProofSearch.Entry> entries) {
                if (tick == 0) pass[0]++;
                if (lost[0] >= 0 || tick > last) return;
                String found = missing(path.get(tick), entries);
                if (found == null) return;
                lost[0] = tick;
                lost[1] = pass[0];
                why[0] = found;
            }
        };
        final String[] walk = {null};
        if ((WALK || TREE || WAIST) && !run.passes.get(run.passes.size() - 1).box) run.decide = (trail, open, nanos) -> {
            if (TREE) walk[0] = tree(c, open, path, nanos / 3);
            if (WAIST && walk[0] == null) walk[0] = waist(c, open, path, ahead, nanos / 2);
            if (!WALK || walk[0] != null) return ExactRun.Decide.UNKNOWN;
            ExactLearn learn = new ExactLearn(c, trail, open);
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            learn.lander = way -> false;
            if (c.modes != null && Boolean.getBoolean("pkc.attack.clicks") && w.presses.get(0) instanceof ExactAttackPress) {
                int[] clicks = ((ExactAttackPress) w.presses.get(0)).clicks();
                judge.pressed = (tick, mode) -> c.modes.clicked(mode, 0, clicks, tick);
                count("clicks held to their tick");
            }
            int held = judge.follow(path);
            int answer = learn.run(nanos / 2);
            walks.incrementAndGet();
            if (learn.unsure) return ExactRun.Decide.UNKNOWN;
            if (held < last && Boolean.getBoolean("pkc.attack.debug")) debug(c, trail, learn, path, held);
            if (held < last) walk[0] = "WALK HOLDS THE PATH ONLY UP TO tick " + held + " of " + last;
            else if (judge.broken > 0) walk[0] = "WALK REFUSED A REAL STATE " + judge.broken + " times of " + judge.judged;
            else if (learn.refused(answer)) walk[0] = "WALK REFUSED";
            return ExactRun.Decide.UNKNOWN;
        };
        ExactReport report = run.run((long) (each * 1e9));
        nodes.addAndGet(report.nodes);
        if (walk[0] != null && lost[0] < 0) return walk[0];
        if (count) count(report.stopped ? "stopped by time" : report.unsupported ? "rules say unsupported, not compared" : !report.certain() ? "copy of the world too small, states compared" : report.open != null ? "open at " + (report.open.ticks() == last ? "the same length" : "fewer ticks") : "refused");
        if (report.unsupported) return null;
        String where = "tick " + lost[0] + " of " + last + " pass " + lost[1] + " of " + run.passes.size() + why[0];
        if (report.stopped && lost[0] < 0) return null;
        if (!back.isEmpty()) {
            String cut = pulled(c, path, plan(random), random);
            if (cut != null) return cut;
        }
        if (report.refused >= 0) return "REFUSED" + why[0] + ": " + (lost[0] < 0 ? "path never lost" : where);
        return lost[0] >= 0 ? "PATH LOST" + why[0] + ": " + where : null;
    }

    private String walled(ExactCase c, List<FastPlayer> path) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (FastPlayer p : path) {
            low = Math.min(low, p.posY);
            high = Math.max(high, p.posY);
        }
        double way = 0.0;
        for (int t = 1; t < path.size(); t++) {
            FastPlayer p = path.get(t);
            way += Math.hypot(p.posX - path.get(t - 1).posX, p.posZ - path.get(t - 1).posZ);
            if (t % 4 != 0 && t + 1 < path.size()) continue;
            double least = ExactWorldsEdge.between(c.worlds, path.get(0), p, way + 2.0, low - 2.0, high + 2.0, ExactWorldsEdge.CELLS[t / 4 % 2]);
            if (least > way + 1.0e-4) return "WALLED IN at tick " + t + " way " + way + " least " + least;
        }
        count("ways through walls checked");
        if (c.unseen().isEmpty()) count("edge of the world out of reach");
        return null;
    }

    private String waist(ExactCase c, List<List<ProofSearch.Entry>> open, List<FastPlayer> path, List<ExactLookAhead> ahead, long nanos) throws Exception {
        ExactRivalWaist waist = new ExactRivalWaist(c, ahead, () -> false, System.nanoTime() + Math.max(nanos, WAIST_LEAST));
        waist.truth = kept -> {
            for (int t = 0; t < path.size() - 1; t++) if (missing(path.get(t), kept.get(t)) != null) return false;
            return true;
        };
        if (Boolean.getBoolean("pkc.attack.debug")) waist.say = System.out::println;
        waist.decide(open, 1);
        count("waist parts with the path", waist.parts);
        count("waists");
        return waist.wrong;
    }

    private String tree(ExactCase c, List<List<ProofSearch.Entry>> open, List<FastPlayer> path, long nanos) throws Exception {
        ExactRival rival = new ExactRival(c);
        ExactRivalField field = rival.graph(open);
        if (rival.unsure) {
            count("trees unsure");
            return null;
        }
        ExactRivalTree tree = new ExactRivalTree(rival.places, nanos / 1.0e9);
        tree.lander = (states, places) -> false;
        if (Boolean.getBoolean("pkc.attack.debug")) tree.say = System.out::println;
        tree.truth = new double[path.size()][];
        for (int i = 0; i < tree.truth.length; i++) {
            FastPlayer p = path.get(i);
            tree.truth[i] = new double[] {p.posX - c.start.posX, p.posZ - c.start.posZ, p.motionX, p.motionZ, p.posY, p.motionY, p.onGround ? 1 : 0};
        }
        if (!tree.holds(field)) return "TREE LOST THE PATH after tick " + tree.deepest + " of " + (path.size() - 1);
        tree.probing = Boolean.getBoolean("pkc.attack.questions");
        tree.run(field, 1);
        if (tree.thin != null && !tree.holds(tree.thin)) return "TREE QUESTION CLOSED A REAL PLACE";
        if (tree.thin != null) count("trees with questions");
        count("trees");
        return tree.faults > 0 ? "TREE REFUSED A REAL STATE " + tree.faults + " times" : tree.refused() ? "TREE REFUSED" : null;
    }

    private String pulled(ExactCase c, List<FastPlayer> path, List<ExactRun.Pass> plan, Random random) throws Exception {
        ExactRun.Pass pass = plan.get(random.nextInt(plan.size()));
        if (pass.box) return null;
        ProofRules rules = c.rules();
        ProofSearch search = new ProofSearch(c::rules, c.reach, c.goal, c.horizon, 1, pass.sets, pass.near, true, (long) (each * 1e9), null);
        search.map = c.map;
        search.liquids = c.liquids;
        search.wide = ProofReach.WIDEST * pass.coarse;
        search.tiles = pass.tile == ProofTiles.LIMIT ? rules.tiles : new ProofTiles(rules.tiles, pass.tile);
        search.through = true;
        ProofSearch.Result r = search.run(c.first(rules, false, pass.paired, pass.shape));
        if (r.stopped) return null;
        for (int t = 0; t < r.layers.size(); t++) if (missing(path.get(t), r.layers.get(t)) != null) return "PATH LOST BEFORE THE PULL: tick " + t;
        java.lang.reflect.Constructor<?> made = Class.forName("de.legoshi.parkourcalc.core.fastsim." + back).getDeclaredConstructor(ProofRules.class, ProofSearch.Goal.class);
        made.setAccessible(true);
        Object puller = made.newInstance(c.rules(), c.goal);
        java.lang.reflect.Method tighten = puller.getClass().getDeclaredMethod("tighten", List.class, boolean.class);
        tighten.setAccessible(true);
        tighten.invoke(puller, r.layers, search.unsupported);
        for (int t = r.layers.size() - 1; t >= 0; t--) {
            List<ProofSearch.Entry> alive = new ArrayList<ProofSearch.Entry>();
            for (ProofSearch.Entry e : r.layers.get(t)) if (e.alive) alive.add(e);
            String found = missing(path.get(t), alive);
            if (found != null) return "PULLED AWAY" + found + ": " + (path.size() - 1 - t) + " ticks left, paired " + pass.paired + " sets " + pass.sets + (search.unsupported ? " unsupported" : "");
        }
        count("pulled back");
        return null;
    }

    private List<ExactRun.Pass> plan(Random random) {
        String[] plans = passes.isEmpty() ? PLANS : passes.split(";");
        List<ExactRun.Pass> out = new ArrayList<ExactRun.Pass>();
        for (String one : plans[random.nextInt(plans.length)].split(" ")) {
            String[] p = one.split(":");
            boolean box = p[0].startsWith("b");
            boolean paired = p[0].startsWith("p");
            out.add(new ExactRun.Pass(box, paired, Integer.parseInt(box || paired ? p[0].substring(1) : p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])));
        }
        return out;
    }

    private static void debug(ExactCase c, ProofTrail trail, ExactLearn learn, List<FastPlayer> path, int held) {
        FastPlayer a = path.get(held);
        FastPlayer q = path.get(held + 1);
        ProofSet point = ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ);
        System.out.println("DEBUG width " + (c.modes == null ? 0 : c.modes.width) + " trail holds it " + (held + 1 >= c.horizon ? "end" : trail.within(held + 1, q.posY, q.posY, q.motionY, q.motionY, q.onGround, point, null)));
        for (int t = held; t <= held + 1 && t < learn.layers.size(); t++) {
            FastPlayer p = path.get(t);
            for (ProofSearch.Entry e : learn.layers.get(t)) {
                if (missing(p, java.util.Collections.singletonList(e)) != null) continue;
                System.out.println("DEBUG layer " + t + " entry alive " + e.alive + " low " + e.low + " high " + e.high + " vy " + e.node.vy + " gait " + e.node.gait + " tile " + c.rules().tile(e.node) + " shape " + (e.shape != null));
            }
        }
        for (ExactLearn.Spot s : learn.spots.values()) {
            if (s == null || s.tick != held || Math.abs(s.y - a.posY) > 1.0e-9 || s.vy != a.motionY) continue;
            System.out.println("DEBUG spot gait " + s.gait + " tiles " + s.tiles.size() + " edges " + (s.edges == null ? -1 : s.edges.length));
            if (s.edges != null) for (ExactLearn.Edge e : s.edges) System.out.println("DEBUG   to " + (e.to == null ? "goal" : e.to.y + " " + e.to.vy + " " + e.to.ground + " " + e.to.gait) + " moves " + e.all.moves.length);
        }
    }

    private static String missing(FastPlayer q, Collection<ProofSearch.Entry> entries) {
        boolean height = false;
        boolean speed = false;
        boolean gait = false;
        for (ProofSearch.Entry e : entries) {
            if (e.node.ground != q.onGround || q.posY < e.low - 1.0e-9 || q.posY > e.high + 1.0e-9) continue;
            height = true;
            if (e.shape == null ? Math.abs(e.node.vy - q.motionY) > (ExactRun.ROUNDED ? 1.0e-9 : 0.0) : !e.shape.holds(q.posY, q.motionY, 1.0e-9)) continue;
            speed = true;
            if (!ExactGaitMatch.matches(e.node.gait, q)) continue;
            gait = true;
            if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, TOLERANCE)) return null;
        }
        return !height ? " no height" : !speed ? " no vertical speed" : !gait ? " no gait" : " outside every set";
    }

    private ExactAttackWitness shrink(ExactAttackWitness w, long choice, String kind) {
        ExactAttackWitness now = w;
        for (ExactAttackWitness next = now.later(); next != null && same(next, choice, kind); next = now.later()) now = next;
        if (now.changing() && same(now.still(), choice, kind)) now = now.still();
        for (int round = 0; round < 2; round++) {
            FastWorld world = now.times[0];
            for (int y = world.minY(); y <= world.maxY(); y++) {
                for (int x = world.minX(); x <= world.maxX(); x++) {
                    for (int z = world.minZ(); z <= world.maxZ(); z++) {
                        boolean there = false;
                        for (FastWorld t : now.times) there |= !t.at(x, y, z).has(BlockKind.AIR);
                        if (!there) continue;
                        ExactAttackWitness next = now.without(x, y, z);
                        if (same(next, choice, kind)) now = next;
                    }
                }
            }
        }
        return now;
    }

    private boolean same(ExactAttackWitness w, long choice, String kind) {
        if (!w.lands()) return false;
        String fault = tried(w, choice, false);
        return fault != null && kind(fault).equals(kind);
    }

    private synchronized void show(ExactAttackWitness w, String fault, long choice) {
        System.out.println("FAULT " + fault + " | " + w.label + " choice " + choice);
        List<FastPlayer> path = w.path();
        for (int t = 0; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            System.out.println("  " + t + " x " + q.posX + " y " + q.posY + " z " + q.posZ + " v " + q.motionX + " " + q.motionY + " " + q.motionZ + (q.onGround ? " g" : " a")
                    + (q.collidedHorizontally ? "c" : "") + (t < w.ticks() ? " keys " + names(w.keys[t]) + " yaw " + w.yaws[t] : ""));
        }
        w.label = w.label + " | " + fault;
        List<String> lines = w.lines();
        for (String line : lines) if (line.startsWith("BLOCK") || line.startsWith("TIME") || line.startsWith("GOAL")) System.out.println("  " + line);
        bank.addAll(lines);
    }

    static String names(int keys) {
        String names = "WSADJNR";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < names.length(); i++) if ((keys & 1 << i) != 0) out.append(names.charAt(i));
        return out.length() == 0 ? "-" : out.toString();
    }

    private void count(String name) {
        count(name, 1L);
    }

    private synchronized void count(String name, long more) {
        Long n = notes.get(name);
        notes.put(name, n == null ? more : n + more);
    }

    private synchronized void report() throws Exception {
        for (Map.Entry<String, Long> e : notes.entrySet()) System.out.println("COUNT " + e.getValue() + " " + e.getKey());
        for (Map.Entry<String, Integer> e : shown.entrySet()) System.out.println("FAULTS " + e.getValue() + " " + e.getKey());
        StringBuilder never = new StringBuilder();
        for (String name : ProofWalks.NAMES) if (events.get(name) == 0L) never.append(name).append("; ");
        System.out.println("NEVER SEEN " + never);
        System.out.println("TOTAL walks " + walks + " states " + states + " nodes " + nodes + " faults " + shown.size());
        String out = System.getProperty("pkc.attack.bank");
        if (out == null || bank.isEmpty()) return;
        Path file = Paths.get(out);
        Files.write(file, bank, StandardCharsets.UTF_8);
        System.out.println("BANK " + file);
    }
}
