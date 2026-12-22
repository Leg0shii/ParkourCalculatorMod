package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

public final class FieldBench {

    private FieldBench() {
    }

    public static String run(BlockGrid grid, Vec3dCore start, AABB goal, int margin, int below, DistanceField.Costs costs) {
        int rounds = Integer.getInteger("pkc.field.rounds", 20);
        DistanceFieldReference.Costs old = new DistanceFieldReference.Costs();
        old.walk = costs.walk;
        old.swim = costs.swim;
        old.climb = costs.climb;
        old.jump = costs.jump;
        old.fall = costs.fall;
        old.drift = costs.drift;
        DistanceField field = null;
        long t0 = cpu();
        field = DistanceField.build(grid, start, goal, margin, below, costs);
        double coldNew = (cpu() - t0) / 1e6;
        t0 = cpu();
        DistanceFieldReference reference = DistanceFieldReference.build(grid, start, goal, margin, below, old);
        double coldOld = (cpu() - t0) / 1e6;
        for (int i = 0; i < rounds; i++) field = DistanceField.build(grid, start, goal, margin, below, costs);
        t0 = cpu();
        for (int i = 0; i < rounds; i++) field = DistanceField.build(grid, start, goal, margin, below, costs);
        double warmNew = (cpu() - t0) / 1e6 / rounds;
        for (int i = 0; i < rounds; i++) reference = DistanceFieldReference.build(grid, start, goal, margin, below, old);
        for (int i = 0; i < 4; i++) DistanceFieldReference.PHASE[i] = 0L;
        t0 = cpu();
        for (int i = 0; i < rounds; i++) reference = DistanceFieldReference.build(grid, start, goal, margin, below, old);
        double warmOld = (cpu() - t0) / 1e6 / rounds;
        long[] ph = DistanceFieldReference.PHASE;
        double u = 1e6 * rounds;
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "cells %d edges %d polls %d cold %.1f -> %.1f ms warm %.2f -> %.2f ms", ph[4], ph[5], ph[6],
                coldOld, coldNew, warmOld, warmNew));
        out.append(String.format(Locale.ROOT, " | old grid %.2f edges %.2f csr %.2f dijkstra %.2f", ph[0] / u, ph[1] / u, ph[2] / u, ph[3] / u));
        out.append(String.format(" | hash %016x %016x %s", digest(reference), digest(field), digest(reference) == digest(field) ? "SAME" : "DIFFERENT"));
        out.append(queries(reference, field, start, goal, margin, below));
        System.out.println("FIELD " + out);
        return "";
    }

    private static long cpu() {
        return java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
    }

    public static void main(String[] args) {
        int worlds = args.length > 0 ? Integer.parseInt(args[0]) : 2000;
        Random random = new Random(11L);
        int same = 0;
        int wrong = 0;
        long states = 0L;
        for (int i = 0; i < worlds; i++) {
            final int side = 8 + random.nextInt(12);
            final BlockGrid.Kind[] cells = new BlockGrid.Kind[side * side * side];
            double solid = random.nextDouble() * 0.35;
            double other = random.nextDouble() * 0.12;
            for (int c = 0; c < cells.length; c++) {
                double r = random.nextDouble();
                cells[c] = r < solid ? BlockGrid.Kind.SOLID : r < solid + other * 4 ? BlockGrid.Kind.values()[2 + random.nextInt(4)] : BlockGrid.Kind.OPEN;
            }
            BlockGrid grid = new BlockGrid() {
                @Override
                public Kind kind(int x, int y, int z) {
                    if (x < 0 || y < 0 || z < 0 || x >= side || y >= side || z >= side) return Kind.OPEN;
                    return cells[(y * side + z) * side + x];
                }

                @Override
                public java.util.List<AABB> boxes(int x, int y, int z) {
                    if ((x + z) % 3 == 0) return java.util.Collections.emptyList();
                    double thick = (x & 1) == 0 ? 0.125 : 0.875;
                    return java.util.Collections.singletonList(new AABB(new Vec3dCore(x, y, z + Math.min(thick, 0.875)),
                            new Vec3dCore(x + 1.0, y + 1.0, z + 1.0)));
                }
            };
            DistanceField.Costs costs = new DistanceField.Costs();
            DistanceFieldReference.Costs old = new DistanceFieldReference.Costs();
            if (i % 3 == 1) {
                costs.drift = old.drift = random.nextInt(8);
                costs.walk = old.walk = 1.0 + random.nextInt(9) * 0.5;
                costs.fall = old.fall = 0.5 + random.nextInt(6) * 0.5;
                costs.climb = old.climb = 1.0 + random.nextInt(8);
                costs.jump = old.jump = random.nextInt(4);
            }
            Vec3dCore start = new Vec3dCore(random.nextDouble() * side, random.nextDouble() * side, random.nextDouble() * side);
            double gx = random.nextDouble() * side;
            double gy = random.nextInt(side) + (random.nextBoolean() ? 0.0 : 0.5);
            double gz = random.nextDouble() * side;
            boolean flat = random.nextInt(5) == 0;
            AABB goal = new AABB(new Vec3dCore(random.nextInt(9) == 0 ? Double.NEGATIVE_INFINITY : gx, flat ? Double.NEGATIVE_INFINITY : gy, gz),
                    new Vec3dCore(gx + 1.0, flat || random.nextInt(9) == 0 ? Double.POSITIVE_INFINITY : gy + random.nextInt(2), gz + 1.0));
            int margin = 2 + random.nextInt(8);
            int below = 1 + random.nextInt(8);
            DistanceField field = DistanceField.build(grid, start, goal, margin, below, costs);
            DistanceFieldReference reference = DistanceFieldReference.build(grid, start, goal, margin, below, old);
            states += DistanceFieldReference.PHASE[4];
            if (digest(field) == digest(reference)) same++;
            String queries = i % 40 == 0 ? queries(reference, field, start, goal, margin, below) : "wrong 0";
            if (!queries.endsWith("wrong 0")) wrong++;
        }
        System.out.println("FIELD random worlds " + worlds + " cells " + states + " same " + same + " with wrong queries " + wrong);
    }

    static long digest(Object field) {
        try {
            long h = 17L;
            for (String name : new String[]{"dist", "via", "support", "kinds", "targets", "maxFinite", "x0", "y0", "z0", "sx", "sy", "sz"}) {
                Field f = field.getClass().getDeclaredField(name);
                f.setAccessible(true);
                Object v = f.get(field);
                long part;
                if (v instanceof float[]) part = hash((float[]) v);
                else if (v instanceof int[]) part = hash((int[]) v);
                else if (v instanceof byte[]) part = name.equals("support") ? 0L : Arrays.hashCode((byte[]) v);
                else if (v instanceof BlockGrid.Kind[]) part = hash((BlockGrid.Kind[]) v);
                else if (v instanceof double[][]) part = Arrays.deepHashCode((double[][]) v);
                else part = v.hashCode();
                h = h * 1000003L + part;
            }
            return h;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static long hash(float[] v) {
        long h = 7L;
        for (float f : v) h = h * 1000003L + Float.floatToIntBits(f);
        return h;
    }

    private static long hash(int[] v) {
        long h = 7L;
        for (int f : v) h = h * 1000003L + f;
        return h;
    }

    private static long hash(BlockGrid.Kind[] v) {
        long h = 7L;
        for (BlockGrid.Kind k : v) h = h * 31L + k.ordinal();
        return h;
    }

    private static String queries(DistanceFieldReference reference, DistanceField field, Vec3dCore start, AABB goal, int margin, int below) {
        Random random = new Random(5L);
        int count = 200000;
        RouteProbe[] probes = new RouteProbe[count];
        double gx = Double.isInfinite(goal.min.x) ? start.x : (goal.min.x + goal.max.x) * 0.5;
        double gy = Double.isInfinite(goal.min.y) ? start.y : goal.min.y;
        double gz = Double.isInfinite(goal.min.z) ? start.z : (goal.min.z + goal.max.z) * 0.5;
        Vec3dCore still = new Vec3dCore(0, 0, 0);
        for (int i = 0; i < count; i++) {
            double t = random.nextDouble();
            double wide = i % 8 == 0 ? margin + 3 : 4;
            double x = start.x + (gx - start.x) * t + (random.nextDouble() * 2 - 1) * wide;
            double z = start.z + (gz - start.z) * t + (random.nextDouble() * 2 - 1) * wide;
            double y = start.y + (gy - start.y) * t + (i % 8 == 0 ? (random.nextDouble() * 2 - 1) * (below + 3) : random.nextDouble() * 5 - 2);
            if (i % 3 == 0) y = Math.floor(y);
            if (i % 5 == 0) x = Math.floor(x) + (i % 2 == 0 ? 0.3 : 0.7);
            if (i % 7 == 0) z = Math.floor(z) + (i % 2 == 0 ? 0.3 : 0.7);
            probes[i] = new RouteProbe(new Vec3dCore(x, y, z), still, i % 3 == 0, false, false, false, Medium.NONE, 0f);
        }
        int wrong = 0;
        for (RouteProbe p : probes) {
            if (Double.doubleToLongBits(reference.distance(p)) != Double.doubleToLongBits(field.distance(p))) wrong++;
            if (!Arrays.equals(reference.waypoint(p), field.waypoint(p))) wrong++;
        }
        double sum = 0.0;
        double[] ns = new double[4];
        probes = Arrays.copyOf(probes, 2000);
        int rounds = 600;
        for (int r = 0; r < rounds; r++) {
            if (r == rounds / 2) Arrays.fill(ns, 0.0);
            long t0 = cpu();
            for (RouteProbe p : probes) sum += reference.distance(p);
            long t1 = cpu();
            for (RouteProbe p : probes) sum += field.distance(p);
            long t2 = cpu();
            for (RouteProbe p : probes) if (reference.waypoint(p) != null) sum++;
            long t3 = cpu();
            for (RouteProbe p : probes) if (field.waypoint(p) != null) sum++;
            long t4 = cpu();
            ns[0] += t1 - t0;
            ns[1] += t2 - t1;
            ns[2] += t3 - t2;
            ns[3] += t4 - t3;
        }
        double u = rounds / 2 * 2000.0;
        return String.format(Locale.ROOT, " | distance %.0f -> %.0f ns waypoint %.0f -> %.0f ns, %d queries wrong %d%s", ns[0] / u, ns[1] / u, ns[2] / u,
                ns[3] / u, count * 2, wrong, sum == 0.125 ? "!" : "");
    }
}
