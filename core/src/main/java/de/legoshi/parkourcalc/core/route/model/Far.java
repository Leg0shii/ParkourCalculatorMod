package de.legoshi.parkourcalc.core.route.model;

public final class Far {

    private Far() {
    }

    public static double of(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }
}
