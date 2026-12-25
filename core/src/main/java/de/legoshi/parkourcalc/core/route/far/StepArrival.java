package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class StepArrival {

    private static final double SAME_PLACE = 0.02;
    private static final double SAME_HEIGHT = 0.01;
    private static final double SAME_SPEED = 0.02;
    private static final double APART = 1.5;

    final StepArrival before;
    final RouteChainMap.Node node;
    final FastPlayer player;
    final int tick;
    final int[] keys;
    final float[] yaws;
    final Map<Integer, Integer> levels = new HashMap<Integer, Integer>();
    final Set<Integer> busy = new HashSet<Integer>();
    final Map<Integer, Integer> known = new ConcurrentHashMap<Integer, Integer>();
    final Set<Integer> nearly = ConcurrentHashMap.newKeySet();
    int crowd;
    int tried;
    int drifts;
    boolean drifting;
    Boolean webs;
    Boolean hangs;
    Boolean wet;
    PlanLadder holds;
    StepArrival askedFrom;
    StepMap.Step asked;
    Set<StepMap.Step> toward;
    int needed;

    StepArrival(RouteChainMap.Node node, FastPlayer player) {
        this(null, node, player, new int[0], new float[0]);
    }

    StepArrival(StepArrival before, RouteChainMap.Node node, FastPlayer player, int[] keys, float[] yaws) {
        this.before = before;
        this.node = node;
        this.player = player;
        this.keys = keys;
        this.yaws = yaws;
        this.tick = before == null ? 0 : before.tick + keys.length;
    }

    int walked() {
        int out = 0;
        for (StepArrival at = this; at != null; at = at.before) {
            out += at.needed;
        }
        return out;
    }

    int[] allKeys() {
        int[] out = new int[tick];
        for (StepArrival at = this; at != null; at = at.before) {
            System.arraycopy(at.keys, 0, out, at.tick - at.keys.length, at.keys.length);
        }
        return out;
    }

    float[] allYaws() {
        float[] out = new float[tick];
        for (StepArrival at = this; at != null; at = at.before) {
            System.arraycopy(at.yaws, 0, out, at.tick - at.yaws.length, at.yaws.length);
        }
        return out;
    }

    boolean near(FastPlayer other) {
        return Math.hypot(player.posX - other.posX, player.posZ - other.posZ) < APART;
    }

    boolean leadsTo(StepMap.Step step) {
        return toward == null || toward.stream().anyMatch(onward -> onward.to == step.to);
    }

    boolean covers(StepArrival later) {
        FastPlayer a = player;
        FastPlayer b = later.player;
        return tick <= later.tick && (toward == null || later.toward != null && toward.containsAll(later.toward)) && Math.abs(a.posX - b.posX) + Math.abs(a.posZ - b.posZ) < SAME_PLACE && Math.abs(a.posY - b.posY) < SAME_HEIGHT
                && Math.abs(a.motionX - b.motionX) + Math.abs(a.motionZ - b.motionZ) < SAME_SPEED && Math.abs(a.motionY - b.motionY) < SAME_SPEED;
    }
}
