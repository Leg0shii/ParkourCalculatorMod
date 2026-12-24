package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;

public class RouteHopTicksTest {

    @Test
    public void manyHopsAnswerLikeAMap() {
        RouteHopTicks table = new RouteHopTicks();
        Map<Long, Integer> known = new HashMap<Long, Integer>();
        Random random = new Random(3L);
        for (int i = 0; i < 20000; i++) {
            long key = 1L + random.nextInt(4000) * 0x40000000001L;
            int ticks = random.nextInt(200);
            if (random.nextBoolean()) {
                table.least(key, ticks);
                known.merge(key, ticks, Math::min);
            } else {
                table.more(key);
                known.merge(key, 1, Integer::sum);
            }
        }
        for (int i = 0; i < 5000; i++) {
            long key = 1L + i * 0x40000000001L;
            assertEquals((int) known.getOrDefault(key, -7), table.get(key, -7));
        }
        table.clear();
        assertEquals(-7, table.get(1L, -7));
    }

    @Test
    public void readersSeeWholeEntriesWhileTheTableGrows() throws InterruptedException {
        RouteHopTicks table = new RouteHopTicks();
        int[] wrong = new int[1];
        Thread reader = new Thread(() -> {
            for (int round = 0; round < 200; round++) {
                for (int key = 1; key <= 3000; key++) {
                    int ticks = table.get(key, key + 5);
                    wrong[0] += ticks == key + 5 ? 0 : 1;
                }
            }
        });
        reader.start();
        for (int key = 1; key <= 3000; key++) {
            table.least(key, key + 5);
        }
        reader.join();
        assertEquals(0, wrong[0]);
    }
}
