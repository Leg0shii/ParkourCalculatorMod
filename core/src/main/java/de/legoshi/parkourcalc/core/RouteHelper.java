package de.legoshi.parkourcalc.core;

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
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Supplier;

final class RouteHelper {

    static final boolean ON = Boolean.getBoolean("pkc.route.helper");
    private static final String SWITCH = "pkc.route.helper";
    private static final String CLEANER = System.getProperty("pkc.route.helperGc", "G1");
    private static final int MEMORY = Integer.getInteger("pkc.route.helperMemoryMb", 0);
    private static final int TRAPS = Integer.getInteger("pkc.route.helperTraps", 0);
    private static final long LEAST_MEMORY = 768L;
    private static final long MOST_MEMORY = 3072L;
    private static final int MEMORY_SHARE = 5;
    private static final long REST_NANOS = Long.getLong("pkc.route.helperRestMs", 120_000L) * 1_000_000L;
    private static final long START_AGAIN_NANOS = 10_000_000_000L;
    private static final long WATCH_MILLIS = 1000L;
    private static final int MOST_STARTS = 3;
    private static final int MOST_CLEANERS = 4;

    private static RouteHelper current;
    private static long startedAt;
    private static int starts;
    private static volatile long wantedAt;
    private static int runs;

    private final Process process;
    private final DataOutputStream out;
    private final LinkedBlockingQueue<Question> questions = new LinkedBlockingQueue<Question>();
    private volatile boolean ready;
    private volatile boolean over;
    private volatile Run run;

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
        private volatile RouteHelperWire.State state = new RouteHelperWire.State();
        private RouteHelperWire.Route next;

        private Run(int id, MinecraftAccess mc) {
            this.id = id;
            this.mc = mc;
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

        @Override
        public void stop() {
            tell(RouteHelperWire.STOP);
        }

        @Override
        public void forget() {
            if (run != this) return;
            run = null;
            tell(RouteHelperWire.FORGET);
        }
    }

    private RouteHelper(Process process) {
        this.process = process;
        out = new DataOutputStream(new BufferedOutputStream(process.getOutputStream(), 1 << 16));
    }

    static synchronized boolean isReady() {
        return current != null && current.ready && !current.over;
    }

    static synchronized boolean wanted(Supplier<String> version) {
        wantedAt = System.nanoTime();
        if (current != null && !current.over) return true;
        long now = System.nanoTime();
        if (starts >= MOST_STARTS) return false;
        if (starts > 0 && now - startedAt < START_AGAIN_NANOS) return true;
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
        Run r = h.new Run(press.run, mc);
        h.run = r;
        return h.send(RouteHelperWire.PRESS, RouteHelperWire.pack(b -> RouteHelperWire.press(b, press))) ? r : null;
    }

