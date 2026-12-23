package de.legoshi.parkourcalc.core.concurrent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

public final class RunGroup {

    private static final int PRIORITY = Math.max(Thread.MIN_PRIORITY, Math.min(Thread.NORM_PRIORITY, Integer.getInteger("pkc.run.priority", Thread.MIN_PRIORITY)));
    private static final int SHOWN_FRAMES = 4;

    private static final class Members extends ThreadGroup {
        private volatile boolean halted;

        Members(ThreadGroup parent, String name) {
            super(parent, name);
            setMaxPriority(PRIORITY);
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            if (!(halted && error instanceof CancellationException)) super.uncaughtException(thread, error);
        }
    }

    private static final List<RunGroup> ENDING = new ArrayList<RunGroup>();
    private static volatile boolean ending;

    private final Members members;

    public RunGroup(String name) {
        members = new Members(outside(), name);
    }

    private static ThreadGroup outside() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();
        for (ThreadGroup g = group; g != null; g = g.getParent()) {
            if (g instanceof Members) return g.getParent();
        }
        return group;
    }

    public static void check() {
        if (ending) checkOwn();
    }

    private static void checkOwn() {
        if (inHalted()) throw new CancellationException("stopped");
    }

    private static boolean inHalted() {
        for (ThreadGroup g = Thread.currentThread().getThreadGroup(); g != null; g = g.getParent()) {
            if (g instanceof Members && ((Members) g).halted) return true;
        }
        return false;
    }

    public ThreadGroup threads() {
        return members;
    }

    public boolean halted() {
        return members.halted;
    }

    public Thread thread(String name, Runnable body) {
        Thread t = new Thread(members, body, name);
        t.setDaemon(true);
        t.setPriority(members.getMaxPriority());
        return t;
    }

    public void halt() {
        synchronized (ENDING) {
            if (members.halted) return;
            members.halted = true;
            ENDING.add(this);
            ending = true;
        }
        members.interrupt();
    }

    public static boolean sweep() {
        if (!ending) return true;
        synchronized (ENDING) {
            for (int i = ENDING.size() - 1; i >= 0; i--) {
                if (ENDING.get(i).alive() == 0) ENDING.remove(i);
                else ENDING.get(i).members.interrupt();
            }
            ending = !ENDING.isEmpty();
            return !ending;
        }
    }

    public int alive() {
        return living().size();
    }

    private List<Thread> living() {
        Thread[] seen = new Thread[members.activeCount() + 16];
        int n = members.enumerate(seen, true);
        while (n == seen.length) {
            seen = new Thread[2 * seen.length];
            n = members.enumerate(seen, true);
        }
        List<Thread> living = new ArrayList<Thread>(n);
        for (int i = 0; i < n; i++) if (seen[i] != Thread.currentThread()) living.add(seen[i]);
        return living;
    }

    public String busy(int most) {
        StringBuilder sb = new StringBuilder();
        int told = 0;
        for (Thread t : living()) {
            if (told++ == most) break;
            StackTraceElement[] at = t.getStackTrace();
            sb.append(sb.length() == 0 ? "" : ", ").append(t.getName());
            for (int i = 0; i < Math.min(SHOWN_FRAMES, at.length); i++) {
                String type = at[i].getClassName();
                sb.append(i == 0 ? " " : " < ").append(type.substring(type.lastIndexOf('.') + 1)).append('.').append(at[i].getMethodName()).append(':').append(at[i].getLineNumber());
            }
        }
        return sb.toString();
    }
}
