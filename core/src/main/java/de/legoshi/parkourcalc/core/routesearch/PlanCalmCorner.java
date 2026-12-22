package de.legoshi.parkourcalc.core.routesearch;

import java.util.Random;

final class PlanCalmCorner {

    static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.corner", "0.08"));
    static final int STEPS = 20;
    private static final double LATER = Double.parseDouble(System.getProperty("pkc.route.cornerLater", "0.5"));
    private static final double TIGHT = 0.02;
    private static final double LEAST = 0.004;
    private static final double SCALES = 4.0;
    private static final int WIDEST = 4;

    private PlanCalmCorner() {
    }

    static double[][] across(PlanCalmModel model, double[][] place, Random random) {
        int found = 0;
        int row = -1;
        for (int k = 0; k < model.count; k++) {
            if (model.kind[k] != PlanCalmModel.PLACE || model.tick[k] == model.n) {
                continue;
            }
            double room = -model.limit[k] - model.sign[k] * place[model.axis[k]][model.tick[k]];
            if (room < TIGHT && random.nextInt(++found) == 0) {
                row = k;
            }
        }
        if (row < 0) {
            return null;
        }
        int wide = 1 + random.nextInt(WIDEST);
        int first = Math.max(1, model.tick[row] - random.nextInt(wide));
        int until = Math.min(model.n, first + wide);
        double[][] out = {place[0].clone(), place[1].clone()};
        if (random.nextDouble() < LATER) {
            int from = random.nextBoolean() ? 1 : -1;
            for (int t = first; t < until; t++) {
                out[0][t] = place[0][t + from];
                out[1][t] = place[1][t + from];
            }
            return out;
        }
        int other = 1 - model.axis[row];
        double far = LEAST * Math.exp(SCALES * random.nextDouble()) * (random.nextBoolean() ? 1.0 : -1.0);
        for (int t = first; t < until; t++) {
            out[other][t] += far;
        }
        return out;
    }
}
