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
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class RowsBack {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.rowsBack"));
    private static final int MOST = 60;
    private static final int MOST_FOUND = 400;
    private static final int[] LEADS = {0, 12, 24, 40};
    private static final int CHECKED = 1000;
    private static final int AGAIN = 4;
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
    private FastRoute origin;
    private FastWorld[] before;
    private final RouteSearch.Patches patches;
    private final int spanFirst;
    private int changed;
    private volatile String note = "";

    private RowsBack(FastRoute world, List<InputRow> old, FastWorld[] timeline, RouteSearch.Patches patches, int spanFirst) {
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
        if (end == null) return null;
        return mc.runOnServerThread(() -> {
            FastRoute.Start start = FastRoute.Start.read(real, end);
            for (int n = old.size(); n >= 2; n = n > MOST ? Math.max(MOST, n / 2) : 0) {
                List<InputRow> part = old.subList(0, n);
                AABB region = region(real, end, part, first, patches);
                FastRoute world = FastRoute.build(mc, start, region, patches, first, n);
                if (world == null) continue;
                FastWorld[] timeline = world.timeline(patches, first, n);
                if (timeline == null) {
                    timeline = new FastWorld[n + 1];
                    Arrays.fill(timeline, world.world);
                }
                return new RowsBack(world, part, timeline, patches, spanFirst);
            }
            return null;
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
        for (int i = 0; i < Math.min(Math.max(1, changed), old.size()); i++) {
            InputRow row = rows.get(first + i);
            row.setYaw(old.get(i).getYaw());
            for (InputRow.Key k : STEPS) row.setKeyActive(k, old.get(i).isKeyActive(k));
        }
        changed = 0;
    }

    void start(FastRoute fast) {
        if (origin == fast) return;
        origin = fast;
        before = null;
    }

    Fit fit(List<List<InputRow>> choices, Predicate<RouteProbe> goal, BooleanSupplier stopped) {
        long began = System.nanoTime();
        StringBuilder tried = new StringBuilder();
        Fit out = null;
        for (int i = 0; i < choices.size() && out == null; i++) {
            List<InputRow> found = choices.get(i);
            if (found.isEmpty()) continue;
            tried.append(i == 0 ? "" : " / ");
            out = fit(found, goal, stopped, tried);
        }
        note = String.format(Locale.ROOT, "back %s, %.0f ms", tried, (System.nanoTime() - began) / 1.0e6);
        return out;
    }

    private Fit fit(List<InputRow> found, Predicate<RouteProbe> goal, BooleanSupplier stopped, StringBuilder tried) {
        int last = -1;
        for (int lead : LEADS) {
            int k = Math.min(lead, found.size());
            if (k == last || stopped.getAsBoolean()) return null;
            last = k;
            Joined joined = new Joined(found, k);
            RunReturn.Result back = joined.solve(1);
            boolean good = false;
            for (int again = 0; again < AGAIN && back.keys != null && !good; again++) {
                good = joined.holds(back, goal);
                if (!good && again + 1 < AGAIN && back.ticks - k < most) back = joined.solve(back.ticks - k + 1);
            }
            if (k == 0) tried.append(String.format(Locale.ROOT, "off %.3f", Math.hypot(joined.came.posX - states[0].posX, joined.came.posZ - states[0].posZ)));
            tried.append(String.format(Locale.ROOT, ", lead %d %s", k, good ? "in " + (back.ticks - k) + joined.turns(back) : back.keys == null ? "none" : "breaks"));
            if (good) return new Fit(found, joined, back);
        }
        return null;
    }

    final class Fit {
        final List<InputRow> rows;
        private final Joined joined;
        private final RunReturn.Result back;

        private Fit(List<InputRow> rows, Joined joined, RunReturn.Result back) {
            this.rows = rows;
            this.joined = joined;
            this.back = back;
        }

        int ticksAfter() {
            return back.ticks - joined.lead;
        }

        void write(List<InputRow> all, int first) {
            joined.write(all, first + rows.size() - joined.lead, back);
        }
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

        Joined(List<InputRow> found, int lead) {
            this.lead = lead;
            int n = lead + old.size();
            int skipped = found.size() - lead;
            allKeys = new int[n];
            allYaws = new float[n];
            all = new FastPlayer[n + 1];
            effects.addAll(found.subList(skipped, found.size()));
            effects.addAll(old);
            if (before == null) {
                before = origin.timeline(patches, spanFirst, MOST_FOUND);
                if (before == null) {
                    before = new FastWorld[MOST_FOUND + 1];
                    Arrays.fill(before, origin.world);
                }
            }
            worlds = new FastWorld[n + 1];
            for (int i = 0; i < lead; i++) worlds[i] = before[Math.min(MOST_FOUND, skipped + i)];
            System.arraycopy(timeline, 0, worlds, lead, old.size() + 1);
            FastPlayer p = origin.startPlayer();
            FastPlayer at = null;
            Movement189 movement = Movement189.on(before[0]);
            for (int i = 0; i < found.size(); i++) {
                InputRow row = found.get(i);
                effects(p, row);
                if (i == skipped) at = p.copy();
                if (i >= skipped) all[i - skipped] = p.copy();
                if (row.getYaw() != null) p.yaw = row.isYawLocked() ? row.getYaw() : p.yaw + row.getYaw();
                int key = pressed(row);
                if (i >= skipped) {
                    allKeys[i - skipped] = key;
                    allYaws[i - skipped] = p.yaw;
                }
                movement.world(before[Math.min(MOST_FOUND, i)]);
                movement.tick(p, key);
            }
            effects(p, old.get(0));
            came = p.copy();
            from = at == null ? came : at;
            System.arraycopy(keys, 0, allKeys, lead, old.size());
            System.arraycopy(yaws, 0, allYaws, lead, old.size());
            System.arraycopy(states, 0, all, lead, old.size() + 1);
        }

        RunReturn.Result solve(int least) {
            return RunReturn.back(worlds, from.copy(), allKeys, allYaws, all, lead, came, lead + least, lead + most);
        }

        boolean holds(RunReturn.Result back, Predicate<RouteProbe> goal) {
            FastPlayer p = from.copy();
            FastSimulator probe = new FastSimulator(Movement189.on(worlds[0]));
            Movement189 movement = Movement189.on(worlds[0]);
            for (int i = 0; i < allKeys.length; i++) {
                if (i == lead && lead > 0 && !goal.test(probe(probe, p))) return false;
                effects(p, effects.get(i));
                InputRow row = effects.get(i);
                if (i > back.ticks) {
                    if (row.getYaw() != null) p.yaw = row.isYawLocked() ? row.getYaw() : p.yaw + row.getYaw();
                } else {
                    float want = i < back.ticks ? back.yaws[i] : allYaws[i];
                    p.yaw = row.isYawLocked() ? want : p.yaw + turn(p.yaw, want);
                }
                movement.world(worlds[i]);
                movement.tick(p, i < back.ticks ? back.keys[i] : allKeys[i]);
                FastPlayer q = i + 1 == lead ? came : all[i + 1];
                if (p.onGround != q.onGround || Math.abs(p.posY - q.posY) > SAME_HEIGHT) return false;
            }
            return true;
        }

        String turns(RunReturn.Result back) {
            double now = 0.0;
            double was = 0.0;
            for (int i = 1; i <= Math.min(back.ticks, allYaws.length - 1); i++) {
                float yaw = i < back.ticks ? back.yaws[i] : allYaws[i];
                if (i != lead) was = Math.max(was, Math.abs(allYaws[i] - allYaws[i - 1]));
                now = Math.max(now, Math.abs(Math.IEEEremainder(yaw - back.yaws[i - 1], 360.0)));
            }
            return String.format(Locale.ROOT, " (largest turn %.0f, before %.0f)", now, was);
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
                    float turn = turn(facing, want);
                    row.setYaw(turn == 0.0F ? null : Float.valueOf(turn));
                    facing += turn;
                }
            }
            changed = back.ticks - lead + 1;
        }
    }

    private static float turn(float facing, float want) {
        float turn = (float) ((double) want - facing);
        return facing + turn == want ? turn : FacingTurn.to(facing, want);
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
