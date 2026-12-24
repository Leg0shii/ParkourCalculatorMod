package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

public class PlanLiftBetweenTest {

    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final double SLAB = 0.5;
    private static final double GOAL = 2.5;
    private static final double RISE = 1.2523;
    private static final double[] BESIDE = {-5.0e-7, 0.0, 5.0e-7, 0.05, 0.3};
    private static final double[] FALLS = {0.0, 0.0784, 0.6};

    private static BlockKind box(double high, double in) {
        return BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{in, 0, in, 1 - in, high, 1 - in});
    }

    private static PlanMap map() {
        FastWorld world = new FastWorld(-6, -4, -6, 10, 8, 14);
        for (int x = -6; x < 10; x++) {
            for (int z = -6; z < 14; z++) {
                for (int y = -4; y < 8; y++) {
                    world.set(x, y, z, AIR);
                }
            }
        }
        world.set(4, 0, 8, box(SLAB, 0.0));
        world.set(3, 0, 8, box(1.0, 0.0));
        world.set(2, 0, 8, box(SLAB, 0.0));
        world.set(2, 1, 8, box(0.0625, 0.0));
        world.set(4, 0, 7, box(1.0, 0.0));
        world.set(4, 1, 7, box(GOAL - 1.0, 0.25));
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 4.5, SLAB, 8.8);
        start.onGround = true;
        return new PlanMap(world, start, new AABB(new Vec3dCore(3.95, GOAL, 6.95), new Vec3dCore(5.05, GOAL, 8.05)), false);
    }

    private static List<PlanSurface> between(PlanMap map, double highestReached) {
        List<PlanSurface> tops = map.tops();
        BitSet reached = new BitSet();
        for (int i = 0; i < tops.size(); i++) {
            reached.set(i, tops.get(i).height <= highestReached);
        }
        return PlanLift.between(tops, reached, map.blocks, map.effects.jump);
    }

    @Test
    public void listsThePlaceBesideTheCarpetThatLeadsUp() {
        List<PlanSurface> found = between(map(), GOAL - 1.0);
        assertTrue(found.stream().anyMatch(perch -> perch.perch && Math.abs(perch.height - 1.28503) < 1.0e-4));
        assertTrue(found.stream().allMatch(perch -> perch.height + RISE >= GOAL));
    }

    @Test
    public void listsNothingWhenEveryTopIsReached() {
        assertTrue(between(map(), GOAL).isEmpty());
    }

    @Test
    public void findsTheSameLiftsAsALookAtAllOfThem() {
        PlanMap map = map();
        int found = 0;
        int hair = 0;
        for (PlanSurface surface : map.surfaces) {
            for (double beside : BESIDE) {
                for (double fall : FALLS) {
                    double y = surface.height + beside;
                    PlanLift[] all = Arrays.stream(map.lifts).filter(lift -> lift.fits(map.surfaces, y, y - fall)).toArray(PlanLift[]::new);
                    assertArrayEquals(all, map.liftsBetween(y, y - fall));
                    found += all.length;
                    hair += (int) Arrays.stream(all).filter(lift -> map.surfaces[lift.floor].height > y).count();
                }
            }
        }
        assertTrue(found > 0);
        assertTrue(hair > 0);
    }
}
