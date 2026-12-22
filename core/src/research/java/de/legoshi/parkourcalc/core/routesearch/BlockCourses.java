package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

final class BlockCourses {

    static final class Course {
        String name;
        FastWorld world = new FastWorld(-6, -6, -8, 24, 12, 8);
        final FastPlayer start = new FastPlayer();
        ConstraintGoal goal;
        FastWorld[] timeline;
        double[] target;
        int foot;

        Course(String name) {
            this.name = name;
        }

        Course put(int x, int y, int z, BlockKind kind) {
            world.set(x, y, z, kind);
            return this;
        }

        Course row(int from, int to, int y, BlockKind kind) {
            for (int x = from; x <= to; x++) {
                world.set(x, y, 0, kind);
            }
            return this;
        }

        Course slab(int from, int to, int y, BlockKind kind) {
            for (int z = -2; z <= 2; z++) {
                for (int x = from; x <= to; x++) {
                    world.set(x, y, z, kind);
                }
            }
            return this;
        }

        Course from(double x, double y) {
            Movement189 movement = new Movement189(world);
            movement.setPosition(start, x, y, 0.5);
            start.motionY = -0.0784000015258789;
            start.onGround = true;
            return this;
        }

        Course burns() {
            floats(false);
            start.inWater = false;
            start.medium = Movement189.MEDIUM_LAVA;
            return this;
        }

        Course floats(boolean web) {
            start.onGround = false;
            start.motionY = 0.0;
            start.inWeb = web;
            start.inWater = !web;
            start.medium = web ? Movement189.MEDIUM_WEB : Movement189.MEDIUM_WATER;
            return this;
        }

        Course effects(int speed, int slowness, int jump) {
            start.speed = speed;
            start.slowness = slowness;
            start.jumpBoost = jump;
            return this;
        }

        Course to(double x, double y) {
            return to(x, y, 0);
        }

        Course to(double x, double y, int z) {
            List<Constraint> box = new ArrayList<Constraint>();
            box.add(Constraint.range(Constraint.Field.X, x - 0.3, x + 1.3, true, true));
            box.add(Constraint.range(Constraint.Field.Z, z - 0.3, z + 1.3, true, true));
            box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
            goal = new ConstraintGoal(box, y);
            target = new double[]{x + 0.5, y, z + 0.5};
            return this;
        }

        Course within(Constraint... box) {
            goal = new ConstraintGoal(Arrays.asList(box), target[1]);
            return this;
        }

        Course flying(double speed, double rise) {
            start.onGround = false;
            start.motionX = speed;
            start.motionY = rise;
            return this;
        }

        Course timed(int x, int y, BlockKind before, BlockKind after, int tick) {
            FastWorld late = world.copy();
            late.set(x, y, 0, after);
            world.set(x, y, 0, before);
            timeline = new FastWorld[tick + 1];
            Arrays.fill(timeline, world);
            timeline[tick] = late;
            return this;
        }

        FastWorld at(int tick) {
            return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
        }
    }

    static final BlockKind STONE = box("stone", 0, 0, 0, 0, 1, 1, 1);
    static final BlockKind AIR = kind("air", 0, 0.6F);
    static final BlockKind WATER = kind("water", 0, 0.6F);

    private static BlockKind kind(String id, int meta, float slip, double... boxes) {
        return BlockKind.of("minecraft:" + id, meta, slip, boxes);
    }

    private static BlockKind box(String id, int meta, double... boxes) {
        return kind(id, meta, 0.6F, boxes);
    }

    private static BlockKind pot(String id, double bottom) {
        return box(id, 0, 0, 0, 0, 1, bottom, 1, 0, 0, 0, 0.125, 1, 1, 0, 0, 0, 1, 1, 0.125, 0.875, 0, 0, 1, 1, 1, 0, 0, 0.875, 1, 1, 1);
    }

    private static Course plain(String name) {
        return new Course(name).row(0, 2, 0, STONE).from(0.5, 1.0);
    }

