package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastParityRun;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class PathOracleRace {

    private static final double HALF_WIDTH = 0.3;
    private static final double SAME = 1.0e-6;
    private static final int WARM_STRETCHES = 6;
    private static final double WARM_SECONDS = 1.5;

    enum Outcome { SHORTER, EQUAL, LONGER, NONE, NOT_COVERED, AT_START, NO_BLOCK, BAD_REPLAY }

    private static final class Race {
        Outcome outcome;
        int tas;
        int found = -1;
        double seconds;
        long work;
        final StringBuffer landings = new StringBuffer();
        String goal = "";
        String note = "";
        String tally = "";
        int[] keys;
        float[] yaws;
    }

    private PathOracleRace() {
    }

    private static double[] blockUnder(FastWorld world, FastPlayer p) {
        double[] best = null;
        double nearest = Double.MAX_VALUE;
        for (int y = WindowScene.floor(p.posY) + 1; y >= WindowScene.floor(p.posY) - 2; y--) {
            for (int x = WindowScene.floor(p.posX - HALF_WIDTH); x <= WindowScene.floor(p.posX + HALF_WIDTH); x++) {
                for (int z = WindowScene.floor(p.posZ - HALF_WIDTH); z <= WindowScene.floor(p.posZ + HALF_WIDTH); z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] r = {x + kind.boxes[q * 6] - HALF_WIDTH, x + kind.boxes[q * 6 + 3] + HALF_WIDTH, z + kind.boxes[q * 6 + 2] - HALF_WIDTH, z + kind.boxes[q * 6 + 5] + HALF_WIDTH};
                        boolean under = Math.abs(y + kind.boxes[q * 6 + 4] - p.posY) < SAME && p.posX > r[0] && p.posX < r[1] && p.posZ > r[2] && p.posZ < r[3];
                        double away = Math.max(Math.abs(p.posX - (r[0] + r[1]) / 2), Math.abs(p.posZ - (r[2] + r[3]) / 2));
                        if (under && away < nearest) {
                            nearest = away;
                            best = r;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static int first(WaveSearch.Goal reach, FastPlayer[] states) {
        for (int t = 0; t < states.length; t++) {
            if (reach.reached(states[t])) {
                return t;
            }
        }
        return -1;
    }

    private static Race race(PathOracleMaker.Path path, double seconds, boolean tells) {
        Race out = new Race();
        FastPlayer end = path.states[path.ticks()];
        double[] box = blockUnder(path.world, end);
        if (box == null) {
            out.outcome = Outcome.NO_BLOCK;
            return out;
        }
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, box[0], box[1], true, true));
        rows.add(Constraint.range(Constraint.Field.Z, box[2], box[3], true, true));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, end.posY));
        ConstraintGoal goal = new ConstraintGoal(rows, end.posY);
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        out.goal = String.format(Locale.ROOT, "%.2f..%.2f %.2f..%.2f y %.4f", box[0], box[1], box[2], box[3], end.posY);
        out.tas = first(reach, path.states);
        if (out.tas <= 0) {
            out.outcome = out.tas == 0 ? Outcome.AT_START : Outcome.BAD_REPLAY;
            return out;
        }
        final long wall = System.nanoTime();
        final long cpu = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
        final long budget = (long) (seconds * 1.0e9);
        final boolean[] won = new boolean[1];
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxWork = Long.MAX_VALUE / 4;
        config.tally = tells ? new PlanTally() : null;
        config.cancelled = () -> won[0] || System.nanoTime() - wall > budget && ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpu > budget;
        config.onRoute = (keys, yaws) -> {
            out.landings.append(String.format(Locale.ROOT, " %d@%.2f", keys.length, (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpu) / 1.0e9));
            won[0] = keys.length < out.tas;
        };
        PlanSearch.Result r = new PlanSearch(path.world, null, path.start.copy(), goal, config).run();
        out.seconds = (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpu) / 1.0e9;
        out.work = r.work;
        out.note = r.note;
        out.tally = tells ? config.tally.describe() : "";
        out.found = r.found ? r.ticks : -1;
        out.keys = r.keys;
        out.yaws = r.yaws;
        if (r.found && first(reach, PathOracleMaker.play(path.world, path.start, r.keys, r.yaws)) != r.ticks) {
            out.outcome = Outcome.BAD_REPLAY;
        } else if (r.found) {
            out.outcome = r.ticks < out.tas ? Outcome.SHORTER : r.ticks == out.tas ? Outcome.EQUAL : Outcome.LONGER;
        } else {
            out.outcome = r.covered ? Outcome.NONE : Outcome.NOT_COVERED;
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        List<PathOracleMaker.Path> paths = PathOracle.stretches(FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world"))), overrides);
        double seconds = Double.parseDouble(System.getProperty("pkc.race.seconds", "2.5"));
        int every = Integer.getInteger("pkc.race.every", 1);
        int from = Integer.getInteger("pkc.race.from", 0);
        List<Integer> chosen = new ArrayList<Integer>();
        String some = System.getProperty("pkc.race.some");
        for (String name : some == null ? new String[0] : some.split(",")) {
            chosen.add(Integer.parseInt(name));
        }
        for (int k = from; some == null && k < paths.size(); k += every) {
            int tick = Integer.parseInt(paths.get(k).name.replaceAll(".*@", ""));
            if (tick >= Integer.getInteger("pkc.race.least", 0) && tick <= Integer.getInteger("pkc.race.most", Integer.MAX_VALUE)) {
                chosen.add(k);
            }
        }
        boolean tells = Boolean.getBoolean("pkc.race.tells");
        AtomicInteger next = new AtomicInteger();
        Map<Outcome, Integer> tally = new TreeMap<Outcome, Integer>();
        PrintWriter log = new PrintWriter(System.getProperty("pkc.race.out", "/tmp/race.txt"), "UTF-8");
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 0; i < Integer.getInteger("pkc.race.threads", 1); i++) {
            final int own = i;
            Thread t = new Thread(() -> {
                for (int w = 0; w < WARM_STRETCHES; w++) {
                    race(paths.get((int) ((w * 2L + own + 1) * paths.size() / (WARM_STRETCHES * 2L + 2))), WARM_SECONDS, false);
                }
                for (int at = next.getAndIncrement(); at < chosen.size(); at = next.getAndIncrement()) {
                    int k = chosen.get(at);
                    PathOracleMaker.Path path = paths.get(k);
                    Race r;
                    try {
                        r = race(path, seconds, tells);
                    } catch (RuntimeException | Error e) {
                        throw new IllegalStateException("stretch " + k, e);
                    }
                    synchronized (tally) {
                        tally.merge(r.outcome, 1, Integer::sum);
                        log.println(String.format(Locale.ROOT, "#%d%s %s tas %d found %d of %d in %.2f s %.2fM |%s | %s | %s", k, path.name, r.outcome, r.tas, r.found, path.ticks(), r.seconds, r.work / 1.0e6, r.landings, r.goal, r.note));
                        if (tells) {
                            log.println(r.tally);
                            if (r.keys != null) {
                                say(log, path, r);
                            }
                        }
                        log.flush();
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
        System.out.println(chosen.size() + " stretches raced: " + tally);
    }

    private static void say(PrintWriter log, PathOracleMaker.Path path, Race r) {
        FastPlayer[] states = PathOracleMaker.play(path.world, path.start, r.keys, r.yaws);
        for (int t = 0; t < states.length; t++) {
            FastPlayer p = states[t];
            log.println(String.format(Locale.ROOT, "   found %d %.5f %.5f %.5f v %.4f %.4f %.4f %s%s m %d keys %d yaw %.2f", t, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "a",
                    p.collidedHorizontally ? "H" : "", p.medium, t < r.keys.length ? r.keys[t] : 0, t < r.keys.length ? r.yaws[t] : 0.0F));
        }
    }
}
