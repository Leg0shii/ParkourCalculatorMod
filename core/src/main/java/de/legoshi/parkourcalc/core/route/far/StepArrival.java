package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.wild.WildArrival;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class StepArrival {

    private static final double SAME_PLACE = 0.02;
    private static final double SAME_HEIGHT = 0.01;
    private static final double SAME_SPEED = 0.02;
    private static final double APART = 1.5;

    final StepArrival before;
    final StepLand.Node node;
    final FastPlayer player;
    final int tick;
    final int[] keys;
    final float[] yaws;
    final Map<Integer, Integer> levels = new HashMap<Integer, Integer>();
    final Map<Integer, Integer> possible = new ConcurrentHashMap<Integer, Integer>();
    final Map<Integer, Integer> expected = new ConcurrentHashMap<Integer, Integer>();
    final Map<Integer, Integer> caught = new HashMap<Integer, Integer>();
    final Set<Integer> busy = new HashSet<Integer>();
    int crowd;
    int tried;
    int drifts;
    double sure;
    boolean drifting;
    boolean further;
    boolean runsUp;
    Boolean webs;
    Boolean wet;
    List<StepLand.Node> around;
    List<StepArrival> pieces;
    WildArrival wild;
    StepArrival askedFrom;
    StepMap.Step asked;
    Set<StepMap.Step> toward;

    StepArrival(StepLand.Node node, FastPlayer player) {
        this(null, node, player, new int[0], new float[0]);
    }

    StepArrival(StepArrival before, StepLand.Node node, FastPlayer player, int[] keys, float[] yaws) {
        this.before = before;
        this.node = node;
        this.player = player;
        this.keys = keys;
        this.yaws = yaws;
        this.tick = before == null ? 0 : before.tick + keys.length;
    }

    void asks(StepArrival via, StepMap.Step step) {
        askedFrom = via;
        asked = step;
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

    boolean springs() {
        return player.onGround && player.motionY > Movement189.jumpMotion(player.jumpBoost);
    }

    boolean near(FastPlayer other) {
        return Math.hypot(player.posX - other.posX, player.posZ - other.posZ) < APART;
    }

    boolean leadsTo(StepMap.Step step) {
        return (toward == null || toward.stream().anyMatch(onward -> onward.to == step.to)) && (!node.swims() || swims() || StepFlight.reaches(player, step.to));
    }

    private boolean swims() {
        double[] around = StepBlocks.around((int) Math.floor(node.x), (int) Math.floor(node.z));
        double x = player.posX + player.motionX;
        double z = player.posZ + player.motionZ;
        return x > around[0] && x < around[1] && z > around[2] && z < around[3];
    }

    boolean covers(StepArrival later) {
        FastPlayer a = player;
        FastPlayer b = later.player;
        return tick <= later.tick && (toward == null || later.toward != null && toward.containsAll(later.toward)) && Math.abs(a.posX - b.posX) + Math.abs(a.posZ - b.posZ) < SAME_PLACE && Math.abs(a.posY - b.posY) < SAME_HEIGHT
                && Math.abs(a.motionX - b.motionX) + Math.abs(a.motionZ - b.motionZ) < SAME_SPEED && Math.abs(a.motionY - b.motionY) < SAME_SPEED;
    }
}
