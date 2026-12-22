package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.List;
import java.util.Locale;

public final class ExactLongGates {

    private ExactLongGates() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        int limit = Integer.parseInt(args[0]);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        List<FastPlayer> way = ProofMain.route(p, System.getProperty("pkc.proof.route"));
        ask(p, start, goal, limit, null, 0);
        for (int i = 1; i < way.size(); i++) {
            FastPlayer q = way.get(i);
            if (!q.onGround || way.get(i - 1).onGround) continue;
            double x = Math.floor(q.posX);
            double z = Math.floor(q.posZ);
            for (double[] at : new double[][] {{x, z}, {x - 1, z}, {x + 1, z}, {x, z - 1}, {x, z + 1}}) {
                if (q.posX < at[0] - 0.3 || q.posX > at[0] + 1.3 || q.posZ < at[1] - 0.3 || q.posZ > at[1] + 1.3) continue;
                if (p.world.at((int) at[0], (int) Math.ceil(q.posY) - 1, (int) at[1]).boxCount == 0) continue;
                ask(p, start, goal, limit, new double[] {at[0] - 0.31, at[0] + 1.31, at[1] - 0.31, at[1] + 1.31, q.posY, ProofMap.NEVER}, i);
            }
        }
    }

    private static void ask(RouteBenchSuite.Problem p, FastPlayer start, ProofSearch.Goal goal, int limit, double[] ban, int tick) {
        long begin = System.nanoTime();
        ProofMap.FACTS.clear();
        if (ban != null) ProofMap.FACTS.add(ban);
        ExactCase known = new ExactCase(p.timeline, p.world, start, goal, limit, true);
        int least = known.least();
        System.out.println(String.format(Locale.ROOT, "GATE tick %d %s least %s tops %d of %d in %.1f s", tick, ban == null ? "none" : String.format(Locale.ROOT, "%.0f %.1f %.0f", ban[0] + 0.31, ban[4], ban[2] + 0.31),
                least >= ProofMap.NEVER ? "over " + limit : least, known.map.useful().length, known.map.size(), (System.nanoTime() - begin) / 1e9));
    }
}
