package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public final class PathOracleMaker {

    public static final class Path {
        public FastWorld world;
        public String name;
        public FastPlayer start;
        public int[] keys;
        public float[] yaws;
        public FastPlayer[] states;

        int ticks() {
            return keys.length;
        }
    }

    private static final int MOST_TICKS = 30;
    private static final int LEAST_TICKS = 5;
    private static final double REACH = 5.5;
    private static final double INSIDE = 1.0e-7;

    private final FastWorld world;
    private final Movement189 movement;
    private final List<List<double[]>> byKind = new ArrayList<List<double[]>>();
    private final List<double[]> spots = new ArrayList<double[]>();
    private final Map<Long, List<double[]>> near = new TreeMap<Long, List<double[]>>();

    public PathOracleMaker(FastWorld world) {
        this.world = world;
        this.movement = new Movement189(world);
        Map<String, List<double[]>> kinds = new TreeMap<String, List<double[]>>();
        for (int x = world.minX() + 2; x <= world.maxX() - 2; x++) {
            for (int z = world.minZ() + 2; z <= world.maxZ() - 2; z++) {
                for (int y = world.minY(); y <= world.maxY() - 2; y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] rect = WindowScene.grown(kind.boxes, q * 6, x, z);
                        double top = y + kind.boxes[q * 6 + 4];
                        if (!stands((rect[0] + rect[1]) / 2.0, top, (rect[2] + rect[3]) / 2.0) && !stands(rect[0] + 0.05, top, rect[2] + 0.05) && !stands(rect[1] - 0.05, top, rect[3] - 0.05)) {
                            continue;
                        }
                        double[] spot = {rect[0], rect[1], rect[2], rect[3], top};
                        kinds.computeIfAbsent(kind.id, k -> new ArrayList<double[]>()).add(spot);
                        spots.add(spot);
                        near.computeIfAbsent(cell(x, z), k -> new ArrayList<double[]>()).add(spot);
                    }
                }
            }
        }
        byKind.addAll(kinds.values());
    }

    int spots() {
        return spots.size();
    }

    private static long cell(int x, int z) {
        return (long) (x >> 2) << 32 | (z >> 2) & 0xffffffffL;
    }

    static boolean free(FastWorld world, FastPlayer p) {
        for (int x = WindowScene.floor(p.minX); x <= WindowScene.floor(p.maxX); x++) {
            for (int z = WindowScene.floor(p.minZ); z <= WindowScene.floor(p.maxZ); z++) {
                for (int y = WindowScene.floor(p.minY) - 1; y <= WindowScene.floor(p.maxY); y++) {
                    BlockKind k = world.at(x, y, z);
                    for (int q = 0; q < k.boxCount * 6; q += 6) {
                        if (p.maxX > x + k.boxes[q] + INSIDE && p.minX < x + k.boxes[q + 3] - INSIDE && p.maxY > y + k.boxes[q + 1] + INSIDE && p.minY < y + k.boxes[q + 4] - INSIDE
                                && p.maxZ > z + k.boxes[q + 2] + INSIDE && p.minZ < z + k.boxes[q + 5] - INSIDE) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    static boolean held(FastWorld world, FastPlayer p) {
        for (int x = WindowScene.floor(p.minX); x <= WindowScene.floor(p.maxX); x++) {
            for (int z = WindowScene.floor(p.minZ); z <= WindowScene.floor(p.maxZ); z++) {
                for (int y = WindowScene.floor(p.minY) - 2; y <= WindowScene.floor(p.minY); y++) {
                    BlockKind k = world.at(x, y, z);
                    for (int q = 0; q < k.boxCount * 6; q += 6) {
                        if (Math.abs(y + k.boxes[q + 4] - p.minY) < INSIDE && p.maxX > x + k.boxes[q] && p.minX < x + k.boxes[q + 3] && p.maxZ > z + k.boxes[q + 2] && p.minZ < z + k.boxes[q + 5]) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean stands(double x, double y, double z) {
        FastPlayer p = new FastPlayer();
        movement.world(world);
        movement.reset(p, x, y, z, 0.0, -0.0784, 0.0, 0.0F);
        if (!free(world, p)) {
            return false;
        }
        p.onGround = true;
        movement.tick(p, 0);
        return p.onGround && p.posX == x && p.posZ == z && Math.abs(p.posY - y) < 1.0e-9;
    }

    private double[] spot(Random random) {
        List<double[]> from = random.nextInt(3) == 0 ? spots : byKind.get(random.nextInt(byKind.size()));
        return from.get(random.nextInt(from.size()));
    }

    private double[] target(FastPlayer p, Random random) {
        double[] best = null;
        int seen = 0;
        int x = WindowScene.floor(p.posX);
        int z = WindowScene.floor(p.posZ);
        for (int cx = (x >> 2) - 2; cx <= (x >> 2) + 2; cx++) {
            for (int cz = (z >> 2) - 2; cz <= (z >> 2) + 2; cz++) {
                List<double[]> here = near.get((long) cx << 32 | cz & 0xffffffffL);
                if (here == null) {
                    continue;
                }
                for (double[] s : here) {
                    double d = WindowScene.distance(s, p.posX, p.posZ);
                    double dy = s[4] - p.posY;
                    if (d > 0.3 && d < REACH && dy < 3.2 && dy > -6.0 && random.nextInt(++seen) == 0) {
                        best = s;
                    }
                }
            }
        }
        if (best == null) {
            return new double[]{p.posX + random.nextGaussian() * 3.0, p.posZ + random.nextGaussian() * 3.0};
        }
        return new double[]{best[0] + (best[1] - best[0]) * random.nextDouble(), best[2] + (best[3] - best[2]) * random.nextDouble()};
    }

    private static final class Habit {
        double[] aim;
        boolean strafes;
        double noise;
        double sneaks;
        double jumps;
        double heading;
    }

    private Habit habit(FastPlayer p, Random random) {
        Habit out = new Habit();
        out.aim = target(p, random);
        out.strafes = random.nextInt(3) > 0;
        out.noise = random.nextInt(3) == 0 ? 25.0 : 4.0;
        out.sneaks = random.nextInt(6) == 0 ? 0.3 : 0.0;
        out.jumps = random.nextInt(4) == 0 ? 0.5 : 0.07;
        out.heading = p.yaw;
        return out;
    }

    private int act(FastPlayer p, Habit habit, Random random) {
        double dx = habit.aim[0] - p.posX;
        double dz = habit.aim[1] - p.posZ;
        double wish = Math.toDegrees(Math.atan2(-dx, dz));
        double off = wish - habit.heading;
        off -= 360.0 * Math.round(off / 360.0);
        habit.heading += Math.max(-60.0, Math.min(60.0, off)) + random.nextGaussian() * habit.noise;
        int keys = FastMovement.W | FastMovement.SPRINT;
        boolean ladder = (p.medium & Movement189.MEDIUM_LADDER) != 0;
        if (p.onGround && p.jumpTicks == 0) {
            FastPlayer next = p.copy();
            next.yaw = (float) habit.heading;
            movement.tick(next, keys);
            boolean edge = !next.onGround || next.collidedHorizontally;
            if (random.nextDouble() < (edge ? 0.85 : habit.jumps)) {
                keys |= FastMovement.JUMP;
            }
        }
        if (random.nextDouble() < (ladder ? 0.15 : habit.sneaks * 0.3)) {
            keys |= FastMovement.SNEAK;
        }
        if (habit.strafes && (keys & FastMovement.JUMP) == 0) {
            keys |= FastMovement.A;
        }
        p.yaw = (float) (habit.heading + WindowRollout.turn(keys));
        return keys;
    }

    public Path make(Random random) {
        double[] s = spot(random);
        FastPlayer p = new FastPlayer();
        movement.world(world);
        double x = s[0] + (s[1] - s[0]) * random.nextDouble();
        double z = s[2] + (s[3] - s[2]) * random.nextDouble();
        if (!stands(x, s[4], z)) {
            return null;
        }
        movement.reset(p, x, s[4], z, 0.0, -0.0784, 0.0, (float) (random.nextDouble() * 360.0 - 180.0));
        p.onGround = true;
        Habit habit = habit(p, random);
        int warm = random.nextInt(4) == 0 ? 1 : random.nextInt(14) + 1;
        for (int t = 0; t < warm; t++) {
            int keys = act(p, habit, random);
            movement.tick(p, keys);
        }
        if (!p.onGround && !WindowScene.holds(p) && random.nextInt(5) > 0) {
            return null;
        }
        return run(p, random.nextInt(3) == 0 ? habit : null, new int[0], new float[0], 0.0, random);
    }

    Path from(FastPlayer start, Random random) {
        movement.world(world);
        return run(start.copy(), null, new int[0], new float[0], 0.0, random);
    }

    Path along(FastPlayer start, int[] first, float[] headings, double noise, Random random) {
        movement.world(world);
        return run(start.copy(), null, first, headings, noise, random);
    }

    private Path run(FastPlayer p, Habit given, int[] first, float[] headings, double noise, Random random) {
        Path out = new Path();
        out.world = world;
        out.start = p.copy();
        int[] keys = new int[MOST_TICKS];
        float[] yaws = new float[MOST_TICKS];
        FastPlayer[] states = new FastPlayer[MOST_TICKS + 1];
        states[0] = p.copy();
        int length = 0;
        Habit habit = given == null ? habit(p, random) : given;
        double off = 0.0;
        boolean flew = !p.onGround;
        for (int t = 0; t < MOST_TICKS; t++) {
            if (t < first.length) {
                off = 0.8 * off + random.nextGaussian() * noise;
                keys[t] = first[t];
                p.yaw = (float) (headings[t] + off);
                habit.heading = p.yaw - WindowRollout.turn(keys[t]);
            } else {
                keys[t] = act(p, habit, random);
            }
            yaws[t] = p.yaw;
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
            if (p.posY < world.minY() + 1 || p.inWeb || (p.medium & (Movement189.MEDIUM_LAVA | Movement189.MEDIUM_WEB)) != 0) {
                break;
            }
            flew |= !p.onGround || Math.abs(p.posY - states[t].posY) > 1.0e-6;
            if (p.onGround && flew && t + 1 >= LEAST_TICKS && Math.abs(p.posY - Math.rint(p.posY * 16.0) / 16.0) < 1.0e-9 && held(world, p)) {
                length = t + 1;
                if (random.nextInt(5) < 2) {
                    break;
                }
                flew = false;
                habit = random.nextBoolean() ? habit : habit(p, random);
            }
        }
        if (length == 0 || Math.hypot(states[length].posX - states[0].posX, states[length].posZ - states[0].posZ) < 0.5 && Math.abs(states[length].posY - states[0].posY) < 0.01) {
            return null;
        }
        out.keys = Arrays.copyOf(keys, length);
        out.yaws = Arrays.copyOf(yaws, length);
        out.states = Arrays.copyOf(states, length + 1);
        return out;
    }

    public static FastPlayer[] play(FastWorld world, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        return states;
    }
}
