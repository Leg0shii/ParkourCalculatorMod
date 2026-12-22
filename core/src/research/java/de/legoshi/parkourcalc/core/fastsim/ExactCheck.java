package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

final class ExactCheck {

    static final double SINE = 1.00006;
    private static final double AIR = (double) (float) ((double) 0.02F + (double) 0.02F * 0.3D);
    private static final double LADDER = (double) 0.15F;
    private static final double SNEAK = 0.3 * 0.98 * Math.sqrt(2.0);
    private static final double SAME = 1.0e-9;
    private static final double THIN = 1.0e-8;
    private static final double LOOSE = Double.parseDouble(System.getProperty("pkc.check.loose", "1e-9"));
    private static final double FAR = 1.0e9;
    private static final double[] LEADS = {0.0, 1.0, 2.7361, 6.0, 11.0};

    static double pace(double keep, boolean sprint) {
        double speed = 0.10000000149011612;
        if (sprint) speed *= 1.30000001192092896;
        return speed * 0.16277136 / (keep * keep * keep);
    }

    static double leap(double run) {
        return Math.max(0.2000001 + 0.98 * run, Math.sqrt(0.04000001 + run * run + 0.4000001 * run * Math.sqrt(0.5)));
    }

    private final FastWorld[] times;
    private final FastPlayer start;
    private final double[] goal;
    private final double goalY;
    private final double room;
    private final ExactCheckFile file;
    private final ExactCheckReach reach;
    private final Map<String, Integer> faults = new TreeMap<String, Integer>();
    private final List<String> shown = new ArrayList<String>();
    interface Hint {
        String of(int left, double low, double high, double vy, boolean ground);
    }

    Hint hint;
    FastPlayer probe;
    boolean probed;
    boolean loud;
    double shortest = Double.POSITIVE_INFINITY;
    long outcomes;
    long covered;
    long dead;
    long dropped;

    ExactCheck(FastWorld[] times, FastPlayer start, double[] goal, double goalY, double room, ExactCheckFile file) {
        this.times = times;
        this.start = start;
        this.goal = goal;
        this.goalY = goalY;
        this.room = room;
        this.file = file;
        reach = new ExactCheckReach(times, goalY, room, file.horizon, start.posY);
    }

    private FastWorld world(int tick) {
        return times[Math.min(tick, times.length - 1)];
    }

    private synchronized void fault(String kind, String text) {
        Integer n = faults.get(kind);
        faults.put(kind, n == null ? 1 : n + 1);
        if (n == null || n < 3) shown.add(kind + ": " + text);
    }

    String verdict() {
        return faults.isEmpty() ? "CONFIRMED" : "NOT CONFIRMED " + faults;
    }

    List<String> shown() {
        return shown;
    }

    boolean check(int threads, long until) throws InterruptedException {
        if (start.speed != 0 || start.slowness != 0 || start.jumpBoost != 0 || start.inWater || start.inWeb) fault("START", "potion, water or web");
        for (int p = 0; p < file.passes.size(); p++) {
            List<List<ExactCheckFile.Node>> pass = file.passes.get(p);
            boolean last = p + 1 == file.passes.size();
            if (pass.isEmpty() || !begins(pass.get(0))) fault("START", "not in the first layer of pass " + p);
            for (int t = 0; t < pass.size(); t++) {
                final List<ExactCheckFile.Node> now = pass.get(t);
                final List<ExactCheckFile.Node> next = t + 1 < pass.size() ? pass.get(t + 1) : new ArrayList<ExactCheckFile.Node>();
                final List<ExactCheckFile.Node> before = p == 0 ? null : t + 1 < file.passes.get(p - 1).size() ? file.passes.get(p - 1).get(t + 1) : new ArrayList<ExactCheckFile.Node>();
                final int tick = t;
                final int which = p;
                final AtomicInteger index = new AtomicInteger();
                List<Thread> all = new ArrayList<Thread>();
                for (int i = 0; i < Math.min(threads, now.size()); i++) {
                    Thread thread = new Thread(() -> {
                        for (int k = index.getAndIncrement(); k < now.size() && System.nanoTime() < until; k = index.getAndIncrement()) {
                            try {
                                new Work(which, tick, now.get(k), next, before, last).run();
                            } catch (RuntimeException e) {
                                fault("BROKEN", e + " " + Arrays.toString(Arrays.copyOf(e.getStackTrace(), 3)));
                            }
                        }
                    });
                    thread.start();
                    all.add(thread);
                }
                for (Thread thread : all) thread.join();
                if (System.nanoTime() >= until) {
                    fault("TIME", "pass " + p + " tick " + t + " of " + pass.size());
                    return false;
                }
            }
        }
        return faults.isEmpty();
    }

    static double[] goal(ProofSearch.Goal g) {
        return new double[] {g.minX, g.maxX, g.minZ, g.maxZ};
    }

    boolean holds(ExactCheckFile.Node from, int tick, FastPlayer after) {
        probe = after;
        probed = false;
        shortest = Double.POSITIVE_INFINITY;
        List<ExactCheckFile.Node> none = new ArrayList<ExactCheckFile.Node>();
        new Work(0, tick, from, none, none, true).run();
        probe = null;
        return probed;
    }

