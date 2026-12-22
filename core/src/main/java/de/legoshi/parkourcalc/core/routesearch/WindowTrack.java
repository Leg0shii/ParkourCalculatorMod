package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

final class WindowTrack {

    private static final double WATERLINE = 0.4;
    private static final int TALLEST = 40;
    private static final int PASSES = BlockKind.LADDER | BlockKind.WATER | FastWorld.NEAR_BOXED;
    private static final int MOST = WindowRollout.MAX_TICKS;
    private static final double HALF_WIDTH = 0.3F;
    private static final double INERTIA = 0.005;
    private static final double BASE_SPEED = 0.10000000149011612;
    private static final float WALKS = (float) BASE_SPEED;
    private static final float SPRINTS = (float) (BASE_SPEED * (1.0 + 0.30000001192092896));
    private static final float PUSHES = 1.0E-4F;
    private static final double CLIMBS = 0.15F;

    enum Room { EMPTY, UNIFORM, REAL }

    private final boolean[] level = new boolean[MOST];
    private final boolean[] leaps = new boolean[MOST];
    private final boolean[] slides = new boolean[MOST];
    private final boolean[] moves = new boolean[MOST];
    private final boolean[] placed = new boolean[MOST];
    private final Room[] rooms = new Room[MOST];
    private final int[] lowest = new int[MOST];
    private final int[] highest = new int[MOST];
    private final int[] wetFrom = new int[MOST];
    private final int[] wetTo = new int[MOST];
    private final float[] aside = new float[MOST];
    private final float[] ahead = new float[MOST];
    private final double[] drag = new double[MOST];
    private final FastWorld[] worlds = new FastWorld[MOST];

    private final double[] placeX = new double[MOST + 1];
    private final double[] placeZ = new double[MOST + 1];
    private final int[] contacts = new int[MOST + 1];
    private final int[] left = new int[MOST + 1];
    private final int[] hanging = new int[MOST + 1];
    private final int[] airborne = new int[MOST + 1];
    private final boolean[] ground = new boolean[MOST + 1];

    private final boolean known;
    private final double west;
    private final double east;
    private final double north;
    private final double south;

    WindowTrack(FastWorld extent) {
        known = extent.rules() == MovementRules.V1_8_9;
        west = extent.minX();
        east = extent.maxX() + 1.0;
        north = extent.minZ();
        south = extent.maxZ() + 1.0;
    }

    void refuse(int tick) {
        level[tick] = false;
    }

    boolean level(int tick) {
        return level[tick];
    }

    int contact(int tick) {
        return contacts[tick];
    }

    int left(int tick) {
        return left[tick];
    }

    int hanging(int tick) {
        return hanging[tick];
    }

    int airborne(int tick) {
        return airborne[tick];
    }

    boolean ground(int tick) {
        return ground[tick];
    }

    void placed(int tick, boolean moved) {
        placed[tick] = moved;
    }

    boolean goesOn(int tick, int contact, boolean onGround, int groundLeft, int hangs, int flies) {
        return contacts[tick] == contact && ground[tick] == onGround && left[tick] == groundLeft && hanging[tick] == hangs && airborne[tick] == flies;
    }

    void keep(int tick, FastPlayer p, int contact, boolean onGround, int groundLeft, int hangs, int flies) {
        placeX[tick] = p.posX;
        placeZ[tick] = p.posZ;
        contacts[tick] = contact;
        ground[tick] = onGround;
        left[tick] = groundLeft;
        hanging[tick] = hangs;
        airborne[tick] = flies;
    }

    void restore(FastPlayer[] states, int until) {
        for (int i = 0; i <= until; i++) {
            states[i].posX = placeX[i];
            states[i].posZ = placeZ[i];
        }
    }

