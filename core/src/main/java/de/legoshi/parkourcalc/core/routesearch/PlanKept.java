package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.List;

class PlanKept {

    static final class Contact {
        final int leave;
        final int tick;
        final FastPlayer landed;

        Contact(int leave, int tick, FastPlayer landed) {
            this.leave = leave;
            this.tick = tick;
            this.landed = landed;
        }

        boolean grabs() {
            return !landed.onGround;
        }
    }

    private static final int CATCH_SLACK = Integer.getInteger("pkc.route.keptCatchSlack", 1);

    private final List<Contact> contacts;
    private final int[] surfaces;
    private final Contact caught;
    private final PlanMap map;
    private final int ladder;

    PlanKept(List<Contact> contacts, Contact caught, PlanMap map) {
        this.contacts = contacts;
        this.caught = caught;
        this.map = map;
        ladder = caught == null ? PlanMap.NONE : map.ladderUnder(caught.landed);
        surfaces = new int[contacts.size()];
        for (int i = 0; i < surfaces.length; i++) {
            surfaces[i] = map.surfaceUnder(contacts.get(i).landed);
        }
    }

    PlanKept from(int offset) {
        return offset == 0 ? this : null;
    }

    boolean ends(List<PlanTree.Landing> path) {
        return over(path.size()) && caught == null;
    }

    boolean catches(List<PlanTree.Landing> path, PlanReach.Climb climb) {
        int depth = path.size();
        return over(depth) && (caught == null || ladder >= 0 && depth == surfaces.length && Math.abs(climb.touch - caught.tick) <= CATCH_SLACK && map.ladders[ladder].sameColumn(map.ladders[climb.ladder]));
    }

    boolean leaves(List<PlanTree.Landing> path, int tick) {
        return over(path.size()) || contacts.get(path.size()).leave == tick;
    }

    boolean wants(List<PlanTree.Landing> path, int contact, int tick) {
        int depth = path.size();
        return over(depth) ? caught == null || contact < 0 : surfaces[depth] == contact && contacts.get(depth).tick == tick;
    }

    boolean lands(List<PlanTree.Landing> path, PlanTree.Landing landing) {
        return wants(path, landing.surface, landing.tick) && (over(path.size()) || landing.leg.leave == contacts.get(path.size()).leave);
    }

    private boolean over(int depth) {
        return depth >= surfaces.length;
    }
}
