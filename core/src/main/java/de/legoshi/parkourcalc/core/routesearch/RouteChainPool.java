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
    private static final int MOST_ROWS = 2000;
    private static final double LEAST_SHARE = 0.15;
    private static final double MOST_SHARE = 0.4;
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.route.poolSeconds", "8"));

    private static final double FRESH = Double.parseDouble(System.getProperty("pkc.route.poolFresh", "0"));
    private static final double LEAST = Double.parseDouble(System.getProperty("pkc.route.poolLeast", "6"));

    private static final int BESIDE = Integer.getInteger("pkc.route.poolBeside", 0);

    private static final class Renewed {
        final RouteJointRows rows;
        long spent;

        Renewed(RouteJointRows rows) {
            this.rows = rows;
        }
    }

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
    private final List<Renewed> renewed = new ArrayList<Renewed>();
    private final int beside;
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

    RouteChainPool(int threads, Supplier<RouteJointRows> maker) {
        this.beside = beside(threads);
        this.maker = maker;
        this.grown = maker.get();
    }

    private static int beside(int threads) {
        return BESIDE > 0 ? BESIDE : Math.max(1, Math.min(4, threads / 7));
    }

    static double share(int threads) {
        return Math.max(LEAST_SHARE, Math.min(MOST_SHARE, (1.0 + beside(threads)) / Math.max(1, threads)));
    }

    void add(int[] keys, float[] yaws, boolean arrives) {
        grown.add(keys, yaws, arrives);
        synchronized (this) {
            if (all.size() < MOST_ROWS || arrives) {
                all.add(new Given(keys.clone(), yaws.clone(), arrives));
                arrived |= arrives;
                flights += arrives ? 0 : 1;
            }
            if (arrives && keys.length < shortest) {
                for (Renewed now : renewed) {
                    now.rows.add(keys, yaws, true);
                }
            }
            shortest = arrives ? Math.min(shortest, keys.length) : shortest;
        }
    }

    boolean slice(BiConsumer<int[], float[]> found) {
        boolean first;
        synchronized (this) {
            first = renewedNanos < FRESH * grownNanos;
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
        for (int i = 0; i < beside; i++) {
            Renewed now = again(i);
            if (now == null) {
                return false;
            }
            long began = System.nanoTime();
            boolean ran = now.rows.slice((keys, yaws) -> {
                synchronized (this) {
                    note.append(' ').append(keys.length);
                }
                found.accept(keys, yaws);
            });
            if (ran) {
                synchronized (this) {
                    long took = System.nanoTime() - began;
                    renewedNanos += took;
                    now.spent += took;
                }
                return true;
            }
        }
        return false;
    }

    private boolean fresh() {
        return flights >= asked + Math.max(FEW, Math.min(ENOUGH_NEW, asked));
    }

    private boolean due() {
        return RENEWALS > 0 && arrived && (fresh() || asked > 0 && round < RENEWALS);
    }

    private boolean working(Renewed now) {
        return now.spent < (fresh() ? LEAST : SECONDS) * 1.0e9 && now.rows.busy();
    }

    private synchronized Renewed again(int at) {
        for (int i = renewed.size() - 1; i >= 0; i--) {
            if (!working(renewed.get(i))) {
                told.append("\n        again: ").append(renewed.remove(i).rows.note());
            }
        }
        if (at < renewed.size()) {
            return renewed.get(at);
        }
        if (!due()) {
            return null;
        }
        round = fresh() ? 0 : round;
        asked = flights;
        List<Given> order = new ArrayList<Given>(all);
        if (round > 0) {
            Collections.shuffle(order, new Random(round));
        }
        renewals++;
        Renewed now = new Renewed(maker.get());
        for (Given g : order) {
            now.rows.add(g.keys, g.yaws, g.arrives);
        }
        round++;
        renewed.add(now);
        return now;
    }

    synchronized boolean busy() {
        boolean working = false;
        for (Renewed now : renewed) {
            working |= working(now);
        }
        return grown.busy() || working || due();
    }

    List<double[]> wishes(int ticks) {
        return grown.wishes(ticks);
    }

    synchronized String note() {
        StringBuilder out = new StringBuilder(grown.note()).append("\nrenewed ").append(renewals).append(" times over ").append(all.size()).append(" rows, found");
        out.append(note.length() == 0 ? " nothing" : note).append(told);
        for (Renewed now : renewed) {
            out.append("\n        again: ").append(now.rows.note());
        }
        return out.toString();
    }
}
