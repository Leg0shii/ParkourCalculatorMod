package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class RouteTouches {

    static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.touches", "true"));
    private static final int TRIES = Integer.getInteger("pkc.route.touchTries", 10);

    private static final class Touch {
        final PlanCalm.Result from;
        final int axis;
        final int first;
        final int until;
        int tries;

        Touch(PlanCalm.Result from, int axis, int first, int until) {
            this.from = from;
            this.axis = axis;
            this.first = first;
            this.until = until;
        }
    }

    private final RouteLanding landing;
    private final Deque<Touch> open = new ArrayDeque<Touch>();
    private final Set<String> known = new HashSet<String>();
    private final int most;
    private int busy;
    private int tried;
    private int landed;
    private int broken;
    private long nanos;

    RouteTouches(RouteLanding landing, int most) {
        this.landing = landing;
        this.most = most;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, ", %d of %d touches dropped%s in %.1fs", landed, tried, broken > 0 ? " " + broken + " threw" : "", nanos / 1e9);
    }

    synchronized boolean idle() {
        return open.isEmpty() || busy >= most;
    }

    void add(PlanCalm.Result from) {
        if (!ON) {
            return;
        }
        try {
            list(from);
        } catch (RuntimeException e) {
            synchronized (this) {
                broken++;
            }
        }
    }

    private void list(PlanCalm.Result from) {
        FastPlayer[] trace = landing.play(from.keys, from.yaws);
        if (trace[from.keys.length] == null) {
            return;
        }
        PlanCalmModel model = new PlanCalmModel(landing.world, landing.worlds, trace, from.keys, from.yaws, landing.rect);
        if (!model.gap.isEmpty()) {
            return;
        }
        StringBuilder all = new StringBuilder();
        Deque<Touch> found = new ArrayDeque<Touch>();
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < model.n; t++) {
                if (free(model, i, t)) {
                    continue;
                }
                int first = t;
                while (t + 1 < model.n && !free(model, i, t + 1) && model.hit[i][t + 1] == model.hit[i][first]) {
                    t++;
                }
                boolean climbs = t + 1 < model.n && model.rung[t + 1] && model.hit[i][t + 1] == model.hit[i][first];
                if (!climbs) {
                    found.add(new Touch(from, i, first, t + 1));
                }
                all.append(i).append(' ').append(first).append(' ').append(t + 1).append(' ');
            }
        }
        synchronized (this) {
            if (known.add(all.toString())) {
                open.addAll(found);
            }
        }
    }

    private static boolean free(PlanCalmModel model, int axis, int t) {
        return model.hit[axis][t] == 0 || model.rung[t];
    }

    PlanCalm.Result next() {
        Touch touch;
        int seed;
        synchronized (this) {
            touch = busy < most ? open.poll() : null;
            tried += touch == null ? 0 : 1;
            busy += touch == null ? 0 : 1;
            seed = tried;
        }
        if (touch == null) {
            return null;
        }
        long began = System.nanoTime();
        PlanCalm.Result out = null;
        try {
            out = without(touch, seed);
        } catch (RuntimeException e) {
            synchronized (this) {
                broken++;
            }
        }
        synchronized (this) {
            busy--;
            nanos += System.nanoTime() - began;
            landed += out == null ? 0 : 1;
            if (out == null && ++touch.tries < TRIES) {
                open.add(touch);
            }
        }
        return out;
    }

    private PlanCalm.Result without(Touch touch, long seed) {
        PlanCalm.Result from = touch.from;
        FastPlayer[] trace = landing.play(from.keys, from.yaws);
        PlanCalmModel with = new PlanCalmModel(landing.world, landing.worlds, trace, from.keys, from.yaws, landing.rect);
        boolean[][] freed = new boolean[2][from.keys.length];
        for (int t = touch.first; t < touch.until; t++) {
            freed[touch.axis][t] = true;
            trace[t + 1].collidedHorizontally = with.hit[1 - touch.axis][t] != 0;
        }
        PlanCalmModel model = new PlanCalmModel(landing.world, landing.worlds, trace, from.keys, from.yaws, landing.rect, freed);
        return model.gap.isEmpty() ? landing.land(model, from.keys, from.yaws, PlanCalm.NONE, seed) : null;
    }
}
