package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

final class ExactCheckReach {

    static final double WIDE = (0.2 - 0.08) * 0.9800000190734863;
    private static final double STEP = WIDE / 4.0;
    private static final double TINY = 1.0e-7;
    private static final double FAST = 12.0;
    private static final double[] NONE = new double[0];

    private static final class State {
        final double y;
        final double vy;
        final boolean ground;
        final boolean wide;
        final double[][] lines;
        volatile List<Next> next;

        State(double y, double vy, boolean ground, boolean wide, int ticks) {
            this.y = y + 0.0;
            this.vy = vy + 0.0;
            this.ground = ground;
            this.wide = wide;
            this.lines = new double[ticks + 1][];
        }

        @Override
        public boolean equals(Object o) {
            State s = (State) o;
            return y == s.y && vy == s.vy && ground == s.ground && wide == s.wide;
        }

        @Override
        public int hashCode() {
            long h = Double.doubleToLongBits(y) * 0x9E3779B97F4A7C15L ^ Double.doubleToLongBits(vy);
            h = (h ^ h >>> 31) * 0xBF58476D1CE4E5B9L;
            return (int) (h >>> 32) + (ground ? 1 : 0) + (wide ? 2 : 0);
        }
    }

    private static final class Next {
        final State to;
        final double keep;
        final double push;

        Next(State to, double keep, double push) {
            this.to = to;
            this.keep = keep;
            this.push = push;
        }
    }

    private final double[] tops;
    private final double[] bottoms;
    private final boolean[] ladder;
    private final boolean[] slime;
    private final double[] slips;
    private final int base;
    private final double goal;
    private final double room;
    private final int ticks;
    private final double lowest;
    private final Map<State, State> known = new ConcurrentHashMap<State, State>();

    ExactCheckReach(FastWorld[] times, double goal, double room, int ticks, double startY) {
        this.goal = goal;
        this.room = room;
        this.ticks = ticks;
        TreeSet<Double> up = new TreeSet<Double>();
        TreeSet<Double> down = new TreeSet<Double>();
        TreeSet<Double> slip = new TreeSet<Double>();
        slip.add((double) 0.6F);
        FastWorld any = times[0];
        base = any.minY() - 1;
        ladder = new boolean[any.maxY() - base + 3];
        slime = new boolean[ladder.length];
        FastWorld last = null;
        for (FastWorld w : times) {
            if (w == last) continue;
            last = w;
            for (int x = w.minX(); x <= w.maxX(); x++) {
                for (int y = w.minY(); y <= w.maxY(); y++) {
                    for (int z = w.minZ(); z <= w.maxZ(); z++) {
                        BlockKind k = w.at(x, y, z);
                        if (k.has(BlockKind.AIR)) continue;
                        if (k.has(BlockKind.LADDER)) ladder[y - base] = true;
                        if (k.has(BlockKind.SLIME)) slime[y - base] = true;
                        slip.add((double) k.slipperiness);
                        for (int i = 0; i < k.boxCount; i++) {
                            up.add(y + k.boxes[6 * i + 4]);
                            down.add(y + k.boxes[6 * i + 1]);
                        }
                    }
                }
            }
        }
        tops = array(up);
        bottoms = array(down);
        slips = array(slip);
        double least = tops.length == 0 ? startY : Math.min(startY, tops[0]);
        for (int i = ladder.length - 1; i >= 0; i--) if (ladder[i]) least = Math.min(least, base + i);
        lowest = least - 0.1;
    }

    private static double[] array(TreeSet<Double> set) {
        double[] out = new double[set.size()];
        int n = 0;
        for (double v : set) out[n++] = v;
        return out;
    }

    private static int from(double[] sorted, double low) {
        int i = Arrays.binarySearch(sorted, low);
        return i < 0 ? -i - 1 : i;
    }

    private boolean row(boolean[] rows, double low, double high) {
        for (int y = (int) Math.floor(low - TINY); y <= (int) Math.floor(high + TINY); y++) {
            int i = y - base;
            if (i >= 0 && i < rows.length && rows[i]) return true;
        }
        return false;
    }

    private State state(double y, double vy, boolean ground, boolean wide) {
        State s = new State(y, vy, ground, wide, ticks);
        State old = known.putIfAbsent(s, s);
        return old == null ? s : old;
    }

    int states() {
        return known.size();
    }

    double[] lines(int left, double low, double high, double vy, boolean ground) {
        if (high - low < 1.0e-9) return lines(left, state(low, vy, ground, false));
        double[] all = NONE;
        for (double y = grid(low); y < high - TINY; y += WIDE) {
            double[] more = lines(left, state(y, vy, ground, true));
            int n = all.length;
            all = Arrays.copyOf(all, n + more.length);
            System.arraycopy(more, 0, all, n, more.length);
        }
        return all;
    }

    private static double grid(double y) {
        return Math.floor((y + TINY) / STEP) * STEP;
    }

    private double[] lines(int left, State s) {
        double[] found = s.lines[left];
        if (found != null) return found;
        List<double[]> out = new ArrayList<double[]>();
        double top = s.y + (s.wide ? WIDE : 0.0);
        if (s.ground && goal >= s.y - room - TINY && goal <= top + room + TINY) out.add(new double[] {0.0, 0.0});
        if (left > 0 && !hopeless(left, s, top)) {
            for (Next n : next(s)) {
                double[] tail = lines(left - 1, n.to);
                for (int i = 0; i < tail.length; i += 2) {
                    double lead = 1.0 + n.keep * tail[i];
                    out.add(new double[] {lead, tail[i + 1] + lead * n.push});
                }
            }
        }
        return s.lines[left] = hull(out);
    }

