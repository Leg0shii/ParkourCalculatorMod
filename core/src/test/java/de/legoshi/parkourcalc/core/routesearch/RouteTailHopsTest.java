package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteTailHopsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1});
    private static final BlockKind VINE = BlockKind.of("minecraft:vine", 2, 0.6F, new double[0]);
    private static final double SIDE = 0.3;
    private static final double RESTING = -0.0784000015258789;
    private static final int RUN = 1;
    private static final int NEXT = 3;
    private static final int FAR = 8;
    private static final int LOW = -3;
    private static final int LAST = 3;
    private static final int VINES = 6;
    private static final int STAYS = 6;
    private static final int SEEDS = 5;
    private static final long WORK = 2_000_000L;

    @Test
    public void aFarLadderIsCaughtWithTheJumpBeforeIt() {
        FastWorld world = new FastWorld(-20, -12, -20, 40, 30, 40);
        for (int z = -RUN; z <= 0; z++) {
            world.set(0, 0, z, STONE);
        }
        world.set(0, 1, NEXT, STONE);
        world.set(0, LOW, FAR, LADDER);
        world.set(0, LOW, FAR + 1, STONE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5 - RUN);
        start.motionY = RESTING;
        start.onGround = true;
        AABB between = new AABB(new Vec3dCore(-SIDE, 2.0, NEXT - SIDE), new Vec3dCore(1.0 + SIDE, 2.0, NEXT + 1.0 + SIDE));
        AABB rung = new AABB(new Vec3dCore(0.0, LOW, FAR), new Vec3dCore(1.0, LOW + 1.0, FAR + 1.0));
        List<RouteTailRun.Arrival> found = new ArrayList<RouteTailRun.Arrival>();
        for (int seed = 0; seed < SEEDS && found.isEmpty(); seed++) {
            new RouteTailHops(tick -> world, start, Collections.singletonList(between), rung, rung, 2, seed, WORK, () -> false).landings(1, found::add);
        }
        assertFalse(found.isEmpty());
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(world);
        boolean stood = false;
        for (int t = 0; t < found.get(0).keys.length; t++) {
            p.yaw = found.get(0).yaws[t];
            movement.tick(p, found.get(0).keys[t]);
            stood |= p.onGround && p.posY == 2.0;
        }
        assertTrue(stood);
        assertTrue(p.posY >= LOW && p.posY < LOW + 1.0 && p.posZ > FAR - SIDE);
    }

    @Test
    public void vinesBesideTheFlightAreCaughtSlowlyEnoughToStayInThem() {
        FastWorld world = new FastWorld(-20, -12, -20, 40, 30, 40);
        for (int x = 0; x <= LAST; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 0; y <= 3; y++) {
            world.set(VINES, y, -2, STONE);
            world.set(VINES - 1, y, -1, STONE);
        }
        world.set(VINES, 1, -1, VINE);
        FastPlayer start = new FastPlayer();
        new Movement189(world).setPosition(start, 0.5, 1.0, 0.5);
        start.motionY = RESTING;
        start.onGround = true;
        AABB floor = new AABB(new Vec3dCore(-SIDE, 1.0, -SIDE), new Vec3dCore(LAST + 1.0 + SIDE, 1.0, 1.0 + SIDE));
        AABB rung = new AABB(new Vec3dCore(VINES, 1.0, -1.0), new Vec3dCore(VINES + 1.0, 2.0, 0.0));
        int caught = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            List<RouteTailRun.Arrival> found = new ArrayList<RouteTailRun.Arrival>();
            new RouteTailHops(tick -> world, start, Collections.singletonList(floor), rung, rung, 2, seed, WORK, () -> false).landings(1, found::add);
            for (RouteTailRun.Arrival arrival : found) {
                caught++;
                assertTrue(stays(world, arrival.player.copy(), rung));
            }
        }
        assertTrue(caught > 0);
    }

    private static boolean stays(FastWorld world, FastPlayer p, AABB rung) {
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < STAYS && !p.collidedHorizontally; t++) {
            p.yaw = (float) Math.toDegrees(Math.atan2(p.posX - (rung.min.x + rung.max.x) / 2.0, (rung.min.z + rung.max.z) / 2.0 - p.posZ));
            movement.tick(p, FastMovement.W | FastMovement.SPRINT);
            if (p.posX < rung.min.x || p.posX > rung.max.x || p.posZ < rung.min.z || p.posZ > rung.max.z) {
                return false;
            }
        }
        return true;
    }
}
