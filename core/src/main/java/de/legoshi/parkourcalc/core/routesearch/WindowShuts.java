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

    static WindowShuts of(WindowScene.Timeline timeline, FastWorld loose, int[] low, int[] high) {
        WindowShuts out = new WindowShuts();
        FastWorld before = timeline.at(0);
        if (ON && loose != null) {
            out.compare(loose, before, 0, low, high);
        }
        for (int t = 1; ON && t <= WindowRollout.MAX_TICKS; t++) {
            FastWorld now = timeline.at(t);
            if (now != before) {
                out.compare(before, now, t, low, high);
                before = now;
            }
        }
        return out;
    }

    static FastWorld without(FastWorld world, FastPlayer player) {
        FastWorld out = null;
        for (int y = WindowScene.floor(player.posY) - 1; ON && y <= WindowScene.floor(player.posY + WindowScene.BODY); y++) {
            for (int z = WindowScene.floor(player.posZ - WindowScene.HALF_WIDTH); z <= WindowScene.floor(player.posZ + WindowScene.HALF_WIDTH); z++) {
                for (int x = WindowScene.floor(player.posX - WindowScene.HALF_WIDTH); x <= WindowScene.floor(player.posX + WindowScene.HALF_WIDTH); x++) {
                    BlockKind kind = world.at(x, y, z);
                    double[] left = new double[kind.boxCount * 6];
                    int n = 0;
                    for (int q = 0; q < kind.boxCount; q++) {
                        if (!holds(placed(kind, q, x, y, z), player)) {
                            System.arraycopy(kind.boxes, q * 6, left, n, 6);
                            n += 6;
                        }
                    }
                    if (n < left.length) {
                        out = out == null ? world.copy() : out;
                        out.set(x, y, z, new BlockKind(kind.id, kind.meta, kind.flags, kind.slipperiness, Arrays.copyOf(left, n)));
                    }
                }
            }
        }
        return out;
    }

    private static double[] placed(BlockKind kind, int q, int x, int y, int z) {
        double[] rect = WindowScene.grown(kind.boxes, q * 6, x, z);
        return new double[]{rect[0], rect[1], rect[2], rect[3], y + kind.boxes[q * 6 + 1], y + kind.boxes[q * 6 + 4]};
    }

    private void compare(FastWorld before, FastWorld now, int tick, int[] low, int[] high) {
        for (int y = low[1]; y <= high[1]; y++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int x = low[0]; x <= high[0]; x++) {
                    BlockKind a = before.at(x, y, z);
                    BlockKind b = now.at(x, y, z);
                    for (int q = 0; a != b && q < b.boxCount; q++) {
                        if (boxes.size() < MOST && !has(a, Arrays.copyOfRange(b.boxes, q * 6, q * 6 + 6))) {
                            boxes.add(placed(b, q, x, y, z));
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
            int first = Math.max(0, since.get(i) - offset);
            if (first <= tick && level(boxes.get(i), states[first]) && staysIn(boxes.get(i), states, first, tick)) {
                out |= 1L << i;
            }
        }
        return out;
    }

    private static boolean staysIn(double[] box, FastPlayer[] states, int first, int tick) {
        for (int t = first; t < tick; t++) {
            if (!holds(box, states[t])) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(double[] box, FastPlayer p) {
        return level(box, p) && p.posX > box[0] + HAIR && p.posX < box[1] - HAIR && p.posZ > box[2] + HAIR && p.posZ < box[3] - HAIR;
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
