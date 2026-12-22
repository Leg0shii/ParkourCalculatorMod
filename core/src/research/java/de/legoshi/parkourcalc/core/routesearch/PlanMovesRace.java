package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class PlanMovesRace {

    private static final String KIND = System.getProperty("pkc.moves.kind");
    private static final int WIDTH = Integer.getInteger("pkc.moves.width", 12000);
    private static final int LONGEST = Integer.getInteger("pkc.moves.ticks", 16);
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.moves.seconds", "2"));
    private static final double AGAIN = Double.parseDouble(System.getProperty("pkc.moves.again", "8"));
    private static final int RUN = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    private static final int LEAP = FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP;
    private static final int WALK_LEAP = FastMovement.W | FastMovement.A | FastMovement.JUMP;
    private static final int HEADINGS = 24;
    private static final double FASTEST = 0.68;

    private static final class State {
        final FastPlayer player;
        final State before;
        final int keys;
        final float yaw;
        double rank;

        State(FastPlayer player, State before, int keys) {
            this.player = player;
            this.before = before;
            this.keys = keys;
            this.yaw = player.yaw;
        }
    }

    private static BlockKind box(String id, int meta, double... boxes) {
        return BlockKind.of("minecraft:" + id, meta, 0.6F, boxes);
    }

    private static final BlockKind STONE = box("stone", 0, 0, 0, 0, 1, 1, 1);
    private static final BlockKind LADDER = box("ladder", 4, 0.875, 0, 0, 1, 1, 1);
    private static final BlockKind[] LOW = {box("stone_slab", 0, 0, 0, 0, 1, 0.5, 1), box("skull", 1, 0.25, 0, 0.25, 0.75, 0.5, 0.75),
            box("carpet", 0, 0, 0, 0, 1, 0.0625, 1), box("snow_layer", 3, 0, 0, 0, 1, 0.375, 1), box("trapdoor", 0, 0, 0, 0, 1, 0.1875, 1),
            box("bed", 0, 0, 0, 0, 1, 0.5625, 1), box("flower_pot", 0, 0.3125, 0, 0.3125, 0.6875, 0.375, 0.6875)};
    private static final BlockKind[] HIGH = {STONE, box("chest", 0, 0.0625, 0, 0.0625, 0.9375, 0.875, 0.9375), box("glass_pane", 0, 0.4375, 0, 0, 0.5625, 1, 1),
            box("fence", 0, 0.375, 0, 0.375, 0.625, 1.5, 0.625), box("trapdoor", 4, 0, 0, 0.8125, 1, 1, 1), box("trapdoor", 7, 0, 0, 0, 0.1875, 1, 1)};

    static BlockCourses.Course course(int seed) {
        if (KIND != null) {
            return PlanMovesWorlds.course(KIND, seed);
        }
        Random random = new Random(seed * 7919L + 11L);
        BlockCourses.Course out = new BlockCourses.Course("dense-" + seed);
        out.put(0, 0, 0, STONE).put(1, 0, 0, STONE);
        if (random.nextInt(3) == 0) {
            out.put(1, 1, 0, LOW[random.nextInt(LOW.length)]);
        }
        boolean ladders = random.nextInt(4) == 0;
        int far = 3 + random.nextInt(4);
        for (int x = 1; x < far; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x == 1 && z == 0) {
                    continue;
                }
                if (random.nextInt(100) < 22) {
                    out.put(x, 0, z, random.nextInt(3) == 0 ? LOW[random.nextInt(LOW.length)] : STONE);
                    if (random.nextInt(3) == 0) {
                        out.put(x, 1, z, random.nextInt(2) == 0 ? LOW[random.nextInt(LOW.length)] : HIGH[random.nextInt(HIGH.length)]);
                    }
                }
                if (random.nextInt(100) < 25) {
                    out.put(x, -1, z, random.nextInt(2) == 0 ? LOW[random.nextInt(LOW.length)] : STONE);
                }
                if (random.nextInt(100) < 25) {
                    out.put(x, -2, z, STONE);
                }
                if (random.nextInt(100) < 8) {
                    out.put(x, 3, z, random.nextInt(3) == 0 ? box("trapdoor", 8, 0, 0.8125, 0, 1, 1, 1) : STONE);
                }
                if (ladders && x > 2 && random.nextInt(100) < 12) {
                    int low = random.nextInt(3) - 1;
                    for (int y = low; y <= low + 1 + random.nextInt(2); y++) {
                        out.put(x, y, z, STONE).put(x - 1, y, z, LADDER);
                    }
                }
            }
        }
        int z = random.nextInt(3) - 1;
        int y = random.nextInt(4) == 0 ? 1 : -random.nextInt(3);
        out.put(far, y, z, STONE);
        BlockKind top = random.nextInt(4) == 0 ? LOW[random.nextInt(LOW.length)] : null;
        if (top != null) {
            out.put(far, y + 1, z, top);
        }
        out.put(far, y + 2, z, BlockCourses.AIR).put(far, y + 3, z, BlockCourses.AIR);
        double floor = out.world.at(1, 1, 0).boxCount > 0 ? 1.0 : 1.0;
        out.from(0.5, floor);
        if (random.nextInt(3) > 0) {
            out.start.motionX = 0.12 * random.nextDouble();
            out.start.motionZ = 0.06 * (random.nextDouble() - 0.5);
            out.start.sprinting = true;
        }
        return out.to(far, y + 1.0 + (top == null ? 0.0 : top.boxes[4]), z);
    }

    private static boolean reached(BlockCourses.Course c, FastPlayer p) {
        return c.goal.reached(new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ), p.onGround, p.sprinting, false, false, Medium.NONE, p.yaw));
    }

    private static State beam(BlockCourses.Course c, int most, long[] work) {
        Movement189 movement = new Movement189(c.world);
        AABB goal = c.goal.region();
        List<State> layer = new ArrayList<State>();
        layer.add(new State(c.start.copy(), null, 0));
        Random random = new Random(5L);
        for (int t = 0; t < most && !layer.isEmpty(); t++) {
            Map<Long, State> next = new HashMap<Long, State>();
            for (State s : layer) {
                boolean ladder = (s.player.medium & Movement189.MEDIUM_LADDER) != 0;
                int[] kinds = s.player.onGround ? new int[]{RUN, LEAP, WALK_LEAP, 0, FastMovement.JUMP} : ladder ? new int[]{RUN, 0, RUN | FastMovement.SNEAK} : new int[]{RUN, 0};
                double turned = random.nextDouble() * 360.0 / HEADINGS;
                for (int keys : kinds) {
                    boolean blind = (keys & FastMovement.W) == 0;
                    for (int h = blind ? HEADINGS - 1 : 0; h < HEADINGS; h++) {
                        FastPlayer p = s.player.copy();
                        p.yaw = (float) (h * 360.0 / HEADINGS + turned - 180.0 + WindowRollout.turn(keys));
                        movement.tick(p, keys);
                        work[0]++;
                        if (reached(c, p)) {
                            return new State(p, s, keys);
                        }
                        double dx = Math.max(0.0, Math.max(goal.min.x - p.posX, p.posX - goal.max.x));
                        double dz = Math.max(0.0, Math.max(goal.min.z - p.posZ, p.posZ - goal.max.z));
                        double left = Math.hypot(dx, dz);
                        double rise = c.target[1] - p.posY;
                        if (p.posY < Math.min(c.target[1], -1.5) - 0.01 || left > (most - t - 1) * FASTEST || rise > 0.42 * (most - t - 1)) {
                            continue;
                        }
                        State made = new State(p, s, keys);
                        made.rank = left - 4.0 * (p.motionX * Math.signum(goal.min.x - p.posX) * (dx > 0.0 ? 1.0 : 0.0) + p.motionZ * Math.signum(goal.min.z - p.posZ) * (dz > 0.0 ? 1.0 : 0.0)) + random.nextDouble();
                        next.merge(cell(p), made, (a, b) -> a.rank <= b.rank ? a : b);
                    }
                }
            }
            layer = thinned(new ArrayList<State>(next.values()));
        }
        return null;
    }

    private static long cell(FastPlayer p) {
        long out = Math.round(p.posX / 0.04);
        out = out * 4099L + Math.round(p.posZ / 0.04);
        out = out * 8209L + Math.round(p.posY * 200.0);
        out = out * 131L + Math.round(p.motionX / 0.03);
        out = out * 131L + Math.round(p.motionZ / 0.03);
        out = out * 257L + Math.round(p.motionY * 40.0);
        return out * 2L + (p.onGround ? 1L : 0L);
    }

    private static List<State> thinned(List<State> all) {
        if (all.size() <= WIDTH) {
            return all;
        }
        Map<Integer, List<State>> bands = new HashMap<Integer, List<State>>();
        for (State s : all) {
            FastPlayer p = s.player;
            int key = (((int) Math.floor(p.posX) * 64 + (int) Math.floor(p.posZ)) * 256 + (int) Math.round(p.posY * 8.0)) * 2 + (p.onGround ? 1 : 0);
            bands.computeIfAbsent(key, k -> new ArrayList<State>()).add(s);
        }
        int each = Math.max(20, WIDTH / bands.size());
        List<State> out = new ArrayList<State>();
        for (List<State> band : bands.values()) {
            band.sort(Comparator.comparingDouble(s -> s.rank));
            out.addAll(band.subList(0, Math.min(band.size(), each)));
        }
        return out;
    }

    static String move(FastWorld world, FastPlayer a, FastPlayer b, int keys) {
        double up = b.posY - a.posY;
        boolean jump = (keys & FastMovement.JUMP) != 0;
        boolean stands = PathOracleMaker.held(world, b);
        if (a.onGround && b.onGround) {
            return Math.abs(up) > 1.0e-6 ? up > 0.0 ? "STEP" : "DOWN" : stands ? "" : "KEPT";
        }
        if (a.onGround) {
            String how = jump ? (keys & FastMovement.SPRINT) != 0 ? "LEAP" : "WALKLEAP" : "OFF";
            return how + (b.collidedVertically && b.motionY < 0.0 ? up > 0.42 ? "+VAULT" : up > 1.0e-6 ? "+BUMP" : "+DUCK" : "");
        }
        if (b.onGround) {
            return up > 1.0e-9 ? "LIFT" : up < -1.0e-9 ? "LAND" : "HELD";
        }
        if ((b.medium & Movement189.MEDIUM_LADDER) != 0) {
            return WindowScene.holds(b) ? "CLIMB" : "RUNG";
        }
        return b.collidedVertically && a.motionY > 0.0 ? "HEAD" : "";
    }

    private static PathOracleMaker.Path path(BlockCourses.Course c, State last) {
        List<State> states = new ArrayList<State>();
        for (State s = last; s.before != null; s = s.before) {
            states.add(0, s);
        }
        PathOracleMaker.Path out = new PathOracleMaker.Path();
        out.world = c.world;
        out.start = c.start.copy();
        out.keys = new int[states.size()];
        out.yaws = new float[states.size()];
        for (int i = 0; i < out.keys.length; i++) {
            out.keys[i] = states.get(i).keys;
            out.yaws[i] = states.get(i).yaw;
        }
        out.states = PathOracleMaker.play(c.world, out.start, out.keys, out.yaws);
        return out;
    }

    private static String moves(PathOracleMaker.Path p) {
        StringBuilder out = new StringBuilder();
        for (int t = 1; t < p.states.length; t++) {
            FastPlayer b = p.states[t];
            String how = move(p.world, p.states[t - 1], b, p.keys[t - 1]);
            String wall = b.collidedHorizontally ? "'" : "";
            out.append(how.isEmpty() && wall.isEmpty() ? "" : " " + t + how + wall);
        }
        return out.toString();
    }

    private static PlanSearch.Result plan(BlockCourses.Course c, int most, double seconds) {
        long began = System.nanoTime();
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxTicks = most;
        config.cancelled = () -> System.nanoTime() - began > seconds * 1.0e9;
        return new PlanSearch(c.world, null, c.start.copy(), c.goal, config).run();
    }

    private static String row(int seed, Map<String, AtomicInteger> tally) {
        BlockCourses.Course c = course(seed);
        PlanSearch.Result r = plan(c, LONGEST, SECONDS);
        int planned = r.found ? r.ticks : LONGEST + 1;
        if (r.found && r.ticks <= r.firstPossibleTick) {
            count(tally, "tight");
            return "";
        }
        long[] work = new long[1];
        State last = beam(c, planned - 1, work);
        if (last == null) {
            count(tally, r.found ? "plan best" : "both nothing");
            return "";
        }
        PathOracleMaker.Path p = path(c, last);
        PlanSearch.Result again = plan(c, p.ticks(), AGAIN);
        if (again.found) {
            count(tally, "only slow");
            return String.format(Locale.ROOT, "SLOW %d plan %s beam %d", seed, r.found ? "" + r.ticks : "-", p.ticks());
        }
        PathOracleCheck.Answer a = new PathOracleCheck(p, true).run();
        count(tally, "MISSED " + a.verdict);
        return String.format(Locale.ROOT, "MISSED %d plan %s beam %d first %d %s | %s | %s |%s", seed, r.found ? "" + r.ticks : "-", p.ticks(), r.firstPossibleTick, a.verdict, a.cause, moves(p), Boolean.getBoolean("pkc.moves.trace") ? trace(c, p, a) : "");
    }

    private static String trace(BlockCourses.Course c, PathOracleMaker.Path p, PathOracleCheck.Answer a) {
        StringBuilder out = new StringBuilder(a.text + "\n goal " + Arrays.toString(c.target));
        for (int x = -1; x < 9; x++) {
            for (int z = -3; z <= 3; z++) {
                for (int y = -3; y <= 4; y++) {
                    BlockKind k = c.world.at(x, y, z);
                    if (k.boxCount > 0) {
                        out.append(String.format(Locale.ROOT, "%n   %d %d %d %s:%d", x, y, z, k.id.replace("minecraft:", ""), k.meta));
                    }
                }
            }
        }
        for (int t = 0; t < p.states.length; t++) {
            FastPlayer s = p.states[t];
            out.append(String.format(Locale.ROOT, "%n   %d %.4f %.4f %.4f v %.4f %.4f %.4f %s%s keys %d yaw %.1f", t, s.posX, s.posY, s.posZ, s.motionX, s.motionY, s.motionZ, s.onGround ? "G" : "a", s.collidedHorizontally ? "H" : "",
                    t < p.keys.length ? p.keys[t] : 0, t < p.keys.length ? p.yaws[t] : 0.0F));
        }
        return out.toString();
    }

    private static void count(Map<String, AtomicInteger> tally, String what) {
        synchronized (tally) {
            tally.computeIfAbsent(what, k -> new AtomicInteger()).incrementAndGet();
        }
    }

    public static void main(String[] args) throws Exception {
        int from = Integer.getInteger("pkc.moves.from", 1);
        long until = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.moves.limit", "150")) * 1.0e9);
        int count = Integer.getInteger("pkc.moves.count", 1000000);
        AtomicInteger next = new AtomicInteger(from);
        Map<String, AtomicInteger> tally = new TreeMap<String, AtomicInteger>();
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 0; i < Integer.getInteger("pkc.moves.threads", 3); i++) {
            Thread t = new Thread(() -> {
                for (int seed = next.getAndIncrement(); seed < from + count && System.nanoTime() < until; seed = next.getAndIncrement()) {
                    String row;
                    try {
                        row = row(seed, tally);
                    } catch (RuntimeException e) {
                        count(tally, "THREW");
                        Throwable why = e.getCause() == null ? e : e.getCause();
                        row = "THREW " + seed + " " + why + " " + Arrays.asList(why.getStackTrace()).subList(0, Math.min(9, why.getStackTrace().length));
                    }
                    if (!row.isEmpty()) {
                        System.out.println(row);
                    }
                }
            });
            t.start();
            crew.add(t);
        }
        for (Thread t : crew) {
            t.join();
        }
        System.out.println("seeds " + from + " to " + (next.get() - 1) + " " + tally);
    }
}
