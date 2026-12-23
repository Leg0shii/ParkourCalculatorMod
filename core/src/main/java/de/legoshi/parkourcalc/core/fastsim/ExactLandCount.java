package de.legoshi.parkourcalc.core.fastsim;

import java.util.IdentityHashMap;
import java.util.Map;

final class ExactLandCount implements ExactLearn.Order {

    private static final double NONE = -1.0;

    private final ExactLearn walk;
    private final double share;
    private final Map<ExactLearn.Spot, Double> ways = new IdentityHashMap<ExactLearn.Spot, Double>();

    ExactLandCount(ExactLearn walk, double share) {
        this.walk = walk;
        this.share = share;
    }

    @Override
    public synchronized double cost(ExactLearn.Spot from, ExactLearn.Edge edge) {
        double ways = ways(edge.to);
        return ways == NONE ? 1000.0 : -share * ways;
    }

    synchronized double ways(ExactLearn.Spot spot) {
        if (spot == null) return 0.0;
        Double had = ways.get(spot);
        if (had != null) return had;
        synchronized (walk.spots) {
            if (spot.edges == null) walk.expand(spot);
        }
        double most = NONE;
        double sum = 0.0;
        for (ExactLearn.Edge e : spot.edges) {
            if (e.closed) continue;
            double one = ways(e.to);
            if (one == NONE) continue;
            if (one > most) {
                sum = most == NONE ? 1.0 : 1.0 + sum * StrictMath.exp(most - one);
                most = one;
            } else {
                sum += StrictMath.exp(one - most);
            }
        }
        double out = most == NONE ? NONE : most + StrictMath.log(sum);
        ways.put(spot, out);
        return out;
    }
}
