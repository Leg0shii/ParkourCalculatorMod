package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.PlanFlipProbe;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteChainCalm;
import de.legoshi.parkourcalc.core.routesearch.StyleBench;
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
        final int most = Integer.getInteger("pkc.calm.siblings", 0);
        c.siblings = most > 0;
        String given = System.getProperty("pkc.calm.given");
        if (given != null) {
            int[][] keys = new int[1][];
            float[] yaws = load(given, keys);
            unround(p, start, world, keys[0], yaws);
            c.given.add(new PlanSearch.Given(keys[0], yaws));
            c.ownOrders = !Boolean.getBoolean("pkc.calm.givenOnly");
        }
        int only = Integer.getInteger("pkc.calm.only", 0);
        if (only > 0) {
            c.leastTicks = only;
            c.maxTicks = only;
        }
        final List<Sibling> siblings = new ArrayList<Sibling>();
        c.onRoute = (keys, yaws) -> {
            if (most > 0) {
                if (!siblings.isEmpty() && siblings.get(0).keys.length > keys.length) {
                    siblings.clear();
                }
                siblings.add(new Sibling(keys, yaws, (System.nanoTime() - began) / 1e9));
                return;
            }
            try {
                save(Paths.get(out + "-" + keys.length + ".route"), keys, yaws);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            res.note += " " + keys.length + String.format(Locale.ROOT, "@%.1f", (System.nanoTime() - began) / 1e9);
        };
        PlanSearch.Result hit = new PlanSearch(world, p.timeline, start, p.goal, c).run();
        try {
            compare(p, start, world, siblings, most, out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        res.note += " " + hit.note;
        res.found = hit.found;
        res.ticks = hit.ticks;
        res.valid = true;
    }

    private static final class Sibling {
        final int[] keys;
        final float[] yaws;
        final double at;

        Sibling(int[] keys, float[] yaws, double at) {
            this.keys = keys;
            this.yaws = yaws;
            this.at = at;
        }
    }

    private static void compare(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, List<Sibling> all, int most, String out) throws IOException {
        if (most == 0) {
            return;
        }
        WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        List<double[]> paths = new ArrayList<double[]>();
        int place = 0;
        for (Sibling s : all) {
            double[] path = wave.path(wave.rows(s.keys, s.yaws));
            double gap = Double.MAX_VALUE;
            for (double[] other : paths) {
                gap = Math.min(gap, WaveRoute.gap(path, other));
            }
            if (gap < 0.05 || paths.size() >= most) {
                continue;
            }
            paths.add(path);
            PlanCalm.Config c = new PlanCalm.Config();
            c.nanos = Long.getLong("pkc.calm.ms", 700L) * 1_000_000L;
            c.threads = Integer.getInteger("pkc.calm.threads", 2);
            PlanCalm.Result r = wave.planCalm(s.keys, s.yaws, c);
            System.out.printf(Locale.ROOT, "SIB %s %d ticks #%d at %.1f gap %.2f: %b rate %.0f sum %.0f most %.0f watch %.1f%n", p.label, s.keys.length, place, s.at,
                    paths.size() == 1 ? 0.0 : gap, r.found, PlanCalm.rate(start.yaw, r.yaws), sum(start.yaw, r.yaws), most(start.yaw, r.yaws), TurnSmooth.watch(start.yaw, r.yaws));
            System.out.println("CON " + place + " " + contacts(p, start, world, s.keys, s.yaws));
            save(Paths.get(out + "-s" + place++ + ".route"), s.keys, s.yaws);
        }
        System.out.printf(Locale.ROOT, "SIB %s routes %d apart %d%n", p.label, all.size(), paths.size());
    }

    static void save(Path path, int[] keys, float[] yaws) throws IOException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            out.append(keys[i]).append(' ').append(yaws[i]).append('\n');
        }
        Files.write(path, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static float[] load(String path, int[][] pressed) {
        List<String> lines;
        try {
            lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        int[] keys = new int[lines.size()];
        float[] yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            String[] f = lines.get(i).trim().split(" ");
            keys[i] = Integer.parseInt(f[0]);
            yaws[i] = Float.parseFloat(f[1]);
        }
        pressed[0] = keys;
        return yaws;
    }

    private static void trended(String name, FastPlayer start, int[] keys, float[] yaws) {
        StringBuilder out = new StringBuilder();
        double before = start.yaw;
        for (int t = 0; t < keys.length; t++) {
            double d = yaws[t] - before;
            d -= 360.0 * Math.rint(d / 360.0);
            before = yaws[t];
            String held = ((keys[t] & 1) != 0 ? "W" : "") + ((keys[t] & 4) != 0 ? "A" : "") + ((keys[t] & 2) != 0 ? "S" : "")
                    + ((keys[t] & 8) != 0 ? "D" : "") + ((keys[t] & 16) != 0 ? "J" : "");
            out.append(String.format(Locale.ROOT, " %.1f%s", d, held.isEmpty() ? "-" : held));
        }
        System.out.printf(Locale.ROOT, "TURNS %s watch %.2f sum %.0f most %.0f:%s%n", name, TurnSmooth.watch(start.yaw, yaws),
                sum(start.yaw, yaws), most(start.yaw, yaws), out);
    }

    private static void fine(String name, FastPlayer start, int[] keys, float[] yaws) {
        StringBuilder out = new StringBuilder();
        double before = start.yaw;
        for (int t = 0; t < keys.length; t++) {
            double d = yaws[t] - before;
            d -= 360.0 * Math.rint(d / 360.0);
            before = yaws[t];
            out.append(d == 0.0 ? " 0" : String.format(Locale.ROOT, " %.3f", d)).append((keys[t] & 16) != 0 ? "J" : "");
        }
        System.out.println(name + ":" + out);
    }

    private static void show(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, String path) throws Exception {
        int[][] pressed = new int[1][];
        float[] yaws = load(path, pressed);
        int[] keys = pressed[0];
        unround(p, start, world, keys, yaws);
        if (Boolean.getBoolean("pkc.calm.dump")) {
            dump(p, start, world, keys, yaws);
        }
        if (Double.parseDouble(System.getProperty("pkc.calm.flip", "0")) > 0.0) {
            double[] rect = {p.goal.region().min.x, p.goal.region().max.x, p.goal.region().min.z, p.goal.region().max.z};
            PlanFlipProbe.run(world, p.timeline, start, keys, yaws, rect, Double.parseDouble(System.getProperty("pkc.calm.flip")),
                    Double.parseDouble(System.getProperty("pkc.calm.flipSlack", "5")), Double.parseDouble(System.getProperty("pkc.calm.flipBar", "0.01")), Double.parseDouble(System.getProperty("pkc.calm.flipSecs", "15")),
                    new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline)::planCalm);
            PlanCalm.Result r = PlanFlipProbe.last;
            if (r != null && r.found) {
                System.out.println("replays " + p.replays(new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(r.keys, r.yaws)));
                dump(p, start, world, r.keys, r.yaws);
                save(Paths.get(path + ".flip"), r.keys, r.yaws);
            }
            return;
        }
        if (Integer.getInteger("pkc.calm.still", 0) > 0) {
            WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            for (int run = 0; run < Integer.getInteger("pkc.calm.runs", 1); run++) {
                long began = System.nanoTime();
                float[] still = wave.stilled(keys, yaws, Integer.getInteger("pkc.calm.still") * 1_000_000L);
                double ms = (System.nanoTime() - began) / 1.0e6;
                float[] out = still == null ? yaws : still;
                List<InputRow> rows = wave.rows(keys, out);
                System.out.printf(Locale.ROOT, "STILL %s %d ticks %s, score %.2f to %.2f, %.0f ms, replays %b%n", Paths.get(path).getFileName(), keys.length, wave.stillNote,
                        wave.worth(wave.rows(keys, yaws)), wave.worth(rows), ms, rows != null && p.replays(rows));
                if (run == 0) {
                    fine("was", start, keys, yaws);
                    fine("now", start, keys, out);
                    save(Paths.get(path + ".still"), keys, out);
                }
            }
            return;
        }
        if (Integer.getInteger("pkc.calm.trend", 0) > 0) {
            WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline)
                    .threads(Integer.getInteger("pkc.calm.threads", 4));
            trended("before", start, keys, yaws);
            for (int run = 0; run < Integer.getInteger("pkc.calm.runs", 1); run++) {
                int[] own = keys.clone();
                float[] smooth = wave.trend(own, yaws, Integer.getInteger("pkc.calm.trend") * 1_000_000L);
                List<InputRow> rows = wave.rows(own, smooth);
                System.out.println("NOTE " + wave.calmNote + " replays " + (rows != null && p.replays(rows)));
                trended("after", start, own, smooth);
                if (Integer.getInteger("pkc.calm.windows", 0) > 0) {
                    float[] calmer = wave.evenTurns(own, smooth, Integer.getInteger("pkc.calm.windows") * 1_000_000L);
                    smooth = calmer == null ? smooth : calmer;
                    List<InputRow> shown = wave.rows(own, smooth);
                    System.out.println("WINDOWS " + wave.evenNote + " replays " + (shown != null && p.replays(shown)));
                    trended("windows", start, own, smooth);
                }
                save(Paths.get(path + ".trend"), own, smooth);
            }
            return;
        }
        if (System.getProperty("pkc.calm.stops") != null) {
            for (String after : System.getProperty("pkc.calm.stops").split(",")) {
                WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline)
                        .threads(Integer.getInteger("pkc.calm.threads", 4));
                List<InputRow> rows = wave.rows(keys, yaws);
                Thread calm = new Thread(() -> wave.calm(rows, false));
                calm.start();
                Thread.sleep(Long.parseLong(after));
                long asked = System.nanoTime();
                boolean running = calm.isAlive();
                wave.cancel();
                calm.join();
                System.out.printf(Locale.ROOT, "STOP %s after %s ms: running %b, ends in %.0f ms%n", p.label, after, running, (System.nanoTime() - asked) / 1e6);
            }
            return;
        }
        if (Boolean.getBoolean("pkc.calm.whole")) {
            for (int round = Boolean.getBoolean("pkc.calm.fullOnly") ? 1 : 0; round < 1 + Integer.getInteger("pkc.calm.fulls", 1); round++) {
                boolean quick = round == 0;
                StyleBench.watch();
                long cpu = StyleBench.cpu();
                WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline)
                        .threads(Integer.getInteger("pkc.calm.threads", 4));
                long last = Long.getLong("pkc.calm.last", 0L);
                if (last > 0L) {
                    quick = true;
                    wave.lastNanos = last * 1_000_000L;
                    wave.quickCap = 250;
                }
                long began = System.nanoTime();
                List<InputRow> rows = wave.calm(wave.rows(keys, yaws), quick);
                double took = (System.nanoTime() - began) / 1e9;
                System.out.printf(Locale.ROOT, "STYLE %s %s cpu %.1f wall %.1f score %.2f to %.2f rank %.2f |%s%n", Paths.get(path).getFileName(), quick ? "quick" : "full",
                        (StyleBench.cpu() - cpu) / 1e9, took, wave.rank(wave.rows(keys, yaws)), rows == null ? -1.0 : wave.worth(rows), rows == null ? -1.0 : wave.rank(rows), StyleBench.told());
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
                System.out.printf(Locale.ROOT, "TURNS %s %s:%s%n", path, quick ? "quick" : "full", turnLine(start.yaw, after));
                System.out.printf(Locale.ROOT, "%s %d ticks: %s %b valid %b in %.1f s | sum %.0f to %.0f, most %.0f to %.0f, watch %.1f to %.1f | rate %.0f | worth %.2f | %s%n",
                        path, keys.length, quick ? "quick" : "full", rows != null, rows != null && rows.size() == keys.length && p.replays(rows), took,
                        sum(start.yaw, yaws), sum(start.yaw, after), most(start.yaw, yaws), most(start.yaw, after),
                        TurnSmooth.watch(start.yaw, yaws), TurnSmooth.watch(start.yaw, after), PlanCalm.rate(start.yaw, after), rows == null ? -1.0 : wave.turns(rows)[3], wave.calmNote);
                if (wave.calmerLength != null) {
                    List<InputRow> longer = wave.calmerLength.rows;
                    double[] turns = wave.turns(longer);
                    System.out.printf(Locale.ROOT, "LONGER %s %d ticks to %d: valid %b, largest %.0f, sum %.0f, watch %.1f | %s%n", p.label, keys.length, longer.size(),
                            p.replays(longer), turns[2], turns[1], turns[0], String.format(Locale.ROOT, "score %.2f against %.2f", turns[3], wave.calmerLength.shortestTurns[3]));
                }
                if (rows != null && !quick) {
                    int[] held = new int[after.length];
                    wave.played(rows, held, after);
                    if (Boolean.getBoolean("pkc.calm.dump")) {
                        dump(p, start, world, held, after);
                    }
                    save(Paths.get(path + ".full"), held, after);
                    System.out.printf(Locale.ROOT, "FINAL %s style %.2f to %.2f, wiggles %.2f%n", Paths.get(path).getFileName(), StyleBench.style(world, p.timeline, start, keys, yaws),
                            StyleBench.style(world, p.timeline, start, held, after), StyleBench.wiggles(start.yaw, after));
                }
            }
            return;
        }
        if (Boolean.getBoolean("pkc.calm.windows")) {
            windows(p, start, world, path, keys, yaws);
            return;
        }
        PlanCalm.Config c = new PlanCalm.Config();
        c.nanos = Long.getLong("pkc.calm.ms", 5000L) * 1_000_000L;
        c.runs = Integer.getInteger("pkc.calm.runs", c.runs);
        c.rounds = Integer.getInteger("pkc.calm.rounds", c.rounds);
        c.threads = Integer.getInteger("pkc.calm.threads", 4);
        c.seed = Long.getLong("pkc.calm.seed", 0L);
        c.flickOnly = Boolean.getBoolean("pkc.calm.flick");
        long began = System.nanoTime();
        WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        PlanCalm.Result r = wave.planCalm(keys, yaws, c);
        System.out.printf(Locale.ROOT, "%s %d ticks: %s valid %b in %.2f s | sum %.0f to %.0f, most %.0f to %.0f, watch %.1f to %.1f | score %.2f | %s%n", path, keys.length, r.found,
                r.found && r.keys.length == keys.length && p.replays(wave.rows(r.keys, r.yaws)),
                (System.nanoTime() - began) / 1e9, sum(start.yaw, yaws), sum(start.yaw, r.yaws), most(start.yaw, yaws), most(start.yaw, r.yaws),
                TurnSmooth.watch(start.yaw, yaws), TurnSmooth.watch(start.yaw, r.yaws), wave.turns(wave.rows(r.keys, r.yaws))[3], r.note);
        if (r.found) {
            if (Boolean.getBoolean("pkc.calm.dump")) {
                dump(p, start, world, r.keys, r.yaws);
            }
            save(Paths.get(System.getProperty("pkc.calm.save", path + ".calm")), r.keys, r.yaws);
        }
    }

    private static void windows(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, String path, int[] keys, float[] yaws) throws IOException {
        for (int round = 0; round < Integer.getInteger("pkc.calm.repeat", 2); round++) {
            RouteChainCalm.Config c = new RouteChainCalm.Config();
            if (!Boolean.getBoolean("pkc.calm.keep")) {
                RouteChainCalm.forget();
            }
            c.threads = Integer.getInteger("pkc.calm.threads", 4);
            c.nanos = Long.getLong("pkc.calm.ms", 1500L) * 1_000_000L;
            c.firstNanos = Long.getLong("pkc.calm.firstMs", 250L) * 1_000_000L;
            c.grows = Double.parseDouble(System.getProperty("pkc.calm.grows", "" + c.grows));
            c.worth = Double.parseDouble(System.getProperty("pkc.calm.worth", "" + c.worth));
            c.steep = Double.parseDouble(System.getProperty("pkc.calm.steep", "" + c.steep));
            c.nudges = Integer.getInteger("pkc.calm.nudges", c.nudges);
            c.firm = Double.parseDouble(System.getProperty("pkc.calm.firm", "" + c.firm));
            if (System.getProperty("pkc.calm.sizes") != null) {
                c.sizes = java.util.Arrays.stream(System.getProperty("pkc.calm.sizes").split(",")).mapToInt(Integer::parseInt).toArray();
            }
            final long began = System.nanoTime();
            final StringBuilder told = new StringBuilder();
            c.onCalmer = (k, y) -> told.append(String.format(Locale.ROOT, " %.1f:%.0f", (System.nanoTime() - began) / 1e9, PlanCalm.rate(start.yaw, y)));
            PlanCalm.Result out = new RouteChainCalm(world, p.timeline, start, p.goal, c).calm(keys, yaws);
            System.out.printf(Locale.ROOT, "%s %d ticks valid %b | most %.0f to %.0f sum %.0f to %.0f over 20 %d to %d watch %.1f to %.1f | %s%n", path, keys.length,
                    out.found && p.replays(new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(out.keys, out.yaws)),
                    most(start.yaw, yaws), most(start.yaw, out.yaws), sum(start.yaw, yaws), sum(start.yaw, out.yaws), over(start.yaw, yaws), over(start.yaw, out.yaws),
                    TurnSmooth.watch(start.yaw, yaws), TurnSmooth.watch(start.yaw, out.yaws), told + " | " + out.note);
            save(Paths.get(path + ".windows"), out.keys, out.yaws);
        }
    }

    private static int over(float from, float[] yaws) {
        int out = 0;
        double before = from;
        for (float yaw : yaws) {
            out += Math.abs(wrap(yaw - before)) > 20.0 ? 1 : 0;
            before = yaw;
        }
        return out;
    }

    private static String turnLine(float from, float[] yaws) {
        StringBuilder out = new StringBuilder();
        float before = from;
        for (float yaw : yaws) {
            out.append(String.format(Locale.ROOT, " %.1f", Math.IEEEremainder(yaw - before, 360.0)));
            before = yaw;
        }
        return out.toString();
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

    static String contacts(RouteBenchSuite.Problem p, FastPlayer start, FastWorld world, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer q = start.copy();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            boolean held = q.medium != 0;
            boolean stood = q.onGround;
            double motion = Math.hypot(q.motionX, q.motionZ);
            q.yaw = yaws[i];
            movement.world(p.timeline == null ? world : p.timeline[i]);
            movement.tick(q, keys[i]);
            boolean jumped = stood && !q.onGround && q.motionY > 0.0;
            if (held != (q.medium != 0) || stood != q.onGround || jumped) {
                out.append(String.format(Locale.ROOT, "%d%s %.2f %.2f %.2f, ", i + 1, jumped ? "jump" : stood != q.onGround ? q.onGround ? "land" : "leave" : held ? "off" : "hold", q.posX, q.posY, q.posZ));
            }
        }
        return out.toString();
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
