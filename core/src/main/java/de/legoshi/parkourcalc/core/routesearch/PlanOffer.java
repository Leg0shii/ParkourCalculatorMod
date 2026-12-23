package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.IntFunction;

final class PlanOffer {

    static final int ROUNDS = Integer.getInteger("pkc.route.offerRounds", 4);
    static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.offerShare", "1"));
    private static final int MOST_SAVED = Integer.getInteger("pkc.route.offerSaved", 3);
    private static final int RANK_PER_TICK = 2;
    private static final int LATER = Integer.getInteger("pkc.route.soonerLater", 2);

    final List<Integer> order;
    final int ticks;
    private final int[] lands;
    private final int[] leaves;
    private final int saves;
    private int later;

    private PlanOffer(List<Integer> order, int ticks, int[] lands, int[] leaves, int saves) {
        this.order = order;
        this.ticks = ticks;
        this.lands = lands;
        this.leaves = leaves;
        this.saves = saves;
    }

    static List<PlanOffer> shorter(PlanMap map, FastWorld world, IntFunction<FastWorld> worlds, FastPlayer start, PlanSearch.Given given, int least) {
        List<int[]> contacts = PlanOrders.contacts(map, world, worlds, start, given.keys, given.yaws);
        int[] lands = new int[contacts.size() + 1];
        for (int i = 1; i < lands.length; i++) {
            lands[i] = contacts.get(i - 1)[1];
        }
        int[] leaves = leaves(lands, world, worlds, start, given);
        List<PlanOffer> out = new ArrayList<PlanOffer>();
        for (int saves = 1; saves <= MOST_SAVED && given.keys.length - saves >= least; saves++) {
            out.add(new PlanOffer(PlanOrders.order(contacts), given.keys.length - saves, lands, leaves, saves));
        }
        return out;
    }

    private static int[] leaves(int[] lands, FastWorld world, IntFunction<FastWorld> worlds, FastPlayer start, PlanSearch.Given given) {
        int[] out = lands.clone();
        Movement189 movement = Movement189.on(world);
        FastPlayer p = start.copy();
        int at = 0;
        boolean stands = p.onGround;
        for (int t = 0; t < given.keys.length; t++) {
            while (at + 1 < lands.length && lands[at + 1] <= t) {
                at++;
                stands = true;
            }
            stands &= p.onGround;
            out[at] = stands ? t : out[at];
            p.yaw = given.yaws[t];
            movement.world(worlds.apply(t));
            movement.tick(p, given.keys[t]);
        }
        return out;
    }

    PlanOffer alsoLater() {
        PlanOffer out = new PlanOffer(order, ticks, lands, leaves, saves);
        out.later = LATER;
        return out;
    }

    int rank() {
        return RANK_PER_TICK * saves;
    }

    PlanLeaves leaves(int depth, int offset) {
        BitSet[] out = new BitSet[order.size() - depth];
        int saved = saved(depth, offset);
        for (int i = 0; i < out.length; i++) {
            int leave = leaves[depth + i] - offset;
            out[i] = new BitSet();
            out[i].set(Math.max(0, leave - Math.max(saves, saved)), Math.max(0, later > 0 ? leave + later : leave - saved) + 1);
        }
        return new PlanLeaves(out);
    }

    boolean touches(int depth, int offset, PlanDraft draft) {
        int saved = lands[depth + draft.path.size()] - offset - draft.grab.touch;
        return saved <= Math.max(saves, saved(depth, offset)) && saved >= (later > 0 ? -later : saved(depth, offset));
    }

    private int saved(int depth, int offset) {
        return depth == 0 ? 0 : Math.max(0, lands[depth] - offset);
    }
}
