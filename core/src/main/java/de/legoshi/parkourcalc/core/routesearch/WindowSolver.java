package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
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
    private final double goalHeight;
    private final Set<String> tried = new HashSet<String>();
    private final WaveSearch.Goal goal;
    private final Config config;
    private final StringBuilder note = new StringBuilder();
    private long sims;
    private long workBefore;
    private WindowSearch running;
    private int[] foundKeys;
    private float[] foundYaws;

    public WindowSolver(FastWorld world, FastWorld[] worlds, FastPlayer origin, double[] goalRect, double goalHeight,
                        WaveSearch.Goal goal, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goalRect = goalRect;
        this.goalHeight = goalHeight;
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

    private boolean shorten(int[] pressed, float[] yaws) {
        int[] keys = pressed.clone();
        WaveYaw.dropIdleJumps(world, worlds, origin, keys, yaws);
        FastPlayer[] trace = play(keys, yaws);
        int free = afterMedium(trace, ~0);
        int climbs = afterMedium(trace, ~LADDER);
        if (window(trace, keys, yaws, free, keys.length) || climbs < free && window(trace, keys, yaws, climbs, keys.length)) {
            return true;
        }
        int end = trace.length;
        for (int i = trace.length - 1; i >= 0; i--) {
            if (dry(trace[i])) {
                continue;
            }
            if (end < trace.length && end > i + 1 && partial(trace, keys, yaws, i + 1, end)) {
                return true;
            }
            end = i;
        }
        return end < trace.length && partial(trace, keys, yaws, 0, end);
    }

    private boolean partial(FastPlayer[] trace, int[] keys, float[] yaws, int from, int wet) {
        int grab = grabAfter(trace, wet);
        return grab > 0 && window(trace, keys, yaws, from, grab)
                || window(trace, keys, yaws, from, lastGround(trace, from, wet));
    }

    private static int grabAfter(FastPlayer[] trace, int from) {
        for (int i = from; i < trace.length && !trace[i].onGround && !trace[i].inWater && (trace[i].medium & ~LADDER) == 0; i++) {
            if (WindowScene.holds(trace[i])) {
                return i;
            }
            if (i > from && trace[i].medium == 0) {
                break;
            }
        }
        return -1;
    }

    private static boolean dry(FastPlayer p) {
        return p.medium == 0 && !p.inWater;
    }

    private static int lastGround(FastPlayer[] trace, int from, int to) {
        int at = to - 1;
        while (at > from && !trace[at].onGround) {
            at--;
        }
        return at;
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

    private boolean window(final FastPlayer[] trace, final int[] keys, final float[] yaws, final int from, final int to) {
        if (to - from < SHORTEST || to - from > WindowRollout.MAX_TICKS || spent()) {
            return false;
        }
        String name = Arrays.hashCode(Arrays.copyOfRange(keys, from, keys.length)) + ":"
                + Arrays.hashCode(Arrays.copyOfRange(yaws, from, yaws.length)) + ":" + trace[from].posX + ":" + trace[from].posZ + ":" + (to - from);
        if (!tried.add(name)) {
            return false;
        }
        final WindowTail tail = to == keys.length ? null : new WindowTail(world, worlds, trace[to], Arrays.copyOfRange(keys, to, keys.length),
                Arrays.copyOfRange(yaws, to, yaws.length), goal, goalRect, goalHeight, config.cancelled);
        WindowRows.Target target = tail == null ? new WindowRows.Target(goalRect) : tail.target(to - 1);
        foundKeys = null;
        String text = "rigid tail";
        boolean found = false;
        if (target != null) {
            WindowSearch search = new WindowSearch(Arrays.copyOfRange(trace, from, to + 1),
                    Arrays.copyOfRange(keys, from, to), Arrays.copyOfRange(yaws, from, to),
                    new WindowScene.Timeline() {
                        @Override
                        public FastWorld at(int tick) {
                            return worldAt(from + tick);
                        }
                    }, target, new WindowDescent.Replay() {
                @Override
                public boolean lands(WindowRollout rollout) {
                    return tail == null ? replay(trace[from], keys, yaws, from, rollout)
                            : replayInto(tail, trace[from], keys, yaws, from, rollout);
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
            found = search.run();
            sims += search.ticks();
            workBefore += search.work();
            running = null;
            text = search.note();
        }
        if (tail != null) {
            sims += tail.ticks;
            workBefore += tail.ticks;
        }
        note.append(" [").append(from).append('-').append(to).append(' ').append(text).append(']');
        return found;
    }

    private FastPlayer replayWindow(FastPlayer start, int from, WindowRollout rollout) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = start.copy();
        for (int i = 0; i < rollout.length; i++) {
            p.yaw = rollout.yaws[i];
            movement.world(worldAt(from + i));
            movement.tick(p, rollout.keys[i]);
            sims++;
        }
        return p;
    }

    private boolean replayInto(WindowTail tail, FastPlayer start, int[] keys, float[] yaws, int from, WindowRollout rollout) {
        FastPlayer p = replayWindow(start, from, rollout);
        int joint = from + rollout.length;
        if (!tail.finish(p, joint) || joint + tail.landedKeys.length >= keys.length) {
            return false;
        }
        foundKeys = Arrays.copyOf(keys, joint + tail.landedKeys.length);
        foundYaws = Arrays.copyOf(yaws, foundKeys.length);
        System.arraycopy(rollout.keys, 0, foundKeys, from, rollout.length);
        System.arraycopy(rollout.yaws, 0, foundYaws, from, rollout.length);
        System.arraycopy(tail.landedKeys, 0, foundKeys, joint, tail.landedKeys.length);
        System.arraycopy(tail.landedYaws, 0, foundYaws, joint, tail.landedYaws.length);
        return true;
    }

    private boolean replay(FastPlayer start, int[] keys, float[] yaws, int from, WindowRollout rollout) {
        Movement189 movement = Movement189.on(world);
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
        Movement189 movement = Movement189.on(world);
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
