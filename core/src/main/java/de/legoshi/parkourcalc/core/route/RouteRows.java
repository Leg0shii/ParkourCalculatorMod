package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

final class RouteRows {

    private static final InputRow.Key[] KEYS = {InputRow.Key.W, InputRow.Key.A, InputRow.Key.S, InputRow.Key.D, InputRow.Key.SPRINT, InputRow.Key.JUMP, InputRow.Key.SNEAK};
    private static final int[] BITS = {FastMovement.W, FastMovement.A, FastMovement.S, FastMovement.D, FastMovement.SPRINT, FastMovement.JUMP, FastMovement.SNEAK};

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
        player.speed = row.getSpeedAmplifier();
        player.jumpBoost = row.getJumpBoostAmplifier();
        player.slowness = row.getSlownessAmplifier();
    }

    static void steer(InputRow row, InputRow like) {
        row.setYaw(like.getYaw());
        row.setPitch(like.getPitch());
        for (InputRow.Key k : InputRow.Key.ALL) row.setKeyActive(k, like.isKeyActive(k));
    }

    static boolean same(InputRow a, InputRow b) {
        for (InputRow.Key key : InputRow.Key.ALL) if (a.isKeyActive(key) != b.isKeyActive(key)) return false;
        return Objects.equals(a.getYaw(), b.getYaw()) && a.isYawLocked() == b.isYawLocked() && Objects.equals(a.getPitch(), b.getPitch())
                && a.getHotbarSlot() == b.getHotbarSlot() && a.sameEffects(b) && !a.isTeleportEnabled();
    }

    static boolean clicks(InputRow row) {
        return row.isKeyActive(InputRow.Key.LEFT_CLICK) || row.isKeyActive(InputRow.Key.RIGHT_CLICK) || row.isKeyActive(InputRow.Key.CLOSE_INVENTORY);
    }

    static double pitchAfter(double pitch, List<InputRow> rows) {
        double now = pitch;
        for (InputRow row : rows) {
            if (row.getPitch() != null) now = row.isPitchLocked() ? row.getPitch() : now + row.getPitch();
        }
        return now;
    }

    static void press(InputRow row, int keys) {
        for (int i = 0; i < KEYS.length; i++) row.setKeyActive(KEYS[i], (keys & BITS[i]) != 0);
    }

    static float turn(float facing, float want) {
        float turn = (float) ((double) want - facing);
        return facing + turn == want ? turn : FacingTurn.to(facing, want);
    }

    static Played play(List<InputRow> rows, FastPlayer from, FastWorld[] worlds) {
        return new Played(rows, from, worlds);
    }

    static void play(List<InputRow> rows, FastPlayer from, FastWorld[] worlds, Predicate<FastSimulator> seen) {
        Movement189 movement = Movement189.on(worlds[0]);
        FastSimulator sim = new FastSimulator(movement);
        sim.player().copyFrom(from);
        for (int i = 0; i < rows.size(); i++) {
            sim.applyInput(rows.get(i));
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            sim.tick();
            if (!seen.test(sim)) return;
        }
    }

    static final class Played {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;

        private Played(List<InputRow> rows, FastPlayer from, FastWorld[] worlds) {
            int n = rows.size();
            keys = new int[n];
            yaws = new float[n];
            states = new FastPlayer[n + 1];
            Movement189 movement = Movement189.on(worlds[0]);
            FastSimulator sim = new FastSimulator(movement);
            sim.player().copyFrom(from);
            for (int i = 0; i < n; i++) {
                sim.applyInput(rows.get(i));
                states[i] = sim.player().copy();
                states[i].yaw = i == 0 ? from.yaw : yaws[i - 1];
                keys[i] = sim.keys();
                yaws[i] = sim.player().yaw;
                movement.world(worlds[Math.min(i, worlds.length - 1)]);
                sim.tick();
            }
            states[n] = sim.player().copy();
        }

        FastPlayer end() {
            return states[states.length - 1];
        }

        RouteProbe probe(int tick, FastWorld world) {
            FastSimulator sim = new FastSimulator(Movement189.on(world));
            sim.player().copyFrom(states[tick]);
            return RouteProbe.read(sim);
        }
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
