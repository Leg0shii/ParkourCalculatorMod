package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

final class ExactWorldsModes implements Cloneable {

    interface Press {
        int[] button();

        int ticks();

        FastWorld opened(FastWorld world);

        FastWorld used(FastWorld world);

        default double[][] places(double minX, double minFeet, double minZ, double maxX, double maxFeet, double maxZ) {
            return new double[][] {{minX, maxX, minZ, maxZ}};
        }

        default double[] target() {
            return null;
        }

        default double[] views(double[] place, double[] room, double feet, double middle) {
            return null;
        }
    }

    static final int SHIFT = 11;
    static final int GAIT = (1 << SHIFT) - 1;
    private static final int LARGEST = 1 << 30 - SHIFT;
    private static final int LARGEST_BESIDE_HANDS = 1 << 10;
    private static final int MOST_HANDS = 5;
    private static final int SPARE_SETS = 150;
    private static final int ROOM = 12;
    private static final double FAST_FALL = 4.0;
    private static final double PUSH = 1.0;
    private static final double RISE = 1.6;
    private static final double BELOW = 2.0;
    private static final double UNDER = 1.01;
    private static final double LOOSE = 1.0e-9;
    private static final double ABOVE = 2.5;
    private static final double ARM = 5.1;
    private static final double EYE_LOW = 1.2;
    private static final double WIDE_LOOK = 0.25;
    private static final double FINE_LOOK = 0.03;
    private static final double MOST_LOOK = 20.0;
    private static final double STRIP = 0.05;
    private static final double RIM_LOOK = 1.0e-3;
    private static final int RIM_LOOKS = 200;
    private static final double EYE_HIGH = 1.63;
    private static final double RIM = 1.31;
    private static final double STEP = 0.61;
    private static final double BODY = 1.9;
    private static final double TALL = 1.6;
    private static final boolean TIMED = !"false".equals(System.getProperty("pkc.press.timed"));
    private static final boolean SETTLES = !"false".equals(System.getProperty("pkc.press.settles"));
    private static final double FINE = 100.0;
    private static final double[][] NOWHERE = {};
    private static final int UNTOUCHED = 0;
    private static final int USED = 1;
    private static final int OPEN = 2;

    private final FastWorld[] plain;
    private final Press[] presses;
    private final int[][] hands;
    private final Map<List<Integer>, Integer> known = new HashMap<List<Integer>, Integer>();
    private final List<List<Integer>> sets = new CopyOnWriteArrayList<List<Integer>>();
    private final Map<Long, FastWorld[]> turned = new ConcurrentHashMap<Long, FastWorld[]>();
    private final boolean[] stays;
    private final int[] units;
    private final int[] offsets;
    private final boolean[] rough;
    private final int never;
    volatile int width;
    private volatile int rounds;
    private final Map<String, Integer> patterns = new HashMap<String, Integer>();
    private ProofReach reach;
    private int horizon;
    private int[] last;
    private double[][] zones;
    private final List<List<double[]>> cells = new ArrayList<List<double[]>>();
    private int[] early;
    private volatile boolean[][] busy;
    private final Map<Integer, FastWorld[]> seen = new ConcurrentHashMap<Integer, FastWorld[]>();
    private final Map<Integer, double[]> ways = new ConcurrentHashMap<Integer, double[]>();
    private final Map<Integer, FastWorld[]> lines = new ConcurrentHashMap<Integer, FastWorld[]>();

    ExactWorldsModes(FastWorld[] timeline, FastWorld world, List<Press> presses, int horizon) {
        this(timeline, world, presses, Collections.<int[]>emptyList(), horizon);
    }

