package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.function.Consumer;

final class ProofRules {

    static final int PAD = 3;
    private static final int PAD_Y = 5;

    interface Wanted {
        boolean level(double y, double vy, boolean ground);
    }

    Wanted wanted;
    boolean unsupported;
    ProofLiquids liquids;
    final ExactWater water;
    int horizon;
    boolean leftRegion;
    final ProofRuleLines linesX;
    final ProofRuleLines linesZ;
    final double[] region;
    final FastPlayer constants;
    private final FastWorld[] timeline;
    private final FastWorld world;
    ProofTiles tiles;

    ProofRules(FastWorld[] timeline, FastWorld world, double[] region) {
        this(timeline, world, region, new FastPlayer());
    }

    ProofRules(FastWorld[] timeline, FastWorld world, double[] region, FastPlayer start) {
        this.timeline = timeline;
        this.world = world;
        this.region = region.clone();
        this.constants = start.copy();
        int[] low = {floor(region[0]) - PAD, floor(region[1]) - PAD_Y, floor(region[2]) - PAD};
        int[] high = {floor(region[3]) + PAD, floor(region[4]) + PAD_Y, floor(region[5]) + PAD};
        List<FastWorld> worlds = ProofRuleLines.distinct(timeline, world);
        ProofRuleLines[] lines = ProofRuleLines.build(worlds, low, high);
        this.linesX = lines[0];
        this.linesZ = lines[1];
        this.tiles = new ProofTiles(worlds, low, high);
        this.water = Boolean.getBoolean("pkc.exact.water") && ExactWater.holdsLiquid(worlds, region) ? new ExactWater() : null;
        if (start.inWater && water == null || start.inWeb) unsupported = true;
    }

    int cellX(double x) {
        return linesX.cell(x);
    }

    int cellZ(double z) {
        return linesZ.cell(z);
    }

    int cellX(FastPlayer p) {
        return linesX.cell(p.posX, p.minX, p.maxX);
    }

    int cellZ(FastPlayer p) {
        return linesZ.cell(p.posZ, p.minZ, p.maxZ);
    }

    double[] spanX(int cell) {
        return new double[] {linesX.low(cell), linesX.high(cell)};
    }

    double[] spanZ(int cell) {
        return new double[] {linesZ.low(cell), linesZ.high(cell)};
    }

    ProofTiles.Tile tile(ProofNode node) {
        if (node.tile != null) return node.tile;
        return new ProofTiles.Tile(-1, linesX.low(node.cellX), linesX.high(node.cellX), linesZ.low(node.cellZ), linesZ.high(node.cellZ));
    }

    boolean inTile(ProofNode node, FastPlayer p) {
        ProofTiles.Tile t = tile(node);
        double x = linesX.inside(cellX(p), p.posX, p.posX);
        double z = linesZ.inside(cellZ(p), p.posZ, p.posZ);
        return x >= t.x0 - ProofRuleLines.SAME && x <= t.x1 + ProofRuleLines.SAME && z >= t.z0 - ProofRuleLines.SAME && z <= t.z1 + ProofRuleLines.SAME;
    }

    FastWorld worldAt(int tick) {
        return timeline == null || timeline.length == 0 ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    void step(ProofNode node, Consumer<ProofNode> out) {
        new ProofRuleStep(this, node, out).run();
    }

    static int floor(double v) {
        int i = (int) v;
        return v < (double) i ? i - 1 : i;
    }
}
