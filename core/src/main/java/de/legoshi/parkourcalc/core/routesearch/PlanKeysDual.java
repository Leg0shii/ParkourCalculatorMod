package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.Arrays;

final class PlanKeysDual {

    private static final int SETS = PlanCalmModel.SETS.length;
    private static final int STEP = Integer.getInteger("pkc.calm.dualStep", 5);
    private static final int GRID = 360 / STEP;
    private static final int FARTHEST = Integer.getInteger("pkc.calm.dualTurn", 75) / STEP;
    private static final int SPAN = 2 * FARTHEST + 1;
    private static final int[] SIDE = new int[SETS];
    private static final float NONE = 1.0e12F;

    static {
        for (int set = 0; set < SETS; set++) {
            SIDE[set] = (((int) Math.round(PlanCalmModel.SIDE[set] / STEP)) % GRID + GRID) % GRID;
        }
    }

    private final PlanCalmModel model;
    private final int n;
    private final double start;
    private final double swap;
    private final double[] taste;
    private final double[] sin = new double[2 * GRID];
    private final double[] cos = new double[2 * GRID];
    private final float[] bend = new float[SPAN];
    private static final int LAYER = SETS * GRID;
    private static final float BACK = Float.parseFloat(System.getProperty("pkc.calm.dualBack", "60"));
    private float[][][] cost = new float[2][SETS][GRID];
    private float[][][] next = new float[2][SETS][GRID];
    private final int[][] from;
    private final float[][][] change = new float[2][2][GRID];
    private final int[][][] changed = new int[2][2][GRID];
    private final float[][] moved = new float[2][GRID];
    private final int[][] movedFrom = new int[2][GRID];
    private final float[] same = new float[GRID];
    private final int[] sameFrom = new int[GRID];
    private final float[] both = new float[GRID];
    private final int[] bothFrom = new int[GRID];
    private final int[][] own = new int[2 * SETS][GRID];
    private final float[] wide = new float[GRID + 2 * FARTHEST];

    private int rows;
    private double[][] gain = new double[0][];
    private double[] rest = new double[0];
    private double[] price = new double[0];
    private double[] along = new double[0];
    private double[] last = new double[0];
    private final double[][] pull;
    final double[] yaw;
    final int[] set;
    final double[] way;
    private final double[][] thrust;
    double bound;
    double worth;

    PlanKeysDual(PlanCalmModel model, double start, double swap, double[] taste, double soft) {
        this.model = model;
        this.start = start;
        this.swap = swap;
        this.taste = taste;
        n = model.n;
        until = n;
        from = new int[n][2 * LAYER];
        for (int k = 0; k < 2 * LAYER; k++) {
            own[k / GRID][k % GRID] = k;
        }
        pull = new double[2][n];
        thrust = new double[2][n];
        yaw = new double[n];
        set = new int[n];
        way = new double[n];
        for (int j = 0; j < 2 * GRID; j++) {
            double rad = Angles.rad(start + STEP * j);
            sin[j] = StrictMath.sin(rad);
            cos[j] = StrictMath.cos(rad);
        }
        for (int j = 0; j < SPAN; j++) {
            double d = STEP * (j - FARTHEST);
            bend[j] = (float) (Math.sqrt(d * d + soft * soft) - soft + PlanCalm.steep(d));
        }
    }

    void around(PlanCalmModel.Path path) {
        rows = model.count;
        if (gain.length < rows) {
            gain = new double[rows][];
            rest = new double[rows];
            along = new double[rows];
            last = new double[rows];
            price = Arrays.copyOf(price, rows);
        }
        for (int k = 0; k < rows; k++) {
            gain[k] = gain[k] == null ? new double[n] : gain[k];
            model.gains(k, path, gain[k]);
            double sum = path.miss[k];
            double[] u = path.thrust[model.axis[k]];
            for (int t = 0; t < n; t++) {
                sum -= gain[k][t] * u[t];
            }
            rest[k] = sum;
        }
        Arrays.fill(last, 0.0);
    }

