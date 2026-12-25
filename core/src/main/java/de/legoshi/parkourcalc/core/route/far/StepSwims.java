package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

final class StepSwims {

    private static final int HEADINGS = 16;
    private static final int LONGEST = 100;
    private static final int FLIGHT = 40;
    private static final int AROUND = 8;
    private static final int BELOW = 24;
    private static final double SPLITS = 2.0;
    private static final int SLACK = 4;
    private static final int MOST_RUN = 8;
    private static final long MOST_NANOS = 1_000_000_000L;

    private static final class Swim {
        private final Swim before;
        private final FastPlayer player;
        private final int tick;
        private final int keys;
        private final float yaw;

        private Swim(Swim before, FastPlayer player, int tick, int keys, float yaw) {
            this.before = before;
            this.player = player;
            this.tick = tick;
            this.keys = keys;
            this.yaw = yaw;
        }
    }

    private final StepBoard board;
    private final Set<StepArrival> known = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<StepArrival, Boolean>()));
    private final Map<Long, Integer> soonest = new HashMap<Long, Integer>();

    StepSwims(StepBoard board) {
        this.board = board;
    }

    void search(StepArrival from) {
        FastPlayer p = from.player;
        int x = (int) Math.floor(p.posX);
        int y = (int) Math.floor(p.posY);
        int z = (int) Math.floor(p.posZ);
        if (!known.add(from) || !board.worlds.at(from.tick).mayHoldWater(x - AROUND, y - BELOW, z - AROUND, x + AROUND, y + AROUND, z + AROUND)) {
            return;
        }
        long until = StepClock.nanos() + MOST_NANOS;
        Map<StepLand.Node, Swim> landed = new HashMap<StepLand.Node, Swim>();
        PriorityQueue<Swim> open = new PriorityQueue<Swim>(Comparator.comparingInt((Swim swim) -> swim.tick));
        open.add(new Swim(null, p.copy(), 0, 0, 0.0F));
        while (!open.isEmpty() && StepClock.nanos() < until && !board.task.over()) {
            Swim at = open.poll();
            for (int i = 0; i < HEADINGS; i++) {
                float yaw = i * 360.0F / HEADINGS;
                if (at.before == null && at.player.onGround) {
                    leaps(from, at, yaw, open, landed);
                }
                flies(from, at, StepRuns.RUN | FastMovement.JUMP, yaw, open, landed);
                flies(from, at, StepRuns.RUN, yaw, open, landed);
            }
        }
        for (Swim end : landed.values()) {
            plays(from, end);
        }
    }

    private void leaps(StepArrival from, Swim at, float yaw, PriorityQueue<Swim> open, Map<StepLand.Node, Swim> landed) {
        FastPlayer p = at.player.copy();
        Movement189 movement = Movement189.on(board.worlds.at(from.tick));
        for (int tick = 0; tick < MOST_RUN; tick++) {
            board.worlds.tick(movement, p, from.tick + tick, StepRuns.RUN, yaw);
            if (!p.onGround || p.inWater) {
                return;
            }
            flies(from, new Swim(at, p.copy(), tick + 1, StepRuns.RUN, yaw), StepRuns.RUN | FastMovement.JUMP, yaw, open, landed);
        }
    }

    private void flies(StepArrival from, Swim at, int keys, float yaw, PriorityQueue<Swim> open, Map<StepLand.Node, Swim> landed) {
        FastPlayer p = at.player.copy();
        Movement189 movement = Movement189.on(board.worlds.at(from.tick + at.tick));
        boolean leaves = at.before == null || at.player.onGround;
        long own = cell(p);
        for (int tick = at.tick; tick < Math.min(LONGEST, at.tick + FLIGHT); tick++) {
            boolean wet = p.inWater;
            boolean rises = p.motionY > 0.0;
            board.worlds.tick(movement, p, from.tick + tick, keys, yaw);
            leaves &= !p.inWater;
            StepLand.Node rung = leaves || p.onGround || p.inWater || !StepWorlds.climbs(p, board.worlds.at(from.tick + tick + 1)) ? null : board.ground.under(p, board.worlds.at(from.tick + tick));
            if (rung != null) {
                lands(rung, new Swim(at, null, tick + 1, keys, yaw), landed);
                return;
            }
            if (p.inWater || !leaves && !p.onGround && (wet || rises && p.motionY <= 0.0)) {
                long cell = cell(p);
                int late = cell == own ? 0 : late(cell, from.tick + tick + 1);
                if (late > SLACK) {
                    return;
                }
                if (late < 0) {
                    open.add(new Swim(at, p.copy(), tick + 1, keys, yaw));
                }
                own = cell;
            } else if (p.onGround && !(leaves && keys == StepRuns.RUN)) {
                StepLand.Node node = leaves ? null : board.ground.under(p, board.worlds.at(from.tick + tick));
                if (node != null) {
                    lands(node, new Swim(at, null, tick + 1, keys, yaw), landed);
                }
                return;
            }
        }
    }

    private static void lands(StepLand.Node node, Swim swim, Map<StepLand.Node, Swim> landed) {
        if (!landed.containsKey(node) || landed.get(node).tick > swim.tick) {
            landed.put(node, swim);
        }
    }

    private static long cell(FastPlayer p) {
        return StepGround.cell((int) Math.floor(p.posX * SPLITS), (int) Math.floor(p.posY * SPLITS), (int) Math.floor(p.posZ * SPLITS)) * 2L + (p.motionY > 0.0 ? 1L : 0L);
    }

    private synchronized int late(long cell, int tick) {
        int before = soonest.getOrDefault(cell, Integer.MAX_VALUE);
        soonest.put(cell, Math.min(before, tick));
        return before == Integer.MAX_VALUE ? -1 : tick - before;
    }

    private void plays(StepArrival from, Swim end) {
        int[] keys = new int[end.tick];
        float[] yaws = new float[end.tick];
        for (Swim swim = end; swim.before != null; swim = swim.before) {
            Arrays.fill(keys, swim.before.tick, swim.tick, swim.keys);
            Arrays.fill(yaws, swim.before.tick, swim.tick, swim.yaw);
        }
        board.plays(from, keys, yaws);
    }
}
