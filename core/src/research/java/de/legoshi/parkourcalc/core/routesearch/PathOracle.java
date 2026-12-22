package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastParityRun;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.PathOracleTas;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class PathOracle {

    private PathOracle() {
    }

    static void blocks(PrintWriter log, PathOracleMaker.Path path, int tick) {
        FastPlayer p = path.states[tick];
        for (int y = WindowScene.floor(p.posY) + 2; y >= WindowScene.floor(p.posY) - 2; y--) {
            for (int z = WindowScene.floor(p.posZ) - 1; z <= WindowScene.floor(p.posZ) + 1; z++) {
                for (int x = WindowScene.floor(p.posX) - 1; x <= WindowScene.floor(p.posX) + 1; x++) {
                    BlockKind k = path.world.at(x, y, z);
                    if (k.boxCount > 0) {
                        log.println("   block " + x + " " + y + " " + z + " " + k.id.replace("minecraft:", "") + ":" + k.meta + " " + Arrays.toString(k.boxes));
                    }
                }
            }
        }
    }

    private static List<PathOracleMaker.Path> stretches(FastWorld world, List<FastParityRun.OverrideRow> overrides) throws Exception {
        String tas = System.getProperty("pkc.oracle.tas");
        if (tas == null) {
            return null;
        }
        SaveFile file = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tas)), StandardCharsets.UTF_8));
        List<PathOracleMaker.Path> out = new ArrayList<PathOracleMaker.Path>();
        int all = 0;
        for (PathOracleTas.Stretch s : PathOracleTas.stretches(file, FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world"))), overrides)) {
            PathOracleMaker.Path path = new PathOracleMaker.Path();
            path.world = s.world;
            path.start = s.start;
            path.keys = s.keys;
            path.yaws = s.yaws;
            path.states = PathOracleMaker.play(s.world, s.start, s.keys, s.yaws);
            path.name = "@" + s.from;
            FastPlayer end = path.states[path.ticks()];
            all++;
            if (Math.abs(end.posX - s.end.posX) < 1.0e-6 && Math.abs(end.posZ - s.end.posZ) < 1.0e-6 && Math.abs(end.posY - s.end.posY) < 1.0e-6 && end.onGround) {
                out.add(path);
            }
        }
        System.out.println(out.size() + " of " + all + " stretches of the TAS replay on the model");
        return out;
    }

    private static void swap(FastWorld world, String names, int share) {
        if (names.isEmpty()) {
            return;
        }
        String[] name = names.split(",");
        double[] whole = {0, 0, 0, 1, 1, 1};
        for (int x = world.minX(); x <= world.maxX(); x++) {
            for (int y = world.minY(); y <= world.maxY(); y++) {
                for (int z = world.minZ(); z <= world.maxZ(); z++) {
                    Random random = new Random((x * 73856093L ^ y * 19349663L ^ z * 83492791L) * 31L);
                    random.nextInt();
                    if (Arrays.equals(world.at(x, y, z).boxes, whole) && random.nextInt(100) < share) {
                        String kind = name[random.nextInt(name.length)];
                        world.set(x, y, z, BlockKind.of("minecraft:" + kind, 0, kind.contains("ice") ? 0.98F : kind.equals("slime") ? 0.8F : 0.6F,
                                kind.equals("soul_sand") ? new double[]{0, 0, 0, 1, 0.875, 1} : whole));
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        FastWorld world = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        String overrides = System.getProperty("pkc.probe.overrides");
        FastParityRun.applyOverrides(world, FastParityRun.loadOverrides(overrides), Integer.getInteger("pkc.oracle.tick", 1));
        swap(world, System.getProperty("pkc.oracle.swap", ""), Integer.getInteger("pkc.oracle.share", 30));
        final List<PathOracleMaker.Path> given = stretches(world, FastParityRun.loadOverrides(overrides));
        final int count = given == null ? Integer.getInteger("pkc.oracle.paths", 200) : given.size();
        final long seed = Long.getLong("pkc.oracle.seed", 1L);
        final int one = Integer.getInteger("pkc.oracle.one", -1);
        final String only = System.getProperty("pkc.oracle.only", "");
        final boolean solves = !"false".equals(System.getProperty("pkc.oracle.solves"));
        long began = System.nanoTime();
        final PathOracleMaker first = new PathOracleMaker(world);
        System.out.println(String.format(Locale.ROOT, "%d places to stand, %.1f s", first.spots(), (System.nanoTime() - began) / 1.0e9));
        final Map<String, AtomicInteger> tally = new TreeMap<String, AtomicInteger>();
        final PrintWriter log = new PrintWriter(System.getProperty("pkc.oracle.out", "/tmp/oracle.txt"), "UTF-8");
        final AtomicInteger next = new AtomicInteger(Math.max(0, one));
        final AtomicLong nanos = new AtomicLong();
        final AtomicInteger done = new AtomicInteger();
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 0; i < (one >= 0 ? 1 : Integer.getInteger("pkc.probe.threads", 3)); i++) {
            Thread t = new Thread(() -> {
                PathOracleMaker maker = new PathOracleMaker(world);
                for (int k = next.getAndIncrement(); k < (one >= 0 ? one + 1 : count); k = next.getAndIncrement()) {
                    Random random = new Random(seed * 1_000_003L + k);
                    PathOracleMaker.Path path = given == null ? null : given.get(k);
                    while (path == null) {
                        path = maker.make(random);
                    }
                    if (!only.isEmpty() && !("," + only + ",").contains("," + k + ",")) {
                        continue;
                    }
                    if (only.isEmpty() && path.name != null && (k + seed) % Integer.getInteger("pkc.oracle.every", 1) != 0 && one < 0) {
                        continue;
                    }
                    long at = System.nanoTime();
                    PathOracleCheck.Answer a = new PathOracleCheck(path, solves).run();
                    long took = System.nanoTime() - at;
                    nanos.addAndGet(took);
                    done.incrementAndGet();
                    synchronized (tally) {
                        tally.computeIfAbsent(a.verdict.name(), v -> new AtomicInteger()).incrementAndGet();
                        if (a.verdict != PathOracleCheck.Verdict.LANDS || one >= 0) {
                            FastPlayer s = path.start;
                            log.println(String.format(Locale.ROOT, "#%d" + (path.name == null ? "" : path.name) + " %s part %d-%d of %d ladder %d first %d ms %d | %s | %s | start %.4f %.4f %.4f v %.4f %.4f%s", k, a.verdict, a.from, a.to, path.keys.length,
                                    a.ladder, a.firstPossible, took / 1000000L, a.cause, a.events, s.posX, s.posY, s.posZ, s.motionX, s.motionZ, a.text));
                            if (one >= 0) {
                                blocks(log, path, Integer.getInteger("pkc.oracle.at", path.ticks()));
                                for (int q = 0; q < path.states.length; q++) {
                                    FastPlayer p = path.states[q];
                                    log.println(String.format(Locale.ROOT, "   %d %.5f %.5f %.5f v %.4f %.4f %.4f %s%s%s m %d keys %d yaw %.2f", q, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "a",
                                            p.collidedHorizontally ? "H" : "", p.collidedVertically ? "V" : "", p.medium, q < path.keys.length ? path.keys[q] : 0, q < path.keys.length ? path.yaws[q] : 0.0F));
                                }
                            }
                        }
                    }
                }
            });
            t.start();
            crew.add(t);
        }
        for (Thread t : crew) {
            t.join();
        }
        log.close();
        System.out.println(String.format(Locale.ROOT, "%d paths, %.1f ms each, %.1f s: %s", done.get(), nanos.get() / 1.0e6 / Math.max(1, done.get()), (System.nanoTime() - began) / 1.0e9, tally));
    }
}
