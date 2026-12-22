package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

public final class RouteJointProbe {

    private RouteJointProbe() {
    }

    public static void rows(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, List<int[]> keys, List<float[]> yaws, BiConsumer<int[], float[]> save) {
        long began = System.nanoTime();
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        RouteJointRows rows = new RouteJointRows(world, worlds, start, goal, () -> System.nanoTime() > end);
        for (int i = 0; i < keys.size(); i++) {
            rows.add(keys.get(i), yaws.get(i), true);
        }
        while (rows.slice((k, y) -> {
            System.out.println("FOUND " + k.length + " ms " + (System.nanoTime() - began) / 1000000);
            save.accept(k, y);
            rows.add(k, y, true);
        })) {
            continue;
        }
        System.out.println(rows.note());
    }

    public static void pool(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, List<int[]> keys, List<float[]> yaws, BiConsumer<int[], float[]> save) {
        long began = System.nanoTime();
        RouteJointPool pool = new RouteJointPool(world, worlds, start, new double[]{goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z});
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < keys.size(); i++) {
            RouteJointPool.Row row = pool.row(keys.get(i), yaws.get(i), true);
            if (row == null) {
                System.out.println("ROUTE " + keys.get(i).length + " refused");
                continue;
            }
            best = Math.min(best, keys.get(i).length);
            RouteJointPlan own = pool.plan(row, 0);
            double cost = own.settle(RouteJointPool.ENOUGH);
            System.out.println("ROUTE " + keys.get(i).length + " " + row + (cost > 1.0e-10 ? " MISS" + own.where(6) + own.inside(4) : "") + " cost " + cost + " legs " + pool.legs() + " nodes " + pool.nodes());
        }
        long end = began + Long.getLong("pkc.joint.seconds", 40L) * 1000000000L;
        pool.over = () -> System.nanoTime() > end;
        System.out.println("START " + start.posX + " " + start.posZ + " move " + start.motionX + " " + start.motionZ + " ground " + start.onGround + " sprint " + start.sprinting);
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
            long fixes = pool.fixes;
            RouteJointLand land = pool.land(row, plan, goal);
            boolean landed = land.said.equals("end") && land.landed || land.land(goal);
            System.out.println("OPEN " + ticks + " fixes " + (pool.fixes - fixes) + " broke " + land.broke + " landed " + landed + String.format(Locale.ROOT, " miss %.7f", land.miss) + " ms " + (System.nanoTime() - began) / 1000000 + " " + row + (landed ? "" : " " + land.said + plan.where(4)));
            if (!landed) {
                RouteJointChain c = plan.chain;
                RouteJointScript.Step s = plan.steps[0];
                System.out.println("  first r " + s.radius + " carry " + c.carryX[0] + " u " + c.thrustX[0] + " " + c.thrustZ[0] + " at " + c.placeX[1] + " " + c.placeZ[1] + " x " + c.low[2] + ".." + c.high[2] + " z " + c.low[3] + ".." + c.high[3] + " g " + s.grounded + " stroll " + s.stroll + " key " + land.keys[0] + " " + land.yaws[0]);
            }
            if (landed) {
                best = ticks;
                save.accept(land.keys, land.yaws);
            } else {
                pool.close(row);
            }
        }
        System.out.println("END best " + best + " ms " + (System.nanoTime() - began) / 1000000 + " master ms " + thinking / 1000000 + " solves " + pool.solves + " windows " + pool.windows + " cuts " + pool.cutCount);
    }
}
