package de.legoshi.parkourcalc.core.routesearch;

final class PlanCrewShare {

    private long ended;
    private long starts;
    private int running;

    void begins(long now) {
        running++;
        starts += now;
    }

    void ends(long now, long took) {
        running--;
        starts = running == 0 ? 0L : starts - now + took;
        ended += took;
    }

    long taken(long now) {
        return ended + running(now);
    }

    long running(long now) {
        return running == 0 ? 0L : running * now - starts;
    }
}
