package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.Arrays;

public final class ButtonHint {

    public final int[] button;
    public final int[] at;
    public final int ticks;
    private final BlockKind to;
    private final String block;
    private final String before;

    public ButtonHint(BlockOverride row, BlockKind to) {
        this.button = row.button();
        this.at = new int[]{row.x, row.y, row.z};
        this.ticks = row.ticks() == BlockOverride.NO_END ? PressedBlocks.FOREVER : row.ticks();
        this.to = to;
        this.block = row.block;
        this.before = row.before;
    }

    boolean moves(FastWorld world) {
        return !to.equals(PressedBlocks.kind(world, at)) && world.contains(at[0], at[1], at[2]);
    }

    FastWorld moved(FastWorld world) {
        return world.changed(Arrays.asList(at[0], at[1], at[2], to), from -> {
            FastWorld out = from.copy();
            out.set(at[0], at[1], at[2], to);
            return out;
        });
    }

    FastWorld at(FastWorld world, int since) {
        return since >= 0 && since < ticks ? moved(world) : world;
    }

    public boolean finds(FastWorld world, FastWorld seen) {
        return world.at(at[0], at[1], at[2]).equals(seen.at(at[0], at[1], at[2]));
    }

    public BlockOverride row(int click) {
        int last = ticks == PressedBlocks.FOREVER ? BlockOverride.NO_END : click + ticks;
        return new BlockOverride(click + 1, last, at[0], at[1], at[2], block, before).withButton(button);
    }
}
