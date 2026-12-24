package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.InputRow.Key;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public final class RouteSearchConfig {

    public int beamWidth = 300;
    public double cellSize = 1.0 / 256.0;
    public double horizontalVelocityCell = 1.0 / 64.0;
    public double verticalVelocityCell = 1.0 / 16.0;
    public double turnCostPerDegree = 1.0e-3;
    public double noveltyShare = 0.0;
    public float[] turns = {0f, 15f, -15f, 45f, -45f, RouteAction.FACE_GOAL};
    public int[] holdTicks = {};
    public int ladderApproachTicks = 24;
    public int[] ladderClimbTicks = {0, 4};
    public int ladderEntryTicks = 8;
    public int[] ladderEntryHolds = {0, 1, 2, 3};
    public float[] holdTurns = {0f, RouteAction.FACE_GOAL};
    public int randomHoldMax = 6;
    public List<InputRow> reference = Collections.emptyList();

    public List<Set<Key>> keyCombos() {
        List<Set<Key>> combos = new ArrayList<Set<Key>>();
        combos.add(RouteAction.combo(Key.W, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo());
        combos.add(RouteAction.combo(Key.JUMP));
        combos.add(RouteAction.combo(Key.S));
        combos.add(RouteAction.combo(Key.S, Key.JUMP));
        combos.add(RouteAction.combo(Key.A));
        combos.add(RouteAction.combo(Key.D));
        combos.add(RouteAction.combo(Key.SNEAK));
        combos.add(RouteAction.combo(Key.W, Key.SNEAK));
        combos.add(RouteAction.combo(Key.S, Key.SNEAK));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK));
        return combos;
    }

    public List<RouteAction> holdActions() {
        List<RouteAction> out = new ArrayList<RouteAction>();
        if (holdTicks.length == 0) return out;
        List<Set<Key>> combos = new ArrayList<Set<Key>>();
        combos.add(RouteAction.combo(Key.W, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.JUMP));
        for (Set<Key> combo : combos) {
            for (float turn : holdTurns) {
                out.add(new RouteAction(combo, turn));
            }
        }
        return Collections.unmodifiableList(out);
    }

    public List<RouteAction> actions() {
        List<RouteAction> out = new ArrayList<RouteAction>();
        List<Set<Key>> combos = keyCombos();
        for (Set<Key> combo : combos) {
            for (float turn : turns) {
                out.add(new RouteAction(combo, turn));
            }
        }
        return Collections.unmodifiableList(out);
    }
}
