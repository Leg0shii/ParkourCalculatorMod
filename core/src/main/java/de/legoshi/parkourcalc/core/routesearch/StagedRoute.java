package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class StagedRoute {

    public interface Setup {

        RouteSearchConfig config(DistanceField field);

        List<Simulator> workers();

        DistanceField field(Vec3dCore from, AABB region);

        default void rest(long worked) {
        }
    }

    private static final long SLICE_NANOS = 200_000_000L;
    private static final double[][] MEMBERS = members(System.getProperty("pkc.route.stagedMembers", "0,1;4,1;4,0.34"));

    private static final int[] LADDER_WIDTHS = widths(System.getProperty("pkc.route.stagedLadder", "100,300,300"));
    private static final double[] LADDER_CAPS = caps(System.getProperty("pkc.route.stagedLadderCaps", "1,2,2"));
    private static final int[] LADDER_DEAD = widths(System.getProperty("pkc.route.stagedLadderDead", "10,10,1000"));
    private static final int[] TOP_WIDTHS = widths(System.getProperty("pkc.route.stagedTopLadder", "1000"));
    private static final double[] TOP_CAPS = caps(System.getProperty("pkc.route.stagedTopLadderCaps", "14"));
    private static final int[] TOP_DEAD = widths(System.getProperty("pkc.route.stagedTopLadderDead", "10"));
    private static final long WIDE_FROM = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedWideFrom", "3")) * 1e6);
    private static final long EXACT_WAIT = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedExactWait", "5")) * 1e6);
    private static final int LADDER_TICKS = Integer.getInteger("pkc.route.stagedLadderTicks", 80);
    private static final boolean CATCH = Boolean.parseBoolean(System.getProperty("pkc.route.stagedCatch", "true"));
    private static final int SETTLE_TICKS = Integer.getInteger("pkc.route.stagedSettleTicks", 24);
    private static final float[] SETTLE_TURNS = {0f, 22.5f};
    private static final int SETTLE_FAST = Integer.getInteger("pkc.route.stagedSettleFast", 6);
    private static final long SETTLE_RETRY = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedSettleRetry", "1")) * 1e6);
    private static final long LADDER_SLICE_NANOS = 30_000_000L;
    private static final boolean FAIR = !"false".equals(System.getProperty("pkc.route.stagedFair"));
    private static final boolean BESIDE = !"false".equals(System.getProperty("pkc.route.stagedBeside"));
    private static final long LADDER_WAIT_NANOS = (long) (Double.parseDouble(System.getProperty("pkc.route.stagedLadderWait", "0.3")) * 1e9);

    private static int[] widths(String spec) {
        String trimmed = spec.trim();
        if (trimmed.isEmpty() || trimmed.equals("off") || trimmed.equals("false")) {
            return new int[0];
        }
        String[] parts = trimmed.split(",");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Integer.parseInt(parts[i].trim());
        }
        return out;
    }

    private static double[] caps(String spec) {
        String[] parts = spec.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Double.parseDouble(parts[i].trim()) * 1e6;
        }
        return out;
    }

    private static double[][] members(String spec) {
        String[] parts = spec.split(";");
        double[][] out = new double[parts.length][];
        for (int i = 0; i < parts.length; i++) {
            String[] f = parts[i].split(",");
            out[i] = new double[]{Double.parseDouble(f[0].trim()), Double.parseDouble(f[1].trim())};
        }
        return out;
    }

    private final Simulator sim;
    private final FastWorld world;
    private final FastWorld[] timeline;
    private final Checkpoint start;
    private final int startRow;
    private final InputRow template;
    private final RouteGoal goal;
    private final DistanceField field;
    private final RouteSearch.Patches patches;
    private final Setup setup;
    private final int landers;
    private final List<int[]> anchors;
    private final boolean beside;
    private final List<List<int[]>> plans = new ArrayList<List<int[]>>();
    private DistanceField exact;
    private int exactPlan = -1;
    private final StringBuilder note = new StringBuilder();
    private final List<String> trail = new ArrayList<String>();
    private volatile boolean cancelled;
    private volatile RouteSearch search;
    private volatile int stage;
    private volatile boolean wide;
    private final java.util.concurrent.atomic.AtomicLong sims = new java.util.concurrent.atomic.AtomicLong();

    public long simTicks() {
        return sims.get();
    }

    public StagedRoute(Simulator sim, FastWorld world, FastWorld[] timeline, Checkpoint start, int startRow,
                       InputRow template, RouteGoal goal, DistanceField field, RouteSearch.Patches patches, Setup setup,
                       int landers) {
        this.sim = sim;
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.startRow = startRow;
        this.template = template;
        this.goal = goal;
        this.field = field;
        this.patches = patches == null ? RouteSearch.Patches.NONE : patches;
        this.setup = setup;
        this.landers = landers;
        sim.restoreCheckpoint(start);
        List<int[]> onPath = field == null ? new ArrayList<int[]>() : field.anchors(RouteProbe.read(sim));
        List<int[]> other = new ArrayList<int[]>();
        if (field != null && EXACT_WAIT >= 0L) {
            exact = field.exactTops();
            if (exact != null) other = exact.anchors(RouteProbe.read(sim), true);
        }
        boolean differs = false;
        for (int[] stop : other) {
            differs |= stop[0] == DistanceField.ANCHOR_TOP;
        }
        this.beside = onPath.isEmpty() && !differs && field != null && BESIDE;
        List<int[]> old = beside ? field.anchorsBeside(RouteProbe.read(sim)) : onPath;
        this.anchors = old.isEmpty() && differs ? other : old;
        if (!old.isEmpty()) {
            plans.add(old);
        }
        if (old.size() > 1) {
            plans.add(Collections.singletonList(old.get(old.size() - 1)));
        }
        if (differs) {
            exactPlan = plans.size();
            plans.add(other);
        }
    }

    private DistanceField toward(Plan plan, boolean last) {
        if (last) {
            return plan.id == exactPlan ? exact : field;
        }
        DistanceField built = setup.field(plan.at, target(plan.targets.get(plan.index), plan.loose).region());
        DistanceField tops = plan.id == exactPlan && plan.targets.get(plan.index)[0] != DistanceField.ANCHOR_TOP ? built.exactTops() : null;
        return tops == null ? built : tops;
    }

    public int stages() {
        return anchors.size();
    }

    public int stage() {
        return stage;
    }

    public boolean wide() {
        return wide;
    }

    public boolean onPath() {
        return !beside && !anchors.isEmpty();
    }

    public String note() {
        synchronized (note) {
            return note.toString();
        }
    }

    public List<String> trail() {
        synchronized (trail) {
            return new ArrayList<String>(trail);
        }
    }

    public void cancel() {
        cancelled = true;
        RouteSearch s = search;
        if (s != null) {
            s.cancel();
        }
    }

    public List<InputRow> run(long budgetNanos) {
        return run(budgetNanos, Long.MAX_VALUE);
    }

    public List<InputRow> run(long budgetNanos, long simBudget) {
        if (plans.isEmpty()) {
            return null;
        }
        long began = System.nanoTime();
        long end = began + budgetNanos;
        Plan[] running = new Plan[plans.size()];
        for (int i = 0; i < running.length; i++) {
            running[i] = new Plan(i, plans.get(i), began, end);
        }
        try {
            int live = running.length;
            int turn = 0;
            while (!cancelled && live > 0 && System.nanoTime() < end) {
                if (simBudget != Long.MAX_VALUE) {
                    long used = sims.get();
                    for (Plan plan : running) {
                        used += plan.running();
                    }
                    if (used >= simBudget) {
                        break;
                    }
                }
                Plan plan = FAIR ? least(running) : running[turn++ % running.length];
                if (plan == null || plan.dead) {
                    continue;
                }
                long stepped = System.nanoTime();
                List<InputRow> rows = plan.step();
                if (rows != null) {
                    return cancelled ? null : rows;
                }
                if (plan.dead) {
                    live--;
                }
                setup.rest(System.nanoTime() - stepped);
            }
            return null;
        } finally {
            for (Plan plan : running) {
                plan.close();
            }
            search = null;
        }
    }

    private static Plan least(Plan[] running) {
        Plan pick = null;
        Plan idle = null;
        for (Plan plan : running) {
            if (plan.dead) {
                continue;
            }
            if (plan.waited) {
                plan.waited = false;
                if (idle == null || plan.spent() < idle.spent()) {
                    idle = plan;
                }
                continue;
            }
            if (pick == null || plan.spent() < pick.spent()) {
                pick = plan;
            }
        }
        return pick != null ? pick : idle;
    }

    private RouteGoal target(int[] anchor, boolean loose) {
        if (anchor[0] == DistanceField.ANCHOR_TOP) {
            return new TopGoal(exact.standArea(anchor[1], anchor[3], anchor[2]));
        }
        if (anchor[0] == DistanceField.ANCHOR_WATER) {
            return new WaterGoal(anchor[1], anchor[2], anchor[3], anchor[4]);
        }
        return new ColumnGoal(anchor[1], anchor[2], anchor[3], anchor[4], loose);
    }

    private static List<java.util.Set<InputRow.Key>> settleCombos() {
        List<java.util.Set<InputRow.Key>> out = new ArrayList<java.util.Set<InputRow.Key>>();
        InputRow.Key[][] sides = {{InputRow.Key.W}, {InputRow.Key.W, InputRow.Key.A}, {InputRow.Key.W, InputRow.Key.D},
                {InputRow.Key.S}, {InputRow.Key.S, InputRow.Key.A}, {InputRow.Key.S, InputRow.Key.D}, {InputRow.Key.A},
                {InputRow.Key.D}};
        for (int sneak = 1; sneak >= 0; sneak--) {
            for (InputRow.Key[] side : sides) {
                java.util.Set<InputRow.Key> keys = java.util.EnumSet.noneOf(InputRow.Key.class);
                Collections.addAll(keys, side);
                if (sneak == 1) {
                    keys.add(InputRow.Key.SNEAK);
                }
                out.add(keys);
            }
        }
        return out;
    }

    private InputRow settleRow(java.util.Set<InputRow.Key> keys, float turn) {
        InputRow row = new InputRow();
        if (template != null) {
            row.copyEffectsFrom(template);
            row.setHotbarSlot(template.getHotbarSlot());
        }
        for (InputRow.Key k : keys) {
            row.setKeyActive(k, true);
        }
        row.setYaw(turn == 0f ? null : Float.valueOf(turn));
        return row;
    }

    private RouteProbe settleTick(InputRow row, int rowIndex) {
        sim.setBlockPatches(patches.at(startRow + rowIndex));
        sim.applyInput(row);
        sim.tick();
        sims.incrementAndGet();
        return RouteProbe.read(sim);
    }

    private List<InputRow> settle(RouteGoal strict, int rowsBefore) {
        Checkpoint base = sim.saveCheckpoint();
        List<java.util.Set<InputRow.Key>> combos = settleCombos();
        List<InputRow> best = null;
        Checkpoint[] after = new Checkpoint[SETTLE_TICKS];
        for (float turn : SETTLE_TURNS) {
            for (java.util.Set<InputRow.Key> first : combos) {
                sim.restoreCheckpoint(base);
                int held = 0;
                boolean hit = false;
                for (int k = 0; k < SETTLE_TICKS && (best == null || k + 1 < best.size()); k++) {
                    RouteProbe probe = settleTick(settleRow(first, k == 0 ? turn : 0f), rowsBefore + k);
                    if (strict.reached(probe)) {
                        best = new ArrayList<InputRow>();
                        for (int i = 0; i <= k; i++) {
                            best.add(settleRow(first, i == 0 ? turn : 0f));
                        }
                        hit = true;
                        break;
                    }
                    if (probe.medium != Medium.LADDER) {
                        break;
                    }
                    after[held++] = sim.saveCheckpoint();
                }
                if (hit) {
                    continue;
                }
                for (int k = 0; k < held; k++) {
                    for (java.util.Set<InputRow.Key> second : combos) {
                        if (second == first || (best != null && k + 2 >= best.size())) {
                            continue;
                        }
                        sim.restoreCheckpoint(after[k]);
                        for (int j = 0; k + 1 + j < SETTLE_TICKS && (best == null || k + 2 + j < best.size()); j++) {
                            RouteProbe probe = settleTick(settleRow(second, 0f), rowsBefore + k + 1 + j);
                            if (strict.reached(probe)) {
                                best = new ArrayList<InputRow>();
                                for (int i = 0; i <= k; i++) {
                                    best.add(settleRow(first, i == 0 ? turn : 0f));
                                }
                                for (int i = 0; i <= j; i++) {
                                    best.add(settleRow(second, 0f));
                                }
                                break;
                            }
                            if (probe.medium != Medium.LADDER) {
                                break;
                            }
                        }
                    }
                }
            }
        }
        sim.setBlockPatches(Collections.<BlockPatch>emptyList());
        return best;
    }

    private final class Plan {

        private final int id;
        private final List<int[]> targets;
        private final long began;
        private final long end;
        private final List<InputRow> rows = new ArrayList<InputRow>();
        private Checkpoint from = start;
        private Vec3dCore at;
        private int index;
        private Leg leg;
        private boolean dead;
        private boolean strictOnly;
        private boolean loose;
        private DistanceField toward;
        private int towardIndex = -1;
        private List<InputRow> backup;
        private long spent;
        private boolean waited;

        long spent() {
            return spent + running() + (id == exactPlan && id > 0 ? EXACT_WAIT : 0L);
        }

        Plan(int id, List<int[]> targets, long began, long end) {
            this.id = id;
            this.targets = targets;
            this.began = began;
            this.end = end;
            sim.restoreCheckpoint(start);
            this.at = sim.getCurrentPosition();
        }

        List<InputRow> step() {
            if (leg == null) {
                boolean last = index == targets.size();
                loose = CATCH && !last && !strictOnly && targets.get(index)[0] == DistanceField.ANCHOR_LADDER;
                RouteGoal target = last ? goal : target(targets.get(index), loose);
                if (towardIndex != index) {
                    toward = StagedRoute.this.toward(this, last);
                    towardIndex = index;
                }
                leg = new Leg(from, rows.size(), target, toward, end, backup == null ? 0L : SETTLE_RETRY, id == exactPlan);
                stage = Math.max(stage, index);
            }
            leg.step();
            waited = leg.idle;
            leg.idle = false;
            if (leg.rows == null && leg.over && backup != null && !cancelled) {
                leg.rows = backup;
                leg.how = "kept the slow catch";
            }
            if (leg.rows != null) {
                List<InputRow> found = leg.rows;
                if (backup != null) {
                    if (backup.size() < found.size()) {
                        found = backup;
                        leg.rows = found;
                        leg.how = leg.how + ", the slow catch is shorter";
                    }
                    backup = null;
                } else if (loose) {
                    RouteGoal strict = target(targets.get(index), false);
                    sim.restoreCheckpoint(from);
                    for (int k = 0; k < found.size(); k++) {
                        sim.setBlockPatches(patches.at(startRow + rows.size() + k));
                        sim.applyInput(found.get(k));
                        sim.tick();
                    }
                    List<InputRow> more = strict.reached(RouteProbe.read(sim)) ? new ArrayList<InputRow>()
                            : settle(strict, rows.size() + found.size());
                    sim.setBlockPatches(Collections.<BlockPatch>emptyList());
                    if (more == null) {
                        leg.how = leg.how + ", catch of " + found.size() + " ticks does not settle";
                        leg.rows = null;
                        closeLeg();
                        strictOnly = true;
                        return null;
                    }
                    leg.how = leg.how + ", settled in " + more.size();
                    found = new ArrayList<InputRow>(found);
                    found.addAll(more);
                    leg.rows = found;
                    if (more.size() > SETTLE_FAST && SETTLE_RETRY > 0L) {
                        backup = found;
                        leg.how = leg.how + ", trying the strict goal for a shorter one";
                        closeLeg();
                        strictOnly = true;
                        return null;
                    }
                }
                closeLeg();
                strictOnly = false;
                sim.restoreCheckpoint(from);
                for (int k = 0; k < found.size(); k++) {
                    sim.setBlockPatches(patches.at(startRow + rows.size() + k));
                    sim.applyInput(found.get(k));
                    sim.tick();
                }
                sim.setBlockPatches(Collections.<BlockPatch>emptyList());
                rows.addAll(found);
                from = sim.saveCheckpoint();
                at = sim.getCurrentPosition();
                index++;
                if (index > targets.size()) {
                    dead = true;
                    return rows;
                }
            } else if (leg.over) {
                closeLeg();
                dead = true;
            }
            return null;
        }

        void close() {
            if (leg != null) {
                closeLeg();
            }
        }

        long running() {
            return leg == null ? 0L : leg.used();
        }

        private void closeLeg() {
            String label = plans.size() > 1 ? "plan " + (id + 1) + " " : "";
            String tried = leg.lander.trail().toString();
            spent += leg.used();
            String line = leg.close();
            synchronized (note) {
                note.append(String.format(Locale.ROOT, "%s%sstage %d of %d %s at %.1fs %s", note.length() == 0 ? "" : ", ",
                        label, index + 1, targets.size() + 1, leg.rows == null ? "nothing" : leg.rows.size() + " ticks",
                        (System.nanoTime() - began) / 1e9, line));
            }
            synchronized (trail) {
                trail.add(label + "stage " + (index + 1) + " " + tried);
            }
            leg = null;
        }
    }

    private final class Leg {

        private final RouteSearch[] members = new RouteSearch[MEMBERS.length];
        private final int[] widths;
        private final double[] caps;
        private final int[] costs;
        private final RouteSearch[] ranked;
        private final RouteLander lander;
        private final long end;
        private final long cap;
        private final Checkpoint from;
        private final int offset;
        private final RouteGoal target;
        private final DistanceField toward;
        private final List<Simulator> workers;
        private final StringBuilder ladder = new StringBuilder();
        private List<InputRow> rows;
        private String how = "";
        private int turn;
        private int rung;
        private long waitUntil;
        private boolean built;
        private boolean idle;
        private int live = MEMBERS.length;
        private boolean over;

        Leg(Checkpoint from, int offset, RouteGoal target, DistanceField toward, long end, long cap, boolean tops) {
            this.widths = tops ? TOP_WIDTHS : LADDER_WIDTHS;
            this.caps = tops ? TOP_CAPS : LADDER_CAPS;
            this.costs = tops ? TOP_DEAD : LADDER_DEAD;
            this.ranked = new RouteSearch[widths.length];
            this.end = end;
            this.cap = cap;
            this.from = from;
            this.offset = offset;
            this.target = target;
            this.toward = toward;
            this.workers = setup.workers();
            if (ranked.length == 0) {
                build();
            }
            FastWorld[] worlds = null;
            if (timeline != null) {
                worlds = new FastWorld[timeline.length];
                for (int i = 0; i < worlds.length; i++) {
                    worlds[i] = timeline[Math.min(timeline.length - 1, i + offset)];
                }
            }
            WaveRoute wave = new WaveRoute(worlds != null ? worlds[0] : world, from, target, toward, template).timeline(worlds);
            this.lander = new RouteLander(wave, landers);
        }

        private void build() {
            built = true;
            for (int m = 0; m < members.length; m++) {
                RouteSearchConfig config = setup.config(toward);
                config.momentumWeight = MEMBERS[m][0];
                config.beamWidth = Math.max(1, (int) Math.round(config.beamWidth * MEMBERS[m][1]));
                members[m] = new RouteSearch(sim, from, startRow + offset, template, target, config, patches);
                if (workers != null && workers.size() > 1) {
                    members[m].setWorkers(workers);
                }
            }
        }

        private RouteSearch rung(int i) {
            if (ranked[i] == null) {
                RouteSearchConfig config = setup.config(toward);
                config.beamWidth = widths[i];
                config.landingDeadCost = costs[Math.min(i, costs.length - 1)];
                config.landingValue = true;
                config.goalFunnel = true;
                config.maxTicks = Math.min(config.maxTicks, LADDER_TICKS);
                if (config.nearMisses <= 0) {
                    config.nearMisses = 200;
                }
                ranked[i] = new RouteSearch(sim, from, startRow + offset, template, target, config, patches);
                if (workers != null && workers.size() > 1) {
                    ranked[i].setWorkers(workers);
                }
            }
            return ranked[i];
        }

        private boolean climb() {
            if (rung >= ranked.length) {
                return false;
            }
            if (waitUntil != 0L) {
                if (lander.promising() && System.nanoTime() < waitUntil) {
                    idle = true;
                    try {
                        Thread.sleep(5L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return true;
                }
                waitUntil = 0L;
                rung++;
                return rung < ranked.length;
            }
            if (used() >= WIDE_FROM) {
                wide = true;
            }
            RouteSearch s = rung(rung);
            search = s;
            if (cancelled) {
                return true;
            }
            RouteSearch.Status status = s.run(Math.min(LADDER_SLICE_NANOS, Math.max(1L, end - System.nanoTime())));
            lander.offer(s.nearMisses(), MEMBERS.length + rung);
            if (status == RouteSearch.Status.FOUND) {
                rows = s.rows();
                how = "beam w" + widths[rung];
                return true;
            }
            double cap = caps[Math.min(rung, caps.length - 1)];
            if (status != RouteSearch.Status.RUNNING || s.simTicks() >= cap) {
                ladder.append(String.format(Locale.ROOT, " w%d %s depth %d %.2fM", widths[rung],
                        status == RouteSearch.Status.RUNNING ? "capped" : "ended", s.depth(), s.simTicks() / 1e6));
                if (status == RouteSearch.Status.RUNNING) {
                    s.cancel();
                    s.run(1_000_000L);
                }
                waitUntil = System.nanoTime() + LADDER_WAIT_NANOS;
            }
            return true;
        }

        void step() {
            if (!cancelled && rows == null && climb()) {
                List<InputRow> landed = lander.best();
                if (rows == null && landed != null) {
                    rows = landed;
                    how = lander.note() + " w" + widths[Math.min(rung, ranked.length - 1)];
                }
                over = rows != null || cancelled || System.nanoTime() >= end || (cap > 0L && used() >= cap);
                return;
            }
            if (!built) {
                wide = true;
                build();
            }
            for (int tries = 0; tries < members.length && !cancelled && rows == null; tries++) {
                int member = turn++ % members.length;
                RouteSearch s = members[member];
                if (s.status() != RouteSearch.Status.RUNNING) {
                    continue;
                }
                search = s;
                if (cancelled) {
                    break;
                }
                RouteSearch.Status status = s.run(Math.min(SLICE_NANOS, Math.max(1L, end - System.nanoTime())));
                lander.offer(s.nearMisses(), member);
                if (status == RouteSearch.Status.FOUND) {
                    rows = s.rows();
                    how = "beam";
                } else if (status != RouteSearch.Status.RUNNING) {
                    live--;
                }
                break;
            }
            List<InputRow> landed = lander.best();
            if (rows == null && landed != null) {
                rows = landed;
                how = lander.note();
            }
            over = rows != null || live <= 0 || cancelled || System.nanoTime() >= end || (cap > 0L && used() >= cap);
        }

        long used() {
            long used = 0L;
            for (RouteSearch s : ranked) {
                if (s != null) {
                    used += s.simTicks();
                }
            }
            for (RouteSearch s : members) {
                if (s != null) {
                    used += s.simTicks();
                }
            }
            return used;
        }

        String close() {
            int depth = 0;
            int misses = 0;
            long used = 0L;
            for (int pass = 0; pass < 2; pass++) {
                for (RouteSearch s : pass == 0 ? ranked : members) {
                    if (s == null) {
                        continue;
                    }
                    if (s.status() == RouteSearch.Status.RUNNING) {
                        s.cancel();
                        s.run(1_000_000L);
                    }
                    depth = Math.max(depth, s.depth());
                    misses += s.nearMisses().size();
                    used += s.simTicks();
                }
            }
            sims.addAndGet(used);
            String line = String.format(Locale.ROOT, "(%s, depth %d, misses %d, tries %d, sims %.2fM%s)",
                    how.isEmpty() ? "no hit" : how, depth, misses, lander.tries(), used / 1e6,
                    ladder.length() == 0 ? "" : "," + ladder);
            lander.close();
            return line;
        }
    }
}
