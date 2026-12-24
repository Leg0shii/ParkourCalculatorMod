package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;

final class RouteHopTicks {

    private static final class Table {
        final AtomicLongArray keys;
        final AtomicIntegerArray values;

        Table(int size) {
            keys = new AtomicLongArray(size);
            values = new AtomicIntegerArray(size);
        }

        int find(long key) {
            int last = keys.length() - 1;
            int i = (int) (key * 0x9E3779B97F4A7C15L >>> 32) & last;
            for (long here = keys.get(i); here != 0L && here != key; here = keys.get(i)) {
                i = i + 1 & last;
            }
            return i;
        }

        void put(int at, long key, int value) {
            values.set(at, value);
            keys.set(at, key);
        }
    }

    private static final int FIRST = 64;

    private volatile Table table = new Table(FIRST);
    private int count;

    int get(long key, int otherwise) {
        Table t = table;
        int at = t.find(key);
        return t.keys.get(at) == key ? t.values.get(at) : otherwise;
    }

    synchronized void least(long key, int ticks) {
        put(key, Math.min(get(key, ticks), ticks));
    }

    synchronized void more(long key) {
        put(key, get(key, 0) + 1);
    }

    private void put(long key, int value) {
        int at = table.find(key);
        boolean fresh = table.keys.get(at) == 0L;
        table.put(at, key, value);
        if (fresh && 2 * ++count > table.keys.length()) {
            grow();
        }
    }

    private void grow() {
        Table old = table;
        Table next = new Table(2 * old.keys.length());
        for (int i = 0; i < old.keys.length(); i++) {
            long key = old.keys.get(i);
            if (key != 0L) {
                next.put(next.find(key), key, old.values.get(i));
            }
        }
        table = next;
    }

    synchronized void clear() {
        table = new Table(FIRST);
        count = 0;
    }
}
