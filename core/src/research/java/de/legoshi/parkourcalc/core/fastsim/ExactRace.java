package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;

final class ExactRace implements ExactRun.Decide {

    private static final double[] ROOM = {0.0, 1.0e-4, 0.0, 1.0e-3};

    private static final boolean GUIDED = !"false".equals(System.getProperty("pkc.race.guide"));
    private static final boolean TREE = !"false".equals(System.getProperty("pkc.race.tree"));
    private static final boolean CHAIN = Boolean.getBoolean("pkc.race.chain");
    private final ExactCase problem;
    private final int racers;
    private final long most;
    private final List<FastPlayer> guide;
    List<ExactLand.Move> found;
    String note = "";
    long notLanded;
    Consumer<List<ExactLand.Move>> each;
    private static final long WALK = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.race.walk", "3")));
    private volatile boolean over;
    private boolean thinned;
    private int answer = UNKNOWN;

    ExactRace(ExactCase problem, int racers, long most, List<FastPlayer> guide) {
        this.problem = problem;
        this.racers = racers;
        this.most = most;
        this.guide = guide;
    }

    private void race(int seed, ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) {
        ExactLandDecide one = new ExactLandDecide(problem, () -> over, most);
        one.before = learn -> {
            learn.dice = seed == 0 ? null : new Random(seed);
            learn.margin = ROOM[seed % ROOM.length];
            learn.guide = GUIDED && seed % 2 == 1 ? guide : null;
        };
        if (Boolean.getBoolean("pkc.race.say")) one.say = line -> System.out.println("RACE " + seed + " " + line);
        long begin = System.nanoTime();
        int end;
        try {
            end = one.decide(trail, open, nanos);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        synchronized (this) {
            notLanded += one.failed;
            if (over) return;
            if (end == UNKNOWN || end == REFUSED && ROOM[seed % ROOM.length] > 0.0) return;
            over = true;
            answer = end;
            if (end == FOUND) found = one.found;
            note = String.format(Locale.ROOT, " walk %d %s %.1f s", seed, end == FOUND ? "lands" : "refuses", (System.nanoTime() - begin) / 1e9);
        }
    }

    private void many(int seed, ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) {
        long end = System.nanoTime() + nanos;
        for (int s = seed + 1; System.nanoTime() < end; s += racers) {
            final Random dice = new Random(s);
            final double margin = ROOM[s % ROOM.length];
            ExactLandDecide one = new ExactLandDecide(problem, () -> false, WALK);
            one.before = learn -> {
                learn.dice = dice;
                learn.margin = margin;
            };
            int verdict;
            try {
                verdict = one.decide(trail, open, end - System.nanoTime());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            synchronized (this) {
                notLanded += one.failed;
                if (verdict == REFUSED && margin == 0.0) return;
                if (verdict != FOUND) continue;
                answer = FOUND;
                found = one.found;
                each.accept(one.found);
            }
        }
    }

    private void tree(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) {
        ExactRivalDecide one = new ExactRivalDecide(problem, () -> over, most);
        long begin = System.nanoTime();
        int end;
        try {
            end = one.decide(trail, open, nanos);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        synchronized (this) {
            if (over || end == UNKNOWN) return;
            over = true;
            answer = end;
            if (end == FOUND) found = one.found;
            note = String.format(Locale.ROOT, " tree %s %.1f s", end == FOUND ? "lands" : "refuses", (System.nanoTime() - begin) / 1e9);
        }
    }

    private boolean plain() {
        return problem.modes == null && problem.world.rules() == MovementRules.V1_8_9;
    }

    @Override
    public boolean thinned() {
        return thinned;
    }

    @Override
    public int thin(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        thinned = false;
        if (!CHAIN || !plain()) return UNKNOWN;
        ExactRivalDecide one = new ExactRivalDecide(problem, () -> false, nanos);
        one.probing = true;
        int end = one.decide(trail, open, nanos);
        if (end == FOUND) found = one.found;
        if (end != UNKNOWN) note = " questions " + (end == FOUND ? "land" : "refuse");
        thinned = end == UNKNOWN && one.thinned();
        return end;
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        over = false;
        answer = UNKNOWN;
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < racers; i++) {
            final int seed = i;
            Thread thread = new Thread(() -> {
                if (each == null) race(seed, trail, open, nanos);
                else many(seed, trail, open, nanos);
            });
            thread.start();
            threads.add(thread);
        }
        if (TREE && each == null && plain()) {
            Thread thread = new Thread(() -> tree(trail, open, nanos));
            thread.start();
            threads.add(thread);
        }
        for (Thread thread : threads) thread.join();
        return answer;
    }
}
