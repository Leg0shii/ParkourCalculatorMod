package de.legoshi.parkourcalc.core;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

final class RouteCrew {

    private static final boolean RANKS = Boolean.getBoolean("pkc.route.ranks");
    private static final int FIRST = Thread.NORM_PRIORITY;
    private static final int SECOND = Integer.getInteger("pkc.route.secondRank", 3);
    private static final int REST = Integer.getInteger("pkc.route.restRank", 1);

    enum Rank { LEAD, SECOND, REST }

    private static final class Lane {
        long spent;
        int running;
    }

    private final ThreadGroup home;
    private final ThreadGroup second;
    private final ThreadGroup rest;
    private final Map<String, Lane> lanes = new LinkedHashMap<String, Lane>();
    private final boolean ranks;
    private boolean yielding;

    RouteCrew() {
        this(RANKS);
    }

    RouteCrew(boolean ranks) {
        this.ranks = ranks;
        ThreadGroup home = Thread.currentThread().getThreadGroup();
        second = group(home, "pkc-route-second");
        rest = group(home, "pkc-route-rest");
        this.home = home;
    }

    private static ThreadGroup group(ThreadGroup home, String name) {
        ThreadGroup[] known = new ThreadGroup[home.activeGroupCount() + 8];
        int n = home.enumerate(known, false);
        for (int i = 0; i < n; i++) {
            if (!known[i].getName().equals(name)) continue;
            known[i].setMaxPriority(FIRST);
            return known[i];
        }
        return new ThreadGroup(home, name);
    }

    <T> T make(Rank rank, Supplier<T> maker) {
        AtomicReference<T> made = new AtomicReference<T>();
        AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
        Thread t = thread(rank, "pkc-route-make", () -> {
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

    Thread thread(Rank rank, String name, Runnable body) {
        ThreadGroup group = rank == Rank.LEAD ? null : rank == Rank.SECOND ? second : rest;
        Thread t = new Thread(group, body, name);
        t.setDaemon(true);
        if (group != null) t.setPriority(Math.min(FIRST, group.getMaxPriority()));
        return t;
    }

    synchronized void yieldToLead() {
        if (yielding || !ranks) return;
        yielding = true;
        second.setMaxPriority(SECOND);
        rest.setMaxPriority(REST);
        lower(second, "", SECOND);
        lower(rest, "", REST);
        lower(home, "pkc-route-worker-", REST);
    }

    private static void lower(ThreadGroup group, String names, int priority) {
        Thread[] threads = new Thread[2 * group.activeCount() + 16];
        int n = group.enumerate(threads, true);
        for (int i = 0; i < n; i++) {
            if (threads[i].getName().startsWith(names) && threads[i].getPriority() > priority) threads[i].setPriority(priority);
        }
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
