package de.legoshi.parkourcalc.core.routesearch;

final class PlanKeysRelax {

    static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.gates", "0.7"));
    private static final double ROOM = 3.0e-5;

    private final PlanCalmModel model;
    private final PlanKeysNewton newton;

    PlanKeysRelax(PlanCalmModel model, PlanKeysNewton newton) {
        this.model = model;
        this.newton = newton;
    }

    boolean refine(double[] yaw, int[] set, double[] stiffs, int steps, double bar, double soft, boolean[] still, boolean[][] gates) {
        return newton.refine(yaw, set, stiffs, steps, bar, soft, still, gates, false)
                && newton.refine(yaw, set, stiffs, steps, bar, soft, still, gates, true);
    }

    void run(double[] yaw, int[] set, PlanCalmModel.Path path, boolean[][] gates) {
        boolean[][] was = model.held;
        model.held = gates;
        model.run(yaw, set, path);
        model.held = was;
        double sum = path.missed * path.missed;
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < model.n; t++) {
                double speed = model.speed(path, i, t);
                double off = shut(model, i, t) ? 0.0 : slip(model.inertia, speed, gates[i][t], model.drag[t - 1]);
                sum += off > 0.0 ? off * off : 0.0;
            }
        }
        path.missed = Math.sqrt(sum);
    }

    static boolean shut(PlanCalmModel model, int i, int t) {
        return t == 0 || model.hit[i][t - 1] != 0 || model.drag[t - 1] == 0.0;
    }

    static double slip(double inertia, double speed, boolean keeps, double drag) {
        double size = Math.abs(speed);
        return ((keeps ? inertia - size : size - inertia) + ROOM) / drag;
    }
}