    void prices(PlanCalmModel.Path path, double stiff) {
        for (int k = 0; k < rows; k++) {
            price[k] = 2.0 * stiff * Math.max(0.0, path.miss[k]);
        }
    }

    double[] prices() {
        return Arrays.copyOf(price, rows);
    }

    void prices(double[] known) {
        System.arraycopy(known, 0, price, 0, Math.min(rows, known.length));
    }

    private int first;
    private int until;
    private double[] knownYaw;
    private int[] knownSet;

    void whole() {
        first = 0;
        until = n;
        knownYaw = null;
    }

    void window(int first, int until, double[] yaw, int[] set) {
        this.first = first;
        this.until = until;
        knownYaw = yaw;
        knownSet = set;
    }

    private void walk(double fixed) {
        for (int k = 0; k < 2 * SETS; k++) {
            Arrays.fill(cost[k / SETS][k % SETS], NONE);
        }
        double came = first == 0 ? start : knownYaw[first - 1];
        int spot = Math.floorMod((int) Math.round((came - start) / STEP), GRID);
        if (first == 0) {
            for (int k = 0; k < 2 * SETS; k++) {
                cost[k / SETS][k % SETS][0] = 0.0F;
            }
        } else {
            double turned = PlanCalm.wrap(came - (first == 1 ? start : knownYaw[first - 2]));
            cost[0][knownSet[first - 1]][spot] = turned < -FLAT ? BACK : 0.0F;
            cost[1][knownSet[first - 1]][spot] = turned > FLAT ? BACK : 0.0F;
        }
        for (int t = first; t < until; t++) {
            step(t);
            float[][][] old = cost;
            cost = next;
            next = old;
        }
        int best = -1;
        double least = Double.MAX_VALUE;
        for (int k = 0; k < 2 * LAYER; k++) {
            double value = at(k) + (until < n ? leaves(k) : 0.0);
            if (value < least) {
                least = value;
                best = k;
            }
        }
        bound = fixed + least;
        for (int t = until - 1; t >= first; t--) {
            set[t] = best % LAYER / GRID;
            way[t] = best < LAYER ? 1.0 : -1.0;
            yaw[t] = start + STEP * (best % GRID);
            best = from[t][best];
        }
        double before = start;
        for (int t = 0; t < n; t++) {
            if (t < first || t >= until) {
                yaw[t] = knownYaw[t];
                set[t] = knownSet[t];
            }
            yaw[t] = before + PlanCalm.wrap(yaw[t] - before);
            if (t < first || t >= until) {
                double d = yaw[t] - before;
                way[t] = Math.abs(d) < FLAT || t == until ? 0.0 : Math.signum(d);
            }
            before = yaw[t];
        }
    }

    private static final double FLAT = 0.3;

    private double leaves(int k) {
        double turned = PlanCalm.wrap(knownYaw[until] - start - STEP * (k % GRID));
        double after = until + 1 < n ? PlanCalm.wrap(knownYaw[until + 1] - knownYaw[until]) : 0.0;
        boolean flips = after * (k < LAYER ? 1.0 : -1.0) < -FLAT;
        return Math.sqrt(turned * turned + 1.0) - 1.0 + PlanCalm.steep(turned) + 0.05 * turned * turned + (flips ? BACK : 0.0)
                + (k % LAYER / GRID == knownSet[until] ? 0.0 : swap);
    }

    private float at(int k) {
        return cost[k / LAYER][k % LAYER / GRID][k % GRID];
    }

