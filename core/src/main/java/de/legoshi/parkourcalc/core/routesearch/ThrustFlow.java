package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class ThrustFlow {

    private static final double IDLE_WEIGHT = 0.15;
    private static final int SWEEPS = 60;
    private static final int LOOK_ALL = 6;
    private static final double SETTLED = 1.0e-7;

    final int n;
    final double[][] weight;
    final boolean[][] keeps;
    final boolean[][] clamped;
    private final int[] rows = new int[2];
    private final int[][] from = new int[2][];
    private final int[][] end = new int[2][];
    private final double[][] bound = new double[2][];
    private final double[][] length = new double[2][];
    private final double[][][] line = new double[2][][];
    private final double[][] pull = new double[2][];
    private final int[][] model = new int[2][];

    private final boolean through;
    double[] firm;

    ThrustFlow(PlanCalmModel model, PlanCalmModel.Path path, boolean through) {
        this.through = through;
        n = model.n;
        weight = new double[2][n];
        keeps = new boolean[2][n];
        clamped = new boolean[2][n];
        lean(model, path);
    }

    boolean leans(PlanCalmModel.Path path) {
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                if (keeps[i][t] != path.keeps[i][t] || clamped[i][t] != path.clamped[i][t]) {
                    return false;
                }
            }
        }
        return true;
    }

    void lean(PlanCalmModel model, PlanCalmModel.Path path) {
        for (int i = 0; i < 2; i++) {
            System.arraycopy(path.keeps[i], 0, keeps[i], 0, n);
            System.arraycopy(path.clamped[i], 0, clamped[i], 0, n);
            rows[i] = 0;
            weights(model, path, i);
            gather(model, path, i);
        }
    }

    private void weights(PlanCalmModel model, PlanCalmModel.Path path, int i) {
        double later = 1.0;
        for (int t = n - 1; t >= 0; t--) {
            double gain;
            if (model.hit[i][t] != 0) {
                gain = 0.0;
                weight[i][t] = IDLE_WEIGHT;
            } else {
                double on = t + 1 < n && (through || path.keeps[i][t + 1]) ? model.drag[t] * later : 0.0;
                gain = path.clamped[i][t] ? 0.0 : model.slows[t] * (1.0 + on);
                weight[i][t] = Math.max(IDLE_WEIGHT, gain * gain);
            }
            weight[i][t] *= firm == null ? 1.0 : firm[t];
            later = gain;
        }
    }

    private void gather(PlanCalmModel model, PlanCalmModel.Path path, int i) {
        int most = 0;
        for (int k = 0; k < model.count; k++) {
            most += model.axis[k] == i ? 1 : 0;
        }
        from[i] = new int[most];
        end[i] = new int[most];
        bound[i] = new double[most];
        length[i] = new double[most];
        line[i] = new double[most][];
        pull[i] = new double[most];
        this.model[i] = new int[most];
        double[] gain = new double[n];
        for (int k = 0; k < model.count; k++) {
            if (model.axis[k] != i) {
                continue;
            }
            Arrays.fill(gain, 0.0);
            int until = model.end(k);
            int first = gains(model, path, k, i, gain);
            double sum = 0.0;
            double at = 0.0;
            for (int t = first; t < until; t++) {
                gain[t] *= model.sign[k];
                sum += gain[t] * gain[t] / weight[i][t];
                at += gain[t] * path.thrust[i][t];
            }
            int row = rows[i]++;
            from[i][row] = first;
            this.model[i][row] = k;
            end[i][row] = until;
            line[i][row] = Arrays.copyOfRange(gain, first, until);
            bound[i][row] = at - path.miss[k];
            length[i][row] = Math.max(1.0e-12, sum);
        }
    }

    private int gains(PlanCalmModel model, PlanCalmModel.Path path, int k, int i, double[] gain) {
        int what = model.kind[k];
        double position = what == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double moving = 0.0;
        int t = model.tick[k] - 1;
        if (what == PlanCalmModel.REACH) {
            t = model.tick[k];
            moving = 1.0;
        } else if (what != PlanCalmModel.PLACE) {
            t = model.tick[k];
            double own = what == PlanCalmModel.RAW ? path.clamped[i][t] ? 0.0 : model.slows[t] : 1.0;
            gain[t] = own;
            moving = through || path.keeps[i][t] ? own : 0.0;
            t--;
        }
        for (; t >= 0 && model.hit[i][t] == 0; t--) {
            double own = path.clamped[i][t] ? 0.0 : model.slows[t] * ((model.stuck[i][t] ? 0.0 : position) + model.drag[t] * moving);
            gain[t] = own;
            moving = through || path.keeps[i][t] ? own : 0.0;
        }
        return t + 1;
    }

    double nearest(double[][] want, double[][] out) {
        double far = 0.0;
        for (int i = 0; i < 2; i++) {
            far = Math.max(far, nearest(i, want[i], out[i]));
        }
        return far;
    }

    void slope(double[] miss, double stiff, double[][] out) {
        for (int i = 0; i < 2; i++) {
            Arrays.fill(out[i], 0.0);
            for (int row = 0; row < rows[i]; row++) {
                double over = miss[model[i][row]];
                if (over <= 0.0) {
                    continue;
                }
                double[] gain = line[i][row];
                for (int t = 0; t < gain.length; t++) {
                    out[i][from[i][row] + t] += 2.0 * stiff * over * gain[t];
                }
            }
        }
    }

    int row(int i, int row) {
        return model[i][row];
    }

    int rows(int i) {
        return rows[i];
    }

    double[] line(int i, int row) {
        return line[i][row];
    }

    int from(int i, int row) {
        return from[i][row];
    }

    int size() {
        return rows[0] + rows[1];
    }

    void excess(double[][] thrust, double[] out) {
        int at = 0;
        for (int i = 0; i < 2; i++) {
            for (int row = 0; row < rows[i]; row++) {
                double[] gain = line[i][row];
                double sum = -bound[i][row];
                for (int t = 0; t < gain.length; t++) {
                    sum += gain[t] * thrust[i][from[i][row] + t];
                }
                out[at++] = sum;
            }
        }
    }

    void pull(double[] worth, double[][] out) {
        int at = 0;
        for (int i = 0; i < 2; i++) {
            Arrays.fill(out[i], 0.0);
            for (int row = 0; row < rows[i]; row++) {
                double by = worth[at++];
                if (by == 0.0) {
                    continue;
                }
                double[] gain = line[i][row];
                for (int t = 0; t < gain.length; t++) {
                    out[i][from[i][row] + t] += by * gain[t];
                }
            }
        }
    }

    void pullOf(double[] known, double[][] out) {
        for (int i = 0; i < 2; i++) {
            Arrays.fill(out[i], 0.0);
            for (int row = 0; row < rows[i]; row++) {
                double by = known[model[i][row]];
                if (by == 0.0) {
                    continue;
                }
                double[] gain = line[i][row];
                for (int t = 0; t < gain.length; t++) {
                    out[i][from[i][row] + t] += by * gain[t];
                }
            }
        }
    }

    double[] order(double[] known) {
        double[] out = new double[size()];
        int at = 0;
        for (int i = 0; i < 2; i++) {
            for (int row = 0; row < rows[i]; row++) {
                out[at++] = known[model[i][row]];
            }
        }
        return out;
    }

    void forget() {
        Arrays.fill(pull[0], 0.0);
        Arrays.fill(pull[1], 0.0);
    }

    void scale(double by) {
        for (int i = 0; i < 2; i++) {
            for (int k = 0; k < rows[i]; k++) {
                pull[i][k] *= by;
            }
        }
    }

    private double nearest(int i, double[] want, double[] out) {
        System.arraycopy(want, 0, out, 0, n);
        double[] pulls = pull[i];
        double[] heavy = weight[i];
        for (int k = 0; k < rows[i]; k++) {
            if (pulls[k] > 0.0) {
                shift(i, k, pulls[k], out, heavy);
            }
        }
        double worst = 0.0;
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            boolean all = sweep % LOOK_ALL == 0;
            worst = 0.0;
            for (int k = 0; k < rows[i]; k++) {
                if (!all && pulls[k] == 0.0) {
                    continue;
                }
                double[] gain = line[i][k];
                int first = from[i][k];
                double at = -bound[i][k];
                for (int t = 0; t < gain.length; t++) {
                    at += gain[t] * out[first + t];
                }
                double next = Math.max(0.0, pulls[k] + at / length[i][k]);
                double step = next - pulls[k];
                if (step != 0.0) {
                    pulls[k] = next;
                    shift(i, k, step, out, heavy);
                    worst = Math.max(worst, Math.abs(step) * length[i][k]);
                }
            }
            if (worst < SETTLED && all) {
                break;
            }
        }
        return worst;
    }

    private void shift(int i, int k, double by, double[] out, double[] heavy) {
        double[] gain = line[i][k];
        int first = from[i][k];
        for (int t = 0; t < gain.length; t++) {
            out[first + t] -= by * gain[t] / heavy[first + t];
        }
    }
}
