package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Locale;
import java.util.function.BiConsumer;

public final class RouteJointProbe {

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final int[] keys;
    private final float[] yaws;
    private final BiConsumer<int[], float[]> save;

    public RouteJointProbe(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, int[] keys, float[] yaws, BiConsumer<int[], float[]> save) {
        this.world = world;
        this.worlds = worlds;
        this.start = start;
        this.goal = goal;
        this.keys = keys;
        this.yaws = yaws;
        this.save = save;
    }

    private FastWorld at(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    public void run(String what) {
        if (what.equals("show")) {
            show();
        }
        if (what.equals("why")) {
            RouteJointPlan base = new RouteJointPlan(new RouteJointScript(world, worlds, start, keys, yaws), new double[]{-1e9, 1e9, -1e9, 1e9}, keys.length + 40);
            base.begin(RouteJointPlan.ownCounts(base.script), null);
            System.out.println("INSIDE" + base.inside(40));
            for (int t = 140; t < 152 && keys.length > 260; t++) {
                RouteJointScript.Step s = base.steps[t];
                System.out.println("at " + t + " " + base.x[t] + " " + base.z[t] + " y " + s.from + ">" + s.to + " stands " + s.stands + " floor " + s.floor);
                if (s.stands) {
                    for (double[] r : base.script.tops(s, base.x[t], base.z[t], t)) {
                        System.out.println("   top " + java.util.Arrays.toString(r));
                    }
                    for (double[] r : RouteJointScript.boxes(world, (int) base.x[t], (int) base.z[t], s.floor - 1.2, s.floor + 0.1)) {
                        System.out.println("   box " + java.util.Arrays.toString(r));
                    }
                }
            }
            for (int t = 1180; t < 134 && keys.length > 260; t++) {
                RouteJointScript.Step s = base.steps[t];
                System.out.println(t + " " + base.x[t] + " " + base.z[t] + " y " + s.from + ">" + s.to + " ladder " + s.ladder + " climbs " + s.climbs + " stop " + s.stopX + s.stopZ + " carry " + s.carry + " u " + base.chain.thrustX[t] + " " + base.chain.thrustZ[t] + " r " + s.radius);
            }
        }
        if (what.equals("greedy")) {
            greedy();
        }
        if (what.equals("search")) {
            search();
        }
        if (what.equals("windows")) {
            windows();
        }
        if (what.equals("price")) {
            price();
        }
    }

    private boolean land(RouteJointPlan plan) {
        long began = System.nanoTime();
        int inside = plan.inside();
        plan.spread(25);
        System.out.print("inside " + inside + " > " + plan.inside() + " ");
        RouteJointLand land = new RouteJointLand(plan);
        boolean landed = land.walk(goal);
        System.out.println(String.format(Locale.ROOT, "WALK %d %b miss %.7f ms %.1f %s %s", plan.n, landed, land.miss, (System.nanoTime() - began) / 1.0e6, land.said, plan.where(5)));
        landed = landed || land.land(goal);
        System.out.println(String.format(Locale.ROOT, "LAND %d %b miss %.7f rounds %d ms %.1f %s %s", plan.n, landed, land.miss, land.rounds, (System.nanoTime() - began) / 1.0e6, java.util.Arrays.toString(plan.counts), landed ? "" : land.said + plan.where(8)));
        if (!landed && land.said.contains("height")) {
            int bad = Integer.parseInt(land.said.split(" ")[1]);
            for (int t = bad - 2; t <= bad + 1; t++) {
                RouteJointScript.Step q = plan.steps[t];
                RouteJointChain c = plan.chain;
                System.out.println(" state " + t + " stay " + plan.stayAt[t] + " " + c.placeX[t] + " " + c.placeZ[t] + " y " + q.from + ">" + q.to + " stands " + q.stands + " grounded " + q.grounded
                        + " x " + c.low[2 * t] + ".." + c.high[2 * t] + " z " + c.low[2 * t + 1] + ".." + c.high[2 * t + 1] + " tops " + java.util.Arrays.deepToString(plan.script.tops(q, c.placeX[t], c.placeZ[t], t))
                        + " walls " + java.util.Arrays.deepToString(plan.script.sweep(q, c.placeX[t], c.placeZ[t], t)));
            }
        }
        if (landed) {
            save.accept(land.keys, land.yaws);
        }
        return landed;
    }

    public static void pool(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, java.util.List<int[]> keys, java.util.List<float[]> yaws, java.util.function.BiConsumer<int[], float[]> save) {
        long began = System.nanoTime();
        RouteJointPool pool = new RouteJointPool(world, worlds, start, new double[]{goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z});
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < keys.size(); i++) {
            RouteJointPool.Row row = pool.add(keys.get(i), yaws.get(i), true);
            best = Math.min(best, keys.get(i).length);
            RouteJointPlan own = pool.plan(row, 0);
            double cost = own.settle(RouteJointPool.ENOUGH);
            System.out.println("ROUTE " + keys.get(i).length + " " + row + " cost " + cost + " legs " + pool.legs() + " nodes " + pool.nodes());
        }
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        pool.over = () -> System.nanoTime() > end;
        int last = 0;
        long thinking = 0L;
        for (int round = 0; System.nanoTime() < end; round++) {
            long t0 = System.nanoTime();
            RouteJointPool.Row row = pool.next(best);
            thinking += System.nanoTime() - t0;
            if (row == null) {
                System.out.println("NONE under " + best);
                break;
            }
            int ticks = row.ticks();
            if (ticks != last) {
                System.out.println("ATLEAST " + ticks + " round " + round + " cuts " + pool.cutCount + " windows " + pool.windows + " ms " + (System.nanoTime() - began) / 1000000 + " master ms " + thinking / 1000000);
                last = ticks;
            }
            RouteJointPlan plan = pool.whole(row);
            if (plan.cost >= RouteJointPool.CLEAN) {
                pool.learn(row, plan);
                continue;
            }
            plan.spread(RouteJointPool.SPREADS);
            RouteJointLand land = new RouteJointLand(plan);
            boolean landed = land.walk(goal) || land.land(goal);
            System.out.println("OPEN " + ticks + " landed " + landed + String.format(Locale.ROOT, " miss %.7f", land.miss) + " ms " + (System.nanoTime() - began) / 1000000 + " " + row + (landed ? "" : " " + land.said + plan.where(4)));
            if (landed) {
                best = ticks;
                save.accept(land.keys, land.yaws);
            } else {
                pool.close(row);
            }
        }
        System.out.println("END best " + best + " ms " + (System.nanoTime() - began) / 1000000 + " master ms " + thinking / 1000000 + " solves " + pool.solves + " windows " + pool.windows + " cuts " + pool.cutCount);
    }