    private void step(int t) {
        bends(t);
        boolean first = t == 0;
        boolean carries = !first && !model.ground[t] && !model.wet[t];
        for (int way = 0; way < 2; way++) {
            for (int kind = 0; kind < 2; kind++) {
                Arrays.fill(change[kind][way], NONE);
            }
            for (int s = 0; s < SETS; s++) {
                int kind = carries && !runs(t - 1, s) ? 1 : 0;
                float[] known = cost[way][s];
                float[] least = change[kind][way];
                int[] who = changed[kind][way];
                int[] mine = own[way * SETS + s];
                for (int j = 0; j < GRID; j++) {
                    if (known[j] < least[j]) {
                        least[j] = known[j];
                        who[j] = mine[j];
                    }
                }
            }
        }
        for (int s = 0; s < SETS; s++) {
            stage(t, s, true, held[0][s]);
            stage(t, s, first ? model.sprintsAtStart : !carries, held[1][s]);
        }
        int[] back = from[t];
        float swapped = first ? 0.0F : (float) swap;
        for (int way = 0; way < 2; way++) {
            for (int kind = 0; kind < (carries ? 2 : 1); kind++) {
                turn(way, change[kind][way], changed[kind][way], change[kind][1 - way], changed[kind][1 - way], moved[kind], movedFrom[kind]);
            }
            for (int s = 0; s < SETS; s++) {
                float[] out = next[way][s];
                if (s == PlanCalmModel.STILL && model.leans(t)) {
                    Arrays.fill(out, NONE);
                    continue;
                }
                int kind = carries && !runs(t - 1, s) ? 1 : 0;
                stays(way, s, kind, swapped);
                float[] stage = held[carries ? kind : 1][s];
                int to = way * LAYER + s * GRID;
                for (int j = 0; j < GRID; j++) {
                    float a = same[j];
                    float b = moved[kind][j] + swapped;
                    boolean stays = a <= b;
                    out[j] = (stays ? a : b) + stage[j];
                    back[to + j] = stays ? sameFrom[j] : movedFrom[kind][j];
                }
                if (carries) {
                    int other = 1 - kind;
                    float[] apart = held[other][s];
                    for (int j = 0; j < GRID; j++) {
                        float c = moved[other][j] + swapped + apart[j];
                        if (c < out[j]) {
                            out[j] = c;
                            back[to + j] = movedFrom[other][j];
                        }
                    }
                }
            }
        }
    }

    private final float[][][] held = new float[2][SETS][GRID];


    private double[] weight = null;
    private double[][] wish;
    double off;

    double room;
    double[] sure;

