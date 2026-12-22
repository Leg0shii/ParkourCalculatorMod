package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.List;

final class PlanKept {

    static final class Contact {
        final int leave;
        final int tick;
        final FastPlayer landed;

        Contact(int leave, int tick, FastPlayer landed) {
            this.leave = leave;
            this.tick = tick;
            this.landed = landed;
        }
    }

    private final List<Contact> contacts;
    private final int[] surfaces;

    PlanKept(List<Contact> contacts, PlanMap map) {
        this.contacts = contacts;
        surfaces = new int[contacts.size()];
        for (int i = 0; i < surfaces.length; i++) {
            surfaces[i] = map.surfaceUnder(contacts.get(i).landed);
        }
    }

    boolean known() {
        for (int surface : surfaces) {
            if (surface < 0) {
                return false;
            }
        }
        return true;
    }

    boolean over(int depth) {
        return depth >= surfaces.length;
    }

    boolean leaves(int depth, int tick) {
        return over(depth) || contacts.get(depth).leave == tick;
    }

    boolean wants(int depth, int contact, int tick) {
        return over(depth) || surfaces[depth] == contact && contacts.get(depth).tick == tick;
    }

    boolean lands(int depth, PlanTree.Landing landing) {
        return wants(depth, landing.surface, landing.tick) && (over(depth) || landing.leg.leave == contacts.get(depth).leave);
    }
}
