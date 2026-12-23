package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;

public class ExactTilesTest {

    private static final double HEIGHT = 1.8F;
    private static final double[] OFFS = {0.0, 1.0e-12, 5.0e-9, -5.0e-9, 9.0e-8, -9.0e-8, 2.0e-7, -2.0e-7, 0.05, -0.05};
    private static final double[] SPEEDS = {0.0, -0.0784000015258789, 0.03684800296020513, 0.11760000228881837, 0.42F, -0.5};

    private static String text(ProofTiles.Partition p) {
        StringBuilder out = new StringBuilder(Arrays.toString(p.atX)).append(Arrays.toString(p.atZ));
        for (ProofTiles.Tile t : p.tile) out.append(' ').append(t.id);
        return out.toString();
    }

    @Test
    public void partitionDoesNotDependOnTheStatesAskedBefore() {
        for (int seed = 0; seed < 6; seed++) {
            Random random = new Random(seed);
            FastWorld world = seed % 2 == 0 ? ProofWalks.ladderArena(random, 0, 0) : ProofWalks.thinArena(random, 0, 0);
            int[] low = {-1, world.minY() + 1, -1};
            int[] high = {8, world.maxY() - 1, 8};
            ProofTiles shared = new ProofTiles(Collections.singletonList(world), low, high);
            List<double[]> states = new ArrayList<double[]>();
            for (double level = low[1] + 2; level < high[1] - 2; level += 0.5) {
                for (double off : OFFS) {
                    for (double vy : SPEEDS) {
                        states.add(new double[] {level - HEIGHT + off, vy, 0});
                        states.add(new double[] {level + off, vy, 0});
                    }
                    states.add(new double[] {level + off, -0.0784000015258789, 1});
                }
            }
            Collections.shuffle(states, random);
            for (double[] s : states) {
                String alone = text(new ProofTiles(shared, ProofTiles.LIMIT).of(s[0], s[1], s[2] == 1));
                assertEquals("seed " + seed + " state " + Arrays.toString(s), alone, text(shared.of(s[0], s[1], s[2] == 1)));
            }
        }
    }
}
