package de.legoshi.parkourcalc.core.fastsim;

final class ProofNode {

    static final int CONTACT = 1;
    static final int SLOW = 2;
    static final int BRANCH = 4;
    static final int LOW = 64;
    static final int LEAP = 128;
    static final int BRANCHES = 15 * BRANCH | 15 * LEAP;
    static final int FLAGS = CONTACT | SLOW;
    static final int SHAPE = FLAGS | LOW;

    final int tick;
    final double y;
    final double vy;
    final boolean ground;
    final int cellX;
    final int cellZ;
    final int gait;
    ProofSet set;
    double low;
    double high;
    double slow;
    double fast;
    final ProofTiles.Tile tile;
    double byV;
    boolean sprung;
    boolean crouching;
    double keepV;
    double[] past;
    int backs = 15;

    ProofNode(int tick, double y, double vy, boolean ground, int cellX, int cellZ, ProofSet set) {
        this(tick, y, vy, ground, cellX, cellZ, 0, set, null);
    }

    ProofNode with(ProofSet part) {
        ProofNode out = new ProofNode(tick, y, vy, ground, cellX, cellZ, gait, part, tile);
        out.low = low;
        out.high = high;
        out.slow = slow;
        out.fast = fast;
        out.byV = byV;
        out.sprung = sprung;
        out.crouching = crouching;
        out.keepV = keepV;
        out.past = past;
        out.backs = backs;
        return out;
    }

    static int gait(FastPlayer p) {
        return (p.collidedHorizontally ? CONTACT : 0) | (p.jumpMovementFactor == 0.02F ? SLOW : 0) | (p.lowBox ? LOW : 0);
    }

    boolean carries(FastPlayer p) {
        return (gait & FLAGS & ~gait(p)) == 0 && (ProofRuleStep.CROUCH_ALWAYS ? (gait & LOW) == (gait(p) & LOW) : (gait & LOW) <= (gait(p) & LOW));
    }

    int state() {
        return gait & ~BRANCHES;
    }

    boolean contact() {
        return (gait & CONTACT) != 0;
    }

    boolean crouched() {
        return (gait & LOW) != 0;
    }

    boolean slow() {
        return (gait & SLOW) != 0;
    }

    ProofNode(int tick, double y, double vy, boolean ground, int cellX, int cellZ, int gait, ProofSet set, ProofTiles.Tile tile) {
        this.tick = tick;
        this.y = y;
        this.low = y;
        this.high = y;
        this.vy = vy;
        this.slow = vy;
        this.fast = vy;
        this.ground = ground;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.gait = gait;
        this.set = set;
        this.tile = tile;
    }
}
