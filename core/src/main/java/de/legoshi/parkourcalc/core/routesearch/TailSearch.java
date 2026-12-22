package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class TailSearch {

    public static final class Config {
        public int threads = 1;
        public int headings = 16;
        public int twoHopEvery = 4;
        public int twoHopStates = 250;
        public int oneHopTicks = 40;
        public int twoHopTicks = 60;
        public int layerTries = 400;
        public int maxTicks = 200;
        public double layerShare = 1.0;
        public long layerFloor = 30_000L;
        public double quietShare = 0.25;
        public long quietTicks = 200_000L;
        public double maxMiss = 0.35;
        public Consumer<List<InputRow>> onRoute;
        public BooleanSupplier cancelled = new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return false;
            }
        };
    }

    private static final int ONE_HOP_BLOCK = 32;
    private static final int TWO_HOP_BLOCK = 4;
    private static final ThreadFactory DAEMON = new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "pkc-route-tails");
            t.setDaemon(true);
            return t;
        }
    };
    private static final int LIMIT_KEY = 1 << 12;

    private final RouteSearch beam;
    private final WaveRoute build;
    private final Config config;
    private final FastPlayer start;
    private final List<TailAim> aims = new ArrayList<TailAim>();
    private final ModelLander lander;
    private final boolean covered;
    private final PriorityQueue<Try> queue = new PriorityQueue<Try>();
    private final Set<Long> seen = new HashSet<Long>();
    private ExecutorService pool;
    private int aimedDepth = -1;
    private long beamTicks;
    private long credit;
    private long lastOfferAt;
    private long oneHopWork;
    private long twoHopWork;
    private long aimNanos;
    private long landNanos;
    private int tries;
    private int order;
    private int ceiling;
    private List<InputRow> best;
    private String how = "";

    public TailSearch(RouteSearch beam, FastPlayer start, FastWorld world, FastWorld[] timeline, RouteGoal goal, WaveRoute build,
                      Config config) {
        this.beam = beam;
        this.start = start;
        this.build = build;
        this.config = config;
        this.ceiling = config.maxTicks;
        AABB region = goal.region();
        this.covered = !Double.isInfinite(region.min.y) && !Double.isInfinite(region.min.x) && !Double.isInfinite(region.max.x)
                && !Double.isInfinite(region.min.z) && !Double.isInfinite(region.max.z);
        if (covered) {
            for (int i = 0; i < Math.max(1, config.threads); i++) aims.add(new TailAim(world, timeline, region));
        }
        this.lander = new ModelLander(world, timeline, region.min.x, region.max.x, region.min.z, region.max.z, region.min.y);
    }

    public boolean covered() {
        return covered;
    }

    public List<InputRow> best() {
        return best;
    }

    public String how() {
        return how;
    }

    public long ticks() {
        return oneHopWork + twoHopWork + lander.ticks();
    }

    public String note() {
        return String.format(Locale.ROOT, "tails %.2fM one hop, %.2fM two hops, %.2fM model, %d tries, aim %.2f s, model %.2f s",
                oneHopWork / 1e6, twoHopWork / 1e6, lander.ticks() / 1e6, tries, aimNanos / 1e9, landNanos / 1e9);
    }

    public boolean aim() {
        int depth = beam.depth();
        if (!covered || depth == aimedDepth || beam.status() != RouteSearch.Status.RUNNING || depth + 1 >= bound()) return false;
        aimedDepth = depth;
        List<InputRow> had = best;
        double share = oneHopWork + twoHopWork - lastOfferAt > config.quietTicks ? config.quietShare : config.layerShare;
        credit = Math.min(0L, credit) + (long) (share * Math.max(config.layerFloor, beam.simTicks() - beamTicks));
        beamTicks = beam.simTicks();
        long began = System.nanoTime();
        FastPlayer[] states = states(depth);
        oneHopWork += shoot(states, depth, false);
        twoHopWork += shoot(states, depth, true);
        for (RouteSearch.NearMiss m : beam.nearMisses()) {
            if (m.rows != null && !m.rows.isEmpty()) offer(new Try(m.rows, null, m.distance, m.ticks, order, "beam"));
        }
        long aimed = System.nanoTime();
        aimNanos += aimed - began;
        land(config.layerTries);
        landNanos += System.nanoTime() - aimed;
        return best != had;
    }

    public RouteSearch beam() {
        return beam;
    }

    public boolean advance() {
        if (beam.status() != RouteSearch.Status.RUNNING || beam.depth() + 1 >= bound()) return false;
        aim();
        if (beam.step(1L) == RouteSearch.Status.FOUND) publish(beam.rows(), "the beam itself");
        return beam.status() == RouteSearch.Status.RUNNING;
    }

    public void close() {
        if (pool != null) pool.shutdownNow();
        pool = null;
        if (beam.status() == RouteSearch.Status.RUNNING) {
            beam.cancel();
            beam.run(1_000_000L);
        }
    }

    private void publish(List<InputRow> rows, String from) {
        if (rows == null || rows.size() >= bound() || !build.lands(rows)) return;
        best = rows;
        how = from;
        if (config.onRoute != null) config.onRoute.accept(rows);
    }

    public void shorterThan(int ticks) {
        ceiling = Math.min(ceiling, ticks);
    }

    private int bound() {
        return best == null ? ceiling : Math.min(ceiling, best.size());
    }

    private FastPlayer[] states(int depth) {
        FastPlayer[] out = new FastPlayer[beam.layerStates()];
        for (int i = 0; i < out.length; i++) out[i] = depth == 0 ? start : beam.layerPlayer(i);
        return out;
    }

    private long shoot(FastPlayer[] states, int depth, boolean twoHops) {
        int size = twoHops ? TWO_HOP_BLOCK : ONE_HOP_BLOCK;
        int stride = twoHops ? config.twoHopEvery : 1;
        int count = (states.length + stride - 1) / stride;
        if (twoHops) count = Math.min(count, config.twoHopStates);
        long spent = 0L;
        for (int from = 0; from < count && credit > 0L && !config.cancelled.getAsBoolean(); from += size) {
            int to = Math.min(count, from + size);
            TailAim.Tail[] tails = new TailAim.Tail[to - from];
            long work = block(states, tails, from, stride, depth, twoHops);
            spent += work;
            credit -= work;
            boolean near = false;
            for (int i = 0; i < tails.length; i++) {
                TailAim.Tail t = tails[i];
                if (t == null || t.miss > config.maxMiss) continue;
                near = true;
                List<InputRow> prefix = depth == 0 ? Collections.<InputRow>emptyList() : beam.layerRows((from + i) * stride);
                offer(new Try(prefix, t, t.miss, depth + t.ticks, order, (twoHops ? "two hops" : "one hop") + " from rank " + (from + i) * stride));
                if (best == null && t.landed()) land(1);
            }
            if (near) lastOfferAt = oneHopWork + twoHopWork + spent;
        }
        return spent;
    }

    private long block(final FastPlayer[] states, final TailAim.Tail[] tails, final int from, final int stride, final int depth,
                       final boolean twoHops) {
        long before = aimTicks();
        final int crew = aims.size();
        if (crew == 1) {
            shootShare(states, tails, from, stride, depth, twoHops, 0, 1);
        } else {
            if (pool == null) pool = Executors.newFixedThreadPool(crew, DAEMON);
            List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
            for (int k = 0; k < crew; k++) {
                final int share = k;
                tasks.add(new Callable<Void>() {
                    @Override
                    public Void call() {
                        shootShare(states, tails, from, stride, depth, twoHops, share, crew);
                        return null;
                    }
                });
            }
            try {
                for (Future<Void> f : pool.invokeAll(tasks)) f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IllegalStateException(e.getCause());
            }
        }
        return aimTicks() - before;
    }

    private void shootShare(FastPlayer[] states, TailAim.Tail[] tails, int from, int stride, int depth, boolean twoHops, int share,
                            int crew) {
        TailAim aim = aims.get(share);
        int last = bound() - 1;
        for (int i = share; i < tails.length; i += crew) {
            FastPlayer s = states[(from + i) * stride];
            if (s == null) continue;
            TailAim.Tail t = new TailAim.Tail();
            if (twoHops) aim.twoHops(s, depth, Math.min(last, depth + config.twoHopTicks), config.headings, t);
            else aim.oneHop(s, depth, Math.min(last, depth + config.oneHopTicks), t);
            if (t.keys != null) tails[i] = t;
        }
    }

    private long aimTicks() {
        long sum = 0L;
        for (TailAim a : aims) sum += a.ticks();
        return sum;
    }

    private void offer(Try t) {
        order++;
        if (t.ticks < bound() && seen.add((long) (Double.doubleToLongBits(t.miss) * 31L) * LIMIT_KEY + t.ticks)) queue.add(t);
    }

    private void land(int most) {
        for (int n = 0; n < most && !queue.isEmpty() && !config.cancelled.getAsBoolean(); ) {
            Try t = queue.poll();
            if (t.ticks >= bound()) continue;
            n++;
            tries++;
            int prefix = t.prefix.size();
            int total = prefix + (t.tail == null ? 0 : t.tail.ticks);
            int[] keys = new int[total];
            float[] yaws = new float[total];
            build.played(t.prefix, keys, yaws);
            if (t.tail != null) {
                System.arraycopy(t.tail.keys, 0, keys, prefix, t.tail.ticks);
                System.arraycopy(t.tail.yaws, 0, yaws, prefix, t.tail.ticks);
            }
            if (!lander.land(start, keys, yaws)) continue;
            publish(build.rows(lander.landedKeys(), lander.landedYaws()),
                    String.format(Locale.ROOT, "%s at depth %d, %.3f off", t.from, aimedDepth, t.miss));
        }
    }

    private static final class Try implements Comparable<Try> {
        private final List<InputRow> prefix;
        private final TailAim.Tail tail;
        private final double miss;
        private final int ticks;
        private final int order;
        private final String from;

        private Try(List<InputRow> prefix, TailAim.Tail tail, double miss, int ticks, int order, String from) {
            this.prefix = prefix;
            this.tail = tail;
            this.miss = miss;
            this.ticks = ticks;
            this.order = order;
            this.from = from;
        }

        @Override
        public int compareTo(Try o) {
            int c = Double.compare(miss, o.miss);
            if (c == 0) c = Integer.compare(ticks, o.ticks);
            return c != 0 ? c : Integer.compare(order, o.order);
        }
    }
}
