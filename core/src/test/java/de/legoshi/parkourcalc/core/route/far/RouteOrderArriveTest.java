package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class RouteOrderArriveTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind AIR = BlockKind.of("minecraft:air", 0, 0.6F, new double[0]);
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[]{0, 0, 0.875, 1, 1, 1});
    private static final int RUN = 5;
    private static final int TICKS = 24;
    private static final int PUSH = FastMovement.W | FastMovement.A | FastMovement.SPRINT;

    @Test
    public void aLadderIsCaughtOneTickSoonerWhenTheTurnsLeaveRoom() {
        Flight flight = new Flight(25.0F);
        RouteOrderDives.Fall fall = flight.fall();
        RouteOrderArrive arrive = new RouteOrderArrive(t -> flight.world, flight.states, flight.keys, flight.yaws, fall, flight.states[fall.caught], () -> false);
        int tick = fall.caught - 2;
        assertNotEquals(flight.cellZ, (int) Math.floor(flight.states[tick].posZ));
        float[] turned = arrive.by(tick);
        assertNotNull(turned);
        FastPlayer[] now = flight.play(arrive.keys, turned);
        FastPlayer there = now[tick];
        assertEquals(flight.cellX, (int) Math.floor(there.posX));
        assertEquals(flight.cellZ, (int) Math.floor(there.posZ));
        assertEquals(there.posX, arrive.reached(tick).posX, 0.0);
        for (int t = 1; t <= tick; t++) {
            assertEquals(flight.states[t].onGround, now[t].onGround);
        }
    }

    @Test
    public void aStraightWayIsNotMadeSooner() {
        Flight flight = new Flight(0.0F);
        RouteOrderDives.Fall fall = flight.fall();
        RouteOrderArrive arrive = new RouteOrderArrive(t -> flight.world, flight.states, flight.keys, flight.yaws, fall, flight.states[fall.caught], () -> false);
        assertNull(arrive.by(fall.caught - 2));
    }

    private static final class Flight {
        final int[] keys = new int[TICKS];
        final float[] yaws = new float[TICKS];
        final FastWorld world = new FastWorld(-10, 0, -10, 30, 40, 40);
        final FastPlayer[] states;
        final int cellX;
        final int cellZ;

        Flight(float wobble) {
            for (int x = -10; x < 30; x++) {
                for (int z = -10; z < 40; z++) {
                    for (int y = 0; y < 40; y++) {
                        world.set(x, y, z, y == 29 && x >= -3 && x <= 3 && z >= -3 && z <= 2 ? STONE : AIR);
                    }
                }
            }
            for (int t = 0; t < TICKS; t++) {
                keys[t] = t == RUN ? FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP : PUSH;
                yaws[t] = (t == RUN ? 0.0F : 45.0F) + (t % 4 < 2 ? wobble : -wobble);
            }
            FastPlayer end = play(keys, yaws)[TICKS - 2];
            cellX = (int) Math.floor(end.posX);
            cellZ = (int) Math.floor(end.posZ);
            for (int y = 0; y < 40; y++) {
                world.set(cellX, y, cellZ, LADDER);
            }
            states = play(keys, yaws);
        }

        FastPlayer[] play(int[] keys, float[] yaws) {
            Movement189 movement = new Movement189(world);
            FastPlayer p = new FastPlayer();
            movement.setPosition(p, 0.5, 30.0, 0.0);
            p.onGround = true;
            FastPlayer[] out = new FastPlayer[TICKS + 1];
            out[0] = p.copy();
            for (int t = 0; t < TICKS; t++) {
                p.yaw = yaws[t];
                movement.tick(p, keys[t]);
                out[t + 1] = p.copy();
            }
            return out;
        }

        RouteOrderDives.Fall fall() {
            List<RouteOrderDives.Fall> falls = RouteOrderDives.falls(states, true);
            assertEquals(1, falls.size());
            return falls.get(0);
        }
    }
}
