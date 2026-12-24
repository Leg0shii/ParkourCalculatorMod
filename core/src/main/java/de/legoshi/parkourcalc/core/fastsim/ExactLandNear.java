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
