package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Predicate;

public final class RouteCross {

    private static final double SLOW = 0.05;
    private static final double LEAP = 1.2;

    public static final class Way {
        public final int[] keys;
        final FastPlayer[] states;
        final List<Integer> landings = new ArrayList<Integer>();

        private Way(int[] keys, float[] yaws, FastPlayer end) {
            this.keys = keys;
            states = new FastPlayer[keys.length + 1];
            states[keys.length] = end;
            landings.add(keys.length);
        }

        private Way(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.states = states;
            for (int t = 1; t < states.length; t++) {
                if (states[t].onGround && !states[t - 1].onGround && states[t].motionY < 0.0) {
                    landings.add(t);
                }
            }
        }

        public int ticks() {
            return keys.length;
        }

        public FastPlayer end() {
            return states[keys.length];
        }

    }

    private static final class Crossing implements Comparable<Crossing> {
        final int leaves;
        final Way onto;
        final int enters;
        final double apart;
        final int expected;

        Crossing(Way from, int leaves, Way onto, int enters) {
            this.leaves = leaves;
            this.onto = onto;
            this.enters = enters;
            FastPlayer a = from.states[leaves];
            FastPlayer b = onto.states[enters];
            apart = Far.of(a.posX - b.posX, a.posZ - b.posZ) + 5.0 * Far.of(a.motionX - b.motionX, a.motionZ - b.motionZ);
            double speed = Far.of(b.motionX, b.motionZ);
            double ahead = speed < SLOW ? 0.0 : ((b.posX - a.posX) * b.motionX + (b.posZ - a.posZ) * b.motionZ) / speed;
            expected = ticks() + (int) (Math.max(0.0, ahead) / (LEAP * speed + SLOW));
        }

        int ticks() {
            return leaves + onto.ticks() - enters;
        }

        @Override
        public int compareTo(Crossing o) {
            int by = Integer.compare(expected, o.expected);
            return by != 0 ? by : Double.compare(apart, o.apart);
        }
    }

    private final List<Way> ways = new ArrayList<Way>();
    private final PriorityQueue<Crossing> open = new PriorityQueue<Crossing>();
    private int asked;
    private int joined;

    public RouteCross(IntFunction<FastWorld> worlds, FastPlayer start, Predicate<Way> lands, BooleanSupplier stopped) {
        start.copy();
    }

    public synchronized String note() {
        return ways.size() + " ways, " + asked + " crossings tried, " + joined + " joined, " + open.size() + " open";
    }

}
