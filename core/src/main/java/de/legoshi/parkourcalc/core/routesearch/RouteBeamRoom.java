package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class RouteBeamRoom<C> {

    private static final int SIZES = 32;

    private static final int QUIET_SWEEPS = 4;
    private static final AtomicLong HELD = new AtomicLong();
    private static final Map<ThreadGroup, RouteBeamRoom<?>> ROOMS = new WeakHashMap<ThreadGroup, RouteBeamRoom<?>>();

    private final ArrayDeque<C> blocks = new ArrayDeque<C>();
    private final ArrayDeque<?>[] longs = new ArrayDeque<?>[SIZES];
    private final ArrayDeque<?>[] ints = new ArrayDeque<?>[SIZES];
    private final ArrayDeque<?>[] doubles = new ArrayDeque<?>[SIZES];
    private long bytes;
    private boolean touched = true;
    private int quiet;

    private RouteBeamRoom(int blockBytes) {
        for (int i = 0; i < SIZES; i++) {
            longs[i] = new ArrayDeque<long[]>();
            ints[i] = new ArrayDeque<int[]>();
            doubles[i] = new ArrayDeque<double[]>();
        }
    }

    @SuppressWarnings("unchecked")
    static <C> RouteBeamRoom<C> ofRun(int blockBytes) {
        synchronized (ROOMS) {
            ThreadGroup run = Thread.currentThread().getThreadGroup();
            RouteBeamRoom<?> room = ROOMS.get(run);
            if (room == null) {
                room = new RouteBeamRoom<C>(blockBytes);
                ROOMS.put(run, room);
            }
            return (RouteBeamRoom<C>) room;
        }
    }

    static void drop() {
        synchronized (ROOMS) {
            for (RouteBeamRoom<?> room : ROOMS.values()) {
                room.clear();
            }
            ROOMS.clear();
        }
    }

    static void sweep() {
        synchronized (ROOMS) {
            long all = 0L;
            for (RouteBeamRoom<?> room : ROOMS.values()) {
                all += room.rest();
            }
            HELD.set(all);
        }
    }

    private synchronized long rest() {
        quiet = touched ? 0 : quiet + 1;
        touched = false;
        if (quiet >= QUIET_SWEEPS && bytes > 0L) {
            clear();
        }
        return bytes;
    }

    synchronized void clear() {
        blocks.clear();
        for (int i = 0; i < SIZES; i++) {
            longs[i].clear();
            ints[i].clear();
            doubles[i].clear();
        }
        holds(-bytes);
    }

    private void holds(long more) {
        bytes += more;
        HELD.addAndGet(more);
    }
}
