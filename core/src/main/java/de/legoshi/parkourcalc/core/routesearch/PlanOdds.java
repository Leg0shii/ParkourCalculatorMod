package de.legoshi.parkourcalc.core.routesearch;

final class PlanOdds {
    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.startOdds"));
    static final boolean PRICED = !"false".equals(System.getProperty("pkc.plan.priced"));
    private static final int FREE = 24;
    private static final int PER_GAIN = 12;
    private static final int SELDOM = 16;

    private final double[] below;
    private final double[] used;
    private final double[] gained;
    private final int[] asked;
    private final int[] paid;

    PlanOdds(double... below) {
        this.below = below;
        this.used = new double[below.length + 1];
        this.gained = new double[below.length + 1];
        this.asked = new int[below.length + 1];
        this.paid = new int[below.length + 1];
    }

    boolean worth(double miss) {
        return worth(miss, 1.0);
    }

    boolean worth(double miss, double pause) {
        int k = band(miss);
        if (!ON || used[k] < FREE + PER_GAIN * gained[k]) {
            return true;
        }
        boolean turn = ++asked[k] >= SELDOM * pause * (paid[k] == 0 ? 1.0 : Math.max(1.0, used[k] / paid[k]));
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

    void pay(double miss, boolean gain, double price) {
        if (PRICED) {
            paid[band(miss)]++;
        }
        tell(miss, gain, PRICED ? Math.max(1.0, price) : 1.0);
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
