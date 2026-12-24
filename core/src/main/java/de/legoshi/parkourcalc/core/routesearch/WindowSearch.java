package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class WindowSearch {

    private static final double MARGIN = 2.0e-5;
    private static final int STARTS = 10;
    private static final int ROUNDS = 40;
    private static final int CLIMB_ROUNDS = 120;
    private static final int RELAX_ROUNDS = 25;
    private static final double RELAX_REJECT = 0.003;
    private static final int REJECTS = 6;
    private static final int SPREAD = 2;
    private static final int MOST_CHANGES = 5;
    private static final int MOST_LESS = 4;
    private static final double START_NOISE = 25.0;
    private static final double CLIMB_NOISE = 0.2;
    private static final int TRACK_STEPS = 12;
    private static final double TRACK_TURN = 15.0;
    static final double[] CIRCLE = circle();

    private final FastPlayer[] trace;
    private final int[] keys;
    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;
    private final WindowDescent descent;
    private final WindowDescent.Replay replay;
    private WindowPlan plan;
    private final double[] headings;
    private final double[] targetCenter;
    private final BooleanSupplier spent;
    private int schedules;
    private boolean untracked;
    private double closest = Double.MAX_VALUE;

    WindowSearch(FastPlayer[] trace, int[] keys, float[] yaws, WindowScene.Timeline timeline, WindowRows.Target target,
                 WindowDescent.Replay replay, final BooleanSupplier spent) {
        this.trace = trace;
        this.keys = keys;
        this.spent = spent;
        this.scene = new WindowScene(timeline, trace);
        this.rollout = new WindowRollout(trace[0], scene);
        this.rows = new WindowRows(scene, rollout, target);
        this.replay = replay;
        this.descent = new WindowDescent(rollout, rows, replay, spent);
        this.plan = scene.read(trace, keys);
        this.headings = headings(yaws);
        double[] rect = target.rects.get(0);
        this.targetCenter = new double[]{(rect[0] + rect[1]) / 2.0, (rect[2] + rect[3]) / 2.0};
    }

    long ticks() {
        return rollout.ticks;
    }

    long work() {
        return rollout.ticks + descent.math.work();
    }

    String note() {
        return plan.text() + (plan.covered() ? "" : " uncovered" + plan.gap) + (untracked ? " untracked" : "") + " " + schedules + " schedules"
                + (closest < Double.MAX_VALUE ? String.format(java.util.Locale.ROOT, " miss %.4f", closest) : "");
    }

    boolean run() {
        if (!plan.covered()) {
            return false;
        }
        if (!plan.hasLadder()) {
            return shorten();
        }
        WindowPlan timed = plan;
        if (!plan.contact(plan.size() - 1).endsAtGrab) {
            plan = timed.enteringFreely();
            boolean found = climb();
            plan = timed;
            if (found) {
                return true;
            }
        }
        return climb();
    }

    private double[] headings(float[] yaws) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < keys.length; i++) {
            int forward = side(keys[i], FastMovement.W, FastMovement.S);
            int right = side(keys[i], FastMovement.D, FastMovement.A);
            out[i] = forward != 0 || right != 0 ? yaws[i] + Angles.deg(Math.atan2(right, forward))
                    : drift(trace[i], trace[i + 1]);
        }
        return out;
    }

    private static int side(int keys, int positive, int negative) {
        return ((keys & positive) != 0 ? 1 : 0) - ((keys & negative) != 0 ? 1 : 0);
    }

    private static double drift(FastPlayer a, FastPlayer b) {
        double dx = b.posX - a.posX;
        double dz = b.posZ - a.posZ;
        double x = dx - (Math.abs(a.motionX) < 0.005 ? 0.0 : a.motionX);
        double z = dz - (Math.abs(a.motionZ) < 0.005 ? 0.0 : a.motionZ);
        return Far.of(x, z) < 1.0e-3 ? Angles.deg(Math.atan2(-dx, dz)) : Angles.deg(Math.atan2(-x, z));
    }

    private static double[] circle() {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < out.length; i++) {
            out[i] = 90.0 * (i % 4);
        }
        return out;
    }

    private int plannedTicks(WindowPlan p) {
        return descent.play(p, CIRCLE) ? rollout.length : -1;
    }

    private boolean shorten() {
        int planned = plannedTicks(plan);
        if (planned < 0) {
            return false;
        }
        List<WindowRollout.Phase> phases = rollout.phases();
        rows.margin = MARGIN;
        for (WindowPlan candidate : shorterPlans(planned)) {
            if (spent.getAsBoolean()) {
                return false;
            }
            schedules++;
            if (trySchedule(candidate, phases, planned)) {
                return true;
            }
        }
        return false;
    }

    private boolean trySchedule(WindowPlan candidate, List<WindowRollout.Phase> phases, int planned) {
        int ticks = plannedTicks(candidate);
        if (ticks < 0 || ticks >= planned) {
            return false;
        }
        List<WindowRollout.Phase> shifted = rollout.phases();
        int rejected = 0;
        for (int start = 0; start < STARTS && !spent.getAsBoolean(); start++) {
            double[] from = start % 3 == 2 ? null : warped(headings, phases, shifted);
            if (from == null) {
                from = straight(candidate, shifted);
            }
            if (start >= 1) {
                if (start > 2) {
                    disturb(from, ticks, START_NOISE, start);
                }
                from = descent.relax(candidate, from, RELAX_ROUNDS);
                if (from == null) {
                    continue;
                }
                if (descent.relaxedMiss > RELAX_REJECT) {
                    if (++rejected >= REJECTS) {
                        return false;
                    }
                    continue;
                }
            }
            if (descent.solve(candidate, from, ROUNDS) && replay.gained()) {
                return true;
            }
            if (!descent.impossible) {
                closest = Math.min(closest, descent.worst);
            }
        }
        return false;
    }

    private static void disturb(double[] headings, int ticks, double size, int seed) {
        disturb(headings, 0, ticks, 0.8, size, new Random(seed * 31L));
    }

    static void disturb(double[] headings, int from, int to, double keep, double size, Random random) {
        double drift = 0.0;
        for (int j = from; j < to; j++) {
            drift = keep * drift + random.nextGaussian() * size;
            headings[j] += drift;
        }
    }

    private List<WindowPlan> shorterPlans(int planned) {
        List<WindowPlan> out = new ArrayList<WindowPlan>();
        addShifts(plan, planned, -1, out);
        for (int j = plan.startsOnGround ? 1 : 0; j < plan.size() - 1; j++) {
            for (WindowContact.Ceiling ceiling : ceilingChoices(plan.contact(j), plan.contact(j + 1))) {
                WindowPlan fewer = plan.without(j, ceiling);
                int ticks = plannedTicks(fewer);
                for (int less = 1; ticks >= 0 && less <= MOST_LESS; less++) {
                    addShifts(fewer, ticks, planned - less - ticks, out);
                }
            }
        }
        return out;
    }

    private static List<WindowContact.Ceiling> ceilingChoices(WindowContact removed, WindowContact next) {
        List<WindowContact.Ceiling> out = new ArrayList<WindowContact.Ceiling>();
        out.add(next.ceiling);
        if (!sameCeiling(removed.ceiling, next.ceiling)) {
            out.add(removed.ceiling);
        }
        if (next.ceiling != null && removed.ceiling != null) {
            out.add(null);
        }
        return out;
    }

    private static boolean sameCeiling(WindowContact.Ceiling a, WindowContact.Ceiling b) {
        return a == null ? b == null : b != null && a.feet == b.feet;
    }

    private void addShifts(WindowPlan base, int ticks, int change, List<WindowPlan> out) {
        for (int[] shift : shifts(base, change)) {
            WindowPlan shifted = base.shifted(shift);
            if (plannedTicks(shifted) == ticks + change) {
                out.add(shifted);
            }
        }
    }

    private static List<int[]> shifts(WindowPlan base, int change) {
        List<int[]> out = new ArrayList<int[]>();
        spread(base, new int[base.size()], 0, change, MOST_CHANGES, out);
        Collections.sort(out, new Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(changes(a), changes(b));
            }
        });
        return out;
    }

    private static int changes(int[] shift) {
        int sum = 0;
        for (int v : shift) {
            sum += Math.abs(v);
        }
        return sum;
    }

    private static void spread(WindowPlan base, int[] shift, int at, int left, int room, List<int[]> out) {
        if (Math.abs(left) > room) {
            return;
        }
        if (at == shift.length) {
            if (left == 0) {
                out.add(shift.clone());
            }
            return;
        }
        int least = at == shift.length - 1 ? 0 : 1;
        for (int v = -SPREAD; v <= SPREAD; v++) {
            if (base.contact(at).ground + v >= least) {
                shift[at] = v;
                spread(base, shift, at + 1, left - v, room - Math.abs(v), out);
            }
        }
        shift[at] = 0;
    }

    private static double[] warped(double[] from, List<WindowRollout.Phase> source, List<WindowRollout.Phase> wanted) {
        if (source.size() != wanted.size()) {
            return null;
        }
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < source.size(); i++) {
            WindowRollout.Phase s = source.get(i);
            WindowRollout.Phase w = wanted.get(i);
            for (int j = 0; j < w.ticks(); j++) {
                int at = s.from + (w.ticks() == 1 ? s.ticks() - 1
                        : (int) Math.round((double) j * (s.ticks() - 1) / (w.ticks() - 1)));
                if (w.ground) {
                    at = Math.max(s.from, s.to - (w.ticks() - j));
                }
                out[w.from + j] = from[Math.max(0, Math.min(from.length - 1, at))];
            }
        }
        return out;
    }

    private double[] straight(WindowPlan p, List<WindowRollout.Phase> phases) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        double x = trace[0].posX;
        double z = trace[0].posZ;
        int next = p.startsOnGround ? 1 : 0;
        double heading = 0.0;
        for (WindowRollout.Phase phase : phases) {
            boolean last = next >= p.size() - 1;
            WindowContact c = p.contact(Math.min(next, p.size() - 1));
            double tx = last ? targetCenter[0] : c.x;
            double tz = last ? targetCenter[1] : c.z;
            if (Far.of(tx - x, tz - z) > 0.05) {
                heading = Angles.deg(Math.atan2(x - tx, tz - z));
            }
            Arrays.fill(out, phase.from, phase.to, heading);
            if (!phase.ground) {
                x = tx;
                z = tz;
                next++;
            }
        }
        return out;
    }

    private boolean climb() {
        int ticks = keys.length;
        plan.maxTicks = ticks + 3;
        double[] base = headings.clone();
        Arrays.fill(base, ticks, base.length, base[ticks - 1]);
        rows.margin = 0.0;
        rows.grabs.clear();
        descent.climbing = true;
        boolean endsAtGrab = plan.contact(plan.size() - 1).endsAtGrab;
        if (endsAtGrab) {
            rows.grabs.add(ticks);
            if (!descent.play(plan, base) || rollout.length != ticks) {
                track(base, ticks);
            }
        } else if ((!descent.play(plan, base) || rollout.length != ticks) && !(track(base, ticks) && rollout.length == ticks)) {
            untracked = true;
            return false;
        }
        descent.longest = ticks;
        if (descent.solve(plan, base, ROUNDS) && replay.gained()) {
            return true;
        }
        descent.longest = WindowRollout.MAX_TICKS;
        rows.margin = MARGIN;
        if (!descent.play(plan, base)) {
            return false;
        }
        List<WindowRollout.Phase> phases = endsAtGrab ? tracedPhases() : rollout.phases();
        List<Integer> grabs = new ArrayList<Integer>();
        for (int i = 1; !endsAtGrab && i < phases.size(); i++) {
            if (rollout.grabTicks().contains(phases.get(i).from)) {
                grabs.add(i);
            }
        }
        List<WindowPlan> bases = new ArrayList<WindowPlan>();
        bases.add(plan);
        WindowPlan hanging = plan.sneakingOnLadders();
        if (hanging != null) {
            bases.add(hanging);
        }
        if (endsAtGrab) {
            grabs.add(phases.size());
        }
        List<int[]> shifts = new ArrayList<int[]>();
        shifts.add(new int[plan.size()]);
        shifts.addAll(shifts(plan, -1));
        shifts.addAll(shifts(plan, 0));
        for (int[] shift : shifts) {
            int sum = 0;
            for (int v : shift) {
                sum += v;
            }
            for (WindowPlan from : bases) {
                WindowPlan candidate = from.shifted(shift);
                candidate.maxTicks = ticks + 1;
                schedules++;
                if (sum < 0 && climbSchedule(candidate, shift, phases, base, grabs, -1, 0)) {
                    return true;
                }
                for (int earlier = grabs.size() - 1; earlier >= 0; earlier--) {
                    for (int early = 1; early <= (sum < 0 ? 1 : 2); early++) {
                        if (climbSchedule(candidate, shift, phases, base, grabs, grabs.get(earlier), early)) {
                            return true;
                        }
                        if (spent.getAsBoolean()) {
                            return false;
                        }
                    }
                }
            }
        }
        return false;
    }

    private List<WindowRollout.Phase> tracedPhases() {
        List<WindowRollout.Phase> out = new ArrayList<WindowRollout.Phase>();
        int from = 0;
        for (int t = 1; t <= keys.length; t++) {
            if (t == keys.length || trace[t].onGround != trace[from].onGround
                    || trace[t].onGround && Math.abs(trace[t].posY - trace[t - 1].posY) > 1.0e-6 && t - 1 > from) {
                out.add(new WindowRollout.Phase(from, t, trace[from].onGround));
                from = t;
            }
        }
        return out;
    }

    private boolean climbSchedule(WindowPlan candidate, int[] shift, List<WindowRollout.Phase> phases, double[] base,
                                  List<Integer> grabs, int earlier, int early) {
        List<WindowRollout.Phase> wanted = new ArrayList<WindowRollout.Phase>();
        int from = 0;
        int contact = plan.startsOnGround ? 0 : -1;
        rows.grabs.clear();
        for (int i = 0; i < phases.size(); i++) {
            WindowRollout.Phase phase = phases.get(i);
            int length = phase.ticks();
            if (phase.ground) {
                int at = plan.startsOnGround ? contact++ : ++contact;
                if (at < shift.length) {
                    length += shift[at];
                }
            }
            if (i == earlier - 1) {
                length -= early;
            }
            if (from + length < 0) {
                return false;
            }
            if (grabs.contains(i)) {
                rows.grabs.add(from);
            }
            wanted.add(new WindowRollout.Phase(from, from + length, phase.ground));
            from += length;
        }
        if (grabs.contains(phases.size())) {
            rows.grabs.add(from);
        }
        if (from <= 0) {
            return false;
        }
        for (int start = 0; start < STARTS && !spent.getAsBoolean(); start++) {
            double[] headings = warped(base, phases, wanted);
            if (headings == null) {
                return false;
            }
            Arrays.fill(headings, from, headings.length, headings[from - 1]);
            if (start > 1) {
                disturb(headings, from, CLIMB_NOISE * start, start);
            }
            if (!descent.play(candidate, headings)) {
                continue;
            }
            if (start % 2 == 1) {
                headings = descent.relax(candidate, headings, RELAX_ROUNDS);
                if (headings == null || !descent.play(candidate, headings)) {
                    continue;
                }
            }
            if (descent.solve(candidate, headings, CLIMB_ROUNDS) && replay.gained()) {
                return true;
            }
            closest = Math.min(closest, descent.worst);
        }
        return false;
    }

    private boolean track(double[] headings, int ticks) {
        for (int t = 0; t < ticks; t++) {
            double best = Double.MAX_VALUE;
            double from = headings[t];
            double kept = from;
            rollout.stopAt = t + 2 < ticks ? t + 2 : ticks;
            for (int k = -TRACK_STEPS; k <= TRACK_STEPS; k++) {
                headings[t] = from + k * TRACK_TURN;
                if (!descent.play(plan, headings)) {
                    continue;
                }
                int end = Math.min(rollout.stopAt, rollout.length);
                FastPlayer a = rollout.states[end];
                FastPlayer b = trace[end];
                double off = Math.abs(a.posX - b.posX) + Math.abs(a.posZ - b.posZ) + 3.0 * Math.abs(a.posY - b.posY);
                if (off < best) {
                    best = off;
                    kept = headings[t];
                }
            }
            headings[t] = kept;
        }
        rollout.stopAt = WindowRollout.MAX_TICKS;
        return descent.play(plan, headings);
    }
}