    private boolean begins(List<ExactCheckFile.Node> layer) {
        int real = (start.collidedHorizontally ? 1 : 0) + (start.jumpMovementFactor == 0.02F ? 2 : 0);
        for (ExactCheckFile.Node n : layer) {
            if (n.ground != start.onGround || n.vy != start.motionY || start.posY < n.low || start.posY > n.high || (n.gait & ~real) != 0) continue;
            boolean in = start.posX >= n.tile[0] - SAME && start.posX <= n.tile[1] + SAME && start.posZ >= n.tile[2] - SAME && start.posZ <= n.tile[3] + SAME;
            for (int j = 0; j < n.rows.length && in; j++) {
                double[] d = file.directions;
                in = d[4 * j] * start.posX + d[4 * j + 1] * start.posZ + d[4 * j + 2] * start.motionX + d[4 * j + 3] * start.motionZ <= n.rows[j] + SAME;
            }
            if (in) return true;
        }
        return false;
    }

    private final class Outcome {
        ExactCheckRows[] rows;
        double[] from;
        double push;
        boolean ladder;
        double keep;
        final double[] stop = {Double.NaN, Double.NaN};
        final double[] next = {-FAR, FAR, -FAR, FAR};
        final double[] place = new double[4];
        boolean partial;
        boolean still;
        double vy;
        boolean ground;
        double low;
        double high;
        int gait;
        String how;

        private ExactCheckRows rows(int zero) {
            if (rows[zero] == null) {
                double[] box = {from[0], from[1], from[2], from[3], -FAR, FAR, -FAR, FAR};
                if ((zero & 1) != 0) {
                    box[4] = -0.005;
                    box[5] = 0.005;
                }
                if ((zero & 2) != 0) {
                    box[6] = -0.005;
                    box[7] = 0.005;
                }
                rows[zero] = new ExactCheckRows(file.directions, base, box);
            }
            return rows[zero];
        }

        double[] base;

        double most(double l0, double l1, double b0, double b1, double enough) {
            double[] l = {l0, l1};
            double[] b = {b0, b1};
            if (!partial) return most(l, b, new double[] {1.0, 1.0}, null, enough);
            double least = Double.POSITIVE_INFINITY;
            for (int pull = 3; pull >= 0 && least > enough; pull--) {
                double[] mu = {(pull & 1) != 0 ? l0 : 0.0, (pull & 2) != 0 ? l1 : 0.0};
                if ((l0 == 0.0 || !Double.isNaN(stop[0])) && (pull & 1) != 0 || (l1 == 0.0 || !Double.isNaN(stop[1])) && (pull & 2) != 0) continue;
                double worst = ExactCheckRows.NOTHING;
                for (int way = 0; way < 4 && worst < least; way++) worst = Math.max(worst, most(l, b, new double[] {way & 1, way >> 1}, mu, enough));
                least = Math.min(least, worst);
            }
            return least;
        }

        private double most(double[] l, double[] b, double[] share, double[] mu, double enough) {
            double best = ExactCheckRows.NOTHING;
            double fixed = 0.0;
            double[] onPlace = new double[2];
            double[] onMove = new double[2];
            for (int i = 0; i < 2; i++) {
                if (!Double.isNaN(stop[i])) {
                    fixed += l[i] * stop[i];
                    continue;
                }
                onPlace[i] = l[i];
                onMove[i] = (still ? 0.0 : share[i] * l[i]) + keep * b[i];
            }
            for (int mode = 0; mode < 36; mode++) {
                int zero = mode % 4;
                int cx = mode / 4 % 3;
                int cz = mode / 12;
                if (!ladder && cx + cz > 0) break;
                if (!possible(0, (zero & 1) != 0, cx) || !possible(1, (zero & 2) != 0, cz)) continue;
                if (mu == null && ((zero & 1) != 0 && onMove[0] == 0.0 && cx == 0 && Double.isNaN(stop[0]) || (zero & 2) != 0 && onMove[1] == 0.0 && cz == 0 && Double.isNaN(stop[1]))) continue;
                best = Math.max(best, mu != null ? value(fixed, onPlace, onMove, share, zero, cx, cz, mu, enough) : tightest(fixed, onPlace, onMove, share, zero, cx, cz, enough));
                if (enough > -FAR && best > enough) return best;
            }
            return best;
        }

        private boolean possible(int axis, boolean zero, int clamped) {
            ExactCheckRows own = rows[4];
            double low = own.low(2 + axis);
            double high = own.high(2 + axis);
            if (zero && (low >= 0.005 || high <= -0.005 || low == 0.0 && high == 0.0)) return false;
            if (clamped == 0) return true;
            if (zero) return push >= LADDER;
            return clamped == 1 ? high + push >= LADDER : low - push <= -LADDER;
        }

        private double tightest(double fixed, double[] onPlace, double[] onMove, double[] share, int zero, int cx, int cz, double enough) {
            double[] mu = new double[2];
            double best = value(fixed, onPlace, onMove, share, zero, cx, cz, mu, enough);
            for (int round = 0; round < 3 && best > enough; round++) {
                boolean moved = false;
                for (int i = 0; i < 2 && best > enough; i++) {
                    value(fixed, onPlace, onMove, share, zero, cx, cz, mu, -FAR);
                    double sign = reached[i] > next[2 * i + 1] + 1.0e-10 ? 1.0 : reached[i] < next[2 * i] - 1.0e-10 ? -1.0 : 0.0;
                    if (sign == 0.0) continue;
                    double begin = mu[i];
                    double low = 0.0;
                    double high = 0.125;
                    boolean closed = false;
                    for (int k = 0; k < 14; k++) {
                        mu[i] = begin + sign * high;
                        double v = value(fixed, onPlace, onMove, share, zero, cx, cz, mu, -FAR);
                        best = Math.min(best, v);
                        if (v == ExactCheckRows.NOTHING || best <= enough) return best;
                        if (sign > 0 ? reached[i] <= next[2 * i + 1] : reached[i] >= next[2 * i]) {
                            closed = true;
                            break;
                        }
                        low = high;
                        high *= 2.0;
                    }
                    if (!closed) return best;
                    double kept = high;
                    for (int k = 0; k < 30 && best > enough; k++) {
                        double middle = (low + high) / 2.0;
                        mu[i] = begin + sign * middle;
                        double v = value(fixed, onPlace, onMove, share, zero, cx, cz, mu, -FAR);
                        if (v < best) {
                            best = v;
                            kept = middle;
                        }
                        if (sign > 0 ? reached[i] <= next[2 * i + 1] : reached[i] >= next[2 * i]) high = middle;
                        else low = middle;
                    }
                    mu[i] = begin + sign * kept;
                    moved = true;
                }
                if (!moved) break;
            }
            return best;
        }

