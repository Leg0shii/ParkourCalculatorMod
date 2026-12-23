package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteJointRows;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class RouteJointLane {

    static final boolean ON = Boolean.getBoolean("pkc.route.mix");
    private static final int MOST_WAITING = 200;
    private static final long POLL_MILLIS = 10L;

    private final Queue<List<InputRow>> waiting = new ConcurrentLinkedQueue<List<InputRow>>();
    private final StringBuilder gains = new StringBuilder();
    private volatile boolean busy;
    private volatile boolean closed;
    private String note = "";

    void offer(List<InputRow> rows) {
        if (!closed && rows != null && !rows.isEmpty() && waiting.size() < MOST_WAITING) {
            waiting.add(rows);
        }
    }

    boolean busy() {
        return !closed && (busy || !waiting.isEmpty());
    }

    private void close() {
        closed = true;
        busy = false;
        waiting.clear();
    }

    String note() {
        return note;
    }

    void run(WaveRoute build, FastWorld base, FastWorld[] timeline, FastPlayer start, RouteGoal goal, BooleanSupplier resting, BooleanSupplier stopped, Consumer<List<InputRow>> onRoute) {
        if (start.speed != 0 || start.slowness != 0 || start.jumpBoost != 0) {
            close();
            return;
        }
        long began = System.nanoTime();
        RouteJointRows whole = new RouteJointRows(base, timeline, start, goal, stopped);
        try {
            while (!stopped.getAsBoolean()) {
                if (resting.getAsBoolean()) {
                    waiting.clear();
                    busy = false;
                    Thread.sleep(POLL_MILLIS);
                    continue;
                }
                busy = true;
                for (List<InputRow> rows = waiting.poll(); rows != null; rows = waiting.poll()) {
                    int[] keys = new int[rows.size()];
                    float[] yaws = new float[rows.size()];
                    build.played(rows, keys, yaws);
                    whole.add(keys, yaws, true);
                }
                boolean worked = whole.slice((keys, yaws) -> {
                    List<InputRow> rows = build.rows(keys, yaws);
                    boolean lands = rows != null && build.lands(rows);
                    gains.append(String.format(Locale.ROOT, " %d%s at %.2fs", keys.length, lands ? "" : " replay failed", (System.nanoTime() - began) / 1e9));
                    if (lands) {
                        onRoute.accept(rows);
                    }
                });
                if (!worked) {
                    busy = false;
                    Thread.sleep(POLL_MILLIS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close();
            note = whole.note() + (gains.length() == 0 ? "" : ", rows" + gains);
        }
    }
}
