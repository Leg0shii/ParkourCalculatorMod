package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class WindowPlan {

    final List<WindowContact> contacts = new ArrayList<WindowContact>();
    final boolean startsOnGround;
    int maxTicks = WindowRollout.MAX_TICKS;
    String gap = "";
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

    boolean covered() {
        return gap.isEmpty() && !contacts.isEmpty();
    }

    boolean hasLadder() {
        for (WindowContact c : contacts) {
            if (c.ladder != null) {
                return true;
            }
        }
        return false;
    }

    WindowPlan shifted(int[] groundTicks) {
        WindowPlan out = new WindowPlan(startsOnGround);
        out.maxTicks = maxTicks;
        for (int i = 0; i < contacts.size(); i++) {
            WindowContact c = contacts.get(i).copy();
            c.ground += groundTicks[i];
            out.contacts.add(c);
        }
        return out;
    }

    WindowPlan enteringFreely() {
        WindowPlan out = shifted(new int[contacts.size()]);
        for (WindowContact c : out.contacts) {
            c.ladder = c.ladder == null ? null : c.ladder.freeEntry;
        }
        return out;
    }

    WindowPlan sneakingOnLadders() {
        WindowPlan out = shifted(new int[contacts.size()]);
        boolean changed = false;
        for (WindowContact c : out.contacts) {
            if (c.ladder == null) {
                continue;
            }
            for (boolean sneak : c.ladder.sneaks) {
                changed |= !sneak;
            }
            c.ladder = c.ladder.sneaking(new boolean[]{true});
        }
        return changed ? out : null;
    }

    WindowPlan without(int index, WindowContact.Ceiling ceiling) {
        WindowPlan out = new WindowPlan(startsOnGround);
        out.maxTicks = maxTicks;
        for (int i = 0; i < contacts.size(); i++) {
            if (i == index) {
                continue;
            }
            WindowContact c = contacts.get(i).copy();
            if (i == index + 1) {
                c.ceiling = ceiling;
            }
            if (i == index - 1) {
                c.exit = WindowContact.Exit.JUMP;
            }
            out.contacts.add(c);
        }
        return out;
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
