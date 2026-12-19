package de.legoshi.parkourcalc.core.anglesolver.profile;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.concurrent.SolverThreads;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AttemptSampler {

    public static final int RESERVOIR = 400;
    public static final long SEED = 1234L;
    private static final int PARALLEL_THRESHOLD = 1024;
    private static final int PARALLEL_CHUNKS = 4;

    public static final class Stats {
        public final long attempts;
        public final long landings;
        public final double[][] landed;
        public final double[][] failed;
        public final double[] landedLo;
        public final double[] landedHi;

        Stats(long attempts, long landings, double[][] landed, double[][] failed, double[] landedLo, double[] landedHi) {
            this.attempts = attempts;
            this.landings = landings;
            this.landed = landed;
            this.failed = failed;
            this.landedLo = landedLo;
            this.landedHi = landedHi;
        }

        public double rate() {
            return attempts == 0L ? 0.0 : (double) landings / attempts;
        }
    }

    private AttemptSampler() {
    }

    public static Stats merge(Stats total, Stats chunk) {
        if (total == null) return chunk;
        if (chunk == null || chunk.attempts == 0L) return total;
        int n = chunk.landedLo.length;
        double[] lo = new double[n];
        double[] hi = new double[n];
        for (int t = 0; t < n; t++) {
            if (total.landings == 0L) {
                lo[t] = chunk.landedLo[t];
                hi[t] = chunk.landedHi[t];
            } else if (chunk.landings == 0L) {
                lo[t] = total.landedLo[t];
                hi[t] = total.landedHi[t];
            } else {
                lo[t] = Math.min(total.landedLo[t], chunk.landedLo[t]);
                hi[t] = Math.max(total.landedHi[t], chunk.landedHi[t]);
            }
        }
        double[][] landed = chunk.landed.length > 0 || total.landings == 0L ? chunk.landed : total.landed;
        return new Stats(total.attempts + chunk.attempts, total.landings + chunk.landings, landed, chunk.failed, lo, hi);
    }

    public static Stats sample(ForwardModel model, JumpSpec spec, double[] facing, double[][] errors, int attempts,
                               long seed, AtomicBoolean cancel) {
        JumpPhysicsInputs sc = spec.asScenario();
        int n = sc.numTicks;
        if (attempts <= 0 || (cancel != null && cancel.get())) {
            return new Stats(0L, 0L, new double[0][], new double[0][], new double[n], new double[n]);
        }
        JumpConstraintCompiler.Compiled comp = positionConstraints(spec);

        int varyCount = 0;
        int firstVary = n;
        for (int t = 0; t < n; t++) {
            double[] e = errors != null && t < errors.length ? errors[t] : null;
            if (e != null && e.length > 0) {
                if (firstVary == n) firstVary = t;
                varyCount++;
            }
        }
        int[] varyTicks = new int[varyCount];
        double[][] varyErrors = new double[varyCount][];
        int vi = 0;
        for (int t = firstVary; t < n; t++) {
            double[] e = errors != null && t < errors.length ? errors[t] : null;
            if (e != null && e.length > 0) {
                varyTicks[vi] = t;
                varyErrors[vi] = e;
                vi++;
            }
        }

        double[] baseYaws = new double[n];
        double[] baseGf = new double[n];
        for (int t = 0; t < n; t++) baseYaws[t] = Angles.wrap(facing[t]);
        sc.toGameFacingsInto(baseYaws, 0, n, baseGf, sc.startYaw, (double) sc.startYaw);
        double[] basePx = new double[n + 1];
        double[] basePy = new double[n + 1];
        double[] basePz = new double[n + 1];
        double[] baseVx = new double[n + 1];
        double[] baseVy = new double[n + 1];
        double[] baseVz = new double[n + 1];
        basePx[0] = sc.startPos.x;
        basePy[0] = sc.startPos.y;
        basePz[0] = sc.startPos.z;
        baseVx[0] = sc.initialVelocity.x;
        baseVy[0] = sc.initialVelocity.y;
        baseVz[0] = sc.initialVelocity.z;
        ForwardPath basePath = new ForwardPath(basePx, basePy, basePz, baseVx, baseVy, baseVz);
        model.stepRange(sc, baseGf, 0, basePath);
        float seedEnt = firstVary == 0 ? sc.startYaw : (float) baseGf[firstVary - 1];
        double seedPrev = firstVary == 0 ? (double) sc.startYaw : baseYaws[firstVary - 1];
        boolean constLands = firstVary == n && comp.isFeasible(baseGf, basePath);

        int procs = Math.min(PARALLEL_CHUNKS, SolverThreads.workerCount());
        if (firstVary == n || attempts < PARALLEL_THRESHOLD || procs <= 1) {
            return sampleChunk(model, sc, comp, facing, baseYaws, baseGf, basePath, firstVary, varyTicks, varyErrors,
                    seedEnt, seedPrev, constLands, attempts, seed, cancel);
        }

        final int fv = firstVary;
        int chunks = procs;
        ExecutorService exec = SolverThreads.sharedPool();
        List<Future<Stats>> futures = new ArrayList<Future<Stats>>(chunks);
        for (int c = 0; c < chunks; c++) {
            int from = (int) ((long) attempts * c / chunks);
            int to = (int) ((long) attempts * (c + 1) / chunks);
            int count = to - from;
            long chunkSeed = seed ^ ((c + 1L) * 0x9E3779B97F4A7C15L);
            futures.add(exec.submit(() -> sampleChunk(model, sc, comp, facing, baseYaws, baseGf, basePath, fv,
                    varyTicks, varyErrors, seedEnt, seedPrev, constLands, count, chunkSeed, cancel)));
        }
        Stats[] parts = new Stats[chunks];
        try {
            for (int c = 0; c < chunks; c++) parts[c] = futures.get(c).get();
        } catch (InterruptedException ex) {
            for (Future<Stats> f : futures) f.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        } catch (ExecutionException ex) {
            for (Future<Stats> f : futures) f.cancel(true);
            throw new IllegalStateException(ex.getCause());
        }
        return combineParts(parts, n, seed);
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static Stats sampleChunk(ForwardModel model, JumpPhysicsInputs sc, JumpConstraintCompiler.Compiled comp,
                                     double[] facing, double[] baseYaws, double[] baseGf, ForwardPath basePath,
                                     int firstVary, int[] varyTicks, double[][] varyErrors, float seedEnt,
                                     double seedPrev, boolean constLands, int attempts, long seed,
                                     AtomicBoolean cancel) {
        int n = sc.numTicks;
        long rngState = seed;
        double[] yaws = baseYaws.clone();
        double[] gf = baseGf.clone();
        ForwardPath path = new ForwardPath(
                basePath.posX.clone(), basePath.posY.clone(), basePath.posZ.clone(),
                basePath.velX.clone(), basePath.velY.clone(), basePath.velZ.clone());

        double[][] landedPool = new double[RESERVOIR][];
        double[][] failedPool = new double[RESERVOIR][];
        int landedSeen = 0, failedSeen = 0;
        double[] landedLo = new double[n];
        double[] landedHi = new double[n];
        int varyCount = varyTicks.length;
        for (int i = 0; i < varyCount; i++) {
            int t = varyTicks[i];
            landedLo[t] = Double.POSITIVE_INFINITY;
            landedHi[t] = Double.NEGATIVE_INFINITY;
        }
        long landings = 0L;
        long done = 0L;
        for (int a = 0; a < attempts; a++) {
            if ((a & 63) == 0 && cancel != null && cancel.get()) break;
            done++;
            boolean lands;
            if (firstVary < n) {
                for (int i = 0; i < varyCount; i++) {
                    int t = varyTicks[i];
                    double[] e = varyErrors[i];
                    rngState += 0x9E3779B97F4A7C15L;
                    int idx = (int) (((mix64(rngState) & 0xFFFFFFFFL) * e.length) >>> 32);
                    yaws[t] = Angles.wrap(facing[t] + e[idx]);
                }
                sc.toGameFacingsInto(yaws, firstVary, n, gf, seedEnt, seedPrev);
                model.stepRange(sc, gf, firstVary, path);
                lands = comp.isFeasible(gf, path);
            } else {
                lands = constLands;
            }
            if (lands) {
                landings++;
                for (int i = 0; i < varyCount; i++) {
                    int t = varyTicks[i];
                    double rel = Angles.wrapDelta(yaws[t] - facing[t]);
                    if (rel < landedLo[t]) landedLo[t] = rel;
                    if (rel > landedHi[t]) landedHi[t] = rel;
                }
                rngState += 0x9E3779B97F4A7C15L;
                reservoirFast(landedPool, landedSeen++, yaws, mix64(rngState));
            } else {
                rngState += 0x9E3779B97F4A7C15L;
                reservoirFast(failedPool, failedSeen++, yaws, mix64(rngState));
            }
        }
        if (landings == 0L) {
            java.util.Arrays.fill(landedLo, 0.0);
            java.util.Arrays.fill(landedHi, 0.0);
        }
        return new Stats(done, landings, trim(landedPool, landedSeen), trim(failedPool, failedSeen), landedLo, landedHi);
    }

    private static Stats combineParts(Stats[] parts, int n, long seed) {
        long totalDone = 0L;
        long totalLandings = 0L;
        double[] lo = new double[n];
        double[] hi = new double[n];
        java.util.Arrays.fill(lo, Double.POSITIVE_INFINITY);
        java.util.Arrays.fill(hi, Double.NEGATIVE_INFINITY);
        double[][] landedPool = new double[RESERVOIR][];
        double[][] failedPool = new double[RESERVOIR][];
        int landedSeen = 0;
        int failedSeen = 0;
        Random rng = new Random(seed ^ 0x517CC1B727220A95L);
        for (Stats part : parts) {
            totalDone += part.attempts;
            if (part.landings > 0L) {
                totalLandings += part.landings;
                for (int t = 0; t < n; t++) {
                    if (part.landedLo[t] < lo[t]) lo[t] = part.landedLo[t];
                    if (part.landedHi[t] > hi[t]) hi[t] = part.landedHi[t];
                }
            }
            for (double[] row : part.landed) reservoirDirect(landedPool, landedSeen++, row, rng);
            for (double[] row : part.failed) reservoirDirect(failedPool, failedSeen++, row, rng);
        }
        if (totalLandings == 0L) {
            java.util.Arrays.fill(lo, 0.0);
            java.util.Arrays.fill(hi, 0.0);
        }
        return new Stats(totalDone, totalLandings, trim(landedPool, landedSeen), trim(failedPool, failedSeen), lo, hi);
    }

    public static JumpConstraintCompiler.Compiled positionConstraints(JumpSpec spec) {
        List<JumpConstraint> ineq = new ArrayList<>();
        List<JumpConstraint> eq = new ArrayList<>();
        for (JumpConstraint c : spec.constraints) {
            if (c.mode == JumpConstraint.Mode.F) continue;
            if (c.cmp == JumpConstraint.Cmp.EQ) eq.add(c);
            else ineq.add(c);
        }
        return new JumpConstraintCompiler.Compiled(ineq, eq);
    }

    private static void reservoirFast(double[][] pool, int seen, double[] yaws, long rnd) {
        if (seen < pool.length) {
            pool[seen] = yaws.clone();
            return;
        }
        int slot = (int) (((rnd & 0xFFFFFFFFL) * (seen + 1L)) >>> 32);
        if (slot < pool.length) pool[slot] = yaws.clone();
    }

    private static void reservoirDirect(double[][] pool, int seen, double[] yaws, Random rng) {
        if (seen < pool.length) {
            pool[seen] = yaws;
            return;
        }
        int slot = rng.nextInt(seen + 1);
        if (slot < pool.length) pool[slot] = yaws;
    }

    private static double[][] trim(double[][] pool, int seen) {
        int k = Math.min(seen, pool.length);
        double[][] out = new double[k][];
        System.arraycopy(pool, 0, out, 0, k);
        return out;
    }
}
