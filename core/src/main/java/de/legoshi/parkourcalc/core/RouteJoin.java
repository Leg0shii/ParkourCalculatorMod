package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class RouteJoin {

    static final boolean SHOWN = Boolean.getBoolean("pkc.route.joinButton");
    private static final int NONE = -1;
    private static final int MOST_TICKS = 110;

    private final Set<Integer> newest = new HashSet<Integer>();
    private int newestFirst = NONE;
    private int newestLast = NONE;
    private int beforeFirst = NONE;

    void found(List<InputRow> rows, int at, int ticks) {
        if (at < 0 || ticks < 1 || at + ticks > rows.size()) {
            clear();
            return;
        }
        beforeFirst = at > 0 && newest.contains(rows.get(at - 1).getId()) ? newestFirst : NONE;
        newest.clear();
        for (int i = at; i < at + ticks; i++) {
            newest.add(rows.get(i).getId());
        }
        newestFirst = rows.get(at).getId();
        newestLast = rows.get(at + ticks - 1).getId();
    }

    int[] both(List<InputRow> rows) {
        if (beforeFirst == NONE) return null;
        int first = indexOf(rows, beforeFirst);
        int last = indexOf(rows, newestLast);
        return first < 0 || last <= first || last - first + 1 > MOST_TICKS ? null : new int[]{first, last};
    }

    void clear() {
        newest.clear();
        newestFirst = NONE;
        newestLast = NONE;
        beforeFirst = NONE;
    }

    private static int indexOf(List<InputRow> rows, int id) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).getId() == id) return i;
        }
        return NONE;
    }
}
