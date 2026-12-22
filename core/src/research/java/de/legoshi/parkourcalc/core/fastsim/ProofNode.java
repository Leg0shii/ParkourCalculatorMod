package de.legoshi.parkourcalc.core.fastsim;

final class ProofNode {

    final int tick;
    final double y;
    final double vy;
    final boolean ground;
    final int cellX;
    final int cellZ;
    ProofSet set;
    double low;
    double high;
    final ProofTiles.Tile tile;

    ProofNode(int tick, double y, double vy, boolean ground, int cellX, int cellZ, ProofSet set) {
        this(tick, y, vy, ground, cellX, cellZ, set, null);
    }

    ProofNode(int tick, double y, double vy, boolean ground, int cellX, int cellZ, ProofSet set, ProofTiles.Tile tile) {
        this.tick = tick;
        this.y = y;
        this.low = y;
        this.high = y;
        this.vy = vy;
        this.ground = ground;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.set = set;
        this.tile = tile;
    }
}
