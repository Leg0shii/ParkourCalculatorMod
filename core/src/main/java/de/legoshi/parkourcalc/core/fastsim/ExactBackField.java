package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactBackField implements ExactLookAhead {

    private static final int SIDES = 8;
    private static final double HALF_ROOT = StrictMath.sqrt(0.5);
    private static final double[] DX = {1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT, 0, HALF_ROOT};
    private static final double[] DZ = {0, HALF_ROOT, 1, HALF_ROOT, 0, -HALF_ROOT, -1, -HALF_ROOT};
    private static final double[] LEADS = {0, 1, 1.5, 2, 3, 4, 5, 6, 8, 11};
    private static final int COUNT = LEADS.length;
    private static final double AIR = 0.02601;
    private static final double AIR_KEEP = 0.9101;
    private static final double HANG = 0.1500001;
    private static final double ROOM = 1.0e-5;
    private static final double NONE = -1.0e9;
    private static final int LAST_BIT = 63;
    private static final int WALK = 0;
    private static final int JUMP = 1;
    private static final int GRIP = 6;
    private static final int FLY = 7;
    private static final int KINDS = 8;
    private static final double[] KEEPS = {0.5461, 0.7281, 0.8919};

    final ProofMap map;
    final ProofMap.Pad[] pads;
    final int horizon;
    final double seconds;
    long options;
    private final double fastest;
    private final List<FastWorld> worlds;
    private final int[] soils;
    private final double[][] flat = new double[KINDS][];
    private final double[][] steep = new double[KINDS][];
    private final double[][] pushFlat = new double[KINDS][];
    private final double[][] pushSteep = new double[KINDS][];
    private final double[][] rects;
    private final double[][][] needs;
    private final Pull[][] pulls = new Pull[KINDS][];

    private static final class Pull {
        final int[] at = new int[COUNT];
        final double[] share = new double[COUNT];
        final double[] less = new double[COUNT];
        final double[] placeLess = new double[COUNT];
        final double[] earlyLess = new double[COUNT];
    }

    private static final class Way {
        final int to;
        final long walk;
        final long jump;

        Way(int to, long walk, long jump) {
            this.to = to;
            this.walk = walk;
            this.jump = jump;
        }
    }

    ExactBackField(ExactCase problem) {
        long begin = System.nanoTime();
        map = problem.map;
        worlds = problem.worlds;
        pads = map.useful();
        horizon = problem.horizon;
        fastest = map.fastest();
        ExactBlocksEffects effects = map.effects;
        for (int soil = 0; soil < KEEPS.length; soil++) {
            series(2 * soil + WALK, Math.max(0.1301, (effects.jumpPush - 0.2) * 1.03), KEEPS[soil]);
            series(2 * soil + JUMP, effects.jumpPush, KEEPS[soil]);
        }
        series(FLY, AIR, AIR_KEEP);
        series(GRIP, 0.0, AIR_KEEP);
        for (int kind = 0; kind < KINDS; kind++) {
            pulls[kind] = new Pull[horizon + 1];
            for (int n = 1; n <= horizon; n++) pulls[kind][n] = pull(kind, n);
        }
        rects = new double[pads.length][];
        needs = new double[pads.length][horizon + 1][];
        soils = new int[pads.length];
        double past = map.past();
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            rects[i] = rect(p);
            if (!p.touch() && !p.goal) soils[i] = soil(p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past, p.low, p.high);
        }
        fill();
        seconds = (System.nanoTime() - begin) / 1e9;
    }

    private void series(int kind, double first, double keep) {
        double[] a = flat[kind] = new double[horizon + 1];
        double[] b = steep[kind] = new double[horizon + 1];
        double[] pa = pushFlat[kind] = new double[horizon + 1];
        double[] pb = pushSteep[kind] = new double[horizon + 1];
        double airA = 0.0;
        double airB = 1.0;
        double sumA = 0.0;
        double sumB = 0.0;
        b[0] = 1.0;
        for (int n = 1; n <= horizon; n++) {
            a[n] = 1.0 + keep * airA;
            b[n] = keep * airB;
            pa[n] = first * a[n] + AIR * sumA;
            pb[n] = first * b[n] + AIR * sumB;
            airA = 1.0 + AIR_KEEP * airA;
            airB = AIR_KEEP * airB;
            sumA += airA;
            sumB += airB;
        }
    }

    private Pull pull(int kind, int n) {
        Pull out = new Pull();
        double a = flat[kind][n];
        double b = steep[kind][n];
        for (int g = 0; g < COUNT; g++) {
            double lead = LEADS[g];
            double c = (lead - a) / b;
            double short0 = 0.0;
            if (c < 0.0) {
                c = 0.0;
                short0 = (a - lead) * fastest;
            }
            c = Math.min(c, LEADS[COUNT - 1]);
            int at = 0;
            while (at < COUNT - 2 && LEADS[at + 1] < c) at++;
            out.at[g] = at;
            out.share[g] = (c - LEADS[at]) / (LEADS[at + 1] - LEADS[at]);
            out.less[g] = short0 + pushFlat[kind][n] + pushSteep[kind][n] * c;
            out.placeLess[g] = Math.max(0.0, a - lead) * fastest + pushFlat[kind][n];
            out.earlyLess[g] = Math.max(0.0, flat[kind][n - 1] - lead) * fastest + pushFlat[kind][n - 1];
        }
        return out;
    }

    private int soil(double x0, double x1, double z0, double z1, double low, double high) {
        float most = 0.0F;
        for (int x = (int) Math.floor(x0); x <= (int) Math.floor(x1); x++) {
            for (int z = (int) Math.floor(z0); z <= (int) Math.floor(z1); z++) {
                for (int y = (int) Math.floor(low - ROOM) - 1; y <= (int) Math.floor(high + ROOM) - 1; y++) {
                    for (FastWorld world : worlds) most = Math.max(most, world.at(x, y, z).slipperiness);
                }
            }
        }
        return most > 0.81F ? 2 : most > 0.61F ? 1 : 0;
    }

    private static double[] rect(ProofMap.Pad p) {
        double[] out = new double[SIDES];
        for (int d = 0; d < SIDES; d++) out[d] = Math.min(DX[d] * p.x0, DX[d] * p.x1) + Math.min(DZ[d] * p.z0, DZ[d] * p.z1) - ROOM;
        return out;
    }

    private void fill() {
        Way[][] ways = new Way[pads.length][];
        long[] masks = new long[2];
        for (int i = 0; i < pads.length; i++) {
            if (pads[i].goal || pads[i].pool) continue;
            List<Way> own = new ArrayList<Way>();
            for (int j = 0; j < pads.length; j++) {
                if (!map.close(pads[i], pads[j], horizon - pads[i].fromStart - pads[j].toGoal)) continue;
                map.ways(pads[i], pads[j], masks);
                if ((masks[0] | masks[1]) != 0) own.add(new Way(j, masks[0] & ~masks[1], masks[1]));
            }
            ways[i] = own.toArray(new Way[0]);
        }
        double[] nothing = new double[SIDES * COUNT];
        Arrays.fill(nothing, NONE);
        double[] made = new double[SIDES * COUNT];
        for (int k = 0; k <= horizon; k++) {
            for (int i = 0; i < pads.length; i++) {
                if (pads[i].goal) {
                    needs[i][k] = nothing;
                    continue;
                }
                if (pads[i].pool) {
                    if (k >= pads[i].toGoal) needs[i][k] = nothing;
                    continue;
                }
                if (k == 0 || k < pads[i].toGoal || k > horizon - pads[i].fromStart) {
                    if (k > 0) needs[i][k] = needs[i][k - 1];
                    continue;
                }
                needs[i][k] = needs[i][k - 1];
                for (Way w : ways[i]) {
                    int most = k - pads[w.to].toGoal;
                    for (int n = 1; n <= most; n++) {
                        int bit = Math.min(LAST_BIT, n);
                        boolean walk = (w.walk >>> bit & 1L) != 0;
                        if (!walk && (w.jump >>> bit & 1L) == 0) continue;
                        double[] then = needs[w.to][k - n];
                        if (then == null || needs[i][k - 1] != null && n < k && then == needs[w.to][k - n - 1]) continue;
                        options++;
                        if (made(pads[i], pads[i].ladder ? GRIP : 2 * soils[i] + (walk ? WALK : JUMP), n, w.to, then, made)) join(i, k, made);
                    }
                }
            }
        }
    }

    private void join(int i, int k, double[] made) {
        double[] old = needs[i][k];
        if (old == null) {
            needs[i][k] = made.clone();
            return;
        }
        double[] own = old == needs[i][k - 1] ? null : old;
        for (int r = 0; r < made.length; r++) {
            if (made[r] >= old[r]) continue;
            if (own == null) {
                own = old.clone();
                needs[i][k] = own;
                old = own;
            }
            own[r] = made[r];
        }
    }

    private boolean made(ProofMap.Pad from, int kind, int n, int to, double[] then, double[] out) {
        Pull p = pulls[kind][n];
        ProofMap.Pad q = pads[to];
        double[] place = rects[to];
        double[] less = q.plain() ? p.earlyLess : p.placeLess;
        int m = q.plain() ? n - 1 : n;
        for (int d = 0; d < SIDES; d++) {
            double most = Math.max(DX[d] * from.x0, DX[d] * from.x1) + Math.max(DZ[d] * from.z0, DZ[d] * from.z1);
            int row = d * COUNT;
            if (kind == GRIP) {
                double grip = HANG * (Math.abs(DX[d]) + Math.abs(DZ[d]));
                double need = m == 0 ? place[d] : place[d] - pushFlat[GRIP][m] - grip * flat[GRIP][m];
                for (int c = 0; c < COUNT; c++) {
                    need = Math.max(need, then[row + c] - pushFlat[GRIP][n] - pushSteep[GRIP][n] * LEADS[c] - grip * (flat[GRIP][n] + steep[GRIP][n] * LEADS[c]));
                }
                if (need > most + ROOM) return false;
                for (int g = 0; g < COUNT; g++) out[row + g] = need;
                continue;
            }
            most += map.past();
            for (int g = 0; g < COUNT; g++) {
                int at = row + p.at[g];
                double next = then[at] + p.share[g] * (then[at + 1] - then[at]);
                double need = Math.max(place[d] - less[g], next - p.less[g]);
                if (need > most + LEADS[g] * fastest) return false;
                out[row + g] = need;
            }
        }
        return true;
    }

    private static final class Look {
        final ProofSet set;
        final double[] place = new double[SIDES];
        final double[] speed = new double[4];

        Look(ProofSet set) {
            this.set = set;
            for (int d = 0; d < SIDES; d++) place[d] = set.support(DX[d], DZ[d], 0.0);
            for (int a = 0; a < 4; a++) speed[a] = Math.max(0.0, set.supportSpeed(DX[2 * a], DZ[2 * a]));
        }

        double most(int d, double lead) {
            double out = Math.max(place[d], set.support(DX[d], DZ[d], lead));
            if ((d & 1) == 0) return out;
            return Math.max(out, place[d] + lead * HALF_ROOT * Math.max(speed[d >> 1], speed[(d >> 1) + 1 & 3]));
        }

        boolean reaches(int d, double lead, double need) {
            if (place[d] >= need) return true;
            double rough = place[d] + lead * ((d & 1) == 0 ? speed[d >> 1] : HALF_ROOT * (speed[d >> 1] + speed[(d >> 1) + 1 & 3]));
            return rough >= need && most(d, lead) >= need;
        }
    }

    String way(ProofNode node, int ticksLeft) {
        StringBuilder out = new StringBuilder();
        Look look = new Look(node.set);
        long[] masks = new long[2];
        int at = -1;
        int left = ticksLeft;
        int soil = node.ground ? soil(-look.place[4], look.place[0], -look.place[6], look.place[2], node.low, node.high) : 0;
        for (int i = 0; i < pads.length && at < 0; i++) {
            map.ways(i, node, masks);
            for (int n = ticksLeft - pads[i].toGoal; n >= 1 && at < 0; n--) {
                int bit = Math.min(LAST_BIT, n);
                boolean jump = (masks[1] >>> bit & 1L) != 0;
                if (!jump && (masks[0] >>> bit & 1L) == 0 || needs[i][ticksLeft - n] == null) continue;
                if (!lands(look, node.ground ? 2 * soil + (jump ? JUMP : WALK) : FLY, n, i, needs[i][ticksLeft - n])) continue;
                at = i;
                left -= n;
                out.append(name(i, n, jump));
            }
        }
        double[] made = new double[SIDES * COUNT];
        while (at >= 0 && !pads[at].goal && !pads[at].pool) {
            int best = -1;
            int ticks = 0;
            double most = Double.POSITIVE_INFINITY;
            boolean leap = false;
            for (int j = 0; j < pads.length; j++) {
                map.ways(pads[at], pads[j], masks);
                for (int n = 1; n <= left - pads[j].toGoal; n++) {
                    int bit = Math.min(LAST_BIT, n);
                    boolean jump = (masks[1] >>> bit & 1L) != 0;
                    if (!jump && (masks[0] >>> bit & 1L) == 0 || needs[j][left - n] == null) continue;
                    if (!made(pads[at], pads[at].ladder ? GRIP : 2 * soils[at] + (jump ? JUMP : WALK), n, j, needs[j][left - n], made)) continue;
                    double over = 0.0;
                    for (int d = 0; d < SIDES; d++) over += Math.max(-100.0, made[d * COUNT + 5]);
                    if (over >= most) continue;
                    most = over;
                    best = j;
                    ticks = n;
                    leap = jump;
                }
            }
            if (best < 0) break;
            at = best;
            left -= ticks;
            out.append(name(at, ticks, leap));
        }
        return out.toString();
    }

    private String name(int i, int n, boolean jump) {
        ProofMap.Pad p = pads[i];
        return String.format(java.util.Locale.ROOT, " %s%d>%s[%.2f..%.2f %.3f..%.3f %.2f..%.2f]", jump ? "j" : "w", n, p.goal ? "GOAL" : p.ladder ? "ladder" : p.pool ? "pool" : p.slime ? "slime" : "", p.x0, p.x1, p.low, p.high, p.z0, p.z1);
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        if (ticksLeft > horizon) return false;
        Look look = new Look(node.set);
        double x0 = -look.place[4];
        double x1 = look.place[0];
        double z0 = -look.place[6];
        double z1 = look.place[2];
        int soil = node.ground ? soil(x0, x1, z0, z1, node.low, node.high) : 0;
        long[] masks = new long[2];
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            if (p.toGoal > ticksLeft) break;
            if (ProofMap.holds(p, node, x0, x1, z0, z1)) {
                if (p.goal || p.pool) return false;
                if (p.ladder && needs[i][ticksLeft] != null && meets(look, needs[i][ticksLeft])) return false;
            }
            int most = ticksLeft - p.toGoal;
            if (most < 1) continue;
            map.ways(i, node, masks);
            if ((masks[0] | masks[1]) == 0) continue;
            for (int n = most; n >= 1; n--) {
                int bit = Math.min(LAST_BIT, n);
                boolean jump = (masks[1] >>> bit & 1L) != 0;
                if (!jump && (masks[0] >>> bit & 1L) == 0) continue;
                double[] then = needs[i][ticksLeft - n];
                if (then == null) continue;
                if (lands(look, node.ground ? 2 * soil + (jump ? JUMP : WALK) : FLY, n, i, then)) return false;
            }
        }
        return true;
    }

    private static boolean meets(Look look, double[] need) {
        for (int d = 0; d < SIDES; d++) {
            for (int g = 0; g < COUNT; g++) if (!look.reaches(d, LEADS[g], need[d * COUNT + g] - ROOM)) return false;
        }
        return true;
    }

    private boolean lands(Look look, int kind, int n, int to, double[] then) {
        double[] place = rects[to];
        int m = pads[to].plain() ? n - 1 : n;
        double lead = m == 0 ? 0.0 : flat[kind][m];
        double push = m == 0 ? ROOM : pushFlat[kind][m] + ROOM;
        for (int d = 0; d < SIDES; d++) if (!look.reaches(d, lead, place[d] - push)) return false;
        double a = flat[kind][n];
        double b = steep[kind][n];
        for (int c = COUNT - 1; c >= 0; c--) {
            double far = a + b * LEADS[c];
            double less = pushFlat[kind][n] + pushSteep[kind][n] * LEADS[c] + ROOM;
            for (int d = 0; d < SIDES; d++) if (!look.reaches(d, far, then[d * COUNT + c] - less)) return false;
        }
        return true;
    }
}