    private static Course middle(String name, BlockKind kind, int x, int y, int goalX) {
        return plain(name).put(x, y, 0, kind).put(goalX, 0, 0, STONE).to(goalX, 1.0);
    }

    private static Course onto(String name, BlockKind kind, double top) {
        return plain(name).put(5, 0, 0, STONE).put(5, 1, 0, kind).to(5, 1.0 + top);
    }

    static Course mixed(int seed) {
        return mixed(seed, 2, 5);
    }

    private static Course mixed(int seed, int least, int most) {
        Random random = new Random(seed);
        BlockKind[] kinds = {STONE, STONE, STONE, kind("packed_ice", 0, 0.98F, 0, 0, 0, 1, 1, 1), kind("ice", 0, 0.98F, 0, 0, 0, 1, 1, 1),
                box("soul_sand", 0, 0, 0, 0, 1, 0.875, 1), box("stone_slab", 0, 0, 0, 0, 1, 0.5, 1), box("fence", 0, 0.375, 0, 0.375, 0.625, 1.5, 0.625),
                box("trapdoor", 0, 0, 0, 0, 1, 0.1875, 1), box("trapdoor", 8, 0, 0.8125, 0, 1, 1, 1), box("cobblestone_wall", 0, 0.25, 0, 0.25, 0.75, 1.5, 0.75),
                box("iron_bars", 0, 0.4375, 0, 0, 0.5625, 1, 1), box("chest", 0, 0.0625, 0, 0.0625, 0.9375, 0.875, 0.9375),
                box("skull", 1, 0.25, 0, 0.25, 0.75, 0.5, 0.75), box("enchanting_table", 0, 0, 0, 0, 1, 0.75, 1), pot("cauldron", 0.3125)};
        BlockKind web = kind("web", 0, 0.6F);
        Course out = plain("mixed-" + seed);
        double top = 1.0;
        int x = 2;
        int y = 0;
        int z = 0;
        for (int n = least + random.nextInt(most - least + 1); n > 0; n--) {
            BlockKind next = kinds[random.nextInt(kinds.length)];
            int level = y + random.nextInt(4) / 3 - random.nextInt(4) / 3;
            double rise = level + next.boxes[4] - top;
            level = rise > 1.2 ? level - 1 : level;
            rise = level + next.boxes[4] - top;
            x += random.nextInt(5) == 0 ? 1 : 2 + random.nextInt(rise > 0.0 ? 3 : 4);
            z = Math.max(-4, Math.min(4, z + random.nextInt(3) - 1));
            y = level;
            int length = random.nextInt(3) == 0 ? 2 + random.nextInt(3) : 1;
            boolean roofed = random.nextInt(5) == 0;
            for (int i = 0; i < length; i++) {
                out.put(x + i, y, z, next);
                if (roofed) {
                    out.put(x + i, y + 3 + random.nextInt(2), z, STONE);
                }
            }
            if (random.nextInt(12) == 0) {
                out.put(x - 1, y + 1, z, web);
            }
            x += length - 1;
            top = y + next.boxes[4];
            out.foot = y;
        }
        return out.to(x, top, z);
    }

    static Course wild(int seed) {
        Course out = mixed(seed, 1, 2);
        Random random = new Random(seed * 31L + 7L);
        int x = (int) Math.floor(out.target[0]);
        int z = (int) Math.floor(out.target[2]);
        double y = out.target[1];
        int kind = random.nextInt(4);
        out.name = Arrays.asList("effects-", "ladder-", "water-", "late-").get(kind) + seed;
        if (kind == 0) {
            out.effects(random.nextInt(3), 0, random.nextInt(3));
        } else if (kind == 1) {
            int foot = (int) Math.ceil(y - 1.0e-6) - 1;
            int at = x + 2 + random.nextInt(3);
            int height = 3 + random.nextInt(3);
            for (int up = 0; up < height; up++) {
                out.put(at + 1, foot + up, z, STONE).put(at, foot + up, z, box("ladder", 4, 0.875, 0, 0, 1, 1, 1));
            }
            out.to(at + 1, foot + height, z);
        } else if (kind == 2) {
            int foot = (int) Math.ceil(y - 1.0e-6) - 1;
            for (int i = x + 1; i <= x + 4; i++) {
                for (int side = -1; side <= 1; side++) {
                    out.put(i, foot - 1, z + side, STONE).put(i, foot, z + side, Math.abs(side) == 1 || i == x + 4 ? STONE : WATER);
                }
            }
            out.put(x + 7, foot, z, STONE).to(x + 7, foot + 1.0, z);
        } else {
            FastWorld late = out.world.copy();
            BlockKind goal = out.world.at(x, out.foot, z);
            int tick = 20 + random.nextInt(30);
            out.world.set(x, out.foot, z, AIR);
            out.timeline = new FastWorld[tick + 1];
            Arrays.fill(out.timeline, out.world);
            out.timeline[tick] = late;
            late.set(x, out.foot, z, goal);
        }
        return out;
    }