    void limit(double most) {
        double[][] scaled = new double[rows][n];
        ends = new int[rows];
        double size = 0.0;
        for (int k = 0; k < rows; k++) {
            for (int t = 0; t < n; t++) {
                scaled[k][t] = gain[k][t] * this.most[t];
                ends[k] = scaled[k][t] != 0.0 ? t + 1 : ends[k];
            }
        }
        for (int i = 0; i < 2; i++) {
            double[] v = new double[n];
            Arrays.fill(v, 1.0);
            double norm = 1.0;
            for (int turn = 0; turn < 30; turn++) {
                double[] w = new double[n];
                for (int k = 0; k < rows; k++) {
                    if (model.axis[k] == i) {
                        double dot = 0.0;
                        for (int t = 0; t < n; t++) {
                            dot += scaled[k][t] * v[t];
                        }
                        for (int t = 0; t < n; t++) {
                            w[t] += dot * scaled[k][t];
                        }
                    }
                }
                norm = 0.0;
                for (int t = 0; t < n; t++) {
                    norm += w[t] * w[t];
                }
                norm = Math.sqrt(norm);
                for (int t = 0; t < n; t++) {
                    v[t] = norm <= 0.0 ? 0.0 : w[t] / norm;
                }
            }
            size = Math.max(size, 1.05 * norm);
        }
        double[][] z = new double[2][n];
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                z[i][t] = wish[i][t] / this.most[t];
            }
        }
        sure = null;
        room = most;
        rooms = new StringBuilder();
        boolean[] held = new boolean[rows];
        double[] miss = new double[rows];
        for (int chain = 0; chain < CHAINS; chain++) {
            double low = 0.0;
            double high = most;
            double[] mine = null;
            for (int turn = 0; turn < LIMIT_TURNS; turn++) {
                double at = turn == 0 ? most : 0.5 * (low + high);
                double[][] own = {z[0].clone(), z[1].clone()};
                if (fits(scaled, size, at, own, miss, held)) {
                    low = at;
                    z = own;
                    if (turn == 0) {
                        return;
                    }
                } else {
                    high = at;
                    double sum = 0.0;
                    for (double one : miss) {
                        sum += one;
                    }
                    mine = new double[rows];
                    for (int k = 0; k < rows; k++) {
                        mine[k] = miss[k] / sum;
                    }
                }
            }
            room = Math.min(room, low);
            sure = sure == null ? new double[rows] : sure;
            rooms.append(String.format(java.util.Locale.ROOT, " %.4f", low));
            for (int k = 0; k < rows; k++) {
                sure[k] += mine[k] * 0.005 / Math.max(0.001, 0.5 * (low + high));
                held[k] |= mine[k] > 0.01;
                rooms.append(mine[k] > 0.01 ? String.format(java.util.Locale.ROOT, " t%d%s%+.0f", model.tick[k], model.axis[k] == 0 ? "x" : "z", model.sign[k]) : "");
            }
        }
    }

    StringBuilder rooms = new StringBuilder();
    private static final int CHAINS = Integer.getInteger("pkc.calm.dualChains", 1);
    private static final boolean RESTART = Boolean.getBoolean("pkc.calm.dualRestart");
    private static final int LIMIT_TURNS = 7;
    private static final int LIMIT_STEPS = Integer.getInteger("pkc.calm.dualLimit", 3000);

    private static final int LOOKS = 50;
    private static final double NEAR = 0.03;
    private int[] ends = new int[0];

    private boolean fits(double[][] scaled, double size, double more, double[][] z, double[] miss, boolean[] held) {
        double[][] y = {z[0].clone(), z[1].clone()};
        double[][] g = new double[2][n];
        double a = 1.0;
        int[] near = new int[rows];
        int count = 0;
        for (int step = 0; step <= LIMIT_STEPS; step++) {
            boolean looks = step % LOOKS == 0;
            double worst = 0.0;
            Arrays.fill(g[0], 0.0);
            Arrays.fill(g[1], 0.0);
            double[][] at = looks ? z : y;
            int seen = looks ? rows : count;
            count = looks ? 0 : count;
            for (int i = 0; i < seen; i++) {
                int k = looks ? i : near[i];
                double[] b = scaled[k];
                double[] u = at[model.axis[k]];
                double sum = rest[k] + (held[k] ? 0.0 : more);
                int until = ends[k];
                for (int t = 0; t < until; t++) {
                    sum += b[t] * u[t];
                }
                if (looks && sum > -NEAR) {
                    near[count++] = k;
                }
                miss[k] = Math.max(0.0, sum);
                worst = Math.max(worst, sum);
                if (sum > 0.0) {
                    double[] to = g[model.axis[k]];
                    for (int t = 0; t < until; t++) {
                        to[t] += sum * b[t];
                    }
                }
            }
            if (looks) {
                if (worst < 1.0e-4) {
                    return true;
                }
                if (step > 0) {
                    continue;
                }
            }
            double b2 = 0.5 * (1.0 + Math.sqrt(1.0 + 4.0 * a * a));
            double by = (a - 1.0) / b2;
            double turn = 0.0;
            for (int t = 0; t < n; t++) {
                double x0 = y[0][t] - g[0][t] / size;
                double x1 = y[1][t] - g[1][t] / size;
                double square = x0 * x0 + x1 * x1;
                if (square > 1.0) {
                    double by1 = 1.0 / Math.sqrt(square);
                    x0 *= by1;
                    x1 *= by1;
                }
                double d0 = x0 - z[0][t];
                double d1 = x1 - z[1][t];
                turn += (y[0][t] - x0) * d0 + (y[1][t] - x1) * d1;
                z[0][t] = x0;
                z[1][t] = x1;
                y[0][t] = x0 + by * d0;
                y[1][t] = x1 + by * d1;
            }
            boolean back = RESTART && turn > 0.0;
            a = back ? 1.0 : b2;
            if (back) {
                y[0] = z[0].clone();
                y[1] = z[1].clone();
            }
        }
        return false;
    }

    void begin(PlanCalmModel.Path path) {
        wish = new double[][]{path.thrust[0].clone(), path.thrust[1].clone()};
        weight = new double[n];
        most = new double[n];
        for (int t = 0; t < n; t++) {
            most[t] = model.pace[t] * PlanCalmModel.FAST + (model.jumps[t] ? PlanCalmModel.BOOST : 0.0);
        }
    }

    double around(double base, double bent, double push, double blend, double firm) {
        Arrays.fill(pull[0], 0.0);
        Arrays.fill(pull[1], 0.0);
        for (int k = 0; k < rows; k++) {
            double by = price[k] + (sure == null ? 0.0 : firm * sure[k]);
            if (by > 0.0) {
                double[] p = pull[model.axis[k]];
                double[] g = gain[k];
                for (int t = 0; t < n; t++) {
                    p[t] += by * g[t];
                }
            }
        }
        for (int t = 0; t < n; t++) {
            weight[t] = base / (most[t] * most[t]) + bent * far(pull[0][t], pull[1][t]) / most[t];
            pull[0][t] -= weight[t] * wish[0][t];
            pull[1][t] -= weight[t] * wish[1][t];
        }
        walk(0.0);
        thrusts();
        double sum = 0.0;
        for (int k = 0; k < rows; k++) {
            double miss = rest[k];
            double size = 0.0;
            double[] g = gain[k];
            double[] u = thrust[model.axis[k]];
            for (int t = 0; t < n; t++) {
                miss += g[t] * u[t];
                size += g[t] * g[t] / weight[t];
            }
            price[k] = size <= 0.0 ? 0.0 : Math.max(0.0, price[k] + push * miss / size);
            sum += miss > 0.0 ? miss * miss : 0.0;
        }
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                wish[i][t] += blend * (thrust[i][t] - wish[i][t]);
            }
        }
        off = Math.sqrt(sum);
        return off;
    }

    private double[] most;
    private double[] noise;

    private int leansFrom;
    private int leansUntil;
    private int leansWay;
    private double leansBy;
    private final float[][] bends = new float[2][SPAN];

    void leans(java.util.Random random) {
        leansFrom = random.nextInt(n);
        leansUntil = leansFrom + 2 + random.nextInt(8);
        leansWay = random.nextInt(2);
        leansBy = Math.pow(10.0, 2.0 * random.nextDouble());
    }

    void upright() {
        leansUntil = 0;
    }

    private void bends(int t) {
        boolean leans = t >= leansFrom && t < leansUntil;
        for (int way = 0; way < 2; way++) {
            float by = leans && way == leansWay ? (float) (leansBy * STEP) : 0.0F;
            for (int d : TURNS) {
                bends[way][d] = bend[FARTHEST + d] + by * d;
            }
        }
    }

    void noise(java.util.Random random, double size) {
        noise = new double[n * SETS];
        double[] now = new double[SETS];
        for (int t = 0; t < n; t++) {
            for (int s = 0; s < SETS; s++) {
                now[s] = t == 0 || random.nextInt(4) == 0 ? size * random.nextDouble() : now[s];
                noise[t * SETS + s] = now[s];
            }
        }
    }


    private void stage(int t, int s, boolean before, float[] stages) {
        double px = pull[0][t];
        double pz = pull[1][t];
        boolean after = model.sprintsAfter(t, s, before);
        boolean fast = !model.wet[t] && (model.ground[t] ? after : before);
        double size = s == PlanCalmModel.STILL ? 0.0 : model.pace[t] * (fast ? PlanCalmModel.FAST : 1.0) * PlanCalmModel.length(s, model.sneaks[t]);
        double boost = model.jumps[t] && after ? PlanCalmModel.BOOST : 0.0;
        double flat = taste[s] + (noise == null ? 0.0 : noise[t * SETS + s]) + (weight == null ? 0.0 : 0.5 * weight[t] * (size * size + boost * boost + 2.0 * size * boost * PlanCalmModel.SIDE_COS[s]));
        int side = SIDE[s];
        for (int j = 0; j < GRID; j++) {
            stages[j] = (float) (flat + size * (pz * cos[j + side] - px * sin[j + side]) + boost * (pz * cos[j] - px * sin[j]));
        }
    }

    private static double far(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }

    private static final int[] TURNS = java.util.stream.IntStream.of(2, 4, 6, 8, 10, 12, 16, 20, 24, 30, 36, 44, 52, 60, 72).map(d -> (d + STEP / 2) / STEP).filter(d -> d > 0 && d <= FARTHEST).distinct().toArray();

    private boolean runs(int t, int s) {
        return model.sprintsAfter(t, s, true);
    }

    private void stays(int way, int s, int kind, float swapped) {
        float[] ahead = cost[way][s];
        float[] behind = cost[1 - way][s];
        float[] least = change[kind][way];
        float[] others = change[kind][1 - way];
        float[] out = same;
        int[] who = sameFrom;
        int mine = way * LAYER + s * GRID;
        int flipped = (1 - way) * LAYER + s * GRID;
        Arrays.fill(out, NONE);
        for (int j = 0; j < GRID; j++) {
            float a = ahead[j];
            float b = behind[j] + BACK;
            float stay = least[j] + swapped;
            if (a < stay && a < out[j]) {
                out[j] = a;
                who[j] = mine + j;
            }
            float low = a < b ? a : b;
            float turned = others[j] + BACK + swapped;
            if (low < stay && low < turned && low < NONE) {
                int by = a < b ? mine + j : flipped + j;
                for (int d : TURNS) {
                    int to = way == 0 ? j + d : j - d;
                    to = to >= GRID ? to - GRID : to < 0 ? to + GRID : to;
                    float c = low + bends[way][d];
                    if (c < out[to]) {
                        out[to] = c;
                        who[to] = by;
                    }
                }
            }
        }
    }

    private void turn(int way, float[] stay, int[] stayFrom, float[] flip, int[] flipFrom, float[] out, int[] who) {
        for (int j = 0; j < GRID; j++) {
            float turned = flip[j] + BACK;
            boolean keeps = stay[j] <= turned;
            both[j] = keeps ? stay[j] : turned;
            bothFrom[j] = keeps ? stayFrom[j] : flipFrom[j];
        }
        System.arraycopy(both, 0, wide, FARTHEST, GRID);
        System.arraycopy(both, GRID - FARTHEST, wide, 0, FARTHEST);
        System.arraycopy(both, 0, wide, FARTHEST + GRID, FARTHEST);
        System.arraycopy(stay, 0, out, 0, GRID);
        System.arraycopy(stayFrom, 0, who, 0, GRID);
        Arrays.fill(far, 0);
        for (int d : TURNS) {
            sweep(way == 0 ? FARTHEST - d : FARTHEST + d, d, bends[way][d], out);
        }
        for (int j = 0; j < GRID; j++) {
            if (far[j] != 0) {
                int at = way == 0 ? j - far[j] : j + far[j];
                who[j] = bothFrom[at < 0 ? at + GRID : at >= GRID ? at - GRID : at];
            }
        }
    }

    private final int[] far = new int[GRID];

    private void sweep(int shift, int d, float by, float[] out) {
        float[] w = wide;
        int[] f = far;
        for (int j = 0; j < GRID; j++) {
            float c = w[j + shift] + by;
            float o = out[j];
            f[j] = c < o ? d : f[j];
            out[j] = c < o ? c : o;
        }
    }

    private final double[] two = new double[2];

    private void thrusts() {
        boolean fast = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            model.thrust(t, yaw[t], set[t], fast, two);
            thrust[0][t] = two[0];
            thrust[1][t] = two[1];
            fast = model.sprintsAfter(t, set[t], fast);
        }
    }
}
