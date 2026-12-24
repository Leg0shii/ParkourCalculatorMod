package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteChainClimb {

    static final int MOST = 90;
    static final boolean AIMS = !"false".equals(System.getProperty("pkc.route.climbAims"));
    private static final double WIDE = 0.1;
    private static final double FINE = 0.04;
    private static final double MARGIN = 1.3;
    private static final double BELOW = 1.2;
    private static final double ABOVE = 1.6;
    private static final double SKIN = 1.0e-4;
    private static final double RISE = 0.2;
    private static final double JUMP = 0.42;
    private static final double SINK = 0.15;
    private static final int FLIGHT = 20;
    private static final int GROUND = 0;
    private static final int HELD = 1;
    private static final int LEAP = 2;
    private static final int LEFT = LEAP + FLIGHT;
    private static final int MODES = LEFT + FLIGHT;
    private static final int FAR = 100;
    private static final int MOST_CELLS = 20_000_000;
    private static final int MOST_ROOMS = 4;
    private static final int FREE = 1;
    private static final int STANDS = 2;
    private static final int HOLDS = 4;
    private static final int TOUCHES = 8;
    private static final int BORDER = 2;
    private static final double ROOM = 0.7;
    private static final int[] PACES = {1, 2};
    private static final double COAST = 6.0;
    private static final double BLOCKED = 1.0;
    private static final double NEAR = 3.0;
    private static final double SURE = 4.0;
    private static final double CLIMB = 0.1176;
    private static final double RIM = 1.0e-3;
    private static final double STILL = 0.03;
    private static final double HELD_PACE = 0.15;
    private static final double AIR_STEP = 0.0255;
    private static final double SPREAD = 5.0;
    private static final double LIFT = 3.0;
    private static final double SLOWER = 3.0;
    private static final double QUICK = 0.13;
    private static final int TURNS = 16;
    private static final float LEAN = 6.0F;
    private static final int KEPT = 4000;
    private static final int KEPT_FIRST = Integer.getInteger("pkc.route.climbFirst", 1500);
    private static final int SLIPS = 2;
    private static final int LONGER = 2;
    private static final int AIMED = 150;
    private static final int LOOKED = 1500;
    private static final int LONGEST_RUN = 14;
    private static final int MOST_RUNS = 6;
    private static final int LANDS_WITHIN = 8;
    private static final int HALVINGS = 16;
    private static final double ALIKE = 0.03;
    private static final double STEEPEST = 89.5 * Math.PI / 180.0;
    private static final double ALONG = 89.5 * Math.PI / 180.0;
    private static final double[] LANDS = {-STEEPEST, -0.25 * Math.PI, 0.0, 0.25 * Math.PI, ALONG};
    private static final int TURNS_AFTER = 2;
    private static final double[] SECOND = {40.0 * Math.PI / 180.0, 55.0 * Math.PI / 180.0, 70.0 * Math.PI / 180.0, 0.5 * Math.PI};
    private static final double AWAY = 90.5 * Math.PI / 180.0;
    private static final double BACK = 87.0 * Math.PI / 180.0;
    private static final double[] LOST = {0.0, 0.0808, 0.2408};
    private static final int[][] WAYS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int FORWARD = FastMovement.W | FastMovement.SPRINT;
    private static final int STRONG = AIMS ? FORWARD | FastMovement.A : FORWARD;
    private static final float STRAFE = 45.0F;
    private static final int[] HELD_KEYS = {STRONG, FORWARD | FastMovement.A | FastMovement.SNEAK};
    private static final int[] STAND_KEYS = {STRONG, FORWARD | FastMovement.JUMP};
    private static final int[] AIR_KEYS = {STRONG};

    private static final class Node {
        FastPlayer player = new FastPlayer();
        Node before;
        int keys;
        float yaw;
        double left;
        int part;
    }

    private static final class Run {
        FastPlayer player;
        int[] keys;
        float[] yaws;
    }

    private static final class Hand {
        final Map<Long, Node> next;
        final List<Run> ends = new ArrayList<Run>();
        final Around here = new Around();
        final Around ahead = new Around();
        long steps;

        Hand(Map<Long, Node> next) {
            this.next = next;
        }
    }

    private static final class Around {
        final int[] states = new int[4];
        final double[] shares = new double[4];
        final boolean[] over = new boolean[4];
        int count;
    }

    private static final int PIECE = 32;
    private static final int PLACES = 24;
    private static final long MIX = 0x9E3779B97F4A7C15L;
    private static final double RANKS = 1 << 24;
    private static final double PLACE = 50.0;
    private static final double SPEED = 100.0;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private final Map<List<Integer>, Integer> parts = new HashMap<List<Integer>, Integer>();

    private static final float[] YAWS = yaws();

    private static float[] yaws() {
        float[] out = new float[TURNS + 8];
        for (int i = 0; i < out.length; i++) {
            out[i] = i < TURNS ? 360.0F * i / TURNS : 90.0F * ((i - TURNS) / 2) + ((i & 1) == 0 ? LEAN : -LEAN);
        }
        return out;
    }

    private final FastWorld[] worlds;
    private final FastPlayer from;
    private final RouteGoal goal;
    private double west;
    private double low;
    private double north;
    private int wide;
    private int high;
    private int deep;
    private boolean[] solid;
    private boolean[] ladder;
    private byte[] marks;
    private int plane;
    private final double[] speeds = new double[MODES];
    private final int[] steps = new int[MODES];
    private byte[][] fields = new byte[PACES.length][];
    private long work;
    private final int[][] queue = new int[FAR][1 << 10];
    private final int[] queued = new int[FAR];
    private final Map<Integer, List<Run>> runs = new HashMap<Integer, List<Run>>();
    private final FastPlayer flying = new FastPlayer();
    private final FastPlayer leaving = new FastPlayer();
    RouteChainCrew crew;
    Rooms rooms;
    boolean known;

    RouteChainClimb(FastWorld[] worlds, FastPlayer from, RouteGoal goal) {
        this.worlds = worlds;
        this.from = from;
        this.goal = goal;
        AABB region = goal.region();
        west = down(Math.min(from.posX, region.min.x) - MARGIN);
        low = Math.floor(Math.min(from.posY, region.min.y) - BELOW);
        north = down(Math.min(from.posZ, region.min.z) - MARGIN);
        wide = (int) Math.round((Math.max(from.posX, region.max.x) + MARGIN - west) / WIDE) + 1;
        high = (int) Math.round((Math.max(from.posY, region.max.y) + ABOVE - low) / FINE) + 1;
        deep = (int) Math.round((Math.max(from.posZ, region.max.z) + MARGIN - north) / WIDE) + 1;
        flight(LEAP, JUMP);
        flight(LEFT, (RISE - MovementRules.GRAVITY) * MovementRules.FALL_DRAG);
    }

    private static double down(double at) {
        return Math.floor(at / WIDE) * WIDE;
    }

    private void flight(int first, double speed) {
        double height = 0.0;
        for (int i = 0; i < FLIGHT; i++) {
            speeds[first + i] = speed;
            steps[first + i] = (int) (Math.round((height + speed) / FINE) - Math.round(height / FINE));
            height += speed;
            speed = (speed - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
    }

    long work() {
        return work;
    }

    private int cell(int x, int y, int z) {
        return (y * deep + z) * wide + x;
    }

    private boolean free(int x, int y, int z) {
        return x >= 0 && z >= 0 && y >= 0 && x < wide && z < deep && y < high && !solid[cell(x, y, z)];
    }

    boolean possible() {
        if ((long) wide * high * deep * MODES > MOST_CELLS) {
            return false;
        }
        Room room = rooms == null ? new Room(this) : rooms.of(this);
        synchronized (room) {
            enters(room);
            known = room.solid != null;
            if (!known) {
                walls();
                marks = marked();
                room.solid = solid;
                room.ladder = ladder;
                room.marks = marks;
            }
            int fastest = PACES.length - 1;
            fields[fastest] = fields[fastest] == null ? field(PACES[fastest]) : fields[fastest];
            Hand hand = new Hand(null);
            around(from, mode(from), 0.0, hand.here);
            around(from, mode(from), COAST, hand.ahead);
            if (left(hand.here, hand.ahead, fastest, mode(from)) >= FAR) {
                return false;
            }
            for (int i = 0; i < fastest; i++) {
                fields[i] = fields[i] == null ? field(PACES[i]) : fields[i];
            }
        }
        return true;
    }

    private void enters(Room room) {
        west = room.west;
        low = room.low;
        north = room.north;
        wide = room.wide;
        high = room.high;
        deep = room.deep;
        solid = room.solid;
        ladder = room.ladder;
        marks = room.marks;
        plane = wide * deep;
        fields = room.fields;
    }

    private void walls() {
        solid = new boolean[wide * high * deep];
        ladder = new boolean[solid.length];
        FastWorld world = worlds[0];
        for (int y = (int) low - 1; y <= low + high * FINE + MovementRules.HEIGHT; y++) {
            for (int z = (int) Math.floor(north) - 1; z <= north + deep * WIDE + 1.0; z++) {
                for (int x = (int) Math.floor(west) - 1; x <= west + wide * WIDE + 1.0; x++) {
                    walls(world.at(x, y, z), x, y, z);
                }
            }
        }
    }

    private void walls(BlockKind kind, int x, int y, int z) {
        for (int i = 0; i < kind.boxCount; i++) {
            double[] b = kind.boxes;
            int o = 6 * i;
            mark(solid, x + b[o] - MovementRules.HALF_WIDTH, y + b[o + 1] - MovementRules.HEIGHT, z + b[o + 2] - MovementRules.HALF_WIDTH,
                    x + b[o + 3] + MovementRules.HALF_WIDTH, y + b[o + 4], z + b[o + 5] + MovementRules.HALF_WIDTH);
        }
        if (kind.has(BlockKind.LADDER)) {
            mark(ladder, x - 2.0 * SKIN, y - 2.0 * SKIN, z - 2.0 * SKIN, x + 1.0, y + 1.0, z + 1.0);
        }
    }

    private static final class Room {
        final FastWorld world;
        final AABB region;
        final double west;
        final double low;
        final double north;
        final int wide;
        final int high;
        final int deep;
        final byte[][] fields = new byte[PACES.length][];
        boolean[] solid;
        boolean[] ladder;
        byte[] marks;

        Room(RouteChainClimb climb) {
            world = climb.worlds[0];
            region = climb.goal.region();
            west = climb.west;
            low = climb.low;
            north = climb.north;
            wide = climb.wide;
            high = climb.high;
            deep = climb.deep;
        }

        private boolean holds(RouteChainClimb climb) {
            AABB other = climb.goal.region();
            FastPlayer p = climb.from;
            boolean same = world == climb.worlds[0] && region.min.x == other.min.x && region.min.y == other.min.y && region.min.z == other.min.z && region.max.x == other.max.x && region.max.z == other.max.z;
            return same && p.posX - ROOM >= west && p.posZ - ROOM >= north && p.posY - ROOM >= low && p.posX + ROOM <= west + (wide - 1) * WIDE && p.posZ + ROOM <= north + (deep - 1) * WIDE && p.posY + ROOM <= low + (high - 1) * FINE;
        }
    }

    static final class Rooms {
        private final List<Room> known = new ArrayList<Room>();

        private synchronized Room of(RouteChainClimb climb) {
            for (Room room : known) {
                if (room.holds(climb)) {
                    known.remove(room);
                    known.add(room);
                    return room;
                }
            }
            if (known.size() >= MOST_ROOMS) {
                known.remove(0);
            }
            Room out = new Room(climb);
            known.add(out);
            return out;
        }
    }

    private void mark(boolean[] out, double x0, double y0, double z0, double x1, double y1, double z1) {
        int ya = Math.max(0, (int) Math.ceil((y0 + SKIN - low) / FINE));
        int yb = Math.min(high - 1, (int) Math.floor((y1 - SKIN - low) / FINE));
        int za = Math.max(0, (int) Math.ceil((z0 + SKIN - north) / WIDE));
        int zb = Math.min(deep - 1, (int) Math.floor((z1 - SKIN - north) / WIDE));
        int xa = Math.max(0, (int) Math.ceil((x0 + SKIN - west) / WIDE));
        int xb = Math.min(wide - 1, (int) Math.floor((x1 - SKIN - west) / WIDE));
        for (int y = ya; y <= yb; y++) {
            for (int z = za; z <= zb; z++) {
                for (int x = xa; x <= xb; x++) {
                    out[cell(x, y, z)] = true;
                }
            }
        }
    }

    private boolean stands(int x, int y, int z) {
        return y > 0 && solid[cell(x, y - 1, z)];
    }

    private boolean touches(int x, int y, int z) {
        return !free(x - 1, y, z) || !free(x + 1, y, z) || !free(x, y, z - 1) || !free(x, y, z + 1);
    }

    private byte[] field(int pace) {
        byte[] ticks = new byte[solid.length * MODES];
        Arrays.fill(ticks, (byte) FAR);
        Arrays.fill(queued, 0);
        AABB region = goal.region();
        int top = (int) Math.round((region.min.y - low) / FINE);
        for (int z = 0; z < deep; z++) {
            for (int x = 0; x < wide; x++) {
                double px = west + x * WIDE;
                double pz = north + z * WIDE;
                if (px >= region.min.x - SKIN && px <= region.max.x + SKIN && pz >= region.min.z - SKIN && pz <= region.max.z + SKIN && open(cell(x, top, z)) && stands(x, top, z)) {
                    reach(ticks, cell(x, top, z), GROUND, 0);
                }
            }
        }
        int[][] narrow = moves(1, pace);
        int[][] broad = moves(2, pace);
        for (int tick = 0; tick < FAR; tick++) {
            for (int at = 0; at < queued[tick]; at++) {
                if ((at & 1023) == 0) {
                    RunGroup.check();
                }
                int state = queue[tick][at];
                if (ticks[state] == tick) {
                    spread(ticks, state / MODES, state % MODES, tick + 1, (tick & 1) == 1 ? broad : narrow);
                }
            }
        }
        return ticks;
    }

    private void spread(byte[] ticks, int cell, int mode, int now, int[][] moves) {
        if (mode == LEAP || mode == LEFT) {
            return;
        }
        for (int[] move : moves) {
            int at = cell - move[0];
            if ((marks[at] & marks[cell - move[1]] & FREE) != 0) {
                if (mode == GROUND) {
                    grounded(ticks, at, now, move[2] != 0);
                } else if (mode == HELD) {
                    hung(ticks, at, now, move[2] != 0);
                } else {
                    airborne(ticks, at, mode, now, move[2] != 0);
                }
            }
        }
    }

    private void grounded(byte[] ticks, int at, int now, boolean flies) {
        if ((marks[at] & STANDS) == 0) {
            return;
        }
        reach(ticks, at, GROUND, now);
        for (int from = LEAP; flies && from < MODES; from++) {
            int high = at;
            for (int up = 0; up <= -steps[from] && open(high); up++) {
                reach(ticks, high, from, now);
                high += plane;
            }
        }
        held(ticks, at, now, false, 0);
    }

    private void hung(byte[] ticks, int at, int now, boolean flies) {
        held(ticks, at, now, false, SLIPS);
        if ((marks[at] & STANDS) != 0) {
            reach(ticks, at, GROUND, now);
        }
        for (int from = LEAP; flies && from < MODES; from++) {
            flown(ticks, at, from, now);
        }
    }

    private void airborne(byte[] ticks, int at, int mode, int now, boolean flies) {
        if (mode == LEAP + 1) {
            int start = at - plane * steps[LEAP];
            if (open(start) && (marks[start] & STANDS) != 0) {
                reach(ticks, start, GROUND, now);
            }
            return;
        }
        if (flies) {
            flown(ticks, at, mode - 1, now);
        }
        if (mode == LEFT + 1) {
            held(ticks, at, now, true, 0);
        } else if (mode == LEAP + 7) {
            held(ticks, at, now, false, 0);
            if ((marks[at] & STANDS) != 0) {
                reach(ticks, at, GROUND, now);
            }
        }
    }

    private int[][] moves(int far, int pace) {
        List<int[]> out = new ArrayList<int[]>();
        for (int dz = -far; dz <= far; dz++) {
            for (int dx = -far; dx <= far; dx++) {
                if (dx * dx + dz * dz <= far * far + 1) {
                    out.add(new int[]{dx + dz * wide, dz * wide, Math.max(Math.abs(dx), Math.abs(dz)) <= pace ? 1 : 0});
                }
            }
        }
        return out.toArray(new int[0][]);
    }

    private boolean open(int cell) {
        return cell >= 0 && cell < marks.length && (marks[cell] & FREE) != 0;
    }

    private void held(byte[] ticks, int at, int now, boolean rises, int slips) {
        if (!rises) {
            rest(ticks, at, now + slips);
            int sunk = at + plane;
            for (int i = 1; i <= Math.round(SINK / FINE) && open(sunk); i++) {
                rest(ticks, sunk, now);
                sunk += plane;
            }
        }
        int below = at - plane * steps[LEFT];
        if (open(below) && (marks[below] & TOUCHES) != 0) {
            rest(ticks, below, now);
        }
    }

    private void rest(byte[] ticks, int at, int now) {
        if ((marks[at] & (FREE | HOLDS)) == (FREE | HOLDS)) {
            reach(ticks, at, HELD, now);
        }
    }

    private void flown(byte[] ticks, int at, int mode, int now) {
        int start = at - plane * steps[mode];
        if (open(start) && (marks[start] & HOLDS) == 0 && (Math.abs(steps[mode]) < 2 || open(at + plane * Math.floorDiv(-steps[mode], 2)))) {
            reach(ticks, start, mode, now);
        }
    }

    private void reach(byte[] ticks, int cell, int mode, int now) {
        int state = cell * MODES + mode;
        if (now < FAR && ticks[state] > now) {
            ticks[state] = (byte) now;
            if (queued[now] == queue[now].length) {
                queue[now] = Arrays.copyOf(queue[now], 2 * queued[now]);
            }
            queue[now][queued[now]++] = state;
        }
    }

    private byte[] marked() {
        byte[] out = new byte[solid.length];
        for (int y = 0; y < high; y++) {
            for (int z = BORDER; z < deep - BORDER; z++) {
                for (int x = BORDER; x < wide - BORDER; x++) {
                    int cell = cell(x, y, z);
                    if (!solid[cell]) {
                        out[cell] = (byte) (FREE | (stands(x, y, z) ? STANDS : 0) | (ladder[cell] ? HOLDS : 0) | (touches(x, y, z) ? TOUCHES : 0));
                    }
                }
            }
        }
        return out;
    }

    private int mode(FastPlayer p) {
        if (p.onGround) {
            return GROUND;
        }
        int best = LEAP;
        for (int i = LEAP; i < MODES; i++) {
            best = Math.abs(speeds[i] - p.motionY) < Math.abs(speeds[best] - p.motionY) ? i : best;
        }
        return best;
    }

    private double left(Around here, Around ahead, int pace, int mode) {
        double now = left(here, pace);
        if (mode != GROUND && now <= NEAR) {
            return now;
        }
        double on = left(ahead, pace);
        return 0.5 * (now + (on < FAR ? on : now));
    }

    private void around(FastPlayer p, int mode, double on, Around out) {
        double x = (p.posX + on * p.motionX - west) / WIDE;
        double z = (p.posZ + on * p.motionZ - north) / WIDE;
        int y = (int) Math.floor((p.posY - low) / FINE + SKIN);
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        out.count = 0;
        for (int i = 0; i < 4; i++) {
            int cx = xi + (i & 1);
            int cz = zi + (i >> 1);
            double share = ((i & 1) == 0 ? 1.0 - (x - xi) : x - xi) * (i < 2 ? 1.0 - (z - zi) : z - zi);
            if (share > SKIN && free(cx, y, cz)) {
                int cell = cell(cx, y, cz);
                boolean stands = mode == GROUND && stands(cx, y, cz);
                out.states[out.count] = cell * MODES + (stands ? GROUND : ladder[cell] ? HELD : mode == GROUND ? LEAP + 6 : mode);
                out.over[out.count] = mode == GROUND && !stands;
                out.shares[out.count++] = share;
            }
        }
    }

    private double left(Around around, int pace) {
        double sum = 0.0;
        double shares = 0.0;
        int most = 0;
        for (int i = 0; i < around.count; i++) {
            int ticks = fields[pace][around.states[i]];
            if (around.over[i]) {
                int cell = around.states[i] / MODES;
                ticks = Math.min(ticks, back(fields[pace], cell % wide, cell / wide / deep, cell / wide % deep));
            }
            if (ticks < FAR) {
                sum += around.shares[i] * ticks;
                shares += around.shares[i];
                most = Math.max(most, ticks);
            }
        }
        return shares < SKIN ? FAR : sum + (1.0 - shares) * (most + BLOCKED);
    }

    private int back(byte[] field, int x, int y, int z) {
        int best = FAR;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (free(x + dx, y, z + dz) && stands(x + dx, y, z + dz)) {
                    best = Math.min(best, field[cell(x + dx, y, z + dz) * MODES + GROUND] + 1);
                }
            }
        }
        return best;
    }

    private int expand(List<Node> layer, int tick, int most, Map<Long, Node> next, RouteChainGrab.Caught landed) {
        int pieces = (layer.size() + PIECE - 1) / PIECE;
        FastWorld world = worlds[Math.min(tick, worlds.length - 1)];
        if (pieces <= 1 || crew == null || !crew.rests()) {
            Hand own = new Hand(next);
            expand(Movement189.on(world), new FastPlayer(), layer, tick, most, own);
            return ends(own, landed);
        }
        List<Hand> hands = new ArrayList<Hand>();
        for (int i = 0; i < pieces; i++) {
            hands.add(new Hand(new LinkedHashMap<Long, Node>()));
        }
        crew.all(pieces, piece(layer, world, tick, most, hands), () -> piece(layer, world, tick, most, hands));
        int ends = 0;
        for (Hand hand : hands) {
            ends += ends(hand, landed);
            for (Map.Entry<Long, Node> e : hand.next.entrySet()) {
                Node known = next.get(e.getKey());
                if (known == null || e.getValue().left < known.left) {
                    next.put(e.getKey(), e.getValue());
                }
            }
        }
        return ends;
    }

    private int ends(Hand hand, RouteChainGrab.Caught landed) {
        work += hand.steps;
        for (Run end : hand.ends) {
            landed.at(end.player, end.keys, end.yaws);
        }
        return hand.ends.size();
    }

    private RouteChainCrew.Hand piece(List<Node> layer, FastWorld world, int tick, int most, List<Hand> hands) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = new FastPlayer();
        return new RouteChainCrew.Hand() {
            @Override
            public void take(int piece) {
                expand(movement, p, layer.subList(piece * PIECE, Math.min(layer.size(), (piece + 1) * PIECE)), tick, most, hands.get(piece));
            }

            @Override
            public void rest() {
            }
        };
    }

    private void expand(Movement189 movement, FastPlayer p, List<Node> nodes, int tick, int most, Hand hand) {
        for (Node node : nodes) {
            FastPlayer q = node.player;
            boolean holds = holds(q);
            for (int keys : q.onGround ? STAND_KEYS : holds ? HELD_KEYS : AIR_KEYS) {
                for (float yaw : YAWS) {
                    step(movement, node, p, keys, AIMS && (keys & FastMovement.A) != 0 ? yaw + STRAFE : yaw, tick, most, hand);
                }
            }
            step(movement, node, p, holds ? FastMovement.SNEAK : 0, node.yaw, tick, most, hand);
        }
    }

    int search(int most, BooleanSupplier stopped, RouteChainGrab.Caught landed) {
        int narrow = KEPT_FIRST > 0 ? search(KEPT_FIRST, most, stopped, landed) : -1;
        runs.clear();
        int wide = stopped.getAsBoolean() ? -1 : search(KEPT, narrow < 0 ? most : narrow - 1, stopped, landed);
        return wide < 0 ? narrow : wide;
    }

    private int search(int kept, int most, BooleanSupplier stopped, RouteChainGrab.Caught landed) {
        Movement189 movement = Movement189.on(worlds[0]);
        Node start = new Node();
        start.player.copyFrom(from);
        List<Node> layer = new ArrayList<Node>();
        layer.add(start);
        int first = -1;
        for (int tick = 0; tick < most && !(layer.isEmpty() && runs.isEmpty()) && !stopped.getAsBoolean(); tick++) {
            movement.world(worlds[Math.min(tick, worlds.length - 1)]);
            Map<Long, Node> next = new HashMap<Long, Node>();
            int ends = expand(layer, tick, most, next, landed);
            for (Node node : layer) {
                node.player = null;
            }
            for (Run run : runs.getOrDefault(tick + 1, new ArrayList<Run>())) {
                landed.at(run.player, run.keys, run.yaws);
                ends++;
            }
            if (ends > 0) {
                first = first < 0 ? tick + 1 : first;
                most = Math.min(most, first + LONGER);
            }
            layer = keep(new ArrayList<Node>(next.values()), kept);
            if (AIMS && !stopped.getAsBoolean()) {
                aim(movement, layer, tick + 1, most);
                for (int length : runs.keySet()) {
                    most = Math.min(most, length + LONGER);
                }
            }
        }
        return first;
    }

    private void aim(Movement189 movement, List<Node> layer, int depth, int most) {
        int tries = 0;
        int looks = 0;
        double top = goal.region().min.y;
        for (Node node : layer) {
            FastPlayer p = node.player;
            double room = top - SKIN - p.posY - p.motionY;
            if (!p.collidedHorizontally || !holds(p) || room < 0.0 || room > LONGEST_RUN * CLIMB) {
                continue;
            }
            if (tries >= AIMED || looks++ >= LOOKED) {
                return;
            }
            for (int[] wall : WAYS) {
                if (!blocked(movement, p, depth, wall)) {
                    continue;
                }
                for (int[] way : WAYS) {
                    if (way[0] * wall[0] + way[1] * wall[1] == 0) {
                        for (int off = 0; off < LOST.length; off++) {
                            int run = 1 + (int) Math.floor((room + LOST[off]) / CLIMB);
                            tries += run > off + 1 && depth + run < most && aim(movement, node, depth, run, off, most, way, wall) ? 1 : 0;
                        }
                    }
                }
            }
        }
    }

    private boolean blocked(Movement189 movement, FastPlayer p, int depth, int[] wall) {
        flying.copyFrom(p);
        tick(movement, depth, wall, wall, 0.0);
        return flying.collidedHorizontally && Math.abs(flying.posX - p.posX) * Math.abs(wall[0]) + Math.abs(flying.posZ - p.posZ) * Math.abs(wall[1]) < SKIN;
    }

    private float tick(Movement189 movement, int tick, int[] way, int[] wall, double angle) {
        double x = wall[0] * StrictMath.cos(angle) + way[0] * StrictMath.sin(angle);
        double z = wall[1] * StrictMath.cos(angle) + way[1] * StrictMath.sin(angle);
        flying.yaw = (float) (Math.atan2(-x, z) * 180.0 / Math.PI) + STRAFE;
        movement.world(worlds[Math.min(tick, worlds.length - 1)]);
        movement.tick(flying, STRONG);
        work++;
        return flying.yaw;
    }

    private double edge(FastPlayer p, int[] way) {
        int y = (int) Math.floor(goal.region().min.y - SKIN);
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        for (int i = 0; i < 2 && worlds[0].at(x + way[0], y, z + way[1]).has(BlockKind.LADDER); i++) {
            x += way[0];
            z += way[1];
        }
        return way[0] + way[1] > 0 ? (way[0] != 0 ? x : z) + 1.0 - SKIN : -(way[0] != 0 ? x : z) - SKIN;
    }

    private static double heading(int tick, int run, int off, int turns, double angle) {
        if (tick >= run) {
            return 0.5 * Math.PI;
        }
        if (off > 0 && tick >= run - 1 - off) {
            return tick < run - 1 ? AWAY : BACK;
        }
        return tick < turns ? angle : ALONG;
    }

    private double along(Movement189 movement, FastPlayer p, int depth, int run, int off, int turns, double angle, int[] way, int[] wall) {
        flying.copyFrom(p);
        for (int i = 0; i < run; i++) {
            tick(movement, depth + i, way, wall, heading(i, run, off, turns, angle));
        }
        return flying.posX * way[0] + flying.posZ * way[1];
    }

    private boolean aim(Movement189 movement, Node node, int depth, int run, int off, int most, int[] way, int[] wall) {
        FastPlayer p = node.player;
        double edge = edge(p, way);
        if (along(movement, p, depth, run, off, 0, 0.0, way, wall) < edge) {
            return false;
        }
        int turns = 1;
        while (turns < run - off && along(movement, p, depth, run, off, turns, -STEEPEST, way, wall) > edge) {
            turns++;
        }
        if (turns >= run - off) {
            return false;
        }
        double low = -STEEPEST;
        double high = ALONG;
        for (int i = 0; i < HALVINGS; i++) {
            double middle = 0.5 * (low + high);
            if (along(movement, p, depth, run, off, turns, middle, way, wall) <= edge) {
                low = middle;
            } else {
                high = middle;
            }
        }
        land(movement, node, depth, run, off, turns, low, most, way, wall);
        return true;
    }

    private void land(Movement189 movement, Node node, int depth, int run, int off, int turns, double angle, int most, int[] way, int[] wall) {
        float[] yaws = new float[run + LANDS_WITHIN];
        flying.copyFrom(node.player);
        for (int i = 0; i <= run && depth + i < most; i++) {
            yaws[i] = tick(movement, depth + i, way, wall, heading(i, run, off, turns, angle));
            if (flying.onGround) {
                lands(node, depth, yaws, i);
                return;
            }
        }
        leaving.copyFrom(flying);
        for (double second : SECOND) {
            for (double after : LANDS) {
                flying.copyFrom(leaving);
                for (int i = run + 1; i < yaws.length && depth + i < most && !(i > run + 1 && flying.posY < goal.region().min.y - SKIN); i++) {
                    yaws[i] = tick(movement, depth + i, way, wall, i < run + TURNS_AFTER ? second : after);
                    if (flying.onGround) {
                        if (lands(node, depth, yaws, i)) {
                            return;
                        }
                        break;
                    }
                }
            }
        }
    }

    private boolean lands(Node node, int depth, float[] yaws, int last) {
        if (!goal.reached(probe(flying))) {
            return false;
        }
        add(node, depth, Arrays.copyOf(yaws, last + 1));
        return true;
    }

    private void add(Node node, int depth, float[] yaws) {
        List<Run> same = runs.computeIfAbsent(depth + yaws.length, k -> new ArrayList<Run>());
        for (Run other : same) {
            FastPlayer p = other.player;
            if (same.size() >= MOST_RUNS || Math.abs(p.posX - flying.posX) + Math.abs(p.posZ - flying.posZ) < ALIKE && Math.abs(p.motionX - flying.motionX) + Math.abs(p.motionZ - flying.motionZ) < ALIKE) {
                return;
            }
        }
        Run run = new Run();
        run.player = flying.copy();
        run.keys = new int[depth + yaws.length];
        run.yaws = new float[run.keys.length];
        Arrays.fill(run.keys, depth, run.keys.length, STRONG);
        System.arraycopy(yaws, 0, run.yaws, depth, yaws.length);
        Node at = node;
        for (int i = depth - 1; i >= 0; i--) {
            run.keys[i] = at.keys;
            run.yaws[i] = at.yaw;
            at = at.before;
        }
        same.add(run);
    }

    private void step(Movement189 movement, Node node, FastPlayer p, int keys, float yaw, int tick, int most, Hand hand) {
        p.copyFrom(node.player);
        p.yaw = yaw;
        movement.tick(p, keys);
        hand.steps++;
        if (p.onGround && goal.reached(probe(p))) {
            int[] allKeys = new int[tick + 1];
            float[] allYaws = new float[tick + 1];
            allKeys[tick] = keys;
            allYaws[tick] = yaw;
            Node at = node;
            for (int i = tick - 1; i >= 0; i--) {
                allKeys[i] = at.keys;
                allYaws[i] = at.yaw;
                at = at.before;
            }
            Run end = new Run();
            end.player = p.copy();
            end.keys = allKeys;
            end.yaws = allYaws;
            hand.ends.add(end);
            return;
        }
        int mode = mode(p);
        around(p, mode, 0.0, hand.here);
        around(p, mode, COAST, hand.ahead);
        double fast = left(hand.here, hand.ahead, 0, mode);
        double broad = left(hand.here, hand.ahead, 1, mode);
        if (tick + 1 + Math.min(fast, broad) > most) {
            return;
        }
        long key = 128L * key(p, PLACE, SPEED, 10.0) + 8L * edges(p) + state(p);
        double share = Math.min(1.0, Math.sqrt(p.motionX * p.motionX + p.motionZ * p.motionZ) / QUICK);
        double hoped = LIFT * (goal.region().min.y - p.posY) + Math.min(broad, fast) + (1.0 - share) * Math.max(0.0, Math.min(SLOWER, fast - broad));
        Node known = hand.next.get(key);
        if (known != null && known.left <= hoped - SURE) {
            return;
        }
        if (leaps(p)) {
            hoped -= SURE;
        }
        if (known != null && known.left <= hoped) {
            return;
        }
        Node child = new Node();
        child.player.copyFrom(p);
        child.before = node;
        child.part = holds(p) ? part(p) : node.part;
        child.keys = keys;
        child.yaw = yaw;
        child.left = hoped;
        hand.next.put(key, child);
    }

    private boolean leaps(FastPlayer p) {
        return !p.onGround && (leaps(p, false) || holds(p) && leaps(p, true));
    }

    private boolean leaps(FastPlayer p, boolean stay) {
        AABB region = goal.region();
        double gapX = Math.max(region.min.x - p.posX, p.posX - region.max.x) + RIM;
        double gapZ = Math.max(region.min.z - p.posZ, p.posZ - region.max.z) + RIM;
        boolean east = region.min.x + RIM > p.posX;
        boolean south = region.min.z + RIM > p.posZ;
        double paceX = east ? p.motionX : -p.motionX;
        double paceZ = south ? p.motionZ : -p.motionZ;
        boolean shutX = gapX > 0.0 && paceX < STILL;
        boolean shutZ = gapZ > 0.0 && paceZ < STILL;
        boolean held = holds(p);
        double y = p.posY;
        double rise = p.motionY;
        while (y + rise >= region.min.y || y < region.min.y && held) {
            boolean freeX = !shutX || gapZ <= 0.0;
            boolean freeZ = !shutZ || gapX <= 0.0;
            paceX = freeX ? Math.min(held ? HELD_PACE : 1.0, paceX + AIR_STEP) : 0.0;
            paceZ = freeZ ? Math.min(held ? HELD_PACE : 1.0, paceZ + AIR_STEP) : 0.0;
            if (held) {
                double restX = east ? Math.floor(p.posX) + 1.0 - p.posX : p.posX - Math.floor(p.posX);
                double restZ = south ? Math.floor(p.posZ) + 1.0 - p.posZ : p.posZ - Math.floor(p.posZ);
                held = stay || paceX < restX && paceZ < restZ;
                paceX = stay ? Math.min(paceX, restX) : paceX;
                paceZ = stay ? Math.min(paceZ, restZ) : paceZ;
            }
            gapX -= paceX;
            gapZ -= paceZ;
            paceX *= 0.91;
            paceZ *= 0.91;
            y += rise;
            rise = held ? CLIMB : (rise - 0.08) * 0.98;
            held = false;
        }
        return y >= region.min.y && gapX <= 0.0 && gapZ <= 0.0;
    }

    private static long state(FastPlayer p) {
        return (p.onGround ? 1L : 0L) + (p.collidedHorizontally ? 2L : 0L) + (p.jumpMovementFactor > MovementRules.AIR_PUSH ? 4L : 0L);
    }

    private static long edges(FastPlayer p) {
        return (long) Math.floor(p.minX) & 1L | ((long) Math.floor(p.maxX) & 1L) << 1 | ((long) Math.floor(p.minZ) & 1L) << 2 | ((long) Math.floor(p.maxZ) & 1L) << 3;
    }

    private long key(FastPlayer p, double place, double speed, double rise) {
        long key = Math.round((p.posX - west) * place) & 0x7FFL;
        key = key << 11 | Math.round((p.posY - low) * place) & 0x7FFL;
        key = key << 11 | Math.round((p.posZ - north) * place) & 0x7FFL;
        key = key << 8 | Math.round(p.motionX * speed) & 0xFFL;
        key = key << 8 | Math.round(p.motionZ * speed) & 0xFFL;
        return key << 7 | Math.round(p.motionY * rise) & 0x7FL;
    }

    private List<Node> keep(List<Node> all, int kept) {
        if (all.size() <= kept) {
            return all;
        }
        long[] order = new long[all.size()];
        for (int i = 0; i < order.length; i++) {
            order[i] = Math.round((Math.min(all.get(i).left, FAR) + FAR) * RANKS) << PLACES | i;
        }
        Arrays.sort(order);
        Map<Integer, List<Node>> parts = new HashMap<Integer, List<Node>>();
        for (long at : order) {
            Node node = all.get((int) (at & (1L << PLACES) - 1L));
            parts.computeIfAbsent(node.part, k -> new ArrayList<Node>()).add(node);
        }
        List<List<Node>> groups = new ArrayList<List<Node>>(parts.values());
        groups.sort((a, b) -> Integer.compare(a.size(), b.size()));
        List<Node> out = new ArrayList<Node>();
        for (int i = 0; i < groups.size(); i++) {
            out.addAll(spread(groups.get(i), (kept - out.size()) / (groups.size() - i)));
        }
        return out;
    }

    private synchronized int part(FastPlayer p) {
        int x = (int) Math.floor(p.posX);
        int y = (int) Math.floor(p.posY);
        int z = (int) Math.floor(p.posZ);
        Integer known = parts.get(Arrays.asList(x, y, z));
        if (known == null) {
            known = parts.size() + 1;
            List<List<Integer>> open = new ArrayList<List<Integer>>();
            open.add(Arrays.asList(x, y, z));
            while (!open.isEmpty()) {
                List<Integer> at = open.remove(open.size() - 1);
                if (worlds[0].at(at.get(0), at.get(1), at.get(2)).has(BlockKind.LADDER) && parts.putIfAbsent(at, known) == null) {
                    for (int[] side : SIDES) {
                        open.add(Arrays.asList(at.get(0) + side[0], at.get(1) + side[1], at.get(2) + side[2]));
                    }
                }
            }
        }
        return known;
    }

    private boolean holds(FastPlayer p) {
        return !p.onGround && worlds[0].at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
    }

    private List<Node> spread(List<Node> sorted, int most) {
        if (sorted.size() <= most) {
            return sorted;
        }
        int mask = Integer.highestOneBit(sorted.size()) * 4 - 1;
        long[] places = new long[mask + 1];
        int[] crowds = new int[mask + 1];
        List<List<Node>> rounds = new ArrayList<List<Node>>();
        for (Node node : sorted) {
            long place = 16L * key(node.player, SPREAD, 4.0 * SPREAD, 0.0) + state(node.player);
            int at = (int) (place * MIX >>> 40) & mask;
            while (crowds[at] > 0 && places[at] != place) {
                at = at + 1 & mask;
            }
            places[at] = place;
            int round = crowds[at]++;
            if (round == rounds.size()) {
                rounds.add(new ArrayList<Node>());
            }
            rounds.get(round).add(node);
        }
        List<Node> out = new ArrayList<Node>();
        for (int i = 0; out.size() < most; i++) {
            List<Node> round = rounds.get(i);
            out.addAll(round.subList(0, Math.min(round.size(), most - out.size())));
        }
        return out;
    }

    private static RouteProbe probe(FastPlayer p) {
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ), p.onGround, p.sprinting, p.sneaking,
                p.collidedHorizontally, Medium.NONE, p.yaw);
    }
}
