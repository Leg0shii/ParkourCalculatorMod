package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

final class ExactAttackHands {

    private static final String[] KINDS = {"minecraft:trapdoor", "minecraft:trapdoor", "minecraft:trapdoor", "minecraft:fence_gate"};

    private final List<int[]> hands = new ArrayList<int[]>();
    private final FastWorld world;

    ExactAttackHands(Random random, FastWorld bare) {
        world = bare.copy();
        int many = 1 + random.nextInt(5);
        int x = bare.minX() + 3 + random.nextInt(ProofWalks.SIZE - 3);
        int z = bare.minZ() + 3 + random.nextInt(ProofWalks.SIZE - 3);
        for (int i = 0; i < many; i++) {
            int[] at = {x + random.nextInt(3) - 1, ProofWalks.FLOOR + random.nextInt(4), z + random.nextInt(3) - 1};
            boolean taken = false;
            for (int[] other : hands) taken |= other[0] == at[0] && other[1] == at[1] && other[2] == at[2];
            if (taken) continue;
            BlockKind bareKind = BlockKind.of(KINDS[random.nextInt(KINDS.length)], random.nextInt(16), 0.6F, new double[0]);
            world.set(at[0], at[1], at[2], BlockKind.of(bareKind.id, bareKind.meta, 0.6F, PressedBlocks.box(bareKind, false, (bareKind.meta & 4) != 0)));
            hands.add(at);
        }
    }

    FastWorld world() {
        return world;
    }

    FastWorld[] times(Random random, int many) {
        FastWorld[] out = new FastWorld[many];
        FastWorld now = world;
        for (int t = 0; t < many; t++) {
            for (int[] at : hands) if (random.nextInt(4) == 0) now = PressedBlocks.turned(now, at);
            out[t] = now;
        }
        return out;
    }

    ExactAttackWitness taken(ExactAttackWitness w) {
        w.shut = world;
        w.presses = Collections.<ExactWorldsModes.Press>emptyList();
        w.hands = hands;
        return w;
    }
}
