package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

public final class PlanLoose {

    public static final class Config {
    }



    public PlanLoose(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        origin.copy();
    }

    public static void together(int crew, Runnable worker) {
        AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 1; i < crew; i++) {
            Thread t = new Thread(worker, "pkc-route-loose-" + i);
            t.setDaemon(true);
            t.setUncaughtExceptionHandler((thread, problem) -> failure.compareAndSet(null, problem));
            t.start();
            helpers.add(t);
        }
        worker.run();
        boolean interrupted = false;
        for (Thread t : helpers) {
            while (t.isAlive()) {
                try {
                    t.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Throwable problem = failure.get();
        if (problem instanceof CancellationException) {
            throw (CancellationException) problem;
        }
        if (problem != null) {
            throw new IllegalStateException("loose plan search failed: " + problem + " at " + Arrays.stream(problem.getStackTrace()).limit(4).map(StackTraceElement::toString).collect(Collectors.joining(" < ")), problem);
        }
    }

}
