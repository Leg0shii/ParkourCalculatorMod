package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer.Path;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RowsReturn;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalmed;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class RowsBack {

    static final int MOST = 60;
    private static final int[] LEADS = {0, 12, 24, 40};
    private static final int[] MORE_LEADS = {0, 12, 24, 40, 6, 18, 32, 52};
    private static final int AGAIN = 6;
    private static final double CALM = 60.0;
    private static final long LOOK_NANOS = 250_000_000L;
    private static final long PATIENT_NANOS = 1_800_000_000L;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final double NEAR = 1.0e-3;
    private static final int[] WINDOWS = {10, 20, 35};
    private static final int[] ROOMS = {0, 15};
    private static final double CLEARLY = 0.6;

    private final RouteAsk ask;
    private final RouteGoal goal;
    private final FastPlayer from;
    private final Played old;
    private final int most;

    RowsBack(RouteAsk ask, RouteGoal goal, FastPlayer from, FastWorld[] now) {
        this.ask = ask;
        this.goal = goal;
        this.from = from;
        old = RouteRows.play(ask.later, ask.end.player(now[0], null), now);
        int room = 0;
        while (room < Math.min(MOST, ask.later.size()) && ask.later.get(room).sameEffects(ask.later.get(0)) && !RouteRows.clicks(ask.later.get(room))) room++;
        most = room;
    }

    List<InputRow> behind() {
        return ask.later.subList(0, most);
    }

    List<InputRow> turned(Played route) {
        InputRow next = ask.later.get(0).copy();
        double shift = (double) ask.end.yaw - route.end().yaw;
        if (shift != 0.0 && !next.isYawLocked()) next.setYaw((float) ((next.getYaw() == null ? 0.0 : next.getYaw()) + shift));
        List<InputRow> after = new ArrayList<InputRow>();
        after.add(next);
        return after;
    }

    boolean lands(Played route, FastWorld[] later) {
        List<InputRow> rows = RouteRows.copies(ask.later);
        rows.set(0, turned(route).get(0));
        FastPlayer from = route.end().copy();
        RouteRows.affect(from, rows.get(0));
        Played now = RouteRows.play(rows, from, later);
        for (int i = 1; i < now.states.length; i++) {
            if (now.states[i].onGround != old.states[i].onGround) return false;
        }
        return true;
    }

    Fit fit(List<InputRow> rows, Played route, FastWorld[] before, FastWorld[] later, boolean patient, BooleanSupplier stopped) {
        long began = System.nanoTime();
        BooleanSupplier late = () -> stopped.getAsBoolean() || System.nanoTime() - began > (patient ? PATIENT_NANOS : 2L * LOOK_NANOS);
        Fit best = null;
        int tried = -1;
        for (int wanted : patient ? MORE_LEADS : LEADS) {
            int lead = Math.min(wanted, rows.size());
            if (late.getAsBoolean() || best != null && (best.calm() || System.nanoTime() - began > LOOK_NANOS)) break;
            if (lead == tried) continue;
            tried = lead;
            Fit fit = new Joined(rows, route, before, later, lead).fit(late);
            if (fit != null && (best == null || fit.turn < best.turn)) best = fit;
        }
        return best;
    }

    interface Calmer {
        void calm(RouteEngine.Task task, Path way, RouteEngine.Found found);
    }

    void calm(Fit fit, RouteEngine.Task task, float turnBefore, FastWorld[] later, Calmer calmer, Predicate<Fit> found) {
        int n = fit.route.size();
        FastWorld[] before = task.worlds == null ? new FastWorld[]{task.world} : task.worlds;
        Joined whole = new Joined(fit.route, RouteRows.play(fit.route, from, before), before, later, n);
        Played now = whole(fit, whole.worlds);
        Path all = new Path(now.keys, now.yaws, turnBefore, n, goal.region());
        double[] best = {RouteCalmed.worth(task, all)};
        for (int room : ROOMS) {
            int rest = Math.min(most, Math.max(1, fit.ticks()) + room);
            double bar = room == 0 ? 1.0 : CLEARLY;
            double tight = best[0];
            RouteEngine.Task on = task.to(new Spot(old.states[rest]), whole.worlds, from, () -> 0, () -> false);
            calmer.calm(on, new Path(Arrays.copyOf(now.keys, n + rest), Arrays.copyOf(now.yaws, n + rest), turnBefore, n, goal.region()), (keys, yaws) -> {
                Fit next = whole.closed(keys, yaws, task::over);
                if (next == null) return false;
                Played then = whole(next, whole.worlds);
                double worth = RouteCalmed.worth(task, all.with(then.keys, then.yaws));
                if (worth >= Math.min(best[0], bar * tight) || !found.test(next)) return false;
                best[0] = worth;
                return true;
            });
        }
    }

    private Played whole(Fit fit, FastWorld[] worlds) {
        List<InputRow> rows = new ArrayList<InputRow>(fit.route);
        rows.addAll(fit.after);
        rows.addAll(ask.later.subList(fit.after.size(), Math.max(fit.after.size(), most)));
        return RouteRows.play(rows, from, worlds);
    }

    private static final class Spot implements RouteGoal {
        private final FastPlayer p;

        private Spot(FastPlayer p) {
            this.p = p;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround == p.onGround && Math.abs(probe.position.x - p.posX) <= NEAR && Math.abs(probe.position.z - p.posZ) <= NEAR;
        }

        @Override
        public AABB region() {
            return new AABB(new Vec3dCore(p.posX - NEAR, p.posY, p.posZ - NEAR), new Vec3dCore(p.posX + NEAR, p.posY, p.posZ + NEAR));
        }
    }

    static final class Fit {
        final List<InputRow> route;
        final List<InputRow> after;
        final double turn;

        private Fit(List<InputRow> route, List<InputRow> after, double turn) {
            this.route = route;
            this.after = after;
            this.turn = turn;
        }

        boolean calm() {
            return turn <= CALM;
        }

        int ticks() {
            return after.size() - 1;
        }
    }

    private final class Joined {
        private final int lead;
        private final int skipped;
        private final List<InputRow> rows;
        private final int[] keys;
        private final float[] yaws;
        private final FastPlayer[] states;
        private final FastWorld[] worlds;
        private final FastPlayer start;
        private final FastPlayer came;

        Joined(List<InputRow> found, Played route, FastWorld[] before, FastWorld[] later, int lead) {
            this.lead = lead;
            skipped = found.size() - lead;
            rows = new ArrayList<InputRow>(found);
            rows.addAll(ask.later);
            keys = Arrays.copyOf(Arrays.copyOfRange(route.keys, skipped, found.size()), lead + old.keys.length);
            System.arraycopy(old.keys, 0, keys, lead, old.keys.length);
            yaws = Arrays.copyOf(Arrays.copyOfRange(route.yaws, skipped, found.size()), lead + old.yaws.length);
            System.arraycopy(old.yaws, 0, yaws, lead, old.yaws.length);
            states = Arrays.copyOf(Arrays.copyOfRange(route.states, skipped, found.size()), lead + old.states.length);
            System.arraycopy(old.states, 0, states, lead, old.states.length);
            worlds = new FastWorld[states.length];
            for (int i = 0; i < worlds.length; i++) {
                worlds[i] = i < lead ? before[Math.min(before.length - 1, skipped + i)] : later[Math.min(later.length - 1, i - lead)];
            }
            came = route.end().copy();
            RouteRows.affect(came, ask.later.get(0));
            start = lead == 0 ? came : route.states[skipped];
        }

        Fit fit(BooleanSupplier late) {
            Fit best = null;
            int least = 1;
            for (int again = 0; again < AGAIN && least <= most && !late.getAsBoolean(); again++) {
                RowsReturn.Result back = RowsReturn.back(worlds, start.copy(), keys, yaws, states, lead, came, lead + least, lead + most, late);
                if (back.keys == null) break;
                least = back.ticks - lead + 1 + 2 * again;
                Fit fit = written(back.keys, back.yaws, back.ticks);
                if (fit == null) continue;
                if (best == null || fit.turn < best.turn) best = fit;
                if (best.calm()) break;
            }
            return best;
        }

        private Fit closed(int[] newKeys, float[] newYaws, BooleanSupplier late) {
            int n = newKeys.length;
            int[] allKeys = keys.clone();
            float[] allYaws = yaws.clone();
            FastPlayer[] all = states.clone();
            System.arraycopy(newKeys, 0, allKeys, 0, n);
            System.arraycopy(newYaws, 0, allYaws, 0, n);
            FastPlayer p = start.copy();
            Movement189 movement = Movement189.on(worlds[0]);
            for (int i = 0; i < n; i++) {
                all[i] = p.copy();
                p.yaw = newYaws[i];
                movement.world(worlds[i]);
                movement.tick(p, newKeys[i]);
            }
            for (int window : WINDOWS) {
                int s = Math.max(0, n - window);
                RowsReturn.Result back = RowsReturn.back(Arrays.copyOfRange(worlds, s, worlds.length), s == n ? p.copy() : all[s].copy(), Arrays.copyOfRange(allKeys, s, allKeys.length),
                        Arrays.copyOfRange(allYaws, s, allYaws.length), Arrays.copyOfRange(all, s, all.length), n - s, p, n - s, lead + most - s, late);
                if (back.keys == null) continue;
                System.arraycopy(back.keys, 0, allKeys, s, back.ticks);
                System.arraycopy(back.yaws, 0, allYaws, s, back.ticks);
                Fit fit = written(allKeys, allYaws, s + back.ticks);
                if (fit != null) return fit;
                System.arraycopy(newKeys, 0, allKeys, 0, n);
                System.arraycopy(newYaws, 0, allYaws, 0, n);
            }
            return written(newKeys, newYaws, n);
        }

        private Fit written(int[] newKeys, float[] newYaws, int ticks) {
            List<InputRow> all = RouteRows.copies(rows.subList(skipped, rows.size()));
            float facing = start.yaw;
            double largest = 0.0;
            for (int i = 0; i <= Math.min(ticks, keys.length - 1); i++) {
                InputRow row = all.get(i);
                if (i < ticks) RouteRows.press(row, newKeys[i]);
                float want = i < ticks ? newYaws[i] : yaws[i];
                float turn = RouteRows.turn(facing, want);
                if (i > 0) largest = Math.max(largest, Math.abs(Math.IEEEremainder(turn, 360.0)));
                row.setYaw(row.isYawLocked() ? Float.valueOf(want) : turn == 0.0F ? null : Float.valueOf(turn));
                facing = row.isYawLocked() ? want : facing + turn;
            }
            Played played = RouteRows.play(all, start, worlds);
            if (lead > 0 && !goal.reached(played.probe(lead, worlds[0]))) return null;
            for (int i = lead + 1; i < played.states.length; i++) {
                if (played.states[i].onGround != states[i].onGround || Math.abs(played.states[i].posY - states[i].posY) > SAME_HEIGHT) return null;
            }
            List<InputRow> route = new ArrayList<InputRow>(rows.subList(0, skipped));
            route.addAll(all.subList(0, lead));
            return new Fit(route, all.subList(lead, Math.min(all.size(), ticks + 1)), largest);
        }
    }
}