        private final double[] reached = new double[2];

        private double value(double fixed, double[] onPlace, double[] onMove, double[] share, int zero, int cx, int cz, double[] mu, double enough) {
            double[] p = new double[2];
            double[] w = new double[2];
            double[] free = new double[2];
            double sum = fixed;
            double cap = 0.0;
            for (int i = 0; i < 2; i++) {
                double s = still ? 0.0 : share[i];
                p[i] = onPlace[i] - mu[i];
                w[i] = onMove[i] - mu[i] * s;
                if (mu[i] != 0.0) sum += mu[i] * (mu[i] > 0.0 ? next[2 * i + 1] : next[2 * i]);
                int clamped = i == 0 ? cx : cz;
                if (clamped != 0) {
                    sum += (clamped == 1 ? LADDER : -LADDER) * w[i];
                    free[i] = 0.0;
                } else {
                    free[i] = w[i];
                }
            }
            double size = Math.sqrt(free[0] * free[0] + free[1] * free[1]);
            sum += push * size;
            double v0 = (zero & 1) != 0 ? 0.0 : free[0];
            double v1 = (zero & 2) != 0 ? 0.0 : free[1];
            ExactCheckRows own = rows(zero);
            double most = own.most(p[0], p[1], v0, v1, enough - sum);
            for (int i = 0; i < 2; i++) {
                int clamped = i == 0 ? cx : cz;
                double move = clamped != 0 ? (clamped == 1 ? LADDER : -LADDER) : ((zero & 1 << i) != 0 ? 0.0 : own.at[2 + i]) + (size == 0.0 ? 0.0 : push * free[i] / size);
                reached[i] = own.at[i] + (still ? 0.0 : share[i]) * move;
            }
            if (ladder && most != ExactCheckRows.NOTHING) {
                double capped = fixed;
                for (int i = 0; i < 2; i++) if (mu[i] != 0.0) capped += mu[i] * (mu[i] > 0.0 ? next[2 * i + 1] : next[2 * i]);
                capped += LADDER * (Math.abs(w[0]) + Math.abs(w[1]));
                double part = own.most(p[0], p[1], 0.0, 0.0, enough - capped);
                if (part != ExactCheckRows.NOTHING) return Math.min(sum + most, capped + part);
            }
            return most == ExactCheckRows.NOTHING ? most : sum + most;
        }

        Outcome within(double x0, double x1, double z0, double z1) {
            Outcome o = new Outcome();
            o.rows = rows;
            o.base = base;
            o.from = from;
            o.push = push;
            o.ladder = ladder;
            o.keep = keep;
            o.partial = partial;
            o.still = still;
            o.vy = vy;
            o.ground = ground;
            o.low = low;
            o.high = high;
            o.gait = gait;
            o.how = how;
            double[] cut = {x0, x1, z0, z1};
            for (int i = 0; i < 2; i++) {
                o.stop[i] = stop[i];
                o.next[2 * i] = Double.isNaN(stop[i]) ? Math.max(next[2 * i], cut[2 * i]) : next[2 * i];
                o.next[2 * i + 1] = Double.isNaN(stop[i]) ? Math.min(next[2 * i + 1], cut[2 * i + 1]) : next[2 * i + 1];
                o.place[2 * i] = Math.max(place[2 * i], cut[2 * i]);
                o.place[2 * i + 1] = Math.min(place[2 * i + 1], cut[2 * i + 1]);
            }
            return o;
        }
    }

    private final class Work {
        private final int pass;
        private final int tick;
        private final ExactCheckFile.Node node;
        private final List<ExactCheckFile.Node> next;
        private final List<ExactCheckFile.Node> before;
        private final boolean last;
        private final FastWorld world;
        private final int left;
        private final Map<ExactCheckFile.Node, double[]> spans = new java.util.IdentityHashMap<ExactCheckFile.Node, double[]>();
        private long sum;
        private long held;
        private long gone;
        private long out;

        Work(int pass, int tick, ExactCheckFile.Node node, List<ExactCheckFile.Node> next, List<ExactCheckFile.Node> before, boolean last) {
            this.pass = pass;
            this.tick = tick;
            this.node = node;
            this.next = next;
            this.before = before;
            this.last = last;
            this.world = world(tick);
            this.left = file.horizon - tick - 1;
        }

