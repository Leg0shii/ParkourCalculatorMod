package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class CalmerLength {

    public static final class Result {
        public final List<InputRow> rows;
        public final List<InputRow> shortest;
        public final double[] turns;
        public final double[] shortestTurns;

        Result(List<InputRow> rows, double[] turns, List<InputRow> shortest, double[] shortestTurns) {
            this.rows = rows;
            this.turns = turns;
            this.shortest = shortest;
            this.shortestTurns = shortestTurns;
        }
    }

    static final class Config {
        int threads = 1;
        long nanos = Long.getLong("pkc.route.calmerLengthMs", 4000L) * 1_000_000L;
        long steadyNanos = RouteSiblings.STEADY_NANOS;
        BooleanSupplier cancelled = () -> false;
    }

    public static final boolean ON = !"false".equals(System.getProperty("pkc.route.calmerLength"));
    static final double MOST_TURN = 60.0;
    private static final int MORE = Integer.getInteger("pkc.route.calmerLengthTicks", 1);
    private static final double CALM = Double.parseDouble(System.getProperty("pkc.route.calmerLengthFrom", RouteStyle.ON ? "5" : "2.5"));
    private static final double CALM_TICK = 0.25;
    static final int SHORT = Integer.getInteger("pkc.route.calmerLengthShort", 30);
    private static final double SHORT_CALM = Double.parseDouble(System.getProperty("pkc.route.calmerLengthShortFrom", "5.5"));
    private static final double LONG_CALM_TICK = Double.parseDouble(System.getProperty("pkc.route.calmerLengthTickFrom", "0.12"));
    private static final double WORTH_A_TICK = Double.parseDouble(System.getProperty("pkc.route.calmerLengthShare", "0.75"));
    private static final double SMALLER_TURN = 6.0;
    private static final double SAME_SUM = 1.05;
    private static final double CLEARLY_SMALLER = 0.75;
    private static final double NEAR_SUM = 1.2;
    private static final double FIRST_SHARE = 0.7;
    private static final double EDGE = 0.01;
    private static final double HELPED = 5.0;
    private static final int ENOUGH = 8;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final RouteSiblings.Solver solver;
    private final Config config;
    private final StringBuilder note = new StringBuilder();

    CalmerLength(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, RouteSiblings.Solver solver, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.solver = solver;
        this.config = config;
    }

    static boolean calm(double[] turns, int ticks) {
        return turns[2] <= MOST_TURN && calm(turns[3], ticks);
    }

    static boolean calm(double score, int ticks) {
        return score <= (RouteStyle.ON ? Math.max(CALM, CALM_TICK * ticks) : Math.max(CALM, ticks < SHORT ? SHORT_CALM : LONG_CALM_TICK * ticks));
    }

    public static boolean calm(double score) {
        return score <= CALM;
    }

    public static boolean worthATick(double[] turns, double[] shortest) {
        if (turns[2] > MOST_TURN + EDGE || turns[3] >= shortest[3]) {
            return false;
        }
        return shortest[2] > MOST_TURN + EDGE || turns[3] <= WORTH_A_TICK * shortest[3] || turns[2] <= shortest[2] - SMALLER_TURN && turns[1] <= (turns[2] <= CLEARLY_SMALLER * shortest[2] ? NEAR_SUM : SAME_SUM) * shortest[1]
                || turns[1] <= WORTH_A_TICK * shortest[1];
    }

    String note() {
        return note.toString();
    }

    void told(double[] turns, double[] shortest) {
        note.append(turns == null ? ", nothing to offer" : String.format(Locale.ROOT, ", score %.2f against %.2f", turns[3], shortest[3]));
    }

    static double largest(float from, float[] yaws) {
        double out = 0.0;
        float before = from;
        for (float yaw : yaws) {
            out = Math.max(out, Math.abs(Math.IEEEremainder(yaw - before, 360.0)));
            before = yaw;
        }
        return out;
    }

    private PlanSearch.Given later(PlanSearch.Given route, int more) {
        if (more == 0) {
            return route;
        }
        int[] keys = new int[route.keys.length + more];
        float[] yaws = new float[keys.length];
        Arrays.fill(yaws, 0, more, origin.yaw);
        System.arraycopy(route.keys, 0, keys, more, route.keys.length);
        System.arraycopy(route.yaws, 0, yaws, more, route.yaws.length);
        return WaveYaw.replay(world, worlds, origin, keys, yaws, WaveRoute.reach(goal)) ? new PlanSearch.Given(keys, yaws) : route;
    }

    PlanCalm.Result seek(List<PlanSearch.Given> routes, PlanForward known) {
        int least = routes.get(0).keys.length;
        double shortest = largest(origin.yaw, routes.get(0).yaws);
        long began = System.nanoTime();
        long end = began + config.nanos;
        BooleanSupplier over = () -> config.cancelled.getAsBoolean() || System.nanoTime() > end;
        int most = Math.min(least + MORE, WindowRollout.MAX_TICKS);
        PlanForward ways = known != null && known.map.timed == null && PlanTimed.of(worlds == null ? world : worlds[0], worlds, most + 1, origin, goal.region()) == null ? known.last() > most && known.whole() ? known : new PlanForward(known.map, most, over) : null;
        for (int ticks = least + 1; ticks <= most && !over.getAsBoolean(); ticks++) {
            long now = System.nanoTime();
            RouteSiblings.Config c = new RouteSiblings.Config();
            c.threads = config.threads;
            c.nanos = ticks < most ? (long) (FIRST_SHARE * (end - now)) : end - now;
            c.cancelled = config.cancelled;
            c.steadyNanos = config.steadyNanos;
            RouteSiblings siblings = new RouteSiblings(world, worlds, origin, goal, solver, c);
            List<PlanSearch.Given> from = new ArrayList<PlanSearch.Given>();
            for (PlanSearch.Given route : routes) {
                if (route.keys.length <= ticks) {
                    from.add(later(route, ticks - route.keys.length));
                }
            }
            PlanCalm.Result calm = siblings.longer(from, ticks, most, ways, MOST_TURN);
            ways = ways == null ? siblings.ways() : ways;
            double turn = calm == null ? 0.0 : largest(origin.yaw, calm.yaws);
            note.append(String.format(Locale.ROOT, "%s%d ticks in %.1fs: %s, %s", note.length() == 0 ? "" : " | ", ticks, (System.nanoTime() - now) / 1e9,
                    calm == null ? "none" : String.format(Locale.ROOT, "largest %.0f rate %.0f", turn, calm.cost), siblings.note()));
            if (calm != null && turn <= MOST_TURN) {
                return calm;
            }
            if (calm != null && turn > shortest - HELPED && siblings.calmed() >= ENOUGH) {
                note.append(", a tick more does not help");
                return null;
            }
        }
        return null;
    }
}
