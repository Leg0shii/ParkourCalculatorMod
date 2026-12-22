package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

public final class PlanFlipProbe {

    private static final int ROUNDS = Integer.getInteger("pkc.flip.rounds", 2000);
    private static final int ITERS = Integer.getInteger("pkc.flip.iters", 60);
    private static final double[] STIFFS = {1.0e4, 1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10};

    private static final class Node {
        int[][] arcs;
        double[] price;
        double low;
        int depth;
    }

    public static final class Found {
        public int[] set;
        public int[] keys;
        public float[] yaws;
        public double cost;
        public double most;
    }

    public static List<Found> run(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws, double[] rect, double limit, double slack, double bar, double seconds, Calm calm) {
        long began = System.nanoTime();
        int n = keys.length;
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] trace = new FastPlayer[n + 1];
        trace[0] = p.copy();
        for (int i = 0; i < n; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            trace[i + 1] = p.copy();
        }
        PlanCalmModel model = new PlanCalmModel(world, worlds, trace, keys, yaws, rect);
        List<Found> found = new ArrayList<Found>();
        if (!model.gap.isEmpty()) {
            System.out.println("FLIP gap " + model.gap);
            return found;
        }
        double[][] place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        model.freeze(place);
        PlanFacings chain = new PlanFacings(model, origin.yaw);
        PlanKeysNewton newton = new PlanKeysNewton(model, origin.yaw);
        int[] own = new int[n];
        double[] ownYaw = new double[n];
        for (int t = 0; t < n; t++) {
            own[t] = PlanCalmModel.setOf(keys[t]);
            ownYaw[t] = yaws[t];
        }
        PlanCalmModel.Path path = model.new Path();
        model.run(ownYaw, own, path);
        StringBuilder jumps = new StringBuilder();
        for (int t = 0; t < n; t++) {
            jumps.append(model.jumps[t] ? "J" : model.ground[t] ? "g" : ".");
        }
        System.out.printf(Locale.ROOT, "FLIP start %.1f rows %d, own route miss %.6f linear %.6f, %s%n", origin.yaw, chain.rows, path.missed, over(chain.miss(ownYaw, own)), jumps);
        List<PlanCalm.Result> hints = new ArrayList<PlanCalm.Result>();
        if (Double.parseDouble(System.getProperty("pkc.flip.seeds", "0")) > 0.0) {
            seeds(model, chain, newton, path, origin.yaw, keys, ownYaw, own, limit, found, hints, Double.parseDouble(System.getProperty("pkc.flip.seeds")));
            show(found);
            hints.sort((a, b) -> Double.compare(a.cost, b.cost));
            PlanCalm.Config c = new PlanCalm.Config();
            c.hints = new ArrayList<PlanCalm.Result>();
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (PlanCalm.Result hint : hints) {
                if (c.hints.size() < Integer.getInteger("pkc.flip.hints", 8) && seen.add(Arrays.toString(hint.keys))) {
                    c.hints.add(hint);
                    System.out.printf(Locale.ROOT, "HINT %.0f rate %.0f most %.1f%n", hint.cost, PlanCalm.rate(origin.yaw, hint.yaws), most(origin.yaw, hint.yaws));
                }
            }
            c.threads = 2;
            c.shorts = java.util.Collections.synchronizedList(new ArrayList<PlanCalm.Result>());
            c.nanos = (long) (Double.parseDouble(System.getProperty("pkc.flip.calm", "5")) * 1e9);
            PlanCalm.Result r = calm.apply(keys, yaws, c);
            System.out.printf(Locale.ROOT, "CALM %b rate %.0f most %.1f sum %.0f in %.1fs %s%n", r.found, PlanCalm.rate(origin.yaw, r.yaws), most(origin.yaw, r.yaws), sum(origin.yaw, r.yaws), r.seconds, r.note);
            last = r;
            for (String at : System.getProperty("pkc.flip.limits", "60").split(",")) {
                proof(model, newton, path, origin.yaw, Double.parseDouble(at), c.shorts);
            }
            if (bar <= 0.0) {
                return found;
            }
        }
        PriorityQueue<Node> queue = new PriorityQueue<Node>((a, b) -> Double.compare(a.low, b.low));
        Node root = new Node();
        root.arcs = new int[n][];
        for (int t = 0; t < n; t++) {
            root.arcs[t] = new int[]{0, chain.STEPS};
        }
        root.price = new double[chain.rows];
        for (int k = 0; k < chain.rows; k++) {
            root.price[k] = Math.max(0.0, chain.base[k]);
        }
        queue.add(root);
        int nodes = 0;
        int dead = 0;
        int solves = 0;
        int refines = 0;
        int leaves = 0;
        double lowest = Double.MAX_VALUE;
        double nearest = 999.0;
        while (!queue.isEmpty() && System.nanoTime() - began < seconds * 1e9) {
            Node node = queue.poll();
            nodes++;
            for (int t = 0; t < n; t++) {
                chain.arc[t][0] = node.arcs[t][0];
                chain.arc[t][1] = node.arcs[t][1];
            }
            List<double[]> misses = new ArrayList<double[]>();
            List<double[]> faces = new ArrayList<double[]>();
            List<Double> shares = new ArrayList<Double>();
            double[] price = node.price.clone();
            scale(price);
            double low = -1.0;
            boolean pruned = false;
            for (int iter = 0; iter < ITERS; iter++) {
                double[] yaw = new double[n];
                int[] set = new int[n];
                double value = chain.bound(price, limit + slack, yaw, set);
                solves++;
                if (value > low) {
                    low = value;
                    node.price = price.clone();
                }
                if (low > bar) {
                    pruned = true;
                    break;
                }
                if (Boolean.getBoolean("pkc.flip.primal") && iter % 4 == 0 && found.size() < 400) {
                    double[] y = yaw.clone();
                    refines++;
                    double miss = polish(model, newton, y, set, path);
                    double most = most(origin.yaw, y);
                    if (miss < 1.0e-4) {
                        nearest = Math.min(nearest, most);
                    }
                    if (miss < 1.0e-4 && most <= limit + 0.5) {
                        Found f = new Found();
                        f.set = set.clone();
                        f.keys = new int[n];
                        f.yaws = new float[n];
                        for (int t = 0; t < n; t++) {
                            f.keys[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
                            f.yaws[t] = (float) y[t];
                        }
                        f.most = most;
                        f.cost = PlanCalm.rate(origin.yaw, f.yaws);
                        found.add(f);
                    }
                }
                double[] miss = chain.miss(yaw, set);
                misses.add(miss);
                faces.add(yaw);
                shares.add(misses.size() == 1 ? 1.0 : 0.0);
                for (int j = misses.size() - 2; j >= 0 && misses.size() > 40; j--) {
                    if (shares.get(j) == 0.0) {
                        misses.remove(j);
                        faces.remove(j);
                        shares.remove(j);
                    }
                }
                double[] sum = mix(misses, shares, chain.rows);
                double far = over(sum);
                if (far < 0.003) {
                    break;
                }
                for (int k = 0; k < price.length; k++) {
                    price[k] = Math.max(0.0, sum[k]) / far;
                }
            }
            if (Boolean.getBoolean("pkc.flip.trace")) {
                StringBuilder arcs = new StringBuilder();
                for (int t = 0; t < n; t++) {
                    arcs.append(node.arcs[t][1] == chain.STEPS ? "" : " " + t + ":" + (int) chain.yaw(node.arcs[t][0]) + "+" + (int) (node.arcs[t][1] * chain.STEP));
                }
                System.out.printf(Locale.ROOT, "node %d low %.4f far %.4f%s%n", nodes, low, over(mix(misses, shares, chain.rows)), arcs);
            }
            if (pruned) {
                dead++;
                continue;
            }
            int at = -1;
            double wide = 0.0;
            double mean = 0.0;
            for (int t = 0; t < n; t++) {
                double x = 0.0;
                double z = 0.0;
                for (int j = 0; j < faces.size(); j++) {
                    x += shares.get(j) * Math.cos(Math.toRadians(faces.get(j)[t]));
                    z += shares.get(j) * Math.sin(Math.toRadians(faces.get(j)[t]));
                }
                double spread = 1.0 - Math.hypot(x, z);
                if (spread > 1.0e-3) {
                    spread *= model.jumps[t] ? 4.0 : model.ground[t] ? 2.0 : 1.0;
                }
                if (spread > wide && node.arcs[t][1] > 1) {
                    wide = spread;
                    at = t;
                    mean = Math.toDegrees(Math.atan2(z, x));
                }
            }
            if (at < 0 || wide < 0.004) {
                leaves++;
                lowest = Math.min(lowest, low);
                continue;
            }
            int first = node.arcs[at][0];
            int size = node.arcs[at][1];
            int cut = ((int) Math.round(mean / chain.STEP) - first + 2 * chain.STEPS) % chain.STEPS;
            int[][] parts;
            if (size == chain.STEPS) {
                int mid = first + cut;
                parts = new int[][]{{mid % chain.STEPS, 36}, {(mid + 36) % chain.STEPS, 36}};
            } else {
                cut = Math.max(1, Math.min(size - 1, cut >= size ? size / 2 : cut));
                parts = new int[][]{{first, cut}, {(first + cut) % chain.STEPS, size - cut}};
            }
            for (int[] part : parts) {
                Node child = new Node();
                child.arcs = node.arcs.clone();
                child.arcs[at] = part;
                child.price = node.price;
                child.low = low;
                child.depth = node.depth + 1;
                queue.add(child);
            }
        }
        double left = queue.isEmpty() ? lowest : Math.min(lowest, queue.peek().low);
        System.out.printf(Locale.ROOT, "FLIP limit %.0f+%.0f: %s, nodes %d dead %d leaves %d open %d, least bound left %.4f, solves %d refines %d, found %d, nearest most %.1f in %.1fs%n", limit, slack,
                queue.isEmpty() && leaves == 0 ? "NOT POSSIBLE" : found.isEmpty() ? "undecided" : "POSSIBLE", nodes, dead, leaves, queue.size(), left, solves, refines, found.size(), nearest, (System.nanoTime() - began) / 1e9);
        show(found);
        return found;
    }

