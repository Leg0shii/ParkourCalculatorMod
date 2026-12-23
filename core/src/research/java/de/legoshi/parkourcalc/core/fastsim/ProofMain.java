package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public final class ProofMain {

    private ProofMain() {
    }

    static RouteBenchSuite.Problem load() throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        for (String line : Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            return RouteBenchSuite.problem(tas, base, overrides, line.trim().split("\\s+"), 1);
        }
        throw new IllegalArgumentException("no segment");
    }

    static double[] region(FastPlayer start, AABB goal, double margin, double low, double high) {
        return new double[] {
                Math.min(start.posX, goal.min.x) - margin, low, Math.min(start.posZ, goal.min.z) - margin,
                Math.max(start.posX, goal.max.x) + margin, high, Math.max(start.posZ, goal.max.z) + margin};
    }

    static double gap(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
    }

    static boolean goalHolds(AABB box, FastPlayer q) {
        return Math.abs(q.posY - box.min.y) <= ExactCase.GOAL_TOLERANCE && q.posX >= box.min.x && q.posX <= box.max.x && q.posZ >= box.min.z && q.posZ <= box.max.z;
    }

    static List<FastPlayer> route(RouteBenchSuite.Problem p, String file) throws Exception {
        FastPlayer q = ((FastSimulator.State) p.start).player.copy();
        Movement189 model = new Movement189(p.world);
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        out.add(q.copy());
        for (String line : Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.trim().split("\\s+");
            if (p.timeline != null) model.world(p.timeline[Math.min(out.size() - 1, p.timeline.length - 1)]);
            q.yaw = Float.parseFloat(f[1]);
            model.tick(q, Integer.parseInt(f[0]));
            out.add(q.copy());
        }
        return out;
    }

    static List<FastPlayer> path(RouteBenchSuite.Problem p, int ticks) {
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        out.add(sim.player().copy());
        for (int i = 0; i < ticks && i < p.reference.size(); i++) {
            InputRow row = p.reference.get(i);
            if (p.patches != null) sim.setBlockPatches(p.patches.at(p.startRow + i));
            sim.applyInput(row);
            sim.tick();
            out.add(sim.player().copy());
        }
        return out;
    }

    static ExactCase problem(RouteBenchSuite.Problem p, int horizon) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        double[] to = numbers("pkc.gate.goal");
        if (to != null) goal = new ProofSearch.Goal(to[1], to[2], to[3], to[4], to[0], ExactCase.GOAL_TOLERANCE);
        double[] from = numbers("pkc.gate.start");
        if (from != null) {
            if (!java.util.Arrays.asList("tree", "walk", "false").contains(System.getProperty("pkc.proof.decide"))) throw new IllegalArgumentException("a block top as start needs pkc.proof.decide=tree, walk or false");
            if (from.length != 3 && from.length != 4 && from.length != 6 && from.length != 21) throw new IllegalArgumentException("one speed, 16 of them or two ticks");
            ExactStart.top = from.length > 5 ? new ExactStart(from[0], from[1], from[2], from[3], from[4], Arrays.copyOfRange(from, 5, from.length))
                    : from.length == 4 ? new ExactStart(from[0], from[3], ExactGateChain.rises(System.getProperty("pkc.gate.sets"), (int) from[1], (int) from[2]).get(from[3]))
                    : new ExactStart(from[0], ExactGateChain.joined(System.getProperty("pkc.gate.sets"), (int) from[1], (int) from[2]));
            FastWorld world = p.timeline == null ? p.world : p.timeline[0];
            int whole = Integer.getInteger("pkc.gate.whole", 400);
            for (int i = 0; p.timeline != null && i <= Math.min(whole, p.timeline.length - 1); i++) {
                if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i + " of the whole route, the part has no fixed time");
            }
            if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
            ExactStart.top.stand(start);
            return new ExactCase(null, world, start, goal, horizon, !"false".equals(System.getProperty("pkc.proof.map")));
        }
        return new ExactCase(p.timeline, p.world, start, goal, horizon, !"false".equals(System.getProperty("pkc.proof.map")));
    }

    private static double[] numbers(String name) {
        String text = System.getProperty(name);
        if (text == null) return null;
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(parts[i]);
        return out;
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }

    private static final class Follow implements ProofSearch.Watch {
        private final List<FastPlayer> path;
        private final boolean arrives;
        private final boolean layers;
        private int lost = -1;
        private int passes;
        private int seen;

        Follow(List<FastPlayer> path, boolean arrives, boolean layers) {
            this.path = path;
            this.arrives = arrives;
            this.layers = layers;
        }

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (ExactHeightsCensus.ON) ExactHeightsCensus.layer(tick, entries);
            if (tick == 0) passes++;
            if (layers) levels(tick, entries);
            if (path == null || tick >= path.size() || lost >= 0 || passes > 1 && !arrives) return;
            seen++;
            FastPlayer q = path.get(tick);
            boolean height = false;
            for (ProofSearch.Entry e : entries) {
                if (e.shape == null ? q.posY < e.low || q.posY > e.high || Math.abs(e.node.vy - q.motionY) > (1.0e-9) : !e.shape.holds(q.posY, q.motionY, 1.0e-9)) continue;
                if (e.node.ground != q.onGround || !e.node.carries(q)) continue;
                height = true;
                if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-7)) return;
            }
            lost = tick;
            System.out.println("REFERENCE LOST at " + tick + (height ? " (height present) " : " (height missing) ") + q.describe());
        }

        private static void levels(int tick, Collection<ProofSearch.Entry> entries) {
            Set<String> vertical = new TreeSet<String>();
            Map<String, Integer> count = new TreeMap<String, Integer>();
            for (ProofSearch.Entry e : entries) {
                count.merge(String.format(Locale.ROOT, "%.0f%s", Math.floor(e.low), e.node.ground ? "g" : ""), 1, Integer::sum);
                vertical.add(String.format(Locale.ROOT, "%.3f..%.3f/%+.3f%s", e.low, e.high, e.node.vy, e.node.ground ? "g" : ""));
            }
            System.out.println("LEVELS " + tick + " " + count);
            String text = vertical.toString();
            System.out.println("LAYER " + tick + " nodes " + entries.size() + " vertical " + vertical.size() + " " + text.substring(0, Math.min(text.length(), 300)));
        }
    }

    private static void slice(FastWorld w, String[] at) {
        int[] n = new int[at.length];
        for (int i = 0; i < n.length; i++) n[i] = Integer.parseInt(at[i]);
        for (int y = n[1]; y >= n[0]; y--) {
            System.out.println("SLICE y " + y + " x " + n[2] + ".." + n[3] + " left to right, z down from " + n[4]);
            for (int z = n[4]; z <= n[5]; z++) {
                StringBuilder line = new StringBuilder("SLICE ");
                for (int x = n[2]; x <= n[3]; x++) {
                    BlockKind k = w.at(x, y, z);
                    double top = 0;
                    for (int i = 0; i < k.boxCount; i++) top = Math.max(top, k.boxes[6 * i + 4]);
                    line.append(k.boxCount == 0 ? '.' : k.boxCount == 1 && k.boxes[0] <= 0 && k.boxes[3] >= 1 && k.boxes[2] <= 0 && k.boxes[5] >= 1 ? top >= 1 ? '#' : '_' : 'o');
                }
                System.out.println(line);
            }
        }
    }

    private static void least(ExactCase c, List<FastPlayer> path, int target) {
        ProofSearch search = new ProofSearch(c::rules, c.reach, c.goal, c.horizon, 1, 1, 0.0, true, 0L, null);
        ExactBackField field = c.map == null || c.map.webbed() ? null : new ExactBackField(c);
        StringBuilder line = new StringBuilder("LEAST TICKS along the reference (remaining/bound):");
        for (int i = 0; i < path.size(); i++) {
            FastPlayer q = path.get(i);
            ProofNode at = new ProofNode(i, q.posY, q.motionY, q.onGround, 0, 0, ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ));
            int need = 0;
            while (need <= c.horizon && !search.alive(at, c.reach.ways(need, q.posY, q.motionY, q.onGround))) need++;
            line.append(' ').append(target - i).append('/').append(need);
            if (c.map == null) continue;
            need = 0;
            while (need <= c.horizon && !c.map.alive(at.set, q.posY, q.posY, q.motionY, q.onGround, need)) need++;
            line.append('/').append(need);
            if (field == null) continue;
            at.low = at.high = q.posY;
            need = 0;
            while (need <= c.horizon && field.dead(at, need)) need++;
            line.append('/').append(need);
            if (i % 8 == 0 && Boolean.getBoolean("pkc.proof.way")) System.out.println("WAY " + i + " at " + q.describe() + " in " + need + field.way(at, need));
        }
        System.out.println(line);
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = load();
        if (Boolean.getBoolean("pkc.proof.cold")) {
            cold(p);
            return;
        }
        int climb = Integer.getInteger("pkc.proof.climb", 0);
        for (int more = 0; more <= climb; more++) if (!ask(p, target + more, Integer.getInteger("pkc.proof.horizon", target - 1) + more, (long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "18")) * 1e9))) return;
    }

    private static ExactLearn below;
    private static int landed;
    private static int possible;
    private static ExactBackField field;
    private static final int SHARED = Integer.getInteger("pkc.proof.shared", 0);
    private static String edge = "";

    private static void cold(RouteBenchSuite.Problem p) throws Exception {
        long begin = System.nanoTime();
        double most = Double.parseDouble(System.getProperty("pkc.proof.coldSeconds", "100"));
        int refused = ExactCase.NEVER;
        edge = "";
        for (int far = 15; refused >= far; far += 15) {
            ExactCase c = problem(p, far);
            refused = c.least() - 1;
            if (edge.isEmpty()) edge = c.unseen();
        }
        int best = 0;
        int step = 3;
        int failed = ExactCase.NEVER;
        double usual = 0.0;
        double first = 0.0;
        double one = Double.parseDouble(System.getProperty("pkc.proof.seconds", "18"));
        while ((System.nanoTime() - begin) / 1e9 < most && (best == 0 || refused < best - 1)) {
            int half = failed == ExactCase.NEVER ? refused + step : (refused + failed) / 2;
            int horizon = best > 0 && failed >= best ? best - 1 : Math.max(refused + 1, best > 0 ? half : Math.min(refused + step, half));
            boolean look = horizon > refused + 1;
            long since = System.nanoTime();
            double left = most - (since - begin) / 1e9;
            landed = 0;
            possible = 0;
            boolean gone = ask(p, horizon + 1, horizon, (long) (Math.min(left, look ? 2.0 + 3.0 * usual : one) * 1e9));
            double seconds = (System.nanoTime() - since) / 1e9;
            if (gone) {
                refused = horizon;
                usual = seconds;
                step = seconds < 0.5 ? Math.min(12, 2 * step) : seconds < 2.0 ? 3 : seconds < 5.0 ? 2 : 1;
                continue;
            }
            refused = Math.max(refused, possible - 1);
            if (landed > 0) {
                best = landed;
                if (first == 0.0) first = (System.nanoTime() - begin) / 1e9;
            } else if (!look) {
                break;
            } else {
                failed = Math.min(failed, horizon);
            }
        }
        say("COLD %s %s length %d refused %d first %.1f seconds %.1f edge '%s'", p.label, best > 0 && refused == best - 1 ? "SOLVED" : best > 0 ? "found" : "open", best, refused, first, (System.nanoTime() - begin) / 1e9, edge);
    }

    private static boolean ask(RouteBenchSuite.Problem p, int target, int horizon, long nanos) throws Exception {
        ExactCase c = problem(p, horizon);
        FastPlayer start = c.start;
        ProofSearch.Goal goal = c.goal;
        if (System.getProperty("pkc.proof.slice") != null) slice(c.worlds.get(0), System.getProperty("pkc.proof.slice").split(","));
        if (c.map != null) {
            say("MAP pads %d useful %d slime %d least %d seconds %.1f", c.map.size(), c.map.useful().length, c.map.slimes(), c.least(), c.mapSeconds);
            if (Boolean.getBoolean("pkc.proof.pads")) System.out.print(c.map.describe());
        }
        say("CASE %s T %d horizon %d start %.4f %.4f %.4f v %.4f %.4f %.4f %s goal x %.4f..%.4f y %.4f z %.4f..%.4f reference %d",
                p.label, target, horizon, start.posX, start.posY, start.posZ, start.motionX, start.motionY, start.motionZ,
                start.onGround ? "g" : "a", goal.minX, goal.maxX, goal.y, goal.minZ, goal.maxZ, p.target);
        say("REGION margin %.2f length %.2f y %.3f..%.3f vertical states %.0f of %d worlds %d liquids %d setup %.1f s",
                c.margin, c.length, c.heights[0], c.heights[1], c.heights[2], c.reach.states(), c.worlds.size(), c.liquids == null ? 0 : c.liquids.size(), c.seconds);
        List<FastPlayer> path = System.getProperty("pkc.proof.route") != null ? route(p, System.getProperty("pkc.proof.route"))
                : Boolean.getBoolean("pkc.proof.reference") ? path(p, p.target) : null;
        FastPlayer end = path == null ? null : path.get(path.size() - 1);
        boolean arrives = path != null && path.size() - 1 <= horizon && end.onGround && goalHolds(p.goal.region(), end);
        if (path != null) say("PATH ticks %d reaches the goal in time %s", path.size() - 1, arrives);
        if (path != null) least(c, path, path.size() - 1);
        if (path != null && Boolean.getBoolean("pkc.proof.show")) for (int i = 0; i < path.size(); i++) System.out.println("WALK " + i + " " + path.get(i).describe());
        if (Boolean.getBoolean("pkc.proof.edge")) say("EDGE unseen '%s'", c.unseen());
        if (Boolean.getBoolean("pkc.proof.boundOnly")) return false;
        if (Boolean.getBoolean("pkc.proof.tube")) {
            follow(c, null, nanos);
            return false;
        }
        Follow watch = new Follow(path, arrives, Boolean.getBoolean("pkc.proof.layers"));
        ExactRun run = new ExactRun(c);
        run.watch = watch;
        run.say = System.out::println;
        if (SHARED > 0 && c.map != null) {
            if (field == null || field.horizon < horizon) field = new ExactBackField(problem(p, horizon + SHARED));
            run.field = field;
        }
        ExactDuel decide = "false".equals(System.getProperty("pkc.proof.decide")) ? null : new ExactDuel(c, () -> false, nanos, System.getProperty("pkc.proof.decide", ExactDuel.CHAIN));
        if (decide != null && decide.walk != null) decide.walk.say = System.out::println;
        if (decide != null && decide.tree != null) decide.tree.say = System.out::println;
        if (decide != null && decide.walk != null && path != null) decide.walk.before = learn -> {
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            System.out.println("HUNT known route followed to tick " + judge.follow(path));
        };
        if (decide != null) decide.below(below);
        run.decide = decide;
        double[] ban = numbers("pkc.gate.ban");
        if (ban != null) {
            run.gate = new ExactGate(goal);
            run.gate.banned = new ProofSearch.Goal(ban[1], ban[2], ban[3], ban[4], ban[0], ExactCase.GOAL_TOLERANCE);
        }
        for (String text : System.getProperty("pkc.gate.pins", "").split(";")) {
            if (text.isEmpty()) continue;
            String[] at = text.split(",");
            if (run.gate == null) run.gate = new ExactGate(goal);
            run.gate.pins.put(Integer.parseInt(at[0]), new ProofSearch.Goal(Double.parseDouble(at[2]), Double.parseDouble(at[3]), Double.parseDouble(at[4]), Double.parseDouble(at[5]), Double.parseDouble(at[1]), ExactCase.GOAL_TOLERANCE));
        }
        if (Boolean.getBoolean("pkc.gate.exact")) {
            if (run.gate == null) run.gate = new ExactGate(goal);
            run.gate.only = horizon;
        }
        double[] pin = numbers("pkc.gate.pin");
        if (pin != null) {
            if (run.gate == null) run.gate = new ExactGate(goal);
            run.gate.pinTick = (int) pin[0];
            run.gate.pinned = new ProofSearch.Goal(pin[2], pin[3], pin[4], pin[5], pin[1], ExactCase.GOAL_TOLERANCE);
        }
        String pins = System.getProperty("pkc.gate.pins");
        String heights = System.getProperty("pkc.gate.heights");
        if (run.gate == null && (pins != null || heights != null)) run.gate = new ExactGate(goal);
        if (pins != null) for (String one : pins.split(";")) {
            String[] v = one.split(":");
            run.gate.pins.put(Integer.parseInt(v[0]), new ProofSearch.Goal(Double.parseDouble(v[2]), Double.parseDouble(v[3]), Double.parseDouble(v[4]), Double.parseDouble(v[5]), Double.parseDouble(v[1]), ExactCase.GOAL_TOLERANCE));
        }
        if (heights != null) for (String one : heights.split(";")) {
            String[] v = one.split(":");
            run.gate.heights.put(Integer.parseInt(v[0]), new double[]{Double.parseDouble(v[1]), Double.parseDouble(v[2])});
        }
        ExactReport report = run.run(nanos);
        if (report.refused == horizon) say("EDGE unseen '%s'", c.unseen());
        if (decide != null) for (ExactLand.Move m : run.landed != null ? run.landed : decide.found()) System.out.println("ROW " + m.keys + " " + m.yaw);
        if (Boolean.getBoolean("pkc.proof.follow") && run.trail != null && report.open != null) {
            follow(c, run.trail, (long) (Double.parseDouble(System.getProperty("pkc.tube.seconds", "30")) * 1e9));
        }
        if (run.last != null && run.last.goal != null) {
            ProofRules rules = c.rules();
            List<String> chain = new ArrayList<String>();
            for (ProofSearch.Entry e = run.last.goal; e != null; e = e.parent) chain.add(0, ProofSearch.describe(e, rules));
            for (String line : chain) System.out.println(line);
        }
        String verdict = report.found ? "LANDED in " + (run.landed != null ? run.landed : decide.found()).size() : report.refused >= target - 1 ? "PROVED" : report.refused >= 0 ? "nothing up to " + horizon
                : report.open != null ? "OPEN goal possible at " + report.open.ticks() + (report.stopped ? " in the last full pass" : "")
                : run.last == null ? "OPEN parts left" : report.stopped ? "OPEN time out in layer " + run.last.reachedLayers : "UNSUPPORTED nothing up to " + horizon;
        say("RESULT %s T %d %s passes %d nodes %d made %d seconds %.2f setup %.2f unsupported %s%s%s", p.label, target, verdict, report.passes, report.nodes, report.made,
                report.seconds, c.seconds, report.unsupported, report.leftRegion ? " left region" : "",
                path == null ? "" : watch.lost < 0 ? " reference kept in " + watch.seen + " layers" : " REFERENCE LOST at " + watch.lost);
        if (decide != null) below = decide.last();
        if (report.found) landed = decide.found().size();
        if (report.open != null && !report.unsupported && !report.leftRegion) possible = report.open.ticks();
        if ((report.refused == horizon || possible > 0) && edge.isEmpty()) edge = c.unseen();
        return report.refused == horizon;
    }

    private static void follow(ExactCase c, ProofTrail trail, long nanos) {
        ProofTube tube = new ProofTube(c.worlds.get(0), c.reach, c.map, c.goal, c.horizon);
        tube.trail = trail;
        List<ProofTube.Step> chain = tube.run(c.start, Long.getLong("pkc.tube.seed", 1L), nanos);
        if (chain != null) for (ProofTube.Step s : chain) System.out.println("KEYS " + s.keys + " yaw " + s.at.yaw + " " + s.at.describe());
    }
}
