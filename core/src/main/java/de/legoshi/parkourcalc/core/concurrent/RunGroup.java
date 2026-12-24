package de.legoshi.parkourcalc.core.concurrent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;

public final class RunGroup {

    private static final int PRIORITY = Math.max(Thread.MIN_PRIORITY, Math.min(Thread.NORM_PRIORITY, Integer.getInteger("pkc.run.priority", Thread.MIN_PRIORITY)));
    private static final int SHOWN_FRAMES = 4;

    private static final class Members extends ThreadGroup {
        private volatile boolean halted;
        private volatile int turns;
        private final boolean keepsPace;
        private final RunGroup run;
        private final RunGate.Share share = new RunGate.Share();
        private final Map<String, Members> lanes = new ConcurrentHashMap<String, Members>();

        Members(RunGroup run, ThreadGroup parent, String name, boolean keepsPace) {
            super(parent, name);
            this.run = run;
            this.keepsPace = keepsPace;
            setMaxPriority(PRIORITY);
        }

        private Members lane(String name) {
            return lanes.computeIfAbsent(name, n -> new Members(run, this, n, keepsPace));
        }

        @Override
        public void uncaughtException(Thread thread, Throwable error) {
            if (!(inHalted() && error instanceof CancellationException)) super.uncaughtException(thread, error);
        }
    }

    private static final long LOOK_NANOS = Long.getLong("pkc.run.ledgerMs", 50L) * 1_000_000L;
    private static final long REST_NANOS = 100_000_000L;
    private static final int QUIET_LOOKS = 40;
    private static final long TURN_NANOS = 10_000_000L;
    private static final List<RunGroup> ENDING = new ArrayList<RunGroup>();
    private static final List<RunGroup> SLOWED = new ArrayList<RunGroup>();
    private static final RunGate.Pace FREE = new RunGate.Pace(null, null);
    private static final ThreadLocal<RunGate.Pace> PACE = ThreadLocal.withInitial(RunGroup::ownPace);
    private static volatile boolean watched;

    private final Members members;
    private final Members urgent;
    private final LaneLedger ledger = new LaneLedger();
    private final RunGate gate = new RunGate();
    private volatile boolean paused;
    private boolean looking;
    private boolean joined;

    public RunGroup(String name) {
        members = new Members(this, outside(), name, false);
        urgent = new Members(this, members, name + "-urgent", true);
    }

    private static ThreadGroup outside() {
        ThreadGroup outside = Thread.currentThread().getThreadGroup();
        for (ThreadGroup g = outside; g != null; g = g.getParent()) {
            if (g instanceof Members) outside = g.getParent();
        }
        return outside;
    }

    public static void check() {
        if (watched) checkOwn();
    }

    public static void checkHalted() {
        RunGroup run = pace().run;
        if (run != null && run.members.halted) throw new CancellationException("stopped");
    }

    private static void checkOwn() {
        RunGate.Pace own = pace();
        RunGroup run = own.run;
        if (run == null) return;
        if (run.members.halted) throw new CancellationException("stopped");
        if (run.paused) run.rest();
        if (own.share == null) return;
        if (run.gate.most() > 0) {
            if (RunGate.clock - own.until >= 0L) run.gate.await(own, run);
        } else {
            int turns = run.members.turns;
            if (turns > 1) awaitTurn(turns);
        }
    }

    public static boolean first(boolean first) {
        RunGate.Pace own = pace();
        boolean before = own.first;
        if (own != FREE) own.first = first;
        return before;
    }

    private static RunGate.Pace pace() {
        Thread thread = Thread.currentThread();
        if (!(thread instanceof Worker)) return PACE.get();
        Worker worker = (Worker) thread;
        if (worker.pace == null) worker.pace = ownPace();
        return worker.pace;
    }

    private static final class Worker extends Thread {
        private RunGate.Pace pace;

        Worker(ThreadGroup lane, Runnable body, String name) {
            super(lane, body, name);
        }
    }

    private static RunGate.Pace ownPace() {
        for (ThreadGroup g = Thread.currentThread().getThreadGroup(); g != null; g = g.getParent()) {
            if (!(g instanceof Members)) continue;
            Members m = (Members) g;
            return new RunGate.Pace(m.run, m.keepsPace ? null : m.share);
        }
        return FREE;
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

    public Thread thread(String lane, String name, Runnable body) {
        return thread(members.lane(lane), name, body);
    }

    public Thread urgent(String lane, String name, Runnable body) {
        return thread(urgent.lane(lane), name, body);
    }

    private Thread thread(Members lane, String name, Runnable body) {
        Thread t = new Worker(lane, () -> {
            startLooking();
            try {
                body.run();
            } finally {
                ledger.look(Thread.currentThread(), lane.getName());
            }
        }, name);
        t.setDaemon(true);
        t.setPriority(lane.getMaxPriority());
        return t;
    }

    public LaneLedger ledger() {
        return ledger;
    }

    private void startLooking() {
        synchronized (ledger) {
            joined = true;
            if (looking) return;
            looking = true;
        }
        Thread t = new Thread(outside(), this::look, "pkc-run-ledger");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY);
        t.start();
    }

    private void look() {
        int quiet = 0;
        long looked = 0L;
        while (true) {
            List<Thread> living = living();
            boolean gated = gate.most() > 0;
            if (gated) gate.step(living);
            long now = System.nanoTime();
            if (living.isEmpty() || now - looked >= LOOK_NANOS) {
                looked = now;
                List<String> lanes = new ArrayList<String>(living.size());
                for (Thread t : living) lanes.add(laneOf(t));
                ledger.look(living, lanes);
                quiet = living.isEmpty() ? quiet + 1 : 0;
                synchronized (ledger) {
                    if (joined) quiet = 0;
                    joined = false;
                    if (quiet > 0 && members.halted || quiet > QUIET_LOOKS) {
                        looking = false;
                        return;
                    }
                }
            }
            LockSupport.parkNanos(gated && quiet == 0 ? RunGate.STEP_NANOS : LOOK_NANOS);
        }
    }

    private static String laneOf(Thread t) {
        ThreadGroup g = t.getThreadGroup();
        return g == null ? "ended" : g.getName();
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
            if ((turns > 1 || gate.most() > 0 || paused) && !members.halted) SLOWED.add(this);
            watched = !ENDING.isEmpty() || !SLOWED.isEmpty();
        }
    }

    public void limit(int threads) {
        if (gate.most() == threads) return;
        gate.most(threads);
        synchronized (ENDING) {
            SLOWED.remove(this);
            if ((threads > 0 || paused) && !members.halted) SLOWED.add(this);
            watched = !ENDING.isEmpty() || !SLOWED.isEmpty();
        }
    }

    public void pause(boolean on) {
        if (paused == on) return;
        synchronized (ENDING) {
            paused = on;
            SLOWED.remove(this);
            if ((on || members.turns > 1 || gate.most() > 0) && !members.halted) SLOWED.add(this);
            watched = !ENDING.isEmpty() || !SLOWED.isEmpty();
        }
        if (!on) for (Thread t : living()) LockSupport.unpark(t);
    }

    private void rest() {
        while (paused && !members.halted && !Thread.currentThread().isInterrupted()) LockSupport.parkNanos(this, REST_NANOS);
        if (members.halted) throw new CancellationException("stopped");
    }

    public boolean limited() {
        return gate.most() > 0;
    }

    public void weigh(String lane, double weight) {
        members.lane(lane).share.weight = weight;
    }

    public void hold(String lane, boolean held) {
        members.lane(lane).share.held = held;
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
