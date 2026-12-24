package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class PressRoute {

    public static final class Leg {
        public final int from;
        public final ButtonAim.Pressed route;
        public final FastWorld[] plain;
        final RouteGoal goal;

        Leg(int from, ButtonAim.Pressed route, FastWorld[] plain, RouteGoal goal) {
            this.from = from;
            this.route = route;
            this.plain = plain;
            this.goal = goal;
        }

        public int click() {
            return from + route.click;
        }

        public FastWorld seen() {
            return plain[Math.max(0, route.click - 1)];
        }
    }

    public final List<Leg> legs;
    public final int[] keys;
    public final float[] yaws;
    private final FastPlayer origin;

    private PressRoute(FastPlayer origin, List<Leg> legs) {
        this.origin = origin;
        this.legs = Collections.unmodifiableList(legs);
        Leg last = legs.get(legs.size() - 1);
        keys = new int[last.from + last.route.keys.length];
        yaws = new float[keys.length];
        for (Leg leg : legs) {
            System.arraycopy(leg.route.keys, 0, keys, leg.from, leg.route.keys.length);
            System.arraycopy(leg.route.yaws, 0, yaws, leg.from, leg.route.yaws.length);
        }
    }

    static PressRoute of(FastPlayer origin, ButtonAim.Pressed route, FastWorld[] plain, RouteGoal goal) {
        return new PressRoute(origin, Collections.singletonList(new Leg(0, route, plain, goal)));
    }

    PressRoute then(ButtonAim.Pressed route, FastWorld[] plain, RouteGoal goal) {
        List<Leg> all = new ArrayList<Leg>(legs);
        all.add(new Leg(keys.length, route, plain, goal));
        return new PressRoute(origin, all);
    }

    double cost() {
        double out = 0.0;
        for (Leg leg : legs) {
            out += leg.route.cost;
        }
        return out;
    }

    static FastWorld[] later(ButtonAim.Pressed route, FastWorld[] plain) {
        FastWorld[] worlds = route.press.timeline(plain, route.click);
        FastWorld[] out = Arrays.copyOf(worlds, plain.length);
        int from = Math.min(route.keys.length, plain.length - 1);
        for (int t = 0; t < out.length; t++) {
            out[t] = worlds[Math.min(worlds.length - 1, from + t)];
        }
        return route.press.flicked(out);
    }

    public FastWorld[] timeline() {
        Leg last = legs.get(legs.size() - 1);
        FastWorld[] out = new FastWorld[last.from + last.plain.length];
        for (Leg leg : legs) {
            FastWorld[] worlds = leg.route.press.timeline(leg.plain, leg.route.click);
            for (int t = leg.from; t < out.length; t++) {
                out[t] = worlds[Math.min(worlds.length - 1, t - leg.from)];
            }
        }
        return out;
    }

    public boolean holds(int[] keys, float[] yaws) {
        FastPlayer at = origin;
        for (Leg leg : legs) {
            int end = leg.from + leg.route.keys.length;
            ButtonAim.Pressed route = leg.route.as(Arrays.copyOfRange(keys, leg.from, end), Arrays.copyOfRange(yaws, leg.from, end));
            if (!new ButtonAim(at, GoalReach.of(leg.goal), route.press).holds(leg.plain, route)) {
                return false;
            }
            at = end(at, route, leg.plain);
        }
        return true;
    }

    static FastPlayer end(FastPlayer from, ButtonAim.Pressed route, FastWorld[] plain) {
        int n = route.keys.length;
        return ButtonAim.play(Arrays.copyOf(route.press.timeline(plain, route.click), n), from, route.keys, route.yaws)[n];
    }

    FastPlayer end() {
        FastPlayer at = origin;
        for (Leg leg : legs) {
            at = end(at, leg.route, leg.plain);
        }
        return at;
    }
}
