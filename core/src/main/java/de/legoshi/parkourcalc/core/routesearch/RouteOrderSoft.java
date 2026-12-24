package de.legoshi.parkourcalc.core.routesearch;

final class RouteOrderSoft {

    private static final double LN2_HIGH = 6.93147180369123816490e-01;
    private static final double LN2_LOW = 1.90821492927058770002e-10;
    private static final double PER_LN2 = 1.44269504088896338700;
    private static final double HALF_UP = 1.4142135623730951;

    private RouteOrderSoft() {
    }

    static double exp(double x) {
        int k = (int) (PER_LN2 * x + (x < 0.0 ? -0.5 : 0.5));
        double high = x - k * LN2_HIGH;
        double low = k * LN2_LOW;
        double r = high - low;
        double t = r * r;
        double c = r - t * (1.66666666666666019037e-01 + t * (-2.77777777770155933842e-03 + t * (6.61375632143793436117e-05 + t * (-1.65339022054652515390e-06 + t * 4.13813679705723846039e-08))));
        return (1.0 - (low - r * c / (2.0 - c) - high)) * Double.longBitsToDouble((long) (k + 1023) << 52);
    }

    static double log(double x) {
        long bits = Double.doubleToRawLongBits(x);
        int k = (int) (bits >> 52) - 1023;
        double m = Double.longBitsToDouble(bits & 0x000FFFFFFFFFFFFFL | 0x3FF0000000000000L);
        if (m > HALF_UP) {
            m *= 0.5;
            k++;
        }
        double f = m - 1.0;
        double s = f / (2.0 + f);
        double z = s * s;
        double r = z * (6.666666666666735130e-01 + z * (3.999999999940941908e-01 + z * (2.857142874366239149e-01 + z * (2.222219843214978396e-01 + z * (1.818357216161805012e-01 + z * (1.531383769920937332e-01 + z * 1.479819860511658591e-01))))));
        double half = 0.5 * f * f;
        return k * LN2_HIGH - (half - (s * (half + r) + k * LN2_LOW) - f);
    }
}
