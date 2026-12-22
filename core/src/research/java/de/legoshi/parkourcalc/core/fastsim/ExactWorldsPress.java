package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactWorldsPress {

    private static final double ARM = 5.1;

    private ExactWorldsPress() {
    }

    public static void main(String[] args) throws Exception {
        int horizon = Integer.parseInt(args[0]);
        double seconds = Double.parseDouble(args[1]);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        FastWorld[] plain = new FastWorld[horizon + 2];
        for (int t = 0; t < plain.length; t++) plain[t] = ExactWorlds.at(p.timeline, p.world, t);
        List<PressedBlocks> near = ExactWorldsPresses.near(plain, plain[0], start, goal, horizon);
        say("START %s GOAL %.3f..%.3f %.3f %.3f..%.3f buttons %d", start.describe(), box.min.x, box.max.x, box.min.y, box.min.z, box.max.z, near.size());
        tell("CLOSED", new ExactCase(plain, plain[0], start, goal, horizon, true), seconds, null);
        ProofReach reach = new ExactCase(plain, plain[0], start, goal, horizon, true).reach;
        for (PressedBlocks press : near) {
            say("BUTTON %d %d %d hatches %d ticks %d soonest click %d", press.button[0], press.button[1], press.button[2], press.hatches.size(), press.ticks, soonest(press, reach, start, horizon));
        }
        say("HANDS %s", hands(ExactWorldsPresses.modes(plain, plain[0], start, goal, horizon, true)));
        if (near.isEmpty() && !Boolean.getBoolean("pkc.press.hands")) return;
        if (!near.isEmpty()) tell("PRESSED", new ExactCase(plain, plain[0], start, goal, horizon, true, ExactWorldsPresses.modes(plain, plain[0], start, goal, horizon)), seconds, null);
        if (Boolean.getBoolean("pkc.press.hands")) tell("BY HAND TOO", new ExactCase(plain, plain[0], start, goal, horizon, true, ExactWorldsPresses.modes(plain, plain[0], start, goal, horizon, true)), seconds, null);
        if (!Boolean.getBoolean("pkc.press.each")) return;
        for (PressedBlocks press : near) {
            for (int click = soonest(press, reach, start, horizon); click < horizon; click++) {
                tell("CLICK " + click, new ExactCase(press.timeline(plain, click), plain[0], start, goal, horizon, true), seconds, null);
            }
        }
    }

    private static String hands(ExactWorldsModes modes) {
        return modes == null ? "none" : modes.hands();
    }

    private static int soonest(PressedBlocks press, ProofReach reach, FastPlayer start, int horizon) {
        double gap = Math.hypot(press.button[0] + 0.5 - start.posX, press.button[2] + 0.5 - start.posZ) - ARM - 0.71;
        int tick = 0;
        while (tick <= horizon && reach.farthest(tick, Math.hypot(start.motionX, start.motionZ)) < gap) tick++;
        return tick;
    }

    private static ExactRun tell(String name, ExactCase problem, double seconds, ProofTrail trail) throws Exception {
        ExactRun run = new ExactRun(problem);
        run.trail = trail;
        long before = System.nanoTime();
        run.say = System.out::println;
        final long began = System.nanoTime();
        if (Boolean.getBoolean("pkc.press.layers")) run.watch = (tick, entries) -> {
            java.util.Map<Integer, Integer> modes = new java.util.TreeMap<Integer, Integer>();
            for (ProofSearch.Entry e : entries) modes.merge(ExactWorldsModes.mode(e.node), 1, Integer::sum);
            say("LAYER %d nodes %d modes %s seconds %.1f", tick, entries.size(), modes, (System.nanoTime() - began) / 1e9);
        };
        ExactLandDecide decide = Boolean.getBoolean("pkc.press.walk") ? new ExactLandDecide(problem, () -> false, (long) (Double.parseDouble(System.getProperty("pkc.press.walkSeconds", "30")) * 1e9)) : null;
        if (decide != null) decide.say = System.out::println;
        run.decide = decide;
        ExactReport report = run.run((long) (seconds * 1e9));
        if (decide != null && !decide.found.isEmpty()) replayed(problem, decide.found);
        String verdict = report.refused >= problem.horizon ? "REFUSED" : report.stopped ? "STOPPED" : report.open == null ? "UNSUPPORTED" : "OPEN at " + report.open.ticks();
        say("%s horizon %d %s passes %d nodes %d worlds %d seconds %.2f", name, problem.horizon, verdict, report.passes, report.nodes, problem.worlds.size(), (System.nanoTime() - before) / 1e9);
        return verdict.equals("REFUSED") ? null : run;
    }

    private static void replayed(ExactCase problem, List<ExactLand.Move> found) {
        ExactLand.Move last = found.get(found.size() - 1);
        for (ExactLand.Move m : found) if (m.room > last.room) last = m;
        List<ExactLand.Move> moves = new ArrayList<ExactLand.Move>();
        for (ExactLand.Move m = last; m != null && m.from != null; m = m.from) moves.add(0, m);
        StringBuilder keys = new StringBuilder();
        for (ExactLand.Move m : moves) keys.append(String.format(Locale.ROOT, " %d/%.4f", m.keys, m.yaw));
        say("KEYS%s", keys);
        List<PressedBlocks> near = ExactWorldsPresses.near(problem.timeline, problem.world, problem.start, problem.goal, problem.horizon);
        for (PressedBlocks press : near) {
            for (int click = 0; click < moves.size(); click++) {
                FastWorld[] times = press.timeline(problem.timeline, click);
                Movement189 model = Movement189.on(times[0]);
                FastPlayer p = problem.start.copy();
                double away = 0.0;
                for (int t = 0; t < moves.size(); t++) {
                    if (t == click) away = Math.sqrt(square(p.posX, press.button[0]) + square(p.posY + 1.62, press.button[1]) + square(p.posZ, press.button[2]));
                    p.yaw = moves.get(t).yaw;
                    model.world(times[Math.min(t, times.length - 1)]).tick(p, moves.get(t).keys);
                }
                ProofSearch.Goal g = problem.goal;
                boolean there = p.onGround && Math.abs(p.posY - g.y) <= g.tolerance && p.posX >= g.minX && p.posX <= g.maxX && p.posZ >= g.minZ && p.posZ <= g.maxZ;
                say("CLICK %d of %d away %.3f lands %s end %.4f %.4f %.4f", click, moves.size(), away, there, p.posX, p.posY, p.posZ);
            }
        }
    }

    private static double square(double v, int block) {
        double gap = Math.max(0.0, Math.max(block - v, v - block - 1));
        return gap * gap;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }
}
