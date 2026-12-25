package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.sim.BlockOverrides;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public class InputData {

    private final TrackedList rows = new TrackedList();
    private final BlockOverrides blockOverrides = new BlockOverrides();
    private long dataModCount;
    private long cachedHashMod = -1L;
    private long cachedRowHash;
    private long cachedEffectsMod = -1L;
    private int cachedLastEffectRow = -1;

    public BlockOverrides getBlockOverrides() {
        return blockOverrides;
    }

    private final class TrackedList extends ArrayList<InputRow> {
        @Override
        public boolean add(InputRow row) {
            if (row != null) row.attachOwner(InputData.this);
            dataModCount++;
            return super.add(row);
        }

        @Override
        public void add(int index, InputRow row) {
            if (row != null) row.attachOwner(InputData.this);
            dataModCount++;
            super.add(index, row);
        }

        @Override
        public boolean addAll(Collection<? extends InputRow> c) {
            for (InputRow r : c) {
                if (r != null) r.attachOwner(InputData.this);
            }
            dataModCount++;
            return super.addAll(c);
        }

        @Override
        public boolean addAll(int index, Collection<? extends InputRow> c) {
            for (InputRow r : c) {
                if (r != null) r.attachOwner(InputData.this);
            }
            dataModCount++;
            return super.addAll(index, c);
        }

        @Override
        public InputRow set(int index, InputRow row) {
            InputRow prev = super.set(index, row);
            if (prev != null && prev != row) prev.detachOwner(InputData.this);
            if (row != null) row.attachOwner(InputData.this);
            dataModCount++;
            return prev;
        }

        @Override
        public InputRow remove(int index) {
            InputRow prev = super.remove(index);
            if (prev != null) prev.detachOwner(InputData.this);
            dataModCount++;
            return prev;
        }

        @Override
        public boolean remove(Object o) {
            boolean removed = super.remove(o);
            if (removed) {
                if (o instanceof InputRow) ((InputRow) o).detachOwner(InputData.this);
                dataModCount++;
            }
            return removed;
        }

        @Override
        protected void removeRange(int fromIndex, int toIndex) {
            for (int i = fromIndex; i < toIndex; i++) {
                InputRow r = get(i);
                if (r != null) r.detachOwner(InputData.this);
            }
            dataModCount++;
            super.removeRange(fromIndex, toIndex);
        }

        @Override
        public void clear() {
            for (int i = 0; i < size(); i++) {
                InputRow r = get(i);
                if (r != null) r.detachOwner(InputData.this);
            }
            dataModCount++;
            super.clear();
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            Objects.requireNonNull(c);
            int n = size();
            if (n == 0) return false;
            boolean[] drop = new boolean[n];
            int count = 0;
            for (int i = 0; i < n; i++) {
                if (c.contains(super.get(i))) {
                    drop[i] = true;
                    count++;
                }
            }
            if (count == 0) return false;
            compactExcluding(drop);
            return true;
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            Objects.requireNonNull(c);
            int n = size();
            if (n == 0) return false;
            boolean[] drop = new boolean[n];
            int count = 0;
            for (int i = 0; i < n; i++) {
                if (!c.contains(super.get(i))) {
                    drop[i] = true;
                    count++;
                }
            }
            if (count == 0) return false;
            compactExcluding(drop);
            return true;
        }

        @Override
        public boolean removeIf(Predicate<? super InputRow> filter) {
            Objects.requireNonNull(filter);
            int n = size();
            if (n == 0) return false;
            boolean[] drop = new boolean[n];
            int count = 0;
            for (int i = 0; i < n; i++) {
                if (filter.test(super.get(i))) {
                    drop[i] = true;
                    count++;
                }
            }
            if (count == 0) return false;
            compactExcluding(drop);
            return true;
        }

        @Override
        public void replaceAll(UnaryOperator<InputRow> operator) {
            Objects.requireNonNull(operator);
            int n = size();
            for (int i = 0; i < n; i++) {
                InputRow prev = super.get(i);
                InputRow next = operator.apply(prev);
                if (next != prev) {
                    if (prev != null) prev.detachOwner(InputData.this);
                    if (next != null) next.attachOwner(InputData.this);
                    super.set(i, next);
                }
            }
            dataModCount++;
        }

        @Override
        public void sort(Comparator<? super InputRow> c) {
            super.sort(c);
            dataModCount++;
        }

        void compactExcluding(boolean[] drop) {
            int n = size();
            int write = 0;
            for (int read = 0; read < n; read++) {
                InputRow r = super.get(read);
                if (drop[read]) {
                    if (r != null) r.detachOwner(InputData.this);
                } else {
                    if (write != read) super.set(write, r);
                    write++;
                }
            }
            if (write < n) {
                super.removeRange(write, n);
            }
            dataModCount++;
        }
    }

    void onRowMutated() {
        dataModCount++;
    }

    public long getModCount() {
        return dataModCount;
    }

    public long rowSignatureHash() {
        if (cachedHashMod == dataModCount) {
            return cachedRowHash;
        }
        long h = 1125899906842597L;
        int n = rows.size();
        for (int i = 0; i < n; i++) {
            InputRow row = rows.get(i);
            h = h * 31 + row.getId();
            h = h * 31 + row.getModCount();
        }
        cachedRowHash = h;
        cachedHashMod = dataModCount;
        return h;
    }

    public boolean anyRowHasEffects(int from) {
        if (cachedEffectsMod != dataModCount) {
            int last = -1;
            for (int i = rows.size() - 1; i >= 0; i--) {
                if (rows.get(i).hasEffects()) {
                    last = i;
                    break;
                }
            }
            cachedLastEffectRow = last;
            cachedEffectsMod = dataModCount;
        }
        return cachedLastEffectRow >= Math.max(0, from);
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

    public void duplicateRows(Set<Integer> indices) {
        if (indices == null || indices.isEmpty() || rows.isEmpty()) return;
        int size = rows.size();
        boolean[] dup = new boolean[size];
        int count = 0;
        for (int idx : indices) {
            if (idx >= 0 && idx < size && !dup[idx]) {
                dup[idx] = true;
                count++;
            }
        }
        if (count == 0) return;
        List<InputRow> expanded = new ArrayList<>(size + count);
        for (int i = 0; i < size; i++) {
            InputRow row = rows.get(i);
            expanded.add(row);
            if (dup[i]) {
                expanded.add(row.copy());
            }
        }
        rows.clear();
        rows.addAll(expanded);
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
        rows.compactExcluding(drop);
    }
}