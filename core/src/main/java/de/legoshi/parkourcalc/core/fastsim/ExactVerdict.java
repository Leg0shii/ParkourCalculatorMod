package de.legoshi.parkourcalc.core.fastsim;

import java.util.Locale;

public final class ExactVerdict {

    public enum State {ASKING, SETTLED, OPEN, SPENT, NOT_COVERED}

    public final State state;
    public final int ticks;
    public final int refused;
    public final String why;
    public final double seconds;

    public ExactVerdict(State state, int ticks, int refused, String why, double seconds) {
        this.state = state;
        this.ticks = ticks;
        this.refused = refused;
        this.why = why;
        this.seconds = seconds;
    }

    public boolean shortest(int routeTicks) {
        return routeTicks > 0 && refused == routeTicks - 1;
    }

    public int atLeast() {
        return refused + 1;
    }

    public boolean overtaken(int routeTicks) {
        return routeTicks > 0 && refused >= routeTicks;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s, route %d, refused %d, %.2fs%s", state.name().toLowerCase(Locale.ROOT), ticks, refused, seconds,
                why.isEmpty() ? "" : ", " + why);
    }
}
