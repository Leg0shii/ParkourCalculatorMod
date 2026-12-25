package de.legoshi.parkourcalc.core.route.model;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;

public class FacingFollowTest {

    private static final int TICKS = 200;
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final MovementRules[] VERSIONS = {MovementRules.V1_8_9, MovementRules.V1_12_2, MovementRules.V1_20_4,
            MovementRules.V1_21_3, MovementRules.V26_3};
    private static final int[] KEYS = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.A | FastMovement.SPRINT,
            FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP, FastMovement.D, FastMovement.W | FastMovement.SNEAK};

    @Test
    public void aFollowedFacingMovesLikeTheTurnsThatAreShownOnEveryVersion() {
        for (MovementRules rules : VERSIONS) {
            Random random = new Random(7L);
            FastWorld world = floor().play(rules);
            Movement189 movement = Movement189.on(world);
            FastPlayer searched = new FastPlayer();
            movement.reset(searched, 0.5, 0.0, 0.5, 0.0, -0.0784000015258789, 0.0, 0.0F);
            FastPlayer shown = searched.copy();
            searched.follows = true;
            searched.facing = searched.yaw;
            int[] keys = new int[TICKS];
            float[] yaws = new float[TICKS];
            for (int t = 0; t < TICKS; t++) {
                keys[t] = KEYS[random.nextInt(KEYS.length)];
                yaws[t] = random.nextFloat() * 720.0F - 360.0F;
            }
            float[] turned = new float[yaws.length];
            for (int t = 0; t < yaws.length; t++) turned[t] = FacingTurn.follow(t == 0 ? 0.0F : turned[t - 1], yaws[t]);
            for (int t = 0; t < TICKS; t++) {
                searched.yaw = yaws[t];
                shown.yaw = turned[t];
                movement.tick(searched, keys[t]);
                movement.tick(shown, keys[t]);
                assertEquals(rules + " x at " + t, shown.posX, searched.posX, 0.0);
                assertEquals(rules + " z at " + t, shown.posZ, searched.posZ, 0.0);
            }
        }
    }

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-60, -4, -60, 60, 8, 60);
        for (int x = -60; x <= 60; x++) {
            for (int z = -60; z <= 60; z++) world.set(x, -1, z, STONE);
        }
        return world;
    }
}
