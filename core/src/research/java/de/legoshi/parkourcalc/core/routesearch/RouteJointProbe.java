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

    private static String told(RouteJointPool pool, RouteJointPool.Row row, RouteJointCut cut, int[] keys, float[] yaws) {
        StringBuilder out = new StringBuilder(cut.prices == null ? "box" : "sum");
        RouteJointScript s = new RouteJointScript(pool.world, pool.worlds, pool.start, keys, yaws);
        int slots = cut.legs.length;
        for (int last = slots - 1; last < row.legs.length; last++) {
            if (!cut.forbids(row.legs, row.counts, last)) {
                continue;
            }
            int from = last - slots + 1;
            for (int k = 0; k < slots; k++) {
                RouteJointPool.Leg leg = row.legs[from + k];
                double v = cut.value(k, cut.at(k, leg.id), k == 0 ? 0 : row.counts[from + k - 1]);
                double real = 0.0;
                for (int side = 0; side < 2 && cut.prices != null; side++) {
                    double[] price = cut.prices[k + side];
                    if (price == null) {
                        continue;
                    }
                    int t = s.stays.get(from + k + side - 1).first;
                    RouteJointScript.Step before = s.steps[t - 1];
                    double mx = before.stopX ? 0.0 : s.path[t][0] - s.path[t - 1][0];
                    double mz = before.stopZ ? 0.0 : s.path[t][1] - s.path[t - 1][1];
                    double sum = price[0] * (s.path[t][0] - price[4]) + price[1] * (mx - price[5]) + price[2] * (s.path[t][1] - price[6]) + price[3] * (mz - price[7]);
                    real += side == 0 ? -sum : sum;
                }
                out.append(String.format(Locale.ROOT, " | c%d #%d of %d %.2e real %.2e%s", k == 0 ? 0 : row.counts[from + k - 1], leg.id, cut.legs[k].length, v, real, real < v - 1.0e-9 ? " <<< " + shape(leg) : ""));
            }
            break;
        }
        return out.toString();
    }

    public static String wrongs(RouteJointRows rows, java.util.List<int[]> keys, java.util.List<float[]> yaws) {
        RouteJointPool pool = rows.pool;
        int asked = 0;
        int wrong = 0;
        pool.looking = true;
        for (int i = 0; i < keys.size(); i++) {
            RouteJointPool.Row row = pool.row(keys.get(i), yaws.get(i), true);
            asked += row == null ? 0 : 1;
            java.util.List<RouteJointCut> why = row == null ? new java.util.ArrayList<RouteJointCut>() : pool.refusals(row);
            wrong += why.isEmpty() ? 0 : 1;
            for (int c = 0; c < why.size() && wrong < 6; c++) {
                System.out.println("WHY " + told(pool, row, why.get(c), keys.get(i), yaws.get(i)));
            }
        }
        pool.looking = false;
        return "WRONG " + wrong + " of " + asked + " known routes refused";
    }

    private static final boolean detail = Boolean.getBoolean("pkc.joint.detail");

    private static String ways(RouteJointPool pool, RouteJointPool.Leg leg) {
        try {
            java.lang.reflect.Field field = RouteJointPool.class.getDeclaredField("climbs");
            field.setAccessible(true);
            int lists = 0;
            StringBuilder out = new StringBuilder();
            for (Object c : (java.util.List<?>) field.get(pool)) {
                java.lang.reflect.Field[] f = new java.lang.reflect.Field[5];
                String[] names = {"from", "to", "ways", "asked", "usual"};
                for (int i = 0; i < f.length; i++) {
                    f[i] = c.getClass().getDeclaredField(names[i]);
                    f[i].setAccessible(true);
                }
                if (f[0].get(c) != leg.from || f[1].get(c) != leg.to) {
                    continue;
                }
                lists++;
                java.util.List<?> ways = (java.util.List<?>) f[2].get(c);
                boolean[] asked = (boolean[]) f[3].get(c);
                int open = 0;
                for (boolean b : asked) {
                    open += b ? 0 : 1;
                }
                out.append(" list of ").append(ways.size()).append(" open ").append(open).append(" usual ").append(f[4].get(c));
                for (int i = 0; i < ways.size(); i++) {
                    RouteJointCatch.Way way = (RouteJointCatch.Way) ways.get(i);
                    RouteJointPool.Leg same = new RouteJointPool.Leg(-1, -1, leg.from, leg.to, way.steps, way.path, way.thrust);
                    if (shape(same).equals(shape(leg))) {
                        out.append(asked[i] ? " IN IT, asked" : " IN IT, open");
                    }
                }
            }
            return " (" + lists + " lists" + out + ")";
        } catch (ReflectiveOperationException e) {
            return " (" + e + ")";
        }
    }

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
            double[] p = leg.path[0];
            double[] q = leg.path[leg.steps.length];
            out.append(here ? " | new place " : " | ").append(shape(leg)).append(String.format(Locale.ROOT, " y%.2f>%.2f from %.2f %.2f%s to %.2f %.2f%s", leg.from.height, leg.to.height, p[0], p[1], leg.from.id >= nodes ? " NEW" : "", q[0], q[1], leg.to.id >= nodes ? " NEW" : ""));
            if (!here) {
                out.append(ways(pool, leg)).append(" known:");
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

    public static String stuck(RouteJointRows rows, String name, int[] keys, float[] yaws) {
        RouteJointPool pool = rows.pool;
        pool.over = () -> false;
        java.util.Map<Integer, List<double[][][]>> had = new java.util.HashMap<Integer, List<double[][][]>>();
        for (RouteJointPool.Leg leg : pool.flights()) {
            had.put(leg.id, new java.util.ArrayList<double[][][]>(leg.shapes));
        }
        java.util.Map<List<Integer>, double[][][]> walked = new java.util.HashMap<List<Integer>, double[][][]>(pool.ground);
        pool.looking = true;
        RouteJointPool.Row row = pool.row(keys, yaws, true);
        pool.looking = false;
        java.util.Map<List<Integer>, double[][][]> more = new java.util.HashMap<List<Integer>, double[][][]>(pool.ground);
        pool.ground.clear();
        pool.ground.putAll(walked);
        if (row == null) {
            return "STUCK " + name + " no row";
        }
        java.util.Map<Integer, List<double[][][]>> now = new java.util.HashMap<Integer, List<double[][][]>>();
        for (RouteJointPool.Leg leg : row.legs) {
            now.put(leg.id, new java.util.ArrayList<double[][][]>(leg.shapes));
        }
        StringBuilder out = new StringBuilder("STUCK " + name + " " + keys.length + " " + row);
        RouteJointScript own = new RouteJointScript(pool.world, pool.worlds, pool.start, keys, yaws);
        for (int kind = 0; kind < 4; kind++) {
            pool.thin(kind > 1);
            pool.exact(kind % 2 == 1);
            boolean told = false;
            for (int width = 0; width <= row.counts.length && !told; width++) {
                for (int a = 0; a + width <= row.counts.length && !told; a++) {
                    int b = a + width - 1;
                    if (b + 1 >= row.legs.length) {
                        continue;
                    }
                    for (RouteJointPool.Leg leg : row.legs) {
                        List<double[][][]> keep = had.get(leg.id);
                        leg.shapes.clear();
                        leg.shapes.addAll(keep == null ? now.get(leg.id) : keep);
                    }
                    if (pool.holds(row, a, b)) {
                        continue;
                    }
                    RouteJointPlan bad = pool.lastPlan;
                    double cost = pool.lastCost;
                    int from = Math.max(0, a - 1);
                    RouteJointPool.Row part = row.part(from, Math.min(row.legs.length - 1, b + 2));
                    int far = from == 0 ? 0 : own.stays.get(from - 1).first - 1;
                    RouteJointPlan good = pool.plan(part, 0);
                    good.window(a - from, b - from);
                    int shift = Integer.MIN_VALUE;
                    int t0 = b + 1 < row.counts.length ? own.stays.get(b + 1).first : own.steps.length;
                    shift = t0 - good.n;
                    for (int t = good.first; t <= good.n; t++) {
                        if (t + shift < 0) {
                            continue;
                        }
                        good.x[t] = own.path[t + shift][0];
                        good.z[t] = own.path[t + shift][1];
                        if (t < good.n) {
                            good.chain.thrustX[t] = own.thrust[t + shift][0];
                            good.chain.thrustZ[t] = own.thrust[t + shift][1];
                            good.cutX[t] = own.steps[t + shift].cutX;
                            good.cutZ[t] = own.steps[t + shift].cutZ;
                        }
                    }
                    good.warm = true;
                    double right = good.settle(1.0e-13);
                    for (int k = 2 * good.first + 2; k <= 2 * good.n + 1; k++) {
                        if (good.chain.low[k] > good.chain.high[k]) {
                            out.append(String.format(Locale.ROOT, "%n clash at tick %d %s from %.5f to %.5f", k / 2, k % 2 == 0 ? "x" : "z", good.chain.low[k], good.chain.high[k]));
                            int tt = k / 2;
                            for (int what = 0; what < 4; what++) {
                                double px = good.x[tt];
                                double pz = good.z[tt];
                                double[][] rects = what == 0 ? tt < good.n ? good.script.sweep(good.steps[tt], px, pz, tt) : good.script.still(good.steps[tt - 1], px, pz, tt - 1) : what == 1 ? good.script.edges(good.steps[tt - 1], px, pz, tt - 1) : what == 2 ? tt < good.n ? good.script.tops(good.steps[tt], px, pz, tt) : new double[0][] : good.script.ends(good.steps[tt - 1], px, pz, tt - 1);
                                for (double[] r : rects) {
                                    if (px > r[0] - 0.4 && px < r[1] + 0.4 && pz > r[2] - 0.4 && pz < r[3] + 0.4) {
                                        out.append(String.format(Locale.ROOT, "%n    %s %.3f %.3f %.3f %.3f for %.4f %.4f", what == 0 ? "wall" : what == 1 ? "roof" : what == 2 ? "floor" : "step", r[0], r[1], r[2], r[3], px, pz));
                                    }
                                }
                            }
                        }
                    }
                    for (int t = good.first; right > 1.0e-9 && t < good.n && t + shift >= 0; t++) {
                        if (own.steps[t + shift].slips || own.steps[t + shift].bumps || own.steps[t + shift].rises) {
                            double[] q = own.path[t + shift + 1];
                            for (double[] r : RouteJointScript.boxes(pool.world, RouteJointScript.floor(q[0]), RouteJointScript.floor(q[1]), own.steps[t + shift].from - 1.0, own.steps[t + shift].from + 3.0)) {
                                if (q[0] > r[0] - 0.9 && q[0] < r[3] + 0.9 && q[1] > r[2] - 0.9 && q[1] < r[5] + 0.9) {
                                    out.append(String.format(Locale.ROOT, "%n  BOX x %.3f %.3f y %.3f %.3f z %.3f %.3f", r[0], r[3], r[1], r[4], r[2], r[5]));
                                }
                            }
                        }
                    }
                    java.util.List<String> x = bad.choices();
                    java.util.List<String> y = good.choices();
                    java.util.List<String> both = new java.util.ArrayList<String>(x);
                    both.retainAll(y);
                    x.removeAll(both);
                    y.removeAll(both);
                    out.append(right < 1.0e-9 ? "" : "\n " + good.where(6)).append(String.format(Locale.ROOT, "%n %s%s window %d..%d of %d ticks refused %.2e, told the way %.2e, bans %d, only stuck %s, only real %s", kind > 1 ? "thin " : "", kind % 2 == 1 ? "exact" : "wide", a, b, good.n - good.first, cost, right, bad.banned.size(), x, y));
                    for (int t = good.first; t < good.n && t + shift >= 0 && good.n - good.first < 60; t++) {
                        RouteJointScript.Step g = own.steps[t + shift];
                        out.append(String.format(Locale.ROOT, "%n   tick %d y %.4f>%.4f %s push %.4f of %.4f plan %.4f at %.4f %.4f plan %.4f %.4f lost %d", t, g.from, g.to,
                                (g.grounded ? "ground " : "") + (g.jump ? "jump " : "") + (g.soft ? "soft " : "") + (g.walks ? "walks " : "") + (g.stands ? "stands " : "") + (g.rises ? "rises " : "") + (g.bumps ? "bumps " : "") + (g.slips ? "slips " : "") + (g.ladder ? "ladder " : "") + (g.climbs ? "climbs " : "") + (g.sneaks ? "sneaks " : "") + (g.stopX ? "stopX " : "") + (g.stopZ ? "stopZ " : "") + (g.wet ? "wet " : "") + (g.bounces ? "bounces " : ""),
                                Math.hypot(own.thrust[t + shift][0], own.thrust[t + shift][1]), good.steps[t].radius, Math.hypot(bad.chain.thrustX[t], bad.chain.thrustZ[t]), own.path[t + shift][0], own.path[t + shift][1], bad.x[t], bad.z[t], bad.lost()));
                    }
                    told = true;
                }
            }
        }
        for (RouteJointPool.Leg leg : row.legs) {
            leg.shapes.clear();
            leg.shapes.addAll(now.get(leg.id));
        }
        pool.ground.putAll(more);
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

    private static RouteJointPlan again(RouteJointPool pool, RouteJointPool.Row part, int a, int b) {
        RouteJointPlan p = pool.plan(part, 0);
        p.window(a, b);
        p.settle(1.0e-12);
        return p;
    }

    private static void descend(RouteJointPool pool, RouteJointPool.Row part, int a, int b, RouteJointPlan now, String pad, int depth) {
        for (RouteJointPlan.Choice d : now.doubts(3)) {
            RouteJointPlan p = pool.plan(part, 0);
            p.window(a, b);
            p.from(now, d);
            p.settle(1.0e-12);
            StringBuilder clash = new StringBuilder();
            for (int t = p.first; t <= p.n; t++) {
                for (int k = 2 * t; k <= 2 * t + 1; k++) {
                    if (p.chain.low[k] > p.chain.high[k]) {
                        clash.append(String.format(Locale.ROOT, " CL t%d%s %.5f>%.5f", t, k % 2 == 0 ? "x" : "z", p.chain.low[k], p.chain.high[k]));
                    }
                }
            }
            System.out.println(pad + "TRY " + d.name() + String.format(Locale.ROOT, " worth %.1e cost %.2e", d.price, p.cost) + p.where(6) + clash);
            if (depth < 2 && p.cost > 1.0e-10) {
                descend(pool, part, a, b, p, pad + "  ", depth + 1);
            }
        }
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
        int[] same = {0, 2, 3, Integer.getInteger("pkc.truth.same", 6)};
        java.util.Set<String> shown = new java.util.HashSet<String>();
        boolean every = Boolean.getBoolean("pkc.truth.all");
        for (int v = every ? hopeless.length - 1 : 0; v < hopeless.length; v++) {
            RouteJointPool.hopeless = hopeless[v];
            RouteJointPool.doubtMost = same[v];
            pool.exact(true);
            long t0 = System.nanoTime();
            int asked = 0;
            StringBuilder missed = new StringBuilder();
            int wrong = 0;
            for (int r = 0; r < all.size(); r += every ? 1 : 3) {
                RouteJointPool.Row row = all.get(r);
                for (int width = 1; width <= (every ? 4 : 3); width++) {
                    for (int a = 1; a + width <= row.counts.length; a += every ? 1 : 2) {
                        asked++;
                        if (!pool.holds(row, a, a + width - 1)) {
                            wrong++;
                            String key = String.format(Locale.ROOT, "%d %.1e", row.legs[a].id, pool.lastCost);
                            if (shown.add(key) && shown.size() < 12) {
                                System.out.println("WRONG r" + r + " a" + a + " w" + width + " cost " + pool.lastCost + " legs " + row.legs[a - 1].id + ":" + row.legs[a - 1].steps.length + " " + row.counts[a - 1] + " " + row.legs[a].id + ":" + row.legs[a].steps.length + " " + row.counts[a] + " " + row.legs[a + 1].id + ":" + row.legs[a + 1].steps.length + pool.lastPlan.where(12) + pool.lastPlan.inside(3));
                                int first = pool.lastPlan.first;
                                RouteJointChain c = pool.lastPlan.chain;
                                for (int t = first; t <= pool.lastPlan.n; t++) {
                                    for (int k = 2 * t; k <= 2 * t + 1; k++) {
                                        if (c.low[k] > c.high[k]) {
                                            RouteJointScript.Step s = pool.lastPlan.steps[Math.min(t, pool.lastPlan.steps.length - 1)];
                                            System.out.println(String.format(Locale.ROOT, "    CLASH t%d %s low %.5f high %.5f y %.3f>%.3f floor %.3f jump %b stands %b rises %b bumps %b slips %b stop %b %b", t, k % 2 == 0 ? "x" : "z", c.low[k], c.high[k], s.from, s.to, s.floor, s.jump, s.stands, s.rises, s.bumps, s.slips, s.stopX, s.stopZ));
                                            double[] real = pool.lastPlan.script.path[t];
                                            RouteJointPlan like = pool.whole(row, false);
                                            System.out.println("      now " + pool.lastPlan.x[t] + " " + pool.lastPlan.z[t] + " cost whole " + like.cost + " path " + java.util.Arrays.toString(real));
                                            for (double[] b : pool.lastPlan.script.tops(s, real[0], real[1], t)) {
                                                System.out.println("      top " + java.util.Arrays.toString(b));
                                            }
                                            for (double[] b : pool.lastPlan.script.sweep(s, real[0], real[1], t)) {
                                                System.out.println("      wall " + java.util.Arrays.toString(b));
                                            }
                                        }
                                    }
                                }
                                for (RouteJointPlan.Choice d : pool.lastPlan.doubts(12)) {
                                    System.out.println("    DOUBT " + d.name() + String.format(Locale.ROOT, " price %.2e", d.price));
                                }
                                System.out.println("    banned " + pool.lastPlan.banned.size());
                                for (int t = pool.lastPlan.n - 5; t <= pool.lastPlan.n; t++) {
                                    double[] real = pool.lastPlan.script.path[t];
                                    System.out.println(String.format(Locale.ROOT, "    end t%d plan %.4f %.4f real %.4f %.4f", t, pool.lastPlan.x[t], pool.lastPlan.z[t], real[0], real[1]));
                                }
                                if (every) {
                                    int back = Math.max(0, a - 1);
                                    RouteJointPool.Row part = row.part(back, Math.min(row.legs.length - 1, a + width + 1));
                                    RouteJointPlan anew = pool.plan(part, 0);
                                    anew.window(a - back, a + width - 1 - back);
                                    anew.settle(1.0e-12);
                                    descend(pool, part, a - back, a + width - 1 - back, anew, "      ", 0);
                                    RouteJointPlan full = pool.whole(row, false);
                                    int off = 0;
                                    for (int i = 0; i < back; i++) {
                                        off += row.legs[i].steps.length + row.counts[i] - 1;
                                    }
                                    RouteJointPlan late = null;
                                    for (RouteJointPlan.Choice d : again(pool, part, a - back, a + width - 1 - back).doubts(3)) {
                                        RouteJointPlan p = pool.plan(part, 0);
                                        p.window(a - back, a + width - 1 - back);
                                        p.from(anew, d);
                                        p.settle(1.0e-12);
                                        late = d.name().contains("k5") ? p : late;
                                    }
                                    for (int t = anew.first; late != null && t <= anew.n; t++) {
                                        int u = t + off;
                                        System.out.println(String.format(Locale.ROOT, "    CMP t%d full %.5f %.5f cut %b %b | plan %.5f %.5f cut %b %b box %.5f %.5f %.5f %.5f y %.3f>%.3f / %.3f>%.3f stop %b %b / %b %b r %.4f %.4f", t, full.x[u], full.z[u], full.cutX[u], full.cutZ[u], late.x[t], late.z[t], t < late.n && late.cutX[t], t < late.n && late.cutZ[t], late.chain.low[2 * t], late.chain.high[2 * t], late.chain.low[2 * t + 1], late.chain.high[2 * t + 1],
                                                full.steps[u].from, full.steps[u].to, t < late.steps.length ? late.steps[t].from : 0, t < late.steps.length ? late.steps[t].to : 0, full.steps[u].stopX, full.steps[u].stopZ, t < late.steps.length && late.steps[t].stopX, t < late.steps.length && late.steps[t].stopZ, full.chain.radius[u], late.chain.radius[t]));
                                    }
                                }
                                for (RouteJointPlan.Choice d : pool.lastPlan.banned) {
                                    System.out.println("      BAN " + d.name());
                                }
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

    public static String real(RouteJointRows rows, int[] keys, float[] yaws) {
        RouteJointPool pool = rows.pool;
        RouteJointScript own = new RouteJointScript(pool.world, pool.worlds, pool.start, keys, yaws);
        RouteJointPool.Row row = pool.row(keys, yaws, true);
        if (row == null) {
            return " no row";
        }
        pool.exact(true);
        RouteJointPlan p = pool.plan(row, 0);
        if (p.n != own.steps.length) {
            return " other length " + p.n + " " + own.steps.length;
        }
        for (int t = 0; t <= p.n; t++) {
            p.x[t] = own.path[t][0];
            p.z[t] = own.path[t][1];
        }
        for (int t = 1; t < p.n; t++) {
            RouteJointScript.Step b = p.steps[t - 1];
            p.cutX[t] = !b.stopX && Math.abs(b.carry * (p.x[t] - p.x[t - 1]) + p.steps[t].driftX) < 0.005;
            p.cutZ[t] = !b.stopZ && Math.abs(b.carry * (p.z[t] - p.z[t - 1]) + p.steps[t].driftZ) < 0.005;
        }
        p.collect();
        StringBuilder out = new StringBuilder();
        if (p.lost() > 0) {
            out.append(" lost ").append(p.lost());
        }
        double mx = p.chain.moveX;
        double mz = p.chain.moveZ;
        for (int t = 0; t < p.n; t++) {
            RouteJointScript.Step s = p.steps[t];
            RouteJointScript.Step o = own.steps[t];
            double gx = p.x[t + 1] - p.x[t];
            double gz = p.z[t + 1] - p.z[t];
            double ux = s.stopX ? 0.0 : gx - p.chain.carryX[t] * mx - p.chain.driftX[t];
            double uz = s.stopZ ? 0.0 : gz - p.chain.carryZ[t] * mz - p.chain.driftZ[t];
            double push = Math.hypot(ux, uz);
            String kind = String.format(Locale.ROOT, "%s%s%s%s%s%s%s%s", s.grounded ? "g" : "a", s.jump ? "j" : "", s.ladder ? "L" : "", s.climbs ? "c" : "", s.wet ? "w" : "", s.stopX ? "X" : "", s.stopZ ? "Z" : "", s.walks ? "v" : "");
            if (Math.abs(o.radius - s.radius) > 1.0e-6 || Math.abs(o.carry - s.carry) > 1.0e-6 || o.stopX != s.stopX || o.stopZ != s.stopZ) {
                out.append(String.format(Locale.ROOT, " | %d%s other step r %.4f/%.4f c %.3f/%.3f", t, kind, s.radius, o.radius, s.carry, o.carry));
            }
            if (push > s.radius + 2.0e-6 && !s.ladder) {
                out.append(String.format(Locale.ROOT, " | %d%s push %.5f of %.5f", t, kind, push, s.radius));
            }
            if (s.jump && s.radius > 0.1 && !s.stopX && !s.stopZ && push < s.radius - 1.0e-5) {
                out.append(String.format(Locale.ROOT, " | %d%s jump push only %.5f of %.5f", t, kind, push, s.radius));
            }
            for (int i = 0; i < 2; i++) {
                int k = 2 * t + 2 + i;
                double at = i == 0 ? p.x[t + 1] : p.z[t + 1];
                if (!(i == 0 ? s.stopX : s.stopZ) && (at < p.chain.low[k] - 3.0e-5 || at > p.chain.high[k] + 3.0e-5)) {
                    out.append(String.format(Locale.ROOT, " | %d%s %s %.5f out of %.5f %.5f", t + 1, kind, i == 0 ? "x" : "z", at, p.chain.low[k], p.chain.high[k]));
                }
                if (p.chain.low[k] > p.chain.high[k]) {
                    out.append(String.format(Locale.ROOT, " | %d%s %s crossed %.5f %.5f", t + 1, kind, i == 0 ? "x" : "z", p.chain.low[k], p.chain.high[k]));
                }
                double go = i == 0 ? gx : gz;
                if (!(i == 0 ? s.stopX : s.stopZ) && (go < p.chain.lowMove[k] - 1.0e-6 || go > p.chain.highMove[k] + 1.0e-6)) {
                    out.append(String.format(Locale.ROOT, " | %d%s %s move %.5f out of %.5f %.5f", t + 1, kind, i == 0 ? "x" : "z", go, p.chain.lowMove[k], p.chain.highMove[k]));
                }
            }
            FastWorld w = own.at(t);
            for (double[] b : RouteJointScript.boxes(w, (int) Math.floor(p.x[t + 1]), (int) Math.floor(p.z[t + 1]), o.to, o.to + 1.8)) {
                double[] r = RouteJointScript.wide(b);
                if (p.x[t + 1] > r[0] + 1.0e-4 && p.x[t + 1] < r[1] - 1.0e-4 && p.z[t + 1] > r[2] + 1.0e-4 && p.z[t + 1] < r[3] - 1.0e-4 && b[1] < o.to + 1.8 - 1.0e-4 && b[4] > o.to + 1.0e-4) {
                    out.append(String.format(Locale.ROOT, " | %d%s INSIDE %s of %s at y %.4f", t + 1, kind, java.util.Arrays.toString(b), w.at((int) Math.floor(b[0]), (int) Math.floor(b[1]), (int) Math.floor(b[2])), o.to));
                }
            }
            String[] span = System.getProperty("pkc.joint.path", "1-0").split("-");
            if (t >= Integer.parseInt(span[0]) && t <= Integer.parseInt(span[1])) {
                String cell = System.getProperty("pkc.joint.cell");
                if (cell != null) {
                    String[] c = cell.split(",");
                    out.append(String.format(Locale.ROOT, "%n    cell %s", java.util.Arrays.toString(own.at(t).at(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])).boxes)));
                }
                out.append(String.format(Locale.ROOT, "%n  %d%s from %.5f %.5f %.5f to y %.5f thrust %.4f/%.4f stands %b bumps %b rises %b walls %.4f %.4f box x %.5f %.5f z %.5f %.5f", t, kind, p.x[t], o.from, p.z[t], o.to, push, s.radius, o.stands, o.bumps, o.rises, o.wallX, o.wallZ, p.chain.low[2 * t + 2], p.chain.high[2 * t + 2], p.chain.low[2 * t + 3], p.chain.high[2 * t + 3]));
            }
            if (Boolean.getBoolean("pkc.joint.pushes")) {
                out.append(String.format(Locale.ROOT, " %d%s:%.3f/%d", t, kind, push / s.radius, keys[t]));
            }
            mx = gx;
            mz = gz;
        }
        p.gentle = Boolean.getBoolean("pkc.joint.gentle");
        double settled = p.settle(1.0e-14);
        out.append(String.format(Locale.ROOT, " || from the real path %.1e%s", settled, settled >= RouteJointPool.CLEAN ? p.where(3) : ""));
        double full = p.jumpsFull(1.0e-14);
        out.append(String.format(Locale.ROOT, " full jumps %.1e%s", full, full >= RouteJointPool.CLEAN ? p.where(3) : ""));
        pool.exact(false);
        return out.toString();
    }

    public static String lands(RouteJointRows rows, RouteGoal goal, int[] keys, float[] yaws) {
        rows.pool.thin(false);
        String wide = lands(rows, goal, keys, yaws, "");
        if (wide.startsWith("LANDS") || wide.startsWith("no row")) {
            return wide;
        }
        rows.pool.thin(true);
        return lands(rows, goal, keys, yaws, " thin");
    }

    private static String boxes(RouteJointPlan first, RouteJointLand land) {
        RouteJointPlan p = land.plan();
        if (!land.said.startsWith("tick ")) {
            return "";
        }
        int at = Integer.parseInt(land.said.split(" ")[1]);
        StringBuilder out = new StringBuilder();
        for (int t = Math.max(0, at - 1); t <= Math.min(p.n, at + 1); t++) {
            out.append(String.format(Locale.ROOT, "%n   box %d y %.5f at %.6f %.6f x %.6f %.6f z %.6f %.6f %s", t, t < p.n ? p.steps[t].from : 0.0, p.x[t], p.z[t], p.chain.low[2 * t], p.chain.high[2 * t], p.chain.low[2 * t + 1], p.chain.high[2 * t + 1], t < p.n && p.steps[t].stopX ? "X" : t < p.n && p.steps[t].stopZ ? "Z" : ""));
        }
        for (String c : p.choices()) {
            int t = Integer.parseInt(c.split(" ")[0]);
            if (t >= at - 1 && t <= at + 1) {
                out.append("\n   choice ").append(c);
            }
        }
        return out.toString();
    }

    private static String lands(RouteJointRows rows, RouteGoal goal, int[] keys, float[] yaws, String kind) {
        RouteJointPool pool = rows.pool;
        RouteJointPool.Row row = pool.row(keys, yaws, true);
        if (row == null) {
            return "no row";
        }
        RouteJointPlan plan = pool.whole(row, false);
        if (plan.cost >= RouteJointPool.CLEAN) {
            return String.format(Locale.ROOT, "REFUSED%s %.1e%s", kind, plan.cost, plan.where(4));
        }
        long began = System.nanoTime();
        RouteJointLand land = pool.land(row, plan, goal);
        boolean landed = land != null && (land.landed || land.land(goal));
        String at = land == null || land.broke < 0 || land.broke >= plan.steps.length ? "" : String.format(Locale.ROOT, " at %.4f %.4f %.4f ladder %b wet %b ground %b jump %b stop %b %b", plan.x[land.broke], plan.steps[land.broke].from, plan.z[land.broke], plan.steps[land.broke].ladder, plan.steps[land.broke].wet, plan.steps[land.broke].grounded, plan.steps[land.broke].jump, plan.steps[land.broke].stopX, plan.steps[land.broke].stopZ);
        return (landed ? "LANDS" : "MISSES") + kind + String.format(Locale.ROOT, " in %.2f s broke %d%s %s row %s", (System.nanoTime() - began) / 1.0e9, land == null ? -2 : land.broke, at, land == null ? "" : land.said, row) + (landed || land == null ? "" : boxes(plan, land));
    }

    public static FastWorld[] worlds(RouteJointRows rows) {
        return rows.pool.worlds;
    }

    public static boolean arrives(RouteGoal goal, de.legoshi.parkourcalc.core.fastsim.FastPlayer p) {
        return WaveRoute.reach(goal).reached(p);
    }
}
