package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class WindowPlan {

    final List<WindowContact> contacts = new ArrayList<WindowContact>();
    final boolean startsOnGround;
    int maxTicks = WindowRollout.MAX_TICKS;
    long over;

    WindowPlan(boolean startsOnGround) {
        this.startsOnGround = startsOnGround;
    }

    int size() {
        return contacts.size();
    }

    WindowContact contact(int i) {
        return contacts.get(i);
    }

    String text() {
        StringBuilder out = new StringBuilder(startsOnGround ? "G" : "a");
        for (WindowContact c : contacts) {
            out.append(c.ceiling != null ? " ^" : " ").append(c.ladder != null ? "L" : "").append(c.ground)
                    .append(c.exit.name().charAt(0));
        }
        return out.toString();
    }
}
