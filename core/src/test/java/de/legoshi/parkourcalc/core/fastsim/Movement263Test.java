package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.SurfaceKind;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class Movement263Test {

    private static final double[] NONE = {};
    private static final double[] CUBE = {0, 0, 0, 1, 1, 1};
    private static final double RESTING = -0.0784000015258789D;
    private static final double SIDE = 0.3F;
    private static final BlockKind STONE = kind("stone", 0.6F, CUBE);
    private static final BlockKind ICE = kind("ice", 0.98F, CUBE);
    private static final BlockKind BLUE_ICE = kind("blue_ice", 0.989F, CUBE);
    private static final BlockKind SOUL_SAND = kind("soul_sand", 0.6F, new double[] {0, 0, 0, 1, 0.875, 1});
    private static final BlockKind VINE = kind("vine", 0.6F, NONE);
    private static final BlockKind COBWEB = kind("cobweb", 0.6F, NONE);
    private static final BlockKind WATER = kind("water", 0.6F, NONE);

    private static BlockKind kind(String name, float slipperiness, double[] boxes) {
        return Movement263.kind("minecraft:" + name, 0, slipperiness, boxes, false);
    }

    private static BlockKind slab(double top) {
        return kind("smooth_stone_slab", 0.6F, new double[] {0, 0, 0, 1, top, 1});
    }

    private static FastWorld empty(int half) {
        return new FastWorld(-half, -3, -half, half, 8, half);
    }

    private static FastWorld floor(int half, BlockKind kind) {
        FastWorld world = empty(half);
        fill(world, -half, 0, -half, half, 0, half, kind);
        return world;
    }

    private static void fill(FastWorld world, int x0, int y0, int z0, int x1, int y1, int z1, BlockKind kind) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    world.set(x, y, z, kind);
                }
            }
        }
    }

    private static FastPlayer at(FastMovement movement, double x, double y, double z) {
        FastPlayer p = new FastPlayer();
        movement.reset(p, x, y, z, 0.0D, RESTING, 0.0D, 0.0F);
        return p;
    }

    private static FastPlayer flying(FastMovement movement, double x, double y, double z) {
        FastPlayer p = at(movement, x, y, z);
        p.onGround = false;
        p.motionY = 0.0D;
        return p;
    }

    private static void run(FastMovement movement, FastPlayer p, int keys, int ticks) {
        for (int i = 0; i < ticks; i++) movement.tick(p, keys);
    }

    @Test
    public void theRulesObjectNamesTheModel() {
        MovementRules rules = MovementRules.V26_3;
        Movement189 m = rules.movement(empty(1));
        assertTrue(m instanceof Movement263);
        assertSame(rules, m.rules());
        assertEquals(rules.speedCut, m.speedCut(), 0.0D);
        assertEquals(rules.sneakProbe, m.sneakProbe(), 0.0D);
        assertTrue(rules.joinedCut && rules.wideTable && rules.airTap && rules.lateSneak);
        assertTrue(rules.carriedPosition && rules.refusesFluids);
        assertSame(rules, MovementRules.forVersion("26.3"));
        assertSame(rules, MovementRules.forVersion("26.2"));
        assertNull(MovementRules.forVersion("1.21.3"));
        assertNull(MovementRules.forVersion(null));
        assertFalse(MovementRules.V1_8_9.joinedCut || MovementRules.V1_12_2.joinedCut);
    }

    @Test
    public void randomRunsAgreeWithTheAngleSolversModel() {
        for (BlockKind ground : new BlockKind[] {STONE, ICE, BLUE_ICE}) {
            Movement263 movement = new Movement263(floor(80, ground));
            assertEquals(0, disagreements(movement, 1.0D, ground.slipperiness, SurfaceKind.NORMAL, 128, "26.3"));
            assertTrue(disagreements(movement, 1.0D, ground.slipperiness, SurfaceKind.NORMAL, 128, "1.21.3") > 0);
        }
    }

    @Test
    public void randomRunsOnSoulSandAgreeWithTheAngleSolversModel() {
        Movement263 movement = new Movement263(floor(40, SOUL_SAND));
        int noJump = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;
        assertEquals(0, disagreements(movement, 0.875D, 0.6D, SurfaceKind.SOULSAND, noJump + 1, "26.3"));
    }

    @Test
    public void randomRunsInVinesAndWebsAgreeWithTheAngleSolversModel() {
        FastWorld vines = new FastWorld(-40, -80, -40, 40, 80, 40);
        fill(vines, -40, -80, -40, 40, 80, 40, VINE);
        assertEquals(0, disagreements(new Movement263(vines), 1.0D, Double.NaN, SurfaceKind.LADDER, 128, "26.3"));
        FastWorld webs = new FastWorld(-40, -80, -40, 40, 80, 40);
        fill(webs, -40, -80, -40, 40, 80, 40, COBWEB);
        assertEquals(0, disagreements(new Movement263(webs), 1.0D, Double.NaN, SurfaceKind.COBWEB, 128, "26.3"));
    }

    private static int disagreements(Movement263 movement, double top, double slip, SurfaceKind surface, int keySets, String version) {
        Random random = new Random(7L);
        int wrong = 0;
        for (int round = 0; round < 80; round++) {
            int n = 60;
            FastPlayer p = new FastPlayer();
            movement.reset(p, 0.5D, top, 0.5D, 0.0D, RESTING, 0.0D, (random.nextFloat() - 0.5F) * 720.0F);
            JumpPhysicsInputs in = new JumpPhysicsInputs(n);
            in.startPos = new Vec3dCore(p.posX, p.posY, p.posZ);
            in.initialVelocity = new Vec3dCore(p.motionX, p.motionY, p.motionZ);
            in.jumpTick = -1;
            in.jumpPerTick = new boolean[n];
            in.sneakPerTick = new boolean[n];
            in.slipPerTick = new double[n];
            in.sprintPerTick = new boolean[n];
            in.forwardInputPerTick = new float[n];
            in.strafeInputPerTick = new float[n];
            in.surfacePerTick = new SurfaceKind[n];
            in.incomingSprint = false;
            double[] yaws = new double[n];
            FastPlayer[] states = new FastPlayer[n];
            int keys = 0;
            for (int t = 0; t < n; t++) {
                if (random.nextInt(4) == 0) keys = random.nextInt(keySets);
                p.yaw += (random.nextFloat() - 0.5F) * 90.0F;
                yaws[t] = p.yaw;
                boolean jump = (keys & FastMovement.JUMP) != 0;
                in.surfacePerTick[t] = surface == SurfaceKind.COBWEB && t == 0 && !p.inWeb ? SurfaceKind.NORMAL : surface;
                in.slipPerTick[t] = p.onGround ? slip : Double.NaN;
                in.jumpPerTick[t] = surface == SurfaceKind.LADDER ? jump : jump && p.onGround && p.jumpTicks <= 1;
                in.sneakPerTick[t] = (keys & FastMovement.SNEAK) != 0;
                movement.tick(p, keys);
                assertFalse(Movement263.refused(p));
                in.sprintPerTick[t] = p.sprinting;
                in.forwardInputPerTick[t] = p.moveForward;
                in.strafeInputPerTick[t] = p.moveStrafe;
                states[t] = p.copy();
            }
            ForwardPath path = ExactJumpModel.forMcVersion(version).forward(in, yaws);
            for (int t = 0; t < n; t++) {
                boolean vertical = surface == SurfaceKind.LADDER || surface == SurfaceKind.COBWEB;
                FastPlayer q = states[t];
                if (q.motionX != path.velX[t + 1] || q.motionZ != path.velZ[t + 1] || q.posX != path.posX[t + 1]
                        || q.posZ != path.posZ[t + 1] || vertical && (q.posY != path.posY[t + 1] || q.motionY != path.velY[t + 1])) {
                    wrong++;
                    break;
                }
            }
        }
        return wrong;
    }

    @Test
    public void aModelThatRemembersTheLastPlayerAgreesWithAFreshOneAndNothingEndsInsideABlock() {
        Random random = new Random(3L);
        BlockKind[] kinds = {STONE, ICE, SOUL_SAND, COBWEB, slab(0.5D), kind("oak_fence", 0.6F, new double[] {0.375, 0, 0.375, 0.625, 1.5, 0.625}),
                kind("smooth_stone_slab", 0.6F, new double[] {0, 0.5, 0, 1, 1, 1}),
                Movement263.kind("minecraft:ladder", 2, 0.6F, new double[] {0, 0, 0.8125, 1, 1, 1}, false)};
        int grounded = 0;
        for (int round = 0; round < 400; round++) {
            FastWorld world = new FastWorld(-6, -3, -6, 6, 12, 6);
            fill(world, -6, 0, -6, 6, 0, 6, STONE);
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    for (int y = 1; y < 8; y++) {
                        if (random.nextInt(6) == 0) world.set(x, y, z, kinds[random.nextInt(kinds.length)]);
                    }
                }
            }
            Movement263 kept = new Movement263(world);
            FastPlayer a = flying(kept, random.nextDouble() * 8 - 4, 9.0D, random.nextDouble() * 8 - 4);
            FastPlayer b = flying(kept, random.nextDouble() * 8 - 4, 9.0D, random.nextDouble() * 8 - 4);
            FastPlayer c = a.copy();
            int keys = 0;
            for (int t = 0; t < 120; t++) {
                if (random.nextInt(5) == 0) keys = random.nextInt(128);
                a.yaw += (random.nextFloat() - 0.5F) * 40.0F;
                c.yaw = a.yaw;
                kept.tick(a, keys);
                if (round % 2 == 0) kept.tick(b, keys);
                new Movement263(world).tick(c, keys);
                assertEquals(c.describe(), a.describe());
                assertTrue(depth(world, a) < 1.0e-9);
                if (a.onGround) grounded++;
            }
        }
        assertTrue(grounded > 5000);
    }

    private static double depth(FastWorld world, FastPlayer p) {
        double worst = 0.0D;
        for (int x = (int) Math.floor(p.minX); x <= Math.floor(p.maxX); x++) {
            for (int y = (int) Math.floor(p.minY) - 1; y <= Math.floor(p.maxY); y++) {
                for (int z = (int) Math.floor(p.minZ); z <= Math.floor(p.maxZ); z++) {
                    double[] box = world.at(x, y, z).boxes;
                    if (box.length == 0) continue;
                    double ox = Math.min(x + box[3] - p.minX, p.maxX - x - box[0]);
                    double oy = Math.min(y + box[4] - p.minY, p.maxY - y - box[1]);
                    double oz = Math.min(z + box[5] - p.minZ, p.maxZ - z - box[2]);
                    worst = Math.max(worst, Math.min(ox, Math.min(oy, oz)));
                }
            }
        }
        return worst;
    }

    @Test
    public void slowSpeedsAreCutTogether() {
        Movement263 movement = new Movement263(empty(1));
        double[][] cases = {{0.0029D, 0.0D}, {0.0029D, 0.1D}, {0.0025D, 0.0025D}, {0.002D, 0.002D}, {0.0D, 0.0031D}};
        for (double[] c : cases) {
            FastPlayer p = flying(movement, 0.5D, 5.0D, 0.5D);
            p.motionX = c[0];
            p.motionZ = c[1];
            movement.tick(p, 0);
            boolean stops = c[0] * c[0] + c[1] * c[1] < 9.0E-6D;
            assertEquals(stops ? 0.5D : 0.5D + c[0], p.posX, 0.0D);
            assertEquals(stops ? 0.5D : 0.5D + c[1], p.posZ, 0.0D);
        }
    }

    @Test
    public void aSidewaysMoveUnderATenMillionthIsDroppedOnTheGroundAndKeptInTheAir() {
        for (int air = 0; air < 2; air++) {
            Movement263 movement = new Movement263(floor(3, STONE));
            FastPlayer p = at(movement, 0.5D, air == 0 ? 1.0D : 3.0D, 0.5D);
            p.motionX = 5.0E-8D;
            p.motionZ = 0.1D;
            movement.tick(p, 0);
            assertEquals(air == 0 ? 0.5D : 0.5D + 5.0E-8D, p.posX, 0.0D);
            assertEquals(0.6D, p.posZ, 1.0e-12);
        }
    }

    @Test
    public void aHeldJumpKeyJumpsAgainAfterTenTicksAndAFreshPressAtOnce() {
        FastWorld world = floor(3, STONE);
        fill(world, -3, 3, -3, 3, 3, 3, STONE);
        assertEquals(10, ticksBetweenJumps(new Movement263(world), false));
        assertTrue(ticksBetweenJumps(new Movement263(world), true) < 10);
    }

    private static int ticksBetweenJumps(Movement263 movement, boolean release) {
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        int first = -1;
        for (int t = 0; t < 40; t++) {
            boolean ground = p.onGround;
            movement.tick(p, release && !ground ? 0 : FastMovement.JUMP);
            if (!ground || p.onGround) continue;
            if (first >= 0) return t - first;
            first = t;
        }
        return -1;
    }

    @Test
    public void aSecondPressSprintsInTheAirAndTheBackKeyOrSneakClosesTheWindow() {
        assertTrue(taps(FastMovement.W, 0, FastMovement.W));
        assertTrue(taps(FastMovement.W, 0, 0, 0, 0, 0, FastMovement.W));
        assertFalse(taps(FastMovement.W, 0, 0, 0, 0, 0, 0, FastMovement.W));
        assertFalse(taps(FastMovement.W, FastMovement.S, FastMovement.W));
        assertFalse(taps(FastMovement.W, FastMovement.SNEAK, 0, FastMovement.W));
        assertFalse(taps(FastMovement.W, FastMovement.W, FastMovement.W));
    }

    private static boolean taps(int... keys) {
        Movement263 movement = new Movement263(empty(4));
        FastPlayer p = flying(movement, 0.5D, 5.0D, 0.5D);
        for (int k : keys) movement.tick(p, k);
        return p.sprinting;
    }

    @Test
    public void theSneakSlowdownComesOneTickLateAndDoesNotEndASprint() {
        Movement263 movement = new Movement263(floor(8, STONE));
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, p, FastMovement.W | FastMovement.SPRINT, 3);
        assertTrue(p.sprinting);
        movement.tick(p, FastMovement.W | FastMovement.SNEAK);
        assertEquals(0.98F, p.moveForward, 0.0F);
        assertEquals(1.0D + (double) 1.5F, p.maxY, 0.0D);
        movement.tick(p, FastMovement.W | FastMovement.SNEAK);
        assertEquals(0.98F * 0.3F, p.moveForward, 1.0e-7F);
        assertTrue(p.sprinting);
        movement.tick(p, FastMovement.W);
        assertEquals(0.98F * 0.3F, p.moveForward, 1.0e-7F);
        assertEquals(1.0D + (double) 1.8F, p.maxY, 0.0D);
        movement.tick(p, FastMovement.W);
        assertEquals(0.98F, p.moveForward, 0.0F);
    }

    @Test
    public void aGrazedWallKeepsTheSprintAndAHardOneEndsIt() {
        for (float degrees : new float[] {4.0F, 30.0F}) {
            FastWorld world = floor(8, STONE);
            fill(world, 1, 1, -8, 1, 4, 8, STONE);
            Movement263 movement = new Movement263(world);
            FastPlayer p = at(movement, 1.0D - SIDE, 1.0D, 0.5D);
            p.yaw = -degrees;
            run(movement, p, FastMovement.W | FastMovement.SPRINT, 4);
            assertTrue(p.collidedHorizontally);
            assertEquals(degrees < 8.0F, Movement263.softWall(p));
            assertEquals(degrees < 8.0F, p.sprinting);
        }
    }

    @Test
    public void theLargerHorizontalMoveGoesFirst() {
        FastWorld world = empty(4);
        world.set(1, 1, 1, STONE);
        for (int first = 0; first < 2; first++) {
            Movement263 movement = new Movement263(world);
            FastPlayer p = flying(movement, 0.6D, 1.2D, 0.6D);
            p.motionX = first == 0 ? 0.4D : 0.3D;
            p.motionZ = first == 0 ? 0.3D : 0.4D;
            movement.tick(p, 0);
            assertEquals(first == 0 ? 1.0D : 1.0D - SIDE, p.posX, 1.0e-12);
            assertEquals(first == 0 ? 1.0D - SIDE : 1.0D, p.posZ, 1.0e-12);
        }
    }

    @Test
    public void aStepIsTakenToTheFirstEdgeThatHelpsAndNotBackDown() {
        FastWorld world = floor(6, STONE);
        fill(world, -6, 1, 1, 6, 1, 6, slab(0.5D));
        Movement263 movement = new Movement263(world);
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, p, FastMovement.W, 5);
        assertEquals(1.5D, p.posY, 0.0D);
        assertTrue(p.onGround);
        assertFalse(p.collidedHorizontally);
        fill(world, -6, 1, 1, 6, 1, 6, slab(0.625D));
        FastPlayer q = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, q, FastMovement.W, 5);
        assertEquals(1.0D, q.posY, 0.0D);
        assertEquals(1.0D - SIDE, q.posZ, 1.0e-12);
        assertTrue(q.collidedHorizontally);
    }

    @Test
    public void sneakingHoldsAtAnEdgeOfMoreThanSixTenths() {
        assertTrue(sneakOff(0.25D).posZ < 1.3D);
        assertTrue(sneakOff(0.5D).posZ > 1.4D);
    }

    private static FastPlayer sneakOff(double lowTop) {
        FastWorld world = floor(6, STONE);
        fill(world, -6, 0, 1, 6, 0, 6, slab(lowTop));
        Movement263 movement = new Movement263(world);
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, p, FastMovement.W | FastMovement.SNEAK, 40);
        return p;
    }

    @Test
    public void theBlockThatCarriesThePlayerDecidesTheFriction() {
        FastWorld world = empty(4);
        world.set(0, 0, 0, ICE);
        Movement263 movement = new Movement263(world);
        FastPlayer p = at(movement, 1.2D, 1.0D, 0.5D);
        assertTrue(p.onGround);
        p.motionZ = 0.1D;
        movement.tick(p, 0);
        assertEquals(0.1D * (double) (0.98F * 0.91F), p.motionZ, 0.0D);
    }

    @Test
    public void theBlockLeftBehindStillDecidesTheFrictionOneTickLater() {
        FastWorld world = empty(4);
        world.set(0, 0, 0, ICE);
        Movement263 movement = new Movement263(world);
        FastPlayer p = at(movement, 1.2D, 1.0D, 0.5D);
        p.motionX = 0.3D;
        movement.tick(p, 0);
        assertTrue(p.onGround);
        assertTrue(p.minX > 1.0D);
        double vx = p.motionX;
        assertEquals(0.3D * (double) (0.98F * 0.91F), vx, 0.0D);
        movement.tick(p, 0);
        assertFalse(p.onGround);
        assertEquals(vx * (double) (0.98F * 0.91F), p.motionX, 0.0D);
    }

    @Test
    public void theJumpKeyClimbsWithoutAWall() {
        FastWorld world = empty(2);
        fill(world, 0, 0, 0, 0, 8, 0, VINE);
        Movement263 movement = new Movement263(world);
        FastPlayer p = flying(movement, 0.5D, 2.0D, 0.5D);
        movement.tick(p, FastMovement.JUMP);
        assertEquals((0.2D - 0.08D) * (double) 0.98F, p.motionY, 0.0D);
        p.motionY = -0.5D;
        double y = p.posY;
        movement.tick(p, 0);
        assertEquals(y - (double) 0.15F, p.posY, 0.0D);
        y = p.posY;
        movement.tick(p, FastMovement.SNEAK);
        assertEquals(y, p.posY, 0.0D);
    }

    @Test
    public void fluidsCrawlingAndUnknownBlocksAreRefusedAndThePlayerStaysPut() {
        assertRefused(world(0, 1, 0, WATER), 0);
        assertRefused(world(0, 1, 0, kind("lava", 0.6F, NONE)), 0);
        assertRefused(world(0, 1, 0, Movement263.kind("minecraft:oak_fence", 0, 0.6F, new double[] {0.375, 0, 0.375, 0.625, 0.5, 0.625}, true)), 0);
        for (String name : new String[] {"powder_snow", "sweet_berry_bush", "scaffolding", "bubble_column"}) {
            assertRefused(world(0, 1, 0, kind(name, 0.6F, NONE)), 0);
        }
        assertRefused(world(0, 0, 0, kind("honey_block", 0.6F, new double[] {0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375})), 0);
        assertRefused(world(0, 0, 0, kind("slime_block", 0.8F, CUBE)), 0);
        assertRefused(world(0, 0, 0, kind("red_bed", 0.6F, new double[] {0, 0, 0, 1, 0.5625, 1})), 0);
        assertRefused(world(0, 2, 0, kind("smooth_stone_slab", 0.6F, new double[] {0, 0.25, 0, 1, 1, 1})), 0);
    }

    @Test
    public void aCeilingBelowOneAndAHalfIsRefusedAndOneAboveItForcesTheLowBox() {
        FastWorld low = floor(6, STONE);
        fill(low, -1, 2, 1, 1, 2, 6, kind("smooth_stone_slab", 0.6F, new double[] {0, 0.6, 0, 1, 1, 1}));
        Movement263 movement = new Movement263(low);
        FastPlayer p = at(movement, 0.5D, 1.0D, 0.5D);
        run(movement, p, FastMovement.W | FastMovement.SNEAK, 40);
        movement.tick(p, FastMovement.W);
        movement.tick(p, FastMovement.W);
        assertTrue(p.posZ > 1.0D);
        assertFalse(Movement263.refused(p));
        assertTrue(p.lowBox);
        assertEquals(0.98F * 0.3F, p.moveForward, 1.0e-7F);
        assertEquals(1.0D + (double) 1.5F, p.maxY, 0.0D);
    }

    private static FastWorld world(int x, int y, int z, BlockKind kind) {
        FastWorld world = floor(3, STONE);
        world.set(x, y, z, kind);
        return world;
    }

    private static void assertRefused(FastWorld world, int keys) {
        Movement263 movement = new Movement263(world);
        FastPlayer p = new FastPlayer();
        double y = world.at(0, 0, 0).boxes[4];
        movement.setPosition(p, 0.5D, y, 0.5D);
        p.motionY = RESTING;
        p.onGround = true;
        run(movement, p, keys, 2);
        assertTrue(Movement263.refused(p));
        double x = p.posX;
        run(movement, p, FastMovement.W | FastMovement.SPRINT, 5);
        assertTrue(Movement263.refused(p));
        assertEquals(x, p.posX, 0.0D);
        assertEquals(0.5D, p.posZ, 0.0D);
        assertFalse(p.onGround);
        movement.world(floor(3, STONE));
        movement.reset(p, 0.5D, 1.0D, 0.5D, 0.0D, RESTING, 0.0D, 0.0F);
        assertFalse(Movement263.refused(p));
    }

    @Test
    public void aSneakingPlayerOnSlimeIsNotRefused() {
        Movement263 movement = new Movement263(floor(3, kind("slime_block", 0.8F, CUBE)));
        FastPlayer p = flying(movement, 0.5D, 1.2D, 0.5D);
        p.medium = 0;
        run(movement, p, FastMovement.SNEAK, 10);
        assertFalse(Movement263.refused(p));
        assertTrue(p.onGround);
        movement.tick(p, 0);
        assertTrue(Movement263.refused(p));
    }

    @Test
    public void theBlockNamesOfTheNewestVersionAreUnderstood() {
        assertTrue(kind("cobweb", 0.6F, NONE).has(BlockKind.WEB));
        assertTrue(kind("slime_block", 0.8F, CUBE).has(BlockKind.SLIME));
        assertTrue(kind("white_bed", 0.6F, CUBE).has(BlockKind.BED));
        assertTrue(kind("cherry_fence_gate", 0.6F, CUBE).has(BlockKind.FENCE_LIKE));
        assertTrue(kind("mud_brick_wall", 0.6F, CUBE).has(BlockKind.FENCE_LIKE));
        for (String name : Arrays.asList("ladder", "vine", "weeping_vines", "twisting_vines_plant", "cave_vines")) {
            assertTrue(kind(name, 0.6F, NONE).has(BlockKind.LADDER));
        }
        assertFalse(kind("stone", 0.6F, CUBE).has(BlockKind.FENCE_LIKE | BlockKind.LADDER | BlockKind.WEB));
    }
}
