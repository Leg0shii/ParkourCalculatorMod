package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

final class ExactLongCheck implements ExactBackField.Check {

    private static final double EDGE = 2.0e-5;
    private static final double ROOM = 2.0e-5;
    private static final int MEDIUM = BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB | BlockKind.SLIME;

    private static final class Load {
        double[] set;
        int gait;
    }

    private static final class Start {
        ExactLong.Place place;
        double[] at;
    }

    private final ExactLong run;
    private final ExactCase known;
    private final ProofMap map;
    private final double fastest;
    private final double overrun;
    private final int threads;
    private final long deadline;
    private final int patience;
    private final Map<Integer, List<Start>> starts = new ConcurrentHashMap<Integer, List<Start>>();
    private final List<ExactLong.Worker> workers = new ArrayList<ExactLong.Worker>();
    private Map<Long, List<Integer>> cells;
    private ExactLongAhead ahead;
    final AtomicInteger asked = new AtomicInteger();
    final AtomicInteger refused = new AtomicInteger();
    final AtomicInteger skipped = new AtomicInteger();
    final AtomicInteger risky = new AtomicInteger();
    final AtomicInteger tired = new AtomicInteger();
    final AtomicInteger strange = new AtomicInteger();
    final LongAdder played = new LongAdder();
    double seconds;
    int late = ExactLong.NEVER;

    ExactLongCheck(ExactLong run, ExactCase known, int threads, long deadline, int patience) {
        this.run = run;
        this.known = known;
        this.threads = threads;
        this.deadline = deadline;
        this.patience = patience;
        map = known.map;
        fastest = map.fastest();
        overrun = map.past();
        for (int i = 0; i < threads; i++) workers.add(run.new Worker());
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

    @Override
    public void settle(final ExactBackField field, final int left, final List<Integer> fresh) {
        if (System.nanoTime() > deadline) {
            late = Math.min(late, left);
            return;
        }
        long begin = System.nanoTime();
        if (cells == null) {
            cells = new HashMap<Long, List<Integer>>();
            for (int i = 0; i < field.pads.length; i++) {
                ProofMap.Pad p = field.pads[i];
                double wide = wide(p);
                for (int x = floor(p.x0 - wide); x <= floor(p.x1 + wide); x++) {
                    for (int z = floor(p.z0 - wide); z <= floor(p.z1 + wide); z++) cells.computeIfAbsent(cell(x, z), any -> new ArrayList<Integer>()).add(i);
                }
            }
            ahead = new ExactLongAhead(known, field);
        }
        final AtomicInteger next = new AtomicInteger();
        final boolean[] dead = new boolean[fresh.size()];
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> jobs = new ArrayList<Future<?>>();
            for (final ExactLong.Worker w : workers) {
                jobs.add(pool.submit(() -> {
                    for (int i = next.getAndIncrement(); i < dead.length; i = next.getAndIncrement()) {
                        if (System.nanoTime() > deadline) return;
                        dead[i] = !real(w, field, fresh.get(i), left);
                    }
                }));
            }
            for (Future<?> f : jobs) f.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdownNow();
        }
        for (int i = 0; i < dead.length; i++) {
            if (!dead[i]) continue;
            field.needs[fresh.get(i)][left] = null;
            refused.incrementAndGet();
        }
        seconds += (System.nanoTime() - begin) / 1e9;
    }

    private boolean plain(ProofMap.Pad p) {
        return !p.touch() && !p.goal && !p.slime && !medium(p, MEDIUM);
    }

    private boolean medium(ProofMap.Pad p, int kinds) {
        double wide = overrun + ProofRuleLines.HALF + 0.05;
        for (FastWorld w : known.worlds) {
            for (int x = floor(p.x0 - wide); x <= floor(p.x1 + wide); x++) {
                for (int z = floor(p.z0 - wide); z <= floor(p.z1 + wide); z++) {
                    for (int y = floor(p.foot) - 1; y <= floor(p.high + 1.9); y++) if (w.at(x, y, z).has(kinds)) return true;
                }
            }
        }
        return false;
    }

    private List<Start> starts(ExactBackField field, int i) {
        List<Start> out = starts.get(i);
        if (out != null) return out;
        ProofMap.Pad p = field.pads[i];
        final List<Start> made = new ArrayList<Start>();
        if (plain(p)) {
            java.util.function.BiConsumer<ExactLong.Place, double[]> take = (place, at) -> {
                Start s = new Start();
                s.place = place;
                s.at = at;
                made.add(s);
            };
            run.standing(p.x0 - overrun, p.x1 + overrun, p.z0 - overrun, p.z1 + overrun, p.foot, p.high, take);
            if (medium(p, BlockKind.LADDER)) run.climbing(p.x0 - overrun, p.x1 + overrun, p.z0 - overrun, p.z1 + overrun, p.foot, p.high, take);
        }
        starts.put(i, made);
        return made;
    }

    private boolean real(ExactLong.Worker w, ExactBackField field, int i, int left) {
        List<Start> from = starts(field, i);
        if (from.isEmpty()) {
            skipped.incrementAndGet();
            return true;
        }
        asked.incrementAndGet();
        double[] need = field.needs[i][left];
        int[] tries = {patience};
        for (int part = 0; part < 4; part++) {
            Map<ExactLong.Place, Load> layer = new IdentityHashMap<ExactLong.Place, Load>();
            for (Start s : from) {
                double[] set = begin(s, need, (part & 1) == 0, (part & 2) == 0);
                if (set != null) add(layer, s.place, set, 0);
            }
            if (flies(w, field, layer, left, tries)) return true;
        }
        return false;
    }

