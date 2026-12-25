package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class HopRunup {

    public static final int NEVER = 40;
    static final double LONGEST = 5.0;
    private static final double PLACE = 0.05;
    private static final double SPEED = 0.02;
    private static final double LENGTH = 0.25;
    private static final double SPARE = 0.15;
    private static final int FAST = 16;
    private static final int OVER = 8;
    static final double PAST = OVER * PLACE;
    private static final int[] HOPS = {12};
    private static final int[] LOW_HOPS = {2, 3, 12};
    private static final double GRIP = 0.6 * MovementRules.AIR_DRAG;
    private static final double[][] TURNS = {{1.0, 1.0}, {0.0, 0.0}, {-1.0, -1.0}, {1.0, -1.0}, {-1.0, 1.0}};
    private static final Map<List<Object>, HopRunup> FLOORS = new ConcurrentHashMap<List<Object>, HopRunup>();

    private final int places;
    private final int fast;
    private final int speeds;
    private final int[] from;
    private final int[] starts;
    private final int[] costs;
    private final Map<Long, byte[]> tables = new ConcurrentHashMap<Long, byte[]>();
    private final Map<Long, byte[]> quickest = new ConcurrentHashMap<Long, byte[]>();

    private HopRunup(double length, double run, boolean low) {
        this.fast = (int) Math.ceil(FAST * HopTree.scale(run));
        this.speeds = 2 * fast + 1;
        this.places = (int) Math.round(length / PLACE) + 1 + OVER;
        int most = places * speeds * (3 + 3 * TURNS.length * (low ? LOW_HOPS.length : 1));
        int[] to = new int[most];
        int[] by = new int[most];
        int[] cost = new int[most];
        int count = 0;
        for (int state = OVER * speeds; state < places * speeds; state++) {
            double q = (OVER - state / speeds) * PLACE;
            double w = (state % speeds - fast) * SPEED;
            for (int u = -1; u <= 1; u++) {
                double v = w + u * run;
                count = add(to, by, cost, count, state, q + v, v * GRIP, 1);
                double leap = w + u * (run + MovementRules.SPRINT_JUMP_PUSH);
                for (int hop : low ? LOW_HOPS : HOPS) {
                    for (double[] turn : TURNS) {
                        double at = q + leap;
                        double before = at;
                        double speed = leap * GRIP;
                        for (int i = 1; i < hop; i++) {
                            speed += turn[2 * i / hop] * MovementRules.SPRINT_AIR_PUSH;
                            before = at;
                            at += speed;
                            speed *= MovementRules.AIR_DRAG;
                        }
                        count = before > 0.0 ? count : add(to, by, cost, count, state, at, speed, hop);
                    }
                }
            }
        }
        starts = new int[places * speeds + 1];
        from = new int[count];
        costs = new int[count];
        for (int i = 0; i < count; i++) {
            starts[to[i] + 1]++;
        }
        for (int i = 0; i < places * speeds; i++) {
            starts[i + 1] += starts[i];
        }
        int[] next = starts.clone();
        for (int i = 0; i < count; i++) {
            int slot = next[to[i]]++;
            from[slot] = by[i];
            costs[slot] = cost[i];
        }
    }

    private int add(int[] to, int[] by, int[] cost, int count, int state, double q, double w, int ticks) {
        long place = Math.round(-q / PLACE) + OVER;
        if (place < 0 || place >= places) {
            return count;
        }
        to[count] = (int) place * speeds + speed(w);
        by[count] = state;
        cost[count] = ticks;
        return count + 1;
    }

    private int speed(double w) {
        return (int) Math.max(0, Math.min(speeds - 1, Math.round(w / SPEED) + fast));
    }

    static HopRunup on(double length, double run, boolean low) {
        int steps = (int) Math.ceil(Math.max(LENGTH, Math.min(LONGEST, length)) / LENGTH);
        return FLOORS.computeIfAbsent(Arrays.<Object>asList(steps, run, low), k -> new HopRunup(steps * LENGTH, run, low));
    }

    byte[] ticks(double lead, double need) {
        int needs = needs(need);
        return tables.computeIfAbsent(key(lead, needs), k -> spread(lead, needs * PLACE));
    }

    private static int needs(double need) {
        return (int) Math.floor((need - SPARE) / PLACE);
    }

    private static long key(double lead, int needs) {
        return Math.round(lead * 1000.0) << 20 | needs + (1 << 19);
    }

    private byte[] spread(double lead, double need) {
        byte[] out = new byte[places * speeds];
        Arrays.fill(out, (byte) NEVER);
        int[][] open = new int[NEVER + 1][];
        int[] counts = new int[NEVER + 1];
        open[0] = new int[out.length];
        for (int state = 0; state < out.length; state++) {
            if ((OVER - state / speeds) * PLACE + lead * (state % speeds - fast) * SPEED >= need) {
                out[state] = 0;
                open[0][counts[0]++] = state;
            }
        }
        for (int t = 0; t < NEVER; t++) {
            for (int i = 0; i < counts[t]; i++) {
                int state = open[t][i];
                for (int k = starts[state]; k < starts[state + 1] && out[state] == t; k++) {
                    int sum = t + costs[k];
                    if (sum < out[from[k]]) {
                        out[from[k]] = (byte) sum;
                        open[sum] = open[sum] == null ? new int[out.length] : open[sum];
                        open[sum][counts[sum]++] = from[k];
                    }
                }
            }
        }
        return out;
    }

    static int least(double length, double lead, double need, double most, double run, boolean low) {
        HopRunup floor = on(length, run, low);
        byte[] quickest = floor.quickest.computeIfAbsent(key(lead, needs(need)), k -> floor.quickest(floor.ticks(lead, need)));
        return quickest[floor.speed(most)];
    }

    private byte[] quickest(byte[] ticks) {
        byte[] out = new byte[speeds];
        Arrays.fill(out, (byte) NEVER);
        for (int state = OVER * speeds; state < ticks.length; state++) {
            out[state % speeds] = (byte) Math.min(out[state % speeds], ticks[state]);
        }
        for (int speed = 1; speed < speeds; speed++) {
            out[speed] = (byte) Math.min(out[speed], out[speed - 1]);
        }
        return out;
    }

    int at(byte[] ticks, double q, double w) {
        int place = (int) Math.max(0L, Math.round(-q / PLACE) + OVER);
        int more = Math.max(0, place - places + 1);
        return ticks[Math.min(place, places - 1) * speeds + speed(w)] + (int) (more * PLACE / 0.35);
    }
}
