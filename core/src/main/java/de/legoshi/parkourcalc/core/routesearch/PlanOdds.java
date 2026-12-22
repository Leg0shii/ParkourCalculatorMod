package de.legoshi.parkourcalc.core.routesearch;

final class PlanOdds {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startOdds"));
    private static final int FREE = 24;
    private static final int PER_GAIN = 12;
    private static final int SELDOM = 16;

    private final double[] below;
    private final int[] used;
    private final int[] gained;
    private final int[] asked;

    PlanOdds(double... below) {
        this.below = below;
        this.used = new int[below.length + 1];
        this.gained = new int[below.length + 1];
        this.asked = new int[below.length + 1];
    }

    boolean worth(double miss) {
        int k = band(miss);
        return !ON || used[k] < FREE + PER_GAIN * gained[k] || ++asked[k] % SELDOM == 0;
    }

    void tell(double miss, boolean gain) {
        int k = band(miss);
        used[k]++;
        if (gain) {
            gained[k]++;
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
