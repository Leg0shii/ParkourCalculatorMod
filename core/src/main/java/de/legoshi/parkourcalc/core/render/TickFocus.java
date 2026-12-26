package de.legoshi.parkourcalc.core.render;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;

public final class TickFocus {

    public static final TickFocus NONE = new TickFocus(0, Integer.MAX_VALUE, 0);

    private final int first;
    private final int last;
    private final int dimPercent;
    private final int hiddenFrom;
    private final int hiddenTo;

    private TickFocus(int first, int last, int dimPercent) {
        this(first, last, dimPercent, -1, -1);
    }

    private TickFocus(int first, int last, int dimPercent, int hiddenFrom, int hiddenTo) {
        this.first = first;
        this.last = last;
        this.dimPercent = dimPercent;
        this.hiddenFrom = hiddenFrom;
        this.hiddenTo = hiddenTo;
    }

    public static TickFocus of(int first, int last, int dimPercent) {
        return first < 0 || last <= first || dimPercent <= 0 ? NONE : new TickFocus(first, last, dimPercent);
    }

    public TickFocus hiding(int from, int to) {
        return from < 0 ? this : new TickFocus(first, last, dimPercent, from, to);
    }

    TickFocus within(int ticks) {
        return first == 0 && last >= ticks - 1 ? NONE.hiding(hiddenFrom, hiddenTo) : this;
    }

    public boolean hides(int tick) {
        return hiddenFrom >= 0 && tick >= hiddenFrom && tick <= hiddenTo;
    }

    public BoxRenderer on(BoxRenderer renderer, int tick) {
        return hides(tick) ? new UnseenBoxRenderer(renderer) : renderer;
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
        return first == o.first && last == o.last && dimPercent == o.dimPercent && hiddenFrom == o.hiddenFrom && hiddenTo == o.hiddenTo;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * (31 * first + last) + dimPercent) + hiddenFrom) + hiddenTo;
    }
}
