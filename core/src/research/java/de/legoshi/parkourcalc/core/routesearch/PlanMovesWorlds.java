package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;

import java.util.Random;

final class PlanMovesWorlds {

    private static final BlockKind STONE = box("stone", 0, 0, 0, 0, 1, 1, 1);
    private static final BlockKind SOIL = box("farmland", 0, 0, 0, 0, 1, 0.9375, 1);
    private static final BlockKind FENCE = box("fence", 0, 0.375, 0, 0.375, 0.625, 1.5, 0.625);
    private static final BlockKind LADDER_EAST = box("ladder", 4, 0.875, 0, 0, 1, 1, 1);
    private static final BlockKind LADDER_SOUTH = box("ladder", 2, 0, 0, 0.875, 1, 1, 1);
    private static final BlockKind LADDER_NORTH = box("ladder", 3, 0, 0, 0, 1, 1, 0.125);
    private static final BlockKind[] LOW = {box("stone_slab", 0, 0, 0, 0, 1, 0.5, 1), box("bed", 0, 0, 0, 0, 1, 0.5625, 1),
            box("carpet", 0, 0, 0, 0, 1, 0.0625, 1), box("snow_layer", 3, 0, 0, 0, 1, 0.375, 1), box("trapdoor", 0, 0, 0, 0, 1, 0.1875, 1)};

    private PlanMovesWorlds() {
    }

    private static BlockKind box(String id, int meta, double... boxes) {
        return BlockKind.of("minecraft:" + id, meta, 0.6F, boxes);
    }

    static BlockCourses.Course course(String kind, int seed) {
        Random random = new Random(seed * 7919L + 11L);
        BlockCourses.Course out = new BlockCourses.Course(kind + "-" + seed);
        out.put(0, 0, 0, STONE).put(1, 0, 0, STONE);
        double[] goal = "rungs".equals(kind) ? rungs(out, random) : "falls".equals(kind) ? falls(out, random) : "steps".equals(kind) ? steps(out, random)
                : "drops".equals(kind) ? drops(out, random) : "cage".equals(kind) ? cage(out, random) : "pool".equals(kind) ? pool(out, random)
                : "gaps".equals(kind) ? gaps(out, random) : "corners".equals(kind) ? corners(out, random) : "posts".equals(kind) ? posts(out, random) : "twins".equals(kind) ? twins(out, random) : roofs(out, random);
        out.from(0.5, 1.0);
        if (random.nextInt(3) > 0) {
            out.start.motionX = 0.12 * random.nextDouble();
            out.start.sprinting = true;
        }
        return out.to((int) goal[0], goal[1], (int) goal[2]);
    }

    private static double[] rungs(BlockCourses.Course c, Random random) {
        int far = 4 + random.nextInt(4);
        int down = -1 - random.nextInt(4);
        int side = random.nextInt(2) * 2 - 1;
        int at = 2 + random.nextInt(far - 2);
        for (int x = 1; x <= far; x++) {
            for (int y = down; y <= 3; y++) {
                c.put(x, y, side, STONE);
                if (random.nextInt(3) > 0) {
                    c.put(x, y, -side, STONE);
                }
            }
        }
        int top = -random.nextInt(2);
        for (int y = down + random.nextInt(2); y <= top; y++) {
            c.put(at, y, 0, side > 0 ? LADDER_SOUTH : LADDER_NORTH);
        }
        c.put(far, down, 0, STONE);
        return new double[]{far, down + 1.0, 0};
    }

    private static double[] falls(BlockCourses.Course c, Random random) {
        int down = -3 - random.nextInt(3);
        int x = 2 + random.nextInt(4);
        int z = random.nextInt(3) - 1;
        for (int dx = 0; dx < 2; dx++) {
            c.put(x + dx, down, z, STONE);
        }
        int far = x + 1 + random.nextInt(2);
        c.put(far, down, z, STONE).put(far, down + 1, z, random.nextInt(3) == 0 ? FENCE : random.nextBoolean() ? STONE : LOW[random.nextInt(LOW.length)]);
        double top = down + 1.0 + c.world.at(far, down + 1, z).boxes[4];
        return new double[]{far, top, z};
    }

