package de.legoshi.parkourcalc.core.concurrent;

import java.util.concurrent.CancellationException;

public final class RunGroup {

    private static volatile boolean halting;

    private final Members members;

    public RunGroup(String name) {
        ThreadGroup outside = Thread.currentThread().getThreadGroup();
        while (outside instanceof Members) {
            outside = outside.getParent();
        }
        members = new Members(outside, name);
    }

    private static final class Members extends ThreadGroup {
        private volatile boolean halted;

        private Members(ThreadGroup outside, String name) {
            super(outside, name);
            setMaxPriority(Thread.MIN_PRIORITY);
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            if (!(halted && error instanceof CancellationException)) {
                super.uncaughtException(thread, error);
            }
        }
    }

    public static void check() {
        if (halting) {
            ThreadGroup own = Thread.currentThread().getThreadGroup();
            if (own instanceof Members && ((Members) own).halted) {
                throw new CancellationException("stopped");
            }
        }
    }

    public Thread thread(String name, Runnable body) {
        Thread t = new Thread(members, body, name);
        t.setDaemon(true);
        t.setPriority(members.getMaxPriority());
        return t;
    }

    public void halt() {
        halting = true;
        members.halted = true;
        members.interrupt();
    }

    public boolean halted() {
        return members.halted;
    }
}
