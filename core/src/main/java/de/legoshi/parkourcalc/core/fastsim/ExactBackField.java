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
    private static final int GRIP = 2;
    private static final int FLY = 3;

    final ProofMap map;
    final ProofMap.Pad[] pads;
    final int horizon;
    final double seconds;
    long options;
    private final double fastest;
    private final double[][] flat = new double[4][];
    private final double[][] steep = new double[4][];
    private final double[][] pushFlat = new double[4][];
    private final double[][] pushSteep = new double[4][];
    private final double[][] rects;
    private final double[][][] needs;
    private final Pull[][] pulls = new Pull[4][];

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
        pads = map.useful();
        horizon = problem.horizon;
        fastest = map.fastest();
        ExactBlocksEffects effects = map.effects;
        series(WALK, Math.max(0.1301, (effects.jumpPush - 0.2) * 1.03), map.keep());
        series(JUMP, effects.jumpPush, map.keep());
        series(FLY, AIR, AIR_KEEP);
        series(GRIP, 0.0, AIR_KEEP);
        for (int kind = 0; kind < 4; kind++) {
            pulls[kind] = new Pull[horizon + 1];
            for (int n = 1; n <= horizon; n++) pulls[kind][n] = pull(kind, n);
        }
        rects = new double[pads.length][];
        needs = new double[pads.length][horizon + 1][];
        for (int i = 0; i < pads.length; i++) rects[i] = rect(pads[i]);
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

    private static double[] rect(ProofMap.Pad p) {
        double[] out = new double[SIDES];
        for (int d = 0; d < SIDES; d++) out[d] = Math.min(DX[d] * p.x0, DX[d] * p.x1) + Math.min(DZ[d] * p.z0, DZ[d] * p.z1) - ROOM;
        return out;
    }

    private void fill() {
        Way[][] ways = new Way[pads.length][];
        long[] masks = new long[2];
        for (int i = 0; i < pads.length; i++) {
            if (pads[i].goal) continue;
            List<Way> own = new ArrayList<Way>();
            for (int j = 0; j < pads.length; j++) {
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
                        if (made(pads[i], pads[i].ladder ? GRIP : walk ? WALK : JUMP, n, w.to, then, made)) join(i, k, made);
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
            most += fastest + AIR + 0.001;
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

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        if (ticksLeft > horizon) return false;
        Look look = new Look(node.set);
        double x0 = -look.place[4];
        double x1 = look.place[0];
        double z0 = -look.place[6];
        double z1 = look.place[2];
        long[] masks = new long[2];
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            if (p.toGoal > ticksLeft) break;
            if (ProofMap.holds(p, node, x0, x1, z0, z1)) {
                if (p.goal) return false;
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
                if (lands(look, node.ground ? jump ? JUMP : WALK : FLY, n, i, then)) return false;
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
