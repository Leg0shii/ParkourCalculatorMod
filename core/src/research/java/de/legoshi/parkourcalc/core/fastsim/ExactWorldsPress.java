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
        if (!near.isEmpty()) {
            ExactCase pressed = new ExactCase(plain, plain[0], start, goal, horizon, true, ExactWorldsPresses.modes(plain, plain[0], start, goal, horizon));
            double low = Double.POSITIVE_INFINITY;
            for (ProofMap.Pad pad : pressed.map.useful()) low = Math.min(low, pad.low);
            say("TIMES%s lowest pad %.3f", pressed.modes.times(), low);
            tell("PRESSED", pressed, seconds, null);
        }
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
        ExactDuel decide = Boolean.getBoolean("pkc.press.walk") ? new ExactDuel(problem, () -> false, (long) (Double.parseDouble(System.getProperty("pkc.press.walkSeconds", "30")) * 1e9), System.getProperty("pkc.proof.decide", ExactDuel.BOTH)) : null;
        if (decide != null && decide.walk != null) decide.walk.say = System.out::println;
        if (decide != null && decide.tree != null) decide.tree.say = System.out::println;
        run.decide = decide;
        ExactReport report = run.run((long) (seconds * 1e9));
        if (decide != null && !decide.found().isEmpty()) replayed(problem, decide.found());
        else if (run.landed != null && !run.landed.isEmpty()) replayed(problem, run.landed);
        String verdict = report.refused >= problem.horizon ? "REFUSED" : report.stopped ? "STOPPED" : report.open == null ? report.unsupported || report.leftRegion ? "UNSUPPORTED" : "OPEN parts left" : "OPEN at " + report.open.ticks();
        say("%s horizon %d %s passes %d nodes %d worlds %d seconds %.2f", name, problem.horizon, verdict, report.passes, report.nodes, problem.worlds.size(), (System.nanoTime() - before) / 1e9);
        return verdict.equals("REFUSED") ? null : run;
    }

    private static void replayed(ExactCase problem, List<ExactLand.Move> found) {
        List<ExactLand.Move> moves = found;
        StringBuilder keys = new StringBuilder();
        for (ExactLand.Move m : moves) keys.append(String.format(Locale.ROOT, " %d/%.4f", m.keys, m.yaw));
        say("KEYS%s", keys);
        flipped(problem, moves);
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

    private static final class Run {
        FastPlayer p;
        int state;
        int flips;
        Run before;
        int at;
        String told = "";
    }

    private static void flipped(ExactCase problem, List<ExactLand.Move> moves) {
        List<int[]> hands = ExactWorldsHands.of(ExactWorldsPresses.near(problem.timeline, problem.world, problem.start, problem.goal, problem.horizon, true));
        List<PressedBlocks> buttons = ExactWorldsPresses.near(problem.timeline, problem.world, problem.start, problem.goal, problem.horizon);
        FastWorld[] worlds = new FastWorld[1 << hands.size() + buttons.size()];
        for (int i = 0; i < worlds.length; i++) {
            worlds[i] = problem.world;
            for (int b = 0; b < buttons.size(); b++) if ((i >> hands.size() + b & 1) != 0) worlds[i] = buttons.get(b).opened(worlds[i]);
            for (int h = 0; h < hands.size(); h++) if ((i >> h & 1) != 0) worlds[i] = PressedBlocks.turned(worlds[i], hands.get(h));
        }
        Movement189 model = Movement189.on(problem.world);
        java.util.Map<String, Run> now = new java.util.LinkedHashMap<String, Run>();
        Run first = new Run();
        first.p = problem.start.copy();
        now.put("", first);
        for (int t = 0; t < moves.size(); t++) {
            java.util.Map<String, Run> then = new java.util.LinkedHashMap<String, Run>();
            for (Run r : now.values()) {
                for (int i = 0; i < worlds.length; i++) {
                    Run next = new Run();
                    next.p = r.p.copy();
                    next.p.yaw = moves.get(t).yaw;
                    next.state = i;
                    next.flips = r.flips + Integer.bitCount(i ^ r.state);
                    next.before = r;
                    next.at = t + 1;
                    next.told = i == r.state ? r.told : r.told + String.format(Locale.ROOT, " tick %d state %d eye %.3f %.3f %.3f yaw %.1f;", t, i, r.p.posX, r.p.posY + 1.62, r.p.posZ, moves.get(t).yaw);
                    model.world(worlds[i]).tick(next.p, moves.get(t).keys);
                    String key = i + " " + next.p.posX + " " + next.p.posY + " " + next.p.posZ + " " + next.p.motionX + " " + next.p.motionY + " " + next.p.motionZ + " " + next.p.onGround;
                    Run old = then.get(key);
                    if (old == null || old.flips > next.flips) then.put(key, next);
                }
            }
            now = then;
        }
        Run best = null;
        ProofSearch.Goal g = problem.goal;
        for (Run r : now.values()) {
            FastPlayer p = r.p;
            if (p.onGround && Math.abs(p.posY - g.y) <= g.tolerance && p.posX >= g.minX && p.posX <= g.maxX && p.posZ >= g.minZ && p.posZ <= g.maxZ && (best == null || r.flips < best.flips)) best = r;
        }
        say("BY HAND %s, buttons above, %s", hands(problem.modes), best == null ? "nothing lands" : best.flips + " changes:" + best.told + " end " + best.p.posX + " " + best.p.posY + " " + best.p.posZ);
        if (best != null) aimed(problem, moves, worlds, hands, buttons, best);
    }

    private static void aimed(ExactCase problem, List<ExactLand.Move> moves, FastWorld[] worlds, List<int[]> hands, List<PressedBlocks> buttons, Run last) {
        List<int[]> targets = new java.util.ArrayList<int[]>(hands);
        for (PressedBlocks b : buttons) targets.add(b.button);
        FastPlayer[] path = new FastPlayer[moves.size() + 1];
        int[] used = new int[moves.size()];
        for (Run r = last; r != null; r = r.before) {
            path[r.at] = r.p;
            if (r.at > 0) used[r.at - 1] = r.state;
        }
        Movement189 model = Movement189.on(problem.world);
        long states = 1;
        for (int t = 0; t < moves.size(); t++) {
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "AIM %d keys %d used %d fits", t, moves.get(t).keys, used[t]));
            long now = 0;
            boolean[] fits = new boolean[worlds.length];
            for (int i = 0; i < worlds.length; i++) {
                FastPlayer p = path[t].copy();
                p.yaw = moves.get(t).yaw;
                model.world(worlds[i]).tick(p, moves.get(t).keys);
                FastPlayer q = path[t + 1];
                fits[i] = p.posX == q.posX && p.posY == q.posY && p.posZ == q.posZ && p.motionX == q.motionX && p.motionY == q.motionY && p.motionZ == q.motionZ && p.onGround == q.onGround;
                if (fits[i]) line.append(' ').append(i);
            }
            line.append(" aims");
            for (int i = 0; i < worlds.length; i++) {
                if ((states >> i & 1) == 0) continue;
                if (fits[i]) now |= 1L << i;
                for (int b = 0; b < targets.size(); b++) {
                    int to = i ^ 1 << b;
                    if (b >= hands.size() && (i >> b & 1) != 0) continue;
                    double[] look = look(worlds[i], path[t], targets.get(b), t == 0 ? null : moves.get(t - 1), moves.get(t), problem.start.yaw);
                    if (look == null) continue;
                    line.append(String.format(Locale.ROOT, " %d>%d yaw %.1f then %.1f pitch %.1f", i, to, look[0], look[1], look[2]));
                    if (fits[to]) now |= 1L << to;
                }
            }
            states = now;
            say("%s left %s", line, Long.toBinaryString(states));
        }
        say("AIMED %s", states != 0 ? "lands with every click in sight" : "some click is out of sight");
    }

    private static double[] look(FastWorld world, FastPlayer at, int[] target, ExactLand.Move before, ExactLand.Move now, float start) {
        for (float b : before == null ? new float[]{start} : yaws(before)) {
            for (float n : yaws(now)) {
                double pitch = ButtonRay.pitch(world, at, target, b, n);
                if (!Double.isNaN(pitch)) return new double[]{b, n, pitch};
            }
        }
        return null;
    }

    private static float[] yaws(ExactLand.Move m) {
        int moves = m.keys & 15;
        if ((m.keys & FastMovement.JUMP) != 0 || moves != 1 && moves != 5 && moves != 9) return new float[]{m.yaw};
        float ahead = m.yaw - (moves == 5 ? 45.0F : moves == 9 ? -45.0F : 0.0F);
        return new float[]{ahead, ahead + 45.0F, ahead - 45.0F};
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
