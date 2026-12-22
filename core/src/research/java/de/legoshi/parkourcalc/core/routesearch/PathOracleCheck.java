package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class PathOracleCheck {

    enum Verdict { LANDS, NOT_LANDED, RELAXED_MISS, NO_WINDOW, NOT_LISTED, BOUND_WRONG, NO_GOAL, NO_START, LIST_CUT, WATER, THREW }

    private static final double GOAL = 0.12;
    private static final double PAST_THE_EDGE = 0.31;
    private static final double EDGE = 0.03;
    private static final double SAME = 1.0e-6;
    private static final double BROKEN = 1.0e-7;
    private static final double RELAXED = 1.0e-3;
    private static final int MOST_DRAFTS = Integer.getInteger("pkc.oracle.drafts", 16);
    private static final int MOST_TRIES = Integer.getInteger("pkc.oracle.tries", 24);
    private static final long LIST_WORK = 30_000_000L;

    static final class Answer {
        Verdict verdict = Verdict.LANDS;
        int from;
        int to;
        int ladder = PlanMap.NONE;
        String cause = "";
        String events = "";
        double miss = Double.NaN;
        double nearest = Double.NaN;
        int firstPossible = -1;
        int stuck = -1;
        int same = -1;
        String plan = "";
        final StringBuilder text = new StringBuilder();

        void say(String format, Object... args) {
            text.append("\n    ").append(String.format(Locale.ROOT, format, args));
        }
    }

    private final PathOracleMaker.Path path;
    private final FastWorld world;
    private final WindowScene.Timeline timeline;
    private final FastPlayer[] states;
    private final int ticks;
    private RouteGoal goal;
    private final boolean solves;
    private Answer out = new Answer();
    private PlanMap map;
    private PlanForward forward;
    private WindowScene scene;
    private boolean turns = Boolean.getBoolean("pkc.oracle.turns");

    PathOracleCheck(PathOracleMaker.Path path, boolean solves) {
        this(path, solves, goal(path.states[path.keys.length], GOAL), t -> path.world);
    }

    PathOracleCheck(PathOracleMaker.Path path, boolean solves, RouteGoal goal, WindowScene.Timeline timeline) {
        this.path = path;
        this.world = path.world;
        this.timeline = timeline;
        this.states = path.states;
        this.ticks = path.keys.length;
        this.solves = solves;
        this.goal = goal;
    }

    static RouteGoal goal(FastPlayer end, double wide) {
        List<Constraint> cs = new ArrayList<Constraint>();
        cs.add(Constraint.range(Constraint.Field.X, end.posX - wide, end.posX + wide, true, true));
        cs.add(Constraint.range(Constraint.Field.Z, end.posZ - wide, end.posZ + wide, true, true));
        cs.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, end.posY));
        return new ConstraintGoal(cs, end.posY);
    }

    Answer run() {
        try {
            check();
        } catch (RuntimeException e) {
            out.verdict = Verdict.THREW;
            out.cause = e + " at " + Arrays.asList(e.getStackTrace()).subList(0, Math.min(3, e.getStackTrace().length));
        }
        return out;
    }

    private void check() {
        for (FastPlayer s : states) {
            if (s.inWater || (s.medium & Movement189.MEDIUM_WATER) != 0) {
                out.verdict = Verdict.WATER;
                return;
            }
        }
        map = mapped(0, false);
        out.events = events(0, ticks);
        if (states[0].onGround && map.start < 0) {
            out.verdict = Verdict.NO_START;
            out.cause = "start " + stands(states[0]);
            return;
        }
        if (!map.hasGoal()) {
            goal = goal(states[ticks], PAST_THE_EDGE);
            map = mapped(0, false);
        }
        if (!map.hasGoal()) {
            out.verdict = Verdict.NO_GOAL;
            out.cause = "goal " + stands(states[ticks]);
            return;
        }
        forward = new PlanForward(map, ticks + 2, () -> false);
        out.firstPossible = forward.seekGoal();
        scene = scene();
        PlanMap now = map;
        int from = 0;
        while (true) {
            int touch = touch(now, from);
            int ladder = touch < 0 ? PlanMap.NONE : map.ladderUnder(states[touch]);
            if (!part(now, from, touch < 0 ? ticks : touch, ladder)) {
                break;
            }
            if (touch < 0) {
                return;
            }
            now = map.holding(states[touch], ladder);
            from = touch;
        }
        if (out.verdict == Verdict.NOT_LISTED && (out.firstPossible < 0 || out.firstPossible > ticks)) {
            out.verdict = Verdict.BOUND_WRONG;
        }
    }

    private int touch(PlanMap now, int from) {
        for (int t = from + 1; t < ticks; t++) {
            int l = grips(states[t]) ? map.ladderUnder(states[t]) : PlanMap.NONE;
            if (l >= 0 && (now.held == null || !sameFace(map.ladders[now.held.ladder], map.ladders[l]) && !(turns && map.ladders[now.held.ladder].sameColumn(map.ladders[l])))) {
                return t;
            }
        }
        return -1;
    }

    private boolean grips(FastPlayer p) {
        return WindowScene.holds(p) || map.pools.length > 0 && WindowScene.kicked(p);
    }

    private WindowScene scene() {
        FastPlayer low = states[0].copy();
        FastPlayer high = states[0].copy();
        for (FastPlayer s : states) {
            low.posX = Math.min(low.posX, s.posX - 3);
            low.posY = Math.min(low.posY, s.posY - 3);
            low.posZ = Math.min(low.posZ, s.posZ - 3);
            high.posX = Math.max(high.posX, s.posX + 3);
            high.posY = Math.max(high.posY, s.posY + 3);
            high.posZ = Math.max(high.posZ, s.posZ + 3);
        }
        return new WindowScene(timeline, new FastPlayer[]{low, high}, timed(0));
    }

    private PlanTimed timed(int from) {
        FastWorld[] worlds = new FastWorld[ticks - from + 3];
        for (int t = 0; t < worlds.length; t++) {
            worlds[t] = timeline.at(from + t);
        }
        return PlanTimed.of(worlds[0], worlds, worlds.length, states[from], goal.region());
    }

    private PlanMap mapped(int from, boolean wet) {
        return new PlanMap(timeline.at(from), timed(from), states[from], goal.region(), wet, PlanStop.NEVER);
    }

    List<Answer> everyPart() {
        List<Answer> parts = new ArrayList<Answer>();
        turns = true;
        boolean wet = false;
        for (FastPlayer s : states) {
            wet |= s.inWater || (s.medium & Movement189.MEDIUM_WATER) != 0;
        }
        scene = scene();
        for (int from = 0; from < ticks; ) {
            out = new Answer();
            parts.add(out);
            out.from = from;
            map = mapped(from, wet);
            if (!map.hasGoal() || states[from].onGround && map.start < 0) {
                out.verdict = map.hasGoal() ? Verdict.NO_START : Verdict.NO_GOAL;
                return parts;
            }
            forward = new PlanForward(map, ticks - from + 2, () -> false);
            int first = forward.seekGoal();
            int ladder = map.held == null && grips(states[from]) ? map.ladderUnder(states[from]) : PlanMap.NONE;
            from = onward(ladder < 0 ? map : map.holding(states[from], ladder), from, first, parts);
        }
        return parts;
    }

    private int onward(PlanMap now, int from, int first, List<Answer> parts) {
        while (true) {
            int touch = touch(now, from);
            int ladder = touch < 0 ? PlanMap.NONE : map.ladderUnder(states[touch]);
            boolean lands = false;
            try {
                lands = part(now, from, touch < 0 ? ticks : touch, ladder);
            } catch (RuntimeException e) {
                out.verdict = Verdict.THREW;
                out.cause = e + " at " + Arrays.asList(e.getStackTrace()).subList(0, Math.min(3, e.getStackTrace().length));
            }
            out.firstPossible = first;
            if (!lands && out.stuck >= 0) {
                int next = out.stuck;
                while (next < ticks && !states[next].onGround && !grips(states[next])) {
                    next++;
                }
                return next;
            }
            if (touch < 0) {
                return ticks;
            }
            now = map.holding(states[touch], ladder);
            from = touch;
            out = new Answer();
            parts.add(out);
        }
    }

    String stands(FastPlayer p) {
        int[] at = under(p);
        BlockKind kind = at == null ? null : world.at(at[0], at[1], at[2]);
        return kind == null ? "nothing" : kind.id.replace("minecraft:", "");
    }

    private int[] under(FastPlayer p) {
        for (int y = WindowScene.floor(p.posY) + 1; y >= WindowScene.floor(p.posY) - 2; y--) {
            for (int x = WindowScene.floor(p.posX - 0.3); x <= WindowScene.floor(p.posX + 0.3); x++) {
                for (int z = WindowScene.floor(p.posZ - 0.3); z <= WindowScene.floor(p.posZ + 0.3); z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] r = WindowScene.grown(kind.boxes, q * 6, x, z);
                        if (Math.abs(y + kind.boxes[q * 6 + 4] - p.posY) < SAME && p.posX > r[0] && p.posX < r[1] && p.posZ > r[2] && p.posZ < r[3]) {
                            return new int[]{x, y, z};
                        }
                    }
                }
            }
        }
        return null;
    }

    String event(int t, int from) {
        FastPlayer a = states[t - 1];
        FastPlayer b = states[t];
        String wall = b.collidedHorizontally ? " wall" : "";
        if (a.onGround && !b.onGround) {
            return String.format(Locale.ROOT, "leave@%d %s%s", t - 1 - from, b.motionY > 0.0 ? "jump" : b.posY > a.posY + 1.0e-9 ? "bumped" : "walk", wall);
        }
        if (!a.onGround && b.onGround) {
            return String.format(Locale.ROOT, "land@%d %s %.4f%s%s", t - from, stands(b), b.posY, b.posY > a.posY + 1.0e-9 && a.motionY <= 0.0 ? " lifted" : "", wall);
        }
        if (a.onGround && Math.abs(b.posY - a.posY) > SAME) {
            return String.format(Locale.ROOT, "step@%d %s %.4f %s%s", t - from, b.posY > a.posY ? "up" : "down", b.posY, stands(b), wall);
        }
        if (!b.onGround && b.collidedVertically && a.motionY > 0.0) {
            return String.format(Locale.ROOT, "head@%d%s", t - from, wall);
        }
        if (WindowScene.holds(b) && !WindowScene.holds(a)) {
            return String.format(Locale.ROOT, "hold@%d", t - from);
        }
        if (!b.onGround && (b.medium & Movement189.MEDIUM_LADDER) != 0 && (a.medium & Movement189.MEDIUM_LADDER) == 0) {
            return String.format(Locale.ROOT, "rung@%d", t - from);
        }
        return b.collidedHorizontally && !a.collidedHorizontally ? String.format(Locale.ROOT, "wall@%d", t - from) : "";
    }

    private String events(int from, int to) {
        StringBuilder b = new StringBuilder(states[from].onGround ? "on " + stands(states[from]) : WindowScene.holds(states[from]) ? "held" : "air");
        for (int t = from + 1; t <= to; t++) {
            String e = event(t, 0);
            b.append(e.isEmpty() ? "" : ", " + e);
        }
        return b.toString();
    }

    private String around(int tick, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int t = Math.max(from + 1, tick - 1); t <= Math.min(to, tick + 2); t++) {
            String e = event(t, 0);
            b.append(e.isEmpty() ? "" : " " + e.replaceAll("@\\d+", "").replaceAll(" -?\\d+\\.\\d+", ""));
        }
        return b.toString();
    }

    private static boolean sameFace(PlanLadder a, PlanLadder b) {
        return a == b || a.wet() && b.wet() && a.pool == b.pool && a.normalX == b.normalX && a.normalZ == b.normalZ && Math.abs(a.wall - b.wall) < SAME;
    }

    private final class Along extends PlanDeadEnds {
        final PlanMap map;
        final int from;
        final int to;
        final int ladder;
        int deepest;
        int reached;
        String text = "nothing";

        Along(PlanMap map, int from, int to, int ladder) {
            this.map = map;
            this.from = from;
            this.to = to;
            this.ladder = ladder;
        }

        @Override
        boolean covers(Collection<PlanTree.Landing> path, int a, int b) {
            int before = 0;
            int count = 0;
            for (PlanTree.Landing l : path) {
                count++;
                FastPlayer s = from + l.tick <= to ? states[from + l.tick] : null;
                if (s == null) {
                    return true;
                }
                for (int t = Math.max(1, before + 1); t < l.tick; t++) {
                    if (states[from + t].onGround && !states[from + t - 1].onGround) {
                        return true;
                    }
                }
                if (l.leg.grab != null) {
                    if (ladder < 0 || !sameFace(map.ladders[l.leg.grab.ladder], map.ladders[ladder]) || from + l.tick != to) {
                        return true;
                    }
                } else if (!s.onGround || Math.abs(s.posY - map.surfaces[l.surface].height) > SAME) {
                    return true;
                }
                if (l.leg.climb == null && (before > 0 || states[from].onGround) && (!states[from + l.leg.leave].onGround || l.leg.exit != WindowContact.Exit.STEP && l.tick > l.leg.leave + 1 && states[from + l.leg.leave + 1].onGround)) {
                    return true;
                }
                before = l.tick;
            }
            for (int t = Math.max(1, before + 1); t < b; t++) {
                if (path.size() > 0 && states[from + t].onGround && !states[from + t - 1].onGround) {
                    return true;
                }
            }
            if (count > deepest) {
                deepest = count;
                reached = before;
                text = PathOracleCheck.text(path, map);
            }
            return false;
        }
    }

    static String text(Collection<PlanTree.Landing> path, PlanMap map) {
        StringBuilder b = new StringBuilder();
        for (PlanTree.Landing l : path) {
            b.append(String.format(Locale.ROOT, " | leave %d %s%s%s", l.leg.leave, l.leg.exit, Double.isNaN(l.leg.roof) ? "" : String.format(Locale.ROOT, " roof %.3f", l.leg.roof),
                    l.leg.floor >= 0 ? " low " + map.surfaces[l.leg.floor].height : ""));
            b.append(l.leg.grab != null ? String.format(Locale.ROOT, " grab %d enter %d touch %d press %d", l.leg.grab.ladder, l.leg.grab.enter, l.leg.grab.touch, l.leg.grab.presses)
                    : String.format(Locale.ROOT, " land %d on %d (%.3f)%s", l.tick, l.surface, map.surfaces[l.surface].height, l.bounce > 0 ? " bounce" : ""));
        }
        return b.toString();
    }

    private static final class Fit {
        PlanDraft draft;
        PlanCandidate candidate;
        int same;
        int broken;
        boolean walls;
        double worst;
        String cause = "";
    }

    private boolean part(PlanMap map, int from, int to, int ladder) {
        out.from = from;
        out.to = to;
        out.ladder = ladder;
        Along only = new Along(map, from, to, ladder);
        int left = ticks - from;
        PlanTree tree = new PlanTree(map, forward.remaining(left), forward.remainingWithoutLadders(left), left, forward.climbs, only,
                new HashSet<List<Object>>(), g -> false, 4000, LIST_WORK, () -> false);
        tree.grow();
        List<PlanDraft> drafts = ladder >= 0 ? tree.grabs : tree.plans;
        if (drafts.isEmpty()) {
            out.verdict = tree.cut ? Verdict.LIST_CUT : Verdict.NOT_LISTED;
            int next = from + only.reached;
            while (next < to && (event(next + 1, 0).isEmpty() || event(next + 1, 0).startsWith("wall") || event(next + 1, 0).startsWith("leave"))) {
                next++;
            }
            out.cause = (only.deepest == 0 ? "first " : "after ") + around(next + 1, from + only.reached, to);
            out.stuck = next + 1;
            FastPlayer first = states[from];
            for (PlanLadder l : map.ladders) {
                if (Math.abs(l.x + 0.5 - first.posX) < 2.0 && Math.abs(l.z + 0.5 - first.posZ) < 2.0) {
                    out.say("ladder %d %d..%d %d side %d %d wall %.4f spans %s", l.x, l.low, l.high, l.z, l.normalX, l.normalZ, l.wall, l.spans(first.posY));
                }
            }
            out.plan = only.text;
            out.say("deepest%s, stuck before %d", only.text, next + 1);
            return false;
        }
        List<Fit> fits = new ArrayList<Fit>();
        for (PlanDraft d : drafts) {
            if (fits.size() >= 400) {
                break;
            }
            WindowPlan plan = PlanCandidate.plan(d, map, scene);
            if (plan != null) {
                Fit fit = new Fit();
                fit.draft = d;
                fit.candidate = new PlanCandidate(plan, d, map);
                measure(fit, from);
                fits.add(fit);
            }
        }
        if (fits.isEmpty()) {
            out.verdict = Verdict.NO_WINDOW;
            out.cause = around(to, from, to);
            out.say("plan%s", text(drafts.get(0).path, map));
            return false;
        }
        fits.sort((a, b) -> a.same != b.same ? Integer.compare(b.same, a.same) : Double.compare(a.worst, b.worst));
        Fit best = fits.get(0);
        out.same = best.same;
        double miss = Double.MAX_VALUE;
        double nearest = Double.MAX_VALUE;
        Landed landed = new Landed(from);
        for (Fit fit : fits.subList(0, Math.min(MOST_DRAFTS, fits.size()))) {
            PlanCandidate c = fit.candidate;
            landed.of = c;
            PlanSolver solver = new PlanSolver(scene, states[from], target(states[from]), landed, () -> false);
            solver.startAt(states[from], from);
            boolean passes = solver.screen(c);
            miss = Math.min(miss, c.miss);
            if (!solves && miss < RELAXED) {
                break;
            }
            for (int i = 0; solves && passes && i < MOST_TRIES && !landed.any; i++) {
                solver.attempt(c, i);
            }
            nearest = Math.min(nearest, c.nearest());
            if (landed.any) {
                out.miss = miss;
                out.plan = text(fit.draft.path, map);
                return true;
            }
        }
        out.miss = miss;
        out.plan = text(best.draft.path, map);
        out.nearest = nearest;
        if (!solves && miss < RELAXED) {
            return true;
        }
        out.verdict = miss > RELAXED ? Verdict.RELAXED_MISS : Verdict.NOT_LANDED;
        out.cause = best.same < to - from ? "model parts at" + around(from + best.same + 1, from, to) : (best.walls ? "walls stop it, " : "") + (best.broken > 0 ? "row" + best.cause : "own keys fit, " + shape(from, to));
        out.say("plan%s", text(best.draft.path, map));
        StringBuilder touches = new StringBuilder();
        for (int t = from + 1; t <= to; t++) {
            if (states[t].collidedHorizontally) {
                touches.append(' ').append(t - from);
            }
        }
        out.say("walls touched at%s", touches.length() == 0 ? " no tick" : touches);
        out.say("%d drafts, own keys same up to %d of %d, broken rows %d worst %.4g, relaxed miss %.4g nearest %.4g %s", drafts.size(), best.same, to - from, best.broken, best.worst, miss, nearest, best.cause);
        if (best.same == to - from) {
            out.say("from its own path against the walls it touches: %s", againstOwnWalls(best.candidate, from));
            out.say("from its own path: free %s, along walls %s, screen's trail %s", fromOwnPath(best.candidate, from, false, ownTrail(best.candidate, from)),
                    fromOwnPath(best.candidate, from, true, ownTrail(best.candidate, from)), fromOwnPath(best.candidate, from, false, best.candidate.trail));
        }
        if (!landed.parted.isEmpty()) {
            out.say("%s", landed.parted);
        }
        return false;
    }

    private double heading(int tick) {
        int keys = path.keys[tick];
        int ahead = ((keys & FastMovement.W) != 0 ? 1 : 0) - ((keys & FastMovement.S) != 0 ? 1 : 0);
        int left = ((keys & FastMovement.A) != 0 ? 1 : 0) - ((keys & FastMovement.D) != 0 ? 1 : 0);
        return path.yaws[tick] - Math.toDegrees(Math.atan2(left, ahead));
    }

    private String againstOwnWalls(PlanCandidate c, int from) {
        WindowSides.Side sides = null;
        for (int t = 1; t <= c.ticks; t++) {
            FastPlayer a = states[from + t - 1];
            FastPlayer b = states[from + t];
            double heading = Math.toRadians(heading(from + t - 1));
            if (b.collidedHorizontally && b.motionX == 0.0) {
                sides = WindowSides.joined(-Math.sin(heading) > 0.0 ? 0 : 1, b.posX, sides);
            }
            if (b.collidedHorizontally && b.motionZ == 0.0) {
                sides = WindowSides.joined(Math.cos(heading) > 0.0 ? 2 : 3, b.posZ, sides);
            }
        }
        return sides == null ? "no walls" : fromOwnPath(c, from, true, null, sides);
    }

    private double[][] ownTrail(PlanCandidate c, int from) {
        double[][] trail = new double[c.ticks + 1][];
        for (int t = 0; t <= c.ticks; t++) {
            trail[t] = new double[]{states[from + t].posX, states[from + t].posZ};
        }
        return trail;
    }

    private String fromOwnPath(PlanCandidate c, int from, boolean walls, double[][] trail) {
        return fromOwnPath(c, from, walls, trail, null);
    }

    private String fromOwnPath(PlanCandidate c, int from, boolean walls, double[][] trail, WindowSides.Side sides) {
        WindowRollout rollout = new WindowRollout(states[from], scene);
        WindowRows rows = new WindowRows(scene, rollout, target(states[from]));
        rows.margin = 2.0e-5;
        rows.stepsFromEdge = true;
        rows.anyMotion = c.grab != null;
        rows.offset = from;
        WindowDescent descent = new WindowDescent(rollout, rows, new Landed(from), () -> false);
        descent.quick = new PlanRelax(WindowRollout.MAX_TICKS);
        descent.climbing = c.held != null;
        rollout.realWalls = walls && sides == null;
        descent.against(sides);
        double[] start = WindowSearch.CIRCLE;
        if (walls) {
            start = new double[WindowRollout.MAX_TICKS];
            for (int t = 0; t < c.ticks; t++) {
                start[t] = heading(from + t);
            }
        }
        double[] found = descent.relaxQuickly(c.plan, start, walls ? null : trail);
        if (found == null) {
            return "none";
        }
        double worst = 0.0;
        String row = "";
        for (int i = 0; i < rows.count; i++) {
            if (rows.value[i] > worst) {
                worst = rows.value[i];
                FastPlayer p = rollout.states[rows.tick[i]];
                FastPlayer q = states[from + rows.tick[i]];
                row = String.format(Locale.ROOT, " tick %d normal %.0f %.0f by %.4f at %.4f %.4f %.4f, own %.4f %.4f", rows.tick[i], rows.normalX[i], rows.normalZ[i], worst, p.posX, p.posY, p.posZ, q.posX, q.posZ);
            }
        }
        return String.format(Locale.ROOT, "%.4g%s", descent.relaxedMiss, row);
    }

    private String shape(int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int t = from + 1; t <= to; t++) {
            String e = event(t, 0);
            b.append(e.isEmpty() || e.startsWith("wall") ? "" : " " + e.substring(0, e.indexOf('@')));
        }
        return b.toString();
    }

    private void measure(Fit fit, int from) {
        measure(fit, from, false);
        if (fit.same < fit.candidate.ticks) {
            int free = fit.same;
            measure(fit, from, true);
            fit.walls = fit.same > free;
        }
    }

    private void measure(Fit fit, int from, boolean walls) {
        fit.broken = 0;
        WindowRollout rollout = new WindowRollout(states[from], scene);
        rollout.realWalls = walls;
        WindowRows rows = new WindowRows(scene, rollout, target(states[from]));
        rows.stepsFromEdge = true;
        rows.anyMotion = fit.candidate.grab != null;
        rows.offset = from;
        rollout.givenKeys = Arrays.copyOf(Arrays.copyOfRange(path.keys, from, ticks), WindowRollout.MAX_TICKS);
        rollout.givenYaws = Arrays.copyOf(Arrays.copyOfRange(path.yaws, from, ticks), WindowRollout.MAX_TICKS);
        PlanCandidate c = fit.candidate;
        for (int i = 0; i <= Math.min(c.ticks + 1, WindowRollout.MAX_TICKS); i++) {
            rollout.states[i].posY = Double.NaN;
        }
        boolean plays = rollout.play(c.plan, new double[WindowRollout.MAX_TICKS]);
        int reached = 0;
        while (reached < c.ticks && (!plays || reached < rollout.length) && same(rollout.states[reached + 1], states[from + reached + 1])) {
            reached++;
        }
        fit.same = reached;
        fit.worst = Double.MAX_VALUE;
        if (!plays || reached < c.ticks) {
            return;
        }
        rows.collect(c.plan);
        fit.worst = 0.0;
        for (int i = 0; i < rows.count; i++) {
            if (rows.value[i] > BROKEN) {
                fit.broken++;
                if (rows.value[i] > fit.worst) {
                    fit.worst = rows.value[i];
                    int t = rows.tick[i];
                    FastPlayer s = states[from + t];
                    fit.cause = String.format(Locale.ROOT, " [tick %d normal %.0f %.0f %s by %.5f at %.4f %.4f %.4f]%s", from + t, rows.normalX[i], rows.normalZ[i], s.onGround ? "ground" : "air", rows.value[i], s.posX, s.posY, s.posZ, around(from + t, 0, ticks));
                }
            }
        }
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return Math.abs(a.posX - b.posX) + Math.abs(a.posY - b.posY) + Math.abs(a.posZ - b.posZ) < SAME;
    }

    private WindowRows.Target target(FastPlayer origin) {
        return new WindowRows.Target(new double[]{goal.region().min.x, goal.region().max.x, goal.region().min.z, goal.region().max.z});
    }

    private final class Landed implements WindowDescent.Replay {
        final int from;
        final Movement189 movement = new Movement189(world);
        final WaveSearch.Goal reach = WaveRoute.reach(goal);
        PlanCandidate of;
        boolean any;
        String parted = "";

        Landed(int from) {
            this.from = from;
        }

        @Override
        public boolean lands(WindowRollout rollout) {
            FastPlayer p = states[from].copy();
            for (int i = 0; i < rollout.length; i++) {
                p.yaw = rollout.yaws[i];
                movement.world(timeline.at(from + i));
                movement.tick(p, rollout.keys[i]);
                if (reach.reached(p) || of.grab != null && grips(p) && i + 1 >= of.ticks) {
                    any = true;
                    return true;
                }
                if (parted.isEmpty() && !same(p, rollout.states[i + 1])) {
                    FastPlayer q = rollout.states[i + 1];
                    parted = String.format(Locale.ROOT, "PARTS at %d of %d: plan %.4f %.4f %.4f %s, game %.4f %.4f %.4f %s", from + i + 1, from + of.ticks, q.posX, q.posY, q.posZ, q.onGround ? "G" : "a", p.posX, p.posY, p.posZ, p.onGround ? "G" : "a");
                }
            }
            return false;
        }

        @Override
        public boolean gained() {
            return any;
        }
    }
}
