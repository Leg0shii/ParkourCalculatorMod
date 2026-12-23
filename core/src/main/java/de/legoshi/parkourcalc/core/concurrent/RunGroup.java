package de.legoshi.parkourcalc.core.concurrent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.LockSupport;

public final class RunGroup {

    private static final int PRIORITY = Math.max(Thread.MIN_PRIORITY, Math.min(Thread.NORM_PRIORITY, Integer.getInteger("pkc.run.priority", Thread.MIN_PRIORITY)));
    private static final int SHOWN_FRAMES = 4;

    private static final class Members extends ThreadGroup {
        private volatile boolean halted;
        private volatile int turns;
        private final boolean keepsPace;

        Members(ThreadGroup parent, String name, boolean keepsPace) {
            super(parent, name);
            this.keepsPace = keepsPace;
            setMaxPriority(PRIORITY);
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            if (!(halted && error instanceof CancellationException)) super.uncaughtException(thread, error);
        }
    }

    private static final long TURN_NANOS = 10_000_000L;
    private static final List<RunGroup> ENDING = new ArrayList<RunGroup>();
    private static final List<RunGroup> SLOWED = new ArrayList<RunGroup>();
    private static volatile boolean watched;

    private final Members members;
    private final Members urgent;

    public RunGroup(String name) {
        members = new Members(outside(), name, false);
        urgent = new Members(members, name + "-urgent", true);
    }

    private static ThreadGroup outside() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();
        for (ThreadGroup g = group; g != null; g = g.getParent()) {
            if (g instanceof Members) return g.getParent();
        }
        return group;
    }

    public static void check() {
        if (watched) checkOwn();
    }

    private static void checkOwn() {
        if (inHalted()) throw new CancellationException("stopped");
        int turns = ownTurns();
        if (turns > 1) awaitTurn(turns);
    }

    private static int ownTurns() {
        for (ThreadGroup g = Thread.currentThread().getThreadGroup(); g != null; g = g.getParent()) {
            if (!(g instanceof Members)) continue;
            Members m = (Members) g;
            if (m.keepsPace) return 0;
            if (m.turns > 0) return m.turns;
        }
        return 0;
    }

    private static void awaitTurn(int turns) {
        long round = turns * TURN_NANOS;
        long at = (System.nanoTime() + Thread.currentThread().getId() * TURN_NANOS) % round;
        if (at >= TURN_NANOS) LockSupport.parkNanos(round - at);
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
        return thread(members, name, body);
    }

    public Thread urgent(String name, Runnable body) {
        return thread(urgent, name, body);
    }

    private Thread thread(Members members, String name, Runnable body) {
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
            SLOWED.remove(this);
            watched = true;
        }
        members.interrupt();
    }

    public void takeTurns(int turns) {
        if (members.turns == turns) return;
        synchronized (ENDING) {
            members.turns = turns;
            SLOWED.remove(this);
            if (turns > 1 && !members.halted) SLOWED.add(this);
            watched = !ENDING.isEmpty() || !SLOWED.isEmpty();
        }
    }

    public static boolean sweep() {
        if (!watched) return true;
        synchronized (ENDING) {
            for (int i = ENDING.size() - 1; i >= 0; i--) {
                if (ENDING.get(i).alive() == 0) ENDING.remove(i);
                else ENDING.get(i).members.interrupt();
            }
            watched = !ENDING.isEmpty() || !SLOWED.isEmpty();
            return ENDING.isEmpty();
        }
    }

    public int alive() {
        return living().size();
    }

    public int working() {
        int n = 0;
        for (Thread t : living()) if (t.getState() == Thread.State.RUNNABLE) n++;
        return n;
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
