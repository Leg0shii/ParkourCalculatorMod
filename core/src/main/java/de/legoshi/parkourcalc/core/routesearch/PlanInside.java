package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class PlanInside {

    private static final double TOUCH = 1.0e-6;

    static boolean holds(FastPlayer p, double[] rects, int at, double bottom, double top) {
        return p.posX > rects[at] + TOUCH && p.posX < rects[at + 1] - TOUCH && p.posZ > rects[at + 2] + TOUCH && p.posZ < rects[at + 3] - TOUCH
                && p.posY + WindowScene.BODY > bottom + TOUCH && p.posY < top - TOUCH;
    }

    static boolean stays(FastPlayer[] states, int until, double[] rects, int at, double bottom, double top) {
        for (int t = 0; t < until; t++) {
            if (!holds(states[t], rects, at, bottom, top)) {
                return false;
            }
        }
        return until > 0;
    }

    private PlanInside() {
    }
}
