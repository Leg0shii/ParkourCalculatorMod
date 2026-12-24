package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ButtonChainTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);

    private FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(world).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        p.yaw = -90.0F;
        return p;
    }

    private static BlockKind lever(boolean on) {
        return BlockKind.of("minecraft:lever", on ? 10 : 2, 0.6F, new double[0]);
    }

    private ConstraintGoal tower() {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 2; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        for (int y = 0; y <= 6; y++) {
            for (int z = 0; z <= 2; z++) {
                world.set(5, y, z, STONE);
            }
        }
        world.set(4, 1, 0, BlockKind.of("minecraft:iron_trapdoor", 2, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1}));
        world.set(4, 2, 0, lever(false));
        world.set(4, 3, 2, BlockKind.of("minecraft:iron_trapdoor", 6, 0.6F, new double[]{0.8125, 0, 0, 1, 1, 1}));
        world.set(4, 4, 2, lever(true));
        List<Constraint> goal = new ArrayList<Constraint>();
        goal.add(Constraint.range(Constraint.Field.X, 4.5125, 4.7, true, true));
        goal.add(Constraint.range(Constraint.Field.Z, 1.7, 3.3, true, true));
        goal.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 4.0));
        return new ConstraintGoal(goal, 4.0);
    }

    @Test
    public void threeFlicksOfTwoLeversClimbTwoTrapdoors() {
        ConstraintGoal goal = tower();
        FastPlayer from = start();
        ButtonChain.Config config = new ButtonChain.Config();
        long until = System.nanoTime() + 40_000_000_000L;
        List<PressRoute> seen = new ArrayList<PressRoute>();
        config.cancelled = () -> !seen.isEmpty() || System.nanoTime() > until;
        config.onRoute = seen::add;
        ButtonChain chain = new ButtonChain(world, null, from, goal, config);
        PressRoute route = chain.run();
        assertNotNull(chain.note(), route);
        assertEquals(3, route.legs.size());
        assertArrayEquals(new int[]{4, 2, 0}, route.legs.get(0).route.press.button);
        assertFalse(route.legs.get(1).route.press.opens());
        assertTrue(route.legs.get(2).route.press.opens());
        assertTrue(route.holds(route.keys, route.yaws));
        assertTrue(goal.region().max.y >= route.end().posY - 1.0e-9);
        FastWorld[] timeline = route.timeline();
        assertEquals(6, timeline[route.legs.get(0).click()].at(4, 3, 2).meta);
        assertEquals(2, timeline[route.legs.get(1).click()].at(4, 3, 2).meta);
        assertEquals(6, timeline[route.legs.get(2).click()].at(4, 3, 2).meta);
    }

    @Test
    public void aFlickedLeverCanBeFlickedBack() {
        tower();
        PressedBlocks press = PressedBlocks.findSwitches(world, new int[]{4, 2, 0}, new int[]{4, 2, 0}).get(0);
        FastWorld[] after = press.flicked(press.timeline(new FastWorld[]{world, world}, 0));
        PressedBlocks back = PressedBlocks.findSwitches(after[1], new int[]{4, 2, 0}, new int[]{4, 2, 0}).get(0);
        assertTrue(press.opens());
        assertFalse(back.opens());
        assertEquals(world.at(4, 1, 0).meta, back.opened(after[1]).at(4, 1, 0).meta);
    }
}
