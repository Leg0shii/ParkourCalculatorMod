package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

final class WildTops {

    static final double NEAR = 1.2;
    private static final double SAME = 1.0e-6;
    private static final int BESIDE = 3;
    private static final int MISSES = 6;

    static final class Miss {
        final WildArrival from;
        int[] keys;
        float[] yaws;
        double off;
        int tries;

        Miss(WildArrival from, int[] keys, float[] yaws, double off) {
            this.from = from;
            this.keys = keys;
            this.yaws = yaws;
            this.off = off;
        }
    }

    static final class Top {
        final double height;
        final double[] rect;
        final boolean goal;
        final List<Miss> misses = new ArrayList<Miss>();
        volatile double worst = NEAR;
        volatile boolean reached;
        int visits;

        private Top(double height, double[] rect, boolean goal) {
            this.height = height;
            this.rect = rect;
            this.goal = goal;
        }

        double off(double x, double z) {
            return Math.hypot(Math.max(0.0, Math.max(rect[0] - x, x - rect[1])), Math.max(0.0, Math.max(rect[2] - z, z - rect[3])));
        }

        double off(double x, double z, FastPlayer p) {
            return off(x, z) + (goal ? off(p.posX, p.posZ) : 0.0);
        }

        boolean crossed(double y, FastPlayer p) {
            return p.posY < y && y >= height && p.posY <= height;
        }

        boolean holds(FastPlayer p) {
            return p.onGround && Math.abs(p.posY - height) < SAME && off(p.posX, p.posZ) == 0.0;
        }
    }

    private final int[] low;
    private final int wide;
    private final int deep;
    private final Top[][] cells;
    final List<Top> open = new ArrayList<Top>();

    WildTops(FastWorld[] worlds, AABB goal, int[] low, int[] high) {
        this.low = low;
        this.wide = high[0] - low[0] + 1;
        this.deep = high[2] - low[2] + 1;
        this.cells = new Top[wide * deep][0];
        boolean stands = false;
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int y = low[1]; y <= high[1]; y++) {
                    for (int i = 0; i < worlds.length; i++) {
                        BlockKind kind = worlds[i].at(x, y, z);
                        for (int box = 0; box < kind.boxCount && (i == 0 || !kind.equals(worlds[0].at(x, y, z))); box++) {
                            stands |= top(worlds[i], kind.boxes, box * 6, x, y, z, goal);
                        }
                    }
                }
            }
        }
        if (!stands) {
            add(new Top((goal.min.y + goal.max.y) / 2.0, new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z}, true));
        }
    }

    private boolean top(FastWorld world, double[] box, int at, int x, int y, int z, AABB goal) {
        double height = y + box[at + 4];
        int over = (int) Math.floor(height + 0.01);
        if (over > y && covers(world.at(x, over, z))) {
            return false;
        }
        double wider = MovementRules.HALF_WIDTH;
        double[] rect = {x + box[at] - wider, x + box[at + 3] + wider, z + box[at + 2] - wider, z + box[at + 5] + wider};
        double[] on = {Math.max(rect[0], goal.min.x), Math.min(rect[1], goal.max.x), Math.max(rect[2], goal.min.z), Math.min(rect[3], goal.max.z)};
        boolean ends = height > goal.min.y - 0.01 && height < goal.max.y + 0.01 && on[0] <= on[1] && on[2] <= on[3];
        add(new Top(height, ends ? on : rect, ends));
        return ends;
    }

    private static boolean covers(BlockKind kind) {
        double[] b = kind.boxes;
        return kind.boxCount > 0 && b[1] < 0.5 && b[0] == 0.0 && b[2] == 0.0 && b[3] == 1.0 && b[5] == 1.0;
    }

    private void add(Top top) {
        open.add(top);
        for (int x = Math.max(0, (int) Math.floor(top.rect[0] - NEAR) - low[0]); x <= Math.min(wide - 1, (int) Math.floor(top.rect[1] + NEAR) - low[0]); x++) {
            for (int z = Math.max(0, (int) Math.floor(top.rect[2] - NEAR) - low[2]); z <= Math.min(deep - 1, (int) Math.floor(top.rect[3] + NEAR) - low[2]); z++) {
                Top[] old = cells[x * deep + z];
                Top[] out = new Top[old.length + 1];
                System.arraycopy(old, 0, out, 0, old.length);
                out[old.length] = top;
                cells[x * deep + z] = out;
            }
        }
    }

    Top[] around(double x, double z) {
        int i = (int) Math.floor(x) - low[0];
        int k = (int) Math.floor(z) - low[2];
        return i < 0 || k < 0 || i >= wide || k >= deep ? new Top[0] : cells[i * deep + k];
    }

    void reached(FastPlayer p) {
        for (Top top : around(p.posX, p.posZ)) {
            if (!top.goal && !top.reached && top.holds(p)) {
                reached(top, BESIDE);
            }
        }
        open.removeIf(top -> top.reached);
    }

    private void reached(Top top, int beside) {
        top.reached = true;
        top.misses.clear();
        for (Top next : beside == 0 ? new Top[0] : around((top.rect[0] + top.rect[1]) / 2.0, (top.rect[2] + top.rect[3]) / 2.0)) {
            if (!next.goal && !next.reached && Math.abs(next.height - top.height) < SAME) {
                reached(next, beside - 1);
            }
        }
    }

    void misses(Top top, Miss next) {
        Miss worst = null;
        for (Miss known : top.misses) {
            if (known.from == next.from) {
                worst = known;
                break;
            }
            worst = worst == null || known.off > worst.off ? known : worst;
        }
        boolean full = top.misses.size() >= MISSES || worst != null && worst.from == next.from;
        if (top.reached || full && worst.off <= next.off) {
            return;
        }
        if (full) {
            top.misses.remove(worst);
        }
        top.misses.add(next);
        top.worst = top.misses.size() < MISSES ? NEAR : top.misses.stream().mapToDouble(miss -> miss.off).max().orElse(NEAR);
    }
}
