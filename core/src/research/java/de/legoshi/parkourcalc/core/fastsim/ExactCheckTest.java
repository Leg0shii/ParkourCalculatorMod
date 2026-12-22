package de.legoshi.parkourcalc.core.fastsim;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public final class ExactCheckTest {

    private ExactCheckTest() {
    }

    public static void main(String[] args) throws Exception {
        long until = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.check.seconds", "60")) * 1e9);
        long seed = Long.getLong("pkc.check.seed", 1L);
        if (args[0].equals("ticks")) ticks(new Random(seed), until);
        else if (args[0].equals("small")) small(new Random(seed), until);
        else if (args[0].equals("case")) one(Integer.parseInt(args[1]), args.length > 2 ? args[2] : null, until);
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }

    private static ExactCheckFile.Node point(FastPlayer p) {
        ExactCheckFile.Node n = new ExactCheckFile.Node();
        n.low = p.posY;
        n.high = p.posY;
        n.vy = p.motionY;
        n.ground = p.onGround;
        n.gait = (p.collidedHorizontally ? 1 : 0) + (p.jumpMovementFactor == 0.02F ? 2 : 0);
        n.tile = new double[] {-1.0e9, 1.0e9, -1.0e9, 1.0e9};
        n.rows = ExactCheckWrite.rows(ProofSet.point(p.posX, p.posZ, p.motionX, p.motionZ), ExactCheckWrite.SHAPE);
        return n;
    }

    private static void ticks(Random random, long until) {
        ExactAttackMaker maker = new ExactAttackMaker(random, System.getProperty("pkc.attack.worlds", "arena,thin,posts,traps,gaps,roofs,walls,plates,ladders,bounce"), 12, 500);
        ProofWalks.Counters events = new ProofWalks.Counters();
        long all = 0;
        int lost = 0;
        double widest = 0.0;
        while (System.nanoTime() < until && lost < 6) {
            ExactAttackWitness w = maker.next();
            if (w == null) continue;
            FastWorld world = w.times[0];
            ExactCheckFile file = new ExactCheckFile();
            file.horizon = 2;
            file.directions = ExactCheckWrite.directions(ExactCheckWrite.SHAPE);
            ExactCheck check = new ExactCheck(w.times, w.start, new double[] {0, 1, 0, 1}, 0.0, 1.0e-4, file);
            Movement189 model = new Movement189(world);
            for (int walk = 0; walk < 12 && lost < 6; walk++) {
                FastPlayer p = walk == 0 ? w.start.copy() : ProofWalks.randomState(world, model, random);
                if (p == null) break;
                ProofWalks.Driver driver = new ProofWalks.Driver(random);
                for (int t = 0; t < 25; t++) {
                    FastPlayer before = p.copy();
                    int keys = driver.keys(world, p);
                    p.yaw = driver.yaw();
                    model.world(world).tick(p, keys);
                    if (p.inWater || p.inWeb || before.inWeb || before.inWater || p.posY < world.minY()) break;
                    events.observe(world, before, keys, p);
                    all++;
                    if (check.holds(point(before), 0, p)) continue;
                    lost++;
                    check.loud = true;
                    check.holds(point(before), 0, p);
                    check.loud = false;
                    say("LOST %s nearest %.3e keys %s yaw %s", w.label, check.shortest, ExactAttack.names(keys), p.yaw);
                    say("  from %s %s c %s f %s", before.describe(), before.onGround, before.collidedHorizontally, before.jumpMovementFactor);
                    say("  to   %s %s c %s f %s %s", p.describe(), p.onGround, p.collidedHorizontally, p.jumpMovementFactor, check.verdict() + check.shown());
                    for (int x = (int) Math.floor(before.posX) - 2; x <= before.posX + 2; x++) {
                        for (int y = (int) Math.floor(before.posY) - 2; y <= before.posY + 3; y++) {
                            for (int z = (int) Math.floor(before.posZ) - 2; z <= before.posZ + 2; z++) {
                                BlockKind k = world.at(x, y, z);
                                if (!k.has(BlockKind.AIR)) System.out.println("  BLOCK " + x + " " + y + " " + z + " " + k.boxCount + " " + java.util.Arrays.toString(java.util.Arrays.copyOf(k.boxes, 6 * k.boxCount)) + (k.has(BlockKind.LADDER) ? " ladder" : "") + (k.has(BlockKind.SLIME) ? " slime" : ""));
                            }
                        }
                    }
                    break;
                }
            }
        }
        StringBuilder never = new StringBuilder();
        for (String name : ProofWalks.NAMES) if (events.get(name) == 0L) never.append(name).append("; ");
        say("NEVER SEEN %s", never);
        say("TICKS %d lost %d", all, lost);
    }

    private static void small(Random random, long until) throws Exception {
        ExactAttackMaker maker = new ExactAttackMaker(random, System.getProperty("pkc.attack.worlds", "arena,thin,posts,traps,gaps,roofs,walls,plates"), Integer.getInteger("pkc.attack.ticks", 9), 4000);
        Map<String, Integer> count = new TreeMap<String, Integer>();
        int shown = 0;
        while (System.nanoTime() < until) {
            ExactAttackWitness w = maker.next();
            if (w == null || !w.lands()) continue;
            ExactCheckFile file = null;
            ProofReach other = null;
            int horizon = w.ticks() - 1;
            for (; horizon > 0 && file == null; horizon--) {
                ExactCheckWrite write = new ExactCheckWrite(w.times.length == 1 ? null : w.times, w.times[0], w.start, w.goal(), horizon);
                file = write.write(2_000_000_000L, 1);
                other = write.problem.reach;
            }
            if (file == null || file.nodes() < 3) {
                count.merge("no certificate", 1, Integer::sum);
                continue;
            }
            ExactCheck check = new ExactCheck(w.times, w.start, ExactCheck.goal(w.goal()), w.goal().y, w.goal().tolerance, file);
            final ProofReach same = other;
            check.hint = (left, low, high, vy, ground) -> java.util.Arrays.toString(same.ways(left, low, high, vy, ground));
            check.check(1, System.nanoTime() + 5_000_000_000L);
            String verdict = check.verdict();
            count.merge(verdict.startsWith("CONFIRMED") ? "CONFIRMED" : "not confirmed", 1, Integer::sum);
            say("%s horizon %d of %d nodes %d outcomes %d covered %d dead %d dropped %d %s", w.label, file.horizon, w.ticks(), file.nodes(), check.outcomes, check.covered, check.dead, check.dropped, verdict);
            if (!verdict.startsWith("CONFIRMED") && shown++ < 5) for (String line : check.shown()) say("   %s", line);
        }
        say("SMALL %s", count);
    }

    private static void one(int horizon, String path, long until) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        de.legoshi.parkourcalc.core.sim.AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        FastWorld[] times = p.timeline == null ? new FastWorld[] {p.world} : p.timeline;
        int threads = Integer.getInteger("pkc.check.threads", 2);
        ExactCheckWrite write = new ExactCheckWrite(p.timeline, p.world, start, goal, horizon);
        ExactCheckFile file = write.write((until - System.nanoTime()) / 2, threads);
        say("WRITE horizon %d%s", horizon, write.said);
        if (file == null) return;
        if (path != null) {
            file.write(Paths.get(path));
            file = ExactCheckFile.read(Paths.get(path));
        }
        long begin = System.nanoTime();
        ExactCheck check = new ExactCheck(times, start, ExactCheck.goal(goal), goal.y, goal.tolerance, file);
        check.check(threads, until);
        say("CHECK horizon %d nodes %d outcomes %d covered %d dead %d dropped %d seconds %.1f %s", file.horizon, file.nodes(), check.outcomes, check.covered, check.dead, check.dropped, (System.nanoTime() - begin) / 1e9, check.verdict());
        for (String line : check.shown()) say("   %s", line);
    }
}
