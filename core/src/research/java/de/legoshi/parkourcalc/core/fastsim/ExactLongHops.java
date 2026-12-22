package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

final class ExactLongHops {

    private static final double EDGE = 2.0e-5;
    private static final int LAST = 63;

    private static final class Load {
        double[] set;
        int gait;
    }

    private final ExactLong run;
    private final ProofMap map;
    private final int most;
    private final double fastest;
    private final double overrun;
    private final Map<Long, List<ProofMap.Pad>> cells = new HashMap<Long, List<ProofMap.Pad>>();
    final AtomicInteger measured = new AtomicInteger();
    final AtomicInteger unknown = new AtomicInteger();
    final AtomicInteger longer = new AtomicInteger();
    final AtomicInteger strange = new AtomicInteger();
    volatile String oddity;

    private final ExactLongAhead ahead;
    private final int limit;
    private final Map<ProofMap.Pad, Object[]> next = new java.util.concurrent.ConcurrentHashMap<ProofMap.Pad, Object[]>();
    final AtomicInteger dropped = new AtomicInteger();

    ExactLongHops(ExactLong run, ProofMap map, ExactLongAhead ahead, int limit, int most) {
        this.ahead = ahead;
        this.limit = limit;
        this.run = run;
        this.map = map;
        this.most = Math.min(LAST - 1, most);
        fastest = map.fastest();
        overrun = map.overrun();
        for (ProofMap.Pad p : map.useful()) {
            double wide = wide(p);
            for (int x = floor(p.x0 - wide); x <= floor(p.x1 + wide); x++) {
                for (int z = floor(p.z0 - wide); z <= floor(p.z1 + wide); z++) cells.computeIfAbsent(cell(x, z), any -> new ArrayList<ProofMap.Pad>()).add(p);
            }
        }
    }

    private double wide(ProofMap.Pad p) {
        return p.touch() ? EDGE : overrun + EDGE;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static long cell(int x, int z) {
        return (long) x << 32 ^ z & 0xFFFFFFFFL;
    }

    void measure(int threads, final long deadline) throws Exception {
        final List<ProofMap.Pad> list = new ArrayList<ProofMap.Pad>();
        for (ProofMap.Pad p : map.useful()) if (!p.touch() && !p.goal && !p.slime) list.add(p);
        list.sort((a, b) -> Integer.compare(a.fromStart + a.toGoal, b.fromStart + b.toGoal));
        final AtomicInteger next = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> jobs = new ArrayList<Future<?>>();
            for (int t = 0; t < threads; t++) {
                jobs.add(pool.submit(() -> {
                    ExactLong.Worker w = run.new Worker();
                    for (int i = next.getAndIncrement(); i < list.size() && System.nanoTime() < deadline; i = next.getAndIncrement()) measure(w, list.get(i));
                }));
            }
            for (Future<?> f : jobs) f.get();
        } finally {
            pool.shutdownNow();
        }
        for (Map.Entry<ProofMap.Pad, Object[]> e : this.next.entrySet()) {
            @SuppressWarnings("unchecked")
            Map<ProofMap.Pad, Long> found = (Map<ProofMap.Pad, Long>) e.getValue()[0];
            e.getKey().only = found;
            e.getKey().beyond = (Long) e.getValue()[1];
        }
    }