        void run() {
            double[] tile = node.tile;
            ExactCheckRows whole = new ExactCheckRows(file.directions, node.rows, new double[] {tile[0], tile[1], tile[2], tile[3], -FAR, FAR, -FAR, FAR});
            double[] range = new double[8];
            for (int d = 0; d < 4; d++) {
                double[] c = new double[4];
                c[d] = 1.0;
                range[2 * d + 1] = whole.most(c[0], c[1], c[2], c[3], -FAR);
                range[2 * d] = -whole.most(-c[0], -c[1], -c[2], -c[3], -FAR);
            }
            if (range[1] < range[0] - SAME || range[3] < range[2] - SAME) return;
            double farthest = node.ground ? leap(pace((double) (0.98F * 0.91F), true)) : 0.0261;
            for (double keep : new double[] {(double) (0.6F * 0.91F), (double) (0.8F * 0.91F)}) if (node.ground) farthest = Math.max(farthest, leap(pace(keep, true)));
            double[] room = new double[4];
            for (int i = 0; i < 2; i++) {
                room[2 * i] = range[2 * i] + Math.min(0.0, range[4 + 2 * i]) - farthest;
                room[2 * i + 1] = range[2 * i + 1] + Math.max(0.0, range[5 + 2 * i]) + farthest;
            }
            double reachUp = Math.max(ExactCheckMove.LIFT, Math.max(0.42, node.vy));
            List<double[]> boxes = new ArrayList<double[]>();
            List<TreeSet<Double>> lines = new ArrayList<TreeSet<Double>>();
            TreeSet<Double> levels = new TreeSet<Double>();
            lines.add(new TreeSet<Double>());
            lines.add(new TreeSet<Double>());
            for (int x = floor(room[0]) - 1; x <= floor(room[1]) + 1; x++) {
                for (int z = floor(room[2]) - 1; z <= floor(room[3]) + 1; z++) {
                    for (int y = floor(node.low + Math.min(node.vy, 0.0) - 1.0) - 2; y <= floor(node.high + ExactCheckMove.TALL + reachUp) + 1; y++) {
                        BlockKind k = world.at(x, y, z);
                        if (k.has(BlockKind.AIR)) continue;
                        lines.get(0).add((double) x);
                        lines.get(0).add(x + 1.0);
                        lines.get(1).add((double) z);
                        lines.get(1).add(z + 1.0);
                        for (double inset : k.has(BlockKind.SOUL_SAND) ? new double[] {0.0, 0.001} : k.has(BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB) ? new double[] {0.0} : new double[0]) {
                            lines.get(0).add(x - ExactCheckMove.SIDE + inset);
                            lines.get(0).add(x + 1 + ExactCheckMove.SIDE - inset);
                            lines.get(1).add(z - ExactCheckMove.SIDE + inset);
                            lines.get(1).add(z + 1 + ExactCheckMove.SIDE - inset);
                        }
                        for (int i = 0; i < k.boxCount; i++) {
                            double[] b = {x + k.boxes[6 * i], y + k.boxes[6 * i + 1], z + k.boxes[6 * i + 2], x + k.boxes[6 * i + 3], y + k.boxes[6 * i + 4], z + k.boxes[6 * i + 5]};
                            boxes.add(b);
                            lines.get(0).add(b[0] - ExactCheckMove.SIDE);
                            lines.get(0).add(b[3] + ExactCheckMove.SIDE);
                            lines.get(1).add(b[2] - ExactCheckMove.SIDE);
                            lines.get(1).add(b[5] + ExactCheckMove.SIDE);
                            levels.add(b[1] - ExactCheckMove.TALL);
                            levels.add(b[4]);
                        }
                    }
                }
            }
            ExactCheckMove move = new ExactCheckMove(world, boxes);
            List<double[]> cellsX = cells(lines.get(0), range[0], range[1]);
            List<double[]> cellsZ = cells(lines.get(1), range[2], range[3]);
            List<double[]> toX = cells(lines.get(0), room[0], room[1]);
            List<double[]> toZ = cells(lines.get(1), room[2], room[3]);
            boolean same = tick == 0 || world(tick - 1) == world;
            for (double[] part : heights(levels)) {
                for (double[] cx : cellsX) {
                    for (double[] cz : cellsZ) {
                        double px = middle(cx, range[0], range[1]);
                        double pz = middle(cz, range[2], range[3]);
                        double[] from = {cx[0], cx[1], cz[0], cz[1]};
                        if (same && tick > 0 && move.hits(px, (part[0] + part[1]) / 2.0, pz)) continue;
                        cell(move, part, from, px, pz, range, toX, toZ);
                    }
                }
            }
            synchronized (ExactCheck.this) {
                outcomes += sum;
                covered += held;
                dead += gone;
                dropped += out;
            }
        }

        private double middle(double[] cell, double low, double high) {
            double a = Math.max(cell[0], low);
            double b = Math.min(cell[1], high);
            double m = (a + b) / 2.0;
            double room = Math.min(1.0e-6, (cell[1] - cell[0]) / 4.0);
            return Math.max(cell[0] + room, Math.min(cell[1] - room, m));
        }

        private List<double[]> cells(TreeSet<Double> lines, double low, double high) {
            List<double[]> all = new ArrayList<double[]>();
            double from = -FAR;
            boolean thin = high - low < 4.0 * SAME;
            for (double line : lines) {
                if (line - from < SAME) continue;
                all.add(new double[] {from, line});
                from = line;
            }
            all.add(new double[] {from, FAR});
            List<double[]> out = new ArrayList<double[]>();
            for (double[] c : all) {
                double share = Math.min(c[1], high) - Math.max(c[0], low);
                if (thin ? share > -SAME : share > SAME) out.add(c);
            }
            return out;
        }

        private List<double[]> heights(TreeSet<Double> levels) {
            List<double[]> out = new ArrayList<double[]>();
            if (node.high - node.low < THIN) {
                out.add(new double[] {node.low, node.low});
                return out;
            }
            double vy = Math.abs(node.vy) < 0.005 ? 0.0 : node.vy;
            TreeSet<Double> cuts = new TreeSet<Double>();
            cuts.add(node.low);
            cuts.add(node.high);
            double[] moves = {0.0, vy, Math.max(vy, -0.15), (double) 0.42F, ExactCheckMove.LIFT, -1.0};
            for (double m : moves) {
                for (double level : levels) cuts.add(level - m);
                for (double y = Math.floor(node.low + m) - 1.0; y <= node.high + m + 1.0; y++) {
                    for (double inset : new double[] {0.0, 0.20000000298023224, -0.001, 0.001 - ExactCheckMove.TALL, -ExactCheckMove.TALL}) cuts.add(y - m + inset);
                }
            }
            double from = node.low;
            for (double cut : cuts.subSet(node.low, false, node.high, true)) {
                if (cut - from < THIN) continue;
                out.add(new double[] {from, cut});
                from = cut;
            }
            return out;
        }

