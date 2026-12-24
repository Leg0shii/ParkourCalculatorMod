package de.legoshi.parkourcalc.core.fastsim;

public final class Far {
    private static final boolean QUICK = !"false".equals(System.getProperty("pkc.route.quickFar"));

    private Far() {
    }

    public static double of(double x, double z) {
        return QUICK ? Math.sqrt(x * x + z * z) : Math.hypot(x, z);
    }
}
