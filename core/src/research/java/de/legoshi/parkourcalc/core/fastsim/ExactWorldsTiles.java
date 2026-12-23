package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class ExactWorldsTiles {

    private static final double HALF = ProofRuleLines.HALF;
    private static final double EDGE = 1.0e-6;
    private static final double TALL = 1.8;

    private ExactWorldsTiles() {
    }

    public static void main(String[] args) {
        int rounds = args.length > 0 ? Integer.parseInt(args[0]) : 200;
        Random random = new Random(Long.getLong("pkc.tiles.seed", 1L));
        long tiles = 0;
        long joined = 0;
        long walls = 0;
        long floors = 0;
        long partitions = 0;
        int shown = 0;
        for (int n = 0; n < rounds; n++) {
            FastWorld world = ProofWalks.arena(random, 0, 0);
            List<FastWorld> worlds = ProofRuleLines.distinct(ProofWalks.changing(world, random, 24), world);
            int[] low = {world.minX(), ProofWalks.FLOOR - 3, world.minZ()};
            int[] high = {world.maxX(), ProofWalks.FLOOR + 7, world.maxZ()};
            ProofTiles all = new ProofTiles(worlds, low, high);
            for (int k = 0; k < 12; k++) {
                boolean ground = random.nextInt(4) == 0;
                double y = ProofWalks.FLOOR + (ground ? random.nextInt(3) : random.nextDouble() * 3.0);
                double vy = ground ? -0.0784 : random.nextDouble() * 0.7 - 0.3;
                double least = ground ? y - 1.0 : y + Math.min(vy, 0.0);
                ProofTiles.Partition p = all.of(y, vy, ground);
                partitions++;
                int nz = p.atZ.length + 1;
                java.util.Map<ProofTiles.Tile, String[]> known = new java.util.IdentityHashMap<ProofTiles.Tile, String[]>();
                for (int a = 1; a < p.atX.length; a++) {
                    for (int c = 1; c < p.atZ.length; c++) {
                        ProofTiles.Tile t = p.tile[a * nz + c];
                        String[] own = told(worlds, 0.5 * (p.atX[a - 1] + p.atX[a]), y, least, 0.5 * (p.atZ[c - 1] + p.atZ[c]));
                        String[] old = known.get(t);
                        if (old == null) {
                            known.put(t, own);
                            tiles++;
                            continue;
                        }
                        joined++;
                        boolean wall = !old[0].equals(own[0]);
                        boolean floor = !old[1].equals(own[1]);
                        if (wall) walls++;
                        if (floor) floors++;
                        if (!wall && !floor || shown++ >= 3) continue;
                        System.out.println("MIXED y " + y + " tile " + Arrays.toString(new double[] {t.x0, t.x1, t.z0, t.z1}) + " solid " + old[0] + " and " + own[0] + " floor " + old[1] + " and " + own[1]);
                    }
                }
            }
        }
        System.out.println("TILES rounds " + rounds + " partitions " + partitions + " tiles " + tiles + " joined cells " + joined + " solid in other worlds " + walls + " other floor " + floors);
    }

    private static String[] told(List<FastWorld> worlds, double x, double y, double least, double z) {
        StringBuilder solid = new StringBuilder();
        StringBuilder floor = new StringBuilder();
        for (FastWorld w : worlds) {
            solid.append(ProofWalks.boxes(w, x - HALF, y + EDGE, z - HALF, x + HALF, y + TALL - EDGE, z + HALF).isEmpty() ? '-' : 'X');
            double top = Double.NEGATIVE_INFINITY;
            for (double[] b : ProofWalks.boxes(w, x - HALF, y - 1.0 + EDGE, z - HALF, x + HALF, y + EDGE, z + HALF)) if (b[4] <= y + EDGE && b[4] > least) top = Math.max(top, b[4]);
            floor.append(top).append(' ');
        }
        return new String[] {solid.toString(), floor.toString()};
    }
}
