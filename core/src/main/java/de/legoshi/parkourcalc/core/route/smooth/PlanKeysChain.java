package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.Arrays;

final class PlanKeysChain {

    static final int LEANS = 3;
    private static final int SETS = PlanCalmModel.STILL;
    private static final int STATES = SETS * LEANS;
    private static final int SPREAD = 2 * LEANS - 1;
    private static final int[] EIGHTH = new int[SETS];

    static {
        for (int set = 0; set < SETS; set++) {
            EIGHTH[set] = (int) Math.round(PlanCalmModel.SIDE[set] / 45.0) & 7;
        }
    }

    private final PlanCalmModel model;
    private final double start;
    private final double swap;
    private final int[][] from;
    private double[] cost = new double[STATES];
    private double[] nextCost = new double[STATES];
    private final double[] bend = new double[8 * SPREAD];
    private final double[] lowest = new double[SETS];
    private final double[] leanSin = new double[LEANS];
    private final double[] leanCos = new double[LEANS];

    PlanKeysChain(PlanCalmModel model, double start, double swap) {
        this.model = model;
        this.start = start;
        this.swap = swap;
        from = new int[model.n][STATES];
    }

    private static double softCost(double d, double soft) {
        return Math.sqrt(d * d + soft * soft) - soft + PlanCalm.steep(d);
    }

    private static double facing(double push, int state, double lean) {
        return push - PlanCalmModel.SIDE[state / LEANS] + lean * (state % LEANS - 1);
    }

