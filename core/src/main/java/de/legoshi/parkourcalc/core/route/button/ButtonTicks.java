package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.near.PlanCells;
import de.legoshi.parkourcalc.core.route.near.PlanForward;

import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ButtonTicks {

    private static final double FIRST = 0.4;
    private static final double EACH = 0.8;
    private static final double SHUT = 2.0;
    private static final double REST = 8.0;
    private static final double SAME = 16.0;
    private static final double NEXT = 0.01;
    private static final int[] SPREAD = {10, 20};
    private static final double LONGER = 0.5;
    private static final int STRIDE = 4;
    private static final double BETWEEN = 0.5;

    private final PlanForward ways;
    private final int held;
    private final Map<Integer, double[]> known = new HashMap<Integer, double[]>();

    ButtonTicks(PlanForward ways, int held) {
        this.ways = ways;
        this.held = held;
    }

    int length(int most) {
        return length(most, SPREAD.length - 1);
    }

    private int length(int most, int step) {
        return Math.max(ways.firstGoalTick, Math.min(most, Math.min(ways.limit, ways.firstGoalTick + SPREAD[step])));
    }

    synchronized double lag(int click, int most) {
        double least = SAME;
        for (int i = 0; i < SPREAD.length; i++) {
            double[] lags = known.computeIfAbsent(length(most, i), this::lags);
            least = Math.min(least, i * LONGER + (click < lags.length ? lags[click] : REST));
        }
        return least + click * NEXT;
    }

    private double[] lags(int length) {
        BitSet shut = new BitSet();
        BitSet open = new BitSet();
        PlanCells[][] remaining = ways.remaining(length);
        for (int s = 0; s < ways.map.surfaces.length; s++) {
            if (!ways.map.changes(s)) {
                continue;
            }
            for (int t = 0; t <= length; t++) {
                PlanCells here = ways.reached(t)[s];
                PlanCells on = remaining[length - t][s];
                if (here != null && on != null && ways.meets(here, on)) {
                    (ways.map.presentIn(s, 0) ? shut : open).set(t);
                }
            }
        }
        double[] out = new double[length + 1];
        BitSet[] pairs = new BitSet[length + 1];
        Set<BitSet> seen = new HashSet<BitSet>();
        seen.add(contacts(shut, open, 0, length, length));
        for (int click = 0; click <= length; click++) {
            pairs[click] = new BitSet();
            for (int on = shut.nextSetBit(1); on >= 0 && on <= click; on = shut.nextSetBit(on + 1)) {
                pairs[click].set(on * (length + 1) + click + 1, on * (length + 1) + Math.min(length, click + held) + 1);
            }
            for (int on = shut.nextSetBit(1); on >= 0 && on <= click; on = shut.nextSetBit(on + 1)) {
                for (int off = click + 1; off <= length; off++) {
                    if (!open.get(off)) {
                        pairs[click].clear(on * (length + 1) + off);
                    }
                }
            }
            out[click] = !seen.add(contacts(shut, open, click, held, length)) ? SAME : shut.get(1, click + 1).isEmpty() ? REST : SHUT + between(click - shut.nextSetBit(1));
        }
        for (int i = 0; FIRST + EACH * i < SHUT; i++) {
            int best = 0;
            for (int click = 1; click <= length; click++) {
                best = pairs[click].cardinality() > pairs[best].cardinality() ? click : best;
            }
            if (pairs[best].isEmpty()) {
                break;
            }
            out[best] = FIRST + EACH * i;
            BitSet covered = pairs[best];
            for (int click = 0; click <= length; click++) {
                if (click != best) {
                    pairs[click].andNot(covered);
                }
            }
            pairs[best] = new BitSet();
        }
        return out;
    }

    private static double between(int off) {
        return off % STRIDE == 0 ? 0.0 : off % (STRIDE / 2) == 0 ? BETWEEN : 2.0 * BETWEEN;
    }

    private static BitSet contacts(BitSet shut, BitSet open, int click, int held, int length) {
        BitSet out = new BitSet();
        for (int t = 1; t <= length; t++) {
            boolean opened = t > click && t <= click + held;
            if (opened ? open.get(t) : shut.get(t)) {
                out.set(2 * t + (opened ? 1 : 0));
            }
        }
        return out;
    }
}
