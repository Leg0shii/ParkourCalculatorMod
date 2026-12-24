package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.McVersion;

public final class MovementRules {

    public static final double HALF_WIDTH = 0.3F;
    public static final double WIDTH = 0.6F;
    public static final double HEIGHT = 1.8F;
    public static final double LOW_HEIGHT = 1.65F;
    public static final float CROUCH_HEIGHT = 1.5F;
    public static final double STEP_HEIGHT = 0.6F;
    public static final double GRAVITY = 0.08D;
    public static final double FALL_DRAG = 0.9800000190734863D;
    public static final float AIR_DRAG = 0.91F;
    public static final float INPUT_SCALE = 0.98F;
    public static final float SNEAK_SCALE = 0.3F;
    public static final float AIR_PUSH = 0.02F;
    public static final float SPRINT_AIR_PUSH = (float) ((double) 0.02F + (double) 0.02F * 0.3D);
    public static final float GROUND_PUSH = 0.16277136F;
    public static final double JUMP_SPEED = 0.42F;
    public static final float SPRINT_JUMP_PUSH = 0.2F;
    public static final double LADDER_SPEED = 0.15F;
    public static final double LADDER_FALL = 0.15D;
    public static final double LADDER_CLIMB = 0.2D;
    public static final double WATER_DRAG = 0.8F;
    public static final double WATER_FALL_DRAG = 0.800000011920929D;
    public static final double WATER_GRAVITY = 0.02D;
    public static final double SPEED_CUT_1_8 = 0.005D;
    public static final double SPEED_CUT_1_12 = 0.003D;
    public static final double SNEAK_PROBE_1_8 = 1.0D;
    public static final int SPRINT_TICKS_1_8 = 600;
    public static final double BED_BOUNCE = 0.6600000262260437D;

    public static final MovementRules V1_8_9 = new MovementRules("1.8.9", SPEED_CUT_1_8, SNEAK_PROBE_1_8, SPRINT_TICKS_1_8,
            false, false, false, false, false, false, false);
    public static final MovementRules V1_12_2 = new MovementRules("1.12.2", SPEED_CUT_1_12, STEP_HEIGHT, 0,
            true, true, true, true, true, true, true);
    public static final MovementRules V1_20_4 = new MovementRules("1.20.4", false);
    public static final MovementRules V1_21_3 = new MovementRules("1.21.3", false);
    public static final MovementRules V26_3 = new MovementRules("26.3", true);

    public final String version;
    public final double speedCut;
    public final double sneakProbe;
    public final int sprintTicks;
    public final boolean lowSneak;
    public final boolean foldedYaw;
    public final boolean bouncyBeds;
    public final boolean hatchLadders;
    public final boolean openLiquidEdge;
    public final boolean wideGather;
    public final boolean facedFlow;
    public final boolean joinedCut;
    public final boolean wideTable;
    public final boolean airTap;
    public final boolean lateSneak;
    public final boolean carriedPosition;
    public final double sneakHeight;
    public final boolean longAxisFirst;
    public final boolean fadingBounce;

    private MovementRules(String version, double speedCut, double sneakProbe, int sprintTicks, boolean lowSneak,
                          boolean foldedYaw, boolean bouncyBeds, boolean hatchLadders, boolean openLiquidEdge,
                          boolean wideGather, boolean facedFlow) {
        longAxisFirst = false;
        this.version = version;
        this.speedCut = speedCut;
        this.sneakProbe = sneakProbe;
        this.sprintTicks = sprintTicks;
        this.lowSneak = lowSneak;
        this.foldedYaw = foldedYaw;
        this.bouncyBeds = bouncyBeds;
        this.hatchLadders = hatchLadders;
        this.openLiquidEdge = openLiquidEdge;
        this.wideGather = wideGather;
        this.facedFlow = facedFlow;
        this.fadingBounce = false;
        this.joinedCut = false;
        this.wideTable = false;
        this.airTap = false;
        this.lateSneak = false;
        this.carriedPosition = false;
        this.sneakHeight = lowSneak ? LOW_HEIGHT : HEIGHT;
    }

    private MovementRules(String version, boolean yearVersioned) {
        longAxisFirst = true;
        this.version = version;
        this.fadingBounce = yearVersioned;
        this.speedCut = SPEED_CUT_1_12;
        this.sneakProbe = STEP_HEIGHT;
        this.sprintTicks = 0;
        this.lowSneak = true;
        this.foldedYaw = true;
        this.bouncyBeds = true;
        this.hatchLadders = true;
        this.openLiquidEdge = true;
        this.wideGather = false;
        this.facedFlow = true;
        this.joinedCut = yearVersioned;
        this.wideTable = yearVersioned;
        this.airTap = yearVersioned;
        this.lateSneak = true;
        this.carriedPosition = true;
        this.sneakHeight = CROUCH_HEIGHT;
    }

    public static MovementRules forVersion(String mcVersion) {
        if (V1_8_9.version.equals(mcVersion)) return V1_8_9;
        if (V1_12_2.version.equals(mcVersion)) return V1_12_2;
        if (V1_20_4.version.equals(mcVersion)) return V1_20_4;
        if (V1_21_3.version.equals(mcVersion)) return V1_21_3;
        if (McVersion.isYearVersioned(mcVersion)) return V26_3;
        return null;
    }

    public double slimeSpeed(double vy, double share) {
        double up = fadingBounce ? (share * GRAVITY - vy) * (1.0D + share * (FALL_DRAG - 1.0D)) : -vy;
        return (up - GRAVITY) * FALL_DRAG;
    }

    public Movement189 movement(FastWorld world) {
        if (this == V26_3) return Newest.movement(world);
        if (this == V1_21_3) return Middle.movement(world);
        if (this == V1_20_4) return Older.movement(world);
        return this == V1_12_2 ? Later.movement(world) : new Movement189(world);
    }

    private static final class Later {

        private static Movement189 movement(FastWorld world) {
            return new Movement1122(world);
        }
    }

    private static final class Older {

        private static Movement189 movement(FastWorld world) {
            return new Movement1204(world);
        }
    }

    private static final class Middle {

        private static Movement189 movement(FastWorld world) {
            return new Movement1213(world);
        }
    }

    private static final class Newest {

        private static Movement189 movement(FastWorld world) {
            return new Movement263(world);
        }
    }
}
