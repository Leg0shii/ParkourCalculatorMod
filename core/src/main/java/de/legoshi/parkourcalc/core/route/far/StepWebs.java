package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class StepWebs {

    private static final int WIDTH = 50;
    private static final int MOST_WIDE = 5;
    private static final int HEADINGS = 16;
    private static final int LEANS = 4;
    private static final float LEAN = 10.0F;
    private static final double GOLDEN = 137.50776;
    private static final int LONGEST = 100;
    private static final int HOLDS = 3;
    private static final int RUNS = 12;
    private static final int LATER = 6;
    private static final double SIDE = 14.0;
    private static final double DEEPEST = 40.0;
    private static final double COARSE = 0.1;
    private static final double FINE = 0.005;
    private static final double AHEAD = 4.0;
    private static final double HOPE = 20.0;
    private static final double SPEED = 0.25;
    private static final double RISES = 0.12;
    private static final double FALLS = 0.6;
    private static final int WALK = StepRuns.RUN;
    private static final int LEAP = StepRuns.RUN | FastMovement.JUMP;
    private static final float ASIDE = 45.0F;
    private static final int NEAR = 5;
    private static final int BELOW = 6;
    private static final int ABOVE = 2;

    private static final class Drift {
        private final FastPlayer player;
        private final Drift before;
        private final int keys;
        private final float yaw;
        private final int tick;
        private final boolean runs;
        private final boolean soaked;
        private final double misses;
        private int rank;

        private Drift(FastPlayer player, Drift before, int keys, float yaw, int tick, boolean runs, boolean soaked, double misses) {
            this.player = player;
            this.before = before;
            this.keys = keys;
            this.yaw = yaw;
            this.tick = tick;
            this.runs = runs;
            this.soaked = soaked;
            this.misses = misses;
        }

        private boolean leaps(int keys, int at) {
            return runs && keys == LEAP && at == tick;
        }

        private int pressed(int keys, int at) {
            return leaps(keys, at) ? keys : (runs && keys == LEAP ? WALK : keys) | FastMovement.A;
        }

        private float faces(int keys, float yaw, int at) {
            return leaps(keys, at) ? yaw : yaw + ASIDE;
        }
    }

    private static final class End {
        private final Drift last;
        private final int keys;
        private final float yaw;
        private final int ticks;
        private final double speed;

        private End(Drift last, int keys, float yaw, int ticks, double speed) {
            this.last = last;
            this.keys = keys;
            this.yaw = yaw;
            this.ticks = ticks;
            this.speed = speed;
        }
    }

    private final StepBoard board;

    StepWebs(StepBoard board) {
        this.board = board;
    }

    static boolean near(StepArrival from, StepWorlds worlds) {
        if (from.webs == null) {
            from.webs = webs(from.player, worlds.at(from.tick));
        }
        return from.webs;
    }

    private static boolean webs(FastPlayer p, FastWorld world) {
        int x = (int) Math.floor(p.posX);
        int y = (int) Math.floor(p.posY);
        int z = (int) Math.floor(p.posZ);
        for (int i = x - NEAR; i <= x + NEAR; i++) {
            for (int k = z - NEAR; k <= z + NEAR; k++) {
                for (int j = y - BELOW; j <= y + ABOVE; j++) {
                    if (world.at(i, j, k).has(BlockKind.WEB)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    void search(StepArrival from) {
        new Search(from, WIDTH << Math.min(MOST_WIDE, 2 * from.drifts)).run();
    }

    private final class Search {
        private final StepArrival from;
        private final int width;
        private final List<double[]> marks = new ArrayList<double[]>();
        private final Map<Long, double[]> nearest = new HashMap<Long, double[]>();
        private final List<Map<Long, Drift>> layers = new ArrayList<Map<Long, Drift>>();
        private final Map<RouteChainMap.Node, End[]> ends = new HashMap<RouteChainMap.Node, End[]>();
        private final Movement189 movement;
        private final FastPlayer p;

        private Search(StepArrival from, int width) {
            this.from = from;
            this.width = width;
            this.movement = new Movement189(board.worlds.at(from.tick));
            this.p = from.player.copy();
        }

        private void run() {
            mark();
            for (int tick = 0; tick <= LONGEST; tick++) {
                layers.add(new HashMap<Long, Drift>());
            }
            layers.get(0).put(0L, new Drift(from.player.copy(), null, 0, 0.0F, 0, from.player.onGround, false, 0.0));
            for (int tick = 0; tick < LONGEST && !board.task.over(); tick++) {
                float turn = (float) (tick * GOLDEN % (360.0 / HEADINGS));
                for (Drift drift : best(layers.set(tick, null).values())) {
                    grows(drift, turn);
                }
            }
            for (End[] both : ends.values()) {
                plays(both[0]);
                if (both[1] != both[0]) {
                    plays(both[1]);
                }
            }
        }

        private void mark() {
            Set<Long> cells = new HashSet<Long>();
            synchronized (board) {
                for (RouteChainMap.Node node : board.map.nodes) {
                    if (board.steps.left(node) < StepMap.NEVER && Math.hypot(node.x - p.posX, node.z - p.posZ) < SIDE
                            && cells.add(StepGround.cell((int) Math.floor(node.x), (int) Math.floor(node.height), (int) Math.floor(node.z)))) {
                        marks.add(new double[]{node.x, node.height, node.z, board.steps.left(node)});
                    }
                }
            }
        }

        private List<Drift> best(Collection<Drift> layer) {
            List<Drift> all = new ArrayList<Drift>(layer);
            all.sort((a, b) -> Double.compare(a.misses, b.misses));
            Map<Long, Integer> crowds = new HashMap<Long, Integer>();
            for (Drift drift : all) {
                drift.rank = crowds.merge(half(drift.player) * 2L + (drift.player.inWater ? 1L : 0L), 1, Integer::sum);
            }
            double least = all.isEmpty() ? 0.0 : all.get(0).misses;
            all.removeIf(drift -> drift.misses >= least + HOPE);
            all.sort((a, b) -> a.rank != b.rank ? Integer.compare(a.rank, b.rank) : Double.compare(a.misses, b.misses));
            return all.size() > width ? all.subList(0, width) : all;
        }

        private void grows(Drift drift, float turn) {
            boolean jumps = drift.runs || in(drift.player, drift.tick);
            float along = (float) Math.toDegrees(Math.atan2(-drift.player.motionX, drift.player.motionZ));
            for (int keys : jumps ? new int[]{WALK, LEAP} : new int[]{WALK}) {
                for (int i = 0; i < HEADINGS; i++) {
                    drifts(drift, keys, turn + i * 360.0F / HEADINGS - 180.0F);
                }
                for (int i = 0; i < LEANS; i++) {
                    drifts(drift, keys, i == LEANS - 1 ? drift.yaw : along + (i - 1) * LEAN);
                }
            }
        }

        private boolean in(FastPlayer player, int tick) {
            return player.inWater || player.inWeb || StepWorlds.climbs(player, board.worlds.at(from.tick + tick));
        }

        private void drifts(Drift drift, int keys, float yaw) {
            boolean was = in(drift.player, drift.tick);
            boolean runs = drift.runs;
            boolean soaked = drift.soaked;
            p.copyFrom(drift.player);
            for (int tick = drift.tick; tick < LONGEST; ) {
                board.worlds.tick(movement, p, from.tick + tick, drift.pressed(keys, tick), drift.faces(keys, yaw, tick));
                boolean now = in(p, tick);
                tick++;
                soaked |= now;
                if (soaked) {
                    ends(drift, keys, yaw, tick);
                }
                if (runs && p.onGround) {
                    if (tick < RUNS || soaked) {
                        keeps(drift, keys, yaw, tick, true, soaked);
                    }
                    return;
                }
                runs = false;
                if (p.onGround || p.posY < from.player.posY - DEEPEST) {
                    return;
                }
                if (now != was || tick - drift.tick == HOLDS) {
                    keeps(drift, keys, yaw, tick, false, soaked);
                    if (now) {
                        return;
                    }
                    was = false;
                }
            }
        }

        private void ends(Drift drift, int keys, float yaw, int ticks) {
            RouteChainMap.Node node = board.ground.under(p, board.worlds.at(from.tick + ticks - 1));
            boolean own = !p.onGround && !from.player.onGround && (int) Math.floor(p.posX) == (int) Math.floor(from.player.posX)
                    && (int) Math.floor(p.posZ) == (int) Math.floor(from.player.posZ);
            if (node == null || own) {
                return;
            }
            End end = new End(drift, keys, yaw, ticks, Math.hypot(p.motionX, p.motionZ));
            End[] both = ends.computeIfAbsent(node, k -> new End[]{end, end});
            if (ticks < both[0].ticks || ticks == both[0].ticks && end.speed > both[0].speed) {
                both[0] = end;
            }
            if (end.speed > both[1].speed && ticks <= both[0].ticks + LATER) {
                both[1] = end;
            }
        }

        private void keeps(Drift drift, int keys, float yaw, int tick, boolean runs, boolean soaked) {
            double grain = p.inWeb ? FINE : COARSE;
            long key = 17L;
            for (long part : new long[]{(long) Math.floor(p.posX / grain), (long) Math.floor(p.posY / 0.2), (long) Math.floor(p.posZ / grain), Math.round(p.motionX / 0.05),
                    Math.round(p.motionZ / 0.05), Math.round(p.motionY / 0.1), (p.inWater ? 1 : 0) + (runs ? 2 : 0)}) {
                key = key * 1000003L + part;
            }
            if (layers.get(tick).containsKey(key) || marks.isEmpty()) {
                return;
            }
            double[] mark = nearest.computeIfAbsent(half(p), k -> nearest());
            layers.get(tick).put(key, new Drift(p.copy(), drift, keys, yaw, tick, runs, soaked, misses(mark)));
        }

        private double[] nearest() {
            double[] out = marks.get(0);
            for (double[] mark : marks) {
                out = misses(mark) < misses(out) ? mark : out;
            }
            return out;
        }

        private double misses(double[] mark) {
            double up = mark[1] - p.posY;
            return mark[3] + Math.hypot(mark[0] - p.posX - AHEAD * p.motionX, mark[2] - p.posZ - AHEAD * p.motionZ) / SPEED + (up > 0.0 ? up / RISES : -up / FALLS);
        }

        private long half(FastPlayer player) {
            return StepGround.cell((int) Math.floor(player.posX * 2.0), (int) Math.floor(player.posY * 2.0), (int) Math.floor(player.posZ * 2.0));
        }

        private void plays(End end) {
            int[] keys = new int[end.ticks];
            float[] yaws = new float[end.ticks];
            fill(keys, yaws, end.last, end.ticks, end.keys, end.yaw);
            for (Drift drift = end.last; drift.before != null; drift = drift.before) {
                fill(keys, yaws, drift.before, drift.tick, drift.keys, drift.yaw);
            }
            board.plays(from, keys, yaws);
        }

        private void fill(int[] keys, float[] yaws, Drift since, int until, int pressed, float yaw) {
            for (int tick = since.tick; tick < until; tick++) {
                keys[tick] = since.pressed(pressed, tick);
                yaws[tick] = since.faces(pressed, yaw, tick);
            }
        }
    }
}
