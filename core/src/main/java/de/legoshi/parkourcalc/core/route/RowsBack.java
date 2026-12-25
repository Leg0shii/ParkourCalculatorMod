package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RowsReturn;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalmed;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class RowsBack {

    static final int MOST = 60;
    private static final int[] LEADS = {0, 12, 24, 40};
    private static final int[] MORE_LEADS = {0, 12, 24, 40, 6, 18, 32, 52};
    private static final int AGAIN = 6;
    private static final double CALM = 60.0;
    private static final double EVEN = 30.0;
    private static final long EVEN_NANOS = 300_000_000L;
    private static final long LOOK_NANOS = 250_000_000L;
    private static final long PATIENT_NANOS = 1_800_000_000L;
    private static final double SAME_HEIGHT = 1.0e-6;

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
                if (fit.turn > EVEN) fit = even(fit, back, late);
                if (best == null || fit.turn < best.turn) best = fit;
                if (best.calm()) break;
            }
            return best;
        }

        private Fit even(Fit rough, RowsReturn.Result back, BooleanSupplier late) {
            Fit[] best = {rough};
            RouteCalmed.even(Arrays.copyOf(worlds, back.ticks), start.copy(), back.keys, back.yaws, EVEN_NANOS, late, (newKeys, newYaws) -> {
                Fit fit = written(newKeys, newYaws, back.ticks);
                if (fit == null || fit.turn >= best[0].turn) return false;
                best[0] = fit;
                return true;
            });
            return best[0];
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
            for (int i = 1; i < played.states.length; i++) {
                FastPlayer q = i == lead ? came : states[i];
                if (played.states[i].onGround != q.onGround || Math.abs(played.states[i].posY - q.posY) > SAME_HEIGHT) return null;
            }
            List<InputRow> route = new ArrayList<InputRow>(rows.subList(0, skipped));
            route.addAll(all.subList(0, lead));
            return new Fit(route, all.subList(lead, Math.min(all.size(), ticks + 1)), largest);
        }
    }
}