    private double[] begin(Start s, double[] need, boolean east, boolean south) {
        double[] set = ExactLongBox.around(s.at[0] - EDGE, s.at[1] + EDGE, s.at[2] - EDGE, s.at[3] + EDGE, east ? -EDGE : -fastest, east ? fastest : EDGE, south ? -EDGE : -fastest, south ? fastest : EDGE);
        int sides = ExactLongBox.SIDES;
        double[] leads = ExactBackField.LEADS;
        for (int d = 0; d < 8; d++) {
            int own = d * sides / 8;
            int back = own + sides / 2 & sides - 1;
            double dx = ExactLongBox.DX[own];
            double dz = ExactLongBox.DZ[own];
            boolean towardX = dx == 0.0 || dx > 0.0 == east;
            boolean towardZ = dz == 0.0 || dz > 0.0 == south;
            double most = fastest * ((dx != 0.0 && towardX ? Math.abs(dx) : 0.0) + (dz != 0.0 && towardZ ? Math.abs(dz) : 0.0));
            int row = d * leads.length;
            double place = need[row];
            for (int c = 1; c < leads.length; c++) place = Math.max(place, need[row + c] - leads[c] * most);
            set[back] = Math.min(set[back], ROOM - place);
            if (!towardX || !towardZ) continue;
            for (int j = 1; j < ExactLongBox.LEAD.length; j++) {
                double lead = ExactLongBox.LEAD[j];
                int at = 0;
                while (at < leads.length - 2 && leads[at + 1] < lead) at++;
                double share = Math.min(1.0, (lead - leads[at]) / (leads[at + 1] - leads[at]));
                double least = (1.0 - share) * need[row + at] + share * need[row + at + 1] - ROOM;
                int column = ExactLongBox.COLUMN[j] + back;
                set[column] = Math.min(set[column], -least);
            }
        }
        return ExactLongBox.tighten(set) ? set : null;
    }

    private boolean flies(ExactLong.Worker w, ExactBackField field, Map<ExactLong.Place, Load> layer, int left, int[] tries) {
        for (int n = 1; n <= left && !layer.isEmpty(); n++) {
            int rest = left - n;
            Map<ExactLong.Place, Load> then = new IdentityHashMap<ExactLong.Place, Load>();
            for (Map.Entry<ExactLong.Place, Load> e : layer.entrySet()) {
                double[] set = e.getValue().set;
                double speed = 0.0;
                for (int d = 0; d < ExactLongBox.SIDES; d += ExactLongBox.QUARTER) speed = Math.max(speed, set[ExactLongBox.SPEED + d]);
                ExactLongTape tape = run.tape(w, e.getKey(), e.getValue().gait, speed, 0);
                if (tape.risky) {
                    risky.incrementAndGet();
                    return true;
                }
                if (--tries[0] < 0) {
                    tired.incrementAndGet();
                    return true;
                }
                played.increment();
                tape.play(set, w.desk);
                for (ExactLongTape.Edge edge : tape.edges) {
                    double[] made = w.desk.value[edge.op];
                    if (made == null) continue;
                    if (edge.target == null) return true;
                    ExactLong.Place to = edge.target;
                    if (!to.key.ground) {
                        add(then, to, made.clone(), edge.gait);
                        continue;
                    }
                    if (lands(field, to, made, rest) && !ahead.dead(to, made, rest)) return true;
                }
            }
            then.entrySet().removeIf(e -> ahead.dead(e.getKey(), e.getValue().set, rest));
            layer = then;
        }
        return false;
    }

    private boolean lands(ExactBackField field, ExactLong.Place at, double[] set, int rest) {
        double x0 = -set[ExactLongBox.SIDES / 2];
        double x1 = set[0];
        double z0 = -set[3 * ExactLongBox.QUARTER];
        double z1 = set[ExactLongBox.QUARTER];
        ExactBackField.Look look = null;
        boolean any = false;
        for (int x = floor(x0); x <= floor(x1); x++) {
            for (int z = floor(z0); z <= floor(z1); z++) {
                List<Integer> here = cells.get(cell(x, z));
                if (here == null) continue;
                for (int i : here) {
                    ProofMap.Pad p = field.pads[i];
                    if (p.touch() && !p.pool) continue;
                    double wide = wide(p);
                    if (p.foot > at.high + EDGE || p.high < at.low - EDGE || p.x0 > x1 + wide || p.x1 < x0 - wide || p.z0 > z1 + wide || p.z1 < z0 - wide) continue;
                    if (p.goal || p.pool || p.slime) return true;
                    any = true;
                    double[] need = field.needs[i][rest];
                    if (need == null) continue;
                    if (look == null) look = new ExactBackField.Look(new ExactLongView(set));
                    if (ExactBackField.meets(look, need)) return true;
                }
            }
        }
        if (!any) strange.incrementAndGet();
        return false;
    }

    private static void add(Map<ExactLong.Place, Load> layer, ExactLong.Place place, double[] set, int gait) {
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

    String told() {
        return String.format(java.util.Locale.ROOT, "asked %d refused %d skipped %d risky %d tired %d strange %d played %d places %d in %.1f s, out of time at %d", asked.get(), refused.get(), skipped.get(), risky.get(), tired.get(), strange.get(),
                played.sum(), run.places.size(), seconds, late == ExactLong.NEVER ? -1 : late);
    }
}