    void record(int tick, FastPlayer a, FastPlayer b, int keys, FastWorld world, Room room) {
        level[tick] = false;
        if (!known || a.inWeb || b.inWeb || b.inWater || b.collidedHorizontally || a.onGround && (b.sneaking || a.speed != 0 || a.slowness != 0)) {
            return;
        }
        float slip = BlockKind.EMPTY.slipperiness;
        if (room == Room.UNIFORM) {
            if (!inside(a.posX, a.posZ) || !inside(b.posX, b.posZ) || !clears(world, a, b)) {
                return;
            }
            slip = world.at(floor(a.posX), floor(a.minY) - 1, floor(a.posZ)).slipperiness;
        } else if (room == Room.REAL) {
            if (a.onGround || b.collidedVertically || (b.medium & ~Movement189.MEDIUM_LADDER) != 0) {
                return;
            }
            lowest[tick] = floor(Math.min(a.minY, b.minY));
            highest[tick] = floor(Math.max(a.maxY, b.maxY) + 1.0) - 1;
            wetFrom[tick] = floor(Math.min(a.minY, b.minY) + WATERLINE);
            wetTo[tick] = floor(Math.max(a.maxY, b.maxY) - WATERLINE);
            if (highest[tick] - lowest[tick] > TALLEST || !open(world, tick, a, b.minX, b.minZ, b.maxX, b.maxZ)) {
                return;
            }
        }
        float kept = a.onGround ? slip * 0.91F : 0.91F;
        float push = a.onGround ? (b.sprinting ? SPRINTS : WALKS) * (0.16277136F / (kept * kept * kept)) : a.jumpMovementFactor;
        float strafe = b.moveStrafe * 0.98F;
        float forward = b.moveForward * 0.98F;
        float size = strafe * strafe + forward * forward;
        moves[tick] = size >= PUSHES;
        if (moves[tick]) {
            size = (float) Math.sqrt((double) size);
            if (size < 1.0F) {
                size = 1.0F;
            }
            size = push / size;
            strafe = strafe * size;
            forward = forward * size;
        }
        aside[tick] = strafe;
        ahead[tick] = forward;
        drag[tick] = (double) kept;
        leaps[tick] = (keys & FastMovement.JUMP) != 0 && a.onGround && a.jumpTicks <= 1 && b.sprinting;
        slides[tick] = room == Room.REAL && (b.medium & Movement189.MEDIUM_LADDER) != 0;
        rooms[tick] = room;
        worlds[tick] = world;
        level[tick] = true;
    }

    private boolean open(FastWorld world, int tick, FastPlayer a, double minX, double minZ, double maxX, double maxZ) {
        int west = floor(Math.min(a.minX, minX));
        int north = floor(Math.min(a.minZ, minZ));
        int east = floor(Math.max(a.maxX, maxX) + 1.0) - 1;
        int south = floor(Math.max(a.maxZ, maxZ) + 1.0) - 1;
        int low = lowest[tick];
        int near = world.near(west, low - 1, north, east, highest[tick], south);
        if ((near & ~PASSES) != 0) {
            return false;
        }
        for (int x = west; x <= east && (near & FastWorld.NEAR_BOXED) != 0; x++) {
            for (int z = north; z <= south; z++) {
                if (world.boxedBits(x, z, low, highest[tick]) != 0L || world.tallAt(x, low - 1, z)) {
                    return false;
                }
            }
        }
        return (near & BlockKind.WATER) == 0 || dry(world, west, wetFrom[tick], north, east, wetTo[tick], south);
    }

