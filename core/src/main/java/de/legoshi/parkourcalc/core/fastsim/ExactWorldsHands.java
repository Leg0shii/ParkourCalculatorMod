package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactWorldsHands {

    private ExactWorldsHands() {
    }

    static List<int[]> of(List<PressedBlocks> all) {
        List<int[]> out = new ArrayList<int[]>();
        for (PressedBlocks moved : all) {
            if (moved.ticks != PressedBlocks.FOREVER) continue;
            for (int[] at : moved.hatches) {
                boolean known = false;
                for (int[] other : out) known |= Arrays.equals(other, at);
                if (!known) out.add(at);
            }
        }
        return out;
    }
}