    private void measure(ExactLong.Worker w, ProofMap.Pad p) {
        Map<ProofMap.Pad, Long> found = new IdentityHashMap<ProofMap.Pad, Long>();
        final Map<ExactLong.Place, Load> first = new IdentityHashMap<ExactLong.Place, Load>();
        run.standing(p.x0 - overrun, p.x1 + overrun, p.z0 - overrun, p.z1 + overrun, p.foot, p.high, (place, at) -> {
            double[] set = ExactLongBox.around(at[0] - EDGE, at[1] + EDGE, at[2] - EDGE, at[3] + EDGE, 0.0, 0.0, 0.0, 0.0);
            for (int d = 0; d < ExactLongBox.SIDES; d++) {
                set[ExactLongBox.SPEED + d] = fastest + EDGE;
                set[ExactLongBox.NEXT + d] = set[d] + fastest + EDGE;
            }
            add(first, place, set, 0);
        });
        final int left = limit - p.fromStart;
        first.entrySet().removeIf(e -> ahead.dead(e.getKey(), e.getValue().set, left));
        Map<ExactLong.Place, Load> layer = first;
        for (int n = 1; n <= most && !layer.isEmpty(); n++) {
            Map<ExactLong.Place, Load> then = new IdentityHashMap<ExactLong.Place, Load>();
            for (Map.Entry<ExactLong.Place, Load> e : layer.entrySet()) {
                double[] set = e.getValue().set;
                double speed = 0.0;
                for (int d = 0; d < ExactLongBox.SIDES; d += 2) speed = Math.max(speed, set[ExactLongBox.SPEED + d]);
                ExactLongTape tape = run.tape(w, e.getKey(), e.getValue().gait, speed, 0);
                if (tape.risky) {
                    unknown.incrementAndGet();
                    return;
                }
                tape.play(set, w.desk);
                for (ExactLongTape.Edge edge : tape.edges) {
                    double[] made = w.desk.value[edge.op];
                    if (made == null || edge.target == null) continue;
                    ExactLong.Place to = edge.target;
                    boolean climbs = run.climbs(to);
                    if (to.key.ground || climbs) {
                        if (!touch(found, to, made, n, climbs)) {
                            strange.incrementAndGet();
                            if (oddity == null) oddity = String.format(java.util.Locale.ROOT, "from %.2f %.3f %.2f after %d at %.3f %.4f..%.4f %.3f vy %.4f ground %s", p.x0, p.low, p.z0, n, to.tile.x0, to.low, to.high, to.tile.z0, to.vy, to.key.ground);
                        }
                    } else {
                        touch(found, to, made, n, true);
                        add(then, to, made.clone(), edge.gait);
                    }
                }
            }
            final int rest = left - n;
            int before = then.size();
            then.entrySet().removeIf(e -> rest < 0 || ahead.dead(e.getKey(), e.getValue().set, rest));
            dropped.addAndGet(before - then.size());
            layer = then;
        }
        if (!layer.isEmpty()) longer.incrementAndGet();
        measured.incrementAndGet();
        long beyond = layer.isEmpty() ? 0L : -1L << most + 1;
        if (beyond != 0) for (Map.Entry<ProofMap.Pad, Long> e : found.entrySet()) e.setValue(e.getValue() | beyond);
        if (p.only != null) {
            for (Map.Entry<ProofMap.Pad, Long> e : found.entrySet()) e.setValue(e.getValue() & p.only.getOrDefault(e.getKey(), p.beyond));
            beyond &= p.beyond;
        }
        next.put(p, new Object[] {found, beyond});
    }

    private void add(Map<ExactLong.Place, Load> layer, ExactLong.Place place, double[] set, int gait) {
        Load old = layer.get(place);
        if (old == null) {
            Load made = new Load();
            made.set = set;
            made.gait = gait;
            layer.put(place, made);
            return;
        }
        ExactLongBox.join(old.set, set);
        old.gait &= gait;
    }

    private boolean touch(Map<ProofMap.Pad, Long> found, ExactLong.Place at, double[] set, int n, boolean ladders) {
        double x0 = -set[4];
        double x1 = set[0];
        double z0 = -set[6];
        double z1 = set[2];
        boolean any = false;
        for (int x = floor(x0); x <= floor(x1); x++) {
            for (int z = floor(z0); z <= floor(z1); z++) {
                List<ProofMap.Pad> here = cells.get(cell(x, z));
                if (here == null) continue;
                for (ProofMap.Pad p : here) {
                    if (p.touch() ? !ladders : !at.key.ground) continue;
                    double wide = wide(p);
                    if (p.foot > at.high + EDGE || p.high < at.low - EDGE || p.x0 > x1 + wide || p.x1 < x0 - wide || p.z0 > z1 + wide || p.z1 < z0 - wide) continue;
                    any = true;
                    Long old = found.get(p);
                    found.put(p, (old == null ? 0L : old) | 1L << n);
                }
            }
        }
        return any;
    }
}
