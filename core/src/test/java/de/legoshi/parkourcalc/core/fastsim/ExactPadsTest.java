package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertArrayEquals;

public class ExactPadsTest {

    private static final int MOST = 40;
    private static final double CLIMB = 1.25;

    private static List<ProofMap.Pad> pads(Random random, int count) {
        List<ProofMap.Pad> out = new ArrayList<ProofMap.Pad>();
        for (int i = 0; i < count; i++) {
            double x = random.nextInt(50) - 25;
            double z = random.nextInt(50) - 25;
            double y = random.nextInt(24) / 2.0;
            double wide = random.nextInt(20) == 0 ? 9.0 : 1.6;
            out.add(new ProofMap.Pad(x, x + wide, z, z + 1.6, y, y, false, false));
        }
        return out;
    }

    private static double gap(ProofMap.Pad a, ProofMap.Pad b) {
        double dx = Math.max(0.0, Math.max(a.x0 - b.x1, b.x0 - a.x1));
        double dz = Math.max(0.0, Math.max(a.z0 - b.z1, b.z0 - a.z1));
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static ExactPads.Hop hop(List<ProofMap.Pad> pads) {
        return new ExactPads.Hop() {
            @Override
            public int ticks(int known, int open, int most) {
                ProofMap.Pad to = pads.get(known);
                ProofMap.Pad from = pads.get(open);
                if (to.low - from.high > CLIMB) return ProofMap.NEVER;
                return Math.max(least(gap(from, to)), (int) Math.ceil(Math.max(0.0, from.low - to.high)));
            }

            @Override
            public int least(double gap) {
                return Math.max(1, (int) Math.ceil(gap / 0.36));
            }

            @Override
            public double[] reach() {
                double[] out = new double[MOST];
                for (int n = 1; n < MOST; n++) out[n] = 0.36 * n + 1.0e-9;
                return out;
            }

            @Override
            public boolean rises(double knownLow, double knownHigh, double openLow, double openHigh, boolean springs) {
                return knownLow - openHigh <= CLIMB;
            }
        };
    }

    private static int[] plain(int[] first, int[] atLeast, int[] last, ExactPads.Hop hop) {
        int[] value = first.clone();
        for (int i = 0; i < value.length; i++) if (value[i] > last[i]) value[i] = ProofMap.NEVER;
        for (boolean moved = true; moved; ) {
            moved = false;
            for (int k = 0; k < value.length; k++) {
                if (value[k] > MOST) continue;
                for (int i = 0; i < value.length; i++) {
                    int n = Math.max(atLeast[i], value[k] + hop.ticks(k, i, MOST));
                    if (n >= value[i] || n > last[i]) continue;
                    value[i] = n;
                    moved = true;
                }
            }
        }
        for (int i = 0; i < value.length; i++) if (value[i] > MOST) value[i] = ProofMap.NEVER;
        return value;
    }

    @Test
    public void bucketsGiveTheSameTicksAsAllPairs() {
        Random random = new Random(3L);
        for (int round = 0; round < 20; round++) {
            List<ProofMap.Pad> pads = pads(random, 300);
            int[] first = new int[pads.size()];
            Arrays.fill(first, ProofMap.NEVER);
            for (int i = 0; i < 1 + random.nextInt(3); i++) first[random.nextInt(first.length)] = random.nextInt(4);
            int[] atLeast = new int[first.length];
            for (int i = 0; i < atLeast.length; i++) if (first[i] == ProofMap.NEVER && random.nextInt(3) == 0) atLeast[i] = random.nextInt(MOST);
            ExactPads.Hop hop = hop(pads);
            int[] last = new int[first.length];
            Arrays.fill(last, MOST);
            assertArrayEquals(plain(first, atLeast, last, hop), new ExactPads(pads, null).spread(first, atLeast, MOST, hop));
            for (int i = 0; i < last.length; i++) last[i] = random.nextInt(MOST + 2) - 1;
            assertArrayEquals(plain(first, atLeast, last, hop), new ExactPads(pads, null).spread(first, atLeast, last, MOST, hop));
        }
    }

    @Test(expected = CancellationException.class)
    public void aStopEndsIt() {
        List<ProofMap.Pad> pads = pads(new Random(3L), 600);
        ExactPads grid = new ExactPads(pads, () -> true);
        for (int i = 0; i < 1000; i++) grid.check();
    }
}
