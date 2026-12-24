package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.sim.BlockPatch;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class RouteHelperMain {

    private static final long POLL_MILLIS = 4L;
    private static final long REST_MILLIS = 5000L;
    private static final long WORLD_SECONDS = 20L;
    private static final int MOST_SILENT = 60;

    private final DataOutputStream out;
    private final LinkedBlockingQueue<RouteHelperWire.Message> waiting = new LinkedBlockingQueue<RouteHelperWire.Message>();
    private final Map<Integer, CompletableFuture<FastWorld>> asked = new ConcurrentHashMap<Integer, CompletableFuture<FastWorld>>();
    private final AtomicInteger questions = new AtomicInteger();
    private final AtomicBoolean warmupOver = new AtomicBoolean();
    private final RunGroup warming = new RunGroup("pkc-route-warming");
    private final RunGroup calming = new RunGroup("pkc-route-calming");
    private volatile RouteCalmJob calms;
    private RouteRig rig;
    private boolean used;
    private volatile int silent;

    private RouteHelperMain(DataOutputStream out) {
        this.out = out;
    }

    public static void main(String[] args) throws Exception {
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16));
        RouteHelperMain helper = new RouteHelperMain(out);
        PrintStream lines = new PrintStream(helper.new Lines(), true, "UTF-8");
        System.setOut(lines);
        System.setErr(lines);
        Thread reader = new Thread(helper::read, "pkc-route-helper-in");
        reader.setDaemon(true);
        reader.start();
        Thread alone = new Thread(helper::endAlone, "pkc-route-helper-alone");
        alone.setDaemon(true);
        alone.start();
        RouteHelperWire.send(out, RouteHelperWire.READY, RouteHelperWire.pack(b -> b.writeInt(RouteHelperWire.VERSION)));
        helper.run();
    }

    private void read() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(System.in, 1 << 16));
            while (true) {
                RouteHelperWire.Message m = RouteHelperWire.receive(in);
                silent = 0;
                if (m.type == RouteHelperWire.ALIVE) continue;
                if (m.type == RouteHelperWire.WORLD) {
                    CompletableFuture<FastWorld> f = asked.remove(m.in.readInt());
                    if (f != null) f.complete(RouteHelperWire.world(m.in));
                    continue;
                }
                if (m.type == RouteHelperWire.PRESS) {
                    warmupOver.set(true);
                    if (warming.alive() > 0) warming.halt();
                }
                waiting.add(m);
            }
        } catch (Throwable gone) {
            Runtime.getRuntime().halt(0);
        }
    }

    private void endAlone() {
        try {
            while (silent < MOST_SILENT) {
                Thread.sleep(1000L);
                silent++;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().halt(0);
    }

    private void run() throws Exception {
        while (true) {
            RouteHelperWire.Message m = rig != null ? waiting.poll(POLL_MILLIS, TimeUnit.MILLISECONDS)
                    : used ? waiting.poll(REST_MILLIS, TimeUnit.MILLISECONDS) : waiting.take();
            if (rig == null && used && m == null) {
                used = false;
                System.gc();
            }
            while (m != null) {
                take(m);
                m = waiting.poll();
            }
            if (rig != null && !rig.goesOn()) {
                System.out.println(cost());
                rig = null;
            }
        }
    }

    private void take(RouteHelperWire.Message m) throws IOException {
        if (m.type == RouteHelperWire.WARM) {
            warm(m.in.readUTF());
        } else if (m.type == RouteHelperWire.PRESS) {
            forget();
            used = true;
            RouteHelperWire.Press p = RouteHelperWire.press(m.in);
            try {
                final double before = processSeconds();
                rig = new RouteRig(p, this::ask, new RouteRig.Told() {
                    @Override
                    public void route(RouteHelperWire.Route r) throws IOException {
                        RouteHelperWire.send(out, RouteHelperWire.ROUTE, RouteHelperWire.pack(b -> RouteHelperWire.route(b, r)));
                    }

                    @Override
                    public void state(RouteHelperWire.State s) throws IOException {
                        send(s);
                    }
                }, () -> processSeconds() - before);
            } catch (Throwable t) {
                refuse(p.run, t);
            }
        } else if (m.type == RouteHelperWire.STOP) {
            if (rig != null) rig.controller.cancel();
        } else if (m.type == RouteHelperWire.FREE) {
            if (rig != null) rig.controller.free(m.in.readInt());
        } else if (m.type == RouteHelperWire.PAUSE) {
            if (rig != null) rig.controller.pause();
        } else if (m.type == RouteHelperWire.CALM) {
            used = true;
            calm(m.in.readInt(), m.in);
        } else if (m.type == RouteHelperWire.CALM_STOP) {
            RouteCalmJob job = calms;
            if (job != null) job.stop();
        } else if (m.type == RouteHelperWire.FORGET) {
            forget();
        }
    }

    private void calm(int id, DataInputStream in) throws IOException {
        RouteCalmJob job;
        try {
            job = RouteCalmJob.read(in);
        } catch (RuntimeException e) {
            System.out.println("[PKC-ROUTE] not calmed in the own process: " + e);
            RouteHelperWire.send(out, RouteHelperWire.CALMED, RouteHelperWire.pack(b -> {
                b.writeInt(id);
                b.writeBoolean(false);
            }));
            return;
        }
        calms = job;
        final double spent = processSeconds();
        calming.thread("calm", "pkc-route-calm-outside", () -> {
            byte[] answer = job.work(id);
            System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] calmed in the own process: %.1f core s", processSeconds() - spent));
            try {
                RouteHelperWire.send(out, RouteHelperWire.CALMED, answer);
            } catch (IOException gone) {
                Runtime.getRuntime().halt(0);
            }
        }).start();
    }

    private void refuse(int run, Throwable t) throws IOException {
        System.out.println("[PKC-ROUTE] own process: " + t);
        RouteHelperWire.State s = new RouteHelperWire.State();
        s.run = run;
        s.over = true;
        s.done = true;
        send(s);
    }

    private void forget() {
        if (rig == null) return;
        rig.controller.onDocumentReplaced();
        rig = null;
    }

    private void warm(String version) {
        final MovementRules rules = MovementRules.forVersion(version);
        if (rules == null || System.getProperty("org.graalvm.nativeimage.imagecode") != null) return;
        warming.thread("warmup", "pkc-route-warmup", () -> {
            if (!warmupOver.get()) RouteWarmup.run(rules, RouteWarmup.HELPER_NANOS, RouteWarmup.threads(), warmupOver);
        }).start();
    }

    private void send(RouteHelperWire.State s) throws IOException {
        RouteHelperWire.send(out, RouteHelperWire.STATE, RouteHelperWire.pack(b -> RouteHelperWire.state(b, s)));
    }

    private FastWorld ask(int[] box, List<BlockPatch> patches) {
        int id = questions.incrementAndGet();
        CompletableFuture<FastWorld> answer = new CompletableFuture<FastWorld>();
        asked.put(id, answer);
        try {
            RouteHelperWire.send(out, RouteHelperWire.ASK_WORLD, RouteHelperWire.pack(b -> RouteHelperWire.ask(b, id, box, patches)));
            return answer.get(WORLD_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("stopped while the blocks were read");
        } catch (Exception e) {
            throw new IllegalStateException("the game did not send its blocks", e);
        } finally {
            asked.remove(id);
        }
    }

    private static double processSeconds() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            return (Long) Class.forName("com.sun.management.OperatingSystemMXBean").getMethod("getProcessCpuTime").invoke(os) / 1.0e9;
        } catch (Throwable unknown) {
            return Double.NaN;
        }
    }

    private static String cost() {
        long cleaning = 0L;
        long cleanings = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            cleaning += gc.getCollectionTime();
            cleanings += gc.getCollectionCount();
        }
        double cpu = processSeconds();
        return String.format(Locale.ROOT, "[PKC-ROUTE] own process since its start: %.1f core s, %d cleanings %.2f s, %d of %d MB in use", cpu, cleanings,
                cleaning / 1000.0, (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20, Runtime.getRuntime().maxMemory() >> 20);
    }

    private final class Lines extends OutputStream {
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int b) throws IOException {
            if (b != '\n') {
                if (b != '\r') line.write(b);
                return;
            }
            final String text = line.toString("UTF-8");
            line.reset();
            RouteHelperWire.send(out, RouteHelperWire.LINE, RouteHelperWire.pack(o -> RouteHelperWire.text(o, text)));
        }
    }
}
