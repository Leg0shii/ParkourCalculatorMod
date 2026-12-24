package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.IntFunction;

public final class PlanOrders {

    private static final int FIRST_LADDER = -2;

    private PlanOrders() {
    }

    static int ladder(int index) {
        return FIRST_LADDER - index;
    }

    public static int ladderOf(int contact) {
        return FIRST_LADDER - contact;
    }

    static int contact(PlanTree.Landing landing) {
        return landing.leg.grab == null ? landing.surface : ladder(landing.leg.grab.ladder);
    }

    static List<Integer> after(List<Integer> before, Collection<PlanTree.Landing> path) {
        List<Integer> out = new ArrayList<Integer>(before);
        for (PlanTree.Landing landing : path) {
            out.add(contact(landing));
        }
        return out;
    }

    static List<int[]> contacts(PlanMap map, FastWorld world, IntFunction<FastWorld> worlds, FastPlayer start, int[] keys, float[] yaws) {
        return contacts(map, world, worlds, start, map.start, keys, yaws);
    }

    static List<int[]> contacts(PlanMap map, FastWorld world, IntFunction<FastWorld> worlds, FastPlayer start, int under, int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = start.copy();
        List<int[]> out = new ArrayList<int[]>();
        int climbed = !start.onGround && WindowScene.holds(start) ? map.ladderUnder(start) : PlanMap.NONE;
        int last = climbed < 0 ? under : ladder(climbed);
        for (int t = 0; t < keys.length; t++) {
            boolean grounded = p.onGround;
            p.yaw = yaws[t];
            movement.world(worlds.apply(t));
            movement.tick(p, keys[t]);
            int now = p.onGround ? map.surfaceUnder(p) : WindowScene.holds(p) || WindowScene.kicked(p) ? map.ladderUnder(p) : PlanMap.NONE;
            if (now < 0) {
                last = p.onGround ? last : PlanMap.NONE;
                continue;
            }
            int contact = p.onGround ? now : ladder(now);
            boolean turns = contact < 0 && climbed >= 0 && map.kin(contact) == map.kin(ladder(climbed));
            if (contact != last && !turns || p.onGround && !grounded) {
                out.add(new int[]{contact, t + 1});
            }
            last = contact;
            climbed = p.onGround ? PlanMap.NONE : now;
        }
        return out;
    }

    static List<Integer> order(List<int[]> contacts) {
        List<Integer> out = new ArrayList<Integer>();
        for (int[] c : contacts) {
            out.add(c[0]);
        }
        return out;
    }

    static final class Guide {
        final List<Integer> order;
        final int depth;

        Guide(List<Integer> order, int depth) {
            this.order = order;
            this.depth = depth;
        }

        boolean allows(int steps, int contact) {
            int at = depth + steps;
            return at < order.size() && order.get(at) == contact;
        }

        int next(int steps) {
            return depth + steps < order.size() ? order.get(depth + steps) : PlanMap.NONE;
        }

        boolean ends(int steps) {
            return depth + steps == order.size();
        }

        Guide deeper(int steps) {
            return new Guide(order, depth + steps);
        }
    }
}
