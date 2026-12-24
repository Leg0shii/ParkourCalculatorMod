package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class ExactRun {

    static final class Pass {
        final boolean box;
        final boolean paired;
        final int sets;
        final double near;
        final double coarse;
        final double tile;
        final ExactSetShape shape;
        double once;
        boolean parted;

        Pass(boolean box, boolean paired, int sets, double near, double coarse, double tile) {
            this(box, paired, sets, near, coarse, tile, ExactSetShape.USUAL);
        }

        Pass(boolean box, boolean paired, int sets, double near, double coarse, double tile, ExactSetShape shape) {
            this.box = box;
            this.paired = paired;
            this.sets = sets;
            this.near = near;
            this.coarse = coarse;
            this.tile = tile;
            this.shape = shape;
        }

        boolean rough() {
            return box || !paired && !parted && coarse >= ROUGH;
        }
    }

    private static final double ROUGH = 2.0;
    private static final String[] SPEEDS = "auto".split(",");
    private static final double WET_SPEEDS = 0.03;
    static final boolean ROUNDED = joined();
    interface Decide {
        int UNKNOWN = 0;
        int REFUSED = 1;
        int FOUND = 2;

        int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception;

        default boolean thinned() {
            return false;
        }

        default void pace(double seconds) {
        }

        default Decide aside(BooleanSupplier over, long nanos) {
            return null;
        }

        default void halt(BooleanSupplier over) {
        }

        default void beside(BooleanSupplier walking) {
        }

        default int thin(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
            return UNKNOWN;
        }
    }

    final ExactCase problem;
    final List<ExactLookAhead> ahead = new ArrayList<ExactLookAhead>();
    List<Pass> passes = passes();
    int threads = 2;
    Decide decide;
    ProofSearch.Watch watch;
    double[][] cuts;
    ExactGate gate;
    BooleanSupplier stopped;
    ProofTrail trail;
    private static final double WORTH_AGAIN = 0.7;
    private static final double WORTH_LATE = 0.9;
    private static final double WORTH_THIN = 0.7;
    private static final int AGAIN = 7;
    private static final int PAIRED_MOST = 1000;
    private static final int SOON_MOST = 20000;
    private static final double SOON_SHARE = 0.6;
    private static final int SECTORS = 8;
    private static final double THIN_LATE = 0.4;
    private static final double THIN_SHARE = 0.25;
    private static final int THIN_MOST = 20000;
    private static final double LEAN_FINER = 0.6;
    private static final int SPEEDS_APART = 1500;
    private static final int DECIDED_MOST = 600;
    private static final int SPLIT_PRESSES = 4000;
    private static final String SHAPES = "16x12x3,16x12x3,16x12x3,32x12x12";
    private static final long FIELD_SHARE = 2L;

    private static final double FRESH = 0.7;
    private Race race;

    private static final class Lap {
        final ProofTrail trail;
        final List<List<ProofSearch.Entry>> open;

        Lap(ProofTrail trail, List<List<ProofSearch.Entry>> layers) {
            this.trail = trail;
            open = new ArrayList<List<ProofSearch.Entry>>(layers);
        }
    }

    private static final class Race {
        volatile int verdict = Decide.UNKNOWN;
        volatile boolean off;
        volatile Throwable broken;
        volatile Lap next;
        int size;
        double seconds;
        Thread thread;

        void offer(ProofTrail trail, List<List<ProofSearch.Entry>> layers) {
            if (trail.size() >= FRESH * size || !thread.isAlive()) return;
            size = trail.size();
            next = new Lap(trail, layers);
        }

        boolean over() {
            return verdict != Decide.UNKNOWN;
        }

        void end(long millis) throws InterruptedException {
            if (millis > 0) thread.join(millis);
            off = true;
            thread.join();
        }
    }

    ExactBackField field;

    ExactRun(ExactCase problem) {
        this.problem = problem;
    }

    private boolean raced() {
        return race != null && race.over();
    }

    private boolean halted() {
        return stopped != null && stopped.getAsBoolean() || raced();
    }

    private Race race(ProofSearch.Result r, long nanos) {
        if (problem.modes != null || nanos <= 0) return null;
        final Race own = new Race();
        final Decide walk = decide.aside(() -> own.off || own.next != null || stopped != null && stopped.getAsBoolean(), nanos);
        if (walk == null) return null;
        own.size = trail.size();
        own.next = new Lap(trail, r.layers);
        final long begin = System.nanoTime();
        own.thread = new Thread(() -> {
            try {
                int answer = Decide.UNKNOWN;
                while (own.next != null && answer == Decide.UNKNOWN && !own.off) {
                    Lap lap = own.next;
                    own.next = null;
                    answer = walk.decide(lap.trail, lap.open, nanos - (System.nanoTime() - begin));
                }
                own.seconds = (System.nanoTime() - begin) / 1e9;
                if (!own.off) own.verdict = answer;
            } catch (Throwable e) {
                own.broken = e;
            }
        }, "route-exact-race");
        own.thread.setDaemon(true);
        own.thread.setPriority(Thread.currentThread().getPriority());
        own.thread.start();
        decide.halt(this::raced);
        decide.beside(own.thread::isAlive);
        return own;
    }

    ExactReport run(long nanos) throws Exception {
        long deadline = System.nanoTime() + nanos;
        race = null;
        ExactReport report = null;
        try {
            report = passes(nanos);
            if (race == null) return report;
            long begin = System.nanoTime();
            boolean settled = report.refused == problem.horizon || report.found || stopped != null && stopped.getAsBoolean();
            race.end(settled ? 0 : (deadline - begin) / 1000000L);
            if (race.broken != null) throw new IllegalStateException(race.broken);
            if (settled || !race.over()) return report;
            report.seconds += (System.nanoTime() - begin) / 1e9;
            report.found = race.verdict == Decide.FOUND;
            report.stopped = false;
            settle(report, race.verdict);
            return report;
        } finally {
            if (race != null) race.off = true;
            if (decide != null) decide.halt(null);
            if (decide != null) decide.beside(null);
        }
    }

    private void settle(ExactReport report, int verdict) {
        if (verdict != Decide.REFUSED) return;
        report.open = null;
        if (!report.unsupported && !report.leftRegion) report.refused = problem.horizon;
    }

    static List<Pass> passes() {
        return passes("b1,1,1,1,1,4,p4", "0.02,0.02,0.02,0.01,0.005,0.004,0.004",
                "3,3,1,0.25,0.06", "2,2,2,2,1", SHAPES);
    }

    private static List<Pass> passes(String set, String near, String coarse, String tile, String form) {
        String[] sets = set.split(",");
        String[] shapes = form.split(",");
        String[] nears = near.split(",");
        String[] wides = coarse.split(",");
        String[] tiles = tile.split(",");
        List<Pass> out = new ArrayList<Pass>();
        String[] onces = "0".split(",");
        for (int i = 0; i < sets.length; i++) {
            boolean box = sets[i].startsWith("b");
            boolean paired = sets[i].startsWith("p");
            boolean parted = sets[i].startsWith("s");
            Pass pass = new Pass(box, paired, Integer.parseInt(box || paired || parted ? sets[i].substring(1) : sets[i]), number(nears, i), number(wides, i), number(tiles, i), shape(shapes[Math.min(i, shapes.length - 1)]));
            pass.parted = parted || pass.sets > 1;
            out.add(pass);
        }
        for (int i = 0; i < out.size(); i++) out.get(i).once = number(onces, i);
        return out;
    }

    private static ExactSetShape shape(String text) {
        String[] parts = text.split("x");
        return ExactSetShape.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
    }

    private static boolean joined() {
        for (String speed : SPEEDS) if (!speed.equals("auto") && Double.parseDouble(speed) > 0.0) return true;
        return false;
    }

    private double speeds(int pass) {
        String own = SPEEDS[Math.min(pass, SPEEDS.length - 1)];
        if (!own.equals("auto")) return Double.parseDouble(own);
        boolean wet = problem.liquids != null && problem.liquids.size() > 0 || problem.map != null && problem.map.slimes() > 0;
        boolean few = trail != null && pass > 3 && trail.size() <= SPEEDS_APART;
        return wet && !few ? WET_SPEEDS : 0.0;
    }

    private int rise;

    private int[] lean(int sets) {
        return null;
    }

    private int[] leanLevel(int sets) {
        return null;
    }

    private static double number(String[] list, int i) {
        return Double.parseDouble(list[Math.min(i, list.length - 1)]);
    }

    private ExactBackField field(long nanos) {
        long until = System.nanoTime() + nanos;
        try {
            return new ExactBackField(problem, null, () -> System.nanoTime() - until > 0L || halted());
        } catch (CancellationException e) {
            return null;
        }
    }

    private ExactReport passes(long nanos) throws Exception {
        long deadline = System.nanoTime() + nanos;
        ExactReport report = new ExactReport();
        report.problem = problem;
        ProofRules rules = problem.rules();
        ProofTiles tiles = rules.tiles;
        ahead.add(new ExactDeepest(problem.deepest()));
        if (problem.map != null) {
            boolean shared = field != null && field.horizon >= problem.horizon;
            if (!shared) field = field(nanos / FIELD_SHARE);
            if (field == null) {
}
            else {
                ahead.add(field);
                if (!shared) report.seconds += field.seconds;
            }
        }
        int turns = passes.size() + 0;
        int before = Integer.MAX_VALUE;
        int again = AGAIN;
        Pass same = null;
        Pass asked = null;
        int rest = 0;
        for (int i = 0; i < turns; i++) {
            Pass pass = passes.get(Math.min(i, passes.size() - 1));
            if (pass.paired && trail != null && trail.size() > PAIRED_MOST) break;
            if (problem.modes != null) problem.modes.width = trail == null || trail.size() > SPLIT_PRESSES ? problem.horizon + 2 : 1;
            ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, threads,
                    pass.sets, pass.near * Math.pow(LEAN_FINER, rise), true, deadline - System.nanoTime(), watch);
            search.map = problem.map;
            search.cuts = cuts;
            search.gate = gate;
            search.liquids = problem.liquids;
            search.ahead = ahead.toArray(new ExactLookAhead[0]);
            search.trail = trail;
            search.setsAt = pass.box ? null : lean(pass.sets);
            search.levelSetsAt = pass.box ? null : leanLevel(pass.sets);
            search.stop = this::halted;
            search.branches = pass.parted;
            search.sectors = pass.parted ? SECTORS : 0;
            search.tiles = pass.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, pass.tile);
            search.wide = ProofReach.WIDEST * pass.coarse;
            search.frame = problem.region;
            search.once = problem.worlds.size() == 1 && gate == null && (trail == null || trail.timeless()) ? pass.once : 0.0;
            if (trail != null) trail.loose = search.once > 0.0;
            search.through = gate != null || i + 1 < turns || decide != null;
            double joined = speeds(i);
            search.speeds = joined;
            search.rough = pass.rough();
            ProofSearch.Result r = search.run(problem.first(rules, pass.box, pass.paired, pass.shape));
            report.nodes += r.nodes;
            report.seconds += r.seconds;
            report.stopped = r.stopped;
            report.unsupported |= search.unsupported;
            report.leftRegion |= search.leftRegion;
            tell("PASS %s%d first %d stopped %s nodes %d made %d joins %d pruned %d ahead %d seconds %.2f partitions %d wide %.2f near %.5f kept %d layers %s", pass.box ? "box " : pass.paired ? "paired " : "sets ", pass.sets, r.goalTick, r.stopped,
                    r.nodes, r.made, r.joins, r.pruned, r.ahead, r.seconds, tiles.partitions(), pass.coarse, pass.near * Math.pow(LEAN_FINER, rise), trail == null ? 0 : trail.size(), r.perLayer);
            if (r.stopped) break;
            report.open = r.goal == null ? null : ExactChain.of(r.goal);
            if (r.goal == null && !search.unsupported) {
                if (!search.leftRegion) report.refused = problem.horizon;
                break;
            }
            if (!search.through) break;
            if (search.once > 0.0) {
                trail = ProofTrail.once(r.layers, problem.horizon);
                trail.rounded |= joined > 0.0;
                r.layers.clear();
                continue;
            }
            ExactBack back = new ExactBack(rules, problem.goal, threads);
            back.rough = pass.rough();
            long begin = System.nanoTime();
            boolean any = pulled(back, r.layers, search.unsupported || search.leftRegion);
            double seconds = (System.nanoTime() - begin) / 1e9;
            report.seconds += seconds;
            if (!any) {
                report.open = null;
                if (!search.leftRegion && !search.unsupported) report.refused = problem.horizon;
                break;
            }
            trail = new ProofTrail(r.layers, true);
            trail.rounded |= joined > 0.0;
            for (int t = 0; watch != null && t < r.layers.size(); t++) {
                List<ProofSearch.Entry> alive = new ArrayList<ProofSearch.Entry>();
                for (ProofSearch.Entry e : r.layers.get(t)) if (e.alive) alive.add(e);
                watch.layer(t, alive);
            }
            if (race != null) race.offer(trail, r.layers);
            boolean late = pass.parted;
            boolean shrunk = late && same != pass || trail.size() < (late ? WORTH_LATE : WORTH_AGAIN) * before;
            if (late && same != pass) again = AGAIN;
            before = trail.size();
            same = pass;
            if (again > 0 && shrunk && i > 0 && i < passes.size()) {
                again--;
                i--;
                r.layers.clear();
                continue;
            }
            if (raced()) break;
            boolean end = i + 1 >= passes.size() || passes.get(i + 1).paired && trail.size() > PAIRED_MOST;
            boolean soon = !late && !end && passes.get(i + 1).parted && trail.size() <= SOON_MOST;
            if (decide != null && i > 0 && !pass.rough() && trail.size() <= THIN_MOST) {
                long left = deadline - System.nanoTime();
                long share = late || end ? (long) (THIN_LATE * left) : Math.min(left / 5, (long) (1.0e9 * Math.max(1.0, THIN_SHARE * report.seconds)));
                if (decided(report, r, share, true) != Decide.UNKNOWN) break;
                if (raced()) break;
                boolean worth = trail.size() < (late ? WORTH_LATE : WORTH_THIN) * (asked == pass ? rest : before);
                asked = pass;
                rest = trail.size();
                if (worth) {
                    before = rest;
                    again = AGAIN;
                    r.layers.clear();
                    i--;
                    continue;
                }
            }
            if (decide != null && end && !pass.rough()) {
                long left = deadline - System.nanoTime();
                if (decided(report, r, left, false) == Decide.UNKNOWN && false) waist(report, r, deadline);
                break;
            }
            if (soon && decide != null && !pass.rough() && race == null) race = race(r, deadline - System.nanoTime());
            if (decide != null && !pass.rough() && (soon && race == null || late && trail.size() <= DECIDED_MOST)) {
                long left = deadline - System.nanoTime();
                if (decided(report, r, soon ? (long) (SOON_SHARE * left) : trail.size() > PAIRED_MOST ? left : left / 3, false) != Decide.UNKNOWN) break;
            }
            r.layers.clear();
            if (i + 1 >= passes.size()) break;
        }
        return report;
    }

    private void waist(ExactReport report, ProofSearch.Result r, long deadline) throws Exception {
        long begin = System.nanoTime();
        ExactRivalWaist waist = new ExactRivalWaist(problem, ahead, this::halted, deadline);
        waist.rounded |= trail != null && trail.rounded;
        waist.gate = gate;
        if (decide instanceof ExactDuel) waist.learned = ((ExactDuel) decide).lines();
        int verdict = waist.decide(r == null ? null : r.layers, threads);
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.found = verdict == Decide.FOUND;
        settle(report, verdict);
    }

    private int decided(ExactReport report, ProofSearch.Result r, long nanos, boolean thin) throws Exception {
        long begin = System.nanoTime();
        decide.pace(r.seconds);
        int verdict = thin ? decide.thin(trail, r.layers, nanos) : decide.decide(trail, r.layers, nanos);
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.found = verdict == Decide.FOUND;
        if (verdict == Decide.UNKNOWN && decide.thinned()) {
            boolean rounded = trail.rounded;
            trail = new ProofTrail(r.layers, true);
            trail.rounded = rounded;
            if (race != null) race.offer(trail, r.layers);
        }
        settle(report, verdict);
        return verdict;
    }

    static boolean pulled(ExactBack back, List<List<ProofSearch.Entry>> layers, boolean unsupported) {
        boolean any = back.tighten(layers, unsupported);
        for (List<ProofSearch.Entry> layer : layers) for (ProofSearch.Entry e : layer) e.hit &= e.alive;
        return any;
    }

    private void tell(String format, Object... values) {
    }
}