    private static boolean dry(FastWorld world, int west, int low, int north, int east, int high, int south) {
        for (int y = low; y <= high; y++) {
            for (int x = west; x <= east; x++) {
                for (int z = north; z <= south; z++) {
                    if (world.at(x, y, z).has(BlockKind.WATER)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean clears(FastWorld world, FastPlayer a, FastPlayer b) {
        int low = floor(Math.min(a.minY, b.minY)) - 2;
        int high = floor(Math.max(a.maxY, b.maxY)) + 1;
        int x = floor(b.posX);
        int z = floor(b.posZ);
        int near = world.near(floor(Math.min(a.minX, b.minX)) - 1, low, floor(Math.min(a.minZ, b.minZ)) - 1,
                floor(Math.max(a.maxX, b.maxX)) + 1, high, floor(Math.max(a.maxZ, b.maxZ)) + 1);
        if ((near & ~FastWorld.NEAR_BOXED) != 0) {
            return false;
        }
        for (int y = low; y <= high; y++) {
            BlockKind kind = world.at(x, y, z);
            if (kind.has(BlockKind.SLIME)) {
                return false;
            }
            for (int q = 0; q < kind.boxCount; q++) {
                if (b.maxY > y + kind.boxes[q * 6 + 1] && b.minY < y + kind.boxes[q * 6 + 4]) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean slide(int tick, FastPlayer a, FastPlayer b, float yaw) {
        double x = Math.abs(a.motionX) < INERTIA ? 0.0 : a.motionX;
        double z = Math.abs(a.motionZ) < INERTIA ? 0.0 : a.motionZ;
        if (leaps[tick]) {
            float turned = yaw * 0.017453292F;
            x -= (double) (sin(turned) * 0.2F);
            z += (double) (cos(turned) * 0.2F);
        }
        if (moves[tick]) {
            float turned = yaw * (float) Math.PI / 180.0F;
            float sin = sin(turned);
            float cos = cos(turned);
            x += (double) (aside[tick] * cos - ahead[tick] * sin);
            z += (double) (ahead[tick] * cos + aside[tick] * sin);
        }
        Room room = rooms[tick];
        if (room == Room.REAL && slides[tick] != worlds[tick].at(floor(placeX[tick]), floor(a.minY), floor(placeZ[tick])).has(BlockKind.LADDER)) {
            return false;
        }
        if (slides[tick]) {
            x = Math.max(-CLIMBS, Math.min(CLIMBS, x));
            z = Math.max(-CLIMBS, Math.min(CLIMBS, z));
        }
        double minX = a.minX + x;
        double maxX = a.maxX + x;
        double minZ = a.minZ + z;
        double maxZ = a.maxZ + z;
        double posX = (minX + maxX) / 2.0;
        double posZ = (minZ + maxZ) / 2.0;
        if (room == Room.UNIFORM && (!inside(placeX[tick], placeZ[tick]) || !inside(posX, posZ))
                || room == Room.REAL && !open(worlds[tick], tick, a, minX, minZ, maxX, maxZ)) {
            return false;
        }
        if (placed[tick]) {
            minX = posX - HALF_WIDTH;
            maxX = posX + HALF_WIDTH;
            minZ = posZ - HALF_WIDTH;
            maxZ = posZ + HALF_WIDTH;
        }
        b.posX = posX;
        b.posZ = posZ;
        b.minX = minX;
        b.maxX = maxX;
        b.minZ = minZ;
        b.maxZ = maxZ;
        b.motionX = x * drag[tick];
        b.motionZ = z * drag[tick];
        b.yaw = yaw;
        placeX[tick + 1] = posX;
        placeZ[tick + 1] = posZ;
        return true;
    }

    private boolean inside(double x, double z) {
        return x >= west && x < east && z >= north && z < south;
    }

    static boolean sameButSideways(FastPlayer a, FastPlayer b) {
        return a.posY == b.posY && a.minY == b.minY && a.maxY == b.maxY && a.motionY == b.motionY && a.onGround == b.onGround
                && a.collidedHorizontally == b.collidedHorizontally && a.collidedVertically == b.collidedVertically
                && a.inWater == b.inWater && a.inWeb == b.inWeb && a.sprinting == b.sprinting && a.sneaking == b.sneaking
                && a.jumpTicks == b.jumpTicks && a.jumpMovementFactor == b.jumpMovementFactor && a.fallDistance == b.fallDistance
                && a.prevSneak == b.prevSneak && a.prevMoveForward == b.prevMoveForward && a.sprintToggleTimer == b.sprintToggleTimer
                && a.sprintingTicksLeft == b.sprintingTicksLeft && a.speed == b.speed && a.slowness == b.slowness && a.jumpBoost == b.jumpBoost
                && a.moveForward == b.moveForward && a.moveStrafe == b.moveStrafe && a.medium == b.medium
                && a.turnCost == b.turnCost && a.turnRate == b.turnRate;
    }

    private static float sin(float turned) {
        return McSineTable.TABLE[(int) (turned * 10430.378F) & 65535];
    }

    private static float cos(float turned) {
        return McSineTable.TABLE[(int) (turned * 10430.378F + 16384.0F) & 65535];
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
