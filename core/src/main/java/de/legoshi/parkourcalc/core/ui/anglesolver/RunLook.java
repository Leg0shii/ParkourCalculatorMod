package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.ui.theme.ThemeManager;

import java.util.Locale;

public final class RunLook {

    private static final String RUNNING = "Running · ";
    private static final float BAR_ALPHA = 0.28f;
    private static final double FILL_SECS = 0.25;
    private static final double FADE_SECS = 0.45;

    boolean running;
    int text;
    int tint;
    int border;
    float fill;
    float fillAlpha;
    private boolean armed;
    private double overAt = -1e9;
    private String header = "";
    private float reached = Float.NaN;

    void runs(String header, float share) {
        this.header = header;
        reached = share;
        armed = true;
        looksRunning(share);
    }

    void ends(double now) {
        if (!armed) return;
        armed = false;
        overAt = now;
    }

    void settles(double now, int finalText, int finalTint, int finalBorder) {
        double since = now - overAt;
        if (since < FILL_SECS) {
            float from = Float.isNaN(reached) ? 0f : reached;
            float u = (float) (since / FILL_SECS);
            looksRunning(from + (1f - from) * (1f - (1f - u) * (1f - u)));
            return;
        }
        float mix = since < FILL_SECS + FADE_SECS ? smoothstep((float) ((since - FILL_SECS) / FADE_SECS)) : 1f;
        running = false;
        text = ThemeManager.lerpColor(ThemeManager.textColor(), finalText, mix);
        tint = ThemeManager.lerpColor(ThemeManager.accentTintColor(0.10f), finalTint, mix);
        border = ThemeManager.lerpColor(ThemeManager.accentTintColor(0.45f), finalBorder, mix);
        fill = 1f;
        fillAlpha = BAR_ALPHA * (1f - mix);
    }

    String header(String result) {
        return running ? header : result;
    }

    private void looksRunning(float share) {
        running = true;
        text = ThemeManager.textColor();
        tint = ThemeManager.accentTintColor(0.10f);
        border = ThemeManager.accentTintColor(0.45f);
        fill = share;
        fillAlpha = BAR_ALPHA;
    }

    private static float smoothstep(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    public static String running(String stage) {
        return RUNNING + stage;
    }

    public static String seconds(double s) {
        if (s == Math.rint(s)) return String.format(Locale.ROOT, "%.0fs", s);
        return String.format(Locale.ROOT, "%.1fs", s);
    }

    public static String clock(double elapsed, double limit) {
        return seconds(elapsed) + String.format(Locale.ROOT, " / %.0fs", limit);
    }
}