    private void windows() {
        RouteJointScript script = new RouteJointScript(world, worlds, start, keys, yaws);
        double[] region = {goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z};
        RouteJointSearch search = new RouteJointSearch(script, region);
        int[] own = RouteJointPlan.ownCounts(script);
        System.out.println("own " + java.util.Arrays.toString(own));
        for (int more = 0; more < 4; more++) {
            for (int width = 1; width < 3; width++) {
                for (int a = 0; a + width <= own.length; a++) {
                    int[] counts = own.clone();
                    for (int k = a; k < a + width; k++) {
                        counts[k] += script.stays.get(k).springs ? 0 : more;
                    }
                    RouteJointPlan p = search.plan();
                    p.begin(counts, null);
                    p.window(a, a + width - 1);
                    double cost = p.settle(1.0e-13);
                    if (cost > RouteJointSearch.CLEAN) {
                        System.out.println("SHUT more " + more + " stays " + a + ".." + (a + width - 1) + " cost " + cost + " from " + p.first + " to " + p.n + p.where(6) + p.inside(3));
                    }
                }
            }
        }
    }

    private void search() {
        long began = System.nanoTime();
        RouteJointScript script = new RouteJointScript(world, worlds, start, keys, yaws);
        double[] region = {goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z};
        RouteJointSearch search = new RouteJointSearch(script, region);
        search.thorough = Boolean.getBoolean("pkc.joint.thorough");
        RouteJointPlan base = search.plan();
        base.begin(RouteJointPlan.ownCounts(script), null);
        System.out.println("OWN " + base.settle(1.0e-13) + " flown " + search.flown() + " eras " + script.eraCount());
        RouteJointPlan[] likes = {base};
        int last = 0;
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        for (int round = 0; System.nanoTime() < end; round++) {
            int[] counts = search.next(1000);
            if (counts == null) {
                System.out.println("NONE left");
                return;
            }
            int ticks = search.ticks(counts);
            if (ticks != last) {
                System.out.println("ATLEAST " + ticks + " round " + round + " cuts " + search.cuts.size() + " windows " + search.windows + " ms " + (System.nanoTime() - began) / 1000000);
                last = ticks;
            }
            RouteJointPlan plan = search.whole(counts, likes);
            double cost = plan.cost;
            if (cost < RouteJointSearch.CLEAN) {
                System.out.println("OPEN " + ticks + " " + java.util.Arrays.toString(counts) + " ms " + (System.nanoTime() - began) / 1000000 + " solves " + search.solves + " windows " + search.windows);
                if (land(plan)) {
                    System.out.println("LANDED ms " + (System.nanoTime() - began) / 1000000);
                    return;
                }
                search.cuts.add(new RouteJointSearch.Cut(0, counts, counts));
                continue;
            }
            boolean local = search.learn(counts, plan, likes);
            if (round < 40 || !local) {
                RouteJointSearch.Cut cut = search.cuts.get(search.cuts.size() - 1);
                System.out.println((search.exact ? "RIM" : "CUT") + " " + ticks + " miss " + Math.sqrt(cost) + " stays " + cut.from + ".." + cut.to() + " least " + java.util.Arrays.toString(cut.least) + " most " + java.util.Arrays.toString(cut.most) + (local ? "" : " only as a whole"));
            }
        }
    }

