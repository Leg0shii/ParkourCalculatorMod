package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;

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
        if (near.isEmpty()) return;
        tell("PRESSED", new ExactCase(plain, plain[0], start, goal, horizon, true, ExactWorldsPresses.modes(plain, plain[0], start, goal, horizon)), seconds, null);
        if (!Boolean.getBoolean("pkc.press.each")) return;
        for (PressedBlocks press : near) {
            for (int click = soonest(press, reach, start, horizon); click < horizon; click++) {
                tell("CLICK " + click, new ExactCase(press.timeline(plain, click), plain[0], start, goal, horizon, true), seconds, null);
            }
        }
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
        ExactReport report = run.run((long) (seconds * 1e9));
        String verdict = report.refused >= problem.horizon ? "REFUSED" : report.stopped ? "STOPPED" : report.open == null ? "UNSUPPORTED" : "OPEN at " + report.open.ticks();
        say("%s horizon %d %s passes %d nodes %d worlds %d seconds %.2f", name, problem.horizon, verdict, report.passes, report.nodes, problem.worlds.size(), (System.nanoTime() - before) / 1e9);
        return verdict.equals("REFUSED") ? null : run;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }
}
