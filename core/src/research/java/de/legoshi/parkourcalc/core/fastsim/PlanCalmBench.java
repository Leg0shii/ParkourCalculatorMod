package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class PlanCalmBench {

    private PlanCalmBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p, long budget) throws Exception {
        RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        String in = System.getProperty("pkc.calm.in");
        if (in == null) {
            collect(p, start, world, budget, res);
        } else {
            for (String path : in.split(",")) {
                show(p, start, world, path);
            }
        }
        return res;
    }

    private static void collect(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, long budget,
                                RouteBenchSuite.Result res) {
        final String out = System.getProperty("pkc.calm.out", "/tmp/s/" + p.label);
        final long began = System.nanoTime();
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.maxWork = 1_000_000_000L;
        c.cancelled = () -> System.nanoTime() - began > budget;
        c.onRoute = (keys, yaws) -> {
            try {
                save(Paths.get(out + "-" + keys.length + ".route"), keys, yaws);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            res.note += " " + keys.length + String.format(Locale.ROOT, "@%.1f", (System.nanoTime() - began) / 1e9);
        };
        PlanSearch.Result hit = new PlanSearch(world, p.timeline, start, p.goal, c).run();
        res.found = hit.found;
        res.ticks = hit.ticks;
        res.valid = true;
    }

    static void save(Path path, int[] keys, float[] yaws) throws IOException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            out.append(keys[i]).append(' ').append(yaws[i]).append('\n');
        }
        Files.write(path, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void show(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, String path) throws Exception {
        List<String> lines = new ArrayList<String>(Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8));
        int[] keys = new int[lines.size()];
        float[] yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            String[] f = lines.get(i).trim().split(" ");
            keys[i] = Integer.parseInt(f[0]);
            yaws[i] = Float.parseFloat(f[1]);
        }
        unround(p, start, world, keys, yaws);
        if (Boolean.getBoolean("pkc.calm.dump")) {
            dump(p, start, world, keys, yaws);
        }
        if (Boolean.getBoolean("pkc.calm.whole")) {
            for (int round = 0; round < 2; round++) {
                boolean quick = round == 0;
                WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline)
                        .threads(Integer.getInteger("pkc.calm.threads", 4));
                long began = System.nanoTime();
                List<InputRow> rows = wave.calm(wave.rows(keys, yaws), quick);
                double took = (System.nanoTime() - began) / 1e9;
                float[] after = yaws;
                if (rows != null) {
                    after = new float[rows.size()];
                    double yaw = start.yaw;
                    for (int i = 0; i < after.length; i++) {
                        Float set = rows.get(i).getYaw();
                        yaw = set == null ? yaw : rows.get(i).isYawLocked() ? set : yaw + set;
                        after[i] = (float) yaw;
                    }
                }
                System.out.printf(Locale.ROOT, "%s %d ticks: %s %b valid %b in %.1f s | sum %.0f to %.0f, most %.0f to %.0f, watch %.1f to %.1f | rate %.0f | %s%n",
                        path, keys.length, quick ? "quick" : "full", rows != null, rows != null && rows.size() == keys.length && p.replays(rows), took,
                        sum(start.yaw, yaws), sum(start.yaw, after), most(start.yaw, yaws), most(start.yaw, after),
                        TurnSmooth.watch(start.yaw, yaws), TurnSmooth.watch(start.yaw, after), PlanCalm.rate(start.yaw, after), wave.calmNote);
                if (rows != null && !quick) {
                    int[] pressed = new int[after.length];
                    wave.played(rows, pressed, after);
                    if (Boolean.getBoolean("pkc.calm.dump")) {
                        dump(p, start, world, pressed, after);
                    }
                    save(Paths.get(path + ".full"), pressed, after);
                }
            }
            return;
        }
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = Long.getLong("pkc.calm.ms", 5000L) * 1_000_000L;
        c.runs = Integer.getInteger("pkc.calm.runs", c.runs);
        c.rounds = Integer.getInteger("pkc.calm.rounds", c.rounds);
        c.threads = Integer.getInteger("pkc.calm.threads", 4);
        c.seed = Long.getLong("pkc.calm.seed", 0L);
        long began = System.nanoTime();
        WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        PlanCalm.Result r = wave.planCalm(keys, yaws, c);
        System.out.printf(Locale.ROOT, "%s %d ticks: %s valid %b in %.2f s | sum %.0f to %.0f, most %.0f to %.0f, watch %.1f to %.1f | %s%n", path, keys.length, r.found,
                r.found && r.keys.length == keys.length && p.replays(wave.rows(r.keys, r.yaws)),
                (System.nanoTime() - began) / 1e9, sum(start.yaw, yaws), sum(start.yaw, r.yaws), most(start.yaw, yaws), most(start.yaw, r.yaws),
                TurnSmooth.watch(start.yaw, yaws), TurnSmooth.watch(start.yaw, r.yaws), r.note);
        if (r.found) {
            if (Boolean.getBoolean("pkc.calm.dump")) {
                dump(p, start, world, r.keys, r.yaws);
            }
            save(Paths.get(path + ".calm"), r.keys, r.yaws);
        }
    }

    private static void unround(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, int[] keys, float[] yaws) {
        float[] rounded = yaws.clone();
        java.util.Random random = new java.util.Random(1L);
        for (int tries = 0; tries < 300_000 && !lands(p, start, world, keys, yaws); tries++) {
            for (int i = 0; i < yaws.length; i++) {
                yaws[i] = rounded[i] + (random.nextFloat() - 0.5F) * 0.012F;
            }
        }
    }

    private static boolean lands(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer q = start.copy();
        for (int i = 0; i < keys.length; i++) {
            q.yaw = yaws[i];
            movement.world(p.timeline == null ? world : p.timeline[i]);
            movement.tick(q, keys[i]);
        }
        return p.goal.region().min.y <= q.posY && q.onGround && q.posX >= p.goal.region().min.x && q.posX <= p.goal.region().max.x
                && q.posZ >= p.goal.region().min.z && q.posZ <= p.goal.region().max.z;
    }

    static double sum(float from, float[] yaws) {
        double out = 0.0;
        double before = from;
        for (float yaw : yaws) {
            out += Math.abs(wrap(yaw - before));
            before = yaw;
        }
        return out;
    }

    static double most(float from, float[] yaws) {
        double out = 0.0;
        double before = from;
        for (float yaw : yaws) {
            out = Math.max(out, Math.abs(wrap(yaw - before)));
            before = yaw;
        }
        return out;
    }

    static void dump(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer q = start.copy();
        System.out.printf(Locale.ROOT, "start yaw %.2f%n", q.yaw);
        float before = q.yaw;
        for (int i = 0; i < keys.length; i++) {
            q.yaw = yaws[i];
            movement.world(p.timeline == null ? world : p.timeline[i]);
            movement.tick(q, keys[i]);
            System.out.printf(Locale.ROOT, "%3d %-7s yaw %8.2f %+8.2f  -> %.4f %.4f %.4f v %.4f %.4f %.4f %s%s%s m%d%n", i, names(keys[i]), wrap(yaws[i]),
                    wrap(yaws[i] - before), q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ, q.onGround ? "G" : "-",
                    q.collidedHorizontally ? "H" : "-", q.sprinting ? "R" : "-", q.medium);
            before = yaws[i];
        }
    }

    static String names(int keys) {
        StringBuilder out = new StringBuilder();
        int[] bits = {FastMovement.W, FastMovement.A, FastMovement.S, FastMovement.D, FastMovement.JUMP, FastMovement.SNEAK, FastMovement.SPRINT};
        for (int i = 0; i < bits.length; i++) {
            if ((keys & bits[i]) != 0) {
                out.append("WASDJNR".charAt(i));
            }
        }
        return out.toString();
    }

    static double wrap(double v) {
        return v - 360.0 * Math.floor((v + 180.0) / 360.0);
    }
}
