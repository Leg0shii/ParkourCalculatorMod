package de.legoshi.parkourcalc.core.routesearch;

final class WindowThrift {

    static final int EVOLVE = 0;
    static final int CROSS = 1;
    static final int WALLS = 2;
    static final int INTO = 3;
    static final int REST = 4;
    static final int ANSWER = 5;
    private static final int STAGES = 6;

    private static final double SHARE = 0.1;
    private static final long FREE = 200000L;

    private final long[] work = new long[STAGES];
    private final int[] hits = new int[STAGES];
    private long allWork;
    private int allHits;

    boolean pays(int stage) {
        return work[stage] < FREE || (hits[stage] + 1.0) * allWork >= SHARE * (allHits + 1.0) * work[stage];
    }

    boolean spent(int stage, long ticks, boolean hit) {
        work[stage] += ticks;
        hits[stage] += hit ? 1 : 0;
        return hit;
    }

    void tried(long ticks, boolean hit) {
        allWork += ticks;
        allHits += hit ? 1 : 0;
    }
}
