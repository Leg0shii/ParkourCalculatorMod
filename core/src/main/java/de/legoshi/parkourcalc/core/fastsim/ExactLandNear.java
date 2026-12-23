package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactLandNear implements ExactLookAhead {

    private final List<List<double[]>> boxes = new ArrayList<List<double[]>>();
    private final int horizon;

    ExactLandNear(List<List<FastPlayer>> routes, int horizon, int early, double wide, double tall) {
        this.horizon = horizon;
        for (int t = 0; t <= horizon; t++) {
            List<double[]> here = new ArrayList<double[]>();
            for (List<FastPlayer> route : routes) {
                int last = route.size() - 1;
                int less = Math.max(0, last - horizon);
                for (int i = Math.max(0, t - early); i <= Math.min(last, t + less + early); i++) {
                    FastPlayer at = route.get(i);
                    here.add(new double[] {at.posX - wide, at.posX + wide, at.posZ - wide, at.posZ + wide, at.posY - tall, at.posY + tall});
                }
            }
            boxes.add(here);
        }
    }

    static ExactLearn.Order along(List<List<FastPlayer>> routes, int horizon) {
        return (from, edge) -> {
            double best = Double.MAX_VALUE;
            for (List<FastPlayer> route : routes) {
                int last = route.size() - 1;
                int less = Math.max(0, last - horizon);
                for (int i = Math.max(1, edge.to.tick - 1); i <= Math.min(last, edge.to.tick + less + 1); i++) {
                    FastPlayer at = route.get(i);
                    FastPlayer before = route.get(i - 1);
                    double early = Math.max(0, Math.max(edge.to.tick - i, i - edge.to.tick - less));
                    double cost = 0.3 * early + Math.abs(at.posY - edge.to.y) + 3.0 * Math.abs(at.motionY - edge.to.vy) + (at.onGround == edge.to.ground ? 0.0 : 0.5)
                            + 2.0 * Math.max(0.0, edge.all.off(before.posX, before.posZ, at.posX, at.posZ)) - 0.01 * edge.all.step.push + (edge.all.creeps() ? 0.05 : 0.0);
                    best = Math.min(best, cost);
                }
            }
            return best;
        };
    }

    @Override
    public boolean always() {
        return true;
    }

    @Override
    public boolean swims() {
        return true;
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        double x0 = -node.set.support(-1, 0, 0);
        double x1 = node.set.support(1, 0, 0);
        double z0 = -node.set.support(0, -1, 0);
        double z1 = node.set.support(0, 1, 0);
        for (double[] b : boxes.get(horizon - ticksLeft)) {
            if (x1 >= b[0] && x0 <= b[1] && z1 >= b[2] && z0 <= b[3] && node.high >= b[4] && node.low <= b[5]) return false;
        }
        return true;
    }
}
