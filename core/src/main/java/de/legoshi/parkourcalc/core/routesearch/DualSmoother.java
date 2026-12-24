package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class DualSmoother implements RouteSmoother {

    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.dual.share", "0.6"));
    private static final int KEPT = Integer.getInteger("pkc.dual.kept", 2);
    private static final int VARIANTS = Integer.getInteger("pkc.dual.variants", 40);
    private static final int FIRST = Integer.getInteger("pkc.dual.first", 3);
    private static final int EACH = Integer.getInteger("pkc.dual.each", 3);
    private static final double SPREADS = Double.parseDouble(System.getProperty("pkc.dual.spreads", "0.5"));
    private static final double FLIPS = Double.parseDouble(System.getProperty("pkc.dual.flips", "0.7"));
    private static final double GAIN = 0.97;
    private static final double OPENING = Double.parseDouble(System.getProperty("pkc.dual.opening", "0.5"));
    private static final boolean TOLD = Boolean.getBoolean("pkc.dual.told");

    private static final class Way {
        final PlanCalm.Result result;
        final double worth;

        Way(PlanCalm.Result result, double worth) {
            this.result = result;
            this.worth = worth;
        }
    }

    @Override
    public void smooth(Task task, Better better) {
        PlanCalm.Config config = new PlanCalm.Config();
        config.viaTick = task.viaTick;
        config.via = task.via;
        long until = (long) (SHARE * task.coreNanos);
        config.cancelled = () -> task.over() || task.spentNanos() > until;
        RouteTrend first = trend(task);
        first.start(task.keys(), task.yaws());
        List<PlanCalm.Site> sites = new ArrayList<PlanCalm.Site>();
        List<Way> ways = new ArrayList<Way>();
        for (RouteTrend.Variant variant : first.variants()) {
            if (sites.size() < VARIANTS && !config.cancelled.getAsBoolean()) {
                PlanCalm walker = PlanCalm.walker(task.world, task.worlds, task.origin(), task.goal, task.rect, config, variant.trace, variant.keys, variant.yaws, variant.loose);
                if (walker != null) {
                    PlanCalm.Site site = walker.site(variant.name);
                    if (site != null) {
                        sites.add(site);
                    }
                }
            }
        }
        java.util.Random random = new java.util.Random(5);
        java.util.Comparator<PlanCalm.Site> order = (a, b) -> Double.compare(a.hope(), b.hope());
        java.util.ArrayDeque<PlanCalm.Site> fresh = new java.util.ArrayDeque<PlanCalm.Site>(sites);
        sites.clear();
        long opened = (long) (OPENING * until);
        while (!(sites.isEmpty() && fresh.isEmpty()) && !config.cancelled.getAsBoolean()) {
            boolean opens = !fresh.isEmpty() && (sites.isEmpty() || task.spentNanos() < opened);
            PlanCalm.Site now;
            if (opens) {
                now = fresh.poll();
                sites.add(now);
            } else {
                sites.sort(order);
                now = sites.get((int) (sites.size() * Math.pow(random.nextDouble(), 3.0)));
            }
            now.wander(now.steps == 0 ? FIRST : EACH);
            lands(task, better, now, ways);
            boolean spreads = opens && now.name.startsWith("entry") && !now.name.endsWith("+");
            PlanCalm.Site next = spreads ? now.spread() : opens || random.nextDouble() >= SPREADS ? null : random.nextDouble() < FLIPS ? now.flip() : now.spread();
            if (next != null && spreads) {
                fresh.addFirst(next);
            } else if (next != null) {
                sites.add(next);
            }
        }
        ways.sort((a, b) -> Double.compare(a.worth, b.worth));
        if (TOLD) {
            StringBuilder told = new StringBuilder("RUNDUAL");
            sites.sort(order);
            for (PlanCalm.Site site : sites) {
                told.append(String.format(Locale.ROOT, " [%s room %.4f, %d steps %d repeats %d landed hope %.1f]", site.name, site.room, site.steps, site.repeats, site.landed, site.hope()));
            }
            told.append(sites.isEmpty() ? "" : sites.get(0).look() + " MISSES " + sites.get(0).told).append(" ways");
            for (Way way : ways) {
                told.append(String.format(Locale.ROOT, " %.2f", way.worth));
            }
            System.out.println(told + " at " + task.spentNanos() / 1000000L);
        }
        RouteTrend trend = trend(task);
        for (Way way : ways.subList(0, Math.min(KEPT, ways.size()))) {
            trend.start(way.result.keys, way.result.yaws);
        }
        if (ways.isEmpty()) {
            trend.start(task.keys(), task.yaws());
        }
        RouteTrend.Result out = trend.smooth(task.coreNanos - task.spentNanos(), task.threads);
        if (out != null) {
            better.take(out.keys, out.yaws);
        }
    }

    private static RouteTrend trend(Task task) {
        RouteTrend out = new RouteTrend(task.world, task.worlds, task.origin(), task.goal, task.rect, task::over);
        out.clock = task::spentNanos;
        out.via(task.viaTick, task.via);
        return out;
    }

    private static void lands(Task task, Better better, PlanCalm.Site walker, List<Way> ways) {
        double least = Double.MAX_VALUE;
        for (Way way : ways) {
            least = Math.min(least, way.worth);
        }
        if (walker.calmest() == Double.MAX_VALUE || walker.calmest() > GAIN * least) {
            return;
        }
        PlanCalm.Result result = walker.land();
        if (result != null && task.lands(result.keys, result.yaws)) {
            ways.add(new Way(result, task.worth(result.keys, result.yaws)));
            better.take(result.keys, result.yaws);
        }
    }
}
