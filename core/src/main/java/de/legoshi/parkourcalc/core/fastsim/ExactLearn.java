package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactLearn {

    static final int OPEN = 0;
    static final int RESTS = 1;
    static final int KEEPS = 2;

    static final int RIGHT = 1;
    static final int LEFT = -1;
    static final int FITS = 2;

    static final int FREE = 0;
    static final int DEAD = 1;
    static final int OVER = 2;
    private static final boolean LOOKS = !"false".equals(System.getProperty("pkc.press.looks"));
    private static final double AIM = 1.0e-3;
    private static final double WIDEST_LOOK = 0.7;
    private static final double BOOST = 0.2;
    private static final double STRAIGHT = 0.98;
    private static final double SPRINT = 1.3;
    private static final double SNEAKING = 0.294;
    private static final int JUMP = 3;
    private static final int LATER = 4;
    private static final int LEAP = 5;
    private static final int ANY = Integer.MAX_VALUE;
    private static final int STILL = Integer.MIN_VALUE;
    private static final double PULLS = 0.05;
    private static final double CLOSE = 1.0e-7;
    private static final double STRONG = Double.parseDouble(System.getProperty("pkc.learn.strong", "0.01"));
    private static final double WEAK = 2.0e-4;
    private static final double EARLY = Double.parseDouble(System.getProperty("pkc.learn.early", "0"));
    private static final double STRIDE = 0.2;
    private static final double ABOUT = 2.0e-4;
    private static final double WALK_AIR = 0.02 * 1.00006;
    private static final double RUN_AIR = 0.026;

    interface Judge {
        void way(Edge[] path, int tick, double[] reason);

        void step(Edge edge, int tick, List<double[]> reasons);

        void closed(Edge edge);
    }

    interface Order {
        double cost(Spot from, Edge edge);
    }

    interface Lander {
        boolean lands(ExactLandWay way);
    }

    static final double SLOW = 0.005;
    private final boolean wideStart = ExactStart.top != null;
    private static final boolean RETURNS = !"false".equals(System.getProperty("pkc.learn.returns"));
    private static final double BACK = 0.1;
    private static final double NEAR_POWER = 0.01;
    static boolean flat = Boolean.getBoolean("pkc.learn.flat");
    static final double SURE = 1.0e-9;
    private static final double HEIGHT = 1.0e-9;
    private static final double SAME = 1.0e-9;
    private static final double TOUCH = 1.0e-3;
    private static final double LINE = 1.0e-6;
    private static final double ROOM = Double.parseDouble(System.getProperty("pkc.learn.room", "0"));
    private static final int THIN = Integer.getInteger("pkc.learn.thin", 31);
    private static final double SNEAKS = 0.1 * Math.sqrt(2.0) * 0.3 * 0.98;
    private static final boolean SEEKS = Boolean.getBoolean("pkc.learn.seek");
    private static final boolean LEAPS = Boolean.getBoolean("pkc.learn.leaps");
    private static final double INSIDE = Double.parseDouble(System.getProperty("pkc.learn.inside", "1.0e-7"));
    private static final boolean TIGHT = !"false".equals(System.getProperty("pkc.learn.tight"));
    private static final double INNER = -1.0e-5;
    private static final double ASIDE = 1.1e-5;
    private static final double STEP = Double.parseDouble(System.getProperty("pkc.learn.step", "0"));
    private static final int CHECKS = Integer.getInteger("pkc.learn.checks", 0);
    private static final boolean CHOICES = !"false".equals(System.getProperty("pkc.learn.choices"));
    private static final int SKIP = Math.max(1, Integer.getInteger("pkc.learn.skip", 6));
    private static final int CHECK_SOLVES = 60;
    private static final int REPLAY_SOLVES = 12;
    private static final int MOST_STUCK = 2;
    private static final boolean SPREADS = !"false".equals(System.getProperty("pkc.learn.spreads"));
    private static final boolean WEAK_FIRST = Boolean.parseBoolean(System.getProperty("pkc.learn.weakFirst", "false"));
    private static final int MOST_LANDINGS = 6;
    private static final int FEW_LANDINGS = Integer.getInteger("pkc.learn.fewLandings", 3);
    private static final double SIDE = 3.0;
    private static final int MOST_TESTS = 60;
    private static final int MOST_ROWS = 24;
    private static final int MOST_LINES = 8;
    private static final int RUN = Integer.getInteger("pkc.learn.run", 100);
    private static final double LIKED = 0.8;
    private static final double NEAR = 0.1;
    private static final double BESIDE = 0.2;
    private static final boolean GROUPS = !"false".equals(System.getProperty("pkc.learn.kinds"));
    private static final boolean WHOLE = Boolean.getBoolean("pkc.learn.whole");
    private static final boolean PLACES = Boolean.getBoolean("pkc.learn.places");
    private static final double SEEDS_SHARE = Double.parseDouble(System.getProperty("pkc.learn.seedShare", "0"));
    private static final boolean SEEDS_EVERY = !"false".equals(System.getProperty("pkc.learn.seedEvery"));
    private static final int MOST_SEEDS = Integer.getInteger("pkc.learn.seeds", 8);
    private static final int MOST_SEEKS = Integer.getInteger("pkc.learn.seeks", 4);
    private static final double ALIKE_LINE = Double.parseDouble(System.getProperty("pkc.learn.seedNear", "0.03"));
    private static final double SEEK_LOOSE = 20.0;
    private static final boolean LATE = Boolean.getBoolean("pkc.learn.late");
    private static final int LATE_MORE = Integer.getInteger("pkc.learn.lateMore", 1);
    private static final boolean LATE_PREFIX = !"false".equals(System.getProperty("pkc.learn.latePrefix"));
    private static final boolean OWNERS = Boolean.getBoolean("pkc.learn.owners");
    private static final boolean LOST = !"false".equals(System.getProperty("pkc.learn.lost"));
    private static final boolean SLOPES = !"false".equals(System.getProperty("pkc.learn.slopes"));
    private static final boolean SHARP = !"false".equals(System.getProperty("pkc.learn.sharp"));
    private static final boolean NARROW = !"false".equals(System.getProperty("pkc.learn.narrow"));
    private static final boolean PEAKS = !"false".equals(System.getProperty("pkc.learn.peaks"));
    private static final int SEEN = Integer.getInteger("pkc.learn.seen", 16);
    private static final double[] SHARES = {0.25, 1.0, 4.0};
    private static final double CLOSER = 0.02 * SAME;
    private static final int MOST_SHARP = Integer.getInteger("pkc.learn.mostSharp", 12);
    private static final int TURNS_GROW = Integer.getInteger("pkc.learn.turns", 2);
    private static final boolean OPEN_FIRST = !"false".equals(System.getProperty("pkc.learn.openFirst"));
    private static final int MOST_ARRIVING = 12;
    private static final int MOST_PLACED = 300;
    private static final double REST_PUSH = 1.0e-6;
    private static final int TRIES = 6;
    private static final int SIDES = 16;
    private static final double[] LEADS = {0.0, 1.0, 1.91, 2.7381, 3.4917, 4.8014, 6.4354, 8.3, 11.0, Double.POSITIVE_INFINITY};
    private static final int[] SLIDES = {FITS, RIGHT, LEFT};
    private static final int[] TURNS = {LEFT, RIGHT};
    private static final int[] STOPS = {RESTS, KEEPS};
    private static final int[] GOES = {LEFT, RIGHT, FITS};
    private static final int CODES = 8;
    private static final int TURNED = Integer.getInteger("pkc.learn.turned", 1);
    private static final double FAR = Double.POSITIVE_INFINITY;

    static final class Move {
        final ProofNode from;
        final ProofNode to;
        final ExactLandStep step;
        final double[] box;
        final double[] place;
        final double[] tile;
        final double[] after;
        final double[] speed;
        ExactLandStep webbed;
        int mode;
        double[] seen;

        Move(ProofNode from, double[] box, ProofTiles.Tile tile, ProofNode to, ExactLandStep step, double[] goal, double[] speed, double pad) {
            this.from = from;
            this.to = to;
            this.step = step;
            this.box = box;
            this.speed = speed;
            place = new double[] {Math.max(tile.x0 - pad, step.place[0]), Math.min(tile.x1 + pad, step.place[1]), Math.max(tile.z0 - pad, step.place[2]), Math.min(tile.z1 + pad, step.place[3])};
            this.tile = new double[] {tile.x0, tile.x1, tile.z0, tile.z1};
            after = step.after.clone();
            if (SEEKS && (THIN & 2) != 0) for (int i = 0; i < 4; i++) after[i] += i % 2 == 0 ? LINE : -LINE;
            if (goal != null) for (int axis = 0; axis < 2; axis++) ExactLandStep.cut(after, axis, goal[2 * axis], goal[2 * axis + 1]);
        }

        boolean loose() {
            return speed != null;
        }

        String kind() {
            return step.push + " " + step.stop[0] + " " + step.stop[1] + " " + step.keep[0] + " " + step.keep[1] + " " + step.clamp + " " + step.slow + " " + step.crept + " " + step.pace + " " + (speed != null);
        }

        boolean joins() {
            return GROUPS && webbed == null && speed == null && !step.unknown && !step.web;
        }

        String group() {
            if (!joins()) return kind();
            return step.stop[0] + " " + step.stop[1] + " " + step.keep[0] + " " + step.keep[1] + " " + step.clamp + " " + step.slow;
        }

        private boolean across(Move o) {
            for (int axis = 0; axis < 2; axis++) if (tile[2 * axis] >= o.tile[2 * axis + 1] || tile[2 * axis + 1] <= o.tile[2 * axis]) return true;
            return false;
        }

        boolean contains(Move o) {
            return !across(o) && inside(o.place, place) && inside(o.after, after) && inside(o.step.next, step.next) && inside(o.step.past, step.past) && inside(o.box, box) && (o.step.backs & ~step.backs) == 0
                    && (speed == null ? o.speed == null : o.speed != null && inside(o.speed, speed)) && (!SLOPES && !SHARP || within(o.from.set, from.set));
        }

        private static boolean within(ProofSet now, ProofSet had) {
            if (now == had) return true;
            if (had.isPaired()) return false;
            ExactSetShape shape = had.shape;
            for (int i = 0; i < shape.angles; i++) {
                double x = shape.px[i];
                double z = shape.pz[i];
                for (int k = 0; k < shape.count; k++) if (now.support(x, z, shape.leads[k]) > had.support(x, z, shape.leads[k]) + CLOSER) return false;
                if (now.supportSpeed(x, z) > had.supportSpeed(x, z) + CLOSER) return false;
            }
            return true;
        }

        boolean maybe(Move o) {
            for (int axis = 0; axis < 2; axis++) if (!touch(place, o.place, axis)) return false;
            for (int axis = 0; axis < 4; axis++) if (!touch(box, o.box, axis)) return false;
            if (loose() || o.loose()) return true;
            for (int axis = 0; axis < 2; axis++) if (!touch(arrival(axis), o.arrival(axis), 0)) return false;
            return true;
        }

        private double[] arrival(int axis) {
            double[] out = {step.next[2 * axis], step.next[2 * axis + 1]};
            if (step.free(axis)) ExactLandStep.cut(out, 0, after[2 * axis], after[2 * axis + 1]);
            else ExactLandStep.cut(out, 0, step.stop[axis] - TOUCH, step.stop[axis] + TOUCH);
            return out;
        }

        private static boolean inside(double[] a, double[] b) {
            for (int i = 0; i < a.length; i += 2) if (a[i] < b[i] - SAME || a[i + 1] > b[i + 1] + SAME) return false;
            return true;
        }

        boolean beside(Move o) {
            return touch(place, o.place, 0) && touch(place, o.place, 1) && (!step.free(0) || touch(after, o.after, 0)) && (!step.free(1) || touch(after, o.after, 1));
        }

        private static boolean touch(double[] a, double[] b, int axis) {
            return a[2 * axis] <= b[2 * axis + 1] + TOUCH && b[2 * axis] <= a[2 * axis + 1] + TOUCH;
        }

        double off(double x, double z, double nextX, double nextZ) {
            double off = Math.max(outside(place, 0, x), outside(place, 1, z));
            if (loose()) return off;
            off = Math.max(off, Math.max(outside(step.next, 0, nextX), outside(step.next, 1, nextZ)));
            if (step.free(0)) off = Math.max(off, outside(after, 0, nextX));
            if (step.free(1)) off = Math.max(off, outside(after, 1, nextZ));
            return off;
        }

        static double outside(double[] rows, int axis, double v) {
            return Math.max(rows[2 * axis] - v, v - rows[2 * axis + 1]);
        }
    }

    private static final double[] ANYWHERE = {-FAR, FAR, -FAR, FAR};

    static final class Bunch {
        final Move[] moves;
        final ExactLandStep step;
        final double[] place = {FAR, -FAR, FAR, -FAR};
        final double[] tile = {FAR, -FAR, FAR, -FAR};
        final double[] next = {FAR, -FAR, FAR, -FAR};
        final double[] after = {FAR, -FAR, FAR, -FAR};
        final double[] box = {FAR, -FAR, FAR, -FAR, FAR, -FAR, FAR, -FAR};
        final double[] speed;
        final double[] past = {FAR, -FAR, FAR, -FAR};
        int backs;
        final boolean mixed;
        final double[][] sides = new double[8][6];
        private ProofSet whole;
        private volatile double[][] slopes;
        private double[] slopeRows;
        private Bunch low;
        private Bunch high;

        private Bunch() {
            moves = new Move[0];
            step = null;
            speed = null;
            mixed = false;
        }

        Bunch(List<Move> all) {
            moves = all.toArray(new Move[0]);
            Move strongest = moves[0];
            boolean differ = false;
            for (Move m : moves) {
                differ |= !m.kind().equals(moves[0].kind());
                if (m.step.push > strongest.step.push) strongest = m;
            }
            mixed = differ;
            step = strongest.step;
            speed = moves[0].loose() ? new double[] {FAR, -FAR, FAR, -FAR} : null;
            for (Move m : moves) {
                hull(place, m.place);
                hull(tile, m.tile);
                hull(next, m.step.next);
                hull(past, mixed && !m.step.crept ? ANYWHERE : m.step.past);
                if (!mixed || m.step.crept) backs |= m.step.backs;
                hull(after, m.after);
                hull(box, m.box);
                if (speed != null) hull(speed, m.speed);
            }
            for (int i = 0; i < 8; i++) {
                double sign = i % 2 == 0 ? -1.0 : 1.0;
                sides[i][i / 2] = sign;
                sides[i][4] = -sign * box[i] - SAME;
                sides[i][5] = SIDE;
            }
        }

        private synchronized ProofSet place() {
            if (whole != null) return whole;
            Set<ProofSet> all = Collections.newSetFromMap(new IdentityHashMap<ProofSet, Boolean>());
            ProofSet out = null;
            for (Move m : moves) {
                if (!all.add(m.from.set)) continue;
                if (out == null) out = m.from.set.copy();
                else out.join(m.from.set);
            }
            whole = out;
            return out;
        }

        double least(double[] row) {
            return row[4] - place().support(-row[0], -row[1], -row[2], -row[3]) - SAME;
        }

        double[] beyond(double[] state) {
            if (moves.length == 0) return null;
            double most = SURE;
            double[][] rows = slopes();
            double[] all = slopeRows;
            double x = state[0];
            double z = state[1];
            double vx = state[2];
            double vz = state[3];
            int best = -1;
            for (int i = 0, k = 0; k < all.length; i++, k += 5) {
                double over = all[k] * x + all[k + 1] * z + all[k + 2] * vx + all[k + 3] * vz + all[k + 4];
                if (over <= most) continue;
                most = over;
                best = i;
            }
            return best < 0 ? null : rows[best];
        }

        boolean owns(double[] row) {
            for (double[] side : sides) if (side == row) return true;
            double[][] sloped = slopes;
            if (sloped != null) for (double[] slope : sloped) if (slope == row) return true;
            return false;
        }

        private synchronized double[][] slopes() {
            if (slopes != null) return slopes;
            ProofSet whole = place();
            ExactSetShape shape = whole.shape;
            List<double[]> out = new ArrayList<double[]>();
            for (int i = 0; i < shape.angles; i++) {
                double x = shape.px[i];
                double z = shape.pz[i];
                for (int k = 0; k <= shape.count; k++) {
                    boolean fast = k == shape.count;
                    double lead = fast ? 1.0 : shape.leads[k];
                    double far = fast ? whole.supportSpeed(x, z) : whole.support(x, z, lead);
                    double by = fast ? 0.0 : 1.0;
                    double size = Math.max(by, Math.abs(lead) / 10.0);
                    out.add(new double[] {by * x / size, by * z / size, lead * x / size, lead * z / size, (-far - SAME) / size});
                }
            }
            for (double[] edge : seen()) out.add(new double[] {edge[0], edge[1], 0.0, 0.0, -edge[2] - SAME});
            double[] all = new double[5 * out.size()];
            for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, all, 5 * i, 5);
            slopeRows = all;
            slopes = out.toArray(new double[0][]);
            return slopes;
        }

        private List<double[]> seen() {
            Set<double[]> places = Collections.newSetFromMap(new IdentityHashMap<double[], Boolean>());
            for (Move m : moves) {
                if (m.seen == null) return Collections.emptyList();
                places.add(m.seen);
            }
            return ExactWorldsSight.edges(places);
        }

        static void hull(double[] into, double[] from) {
            for (int i = 0; i < into.length; i += 2) {
                into[i] = Math.min(into[i], from[i]);
                into[i + 1] = Math.max(into[i + 1], from[i + 1]);
            }
        }

        double fastest() {
            return Math.hypot(Math.max(-speed[0], speed[1]), Math.max(-speed[2], speed[3])) + 1.0e-6;
        }

        boolean slow(int axis) {
            return step.slow > 0.0 && speed == null && box[4 + 2 * axis] < SLOW && box[5 + 2 * axis] > -SLOW;
        }

        boolean creeps() {
            return speed == null && (mixed ? backs != 0 : step.crept);
        }

        double off(double x, double z, double nextX, double nextZ) {
            double least = FAR;
            for (Move m : moves) least = Math.min(least, m.off(x, z, nextX, nextZ));
            return least;
        }

        Move fitting(double x, double z, double nextX, double nextZ) {
            Move best = moves[0];
            for (Move m : moves) if (m.off(x, z, nextX, nextZ) < best.off(x, z, nextX, nextZ)) best = m;
            return best;
        }

        private String strongest() {
            for (Move m : moves) if (m.step == step) return m.kind();
            return moves[0].kind();
        }

        synchronized Bunch half(int side) {
            if (low == null && mixed) {
                List<Move> first = new ArrayList<Move>();
                List<Move> second = new ArrayList<Move>();
                String kind = strongest();
                for (Move m : moves) (m.kind().equals(kind) ? first : second).add(m);
                low = new Bunch(first);
                high = new Bunch(second);
            }
            if (low == null) {
                double most = -1.0;
                double[] at = null;
                for (int kind = 0; kind < 6; kind++) {
                    double[] mid = new double[moves.length];
                    double least = FAR;
                    double greatest = -FAR;
                    for (int i = 0; i < mid.length; i++) {
                        mid[i] = middle(kind < 2 ? moves[i].place : kind < 4 ? moves[i].after : moves[i].step.next, kind % 2);
                        least = Math.min(least, mid[i]);
                        greatest = Math.max(greatest, mid[i]);
                    }
                    if (greatest - least <= most) continue;
                    most = greatest - least;
                    at = mid;
                }
                Integer[] order = new Integer[moves.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
                final double[] by = at;
                Arrays.sort(order, (a, b) -> Double.compare(by[a], by[b]));
                List<Move> first = new ArrayList<Move>();
                List<Move> second = new ArrayList<Move>();
                for (int i = 0; i < order.length; i++) (2 * i < order.length ? first : second).add(moves[order[i]]);
                low = new Bunch(first);
                high = new Bunch(second);
            }
            return side == 0 ? low : high;
        }

        private static double middle(double[] rows, int axis) {
            double a = Math.max(rows[2 * axis], -1.0e6);
            double b = Math.min(rows[2 * axis + 1], 1.0e6);
            return 0.5 * (a + b);
        }
    }

    static final class Spot {
        final int tick;
        final double y;
        final double vy;
        final boolean ground;
        final int gait;
        final List<ProofNode> tiles = new ArrayList<ProofNode>();
        volatile Edge[] edges;
        Edge liked;
        int likedTo;
        private Edge[] first;
        private Edge[] joined;
        int visits;
        volatile double[][] rows;
        final List<double[]> lines = new CopyOnWriteArrayList<double[]>();
        double[] box;
        boolean slowed;
        String held = "";

        Spot(int tick, double y, double vy, boolean ground, int gait) {
            this.tick = tick;
            this.y = y;
            this.vy = vy;
            this.ground = ground;
            this.gait = gait;
        }

        String key() {
            return slowed ? where() + held + SLOWED : where() + held;
        }

        String where() {
            return key(tick, y, vy, ground, gait);
        }

        static String key(int tick, double y, double vy, boolean ground, int gait) {
            return tick + " " + Double.doubleToLongBits(y) + " " + Double.doubleToLongBits(vy + 0.0) + " " + ground + " " + gait;
        }

        synchronized Edge[] whole() {
            if (joined != null) return joined;
            Edge[] out = new Edge[first.length];
            for (int i = 0; i < out.length; i++) {
                List<Edge> leaves = new ArrayList<Edge>();
                for (Edge e : edges) if (e.under(first[i])) leaves.add(e);
                out[i] = leaves.isEmpty() || leaves.size() == 1 && leaves.get(0) == first[i] ? first[i] : first[i].joined(leaves);
            }
            joined = out;
            return out;
        }

        double[] against(double[] state) {
            double most = LINE;
            double[] best = null;
            for (double[] row : lines) {
                double over = at(row, state);
                if (over <= most) continue;
                most = over;
                best = row;
            }
            if (best != null) return best;
            List<ExactLearnHull.Body> bodies = new ArrayList<ExactLearnHull.Body>();
            for (Edge e : edges) if (!e.closed) bodies.add(new ExactLearnHull.Body(e.all.box, e.all.place, e.cuts, SAME));
            best = ExactLearnHull.against(bodies, state);
            if (best != null && lines.size() < MOST_PLACED) lines.add(best);
            return best;
        }

        boolean owns(double[] row) {
            if (rows != null) for (double[] own : rows) if (own == row) return true;
            return false;
        }

        double[] beyond(double[] state) {
            if (rows == null) reach();
            double most = SURE;
            double[] best = null;
            for (double[] row : rows) {
                double over = at(row, state);
                if (over <= most) continue;
                most = over;
                best = row;
            }
            return best;
        }

        private void reach() {
            double[][] made = new double[SIDES * LEADS.length][];
            for (int i = 0; i < SIDES; i++) {
                double x = StrictMath.cos(2.0 * StrictMath.PI * i / SIDES);
                double z = StrictMath.sin(2.0 * StrictMath.PI * i / SIDES);
                for (int k = 0; k < LEADS.length; k++) {
                    double lead = LEADS[k];
                    double far = -FAR;
                    for (ProofNode n : tiles) far = Math.max(far, lead < FAR ? n.set.support(x, z, lead) : n.set.supportSpeed(x, z));
                    double by = lead < FAR ? 1.0 : 0.0;
                    double fast = lead < FAR ? lead : 1.0;
                    made[i * LEADS.length + k] = new double[] {by * x, by * z, fast * x, fast * z, -far - SAME};
                }
            }
            rows = made;
        }
    }

    static final class Later {
        final List<double[][]> claims = new CopyOnWriteArrayList<double[][]>();
        final Map<Edge, Later> options = new ConcurrentHashMap<Edge, Later>();
        volatile boolean shut;

        Later at(Edge[] way) {
            Later now = this;
            for (Edge e : way) now = now.options.computeIfAbsent(e, k -> new Later());
            return now;
        }

        synchronized boolean add(Edge e, double[][] rows) {
            if (shut) return true;
            if (rows.length == 0) {
                shut = true;
                claims.clear();
                options.clear();
                return true;
            }
            if (rows.length == 1) {
                for (double[][] o : claims) if (o.length == 1 && e.implies(rows[0], o[0])) return true;
                for (int i = claims.size() - 1; i >= 0; i--) if (within(e, rows[0], claims.get(i))) claims.remove(i);
            }
            if (claims.size() < MOST_CLAIMS) {
                claims.add(rows);
                return true;
            }
            int longest = 0;
            for (int i = 1; i < claims.size(); i++) if (claims.get(i).length > claims.get(longest).length) longest = i;
            if (claims.get(longest).length < rows.length) return false;
            claims.remove(longest);
            claims.add(rows);
            return false;
        }

        void rows(List<double[]> into, int deep) {
            for (double[][] claim : claims) Collections.addAll(into, claim);
            if (deep > 0) for (Later l : options.values()) l.rows(into, deep - 1);
        }

        boolean lined() {
            if (!claims.isEmpty()) return true;
            for (Later l : options.values()) if (l.lined()) return true;
            return false;
        }

        private static boolean within(Edge e, double[] row, double[][] other) {
            for (double[] o : other) if (e.implies(o, row)) return true;
            return false;
        }
    }

    private static final class Pick {
        final double[] row;
        final Edge[] option;
        final int group;

        Pick(double[] row, Edge[] option, int group) {
            this.row = row;
            this.option = option;
            this.group = group;
        }
    }

    static class Arc {
        final double under;
        final double over;
        final double had;
        final double towards;
        final double wide;
        final int how;

        Arc(double under, double over, double had, double towards, double wide, int how) {
            this.under = under;
            this.over = over;
            this.had = had;
            this.towards = towards;
            this.wide = wide;
            this.how = how;
        }

        int count() {
            return halves() ? 2 : had > 0.0 ? 2 : 5;
        }

        private boolean halves() {
            return had >= over * (1.0 - 2.0 * ABOUT);
        }

        Arc with(int how) {
            return new Arc(under, over, had, towards, wide, how);
        }

        void put(int t, double[] strongest, double[] least, double[] half, double[] angle) {
            if (halves()) {
                least[t] = had;
                half[t] = 0.5 * wide;
                angle[t] = towards + (how == 0 ? -0.5 : 0.5) * wide;
            } else if (how == (had > 0.0 ? 1 : 4)) {
                strongest[t] = Math.min(strongest[t], Math.max(1.0e-6, under * (1.0 + ABOUT)));
            } else {
                least[t] = over * (1.0 - ABOUT);
                half[t] = had > 0.0 ? wide : 0.25 * Math.PI;
                angle[t] = had > 0.0 ? towards : towards + 0.5 * how * Math.PI;
            }
        }
    }

    static final class Look extends Arc {
        private final double most;
        private final double from;
        private final boolean loses;

        Look(double from, double most, double towards, double wide, boolean loses) {
            super(most, most, from, towards, wide, 0);
            this.loses = loses;
            this.from = from;
            this.most = most;
        }

        @Override
        void put(int t, double[] strongest, double[] least, double[] half, double[] angle) {
            strongest[t] = Math.min(strongest[t], most);
            least[t] = from;
            half[t] = wide;
            angle[t] = towards;
        }

        private static void add(List<Look> out, double size, double towards, double wide, boolean loses) {
            out.add(new Look(size * (1.0 - ABOUT), size * (1.0 + ABOUT), towards, wide, LOST && loses));
        }

        static List<Look> all(double[] look, ExactLandStep step, double speed) {
            double wide = look[1] + AIM;
            double most = step.push / 1.00006;
            if (step.unknown || step.web || wide > WIDEST_LOOK || speed != 0.0 && most > BOOST) return null;
            List<Look> out = new ArrayList<Look>();
            out.add(new Look(0.0, 1.0e-6, 0.0, 0.0, LOST));
            double run = most;
            if (most > BOOST) {
                run = (most - BOOST) / STRAIGHT;
                double aside = run * Math.sqrt(0.5);
                double size = Math.hypot(BOOST + aside, aside);
                double turn = StrictMath.atan2(aside, BOOST + aside);
                add(out, most, look[0], wide, false);
                for (int side = -1; side <= 1; side += 2) add(out, size, look[0] + side * turn, wide, false);
            }
            for (int k = 0; k < 8; k++) {
                double turn = look[0] + 0.25 * k * Math.PI;
                boolean both = k % 2 != 0;
                if (step.crept) {
                    add(out, both ? most : most * Math.sqrt(0.5), turn, wide, true);
                    continue;
                }
                for (double base : new double[] {run, run / SPRINT}) {
                    if (base == run && most > BOOST) continue;
                    add(out, both ? base : STRAIGHT * base, turn, wide, k > 1 && k < 7);
                    add(out, both ? SNEAKING * Math.sqrt(2.0) * base : SNEAKING * base, turn, wide, true);
                    if (!both) {
                        add(out, Math.sqrt(0.5) * base, turn, wide, true);
                    }
                }
            }
            return out;
        }
    }

    static final class Edge {
        final List<Arc> arcs = new ArrayList<Arc>();
        final Later later = new Later();
        final Spot to;
        final Bunch all;
        final List<double[][]> dead = new CopyOnWriteArrayList<double[][]>();
        final List<double[]> cuts = new CopyOnWriteArrayList<double[]>();
        final int[] fixed = new int[CODES];
        final int[] mixtures = new int[CODES + 1];
        Edge parent;
        boolean slowed;
        private volatile double[] speeds;
        volatile boolean closed;
        volatile double[] open;
        final AtomicInteger busy = new AtomicInteger();
        private final double[][] seen = new double[SEEN][];
        private long passes;
        int stuck;
        int turns;
        int known;

        Edge(Spot to, Bunch all) {
            this.to = to;
            this.all = all;
        }

        Edge arc(Arc a, Spot to) {
            Edge e = new Edge(to, all);
            System.arraycopy(fixed, 0, e.fixed, 0, CODES);
            e.parent = this;
            e.slowed = slowed;
            e.arcs.addAll(arcs);
            e.arcs.add(a);
            e.cuts.addAll(cuts);
            e.dead.addAll(dead);
            return e;
        }

        boolean from(Arc next) {
            double[][] now = {{FAR}, {0.0}, {0.0}, {0.0}};
            for (Arc a : arcs) a.put(0, now[0], now[1], now[2], now[3]);
            return next.had == now[1][0] && (next.had == 0.0 || next.wide == now[2][0] && next.towards == now[3][0]);
        }

        boolean allows(double x, double z) {
            double[][] now = {{FAR}, {0.0}, {0.0}, {0.0}};
            for (Arc a : arcs) a.put(0, now[0], now[1], now[2], now[3]);
            double size = Math.hypot(x, z);
            if (size > now[0][0] + SAME) return false;
            if (now[1][0] == 0.0) return true;
            double turn = Math.abs(Math.IEEEremainder(StrictMath.atan2(z, x) - now[3][0], 2.0 * Math.PI));
            return size >= now[1][0] - SAME && turn <= now[2][0] + SAME;
        }

        boolean loses() {
            for (Arc a : arcs) if (a instanceof Look && ((Look) a).loses) return true;
            return false;
        }

        boolean looks() {
            for (Arc a : arcs) if (!(a instanceof Look)) return false;
            return true;
        }

        double strongest() {
            double[] most = {FAR};
            for (Arc a : arcs) a.put(0, most, new double[1], new double[1], new double[1]);
            return most[0];
        }

        Edge heir(Spot to, Bunch all) {
            Edge e = new Edge(to, all);
            e.arcs.addAll(arcs);
            System.arraycopy(fixed, 0, e.fixed, 0, CODES);
            System.arraycopy(mixtures, 0, e.mixtures, 0, CODES + 1);
            e.parent = this;
            e.slowed = slowed;
            e.closed = closed;
            e.open = open;
            e.dead.addAll(dead);
            for (double[] row : cuts) {
                if (e.least(row) > SURE) e.closed = true;
                e.cuts.add(row);
            }
            return e;
        }

        boolean under(Edge root) {
            for (Edge e = this; e != null; e = e.parent) if (e == root) return true;
            return false;
        }

        Edge joined(List<Edge> leaves) {
            Edge out = heir(to, all);
            out.closed = true;
            List<ExactLearnHull.Body> bodies = new ArrayList<ExactLearnHull.Body>();
            Set<double[]> rows = Collections.newSetFromMap(new IdentityHashMap<double[], Boolean>());
            for (Edge e : leaves) {
                if (e.closed) continue;
                out.closed = false;
                bodies.add(new ExactLearnHull.Body(e.all.box, e.all.place, e.cuts, SAME));
                rows.addAll(e.cuts);
            }
            if (out.closed) return out;
            for (double[] row : rows) {
                double most = -FAR;
                for (ExactLearnHull.Body b : bodies) most = Math.max(most, b.furthest(row));
                if (most == -FAR) continue;
                double[] wide = {row[0], row[1], row[2], row[3], -most - SAME};
                if (least(wide) + LINE < 0.0 && -least(new double[] {-wide[0], -wide[1], -wide[2], -wide[3], -wide[4]}) > LINE) out.cut(wide);
            }
            return out;
        }

        void parts(Set<Bunch> cut, boolean[] cases, Bunch b, List<Edge> into) {
            if (b.moves.length > 1 && cut.contains(b)) {
                parts(cut, cases, b.half(0), into);
                parts(cut, cases, b.half(1), into);
                return;
            }
            parts(cases, 0, b, fixed.clone(), into);
        }

        private void parts(boolean[] cases, int at, Bunch b, int[] now, List<Edge> into) {
            if (at == CODES) {
                Edge e = new Edge(to, b);
                System.arraycopy(now, 0, e.fixed, 0, CODES);
                e.parent = this;
                e.slowed = slowed;
                e.arcs.addAll(arcs);
                e.cuts.addAll(cuts);
                e.dead.addAll(dead);
                into.add(e);
                return;
            }
            if (!cases[at] || now[at] != OPEN || at >= 6 && now[at - 4] == RESTS) {
                parts(cases, at + 1, b, now, into);
                return;
            }
            for (int how : at < 2 ? TURNS : at < 4 ? STOPS : at < 6 ? SLIDES : now[at - 4] == KEEPS ? TURNS : GOES) {
                int[] next = now.clone();
                next[at] = how;
                parts(cases, at + 1, b, next, into);
            }
        }

        int rank() {
            return to == null ? 0 : !ORDERED ? 1 : all.creeps() && !all.mixed ? 3 : all.speed != null ? 2 : 1;
        }

        boolean within(Set<Edge> some) {
            for (Edge e = this; e != null; e = e.parent) if (some.contains(e)) return true;
            return false;
        }

        private double boxed(double[] row) {
            double sum = row[4];
            for (int i = 0; i < 4; i++) sum += Math.min(row[i] * all.box[2 * i], row[i] * all.box[2 * i + 1]);
            return sum;
        }

        double least(double[] row) {
            double sum = boxed(row);
            return SHARP && sum <= 0.0 && all.moves.length > 0 ? Math.max(sum, all.least(row)) : sum;
        }

        private double[][] limits() {
            List<double[]> out = new ArrayList<double[]>(cuts);
            ExactLandStep step = all.step;
            if (step != null && all.speed == null && !step.unknown && !step.web && !all.creeps() && !(step.clamp < FAR)) for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis) || step.keep[axis] != 1.0) continue;
                double room = step.push + (all.slow(axis) ? SLOW : 0.0) + 1.0e-6;
                double low = Math.max(all.next[2 * axis], all.after[2 * axis]) - room;
                double high = Math.min(all.next[2 * axis + 1], all.after[2 * axis + 1]) + room;
                if (high < FAR) out.add(slab(axis, 1.0, high));
                if (low > -FAR) out.add(slab(axis, -1.0, -low));
            }
            return out.toArray(new double[0][]);
        }

        private static double[] slab(int axis, double sign, double most) {
            double[] row = new double[5];
            row[axis] = sign;
            row[2 + axis] = sign;
            row[4] = -most;
            return row;
        }

        List<double[]> sharpest(List<double[]> all) {
            List<double[]> rows = new ArrayList<double[]>();
            double[][] limits = NARROW ? limits() : new double[0][];
            for (double[] row : all) if (!misses(row, limits)) rows.add(row);
            for (int i = rows.size() - 1; i >= 0 && NARROW && rows.size() > 1; i--) {
                boolean held = false;
                double alone = least(rows.get(i));
                for (int k = 0; k < rows.size() && !held; k++) held = k != i && reaches(rows.get(i), alone, rows.get(k), -1.0);
                if (held) rows.remove(i);
            }
            return rows;
        }

        boolean misses(double[] row, double[][] limits) {
            double alone = least(row);
            if (alone > 0.0) return true;
            if (!NARROW) return false;
            for (double[] limit : limits) if (reaches(row, alone, limit, 1.0)) return true;
            return false;
        }

        void passed(double[] state) {
            if (SEEN > 0) seen[(int) (passes++ % SEEN)] = state;
        }

        private boolean stays(double[] row, double[] other, double sign) {
            for (double[] state : seen) if (state != null && at(row, state) <= 0.0 && sign * at(other, state) <= 0.0) return true;
            return false;
        }

        private static boolean peaks(double x0, double v0, double x1, double v1, double x2, double v2, double x3, double v3) {
            double left = (v1 - v0) / (x1 - x0);
            if (x3 == FAR) return v1 + left * (x2 - x1) > 0.0;
            double right = (v3 - v2) / (x3 - x2);
            if (left <= right) return Math.max(v1, v2) > 0.0;
            double x = Math.max(x1, Math.min(x2, (v2 - v1 + left * x1 - right * x2) / (left - right)));
            return v1 + left * (x - x1) > 0.0;
        }

        private boolean reaches(double[] row, double alone, double[] other, double sign) {
            if (SEEN > 0 && stays(row, other, sign)) return false;
            double at = 0.0;
            double most = -FAR;
            double[] values = new double[SHARES.length];
            for (int i = 0; i < values.length; i++) {
                double value = least(plus(row, other, sign * SHARES[i]));
                if (value > 0.0) return true;
                values[i] = value;
                if (value <= most) continue;
                most = value;
                at = SHARES[i];
            }
            if (PEAKS && alone > -FAR && values[0] > -FAR && values[1] > -FAR && values[2] > -FAR
                    && !peaks(0.0, alone, SHARES[0], values[0], SHARES[1], values[1], SHARES[2], values[2])
                    && (values[0] < values[1] || (values[1] - values[0]) / (SHARES[0] - SHARES[1]) * SHARES[0] + values[0] <= 0.0)
                    && !peaks(SHARES[0], values[0], SHARES[1], values[1], SHARES[2], values[2], FAR, 0.0)
                    && (values[2] < values[1] || values[2] + (values[2] - values[1]) / (SHARES[2] - SHARES[1]) * SHARES[2] <= 0.0)) return false;
            for (double wide = 2.0; wide > 1.1; wide = Math.sqrt(wide)) {
                double here = at;
                for (int side = 0; side < 2; side++) {
                    double share = side == 0 ? here / wide : here * wide;
                    double value = least(plus(row, other, sign * share));
                    if (value > 0.0) return true;
                    if (value <= most) continue;
                    most = value;
                    at = share;
                }
            }
            return false;
        }

        private static double[] plus(double[] a, double[] b, double share) {
            double[] out = new double[5];
            for (int i = 0; i < 5; i++) out[i] = a[i] + share * b[i];
            return out;
        }

        double share(double[] row) {
            double wide = 0.0;
            for (int i = 0; i < 4; i++) wide += Math.abs(row[i]) * (all.box[2 * i + 1] - all.box[2 * i]);
            return (boxed(row) + wide) / Math.max(1.0e-12, wide);
        }

        boolean implies(double[] a, double[] b) {
            double[] rest = new double[5];
            for (int i = 0; i < 5; i++) rest[i] = b[i] - a[i];
            return boxed(rest) >= 0.0;
        }

        double speed(int side) {
            if (!TIGHT) return side % 2 == 0 ? -FAR : FAR;
            double[] now = speeds;
            if (now == null || now[4] != cuts.size()) {
                now = new double[] {-FAR, FAR, -FAR, FAR, cuts.size()};
                for (int i = 0; i < 4; i++) {
                    double[] aim = new double[4];
                    aim[2 + i / 2] = i % 2 == 0 ? -1.0 : 1.0;
                    for (double[] row : cuts) {
                        double most = most(aim, new double[] {row[0], row[1], row[2], row[3], row[4] - SURE}) + SAME;
                        now[i] = i % 2 == 0 ? Math.max(now[i], -most) : Math.min(now[i], most);
                    }
                }
                speeds = now;
            }
            return now[side];
        }

        synchronized void cut(double[] row) {
            speeds = null;
            for (double[] o : cuts) if (implies(row, o)) return;
            for (int i = cuts.size() - 1; i >= 0; i--) if (implies(cuts.get(i), row)) cuts.remove(i);
            cuts.add(row);
            speeds = null;
        }

        double most(double[] aim, double[] row) {
            double value = 0.0;
            double over = row[4];
            double[] loss = new double[4];
            double[] gain = new double[4];
            for (int i = 0; i < 4; i++) {
                double low = all.box[2 * i];
                double high = all.box[2 * i + 1];
                double here = aim[i] > 0.0 || aim[i] == 0.0 && row[i] < 0.0 ? high : low;
                double there = here == high ? low : high;
                value += aim[i] * here;
                over += row[i] * here;
                loss[i] = aim[i] * (here - there);
                gain[i] = row[i] * (here - there);
            }
            while (over > 0.0) {
                int best = -1;
                for (int i = 0; i < 4; i++) if (gain[i] > 0.0 && (best < 0 || loss[i] * gain[best] < loss[best] * gain[i])) best = i;
                if (best < 0) return Double.NEGATIVE_INFINITY;
                double part = Math.min(1.0, over / gain[best]);
                value -= part * loss[best];
                over -= part * gain[best];
                gain[best] = 0.0;
                if (part < 1.0) break;
            }
            return value;
        }
    }

    static final class Reason {
        final int tick;
        final double[] row;
        int first;
        boolean[] blind;
        final List<Reason> parts = new ArrayList<Reason>();
        Edge[] option;

        boolean options() {
            for (Reason part : parts) if (part.option == null) return false;
            return row == null && !parts.isEmpty();
        }

        Reason(int tick, double[] row) {
            this.tick = tick;
            this.row = row;
            first = tick;
        }

        Reason split(int tick) {
            Reason out = new Reason(tick, null);
            parts.add(out);
            return out;
        }

        List<List<double[]>> claims(Edge e, int t) {
            return claims(e, t, new IdentityHashMap<Reason, List<List<double[]>>>());
        }

        private List<List<double[]>> claims(Edge e, int t, Map<Reason, List<List<double[]>>> read) {
            List<List<double[]>> had = read.get(this);
            if (had != null) return had;
            List<List<double[]>> out = new ArrayList<List<double[]>>();
            if (row != null) {
                List<double[]> own = new ArrayList<double[]>();
                if (blind != null && blind[t]) own.add(nothing(t));
                else if (e.least(Arrays.copyOfRange(row, 5 * t, 5 * t + 5)) <= 0.0) own.add(row);
                out.add(own);
            } else if (tick < t) {
                Set<List<double[]>> all = Collections.newSetFromMap(new IdentityHashMap<List<double[]>, Boolean>());
                for (Reason part : parts) for (List<double[]> claim : part.claims(e, t, read)) if (all.add(claim)) out.add(claim);
            } else if (parts.size() == 1) {
                out = parts.get(0).claims(e, t, read);
            } else {
                List<double[]> all = new ArrayList<double[]>();
                Set<double[]> rows = Collections.newSetFromMap(new IdentityHashMap<double[], Boolean>());
                for (Reason part : parts) for (double[] r : shortest(part.claims(e, t, read))) if (rows.add(r)) all.add(r);
                out.add(all);
            }
            read.put(this, out);
            return out;
        }

        double[] told() {
            if (blind == null) return row;
            double[] out = row.clone();
            for (int t = 0; t < blind.length; t++) if (blind[t]) System.arraycopy(nothing(t), 5 * t, out, 5 * t, 5);
            return out;
        }

        private static double[] nothing(int t) {
            double[] out = new double[5 * t + 5];
            out[5 * t + 4] = -1.0;
            return out;
        }

        Reason before(int t, double[] box) {
            if (row != null) {
                double most = row[5 * t + 4];
                for (int i = 0; i < 4; i++) most += Math.max(row[5 * t + i] * box[2 * i], row[5 * t + i] * box[2 * i + 1]);
                most = Math.max(0.0, most) + SAME;
                double[] cut = Arrays.copyOf(row, 5 * t);
                for (int k = 0; k < t; k++) cut[5 * k + 4] -= most;
                Reason out = new Reason(tick, cut);
                out.blind = blind;
                return out;
            }
            Reason out = new Reason(tick, null);
            out.first = first;
            for (Reason part : parts) {
                Reason less = part.before(t, box);
                if (less == null) {
                    if (first < t) return null;
                    continue;
                }
                out.parts.add(less);
                if (first >= t) return out;
            }
            return out.parts.isEmpty() ? null : out;
        }

        boolean holds(double[] start) {
            if (row != null) return (start == null ? row[4] - ExactStart.top.most(-row[0], -row[1], -row[2], -row[3]) : at(Arrays.copyOf(row, 5), start)) > 2.0 * SURE;
            for (Reason part : parts) if (!part.holds(start)) return false;
            return true;
        }

        static List<double[]> shortest(List<List<double[]>> claims) {
            List<double[]> best = claims.get(0);
            for (List<double[]> claim : claims) if (claim.size() < best.size()) best = claim;
            return best;
        }
    }

    final ExactCase problem;
    final ProofRules rules;
    final ProofTrail trail;
    final List<List<ProofSearch.Entry>> layers;
    final double[] goal;
    final ExactChainSolver solver;
    private final Edge[] path;
    final Bunch[] part;
    final int[] rests;
    private final int[] signs;
    private final int[] slides;
    private final int[] pulls;
    private final int[] moving;
    private final double[] strongest;
    private final boolean[] tired;
    private final double[] least;
    private final double[] angle;
    private final double[] half;
    private final List<List<double[]>> used = new ArrayList<List<double[]>>();
    private static final int HALVES = 0;
    private static final int SIGN = 1;
    private static final int REST = 2;
    private static final int SLIDE = 3;
    private static final int PULL = 4;
    private static final int MOVING = 5;
    private static final int STRENGTH = 6;
    private static final boolean ABSORBS = !"false".equals(System.getProperty("pkc.learn.absorbs"));
    private static final boolean MIXED_FIRST = !"false".equals(System.getProperty("pkc.learn.mixedFirst"));
    static final String[] KINDS = {" half ", " sign ", " rest ", " slide ", " pull ", " moving ", " push "};
    private final List<Split> levels = new ArrayList<Split>();
    private BitSet blame = new BitSet();
    private static final boolean REFINE = !"false".equals(System.getProperty("pkc.learn.refine"));
    private final Set<Bunch> cut = Collections.newSetFromMap(new IdentityHashMap<Bunch, Boolean>());
    private static final boolean CASES = Boolean.getBoolean("pkc.learn.cases");
    private final Set<Integer> cutCases = new HashSet<Integer>();
    private final Set<Integer> between = new HashSet<Integer>();
    private final Set<Integer> turns = new HashSet<Integer>();
    private static final int MIXTURES = Integer.getInteger("pkc.learn.mixtures", 12);
    private final double[][] states;
    private static final Bunch NEW = new Bunch();
    private static final String SLOWED = " slowed";
    private static final boolean HELD = !"false".equals(System.getProperty("pkc.learn.held"));
    private static final double NEAR_WALL = 1.0e-6;
    private static final double SAME_LINE = 1.0e-9;
    private static final boolean ARCS = !"false".equals(System.getProperty("pkc.learn.arcs"));
    private final Map<Integer, Arc> cutArcs = new HashMap<Integer, Arc>();
    private final Map<Integer, Arc> betweenArcs = new HashMap<Integer, Arc>();
    ExactLearn older;
    ExactLearn below;
    private long seeds;
    private long seedShut;
    private long lateAsked;
    private long lates;
    private long lateTicks;
    private int seedPlaces;
    private int seedMet;
    private int seedWanted;
    private long strange;
    private String strangest = "";
    private long seedPrograms;
    private double seedSeconds;
    private int seedTick = -1;
    private long heirs;
    private long lent;
    private long vain;
    private List<double[]> arriving;
    private long placed;
    private long turned;
    private long joinedUp;
    Order order;
    private long parted;
    private static final boolean TOGETHER = !"false".equals(System.getProperty("pkc.learn.together"));
    private static final int PATIENCE = Integer.getInteger("pkc.learn.patience", 300);
    private boolean together;
    private boolean stills;
    private long restarts;
    private static final boolean KNOWN = !"false".equals(System.getProperty("pkc.learn.known"));
    private static final boolean ACTIVE = "true".equals(System.getProperty("pkc.learn.active"));
    private static final int MOST_KNOWN = 60000;
    private final Map<String, Integer> names = new HashMap<String, Integer>();
    private final Map<Bunch, Integer> halved = new IdentityHashMap<Bunch, Integer>();
    private final Map<Integer, List<Known>> known = new HashMap<Integer, List<Known>>();
    private final Map<Integer, Double> active = new HashMap<Integer, Double>();
    private static final boolean MIXED = !"false".equals(System.getProperty("pkc.learn.mixed"));
    private static final int MOST_CLAIMS = Integer.getInteger("pkc.learn.claims", 400);
    private static final int TAIL = Integer.getInteger("pkc.learn.tail", 0);
    private static final int LOOSE = Integer.getInteger("pkc.learn.loose", 0);
    private static final double MARGIN = Double.parseDouble(System.getProperty("pkc.learn.margin", "0"));
    private static final int PATIENT = Integer.getInteger("pkc.learn.patient", 60);
    private static final double DEEP = Double.parseDouble(System.getProperty("pkc.learn.deep", "0.0"));
    private int groups;
    private long mixed;
    private int knows;
    private int halves;
    private int facts;
    private double weight = 1.0;
    private long reused;
    private int jump;
    private long jumps;
    private long refined;
    private static final boolean BENT = !"false".equals(System.getProperty("pkc.learn.bent"));
    private static final double THINNEST = 1.0e-6;
    private static final boolean HULL = !"false".equals(System.getProperty("pkc.learn.hull"));
    private static final boolean ORDERED = !"false".equals(System.getProperty("pkc.learn.ordered"));
    private long eases;
    private long sloped;
    private long strangers;
    private long skipped;
    private final List<double[]> picks = new ArrayList<double[]>();
    private int pickedAt;
    private int budget;
    final Map<String, Spot> spots;
    final ExactLearn chief;
    private double wave;
    private double miss;
    final double[] misses;
    final long[] shots;
    final long[] blames;
    private double spare = FAR;
    private int leapTo = -1;
    private int left = Integer.MAX_VALUE;
    private int landings;
    private int unlanded;
    private final Map<Edge, List<Split>> remembered = new IdentityHashMap<Edge, List<Split>>();
    private boolean prefix;
    private boolean replays;
    private boolean moved;
    private List<Split> witness = new ArrayList<Split>();
    private long checked;
    private long leaps;
    Spot start;
    private Spot origin;
    private int base;
    private int off;
    int tail = TAIL;
    int loose = LOOSE;
    private double[] point;
    private double[] firm = new double[0];
    private int firmTo;
    private double[] ready;
    private int readyFrom;
    private boolean apart;
    private long endings;
    private long ended;
    private long quicks;
    private long quickly;
    private long most = Long.MAX_VALUE;
    int share = Integer.getInteger("pkc.learn.share", 0);
    final long[] splits = new long[7];
    long settled;
    long shut;
    long programs;
    long tests;
    long refused;
    long covered;
    long visits;
    long expanded;
    long rounds;
    long merged;
    long single;
    long closed;
    long lost;
    long failed;
    long turnedBack;
    int deepest;
    private int reached;
    private long stay;
    private long rolls;
    private boolean restart;
    int widest;
    boolean unsure;
    boolean seeks = SEEKS;
    boolean upright = Boolean.getBoolean("pkc.learn.upright");
    int skip = SKIP;
    private final int width;
    long deadline;
    BooleanSupplier stop;
    Consumer<String> say;
    Judge judge;
    Lander lander;
    double margin;
    Random dice;
    List<FastPlayer> guide;
    ExactLandWay found;
    private long told;

    ExactLearn(ExactCase problem, ProofTrail trail, List<List<ProofSearch.Entry>> layers) {
        this(problem, trail, layers, null);
    }

    ExactLearn(ExactLearn chief) {
        this(chief.problem, chief.trail, chief.layers, chief);
    }

    private ExactLearn(ExactCase problem, ProofTrail trail, List<List<ProofSearch.Entry>> layers, ExactLearn chief) {
        this.chief = chief == null ? this : chief;
        spots = chief == null ? new HashMap<String, Spot>() : chief.spots;
        this.problem = problem;
        this.trail = trail;
        this.layers = layers;
        rules = problem.rules();
        rules.horizon = problem.horizon;
        rules.liquids = problem.liquids;
        width = problem.modes == null ? 0 : problem.modes.stamp();
        ProofSearch.Goal g = problem.goal;
        goal = new double[] {g.minX, g.maxX, g.minZ, g.maxZ};
        solver = new ExactChainSolver(problem.horizon + 3);
        path = new Edge[problem.horizon + 1];
        part = new Bunch[problem.horizon + 1];
        rests = new int[2 * problem.horizon + 2];
        states = new double[problem.horizon + 2][];
        signs = new int[2 * problem.horizon + 2];
        slides = new int[2 * problem.horizon + 2];
        pulls = new int[2 * problem.horizon + 2];
        moving = new int[2 * problem.horizon + 2];
        strongest = new double[problem.horizon + 1];
        tired = new boolean[problem.horizon + 1];
        least = new double[problem.horizon + 1];
        angle = new double[problem.horizon + 1];
        misses = new double[problem.horizon + 1];
        shots = new long[problem.horizon + 1];
        blames = new long[7 * problem.horizon + 7];
        Arrays.fill(misses, FAR);
        half = new double[problem.horizon + 1];
        plain();
        for (int t = 0; t <= problem.horizon + 1; t++) used.add(new ArrayList<double[]>());
        if (chief != null) {
            start = chief.start;
            home();
            seeks = chief.seeks;
            upright = chief.upright;
            tail = chief.tail;
            loose = chief.loose;
            skip = chief.skip;
            return;
        }
        ProofNode first = problem.first(rules, false, false, ExactSetShape.USUAL);
        start = new Spot(0, first.y, first.vy, first.ground, first.gait);
        start.tiles.add(first);
        if (wideStart) start.box = box(first.set);
        home();
    }

    boolean refused(int end) {
        return end == DEAD && sound() && !seeks && margin == 0.0;
    }

    boolean sound() {
        return failed == 0 && !unsure;
    }

    private static int walked(int gait) {
        return gait & ~(flat ? ProofNode.BRANCHES | ProofNode.FLAGS : ProofNode.BRANCHES);
    }

    private int shape(int gait) {
        int kept = flat ? ProofNode.LOW : ProofNode.SHAPE;
        return gait & (ProofRuleStep.strolled(gait) ? kept & ~ProofNode.SLOW : kept);
    }

    private Spot slowed(Spot s) {
        synchronized (spots) {
            return copied(s);
        }
    }

    private Spot copied(Spot s) {
        if (s.slowed) return s;
        Spot out = spots.get(s.key() + SLOWED);
        if (out != null) return out;
        out = new Spot(s.tick, s.y, s.vy, s.ground, s.gait);
        out.tiles.addAll(s.tiles);
        out.box = s.box;
        out.held = s.held;
        out.slowed = true;
        spots.put(out.key(), out);
        return out;
    }

    private Spot spot(ProofNode n) {
        int gait = walked(n.gait);
        String key = Spot.key(n.tick, n.y, n.vy, n.ground, gait);
        Spot s = spots.get(key);
        if (s != null || spots.containsKey(key)) return s;
        Map<String, ProofNode> tiles = new LinkedHashMap<String, ProofNode>();
        if (n.tick < layers.size()) {
            for (ProofSearch.Entry e : layers.get(n.tick)) {
                ProofNode m = e.node;
                if (!e.alive || m.ground != n.ground || (shape(m.gait) & ~gait) != 0 || (e.shape == null ? m.vy != n.vy || n.y < e.low - HEIGHT || n.y > e.high + HEIGHT : !e.shape.holds(n.y, n.vy, HEIGHT))) continue;
                ProofTiles.Tile o = rules.tile(m);
                String at = o.x0 + " " + o.x1 + " " + o.z0 + " " + o.z1;
                ProofNode same = tiles.get(at);
                if (same == null) tiles.put(at, new ProofNode(n.tick, n.y, n.vy, n.ground, m.cellX, m.cellZ, gait, m.set.copy(), o));
                else same.set.join(m.set);
            }
        }
        if (!tiles.isEmpty()) {
            s = new Spot(n.tick, n.y, n.vy, n.ground, gait);
            s.tiles.addAll(tiles.values());
            s.box = new double[] {FAR, -FAR, FAR, -FAR, FAR, -FAR, FAR, -FAR};
            for (ProofNode m : s.tiles) Bunch.hull(s.box, box(m.set));
        }
        spots.put(key, s);
        return s;
    }

    private Spot held(Spot s, ProofNode arrives, ExactLandStep step) {
        if (s == null || !HELD || step.unknown || step.free(0) && step.free(1)) return s;
        StringBuilder lines = new StringBuilder();
        List<ProofNode> kept = new ArrayList<ProofNode>(s.tiles);
        for (int axis = 0; axis < 2; axis++) {
            if (step.free(axis)) continue;
            double stop = step.stop[axis];
            boolean up = Math.abs(step.next[2 * axis] - stop) < NEAR_WALL;
            boolean down = Math.abs(step.next[2 * axis + 1] - stop) < NEAR_WALL;
            if (up == down || behind(rules.tile(arrives), axis, stop, up)) continue;
            int before = kept.size();
            for (int i = kept.size() - 1; i >= 0; i--) if (behind(rules.tile(kept.get(i)), axis, stop, up)) kept.remove(i);
            if (kept.size() < before) lines.append(" held ").append(axis).append(up).append(Double.doubleToLongBits(stop));
        }
        if (lines.length() == 0) return s;
        if (kept.isEmpty()) return null;
        String key = s.where() + lines;
        Spot out = spots.get(key);
        if (out != null) return out;
        out = new Spot(s.tick, s.y, s.vy, s.ground, s.gait);
        out.tiles.addAll(kept);
        out.box = new double[] {FAR, -FAR, FAR, -FAR, FAR, -FAR, FAR, -FAR};
        for (ProofNode m : kept) Bunch.hull(out.box, box(m.set));
        out.held = lines.toString();
        spots.put(key, out);
        return out;
    }

    private ProofNode pressedFrom;
    private ProofNode pressedNode;
    private double[] pressedPlace;

    private static boolean behind(ProofTiles.Tile tile, int axis, double stop, boolean up) {
        double low = axis == 0 ? tile.x0 : tile.z0;
        double high = axis == 0 ? tile.x1 : tile.z1;
        return up ? low >= stop - SAME_LINE : high <= stop + SAME_LINE;
    }

    private static boolean touches(ExactLandStep step, double[] box) {
        return step.free(0) && box[1] - box[0] < LINE || step.free(1) && box[3] - box[2] < LINE;
    }

    private static double[] box(ProofSet s) {
        return new double[] {-s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0),
                -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1)};
    }

    private ProofNode pressed(ProofNode n) {
        double[] place = rules.pressing();
        if (place == null) return n;
        if (pressedFrom != n || pressedPlace != place) {
            ProofSet part = n.set.cutPlaces(place);
            pressedNode = part == null || part.empty() ? n : n.with(part);
            pressedFrom = n;
            pressedPlace = place;
        }
        return pressedNode;
    }

    void expand(Spot s) {
        expanded++;
        final Map<String, List<Move>> kinds = new LinkedHashMap<String, List<Move>>();
        final Map<String, Spot> targets = new HashMap<String, Spot>();
        for (ProofNode n : s.tiles) {
            ProofNode from = new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, ExactLandSet.of(n.set), n.tile);
            final double[] box = box(n.set);
            final ProofTiles.Tile tile = rules.tile(n);
            for (final int mode : rules.modesOf(n)) {
                rules.enter(n, mode);
                rules.step(from, next -> {
                    if (next.set == null || next.set.empty()) return;
                    ProofSet plain = ExactLandSet.inner(next.set);
                    ProofNode bare = ExactLandWay.unwrapped(next);
                    ExactLandStep step = ExactLandSet.step(next.set);
                    ProofNode at = pressed(n);
                    double[] room = at == n ? box : box(at.set);
                    double[] speed = null;
                    ExactLandStep webbed = step != null && step.web ? step : null;
                    if (step == null || step.unknown) {
                        step = ExactLandWay.step(rules, from, bare);
                        if (step.unknown) {
                            double[] all = box(plain);
                            speed = new double[] {all[4], all[5], all[6], all[7]};
                            if (seeks && (THIN & 16) != 0) return;
                        }
                    }
                    if (seeks && upright && n.ground && Math.abs(step.push - SNEAKS) < 1.0e-4) return;
                    if (seeks && (THIN & 1) != 0 && touches(step, box(plain))) return;
                    if (problem.goal.possible(bare, next.y, next.y)) {
                        Move m = new Move(at, room, tile, bare, step, goal, speed, seeks && (THIN & 8) != 0 ? INNER : INSIDE);
                        m.mode = mode;
                        m.seen = rules.pressing();
                        m.webbed = webbed;
                        kinds.computeIfAbsent("goal " + m.group(), k -> new ArrayList<Move>()).add(m);
                    }
                    if (next.tick >= problem.horizon || trail.within(next.tick, next.y, next.y, next.vy, next.vy, next.ground, plain, next.tile) == null) return;
                    Spot to = held(spot(bare), bare, step);
                    if (to == null) return;
                    Move m = new Move(at, room, tile, bare, step, null, speed, seeks && (THIN & 8) != 0 ? INNER : INSIDE);
                    m.mode = mode;
                    m.seen = rules.pressing();
                    m.webbed = webbed;
                    String key = to.key() + " " + next.y + " " + next.vy + " " + next.ground + " " + (m.joins() ? "" : walked(next.gait)) + " " + m.group();
                    targets.put(key, to);
                    kinds.computeIfAbsent(key, k -> new ArrayList<Move>()).add(m);
                });
            }
        }
        List<Edge> out = new ArrayList<Edge>();
        Edge[] before = before(s);
        for (Map.Entry<String, List<Move>> e : kinds.entrySet()) for (List<Move> near : together(e.getValue())) {
            Spot to = targets.get(e.getKey());
            for (Map.Entry<Bunch, List<Move>> part : parts(before, to, near).entrySet()) {
                Bunch all = new Bunch(part.getValue());
                if (part.getKey() == NEW) out.addAll(looking(new Edge(to, all)));
                else for (Edge old : before) if (old.all == part.getKey()) out.add(old.heir(old.to != null && old.to.slowed ? slowed(to) : to, all));
            }
        }
        out.sort((a, b) -> Integer.compare(a.rank(), b.rank()));
        for (Edge e : out) e.slowed = s.slowed;
        s.first = out.toArray(new Edge[0]);
        s.edges = s.first;
    }

    private List<Edge> looking(Edge e) {
        double[] look = null;
        if (LOOKS && rules.modes != null) for (Move m : e.all.moves) {
            double[] own = rules.modes.look(m.from, m.from.set, m.mode, m.seen);
            if (own == null) return Collections.singletonList(e);
            look = look == null ? own : wider(look, own);
        }
        if (look == null) return Collections.singletonList(e);
        Map<String, Look> all = new LinkedHashMap<String, Look>();
        for (Move m : e.all.moves) {
            List<Look> own = Look.all(look, m.step, rules.constants.speed + rules.constants.slowness);
            if (own == null) return Collections.singletonList(e);
            for (Look one : own) all.put(one.most + " " + one.towards + " " + one.loses, one);
        }
        List<Edge> out = new ArrayList<Edge>();
        for (Look own : all.values()) out.add(e.arc(own, e.to != null && e.all.speed == null && (own.loses || walks(e.all, own.most)) ? slowed(e.to) : e.to));
        return out;
    }

    private static double[] wider(double[] a, double[] b) {
        double turn = Math.IEEEremainder(b[0] - a[0], 2.0 * Math.PI);
        double low = Math.min(-a[1], turn - b[1]);
        double high = Math.max(a[1], turn + b[1]);
        return new double[] {a[0] + 0.5 * (low + high), 0.5 * (high - low)};
    }

    private Edge[] before(Spot s) {
        for (ExactLearn l = older; l != null; l = l.older) {
            if (l.width != width || l.seeks != seeks || l.unsure || l.failed > 0 && l.judge == null) continue;
            Spot had = l.spots.get(s.key());
            if (had != null && had.edges != null) return WHOLE && had.first != null ? had.whole() : had.edges;
        }
        if (s.slowed) {
            Spot any = spots.get(s.where());
            if (any != null) return any.edges;
        }
        return null;
    }

    private Map<Bunch, List<Move>> parts(Edge[] before, Spot to, List<Move> moves) {
        Map<Bunch, List<Move>> out = new IdentityHashMap<Bunch, List<Move>>();
        for (Move m : moves) {
            Bunch in = before == null ? NEW : within(before, to, m);
            if (in != NEW) heirs++;
            out.computeIfAbsent(in, k -> new ArrayList<Move>()).add(m);
        }
        return out;
    }

    private static Bunch within(Edge[] before, Spot to, Move m) {
        Bunch only = null;
        boolean many = false;
        String kind = m.kind();
        String group = m.group();
        for (Edge e : before) {
            if (e.all == only || !arrives(e.to, to)) continue;
            boolean same = e.all.moves[0].group().equals(group) && (to == null || e.to.gait == to.gait);
            for (Move o : e.all.moves) {
                if (same && o.kind().equals(kind) && o.contains(m)) return e.all;
                if (!o.maybe(m)) continue;
                many |= !same || only != null && only != e.all;
                only = e.all;
            }
        }
        return only == null || many || m.loose() ? NEW : only;
    }

    private static boolean arrives(Spot a, Spot b) {
        if (a == null || b == null) return a == b;
        return a.y == b.y && a.vy == b.vy && a.ground == b.ground;
    }

    private static List<List<Move>> together(List<Move> all) {
        List<List<Move>> out = new ArrayList<List<Move>>();
        for (Move m : all) {
            List<Move> mine = new ArrayList<Move>();
            mine.add(m);
            for (int i = out.size() - 1; i >= 0; i--) {
                boolean near = false;
                for (Move o : out.get(i)) near |= o.beside(m);
                if (near) mine.addAll(out.remove(i));
            }
            out.add(mine);
        }
        return out;
    }

    private void load(int length) {
        ready = null;
        begin(length - off + (arriving == null ? 0 : 1));
        for (int t = base; t < length; t++) fill(t, part[t]);
        if (arriving != null) {
            solver.push[length - off] = REST_PUSH;
            for (double[] row : arriving) solver.cut(length - off, row, 0, -row[4]);
        }
        for (int t = base; t < length; t++) for (double[] cut : used.get(t)) if (!eased(t, cut)) solver.cut(t - off, cut, 0, -cut[4], cut.length > 5 ? cut[5] : 1.0);
        for (double[] pick : picks) solver.cut(pickedAt - off, pick, 0, -pick[4], pick.length > 5 ? pick[5] : 1.0);
    }

    private void owners(int length) {
        for (int t = base; t < length; t++) for (double[] cut : used.get(t)) {
            if (part[t].owns(cut) || origin != null && origin.owns(cut) || path[t].cuts.contains(cut)) continue;
            boolean above = false;
            for (Split s : levels) above |= s.kind == HALVES && s.index == t && s.whole.owns(cut);
            if (!above) strangers++;
        }
    }

    private boolean none(int length) {
        if (tail <= 0 || base > 0) return solve(length);
        if (quick(length)) return false;
        if (ending(length)) return true;
        if (solve(length)) return true;
        firm(0, length);
        return false;
    }

    private void firm(int from, int length) {
        if (firm.length < 4 * length) firm = Arrays.copyOf(firm, 4 * length + 64);
        for (int t = from; t < length; t++) System.arraycopy(state(t), 0, firm, 4 * t, 4);
        firmTo = length;
    }

    private boolean quick(int length) {
        int from = Math.min(length - tail, firmTo - 1);
        if (wideStart || from < 1 || length - from > 2 * tail || !levels.isEmpty()) return false;
        point = Arrays.copyOfRange(firm, 4 * from, 4 * from + 4);
        quicks++;
        base = from;
        off = from;
        boolean good = meets(from) && !solve(length) && solver.upper <= 0.0;
        if (good) firm(from, length);
        base = 0;
        off = 0;
        point = null;
        if (!good) return false;
        quickly++;
        double[] place = solver.value[ExactChainSolver.PLACE];
        double[] speed = solver.value[ExactChainSolver.SPEED];
        for (int t = 0; t < length; t++) {
            System.arraycopy(firm, 4 * t, place, 2 * t, 2);
            System.arraycopy(firm, 4 * t + 2, speed, 2 * t, 2);
        }
        return true;
    }

    private boolean ending(int length) {
        Edge last = path[length - 1];
        int from = length - (Math.min(4 * loose, loose << Math.min(9, last.turns / PATIENT)));
        if (loose <= 0 || from < 2 || !levels.isEmpty()) return false;
        endings++;
        if (!apart(length, from, null, null)) return false;
        ended++;
        last.turns++;
        return true;
    }

    private boolean apart(int length, int from, double[] old, double[] row) {
        Spot had = origin;
        origin = path[from - 1].to;
        base = from;
        off = from - 1;
        apart = true;
        boolean dead = old == null ? solve(length) : lent(length, old, row);
        apart = false;
        double[] why = dead ? reason(length) : null;
        origin = had;
        base = 0;
        off = wideStart ? -1 : 0;
        if (!dead) return false;
        for (int t = 0; t < from; t++) why[5 * t + 4] = miss;
        ready = why;
        readyFrom = from;
        return true;
    }

    private boolean lent(int length, double[] old, double[] row) {
        solver.recall();
        solver.lend(length - 1 - off, old, row);
        return stands(length);
    }

    private boolean meets(int t) {
        for (double[] side : part[t].sides) if (at(side, point) > SURE) return false;
        for (double[] cut : path[t].cuts) if (at(cut, point) > SURE) return false;
        return true;
    }

    private boolean solve(int length) {
        while (true) {
            programs++;
            load(length);
            if (OWNERS) owners(length);
            miss = solver.solve();
            rounds += solver.rounds;
            if (miss > SURE) return true;
            boolean more = false;
            for (int t = point != null ? base + 1 : Math.max(wideStart ? 0 : 1, base); t < length; t++) {
                double[] state = state(t);
                List<double[]> have = used.get(t);
                if (t == base && origin != null && !(seeks && apart)) {
                    double[] row = origin.beyond(state);
                    if (row != null) {
                        have.add(row);
                        more = true;
                    }
                }
                for (double[] side : part[t].sides) {
                    if (at(side, state) <= SURE || have.contains(side)) continue;
                    have.add(side);
                    more = true;
                }
                if (SLOPES) {
                    double[] slope = part[t].beyond(state);
                    if (slope != null && !have.contains(slope)) {
                        have.add(slope);
                        sloped++;
                        more = true;
                    }
                }
                double most = SURE;
                double[] best = null;
                for (double[] cut : path[t].cuts) {
                    double over = at(cut, state);
                    if (over <= most || have.contains(cut)) continue;
                    most = over;
                    best = cut;
                }
                if (best == null) continue;
                have.add(best);
                more = true;
            }
            if (!more) return false;
        }
    }

    private boolean arrives(int length) {
        Spot to = path[length - 1].to;
        if (!PLACES || base > 0 || seeks || to == null || to.edges == null || part[length - 1].speed != null) return solve(length);
        arriving = new ArrayList<double[]>();
        boolean dead = false;
        for (int k = 0; ; k++) {
            dead = solve(length);
            if (dead || k == MOST_ARRIVING) break;
            double[] row = to.against(state(length));
            if (row == null) break;
            placed++;
            if (row[0] == 0.0 && row[1] == 0.0 && row[2] == 0.0 && row[3] == 0.0) {
                Arrays.fill(solver.weights, 0, 4 * length, 0.0);
                Arrays.fill(solver.rest, 0, length, 1.0);
                dead = true;
                break;
            }
            arriving.add(row);
        }
        if (dead && !arriving.isEmpty()) turned++;
        arriving = null;
        return dead;
    }

    private void begin(int length) {
        if (base == 0 && !wideStart) {
            FastPlayer s = problem.start;
            solver.begin(length, s.posX, s.posZ, s.motionX, s.motionZ);
            return;
        }
        if (point != null) {
            solver.begin(length, point[0], point[1], point[2], point[3]);
            solver.set = true;
            return;
        }
        double[] box = origin.box;
        solver.begin(length, 0.5 * (box[0] + box[1]), 0.5 * (box[2] + box[3]), 0.0, 0.0);
        solver.push[0] = 0.01;
        for (int axis = 0; axis < 2; axis++) {
            double half = 0.5 * (box[2 * axis + 1] - box[2 * axis]) + (seeks && apart ? 2.0 * ASIDE : 1.0e-6);
            solver.crept[axis] = true;
            solver.carry[axis] = 0.0;
            solver.creep(0, axis, -half, half);
            solver.drift(0, axis, box[4 + 2 * axis] - 1.0e-6, box[5 + 2 * axis] + 1.0e-6);
        }
    }

    private void roomy(int where, int t, int axis, double low, double high) {
        double room = seeks && high - low > 4.0 * ROOM ? ROOM : 0.0;
        solver.between(where, t, axis, low + room, high - room);
    }

    private boolean slow(int i) {
        Bunch b = part[i / 2];
        int low = 2 * (i % 2);
        return b.slow(i % 2) && Math.max(b.box[4 + low], path[i / 2].speed(low)) < SLOW && Math.min(b.box[5 + low], path[i / 2].speed(low + 1)) > -SLOW;
    }

    private void fill(int tick, Bunch b) {
        int t = tick - off;
        ExactLandStep step = b.step;
        boolean loose = b.speed != null;
        solver.push[t] = loose ? b.fastest() : push(tick);
        if (!loose && least[tick] > 0.0) solver.ring(t, angle[tick], least[tick] * StrictMath.cos(half[tick]));
        for (int axis = 0; axis < 2; axis++) {
            int i = 2 * t + axis;
            int split = 2 * tick + axis;
            int low = 2 * axis;
            int high = low + 1;
            solver.stop[i] = step.stop[axis];
            solver.keep[i] = step.keep[axis];
            double aside = seeks && (THIN & 8) != 0 && (tick == 0 || (tick > base || apart) && !part[tick - 1].step.free(axis)) ? ASIDE : 0.0;
            solver.between(ExactChainSolver.PLACE, t, axis, b.place[low] - aside, b.place[high] + aside);
            if (loose) {
                solver.crept[i] = true;
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.MOVE, t, axis, b.speed[low], b.speed[high]);
                solver.creep(t, axis, b.after[low] - b.box[high] - 1.0e-6, b.after[high] - b.box[low] + 1.0e-6);
                roomy(ExactChainSolver.LAND, t, axis, b.after[low], b.after[high]);
                continue;
            }
            double least = Math.max(b.box[4 + low], path[tick].speed(low));
            double most = Math.min(b.box[4 + high], path[tick].speed(high));
            boolean slow = b.slow(axis) && least < SLOW && most > -SLOW;
            boolean free = step.free(axis);
            int where = ExactChainSolver.WISH;
            int sides = b.backs >> low & 3;
            if (b.creeps() && free && sides == 0) {
                where = ExactChainSolver.LAND;
            } else if (b.creeps() && free) {
                where = ExactChainSolver.LAND;
                solver.between(ExactChainSolver.WISH, t, axis, b.past[low], b.past[high]);
                if (sides == 1) solver.between(ExactChainSolver.HELD, t, axis, -FAR, 0.0);
                if (sides == 2) solver.between(ExactChainSolver.HELD, t, axis, 0.0, FAR);
                solver.crept[i] = true;
                double back = Math.min(0.0, (slow ? Math.min(least, 0.0) : least) - step.push - 1.0e-6);
                double forth = Math.max(0.0, (slow ? Math.max(most, 0.0) : most) + step.push + 1.0e-6);
                int sign = signs[split] != OPEN ? signs[split] : back == 0.0 ? RIGHT : forth == 0.0 ? LEFT : OPEN;
                int pull = pulls[split];
                solver.creep(t, axis, pull == STILL ? -CLOSE : sign == RIGHT ? 0.0 : back, pull == STILL ? CLOSE : sign == LEFT ? 0.0 : forth);
                if (pull != ANY && pull != STILL) solver.between(ExactChainSolver.HELD, t, axis, PULLS * pull - CLOSE, PULLS * pull + CLOSE);
                if (HULL && sign == OPEN && pull == ANY) solver.mix(t, axis, back, forth);
                if (sign == RIGHT) solver.between(ExactChainSolver.HELD, t, axis, 0.0, FAR);
                if (sign == LEFT) solver.between(ExactChainSolver.HELD, t, axis, -FAR, 0.0);
            }
            solver.between(where, t, axis, b.next[low], b.next[high]);
            if (free) roomy(where, t, axis, b.after[low], b.after[high]);
            double down = 0.0;
            double up = 0.0;
            int rest = moving[split] == FITS ? RESTS : rests[split];
            double turned = turns(tick, axis) ? BACK : 0.0;
            if (moving[split] == RIGHT) solver.between(ExactChainSolver.SPEED, t, axis, SLOW + turned, FAR);
            if (moving[split] == LEFT) solver.between(ExactChainSolver.SPEED, t, axis, -FAR, -SLOW - turned);
            if (rest == RESTS) {
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.SPEED, t, axis, -SLOW, SLOW);
            } else if (rest == OPEN && !(seeks && (THIN & 4) != 0) && moving[split] == OPEN && slow) {
                down = -Math.max(0.0, Math.min(SLOW, most));
                up = -Math.min(0.0, Math.max(-SLOW, least));
                if (HULL && !(step.clamp < FAR) && up - down > 1.0e-12) {
                    double lean = SLOW / (SLOW + Math.max(SLOW, Math.max(most, -least)));
                    double under = tilted(least, most, lean, false);
                    double over = tilted(least, most, lean, true);
                    if (over - under < up - down) {
                        down = under;
                        up = over;
                        solver.carry[i] = 1.0 - lean;
                    }
                }
            }
            if (step.clamp < FAR) {
                int slide = slides[split];
                solver.between(ExactChainSolver.MOVE, t, axis, slide == RIGHT ? step.clamp : -step.clamp, slide == LEFT ? -step.clamp : step.clamp);
                double over = this.least[tick] > 0.0 ? solver.push[t] : 0.0;
                if (slide == OPEN || slide == RIGHT) down = Math.min(down, Math.min(0.0, step.clamp - (rest == RESTS ? 0.0 : most) - over));
                if (slide == OPEN || slide == LEFT) up = Math.max(up, Math.max(0.0, -step.clamp - (rest == RESTS ? 0.0 : least) + over));
            }
            solver.drift(t, axis, down, up);
            if (BENT && rest == OPEN && solver.carry[i] < 1.0 && !(step.clamp < FAR) && up - down > 1.0e-12) bent(t, axis, least, most);
        }
    }

    private void bent(int t, int axis, double least, double most) {
        double[] v = new double[6];
        double[] w = new double[6];
        int n = 0;
        if (least <= -SLOW) {
            v[n] = least;
            w[n++] = least;
            v[n] = -SLOW;
            w[n++] = -SLOW;
        }
        v[n] = Math.max(least, -SLOW);
        w[n++] = 0.0;
        v[n] = Math.min(most, SLOW);
        w[n++] = 0.0;
        if (most >= SLOW) {
            v[n] = SLOW;
            w[n++] = SLOW;
            v[n] = most;
            w[n++] = most;
        }
        for (int side = 0; side < 2; side++) {
            boolean top = side == 0;
            int from = 0;
            for (int i = 1; i < n && v[i] == v[from]; i++) if (top ? w[i] > w[from] : w[i] < w[from]) from = i;
            for (int edge = 0; edge < ExactChainSolver.TILTS; edge++) {
                int to = -1;
                double best = 0.0;
                for (int i = 0; i < n; i++) {
                    if (!(v[i] > v[from] + THINNEST)) continue;
                    double slope = (w[i] - w[from]) / (v[i] - v[from]);
                    if (to >= 0 && (top ? slope < best : slope > best)) continue;
                    if (to >= 0 && slope == best && v[i] < v[to]) continue;
                    best = slope;
                    to = i;
                }
                if (to < 0) break;
                double rest = top ? -FAR : FAR;
                for (int i = 0; i < n; i++) rest = top ? Math.max(rest, w[i] - best * v[i]) : Math.min(rest, w[i] - best * v[i]);
                solver.tilt(t, axis, edge, top, best, rest);
                from = to;
            }
        }
    }

    private static boolean flies(Bunch b, int axis) {
        return b.speed == null && !b.step.unknown && !b.step.web && !b.creeps() && b.step.free(axis) && b.step.keep[axis] > 0.9 && b.step.keep[axis] < 1.0;
    }

    private static boolean wet(Bunch b, int axis) {
        double keep = b.step == null ? 1.0 : b.step.keep[axis];
        return b.step == null || b.step.unknown || b.step.web || Math.abs(keep - 0.8) < 1.0e-3 || Math.abs(keep - 0.5) < 1.0e-3;
    }

    private int returns(int t, int axis) {
        if (!RETURNS || t - 2 < base || wet(part[t], axis)) return OPEN;
        Bunch from = part[t - 2];
        Bunch over = part[t - 1];
        if (from.mixed || over.mixed || part[t].mixed) return OPEN;
        if (!flies(from, axis) || !flies(over, axis) || from.step.keep[axis] != over.step.keep[axis]) return OPEN;
        double[] left = from.tile;
        double[] back = part[t].tile;
        if (left[2 * axis] >= back[2 * axis + 1]) return even(left[2 * axis]) && even(back[2 * axis + 1]) ? RIGHT : OPEN;
        if (left[2 * axis + 1] <= back[2 * axis]) return even(left[2 * axis + 1]) && even(back[2 * axis]) ? LEFT : OPEN;
        return OPEN;
    }

    private static boolean even(double line) {
        return Math.getExponent(line - NEAR_POWER) == Math.getExponent(line + NEAR_POWER);
    }

    private boolean stopped(int i) {
        return rests[i] == RESTS || moving[i] == FITS;
    }

    private boolean turns(int t, int axis) {
        if (t - 2 < base) return false;
        int i = 2 * t + axis;
        return moving[i] != OPEN && moving[i] != FITS && stopped(i - 2) && moving[i] == returns(t, axis);
    }

    private boolean[] turning(int length) {
        boolean[] out = null;
        for (int t = base + 2; t < length; t++) for (int axis = 0; axis < 2; axis++) {
            if (!turns(t, axis)) continue;
            if (out == null) out = new boolean[length];
            out[t - 1] = true;
            out[t] = true;
        }
        return out;
    }

    private void turned(int length) {
        for (int t = base + 2; t < length; t++) for (int axis = 0; axis < 2; axis++) if (turns(t, axis)) turns.add(2 * t + axis);
    }

    private void settles() {
        for (int i : turns) {
            Edge e = path[i / 2];
            Edge over = path[i / 2 - 1];
            if (!goes(e, i % 2) || ++e.mixtures[6 + i % 2] < TURNED) continue;
            cutCases.add(CODES * (i / 2) + 6 + i % 2);
            if (goes(over, i % 2)) cutCases.add(CODES * (i / 2 - 1) + 6 + i % 2);
            parted++;
        }
        turns.clear();
    }

    private static boolean goes(Edge e, int axis) {
        return e.fixed[6 + axis] == OPEN && e.fixed[2 + axis] != RESTS && !e.all.mixed && e.all.slow(axis);
    }

    private Split returned(int length) {
        for (int t = base + 2; t < length; t++) for (int axis = 0; axis < 2; axis++) {
            int i = 2 * t + axis;
            if (rests[i] == RESTS || moving[i] != OPEN && moving[i] != returns(t, axis) || returns(t, axis) == OPEN || !slow(i)) continue;
            if (Math.abs(solver.value[ExactChainSolver.SPEED][i - 2 * off]) < SLOW - 1.0e-6) continue;
            if (stopped(i - 2) && moving[i] != OPEN) continue;
            if (stopped(i - 2)) return moves(i);
            if (rests[i - 2] == OPEN && moving[i - 2] == OPEN && slow(i - 2)) return new Split(REST, i - 2, null);
        }
        return null;
    }

    private Split moves(int i) {
        Split s = new Split(MOVING, i, null);
        if (rests[i] == KEEPS) for (int k = 0; k < levels.size(); k++) if (levels.get(k).kind == REST && levels.get(k).index == i) s.needs.set(k);
        return s;
    }

    private static double tilted(double least, double most, double lean, boolean top) {
        double far = top ? -FAR : FAR;
        double from = Math.max(least, -SLOW);
        double to = Math.min(most, SLOW);
        double[] seen = {-from * (1.0 - lean), -to * (1.0 - lean), least < -SLOW ? least * lean : far, least < -SLOW ? -SLOW * lean : far, most > SLOW ? SLOW * lean : far, most > SLOW ? most * lean : far};
        for (double d : seen) far = top ? Math.max(far, d) : Math.min(far, d);
        return far;
    }

    private double drift(int i) {
        int k = i - 2 * off;
        return solver.value[ExactChainSolver.DRIFT][k] + (solver.carry[k] - 1.0) * solver.value[ExactChainSolver.SPEED][k];
    }

    private double[] reason(int length) {
        if (ready != null) return ready;
        double[] out = new double[5 * length];
        for (int t = base; t < length; t++) {
            System.arraycopy(solver.weights, 4 * (t - off), out, 5 * t, 4);
            out[5 * t + 4] = solver.rest[t - off];
        }
        for (int t = 0; t < base; t++) out[5 * t + 4] = 1.0;
        return out;
    }

    private double[] state(int t) {
        int i = 2 * (t - off);
        return new double[] {solver.value[ExactChainSolver.PLACE][i], solver.value[ExactChainSolver.PLACE][i + 1],
                solver.value[ExactChainSolver.SPEED][i], solver.value[ExactChainSolver.SPEED][i + 1]};
    }

    static double at(double[] row, double[] s) {
        return row[0] * s[0] + row[1] * s[1] + row[2] * s[2] + row[3] * s[3] + row[4];
    }

    int run(long nanos) {
        deadline = System.nanoTime() + nanos;
        if (older == null || SEEDS_EVERY) backwards();
        int early = settle();
        solver.margin = seeks ? Math.max(margin, MARGIN) : margin;
        if (early == OVER) return early;
        if (dice == null) return waves();
        while (true) {
            stay = visits + RUN * luby(++rolls);
            restart = false;
            int end = visit(start, 0, all());
            if (end != LATER && (end != OVER || !restart)) return end;
            picks.clear();
        }
    }

    static long luby(long i) {
        int k = 1;
        while ((1L << k) - 1 < i) k++;
        return (1L << k) - 1 == i ? 1L << k - 1 : luby(i - (1L << k - 1) + 1);
    }

    private Edge[] order(Spot s) {
        final Map<Edge, Double> rank = new IdentityHashMap<Edge, Double>();
        for (Edge e : s.edges) {
            double at = dice.nextDouble() * (1.0 + e.cuts.size() + e.dead.size()) * (known(e) ? NEAR : 1.0);
            rank.put(e, e.to == null ? -1.0 : e == s.liked && dice.nextDouble() < LIKED ? -0.5 : at);
        }
        Edge[] out = s.edges.clone();
        Arrays.sort(out, (a, b) -> Double.compare(rank.get(a), rank.get(b)));
        return out;
    }

    private boolean known(Edge e) {
        if (guide == null || e.to == null) return false;
        if (e.known == 0) {
            e.known = 1;
            for (int k = e.to.tick; k < guide.size() && k < e.to.tick + guide.size() - problem.horizon; k++) {
                FastPlayer q = guide.get(k);
                if (Math.abs(e.to.y - q.posY) > HEIGHT || Math.abs(e.to.vy - q.motionY) > HEIGHT || e.to.ground != q.onGround) continue;
                double[] to = e.all.after;
                if (q.posX > to[0] - BESIDE && q.posX < to[1] + BESIDE && q.posZ > to[2] - BESIDE && q.posZ < to[3] + BESIDE) e.known = 2;
            }
        }
        return e.known == 2;
    }

    private void like(Spot s, Edge e, int end, int sofar) {
        if (end != DEAD && reached >= s.likedTo) {
            s.likedTo = reached;
            s.liked = e;
        } else if (end == DEAD && s.liked == e) {
            s.liked = null;
            s.likedTo = 0;
        }
        reached = Math.max(reached, sofar);
    }

    private int waves() {
        if (order == null || STEP <= 0.0) return visit(start, 0, all());
        for (wave = STEP; ; wave += STEP) {
            spare = wave;
            int end = visit(start, 0, all());
            if (end != LATER) return end;
        }
    }

    private Iterable<Edge> apart(final Edge[] all) {
        if (!SPREADS) return Arrays.asList(all);
        return () -> new Iterator<Edge>() {
            private final List<Edge> late = new ArrayList<Edge>();
            private int at;
            private int back;

            @Override
            public boolean hasNext() {
                return at < all.length || back < late.size();
            }

            @Override
            public Edge next() {
                while (at < all.length) {
                    Edge e = all[at++];
                    if (e.busy.get() == 0) return e;
                    late.add(e);
                }
                return late.get(back++);
            }
        };
    }

    private Edge[] ordered(Spot s, Map<Edge, Double> costs) {
        Edge[] out = s.edges;
        if (order == null) return out;
        double least = FAR;
        for (Edge e : out) {
            double cost = e.to == null ? Double.NEGATIVE_INFINITY : order.cost(s, e);
            costs.put(e, cost);
            if (e.to != null && !e.closed) least = Math.min(least, cost);
        }
        out = out.clone();
        Arrays.sort(out, (a, b) -> Double.compare(costs.get(a), costs.get(b)));
        boolean first = true;
        for (Edge e : out) {
            double cost = costs.get(e);
            costs.put(e, e.to == null || first ? 0.0 : Math.max(0.0, Math.min(1.0, 0.1 + cost - least)));
            if (e.to != null && !e.closed) first = false;
        }
        return out;
    }

    private List<List<Spot>> grown() {
        List<List<Spot>> all = new ArrayList<List<Spot>>();
        List<Spot> layer = Collections.singletonList(start);
        for (int t = 0; !layer.isEmpty(); t++) {
            all.add(layer);
            Map<Spot, Boolean> next = new LinkedHashMap<Spot, Boolean>();
            for (Spot s : layer) {
                if (halted()) return null;
                if (!opened(s)) continue;
                for (Edge e : s.edges) if (e.to != null && !e.closed) next.put(e.to, true);
            }
            layer = new ArrayList<Spot>(next.keySet());
        }
        return all;
    }

    private boolean opened(Spot s) {
        if (s.edges == null) expand(s);
        if (!rules.unsupported && !rules.leftRegion) return true;
        if (strange++ == 0) strangest = s.where() + (rules.leftRegion ? " region" : "");
        s.edges = null;
        rules.unsupported = false;
        rules.leftRegion = false;
        return false;
    }

    private List<List<Spot>> matching(Map<String, List<Spot>> known, int shift) {
        List<List<Spot>> all = new ArrayList<List<Spot>>();
        for (int t = 0; t < problem.horizon; t++) all.add(new ArrayList<Spot>());
        ProofNode first = start.tiles.get(0);
        for (List<Spot> about : known.values()) for (Spot o : about) {
            int t = o.tick + shift;
            if (t <= 0 || t >= problem.horizon) continue;
            if (halted()) return null;
            Spot s = spot(new ProofNode(t, o.y, o.vy, o.ground, first.cellX, first.cellZ, o.gait, first.set, first.tile));
            if (s != null && !all.get(t).contains(s) && opened(s)) all.get(t).add(s);
        }
        return all;
    }

    private void aside(Spot s, Edge e, int t) {
        origin = s;
        base = t;
        off = t - 1;
        Arrays.fill(path, null);
        Arrays.fill(rests, OPEN);
        Arrays.fill(signs, OPEN);
        Arrays.fill(slides, OPEN);
        plain();
        picks.clear();
        take(t, e);
    }

    private static String height(Spot s, int tick) {
        return tick + " " + Double.doubleToLongBits(s.y) + " " + Double.doubleToLongBits(s.vy + 0.0) + " " + s.ground;
    }

    private void backwards() {
        if (SEEDS_SHARE <= 0.0 || below == null || chief != this || problem.modes != null) return;
        long begin = System.nanoTime();
        long end = begin + (long) (SEEDS_SHARE * (deadline - begin));
        if (rules.unsupported || rules.leftRegion) return;
        int shift = problem.horizon - below.problem.horizon;
        Map<String, List<Spot>> had = new HashMap<String, List<Spot>>();
        for (Spot s : below.spots.values()) if (s != null && s.edges != null && lined(s)) had.computeIfAbsent(height(s, s.tick + shift), k -> new ArrayList<Spot>()).add(s);
        List<List<Spot>> all = matching(had, shift);
        seedPlaces = had.size();
        if (all == null) return;
        long before = programs;
        int t = all.size() - 1;
        for (; t > 0 && System.nanoTime() < end && !halted(); t--) for (Spot s : all.get(t)) {
            List<Spot> about = had.get(height(s, t));
            if (about != null) seedMet++;
            if (s.edges == null) continue;
            for (Edge e : s.edges) if (!e.closed && System.nanoTime() < end) renew(s, e, t, about);
        }
        seedPrograms = programs - before;
        seedSeconds = (System.nanoTime() - begin) / 1e9;
        seedTick = t;
        arriving = null;
        picks.clear();
        home();
        Arrays.fill(path, null);
        for (List<double[]> rows : used) rows.clear();
        Arrays.fill(rests, OPEN);
        Arrays.fill(signs, OPEN);
        Arrays.fill(slides, OPEN);
        plain();
    }

    private static boolean lined(Spot s) {
        for (Edge e : s.edges) if (!e.cuts.isEmpty() || !e.dead.isEmpty() || e.later.lined()) return true;
        return false;
    }

    private static boolean near(double[] a, double[] b) {
        for (int i = 0; i < 4; i++) if (Math.abs(a[i] - b[i]) > (i < 2 ? ALIKE_LINE : 10.0 * ALIKE_LINE)) return false;
        return true;
    }

    private List<double[]> wanted(Edge e, List<Spot> about) {
        List<double[]> all = new ArrayList<double[]>();
        if (about == null) return all;
        for (Spot s : about) for (Edge o : s.edges) {
            if ((o.to == null) != (e.to == null) || o.to != null && (o.to.y != e.to.y || o.to.vy != e.to.vy || o.to.ground != e.to.ground)) continue;
            boolean meets = true;
            for (int i = 0; i < 2; i++) meets &= o.all.box[2 * i] <= e.all.box[2 * i + 1] + LINE && e.all.box[2 * i] <= o.all.box[2 * i + 1] + LINE;
            if (!meets) continue;
            all.addAll(o.cuts);
            for (double[][] rows : o.dead) Collections.addAll(all, rows);
            o.later.rows(all, 3);
        }
        final Map<double[], Double> by = new IdentityHashMap<double[], Double>();
        for (double[] row : all) by.put(row, e.share(row));
        all.sort((a, b) -> Double.compare(by.get(b), by.get(a)));
        List<double[]> out = new ArrayList<double[]>();
        next:
        for (double[] row : all) {
            if (out.size() == MOST_SEEDS) break;
            for (double[] o : out) if (near(o, row)) continue next;
            out.add(row);
        }
        return out;
    }

    private boolean stuck(int t, Edge k, List<double[]> rows, double[] demand) {
        picks.clear();
        if (demand != null) picks.add(demand);
        pickedAt = t;
        arriving = k == null ? null : rows;
        while (true) {
            boolean dead = solve(t + 1);
            if (dead || k == null) {
                arriving = null;
                return dead;
            }
            double[] state = state(t + 1);
            double[] worst = k.all.beyond(state);
            double most = worst == null ? SURE : at(worst, state);
            for (int turn = 0; turn < 2; turn++) for (double[] row : turn == 0 ? Arrays.asList(k.all.sides) : k.cuts) {
                double over = at(row, state);
                if (over <= most) continue;
                most = over;
                worst = row;
            }
            if (worst == null || rows.contains(worst)) {
                arriving = null;
                return false;
            }
            rows.add(worst);
        }
    }

    private static double[] demand(double[] row, double least) {
        return new double[] {-row[0], -row[1], -row[2], -row[3], least, SEEK_LOOSE};
    }

    private double furthest(int t, Edge k, List<double[]> rows, double[] row, double top, double floor) {
        if (floor > -FAR && stuck(t, k, rows, demand(row, floor))) return floor;
        for (int i = 0; i < MOST_SEEKS; i++) {
            if (!stuck(t, k, rows, demand(row, top))) return top;
            double part = solver.part(solver.rows() - 1);
            if (part <= 1.0e-6 || solver.lower <= SURE) return top;
            double less = (solver.lower - SURE) / part;
            top -= less;
            if (less < 1.0e-4) return top;
        }
        return top;
    }

    private void shut(Edge e) {
        e.closed = true;
        seedShut++;
        if (judge != null) judge.closed(e);
    }

    private void renew(Spot s, Edge e, int t, List<Spot> about) {
        List<double[]> rows = wanted(e, about);
        if (rows.isEmpty() || e.to != null && e.to.edges == null) return;
        seedWanted += rows.size();
        aside(s, e, t);
        List<Edge> next = new ArrayList<Edge>();
        List<List<double[]>> ends = new ArrayList<List<double[]>>();
        if (e.to == null) next.add(null);
        else for (Edge k : e.to.edges) if (!k.closed) next.add(k);
        for (int k = 0; k < next.size(); k++) ends.add(new ArrayList<double[]>());
        if (next.isEmpty()) {
            shut(e);
            return;
        }
        for (double[] row : rows) {
            double top = -FAR;
            double box = -SAME;
            for (int i = 0; i < 4; i++) box += Math.max(row[i] * e.all.box[2 * i], row[i] * e.all.box[2 * i + 1]);
            box += 2.0 * SAME;
            for (int k = 0; k < next.size() && top < box; k++) top = Math.max(top, furthest(t, next.get(k), ends.get(k), row, box, top));
            double[] made = {row[0], row[1], row[2], row[3], -top - 2.0 * SURE};
            if (e.least(made) > SURE) {
                shut(e);
                return;
            }
            if (e.share(made) < 0.01) continue;
            if (judge != null) {
                double[] full = new double[5 * (t + 1)];
                System.arraycopy(made, 0, full, 5 * t, 5);
                judge.step(e, t, Collections.singletonList(full));
            }
            e.cut(made);
            seeds++;
        }
    }

    private int settle() {
        if (share <= 0) return DEAD;
        List<List<Spot>> all = grown();
        if (all == null) return OVER;
        if (strange > 0 || rules.unsupported || rules.leftRegion || problem.modes != null) return DEAD;
        for (int t = all.size() - 1; t > 0; t--) {
            for (Spot s : all.get(t)) {
                for (Edge e : s.edges) {
                    if (e.closed) continue;
                    settle(s, e, t);
                    if (late()) return OVER;
                }
            }
            tell();
        }
        home();
        most = Long.MAX_VALUE;
        return DEAD;
    }

    private void settle(Spot s, Edge e, int t) {
        origin = s;
        base = t;
        off = t - 1;
        most = programs + share;
        Arrays.fill(path, null);
        Arrays.fill(rests, OPEN);
        Arrays.fill(signs, OPEN);
        Arrays.fill(slides, OPEN);
        plain();
        picks.clear();
        settled++;
        int end = step(e, t, all());
        if (end != DEAD) return;
        e.closed = true;
        shut++;
        if (judge != null) judge.closed(e);
    }

    private void plain() {
        Arrays.fill(pulls, ANY);
        Arrays.fill(moving, OPEN);
        Arrays.fill(strongest, FAR);
        Arrays.fill(tired, false);
        Arrays.fill(least, 0.0);
        for (int t = 0; t < path.length; t++) if (path[t] != null) {
            bend(t);
            goes(t);
        }
    }

    private void goes(int t) {
        for (int axis = 0; axis < 2; axis++) moving[2 * t + axis] = path[t].fixed[6 + axis];
    }

    private void bend(int t) {
        strongest[t] = FAR;
        least[t] = 0.0;
        for (Arc a : path[t].arcs) a.put(t, strongest, least, half, angle);
        tired[t] = path[t].loses();
    }

    private static Reason all() {
        return new Reason(Integer.MAX_VALUE, null);
    }

    private boolean window(int from, int length) {
        origin = path[from - 1].to;
        base = from;
        off = from - 1;
        return solve(length);
    }

    private void home() {
        base = 0;
        off = wideStart ? -1 : 0;
        origin = wideStart ? start : null;
    }

    private void whole() {
        home();
    }

    private double[] weighed(int k) {
        return new double[] {solver.weights[4 * k], solver.weights[4 * k + 1], solver.weights[4 * k + 2], solver.weights[4 * k + 3], solver.rest[k]};
    }

    private boolean later(int length) {
        if (!LATE || base > 0 || replays || ready != null || length < 3) return false;
        int low = 1;
        while (low < length - 1 && path[low].least(weighed(low - off)) > 0.0) low++;
        solver.recall();
        double had = miss;
        int done = 0;
        int high = length - 1;
        int asked = low;
        for (int more = LATE_MORE; done < high && more >= 0; more--) {
            if (window(asked, length)) done = asked;
            else high = asked - 1;
            if (done == 0) break;
            if (done < high) asked = (done + high + 1) / 2;
        }
        if (done > 0 && base != done && !window(done, length)) done = 0;
        miss = had;
        lateAsked++;
        if (done > 0) {
            lates++;
            lateTicks += done;
            return true;
        }
        whole();
        load(length);
        solver.again(-FAR);
        return false;
    }

    private Reason late(int length) {
        later(length);
        Reason out = leaf(length);
        whole();
        return out;
    }

    private Reason leaf(int length) {
        Reason out = new Reason(0, reason(length));
        out.blind = turning(length);
        if (out.blind != null) {
            turnedBack++;
            if (TURNED > 0 && base == 0) turned(length);
        }
        return out;
    }

    private int visit(Spot s, int t, Reason reasons) {
        visits++;
        s.visits++;
        deepest = Math.max(deepest, t);
        if (halted()) return OVER;
        if (dice != null && visits > stay) {
            restart = true;
            return OVER;
        }
        tell();
        if (s.edges == null) {
            synchronized (spots) {
                if (s.edges == null) chief.expand(s);
            }
        }
        if (chief.rules.unsupported && !seeks || chief.rules.leftRegion || rules.game != ExactBlocksGame.V1_8_9) {
            unsure = true;
            return OVER;
        }
        Set<Edge> done = Collections.newSetFromMap(new IdentityHashMap<Edge, Boolean>());
        boolean later = false;
        while (true) {
            boolean again = false;
            Map<Edge, Double> costs = new IdentityHashMap<Edge, Double>();
            for (Edge e : dice == null ? apart(ordered(s, costs)) : Arrays.asList(order(s))) {
                if (e.closed || e.within(done)) continue;
                double had = spare;
                double cost = spare == FAR || dice != null ? 0.0 : costs.get(e);
                if (cost > spare) {
                    later = true;
                    continue;
                }
                spare -= cost;
                e.busy.incrementAndGet();
                int sofar = reached;
                reached = t + 1;
                int end = step(e, t, reasons);
                e.busy.decrementAndGet();
                like(s, e, end, sofar);
                spare = had;
                if (end == JUMP && jump == t) {
                    again = true;
                    break;
                }
                if (end == LEAP) return DEAD;
                if (end == LATER) {
                    if (leapTo >= 0 && t > leapTo) return LATER;
                    if (leapTo == t) {
                        leapTo = -1;
                        if (++e.stuck >= MOST_STUCK) {
                            e.closed = true;
                            chief.unsure = true;
                        }
                    }
                    later = true;
                    done.add(e);
                    continue;
                }
                if (end != DEAD) return end;
                done.add(e);
            }
            if (!again) return later ? LATER : DEAD;
        }
    }

    private void part(int end, Reason why) {
        if (MIXTURES <= 0 || between.isEmpty() && betweenArcs.isEmpty()) return;
        int lost = end;
        while (lost > 0 && refuses(why, lost)) lost--;
        for (int code : between) {
            Edge e = path[code / CODES];
            if (code / CODES >= lost || e.fixed[code % CODES] != OPEN || ++e.mixtures[code % CODES] < MIXTURES) continue;
            cutCases.add(code);
            parted++;
        }
        for (Map.Entry<Integer, Arc> a : betweenArcs.entrySet()) {
            int t = a.getKey();
            if (t >= lost || path[t].all.mixed || !path[t].from(a.getValue()) || ++path[t].mixtures[CODES] < MIXTURES) continue;
            cutArcs.put(t, a.getValue());
            parted++;
        }
        between.clear();
        betweenArcs.clear();
    }

    private boolean refuses(Reason why, int t) {
        next:
        for (List<double[]> claim : why.claims(path[t], t)) {
            for (double[] r : claim) if (at(Arrays.copyOfRange(r, 5 * t, 5 * t + 5), states[t]) <= SURE) continue next;
            return true;
        }
        return false;
    }

    private Edge bent(Edge e, Arc a) {
        Edge out = e.arc(a, e.to);
        return e.to != null && e.all.speed == null && walks(e.all, out.strongest()) ? e.arc(a, slowed(e.to)) : out;
    }

    private boolean refine(int t) {
        synchronized (spots) {
            return split(t);
        }
    }

    private boolean split(int t) {
        jump = t;
        for (int k = t; k >= 0; k--) {
            Edge e = path[k];
            boolean[] cases = new boolean[CODES];
            boolean any = cut.contains(e.all);
            for (int i = 0; i < CODES; i++) any |= cases[i] = cases[i] || e.fixed[i] == OPEN && cutCases.contains(CODES * k + i);
            Arc arc = cutArcs.get(k);
            if (!any && arc == null) continue;
            Spot from = k == 0 ? start : path[k - 1].to;
            List<Edge> out = new ArrayList<Edge>();
            boolean here = false;
            for (Edge o : from.edges) {
                if (o == e) {
                    List<Edge> parts = new ArrayList<Edge>();
                    e.parts(cut, cases, e.all, parts);
                    if (arc == null) out.addAll(parts);
                    else for (Edge p : parts) for (int how = 0; how < arc.count(); how++) out.add(bent(p, arc.with(how)));
                    here = true;
                } else {
                    out.add(o);
                }
            }
            jump = k;
            if (!here) continue;
            from.edges = out.toArray(new Edge[0]);
            refined++;
        }
        cut.clear();
        cutCases.clear();
        cutArcs.clear();
        return jump < t;
    }

    private static boolean choice(Spot s) {
        boolean one = false;
        for (Edge e : s.edges) {
            if (e.closed) continue;
            if (one) return true;
            one = true;
        }
        return false;
    }

    private int step(Edge e, int t, Reason reasons) {
        take(t, e);
        boolean ask = e.to == null || base > 0 || (t + 1) % skip == 0 || CHOICES && choice(t == 0 ? start : path[t - 1].to);
        solver.deep = e.to == null ? 0.0 : DEEP;
        boolean none = ask && (e.to == null ? base == 0 && ending(t + 1) || arrives(t + 1) : tail > 0 ? none(t + 1) : arrives(t + 1));
        solver.deep = 0.0;
        if (none) {
            refused++;
            misses[t] = Math.min(misses[t], miss);
            shots[t]++;
            Reason why = base == 0 && LATE_PREFIX ? late(t + 1) : leaf(t + 1);
            why.option = new Edge[] {e};
            reasons.parts.add(why);
            if (judge != null) judge.way(path, t, why.told());
            return DEAD;
        }
        states[t] = state(t);
        e.passed(states[t]);
        Reason own = all();
        own.option = new Edge[] {e};
        long before = failed;
        if (e.to != null) {
            budget = MOST_TESTS;
            pickedAt = t;
            long had = tests;
            boolean dead = ask && (MIXED ? mixed(e, t, own, true) : covered(e, t, own));
            if (!dead) vain += tests - had;
            picks.clear();
            if (dead) {
                covered++;
                reasons.parts.add(own);
                return DEAD;
            }
            own.parts.clear();
            if (CHECKS > 0 && base == 0 && (t + 1) % CHECKS == 0) {
                int end = check(t + 1, own);
                if (end == OVER) return end;
                if (end == DEAD) {
                    checked++;
                    take(t, e);
                    learn(e, t, own);
                    reasons.parts.add(own);
                    return DEAD;
                }
                own.parts.clear();
                take(t, e);
            }
        }
        int end = e.to == null ? finish(t + 1, own) : visit(e.to, t + 1, own);
        if (end != DEAD) return end;
        take(t, e);
        if (PLACES && failed == before && e.to != null && !halted() && arrives(t + 1)) {
            joinedUp++;
            own.parts.clear();
            own.parts.add(leaf(t + 1));
        }
        if (failed == before) learn(e, t, own);
        if (LEAPS && failed == before && base == 0 && t > 0 && cut.isEmpty() && cutCases.isEmpty()) {
            Reason less = own.before(t, path[t - 1].to.box);
            if (less != null && less.holds(wideStart ? null : new double[] {problem.start.posX, problem.start.posZ, problem.start.motionX, problem.start.motionZ})) {
                leaps++;
                reasons.parts.clear();
                reasons.parts.add(less);
                return LEAP;
            }
        }
        reasons.parts.add(own);
        if (REFINE && base == 0 && e.to == null && failed == before) part(t, own);
        if (REFINE && base == 0 && e.to == null && failed == before) settles();
        if (REFINE && base == 0 && e.to == null && failed == before && refine(t)) {
            jumps++;
            return JUMP;
        }
        return DEAD;
    }

    private int check(int length, Reason own) {
        prefix = true;
        int end = replay(length);
        if (end != FREE && end != OVER) {
            left = CHECK_SOLVES;
            clear();
            end = solve(length) ? LATER : open(length, own);
        }
        if (end == FREE) keep(length);
        clear();
        left = Integer.MAX_VALUE;
        prefix = false;
        return end;
    }

    private int finish(int length, Reason own) {
        landings = 0;
        stills = TOGETHER && PATIENCE <= 0;
        int end = replay(length);
        left = TOGETHER && !stills ? PATIENCE : Integer.MAX_VALUE;
        if (end == FREE || end == OVER) return end;
        if (leapTo < 0) {
            clear();
            if (moved && solve(length)) {
                own.parts.add(late(length));
                return DEAD;
            }
            int had = own.parts.size();
            int patience = PATIENCE;
            end = open(length, own);
            while (end == LATER && leapTo < 0 && TOGETHER && PATIENCE > 0) {
                restarts++;
                clear();
                own.parts.subList(had, own.parts.size()).clear();
                patience = TURNS_GROW == 0 ? Integer.MAX_VALUE : (int) Math.min(Integer.MAX_VALUE, (long) patience * (stills ? TURNS_GROW : 2));
                stills = !stills;
                left = patience;
                if (solve(length)) {
                    own.parts.add(late(length));
                    return DEAD;
                }
                end = open(length, own);
            }
        }
        if (end == LATER) clear();
        return end;
    }

    private int replay(int length) {
        clear();
        moved = false;
        boolean more = false;
        for (int t = 0; t < length; t++) {
            List<Split> had = remembered.get(path[t]);
            if (had == null) continue;
            levels.addAll(had);
            for (Split s : had) more |= !witness.contains(s);
        }
        if (more) {
            int end = again(length);
            if (end == FREE || end == OVER || leapTo >= 0) return end;
            clear();
        }
        for (Split s : witness) {
            int t = s.kind == HALVES ? s.index : s.index / 2;
            if (t < length && s.edge == path[t]) levels.add(s);
        }
        return again(length);
    }

    private int again(int length) {
        if (levels.isEmpty()) return LATER;
        moved = true;
        for (Split s : levels) s.back();
        left = REPLAY_SOLVES;
        if (solve(length)) return LATER;
        replays = true;
        int end = choose(length, all());
        replays = false;
        return end;
    }

    private void keep(int length) {
        witness = new ArrayList<Split>(levels);
        for (int t = 0; t < length; t++) remembered.remove(path[t]);
        for (Split s : witness) {
            s.edge = path[s.kind == HALVES ? s.index : s.index / 2];
            remembered.computeIfAbsent(s.edge, k -> new ArrayList<Split>()).add(s);
        }
    }

    private void clear() {
        for (int i = levels.size() - 1; i >= 0; i--) {
            Split s = levels.get(i);
            if (s.kind == HALVES) used.get(s.index).removeIf(s.now::owns);
            s.open();
        }
        levels.clear();
        for (int t = 0; t < path.length && path[t] != null; t++) for (int axis = 0; axis < 2; axis++) {
            signs[2 * t + axis] = path[t].fixed[axis];
            rests[2 * t + axis] = path[t].fixed[2 + axis];
            slides[2 * t + axis] = path[t].fixed[4 + axis];
        }
        cut.clear();
        cutCases.clear();
        plain();
    }

    private void take(int t, Edge e) {
        path[t] = e;
        part[t] = e.all;
        for (int axis = 0; axis < 2; axis++) {
            signs[2 * t + axis] = e.fixed[axis];
            rests[2 * t + axis] = e.fixed[2 + axis];
            slides[2 * t + axis] = e.fixed[4 + axis];
        }
        used.get(t).clear();
        bend(t);
        goes(t);
        firmTo = Math.min(firmTo, t);
    }

    private boolean mixed(Edge e, int t, Reason own, boolean first) {
        List<Later> about = new ArrayList<Later>();
        for (Edge o = e; o != null; o = o.parent) about.add(o.later);
        List<Pick> best = new ArrayList<Pick>();
        groups = 0;
        double[] here = state(t);
        if (!mix(e, about, e, new ArrayList<Edge>(), here, best)) {
            e.open = here;
            return false;
        }
        if (OPEN_FIRST) openFirst(best, e.open);
        Reason group = null;
        int number = -1;
        List<double[]> done = new ArrayList<double[]>();
        List<Reason> whys = new ArrayList<Reason>();
        boolean fresh = false;
        for (Pick p : best) {
            if (--budget < 0 || halted()) return false;
            if (p.group != number) {
                number = p.group;
                group = all();
                if (first) group.option = p.option;
                own.parts.add(group);
            }
            if (p.row == null) continue;
            Reason same = null;
            for (int i = 0; i < done.size() && same == null; i++) if (e.implies(done.get(i), p.row)) same = whys.get(i);
            if (same != null) {
                group.parts.add(same);
                lent++;
                continue;
            }
            tests++;
            picks.add(p.row);
            boolean dead = false;
            if (fresh) {
                double[] old = done.get(done.size() - 1);
                dead = ready == null ? lent(t + 1, old, p.row) : apart(t + 1, readyFrom, old, p.row);
                if (dead) lent++;
            }
            if (!dead) dead = none(t + 1);
            fresh = dead;
            if (dead) {
                Reason why = leaf(t + 1);
                group.parts.add(why);
                done.add(p.row);
                whys.add(why);
            } else if (!mixed(e, t, group, false)) {
                return false;
            }
            picks.remove(picks.size() - 1);
        }
        return true;
    }

    private static void openFirst(List<Pick> all, double[] open) {
        if (open == null || all.size() < 2) return;
        final Set<Integer> hot = new HashSet<Integer>();
        final Set<Pick> first = Collections.newSetFromMap(new IdentityHashMap<Pick, Boolean>());
        for (Pick p : all) {
            if (p.row == null || at(p.row, open) > SURE) continue;
            hot.add(p.group);
            first.add(p);
        }
        if (first.isEmpty()) return;
        all.sort((a, b) -> {
            if (a.group != b.group) return hot.contains(a.group) != hot.contains(b.group) ? hot.contains(a.group) ? -1 : 1 : Integer.compare(a.group, b.group);
            return Boolean.compare(first.contains(b), first.contains(a));
        });
    }

    private boolean mix(Edge e, List<Later> about, Edge last, List<Edge> way, double[] s, List<Pick> into) {
        double[][] best = null;
        double most = SURE;
        int fewest = Integer.MAX_VALUE;
        for (Later l : about) {
            if (l.shut) {
                into.add(new Pick(null, way.toArray(new Edge[0]), ++groups));
                return true;
            }
            for (double[][] rows : l.claims) {
                double least = FAR;
                for (double[] row : rows) least = Math.min(least, at(row, s));
                if (least <= SURE) continue;
                int fresh = 0;
                for (double[] row : rows) if (!chosen(e, row, into)) fresh++;
                if (fresh > fewest || fresh == fewest && least <= most) continue;
                best = rows;
                most = least;
                fewest = fresh;
            }
        }
        int had = into.size();
        if (best == null || fewest > 1) {
            if (last.to != null && last.to.edges != null && options(e, about, last, way, s, into)) return true;
            while (into.size() > had) into.remove(into.size() - 1);
        }
        if (best == null) return false;
        groups++;
        Edge[] option = way.toArray(new Edge[0]);
        double[][] rows = best.clone();
        if (WEAK_FIRST) Arrays.sort(rows, (a, b) -> Double.compare(at(a, s), at(b, s)));
        for (double[] row : rows) into.add(new Pick(row, option, groups));
        return true;
    }

    private static boolean chosen(Edge e, double[] row, List<Pick> into) {
        for (Pick p : into) if (p.row != null && (p.row == row || e.implies(p.row, row))) return true;
        return false;
    }

    private boolean options(Edge e, List<Later> about, Edge last, List<Edge> way, double[] s, List<Pick> into) {
        boolean any = false;
        for (Later l : about) any |= !l.options.isEmpty();
        if (!any) return false;
        for (Edge o : last.to.edges) {
            if (o.closed) continue;
            List<Later> next = new ArrayList<Later>();
            for (Edge k = o; k != null; k = k.parent) for (Later l : about) {
                Later n = l.options.get(k);
                if (n != null) next.add(n);
            }
            if (next.isEmpty()) return false;
            way.add(o);
            boolean dead = mix(e, next, o, way, s, into);
            way.remove(way.size() - 1);
            if (!dead || into.size() > MOST_ROWS) return false;
        }
        return true;
    }

    private void keep(Edge e, int t, Reason why, Later into) {
        if (into.shut) return;
        if (why.options()) {
            for (Reason part : why.parts) keep(e, t, part, into.at(part.option));
            return;
        }
        int left = MOST_LINES;
        for (List<double[]> claim : why.claims(e, t)) {
            List<double[]> rows = needed(e, t, claim);
            if (rows.size() > MOST_ROWS) continue;
            if (!into.add(e, rows.toArray(new double[0][]))) lost++;
            if (--left == 0) return;
        }
    }

    private boolean covered(Edge e, int t, Reason own) {
        double[] s = state(t);
        double[][] best = null;
        next:
        for (double[][] rows : e.dead) {
            if (best != null && rows.length >= best.length) continue;
            for (double[] row : rows) if (at(row, s) <= SURE) continue next;
            best = rows;
        }
        if (best == null) return false;
        for (double[] row : best) {
            if (--budget < 0 || halted()) return false;
            tests++;
            picks.add(row);
            boolean dead = solve(t + 1);
            if (dead) own.parts.add(leaf(t + 1));
            else if (!covered(e, t, own)) return false;
            picks.remove(picks.size() - 1);
        }
        return true;
    }

    private void learn(Edge e, int t, Reason why) {
        List<List<double[]>> claims = why.claims(e, t);
        List<double[]> least = null;
        List<double[]> alone = new ArrayList<double[]>();
        for (List<double[]> claim : claims) {
            if (judge != null) judge.step(e, t, claim);
            if (least != null && claim.size() > 1 && claim.size() >= least.size()) continue;
            List<double[]> rows = needed(e, t, claim);
            if (rows.isEmpty()) {
                e.closed = true;
                closed++;
                return;
            }
            if (rows.size() == 1) alone.add(rows.get(0));
            if (least == null || rows.size() < least.size()) least = rows;
        }
        widest = Math.max(widest, least.size());
        if (!alone.isEmpty()) {
            single++;
            alone.sort((a, b) -> Double.compare(e.share(b), e.share(a)));
            for (int i = 0; i < Math.min(MOST_LINES, alone.size()); i++) e.cut(alone.get(i));
            return;
        }
        double[] one = joined(e, t, least);
        if (one != null) {
            merged++;
            e.cut(one);
            return;
        }
        if (MIXED) keep(e, t, why, e.later);
        else if (least.size() <= MOST_ROWS) e.dead.add(least.toArray(new double[0][]));
        else lost++;
    }

    private static List<double[]> needed(Edge e, int t, List<double[]> reasons) {
        List<double[]> rows = new ArrayList<double[]>();
        next:
        for (double[] r : reasons) {
            double[] row = Arrays.copyOfRange(r, 5 * t, 5 * t + 5);
            double size = Math.max(Math.max(Math.abs(row[0]), Math.abs(row[1])), Math.max(Math.abs(row[2]), Math.abs(row[3])) / 10.0);
            if (size > 1.0e-12) for (int i = 0; i < 5; i++) row[i] /= size;
            if (e.boxed(row) > 0.0) continue;
            for (double[] o : rows) if (e.implies(o, row)) continue next;
            for (int i = rows.size() - 1; i >= 0; i--) if (e.implies(row, rows.get(i))) rows.remove(i);
            rows.add(row);
        }
        return !SHARP || rows.size() > MOST_SHARP ? rows : e.sharpest(rows);
    }

    private double[] joined(Edge e, int t, List<double[]> rows) {
        if (none(t + 1)) return null;
        pickedAt = t;
        double[] s = state(t);
        List<double[]> tries = new ArrayList<double[]>();
        double[] mean = new double[5];
        for (double[] row : rows) for (int i = 0; i < 5; i++) mean[i] += row[i] / rows.size();
        tries.add(mean);
        tries.addAll(rows);
        final Map<double[], Double> worth = new IdentityHashMap<double[], Double>();
        List<double[]> order = new ArrayList<double[]>();
        for (double[] row : tries) {
            double most = Double.NEGATIVE_INFINITY;
            for (double[] o : rows) most = Math.max(most, e.most(row, o));
            row = row.clone();
            row[4] = -most;
            worth.put(row, at(row, s));
            order.add(row);
        }
        order.sort((a, b) -> Double.compare(worth.get(b), worth.get(a)));
        for (int i = 0; i < Math.min(TRIES, order.size()); i++) {
            double[] row = order.get(i);
            if (worth.get(row) <= SURE) break;
            picks.add(row);
            boolean dead = none(t + 1);
            picks.clear();
            if (dead) return row;
        }
        return null;
    }

    private static final class Known {
        final int[] facts;
        final Reason why;

        Known(int[] facts, Reason why) {
            this.facts = facts;
            this.why = why;
        }
    }

    private void forget() {
        names.clear();
        known.clear();
        active.clear();
        knows = 0;
        weight = 1.0;
    }

    private void remember(BitSet needs, Reason why) {
        if (base > 0) return;
        if (ACTIVE) {
            weight *= 1.02;
            for (int i = needs.nextSetBit(0); i >= 0; i = needs.nextSetBit(i + 1)) {
                Split s = levels.get(i);
                active.merge(8 * s.index + s.kind, weight, Double::sum);
            }
        }
        if (!KNOWN || needs.isEmpty() || knows >= MOST_KNOWN) return;
        int[] facts = new int[needs.cardinality()];
        int count = 0;
        for (int i = needs.nextSetBit(0); i >= 0; i = needs.nextSetBit(i + 1)) facts[count++] = levels.get(i).fact();
        Known k = new Known(facts, why);
        for (int fact : facts) known.computeIfAbsent(fact, f -> new ArrayList<Known>()).add(k);
        knows++;
    }

    private Reason recalled() {
        if (!KNOWN || base > 0 || knows == 0) return null;
        List<Known> about = known.get(levels.get(levels.size() - 1).fact());
        if (about == null) return null;
        Map<Integer, Integer> now = new HashMap<Integer, Integer>();
        for (int i = 0; i < levels.size(); i++) now.putIfAbsent(levels.get(i).fact(), i);
        BitSet best = null;
        Reason why = null;
        next:
        for (Known k : about) {
            if (best != null && k.facts.length >= best.cardinality()) continue;
            BitSet needs = new BitSet();
            for (int fact : k.facts) {
                Integer level = now.get(fact);
                if (level == null) continue next;
                needs.set(level);
            }
            best = needs;
            why = k.why;
        }
        if (best == null) return null;
        reused++;
        blame = best;
        return why;
    }

    private double worth(int kind, int index, double off) {
        if (!ACTIVE) return off;
        Double had = active.get(8 * index + kind);
        return had == null ? off : 1.0e6 * had / weight + off;
    }

    private final class Split {
        private int fact = -1;

        int fact() {
            if (fact < 0) {
                String name = kind + " " + index + " " + (kind == HALVES ? halved.computeIfAbsent(now, b -> halves++) : how);
                if (kind == STRENGTH) name += " " + under + " " + over + " " + had + " " + towards + " " + wide + " " + reached;
                fact = names.computeIfAbsent(name, n -> facts++);
            }
            return fact;
        }


        final int kind;
        final int index;
        final Bunch whole;
        Bunch now;
        int how;
        int near;
        boolean eased;
        boolean reached;
        boolean carries;
        double under;
        double over;
        double had;
        double towards;
        double wide;
        boolean quiet;
        BitSet needs = new BitSet();
        Edge edge;

        boolean kept() {
            return kind == REST && how == KEEPS;
        }

        Split(int kind, int index, Bunch whole) {
            this.kind = kind;
            this.index = index;
            this.whole = whole;
            if (kind == HALVES) near = whole.mixed && Math.hypot(solver.thrust[2 * (index - off)], solver.thrust[2 * (index - off) + 1]) > whole.half(1).step.push || fits(0) <= fits(1) ? 0 : 1;
            if (kind == REST) near = Math.abs(solver.value[ExactChainSolver.SPEED][index - 2 * off]) < SLOW ? 0 : 1;
        }

        private double fits(int side) {
            return whole.half(side).off(place(index, 0), place(index, 1), aim(index, 0), aim(index, 1));
        }

        int tick() {
            return kind == HALVES ? index : index / 2 + (carries ? 1 : 0);
        }

        int count() {
            if (kind == SLIDE) return SLIDES.length;
            if (kind == PULL) return 2 * how(FAR) + 2;
            if (kind == MOVING) return rests[index] == KEEPS ? 2 : 3;
            if (kind == STRENGTH) return had >= over * (1.0 - 2.0 * ABOUT) ? 2 : (had > 0.0 ? 1 : 4) + (reached ? 0 : 1);
            return 2;
        }

        private int how(double most) {
            Bunch b = path[index / 2].all;
            int axis = 4 + 2 * (index % 2);
            return (int) Math.ceil((Math.min(most, Math.max(-b.box[axis], b.box[axis + 1])) + b.step.push) / PULLS);
        }

        private void strength() {
            arc(how).put(index / 2, strongest, least, half, angle);
        }

        Arc arc(int how) {
            return new Arc(under, over, had, towards, wide, how);
        }

        private void put(int value) {
            if (kind == PULL) pulls[index] = value == 0 ? STILL : value - 1 - how(FAR);
            else if (kind == MOVING) moving[index] = value == 0 ? LEFT : value == 1 ? RIGHT : FITS;
            else strengths(index / 2);
        }

        void take(int turn) {
            fact = -1;
            if (kind >= PULL) {
                how = turn;
                back();
                return;
            }
            int number = near == 0 ? turn : 1 - turn;
            if (kind == HALVES) {
                now = whole.half(number);
            } else {
                how = kind == SIGN ? (number == 0 ? LEFT : RIGHT) : kind == REST ? RESTS + number : SLIDES[number];
            }
            back();
        }

        void back() {
            eased = false;
            if (kind >= PULL) {
                put(how);
                return;
            }
            if (kind == HALVES) part[index] = now;
            else (kind == SIGN ? signs : kind == REST ? rests : slides)[index] = how;
        }

        void open() {
            eased = true;
            if (kind == PULL) pulls[index] = ANY;
            if (kind == MOVING) moving[index] = OPEN;
            if (kind == STRENGTH) strengths(index / 2);
            if (kind >= PULL) return;
            if (kind == HALVES) part[index] = whole;
            else (kind == SIGN ? signs : kind == REST ? rests : slides)[index] = OPEN;
        }
    }

    private void strengths(int t) {
        bend(t);
        for (Split s : levels) if (s.kind == STRENGTH && s.index == 2 * t && !s.eased) s.strength();
    }

    private double push(int t) {
        double out = Math.min(part[t].step.push, strongest[t]);
        return t > base && least[t] < WALK_AIR && airs(t) && (tired[t - 1] || walks(t - 1, strongest[t - 1])) ? Math.min(out, WALK_AIR) : out;
    }

    private boolean airs(int t) {
        return part[t].speed == null && Math.abs(part[t].step.push / 1.00006 - RUN_AIR) < 1.0e-5;
    }

    private boolean walks(int t, double by) {
        return walks(part[t], by);
    }

    private static boolean walks(Bunch b, double by) {
        return b.speed == null && by <= b.step.walks() * (1.0 + 2.0 * ABOUT);
    }

    private static boolean absorbs(Bunch b) {
        ExactLandStep step = b.step;
        if (b.mixed || step.unknown || step.web || b.creeps() || step.clamp < FAR) return false;
        for (int axis = 0; axis < 2; axis++) if (!step.free(axis) && (b.next[2 * axis] == -FAR || b.next[2 * axis + 1] == FAR)) return true;
        return false;
    }

    private Split weak(int length, double most) {
        if (rules.effects.run >= STRIDE) return null;
        int best = -1;
        double under = 0.0;
        double over = 0.0;
        for (int t = base; t < length; t++) {
            if (part[t].speed != null || ABSORBS && absorbs(part[t])) continue;
            int i = 2 * (t - off);
            double size = Math.hypot(solver.thrust[i], solver.thrust[i + 1]);
            double[] all = part[t].step.strengths();
            for (int k = 1; k < all.length; k++) {
                if (size > all[k]) continue;
                double off = Math.min(size - all[k - 1], all[k] - size);
                if (off > most) {
                    most = off;
                    best = t;
                    under = all[k - 1];
                    over = all[k];
                }
                break;
            }
        }
        if (best < 0) return null;
        Split s = new Split(STRENGTH, 2 * best, null);
        int i = 2 * (best - off);
        s.under = under;
        s.over = over;
        s.had = least[best];
        s.wide = half[best];
        s.towards = s.had > 0.0 ? angle[best] : StrictMath.atan2(solver.thrust[i + 1], solver.thrust[i]);
        s.carries = best + 1 < length && airs(best + 1) && walks(best, under);
        s.reached = s.carries && least[best + 1] >= WALK_AIR;
        for (int k = 0; k < levels.size(); k++) {
            Split o = levels.get(k);
            if (o.kind == HALVES && o.index == best && o.whole.mixed) s.needs.set(k);
            if (o.kind == STRENGTH && (s.had > 0.0 && o.index == s.index || s.reached && o.index == s.index + 2)) s.needs.set(k);
        }
        return s;
    }

    private Split pulled(int length) {
        int best = -1;
        double most = 1.0e-6;
        for (int i = 2 * base; i < 2 * length; i++) {
            Bunch b = part[i / 2];
            if (b.step.unknown || !b.creeps() || !b.step.free(i % 2) || pulls[i] != ANY) continue;
            double held = solver.value[ExactChainSolver.HELD][i - 2 * off];
            double wrong = Math.min(Math.abs(held - PULLS * Math.rint(held / PULLS)), Math.abs(solver.value[ExactChainSolver.CREEP][i - 2 * off]));
            if (wrong <= most) continue;
            most = wrong;
            best = i;
        }
        return best < 0 ? null : new Split(PULL, best, null);
    }

    private Split moving(int length) {
        int best = -1;
        double most = 1.0e-6;
        for (int i = Math.max(wideStart ? 0 : 2, 2 * base); i < 2 * length; i++) {
            if (rests[i] == RESTS || moving[i] != OPEN || !slow(i)) continue;
            double speed = solver.value[ExactChainSolver.SPEED][i - 2 * off];
            double wrong = Math.min(SLOW - Math.abs(speed), Math.abs(speed + drift(i)));
            if (wrong <= most) continue;
            most = wrong;
            best = i;
        }
        if (best < 0) return null;
        return moves(best);
    }

    private boolean eased(int t, double[] cut) {
        for (Split s : levels) {
            if (!s.eased || s.kind != HALVES || s.index != t) continue;
            if (s.now.owns(cut)) return true;
        }
        return false;
    }

    private boolean stands(int length) {
        eases++;
        load(length);
        if (!solver.again(SURE)) return false;
        solver.recall();
        return true;
    }

    private void looser(int length) {
        final List<Split> kept = new ArrayList<Split>();
        for (Split s : levels) if (s.kept() && s.tick() >= base) kept.add(s);
        if (kept.isEmpty() || !stands(length)) return;
        final double[] force = solver.force.clone();
        kept.sort((a, b) -> Double.compare(force[a.index - 2 * off], force[b.index - 2 * off]));
        int low = 0;
        int high = kept.size();
        while (low < high) {
            int middle = (low + high + 1) / 2;
            for (int i = 0; i < kept.size(); i++) if (i < middle) kept.get(i).open(); else kept.get(i).back();
            if (stands(length)) low = middle;
            else high = middle - 1;
        }
        for (int i = 0; i < kept.size(); i++) if (i < low) kept.get(i).open(); else kept.get(i).back();
    }

    private Split still(int length) {
        for (int i = 2 * base; i < 2 * length; i++) if (rests[i] == OPEN && moving[i] == OPEN && slow(i)) {
            Split s = new Split(REST, i, null);
            s.near = 1;
            s.quiet = true;
            return s;
        }
        return null;
    }

    private BitSet needed(int length) {
        BitSet out = new BitSet();
        int most = levels.size();
        if (replays) {
            out.set(0, most);
            return out;
        }
        solver.recall();
        for (int i = 0; i < most; i++) {
            Split s = levels.get(i);
            if (s.tick() < base) {
                s.open();
                continue;
            }
            if (s.kind == HALVES) {
                boolean first = true;
                for (int j = 0; j < i; j++) first &= levels.get(j).kind != HALVES || levels.get(j).index != s.index;
                if (!first) continue;
                for (int j = i; j < most; j++) if (levels.get(j).kind == HALVES && levels.get(j).index == s.index) levels.get(j).eased = true;
                part[s.index] = s.whole;
                if (stands(length)) continue;
                for (int j = i; j < most; j++) if (levels.get(j).kind == HALVES && levels.get(j).index == s.index) levels.get(j).back();
                for (int j = most - 1; j > i; j--) {
                    Split inner = levels.get(j);
                    if (inner.kind != HALVES || inner.index != s.index) continue;
                    inner.open();
                    if (stands(length)) continue;
                    inner.back();
                    break;
                }
                continue;
            }
            if (s.kept()) continue;
            s.open();
            if (!stands(length)) s.back();
        }
        looser(length);
        for (int i = 0; i < most; i++) if (!levels.get(i).eased) out.set(i);
        for (Split s : levels) s.back();
        return out;
    }

    private int split(int length, Reason into, Split s) {
        splits[s.kind]++;
        int level = levels.size();
        levels.add(s);
        Reason own = into.split(s.tick());
        own.first = s.kind == HALVES ? s.index : s.index / 2;
        BitSet all = new BitSet();
        for (int i = 0; i < s.count(); i++) {
            s.take(i);
            if (--left < 0) return LATER;
            together = s.quiet && i == 0;
            Reason again = recalled();
            int end = again != null || !together && solve(length) ? DEAD : FREE;
            if (again != null) {
                own.parts.add(again);
            } else if (end == DEAD) {
                later(length);
                blame = needed(length);
                if (!replays) for (int k = blame.nextSetBit(0); k >= 0; k = blame.nextSetBit(k + 1)) {
                    Split b = levels.get(k);
                    blames[7 * (b.kind == HALVES ? b.index : b.index / 2) + b.kind]++;
                }
                Reason leaf = leaf(length);
                if (!replays) whole();
                own.parts.add(leaf);
                remember(blame, leaf);
            } else {
                end = choose(length, own);
            }
            if (end != DEAD) return end;
            if (s.kind == HALVES) used.get(s.index).removeIf(s.now::owns);
            if (!blame.get(level)) {
                skipped++;
                if (own.parts.size() > 1) own.parts.subList(0, own.parts.size() - 1).clear();
                all = blame;
                break;
            }
            all.or(blame);
        }
        if (all.get(level)) {
            all.or(s.needs);
            if (s.kind == HALVES) cut.add(s.whole);
            else if (s.kind == STRENGTH && ARCS) betweenArcs.put(s.index / 2, s.arc(0));
            else if (s.kind < PULL) (CASES ? cutCases : between).add(CODES * (s.index / 2) + 2 * (s.kind - 1) + s.index % 2);
        }
        s.open();
        levels.remove(level);
        all.clear(level);
        blame = all;
        remember(blame, own);
        return DEAD;
    }

    private int open(int length, Reason into) {
        levels.clear();
        cut.clear();
        cutCases.clear();
        between.clear();
        turns.clear();
        cutArcs.clear();
        betweenArcs.clear();
        forget();
        plain();
        return choose(length, into);
    }

    private int choose(int length, Reason into) {
        if (halted()) return OVER;
        if (together) {
            Split s = still(length);
            if (s != null) return split(length, into, s);
            together = false;
            if (solve(length)) {
                later(length);
                blame = needed(length);
                into.parts.add(leaf(length));
                whole();
                return DEAD;
            }
        }
        Split s = EARLY > 0.0 ? weak(length, EARLY) : null;
        if (s == null) s = next(length);
        if (s == null) s = kinds(length);
        if (s == null) s = weak(length, STRONG);
        if (s == null) s = pulled(length);
        if (s != null) return split(length, into, s);
        if (base > 0 || prefix) return FREE;
        s = returned(length);
        if (s == null && lander != null && unlanded >= FEW_LANDINGS) s = moving(length);
        if (s == null && ABSORBS && lander != null && unlanded >= FEW_LANDINGS) s = weak(length, WEAK);
        if (s != null) return split(length, into, s);
        ExactLandWay way = hand(length);
        if (lander != null && !lander.lands(way)) {
            unlanded++;
            boolean enough = order != null && STEP > 0.0 && ++landings >= MOST_LANDINGS;
            s = enough ? null : moving(length);
            if (s == null && !enough) s = weak(length, WEAK);
            if (s != null) return split(length, into, s);
            if (wideStart) {
                found = way;
                return FREE;
            }
            failed++;
            if (dice != null) {
                for (Spot o : spots.values()) if (o != null) o.liked = null;
                restart = true;
                return OVER;
            }
            if (order != null && STEP > 0.0 && way.reached > 0 && way.reached < length - 1) {
                leapTo = way.reached;
                return LATER;
            }
            blame = new BitSet();
            blame.set(0, levels.size());
            return DEAD;
        }
        found = way;
        return FREE;
    }

    private Split kinds(int length) {
        for (int t = base; t < length; t++) if (part[t].mixed) return new Split(HALVES, t, part[t]);
        return null;
    }

    private Split next(int length) {
        int best = -1;
        double most = 1.0e-6;
        for (int t = base; t < length; t++) {
            if (part[t].moves.length == 1) continue;
            double off = part[t].off(place(t, 0), place(t, 1), aim(t, 0), aim(t, 1));
            if (off <= 1.0e-6) continue;
            off = worth(HALVES, t, off);
            if (off <= most) continue;
            most = off;
            best = t;
        }
        if (best >= 0) return new Split(HALVES, best, part[best]);
        most = 1.0e-6;
        for (int i = 2 * base; i < 2 * length; i++) {
            if (!part[i / 2].creeps() || signs[i] != OPEN || !part[i / 2].step.free(i % 2)) continue;
            double go = solver.value[ExactChainSolver.CREEP][i - 2 * off];
            double held = solver.value[ExactChainSolver.HELD][i - 2 * off];
            double off = go * held >= 0.0 ? 0.0 : Math.min(Math.abs(go), Math.abs(held));
            if (off <= most) continue;
            most = off;
            best = i;
        }
        if (best >= 0 && MIXED_FIRST && part[best / 2].mixed) return new Split(HALVES, best / 2, part[best / 2]);
        if (best >= 0) return new Split(SIGN, best, null);
        most = 1.0e-9;
        for (int i = 2 * base; i < 2 * length; i++) {
            if (rests[i] != OPEN || moving[i] != OPEN || !slow(i)) continue;
            double d = Math.abs(drift(i));
            if (d <= 1.0e-9) continue;
            d = worth(REST, i, d);
            if (d <= most) continue;
            most = d;
            best = i;
        }
        if (best >= 0) return stills ? still(length) : new Split(REST, best, null);
        for (int i = 2 * base; i < 2 * length; i++) {
            double limit = part[i / 2].step.clamp;
            if (slides[i] != OPEN || !(limit < FAR) || part[i / 2].speed != null) continue;
            double drift = drift(i);
            double move = solver.value[ExactChainSolver.MOVE][i - 2 * off];
            double off = Math.min(Math.abs(drift), drift < 0.0 ? limit - move : limit + move);
            if (off <= most) continue;
            most = off;
            best = i;
        }
        return best < 0 ? null : new Split(SLIDE, best, null);
    }

    double place(int t, int axis) {
        return solver.value[ExactChainSolver.PLACE][2 * (t - off) + axis];
    }

    private double aim(int t, int axis) {
        return solver.value[part[t].creeps() && part[t].step.free(axis) ? ExactChainSolver.LAND : ExactChainSolver.WISH][2 * (t - off) + axis];
    }

    private ExactLandWay hand(int length) {
        ExactLandWay way = new ExactLandWay();
        if (rules.modes != null) {
            way.modes = new int[length];
            way.spots = new double[length][];
        }
        for (int t = 0; t < length; t++) {
            Move m = part[t].fitting(place(t, 0), place(t, 1), aim(t, 0), aim(t, 1));
            way.nodes.add(m.from);
            if (way.modes != null) {
                way.modes[t] = m.mode;
                way.spots[t] = new double[] {place(t, 0), place(t, 1)};
            }
            way.steps.add(m.webbed == null ? m.step : m.webbed);
            if (t + 1 == length) way.nodes.add(m.to);
        }
        way.free();
        for (int t = 0; t < length; t++) way.strength(t, least[t], push(t), StrictMath.atan2(solver.thrust[2 * (t - off) + 1], solver.thrust[2 * (t - off)]));
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) way.rests[axis][t] = rested(2 * t + axis);
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) if (slides[2 * t + axis] == RIGHT || slides[2 * t + axis] == LEFT) way.slides[axis][t] = slides[2 * t + axis];
        return way;
    }

    private int rested(int i) {
        if (moving[i] != OPEN && moving[i] != FITS) return moving[i] == RIGHT ? ExactLandWay.RISES : ExactLandWay.FALLS;
        return moving[i] == FITS || rests[i] == RESTS ? ExactLandWay.RESTS : ExactLandWay.OPEN;
    }

    private boolean halted() {
        return programs > most || late();
    }

    private boolean late() {
        return System.nanoTime() > deadline || stop != null && stop.getAsBoolean();
    }

    private void tell() {
        if (say == null || System.nanoTime() - told < 5_000_000_000L) return;
        told = System.nanoTime();
        say.accept(state());
        int[][] count = new int[problem.horizon + 1][5];
        List<Spot> all;
        synchronized (spots) {
            all = new ArrayList<Spot>(spots.values());
        }
        for (Spot p : all) {
            if (p == null) continue;
            int[] c = count[p.tick];
            c[0]++;
            c[1] += p.visits;
            if (p.edges == null) continue;
            c[2] += p.edges.length;
            for (Edge e : p.edges) {
                c[3] += e.cuts.size();
                c[4] += e.dead.size();
            }
        }
        StringBuilder line = new StringBuilder();
        for (int t = 1; t < count.length; t++) line.append(' ').append(t).append(':').append(count[t][0]).append('/').append(count[t][1]).append('/').append(count[t][2]).append('/').append(count[t][3]).append('/').append(count[t][4]);
        say.accept("  spots/visits/edges/cuts/dead" + line);
    }

    List<String> busiest(int most) {
        List<Spot> all = new ArrayList<Spot>();
        for (Spot s : spots.values()) if (s != null && s.edges != null) all.add(s);
        all.sort((a, b) -> Long.compare(b.visits, a.visits));
        List<String> out = new ArrayList<String>();
        for (Spot s : all.subList(0, Math.min(most, all.size()))) {
            out.add(String.format(Locale.ROOT, "SPOT tick %d visits %d y %.4f vy %.4f ground %s gait %d tiles %d box %s", s.tick, s.visits, s.y, s.vy, s.ground, s.gait, s.tiles.size(), brief(s.box)));
            for (Edge e : s.edges) {
                int[] claims = new int[6];
                for (double[][] rows : e.later.claims) claims[Math.min(5, rows.length)]++;
                out.add(String.format(Locale.ROOT, "  EDGE %sto %s push %.4f moves %d cuts %d claims %s options %d fixed %s after %s next %s", e.closed ? "closed " : "", e.to == null ? "goal" : String.format(Locale.ROOT, "y %.4f %s gait %d", e.to.y, e.to.ground, e.to.gait),
                        e.all.step.push, e.all.moves.length, e.cuts.size(), Arrays.toString(claims), e.later.options.size(), Arrays.toString(e.fixed), brief(e.all.after), brief(e.all.next)));
            }
        }
        return out;
    }

    private static String brief(double[] of) {
        StringBuilder out = new StringBuilder();
        for (double v : of) out.append(String.format(Locale.ROOT, out.length() == 0 ? "%.3f" : " %.3f", v));
        return out.toString();
    }

    String state() {
        return String.format(Locale.ROOT, "LEARN settled %d closed %d, programs %d (tests %d, rounds %.1f) refused %d covered %d visits %d spots %d expanded %d closed %d single %d merged %d lost %d deepest %d widest %d splits %s eases %d skipped %d refined %d jumps %d reused %d leaps %d checked %d wave %.1f parted %d heirs %d lent %d vain %d restarts %d placed %d turned %d whole %d sloped %d strangers %d seeds %d shut %d in %d programs %.1f s down to tick %d strange %d %s old places %d met %d wanted %d late %d of %d from tick %.1f limits %d of %d tails %d of %d ending %d of %d",
                settled, shut, programs, tests, programs == 0 ? 0.0 : (double) rounds / programs, refused, covered, visits, spots.size(), expanded, closed, single, merged, lost, deepest, widest, Arrays.toString(splits), eases, skipped, refined, jumps, reused, leaps, checked, wave, parted, heirs, lent, vain, restarts, placed, turned, joinedUp, sloped, strangers, seeds, seedShut, seedPrograms, seedSeconds, seedTick, strange, strangest, seedPlaces, seedMet, seedWanted, lates, lateAsked, lates == 0 ? 0.0 : (double) lateTicks / lates, solver.rowsKept, solver.rowsSeen, quickly, quicks, ended, endings);
    }
}
