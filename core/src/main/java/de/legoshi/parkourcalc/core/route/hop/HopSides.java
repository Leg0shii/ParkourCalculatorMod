package de.legoshi.parkourcalc.core.route.hop;

final class HopSides {

    final HopSides before;
    final int tick;
    final int side;
    final double limit;

    HopSides(HopSides before, int tick, int side, double limit) {
        this.before = before;
        this.tick = tick;
        this.side = side;
        this.limit = limit;
    }
}
