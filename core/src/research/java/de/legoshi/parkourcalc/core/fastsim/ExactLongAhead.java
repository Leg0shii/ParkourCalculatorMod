package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class ExactLongAhead {

    private static final int LAST = 63;
    private static final int FLY = 7;
    private static final double EDGE = 1.0e-3;

    private static final class Window {
        ExactLongAhead owner;
        int[] pad;
        long[] walk;
        long[] jump;
    }

    private final ExactBackField field;
    private final ProofMap map;
    private final ProofMap.Pad[] pads;
    private final List<FastWorld> worlds;
    private final Map<ExactLong.Key, Window> windows = new ConcurrentHashMap<ExactLong.Key, Window>();
    private final Map<ExactLong.Key, Window> parts = new ConcurrentHashMap<ExactLong.Key, Window>();
    private final double fastest;
    private final int[] held;

    ExactLongAhead(ExactCase known, ExactBackField field) {
        this.field = field;
        map = known.map;
        pads = field.pads;
        worlds = known.worlds;
        fastest = map.fastest();
        int[] found = new int[pads.length];
        int n = 0;
        for (int i = 0; i < pads.length; i++) if (pads[i].touch() || pads[i].goal) found[n++] = i;
        held = Arrays.copyOf(found, n);
    }

    int size() {
        return windows.size();
    }

    private Window window(ExactLong.Place p, ProofNode node, boolean trips) {
        ExactLong.Key key = new ExactLong.Key(p.key.y, p.key.scale, p.vy, p.key.ground, trips ? 1 : 0, 0, 0, 0);
        Window found = windows.get(key);
        if (found != null) return found;
        int[] pad = new int[pads.length];
        long[] walk = new long[pads.length];
        long[] jump = new long[pads.length];
        long[] masks = new long[2];
        int n = 0;
        for (int i = 0; i < pads.length; i++) {
            map.ways(i, node, trips, masks);
            if ((masks[0] | masks[1]) == 0) continue;
            pad[n] = i;
            walk[n] = masks[0];
            jump[n++] = masks[1];
        }
        Window made = new Window();
        made.owner = this;
        made.pad = Arrays.copyOf(pad, n);
        made.walk = Arrays.copyOf(walk, n);
        made.jump = Arrays.copyOf(jump, n);
        windows.put(key, made);
        return made;
    }

    private void prepare(ExactLong.Place p, ProofNode node) {
        Window old = (Window) p.window;
        if (old != null && old.owner == this) return;
        ProofTiles.Tile t = p.tile;
        boolean trips = p.key.ground && map.trips(node, t.x0, t.x1, t.z0, t.z1);
        float most = 0.0F;
        if (p.key.ground) {
            for (FastWorld w : worlds) {
                for (int x = (int) Math.floor(t.x0); x <= (int) Math.floor(t.x1); x++) {
                    for (int z = (int) Math.floor(t.z0); z <= (int) Math.floor(t.z1); z++) {
                        for (int y = (int) Math.floor(p.low - 1.0e-5) - 1; y <= (int) Math.floor(p.high + 1.0e-5) - 1; y++) most = Math.max(most, w.at(x, y, z).slipperiness);
                    }
                }
            }
        }
        p.soil = most > 0.81F ? 2 : most > 0.61F ? 1 : 0;
        p.witness = -1;
        p.window = part(p, window(p, node, trips), trips);
    }

    private Window part(ExactLong.Place p, Window whole, boolean trips) {
        ProofTiles.Tile t = p.tile;
        int x0 = (int) Math.floor(t.x0);
        int x1 = (int) Math.ceil(t.x1);
        int z0 = (int) Math.floor(t.z0);
        int z1 = (int) Math.ceil(t.z1);
        if (x1 - x0 > 64 || z1 - z0 > 64) return whole;
        ExactLong.Key key = new ExactLong.Key(p.key.y, p.key.scale, p.vy, p.key.ground, trips ? 1 : 0, x0, z0, (x1 - x0) << 8 | z1 - z0);
        Window found = parts.get(key);
        if (found != null) return found;
        ExactBackField.Look look = new ExactBackField.Look(new ExactLongView(ExactLongBox.around(x0 - EDGE, x1 + EDGE, z0 - EDGE, z1 + EDGE, -fastest, fastest, -fastest, fastest)));
        Window made = new Window();
        made.owner = this;
        int n = 0;
        int[] kept = new int[whole.pad.length];
        for (int k = 0; k < kept.length; k++) {
            int most = field.horizon - pads[whole.pad[k]].toGoal;
            if (most < 0) break;
            int top = most >= LAST && (whole.walk[k] | whole.jump[k]) < 0 ? most : last(whole.walk[k] | whole.jump[k], most);
            if (top < 1) continue;
            boolean open = !p.key.ground && field.near(look, FLY, top, whole.pad[k]);
            for (int kind = 0; p.key.ground && kind < 6 && !open; kind++) open = field.near(look, kind, top, whole.pad[k]);
            if (open) kept[n++] = k;
        }
        made.pad = new int[n];
        made.walk = new long[n];
        made.jump = new long[n];
        for (int i = 0; i < n; i++) {
            made.pad[i] = whole.pad[kept[i]];
            made.walk[i] = whole.walk[kept[i]];
            made.jump[i] = whole.jump[kept[i]];
        }
        parts.put(key, made);
        return made;
    }

    private Window whole(ExactLong.Place p, ProofNode node) {
        ProofTiles.Tile t = p.tile;
        return window(p, node, p.key.ground && map.trips(node, t.x0, t.x1, t.z0, t.z1));
    }

    private boolean swift(ExactBackField.Look look) {
        for (double speed : look.speed) if (speed > fastest) return true;
        return false;
    }

    boolean dead(ExactLong.Place p, double[] set, int left) {
        ProofNode node = new ProofNode(0, (p.low + p.high) / 2, p.vy, p.key.ground, 0, 0, 0, new ExactLongView(set), null);
        node.low = p.low;
        node.high = p.high;
        prepare(p, node);
        ExactBackField.Look look = new ExactBackField.Look(node.set);
        double x0 = -look.place[4];
        double x1 = look.place[0];
        double z0 = -look.place[6];
        double z1 = look.place[2];
        boolean swift = swift(look);
        Window w = swift ? whole(p, node) : (Window) p.window;
        if (swift) p.witness = -1;
        if (p.witness >= 0 && p.witness < w.pad.length) {
            int i = w.pad[p.witness];
            for (int n = p.after; n >= Math.max(1, p.after - 1); n--) if (pads[i].toGoal <= left - n && lands(look, w, p.witness, p, left, n)) return false;
        }
        for (int i : held) {
            ProofMap.Pad to = pads[i];
            if (to.toGoal > left) break;
            if (!ProofMap.holds(to, node, x0, x1, z0, z1)) continue;
            if (to.goal || to.pool) return false;
            if (to.ladder && field.needs[i][left] != null && ExactBackField.meets(look, field.needs[i][left])) return false;
        }
        for (int k = 0; k < w.pad.length; k++) {
            int most = left - pads[w.pad[k]].toGoal;
            if (most < 0) break;
            long open = w.walk[k] | w.jump[k];
            int top = most >= LAST && open < 0 ? most : last(open, most);
            if (top < 1 || !near(look, p, w, k, top)) continue;
            for (int n = top; n >= 1; n--) {
                if (!lands(look, w, k, p, left, n)) continue;
                p.witness = swift ? -1 : k;
                p.after = n;
                return false;
            }
        }
        return true;
    }

    private static int last(long ways, int most) {
        long kept = most >= LAST ? ways : ways & (1L << most + 1) - 1L;
        return kept == 0 ? 0 : LAST - Long.numberOfLeadingZeros(kept);
    }

    private boolean near(ExactBackField.Look look, ExactLong.Place p, Window w, int k, int top) {
        if (!p.key.ground) return field.near(look, FLY, top, w.pad[k]);
        return w.walk[k] != 0 && field.near(look, 2 * p.soil, top, w.pad[k]) || w.jump[k] != 0 && field.near(look, 2 * p.soil + 1, top, w.pad[k]);
    }

    private boolean lands(ExactBackField.Look look, Window w, int k, ExactLong.Place p, int left, int n) {
        int bit = Math.min(LAST, n);
        boolean jump = (w.jump[k] >>> bit & 1L) != 0;
        if (!jump && (w.walk[k] >>> bit & 1L) == 0) return false;
        double[] then = field.needs[w.pad[k]][left - n];
        return then != null && field.lands(look, p.key.ground ? 2 * p.soil + (jump ? 1 : 0) : FLY, n, w.pad[k], then);
    }
}
