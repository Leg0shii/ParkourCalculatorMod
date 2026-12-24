package de.legoshi.parkourcalc.core.concurrent;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class LaneLedger {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final Method BYTES = bytes();

    public static final class Entry {
        public final String lane;
        private long nanos;
        private long bytes;
        private long before;

        private Entry(String lane) {
            this.lane = lane;
        }

        public double seconds() {
            return nanos / 1.0e9;
        }

        public double gigabytes() {
            return bytes / 1.0e9;
        }

        private void add(Entry other) {
            nanos += other.nanos;
            bytes += other.bytes;
            before += other.before;
        }
    }

    private static final class Seen {
        private final Entry entry;
        private long nanos;
        private long bytes;
        private boolean alive;

        private Seen(Entry entry) {
            this.entry = entry;
        }

        private void now(long nanos, long bytes) {
            if (nanos > this.nanos) {
                entry.nanos += nanos - this.nanos;
                this.nanos = nanos;
            }
            if (bytes > this.bytes && bytes - this.bytes < 1L << 40) {
                entry.bytes += bytes - this.bytes;
                this.bytes = bytes;
            }
        }
    }

    private final Map<String, Entry> lanes = new HashMap<String, Entry>();
    private final Map<Long, Seen> seen = new HashMap<Long, Seen>();
    private volatile double seconds;
    private volatile boolean marked;

    private static Method bytes() {
        try {
            Class<?> type = Class.forName("com.sun.management.ThreadMXBean");
            return type.isInstance(THREADS) ? type.getMethod("getThreadAllocatedBytes", long[].class) : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    synchronized void look(List<Thread> living, List<String> names) {
        long[] ids = new long[living.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = living.get(i).getId();
        long[] bytes = allocated(ids);
        for (Seen s : seen.values()) s.alive = false;
        for (int i = 0; i < ids.length; i++) {
            Seen s = seen(ids[i], names.get(i));
            s.alive = true;
            s.now(nanos(ids[i]), bytes[i]);
        }
        for (Iterator<Seen> it = seen.values().iterator(); it.hasNext(); ) if (!it.next().alive) it.remove();
        double all = 0.0;
        for (Entry e : lanes.values()) all += e.seconds();
        seconds = all;
    }

    public double seconds() {
        return seconds;
    }

    public synchronized void mark() {
        marked = true;
        for (Entry e : lanes.values()) e.before = e.nanos;
    }

    public synchronized double sinceMarkWithout(String lane) {
        long sum = 0L;
        for (Entry e : lanes.values()) if (!e.lane.equals(lane)) sum += e.nanos - e.before;
        return sum / 1.0e9;
    }

    public synchronized double sinceMark(String lane) {
        Entry e = lanes.get(lane);
        return e == null ? 0.0 : (e.nanos - e.before) / 1.0e9;
    }

    synchronized void look(Thread own, String lane) {
        long[] id = {own.getId()};
        seen(id[0], lane).now(nanos(id[0]), allocated(id)[0]);
    }

    private Seen seen(long id, String lane) {
        Seen s = seen.get(id);
        if (s != null) return s;
        Entry entry = lanes.get(lane);
        if (entry == null) lanes.put(lane, entry = new Entry(lane));
        seen.put(id, s = new Seen(entry));
        return s;
    }

    private static long nanos(long id) {
        try {
            return THREADS.getThreadCpuTime(id);
        } catch (UnsupportedOperationException e) {
            return 0L;
        }
    }

    private static long[] allocated(long[] ids) {
        if (BYTES == null || ids.length == 0) return new long[ids.length];
        try {
            return (long[]) BYTES.invoke(THREADS, (Object) ids);
        } catch (IllegalAccessException | InvocationTargetException e) {
            return new long[ids.length];
        }
    }

    public synchronized List<Entry> entries() {
        List<Entry> all = new ArrayList<Entry>();
        for (Entry e : lanes.values()) {
            Entry copy = new Entry(e.lane);
            copy.add(e);
            all.add(copy);
        }
        all.sort((a, b) -> Long.compare(b.nanos, a.nanos));
        return all;
    }

    public String text() {
        Entry all = new Entry("all");
        StringBuilder sb = new StringBuilder();
        StringBuilder late = new StringBuilder();
        for (Entry e : entries()) {
            all.add(e);
            sb.append(", ").append(line(e));
            double after = (e.nanos - e.before) / 1.0e9;
            if (after >= 0.1) late.append(String.format(Locale.ROOT, ", %s %.1f", e.lane, after));
        }
        return line(all) + sb + (marked ? String.format(Locale.ROOT, " | after the last gain: all %.1f s", (all.nanos - all.before) / 1.0e9) + late : "");
    }

    private static String line(Entry e) {
        return String.format(Locale.ROOT, "%s %.1f s %.2f GB", e.lane, e.seconds(), e.gigabytes());
    }
}
