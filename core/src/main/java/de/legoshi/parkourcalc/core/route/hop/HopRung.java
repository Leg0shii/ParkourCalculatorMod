package de.legoshi.parkourcalc.core.route.hop;

final class HopRung {

    final int x;
    final int z;
    final int low;
    int top;
    int id;

    HopRung(int x, int z, int low) {
        this.x = x;
        this.z = z;
        this.low = low;
        this.top = low + 1;
    }

    double[] cell() {
        return new double[]{x, x + 1.0, z, z + 1.0};
    }

    boolean spans(double height) {
        return height >= low && height < top;
    }
}
