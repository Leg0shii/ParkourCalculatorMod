package de.legoshi.parkourcalc.core.concurrent;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RunGroupTest {

    @Test
    public void haltingEndsTheThreadsOfThisRunOnly() throws Exception {
        CountDownLatch began = new CountDownLatch(3);
        RunGroup group = new RunGroup("pkc-test-run");
        RunGroup other = new RunGroup("pkc-test-other-run");
        Thread[] inner = new Thread[1];
        Thread outer = group.thread("pkc-test-outer", () -> {
            inner[0] = new Thread(() -> spins(began));
            inner[0].setDaemon(true);
            inner[0].start();
            spins(began);
        });
        Thread stays = other.thread("pkc-test-stays", () -> spins(began));
        outer.start();
        stays.start();
        began.await();
        group.halt();
        outer.join(2000L);
        inner[0].join(2000L);
        assertTrue(group.halted());
        assertFalse(outer.isAlive());
        assertFalse(inner[0].isAlive());
        assertTrue(stays.isAlive());
        other.halt();
        stays.join(2000L);
        assertFalse(stays.isAlive());
    }

    private static void spins(CountDownLatch began) {
        began.countDown();
        while (true) {
            RunGroup.check();
        }
    }
}
