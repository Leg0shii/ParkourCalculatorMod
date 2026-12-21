package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

public final class WaveYaw {

    public static final class Result {
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public boolean reached;
        public double before;
        public double after;
        public int swaps;
    }

    private static final long RELAX_NANOS = 1_500_000_000L;
    private static final int[] SPANS = {8, 6, 4, 3, 2, 1};
    private static final double[] SHARES = {1.0, 0.5, 0.25};
    private static final int FORMS = 3;

    private final FastWorld world;
    private final FastPlayer start;
    private final WaveSearch.Goal goal;
    private final int[] keys;
    private final float[] yaws;
    private final int n;
    private final boolean[] free;
    private final boolean[] swappable;
    private final int[] swappedKeys;
    private final double[] swappedYaw;

    private WaveYaw(FastWorld world, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal) {
        this.world = world;
        this.start = start;
        this.goal = goal;
        this.keys = keys;
        this.yaws = yaws;
        this.n = keys.length;
        this.free = new boolean[n];
        this.swappable = new boolean[n];
        this.swappedKeys = new int[n];
        this.swappedYaw = new double[n];
    }

    public static Result smooth(FastWorld world, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal) {
        return new WaveYaw(world, start, keys.clone(), yaws.clone(), goal).run();
    }

    public static double travel(float startYaw, float[] yaws) {
        double sum = 0.0;
        double prev = startYaw;
        for (float yaw : yaws) {
            sum += Math.abs(wrap(yaw - prev));
            prev = yaw;
        }
        return sum;
    }

