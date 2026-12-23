package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactWorldsBuried {

    private static final double REACH = 0.21 + 1.0e-6;

    private final List<int[]> late = new ArrayList<int[]>();

    ExactWorldsBuried(List<FastWorld> worlds, int[] low, int[] high) {
        if (worlds.size() < 2) return;
        FastWorld first = worlds.get(0);
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int y = low[1]; y <= high[1] + 2; y++) {
                    boolean whole = whole(first.at(x, y, z));
                    for (int i = 1; i < worlds.size(); i++) {
                        if (whole(worlds.get(i).at(x, y, z)) == whole) continue;
                        late.add(new int[] {x, y, z});
                        break;
                    }
                }
            }
        }
    }

    boolean any() {
        return !late.isEmpty();
    }

    boolean pushed(FastWorld world, double[] low, double[] high, double feet) {
        int middle = (int) Math.floor(feet + 0.5);
        for (int[] cell : late) {
            if (cell[1] != middle && cell[1] != middle + 1) continue;
            if (high[0] + REACH < cell[0] || low[0] - REACH > cell[0] + 1 || high[1] + REACH < cell[2] || low[1] - REACH > cell[2] + 1) continue;
            if (whole(world.at(cell[0], cell[1], cell[2]))) return true;
        }
        return false;
    }

    private static boolean whole(BlockKind kind) {
        for (int i = 0; i < kind.boxCount; i++) {
            int q = 6 * i;
            double[] b = kind.boxes;
            if (b[q] <= 0 && b[q + 1] <= 0 && b[q + 2] <= 0 && b[q + 3] >= 1 && b[q + 4] >= 1 && b[q + 5] >= 1) return true;
        }
        return false;
    }
}
