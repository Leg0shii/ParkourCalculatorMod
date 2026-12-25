package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RowsReturn;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class RowsCut {

    private static final double SAME_HEIGHT = 1.0e-9;

    private final Played old;
    private final int size;
    private final FastWorld[] before;
    private final FastWorld[] later;

    RowsCut(List<InputRow> route, List<InputRow> behind, FastPlayer from, FastWorld[] before, FastWorld[] later) {
        this.before = before;
        this.later = later;
        size = route.size();
        List<InputRow> all = new ArrayList<InputRow>(route);
        all.addAll(behind);
        old = RouteRows.play(all, from, worlds(0, size, all.size()));
    }

    boolean cut(Played way, int below, BooleanSupplier over, RouteEngine.Found found) {
        boolean any = false;
        for (int saved = Math.max(1, size - below + 1); saved < size; saved++) {
            int[] keys = null;
            float[] yaws = null;
            double least = Double.POSITIVE_INFINITY;
            for (int at = 0; at < way.keys.length && at + saved <= size && !over.getAsBoolean(); at++) {
                if (!same(way.states[at], old.states[at + saved])) continue;
                RowsReturn.Result back = RowsReturn.back(worlds(at, size - saved, old.keys.length), way.states[at].copy(), Arrays.copyOfRange(old.keys, at + saved, old.keys.length),
                        Arrays.copyOfRange(old.yaws, at + saved, old.yaws.length), Arrays.copyOfRange(old.states, at + saved, old.states.length), 0, null, 1, old.keys.length, over);
                if (back.keys == null) continue;
                int[] allKeys = Arrays.copyOf(way.keys, size - saved);
                float[] allYaws = Arrays.copyOf(way.yaws, size - saved);
                for (int i = at; i < allKeys.length; i++) {
                    boolean bent = i - at < back.ticks;
                    allKeys[i] = old.keys[i + saved];
                    allYaws[i] = bent ? back.yaws[i - at] : old.yaws[i + saved];
                }
                double rough = rough(way.states[0].yaw, allYaws);
                if (rough >= least) continue;
                least = rough;
                keys = allKeys;
                yaws = allYaws;
            }
            if (keys == null || !found.take(keys, yaws)) return any;
            any = true;
        }
        return any;
    }

    private static boolean same(FastPlayer p, FastPlayer q) {
        return p.onGround == q.onGround && p.sprinting == q.sprinting && p.inWater == q.inWater && Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.abs(p.motionY - q.motionY) < SAME_HEIGHT;
    }

    private static double rough(float from, float[] yaws) {
        double sum = 0.0;
        for (int i = 0; i < yaws.length; i++) {
            double turn = Math.IEEEremainder(yaws[i] - (i == 0 ? from : yaws[i - 1]), 360.0);
            sum += turn * turn;
        }
        return sum;
    }

    private FastWorld[] worlds(int from, int end, int count) {
        FastWorld[] out = new FastWorld[count + 1];
        for (int i = 0; i < out.length; i++) {
            int t = from + i;
            out[i] = t < end ? before[Math.min(t, before.length - 1)] : later[Math.min(t - end, later.length - 1)];
        }
        return out;
    }
}