    public static boolean replay(FastWorld world, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal) {
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
        }
        return goal.reached(p);
    }

    private Result run() {
        Result result = new Result();
        result.keys = keys.clone();
        result.yaws = yaws.clone();
        result.before = travel(start.yaw, yaws);
        result.after = result.before;
        result.reached = replay(world, start, keys, yaws, goal);
        if (!result.reached || n == 0) return result;
        classify();
        int[] forced = new int[n];
        Arrays.fill(forced, -1);
        int[] choice = plan(forced);
        int[] outKeys = new int[n];
        float[] outYaws = new float[n];
        build(choice, outKeys, outYaws, n);
        if (!replay(world, start, outKeys, outYaws, goal)) {
            careful(forced, outKeys, outYaws);
        }
        if (!replay(world, start, outKeys, outYaws, goal) || travel(start.yaw, outYaws) >= result.before) {
            System.arraycopy(keys, 0, outKeys, 0, n);
            System.arraycopy(yaws, 0, outYaws, 0, n);
        }
        relax(outKeys, outYaws);
        double after = travel(start.yaw, outYaws);
        if (after >= result.before) return result;
        result.keys = outKeys;
        result.yaws = outYaws;
        result.after = after;
        for (int i = 0; i < n; i++) {
            if (outKeys[i] != keys[i]) result.swaps++;
        }
        return result;
    }

    private void relax(int[] k, float[] y) {
        long end = System.nanoTime() + RELAX_NANOS;
        FastPlayer p = new FastPlayer();
        Movement189 movement = new Movement189(world);
        double cost = travel(start.yaw, y);
        float[] saved = new float[n];
        boolean moved = true;
        while (moved && System.nanoTime() < end) {
            moved = false;
            for (int span : SPANS) {
                for (int i = 0; i + span <= n; i++) {
                    double before = i == 0 ? start.yaw : y[i - 1];
                    double after = i + span < n ? before + wrap(y[i + span] - before) : before;
                    System.arraycopy(y, i, saved, 0, span);
                    int keep = k[i];
                    for (int form = 0; form < FORMS; form++) {
                        if (form > 0 && span > 1) break;
                        for (double share : SHARES) {
                            double shift = 0.0;
                            int keys = keep;
                            if (form > 0) {
                                keys = reshaped(keep, form);
                                if (keys == keep) break;
                                shift = facingShift(keep, keys);
                            }
                            for (int j = 0; j < span; j++) {
                                double line = before + (after - before) * (j + 1) / (span + 1);
                                double own = line + wrap(saved[j] + shift - line);
                                y[i + j] = (float) (own + (line - own) * share);
                            }
                            k[i] = keys;
                            double c = travel(start.yaw, y);
                            if (c < cost - 1.0e-6 && lands(p, movement, k, y)) {
                                cost = c;
                                moved = true;
                                keep = keys;
                                System.arraycopy(y, i, saved, 0, span);
                            } else {
                                k[i] = keep;
                                System.arraycopy(saved, 0, y, i, span);
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean lands(FastPlayer p, Movement189 movement, int[] k, float[] y) {
        p.copyFrom(start);
        for (int i = 0; i < n; i++) {
            p.yaw = y[i];
            movement.tick(p, k[i]);
        }
        return goal.reached(p);
    }

    private static int reshaped(int keys, int form) {
        int strafe = FastMovement.A | FastMovement.D;
        boolean forward = (keys & FastMovement.W) != 0 && (keys & FastMovement.S) == 0;
        if (!forward || (keys & FastMovement.JUMP) != 0) return keys;
        int side = keys & strafe;
        if (side == strafe) return keys;
        if (form == 1) return side == 0 ? keys | FastMovement.A : keys & ~strafe;
        return side == 0 ? keys | FastMovement.D : (keys & ~strafe) | (strafe & ~side);
    }

    private static double facingShift(int from, int to) {
        return heading(to) - heading(from);
    }

    private static double heading(int keys) {
        if ((keys & FastMovement.A) != 0) return 45.0;
        if ((keys & FastMovement.D) != 0) return -45.0;
        return 0.0;
    }

    private void classify() {
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < n; i++) {
            int k = keys[i];
            p.yaw = yaws[i];
            movement.tick(p, k);
            boolean forward = (k & FastMovement.W) != 0;
            boolean back = (k & FastMovement.S) != 0;
            boolean left = (k & FastMovement.A) != 0;
            boolean right = (k & FastMovement.D) != 0;
            free[i] = forward == back && left == right;
            boolean boosted = (k & FastMovement.JUMP) != 0 && p.jumpTicks == 10 && p.sprinting;
            if (forward != back && left != right && !boosted) {
                swappable[i] = true;
                swappedKeys[i] = k ^ (FastMovement.A | FastMovement.D);
                double shift = forward == left ? -90.0 : 90.0;
                swappedYaw[i] = wrap(yaws[i] + shift);
            }
        }
    }

    private int[] plan(int[] forced) {
        double[][] cost = new double[n][2];
        int[][] from = new int[n][2];
        int last = -1;
        for (int i = 0; i < n; i++) {
            if (free[i]) continue;
            for (int o = 0; o < 2; o++) {
                cost[i][o] = Double.POSITIVE_INFINITY;
                from[i][o] = -1;
                if (!allowed(i, o, forced)) continue;
                double yaw = option(i, o);
                if (last < 0) {
                    cost[i][o] = Math.abs(wrap(yaw - start.yaw));
                    continue;
                }
                for (int q = 0; q < 2; q++) {
                    if (Double.isInfinite(cost[last][q])) continue;
                    double c = cost[last][q] + Math.abs(wrap(yaw - option(last, q)));
                    if (c < cost[i][o]) {
                        cost[i][o] = c;
                        from[i][o] = q;
                    }
                }
            }
            last = i;
        }
        int[] choice = new int[n];
        if (last < 0) return choice;
        int o = cost[last][1] < cost[last][0] ? 1 : 0;
        for (int i = last; i >= 0; i--) {
            if (free[i]) continue;
            choice[i] = o;
            o = from[i][o] < 0 ? 0 : from[i][o];
        }
        return choice;
    }

    private boolean allowed(int i, int o, int[] forced) {
        if (o == 1 && !swappable[i]) return false;
        return forced[i] < 0 || forced[i] == o;
    }

    private double option(int i, int o) {
        return o == 1 ? swappedYaw[i] : wrap(yaws[i]);
    }

    private void build(int[] choice, int[] outKeys, float[] outYaws, int upTo) {
        double prev = start.yaw;
        for (int i = 0; i < n; i++) {
            if (i >= upTo) {
                outKeys[i] = keys[i];
                outYaws[i] = yaws[i];
                continue;
            }
            if (free[i]) {
                outKeys[i] = keys[i];
                outYaws[i] = (float) prev;
            } else {
                outKeys[i] = choice[i] == 1 ? swappedKeys[i] : keys[i];
                outYaws[i] = (float) (prev + wrap(option(i, choice[i]) - prev));
            }
            prev = outYaws[i];
        }
    }

    private void careful(int[] forced, int[] outKeys, float[] outYaws) {
        System.arraycopy(keys, 0, outKeys, 0, n);
        System.arraycopy(yaws, 0, outYaws, 0, n);
        int[] choice = plan(forced);
        for (int i = 0; i < n; i++) {
            double prev = i == 0 ? start.yaw : outYaws[i - 1];
            if (free[i]) {
                outYaws[i] = (float) prev;
                if (!replay(world, start, outKeys, outYaws, goal)) outYaws[i] = yaws[i];
                continue;
            }
            if (choice[i] == 1) {
                outKeys[i] = swappedKeys[i];
                outYaws[i] = (float) (prev + wrap(swappedYaw[i] - prev));
                if (replay(world, start, outKeys, outYaws, goal)) {
                    forced[i] = 1;
                    continue;
                }
                outKeys[i] = keys[i];
                forced[i] = 0;
                choice = plan(forced);
            }
            forced[i] = 0;
            outYaws[i] = (float) (prev + wrap(yaws[i] - prev));
            if (!replay(world, start, outKeys, outYaws, goal)) outYaws[i] = yaws[i];
        }
    }

    private static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }
}
