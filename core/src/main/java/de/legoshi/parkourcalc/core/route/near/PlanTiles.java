package de.legoshi.parkourcalc.core.route.near;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PlanTiles {
    static final int MOST_CELLS = 1 << 20;
    private final double[][] blocks;
    public final Map<Long, List<double[]>> near = new HashMap<Long, List<double[]>>();
    public int gridX;
    public int gridZ;
    public int gridWide;
    public int gridDeep;
    public List<double[]>[] grid;

    private PlanTiles(double[][] blocks) {
        this.blocks = blocks;
        for (double[] b : blocks) {
            for (int x = (int) Math.floor(b[0]); x <= Math.floor(b[1]); x++) {
                for (int z = (int) Math.floor(b[2]); z <= Math.floor(b[3]); z++) {
                    near.computeIfAbsent(key(x, z), k -> new ArrayList<double[]>()).add(b);
                }
            }
        }
        grid();
    }

    public static PlanTiles of(PlanMap map, PlanMap whole) {
        PlanMap keeper = whole.blocks == map.blocks ? whole : map;
        PlanTiles known = keeper.tiles;
        if (known == null || known.blocks != map.blocks) {
            known = new PlanTiles(map.blocks);
            keeper.tiles = known;
        }
        return known;
    }

    @SuppressWarnings("unchecked")
    private void grid() {
        int fromX = Integer.MAX_VALUE;
        int fromZ = Integer.MAX_VALUE;
        int toX = Integer.MIN_VALUE;
        int toZ = Integer.MIN_VALUE;
        for (long key : near.keySet()) {
            fromX = Math.min(fromX, (int) (key >> 32));
            toX = Math.max(toX, (int) (key >> 32));
            fromZ = Math.min(fromZ, (int) key);
            toZ = Math.max(toZ, (int) key);
        }
        if (near.isEmpty() || (toX - (long) fromX + 1) * (toZ - (long) fromZ + 1) > MOST_CELLS) {
            return;
        }
        gridX = fromX;
        gridZ = fromZ;
        gridWide = toX - fromX + 1;
        gridDeep = toZ - fromZ + 1;
        grid = new List[gridWide * gridDeep];
        near.forEach((key, blocks) -> grid[((int) (key >> 32) - gridX) * gridDeep + (int) (long) key - gridZ] = blocks);
    }

    public static long key(double x, double z) {
        return (long) Math.floor(x) << 32 ^ (int) Math.floor(z) & 0xffffffffL;
    }
}
