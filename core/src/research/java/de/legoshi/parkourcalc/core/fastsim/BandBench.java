package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.DepthBands;
import de.legoshi.parkourcalc.core.RouteSearchController;
import de.legoshi.parkourcalc.core.routesearch.RouteLander;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Assume;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public class BandBench {

    @Test
    public void bench() throws Exception {
        String tasPath = System.getProperty("pkc.probe.tas");
        Assume.assumeTrue(tasPath != null && System.getProperty("pkc.suite.segments") != null);
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        String worldPath = System.getProperty("pkc.probe.world");
        FastWorld base = worldPath == null || worldPath.isEmpty() ? null : FastParityRun.loadWorld(Paths.get(worldPath));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        List<String> lines = Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8);
        final long budget = (long) (Double.parseDouble(System.getProperty("pkc.suite.seconds", "60")) * 1e9);
        final long slice = (long) (Double.parseDouble(System.getProperty("pkc.band.slice", "15")) * 1e9);
        int threads = Integer.getInteger("pkc.probe.threads", 4);
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.trim().split("\\s+");
            for (String bs : System.getProperty("pkc.band.list", "0,60").split(",")) {
                final int band = Integer.parseInt(bs.trim());
                final RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, f, threads);
                final RouteLander lander = new RouteLander(new WaveRoute(p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal,
                        p.field, new InputRow()).timeline(p.timeline), Integer.getInteger("pkc.suite.landers", 2));
                List<Supplier<RouteSearch>> makers = new ArrayList<Supplier<RouteSearch>>();
                for (int k = 0; k < RouteSearchController.portfolioSize(); k++) {
                    final int kk = k;
                    makers.add(() -> {
                        RouteSearchConfig b = RouteBenchSuite.baseConfig(p);
                        b.maxTicks = RouteSearchController.MAX_TICKS;
                        b.nearMisses = 200;
                        b.nearMissRadius = 0.5;
                        return p.search(p.start, p.startRow, RouteSearchController.memberConfig(b, kk));
                    });
                }
                final long t0 = System.nanoTime();
                final long end = t0 + budget;
                final double[] landedAt = {Double.NaN};
                DepthBands.Result r = DepthBands.run(makers, band, RouteSearchController.MAX_TICKS, slice,
                        () -> end - System.nanoTime(), new DepthBands.Runner() {
                            @Override
                            public long run(RouteSearch m, long nanos, int bandEnd) {
                                long stop = System.nanoTime() + nanos;
                                while (true) {
                                    long left = stop - System.nanoTime();
                                    if (left <= 0L || m.depth() >= bandEnd) break;
                                    m.run(Math.min(200_000_000L, left));
                                    lander.offer(m.nearMisses());
                                    if (lander.best() != null) {
                                        if (Double.isNaN(landedAt[0])) landedAt[0] = (System.nanoTime() - t0) / 1e9;
                                        break;
                                    }
                                    if (m.status() != RouteSearch.Status.RUNNING) break;
                                }
                                return 0L;
                            }

                            @Override
                            public boolean stop() {
                                return lander.best() != null;
                            }

                            @Override
                            public void band(int bandEnd, long startedNanos, String depths) {
                            }
                        });
                double at = (System.nanoTime() - t0) / 1e9;
                String how;
                int ticks;
                if (r.found != null) {
                    how = "p" + r.lane + " beam";
                    ticks = r.found.rows().size();
                } else if (lander.best() != null) {
                    how = "lander " + lander.note();
                    ticks = lander.best().size();
                    at = landedAt[0];
                } else {
                    how = "none";
                    ticks = -1;
                    at = Double.NaN;
                }
                for (RouteSearch m : r.lanes) if (m != null && m.status() == RouteSearch.Status.RUNNING) m.cancel();
                lander.close();
                System.out.println(String.format(Locale.ROOT, "BAND %-8s band %3d first %6.1f s ticks %4d | %s | bands %s", f[0], band, at, ticks,
                        how, r.trail));
            }
        }
    }
}
