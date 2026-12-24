package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.List;

public final class PlanGuide {

    private final FastPlayer[] states;
    private final int[] keys;
    private final float[] yaws;
    private final List<PlanKept.Contact> order;

    public PlanGuide(FastPlayer[] states, int[] keys, float[] yaws, List<PlanKept.Contact> order) {
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
        this.order = order;
    }

    void lead(PlanCandidate c, int offset, int first) {
        int end = states.length - 1;
        double[] places = new double[c.ticks + 1];
        int from = 0;
        double known = first == 0 ? offset : order.get(first - 1).tick;
        for (int i = 0; from < c.ticks; i++) {
            boolean last = i >= c.path.size();
            int to = last ? c.ticks : c.path.get(i).tick;
            double next = last && c.grab == null || first + i >= order.size() ? end : order.get(first + i).tick;
            if (to <= from || next < known) {
                return;
            }
            for (int t = from; t <= to; t++) {
                places[t] = known + (next - known) * (t - from) / (to - from);
            }
            from = to;
            known = next;
        }
        double[][] trail = new double[c.trail.length][];
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < trail.length; t++) {
            trail[t] = c.trail[t].clone();
            if (t > 0 && t <= c.ticks) {
                int low = Math.min(end, (int) Math.floor(places[t]));
                int high = Math.min(end, low + 1);
                double share = places[t] - low;
                trail[t][0] = states[low].posX + share * (states[high].posX - states[low].posX);
                trail[t][1] = states[low].posZ + share * (states[high].posZ - states[low].posZ);
            }
        }
        for (int t = 0; t < headings.length; t++) {
            int at = Math.min(keys.length - 1, (int) Math.round(places[Math.min(t, c.ticks)]));
            headings[t] = yaws[at] - turn(keys[at]);
        }
        c.guided = trail;
        c.steer = headings;
    }

    private static double turn(int keys) {
        int ahead = ((keys & FastMovement.W) != 0 ? 1 : 0) - ((keys & FastMovement.S) != 0 ? 1 : 0);
        int aside = ((keys & FastMovement.A) != 0 ? 1 : 0) - ((keys & FastMovement.D) != 0 ? 1 : 0);
        return ahead == 0 && aside == 0 ? 0.0 : Angles.deg(Math.atan2(aside, ahead));
    }
}
