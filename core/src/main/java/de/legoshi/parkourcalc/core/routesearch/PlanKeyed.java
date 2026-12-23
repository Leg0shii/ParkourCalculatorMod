package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.function.Consumer;

final class PlanKeyed<V> {

    private long[] keys = new long[16];
    private Object[] values = new Object[16];
    private int count;

    private static int slot(long key, int size) {
        return (int) (key * 0x9E3779B97F4A7C15L >>> 32) & size - 1;
    }

    private int find(long key) {
        int size = values.length;
        int i = slot(key, size);
        while (values[i] != null && keys[i] != key) {
            i = i + 1 & size - 1;
        }
        return i;
    }

    @SuppressWarnings("unchecked")
    V get(long key) {
        return (V) values[find(key)];
    }

    void put(long key, V value) {
        int i = find(key);
        boolean fresh = values[i] == null;
        keys[i] = key;
        values[i] = value;
        if (fresh && 2 * ++count > values.length) {
            grow();
        }
    }

    private void grow() {
        long[] oldKeys = keys;
        Object[] old = values;
        keys = new long[2 * old.length];
        values = new Object[2 * old.length];
        for (int i = 0; i < old.length; i++) {
            if (old[i] != null) {
                int to = find(oldKeys[i]);
                keys[to] = oldKeys[i];
                values[to] = old[i];
            }
        }
    }

    @SuppressWarnings("unchecked")
    void each(Consumer<V> to) {
        for (int i = 0; count > 0 && i < values.length; i++) {
            if (values[i] != null) {
                to.accept((V) values[i]);
            }
        }
    }

    void clear() {
        if (count > 0) {
            Arrays.fill(values, null);
            count = 0;
        }
    }
}
