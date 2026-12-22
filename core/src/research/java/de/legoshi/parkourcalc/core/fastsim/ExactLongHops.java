package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

final class ExactLongHops {

    private static final double EDGE = 2.0e-5;
    private static final int LAST = 63;

    private static final class Load {
        double[] set;
        int gait;
        int grown;
    }

    private final ExactLong run;
    private final ProofMap map;
    private final double fastest;
    private final double overrun;
    private final Map<Long, List<ProofMap.Pad>> cells = new HashMap<Long, List<ProofMap.Pad>>();
    final AtomicInteger measured = new AtomicInteger();
    final AtomicInteger unknown = new AtomicInteger();
    final AtomicInteger strange = new AtomicInteger();

    private final ExactLongAhead ahead;
    private final int limit;
    private final Map<ProofMap.Pad, Map<ProofMap.Pad, Long>> next = new ConcurrentHashMap<ProofMap.Pad, Map<ProofMap.Pad, Long>>();
    private final Map<ProofMap.Pad, Map<ExactLong.Place, Load>> held = new ConcurrentHashMap<ProofMap.Pad, Map<ExactLong.Place, Load>>();
    private final Set<ProofMap.Pad> grown = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean whole = new AtomicBoolean(true);
    int closed;
    int turns;
    final AtomicInteger dropped = new AtomicInteger();

