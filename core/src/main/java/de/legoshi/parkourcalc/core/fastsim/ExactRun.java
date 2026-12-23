package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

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

    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.proof.rough", "2"));
    private static final String[] SPEEDS = System.getProperty("pkc.heights.speeds", "auto").split(",");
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
    ExactRefine refine;
    List<Pass> passes = passes();
    int threads = Integer.getInteger("pkc.proof.threads", 2);
    int rounds = Integer.getInteger("pkc.proof.rounds", 64);
    boolean prune = !"false".equals(System.getProperty("pkc.proof.prune"));
    Decide decide;
    ProofSearch.Watch watch;
    double[][] cuts;
    ExactGate gate;
    private static final String LEAD = System.getProperty("pkc.gate.lead", "");
    private static final String LEAD_TO = System.getProperty("pkc.gate.leadTo", "");
    Consumer<String> say;
    BooleanSupplier stopped;
    ProofSearch.Result last;
    ProofTrail trail;
    private static final double WORTH_AGAIN = 0.7;
    private static final double WORTH_LATE = 0.9;
    private static final double WORTH_THIN = Double.parseDouble(System.getProperty("pkc.proof.worthThin", "0.7"));
    private static final int AGAIN = Integer.getInteger("pkc.proof.again", 7);
    private static final int PAIRED_MOST = Integer.getInteger("pkc.proof.pairedMost", 1000);
    private static final boolean PARTED = ExactRivalWaist.FIRST > 0.0;
    private static final int SOON_MOST = Integer.getInteger("pkc.proof.soonMost", PARTED ? 1 : 20000);
    private static final double SOON_SHARE = Double.parseDouble(System.getProperty("pkc.proof.soonShare", "0.6"));
    private static final int SECTORS = Integer.getInteger("pkc.proof.sectors", 8);
    private static final double THIN_LATE = Double.parseDouble(System.getProperty("pkc.proof.thinLate", "0.4"));
    private static final double THIN_SHARE = Double.parseDouble(System.getProperty("pkc.proof.thinShare", "0.25"));
    private static final int THIN_MOST = Integer.getInteger("pkc.proof.thinMost", PARTED ? 600 : 20000);
    private static final int PARTED_AFTER = Integer.getInteger("pkc.proof.partedAfter", 4);
    private static final int PARTED_MOST = Integer.getInteger("pkc.proof.partedMost", 2000);
    private static final int LEAN = Integer.getInteger("pkc.proof.lean", PARTED ? 2000 : 0);
    private static final int LEAN_LEVEL = Integer.getInteger("pkc.proof.leanLevel", PARTED ? 2000 : 0);
    private static final int LEAN_SETS = Integer.getInteger("pkc.proof.leanSets", PARTED ? 512 : 16);
    private static final double GLANCE = Double.parseDouble(System.getProperty("pkc.proof.glance", "0.4"));
    private static final int LEAN_STALE = Integer.getInteger("pkc.proof.leanStale", 3);
    private static final double LEAN_RISE = Double.parseDouble(System.getProperty("pkc.proof.leanRise", "2"));
    private static final double LEAN_FINER = Double.parseDouble(System.getProperty("pkc.proof.leanFiner", "0.6"));
    private static final double LEAN_LEFT = Double.parseDouble(System.getProperty("pkc.proof.leanLeft", "6"));
    private static final int SPEEDS_APART = Integer.getInteger("pkc.heights.apart", 1500);
    private static final int DECIDED_MOST = Integer.getInteger("pkc.proof.decidedMost", PARTED ? 0 : 600);
    private static final boolean EARLY = !"false".equals(System.getProperty("pkc.proof.early"));
    private static final int SPLIT_PRESSES = 4000;
    private static final String SHAPES = "16x12x3,16x12x3,16x12x3,32x12x12";
    Pass cell = SPLIT == null ? null : passes(SPLIT, System.getProperty("pkc.proof.split.near", "0.01"), "1", System.getProperty("pkc.proof.split.tiles", "2"), SHAPES).get(0);
    static final boolean BACK = !"false".equals(System.getProperty("pkc.proof.back"));
    static final boolean FIELD = !"false".equals(System.getProperty("pkc.proof.field"));
    private static final long FIELD_SHARE = 2L;
    private static final String SPLIT = System.getProperty("pkc.proof.split");

    private static final boolean RACES = !"false".equals(System.getProperty("pkc.proof.race"));
    private static final double FRESH = Double.parseDouble(System.getProperty("pkc.proof.fresh", "0.7"));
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
        int laps;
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
        if (!RACES || problem.modes != null || nanos <= 0) return null;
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
                    own.laps++;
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
            tell("DECIDED %s seconds %.2f", (report.found ? "found by the race in lap " : "refused by the race in lap ") + race.laps, race.seconds);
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
        return passes(System.getProperty("pkc.proof.sets", PARTED ? "b1,1,1,1,1,s1" : "b1,1,1,1,1,4,p4"), System.getProperty("pkc.proof.near", PARTED ? "0.02,0.02,0.02,0.02,0.01,0.004" : "0.02,0.02,0.02,0.01,0.005,0.004,0.004"),
                System.getProperty("pkc.proof.coarse", PARTED ? "3,3,1,1,0.25,0.06" : "3,3,1,0.25,0.06"), System.getProperty("pkc.proof.tiles", "2,2,2,2,1"), System.getProperty("pkc.proof.shapes", SHAPES));
    }

    private static List<Pass> passes(String set, String near, String coarse, String tile, String form) {
        String[] sets = set.split(",");
        String[] shapes = form.split(",");
        String[] nears = near.split(",");
        String[] wides = coarse.split(",");
        String[] tiles = tile.split(",");
        List<Pass> out = new ArrayList<Pass>();
        String[] onces = System.getProperty("pkc.proof.once", "0").split(",");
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

    List<ExactLand.Move> landed;

    private double speeds(int pass) {
        String own = SPEEDS[Math.min(pass, SPEEDS.length - 1)];
        if (!own.equals("auto")) return Double.parseDouble(own);
        boolean wet = problem.liquids != null && problem.liquids.size() > 0 || problem.map != null && problem.map.slimes() > 0;
        boolean few = trail != null && pass > 3 && trail.size() <= SPEEDS_APART;
        return wet && !few ? WET_SPEEDS : 0.0;
    }

    private int rise;
    private int stale;
    private int[] leaned;

    private int[] leanedLevel;

    private boolean cuttable() {
        return PARTED && trail.size() <= PARTED_MOST;
    }

    private int[] lean(int sets) {
        if (LEAN <= 0 || trail == null || cuttable() && leaned == null) return null;
        return leaned = lean(sets, LEAN, trail.kept, leaned);
    }

    private int[] leanLevel(int sets) {
        if (LEAN <= 0 || LEAN_LEVEL <= 0 || trail == null || cuttable() && leanedLevel == null) return null;
        return leanedLevel = lean(sets, LEAN_LEVEL, trail.level, leanedLevel);
    }

    private int[] lean(int sets, int budget, List<Integer> kept, int[] before) {
        int[] out = new int[problem.horizon + 2];
        double room = budget * Math.pow(LEAN_RISE, rise);
        for (int t = 0; t < out.length; t++) {
            int places = t < kept.size() ? kept.get(t) : 0;
            out[t] = Math.max(sets, places == 0 ? sets : (int) Math.min(LEAN_SETS, room / places));
            if (before != null) out[t] = Math.max(out[t], before[t]);
        }
        return out;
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
        if (FIELD && problem.map != null && (ExactWater.ON || !problem.map.webbed())) {
            boolean shared = field != null && field.horizon >= problem.horizon;
            if (!shared) field = field(nanos / FIELD_SHARE);
            if (field == null) tell("FIELD left out");
            else {
                ahead.add(field);
                if (!shared) report.seconds += field.seconds;
                tell("FIELD pads %d options %d seconds %.2f", field.pads.length, field.options, field.seconds);
            }
        }
        ExactSetShape usual = ExactSetShape.USUAL;
        if (!LEAD.isEmpty()) {
            trail = ExactRivalParts.lead(new java.io.File(LEAD), problem, usual);
            tell("LEAD to tick %d %s", trail.last, trail.kept);
        }
        if (decide != null && ExactRivalWaist.stored(problem)) {
            waist(report, null, deadline);
            return report;
        }
        int turns = passes.size() + (refine == null ? 0 : rounds);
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
                    pass.sets, pass.near * Math.pow(LEAN_FINER, rise), prune, deadline - System.nanoTime(), watch);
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
            search.through = gate != null || i + 1 < turns || cell != null || decide != null || LEAN > 0;
            double joined = speeds(i);
            search.speeds = joined;
            search.rough = pass.rough();
            ProofSearch.Result r = search.run(problem.first(rules, pass.box, pass.paired, pass.shape));
            last = r;
            report.passes++;
            report.nodes += r.nodes;
            report.made += r.made;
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
            if (i + 1 == turns && cell != null) {
                split(report, r, tiles, deadline);
                break;
            }
            if (!search.through) break;
            if (search.once > 0.0) {
                tell("ONCE repeated %d", r.repeated);
                trail = ProofTrail.once(r.layers, problem.horizon);
                trail.rounded |= joined > 0.0;
                r.layers.clear();
                tell("KEPT %s", trail.kept);
                continue;
            }
            if (BACK) {
                ExactBack back = new ExactBack(rules, problem.goal, threads);
                back.rough = pass.rough();
                long begin = System.nanoTime();
                boolean any = pulled(back, r.layers, search.unsupported || search.leftRegion);
                double seconds = (System.nanoTime() - begin) / 1e9;
                report.seconds += seconds;
                tell("BACK edges %d open %d seconds %.2f linked %s kept %s", back.edges, back.open, seconds, back.linked, back.kept);
                if (!any) {
                    report.open = null;
                    if (!search.leftRegion && !search.unsupported) report.refused = problem.horizon;
                    break;
                }
            }
            trail = new ProofTrail(r.layers, BACK);
            trail.rounded |= joined > 0.0;
            for (int t = 0; watch != null && t < r.layers.size(); t++) {
                List<ProofSearch.Entry> alive = new ArrayList<ProofSearch.Entry>();
                for (ProofSearch.Entry e : r.layers.get(t)) if (e.alive) alive.add(e);
                watch.layer(t, alive);
            }
            tell("KEPT %s", trail.kept);
            if (!LEAD_TO.isEmpty()) ExactRivalParts.saveLead(new java.io.File(LEAD_TO), r.layers, trail.rounded, ExactRivalParts.question(problem), usual);
            if (race != null) race.offer(trail, r.layers);
            boolean late = pass.parted;
            boolean shrunk = late && same != pass && !PARTED || trail.size() < (late ? WORTH_LATE : WORTH_AGAIN) * before;
            if (late && same != pass && !PARTED) again = AGAIN;
            before = trail.size();
            same = pass;
            if (again > 0 && shrunk && i > 0 && i < passes.size()) {
                again--;
                i--;
                r.layers.clear();
                continue;
            }
            if (raced()) break;
            boolean few = cuttable() && i + 1 >= PARTED_AFTER;
            boolean end = i + 1 >= passes.size() || few || passes.get(i + 1).paired && trail.size() > PAIRED_MOST;
            if (PARTED && EARLY && decide != null && i + 1 >= PARTED_AFTER && !few && !pass.rough()) {
                if (decided(report, r, Math.min((deadline - System.nanoTime()) / 10, (long) (1.0e9 * Math.max(1.0, GLANCE * r.seconds))), false) != Decide.UNKNOWN) break;
            }
            if (LEAN > 0 && end && pass.parted && (shrunk || rise == 0 || !few && stale < LEAN_STALE) && deadline - System.nanoTime() > LEAN_LEFT * 1.0e9 * r.seconds) {
                stale = shrunk ? 0 : stale + 1;
                rise++;
                again = 0;
                i--;
                r.layers.clear();
                continue;
            }
            boolean soon = !late && !end && passes.get(i + 1).parted && trail.size() <= SOON_MOST;
            if (EARLY && decide != null && i > 0 && !pass.rough() && trail.size() <= THIN_MOST) {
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
                boolean waist = ExactRivalWaist.FIRST > 0.0 && !report.unsupported && !report.leftRegion;
                if (decided(report, r, waist ? (long) (ExactRivalWaist.FIRST * left) : left, false) == Decide.UNKNOWN && waist) waist(report, r, deadline);
                break;
            }
            if (EARLY && soon && decide != null && !pass.rough() && race == null) race = race(r, deadline - System.nanoTime());
            if (EARLY && decide != null && !pass.rough() && (soon && race == null || late && trail.size() <= DECIDED_MOST)) {
                long left = deadline - System.nanoTime();
                if (decided(report, r, soon ? (long) (SOON_SHARE * left) : trail.size() > PAIRED_MOST ? left : left / 3, false) != Decide.UNKNOWN) break;
            }
            r.layers.clear();
            if (i + 1 >= passes.size() && (report.open == null || refine == null || !refine.refine(report.open, problem.horizon))) break;
        }
        return report;
    }

    private void waist(ExactReport report, ProofSearch.Result r, long deadline) throws Exception {
        long begin = System.nanoTime();
        ExactRivalWaist waist = new ExactRivalWaist(problem, ahead, this::halted, deadline);
        waist.say = say;
        waist.rounded |= trail != null && trail.rounded;
        waist.gate = gate;
        if (decide instanceof ExactDuel) waist.learned = ((ExactDuel) decide).lines();
        int verdict = waist.decide(r == null ? null : r.layers, threads);
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.found = verdict == Decide.FOUND;
        landed = waist.found;
        settle(report, verdict);
        tell("DECIDED %s at the waist seconds %.2f", verdict == Decide.FOUND ? "found" : verdict == Decide.REFUSED ? "refused" : "unknown", (System.nanoTime() - begin) / 1e9);
    }

    private int decided(ExactReport report, ProofSearch.Result r, long nanos, boolean thin) throws Exception {
        long begin = System.nanoTime();
        decide.pace(r.seconds);
        int verdict = thin ? decide.thin(trail, r.layers, nanos) : decide.decide(trail, r.layers, nanos);
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.found = verdict == Decide.FOUND;
        tell("DECIDED %s seconds %.2f", verdict == Decide.FOUND ? "found" : verdict == Decide.REFUSED ? "refused" : "unknown", (System.nanoTime() - begin) / 1e9);
        if (verdict == Decide.UNKNOWN && decide.thinned()) {
            boolean rounded = trail.rounded;
            trail = new ProofTrail(r.layers, true);
            trail.rounded = rounded;
            tell("THINNED %s", trail.kept);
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

    private void split(ExactReport report, ProofSearch.Result r, ProofTiles tiles, long deadline) throws InterruptedException {
        long begin = System.nanoTime();
        ExactSplit split = new ExactSplit(problem, cell.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, cell.tile), cell, ahead, stopped, deadline);
        split.unsupported = report.unsupported;
        boolean refused = split.refuse(r.layers, r.goal, threads);
        report.nodes += split.nodes;
        report.made += split.made;
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.unsupported |= split.unsupported;
        report.leftRegion |= split.leftRegion;
        report.stopped = !refused && split.stuck == null;
        tell("SPLIT refused %s cells %d closed %d left %d deepest %d nodes %d made %d seconds %.2f", refused, split.cells, split.refused, split.left(), split.deepest,
                split.nodes, split.made, (System.nanoTime() - begin) / 1e9);
        if (!refused) return;
        report.open = null;
        if (!report.unsupported && !report.leftRegion) report.refused = problem.horizon;
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
    }
}
