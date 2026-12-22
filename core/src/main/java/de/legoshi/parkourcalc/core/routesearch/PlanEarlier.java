package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PlanEarlier {

    private static final double UP = 0.1176;
    private static final double DOWN = 0.15;
    private static final int SETTLE = 3;
    private static final double SAME = 0.02;

    private static final class Column {
        private volatile double[] touches = new double[0];

        boolean holds(int tick, double height, int settle) {
            double[] known = touches;
            for (int i = 0; i < known.length; i += 2) {
                double spare = tick - known[i] - settle;
                double rise = height - known[i + 1];
                if (spare >= 0.0 && rise <= UP * spare + SAME && rise >= -DOWN * spare - SAME) {
                    return true;
                }
            }
            return false;
        }
    }

    final class Late {
        private final PlanMap map;
        private final int offset;
        private final Column[] columns;
        volatile boolean hid;

        Late(PlanMap map, int offset) {
            this.map = map;
            this.offset = offset;
            this.columns = new Column[map.ladders.length];
            for (int i = 0; i < columns.length; i++) {
                boolean held = map.held != null && map.held.ladder == i;
                columns[i] = held || map.ladders[i].wet() ? null : column(map.ladders[i]);
            }
        }

        boolean test(PlanReach.Climb climb) {
            Column column = columns[climb.ladder];
            if (column == null || column.touches.length == 0 || !column.holds(offset + climb.touch, PlanReach.height(climb.height, map.lowest), SETTLE)) {
                return false;
            }
            hid = true;
            return true;
        }
    }

    private final Map<List<Integer>, Column> columns = new HashMap<List<Integer>, Column>();

    private synchronized Column column(PlanLadder ladder) {
        return columns.computeIfAbsent(Arrays.asList(ladder.x, ladder.z), k -> new Column());
    }

    synchronized void add(PlanLadder ladder, int tick, double height) {
        Column column = column(ladder);
        if (!column.holds(tick, height, 0)) {
            double[] known = Arrays.copyOf(column.touches, column.touches.length + 2);
            known[known.length - 2] = tick;
            known[known.length - 1] = height;
            column.touches = known;
        }
    }

    boolean leads(PlanLadder ladder, int tick, double height) {
        return !column(ladder).holds(tick, height, 0);
    }

    boolean holds(PlanLadder ladder, int tick, double height) {
        return column(ladder).holds(tick, height, SETTLE);
    }
}