        private void cell(ExactCheckMove move, double[] part, double[] from, double px, double pz, double[] range, List<double[]> toX, List<double[]> toZ) {
            double y0 = part[1] > part[0] ? part[0] + (part[1] - part[0]) * 0.4 : part[0];
            double y1 = part[1] > part[0] ? part[0] + (part[1] - part[0]) * 0.6 : part[0];
            boolean ladder = world.at(floor(px), floor(y0), floor(pz)).has(BlockKind.LADDER);
            double keep = node.ground ? (double) (world.at(floor(px), floor(y0) - 1, floor(pz)).slipperiness * 0.91F) : (double) 0.91F;
            boolean contact = (node.gait & 1) != 0;
            boolean slow = (node.gait & 2) != 0;
            ExactCheckRows[] rows = new ExactCheckRows[5];
            rows[4] = new ExactCheckRows(file.directions, node.rows, new double[] {from[0], from[1], from[2], from[3], -FAR, FAR, -FAR, FAR});
            for (int mode = 0; mode < 4; mode++) {
                boolean jump = (mode & 1) != 0;
                boolean sneak = (mode & 2) != 0;
                if (jump && !node.ground) continue;
                double stroll = node.ground ? pace(keep, false) : slow ? (double) 0.02F : AIR;
                double sprint = node.ground && !contact ? pace(keep, true) : stroll;
                double push = sneak ? stroll * SNEAK : jump && !contact ? Math.max(sprint, leap(sprint)) : sprint;
                push = push * SINE + SAME;
                double[] reachable = new double[4];
                for (int i = 0; i < 2; i++) {
                    double back = Math.min(0.0, range[4 + 2 * i]) - push;
                    double forth = Math.max(0.0, range[5 + 2 * i]) + push;
                    if (range[4 + 2 * i] >= 0.005) back = range[4 + 2 * i] - push;
                    if (range[5 + 2 * i] <= -0.005) forth = range[5 + 2 * i] + push;
                    if (sneak && node.ground) {
                        back = Math.min(0.0, back);
                        forth = Math.max(0.0, forth);
                    }
                    if (ladder) {
                        back = Math.max(-LADDER, Math.min(LADDER, back));
                        forth = Math.max(-LADDER, Math.min(LADDER, forth));
                    }
                    reachable[2 * i] = Math.max(from[2 * i], range[2 * i]) + back;
                    reachable[2 * i + 1] = Math.min(from[2 * i + 1], range[2 * i + 1]) + forth;
                }
                boolean open = false;
                if (sneak && node.ground) {
                    for (double[] cx : toX) {
                        for (double[] cz : toZ) if (meets(cx, reachable[0], reachable[1]) && meets(cz, reachable[2], reachable[3])) open |= !move.held(middle(cx, reachable[0], reachable[1]), y0, middle(cz, reachable[2], reachable[3]));
                    }
                }
                for (double[] cx : toX) {
                    if (!meets(cx, reachable[0], reachable[1])) continue;
                    for (double[] cz : toZ) {
                        if (!meets(cz, reachable[2], reachable[3])) continue;
                        double tx = middle(cx, reachable[0], reachable[1]);
                        double tz = middle(cz, reachable[2], reachable[3]);
                        if (open && !move.held(tx, y0, tz)) continue;
                        go(move, part, y0, y1, from, rows, px, pz, tx, tz, cx, cz, jump, sneak, open, false, push, ladder, contact);
                    }
                }
                if (open) go(move, part, y0, y1, from, rows, px, pz, px, pz, new double[] {-FAR, FAR}, new double[] {-FAR, FAR}, jump, true, false, true, push, ladder, contact);
            }
        }

        private boolean meets(double[] cell, double low, double high) {
            return Math.min(cell[1], high) - Math.max(cell[0], low) > (high - low < 4.0 * SAME ? -SAME : SAME);
        }

