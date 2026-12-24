package de.legoshi.parkourcalc.core.routesearch;

final class QuickTrig {

    private static final double QUARTERS = 0.6366197723675814;
    private static final double HIGH = 1.5707963267341256;
    private static final double LOW = 6.077100506506192e-11;

    private QuickTrig() {
    }

    static double sin(double x) {
        return at(x, 0);
    }

    static double cos(double x) {
        return at(x, 1);
    }

    private static double at(double x, int more) {
        double turns = x * QUARTERS;
        int k = (int) (turns < 0.0 ? turns - 0.5 : turns + 0.5);
        double r = x - k * HIGH - k * LOW;
        double z = r * r;
        int quarter = k + more & 3;
        double out = (quarter & 1) == 0
                ? r + r * z * (-1.66666666666666324348e-01 + z * (8.33333333332248946124e-03 + z * (-1.98412698298579493134e-04 + z * (2.75573137070700676789e-06 + z * (-2.50507602534068634195e-08 + z * 1.58969099521155010221e-10)))))
                : 1.0 - 0.5 * z + z * z * (4.16666666666666019037e-02 + z * (-1.38888888888741095749e-03 + z * (2.48015872894767294178e-05 + z * (-2.75573143513906633035e-07 + z * (2.08757232129817482790e-09 + z * -1.13596475577881948265e-11)))));
        return quarter < 2 ? out : -out;
    }
}
