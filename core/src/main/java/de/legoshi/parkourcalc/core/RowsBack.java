package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RunReturn;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

final class RowsBack {

    static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.rowsBack", "false"));
    private static final int MOST = 60;
    private static final int[] LEADS = {0, 12, 24, 40};
    private static final int CHECKED = 200;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final InputRow.Key[] STEPS = {InputRow.Key.W, InputRow.Key.A, InputRow.Key.S, InputRow.Key.D, InputRow.Key.SPRINT};
    private static final int[] BITS = {FastMovement.W, FastMovement.A, FastMovement.S, FastMovement.D, FastMovement.SPRINT};

    final float endYaw;
    private final List<InputRow> old;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] states;
    private final FastWorld[] timeline;
    private final int most;
    private final FastRoute world;
    private final RouteSearch.Patches patches;
    private final int spanFirst;
    private int changed;
    private String note = "";

    private RowsBack(FastRoute world, List<InputRow> old, FastWorld[] timeline, RouteSearch.Patches patches, int spanFirst) {
        this.world = world;
        this.patches = patches;
        this.spanFirst = spanFirst;
        this.old = old;
        this.timeline = timeline;
        int n = old.size();
        keys = new int[n];
        yaws = new float[n];
        states = new FastPlayer[n + 1];
        FastPlayer p = world.startPlayer();
        endYaw = p.yaw;
        states[0] = p.copy();
        Movement189 movement = Movement189.on(timeline[0]);
        for (int i = 0; i < n; i++) {
            InputRow row = old.get(i);
            effects(p, row);
            states[i] = p.copy();
            if (row.getYaw() != null) p.yaw = row.isYawLocked() ? row.getYaw() : p.yaw + row.getYaw();
            keys[i] = pressed(row);
            yaws[i] = p.yaw;
            movement.world(timeline[i]);
            movement.tick(p, keys[i]);
            states[i + 1] = p.copy();
        }
        int room = 0;
        while (room < Math.min(MOST, n) && old.get(room).sameEffects(old.get(0)) && !clicks(old.get(room))) room++;
        most = room;
    }

    static RowsBack of(MinecraftAccess mc, Simulator real, Checkpoint end, List<InputRow> rows, int spanFirst, int first, RouteSearch.Patches patches) {
        List<InputRow> old = new ArrayList<InputRow>();
        for (int i = first; i < rows.size() && old.size() < CHECKED; i++) {
            if (rows.get(i).isTeleportEnabled()) break;
            old.add(rows.get(i).copy());
        }
        if (old.size() < 2 || end == null) return null;
        return mc.runOnServerThread(() -> {
            FastRoute.Start start = FastRoute.Start.read(real, end);
            AABB region = region(real, end, old, first, patches);
            FastRoute world = FastRoute.build(mc, start, region, patches, spanFirst, first - spanFirst + old.size());
            if (world == null) return null;
            FastWorld[] timeline = world.timeline(patches, first, old.size());
            if (timeline == null) {
                timeline = new FastWorld[old.size() + 1];
                Arrays.fill(timeline, world.world);
            }
            return new RowsBack(world, old, timeline, patches, spanFirst);
        });
    }

    private static AABB region(Simulator real, Checkpoint end, List<InputRow> old, int first, RouteSearch.Patches patches) {
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        try {
            real.restoreCheckpoint(end);
            for (int i = 0; i < old.size(); i++) {
                real.setBlockPatches(patches.at(first + i));
                real.applyInput(old.get(i));
                real.tick();
                Vec3dCore at = real.getCurrentPosition();
                double[] p = {at.x, at.y, at.z};
                for (int a = 0; a < 3; a++) {
                    lo[a] = Math.min(lo[a], p[a]);
                    hi[a] = Math.max(hi[a], p[a]);
                }
            }
        } finally {
            real.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
        return new AABB(new Vec3dCore(lo[0], lo[1], lo[2]), new Vec3dCore(hi[0], hi[1], hi[2]));
    }

    void restore(List<InputRow> rows, int first) {
        for (int i = 0; i < Math.min(changed, old.size()); i++) {
            InputRow row = rows.get(first + i);
            row.setYaw(old.get(i).getYaw());
            for (InputRow.Key k : STEPS) row.setKeyActive(k, old.get(i).isKeyActive(k));
        }
        changed = 0;
    }

    boolean bend(List<InputRow> rows, int first, List<InputRow> found, IntFunction<FastRoute.Start> at, RouteGoal goal) {
        long began = System.nanoTime();
        StringBuilder tried = new StringBuilder();
        boolean held = false;
        int last = -1;
        for (int lead : LEADS) {
            int k = Math.min(lead, found.size());
            if (k == last) break;
            last = k;
            Joined joined = new Joined(at.apply(found.size() - k), found, k);
            RunReturn.Result back = joined.solve();
            boolean good = back.keys != null && joined.holds(back, goal);
            if (k == 0) tried.append(String.format(Locale.ROOT, "off %.3f", Math.hypot(joined.came.posX - states[0].posX, joined.came.posZ - states[0].posZ)));
            tried.append(String.format(Locale.ROOT, ", lead %d %s", k, good ? "back in " + (back.ticks - k) : back.keys == null ? "none" : "breaks"));
            if (!good) continue;
            joined.write(rows, first + found.size() - k, back);
            held = true;
            break;
        }
        note = String.format(Locale.ROOT, "%s, %.0f ms", tried, (System.nanoTime() - began) / 1.0e6);
        return held;
    }

    private final class Joined {
        private final int lead;
        private final int[] allKeys;
        private final float[] allYaws;
        private final FastPlayer[] all;
        private final FastWorld[] worlds;
        private final FastPlayer from;
        private final FastPlayer came;
        private final List<InputRow> effects = new ArrayList<InputRow>();

        Joined(FastRoute.Start start, List<InputRow> found, int lead) {
            this.lead = lead;
            int n = lead + old.size();
            allKeys = new int[n];
            allYaws = new float[n];
            all = new FastPlayer[n + 1];
            effects.addAll(found.subList(found.size() - lead, found.size()));
            effects.addAll(old);
            FastWorld[] before = lead == 0 ? null : world.timeline(patches, spanFirst + found.size() - lead, lead);
            worlds = new FastWorld[n + 1];
            for (int i = 0; i < lead; i++) worlds[i] = before == null ? world.world : before[i];
            System.arraycopy(timeline, 0, worlds, lead, old.size() + 1);
            FastPlayer p = FastRoute.player(worlds[0], start);
            effects(p, effects.get(0));
            from = p.copy();
            Movement189 movement = Movement189.on(worlds[0]);
            for (int i = 0; i < lead; i++) {
                InputRow row = effects.get(i);
                effects(p, row);
                all[i] = p.copy();
                if (row.getYaw() != null) p.yaw = row.isYawLocked() ? row.getYaw() : p.yaw + row.getYaw();
                allKeys[i] = pressed(row);
                allYaws[i] = p.yaw;
                movement.world(worlds[i]);
                movement.tick(p, allKeys[i]);
            }
            came = p.copy();
            System.arraycopy(keys, 0, allKeys, lead, old.size());
            System.arraycopy(yaws, 0, allYaws, lead, old.size());
            System.arraycopy(states, 0, all, lead, old.size() + 1);
        }

        RunReturn.Result solve() {
            return RunReturn.back(worlds, from.copy(), allKeys, allYaws, all, lead, came, lead + 1, lead + most);
        }

        boolean holds(RunReturn.Result back, RouteGoal goal) {
            FastPlayer p = from.copy();
            FastSimulator probe = new FastSimulator(Movement189.on(worlds[0]));
            Movement189 movement = Movement189.on(worlds[0]);
            for (int i = 0; i < allKeys.length; i++) {
                if (i == lead && lead > 0 && !goal.reached(probe(probe, p))) return false;
                effects(p, effects.get(i));
                p.yaw = i < back.ticks ? back.yaws[i] : allYaws[i];
                movement.world(worlds[i]);
                movement.tick(p, i < back.ticks ? back.keys[i] : allKeys[i]);
                FastPlayer q = i + 1 == lead ? came : all[i + 1];
                if (p.onGround != q.onGround || Math.abs(p.posY - q.posY) > SAME_HEIGHT) return false;
            }
            return true;
        }

        void write(List<InputRow> rows, int at, RunReturn.Result back) {
            float facing = from.yaw;
            for (int i = 0; i <= Math.min(back.ticks, allKeys.length - 1); i++) {
                InputRow row = rows.get(at + i);
                if (i < back.ticks) {
                    for (int k = 0; k < STEPS.length; k++) row.setKeyActive(STEPS[k], (back.keys[i] & BITS[k]) != 0);
                }
                float want = i < back.ticks ? back.yaws[i] : allYaws[i];
                if (row.isYawLocked()) {
                    row.setYaw(want);
                    facing = want;
                } else {
                    float turn = FacingTurn.to(facing, want);
                    row.setYaw(turn == 0.0F ? null : Float.valueOf(turn));
                    facing += turn;
                }
            }
            changed = back.ticks - lead + 1;
        }
    }

    private static RouteProbe probe(FastSimulator sim, FastPlayer p) {
        sim.player().copyFrom(p);
        return RouteProbe.read(sim);
    }

    String note() {
        return note;
    }

    private static void effects(FastPlayer p, InputRow row) {
        p.speed = row.getSpeedAmplifier();
        p.jumpBoost = row.getJumpBoostAmplifier();
        p.slowness = row.getSlownessAmplifier();
    }

    private static boolean clicks(InputRow row) {
        return row.isKeyActive(InputRow.Key.LEFT_CLICK) || row.isKeyActive(InputRow.Key.RIGHT_CLICK)
                || row.isKeyActive(InputRow.Key.CLOSE_INVENTORY);
    }

    private static int pressed(InputRow row) {
        int out = row.isKeyActive(InputRow.Key.JUMP) ? FastMovement.JUMP : 0;
        out |= row.isKeyActive(InputRow.Key.SNEAK) ? FastMovement.SNEAK : 0;
        for (int i = 0; i < STEPS.length; i++) out |= row.isKeyActive(STEPS[i]) ? BITS[i] : 0;
        return out;
    }
}
