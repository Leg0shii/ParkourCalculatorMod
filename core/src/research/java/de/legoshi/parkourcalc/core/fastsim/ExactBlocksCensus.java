package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class ExactBlocksCensus {

    private ExactBlocksCensus() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, SaveFile> saves = new HashMap<String, SaveFile>();
        Map<String, FastWorld> bases = new HashMap<String, FastWorld>();
        Map<String, Integer> kinds = new TreeMap<String, Integer>();
        int most = Integer.parseInt(args[1]);
        Map<String, Integer> best = new HashMap<String, Integer>();
        if (args.length > 2) {
            for (String line : Files.readAllLines(Paths.get(args[2]), StandardCharsets.UTF_8)) {
                String[] f = line.split("\t");
                if (!line.startsWith("#") && f.length > 1 && f[1].matches("[0-9]+")) best.put(f[0], Integer.parseInt(f[1]));
            }
        }
        for (String line : Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (line.startsWith("#") || f.length < 5) continue;
            try {
                if (!saves.containsKey(f[2])) saves.put(f[2], SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(f[2])), StandardCharsets.UTF_8)));
                if (!bases.containsKey(f[3])) bases.put(f[3], FastParityRun.loadWorld(Paths.get(f[3])));
                List<FastParityRun.OverrideRow> overrides = f[4].endsWith("none.json") ? Collections.<FastParityRun.OverrideRow>emptyList() : FastParityRun.loadOverrides(f[4]);
                RouteBenchSuite.Problem p = RouteBenchSuite.problem(saves.get(f[2]), bases.get(f[3]), overrides, (f[0] + " " + f[1]).trim().split("\\s+"), 1);
                look(f[0], p, best.getOrDefault(f[0], p.target), most, kinds);
            } catch (Exception e) {
                System.out.println("CASE " + f[0] + " failed " + e);
            }
        }
        for (Map.Entry<String, Integer> e : kinds.entrySet()) System.out.println("KIND " + e.getKey() + " cases " + e.getValue());
    }

    private static void look(String name, RouteBenchSuite.Problem p, int target, int most, Map<String, Integer> kinds) {
        FastPlayer s = ((FastSimulator.State) p.start).player;
        AABB goal = p.goal.region();
        int horizon = target - 1;
        if (target < 0 || horizon > most) {
            System.out.println("CASE " + name + " ticks " + target + " skipped");
            return;
        }
        ExactWorlds worlds = new ExactWorlds(p.timeline, p.world, horizon);
        double way = 0.36 * horizon + 1.5;
        double gapX = ProofMain.gap(s.posX, goal.min.x, goal.max.x);
        double gapZ = ProofMain.gap(s.posZ, goal.min.z, goal.max.z);
        double margin = ExactCase.margin(way, gapX, gapZ);
        double[] region = ProofMain.region(s, goal, margin, Math.min(s.posY, goal.min.y) - 6.0, Math.max(s.posY, goal.min.y) + 5.0);
        Map<String, Integer> here = worlds.special(region);
        for (String id : worlds.ids(region)) kinds.merge(id, 1, Integer::sum);
        System.out.println("CASE " + name + " ticks " + target + " worlds " + worlds.all().size() + " changes " + worlds.changes(region) + " unseen " + worlds.unseen(region)
                + " far " + far(p, s, goal, horizon, worlds.unseen(region)) + " start " + (s.inWater ? "water " : "") + (s.inWeb ? "web " : "") + s.speed + "/" + s.slowness + "/" + s.jumpBoost + " " + here);
    }

    private static String far(RouteBenchSuite.Problem p, FastPlayer s, AABB goal, int horizon, String sides) {
        if (sides.isEmpty() || !Boolean.getBoolean("pkc.census.far")) return "-";
        long before = System.nanoTime();
        ExactCase c = new ExactCase(p.timeline, p.world, s, new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, goal.min.y, ExactCase.GOAL_TOLERANCE), horizon, true);
        return "touched '" + c.beyond + "' region '" + c.unseen() + "' " + (System.nanoTime() - before) / 1000000 + " ms";
    }
}
