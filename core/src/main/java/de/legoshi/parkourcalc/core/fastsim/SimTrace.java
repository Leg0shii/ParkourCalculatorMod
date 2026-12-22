package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

public final class SimTrace {

    public static final boolean ON = Boolean.getBoolean("pkc.route.trace");

    public static final class Slot {
        public final Thread thread;
        public final String stage;
        public final boolean driver;
        public final long from = System.nanoTime();
        public volatile long to;
        public long ticks;

        Slot(Thread thread, String stage, boolean driver) {
            this.thread = thread;
            this.stage = stage;
            this.driver = driver;
        }
    }

    private static final List<Slot> SLOTS = new ArrayList<Slot>();
    private static final InheritableThreadLocal<String> STAGE = new InheritableThreadLocal<String>();
    private static final ThreadLocal<Slot> SLOT = new ThreadLocal<Slot>();

    private SimTrace() {
    }

    public static void tick() {
        ticks(1L);
    }

    public static void ticks(long n) {
        Slot s = SLOT.get();
        if (s == null) s = open(STAGE.get(), false);
        s.ticks += n;
    }

    public static String stage() {
        return ON ? STAGE.get() : null;
    }

    public static String enter(String stage) {
        if (!ON) return null;
        String was = STAGE.get();
        Slot s = SLOT.get();
        if (s != null && s.driver && (stage == null ? s.stage == null : stage.equals(s.stage))) return was;
        if (s != null) s.to = System.nanoTime();
        STAGE.set(stage);
        open(stage, true);
        return was;
    }

    public static List<Slot> slots() {
        synchronized (SLOTS) {
            return new ArrayList<Slot>(SLOTS);
        }
    }

    public static List<Slot> slotsFrom(int index) {
        synchronized (SLOTS) {
            return index >= SLOTS.size() ? new ArrayList<Slot>() : new ArrayList<Slot>(SLOTS.subList(index, SLOTS.size()));
        }
    }

    public static void clear() {
        synchronized (SLOTS) {
            SLOTS.clear();
        }
    }

    private static Slot open(String stage, boolean driver) {
        Slot s = new Slot(Thread.currentThread(), stage, driver);
        SLOT.set(s);
        synchronized (SLOTS) {
            SLOTS.add(s);
        }
        return s;
    }
}
