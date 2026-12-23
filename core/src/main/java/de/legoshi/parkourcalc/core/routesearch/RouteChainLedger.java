package de.legoshi.parkourcalc.core.routesearch;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class RouteChainLedger {

    enum Part {CUT, ORDERS, WHOLE, CROSS, BEAM, NARROW}

    private static final double SECOND = 1.0e9;

    private final AtomicLongArray nanos = new AtomicLongArray(Part.values().length);
    private final AtomicIntegerArray saved = new AtomicIntegerArray(Part.values().length);
    private final AtomicLongArray gained = new AtomicLongArray(Part.values().length);
    private final ThreadLocal<Part> now = new ThreadLocal<Part>();
    private final StringBuilder wins = new StringBuilder();

    boolean run(Part part, BooleanSupplier slice) {
        Part outer = now.get();
        long began = System.nanoTime();
        now.set(part);
        try {
            return slice.getAsBoolean();
        } finally {
            now.set(outer);
            nanos.addAndGet(part.ordinal(), System.nanoTime() - began);
        }
    }

    <T> T as(Part part, Supplier<T> told) {
        Part outer = now.get();
        now.set(part);
        try {
            return told.get();
        } finally {
            now.set(outer);
        }
    }

    void won(int before, int after) {
        Part part = now.get();
        if (part == null || before == Integer.MAX_VALUE) {
            return;
        }
        saved.addAndGet(part.ordinal(), before - after);
        for (Part each : Part.values()) {
            gained.set(each.ordinal(), nanos.get(each.ordinal()));
        }
        synchronized (this) {
            wins.append(' ').append(after).append(' ').append(part.name().toLowerCase(Locale.ROOT));
        }
    }

    double seconds(Part part) {
        return nanos.get(part.ordinal()) / SECOND;
    }

    double dry(Part part) {
        return (nanos.get(part.ordinal()) - gained.get(part.ordinal())) / SECOND;
    }

    double seconds() {
        double all = 0.0;
        for (Part part : Part.values()) {
            all += seconds(part);
        }
        return all;
    }

    synchronized String note() {
        StringBuilder out = new StringBuilder("parts");
        for (Part part : Part.values()) {
            out.append(String.format(Locale.ROOT, " %s %d in %.1f s,", part.name().toLowerCase(Locale.ROOT), saved.get(part.ordinal()), seconds(part)));
        }
        return out.append(" wins").append(wins).toString();
    }
}
