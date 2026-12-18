package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.sim.BlockOverrides;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InputData {

    private final List<InputRow> rows = new ArrayList<>();
    private final BlockOverrides blockOverrides = new BlockOverrides();

    public BlockOverrides getBlockOverrides() {
        return blockOverrides;
    }

    public void clear() {
        rows.clear();
    }

    public List<InputRow> getRows() {
        return rows;
    }

    public int size() {
        return rows.size();
    }

    public InputRow get(int index) {
        return rows.get(index);
    }

    /** Move a row to the drop-line gap {@code to}; returns whether anything actually moved (so
     *  callers can shift row-anchored data, e.g. the angle solver's per-tick state). */
    public boolean moveRow(int from, int to) {
        if (from < 0 || from >= rows.size() || to < 0 || to > rows.size()) {
            return false;
        }
        if (from == to || from == to - 1) {
            return false;
        }

        InputRow moved = rows.remove(from);
        int insertAt = from < to ? to - 1 : to;
        rows.add(insertAt, moved);
        return true;
    }

    public void addRowAt(int index) {
        int clampedIndex = Math.max(0, Math.min(index, rows.size()));
        rows.add(clampedIndex, new InputRow());
    }

    public void insertRow(int index, InputRow row) {
        int clampedIndex = Math.max(0, Math.min(index, rows.size()));
        rows.add(clampedIndex, row);
    }

    public void insertRows(int index, List<InputRow> batch) {
        if (batch == null || batch.isEmpty()) return;
        int clampedIndex = Math.max(0, Math.min(index, rows.size()));
        rows.addAll(clampedIndex, batch);
    }

    public void addRows(int index, int count) {
        if (count <= 0) return;
        int clampedIndex = Math.max(0, Math.min(index, rows.size()));
        List<InputRow> batch = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            batch.add(new InputRow());
        }
        rows.addAll(clampedIndex, batch);
    }

    public void removeRowAt(int index) {
        if (index >= 0 && index < rows.size()) {
            rows.remove(index);
        }
    }

    public void removeRows(List<Integer> indices) {
        if (indices == null || indices.isEmpty() || rows.isEmpty()) return;
        int size = rows.size();
        boolean[] drop = new boolean[size];
        int removed = 0;
        for (int i = 0; i < indices.size(); i++) {
            int idx = indices.get(i);
            if (idx >= 0 && idx < size && !drop[idx]) {
                drop[idx] = true;
                removed++;
            }
        }
        if (removed == 0) return;
        if (removed == size) {
            rows.clear();
            return;
        }
        int write = 0;
        for (int read = 0; read < size; read++) {
            if (!drop[read]) {
                if (write != read) rows.set(write, rows.get(read));
                write++;
            }
        }
        rows.subList(write, size).clear();
    }
}