    private static void proof(PlanCalmModel model, PlanKeysNewton newton, PlanCalmModel.Path path, double start, double limit, List<PlanCalm.Result> shorts) {
        int n = model.n;
        List<double[][]> close = new ArrayList<double[][]>();
        for (PlanCalm.Result one : shorts) {
            double[][] entry = {new double[n], new double[n + 2]};
            entry[1][0] = one.cost;
            entry[1][1] = PlanCalm.largest((float) start, one.yaws);
            for (int t = 0; t < n; t++) {
                entry[0][t] = one.yaws[t];
                entry[1][t + 2] = PlanCalmModel.setOf(one.keys[t]);
            }
            close.add(entry);
        }
        close.removeIf(one -> one[1][1] > limit + 15.0 || one[1][0] > 0.03);
        close.sort((a, b) -> Double.compare(a[1][0] + 0.001 * Math.max(0.0, a[1][1] - limit), b[1][0] + 0.001 * Math.max(0.0, b[1][1] - limit)));
        java.util.Set<String> seen = new java.util.HashSet<String>();
        long began = System.nanoTime();
        double lowest = 9.0;
        double least = 180.0;
        int shut = 0;
        for (double[][] one : close) {
            double[] yaw = one[0];
            int[] set = new int[n];
            for (int t = 0; t < n; t++) {
                set[t] = (int) one[1][t + 2];
            }
            model.run(yaw, set, path);
            StringBuilder cuts = new StringBuilder();
            for (int i = 0; i < 2; i++) {
                for (int t = 1; t < n; t++) {
                    cuts.append(path.keeps[i][t] ? "" : " " + (i == 0 ? "x" : "z") + t);
                }
            }
            if (!seen.add(cuts.toString())) {
                continue;
            }
            if (seen.size() > Integer.getInteger("pkc.flip.patterns", 25)) {
                break;
            }
            PlanFacings fine = new PlanFacings(model, start, 360, path.keeps);
            double[] missed = fine.miss(yaw, set);
            double[] price = new double[fine.rows];
            for (int k = 0; k < fine.rows; k++) {
                price[k] = Math.max(0.0, missed[k]);
            }
            scale(price);
            List<double[]> misses = new ArrayList<double[]>();
            List<Double> shares = new ArrayList<Double>();
            misses.add(missed);
            shares.add(1.0);
            double far = 9.0;
            double mine = -9.0;
            double[] proven = price;
            for (int iter = 0; iter < 400 && mine < 1.0e-4; iter++) {
                double[] y = new double[n];
                int[] s = new int[n];
                double value = fine.bound(price, limit + 1.0, y, s);
                if (value > mine) {
                    mine = value;
                    proven = price.clone();
                }
                double[] slope = fine.miss(y, s);
                double size = 0.0;
                for (int k = 0; k < price.length; k++) {
                    size += slope[k] > 0.0 || price[k] > 0.0 ? slope[k] * slope[k] : 0.0;
                }
                double step = (0.7 * one[1][0] - value) / Math.max(1.0e-12, size);
                price = price.clone();
                for (int k = 0; k < price.length; k++) {
                    price[k] = Math.max(0.0, price[k] + step * slope[k]);
                }
                scale(price);
            }
            double top = 0.0;
            if (mine > 1.0e-4) {
                shut++;
                top = limit;
                while (top < 178.0 && fine.bound(proven, top + 2.0, new double[n], new int[n]) > 1.0e-4) {
                    top += 1.0;
                }
            }
            least = Math.min(least, top);
            lowest = Math.min(lowest, mine);
            System.out.printf(Locale.ROOT, "PATTERN%s: near %.5f most %.1f, bound %.5f hull %.5f, shut up to %.0f%n", cuts, one[1][0], one[1][1], mine, far, top);
        }
        System.out.printf(Locale.ROOT, "PROOF limit %.0f: %d of %d patterns shut, lowest bound %.5f, all shut up to %.0f, in %.1fs%n", limit, shut, seen.size(), lowest, least, (System.nanoTime() - began) / 1e9);
    }

