package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class StepWebs {

    private static final int WIDTH = 50;
    private static final int MOST_WIDE = 5;
    private static final int HEADINGS = 16;
    private static final int LEANS = 4;
    private static final float LEAN = 10.0F;
    private static final double GOLDEN = 137.50776;
    private static final int LONGEST = 100;
    private static final int STUCK = 900;
    private static final int AIMED = 4;
    private static final int CAUGHT = 200;
    private static final double ROOM = 40.0;
    private static final double CREEPS = 0.25 * MovementRules.SPRINT_AIR_PUSH;
    private static final double SINKS = MovementRules.GRAVITY * MovementRules.FALL_DRAG * 0.05;
    private static final double LOOKS = 0.1;
    private static final double THIN = 0.02;
    private static final double GRAIN = 0.05;
    private static final double DEEP = 0.02;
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
        private final int stuck;
        private final boolean runs;
        private final boolean soaked;
        private final double misses;
        private int rank;

        private Drift(FastPlayer player, Drift before, int keys, float yaw, int tick, int stuck, boolean runs, boolean soaked, double misses) {
            this.player = player;
            this.before = before;
            this.keys = keys;
            this.yaw = yaw;
            this.tick = tick;
            this.stuck = stuck;
            this.runs = runs;
            this.soaked = soaked;
            this.misses = misses;
        }

        private boolean leaps(int keys, int at) {
            return runs && keys == LEAP && at == tick;
        }

        private int pressed(int keys, int at) {
            return leaps(keys, at) || keys == 0 ? keys : (runs && keys == LEAP ? WALK : keys) | FastMovement.A;
        }

        private float faces(int keys, float yaw, int at) {
            return leaps(keys, at) || keys == 0 ? yaw : yaw + ASIDE;
        }
    }

    private static final class End {
        private final Drift last;
        private final int keys;
        private final float yaw;
        private final int ticks;
        private final double speed;
        private final double total;

        private End(Drift last, int keys, float yaw, int ticks, double speed, double total) {
            this.last = last;
            this.keys = keys;
            this.yaw = yaw;
            this.ticks = ticks;
            this.speed = speed;
            this.total = total;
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

    static int leaves(StepArrival from, StepLand.Node to, StepWorlds worlds) {
        FastPlayer p = from.player.copy();
        Movement189 movement = Movement189.on(worlds.at(from.tick));
        float yaw = (float) Math.toDegrees(Math.atan2(p.posX - to.x, to.z - p.posZ));
        int ticks = 0;
        while (p.inWeb && ticks < CAUGHT) {
            worlds.tick(movement, p, from.tick + ticks++, WALK, yaw);
        }
        return ticks;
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
        private final Map<Long, Integer> soonest = new HashMap<Long, Integer>();
        private final Map<StepLand.Node, End[]> ends = new HashMap<StepLand.Node, End[]>();
        private final Movement189 movement;
        private final FastPlayer p;
        private final StepLand.Node aim;
        private int aimed = Integer.MAX_VALUE;
        private double least = StepMap.NEVER;

        private Search(StepArrival from, int width) {
            this.from = from;
            this.width = width;
            this.movement = Movement189.on(board.worlds.at(from.tick));
            this.p = from.player.copy();
            synchronized (board) {
                this.aim = board.map.nodes.stream().filter(node -> node.aim).findFirst().orElse(null);
            }
        }

        private void run() {
            mark();
            for (int tick = 0; tick <= LONGEST + STUCK; tick++) {
                layers.add(new HashMap<Long, Drift>());
            }
            layers.get(0).put(0L, new Drift(from.player.copy(), null, 0, 0.0F, 0, 0, from.player.onGround, false, 0.0));
            for (int tick = 0; tick < LONGEST + STUCK && from.tick + tick < Math.min(aimed, board.best()) && !board.task.over(); tick++) {
                float turn = (float) (tick * GOLDEN % (360.0 / HEADINGS));
                Map<Boolean, List<Drift>> layer = layers.set(tick, null).values().stream().collect(Collectors.partitioningBy(drift -> drift.player.inWeb));
                for (Drift drift : best(layer.get(false))) {
                    grows(drift, turn);
                }
                for (Drift drift : best(layer.get(true))) {
                    sinks(drift, turn);
                }
            }
            for (End[] some : ends.values()) {
                Arrays.stream(some).distinct().forEach(this::plays);
            }
        }

        private void mark() {
            Set<Long> cells = new HashSet<Long>();
            synchronized (board) {
                for (StepLand.Node node : board.map.nodes) {
                    if (board.steps.left(node) < StepMap.NEVER && Math.hypot(node.x - p.posX, node.z - p.posZ) < SIDE
                            && cells.add(StepGround.cell((int) Math.floor(node.x), (int) Math.floor(node.height), (int) Math.floor(node.z)))) {
                        marks.add(new double[]{node.x, node.height, node.z, board.steps.left(node), node.region[0], node.region[1], node.region[2], node.region[3]});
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

        private void sinks(Drift drift, float turn) {
            if (soonest(drift.player) < drift.tick || drift.tick + drift.misses > least + ROOM || board.task.over()) {
                return;
            }
            sinks(drift, 0, drift.yaw);
            for (int i = 0; i < HEADINGS; i++) {
                sinks(drift, WALK, turn + i * 360.0F / HEADINGS - 180.0F);
            }
            FastPlayer at = drift.player;
            marks.stream().sorted(Comparator.comparingDouble(mark -> misses(at, mark))).limit(AIMED).forEach(mark -> {
                double x = Math.max(mark[4] + THIN, Math.min(mark[5] - THIN, at.posX)) - at.posX;
                double z = Math.max(mark[6] + THIN, Math.min(mark[7] - THIN, at.posZ)) - at.posZ;
                if (x != 0.0 || z != 0.0) {
                    sinks(drift, WALK, (float) Math.toDegrees(Math.atan2(-x, z)));
                }
            });
        }

        private void sinks(Drift drift, int keys, float yaw) {
            p.copyFrom(drift.player);
            boolean stood = p.onGround;
            boolean hit = p.collidedHorizontally;
            long part = half(p);
            for (int tick = drift.tick; tick - drift.tick + drift.stuck < STUCK && from.tick + tick < board.best(); ) {
                board.worlds.tick(movement, p, from.tick + tick, drift.pressed(keys, tick), drift.faces(keys, yaw, tick));
                tick++;
                ends(drift, keys, yaw, tick);
                boolean turns = p.onGround != stood || p.collidedHorizontally && !hit;
                if (!p.inWeb || turns || from.drifts > 0 && half(p) != part) {
                    keeps(drift, keys, yaw, tick, tick - drift.tick, p.inWeb && p.onGround, true);
                }
                if (!p.inWeb || p.collidedHorizontally || keys == 0 && p.onGround) {
                    return;
                }
                stood = p.onGround;
                hit = p.collidedHorizontally;
                part = half(p);
            }
        }

        private int soonest(FastPlayer player) {
            return soonest.getOrDefault(place(player), Integer.MAX_VALUE);
        }

        private long place(FastPlayer player) {
            long key = player.inWeb ? 3L : 5L;
            for (double part : new double[]{player.posX / GRAIN, player.posY / DEEP, player.posZ / GRAIN}) {
                key = key * 1000003L + (long) Math.floor(part);
            }
            return key;
        }

        private boolean in(FastPlayer player, int tick) {
            return player.inWater || player.inWeb || StepWorlds.climbs(player, board.worlds.at(from.tick + tick));
        }

        private void drifts(Drift drift, int keys, float yaw) {
            boolean was = in(drift.player, drift.tick);
            boolean runs = drift.runs;
            boolean soaked = drift.soaked;
            p.copyFrom(drift.player);
            for (int tick = drift.tick; tick - drift.stuck < LONGEST; ) {
                board.worlds.tick(movement, p, from.tick + tick, drift.pressed(keys, tick), drift.faces(keys, yaw, tick));
                boolean now = in(p, tick);
                tick++;
                soaked |= now;
                if (soaked) {
                    ends(drift, keys, yaw, tick);
                }
                if (runs && p.onGround) {
                    if (tick < RUNS || soaked) {
                        keeps(drift, keys, yaw, tick, 0, true, soaked);
                    }
                    return;
                }
                runs = false;
                if (p.onGround || p.posY < from.player.posY - DEEPEST) {
                    return;
                }
                if (now != was || tick - drift.tick == HOLDS) {
                    keeps(drift, keys, yaw, tick, 0, false, soaked);
                    if (now) {
                        return;
                    }
                    was = false;
                }
            }
        }

        private void ends(Drift drift, int keys, float yaw, int ticks) {
            boolean there = aim != null && StepWorlds.on(p, board.task.goal);
            StepLand.Node node = there ? aim : board.ground.under(p, board.worlds.at(from.tick + ticks - 1));
            boolean own = !p.onGround && !from.player.onGround && (int) Math.floor(p.posX) == (int) Math.floor(from.player.posX)
                    && (int) Math.floor(p.posZ) == (int) Math.floor(from.player.posZ);
            if (node == null || own) {
                return;
            }
            aimed = node.aim ? Math.min(aimed, from.tick + ticks) : aimed;
            double left = p.inWeb || marks.isEmpty() ? StepMap.NEVER : misses(p, nearest.computeIfAbsent(half(p), k -> nearest()));
            End end = new End(drift, keys, yaw, ticks, Math.hypot(p.motionX, p.motionZ), ticks + left);
            End[] some = ends.computeIfAbsent(node, k -> new End[]{end, end, end});
            if (ticks < some[0].ticks || ticks == some[0].ticks && end.speed > some[0].speed) {
                some[0] = end;
            }
            if (end.speed > some[1].speed && ticks <= some[0].ticks + LATER) {
                some[1] = end;
            }
            least = Math.min(least, end.total);
            if (end.total < some[2].total) {
                some[2] = end;
            }
        }

        private void keeps(Drift drift, int keys, float yaw, int tick, int stuck, boolean runs, boolean soaked) {
            boolean still = p.motionX == 0.0 && p.motionZ == 0.0 && (p.inWeb || stuck > 0);
            if (still) {
                long place = place(p);
                if (soonest.getOrDefault(place, Integer.MAX_VALUE) <= tick) {
                    return;
                }
                soonest.put(place, tick);
            }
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
            layers.get(tick).put(key, new Drift(p.copy(), drift, keys, yaw, tick, drift.stuck + stuck, runs, soaked, misses(p, mark) + crosses(mark)));
        }

        private double[] nearest() {
            double[] out = marks.get(0);
            for (double[] mark : marks) {
                out = misses(p, mark) < misses(p, out) ? mark : out;
            }
            return out;
        }

        private double crosses(double[] mark) {
            if (!p.inWeb) {
                return 0.0;
            }
            FastWorld world = board.worlds.at(from.tick);
            double way = Math.hypot(mark[0] - p.posX, mark[2] - p.posZ);
            double side = 0.0;
            while (side < way && touches(world, p.posX + (mark[0] - p.posX) * side / way, p.posY, p.posZ + (mark[2] - p.posZ) * side / way)) {
                side += LOOKS;
            }
            double down = 0.0;
            while (down < DEEPEST && touches(world, p.posX, p.posY - down, p.posZ)) {
                down += LOOKS;
            }
            return Math.min(side / CREEPS, down / SINKS);
        }

        private boolean touches(FastWorld world, double x, double y, double z) {
            for (int i = (int) Math.floor(x - MovementRules.HALF_WIDTH); i <= (int) Math.floor(x + MovementRules.HALF_WIDTH); i++) {
                for (int k = (int) Math.floor(z - MovementRules.HALF_WIDTH); k <= (int) Math.floor(z + MovementRules.HALF_WIDTH); k++) {
                    for (int j = (int) Math.floor(y); j <= (int) Math.floor(y + StepBlocks.TALL); j++) {
                        if (world.at(i, j, k).has(BlockKind.WEB)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private double misses(FastPlayer p, double[] mark) {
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
