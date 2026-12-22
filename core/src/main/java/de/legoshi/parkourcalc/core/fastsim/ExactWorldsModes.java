package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ExactWorldsModes {

    interface Press {
        int[] button();

        int ticks();

        FastWorld opened(FastWorld world);

        FastWorld used(FastWorld world);
    }

    static final int SHIFT = 3;
    static final int GAIT = (1 << SHIFT) - 1;
    private static final int LARGEST = 1 << 28;
    private static final double ARM = 5.1;
    private static final double EYE_LOW = 1.5;
    private static final double EYE_HIGH = 1.63;
    private static final int UNTOUCHED = 0;
    private static final int USED = 1;
    private static final int OPEN = 2;

    private final FastWorld[] plain;
    private final Press[] presses;
    private final boolean[] stays;
    private final int base;
    private final int never;
    volatile int width;
    private final Map<Integer, FastWorld[]> lines = new ConcurrentHashMap<Integer, FastWorld[]>();

    ExactWorldsModes(FastWorld[] timeline, FastWorld world, List<Press> presses, int horizon) {
        this.presses = presses.toArray(new Press[0]);
        plain = new FastWorld[horizon + 2];
        for (int t = 0; t < plain.length; t++) plain[t] = ExactWorlds.at(timeline, world, t);
        never = horizon + 1;
        base = OPEN + never + 1;
        width = never + 1;
        double size = 1.0;
        for (int i = 0; i < this.presses.length; i++) size *= base;
        stays = new boolean[this.presses.length];
        for (int i = 0; i < stays.length; i++) for (FastWorld w : ExactWorlds.distinct(plain, world, null, horizon + 1)) stays[i] |= this.presses[i].used(w) != w;
        if (size > LARGEST) throw new IllegalArgumentException("too many buttons: " + this.presses.length);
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
        int unit = 1;
        for (int i = 0; i < presses.length; i++, unit *= base) {
            out[2 * i] = line(OPEN * unit);
            out[2 * i + 1] = line(USED * unit);
        }
        return out;
    }

    private FastWorld[] line(int mode) {
        FastWorld[] out = new FastWorld[plain.length];
        for (int t = 0; t < out.length; t++) out[t] = at(mode, t);
        return out;
    }

    private int digit(int mode, int i) {
        int rest = mode;
        for (int k = 0; k < i; k++) rest /= base;
        return rest % base;
    }

    private int with(int mode, int i, int digit) {
        int unit = 1;
        for (int k = 0; k < i; k++) unit *= base;
        return mode + (digit - digit(mode, i)) * unit;
    }

    private int soonest(int digit) {
        return (digit - OPEN) * width;
    }

    private int latest(int digit) {
        return soonest(digit) + width - 1;
    }

    int closed(int mode, int tick) {
        if (mode == 0) return 0;
        int out = mode;
        for (int i = 0; i < presses.length; i++) {
            int digit = digit(out, i);
            if (digit >= OPEN && latest(digit) <= tick) out = with(out, i, stays[i] ? USED : UNTOUCHED);
        }
        return out;
    }

    int[] from(ProofNode node) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(mode(node));
        for (int i = 0; i < presses.length; i++) {
            int digit = digit(mode(node), i);
            if (digit < OPEN || node.tick < Math.max(presses[i].ticks(), soonest(digit))) continue;
            for (int k = out.size() - 1; k >= 0; k--) out.add(with(out.get(k), i, stays[i] ? USED : UNTOUCHED));
        }
        int kept = out.size();
        for (int i = 0; i < presses.length; i++) {
            if (!reaches(node, presses[i].button())) continue;
            int digit = OPEN + Math.min(never, node.tick + presses[i].ticks()) / width;
            for (int k = 0; k < kept; k++) if (digit(out.get(k), i) < OPEN) out.add(with(out.get(k), i, digit));
        }
        int[] all = new int[out.size()];
        for (int k = 0; k < all.length; k++) all[k] = out.get(k);
        return all;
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