    private static void show(List<Found> found) {
        found.sort((a, b) -> Double.compare(a.cost, b.cost));
        for (int i = 0; i < Math.min(3, found.size()); i++) {
            Found f = found.get(i);
            System.out.printf(Locale.ROOT, "FLIP draft rate %.0f most %.1f %s %s%n", f.cost, f.most, Arrays.toString(f.set), Arrays.toString(f.yaws));
        }
    }

    private static void seeds(PlanCalmModel model, PlanFacings chain, PlanKeysNewton newton, PlanCalmModel.Path path, double start, int[] keys, double[] ownYaw, int[] ownSet, double limit, List<Found> found, List<PlanCalm.Result> hints, double seconds) {
        long began = System.nanoTime();
        int n = model.n;
        java.util.Random random = new java.util.Random(7L);
        int tries = 0;
        int landed = 0;
        double calmest = Double.MAX_VALUE;
        double closest = 9.0;
        double least = 1.0e4;
        double[][] own = chain.thrusts(ownYaw, ownSet);
        while (System.nanoTime() - began < seconds * 1e9) {
            double turning = 0.3 + random.nextDouble();
            double worth = Math.pow(10.0, 2.5 + 1.5 * random.nextDouble());
            double grow = Math.pow(10.0, 0.04 + 0.08 * random.nextDouble());
            double noise = random.nextInt(4) == 0 ? 0.0 : 0.6 * random.nextDouble();
            double[][] slack = new double[2][n];
            double[][] to = new double[2][n];
            double keep = random.nextInt(3) == 0 ? 0.0 : random.nextDouble();
            for (int t = 0; t < n; t++) {
                double size = Math.hypot(own[0][t], own[1][t]);
                to[0][t] = keep * own[0][t] + noise * size * random.nextGaussian();
                to[1][t] = keep * own[1][t] + noise * size * random.nextGaussian();
            }
            to = chain.project(to, 100);
            for (int iter = 0; iter < 40 && System.nanoTime() - began < seconds * 1e9; iter++) {
                double[] yaw = new double[n];
                int[] set = new int[n];
                double[][] want = new double[2][n];
                for (int t = 0; t < n; t++) {
                    want[0][t] = to[0][t] - slack[0][t];
                    want[1][t] = to[1][t] - slack[1][t];
                }
                chain.near(want, worth, limit, turning, turning, yaw, set);
                double[][] push = chain.thrusts(yaw, set);
                for (int t = 0; t < n; t++) {
                    push[0][t] += slack[0][t];
                    push[1][t] += slack[1][t];
                }
                to = chain.project(push, 60);
                for (int t = 0; t < n; t++) {
                    slack[0][t] = push[0][t] - to[0][t];
                    slack[1][t] = push[1][t] - to[1][t];
                }
                worth *= grow;
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        slack[i][t] /= grow;
                    }
                }
                double far = over(chain.miss(yaw, set));
                if (Boolean.getBoolean("pkc.flip.trace")) {
                    System.out.printf(Locale.ROOT, "iter %d far %.3f most %.1f worth %.0f%n", iter, far, most(start, yaw), worth);
                }
                if (far > 1.0) {
                    continue;
                }
                tries++;
                double off = polish(model, newton, yaw, set, path);
                double most = most(start, yaw);
                if (off < 0.05 && most < limit + 5.0) {
                    PlanCalm.Result hint = new PlanCalm.Result();
                    hint.keys = new int[n];
                    hint.yaws = new float[n];
                    for (int t = 0; t < n; t++) {
                        hint.keys[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
                        hint.yaws[t] = (float) yaw[t];
                    }
                    hint.cost = PlanCalm.rate((float) start, hint.yaws) + 1.0e4 * off;
                    hints.add(hint);
                }
                if (off < 1.0e-4) {
                    landed++;
                    Found f = new Found();
                    f.set = set;
                    f.keys = new int[n];
                    f.yaws = new float[n];
                    for (int t = 0; t < n; t++) {
                        f.keys[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
                        f.yaws[t] = (float) yaw[t];
                    }
                    f.most = most;
                    f.cost = PlanCalm.rate((float) start, f.yaws);
                    if (f.cost < calmest) {
                        calmest = f.cost;
                        System.out.printf(Locale.ROOT, "SEED at %.2fs try %d far %.2f: rate %.0f most %.1f%n", (System.nanoTime() - began) / 1e9, tries, far, f.cost, most);
                    }
                    found.add(f);
                } else {
                    closest = Math.min(closest, off);
                    least = Math.min(least, most + 1000.0 * off);
                }
            }
        }
        System.out.printf(Locale.ROOT, "SEEDS %d tries %d land, closest miss %.4f, least %.1f%n", tries, landed, closest, least);
    }

