package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

public final class RouteFinish {

    public enum Answer {NONE, SHORTER, OPEN}

    private static final InputRow.Key[] KEYS = {InputRow.Key.W, InputRow.Key.S, InputRow.Key.A, InputRow.Key.D, InputRow.Key.JUMP, InputRow.Key.SNEAK, InputRow.Key.SPRINT};
    private static final int[] BITS = {FastMovement.W, FastMovement.S, FastMovement.A, FastMovement.D, FastMovement.JUMP, FastMovement.SNEAK, FastMovement.SPRINT};
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final long LOOK_NANOS = 1_000_000L;
    private static final long WALL = 4L;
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
    private volatile List<InputRow> rows;
    private volatile int none;
    private int asked = Integer.MAX_VALUE;
    private String note = "";

    public RouteFinish(FastWorld world, FastWorld[] worlds, FastPlayer start, AABB goal, ExactLane.Door door, BooleanSupplier stopped) {
        this.world = world;
        this.worlds = worlds;
        this.start = start.copy();
        this.goal = goal;
        this.door = door;
        this.stopped = stopped;
    }

    public Answer shorter(int[] keys, float[] yaws, long nanos) {
        if (none >= keys.length - 1) return Answer.NONE;
        if (keys.length > LONGEST) return Answer.OPEN;
        rows = rows(keys, yaws, start);
        asked = Math.min(asked, keys.length - 1);
        long caller = Thread.currentThread().getId();
        long[] looked = {System.nanoTime()};
        long before = THREADS.getThreadCpuTime(caller);
        ExactLane.Config c = new ExactLane.Config();
        c.climbs = false;
        c.tailNanos = 0L;
        c.longest = LONGEST;
        c.nanos = nanos * WALL;
        c.threads = 1;
        c.alone = 1;
        c.memory = memory;
        c.stopped = () -> {
            if (stopped.getAsBoolean()) return true;
            long now = System.nanoTime();
            if (now - looked[0] < LOOK_NANOS) return false;
            looked[0] = now;
            return THREADS.getThreadCpuTime(caller) - before > nanos;
        };
        c.door = (k, y) -> {
            if (!door.found(k, y)) return false;
            rows = rows(k, y, start);
            return true;
        };
        ExactLane lane = new ExactLane(world, worlds, start, goal, () -> rows, c);
        lane.run();
        int ticks = rows.size();
        if (lane.noneBelow(ticks) || lane.verdict().shortest(ticks)) none = Math.max(none, ticks - 1);
        note = String.format(Locale.ROOT, "%.2f s, %s", (THREADS.getThreadCpuTime(caller) - before) / 1.0e9, lane.note());
        return none >= ticks - 1 ? Answer.NONE : ticks < keys.length ? Answer.SHORTER : Answer.OPEN;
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
        ExactLane lane = new ExactLane(world, worlds, start, goal, () -> rows, c);
        String why = lane.covered();
        if (!why.isEmpty()) {
            note = why;
            return none;
        }
        int low = Math.max(from - 1, 0);
        int cut = Integer.MAX_VALUE;
        int step = STEP;
        long share = FIRST_NANOS;
        while (!over.getAsBoolean()) {
            int most = best.getAsInt() > 0 ? best.getAsInt() - 1 : LONGEST;
            if (low >= most) break;
            int next = Math.min(most, cut == Integer.MAX_VALUE ? low + step : Math.max(low + 1, low + (cut - low) / 2));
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
                cut = next;
                step = STEP;
            }
        }
        note = String.format(Locale.ROOT, "%.2f s, none in %d, %s", (THREADS.getThreadCpuTime(caller) - before) / 1.0e9, none, lane.log());
        return none;
    }

    public boolean wasAsked(int ticks) {
        return asked <= ticks;
    }

    public int none() {
        return none;
    }

    public String note() {
        return note;
    }

    private static List<InputRow> rows(int[] keys, float[] yaws, FastPlayer start) {
        List<InputRow> rows = new ArrayList<InputRow>(keys.length);
        for (int t = 0; t < keys.length; t++) {
            InputRow row = new InputRow();
            for (int i = 0; i < KEYS.length; i++) row.setKeyActive(KEYS[i], (keys[t] & BITS[i]) != 0);
            row.setYaw(yaws[t]);
            row.setYawLocked(true);
            row.setSpeedAmplifier(start.speed);
            row.setSlownessAmplifier(start.slowness);
            row.setJumpBoostAmplifier(start.jumpBoost);
            rows.add(row);
        }
        return rows;
    }
}
