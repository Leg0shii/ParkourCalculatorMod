package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.Comparator;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

final class PlanShelf {

    private static final int[] EMPTY = new int[0];

    private final int[] order;
    private final double[] heights;

    PlanShelf(double[] all) {
        order = IntStream.range(0, all.length).boxed().sorted(Comparator.comparingDouble(i -> all[i])).mapToInt(i -> i).toArray();
        heights = Arrays.stream(order).mapToDouble(i -> all[i]).toArray();
    }

    int[] between(double low, double high, IntPredicate wanted) {
        int[] out = EMPTY;
        int n = 0;
        for (int i = first(low); i < heights.length && heights[i] <= high; i++) {
            if (wanted.test(order[i])) {
                out = n == out.length ? Arrays.copyOf(out, Math.max(4, 2 * n)) : out;
                out[n++] = order[i];
            }
        }
        out = n == out.length ? out : Arrays.copyOf(out, n);
        if (n > 1) {
            Arrays.sort(out);
        }
        return out;
    }

    private int first(double low) {
        int from = 0;
        int to = heights.length;
        while (from < to) {
            int middle = (from + to) >>> 1;
            if (heights[middle] < low) {
                from = middle + 1;
            } else {
                to = middle;
            }
        }
        return from;
    }
}
