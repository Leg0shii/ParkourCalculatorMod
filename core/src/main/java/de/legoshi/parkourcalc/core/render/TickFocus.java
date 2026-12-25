package de.legoshi.parkourcalc.core.render;

public final class TickFocus {

    public static final TickFocus NONE = new TickFocus(0, Integer.MAX_VALUE, 0);

    private final int first;
    private final int last;
    private final int dimPercent;

    private TickFocus(int first, int last, int dimPercent) {
        this.first = first;
        this.last = last;
        this.dimPercent = dimPercent;
    }

    public static TickFocus of(int first, int last, int dimPercent) {
        return first < 0 || last <= first || dimPercent <= 0 ? NONE : new TickFocus(first, last, dimPercent);
    }

    TickFocus within(int ticks) {
        return first == 0 && last >= ticks - 1 ? NONE : this;
    }

    public int argbAt(int tick, int argb) {
        return tick >= first && tick <= last ? argb : dimmed(argb);
    }

    public int argbOnTheWayTo(int tick, int argb) {
        return tick > first && tick <= last ? argb : dimmed(argb);
    }

    private int dimmed(int argb) {
        double perFace = 1.0 - Math.sqrt(dimPercent / 100.0);
        return (int) Math.round((argb >>> 24) * perFace) << 24 | argb & 0xFFFFFF;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof TickFocus)) return false;
        TickFocus o = (TickFocus) other;
        return first == o.first && last == o.last && dimPercent == o.dimPercent;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * first + last) + dimPercent;
    }
}
