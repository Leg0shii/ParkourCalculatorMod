package de.legoshi.parkourcalc.core.fastsim;

final class ExactBlocksEffects {

    static final ExactBlocksEffects NONE = new ExactBlocksEffects(0, 0, 0, ExactBlocksGame.V1_8_9);
    private static final double SINE = 1.00006;
    private static final int LONGEST = 200;

    final ExactBlocksGame game;
    final double walk;
    final double run;
    final double leap;
    final double apex;
    final double jumpPush;
    final double topSpeed;
    final double slimeSpeed;
    final double iceSpeed;
    final double climb;
    final double stride;
    final double[] rises;

    private ExactBlocksEffects(int speed, int slowness, int jumpBoost, ExactBlocksGame game) {
        this.game = game;
        walk = walkSpeed(speed, slowness);
        leap = leap(jumpBoost);
        boolean fast = walk > walkSpeed(0, 0);
        run = fast ? walk * 1.300001 : 0.13;
        jumpPush = fast ? 0.2 * SINE + run * SINE + 0.0001 : 0.3275;
        topSpeed = fast ? Math.max(0.395, settled(0.5461, jumpPush)) : 0.395;
        slimeSpeed = fast ? Math.max(0.68, settled(0.7281, jumpPush)) : 0.68;
        stride = fast ? topSpeed : 0.3;
        iceSpeed = settled(0.8918, jumpPush);
        double[] found = new double[LONGEST];
        int n = 1;
        double v = leap;
        while (v >= game.speedCut) {
            found[n] = found[n - 1] + v;
            v = (v - 0.08D) * 0.9800000190734863D;
            n++;
        }
        rises = java.util.Arrays.copyOf(found, n);
        apex = rises[n - 1] + 0.0001;
        climb = Math.max(0.6, leap + 0.2);
    }

    static ExactBlocksEffects of(FastPlayer start, FastWorld world) {
        return of(start, ExactBlocksGame.of(world));
    }

    static ExactBlocksEffects of(FastPlayer start, ExactBlocksGame game) {
        if (game == ExactBlocksGame.V1_8_9 && start.speed == 0 && start.slowness == 0 && start.jumpBoost == 0) return NONE;
        return new ExactBlocksEffects(start.speed, start.slowness, start.jumpBoost, game);
    }

    static double leap(int jumpBoost) {
        return jumpBoost > 0 ? (double) 0.42F + (double) ((float) jumpBoost * 0.1F) : (double) 0.42F;
    }

    static double walkSpeed(int speed, int slowness) {
        int fast = Math.max(0, Math.min(speed, 15));
        int slow = Math.max(0, Math.min(slowness, 15));
        return Math.max(0.0D, 0.10000000149011612D * (1.0D + 0.20000000298023224D * fast) * (1.0D - 0.15000000596046448D * slow));
    }

    private static double settled(double keep, double push) {
        return keep * push / (1.0 - keep);
    }
}
