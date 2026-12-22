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
            if (t % 4 == 0) least.append(' ').append(last - t).append('/').append(first(c, node, last - t, null)).append('/').append(first(c, node, last - t, field));
        }
        if (Boolean.getBoolean("pkc.back.trace")) for (int t = 0; t <= last; t++) System.out.println(t + " " + (last - t) + " " + (field.dead(node(rules, path.get(t), t), last - t) ? "DEAD " : "") + path.get(t).describe());
        ProofNode begin = node(rules, path.get(0), 0);
        int most = first(c, begin, last, field);
        System.out.println("WAY " + most + field.way(begin, most));
        System.out.println(String.format(Locale.ROOT, "ROUTE %s ticks %d lands %d %s pads %d pools %d map %.2f field %.2f left/map/field%s", args[1].replaceAll(".*/", ""), ticks, last,
                lost < 0 ? "kept" : "LOST at " + lost + " " + path.get(lost).describe(), field.pads.length, c.map.pools(), c.mapSeconds, field.seconds, least));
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