    static Course changing(int seed) {
        Random random = new Random(seed * 13L + 5L);
        Course out = random.nextInt(3) == 0 ? wild(seed) : mixed(seed, 2, 4);
        out.name = "changing-" + seed;
        FastWorld[] timeline = new FastWorld[81];
        for (int t = 0; t < timeline.length; t++) {
            timeline[t] = out.at(t);
        }
        BlockKind open = box("trapdoor", 4, 0, 0, 0.8125, 1, 1, 1);
        BlockKind shut = box("trapdoor", 0, 0, 0, 0, 1, 0.1875, 1);
        for (int x = 3; x <= 30; x++) {
            for (int z = -6; z <= 6; z++) {
                for (int y = -8; y <= 8; y++) {
                    BlockKind there = out.world.at(x, y, z);
                    if (there == AIR || there.has(BlockKind.AIR) || there.has(BlockKind.WATER) || random.nextInt(3) != 0) {
                        continue;
                    }
                    int tick = 8 + random.nextInt(40);
                    boolean hinged = there.id.endsWith("trapdoor");
                    boolean first = random.nextBoolean();
                    BlockKind other = hinged ? there.meta == 0 ? open : shut : AIR;
                    FastWorld last = null;
                    FastWorld changed = null;
                    for (int t = 0; t < timeline.length; t++) {
                        if (t < tick == first) {
                            if (timeline[t] != last) {
                                last = timeline[t];
                                changed = last.copy();
                                changed.set(x, y, z, other);
                            }
                            timeline[t] = changed;
                        }
                    }
                }
            }
        }
        out.timeline = timeline;
        out.world = timeline[0];
        return out;
    }