    ExactWorldsModes(FastWorld[] timeline, FastWorld world, List<Press> presses, List<int[]> hands, int horizon) {
        this.presses = presses.toArray(new Press[0]);
        this.hands = hands.toArray(new int[0][]);
        int largest = hands.isEmpty() ? LARGEST : LARGEST_BESIDE_HANDS;
        plain = new FastWorld[horizon + 2];
        for (int t = 0; t < plain.length; t++) plain[t] = ExactWorlds.at(timeline, world, t);
        never = horizon + 1;
        width = never + 1;
        offsets = new int[this.presses.length];
        for (int i = 0; i < offsets.length; i++) offsets[i] = Math.min(never, this.presses[i].ticks());
        rough = new boolean[this.presses.length];
        for (int i = rough.length - 1; i >= 0 && size(rough.length) > largest; i--) rough[i] = true;
        if (size(rough.length) > largest) throw new IllegalArgumentException("too many buttons: " + this.presses.length);
        units = new int[this.presses.length + 1];
        for (int i = 0; i < units.length; i++) units[i] = (int) size(i);
        stays = new boolean[this.presses.length];
        for (int i = 0; i < stays.length; i++) for (FastWorld w : ExactWorlds.distinct(plain, world, null, horizon + 1)) stays[i] |= this.presses[i].used(w) != w;
    }

    String describe() {
        StringBuilder out = new StringBuilder().append(presses.length);
        for (int i = 0; i < presses.length; i++) {
            int[] at = presses[i].button();
            out.append(" button ").append(at[0]).append(',').append(at[1]).append(',').append(at[2]).append(" ticks ").append(presses[i].ticks()).append(stays[i] ? " stays" : "").append(rough[i] ? " rough" : "");
        }
        return out.append(" hands ").append(hands()).toString();
    }

    List<List<Integer>> turned() {
        return new ArrayList<List<Integer>>(sets);
    }

    int renamed(int gait, List<List<Integer>> turned) {
        int presses = units[units.length - 1];
        int mode = gait >> SHIFT;
        return mode < presses ? gait : gait(gait, mode % presses + presses * (1 + number(turned.get(mode / presses - 1))));
    }

    String hands() {
        StringBuilder out = new StringBuilder().append(hands.length);
        for (int[] at : hands) out.append(" ").append(at[0]).append(",").append(at[1]).append(",").append(at[2]);
        return out.toString();
    }

    private double size(int many) {
        double out = 1.0;
        for (int i = 0; i < many; i++) out *= OPEN + 1 + (rough[i] ? 0 : never - offsets[i]);
        return out;
    }

    static int mode(ProofNode node) {
        return node.gait >> SHIFT;
    }

    static int gait(int gait, int mode) {
        return gait & GAIT | mode << SHIFT;
    }

    FastWorld at(int mode, int tick) {
        int presses = units[units.length - 1];
        return mode < presses ? pressed(mode, tick) : turned(mode % presses, mode / presses - 1, Math.min(tick, plain.length - 1));
    }

    private FastWorld turned(int mode, int set, int tick) {
        return turned.computeIfAbsent((long) set << 32 | shape(mode), k -> {
            Map<FastWorld, FastWorld> made = new IdentityHashMap<FastWorld, FastWorld>();
            FastWorld[] out = new FastWorld[plain.length];
            for (int t = 0; t < out.length; t++) out[t] = made.computeIfAbsent(pressed(mode, t), w -> around(w, sets.get(set)));
            return out;
        })[tick];
    }

