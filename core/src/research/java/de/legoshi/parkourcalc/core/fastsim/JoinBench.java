package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

final class JoinBench {

    private static final double WIDE = 4.0;
    private static final double EXACT = 1.0e-9;

    private static final boolean PLAIN = Boolean.getBoolean("pkc.join.plain");

    private JoinBench() {
    }

    private static final class Rows {
        final String name;
        final int[] keys;
        final float[] yaws;
        FastPlayer[] states;

        Rows(String flat) {
            String[] parts = flat.trim().split(" ");
            name = "";
            keys = new int[parts.length / 2];
            yaws = new float[keys.length];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = Integer.parseInt(parts[2 * i]);
                yaws[i] = Float.parseFloat(parts[2 * i + 1]);
            }
        }

        Rows(Path file) throws java.io.IOException {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            name = file.getFileName().toString().replaceAll(".*\\.", "");
            keys = new int[lines.size()];
            yaws = new float[lines.size()];
            for (int i = 0; i < keys.length; i++) {
                int gap = lines.get(i).indexOf(' ');
                keys[i] = SwapBench.keys(lines.get(i).substring(0, gap));
                yaws[i] = Float.parseFloat(lines.get(i).substring(gap + 1));
            }
        }
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p) throws Exception {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        IntFunction<FastWorld> worlds = t -> p.timeline == null ? p.world : p.timeline[Math.min(t, p.timeline.length - 1)];
        List<Rows> routes = new ArrayList<Rows>();
        for (String file : System.getProperty("pkc.join.files").split(",")) {
            Rows r = new Rows(Paths.get(file));
            r.states = play(worlds, start, 0, r.keys, r.yaws);
            routes.add(r);
        }
        if (System.getProperty("pkc.join.asks") != null) {
            asks(worlds, start);
            return new RouteBenchSuite.Result();
        }
        int rounds = Integer.getInteger("pkc.join.rounds", 2);
        boolean told = Boolean.getBoolean("pkc.join.note");
        for (int round = 0; round < rounds; round++) {
            boolean last = round == rounds - 1;
            int asked = 0;
            int joined = 0;
            int kept = 0;
            int could = 0;
            int false_ = 0;
            java.util.Set<String> seen = new java.util.HashSet<String>();
            long nanos = 0L;
            long most = 0L;
            for (Rows a : routes) {
                for (Rows b : routes) {
                    if (a == b || b.name.startsWith("w")) {
                        continue;
                    }
                    int since = 0;
                    for (int s = 1; s < a.keys.length; s++) {
                        if (!lands(a.states, s)) {
                            continue;
                        }
                        int onto = same(worlds, a.states, s, b.states, since);
                        if (onto < 0) {
                            continue;
                        }
                        since = onto + 1;
                        double far = apart(a.states[s], b.states[onto]);
                        if (s >= onto || far < EXACT || onto > b.keys.length - 14 || !seen.add(a.states[s].posX + " " + a.states[s].posZ + " " + s + " " + b.states[onto].posX + " " + b.states[onto].posZ)) {
                            continue;
                        }
                        asked++;
                        could += onto - s;
                        long t0 = System.nanoTime();
                        RowsJoin.Result hit = PLAIN ? plain(worlds, b, a.states[s], s, onto) : RowsJoin.join(worlds, b.states, b.keys, b.yaws, a.states[s].copy(), s, onto, b.keys.length);
                        long took = System.nanoTime() - t0;
                        nanos += took;
                        most = Math.max(most, took);
                        boolean good = false;
                        if (hit.keys != null) {
                            FastPlayer[] end = play(worlds, a.states[s].copy(), s, hit.keys, hit.yaws);
                            good = apart(end[end.length - 1], b.states[b.keys.length]) < 0.05 && Math.abs(end[end.length - 1].posY - b.states[b.keys.length].posY) < 1.0e-6;
                            false_ += good ? 0 : 1;
                        }
                        int gain = good ? b.keys.length - s - hit.keys.length : 0;
                        joined += gain > 0 ? 1 : 0;
                        kept += gain;
                        if (last && told) {
                            System.out.printf(Locale.ROOT, "%s at %d onto %s %d gain %d far %.2f (%.2f, v %.3f) -> %s %d in %.0f ms %s%n", a.name, s, b.name, onto, onto - s, far,
                                    Math.hypot(a.states[s].posX - b.states[onto].posX, a.states[s].posZ - b.states[onto].posZ),
                                    Math.hypot(a.states[s].motionX - b.states[onto].motionX, a.states[s].motionZ - b.states[onto].motionZ), good ? "JOIN" : hit.keys != null ? "FALSE" : "none", gain, took / 1.0e6, hit.note);
                        }
                    }
                }
            }
            System.out.printf(Locale.ROOT, "JOINS %d of %d, ticks %d of %d, false %d, %.1f ms mean, %.1f ms most%n", joined, asked, kept, could, false_, nanos / 1.0e6 / Math.max(1, asked), most / 1.0e6);
        }
        return new RouteBenchSuite.Result();
    }

    private static void asks(IntFunction<FastWorld> worlds, FastPlayer start) throws Exception {
        for (int round = 0; round < 2; round++) {
            for (String line : Files.readAllLines(Paths.get(System.getProperty("pkc.join.asks")), StandardCharsets.UTF_8)) {
                String[] parts = line.split(";");
                int onto = Integer.parseInt(parts[0]);
                Rows a = new Rows(parts[1]);
                Rows b = new Rows(parts[2]);
                a.states = play(worlds, start, 0, a.keys, a.yaws);
                b.states = play(worlds, start, 0, b.keys, b.yaws);
                int s = a.keys.length;
                FastPlayer at = a.states[s];
                long t0 = System.nanoTime();
                RowsJoin.Result hit = PLAIN ? plain(worlds, b, at, s, onto) : RowsJoin.join(worlds, b.states, b.keys, b.yaws, at, s, onto, b.keys.length);
                double took = (System.nanoTime() - t0) / 1.0e6;
                if (round == 1) {
                    StringBuilder other = new StringBuilder();
                    for (int t = s; t <= onto + 40 && t < b.keys.length; t++) {
                        if (lands(b.states, t) && Math.abs(b.states[t].posY - at.posY) < 1.0e-6 && Math.hypot(b.states[t].posX - at.posX, b.states[t].posZ - at.posZ) < WIDE) {
                            other.append(String.format(Locale.ROOT, " %d:%.2f", t, apart(at, b.states[t])));
                        }
                    }
                    System.out.printf(Locale.ROOT, "ASK %d onto %d far %.2f -> %s in %.0f ms, landings%s, %s%n", s, onto, apart(at, b.states[onto]), hit.keys == null ? "none" : "gain " + (b.keys.length - s - hit.keys.length), took, other, hit.note);
                    System.out.println("   " + at.describe() + "\n   " + b.states[onto].describe());
                }
            }
        }
    }

    private static RowsJoin.Result plain(IntFunction<FastWorld> worlds, Rows b, FastPlayer at, int tick, int to) {
        RowsJoin.Result out = new RowsJoin.Result();
        int most = Math.min(70, b.keys.length - to - 1);
        FastWorld[] later = new FastWorld[most];
        for (int i = 0; i < most; i++) {
            later[i] = worlds.apply(tick + i);
        }
        if (apart(at, b.states[to]) > 1.2) {
            return out;
        }
        RowsReturn.Result hit = RowsReturn.back(later, at.copy(), Arrays.copyOfRange(b.keys, to, to + most), Arrays.copyOfRange(b.yaws, to, to + most), Arrays.copyOfRange(b.states, to, to + most + 1), 1, most);
        if (hit.keys != null) {
            out.keys = Arrays.copyOfRange(b.keys, to, b.keys.length);
            out.yaws = Arrays.copyOfRange(b.yaws, to, b.keys.length);
            System.arraycopy(hit.keys, 0, out.keys, 0, hit.ticks);
            System.arraycopy(hit.yaws, 0, out.yaws, 0, hit.ticks);
        }
        return out;
    }

    private static int same(IntFunction<FastWorld> worlds, FastPlayer[] a, int s, FastPlayer[] b, int since) {
        double[] top = Ledge.under(worlds.apply(s - 1), a[s], a[s - 1]);
        int best = -1;
        for (int t = Math.max(1, since); t < b.length - 1; t++) {
            if (lands(b, t) && Math.abs(a[s].posY - b[t].posY) < 1.0e-6 && Math.hypot(a[s].posX - b[t].posX, a[s].posZ - b[t].posZ) < WIDE && Math.abs(t - s) < 60) {
                double[] other = Ledge.under(worlds.apply(t - 1), b[t], b[t - 1]);
                if (top == null || other == null || top[0] < other[1] && other[0] < top[1] && top[2] < other[3] && other[2] < top[3]) {
                    best = best < 0 ? t : best;
                }
            }
        }
        return best;
    }

    private static boolean lands(FastPlayer[] s, int t) {
        return s[t].onGround && !s[t - 1].onGround;
    }

    private static double apart(FastPlayer a, FastPlayer b) {
        return Math.hypot(a.posX - b.posX, a.posZ - b.posZ) + 5.0 * Math.hypot(a.motionX - b.motionX, a.motionZ - b.motionZ);
    }

    private static FastPlayer[] play(IntFunction<FastWorld> worlds, FastPlayer from, int tick, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(worlds.apply(tick));
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        FastPlayer p = from.copy();
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds.apply(tick + i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }
}
