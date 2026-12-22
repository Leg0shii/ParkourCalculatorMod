package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class ExactLongGates {

    private static final double RIM = 0.31;

    private ExactLongGates() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        int limit = Integer.parseInt(args[0]);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        List<FastPlayer> way = ProofMain.route(p, System.getProperty("pkc.proof.route"));
        List<double[]> tops = new ArrayList<double[]>();
        List<Integer> ticks = new ArrayList<Integer>();
        String wanted = System.getProperty("pkc.gates.at", "");
        for (int i = 1; i < way.size() && i <= limit; i++) {
            FastPlayer q = way.get(i);
            if (!q.onGround || way.get(i - 1).onGround) continue;
            double[] top = top(p, q);
            if (top == null || !wanted.isEmpty() && !Arrays.asList(wanted.split(",")).contains(String.valueOf(i))) continue;
            tops.add(top);
            ticks.add(i);
        }
        if (Boolean.getBoolean("pkc.gates.list")) {
            FastWorld base = p.timeline == null ? p.world : p.timeline[0];
            int before = 0;
            for (int i = 0; i < tops.size(); i++) {
                double[] t = tops.get(i);
                boolean ladder = false;
                for (int x = (int) Math.floor(t[0]); x <= (int) Math.floor(t[1]); x++) {
                    for (int z = (int) Math.floor(t[2]); z <= (int) Math.floor(t[3]); z++) ladder |= base.at(x, (int) Math.floor(t[4]), z).has(BlockKind.LADDER);
                }
                System.out.println(String.format(Locale.ROOT, "TOP tick %d after %d %.4f,%.2f,%.2f,%.2f,%.2f%s%s", ticks.get(i), ticks.get(i) - before, t[4], t[0], t[1], t[2], t[3],
                        new ExactStart(t[4], t[0], t[1], t[2], t[3], 0.68).plain(base) ? "" : " NOT PLAIN", ladder ? " ladder beside" : ""));
                before = ticks.get(i);
            }
            System.out.println("still " + ExactLongMain.still(p));
            return;
        }
        if (!Boolean.getBoolean("pkc.gates.steps")) {
            if (wanted.isEmpty()) ask(p, start, goal, limit, null, 0);
            for (int i = 0; i < tops.size(); i++) ask(p, start, goal, limit, tops.get(i), ticks.get(i));
            return;
        }
        for (int i = 1; i < tops.size(); i++) {
            double[] to = tops.get(i);
            ask(p, start, new ProofSearch.Goal(to[0], to[1], to[2], to[3], to[4], ExactCase.GOAL_TOLERANCE), ticks.get(i), tops.get(i - 1), ticks.get(i - 1));
        }
    }

    static double[] top(RouteBenchSuite.Problem p, FastPlayer q) {
        double x = Math.floor(q.posX);
        double z = Math.floor(q.posZ);
        for (double[] at : new double[][] {{x, z}, {x - 1, z}, {x + 1, z}, {x, z - 1}, {x, z + 1}, {x - 1, z - 1}, {x + 1, z - 1}, {x - 1, z + 1}, {x + 1, z + 1}}) {
            if (q.posX <= at[0] - 0.3 || q.posX >= at[0] + 1.3 || q.posZ <= at[1] - 0.3 || q.posZ >= at[1] + 1.3) continue;
            int y = (int) Math.ceil(q.posY) - 1;
            BlockKind kind = p.world.at((int) at[0], y, (int) at[1]);
            for (int i = 0; i < kind.boxCount; i++) if (y + kind.boxes[6 * i + 4] == q.posY) return new double[] {at[0] - RIM, at[0] + 1 + RIM, at[1] - RIM, at[1] + 1 + RIM, q.posY, ProofMap.NEVER};
        }
        return null;
    }

    private static void ask(RouteBenchSuite.Problem p, FastPlayer start, ProofSearch.Goal goal, int limit, double[] ban, int tick) {
        long begin = System.nanoTime();
        ProofMap.FACTS.clear();
        if (ban != null) ProofMap.FACTS.add(ban);
        ExactCase known = new ExactCase(p.timeline, p.world, start, goal, limit, true);
        int least = known.least();
        String table = "";
        if (least <= limit && Boolean.getBoolean("pkc.gates.table")) {
            ProofNode first = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ExactStart.set(start));
            table = new ExactBackField(known).dead(first, limit) ? " table refuses" : " table open";
        }
        System.out.println(String.format(Locale.ROOT, "GATE tick %d %s goal %.0f %.1f %.0f limit %d least %s%s tops %d of %d in %.1f s", tick, ban == null ? "none" : String.format(Locale.ROOT, "%.0f %.1f %.0f", ban[0] + 0.31, ban[4], ban[2] + 0.31), (goal.minX + goal.maxX) / 2 - 0.5, goal.y, (goal.minZ + goal.maxZ) / 2 - 0.5, limit,
                least >= ProofMap.NEVER ? "over" : least, table, known.map.useful().length, known.map.size(), (System.nanoTime() - begin) / 1e9));
    }
}
