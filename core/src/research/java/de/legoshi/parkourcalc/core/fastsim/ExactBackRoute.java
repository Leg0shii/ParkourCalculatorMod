package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.Locale;

public final class ExactBackRoute {

    private ExactBackRoute() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        int ticks = Integer.parseInt(args[0]);
        List<FastPlayer> path = args[1].endsWith("hand") ? ProofMain.path(p, p.target) : ProofMain.route(p, args[1]);
        ExactCase c = ProofMain.problem(p, ticks - 1);
        ExactBackField field = new ExactBackField(c);
        ProofRules rules = c.rules();
        int last = 0;
        while (last < path.size() - 1 && !lands(c, path.get(last))) last++;
        int lost = -1;
        StringBuilder least = new StringBuilder();
        for (int t = 0; t <= last; t++) {
            ProofNode node = node(rules, path.get(t), t);
            boolean wet = c.liquids != null && c.liquids.possible(node.set, node.low, node.high, node.vy, last - t);
            if (lost < 0 && !wet && last - t <= c.horizon && field.dead(node, last - t)) lost = t;
            if (t % 4 == 0) least.append(' ').append(last - t).append('/').append(first(c, node, last - t, null)).append('/').append(first(c, node, last - t, field)).append('/').append(chain(node, first(c, node, last - t, field), last - t, field));
        }
        if (Boolean.getBoolean("pkc.back.trace")) for (int t = 0; t <= last; t++) System.out.println(t + " " + (last - t) + " " + (field.dead(node(rules, path.get(t), t), last - t) ? "DEAD " : "") + path.get(t).describe());
        if (Boolean.getBoolean("pkc.back.pads")) {
            for (ProofMap.Pad q : field.pads) System.out.println(String.format(Locale.ROOT, "PAD %s from %d to %d x %.3f..%.3f y %.4f..%.4f z %.3f..%.3f", q.goal ? "goal" : q.pool ? "pool" : q.ladder ? "ladder" : q.slime ? "slime" : "top", q.fromStart, q.toGoal, q.x0, q.x1, q.low, q.high, q.z0, q.z1));
        }
        if (Boolean.getBoolean("pkc.back.slices")) slices(c, path.subList(0, last + 1));
        ProofNode begin = node(rules, path.get(0), 0);
        int most = first(c, begin, last, field);
        for (int k = most; k <= last; k++) {
            String way = field.way(begin, k);
            System.out.println("WAY " + k + way);
            if (!way.endsWith("none")) break;
        }
        System.out.println(String.format(Locale.ROOT, "ROUTE %s ticks %d lands %d %s pads %d pools %d map %.2f field %.2f left/map/field%s", args[1].replaceAll(".*/", ""), ticks, last,
                lost < 0 ? "kept" : "LOST at " + lost + " " + path.get(lost).describe(), field.pads.length, c.map.pools(), c.mapSeconds, field.seconds, least));
    }

    private static void slices(ExactCase c, List<FastPlayer> path) {
        double[] box = {1.0e9, 1.0e9, 1.0e9, -1.0e9, -1.0e9, -1.0e9};
        for (FastPlayer q : path) {
            double[] at = {q.posX, q.posY, q.posZ};
            for (int a = 0; a < 3; a++) {
                box[a] = Math.min(box[a], at[a]);
                box[a + 3] = Math.max(box[a + 3], at[a]);
            }
        }
        for (int y = (int) Math.floor(box[4]) + 2; y >= (int) Math.floor(box[1]) - 1; y--) {
            System.out.println("y " + y + " x from " + ((int) Math.floor(box[0]) - 3));
            for (int z = (int) Math.floor(box[2]) - 3; z <= (int) Math.floor(box[5]) + 3; z++) {
                StringBuilder row = new StringBuilder().append(z).append(' ');
                for (int x = (int) Math.floor(box[0]) - 3; x <= (int) Math.floor(box[3]) + 3; x++) {
                    BlockKind kind = c.worlds.get(0).at(x, y, z);
                    int here = -1;
                    for (int t = 0; t < path.size(); t++) {
                        FastPlayer q = path.get(t);
                        if ((int) Math.floor(q.posX) == x && (int) Math.floor(q.posZ) == z && (int) Math.floor(q.posY) == y) here = t;
                    }
                    double[] b = kind.boxCount == 0 ? null : ProofRuleLines.box(kind, 0, x, y, z);
                    String sign = b == null ? "  ." : b[3] - b[0] >= 1 && b[4] - b[1] >= 1 && b[5] - b[2] >= 1 ? " ##" : b[4] - b[1] < 1 ? " __" : " ||";
                    row.append(here >= 0 ? String.format(" %2d", here) : sign);
                }
                System.out.println(row);
            }
        }
    }

    private static String chain(ProofNode node, int from, int most, ExactBackField field) {
        for (int k = from; k <= most; k++) if (!field.way(node, k).endsWith("none")) return k + "";
        return "LOST";
    }

    private static int first(ExactCase c, ProofNode node, int most, ExactBackField field) {
        for (int k = 0; k < Math.min(most, c.horizon); k++) {
            if (field == null ? c.map.alive(node.set, node.low, node.high, node.vy, node.ground, k) : !field.dead(node, k)) return k;
        }
        return most;
    }

    private static ProofNode node(ProofRules rules, FastPlayer q, int tick) {
        return new ProofNode(tick, q.posY, q.motionY, q.onGround, rules.cellX(q), rules.cellZ(q), ProofNode.gait(q), ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ), null);
    }

    private static boolean lands(ExactCase c, FastPlayer q) {
        return q.onGround && Math.abs(q.posY - c.goal.y) <= ExactCase.GOAL_TOLERANCE && q.posX >= c.goal.minX && q.posX <= c.goal.maxX && q.posZ >= c.goal.minZ && q.posZ <= c.goal.maxZ;
    }
}
