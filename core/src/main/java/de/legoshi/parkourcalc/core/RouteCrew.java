package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

final class RouteCrew {

    private static final class Lane {
        long spent;
        int running;
    }

    private RunGroup group = new RunGroup("pkc-route-run");
    private final Map<String, Lane> lanes = new LinkedHashMap<String, Lane>();

    private synchronized RunGroup group() {
        RunGroup.check();
        if (group.halted()) group = new RunGroup("pkc-route-run");
        return group;
    }

    synchronized RunGroup running() {
        return group;
    }

    <T> T make(Supplier<T> maker) {
        AtomicReference<T> made = new AtomicReference<T>();
        AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
        Thread t = thread("pkc-route-make", () -> {
            try {
                made.set(maker.get());
            } catch (Throwable e) {
                failed.set(e);
            }
        });
        t.start();
        boolean interrupted = false;
        while (t.isAlive()) {
            try {
                t.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        Throwable thrown = failed.get();
        if (thrown instanceof RuntimeException) throw (RuntimeException) thrown;
        if (thrown instanceof Error) throw (Error) thrown;
        return made.get();
    }

    Thread thread(String name, Runnable body) {
        return group().thread(name, body);
    }

    Thread urgent(String name, Runnable body) {
        return group().urgent(name, body);
    }

    synchronized long enter(String lane) {
        Lane l = lanes.get(lane);
        if (l == null) lanes.put(lane, l = new Lane());
        l.running++;
        return System.nanoTime();
    }

    synchronized void leave(String lane, long since, int threads) {
        Lane l = lanes.get(lane);
        l.running--;
        l.spent += (System.nanoTime() - since) * threads;
    }

    synchronized String ledger() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Lane> e : lanes.entrySet()) {
            sb.append(sb.length() == 0 ? "" : ", ").append(e.getKey()).append(String.format(Locale.ROOT, " %.1f", e.getValue().spent / 1e9));
            if (e.getValue().running > 0) sb.append('+');
        }
        return sb.toString();
    }
}
