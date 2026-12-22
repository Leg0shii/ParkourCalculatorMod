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
            tc.quietShare = Double.parseDouble(System.getProperty("pkc.tails.quiet", String.valueOf(tc.quietShare)));
            tc.quietTicks = Long.getLong("pkc.tails.quietTicks", tc.quietTicks);
            TailSearch tails = new TailSearch(beam, start, base, p.timeline, p.goal, build, tc);
            if (r.rows != null) tails.shorterThan(r.rows.size());
            List<InputRow> had = null;
            boolean running = true;
            while (running && System.nanoTime() < end && beam.simTicks() < cap && (carryOn || r.rows == null)) {
                running = tails.advance();
                if (tails.best() == had) continue;
                had = tails.best();
                note.append(gain(p, r, had, spent + beam.simTicks() + tails.ticks(), tails.how(), width, began));
            }
            tails.close();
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
