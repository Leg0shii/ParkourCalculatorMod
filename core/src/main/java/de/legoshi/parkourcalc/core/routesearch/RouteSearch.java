package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.StandPatch;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.InputRow.Key;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

public final class RouteSearch {

    public enum Status { RUNNING, FOUND, EXHAUSTED, LIMIT, CANCELLED }

    public interface Patches {
        Patches NONE = new Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return Collections.emptyList();
            }
        };

        List<BlockPatch> at(int row);
    }

    private static final boolean SCREENED = !"false".equals(System.getProperty("pkc.route.screenedGoals"));
    private static final boolean DETOURS = !"false".equals(System.getProperty("pkc.route.detours"));
    private static final Set<Key> CLIMB = RouteAction.combo(Key.W);
    private static final Set<Key> CREEP = RouteAction.combo(Key.W, Key.SNEAK);
    private static final Set<Key> CREEP_LEFT = RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK);
    private static final Set<Key> CREEP_RIGHT = RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK);
    private static final Set<Key> RUN = RouteAction.combo(Key.W, Key.SPRINT);
    private static final Set<Key> LEAP = RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP);
    private static final int BATCH_PER_WORKER = 64;
    private static final int SHARDS = 64;
    private static final int ARCHIVE_TRIALS = 4096;

    private static final ThreadFactory DAEMON = new ThreadFactory() {
        private final AtomicInteger count = new AtomicInteger();

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "pkc-route-worker-" + count.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    };

    private static final Comparator<Node> BY_SCORE = new Comparator<Node>() {
        @Override
        public int compare(Node a, Node b) {
            int c = Double.compare(a.score, b.score);
            if (c != 0) return c;
            return Long.compare(a.seq, b.seq);
        }
    };

    private final Simulator sim;
    private final RouteGoal goal;
    private final AABB region;
    private final RouteSearchConfig config;
    private final List<RouteAction> actions;
    private final List<Set<Key>> randomCombos;
    private final int maxHold;
    private final int lazyHold;
    private final java.util.ArrayDeque<List<Node>> held = new java.util.ArrayDeque<List<Node>>();
    private boolean lazyProbes;
    private final boolean phased;
    private final boolean countVisits;
    private boolean markedEarly;
    private final double cellScale;
    private final double horizontalScale;
    private final double verticalScale;
    private final boolean novelSlotsWanted;
    private final List<Expander> expanders = new ArrayList<Expander>();
    private ExecutorService pool;
    private final InputRow template;
    private final int startRow;
    private final Patches patches;
    private final double floorY;
    private final CellShards visited = new CellShards();
    private final Set<Long> seenAreas = new HashSet<Long>();
    private final Map<Long, Integer> areaVisits = new HashMap<Long, Integer>();
    private final List<RouteProbe> referenceProbes = new ArrayList<RouteProbe>();
    private final List<Double> referenceTurn = new ArrayList<Double>();
    private final List<ReferenceSample> referenceSamples = new ArrayList<ReferenceSample>();
    private int referenceGoalTick = -1;
    private RouteProbe layerBest;
    private double layerBestScore = Double.NaN;

    private List<Node> layer = new ArrayList<Node>();
    private final Map<Integer, List<Cands>> orphaned = new HashMap<Integer, List<Cands>>();
    private final RouteBeamRoom<Chunk> room = RouteBeamRoom.ofRun(CHUNK * 76);
    private final List<RouteAction> holds;
    private List<Node> lastCandidates = Collections.emptyList();
    private byte[] candidateMediums = new byte[0];
    private int ladderCandidates;
    private double ladderBest;
    private int candidateCount;
    private int layerIndex;
    private int depth;
    private Node goalHit;
    private volatile Status status = Status.RUNNING;
    private Node found;
    private final Map<Cell, Entry> archive = new HashMap<Cell, Entry>();
    private final List<Entry> archiveAll = new ArrayList<Entry>();
    private final List<List<Entry>> byDepth = new ArrayList<List<Entry>>();
    private int longest;
    private long round;
    private Step foundStep;
    private int sinceImproved;
    private int deadEntries;
    private long expanded;
    private long simTicks;
    private long elapsedNanos;
    private volatile boolean cancelRequested;
    private static final long REST_NANOS = 10_000_000L;

    public RouteSearch(Simulator sim, Checkpoint start, int startRow, InputRow template,
                       RouteGoal goal, RouteSearchConfig config, Patches patches) {
        this.sim = sim;
        this.goal = goal;
        this.region = goal.region();
        this.config = config;
        this.actions = config.actions();
        this.holds = config.holdActions();
        indexCombos();
        this.template = template;
        this.startRow = startRow;
        this.patches = patches == null ? Patches.NONE : patches;
        this.randomCombos = config.keyCombos();
        int longest = Math.max(1, config.randomHoldMax);
        for (int h : config.holdTicks) longest = Math.max(longest, h);
        int plain = 1;
        for (int h : config.holdTicks) plain = Math.max(plain, h);
        this.lazyHold = plain;
        int climb = 0;
        for (int c : config.ladderClimbTicks) climb = Math.max(climb, c);
        int entryHold = 0;
        for (int h : config.ladderEntryHolds) entryHold = Math.max(entryHold, h);
        this.maxHold = Math.max(Math.max(longest, config.ladderEntryTicks + entryHold), config.ladderApproachTicks + climb);
        expanders.add(new Expander(sim));
        sim.restoreCheckpoint(start);
        RouteProbe probe = RouteProbe.read(sim);
        this.floorY = probe.position.y - config.maxDrop;
        Node root = new Node(start, null, null, 0f, 0.0, probe, 0L, 1);
        if (config.reference != null && !config.reference.isEmpty()) {
            traceReference(start, config.reference);
        }
        this.phased = config.phaseShare > 0.0;
        this.countVisits = config.revisitCost != 0.0;
        this.cellScale = exactScale(config.cellSize);
        this.horizontalScale = exactScale(config.horizontalVelocityCell);
        this.verticalScale = exactScale(config.verticalVelocityCell);
        this.novelSlotsWanted = (int) Math.round(config.beamWidth * config.noveltyShare) > 0;
        this.lazyProbes = LAZY_STATES && !CHECK_TWINS && (PICK_UNSORTED || !phased) && referenceProbes.isEmpty()
                && (int) Math.round(config.beamWidth * config.noveltyShare) <= 0;
        if (goal.reached(probe)) {
            found = root;
            status = Status.FOUND;
        } else if (config.maxTicks <= 0) {
            status = Status.EXHAUSTED;
        } else {
            if (config.archive) {
                Entry first = new Entry(new Step(null, null, 0f, 0), start, probe, estimate(probe));
                archive.put(archiveCell(probe), first);
                archiveAll.add(first);
                byDepth.add(new ArrayList<Entry>(Collections.singletonList(first)));
            } else {
                layer.add(root);
                held.addLast(layer);
                visited.add(cellOf(probe));
            }
        }
    }

    public void setWorkers(List<Simulator> workers) {
        for (Expander e : expanders) {
            for (Map.Entry<Integer, Cands> row : e.pending.entrySet()) {
                List<Cands> rows = orphaned.get(row.getKey());
                if (rows == null) {
                    rows = new ArrayList<Cands>();
                    orphaned.put(row.getKey(), rows);
                }
                rows.add(row.getValue());
            }
            e.pending.clear();
        }
        expanders.clear();
        if (workers == null || workers.isEmpty()) {
            expanders.add(new Expander(sim));
            return;
        }
        for (Simulator w : workers) expanders.add(new Expander(w));
    }

    public Status status() {
        return status;
    }

    public void cancel() {
        cancelRequested = true;
    }

    public long expanded() {
        return expanded;
    }

    public long simTicks() {
        return simTicks;
    }

    public int depth() {
        return config.archive ? longest : depth;
    }

    public int layerSize() {
        return config.archive ? archive.size() : layer.size();
    }

    public long elapsedNanos() {
        return elapsedNanos;
    }

    public List<RouteProbe> layerProbes() {
        if (config.archive) {
            List<RouteProbe> out = new ArrayList<RouteProbe>();
            if (longest < byDepth.size()) {
                for (Entry e : byDepth.get(longest)) out.add(e.probe);
            }
            return out;
        }
        List<Node> nodes = layer;
        List<RouteProbe> out = new ArrayList<RouteProbe>(nodes.size());
        for (Node n : nodes) out.add(n.probe);
        return out;
    }

    public double[] ladderStats() {
        int count = 0;
        double best = Double.POSITIVE_INFINITY;
        if (lastCandidates == null) {
            return new double[]{candidateCount, ladderCandidates, ladderBest};
        }
        for (Node n : lastCandidates) {
            if (n.medium != Medium.LADDER) continue;
            count++;
            best = Math.min(best, n.score);
        }
        return new double[]{lastCandidates.size(), count, best};
    }

    public RouteProbe layerBest() {
        return layerBest;
    }

    int layerStates() {
        return layer.size();
    }

    FastPlayer layerPlayer(int index) {
        Checkpoint c = layer.get(index).checkpoint;
        return c == null ? null : ((FastSimulator.State) c).player;
    }

    List<InputRow> layerRows(int index) {
        return rowsTo(layer.get(index));
    }

    public double layerBestScore() {
        return layerBestScore;
    }

    public int referenceGoalTick() {
        return referenceGoalTick;
    }

    public List<RouteProbe> referenceProbes() {
        return Collections.unmodifiableList(referenceProbes);
    }

    public List<ReferenceSample> referenceSamples() {
        return Collections.unmodifiableList(referenceSamples);
    }

    public int bestTicks() {
        if (foundStep != null) return foundStep.depth;
        return found == null ? -1 : chainLength(found);
    }

    public synchronized Status step(long budgetNanos) {
        if (status != Status.RUNNING) return status;
        if (!cancelRequested && config.rests.getAsBoolean()) {
            LockSupport.parkNanos(REST_NANOS);
            return status;
        }
        long begin = System.nanoTime();
        long end = begin + budgetNanos;
        for (Expander e : expanders) e.patched = null;
        try {
            while (status == Status.RUNNING) {
                if (cancelRequested) {
                    status = Status.CANCELLED;
                    break;
                }
                if (config.archive) {
                    archiveRound();
                    if (System.nanoTime() >= end) break;
                    continue;
                }
                if (layerIndex < (refining ? refineNodes : layer).size()) {
                    int count = Math.min((refining ? refineNodes : layer).size() - layerIndex, BATCH_PER_WORKER * expanders.size());
                    expandBatch(layerIndex, count);
                    layerIndex += count;
                    if (System.nanoTime() >= end) break;
                    continue;
                }
                if (config.adaptiveExpand && !refining && layer.size() >= REFINE_FROM && planRefine()) continue;
                refining = false;
                advance();
            }
        } catch (RuntimeException | Error failed) {
            status = Status.CANCELLED;
            throw failed;
        } finally {
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.onPassEnd();
            for (Expander e : expanders) {
                if (e.sim == sim) continue;
                e.sim.setBlockPatches(Collections.<BlockPatch>emptyList());
                e.sim.onPassEnd();
            }
            elapsedNanos += System.nanoTime() - begin;
            if (status != Status.RUNNING && pool != null) {
                pool.shutdownNow();
                pool = null;
            }
            if (status != Status.RUNNING) dropCandidates();
        }
        return status;
    }

    private void expandBatch(int from, int count) {
        final List<Node> nodes = refining ? refineNodes : layer;
        final int base = from;
        final int total = count;
        final Expansion[] out = new Expansion[count];
        if (from == 0 && !refining) layerOrdinal = expanded + 1;
        final boolean again = refining;
        final boolean coarse = config.adaptiveExpand && !again && layer.size() >= REFINE_FROM;
        final long firstOrdinal = layerOrdinal + from;
        final AtomicInteger cursor = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (final Expander e : expanders) {
            if (SIZED_CREW && tasks.size() >= count) break;
            tasks.add(new Callable<Void>() {
                @Override
                public Void call() {
                    for (int i = cursor.getAndIncrement(); i < total; i = cursor.getAndIncrement()) {
                        out[i] = again ? e.refine(nodes.get(base + i), layerOrdinal + refineIndex[base + i], refineMasks[base + i])
                                : e.expand(nodes.get(base + i), firstOrdinal + i, coarse);
                    }
                    return null;
                }
            });
        }
        long t0 = System.nanoTime();
        runAll(tasks);
        long t1 = System.nanoTime();
        expandNanos += t1 - t0;
        for (int i = 0; i < count; i++) {
            Node n = nodes.get(base + i);
            if (!again) expanded++;
            simTicks += out[i].ticks;
            if (!LAZY_STATES) n.checkpoint = null;
            if (out[i].goals != null) {
                for (Proposal p : out[i].goals) {
                    int length = chainLength(n) + p.hold;
                    if (goalHit == null || length < chainLength(goalHit)
                            || (length == chainLength(goalHit) && p.turnCost < goalHit.turnCost)) {
                        goalHit = p.node(n, again ? layerOrdinal + refineIndex[base + i] : expanded);
                    }
                }
            }
            if (out[i].misses != null) {
                for (PendingMiss m : out[i].misses) recordNearMiss(m.ticks, m.distance, n, m.keys, m.yaws);
            }
        }
        accountNanos += System.nanoTime() - t1;
    }

    private boolean planRefine() {
        if (goalHit != null && chainLength(goalHit) <= depth + 1) return false;
        int next = depth + 1;
        final List<Cands> rows = new ArrayList<Cands>();
        List<Cands> lost = orphaned.get(next);
        if (lost != null) rows.addAll(lost);
        for (Expander e : expanders) {
            Cands row = e.pending.get(next);
            if (row != null && row.size > 0) rows.add(row);
        }
        long m0 = System.nanoTime();
        long incoming = 0;
        for (Cands b : rows) incoming += b.size;
        long[] masks = new long[layer.size()];
        if (incoming == 0L) {
            Arrays.fill(masks, (1L << OTHER_MOVE) - 1L);
        } else {
            markPicked(rows, incoming, masks);
        }
        refineNodes = new ArrayList<Node>();
        refineIndex = new int[layer.size()];
        refineMasks = new long[layer.size()];
        for (int k = 0; k < masks.length; k++) {
            if (masks[k] == 0L) continue;
            refineIndex[refineNodes.size()] = k;
            refineMasks[refineNodes.size()] = masks[k];
            refineNodes.add(layer.get(k));
        }
        refined += refineNodes.size();
        refining = true;
        layerIndex = 0;
        mergeNanos += System.nanoTime() - m0;
        return true;
    }

    private void markPicked(final List<Cands> rows, long incoming, long[] masks) {
        eachPart(rows.size(), incoming, new Part() {
            @Override
            public void run(int row) {
                rows.get(row).byShard();
            }
        });
        final long[][] winners = new long[SHARDS][];
        final int[] counts = new int[SHARDS];
        eachPart(SHARDS, incoming, new Part() {
            @Override
            public void run(int shard) {
                counts[shard] = mergeShard(rows, shard, winners);
            }
        });
        int total = 0;
        for (int c : counts) total += c;
        double[] score = new double[total];
        long[] seq = new long[total];
        long[] spread = new long[total];
        long[] refs = new long[total];
        byte[] medium = new byte[total];
        int best = -1;
        int at = 0;
        int ladders = 0;
        for (int shard = 0; shard < SHARDS; shard++) {
            for (int k = 0; k < counts[shard]; k++, at++) {
                long ref = winners[shard][k];
                int i = (int) ref;
                long[] d = rows.get((int) (ref >>> 32)).chunks[i >>> CHUNK_BITS].data;
                int o = (i & CHUNK_MASK) << 3;
                refs[at] = ref;
                score[at] = Double.longBitsToDouble(d[o + 5]);
                spread[at] = d[o + 6];
                seq[at] = d[o + 7];
                medium[at] = (byte) (d[o + 3] & 15L);
                if (medium[at] == Medium.LADDER.ordinal()) ladders++;
                if (best < 0 || score[at] < score[best] || (score[at] == score[best] && seq[at] < seq[best])) best = at;
            }
            room.back(winners[shard]);
        }
        Grouped climb = null;
        if (config.climbShare > 0.0 && ladders > 0) {
            climb = group(score, seq, spread, total, medium, Medium.LADDER.ordinal(), null);
        }
        Grouped all = group(score, seq, spread, total, null, -1, null);
        int near = 0;
        while (near < all.groups && score[all.heads[all.order[near]]] <= score[best] + config.groupMargin) near++;
        for (int k = 0; k < layer.size(); k++) layer.get(k).slot = k;
        markParents(rows, refs, score, seq, climb, all, near, masks);
        letGo(climb);
        letGo(all);
        for (Cands b : rows) b.unordered();
    }

    private void letGo(Grouped groups) {
        if (groups != null) room.back(groups.members);
    }

    private void markParents(List<Cands> rows, long[] refs, double[] score, long[] seq, Grouped climb, Grouped all, int near,
                             long[] masks) {
        int width = Math.max(1, (int) Math.round(config.beamWidth * config.adaptiveWidth));
        int[] picked = new int[width];
        int climbing = 0;
        if (climb != null) {
            int[] climbers = new int[(int) Math.round(width * config.climbShare)];
            climbing = pickRounds(score, seq, climb.members, climb.starts, climb.order, 0, climb.groups, climbers, 0);
            System.arraycopy(climbers, 0, picked, 0, climbing);
        }
        int count = pickRounds(score, seq, all.members, all.starts, all.order, 0, near, picked, climbing);
        count = pickRounds(score, seq, all.members, all.starts, all.order, near, all.groups, picked, count);
        for (int k = 0; k < count; k++) {
            long ref = refs[picked[k]];
            int i = (int) ref;
            Chunk chunk = rows.get((int) (ref >>> 32)).chunks[i >>> CHUNK_BITS];
            Node parent = chunk.parents[i & CHUNK_MASK];
            if (parent.slot < 0 || parent.slot >= layer.size() || layer.get(parent.slot) != parent) continue;
            Integer combo = comboOf.get(chunk.actions[i & CHUNK_MASK]);
            masks[parent.slot] |= 1L << (combo == null ? OTHER_MOVE : combo);
        }
    }

    private static final int REFINE_FROM = 64;
    private static final int REFINE_INDEX = 2048;
    private static final int OTHER_MOVE = 60;
    private static final double SAME_HEADING = 7.5;
    private final Map<RouteAction, Integer> comboOf = new java.util.IdentityHashMap<RouteAction, Integer>();
    private int[] actionCombo;
    private double[] comboHeading;
    private boolean refining;
    private long layerOrdinal;
    private long refined;
    private List<Node> refineNodes = Collections.emptyList();
    private int[] refineIndex = new int[0];
    private long[] refineMasks = new long[0];

    private void indexCombos() {
        actionCombo = new int[actions.size()];
        comboHeading = new double[64];
        Map<Set<Key>, Integer> known = new HashMap<Set<Key>, Integer>();
        for (int i = 0; i < actions.size(); i++) {
            RouteAction a = actions.get(i);
            Integer c = known.get(a.keys());
            if (c == null) {
                c = known.size();
                known.put(a.keys(), c);
                double forward = (a.keys().contains(Key.W) ? 1 : 0) - (a.keys().contains(Key.S) ? 1 : 0);
                double strafe = (a.keys().contains(Key.D) ? 1 : 0) - (a.keys().contains(Key.A) ? 1 : 0);
                comboHeading[c] = forward == 0.0 && strafe == 0.0 ? Double.NaN : Angles.deg(StrictMath.atan2(strafe, forward));
            }
            actionCombo[i] = c;
            comboOf.put(a, c);
        }
    }

    private boolean refines(int action, long mask, float delta) {
        int c = actionCombo[action];
        if ((mask >>> c & 1L) != 0L) return true;
        if (Double.isNaN(comboHeading[c])) return false;
        double heading = comboHeading[c] + delta;
        for (long m = mask & ((1L << OTHER_MOVE) - 1L); m != 0L; m &= m - 1L) {
            double other = comboHeading[Long.numberOfTrailingZeros(m)];
            if (Math.abs(wrapDegrees(heading - other)) <= SAME_HEADING) return true;
        }
        return false;
    }

    private void archiveRound() {
        final int trials = ARCHIVE_TRIALS;
        final long base = config.archiveSeed * 0x9E3779B97F4A7C15L + round * 1_000_003L;
        @SuppressWarnings("unchecked")
        final List<Rec>[] out = new List[trials];
        final long[] ticks = new long[trials];
        final AtomicInteger cursor = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (final Expander e : expanders) {
            tasks.add(new Callable<Void>() {
                @Override
                public Void call() {
                    for (int i = cursor.getAndIncrement(); i < trials; i = cursor.getAndIncrement()) {
                        long before = e.ticks;
                        Random rnd = new Random(base + i);
                        Entry from = pickEntry(rnd);
                        out[i] = from == null ? null : e.trial(from, rnd);
                        ticks[i] = e.ticks - before;
                    }
                    return null;
                }
            });
        }
        runAll(tasks);
        round++;
        for (int i = 0; i < trials; i++) {
            if (out[i] == null) {
                status = foundStep != null ? Status.FOUND : Status.EXHAUSTED;
                return;
            }
        }
        for (int i = 0; i < trials; i++) {
            expanded++;
            simTicks += ticks[i];
            for (Rec r : out[i]) {
                if (r.goal) {
                    if (foundStep == null || r.step.depth < foundStep.depth) {
                        foundStep = r.step;
                        sinceImproved = 0;
                    }
                    continue;
                }
                if (foundStep != null && r.step.depth + 1 >= foundStep.depth) continue;
                Entry old = archive.get(r.cell);
                if (old != null && old.step.depth <= r.step.depth) continue;
                if (old != null) {
                    old.dead = true;
                    old.checkpoint = null;
                    deadEntries++;
                }
                Entry e = new Entry(r.step, r.checkpoint, r.probe, r.score);
                archive.put(r.cell, e);
                archiveAll.add(e);
                while (byDepth.size() <= r.step.depth) byDepth.add(new ArrayList<Entry>());
                byDepth.get(r.step.depth).add(e);
                if (r.step.depth > longest) longest = r.step.depth;
                if (layerBest == null || r.score < layerBestScore) {
                    layerBest = r.probe;
                    layerBestScore = r.score;
                }
            }
        }
        if (foundStep != null && sinceImproved == 0) {
            pruneArchive(foundStep.depth - 1);
        } else if (deadEntries * 2 > archiveAll.size()) {
            pruneArchive(Integer.MAX_VALUE);
        }
        if (foundStep != null && ++sinceImproved > config.archiveExtraRounds) {
            status = Status.FOUND;
        } else if (archive.size() > config.archiveMaxEntries || expanded >= config.archiveMaxTrials) {
            status = foundStep != null ? Status.FOUND : Status.EXHAUSTED;
        }
    }

    private void pruneArchive(int depthLimit) {
        archiveAll.removeIf(e -> e.dead || e.step.depth >= depthLimit);
        for (List<Entry> list : byDepth) list.removeIf(e -> e.dead || e.step.depth >= depthLimit);
        deadEntries = 0;
    }

    private Entry pickEntry(Random rnd) {
        for (int tries = 0; tries < 256; tries++) {
            Entry e = pickAny(rnd);
            if (e == null) return null;
            if (foundStep == null || e.step.depth + 1 < foundStep.depth) return e;
        }
        return null;
    }

    private Entry pickAny(Random rnd) {
        if (rnd.nextDouble() < config.archiveGreedy) {
            Entry best = null;
            for (int t = 0; t < config.archiveTournament; t++) {
                Entry e = randomLive(archiveAll, rnd);
                if (e == null) continue;
                if (best == null || e.step.depth + e.score < best.step.depth + best.score) best = e;
            }
            if (best != null) return best;
        }
        int top = foundStep == null ? longest : Math.min(longest, foundStep.depth - 2);
        int low = Math.max(0, top - config.archiveWindow);
        for (int tries = 0; tries < 64; tries++) {
            int d = low + rnd.nextInt(top - low + 1);
            if (d >= byDepth.size()) continue;
            Entry e = randomLive(byDepth.get(d), rnd);
            if (e != null) return e;
        }
        return randomLive(archiveAll, rnd);
    }

    private static Entry randomLive(List<Entry> list, Random rnd) {
        if (list.isEmpty()) return null;
        for (int tries = 0; tries < 32; tries++) {
            Entry e = list.get(rnd.nextInt(list.size()));
            if (!e.dead) return e;
        }
        for (Entry e : list) {
            if (!e.dead) return e;
        }
        return null;
    }

    private Cell archiveCell(RouteProbe p) {
        Vec3dCore pos = p.position;
        Vec3dCore vel = p.velocity;
        int flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.sneaking ? 4 : 0) | (p.wallCollision ? 8 : 0)
                | (p.medium.ordinal() << 4);
        return new Cell(
                (int) Math.floor(pos.x / config.archiveCell),
                (int) Math.floor(pos.y / config.archiveCell),
                (int) Math.floor(pos.z / config.archiveCell),
                (int) Math.floor(vel.x / config.archiveVelocityCell),
                (int) Math.floor(vel.y / config.verticalVelocityCell),
                (int) Math.floor(vel.z / config.archiveVelocityCell),
                flags);
    }

    private void runAll(List<Callable<Void>> tasks) {
        if (expanders.size() == 1) {
            try {
                for (Callable<Void> t : tasks) t.call();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
            return;
        }
        if (pool == null) pool = Executors.newFixedThreadPool(expanders.size(), DAEMON);
        if (CALLER_RUNS && tasks.size() > 1) {
            runWithCaller(tasks);
            return;
        }
        try {
            for (Future<Void> f : pool.invokeAll(tasks)) f.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        }
    }

    private static final class Barrier {
        final List<Callable<Void>> tasks;
        final java.util.concurrent.atomic.AtomicIntegerArray claimed;
        final java.util.concurrent.CountDownLatch finished;
        final java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<Throwable>();

        Barrier(List<Callable<Void>> tasks) {
            this.tasks = tasks;
            this.claimed = new java.util.concurrent.atomic.AtomicIntegerArray(tasks.size());
            this.finished = new java.util.concurrent.CountDownLatch(tasks.size());
        }

        void run(int index) {
            if (!claimed.compareAndSet(index, 0, 1)) return;
            try {
                tasks.get(index).call();
            } catch (Throwable ex) {
                failure.compareAndSet(null, ex);
            } finally {
                finished.countDown();
            }
        }

        void help() {
            for (int k = tasks.size() - 1; k >= 0; k--) run(k);
        }
    }

    private volatile Barrier openBarrier;
    private final AtomicInteger spinners = new AtomicInteger();
    private long barrierCount;
    private long wakeCount;

    private void runWithCaller(List<Callable<Void>> tasks) {
        final Barrier barrier = new Barrier(tasks);
        int helpers = tasks.size() - 1;
        barrierCount++;
        if (SPIN_NANOS > 0L) {
            openBarrier = barrier;
            helpers -= spinners.get();
        }
        for (int k = 0; k < helpers; k++) {
            boolean queued = offered(new Runnable() {
                @Override
                public void run() {
                    barrier.help();
                    if (SPIN_NANOS > 0L) spin(barrier);
                }
            });
            if (!queued) break;
            wakeCount++;
        }
        for (int k = 0; k < tasks.size(); k++) barrier.run(k);
        boolean interrupted = false;
        while (true) {
            try {
                barrier.finished.await();
                break;
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (SPIN_NANOS > 0L) openBarrier = null;
        Throwable failed = barrier.failure.get();
        if (interrupted) {
            Thread.currentThread().interrupt();
            if (failed == null) failed = new IllegalStateException("interrupted");
        }
        if (failed == null) return;
        if (failed instanceof RuntimeException) throw (RuntimeException) failed;
        if (failed instanceof Error) throw (Error) failed;
        throw new IllegalStateException(failed);
    }

    private void spin(Barrier done) {
        spinners.incrementAndGet();
        try {
            Barrier last = done;
            long until = System.nanoTime() + SPIN_NANOS;
            for (int turn = 1; ; turn++) {
                Barrier next = openBarrier;
                if (next != null && next != last) {
                    next.help();
                    last = next;
                    until = System.nanoTime() + SPIN_NANOS;
                    continue;
                }
                if ((turn & 15) == 0) {
                    if (System.nanoTime() >= until || status != Status.RUNNING) return;
                    Thread.yield();
                }
            }
        } finally {
            spinners.decrementAndGet();
        }
    }

    private boolean offered(Runnable task) {
        try {
            pool.execute(task);
            return true;
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            return false;
        }
    }

    private interface Part {
        void run(int part);
    }

    private int crew(long work, int grain) {
        if (!SIZED_CREW) return expanders.size();
        return (int) Math.max(1L, Math.min(expanders.size(), 1L + work / grain));
    }

    private void eachPart(final int parts, long work, final Part body) {
        int workers = PART_CURSOR ? Math.min(parts, crew(work, PART_GRAIN)) : parts;
        if (workers <= 1) {
            for (int k = 0; k < parts; k++) body.run(k);
            return;
        }
        final AtomicInteger cursor = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>(workers);
        for (int w = 0; w < workers; w++) {
            if (PART_CURSOR) {
                tasks.add(new Callable<Void>() {
                    @Override
                    public Void call() {
                        for (int k = cursor.getAndIncrement(); k < parts; k = cursor.getAndIncrement()) body.run(k);
                        return null;
                    }
                });
            } else {
                final int part = w;
                tasks.add(new Callable<Void>() {
                    @Override
                    public Void call() {
                        body.run(part);
                        return null;
                    }
                });
            }
        }
        runAll(tasks);
    }

    public Status run(long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        while (status == Status.RUNNING) {
            long left = end - System.nanoTime();
            if (left <= 0) break;
            step(Math.min(left, 50_000_000L));
        }
        return status;
    }

    public List<InputRow> rows() {
        if (foundStep != null) {
            List<Step> steps = new ArrayList<Step>();
            for (Step st = foundStep; st.parent != null; st = st.parent) steps.add(st);
            Collections.reverse(steps);
            List<InputRow> out = new ArrayList<InputRow>();
            for (Step st : steps) out.add(buildRow(st.keys, st.yaw));
            return out;
        }
        if (found == null) return Collections.emptyList();
        return rowsTo(found);
    }

    private List<InputRow> rowsTo(Node end) {
        List<Node> chain = new ArrayList<Node>();
        for (Node n = end; n.parent != null; n = n.parent) {
            chain.add(n);
        }
        Collections.reverse(chain);
        List<InputRow> out = new ArrayList<InputRow>();
        for (Node n : chain) {
            if (n.yaws != null) {
                for (float y : n.yaws) out.add(buildRow(n.action.keys(), y));
                continue;
            }
            out.add(buildRow(n.action.keys(), n.yawDelta));
            int creep = n.hold - n.climbAfter;
            for (int i = 1; i < creep; i++) out.add(buildRow(n.action.keys(), 0f));
            for (int i = 0; i < n.climbAfter; i++) out.add(buildRow(RouteAction.combo(Key.W), 0f));
        }
        return out;
    }

    private static int chainLength(Node n) {
        int len = 0;
        for (Node c = n; c.parent != null; c = c.parent) len += c.hold;
        return len;
    }

    private void advance() {
        layer = Collections.emptyList();
        layerIndex = 0;
        if (goalHit != null && chainLength(goalHit) <= depth + 1) {
            found = goalHit;
            status = Status.FOUND;
            return;
        }
        long m0 = System.nanoTime();
        if (LAYER_PROFILE) lapMark = LAP_CLOCK.getCurrentThreadCpuTime();
        depth++;
        final List<Cands> rows = new ArrayList<Cands>();
        List<Cands> lost = orphaned.remove(depth);
        if (lost != null) rows.addAll(lost);
        for (Expander e : expanders) {
            Cands row = e.pending.remove(depth);
            if (row != null && row.size > 0) rows.add(row);
        }
        if (goalHit != null && chainLength(goalHit) <= depth) {
            found = goalHit;
            status = Status.FOUND;
            return;
        }
        long arriving = 0;
        for (Cands b : rows) arriving += b.size;
        final long incoming = arriving;
        final long[][] winners = new long[SHARDS][];
        final int[] winnerCounts = new int[SHARDS];
        if (!rows.isEmpty()) {
            eachPart(rows.size(), incoming, new Part() {
                @Override
                public void run(int row) {
                    rows.get(row).byShard();
                }
            });
            lap(0);
            eachPart(SHARDS, incoming, new Part() {
                @Override
                public void run(int shard) {
                    winnerCounts[shard] = mergeShard(rows, shard, winners);
                }
            });
            lap(1);
        }
        final int[] offsets = new int[SHARDS + 1];
        for (int s = 0; s < SHARDS; s++) offsets[s + 1] = offsets[s] + winnerCounts[s];
        final int total = offsets[SHARDS];
        for (Cands b : rows) mergedIn += b.size;
        mergedOut += total;
        if ((total == 0 && pendingEmpty()) || depth >= config.maxTicks) {
            release(rows);
            mergeNanos += System.nanoTime() - m0;
            if (goalHit != null) {
                found = goalHit;
                status = Status.FOUND;
                return;
            }
            status = Status.EXHAUSTED;
            return;
        }
        final double[] scores = room.doubles(total);
        final byte[] mediums = candidateMediums.length >= total ? candidateMediums : new byte[total + total / 4];
        final long[] seqs = room.longs(total);
        final long[] spreads = room.longs(total);
        final long[] refs = room.longs(total);
        final int[] phases = phased ? new int[total] : null;
        final int[] shardBest = new int[SHARDS];
        final int[] shardLadders = new int[SHARDS];
        final double[] shardLadderBest = new double[SHARDS];
        final int ladderMedium = Medium.LADDER.ordinal();
        eachPart(SHARDS, total, new Part() {
                @Override
                public void run(int shard) {
                    shardBest[shard] = -1;
                    shardLadderBest[shard] = Double.POSITIVE_INFINITY;
                    if (winnerCounts[shard] == 0) return;
                    long[] from = winners[shard];
                    int at = offsets[shard];
                    int best = -1;
                    double bestScore = Double.NaN;
                    long bestSeq = 0L;
                    int ladders = 0;
                    double ladder = Double.POSITIVE_INFINITY;
                    for (int k = 0; k < winnerCounts[shard]; k++, at++) {
                        long ref = from[k];
                        int i = (int) ref;
                        Chunk chunk = rows.get((int) (ref >>> 32)).chunks[i >>> CHUNK_BITS];
                        long[] d = chunk.data;
                        int o = (i & CHUNK_MASK) << 3;
                        if (phases != null) phases[at] = chunk.phases[i & CHUNK_MASK];
                        double score = Double.longBitsToDouble(d[o + 5]);
                        long seq = d[o + 7];
                        int medium = (int) (d[o + 3] & 15L);
                        if (best < 0 ? score == score : score < bestScore || (score == bestScore && seq < bestSeq)) {
                            best = at;
                            bestScore = score;
                            bestSeq = seq;
                        }
                        if (medium == ladderMedium) {
                            ladders++;
                            ladder = Math.min(ladder, score);
                        }
                        scores[at] = score;
                        mediums[at] = (byte) medium;
                        seqs[at] = seq;
                        spreads[at] = d[o + 6];
                        refs[at] = ref;
                    }
                    shardBest[shard] = best;
                    shardLadders[shard] = ladders;
                    shardLadderBest[shard] = ladder;
                    room.back(from);
                    winners[shard] = null;
                }
            });
        int bestAt = -1;
        int ladderCount = 0;
        double ladderLow = Double.POSITIVE_INFINITY;
        for (int s = 0; s < SHARDS; s++) {
            ladderCount += shardLadders[s];
            ladderLow = Math.min(ladderLow, shardLadderBest[s]);
            int b = shardBest[s];
            if (b < 0) continue;
            if (bestAt < 0 || scores[b] < scores[bestAt] || (scores[b] == scores[bestAt] && seqs[b] < seqs[bestAt])) bestAt = b;
        }
        if (bestAt < 0 || (total > 0 && scores[0] != scores[0])) bestAt = 0;
        lap(2);
        long s0 = System.nanoTime();
        mergeNanos += s0 - m0;
        ladderCandidates = ladderCount;
        ladderBest = ladderLow;
        candidateMediums = mediums;
        candidateCount = total;
        int novelSlots = (int) Math.round(config.beamWidth * config.noveltyShare);
        boolean unsorted = PICK_UNSORTED && novelSlots <= 0 && referenceProbes.isEmpty() && total > 0;
        if (unsorted) {
            lastCandidates = null;
            List<Node> chosen = new ArrayList<Node>();
            pickUnsorted(scores, seqs, spreads, mediums, refs, phases, total, rows, chosen, bestAt, ladderCount);
            release(rows, chosen);
            letGo(scores, seqs, spreads, refs);
            lap(9);
            finishLayer(null, chosen, s0);
            return;
        }
        Node[] sorted = new Node[total];
        for (int i = 0; i < total; i++) sorted[i] = nodeOf(rows, refs[i], i);
        release(rows);
        letGo(scores, seqs, spreads, refs);
        Arrays.sort(sorted, BY_SCORE);
        long s1 = System.nanoTime();
        sortNanos += s1 - s0;
        List<Node> candidates = Arrays.asList(sorted);
        lastCandidates = candidates;
        List<Node> chosen = new ArrayList<Node>();
        Set<Long> novelTaken = new HashSet<Long>();
        for (Node n : candidates) {
            if (chosen.size() >= novelSlots) break;
            Long key = noveltyKey(n.probe);
            if (seenAreas.contains(key) || !novelTaken.add(key)) continue;
            n.chosen = true;
            chosen.add(n);
        }
        if (config.climbShare > 0.0) climbQuota(sorted, chosen);
        if (config.phaseShare > 0.0) phaseQuota(sorted, chosen);
        double bestScore = candidates.isEmpty() ? 0.0 : candidates.get(0).score;
        List<List<Node>> near = new ArrayList<List<Node>>();
        List<List<Node>> far = new ArrayList<List<Node>>();
        long g0 = System.nanoTime();
        List<List<Node>> spread = spreadGroups(sorted);
        groupNanos += System.nanoTime() - g0;
        for (List<Node> group : spread) {
            if (group.get(0).score <= bestScore + config.groupMargin) {
                near.add(group);
            } else {
                far.add(group);
            }
        }
        roundRobin(near, chosen);
        roundRobin(far, chosen);
        finishLayer(candidates, chosen, s1);
    }

    private void letGo(double[] scores, long[] seqs, long[] spreads, long[] refs) {
        room.back(scores);
        room.back(seqs);
        room.back(spreads);
        room.back(refs);
    }

    private void finishLayer(List<Node> candidates, List<Node> chosen, long s1) {
        if (LAZY_STATES) restoreStates(chosen);
        lap(10);
        double cutoff = Double.NaN;
        Set<Long> areas = new HashSet<Long>();
        if (!markedEarly) {
            for (Node n : chosen) visited.add(n.cell);
        }
        markedEarly = false;
        for (Node n : chosen) {
            n.chosen = true;
            if (countVisits) areas.add(spreadKey(n.probe));
            if (novelSlotsWanted) seenAreas.add(noveltyKey(n.probe));
            if (Double.isNaN(cutoff) || n.score > cutoff) cutoff = n.score;
        }
        if (candidates != null) {
            for (Node n : candidates) {
                if (!n.chosen) n.checkpoint = null;
            }
        }
        for (Long area : areas) {
            Integer seen = areaVisits.get(area);
            areaVisits.put(area, seen == null ? 1 : seen + 1);
        }
        lap(11);
        Collections.sort(chosen, BY_SCORE);
        layer = chosen;
        layerIndex = 0;
        layerBest = chosen.isEmpty() ? null : chosen.get(0).probe;
        layerBestScore = chosen.isEmpty() ? Double.NaN : chosen.get(0).score;
        if (candidates != null) sampleReference(candidates, chosen, cutoff);
        lap(12);
        pickNanos += System.nanoTime() - s1;
    }

    private final int[][] mergeTags = new int[SHARDS][];
    private final long[][] mergeSlots = new long[SHARDS][];
    private final long[][] groupKeys = new long[PICK_PARTS][];
    private final int[][] groupSlots = new int[PICK_PARTS][];

    private int mergeShard(List<Cands> rows, int shard, long[][] winners) {
        int n = 0;
        for (Cands b : rows) n += b.starts[shard + 1] - b.starts[shard];
        if (n == 0) return 0;
        int capacity = 16;
        while (capacity < n * 2) capacity <<= 1;
        int mask = capacity - 1;
        boolean large = capacity >= RouteBeamRoom.WORTH;
        int[] tags = large ? room.ints(capacity) : mergeTags[shard];
        long[] slots = large ? room.longs(capacity) : mergeSlots[shard];
        if (tags == null || tags.length < capacity) {
            tags = new int[capacity];
            slots = new long[capacity];
            mergeTags[shard] = tags;
            mergeSlots[shard] = slots;
        } else {
            Arrays.fill(tags, 0, capacity, 0);
        }
        int distinct = 0;
        for (int r = 0; r < rows.size(); r++) {
            Cands b = rows.get(r);
            Chunk[] chunks = b.chunks;
            int[] order = b.order;
            long high = (long) r << 32;
            for (int k = b.starts[shard], end = b.starts[shard + 1]; k < end; k++) {
                int i = order[k];
                long[] d = chunks[i >>> CHUNK_BITS].data;
                int o = (i & CHUNK_MASK) << 3;
                long key = d[o + 3] >>> 16;
                int hash = (int) (key >>> 16);
                int tag = hash | 1;
                int at = (hash ^ (hash >>> 16)) & mask;
                while (true) {
                    int t = tags[at];
                    if (t == 0) {
                        tags[at] = tag;
                        slots[at] = high | i;
                        distinct++;
                        break;
                    }
                    if (t == tag) {
                        long other = slots[at];
                        int oi = (int) other;
                        long[] od = rows.get((int) (other >>> 32)).chunks[oi >>> CHUNK_BITS].data;
                        int p = (oi & CHUNK_MASK) << 3;
                        if (od[p + 3] >>> 16 == key && od[p] == d[o] && od[p + 1] == d[o + 1] && od[p + 2] == d[o + 2]) {
                            double mine = Double.longBitsToDouble(d[o + 4]);
                            double theirs = Double.longBitsToDouble(od[p + 4]);
                            if (mine < theirs || (mine == theirs && d[o + 7] < od[p + 7])) slots[at] = high | i;
                            break;
                        }
                    }
                    at = (at + 1) & mask;
                }
            }
        }
        long[] out = room.longs(distinct);
        int k = 0;
        for (int at = 0; at < capacity; at++) {
            if (tags[at] != 0) out[k++] = slots[at];
        }
        if (large) {
            room.back(tags);
            room.back(slots);
        }
        winners[shard] = out;
        return distinct;
    }

    private boolean pendingEmpty() {
        for (List<Cands> rows : orphaned.values()) {
            for (Cands b : rows) {
                if (b.size > 0) return false;
            }
        }
        for (Expander e : expanders) {
            for (Cands b : e.pending.values()) {
                if (b.size > 0) return false;
            }
        }
        return true;
    }

    private void release(final List<Cands> rows) {
        release(rows, null);
    }

    private void markVisited(List<Node> marked, int part) {
        CellSet set = visited.sets[part];
        for (int k = 0, n = marked.size(); k < n; k++) {
            Cell c = marked.get(k).cell;
            if (c.hash >>> 28 == part) set.add(c);
        }
    }

    private void release(final List<Cands> rows, final List<Node> marked) {
        final int clears = rows.size();
        final boolean mark = marked != null && marked.size() >= 512 && expanders.size() > 1;
        markedEarly = mark;
        long releasing = 0;
        for (Cands b : rows) releasing += b.size;
        eachPart(clears + (mark ? CellShards.COUNT : 0), releasing, new Part() {
            @Override
            public void run(int row) {
                if (row >= clears) {
                    markVisited(marked, row - clears);
                    return;
                }
                Cands b = rows.get(row);
                int used = b.size;
                for (int k = 0; k < b.chunks.length && b.chunks[k] != null; k++) {
                    Chunk c = b.chunks[k];
                    int n = Math.min(CHUNK, used - (k << CHUNK_BITS));
                    Arrays.fill(c.parents, 0, n, null);
                    Arrays.fill(c.actions, 0, n, null);
                    if (c.heavy != null) Arrays.fill(c.heavy, 0, n, null);
                    if (c.detours != null) Arrays.fill(c.detours, 0, n, null);
                }
            }
        });
        for (Cands b : rows) {
            for (int k = 0; k < b.chunks.length && b.chunks[k] != null; k++) {
                if (b.chunks[k].data.length == CHUNK * 8) room.back(b.chunks[k]);
                b.chunks[k] = null;
            }
            b.unordered();
            b.size = 0;
        }
        rows.clear();
    }

    private Chunk takeChunk() {
        Chunk c = room.block();
        if (c != null) return c;
        chunksMade++;
        return new Chunk(CHUNK);
    }

    private void dropCandidates() {
        orphaned.clear();
        for (Expander e : expanders) {
            e.pending.clear();
            Arrays.fill(e.nearRows, null);
        }
        Arrays.fill(mergeTags, null);
        Arrays.fill(mergeSlots, null);
        Arrays.fill(groupKeys, null);
        Arrays.fill(groupSlots, null);
    }

    private static Node nodeOf(List<Cands> rows, long ref, int slot) {
        Chunk b = rows.get((int) (ref >>> 32)).chunks[(int) ref >>> CHUNK_BITS];
        int i = (int) ref & CHUNK_MASK;
        int o = i << 3;
        long[] d = b.data;
        Proposal h = b.heavy == null ? null : b.heavy[i];
        long packed = d[o + 3];
        Node n = new Node(h == null ? null : h.checkpoint, b.parents[i], b.actions[i], b.deltas[i],
                Double.longBitsToDouble(d[o + 4]), h == null ? null : h.probe, d[o + 7], (int) (packed >>> 4) & 0xFFF);
        n.medium = MEDIUMS[(int) (packed & 15L)];
        n.ladder = n.medium == Medium.LADDER;
        if (h != null) {
            n.yaws = h.yaws;
            n.climbAfter = h.climbAfter;
        }
        n.cell = new Cell((int) (d[o] >> 32), (int) d[o], (int) (d[o + 1] >> 32), (int) d[o + 1], (int) (d[o + 2] >> 32),
                (int) d[o + 2], (int) (packed >>> 16) & 0xFFFF);
        n.score = Double.longBitsToDouble(d[o + 5]);
        n.spread = d[o + 6];
        n.lazy = h == null || h.lazy;
        Detour way = b.detours == null ? null : b.detours[i];
        if (way != null) {
            n.from = way.from;
            n.yaws = way.yaws;
            n.climbAfter = way.climbAfter;
        }
        n.slot = slot;
        return n;
    }

    private static final Medium[] MEDIUMS = Medium.values();

    private static void smallestFirst(double[] score, long[] seq, int[] a, int lo, int hi, int k) {
        int from = lo;
        int to = hi - 1;
        int want = lo + k;
        while (from < to) {
            int pivot = a[(from + to) >>> 1];
            double ps = score[pivot];
            long pq = seq[pivot];
            int i = from;
            int j = to;
            while (i <= j) {
                while (score[a[i]] < ps || (score[a[i]] == ps && seq[a[i]] < pq)) i++;
                while (ps < score[a[j]] || (ps == score[a[j]] && pq < seq[a[j]])) j--;
                if (i <= j) {
                    int t = a[i];
                    a[i] = a[j];
                    a[j] = t;
                    i++;
                    j--;
                }
            }
            if (want <= j) {
                to = j;
            } else if (want > i) {
                from = i;
            } else {
                return;
            }
        }
    }

    private static final class Grouped {
        int[] members;
        int[] starts;
        int[] order;
        int[] heads;
        int groups;
    }

    private Grouped group(final double[] score, final long[] seq, final long[] spread, final int total, final byte[] medium,
                          final int only, final boolean[] skip) {
        final int parts = PICK_PARTS;
        final int[][] counts = new int[parts][];
        eachPart(parts, total, new Part() {
                @Override
                public void run(int part) {
                    int[] count = new int[parts];
                    int end = (int) ((long) total * (part + 1) / parts);
                    for (int i = (int) ((long) total * part / parts); i < end; i++) {
                        if (skip != null && skip[i]) continue;
                        if (medium != null && medium[i] != only) continue;
                        count[(int) (spread[i] >>> PICK_SHIFT)]++;
                    }
                    counts[part] = count;
                }
            });
        final int[] bucketStart = bucketStarts(counts);
        int run = bucketStart[parts];
        final int[] byBucket = room.ints(run);
        eachPart(parts, total, new Part() {
                @Override
                public void run(int part) {
                    int[] at = counts[part];
                    int end = (int) ((long) total * (part + 1) / parts);
                    for (int i = (int) ((long) total * part / parts); i < end; i++) {
                        if (skip != null && skip[i]) continue;
                        if (medium != null && medium[i] != only) continue;
                        byBucket[at[(int) (spread[i] >>> PICK_SHIFT)]++] = i;
                    }
                }
            });
        lap(4);
        final int[] members = room.ints(run);
        final int[][] bucketStarts = new int[parts][];
        final int[][] bucketHeads = new int[parts][];
        final int[] bucketGroups = new int[parts];
        eachPart(parts, total, new Part() {
                @Override
                public void run(int bucket) {
                    int from = bucketStart[bucket];
                    int n = bucketStart[bucket + 1] - from;
                    if (n == 0) return;
                    int size = 16;
                    while (size < n * 2) size <<= 1;
                    boolean large = size >= RouteBeamRoom.WORTH;
                    long[] keys = large ? room.longs(size) : groupKeys[bucket];
                    int[] slots = large ? room.ints(size) : groupSlots[bucket];
                    if (keys == null || keys.length < size) {
                        keys = new long[size];
                        slots = new int[size];
                        groupKeys[bucket] = keys;
                        groupSlots[bucket] = slots;
                    } else {
                        Arrays.fill(slots, 0, size, 0);
                    }
                    int mask = size - 1;
                    int[] groupOf = room.ints(n);
                    int[] count = new int[64];
                    int[] heads = new int[64];
                    int groups = 0;
                    for (int j = 0; j < n; j++) {
                        int i = byBucket[from + j];
                        long key = spread[i];
                        int at = (int) (key ^ (key >>> 29)) & mask;
                        while (slots[at] != 0 && keys[at] != key) at = (at + 1) & mask;
                        int g;
                        if (slots[at] == 0) {
                            if (groups == count.length) {
                                count = Arrays.copyOf(count, groups * 2);
                                heads = Arrays.copyOf(heads, groups * 2);
                            }
                            g = groups++;
                            keys[at] = key;
                            slots[at] = groups;
                            heads[g] = i;
                        } else {
                            g = slots[at] - 1;
                            int h = heads[g];
                            if (score[i] < score[h] || (score[i] == score[h] && seq[i] < seq[h])) heads[g] = i;
                        }
                        count[g]++;
                        groupOf[j] = g;
                    }
                    int[] begin = new int[groups];
                    int at = from;
                    for (int g = 0; g < groups; g++) {
                        begin[g] = at;
                        at += count[g];
                    }
                    int[] fill = Arrays.copyOf(begin, groups);
                    for (int j = 0; j < n; j++) members[fill[groupOf[j]]++] = byBucket[from + j];
                    room.back(groupOf);
                    if (large) {
                        room.back(keys);
                        room.back(slots);
                    }
                    bucketStarts[bucket] = begin;
                    bucketHeads[bucket] = heads;
                    bucketGroups[bucket] = groups;
                }
            });
        lap(5);
        room.back(byBucket);
        return gather(score, seq, members, run, bucketStarts, bucketHeads, bucketGroups);
    }

    private static int[] bucketStarts(int[][] counts) {
        int parts = counts.length;
        int[] bucketStart = new int[parts + 1];
        int run = 0;
        for (int b = 0; b < parts; b++) {
            bucketStart[b] = run;
            for (int c = 0; c < parts; c++) {
                int n = counts[c][b];
                counts[c][b] = run;
                run += n;
            }
        }
        bucketStart[parts] = run;
        return bucketStart;
    }

    private static Grouped gather(double[] score, long[] seq, int[] members, int run, int[][] bucketStarts, int[][] bucketHeads,
                                  int[] bucketGroups) {
        int groups = 0;
        for (int count : bucketGroups) {
            groups += count;
        }
        Grouped out = new Grouped();
        out.members = members;
        out.starts = new int[groups + 1];
        out.order = new int[groups];
        out.heads = new int[groups];
        out.groups = groups;
        double[] headScore = new double[groups];
        long[] headSeq = new long[groups];
        int g = 0;
        for (int b = 0; b < bucketGroups.length; b++) {
            int n = bucketGroups[b];
            if (n > 0) {
                headsOf(out, g, n, bucketStarts[b], bucketHeads[b], score, seq, headScore, headSeq);
            }
            g += n;
        }
        out.starts[groups] = run;
        sortByScore(out.order, 0, groups, headScore, headSeq);
        return out;
    }

    private static void headsOf(Grouped out, int first, int count, int[] starts, int[] heads, double[] score, long[] seq,
                                double[] headScore, long[] headSeq) {
        for (int j = 0; j < count; j++) {
            int g = first + j;
            int h = heads[j];
            out.starts[g] = starts[j];
            out.heads[g] = h;
            headScore[g] = score[h];
            headSeq[g] = seq[h];
            out.order[g] = g;
        }
    }

    private void pickUnsorted(final double[] score, final long[] seq, final long[] spread, byte[] medium, final long[] refs,
                              int[] phases, final int total, final List<Cands> rows, List<Node> chosen, int best,
                              int ladders) {
        int ladder = Medium.LADDER.ordinal();
        boolean[] taken = null;
        if (config.climbShare > 0.0 && ladders > 0) {
            int limit = Math.min(config.beamWidth, chosen.size() + (int) Math.round(config.beamWidth * config.climbShare));
            taken = new boolean[total];
            if (limit > chosen.size()) {
                Grouped climb = group(score, seq, spread, total, medium, ladder, null);
                int[] climbers = new int[limit - chosen.size()];
                int climbing = pickRounds(score, seq, climb.members, climb.starts, climb.order, 0, climb.groups, climbers, 0);
                for (int k = 0; k < climbing; k++) {
                    int i = climbers[k];
                    Node n = nodeOf(rows, refs[i], i);
                    n.chosen = true;
                    chosen.add(n);
                    taken[i] = true;
                }
                letGo(climb);
            }
        }
        if (phases != null) taken = phasePick(score, seq, phases, refs, total, taken, rows, chosen);
        lap(3);
        long g0 = System.nanoTime();
        Grouped all = group(score, seq, spread, total, null, -1, taken);
        int near = 0;
        while (near < all.groups && score[all.heads[all.order[near]]] <= score[best] + config.groupMargin) near++;
        groupNanos += System.nanoTime() - g0;
        lap(6);
        final int[] picked = new int[Math.max(0, config.beamWidth - chosen.size())];
        int count = pickRounds(score, seq, all.members, all.starts, all.order, 0, near, picked, 0);
        count = pickRounds(score, seq, all.members, all.starts, all.order, near, all.groups, picked, count);
        lap(7);
        letGo(all);
        sortByScore(picked, 0, count, score, seq);
        final Node[] made = new Node[count];
        final int making = count;
        final AtomicInteger cursor = new AtomicInteger();
        final int row0 = startRow + depth;
        int workers = SIZED_CREW ? crew(making, 128) : making < 512 ? 1 : expanders.size();
        final long[] replayed = new long[workers];
        List<Callable<Void>> makers = new ArrayList<Callable<Void>>();
        for (int w = 0; w < workers; w++) {
            final Expander e = expanders.get(w);
            final int worker = w;
            makers.add(new Callable<Void>() {
                @Override
                public Void call() {
                    long ticks = 0;
                    for (int k0 = cursor.getAndAdd(16); k0 < making; k0 = cursor.getAndAdd(16)) {
                        int end = Math.min(making, k0 + 16);
                        for (int k = k0; k < end; k++) {
                            Node n = nodeOf(rows, refs[picked[k]], picked[k]);
                            made[k] = n;
                            if (LAZY_STATES) ticks += restoreState(e, n, row0);
                        }
                    }
                    replayed[worker] = ticks;
                    return null;
                }
            });
        }
        runAll(makers);
        for (long t : replayed) simTicks += t;
        for (int k = 0; k < count; k++) chosen.add(made[k]);
        lap(8);
    }

    private boolean[] phasePick(double[] score, long[] seq, int[] phases, long[] refs, int total, boolean[] skip,
                                List<Cands> rows, List<Node> chosen) {
        int limit = Math.min(config.beamWidth, chosen.size() + (int) Math.round(config.beamWidth * config.phaseShare));
        if (chosen.size() >= limit) return skip;
        int size = 256;
        int[] keys = new int[size];
        int[] ids = new int[size];
        int[] counts = new int[64];
        int mask = size - 1;
        int buckets = 0;
        int[] bucketOf = new int[total];
        int live = 0;
        for (int i = 0; i < total; i++) {
            if (skip != null && skip[i]) {
                bucketOf[i] = -1;
                continue;
            }
            int key = phases[i];
            int at = (key ^ (key >>> 15)) * 0x9E3779B1 >>> 16 & mask;
            while (ids[at] != 0 && keys[at] != key) at = (at + 1) & mask;
            int b = ids[at] - 1;
            if (b < 0) {
                if (buckets * 2 >= size) {
                    int[] oldKeys = keys;
                    int[] oldIds = ids;
                    size <<= 1;
                    mask = size - 1;
                    keys = new int[size];
                    ids = new int[size];
                    for (int o = 0; o < oldKeys.length; o++) {
                        if (oldIds[o] == 0) continue;
                        int k = oldKeys[o];
                        int to = (k ^ (k >>> 15)) * 0x9E3779B1 >>> 16 & mask;
                        while (ids[to] != 0) to = (to + 1) & mask;
                        keys[to] = k;
                        ids[to] = oldIds[o];
                    }
                    at = (key ^ (key >>> 15)) * 0x9E3779B1 >>> 16 & mask;
                    while (ids[at] != 0) at = (at + 1) & mask;
                }
                if (buckets == counts.length) counts = Arrays.copyOf(counts, buckets * 2);
                b = buckets++;
                keys[at] = key;
                ids[at] = buckets;
            }
            counts[b]++;
            bucketOf[i] = b;
            live++;
        }
        int[] begin = new int[buckets + 1];
        for (int b = 0; b < buckets; b++) begin[b + 1] = begin[b] + counts[b];
        int[] fill = Arrays.copyOf(begin, buckets);
        int[] members = new int[live];
        for (int i = 0; i < total; i++) {
            int b = bucketOf[i];
            if (b >= 0) members[fill[b]++] = i;
        }
        int depthCap = config.phaseDepth;
        int[] heads = new int[buckets];
        int[] sizes = new int[buckets];
        int used = 0;
        for (int b = 0; b < buckets; b++) {
            int take = Math.min(counts[b], depthCap);
            if (take <= 0) continue;
            if (take < counts[b]) smallestFirst(score, seq, members, begin[b], begin[b + 1], take);
            sortByScore(members, begin[b], begin[b] + take, score, seq);
            sizes[b] = take;
            heads[used++] = members[begin[b]];
        }
        sortByScore(heads, 0, used, score, seq);
        boolean[] taken = skip != null ? skip : new boolean[total];
        for (int round = 0; chosen.size() < limit; round++) {
            boolean any = false;
            for (int k = 0; k < used; k++) {
                int b = bucketOf[heads[k]];
                if (round >= sizes[b]) continue;
                any = true;
                if (chosen.size() >= limit) break;
                int i = members[begin[b] + round];
                Node n = nodeOf(rows, refs[i], i);
                n.chosen = true;
                chosen.add(n);
                taken[i] = true;
            }
            if (!any) break;
        }
        return taken;
    }

    private int pickRounds(final double[] score, final long[] seq, final int[] members, final int[] starts,
                           final int[] order, final int from, final int to, final int[] picked, final int have) {
        int need = picked.length - have;
        if (need <= 0 || from >= to) return have;
        final int cap = config.beamWidth;
        int lo = 0;
        int hi = cap;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            long taken = 0;
            for (int k = from; k < to; k++) {
                int g = order[k];
                taken += Math.min(Math.min(starts[g + 1] - starts[g], cap), mid);
            }
            if (taken <= need) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        final int rounds = lo;
        final int[] base = new int[to - from + 1];
        for (int k = from; k < to; k++) {
            int g = order[k];
            base[k - from + 1] = base[k - from] + Math.min(Math.min(starts[g + 1] - starts[g], cap), rounds);
        }
        final AtomicInteger cursor = new AtomicInteger(from);
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (int w = 0, crew = crew(starts[starts.length - 1], PART_GRAIN); w < crew; w++) {
            tasks.add(new Callable<Void>() {
                @Override
                public Void call() {
                    for (int k0 = cursor.getAndAdd(64); k0 < to; k0 = cursor.getAndAdd(64)) {
                        int end = Math.min(to, k0 + 64);
                        for (int k = k0; k < end; k++) {
                            int g = order[k];
                            int count = starts[g + 1] - starts[g];
                            int take = Math.min(Math.min(count, cap), rounds);
                            if (take > 0 && take < count) smallestFirst(score, seq, members, starts[g], starts[g + 1], take);
                            int at = have + base[k - from];
                            for (int i = 0; i < take; i++) picked[at + i] = members[starts[g] + i];
                        }
                    }
                    return null;
                }
            });
        }
        if (rounds > 0) runAll(tasks);
        int filled = have + base[to - from];
        int left = need - base[to - from];
        for (int k = from; k < to && left > 0; k++) {
            int g = order[k];
            int count = starts[g + 1] - starts[g];
            if (Math.min(count, cap) <= rounds) continue;
            int next = members[starts[g] + rounds];
            for (int i = starts[g] + rounds + 1; i < starts[g + 1]; i++) {
                int m = members[i];
                if (score[m] < score[next] || (score[m] == score[next] && seq[m] < seq[next])) next = m;
            }
            picked[filled++] = next;
            left--;
        }
        return filled;
    }

    private static boolean ahead(double[] score, long[] seq, int x, int y) {
        int c = Double.compare(score[x], score[y]);
        return c < 0 || (c == 0 && seq[x] < seq[y]);
    }

    private static void sortByScore(int[] a, int from, int to, double[] score, long[] seq) {
        int lo = from;
        int hi = to;
        while (hi - lo > 16) {
            long cut = partition(a, lo, hi, score, seq);
            int i = (int) (cut >>> 32);
            int end = (int) cut;
            if (end - lo < hi - i) {
                sortByScore(a, lo, end, score, seq);
                lo = i;
            } else {
                sortByScore(a, i, hi, score, seq);
                hi = end;
            }
        }
        for (int k = lo + 1; k < hi; k++) {
            insert(a, lo, k, score, seq);
        }
    }

    private static long partition(int[] a, int lo, int hi, double[] score, long[] seq) {
        int pivot = a[(lo + hi) >>> 1];
        int i = lo;
        int j = hi - 1;
        while (i <= j) {
            while (ahead(score, seq, a[i], pivot)) {
                i++;
            }
            while (ahead(score, seq, pivot, a[j])) {
                j--;
            }
            if (i <= j) {
                int t = a[i];
                a[i] = a[j];
                a[j] = t;
                i++;
                j--;
            }
        }
        return (long) i << 32 | j + 1;
    }

    private static void insert(int[] a, int lo, int k, double[] score, long[] seq) {
        int v = a[k];
        int m = k - 1;
        while (m >= lo && ahead(score, seq, v, a[m])) {
            a[m + 1] = a[m];
            m--;
        }
        a[m + 1] = v;
    }

    private static final int PICK_PARTS = 64;
    private static final int PICK_SHIFT = 58;

    private void restoreStates(final List<Node> chosen) {
        final AtomicInteger cursor = new AtomicInteger();
        final int total = chosen.size();
        final long[] replayed = new long[expanders.size()];
        final int row0 = startRow + depth;
        int waiting = 0;
        for (int k = 0; k < total; k++) {
            Node n = chosen.get(k);
            if (n.lazy && n.checkpoint == null) waiting++;
        }
        List<Callable<Void>> tasks = new ArrayList<Callable<Void>>();
        for (int k = 0; k < (waiting == 0 ? 0 : waiting < 64 ? 1 : expanders.size()); k++) {
            final Expander e = expanders.get(k);
            final int worker = k;
            tasks.add(new Callable<Void>() {
                @Override
                public Void call() {
                    long ticks = 0;
                    for (int i = cursor.getAndAdd(16); i < total; i = cursor.getAndAdd(16)) {
                        int end = Math.min(total, i + 16);
                        for (int j = i; j < end; j++) ticks += restoreState(e, chosen.get(j), row0);
                    }
                    replayed[worker] = ticks;
                    return null;
                }
            });
        }
        if (!tasks.isEmpty()) runAll(tasks);
        for (long t : replayed) simTicks += t;
        held.addLast(chosen);
        while (held.size() > lazyHold) {
            for (Node n : held.removeFirst()) n.checkpoint = null;
        }
    }

    private int restoreState(Expander e, Node n, int row0) {
        if (!n.lazy || n.checkpoint != null) return 0;
        int row = row0 - n.hold;
        if (n.from != null) return replayDetour(e, n, row);
        e.sim.restoreCheckpoint(n.parent.checkpoint);
        for (int t = 0; t < n.hold; t++) e.step(n.action.keys(), t == 0 ? n.yawDelta : 0f, row + t);
        n.checkpoint = e.sim.saveCheckpoint();
        if (n.probe == null) n.probe = RouteProbe.read(e.sim);
        if (CHECK_TWINS) {
            RouteProbe q = RouteProbe.read(e.sim);
            RouteProbe p = n.probe;
            TWIN_CHECKS.incrementAndGet();
            if (Double.doubleToLongBits(q.position.x) != Double.doubleToLongBits(p.position.x)
                    || Double.doubleToLongBits(q.position.y) != Double.doubleToLongBits(p.position.y)
                    || Double.doubleToLongBits(q.position.z) != Double.doubleToLongBits(p.position.z)
                    || Double.doubleToLongBits(q.velocity.x) != Double.doubleToLongBits(p.velocity.x)
                    || Double.doubleToLongBits(q.velocity.y) != Double.doubleToLongBits(p.velocity.y)
                    || Double.doubleToLongBits(q.velocity.z) != Double.doubleToLongBits(p.velocity.z)
                    || Float.floatToIntBits(q.yaw) != Float.floatToIntBits(p.yaw) || q.onGround != p.onGround
                    || q.sprinting != p.sprinting || q.sneaking != p.sneaking || q.wallCollision != p.wallCollision
                    || q.medium != p.medium) {
                TWIN_MISMATCHES.incrementAndGet();
            }
        }
        return n.hold;
    }


    private static int replayDetour(Expander e, Node n, int row) {
        e.sim.restoreCheckpoint(n.from);
        n.from = null;
        int before = n.hold - n.climbAfter;
        for (int t = 0; t < n.hold; t++) {
            float yaw = n.yaws != null ? n.yaws[t] : t == 0 ? n.yawDelta : 0f;
            e.step(t < before ? n.action.keys() : CLIMB, yaw, row + t);
        }
        n.checkpoint = e.sim.saveCheckpoint();
        n.probe = RouteProbe.read(e.sim);
        return 0;
    }

    private List<List<Node>> spreadGroups(Node[] sorted) {
        int size = 1024;
        while (size < sorted.length * 2) size <<= 1;
        long[] keys = new long[size];
        int[] slots = new int[size];
        int mask = size - 1;
        List<List<Node>> groups = new ArrayList<List<Node>>();
        int cap = config.beamWidth;
        for (Node n : sorted) {
            if (n.chosen) continue;
            long key = n.spread;
            int at = (int) (key ^ (key >>> 29)) & mask;
            while (slots[at] != 0 && keys[at] != key) at = (at + 1) & mask;
            List<Node> group;
            if (slots[at] == 0) {
                group = new ArrayList<Node>();
                groups.add(group);
                keys[at] = key;
                slots[at] = groups.size();
            } else {
                group = groups.get(slots[at] - 1);
            }
            if (group.size() < cap) group.add(n);
        }
        return groups;
    }

    private void phaseQuota(Node[] sorted, List<Node> chosen) {
        int limit = Math.min(config.beamWidth, chosen.size() + (int) Math.round(config.beamWidth * config.phaseShare));
        java.util.LinkedHashMap<Long, List<Node>> buckets = new java.util.LinkedHashMap<Long, List<Node>>();
        for (Node n : sorted) {
            if (n.chosen) continue;
            long key = phaseKey(n.probe);
            List<Node> b = buckets.get(key);
            if (b == null) {
                b = new ArrayList<Node>();
                buckets.put(key, b);
            }
            if (b.size() < config.phaseDepth) b.add(n);
        }
        List<List<Node>> groups = new ArrayList<List<Node>>(buckets.values());
        for (int round = 0; chosen.size() < limit; round++) {
            boolean any = false;
            for (List<Node> g : groups) {
                if (round >= g.size()) continue;
                any = true;
                if (chosen.size() >= limit) break;
                Node n = g.get(round);
                n.chosen = true;
                chosen.add(n);
            }
            if (!any) break;
        }
    }

    private void climbQuota(Node[] sorted, List<Node> chosen) {
        int limit = Math.min(config.beamWidth, chosen.size() + (int) Math.round(config.beamWidth * config.climbShare));
        java.util.LinkedHashMap<Long, List<Node>> groups = new java.util.LinkedHashMap<Long, List<Node>>();
        for (Node n : sorted) {
            if (n.chosen || !n.ladder) continue;
            long key = n.spread;
            List<Node> g = groups.get(key);
            if (g == null) {
                g = new ArrayList<Node>();
                groups.put(key, g);
            }
            g.add(n);
        }
        for (int round = 0; chosen.size() < limit; round++) {
            boolean any = false;
            for (List<Node> g : groups.values()) {
                if (round >= g.size()) continue;
                any = true;
                if (chosen.size() >= limit) break;
                Node n = g.get(round);
                n.chosen = true;
                chosen.add(n);
            }
            if (!any) break;
        }
    }

    private long phaseKey(RouteProbe p) {
        return phaseKey(p.position.y, p.velocity.y, p.medium.ordinal(), p.onGround);
    }

    private long phaseKey(double py, double pvy, int medium, boolean onGround) {
        long y = (long) Math.floor(py / config.phaseHeight) & 0xFFFFL;
        long vy = (long) Math.floor(pvy / config.phaseVelocity) & 0xFFL;
        return (y << 16) | (vy << 4) | ((long) medium << 1) | (onGround ? 1L : 0L);
    }

    private void roundRobin(List<List<Node>> groups, List<Node> chosen) {
        for (int round = 0; chosen.size() < config.beamWidth; round++) {
            boolean any = false;
            for (List<Node> group : groups) {
                if (round >= group.size()) continue;
                any = true;
                if (chosen.size() < config.beamWidth) chosen.add(group.get(round));
            }
            if (!any) break;
        }
    }

    private void traceReference(Checkpoint start, List<InputRow> rows) {
        sim.restoreCheckpoint(start);
        double turn = 0.0;
        try {
            for (int i = 0; i < rows.size(); i++) {
                InputRow r = rows.get(i);
                sim.setBlockPatches(patches.at(startRow + i));
                sim.applyInput(r);
                sim.tick();
                Float yaw = r.getYaw();
                if (yaw != null && !r.isYawLocked()) turn += Math.abs(yaw) * config.turnCostPerDegree;
                RouteProbe p = RouteProbe.read(sim);
                referenceProbes.add(p);
                referenceTurn.add(turn);
                if (goal.reached(p)) {
                    referenceGoalTick = i + 1;
                    break;
                }
            }
        } finally {
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.restoreCheckpoint(start);
        }
    }

    private void sampleReference(List<Node> candidates, List<Node> chosen, double cutoff) {
        int index = depth - 1;
        if (index < 0 || index >= referenceProbes.size()) return;
        RouteProbe ref = referenceProbes.get(index);
        double refScore = estimate(ref) + referenceTurn.get(index);
        int rank = 0;
        for (Node n : candidates) {
            if (n.score < refScore) rank++;
        }
        double nearest = Double.POSITIVE_INFINITY;
        for (Node n : chosen) {
            double dx = n.probe.position.x - ref.position.x;
            double dy = n.probe.position.y - ref.position.y;
            double dz = n.probe.position.z - ref.position.z;
            nearest = Math.min(nearest, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        referenceSamples.add(new ReferenceSample(depth, ref, refScore, rank, candidates.size(), chosen.size(),
                cutoff, nearest));
    }

    private InputRow buildRow(Set<Key> keys, float yawDelta) {
        InputRow row = new InputRow();
        if (template != null) {
            row.copyEffectsFrom(template);
            row.setHotbarSlot(template.getHotbarSlot());
        }
        for (Key k : keys) row.setKeyActive(k, true);
        row.setYaw(yawDelta == 0f ? null : Float.valueOf(yawDelta));
        return row;
    }

    public static final class NearMiss {
        public final int ticks;
        public final double distance;
        public final List<InputRow> rows;

        NearMiss(int ticks, double distance, List<InputRow> rows) {
            this.ticks = ticks;
            this.distance = distance;
            this.rows = rows;
        }
    }

    private final Map<Integer, NearMiss> nearMisses = new HashMap<Integer, NearMiss>();
    private final java.util.ArrayDeque<NearMiss> replacedMisses = new java.util.ArrayDeque<NearMiss>();
    private long chunksMade;
    private long mergedIn;
    private long mergedOut;
    private long expandNanos;
    private long accountNanos;
    private long mergeNanos;
    private long sortNanos;
    private long groupNanos;
    private long pickNanos;
    private final java.util.concurrent.atomic.LongAdder landingNanos = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder landingCalls = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder landingDead = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder landingAudited = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder landingWrong = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder funnelRolls = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder funnelTicks = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder funnelHits = new java.util.concurrent.atomic.LongAdder();

    private static final boolean LAYER_PROFILE = Boolean.getBoolean("pkc.route.layerProfile");
    private static final String[] LAP_NAMES = {"byShard", "shards", "fills", "quota", "scatter", "grouping", "heads", "rounds",
            "nodes", "release", "restore", "mark", "order"};
    private static final java.lang.management.ThreadMXBean LAP_CLOCK = java.lang.management.ManagementFactory.getThreadMXBean();
    private final long[] lapNanos = new long[LAP_NAMES.length];
    private long lapMark;

    private void lap(int part) {
        if (!LAYER_PROFILE) return;
        long now = LAP_CLOCK.getCurrentThreadCpuTime();
        lapNanos[part] += now - lapMark;
        lapMark = now;
    }

    public String profile() {
        String base = String.format(java.util.Locale.ROOT, "expand %.2f account %.2f merge %.2f sort %.2f groups %.2f pick %.2f of %.2f s cands %dk kept %dk held %d MB",
                expandNanos / 1e9, accountNanos / 1e9, mergeNanos / 1e9, sortNanos / 1e9, groupNanos / 1e9, pickNanos / 1e9,
                elapsedNanos / 1e9, mergedIn / 1000, mergedOut / 1000, chunksMade * (CHUNK * 76L) >> 20);
        if (config.adaptiveExpand) base += " refined " + refined;
        if (LAYER_PROFILE) {
            StringBuilder parts = new StringBuilder(base).append(" | barriers ").append(barrierCount).append(" wakes ")
                    .append(wakeCount).append(" | layer end cpu ms of the stepping thread");
            for (int k = 0; k < LAP_NAMES.length; k++) {
                parts.append(' ').append(LAP_NAMES[k]).append(' ').append(lapNanos[k] / 1000000L);
            }
            base = parts.toString();
        }
        if (!config.landingValue && !config.goalFunnel) return base;
        String more = String.format(java.util.Locale.ROOT, " landing %.2f cpu s %dk calls %dk dead funnel %d rolls %d ticks %d hits",
                landingNanos.sum() / 1e9, landingCalls.sum() / 1000, landingDead.sum() / 1000, funnelRolls.sum(),
                funnelTicks.sum(), funnelHits.sum());
        if (config.landingAudit) more += " audit " + landingWrong.sum() + " wrong of " + landingAudited.sum();
        if (config.takeoffValue) more += String.format(java.util.Locale.ROOT, " takeoff %.2f cpu s %dk calls %dk dead",
                takeoffNanos.sum() / 1e9, takeoffCalls.sum() / 1000, takeoffDead.sum() / 1000);
        return base + more;
    }

    public List<NearMiss> nearMisses() {
        List<NearMiss> out;
        synchronized (nearMisses) {
            out = new ArrayList<NearMiss>(nearMisses.values());
            out.addAll(replacedMisses);
        }
        Collections.sort(out, (a, b) -> a.distance != b.distance ? Double.compare(a.distance, b.distance) : Integer.compare(a.ticks, b.ticks));
        return out;
    }

    private boolean nearMissWanted(int ticks, double distance) {
        synchronized (nearMisses) {
            NearMiss old = nearMisses.get(ticks);
            if (old != null) return old.distance > distance;
            return nearMisses.size() < config.nearMisses;
        }
    }

    private void recordNearMiss(int ticks, double distance, Node from, List<Set<Key>> keys, List<Float> yaws) {
        synchronized (nearMisses) {
            NearMiss old = nearMisses.get(ticks);
            if (old != null && old.distance <= distance) return;
            if (old == null && nearMisses.size() >= config.nearMisses) return;
            List<InputRow> rows = rowsTo(from);
            for (int i = 0; i < keys.size(); i++) rows.add(buildRow(keys.get(i), yaws.get(i)));
            if (old != null) {
                replacedMisses.addLast(old);
                if (replacedMisses.size() > config.nearMisses) replacedMisses.removeFirst();
            }
            nearMisses.put(ticks, new NearMiss(ticks, distance, rows));
        }
    }

    private static final boolean PRUNE_TWINS = !Boolean.getBoolean("pkc.route.noPrune");
    private static final boolean BARE_CHILDREN = !Boolean.getBoolean("pkc.route.probeChildren");
    private static final double REACH_SLACK = 1.0e-3;
    private static final boolean LAZY_STATES = !Boolean.getBoolean("pkc.route.eagerStates");
    private static final boolean PICK_UNSORTED = !Boolean.getBoolean("pkc.route.sortedPick");
    private static final boolean SAME_PATCHES = !Boolean.getBoolean("pkc.route.patchEveryTick");
    private static final boolean EXACT_SCALE = !Boolean.getBoolean("pkc.route.divideCells");
    private static final boolean SIZED_CREW = !Boolean.getBoolean("pkc.route.fullCrew");
    private static final int PART_GRAIN = Integer.getInteger("pkc.route.partGrain", 4096);
    private static final long SPIN_NANOS = Long.getLong("pkc.route.spinMicros", 0L) * 1000L;
    private static final boolean CALLER_RUNS = !Boolean.getBoolean("pkc.route.noCallerRuns");
    private static final boolean PART_CURSOR = !Boolean.getBoolean("pkc.route.taskPerPart");
    private static final boolean CHECK_TWINS = Boolean.getBoolean("pkc.route.checkPrune");
    private static final int WET = Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA;
    public static final java.util.concurrent.atomic.AtomicLong TWIN_CHECKS = new java.util.concurrent.atomic.AtomicLong();
    public static final java.util.concurrent.atomic.AtomicLong TWIN_MISMATCHES = new java.util.concurrent.atomic.AtomicLong();

    private static boolean sameChild(FastPlayer a, FastPlayer b, boolean facing) {
        return Double.doubleToLongBits(a.posX) == Double.doubleToLongBits(b.posX)
                && Double.doubleToLongBits(a.posY) == Double.doubleToLongBits(b.posY)
                && Double.doubleToLongBits(a.posZ) == Double.doubleToLongBits(b.posZ)
                && Double.doubleToLongBits(a.minX) == Double.doubleToLongBits(b.minX)
                && Double.doubleToLongBits(a.minY) == Double.doubleToLongBits(b.minY)
                && Double.doubleToLongBits(a.minZ) == Double.doubleToLongBits(b.minZ)
                && Double.doubleToLongBits(a.maxX) == Double.doubleToLongBits(b.maxX)
                && Double.doubleToLongBits(a.maxY) == Double.doubleToLongBits(b.maxY)
                && Double.doubleToLongBits(a.maxZ) == Double.doubleToLongBits(b.maxZ)
                && Double.doubleToLongBits(a.motionX) == Double.doubleToLongBits(b.motionX)
                && Double.doubleToLongBits(a.motionY) == Double.doubleToLongBits(b.motionY)
                && Double.doubleToLongBits(a.motionZ) == Double.doubleToLongBits(b.motionZ)
                && (!facing || Float.floatToIntBits(a.yaw) == Float.floatToIntBits(b.yaw))
                && a.onGround == b.onGround && a.collidedHorizontally == b.collidedHorizontally
                && a.collidedVertically == b.collidedVertically && a.inWater == b.inWater && a.inWeb == b.inWeb
                && a.sprinting == b.sprinting && a.sneaking == b.sneaking
                && Float.floatToIntBits(a.jumpMovementFactor) == Float.floatToIntBits(b.jumpMovementFactor)
                && Float.floatToIntBits(a.fallDistance) == Float.floatToIntBits(b.fallDistance)
                && a.prevSneak == b.prevSneak
                && Float.floatToIntBits(a.prevMoveForward) == Float.floatToIntBits(b.prevMoveForward)
                && a.sprintToggleTimer == b.sprintToggleTimer && a.sprintingTicksLeft == b.sprintingTicksLeft
                && Float.floatToIntBits(a.moveForward) == Float.floatToIntBits(b.moveForward)
                && Float.floatToIntBits(a.moveStrafe) == Float.floatToIntBits(b.moveStrafe)
                && a.medium == b.medium;
    }

    private final class Expander {
        final Simulator sim;
        final FastSimulator fast;
        final boolean lean;
        final boolean screened;
        private boolean bare;
        final boolean risingHolds;
        final InputRow scratch = new InputRow();
        long ticks;
        private Expansion out;
        private long ordinal;
        final Map<Integer, Cands> pending = new HashMap<Integer, Cands>();
        private Cands[] nearRows = new Cands[maxHold + 2];
        private List<BlockPatch> patched;
        private int nearDepth = -1;
        private Node faced;
        @SuppressWarnings("unchecked")
        private List<BlockPatch>[] patchRows = new List[256];
        private int[] ownKeys = new int[1024 * 7];
        private int kx;
        private int ky;
        private int kz;
        private int kvx;
        private int kvy;
        private int kvz;
        private int kflags;
        private int khash;
        private int[] ownHolds = new int[1024];
        private double[] ownCosts = new double[1024];
        private int[] ownSlots = new int[1024];
        private int[] ownTags = new int[1024];
        private int ownCount;
        private float facedDelta;
        private final boolean prune;
        private final int[] singleMasks;
        private final int[] singleStill;
        private final int[] singleTwin;
        private final int[] singleCounted;
        private final boolean[] singleIdle;
        private final int[] holdMasks;
        private final int[] holdStill;
        private final int[] holdTwin;
        private final int[] holdCounted;
        private final boolean[] holdIdle;
        private final FastPlayer[] singleSeen;
        private final FastPlayer[][] holdSeen;
        private final int[] holdRan;

        Expander(Simulator sim) {
            this.sim = sim;
            this.fast = sim instanceof FastSimulator ? (FastSimulator) sim : null;
            this.lean = fast != null && goal.needsGround();
            this.screened = SCREENED && fast != null && !goal.needsGround();
            boolean rising = true;
            for (int k = 1; k < config.holdTicks.length; k++) {
                if (config.holdTicks[k] <= config.holdTicks[k - 1]) rising = false;
            }
            this.risingHolds = rising;
            this.prune = fast != null && fast.model() instanceof Movement189 && PRUNE_TWINS;
            this.singleMasks = masksOf(actions);
            this.singleStill = stillOf(actions, singleMasks);
            this.singleTwin = twinOf(actions, singleMasks);
            this.singleCounted = new int[actions.size()];
            this.singleIdle = new boolean[actions.size()];
            this.holdMasks = masksOf(holds);
            this.holdStill = stillOf(holds, holdMasks);
            this.holdTwin = twinOf(holds, holdMasks);
            this.holdCounted = new int[holds.size()];
            this.holdIdle = new boolean[holds.size()];
            this.singleSeen = new FastPlayer[CHECK_TWINS ? actions.size() : 0];
            this.holdSeen = new FastPlayer[CHECK_TWINS ? holds.size() : 0][maxHold + 1];
            this.holdRan = new int[holds.size()];
            if (template != null) {
                scratch.copyEffectsFrom(template);
                scratch.setHotbarSlot(template.getHotbarSlot());
            }
        }

        private int[] masksOf(List<RouteAction> list) {
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) out[i] = mask(list.get(i).keys());
            return out;
        }

        private int[] stillOf(List<RouteAction> list, int[] masks) {
            int moving = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D;
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = -1;
                RouteAction a = list.get(i);
                if ((masks[i] & moving) != 0) continue;
                if (!a.facesGoal() && a.turn() == 0f) continue;
                for (int j = 0; j < i; j++) {
                    RouteAction b = list.get(j);
                    if (masks[j] == masks[i] && !b.facesGoal() && b.turn() == 0f) {
                        out[i] = j;
                        break;
                    }
                }
            }
            return out;
        }

        private int[] twinOf(List<RouteAction> list, int[] masks) {
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = -1;
                if ((masks[i] & FastMovement.JUMP) == 0) continue;
                RouteAction a = list.get(i);
                for (int j = 0; j < i; j++) {
                    RouteAction b = list.get(j);
                    if (masks[j] == (masks[i] & ~FastMovement.JUMP)
                            && Float.floatToIntBits(a.turn()) == Float.floatToIntBits(b.turn())) {
                        out[i] = j;
                        break;
                    }
                }
            }
            return out;
        }

        private List<BlockPatch> patchesAt(int row) {
            int at = row - startRow;
            if (at < 0) return patches.at(row);
            List<BlockPatch> known = at < patchRows.length ? patchRows[at] : null;
            return known != null ? known : loadPatches(row, at);
        }

        private List<BlockPatch> loadPatches(int row, int at) {
            if (at >= patchRows.length) patchRows = Arrays.copyOf(patchRows, Math.max(at + 1, patchRows.length * 2));
            List<BlockPatch> known = patches.at(row);
            patchRows[at] = known;
            return known;
        }

        private void cellAt(double px, double py, double pz, double vx, double vy, double vz, int flags) {
            kx = (int) cellIndex(px, config.cellSize, cellScale);
            ky = (int) cellIndex(py, config.cellSize, cellScale);
            kz = (int) cellIndex(pz, config.cellSize, cellScale);
            kvx = (int) cellIndex(vx, config.horizontalVelocityCell, horizontalScale);
            kvy = (int) cellIndex(vy, config.verticalVelocityCell, verticalScale);
            kvz = (int) cellIndex(vz, config.horizontalVelocityCell, horizontalScale);
            kflags = flags;
            khash = Cell.hashOf(kx, ky, kz, kvx, kvy, kvz, flags);
        }

        private boolean cheapest(int hold, double turnCost) {
            if (ownCount * 2 >= ownHolds.length) growOwn();
            int mask = ownHolds.length - 1;
            int i = spreadBits(khash * 31 + hold) & mask;
            int[] keys = ownKeys;
            while (true) {
                int h = ownHolds[i];
                if (h == 0) {
                    int o = i * 7;
                    keys[o] = kx;
                    keys[o + 1] = ky;
                    keys[o + 2] = kz;
                    keys[o + 3] = kvx;
                    keys[o + 4] = kvy;
                    keys[o + 5] = kvz;
                    keys[o + 6] = kflags;
                    ownHolds[i] = hold + 1;
                    ownCosts[i] = turnCost;
                    ownTags[i] = khash;
                    ownSlots[ownCount++] = i;
                    return true;
                }
                if (ownTags[i] == khash && h == hold + 1) {
                    int o = i * 7;
                    if (keys[o] == kx && keys[o + 1] == ky && keys[o + 2] == kz && keys[o + 3] == kvx && keys[o + 4] == kvy
                            && keys[o + 5] == kvz && keys[o + 6] == kflags) {
                        if (ownCosts[i] <= turnCost) return false;
                        ownCosts[i] = turnCost;
                        return true;
                    }
                }
                i = i + 1 & mask;
            }
        }

        private void growOwn() {
            int[] keys = ownKeys;
            int[] holds = ownHolds;
            double[] costs = ownCosts;
            int count = ownCount;
            int[] slots = ownSlots;
            int[] tags = ownTags;
            int size = holds.length * 2;
            ownKeys = new int[size * 7];
            ownHolds = new int[size];
            ownCosts = new double[size];
            ownSlots = new int[size];
            ownTags = new int[size];
            ownCount = 0;
            int mask = size - 1;
            for (int o = 0; o < count; o++) {
                int from = slots[o];
                int i = spreadBits(tags[from] * 31 + holds[from] - 1) & mask;
                while (ownHolds[i] != 0) i = i + 1 & mask;
                System.arraycopy(keys, from * 7, ownKeys, i * 7, 7);
                ownTags[i] = tags[from];
                ownHolds[i] = holds[from];
                ownCosts[i] = costs[from];
                ownSlots[ownCount++] = i;
            }
        }

        private void clearOwn() {
            for (int o = 0; o < ownCount; o++) ownHolds[ownSlots[o]] = 0;
            ownCount = 0;
        }

        private float faceGoal(Node n) {
            if (faced != n) {
                facedDelta = faceGoalDelta(n.probe);
                faced = n;
            }
            return facedDelta;
        }

        private Cands blockFor(int hold) {
            if (nearDepth != depth) {
                Arrays.fill(nearRows, null);
                nearDepth = depth;
            }
            Cands row = hold < nearRows.length ? nearRows[hold] : null;
            if (row == null) {
                Integer at = depth + hold;
                row = pending.get(at);
                if (row == null) {
                    row = new Cands();
                    pending.put(at, row);
                }
                if (hold < nearRows.length) nearRows[hold] = row;
            }
            return row;
        }

        private boolean coarse;
        private long wanted;

        Expansion refine(Node n, long ordinal, long mask) {
            this.ordinal = ordinal;
            expanding = n;
            clearOwn();
            out = new Expansion();
            out.count = REFINE_INDEX;
            coarse = false;
            wanted = mask;
            long before = ticks;
            Checkpoint cp = n.checkpoint;
            holds(n, cp);
            single(n, cp);
            Expansion done = out;
            done.ticks = ticks - before;
            out = null;
            expanding = null;
            wanted = 0L;
            return done;
        }

        Expansion expand(Node n, long ordinal, boolean coarse) {
            this.coarse = coarse;
            this.wanted = 0L;
            this.ordinal = ordinal;
            expanding = n;
            bare = BARE_CHILDREN && LAZY_STATES && fast != null && lazyProbes && config.cost == null && !config.takeoffValue
                    && !config.landingAudit && config.revisitCost == 0.0;
            clearOwn();
            out = new Expansion();
            long before = ticks;
            Checkpoint cp = n.checkpoint;
            funnel(n, cp);
            if (!coarse) holds(n, cp);
            ladderApproach(n, cp);
            ladderEntry(n, cp);
            single(n, cp);
            random(n, cp);
            Expansion done = out;
            done.ticks = ticks - before;
            out = null;
            expanding = null;
            return done;
        }

        List<Rec> trial(Entry from, Random rnd) {
            List<Rec> recs = new ArrayList<Rec>();
            if (from.probe.medium == Medium.LADDER && !from.probe.wallCollision && config.allowSneak
                    && config.field != null && rnd.nextDouble() < config.archiveLadder) {
                int[] wall = config.field.climbWall(from.probe.position);
                if (wall != null) {
                    ladderTrial(from, wall, rnd, recs);
                    return recs;
                }
            }
            int length = 1 + rnd.nextInt(Math.max(1, config.archiveTrialTicks));
            Set<Key> keys = randomCombos.get(rnd.nextInt(randomCombos.size()));
            double rate = (rnd.nextDouble() * 2.0 - 1.0) * config.archiveTurnRate;
            double head = rnd.nextDouble() < config.archiveFaceGoal ? faceGoalDelta(from.probe) : 0.0;
            sim.restoreCheckpoint(from.checkpoint);
            Step prev = from.step;
            for (int t = 0; t < length && prev.depth < config.maxTicks; t++) {
                if (t > 0 && rnd.nextDouble() < config.archiveKeySwitch) {
                    keys = randomCombos.get(rnd.nextInt(randomCombos.size()));
                }
                double d = rate + (rnd.nextDouble() * 2.0 - 1.0) * config.archiveYawNoise;
                if (t == 0) d += head;
                if (rnd.nextDouble() < config.archiveBigTurn) d = (rnd.nextDouble() * 2.0 - 1.0) * 180.0;
                float yaw = Math.round(d * 10.0) / 10.0f;
                step(keys, yaw, startRow + prev.depth);
                RouteProbe p = RouteProbe.read(sim);
                Step st = new Step(prev, keys, yaw, prev.depth + 1);
                if (goal.reached(p)) {
                    recs.add(new Rec(st, null, null, p, 0.0, true));
                    break;
                }
                if (p.position.y < floorY) break;
                if (config.field != null && config.useField && Double.isInfinite(config.field.distance(p))) break;
                prev = st;
                Cell c = archiveCell(p);
                Entry old = archive.get(c);
                if (old != null && old.step.depth <= st.depth) continue;
                recs.add(new Rec(st, c, sim.saveCheckpoint(), p, estimate(p), false));
            }
            return recs;
        }

        private void ladderTrial(Entry from, int[] wall, Random rnd, List<Rec> recs) {
            List<Double> headings = approachHeadings(wall, from.probe.velocity);
            double heading = headings.get(rnd.nextInt(headings.size()));
            int side = rnd.nextInt(3) - 1;
            Set<Key> creep = side == 0 ? RouteAction.combo(Key.W, Key.SNEAK)
                    : side > 0 ? RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK)
                    : RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK);
            float delta = (float) wrapDegrees(heading + 45.0 * side - from.probe.yaw);
            sim.restoreCheckpoint(from.checkpoint);
            Step prev = from.step;
            boolean contact = false;
            for (int t = 0; t < config.ladderApproachTicks && prev.depth < config.maxTicks; t++) {
                float yaw = t == 0 ? delta : 0f;
                step(creep, yaw, startRow + prev.depth);
                RouteProbe p = RouteProbe.read(sim);
                prev = new Step(prev, creep, yaw, prev.depth + 1);
                if (goal.reached(p)) {
                    recs.add(new Rec(prev, null, null, p, 0.0, true));
                    return;
                }
                if (p.medium != Medium.LADDER) return;
                if (p.wallCollision) {
                    contact = true;
                    break;
                }
            }
            if (!contact) return;
            Set<Key> climb = RouteAction.combo(Key.W);
            int extra = rnd.nextInt(9);
            for (int t = 0; t <= extra && prev.depth < config.maxTicks; t++) {
                if (t > 0) {
                    step(climb, 0f, startRow + prev.depth);
                    prev = new Step(prev, climb, 0f, prev.depth + 1);
                }
                RouteProbe p = RouteProbe.read(sim);
                if (goal.reached(p)) {
                    recs.add(new Rec(prev, null, null, p, 0.0, true));
                    return;
                }
                Cell c = archiveCell(p);
                Entry old = archive.get(c);
                if (old != null && old.step.depth <= prev.depth) continue;
                recs.add(new Rec(prev, c, sim.saveCheckpoint(), p, estimate(p), false));
            }
        }

        private final RouteAction funnelSprint = new RouteAction(RouteAction.combo(Key.W, Key.SPRINT), 0f);
        private final RouteAction funnelWalk = new RouteAction(RouteAction.combo(Key.W), 0f);
        private double[] funnelWeight = new double[64];

        private void funnel(Node n, Checkpoint cp) {
            if (!config.goalFunnel || fast == null) return;
            RouteProbe p = n.probe;
            if (p.onGround || p.medium != Medium.NONE) return;
            AABB box = region;
            double gy = box.min.y;
            if (Double.isInfinite(gy) || Double.isInfinite(box.min.x) || Double.isInfinite(box.max.x)
                    || Double.isInfinite(box.min.z) || Double.isInfinite(box.max.z)) return;
            if (funnelWeight.length < config.funnelTicks + 2) funnelWeight = new double[config.funnelTicks + 2];
            double y = p.position.y;
            double w = p.velocity.y;
            double f = 1.0;
            double drift = 0.0;
            double reach = 0.0;
            boolean above = y >= gy;
            int m = -1;
            for (int k = 1; k <= config.funnelTicks; k++) {
                y += w;
                w = (w - 0.08) * 0.98;
                drift += f;
                f *= 0.91;
                reach += drift;
                funnelWeight[k] = drift;
                if (y >= gy) {
                    above = true;
                } else if (above) {
                    m = k;
                    break;
                } else if (w <= 0.0) {
                    return;
                }
            }
            if (m < 0 || depth + m > config.maxTicks) return;
            double thrust = p.sprinting ? 0.02548 : 0.0196;
            int steer = m - 1;
            funnelWeight[0] = 0.0;
            double before = funnelWeight[steer];
            double last = funnelWeight[m] - before;
            double span = 0.0;
            for (int k = 1; k <= steer; k++) span += funnelWeight[k];
            double cx = p.position.x + p.velocity.x * before;
            double cz = p.position.z + p.velocity.z * before;
            double ex = p.velocity.x * last;
            double ez = p.velocity.z * last;
            double mx = Math.min(0.05, (box.max.x - box.min.x) * 0.25);
            double mz = Math.min(0.05, (box.max.z - box.min.z) * 0.25);
            double nx = clamp(cx, box.min.x + mx, box.max.x - mx);
            double nz = clamp(cz, box.min.z + mz, box.max.z - mz);
            double near = Math.sqrt((nx - cx) * (nx - cx) + (nz - cz) * (nz - cz));
            if (near > thrust * span + config.nearMissRadius) return;
            if (funnelRoll(n, cp, m, cx, cz, nx, nz, thrust, span, 1.0)) return;
            double lx = clamp(cx + ex, box.min.x + mx, box.max.x - mx) - ex;
            double lz = clamp(cz + ez, box.min.z + mz, box.max.z - mz) - ez;
            if (funnelRoll(n, cp, m, cx, cz, lx, lz, thrust, span, 1.0)) return;
            double midX = (box.min.x + box.max.x) * 0.5 - ex;
            double midZ = (box.min.z + box.max.z) * 0.5 - ez;
            if (Math.sqrt((midX - cx) * (midX - cx) + (midZ - cz) * (midZ - cz)) <= thrust * span
                    && funnelRoll(n, cp, m, cx, cz, midX, midZ, thrust, span, 1.0)) return;
            if (funnelRoll(n, cp, m, cx, cz, nx, nz, thrust, span, -1.0)) return;
            funnelRoll(n, cp, m, cx, cz, lx, lz, thrust, span, -1.0);
        }

        private boolean funnelRoll(Node n, Checkpoint cp, int m, double cx, double cz, double tx, double tz, double thrust,
                                   double reach, double side) {
            RouteProbe p = n.probe;
            RouteAction action = p.sprinting ? funnelSprint : funnelWalk;
            double dx = tx - cx;
            double dz = tz - cz;
            double len = Math.sqrt(dx * dx + dz * dz);
            double want = len / thrust;
            double base = len < 1.0e-9 ? p.yaw : Angles.deg(StrictMath.atan2(-dx, dz));
            float[] yaws = new float[m + 2];
            int turnAt = -1;
            double first = base;
            int steer = m - 1;
            if (want < reach && steer >= 2) {
                double w1 = 0.0;
                int k = 0;
                while (k < steer - 1 && w1 < reach * 0.5) {
                    k++;
                    w1 += funnelWeight[steer - k + 1];
                }
                double w2 = reach - w1;
                double l = Math.max(want, Math.abs(w1 - w2));
                double c1 = l < 1.0e-9 ? 1.0 : clamp((w1 * w1 + l * l - w2 * w2) / (2.0 * w1 * l), -1.0, 1.0);
                double c2 = l < 1.0e-9 ? -1.0 : clamp((w2 * w2 + l * l - w1 * w1) / (2.0 * w2 * l), -1.0, 1.0);
                double phi1 = Angles.deg(StrictMath.acos(c1));
                double phi2 = Angles.deg(StrictMath.acos(c2));
                first = base + side * phi1;
                turnAt = k;
                yaws[k] = (float) wrapDegrees(-side * (phi1 + phi2));
            } else if (side < 0.0) {
                return false;
            }
            yaws[0] = (float) wrapDegrees(first - p.yaw);
            sim.restoreCheckpoint(cp);
            funnelRolls.increment();
            double floor = region.min.y - 1.5;
            int done = 0;
            boolean hit = false;
            for (int t = 0; t < m + 2 && depth + t < config.maxTicks; t++) {
                step(action.keys(), yaws[t], startRow + depth + t);
                done++;
                FastPlayer q = fast.player();
                if (q.onGround) {
                    RouteProbe at = RouteProbe.read(sim);
                    if (goal.reached(at)) {
                        double turnCost = n.turnCost + (Math.abs(yaws[0]) + (turnAt >= 0 ? Math.abs(yaws[turnAt]) : 0.0))
                                * config.turnCostPerDegree;
                        out.goal(Proposal.goal(action, yaws[0], Arrays.copyOf(yaws, t + 1), turnCost, at, t + 1, 0));
                        funnelHits.increment();
                        hit = true;
                    }
                    break;
                }
                if (q.posY < floor) break;
            }
            funnelTicks.add(done);
            return hit;
        }

        private void single(Node n, Checkpoint cp) {
            int row = startRow + depth;
            boolean armed = true;
            if (prune) {
                FastPlayer from = ((FastSimulator.State) cp).player;
                armed = from.onGround && from.jumpTicks <= 1;
            }
            for (int i = 0; i < singleMasks.length; i++) {
                RouteAction a = actions.get(i);
                float delta = a.facesGoal() ? faceGoal(n) : a.turn();
                if (a.facesGoal() && Math.abs(delta) < 0.5f) continue;
                boolean plain = !a.facesGoal() && a.turn() == 0f;
                if (coarse && !plain) continue;
                if (wanted != 0L && (plain || singleStill[i] >= 0 || !refines(i, wanted, delta))) continue;
                int same = prune ? singleSame(i, delta) : -1;
                if (same >= 0) {
                    if (CHECK_TWINS) {
                        checkSingle(cp, a, i, same, delta, row);
                    }
                    out.count += singleCounted[same];
                    singleCounted[i] = singleCounted[same];
                    singleIdle[i] = singleIdle[same];
                    continue;
                }
                int before = out.count;
                sim.restoreCheckpoint(cp);
                step(a.keys(), singleMasks[i], delta, row);
                if (prune) {
                    singleIdle[i] = !armed && (fast.player().medium & WET) == 0;
                    if (CHECK_TWINS) singleSeen[i] = fast.player().copy();
                }
                offerSingle(n, a, delta, n.turnCost + Math.abs(delta) * config.turnCostPerDegree);
                singleCounted[i] = out.count - before;
            }
        }

        private int singleSame(int i, float delta) {
            int same = singleStill[i];
            int twin = singleTwin[i];
            if (same < 0 && twin >= 0 && singleIdle[twin] && (wanted == 0L || refines(twin, wanted, delta))) {
                return twin;
            }
            return same;
        }

        private void checkSingle(Checkpoint cp, RouteAction a, int i, int same, float delta, int row) {
            sim.restoreCheckpoint(cp);
            step(a.keys(), singleMasks[i], delta, row);
            TWIN_CHECKS.incrementAndGet();
            if (!sameChild(singleSeen[same], fast.player(), singleStill[i] < 0)) {
                TWIN_MISMATCHES.incrementAndGet();
            }
            singleSeen[i] = singleSeen[same];
        }

        private void offerSingle(Node n, RouteAction a, float delta, double turnCost) {
            if (misses()) {
                offerCurrent(a, delta, turnCost, 1);
            } else {
                offer(n, a, delta, null, turnCost, RouteProbe.read(sim), 1, 0);
            }
        }

        private boolean misses() {
            if (lean) return !mayReach(fast.player());
            if (!screened) return false;
            FastPlayer q = fast.player();
            return !goal.mayReach(q.posX, q.posY, q.posZ, q.collidedHorizontally, fast.getCurrentTickMedium());
        }

        private boolean mayReach(FastPlayer q) {
            if (!q.onGround) return false;
            AABB box = region;
            return q.posX >= box.min.x - REACH_SLACK && q.posX <= box.max.x + REACH_SLACK
                    && q.posZ >= box.min.z - REACH_SLACK && q.posZ <= box.max.z + REACH_SLACK;
        }

        private boolean accepts(double turnCost, int hold) {
            FastPlayer q = fast.player();
            cellAt(q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ, (q.onGround ? 1 : 0) | (q.sprinting ? 2 : 0)
                    | (q.sneaking ? 4 : 0) | (fast.getCurrentTickMedium().ordinal() << 3));
            if (visited.contains(kx, ky, kz, kvx, kvy, kvz, kflags, khash)) return false;
            if (!cheapest(hold, turnCost)) {
                out.skip();
                return false;
            }
            return true;
        }

        private void keepDetour(RouteAction action, float delta, float[] yaws, double turnCost, int hold, int climbAfter) {
            if (!bare || !DETOURS) {
                keep(action, delta, yaws, turnCost, RouteProbe.read(sim), hold, climbAfter);
                return;
            }
            keepBare(action, delta, turnCost, hold, new Detour(expanding.checkpoint, yaws, climbAfter));
        }

        private void offerCurrent(RouteAction action, float delta, double turnCost, int hold) {
            if (fast.player().posY < floorY || !accepts(turnCost, hold)) return;
            if (!bare || hold > lazyHold) {
                keep(action, delta, null, turnCost, RouteProbe.read(sim), hold, 0);
                return;
            }
            keepBare(action, delta, turnCost, hold, null);
        }

        private void keepBare(RouteAction action, float delta, double turnCost, int hold, Detour detour) {
            FastPlayer q = fast.player();
            Medium medium = fast.getCurrentTickMedium();
            double score = estimate(q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ, q.onGround, medium, null) + turnCost;
            if (score == Double.POSITIVE_INFINITY) {
                out.skip();
                return;
            }
            int index = out.count++;
            Cands into = blockFor(hold);
            into.add(kx, ky, kz, kvx, kvy, kvz, kflags, khash, turnCost, score,
                    spreadKey(q.posX, q.posY, q.posZ, q.motionX, q.motionZ, medium.ordinal(), q.collidedHorizontally, q.onGround),
                    ordinal * 4096L + index, expanding, action, delta, hold, medium.ordinal(), null,
                    phased ? (int) phaseKey(q.posY, q.motionY, medium.ordinal(), q.onGround) : 0);
            if (detour != null) into.detour(detour);
        }

        private RouteProbe heldProbe;
        private int heldGoal;
        private boolean heldDead;
        private boolean heldIdle;
        private int heldRan;

        private void holds(Node n, Checkpoint cp) {
            if (!risingHolds) {
                holdsEach(n, cp);
                return;
            }
            for (int i = 0; i < holdMasks.length; i++) {
                RouteAction a = holds.get(i);
                float delta = a.facesGoal() ? faceGoal(n) : a.turn();
                int same = prune ? holdStill[i] : -1;
                if (prune && same < 0 && holdTwin[i] >= 0 && holdIdle[holdTwin[i]]) {
                    same = holdTwin[i];
                }
                if (same >= 0) {
                    if (CHECK_TWINS) {
                        checkHold(cp, a, i, same, delta);
                    }
                    out.count += holdCounted[same];
                    holdCounted[i] = holdCounted[same];
                    holdIdle[i] = holdIdle[same];
                    holdRan[i] = holdRan[same];
                    continue;
                }
                int before = out.count;
                if (CHECK_TWINS) holdSeen[i] = new FastPlayer[maxHold + 1];
                sim.restoreCheckpoint(cp);
                hold(n, a, i, delta, n.turnCost + Math.abs(delta) * config.turnCostPerDegree);
                holdCounted[i] = out.count - before;
                holdIdle[i] = heldIdle;
                holdRan[i] = heldRan;
            }
            heldProbe = null;
        }

        private void checkHold(Checkpoint cp, RouteAction a, int i, int same, float delta) {
            sim.restoreCheckpoint(cp);
            for (int t = 0; t < holdRan[same]; t++) {
                step(a.keys(), holdMasks[i], t == 0 ? delta : 0f, startRow + depth + t);
                TWIN_CHECKS.incrementAndGet();
                if (!sameChild(holdSeen[same][t], fast.player(), holdStill[i] < 0)) {
                    TWIN_MISMATCHES.incrementAndGet();
                }
            }
            holdSeen[i] = holdSeen[same];
        }

        private void hold(Node n, RouteAction a, int i, float delta, double turnCost) {
            heldProbe = null;
            heldGoal = 0;
            heldDead = false;
            heldIdle = true;
            heldRan = 0;
            int done = 0;
            for (int count : config.holdTicks) {
                if (depth + count > config.maxTicks) {
                    continue;
                }
                if (heldDead) {
                    if (heldGoal > 0) {
                        out.goal(Proposal.goal(a, delta, null, turnCost, heldProbe, heldGoal, 0));
                    }
                    continue;
                }
                for (int t = done; t < count && !heldDead; t++) {
                    boolean grounded = prune && fast.player().onGround;
                    step(a.keys(), holdMasks[i], t == 0 ? delta : 0f, startRow + depth + t);
                    if (prune && (grounded || (fast.player().medium & WET) != 0)) {
                        heldIdle = false;
                    }
                    if (CHECK_TWINS && prune) {
                        holdSeen[i][heldRan] = fast.player().copy();
                    }
                    heldRan++;
                    if (!misses()) {
                        probeHold(a, delta, turnCost, t);
                    } else {
                        heldProbe = null;
                        if (fast.player().posY < floorY) {
                            heldDead = true;
                        }
                    }
                }
                done = count;
                if (heldDead) {
                    continue;
                }
                if (heldProbe == null) {
                    offerCurrent(a, delta, turnCost, count);
                } else {
                    place(a, delta, null, turnCost, heldProbe, count, 0);
                }
            }
        }

        private void probeHold(RouteAction a, float delta, double turnCost, int t) {
            RouteProbe p = RouteProbe.read(sim);
            heldProbe = p;
            if (goal.reached(p)) {
                heldGoal = t + 1;
                out.goal(Proposal.goal(a, delta, null, turnCost, p, heldGoal, 0));
                heldDead = true;
            } else if (p.position.y < floorY) {
                heldDead = true;
            }
        }

        private void holdsEach(Node n, Checkpoint cp) {
            for (RouteAction a : holds) {
                float delta = a.facesGoal() ? faceGoal(n) : a.turn();
                double turnCost = n.turnCost + Math.abs(delta) * config.turnCostPerDegree;
                for (int count : config.holdTicks) {
                    if (depth + count > config.maxTicks) continue;
                    sim.restoreCheckpoint(cp);
                    RouteProbe p = null;
                    boolean dead = false;
                    for (int t = 0; t < count; t++) {
                        step(a.keys(), t == 0 ? delta : 0f, startRow + depth + t);
                        if (lean && t < count - 1 && !fast.player().onGround) {
                            if (fast.player().posY < floorY) {
                                dead = true;
                                break;
                            }
                            continue;
                        }
                        p = RouteProbe.read(sim);
                        if (goal.reached(p)) {
                            out.goal(Proposal.goal(a, delta, null, turnCost, p, t + 1, 0));
                            dead = true;
                            break;
                        }
                        if (p.position.y < floorY) {
                            dead = true;
                            break;
                        }
                    }
                    if (!dead) offer(n, a, delta, null, turnCost, p, count, 0);
                }
            }
        }

        private void random(Node n, Checkpoint cp) {
            if (config.randomContinuations <= 0 || config.randomHoldMax <= 0) return;
            Random rnd = new Random(config.randomSeed ^ (n.seq * 0x9E3779B97F4A7C15L));
            for (int k = 0; k < config.randomContinuations; k++) {
                Set<Key> keys = randomCombos.get(rnd.nextInt(randomCombos.size()));
                int count = 1 + rnd.nextInt(config.randomHoldMax);
                double rate = (rnd.nextDouble() * 2.0 - 1.0) * config.randomTurnRate;
                float[] yaws = new float[count];
                double turnCost = n.turnCost;
                for (int t = 0; t < count; t++) {
                    double v = rate + (rnd.nextDouble() * 2.0 - 1.0) * config.randomYawStep;
                    yaws[t] = Math.round(v * 10.0) / 10.0f;
                    turnCost += Math.abs(yaws[t]) * config.turnCostPerDegree;
                }
                if (depth + count > config.maxTicks) continue;
                RouteAction action = new RouteAction(keys, yaws[0]);
                sim.restoreCheckpoint(cp);
                RouteProbe p = null;
                boolean dead = false;
                for (int t = 0; t < count; t++) {
                    step(keys, yaws[t], startRow + depth + t);
                    p = RouteProbe.read(sim);
                    if (goal.reached(p)) {
                        out.goal(Proposal.goal(action, yaws[0], Arrays.copyOf(yaws, t + 1), turnCost, p, t + 1, 0));
                        dead = true;
                        break;
                    }
                    if (p.position.y < floorY) {
                        dead = true;
                        break;
                    }
                }
                if (!dead) offer(n, action, yaws[0], yaws, turnCost, p, count, 0);
            }
        }

        private void ladderApproach(Node n, Checkpoint cp) {
            if (config.ladderApproachTicks <= 0 || config.field == null || !config.allowSneak) return;
            if (n.probe.wallCollision) return;
            int[] wall = config.field.climbWall(n.probe.position);
            if (wall == null) return;
            for (double heading : approachHeadings(wall, n.probe.velocity)) {
                for (int side = -1; side <= 1; side++) {
                    Set<Key> creep = side == 0 ? CREEP : side > 0 ? CREEP_LEFT : CREEP_RIGHT;
                    float delta = (float) wrapDegrees(heading + 45.0 * side - n.probe.yaw);
                    creepAndClimb(n, cp, creep, delta);
                }
            }
        }

        private void ladderEntry(Node n, Checkpoint cp) {
            if (config.ladderEntryTicks <= 0 || config.field == null || n.probe.medium == Medium.LADDER) return;
            if (config.field.climbWall(n.probe.position) != null) return;
            for (double[] area : config.field.climbTargets(n.probe.position, config.ladderEntryReach)) {
                for (int hold : config.ladderEntryHolds) {
                    enterLadder(n, cp, RUN, area, hold);
                    if (n.probe.onGround) enterLadder(n, cp, LEAP, area, hold);
                }
            }
        }

        private void enterLadder(Node n, Checkpoint cp, Set<Key> keys, double[] area, int hold) {
            sim.restoreCheckpoint(cp);
            float[] yaws = new float[config.ladderEntryTicks + hold];
            double turnCost = n.turnCost;
            RouteProbe p = n.probe;
            double px = p.position.x;
            double pz = p.position.z;
            float yaw = p.yaw;
            int keyMask = mask(keys);
            for (int t = 0; t < yaws.length && depth + t < config.maxTicks; t++) {
                if (t < hold) {
                    yaws[t] = 0f;
                } else {
                    double dx = aimInside(px, area[0], area[1]) - px;
                    double dz = aimInside(pz, area[2], area[3]) - pz;
                    double want = Angles.deg(StrictMath.atan2(-dx, dz));
                    yaws[t] = (float) wrapDegrees(want - yaw);
                }
                turnCost += Math.abs(yaws[t]) * config.turnCostPerDegree;
                step(keys, keyMask, yaws[t], startRow + depth + t);
                if (misses()) {
                    FastPlayer q = fast.player();
                    if (q.posY < floorY) return;
                    if (fast.getCurrentTickMedium() != Medium.LADDER && config.field.climbWall(q.posX, q.posY, q.posZ) == null) {
                        px = q.posX;
                        pz = q.posZ;
                        yaw = q.yaw;
                        continue;
                    }
                    if (accepts(turnCost, t + 1)) {
                        keepDetour(new RouteAction(keys, yaws[0]), yaws[0], Arrays.copyOf(yaws, t + 1), turnCost, t + 1, 0);
                    }
                    return;
                }
                p = RouteProbe.read(sim);
                px = p.position.x;
                pz = p.position.z;
                yaw = p.yaw;
                if (goal.reached(p)) {
                    out.goal(Proposal.goal(new RouteAction(keys, yaws[0]), yaws[0], Arrays.copyOf(yaws, t + 1), turnCost,
                            p, t + 1, 0));
                    return;
                }
                if (p.position.y < floorY) return;
                if (p.medium == Medium.LADDER || config.field.climbWall(p.position) != null) {
                    offer(n, new RouteAction(keys, yaws[0]), yaws[0], Arrays.copyOf(yaws, t + 1), turnCost, p, t + 1, 0);
                    return;
                }
            }
        }

        private int crept;

        private void creepAndClimb(Node n, Checkpoint cp, Set<Key> creep, float delta) {
            sim.restoreCheckpoint(cp);
            RouteProbe p = creepToWall(creep, mask(creep), delta);
            if (p == null) {
                return;
            }
            climbFrom(n, new RouteAction(creep, delta), delta, n.turnCost + Math.abs(delta) * config.turnCostPerDegree, p, crept);
        }

        private RouteProbe creepToWall(Set<Key> creep, int keyMask, float delta) {
            int count = 0;
            while (count < config.ladderApproachTicks && depth + count < config.maxTicks) {
                step(creep, keyMask, count == 0 ? delta : 0f, startRow + depth + count);
                count++;
                if (fast != null && !fast.player().collidedHorizontally) {
                    if (fast.getCurrentTickMedium() != Medium.LADDER) {
                        return null;
                    }
                    continue;
                }
                RouteProbe p = RouteProbe.read(sim);
                if (p.medium != Medium.LADDER) {
                    return null;
                }
                if (p.wallCollision) {
                    crept = count;
                    return p;
                }
            }
            return null;
        }

        private void climbFrom(Node n, RouteAction action, float delta, double turnCost, RouteProbe p, int count) {
            Checkpoint atWall = sim.saveCheckpoint();
            Set<Key> climb = CLIMB;
            int climbMask = mask(climb);
            for (int extra : config.ladderClimbTicks) {
                if (depth + count + extra > config.maxTicks) continue;
                sim.restoreCheckpoint(atWall);
                RouteProbe q = p;
                for (int t = 0; t < extra; t++) {
                    step(climb, climbMask, 0f, startRow + depth + count + t);
                    if (t == extra - 1 && !misses()) q = RouteProbe.read(sim);
                }
                if (extra > 0 && misses()) {
                    if (fast.player().posY >= floorY && accepts(turnCost, count + extra)) {
                        keepDetour(action, delta, null, turnCost, count + extra, extra);
                    }
                    continue;
                }
                if (goal.reached(q)) {
                    out.goal(Proposal.goal(action, delta, null, turnCost, q, count + extra, extra));
                    continue;
                }
                offer(n, action, delta, null, turnCost, q, count + extra, extra);
            }
        }

        private Node expanding;
        @SuppressWarnings("unchecked")
        private Set<Key>[] trailKeys = new Set[64];
        private float[] trailYaws = new float[64];
        private int trailCount;
        private final List<Set<Key>> trailKeyView = new java.util.AbstractList<Set<Key>>() {
            @Override
            public Set<Key> get(int i) {
                return trailKeys[i];
            }

            @Override
            public int size() {
                return trailCount;
            }
        };
        private final List<Float> trailYawView = new java.util.AbstractList<Float>() {
            @Override
            public Float get(int i) {
                return trailYaws[i];
            }

            @Override
            public int size() {
                return trailCount;
            }
        };

        private void step(Set<Key> keys, float yawDelta, int row) {
            step(keys, fast != null ? mask(keys) : 0, yawDelta, row);
        }

        private void step(Set<Key> keys, int keyMask, float yawDelta, int row) {
            if (fast == null) {
                stepPlain(keys, yawDelta, row);
                return;
            }
            List<BlockPatch> rowPatches = patchesAt(row);
            if (rowPatches != patched || !SAME_PATCHES) {
                sim.setBlockPatches(rowPatches);
                patched = rowPatches;
            }
            fast.applyKeys(keyMask, yawDelta, scratch.getSpeedAmplifier(), scratch.getJumpBoostAmplifier(),
                    scratch.getSlownessAmplifier());
            if (config.nearMisses <= 0 || expanding == null) {
                fast.tick();
                ticks++;
                return;
            }
            int done = Math.max(0, row - startRow - depth);
            if (trailCount > done) trailCount = done;
            if (trailCount == trailKeys.length) {
                growTrail();
            }
            trailKeys[trailCount] = keys;
            trailYaws[trailCount++] = yawDelta;
            FastPlayer q = fast.player();
            double x0 = q.posX;
            double y0 = q.posY;
            double z0 = q.posZ;
            fast.tick();
            ticks++;
            if (y0 >= region.min.y && q.posY < region.min.y + 1.0e-7 && q.motionY <= 0.0) {
                nearMiss(region, x0, y0, z0, q.posX, q.posY, q.posZ, row);
            }
        }

        private void growTrail() {
            trailKeys = Arrays.copyOf(trailKeys, trailCount * 2);
            trailYaws = Arrays.copyOf(trailYaws, trailCount * 2);
        }

        private void stepPlain(Set<Key> keys, float yawDelta, int row) {
            List<BlockPatch> rowPatches = patchesAt(row);
            sim.setBlockPatches(rowPatches);
            patched = rowPatches;
            for (Key k : Key.ALL) {
                scratch.setKeyActive(k, keys.contains(k));
            }
            scratch.setYaw(yawDelta == 0f ? null : Float.valueOf(yawDelta));
            sim.applyInput(scratch);
            if (config.nearMisses <= 0 || expanding == null) {
                sim.tick();
                ticks++;
                return;
            }
            int done = Math.max(0, row - startRow - depth);
            if (trailCount > done) {
                trailCount = done;
            }
            if (trailCount == trailKeys.length) {
                growTrail();
            }
            trailKeys[trailCount] = keys;
            trailYaws[trailCount++] = yawDelta;
            Vec3dCore from = sim.getCurrentPosition();
            sim.tick();
            ticks++;
            if (from.y < region.min.y) {
                return;
            }
            Vec3dCore to = sim.getCurrentPosition();
            if (to.y < region.min.y + 1.0e-7 && sim.getCurrentVelocity().y <= 0.0) {
                nearMiss(region, from.x, from.y, from.z, to.x, to.y, to.z, row);
            }
        }

        private final Map<List<BlockPatch>, StandPatch> standPatches = new java.util.IdentityHashMap<List<BlockPatch>, StandPatch>();

        private StandPatch standPatch(AABB box) {
            if (fast == null || !(fast.model() instanceof Movement189)) return null;
            StandPatch known = standPatches.get(patched);
            if (known == null && !standPatches.containsKey(patched)) {
                known = !goal.needsGround() || box.max.y - box.min.y > 1.0e-6 ? null
                        : StandPatch.of(((Movement189) fast.model()).world(), null, box.min.x, box.max.x, box.min.z, box.max.z, box.min.y);
                standPatches.put(patched, known);
            }
            return known;
        }

        private void nearMiss(AABB box, double x0, double y0, double z0, double x1, double y1, double z1, int row) {
            boolean fell = y1 < box.min.y - 1.0e-7;
            double gx = gap(fell ? x0 : x1, box.min.x, box.max.x);
            double gz = gap(fell ? z0 : z1, box.min.z, box.max.z);
            double d = Math.sqrt(gx * gx + gz * gz);
            if (d > config.nearMissRadius) return;
            if (StandPatch.ON) {
                StandPatch place = standPatch(box);
                if (place != null) d = place.distance(fell ? x0 : x1, fell ? y0 : box.min.y, fell ? z0 : z1);
            }
            if (d > 0.0 && d <= config.nearMissRadius) {
                int ticks = row - startRow + 1;
                if (!nearMissWanted(ticks, d)) return;
                if (out.misses == null) out.misses = new ArrayList<PendingMiss>(2);
                out.misses.add(new PendingMiss(ticks, d, new ArrayList<Set<Key>>(trailKeyView), new ArrayList<Float>(trailYawView)));
            }
        }

        private int mask(Set<Key> keys) {
            int m = 0;
            if (keys.contains(Key.W)) m |= FastMovement.W;
            if (keys.contains(Key.S)) m |= FastMovement.S;
            if (keys.contains(Key.A)) m |= FastMovement.A;
            if (keys.contains(Key.D)) m |= FastMovement.D;
            if (keys.contains(Key.JUMP)) m |= FastMovement.JUMP;
            if (keys.contains(Key.SNEAK)) m |= FastMovement.SNEAK;
            if (keys.contains(Key.SPRINT)) m |= FastMovement.SPRINT;
            return m;
        }

        private void offer(Node n, RouteAction action, float delta, float[] yaws, double turnCost, RouteProbe p,
                           int hold, int climbAfter) {
            if (goal.reached(p)) {
                out.goal(Proposal.goal(action, delta, yaws, turnCost, p, hold, climbAfter));
                return;
            }
            if (p.position.y < floorY) return;
            place(action, delta, yaws, turnCost, p, hold, climbAfter);
        }

        private void place(RouteAction action, float delta, float[] yaws, double turnCost, RouteProbe p, int hold,
                           int climbAfter) {
            cellAt(p.position.x, p.position.y, p.position.z, p.velocity.x, p.velocity.y, p.velocity.z,
                    (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.sneaking ? 4 : 0) | (p.medium.ordinal() << 3));
            if (visited.contains(kx, ky, kz, kvx, kvy, kvz, kflags, khash)) return;
            if (!cheapest(hold, turnCost)) {
                out.skip();
                return;
            }
            keep(action, delta, yaws, turnCost, p, hold, climbAfter);
        }

        private void keep(RouteAction action, float delta, float[] yaws, double turnCost, RouteProbe p, int hold,
                          int climbAfter) {
            if (config.landingAudit && expanding != null && (p.onGround || p.medium != Medium.NONE)) auditLanding(expanding.probe, p);
            double score = estimate(p) + turnCost + (config.revisitCost == 0.0 ? 0.0 : config.revisitCost * visits(p));
            if (score == Double.POSITIVE_INFINITY) {
                out.skip();
                return;
            }
            boolean lazy = LAZY_STATES && fast != null && yaws == null && climbAfter == 0 && hold <= lazyHold;
            long spread = spreadKey(p);
            int index = out.count++;
            Proposal heavy = null;
            if (!(lazy && lazyProbes)) {
                heavy = new Proposal(action, delta, yaws, turnCost, p, lazy ? null : sim.saveCheckpoint(), hold, climbAfter,
                        false, new Cell(kx, ky, kz, kvx, kvy, kvz, kflags), score, spread);
                heavy.lazy = lazy;
            }
            blockFor(hold).add(kx, ky, kz, kvx, kvy, kvz, kflags, khash, turnCost, score, spread, ordinal * 4096L + index,
                    expanding, action, delta, hold,
                    p.medium.ordinal(), heavy, phased ? (int) phaseKey(p) : 0);
        }
    }

    private List<Double> approachHeadings(int[] wall, Vec3dCore velocity) {
        List<Double> out = new ArrayList<Double>();
        out.add(Angles.deg(StrictMath.atan2(-wall[0], wall[1])));
        double toward = velocity.x * wall[0] + velocity.z * wall[1];
        double ax = velocity.x - toward * wall[0];
        double az = velocity.z - toward * wall[1];
        double along = StrictMath.sqrt(ax * ax + az * az);
        if (along < 1.0e-4) return out;
        ax /= along;
        az /= along;
        for (double k : config.ladderCounterDrift) {
            out.add(Angles.deg(StrictMath.atan2(-(wall[0] - k * ax), wall[1] - k * az)));
        }
        return out;
    }

    private static double aimInside(double v, double lo, double hi) {
        double margin = Math.min(RouteProbe.HALF_WIDTH, (hi - lo) * 0.5);
        return clamp(v, lo + margin, hi - margin);
    }

    private int visits(RouteProbe p) {
        Integer seen = areaVisits.get(spreadKey(p));
        return seen == null ? 0 : seen;
    }

    private long noveltyKey(RouteProbe p) {
        long x = (long) Math.floor(p.position.x / config.noveltyCell) & 0x1FFFFF;
        long z = (long) Math.floor(p.position.z / config.noveltyCell) & 0x1FFFFF;
        long y = (long) Math.floor(p.position.y / config.noveltyCell) & 0xFFFFL;
        long medium = p.medium.ordinal() & 0xFL;
        return mix((x << 43) | (z << 22) | (y << 6) | (medium << 2) | (p.wallCollision ? 2L : 0L) | (p.onGround ? 1L : 0L));
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    private long spreadKey(RouteProbe p) {
        return spreadKey(p.position.x, p.position.y, p.position.z, p.velocity.x, p.velocity.z, p.medium.ordinal(),
                p.wallCollision, p.onGround);
    }

    private long spreadKey(double px, double py, double pz, double pvx, double pvz, int inMedium, boolean wall, boolean onGround) {
        long x = (long) Math.floor(px / config.spreadCell) & 0x1FFFFF;
        long z = (long) Math.floor(pz / config.spreadCell) & 0x1FFFFF;
        long y = (long) Math.floor(py / config.spreadCell) & 0xFFFFL;
        long medium = inMedium & 0xFL;
        long key = mix((x << 43) | (z << 22) | (y << 6) | (medium << 2) | (wall ? 2L : 0L) | (onGround ? 1L : 0L));
        if (config.spreadVelocity <= 0.0) return key;
        long vx = (long) Math.floor(pvx / config.spreadVelocity) & 0xFFFFL;
        long vz = (long) Math.floor(pvz / config.spreadVelocity) & 0xFFFFL;
        return mix(key ^ (vx << 16) ^ vz);
    }

    private float faceGoalDelta(RouteProbe p) {
        AABB r = region;
        double dx = clamp(p.position.x, r.min.x, r.max.x) - p.position.x;
        double dz = clamp(p.position.z, r.min.z, r.max.z) - p.position.z;
        long way = config.field != null && config.useField ? config.field.way(p.position.x, p.position.y, p.position.z, p.onGround) : DistanceField.NO_WAY;
        if (way != DistanceField.NO_WAY) {
            dx = config.field.wayX(way) - p.position.x;
            dz = config.field.wayZ(way) - p.position.z;
        }
        if (dx * dx + dz * dz < 1.0e-8) return 0f;
        double want = Angles.deg(StrictMath.atan2(-dx, dz));
        return (float) wrapDegrees(want - p.yaw);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    static double wrapDegrees(double d) {
        double w = d % 360.0;
        if (w >= 180.0) w -= 360.0;
        if (w < -180.0) w += 360.0;
        return w;
    }

    double estimate(RouteProbe p) {
        return estimate(p.position.x, p.position.y, p.position.z, p.velocity.x, p.velocity.y, p.velocity.z, p.onGround,
                p.medium, p);
    }

    private double estimate(double px, double py, double pz, double vx, double vy, double vz, boolean onGround, Medium medium,
                            RouteProbe p) {
        double straight = lowerBound(px, py, pz);
        if (config.cost != null) {
            double c = config.cost.ticksToGoal(p);
            if (!Double.isNaN(c) && !Double.isInfinite(c)) return Math.max(c * config.costWeight, straight);
        }
        DistanceField field = config.field;
        if (field == null || !config.useField) return straight;
        double v = field.distance(px, py, pz, onGround);
        if (config.landingValue && !onGround && medium == Medium.NONE && !Double.isNaN(v)) {
            long l0 = System.nanoTime();
            double land = field.landing(px, py, pz, vx, vy, vz,
                    config.landingThrust, config.landingTicks, config.landingTickCost, config.landingSteerCost,
                    config.landingExtraLayers, config.landingGoalArea ? region : null);
            landingNanos.add(System.nanoTime() - l0);
            landingCalls.increment();
            if (Double.isInfinite(land)) {
                landingDead.increment();
                if (config.landingDrop) return Double.POSITIVE_INFINITY;
                land = v + config.landingDeadCost;
            } else if (config.landingLiveCap > 0.0 && land > v + config.landingLiveCap) {
                land = v + config.landingLiveCap;
            }
            if (!Double.isNaN(land)) v = land;
        }
        if (config.takeoffValue && onGround && medium == Medium.NONE && !Double.isNaN(v) && !Double.isInfinite(v)) {
            long l0 = System.nanoTime();
            double off = takeoff(p, field);
            takeoffNanos.add(System.nanoTime() - l0);
            takeoffCalls.increment();
            if (Double.isInfinite(off)) {
                takeoffDead.increment();
                v = v + config.landingDeadCost;
            } else if (!Double.isNaN(off)) {
                v = off + config.takeoffTie * v;
            }
        }
        if (Double.isNaN(v)) return straight + field.maxFinite();
        if (Double.isInfinite(v)) return straight + field.maxFinite() + config.unreachableCost;
        double score = Math.max(v, straight);
        if (config.momentumWeight > 0.0) {
            long way = field.way(px, py, pz, onGround);
            if (way != DistanceField.NO_WAY) {
                double dx = field.wayX(way) - px;
                double dz = field.wayZ(way) - pz;
                double len = Math.sqrt(dx * dx + dz * dz);
                if (len > 1.0e-6) score -= config.momentumWeight * (vx * dx + vz * dz) / len;
            }
        }
        return score;
    }

    private final java.util.concurrent.atomic.LongAdder takeoffNanos = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder takeoffCalls = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder takeoffDead = new java.util.concurrent.atomic.LongAdder();

    private double takeoff(RouteProbe p, DistanceField field) {
        double ux = p.velocity.x;
        double uz = p.velocity.z;
        double speed = Math.sqrt(ux * ux + uz * uz);
        double hx;
        double hz;
        if (speed >= config.takeoffMinSpeed) {
            hx = ux / speed;
            hz = uz / speed;
        } else {
            long way = field.way(p.position.x, p.position.y, p.position.z, p.onGround);
            double dx = way == DistanceField.NO_WAY ? 0.0 : field.wayX(way) - p.position.x;
            double dz = way == DistanceField.NO_WAY ? 0.0 : field.wayZ(way) - p.position.z;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1.0e-6) {
                AABB r = region;
                dx = (r.min.x + r.max.x) * 0.5 - p.position.x;
                dz = (r.min.z + r.max.z) * 0.5 - p.position.z;
                len = Math.sqrt(dx * dx + dz * dz);
            }
            if (len < 1.0e-6) {
                dx = 1.0;
                len = 1.0;
            }
            hx = dx / len;
            hz = dz / len;
        }
        return field.takeoff(p.position.x, p.position.y, p.position.z, ux, uz, hx, hz, config.takeoffTicks, config.takeoffSlack,
                config.landingThrust, config.landingTicks, config.landingTickCost, config.takeoffSteerCost,
                config.landingExtraLayers, config.landingGoalArea ? region : null);
    }

    private void auditLanding(RouteProbe from, RouteProbe to) {
        DistanceField field = config.field;
        if (field == null || from.onGround || from.medium != Medium.NONE) return;
        double before = field.distance(from);
        if (Double.isNaN(before)) return;
        double land = field.landing(from.position.x, from.position.y, from.position.z, from.velocity.x, from.velocity.y,
                from.velocity.z, config.landingThrust, config.landingTicks, config.landingTickCost, config.landingSteerCost,
                config.landingExtraLayers);
        landingAudited.increment();
        if (!Double.isInfinite(land)) return;
        double after = field.distance(to);
        if (!Double.isNaN(after) && !Double.isInfinite(after)) landingWrong.increment();
    }

    double lowerBound(RouteProbe p) {
        return lowerBound(p.position.x, p.position.y, p.position.z);
    }

    private double lowerBound(double px, double py, double pz) {
        AABB r = region;
        double gx = gap(px, r.min.x, r.max.x);
        double gz = gap(pz, r.min.z, r.max.z);
        double horizontal = Math.sqrt(gx * gx + gz * gz);
        double up = Math.max(0.0, r.min.y - py);
        return horizontal / config.topHorizontalSpeed + up / config.topClimbSpeed;
    }

    private static double gap(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    private Cell cellOf(RouteProbe p) {
        Vec3dCore pos = p.position;
        Vec3dCore vel = p.velocity;
        int flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.sneaking ? 4 : 0) | (p.medium.ordinal() << 3);
        return new Cell(
                (int) cellIndex(pos.x, config.cellSize, cellScale),
                (int) cellIndex(pos.y, config.cellSize, cellScale),
                (int) cellIndex(pos.z, config.cellSize, cellScale),
                (int) cellIndex(vel.x, config.horizontalVelocityCell, horizontalScale),
                (int) cellIndex(vel.y, config.verticalVelocityCell, verticalScale),
                (int) cellIndex(vel.z, config.horizontalVelocityCell, horizontalScale),
                flags);
    }

    private static double cellIndex(double v, double size, double scale) {
        return scale != 0.0 ? Math.floor(v * scale) : Math.floor(v / size);
    }

    private static double exactScale(double size) {
        long bits = Double.doubleToLongBits(size);
        int exponent = (int) (bits >>> 52);
        if (!EXACT_SCALE || bits <= 0L || (bits & 0x000FFFFFFFFFFFFFL) != 0L || exponent < 523 || exponent > 1523) return 0.0;
        return 1.0 / size;
    }

    public static final class ReferenceSample {
        public final int depth;
        public final RouteProbe reference;
        public final double score;
        public final int rank;
        public final int candidates;
        public final int kept;
        public final double greedyCutoff;
        public final double nearestKept;

        ReferenceSample(int depth, RouteProbe reference, double score, int rank, int candidates, int kept,
                        double greedyCutoff, double nearestKept) {
            this.depth = depth;
            this.reference = reference;
            this.score = score;
            this.rank = rank;
            this.candidates = candidates;
            this.kept = kept;
            this.greedyCutoff = greedyCutoff;
            this.nearestKept = nearestKept;
        }
    }

    private static final class Step {
        final Step parent;
        final Set<Key> keys;
        final float yaw;
        final int depth;

        Step(Step parent, Set<Key> keys, float yaw, int depth) {
            this.parent = parent;
            this.keys = keys;
            this.yaw = yaw;
            this.depth = depth;
        }
    }

    private static final class Entry {
        final Step step;
        Checkpoint checkpoint;
        final RouteProbe probe;
        final double score;
        boolean dead;

        Entry(Step step, Checkpoint checkpoint, RouteProbe probe, double score) {
            this.step = step;
            this.checkpoint = checkpoint;
            this.probe = probe;
            this.score = score;
        }
    }

    private static final class Rec {
        final Step step;
        final Cell cell;
        final Checkpoint checkpoint;
        final RouteProbe probe;
        final double score;
        final boolean goal;

        Rec(Step step, Cell cell, Checkpoint checkpoint, RouteProbe probe, double score, boolean goal) {
            this.step = step;
            this.cell = cell;
            this.checkpoint = checkpoint;
            this.probe = probe;
            this.score = score;
            this.goal = goal;
        }
    }

    private static final class Expansion {
        List<Proposal> goals;
        List<PendingMiss> misses;
        long ticks;
        private int count;

        void goal(Proposal p) {
            p.index = count++;
            if (goals == null) goals = new ArrayList<Proposal>(2);
            goals.add(p);
        }

        void skip() {
            count++;
        }
    }

    private static final class PendingMiss {
        final int ticks;
        final double distance;
        final List<Set<Key>> keys;
        final List<Float> yaws;

        PendingMiss(int ticks, double distance, List<Set<Key>> keys, List<Float> yaws) {
            this.ticks = ticks;
            this.distance = distance;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private static final int CHUNK_BITS = 10;
    private static final int FEW = 64;
    private static final int CHUNK = 1 << CHUNK_BITS;
    private static final int CHUNK_MASK = CHUNK - 1;

    private static final class Chunk {
        long[] data;
        Node[] parents;
        RouteAction[] actions;
        float[] deltas;
        Proposal[] heavy;
        Detour[] detours;
        int[] phases;

        Chunk(int rows) {
            data = new long[rows * 8];
            parents = new Node[rows];
            actions = new RouteAction[rows];
            deltas = new float[rows];
        }

        void roomier() {
            int rows = Math.min(CHUNK, 4 * parents.length);
            data = Arrays.copyOf(data, rows * 8);
            parents = Arrays.copyOf(parents, rows);
            actions = Arrays.copyOf(actions, rows);
            deltas = Arrays.copyOf(deltas, rows);
            heavy = heavy == null ? null : Arrays.copyOf(heavy, rows);
            detours = detours == null ? null : Arrays.copyOf(detours, rows);
            phases = phases == null ? null : Arrays.copyOf(phases, rows);
        }
    }

    private final class Cands {
        Chunk[] chunks = new Chunk[8];
        private Chunk last;
        int[] order;
        final int[] starts = new int[SHARDS + 1];
        int size;

        void add(int x, int y, int z, int vx, int vy, int vz, int flags, int hash, double cost, double score, long spread,
                 long seq, Node parent, RouteAction action, float delta, int hold, int medium, Proposal h, int phase) {
            int at = size;
            int i = at & CHUNK_MASK;
            if (i == 0) {
                int k = at >>> CHUNK_BITS;
                if (k == chunks.length) chunks = Arrays.copyOf(chunks, k * 2);
                last = k == 0 && RouteBeamRoom.SHARED ? new Chunk(FEW) : takeChunk();
                chunks[k] = last;
            }
            Chunk ch = last;
            if (i == ch.parents.length) ch.roomier();
            int o = i << 3;
            long[] d = ch.data;
            d[o] = ((long) x << 32) | (y & 0xFFFFFFFFL);
            d[o + 1] = ((long) z << 32) | (vx & 0xFFFFFFFFL);
            d[o + 2] = ((long) vy << 32) | (vz & 0xFFFFFFFFL);
            d[o + 3] = ((long) hash << 32) | ((long) (flags & 0xFFFF) << 16) | ((long) (hold & 0xFFF) << 4) | (medium & 15L);
            d[o + 4] = Double.doubleToRawLongBits(cost);
            d[o + 5] = Double.doubleToRawLongBits(score);
            d[o + 6] = spread;
            d[o + 7] = seq;
            ch.parents[i] = parent;
            ch.actions[i] = action;
            ch.deltas[i] = delta;
            if (phased) {
                if (ch.phases == null) ch.phases = new int[ch.parents.length];
                ch.phases[i] = phase;
            }
            if (h != null) {
                if (ch.heavy == null) ch.heavy = new Proposal[ch.parents.length];
                ch.heavy[i] = h;
            }
            size = at + 1;
        }

        void detour(Detour detour) {
            Chunk ch = last;
            if (ch.detours == null) ch.detours = new Detour[ch.parents.length];
            ch.detours[size - 1 & CHUNK_MASK] = detour;
        }

        void byShard() {
            int n = size;
            int[] into = room.ints(n);
            int[] at = new int[SHARDS + 1];
            for (int i = 0; i < n; i++) {
                at[((int) (chunks[i >>> CHUNK_BITS].data[((i & CHUNK_MASK) << 3) + 3] >>> 32) & (SHARDS - 1)) + 1]++;
            }
            for (int s = 0; s < SHARDS; s++) at[s + 1] += at[s];
            System.arraycopy(at, 0, starts, 0, SHARDS + 1);
            for (int i = 0; i < n; i++) {
                into[at[(int) (chunks[i >>> CHUNK_BITS].data[((i & CHUNK_MASK) << 3) + 3] >>> 32) & (SHARDS - 1)]++] = i;
            }
            order = into;
        }

        void unordered() {
            room.back(order);
            order = null;
        }
    }

    private static int spreadBits(int h) {
        return h ^ (h >>> 16);
    }

    private static final class CellShards {
        static final int COUNT = 16;
        final CellSet[] sets = new CellSet[COUNT];

        CellShards() {
            for (int k = 0; k < COUNT; k++) sets[k] = new CellSet();
        }

        boolean contains(Cell c) {
            return sets[c.hash >>> 28].contains(c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
        }

        boolean contains(int x, int y, int z, int vx, int vy, int vz, int flags, int hash) {
            return sets[hash >>> 28].contains(x, y, z, vx, vy, vz, flags, hash);
        }

        void add(Cell c) {
            sets[c.hash >>> 28].add(c);
        }
    }

    private static final class CellSet {
        private int[] data = new int[8 * 256];
        private long[] seen = new long[1 << 6];
        private int size;

        boolean contains(Cell c) {
            return contains(c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
        }

        boolean contains(int x, int y, int z, int vx, int vy, int vz, int flags, int hash) {
            long[] bits = seen;
            int bit = spreadBits(hash | 1) & ((bits.length << 6) - 1);
            if ((bits[bit >>> 6] & (1L << (bit & 63))) == 0L) return false;
            int[] d = data;
            int mask = (d.length >>> 3) - 1;
            int at = spreadBits(hash) & mask;
            while (true) {
                int o = at << 3;
                if (d[o + 7] == 0) return false;
                if (d[o] == x && d[o + 1] == y && d[o + 2] == z && d[o + 3] == vx && d[o + 4] == vy
                        && d[o + 5] == vz && d[o + 6] == flags) {
                    return true;
                }
                at = (at + 1) & mask;
            }
        }

        void add(Cell c) {
            if (contains(c)) return;
            if ((size + 1) * 2 > data.length >>> 3) grow();
            insert(data, c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
            size++;
            if (size * 16 > seen.length << 6) {
                seen = new long[seen.length * 2];
                int[] d = data;
                for (int o = 0; o < d.length; o += 8) {
                    if (d[o + 7] != 0) mark(d[o + 7]);
                }
            } else {
                mark(c.hash | 1);
            }
        }

        private void mark(int odd) {
            int bit = spreadBits(odd) & ((seen.length << 6) - 1);
            seen[bit >>> 6] |= 1L << (bit & 63);
        }

        private static void insert(int[] d, int x, int y, int z, int vx, int vy, int vz, int flags, int hash) {
            int mask = (d.length >>> 3) - 1;
            int at = spreadBits(hash) & mask;
            while (d[(at << 3) + 7] != 0) at = (at + 1) & mask;
            int o = at << 3;
            d[o] = x;
            d[o + 1] = y;
            d[o + 2] = z;
            d[o + 3] = vx;
            d[o + 4] = vy;
            d[o + 5] = vz;
            d[o + 6] = flags;
            d[o + 7] = hash | 1;
        }

        private void grow() {
            int[] old = data;
            int[] next = new int[old.length * 2];
            for (int o = 0; o < old.length; o += 8) {
                if (old[o + 7] == 0) continue;
                Cell c = new Cell(old[o], old[o + 1], old[o + 2], old[o + 3], old[o + 4], old[o + 5], old[o + 6]);
                insert(next, c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
            }
            data = next;
        }
    }

    private static final class Detour {
        final Checkpoint from;
        final float[] yaws;
        final int climbAfter;

        Detour(Checkpoint from, float[] yaws, int climbAfter) {
            this.from = from;
            this.yaws = yaws;
            this.climbAfter = climbAfter;
        }
    }

    private static final class Proposal {
        final RouteAction action;
        final float delta;
        final float[] yaws;
        final double turnCost;
        final RouteProbe probe;
        final Checkpoint checkpoint;
        final int hold;
        final int climbAfter;
        final boolean goal;
        final Cell cell;
        final double score;
        final long spread;
        int index;
        boolean lazy;

        Proposal(RouteAction action, float delta, float[] yaws, double turnCost, RouteProbe probe, Checkpoint checkpoint,
                 int hold, int climbAfter, boolean goal, Cell cell, double score, long spread) {
            this.action = action;
            this.delta = delta;
            this.yaws = yaws;
            this.turnCost = turnCost;
            this.probe = probe;
            this.checkpoint = checkpoint;
            this.hold = hold;
            this.climbAfter = climbAfter;
            this.goal = goal;
            this.cell = cell;
            this.score = score;
            this.spread = spread;
        }

        Node node(Node parent, long ordinal) {
            Node n = new Node(checkpoint, parent, action, delta, turnCost, probe, ordinal * 4096L + index, hold);
            n.medium = probe.medium;
            n.yaws = yaws;
            n.climbAfter = climbAfter;
            n.cell = cell;
            n.score = score;
            n.spread = spread;
            n.ladder = probe.medium == Medium.LADDER;
            n.lazy = lazy;
            return n;
        }

        static Proposal goal(RouteAction action, float delta, float[] yaws, double turnCost, RouteProbe probe,
                             int hold, int climbAfter) {
            return new Proposal(action, delta, yaws, turnCost, probe, null, hold, climbAfter, true, null, 0.0, 0L);
        }
    }

    private static final class Node {
        Checkpoint checkpoint;
        float[] yaws;
        final Node parent;
        final RouteAction action;
        final float yawDelta;
        final double turnCost;
        RouteProbe probe;
        Medium medium;
        final long seq;
        final int hold;
        int climbAfter;
        Cell cell;
        double score;
        long spread;
        boolean ladder;
        boolean chosen;
        boolean lazy;
        Checkpoint from;
        int slot;

        Node(Checkpoint checkpoint, Node parent, RouteAction action, float yawDelta, double turnCost,
             RouteProbe probe, long seq, int hold) {
            this.checkpoint = checkpoint;
            this.parent = parent;
            this.action = action;
            this.yawDelta = yawDelta;
            this.turnCost = turnCost;
            this.probe = probe;
            this.medium = probe == null ? null : probe.medium;
            this.seq = seq;
            this.hold = hold;
        }
    }

    private static final class Cell {
        final int x;
        final int y;
        final int z;
        final int vx;
        final int vy;
        final int vz;
        final int flags;
        final int hash;

        Cell(int x, int y, int z, int vx, int vy, int vz, int flags) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.flags = flags;
            this.hash = hashOf(x, y, z, vx, vy, vz, flags);
        }

        static int hashOf(int x, int y, int z, int vx, int vy, int vz, int flags) {
            long h = x;
            h = h * 0x9E3779B97F4A7C15L + y;
            h = h * 0x9E3779B97F4A7C15L + z;
            h = h * 0x9E3779B97F4A7C15L + vx;
            h = h * 0x9E3779B97F4A7C15L + vy;
            h = h * 0x9E3779B97F4A7C15L + vz;
            h = h * 0x9E3779B97F4A7C15L + flags;
            h ^= h >>> 33;
            h *= 0xFF51AFD7ED558CCDL;
            h ^= h >>> 33;
            return (int) h;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Cell)) return false;
            Cell c = (Cell) o;
            return x == c.x && y == c.y && z == c.z && vx == c.vx && vy == c.vy && vz == c.vz && flags == c.flags;
        }
    }
}
