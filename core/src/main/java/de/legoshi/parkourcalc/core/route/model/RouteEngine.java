package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public interface RouteEngine {


    boolean search(Task task, Found found);

    default int firstPossibleTick() {
        return 0;
    }

    interface Found {
        boolean take(int[] keys, float[] yaws);
    }

    interface Tries {
        Tries NONE = new Tries() {
            @Override
            public double left(double x, double y, double z) {
                return Double.POSITIVE_INFINITY;
            }

            @Override
            public double least() {
                return 0.0;
            }

            @Override
            public double[] aim() {
                return new double[2];
            }

            @Override
            public void near(double far, Supplier<double[][]> way) {
            }

            @Override
            public void blocks(Consumer<RouteSight> look) {
            }
        };

        double left(double x, double y, double z);

        double least();

        double[] aim();

        void near(double far, Supplier<double[][]> way);

        void blocks(Consumer<RouteSight> look);
    }

    final class Task {
        public final FastWorld world;
        public final FastWorld[] worlds;
        public final RouteGoal goal;
        public final int threads;
        public final Tries tries;
        private final FastPlayer origin;
        private final IntSupplier best;
        private final BooleanSupplier stopped;
        private final Function<Runnable, Thread> crew;
        private IntSupplier hands;

        public Task(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, int threads, IntSupplier best, BooleanSupplier stopped,
                    Function<Runnable, Thread> crew) {
            this(world, worlds, origin, goal, threads, best, stopped, crew, Tries.NONE);
        }

        private Task(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, int threads, IntSupplier best, BooleanSupplier stopped,
                     Function<Runnable, Thread> crew, Tries tries) {
            this.world = world;
            this.worlds = worlds;
            this.origin = origin.copy();
            this.goal = goal;
            this.threads = Math.max(1, threads);
            this.best = best;
            this.stopped = stopped;
            this.crew = crew;
            this.tries = tries;
        }

        public Task tells(Tries tries) {
            return new Task(world, worlds, origin, goal, threads, best, stopped, crew, tries).with(hands);
        }

        public Task until(BooleanSupplier ends) {
            return new Task(world, worlds, origin, goal, threads, best, () -> stopped.getAsBoolean() || ends.getAsBoolean(), crew, tries).with(hands);
        }

        public Task with(IntSupplier hands) {
            this.hands = hands;
            return this;
        }

        public int hands() {
            return hands == null ? threads : hands.getAsInt();
        }

        public Task after(FastPlayer player, int ticks) {
            FastWorld[] later = worlds == null ? null : Arrays.copyOfRange(worlds, Math.min(ticks, worlds.length - 1), worlds.length);
            IntSupplier rest = () -> best.getAsInt() == 0 ? 0 : Math.max(1, best.getAsInt() - ticks);
            return new Task(later == null ? world : later[0], later, player, goal, threads, rest, stopped, crew);
        }

        public Task to(RouteGoal goal, FastWorld[] worlds, FastPlayer player, IntSupplier best, BooleanSupplier ends) {
            return new Task(worlds[0], worlds, player, goal, 1, best, () -> stopped.getAsBoolean() || ends.getAsBoolean(), crew);
        }

        public Task on(int threads) {
            return new Task(world, worlds, origin, goal, threads, best, stopped, crew, tries);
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

}
