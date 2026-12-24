package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlanMediumWayTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);
    private static final int FORWARD = 65;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);

    @Test
    public void theWayOutOfAWebLeadsToGroundAndNotOnlyTowardsTheGoal() {
        for (int x = -4; x < -1; x++) {
            for (int z = -1; z < 2; z++) {
                world.set(x, 2, z, STONE);
            }
        }
        world.set(0, 5, 0, WEB);
        PlanMedium.Way way = PlanMedium.nearest(world, null, caught(), goal());
        assertNotNull(way);
        FastPlayer p = caught();
        play(p, way.keys(new int[0]), way.yaws(new float[0]));
        assertEquals(way.player.posX, p.posX, 0.0);
        assertEquals(way.player.posY, p.posY, 0.0);
        boolean lands = false;
        for (float yaw = -180.0F; yaw < 180.0F; yaw += 15.0F) {
            FastPlayer q = way.player.copy();
            for (int t = 0; t < 60 && !q.onGround; t++) {
                play(q, new int[]{FORWARD}, new float[]{yaw});
            }
            lands |= q.onGround;
        }
        assertTrue(lands);
    }

    private FastPlayer caught() {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, -0.25, 5.4, -0.25);
        play(p, new int[]{0}, new float[]{0.0F});
        assertTrue(PlanMedium.holds(p));
        return p;
    }

    private void play(FastPlayer p, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
        }
    }

    private static RouteGoal goal() {
        AABB region = new AABB(new Vec3dCore(0.0, 3.0, -10.0), new Vec3dCore(1.0, 3.0, -9.0));
        return new RouteGoal() {
            @Override
            public boolean reached(RouteProbe probe) {
                return false;
            }

            @Override
            public boolean needsGround() {
                return true;
            }

            @Override
            public AABB region() {
                return region;
            }
        };
    }
}
