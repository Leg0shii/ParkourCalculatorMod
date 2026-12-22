package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class WindowSolver {

    public static final class Config {
        public long maxWork = 12_000_000L;
        public BiConsumer<int[], float[]> gained;
        public BooleanSupplier cancelled = new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return false;
            }
        };
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public long sims;
        public long work;
        public String note = "";
    }

    private static final int LADDER = Movement189.MEDIUM_LADDER;
    private static final int SHORTEST = 3;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final double[] goalRect;
    private final WaveSearch.Goal goal;
    private final Config config;
    private final StringBuilder note = new StringBuilder();
    private long sims;
    private long workBefore;
    private WindowSearch running;
    private int[] foundKeys;
    private float[] foundYaws;

    public WindowSolver(FastWorld world, FastWorld[] worlds, FastPlayer origin, double[] goalRect, WaveSearch.Goal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goalRect = goalRect;
        this.goal = goal;
        this.config = config;
    }

    public Result solve(int[] keys, float[] yaws) {
        Result result = new Result();
        result.keys = keys;
        result.yaws = yaws;
        while (!spent() && result.keys.length > SHORTEST && shorten(result.keys, result.yaws)) {
            result.keys = foundKeys;
            result.yaws = foundYaws;
            note.append(" -> ").append(foundKeys.length).append(String.format(Locale.ROOT, " at %dk", sims / 1000L));
            if (config.gained != null) {
                config.gained.accept(foundKeys, foundYaws);
            }
        }
        result.sims = sims;
        result.work = work();
        result.note = note.toString().trim();
        return result;
    }

    private long work() {
        return workBefore + (running == null ? 0L : running.work());
    }

    private boolean spent() {
        return work() >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private boolean shorten(int[] keys, float[] yaws) {
        FastPlayer[] trace = play(keys, yaws);
        int free = afterMedium(trace, ~0);
        int climbs = afterMedium(trace, ~LADDER);
        return window(trace, keys, yaws, free) || climbs < free && window(trace, keys, yaws, climbs);
    }

    private static int afterMedium(FastPlayer[] trace, int mask) {
        int from = 0;
        for (int i = 0; i < trace.length; i++) {
            if ((trace[i].medium & mask) != 0 || trace[i].inWater) {
                from = i + 1;
            }
        }
        return from;
    }

    private boolean window(final FastPlayer[] trace, final int[] keys, final float[] yaws, final int from) {
        if (keys.length - from < SHORTEST || spent()) {
            return false;
        }
        WindowSearch search = new WindowSearch(Arrays.copyOfRange(trace, from, trace.length),
                Arrays.copyOfRange(keys, from, keys.length), Arrays.copyOfRange(yaws, from, yaws.length),
                new WindowScene.Timeline() {
                    @Override
                    public FastWorld at(int tick) {
                        return worldAt(from + tick);
                    }
                }, new WindowRows.Target(goalRect), new WindowDescent.Replay() {
            @Override
            public boolean lands(WindowRollout rollout) {
                return replay(trace[from], keys, yaws, from, rollout);
            }

            @Override
            public boolean gained() {
                return foundKeys != null && foundKeys.length < keys.length;
            }
        }, new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return spent();
            }
        });
        running = search;
        foundKeys = null;
        boolean found = search.run();
        sims += search.ticks();
        workBefore += search.work();
        running = null;
        note.append(" [").append(from).append(' ').append(search.note()).append(']');
        return found;
    }

    private boolean replay(FastPlayer start, int[] keys, float[] yaws, int from, WindowRollout rollout) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < rollout.length; i++) {
            p.yaw = rollout.yaws[i];
            movement.world(worldAt(from + i));
            movement.tick(p, rollout.keys[i]);
            sims++;
            if (goal.reached(p)) {
                if (from + i + 1 > keys.length) {
                    return false;
                }
                foundKeys = Arrays.copyOf(keys, from + i + 1);
                foundYaws = Arrays.copyOf(yaws, from + i + 1);
                System.arraycopy(rollout.keys, 0, foundKeys, from, i + 1);
                System.arraycopy(rollout.yaws, 0, foundYaws, from, i + 1);
                return true;
            }
        }
        return false;
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            sims++;
            out[i + 1] = p.copy();
        }
        return out;
    }
}
