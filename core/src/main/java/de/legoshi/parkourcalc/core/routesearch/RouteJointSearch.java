package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class RouteJointSearch {

    static final double CLEAN = 1.0e-10;
    static final int SPREADS = 25;
    static final double ENOUGH = 1.0e-13;
    private static final int MORE = 4;
    static final int LEANS = 3;
    private static final int CORNERS = 4;

    static final class Cut {
        final int from;
        final int[] least;
        final int[] most;

        Cut(int from, int[] least, int[] most) {
            this.from = from;
            this.least = least;
            this.most = most;
        }

        int to() {
            return from + most.length - 1;
        }

        boolean forbids(int[] counts) {
            for (int i = 0; i < most.length; i++) {
                if (counts[from + i] > most[i] || counts[from + i] < least[i]) {
                    return false;
                }
            }
            return true;
        }
    }

    private final RouteJointScript script;
    private final double[] goal;
    private final int stays;
    private final int flown;
    private final int[] highest;
    private final int most;
    final List<Cut> cuts = new ArrayList<Cut>();
    private final List<int[]> known = new ArrayList<int[]>();
    private final int[] least;
    private int[] found;
    private int foundSum;
    private final int[] trial;
    BooleanSupplier over = () -> false;
    boolean thorough;
    boolean exact;
    long solves;
    long windows;

    RouteJointSearch(RouteJointScript script, double[] goal) {
        this.script = script;
        this.goal = goal;
        stays = script.stays.size();
        highest = new int[stays];
        least = new int[stays + 1];
        trial = new int[stays];
        int sum = 0;
        int room = 0;
        for (int i = 0; i < stays; i++) {
            RouteJointScript.Stay stay = script.stays.get(i);
            highest[i] = stay.springs ? 1 : stay.ticks + MORE;
            sum += stay.ticks;
            room += highest[i];
        }
        exact = true;
        knows(RouteJointPlan.ownCounts(script), 0, stays - 1);
        exact = false;
        flown = script.steps.length - sum;
        most = flown + room + 2;
    }

    RouteJointPlan plan() {
        return new RouteJointPlan(script, goal, most);
    }

    boolean open(int[] counts, int a, int b, RouteJointPlan[] likes) {
        for (int[] k : known) {
            if ((k[stays + 2] == 1 || !exact) && k[0] <= a && k[1] >= b) {
                boolean above = true;
                for (int i = a; i <= b && above; i++) {
                    above = counts[i] >= k[i + 2];
                }
                if (above) {
                    return true;
                }
            }
        }
        windows++;
        for (RouteJointPlan like : likes) {
            for (int lean = 0; lean < LEANS; lean++) {
                RouteJointPlan p = plan();
                p.begin(counts, like, lean);
                p.window(a, b);
                if (p.settle(ENOUGH) < CLEAN && (!exact || p.jumpsFull(ENOUGH) < CLEAN)) {
                    knows(counts, a, b);
                    return true;
                }
            }
        }
        return false;
    }

    void knows(int[] counts, int a, int b) {
        int[] k = new int[stays + 3];
        k[0] = a;
        k[1] = b;
        k[stays + 2] = exact ? 1 : 0;
        System.arraycopy(counts, 0, k, 2, stays);
        known.add(k);
    }

    RouteJointPlan whole(int[] counts, RouteJointPlan[] likes) {
        RouteJointPlan best = null;
        exact = false;
        for (RouteJointPlan like : likes) {
            for (int lean = 0; lean < LEANS; lean++) {
                RouteJointPlan p = plan();
                p.begin(counts, like, lean);
                boolean open = p.settle(ENOUGH) < CLEAN;
                if (open) {
                    exact = true;
                    p.jumpsFull(ENOUGH);
                }
                solves++;
                if (best == null || (open || !exact) && p.cost < best.cost) {
                    best = p;
                }
                if (p.cost < CLEAN) {
                    return p;
                }
            }
        }
        return best;
    }

    int[] next(int below) {
        for (int i = stays - 1; i >= 0; i--) {
            foundSum = i == 0 ? below : Integer.MAX_VALUE;
            found = null;
            fill(i, i, 0);
            if (found == null) {
                return null;
            }
            least[i] = foundSum;
        }
        return found;
    }

    private void fill(int first, int at, int sum) {
        if (sum + (at < stays && at > first ? least[at] : 0) >= foundSum) {
            return;
        }
        if (at == stays) {
            foundSum = sum;
            found = trial.clone();
            return;
        }
        for (int c = 1; c <= highest[at]; c++) {
            if (sum + c + (at + 1 < stays ? least[at + 1] : 0) >= foundSum) {
                return;
            }
            trial[at] = c;
            boolean forbidden = false;
            for (Cut cut : cuts) {
                if (cut.to() == at && cut.from >= first && cut.forbids(trial)) {
                    forbidden = true;
                    break;
                }
            }
            if (!forbidden) {
                fill(first, at + 1, sum + c);
            }
        }
    }

    boolean learn(int[] counts, RouteJointPlan failed, RouteJointPlan[] likes) {
        int[] spot = failed.trouble(1.0e-5);
        for (int width = 1; width <= stays; width++) {
            for (int a = Math.max(0, spot[0] - width + 1); a <= Math.min(stays - width, spot[1]); a++) {
                int b = a + width - 1;
                if (over.getAsBoolean()) {
                    return false;
                }
                if (!open(counts, a, b, likes)) {
                    int[] low = counts.clone();
                    int[] high = counts.clone();
                    if (!thorough) {
                        int[] ones = counts.clone();
                        Arrays.fill(ones, a, b + 1, 1);
                        if (!open(ones, a, b, likes)) {
                            low = ones;
                        }
                    }
                    for (int k = a; k <= b; k++) {
                        while (low[k] > 1 && shut(low, high, k, low[k] - 1, a, b, likes)) {
                            low[k]--;
                        }
                        while (high[k] < highest[k] && shut(low, high, k, high[k] + 1, a, b, likes)) {
                            high[k]++;
                        }
                    }
                    cuts.add(new Cut(a, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1)));
                    return true;
                }
            }
        }
        cuts.add(new Cut(0, counts.clone(), counts.clone()));
        return false;
    }

    private boolean shut(int[] low, int[] high, int moved, int to, int a, int b, RouteJointPlan[] likes) {
        int width = b - a + 1;
        if (!thorough) {
            int[] far = to > high[moved] ? high.clone() : low.clone();
            far[moved] = to;
            return !open(far, a, b, likes);
        }
        int[] trial = low.clone();
        for (int corner = 0; corner < 1 << Math.min(width, CORNERS); corner++) {
            boolean twice = false;
            for (int i = 0; i < width; i++) {
                int k = a + i;
                boolean up = i < CORNERS ? (corner >> i & 1) != 0 : (corner & 1) != 0;
                twice |= up && i < CORNERS && (k == moved || low[k] == high[k]);
                trial[k] = k == moved ? to : up ? high[k] : low[k];
            }
            if (!twice && open(trial, a, b, likes)) {
                return false;
            }
        }
        return true;
    }

    void closed(int[] counts) {
        cuts.add(new Cut(0, counts.clone(), counts.clone()));
    }

    int ticks(int[] counts) {
        int sum = flown;
        for (int c : counts) {
            sum += c;
        }
        return sum;
    }

    int flown() {
        return flown;
    }
}
