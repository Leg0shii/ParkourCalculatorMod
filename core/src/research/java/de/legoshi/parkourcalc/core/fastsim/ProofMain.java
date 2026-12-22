package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ProofMain {

    private static final double GOAL_TOLERANCE = 1.0e-4;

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

    static List<FastWorld> worlds(RouteBenchSuite.Problem p, int ticks) {
        Set<FastWorld> seen = Collections.newSetFromMap(new IdentityHashMap<FastWorld, Boolean>());
        List<FastWorld> out = new ArrayList<FastWorld>();
        if (p.timeline == null) {
            out.add(p.world);
            return out;
        }
        for (int i = 0; i <= ticks && i < p.timeline.length; i++) {
            if (seen.add(p.timeline[i])) out.add(p.timeline[i]);
        }
        return out;
    }

    static double[] region(FastPlayer start, AABB goal, double margin, double low, double high) {
        return new double[] {
                Math.min(start.posX, goal.min.x) - margin, low, Math.min(start.posZ, goal.min.z) - margin,
                Math.max(start.posX, goal.max.x) + margin, high, Math.max(start.posZ, goal.max.z) + margin};
    }

    static boolean goalHolds(AABB box, FastPlayer q) {
        return Math.abs(q.posY - box.min.y) <= GOAL_TOLERANCE && q.posX >= box.min.x && q.posX <= box.max.x && q.posZ >= box.min.z && q.posZ <= box.max.z;
    }

    static double gap(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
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

    private static ProofSearch search(RouteBenchSuite.Problem p, FastWorld[] timeline, double[] region, FastPlayer start, ProofReach reach, ProofSearch.Goal goal,
                                      int horizon, int sets, double near, long deadline, ProofSearch.Watch watch) {
        return new ProofSearch(() -> new ProofRules(timeline, p.world, region, start), reach, goal, horizon, Integer.getInteger("pkc.proof.threads", 2), sets, near,
                !"false".equals(System.getProperty("pkc.proof.prune")), deadline - System.nanoTime(), watch);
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

    static double margin(double length, double gapX, double gapZ) {
        double x = Math.sqrt(Math.max(0.0, length * length - gapZ * gapZ)) - gapX;
        double z = Math.sqrt(Math.max(0.0, length * length - gapX * gapX)) - gapZ;
        return Math.max(0.0, Math.max(x, z)) / 2.0 + 1.0;
    }

    public static void main(String[] args) throws Exception {
        final int target = Integer.parseInt(args[0]);
        long loaded = System.nanoTime();
        final RouteBenchSuite.Problem p = load();
        final FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        int horizon = Integer.getInteger("pkc.proof.horizon", target - 1);
        List<FastWorld> worlds = worlds(p, horizon + 1);
        FastWorld any = worlds.get(0);
        double speed = Math.hypot(start.motionX, start.motionZ);
        double gapX = gap(start.posX, box.min.x, box.max.x);
        double gapZ = gap(start.posZ, box.min.z, box.max.z);
        double low = Math.max(any.minY(), Math.min(start.posY, box.min.y) - 0.6 * horizon - 2.0);
        double high = Math.min(any.maxY(), Math.max(start.posY, box.max.y) + 0.6 * horizon + 3.0);
        double[] wide = region(start, box, 0.3 * horizon, low, high);
        double length = new ProofReach(worlds, wide, box.min.y, GOAL_TOLERANCE, 0).farthest(horizon, speed);
        double margin = margin(length, gapX, gapZ);
        wide = region(start, box, margin, low, high);
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, GOAL_TOLERANCE);
        ProofMap map = null;
        double mapped = 0.0;
        if (!"false".equals(System.getProperty("pkc.proof.map"))) {
            long before = System.nanoTime();
            map = new ProofMap(worlds, wide, goal, start);
            map.limit(horizon, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0,
                    ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ)));
            int least = map.useful().length == 0 ? -1 : horizon;
            for (ProofMap.Pad pad : map.useful()) least = Math.min(least, pad.fromStart + pad.toGoal);
            double[] b = map.bounds();
            mapped = (System.nanoTime() - before) / 1e9;
            System.out.println(String.format(Locale.ROOT, "MAP pads %d useful %d slime %d least %d x %.1f..%.1f y %.2f..%.2f z %.1f..%.1f seconds %.1f",
                    map.size(), map.useful().length, map.slimes(), least, b[0], b[3], b[1], b[4], b[2], b[5], mapped));
        }
        if (map != null && Boolean.getBoolean("pkc.proof.pads")) System.out.print(map.describe());
        ProofReach reach = new ProofReach(worlds, wide, box.min.y, GOAL_TOLERANCE, target + 1, map);
        long built = System.nanoTime();
        if (Boolean.getBoolean("pkc.proof.reachOnly")) {
            for (int t = 5; t <= horizon; t += 5) {
                reach.ways(t, start.posY, start.motionY, start.onGround);
                System.out.println("WAYS " + t + " " + reach.kinds() + " " + (System.nanoTime() - built) / 1000000 + " ms");
            }
        }
        double[] heights = reach.heights(horizon, start.posY, start.motionY, start.onGround);
        ProofLiquids liquids = new ProofLiquids(worlds, wide, goal, reach, start, horizon, map == null || map.slimes() > 0);
        double bottom = liquids.size() > 0 ? Math.min(heights[0], low) : heights[0];
        final double[] region = region(start, box, margin, Math.floor(bottom) - 2.0, Math.ceil(heights[1]) + 3.0);
        System.out.println(String.format(Locale.ROOT, "CASE %s T %d horizon %d start %.4f %.4f %.4f v %.4f %.4f %.4f %s goal x %.4f..%.4f y %.4f z %.4f..%.4f reference %d",
                p.label, target, horizon, start.posX, start.posY, start.posZ, start.motionX, start.motionY, start.motionZ,
                start.onGround ? "g" : "a", box.min.x, box.max.x, box.min.y, box.min.z, box.max.z, p.target));
        System.out.println(String.format(Locale.ROOT, "REGION margin %.2f length %.2f distance %.2f y %.3f..%.3f vertical states %.0f of %d worlds %d load %.1f s reach %.1f s",
                margin, length, Math.hypot(gapX, gapZ), heights[0], heights[1], heights[2], reach.states(), worlds.size(), (built - loaded) / 1e9, (System.nanoTime() - built) / 1e9));
        final List<FastPlayer> path = System.getProperty("pkc.proof.route") != null ? route(p, System.getProperty("pkc.proof.route"))
                : Boolean.getBoolean("pkc.proof.reference") ? path(p, p.target) : null;
        final boolean arrives = path != null && path.size() - 1 <= horizon && path.get(path.size() - 1).onGround
                && goalHolds(box, path.get(path.size() - 1));
        if (path != null) System.out.println("PATH ticks " + (path.size() - 1) + " reaches the goal in time " + arrives);
        final boolean layers = Boolean.getBoolean("pkc.proof.layers");
        final int[] lost = {-1};
        final int[] seen = {0, 0};
        ProofSearch.Watch watch = new ProofSearch.Watch() {
            @Override
            public void layer(int tick, Collection<ProofSearch.Entry> entries) {
                if (tick == 0) seen[0]++;
                if (layers) {
                    Set<String> vertical = new java.util.TreeSet<String>();
                    java.util.Map<String, Integer> count = new java.util.TreeMap<String, Integer>();
                    for (ProofSearch.Entry e : entries) count.merge(String.format(Locale.ROOT, "%.0f%s", Math.floor(e.low), e.node.ground ? "g" : ""), 1, Integer::sum);
                    System.out.println("LEVELS " + tick + " " + count);
                    for (ProofSearch.Entry e : entries) vertical.add(String.format(Locale.ROOT, "%.3f..%.3f/%+.3f%s", e.low, e.high, e.node.vy, e.node.ground ? "g" : ""));
                    String text = vertical.toString();
                    System.out.println("LAYER " + tick + " nodes " + entries.size() + " vertical " + vertical.size() + " "
                            + text.substring(0, Math.min(text.length(), 300)));
                }
                if (path == null || tick >= path.size() || lost[0] >= 0 || seen[0] > 1 && !arrives) return;
                seen[1]++;
                FastPlayer q = path.get(tick);
                boolean height = false;
                for (ProofSearch.Entry e : entries) {
                    if (q.posY < e.low || q.posY > e.high || e.node.vy != q.motionY || e.node.ground != q.onGround || !e.node.carries(q)) continue;
                    height = true;
                    if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-7)) return;
                }
                lost[0] = tick;
                System.out.println("REFERENCE LOST at " + tick + (height ? " (height present) " : " (height missing) ") + q.describe());
            }
        };
        final RouteBenchSuite.Problem problem = p;
        final FastWorld[] timeline = p.timeline == null ? null : java.util.Arrays.copyOf(p.timeline, Math.min(p.timeline.length, horizon + 1));
        final long deadline = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "18")) * 1e9);
        ProofSearch search = search(p, timeline, region, start, reach, goal, horizon, 1, 0.02, deadline, watch);
        search.map = map;
        if (liquids.size() > 0) {
            search.liquids = liquids;
            System.out.println("LIQUIDS " + liquids.size());
        }
        if (path != null) {
            StringBuilder line = new StringBuilder("LEAST TICKS along the reference (remaining/bound):");
            for (int i = 0; i < path.size(); i++) {
                FastPlayer q = path.get(i);
                ProofNode at = new ProofNode(i, q.posY, q.motionY, q.onGround, 0, 0, ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ));
                int need = 0;
                while (need <= target && !search.alive(at, reach.ways(need, q.posY, q.motionY, q.onGround))) need++;
                line.append(' ').append(p.target - i).append('/').append(need);
                if (map == null) continue;
                need = 0;
                while (need <= horizon && !map.alive(at.set, q.posY, q.posY, q.motionY, q.onGround, need)) need++;
                line.append('/').append(need);
            }
            System.out.println(line);
        }
        if (Boolean.getBoolean("pkc.proof.boundOnly")) return;
        if (Boolean.getBoolean("pkc.proof.tube")) {
            List<ProofTube.Step> chain = new ProofTube(any, reach, map, goal, horizon).run(start, Long.getLong("pkc.tube.seed", 1L),
                    (long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "18")) * 1e9));
            if (chain == null) return;
            for (ProofTube.Step s : chain) System.out.println("KEYS " + s.keys + " yaw " + s.at.yaw + " " + s.at.describe());
            return;
        }
        ProofRules rules = new ProofRules(timeline, p.world, region, start);
        ProofSet point = ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ);
        if (layers) System.out.println("LINES x " + java.util.Arrays.toString(rules.linesX.at) + "\nLINES z " + java.util.Arrays.toString(rules.linesZ.at));
        String[] passes = System.getProperty("pkc.proof.sets", "0,1,4,16,64").split(",");
        String[] nears = System.getProperty("pkc.proof.near", "0.02,0.02,0.01,0.004,0.001").split(",");
        String[] wides = System.getProperty("pkc.proof.coarse", "4,1").split(",");
        String[] sizes = System.getProperty("pkc.proof.tiles", "2,2,2,1,1").split(",");
        ProofSearch.Result r = null;
        ProofTrail trail = null;
        int full = -1;
        int ran = 0;
        ProofTiles tiles = null;
        long nodes = 0;
        long made = 0;
        double seconds = 0.0;
        for (int i = 0; i < passes.length; i++) {
            ProofSearch next = search(p, timeline, region, start, reach, goal, horizon, Math.max(1, Integer.parseInt(passes[i])), Double.parseDouble(nears[Math.min(i, nears.length - 1)]), deadline, watch);
            next.map = map;
            next.liquids = search.liquids;
            next.trail = trail;
            double size = Double.parseDouble(sizes[Math.min(i, sizes.length - 1)]);
            if (tiles == null) tiles = rules.tiles;
            next.tiles = size == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, size);
            next.wide = ProofReach.WIDEST * Double.parseDouble(wides[Math.min(i, wides.length - 1)]);
            next.through = i + 1 < passes.length;
            search = next;
            r = search.run(new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start), passes[i].equals("0") ? ProofBox.at(start.posX, start.posZ, start.motionX, start.motionZ) : point.copy(), null));
            ran++;
            nodes += r.nodes;
            made += r.made;
            seconds += r.seconds;
            System.out.println(String.format(Locale.ROOT, "PASS sets %s first %d stopped %s nodes %d made %d joins %d pruned %d seconds %.2f partitions %d layers %s", passes[i], r.goalTick, r.stopped,
                    r.nodes, r.made, r.joins, r.pruned, r.seconds, tiles.partitions(), r.perLayer));
            if (!r.stopped) full = r.goalTick;
            if (r.stopped || r.goalTick < 0 && !search.unsupported && !search.leftRegion || r.goalTick >= target || !next.through) break;
            trail = new ProofTrail(r.layers);
            r.layers.clear();
            System.out.println("KEPT " + trail.kept);
        }
        if (Boolean.getBoolean("pkc.proof.follow") && trail != null && r.goalTick >= 0) {
            ProofTube tube = new ProofTube(any, reach, map, goal, horizon);
            tube.trail = trail;
            List<ProofTube.Step> chain = tube.run(start, Long.getLong("pkc.tube.seed", 1L), (long) (Double.parseDouble(System.getProperty("pkc.tube.seconds", "30")) * 1e9));
            if (chain != null) for (ProofTube.Step s : chain) System.out.println("KEYS " + s.keys + " yaw " + s.at.yaw + " " + s.at.describe());
        }
        r.nodes = nodes;
        r.made = made;
        r.seconds = seconds;
        if (r.goal != null) {
            List<String> chain = new ArrayList<String>();
            for (ProofSearch.Entry e = r.goal; e != null; e = e.parent) chain.add(0, ProofSearch.describe(e, rules));
            for (String line : chain) System.out.println(line);
        }
        boolean unsupported = search.unsupported || search.leftRegion || start.speed != 0 || start.slowness != 0 || start.jumpBoost != 0;
        String verdict = r.stopped && full >= 0 && full < target ? "OPEN goal possible at " + full + " in the last full pass" : r.stopped ? "OPEN time out in layer " + r.reachedLayers : r.goalTick >= 0 && r.goalTick < target ? "OPEN goal possible at " + r.goalTick
                : horizon < target - 1 ? "nothing up to " + horizon : unsupported ? "UNSUPPORTED nothing up to " + (target - 1) : "PROVED";
        System.out.println(String.format(Locale.ROOT, "RESULT %s T %d first %s %s nodes %d made %d joins %d pruned %d parts %d seconds %.2f unsupported %s%s%s passes %d",
                p.label, target, r.goalTick < 0 ? ">" + (r.stopped ? r.reachedLayers : horizon) : String.valueOf(r.goalTick), verdict, r.nodes, r.made, r.joins, r.pruned, r.doubled,
                r.seconds, unsupported, search.leftRegion ? " left region" : "", path == null ? "" : lost[0] < 0 ? " reference kept in " + seen[1] + " layers" : " REFERENCE LOST at " + lost[0], ran));
    }
}
