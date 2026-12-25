package de.legoshi.parkourcalc.core.route;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

final class RouteSeams {

    enum Change { SHORTENED, REPLACED, BEGUN }

    private static final int NEAR = 10;

    private RouteSeams() {
    }

    static List<int[]> sorted(int[] pairs, int rows) {
        List<int[]> out = new ArrayList<int[]>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i] > 0 && pairs[i] < rows && pairs[i + 1] > 0) out.add(new int[]{pairs[i], pairs[i + 1]});
        }
        out.sort((a, b) -> Integer.compare(a[0], b[0]));
        return out;
    }

    static int[] after(List<int[]> seams, int first, int oldTicks, int newTicks, Change change) {
        int oldEnd = first + oldTicks;
        int newEnd = first + newTicks;
        List<int[]> out = new ArrayList<int[]>();
        for (int[] seam : seams) {
            int tick = seam[0];
            if (change == Change.REPLACED && tick > first && tick < oldEnd) continue;
            if (change == Change.BEGUN && tick >= first) continue;
            int at = moved(tick, first, oldEnd, newEnd - 1, newEnd - oldEnd);
            int end = moved(tick + seam[1], first, oldEnd, newEnd, newEnd - oldEnd);
            if (!out.isEmpty() && out.get(out.size() - 1)[0] == at) out.remove(out.size() - 1);
            out.add(new int[]{at, Math.max(1, end - at)});
        }
        if (change == Change.BEGUN && first > 0) out.add(new int[]{first, newTicks});
        return pairs(out);
    }

    private static int moved(int tick, int first, int oldEnd, int most, int by) {
        if (tick >= oldEnd) return tick + by;
        return tick <= first ? tick : Math.min(tick, most);
    }

    private static int[] pairs(List<int[]> seams) {
        int[] out = new int[2 * seams.size()];
        for (int i = 0; i < seams.size(); i++) {
            out[2 * i] = seams.get(i)[0];
            out[2 * i + 1] = seams.get(i)[1];
        }
        return out;
    }

    static int[] span(int[] seam, int last, IntPredicate grounded) {
        int start = Math.max(0, seam[0] - seam[1] / 2);
        int end = Math.min(last, seam[0] - seam[1] / 2 + seam[1]);
        for (int i = start; i >= Math.max(0, start - NEAR); i--) {
            if (grounded.test(i)) {
                start = i;
                break;
            }
        }
        int on = end;
        while (on <= last && !grounded.test(on)) on++;
        if (on > last) {
            on = end;
            while (on > start && !grounded.test(on)) on--;
        }
        if (last - on <= NEAR && grounded.test(last)) on = last;
        return new int[]{start, on > start ? on : end};
    }
}
