package de.legoshi.parkourcalc.core.concurrent;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RunGroupPauseTest {

    private static Thread counting(RunGroup group, AtomicLong count) {
        Thread t = group.thread("lane", "pkc-test-pause", () -> {
            while (true) {
                RunGroup.check();
                count.incrementAndGet();
            }
        });
        t.start();
        return t;
    }

    private static void goesOn(AtomicLong count) throws InterruptedException {
        long before = count.get();
        for (int i = 0; i < 200 && count.get() == before; i++) Thread.sleep(10L);
        assertTrue(count.get() > before);
    }

    private static void rests(AtomicLong count) throws InterruptedException {
        Thread.sleep(150L);
        long before = count.get();
        Thread.sleep(200L);
        assertEquals(before, count.get());
    }

    @Test
    public void aPausedRunRestsAndGoesOnAndCanBeHalted() throws Exception {
        for (int limit = 0; limit < 2; limit++) {
            RunGroup group = new RunGroup("pkc-test-pause-run");
            group.limit(limit);
            AtomicLong one = new AtomicLong();
            AtomicLong two = new AtomicLong();
            Thread a = counting(group, one);
            Thread b = counting(group, two);
            goesOn(one);
            goesOn(two);
            group.pause(true);
            rests(one);
            rests(two);
            group.pause(false);
            goesOn(one);
            goesOn(two);
            group.pause(true);
            rests(one);
            group.halt();
            a.join(2000L);
            b.join(2000L);
            assertEquals(0, group.alive());
        }
    }
}
