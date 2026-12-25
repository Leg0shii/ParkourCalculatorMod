package de.legoshi.parkourcalc.core.concurrent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class SolverThreads {

    private static ExecutorService shared;

    private SolverThreads() {
    }

    public static int workerCount() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
    }

    public static int workerCount(int requested) {
        if (requested <= 0) return workerCount();
        return Math.max(1, Math.min(requested, workerCount()));
    }

    public static ThreadFactory daemonFactory(final String prefix) {
        final AtomicInteger seq = new AtomicInteger(1);
        return new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, prefix + "-" + seq.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            }
        };
    }

    public static Thread newDaemonThread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    }

    public static ExecutorService newPool(String prefix, int threads) {
        return Executors.newFixedThreadPool(Math.max(1, threads), daemonFactory(prefix));
    }

    public static ExecutorService newSingleThread(String name) {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                return newDaemonThread(r, name);
            }
        });
    }

    public static synchronized ExecutorService sharedPool() {
        if (shared == null) {
            shared = newPool("pkc-worker", workerCount());
        }
        return shared;
    }
}
