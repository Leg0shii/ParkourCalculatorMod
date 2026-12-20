package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

public final class RouteAction {

    public static final float FACE_GOAL = Float.NaN;

    private final Set<InputRow.Key> keys;
    private final float turn;

    public RouteAction(Set<InputRow.Key> keys, float turn) {
        this.keys = keys.isEmpty() ? Collections.<InputRow.Key>emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(keys));
        this.turn = turn;
    }

    public Set<InputRow.Key> keys() {
        return keys;
    }

    public boolean facesGoal() {
        return Float.isNaN(turn);
    }

    public float turn() {
        return turn;
    }

    public static Set<InputRow.Key> combo(InputRow.Key... keys) {
        EnumSet<InputRow.Key> set = EnumSet.noneOf(InputRow.Key.class);
        Collections.addAll(set, keys);
        return set;
    }

    @Override
    public String toString() {
        return keys + " turn " + (facesGoal() ? "goal" : Float.toString(turn));
    }
}