        private void go(ExactCheckMove move, double[] part, double y0, double y1, double[] from, ExactCheckRows[] rows, double px, double pz, double tx, double tz, double[] cx, double[] cz,
                        boolean jump, boolean sneak, boolean partial, boolean still, double push, boolean ladder, boolean contact) {
            List<ExactCheckMove.End> first = new ArrayList<ExactCheckMove.End>();
            move.run(px, y0, pz, tx, tz, node.vy, node.ground, jump, sneak, first);
            List<ExactCheckMove.End> second = first;
            if (y1 != y0) {
                second = new ArrayList<ExactCheckMove.End>();
                move.run(px, y1, pz, tx, tz, node.vy, node.ground, jump, sneak, second);
                if (second.size() != first.size()) {
                    fault("HEIGHTS", "two samples of one part differ, tick " + tick + " y " + y0 + " " + y1);
                    return;
                }
            }
            for (int i = 0; i < first.size(); i++) {
                ExactCheckMove.End e = first.get(i);
                ExactCheckMove.End f = second.get(i);
                if (e.ground != f.ground || e.vy != f.vy || e.keep != f.keep || e.stopX != f.stopX || e.stopZ != f.stopZ) {
                    fault("HEIGHTS", "two samples of one part end differently, tick " + tick + " y " + y0 + " " + y1);
                    return;
                }
                Outcome o = new Outcome();
                o.rows = rows;
                o.base = node.rows;
                o.from = from;
                o.push = push;
                o.ladder = ladder;
                o.keep = e.keep;
                o.partial = partial;
                o.still = still;
                o.vy = e.vy;
                o.ground = e.ground;
                boolean fixed = y1 != y0 && Math.abs(e.y - f.y) < SAME;
                o.low = fixed || y1 == y0 ? e.y : part[0] + e.y - y0;
                o.high = fixed || y1 == y0 ? e.y : part[1] + e.y - y0;
                o.gait = (e.stopX || e.stopZ ? 1 : 0) + (sneak || contact ? 2 : 0);
                o.next[0] = cx[0];
                o.next[1] = cx[1];
                o.next[2] = cz[0];
                o.next[3] = cz[1];
                if (e.stopX) o.stop[0] = e.x;
                if (e.stopZ) o.stop[1] = e.z;
                o.place[0] = e.stopX ? e.x : still ? from[0] : cx[0];
                o.place[1] = e.stopX ? e.x : still ? from[1] : cx[1];
                o.place[2] = e.stopZ ? e.z : still ? from[2] : cz[0];
                o.place[3] = e.stopZ ? e.z : still ? from[3] : cz[1];
                o.how = (jump ? "jump " : "") + (sneak ? "sneak " : "") + (partial ? "edge " : "") + (still ? "still " : "") + (ladder ? "ladder " : "")
                        + (e.stopX ? "stop x " : "") + (e.stopZ ? "stop z " : "") + (e.medium ? "medium " : "");
                sum++;
                take(o, e, tx - px, tz - pz);
            }
        }

        private boolean holds(Outcome o) {
            FastPlayer q = probe;
            if (loud && o.ground == q.onGround && Math.abs(o.vy - q.motionY) < 1.0e-3 && Math.abs(o.low - q.posY) < 0.1) System.out.println("  WAY " + o.how + "y " + o.low + ".." + o.high + " vy " + o.vy + (o.ground ? " g" : " a") + " gait " + o.gait + " push " + o.push + " keep " + o.keep + " target " + Arrays.toString(o.next));
            if (o.ground != q.onGround || Math.abs(o.vy - q.motionY) > SAME || q.posY < o.low - SAME || q.posY > o.high + SAME) return false;
            int real = (q.collidedHorizontally ? 1 : 0) + (q.jumpMovementFactor == 0.02F ? 2 : 0);
            if ((o.gait & ~real) != 0) return false;
            double[] d = file.directions;
            double worst = -FAR;
            for (int j = 0; j < d.length; j += 4) {
                double most = o.most(d[j], d[j + 1], d[j + 2], d[j + 3], -FAR);
                if (most == ExactCheckRows.NOTHING) return false;
                double miss = d[j] * q.posX + d[j + 1] * q.posZ + d[j + 2] * q.motionX + d[j + 3] * q.motionZ - most;
                if (loud && miss > SAME) System.out.println("    row " + d[j] + " " + d[j + 1] + " " + d[j + 2] + " " + d[j + 3] + " miss " + miss + " base " + (node.rows[j / 4] - most));
                worst = Math.max(worst, d[j] * q.posX + d[j + 1] * q.posZ + d[j + 2] * q.motionX + d[j + 3] * q.motionZ - most);
            }
            shortest = Math.min(shortest, worst);
            return worst <= SAME;
        }

        private void take(Outcome o, ExactCheckMove.End e, double wx, double wz) {
            if (probe != null) {
                probed |= holds(o);
                return;
            }
            if (o.most(0.0, 0.0, 0.0, 0.0, -FAR) == ExactCheckRows.NOTHING) return;
            for (int i = 0; i < 2; i++) {
                if (!Double.isNaN(o.stop[i])) continue;
                double low = -o.most(i == 0 ? -1.0 : 0.0, i == 0 ? 0.0 : -1.0, 0.0, 0.0, -FAR);
                double high = o.most(i == 0 ? 1.0 : 0.0, i == 0 ? 0.0 : 1.0, 0.0, 0.0, -FAR);
                if (low > high + SAME) return;
                o.place[2 * i] = Math.max(o.place[2 * i], low);
                o.place[2 * i + 1] = Math.min(o.place[2 * i + 1], high);
                if (o.place[2 * i] > o.place[2 * i + 1] + SAME) return;
            }
            if (e.medium) {
                if (!isDead(o)) fault("MEDIUM", describe(o));
                return;
            }
            boolean ends = o.ground && o.low <= goalY + room && o.high >= goalY - room && o.place[0] <= goal[1] && o.place[1] >= goal[0] && o.place[2] <= goal[3] && o.place[3] >= goal[2]
                    && !isApart(o.within(goal[0], goal[1], goal[2], goal[3]));
            if (ends) {
                if (last) fault("GOAL", describe(o));
                else if (!node.alive) fault("ALIVE", "reaches the goal but is not kept, " + describe(o));
            }
            if (left <= 0) return;
            List<ExactCheckFile.Node> near = new ArrayList<ExactCheckFile.Node>();
            TreeSet<Double> cutY = new TreeSet<Double>();
            TreeSet<Double> cutX = new TreeSet<Double>();
            TreeSet<Double> cutZ = new TreeSet<Double>();
            for (ExactCheckFile.Node n : next) {
                if (n.ground != o.ground || Math.abs(n.vy - o.vy) > SAME || (n.gait & ~o.gait) != 0 || n.low > o.high + SAME || n.high < o.low - SAME) continue;
                if (!touches(n.tile, o)) continue;
                near.add(n);
                cutY.add(n.low);
                cutY.add(n.high);
                cutX.add(n.tile[0]);
                cutX.add(n.tile[1]);
                cutZ.add(n.tile[2]);
                cutZ.add(n.tile[3]);
                double[] side = spans.get(n);
                if (side == null) spans.put(n, side = span(n));
                cutX.add(side[0]);
                cutX.add(side[1]);
                cutZ.add(side[2]);
                cutZ.add(side[3]);
            }
            for (double[] y : cut(cutY, o.low, o.high)) {
                for (double[] x : cut(cutX, o.place[0], o.place[1])) {
                    for (double[] z : cut(cutZ, o.place[2], o.place[3])) {
                        Outcome one = near.isEmpty() ? o : o.within(x[0], x[1], z[0], z[1]);
                        one.low = y[0];
                        one.high = y[1];
                        settle(one, near);
                    }
                }
            }
            o.low = Math.min(o.low, o.high);
        }

