package de.legoshi.parkourcalc.core.fastsim;

final class ProofNode {

    final int tick;
    final double y;
    final double vy;
    final boolean ground;
    final int cellX;
    final int cellZ;
    ProofSet set;

    ProofNode(int tick, double y, double vy, boolean ground, int cellX, int cellZ, ProofSet set) {
        this.tick = tick;
        this.y = y;
        this.vy = vy;
        this.ground = ground;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.set = set;
    }
}
