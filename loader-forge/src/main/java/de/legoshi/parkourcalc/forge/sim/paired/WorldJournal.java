package de.legoshi.parkourcalc.forge.sim.paired;

import net.minecraft.block.state.IBlockState;
//? if >=1.12 {
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IWorldEventListener;
//?} else {
/*import net.minecraft.util.BlockPos;
import net.minecraft.world.IWorldAccess;
*///?}
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class WorldJournal {

    public static final class Entry {
        public final int tick;
        public final BlockPos pos;
        public final IBlockState before;
        public final IBlockState after;

        Entry(int tick, BlockPos pos, IBlockState before, IBlockState after) {
            this.tick = tick;
            this.pos = pos;
            this.before = before;
            this.after = after;
        }
    }

    //? if >=1.12 {
    private static final int SILENT_FLAGS = 16;
    //?} else {
    /*private static final int SILENT_FLAGS = 0;
    *///?}

    private final WorldServer level;
    private final List<Entry> entries = new ArrayList<Entry>();
    private final Map<BlockPos, IBlockState> clientView = new HashMap<BlockPos, IBlockState>();
    //? if >=1.12 {
    private final List<IWorldEventListener> suppressedListeners = new ArrayList<IWorldEventListener>();
    //?} else {
    /*private final List<IWorldAccess> suppressedAccesses = new ArrayList<IWorldAccess>();
    *///?}
    private boolean listenersSuppressed;
    private int currentTick;

    public WorldJournal(WorldServer level) {
        this.level = level;
    }

    public void beginWindow(int tick) {
        currentTick = tick;
        if (!listenersSuppressed) {
            listenersSuppressed = true;
            //? if >=1.12 {
            suppressedListeners.clear();
            suppressedListeners.addAll(level.eventListeners);
            level.eventListeners.clear();
            //?} else {
            /*suppressedAccesses.clear();
            suppressedAccesses.addAll(level.worldAccesses);
            level.worldAccesses.clear();
            *///?}
        }
    }

    public void endWindow() {
        if (listenersSuppressed) {
            listenersSuppressed = false;
            //? if >=1.12 {
            level.eventListeners.addAll(suppressedListeners);
            suppressedListeners.clear();
            //?} else {
            /*level.worldAccesses.addAll(suppressedAccesses);
            suppressedAccesses.clear();
            *///?}
        }
    }

    public void record(BlockPos pos, IBlockState before, IBlockState after) {
        entries.add(new Entry(currentTick, pos, before, after));
        if (!clientView.containsKey(pos)) {
            clientView.put(pos, before);
        }
    }

    public int size() {
        return entries.size();
    }

    public Entry get(int index) {
        return entries.get(index);
    }

    public void revertTo(int size) {
        if (entries.size() <= size) return;
        for (int i = entries.size() - 1; i >= size; i--) {
            Entry entry = entries.get(i);
            level.setBlockState(entry.pos, entry.before, SILENT_FLAGS);
        }
        entries.subList(size, entries.size()).clear();
    }

    public void rewindForReplay(int startTick) {
        if (entries.isEmpty()) return;
        for (Entry entry : entries) {
            if (entry.tick < startTick) {
                level.setBlockState(entry.pos, entry.after, SILENT_FLAGS);
            }
        }
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            if (entry.tick >= startTick) {
                level.setBlockState(entry.pos, entry.before, SILENT_FLAGS);
            }
        }
        notifyNetChanges();
    }

    public void reapplyAfterReplay() {
        if (entries.isEmpty()) return;
        for (Entry entry : entries) {
            level.setBlockState(entry.pos, entry.after, SILENT_FLAGS);
        }
        notifyNetChanges();
    }

    public void notifyNetChanges() {
        for (Map.Entry<BlockPos, IBlockState> viewed : clientView.entrySet()) {
            IBlockState current = level.getBlockState(viewed.getKey());
            if (current != viewed.getValue()) {
                //? if >=1.12 {
                level.notifyBlockUpdate(viewed.getKey(), current, current, 3);
                //?} else {
                /*level.markBlockForUpdate(viewed.getKey());
                *///?}
                viewed.setValue(current);
            }
        }
    }

    public void shutdown() {
        endWindow();
        revertTo(0);
        notifyNetChanges();
        clientView.clear();
    }
}
