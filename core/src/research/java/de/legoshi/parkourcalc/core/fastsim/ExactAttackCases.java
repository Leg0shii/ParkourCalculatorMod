package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

final class ExactAttackCases {

    private static final int ROOM = 6;

    private static final class Route {
        String name;
        FastWorld[] times;
        List<FastPlayer> path;
        int[] keys;
        float[] yaws;
    }

    private final List<Route> routes = new ArrayList<Route>();

    ExactAttackCases(Path table, Path rows, String only) throws Exception {
        Map<String, SaveFile> saves = new HashMap<String, SaveFile>();
        Map<String, FastWorld> worlds = new HashMap<String, FastWorld>();
        Set<String> wanted = new HashSet<String>(Arrays.asList(only.split(",")));
        for (String line : Files.readAllLines(table, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            if (!only.isEmpty() && !wanted.contains(f[0])) continue;
            try {
                SaveFile save = saves.get(f[2]);
                if (save == null) saves.put(f[2], save = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(f[2])), StandardCharsets.UTF_8)));
                FastWorld world = worlds.get(f[3]);
                if (world == null) worlds.put(f[3], world = FastParityRun.loadWorld(Paths.get(f[3])));
                RouteBenchSuite.Problem p = RouteBenchSuite.problem(save, world, FastParityRun.loadOverrides(f[4]), (f[0] + " " + f[1]).split("\\s+"), 1);
                read(f[0], p, rows);
            } catch (Exception e) {
                System.out.println("NO CASE " + f[0] + " " + e);
            }
        }
        System.out.println("ROUTES " + routes.size());
    }

    private void read(String name, RouteBenchSuite.Problem p, Path rows) throws Exception {
        try (DirectoryStream<Path> all = Files.newDirectoryStream(rows, name + "-*.route")) {
            for (Path file : all) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                Route r = new Route();
                r.name = file.getFileName().toString();
                r.keys = new int[lines.size()];
                r.yaws = new float[lines.size()];
                for (int i = 0; i < r.keys.length; i++) {
                    String[] f = lines.get(i).trim().split(" ");
                    r.keys[i] = Integer.parseInt(f[0]);
                    r.yaws[i] = Float.parseFloat(f[1]);
                }
                ExactAttackWitness w = new ExactAttackWitness();
                w.times = p.timeline == null ? new FastWorld[] {p.world} : p.timeline;
                w.start = ((FastSimulator.State) p.start).player.copy();
                w.keys = r.keys;
                w.yaws = r.yaws;
                r.times = w.times;
                r.path = w.path();
                routes.add(r);
            }
        }
    }

    ExactAttackWitness next(Random random, int shortest, int longest) {
        Route r = routes.get(random.nextInt(routes.size()));
        for (int attempt = 0; attempt < 40; attempt++) {
            int ticks = Math.min(shortest + random.nextInt(longest - shortest + 1), r.keys.length);
            int from = random.nextInt(r.keys.length - ticks + 1);
            FastPlayer start = r.path.get(from);
            FastPlayer end = r.path.get(from + ticks);
            if (start.inWater || start.inWeb || !end.onGround) continue;
            ExactAttackWitness w = new ExactAttackWitness();
            w.start = start.copy();
            w.keys = Arrays.copyOfRange(r.keys, from, from + ticks);
            w.yaws = Arrays.copyOfRange(r.yaws, from, from + ticks);
            w.times = cropped(r, from, ticks);
            w.label = "case " + r.name + " from " + from;
            List<FastPlayer> path = w.path();
            FastPlayer last = path.get(ticks);
            if (!last.onGround || !w.stands(ticks, last)) continue;
            return w;
        }
        return null;
    }

    private static FastWorld[] cropped(Route r, int from, int ticks) {
        double[] low = {1e9, 1e9, 1e9};
        double[] high = {-1e9, -1e9, -1e9};
        for (int t = from; t <= from + ticks; t++) {
            FastPlayer p = r.path.get(t);
            double[] at = {p.posX, p.posY, p.posZ};
            for (int i = 0; i < 3; i++) {
                low[i] = Math.min(low[i], at[i]);
                high[i] = Math.max(high[i], at[i]);
            }
        }
        Map<FastWorld, FastWorld> made = new IdentityHashMap<FastWorld, FastWorld>();
        FastWorld[] out = new FastWorld[r.times.length == 1 ? 1 : ticks + 1];
        for (int t = 0; t < out.length; t++) {
            FastWorld big = r.times[Math.min(from + t, r.times.length - 1)];
            FastWorld small = made.get(big);
            if (small == null) {
                small = new FastWorld(ProofWalks.floor(low[0]) - ROOM, ProofWalks.floor(low[1]) - ROOM, ProofWalks.floor(low[2]) - ROOM,
                        ProofWalks.floor(high[0]) + ROOM, ProofWalks.floor(high[1]) + ROOM, ProofWalks.floor(high[2]) + ROOM);
                for (int x = small.minX(); x <= small.maxX(); x++) {
                    for (int y = small.minY(); y <= small.maxY(); y++) {
                        for (int z = small.minZ(); z <= small.maxZ(); z++) {
                            BlockKind kind = big.at(x, y, z);
                            if (!kind.has(BlockKind.AIR)) small.set(x, y, z, kind);
                        }
                    }
                }
                made.put(big, small);
            }
            out[t] = small;
        }
        if (made.size() == 1) return new FastWorld[] {out[0]};
        return out;
    }
}