    void rekey(double[] yaw, int[] sets, int first, int until, double lean, double worth, double[] taste, double soft) {
        double begin = first == 0 ? start : yaw[first - 1];
        int before = first == 0 ? 0 : sets[first - 1];
        double tilt = Angles.rad(lean);
        for (int j = 0; j < LEANS; j++) {
            leanSin[j] = StrictMath.sin(tilt * (j - 1));
            leanCos[j] = StrictMath.cos(tilt * (j - 1));
        }
        Arrays.fill(cost, 0.0);
        boolean sprints = model.sprintsAtStart;
        for (int t = 0; t < first; t++) {
            sprints = model.sprintsAfter(t, sets[t], sprints);
        }
        boolean moved = false;
        double last = 0.0;
        for (int t = first; t < until; t++) {
            int now = sets[t];
            int[] back = from[t - first];
            if (now == PlanCalmModel.STILL) {
                for (int k = 0; k < STATES; k++) {
                    back[k] = k;
                }
                sprints = false;
                continue;
            }
            double push = yaw[t] + PlanCalmModel.SIDE[now];
            if (t == first || !moved) {
                open(t, first, before, begin, push, lean, soft, back);
            } else {
                link(push - last, lean, soft, back);
            }
            moved = true;
            last = push;
            taste(t, push, now, sprints, worth, taste);
            sprints = model.sprintsAfter(t, now, sprints);
            double[] old = cost;
            cost = nextCost;
            nextCost = old;
        }
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int k = 0; k < STATES; k++) {
            double c = cost[k];
            if (until < sets.length) {
                double face = moved ? facing(last, k, lean) : begin;
                c += softCost(PlanCalm.wrap(yaw[until] - face), soft) + (sets[until] == k / LEANS ? 0.0 : swap);
            }
            if (c < least) {
                least = c;
                best = k;
            }
        }
        for (int t = until - 1; t >= first; t--) {
            int now = sets[t];
            if (now != PlanCalmModel.STILL) {
                int set = best / LEANS;
                yaw[t] = yaw[t] + PlanCalmModel.SIDE[now] - PlanCalmModel.SIDE[set] + lean * (best % LEANS - 1);
                sets[t] = set;
            }
            best = from[t - first][best];
        }
    }

    private void open(int t, int first, int before, double begin, double push, double lean, double soft, int[] back) {
        for (int k = 0; k < STATES; k++) {
            int set = k / LEANS;
            double turn = softCost(PlanCalm.wrap(facing(push, k, lean) - begin), soft);
            double least = turn + (t == first && before != set ? swap : 0.0);
            nextCost[k] = least;
            back[k] = k;
        }
    }

    private void link(double turned, double lean, double soft, int[] back) {
        for (int side = 0; side < 8; side++) {
            for (int j = 0; j < SPREAD; j++) {
                bend[side * SPREAD + j] = softCost(PlanCalm.wrap(turned - 45.0 * side + lean * (j - LEANS + 1)), soft);
            }
        }
        double[] known = cost;
        double[] table = bend;
        double[] low = lowest;
        for (int old = 0; old < SETS; old++) {
            low[old] = Math.min(known[old * LEANS], Math.min(known[old * LEANS + 1], known[old * LEANS + 2])) + swap;
        }
        for (int set = 0; set < SETS; set++) {
            for (int j = 0; j < LEANS; j++) {
                int k = set * LEANS + j;
                double least = known[k] + table[LEANS - 1];
                int best = k;
                for (int old = 0; old < SETS; old++) {
                    if (old != set && low[old] >= least) {
                        continue;
                    }
                    int at = (EIGHTH[set] - EIGHTH[old] & 7) * SPREAD + j + LEANS - 1;
                    double extra = old == set ? 0.0 : swap;
                    int q = old * LEANS;
                    double a = known[q] + table[at] + extra;
                    double b = known[q + 1] + table[at - 1] + extra;
                    double c = known[q + 2] + table[at - 2] + extra;
                    if (a < least) {
                        least = a;
                        best = q;
                    }
                    if (b < least) {
                        least = b;
                        best = q + 1;
                    }
                    if (c < least) {
                        least = c;
                        best = q + 2;
                    }
                }
                back[k] = best;
                nextCost[k] = least;
            }
        }
    }

    private void taste(int t, double push, int now, boolean sprints, double worth, double[] taste) {
        double rad = Angles.rad(push);
        double sin = StrictMath.sin(rad);
        double cos = StrictMath.cos(rad);
        double full = size(t, now, sprints);
        double kick = boost(t, now, sprints);
        double wantX = -sin * full - sine(sin, cos, now) * kick;
        double wantZ = cos * full + cosine(sin, cos, now) * kick;
        double unit = worth / (wantX * wantX + wantZ * wantZ);
        boolean leans = model.leans(t);
        for (int set = 0; set < SETS; set++) {
            double none = leans && set == PlanCalmModel.STILL ? PlanCalm.NONE : 0.0;
            double size = size(t, set, sprints);
            double boost = boost(t, set, sprints);
            for (int j = 0; j < LEANS; j++) {
                double s = sin * leanCos[j] + cos * leanSin[j];
                double c = cos * leanCos[j] - sin * leanSin[j];
                double x = -s * size - wantX;
                double z = c * size - wantZ;
                if (boost != 0.0) {
                    x -= sine(s, c, set) * boost;
                    z += cosine(s, c, set) * boost;
                }
                nextCost[set * LEANS + j] += none + taste[set] + unit * (x * x + z * z);
            }
        }
    }

    private static double sine(double sin, double cos, int set) {
        return sin * PlanCalmModel.SIDE_COS[set] - cos * PlanCalmModel.SIDE_SIN[set];
    }

    private static double cosine(double sin, double cos, int set) {
        return cos * PlanCalmModel.SIDE_COS[set] + sin * PlanCalmModel.SIDE_SIN[set];
    }

    private double boost(int t, int set, boolean sprints) {
        return model.jumps[t] && model.sprintsAfter(t, set, sprints) ? PlanCalmModel.BOOST : 0.0;
    }

    private double size(int t, int set, boolean sprints) {
        boolean fast = !model.wet[t] && (model.ground[t] ? model.sprintsAfter(t, set, sprints) : sprints);
        return model.pace[t] * (fast ? PlanCalmModel.FAST : 1.0) * PlanCalmModel.length(set, model.sneaks[t]);
    }
}
