package de.legoshi.parkourcalc.core.anglesolver.solver;

final class SpdCholesky {

    private SpdCholesky() {
    }

    static boolean factor(double[][] a, double[][] l, int n, double diagAdd) {
        for (int i = 0; i < n; i++) {
            double[] ai = a[i];
            double[] li = l[i];
            int j = 0;
            for (; j + 1 < i; j += 2) {
                double[] lj0 = l[j];
                double[] lj1 = l[j + 1];
                double s0 = ai[j];
                double s1 = ai[j + 1];
                for (int k = 0; k < j; k++) {
                    double lik = li[k];
                    s0 -= lik * lj0[k];
                    s1 -= lik * lj1[k];
                }
                double lij = s0 / lj0[j];
                li[j] = lij;
                s1 -= lij * lj1[j];
                li[j + 1] = s1 / lj1[j + 1];
            }
            if (j < i) {
                double[] lj = l[j];
                double s = ai[j];
                for (int k = 0; k < j; k++) s -= li[k] * lj[k];
                li[j] = s / lj[j];
            }
            double s = ai[i] + diagAdd;
            for (int k = 0; k < i; k++) {
                double lik = li[k];
                s -= lik * lik;
            }
            if (s <= 0.0) return false;
            li[i] = StrictMath.sqrt(s);
        }
        return true;
    }

    static boolean factor(double[] a, double[] l, int stride, int n, double diagAdd) {
        for (int i = 0; i < n; i++) {
            int iOff = i * stride;
            int j = 0;
            for (; j + 1 < i; j += 2) {
                int j0Off = j * stride;
                int j1Off = j0Off + stride;
                double s0 = a[iOff + j];
                double s1 = a[iOff + j + 1];
                for (int k = 0; k < j; k++) {
                    double lik = l[iOff + k];
                    s0 -= lik * l[j0Off + k];
                    s1 -= lik * l[j1Off + k];
                }
                double lij = s0 / l[j0Off + j];
                l[iOff + j] = lij;
                s1 -= lij * l[j1Off + j];
                l[iOff + j + 1] = s1 / l[j1Off + j + 1];
            }
            if (j < i) {
                int jOff = j * stride;
                double s = a[iOff + j];
                for (int k = 0; k < j; k++) s -= l[iOff + k] * l[jOff + k];
                l[iOff + j] = s / l[jOff + j];
            }
            double s = a[iOff + i] + diagAdd;
            for (int k = 0; k < i; k++) {
                double lik = l[iOff + k];
                s -= lik * lik;
            }
            if (s <= 0.0) return false;
            l[iOff + i] = StrictMath.sqrt(s);
        }
        return true;
    }

    static void solveInPlace(double[][] l, double[] x, int n) {
        for (int i = 0; i < n; i++) {
            double[] li = l[i];
            double s = x[i];
            for (int k = 0; k < i; k++) s -= li[k] * x[k];
            x[i] = s / li[i];
        }
        for (int i = n - 1; i >= 0; i--) {
            double s = x[i];
            for (int k = i + 1; k < n; k++) s -= l[k][i] * x[k];
            x[i] = s / l[i][i];
        }
    }

    static void solveInPlace(double[] l, int stride, double[] x, int n) {
        for (int i = 0; i < n; i++) {
            int iOff = i * stride;
            double s = x[i];
            for (int k = 0; k < i; k++) s -= l[iOff + k] * x[k];
            x[i] = s / l[iOff + i];
        }
        for (int i = n - 1; i >= 0; i--) {
            double s = x[i];
            for (int k = i + 1; k < n; k++) s -= l[k * stride + i] * x[k];
            x[i] = s / l[i * stride + i];
        }
    }
}
