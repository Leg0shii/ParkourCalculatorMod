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

    private static List<ProofSet> parts(List<double[]> cloud, ExactSetShape shape, Random random) {
        List<ProofSet> parts = new ArrayList<>();
        for (int i = 0; i < 4; i++) parts.add(null);
        for (int i = 0; i < cloud.size(); i++) {
            double[] s = cloud.get(i);
            int at = random.nextInt(4);
            ProofSet one = ProofSet.point(shape, s[0], s[1], s[2], s[3], false);
            if (parts.get(at) == null) parts.set(at, one);
            else parts.get(at).join(one);
        }
        parts.removeIf(p -> p == null);
        return parts;
    }

    private static void weights(boolean paired, int sequences) {
        Random random = new Random(Long.getLong("pkc.proofset.seed", 1L));
        ExactSetShape[] shapes = {ExactSetShape.of(8, 2, 3), ExactSetShape.of(16, 2, 3), ExactSetShape.of(32, 12, 12), ExactSetShape.of(16, 1, 6)};
        long checks = 0;
        double loose = 0;
        long rows = 0;
        for (int n = 0; n < sequences; n++) {
            double far = n % 2 == 0 ? 0 : 500;
            double[] start = {far * random.nextGaussian(), far * random.nextGaussian(), 0.2 * random.nextGaussian(), 0.2 * random.nextGaussian()};
            ProofSet set = ProofSet.point(shapes[n % shapes.length], start[0], start[1], start[2], start[3], paired);
            List<double[]> cloud = new ArrayList<>();
            for (int i = 0; i < 400; i++) cloud.add(start);
            int length = 3 + random.nextInt(25);
            for (int step = 0; step < length; step++) {
                double radius = random.nextInt(8) == 0 ? 0.13 : 0.026;
                double keep = random.nextInt(8) == 0 ? 0.6F * 0.91F : 0.91F;
                boolean leap = random.nextInt(6) == 0;
                double weakest = 0.25 + 0.1 * random.nextDouble();
                double strongest = weakest + 0.05 * random.nextDouble();
                int count = 1 + random.nextInt(12);
                int which = random.nextInt(count);
                set = (leap ? set.push(new ExactSector(weakest, strongest, which, count)) : set.push(radius)).advance(Double.NaN, Double.NaN, keep, keep);
                List<double[]> next = new ArrayList<>();
                for (double[] s : cloud) {
                    double turn = leap ? (2 * which - 1 + 2 * random.nextDouble()) * Math.PI / count : random.nextDouble() * 2 * Math.PI;
                    double size = leap ? weakest + (strongest - weakest) * random.nextDouble() : radius;
                    double vx = s[2] + size * Math.cos(turn);
                    double vz = s[3] + size * Math.sin(turn);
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
                if (random.nextInt(6) == 0) {
                    ProofSet other = set.in(shapes[random.nextInt(shapes.length)]);
                    int kind = random.nextInt(5);
                    if (kind == 0) set = other;
                    else if (kind == 1) set = set.meet(other);
                    else if (kind == 2) other.join(set);
                    else if (kind == 4) set = set.meetAny(parts(cloud, set.shape, random));
                    else assertTrue(set.meets(other));
                    if (kind == 2) set = other;
                    assertTrue("sequence " + n + " step " + step, set != null && !set.empty());
                }
                for (double[] s : cloud) assertTrue("sequence " + n + " step " + step, set.contains(s[0], s[1], s[2], s[3], 1e-9));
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
