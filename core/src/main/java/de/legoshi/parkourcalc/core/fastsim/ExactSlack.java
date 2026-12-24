package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactSlack {

    private static final int LESS = 4;
    private static final int NARROW = 30;

    static final class Spot {
        int from;
        double ratio = 1.0;
        double left = 1.0;
        int less = LESS;
        int wide = NARROW;

    }

    private final List<Spot> spots = new ArrayList<Spot>();

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        for (Spot s : spots) out.append(out.length() > 0 ? " " : "").append(s.from).append(':').append(Math.round(10.0 * s.ratio * s.left) / 10.0);
        return out.toString();
    }
}
