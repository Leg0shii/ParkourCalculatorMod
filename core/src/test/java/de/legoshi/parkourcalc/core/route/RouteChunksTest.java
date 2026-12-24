package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RouteChunksTest {

    private static final Vec3dCore FROM = new Vec3dCore(0.5, 64.0, 0.5);

    private static FakeMinecraftAccess server(int unloadedFrom, int unloadedTo, boolean single) {
        return new FakeMinecraftAccess() {
            @Override
            public boolean isSinglePlayer() {
                return single;
            }

            @Override
            public boolean isChunkLoaded(int chunkX, int chunkZ) {
                return chunkZ < unloadedFrom || chunkZ > unloadedTo;
            }
        };
    }

    private static AABB goal(double z0, double z1) {
        return new AABB(new Vec3dCore(0.0, 64.0, z0), new Vec3dCore(1.0, 64.0, z1));
    }

    @Test
    public void aGoalInAnUnloadedChunkIsNamed() {
        assertEquals(RouteChunks.GOAL, RouteChunks.refusal(server(3, 9, false), FROM, goal(50.0, 51.0)));
        assertEquals(RouteChunks.START, RouteChunks.refusal(server(0, 0, false), FROM, goal(50.0, 51.0)));
        assertNull(RouteChunks.refusal(server(3, 9, false), FROM, goal(40.0, 41.0)));
    }

    @Test
    public void anOpenGoalIsJudgedAtItsNearestSide() {
        assertNull(RouteChunks.refusal(server(3, 9, false), FROM, goal(20.0, Double.POSITIVE_INFINITY)));
        assertNull(RouteChunks.refusal(server(3, 9, false), FROM, goal(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)));
    }

    @Test
    public void aGapOnTheWayIsSeenOnlyOnAServer() {
        assertTrue(RouteChunks.gapOnTheWay(server(1, 1, false), FROM, goal(50.0, 51.0)));
        assertFalse(RouteChunks.gapOnTheWay(server(5, 9, false), FROM, goal(50.0, 51.0)));
        assertFalse(RouteChunks.gapOnTheWay(server(1, 1, true), FROM, goal(50.0, 51.0)));
        assertNull(RouteChunks.refusal(server(0, 9, true), FROM, goal(50.0, 51.0)));
    }
}
