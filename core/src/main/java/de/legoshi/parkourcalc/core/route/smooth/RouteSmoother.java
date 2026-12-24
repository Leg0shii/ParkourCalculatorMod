package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public interface RouteSmoother {

    void smooth(Task task, Better better);

    interface Better {
        void take(int[] keys, float[] yaws);
    }

    final class Task {
        private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
        private static final boolean METERED = THREADS.isCurrentThreadCpuTimeSupported();
        private static final long LOOK_NANOS = 1_000_000L;

        public final FastWorld world;
        public final FastWorld[] worlds;
        public final GoalReach goal;
        public final double[] rect;
        public final int viaTick;
        public final double[] via;
        public final int threads;
        public final long coreNanos;
        private final FastPlayer origin;
        private final int[] keys;
        private final float[] yaws;
        private final BooleanSupplier stopped;
        private final AtomicLong spent = new AtomicLong();
        private final ThreadLocal<long[]> meter = ThreadLocal.withInitial(() -> new long[]{System.nanoTime(), cpu()});

        public Task(FastWorld world, FastWorld[] worlds, FastPlayer origin, GoalReach goal, double[] rect, int viaTick, double[] via,
                    int[] keys, float[] yaws, int threads, long coreNanos, BooleanSupplier stopped) {
            this.world = world;
            this.worlds = worlds;
            this.origin = origin.copy();
            this.goal = goal;
            this.rect = rect;
            this.viaTick = viaTick;
            this.via = via;
            this.keys = keys.clone();
            this.yaws = yaws.clone();
            this.threads = Math.max(1, threads);
            this.coreNanos = coreNanos;
            this.stopped = stopped;
            meter.get();
        }

        Task part(int[] from, float[] turned, long nanos) {
            return new Task(world, worlds, origin, goal, rect, viaTick, via, from, turned, threads, nanos, this::over);
        }

        public int ticks() {
            return keys.length;
        }

        public int[] keys() {
            return keys.clone();
        }

        public float[] yaws() {
            return yaws.clone();
        }

        public FastPlayer origin() {
            return origin.copy();
        }

        public FastWorld worldAt(int tick) {
            return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
        }

        public boolean over() {
            RunGroup.check();
            return stopped.getAsBoolean() || spentNanos() >= coreNanos;
        }

        public long spentNanos() {
            long[] own = meter.get();
            long now = System.nanoTime();
            if (now - own[0] < LOOK_NANOS) return spent.get();
            long used = cpu();
            long fresh = used - own[1];
            own[0] = now;
            own[1] = used;
            return spent.addAndGet(Math.max(0L, fresh));
        }

        public boolean lands(int[] keys, float[] yaws) {
            FastPlayer p = origin.copy();
            Movement189 movement = Movement189.on(worldAt(0));
            for (int t = 0; t < keys.length; t++) {
                p.yaw = yaws[t];
                movement.world(worldAt(t));
                movement.tick(p, keys[t]);
                if (via != null && t + 1 == viaTick && !within(p, via)) return false;
            }
            return goal.reached(p);
        }

        public double worth(int[] keys, float[] yaws) {
            return RouteTrend.worth(world, worlds, origin.copy(), keys, yaws);
        }

        private static boolean within(FastPlayer p, double[] rect) {
            return p.posX >= rect[0] && p.posX <= rect[1] && p.posZ >= rect[2] && p.posZ <= rect[3];
        }

        private static long cpu() {
            return METERED ? THREADS.getCurrentThreadCpuTime() : System.nanoTime();
        }
    }
}
