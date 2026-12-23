package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactBackReason {

    static final double LOT = 1.0e9;
    private static final double SPARE = 1.0e-9;
    private static final double EDGE = 1.0e-5;
    private static final int SIDES = ExactBackField.SIDES;
    private static final int COUNT = ExactBackField.COUNT;
    private static final int RUN = ExactBackField.RUN;
    private static final double[] LEADS = ExactBackField.LEADS;
    private static final double[] RUNS = ExactBackField.RUNS;

    private final ExactBackField field;
    private final ExactBackField.Most own;
    final ExactBackField.Most limit = new ExactBackField.Most();
    private int sides;

    ExactBackReason(ExactBackField field, ExactBackField.Most own) {
        this.field = field;
        this.own = own;
        Arrays.fill(limit.rows, LOT);
        Arrays.fill(limit.speeds, LOT);
        Arrays.fill(limit.runs, LOT);
    }

    private void row(int r, double value) {
        if (value >= limit.rows[r]) return;
        limit.rows[r] = value;
        sides |= 1 << r / COUNT;
    }

    private void speed(int d, double value) {
        if (value >= limit.speeds[d]) return;
        limit.speeds[d] = value;
        sides |= 1 << d;
    }

    private void run(int g, double value) {
        if (value < limit.runs[g]) limit.runs[g] = value;
    }

    void beside(ProofMap.Pad p) {
        double[] edges = {p.x0, p.z0, -p.x1, -p.z1};
        int best = -1;
        double most = 0.0;
        for (int a = 0; a < 4; a++) {
            double target = edges[a] - EDGE;
            if (limit.rows[2 * a * COUNT] < target) return;
            double slack = target - own.rows[2 * a * COUNT];
            if (slack <= most) continue;
            most = slack;
            best = a;
        }
        int r = 2 * best * COUNT;
        row(r, Math.max(own.rows[r], own.rows[r] + most - SPARE));
    }

    void under(ExactBackField.Most other) {
        for (int r = 0; r < other.rows.length; r++) row(r, other.rows[r]);
        for (int d = 0; d < SIDES; d++) speed(d, other.speeds[d]);
        for (int g = 0; g < other.runs.length; g++) run(g, other.runs[g]);
    }

    void misses(double[] need) {
        int best = -1;
        double most = 0.0;
        for (int r = 0; r < need.length; r++) {
            double target = need[r] - ExactBackField.ROOM;
            if (limit.rows[r] < target) return;
            if (own.rows[r] < target && target - own.rows[r] > most) {
                most = target - own.rows[r];
                best = r;
            }
        }
        row(best, Math.max(own.rows[best], own.rows[best] + most - SPARE));
    }

    private double plain(ExactBackField.Most from, int d, double lead) {
        return from.rows[d * COUNT] + lead * from.speeds[d];
    }

    private double between(ExactBackField.Most from, int d, int at, double share, double over) {
        double low = from.rows[d * COUNT + at];
        return low + share * (from.rows[d * COUNT + at + 1] - low) + over * from.speeds[d];
    }

    private void far(int d, int at, double lead, double share, double over, double target) {
        if (Math.min(plain(limit, d, lead), between(limit, d, at, share, over)) <= target) return;
        double first = plain(own, d, lead);
        double second = between(own, d, at, share, over);
        boolean simple = first <= second;
        double slack = Math.max(0.0, target - (simple ? first : second) - SPARE);
        double weight = simple ? lead : over;
        double faster = weight > 0.0 ? 0.5 * slack / weight : 0.0;
        double further = slack - weight * faster;
        if (weight > 0.0) speed(d, own.speeds[d] + faster);
        if (simple) {
            row(d * COUNT, own.rows[d * COUNT] + further);
            return;
        }
        row(d * COUNT + at, own.rows[d * COUNT + at] + further);
        if (share > 0.0) row(d * COUNT + at + 1, own.rows[d * COUNT + at + 1] + further);
    }

    private void runs(int e) {
        int back = (2 * e + 4) % SIDES;
        speed(2 * e, own.speeds[2 * e]);
        speed(back, own.speeds[back]);
        for (int c = 0; c < COUNT; c++) row(back * COUNT + c, own.rows[back * COUNT + c]);
        for (int g = 0; g < RUN; g++) run(e * RUN + g, own.runs[e * RUN + g]);
    }

    private void speeds(ExactBackField.Most then, int kind, int n, int d, double target) {
        double steep = field.steep[kind][n];
        double push = field.pushSteep[kind][n];
        if (steep * limit.speeds[d] + push <= target) return;
        if (steep * own.speeds[d] + push <= target) {
            speed(d, Math.max(own.speeds[d], (target - push) / steep - SPARE));
            return;
        }
        if ((d & 1) == 0) {
            runs(d >> 1);
            return;
        }
        int a = d - 1;
        int b = (d + 1) % SIDES;
        double slack = Math.max(0.0, target / ExactBackField.HALF_ROOT - then.speeds[a] - then.speeds[b] - SPARE);
        speeds(then, kind, n, a, then.speeds[a] + 0.5 * slack);
        speeds(then, kind, n, b, then.speeds[b] + 0.5 * slack);
    }

    private void rows(ExactBackField.Most then, ExactBackField.Push p, int kind, int n, int to, int d, int c, double target) {
        double far = Math.min(plain(own, d, p.lead[c]), between(own, d, p.at[c], p.share[c], p.over[c])) + p.more[c];
        if (far <= target) {
            far(d, p.at[c], p.lead[c], p.share[c], p.over[c], target - p.more[c]);
            return;
        }
        double rest = target - field.ends[to][d];
        double past = field.past(to);
        double fast = (rest - ExactBackField.ROOM) / (1.0 / field.keep(kind, n) + LEADS[c]);
        if (past <= rest) fast = Math.max(fast, LEADS[c] > 0.0 ? (rest - past) / LEADS[c] : LOT);
        speeds(then, kind, n, d, Math.max(then.speeds[d], fast - SPARE));
    }

    boolean skips(int kind, int n, int to, double[] need) {
        return sides != 0 && ExactBackField.falls(limit, field.pushed(kind, n, to), need, sides);
    }

    void fails(int kind, int n, int to, double[] need, ExactBackField.Most then, ExactBackField.Most refused) {
        ExactBackField.Push p = field.pushed(kind, n, to);
        if (then == null) {
            falls(p, to, need);
            return;
        }
        if (refused == null) {
            int best = -1;
            double most = 0.0;
            for (int r = 0; r < need.length; r++) {
                double slack = need[r] - ExactBackField.ROOM - then.rows[r];
                if (slack <= most) continue;
                most = slack;
                best = r;
            }
            rows(then, p, kind, n, to, best / COUNT, best % COUNT, Math.max(then.rows[best], need[best] - ExactBackField.ROOM - SPARE));
            return;
        }
        for (int r = 0; r < need.length; r++) {
            if (refused.rows[r] < LOT) rows(then, p, kind, n, to, r / COUNT, r % COUNT, refused.rows[r]);
        }
        for (int d = 0; d < SIDES; d++) if (refused.speeds[d] < LOT) speeds(then, kind, n, d, refused.speeds[d]);
        for (int e = 0; e < 4; e++) {
            for (int g = 0; g < RUN; g++) {
                double target = refused.runs[e * RUN + g];
                if (target >= LOT) continue;
                if (own.after(field.runs[kind][n], e, g) <= target) {
                    runs(e);
                    continue;
                }
                int back = (2 * e + 4) % SIDES;
                rows(then, p, kind, n, to, back, 0, then.rows[back * COUNT]);
                speeds(then, kind, n, 2 * e, then.speeds[2 * e]);
            }
        }
    }

    private void falls(ExactBackField.Push p, int to, double[] need) {
        int best = -1;
        double most = 0.0;
        for (int d = 0; d < SIDES; d++) {
            for (int c = 0; c < COUNT; c++) {
                double target = need[d * COUNT + c] - p.more[c] - ExactBackField.ROOM;
                double slack = target - Math.min(plain(own, d, p.lead[c]), between(own, d, p.at[c], p.share[c], p.over[c]));
                if (slack <= most) continue;
                most = slack;
                best = d * COUNT + c;
            }
        }
        int edge = -1;
        for (int d = 0; d < SIDES; d++) {
            double target = field.rects[to][d] - ExactBackField.ROOM - p.earlyMore;
            if (Math.min(plain(limit, d, p.early), between(limit, d, p.earlyAt, p.earlyShare, p.earlyOver)) < target) return;
            double slack = target - Math.min(plain(own, d, p.early), between(own, d, p.earlyAt, p.earlyShare, p.earlyOver));
            if (slack <= most) continue;
            most = slack;
            edge = d;
        }
        if (edge >= 0) {
            far(edge, p.earlyAt, p.early, p.earlyShare, p.earlyOver, field.rects[to][edge] - ExactBackField.ROOM - p.earlyMore - SPARE);
            return;
        }
        int c = best % COUNT;
        far(best / COUNT, p.at[c], p.lead[c], p.share[c], p.over[c], need[best] - p.more[c] - ExactBackField.ROOM - SPARE);
    }

    void hangs(ExactBackField.Most held, double[][] grips, ExactBackField.Most refused) {
        for (int r = 0; r < refused.rows.length; r++) if (refused.rows[r] < LOT) hangs(grips, r / COUNT, r % COUNT, refused.rows[r]);
        for (int d = 0; d < SIDES; d++) if (refused.speeds[d] < LOT) hangs(d, refused.speeds[d]);
        for (int e = 0; e < 4; e++) {
            for (int g = 0; g < RUN; g++) {
                double target = refused.runs[e * RUN + g];
                if (target >= LOT) continue;
                double more = RUNS[g] * ExactBackField.AIR;
                if (own.runs[e * RUN + g] + more <= target) {
                    run(e * RUN + g, Math.max(own.runs[e * RUN + g], target - more - SPARE));
                    continue;
                }
                int back = (2 * e + 4) % SIDES;
                hangs(grips, back, 0, held.rows[back * COUNT]);
                hangs(2 * e, held.speeds[2 * e]);
            }
        }
    }

    private void hangs(int d, double target) {
        if (ExactBackField.hanging(d) <= target) return;
        speed(d, Math.max(own.speeds[d], target - ExactBackField.AIR - SPARE));
    }

    private void hangs(double[][] grips, int d, int c, double target) {
        double more = LEADS[c] * ExactBackField.AIR;
        double mine = own.rows[d * COUNT + c];
        if (mine + more <= target) {
            row(d * COUNT + c, Math.max(mine, target - more - SPARE));
            return;
        }
        if (own.rows[d * COUNT] < ExactBackField.gripped(grips, d)) row(d * COUNT, own.rows[d * COUNT]);
        if (LEADS[c] > 0.0 && own.speeds[d] + ExactBackField.AIR < ExactBackField.hanging(d)) speed(d, own.speeds[d]);
    }
}
