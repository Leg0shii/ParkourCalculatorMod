package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

final class ProofWalks {

    static final double HALF = 0.3F;
    static final double TALL = 1.8F;
    static final double NORMAL_FALL = (0.0D - 0.08D) * 0.9800000190734863D;

    private static final double[] FULL = {0, 0, 0, 1, 1, 1};
    private static final double[] SLAB = {0, 0, 0, 1, 0.5, 1};
    private static final double[] UPPER_SLAB = {0, 0.5, 0, 1, 1, 1};
    private static final double[] STAIR_WEST = {0, 0, 0, 1, 0.5, 1, 0, 0.5, 0, 0.5, 1, 1};
    private static final double[] STAIR_NORTH = {0, 0, 0, 1, 0.5, 1, 0, 0.5, 0, 1, 1, 0.5};
    private static final double[] SOUL = {0, 0, 0, 1, 0.875, 1};
    private static final double[] CARPET = {0, 0, 0, 1, 0.0625, 1};
    private static final double[] FENCE = {0.375, 0, 0.375, 0.625, 1.5, 0.625};
    private static final double[] HEAD = {0.25, 0, 0.25, 0.75, 0.5, 0.75};
    private static final double[] TRAPDOOR = {0, 0, 0, 0.1875, 1, 1};
    private static final double[] PANE = {0, 0, 0.4375, 1, 1, 0.5625};
    private static final double[] LADDER_EAST = {0.875, 0, 0, 1, 1, 1};
    private static final double[] LADDER_WEST = {0, 0, 0, 0.125, 1, 1};
    private static final double[] LADDER_SOUTH = {0, 0, 0.875, 1, 1, 1};
    private static final double[] LADDER_NORTH = {0, 0, 0, 1, 1, 0.125};

