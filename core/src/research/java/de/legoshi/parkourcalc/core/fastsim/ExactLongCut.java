package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ExactLongCut {

    static final int NEVER = 1000000;

    private static final int LONGEST = 60;
    private static final double NEAR = 0.05;
    private static final double MOST = 4.0;

    static final class Spot {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double low;
        final double high;
        final boolean bounce;
        final boolean end;
        final int top;
        final int from;
        final int to;

        Spot(double x0, double x1, double z0, double z1, double low, double high, boolean bounce, boolean end, int top, int from, int to) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.low = low;
            this.high = high;
            this.bounce = bounce;
            this.end = end;
            this.top = top;
            this.from = from;
            this.to = to;
        }

        @Override
        public String toString() {
            return x0 + ".." + x1 + " " + low + ".." + high + " " + z0 + ".." + z1 + (bounce ? " slime" : "");
        }
    }

    private final List<Spot> spots = new ArrayList<Spot>();
    private final Map<String, List<Integer>> known = new HashMap<String, List<Integer>>();
    private final double[] flight = new double[LONGEST + 1];
    private final int limit;
    private int[] head;
    private int[] next = new int[1 << 16];
    private int[] into = new int[1 << 16];
    private int[] room = new int[1 << 16];
    private int links;
    private int[] level;
    private int[] at;

    ExactLongCut(int limit) {
        this.limit = limit;
        double y = 0;
        double vy = 0.42;
        for (int t = 1; t <= LONGEST; t++) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            flight[t] = y;
        }
    }

    void add(Spot s) {
        String key = s.top >= 0 ? "top " + s.top : s.low + " " + s.high + " " + s.end + " " + s.bounce;
        List<Integer> same = known.get(key);
        if (same == null) known.put(key, same = new ArrayList<Integer>());
        for (int i : same) {
            Spot o = spots.get(i);
            double x0 = Math.min(s.x0, o.x0);
            double x1 = Math.max(s.x1, o.x1);
            double z0 = Math.min(s.z0, o.z0);
            double z1 = Math.max(s.z1, o.z1);
            boolean beside = s.x0 <= o.x1 + NEAR && o.x0 <= s.x1 + NEAR && s.z0 <= o.z1 + NEAR && o.z0 <= s.z1 + NEAR;
            if (s.top < 0 && (!beside || x1 - x0 > MOST || z1 - z0 > MOST)) continue;
            spots.set(i, new Spot(x0, x1, z0, z1, s.low, s.high, s.bounce, s.end, s.top, Math.min(s.from, o.from), Math.min(s.to, o.to)));
            return;
        }
        same.add(spots.size());
        spots.add(s);
    }

    int size() {
        return spots.size();
    }

    private int ticks(double up) {
        for (int t = LONGEST; t >= 1; t--) if (flight[t] >= up) return t;
        return 0;
    }

    boolean reaches(Spot a, Spot b) {
        double x = Math.max(0.0, Math.max(b.x0 - a.x1, a.x0 - b.x1));
        double z = Math.max(0.0, Math.max(b.z0 - a.z1, a.z0 - b.z1));
        double gap = Math.hypot(x, z);
        if (a.from + Math.max(1.0, gap / 0.7) + b.to > limit) return false;
        double up = b.low - a.high;
        if (a.bounce) return up < 10.5 && gap < 0.8 + 0.42 * Math.max(26, ticks(Math.min(up, 1.2)));
        int t = ticks(up);
        return t > 0 && gap < 0.6 + 0.43 * t;
    }

    private void link(int a, int b, int most) {
        if (links + 2 > next.length) {
            next = Arrays.copyOf(next, 2 * next.length);
            into = Arrays.copyOf(into, 2 * into.length);
            room = Arrays.copyOf(room, 2 * room.length);
        }
        into[links] = b;
        room[links] = most;
        next[links] = head[a];
        head[a] = links++;
        into[links] = a;
        room[links] = 0;
        next[links] = head[b];
        head[b] = links++;
    }

    int[] cut(Spot start, int[] price) {
        int n = spots.size();
        int tops = price.length;
        int source = 2 * (n + tops);
        int sink = source + 1;
        head = new int[sink + 1];
        Arrays.fill(head, -1);
        links = 0;
        for (int i = 0; i < tops; i++) link(2 * (n + i), 2 * (n + i) + 1, price[i]);
        int[] in = new int[n];
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            Spot s = spots.get(i);
            in[i] = s.top >= 0 ? 2 * (n + s.top) : 2 * i;
            out[i] = s.top >= 0 ? 2 * (n + s.top) + 1 : 2 * i + 1;
            if (s.top < 0) link(in[i], out[i], NEVER);
            if (s.end) link(out[i], sink, NEVER);
            if (reaches(start, s)) link(source, in[i], NEVER);
        }
        for (int i = 0; i < n; i++) {
            Spot a = spots.get(i);
            if (a.end) continue;
            for (int j = 0; j < n; j++) if (i != j && in[i] != in[j] && reaches(a, spots.get(j))) link(out[i], in[j], NEVER);
        }
        int flow = 0;
        while (flow < NEVER && levels(source, sink)) {
            at = head.clone();
            for (int more; flow < NEVER && (more = push(source, sink, NEVER)) > 0; ) flow += more;
        }
        if (flow >= NEVER) return null;
        levels(source, sink);
        List<Integer> found = new ArrayList<Integer>();
        for (int i = 0; i < tops; i++) if (level[2 * (n + i)] >= 0 && level[2 * (n + i) + 1] < 0) found.add(i);
        int[] back = new int[found.size()];
        for (int i = 0; i < back.length; i++) back[i] = found.get(i);
        return back;
    }

    private boolean levels(int source, int sink) {
        level = new int[head.length];
        Arrays.fill(level, -1);
        ArrayDeque<Integer> open = new ArrayDeque<Integer>();
        open.add(source);
        level[source] = 0;
        while (!open.isEmpty()) {
            int a = open.poll();
            for (int e = head[a]; e >= 0; e = next[e]) {
                if (room[e] <= 0 || level[into[e]] >= 0) continue;
                level[into[e]] = level[a] + 1;
                open.add(into[e]);
            }
        }
        return level[sink] >= 0;
    }

    private int push(int a, int sink, int most) {
        if (a == sink) return most;
        for (; at[a] >= 0; at[a] = next[at[a]]) {
            int e = at[a];
            if (room[e] <= 0 || level[into[e]] != level[a] + 1) continue;
            int done = push(into[e], sink, Math.min(most, room[e]));
            if (done <= 0) continue;
            room[e] -= done;
            room[e ^ 1] += done;
            return done;
        }
        return 0;
    }
}