    ExactLongHops(ExactLong run, ProofMap map, ExactLongAhead ahead, int limit) {
        this.ahead = ahead;
        this.limit = limit;
        this.run = run;
        this.map = map;
        fastest = map.fastest();
        overrun = map.past();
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
        List<ProofMap.Pad> list = new ArrayList<ProofMap.Pad>();
        for (ProofMap.Pad p : map.useful()) if (!p.touch() && !p.goal && !p.slime) list.add(p);
        list.sort((a, b) -> Integer.compare(a.fromStart + a.toGoal, b.fromStart + b.toGoal));
        final Map<ExactLong.Place, Load> origin = new IdentityHashMap<ExactLong.Place, Load>();
        ExactLong.Place first = run.origin();
        add(origin, first, first.set.clone(), first.gait);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            all(pool, threads, list, deadline, (w, p) -> {
                final Map<ExactLong.Place, Load> layer = new IdentityHashMap<ExactLong.Place, Load>();
                run.standing(p.x0 - overrun, p.x1 + overrun, p.z0 - overrun, p.z1 + overrun, p.foot, p.high, (place, at) -> {
                    double[] set = ExactLongBox.around(at[0] - EDGE, at[1] + EDGE, at[2] - EDGE, at[3] + EDGE, 0.0, 0.0, 0.0, 0.0);
                    for (int d = 0; d < ExactLongBox.SIDES; d++) {
                        set[ExactLongBox.SPEED + d] = fastest + EDGE;
                        for (int i = 1; i < ExactLongBox.LEAD.length; i++) set[ExactLongBox.COLUMN[i] + d] = set[d] + ExactLongBox.LEAD[i] * (fastest + EDGE);
                    }
                    add(layer, place, set, 0);
                });
                measure(w, p, layer, limit - p.fromStart, next);
            });
            settle();
            if (!whole.get() || unknown.get() > 0) return;
            measure(run.new Worker(), null, origin, limit, next);
            while (!grown.isEmpty()) {
                List<ProofMap.Pad> now = new ArrayList<ProofMap.Pad>(grown);
                grown.clear();
                turns++;
                all(pool, threads, now, deadline, (w, p) -> {
                    Map<ExactLong.Place, Load> layer = new IdentityHashMap<ExactLong.Place, Load>();
                    Map<ExactLong.Place, Load> own = held.get(p);
                    synchronized (own) {
                        for (Map.Entry<ExactLong.Place, Load> e : own.entrySet()) add(layer, e.getKey(), e.getValue().set.clone(), e.getValue().gait);
                    }
                    measure(w, p, layer, limit - p.fromStart, next);
                });
                if (!whole.get() || unknown.get() > 0) {
                    next.clear();
                    return;
                }
            }
            for (ProofMap.Pad p : map.useful()) if ((p.ladder || p.slime) && !p.goal && !next.containsKey(p)) next.put(p, new IdentityHashMap<ProofMap.Pad, Long>());
            closed = next.size();
            settle();
        } finally {
            pool.shutdownNow();
        }
    }

    private interface Job {
        void run(ExactLong.Worker w, ProofMap.Pad p);
    }

    private void all(ExecutorService pool, int threads, final List<ProofMap.Pad> list, final long deadline, final Job job) throws Exception {
        final AtomicInteger at = new AtomicInteger();
        List<Future<?>> jobs = new ArrayList<Future<?>>();
        for (int t = 0; t < threads; t++) {
            jobs.add(pool.submit(() -> {
                ExactLong.Worker w = run.new Worker();
                for (int i = at.getAndIncrement(); i < list.size(); i = at.getAndIncrement()) {
                    if (System.nanoTime() > deadline) {
                        whole.set(false);
                        return;
                    }
                    job.run(w, list.get(i));
                }
            }));
        }
        for (Future<?> f : jobs) f.get();
    }

    private void settle() {
        for (Map.Entry<ProofMap.Pad, Map<ProofMap.Pad, Long>> e : next.entrySet()) {
            ProofMap.Pad p = e.getKey();
            Map<ProofMap.Pad, Long> found = e.getValue();
            if (p.only != null) for (Map.Entry<ProofMap.Pad, Long> f : found.entrySet()) f.setValue(f.getValue() & p.only.getOrDefault(f.getKey(), 0L));
            p.only = found;
            p.beyond = 0L;
        }
        next.clear();
    }

    private void measure(ExactLong.Worker w, ProofMap.Pad p, Map<ExactLong.Place, Load> layer, final int left, Map<ProofMap.Pad, Map<ProofMap.Pad, Long>> into) {
        Map<ProofMap.Pad, Long> found = new IdentityHashMap<ProofMap.Pad, Long>();
        layer.entrySet().removeIf(e -> ahead.dead(e.getKey(), e.getValue().set, left));
        for (int n = 1; n <= left && !layer.isEmpty(); n++) {
            Map<ExactLong.Place, Load> then = new IdentityHashMap<ExactLong.Place, Load>();
            for (Map.Entry<ExactLong.Place, Load> e : layer.entrySet()) {
                double[] set = e.getValue().set;
                double speed = 0.0;
                for (int d = 0; d < ExactLongBox.SIDES; d += ExactLongBox.QUARTER) speed = Math.max(speed, set[ExactLongBox.SPEED + d]);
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
                    boolean met = touch(found, to, made, edge.gait, n, climbs || !to.key.ground, climbs);
                    if (!met && (to.key.ground || climbs)) strange.incrementAndGet();
                    if (!to.key.ground && !(climbs && met)) add(then, to, made.clone(), edge.gait);
                }
            }
            final int rest = left - n;
            int before = then.size();
            then.entrySet().removeIf(e -> rest < 0 || ahead.dead(e.getKey(), e.getValue().set, rest));
            dropped.addAndGet(before - then.size());
            layer = then;
        }
        if (p == null) return;
        measured.incrementAndGet();
        into.put(p, found);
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

    private boolean touch(Map<ProofMap.Pad, Long> found, ExactLong.Place at, double[] set, int gait, int n, boolean ladders, boolean climbs) {
        double x0 = -set[2 * ExactLongBox.QUARTER];
        double x1 = set[0];
        double z0 = -set[3 * ExactLongBox.QUARTER];
        double z1 = set[ExactLongBox.QUARTER];
        boolean any = false;
        List<ProofMap.Pad> hit = null;
        for (int x = floor(x0); x <= floor(x1); x++) {
            for (int z = floor(z0); z <= floor(z1); z++) {
                List<ProofMap.Pad> here = cells.get(cell(x, z));
                if (here == null) continue;
                for (ProofMap.Pad p : here) {
                    if (p.touch() ? !ladders : !at.key.ground) continue;
                    double wide = wide(p);
                    if (p.foot > at.high + EDGE || p.high < at.low - EDGE || p.x0 > x1 + wide || p.x1 < x0 - wide || p.z0 > z1 + wide || p.z1 < z0 - wide) continue;
                    if (p.slime && !p.touch() && !ProofMap.springs(p, at.vy)) continue;
                    any |= !climbs || p.ladder;
                    Long old = found.get(p);
                    found.put(p, (old == null ? 0L : old) | 1L << Math.min(LAST, n));
                    if (p.goal || !(p.slime && !p.touch() || climbs && p.ladder)) continue;
                    if (hit == null) hit = new ArrayList<ProofMap.Pad>();
                    if (!hit.contains(p)) hit.add(p);
                }
            }
        }
        if (hit != null) for (ProofMap.Pad p : hit) hold(p, at, set, gait);
        return any;
    }

    private void hold(ProofMap.Pad p, ExactLong.Place at, double[] set, int gait) {
        Map<ExactLong.Place, Load> own = held.computeIfAbsent(p, any -> new IdentityHashMap<ExactLong.Place, Load>());
        synchronized (own) {
            Load old = own.get(at);
            if (old != null && (old.gait & ~gait) == 0 && ExactLongBox.within(set, old.set)) return;
            if (old == null) {
                add(own, at, set.clone(), gait);
            } else {
                ExactLongBox.join(old.set, set);
                old.gait &= gait;
                ExactLongBox.inflate(old.set, 1.0e-3, 1.0e-3 * ++old.grown);
            }
        }
        grown.add(p);
    }
}