    private static double[] steps(BlockCourses.Course c, Random random) {
        c.put(1, 0, 0, random.nextBoolean() ? SOIL : STONE);
        boolean gap = random.nextBoolean();
        int x = gap ? 3 : 2;
        int z = random.nextInt(3) - 1;
        if (c.world.at(1, 0, 0).boxes[4] < 1.0) {
            c.put(x, 0, z, FENCE);
            c.put(x + 2, 0, z, STONE).put(x + 2, 1, z, STONE);
            return new double[]{x + 2, 2.0, z};
        }
        c.put(x, 0, z, STONE).put(x, 1, z, LOW[random.nextInt(2)]);
        int far = x + 2 + random.nextInt(3);
        c.put(far, 1, z, STONE);
        return new double[]{far, 2.0, z};
    }

    private static double[] drops(BlockCourses.Course c, Random random) {
        int at = 2 + random.nextInt(3);
        int low = -4 + random.nextInt(2);
        for (int y = low + 1; y <= 1; y++) {
            c.put(at + 1, y, 0, STONE).put(at, y, 0, LADDER_EAST);
        }
        int z = random.nextInt(2) * 2 - 1;
        for (int x = at - 1; x <= at + 1; x++) {
            for (int k = 0; k <= 3; k++) {
                if (random.nextInt(3) > 0) {
                    c.put(x, low, z * k, STONE);
                    if (random.nextInt(2) == 0) {
                        c.put(x, low + 1, z * k, LOW[random.nextInt(LOW.length)]);
                    }
                }
            }
        }
        int far = 3 + random.nextInt(3);
        c.put(at, low, z * far, STONE).put(at, low + 1, z * far, BlockCourses.AIR);
        return new double[]{at, low + 1.0, z * far};
    }

    private static double[] roofs(BlockCourses.Course c, Random random) {
        int at = 2 + random.nextInt(2);
        int high = 2 + random.nextInt(3);
        for (int y = 0; y <= high; y++) {
            c.put(at + 1, y, 0, STONE).put(at, y, 0, LADDER_EAST);
        }
        int side = random.nextInt(2) * 2 - 1;
        int lid = 3 + random.nextInt(high);
        c.put(at, lid, side, STONE);
        if (random.nextBoolean()) {
            c.put(at - 1, lid, 0, STONE);
        }
        return new double[]{at + 1, high + 1.0, 0};
    }

