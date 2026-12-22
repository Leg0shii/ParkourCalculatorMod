package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class ExactCrewTest {

    private static final int SHARDS = 7;

    private static final class Part {
        final List<StringBuilder> shard = new ArrayList<StringBuilder>();
        long sum;

        Part() {
            for (int s = 0; s < SHARDS; s++) shard.add(new StringBuilder());
        }

        String text() {
            return shard + " " + sum;
        }
    }

    private static final ExactCrew.Join<Part> JOIN = new ExactCrew.Join<Part>() {
        @Override
        public void shard(Part into, Part from, int shard) {
            into.shard.get(shard).append('(').append(from.shard.get(shard)).append(')');
        }

        @Override
        public void rest(Part into, Part from) {
            into.sum = into.sum * 31 + from.sum;
        }
    };

    private static void expand(int index, Part into) {
        long spin = index * 2654435761L >>> 7 & 2047;
        double waste = 0.0;
        for (int i = 0; i < spin; i++) waste += Math.sqrt(i);
        for (int k = 0; k < 3; k++) into.shard.get((index * 5 + k * k) % SHARDS).append(index).append(waste < 0.0 ? "!" : ",");
        into.sum += index;
    }

    private static String run(int threads, int items, int chunk, BooleanSupplier stop) {
        try (ExactCrew crew = new ExactCrew(threads)) {
            Part part = crew.run(items, chunk, SHARDS, Part::new, (worker, index, into) -> expand(index, into), JOIN, stop);
            return part == null ? null : part.text();
        }
    }

    @Test
    public void everyThreadCountGivesTheSameOrder() {
        for (int items : new int[] {0, 1, 5, 64, 999}) {
            for (int chunk : new int[] {1, 8}) {
                String alone = run(1, items, chunk, () -> false);
                for (int threads : new int[] {2, 3, 8}) {
                    for (int again = 0; again < 20; again++) assertEquals(alone, run(threads, items, chunk, () -> false));
                }
            }
        }
    }

    @Test
    public void aStoppedRoundHasNoResult() {
        AtomicInteger asked = new AtomicInteger();
        assertNull(run(4, 500, 4, () -> asked.incrementAndGet() > 300));
    }

    @Test
    public void aFaultInOneItemIsNeverSwallowed() {
        for (int threads : new int[] {1, 4}) {
            try (ExactCrew crew = new ExactCrew(threads)) {
                crew.run(200, 4, SHARDS, Part::new, (worker, index, into) -> {
                    if (index == 150) throw new IllegalArgumentException("item");
                    expand(index, into);
                }, JOIN, () -> false);
                fail();
            } catch (IllegalStateException expected) {
                assertEquals("item", expected.getCause().getMessage());
            }
        }
    }
}