    static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, FULL);
    static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, FULL);
    static final BlockKind ICE = BlockKind.of("minecraft:ice", 0, 0.98F, FULL);
    static final BlockKind SOUL_SAND = BlockKind.of("minecraft:soul_sand", 0, 0.6F, SOUL);
    static final BlockKind VINE = BlockKind.of("minecraft:vine", 1, 0.6F, new double[0]);
    static final BlockKind[] SHAPES = {
            BlockKind.of("minecraft:stone_slab", 0, 0.6F, SLAB), BlockKind.of("minecraft:stone_slab", 8, 0.6F, UPPER_SLAB),
            BlockKind.of("minecraft:oak_stairs", 1, 0.6F, STAIR_WEST), BlockKind.of("minecraft:oak_stairs", 3, 0.6F, STAIR_NORTH),
            BlockKind.of("minecraft:carpet", 0, 0.6F, CARPET), BlockKind.of("minecraft:oak_fence", 0, 0.6F, FENCE),
            BlockKind.of("minecraft:skull", 1, 0.6F, HEAD), BlockKind.of("minecraft:trapdoor", 7, 0.6F, TRAPDOOR),
            BlockKind.of("minecraft:glass_pane", 0, 0.6F, PANE)
    };
    static final BlockKind[] LADDERS = {
            BlockKind.of("minecraft:ladder", 4, 0.6F, LADDER_EAST), BlockKind.of("minecraft:ladder", 5, 0.6F, LADDER_WEST),
            BlockKind.of("minecraft:ladder", 2, 0.6F, LADDER_SOUTH), BlockKind.of("minecraft:ladder", 3, 0.6F, LADDER_NORTH), VINE
    };

    static final int SIZE = 9;
    static final int FLOOR = 60;

    private ProofWalks() {
    }

    static FastWorld arena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                double r = random.nextDouble();
                BlockKind ground = r < 0.50 ? STONE : r < 0.66 ? SLIME : r < 0.78 ? ICE : r < 0.88 ? SOUL_SAND : null;
                if (ground != null) world.set(offsetX + x, FLOOR - 1, offsetZ + z, ground);
                else if (random.nextInt(3) == 0) world.set(offsetX + x, FLOOR - 1, offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
                r = random.nextDouble();
                if (r < 0.20) {
                    world.set(offsetX + x, FLOOR, offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
                } else if (r < 0.27) {
                    world.set(offsetX + x, FLOOR, offsetZ + z, STONE);
                    if (random.nextBoolean()) world.set(offsetX + x, FLOOR + 1, offsetZ + z, random.nextBoolean() ? STONE : SHAPES[random.nextInt(SHAPES.length)]);
                } else if (r < 0.32) {
                    BlockKind ladder = LADDERS[random.nextInt(LADDERS.length)];
                    int up = 1 + random.nextInt(4);
                    int from = random.nextInt(2);
                    for (int y = from; y < from + up; y++) world.set(offsetX + x, FLOOR + y, offsetZ + z, ladder);
                }
                r = random.nextDouble();
                int roof = FLOOR + 2 + random.nextInt(2);
                if (r < 0.10) world.set(offsetX + x, roof, offsetZ + z, STONE);
                else if (r < 0.16) world.set(offsetX + x, roof, offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
                else if (r < 0.18) world.set(offsetX + x, FLOOR + 1, offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
            }
        }
        return world;
    }

    static FastWorld thinArena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                double r = random.nextDouble();
                if (r < 0.55) world.set(offsetX + x, FLOOR - 1, offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
                else if (r < 0.65) world.set(offsetX + x, FLOOR - 1, offsetZ + z, random.nextBoolean() ? STONE : SLIME);
                else if (r < 0.70) world.set(offsetX + x, FLOOR - 1, offsetZ + z, LADDERS[random.nextInt(LADDERS.length)]);
                if (random.nextInt(25) == 0) world.set(offsetX + x, FLOOR + 1 + random.nextInt(2), offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
            }
        }
        return world;
    }

    static FastWorld ladderArena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                if (random.nextInt(6) != 0) world.set(offsetX + x, FLOOR - 1, offsetZ + z, random.nextInt(8) == 0 ? SLIME : STONE);
                int pick = random.nextInt(12);
                int high = 1 + random.nextInt(4);
                BlockKind kind = pick < 3 ? LADDERS[random.nextInt(LADDERS.length)] : pick == 3 ? STONE : null;
                if (kind != null) for (int y = random.nextInt(2); y < high; y++) world.set(offsetX + x, FLOOR + y, offsetZ + z, kind);
                if (random.nextInt(20) == 0) world.set(offsetX + x, FLOOR + 2 + random.nextInt(3), offsetZ + z, SHAPES[random.nextInt(SHAPES.length)]);
            }
        }
        return world;
    }

    static FastWorld waterArena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        BlockKind water = BlockKind.of("minecraft:water", 0, 0.6F, new double[0]);
        BlockKind lava = BlockKind.of("minecraft:lava", 0, 0.6F, new double[0]);
        BlockKind web = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                world.set(offsetX + x, FLOOR - 2, offsetZ + z, STONE);
                double r = random.nextDouble();
                BlockKind kind = r < 0.12 ? water : r < 0.18 ? lava : r < 0.22 ? web : r < 0.28 ? BlockKind.EMPTY : STONE;
                world.set(offsetX + x, FLOOR - 1, offsetZ + z, kind);
                if (random.nextInt(9) == 0) world.set(offsetX + x, FLOOR, offsetZ + z, random.nextInt(4) == 0 ? water : STONE);
                if (random.nextInt(14) == 0) world.set(offsetX + x, FLOOR + 1, offsetZ + z, STONE);
            }
        }
        return world;
    }

    static FastWorld bounceArena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        int[] heights = {2 + random.nextInt(4), 9};
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                world.set(offsetX + x, FLOOR - 1, offsetZ + z, SLIME);
                if (random.nextInt(3) != 0) continue;
                int top = heights[random.nextInt(2)];
                world.set(offsetX + x, FLOOR + top, offsetZ + z, random.nextInt(3) == 0 ? SLIME : STONE);
            }
        }
        return world;
    }

    static FastWorld postArena(Random random, int offsetX, int offsetZ) {
        FastWorld world = new FastWorld(offsetX - 2, FLOOR - 4, offsetZ - 2, offsetX + SIZE + 2, FLOOR + 12, offsetZ + SIZE + 2);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                if (random.nextInt(5) == 0) continue;
                world.set(offsetX + x, FLOOR - 1, offsetZ + z, SHAPES[random.nextInt(8) == 0 ? 0 : 7 + random.nextInt(2)]);
            }
        }
        return world;
    }

    static FastWorld[] changing(FastWorld world, Random random, int ticks) {
        FastWorld[] timeline = new FastWorld[ticks];
        FastWorld now = world;
        for (int t = 0; t < ticks; t++) {
            if (t > 0 && random.nextInt(8) == 0) {
                now = now.copy();
                for (int i = 0; i < 12; i++) {
                    int x = world.minX() + 2 + random.nextInt(SIZE);
                    int z = world.minZ() + 2 + random.nextInt(SIZE);
                    int y = FLOOR - 1 + random.nextInt(4);
                    BlockKind[] kinds = {BlockKind.EMPTY, STONE, SLIME, LADDERS[random.nextInt(LADDERS.length)], SHAPES[random.nextInt(SHAPES.length)]};
                    now.set(x, y, z, kinds[random.nextInt(kinds.length)]);
                }
            }
            timeline[t] = now;
        }
        return timeline;
    }

    static List<double[]> boxes(FastWorld world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        List<double[]> out = new ArrayList<double[]>();
        for (int x = floor(minX); x <= floor(maxX); x++) {
            for (int z = floor(minZ); z <= floor(maxZ); z++) {
                for (int y = floor(minY) - 1; y <= floor(maxY); y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = kind.boxes;
                        double[] one = {x + b[q * 6], y + b[q * 6 + 1], z + b[q * 6 + 2], x + b[q * 6 + 3], y + b[q * 6 + 4], z + b[q * 6 + 5]};
                        if (one[3] > minX && one[0] < maxX && one[4] > minY && one[1] < maxY && one[5] > minZ && one[2] < maxZ) out.add(one);
                    }
                }
            }
        }
        return out;
    }

    static boolean free(FastWorld world, double x, double y, double z) {
        return boxes(world, x - HALF, y, z - HALF, x + HALF, y + TALL, z + HALF).isEmpty();
    }

    static int floor(double v) {
        return (int) Math.floor(v);
    }

    static boolean ladderAt(FastWorld world, FastPlayer p) {
        return world.at(floor(p.posX), floor(p.minY), floor(p.posZ)).has(BlockKind.LADDER);
    }

    static double[] lines(FastWorld world, FastPlayer p, int axis) {
        List<Double> out = new ArrayList<Double>();
        for (double[] b : boxes(world, p.minX - 1.2, p.minY - 1.1, p.minZ - 1.2, p.maxX + 1.2, p.maxY + 0.7, p.maxZ + 1.2)) {
            out.add(b[axis] - HALF);
            out.add(b[axis + 3] + HALF);
        }
        double at = axis == 0 ? p.posX : p.posZ;
        out.add(Math.floor(at));
        out.add(Math.floor(at) + 1.0);
        double[] lines = new double[out.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = out.get(i);
        return lines;
    }

    static final class Driver {

        private final Random random;
        private int mode;
        private int left;
        private float yaw;
        private int keys;
        private boolean flip;

        Driver(Random random) {
            this.random = random;
        }

        void restart() {
            left = 0;
        }

        int keys(FastWorld world, FastPlayer p) {
            if (left-- <= 0) {
                left = 1 + random.nextInt(12);
                mode = random.nextInt(10);
                yaw = heading(world, p);
                keys = push();
            }
            int k = keys;
            switch (mode) {
                case 0:
                    yaw = random.nextFloat() * 360.0F - 180.0F;
                    k = random.nextInt(128);
                    break;
                case 1:
                    k = FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP;
                    yaw += (random.nextFloat() - 0.5F) * 20.0F;
                    break;
                case 2:
                    k |= FastMovement.SNEAK;
                    break;
                case 3:
                    k |= FastMovement.SNEAK;
                    if (random.nextInt(4) == 0) k |= FastMovement.JUMP;
                    break;
                case 4:
                    k = FastMovement.W | FastMovement.SPRINT | (random.nextInt(3) == 0 ? FastMovement.JUMP : 0);
                    yaw = Math.round(yaw / 90.0F) * 90.0F + (random.nextInt(4) == 0 ? (random.nextFloat() - 0.5F) : 0.0F);
                    break;
                case 5:
                    k = FastMovement.W | FastMovement.SPRINT | (random.nextInt(3) == 0 ? FastMovement.JUMP : 0);
                    yaw = Math.round((yaw - 45.0F) / 90.0F) * 90.0F + 45.0F + (random.nextFloat() - 0.5F) * 10.0F;
                    break;
                case 6:
                    flip = !flip;
                    k = random.nextInt(3) == 0 ? 0 : flip ? FastMovement.W : FastMovement.S;
                    break;
                case 7:
                    k = ladderAt(world, p) ? (random.nextInt(3) == 0 ? FastMovement.SNEAK : FastMovement.W) : k;
                    if (random.nextInt(6) == 0) k |= FastMovement.JUMP;
                    break;
                case 8:
                    if (random.nextInt(3) == 0) k |= FastMovement.JUMP;
                    k ^= random.nextInt(5) == 0 ? FastMovement.SNEAK : 0;
                    break;
                default:
                    k = random.nextInt(4) == 0 ? k : 0;
            }
            if (random.nextInt(7) == 0) yaw = longYaw(random);
            return k;
        }

        float yaw() {
            return yaw;
        }

        private int push() {
            int[] sides = {FastMovement.W, FastMovement.W | FastMovement.A, FastMovement.W | FastMovement.D, FastMovement.S,
                    FastMovement.A, FastMovement.D, FastMovement.S | FastMovement.A};
            int k = sides[random.nextInt(sides.length)];
            if (random.nextInt(3) != 0) k |= FastMovement.SPRINT;
            return k;
        }

        private float heading(FastWorld world, FastPlayer p) {
            if (random.nextInt(3) != 0) return random.nextFloat() * 360.0F - 180.0F;
            double best = 1e9;
            double toX = 0.0;
            double toZ = 1.0;
            for (int x = floor(p.posX) - 3; x <= floor(p.posX) + 3; x++) {
                for (int z = floor(p.posZ) - 3; z <= floor(p.posZ) + 3; z++) {
                    for (int y = floor(p.minY); y <= floor(p.minY) + 1; y++) {
                        BlockKind kind = world.at(x, y, z);
                        if (!kind.has(BlockKind.LADDER) && !(kind.boxCount > 0 && random.nextInt(4) == 0)) continue;
                        double dx = x + 0.5 - p.posX;
                        double dz = z + 0.5 - p.posZ;
                        double d = dx * dx + dz * dz + (kind.has(BlockKind.LADDER) ? 0.0 : 3.0);
                        if (d < best) {
                            best = d;
                            toX = dx;
                            toZ = dz;
                        }
                    }
                }
            }
            return (float) Math.toDegrees(Math.atan2(-toX, toZ));
        }
    }

    private static final float[] LONG_YAWS = longYaws();

    private static float[] longYaws() {
        List<Float> found = new ArrayList<Float>();
        Random random = new Random(5);
        while (found.size() < 4096) {
            float yaw = random.nextFloat() * 720.0F - 360.0F;
            if (length(yaw) > 1.000045) found.add(yaw);
        }
        float[] out = new float[found.size()];
        for (int i = 0; i < out.length; i++) out[i] = found.get(i);
        return out;
    }

    static float longYaw(Random random) {
        return LONG_YAWS[random.nextInt(LONG_YAWS.length)];
    }

    static double length(float yaw) {
        float rad = yaw * (float) Math.PI / 180.0F;
        double s = McSineTable.TABLE[(int) (rad * 10430.378F) & 65535];
        double c = McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535];
        return Math.sqrt(s * s + c * c);
    }

    static final class Counters {

        final long[] counts = new long[NAMES.length];

        private void hit(String name) {
            counts[INDEX.get(name)]++;
        }

        long get(String name) {
            return counts[INDEX.get(name)];
        }

        void clear() {
            java.util.Arrays.fill(counts, 0L);
            deepest = 0.0;
        }

        boolean anyUnder(Counters goal, long most) {
            for (int i = 0; i < counts.length; i++) if (counts[i] > 0L && goal.counts[i] < most) return true;
            return false;
        }

        String happened() {
            StringBuilder out = new StringBuilder();
            for (int i = 1; i < counts.length; i++) if (counts[i] > 0L) out.append(NAMES[i]).append("; ");
            return out.toString();
        }

        void observe(FastWorld world, FastPlayer a, int keys, FastPlayer b) {
            hit("ticks");
            boolean sneak = (keys & FastMovement.SNEAK) != 0;
            boolean jump = (keys & FastMovement.JUMP) != 0 && a.onGround && a.jumpTicks <= 1;
            boolean ladder = ladderAt(world, a);
            boolean ladderAfter = ladderAt(world, b);
            double vy = Math.abs(a.motionY) < 0.005D ? 0.0 : a.motionY;
            double dy = jump ? 0.42F : vy;
            if (ladder && dy < -0.15) dy = -0.15;
            if (ladder && sneak && dy < 0.0) dy = 0.0;
            double moveX = b.posX - a.posX;
            double moveY = b.posY - a.posY;
            double moveZ = b.posZ - a.posZ;
            if (jump) hit("jump");
            if (jump && b.sprinting) hit("sprint jump");
            if (jump && a.jumpTicks == 1) hit("jump after key held");
            if ((keys & FastMovement.JUMP) != 0 && a.onGround && a.jumpTicks > 1) hit("jump key too early");
            if (!a.onGround) hit("air tick");
            if (b.collidedHorizontally) hit("wall touched");
            if (b.collidedHorizontally && b.motionX == 0.0 && b.motionZ == 0.0) hit("corner, both axes stopped");
            if (b.collidedHorizontally && (b.motionX == 0.0) != (b.motionZ == 0.0)) hit("slide along a wall");
            if (b.collidedHorizontally && a.collidedHorizontally) hit("wall touched twice in a row");
            if (Math.abs(moveX) > 0.5 || Math.abs(moveZ) > 0.5) hit("move over half a block");
            boolean headHit = dy > 0.0 && b.collidedVertically && moveY < dy;
            if (headHit && moveY < 1e-12) hit("ceiling already touching");
            if (headHit) hit("ceiling hit");
            if (headHit && b.motionY > -0.05) hit("ceiling hit with slime below, speed kept");
            if (!a.onGround && b.onGround) hit("landing");
            double support = support(world, b);
            if (!a.onGround && b.onGround && support < 1e-2) hit("landing on the last hundredth");
            if (!a.onGround && b.onGround && support > 0.0 && support < 1e-3) hit("landing on the last thousandth");
            if (b.onGround && support > 0.0 && support < 1e-6) hit("stand on the last millionth");
            if (a.onGround && !jump && b.onGround && moveY > 1e-9) hit("step up walking");
            if (a.onGround && !jump && b.onGround && moveY > 1e-9 && b.collidedHorizontally) hit("step up and still a wall");
            if (jump && b.collidedVertically && moveY > 0.42F) hit("step up on the jump tick");
            if (jump && b.collidedVertically && moveY <= 0.42F && support > 0.0 && moveY > 0.01) hit("step or ceiling on the jump tick, low");
            if (!a.onGround && b.onGround && moveY >= 0.0) hit("step in the air");
            if (b.onGround && support == 0.0) hit("ground flag floating");
            if (b.onGround && !a.onGround && Math.abs(b.posY - Math.rint(b.posY)) > 1e-6) hit("landing on slab, stair or other height");
            boolean plain = !b.onGround || !world.at(floor(b.posX), floor(b.posY - 0.2F), floor(b.posZ)).has(BlockKind.SLIME);
            if (a.onGround && sneak && !b.collidedHorizontally && plain && (b.medium & Movement189.MEDIUM_SOUL_SAND) == 0) {
                double keep = world.at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).slipperiness * 0.91F;
                boolean heldX = Math.abs(b.motionX / keep - moveX) > 1e-5;
                boolean heldZ = Math.abs(b.motionZ / keep - moveZ) > 1e-5;
                if (heldX || heldZ) hit("sneak edge holds");
                if (heldX && heldZ) hit("sneak edge holds both axes");
                if ((heldX || heldZ) && jump) hit("sneak edge on the jump tick");
                if (!heldX && !heldZ && support(world, b) == 0.0 && !jump) hit("sneak off an edge or floating");
            }
            if (a.onGround && sneak && (moveX != 0.0 || moveZ != 0.0) && !open(world, a, a.posX, a.posZ) && open(world, a, b.posX, b.posZ)) hit("sneak ends over a gap beside the start");
            if (a.onGround && sneak && open(world, a, a.posX, a.posZ) && !open(world, a, b.posX, b.posZ)) hit("sneak from a gap onto support");
            if (a.onGround && sneak && b.collidedHorizontally && open(world, a, b.posX, b.posZ)) hit("sneak at an edge with a wall");
            if (a.onGround && sneak && ladder) hit("sneak on the ground in a ladder");
            if (b.collidedHorizontally && (b.medium & Movement189.MEDIUM_SOUL_SAND) != 0) hit("soul sand and wall");
            if (jump && below(world, b).has(BlockKind.SLIME) && b.collidedVertically) hit("jump tick ends on slime or under a ceiling over slime");
            if (ladder && headHit) hit("ladder with ceiling");
            if (!a.onGround && b.onGround && b.collidedHorizontally) hit("landing and wall");
            if (a.onGround && a.motionY > 0.005) hit("ground flag with upward speed");
            if (a.onGround && a.motionY > 0.005 && !jump && b.collidedVertically && moveY != dy) hit("ground flag with upward speed, step or ceiling");
            if (ladder) hit("ladder tick");
            if (ladder && (Math.abs(Math.abs(b.motionX) - (double) 0.15F * (double) 0.91F) < 1e-9 || Math.abs(Math.abs(b.motionZ) - (double) 0.15F * (double) 0.91F) < 1e-9)) hit("ladder clamp");
            if (b.motionY == (0.2D - 0.08D) * 0.9800000190734863D) hit("ladder climb");
            if (b.motionY == (0.2D - 0.08D) * 0.9800000190734863D && !ladder) hit("ladder climb from outside");
            if (b.motionY == (0.2D - 0.08D) * 0.9800000190734863D && b.onGround) hit("ladder climb with ground flag");
            if (ladder && a.motionY < -0.15 && !sneak && moveY == b.posY - a.posY && Math.abs(moveY + 0.15) < 1e-9) hit("ladder slide");
            if (ladder && sneak && vy < 0.0 && !jump) hit("ladder hold");
            if (ladder && sneak && a.onGround && !b.onGround && !jump) hit("ladder hold takes the ground flag");
            if (!ladder && ladderAfter && !a.onGround) hit("ladder catch");
            if (ladder && !ladderAfter) hit("ladder left");
            if (ladder && jump) hit("jump in a ladder");
            BlockKind below = world.at(floor(b.posX), floor(b.posY - 0.20000000298023224D), floor(b.posZ));
            if (b.onGround && below.has(BlockKind.SLIME) && !sneak && dy < -0.09) hit("slime bounce");
            if (b.onGround && below.has(BlockKind.SLIME) && !sneak && dy > -0.1) hit("slime slow walk");
            if (b.onGround && below.has(BlockKind.SLIME) && sneak) hit("slime sneaking");
            if (a.onGround && !b.onGround && vy == 0.0 && !jump && moveY == 0.0) hit("standing with vertical speed zero");
            if (!below.has(BlockKind.SLIME) && b.onGround && touches(world, b, BlockKind.SLIME)) hit("feet touch slime, centre beside it");
            if (a.onGround && world.at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).slipperiness > 0.9F) hit("ice tick");
            if (a.onGround && world.at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).has(BlockKind.AIR)) hit("ground tick, centre over air");
            if ((b.medium & Movement189.MEDIUM_SOUL_SAND) != 0) hit("soul sand");
            slow("x", a.motionX);
            slow("x", a.motionZ);
            if (a.motionY != 0.0 && Math.abs(a.motionY) < 0.005D) hit("vertical speed under 0.005");
            if (length(b.yaw) > 1.000045 && (b.moveForward != 0.0F || b.moveStrafe != 0.0F)) hit("longest sine table yaw");
            if (b.moveForward != 0.0F && b.moveStrafe != 0.0F) hit("diagonal keys");
            double depth = depth(world, a);
            if (depth > 0.0) hit("inside a block by rounding");
            if (depth > 1e-7) {
                hit("inside a block, more than rounding");
                deepest = Math.max(deepest, depth);
            }
            if (line(world, b)) hit("within 1e-9 of a cell line");
        }

        private static BlockKind below(FastWorld world, FastPlayer p) {
            return world.at(floor(p.posX), floor(p.posY - 0.20000000298023224D), floor(p.posZ));
        }

        private static boolean open(FastWorld world, FastPlayer from, double x, double z) {
            return boxes(world, x - HALF, from.minY - 1.0D, z - HALF, x + HALF, from.maxY - 1.0D, z + HALF).isEmpty();
        }

        private void slow(String axis, double v) {
            double s = Math.abs(v);
            if (s > 0.0 && s < 0.005D) hit("speed under 0.005 stopped");
            if (s >= 0.005D && s < 0.0055D) hit("speed just over 0.005");
            if (s > 0.0045D && s < 0.005D) hit("speed just under 0.005");
        }

        double deepest;

        private static double depth(FastWorld world, FastPlayer p) {
            double most = 0.0;
            for (double[] b : boxes(world, p.minX, p.minY, p.minZ, p.maxX, p.maxY, p.maxZ)) {
                double x = Math.min(p.maxX - b[0], b[3] - p.minX);
                double y = Math.min(p.maxY - b[1], b[4] - p.minY);
                double z = Math.min(p.maxZ - b[2], b[5] - p.minZ);
                most = Math.max(most, Math.min(x, Math.min(y, z)));
            }
            return most;
        }

        private static boolean line(FastWorld world, FastPlayer b) {
            for (double[] box : boxes(world, b.minX - 0.001, b.minY, b.minZ - 0.001, b.maxX + 0.001, b.maxY, b.maxZ + 0.001)) {
                if (Math.abs(b.maxX - box[0]) < 1e-9 || Math.abs(b.minX - box[3]) < 1e-9 || Math.abs(b.maxZ - box[2]) < 1e-9 || Math.abs(b.minZ - box[5]) < 1e-9) return true;
            }
            return false;
        }

        private static boolean touches(FastWorld world, FastPlayer b, int flag) {
            int y = floor(b.posY - 0.2);
            return world.at(floor(b.minX), y, floor(b.minZ)).has(flag) || world.at(floor(b.maxX), y, floor(b.minZ)).has(flag)
                    || world.at(floor(b.minX), y, floor(b.maxZ)).has(flag) || world.at(floor(b.maxX), y, floor(b.maxZ)).has(flag);
        }

        void add(Counters other) {
            deepest = Math.max(deepest, other.deepest);
            for (int i = 0; i < counts.length; i++) counts[i] += other.counts[i];
        }

        void print() {
            StringBuilder zero = new StringBuilder();
            for (int i = 0; i < counts.length; i++) {
                System.out.println(String.format(Locale.ROOT, "EVENT %12d  %s", counts[i], NAMES[i]));
                if (counts[i] == 0L) zero.append(zero.length() == 0 ? "" : ", ").append(NAMES[i]);
            }
            System.out.println("DEEPEST inside a block " + deepest);
            System.out.println("UNTESTED " + (zero.length() == 0 ? "none" : zero.toString()));
        }
    }

    static double support(FastWorld world, FastPlayer p) {
        double best = 0.0;
        for (double[] b : boxes(world, p.minX, p.minY - 1e-6, p.minZ, p.maxX, p.minY + 1e-6, p.maxZ)) {
            if (Math.abs(b[4] - p.minY) > 1e-6) continue;
            double x = Math.min(p.maxX, b[3]) - Math.max(p.minX, b[0]);
            double z = Math.min(p.maxZ, b[5]) - Math.max(p.minZ, b[2]);
            best = Math.max(best, Math.min(x, z));
        }
        return best;
    }

    static final String[] NAMES = {"ticks", "jump", "sprint jump", "jump after key held", "jump key too early", "air tick", "wall touched",
            "corner, both axes stopped", "slide along a wall", "wall touched twice in a row", "move over half a block", "ceiling already touching",
            "ceiling hit", "ceiling hit with slime below, speed kept", "landing", "landing on the last hundredth", "landing on the last thousandth",
            "stand on the last millionth", "step up walking", "step up and still a wall", "step up on the jump tick",
            "step or ceiling on the jump tick, low", "step in the air", "ground flag floating", "landing on slab, stair or other height",
            "sneak edge holds", "sneak edge holds both axes", "sneak edge on the jump tick", "sneak off an edge or floating", "sneak ends over a gap beside the start",
            "sneak from a gap onto support", "sneak at an edge with a wall", "sneak on the ground in a ladder", "soul sand and wall",
            "jump tick ends on slime or under a ceiling over slime", "ladder with ceiling", "landing and wall", "ground flag with upward speed",
            "ground flag with upward speed, step or ceiling", "ladder tick",
            "ladder clamp", "ladder climb", "ladder climb from outside", "ladder climb with ground flag", "ladder slide", "ladder hold",
            "ladder hold takes the ground flag", "ladder catch", "ladder left", "jump in a ladder", "slime bounce", "slime slow walk",
            "slime sneaking", "standing with vertical speed zero", "feet touch slime, centre beside it", "ice tick", "ground tick, centre over air",
            "soul sand", "speed under 0.005 stopped", "speed just over 0.005", "speed just under 0.005", "vertical speed under 0.005",
            "longest sine table yaw", "diagonal keys", "inside a block by rounding", "inside a block, more than rounding", "within 1e-9 of a cell line"};

    private static final Map<String, Integer> INDEX = new HashMap<String, Integer>();

    static {
        for (int i = 0; i < NAMES.length; i++) INDEX.put(NAMES[i], i);
    }

    static FastPlayer randomState(FastWorld world, Movement189 model, Random random) {
        FastPlayer p = new FastPlayer();
        for (int attempt = 0; attempt < 400; attempt++) {
            double x = world.minX() + 2 + random.nextDouble() * SIZE;
            double z = world.minZ() + 2 + random.nextDouble() * SIZE;
            double y = FLOOR + random.nextInt(5) * 0.5 + (random.nextInt(3) == 0 ? 0.0 : random.nextDouble());
            boolean ground = random.nextInt(2) == 0;
            model.setPosition(p, x, y, z);
            if (random.nextInt(2) == 0) x = nearLine(lines(world, p, 0), x, random);
            if (random.nextInt(2) == 0) z = nearLine(lines(world, p, 2), z, random);
            if (ground) {
                double top = Double.NaN;
                for (double[] b : boxes(world, x - HALF, y - 3.0, z - HALF, x + HALF, y, z + HALF)) top = Double.isNaN(top) ? b[4] : Math.max(top, b[4]);
                if (Double.isNaN(top)) continue;
                y = top;
            } else if (random.nextInt(6) == 0) {
                for (double[] b : boxes(world, x - HALF, y + TALL, z - HALF, x + HALF, y + TALL + 1.0, z + HALF)) y = b[1] - TALL - random.nextInt(2) * random.nextDouble() * 0.1;
            } else if (random.nextInt(4) == 0) {
                for (double[] b : boxes(world, x - HALF, y - 2.0, z - HALF, x + HALF, y, z + HALF)) y = b[4] + random.nextDouble() * 0.3;
            }
            model.setPosition(p, x, y, z);
            if (!free(world, p.posX, p.posY, p.posZ)) continue;
            p.onGround = ground;
            double speed = random.nextInt(4) == 0 ? 0.0 : random.nextInt(3) == 0 ? 0.35 : 0.01 + 0.2 * random.nextDouble();
            double angle = random.nextDouble() * 2 * Math.PI;
            p.motionX = speed * Math.cos(angle);
            p.motionZ = speed * Math.sin(angle);
            if (random.nextInt(5) == 0) p.motionX = Math.signum(p.motionX) * (0.005 + (random.nextDouble() - 0.5) * 1e-4);
            if (random.nextInt(5) == 0) p.motionZ = Math.signum(p.motionZ) * (0.005 + (random.nextDouble() - 0.5) * 1e-4);
            if (random.nextInt(8) == 0) p.motionX = 0.0;
            if (random.nextInt(8) == 0) p.motionZ = 0.0;
            p.motionY = NORMAL_FALL;
            if (!ground) {
                p.motionY = 0.42 - random.nextDouble() * 1.2;
                if (random.nextInt(8) == 0) p.motionY = 0.0;
                if (random.nextInt(8) == 0) p.motionY = (random.nextDouble() - 0.5) * 0.02;
            } else if (random.nextInt(6) == 0) {
                p.motionY = (0.2D - 0.08D) * 0.9800000190734863D;
            } else if (random.nextInt(8) == 0) {
                p.motionY = 0.0;
            }
            p.sprinting = random.nextInt(3) != 0;
            p.jumpMovementFactor = p.sprinting ? 0.026F : 0.02F;
            p.prevMoveForward = p.sprinting ? 1.0F : 0.0F;
            p.sprintingTicksLeft = p.sprinting ? 600 : 0;
            return p;
        }
        return null;
    }

    private static double nearLine(double[] lines, double at, Random random) {
        double best = lines[0];
        for (double line : lines) if (Math.abs(line - at) < Math.abs(best - at)) best = line;
        double[] off = {0.0, 0.0, 1e-9, -1e-9, 1e-6, -1e-6, 1e-3, -1e-3, 0.05, -0.05};
        double shift = off[random.nextInt(off.length)] * (random.nextInt(2) == 0 ? 1.0 : random.nextDouble());
        return Math.abs(shift) < 1e-10 ? best : best + shift;
    }

    static void aimAtLine(FastWorld world, FastPlayer p, int keys, Movement189 model, Random random) {
        FastPlayer trial = p.copy();
        model.tick(trial, keys);
        boolean onX = random.nextBoolean();
        double[] lines = lines(world, p, onX ? 0 : 2);
        double moved = onX ? trial.posX : trial.posZ;
        double target = nearLine(lines, moved, random);
        double shift = target - moved;
        if (Math.abs(shift) > 0.3) return;
        if (onX) p.motionX += shift;
        else p.motionZ += shift;
    }

    static FastPlayer jitter(FastWorld world, FastPlayer from, Movement189 model, Random random) {
        FastPlayer p = from.copy();
        double x = p.posX;
        double z = p.posZ;
        if (random.nextInt(2) == 0) x = nearLine(lines(world, p, 0), x, random);
        if (random.nextInt(2) == 0) z = nearLine(lines(world, p, 2), z, random);
        if (Math.abs(x - p.posX) > 0.6 || Math.abs(z - p.posZ) > 0.6 || !free(world, x, p.posY, z)) return p;
        boolean supported = support(world, p) > 0.0;
        double top = p.maxY;
        model.setPosition(p, x, p.posY, z);
        p.maxY = top;
        if (p.onGround && supported && support(world, p) == 0.0) return from.copy();
        if (random.nextInt(4) == 0) p.motionX = Math.copySign(0.005 + (random.nextDouble() - 0.5) * 1e-4, p.motionX);
        if (random.nextInt(4) == 0) p.motionZ = Math.copySign(0.005 + (random.nextDouble() - 0.5) * 1e-4, p.motionZ);
        return p;
    }
}