    private static double[] cage(BlockCourses.Course c, Random random) {
        int at = 2 + random.nextInt(2);
        int low = random.nextInt(2);
        int high = low + 1 + random.nextInt(3);
        BlockKind rung = random.nextBoolean() ? LADDER_EAST : random.nextBoolean() ? LADDER_SOUTH : LADDER_NORTH;
        for (int y = low - 1; y <= high + 3; y++) {
            for (int x = at - 1; x <= at + 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if ((x != at || z != 0) && x > 1 && random.nextInt(100) < 18) {
                        c.put(x, y, z, random.nextInt(3) == 0 ? LOW[random.nextInt(LOW.length)] : STONE);
                    }
                }
            }
        }
        for (int y = low; y <= high; y++) {
            c.put(at, y, 0, rung);
            c.put(at + (rung == LADDER_EAST ? 1 : 0), y, rung == LADDER_SOUTH ? 1 : rung == LADDER_NORTH ? -1 : 0, STONE);
        }
        int z = random.nextInt(3) - 1;
        int x = at + 1 + random.nextInt(2);
        int y = high + 1 - random.nextInt(3);
        c.put(x, y - 1, z, STONE).put(x, y, z, BlockCourses.AIR).put(x, y + 1, z, BlockCourses.AIR);
        return new double[]{x, y, z};
    }

    private static double[] pool(BlockCourses.Course c, Random random) {
        int from = 2 + random.nextInt(2);
        int to = from + 1 + random.nextInt(2);
        int deep = 1 + random.nextInt(2);
        for (int x = from - 1; x <= to + 1; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = -deep - 1; y <= -1; y++) {
                    boolean edge = x < from || x > to || z == -2 || z == 2 || y == -deep - 1;
                    c.put(x, y, z, edge ? STONE : BlockCourses.WATER);
                }
            }
        }
        int top = random.nextInt(2);
        int z = random.nextInt(3) - 1;
        if (top > 0) {
            c.put(to + 1, 0, z, random.nextBoolean() ? STONE : LOW[random.nextInt(LOW.length)]);
        }
        double height = top == 0 ? 0.0 : c.world.at(to + 1, 0, z).boxes[4];
        return new double[]{to + 1, height, z};
    }

    private static double[] corners(BlockCourses.Course c, Random random) {
        int x = 1;
        int z = 0;
        int y = 0;
        for (int i = 0; i < 3; i++) {
            x += 1 + random.nextInt(2);
            z = Math.max(-3, Math.min(3, z + random.nextInt(5) - 2));
            y = Math.max(-3, Math.min(2, y + random.nextInt(3) - 1));
            BlockKind kind = random.nextInt(3) == 0 ? FENCE : random.nextInt(2) == 0 ? LOW[random.nextInt(LOW.length)] : STONE;
            c.put(x, y, z, kind);
            if (random.nextInt(3) == 0) {
                c.put(x, y + 1, z, LOW[random.nextInt(LOW.length)]);
            }
            if (random.nextInt(4) == 0) {
                c.put(x, y + 3, z, STONE);
            }
        }
        BlockKind above = c.world.at(x, y + 1, z);
        BlockKind own = c.world.at(x, y, z);
        return new double[]{x, above.boxCount > 0 ? y + 1.0 + above.boxes[4] : y + own.boxes[4], z};
    }

    private static double[] gaps(BlockCourses.Course c, Random random) {
        int at = 2;
        for (int y = 0; y <= 6; y++) {
            c.put(at + 1, y, 0, STONE).put(at, y, 0, LADDER_EAST);
        }
        int side = random.nextInt(2) * 2 - 1;
        int z = side * (3 + random.nextInt(4));
        int x = at - random.nextInt(3);
        int y = random.nextInt(4) - 1;
        c.put(x, y, z, STONE);
        return new double[]{x, y + 1.0, z};
    }

    private static double[] posts(BlockCourses.Course c, Random random) {
        int at = 2 + random.nextInt(4);
        int low = random.nextInt(2);
        int high = low + 1 + random.nextInt(3);
        for (int y = low; y <= high; y++) {
            c.put(at + 1, y, 0, STONE).put(at, y, 0, LADDER_EAST);
        }
        int side = random.nextInt(2) * 2 - 1;
        for (int y = low; y <= high + 2; y++) {
            if (random.nextInt(4) > 0) {
                c.put(at - 1, y, side, STONE);
            }
        }
        int far = random.nextInt(3) - 1;
        c.put(at + 1, high, far, STONE);
        return new double[]{at + 1, high + 1.0, far};
    }

    private static double[] twins(BlockCourses.Course c, Random random) {
        int at = 2 + random.nextInt(2);
        int middle = 1 + random.nextInt(2);
        int high = middle + 1 + random.nextInt(2);
        int side = random.nextInt(2) * 2 - 1;
        boolean corner = random.nextBoolean();
        for (int y = 0; y <= high; y++) {
            c.put(at + 1, y, 0, STONE);
            if (y <= middle) {
                c.put(at, y, 0, LADDER_EAST);
            }
            if (y >= middle - random.nextInt(2)) {
                if (corner) {
                    c.put(at + 1, y, side, side > 0 ? LADDER_NORTH : LADDER_SOUTH);
                } else {
                    c.put(at + 1, y, side, STONE).put(at, y, side, LADDER_EAST);
                }
            }
        }
        return new double[]{at + 1, high + 1.0, 0};
    }
}
