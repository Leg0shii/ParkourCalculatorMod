package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntSupplier;

public interface RouteEngine {

    String NAME = System.getProperty("pkc.route.engine", "RouteSolo");
    boolean ON = !NAME.isEmpty();
    String LONG_NAME = System.getProperty("pkc.route.longEngine", "RouteLong");
    boolean LONG_ON = !LONG_NAME.isEmpty();

    boolean search(Task task, Found found);

    default int firstPossibleTick() {
        return 0;
    }

    default boolean onLadders() {
        return false;
    }

    default PlanSearch goOn(int threads, BooleanSupplier wanted) {
        return null;
    }

    interface Found {
        boolean take(int[] keys, float[] yaws);
    }

    final class Task {
        public final FastWorld world;
        public final FastWorld[] worlds;
        public final RouteGoal goal;
        public final int threads;
        private final FastPlayer origin;
        private final IntSupplier best;
        private final BooleanSupplier stopped;
        private final Function<Runnable, Thread> crew;

        public Task(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, int threads, IntSupplier best, BooleanSupplier stopped,
                    Function<Runnable, Thread> crew) {
            this.world = world;
            this.worlds = worlds;
            this.origin = origin.copy();
            this.goal = goal;
            this.threads = Math.max(1, threads);
            this.best = best;
            this.stopped = stopped;
            this.crew = crew;
        }

        public Task until(BooleanSupplier ends) {
            return new Task(world, worlds, origin, goal, threads, best, () -> stopped.getAsBoolean() || ends.getAsBoolean(), crew);
        }

        public Thread beside(Runnable work) {
            Thread t = crew.apply(work);
            t.start();
            return t;
        }

        public FastPlayer origin() {
            return origin.copy();
        }

        public int bestTicks() {
            return best.getAsInt();
        }

        public boolean over() {
            RunGroup.check();
            return stopped.getAsBoolean();
        }
    }

    static RouteEngine fresh() {
        return RouteParts.named(NAME, RouteEngine.class).get();
    }

    static RouteEngine freshLong() {
        return RouteParts.named(LONG_NAME, RouteEngine.class).get();
    }
}
