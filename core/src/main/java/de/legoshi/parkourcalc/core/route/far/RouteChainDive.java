package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class RouteChainDive {

    private static final double INSIDE = 1.0e-6;
    private static final double DEEP = 0.002;
    private static final double RIM = 1.0e-5;
    private static final double HALF = 0.5;
    private static final double BOOST = 0.2;
    private static final double PUSH = 0.1274;
    private static final double DIAGONAL = 0.13;
    private static final double GRIP = 0.546;
    private static final double GRID = 24.0;
    private static final double HEIGHTS = 100.0;
    private static final double SPEED_GRID = 60.0;
    private static final double PLACES = 8.0;
    private static final double PACES = 10.0;
    private static final double WORST = 2.5;
    private static final double RUNNING = 6.0;
    private static final double BODY = 0.25;
    private static final double WET_BESIDE = 0.299;
    private static final double WET_UNDER = 1.399;
    private static final double WET_OVER = 0.599;
    private static final double BESIDE = 0.6;
    private static final double UNDER = 1.35;
    private static final double OVER = 0.55;
    private static final int SIDE = 1;
    private static final int CELLS = 4;
    private static final double NEXT = 2.5;
    private static final int KEPT = 160;
    private static final int RUNNERS = 300;
    private static final int SPREAD = 2500;
    private static final double COARSE = 10.0;
    private static final double COARSER = 40.0;
    private static final double FINER = 3.0;
    private static final int TURNS = 16;
    private static final int STEPS = 72;
    private static final int RUNS = 12;
    private static final int MOST_TICKS = 44;
    private static final int MORE = 5;
    private static final int MOST_ENDS = 24;
    private static final int GROUND = -1;
    private static final int TRIES = 6;
    private static final double[] MARGINS = {5.0e-5, 2.0e-4, 1.0e-3, 5.0e-3};
    private static final int STEEPS = 15;
    private static final int STOOD = 2;
    private static final double SHORT = 0.01;
    private static final double NEAR = 0.3;
    private static final int BOTH = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    private static final int FORWARD = FastMovement.W | FastMovement.SPRINT;
    private static final int PARTS = 6;
    private static final Comparator<Node> BY_MISS = (a, b) -> a.miss != b.miss ? Double.compare(a.miss, b.miss) : Integer.compare(a.mix, b.mix);
    private static final double[] FAN = {0.0, -2.0, 2.0, -5.0, 5.0, -12.0, 12.0, -25.0, 25.0, -45.0, 45.0};

    private final FastWorld[] worlds;
    private final FastPlayer from;
    private final int x;
    private final int y;
    private final int top;
    private final int z;
    private final List<int[]> water = new ArrayList<int[]>();
    private final List<Node> spare = new ArrayList<Node>();
    private final Layer spread = new Layer(4);
    private Fall[] falls = new Fall[64];
    private int fallen;
    private long work;

    RouteChainDive(FastWorld[] worlds, FastPlayer from, int x, int y, int z) {
        this.worlds = worlds;
        this.from = from;
        this.x = x;
        this.z = z;
        FastWorld world = worlds[0];
        int low = y;
        int high = y;
        while (y - low < CELLS && world.at(x, low - 1, z).has(BlockKind.LADDER)) {
            low--;
        }
        while (high - y < CELLS && world.at(x, high + 1, z).has(BlockKind.LADDER)) {
            high++;
        }
        this.y = low;
        this.top = high;
        for (int wx = (int) Math.floor(Math.min(from.posX, x)) - SIDE; wx <= Math.max(from.posX, x) + SIDE; wx++) {
            for (int wz = (int) Math.floor(Math.min(from.posZ, z)) - SIDE; wz <= Math.max(from.posZ, z) + SIDE; wz++) {
                for (int wy = low + 1; wy + 1.0 < from.posY + OVER; wy++) {
                    if (beside(wx, wz) < NEXT && world.at(wx, wy, wz).has(BlockKind.WATER)) {
                        water.add(new int[]{wx, wy, wz});
                    }
                }
            }
        }
    }

    boolean possible() {
        return !water.isEmpty();
    }

    int lowest() {
        return y;
    }

    private double beside(int wx, int wz) {
        double dx = x + HALF - from.posX;
        double dz = z + HALF - from.posZ;
        double px = wx + HALF - from.posX;
        double pz = wz + HALF - from.posZ;
        double part = Math.max(0.0, Math.min(1.0, (px * dx + pz * dz) / Math.max(INSIDE, dx * dx + dz * dz)));
        return Far.of(px - part * dx, pz - part * dz);
    }

    long work() {
        return work;
    }

    int search(BooleanSupplier stopped, RouteChainGrab.Caught caught) {
        Movement189 movement = Movement189.on(worlds[0]);
        List<Node> layer = new ArrayList<Node>();
        Node start = new Node();
        start.player.copyFrom(from);
        start.jumped = from.onGround ? GROUND : 0;
        layer.add(start);
        Set<List<Long>> told = new HashSet<List<Long>>();
        Layer next = new Layer(PARTS);
        int first = MOST_TICKS;
        for (int tick = 0; tick < Math.min(MOST_TICKS, first + MORE) && !layer.isEmpty() && !stopped.getAsBoolean(); tick++) {
            movement.world(worlds[Math.min(tick, worlds.length - 1)]);
            next.clear();
            for (Node node : layer) {
                boolean jumps = node.player.onGround && node.player.jumpTicks <= 1;
                double ahead = node.aimX == 0.0 && node.aimZ == 0.0 ? Angles.deg(StrictMath.atan2(node.player.posX - x - HALF, z + HALF - node.player.posZ)) : Angles.deg(StrictMath.atan2(-node.aimX, node.aimZ));
                for (double turn : FAN) {
                    step(movement, node, BOTH, ahead + turn + 45.0, tick, next);
                    if (node.player.inWater) {
                        step(movement, node, BOTH | FastMovement.JUMP, ahead + turn + 45.0, tick, next);
                    }
                    if (jumps) {
                        step(movement, node, FORWARD | FastMovement.JUMP, ahead + turn, tick, next);
                        step(movement, node, BOTH | FastMovement.JUMP, ahead + turn, tick, next);
                    }
                }
                for (int i = 0; i < TURNS && node.bathed; i++) {
                    step(movement, node, BOTH, (i + 0.5 * (tick & 1)) * 360.0 / TURNS, tick, next);
                }
                for (int i = 0; i < STEPS && node.jumped == GROUND; i++) {
                    step(movement, node, BOTH, (i + 0.5 * (tick & 1)) * 360.0 / STEPS, tick, next);
                }
                step(movement, node, 0, node.player.yaw, tick, next);
            }
            for (Node node : next.nodes) {
                if (tick > 0 && holds(worlds[Math.min(tick, worlds.length - 1)], node.player)) {
                    first = Math.min(first, tick);
                    FastPlayer p = node.player;
                    if (told.size() < MOST_ENDS && told.add(place(p))) {
                        offer(node, tick + 1, caught);
                    }
                }
            }
            first = Math.min(first, solves(next.nodes, tick + 1, told, caught));
            layer = keep(next.nodes);
        }
        return first < MOST_TICKS ? first : -1;
    }

    private void step(Movement189 movement, Node node, int keys, double yaw, int tick, Layer next) {
        Node child = spare.isEmpty() ? new Node() : spare.remove(spare.size() - 1);
        FastPlayer p = child.player;
        p.copyFrom(node.player);
        p.yaw = (float) yaw;
        movement.tick(p, keys);
        work++;
        Node left = follows(node, child, tick) ? next.add(child.made(node, keys)) : child;
        if (left != null) {
            spare.add(left);
        }
    }

    private boolean follows(Node node, Node child, int tick) {
        FastPlayer p = child.player;
        boolean leaves = node.jumped == GROUND && node.player.onGround && !p.onGround;
        if (node.jumped == GROUND && !leaves && tick >= RUNS || node.jumped != GROUND && p.onGround) {
            return false;
        }
        child.jumped = leaves ? tick + 1 : node.jumped;
        child.bathed = node.bathed || p.inWater;
        child.soaks = false;
        child.aimX = 0.0;
        child.aimZ = 0.0;
        miss(child);
        return child.miss <= (child.jumped == GROUND ? RUNNING : WORST) && (child.jumped == GROUND || child.soaks || child.bathed);
    }

    private List<Node> keep(List<Node> all) {
        List<Node> sorted = new ArrayList<Node>(all);
        sorted.sort(BY_MISS);
        int[] kept = new int[4 * (MOST_TICKS + 2)];
        List<Node> out = new ArrayList<Node>();
        spread.clear();
        for (Node node : sorted) {
            boolean runs = node.jumped == GROUND;
            if (runs && spread.size() < SPREAD && spread.fresh(node.player) || kept[4 * (node.jumped + 1) + (node.bathed ? 2 : 0) + (node.soaks ? 1 : 0)]++ < (runs ? RUNNERS : KEPT)) {
                out.add(node);
            } else {
                spare.add(node);
            }
        }
        return out;
    }

    private void miss(Node node) {
        node.miss = Double.POSITIVE_INFINITY;
        FastPlayer p = node.player;
        boolean runs = node.jumped == GROUND;
        double vy = runs ? MovementRules.JUMP_SPEED : p.motionY;
        double speed = runs ? BOOST + PUSH - MovementRules.SPRINT_AIR_PUSH : 0.0;
        if (!node.bathed) {
            falls(p, vy, speed, runs);
            for (int[] at : water) {
                soaks(node, at, runs);
            }
            return;
        }
        int[] in = null;
        for (int[] at : water) {
            in = p.inWater && wets(at, p.posX, p.posY, p.posZ, 0.0) ? at : in;
        }
        roll(node, in, false, runs, p.posX, p.posY, p.posZ, p.motionX, vy, p.motionZ, speed, 0.0, 0.0, 0.0);
        if (in != null) {
            roll(node, in, true, runs, p.posX, p.posY, p.posZ, p.motionX, vy, p.motionZ, speed, 0.0, 0.0, 0.0);
        }
    }

    private void falls(FastPlayer p, double upwards, double begins, boolean runs) {
        double px = p.posX;
        double py = p.posY;
        double pz = p.posZ;
        double vx = p.motionX;
        double vy = upwards;
        double vz = p.motionZ;
        double speed = begins;
        double reach = 0.0;
        fallen = 0;
        while (vy > 0.0 || py >= y) {
            if (fallen == falls.length) {
                falls = Arrays.copyOf(falls, 2 * fallen);
            }
            if (falls[fallen] == null) {
                falls[fallen] = new Fall();
            }
            falls[fallen++].at(px, py, pz, vx, vy, vz, speed, reach);
            speed += MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            px += vx;
            py += vy;
            pz += vz;
            double drag = runs && fallen == 1 ? GRIP : MovementRules.AIR_DRAG;
            speed *= drag;
            vx *= drag;
            vz *= drag;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
    }

    private void soaks(Node node, int[] pool, boolean runs) {
        int i = 0;
        while (i < fallen && !wets(pool, falls[i].x, falls[i].y, falls[i].z, falls[i].reach)) {
            i++;
        }
        if (i == fallen) {
            return;
        }
        Fall f = falls[i];
        node.soaks = true;
        double gx = Math.max(x + DEEP, Math.min(x + 1.0 - DEEP, f.x));
        double gz = Math.max(z + DEEP, Math.min(z + 1.0 - DEEP, f.z));
        double tx = Math.max(pool[0] - BODY, Math.min(pool[0] + 1.0 + BODY, gx)) - f.x;
        double tz = Math.max(pool[2] - BODY, Math.min(pool[2] + 1.0 + BODY, gz)) - f.z;
        double far = Math.sqrt(tx * tx + tz * tz);
        double part = far > f.reach ? f.reach / far : 1.0;
        roll(node, pool, false, runs && i == 0, f.x + tx * part, f.y, f.z + tz * part, f.vx, f.vy, f.vz, f.speed, 0.0, tx, tz);
        roll(node, pool, true, runs && i == 0, f.x + tx * part, f.y, f.z + tz * part, f.vx, f.vy, f.vz, f.speed, 0.0, tx, tz);
    }

    private static boolean wets(int[] at, double px, double py, double pz, double reach) {
        return py > at[1] - UNDER && py < at[1] + OVER && Far.of(Math.max(0.0, Math.max(at[0] - BODY - px, px - at[0] - 1.0 - BODY)), Math.max(0.0, Math.max(at[2] - BODY - pz, pz - at[2] - 1.0 - BODY))) <= reach;
    }

    private void roll(Node node, int[] pool, boolean leaves, boolean runs, double px, double py, double pz, double vx, double vy, double vz, double speed, double reach, double mx, double mz) {
        boolean stands = runs;
        boolean wet = pool != null;
        boolean straight = mx == 0.0 && mz == 0.0;
        while (vy > 0.0 || py >= y) {
            if (py >= y && py < top + 1.0) {
                double dx = Math.max(x + DEEP, Math.min(x + 1.0 - DEEP, px)) - px;
                double dz = Math.max(z + DEEP, Math.min(z + 1.0 - DEEP, pz)) - pz;
                double miss = Math.sqrt(dx * dx + dz * dz) - reach;
                if (miss < node.miss) {
                    node.miss = miss;
                    node.aimX = straight ? dx : mx;
                    node.aimZ = straight ? dz : mz;
                }
            }
            speed += MovementRules.SPRINT_AIR_PUSH;
            reach += speed;
            px += vx;
            py += vy;
            pz += vz;
            wet = wet && py > pool[1] - UNDER && (!leaves || Math.min(Math.min(px - pool[0], pool[0] + 1.0 - px), Math.min(pz - pool[2], pool[2] + 1.0 - pz)) + BODY > reach);
            double drag = stands ? GRIP : wet ? MovementRules.WATER_DRAG : MovementRules.AIR_DRAG;
            stands = false;
            speed *= drag;
            vx *= drag;
            vz *= drag;
            vy = wet ? vy * MovementRules.WATER_FALL_DRAG - MovementRules.WATER_GRAVITY : (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
    }

    private boolean holds(FastWorld world, FastPlayer p) {
        return p.posX > x + INSIDE && p.posX < x + 1.0 - INSIDE && p.posZ > z + INSIDE && p.posZ < z + 1.0 - INSIDE && !p.onGround && Math.floor(p.posY) >= y && Math.floor(p.posY) <= top
                && world.at(x, (int) Math.floor(p.posY), z).has(BlockKind.LADDER);
    }

    private int solves(List<Node> all, int ticks, Set<List<Long>> told, RouteChainGrab.Caught caught) {
        Map<Integer, Node> best = new HashMap<Integer, Node>();
        for (Node node : all) {
            if (node.bathed && Math.floor(node.player.posY) >= y && Math.floor(node.player.posY) <= top && !holds(worlds[Math.min(ticks - 1, worlds.length - 1)], node.player) && beside(node.player) < NEAR) {
                best.merge(node.jumped, node, (a, b) -> beside(a.player) <= beside(b.player) ? a : b);
            }
        }
        List<Node> tries = new ArrayList<Node>(best.values());
        tries.sort((a, b) -> Double.compare(beside(a.player), beside(b.player)));
        for (Node node : tries.subList(0, Math.min(TRIES, tries.size()))) {
            int[] keys = new int[ticks];
            float[] yaws = new float[ticks];
            Node at = node;
            for (int i = ticks - 1; i >= 0; i--) {
                keys[i] = at.keys;
                yaws[i] = at.yaw;
                at = at.before;
            }
            double left = beside(node.player);
            for (int round = 0; round < MARGINS.length && left > 0.0; round++) {
                float[] solved = solved(keys, yaws, ticks, node.jumped, MARGINS[round]);
                double now = solved == null ? WORST : beside(play(keys, solved, ticks));
                if (solved == null) {
                    break;
                }
                if (now < left) {
                    left = now;
                    yaws = solved;
                }
            }
            FastPlayer p = play(keys, yaws, ticks);
            if (holds(worlds[Math.min(ticks - 1, worlds.length - 1)], p) && told.size() < MOST_ENDS && told.add(place(p))) {
                tell(keys, yaws, ticks, caught);
                return ticks - 1;
            }
        }
        return MOST_TICKS;
    }

    private float[] solved(int[] keys, float[] yaws, int ticks, int jumped, double margin) {
        FastPlayer p = from.copy();
        Movement189 again = Movement189.on(worlds[0]);
        double[] push = new double[ticks];
        double[] drag = new double[ticks];
        List<double[]> places = new ArrayList<double[]>();
        FastPlayer stood = null;
        FastPlayer begin = from.copy();
        int free = 0;
        int since = ticks;
        for (int i = 0; i < ticks; i++) {
            if (p.collidedHorizontally && i < jumped) {
                begin = p.copy();
                free = i;
            }
            double px = p.posX;
            double pz = p.posZ;
            double vx = p.motionX;
            double vz = p.motionZ;
            boolean stands = p.onGround;
            FastPlayer held = p.copy();
            places.add(new double[]{px, p.posY, pz});
            p.yaw = yaws[i];
            again.world(worlds[Math.min(i, worlds.length - 1)]);
            again.tick(p, keys[i]);
            if (p.onGround && i + 1 < jumped) {
                stood = held;
                stood.posY = p.posY;
                since = Math.min(since, i + 1);
            }
            boolean alongX = Math.abs(p.motionX) > Math.abs(p.motionZ);
            boolean clean = !p.collidedHorizontally && (keys[i] & FastMovement.SPRINT) != 0;
            push[i] = i == jumped - 1 || i >= jumped && clean ? Far.of(p.posX - px - vx, p.posZ - pz - vz) : stands ? DIAGONAL : MovementRules.SPRINT_AIR_PUSH;
            drag[i] = alongX ? p.motionX / (p.posX - px) : p.motionZ == 0.0 ? MovementRules.AIR_DRAG : p.motionZ / (p.posZ - pz);
        }
        Arrays.fill(push, 0, free, 0.0);
        double[] last = gains(drag, ticks, ticks);
        double sideX = Math.signum(x + HALF - begin.posX);
        double sideZ = Math.signum(z + HALF - begin.posZ);
        double overX = sideX * (begin.posX + begin.motionX * last[free] - (sideX > 0.0 ? x + RIM : x + 1.0 - RIM));
        double overZ = sideZ * (begin.posZ + begin.motionZ * last[free] - (sideZ > 0.0 ? z + RIM : z + 1.0 - RIM));
        List<Bar> bars = new ArrayList<Bar>();
        if (stood != null) {
            double frontX = rim(stood, sideX, 0.0);
            double frontZ = rim(stood, 0.0, sideZ);
            double backX = back(stood, -sideX, 0.0);
            double backZ = back(stood, 0.0, -sideZ);
            for (int i = free + 1; i <= jumped - STOOD; i++) {
                if (i >= since - 1) {
                    bars.add(new Bar(begin, free, i, sideX, 0.0, frontX, margin, drag));
                    bars.add(new Bar(begin, free, i, 0.0, sideZ, frontZ, margin, drag));
                }
                bars.add(new Bar(begin, free, i, -sideX, 0.0, backX, margin, drag));
                bars.add(new Bar(begin, free, i, 0.0, -sideZ, backZ, margin, drag));
            }
        }
        for (int i = Math.max(free + 1, jumped); i < ticks; i++) {
            pools(bars, begin, free, places, i, margin, drag);
        }
        int size = bars.size() + 1;
        double[] by = new double[size];
        Arrays.fill(by, 0.1);
        by[0] = HALF;
        double[] toX = new double[ticks];
        double[] toZ = new double[ticks];
        double[] slope = new double[size];
        double[][] bend = new double[size][size + 1];
        for (double soft = 0.1; soft > 1.0e-7; soft *= 0.2) {
            for (int step = 0; step < STEEPS; step++) {
                double value = room(by, soft, push, last, sideX, sideZ, overX, overZ, bars, toX, toZ);
                slopes(by, soft, push, last, sideX, sideZ, overX, overZ, bars, toX, toZ, slope, bend);
                double[] move = solve(bend, slope);
                double part = 1.0;
                double fall = 0.0;
                for (int k = 0; k < size; k++) {
                    fall += move[k] * slope[k];
                    part = move[k] < 0.0 ? Math.min(part, -0.95 * by[k] / move[k]) : k == 0 && move[k] > 0.0 ? Math.min(part, 0.95 * (1.0 - by[k]) / move[k]) : part;
                }
                double[] tried = by.clone();
                boolean gains = false;
                for (int cut = 0; cut < 30 && !gains; cut++) {
                    for (int k = 0; k < size; k++) {
                        tried[k] = by[k] + part * move[k];
                    }
                    gains = room(tried, soft, push, last, sideX, sideZ, overX, overZ, bars, toX, toZ) <= value + 1.0e-4 * part * fall;
                    part /= 2.0;
                }
                if (!gains) {
                    break;
                }
                by = tried;
                if (-fall < soft * 1.0e-2) {
                    break;
                }
            }
            if (room(by, 0.0, push, last, sideX, sideZ, overX, overZ, bars, toX, toZ) < -SHORT) {
                return null;
            }
        }
        double room = room(by, 0.0, push, last, sideX, sideZ, overX, overZ, bars, toX, toZ);
        if (room < -SHORT) {
            return null;
        }
        float[] out = yaws.clone();
        for (int i = free; i < ticks; i++) {
            double length = Far.of(toX[i], toZ[i]);
            if (keys[i] != 0 && length > 1.0e-9) {
                out[i] = (float) (Angles.deg(StrictMath.atan2(-toX[i], toZ[i])) + ((keys[i] & FastMovement.A) != 0 ? 45.0 : 0.0));
            }
        }
        return out;
    }

    private void pools(List<Bar> bars, FastPlayer begin, int free, List<double[]> places, int i, double margin, double[] drag) {
        double[] at = places.get(i);
        int[] in = pool(at);
        if (in != null) {
            if (pool(places.get(i - 1)) != in || i + 1 == places.size() || pool(places.get(i + 1)) != in) {
                bars.add(new Bar(begin, free, i, 1.0, 0.0, in[0] + 1.0 + WET_BESIDE, margin, drag));
                bars.add(new Bar(begin, free, i, -1.0, 0.0, in[0] - WET_BESIDE, margin, drag));
                bars.add(new Bar(begin, free, i, 0.0, 1.0, in[2] + 1.0 + WET_BESIDE, margin, drag));
                bars.add(new Bar(begin, free, i, 0.0, -1.0, in[2] - WET_BESIDE, margin, drag));
            }
            return;
        }
        for (int[] cell : water) {
            if (at[1] > cell[1] - WET_UNDER && at[1] < cell[1] + WET_OVER) {
                double[] off = {cell[0] - WET_BESIDE - at[0], at[0] - cell[0] - 1.0 - WET_BESIDE, cell[2] - WET_BESIDE - at[2], at[2] - cell[2] - 1.0 - WET_BESIDE};
                int side = 0;
                for (int k = 1; k < off.length; k++) {
                    side = off[k] > off[side] ? k : side;
                }
                if (off[side] < BESIDE) {
                    double sign = side % 2 == 0 ? 1.0 : -1.0;
                    bars.add(new Bar(begin, free, i, side < 2 ? sign : 0.0, side < 2 ? 0.0 : sign, cell[side < 2 ? 0 : 2] + (side % 2 == 0 ? -WET_BESIDE : 1.0 + WET_BESIDE), margin, drag));
                }
            }
        }
    }

    private int[] pool(double[] at) {
        for (int[] cell : water) {
            if (at[1] > cell[1] - WET_UNDER && at[1] < cell[1] + WET_OVER && at[0] > cell[0] - WET_BESIDE && at[0] < cell[0] + 1.0 + WET_BESIDE && at[2] > cell[2] - WET_BESIDE && at[2] < cell[2] + 1.0 + WET_BESIDE) {
                return cell;
            }
        }
        return null;
    }

    private final class Bar {
        final double[] gains;
        final double alongX;
        final double alongZ;
        final double left;

        Bar(FastPlayer begin, int free, int tick, double alongX, double alongZ, double at, double margin, double[] drag) {
            this.gains = gains(drag, tick, drag.length);
            this.alongX = alongX;
            this.alongZ = alongZ;
            this.left = (alongX != 0.0 ? alongX * (at - begin.posX - begin.motionX * gains[free]) : alongZ * (at - begin.posZ - begin.motionZ * gains[free])) - margin;
        }
    }

    private static double room(double[] by, double soft, double[] push, double[] last, double sideX, double sideZ, double overX, double overZ, List<Bar> bars, double[] toX, double[] toZ) {
        double out = by[0] * overX + (1.0 - by[0]) * overZ - (soft > 0.0 ? soft * Math.log(1.0 - by[0]) : 0.0);
        for (int k = 0; k < by.length; k++) {
            out -= soft > 0.0 ? soft * Math.log(by[k]) : 0.0;
            out += k == 0 ? 0.0 : by[k] * bars.get(k - 1).left;
        }
        for (int i = 0; i < push.length; i++) {
            toX[i] = sideX * by[0] * last[i];
            toZ[i] = sideZ * (1.0 - by[0]) * last[i];
            for (int k = 1; k < by.length; k++) {
                Bar bar = bars.get(k - 1);
                toX[i] -= bar.alongX * by[k] * bar.gains[i];
                toZ[i] -= bar.alongZ * by[k] * bar.gains[i];
            }
            out += push[i] * Math.sqrt(toX[i] * toX[i] + toZ[i] * toZ[i] + soft * soft);
        }
        return out;
    }

    private static void slopes(double[] by, double soft, double[] push, double[] last, double sideX, double sideZ, double overX, double overZ, List<Bar> bars, double[] toX, double[] toZ, double[] slope, double[][] bend) {
        int size = by.length;
        for (int k = 0; k < size; k++) {
            Arrays.fill(bend[k], 0.0);
            slope[k] = (k == 0 ? overX - overZ + soft / (1.0 - by[0]) : bars.get(k - 1).left) - soft / by[k];
            bend[k][k] = soft / (by[k] * by[k]) + (k == 0 ? soft / ((1.0 - by[0]) * (1.0 - by[0])) : 0.0) + 1.0e-12;
        }
        double[] onX = new double[size];
        double[] onZ = new double[size];
        for (int i = 0; i < push.length; i++) {
            double length = Math.sqrt(toX[i] * toX[i] + toZ[i] * toZ[i] + soft * soft);
            onX[0] = sideX * last[i];
            onZ[0] = -sideZ * last[i];
            for (int k = 1; k < size; k++) {
                Bar bar = bars.get(k - 1);
                onX[k] = -bar.alongX * bar.gains[i];
                onZ[k] = -bar.alongZ * bar.gains[i];
            }
            for (int k = 0; k < size; k++) {
                double along = toX[i] * onX[k] + toZ[i] * onZ[k];
                slope[k] += push[i] * along / length;
                for (int l = 0; l < size; l++) {
                    bend[k][l] += push[i] * ((onX[k] * onX[l] + onZ[k] * onZ[l]) / length - along * (toX[i] * onX[l] + toZ[i] * onZ[l]) / (length * length * length));
                }
            }
        }
    }

    private static double[] solve(double[][] bend, double[] slope) {
        int size = slope.length;
        double[][] a = new double[size][];
        for (int k = 0; k < size; k++) {
            a[k] = bend[k].clone();
            a[k][size] = -slope[k];
        }
        for (int k = 0; k < size; k++) {
            int pivot = k;
            for (int l = k + 1; l < size; l++) {
                pivot = Math.abs(a[l][k]) > Math.abs(a[pivot][k]) ? l : pivot;
            }
            double[] row = a[pivot];
            a[pivot] = a[k];
            a[k] = row;
            for (int l = k + 1; l < size; l++) {
                double part = a[l][k] / a[k][k];
                for (int m = k; m <= size && part != 0.0; m++) {
                    a[l][m] -= part * a[k][m];
                }
            }
        }
        double[] out = new double[size];
        for (int k = size - 1; k >= 0; k--) {
            double left = a[k][size];
            for (int l = k + 1; l < size; l++) {
                left -= a[k][l] * out[l];
            }
            out[k] = left / a[k][k];
        }
        return out;
    }

    private double back(FastPlayer stood, double alongX, double alongZ) {
        double rim = rim(stood, alongX, alongZ);
        FastPlayer p = stood.copy();
        Movement189 again = Movement189.on(worlds[0]);
        p.motionX = alongX;
        p.motionZ = alongZ;
        again.tick(p, 0);
        return alongX != 0.0 ? alongX * Math.min(alongX * rim, alongX * p.posX) : alongZ * Math.min(alongZ * rim, alongZ * p.posZ);
    }

    private static double[] gains(double[] drag, int until, int ticks) {
        double[] out = new double[ticks];
        double next = 0.0;
        for (int i = until - 1; i >= 0; i--) {
            next = 1.0 + drag[i] * next;
            out[i] = next;
        }
        return out;
    }

    private double rim(FastPlayer stood, double alongX, double alongZ) {
        double low = 0.0;
        double high = 2.0;
        while (high - low > RIM / 4.0) {
            double middle = (low + high) / 2.0;
            FastPlayer p = stood.copy();
            Movement189 again = Movement189.on(worlds[0]);
            again.setPosition(p, stood.posX + alongX * middle, stood.posY, stood.posZ + alongZ * middle);
            p.motionX = 0.0;
            p.motionZ = 0.0;
            again.tick(p, 0);
            boolean stands = p.onGround;
            low = stands ? middle : low;
            high = stands ? high : middle;
        }
        return alongX != 0.0 ? stood.posX + alongX * low : stood.posZ + alongZ * low;
    }

    private static List<Long> place(FastPlayer p) {
        return Arrays.asList(Math.round(p.posX * PLACES), Math.round(p.posZ * PLACES), Math.round(p.motionX * PACES), Math.round(p.motionZ * PACES), (long) Math.floor(p.posY));
    }

    private double beside(FastPlayer p) {
        if (Math.floor(p.posY) < y || Math.floor(p.posY) > top || p.onGround) {
            return WORST;
        }
        double dx = Math.max(x + RIM, Math.min(x + 1.0 - RIM, p.posX)) - p.posX;
        double dz = Math.max(z + RIM, Math.min(z + 1.0 - RIM, p.posZ)) - p.posZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private FastPlayer play(int[] keys, float[] yaws, int ticks) {
        FastPlayer p = from.copy();
        Movement189 again = Movement189.on(worlds[0]);
        for (int i = 0; i < ticks; i++) {
            p.yaw = yaws[i];
            again.world(worlds[Math.min(i, worlds.length - 1)]);
            again.tick(p, keys[i]);
            work++;
        }
        return p;
    }

    private void offer(Node end, int ticks, RouteChainGrab.Caught caught) {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        Node at = end;
        for (int i = ticks - 1; i >= 0; i--) {
            keys[i] = at.keys;
            yaws[i] = at.yaw;
            at = at.before;
        }
        tell(keys, yaws, ticks, caught);
    }

    private void tell(int[] keys, float[] yaws, int ticks, RouteChainGrab.Caught caught) {
        caught.at(play(keys, yaws, ticks - 1), Arrays.copyOf(keys, ticks - 1), Arrays.copyOf(yaws, ticks - 1));
        caught.held(play(keys, yaws, ticks), keys, yaws);
    }

    private static final class Node {
        final FastPlayer player = new FastPlayer();
        Node before;
        int keys;
        float yaw;
        int jumped;
        boolean bathed;
        boolean soaks;
        double miss;
        int mix;
        double aimX;
        double aimZ;

        Node made(Node from, int with) {
            before = from;
            keys = with;
            yaw = player.yaw;
            return this;
        }
    }

    private static final class Fall {
        double x;
        double y;
        double z;
        double vx;
        double vy;
        double vz;
        double speed;
        double reach;

        void at(double x, double y, double z, double vx, double vy, double vz, double speed, double reach) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.speed = speed;
            this.reach = reach;
        }
    }

    private static final class Layer {
        private final int parts;
        private final long[] key;
        private long[] keys;
        private int[] slots = new int[1024];
        private int size;
        final List<Node> nodes = new ArrayList<Node>();

        Layer(int parts) {
            this.parts = parts;
            this.key = new long[parts];
            this.keys = new long[512 * parts];
        }

        void clear() {
            Arrays.fill(slots, 0);
            nodes.clear();
            size = 0;
        }

        int size() {
            return size;
        }

        Node add(Node node) {
            FastPlayer p = node.player;
            double finer = node.jumped == GROUND ? FINER : 1.0;
            key[0] = Math.round(p.posX * GRID * finer);
            key[1] = Math.round(p.posY * HEIGHTS);
            key[2] = Math.round(p.posZ * GRID * finer);
            key[3] = Math.round(p.motionX * SPEED_GRID * finer);
            key[4] = Math.round(p.motionZ * SPEED_GRID * finer);
            key[5] = 2L * node.jumped + (node.bathed ? 1L : 0L);
            node.mix = mixed(key, 0);
            int at = place();
            if (at == size) {
                size++;
                nodes.add(node);
                return null;
            }
            Node known = nodes.get(at);
            if (known.miss <= node.miss) {
                return node;
            }
            nodes.set(at, node);
            return known;
        }

        boolean fresh(FastPlayer p) {
            key[0] = Math.round(p.posX * COARSE);
            key[1] = Math.round(p.posZ * COARSE);
            key[2] = Math.round(p.motionX * COARSER);
            key[3] = Math.round(p.motionZ * COARSER);
            int before = size;
            size = Math.max(size, place() + 1);
            return size > before;
        }

        private int place() {
            if (2 * size >= slots.length) {
                grow();
            }
            int slot = slot(key, 0);
            while (slots[slot] != 0) {
                if (same(slots[slot] - 1)) {
                    return slots[slot] - 1;
                }
                slot = slot + 1 & slots.length - 1;
            }
            slots[slot] = size + 1;
            System.arraycopy(key, 0, keys, size * parts, parts);
            return size;
        }

        private boolean same(int entry) {
            for (int i = 0; i < parts; i++) {
                if (keys[entry * parts + i] != key[i]) {
                    return false;
                }
            }
            return true;
        }

        private int slot(long[] of, int from) {
            return mixed(of, from) & slots.length - 1;
        }

        private int mixed(long[] of, int from) {
            long hash = 0L;
            for (int i = 0; i < parts; i++) {
                hash = (hash ^ of[from + i]) * 0x9E3779B97F4A7C15L;
                hash ^= hash >>> 32;
            }
            return (int) hash;
        }

        private void grow() {
            slots = new int[2 * slots.length];
            keys = Arrays.copyOf(keys, slots.length / 2 * parts);
            for (int i = 0; i < size; i++) {
                int slot = slot(keys, i * parts);
                while (slots[slot] != 0) {
                    slot = slot + 1 & slots.length - 1;
                }
                slots[slot] = i + 1;
            }
        }
    }
}
