package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;

final class RouteRows {

    private RouteRows() {
    }

    static List<InputRow> copies(List<InputRow> rows) {
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) out.add(r.copy());
        return out;
    }

    static InputRow blankLike(InputRow template) {
        InputRow row = new InputRow();
        row.copyEffectsFrom(template);
        row.setHotbarSlot(template.getHotbarSlot());
        return row;
    }

    static void affect(FastPlayer player, InputRow row) {
        if (row != null) {
            player.speed = row.getSpeedAmplifier();
            player.jumpBoost = row.getJumpBoostAmplifier();
            player.slowness = row.getSlownessAmplifier();
        }
    }

    static FastPlayer planStart(FastRoute f, InputRow template) {
        FastPlayer start = ((FastSimulator.State) f.start).player.copy();
        affect(start, template);
        return start;
    }

    static double pitchAfter(double pitch, List<InputRow> rows) {
        double now = pitch;
        for (InputRow row : rows) {
            if (row.getPitch() != null) now = row.isPitchLocked() ? row.getPitch() : now + row.getPitch();
        }
        return now;
    }

    static List<BlockOverride> shifted(List<BlockOverride> rows, int first, int last, int kept) {
        int cut = last - first + 1 - kept;
        int keptEnd = first + kept;
        int after = last + 2;
        List<BlockOverride> next = new ArrayList<BlockOverride>(rows.size());
        for (BlockOverride o : rows) {
            int s = o.startTick;
            int e = o.endTick;
            boolean inside = s >= keptEnd + 1 && s < after && e != BlockOverride.NO_END && e < after;
            if (inside) {
                next.add(o);
                continue;
            }
            int ns = s >= after ? s - cut : Math.min(s, keptEnd + 1);
            int ne = e == BlockOverride.NO_END ? e : e >= after ? e - cut : Math.min(e, keptEnd);
            next.add(ns == s && ne == e ? o : o.withTicks(ns, ne));
        }
        return next;
    }
}
