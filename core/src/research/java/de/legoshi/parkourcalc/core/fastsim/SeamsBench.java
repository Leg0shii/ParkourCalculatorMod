package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteChainSeams;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

final class SeamsBench {

    private SeamsBench() {
    }

    static RouteBenchSuite.Result run(final RouteBenchSuite.Problem p, final long budget) throws Exception {
        RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        List<String> lines = Files.readAllLines(Paths.get(System.getProperty("pkc.swap.route").replace("{label}", p.label)), StandardCharsets.UTF_8);
        int[] keys = new int[lines.size()];
        float[] yaws = new float[lines.size()];
        for (int i = 0; i < keys.length; i++) {
            int gap = lines.get(i).indexOf(' ');
            keys[i] = SwapBench.keys(lines.get(i).substring(0, gap));
            yaws[i] = Float.parseFloat(lines.get(i).substring(gap + 1));
        }
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        RouteChainSeams.Config c = new RouteChainSeams.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 1);
        c.firstWork = Long.getLong("pkc.seams.first", c.firstWork);
        c.shortest = Integer.getInteger("pkc.seams.shortest", c.shortest);
        c.longest = Integer.getInteger("pkc.seams.longest", c.longest);
        c.apart = Integer.getInteger("pkc.seams.apart", c.apart);
        c.quickTicks = Integer.getInteger("pkc.seams.quick", c.quickTicks);
        c.leastSlack = Integer.getInteger("pkc.seams.slack", c.leastSlack);
        c.floor = Double.parseDouble(System.getProperty("pkc.seams.floor", "" + c.floor));
        c.sized = Double.parseDouble(System.getProperty("pkc.seams.sized", "" + c.sized));
        c.trust = Double.parseDouble(System.getProperty("pkc.seams.trust", "" + c.trust));
        c.alike = Double.parseDouble(System.getProperty("pkc.seams.alike", "" + c.alike));
        c.shared = Double.parseDouble(System.getProperty("pkc.seams.shared", "" + c.shared));
        if (System.getProperty("pkc.seams.descents") != null) {
            c.descents = java.util.Arrays.stream(System.getProperty("pkc.seams.descents").split(",")).filter(t -> !t.isEmpty()).mapToDouble(Double::parseDouble).toArray();
        }
        c.cancelled = () -> System.nanoTime() - t0 > budget;
        c.onRoute = (k, y) -> steps.append(String.format(Locale.ROOT, " %d at %.1f s", k.length, (System.nanoTime() - t0) / 1e9));
        RouteChainSeams seams = new RouteChainSeams(w0, p.timeline, start, p.goal, c);
        for (String more : System.getProperty("pkc.seams.more", "").split(",")) {
            if (!more.isEmpty()) {
                List<String> text = Files.readAllLines(Paths.get(more), StandardCharsets.UTF_8);
                int[] k = new int[text.size()];
                float[] y = new float[text.size()];
                for (int i = 0; i < k.length; i++) {
                    int gap = text.get(i).indexOf(' ');
                    k[i] = SwapBench.keys(text.get(i).substring(0, gap));
                    y[i] = Float.parseFloat(text.get(i).substring(gap + 1));
                }
                seams.add(k, y);
            }
        }
        RouteChainSeams.Result hit = seams.improve(keys, yaws);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.rows = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
        res.found = res.rows != null;
        res.ticks = hit.keys.length;
        res.valid = res.found && p.replays(res.rows);
        res.note = String.format(Locale.ROOT, "from %d to %d%s valid %b work %.1fM%s", keys.length, hit.keys.length, steps, res.valid, hit.work / 1e6,
                Boolean.getBoolean("pkc.seams.note") ? " " + hit.note : "");
        String out = System.getProperty("pkc.swap.out");
        if (out != null && res.valid && hit.keys.length < keys.length) {
            SwapBench.save(Paths.get(out.replace("{label}", p.label) + "." + hit.keys.length), hit.keys, hit.yaws);
        }
        return res;
    }
}
