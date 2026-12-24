package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Predicate;

public final class RouteCross {

    private static final double NEAR = 1.5;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int LEAST_REST = 2;
    private static final double SLOW = 0.05;
    private static final double LEAP = 1.2;
    private static final int MOST_WAYS = 40;
    private static final double ALIKE = 0.3;

    public static final class Way {
        public final int[] keys;
        public final float[] yaws;
        final FastPlayer[] states;
        final List<Integer> landings = new ArrayList<Integer>();

        private Way(int[] keys, float[] yaws, FastPlayer end) {
            this.keys = keys;
            this.yaws = yaws;
            states = new FastPlayer[keys.length + 1];
            states[keys.length] = end;
            landings.add(keys.length);
        }

        private Way(int[] keys, float[] yaws, FastPlayer[] states) {
            this.keys = keys;
            this.yaws = yaws;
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

        FastPlayer end() {
            return states[keys.length];
        }

        private boolean alike(Way other) {
            if (!landings.equals(other.landings) || ticks() != other.ticks()) {
                return false;
            }
            for (int t : landings) {
                if (Far.of(states[t].posX - other.states[t].posX, states[t].posZ - other.states[t].posZ) > ALIKE) {
                    return false;
                }
            }
            return true;
        }

        public boolean ends(double[] box) {
            FastPlayer p = states[keys.length];
            return p.onGround && p.posX >= box[0] && p.posX <= box[1] && p.posZ >= box[2] && p.posZ <= box[3] && Math.abs(p.posY - box[4]) < SAME_HEIGHT;
        }
    }

    private static final class Crossing implements Comparable<Crossing> {
        final Way from;
        final int leaves;
        final Way onto;
        final int enters;
        final double apart;
        final int expected;

        Crossing(Way from, int leaves, Way onto, int enters) {
            this.from = from;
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

        List<Object> asked() {
            FastPlayer a = from.states[leaves];
            FastPlayer b = onto.states[enters];
            return Arrays.<Object>asList(leaves, a.posX, a.posZ, a.motionX, a.motionZ, b.posX, b.posZ, b.motionX, b.motionZ, Arrays.hashCode(Arrays.copyOfRange(onto.yaws, enters, onto.ticks())));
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

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer start;
    private final Predicate<Way> lands;
    private final BooleanSupplier stopped;
    private final List<Way> ways = new ArrayList<Way>();
    private final Set<List<Object>> crossings = new HashSet<List<Object>>();
    private final Set<Integer> known = new HashSet<Integer>();
    private final PriorityQueue<Crossing> open = new PriorityQueue<Crossing>();
    private Way best;
    private int asked;
    private int joined;

    public RouteCross(IntFunction<FastWorld> worlds, FastPlayer start, Predicate<Way> lands, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.start = start.copy();
        this.lands = lands;
        this.stopped = stopped;
    }

    public synchronized Way best() {
        return best;
    }

    public synchronized String note() {
        return ways.size() + " ways, " + asked + " crossings tried, " + joined + " joined, " + open.size() + " open";
    }

    public boolean add(int[] keys, float[] yaws) {
        Way way = play(keys, yaws);
        return lands.test(way) && add(way);
    }

    void add(int[] keys, float[] yaws, FastPlayer[] states) {
        add(new Way(keys, yaws, states));
    }

    private synchronized boolean add(Way way) {
        if (!known.add(31 * Arrays.hashCode(way.keys) + Arrays.hashCode(way.yaws))) {
            return false;
        }
        boolean shorter = best == null || way.ticks() < best.ticks();
        if (!shorter) {
            for (Way other : ways) {
                if (other.alike(way)) {
                    return false;
                }
            }
        }
        if (ways.size() >= MOST_WAYS) {
            Way longest = ways.get(0);
            for (Way other : ways) {
                longest = other.ticks() > longest.ticks() ? other : longest;
            }
            if (longest.ticks() <= way.ticks()) {
                return false;
            }
            ways.remove(longest);
        }
        for (Way other : ways) {
            cross(way, other);
            cross(other, way);
        }
        ways.add(way);
        if (shorter) {
            best = way;
        }
        return shorter;
    }

    synchronized void arrive(FastPlayer at, int[] keys, float[] yaws) {
        Way part = new Way(keys, yaws, at.copy());
        for (Way onto : ways) {
            cross(part, onto);
        }
    }

    public void head(int[] keys, float[] yaws) {
        Way way = play(keys, yaws);
        arrive(way.end(), keys, yaws);
    }

    private Way play(int[] keys, float[] yaws) {
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        FastPlayer p = start.copy();
        states[0] = p.copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        for (int t = 0; t < keys.length; t++) {
            movement.world(worlds.apply(t));
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        return new Way(keys, yaws, states);
    }

    private void cross(Way from, Way onto) {
        for (int leaves : from.landings) {
            for (int enters : onto.landings) {
                FastPlayer a = from.states[leaves];
                FastPlayer b = onto.states[enters];
                if (Math.abs(a.posY - b.posY) > SAME_HEIGHT || Far.of(a.posX - b.posX, a.posZ - b.posZ) > NEAR || onto.ticks() - enters < LEAST_REST) {
                    continue;
                }
                Crossing c = new Crossing(from, leaves, onto, enters);
                if (c.expected < onto.ticks() && crossings.add(c.asked())) {
                    open.add(c);
                }
            }
        }
    }

    public boolean step() {
        Crossing c;
        synchronized (this) {
            c = stopped.getAsBoolean() ? null : open.poll();
            asked += c == null ? 0 : 1;
        }
        if (c == null) {
            return false;
        }
        int under = c.onto.ticks();
        RowsJoin.Result back = RowsJoin.join(worlds, c.onto.states, c.onto.keys, c.onto.yaws, c.from.states[c.leaves], c.leaves, c.enters, under);
        synchronized (this) {
            joined += back.keys == null ? 0 : 1;
        }
        if (back.keys != null) {
            int[] keys = Arrays.copyOf(c.from.keys, c.leaves + back.keys.length);
            float[] yaws = Arrays.copyOf(c.from.yaws, keys.length);
            System.arraycopy(back.keys, 0, keys, c.leaves, back.keys.length);
            System.arraycopy(back.yaws, 0, yaws, c.leaves, back.yaws.length);
            add(keys, yaws);
        }
        return true;
    }
}
