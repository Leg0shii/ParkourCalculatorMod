package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.function.BooleanSupplier;

public final class RouteSoloChain implements RouteEngine {

    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloChainQuietMs", 15000L) * 1_000_000L;
    private static final long MOST_NANOS = Long.getLong("pkc.route.soloChainMostMs", 90000L) * 1_000_000L;

    private static final long SECOND_NANOS = Long.getLong("pkc.route.soloChainSecondMs", 8000L) * 1_000_000L;
    private static final int THREADS = Integer.getInteger("pkc.route.longChainThreads", 2);
    private static final String SECOND = System.getProperty("pkc.route.soloChainSecond", "");
    private static final long NAP = 20L;
    private static final int MOST_THREADS = Integer.getInteger("pkc.route.soloChainThreads", Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 4)));

    private volatile int shortest = Integer.MAX_VALUE;
    private volatile long gainedAt;
    private Thread second;
    private final boolean alone;

    public RouteSoloChain() {
        this(false);
    }

    RouteSoloChain(boolean alone) {
        this.alone = alone;
    }

    @Override
    public boolean search(Task task, Found found) {
        long began = System.nanoTime();
        FastPlayer origin = task.origin();
        origin.follows = true;
        origin.facing = origin.yaw;
        RouteChain[] chain = new RouteChain[1];
        BooleanSupplier over = () -> {
            long now = System.nanoTime();
            return task.over() || now - began > MOST_NANOS || gainedAt != 0L && now - gainedAt > QUIET_NANOS;
        };
        Found both = (keys, yaws) -> take(found, keys, yaws);
        RouteChain.Config c = new RouteChain.Config();
        c.threads = task.threads;
        c.growsTo = alone ? Math.max(THREADS, MOST_THREADS) : MOST_THREADS;
        c.growsSoon = alone && THREADS > 1;
        c.climbs = true;
        c.rushes = true;
        c.exactEnough = true;
        c.exactRefuses = true;
        c.drySwims = true;
        c.cancelled = () -> {
            int best = task.bestTicks();
            if (best > 0 && chain[0] != null) {
                chain[0].shorterThan(best);
            }
            if (gainedAt != 0L || System.nanoTime() - began > SECOND_NANOS) {
                second(task, both, over);
            }
            return over.getAsBoolean();
        };
        c.onRoute = (keys, yaws) -> both.take(keys, FacingTurn.followed(origin.yaw, yaws));
        chain[0] = new RouteChain(task.world, task.worlds, origin, task.goal, c);
        RouteChain.Result out = chain[0].run();
        tells("CHAIN ENDS " + (System.nanoTime() - began) / 1_000_000L + " ms, " + out.note);
        if (!over.getAsBoolean()) {
            second(task, both, over);
        }
        rests(over);
        return shortest < Integer.MAX_VALUE && !task.over();
    }

    private synchronized boolean take(Found found, int[] keys, float[] yaws) {
        if (keys.length >= shortest || !found.take(keys, yaws)) {
            return false;
        }
        shortest = keys.length;
        gainedAt = System.nanoTime();
        return true;
    }

    private synchronized void second(Task task, Found found, BooleanSupplier over) {
        if (second == null && !alone && !SECOND.isEmpty()) {
            Task own = new Task(task.world, task.worlds, task.origin(), task.goal, 1, task::bestTicks, over, Thread::new);
            second = task.beside(() -> {
                boolean done = RouteParts.named(SECOND, RouteEngine.class).get().search(own, found);
                tells("SECOND ENDS " + done);
            });
        }
    }

    private static void tells(String text) {
        if (Boolean.getBoolean("pkc.chain.note")) {
            System.out.println(text);
        }
    }

    private void rests(BooleanSupplier over) {
        while (second != null && second.isAlive() && !over.getAsBoolean()) {
            try {
                second.join(NAP);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
