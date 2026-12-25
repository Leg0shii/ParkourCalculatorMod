package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PressWay {

    static final class Press {
        final PressedBlocks blocks;
        final int click;
        final double pitch;
        final FastWorld seen;

        Press(PressedBlocks blocks, int click, double pitch, FastWorld seen) {
            this.blocks = blocks;
            this.click = click;
            this.pitch = pitch;
            this.seen = seen;
        }
    }

    private static final int RAMP = 12;

    final FastPlayer player;
    final FastWorld[] worlds;
    final int[] keys;
    final float[] yaws;
    final List<Press> done;

    PressWay(FastPlayer player, FastWorld[] worlds) {
        this(player, worlds, new int[0], new float[0], Collections.<Press>emptyList());
    }

    private PressWay(FastPlayer player, FastWorld[] worlds, int[] keys, float[] yaws, List<Press> done) {
        this.player = player;
        this.worlds = worlds;
        this.keys = keys;
        this.yaws = yaws;
        this.done = done;
    }

    int presses() {
        return done.size();
    }

    boolean holds(int[] button) {
        for (Press p : done) {
            if (!p.blocks.stays() && Arrays.equals(p.blocks.button, button) && p.click + p.blocks.ticks > keys.length) {
                return true;
            }
        }
        return false;
    }

    PressWay walk(int[] keys, float[] yaws) {
        return next(worlds, worlds, keys, yaws, done);
    }

    PressWay press(PressedBlocks press, int click, int[] keys, float[] yaws) {
        FastWorld[] now = press.timeline(worlds, click);
        FastPlayer[] states = PressLook.play(now, player, keys, yaws);
        List<Press> all = new ArrayList<Press>(done);
        all.add(new Press(press, this.keys.length + click, PressLook.pitch(worlds, press, states, yaws, click), worlds[Math.max(0, click - 1)]));
        return next(now, press.flicked(later(now, keys.length)), keys, yaws, all);
    }

    private PressWay next(FastWorld[] now, FastWorld[] later, int[] keys, float[] yaws, List<Press> done) {
        int[] allKeys = Arrays.copyOf(this.keys, this.keys.length + keys.length);
        float[] allYaws = Arrays.copyOf(this.yaws, allKeys.length);
        System.arraycopy(keys, 0, allKeys, this.keys.length, keys.length);
        System.arraycopy(yaws, 0, allYaws, this.keys.length, keys.length);
        return new PressWay(PressLook.play(now, player, keys, yaws)[keys.length], later == now ? later(now, keys.length) : later, allKeys, allYaws, done);
    }

    boolean sees(FastPlayer[] states, float[] yaws) {
        return turned(states, keys, yaws) != null;
    }

    PressWay turned(FastPlayer[] states, int[] keys, float[] yaws) {
        List<Press> all = new ArrayList<Press>();
        for (Press p : done) {
            double pitch = ButtonRay.pitch(p.seen, states[p.click], p.blocks.button, p.click == 0 ? states[0].yaw : yaws[p.click - 1], yaws[p.click]);
            if (Double.isNaN(pitch)) {
                return null;
            }
            all.add(new Press(p.blocks, p.click, pitch, p.seen));
        }
        return new PressWay(states[keys.length], worlds, keys, yaws, all);
    }

    FastWorld[] over(FastWorld[] worlds, int firstTick) {
        FastWorld[] out = worlds;
        for (Press p : done) {
            out = p.blocks.timeline(out, p.click - firstTick);
        }
        return out;
    }

    private static FastWorld[] later(FastWorld[] worlds, int from) {
        return Arrays.copyOfRange(worlds, Math.min(from, worlds.length - 1), worlds.length);
    }

    RoutePresser.Pressed pressed(float rest, boolean goesOn) {
        Float[] pitches = new Float[keys.length];
        int[] clicks = new int[done.size()];
        List<BlockOverride> blocks = new ArrayList<BlockOverride>();
        float now = rest;
        int from = -1;
        for (int i = 0; i < clicks.length; i++) {
            Press p = done.get(i);
            int click = clicks[i] = p.click;
            look(pitches, now == rest ? Math.max(from, click - RAMP) : from, now, click, (float) p.pitch);
            boolean soon = i + 1 < clicks.length && done.get(i + 1).click - click <= 2 * RAMP;
            now = soon ? (float) p.pitch : rest;
            from = soon ? click : i + 1 == clicks.length && goesOn ? Math.max(click, Math.min(click + RAMP, keys.length - 1)) : click + RAMP;
            look(pitches, click, (float) p.pitch, from, now);
            blocks(p, blocks);
        }
        return new RoutePresser.Pressed(keys.clone(), yaws.clone(), pitches, clicks, blocks, this::over);
    }

    private static void look(Float[] pitches, int from, float before, int to, float after) {
        for (int t = from + 1; t <= Math.min(to, pitches.length - 1); t++) {
            float share = (t - from) / (float) (to - from);
            pitches[t] = before + (after - before) * share * share * (3.0F - 2.0F * share);
        }
    }

    private static void blocks(Press p, List<BlockOverride> out) {
        PressedBlocks press = p.blocks;
        int first = p.click + 1 + press.after;
        int last = press.stays() ? BlockOverride.NO_END : p.click + press.ticks;
        for (int[] at : press.hatches) {
            BlockKind k = p.seen.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.spec(k, press.opens()), PressedBlocks.spec(k, !press.opens())).withPlayer(press.byHand()));
        }
        for (int[] at : press.closedLater()) {
            BlockKind k = p.seen.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(last + 1, BlockOverride.NO_END, at[0], at[1], at[2], PressedBlocks.spec(k, false), PressedBlocks.spec(k, true)));
        }
        int[] at = press.button;
        BlockKind k = p.seen.at(at[0], at[1], at[2]);
        if (PressedBlocks.isLever(k)) {
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.leverSpec(k, press.opens()), PressedBlocks.leverSpec(k, !press.opens())).withPlayer(true));
        }
    }
}
