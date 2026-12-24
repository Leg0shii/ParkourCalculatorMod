package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;

public final class RouteBound {

    static final double CLOSE = 0.02;
    private static final double NO_ROOM = 1.0e-7;
    private static final int SIDE = 7;
    private static final int SPARE = 2;
    private static final double FASTEST = 0.5;
    private static final double RISING = 0.35;
    private static final double RUNNING = 0.36;
    private static final int AROUND = 8;
    static final String DETOURS = ", detours outside the searched blocks";
    private static final double MOST_PER_TICK = 1.0;

    private static final class Length {
        final List<DoubleSupplier> climbs = new ArrayList<DoubleSupplier>();
        final List<DoubleSupplier> slips = new ArrayList<DoubleSupplier>();
        int settled;
        int whole;
        boolean cut;
        double nearest = Double.MAX_VALUE;
        double slipped = Double.MAX_VALUE;
    }

    private final Map<Integer, Length> lengths = new TreeMap<Integer, Length>();
    private String unseen = "";
    private String doubt = "";
    private boolean checked;
    private int first = -1;
    private int tried;
    private int known;

    static String unseen(FastWorld world, FastWorld[] timeline, FastPlayer origin, AABB goal, int ticks, BooleanSupplier stopped) {
        AABB area = PlanArea.closed(goal, origin);
        int[] low = {edge(origin.posX, area.min.x, -1), edge(origin.posY, area.min.y, -1), edge(origin.posZ, area.min.z, -1)};
        int[] high = {edge(origin.posX, area.max.x, 1), edge(origin.posY, area.max.y, 1), edge(origin.posZ, area.max.z, 1)};
        StringBuilder out = new StringBuilder();
        if (leastByWater(world, low, high, origin, goal) - SPARE < ticks) {
            PlanMap wet = new PlanMap(world, origin, goal, true);
            int swims = wet.kicks() ? new PlanForward(wet, ticks - 1, stopped).seekGoal() : -1;
            if (swims >= 0 || stopped.getAsBoolean()) {
                out.append(", by water perhaps ").append(swims);
            }
        }
        FastWorld seen = world;
        boolean changes = false;
        for (int t = 1; timeline != null && !changes && t < timeline.length && t <= ticks; t++) {
            changes = timeline[t] != seen && differs(world, timeline[t], low, high);
            seen = timeline[t];
        }
        out.append(changes ? ", blocks change" : "").append(new PlanEffects(origin).any ? ", movement effects" : "");
        return out.toString();
    }

    static int leastByWater(FastWorld world, FastPlayer origin, AABB goal) {
        AABB area = PlanArea.closed(goal, origin);
        int[] low = {edge(origin.posX, area.min.x, -1), edge(origin.posY, area.min.y, -1), edge(origin.posZ, area.min.z, -1)};
        int[] high = {edge(origin.posX, area.max.x, 1), edge(origin.posY, area.max.y, 1), edge(origin.posZ, area.max.z, 1)};
        return leastByWater(world, low, high, origin, goal);
    }