    static Course odd(int seed) {
        Random random = new Random(seed * 17L + 3L);
        BlockKind[] kinds = {STONE, kind("packed_ice", 0, 0.98F, 0, 0, 0, 1, 1, 1), box("soul_sand", 0, 0, 0, 0, 1, 0.875, 1),
                box("snow_layer", 3, 0, 0, 0, 1, 0.375, 1), box("carpet", 0, 0, 0, 0, 1, 0.0625, 1), pot("hopper", 0.625), box("farmland", 0, 0, 0, 0, 1, 1, 1),
                box("end_portal_frame", 0, 0, 0, 0, 1, 0.8125, 1), box("stone_slab", 8, 0, 0.5, 0, 1, 1, 1), box("stone_stairs", 0, 0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1),
                box("stone_stairs", 1, 0, 0, 0, 1, 0.5, 1, 0, 0.5, 0, 0.5, 1, 1), box("bed", 0, 0, 0, 0, 1, 0.5625, 1), box("cake", 0, 0.0625, 0, 0.0625, 0.9375, 0.5, 0.9375),
                box("flower_pot", 0, 0.3125, 0, 0.3125, 0.6875, 0.375, 0.6875), box("anvil", 0, 0.125, 0, 0, 0.875, 1, 1), box("trapdoor", 4, 0, 0, 0.8125, 1, 1, 1),
                box("glass_pane", 0, 0, 0, 0.4375, 1, 1, 0.5625), box("daylight_detector", 0, 0, 0, 0, 1, 0.375, 1), box("dragon_egg", 0, 0.0625, 0, 0.0625, 0.9375, 1, 0.9375),
                box("brewing_stand", 0, 0.4375, 0, 0.4375, 0.5625, 0.875, 0.5625, 0, 0, 0, 1, 0.125, 1)};
        Course out = plain("odd-" + seed);
        double top = 1.0;
        int x = 2;
        int y = 0;
        int z = 0;
        for (int n = 2 + random.nextInt(3); n > 0; n--) {
            BlockKind next = kinds[random.nextInt(kinds.length)];
            double height = 0.0;
            for (int q = 0; q < next.boxCount; q++) {
                height = Math.max(height, next.boxes[q * 6 + 4]);
            }
            int level = y + random.nextInt(3) - 1;
            while (level + height - top > 1.2) {
                level--;
            }
            boolean rises = level + height > top;
            boolean aside = random.nextInt(4) == 0;
            int far = 1 + random.nextInt(rises ? 4 : 5);
            int turn = random.nextBoolean() ? 1 : -1;
            x += aside ? random.nextInt(2) : far;
            z += aside ? turn * Math.max(2, far - 1) : random.nextInt(3) - 1;
            y = level;
            int length = random.nextInt(2) == 0 ? 2 + random.nextInt(2) : 1;
            int roof = random.nextInt(4) == 0 ? 2 + random.nextInt(3) : 0;
            for (int i = 0; i < length; i++) {
                out.put(x + i, y, z, next);
                if (roof > 0) {
                    out.put(x + i, y + roof, z, roof == 2 && height > 0.2 ? AIR : random.nextBoolean() ? STONE : box("trapdoor", 8, 0, 0.8125, 0, 1, 1, 1));
                }
            }
            if (random.nextInt(4) == 0) {
                int side = random.nextBoolean() ? 1 : -1;
                out.put(x, y + 1, z + side, STONE).put(x, y + 2, z + side, STONE);
            }
            x += length - 1;
            top = y + height;
        }
        return out.to(x, top, z);
    }

