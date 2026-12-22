package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public final class RouteJointProbe {

    private RouteJointProbe() {
    }

    public static void rows(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, List<int[]> keys, List<float[]> yaws, List<Boolean> arrives, BiConsumer<int[], float[]> save) {
        long began = System.nanoTime();
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        check = Boolean.getBoolean("pkc.joint.check") ? keys.get(keys.size() - 1) : null;
        checkYaws = check == null ? null : yaws.get(yaws.size() - 1);
        RouteJointRows rows = new RouteJointRows(world, worlds, start, goal, () -> System.nanoTime() > end);
        for (int i = 0; i < keys.size() - (Boolean.getBoolean("pkc.joint.check") ? 1 : 0); i++) {
            rows.add(keys.get(i), yaws.get(i), arrives.get(i));
        }
        while (rows.slice((k, y) -> {
            System.out.println("FOUND " + k.length + " ms " + (System.nanoTime() - began) / 1000000);
            save.accept(k, y);
            rows.add(k, y, true);
        })) {
            continue;
        }
        System.out.println(rows.note());
        for (int t = 0; t < 400; t++) {
            for (double[] w : rows.wishes(t)) {
                System.out.println(String.format(Locale.ROOT, "WISH of %d: %.0f to %.0f in %.0f, missing %.5f at %.3f %.3f move %.4f %.4f", t, w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7]));
            }
        }
        RouteJointPool.Row asked = check == null ? null : rows.pool.row(check, checkYaws, true);
        if (asked != null) {
            System.out.println("CHECK " + asked.ticks() + " " + asked + rows.pool.forbids(asked));
        }
    }

    private static final boolean detail = Boolean.getBoolean("pkc.joint.detail");

    public static String lacks(RouteJointRows rows, String name, int[] keys, float[] yaws) {
        RouteJointPool pool = rows.pool;
        int legs = pool.legs();
        int nodes = pool.nodes();
        pool.looking = true;
        RouteJointPool.Row row = pool.row(keys, yaws, true);
        pool.looking = false;
        StringBuilder out = new StringBuilder("LACKS " + name);
        if (row == null) {
            return out.append(" refused").toString();
        }
        int missing = 0;
        for (RouteJointPool.Leg leg : row.legs) {
            if (leg.id < legs) {
                continue;
            }
            missing++;
            boolean here = leg.from.id >= nodes || leg.to.id >= nodes;
            out.append(here ? " | new place " : " | ").append(shape(leg)).append(String.format(Locale.ROOT, " y%.2f>%.2f", leg.from.height, leg.to.height));
            if (!here) {
                out.append(" known:");
                for (RouteJointPool.Leg other : leg.from.out) {
                    if (other.to == leg.to && other.id < legs) {
                        out.append(' ').append(shape(other));
                    }
                }
            }
        }
        if (missing > 0) {
            return out.toString();
        }
        out.append(" nothing, row ").append(row).append(pool.forbids(row));
        pool.thin(false);
        RouteJointPool.Row next = pool.next(9999);
        out.append(" next ").append(next == null ? "none" : next.ticks() + " " + next);
        pool.over = () -> false;
        for (int kind = 0; kind < 4; kind++) {
            pool.thin(kind > 1);
            pool.exact(kind % 2 == 1);
            for (int a = 0; a <= row.counts.length; a++) {
                for (int b = a - 1; b < row.counts.length; b++) {
                    if (b + 1 < row.legs.length && !pool.holds(row, a, b)) {
                        out.append(kind > 1 ? "\n thin" : "\n").append(kind % 2 == 1 ? " exact" : " wide").append(" window ").append(a).append("..").append(b).append(String.format(Locale.ROOT, " refused %.2e", pool.lastCost));
                        if (detail) {
                            RouteJointScript own = new RouteJointScript(pool.world, pool.worlds, pool.start, keys, yaws);
                            out.append('\n').append(pool.lastPlan.where(8)).append('\n').append(pool.lastPlan.inside(30)).append("\nreal path");
                            for (int t = 0; t < own.path.length; t++) {
                                out.append(String.format(Locale.ROOT, "%n%d %.4f %.4f %s", t, own.path[t][0], own.path[t][1], t < own.steps.length ? String.format(Locale.ROOT, "y %.3f>%.3f ground %b jump %b wall %b %b ladder %b climb %b sneak %b", own.steps[t].from, own.steps[t].to, own.steps[t].grounded, own.steps[t].jump, own.steps[t].stopX, own.steps[t].stopZ, own.steps[t].ladder, own.steps[t].climbs, own.steps[t].sneaks) : ""));
                            }
                        }
                    }
                }
            }
        }
        return out.toString();
    }

    private static String shape(RouteJointPool.Leg leg) {
        StringBuilder out = new StringBuilder();
        String last = "";
        int run = 0;
        for (RouteJointScript.Step s : leg.steps) {
            String now = (s.grounded ? s.jump ? "J" : "G" : s.sneaks ? "S" : s.climbs ? "C" : s.ladder ? "L" : "a") + (s.stopX ? "x" : "") + (s.stopZ ? "z" : "") + (s.bumps ? "^" : "") + (s.slips ? "e" : "") + (s.bounces ? "o" : "");
            if (!now.equals(last) && run > 0) {
                out.append(last).append(run).append(' ');
                run = 0;
            }
            last = now;
            run++;
        }
        return "[" + out.append(last).append(run) + "]";
    }

    public static void truth(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, List<int[]> keys, List<float[]> yaws, List<Boolean> arrives) {
        RouteJointRows rows = new RouteJointRows(world, worlds, start, goal, () -> false);
        RouteJointPool pool = rows.pool;
        java.util.List<RouteJointPool.Row> all = new java.util.ArrayList<RouteJointPool.Row>();
        for (int i = 0; i < keys.size(); i++) {
            RouteJointPool.Row row = pool.row(keys.get(i), yaws.get(i), arrives.get(i));
            if (row != null && arrives.get(i)) {
                all.add(row);
            }
        }
        double[] hopeless = {0.02, 0.02, 0.02, 0.02};
        int[] same = {0, 2, 3, 6};
        java.util.Set<String> shown = new java.util.HashSet<String>();
        for (int v = 0; v < hopeless.length; v++) {
            RouteJointPool.hopeless = hopeless[v];
            RouteJointPool.doubtMost = same[v];
            pool.exact(true);
            long t0 = System.nanoTime();
            int asked = 0;
            StringBuilder missed = new StringBuilder();
            int wrong = 0;
            for (int r = 0; r < all.size(); r += 3) {
                RouteJointPool.Row row = all.get(r);
                for (int width = 1; width <= 3; width++) {
                    for (int a = 1; a + width <= row.counts.length; a += 2) {
                        asked++;
                        if (!pool.holds(row, a, a + width - 1)) {
                            wrong++;
                            String key = String.format(Locale.ROOT, "%d %.1e", row.legs[a].id, pool.lastCost);
                            if (shown.add(key) && shown.size() < 12) {
                                System.out.println("WRONG r" + r + " a" + a + " w" + width + " cost " + pool.lastCost + " legs " + row.legs[a - 1].id + ":" + row.legs[a - 1].steps.length + " " + row.counts[a - 1] + " " + row.legs[a].id + ":" + row.legs[a].steps.length + " " + row.counts[a] + " " + row.legs[a + 1].id + ":" + row.legs[a + 1].steps.length + pool.lastPlan.where(12) + pool.lastPlan.inside(3));
                                int first = pool.lastPlan.first;
                                for (int t = first; t < Math.min(pool.lastPlan.n + 1, first + 7); t++) {
                                    RouteJointScript.Step s = pool.lastPlan.steps[t];
                                    System.out.println(String.format(Locale.ROOT, "    t%d y %.3f>%.3f g %b j %b l %b c %b n %b stop %b %b r %.4f at %.4f %.4f", t, s.from, s.to, s.grounded, s.jump, s.ladder, s.climbs, s.sneaks, s.stopX, s.stopZ, s.radius, pool.lastPlan.x[t], pool.lastPlan.z[t]));
                                }
                            }
                            missed.append(String.format(Locale.ROOT, " r%d a%d w%d %.1e", r, a, width, pool.lastCost));
                        }
                    }
                }
            }
            System.out.println("TRUTH hopeless " + hopeless[v] + " same " + same[v] + " asked " + asked + " wrong " + wrong + " ms " + (System.nanoTime() - t0) / 1000000 + missed);
        }
    }

    public static int[] check;
    public static float[] checkYaws;

    public static void pool(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, List<int[]> keys, List<float[]> yaws, BiConsumer<int[], float[]> save) {
        long began = System.nanoTime();
        java.util.Map<String, Integer> top = new java.util.TreeMap<String, Integer>();
        if (Boolean.getBoolean("pkc.joint.samples")) {
            sample(Thread.currentThread(), top);
        }
        RouteJointPool pool = new RouteJointPool(world, worlds, start, new double[]{goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z});
        int best = Integer.MAX_VALUE;
        RouteJointPool.Row first = null;
        for (int i = 0; i < keys.size(); i++) {
            RouteJointPool.Row row = pool.row(keys.get(i), yaws.get(i), true);
            if (row == null) {
                System.out.println("ROUTE " + keys.get(i).length + " refused");
                continue;
            }
            first = keys.get(i).length < best ? row : first;
            best = Math.min(best, keys.get(i).length);
            RouteJointPlan own = pool.plan(row, 0);
            double cost = own.settle(RouteJointPool.ENOUGH);
            System.out.println("ROUTE " + keys.get(i).length + " " + row + (cost > 1.0e-10 ? " MISS" + own.where(6) + own.inside(4) : "") + " cost " + cost + " legs " + pool.legs() + " nodes " + pool.nodes());
        }
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        pool.over = () -> System.nanoTime() > end;
        System.out.println("START " + start.posX + " " + start.posZ + " move " + start.motionX + " " + start.motionZ + " ground " + start.onGround + " sprint " + start.sprinting);
        int last = 0;
        RouteJointPool.Row lastRow = first;
        long thinking = 0L;
        for (int round = 0; System.nanoTime() < end; round++) {
            long t0 = System.nanoTime();
            RouteJointPool.Row row = pool.next(best);
            thinking += System.nanoTime() - t0;
            if (row == null) {
                System.out.println("NONE under " + best + " legs " + pool.legs() + " ms " + (System.nanoTime() - began) / 1000000);
                if (Integer.getInteger("pkc.joint.fresh", 2) >= 0 && lastRow != null && pool.fresh(lastRow, Integer.getInteger("pkc.joint.fresh", 2), Long.MAX_VALUE)) {
                    System.out.println("FRESH legs " + pool.legs() + " nodes " + pool.nodes() + " tried " + pool.freshTried + " kept " + pool.freshKept + " ms " + (System.nanoTime() - began) / 1000000);
                    continue;
                }
                System.out.println("FRESH none tried " + pool.freshTried);
                if (pool.vary(1 << 20, true, null)) {
                    System.out.println("VARY legs " + pool.legs());
                    continue;
                }
                break;
            }
            int ticks = row.ticks();
            if (ticks != last) {
                System.out.println("ATLEAST " + ticks + " round " + round + " cuts " + pool.cutCount + " windows " + pool.windows + " ms " + (System.nanoTime() - began) / 1000000 + " master ms " + thinking / 1000000);
                last = ticks;
            }
            RouteJointPlan plan = pool.solve(row);
            if (plan.cost >= RouteJointPool.CLEAN) {
                continue;
            }
            long fixes = pool.fixes;
            RouteJointLand land = pool.land(row, plan, goal);
            boolean landed = land.said.equals("end") && land.landed || land.land(goal);
            System.out.println("OPEN " + ticks + " fixes " + (pool.fixes - fixes) + " broke " + land.broke + " landed " + landed + String.format(Locale.ROOT, " miss %.7f", land.miss) + " ms " + (System.nanoTime() - began) / 1000000 + " " + row + (landed ? "" : " " + land.said + plan.where(4)));
            if (!landed) {
                RouteJointChain c = land.plan().chain;
                String[] words = land.said.split(" ");
                int bad = words[0].equals("tick") ? Integer.parseInt(words[1]) : 0;
                for (int t = Math.max(0, bad - 3); t <= Math.min(bad, land.plan().steps.length - 1); t++) {
                    RouteJointScript.Step s = land.plan().steps[t];
                    System.out.println(String.format(Locale.ROOT, "   t%d y %.4f>%.4f g %b j %b l %b c %b n %b stop %b %b r %.4f key %d at %.5f %.5f box %.4f..%.4f %.4f..%.4f", t, s.from, s.to, s.grounded, s.jump, s.ladder, s.climbs, s.sneaks, s.stopX, s.stopZ, s.radius, land.keys[t], c.placeX[t], c.placeZ[t], c.low[2 * t], c.high[2 * t], c.low[2 * t + 1], c.high[2 * t + 1]));
                }
            }
            if (landed) {
                best = ticks;
                lastRow = row;
                save.accept(land.keys, land.yaws);
            } else {
                pool.close(row);
            }
        }
        synchronized (top) {
            top.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(40).forEach(e -> System.out.println("SAMPLE " + e.getValue() + " " + e.getKey()));
        }
        System.out.println("END best " + best + " ms " + (System.nanoTime() - began) / 1000000 + " master ms " + thinking / 1000000 + " solves " + pool.solves + " windows " + pool.windows + " cuts " + pool.cutCount);
    }

    private static void sample(Thread of, java.util.Map<String, Integer> top) {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(4L);
                } catch (InterruptedException e) {
                    return;
                }
                java.util.Set<String> seen = new java.util.HashSet<String>();
                StackTraceElement[] all = of.getStackTrace();
                synchronized (top) {
                    if (all.length > 0) {
                        top.merge("SELF " + all[0].getClassName().replaceAll(".*\\.", "") + "." + all[0].getMethodName(), 1, Integer::sum);
                    }
                    for (StackTraceElement e : all) {
                        if (e.getClassName().contains("RouteJoint") && seen.add(e.getMethodName())) {
                            top.merge(e.getClassName().replaceAll(".*\\.", "") + "." + e.getMethodName(), 1, Integer::sum);
                        }
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }
}
