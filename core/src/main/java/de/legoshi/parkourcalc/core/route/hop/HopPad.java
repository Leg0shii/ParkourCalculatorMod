package de.legoshi.parkourcalc.core.route.hop;

final class HopPad {

    static final int NONE = -1;

    final double height;
    final double[][] tops;
    final double[][] core;
    final double[] hull;
    final float slip;
    final boolean slime;
    final boolean slows;
    int id = NONE;

    HopPad(double height, double[][] tops, double[][] core, float slip, boolean slime, boolean slows) {
        this.height = height;
        this.tops = tops;
        this.core = core;
        this.hull = HopRects.hull(tops);
        this.slip = slip;
        this.slime = slime;
        this.slows = slows;
    }

    double[][] rects() {
        return core == null ? tops : core;
    }

    boolean over(double x, double z) {
        return HopRects.holding(tops, x, z) != null;
    }

    boolean surely(double[] box) {
        for (double[] top : tops) {
            if (box[0] > top[0] && box[1] < top[1] && box[2] > top[2] && box[3] < top[3]) {
                return true;
            }
        }
        return false;
    }
}