    static List<Course> all() {
        List<Course> out = new ArrayList<Course>();
        BlockKind ice = kind("packed_ice", 0, 0.98F, 0, 0, 0, 1, 1, 1);
        BlockKind soul = box("soul_sand", 0, 0, 0, 0, 1, 0.875, 1);
        BlockKind web = kind("web", 0, 0.6F);
        BlockKind vine = kind("vine", 8, 0.6F);
        BlockKind ladder = box("ladder", 4, 0.875, 0, 0, 1, 1, 1);
        BlockKind lava = kind("lava", 0, 0.6F);
        out.add(middle("stone", STONE, 6, 0, 10));
        out.add(plain("ladder").row(5, 5, 0, STONE).put(6, 1, 0, STONE).put(6, 2, 0, STONE).put(6, 3, 0, STONE).put(5, 1, 0, ladder).put(5, 2, 0, ladder).put(5, 3, 0, ladder).to(6, 4.0));
        out.add(new Course("ice-run").row(0, 3, 0, ice).from(0.5, 1.0).put(8, 0, 0, STONE).to(8, 1.0));
        out.add(plain("ice-middle").row(6, 8, 0, ice).put(12, 0, 0, STONE).to(12, 1.0));
        out.add(plain("ice-roof").row(3, 14, 0, ice).row(3, 14, 3, STONE).to(14, 1.0));
        out.add(plain("ice-roof-short").row(3, 9, 0, ice).row(3, 9, 3, STONE).to(9, 1.0));
        out.add(plain("stone-roof").row(3, 14, 0, STONE).row(3, 14, 3, STONE).to(14, 1.0));
        out.add(plain("stone-roof-short").row(3, 9, 0, STONE).row(3, 9, 3, STONE).to(9, 1.0));
        out.add(plain("ice-roof-gaps").row(3, 5, 0, ice).row(8, 10, 0, ice).row(13, 14, 0, ice).row(3, 14, 3, STONE).to(14, 1.0));
        out.add(new Course("soul-run").row(0, 2, 0, soul).from(0.5, 0.875).put(5, 0, 0, STONE).to(5, 1.0));
        out.add(plain("soul-middle").row(5, 6, 0, soul).put(9, 0, 0, STONE).to(9, 1.0));
        out.add(plain("soul-floor").row(3, 7, 0, soul).put(8, 0, 0, STONE).to(8, 1.0));
        out.add(plain("web-floor").row(3, 8, 0, STONE).slab(4, 4, 1, web).to(8, 1.0));
        out.add(plain("web-fall").put(5, 0, 0, web).put(5, -3, 0, STONE).to(5, -2.0));
        out.add(new Course("web-start").row(0, 2, 0, STONE).put(0, 1, 0, web).from(0.5, 1.0).floats(true).put(5, 0, 0, STONE).to(5, 1.0));
        out.add(new Course("lava-start").row(-1, 3, 0, STONE).put(-1, 1, 0, STONE).row(0, 2, 1, lava).put(3, 1, 0, STONE).put(6, 1, 0, STONE).from(0.5, 1.2).burns().to(6, 2.0));
        out.add(plain("vine-wall").row(5, 5, 0, STONE).put(6, 1, 0, STONE).put(6, 2, 0, STONE).put(6, 3, 0, STONE).put(5, 1, 0, vine).put(5, 2, 0, vine).put(5, 3, 0, vine).to(6, 4.0));
        out.add(onto("carpet", box("carpet", 0, 0, 0, 0, 1, 0.0625, 1), 0.0625));
        out.add(onto("snow-1", box("snow_layer", 0, 0, 0, 0, 1, 0, 1), 0.0));
        out.add(onto("snow-4", box("snow_layer", 3, 0, 0, 0, 1, 0.375, 1), 0.375));
        out.add(plain("snow-path").row(3, 8, 0, STONE).row(4, 7, 1, box("snow_layer", 6, 0, 0, 0, 1, 0.75, 1)).to(8, 1.0));
        out.add(middle("trapdoor-low", box("trapdoor", 0, 0, 0, 0, 1, 0.1875, 1), 5, 0, 8));
        out.add(middle("trapdoor-high", box("trapdoor", 8, 0, 0.8125, 0, 1, 1, 1), 6, 0, 10));
        out.add(middle("trapdoor-open", box("trapdoor", 5, 0, 0, 0, 1, 1, 0.1875), 6, 0, 10));
        out.add(middle("cauldron", pot("cauldron", 0.3125), 6, 0, 10));
        out.add(middle("hopper", pot("hopper", 0.625), 6, 0, 10));
        out.add(middle("fence", box("fence", 0, 0.375, 0, 0.375, 0.625, 1.5, 0.625), 5, 0, 9));
        out.add(plain("fence-row").row(5, 7, 0, box("fence", 0, 0, 0, 0.375, 1, 1.5, 0.625)).put(11, 0, 0, STONE).to(11, 1.0));
        out.add(middle("wall", box("cobblestone_wall", 0, 0.25, 0, 0.25, 0.75, 1.5, 0.75), 5, 0, 9));
        out.add(middle("bars", box("iron_bars", 0, 0.4375, 0, 0.4375, 0.5625, 1, 0.5625), 6, 0, 10));
        out.add(plain("stairs").put(3, 1, 0, box("brick_stairs", 0, 0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1)).put(4, 2, 0, box("brick_stairs", 0, 0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1)).put(5, 2, 0, STONE).put(9, 2, 0, STONE).to(9, 3.0));
        out.add(onto("slab", box("stone_slab", 0, 0, 0, 0, 1, 0.5, 1), 0.5));
        out.add(onto("head", box("skull", 1, 0.25, 0, 0.25, 0.75, 0.5, 0.75), 0.5));
        out.add(onto("chest", box("chest", 0, 0.0625, 0, 0.0625, 0.9375, 0.875, 0.9375), 0.875));
        out.add(onto("enchanting", box("enchanting_table", 0, 0, 0, 0, 1, 0.75, 1), 0.75));
        out.add(middle("anvil", box("anvil", 0, 0.125, 0, 0, 0.875, 1, 1), 6, 0, 10));
        out.add(onto("bed", box("bed", 0, 0, 0, 0, 1, 0.5625, 1), 0.5625));
        out.add(onto("flower-pot", box("flower_pot", 0, 0.3125, 0, 0.3125, 0.6875, 0.375, 0.6875), 0.375));
        out.add(onto("brewing", box("brewing_stand", 0, 0.4375, 0, 0.4375, 0.5625, 0.875, 0.5625, 0, 0, 0, 1, 0.125, 1), 0.875));
        out.add(onto("cactus", box("cactus", 0, 0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375), 0.9375));
        out.add(plain("lily-pad").row(5, 7, 0, WATER).row(4, 8, -1, STONE).put(6, 1, 0, box("waterlily", 0, 0, 0, 0, 1, 0.015625, 1)).put(9, 0, 0, STONE).to(9, 1.0));
        for (int level = 1; level <= 3; level++) {
            out.add(plain("speed-" + level).put(7 + (level > 1 ? 1 : 0), 0, 0, STONE).to(7 + (level > 1 ? 1 : 0), 1.0).effects(level, 0, 0));
            out.add(plain("jump-" + level).put(5, level, 0, STONE).to(5, 1.0 + level).effects(0, 0, level));
        }
        out.add(middle("speed-jump", STONE, 8, 1, 14).effects(2, 0, 2));
        out.add(plain("slowness-1").put(4, 0, 0, STONE).to(4, 1.0).effects(0, 1, 0));
        out.add(new Course("water-start").row(-1, 3, 0, STONE).put(-1, 1, 0, STONE).row(0, 2, 1, WATER).put(3, 1, 0, STONE).put(6, 1, 0, STONE).from(0.5, 1.2).floats(false).to(6, 2.0));
        out.add(plain("water-middle").row(3, 7, -1, STONE).row(4, 6, 0, WATER).put(7, 0, 0, STONE).put(10, 0, 0, STONE).to(10, 1.0));
        out.add(plain("lava-middle").row(3, 7, -1, STONE).row(4, 6, 0, lava).put(7, 0, 0, STONE).put(10, 0, 0, STONE).to(10, 1.0));
        Constraint past = Constraint.scalar(Constraint.Field.X, Constraint.Op.GE, 10.0);
        out.add(middle("goal-past-x", STONE, 6, 0, 10).within(past));
        out.add(middle("goal-past-x-height", STONE, 6, 0, 10).within(past, Constraint.scalar(Constraint.Field.Y, Constraint.Op.GE, 0.5)));
        out.add(middle("goal-tight", STONE, 6, 0, 10).within(Constraint.range(Constraint.Field.X, 11.1, 11.25, true, true), Constraint.range(Constraint.Field.Z, 0.9, 1.0, true, true)));
        out.add(middle("goal-near-edge", STONE, 6, 0, 10).within(Constraint.range(Constraint.Field.X, 9.7, 9.75, true, true)));
        out.add(middle("start-flying", STONE, 6, 0, 10).from(1.5, 1.6).flying(0.2, 0.1));
        out.add(middle("start-falling", STONE, 6, 0, 10).from(0.5, 2.6).flying(0.0, -0.3));
        out.add(middle("start-running", STONE, 6, 0, 10).from(1.9, 1.0).flying(0.15, -0.0784000015258789));
        out.add(middle("timed-appears", AIR, 6, 0, 10).timed(6, 0, AIR, STONE, 10));
        out.add(middle("timed-late", AIR, 6, 0, 10).timed(6, 0, AIR, STONE, 24));
        out.add(middle("timed-goes", STONE, 6, 0, 10).timed(6, 0, STONE, AIR, 22));
        out.add(plain("timed-goal").put(6, 0, 0, STONE).to(6, 1.0).timed(6, 0, AIR, STONE, 12));
        out.add(plain("timed-wall").row(3, 6, 0, STONE).put(3, 2, 0, STONE).to(6, 1.0).timed(3, 1, STONE, AIR, 12));
        return out;
    }

    private BlockCourses() {
    }
}
