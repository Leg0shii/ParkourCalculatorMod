package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.routesearch.RouteSearch;

import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class DepthBands {

    public interface Runner {
        long run(RouteSearch search, long nanos, int bandEnd);

        boolean stop();

        void band(int bandEnd, long startedNanos, String depths);
    }

    public static final class Result {
        public final RouteSearch[] lanes;
        public RouteSearch found;
        public int lane = -1;
        public final StringBuilder trail = new StringBuilder();

        Result(int n) {
            lanes = new RouteSearch[n];
        }
    }

    private DepthBands() {
    }

    public static int nextBand(int band, int firstBand, int maxTicks) {
        if (band >= maxTicks) return maxTicks;
        if (band >= 4 * firstBand) return maxTicks;
        return Math.min(maxTicks, band * 2);
    }

    public static Result run(List<Supplier<RouteSearch>> makers, int firstBand, int maxTicks, long slice,
                             LongSupplier untilDeadline, Runner runner) {
        int n = makers.size();
        Result r = new Result(n);
        long[] used = new long[n];
        int first = firstBand <= 0 ? maxTicks : Math.min(firstBand, maxTicks);
        int band = first;
        while (true) {
            long bandStart = System.nanoTime();
            boolean alive = false;
            for (int i = 0; i < n; i++) {
                if (runner.stop() || untilDeadline.getAsLong() <= 0L) {
                    runner.band(band, bandStart, depths(r.lanes));
                    return r;
                }
                RouteSearch m = r.lanes[i];
                if (m == null) {
                    m = makers.get(i).get();
                    r.lanes[i] = m;
                    if (m == null) continue;
                }
                if (m.status() != RouteSearch.Status.RUNNING) continue;
                long left = Math.min(slice - used[i], untilDeadline.getAsLong());
                if (left <= 0L) continue;
                if (m.depth() < band) {
                    long t = System.nanoTime();
                    long rested = runner.run(m, left, band);
                    used[i] += System.nanoTime() - t - rested;
                }
                if (m.status() == RouteSearch.Status.FOUND) {
                    r.found = m;
                    r.lane = i;
                    runner.band(band, bandStart, depths(r.lanes));
                    return r;
                }
                if (m.status() == RouteSearch.Status.RUNNING && used[i] < slice) alive = true;
            }
            String d = depths(r.lanes);
            runner.band(band, bandStart, d);
            r.trail.append(r.trail.length() == 0 ? "" : " ").append(band).append(':').append(d);
            if (!alive || band >= maxTicks) return r;
            band = nextBand(band, first, maxTicks);
        }
    }

    private static String depths(RouteSearch[] lanes) {
        StringBuilder sb = new StringBuilder();
        for (RouteSearch m : lanes) {
            if (sb.length() > 0) sb.append(',');
            if (m == null) {
                sb.append('-');
            } else {
                sb.append(m.depth());
                if (m.status() != RouteSearch.Status.RUNNING) sb.append(m.status().name().toLowerCase(Locale.ROOT).charAt(0));
            }
        }
        return sb.toString();
    }
}