    private static double polish(PlanCalmModel model, PlanKeysNewton newton, double[] yaw, int[] set, PlanCalmModel.Path path) {
        newton.refine(yaw, set, STIFFS, 20, PlanCalm.NONE, 1.0, null);
        model.run(yaw, set, path);
        return path.missed;
    }

    private static double most(float from, float[] yaw) {
        double out = 0.0;
        for (float y : yaw) {
            out = Math.max(out, Math.abs(PlanCalm.wrap(y - from)));
            from = y;
        }
        return out;
    }

    private static double sum(float from, float[] yaw) {
        double out = 0.0;
        for (float y : yaw) {
            out += Math.abs(PlanCalm.wrap(y - from));
            from = y;
        }
        return out;
    }

    public interface Calm {
        PlanCalm.Result apply(int[] keys, float[] yaws, PlanCalm.Config config);
    }

    public static PlanCalm.Result last;

    private static double most(double from, double[] yaw) {
        double out = 0.0;
        for (double y : yaw) {
            out = Math.max(out, Math.abs(PlanCalm.wrap(y - from)));
            from = y;
        }
        return out;
    }

    private static void scale(double[] price) {
        double sum = 0.0;
        for (double v : price) {
            sum += v * v;
        }
        sum = Math.sqrt(sum);
        for (int k = 0; k < price.length; k++) {
            price[k] = sum == 0.0 ? 1.0 / Math.sqrt(price.length) : price[k] / sum;
        }
    }

