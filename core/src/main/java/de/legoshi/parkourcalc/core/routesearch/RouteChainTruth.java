package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class RouteChainTruth {

    static final boolean ON = Boolean.getBoolean("pkc.route.chainTruth");
    private static final double SURE = Double.parseDouble(System.getProperty("pkc.route.truthSure", "0.12"));
    private static final double FASTEST = Double.parseDouble(System.getProperty("pkc.route.truthFastest", "0.36"));
    private static final double RIMS = 0.02;
    private static final long WORK = 100_000L;
    private static final double RISE = 1.2523;

    private final RouteChainMap map;
    private final FastWorld world;
    private final FastPlayer origin;
    private final BooleanSupplier stopped;
    private final Map<RouteChainMap.Node, AABB> wide = new HashMap<RouteChainMap.Node, AABB>();
    private final Map<List<Object>, Double> bounds = new HashMap<List<Object>, Double>();
    int asked;
    int refused;
    int rounds;
    long nanos;

    RouteChainTruth(RouteChainMap map, FastWorld world, FastPlayer origin, BooleanSupplier stopped) {
        this.map = map;
        this.world = world;
        this.origin = origin;
        this.stopped = stopped;
    }

    void walks(long budget) {
        long t0 = System.nanoTime();
        boolean goes = true;
        while (goes && System.nanoTime() - t0 < budget && !stopped.getAsBoolean()) {
            goes = false;
            rounds++;
            Set<RouteChainMap.Node> seen = new HashSet<RouteChainMap.Node>();
            RouteChainMap.Node at = map.start;
            while (at != null && at.left > 0.0 && seen.add(at) && !goes) {
                RouteChainMap.Hop next = map.best(at);
                if (next == null) {
                    break;
                }
                if (!next.refused && !next.swims && bound(at, next.to) > SURE) {
                    refused += map.refuses(at, next.to);
                    goes = true;
                }
                at = next.to;
            }
        }
        nanos += System.nanoTime() - t0;
    }

    double bound(RouteChainMap.Node from, RouteChainMap.Node to) {
        if (!from.stands() || from.bounce > 0.0 || from == to || from.cells == null || from.part == to.part && to.stands()) {
            return 0.0;
        }
        List<Object> key = Arrays.<Object>asList(from.part, to.stands() ? to.part : -1 - to.id);
        Double known = bounds.get(key);
        if (known == null) {
            known = measured(wide(from), to);
            bounds.put(key, known);
        }
        return known;
    }

    private double measured(AABB pad, RouteChainMap.Node to) {
        AABB there = to.stands() ? wide(to) : rung(to);
        double up = there.min.y - pad.min.y;
        if (to.stands() && up > RISE) {
            return Double.POSITIVE_INFINITY;
        }
        if (apart(pad, there) < 1.0) {
            return 0.0;
        }
        asked++;
        double x = (there.min.x + there.max.x) / 2.0;
        double z = (there.min.z + there.max.z) / 2.0;
        double nearX = Math.max(pad.min.x, Math.min(pad.max.x, x));
        double nearZ = Math.max(pad.min.z, Math.min(pad.max.z, z));
        double least = asks(pad, there, to, nearX, nearZ, x, z);
        if (least > SURE) {
            double farX = Math.abs(pad.min.x - x) > Math.abs(pad.max.x - x) ? pad.min.x : pad.max.x;
            double farZ = Math.abs(pad.min.z - z) > Math.abs(pad.max.z - z) ? pad.min.z : pad.max.z;
            least = Math.min(least, asks(pad, there, to, farX, farZ, x, z));
        }
        return least;
    }

    private double asks(AABB pad, AABB there, RouteChainMap.Node to, double atX, double atZ, double x, double z) {
        FastPlayer p = placed(atX, pad.min.y, atZ);
        double far = Math.max(1.0e-6, Math.sqrt((x - atX) * (x - atX) + (z - atZ) * (z - atZ)));
        p.motionX = FASTEST * (x - atX) / far;
        p.motionZ = FASTEST * (z - atZ) / far;
        p.motionY = -0.0784;
        p.onGround = true;
        RouteTailSpeed run = new RouteTailSpeed(tick -> world, p, Arrays.asList(pad, there), 0, WORK, stopped).slimy(to.bounce > 0.0);
        double bound = (to.stands() ? run : run.against(map.map.ladders[to.ladder])).apart(SURE);
        return bound == Double.POSITIVE_INFINITY ? 0.0 : bound;
    }

    private FastPlayer placed(double x, double y, double z) {
        FastPlayer p = origin.copy();
        double dx = x - p.posX;
        double dy = y - p.posY;
        double dz = z - p.posZ;
        p.posX += dx;
        p.minX += dx;
        p.maxX += dx;
        p.posY += dy;
        p.minY += dy;
        p.maxY += dy;
        p.posZ += dz;
        p.minZ += dz;
        p.maxZ += dz;
        return p;
    }

    private AABB rung(RouteChainMap.Node to) {
        PlanLadder ladder = map.map.ladders[to.ladder];
        double floor = Math.floor(to.height);
        return new AABB(new Vec3dCore(ladder.x, floor, ladder.z), new Vec3dCore(ladder.x + 1.0, floor + 1.0, ladder.z + 1.0));
    }

    private static double apart(AABB a, AABB b) {
        double x = Math.max(0.0, Math.max(b.min.x - a.max.x, a.min.x - b.max.x));
        double z = Math.max(0.0, Math.max(b.min.z - a.max.z, a.min.z - b.max.z));
        return Math.sqrt(x * x + z * z);
    }

    private AABB wide(RouteChainMap.Node node) {
        AABB known = wide.get(node);
        if (known == null) {
            double[] box = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (AABB top : map.together(node)) {
                box[0] = Math.min(box[0], top.min.x);
                box[1] = Math.min(box[1], top.min.z);
                box[2] = Math.max(box[2], top.max.x);
                box[3] = Math.max(box[3], top.max.z);
            }
            known = new AABB(new Vec3dCore(box[0] - RIMS, node.height, box[1] - RIMS), new Vec3dCore(box[2] + RIMS, node.height, box[3] + RIMS));
            wide.put(node, known);
        }
        return known;
    }

    private String way() {
        StringBuilder out = new StringBuilder();
        Set<RouteChainMap.Node> seen = new HashSet<RouteChainMap.Node>();
        for (RouteChainMap.Node at = map.start; at != null && at.left > 0.0 && seen.add(at); ) {
            RouteChainMap.Hop next = map.best(at);
            if (next == null) {
                break;
            }
            out.append(String.format(java.util.Locale.ROOT, " %s%s%.1f/%.1f/%.1f+%d%s", next.swims ? "~" : "", next.to.ladder >= 0 ? "H" : "", next.to.x, next.to.height, next.to.z, (int) next.ticks, next.refused ? "!" : ""));
            at = next.to;
        }
        return out.toString();
    }

    String note() {
        return way() + "\n" + String.format(java.util.Locale.ROOT, "truth: %d jumps asked, %d refused in %d rounds, start left %.0f, %.2f s", asked, refused, rounds, map.start.left, nanos / 1.0e9);
    }
}
