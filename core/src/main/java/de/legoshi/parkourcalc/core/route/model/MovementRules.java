package de.legoshi.parkourcalc.core.route.model;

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
    public static final double BED_BOUNCE = 0.6600000262260437D;

    public static final MovementRules V1_8_9 = new MovementRules("1.8.9", SPEED_CUT_1_8, 1.0D, 600, HEIGHT, false, false, false);
    public static final MovementRules V1_12_2 = new MovementRules("1.12.2", SPEED_CUT_1_12, STEP_HEIGHT, 0, LOW_HEIGHT, true, false, false);
    public static final MovementRules V1_20_4 = crouching("1.20.4", false);
    public static final MovementRules V1_21_3 = crouching("1.21.3", false);
    public static final MovementRules V26_3 = crouching("26.3", true);

    public final String version;
    public final double speedCut;
    public final double sneakHeight;
    public final boolean longAxisFirst;
    public final boolean fadingBounce;
    final double sneakProbe;
    final int sprintTicks;
    final boolean later;

    private MovementRules(String version, double speedCut, double sneakProbe, int sprintTicks, double sneakHeight,
                          boolean later, boolean longAxisFirst, boolean fadingBounce) {
        this.version = version;
        this.speedCut = speedCut;
        this.sneakProbe = sneakProbe;
        this.sprintTicks = sprintTicks;
        this.sneakHeight = sneakHeight;
        this.later = later;
        this.longAxisFirst = longAxisFirst;
        this.fadingBounce = fadingBounce;
    }

    private static MovementRules crouching(String version, boolean fadingBounce) {
        return new MovementRules(version, SPEED_CUT_1_12, STEP_HEIGHT, 0, CROUCH_HEIGHT, true, true, fadingBounce);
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
        return longAxisFirst ? Crouching.movement(this, world) : new Movement189(world, this);
    }

    private static final class Crouching {

        private static Movement189 movement(MovementRules rules, FastWorld world) {
            return rules == V26_3 ? new Movement263(world) : rules == V1_21_3 ? new Movement1213(world) : new Movement1204(world);
        }
    }
}