    private static double over(double[] miss) {
        double sum = 0.0;
        for (double v : miss) {
            sum += v > 0.0 ? v * v : 0.0;
        }
        return Math.sqrt(sum);
    }

    private static double[] mix(List<double[]> misses, List<Double> shares, int rows) {
        double[] sum = new double[rows];
        for (int j = 0; j < misses.size(); j++) {
            for (int k = 0; k < rows; k++) {
                sum[k] += shares.get(j) * misses.get(j)[k];
            }
        }
        double[] dots = new double[misses.size()];
        for (int round = 0; round < ROUNDS; round++) {
            for (int j = 0; j < misses.size(); j++) {
                double[] m = misses.get(j);
                double dot = 0.0;
                for (int k = 0; k < rows; k++) {
                    dot += sum[k] > 0.0 ? sum[k] * m[k] : 0.0;
                }
                dots[j] = dot;
            }
            int toward = -1;
            int away = -1;
            double least = Double.MAX_VALUE;
            double most = -Double.MAX_VALUE;
            for (int j = 0; j < misses.size(); j++) {
                double dot = dots[j];
                if (dot < least) {
                    least = dot;
                    toward = j;
                }
                if (shares.get(j) > 0.0 && dot > most) {
                    most = dot;
                    away = j;
                }
            }
            if (toward == away || most - least < 1.0e-9) {
                break;
            }
            double[] a = misses.get(toward);
            double[] b = misses.get(away);
            double lo = 0.0;
            double hi = shares.get(away);
            for (int half = 0; half < 16; half++) {
                double mid = half == 0 ? hi : 0.5 * (lo + hi);
                double slope = 0.0;
                for (int k = 0; k < rows; k++) {
                    double d = a[k] - b[k];
                    double v = sum[k] + mid * d;
                    slope += v > 0.0 ? v * d : 0.0;
                }
                if (half == 0 && slope <= 0.0) {
                    lo = hi;
                    break;
                }
                if (slope > 0.0) {
                    hi = mid;
                } else {
                    lo = mid;
                }
            }
            double go = lo;
            boolean all = go >= shares.get(away);
            shares.set(toward, shares.get(toward) + go);
            shares.set(away, all ? 0.0 : shares.get(away) - go);
            for (int k = 0; k < rows; k++) {
                sum[k] += go * (a[k] - b[k]);
            }
        }
        return sum;
    }
}
