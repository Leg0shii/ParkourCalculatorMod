package de.legoshi.parkourcalc.core.fastsim;

final class ExactBlocksGame {

    static final ExactBlocksGame V1_8_9 = new ExactBlocksGame(MovementRules.V1_8_9);

    static final double LOW = MovementRules.LOW_HEIGHT;

    final double speedCut;
    final double sneakProbe;
    final boolean lowSneak;
    final boolean bouncyBeds;
    final boolean hatchLadders;

    private ExactBlocksGame(MovementRules rules) {
        speedCut = rules.speedCut;
        sneakProbe = rules.sneakProbe;
        lowSneak = rules.lowSneak;
        bouncyBeds = rules.bouncyBeds;
        hatchLadders = rules.hatchLadders;
    }

    static ExactBlocksGame of(FastWorld world) {
        MovementRules rules = world.rules();
        if (rules == MovementRules.V1_8_9) return V1_8_9;
        return new ExactBlocksGame(rules);
    }

    static boolean covers(FastWorld world) {
        return world.rules() == MovementRules.V1_8_9 || world.rules() == MovementRules.V1_12_2;
    }

    double cut(double speed) {
        return Math.abs(speed) < speedCut ? 0.0D : speed;
    }

    boolean climbs(FastWorld world, int x, int y, int z) {
        BlockKind kind = world.at(x, y, z);
        return kind.has(BlockKind.LADDER) || hatchLadders && kind.has(BlockKind.HATCH) && kind.climbsFrom(world.at(x, y - 1, z));
    }

    double bounce(BlockKind below) {
        return below.has(BlockKind.SLIME) ? 1.0D : bouncyBeds && below.has(BlockKind.BED) ? MovementRules.BED_BOUNCE : 0.0D;
    }

    boolean bounces(BlockKind kind) {
        return kind.has(BlockKind.SLIME) || bouncyBeds && kind.has(BlockKind.BED);
    }

    boolean grips(BlockKind kind) {
        return kind.has(BlockKind.LADDER) || hatchLadders && kind.has(BlockKind.HATCH);
    }
}
