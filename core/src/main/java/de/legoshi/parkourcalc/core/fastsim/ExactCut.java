package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class ExactCut {


    private static final int EARLY = 2;

    public final int less;
    public final double wide;
    public final double tall;

    private final List<FastPlayer> path;

    public ExactCut(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, int less, double wide, double tall, BooleanSupplier stop) {
        this.path = path;
        this.less = less;
        this.wide = wide;
        this.tall = tall;
    }

    private final class Tube implements ExactLookAhead {

        private final double[][][] boxes;
        private final int horizon;

        private Tube(int horizon) {
            this.horizon = horizon;
            boxes = new double[horizon + 1][][];
            for (int t = 0; t <= horizon; t++) {
                List<double[]> here = new ArrayList<double[]>();
                for (int i = Math.max(0, t + Math.min(0, less) - EARLY); i <= Math.min(path.size() - 1, t + Math.max(0, less) + EARLY); i++) {
                    FastPlayer at = path.get(i);
                    here.add(new double[] {at.posX - wide, at.posX + wide, at.posZ - wide, at.posZ + wide, at.posY - tall, at.posY + tall});
                }
                boxes[t] = here.toArray(new double[0][]);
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
            for (double[] b : boxes[horizon - ticksLeft]) {
                if (x1 >= b[0] && x0 <= b[1] && z1 >= b[2] && z0 <= b[3] && node.high >= b[4] && node.low <= b[5]) return false;
            }
            return true;
        }
    }

}
