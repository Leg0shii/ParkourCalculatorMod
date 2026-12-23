package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ButtonAim;
import de.legoshi.parkourcalc.core.fastsim.ButtonRay;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ButtonRoutesTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind BUTTON = BlockKind.of("minecraft:stone_button", 4, 0.6F, new double[0]);
    private static final BlockKind HATCH = BlockKind.of("minecraft:iron_trapdoor", 2, 0.6F, new double[]{0, 0, 0, 1, 0.1875, 1});

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer from = start();

    private static FastPlayer start() {
        FastPlayer p = new FastPlayer();
        new Movement189(new FastWorld(0, 0, 0, 1, 1, 1)).setPosition(p, 0.5, 1.0, 0.5);
        p.motionY = -0.0784000015258789;
        p.onGround = true;
        p.yaw = -90.0F;
        return p;
    }

    private ConstraintGoal course() {
        for (int x = -1; x <= 4; x++) {
            for (int z = -1; z <= 2; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        world.set(3, 1, 0, HATCH);
        world.set(4, 1, 0, STONE);
        world.set(4, 1, -1, BUTTON);
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, 3.5125, 4.0, true, true));
        box.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, 2.0));
        return new ConstraintGoal(box, 2.0);
    }

    @Test
    public void aButtonOpensTheTrapdoorsBesideItsBlock() {
        course();
        List<PressedBlocks> found = PressedBlocks.find(world, new int[]{-5, 0, -5}, new int[]{8, 4, 8});
        assertEquals(1, found.size());
        assertArrayEquals(new int[]{4, 1, -1}, found.get(0).button);
        assertEquals(PressedBlocks.STONE_TICKS, found.get(0).ticks);
        assertArrayEquals(new int[]{3, 1, 0}, found.get(0).hatches.get(0));
    }

    @Test
    public void aButtonThatMovesNothingIsLeftOut() {
        course();
        world.set(3, 1, 0, STONE);
        assertTrue(PressedBlocks.find(world, new int[]{-5, 0, -5}, new int[]{8, 4, 8}).isEmpty());
    }

    @Test
    public void theTrapdoorIsOpenFromTheClickUntilTheButtonComesBack() {
        course();
        PressedBlocks press = PressedBlocks.find(world, new int[]{-5, 0, -5}, new int[]{8, 4, 8}).get(0);
        FastWorld[] plain = new FastWorld[40];
        Arrays.fill(plain, world);
        FastWorld[] timeline = press.timeline(plain, 5);
        assertSame(world, timeline[4]);
        assertNotSame(world, timeline[5]);
        assertNotSame(world, timeline[24]);
        assertSame(world, timeline[25]);
        assertEquals("minecraft:iron_trapdoor[facing=west,half=bottom,open=true]", PressedBlocks.spec(HATCH, true));
    }

    @Test
    public void aBlockInFrontHidesTheButton() {
        course();
        FastPlayer p = from.copy();
        new Movement189(world).setPosition(p, 3.5, 1.0, -1.5);
        int[] button = {4, 1, -1};
        float yaw = (float) Math.toDegrees(Math.atan2(-(4.5 - 3.5), -0.06 + 1.5));
        assertFalse(Double.isNaN(ButtonRay.pitch(world, p, button, yaw, yaw)));
        assertTrue(Double.isNaN(ButtonRay.pitch(world, p, button, yaw + 90.0F, yaw)));
        for (int y = 1; y <= 2; y++) {
            world.set(4, y, -2, STONE);
            world.set(3, y, -1, STONE);
        }
        world.set(4, 2, -1, STONE);
        assertTrue(Double.isNaN(ButtonRay.pitch(world, p, button, yaw, yaw)));
    }

    @Test
    public void aRoutePressesTheButtonAndLandsOnTheOpenTrapdoor() {
        ConstraintGoal goal = course();
        ButtonRoutes.Config config = new ButtonRoutes.Config();
        config.maxTicks = 40;
        long until = System.nanoTime() + 20_000_000_000L;
        List<ButtonAim.Pressed> seen = new ArrayList<ButtonAim.Pressed>();
        config.cancelled = () -> !seen.isEmpty() || System.nanoTime() > until;
        config.onRoute = seen::add;
        ButtonRoutes routes = new ButtonRoutes(world, null, from, goal, config);
        ButtonAim.Pressed route = routes.run(ButtonRoutes.buttons(world, from, goal));
        assertNotNull(routes.note(), route);
        assertTrue(routes.holds(route));
    }

    private ConstraintGoal leverCourse(int leverMeta, boolean open) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 2; z++) {
                world.set(x, 0, z, STONE);
            }
        }
        for (int y = 0; y <= 4; y++) {
            world.set(5, y, 0, STONE);
        }
        double[] box = open ? new double[]{0.8125, 0, 0, 1, 1, 1} : new double[]{0, 0, 0, 1, 0.1875, 1};
        world.set(4, 1, 0, BlockKind.of("minecraft:iron_trapdoor", open ? 6 : 2, 0.6F, box));
        world.set(4, 2, 0, BlockKind.of("minecraft:lever", leverMeta, 0.6F, new double[0]));
        List<Constraint> goal = new ArrayList<Constraint>();
        goal.add(open ? Constraint.range(Constraint.Field.X, 3.7, 4.7, true, true) : Constraint.range(Constraint.Field.X, 4.5125, 4.7, true, true));
        goal.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        goal.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, open ? 1.1875 : 2.0));
        return new ConstraintGoal(goal, open ? 1.1875 : 2.0);
    }

    private ButtonAim.Pressed routeOn(ConstraintGoal goal) {
        ButtonRoutes.Config config = new ButtonRoutes.Config();
        config.maxTicks = 60;
        long until = System.nanoTime() + 20_000_000_000L;
        List<ButtonAim.Pressed> seen = new ArrayList<ButtonAim.Pressed>();
        config.cancelled = () -> !seen.isEmpty() || System.nanoTime() > until;
        config.onRoute = seen::add;
        ButtonRoutes routes = new ButtonRoutes(world, null, from, goal, config);
        ButtonAim.Pressed route = routes.run(ButtonRoutes.buttons(world, from, goal));
        assertNotNull(routes.note(), route);
        assertTrue(routes.holds(route));
        assertTrue(route.press.stays());
        return route;
    }

    @Test
    public void aRouteStandsOnTheTrapdoorFlicksTheLeverAndLandsOnItsEdge() {
        assertTrue(routeOn(leverCourse(2, false)).press.opens());
    }

    @Test
    public void aLeverThatIsOnClosesTheTrapdoorForTheRoute() {
        assertFalse(routeOn(leverCourse(10, true)).press.opens());
    }

    private ConstraintGoal hangingCourse(String trapdoor, int up) {
        world.set(0, 0, 0, STONE);
        world.set(5, up, 0, STONE);
        world.set(5, up + 1, 0, STONE);
        world.set(4, up, 0, BlockKind.of(trapdoor, 14, 0.6F, new double[]{0.8125, 0, 0, 1, 1, 1}));
        world.set(4, up + 1, 0, BlockKind.of("minecraft:stone_button", 2, 0.6F, new double[0]));
        List<Constraint> goal = new ArrayList<Constraint>();
        goal.add(Constraint.range(Constraint.Field.X, 4.7, 6.3, true, true));
        goal.add(Constraint.range(Constraint.Field.Z, -0.3, 1.3, true, true));
        goal.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, up + 2.0));
        return new ConstraintGoal(goal, up + 2.0);
    }

    private ConstraintGoal leftAlone(ConstraintGoal goal) {
        world.set(4, 1, 0, world.at(4, 5, 0));
        return goal;
    }

    @Test
    public void aRouteFoldsAHangingWoodenTrapdoorUpInTheJump() {
        ButtonAim.Pressed route = routeOn(leftAlone(hangingCourse("minecraft:trapdoor", 0)));
        assertTrue(route.press.byHand());
        assertFalse(route.press.opens());
        assertArrayEquals(new int[]{4, 0, 0}, route.press.button);
    }

    @Test
    public void aStoneButtonBesideAHangingWoodenTrapdoorDoesNotHoldTheHandClickBack() {
        ButtonAim.Pressed route = routeOn(hangingCourse("minecraft:trapdoor", 0));
        assertTrue(route.press.byHand());
        assertArrayEquals(new int[]{4, 0, 0}, route.press.button);
    }

    @Test
    public void aButtonFoldsAHangingTrapdoorUpOnlyWhenItComesBack() {
        hangingCourse("minecraft:iron_trapdoor", 0);
        List<PressedBlocks> found = PressedBlocks.findReleases(world, new int[]{-5, 0, -5}, new int[]{8, 4, 8});
        assertEquals(1, found.size());
        assertTrue(PressedBlocks.findByHand(world, new int[]{-5, 0, -5}, new int[]{8, 4, 8}).isEmpty());
        FastWorld[] plain = new FastWorld[40];
        Arrays.fill(plain, world);
        FastWorld[] timeline = found.get(0).timeline(plain, 5);
        assertSame(world, timeline[24]);
        assertArrayEquals(new double[]{0, 0.8125, 0, 1, 1, 1}, timeline[25].at(4, 0, 0).boxes, 0.0);
        assertArrayEquals(new double[]{0, 0.8125, 0, 1, 1, 1}, timeline[39].at(4, 0, 0).boxes, 0.0);
    }

    @Test
    public void aRouteClicksTheButtonAndWaitsForTheTrapdoor() {
        ButtonAim.Pressed route = routeOn(hangingCourse("minecraft:iron_trapdoor", 1));
        assertEquals(PressedBlocks.STONE_TICKS, route.press.after);
        assertTrue(route.keys.length > route.click + PressedBlocks.STONE_TICKS);
    }
}
