package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;

final class PlanFollow {
    private static final int SLOTS = 1024;
    private static final int KEYS = 5;

    private final WindowRollout rollout;
    private final int[] slots = new int[SLOTS];
    private final int[] filled = new int[SLOTS];
    private final long[] key = new long[KEYS];

    private WindowRollout.Mark[] now = new WindowRollout.Mark[0];
    private WindowRollout.Mark[] next = new WindowRollout.Mark[0];
    private double[] offs = new double[0];
    private double[] kept = new double[0];
    private double[] heading = new double[0];
    private int[] from = new int[0];
    private int[] order = new int[0];
    private long[] keys = new long[0];
    private int[][] parents = new int[0][];
    private double[][] headings = new double[0][];
    private int found;

    PlanFollow(WindowRollout rollout) {
        this.rollout = rollout;
    }

    int run(PlanCandidate c, double[] first, int width, int turns) {
        room(width, turns);
        rollout.begin(c.plan);
        rollout.mark(now[0]);
        kept[0] = 0.0;
        int count = 1;
        for (int t = 0; t < c.ticks && count > 0; t++) {
            found = 0;
            for (int i = 0; i < count; i++) {
                for (int k = 0; k < turns; k++) {
                    double wish = first[t] + k * 360.0 / turns;
                    rollout.resume(now[i]);
                    if (rollout.step(c.plan, wish)) {
                        FastPlayer p = rollout.player();
                        add(p, i, wish, kept[i] + off(c, p, t + 1));
                    }
                }
            }
            for (int i = 0; i < found; i++) {
                slots[filled[i]] = 0;
            }
            count = choose(width);
            for (int i = 0; i < count; i++) {
                int chosen = order[i];
                parents[t][i] = from[chosen];
                headings[t][i] = heading[chosen];
                kept[i] = offs[chosen];
                WindowRollout.Mark mark = now[i];
                now[i] = next[chosen];
                next[chosen] = mark;
            }
        }
        return count;
    }

    double[] headings(int trail, int ticks) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        int at = trail;
        for (int t = ticks - 1; t >= 0; t--) {
            out[t] = headings[t][at];
            at = parents[t][at];
        }
        Arrays.fill(out, ticks, out.length, headings[ticks - 1][trail]);
        return out;
    }

    private void add(FastPlayer p, int parent, double wish, double off) {
        key[0] = Math.round(p.posX * 20.0);
        key[1] = Math.round(p.posZ * 20.0);
        key[2] = Math.round(p.motionX * 20.0);
        key[3] = Math.round(p.motionZ * 20.0);
        key[4] = Math.round(p.posY * 100.0);
        long mixed = 0L;
        for (int i = 0; i < KEYS; i++) {
            mixed = (mixed ^ key[i]) * 0x9E3779B97F4A7C15L;
            mixed ^= mixed >>> 32;
        }
        int slot = (int) mixed & SLOTS - 1;
        while (slots[slot] != 0 && !same(slots[slot] - 1)) {
            slot = slot + 1 & SLOTS - 1;
        }
        int place = slots[slot] - 1;
        if (place < 0) {
            place = found++;
            slots[slot] = place + 1;
            filled[place] = slot;
            System.arraycopy(key, 0, keys, KEYS * place, KEYS);
        } else if (offs[place] <= off) {
            return;
        }
        offs[place] = off;
        from[place] = parent;
        heading[place] = wish;
        rollout.mark(next[place]);
    }

    private boolean same(int place) {
        for (int i = 0; i < KEYS; i++) {
            if (keys[KEYS * place + i] != key[i]) {
                return false;
            }
        }
        return true;
    }

    private int choose(int width) {
        int n = 0;
        for (int i = 0; i < found; i++) {
            if (n == width && offs[i] >= offs[order[n - 1]]) {
                continue;
            }
            int at = n < width ? n++ : n - 1;
            while (at > 0 && offs[order[at - 1]] > offs[i]) {
                order[at] = order[at - 1];
                at--;
            }
            order[at] = i;
        }
        return n;
    }

    private void room(int width, int turns) {
        if (next.length >= width * turns && now.length >= width) {
            return;
        }
        int most = Math.max(next.length, width * turns);
        width = Math.max(now.length, width);
        now = marks(width);
        next = marks(most);
        offs = new double[most];
        kept = new double[width];
        heading = new double[most];
        from = new int[most];
        order = new int[width];
        keys = new long[KEYS * most];
        parents = new int[WindowRollout.MAX_TICKS][width];
        headings = new double[WindowRollout.MAX_TICKS][width];
    }

    private static WindowRollout.Mark[] marks(int n) {
        WindowRollout.Mark[] out = new WindowRollout.Mark[n];
        for (int i = 0; i < n; i++) {
            out[i] = new WindowRollout.Mark();
        }
        return out;
    }

    private static double off(PlanCandidate c, FastPlayer p, int t) {
        double[] at = c.trail[t];
        double off = 20.0 * Math.abs(p.posY - at[2]) + 0.3 * Far.of(p.posX - at[0], p.posZ - at[1]);
        if (t < c.ticks && !p.onGround) {
            off += 20.0 * Math.abs(p.posY + p.motionY - c.trail[t + 1][2]);
        }
        return off;
    }
}
