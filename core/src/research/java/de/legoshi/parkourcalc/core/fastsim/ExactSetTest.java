package de.legoshi.parkourcalc.core.fastsim;

import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class ExactSetTest {

    @Test
    public void freeWeightsHoldEveryPoint() {
        weights(false, Integer.getInteger("pkc.proofset.sequences", 3000));
    }

    @Test
    public void freeWeightsHoldEveryPointOfPairedSets() {
        weights(true, Integer.getInteger("pkc.proofset.sequences", 3000) / 20);
    }

    private static void weights(boolean paired, int sequences) {
        Random random = new Random(Long.getLong("pkc.proofset.seed", 1L));
        long checks = 0;
        double loose = 0;
        long rows = 0;
        for (int n = 0; n < sequences; n++) {
            double far = n % 2 == 0 ? 0 : 500;
            double[] start = {far * random.nextGaussian(), far * random.nextGaussian(), 0.2 * random.nextGaussian(), 0.2 * random.nextGaussian()};
            ProofSet set = ProofSet.point(start[0], start[1], start[2], start[3], paired);
            List<double[]> cloud = new ArrayList<>();
            for (int i = 0; i < 400; i++) cloud.add(start);
            int length = 3 + random.nextInt(25);
            for (int step = 0; step < length; step++) {
                double radius = random.nextInt(8) == 0 ? 0.13 : 0.026;
                double keep = random.nextInt(8) == 0 ? 0.6F * 0.91F : 0.91F;
                set = set.push(radius).advance(Double.NaN, Double.NaN, keep, keep);
                List<double[]> next = new ArrayList<>();
                for (double[] s : cloud) {
                    double turn = random.nextDouble() * 2 * Math.PI;
                    double vx = s[2] + radius * Math.cos(turn);
                    double vz = s[3] + radius * Math.sin(turn);
                    next.add(new double[]{s[0] + vx, s[1] + vz, vx * keep, vz * keep});
                }
                if (random.nextInt(4) == 0) {
                    int axis = random.nextInt(2);
                    double limit = next.get(0)[axis];
                    boolean over = random.nextBoolean();
                    set = over ? set.cutPlace(axis, Double.NEGATIVE_INFINITY, limit) : set.cutPlace(axis, limit, Double.POSITIVE_INFINITY);
                    next.removeIf(s -> over ? s[axis] > limit : s[axis] < limit);
                    while (next.size() < 400) next.add(next.get(random.nextInt(next.size())));
                }
                cloud = next;
                for (int row = 0; row < 12; row++) {
                    double[] w = new double[4];
                    for (int i = 0; i < 4; i++) w[i] = random.nextInt(5) == 0 ? 0 : random.nextGaussian() * (i < 2 ? 1 : Math.pow(10, random.nextInt(2)));
                    double most = set.support(w[0], w[1], w[2], w[3]);
                    double reached = Double.NEGATIVE_INFINITY;
                    for (double[] s : cloud) reached = Math.max(reached, w[0] * s[0] + w[1] * s[1] + w[2] * s[2] + w[3] * s[3]);
                    double size = Math.abs(w[0]) + Math.abs(w[1]) + Math.abs(w[2]) + Math.abs(w[3]);
                    assertTrue("sequence " + n + " step " + step + " " + most + " under " + reached, reached <= most + 1e-9 * size);
                    loose += (most - reached) / (size + 1e-9);
                    rows++;
                    checks += cloud.size();
                }
            }
        }
        System.out.println("paired " + paired + " points " + checks + " mean room " + loose / rows);
    }
}
