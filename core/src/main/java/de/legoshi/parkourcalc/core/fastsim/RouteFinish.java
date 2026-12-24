package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

public final class RouteFinish {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final long LOOK_NANOS = 1_000_000L;
    private static final int STEP = 4;
    private static final int STEP_MOST = 16;
    private static final long FIRST_NANOS = Long.getLong("pkc.route.finishFirstMs", 400L) * 1_000_000L;
    public static final int LONGEST = Integer.getInteger("pkc.route.finishLongest", 70);

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer start;
    private final AABB goal;
    private final ExactLane.Door door;
    private final BooleanSupplier stopped;
    private final ExactMemory memory = new ExactMemory();
    private volatile int none;
    private String note = "";

    public RouteFinish(FastWorld world, FastWorld[] worlds, FastPlayer start, AABB goal, ExactLane.Door door, BooleanSupplier stopped) {
        this.world = world;
        this.worlds = worlds;
        this.start = start.copy();
        this.goal = goal;
        this.door = door;
        this.stopped = stopped;
    }

    public int climb(int from, IntSupplier best, long nanos) throws Exception {
        long caller = Thread.currentThread().getId();
        long before = THREADS.getThreadCpuTime(caller);
        long[] looked = {System.nanoTime()};
        BooleanSupplier over = () -> {
            if (stopped.getAsBoolean()) return true;
            long now = System.nanoTime();
            if (now - looked[0] < LOOK_NANOS) return false;
            looked[0] = now;
            return THREADS.getThreadCpuTime(caller) - before > nanos;
        };
        ExactLane.Config c = new ExactLane.Config();
        c.climbs = false;
        c.stopped = over;
        c.memory = memory;
        c.door = door;
        ExactLane lane = new ExactLane(world, worlds, start, goal, () -> null, c);
        String why = lane.covered();
        if (!why.isEmpty()) {
            note = why;
            return none;
        }
        int low = Math.max(from - 1, 0);
        int cut = Integer.MAX_VALUE;
        int step = STEP;
        long share = FIRST_NANOS;
        int whole = Integer.MAX_VALUE;
        while (!over.getAsBoolean()) {
            int known = best.getAsInt();
            int most = known > 0 ? Math.min(known - 1, LONGEST) : LONGEST;
            if (low >= most) break;
            boolean last = known > 0 && known <= LONGEST && known < whole;
            int next = last ? most : Math.min(most, cut == Integer.MAX_VALUE ? low + step : Math.max(low + 1, low + (cut - low) / 2));
            whole = last ? known : whole;
            if (next >= cut) share *= 2L;
            long began = THREADS.getThreadCpuTime(caller);
            int up = lane.refusedUpTo(next, over, share);
            boolean quick = THREADS.getThreadCpuTime(caller) - began < share / 4L;
            low = Math.max(low, up);
            none = Math.max(none, low);
            if (up >= next) {
                step = quick ? Math.min(STEP_MOST, 2 * step) : step;
                if (cut <= low) cut = Integer.MAX_VALUE;
            } else {
                cut = Math.min(cut, next);
                step = STEP;
            }
        }
        note = String.format(Locale.ROOT, "%.2f s, none in %d, %s", (THREADS.getThreadCpuTime(caller) - before) / 1.0e9, none, lane.log());
        return none;
    }

    public int none() {
        return none;
    }

    public String note() {
        return note;
    }
}