    private void greedy() {
        RouteJointScript script = new RouteJointScript(world, worlds, start, keys, yaws);
        double[] region = {goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z};
        int[] own = RouteJointPlan.ownCounts(script);
        RouteJointPlan base = new RouteJointPlan(script, region, keys.length + 40);
        base.begin(own, null);
        System.out.println("OWN " + base.settle(1.0e-13));
        land(base);
        base.begin(own, null);
        base.settle(1.0e-13);
        java.util.Random random = new java.util.Random(5);
        for (int round = 0; round < Integer.getInteger("pkc.joint.rounds", 12); round++) {
            long began = System.nanoTime();
            RouteJointPlan at = base;
            java.util.List<Integer> open = new java.util.ArrayList<Integer>();
            for (int i = 0; i < own.length; i++) {
                open.add(i);
            }
            int solves = 0;
            while (!open.isEmpty()) {
                int i = open.get(round == 0 ? 0 : random.nextInt(open.size()));
                if (at.counts[i] < 2) {
                    open.remove((Integer) i);
                    continue;
                }
                int[] counts = at.counts.clone();
                counts[i]--;
                RouteJointPlan next = new RouteJointPlan(script, region, keys.length + 40);
                next.begin(counts, at);
                solves++;
                if (next.settle(1.0e-13) < 1.0e-11) {
                    at = next;
                } else {
                    open.remove((Integer) i);
                }
            }
            System.out.println("GREEDY " + at.n + " " + java.util.Arrays.toString(at.counts) + " solves " + solves + " ms " + (System.nanoTime() - began) / 1000000);
            land(at);
        }
    }

    private void price() {
        long began = System.nanoTime();
        RouteJointScript script = new RouteJointScript(world, worlds, start, keys, yaws);
        double[] region = {goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z};
        int[] own = RouteJointPlan.ownCounts(script);
        StringBuilder out = new StringBuilder("STAYS " + keys.length);
        int free = 0;
        for (int i = 0; i < own.length; i++) {
            out.append(String.format(Locale.ROOT, " %d:%d@%d", i, own[i], script.stays.get(i).first));
            free += own[i] - 1;
        }
        System.out.println(out + " spare " + free + " read ms " + (System.nanoTime() - began) / 1000000);
        RouteJointPlan base = new RouteJointPlan(script, region, keys.length + 40);
        base.begin(own, null);
        System.out.println("INSIDE" + base.inside(30));
        base.collect();
        double raw = base.chain.follow();
        System.out.println("OWN raw cost " + raw + " at" + base.where(12));
        for (int round = 0; round < 3; round++) {
            began = System.nanoTime();
            base.chain.rounds = 0;
            double cost = base.settle(1.0e-13);
            System.out.println("OWN settled " + cost + " passes " + base.passes + " newton " + base.chain.rounds + " ms " + (System.nanoTime() - began) / 1.0e6 + base.where(12));
        }
        RouteJointPlan less = new RouteJointPlan(script, region, keys.length + 40);
        for (int i = 0; i < own.length; i++) {
            if (own[i] < 2) {
                continue;
            }
            int[] counts = own.clone();
            counts[i]--;
            began = System.nanoTime();
            less.begin(counts, base);
            less.chain.rounds = 0;
            double cost = less.settle(1.0e-13);
            System.out.println(String.format(Locale.ROOT, "LESS %d: miss %.6f b, passes %d newton %d ms %.1f%s", i, Math.sqrt(cost), less.passes, less.chain.rounds, (System.nanoTime() - began) / 1.0e6, less.where(6)));
        }
    }

    private void show() {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = start.copy();
        FastPlayer before = p.copy();
        StringBuilder out = new StringBuilder("SHOW " + keys.length + " goal " + goal.region().min.x + " " + goal.region().max.x + " " + goal.region().min.z + " " + goal.region().max.z + "\n");
        String last = "";
        int from = 0;
        for (int i = 0; i <= keys.length; i++) {
            String kind = (p.onGround ? "G" : "a") + (p.collidedHorizontally ? "h" + (p.motionX == 0 ? "x" : "") + (p.motionZ == 0 ? "z" : "") : "") + (p.collidedVertically && !p.onGround ? "^" : "") + (p.medium == 0 ? "" : "m" + p.medium) + (p.inWater ? "w" : "");
            if (!kind.equals(last) || i == keys.length) {
                out.append(i == 0 ? "" : " x" + (i - from) + "\n").append(String.format(Locale.ROOT, "%d %s (%.4f %.4f %.4f) v %.4f %.4f %.4f", i, kind, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ));
                from = i;
                last = kind;
            }
            if (i < keys.length) {
                before.copyFrom(p);
                p.yaw = yaws[i];
                movement.world(at(i));
                movement.tick(p, keys[i]);
                if (Math.abs(before.motionX) < 0.005 && before.motionX != 0.0 || Math.abs(before.motionZ) < 0.005 && before.motionZ != 0.0) {
                    out.append(" s").append(i);
                }
            }
        }
        out.append(" reached ").append(WaveRoute.reach(goal).reached(p));
        System.out.println(out);
    }
}
