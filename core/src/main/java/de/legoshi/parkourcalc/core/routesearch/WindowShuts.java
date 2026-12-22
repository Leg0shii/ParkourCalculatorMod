package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class WindowShuts {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.shuts"));
    private static final int MOST = Long.SIZE;
    private static final double HAIR = 1.0e-7;

    private final List<double[]> boxes = new ArrayList<double[]>();
    private final List<Integer> since = new ArrayList<Integer>();

    static WindowShuts of(WindowScene.Timeline timeline, int[] low, int[] high) {
        WindowShuts out = new WindowShuts();
        FastWorld before = timeline.at(0);
        for (int t = 1; ON && t <= WindowRollout.MAX_TICKS; t++) {
            FastWorld now = timeline.at(t);
            if (now != before) {
                out.compare(before, now, t, low, high);
                before = now;
            }
        }
        return out;
    }

    private void compare(FastWorld before, FastWorld now, int tick, int[] low, int[] high) {
        for (int y = low[1]; y <= high[1]; y++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int x = low[0]; x <= high[0]; x++) {
                    BlockKind a = before.at(x, y, z);
                    BlockKind b = now.at(x, y, z);
                    for (int q = 0; a != b && q < b.boxCount; q++) {
                        if (boxes.size() < MOST && !has(a, Arrays.copyOfRange(b.boxes, q * 6, q * 6 + 6))) {
                            double[] rect = WindowScene.grown(b.boxes, q * 6, x, z);
                            boxes.add(new double[]{rect[0], rect[1], rect[2], rect[3], y + b.boxes[q * 6 + 1], y + b.boxes[q * 6 + 4]});
                            since.add(tick);
                        }
                    }
                }
            }
        }
    }

    private static boolean has(BlockKind kind, double[] box) {
        for (int q = 0; q < kind.boxCount; q++) {
            if (Arrays.equals(box, Arrays.copyOfRange(kind.boxes, q * 6, q * 6 + 6))) {
                return true;
            }
        }
        return false;
    }

    long around(FastPlayer[] states, int tick, int offset) {
        long out = 0L;
        for (int i = 0; i < boxes.size(); i++) {
            int first = since.get(i) - offset;
            if (first >= 0 && first <= tick && level(boxes.get(i), states[first]) && staysIn(boxes.get(i), states, first, tick)) {
                out |= 1L << i;
            }
        }
        return out;
    }

    private static boolean staysIn(double[] box, FastPlayer[] states, int first, int tick) {
        for (int t = first; t < tick; t++) {
            FastPlayer p = states[t];
            if (!level(box, p) || p.posX <= box[0] || p.posX >= box[1] || p.posZ <= box[2] || p.posZ >= box[3]) {
                return false;
            }
        }
        return true;
    }

    private static boolean level(double[] box, FastPlayer p) {
        return p.posY < box[5] - HAIR && p.posY + WindowScene.BODY > box[4] + HAIR;
    }

    boolean lets(long around, double[] rects, int at, double bottom, double top) {
        for (long left = around; left != 0L; left &= left - 1L) {
            double[] box = boxes.get(Long.numberOfTrailingZeros(left));
            if (box[4] == bottom && box[5] == top && box[0] == rects[at] && box[1] == rects[at + 1] && box[2] == rects[at + 2] && box[3] == rects[at + 3]) {
                return true;
            }
        }
        return false;
    }
}
