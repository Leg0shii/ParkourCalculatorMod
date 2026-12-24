package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.ConvexCalm;
import de.legoshi.parkourcalc.core.routesearch.StyleBench;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

final class ConvexCalmBench {

    private ConvexCalmBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p, long budget) throws Exception {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        for (String name : System.getProperty("pkc.calm.in").split(",")) {
            List<String> lines = Files.readAllLines(Paths.get(name), StandardCharsets.UTF_8);
            int[] keys = new int[lines.size()];
            float[] yaws = new float[keys.length];
            for (int i = 0; i < keys.length; i++) {
                String[] f = lines.get(i).trim().split(" ");
                keys[i] = Integer.parseInt(f[0]);
                yaws[i] = Float.parseFloat(f[1]);
            }
            PlanCalmBench.unround(p, start, world, keys, yaws);
            show("RAW", p, start, world, keys, yaws, 0.0, 0.0);
            for (int run = 0; run < Integer.getInteger("pkc.calm.runs", 2); run++) {
                WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
                long cpu = StyleBench.cpu();
                long began = System.nanoTime();
                ConvexCalm.Result out = wave.convexCalm(keys, yaws, budget);
                double wall = (System.nanoTime() - began) / 1.0e9;
                double core = (StyleBench.cpu() - cpu) / 1.0e9;
                if (out == null) {
                    System.out.println("CALM nothing");
                    continue;
                }
                show("CALM", p, start, world, out.keys, out.yaws, wall, core);
            }
        }
        RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        res.valid = true;
        return res;
    }

    private static void show(String what, RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, int[] keys, float[] yaws, double wall, double core) {
        Movement189 movement = new Movement189(world);
        FastPlayer q = start.copy();
        double[] turns = new double[keys.length];
        StringBuilder told = new StringBuilder();
        ConvexScore.begin(q.yaw, q.posX, q.posZ);
        for (int i = 0; i < keys.length; i++) {
            turns[i] = Math.IEEEremainder(yaws[i] - (i == 0 ? start.yaw : yaws[i - 1]), 360.0);
            q.yaw = yaws[i];
            movement.world(p.timeline == null ? world : p.timeline[Math.min(i, p.timeline.length - 1)]);
            movement.tick(q, keys[i]);
            ConvexScore.tick(q.yaw, q.posX, q.posZ);
            told.append(String.format(Locale.ROOT, " %.1f%s", turns[i], PlanCalmBench.names(keys[i]).replace("R", "")));
        }
        System.out.printf(Locale.ROOT, "%s %s %d ticks SMOOTH %.2f STYLE %.2f lands %b wall %.2f core %.2f |%s%n", what, p.label, keys.length, ConvexScore.smooth(turns),
                ConvexScore.style(turns), PlanCalmBench.lands(p, start, world, keys, yaws), wall, core, told);
    }
}
