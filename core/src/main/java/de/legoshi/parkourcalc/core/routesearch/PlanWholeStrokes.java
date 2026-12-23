package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

final class PlanWholeStrokes {

    static final boolean ON = !"false".equals(System.getProperty("pkc.whole.strokes"));
    private static final int MOST_FLIPS = 3;
    private static final int MOST_PLAYS = 4000;
    private static final int MOST_LANDINGS = 24;

    private final List<boolean[]> keys = new ArrayList<boolean[]>();
    private final List<Integer> ticks = new ArrayList<Integer>();
    private final List<int[]> fitting = new ArrayList<int[]>();
    private int plays;

    PlanWholeStrokes(List<boolean[]> patterns) {
        for (boolean[] pattern : patterns) {
            for (int i = 0; i < pattern.length; i++) {
                keys.add(pattern);
                ticks.add(i);
            }
        }
    }

    static PlanWholeStrokes inWater(List<PlanCandidate> pieces) {
        List<boolean[]> patterns = new ArrayList<boolean[]>();
        for (PlanCandidate piece : pieces) {
            for (int i = 0; i < piece.plan.size(); i++) {
                WindowContact c = piece.plan.contact(i);
                if (c.climbedTo && pressed(c.jumps)) {
                    patterns.add(c.jumps);
                } else if (c.ladder != null && c.ladder.wet() && c.ladder.key == FastMovement.JUMP) {
                    patterns.add(c.ladder.sneaks);
                }
            }
        }
        return new PlanWholeStrokes(patterns);
    }

    private static boolean pressed(boolean[] pattern) {
        for (boolean press : pattern) {
            if (press) {
                return true;
            }
        }
        return false;
    }

    boolean none() {
        return keys.isEmpty();
    }

    boolean lands(BooleanSupplier playsOn, BooleanSupplier lands, BooleanSupplier stopped) {
        for (int flips = 1; flips <= MOST_FLIPS; flips++) {
            look(new int[flips], 0, 0, playsOn, stopped);
        }
        boolean landed = false;
        for (int i = 0; i < fitting.size() && !landed && !stopped.getAsBoolean(); i++) {
            flip(fitting.get(i));
            try {
                landed = lands.getAsBoolean();
            } finally {
                flip(fitting.get(i));
            }
        }
        return landed;
    }

    private void look(int[] chosen, int count, int from, BooleanSupplier playsOn, BooleanSupplier stopped) {
        if (count == chosen.length) {
            flip(chosen);
            try {
                plays++;
                if (playsOn.getAsBoolean()) {
                    fitting.add(chosen.clone());
                }
            } finally {
                flip(chosen);
            }
            return;
        }
        for (int i = from; i < keys.size() && plays < MOST_PLAYS && fitting.size() < MOST_LANDINGS && !stopped.getAsBoolean(); i++) {
            chosen[count] = i;
            look(chosen, count + 1, i + 1, playsOn, stopped);
        }
    }

    private void flip(int[] chosen) {
        for (int i : chosen) {
            boolean[] pattern = keys.get(i);
            pattern[ticks.get(i)] = !pattern[ticks.get(i)];
        }
    }
}
