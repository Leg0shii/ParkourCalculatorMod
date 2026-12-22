package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteJointProbe;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public final class RouteJointBench {

    private RouteJointBench() {
    }

    public static void main(String[] args) throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        String[] f = Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8).get(0).trim().split("\\s+");
        RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, f, 1);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        java.util.List<int[]> allKeys = new java.util.ArrayList<int[]>();
        java.util.List<float[]> allYaws = new java.util.ArrayList<float[]>();
        for (int i = 2; i < args.length; i++) {
            List<String> lines = Files.readAllLines(Paths.get(args[i]), StandardCharsets.UTF_8);
            int[] keys = new int[lines.size()];
            float[] yaws = new float[keys.length];
            for (int t = 0; t < keys.length; t++) {
                int gap = lines.get(t).indexOf(' ');
                keys[t] = SwapBench.keys(lines.get(t).substring(0, gap));
                yaws[t] = Float.parseFloat(lines.get(t).substring(gap + 1));
            }
            allKeys.add(keys);
            allYaws.add(yaws);
            if (args[0].equals("pool")) {
                continue;
            }
            new RouteJointProbe(world, p.timeline, start, p.goal, keys, yaws, (k, y) -> SwapBench.save(Paths.get(System.getProperty("pkc.joint.out", "/tmp/joint/out") + "." + p.label + "." + k.length), k, y)).run(args[0]);
        }
        if (args[0].equals("pool")) {
            RouteJointProbe.pool(world, p.timeline, start, p.goal, allKeys, allYaws, (k, y) -> SwapBench.save(Paths.get(System.getProperty("pkc.joint.out", "/tmp/joint/out") + "." + p.label + "." + k.length), k, y));
        }
    }
}
