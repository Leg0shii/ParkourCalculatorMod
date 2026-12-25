package de.legoshi.parkourcalc.core.ui.theme;

public final class ColorFade {

    private static final double SECONDS = 0.15;
    private static final double AWAY_SECONDS = 0.25;

    private int from;
    private int to;
    private double startedAt;
    private double seenAt = Double.NEGATIVE_INFINITY;

    public int at(int wanted, double now) {
        if (now - seenAt > AWAY_SECONDS) {
            from = to = wanted;
        } else if (wanted != to) {
            from = shown(now);
            to = wanted;
            startedAt = now;
        }
        seenAt = now;
        return shown(now);
    }

    private int shown(double now) {
        if (from == to) return to;
        double left = 1.0 - Math.min(1.0, (now - startedAt) / SECONDS);
        return ThemeManager.lerpColor(from, to, (float) (1.0 - left * left * left));
    }
}
