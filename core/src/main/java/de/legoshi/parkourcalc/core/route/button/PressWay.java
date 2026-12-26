package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.ButtonHint;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.PistonMove;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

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

        boolean finds(FastWorld world) {
            return Stream.of(Collections.singletonList(blocks.button), blocks.hatches, blocks.closedLater()).flatMap(List::stream)
                    .allMatch(at -> world.at(at[0], at[1], at[2]).meta == seen.at(at[0], at[1], at[2]).meta) && blocks.pistons.stream().allMatch(piston -> piston.finds(world, seen))
                    && blocks.hints.stream().allMatch(hint -> hint.finds(world, seen));
        }
    }

    private static final int RAMP = 12;

    final FastPlayer player;
    final FastWorld[] worlds;
    final int[] keys;
    final float[] yaws;
    final List<Press> done;
    final boolean clear;

    PressWay(FastPlayer player, FastWorld[] worlds) {
        this(player, worlds, new int[0], new float[0], Collections.<Press>emptyList(), true);
    }

    private PressWay(FastPlayer player, FastWorld[] worlds, int[] keys, float[] yaws, List<Press> done, boolean clear) {
        this.clear = clear;
        this.player = player;
        this.worlds = worlds;
        this.keys = keys;
        this.yaws = yaws;
        this.done = done;
    }

    int presses() {
        return done.size();
    }

    List<Integer> clicks() {
        List<Integer> out = new ArrayList<Integer>();
        for (Press p : done) {
            out.addAll(Arrays.asList(p.click, keys[Math.max(0, p.click - 1)], keys[p.click]));
        }
        return out;
    }

    boolean isSeen() {
        return done.stream().noneMatch(press -> Double.isNaN(press.pitch));
    }

    boolean holds(int[] button) {
        return free(button) > keys.length;
    }

    int free(int[] button) {
        int out = 0;
        for (Press p : done) {
            if (!p.blocks.stays() && Arrays.equals(p.blocks.button, button)) {
                out = Math.max(out, p.click + p.blocks.busy());
            }
        }
        return out;
    }

    PressWay needed(PressWay start, Predicate<FastPlayer> lands) {
        for (Press one : done) {
            for (Press other : done) {
                PressWay out = other != one && !Arrays.equals(other.blocks.button, one.blocks.button) ? null : without(start, one, other);
                if (out != null && out.clear && lands.test(out.player)) {
                    return out.needed(start, lands);
                }
            }
        }
        return this;
    }

    private PressWay without(PressWay start, Press one, Press other) {
        PressWay out = start;
        for (Press p : done) {
            if (p == one || p == other) {
                continue;
            }
            int from = out.keys.length;
            if (!p.finds(out.worlds[Math.max(0, p.click - from - 1)])) {
                return null;
            }
            out = out.press(p.blocks, p.click - from, Arrays.copyOfRange(keys, from, p.click + 1), Arrays.copyOfRange(yaws, from, p.click + 1));
            if (Double.isNaN(out.done.get(out.presses() - 1).pitch)) {
                return null;
            }
        }
        return out.walk(Arrays.copyOfRange(keys, out.keys.length, keys.length), Arrays.copyOfRange(yaws, out.keys.length, yaws.length));
    }

    PressWay walk(int[] keys, float[] yaws) {
        return next(worlds, worlds, keys, yaws, done);
    }

    PressWay press(PressedBlocks press, int click, int[] keys, float[] yaws) {
        return press(press, click, keys, yaws, Double.NaN);
    }

    PressWay press(PressedBlocks press, int click, int[] keys, float[] yaws, double known) {
        FastWorld[] now = press.timeline(worlds, click);
        FastPlayer[] states = PressLook.play(now, player, keys, yaws);
        List<Press> all = new ArrayList<Press>(done);
        double pitch = PressLook.pitch(worlds, press, states, yaws, click);
        all.add(new Press(press, this.keys.length + click, Double.isNaN(pitch) ? known : pitch, worlds[Math.max(0, click - 1)]));
        return next(now, press.flicked(later(now, keys.length)), keys, yaws, all);
    }

    private PressWay next(FastWorld[] now, FastWorld[] later, int[] keys, float[] yaws, List<Press> done) {
        int[] allKeys = Arrays.copyOf(this.keys, this.keys.length + keys.length);
        float[] allYaws = Arrays.copyOf(this.yaws, allKeys.length);
        System.arraycopy(keys, 0, allKeys, this.keys.length, keys.length);
        System.arraycopy(yaws, 0, allYaws, this.keys.length, keys.length);
        FastPlayer[] states = PressLook.play(now, player, keys, yaws);
        return new PressWay(states[keys.length], later == now ? later(now, keys.length) : later, allKeys, allYaws, done, clear && isClear(now, states, done));
    }

    static boolean isClear(FastWorld[] worlds, FastPlayer[] states, List<Press> done) {
        if (done.stream().allMatch(press -> press.blocks.pistons.isEmpty())) {
            return true;
        }
        for (int t = 0; t + 1 < states.length; t++) {
            if (PistonMove.touches(worlds[Math.min(t, worlds.length - 1)], states[t], states[t + 1])) {
                return false;
            }
        }
        return true;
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
        return new PressWay(states[keys.length], worlds, keys, yaws, all, clear);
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
        for (PistonMove piston : press.pistons) {
            out.addAll(piston.rows(p.click, press.ticks));
        }
        for (ButtonHint hint : press.hints) {
            out.add(hint.row(p.click));
        }
        int[] at = press.button;
        BlockKind k = p.seen.at(at[0], at[1], at[2]);
        if (PressedBlocks.isLever(k)) {
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.leverSpec(k, press.opens()), PressedBlocks.leverSpec(k, !press.opens())).withPlayer(true));
        }
    }
}
