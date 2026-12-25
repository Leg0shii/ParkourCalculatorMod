package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CertifiedBnb {

    public static final double CERT_EPS = 1.0e-9;

    private static final double INTERVAL_REL = 2.0e-7;
    private static final double INTERVAL_ABS = 1.0e-12;
    private static final double POLISH_VIOL_CAP = 5.0e-2;
    private static final double ROUNDING_MIN_CHANCE = 1.0e-3;
    private static final double FREE_START_SMOOTH = 5.0e-4;
    private static final double MODERN_THR_SQ = 9.0e-6;
    private static final byte FREE = 0;
    private static final byte ZERO = 1;
    private static final byte POS = 2;
    private static final byte NEG = 3;
    private static final byte SECTOR_XP = 2;
    private static final byte SECTOR_XN = 3;
    private static final byte SECTOR_ZP = 4;
    private static final byte SECTOR_ZN = 5;
    private static final byte OPEN_ANY = 6;
    private static final byte NOZ = 7;
    private static final int FULL = Integer.MIN_VALUE;
    private static final int HALF_TURN_IDX = McSineTable.SIZE / 2;
    private static final int ORDER_PASSES = 4;
    private static final double EMPTY_ROUNDING_REL = 1.0e-13;
    private static final double CUTOFF_MARGIN = 1.0e-9;
    private static final double RESOLVE_SHARE = 0.2;
    private static final double FLOOR_CUTOFF_REL = 1.0e-6;

    private CertifiedBnb() {
    }

    private static double degCenter(int idx) {
        return SineTableGeometry.degOfIndexCenter(idx);
    }

    private static double loDeg(Node nd, int t) {
        return nd.iLo[t] == FULL ? Double.NaN : degCenter(nd.iLo[t]);
    }

    private static double hiDeg(Node nd, int t) {
        return nd.iLo[t] == FULL ? Double.NaN : degCenter(nd.iHi[t]);
    }

    public enum Mode { FIRST_FEASIBLE, OPTIMIZE }

    public static final class Config {
        public Mode mode = Mode.FIRST_FEASIBLE;
        public int nodeCap = 64;
        public int polishCap = 3;
        public long deadlineNanos;
        public AtomicBoolean cancel;
        public double[] seedYaws;
        public Double seedPx;
        public Double seedPz;
        public boolean homotopy;
        public boolean probeGates = true;
        public boolean resolveProbes;
        public int incumbentPolishCap;
        public int diveEvery;
        public int diveLength;
        public boolean foldTies;
        public boolean skipSeeds;
        public boolean excludeClamps;
        public int batch = 1;
        public boolean sequential;

        Config copyWith(AtomicBoolean token) {
            Config c = new Config();
            c.mode = mode;
            c.nodeCap = nodeCap;
            c.polishCap = polishCap;
            c.deadlineNanos = deadlineNanos;
            c.cancel = token;
            c.seedYaws = seedYaws;
            c.seedPx = seedPx;
            c.seedPz = seedPz;
            c.homotopy = homotopy;
            c.probeGates = probeGates;
            c.resolveProbes = resolveProbes;
            c.incumbentPolishCap = incumbentPolishCap;
            c.diveEvery = diveEvery;
            c.diveLength = diveLength;
            c.foldTies = foldTies;
            c.skipSeeds = skipSeeds;
            c.excludeClamps = excludeClamps;
            c.batch = batch;
            c.sequential = sequential;
            return c;
        }
    }

    public static final class Result {
        public final boolean declined;
        public final double[] yawsDeg;
        public final double px;
        public final double pz;
        public final double objective;
        public final boolean feasible;
        public final double boundObjective;
        public final double gap;
        public final boolean certified;
        public final int nodes;
        public final int kernelSolves;
        public final long kernelNanos;
        public final double[] bestInfeasYaws;
        public final double bestInfeasViol;
        public final boolean certifiedInfeasible;
        public final int unresolved;

        Result(boolean declined, double[] yawsDeg, double px, double pz, double objective, boolean feasible,
               double boundObjective, double gap, boolean certified, int nodes, int kernelSolves,
               long kernelNanos, double[] bestInfeasYaws, double bestInfeasViol, boolean certifiedInfeasible,
               int unresolved) {
            this.certifiedInfeasible = certifiedInfeasible;
            this.unresolved = unresolved;
            this.declined = declined;
            this.yawsDeg = yawsDeg;
            this.px = px;
            this.pz = pz;
            this.objective = objective;
            this.feasible = feasible;
            this.boundObjective = boundObjective;
            this.gap = gap;
            this.certified = certified;
            this.nodes = nodes;
            this.kernelSolves = kernelSolves;
            this.kernelNanos = kernelNanos;
            this.bestInfeasYaws = bestInfeasYaws;
            this.bestInfeasViol = bestInfeasViol;
        }
    }

    private static final class Node {
        long id;
        int[] iLo;
        int[] iHi;
        SineTableGeometry.RangeInfo[] ri;
        final byte[] gx;
        final byte[] gz;
        final int depth;
        double score;
        boolean holdsDecoded;

        Node(long id, int[] iLo, int[] iHi, byte[] gx, byte[] gz, int depth, double score) {
            this(id, iLo, iHi, null, gx, gz, depth, score);
        }

        Node(long id, int[] iLo, int[] iHi, SineTableGeometry.RangeInfo[] ri, byte[] gx, byte[] gz, int depth,
             double score) {
            this.id = id;
            this.iLo = iLo;
            this.iHi = iHi;
            this.ri = ri;
            this.gx = gx;
            this.gz = gz;
            this.depth = depth;
            this.score = score;
        }
    }

    private static final class Search {
        final ExactJumpModel exact;
        final JumpSpec spec;
        final JumpPhysicsInputs sc;
        final JumpConstraintCompiler.Compiled compiled;
        final SineTableGeometry geom;
        final Config cfg;
        final int n;
        final boolean max;
        final boolean perAxis;
        final double thr;
        final StartBox box;
        final boolean free;
        final double refPx;
        final double refPz;
        final CostateDualSolver.FreeP0 freeP0;
        final JumpLinearModel freeLin;
        final double[] freeCx;
        final double[] freeCz;
        final List<JumpLinearModel.Wall> freeSpecWalls;
        final boolean freeTrivial;
        final double[] f4;
        final YawTies ties;
        final YawOrder order;
        final TieFold fold;
        final long seedMix;
        long nextId = 1L;
        int nodes;
        int kernelSolves;
        long kernelNanos;
        boolean resolveDeadlineSet;
        long resolveDeadline;
        int polishCalls;
        double incScore = Double.NEGATIVE_INFINITY;
        double[] incYaws;
        double incPx;
        double incPz;
        double incObj = Double.NaN;
        double[] bestInfeasYaws;
        double bestInfeasViol = Double.POSITIVE_INFINITY;
        boolean trivialInfeasible;
        int unresolved;
        double stuckScore = Double.NEGATIVE_INFINITY;
        long incVersion;
        long sweptVersion = -1L;
        long polishedVersion = -1L;
        int incumbentPolishes;

        Search(ExactJumpModel exact, JumpSpec spec, Config cfg, YawTies ties, YawOrder order) {
            this.exact = exact;
            this.spec = spec;
            this.ties = ties;
            this.order = order;
            this.seedMix = SolveClock.seedMix();
            this.sc = spec.asScenario();
            this.compiled = JumpConstraintCompiler.compile(spec);
            this.geom = new SineTableGeometry(exact, sc);
            this.cfg = cfg;
            this.n = sc.numTicks;
            this.fold = cfg.foldTies && ties != null ? TieFold.of(ties, geom, n) : null;
            this.max = spec.objective.sense == Objective.Sense.MAX;
            this.perAxis = exact.perAxisInertia();
            this.thr = exact.inertiaThreshold();
            this.box = sc.startBox;
            this.free = box != null && box.startFree();
            this.refPx = box != null ? box.px : sc.startPos.x;
            this.refPz = box != null ? box.pz : sc.startPos.z;
            this.freeP0 = free ? freeStartTerm(box, spec.objective) : null;
            this.freeLin = new JumpLinearModel(sc, null, null, true);
            this.freeCx = new double[n];
            this.freeCz = new double[n];
            this.freeLin.objectiveVectors(spec.objective, this.freeCx, this.freeCz);
            boolean[] triv = {false};
            this.freeSpecWalls = this.freeLin.compileAxisWalls(spec.constraints, 0.0, triv);
            this.freeTrivial = triv[0];
            this.f4 = new double[n];
            for (int t = 0; t < n; t++) this.f4[t] = freeLin.friction(t);
        }

        Search(Search base, Config cfg) {
            this.exact = base.exact;
            this.spec = base.spec;
            this.ties = base.ties;
            this.order = base.order;
            this.seedMix = base.seedMix;
            this.fold = base.fold;
            this.sc = base.sc;
            this.compiled = base.compiled;
            this.geom = base.geom;
            this.cfg = cfg;
            this.n = base.n;
            this.max = base.max;
            this.perAxis = base.perAxis;
            this.thr = base.thr;
            this.box = base.box;
            this.free = base.free;
            this.refPx = base.refPx;
            this.refPz = base.refPz;
            this.freeP0 = base.freeP0;
            this.freeLin = base.freeLin;
            this.freeCx = base.freeCx;
            this.freeCz = base.freeCz;
            this.freeSpecWalls = base.freeSpecWalls;
            this.freeTrivial = base.freeTrivial;
            this.f4 = base.f4;
            this.resolveDeadlineSet = base.resolveDeadlineSet;
            this.resolveDeadline = base.resolveDeadline;
            this.polishCalls = base.polishCalls;
            this.incScore = base.incScore;
            this.incYaws = base.incYaws;
            this.incPx = base.incPx;
            this.incPz = base.incPz;
            this.incObj = base.incObj;
            this.bestInfeasYaws = base.bestInfeasYaws;
            this.bestInfeasViol = base.bestInfeasViol;
            this.incVersion = base.incVersion;
            this.sweptVersion = base.sweptVersion;
            this.polishedVersion = base.polishedVersion;
            this.incumbentPolishes = base.incumbentPolishes;
        }

        boolean stopped() {
            if (cfg.cancel != null && cfg.cancel.get()) return true;
            return cfg.deadlineNanos != 0L && SolveClock.nanoTime() >= cfg.deadlineNanos;
        }

        boolean resolveStopped() {
            if (cfg.cancel != null && cfg.cancel.get()) return true;
            long limit = resolveDeadline != 0L ? resolveDeadline : cfg.deadlineNanos;
            return limit != 0L && SolveClock.nanoTime() >= limit;
        }
    }

    public static boolean foldable(JumpSpec spec) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return false;
        int n = spec.asScenario().numTicks;
        YawTies ties = YawTies.of(spec.constraints, n);
        return ties != null && YawOrder.accepts(spec.constraints, ties, n);
    }

    public static boolean foldsTies(JumpSpec spec) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return false;
        int n = spec.asScenario().numTicks;
        YawTies ties = YawTies.of(spec.constraints, n);
        return ties != null && YawOrder.carry(spec.constraints, ties, n) != null;
    }

    public static boolean accepts(JumpSpec spec) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return true;
        int n = spec.asScenario().numTicks;
        return YawOrder.accepts(spec.constraints, YawTies.of(spec.constraints, n), n);
    }

    public static boolean carriesOrder(JumpSpec spec) {
        if (!JumpLinearModel.hasFacingWall(spec.constraints)) return false;
        int n = spec.asScenario().numTicks;
        YawOrder order = YawOrder.carry(spec.constraints, YawTies.of(spec.constraints, n), n);
        return order != null && !order.isEmpty();
    }

    public static Result solve(ExactJumpModel exact, JumpSpec spec, Config cfg) {
        JumpPhysicsInputs sc = spec.asScenario();
        YawTies ties = null;
        YawOrder order = null;
        if (JumpLinearModel.hasFacingWall(spec.constraints)) {
            ties = YawTies.of(spec.constraints, sc.numTicks);
            order = YawOrder.carry(spec.constraints, ties, sc.numTicks);
            if (order == null) return declined();
            if (order.isEmpty()) order = null;
        }
        if (!SineTableGeometry.supported(sc)) return declined();
        Search s = new Search(exact, spec, cfg, ties, order);
        if (!cfg.skipSeeds) seed(s, exact, spec, cfg, ties);

        PriorityQueue<Node> open = new PriorityQueue<Node>(64, (a, b) -> {
            if (a.score != b.score) return a.score > b.score ? -1 : 1;
            return Long.compare(b.id, a.id);
        });
        int[] lo = new int[s.n];
        int[] hi = new int[s.n];
        Arrays.fill(lo, FULL);
        Arrays.fill(hi, FULL);
        if (s.order != null) {
            for (YawOrder.Bound b : s.order.bounds()) {
                if (b.tick >= s.n) continue;
                assignArc(s, lo, hi, null, b.tick, SineTableGeometry.idxOf(b.loDeg), SineTableGeometry.idxOf(b.hiDeg));
            }
        }
        open.add(new Node(s.nextId++, lo, hi, new byte[s.n], s.perAxis ? new byte[s.n] : null,
                0, Double.POSITIVE_INFINITY));

        boolean exhausted = s.cfg.batch > 1 ? searchBatched(s, open) : searchSerial(s, open);
        Node top = open.peek();
        double bestOpenScore = exhausted || top == null ? s.incScore : Math.max(top.score, s.incScore);
        bestOpenScore = Math.max(bestOpenScore, s.stuckScore);
        double gap = s.incYaws == null ? Double.POSITIVE_INFINITY
                : Math.max(0.0, bestOpenScore - s.incScore);
        boolean modelled = relaxationCoversScenario(sc);
        boolean certified = modelled && s.incYaws != null && gap <= CERT_EPS;
        if (certified) gap = Math.min(gap, CERT_EPS);
        double boundObj = s.max ? bestOpenScore : -bestOpenScore;
        boolean certifiedInfeasible = modelled && exhausted && s.incYaws == null && s.unresolved == 0;
        return new Result(false, s.incYaws, s.incPx, s.incPz, s.incObj, s.incYaws != null,
                boundObj, s.incYaws == null ? Double.NaN : gap, certified, s.nodes, s.kernelSolves,
                s.kernelNanos, s.bestInfeasYaws, s.bestInfeasViol, certifiedInfeasible, s.unresolved);
    }

    private static boolean searchSerial(Search s, PriorityQueue<Node> open) {
        boolean exhausted = false;
        boolean dives = s.cfg.mode == Mode.OPTIMIZE && s.cfg.diveEvery > 0 && s.cfg.diveLength > 0;
        Node dive = null;
        int diveLeft = 0;
        int sinceDive = 0;
        while (true) {
            if (s.stopped()) break;
            if (s.cfg.mode == Mode.FIRST_FEASIBLE && s.incYaws != null) break;
            while (s.incVersion != s.sweptVersion && !s.stopped()) {
                s.sweptVersion = s.incVersion;
                argmaxSweep(s);
                if (s.incVersion == s.sweptVersion && s.incVersion != s.polishedVersion && s.incYaws != null
                        && s.incumbentPolishes < s.cfg.incumbentPolishCap && !s.stopped()) {
                    s.incumbentPolishes++;
                    s.polishedVersion = s.incVersion;
                    polishFrom(s, s.incYaws, s.incPx, s.incPz);
                }
            }
            Node nd = open.peek();
            if (nd == null) {
                exhausted = true;
                break;
            }
            if (nd.score <= s.incScore + CERT_EPS) {
                exhausted = true;
                break;
            }
            if (s.nodes >= s.cfg.nodeCap) break;
            if (dive != null && dive.score > s.incScore + CERT_EPS) {
                nd = dive;
                open.remove(nd);
            } else {
                open.poll();
                diveLeft = 0;
                if (dives && ++sinceDive >= s.cfg.diveEvery) {
                    sinceDive = 0;
                    diveLeft = s.cfg.diveLength;
                }
            }
            dive = null;
            s.nodes++;
            List<Node> children = evaluate(s, nd, open);
            if (s.trivialInfeasible) {
                exhausted = true;
                break;
            }
            if (children != null) {
                for (Node c : children) open.add(c);
                if (diveLeft > 0 && !children.isEmpty()) {
                    diveLeft--;
                    dive = children.get(children.size() - 1);
                    for (Node c : children) if (c.holdsDecoded) dive = c;
                }
            }
        }
        return exhausted;
    }

    private static boolean searchBatched(Search s, PriorityQueue<Node> open) {
        boolean exhausted = false;
        boolean dives = s.cfg.mode == Mode.OPTIMIZE && s.cfg.diveEvery > 0 && s.cfg.diveLength > 0;
        int width = s.cfg.batch;
        Node dive = null;
        int diveLeft = 0;
        int sinceDive = 0;
        List<Node> batch = new ArrayList<Node>(width);
        while (true) {
            if (s.stopped()) break;
            if (s.cfg.mode == Mode.FIRST_FEASIBLE && s.incYaws != null) break;
            settleIncumbent(s);
            batch.clear();
            boolean diving = dive != null && dive.score > s.incScore + CERT_EPS && s.nodes < s.cfg.nodeCap;
            if (diving) {
                open.remove(dive);
                batch.add(dive);
            } else {
                diveLeft = 0;
            }
            dive = null;
            while (batch.size() < width && s.nodes + batch.size() < s.cfg.nodeCap) {
                Node nd = open.peek();
                if (nd == null || nd.score <= s.incScore + CERT_EPS) break;
                open.poll();
                batch.add(nd);
                if (!diving && dives && ++sinceDive >= s.cfg.diveEvery) {
                    sinceDive = 0;
                    diveLeft = s.cfg.diveLength;
                }
            }
            if (batch.isEmpty()) {
                Node top = open.peek();
                if (top == null || top.score <= s.incScore + CERT_EPS) exhausted = true;
                break;
            }
            s.nodes += batch.size();
            List<List<Node>> children = evaluateBatch(s, batch, open);
            for (List<Node> kids : children) {
                if (kids == null) continue;
                for (Node c : kids) {
                    c.id = s.nextId++;
                    open.add(c);
                }
            }
            if (s.trivialInfeasible) {
                exhausted = true;
                break;
            }
            List<Node> lead = children.get(0);
            if (diveLeft > 0 && lead != null && !lead.isEmpty()) {
                diveLeft--;
                dive = lead.get(lead.size() - 1);
                for (Node c : lead) if (c.holdsDecoded) dive = c;
            }
        }
        return exhausted;
    }

    private static void settleIncumbent(Search s) {
        while (s.incVersion != s.sweptVersion && !s.stopped()) {
            s.sweptVersion = s.incVersion;
            argmaxSweep(s);
            if (s.incVersion == s.sweptVersion && s.incVersion != s.polishedVersion && s.incYaws != null
                    && s.incumbentPolishes < s.cfg.incumbentPolishCap && !s.stopped()) {
                s.incumbentPolishes++;
                s.polishedVersion = s.incVersion;
                polishFrom(s, s.incYaws, s.incPx, s.incPz);
            }
        }
    }

    private static List<List<Node>> evaluateBatch(Search s, List<Node> batch, PriorityQueue<Node> open) {
        int m = batch.size();
        Search[] workers = new Search[m];
        int polishBase = s.polishCalls;
        List<List<Node>> out = ParallelTasks.run(m, s.cfg.cancel, s.cfg.sequential, (i, token) -> {
            Search w = new Search(s, s.cfg.copyWith(token));
            workers[i] = w;
            return evaluate(w, batch.get(i), open);
        });
        for (int i = 0; i < m; i++) {
            if (workers[i] != null) absorb(s, workers[i], polishBase);
        }
        return out;
    }

    private static void absorb(Search s, Search w, int polishBase) {
        s.kernelSolves += w.kernelSolves;
        s.kernelNanos += w.kernelNanos;
        s.unresolved += w.unresolved;
        s.polishCalls += w.polishCalls - polishBase;
        if (w.stuckScore > s.stuckScore) s.stuckScore = w.stuckScore;
        if (w.trivialInfeasible) s.trivialInfeasible = true;
        if (!s.resolveDeadlineSet && w.resolveDeadlineSet) {
            s.resolveDeadlineSet = true;
            s.resolveDeadline = w.resolveDeadline;
        }
        if (w.bestInfeasViol < s.bestInfeasViol) {
            s.bestInfeasViol = w.bestInfeasViol;
            s.bestInfeasYaws = w.bestInfeasYaws;
        }
        if (w.incScore > s.incScore) {
            s.incScore = w.incScore;
            s.incYaws = w.incYaws;
            s.incPx = w.incPx;
            s.incPz = w.incPz;
            s.incObj = w.incObj;
            s.incVersion++;
            if (w.polishedVersion == w.incVersion) s.polishedVersion = s.incVersion;
        }
    }

    public static boolean relaxationCoversScenario(JumpPhysicsInputs sc) {
        if (sc.lastDamageTick() >= 0) return false;
        for (int t = 0; t < sc.numTicks; t++) {
            if (sc.flowAt(t).pushes() || sc.endFlowAt(t).pushes()) return false;
        }
        return true;
    }

    private static void seed(Search s, ExactJumpModel exact, JumpSpec spec, Config cfg, YawTies ties) {
        if (cfg.seedYaws != null && cfg.seedYaws.length == s.n) {
            double px = cfg.seedPx != null ? cfg.seedPx : s.refPx;
            double pz = cfg.seedPz != null ? cfg.seedPz : s.refPz;
            replayCandidate(s, Angles.wrapAll(cfg.seedYaws), px, pz, true);
            if (ties != null && s.incYaws == null && cfg.mode == Mode.FIRST_FEASIBLE) {
                GateFoldFinder.Result gr = GateFoldFinder.solve(exact, spec, ties, cfg.cancel,
                        cfg.deadlineNanos, true, cfg.homotopy);
                if (gr != null) {
                    replayCandidate(s, Angles.wrapAll(gr.yawsDeg), gr.px, gr.pz, false);
                }
            }
        } else {
            double[] cf = ClosedFormSolve.optimize(exact, spec, 0.0,
                    cfg.cancel != null ? cfg.cancel : new AtomicBoolean(false));
            if (cf != null) {
                replayCandidate(s, Angles.wrapAll(cf), s.refPx, s.refPz, false);
            } else if (ties != null && cfg.mode == Mode.FIRST_FEASIBLE) {
                GateFoldFinder.Result gr = GateFoldFinder.solve(exact, spec, ties, cfg.cancel,
                        cfg.deadlineNanos, true, cfg.homotopy);
                if (gr != null) {
                    replayCandidate(s, Angles.wrapAll(gr.yawsDeg), gr.px, gr.pz, false);
                }
            } else if (cfg.mode == Mode.OPTIMIZE && ties == null) {
                FoldReplayDriver.Params dp = new FoldReplayDriver.Params();
                dp.cancel = cfg.cancel;
                dp.deadlineNanos = cfg.deadlineNanos;
                FoldReplayDriver.Result dr = FoldReplayDriver.solve(exact, spec, dp);
                if (dr.best != null && dr.best.feasible()) {
                    acceptIncumbent(s, dr.best.yawsDeg, dr.best.px, dr.best.pz, dr.best.objective);
                } else {
                    WallHomotopyLadder.Result lr = WallHomotopyLadder.solve(exact, spec, cfg.cancel,
                            cfg.deadlineNanos);
                    if (lr.best != null && lr.best.feasible()) {
                        acceptIncumbent(s, lr.best.yawsDeg, lr.best.px, lr.best.pz, lr.best.objective);
                    }
                }
            }
        }
        if (ties != null && cfg.mode == Mode.OPTIMIZE) {
            GateFoldFinder.Result gr = GateFoldFinder.solve(exact, spec, ties, cfg.cancel,
                    cfg.deadlineNanos, false, cfg.homotopy);
            if (gr != null && gr.feasible()) {
                replayCandidate(s, Angles.wrapAll(gr.yawsDeg), gr.px, gr.pz, false);
            }
        }
    }

    private static Result declined() {
        return new Result(true, null, 0, 0, Double.NaN, false, Double.NaN, Double.NaN, false,
                0, 0, 0L, null, Double.POSITIVE_INFINITY, false, 0);
    }

    private static final class Intervals {
        boolean infeasible;
        byte[] effX;
        byte[] effZ;
        boolean[] freeX;
        boolean[] freeZ;
        double[] slackDx;
        double[] slackDz;
        boolean anyFree;
    }

    private static Intervals propagate(Search s, Node nd, SineTableGeometry.RangeInfo[] ri) {
        int n = s.n;
        Intervals iv = new Intervals();
        iv.effX = new byte[n];
        iv.effZ = new byte[n];
        iv.freeX = new boolean[n];
        iv.freeZ = new boolean[n];
        iv.slackDx = new double[n + 1];
        iv.slackDz = new double[n + 1];
        double vxLo = s.sc.initialVelocity.x;
        double vxHi = vxLo;
        double vzLo = s.sc.initialVelocity.z;
        double vzHi = vzLo;
        double dx = 0.0;
        double dz = 0.0;
        for (int t = 0; t < n; t++) {
            iv.slackDx[t] = dx;
            iv.slackDz[t] = dz;
            if (s.perAxis) {
                byte gxState = resolveAxis(s, nd.gx[t], vxLo, vxHi);
                byte gzState = resolveAxis(s, nd.gz[t], vzLo, vzHi);
                if (gxState == (byte) -1 || gzState == (byte) -1) {
                    iv.infeasible = true;
                    return iv;
                }
                iv.effX[t] = gxState;
                iv.effZ[t] = gzState;
                if (gxState == ZERO) {
                    vxLo = 0.0;
                    vxHi = 0.0;
                    dx = 0.0;
                } else if (gxState == POS) {
                    if (s.thr > vxLo) vxLo = s.thr;
                    if (vxLo > vxHi) {
                        iv.infeasible = true;
                        return iv;
                    }
                } else if (gxState == NEG) {
                    if (-s.thr < vxHi) vxHi = -s.thr;
                    if (vxLo > vxHi) {
                        iv.infeasible = true;
                        return iv;
                    }
                } else if (gxState == FREE) {
                    if (0.0 < vxLo) vxLo = 0.0;
                    if (0.0 > vxHi) vxHi = 0.0;
                    iv.freeX[t] = true;
                    iv.anyFree = true;
                }
                if (gzState == ZERO) {
                    vzLo = 0.0;
                    vzHi = 0.0;
                    dz = 0.0;
                } else if (gzState == POS) {
                    if (s.thr > vzLo) vzLo = s.thr;
                    if (vzLo > vzHi) {
                        iv.infeasible = true;
                        return iv;
                    }
                } else if (gzState == NEG) {
                    if (-s.thr < vzHi) vzHi = -s.thr;
                    if (vzLo > vzHi) {
                        iv.infeasible = true;
                        return iv;
                    }
                } else if (gzState == FREE) {
                    if (0.0 < vzLo) vzLo = 0.0;
                    if (0.0 > vzHi) vzHi = 0.0;
                    iv.freeZ[t] = true;
                    iv.anyFree = true;
                }
            } else {
                byte st = resolveCombined(nd.gx[t], vxLo, vxHi, vzLo, vzHi, s.thr);
                if (st == (byte) -1) {
                    iv.infeasible = true;
                    return iv;
                }
                iv.effX[t] = st;
                if (st == ZERO) {
                    vxLo = 0.0;
                    vxHi = 0.0;
                    vzLo = 0.0;
                    vzHi = 0.0;
                    dx = 0.0;
                    dz = 0.0;
                } else if (st == FREE) {
                    vxLo = Math.min(vxLo, 0.0);
                    vxHi = Math.max(vxHi, 0.0);
                    vzLo = Math.min(vzLo, 0.0);
                    vzHi = Math.max(vzHi, 0.0);
                    iv.freeX[t] = true;
                    iv.freeZ[t] = true;
                    iv.anyFree = true;
                } else if (st != OPEN_ANY) {
                    double sectorBound = s.thr / StrictMath.sqrt(2.0);
                    if (st == SECTOR_XP) vxLo = Math.max(vxLo, sectorBound);
                    else if (st == SECTOR_XN) vxHi = Math.min(vxHi, -sectorBound);
                    else if (st == SECTOR_ZP) vzLo = Math.max(vzLo, sectorBound);
                    else vzHi = Math.min(vzHi, -sectorBound);
                    if (vxLo > vxHi || vzLo > vzHi) {
                        iv.infeasible = true;
                        return iv;
                    }
                }
            }
            SineTableGeometry.RangeInfo r = ri[t];
            double f4 = s.f4[t];
            vxLo = widenLo((vxLo + r.uxLo) * f4);
            vxHi = widenHi((vxHi + r.uxHi) * f4);
            vzLo = widenLo((vzLo + r.uzLo) * f4);
            vzHi = widenHi((vzHi + r.uzHi) * f4);
            dx = dx * f4 * (1.0 + INTERVAL_REL) + INTERVAL_ABS;
            dz = dz * f4 * (1.0 + INTERVAL_REL) + INTERVAL_ABS;
        }
        iv.slackDx[n] = dx;
        iv.slackDz[n] = dz;
        return iv;
    }

    private static double widenLo(double v) {
        return v - Math.abs(v) * INTERVAL_REL - INTERVAL_ABS;
    }

    private static double widenHi(double v) {
        return v + Math.abs(v) * INTERVAL_REL + INTERVAL_ABS;
    }

    private static byte resolveAxis(Search s, byte fixed, double lo, double hi) {
        double thr = s.thr;
        if (thr == 0.0) return fixed == FREE ? OPEN_ANY : fixed;
        if (fixed == ZERO) {
            if (lo >= thr || hi <= -thr) return (byte) -1;
            return ZERO;
        }
        if (fixed == POS) {
            if (hi < thr) return (byte) -1;
            return POS;
        }
        if (fixed == NEG) {
            if (lo > -thr) return (byte) -1;
            return NEG;
        }
        if (fixed == NOZ) {
            if (lo > -thr && hi < thr) return (byte) -1;
            if (lo >= thr) return POS;
            if (hi <= -thr) return NEG;
            return NOZ;
        }
        if (lo >= thr) return POS;
        if (hi <= -thr) return NEG;
        if (lo > -thr && hi < thr) return ZERO;
        return FREE;
    }

    private static byte resolveCombined(byte fixed, double vxLo, double vxHi, double vzLo, double vzHi,
                                        double thr) {
        double mx = Math.max(Math.abs(vxLo), Math.abs(vxHi));
        double mz = Math.max(Math.abs(vzLo), Math.abs(vzHi));
        double dxMin = vxLo > 0.0 ? vxLo : (vxHi < 0.0 ? -vxHi : 0.0);
        double dzMin = vzLo > 0.0 ? vzLo : (vzHi < 0.0 ? -vzHi : 0.0);
        double maxNormSq = mx * mx + mz * mz;
        double minNormSq = dxMin * dxMin + dzMin * dzMin;
        if (fixed == ZERO) {
            if (minNormSq >= MODERN_THR_SQ) return (byte) -1;
            return ZERO;
        }
        if (fixed == OPEN_ANY && maxNormSq < MODERN_THR_SQ) return (byte) -1;
        if (fixed != FREE) return fixed;
        if (maxNormSq < MODERN_THR_SQ) return ZERO;
        if (minNormSq >= MODERN_THR_SQ) return OPEN_ANY;
        return FREE;
    }

    private static List<Node> evaluate(Search s, Node nd, PriorityQueue<Node> open) {
        if (s.order != null && !propagateOrder(s, nd)) return null;
        SineTableGeometry.RangeInfo[] ri = nd.ri;
        if (ri == null) {
            ri = new SineTableGeometry.RangeInfo[s.n];
            nd.ri = ri;
        }
        for (int t = 0; t < s.n; t++) {
            if (ri[t] == null) ri[t] = s.geom.rangeInfo(t, loDeg(nd, t), hiDeg(nd, t));
        }
        Intervals iv = propagate(s, nd, ri);
        if (iv.infeasible) return null;

        boolean[] zx = new boolean[s.n];
        boolean[] zz = new boolean[s.n];
        boolean anyZero = false;
        for (int t = 0; t < s.n; t++) {
            boolean zxt = iv.effX[t] == ZERO;
            boolean zzt = s.perAxis ? iv.effZ[t] == ZERO : zxt;
            zx[t] = zxt;
            zz[t] = zzt;
            if (zxt || zzt) anyZero = true;
        }
        JumpLinearModel lin;
        double[] cx;
        double[] cz;
        List<JumpLinearModel.Wall> specWalls;
        if (!anyZero) {
            if (s.freeTrivial) {
                s.trivialInfeasible = true;
                return null;
            }
            lin = s.freeLin;
            cx = s.freeCx;
            cz = s.freeCz;
            specWalls = s.freeSpecWalls;
        } else {
            lin = new JumpLinearModel(s.sc, zx, zz, true);
            cx = new double[s.n];
            cz = new double[s.n];
            lin.objectiveVectors(s.spec.objective, cx, cz);
            boolean[] trivialFlag = {false};
            specWalls = lin.compileAxisWalls(s.spec.constraints, 0.0, trivialFlag);
            if (trivialFlag[0]) {
                s.trivialInfeasible = true;
                return null;
            }
        }
        Relaxation rx = relax(s, nd, iv, lin, ri, cx, cz, specWalls, null);
        List<JumpLinearModel.Wall> rows = rx.rows;
        int boxStart = rx.boxStart;
        double cp = rx.cp;
        double floor = rx.floor;
        DiskSocpKernel.Outcome oc = rx.oc;
        double[] gxv;
        double[] gzv;
        double[] lambda;
        double[] ux = null;
        double[] uz = null;
        int chordCount = rx.chords.size();
        boolean unbounded = oc.failCode == DiskSocpKernel.FAIL_UNBOUNDED || oc.failCode == DiskSocpKernel.FAIL_CUTOFF;
        if (oc.result != null) {
            gxv = oc.result.gx;
            gzv = oc.result.gz;
            lambda = oc.result.lambda;
            ux = oc.result.ux;
            uz = oc.result.uz;
        } else {
            CostateDualSolver.Result dr = new CostateDualSolver(s.n, cx, cz, rx.mMagB, rx.kernelRows, s.freeP0)
                    .solve(0.0, null);
            if (dr == null) {
                dropUnresolved(s, nd);
                return null;
            }
            gxv = dr.gx;
            gzv = dr.gz;
            lambda = dr.lambda;
            chordCount = 0;
        }

        double[] supports = new double[s.n];
        double[] magnitudeOut = new double[1];
        double val = relaxedValue(s, nd, iv, cx, cz, rx, gxv, gzv, lambda, chordCount, supports, magnitudeOut);
        double magnitude = magnitudeOut[0];
        boolean empty = val < floor - (CERT_EPS * (1.0 + Math.abs(floor)) + EMPTY_ROUNDING_REL * magnitude);
        double dualValue = val + (s.max ? cp : -cp);
        double score = dualValue;
        if (score > nd.score) score = nd.score;
        nd.score = score;
        if (SolverTrace.on()) {
            SolverTrace.log("CERT", "node=%d depth=%d score=%.9f inc=%.9f open=%d", nd.id, nd.depth,
                    score, s.incScore, open.size());
        }
        if (score <= s.incScore + CERT_EPS) return null;
        if ((empty || unbounded) && s.incYaws == null && s.bestInfeasYaws == null) {
            double[] attempt = decode(s, nd, lin, gxv, gzv);
            if (attempt != null) replayCandidate(s, attempt, s.refPx, s.refPz, true);
        }
        if (empty) return null;
        if (unbounded) {
            dropUnresolved(s, nd);
            return null;
        }

        double leafPx = s.refPx;
        double leafPz = s.refPz;
        if (s.free && oc.result != null) {
            leafPx = s.box.clampX(s.refPx + oc.result.dvx);
            leafPz = s.box.clampZ(s.refPz + oc.result.dvz);
        }
        double[] dirX = gxv;
        double[] dirZ = gzv;
        if (ux != null) {
            dirX = ux.clone();
            dirZ = uz.clone();
            alignWithCostate(s.n, gxv, gzv, dirX, dirZ);
        }
        double[] decoded = decode(s, nd, lin, dirX, dirZ);
        ForwardPath decPath = null;
        boolean[] decZx = new boolean[s.n];
        boolean[] decZz = new boolean[s.n];
        if (decoded != null) {
            decPath = replayCandidate(s, decoded, leafPx, leafPz, true);
            if (decPath != null) FoldReplayDriver.extractPattern(s.exact, decPath, s.n, decZx, decZz);
        }
        if (ux != null && decoded != null && !(s.cfg.mode == Mode.FIRST_FEASIBLE && s.incYaws != null)) {
            double[] roundX = dirX.clone();
            double[] roundZ = dirZ.clone();
            if (flipInteriorTicks(s, nd.id, roundX, roundZ)) {
                double[] rounded = decode(s, nd, lin, roundX, roundZ);
                if (!Arrays.equals(rounded, decoded)) replayCandidate(s, rounded, leafPx, leafPz, true);
            }
        }
        if (s.cfg.mode == Mode.FIRST_FEASIBLE && s.incYaws != null) return null;

        if (s.fold != null && s.cfg.excludeClamps && iv.anyFree && nd.depth == 0) {
            Node tightened = excludeClamps(s, nd, iv, ri);
            if (tightened != null) {
                List<Node> requeued = new ArrayList<Node>(1);
                requeued.add(tightened);
                return requeued;
            }
        }
        if (s.fold == null && s.cfg.probeGates && iv.anyFree && s.incYaws != null && decPath != null
                && nd.depth == 0) {
            Node settled = settleGates(s, nd, iv, lin, ri, cx, cz, specWalls, rows, boxStart, lambda, gxv, gzv,
                    supports, dualValue, decPath, decZx, decZz);
            if (settled != null) {
                List<Node> requeued = new ArrayList<Node>(1);
                requeued.add(settled);
                return requeued;
            }
        }

        if (s.ties == null) {
            boolean allNarrow = true;
            for (int t = 0; t < s.n; t++) {
                if (!s.geom.hasInput(t)) continue;
                if (s.geom.bucketSpan(loDeg(nd, t), hiDeg(nd, t)) > 64) {
                    allNarrow = false;
                    break;
                }
            }
            boolean closeBound = !iv.anyFree && !s.free;
            if (allNarrow && leafClose(s, nd, lin, cx, cz, rows.subList(0, boxStart), leafPx, leafPz, closeBound)) {
                return null;
            }
        }
        List<Node> children = branch(s, nd, iv, lin, gxv, gzv, ux, uz, decoded, decPath, decZx, decZz);
        if (children == null || children.isEmpty()) {
            dropUnresolved(s, nd);
            if (SolverTrace.on()) {
                StringBuilder sb = new StringBuilder();
                for (int t = 0; t < s.n; t++) {
                    sb.append(s.geom.hasInput(t) ? s.geom.bucketSpan(loDeg(nd, t), hiDeg(nd, t)) : 0).append(',');
                }
                SolverTrace.log("CERT", "stuck node=%d depth=%d score=%.9f anyFree=%s spans=%s",
                        nd.id, nd.depth, nd.score, iv.anyFree, sb);
            }
            return null;
        }
        return children;
    }

    private static final class Relaxation {
        List<JumpLinearModel.Wall> rows;
        List<JumpLinearModel.Wall> kernelRows;
        List<DiskSocpKernel.ChordRow> chords;
        int boxStart;
        double[] mMagB;
        double cp;
        double floor;
        DiskSocpKernel.Outcome oc;
    }

    private static Relaxation relax(Search s, Node nd, Intervals iv, JumpLinearModel lin,
                                    SineTableGeometry.RangeInfo[] ri, double[] cx, double[] cz,
                                    List<JumpLinearModel.Wall> specWalls, JumpLinearModel.Wall extra) {
        List<JumpLinearModel.Wall> rows = new ArrayList<JumpLinearModel.Wall>(specWalls);
        addGateRows(s, nd, iv, lin, rows);
        if (extra != null) rows.add(extra);
        int boxStart = rows.size();
        List<JumpLinearModel.Wall> kernelRows = new ArrayList<JumpLinearModel.Wall>(rows);
        List<DiskSocpKernel.ChordRow> chords = new ArrayList<DiskSocpKernel.ChordRow>();
        List<DiskSocpKernel.ChordRow> kernelChords = new ArrayList<DiskSocpKernel.ChordRow>();
        for (int t = 0; t < s.n; t++) {
            if (nd.iLo[t] == FULL) continue;
            SineTableGeometry.RangeInfo r = ri[t];
            double rad = s.geom.radiusUpper(t);
            double reachX = impulseReach(s, iv, t, 1.0, 0.0);
            double reachZ = impulseReach(s, iv, t, 0.0, 1.0);
            if (r.uxHi < rad) addBoxRow(rows, kernelRows, s.n, 0, t, 1.0, r.uxHi, reachX, "bxh@" + t);
            if (r.uxLo > -rad) addBoxRow(rows, kernelRows, s.n, 0, t, -1.0, -r.uxLo, reachX, "bxl@" + t);
            if (r.uzHi < rad) addBoxRow(rows, kernelRows, s.n, 1, t, 1.0, r.uzHi, reachZ, "bzh@" + t);
            if (r.uzLo > -rad) addBoxRow(rows, kernelRows, s.n, 1, t, -1.0, -r.uzLo, reachZ, "bzl@" + t);
            if (r.hasChord) {
                DiskSocpKernel.ChordRow chord = new DiskSocpKernel.ChordRow(t, r.chordAx, r.chordAz, r.chordRhs,
                        "arc@" + t);
                double reach = impulseReach(s, iv, t, r.chordAx, r.chordAz);
                chords.add(chord);
                kernelChords.add(reach > 0.0 ? new DiskSocpKernel.ChordRow(t, r.chordAx, r.chordAz,
                        r.chordRhs - reach, "arc@" + t) : chord);
            }
        }
        double[] mMagB = new double[s.n];
        for (int t = 0; t < s.n; t++) mMagB[t] = s.geom.radiusUpper(t) + impulseRadius(s, iv, t);

        double cp = lin.objectiveConst(s.spec.objective);
        if (s.fold != null) return relaxFolded(s, nd, iv, cx, cz, rows, kernelRows, boxStart, mMagB, cp);
        long k0 = SolveClock.nanoTime();
        double floor = relaxationFloor(s, cx, cz, mMagB);
        double cutoff = floor - FLOOR_CUTOFF_REL * (1.0 + Math.abs(floor));
        if (s.incYaws != null) {
            double target = s.incScore + CERT_EPS - (s.max ? cp : -cp);
            cutoff = Math.max(cutoff, target - CUTOFF_MARGIN * (1.0 + Math.abs(target)));
        }
        DiskSocpKernel.Outcome oc = DiskSocpKernel.solveChords(s.n, cx, cz, mMagB, kernelRows, s.freeP0,
                kernelChords, cutoff);
        s.kernelSolves++;
        s.kernelNanos += SolveClock.nanoTime() - k0;
        Relaxation rx = new Relaxation();
        rx.rows = rows;
        rx.kernelRows = kernelRows;
        rx.chords = chords;
        rx.boxStart = boxStart;
        rx.mMagB = mMagB;
        rx.cp = cp;
        rx.floor = floor;
        rx.oc = oc;
        return rx;
    }

    private static Relaxation relaxFolded(Search s, Node nd, Intervals iv, double[] cx, double[] cz,
                                          List<JumpLinearModel.Wall> rows, List<JumpLinearModel.Wall> kernelRows,
                                          int boxStart, double[] mMagB, double cp) {
        TieFold f = s.fold;
        int[] source = new int[2 * rows.size()];
        double[] sign = new double[2 * rows.size()];
        List<JumpLinearModel.Wall> folded = f.foldRows(rows, source, sign);
        int[] pushTick = new int[s.n];
        int pushes = 0;
        for (int t = 0; t < s.n; t++) if (impulseRadius(s, iv, t) > 0.0) pushTick[pushes++] = t;
        int dims = f.dims + pushes;
        double[] fx = new double[dims];
        double[] fz = new double[dims];
        double[] mag = new double[dims];
        double[] foldX = new double[f.dims];
        double[] foldZ = new double[f.dims];
        f.foldVector(cx, cz, foldX, foldZ);
        System.arraycopy(foldX, 0, fx, 0, f.dims);
        System.arraycopy(foldZ, 0, fz, 0, f.dims);
        Arrays.fill(mag, 0, f.dims, 1.0);
        for (int k = 0; k < pushes; k++) {
            int t = pushTick[k];
            fx[f.dims + k] = cx[t];
            fz[f.dims + k] = cz[t];
            mag[f.dims + k] = impulseRadius(s, iv, t);
        }
        if (pushes > 0) {
            List<JumpLinearModel.Wall> widened = new ArrayList<JumpLinearModel.Wall>(folded.size());
            for (int k = 0; k < folded.size(); k++) {
                JumpLinearModel.Wall w = folded.get(k);
                JumpLinearModel.Wall src = rows.get(source[k]);
                double[] ax = Arrays.copyOf(w.coefX, dims);
                double[] az = Arrays.copyOf(w.coefZ, dims);
                for (int q = 0; q < pushes; q++) {
                    int t = pushTick[q];
                    if (src.coefX != null && t < src.coefX.length) ax[f.dims + q] = sign[k] * src.coefX[t];
                    if (src.coefZ != null && t < src.coefZ.length) az[f.dims + q] = sign[k] * src.coefZ[t];
                }
                widened.add(new JumpLinearModel.Wall(ax, az, w.bPrime, w.eq, w.name, w.p0coefX, w.p0coefZ, w.boxAxis));
            }
            folded = widened;
        }
        double[] lo = new double[s.n];
        double[] hi = new double[s.n];
        for (int t = 0; t < s.n; t++) {
            lo[t] = loDeg(nd, t);
            hi[t] = hiDeg(nd, t);
        }
        long k0 = SolveClock.nanoTime();
        DiskSocpKernel.Outcome oc = DiskSocpKernel.solveChords(dims, fx, fz, mag, folded, s.freeP0,
                f.chords(lo, hi), Double.NEGATIVE_INFINITY);
        s.kernelSolves++;
        s.kernelNanos += SolveClock.nanoTime() - k0;
        DiskSocpKernel.Outcome mapped = oc;
        if (oc.result != null) {
            DiskSocpKernel.Result r = oc.result;
            double[] lambda = new double[rows.size()];
            for (int k = 0; k < folded.size() && k < r.lambda.length; k++) {
                lambda[source[k]] += sign[k] * r.lambda[k];
            }
            double[] gx = new double[s.n];
            double[] gz = new double[s.n];
            trajectoryCostates(s, cx, cz, rows, rows.size(), lambda, gx, gz);
            double[] ux = new double[s.n];
            double[] uz = new double[s.n];
            f.tickVectors(r.ux, r.uz, ux, uz);
            mapped = new DiskSocpKernel.Outcome(new DiskSocpKernel.Result(gx, gz, ux, uz, lambda, r.value,
                    r.converged, r.iters, r.gap, r.dvx, r.dvz), oc.failCode, oc.failIter, oc.failMu);
        }
        Relaxation rx = new Relaxation();
        rx.rows = rows;
        rx.kernelRows = kernelRows;
        rx.chords = new ArrayList<DiskSocpKernel.ChordRow>();
        rx.boxStart = boxStart;
        rx.mMagB = mMagB;
        rx.cp = cp;
        rx.floor = foldFloor(s, iv, cx, cz);
        rx.oc = mapped;
        return rx;
    }

    private static double foldFloor(Search s, Intervals iv, double[] cx, double[] cz) {
        TieFold f = s.fold;
        double[] fx = new double[f.dims];
        double[] fz = new double[f.dims];
        f.foldVector(cx, cz, fx, fz);
        double floor = f.pinnedDot(cx, cz);
        for (int v = 0; v < f.dims; v++) floor -= StrictMath.hypot(fx[v], fz[v]);
        for (int t = 0; t < s.n; t++) {
            floor -= StrictMath.hypot(cx[t], cz[t]) * (f.delta[t] + impulseRadius(s, iv, t));
        }
        if (s.freeP0 != null) {
            double hx = s.freeP0.objDevX;
            double hz = s.freeP0.objDevZ;
            floor += hx >= 0.0 ? hx * s.freeP0.dvLoX : hx * s.freeP0.dvHiX;
            floor += hz >= 0.0 ? hz * s.freeP0.dvLoZ : hz * s.freeP0.dvHiZ;
        }
        return floor;
    }

    private static Node excludeClamps(Search s, Node nd, Intervals iv, SineTableGeometry.RangeInfo[] ri) {
        byte other = s.perAxis ? NOZ : OPEN_ANY;
        Node tightened = excludeCase(s, nd, iv, ri, ZERO, other);
        if (tightened == null && !s.stopped()) tightened = excludeCase(s, nd, iv, ri, other, ZERO);
        return tightened;
    }

    private static Node excludeCase(Search s, Node nd, Intervals iv, SineTableGeometry.RangeInfo[] ri, byte tested,
                                    byte remaining) {
        byte[] gx = nd.gx.clone();
        byte[] gz = s.perAxis ? nd.gz.clone() : null;
        boolean changed = false;
        for (int t = 1; t < s.n && !s.stopped(); t++) {
            for (int axis = 0; axis < (s.perAxis ? 2 : 1); axis++) {
                if (!(axis == 0 ? iv.freeX[t] : iv.freeZ[t])) continue;
                byte[] cgx = gx.clone();
                byte[] cgz = gz != null ? gz.clone() : null;
                if (axis == 0) cgx[t] = tested;
                else cgz[t] = tested;
                if (caseExcluded(s, new Node(nd.id, nd.iLo, nd.iHi, ri, cgx, cgz, nd.depth, nd.score), ri)) {
                    if (axis == 0) gx[t] = remaining;
                    else gz[t] = remaining;
                    changed = true;
                }
            }
        }
        return changed ? new Node(s.nextId++, nd.iLo, nd.iHi, ri, gx, gz, nd.depth, nd.score) : null;
    }

    private static boolean caseExcluded(Search s, Node probe, SineTableGeometry.RangeInfo[] ri) {
        Intervals iv = propagate(s, probe, ri);
        if (iv.infeasible) return true;
        boolean[] zx = new boolean[s.n];
        boolean[] zz = new boolean[s.n];
        boolean anyZero = false;
        for (int t = 0; t < s.n; t++) {
            boolean zxt = iv.effX[t] == ZERO;
            boolean zzt = s.perAxis ? iv.effZ[t] == ZERO : zxt;
            zx[t] = zxt;
            zz[t] = zzt;
            if (zxt || zzt) anyZero = true;
        }
        JumpLinearModel lin;
        double[] cx;
        double[] cz;
        List<JumpLinearModel.Wall> specWalls;
        if (!anyZero) {
            if (s.freeTrivial) return true;
            lin = s.freeLin;
            cx = s.freeCx;
            cz = s.freeCz;
            specWalls = s.freeSpecWalls;
        } else {
            lin = new JumpLinearModel(s.sc, zx, zz, true);
            cx = new double[s.n];
            cz = new double[s.n];
            lin.objectiveVectors(s.spec.objective, cx, cz);
            boolean[] trivialFlag = {false};
            specWalls = lin.compileAxisWalls(s.spec.constraints, 0.0, trivialFlag);
            if (trivialFlag[0]) return true;
        }
        Relaxation rx = relax(s, probe, iv, lin, ri, cx, cz, specWalls, null);
        if (rx.oc.result == null) return false;
        double[] magnitude = new double[1];
        double val = relaxedValue(s, probe, iv, cx, cz, rx, rx.oc.result.gx, rx.oc.result.gz, rx.oc.result.lambda,
                0, new double[s.n], magnitude);
        if (val < rx.floor - (CERT_EPS * (1.0 + Math.abs(rx.floor)) + EMPTY_ROUNDING_REL * magnitude[0])) return true;
        return s.incYaws != null && val + (s.max ? rx.cp : -rx.cp) <= s.incScore + CERT_EPS;
    }

    private static double relaxedValue(Search s, Node nd, Intervals iv, double[] cx, double[] cz, Relaxation rx,
                                       double[] gxv, double[] gzv, double[] lambda, int chordCount,
                                       double[] supports, double[] magnitudeOut) {
        List<JumpLinearModel.Wall> rows = rx.rows;
        double val = 0.0;
        double magnitude = 0.0;
        if (s.fold != null) {
            TieFold f = s.fold;
            double[] fx = new double[f.dims];
            double[] fz = new double[f.dims];
            f.foldVector(gxv, gzv, fx, fz);
            double[] lo = new double[s.n];
            double[] hi = new double[s.n];
            for (int t = 0; t < s.n; t++) {
                lo[t] = loDeg(nd, t);
                hi[t] = hiDeg(nd, t);
            }
            for (int v = 0; v < f.dims; v++) {
                double sup = f.arcSupport(v, fx[v], fz[v], lo, hi);
                val += sup;
                magnitude += Math.abs(sup);
            }
            double pinned = f.pinnedDot(gxv, gzv);
            val += pinned;
            magnitude += Math.abs(pinned);
            for (int t = 0; t < s.n; t++) {
                double err = StrictMath.hypot(gxv[t], gzv[t]) * f.delta[t];
                val += err;
                magnitude += err;
            }
        } else {
            for (int t = 0; t < s.n; t++) {
                double sup = s.geom.support(t, gxv[t], gzv[t], loDeg(nd, t), hiDeg(nd, t));
                supports[t] = sup;
                val += sup;
                magnitude += Math.abs(sup);
            }
        }
        for (int j = 0; j < rows.size() && j < lambda.length; j++) {
            JumpLinearModel.Wall w = rows.get(j);
            double lj = w.eq ? lambda[j] : Math.max(lambda[j], 0.0);
            val += lj * w.bPrime;
            magnitude += Math.abs(lj * w.bPrime);
        }
        for (int q = 0; q < chordCount && rows.size() + q < lambda.length; q++) {
            double lj = Math.max(lambda[rows.size() + q], 0.0);
            val += lj * (-rx.chords.get(q).rhs);
            magnitude += Math.abs(lj * rx.chords.get(q).rhs);
        }
        if (s.freeP0 != null) {
            double hx = s.freeP0.objDevX;
            double hz = s.freeP0.objDevZ;
            for (int j = 0; j < rows.size() && j < lambda.length; j++) {
                JumpLinearModel.Wall w = rows.get(j);
                double lj = w.eq ? lambda[j] : Math.max(lambda[j], 0.0);
                if (w.axis == 0) hx += lj * w.p0coef;
                else hz += lj * w.p0coef;
            }
            double startX = hx >= 0.0 ? hx * s.freeP0.dvHiX : hx * s.freeP0.dvLoX;
            double startZ = hz >= 0.0 ? hz * s.freeP0.dvHiZ : hz * s.freeP0.dvLoZ;
            val += startX + startZ;
            magnitude += Math.abs(startX) + Math.abs(startZ);
        }
        if (iv.anyFree) {
            double allowance = impulseAllowance(s, iv, cx, cz, rows, rx.boxStart, lambda);
            val += allowance;
            magnitude += allowance;
        }
        magnitudeOut[0] = magnitude;
        return val;
    }

    private static final class GateCase {
        final int tick;
        final int axis;
        final byte natural;
        final JumpLinearModel.Wall[] rows;
        final double share;

        GateCase(int tick, int axis, byte natural, JumpLinearModel.Wall[] rows, double share) {
            this.tick = tick;
            this.axis = axis;
            this.natural = natural;
            this.rows = rows;
            this.share = share;
        }
    }

    private static boolean probeExcludes(GateProbe probe, JumpLinearModel.Wall[] rows) {
        if (rows == null) return false;
        for (JumpLinearModel.Wall row : rows) {
            if (!probe.excludes(row)) return false;
        }
        return true;
    }

    private static boolean resolveExcludes(Search s, Node nd, Intervals iv, JumpLinearModel lin,
                                           SineTableGeometry.RangeInfo[] ri, double[] cx, double[] cz,
                                           List<JumpLinearModel.Wall> specWalls, GateProbe probe,
                                           JumpLinearModel.Wall[] rows) {
        if (rows == null) return false;
        for (JumpLinearModel.Wall row : rows) {
            if (row == null) return false;
            if (probe.excludes(row)) continue;
            Relaxation rx = relax(s, nd, iv, lin, ri, cx, cz, specWalls, row);
            if (rx.oc.result == null) return false;
            double val = relaxedValue(s, nd, iv, cx, cz, rx, rx.oc.result.gx, rx.oc.result.gz,
                    rx.oc.result.lambda, rx.chords.size(), new double[s.n], new double[1]);
            if (val + (s.max ? rx.cp : -rx.cp) > s.incScore + CERT_EPS) return false;
        }
        return true;
    }

    private static void dropUnresolved(Search s, Node nd) {
        s.unresolved++;
        s.stuckScore = Math.max(s.stuckScore, nd.score);
    }

    private static double relaxationFloor(Search s, double[] cx, double[] cz, double[] mMagB) {
        double floor = 0.0;
        for (int t = 0; t < s.n; t++) floor -= mMagB[t] * StrictMath.hypot(cx[t], cz[t]);
        if (s.freeP0 != null) {
            double hx = s.freeP0.objDevX;
            double hz = s.freeP0.objDevZ;
            floor += hx >= 0.0 ? hx * s.freeP0.dvLoX : hx * s.freeP0.dvHiX;
            floor += hz >= 0.0 ? hz * s.freeP0.dvLoZ : hz * s.freeP0.dvHiZ;
        }
        return floor;
    }

    private static JumpLinearModel.Wall boxRow(int n, int axis, int t, double sign, double bound, String name) {
        double[] coef = new double[n];
        coef[t] = sign;
        return new JumpLinearModel.Wall(axis, coef, bound, false, name, 0.0);
    }

    private static void addBoxRow(List<JumpLinearModel.Wall> rows, List<JumpLinearModel.Wall> kernelRows, int n,
                                  int axis, int t, double sign, double bound, double reach, String name) {
        JumpLinearModel.Wall row = boxRow(n, axis, t, sign, bound, name);
        rows.add(row);
        kernelRows.add(reach > 0.0 ? boxRow(n, axis, t, sign, bound + reach, name) : row);
    }

    private static double impulseReach(Search s, Intervals iv, int t, double ax, double az) {
        if (!s.perAxis) return iv.freeX[t] ? s.thr * StrictMath.hypot(ax, az) : 0.0;
        return (iv.freeX[t] ? s.thr * Math.abs(ax) : 0.0) + (iv.freeZ[t] ? s.thr * Math.abs(az) : 0.0);
    }

    private static double impulseRadius(Search s, Intervals iv, int t) {
        if (s.perAxis && iv.freeX[t] && iv.freeZ[t]) return s.thr * StrictMath.sqrt(2.0);
        return iv.freeX[t] || iv.freeZ[t] ? s.thr : 0.0;
    }

    private static double impulseAllowance(Search s, Intervals iv, double[] cx, double[] cz,
                                           List<JumpLinearModel.Wall> rows, int trajectoryRows, double[] lambda) {
        double[] tx = new double[s.n];
        double[] tz = new double[s.n];
        trajectoryCostates(s, cx, cz, rows, trajectoryRows, lambda, tx, tz);
        double allowance = 0.0;
        for (int t = 0; t < s.n; t++) allowance += impulseReach(s, iv, t, tx[t], tz[t]);
        return allowance;
    }

    private static void trajectoryCostates(Search s, double[] cx, double[] cz, List<JumpLinearModel.Wall> rows,
                                           int trajectoryRows, double[] lambda, double[] tx, double[] tz) {
        System.arraycopy(cx, 0, tx, 0, s.n);
        System.arraycopy(cz, 0, tz, 0, s.n);
        for (int j = 0; j < trajectoryRows && j < lambda.length; j++) {
            JumpLinearModel.Wall w = rows.get(j);
            double lj = w.eq ? lambda[j] : Math.max(lambda[j], 0.0);
            if (lj == 0.0) continue;
            if (w.coefX != null) for (int t = 0; t < w.coefX.length && t < s.n; t++) tx[t] -= lj * w.coefX[t];
            if (w.coefZ != null) for (int t = 0; t < w.coefZ.length && t < s.n; t++) tz[t] -= lj * w.coefZ[t];
        }
    }

    private static Node settleGates(Search s, Node nd, Intervals iv, JumpLinearModel lin,
                                    SineTableGeometry.RangeInfo[] ri, double[] cx, double[] cz,
                                    List<JumpLinearModel.Wall> specWalls,
                                    List<JumpLinearModel.Wall> rows, int trajectoryRows, double[] lambda,
                                    double[] gxv, double[] gzv, double[] supports, double dualValue,
                                    ForwardPath decPath, boolean[] decZx, boolean[] decZz) {
        double[] tx = new double[s.n];
        double[] tz = new double[s.n];
        trajectoryCostates(s, cx, cz, rows, trajectoryRows, lambda, tx, tz);
        double[] lo = new double[s.n];
        double[] hi = new double[s.n];
        double firstStep = 1.0e-3;
        for (int t = 0; t < s.n; t++) {
            lo[t] = loDeg(nd, t);
            hi[t] = hiDeg(nd, t);
            firstStep = Math.max(firstStep, Math.max(Math.abs(cx[t]), Math.abs(cz[t])));
        }
        GateProbe probe = new GateProbe(s.geom, (t, ax, az) -> impulseReach(s, iv, t, ax, az), lo, hi, gxv, gzv,
                tx, tz, supports, dualValue, s.incScore + CERT_EPS, firstStep);
        double sector = s.thr / StrictMath.sqrt(2.0);
        List<GateCase> cases = new ArrayList<GateCase>();
        for (int t = 1; t < s.n; t++) {
            if (s.perAxis) {
                for (int axis = 0; axis < 2; axis++) {
                    if (!(axis == 0 ? iv.freeX[t] : iv.freeZ[t])) continue;
                    double d = axis == 0 ? iv.slackDx[t] : iv.slackDz[t];
                    double v = axis == 0 ? decPath.velX[t] : decPath.velZ[t];
                    byte natural = (axis == 0 ? decZx[t] : decZz[t]) ? ZERO : (v >= 0.0 ? POS : NEG);
                    JumpLinearModel.Wall[] exclusion = null;
                    if (natural == ZERO) {
                        double b = s.thr - d;
                        if (b > 1.0e-12) {
                            exclusion = new JumpLinearModel.Wall[]{lin.keepAliveWall(axis, t, b, true),
                                    lin.keepAliveWall(axis, t, b, false)};
                        }
                    } else {
                        exclusion = new JumpLinearModel.Wall[]{
                                lin.keepAliveWall(axis, t, -(s.thr + d), natural == NEG)};
                    }
                    cases.add(new GateCase(t, axis, natural, exclusion, s.thr * Math.abs(axis == 0 ? tx[t] : tz[t])));
                }
            } else if (iv.effX[t] == FREE) {
                double vx = decPath.velX[t];
                double vz = decPath.velZ[t];
                byte natural;
                JumpLinearModel.Wall[] exclusion = null;
                if (decZx[t]) {
                    natural = ZERO;
                    double bx = sector - iv.slackDx[t];
                    double bz = sector - iv.slackDz[t];
                    if (bx > 1.0e-12 && bz > 1.0e-12) {
                        exclusion = new JumpLinearModel.Wall[]{lin.keepAliveWall(0, t, bx, true),
                                lin.keepAliveWall(0, t, bx, false), lin.keepAliveWall(1, t, bz, true),
                                lin.keepAliveWall(1, t, bz, false)};
                    }
                } else if (Math.abs(vx) >= Math.abs(vz)) {
                    natural = vx >= 0.0 ? SECTOR_XP : SECTOR_XN;
                    exclusion = new JumpLinearModel.Wall[]{
                            lin.keepAliveWall(0, t, -(s.thr + iv.slackDx[t]), vx < 0.0)};
                } else {
                    natural = vz >= 0.0 ? SECTOR_ZP : SECTOR_ZN;
                    exclusion = new JumpLinearModel.Wall[]{
                            lin.keepAliveWall(1, t, -(s.thr + iv.slackDz[t]), vz < 0.0)};
                }
                cases.add(new GateCase(t, 0, natural, exclusion, s.thr * StrictMath.hypot(tx[t], tz[t])));
            }
        }
        List<GateCase> settled = new ArrayList<GateCase>();
        List<GateCase> open = new ArrayList<GateCase>();
        for (GateCase c : cases) {
            if (probeExcludes(probe, c.rows)) settled.add(c);
            else open.add(c);
        }
        if (s.cfg.resolveProbes && !open.isEmpty()) {
            if (!s.resolveDeadlineSet) {
                s.resolveDeadlineSet = true;
                if (s.cfg.deadlineNanos != 0L) {
                    long now = SolveClock.nanoTime();
                    s.resolveDeadline = now + (long) (RESOLVE_SHARE * (s.cfg.deadlineNanos - now));
                }
            }
            open.sort((a, b) -> Double.compare(b.share, a.share));
            for (GateCase c : open) {
                if (s.resolveStopped()) break;
                if (resolveExcludes(s, nd, iv, lin, ri, cx, cz, specWalls, probe, c.rows)) settled.add(c);
            }
        }
        if (settled.isEmpty()) return null;
        byte[] ngx = nd.gx.clone();
        byte[] ngz = s.perAxis ? nd.gz.clone() : null;
        for (GateCase c : settled) {
            if (c.axis == 0) ngx[c.tick] = c.natural;
            else ngz[c.tick] = c.natural;
        }
        return new Node(s.nextId++, nd.iLo, nd.iHi, ri, ngx, ngz, nd.depth, nd.score);
    }

    private static void addGateRows(Search s, Node nd, Intervals iv, JumpLinearModel lin,
                                    List<JumpLinearModel.Wall> rows) {
        double sector = s.thr / StrictMath.sqrt(2.0);
        for (int t = 1; t < s.n; t++) {
            if (s.perAxis) {
                addAxisGateRows(s, lin, rows, 0, t, iv.effX[t], nd.gx[t], iv.slackDx[t]);
                addAxisGateRows(s, lin, rows, 1, t, iv.effZ[t], nd.gz[t], iv.slackDz[t]);
            } else {
                byte st = iv.effX[t];
                byte fixed = nd.gx[t];
                if (st == ZERO) {
                    double b = s.thr + iv.slackDx[t];
                    addPair(lin, rows, 0, t, b);
                    b = s.thr + iv.slackDz[t];
                    addPair(lin, rows, 1, t, b);
                } else if (fixed == SECTOR_XP || fixed == SECTOR_XN) {
                    double b = sector - iv.slackDx[t];
                    if (b > 1.0e-12) {
                        JumpLinearModel.Wall w = lin.keepAliveWall(0, t, b, fixed == SECTOR_XP);
                        if (w != null) rows.add(w);
                    }
                } else if (fixed == SECTOR_ZP || fixed == SECTOR_ZN) {
                    double b = sector - iv.slackDz[t];
                    if (b > 1.0e-12) {
                        JumpLinearModel.Wall w = lin.keepAliveWall(1, t, b, fixed == SECTOR_ZP);
                        if (w != null) rows.add(w);
                    }
                }
            }
        }
    }

    private static void addAxisGateRows(Search s, JumpLinearModel lin,
                                        List<JumpLinearModel.Wall> rows, int axis, int t, byte st,
                                        byte fixed, double d) {
        if (st == ZERO) {
            addPair(lin, rows, axis, t, s.thr + d);
        } else if (fixed == POS || fixed == NEG) {
            double b = s.thr - d;
            if (b > 1.0e-12) {
                JumpLinearModel.Wall w = lin.keepAliveWall(axis, t, b, fixed == POS);
                if (w != null) rows.add(w);
            }
        }
    }

    private static void addPair(JumpLinearModel lin, List<JumpLinearModel.Wall> rows, int axis, int t, double b) {
        JumpLinearModel.Wall loW = lin.keepAliveWall(axis, t, -b, true);
        JumpLinearModel.Wall hiW = lin.keepAliveWall(axis, t, -b, false);
        if (loW != null) rows.add(loW);
        if (hiW != null) rows.add(hiW);
    }

    private static boolean flipInteriorTicks(Search s, long nodeId, double[] ux, double[] uz) {
        boolean any = false;
        for (int t = 0; t < s.n; t++) {
            if (!s.geom.hasInput(t)) continue;
            double radius = s.geom.radiusUpper(t);
            if (radius <= 0.0) continue;
            double fill = Math.min(1.0, StrictMath.hypot(ux[t], uz[t]) / radius);
            double chance = 0.5 * (1.0 - fill);
            if (chance < ROUNDING_MIN_CHANCE) continue;
            if (unitDraw(nodeId ^ s.seedMix, t) < chance) {
                ux[t] = -ux[t];
                uz[t] = -uz[t];
                any = true;
            }
        }
        return any;
    }

    private static double unitDraw(long nodeId, int tick) {
        long h = nodeId * 0x9E3779B97F4A7C15L + (tick + 1) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * (1.0 / 9007199254740992.0);
    }

    private static void alignWithCostate(int n, double[] gx, double[] gz, double[] ux, double[] uz) {
        for (int t = 0; t < n; t++) {
            double costate = StrictMath.hypot(gx[t], gz[t]);
            if (costate <= 0.0) continue;
            double length = StrictMath.hypot(ux[t], uz[t]);
            ux[t] = length * gx[t] / costate;
            uz[t] = length * gz[t] / costate;
        }
    }

    private static double[] decode(Search s, Node nd, JumpLinearModel lin, double[] ux, double[] uz) {
        double[] yaws = new double[s.n];
        double last = 0.0;
        for (int t = 0; t < s.n; t++) {
            double nx = ux[t];
            double nz = uz[t];
            double norm = StrictMath.hypot(nx, nz);
            double y;
            boolean full = nd.iLo[t] == FULL;
            if (!s.geom.hasInput(t) || norm < 1.0e-12) {
                y = full ? last : 0.5 * (loDeg(nd, t) + hiDeg(nd, t));
            } else {
                y = lin.recoverYawDeg(t, nx, nz);
                if (!full) {
                    double loD = loDeg(nd, t);
                    double hiD = hiDeg(nd, t);
                    double mid = 0.5 * (loD + hiD);
                    double rel = y + 360.0 * Math.round((mid - y) / 360.0);
                    if (rel < loD) rel = loD;
                    if (rel > hiD) rel = hiD;
                    y = Angles.wrap(rel);
                }
            }
            yaws[t] = y;
            last = y;
        }
        if (s.ties != null) {
            double[] folded = s.ties.expand(s.ties.reduce(yaws));
            return s.order != null ? s.order.project(folded) : folded;
        }
        if (s.order != null) yaws = s.order.project(yaws);
        double[] snapped = latticeSnap(s, yaws, ux, uz);
        double[] out = snapped != null ? snapped : yaws;
        return s.order != null ? s.order.project(out) : out;
    }

    private static double[] latticeSnap(Search s, double[] yaws, double[] ux, double[] uz) {
        int n = s.n;
        float[][] cands = new float[n][];
        int[] picks = new int[n];
        double[] u = new double[2];
        for (int t = 0; t < n; t++) {
            if (!s.geom.hasInput(t)) {
                cands[t] = new float[]{(float) Angles.wrap(yaws[t])};
                continue;
            }
            float[] reps = leafCandidates(s, t, yaws[t], yaws[t]);
            if (reps.length == 0) {
                cands[t] = new float[]{(float) Angles.wrap(yaws[t])};
                continue;
            }
            double nx = ux[t];
            double nz = uz[t];
            float pick = reps[0];
            if (StrictMath.hypot(nx, nz) < 1.0e-12) {
                double bestD = Double.POSITIVE_INFINITY;
                for (float rep : reps) {
                    double d = Math.abs(Angles.wrapDelta((double) rep - yaws[t]));
                    if (d < bestD) {
                        bestD = d;
                        pick = rep;
                    }
                }
            } else {
                double best = Double.NEGATIVE_INFINITY;
                for (float rep : reps) {
                    s.geom.exactU(t, rep, u);
                    double dot = nx * u[0] + nz * u[1];
                    if (dot > best) {
                        best = dot;
                        pick = rep;
                    }
                }
            }
            cands[t] = new float[]{pick};
        }
        return realizeCombo(s, cands, picks);
    }

    private static ForwardPath replayCandidate(Search s, double[] yaws, double px, double pz, boolean allowPolish) {
        JumpPhysicsInputs scRep = s.sc.pinnedAt(px, pz);
        double[] gf = scRep.toGameFacings(yaws);
        ForwardPath path = s.exact.forward(scRep, gf);
        double viol = s.compiled.maxViolation(gf, path);
        double obj = s.spec.objective.evaluate(path);
        long acceptedAs = -1L;
        if (viol == 0.0) {
            long before = s.incVersion;
            acceptIncumbent(s, yaws, px, pz, obj);
            if (s.incVersion != before) acceptedAs = s.incVersion;
        } else if (viol < s.bestInfeasViol) {
            s.bestInfeasViol = viol;
            s.bestInfeasYaws = yaws.clone();
        }
        if (allowPolish && s.polishCalls < s.cfg.polishCap
                && (viol == 0.0 ? s.cfg.mode == Mode.OPTIMIZE : viol < POLISH_VIOL_CAP)) {
            s.polishCalls++;
            polishFrom(s, yaws, px, pz);
            if (acceptedAs == s.incVersion) s.polishedVersion = acceptedAs;
        }
        return path;
    }

    private static void polishFrom(Search s, double[] yaws, double px, double pz) {
        FoldReplayDriver.Params p = new FoldReplayDriver.Params();
        p.cancel = s.cfg.cancel;
        p.deadlineNanos = s.cfg.deadlineNanos;
        p.objectiveRounds = s.cfg.mode == Mode.OPTIMIZE ? 8 : 0;
        FoldReplayDriver.Result pr = FoldReplayDriver.polishFromAnchor(s.exact, s.spec, yaws, px, pz, p);
        FoldReplayDriver.Round b = pr.best;
        if (b == null) return;
        if (b.feasible()) {
            long before = s.incVersion;
            acceptIncumbent(s, b.yawsDeg, b.px, b.pz, b.objective);
            if (s.incVersion != before) s.polishedVersion = s.incVersion;
        } else if (b.maxViolation < s.bestInfeasViol) {
            s.bestInfeasViol = b.maxViolation;
            s.bestInfeasYaws = b.yawsDeg.clone();
        }
    }

    private static void acceptIncumbent(Search s, double[] yaws, double px, double pz, double obj) {
        double score = s.max ? obj : -obj;
        if (score > s.incScore) {
            s.incScore = score;
            s.incYaws = yaws.clone();
            s.incPx = px;
            s.incPz = pz;
            s.incObj = obj;
            s.incVersion++;
        }
    }

    private static void argmaxSweep(Search s) {
        if (s.incYaws == null || s.ties != null) return;
        int window = s.exact.sine262() ? 4 : 64;
        double[] yaws = s.incYaws.clone();
        JumpPhysicsInputs scRep = s.sc.pinnedAt(s.incPx, s.incPz);
        double[] gf = scRep.toGameFacings(yaws);
        ForwardPath path = s.exact.forward(scRep, gf);
        double bestObj = s.spec.objective.evaluate(path);
        double sense = s.max ? 1.0 : -1.0;
        boolean any = false;
        for (int pass = 0; pass < 3 && !s.stopped(); pass++) {
            boolean improved = false;
            for (int t = 0; t < s.n; t++) {
                if (s.stopped()) break;
                if (!s.geom.hasInput(t)) continue;
                double center = yaws[t];
                double halfDeg = window / SineTableGeometry.IDX_PER_DEG;
                float[] reps = leafCandidates(s, t, center - halfDeg, center + halfDeg);
                double bestCand = Double.NaN;
                double tickBest = bestObj;
                double keep = yaws[t];
                for (float rep : reps) {
                    double cand = Angles.wrap((double) rep);
                    if (cand == keep) continue;
                    yaws[t] = cand;
                    double seedPrev = t > 0 ? yaws[t - 1] : (double) scRep.startYaw;
                    float seedEnt = t > 0 ? (float) gf[t - 1] : scRep.startYaw;
                    scRep.toGameFacingsInto(yaws, t, s.n, gf, seedEnt, seedPrev);
                    s.exact.stepRange(scRep, gf, t, path);
                    double o = s.spec.objective.evaluate(path);
                    if (sense * (o - tickBest) > 0.0 && s.compiled.maxViolation(gf, path) == 0.0) {
                        tickBest = o;
                        bestCand = cand;
                    }
                    yaws[t] = keep;
                }
                if (!Double.isNaN(bestCand)) {
                    yaws[t] = bestCand;
                    bestObj = tickBest;
                    improved = true;
                    any = true;
                }
                double seedPrev = t > 0 ? yaws[t - 1] : (double) scRep.startYaw;
                float seedEnt = t > 0 ? (float) gf[t - 1] : scRep.startYaw;
                scRep.toGameFacingsInto(yaws, t, s.n, gf, seedEnt, seedPrev);
                s.exact.stepRange(scRep, gf, t, path);
            }
            if (!improved) break;
        }
        if (any) {
            double v = s.compiled.maxViolation(gf, path);
            if (v == 0.0) acceptIncumbent(s, yaws, s.incPx, s.incPz, bestObj);
        }
    }

    private static final int LEAF_DFS_CAP = 500000;
    private static final double LEAF_REARRANGE = 1.0e-10;

    private static final class LeafState {
        float[][] cands;
        YawOrder yawOrder;
        double[][] scores;
        double[][] uxs;
        double[][] uzs;
        double[] suffix;
        JumpLinearModel.Wall[] walls;
        int[] wallAxis;
        double[][] wallCoefAt;
        int[][] nzWallIdx;
        double[][] nzWallCoef;
        byte[][] nzWallAxis;
        double[] wallRhs;
        double[][] wallSuffixMin;
        double[][] wallSuffixAt;
        int[][] order;
        int[] pick;
        int[] bestPick;
        double cutoff = Double.NEGATIVE_INFINITY;
        double bestVal = Double.NEGATIVE_INFINITY;
        long steps;
    }

    private static boolean leafClose(Search s, Node nd, JumpLinearModel lin, double[] cx, double[] cz,
                                     List<JumpLinearModel.Wall> rows, double px, double pz, boolean closeBound) {
        LeafState st = new LeafState();
        st.yawOrder = s.order;
        int n = s.n;
        float[][] cands = new float[n][];
        st.cands = cands;
        st.scores = new double[n][];
        st.uxs = new double[n][];
        st.uzs = new double[n][];
        double[] u = new double[2];
        for (int t = 0; t < n; t++) {
            if (!s.geom.hasInput(t)) {
                double mid = nd.iLo[t] == FULL ? 0.0 : 0.5 * (loDeg(nd, t) + hiDeg(nd, t));
                cands[t] = new float[]{(float) Angles.wrap(mid)};
                st.scores[t] = new double[]{0.0};
                st.uxs[t] = new double[]{0.0};
                st.uzs[t] = new double[]{0.0};
                continue;
            }
            cands[t] = leafCandidates(s, t, loDeg(nd, t), hiDeg(nd, t));
            int m = cands[t].length;
            st.scores[t] = new double[m];
            st.uxs[t] = new double[m];
            st.uzs[t] = new double[m];
            for (int i = 0; i < m; i++) {
                s.geom.exactU(t, cands[t][i], u);
                st.uxs[t][i] = u[0];
                st.uzs[t][i] = u[1];
                st.scores[t][i] = cx[t] * u[0] + cz[t] * u[1];
            }
        }
        List<JumpLinearModel.Wall> kept = new ArrayList<JumpLinearModel.Wall>();
        for (JumpLinearModel.Wall w : rows) {
            if (w.eq) return false;
            kept.add(w);
        }
        int mw = kept.size();
        st.walls = kept.toArray(new JumpLinearModel.Wall[0]);
        st.wallAxis = new int[mw];
        st.wallCoefAt = new double[n][mw];
        st.wallRhs = new double[mw];
        st.wallSuffixMin = new double[mw][n + 1];
        st.wallSuffixAt = new double[n + 1][mw];
        double dvx = px - s.refPx;
        double dvz = pz - s.refPz;
        for (int j = 0; j < mw; j++) {
            JumpLinearModel.Wall w = st.walls[j];
            st.wallAxis[j] = w.axis;
            double p0shift = w.p0coef * (w.axis == 0 ? dvx : dvz);
            st.wallRhs[j] = w.bPrime + p0shift + LEAF_REARRANGE;
            for (int t = n - 1; t >= 0; t--) {
                double c = t < w.coef.length ? w.coef[t] : 0.0;
                st.wallCoefAt[t][j] = c;
                double mn = Double.POSITIVE_INFINITY;
                double[] uv = w.axis == 0 ? st.uxs[t] : st.uzs[t];
                for (double v : uv) {
                    double term = c * v;
                    if (term < mn) mn = term;
                }
                double sm = st.wallSuffixMin[j][t + 1] + (c == 0.0 ? 0.0 : mn);
                st.wallSuffixMin[j][t] = sm;
                st.wallSuffixAt[t][j] = sm;
            }
        }
        st.nzWallIdx = new int[n][];
        st.nzWallCoef = new double[n][];
        st.nzWallAxis = new byte[n][];
        for (int t = 0; t < n; t++) {
            int cnt = 0;
            double[] ct = st.wallCoefAt[t];
            for (int j = 0; j < mw; j++) if (ct[j] != 0.0) cnt++;
            int[] idx = new int[cnt];
            double[] coef = new double[cnt];
            byte[] ax = new byte[cnt];
            int k = 0;
            for (int j = 0; j < mw; j++) {
                if (ct[j] != 0.0) {
                    idx[k] = j;
                    coef[k] = ct[j];
                    ax[k] = (byte) st.wallAxis[j];
                    k++;
                }
            }
            st.nzWallIdx[t] = idx;
            st.nzWallCoef[t] = coef;
            st.nzWallAxis[t] = ax;
        }
        st.suffix = new double[n + 1];
        for (int t = n - 1; t >= 0; t--) {
            double best = Double.NEGATIVE_INFINITY;
            for (double v : st.scores[t]) if (v > best) best = v;
            st.suffix[t] = st.suffix[t + 1] + best;
        }
        st.pick = new int[n];
        st.bestPick = new int[n];
        st.order = new int[n][];
        for (int t = 0; t < n; t++) {
            final double[] sc = st.scores[t];
            Integer[] ord = new Integer[sc.length];
            for (int i = 0; i < ord.length; i++) ord[i] = i;
            Arrays.sort(ord, (x, y) -> {
                if (sc[x] != sc[y]) return sc[x] > sc[y] ? -1 : 1;
                return Integer.compare(x, y);
            });
            st.order[t] = new int[ord.length];
            for (int i = 0; i < ord.length; i++) st.order[t][i] = ord[i];
        }
        double cp = lin.objectiveConst(s.spec.objective);
        if (closeBound && s.incYaws != null) {
            st.cutoff = s.incScore - (s.max ? cp : -cp) - LEAF_REARRANGE;
        }
        boolean rootFeasible = true;
        double[] ws0 = st.wallSuffixAt[0];
        for (int j = 0; j < mw; j++) {
            if (ws0[j] > st.wallRhs[j]) {
                rootFeasible = false;
                break;
            }
        }
        if (rootFeasible) leafDfs(s, st, 0, 0.0, new double[n + 1][mw]);
        if (st.steps >= LEAF_DFS_CAP) return false;
        double effBest = st.bestVal > st.cutoff ? st.bestVal : st.cutoff;
        double latticeBound = effBest + (s.max ? cp : -cp) + LEAF_REARRANGE;
        if (st.bestVal > Double.NEGATIVE_INFINITY) {
            double[] yaws = realizeCombo(s, cands, st.bestPick);
            if (yaws != null) {
                if (SolverTrace.on()) {
                    JumpPhysicsInputs scRep = s.sc.pinnedAt(px, pz);
                    double[] gf = scRep.toGameFacings(yaws);
                    ForwardPath rp = s.exact.forward(scRep, gf);
                    double rv = s.compiled.maxViolation(gf, rp);
                    double ro = s.spec.objective.evaluate(rp);
                    double cpv = lin.objectiveConst(s.spec.objective);
                    SolverTrace.log("CERT", "leaf argmax lin=%.12f replayObj=%.12f viol=%.3e",
                            st.bestVal + (s.max ? cpv : -cpv), ro, rv);
                }
                replayCandidate(s, yaws, px, pz, false);
            } else if (SolverTrace.on()) {
                SolverTrace.log("CERT", "leaf argmax unrealizable lin=%.12f", st.bestVal);
            }
        }
        if (!closeBound) return false;
        double closed = Math.min(nd.score, latticeBound);
        if (closed <= s.incScore + CERT_EPS) return true;
        if (s.incYaws == null) s.unresolved++;
        nd.score = closed;
        s.stuckScore = Math.max(s.stuckScore, closed);
        if (SolverTrace.on()) {
            SolverTrace.log("CERT", "leaf open node=%d lattice=%.9f inc=%.9f", nd.id, closed, s.incScore);
        }
        return true;
    }

    private static double[] realizeCombo(Search s, float[][] cands, int[] picks) {
        int n = s.n;
        double[] yaws = new double[n];
        float entity = s.sc.startYaw;
        double prevAbs = (double) s.sc.startYaw;
        boolean modern = s.exact.modern();
        boolean s262 = s.exact.sine262();
        for (int t = 0; t < n; t++) {
            float target = cands[t][picks[t]];
            boolean locked = s.sc.yawLockedPerTick != null && t < s.sc.yawLockedPerTick.length
                    && s.sc.yawLockedPerTick[t];
            long want = FacingLattice.jointCellId(target, modern, s262, BucketWalk.boostTick(s.exact, s.sc, t));
            boolean landed = false;
            double base = Angles.wrap((double) target);
            for (int k = 0; k <= 8 && !landed; k++) {
                for (int sgn = k == 0 ? 1 : -1; sgn <= 1; sgn += 2) {
                    double cand = base + sgn * k * (double) Math.ulp(target);
                    float ent;
                    if (locked) {
                        ent = s.sc.lockedFacing(t, cand);
                    } else {
                        double delta = Angles.wrapDelta(cand - prevAbs);
                        ent = entity + (float) delta;
                    }
                    long got = FacingLattice.jointCellId(ent, modern, s262, BucketWalk.boostTick(s.exact, s.sc, t));
                    if (got == want) {
                        yaws[t] = cand;
                        entity = ent;
                        prevAbs = cand;
                        landed = true;
                        break;
                    }
                    if (k == 0) break;
                }
            }
            if (!landed) return null;
        }
        return yaws;
    }

    private static void leafDfs(Search s, LeafState st, int t, double prefix, double[][] wallPref) {
        if (st.steps >= LEAF_DFS_CAP) return;
        int mw = st.walls.length;
        if ((st.steps & 4095L) == 0L) {
            SolveClock.charge(SolveClock.LEAF, 4096L * (mw + 2));
            if (s.stopped()) {
                st.steps = LEAF_DFS_CAP;
                return;
            }
        }
        st.steps++;
        int n = st.scores.length;
        if (t == n) {
            double lim = st.bestVal > st.cutoff ? st.bestVal : st.cutoff;
            if (prefix > lim) {
                st.bestVal = prefix;
                System.arraycopy(st.pick, 0, st.bestPick, 0, n);
            }
            return;
        }
        double lim = st.bestVal > st.cutoff ? st.bestVal : st.cutoff;
        if (prefix + st.suffix[t] <= lim) return;
        double[] wp = wallPref[t];
        double[] wpNext = wallPref[t + 1];
        if (mw > 0) System.arraycopy(wp, 0, wpNext, 0, mw);
        int[] order = st.order[t];
        int[] nzIdx = st.nzWallIdx[t];
        double[] nzCoef = st.nzWallCoef[t];
        byte[] nzAx = st.nzWallAxis[t];
        int nzLen = nzIdx.length;
        double[] wsNext = st.wallSuffixAt[t + 1];
        double[] wr = st.wallRhs;
        double[] uxt = st.uxs[t];
        double[] uzt = st.uzs[t];
        double[] sct = st.scores[t];
        double nextSuffix = st.suffix[t + 1];
        for (int oi = 0; oi < order.length; oi++) {
            int i = order[oi];
            double nextPref = prefix + sct[i];
            double curLim = st.bestVal > st.cutoff ? st.bestVal : st.cutoff;
            if (nextPref + nextSuffix <= curLim) break;
            if (st.yawOrder != null && !leafOrderOk(st, t, i)) continue;
            double ux = uxt[i];
            double uz = uzt[i];
            boolean ok = true;
            for (int k = 0; k < nzLen; k++) {
                int j = nzIdx[k];
                double v = wp[j] + nzCoef[k] * (nzAx[k] == 0 ? ux : uz);
                if (v + wsNext[j] > wr[j]) {
                    ok = false;
                    break;
                }
                wpNext[j] = v;
            }
            if (!ok) continue;
            st.pick[t] = i;
            leafDfs(s, st, t + 1, nextPref, wallPref);
        }
    }

    private static float[] leafCandidates(Search s, int t, double lo, double hi) {
        double mid = 0.5 * (lo + hi);
        int half = Math.max(1, (int) Math.ceil((hi - lo) * 0.5 * SineTableGeometry.IDX_PER_DEG)
                + SineTableGeometry.SLOP_IDX);
        return BucketWalk.candidates(s.exact, s.sc, t, (float) mid, mid, half);
    }

    private static List<Node> branch(Search s, Node nd, Intervals iv, JumpLinearModel lin,
                                     double[] gxv, double[] gzv, double[] ux, double[] uz,
                                     double[] decoded, ForwardPath decPath, boolean[] decZx, boolean[] decZz) {
        double gmax = 0.0;
        for (int t = 0; t < s.n; t++) gmax = Math.max(gmax, StrictMath.hypot(gxv[t], gzv[t]));
        int gateAxis = -1;
        int gateTick = -1;
        double gateImpact = 0.0;
        for (int t = 1; t < s.n; t++) {
            if (s.perAxis) {
                if (iv.freeX[t]) {
                    double imp = gateImpactOf(s, s.thr, lin, t, 0, decPath);
                    if (imp > gateImpact) {
                        gateImpact = imp;
                        gateAxis = 0;
                        gateTick = t;
                    }
                }
                if (iv.freeZ[t]) {
                    double imp = gateImpactOf(s, s.thr, lin, t, 1, decPath);
                    if (imp > gateImpact) {
                        gateImpact = imp;
                        gateAxis = 1;
                        gateTick = t;
                    }
                }
            } else if (iv.effX[t] == FREE) {
                double imp = gateImpactOf(s, 2.0 * s.thr, lin, t, 0, decPath);
                if (imp > gateImpact) {
                    gateImpact = imp;
                    gateAxis = 0;
                    gateTick = t;
                }
            }
        }
        if (gateTick < 0 && s.order != null) {
            List<Node> ordered = orderSplit(s, nd);
            if (ordered != null) return ordered;
        }
        int arcTick = -1;
        double arcImpact = 0.0;
        if (gateTick < 0) {
            for (int t = 0; t < s.n; t++) {
                if (!s.geom.hasInput(t)) continue;
                double span = s.geom.bucketSpan(loDeg(nd, t), hiDeg(nd, t));
                if (span <= 2 * SineTableGeometry.SLOP_IDX + 2) continue;
                double gnorm = StrictMath.hypot(gxv[t], gzv[t]);
                double unorm = ux != null ? StrictMath.hypot(ux[t], uz[t]) : 0.0;
                double slackFrac = s.geom.radiusUpper(t) > 0.0
                        ? Math.max(0.0, s.geom.radiusUpper(t) - unorm) / s.geom.radiusUpper(t) : 0.0;
                double degen = gmax > 0.0 && gnorm < 1.0e-5 * gmax ? 1.0 : 0.0;
                double widthRad = Math.min(span, 65536.0) * (2.0 * Math.PI / 65536.0);
                double imp = s.geom.radiusUpper(t) * Math.max(gnorm, 1.0e-3 * gmax)
                        * (slackFrac + degen + (1.0 - StrictMath.cos(Math.min(widthRad * 0.5, Math.PI))));
                if (imp > arcImpact) {
                    arcImpact = imp;
                    arcTick = t;
                }
            }
        }
        List<Node> out = new ArrayList<Node>();
        if (gateTick >= 0) {
            if (s.perAxis) {
                byte preferred = POS;
                if (decPath != null) {
                    boolean[] decZero = gateAxis == 0 ? decZx : decZz;
                    double v = gateAxis == 0 ? decPath.velX[gateTick] : decPath.velZ[gateTick];
                    preferred = decZero[gateTick] ? ZERO : (v >= 0.0 ? POS : NEG);
                }
                for (byte st : new byte[]{ZERO, POS, NEG}) {
                    if (st == preferred) continue;
                    addGateChild(s, out, nd, gateAxis, gateTick, st);
                }
                addGateChild(s, out, nd, gateAxis, gateTick, preferred);
            } else {
                byte preferred = SECTOR_XP;
                if (decPath != null) {
                    double vx = decPath.velX[gateTick];
                    double vz = decPath.velZ[gateTick];
                    if (decZx[gateTick]) preferred = ZERO;
                    else if (Math.abs(vx) >= Math.abs(vz)) preferred = vx >= 0.0 ? SECTOR_XP : SECTOR_XN;
                    else preferred = vz >= 0.0 ? SECTOR_ZP : SECTOR_ZN;
                }
                for (byte st : new byte[]{ZERO, SECTOR_XP, SECTOR_XN, SECTOR_ZP, SECTOR_ZN}) {
                    if (st == preferred) continue;
                    addGateChild(s, out, nd, 0, gateTick, st);
                }
                addGateChild(s, out, nd, 0, gateTick, preferred);
            }
            return out;
        }
        if (arcTick < 0) return null;
        if (nd.iLo[arcTick] == FULL) {
            double theta = decoded != null ? decoded[arcTick] : 0.0;
            int a0 = SineTableGeometry.idxOf(theta - 90.0);
            int a1 = SineTableGeometry.idxOf(theta + 90.0);
            int b1 = SineTableGeometry.idxOf(theta + 270.0);
            Node around = childArc(s, nd, arcTick, a0, a1);
            around.holdsDecoded = true;
            out.add(around);
            out.add(childArc(s, nd, arcTick, a1, b1));
        } else {
            int loT = nd.iLo[arcTick];
            int hiT = nd.iHi[arcTick];
            int mid = (loT + hiT) >> 1;
            Node low = childArc(s, nd, arcTick, loT, mid);
            Node high = childArc(s, nd, arcTick, mid + 1, hiT);
            if (decoded != null) {
                int c = SineTableGeometry.idxOf(decoded[arcTick]);
                c += McSineTable.SIZE * (int) Math.round((double) (mid - c) / McSineTable.SIZE);
                if (c <= mid) low.holdsDecoded = true;
                else high.holdsDecoded = true;
            }
            out.add(low);
            out.add(high);
        }
        return out;
    }

    private static void addGateChild(Search s, List<Node> out, Node nd, int gateAxis, int gateTick,
                                     byte st) {
        if (s.perAxis) {
            byte[] ngx = nd.gx.clone();
            byte[] ngz = nd.gz.clone();
            if (gateAxis == 0) ngx[gateTick] = st;
            else ngz[gateTick] = st;
            out.add(new Node(s.nextId++, nd.iLo, nd.iHi, nd.ri, ngx, ngz, nd.depth + 1, nd.score));
        } else {
            byte[] ngx = nd.gx.clone();
            ngx[gateTick] = st;
            out.add(new Node(s.nextId++, nd.iLo, nd.iHi, nd.ri, ngx, null, nd.depth + 1, nd.score));
        }
    }

    private static double gateImpactOf(Search s, double inj, JumpLinearModel lin, int t, int axis,
                                       ForwardPath decPath) {
        double band = 0.0;
        if (decPath != null) {
            double v = axis == 0 ? decPath.velX[t] : decPath.velZ[t];
            double av = Math.abs(v);
            if (av >= 0.25 * s.thr && av <= 4.0 * s.thr) band = 1.0;
            double pv = axis == 0 ? decPath.velX[t - 1] : decPath.velZ[t - 1];
            if (pv * v < 0.0) band = Math.max(band, 1.0);
        }
        double coefScale = Math.abs(lin.coefAxis(axis, t, s.spec.objective.tick));
        return inj * (1.0 + coefScale) * (1.0 + band);
    }

    private static Node childArc(Search s, Node nd, int t, int iLo, int iHi) {
        int[] nlo = nd.iLo.clone();
        int[] nhi = nd.iHi.clone();
        SineTableGeometry.RangeInfo[] nri = nd.ri != null ? nd.ri.clone() : null;
        assignArc(s, nlo, nhi, nri, t, iLo, iHi);
        return new Node(s.nextId++, nlo, nhi, nri, nd.gx, nd.gz, nd.depth + 1, nd.score);
    }

    private static void assignArc(Search s, int[] nlo, int[] nhi, SineTableGeometry.RangeInfo[] nri,
                                  int t, int iLo, int iHi) {
        int v = s.ties != null ? s.ties.varOf(t) : -1;
        if (v >= 0) {
            double loDeg = degCenter(iLo);
            double hiDeg = degCenter(iHi);
            double offT = s.ties.offsetOf(t);
            for (int u = 0; u < s.n; u++) {
                if (s.ties.varOf(u) != v) continue;
                double d = s.ties.offsetOf(u) - offT;
                nlo[u] = SineTableGeometry.idxOf(loDeg + d);
                nhi[u] = SineTableGeometry.idxOf(hiDeg + d);
                if (nri != null) nri[u] = null;
            }
        } else {
            nlo[t] = iLo;
            nhi[t] = iHi;
            if (nri != null) nri[t] = null;
        }
    }

    private static boolean pinnedTick(Search s, int t) {
        return s.ties != null && s.ties.varOf(t) < 0;
    }

    private static long[] orderArc(Search s, int[] lo, int[] hi, int t) {
        if (pinnedTick(s, t)) {
            int i = SineTableGeometry.idxOf(s.ties.pinOf(t));
            return new long[]{i, i};
        }
        if (lo[t] == FULL) return null;
        return new long[]{lo[t], hi[t]};
    }

    private static long alignShift(long[] a, long[] b) {
        double centerDiff = 0.5 * ((a[0] + a[1]) - (b[0] + b[1]));
        return Math.round(centerDiff / McSineTable.SIZE) * (long) McSineTable.SIZE;
    }

    private static boolean wrapIdentity(long[] a, long[] bShifted) {
        long dMin = bShifted[0] - a[1];
        long dMax = bShifted[1] - a[0];
        return dMin > -HALF_TURN_IDX && dMax < HALF_TURN_IDX;
    }

    private static int minTurnIdx(YawOrder.Link l) {
        return (int) Math.floor(l.minTurnDeg * SineTableGeometry.IDX_PER_DEG);
    }

    private static boolean propagateOrder(Search s, Node nd) {
        int[] lo = nd.iLo;
        int[] hi = nd.iHi;
        SineTableGeometry.RangeInfo[] ri = nd.ri;
        boolean cloned = false;
        for (int pass = 0; pass < ORDER_PASSES; pass++) {
            boolean changed = false;
            for (YawOrder.Link l : s.order.links()) {
                if (l.loTick >= s.n || l.hiTick >= s.n) continue;
                long[] a = orderArc(s, lo, hi, l.loTick);
                long[] b = orderArc(s, lo, hi, l.hiTick);
                if (a == null || b == null) continue;
                long shift = alignShift(a, b);
                long[] bs = {b[0] + shift, b[1] + shift};
                if (!wrapIdentity(a, bs)) continue;
                int k = minTurnIdx(l);
                long nbLo = Math.max(bs[0], a[0] + k);
                long naHi = Math.min(a[1], bs[1] - k);
                if (nbLo > bs[1] || naHi < a[0]) return false;
                if (nbLo != bs[0]) {
                    if (pinnedTick(s, l.hiTick)) return false;
                    if (!cloned) {
                        lo = lo.clone();
                        hi = hi.clone();
                        if (ri != null) ri = ri.clone();
                        cloned = true;
                    }
                    assignArc(s, lo, hi, ri, l.hiTick, (int) (nbLo - shift), (int) (bs[1] - shift));
                    changed = true;
                }
                if (naHi != a[1]) {
                    if (pinnedTick(s, l.loTick)) return false;
                    if (!cloned) {
                        lo = lo.clone();
                        hi = hi.clone();
                        if (ri != null) ri = ri.clone();
                        cloned = true;
                    }
                    assignArc(s, lo, hi, ri, l.loTick, (int) a[0], (int) naHi);
                    changed = true;
                }
            }
            if (!changed) break;
        }
        if (cloned) {
            nd.iLo = lo;
            nd.iHi = hi;
            nd.ri = ri;
        }
        return true;
    }

    private static List<Node> orderSplit(Search s, Node nd) {
        YawOrder.Link best = null;
        long bestWidth = 0L;
        long bestShift = 0L;
        long[] bestA = null;
        long[] bestB = null;
        for (YawOrder.Link l : s.order.links()) {
            if (l.loTick >= s.n || l.hiTick >= s.n) continue;
            if (pinnedTick(s, l.loTick) || pinnedTick(s, l.hiTick)) continue;
            int k = minTurnIdx(l);
            if (k < 0) continue;
            long[] a = orderArc(s, nd.iLo, nd.iHi, l.loTick);
            long[] b = orderArc(s, nd.iLo, nd.iHi, l.hiTick);
            if (a == null || b == null) continue;
            long shift = alignShift(a, b);
            long[] bs = {b[0] + shift, b[1] + shift};
            if (!wrapIdentity(a, bs)) continue;
            long aLo = Math.max(a[0], bs[0] - k + 1);
            long width = a[1] - aLo + 1;
            if (width <= 2L * SineTableGeometry.SLOP_IDX + 2L) continue;
            if (width > bestWidth) {
                bestWidth = width;
                best = l;
                bestShift = shift;
                bestA = a;
                bestB = bs;
            }
        }
        if (best == null) return null;
        int k = minTurnIdx(best);
        long aLo = Math.max(bestA[0], bestB[0] - k + 1);
        long m = (aLo + bestA[1]) >> 1;
        List<Node> out = new ArrayList<Node>();
        out.add(orderChild(s, nd, best, bestA[0], m, m + k, bestB[1], bestShift));
        out.add(orderChild(s, nd, best, bestA[0], m, bestB[0], m + k - 1, bestShift));
        if (m + 1 <= bestA[1]) out.add(orderChild(s, nd, best, m + 1, bestA[1], m + k, bestB[1], bestShift));
        if (SolverTrace.on()) {
            SolverTrace.log("CERT", "order split node=%d pair=%d>%d width=%d children=%d", nd.id,
                    best.hiTick, best.loTick, bestWidth, out.size());
        }
        return out;
    }

    private static Node orderChild(Search s, Node nd, YawOrder.Link l, long aLo, long aHi, long bLo, long bHi,
                                   long shift) {
        int[] nlo = nd.iLo.clone();
        int[] nhi = nd.iHi.clone();
        SineTableGeometry.RangeInfo[] nri = nd.ri != null ? nd.ri.clone() : null;
        assignArc(s, nlo, nhi, nri, l.loTick, (int) aLo, (int) aHi);
        assignArc(s, nlo, nhi, nri, l.hiTick, (int) (bLo - shift), (int) (bHi - shift));
        return new Node(s.nextId++, nlo, nhi, nri, nd.gx, nd.gz, nd.depth + 1, nd.score);
    }

    private static boolean leafOrderOk(LeafState st, int t, int i) {
        double cand = st.cands[t][i];
        for (YawOrder.Bound b : st.yawOrder.bounds()) {
            if (b.tick != t) continue;
            double mid = 0.5 * (b.loDeg + b.hiDeg);
            double rel = mid + Angles.wrapDelta(cand - mid);
            if (rel < b.loDeg || rel > b.hiDeg) return false;
        }
        for (YawOrder.Link l : st.yawOrder.links()) {
            if (l.laterTick() != t) continue;
            int other = l.hiTick == t ? l.loTick : l.hiTick;
            if (other >= st.cands.length) continue;
            double o = st.cands[other][st.pick[other]];
            double turn = l.hiTick == t ? Angles.wrap(cand - o - l.minTurnDeg) : Angles.wrap(o - cand - l.minTurnDeg);
            if (turn < 0.0) return false;
        }
        return true;
    }

    private static CostateDualSolver.FreeP0 freeStartTerm(StartBox box, Objective obj) {
        return CostateDualSolver.FreeP0.forObjective(box, obj, FREE_START_SMOOTH);
    }
}
