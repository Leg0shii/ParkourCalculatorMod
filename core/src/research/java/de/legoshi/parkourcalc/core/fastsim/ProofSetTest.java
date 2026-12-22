package de.legoshi.parkourcalc.core.fastsim;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class ProofSetTest {

    private static final double[] KEEPS = {0.91F, 0.91F, 0.91F, 0.6F * 0.91F, 0.98F * 0.91F, 0.8F * 0.91F};

    @Test
    public void everyCarriedPointStaysInside() {
        int sequences = Integer.getInteger("pkc.proofset.sequences", 10000);
        Random random = new Random(Long.getLong("pkc.proofset.seed", 1L));
        long checks = 0;
        long lengths = 0;
        for (int n = 0; n < sequences; n++) {
            double far = n % 3 == 0 ? 0 : n % 3 == 1 ? 100 : 3000;
            double centerX = far * (random.nextDouble() * 2 - 1);
            double centerZ = far * (random.nextDouble() * 2 - 1);
            double spread = Math.pow(10, -random.nextInt(8));
            double fast = Math.pow(10, -random.nextInt(4)) * 0.4;
            boolean single = random.nextInt(4) == 0;
            List<double[]> cloud = new ArrayList<>();
            ProofSet set = null;
            for (int i = 0; i < 60; i++) {
                double[] s = {centerX, centerZ, 0, 0};
                if (!single) s = new double[]{centerX + spread * random.nextGaussian(), centerZ + spread * random.nextGaussian(),
                    fast * random.nextGaussian(), fast * random.nextGaussian()};
                cloud.add(s);
                ProofSet one = ProofSet.point(s[0], s[1], s[2], s[3]);
                if (set == null) set = one;
                else set.join(one);
            }
            ProofSet kept = null;
            List<double[]> keptCloud = null;
            int length = 10 + random.nextInt(90);
            for (int step = 0; step < length; step++) {
                int operation = random.nextInt(12);
                ProofSet before = set;
                double[] image = before.copy().support(1, 0, 0) == 0 ? null : new double[]{before.support(0.3, 0.7, 1.2)};
                List<double[]> next = new ArrayList<>();
                if (operation == 0) {
                    double limit = random.nextBoolean() ? 0.005 : 0.05;
                    set = set.stopSlow(limit);
                    for (double[] s : cloud) {
                        next.add(new double[]{s[0], s[1], Math.abs(s[2]) < limit ? 0 : s[2], Math.abs(s[3]) < limit ? 0 : s[3]});
                    }
                } else if (operation <= 3) {
                    double radius = random.nextBoolean() ? 0.026 : 0.13;
                    set = set.push(radius);
                    int copies = cloud.size() < 40 ? 4 : 1;
                    for (double[] s : cloud) {
                        for (int c = 0; c < copies; c++) {
                            double turn = random.nextDouble() * 2 * Math.PI;
                            double length2 = radius * (random.nextInt(3) == 0 ? Math.sqrt(random.nextDouble()) : 1);
                            next.add(new double[]{s[0], s[1], s[2] + length2 * Math.cos(turn), s[3] + length2 * Math.sin(turn)});
                        }
                    }
                } else if (operation == 4) {
                    double limit = 0.15;
                    set = set.clampSpeed(limit);
                    for (double[] s : cloud) {
                        next.add(new double[]{s[0], s[1], Math.max(-limit, Math.min(limit, s[2])), Math.max(-limit, Math.min(limit, s[3]))});
                    }
                } else if (operation <= 7) {
                    int axis = random.nextInt(2);
                    int kind = operation - 5;
                    double[] values = new double[cloud.size()];
                    for (int i = 0; i < values.length; i++) values[i] = quantity(cloud.get(i), kind, axis);
                    double[] sorted = values.clone();
                    Arrays.sort(sorted);
                    double low = random.nextBoolean() ? Double.NEGATIVE_INFINITY : sorted[random.nextInt(sorted.length) / 2];
                    double high = random.nextBoolean() ? Double.POSITIVE_INFINITY : sorted[sorted.length - 1 - random.nextInt(sorted.length) / 2];
                    if (random.nextInt(20) == 0) high = low = sorted[random.nextInt(sorted.length)];
                    if (low > high) continue;
                    set = kind == 0 ? set.cutPlace(axis, low, high) : kind == 1 ? set.cutNext(axis, low, high) : set.cutSpeed(axis, low, high);
                    for (int i = 0; i < values.length; i++) if (values[i] >= low && values[i] <= high) next.add(cloud.get(i));
                } else if (operation == 8 && kept != null && random.nextBoolean()) {
                    set = set.copy();
                    set.join(kept);
                    next.addAll(cloud);
                    next.addAll(keptCloud);
                } else {
                    double keepX = KEEPS[random.nextInt(KEEPS.length)];
                    double keepZ = random.nextInt(6) == 0 ? random.nextInt(3) == 0 ? 0 : KEEPS[random.nextInt(KEEPS.length)] : keepX;
                    double stopX = random.nextInt(12) == 0 ? cloud.get(0)[0] : Double.NaN;
                    double stopZ = random.nextInt(12) == 0 ? cloud.get(0)[1] : Double.NaN;
                    set = set.advance(stopX, stopZ, keepX, keepZ);
                    for (double[] s : cloud) {
                        next.add(new double[]{Double.isNaN(stopX) ? s[0] + s[2] : stopX, Double.isNaN(stopZ) ? s[1] + s[3] : stopZ,
                            Double.isNaN(stopX) ? s[2] * keepX : 0, Double.isNaN(stopZ) ? s[3] * keepZ : 0});
                    }
                }
                if (next.size() > 150) next = new ArrayList<>(next.subList(0, 150));
                assertNotNull("sequence " + n + " step " + step + " operation " + operation, set);
                assertFalse(set.empty());
                if (image != null) assertTrue(before.support(0.3, 0.7, 1.2) == image[0]);
                cloud = next;
                double turn = random.nextDouble() * 2 * Math.PI;
                double dx = Math.cos(turn);
                double dz = Math.sin(turn);
                double lead = random.nextDouble() * 30 - 12;
                double most = set.support(dx, dz, lead);
                for (double[] s : cloud) {
                    assertTrue("sequence " + n + " step " + step + " operation " + operation, set.contains(s[0], s[1], s[2], s[3], 1e-9));
                    assertTrue(dx * s[0] + dz * s[1] + lead * (dx * s[2] + dz * s[3]) <= most + 1e-9 * (1 + Math.abs(lead)));
                    checks++;
                }
                if (random.nextInt(8) == 0) {
                    kept = set.copy();
                    keptCloud = new ArrayList<>(cloud);
                }
                lengths++;
            }
        }
        System.out.println("sequences " + sequences + " steps " + lengths + " contained points " + checks);
    }

    private static double quantity(double[] s, int kind, int axis) {
        return kind == 0 ? s[axis] : kind == 1 ? s[axis] + s[axis + 2] : s[axis + 2];
    }

    @Test
    public void emptyCutsAreFound() {
        ProofSet set = ProofSet.point(3, 4, 0.1, 0.2);
        assertNull(set.cutPlace(ProofSet.X, 3.00001, 5));
        assertNull(set.cutNext(ProofSet.Z, 1, 4.1999));
        assertNull(set.cutSpeed(ProofSet.X, -1, 0.0999));
        assertNotNull(set.cutPlace(ProofSet.X, 3, 3));
        assertNotNull(set.cutNext(ProofSet.X, 3.1 - 1e-7, 3.1 + 1e-7));
        ProofSet wide = set.push(0.1).advance(Double.NaN, Double.NaN, 0.91F, 0.91F).push(0.026);
        ProofSet right = wide.cutPlace(ProofSet.X, 3.15, 9);
        assertNotNull(right);
        assertNull(right.cutSpeed(ProofSet.X, -1, 0.1));
        assertTrue(right.advance(7, Double.NaN, 0.91F, 0.91F).contains(7, 4.382, 0, 0.16562, 1e-6));
        assertFalse(right.advance(7, Double.NaN, 0.91F, 0.91F).contains(7.00001, 4.382, 0, 0.16562, 1e-6));
    }

    private static final class Exact {
        final List<double[]> disks = new ArrayList<>();
        final List<double[]> walls = new ArrayList<>();
        final double[] start;
        double place = 1;
        double speed = 0;
        double current = 1;

        Exact(double... start) {
            this.start = start;
        }

        void push(double radius) {
            disks.add(new double[]{radius, 0, 1});
        }

        void advance(double keep) {
            for (double[] d : disks) {
                d[1] += d[2];
                d[2] *= keep;
            }
            speed += current;
            current *= keep;
        }

        void wall(int axis, double sign, double lead, double limit) {
            double[] w = new double[5 + disks.size()];
            w[0] = axis;
            w[1] = sign;
            w[2] = limit;
            w[3] = 1;
            w[4] = speed + lead * current;
            for (int i = 0; i < disks.size(); i++) w[5 + i] = disks.get(i)[1] + lead * disks.get(i)[2];
            walls.add(w);
        }

        double value(double dx, double dz, double lead, boolean onlySpeed, double[] weights) {
            double sum = 0;
            double placeX = onlySpeed ? 0 : dx;
            double placeZ = onlySpeed ? 0 : dz;
            double own = onlySpeed ? current : speed + lead * current;
            double speedX = dx * own;
            double speedZ = dz * own;
            for (int w = 0; w < weights.length; w++) {
                double[] wall = walls.get(w);
                double share = weights[w] * wall[1];
                sum += weights[w] * wall[2];
                if (wall[0] == 0) {
                    placeX -= share;
                    speedX -= share * wall[4];
                } else {
                    placeZ -= share;
                    speedZ -= share * wall[4];
                }
            }
            sum += placeX * start[0] + placeZ * start[1] + speedX * start[2] + speedZ * start[3];
            for (int i = 0; i < disks.size(); i++) {
                double[] d = disks.get(i);
                double factor = onlySpeed ? d[2] : d[1] + lead * d[2];
                double x = dx * factor;
                double z = dz * factor;
                for (int w = 0; w < weights.length; w++) {
                    double[] wall = walls.get(w);
                    if (5 + i >= wall.length) continue;
                    double share = weights[w] * wall[1] * wall[5 + i];
                    if (wall[0] == 0) x -= share;
                    else z -= share;
                }
                sum += d[0] * Math.sqrt(x * x + z * z);
            }
            return sum;
        }

        double support(double dx, double dz, double lead, boolean onlySpeed) {
            int m = walls.size();
            double[] weights = new double[m];
            double best = value(dx, dz, lead, onlySpeed, weights);
            if (m == 0) return best;
            Arrays.fill(weights, 0.3);
            for (double soft = 0.1; soft > 1e-7; soft /= 4) {
                for (int iteration = 0; iteration < 30; iteration++) {
                    double[] gradient = new double[m];
                    double[][] curve = new double[m][m];
                    double here = smooth(dx, dz, lead, onlySpeed, weights, soft, gradient, curve);
                    double[] step = solve(curve, gradient);
                    double size = 1;
                    double slope = 0;
                    for (int w = 0; w < m; w++) {
                        slope += step[w] * gradient[w];
                        if (step[w] > 0) size = Math.min(size, 0.95 * weights[w] / step[w]);
                    }
                    if (slope < 1e-13) break;
                    boolean moved = false;
                    while (size > 1e-10) {
                        double[] trial = weights.clone();
                        for (int w = 0; w < m; w++) trial[w] -= size * step[w];
                        if (smooth(dx, dz, lead, onlySpeed, trial, soft, null, null) < here - 0.1 * size * slope) {
                            weights = trial;
                            moved = true;
                            break;
                        }
                        size /= 2;
                    }
                    if (!moved) break;
                }
                best = Math.min(best, value(dx, dz, lead, onlySpeed, weights));
            }
            return best;
        }

        double smooth(double dx, double dz, double lead, boolean onlySpeed, double[] weights, double soft, double[] gradient, double[][] curve) {
            double own = onlySpeed ? current : speed + lead * current;
            double sum = onlySpeed ? 0 : dx * start[0] + dz * start[1];
            sum += own * (dx * start[2] + dz * start[3]);
            int m = weights.length;
            for (int w = 0; w < m; w++) {
                double[] wall = walls.get(w);
                int axis = (int) wall[0];
                double slope = wall[2] - wall[1] * (start[axis] + wall[4] * start[axis + 2]);
                sum += weights[w] * slope - soft * 0.01 * Math.log(weights[w]);
                if (gradient != null) {
                    gradient[w] += slope - soft * 0.01 / weights[w];
                    curve[w][w] += soft * 0.01 / (weights[w] * weights[w]);
                }
            }
            for (int i = 0; i < disks.size(); i++) {
                double[] d = disks.get(i);
                double factor = onlySpeed ? d[2] : d[1] + lead * d[2];
                double[] v = {dx * factor, dz * factor};
                for (int w = 0; w < m; w++) {
                    double[] wall = walls.get(w);
                    if (5 + i < wall.length) v[(int) wall[0]] -= weights[w] * wall[1] * wall[5 + i];
                }
                double norm = Math.sqrt(v[0] * v[0] + v[1] * v[1] + soft * soft);
                sum += d[0] * norm;
                if (gradient == null) continue;
                for (int w = 0; w < m; w++) {
                    double[] wall = walls.get(w);
                    if (5 + i >= wall.length) continue;
                    int axis = (int) wall[0];
                    double share = -wall[1] * wall[5 + i];
                    gradient[w] += d[0] * v[axis] / norm * share;
                    for (int u = 0; u < m; u++) {
                        double[] second = walls.get(u);
                        if (5 + i >= second.length) continue;
                        int other = (int) second[0];
                        double shared = -second[1] * second[5 + i];
                        double bend = (axis == other ? 1 : 0) - v[axis] * v[other] / (norm * norm);
                        curve[w][u] += d[0] * share * shared * bend / norm;
                    }
                }
            }
            return sum;
        }
    }

    private static double[] solve(double[][] matrix, double[] right) {
        int m = right.length;
        double[] x = right.clone();
        for (int i = 0; i < m; i++) matrix[i][i] *= 1 + 1e-12;
        for (int i = 0; i < m; i++) {
            for (int j = i + 1; j < m; j++) {
                double f = matrix[j][i] / matrix[i][i];
                if (f == 0) continue;
                for (int k = i; k < m; k++) matrix[j][k] -= f * matrix[i][k];
                x[j] -= f * x[i];
            }
        }
        for (int i = m - 1; i >= 0; i--) {
            for (int k = i + 1; k < m; k++) x[i] -= matrix[i][k] * x[k];
            x[i] /= matrix[i][i];
        }
        return x;
    }

    private static double area(double[] supports) {
        int n = supports.length;
        double turn = 2 * Math.PI / n;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            double left = supports[(i + n - 1) % n];
            double right = supports[(i + 1) % n];
            double edge = (left + right - 2 * supports[i] * Math.cos(turn)) / Math.sin(turn);
            sum += supports[i] * edge / 2;
        }
        return sum;
    }

    private static void compare(String name, ProofSet set, Exact exact) {
        StringBuilder line = new StringBuilder(String.format("%-34s", name));
        double[] shown = {0, 1, 5, 11, -1, Double.NaN};
        for (double lead : shown) {
            boolean speed = Double.isNaN(lead);
            int n = 64;
            double[] mine = new double[n];
            double[] truth = new double[n];
            double worst = 0;
            double ahead = 0;
            for (int i = 0; i < n; i++) {
                double dx = Math.cos(2 * Math.PI * i / n);
                double dz = Math.sin(2 * Math.PI * i / n);
                mine[i] = speed ? set.supportSpeed(dx, dz) : set.support(dx, dz, lead);
                truth[i] = exact.support(dx, dz, speed ? 0 : lead, speed);
                if (i % 2 == 0) worst = Math.max(worst, mine[i] - truth[i]);
                if (i == n / 4) ahead = mine[i] - truth[i];
                assertTrue(name + " " + lead + " " + (mine[i] - truth[i]), mine[i] >= truth[i] - 2e-4);
            }
            line.append(String.format(" | %s %.3f/%.3f off %.3f ahead %.4f", speed ? "speed" : "c" + (int) lead, area(mine), area(truth), worst, ahead));
        }
        System.out.println(line);
    }

    @Test
    public void tightness() {
        double free = Double.NaN;
        double keep = 0.91F;
        ProofSet set = ProofSet.point(0, 0, 0, 0.2);
        Exact exact = new Exact(0, 0, 0, 0.2);
        for (int t = 0; t < 12; t++) {
            set = set.push(0.026).advance(free, free, keep, keep);
            exact.push(0.026);
            exact.advance(keep);
        }
        compare("12 free air ticks", set, exact);
        set = set.cutPlace(ProofSet.X, -9, 0.3);
        exact.wall(0, 1, 0, 0.3);
        compare("cut x 0.3", set, exact);
        set = set.cutNext(ProofSet.Z, 1.7, 9);
        exact.wall(1, -1, 1, -1.7);
        compare("cut next z 1.7", set, exact);
        for (int t = 0; t < 8; t++) {
            set = set.push(0.026).advance(free, free, keep, keep);
            exact.push(0.026);
            exact.advance(keep);
        }
        compare("8 more", set, exact);
        set = set.cutPlace(ProofSet.X, -0.1, 0.1);
        exact.wall(0, 1, 0, 0.1);
        exact.wall(0, -1, 0, 0.1);
        compare("cut x 0.1", set, exact);
        set = set.push(0.33).advance(free, free, keep * 0.6, keep * 0.6);
        exact.push(0.33);
        exact.advance(keep * 0.6);
        compare("ground jump", set, exact);
        for (int t = 0; t < 11; t++) {
            set = set.push(0.026).cutNext(ProofSet.X, -0.3, 0.3).advance(free, free, keep, keep);
            exact.push(0.026);
            exact.wall(0, 1, 1, 0.3);
            exact.wall(0, -1, 1, 0.3);
            exact.advance(keep);
        }
        compare("11 air ticks in a lane", set, exact);

    }

    @Test
    public void tightnessAroundCorner() {
        double free = Double.NaN;
        double keep = 0.91F;
        ProofSet set = ProofSet.point(0, 0, 0, 0.1).push(0.33).advance(free, free, keep * 0.6, keep * 0.6);
        Exact exact = new Exact(0, 0, 0, 0.1);
        exact.push(0.33);
        exact.advance(keep * 0.6);
        double[][] gates = {{4, 0.5, 9}, {5, 0.5, 9}, {11, -9, 0.7}, {12, -9, 0.6}, {16, -9, 0.1}, {18, -9, 0.0}, {19, -9, 0.0}};
        int gate = 0;
        for (int t = 1; t <= 20; t++) {
            double radius = t == 12 ? 0.33 : 0.026;
            double slow = t == 12 ? keep * 0.6 : keep;
            set = set.push(radius);
            exact.push(radius);
            if (gate < gates.length && gates[gate][0] == t) {
                set = set.cutNext(ProofSet.X, gates[gate][1], gates[gate][2]);
                exact.wall(0, 1, 1, gates[gate][2]);
                exact.wall(0, -1, 1, -gates[gate][1]);
                compare("tick " + t + " gate", set, exact);
                gate++;
            }
            set = set.advance(free, free, slow, slow);
            exact.advance(slow);
        }
        compare("end", set, exact);
    }

    private static long used() {
        return java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
    }

    @Test
    public void speed() {
        double free = Double.NaN;
        ProofSet start = ProofSet.point(0, 0, 0, 0.2);
        for (int t = 0; t < 6; t++) start = start.push(0.026).advance(free, free, 0.91F, 0.91F);
        ProofSet cut = start.cutPlace(ProofSet.X, -0.05, 0.1);
        String[] names = {"push", "advance air", "advance ground", "cutPlace", "cutNext second", "cutSpeed", "stopSlow", "clampSpeed", "advance stop", "join", "support"};
        double sink = 0;
        for (int operation = 0; operation < names.length; operation++) {
            for (int pass = 0; pass < 3; pass++) {
                int count = 0;
                long from = used();
                for (int i = 0; used() - from < 120_000_000L; i++, count++) {
                    ProofSet out = null;
                    double shift = (i % 100) * 1e-4;
                    if (operation == 0) out = cut.push(0.026);
                    else if (operation == 1) out = cut.advance(free, free, 0.91F, 0.91F);
                    else if (operation == 2) out = cut.advance(free, free, 0.6F * 0.91F, 0.6F * 0.91F);
                    else if (operation == 3) out = start.cutPlace(ProofSet.X, -0.05 - shift, 0.1);
                    else if (operation == 4) out = cut.cutNext(ProofSet.Z, 1, 1.05 + shift);
                    else if (operation == 5) out = cut.cutSpeed(ProofSet.X, -0.02 - shift, 0.03);
                    else if (operation == 6) out = cut.stopSlow(0.005);
                    else if (operation == 7) out = cut.clampSpeed(0.05 + shift);
                    else if (operation == 8) out = cut.advance(0.1, free, 0.91F, 0.91F);
                    else if (operation == 9) sink += cut.join(start) ? 1 : 0;
                    else sink += cut.support(0.3, 0.7, 3 + shift);
                    if (out != null) sink += out.support(1, 0, 0);
                }
                if (pass == 2) System.out.printf("%-16s %.2f us%n", names[operation], (used() - from) / 1000.0 / count);
            }
            if (operation == 9) cut = start.cutPlace(ProofSet.X, -0.05, 0.1);
        }
        assertTrue(sink != 0);
    }
}
