package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;

import java.util.*;

/**
 * Manages selection over the path/box index space: index 0 is the start state, index k (k>=1)
 * is Tick k (input row k-1). Input-row consumers use {@link #getSelectedRows()} and friends,
 * which drop the start and shift back into input-row indices.
 * Reads modifier state from MinecraftAccess (direct GLFW/LWJGL2 poll); ImGui's
 * io.KeyCtrl/KeyShift derivation has proven unreliable here.
 */
public class SelectionManager {

    private final NavigableSet<Integer> selectedRows = new TreeSet<>();
    private final Set<Integer> unmodifiableSelected = Collections.unmodifiableSet(selectedRows);
    private final MinecraftAccess mc;
    private int lastClickedRow = -1;
    private boolean scrollIntoViewRequested = false;
    private long revision;
    private Set<Integer> cachedRowsView;
    private Set<Integer> cachedBoxesView;

    public SelectionManager(MinecraftAccess mc) {
        this.mc = mc;
    }

    public long revision() {
        return revision;
    }

    private void markDirty() {
        revision++;
        cachedRowsView = null;
        cachedBoxesView = null;
    }

    public Set<Integer> getSelected() {
        return unmodifiableSelected;
    }

    public boolean isSelected(int rowIndex) {
        return selectedRows.contains(rowIndex);
    }

    public boolean isEmpty() {
        return selectedRows.isEmpty();
    }

    public int size() {
        return selectedRows.size();
    }

    public void clear() {
        if (!selectedRows.isEmpty()) {
            selectedRows.clear();
            markDirty();
        }
        lastClickedRow = -1;
    }

    public Set<Integer> getSelectedRows() {
        if (cachedRowsView == null) {
            if (selectedRows.isEmpty()) {
                cachedRowsView = Collections.emptySet();
            } else {
                Set<Integer> rows = new TreeSet<>();
                for (int p : selectedRows) {
                    if (p >= 1) rows.add(p - 1);
                }
                cachedRowsView = Collections.unmodifiableSet(rows);
            }
        }
        return cachedRowsView;
    }

    public List<Integer> getSelectedRowsDescending() {
        List<Integer> list = new ArrayList<>(getSelectedRows());
        list.sort(Collections.reverseOrder());
        return list;
    }

    public int singleSelectedRow() {
        if (selectedRows.size() != 1) return -1;
        int p = selectedRows.iterator().next();
        return p >= 1 ? p - 1 : -1;
    }

    public int maxSelectedRow() {
        if (selectedRows.isEmpty()) return -1;
        int max = selectedRows.last();
        return max >= 1 ? max - 1 : -1;
    }

    // Tick k (path k) inspects the state it acts on (box k-1), not its result; start and Tick 1 both map to box 0.
    public static int boxIndexForSelection(int pathIndex) {
        return pathIndex <= 0 ? 0 : pathIndex - 1;
    }

    public Set<Integer> getSelectedBoxes() {
        if (cachedBoxesView == null) {
            if (selectedRows.isEmpty()) {
                cachedBoxesView = Collections.emptySet();
            } else {
                Set<Integer> boxes = new TreeSet<>();
                for (int p : selectedRows) {
                    boxes.add(boxIndexForSelection(p));
                }
                cachedBoxesView = Collections.unmodifiableSet(boxes);
            }
        }
        return cachedBoxesView;
    }

    public void requestScrollIntoView() {
        scrollIntoViewRequested = true;
    }

    public boolean consumeScrollRequest() {
        boolean v = scrollIntoViewRequested;
        scrollIntoViewRequested = false;
        return v;
    }

    public void retainBelow(int exclusiveMax) {
        if (!selectedRows.isEmpty() && selectedRows.last() >= exclusiveMax) {
            selectedRows.tailSet(exclusiveMax, true).clear();
            markDirty();
        }
        if (lastClickedRow >= exclusiveMax) {
            lastClickedRow = -1;
        }
    }

    public void handleClick(int rowIndex) {
        ModifierState modifiers = getModifierState();

        if (modifiers.shift && lastClickedRow != -1) {
            selectRange(lastClickedRow, rowIndex, modifiers.ctrl);
        } else if (modifiers.ctrl) {
            toggleSelection(rowIndex);
        } else {
            selectSingle(rowIndex);
        }
    }

    /** Replace the selection with exactly one row, ignoring Ctrl/Shift (used by right-click targeting and in-world taps). */
    public void selectOnly(int rowIndex) {
        selectSingle(rowIndex);
    }

    public void select(Collection<Integer> pathIndices, int lastClickedPath) {
        selectedRows.clear();
        selectedRows.addAll(pathIndices);
        lastClickedRow = lastClickedPath;
        markDirty();
    }

    public boolean isCtrlHeld() {
        return mc.isCtrlDown();
    }

    public void selectRows(int firstRow, int count) {
        selectedRows.clear();
        if (count <= 0 || firstRow < 0) {
            lastClickedRow = -1;
            markDirty();
            return;
        }
        for (int i = 0; i < count; i++) {
            selectedRows.add(firstRow + 1 + i);
        }
        lastClickedRow = firstRow + count;
        markDirty();
    }

    private void selectRange(int fromRow, int toRow, boolean addToExisting) {
        if (!addToExisting) {
            selectedRows.clear();
        }

        int start = Math.min(fromRow, toRow);
        int end = Math.max(fromRow, toRow);

        for (int i = start; i <= end; i++) {
            selectedRows.add(i);
        }
        markDirty();
    }

    private void toggleSelection(int rowIndex) {
        if (selectedRows.contains(rowIndex)) {
            selectedRows.remove(rowIndex);
        } else {
            selectedRows.add(rowIndex);
        }
        lastClickedRow = rowIndex;
        markDirty();
    }

    private void selectSingle(int rowIndex) {
        selectedRows.clear();
        selectedRows.add(rowIndex);
        lastClickedRow = rowIndex;
        markDirty();
    }

    /**
     * Adjusts selection indices after rows are inserted.
     */
    public void adjustForInsert(int insertIndex, int count) {
        if (selectedRows.isEmpty()) return;
        Set<Integer> adjusted = new TreeSet<>();
        for (int selected : selectedRows) {
            adjusted.add(selected >= insertIndex ? selected + count : selected);
        }
        selectedRows.clear();
        selectedRows.addAll(adjusted);
        if (lastClickedRow >= insertIndex) lastClickedRow += count;
        markDirty();
    }

    public void adjustForReplacedRows(int firstRow, int oldCount, int newCount) {
        int from = firstRow + 1;
        int end = from + oldCount;
        int kept = from + Math.min(oldCount, newCount);
        if (oldCount == newCount || selectedRows.isEmpty() || selectedRows.last() < kept) return;
        Set<Integer> adjusted = new TreeSet<>();
        for (int selected : selectedRows) {
            if (selected < kept) adjusted.add(selected);
            else if (selected >= end) adjusted.add(selected + newCount - oldCount);
        }
        selectedRows.clear();
        selectedRows.addAll(adjusted);
        if (lastClickedRow >= end) lastClickedRow += newCount - oldCount;
        else if (lastClickedRow >= kept) lastClickedRow = -1;
        markDirty();
    }

    private ModifierState getModifierState() {
        return new ModifierState(mc.isCtrlDown(), mc.isShiftDown());
    }

    private static final class ModifierState {
        final boolean ctrl;
        final boolean shift;

        ModifierState(boolean ctrl, boolean shift) {
            this.ctrl = ctrl;
            this.shift = shift;
        }
    }
}
