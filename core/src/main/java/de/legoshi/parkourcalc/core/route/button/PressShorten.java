package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.button.PressWay.Press;
import de.legoshi.parkourcalc.core.route.goal.NearGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.RouteHops;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RowsReturn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class PressShorten {

    private static final double SPAN_TICKS = 12.0;
    private static final double SPAN_NANOS = 1.0e8;
    private static final long SPAN_MOST_NANOS = 1_500_000_000L;
    private static final long STAYS_MOST_NANOS = 10_000_000_000L;
    private static final double SAME_HEIGHT = 1.0e-9;
    private static final int[] SHIFTS = {1, 4, 8};
    private static final double[] NEAR = {0.4, 0.1};
    private static final int CLICKS = 8;
    private static final double SOONER = 5.0;
    private static final double LATER = 60.0;
    private static final double APART = 0.03;
    private static final int WIDTH = 3;

    private final RouteEngine.Task task;
    private final PressWay start;
    private final Supplier<PressWay> best;
    private final Predicate<PressWay> found;
    private final Map<List<Object>, Integer> tried = new HashMap<List<Object>, Integer>();
    private Rows rows;

    PressShorten(RouteEngine.Task task, PressWay start, Supplier<PressWay> best, Predicate<PressWay> found) {
        this.task = task;
        this.start = start;
        this.best = best;
        this.found = found;
    }

    private final class Rows {
        private final PressWay way;
        private final int size;
        private final FastPlayer[] states;

        private Rows(PressWay way) {
            this.way = way;
            size = way.keys.length;
            states = PressLook.play(way.over(start.worlds, 0), start.player, way.keys, way.yaws);
        }

        private List<Integer> joints() {
            List<Integer> out = new ArrayList<Integer>(Arrays.asList(0));
            for (int t = 1; t < size; t++) {
                if (states[t].onGround && !states[t - 1].onGround) {
                    out.add(t);
                }
            }
            out.add(size);
            return out;
        }

        private List<Object> name(int from, int to) {
            FastPlayer p = states[from];
            FastPlayer q = states[to];
            List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(to - from, to == size, p.posX, p.posY, p.posZ, p.motionX, p.motionZ, q.posX, q.posY, q.posZ, q.motionX, q.motionZ));
            way.done.forEach(press -> out.add(press.click - from));
            return out;
        }

        private RouteGoal goal(int to, double near) {
            return to == size ? task.goal : new NearGoal(states[to].posX, states[to].posY, states[to].posZ, near);
        }

        private List<Press> presses(int from, int to) {
            List<Press> out = new ArrayList<Press>(way.done);
            out.removeIf(press -> press.click < from || press.click >= to);
            return out;
        }
    }

    private PressWay cut(PressWay way, int row) {
        PressWay out = start;
        for (Press press : way.done) {
            int from = out.keys.length;
            if (press.click < row) {
                out = out.press(press.blocks, press.click - from, Arrays.copyOfRange(way.keys, from, press.click + 1), Arrays.copyOfRange(way.yaws, from, press.click + 1), press.pitch);
            }
        }
        return out.walk(Arrays.copyOfRange(way.keys, out.keys.length, row), Arrays.copyOfRange(way.yaws, out.keys.length, row));
    }

    private static final class Span {
        private final Rows rows;
        private final PressWay before;
        private final int from;
        private final int to;
        private final long nanos;
        private final int shift;
        private final double near;
        private final List<PressWay> next = new ArrayList<PressWay>();
        private boolean taken;

        private Span(Rows rows, PressWay before, int from, int to, long nanos, int shift, double near) {
            this.rows = rows;
            this.before = before;
            this.from = from;
            this.to = to;
            this.nanos = nanos;
            this.shift = shift;
            this.near = near;
        }
    }

    void work(boolean stays, BooleanSupplier over) {
        while (!over.getAsBoolean()) {
            Span span = next(stays ? STAYS_MOST_NANOS : SPAN_MOST_NANOS);
            if (span == null) {
                return;
            }
            shorten(span, over);
            follow(span, span.nanos / (double) (span.to - span.from) / (span.to - span.from), WIDTH, over);
        }
    }

    private void follow(Span span, double each, int width, BooleanSupplier over) {
        int joint = span.rows.joints().stream().filter(row -> row > span.to + 1).findFirst().orElse(0);
        for (PressWay way : joint == 0 || span.taken ? Collections.<PressWay>emptyList() : span.next.subList(0, Math.min(width, span.next.size()))) {
            Span to = new Span(span.rows, way, span.to, joint, (long) (each * (joint - span.to) * (joint - span.to)), 0, span.near);
            shorten(to, over);
            follow(to, each, Math.max(1, width - 1), over);
            span.taken |= to.taken;
            if (span.taken || over.getAsBoolean()) {
                return;
            }
        }
    }

    private synchronized Span next(long most) {
        PressWay way = best.get();
        rows = rows != null && rows.way == way ? rows : new Rows(way);
        List<Integer> joints = rows.joints();
        int[] at = null;
        long least = most;
        for (int from : joints) {
            for (int to : joints) {
                double size = (to - from) / SPAN_TICKS;
                long nanos = (long) (SPAN_NANOS * size * size) << 2 * tried.getOrDefault(rows.name(from, to), 0);
                if (to - from >= 2 && nanos < least) {
                    least = nanos;
                    at = new int[]{from, to};
                }
            }
        }
        if (at == null) {
            return null;
        }
        int times = tried.merge(rows.name(at[0], at[1]), 1, Integer::sum);
        return new Span(rows, cut(way, at[0]), at[0], at[1], least, SHIFTS[times % SHIFTS.length], NEAR[times % NEAR.length]);
    }

    private void shorten(Span span, BooleanSupplier over) {
        Rows rows = span.rows;
        int at = span.before.keys.length;
        long until = System.nanoTime() + span.nanos;
        List<Press> ahead = rows.presses(span.from, rows.size);
        FastWorld[] worlds = assumed(span.before, ahead, span.from - at + span.shift);
        RouteEngine.Task part = task.to(rows.goal(span.to, span.near), worlds, span.before.player, () -> span.to - at, () -> over.getAsBoolean() || System.nanoTime() > until);
        int pressed = span.before.done.stream().mapToInt(press -> press.click + 1).max().orElse(0);
        PressWay base = cut(span.before, pressed);
        new RouteHops().search(part, (keys, yaws) -> {
            int saved = span.to - at - keys.length;
            int[] allKeys = Arrays.copyOfRange(span.before.keys, pressed, at + keys.length);
            float[] allYaws = Arrays.copyOfRange(span.before.yaws, pressed, at + keys.length);
            System.arraycopy(keys, 0, allKeys, at - pressed, keys.length);
            System.arraycopy(yaws, 0, allYaws, at - pressed, keys.length);
            boolean takes = saved > 0 && place(base, ahead, span.to, allKeys, allYaws, saved, way -> joins(span, way));
            span.taken |= takes;
            return takes;
        });
    }

    private boolean joins(Span span, PressWay way) {
        Rows rows = span.rows;
        if (!way.clear || !GoalReach.of(rows.goal(span.to, span.near)).reached(way.player)) {
            return false;
        }
        if (span.to == rows.size) {
            return found.test(way);
        }
        return same(way.player, rows.states[span.to]) && steersBack(span, way) || later(span, way);
    }

    private static boolean later(Span span, PressWay way) {
        if (span.next.stream().noneMatch(other -> other.keys.length <= way.keys.length && apart(other.player, way.player) < APART)) {
            span.next.add(way);
            span.next.sort(Comparator.comparingInt(other -> other.keys.length));
        }
        return false;
    }

    private static double apart(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posX - q.posX) + Math.abs(p.posZ - q.posZ) + Math.abs(p.motionX - q.motionX) + Math.abs(p.motionZ - q.motionZ);
    }

    private boolean steersBack(Span span, PressWay way) {
        Rows rows = span.rows;
        List<Press> ahead = rows.presses(span.to, rows.size);
        int saved = span.to - way.keys.length;
        int[] keys = Arrays.copyOfRange(rows.way.keys, span.to, rows.size);
        float[] yaws = back(assumed(way, ahead, saved), way.player, keys, Arrays.copyOfRange(rows.way.yaws, span.to, rows.size), Arrays.copyOfRange(rows.states, span.to, rows.size + 1));
        return yaws != null && place(way, ahead, rows.size, keys, yaws, saved, whole -> whole.clear && GoalReach.of(task.goal).reached(whole.player) && found.test(whole));
    }

    private static float[] back(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, FastPlayer[] states) {
        RowsReturn.Result back = keys.length == 0 ? new RowsReturn.Result() : RowsReturn.back(worlds, from, keys, yaws, states, 1, keys.length);
        if (back.keys == null) {
            return keys.length == 0 ? yaws : null;
        }
        float[] out = yaws.clone();
        System.arraycopy(back.yaws, 0, out, 0, back.ticks);
        return out;
    }

    private static boolean same(FastPlayer p, FastPlayer q) {
        return p.onGround == q.onGround && p.inWater == q.inWater && Math.abs(p.posY - q.posY) < SAME_HEIGHT && Math.abs(p.motionY - q.motionY) < SAME_HEIGHT;
    }

    private boolean place(PressWay from, List<Press> ahead, int until, int[] keys, float[] yaws, int saved, Predicate<PressWay> takes) {
        if (ahead.isEmpty() || ahead.get(0).click >= until) {
            return takes.test(from.walk(keys, yaws));
        }
        Press press = ahead.get(0);
        List<Press> rest = ahead.subList(1, ahead.size());
        FastWorld[] worlds = assumed(from, ahead, saved);
        List<PressLook.Start> starts = PressLook.along(from.worlds, worlds, press.blocks, from.player, keys, yaws, 1, keys.length - 1);
        starts.removeIf(look -> from.keys.length + look.click <= from.free(press.blocks.button) || !press.finds(from.worlds[look.click - 1]));
        int wanted = wanted(from, press, saved) - from.keys.length;
        starts.sort(Comparator.comparingDouble(look -> look.loss + (look.click > wanted ? LATER : SOONER) * Math.abs(look.click - wanted)));
        for (PressLook.Start look : starts.subList(0, Math.min(CLICKS, starts.size()))) {
            PressWay next = from.press(press.blocks, look.click, look.keys, look.yaws);
            int click = look.click + 1;
            int[] keysAfter = Arrays.copyOfRange(keys, click, keys.length);
            float[] yawsAfter = Arrays.copyOfRange(yaws, click, yaws.length);
            if (look.loss > 0.0) {
                FastPlayer[] states = PressLook.play(worlds, from.player, keys, yaws);
                yawsAfter = back(assumed(next, rest, saved), next.player, keysAfter, yawsAfter, Arrays.copyOfRange(states, click, states.length));
            }
            if (yawsAfter != null && place(next, rest, until, keysAfter, yawsAfter, saved, takes)) {
                return true;
            }
        }
        return false;
    }

    private static int wanted(PressWay way, Press press, int saved) {
        return Math.max(press.click - saved, way.free(press.blocks.button) + 1);
    }

    private static FastWorld[] assumed(PressWay way, List<Press> ahead, int saved) {
        FastWorld[] out = way.worlds;
        for (Press press : ahead) {
            out = press.blocks.timeline(out, wanted(way, press, saved) - way.keys.length);
        }
        return out;
    }
}
