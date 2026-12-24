package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanReach;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteOrderFacesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 3, 0.6F, new double[]{0, 0, 0, 1, 1, 0.125});
    private static final int TOP = 17;
    private static final int CHANGE = 30;
    private static final double PLATE = 0.4251;

    @Test
    public void aClimbThatChangesItsWallFitsItsRowsOnlyWithTheChange() {
        double[][] real = climbed(CHANGE);
        PlanLadder[] ladders = map(real).map.ladders;
        int east = face(ladders, 1, 0);
        int north = face(ladders, 0, 1);
        int touch = 0;
        while (real[touch][0] < 5.6999) {
            touch++;
        }
        int release = touch;
        while (real[release + 1][2] > PLATE - 0.001) {
            release++;
        }
        PlanReach.Climb held = new PlanReach.Climb(east, touch, 0, touch, 0, release);
        int change = CHANGE;
        while (real[change][2] > PLATE) {
            change++;
        }
        assertTrue(change < release);
        assertEquals(0, RouteOrder.strays(ladders, held.turning(north, change), 0, real));
        assertTrue(RouteOrder.strays(ladders, held, 0, real) > 0);
        assertTrue(RouteOrder.strays(ladders, new PlanReach.Climb(north, touch, 0, touch, 0, release), 0, real) > 0);
    }

    private static int face(PlanLadder[] ladders, int alongX, int alongZ) {
        for (int i = 0; i < ladders.length; i++) {
            if (Math.abs(ladders[i].normalX) == alongX && Math.abs(ladders[i].normalZ) == alongZ) {
                return i;
            }
        }
        throw new AssertionError("no such face");
    }

    private final FastWorld world = world();

    private static FastWorld world() {
        FastWorld out = new FastWorld(-10, 0, -10, 20, 40, 20);
        for (int x = -10; x < 20; x++) {
            for (int z = -10; z < 20; z++) {
                for (int y = 0; y < 40; y++) {
                    boolean floor = y == 10 && x >= 0 && x <= 5 && z >= 0 && z <= 1;
                    boolean east = x == 6 && z == 0 && y < TOP + 3;
                    boolean north = x == 5 && z == -1 && y < TOP;
                    out.set(x, y, z, floor || east || north ? STONE : x == 5 && z == 0 && y > 10 && y < TOP ? LADDER : AIR);
                }
            }
        }
        return out;
    }

    private double[][] climbed(int turn) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = new FastPlayer();
        movement.setPosition(p, 0.5, 11.0, 0.7);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        double[][] out = new double[200][];
        out[0] = new double[]{p.posX, p.posY, p.posZ, 1.0};
        for (int t = 0; t < 199; t++) {
            p.yaw = t < turn ? -90.0F : p.posZ > PLATE ? -135.0F : 165.0F;
            movement.tick(p, FastMovement.W | FastMovement.SPRINT | (t == 10 ? FastMovement.JUMP : 0));
            out[t + 1] = new double[]{p.posX, p.posY, p.posZ, p.onGround ? 1.0 : 0.0};
            if (p.onGround && p.posY >= TOP) {
                return Arrays.copyOf(out, t + 2);
            }
        }
        throw new AssertionError("never on top, at " + Arrays.toString(out[199]));
    }

    private RouteChainMap map(double[][] real) {
        FastPlayer from = new FastPlayer();
        new Movement189(world).setPosition(from, real[0][0], real[0][1], real[0][2]);
        from.motionY = -0.0784000015258789;
        from.onGround = true;
        AABB goal = new AABB(new Vec3dCore(4.7, TOP, -1.3), new Vec3dCore(6.3, TOP + 0.5, 0.3));
        AABB way = new AABB(new Vec3dCore(0.0, 11.0, -1.0), new Vec3dCore(6.0, TOP, 1.0));
        return RouteChainMap.withPerches(world, null, from, Arrays.asList(way, goal), 1, () -> false);
    }
}
