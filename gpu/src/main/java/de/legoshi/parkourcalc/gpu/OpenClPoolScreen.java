package de.legoshi.parkourcalc.gpu;

import de.legoshi.parkourcalc.core.anglesolver.noturn.PoolScreenAccelerator;
import de.legoshi.parkourcalc.core.anglesolver.noturn.PoolScreenTables;
import de.legoshi.parkourcalc.core.anglesolver.noturn.SchedulePoolScreen;
import org.jocl.CL;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;
import org.jocl.cl_program;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public final class OpenClPoolScreen implements SchedulePoolScreen {

    public static final class Factory implements PoolScreenAccelerator.Factory {
        @Override
        public SchedulePoolScreen open(PoolScreenTables tables) {
            return new OpenClPoolScreen(tables);
        }

        @Override
        public void warmUp() {
            if (!warmStarted.compareAndSet(false, true)) return;
            Thread t = new Thread(() -> {
                warming = true;
                warmDone = 0;
                try {
                    for (int g : GROUP_BUCKETS) {
                        for (int w : WALL_BUCKETS) {
                            synchronized (LOCK) {
                                if (context == null) context = new OpenClContext();
                                program(w, g);
                            }
                            warmDone++;
                        }
                    }
                } catch (RuntimeException | LinkageError ignored) {
                } finally {
                    warming = false;
                }
            }, "pkc-gpu-warmup");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }

        @Override
        public String describe() {
            OpenClContext c = context;
            if (c == null) return "OpenCL, starts with the next search";
            String name = c.deviceName() + " (OpenCL)";
            if (warming) {
                name += ", compiling the kernels " + warmDone + " of " + (WALL_BUCKETS.length * GROUP_BUCKETS.length);
            }
            return name;
        }

        @Override
        public String toString() {
            return OpenClPoolScreen.stats();
        }
    }

    private static final Object LOCK = new Object();
    private static final int DISK_CHUNK = Integer.getInteger("pkc.gpu.diskChunk", 262144);
    private static final int SCREEN_CHUNK = Integer.getInteger("pkc.gpu.screenChunk", 16384);
    private static final int UNIT_STEPS = 12;
    private static final int UNIT_REFINE = 4;
    private static final int UNIT_LEVELS_FINE = 4;
    private static volatile OpenClContext context;
    private static final java.util.Map<Integer, cl_program> PROGRAMS = new java.util.HashMap<>();
    private static final int[] WALL_BUCKETS = {12, 24, 36};
    private static final int[] GROUP_BUCKETS = {6, 12};
    private static final AtomicBoolean warmStarted = new AtomicBoolean(false);
    private static volatile int warmDone;
    private static volatile boolean warming;
    public static final int MAX_W = 36;
    public static final int MAX_G = 12;
    private static String template;
    private static final AtomicLong batches = new AtomicLong();
    private static final AtomicLong schedules = new AtomicLong();
    private static final AtomicLong screened = new AtomicLong();
    private static final AtomicLong diskNanos = new AtomicLong();
    private static final AtomicLong screenNanos = new AtomicLong();
    private static final AtomicLong hostNanos = new AtomicLong();
    private static final AtomicLong builds = new AtomicLong();
    private static final AtomicLong buildNanos = new AtomicLong();

    private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);

    private final PoolScreenTables t;
    private final cl_kernel diskKernel;
    private final cl_kernel screenKernel;
    private final cl_mem shapeBuf;
    private final cl_mem tabBuf;
    private final cl_mem coefBuf;
    private final cl_mem shiftBuf;
    private final cl_mem groupBuf;
    private final cl_mem objBuf;
    private final cl_mem paramBuf;
    private final cl_mem cosBuf;
    private final cl_mem sinBuf;
    private final int[] countArg = new int[1];
    private final long[] offArg = new long[1];
    private final long[] sizeArg = new long[1];
    private int capacity;
    private cl_mem combosBuf;
    private cl_mem diskViolBuf;
    private cl_mem diskThetaBuf;
    private cl_mem idxBuf;
    private cl_mem sViolBuf;
    private cl_mem sThetaBuf;
    private cl_mem sObjBuf;
    private float[] diskViol;
    private float[] diskTheta;
    private int[] idx;
    private float[] sViol;
    private float[] sTheta;
    private float[] sObj;
    private boolean closed;

    public static String stats() {
        return String.format(Locale.ROOT, "gpu batches=%d schedules=%d screened=%d disk=%.2fs screen=%.2fs host=%.2fs builds=%d build=%.2fs",
                batches.get(), schedules.get(), screened.get(), diskNanos.get() / 1e9, screenNanos.get() / 1e9,
                hostNanos.get() / 1e9, builds.get(), buildNanos.get() / 1e9);
    }

    private static int bucket(int[] buckets, int value) {
        for (int b : buckets) if (value <= b) return b;
        return buckets[buckets.length - 1];
    }

    private static cl_program program(int maxW, int maxG) {
        int key = (maxW << 8) | maxG;
        cl_program program = PROGRAMS.get(key);
        if (program == null) {
            long b0 = System.nanoTime();
            program = context.buildProgram(source(maxW, maxG), "-cl-fast-relaxed-math");
            builds.incrementAndGet();
            buildNanos.addAndGet(System.nanoTime() - b0);
            PROGRAMS.put(key, program);
        }
        return program;
    }

    private static int wallBucket(int kind, int axisX) {
        if (kind == 0) return axisX != 0 ? 0 : 1;
        if (kind == 1) return axisX != 0 ? 2 : 3;
        return 4;
    }

    private OpenClPoolScreen(PoolScreenTables tables) {
        this.t = tables;
        if (tables.walls > MAX_W || tables.groups > MAX_G || tables.freeGroups.length > MAX_G) {
            throw new IllegalArgumentException("problem too wide for the GPU screen: walls=" + tables.walls
                    + " groups=" + tables.groups + " (limits " + MAX_W + " and " + MAX_G + ")");
        }
        int[] wallOrder = new int[tables.walls];
        int[] ends = new int[4];
        int pos = 0;
        for (int b = 0; b < 4; b++) {
            for (int w = 0; w < tables.walls; w++) {
                if (wallBucket(tables.wallKind[w], tables.wallAxisX[w]) == b) wallOrder[pos++] = w;
            }
            ends[b] = pos;
        }
        int usedWalls = pos;
        float[] coefT = new float[Math.max(1, tables.n * usedWalls)];
        float[] shiftSorted = new float[Math.max(1, usedWalls)];
        for (int wi = 0; wi < usedWalls; wi++) {
            int orig = wallOrder[wi];
            shiftSorted[wi] = tables.shift0[orig];
            int srcBase = orig * tables.n;
            for (int s = 0; s < tables.n; s++) {
                coefT[s * usedWalls + wi] = tables.coefW[srcBase + s];
            }
        }
        synchronized (LOCK) {
            if (context == null) context = new OpenClContext();
            cl_program program = program(bucket(WALL_BUCKETS, Math.max(1, usedWalls)),
                    bucket(GROUP_BUCKETS, Math.max(tables.groups, tables.freeGroups.length)));
            diskKernel = CL.clCreateKernel(program, "disk", null);
            screenKernel = CL.clCreateKernel(program, "screen", null);
            int[] shape = new int[16 + MAX_G];
            shape[0] = tables.n;
            shape[1] = usedWalls;
            shape[2] = tables.groups;
            shape[3] = tables.mainGroup;
            shape[4] = tables.freeGroups.length;
            shape[5] = tables.freeGroups.length > 0 ? tables.freeGroups[0] : -1;
            shape[6] = tables.freeGroups.length > 1 ? tables.freeGroups[1] : -1;
            shape[7] = tables.objAxisX ? 1 : 0;
            shape[8] = tables.maximize ? 1 : 0;
            shape[9] = tables.diskGrid;
            shape[10] = Math.max(1, tables.diskCoarseStride);
            shape[11] = Math.max(1, tables.diskMidStride);
            shape[12] = ends[0];
            shape[13] = ends[1];
            shape[14] = ends[2];
            shape[15] = ends[3];
            for (int i = 0; i < tables.freeGroups.length; i++) shape[16 + i] = tables.freeGroups[i];
            shapeBuf = ints(shape);
            tabBuf = floats(tables.tab);
            coefBuf = floats(coefT);
            shiftBuf = floats(shiftSorted);
            groupBuf = ints(tables.groupOf);
            objBuf = floats(tables.objCoef);
            paramBuf = floats(new float[]{tables.loX, tables.hiX, tables.loZ, tables.hiZ, tables.objConst,
                    tables.objAxisX ? 1.0f : 0.0f, tables.maximize ? 1.0f : 0.0f, tables.diskEarlyOut, tables.diskKeep});
            float[] cg = new float[tables.diskGrid];
            float[] sg = new float[tables.diskGrid];
            for (int g = 0; g < tables.diskGrid; g++) {
                double th = -Math.PI + g * (2.0 * Math.PI / tables.diskGrid);
                cg[g] = (float) Math.cos(th);
                sg[g] = (float) Math.sin(th);
            }
            cosBuf = floats(cg);
            sinBuf = floats(sg);
            bindStaticArgs();
        }
    }

    private void bindStaticArgs() {
        CL.clSetKernelArg(diskKernel, 1, Sizeof.cl_mem, Pointer.to(shapeBuf));
        CL.clSetKernelArg(diskKernel, 3, Sizeof.cl_mem, Pointer.to(tabBuf));
        CL.clSetKernelArg(diskKernel, 4, Sizeof.cl_mem, Pointer.to(coefBuf));
        CL.clSetKernelArg(diskKernel, 5, Sizeof.cl_mem, Pointer.to(shiftBuf));
        CL.clSetKernelArg(diskKernel, 6, Sizeof.cl_mem, Pointer.to(groupBuf));
        CL.clSetKernelArg(diskKernel, 7, Sizeof.cl_mem, Pointer.to(paramBuf));
        CL.clSetKernelArg(diskKernel, 8, Sizeof.cl_mem, Pointer.to(cosBuf));
        CL.clSetKernelArg(diskKernel, 9, Sizeof.cl_mem, Pointer.to(sinBuf));

        CL.clSetKernelArg(screenKernel, 1, Sizeof.cl_mem, Pointer.to(shapeBuf));
        CL.clSetKernelArg(screenKernel, 4, Sizeof.cl_mem, Pointer.to(tabBuf));
        CL.clSetKernelArg(screenKernel, 5, Sizeof.cl_mem, Pointer.to(coefBuf));
        CL.clSetKernelArg(screenKernel, 6, Sizeof.cl_mem, Pointer.to(shiftBuf));
        CL.clSetKernelArg(screenKernel, 7, Sizeof.cl_mem, Pointer.to(groupBuf));
        CL.clSetKernelArg(screenKernel, 8, Sizeof.cl_mem, Pointer.to(objBuf));
        CL.clSetKernelArg(screenKernel, 9, Sizeof.cl_mem, Pointer.to(paramBuf));
    }

    private void bindBatchArgs() {
        CL.clSetKernelArg(diskKernel, 2, Sizeof.cl_mem, Pointer.to(combosBuf));
        CL.clSetKernelArg(diskKernel, 10, Sizeof.cl_mem, Pointer.to(diskViolBuf));
        CL.clSetKernelArg(diskKernel, 11, Sizeof.cl_mem, Pointer.to(diskThetaBuf));

        CL.clSetKernelArg(screenKernel, 2, Sizeof.cl_mem, Pointer.to(idxBuf));
        CL.clSetKernelArg(screenKernel, 3, Sizeof.cl_mem, Pointer.to(combosBuf));
        CL.clSetKernelArg(screenKernel, 10, Sizeof.cl_mem, Pointer.to(diskThetaBuf));
        CL.clSetKernelArg(screenKernel, 11, Sizeof.cl_mem, Pointer.to(sViolBuf));
        CL.clSetKernelArg(screenKernel, 12, Sizeof.cl_mem, Pointer.to(sThetaBuf));
        CL.clSetKernelArg(screenKernel, 13, Sizeof.cl_mem, Pointer.to(sObjBuf));
    }

    private static cl_mem floats(float[] data) {
        return CL.clCreateBuffer(context.context(), CL.CL_MEM_READ_ONLY | CL.CL_MEM_COPY_HOST_PTR,
                (long) Sizeof.cl_float * Math.max(1, data.length), Pointer.to(data), null);
    }

    private static cl_mem ints(int[] data) {
        return CL.clCreateBuffer(context.context(), CL.CL_MEM_READ_ONLY | CL.CL_MEM_COPY_HOST_PTR,
                (long) Sizeof.cl_int * Math.max(1, data.length), Pointer.to(data), null);
    }

    private static String loadTemplate() {
        if (template != null) return template;
        try (InputStream in = OpenClPoolScreen.class.getResourceAsStream("pool_screen.cl")) {
            if (in == null) throw new IllegalStateException("pool_screen.cl missing");
            byte[] buf = new byte[1 << 16];
            StringBuilder sb = new StringBuilder();
            int r;
            while ((r = in.read(buf)) > 0) sb.append(new String(buf, 0, r, StandardCharsets.UTF_8));
            template = sb.toString();
            return template;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String source(int maxW, int maxG) {
        StringBuilder sb = new StringBuilder();
        sb.append("#define MAX_W ").append(maxW).append('\n');
        sb.append("#define MAX_G ").append(maxG).append('\n');
        float[] sc = new float[UNIT_STEPS];
        float[] ss = new float[UNIT_STEPS];
        for (int k = 0; k < UNIT_STEPS; k++) {
            double psi = -Math.PI + k * (2.0 * Math.PI / UNIT_STEPS);
            sc[k] = (float) Math.cos(psi);
            ss[k] = (float) Math.sin(psi);
        }
        constant(sb, "STEP_COS", sc);
        constant(sb, "STEP_SIN", ss);
        int per = 2 * UNIT_REFINE + 1;
        float[] rc = new float[UNIT_LEVELS_FINE * per];
        float[] rs = new float[UNIT_LEVELS_FINE * per];
        double rstep = (2.0 * Math.PI / UNIT_STEPS) / (UNIT_REFINE + 1);
        for (int level = 0; level < UNIT_LEVELS_FINE; level++) {
            for (int j = -UNIT_REFINE; j <= UNIT_REFINE; j++) {
                rc[level * per + j + UNIT_REFINE] = (float) Math.cos(j * rstep);
                rs[level * per + j + UNIT_REFINE] = (float) Math.sin(j * rstep);
            }
            rstep /= (UNIT_REFINE + 1);
        }
        constant(sb, "REFINE_COS", rc);
        constant(sb, "REFINE_SIN", rs);
        constant(sb, "RESTART_OFF", new float[]{0.0f, (float) (0.5 * Math.PI), (float) (-0.5 * Math.PI), (float) Math.PI});
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("pkc.gpu.def.")) {
                sb.append("#define ").append(key.substring("pkc.gpu.def.".length())).append(' ')
                        .append(System.getProperty(key)).append('\n');
            }
        }
        sb.append(loadTemplate());
        return sb.toString();
    }

    private static void constant(StringBuilder sb, String name, float[] values) {
        sb.append("__constant float ").append(name).append('[').append(values.length).append("] = {");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.9ef", values[i]));
        }
        sb.append("};\n");
    }

    private void ensureCapacity(int count) {
        if (count <= capacity) return;
        releaseBatchBuffers();
        capacity = count;
        long items = (long) count * VARIANTS;
        combosBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_READ_ONLY, (long) count * t.n, null, null);
        diskViolBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_WRITE_ONLY, items * Sizeof.cl_float, null, null);
        diskThetaBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_READ_WRITE, items * Sizeof.cl_float, null, null);
        idxBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_READ_ONLY, items * Sizeof.cl_int, null, null);
        sViolBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_WRITE_ONLY, items * Sizeof.cl_float, null, null);
        sThetaBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_WRITE_ONLY, items * Sizeof.cl_float, null, null);
        sObjBuf = CL.clCreateBuffer(context.context(), CL.CL_MEM_WRITE_ONLY, items * Sizeof.cl_float, null, null);
        diskViol = new float[(int) items];
        diskTheta = new float[(int) items];
        idx = new int[(int) items];
        sViol = new float[(int) items];
        sTheta = new float[(int) items];
        sObj = new float[(int) items];
        bindBatchArgs();
    }

    private void releaseBatchBuffers() {
        cl_mem[] bufs = {combosBuf, diskViolBuf, diskThetaBuf, idxBuf, sViolBuf, sThetaBuf, sObjBuf};
        for (cl_mem b : bufs) if (b != null) CL.clReleaseMemObject(b);
        combosBuf = diskViolBuf = diskThetaBuf = idxBuf = sViolBuf = sThetaBuf = sObjBuf = null;
        capacity = 0;
    }

    @Override
    public float[] evaluate(byte[] combos, int count, BooleanSupplier stop) {
        if (closed) throw new IllegalStateException("closed");
        float[] out = new float[count * VARIANTS * FLOATS_PER_VARIANT];
        synchronized (LOCK) {
            if (stop.getAsBoolean()) return null;
            long t0 = System.nanoTime();
            ensureCapacity(count);
            int items = count * VARIANTS;
            CL.clEnqueueWriteBuffer(context.queue(), combosBuf, CL.CL_FALSE, 0, (long) count * t.n, Pointer.to(combos), 0, null, null);
            countArg[0] = count;
            CL.clSetKernelArg(diskKernel, 0, Sizeof.cl_int, Pointer.to(countArg));
            if (!enqueueChunked(diskKernel, items, DISK_CHUNK, stop)) return null;
            CL.clEnqueueReadBuffer(context.queue(), diskThetaBuf, CL.CL_FALSE, 0, (long) items * Sizeof.cl_float, Pointer.to(diskTheta), 0, null, null);
            CL.clEnqueueReadBuffer(context.queue(), diskViolBuf, CL.CL_TRUE, 0, (long) items * Sizeof.cl_float, Pointer.to(diskViol), 0, null, null);
            long t1 = System.nanoTime();
            int m = 0;
            float keep = t.diskKeep;
            for (int gid = 0; gid < items; gid++) {
                if (diskViol[gid] <= keep) idx[m++] = gid;
            }
            if (m > 0) {
                CL.clEnqueueWriteBuffer(context.queue(), idxBuf, CL.CL_FALSE, 0, (long) m * Sizeof.cl_int, Pointer.to(idx), 0, null, null);
                countArg[0] = m;
                CL.clSetKernelArg(screenKernel, 0, Sizeof.cl_int, Pointer.to(countArg));
                if (!enqueueChunked(screenKernel, m, SCREEN_CHUNK, stop)) return null;
                CL.clEnqueueReadBuffer(context.queue(), sViolBuf, CL.CL_FALSE, 0, (long) m * Sizeof.cl_float, Pointer.to(sViol), 0, null, null);
                CL.clEnqueueReadBuffer(context.queue(), sThetaBuf, CL.CL_FALSE, 0, (long) m * Sizeof.cl_float, Pointer.to(sTheta), 0, null, null);
                CL.clEnqueueReadBuffer(context.queue(), sObjBuf, CL.CL_TRUE, 0, (long) m * Sizeof.cl_float, Pointer.to(sObj), 0, null, null);
            }
            long t2 = System.nanoTime();
            for (int gid = 0; gid < items; gid++) {
                int o = gid * FLOATS_PER_VARIANT;
                out[o] = diskViol[gid];
                out[o + 1] = diskTheta[gid] * RAD_TO_DEG;
                out[o + 2] = Float.POSITIVE_INFINITY;
                out[o + 3] = 0.0f;
                out[o + 4] = Float.NaN;
            }
            for (int i = 0; i < m; i++) {
                int o = idx[i] * FLOATS_PER_VARIANT;
                out[o + 2] = sViol[i];
                out[o + 3] = sTheta[i] * RAD_TO_DEG;
                out[o + 4] = sObj[i];
            }
            long t3 = System.nanoTime();
            batches.incrementAndGet();
            schedules.addAndGet(count);
            screened.addAndGet(m);
            diskNanos.addAndGet(t1 - t0);
            screenNanos.addAndGet(t2 - t1);
            hostNanos.addAndGet(t3 - t2);
        }
        return out;
    }

    private boolean enqueueChunked(cl_kernel kernel, int items, int chunk, BooleanSupplier stop) {
        for (int off = 0; off < items; off += chunk) {
            if (stop.getAsBoolean()) return false;
            offArg[0] = off;
            sizeArg[0] = roundUp(Math.min(chunk, items - off), 64);
            CL.clEnqueueNDRangeKernel(context.queue(), kernel, 1, offArg, sizeArg, null, 0, null, null);
            if (off + chunk < items) CL.clFinish(context.queue());
        }
        return true;
    }

    private static long roundUp(long v, long m) {
        return ((v + m - 1) / m) * m;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        synchronized (LOCK) {
            releaseBatchBuffers();
            cl_mem[] bufs = {shapeBuf, tabBuf, coefBuf, shiftBuf, groupBuf, objBuf, paramBuf, cosBuf, sinBuf};
            for (cl_mem b : bufs) CL.clReleaseMemObject(b);
            CL.clReleaseKernel(diskKernel);
            CL.clReleaseKernel(screenKernel);
        }
    }
}
