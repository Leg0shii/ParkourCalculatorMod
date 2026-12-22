package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class PlanKeysBench {

    private PlanKeysBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p) throws Exception {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        for (String path : System.getProperty("pkc.calm.in").split(",")) {
            List<String> lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
            int[] keys = new int[lines.size()];
            float[] yaws = new float[keys.length];
            for (int i = 0; i < keys.length; i++) {
                String[] f = lines.get(i).trim().split(" ");
                keys[i] = Integer.parseInt(f[0]);
                yaws[i] = Float.parseFloat(f[1]);
            }
            for (String ms : System.getProperty("pkc.calm.ms", "1200").split(",")) {
                int seeds = Integer.getInteger("pkc.calm.seeds", 5);
                double[] rates = new double[seeds];
                StringBuilder out = new StringBuilder();
                PlanCalm.Result least = null;
                for (int seed = 0; seed < seeds; seed++) {
                    PlanCalm.Config c = new PlanCalm.Config();
                    c.nanos = Long.parseLong(ms) * 1_000_000L;
                    c.threads = Integer.getInteger("pkc.calm.threads", 4);
                    c.seed = 1000L * seed;
                    WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
                    long began = System.nanoTime();
                    PlanCalm.Result r = wave.planCalm(keys, yaws, c);
                    double took = (System.nanoTime() - began) / 1e9;
                    boolean valid = r.found && p.replays(wave.rows(r.keys, r.yaws));
                    rates[seed] = valid ? PlanCalm.rate(start.yaw, r.yaws) : 999.0;
                    out.append(String.format(Locale.ROOT, " %.0f(%.0f/%.0f)", rates[seed], valid ? PlanCalmBench.most(start.yaw, r.yaws) : 0.0,
                            valid ? PlanCalmBench.sum(start.yaw, r.yaws) : 0.0));
                    if (Boolean.getBoolean("pkc.calm.notes")) {
                        System.out.println("NOTE " + seed + String.format(Locale.ROOT, " %.2f s ", took) + r.note);
                    }
                    if (valid && (least == null || rates[seed] < PlanCalm.rate(start.yaw, least.yaws))) {
                        least = r;
                    }
                }
                double[] sorted = rates.clone();
                Arrays.sort(sorted);
                System.out.println(String.format(Locale.ROOT, "KEYS %s %s ms: median %.0f worst %.0f best %.0f |%s", Paths.get(path).getFileName(), ms,
                        sorted[seeds / 2], sorted[seeds - 1], sorted[0], out));
                if (least != null && Boolean.getBoolean("pkc.calm.show")) {
                    StringBuilder b = new StringBuilder("BEST");
                    float before = start.yaw;
                    for (int t = 0; t < least.yaws.length; t++) {
                        b.append(' ').append(PlanCalmBench.names(least.keys[t]).replace("R", "")).append(String.format(Locale.ROOT, "%+.0f", PlanCalmBench.wrap(least.yaws[t] - before)));
                        before = least.yaws[t];
                    }
                    System.out.println(b);
                }
            }
        }
        return new RouteBenchSuite.Result();
    }
}
