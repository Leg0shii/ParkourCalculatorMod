package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class ExactWorldsModes {

    interface Press {
        int[] button();

        int ticks();

        FastWorld opened(FastWorld world);

        FastWorld used(FastWorld world);
    }

    static final int SHIFT = 7;
    static final int GAIT = (1 << SHIFT) - 1;
    private static final int LARGEST = 1 << 30 - SHIFT;
    private static final double ARM = 5.1;
    private static final double EYE_LOW = 1.5;
    private static final double EYE_HIGH = 1.63;
    private static final double RIM = 1.31;
    private static final double FINE = 100.0;
    private static final int UNTOUCHED = 0;
    private static final int USED = 1;
    private static final int OPEN = 2;

    private final FastWorld[] plain;
    private final Press[] presses;
    private final boolean[] stays;
    private final int[] units;
    private final int[] offsets;
    private final boolean[] rough;
    private final int never;
    volatile int width;
    private ProofReach reach;
    private int horizon;
    private int[] last;
    private double[][] zones;
    private final Map<Integer, FastWorld[]> seen = new ConcurrentHashMap<Integer, FastWorld[]>();
    private final Map<Integer, double[]> ways = new ConcurrentHashMap<Integer, double[]>();
    private final Map<Integer, FastWorld[]> lines = new ConcurrentHashMap<Integer, FastWorld[]>();

    ExactWorldsModes(FastWorld[] timeline, FastWorld world, List<Press> presses, int horizon) {
        this.presses = presses.toArray(new Press[0]);
        plain = new FastWorld[horizon + 2];
        for (int t = 0; t < plain.length; t++) plain[t] = ExactWorlds.at(timeline, world, t);
        never = horizon + 1;
        width = never + 1;
        offsets = new int[this.presses.length];
        for (int i = 0; i < offsets.length; i++) offsets[i] = Math.min(never, this.presses[i].ticks());
        rough = new boolean[this.presses.length];
        for (int i = rough.length - 1; i >= 0 && size(rough.length) > LARGEST; i--) rough[i] = true;
        if (size(rough.length) > LARGEST) throw new IllegalArgumentException("too many buttons: " + this.presses.length);
        units = new int[this.presses.length + 1];
        for (int i = 0; i < units.length; i++) units[i] = (int) size(i);
        stays = new boolean[this.presses.length];
        for (int i = 0; i < stays.length; i++) for (FastWorld w : ExactWorlds.distinct(plain, world, null, horizon + 1)) stays[i] |= this.presses[i].used(w) != w;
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
        int t = Math.min(tick, plain.length - 1);
        int shape = 0;
        for (int i = presses.length - 1; i >= 0; i--) shape = shape * 3 + Math.min(digit(mode, i), OPEN);
        return lines.computeIfAbsent(shape, this::build)[t];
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
        FastWorld[][] out = new FastWorld[2 * presses.length][];
        for (int i = 0; i < presses.length; i++) {
            out[2 * i] = line(OPEN * units[i]);
            out[2 * i + 1] = line(USED * units[i]);
        }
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
        if (mode == 0) return 0;
        int out = mode;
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
        double[][] found = new double[presses.length][];
        int[] back = new int[presses.length];
        for (int i = 0; i < presses.length; i++) {
            found[i] = zone(presses[i], region);
            double x = Math.max(0.0, Math.max(found[i][0] - goal.maxX, goal.minX - found[i][2]));
            double z = Math.max(0.0, Math.max(found[i][1] - goal.maxZ, goal.minZ - found[i][3]));
            back[i] = horizon - ticks(Math.hypot(x, z), fastest);
        }
        last = back;
        zones = found;
    }

    private double[] zone(Press press, double[] region) {
        double[] out = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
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
                        out[0] = Math.min(out[0], x - RIM);
                        out[1] = Math.min(out[1], z - RIM);
                        out[2] = Math.max(out[2], x + 1 + RIM);
                        out[3] = Math.max(out[3], z + 1 + RIM);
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
        for (int i = 0; i < presses.length; i++) {
            int digit = digit(out, i);
            if (digit == UNTOUCHED) continue;
            int next = digit;
            if (last[i] < first[i]) next = UNTOUCHED;
            else if (digit >= OPEN && soonest(i, digit) > last[i]) next = open(i, never);
            else if (digit >= OPEN && latest(i, digit) <= first[i]) next = stays[i] ? USED : UNTOUCHED;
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
            if (!reaches(node, presses[i].button())) continue;
            int digit = open(i, node.tick + presses[i].ticks());
            for (int k = out.size() - 1; k >= 0; k--) if (digit(out.get(k), i) < OPEN) out.add(with(out.get(k), i, digit));
        }
        if (zones == null) return all(out);
        int[] first = new int[presses.length];
        for (int i = 0; i < first.length; i++) first[i] = first(node, zones[i]);
        Set<Integer> kept = new LinkedHashSet<Integer>();
        for (int mode : out) kept.add(settled(mode, first));
        return all(kept);
    }

    private static int[] all(Collection<Integer> modes) {
        int[] out = new int[modes.size()];
        int n = 0;
        for (int mode : modes) out[n++] = mode;
        return out;
    }

    private static boolean reaches(ProofNode node, int[] button) {
        double dx = gap(-node.set.support(-1, 0, 0), node.set.support(1, 0, 0), button[0]);
        double dy = gap(node.low + EYE_LOW, node.high + EYE_HIGH, button[1]);
        double dz = gap(-node.set.support(0, -1, 0), node.set.support(0, 1, 0), button[2]);
        return dx * dx + dy * dy + dz * dz <= ARM * ARM;
    }

    private static double gap(double low, double high, int block) {
        return Math.max(0.0, Math.max(block - high, low - (block + 1)));
    }
}