    private boolean hopeless(int left, State s, double top) {
        double y = s.y;
        double v = Math.min(s.vy, 0.0);
        for (int t = 0; t < left && y > goal; t++) {
            y += v;
            v = (v - 0.08) * 0.98;
        }
        if (y > goal + room + 0.01) return true;
        return top < lowest - 0.7 && s.vy <= 0.0;
    }

    private static double[] hull(List<double[]> all) {
        if (all.isEmpty()) return NONE;
        all.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(b[1], a[1]));
        List<double[]> keep = new ArrayList<double[]>();
        for (double[] line : all) {
            if (!keep.isEmpty() && keep.get(keep.size() - 1)[0] == line[0]) continue;
            while (!keep.isEmpty()) {
                double[] last = keep.get(keep.size() - 1);
                double begin = keep.size() == 1 ? -FAST : meet(keep.get(keep.size() - 2), last);
                if (meet(last, line) <= begin) keep.remove(keep.size() - 1);
                else break;
            }
            if (keep.isEmpty() || meet(keep.get(keep.size() - 1), line) < FAST) keep.add(line);
        }
        double[] out = new double[2 * keep.size()];
        for (int i = 0; i < keep.size(); i++) {
            out[2 * i] = keep.get(i)[0];
            out[2 * i + 1] = keep.get(i)[1];
        }
        return out;
    }

    private static double meet(double[] low, double[] high) {
        return (low[1] - high[1]) / (high[0] - low[0]);
    }

    private List<Next> next(State s) {
        List<Next> found = s.next;
        if (found != null) return found;
        List<Next> out = new ArrayList<Next>();
        double top = s.y + (s.wide ? WIDE : 0.0);
        double plain = Math.abs(s.vy) < 0.005 ? 0.0 : s.vy;
        TreeSet<Double> moves = new TreeSet<Double>();
        moves.add(plain);
        if (plain < 0.0 && row(ladder, s.y, top)) {
            moves.add(Math.max(plain, -0.15));
            moves.add(0.0);
        }
        if (!s.ground) {
            for (double m : moves) move(s, top, m, (double) 0.91F, 0.0260001 * ExactCheck.SINE, out);
        } else {
            for (double slip : slips) {
                double keep = (double) ((float) slip * 0.91F);
                double run = ExactCheck.pace(keep, true) * ExactCheck.SINE;
                for (double m : moves) move(s, top, m, keep, run, out);
                move(s, top, (double) 0.42F, keep, Math.max(run, ExactCheck.leap(ExactCheck.pace(keep, true)) * ExactCheck.SINE), out);
            }
        }
        s.next = out;
        return out;
    }

    private void move(State s, double top, double dy, double keep, double push, List<Next> out) {
        double y = s.y;
        boolean slid = !s.ground && dy != (Math.abs(s.vy) < 0.005 ? 0.0 : s.vy);
        put(y + dy, top + dy, slid, dy, false, keep, push, out);
        if (dy > 0.0) {
            for (int i = from(bottoms, y + ExactCheckMove.TALL - TINY); i < bottoms.length && bottoms[i] < top + dy + ExactCheckMove.TALL + TINY; i++) {
                double at = bottoms[i] - ExactCheckMove.TALL;
                rest(at, at, false, dy, false, keep, push, out);
            }
        }
        boolean lands = false;
        if (dy < 0.0) {
            for (int i = from(tops, y + dy - TINY); i < tops.length && tops[i] <= top + TINY; i++) {
                lands = true;
                rest(tops[i], tops[i], false, dy, true, keep, push, out);
            }
        }
        if (!s.ground && !lands) return;
        for (int i = from(tops, y - TINY); i < tops.length && tops[i] <= top + ExactCheckMove.LIFT + TINY; i++) rest(tops[i], tops[i], false, dy, dy < 0.0, keep, push, out);
        rest(y, top, slid, dy, dy < 0.0, keep, push, out);
    }

    private void rest(double low, double high, boolean slid, double dy, boolean ground, double keep, double push, List<Next> out) {
        put(low, high, slid, 0.0, ground, keep, push, out);
        if (dy != 0.0 && row(slime, low - 0.2001, high - 0.2)) put(low, high, slid, Math.abs(dy), ground, keep, push, out);
    }

    private void put(double low, double high, boolean slid, double my, boolean ground, double keep, double push, List<Next> out) {
        if (slid) snapped(low, high, my, ground, keep, push, out);
        else add(low, my, ground, high > low, keep, push, out);
        if (row(ladder, low, high)) snapped(low, high, 0.2, ground, keep, push, out);
    }

    private void snapped(double low, double high, double my, boolean ground, double keep, double push, List<Next> out) {
        double y = grid(low);
        do {
            add(y, my, ground, true, keep, push, out);
            y += WIDE;
        } while (y < high - TINY);
    }

    private void add(double y, double my, boolean ground, boolean wide, double keep, double push, List<Next> out) {
        State to = state(y, (my - 0.08) * 0.9800000190734863, ground, wide);
        for (int i = 0; i < out.size(); i++) {
            Next n = out.get(i);
            if (n.to != to || n.keep != keep) continue;
            if (n.push < push) out.set(i, new Next(to, keep, push));
            return;
        }
        out.add(new Next(to, keep, push));
    }
}
