package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;


final class RouteCrew {

    private static final String CALM = "calm";
    private static final String PREFIX = "pkc-route-";

    private RunGroup group = new RunGroup("pkc-route-run");

    private synchronized RunGroup group() {
        RunGroup.checkHalted();
        if (group.halted()) group = new RunGroup("pkc-route-run");
        return group;
    }

    synchronized RunGroup running() {
        return group;
    }

    Thread thread(String name, Runnable body) {
        return group().thread(lane(name), name, body);
    }

    Thread thread(String lane, String name, Runnable body) {
        return group().thread(lane, name, body);
    }

    Thread urgent(String name, Runnable body) {
        return group().urgent(lane(name), name, body);
    }

    Thread calm(String name, Runnable body) {
        RunGroup own = group();
        return own.limited() ? own.thread(CALM, name, body) : own.urgent(CALM, name, body);
    }

    private static String lane(String name) {
        return name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
    }

    double coreSeconds() {
        return running().ledger().seconds();
    }

    double sinceGain(String lane) {
        return running().ledger().sinceMark(lane);
    }

    String ledger() {
        return running().ledger().text();
    }
}
