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

    private static final double[] MARKS = {0.1, 0.2, 0.4, 0.8};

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
                int seeds = Integer.getInteger("pkc.calm.seeds", 9);
                double[] rates = new double[seeds];
                double[] early = new double[MARKS.length];
                long drafts = 0;
                double spent = 0.0;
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
                    drafts += r.drafts;
                    spent += took;
                    boolean valid = r.found && p.replays(wave.rows(r.keys, r.yaws));
                    rates[seed] = valid ? PlanCalm.rate(start.yaw, r.yaws) : 999.0;
                    out.append(String.format(Locale.ROOT, " %.0f(%.0f/%.0f/%.1f/p%.0f)", rates[seed], valid ? PlanCalmBench.most(start.yaw, r.yaws) : 0.0,
                            valid ? PlanCalmBench.sum(start.yaw, r.yaws) : 0.0, valid ? TurnSmooth.watch(start.yaw, r.yaws) : 0.0, valid ? pair(start.yaw, r.yaws) : 0.0));
                    for (int m = 0; seed > 0 && m < MARKS.length; m++) {
                        double at = 400.0;
                        for (PlanCalm.Result q = r; q != null; q = q.before) {
                            if (q.found && q.seconds <= MARKS[m]) {
                                at = q.cost;
                                break;
                            }
                        }
                        early[m] += at;
                    }
                    if (Boolean.getBoolean("pkc.calm.notes")) {
                        System.out.println("NOTE " + seed + String.format(Locale.ROOT, " %.2f s ", took) + r.note);
                    }
                    if (valid && Boolean.getBoolean("pkc.calm.every")) {
                        show(String.format(Locale.ROOT, "EACH %.0f", rates[seed]), r, start.yaw);
                    }
                    if (valid && (least == null || rates[seed] < PlanCalm.rate(start.yaw, least.yaws))) {
                        least = r;
                    }
                }
                double[] sorted = Arrays.copyOfRange(rates, 1, seeds);
                Arrays.sort(sorted);
                double mean = 0.0;
                for (double rate : sorted) {
                    mean += rate / sorted.length;
                }
                StringBuilder marks = new StringBuilder();
                for (int m = 0; m < MARKS.length; m++) {
                    marks.append(String.format(Locale.ROOT, " %.1f:%.0f", MARKS[m], early[m] / (seeds - 1)));
                }
                System.out.println(String.format(Locale.ROOT, "KEYS %-14s cold %.0f | mean %.0f median %.0f worst %.0f best %.0f | mean at%s | took %.2f s drafts %dk |%s", Paths.get(path).getFileName(),
                        rates[0], mean, sorted[(sorted.length - 1) / 2], sorted[sorted.length - 1], sorted[0], marks, spent / seeds, drafts / 1000 / seeds, out));
                if (least != null && Boolean.getBoolean("pkc.calm.show")) {
                    show("BEST", least, start.yaw);
                }
            }
        }
        return new RouteBenchSuite.Result();
    }

    private static double pair(float before, float[] yaws) {
        double out = 0.0;
        double last = 0.0;
        for (float yaw : yaws) {
            double d = Math.abs(PlanCalmBench.wrap(yaw - before));
            out = Math.max(out, Math.min(d, last));
            last = d;
            before = yaw;
        }
        return out;
    }

    private static void show(String name, PlanCalm.Result r, float before) {
        StringBuilder b = new StringBuilder(name);
        for (int t = 0; t < r.yaws.length; t++) {
            b.append(' ').append(PlanCalmBench.names(r.keys[t]).replace("R", "")).append(String.format(Locale.ROOT, "%+.0f", PlanCalmBench.wrap(r.yaws[t] - before)));
            before = r.yaws[t];
        }
        System.out.println(b);
    }
}
