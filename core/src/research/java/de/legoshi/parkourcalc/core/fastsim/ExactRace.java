package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

final class ExactRace implements ExactRun.Decide {

    private static final double[] ROOM = {0.0, 1.0e-4, 0.0, 1.0e-3};

    private static final boolean GUIDED = !"false".equals(System.getProperty("pkc.race.guide"));
    private final ExactCase problem;
    private final int racers;
    private final long most;
    private final List<FastPlayer> guide;
    List<ExactLand.Move> found;
    String note = "";
    long notLanded;
    private volatile boolean over;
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

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        over = false;
        answer = UNKNOWN;
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < racers; i++) {
            final int seed = i;
            Thread thread = new Thread(() -> race(seed, trail, open, nanos));
            thread.start();
            threads.add(thread);
        }
        for (Thread thread : threads) thread.join();
        return answer;
    }
}
