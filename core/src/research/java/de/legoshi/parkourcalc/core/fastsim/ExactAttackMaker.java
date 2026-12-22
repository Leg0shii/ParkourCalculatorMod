package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

final class ExactAttackMaker {

    private static final int[][] OFFSETS = {{4800, 8450}, {0, 0}, {-5, -5}, {-700, 123}, {4095, -4}};
    private static final double[] TOPS = {0.0625, 0.125, 0.1875, 0.25, 0.5, 0.5625, 0.625, 0.75, 0.8125, 0.875, 0.9375, 1.0, 1.0, 1.0};
    private static final int[] PUSHES = {FastMovement.W, FastMovement.W | FastMovement.A, FastMovement.W | FastMovement.D, FastMovement.S,
            FastMovement.A, FastMovement.D, 0, FastMovement.S | FastMovement.D};

    private final Random random;
    private final String kinds;
    private final int longest;
    private final int climbs;
    private int[] must = new int[0];

    ExactAttackMaker(Random random, String kinds, int longest, int climbs) {
        this.random = random;
        this.kinds = kinds;
        this.longest = longest;
        this.climbs = climbs;
    }

    private static final class Found {
        FastPlayer at;
        int[] keys;
        float[] yaws;
    }

    private FastWorld world(String kind, int x, int z) {
        FastWorld world = built(kind, x, z);
        return "1.12.2".equals(System.getProperty("pkc.attack.rules")) ? world.play(MovementRules.V1_12_2) : world;
    }

    private FastWorld built(String kind, int x, int z) {
        if (ExactWaterArena.builds(kind)) return ExactWaterArena.build(random, x, z, kind);
        if (kind.equals("water")) return ProofWalks.waterArena(random, x, z);
        if (kind.equals("ladders")) return ProofWalks.ladderArena(random, x, z);
        if (kind.equals("bounce")) return ProofWalks.bounceArena(random, x, z);
        if (kind.equals("webs")) return ExactBlocksArena.webs(random, x, z);
        if (kind.equals("later")) return ExactBlocksArena.later(random, x, z).play(MovementRules.V1_12_2);
        if (kind.equals("posts")) return ProofWalks.postArena(random, x, z);
        if (kind.equals("thin")) return ProofWalks.thinArena(random, x, z);
        if (kind.equals("traps")) return traps(x, z);
        if (kind.equals("gaps")) return gaps(x, z);
        if (kind.equals("roofs")) return roofs(x, z);
        if (kind.equals("plates")) return plates(x, z);
        if (kind.equals("webs")) return ExactBlocksArena.webs(random, x, z);
        if (kind.equals("webtraps")) return webbed(random.nextBoolean() ? traps(x, z) : random.nextBoolean() ? gaps(x, z) : walls(x, z));
        if (kind.equals("walls")) return walls(x, z);
        return ProofWalks.arena(random, x, z);
    }

    private BlockKind odd() {
        int boxes = random.nextInt(4) == 0 ? 2 : 1;
        double[] all = new double[boxes * 6];
        for (int b = 0; b < boxes; b++) {
            double top = TOPS[random.nextInt(TOPS.length)];
            for (int axis = 0; axis < 3; axis += 2) {
                int low = random.nextInt(3) == 0 ? random.nextInt(15) : 0;
                int high = random.nextInt(3) == 0 ? low + 1 + random.nextInt(16 - low) : 16;
                all[b * 6 + axis] = low / 16.0;
                all[b * 6 + axis + 3] = high / 16.0;
            }
            all[b * 6 + 1] = random.nextInt(3) == 0 ? Math.max(0.0, top - 0.0625 * (1 + random.nextInt(8))) : 0.0;
            all[b * 6 + 4] = top;
        }
        int slip = random.nextInt(8);
        return BlockKind.of(slip == 0 ? "minecraft:ice" : slip == 1 ? "minecraft:slime" : "minecraft:stone", 1000 + random.nextInt(1 << 20),
                slip == 0 ? 0.98F : slip == 1 ? 0.8F : 0.6F, all);
    }