    private static void start(Supplier<String> version) {
        try {
            String rules = version.get();
            if (rules.isEmpty()) return;
            Process p = new ProcessBuilder(command()).directory(new File(System.getProperty("java.io.tmpdir"))).start();
            RouteHelper h = new RouteHelper(p);
            thread("pkc-route-helper-out", h::read);
            thread("pkc-route-helper-err", h::errors);
            thread("pkc-route-helper-blocks", h::answer);
            thread("pkc-route-helper-watch", h::watch);
            Runtime.getRuntime().addShutdownHook(new Thread(p::destroy));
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

    private static List<String> command() throws IOException {
        List<String> all = new ArrayList<String>();
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        File bin = new File(System.getProperty("java.home"), "bin");
        File java = new File(bin, windows ? "java.exe" : "java");
        all.add(java.exists() || !windows ? java.getPath() : new File(bin, "javaw.exe").getPath());
        long most = MEMORY > 0 ? MEMORY : Math.max(LEAST_MEMORY, Math.min(MOST_MEMORY, physicalMegabytes() / MEMORY_SHARE));
        all.add("-Xmx" + most + "m");
        all.add("-Xms" + Math.min(256L, most) + "m");
        all.add("-XX:+Use" + CLEANER + "GC");
        all.add("-XX:MinHeapFreeRatio=10");
        all.add("-XX:MaxHeapFreeRatio=30");
        all.add("-XX:ParallelGCThreads=" + Math.max(1, Math.min(MOST_CLEANERS, Runtime.getRuntime().availableProcessors() / 2)));
        if (TRAPS >= 0) {
            all.add("-XX:+IgnoreUnrecognizedVMOptions");
            all.add("-XX:PerMethodTrapLimit=" + TRAPS);
        }
        for (String name : System.getProperties().stringPropertyNames()) {
            if (name.startsWith("pkc.") && !name.equals(SWITCH)) all.add("-D" + name + "=" + System.getProperty(name));
        }
        all.add("-cp");
        all.add(String.join(File.pathSeparator, places()));
        all.add(RouteHelperMain.class.getName());
        return all;
    }

    private static long physicalMegabytes() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            Class<?> own = Class.forName("com.sun.management.OperatingSystemMXBean");
            return (Long) own.getMethod("getTotalPhysicalMemorySize").invoke(os) >> 20;
        } catch (Throwable t) {
            return 2L * LEAST_MEMORY * MEMORY_SHARE;
        }
    }

    private static Collection<String> places() throws IOException {
        Set<String> all = new LinkedHashSet<String>();
        all.add(place(RouteHelperMain.class));
        all.add(place(com.google.gson.Gson.class));
        return all;
    }

    private static String place(Class<?> c) throws IOException {
        String entry = c.getName().replace('.', '/') + ".class";
        URL url = c.getClassLoader().getResource(entry);
        if (url == null) throw new IOException("no file for " + c.getName());
        String at = url.toString();
        if (at.startsWith("jar:")) at = at.substring(4, at.indexOf("!/"));
        else if (at.endsWith(entry)) at = at.substring(0, at.length() - entry.length());
        if (!at.startsWith("file:")) throw new IOException("not a plain file: " + url);
        return new File(URLDecoder.decode(at.substring(5).replace("+", "%2B"), "UTF-8")).getPath();
    }

    private void read() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(process.getInputStream(), 1 << 16));
            while (true) take(RouteHelperWire.receive(in));
        } catch (Throwable gone) {
            close();
        }
    }

    private void take(RouteHelperWire.Message m) throws IOException {
        Run r = run;
        if (m.type == RouteHelperWire.READY) {
            if (m.in.readInt() != RouteHelperWire.VERSION) throw new IOException("other version");
            ready = true;
            System.out.println("[PKC-ROUTE] own process ready after " + (System.nanoTime() - startedAt) / 1_000_000L + " ms");
        } else if (m.type == RouteHelperWire.LINE) {
            System.out.println(RouteHelperWire.text(m.in));
        } else if (m.type == RouteHelperWire.ASK_WORLD) {
            int id = m.in.readInt();
            questions.add(new Question(r, id, RouteHelperWire.box(m.in), RouteHelperWire.patches(m.in)));
        } else if (m.type == RouteHelperWire.ROUTE) {
            RouteHelperWire.Route route = RouteHelperWire.route(m.in);
            if (r != null && route.run == r.id) r.offer(route);
        } else if (m.type == RouteHelperWire.STATE) {
            RouteHelperWire.State state = RouteHelperWire.state(m.in);
            if (r != null && state.run == r.id) r.state = state;
        }
    }

    private void answer() {
        try {
            while (!over) {
                Question q = questions.take();
                FastWorld w = q.run == null ? null : read(q);
                send(RouteHelperWire.WORLD, RouteHelperWire.pack(b -> {
                    b.writeInt(q.id);
                    RouteHelperWire.world(b, w);
                }));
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
        try {
            RouteHelperWire.send(out, type, body);
            return true;
        } catch (IOException e) {
            close();
            return false;
        }
    }

    private void close() {
        over = true;
        process.destroy();
    }
}
