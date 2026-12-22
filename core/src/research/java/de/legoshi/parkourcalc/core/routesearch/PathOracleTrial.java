package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

final class PathOracleTrial {

    private static final Map<FastWorld, PathOracleMaker> MAKERS = new IdentityHashMap<FastWorld, PathOracleMaker>();
    private static final int PATHS = Integer.getInteger("pkc.trial.paths", 12);
    private static final int EVERY = Integer.getInteger("pkc.trial.every", 3);
    private static final int ONE = Integer.getInteger("pkc.trial.at", -1);
    private static final int SHOWN = Integer.getInteger("pkc.trial.shown", -1);
    private static final long SEED = Long.getLong("pkc.trial.seed", 1L);
    private static final long RIVAL_WORK = Long.getLong("pkc.trial.rival", 300_000L);
    private static final int TRIES = 20;
    private static final double[] NOISES = {0.5, 3.0, 12.0};

    private final String label;
    private final PathOracleMaker.Path route;
    private final WindowScene.Timeline timeline;
    private final Map<String, Integer> tally = new TreeMap<String, Integer>();

    PathOracleTrial(String label, PathOracleMaker.Path route, WindowScene.Timeline timeline) {
        this.label = label;
        this.route = route;
        this.timeline = timeline;
    }

    void run() {
        long began = System.nanoTime();
        for (int at = ONE >= 0 ? ONE : 0; at < route.keys.length && (ONE < 0 || at == ONE); at += EVERY) {
            from(at);
        }
        System.out.println(String.format(Locale.ROOT, "SUM\t%s\t%s\t%.1f s", label, tally, (System.nanoTime() - began) / 1.0e9));
    }

    private void from(int at) {
        FastWorld world = timeline.at(at);
        PathOracleMaker maker = MAKERS.computeIfAbsent(world, PathOracleMaker::new);
        Random random = new Random(SEED * 1_000_003L + at * 7919L);
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < PATHS; i++) {
            PathOracleMaker.Path path = null;
            for (int k = 0; k < TRIES && path == null; k++) {
                path = make(maker, at, i, random);
            }
            if (path == null) {
                continue;
            }
            path.world = world;
            PathOracleCheck check = new PathOracleCheck(path, false);
            PathOracleCheck.Answer a = check.run();
            if (seen.add(a.events)) {
                tell(at, i, path, check, a);
            }
        }
    }

    private PathOracleMaker.Path make(PathOracleMaker maker, int at, int i, Random random) {
        FastPlayer start = route.states[at];
        int left = route.keys.length - at;
        if (i % 4 == 3 || left < 3) {
            return maker.from(start, random);
        }
        int along = 2 + random.nextInt(left);
        int[] keys = Arrays.copyOfRange(route.keys, at, Math.min(route.keys.length, at + along));
        float[] yaws = Arrays.copyOfRange(route.yaws, at, Math.min(route.yaws.length, at + along));
        return maker.along(start, keys, yaws, NOISES[i % 4], random);
    }

    private void tell(int at, int i, PathOracleMaker.Path path, PathOracleCheck check, PathOracleCheck.Answer a) {
        boolean listed = a.verdict == PathOracleCheck.Verdict.RELAXED_MISS || a.verdict == PathOracleCheck.Verdict.LANDS;
        String state = a.verdict == PathOracleCheck.Verdict.LANDS || listed && a.miss < RouteBound.CLOSE ? "held" : listed && a.miss < PlanSolver.SCREEN ? "doubted" : listed ? "refused" : a.verdict.name();
        tally.merge(state, 1, Integer::sum);
        if (state.equals("held") && i != SHOWN || a.verdict == PathOracleCheck.Verdict.WATER) {
            return;
        }
        FastPlayer s = path.start;
        FastPlayer e = path.states[path.ticks()];
        String kind = s.onGround ? "ground" : WindowScene.holds(s) ? "ladder" : "air";
        System.out.println(String.format(Locale.ROOT, "BAD\t%s\t%s\tat %d.%d\t%s\tticks %d part %d-%d ladder %d\tmiss %.4g\trival %s\t%s\t%s", state, label, at, i, kind, path.ticks(), a.from, a.to, a.ladder, a.miss, rival(path), a.cause, a.events));
        if (i == SHOWN) {
            System.out.println("    " + a.plan + a.text + String.format(Locale.ROOT, "\n    end %.4f %.4f %.4f", e.posX, e.posY, e.posZ));
            for (int t = 0; t < path.states.length; t++) {
                FastPlayer p = path.states[t];
                System.out.println(String.format(Locale.ROOT, "      %d %.5f %.5f %.5f v %.4f %.4f %.4f %s%s%s m %d keys %d yaw %.1f %s", t, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "a", p.collidedHorizontally ? "H" : "", p.collidedVertically ? "V" : "", p.medium,
                        t < path.keys.length ? path.keys[t] : 0, t < path.keys.length ? path.yaws[t] : 0.0F, t == 0 ? "" : check.event(t, 0)));
            }
            PrintWriter log = new PrintWriter(System.out);
            PathOracle.blocks(log, path, Integer.getInteger("pkc.oracle.at", path.ticks()));
            log.flush();
        }
    }

    private String rival(PathOracleMaker.Path path) {
        if (RIVAL_WORK <= 0) {
            return "-";
        }
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = RIVAL_WORK;
        c.maxTicks = path.ticks();
        c.whole = false;
        PlanSearch.Result r = new PlanSearch(path.world, null, path.start, PathOracleCheck.goal(path.states[path.ticks()], 0.12), c).run();
        if (!r.found) {
            c.maxWork = 10 * RIVAL_WORK;
            r = new PlanSearch(path.world, null, path.start, PathOracleCheck.goal(path.states[path.ticks()], 0.12), c).run();
        }
        return r.found ? "" + (r.ticks - path.ticks()) : "none";
    }
}
