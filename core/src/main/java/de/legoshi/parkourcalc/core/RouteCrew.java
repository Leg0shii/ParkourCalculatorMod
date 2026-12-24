package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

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

    <T> T make(String lane, Supplier<T> maker) {
        AtomicReference<T> made = new AtomicReference<T>();
        AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
        Thread t = group().thread(lane, PREFIX + "make-" + lane, () -> {
            try {
                made.set(maker.get());
            } catch (Throwable e) {
                failed.set(e);
            }
        });
        t.start();
        boolean interrupted = false;
        while (t.isAlive()) {
            try {
                t.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        Throwable thrown = failed.get();
        if (thrown instanceof RuntimeException) throw (RuntimeException) thrown;
        if (thrown instanceof Error) throw (Error) thrown;
        return made.get();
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

    double searchedSinceGain() {
        return running().ledger().sinceMarkWithout(CALM);
    }

    double sinceGain(String lane) {
        return running().ledger().sinceMark(lane);
    }

    String ledger() {
        return running().ledger().text();
    }
}
