package de.legoshi.parkourcalc.core.routesearch;

final class WindowMath {

    private static final int ACTIVE_ROUNDS = 12;
    private static final double ACTIVE_EDGE = 1.0e-13;
    private static final double FLOPS_PER_TICK = 1000.0;

    private double flops;

    long work() {
        return (long) (flops / FLOPS_PER_TICK);
    }

    double[] hingeStep(double[][] rows, double[] values, int rowCount, int size, double damping) {
        boolean[] active = new boolean[rowCount];
        for (int k = 0; k < rowCount; k++) {
            active[k] = values[k] > 0.0;
        }
        int[] index = new int[rowCount];
        double[] step = new double[size];
        for (int round = 0; round < ACTIVE_ROUNDS; round++) {
            int count = 0;
            for (int k = 0; k < rowCount; k++) {
                if (active[k]) {
                    index[count++] = k;
                }
            }
            if (count == 0) {
                step = new double[size];
            } else if (count <= size) {
                step = dualStep(rows, values, index, count, size, damping);
            } else {
                step = primalStep(rows, values, index, count, size, damping);
            }
            boolean changed = false;
            for (int k = 0; k < rowCount; k++) {
                double[] row = rows[k];
                double v = values[k];
                for (int j = 0; j < size; j++) {
                    v += row[j] * step[j];
                }
                boolean now = v > ACTIVE_EDGE;
                changed |= now != active[k];
                active[k] = now;
            }
            flops += (double) rowCount * size;
            if (!changed) {
                break;
            }
        }
        return step;
    }

    private double[] dualStep(double[][] rows, double[] values, int[] index, int count, int size, double damping) {
        double[][] gram = new double[count][count];
        double[] right = new double[count];
        for (int i = 0; i < count; i++) {
            double[] a = rows[index[i]];
            right[i] = values[index[i]];
            for (int j = 0; j <= i; j++) {
                double[] b = rows[index[j]];
                double sum = 0.0;
                for (int l = 0; l < size; l++) {
                    sum += a[l] * b[l];
                }
                gram[i][j] = sum;
            }
        }
        flops += 0.5 * count * count * size;
        double[] y = cholesky(gram, right, damping);
        double[] step = new double[size];
        for (int i = 0; i < count; i++) {
            double[] a = rows[index[i]];
            for (int l = 0; l < size; l++) {
                step[l] -= a[l] * y[i];
            }
        }
        return step;
    }

    private double[] primalStep(double[][] rows, double[] values, int[] index, int count, int size, double damping) {
        double[][] hessian = new double[size][size];
        double[] right = new double[size];
        for (int i = 0; i < count; i++) {
            double[] a = rows[index[i]];
            double v = values[index[i]];
            for (int j = 0; j < size; j++) {
                double u = a[j];
                if (u == 0.0) {
                    continue;
                }
                right[j] -= u * v;
                double[] h = hessian[j];
                for (int l = 0; l <= j; l++) {
                    h[l] += u * a[l];
                }
            }
        }
        flops += 0.5 * count * size * size;
        return cholesky(hessian, right, damping);
    }

    double[] cholesky(double[][] matrix, double[] right, double damping) {
        int n = right.length;
        flops += (double) n * n * n / 6.0;
        double[][] lower = new double[n][n];
        for (int i = 0; i < n; i++) {
            double[] row = lower[i];
            for (int j = 0; j <= i; j++) {
                double[] other = lower[j];
                double sum = matrix[i][j] + (i == j ? damping : 0.0);
                for (int k = 0; k < j; k++) {
                    sum -= row[k] * other[k];
                }
                row[j] = i == j ? Math.sqrt(Math.max(sum, 1.0e-300)) : sum / other[j];
            }
        }
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = right[i];
            for (int k = 0; k < i; k++) {
                sum -= lower[i][k] * y[k];
            }
            y[i] = sum / lower[i][i];
        }
        for (int i = n - 1; i >= 0; i--) {
            double sum = y[i];
            for (int k = i + 1; k < n; k++) {
                sum -= lower[k][i] * y[k];
            }
            y[i] = sum / lower[i][i];
        }
        return y;
    }
}
