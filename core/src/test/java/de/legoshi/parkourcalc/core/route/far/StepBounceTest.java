package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Collections;
import java.util.Comparator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StepBounceTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, new double[]{0, 0, 0, 1, 1, 1});

    @Test
    public void aWeakerBounceThatReachesStaysOnTheMapBesideAStrongerOne() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 50, 20);
        world.set(-1, 29, 0, STONE);
        world.set(-1, 10, 1, STONE);
        world.set(1, 0, 0, SLIME);
        world.set(4, 5, 0, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, -0.5, 30.0, 0.5);
        start.onGround = true;
        AABB goal = new AABB(new Vec3dCore(3.7, 6.0, -0.3), new Vec3dCore(5.3, 6.0, 1.3));
        StepLand land = new StepLand(world, null, start, goal, () -> false);
        StepMap map = new StepMap(land, goal);
        StepLand.Node ledge = at(land, 11.0);
        StepLand.Node slime = at(land, 1.0);
        StepMap.Step down = step(map, ledge, slime);
        StepMap.Step up = step(map, slime, at(land, 6.0));
        assertTrue(slime.bounce > down.bounce + 0.3);
        assertTrue(up.carried(down.bounce));
        assertTrue(map.left(ledge) < StepMap.NEVER);
    }

    @Test
    public void aLandingIsAskedForTowardsTheNextPlace() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        world.set(0, 0, 0, STONE);
        world.set(3, 0, 0, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        AABB goal = new AABB(new Vec3dCore(2.7, 1.0, -0.3), new Vec3dCore(4.3, 1.0, 1.3));
        StepLand land = new StepLand(world, null, start, goal, () -> false);
        StepLand.Node first = land.nodes.stream().filter(node -> node.stands() && node.x < 1.0).findFirst().get();
        StepLand.Node next = land.nodes.stream().filter(node -> node.stands() && node.x > 3.0).findFirst().get();
        FastPlayer landed = new FastPlayer();
        landed.posX = 0.5;
        landed.posZ = 0.5;
        AABB far = StepGoals.further(first, next, Collections.singletonList(landed), 0).region();
        assertEquals(0.9, far.min.x, 1.0e-6);
        assertTrue(far.max.x >= 1.3);
    }

    @Test
    public void aRunUpIsAskedForAwayFromTheNextPlace() {
        FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        for (int x = -6; x <= 0; x++) {
            world.set(x, 0, 0, STONE);
        }
        world.set(4, 0, 0, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.onGround = true;
        AABB goal = new AABB(new Vec3dCore(3.7, 1.0, -0.3), new Vec3dCore(5.3, 1.0, 1.3));
        StepLand land = new StepLand(world, null, start, goal, () -> false);
        StepLand.Node next = land.nodes.stream().filter(node -> node.stands() && node.x > 3.0).findFirst().get();
        StepLand.Node floor = land.nodes.stream().filter(node -> node.stands() && node != next).max(Comparator.comparingDouble(node -> node.region[1] - node.region[0])).get();
        double west = Math.max(floor.region[0], HopRects.hull(floor.rects)[0]);
        FastPlayer landed = new FastPlayer();
        landed.posX = west + 2.0;
        landed.posZ = 0.5;
        assertEquals(west + 1.4, StepGoals.runUp(floor, next, Collections.singletonList(landed)).region().max.x, 1.0e-6);
        landed.posX = west + 0.4;
        assertEquals(west + 0.2, StepGoals.runUp(floor, next, Collections.singletonList(landed)).region().max.x, 1.0e-6);
        landed.posX = west + 0.05;
        assertNull(StepGoals.runUp(floor, next, Collections.singletonList(landed)));
    }

    private static StepLand.Node at(StepLand land, double height) {
        return land.nodes.stream().filter(node -> node.stands() && node.height == height).findFirst().get();
    }

    private static StepMap.Step step(StepMap map, StepLand.Node from, StepLand.Node to) {
        return map.from(from).stream().filter(step -> step.to == to).findFirst().get();
    }
}
