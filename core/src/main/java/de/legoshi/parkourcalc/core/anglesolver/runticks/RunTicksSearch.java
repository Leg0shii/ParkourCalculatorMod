package de.legoshi.parkourcalc.core.anglesolver.runticks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RunTicksSearch<P> {

    public interface JumpOptions {
        boolean allows(int jumpIndex, int extraTicks);

        default int maxAllowed(int jumpIndex) {
            return Integer.MAX_VALUE;
        }
    }

    public static final class Node<P> {
        private final int[] combo;
        private final int depth;
        private final int sum;
        private final double weight;
        private final P payload;

        private Node(int[] combo, int depth, int sum, double weight, P payload) {
            this.combo = combo;
            this.depth = depth;
            this.sum = sum;
            this.weight = weight;
            this.payload = payload;
        }

        public int[] combo() {
            return combo;
        }

        public int depth() {
            return depth;
        }

        public int sum() {
            return sum;
        }

        public P payload() {
            return payload;
        }
    }

    private static final class PrefixKey {
        private final int[] prefix;
        private final int hash;

        PrefixKey(int[] combo, int depth) {
            this.prefix = Arrays.copyOf(combo, depth);
            this.hash = Arrays.hashCode(this.prefix);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PrefixKey)) return false;
            return Arrays.equals(prefix, ((PrefixKey) o).prefix);
        }
    }

    private final int jumpCount;
    private final int maxTicks;
    private final boolean minimize;
    private final JumpOptions options;
    private final int[] minRemaining;

    public static final int MAX_UNCONSTRAINED_TICKS = 40;

    private final Deque<Node<P>> queue = new ArrayDeque<Node<P>>();
    private final Set<PrefixKey> failedPrefixes = new HashSet<PrefixKey>();
    private final Map<PrefixKey, P> solvedPrefixes = new HashMap<PrefixKey, P>();
    private Node<P> current;
    private int target;
    private double completed;
    private int steps;
    private int successes;
    private int fullSolutions;
    private int furthestDepthReached;

    public RunTicksSearch(int jumpCount, int maxTicks, boolean minimize, JumpOptions options) {
        this.jumpCount = Math.max(0, jumpCount);
        this.maxTicks = Math.max(0, maxTicks);
        this.minimize = minimize;
        this.options = options;
        this.minRemaining = computeMinRemaining(this.jumpCount, this.maxTicks, this.minimize, this.options);
        this.target = this.maxTicks;
        this.furthestDepthReached = 0;
        seed();
    }

    private static int[] computeMinRemaining(int jumpCount, int maxTicks, boolean minimize, JumpOptions options) {
        int[] minRem = new int[jumpCount + 1];
        int limit = minimize ? Math.max(maxTicks, MAX_UNCONSTRAINED_TICKS) : maxTicks;
        for (int j = jumpCount - 1; j >= 0; j--) {
            int cap = Math.min(limit, options.maxAllowed(j));
            int first = -1;
            for (int e = 0; e <= cap; e++) {
                if (options.allows(j, e)) {
                    first = e;
                    break;
                }
            }
            if (first < 0 || minRem[j + 1] == Integer.MAX_VALUE) {
                minRem[j] = Integer.MAX_VALUE;
            } else {
                long sum = (long) first + minRem[j + 1];
                minRem[j] = sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
            }
        }
        return minRem;
    }

    public int jumpCount() {
        return jumpCount;
    }

    public int target() {
        return target;
    }

    public boolean isMinimizing() {
        return minimize;
    }

    public double progress() {
        return completed;
    }

    public int steps() {
        return steps;
    }

    public int successes() {
        return successes;
    }

    public int fullSolutions() {
        return fullSolutions;
    }

    public boolean hasNext() {
        return !queue.isEmpty();
    }

    public boolean nextRung() {
        if (!minimize) return false;
        int cap = maxAllowedSum(0, Math.min(furthestDepthReached + 1, jumpCount));
        while (target < cap && target < MAX_UNCONSTRAINED_TICKS) {
            target++;
            seed();
            if (!queue.isEmpty()) return true;
        }
        return false;
    }

    private int maxRemaining(int fromJumpIndex) {
        return maxAllowedSum(fromJumpIndex, jumpCount);
    }

    private int maxAllowedSum(int fromJumpIndex, int toJumpIndex) {
        long sum = 0;
        for (int j = fromJumpIndex; j < toJumpIndex; j++) {
            int m = options.maxAllowed(j);
            if (m == Integer.MAX_VALUE) return Integer.MAX_VALUE;
            sum += m;
            if (sum >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) Math.min(Integer.MAX_VALUE, sum);
    }

    public Node<P> take() {
        current = queue.removeFirst();
        steps++;
        return current;
    }

    public Node<P> current() {
        return current;
    }

    public void recordFailure() {
        if (current != null) {
            if (minimize && current.depth < jumpCount) {
                failedPrefixes.add(new PrefixKey(current.combo, current.depth));
            }
            completed += current.weight;
        }
    }

    public void recordSuccess(P childPayload) {
        successes++;
        if (current == null) return;
        furthestDepthReached = Math.max(furthestDepthReached, current.depth);
        if (current.depth >= jumpCount) {
            fullSolutions++;
            completed += current.weight;
            return;
        }
        if (minimize) {
            solvedPrefixes.put(new PrefixKey(current.combo, current.depth), childPayload);
        }
        expandChildren(current.combo, current.depth, current.sum, current.weight, childPayload);
    }

    private void expandChildren(int[] parentCombo, int depth, int sum, double weight, P childPayload) {
        List<Integer> next = optionsFor(depth, sum);
        if (next.isEmpty()) {
            completed += weight;
            return;
        }
        double childWeight = weight / next.size();
        for (int extra : next) {
            int[] combo = parentCombo.clone();
            combo[depth] = extra;
            enqueue(combo, depth + 1, sum + extra, childWeight, childPayload);
        }
    }

    private void enqueue(int[] combo, int depth, int sum, double weight, P payload) {
        if (minimize && depth < jumpCount) {
            PrefixKey key = new PrefixKey(combo, depth);
            if (failedPrefixes.contains(key)) {
                completed += weight;
                return;
            }
            if (solvedPrefixes.containsKey(key)) {
                expandChildren(combo, depth, sum, weight, solvedPrefixes.get(key));
                return;
            }
        }
        queue.addFirst(new Node<P>(combo, depth, sum, weight, payload));
    }

    private void seed() {
        queue.clear();
        current = null;
        completed = 0.0;
        if (jumpCount == 0) {
            completed = 1.0;
            return;
        }
        if (target < minRemaining[0]) {
            completed = 1.0;
            return;
        }
        List<Integer> roots = optionsFor(0, 0);
        if (roots.isEmpty()) {
            completed = 1.0;
            return;
        }
        double weight = 1.0 / roots.size();
        for (int extra : roots) {
            int[] combo = new int[jumpCount];
            combo[0] = extra;
            enqueue(combo, 1, extra, weight, null);
        }
    }

    private List<Integer> optionsFor(int jumpIndex, int sum) {
        List<Integer> out = new ArrayList<Integer>();
        int budget = target - sum;
        if (budget < 0) return out;
        int minRest = jumpIndex + 1 < jumpCount ? minRemaining[jumpIndex + 1] : 0;
        if (budget < minRest) return out;
        int maxRest = jumpIndex + 1 < jumpCount ? maxRemaining(jumpIndex + 1) : 0;
        if (minimize && jumpIndex == jumpCount - 1) {
            if (options.allows(jumpIndex, budget)) out.add(budget);
            return out;
        }
        int hi = Math.min(budget - minRest, options.maxAllowed(jumpIndex));
        for (int extra = hi; extra >= 0; extra--) {
            if (minimize && budget - extra > maxRest) continue;
            if (options.allows(jumpIndex, extra)) out.add(extra);
        }
        return out;
    }
}
