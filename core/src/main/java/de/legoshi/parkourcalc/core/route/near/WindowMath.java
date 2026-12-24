package de.legoshi.parkourcalc.core.route.near;

import java.util.Arrays;

public final class WindowMath {

    public static final class Rows {
        final double[][] rows;
        final double[][] columns;
        final double[][] gram;
        final int count;
        final int size;

        private Rows(double[][] rows, int count, int size) {
            this.rows = rows;
            this.count = count;
            this.size = size;
            this.columns = new double[size][count];
            this.gram = new double[count][];
            for (int k = 0; k < count; k++) {
                double[] row = rows[k];
                for (int l = 0; l < size; l++) {
                    columns[l][k] = row[l];
                }
            }
        }
    }

    private static final int ACTIVE_ROUNDS = 12;
    private static final double ACTIVE_EDGE = 1.0e-13;
    private static final double FLOPS_PER_TICK = 1000.0;

    private double[][] triangle = new double[0][0];
    private int[] joined = new int[0];
    private double[][] square = new double[0][0];

    private double[] solved = new double[0];
    private double[] inner = new double[0];
    private double flops;

    long work() {
        return (long) (flops / FLOPS_PER_TICK);
    }

    void count(double more) {
        flops += more;
    }

    public Rows rows(double[][] rows, int count, int size) {
        flops += (double) count * size;
        return new Rows(rows, count, size);
    }

    public double[] hingeStep(Rows matrix, double[] values, double damping) {
        int rowCount = matrix.count;
        int size = matrix.size;
        boolean[] active = new boolean[rowCount];
        for (int k = 0; k < rowCount; k++) {
            active[k] = values[k] > 0.0;
        }
        int[] index = new int[rowCount];
        double[] step = new double[size];
        double[] after = new double[rowCount];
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
                step = dualStep(matrix, values, index, count, damping);
            } else {
                step = primalStep(matrix.rows, values, index, count, size, damping);
            }
            System.arraycopy(values, 0, after, 0, rowCount);
            for (int l = 0; l < size; l++) {
                addScaled(after, step[l], matrix.columns[l], rowCount);
            }
            boolean changed = false;
            for (int k = 0; k < rowCount; k++) {
                boolean now = after[k] > ACTIVE_EDGE;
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

    private static void addScaled(double[] to, double factor, double[] from, int length) {
        for (int i = 0; i < length; i++) {
            to[i] += factor * from[i];
        }
    }

    private double[] gram(Rows matrix, int row) {
        double[] out = matrix.gram[row];
        if (out == null) {
            out = new double[matrix.count];
            double[] values = matrix.rows[row];
            for (int l = 0; l < matrix.size; l++) {
                if (values[l] != 0.0) {
                    addScaled(out, values[l], matrix.columns[l], matrix.count);
                    flops += matrix.count;
                }
            }
            matrix.gram[row] = out;
        }
        return out;
    }

    private double[] dualStep(Rows matrix, double[] values, int[] index, int count, double damping) {
        double[][] gram = new double[count][count];
        double[] right = new double[count];
        for (int i = 0; i < count; i++) {
            double[] all = gram(matrix, index[i]);
            right[i] = values[index[i]];
            for (int j = 0; j <= i; j++) {
                gram[i][j] = all[index[j]];
            }
        }
        double[] y = cholesky(gram, right, damping);
        double[] step = new double[matrix.size];
        for (int i = 0; i < count; i++) {
            addScaled(step, -y[i], matrix.rows[index[i]], matrix.size);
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
                addScaled(hessian[j], u, a, j + 1);
            }
        }
        flops += 0.5 * count * size * size;
        return cholesky(hessian, right, damping);
    }

    double[][] square(int n) {
        if (square.length < n) {
            square = new double[n + 8][n + 8];
        }
        for (int i = 0; i < n; i++) {
            Arrays.fill(square[i], 0, n, 0.0);
        }
        return square;
    }

    double[] cholesky(double[][] matrix, double[] right, double damping) {
        int all = right.length;
        flops += (double) all * all * all / 6.0;
        if (triangle.length < all) {
            triangle = new double[all + 8][all + 8];
            joined = new int[all + 8];
        }
        double[][] upper = triangle;
        solved = solved.length == all ? solved : new double[all];
        double[] out = solved;
        Arrays.fill(out, 0.0);
        int n = join(matrix, right, damping, out);
        int[] index = joined;
        for (int i = 0; i < n; i++) {
            double[] row = matrix[index[i]];
            if (n == all) {
                for (int j = 0; j <= i; j++) {
                    upper[j][i] = row[j];
                }
            } else {
                for (int j = 0; j <= i; j++) {
                    upper[j][i] = row[index[j]];
                }
            }
            upper[i][i] += damping;
        }
        for (int k = 0; k < n; k++) {
            double[] pivot = upper[k];
            double root = Math.sqrt(Math.max(pivot[k], 1.0e-300));
            pivot[k] = root;
            for (int j = k + 1; j < n; j++) {
                pivot[j] /= root;
            }
            for (int i = k + 1; i < n; i++) {
                subtractScaled(upper[i], pivot[i], pivot, i, n);
            }
        }
        inner = n == all || inner.length >= n ? inner : new double[n + 8];
        double[] y = n == all ? out : inner;
        for (int i = 0; i < n; i++) {
            y[i] = right[index[i]];
        }
        for (int i = 0; i < n; i++) {
            y[i] /= upper[i][i];
            subtractScaled(y, y[i], upper[i], i + 1, n);
        }
        for (int i = n - 1; i >= 0; i--) {
            double[] row = upper[i];
            double sum = y[i];
            for (int k = i + 1; k < n; k++) {
                sum -= row[k] * y[k];
            }
            y[i] = sum / row[i];
        }
        for (int i = 0; i < n && y != out; i++) {
            out[index[i]] = y[i];
        }
        return out;
    }

    private int join(double[][] matrix, double[] right, double damping, double[] out) {
        int all = right.length;
        int[] index = joined;
        Arrays.fill(index, 0, all, 0);
        int found = 0;
        for (int i = all - 1; i > 0 && found < all; i--) {
            double[] row = matrix[i];
            for (int j = 0; j < i; j++) {
                if (row[j] != 0.0) {
                    found += 2 - index[i] - index[j];
                    index[i] = 1;
                    index[j] = 1;
                }
            }
        }
        int n = 0;
        for (int i = 0; i < all; i++) {
            if (index[i] != 0) {
                index[n++] = i;
            } else {
                double root = Math.sqrt(Math.max(matrix[i][i] + damping, 1.0e-300));
                out[i] = right[i] / root / root;
            }
        }
        return n;
    }

    private static void subtractScaled(double[] to, double factor, double[] from, int start, int end) {
        if (factor == 0.0) {
            return;
        }
        for (int i = start; i < end; i++) {
            to[i] -= factor * from[i];
        }
    }
}
