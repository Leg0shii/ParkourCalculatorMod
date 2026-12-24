package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class RouteChainFar {

    static final boolean ON = Boolean.getBoolean("pkc.route.chainFar");
    private static final int SIDES = 32;
    private static final double SPARE = 0.03;
    private static final double TOUCHES = 0.05;
    private static final double STEPS = PlanReach.STEP + 0.01;
    private static final double GAINS = 1.0e-3;
    private static final double BACKWARD = 0.4;
    private static final double OFF_LADDER = 0.28;
    private static final double OUT_OF_WATER = 0.36;
    private static final double GLIDES = 0.265;
    private static final double NEVER = Double.NEGATIVE_INFINITY;
    private static final int MOST_RUN = 60;
    private static final int LONGEST = 200;
    private static final int SELF_ROUNDS = 6;
    private static final double[] DX = new double[SIDES];
    private static final double[] DZ = new double[SIDES];

    static {
        for (int d = 0; d < SIDES; d++) {
            DX[d] = StrictMath.cos(2.0 * StrictMath.PI * d / SIDES);
            DZ[d] = StrictMath.sin(2.0 * StrictMath.PI * d / SIDES);
        }
    }

    private static final class Floor {
        final List<RouteChainMap.Node> tiles = new ArrayList<RouteChainMap.Node>();
        final double[] low = new double[SIDES];
        final double[] high = new double[SIDES];
        final double[] fastest = new double[SIDES];
        double lowest = Double.POSITIVE_INFINITY;
        double highest = NEVER;
        double grip;
        double push;
        boolean roofed;

        Floor() {
            Arrays.fill(low, Double.POSITIVE_INFINITY);
            Arrays.fill(high, NEVER);
            Arrays.fill(fastest, NEVER);
        }
    }

    private final RouteChainMap map;
    private final double jump;
    private final double[][] low;
    private final double[][] high;
    private final double[][] arrives;
    private final Floor[] floors;
    private final Floor under;
    private final Set<Long> gone = new HashSet<Long>();
    private final List<RouteChainMap.Hop> cuts = new ArrayList<RouteChainMap.Hop>();

    RouteChainFar(RouteChainMap map) {
        this.map = map;
        this.jump = map.map.effects.jump;
        int count = map.nodes.size();
        this.low = new double[count][];
        this.high = new double[count][];
        this.arrives = new double[count][];
        this.floors = new Floor[count];
        for (RouteChainMap.Node node : map.nodes) {
            bounds(node);
        }
        floors();
        RouteChainMap.Node on = map.map.start >= 0 ? map.on(map.map.start, map.map.origin.posX, map.map.origin.posZ) : null;
        this.under = on == null ? null : floors[on.id];
        FastPlayer origin = map.map.origin;
        for (int d = 0; d < SIDES; d++) {
            arrives[map.start.id][d] = origin.motionX * DX[d] + origin.motionZ * DZ[d];
            if (on != null) {
                arrives[on.id][d] = arrives[map.start.id][d];
                under.fastest[d] = Math.max(under.fastest[d], arrives[on.id][d]);
            }
        }
        spread(on);
    }

    private void bounds(RouteChainMap.Node node) {
        double[] from = new double[SIDES];
        double[] to = new double[SIDES];
        double west = node.x;
        double east = node.x;
        double north = node.z;
        double south = node.z;
        if (node.stands()) {
            AABB at = map.place(node);
            west = at.min.x;
            east = at.max.x;
            north = at.min.z;
            south = at.max.z;
        } else if (node.ladder >= 0) {
            PlanLadder ladder = map.map.ladders[node.ladder];
            west = ladder.x;
            east = ladder.x + 1.0;
            north = ladder.z;
            south = ladder.z + 1.0;
        }
        for (int d = 0; d < SIDES; d++) {
            from[d] = Math.min(west * DX[d], east * DX[d]) + Math.min(north * DZ[d], south * DZ[d]);
            to[d] = Math.max(west * DX[d], east * DX[d]) + Math.max(north * DZ[d], south * DZ[d]);
        }
        low[node.id] = from;
        high[node.id] = to;
        arrives[node.id] = new double[SIDES];
        Arrays.fill(arrives[node.id], NEVER);
    }

    private void floors() {
        List<RouteChainMap.Node> left = new ArrayList<RouteChainMap.Node>();
        List<AABB> places = new ArrayList<AABB>();
        for (RouteChainMap.Node node : map.nodes) {
            if (node.stands()) {
                left.add(node);
            }
        }
        left.sort((a, b) -> Double.compare(low[a.id][0], low[b.id][0]));
        for (RouteChainMap.Node node : left) {
            places.add(map.place(node));
        }
        int[] root = new int[left.size()];
        for (int i = 0; i < root.length; i++) {
            root[i] = i;
        }
        for (int i = 0; i < root.length; i++) {
            RunGroup.check();
            AABB a = places.get(i);
            for (int j = i + 1; j < root.length && places.get(j).min.x <= a.max.x + TOUCHES; j++) {
                AABB b = places.get(j);
                boolean near = b.min.x <= a.max.x + TOUCHES && b.min.z <= a.max.z + TOUCHES && b.max.z >= a.min.z - TOUCHES && Math.abs(a.min.y - b.min.y) <= STEPS;
                if (near && !(map.map.surfaces[left.get(i).surface].perch && map.map.surfaces[left.get(j).surface].perch)) {
                    root[find(root, i)] = find(root, j);
                }
            }
        }
        Floor[] made = new Floor[root.length];
        for (int i = 0; i < root.length; i++) {
            int at = find(root, i);
            Floor floor = made[at] == null ? made[at] = new Floor() : made[at];
            join(floor, left.get(i));
        }
    }

    private void join(Floor floor, RouteChainMap.Node node) {
        floors[node.id] = floor;
        floor.tiles.add(node);
        double slip = map.map.surfaces[node.surface].slipperiness;
        floor.grip = Math.max(floor.grip, slip * PlanReach.DRAG);
        floor.push = Math.max(floor.push, map.map.effects.push(slip));
        floor.roofed |= roofed(node);
        floor.lowest = Math.min(floor.lowest, node.height);
        floor.highest = Math.max(floor.highest, node.height);
        for (int d = 0; d < SIDES; d++) {
            floor.low[d] = Math.min(floor.low[d], low[node.id][d]);
            floor.high[d] = Math.max(floor.high[d], high[node.id][d]);
        }
    }

    private boolean roofed(RouteChainMap.Node node) {
        PlanCells cells = node.cells;
        long[] free = map.map.free(node.height, node.height + WindowScene.BODY + 1.3);
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = cells.west; w <= cells.east; w++) {
                if ((cells.bits[cells.row(z) + w] & ~free[z * map.map.words + w]) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int find(int[] root, int i) {
        while (root[i] != i) {
            root[i] = root[root[i]];
            i = root[i];
        }
        return i;
    }

    private void spread(RouteChainMap.Node on) {
        ArrayDeque<RouteChainMap.Node> queue = new ArrayDeque<RouteChainMap.Node>();
        boolean[] waits = new boolean[map.nodes.size()];
        put(queue, waits, map.start);
        if (on != null) {
            floors[on.id].tiles.forEach(tile -> put(queue, waits, tile));
        }
        while (!queue.isEmpty()) {
            RunGroup.check();
            RouteChainMap.Node node = queue.poll();
            waits[node.id] = false;
            for (RouteChainMap.Hop hop : node.hops.values()) {
                double[] got = passes(hop);
                if (got == null || !gains(arrives[hop.to.id], got) || !hop.to.stands()) {
                    continue;
                }
                Floor floor = floors[hop.to.id];
                put(queue, waits, hop.to);
                if (gains(floor.fastest, got)) {
                    floor.tiles.forEach(tile -> put(queue, waits, tile));
                }
            }
        }
    }

    private static void put(ArrayDeque<RouteChainMap.Node> queue, boolean[] waits, RouteChainMap.Node node) {
        if (!waits[node.id]) {
            waits[node.id] = true;
            queue.add(node);
        }
    }

    private static boolean gains(double[] known, double[] got) {
        boolean more = false;
        for (int d = 0; d < SIDES; d++) {
            if (got[d] > known[d] + GAINS) {
                known[d] = got[d] + GAINS;
                more = true;
            }
        }
        return more;
    }

    private double[] passes(RouteChainMap.Hop hop) {
        RouteChainMap.Node from = hop.from;
        RouteChainMap.Node to = hop.to;
        double[] out = new double[SIDES];
        if (hop.swims || hop.bathed > 0) {
            Arrays.fill(out, OUT_OF_WATER);
            return out;
        }
        if (from == map.start ? map.map.start < 0 : !from.stands()) {
            Arrays.fill(out, from.stands() || from == map.start ? OUT_OF_WATER : OFF_LADDER);
            return out;
        }
        Floor floor = from == map.start ? under : floors[from.id];
        if (from.bounce > 0.0 || from.stands() && map.map.surfaces[from.surface].bouncy) {
            for (int d = 0; d < SIDES; d++) {
                out[d] = Math.max(GLIDES, Math.max(arrives[from.id][d], ground(floor, d, floor.fastest[d], from == map.start ? floor.high[d] : high[from.id][d])));
            }
            return out;
        }
        if (to.stands() && floors[to.id] == floor) {
            return self(floor, to);
        }
        int ticks = flight(to.height - (from == map.start ? map.map.surfaces[map.map.start].height : from.height), to.stands());
        if (ticks < 0) {
            Arrays.fill(out, OUT_OF_WATER);
            return out;
        }
        int least = floor.roofed || to.stands() && floors[to.id].roofed ? 1 : ticks;
        for (int d = 0; d < SIDES; d++) {
            double air = arrives[from.id][d];
            double run = ground(floor, d, floor.fastest[d], from == map.start ? floor.high[d] : high[from.id][d]);
            double gap = low[to.id][d] - high[from.id][d] - SPARE;
            double after = from == map.start ? 0.0 : 1.0;
            if (Math.max(travel(air, after * air / PlanReach.DRAG, floor, ticks), travel(run, run / floor.grip, floor, ticks)) < gap) {
                return null;
            }
            double room = high[to.id][d] - low[from.id][d] + SPARE;
            out[d] = Math.max(lands(air, after / PlanReach.DRAG, floor, ticks, room, true), lands(run, 1.0 / floor.grip, floor, ticks, room, true));
            out[d] = Math.max(out[d], Math.max(lands(air, after / PlanReach.DRAG, floor, least, room, true), lands(run, 1.0 / floor.grip, floor, least, room, true)));
            out[d] = Math.max(out[d], Math.max(lands(air, after / PlanReach.DRAG, floor, ticks, room, false), lands(run, 1.0 / floor.grip, floor, ticks, room, false)));
            out[d] = Math.max(out[d], Math.max(lands(air, after / PlanReach.DRAG, floor, 2, room, false), lands(run, 1.0 / floor.grip, floor, 2, room, false)));
        }
        return out;
    }

    private double[] self(Floor floor, RouteChainMap.Node to) {
        double[] out = new double[SIDES];
        for (int d = 0; d < SIDES; d++) {
            out[d] = around(floor, d, floor.fastest[d], high[to.id][d]);
        }
        return out;
    }

    private double around(Floor floor, int d, double fastest, double edge) {
        int level = flight(0.0, true);
        int up = Math.max(1, flight(Math.min(1.0, floor.highest - floor.lowest), true));
        double room = edge - floor.low[d] + SPARE;
        double whole = floor.high[d] - floor.low[d] + SPARE;
        double at = NEVER;
        double best = NEVER;
        for (int i = 0; i < SELF_ROUNDS; i++) {
            double air = Math.max(fastest, at);
            double run = ground(floor, d, air, floor.high[d]);
            for (int ticks : new int[]{level, up, floor.roofed ? 1 : level}) {
                at = Math.max(at, Math.max(lands(air, 1.0 / PlanReach.DRAG, floor, ticks, whole, true), lands(run, 1.0 / floor.grip, floor, ticks, whole, true)));
                best = Math.max(best, Math.max(lands(air, 1.0 / PlanReach.DRAG, floor, ticks, room, true), lands(run, 1.0 / floor.grip, floor, ticks, room, true)));
            }
        }
        return best;
    }

    private static double ground(Floor floor, int d, double fastest, double edge) {
        double room = edge - floor.low[d];
        double speed = 0.0;
        double gone = 0.0;
        for (int i = 0; i < MOST_RUN && gone <= room; i++) {
            double move = speed + floor.push;
            gone += move;
            speed = move * floor.grip;
        }
        return Math.max(speed, floor.grip * (fastest + floor.push));
    }

    private static double travel(double motion, double before, Floor floor, int ticks) {
        if (motion == NEVER) {
            return NEVER;
        }
        double gone = before;
        double speed = motion;
        for (int i = 1; i < ticks; i++) {
            double move = speed + (i == 1 ? floor.push + PlanReach.SPRINT_JUMP : PlanReach.AIR_PUSH);
            gone += move;
            speed = move * (i == 1 ? floor.grip : PlanReach.DRAG);
        }
        return gone;
    }

    private static double lands(double motion, double before, Floor floor, int ticks, double room, boolean jumps) {
        if (motion == NEVER) {
            return NEVER;
        }
        double leap = jumps ? floor.push + PlanReach.SPRINT_JUMP : PlanReach.AIR_PUSH;
        double gone = before * motion;
        double speed = motion;
        for (int i = 1; i < ticks; i++) {
            double move = speed + (i == 1 ? leap : PlanReach.AIR_PUSH);
            gone += move;
            speed = move * (i == 1 && jumps ? floor.grip : PlanReach.DRAG);
        }
        double over = gone - room;
        if (over > 0.0) {
            double keeps = 1.0;
            double[] sums = new double[ticks + 1];
            double[] ends = new double[ticks + 1];
            double sum = 0.0;
            for (int i = ticks - 1; i >= 1; i--) {
                double grip = i == 1 && jumps ? floor.grip : PlanReach.DRAG;
                sum = 1.0 + grip * sum;
                keeps *= grip;
                sums[i] = sum;
                ends[i] = keeps;
            }
            double cut = Math.min(over, (motion + BACKWARD) * (before + sum));
            over -= cut;
            speed -= cut / (before + sum) * keeps;
            for (int i = 1; i < ticks && over > 0.0; i++) {
                cut = Math.min(over, 2.0 * (i == 1 ? leap : PlanReach.AIR_PUSH) * sums[i]);
                over -= cut;
                speed -= cut / sums[i] * ends[i];
            }
            if (over > 0.0) {
                return -BACKWARD;
            }
        }
        return PlanReach.DRAG * (speed + PlanReach.AIR_PUSH);
    }

    private int flight(double up, boolean stands) {
        double y = 0.0;
        double speed = jump;
        for (int tick = 1; tick < LONGEST; tick++) {
            y += speed;
            speed = PlanReach.settled(PlanReach.falling(speed));
            if (speed < 0.0 && y + speed <= up + (stands ? 1.0e-9 : -0.5)) {
                return y < up - (stands ? 1.0e-9 : 0.5) ? -1 : tick + 1 + (stands ? 0 : 1);
            }
        }
        return LONGEST;
    }

    boolean tooFar(RouteChainMap.Hop hop) {
        return passes(hop) == null;
    }

    int cut() {
        for (RouteChainMap.Node node : map.nodes) {
            for (RouteChainMap.Hop hop : new ArrayList<RouteChainMap.Hop>(node.hops.values())) {
                if (reached(node) && tooFar(hop)) {
                    node.hops.remove(hop.to);
                    hop.to.back.remove(node);
                    cuts.add(hop);
                    gone.add(key(node, hop.to));
                }
            }
        }
        return cuts.size();
    }

    void back() {
        for (RouteChainMap.Hop hop : cuts) {
            hop.from.hops.put(hop.to, hop);
            hop.to.back.put(hop.from, hop);
        }
        cuts.clear();
        gone.clear();
    }

    private static long key(RouteChainMap.Node from, RouteChainMap.Node to) {
        return (long) from.id << 32 | to.id;
    }

    private boolean reached(RouteChainMap.Node node) {
        return node == map.start || node.stands() && arrives[node.id][0] > NEVER;
    }

    double speed(RouteChainMap.Node node, int side) {
        return arrives[node.id][side];
    }

    boolean within(FastPlayer player, RouteChainMap.Node on, RouteChainMap.Node at) {
        RouteChainMap.Node from = map.nodes.get(on.id);
        RouteChainMap.Node to = map.nodes.get(at.id);
        Floor floor = floors[from.id];
        if (!player.onGround || floor == null || on.bounce > 0.0 || map.map.surfaces[from.surface].bouncy || !to.stands() && to.ladder < 0 || floors[to.id] == floor) {
            return true;
        }
        double[] motion = new double[SIDES];
        for (int d = 0; d < SIDES; d++) {
            motion[d] = player.motionX * DX[d] + player.motionZ * DZ[d];
        }
        boolean direct = false;
        for (RouteChainMap.Node tile : floor.tiles) {
            RouteChainMap.Hop hop = tile.hops.get(to);
            if (hop != null && (hop.swims || hop.bathed > 0 || reaches(player, motion, floor, tile, tile == from, to))) {
                return true;
            }
            direct |= hop != null || gone.contains(key(tile, to));
        }
        return !direct;
    }

    private boolean reaches(FastPlayer player, double[] motion, Floor floor, RouteChainMap.Node tile, boolean own, RouteChainMap.Node to) {
        int ticks = flight(to.height - tile.height, to.stands());
        if (ticks < 0) {
            return true;
        }
        boolean straight = own;
        boolean later = true;
        for (int d = 0; d < SIDES && (straight || later); d++) {
            double aim = low[to.id][d] - SPARE;
            straight &= travel(motion[d], 0.0, floor, ticks) >= aim - player.posX * DX[d] - player.posZ * DZ[d];
            double run = ground(floor, d, Math.max(motion[d], around(floor, d, motion[d], floor.high[d])), high[tile.id][d]);
            double air = around(floor, d, motion[d], high[tile.id][d]);
            later &= Math.max(travel(run, run / floor.grip, floor, ticks), travel(air, air / PlanReach.DRAG, floor, ticks)) >= aim - high[tile.id][d];
        }
        return straight || later;
    }
}
