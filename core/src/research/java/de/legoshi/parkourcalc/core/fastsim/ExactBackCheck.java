package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public final class ExactBackCheck {

    private static final double ROOM = 1.0e-6;
    private static final double TOLERANCE = 1.0e-7;

    private final Random random;
    private final Map<String, Integer> counts = new TreeMap<String, Integer>();
    private final int show = Integer.getInteger("pkc.back.show", 4);
    private int shown;

    private ExactBackCheck(long seed) {
        random = new Random(seed);
    }

    private static final double[][] THIN = {{1, 1}, {1, 0.25}, {0.25, 0.06}, {0.06, 0.06}};

    public static void main(String[] args) throws Exception {
        long seed = Long.getLong("pkc.back.seed", 1L);
        double seconds = Double.parseDouble(System.getProperty("pkc.back.seconds", "40"));
        long end = System.nanoTime() + (long) (seconds * 1e9);
        for (String kind : args) {
            ExactBackCheck check = new ExactBackCheck(seed);
            long stop = System.nanoTime() + (end - System.nanoTime()) / (args.length - Arrays.asList(args).indexOf(kind));
            while (System.nanoTime() < stop) check.arena(kind, stop);
            System.out.println("CHECK " + kind + " seed " + seed + " " + check.counts);
        }
    }

    private void count(String name) {
        counts.merge(name, 1, Integer::sum);
    }

    private FastWorld build(String kind) {
        int[][] offsets = {{4800, 8450}, {0, 0}, {-5, -5}, {-700, 123}};
        int[] at = offsets[random.nextInt(offsets.length)];
        if (ExactWaterArena.builds(kind)) return ExactWaterArena.build(random, at[0], at[1], kind);
        if (kind.equals("water")) return ProofWalks.waterArena(random, at[0], at[1]);
        if (kind.equals("ladders")) return ProofWalks.ladderArena(random, at[0], at[1]);
        if (kind.equals("bounce")) return ProofWalks.bounceArena(random, at[0], at[1]);
        if (kind.equals("posts")) return ProofWalks.postArena(random, at[0], at[1]);
        if (kind.equals("thin")) return ProofWalks.thinArena(random, at[0], at[1]);
        return ProofWalks.arena(random, at[0], at[1]);
    }

    private void arena(String kind, long stop) throws Exception {
        FastWorld world = build(kind);
        FastWorld[] timeline = kind.equals("changing") ? ProofWalks.changing(world, random, 60) : null;
        Movement189 model = Movement189.on(world);
        for (int i = 0; i < 12 && System.nanoTime() < stop; i++) {
            FastPlayer p = ProofWalks.randomState(world, model, random);
            if (p == null) return;
            ProofWalks.Driver driver = new ProofWalks.Driver(random);
            List<FastPlayer> path = new ArrayList<FastPlayer>();
            path.add(p.copy());
            int longest = 5 + random.nextInt(Integer.getInteger("pkc.back.ticks", 9));
            for (int t = 0; t < longest && inside(world, p); t++) {
                FastWorld now = timeline == null ? world : timeline[Math.min(t, timeline.length - 1)];
                int keys = driver.keys(now, p);
                p.yaw = driver.yaw();
                model.world(now).tick(p, keys);
                path.add(p.copy());
            }
            int last = path.size() - 1;
            while (last > 0 && !path.get(last).onGround) last--;
            if (last < 3) continue;
            follow(kind, world, timeline, path, last);
        }
    }

    private static boolean inside(FastWorld world, FastPlayer p) {
        return p.posX > world.minX() + 1 && p.posX < world.maxX() - 1 && p.posZ > world.minZ() + 1 && p.posZ < world.maxZ() - 1
                && p.posY > world.minY() + 1 && p.posY < world.maxY() - 3;
    }

    private void follow(String kind, FastWorld world, FastWorld[] timeline, List<FastPlayer> path, int last) throws Exception {
        FastPlayer to = path.get(last);
        ProofSearch.Goal goal = new ProofSearch.Goal(to.posX - ROOM, to.posX + ROOM, to.posZ - ROOM, to.posZ + ROOM, to.posY, ExactCase.GOAL_TOLERANCE);
        ExactCase problem = new ExactCase(timeline, world, path.get(0), goal, last, true);
        ExactRun run = new ExactRun(problem);
        run.threads = 1;
        double[] thin = THIN[random.nextInt(THIN.length)];
        run.passes = Arrays.asList(new ExactRun.Pass(true, false, 1, 0.02, 4, 2), new ExactRun.Pass(false, false, 1, 0.02, random.nextBoolean() ? 3 : 1, 2),
                new ExactRun.Pass(false, false, 1 + 3 * random.nextInt(2), 0.01, thin[0], 1), new ExactRun.Pass(false, random.nextBoolean(), 1, 0.02, thin[1], 2));
        List<String> lines = new ArrayList<String>();
        run.say = lines::add;
        String[] lost = {null};
        List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();
        int[] seen = {0};
        run.watch = (tick, entries) -> {
            seen[0]++;
            if (tick == 0) layers.clear();
            layers.add(new ArrayList<ProofSearch.Entry>(entries));
            if (lost[0] != null) return;
            FastPlayer q = path.get(tick);
            double miss = Double.POSITIVE_INFINITY;
            int near = 0;
            for (ProofSearch.Entry e : entries) {
                if (q.posY < e.low - 1e-9 || q.posY > e.high + 1e-9 || (e.shape == null ? Math.abs(e.node.vy - q.motionY) > 1e-9 : !e.shape.holds(q.posY, q.motionY, 1e-9)) || e.node.ground != q.onGround) continue;
                near++;
                if (!e.node.carries(q)) continue;
                if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, TOLERANCE)) return;
                miss = Math.min(miss, over(e.node.set, q));
            }
            lost[0] = "tick " + tick + " of " + last + " entries " + entries.size() + " same height " + near + " miss " + miss + " after " + lines.size() + " lines "
                    + (lines.isEmpty() ? "" : lines.get(lines.size() - 1).split(" ")[0]);
        };
        ExactReport report = run.run(1_500_000_000L);
        if (lost[0] == null) {
            count(report.stopped ? "stopped" : report.refused >= 0 && report.open == null && !report.unsupported && !report.leftRegion ? "REFUSED" : "kept");
            if (report.stopped || report.open != null || report.unsupported || report.leftRegion) return;
            lost[0] = "refused with the path kept, layers seen " + seen[0];
        } else if (report.unsupported || report.leftRegion) {
            count("lost, unsupported");
            return;
        } else {
            count("LOST");
        }
        if (shown++ >= show) return;
        System.out.println("FAULT " + kind + " " + lost[0]);
        for (String line : lines) System.out.println("   " + line);
        for (int t = 0; t < layers.size(); t++) {
            for (ProofSearch.Entry e : layers.get(t)) {
                ProofSet h = e.node.set;
                System.out.println("   LAYER " + t + " y " + e.low + ".." + e.high + " vy " + e.node.vy + " gait " + e.node.gait + " alive " + e.alive + " miss " + over(h, path.get(t)) + " x " + -h.support(-1, 0, 0) + ".." + h.support(1, 0, 0)
                        + " z " + -h.support(0, -1, 0) + ".." + h.support(0, 1, 0) + " vx " + -h.supportSpeed(-1, 0) + ".." + h.supportSpeed(1, 0) + " vz " + -h.supportSpeed(0, -1) + ".." + h.supportSpeed(0, 1));
            }
        }
        for (int t = 0; t <= last; t++) {
            FastPlayer q = path.get(t);
            System.out.println("   " + t + " " + q.posX + " " + q.posY + " " + q.posZ + " v " + q.motionX + " " + q.motionY + " " + q.motionZ + " ground " + q.onGround
                    + " contact " + q.collidedHorizontally + " air " + q.jumpMovementFactor + " yaw " + q.yaw);
        }
    }

    private static double over(ProofSet set, FastPlayer q) {
        double worst = Double.NEGATIVE_INFINITY;
        for (int p = 0; p < ProofSet.ANGLES; p++) {
            for (double lead : ProofSet.LEADS) {
                double at = ProofSet.PX[p] * (q.posX + lead * q.motionX) + ProofSet.PZ[p] * (q.posZ + lead * q.motionZ);
                worst = Math.max(worst, at - set.support(ProofSet.PX[p], ProofSet.PZ[p], lead));
            }
            worst = Math.max(worst, ProofSet.PX[p] * q.motionX + ProofSet.PZ[p] * q.motionZ - set.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p]));
        }
        return worst;
    }
}