    private static int leastByWater(FastWorld world, int[] low, int[] high, FastPlayer origin, AABB goal) {
        double least = Integer.MAX_VALUE;
        double fastest = new PlanEffects(origin).fastest(FASTEST);
        for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
            for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
                    if ((world.at(x, y, z).flags & BlockKind.WATER) != 0) {
                        double to = Far.of(gap(origin.posX, origin.posX, x), gap(origin.posZ, origin.posZ, z)) / fastest;
                        double on = Far.of(gap(goal.min.x, goal.max.x, x), gap(goal.min.z, goal.max.z, z)) / fastest;
                        least = Math.min(least, Math.max(to, falling(origin.posY - y - 1.0)) + Math.max(on, (goal.min.y - y - 1.0) / RISING));
                    }
                }
            }
        }
        return (int) least;
    }

    static PlanForward detours(FastWorld world, FastPlayer origin, AABB goal, int ticks, PlanMap map, BooleanSupplier stopped) {
        if (leastOutside(world, map, origin, goal, false) > ticks) {
            return null;
        }
        PlanForward ways;
        try {
            ways = new PlanForward(new PlanMap(world, map.timed, origin, goal, false, AROUND, new PlanStop(stopped)), ticks, stopped);
        } catch (CancellationException e) {
            return null;
        }
        return leastOutside(world, map, origin, goal, true) <= ticks || strays(ways, ticks, map) ? ways : null;
    }

    private static boolean strays(PlanForward ways, int ticks, PlanMap map) {
        for (PlanCells[] left : ways.remaining(ticks)) {
            for (int s = 0; left != null && s < left.length; s++) {
                if (left[s] != null && ways.map.outside(map, s, left[s])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int leastOutside(FastWorld world, PlanMap map, FastPlayer origin, AABB goal, boolean ladders) {
        double least = Integer.MAX_VALUE;
        double running = new PlanEffects(origin).fastest(RUNNING);
        int[] low = map.low;
        int[] high = map.high;
        for (int z = Math.max(low[2] - AROUND, world.minZ()); z <= Math.min(high[2] + AROUND, world.maxZ()); z++) {
            for (int x = Math.max(low[0] - AROUND, world.minX()); x <= Math.min(high[0] + AROUND, world.maxX()); x++) {
                double way = Far.of(gap(origin.posX, origin.posX, x), gap(origin.posZ, origin.posZ, z)) + Far.of(gap(goal.min.x, goal.max.x, x), gap(goal.min.z, goal.max.z, z));
                if (way / running >= least) {
                    continue;
                }
                boolean beside = x < low[0] || x > high[0] || z < low[2] || z > high[2];
                for (int y = Math.max(low[1] - AROUND, world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                    if ((beside || y < low[1]) && (ladders ? (world.at(x, y, z).flags & BlockKind.LADDER) != 0 : world.at(x, y, z).boxes.length > 0)) {
                        double falls = falling(origin.posY - y - 1.0);
                        double rises = Math.max(0.0, (goal.min.y - y - 1.0) / RISING);
                        least = Math.min(least, Math.max(way / running, falls + rises));
                    }
                }
            }
        }
        return (int) least;
    }

    static double least(FastPlayer from, AABB goal) {
        double x = Math.max(0.0, Math.max(goal.min.x - from.posX, from.posX - goal.max.x));
        double z = Math.max(0.0, Math.max(goal.min.z - from.posZ, from.posZ - goal.max.z));
        double height = goal.min.y - from.posY;
        return Math.max(Far.of(x, z) / new PlanEffects(from).fastest(RUNNING), height > 0.0 ? height / RISING : falling(-height));
    }

    static boolean outOfReach(FastPlayer origin, AABB goal, int ticks) {
        double x = Math.max(0.0, Math.max(goal.min.x - origin.posX, origin.posX - goal.max.x));
        double z = Math.max(0.0, Math.max(goal.min.z - origin.posZ, origin.posZ - goal.max.z));
        return Math.max(Far.of(x, z), goal.min.y - origin.posY) > ticks * MOST_PER_TICK;
    }

    private static double gap(double from, double to, int block) {
        return Math.max(0.0, Math.max(block - to, from - block - 1.0));
    }

    private static int falling(double height) {
        int ticks = 0;
        double motion = 0.0;
        for (double left = height; left > 0.0 && ticks < 200; ticks++) {
            motion = (motion - 0.08) * 0.98;
            left += motion;
        }
        return ticks;
    }

    private static int edge(double at, double goal, int way) {
        double far = Double.isNaN(goal) || Double.isInfinite(goal) || (goal - at) * way < 0.0 ? at : goal;
        return WindowScene.floor(far) + way * SIDE;
    }

    private static boolean differs(FastWorld a, FastWorld b, int[] low, int[] high) {
        for (int y = Math.max(low[1], a.minY()); y <= Math.min(high[1], a.maxY()); y++) {
            for (int z = Math.max(low[2], a.minZ()); z <= Math.min(high[2], a.maxZ()); z++) {
                for (int x = Math.max(low[0], a.minX()); x <= Math.min(high[0], a.maxX()); x++) {
                    if (!a.at(x, y, z).equals(b.at(x, y, z))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    synchronized void opens(int firstPossible) {
        first = firstPossible;
    }

    synchronized void unseen(String what) {
        unseen = what;
        checked = true;
    }

    synchronized void doubt(String what) {
        doubt = what;
    }

    synchronized void climbs(int ticks, boolean slips, DoubleSupplier misses) {
        (slips ? length(ticks).slips : length(ticks).climbs).add(misses);
    }

    synchronized void cut(int ticks) {
        length(ticks).cut = true;
    }

    synchronized void missed(int ticks, boolean slips, double miss) {
        Length length = length(ticks);
        if (slips) {
            length.slipped = miss > NO_ROOM ? Math.min(length.slipped, miss) : length.slipped;
        } else {
            length.nearest = miss > NO_ROOM ? Math.min(length.nearest, miss) : length.nearest;
        }
    }

    void again(PlanWhole whole, int under, BooleanSupplier stopped) {
        if (!settles(under)) {
            return;
        }
        for (int ticks = Math.max(1, first); ticks < under && !stopped.getAsBoolean(); ticks++) {
            int before;
            synchronized (this) {
                before = length(ticks).climbs.size();
            }
            PlanWhole.Misses misses = whole.misses(ticks, stopped);
            if (!misses.open.isEmpty() && whole.lands(ticks, stopped)) {
                return;
            }
            boolean settled = misses.finished && !misses.cut && misses.unsettled == 0 && misses.open.isEmpty();
            synchronized (this) {
                length(ticks).settled = settled && misses.ways > 0 ? before : length(ticks).settled;
                length(ticks).whole = misses.open.size();
                length(ticks).nearest = settled && misses.ways > 0 ? Double.MAX_VALUE : length(ticks).nearest;
                length(ticks).cut |= !settled && misses.open.isEmpty();
            }
        }
    }

    private synchronized boolean settles(int under) {
        for (Map.Entry<Integer, Length> e : lengths.entrySet()) {
            if (e.getKey() < under && e.getValue().cut) {
                return false;
            }
        }
        return first >= 0;
    }

    synchronized void again() {
        tried = 0;
    }

    synchronized boolean wasTried(int ticks) {
        return tried >= ticks;
    }

    synchronized void tried(int under) {
        tried = Math.max(tried, under);
    }

    synchronized void landed(int ticks) {
        known = known == 0 ? ticks : Math.min(known, ticks);
    }

    synchronized boolean triedUnder(int ticks) {
        return ticks > 0 && tried >= ticks && open(ticks).isEmpty();
    }

    public synchronized boolean ranDry(int ticks) {
        return known > 0 && known <= ticks && tried >= ticks && unseen.isEmpty() && doubt.isEmpty() && uncut(ticks);
    }

    private boolean uncut(int ticks) {
        for (Map.Entry<Integer, Length> e : lengths.entrySet()) {
            if (e.getKey() < ticks && e.getValue().cut) {
                return false;
            }
        }
        return true;
    }

    public synchronized boolean shortest(int ticks) {
        return checked && known > 0 && known <= ticks && triedUnder(ticks);
    }

    public synchronized String note(int ticks) {
        if (shortest(ticks)) {
            return "shortest for the known moves";
        }
        if (ticks <= 0 || first < 0) {
            return "no bound";
        }
        String open = open(ticks);
        return String.format(Locale.ROOT, "open under %d%s%s%s", ticks, tried < ticks ? ", search not done, first possible " + first : "",
                open, known == 0 || known > ticks ? ", route not found by plans" : checked ? "" : ", not checked");
    }

    private String open(int ticks) {
        StringBuilder out = new StringBuilder(unseen).append(doubt);
        for (Map.Entry<Integer, Length> e : lengths.entrySet()) {
            Length length = e.getValue();
            if (e.getKey() >= ticks) {
                break;
            }
            int climbs = 0;
            double climbed = Double.MAX_VALUE;
            for (DoubleSupplier climb : length.climbs.subList(length.settled, length.climbs.size())) {
                double miss = climb.getAsDouble();
                climbs += miss < CLOSE ? 1 : 0;
                climbed = Math.min(climbed, miss);
            }
            double slipped = length.slipped;
            for (DoubleSupplier slip : length.slips) {
                slipped = Math.min(slipped, slip.getAsDouble());
            }
            if (climbs > 0 || length.whole > 0 || length.cut || length.nearest < CLOSE || slipped < CLOSE) {
                out.append(", ").append(e.getKey()).append(':');
                out.append(climbs > 0 ? String.format(Locale.ROOT, " %d of %d ladder plans, nearest %.4f", climbs, length.climbs.size(), climbed) : "");
                out.append(length.whole > 0 ? String.format(Locale.ROOT, " %d whole plans", length.whole) : "");
                out.append(length.cut ? " list cut" : "");
                out.append(slipped < CLOSE ? String.format(Locale.ROOT, " let go and caught again, miss %.4f", slipped) : "");
                out.append(length.nearest < CLOSE ? String.format(Locale.ROOT, " miss %.4f", length.nearest) : "");
            }
        }
        return out.toString();
    }

    private Length length(int ticks) {
        return lengths.computeIfAbsent(ticks, k -> new Length());
    }
}
