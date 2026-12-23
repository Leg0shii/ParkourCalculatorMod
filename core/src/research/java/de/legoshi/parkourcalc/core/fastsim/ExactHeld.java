package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;

final class ExactHeld implements ExactLookAhead {

    private static final double HEIGHT = 1.0e-5;
    private static final double FALL = 1.0e-3;

    private final List<FastPlayer> path;
    private final int[][] free;
    private final int horizon;
    private final int less;
    private final double beside;

    ExactHeld(List<FastPlayer> path, int[][] free, int less, double beside) {
        this.path = path;
        this.free = free;
        this.less = less;
        this.beside = beside;
        horizon = path.size() - 1 - less;
    }

    @Override
    public boolean always() {
        return true;
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        int tick = horizon - ticksLeft;
        int least = 0;
        int most = 0;
        for (int[] part : free) {
            if (tick > part[0]) most = less;
            if (tick >= part[1] - less) least = part == free[free.length - 1] ? less : 0;
            else if (tick > part[0]) return false;
        }
        for (int shift = least; shift <= most; shift++) if (!off(node, path.get(tick + shift))) return false;
        return true;
    }

    private boolean off(ProofNode node, FastPlayer q) {
        return node.ground != q.onGround || q.posY < node.low - HEIGHT || q.posY > node.high + HEIGHT || Math.abs(node.vy - q.motionY) > FALL
                || node.set.support(1, 0, 0) < q.posX - beside || -node.set.support(-1, 0, 0) > q.posX + beside
                || node.set.support(0, 1, 0) < q.posZ - beside || -node.set.support(0, -1, 0) > q.posZ + beside;
    }
}
