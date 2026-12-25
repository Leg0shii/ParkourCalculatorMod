package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.sim.TickState;

public interface RouteGame {

    enum Key { MARK, START, END, SEARCH, UI }

    int ALL_ROWS = Integer.MAX_VALUE;

    TickState stateAt(int row);

    Float pitchAt(int row);

    String keyName(Key key);

    default void simulateTo(int row) {
    }

    default void changed() {
    }

    default void settingsChanged() {
    }

    default String blocker() {
        return null;
    }

    default void storeUndo() {
    }

    default void wakeHelper() {
    }

    default void say(String slot, String text, int color) {
    }
}
