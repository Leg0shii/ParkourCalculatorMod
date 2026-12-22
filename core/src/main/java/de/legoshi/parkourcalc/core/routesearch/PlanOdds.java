package de.legoshi.parkourcalc.core.routesearch;

final class PlanOdds {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startOdds"));
    private static final int FREE = 24;
    private static final int PER_GAIN = 12;
    private static final int SELDOM = 16;

    private final double[] below;
    private final double[] used;
    private final double[] gained;
    private final int[] asked;

    PlanOdds(double... below) {
        this.below = below;
        this.used = new double[below.length + 1];
        this.gained = new double[below.length + 1];
        this.asked = new int[below.length + 1];
    }

    boolean worth(double miss) {
        return worth(miss, 1.0);
    }

    boolean worth(double miss, double pause) {
        int k = band(miss);
        if (!ON || used[k] < FREE + PER_GAIN * gained[k]) {
            return true;
        }
        boolean turn = ++asked[k] >= SELDOM * pause;
        asked[k] = turn ? 0 : asked[k];
        return turn;
    }

    void tell(double miss, boolean gain) {
        tell(miss, gain, 1.0);
    }

    void tell(double miss, boolean gain, double cost) {
        int k = band(miss);
        used[k] += cost;
        if (gain) {
            gained[k] += cost;
        }
    }

    void gain(double miss) {
        gained[band(miss)]++;
    }

    private int band(double miss) {
        int k = 0;
        while (k < below.length && miss >= below[k]) {
            k++;
        }
        return k;
    }
}
