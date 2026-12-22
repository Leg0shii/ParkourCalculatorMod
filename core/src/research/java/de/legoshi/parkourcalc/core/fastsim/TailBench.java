package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.TailSearch;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;

final class TailBench {

    private TailBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p, long budget) throws Exception {
        String stages = System.getProperty("pkc.tails.stages", "300:4500000,1000:10000000");
        boolean ranked = !"false".equals(System.getProperty("pkc.tails.ranked"));
        boolean carryOn = Boolean.getBoolean("pkc.tails.carryOn");
        RouteBenchSuite.Result r = new RouteBenchSuite.Result();
        long began = System.nanoTime();
        long end = began + budget;
        long spent = 0L;
        StringBuilder note = new StringBuilder();
        FastWorld base = p.timeline != null ? p.timeline[0] : p.world;
        WaveRoute build = new WaveRoute(base, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        for (String stage : stages.split(",")) {
            int width = Integer.parseInt(stage.split(":")[0]);
            long cap = Long.parseLong(stage.split(":")[1]);
            RouteSearchConfig c = RouteBenchSuite.baseConfig(p);
            c.beamWidth = width;
            c.landingValue = ranked;
            c.goalFunnel = ranked;
            if (c.nearMisses <= 0) c.nearMisses = 200;
            c.nearMissRadius = 0.5;
            RouteSearch beam = p.search(p.start, p.startRow, c);
            TailSearch.Config tc = new TailSearch.Config();
            tc.threads = p.threads;
            tc.headings = Integer.getInteger("pkc.tails.headings", tc.headings);
            tc.twoHopEvery = Integer.getInteger("pkc.tails.every", tc.twoHopEvery);
            tc.layerTries = Integer.getInteger("pkc.tails.tries", tc.layerTries);
            tc.layerShare = Double.parseDouble(System.getProperty("pkc.tails.share", String.valueOf(tc.layerShare)));
            TailSearch tails = new TailSearch(beam, start, base, p.timeline, p.goal, build, tc);
            List<InputRow> got = null;
            if (r.rows != null) tails.shorterThan(r.rows.size());
            while (System.nanoTime() < end && beam.simTicks() < cap && beam.status() == RouteSearch.Status.RUNNING
                    && (r.rows == null || beam.depth() + 1 < r.rows.size())) {
                if (tails.aim() && (r.rows == null || tails.best().size() < r.rows.size())) {
                    got = tails.best();
                    note.append(gain(p, r, got, spent + beam.simTicks() + tails.ticks(), tails.how(), width, began));
                    if (!carryOn) break;
                }
                beam.step(1L);
            }
            if (beam.status() == RouteSearch.Status.FOUND && (r.rows == null || beam.rows().size() < r.rows.size())) {
                note.append(gain(p, r, beam.rows(), spent + beam.simTicks() + tails.ticks(), "beam itself", width, began));
            }
            tails.close();
            beam.cancel();
            beam.run(1_000_000L);
            spent += beam.simTicks() + tails.ticks();
            note.append(String.format(Locale.ROOT, " | b%d depth %d %.2fM %s", width, beam.depth(), beam.simTicks() / 1e6, tails.note()));
            if (r.rows != null && !carryOn) break;
        }
        r.total = (System.nanoTime() - began) / 1e9;
        r.note = String.format(Locale.ROOT, "TAILS %s total %.2fM:%s", p.label, spent / 1e6, note);
        if (r.rows != null) {
            r.found = true;
            r.ticks = r.rows.size();
            r.best = r.first;
            r.valid = p.replays(r.rows);
        }
        return r;
    }

    private static String gain(RouteBenchSuite.Problem p, RouteBenchSuite.Result r, List<InputRow> rows, long sims, String how, int width,
                               long began) {
        boolean first = r.rows == null;
        if (first) r.first = (System.nanoTime() - began) / 1e9;
        r.rows = rows;
        return String.format(Locale.ROOT, " [%s%dt at %.2fM b%d %s%s]", first ? "FIRST " : "", rows.size(), sims / 1e6, width, how,
                p.replays(rows) ? "" : " INVALID");
    }
}
