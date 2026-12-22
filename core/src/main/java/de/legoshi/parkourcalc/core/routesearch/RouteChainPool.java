package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

final class RouteChainPool {
    private static final int RENEWALS = Integer.getInteger("pkc.route.poolRenewals", 3);
    private static final int ENOUGH_NEW = Integer.getInteger("pkc.route.poolNew", 16);
    private static final int FEW = Integer.getInteger("pkc.route.poolFew", 4);
    private static final double[] PRICES = prices(System.getProperty("pkc.route.poolPrices", "9,3,5"));
    private static final int MOST_ROWS = 2000;
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.route.poolSeconds", "8"));

    private static final double FRESH = Double.parseDouble(System.getProperty("pkc.route.poolFresh", "3"));
    private static final double LEAST = Double.parseDouble(System.getProperty("pkc.route.poolLeast", "6"));

    private static final class Given {
        final int[] keys;
        final float[] yaws;
        final boolean arrives;

        Given(int[] keys, float[] yaws, boolean arrives) {
            this.keys = keys;
            this.yaws = yaws;
            this.arrives = arrives;
        }
    }

    private final Supplier<RouteJointRows> maker;
    private final RouteJointRows grown;
    private final List<Given> all = new ArrayList<Given>();
    private RouteJointRows renewed;
    private long spent;
    private long grownNanos;
    private long renewedNanos;
    private int flights;
    private int asked;
    private int round;
    private int renewals;
    private boolean arrived;
    private int shortest = Integer.MAX_VALUE;
    private final StringBuilder note = new StringBuilder();
    private final StringBuilder told = new StringBuilder();

    RouteChainPool(Supplier<RouteJointRows> maker) {
        this.maker = maker;
        this.grown = maker.get();
    }

    private static double[] prices(String text) {
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Double.parseDouble(parts[i]);
        }
        return out;
    }

    void add(int[] keys, float[] yaws, boolean arrives) {
        grown.add(keys, yaws, arrives);
        synchronized (this) {
            if (all.size() < MOST_ROWS || arrives) {
                all.add(new Given(keys.clone(), yaws.clone(), arrives));
                arrived |= arrives;
                flights += arrives ? 0 : 1;
            }
            if (arrives && renewed != null && keys.length < shortest) {
                renewed.add(keys, yaws, true);
            }
            shortest = arrives ? Math.min(shortest, keys.length) : shortest;
        }
    }

    boolean slice(BiConsumer<int[], float[]> found) {
        boolean first;
        synchronized (this) {
            first = renewedNanos <= FRESH * grownNanos;
        }
        return first ? renewedSlice(found) || grownSlice(found) : grownSlice(found) || renewedSlice(found);
    }

    private boolean grownSlice(BiConsumer<int[], float[]> found) {
        long began = System.nanoTime();
        boolean ran = grown.slice(found);
        synchronized (this) {
            grownNanos += System.nanoTime() - began;
        }
        return ran;
    }

    private boolean renewedSlice(BiConsumer<int[], float[]> found) {
        RouteJointRows now = again();
        if (now == null) {
            return false;
        }
        long began = System.nanoTime();
        boolean ran = now.slice((keys, yaws) -> {
            synchronized (this) {
                note.append(' ').append(keys.length);
            }
            found.accept(keys, yaws);
        });
        synchronized (this) {
            long took = System.nanoTime() - began;
            renewedNanos += took;
            spent += now == renewed ? took : 0L;
        }
        return ran;
    }

    private boolean fresh() {
        return flights >= asked + Math.max(FEW, Math.min(ENOUGH_NEW, asked));
    }

    private boolean due() {
        return RENEWALS > 0 && arrived && (fresh() || asked > 0 && round < RENEWALS);
    }

    private boolean working() {
        return renewed != null && spent < (fresh() ? LEAST : SECONDS) * 1.0e9 && renewed.busy();
    }

    private synchronized RouteJointRows again() {
        if (working()) {
            return renewed;
        }
        if (!due()) {
            return null;
        }
        if (renewed != null) {
            told.append("\n        again: ").append(renewed.note());
        }
        round = fresh() ? 0 : round;
        asked = flights;
        List<Given> order = new ArrayList<Given>(all);
        if (round >= PRICES.length) {
            Collections.shuffle(order, new Random(round));
        }
        renewals++;
        spent = 0L;
        renewed = maker.get().strange(PRICES[round % PRICES.length]);
        for (Given g : order) {
            renewed.add(g.keys, g.yaws, g.arrives);
        }
        round++;
        return renewed;
    }

    synchronized boolean busy() {
        return grown.busy() || working() || due();
    }

    List<double[]> wishes(int ticks) {
        return grown.wishes(ticks);
    }

    synchronized String note() {
        return grown.note() + "\nrenewed " + renewals + " times over " + all.size() + " rows, found" + (note.length() == 0 ? " nothing" : note) + told + (renewed == null ? "" : "\n        again: " + renewed.note());
    }
}