    private FastWorld traps(int ox, int oz) {
        int floor = ProofWalks.FLOOR;
        int size = ProofWalks.SIZE;
        FastWorld world = new FastWorld(ox - 2, floor - 4, oz - 2, ox + size + 2, floor + 12, oz + size + 2);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int pick = random.nextInt(20);
                BlockKind kind = pick < 7 ? null : pick < 10 ? ProofWalks.STONE : pick < 11 ? ProofWalks.SLIME : pick < 12 ? ProofWalks.SOUL_SAND
                        : pick < 14 ? ProofWalks.SHAPES[random.nextInt(ProofWalks.SHAPES.length)] : odd();
                if (kind != null) world.set(ox + x, floor - 1 + random.nextInt(5) / 4, oz + z, kind);
                pick = random.nextInt(24);
                if (pick == 0) world.set(ox + x, floor, oz + z, odd());
                if (pick == 1) for (int y = 0; y < 3; y++) world.set(ox + x, floor + y, oz + z, ProofWalks.LADDERS[random.nextInt(4)]);
                if (pick < 5) world.set(ox + x, floor + 1 + random.nextInt(3), oz + z, pick == 2 ? ProofWalks.STONE : odd());
            }
        }
        return world;
    }

    private FastWorld gaps(int ox, int oz) {
        int floor = ProofWalks.FLOOR;
        int size = ProofWalks.SIZE;
        FastWorld world = new FastWorld(ox - 2, floor - 4, oz - 2, ox + size + 2, floor + 12, oz + size + 2);
        int blocks = 5 + random.nextInt(8);
        for (int i = 0; i < blocks; i++) {
            int x = ox + random.nextInt(size);
            int z = oz + random.nextInt(size);
            int y = floor - 1 + random.nextInt(3);
            BlockKind kind = random.nextInt(3) == 0 ? ProofWalks.STONE : random.nextInt(6) == 0 ? ProofWalks.LADDERS[random.nextInt(4)] : odd();
            world.set(x, y, z, kind);
            if (random.nextInt(4) == 0) world.set(x, y + 3, z, odd());
        }
        return world;
    }

    private BlockKind any() {
        return random.nextInt(3) == 0 ? ProofWalks.STONE : random.nextInt(2) == 0 ? ProofWalks.SHAPES[random.nextInt(ProofWalks.SHAPES.length)] : odd();
    }

    private FastWorld webbed(FastWorld world) {
        BlockKind web = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);
        int many = 1 + random.nextInt(4);
        for (int i = 0; i < 60 && many > 0; i++) {
            int x = world.minX() + random.nextInt(world.maxX() - world.minX() + 1);
            int y = world.minY() + 1 + random.nextInt(world.maxY() - world.minY() + 1);
            int z = world.minZ() + random.nextInt(world.maxZ() - world.minZ() + 1);
            boolean near = !world.at(x - 1, y, z).has(BlockKind.AIR) || !world.at(x + 1, y, z).has(BlockKind.AIR) || !world.at(x, y, z - 1).has(BlockKind.AIR)
                    || !world.at(x, y, z + 1).has(BlockKind.AIR) || !world.at(x, y - 1, z).has(BlockKind.AIR);
            if (!near || !world.at(x, y, z).has(BlockKind.AIR)) continue;
            world.set(x, y, z, web);
            many--;
        }
        return world;
    }

    private FastWorld plates(int ox, int oz) {
        int floor = ProofWalks.FLOOR;
        int size = ProofWalks.SIZE;
        int[] sixteenths = {1, 1, 1, 2, 2, 3, 3, 4, 5, 6, 7, 8, 8, 9, 10, 12, 14, 15, 16, 16};
        FastWorld world = new FastWorld(ox - 2, floor - 4, oz - 2, ox + size + 2, floor + 12, oz + size + 2);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int pick = random.nextInt(12);
                if (pick < 6) world.set(ox + x, floor - 1, oz + z, ProofWalks.STONE);
                double top = sixteenths[random.nextInt(sixteenths.length)] / 16.0;
                if (pick >= 3 && pick < 8) world.set(ox + x, floor, oz + z, BlockKind.of("minecraft:plate", 0, 0.6F, new double[] {0.0, 0.0, 0.0, 1.0, top, 1.0}));
                if (pick == 8) world.set(ox + x, floor, oz + z, ProofWalks.STONE);
                double next = sixteenths[random.nextInt(sixteenths.length)] / 16.0;
                if (pick == 8 || pick == 9) world.set(ox + x, floor + 1, oz + z, BlockKind.of("minecraft:plate", 0, 0.6F, new double[] {0.0, 0.0, 0.0, 1.0, next, 1.0}));
            }
        }
        return world;
    }

    private FastWorld roofs(int ox, int oz) {
        int floor = ProofWalks.FLOOR;
        int size = ProofWalks.SIZE;
        FastWorld world = new FastWorld(ox - 2, floor - 4, oz - 2, ox + size + 2, floor + 12, oz + size + 2);
        int slimes = random.nextInt(3) == 0 ? 2 : 12;
        int ladders = random.nextInt(3) == 0 ? 6 : 25;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                if (random.nextInt(5) != 0) world.set(ox + x, floor - 1, oz + z, random.nextInt(slimes) == 0 ? ProofWalks.SLIME : random.nextInt(14) == 0 ? ProofWalks.ICE : ProofWalks.STONE);
                if (random.nextInt(3) == 0) world.set(ox + x, floor, oz + z, any());
                if (random.nextInt(ladders) == 0) for (int y = 0; y < 3; y++) world.set(ox + x, floor + y, oz + z, ProofWalks.LADDERS[random.nextInt(4)]);
                if (random.nextInt(5) < 3) world.set(ox + x, floor + 2 + random.nextInt(4) / 2, oz + z, any());
            }
        }
        return world;
    }

    private FastWorld walls(int ox, int oz) {
        int floor = ProofWalks.FLOOR;
        int size = ProofWalks.SIZE;
        FastWorld world = new FastWorld(ox - 2, floor - 4, oz - 2, ox + size + 2, floor + 12, oz + size + 2);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                if (random.nextInt(3) != 0) world.set(ox + x, floor - 1, oz + z, random.nextInt(3) == 0 ? odd() : ProofWalks.STONE);
                int pick = random.nextInt(10);
                if (pick < 4) world.set(ox + x, floor, oz + z, any());
                if (pick < 2 || pick == 9) world.set(ox + x, floor + 1, oz + z, any());
            }
        }
        return world;
    }

    ExactAttackWitness next() {
        String[] list = kinds.split(",");
        String kind = list[random.nextInt(list.length)];
        boolean pressed = kind.equals("presses");
        if (kind.equals("slips")) return ExactAttackSlip.next(random);
        boolean changing = kind.startsWith("changing");
        String base = changing || pressed ? list[random.nextInt(list.length)].replace("changing", "arena").replace("presses", "gaps") : kind.equals("hands") ? "arena" : kind;
        int[] offset = OFFSETS[random.nextInt(OFFSETS.length)];
        FastWorld world = world(base, offset[0], offset[1]);
        FastWorld[] times = changing ? ProofWalks.changing(world, random, longest + 8) : new FastWorld[] {world};
        ExactAttackWitness w = new ExactAttackWitness();
        ExactAttackHands hands = kind.equals("hands") ? new ExactAttackHands(random, world) : null;
        if (hands != null) times = hands.times(random, longest + 8);
        ExactAttackPress press = pressed ? new ExactAttackPress(random, world) : null;
        if (pressed) times = press.times(longest + 8);
        w.times = times;
        w.label = kind;
        w.keys = new int[0];
        w.yaws = new float[0];
        Movement189 model = Movement189.on(world);
        for (int attempt = 0; attempt < 6; attempt++) {
            FastPlayer from = ProofWalks.randomState(world, model, random);
            if (from == null) return null;
            int lead = random.nextInt(5);
            ProofWalks.Driver driver = new ProofWalks.Driver(random);
            for (int t = 0; t < lead; t++) {
                int keys = driver.keys(world, from);
                from.yaw = driver.yaw();
                model.world(world).tick(from, keys);
            }
            if (from.inWater || from.inWeb || !inside(world, from)) continue;
            w.start = from;
            must = habit(longest);
            ExactAttackWitness made = aim(w, model);
            if (made != null && hands != null) return hands.taken(made);
            if (made != null) return press == null || press.near(made) ? made : null;
        }
        return null;
    }

    private int[] habit(int ticks) {
        int[] out = new int[ticks];
        int pick = random.nextInt(8);
        int key = pick < 3 ? FastMovement.SNEAK : pick == 3 ? FastMovement.JUMP : pick == 4 ? FastMovement.SNEAK | FastMovement.JUMP : 0;
        int from = random.nextInt(ticks);
        int to = random.nextInt(3) == 0 ? ticks : Math.min(ticks, from + 1 + random.nextInt(6));
        for (int t = from; t < to; t++) out[t] = key;
        return out;
    }

    private static boolean inside(FastWorld world, FastPlayer p) {
        return p.posX > world.minX() + 1 && p.posX < world.maxX() && p.posZ > world.minZ() + 1 && p.posZ < world.maxZ() && p.posY > world.minY() + 1 && p.posY < world.maxY() - 2;
    }

    private ExactAttackWitness aim(ExactAttackWitness w, Movement189 model) {
        Map<String, Found> first = new HashMap<String, Found>();
        List<Found> seeds = new ArrayList<Found>();
        FastPlayer p = new FastPlayer();
        for (int run = 0; run < 3000; run++) {
            p.copyFrom(w.start);
            ProofWalks.Driver driver = new ProofWalks.Driver(random);
            int[] keys = new int[longest];
            float[] yaws = new float[longest];
            int t = 0;
            if (!seeds.isEmpty() && random.nextInt(3) != 0) {
                Found seed = seeds.get(random.nextInt(seeds.size()));
                t = seed.keys.length;
                System.arraycopy(seed.keys, 0, keys, 0, t);
                System.arraycopy(seed.yaws, 0, yaws, 0, t);
                p.copyFrom(seed.at);
            }
            for (; t < longest && inside(w.times[0], p); t++) {
                FastWorld now = w.at(t);
                keys[t] = driver.keys(now, p);
                if (p.onGround && random.nextInt(3) == 0) keys[t] |= FastMovement.JUMP;
                keys[t] |= must[t];
                yaws[t] = driver.yaw();
                p.yaw = yaws[t];
                model.world(now).tick(p, keys[t]);
                if (!p.onGround) continue;
                String place = Double.doubleToLongBits(p.posY) + " " + ProofWalks.floor(p.posX) + " " + ProofWalks.floor(p.posZ);
                Found known = first.get(place);
                if (known != null && known.keys.length <= t + 1) continue;
                Found found = new Found();
                found.at = p.copy();
                found.keys = java.util.Arrays.copyOf(keys, t + 1);
                found.yaws = java.util.Arrays.copyOf(yaws, t + 1);
                first.put(place, found);
                if (t + 3 < longest) seeds.add(found);
            }
        }
        List<Found> all = new ArrayList<Found>();
        for (Found f : first.values()) if (f.keys.length >= 3 && w.stands(f.keys.length, f.at)) all.add(f);
        if (all.isEmpty()) return null;
        Found pick = null;
        for (int i = 0; i < 3; i++) {
            Found f = all.get(random.nextInt(all.size()));
            if (pick == null || f.keys.length > pick.keys.length) pick = f;
        }
        return push(w, model, pick);
    }

    private double value(ExactAttackWitness w, Movement189 model, int[] keys, float[] yaws, double top, double dx, double dz, FastPlayer p) {
        p.copyFrom(w.start);
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            model.world(w.at(t)).tick(p, keys[t]);
        }
        return p.onGround && Math.abs(p.posY - top) < 1.0e-6 ? dx * p.posX + dz * p.posZ : Double.NEGATIVE_INFINITY;
    }

    ExactAttackWitness pushed(ExactAttackWitness w) {
        Found found = new Found();
        List<FastPlayer> path = w.path();
        found.at = path.get(path.size() - 1);
        found.keys = w.keys;
        found.yaws = w.yaws;
        must = habit(w.keys.length);
        ExactAttackWitness made = push(w, Movement189.on(w.times[0]), found);
        if (made != null) return made;
        must = new int[w.keys.length];
        return push(w, Movement189.on(w.times[0]), found);
    }

    private ExactAttackWitness push(ExactAttackWitness w, Movement189 model, Found found) {
        double[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        double[] way = ways[random.nextInt(ways.length)];
        double top = found.at.posY;
        int[] keys = found.keys.clone();
        float[] yaws = found.yaws.clone();
        for (int t = 0; t < keys.length; t++) keys[t] |= must[t];
        FastPlayer p = new FastPlayer();
        double best = value(w, model, keys, yaws, top, way[0], way[1], p);
        if (best == Double.NEGATIVE_INFINITY) return null;
        FastPlayer at = p.copy();
        int n = keys.length;
        float ahead = (float) Math.toDegrees(Math.atan2(-way[0], way[1]));
        double[] scales = {60.0, 10.0, 1.0, 0.1, 0.01, 0.001};
        int tries = random.nextInt(4) == 0 ? random.nextInt(2) * 200 : climbs;
        for (int i = 0; i < tries; i++) {
            int[] k = keys.clone();
            float[] y = yaws.clone();
            int changes = 1 + random.nextInt(3) / 2;
            for (int c = 0; c < changes; c++) {
                int t = random.nextInt(n);
                int to = t + 1 + (random.nextInt(3) == 0 ? random.nextInt(n - t) : 0);
                switch (random.nextInt(8)) {
                    case 0:
                    case 1:
                    case 2:
                        float turn = (float) (random.nextGaussian() * scales[random.nextInt(scales.length)]);
                        for (int j = t; j < to; j++) y[j] += turn;
                        break;
                    case 3:
                        float yaw = ahead + (random.nextInt(3) - 1) * 45.0F;
                        for (int j = t; j < to; j++) y[j] = yaw;
                        break;
                    case 4:
                        int press = PUSHES[random.nextInt(PUSHES.length)] | (random.nextInt(3) != 0 ? FastMovement.SPRINT : 0);
                        for (int j = t; j < to; j++) k[j] = press | k[j] & (FastMovement.JUMP | FastMovement.SNEAK);
                        break;
                    case 5:
                        k[t] ^= FastMovement.JUMP;
                        break;
                    case 6:
                        k[t] ^= random.nextBoolean() ? FastMovement.SNEAK : FastMovement.SPRINT;
                        break;
                    default:
                        int from = random.nextInt(n);
                        k[t] = k[from];
                        y[t] = y[from];
                }
            }
            for (int t = 0; t < n; t++) k[t] |= must[t];
            double value = value(w, model, k, y, top, way[0], way[1], p);
            if (value < best) continue;
            best = value;
            keys = k;
            yaws = y;
            at.copyFrom(p);
        }
        ExactAttackWitness made = w.copy();
        made.keys = keys;
        made.yaws = yaws;
        made.y = at.posY;
        double[] rooms = {0.0, 1.0e-9, 1.0e-3, 0.3, 8.0};
        double[] low = {at.posX, at.posZ};
        double[] high = {at.posX, at.posZ};
        for (int axis = 0; axis < 2; axis++) {
            double back = way[axis] == 0.0 ? rooms[random.nextInt(rooms.length)] : 0.0;
            double front = way[axis] == 0.0 ? back : rooms[random.nextInt(rooms.length)];
            if (way[axis] < 0.0) {
                low[axis] -= front;
                high[axis] += back;
            } else {
                low[axis] -= back;
                high[axis] += front;
            }
        }
        made.minX = low[0];
        made.maxX = high[0];
        made.minZ = low[1];
        made.maxZ = high[1];
        made.label = w.label + " ticks " + n + " way " + (int) way[0] + " " + (int) way[1];
        return made.lands() && made.stands(n, at) ? made : null;
    }
}
