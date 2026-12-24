package de.legoshi.parkourcalc.core.route.model;

public final class Movement1122 extends Movement189 {

    public Movement1122(FastWorld world) {
        super(world);
    }

    @Override
    public MovementRules rules() {
        return MovementRules.V1_12_2;
    }

    @Override
    double speedCut() {
        return MovementRules.SPEED_CUT_1_12;
    }

    @Override
    double sneakProbe() {
        return MovementRules.STEP_HEIGHT;
    }

    @Override
    int sprintTicks() {
        return 0;
    }

    @Override
    boolean lowSneak() {
        return true;
    }

    @Override
    boolean foldedYaw() {
        return true;
    }

    @Override
    boolean bouncyBeds() {
        return true;
    }

    @Override
    boolean hatchLadders() {
        return true;
    }

    @Override
    boolean openLiquidEdge() {
        return true;
    }

    @Override
    boolean wideGather() {
        return true;
    }

    @Override
    boolean facedFlow() {
        return true;
    }

    @Override
    int climbNear() {
        return BlockKind.LADDER | FastWorld.NEAR_HATCH;
    }
}