    private FastWorld around(FastWorld world, List<Integer> which) {
        int[] box = box(which);
        FastWorld out = new FastWorld(box[0], box[1], box[2], box[3], box[4], box[5]).play(world.rules());
        for (int x = box[0]; x <= box[3]; x++) {
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind != BlockKind.EMPTY) out.set(x, y, z, kind);
                }
            }
        }
        for (int i : which) out = PressedBlocks.turned(out, hands[i]);
        return out;
    }

    private int[] box(List<Integer> which) {
        int[] out = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i : which) {
            for (int axis = 0; axis < 3; axis++) {
                out[axis] = Math.min(out[axis], hands[i][axis] - ROOM);
                out[axis + 3] = Math.max(out[axis + 3], hands[i][axis] + ROOM);
            }
        }
        return out;
    }

    private int shape(int mode) {
        int shape = 0;
        for (int i = presses.length - 1; i >= 0; i--) shape = shape * 3 + Math.min(digit(mode, i), OPEN);
        return shape;
    }

    private FastWorld pressed(int mode, int tick) {
        int t = Math.min(tick, plain.length - 1);
        return lines.computeIfAbsent(shape(mode), this::build)[t];
    }

    FastWorld[] worlds(ProofNode node) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        for (int mode : from(node)) {
            FastWorld world = at(mode, node.tick);
            boolean known = false;
            for (FastWorld w : out) known |= w == world;
            if (!known) out.add(world);
        }
        return out.toArray(new FastWorld[0]);
    }

    FastWorld[] every(int tick) {
        return seen.computeIfAbsent(tick, t -> {
            List<FastWorld> out = new ArrayList<FastWorld>();
            int shapes = 1;
            for (int i = 0; i < presses.length; i++) shapes *= 3;
            for (int shape = 0; shape < shapes; shape++) {
                FastWorld world = lines.computeIfAbsent(shape, this::build)[Math.min(t, plain.length - 1)];
                boolean known = false;
                for (FastWorld w : out) known |= w == world;
                if (!known) out.add(world);
            }
            return out.toArray(new FastWorld[0]);
        });
    }

    private FastWorld[] build(int shape) {
        Map<FastWorld, FastWorld> made = new IdentityHashMap<FastWorld, FastWorld>();
        FastWorld[] out = new FastWorld[plain.length];
        for (int t = 0; t < out.length; t++) {
            FastWorld w = made.get(plain[t]);
            if (w == null) {
                w = plain[t];
                int rest = shape;
                for (Press press : presses) {
                    int state = rest % 3;
                    rest /= 3;
                    if (state == OPEN) w = press.opened(w);
                    if (state == USED) w = press.used(w);
                }
                made.put(plain[t], w);
            }
            out[t] = w;
        }
        return out;
    }

    FastWorld[][] others() {
        FastWorld[][] out = new FastWorld[2 * presses.length + (hands.length > 0 ? 1 : 0)][];
        for (int i = 0; i < presses.length; i++) {
            out[2 * i] = line(OPEN * units[i]);
            out[2 * i + 1] = line(USED * units[i]);
        }
        if (hands.length > 0) {
            Map<FastWorld, FastWorld> made = new IdentityHashMap<FastWorld, FastWorld>();
            FastWorld[] all = new FastWorld[plain.length];
            for (int t = 0; t < all.length; t++) all[t] = made.computeIfAbsent(plain[t], this::allTurned);
            out[2 * presses.length] = all;
        }
        return out;
    }

    private FastWorld allTurned(FastWorld world) {
        FastWorld out = world;
        for (int[] at : hands) out = PressedBlocks.turned(out, at);
        return out;
    }

    private FastWorld[] line(int mode) {
        FastWorld[] out = new FastWorld[plain.length];
        for (int t = 0; t < out.length; t++) out[t] = at(mode, t);
        return out;
    }

    private int digit(int mode, int i) {
        return mode / units[i] % (units[i + 1] / units[i]);
    }

    private int with(int mode, int i, int digit) {
        return mode + (digit - digit(mode, i)) * units[i];
    }

    private int open(int i, int closing) {
        return rough[i] ? OPEN : OPEN + (Math.min(never, closing) - offsets[i]) / width;
    }

    private int soonest(int i, int digit) {
        return offsets[i] + (rough[i] ? 0 : (digit - OPEN) * width);
    }

    private int latest(int i, int digit) {
        return rough[i] ? never + 1 : soonest(i, digit) + width - 1;
    }

    int closed(int mode, int tick) {
        int out = mode % units[units.length - 1];
        if (out == 0) return 0;
        for (int i = 0; i < presses.length; i++) {
            int digit = digit(out, i);
            if (digit >= OPEN && latest(i, digit) <= tick) out = with(out, i, stays[i] ? USED : UNTOUCHED);
        }
        return out;
    }

    void prepare(double[] region, ProofReach reach, ProofSearch.Goal goal, double fastest, int horizon) {
        this.horizon = horizon;
        this.reach = reach;
        ways.clear();
        cells.clear();
        double[][] found = new double[presses.length][];
        int[] back = new int[presses.length];
        for (int i = 0; i < presses.length; i++) {
            List<double[]> moving = new ArrayList<double[]>();
            found[i] = zone(presses[i], region, moving);
            cells.add(moving);
            double x = Math.max(0.0, Math.max(found[i][0] - goal.maxX, goal.minX - found[i][2]));
            double z = Math.max(0.0, Math.max(found[i][1] - goal.maxZ, goal.minZ - found[i][3]));
            back[i] = horizon - ticks(Math.hypot(x, z), fastest);
        }
        last = back;
        early = new int[presses.length];
        busy = null;
        zones = found;
    }

    void between(ProofMap map, FastPlayer start, double fastest) {
        if (!TIMED || map == null || zones == null) return;
        for (int i = 0; i < presses.length; i++) {
            double[] zone = zones[i];
            if (zone[0] > zone[2]) continue;
            int there = zone[4] - BODY > map.apex ? ProofMap.NEVER : ticks(gap(zone, start.posX, start.posX, start.posZ, start.posZ), fastest);
            int home = ProofMap.NEVER;
            for (ProofMap.Pad p : map.useful()) {
                int way = ticks(gap(zone, p.x0, p.x1, p.z0, p.z1) - map.past(), fastest);
                if (p.slime || zone[4] - BODY <= p.high + map.effects.apex + STEP) there = Math.min(there, p.fromStart + way);
                if (p.low - map.effects.apex - STEP <= zone[5] + TALL) home = Math.min(home, way + p.toGoal);
            }
            early[i] = Math.max(0, there - 2);
            last[i] = Math.min(last[i], horizon - home + 1);
        }
    }

    ExactWorldsModes near(List<List<ProofSearch.Entry>> kept) {
        try {
            ExactWorldsModes out = (ExactWorldsModes) clone();
            if (early != null) out.early = early.clone();
            if (last != null) out.last = last.clone();
            out.meet(kept);
            return out;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    void meet(List<List<ProofSearch.Entry>> kept) {
        if (!TIMED || zones == null) return;
        boolean[][] met = new boolean[presses.length][never + 1];
        for (List<ProofSearch.Entry> layer : kept) {
            for (ProofSearch.Entry e : layer) {
                double low = e.low - Math.max(0.0, -e.slow()) - UNDER;
                double high = e.high + Math.max(e.node.ground ? RISE : STEP, e.fast()) + BODY;
                for (int i = 0; i < presses.length; i++) {
                    int tick = e.node.tick;
                    if (tick > never || met[i][tick] || zones[i][0] > zones[i][2]) continue;
                    boolean near = false;
                    for (double[] cell : cells.get(i)) near = near || low <= cell[5] + TALL && high >= cell[4] && touches(e.node, cell);
                    met[i][tick] = near;
                }
            }
        }
        for (int i = 0; i < presses.length; i++) {
            int first = 0;
            int end = never;
            while (first < never && !met[i][first]) first++;
            while (end >= 0 && !met[i][end]) end--;
            early[i] = Math.max(early[i], first);
            last[i] = Math.min(last[i], end);
        }
        busy = met;
        synchronized (patterns) {
            String now = Arrays.toString(early) + Arrays.toString(last) + Arrays.deepToString(met);
            Integer had = patterns.get(now);
            if (had == null) patterns.put(now, had = patterns.size() + 1);
            rounds = had;
        }
    }

    private boolean touches(ProofNode node, double[] cell) {
        ProofSet set = node.set;
        double slim = RIM - 1.0;
        return cell[0] + 1.0 - set.support(1, 0, 0) <= way(set, 1, 0) - slim && -set.support(-1, 0, 0) - cell[2] + 1.0 <= way(set, -1, 0) - slim
                && cell[1] + 1.0 - set.support(0, 1, 0) <= way(set, 0, 1) - slim && -set.support(0, -1, 0) - cell[3] + 1.0 <= way(set, 0, -1) - slim;
    }

    int stamp() {
        return rounds * 1000 + width;
    }

    String times() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < presses.length; i++) {
            out.append(' ').append(early[i]).append("..").append(last[i]);
            for (int t = early[i]; busy != null && t < last[i]; t++) if (busy[i][t] != busy[i][t + 1]) out.append(busy[i][t] ? "-" : "+").append(t + 1);
            for (double[] cell : cells.get(i)) if (last[i] >= early[i]) out.append(' ').append(Math.round(cell[0] + RIM)).append(',').append((int) cell[4]).append(',').append(Math.round(cell[1] + RIM));
        }
        return out.toString();
    }

    private static double gap(double[] zone, double minX, double maxX, double minZ, double maxZ) {
        double x = Math.max(0.0, Math.max(zone[0] - maxX, minX - zone[2]));
        double z = Math.max(0.0, Math.max(zone[1] - maxZ, minZ - zone[3]));
        return Math.hypot(x, z);
    }

    private double[] zone(Press press, double[] region, List<double[]> moving) {
        double[] out = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        Map<FastWorld, FastWorld> seen = new IdentityHashMap<FastWorld, FastWorld>();
        for (FastWorld shut : plain) {
            if (seen.put(shut, shut) != null) continue;
            FastWorld open = press.opened(shut);
            FastWorld used = press.used(shut);
            for (int x = (int) Math.floor(region[0]); x <= region[3]; x++) {
                for (int z = (int) Math.floor(region[2]); z <= region[5]; z++) {
                    for (int y = (int) Math.floor(region[1]) - 2; y <= region[4] + 2; y++) {
                        BlockKind kind = shut.at(x, y, z);
                        if (same(kind, open.at(x, y, z)) && same(kind, used.at(x, y, z))) continue;
                        double[] cell = {x - RIM, z - RIM, x + 1 + RIM, z + 1 + RIM, y, y};
                        moving.add(cell);
                        for (int side = 0; side < 6; side++) out[side] = side < 2 || side == 4 ? Math.min(out[side], cell[side]) : Math.max(out[side], cell[side]);
                    }
                }
            }
        }
        return out;
    }

    private static boolean same(BlockKind a, BlockKind b) {
        if (a == b || a.equals(b)) return true;
        return a.boxCount == 0 && b.boxCount == 0 && a.id.endsWith("_button") && b.id.endsWith("_button");
    }

    private int ticks(double gap, double speed) {
        double[] way = ways.computeIfAbsent((int) Math.ceil(Math.max(0.0, speed) * FINE), k -> {
            double[] out = new double[horizon + 2];
            for (int n = 0; n < out.length; n++) out[n] = reach.farthest(n, k / FINE);
            return out;
        });
        int n = 1;
        while (n < way.length && way[n] < gap) n++;
        return n;
    }

    private int first(ProofNode node, double[] zone) {
        ProofSet set = node.set;
        int out = 1;
        double east = zone[0] - set.support(1, 0, 0);
        double west = -set.support(-1, 0, 0) - zone[2];
        double south = zone[1] - set.support(0, 1, 0);
        double north = -set.support(0, -1, 0) - zone[3];
        if (east > 0.0) out = Math.max(out, ticks(east, set.supportSpeed(1, 0)));
        if (west > 0.0) out = Math.max(out, ticks(west, set.supportSpeed(-1, 0)));
        if (south > 0.0) out = Math.max(out, ticks(south, set.supportSpeed(0, 1)));
        if (north > 0.0) out = Math.max(out, ticks(north, set.supportSpeed(0, -1)));
        return node.tick + out - 1;
    }

    private int settled(int mode, int[] first) {
        int out = mode;
        for (int i = 0; i < presses.length && SETTLES; i++) {
            int digit = digit(out, i);
            if (digit == UNTOUCHED) continue;
            int next = digit;
            if (last[i] < first[i]) next = UNTOUCHED;
            else if (digit >= OPEN && soonest(i, digit) > last[i]) next = open(i, never);
            else if (digit >= OPEN && latest(i, digit) <= first[i]) next = stays[i] ? USED : UNTOUCHED;
            else if (digit >= OPEN && busy != null && width == 1 && !rough[i]) {
                int tick = Math.min(never, soonest(i, digit)) - 1;
                while (tick >= first[i] && !busy[i][tick]) tick--;
                next = tick < first[i] ? stays[i] ? USED : UNTOUCHED : open(i, Math.max(offsets[i], tick + 1));
            }
            if (next != digit) out = with(out, i, next);
        }
        return out;
    }

    int[] from(ProofNode node) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(mode(node));
        for (int i = 0; i < presses.length; i++) {
            int digit = digit(mode(node), i);
            if (digit < OPEN || node.tick < Math.max(presses[i].ticks(), soonest(i, digit))) continue;
            for (int k = out.size() - 1; k >= 0; k--) out.add(with(out.get(k), i, stays[i] ? USED : UNTOUCHED));
        }
        for (int i = 0; i < presses.length; i++) {
            if (places(node, presses[i]).length == 0) continue;
            int digit = open(i, node.tick + presses[i].ticks());
            for (int k = out.size() - 1; k >= 0; k--) if (digit(out.get(k), i) < OPEN) out.add(with(out.get(k), i, digit));
        }
        if (zones == null) return all(node, out);
        int[] first = new int[presses.length];
        for (int i = 0; i < first.length; i++) first[i] = Math.max(early[i], first(node, zones[i]));
        Set<Integer> kept = new LinkedHashSet<Integer>();
        for (int mode : out) kept.add(settled(mode, first));
        return all(node, kept);
    }

    private int[] all(ProofNode node, Collection<Integer> modes) {
        List<Integer> near = near(node);
        int many = near.size() > MOST_HANDS ? 1 : 1 << near.size();
        int[] out = new int[modes.size() * many];
        int n = 0;
        for (int some = 0; some < many; some++) {
            List<Integer> which = new ArrayList<Integer>();
            for (int i = 0; i < near.size(); i++) if ((some >> i & 1) != 0) which.add(near.get(i));
            int set = which.isEmpty() ? 0 : units[units.length - 1] * (1 + number(which));
            for (int mode : modes) out[n++] = set + mode;
        }
        return out;
    }

    private int number(List<Integer> which) {
        synchronized (known) {
            Integer found = known.get(which);
            if (found != null) return found;
            sets.add(which);
            known.put(which, sets.size() - 1);
            return sets.size() - 1;
        }
    }

    boolean crowded(ProofNode node) {
        if (hands.length == 0) return false;
        List<Integer> near = near(node);
        if (near.size() > MOST_HANDS || sets.size() > LARGEST / units[units.length - 1] - SPARE_SETS) return true;
        double[] own = around(node);
        for (int i : near) {
            for (int axis = 0; axis < 3; axis++) if (own[axis] < hands[i][axis] - ROOM + 1 || own[axis + 3] > hands[i][axis] + ROOM) return true;
        }
        return false;
    }

    private List<Integer> near(ProofNode node) {
        if (hands.length == 0) return Collections.emptyList();
        double[] own = around(node);
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < hands.length; i++) {
            int[] at = hands[i];
            if (at[0] <= own[3] && at[0] + 1 >= own[0] && at[1] <= own[4] && at[1] + 2 >= own[1] && at[2] <= own[5] && at[2] + 1 >= own[2]) out.add(i);
        }
        return out;
    }

    private double[] around(ProofNode node) {
        ProofSet set = node.set;
        double fall = node.low < node.high ? FAST_FALL : Math.max(0.0, -node.vy);
        double rise = node.low < node.high ? FAST_FALL : Math.max(RISE, node.vy);
        return new double[] {
                -set.support(-1, 0, 0) - way(set, -1, 0), node.low - fall - BELOW, -set.support(0, -1, 0) - way(set, 0, -1),
                set.support(1, 0, 0) + way(set, 1, 0), node.high + rise + ABOVE, set.support(0, 1, 0) + way(set, 0, 1)};
    }

    private double way(ProofSet set, int x, int z) {
        double speed = Math.max(0.0, set.supportSpeed(x, z));
        return RIM - 1.0 + (reach == null ? speed + PUSH : reach.farthest(1, speed));
    }

    double[][] clicked(ProofNode node, int mode) {
        double[][] out = null;
        for (int i = 0; i < presses.length; i++) {
            if (digit(mode(node), i) >= OPEN || digit(mode, i) < OPEN) continue;
            double[][] own = places(node, presses[i]);
            out = out == null ? own : both(out, own);
        }
        return out;
    }

    double[] look(ProofNode node, ProofSet place, int mode, double[] seen) {
        int found = single(node, mode);
        if (found < 0) return null;
        double[] target = presses[found].target();
        double[] x = {target[0] - place.support(1, 0, 0), target[3] + place.support(-1, 0, 0)};
        double[] z = {target[2] - place.support(0, 1, 0), target[5] + place.support(0, -1, 0)};
        if (x[0] <= 0.0 && x[1] >= 0.0 && z[0] <= 0.0 && z[1] >= 0.0) return null;
        double middle = StrictMath.atan2(0.5 * (z[0] + z[1]), 0.5 * (x[0] + x[1]));
        if (seen != null && node.low == node.high && !(place instanceof ProofBox)) {
            double[] own = presses[found].views(seen, new double[] {-place.support(-1, 0, 0), place.support(1, 0, 0), -place.support(0, -1, 0), place.support(0, 1, 0)}, node.y, middle);
            if (own != null) return own;
        }
        double wide = 0.0;
        for (double a : x) for (double b : z) wide = Math.max(wide, Math.abs(Math.IEEEremainder(StrictMath.atan2(b, a) - middle, 2.0 * Math.PI)));
        return new double[] {middle, wide};
    }

    boolean clicked(int mode, int i, int[] clicks, int tick) {
        int digit = digit(mode % units[units.length - 1], i);
        int last = -1;
        for (int click : clicks) if (click <= tick) last = Math.max(last, click);
        if (last < 0) return digit == UNTOUCHED;
        return tick >= last + presses[i].ticks() || digit == open(i, last + presses[i].ticks());
    }

    boolean aimed(ProofNode node, int mode, FastPlayer at, float yaw) {
        FastWorld world = at(mode(node), node.tick);
        for (int i = 0; i < presses.length; i++) {
            if (digit(mode(node), i) >= OPEN || digit(mode, i) < OPEN || presses[i].target() == null) continue;
            if (Double.isNaN(ButtonRay.pitch(world, at, presses[i].button(), yaw, yaw))) return false;
        }
        return true;
    }

    double[] facing(ProofNode node, int mode, FastPlayer at, double[] rim) {
        int found = single(node, mode);
        if (found < 0) return null;
        FastWorld world = at(mode(node), node.tick);
        int[] button = presses[found].button();
        double[] target = presses[found].target();
        double middle = Math.toDegrees(Math.atan2(at.posX - 0.5 * (target[0] + target[3]), 0.5 * (target[2] + target[5]) - at.posZ));
        for (double step = WIDE_LOOK; step > FINE_LOOK; step *= 0.4) {
            double low = Double.NaN;
            double high = Double.NaN;
            for (double off = -MOST_LOOK; off <= MOST_LOOK; off += step) {
                if (!sees(world, at, button, middle + off)) continue;
                if (Double.isNaN(low)) low = middle + off;
                high = middle + off;
            }
            if (Double.isNaN(low)) continue;
            return new double[] {edge(world, at, button, low, -step), edge(world, at, button, high, step)};
        }
        if (rim == null) return null;
        double along = Math.toDegrees(Math.atan2(-rim[0], rim[1]));
        if (Math.abs(Math.IEEEremainder(along - middle, 360.0)) > 90.0) along += 180.0;
        for (int i = 0; i <= RIM_LOOKS; i++) {
            for (int side = -1; side <= 1; side += 2) {
                double yaw = along + side * i * RIM_LOOK;
                if (sees(world, at, button, yaw)) return new double[] {edge(world, at, button, yaw, -FINE_LOOK), edge(world, at, button, yaw, FINE_LOOK)};
            }
        }
        return null;
    }

    private int single(ProofNode node, int mode) {
        int found = -1;
        for (int i = 0; i < presses.length; i++) {
            if (digit(mode(node), i) >= OPEN || digit(mode, i) < OPEN) continue;
            if (found >= 0 || presses[i].target() == null) return -1;
            found = i;
        }
        return found;
    }

    void strip(ProofNode node, int mode, FastPlayer at, double yaw, double[] spot, double[] room) {
        int found = single(node, mode);
        if (found < 0) return;
        FastWorld world = at(mode(node), node.tick);
        double x = StrictMath.cos(Math.toRadians(yaw));
        double z = StrictMath.sin(Math.toRadians(yaw));
        for (int side = -1; side <= 1; side += 2) {
            double in = 0.0;
            double out = STRIP;
            for (int i = 0; i < 14; i++) {
                double half = i == 0 ? out : 0.5 * (in + out);
                at.posX = spot[0] + side * half * x;
                at.posZ = spot[1] + side * half * z;
                if (sees(world, at, presses[found].button(), yaw)) in = half;
                else out = half;
            }
            trim(room, 0, spot[0], side * x, in);
            trim(room, 1, spot[1], side * z, in);
        }
    }

    private static void trim(double[] room, int axis, double at, double towards, double left) {
        double way = left / Math.max(1.0e-9, 2.0 * Math.abs(towards));
        if (towards > 0.0) room[2 * axis + 1] = Math.min(room[2 * axis + 1], at + way);
        else room[2 * axis] = Math.max(room[2 * axis], at - way);
    }

    private static double edge(FastWorld world, FastPlayer at, int[] button, double seen, double step) {
        double in = seen;
        double out = seen + step;
        for (int i = 0; i < 9; i++) {
            double half = 0.5 * (in + out);
            if (sees(world, at, button, half)) in = half;
            else out = half;
        }
        return in;
    }

    private static boolean sees(FastWorld world, FastPlayer at, int[] button, double yaw) {
        return !Double.isNaN(ButtonRay.pitch(world, at, button, (float) yaw, (float) yaw));
    }

    private static boolean covers(double[] outer, double[] inner) {
        return outer.length == 4 && outer[0] <= inner[0] && outer[1] >= inner[1] && outer[2] <= inner[2] && outer[3] >= inner[3];
    }

    private static double[][] both(double[][] some, double[][] others) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] a : some) {
            for (double[] b : others) {
                double[] c = a.length > 4 && covers(b, a) ? a : b.length > 4 && covers(a, b) ? b : new double[] {Math.max(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.min(a[3], b[3])};
                if (c[0] <= c[1] && c[2] <= c[3]) out.add(c);
            }
        }
        return out.toArray(new double[0][]);
    }

    private static double[][] places(ProofNode node, Press press) {
        int[] button = press.button();
        double minX = -node.set.support(-1, 0, 0);
        double maxX = node.set.support(1, 0, 0);
        double minY = node.low + EYE_LOW;
        double maxY = node.high + EYE_HIGH;
        double minZ = -node.set.support(0, -1, 0);
        double maxZ = node.set.support(0, 1, 0);
        double dx = gap(minX, maxX, button[0]);
        double dy = gap(minY, maxY, button[1]);
        double dz = gap(minZ, maxZ, button[2]);
        if (dx * dx + dy * dy + dz * dz > ARM * ARM) return NOWHERE;
        return press.places(minX, node.low, minZ, maxX, node.set instanceof ProofBox ? node.high + LOOSE : node.high, maxZ);
    }

    private static double gap(double low, double high, int block) {
        return Math.max(0.0, Math.max(block - high, low - (block + 1)));
    }
}
