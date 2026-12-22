package de.legoshi.parkourcalc.core.routesearch;

import java.util.Collections;
import java.util.List;

final class PlanShifted extends PlanKept {

    private static final int LEAVE_SLACK = Integer.getInteger("pkc.route.swapShiftLeave", 1);
    private static final int CATCH_SLACK = Integer.getInteger("pkc.route.swapShiftCatch", 1);

    private final List<Contact> order;
    private final int[] places;
    private final PlanMap map;
    private final int first;
    private final int offset;
    private final int wide;
    private final boolean open;

    PlanShifted(List<Contact> order, int wide, boolean open, PlanMap map) {
        super(Collections.<Contact>emptyList(), null, map);
        this.order = order;
        this.map = map;
        this.wide = wide;
        this.open = open;
        first = 0;
        offset = 0;
        places = new int[order.size()];
        for (int i = 0; i < places.length; i++) {
            Contact contact = order.get(i);
            places[i] = !open && i == places.length - 1 ? -1 : contact.grabs() ? map.ladderUnder(contact.landed) : map.surfaceUnder(contact.landed);
        }
    }

    private PlanShifted(PlanShifted all, int first, int offset) {
        super(Collections.<Contact>emptyList(), null, all.map);
        order = all.order;
        places = all.places;
        map = all.map;
        wide = all.wide;
        open = all.open;
        this.first = first;
        this.offset = offset;
    }

    int first() {
        return first;
    }

    @Override
    PlanKept from(int offset) {
        if (offset == 0) {
            return this;
        }
        int nearest = -1;
        for (int i = 0; i < places.length; i++) {
            if (order.get(i).grabs() && (nearest < 0 || Math.abs(order.get(i).tick - offset) < Math.abs(order.get(nearest).tick - offset))) {
                nearest = i;
            }
        }
        return nearest < 0 ? null : new PlanShifted(this, nearest + 1, offset);
    }

    @Override
    boolean ends(List<PlanTree.Landing> path) {
        return over(path);
    }

    @Override
    boolean catches(List<PlanTree.Landing> path, PlanReach.Climb climb) {
        return !over(path) && next(path).grabs() && (place(path) < 0 || map.ladders[place(path)].sameColumn(map.ladders[climb.ladder])) && shifts(path, climb.touch, CATCH_SLACK);
    }

    @Override
    boolean leaves(List<PlanTree.Landing> path, int tick) {
        if (over(path)) {
            return open;
        }
        int late = offset + tick - next(path).leave;
        return late >= -1 - wide - LEAVE_SLACK && late <= before(path) + wide + LEAVE_SLACK;
    }

    @Override
    boolean wants(List<PlanTree.Landing> path, int contact, int tick) {
        return over(path) ? open : next(path).grabs() ? contact < 0 : contact >= 0 && (place(path) < 0 || contact == place(path)) && shifts(path, tick, 0);
    }

    @Override
    boolean lands(List<PlanTree.Landing> path, PlanTree.Landing landing) {
        return wants(path, landing.surface, landing.tick);
    }

    private boolean shifts(List<PlanTree.Landing> path, int tick, int slack) {
        int late = offset + tick - next(path).tick;
        return late >= -1 - wide - slack && late <= before(path) + wide + slack;
    }

    private int before(List<PlanTree.Landing> path) {
        int at = at(path);
        if (at == 0 || wide > 0) {
            return 0;
        }
        int tick = path.isEmpty() ? offset : offset + path.get(path.size() - 1).tick;
        return Math.max(-1, Math.min(0, tick - order.get(at - 1).tick));
    }

    private boolean over(List<PlanTree.Landing> path) {
        return at(path) >= places.length;
    }

    private Contact next(List<PlanTree.Landing> path) {
        return order.get(at(path));
    }

    private int place(List<PlanTree.Landing> path) {
        return places[at(path)];
    }

    private int at(List<PlanTree.Landing> path) {
        return first + path.size();
    }
}
