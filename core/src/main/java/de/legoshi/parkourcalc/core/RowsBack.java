package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.EvenTurns;
import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.Far;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

final class RowsBack {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.rowsBack"));
    private static final int MOST = 60;
    private static final int MOST_FOUND = 400;
    private static final int[] LEADS = {0, 12, 24, 40};
    private static final int[] MORE_LEADS = {0, 12, 24, 40, 6, 18, 32, 52};
    private static final int CHECKED = 1000;
    private static final int AGAIN = 6;
    private static final double CALM = 60.0;
    private static final double EVEN = 30.0;
    private static final long EVEN_NANOS = 300_000_000L;
    private static final long LOOK_NANOS = 250_000_000L;
    private static final long PATIENT_NANOS = 1_800_000_000L;
    private static final int EVEN_THREADS = 2;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final InputRow.Key[] STEPS = {InputRow.Key.W, InputRow.Key.A, InputRow.Key.S, InputRow.Key.D, InputRow.Key.SPRINT};
    private static final int[] BITS = {FastMovement.W, FastMovement.A, FastMovement.S, FastMovement.D, FastMovement.SPRINT};

    final float endYaw;
    private final List<InputRow> old;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] states;
    private final FastWorld[] after;
    private final int most;
    private FastRoute origin;
    private FastWorld[] before;
    private final RouteSearch.Patches patches;
    private final int spanFirst;
    private final RowsBack root;
    private int changed;
    private volatile String note = "";

    private RowsBack(FastRoute world, List<InputRow> old, FastWorld[] timeline, FastWorld[] after, RouteSearch.Patches patches, int spanFirst) {
        this.patches = patches;
        this.spanFirst = spanFirst;
        this.root = this;
        this.old = old;
        this.after = after;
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

    private RowsBack(RowsBack from, FastRoute origin, FastWorld[] before, FastWorld[] after) {
        root = from.root;
        endYaw = from.endYaw;
        old = from.old;
        keys = from.keys;
        yaws = from.yaws;
        states = from.states;
        most = from.most;
        spanFirst = from.spanFirst;
        patches = from.patches;
        this.origin = origin;
        this.before = before;
        this.after = after;
    }

    RowsBack pressed(FastRoute origin, FastWorld[] worlds, UnaryOperator<FastWorld[]> later) {
        FastWorld[] route = Arrays.copyOf(worlds, MOST_FOUND + 1);
        for (int i = worlds.length; i < route.length; i++) route[i] = worlds[worlds.length - 1];
        return new RowsBack(this, origin, route, later.apply(after));
    }

    static RowsBack of(MinecraftAccess mc, Simulator real, Checkpoint end, List<InputRow> rows, int spanFirst, int first, RouteSearch.Patches patches) {
        return of(mc, real, end, rows, spanFirst, first, patches, patches, patches);
    }

    static RowsBack of(MinecraftAccess mc, Simulator real, Checkpoint end, List<InputRow> rows, int spanFirst, int first,
                       RouteSearch.Patches patches, RouteSearch.Patches was, RouteSearch.Patches stays) {
        List<InputRow> old = later(rows, first);
        if (end == null) return null;
        return mc.runOnServerThread(() -> build(mc, FastRoute.Start.read(real, end), old, spanFirst, first, patches, was, stays,
                n -> region(real, end, old.subList(0, n), first, was)));
    }

    static Supplier<RowsBack> ask(MinecraftAccess mc, Simulator real, Checkpoint end, List<InputRow> rows, int spanFirst, int first,
                                  RouteSearch.Patches patches, RouteSearch.Patches was, RouteSearch.Patches stays,
                                  IntFunction<Vec3dCore> places) {
        if (end == null) return null;
        List<InputRow> old = later(rows, first);
        Vec3dCore[] at = new Vec3dCore[old.size()];
        for (int i = 0; i < at.length; i++) {
            at[i] = places.apply(first + i + 1);
            if (at[i] == null) return null;
        }
        FastRoute.Start start = mc.runOnServerThread(() -> FastRoute.Start.read(real, end));
        return () -> build(mc, start, old, spanFirst, first, patches, was, stays, n -> around(Arrays.asList(at).subList(0, n)));
    }

    private static List<InputRow> later(List<InputRow> rows, int first) {
        List<InputRow> old = new ArrayList<InputRow>();
        for (int i = first; i < rows.size() && old.size() < CHECKED; i++) {
            if (rows.get(i).isTeleportEnabled()) break;
            old.add(rows.get(i).copy());
        }
        return old;
    }

    private static RowsBack build(MinecraftAccess mc, FastRoute.Start start, List<InputRow> old, int spanFirst, int first,
                                  RouteSearch.Patches patches, RouteSearch.Patches was, RouteSearch.Patches stays, IntFunction<AABB> regions) {
        for (int n = old.size(); n >= 2; n = n > MOST ? Math.max(MOST, n / 2) : 0) {
            final int count = n;
            AABB region = regions.apply(n);
            FastRoute world = mc.runOnServerThread(() -> FastRoute.build(mc, start, region, was, first, count));
            if (world == null) continue;
            FastRoute later = was == stays ? world : mc.runOnServerThread(() -> FastRoute.build(mc, start, region, stays, first, count));
            if (later == null) continue;
            FastWorld[] timeline = worlds(world, was, first, n);
            FastWorld[] after = was == stays ? timeline : worlds(later, stays, first, n);
            return new RowsBack(world, old.subList(0, n), timeline, after, patches, spanFirst);
        }
        return null;
    }

    private static FastWorld[] worlds(FastRoute world, RouteSearch.Patches patches, int first, int count) {
        FastWorld[] out = world.timeline(patches, first, count);
        if (out == null) {
            out = new FastWorld[count + 1];
            Arrays.fill(out, world.world);
        }
        return out;
    }

    private static AABB region(Simulator real, Checkpoint end, List<InputRow> old, int first, RouteSearch.Patches patches) {
        List<Vec3dCore> places = new ArrayList<Vec3dCore>();
        try {
            real.restoreCheckpoint(end);
            for (int i = 0; i < old.size(); i++) {
                real.setBlockPatches(patches.at(first + i));
                real.applyInput(old.get(i));
                real.tick();
                places.add(real.getCurrentPosition());
            }
        } finally {
            real.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
        return around(places);
    }

    private static AABB around(List<Vec3dCore> places) {
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (Vec3dCore at : places) {
            double[] p = {at.x, at.y, at.z};
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], p[a]);
                hi[a] = Math.max(hi[a], p[a]);
            }
        }
        return new AABB(new Vec3dCore(lo[0], lo[1], lo[2]), new Vec3dCore(hi[0], hi[1], hi[2]));
    }

    void restore(List<InputRow> rows, int first) {
        putOld(rows, first);
        changed = 0;
    }

    void putOld(List<InputRow> rows, int first) {
        for (int i = 0; i < Math.min(Math.max(1, changed), old.size()); i++) {
            InputRow row = rows.get(first + i);
            row.setYaw(old.get(i).getYaw());
            for (InputRow.Key k : STEPS) row.setKeyActive(k, old.get(i).isKeyActive(k));
        }
    }

    static int touched() {
        return MOST + 1;
    }

    void start(FastRoute fast) {
        if (origin == fast) return;
        origin = fast;
        before = null;
    }

    Fit fit(List<List<InputRow>> choices, Predicate<RouteProbe> goal, BooleanSupplier stopped) {
        return fit(choices, goal, stopped, () -> false);
    }

    Fit fit(List<List<InputRow>> choices, Predicate<RouteProbe> goal, BooleanSupplier stopped, BooleanSupplier patient) {
        long began = System.nanoTime();
        StringBuilder tried = new StringBuilder();
        Fit out = null;
        for (int i = 0; i < choices.size() && out == null; i++) {
            List<InputRow> found = choices.get(i);
            if (found.isEmpty()) continue;
            tried.append(i == 0 ? "" : " / ");
            out = fit(found, goal, stopped, began + PATIENT_NANOS, patient, tried);
        }
        note = String.format(Locale.ROOT, "back %s, %.0f ms", tried, (System.nanoTime() - began) / 1.0e6);
        return out;
    }

    private Fit fit(List<InputRow> found, Predicate<RouteProbe> goal, BooleanSupplier stopped, long latest, BooleanSupplier patient,
                    StringBuilder tried) {
        Fit best = null;
        Set<Integer> seen = new HashSet<Integer>();
        long until = System.nanoTime() + LOOK_NANOS;
        BooleanSupplier late = () -> stopped.getAsBoolean()
                || System.nanoTime() > until + LOOK_NANOS && (System.nanoTime() > latest || !patient.getAsBoolean());
        for (int lead : patient.getAsBoolean() ? MORE_LEADS : LEADS) {
            int k = Math.min(lead, found.size());
            if (late.getAsBoolean() || best != null && System.nanoTime() > until) break;
            if (!seen.add(k)) continue;
            Joined joined = new Joined(found, k);
            if (k == 0) tried.append(String.format(Locale.ROOT, "off %.3f", Far.of(joined.came.posX - states[0].posX, joined.came.posZ - states[0].posZ)));
            int least = 1;
            for (int again = 0; again < AGAIN && least <= most && !late.getAsBoolean(); again++) {
                RunReturn.Result back = joined.solve(least, late);
                if (back.keys == null) break;
                least = back.ticks - k + 1 + 2 * again;
                if (!joined.holds(back, goal)) continue;
                Fit fit = new Fit(found, joined, back);
                if (best == null || fit.turn < best.turn) best = fit;
                if (best.calm()) break;
            }
            if (best != null && best.calm()) break;
        }
        double rough = best == null ? 0.0 : best.turn;
        if (best != null && rough > EVEN) best = best.joined.even(best, goal, stopped);
        tried.append(best == null ? ", none" : String.format(Locale.ROOT, ", lead %d in %d (largest turn %.0f, %.0f, before %.0f)", best.joined.lead, best.ticksAfter(), rough, best.turn, best.joined.was));
        return best;
    }

    final class Fit {
        final List<InputRow> rows;
        private final Joined joined;
        private final RunReturn.Result back;
        private final double turn;

        private Fit(List<InputRow> rows, Joined joined, RunReturn.Result back) {
            this.rows = rows;
            this.joined = joined;
            this.back = back;
            this.turn = joined.largest(back.yaws, back.ticks);
        }

        boolean calm() {
            return turn <= CALM;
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
        private final double was;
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
            System.arraycopy(after, 0, worlds, lead, old.size() + 1);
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
            double most = 0.0;
            for (int i = 1; i < Math.min(allYaws.length, lead + RowsBack.this.most); i++) {
                if (i != lead) most = Math.max(most, Math.abs(Math.IEEEremainder(allYaws[i] - allYaws[i - 1], 360.0)));
            }
            was = most;
        }

        RunReturn.Result solve(int least, BooleanSupplier late) {
            return RunReturn.back(worlds, from.copy(), allKeys, allYaws, all, lead, came, lead + least, lead + most, late);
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

        Fit even(Fit rough, Predicate<RouteProbe> goal, BooleanSupplier stopped) {
            int n = rough.back.ticks;
            EvenTurns.Result out = EvenTurns.calm(Arrays.copyOf(worlds, n), from.copy(), rough.back.keys, rough.back.yaws, null, EVEN_NANOS, EVEN_THREADS, stopped);
            if (!out.calmer) return rough;
            RunReturn.Result back = new RunReturn.Result();
            back.keys = out.keys;
            back.yaws = out.yaws;
            back.ticks = n;
            Fit fit = new Fit(rough.rows, this, back);
            return fit.turn < rough.turn && holds(back, goal) ? fit : rough;
        }

        double largest(float[] turned, int ticks) {
            double out = 0.0;
            for (int i = 1; i <= Math.min(ticks, allYaws.length - 1); i++) {
                double yaw = i < ticks ? turned[i] : allYaws[i];
                out = Math.max(out, Math.abs(Math.IEEEremainder(yaw - turned[i - 1], 360.0)));
            }
            return out;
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
            root.changed = back.ticks - lead + 1;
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
