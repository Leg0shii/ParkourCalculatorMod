package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactLongMain {

    private ExactLongMain() {
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }

    public static void main(String[] args) throws Exception {
        int horizon = Integer.parseInt(args[0]);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.long.seconds", "60")) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        ExactLong run = new ExactLong(p.timeline, p.world, start, goal, horizon, new ExactLong.Settings());
        run.say = System.out::println;
        Follow follow = new Follow(System.getProperty("pkc.proof.route") != null ? ProofMain.route(p, System.getProperty("pkc.proof.route")) : ProofMain.path(p, Math.max(p.target, 1)));
        run.watch = follow;
        if (Boolean.getBoolean("pkc.long.map")) pads(run, p, start, goal, horizon);
        run.run(horizon, deadline);
        int reached = ExactLongStore.backward(run.goals);
        say("RESULT %s horizon %d first goal %d stopped %s at %d places %d blocks %d steps %d made %d dominated %d wet %d first %d left at %d back %d need %d", p.label, horizon, run.goalTick,
                run.stopped, run.tick, run.store.size(), run.blocks(), run.steps, run.made, run.store.dominated, run.wet, run.firstWet, run.firstLeft, reached, run.first.need);
        census(run);
        follow.print();
    }

    private static void pads(ExactLong run, RouteBenchSuite.Problem p, FastPlayer start, ProofSearch.Goal goal, final int horizon) {
        long begin = System.nanoTime();
        FastWorld w = p.world;
        double side = Double.parseDouble(System.getProperty("pkc.long.side", "25"));
        double[] region = {Math.max(w.minX(), Math.min(start.posX, goal.minX) - side), Math.max(w.minY(), Math.min(start.posY, goal.y) - side),
                Math.max(w.minZ(), Math.min(start.posZ, goal.minZ) - side), Math.min(w.maxX(), Math.max(start.posX, goal.maxX) + side),
                Math.min(w.maxY(), Math.max(start.posY, goal.y) + side), Math.min(w.maxZ(), Math.max(start.posZ, goal.maxZ) + side)};
        final ProofMap map = new ProofMap(java.util.Arrays.asList(run.all), region, goal, start);
        double one = (System.nanoTime() - begin) / 1e9;
        map.limit(horizon, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ)));
        int least = ExactCase.NEVER;
        for (ProofMap.Pad pad : map.useful()) least = Math.min(least, pad.fromStart + pad.toGoal);
        say("PADS %d useful %d least %d seconds %.1f %.1f", map.size(), map.useful().length, least, one, (System.nanoTime() - begin) / 1e9);
        run.ahead = new ExactLong.Ahead() {
            @Override
            public boolean dead(double y0, double y1, double vy, boolean ground, ProofSet set, int tick) {
                return !map.alive(set, y0, y1, vy, ground, horizon - tick);
            }
        };
    }

    static final class Follow implements ExactLong.Watch {
        final List<FastPlayer> path;
        final int[] earliest;
        final List<List<ExactLongStore.Held>> holds = new ArrayList<List<ExactLongStore.Held>>();
        private final java.util.Map<Long, List<Integer>> bySpeed = new java.util.HashMap<Long, List<Integer>>();

        Follow(List<FastPlayer> path) {
            this.path = path;
            earliest = new int[path.size()];
            for (int i = 0; i < path.size(); i++) {
                earliest[i] = ExactLongStore.NEVER;
                holds.add(new ArrayList<ExactLongStore.Held>());
                long vy = Double.doubleToLongBits(path.get(i).motionY + 0.0);
                List<Integer> list = bySpeed.get(vy);
                if (list == null) bySpeed.put(vy, list = new ArrayList<Integer>());
                list.add(i);
            }
        }

        @Override
        public void layer(int tick, List<ExactLongStore.Held> entries) {
            for (ExactLongStore.Held h : entries) {
                List<Integer> list = bySpeed.get(h.place.key.vy);
                if (list == null) continue;
                for (int i : list) {
                    FastPlayer q = path.get(i);
                    if (h.place.key.ground != q.onGround || q.posY < h.low || q.posY > h.high || (h.gait & ~ProofNode.gait(q)) != 0) continue;
                    if (!h.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-7)) continue;
                    earliest[i] = Math.min(earliest[i], tick);
                    holds.get(i).add(h);
                }
            }
            if (tick < path.size() && earliest[tick] > tick) say("LOST at %d %s", tick, path.get(tick).describe());
        }

        void print() {
            StringBuilder out = new StringBuilder("ALONG tick/earliest/need");
            int lost = 0;
            for (int i = 0; i < path.size(); i++) {
                if (earliest[i] > i) lost++;
                boolean lands = i > 0 && path.get(i).onGround != path.get(i - 1).onGround;
                if (i % 10 != 0 && !lands && i + 1 < path.size()) continue;
                int need = ExactLongStore.NEVER;
                for (ExactLongStore.Held h : holds.get(i)) need = Math.min(need, h.need);
                out.append(String.format(Locale.ROOT, " %d/%d/%d%s", i, earliest[i] == ExactLongStore.NEVER ? -1 : earliest[i], need == ExactLongStore.NEVER ? -1 : need, path.get(i).onGround ? "g" : ""));
            }
            System.out.println(out);
            say("ROUTE ticks %d lost %d", path.size() - 1, lost);
        }
    }

    private static void census(ExactLong run) {
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<String, Integer>();
        java.util.Set<String> levels = new java.util.HashSet<String>();
        java.util.Set<String> cells = new java.util.HashSet<String>();
        java.util.Set<Long> speeds = new java.util.HashSet<Long>();
        for (java.util.Map<ExactLongStore.Key, ExactLongStore.Place> m : run.store.places) {
            for (ExactLongStore.Place place : m.values()) {
                ExactLongStore.Key k = place.key;
                levels.add(k.y + " " + k.vy + " " + k.ground);
                speeds.add(k.vy);
                cells.add(k.block + " " + k.cell);
                kinds.merge(k.ground ? "ground" : Math.abs(k.y) > 1L << 40 ? "air exact" : "air range", 1, Integer::sum);
            }
        }
        say("CENSUS heights %d speeds %d cells %d kinds %s", levels.size(), speeds.size(), cells.size(), kinds);
    }
}
