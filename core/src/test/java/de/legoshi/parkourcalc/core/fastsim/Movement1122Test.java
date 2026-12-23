package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class Movement1122Test {

    private static final double[] CUBE = {0, 0, 0, 1, 1, 1};
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, CUBE);
    private static final BlockKind ICE = BlockKind.of("minecraft:ice", 0, 0.98F, CUBE);
    private static final BlockKind GLASS = BlockKind.of("minecraft:glass", 0, 0.6F, CUBE);
    private static final BlockKind BED = BlockKind.of("minecraft:bed", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5625, 1});
    private static final BlockKind SOUL_SAND = BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[] {0, 0, 0, 1, 0.875, 1});
    private static final BlockKind WATER = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
    private static final BlockKind FALLING_WATER = BlockKind.of("minecraft:flowing_water", 8, 0.6F, new double[0]);
    private static final BlockKind LADDER_NORTH = BlockKind.of("minecraft:ladder", 2, 0.6F, new double[] {0, 0, 0.8125, 1, 1, 1});

    private static FastWorld floor(int half, BlockKind kind) {
        FastWorld world = new FastWorld(-half, -3, -half, half, 6, half);
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                world.set(x, 0, z, kind);
            }
        }
        return world;
    }

    private static FastPlayer at(FastMovement movement, double x, double y, double z) {
        FastPlayer p = new FastPlayer();
        movement.reset(p, x, y, z, 0.0D, 0.0D, 0.0D, 0.0F);
        p.onGround = false;
        return p;
    }

    private static void run(FastMovement movement, FastPlayer p, int keys, int ticks) {
        for (int i = 0; i < ticks; i++) movement.tick(p, keys);
    }

    @Test
    public void theRulesObjectSaysWhatTheModelDoes() {
        FastWorld world = floor(2, STONE);
        for (MovementRules rules : new MovementRules[] {MovementRules.V1_8_9, MovementRules.V1_12_2}) {
            Movement189 m = rules.movement(world);
            assertSame(rules, m.rules());
            assertEquals(rules.speedCut, m.speedCut(), 0.0D);
            assertEquals(rules.sneakProbe, m.sneakProbe(), 0.0D);
            assertEquals(rules.sprintTicks, m.sprintTicks());
            assertEquals(rules.lowSneak, m.lowSneak());
            assertEquals(rules.foldedYaw, m.foldedYaw());
            assertEquals(rules.bouncyBeds, m.bouncyBeds());
            assertEquals(rules.hatchLadders, m.hatchLadders());
            assertEquals(rules.hatchLadders, (m.climbNear() & FastWorld.NEAR_HATCH) != 0);
            assertEquals(rules.openLiquidEdge, m.openLiquidEdge());
            assertEquals(rules.wideGather, m.wideGather());
            assertEquals(rules.facedFlow, m.facedFlow());
            assertSame(rules, MovementRules.forVersion(rules.version));
        }
        assertNull(MovementRules.forVersion("1.16.5"));
    }

    @Test
    public void theRecordedSoulSandJumpReplaysExactly() {
        FastWorld world = new FastWorld(510, 0, 160, 517, 12, 170);
        world.set(513, 6, 164, SOUL_SAND);
        Movement1122 movement = new Movement1122(world);
        FastPlayer p = new FastPlayer();
        movement.reset(p, 513.6661639994444, 6.875, 164.41857952788826, 0.0D, -0.0784000015258789D, 0.0D, 0.0F);
        p.sprinting = true;
        double[] z = {164.54597950891014, 164.70120364901905, 164.8625045861784, 165.02513269596773, 165.38805066327333, 165.61168389487776};
        double[] vz = {0.027824159087028025, 0.033900956137470885, 0.0352281287674422, 0.035517983303495294, 0.19815323316488104, 0.20350624662504752};
        for (int t = 0; t < z.length; t++) {
            movement.tick(p, FastMovement.W | FastMovement.SPRINT | (t == 4 ? FastMovement.JUMP : 0));
            assertEquals("z " + t, z[t], p.posZ, 1.0e-12);
            assertEquals("vz " + t, vz[t], p.motionZ, 0.0D);
            assertEquals("x " + t, 513.6661639994444, p.posX, 1.0e-12);
        }
    }

    @Test
    public void randomRunsAgreeWithTheAngleSolversModel() {
        for (BlockKind ground : new BlockKind[] {STONE, ICE}) {
            assertEquals(0, disagreements(new Movement1122(floor(60, ground)), "1.12.2", ground));
            assertEquals(0, disagreements(new Movement189(floor(60, ground)), "1.8.9", ground));
            assertTrue(disagreements(new Movement189(floor(60, ground)), "1.12.2", ground) > 0);
        }
    }

    private static int disagreements(Movement189 movement, String version, BlockKind ground) {
        Random random = new Random(5L);
        int wrong = 0;
        for (int round = 0; round < 60; round++) {
            int n = 60;
            FastPlayer p = new FastPlayer();
            movement.reset(p, 0.5D, 1.0D, 0.5D, 0.0D, -0.0784000015258789D, 0.0D, (random.nextFloat() - 0.5F) * 360.0F);
            FastPlayer start = p.copy();
            JumpPhysicsInputs in = new JumpPhysicsInputs(n);
            in.startPos = new Vec3dCore(p.posX, p.posY, p.posZ);
            in.initialVelocity = new Vec3dCore(p.motionX, p.motionY, p.motionZ);
            in.jumpTick = -1;
            in.jumpPerTick = new boolean[n];
            in.slipPerTick = new double[n];
            in.sprintPerTick = new boolean[n];
            in.forwardInputPerTick = new float[n];
            in.strafeInputPerTick = new float[n];
            in.incomingSprint = start.sprinting;
            double[] yaws = new double[n];
            double[] vx = new double[n];
            double[] vz = new double[n];
            double[] x = new double[n];
            double[] z = new double[n];
            int keys = 0;
            for (int t = 0; t < n; t++) {
                if (random.nextInt(4) == 0) keys = random.nextInt(128);
                p.yaw += (random.nextFloat() - 0.5F) * 90.0F;
                yaws[t] = p.yaw;
                in.slipPerTick[t] = p.onGround ? ground.slipperiness : Double.NaN;
                in.jumpPerTick[t] = p.onGround && (keys & FastMovement.JUMP) != 0 && p.jumpTicks <= 1;
                movement.tick(p, keys);
                in.sprintPerTick[t] = p.sprinting;
                in.forwardInputPerTick[t] = p.moveForward * 0.98F;
                in.strafeInputPerTick[t] = p.moveStrafe * 0.98F;
                x[t] = p.posX;
                z[t] = p.posZ;
                vx[t] = p.motionX;
                vz[t] = p.motionZ;
            }
            ForwardPath path = ExactJumpModel.forMcVersion(version).forward(in, yaws);
            for (int t = 0; t < n; t++) {
                if (vx[t] != path.velX[t + 1] || vz[t] != path.velZ[t + 1]
                        || Math.abs(x[t] - path.posX[t + 1]) > 1.0e-12 || Math.abs(z[t] - path.posZ[t + 1]) > 1.0e-12) {
                    wrong++;
                    break;
                }
            }
        }
        return wrong;
    }

    @Test
    public void slowSpeedsAreCutPerAxisBelowThreeThousandths() {
        FastWorld world = new FastWorld(-1, -1, -1, 1, 1, 1);
        double[][] cases = {{0.004D, 0.0D}, {0.0D, 0.004D}, {0.0029D, 0.1D}, {0.1D, -0.0029D}, {0.0031D, 0.0029D}};
        for (double[] c : cases) {
            FastPlayer p = at(new Movement1122(world), 0.5D, 50.0D, 0.5D);
            p.motionX = c[0];
            p.motionZ = c[1];
            p.motionY = 0.0031D;
            new Movement1122(world).tick(p, 0);
            assertEquals(0.5D + (Math.abs(c[0]) < 0.003D ? 0.0D : c[0]), p.posX, 1.0e-12);
            assertEquals(0.5D + (Math.abs(c[1]) < 0.003D ? 0.0D : c[1]), p.posZ, 1.0e-12);
            assertEquals(50.0031D, p.posY, 1.0e-12);
        }
        FastPlayer p = at(new Movement189(world), 0.5D, 50.0D, 0.5D);
        p.motionX = 0.004D;
        p.motionY = 0.0031D;
        new Movement189(world).tick(p, 0);
        assertEquals(0.5D, p.posX, 0.0D);
        assertEquals(50.0D, p.posY, 0.0D);
    }

    @Test
    public void sneakingStopsAtAnEdgeOfThreeQuartersOfABlock() {
        assertTrue(sneakOff(new Movement189(ledge(0.25D))).posZ > 1.4D);
        FastPlayer held = sneakOff(new Movement1122(ledge(0.25D)));
        assertTrue(held.onGround);
        assertEquals(1.0D, held.posY, 0.0D);
        assertTrue(held.posZ < 1.3D);
        assertTrue(sneakOff(new Movement1122(ledge(0.5D))).posZ > 1.4D);
    }

    private static FastWorld ledge(double lowTop) {
        FastWorld world = new FastWorld(-1, -1, -1, 1, 4, 6);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 6; z++) {
                world.set(x, 0, z, z <= 0 ? STONE : BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, lowTop, 1}));
            }
        }
        return world;
    }

    private static FastPlayer sneakOff(Movement189 movement) {
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, p, FastMovement.W | FastMovement.SNEAK, 60);
        return p;
    }

    @Test
    public void sneakingLowersTheBoxAndItStaysLowUnderACeiling() {
        FastWorld world = floor(6, STONE);
        for (int x = -6; x <= 6; x++) {
            for (int z = 1; z <= 2; z++) {
                world.set(x, 2, z, BlockKind.of("minecraft:stone_slab", 8, 0.6F, new double[] {0, 0.7D, 0, 1, 1, 1}));
            }
        }
        Movement1122 movement = new Movement1122(world);
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        movement.tick(p, FastMovement.SNEAK);
        assertTrue(p.lowBox);
        assertEquals(1.0D + (double) 1.65F, p.maxY, 0.0D);
        assertEquals(p.minX + (double) 0.6F, p.maxX, 0.0D);
        run(movement, p, FastMovement.W | FastMovement.SNEAK, 15);
        assertTrue(p.posZ > 1.0D);
        movement.tick(p, 0);
        assertFalse(p.sneaking);
        assertTrue(p.lowBox);
        run(movement, p, FastMovement.W, 40);
        assertTrue(p.posZ > 3.3D);
        assertFalse(p.lowBox);
        assertEquals(p.minY + (double) 1.8F, p.maxY, 0.0D);

        Movement189 old = new Movement189(world);
        FastPlayer q = at(old, 0.5D, 1.0D, 0.5D);
        run(old, q, FastMovement.W | FastMovement.SNEAK, 60);
        assertFalse(q.lowBox);
        assertEquals(1.0D - (double) 0.3F, q.posZ, 1.0e-9);
    }

    @Test
    public void bedsBounceUnlessSneaking() {
        FastWorld world = floor(3, BED);
        assertEquals((0.6D * 0.6600000262260437D - 0.08D) * 0.9800000190734863D, land(new Movement1122(world), 0), 0.0D);
        double stopped = (0.0D - 0.08D) * 0.9800000190734863D;
        assertEquals(stopped, land(new Movement1122(world), FastMovement.SNEAK), 0.0D);
        assertEquals(stopped, land(new Movement189(world), 0), 0.0D);
    }

    private static double land(Movement189 movement, int keys) {
        FastPlayer p = at(movement, 0.5D, 0.75D, 0.5D);
        p.motionY = -0.6D;
        movement.tick(p, keys);
        assertTrue(p.onGround);
        return p.motionY;
    }

    @Test
    public void anOpenTrapdoorAboveALadderWithTheSameFacingIsClimbed() {
        assertTrue(slides(new Movement1122(hatch(4, LADDER_NORTH))));
        assertFalse(slides(new Movement1122(hatch(5, LADDER_NORTH))));
        assertFalse(slides(new Movement1122(hatch(0, LADDER_NORTH))));
        assertFalse(slides(new Movement1122(hatch(4, STONE))));
        assertFalse(slides(new Movement189(hatch(4, LADDER_NORTH))));
    }

    private static FastWorld hatch(int meta, BlockKind below) {
        FastWorld world = new FastWorld(-2, -2, -2, 2, 6, 2);
        world.set(0, 1, 0, below);
        world.set(0, 2, 0, BlockKind.of("minecraft:trapdoor", meta, 0.6F, new double[] {0, 0, 0.8125, 1, 1, 1}));
        return world;
    }

    private static boolean slides(Movement189 movement) {
        FastPlayer p = at(movement, 0.5D, 2.9D, 0.5D);
        p.motionY = -0.5D;
        movement.tick(p, 0);
        return p.posY == 2.9D - 0.15D && (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    @Test
    public void fallingWaterIsPulledDownOnlyByAFullSide() {
        assertTrue(downward(new Movement189(beside(GLASS))));
        assertFalse(downward(new Movement1122(beside(GLASS))));
        assertTrue(downward(new Movement1122(beside(STONE))));
        assertFalse(downward(new Movement1122(beside(ICE))));
    }

    private static FastWorld beside(BlockKind kind) {
        FastWorld world = new FastWorld(-2, -2, -2, 2, 2, 2);
        world.set(0, 0, 0, FALLING_WATER);
        world.set(1, 0, 0, kind);
        return world;
    }

    private static boolean downward(Movement189 movement) {
        return movement.flowVector(0, 0, 0, BlockKind.WATER)[1] < -0.9D;
    }

    @Test
    public void waterBehindTheTouchedWallDoesNotBlockTheClimbOut() {
        assertEquals(0.30000001192092896D, climbOut(new Movement1122(pool())), 0.0D);
        assertTrue(climbOut(new Movement189(pool())) < 0.1D);
    }

    private static FastWorld pool() {
        FastWorld world = new FastWorld(-2, -2, -2, 3, 5, 3);
        world.set(0, 0, 0, WATER);
        world.set(1, 0, 0, STONE);
        world.set(1, 1, 0, WATER);
        return world;
    }

    private static double climbOut(Movement189 movement) {
        FastPlayer p = at(movement, 0.5D, 0.5D, 0.5D);
        p.motionX = 0.5D;
        p.motionY = 0.0D;
        movement.tick(p, 0);
        assertTrue(p.collidedHorizontally);
        assertEquals(1.0D, p.maxX, 0.0D);
        return p.motionY;
    }
}