        private double[] span(ExactCheckFile.Node n) {
            ExactCheckRows rows = new ExactCheckRows(file.directions, n.rows, new double[] {n.tile[0], n.tile[1], n.tile[2], n.tile[3], -FAR, FAR, -FAR, FAR});
            return new double[] {rows.low(0), rows.high(0), rows.low(1), rows.high(1)};
        }

        private List<double[]> cut(TreeSet<Double> at, double low, double high) {
            List<double[]> out = new ArrayList<double[]>();
            double from = low;
            for (double v : at) {
                if (v <= from + THIN || v >= high - THIN) continue;
                out.add(new double[] {from, v});
                from = v;
            }
            out.add(new double[] {from, high});
            return out;
        }

        private boolean touches(double[] tile, Outcome o) {
            for (int i = 0; i < 2; i++) {
                double low = o.place[2 * i];
                double high = o.place[2 * i + 1];
                if (!Double.isNaN(o.stop[i])) {
                    boolean up = o.next[2 * i] + o.next[2 * i + 1] > 2.0 * o.stop[i];
                    if (up ? tile[2 * i] > low - 2.0 * SAME || tile[2 * i + 1] < low - SAME : tile[2 * i + 1] < low + 2.0 * SAME || tile[2 * i] > low + SAME) return false;
                } else if (tile[2 * i] > high + SAME || tile[2 * i + 1] < low - SAME) {
                    return false;
                }
            }
            return true;
        }

        private boolean narrowed(Outcome o) {
            double[] lines = reach.lines(left, o.low, o.high, o.vy, o.ground);
            if (lines.length == 0) return false;
            for (int round = 0; round < 4; round++) {
                int i = round % 2;
                for (int side = -1; side <= 1; side += 2) {
                    double need = side > 0 ? goal[2 * i] : -goal[2 * i + 1];
                    double fast = o.most(0.0, 0.0, i == 0 ? side : 0.0, i == 0 ? 0.0 : side, -FAR);
                    if (fast == ExactCheckRows.NOTHING) return false;
                    double far = 0.0;
                    for (int k = 0; k < lines.length; k += 2) far = Math.max(far, Math.max(0.0, lines[k] * fast) + lines[k + 1]);
                    double least = need - far - SAME;
                    if (!Double.isNaN(o.stop[i])) {
                        if (side * o.stop[i] < least) return false;
                        continue;
                    }
                    if (side > 0 ? o.next[2 * i] >= least : -o.next[2 * i + 1] >= least) continue;
                    if (side > 0) o.next[2 * i] = least;
                    else o.next[2 * i + 1] = -least;
                    if (o.next[2 * i] > o.next[2 * i + 1]) return false;
                    double low = -o.most(i == 0 ? -1.0 : 0.0, i == 0 ? 0.0 : -1.0, 0.0, 0.0, -FAR);
                    double high = o.most(i == 0 ? 1.0 : 0.0, i == 0 ? 0.0 : 1.0, 0.0, 0.0, -FAR);
                    if (low > high + SAME) return false;
                    o.place[2 * i] = Math.max(o.place[2 * i], Math.max(low, o.next[2 * i]));
                    o.place[2 * i + 1] = Math.min(o.place[2 * i + 1], Math.min(high, o.next[2 * i + 1]));
                    if (o.place[2 * i] > o.place[2 * i + 1] + SAME) return false;
                }
            }
            return true;
        }

        private void settle(Outcome o, List<ExactCheckFile.Node> near) {
            if (!narrowed(o)) {
                gone++;
                return;
            }
            boolean kept = false;
            String close = "";
            double least = Double.POSITIVE_INFINITY;
            for (ExactCheckFile.Node n : near) {
                if (n.low > o.low + THIN || n.high < o.high - THIN) continue;
                if (n.tile[0] > o.place[0] + THIN || n.tile[1] < o.place[1] - THIN || n.tile[2] > o.place[2] + THIN || n.tile[3] < o.place[3] - THIN) continue;
                double over = over(o, n, least);
                if (over <= LOOSE) {
                    if (n.alive && !node.alive && !last) {
                        kept = true;
                        continue;
                    }
                    held++;
                    return;
                }
                if (over < least) {
                    least = over;
                    close = " nearest set misses by " + over;
                }
            }
            if (isDead(o)) {
                gone++;
                return;
            }
            if (before != null && !meetsKept(o)) {
                out++;
                return;
            }
            if (kept) {
                fault("ALIVE", "a kept node follows, " + describe(o));
                return;
            }
            fault("NOT COVERED" + (near.isEmpty() ? " no set there" : least < 1.0 ? " 1e" + (int) Math.floor(Math.log10(least)) : " no tile"), describe(o) + close + (hint == null || shown.size() > 6 ? "" : why(o, near)));
        }

