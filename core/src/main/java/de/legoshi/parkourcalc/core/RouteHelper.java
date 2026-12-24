package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.sim.BlockPatch;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class RouteHelper {

    static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.helper", "true"));
    private static final String SWITCH = "pkc.route.helper";
    private static final String JAVA = System.getProperty("pkc.route.helperJava", "");
    private static final String CLEANER = System.getProperty("pkc.route.helperGc", "G1");
    private static final int COMPARES = -1;
    private static final int MEMORY = Integer.getInteger("pkc.route.helperMemoryMb", 0);
    private static final long LEAST_MEMORY = 512L;
    private static final long SMALL_JAVA_MEMORY = 900L;
    private static final long MOST_MEMORY = 900L;
    private static final long MANY_CORES_MEMORY = 2500L;
    private static final int MANY_CORES = 8;
    private static final int TRAPS = Integer.getInteger("pkc.route.helperTraps", Runtime.getRuntime().availableProcessors() < MANY_CORES ? 0 : 100);
    private static final int MEMORY_SHARE = 5;
    private static final long REST_NANOS = Long.getLong("pkc.route.helperRestMs", 120_000L) * 1_000_000L;
    private static final long START_AGAIN_NANOS = 10_000_000_000L;
    private static final long WATCH_MILLIS = 1000L;
    private static final long PATIENCE_NANOS = 3_000_000_000L;
    private static final int MOST_SILENT = Integer.getInteger("pkc.route.helperSilentS", 4);
    private static final int MOST_SILENT_AFTER_STOP = 1;
    private static final int MOST_STARTS = 3;
    private static final int LATEST_COMPILED = 10;
    private static final boolean QUICK = Boolean.parseBoolean(System.getProperty("pkc.route.helperQuick", "false"));
    private static final String FLAGS = System.getProperty("pkc.route.helperFlags", "").trim();
    private static final File NICE = new File("/usr/bin/nice");
    private static final int MOST_CLEANERS = 4;
    private static final int MANY_CLEANERS = 12;
    private static final int CLEANERS = Integer.getInteger("pkc.route.helperCleaners", 0);
    private static final boolean SMALL_METHODS = Boolean.parseBoolean(System.getProperty("pkc.route.helperSmallMethods", "true"));
    private static final int CLEANS_FROM = 30;
    private static final List<String> FOREIGN_FLAGS = Arrays.asList("_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS");

    private static final long CALM_NANOS = 20_000_000_000L;
    private static final long CALM_POLL_MILLIS = 20L;

    private static RouteHelper current;
    private static long startedAt;
    private static volatile boolean javaOnly;
    private static int starts;
    private static volatile long wantedAt;
    private static int runs;

    private final Process process;
    private final Supplier<String> compiledFor;
    private final boolean isJavaByChoice;
    private final DataOutputStream out;
    private final LinkedBlockingQueue<Parcel> parcels = new LinkedBlockingQueue<Parcel>();
    private final LinkedBlockingQueue<Question> questions = new LinkedBlockingQueue<Question>();
    private volatile boolean ready;
    private volatile boolean over;
    private volatile Run run;
    private volatile int silent;
    private final Map<Integer, CompletableFuture<DataInputStream>> calms = new ConcurrentHashMap<Integer, CompletableFuture<DataInputStream>>();
    private volatile boolean answering;
    private int late;

    private static final class Parcel {
        final int type;
        final byte[] body;

        Parcel(int type, byte[] body) {
            this.type = type;
            this.body = body;
        }
    }

    private static final class Question {
        final Run run;
        final int id;
        final int[] box;
        final List<BlockPatch> patches;

        Question(Run run, int id, int[] box, List<BlockPatch> patches) {
            this.run = run;
            this.id = id;
            this.box = box;
            this.patches = patches;
        }
    }

    final class Run implements RouteRun {
        private final int id;
        private final MinecraftAccess mc;
        private final boolean begunBefore;
        private volatile RouteHelperWire.State state = new RouteHelperWire.State();
        private volatile boolean stopped;
        private RouteHelperWire.Route next;
        private final List<RouteBlocks.Shown> shown = new ArrayList<RouteBlocks.Shown>();
        private volatile boolean comparing;
        private volatile boolean outdated;

        private Run(int id, MinecraftAccess mc, boolean begunBefore) {
            this.id = id;
            this.mc = mc;
            this.begunBefore = begunBefore;
        }

        @Override
        public RouteHelperWire.State state() {
            if (over && !state.done) settle();
            return state;
        }

        private void settle() {
            RouteHelperWire.State s = state;
            s.checks = false;
            s.calming = false;
            s.choosing = false;
        }

        @Override
        public boolean broken() {
            return over && !state.over;
        }

        @Override
        public synchronized RouteHelperWire.Route take() {
            RouteHelperWire.Route r = next;
            next = null;
            return r;
        }

        private synchronized void offer(RouteHelperWire.Route r) {
            next = r;
        }

        boolean comparing() {
            return comparing && !over;
        }

        boolean outdated() {
            return outdated;
        }

        private void compare() {
            try {
                for (RouteBlocks.Shown s : shown) {
                    if (outdated || stopped || over) return;
                    outdated = !s.stillThere(mc, () -> stopped || over);
                }
            } catch (RuntimeException e) {
                System.out.println("[PKC-ROUTE] blocks not compared: " + e);
            } finally {
                shown.clear();
                comparing = false;
            }
        }

        void free(int threads, RouteHelperWire.Route found) {
            synchronized (this) {
                if (next == null) next = found;
            }
            comparing = true;
            questions.add(new Question(this, COMPARES, null, null));
            send(RouteHelperWire.FREE, RouteHelperWire.pack(b -> b.writeInt(threads)));
        }

        void pause() {
            tell(RouteHelperWire.PAUSE);
        }

        @Override
        public void stop() {
            stopped = true;
            tell(RouteHelperWire.STOP);
        }

        @Override
        public void forget() {
            if (run != this) return;
            run = null;
            tell(RouteHelperWire.FORGET);
        }
    }

    private RouteHelper(Process process, Supplier<String> compiledFor, boolean isJavaByChoice) {
        this.process = process;
        this.isJavaByChoice = isJavaByChoice;
        this.compiledFor = compiledFor;
        out = new DataOutputStream(new BufferedOutputStream(process.getOutputStream(), 1 << 16));
    }

    static synchronized boolean isReady() {
        return current != null && current.ready && !current.over;
    }

    private boolean isIdle() {
        Run r = run;
        return r == null || r.state.done;
    }

    private boolean isOther(boolean far) {
        return far ? compiledFor != null : isJavaByChoice;
    }

    static synchronized boolean changes(boolean far) {
        return current != null && current.ready && !current.over && current.isOther(far);
    }

    static synchronized boolean isCompiled() {
        return current != null && current.compiledFor != null;
    }

    static synchronized boolean wanted(Supplier<String> version, boolean mayStart, boolean far) {
        wantedAt = System.nanoTime();
        long now = System.nanoTime();
        javaOnly = far;
        if (mayStart && changes(far) && current.isIdle()) {
            current.close();
            starts--;
            startedAt = now - START_AGAIN_NANOS;
        }
        if (current != null && !current.over) return current.ready || now - startedAt < PATIENCE_NANOS;
        if (starts >= MOST_STARTS || !mayStart) return false;
        if (starts > 0 && now - startedAt < START_AGAIN_NANOS) return now - startedAt < PATIENCE_NANOS;
        starts++;
        startedAt = now;
        current = null;
        Thread t = new Thread(() -> start(version), "pkc-route-helper-start");
        t.setDaemon(true);
        t.start();
        return true;
    }

    static synchronized Run press(RouteHelperWire.Press press, MinecraftAccess mc) {
        wantedAt = System.nanoTime();
        RouteHelper h = current;
        if (h == null || !h.ready || h.over) return null;
        press.run = ++runs;
        Run r = h.new Run(press.run, mc, press.most > 0);
        h.run = r;
        return h.send(RouteHelperWire.PRESS, RouteHelperWire.pack(b -> RouteHelperWire.press(b, press))) ? r : null;
    }

    static DataInputStream calm(RouteHelperWire.Writer job, BooleanSupplier stopped) {
        RouteHelper h;
        int id;
        synchronized (RouteHelper.class) {
            wantedAt = System.nanoTime();
            h = current;
            if (h == null || !h.ready || h.over) return null;
            id = ++runs;
        }
        CompletableFuture<DataInputStream> answer = new CompletableFuture<DataInputStream>();
        h.calms.put(id, answer);
        try {
            h.send(RouteHelperWire.CALM, RouteHelperWire.pack(b -> {
                b.writeInt(id);
                job.to(b);
            }));
            long began = System.nanoTime();
            while (!h.over && !stopped.getAsBoolean() && System.nanoTime() - began < CALM_NANOS) {
                RunGroup.check();
                try {
                    return answer.get(CALM_POLL_MILLIS, TimeUnit.MILLISECONDS);
                } catch (TimeoutException waits) {
                    wantedAt = System.nanoTime();
                }
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            return null;
        } finally {
            h.calms.remove(id);
            if (!answer.isDone()) h.tell(RouteHelperWire.CALM_STOP);
        }
    }

    private static void start(Supplier<String> version) {
        try {
            String rules = version.get();
            if (rules.isEmpty()) return;
            long memory = memory(physicalMegabytes(), freeMegabytes(), "32".equals(System.getProperty("sun.arch.data.model")), Runtime.getRuntime().availableProcessors());
            if (memory < LEAST_MEMORY) {
                System.out.println("[PKC-ROUTE] own process not started: only " + freeMegabytes() + " MB of memory are free");
                return;
            }
            Home home = Home.of(places(), windows());
            File compiled = JAVA.isEmpty() ? RouteNative.program() : null;
            boolean chosen = compiled != null && javaOnly;
            if (chosen) compiled = null;
            Process p;
            try {
                ProcessBuilder b = builder(home, memory, compiled);
                if (compiled != null) {
                    b.environment().put(RouteLibrary.MEMORY, String.valueOf(memory));
                    b.environment().put(RouteLibrary.SWITCHES, String.join("\n", switches()));
                }
                p = b.start();
            } catch (IOException e) {
                if (compiled == null) throw e;
                RouteNative.refuse("does not start: " + e.getMessage());
                compiled = null;
                p = builder(home, memory, null).start();
            }
            RouteHelper h = new RouteHelper(p, compiled == null ? null : version, chosen);
            thread("pkc-route-helper-out", h::read);
            thread("pkc-route-helper-send", h::write);
            thread("pkc-route-helper-err", h::errors);
            thread("pkc-route-helper-blocks", h::answer);
            thread("pkc-route-helper-watch", h::watch);
            if (!Boolean.getBoolean("pkc.route.helperEnds")) Runtime.getRuntime().addShutdownHook(new Thread(h.process::destroy));
            synchronized (RouteHelper.class) {
                current = h;
            }
            h.send(RouteHelperWire.WARM, RouteHelperWire.pack(b -> b.writeUTF(rules)));
        } catch (Throwable t) {
            System.out.println("[PKC-ROUTE] own process not started: " + t);
        }
    }


    private static void thread(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.start();
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    static long memory(long all, long free, boolean smallJava, int cores) {
        if (MEMORY > 0) return MEMORY;
        long most = Math.min(smallJava ? SMALL_JAVA_MEMORY : cores < MANY_CORES ? MOST_MEMORY : MANY_CORES_MEMORY, all / MEMORY_SHARE);
        return free < 0L ? most : Math.min(most, free / 2L);
    }

    static final class Home {
        final File directory;
        final String path;

        private Home(File directory, String path) {
            this.directory = directory;
            this.path = path;
        }

        static Home of(Collection<String> places, boolean windows) {
            Home plain = new Home(new File(System.getProperty("java.io.tmpdir")), String.join(File.pathSeparator, places));
            if (!windows || simple(plain.path)) return plain;
            File shared = null;
            for (String place : places) {
                File parent = new File(place).getAbsoluteFile().getParentFile();
                shared = shared == null ? parent : shared(shared, parent);
                if (shared == null) return plain;
            }
            List<String> near = new ArrayList<String>();
            for (String place : places) near.add(new File(place).getAbsolutePath().substring(inside(shared).length()));
            return new Home(shared, String.join(File.pathSeparator, near));
        }

        private static boolean simple(String path) {
            for (int i = 0; i < path.length(); i++) if (path.charAt(i) > 126) return false;
            return true;
        }

        private static File shared(File a, File b) {
            for (File f = a; f != null; f = f.getParentFile()) if (inside(b).startsWith(inside(f))) return f;
            return null;
        }

        private static String inside(File folder) {
            String path = folder.getPath();
            return path.endsWith(File.separator) ? path : path + File.separator;
        }
    }

    private static ProcessBuilder builder(Home home, long memory, File compiled) {
        ProcessBuilder built = new ProcessBuilder(command(memory, home.path, compiled)).directory(home.directory);
        built.environment().keySet().removeAll(FOREIGN_FLAGS);
        return built;
    }

    private static List<String> switches() {
        List<String> all = new ArrayList<String>();
        for (String name : System.getProperties().stringPropertyNames()) {
            if (name.startsWith("pkc.") && !name.equals(SWITCH)) all.add(name + "=" + System.getProperty(name));
        }
        return all;
    }

    static int cleaners(int asked, int cores) {
        return asked > 0 ? asked : Math.max(1, Math.min(cores >= 2 * MANY_CORES ? MANY_CLEANERS : MOST_CLEANERS, cores / 2));
    }

    private static List<String> command(long most, String path, File compiled) {
        List<String> all = new ArrayList<String>();
        boolean windows = windows();
        File bin = new File(System.getProperty("java.home"), "bin");
        File java = new File(bin, windows ? "java.exe" : "java");
        if (!windows && NICE.canExecute()) Collections.addAll(all, NICE.getPath(), "-n", "10");
        all.add(!JAVA.isEmpty() ? JAVA : java.exists() || !windows ? java.getPath() : new File(bin, "javaw.exe").getPath());
        if (compiled != null) {
            Collections.addAll(all, "-Xmx32m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-cp", path, RouteLibrary.class.getName(), compiled.getPath());
            return all;
        }
        all.add("-Xmx" + most + "m");
        all.add("-Xms" + Math.min(256L, most) + "m");
        all.add("-XX:+Use" + CLEANER + "GC");
        if (CLEANER.equals("G1")) all.add("-XX:InitiatingHeapOccupancyPercent=" + CLEANS_FROM);
        all.add("-XX:MinHeapFreeRatio=10");
        all.add("-XX:MaxHeapFreeRatio=30");
        all.add("-XX:ParallelGCThreads=" + cleaners(CLEANERS, Runtime.getRuntime().availableProcessors()));
        all.add("-XX:+IgnoreUnrecognizedVMOptions");
        if (TRAPS >= 0) all.add("-XX:PerMethodTrapLimit=" + TRAPS);
        all.add("-XX:+ExitOnOutOfMemoryError");
        all.add("-XX:CompilerThreadPriority=0");
        if (JAVA.isEmpty() && System.getProperty("java.specification.version", "").startsWith("1.")) {
            if (QUICK) all.add("-XX:TieredStopAtLevel=1");
            if (SMALL_METHODS) Collections.addAll(all, "-XX:FreqInlineSize=120", "-XX:InlineSmallCode=1000");
        }
        all.add("-XX:+DisplayVMOutputToStderr");
        if (!FLAGS.isEmpty()) Collections.addAll(all, FLAGS.split(" +"));
        all.add("-Djava.awt.headless=true");
        for (String one : switches()) all.add("-D" + one);
        all.add("-cp");
        all.add(path);
        all.add(RouteHelper.class.getName() + "Main");
        return all;
    }

    private static long physicalMegabytes() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            Class<?> own = Class.forName("com.sun.management.OperatingSystemMXBean");
            return (Long) own.getMethod("getTotalPhysicalMemorySize").invoke(os) >> 20;
        } catch (Throwable t) {
            return SMALL_JAVA_MEMORY * MEMORY_SHARE;
        }
    }

    private static long freeMegabytes() {
        try {
            if (windows()) {
                Object os = ManagementFactory.getOperatingSystemMXBean();
                Class<?> own = Class.forName("com.sun.management.OperatingSystemMXBean");
                return (Long) own.getMethod("getFreePhysicalMemorySize").invoke(os) >> 20;
            }
            File told = new File("/proc/meminfo");
            if (!told.exists()) return -1L;
            for (String line : Files.readAllLines(told.toPath(), StandardCharsets.US_ASCII)) {
                if (line.startsWith("MemAvailable:")) return Long.parseLong(line.replaceAll("[^0-9]", "")) >> 10;
            }
            return -1L;
        } catch (Throwable t) {
            return -1L;
        }
    }

    private static Collection<String> places() throws IOException {
        Set<String> all = new LinkedHashSet<String>();
        all.add(place(RouteHelper.class));
        all.add(place(com.google.gson.Gson.class));
        return all;
    }

    private static String place(Class<?> c) throws IOException {
        String entry = c.getName().replace('.', '/') + ".class";
        URL url = c.getClassLoader().getResource(entry);
        if (url == null) throw new IOException("no file for " + c.getName());
        String at = url.toString();
        if (at.startsWith("jar:")) at = at.substring(4, at.lastIndexOf("!/"));
        else if (at.endsWith(entry)) at = at.substring(0, at.length() - entry.length());
        if (!at.startsWith("file:")) throw new IOException("not a plain file: " + url);
        return new File(URLDecoder.decode(at.substring(5).replace("+", "%2B"), "UTF-8")).getPath();
    }

    private void read() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(process.getInputStream(), 1 << 16));
            while (true) {
                take(RouteHelperWire.receive(in));
                silent = 0;
            }
        } catch (Throwable gone) {
            boolean died = !over;
            close();
            if (died && compiledFor != null) withoutCompiled(ready ? "ended by itself" : "ended before it was ready");
        }
    }

    private void withoutCompiled(String why) {
        RouteNative.refuse(why);
        if (!ready) start(compiledFor);
    }

    private void take(RouteHelperWire.Message m) throws IOException {
        Run r = run;
        if (m.type == RouteHelperWire.READY) {
            if (m.in.readInt() != RouteHelperWire.VERSION) throw new IOException("other version");
            ready = true;
            System.out.println("[PKC-ROUTE] own process" + (compiledFor == null ? "" : " with the compiled search") + " ready after " + (System.nanoTime() - startedAt) / 1_000_000L + " ms");
        } else if (m.type == RouteHelperWire.LINE) {
            System.out.println(RouteHelperWire.text(m.in));
        } else if (m.type == RouteHelperWire.ASK_WORLD) {
            int id = m.in.readInt();
            questions.add(new Question(r, id, RouteHelperWire.box(m.in), RouteHelperWire.patches(m.in)));
        } else if (m.type == RouteHelperWire.ROUTE) {
            RouteHelperWire.Route route = RouteHelperWire.route(m.in);
            if (r != null && route.run == r.id) r.offer(route);
        } else if (m.type == RouteHelperWire.CALMED) {
            CompletableFuture<DataInputStream> waits = calms.get(m.in.readInt());
            if (waits != null) waits.complete(m.in);
        } else if (m.type == RouteHelperWire.STATE) {
            RouteHelperWire.State state = RouteHelperWire.state(m.in);
            if (r != null && state.run == r.id) r.state = state;
        }
    }

    private void answer() {
        try {
            while (!over) {
                Question q = questions.take();
                answering = true;
                if (q.id == COMPARES) {
                    q.run.compare();
                    answering = false;
                    continue;
                }
                FastWorld w = q.run == null ? null : read(q);
                send(RouteHelperWire.WORLD, RouteHelperWire.pack(b -> {
                    b.writeInt(q.id);
                    RouteHelperWire.world(b, w);
                }));
                silent = 0;
                if (w != null && q.run.begunBefore) q.run.shown.add(new RouteBlocks.Shown(q.patches, w));
                answering = false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static FastWorld read(Question q) {
        try {
            return q.run.mc.runOnServerThread(() -> q.run.mc.snapshotFastWorld(q.box[0], q.box[1], q.box[2], q.box[3], q.box[4], q.box[5], q.patches));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void errors() {
        InputStream err = process.getErrorStream();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(err, "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) System.out.println("[PKC-ROUTE] own process: " + line);
        } catch (IOException gone) {
            close();
        }
    }

    private void watch() {
        try {
            while (!over) {
                Thread.sleep(WATCH_MILLIS);
                Run r = run;
                tell(RouteHelperWire.ALIVE);
                if (compiledFor != null && !ready && ++late > LATEST_COMPILED) {
                    close();
                    withoutCompiled("not ready after " + LATEST_COMPILED + " s");
                    return;
                }
                boolean waits = r != null && !r.state.done;
                silent = waits && !answering ? silent + 1 : 0;
                if (silent > (waits && r.stopped ? Math.min(MOST_SILENT, MOST_SILENT_AFTER_STOP) : MOST_SILENT)) {
                    System.out.println("[PKC-ROUTE] own process: no word for " + silent + " s, it is closed");
                    close();
                    return;
                }
                if ((r == null || r.state.done) && System.nanoTime() - wantedAt > REST_NANOS) {
                    synchronized (RouteHelper.class) {
                        starts = 0;
                    }
                    close();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void tell(int type) {
        send(type, new byte[0]);
    }

    private boolean send(int type, byte[] body) {
        if (over) return false;
        parcels.add(new Parcel(type, body));
        return true;
    }

    private void write() {
        try {
            while (!over) {
                Parcel p = parcels.take();
                if (over) return;
                RouteHelperWire.send(out, p.type, p.body);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException gone) {
            close();
        }
    }

    private void close() {
        over = true;
        process.destroyForcibly();
        parcels.add(new Parcel(RouteHelperWire.ALIVE, new byte[0]));
        questions.add(new Question(null, 0, null, null));
    }
}
