package de.legoshi.parkourcalc.core;

import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

final class RouteFrames {

    private static final int STEPS_PER_MILLI = 4;
    private static final int MOST = 1000 * STEPS_PER_MILLI;
    private static final int IDLE_FRAMES = 600;
    private static final int ENOUGH_FRAMES = 100;
    private static final List<GarbageCollectorMXBean> COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans();

    private static final String CLEANED = "com.sun.management.gc.notification";
    private static final FullCleanings FULL = new FullCleanings();

    static {
        for (GarbageCollectorMXBean c : COLLECTORS) {
            if (c instanceof NotificationEmitter) ((NotificationEmitter) c).addNotificationListener((told, back) -> FULL.told(told), null, null);
        }
    }

    static final class FullCleanings {
        private Map<String, long[]> causes = new TreeMap<String, long[]>();

        void told(Notification told) {
            if (!CLEANED.equals(told.getType()) || !(told.getUserData() instanceof CompositeData)) return;
            CompositeData data = (CompositeData) told.getUserData();
            if (!String.valueOf(data.get("gcAction")).contains("major")) return;
            Object info = data.get("gcInfo");
            Object took = info instanceof CompositeData ? ((CompositeData) info).get("duration") : null;
            add(String.valueOf(data.get("gcCause")), took instanceof Long ? (Long) took : 0L);
        }

        synchronized void add(String cause, long millis) {
            long[] sum = causes.computeIfAbsent(cause, c -> new long[2]);
            sum[0]++;
            sum[1] += millis;
        }

        synchronized String take() {
            if (causes.isEmpty()) return "none";
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, long[]> e : causes.entrySet()) {
                sb.append(sb.length() == 0 ? "" : ", ").append(e.getValue()[0]).append(" x ").append(e.getKey()).append(' ').append(e.getValue()[1]).append(" ms");
            }
            causes = new TreeMap<String, long[]>();
            return sb.toString();
        }
    }

    private static final class Gaps {
        final int[] counts = new int[MOST + 1];
        int frames;
        long worst;

        void add(long nanos) {
            counts[(int) Math.min(MOST, nanos * STEPS_PER_MILLI / 1_000_000L)]++;
            frames++;
            worst = Math.max(worst, nanos);
        }

        double share(double share) {
            long wanted = (long) Math.ceil(share * frames);
            long seen = 0L;
            for (int i = 0; i <= MOST; i++) {
                seen += counts[i];
                if (seen >= wanted) return (i + 0.5) / STEPS_PER_MILLI;
            }
            return 0.0;
        }

        String text() {
            return frames == 0 ? "none" : String.format(Locale.ROOT, "median %.1f, 99%% %.0f, worst %.0f ms", share(0.5), share(0.99), worst / 1e6);
        }
    }

    private Gaps idle = new Gaps();
    private Gaps older = idle;
    private Gaps before = new Gaps();
    private Gaps during = new Gaps();
    private boolean ran;
    private long last;
    private long collections;
    private long collecting;
    private long began;
    private long spent;
    private String fullBefore = "none";
    private long longestPoll;

    void frame(long now, boolean running) {
        if (running && !ran) {
            before = idle.frames < ENOUGH_FRAMES ? older : idle;
            during = new Gaps();
            collections = count();
            collecting = millis();
            began = now;
            spent = processNanos();
            fullBefore = FULL.take();
            longestPoll = 0L;
        } else if (!running && (ran || idle.frames >= IDLE_FRAMES)) {
            older = idle;
            idle = new Gaps();
        }
        if (last != 0L && running == ran) (running ? during : idle).add(now - last);
        ran = running;
        last = now;
    }

    void polled(long nanos) {
        longestPoll = Math.max(longestPoll, nanos);
    }

    String note() {
        double cores = last > began && spent > 0L ? (processNanos() - spent) / (double) (System.nanoTime() - began) : 0.0;
        return String.format(Locale.ROOT, "frames before: %s, during: %s, longest poll %.0f ms, memory cleaned %d times in %d ms, fully before: %s, during: %s, %.1f cores", before.text(), during.text(), longestPoll / 1e6,
                count() - collections, millis() - collecting, fullBefore, FULL.take(), cores);
    }

    private static long processNanos() {
        try {
            Class<?> type = Class.forName("com.sun.management.OperatingSystemMXBean");
            return ((Number) type.getMethod("getProcessCpuTime").invoke(ManagementFactory.getOperatingSystemMXBean())).longValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0L;
        }
    }

    private static long count() {
        long sum = 0L;
        for (GarbageCollectorMXBean c : COLLECTORS) sum += Math.max(0L, c.getCollectionCount());
        return sum;
    }

    private static long millis() {
        long sum = 0L;
        for (GarbageCollectorMXBean c : COLLECTORS) sum += Math.max(0L, c.getCollectionTime());
        return sum;
    }
}