        private String why(Outcome o, List<ExactCheckFile.Node> near) {
            StringBuilder text = new StringBuilder();
            text.append("\n      own lines ").append(Arrays.toString(reach.lines(left, o.low, o.high, o.vy, o.ground))).append("\n      search    ").append(hint.of(left, o.low, o.high, o.vy, o.ground));
            for (ExactCheckFile.Node n : near) {
                text.append("\n      node gait ").append(n.gait).append(" y ").append(n.low).append("..").append(n.high).append(" tile ").append(Arrays.toString(n.tile)).append(" alive ").append(n.alive);
                if (n.tile[0] > o.place[0] + THIN || n.tile[1] < o.place[1] - THIN || n.tile[2] > o.place[2] + THIN || n.tile[3] < o.place[3] - THIN) continue;
                double[] d = file.directions;
                for (int j = 0; j < n.rows.length; j++) {
                    if (n.rows[j] >= ExactCheckRows.NONE) continue;
                    double most = o.most(d[4 * j], d[4 * j + 1], d[4 * j + 2], d[4 * j + 3], -FAR);
                    if (most > n.rows[j] + LOOSE) text.append(String.format(java.util.Locale.ROOT, "\n        row %.4f %.4f %.4f %.4f is %.9f here %.9f", d[4 * j], d[4 * j + 1], d[4 * j + 2], d[4 * j + 3], n.rows[j], most));
                }
            }
            return text.toString();
        }

        private double over(Outcome o, ExactCheckFile.Node n, double least) {
            double worst = 0.0;
            double[] d = file.directions;
            for (int j = 0; j < n.rows.length; j++) {
                if (n.rows[j] >= ExactCheckRows.NONE) continue;
                double most = o.most(d[4 * j], d[4 * j + 1], d[4 * j + 2], d[4 * j + 3], n.rows[j] + LOOSE);
                if (most == ExactCheckRows.NOTHING) return 0.0;
                worst = Math.max(worst, most - n.rows[j]);
                if (worst >= least) break;
            }
            return worst;
        }

        private boolean isApart(Outcome o) {
            return o.place[0] > o.place[1] + SAME || o.place[2] > o.place[3] + SAME || o.most(1.0, 0.0, 0.0, 0.0, -FAR) < o.place[0] - SAME || o.most(-1.0, 0.0, 0.0, 0.0, -FAR) < -o.place[1] - SAME
                    || o.most(0.0, 1.0, 0.0, 0.0, -FAR) < o.place[2] - SAME || o.most(0.0, -1.0, 0.0, 0.0, -FAR) < -o.place[3] - SAME;
        }

        private boolean isDead(Outcome o) {
            double[] lines = reach.lines(left, o.low, o.high, o.vy, o.ground);
            if (lines.length == 0) return true;
            for (int a = 0; a < 16; a++) {
                double nx = a % 4 == 0 && a % 8 != 0 ? 0.0 : Math.cos(Math.PI * a / 8.0);
                double nz = a % 8 == 0 ? 0.0 : Math.sin(Math.PI * a / 8.0);
                double need = Math.min(nx * goal[0], nx * goal[1]) + Math.min(nz * goal[2], nz * goal[3]) - SAME;
                boolean all = true;
                for (int i = 0; i < lines.length && all; i += 2) {
                    for (int way = 0; way < 4 && all; way++) {
                        double bx = (way & 1) == 0 ? 0.0 : lines[i] * nx;
                        double bz = (way & 2) == 0 ? 0.0 : lines[i] * nz;
                        all = o.most(nx, nz, bx, bz, need - lines[i + 1]) <= need - lines[i + 1];
                    }
                }
                if (all) return true;
            }
            return false;
        }

        private boolean meetsKept(Outcome o) {
            for (ExactCheckFile.Node n : before) {
                if (!n.alive || n.ground != o.ground || Math.abs(n.vy - o.vy) > SAME || n.low > o.high + SAME || n.high < o.low - SAME) continue;
                if (!touches(n.tile, o)) continue;
                boolean apart = false;
                ExactCheckRows rows = new ExactCheckRows(file.directions, n.rows, new double[] {n.tile[0], n.tile[1], n.tile[2], n.tile[3], -FAR, FAR, -FAR, FAR});
                for (int a = 0; a < 8 && !apart; a++) {
                    double nx = a % 4 == 2 ? 0.0 : Math.cos(Math.PI * a / 4.0);
                    double nz = a % 4 == 0 ? 0.0 : Math.sin(Math.PI * a / 4.0);
                    for (int k = 0; k <= LEADS.length && !apart; k++) {
                        double place = k == LEADS.length ? 0.0 : 1.0;
                        double lead = k == LEADS.length ? 1.0 : LEADS[k];
                        double theirs = rows.most(-place * nx, -place * nz, -lead * nx, -lead * nz, -FAR);
                        apart = theirs == ExactCheckRows.NOTHING || o.most(place * nx, place * nz, lead * nx, lead * nz, -theirs - SAME) < -theirs - SAME;
                    }
                }
                if (!apart) return true;
            }
            return false;
        }

        private String describe(Outcome o) {
            return "pass " + pass + " tick " + tick + " " + o.how + "from y " + node.low + ".." + node.high + " vy " + node.vy + (node.ground ? " g" : " a") + " gait " + node.gait + " cell " + Arrays.toString(o.from)
                    + " to y " + o.low + ".." + o.high + " vy " + o.vy + (o.ground ? " g" : " a") + " gait " + o.gait + " place " + Arrays.toString(o.place) + " target " + Arrays.toString(o.next);
        }
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
