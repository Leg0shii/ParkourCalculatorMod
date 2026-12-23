package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteOrderDives {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.orderDives"));
    private static final int AHEAD = 60;
    private static final int LONGEST = 50;
    private static final int SOONER = 12;
    private static final double RISES = 0.05;
    private static final double[] TURNS = {0.0, 8.0, -8.0, 20.0, -20.0, 40.0, -40.0};

    static final class Fall {
        final int from;
        final int caught;
        final int until;
        final List<Integer> key;

        private Fall(int from, int caught, int until, FastPlayer at, FastPlayer on) {
            this.from = from;
            this.caught = caught;
            this.until = until;
            this.key = Arrays.asList((int) Math.floor(at.posX), (int) Math.floor(at.posZ), (int) Math.floor(on.posX), (int) Math.floor(on.posY), (int) Math.floor(on.posZ), until - from);
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final WaveSearch.Goal reach;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] states;
    private final BooleanSupplier over;
    private int[] bestKeys;
    private float[] bestYaws;
    int catches;

    RouteOrderDives(IntFunction<FastWorld> worlds, RouteGoal goal, int[] keys, float[] yaws, FastPlayer[] states, BooleanSupplier over) {
        this.worlds = worlds;
        this.reach = WaveRoute.reach(goal);
        this.keys = keys;
        this.yaws = yaws;
        this.states = states;
        this.over = over;
    }

    static List<Fall> falls(FastPlayer[] states) {
        List<Fall> out = new ArrayList<Fall>();
        int landed = 0;
        boolean wet = false;
        for (int t = 1; t < states.length; t++) {
            if (states[t].onGround) {
                landed = t;
                wet = false;
                continue;
            }
            wet |= states[t].inWater;
            if (wet && !states[t].inWater && climbs(states[t]) && !climbs(states[t - 1]) && t - landed <= LONGEST) {
                int until = t;
                while (until < states.length - 1 && !states[until].onGround) {
                    until++;
                }
                int from = landed;
                while (from > 0 && states[from - 1].onGround) {
                    from--;
                }
                out.add(new Fall(from, t, until, states[from], states[t]));
                wet = false;
            }
        }
        return out;
    }

    private static boolean climbs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    void search(Fall fall, BiConsumer<int[], float[]> found) {
        FastPlayer ladder = states[fall.caught];
        FastWorld[] later = new FastWorld[AHEAD];
        for (int i = 0; i < AHEAD; i++) {
            later[i] = worlds.apply(fall.from + i);
        }
        RouteChainDive dive = new RouteChainDive(later, states[fall.from].copy(), (int) Math.floor(ladder.posX), (int) Math.floor(ladder.posY), (int) Math.floor(ladder.posZ));
        if (!dive.possible()) {
            return;
        }
        dive.search(over, (player, pressed, turned) -> {
            catches++;
            tried(fall, player, pressed, turned);
        });
        if (bestKeys != null) {
            found.accept(bestKeys, bestYaws);
        }
    }

    private void tried(Fall fall, FastPlayer player, int[] pressed, float[] turned) {
        int at = fall.from + pressed.length;
        int[] climb = climb(fall);
        for (int less = Math.min(climb[1] - climb[0], fall.caught + SOONER - at + climb[1] - climb[0]); less >= 0; less--) {
            for (double turn : TURNS) {
                if (at + fall.until - fall.caught - less >= (bestKeys == null ? keys.length : bestKeys.length) - keys.length + fall.until || over.getAsBoolean()) {
                    return;
                }
                rest(fall, player, pressed, turned, climb[0], less, (float) turn);
            }
        }
    }

    private int[] climb(Fall fall) {
        int from = fall.caught;
        while (from < fall.until && states[from + 1].posY - states[from].posY < RISES) {
            from++;
        }
        int to = from;
        while (to < fall.until && states[to + 1].posY - states[to].posY >= RISES && climbs(states[to])) {
            to++;
        }
        return new int[]{from, to};
    }

    private void rest(Fall fall, FastPlayer player, int[] pressed, float[] turned, int climbs, int less, float turn) {
        int at = fall.from + pressed.length;
        int most = (bestKeys == null ? keys.length : bestKeys.length) - 1;
        int[] nextKeys = Arrays.copyOf(keys, at + fall.until - fall.caught);
        float[] nextYaws = Arrays.copyOf(yaws, nextKeys.length);
        System.arraycopy(pressed, 0, nextKeys, fall.from, pressed.length);
        System.arraycopy(turned, 0, nextYaws, fall.from, turned.length);
        FastPlayer p = player.copy();
        Movement189 movement = Movement189.on(worlds.apply(at));
        for (int t = at, row = fall.caught; row < fall.until; row++, t++) {
            row = row == climbs ? row + less : row;
            if (row >= fall.until) {
                return;
            }
            nextKeys[t] = keys[row];
            nextYaws[t] = yaws[row] + turn;
            movement.world(worlds.apply(t));
            p.yaw = nextYaws[t];
            movement.tick(p, nextKeys[t]);
            if (reach.reached(p)) {
                if (t + 1 <= most) {
                    bestKeys = Arrays.copyOf(nextKeys, t + 1);
                    bestYaws = Arrays.copyOf(nextYaws, t + 1);
                }
                return;
            }
            if (p.onGround) {
                joined(fall, p, nextKeys, nextYaws, t + 1, most);
                return;
            }
        }
    }

    private void joined(Fall fall, FastPlayer p, int[] nextKeys, float[] nextYaws, int at, int most) {
        if (fall.until >= keys.length || !states[fall.until].onGround || Math.abs(p.posY - states[fall.until].posY) > RISES) {
            return;
        }
        RowsJoin.Result back = RowsJoin.join(worlds, states, keys, yaws, p, at, fall.until, keys.length);
        if (back.keys == null || at + back.keys.length > most) {
            return;
        }
        bestKeys = Arrays.copyOf(nextKeys, at + back.keys.length);
        bestYaws = Arrays.copyOf(nextYaws, bestKeys.length);
        System.arraycopy(back.keys, 0, bestKeys, at, back.keys.length);
        System.arraycopy(back.yaws, 0, bestYaws, at, back.yaws.length);
    }
}
