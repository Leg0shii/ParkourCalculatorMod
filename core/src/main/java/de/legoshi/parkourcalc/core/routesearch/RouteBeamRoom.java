package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class RouteBeamRoom<C> {

    static final boolean SHARED = !"false".equals(System.getProperty("pkc.route.beamRoom"));
    static final int WORTH = 1024;
    private static final int SIZES = 32;
    private static final long MOST_BYTES = Long.getLong("pkc.route.beamRoomBytes", 24L << 20);

    private static final int QUIET_SWEEPS = 4;
    private static final AtomicLong HELD = new AtomicLong();
    private static final Map<ThreadGroup, RouteBeamRoom<?>> ROOMS = new WeakHashMap<ThreadGroup, RouteBeamRoom<?>>();

    private final ArrayDeque<C> blocks = new ArrayDeque<C>();
    private final ArrayDeque<?>[] longs = new ArrayDeque<?>[SIZES];
    private final ArrayDeque<?>[] ints = new ArrayDeque<?>[SIZES];
    private final ArrayDeque<?>[] doubles = new ArrayDeque<?>[SIZES];
    private final int blockBytes;
    private long bytes;
    private boolean touched = true;
    private int quiet;

    private RouteBeamRoom(int blockBytes) {
        this.blockBytes = blockBytes;
        for (int i = 0; i < SIZES; i++) {
            longs[i] = new ArrayDeque<long[]>();
            ints[i] = new ArrayDeque<int[]>();
            doubles[i] = new ArrayDeque<double[]>();
        }
    }

    @SuppressWarnings("unchecked")
    static <C> RouteBeamRoom<C> ofRun(int blockBytes) {
        if (!SHARED) {
            return new RouteBeamRoom<C>(blockBytes);
        }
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

    static int size(int least) {
        return least <= 1 ? 1 : Integer.highestOneBit(least - 1) << 1;
    }

    synchronized C block() {
        touched = true;
        C out = blocks.pollLast();
        holds(out == null ? 0L : -blockBytes);
        return out;
    }

    synchronized void back(C block) {
        if (keeps(blockBytes)) {
            blocks.addLast(block);
        }
    }

    long[] longs(int least) {
        if (least < WORTH) {
            return new long[least];
        }
        int size = size(least);
        long[] out = (long[]) take(longs, size, 8L);
        return out == null ? new long[size] : out;
    }

    int[] ints(int least) {
        if (least < WORTH) {
            return new int[least];
        }
        int size = size(least);
        int[] out = (int[]) take(ints, size, 4L);
        return out == null ? new int[size] : out;
    }

    double[] doubles(int least) {
        if (least < WORTH) {
            return new double[least];
        }
        int size = size(least);
        double[] out = (double[]) take(doubles, size, 8L);
        return out == null ? new double[size] : out;
    }

    void back(long[] array) {
        if (array != null && array.length >= WORTH) {
            put(longs, array, array.length, 8L);
        }
    }

    void back(int[] array) {
        if (array != null && array.length >= WORTH) {
            put(ints, array, array.length, 4L);
        }
    }

    void back(double[] array) {
        if (array != null && array.length >= WORTH) {
            put(doubles, array, array.length, 8L);
        }
    }

    private synchronized Object take(ArrayDeque<?>[] from, int size, long each) {
        touched = true;
        Object out = from[Integer.numberOfTrailingZeros(size)].pollLast();
        holds(out == null ? 0L : -size * each);
        return out;
    }

    @SuppressWarnings("unchecked")
    private synchronized void put(ArrayDeque<?>[] into, Object array, int size, long each) {
        if (keeps(size * each)) {
            ((ArrayDeque<Object>) into[Integer.numberOfTrailingZeros(size)]).addLast(array);
        }
    }

    private boolean keeps(long more) {
        touched = true;
        if (HELD.get() + more > MOST_BYTES) {
            return false;
        }
        holds(more);
        return true;
    }

    private void holds(long more) {
        bytes += more;
        HELD.addAndGet(more);
    }
}
