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
    int heightMode;
    double soft;
    boolean branches = Boolean.getBoolean("pkc.proof.branches");
    int sectors;
    boolean unsupported;
    ProofLiquids liquids;
    final ExactWater water;
    int horizon;
    boolean leftRegion;
    final ProofRuleLines linesX;
    final ProofRuleLines linesZ;
    final double[] region;
    final FastPlayer constants;
    final ExactBlocksEffects effects;
    final ExactBlocksGame game;
    private final FastWorld[] timeline;
    private final FastWorld world;
    private static final int[] PLAIN = {0};
    final ExactWorldsModes modes;
    int mode;
    private double[][] clicked;
    private double[] pressing;
    ProofTiles tiles;

    final ExactWorldsBuried buried;

    ProofRules(FastWorld[] timeline, FastWorld world, double[] region) {
        this(timeline, world, region, new FastPlayer());
    }

    ProofRules(FastWorld[] timeline, FastWorld world, double[] region, FastPlayer start) {
        this(timeline, world, region, start, null);
    }

    ProofRules(FastWorld[] timeline, FastWorld world, double[] region, FastPlayer start, ExactWorldsModes modes) {
        this.modes = modes;
        this.timeline = timeline;
        this.world = world;
        this.region = region.clone();
        this.constants = start.copy();
        this.effects = ExactBlocksEffects.of(constants, world);
        this.game = effects.game;
        if (!ExactBlocksGame.covers(world)) unsupported = true;
        int[] low = {floor(region[0]) - PAD, floor(region[1]) - PAD_Y, floor(region[2]) - PAD};
        int[] high = {floor(region[3]) + PAD, floor(region[4]) + PAD_Y, floor(region[5]) + PAD};
        List<FastWorld> worlds = ExactWorlds.distinct(timeline, world, modes == null ? null : modes.others(), Integer.MAX_VALUE);
        ProofRuleLines[] lines = ProofRuleLines.build(worlds, low, high);
        this.linesX = lines[0];
        this.linesZ = lines[1];
        this.tiles = new ProofTiles(worlds, low, high);
        this.buried = new ExactWorldsBuried(worlds, low, high);
        this.water = ExactWater.ON && ExactWater.holdsLiquid(worlds, region) ? new ExactWater(worlds) : null;
        this.tiles.leap = effects.leap;
        if (start.inWater && water == null || buried(worldAt(0), start)) unsupported = true;
    }

    private static boolean buried(FastWorld world, FastPlayer p) {
        for (int x = floor(p.minX) - 1; x <= floor(p.maxX) + 1; x++) {
            for (int y = floor(p.minY) - 1; y <= floor(p.maxY); y++) {
                for (int z = floor(p.minZ) - 1; z <= floor(p.maxZ) + 1; z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = ProofRuleLines.box(kind, q, x, y, z);
                        if (p.maxX - b[0] > ProofRuleLines.SAME && b[3] - p.minX > ProofRuleLines.SAME && p.maxY - b[1] > ProofRuleLines.SAME
                                && b[4] - p.minY > ProofRuleLines.SAME && p.maxZ - b[2] > ProofRuleLines.SAME && b[5] - p.minZ > ProofRuleLines.SAME) return true;
                    }
                }
            }
        }
        return false;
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

    FastWorld[] worldsAt(ProofNode node) {
        return modes == null ? new FastWorld[] {worldAt(node.tick)} : modes.worlds(node);
    }

    void enter(ProofNode node, int mode) {
        this.mode = mode;
        clicked = modes == null ? null : modes.clicked(node, mode);
    }

    int[] modesOf(ProofNode node) {
        clicked = null;
        unsupported |= modes != null && modes.crowded(node);
        return modes == null ? PLAIN : modes.from(node);
    }

    FastWorld[] worldsBefore(int tick) {
        return modes == null ? new FastWorld[] {worldAt(Math.max(0, tick - 1))} : modes.every(Math.max(0, tick - 1));
    }

    FastWorld worldAt(int tick) {
        return modes == null ? ExactWorlds.at(timeline, world, tick) : modes.at(mode, tick);
    }

    int gait(int gait, int tick) {
        return modes == null ? gait : ExactWorldsModes.gait(gait, modes.closed(mode, tick));
    }

    void step(ProofNode node, Consumer<ProofNode> out) {
        if (clicked == null) {
            new ProofRuleStep(this, node, out).run();
            return;
        }
        for (double[] place : clicked) {
            ProofSet set = node.set.cutPlaces(place);
            if (set == null || set.empty()) continue;
            pressing = place;
            new ProofRuleStep(this, node.with(set), out).run();
        }
        pressing = null;
    }

    double[] pressing() {
        return pressing;
    }

    static int floor(double v) {
        int i = (int) v;
        return v < (double) i ? i - 1 : i;
    }
}
