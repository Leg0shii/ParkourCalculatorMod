package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class ExactLongHop {

    static final int OPEN = 0;
    static final int REFUSED = 1;
    static final int TIRED = 2;
    private static final int READY = 3;
    private static final int LONGEST = 40;
    private static final int CROWD = 12000;
    private static final int WIDE = 3000;
    private static final int DEEPER = Integer.getInteger("pkc.long.deeper", 0);
    private static final double SAFE = 1.0e-6;
    private static final double NEAR = 1.0e-7;
    private static final double CREEP = 1.0e-6;
    private static final double DEEP = 1.0e-4;
    private static final double[][] ROWS = new double[ExactLongBox.SIZE][];

    static {
        for (int i = 0; i < ROWS.length; i++) ROWS[i] = ExactLongLines.row(i);
    }

    private static final int CUTS = Integer.getInteger("pkc.long.cuts", 6);

    private static final class Link {
        ExactLong.Place from;
        ExactLong.Place to;
        double[] far;
        double push;
        double keep;
        double atX;
        double atZ;
        double clamp;
        int turnX;
        int turnZ;
        double[] post;
        double[] made;
        int sideX;
        int sideZ;
        double fast;

        boolean free() {
            return Double.isNaN(atX) && Double.isNaN(atZ) && Double.isNaN(clamp) && turnX == 0;
        }

        boolean ends(Link o) {
            return Double.compare(clamp, o.clamp) == 0 && turnX == o.turnX && turnZ == o.turnZ && keep == o.keep;
        }

        boolean like(Link o) {
            return keep == o.keep && Double.compare(atX, o.atX) == 0 && Double.compare(atZ, o.atZ) == 0 && Double.compare(clamp, o.clamp) == 0 && turnX == o.turnX && turnZ == o.turnZ;
        }
    }

    private static final class Shape {
        Link like;
        boolean mixed;
        boolean broken;
        final boolean[] stops = new boolean[2];
        final int[] side = new int[2];
        double fast;
    }

    private static final class Frame {
        int size;
        double[][] at;
        double[][] kept;
        double[][] after;
        int[][] extra;
        final List<double[]> more = new ArrayList<double[]>();
    }

    private static final class Begin {
        ExactLong.Place place;
        double[] set;
    }

    private final ExactLong run;
    private final ExactLong.Worker w;
    private final int most;
    private int left;
    private List<List<Link>> back;
    private List<List<Begin>> begins;
    private final double[] mid = new double[2];
    private double[] prices;
    static final boolean TELL = Boolean.getBoolean("pkc.long.lands");
    String lastPath = "";
    String lastOdd = "";
    long nodes;
    long lost;
    long programs;
    double nearest;
    int starts;

    ExactLongHop(ExactLong run, ExactLong.Worker w, int most) {
        this.run = run;
        this.w = w;
        this.most = most;
    }

    private static <T> Set<T> set() {
        return Collections.newSetFromMap(new IdentityHashMap<T, Boolean>());
    }

    private boolean anchor(ExactLong.Place p) {
        return p == run.first || p.key.ground || run.climbs(p);
    }

    private ExactLong.Place target(ExactLongTape.Edge edge) {
        return edge.target == null ? run.goalPlace : edge.target;
    }

    int check(ExactLong.Place to, int at) {
        left = most;
        nearest = Double.NEGATIVE_INFINITY;
        starts = 0;
        lastPath = "";
        int built = build(to, at, 1);
        int found = built == READY ? search() : built;
        if (found != OPEN || DEEPER == 0 || to.key.ground || at < Integer.getInteger("pkc.long.from", 0)) return found;
        left = most;
        built = build(to, at, DEEPER);
        return built == READY ? search() : built;
    }

    private int build(ExactLong.Place to, int at, int deep) {
        back = new ArrayList<List<Link>>();
        begins = new ArrayList<List<Begin>>();
        back.add(null);
        begins.add(new ArrayList<Begin>());
        Set<ExactLong.Place> now = set();
        now.add(to);
        int size = 0;
        for (int d = 1; !now.isEmpty(); d++) {
            List<Link> links = new ArrayList<Link>();
            List<Begin> own = new ArrayList<Begin>();
            Set<ExactLong.Place> then = set();
            Set<ExactLong.Place> sources = set();
            for (ExactLong.Place p : now) if (p.sources != null) synchronized (p) {
                for (ExactLong.Place q : p.sources) if (q.set != null && q.since <= at - d) sources.add(q);
            }
            for (ExactLong.Place q : sources) {
                double[] from = q.since == at - d && q.early != null ? q.early : q.set;
                if (!links(q, from, now, links, begins.get(d - 1))) return OPEN;
                if (at == d || d >= deep && anchor(q) || d == LONGEST || deep > 1 && size > WIDE) {
                    Begin begin = new Begin();
                    begin.place = q;
                    begin.set = from;
                    own.add(begin);
                } else then.add(q);
            }
            size += links.size();
            if (size > CROWD) return deep > 1 ? OPEN : TIRED;
            back.add(links);
            begins.add(own);
            now = then;
        }
        return begins.get(0).isEmpty() ? READY : OPEN;
    }

    private int search() {
        for (int d = 1; d < back.size(); d++) {
            if (begins.get(d).isEmpty()) continue;
            starts++;
            List<List<Link>> way = new ArrayList<List<Link>>();
            List<Link> open = new ArrayList<Link>();
            for (Begin begin : begins.get(d)) {
                Link link = new Link();
                link.to = begin.place;
                link.made = begin.set;
                link.far = new double[4];
                for (int i = 0; i < 4; i++) link.far[i] = ExactLongBox.support(begin.set, ExactLongLines.WALL_X[i], ExactLongLines.WALL_Z[i], 0.0, false);
                open.add(link);
            }
            way.add(open);
            for (int k = 1; k <= d; k++) way.add(back.get(d - k + 1));
            if (!spread(way)) continue;
            double[] all = hull(way.get(0));
            for (int axis = 0; axis < 2; axis++) mid[axis] = (all[axis * ExactLongBox.QUARTER] - all[(axis + 2) * ExactLongBox.QUARTER]) / 2;
            int found = branch(way, new ArrayList<int[]>(), null);
            if (found != REFUSED) return found;
        }
        return REFUSED;
    }

    private static double[] hull(List<Link> open) {
        double[] out = open.get(0).made.clone();
        for (int i = 1; i < open.size(); i++) ExactLongBox.join(out, open.get(i).made);
        return out;
    }

    private boolean links(ExactLong.Place q, double[] set, Set<ExactLong.Place> now, List<Link> out, List<Begin> again) {
        double speed = 0.0;
        for (int d = 0; d < ExactLongBox.SIDES; d += ExactLongBox.QUARTER) speed = Math.max(speed, set[ExactLongBox.SPEED + d]);
        ExactLongTape tape = run.tape(w, q, q.gait, speed, 0);
        tape.play(set, w.desk);
        for (ExactLongTape.Edge edge : tape.edges) {
            ExactLong.Place to = target(edge);
            double[] made = w.desk.value[edge.op];
            if (made == null || !now.contains(to)) continue;
            if (edge.moves == null) edge.moves = tape.moves(edge.op);
            for (ExactLongLines.Move move : edge.moves) {
                double[] before = move.before < 0 ? null : w.desk.value[move.before];
                if (move.plain && before == null) continue;
                if (!move.plain || move.keepX != move.keepZ) {
                    if (TELL && q.key.ground && !to.key.ground) lastOdd = name(q) + " to " + name(to) + " " + tape.path(edge.op);
                    if (to == run.goalPlace || to.set == null) return false;
                    Begin begin = new Begin();
                    begin.place = to;
                    begin.set = to.set;
                    boolean known = false;
                    for (Begin b : again) known |= b.place == to;
                    if (!known) again.add(begin);
                    continue;
                }
                for (int turn = 0; turn < (move.creeps ? 4 : 1); turn++) {
                int turnX = move.creeps ? (turn & 1) == 0 ? 1 : -1 : 0;
                int turnZ = move.creeps ? (turn & 2) == 0 ? 1 : -1 : 0;
                if (move.creeps && (ExactLongBox.support(before, turnX, 0, 0.0, true) < 0.0 || ExactLongBox.support(before, 0, turnZ, 0.0, true) < 0.0)) continue;
                Link link = new Link();
                link.turnX = turnX;
                link.turnZ = turnZ;
                link.from = q;
                link.to = to;
                link.far = move.creeps ? new double[] {ExactLongBox.support(made, 1, 0, 0.0, false), ExactLongBox.support(made, -1, 0, 0.0, false), ExactLongBox.support(made, 0, 1, 0.0, false), ExactLongBox.support(made, 0, -1, 0.0, false)}
                    : ExactLongLines.walls(move, before, made);
                link.push = Double.isNaN(move.clamp) ? ExactLongLines.pushed(move, set) : move.clamp * 1.4143;
                link.clamp = move.clamp;
                link.keep = move.keepX;
                link.atX = move.atX;
                link.atZ = move.atZ;
                link.fast = speed + link.push;
                link.sideX = Double.isNaN(move.atX) ? 0 : side(before, 0, move.atX);
                link.sideZ = Double.isNaN(move.atZ) ? 0 : side(before, 1, move.atZ);
                link.post = link.far;
                link.made = made.clone();
                if (link.sideX != 0 || link.sideZ != 0 || !Double.isNaN(move.atX) || !Double.isNaN(move.atZ)) {
                    link.post = link.far.clone();
                    for (int i = 0; i < 4; i++) if (!Double.isNaN(i < 2 ? move.atX : move.atZ)) link.post[i] = ExactLongBox.support(made, ExactLongLines.WALL_X[i], ExactLongLines.WALL_Z[i], 0.0, false);
                }
                out.add(link);
                }
            }
        }
        return true;
    }

    private static int side(double[] before, int axis, double at) {
        int x = axis == 0 ? 1 : 0;
        if (-ExactLongBox.support(before, -x, x - 1, 1.0, false) >= at - NEAR) return 1;
        return ExactLongBox.support(before, x, 1 - x, 1.0, false) <= at + NEAR ? -1 : 0;
    }

    private static boolean spread(List<List<Link>> way) {
        int n = way.size() - 1;
        Set<ExactLong.Place> now = null;
        for (int k = 0; k <= n; k++) {
            List<Link> kept = new ArrayList<Link>();
            Set<ExactLong.Place> then = set();
            for (Link link : way.get(k)) {
                if (now != null && !now.contains(link.from)) continue;
                kept.add(link);
                then.add(link.to);
            }
            if (kept.isEmpty()) return false;
            way.set(k, kept);
            now = then;
        }
        now = null;
        for (int k = n; k >= 0; k--) {
            List<Link> kept = new ArrayList<Link>();
            Set<ExactLong.Place> then = set();
            for (Link link : way.get(k)) {
                if (now != null && !now.contains(link.to)) continue;
                kept.add(link);
                then.add(link.from);
            }
            if (kept.isEmpty()) return false;
            way.set(k, kept);
            now = then;
        }
        return true;
    }

    private static List<List<Link>> ends(List<Link> links) {
        List<List<Link>> out = new ArrayList<List<Link>>();
        for (Link link : links) {
            List<Link> own = null;
            for (List<Link> list : out) if (list.get(0).ends(link)) own = list;
            if (own == null) out.add(own = new ArrayList<Link>());
            own.add(link);
        }
        return out;
    }

    private static Shape shape(List<Link> links, boolean last) {
        Shape out = new Shape();
        out.like = links.get(0);
        for (Link link : links) {
            out.mixed |= !last && !link.like(out.like);
            out.broken |= !link.ends(out.like);
            out.fast = Math.max(out.fast, link.fast);
        }
        if (!out.mixed) return out;
        for (int axis = 0; axis < 2; axis++) {
            boolean unknown = false;
            for (Link link : links) {
                if (Double.isNaN(axis == 0 ? link.atX : link.atZ)) continue;
                int side = axis == 0 ? link.sideX : link.sideZ;
                unknown |= side == 0 || out.stops[axis] && side != out.side[axis];
                out.stops[axis] = true;
                out.side[axis] = side;
            }
            if (unknown) out.side[axis] = 0;
        }
        return out;
    }

    private int branch(List<List<Link>> way, List<int[]> known, Node parent) {
        nodes++;
        if (--left <= 0) return TIRED;
        int n = way.size() - 1;
        for (int k = 1; k <= n; k++) {
            if (!shape(way.get(k), k == n).broken) continue;
            for (List<Link> part : ends(way.get(k))) {
                List<List<Link>> next = new ArrayList<List<Link>>(way);
                next.set(k, part);
                if (!spread(next)) continue;
                int found = branch(next, known, parent);
                if (found != REFUSED) return found;
            }
            return REFUSED;
        }
        List<int[]> cuts = new ArrayList<int[]>(known);
        Node node = node(way, n, cuts, parent);
        if (node.prices == null && node.sure >= 0.0 && !cuts.isEmpty()) {
            cuts.clear();
            node = node(way, n, cuts, null);
        }
        for (int turn = 0; ; turn++) {
            if (node.sure < 0.0) {
                nearest = Math.max(nearest, node.sure);
                return REFUSED;
            }
            if (node.prices == null) {
                lost++;
                return OPEN;
            }
            prices = node.prices;
            if (turn >= CUTS) break;
            List<int[]> more = cuts(node.frame, way, n, values(node.frame));
            if (more.isEmpty()) break;
            double sure = node.sure;
            int size = cuts.size();
            for (int[] cut : more) {
                line(node, cut(node.frame, way, cut[0], cut[1]), node.program.n, false, true);
                cuts.add(cut);
            }
            programs++;
            rate(node, n, node.program.run());
            if (node.prices != null || node.sure < 0.0) continue;
            lost++;
            node.prices = prices;
            node.sure = sure;
            while (cuts.size() > size) cuts.remove(cuts.size() - 1);
            break;
        }
        double sure = node.sure;
        Frame frame = node.frame;
        double[] value = values(frame);
        double[][] at = new double[n + 1][2];
        at[0][0] = value[0];
        at[0][1] = value[1];
        for (int k = 1; k <= n; k++) for (int axis = 0; axis < 2; axis++) at[k][axis] = dot(frame.at[2 * k + axis], value);
        int worst = -1;
        double most = NEAR;
        Link nearest = null;
        for (int k = 0; k <= n; k++) {
            boolean mixed = k > 0 && shape(way.get(k), k == n).mixed;
            double best = Double.POSITIVE_INFINITY;
            Link own = null;
            for (Link link : way.get(k)) {
                double miss = mixed ? miss(frame, value, link, k, at[k]) : outside(link.far, at[k]);
                if (miss >= best) continue;
                best = miss;
                own = link;
            }
            if (best > most) {
                most = best;
                worst = k;
                nearest = mixed ? own : null;
            }
        }
        if (worst < 0) {
            if (TELL) tell(way, at, sure);
            return OPEN;
        }
        List<List<Link>> chain = chain(way, frame, value, at);
        if (chain != null) {
            Node one = node(chain, n, cuts, null);
            left--;
            if (one.prices != null && one.sure > NEAR) {
                return OPEN;
            }
        }
        if (nearest != null) {
            double tile = Double.POSITIVE_INFINITY;
            for (Link link : way.get(worst)) tile = Math.min(tile, outside(link.post, at[worst]));
            if (tile > 0.5 * most) nearest = null;
        }
        List<List<Link>> parts;
        if (nearest == null) parts = split(way.get(worst), at[worst]);
        else {
            parts = new ArrayList<List<Link>>();
            parts.add(new ArrayList<Link>());
            parts.add(new ArrayList<Link>());
            for (Link link : way.get(worst)) parts.get(link.like(nearest) ? 0 : 1).add(link);
        }
        if (parts == null) {
            lost++;
            return OPEN;
        }
        for (List<Link> part : parts) {
            List<List<Link>> next = new ArrayList<List<Link>>(way);
            next.set(worst, part);
            if (!spread(next)) continue;
            int found = branch(next, cuts, node);
            if (found != REFUSED) return found;
        }
        return REFUSED;
    }

    private List<List<Link>> chain(List<List<Link>> way, Frame frame, double[] value, double[][] at) {
        int n = way.size() - 1;
        Map<ExactLong.Place, Double> now = new IdentityHashMap<ExactLong.Place, Double>();
        List<Map<ExactLong.Place, Link>> best = new ArrayList<Map<ExactLong.Place, Link>>();
        for (int k = 0; k <= n; k++) {
            boolean mixed = k > 0 && shape(way.get(k), k == n).mixed;
            Map<ExactLong.Place, Double> then = new IdentityHashMap<ExactLong.Place, Double>();
            Map<ExactLong.Place, Link> own = new IdentityHashMap<ExactLong.Place, Link>();
            for (Link link : way.get(k)) {
                Double before = k == 0 ? Double.valueOf(0.0) : now.get(link.from);
                if (before == null) continue;
                double sum = before + Math.max(0.0, mixed ? miss(frame, value, link, k, at[k]) : outside(link.far, at[k]));
                Double known = then.get(link.to);
                if (known != null && known <= sum) continue;
                then.put(link.to, sum);
                own.put(link.to, link);
            }
            best.add(own);
            now = then;
        }
        ExactLong.Place end = null;
        for (Map.Entry<ExactLong.Place, Double> e : now.entrySet()) if (end == null || e.getValue() < now.get(end)) end = e.getKey();
        if (end == null) return null;
        List<List<Link>> out = new ArrayList<List<Link>>(way);
        for (int k = n; k >= 0; k--) {
            Link link = best.get(k).get(end);
            out.set(k, Collections.singletonList(link));
            end = link.from;
        }
        return out;
    }

    private static double miss(Frame frame, double[] value, Link link, int k, double[] at) {
        double out = outside(link.post, at);
        for (int axis = 0; axis < 2; axis++) {
            int own = frame.extra[k][axis];
            if (own < 0) continue;
            double stop = axis == 0 ? link.atX : link.atZ;
            if (Double.isNaN(stop)) out = Math.max(out, Math.max(Math.abs(value[own]), Math.abs(value[own + 1])));
            else out = Math.max(out, Math.max(Math.abs(at[axis] - stop), Math.abs(dot(frame.kept[2 * k + axis], value))));
        }
        return out;
    }

    private static double dot(double[] a, double[] b) {
        double out = 0.0;
        for (int i = 0; i < b.length; i++) out += a[i] * b[i];
        return out;
    }

    private void tell(List<List<Link>> way, double[][] at, double room) {
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "PATH ticks %d room %.4f v %.3f %.3f", way.size() - 1, room, prices[2], prices[3]));
        for (int k = 0; k < way.size(); k++) {
            Link link = way.get(k).get(0);
            out.append(String.format(java.util.Locale.ROOT, " | %s%.3f %.3f %.3f of %d", link.to.key.ground ? "g" : run.climbs(link.to) ? "l" : "", at[k][0], link.to.low, at[k][1], way.get(k).size()));
            if (k > 0 && !link.free()) out.append(" stop ").append(link.atX).append(" ").append(link.atZ);
        }
        lastPath = out + (way.get(0).get(0).to.key.ground ? "" : " ODD " + lastOdd);
    }

    private static String name(ExactLong.Place p) {
        return p.tile == null ? "goal" : String.format(java.util.Locale.ROOT, "%.3f %.3f %.3f %.3f", p.tile.x0, p.low, p.tile.z0, p.vy);
    }

    private static double outside(double[] far, double[] p) {
        double out = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) out = Math.max(out, ExactLongLines.WALL_X[i] * p[0] + ExactLongLines.WALL_Z[i] * p[1] - far[i]);
        return out;
    }

    private static double[] around(List<Link> links, boolean post) {
        double[] out = new double[4];
        Arrays.fill(out, Double.NEGATIVE_INFINITY);
        for (Link link : links) for (int i = 0; i < 4; i++) out[i] = Math.max(out[i], (post ? link.post : link.far)[i]);
        return out;
    }

    private static List<List<Link>> split(List<Link> links, double[] p) {
        List<List<Link>> best = null;
        double value = 0.0;
        for (int i = 0; i < 4; i++) {
            TreeSet<Double> lines = new TreeSet<Double>();
            for (Link link : links) lines.add(link.far[i]);
            for (double line : lines) {
                List<Link> low = new ArrayList<Link>();
                List<Link> high = new ArrayList<Link>();
                for (Link link : links) (link.far[i] <= line + 1.0e-9 ? low : high).add(link);
                if (high.isEmpty()) continue;
                double a = Math.max(0.0, outside(around(low, false), p));
                double b = Math.max(0.0, outside(around(high, false), p));
                double own = Math.min(a, b) * 1000.0 + a + b;
                if (own <= value + 1.0e-12) continue;
                value = own;
                best = new ArrayList<List<Link>>();
                best.add(a <= b ? low : high);
                best.add(a <= b ? high : low);
            }
        }
        if (best != null) return best;
        Link near = null;
        for (Link link : links) if (near == null || outside(link.far, p) < outside(near.far, p)) near = link;
        List<Link> one = new ArrayList<Link>();
        List<Link> rest = new ArrayList<Link>();
        for (Link link : links) (link == near ? one : rest).add(link);
        if (rest.isEmpty()) return null;
        best = new ArrayList<List<Link>>();
        best.add(one);
        best.add(rest);
        return best;
    }

    private Frame frame(List<List<Link>> way, int n) {
        Frame out = new Frame();
        Shape[] shapes = new Shape[n + 1];
        out.size = 5 + 2 * n;
        for (int k = 1; k <= n; k++) {
            shapes[k] = shape(way.get(k), k == n);
            if (shapes[k].broken) return null;
            if (shapes[k].like.turnX != 0) out.size += 4;
            if (shapes[k].mixed) out.size += (shapes[k].stops[0] ? 2 : 0) + (shapes[k].stops[1] ? 2 : 0);
        }
        int size = out.size;
        int own = 4 + 2 * n;
        out.at = new double[2 * n + 2][];
        out.kept = new double[2 * n + 2][];
        out.after = new double[4 * n + 4][];
        out.extra = new int[n + 1][];
        double[][] s = new double[4][size];
        for (int r = 0; r < 4; r++) s[r][r] = 1.0;
        for (int k = 1; k <= n; k++) {
            Link like = shapes[k].like;
            double[] stop = {like.atX, like.atZ};
            int[] turn = {like.turnX, like.turnZ};
            int[] side = shapes[k].mixed ? shapes[k].side : new int[] {like.sideX, like.sideZ};
            out.extra[k] = new int[] {-1, -1};
            if (k > 1) for (int r = 0; r < 4; r++) out.after[4 * (k - 1) + r] = s[r].clone();
            for (int axis = 0; axis < 2; axis++) {
                double[] v = s[2 + axis];
                double[] p = s[axis];
                if (!Double.isNaN(like.clamp)) Arrays.fill(v, 0.0);
                v[4 + 2 * (k - 1) + axis] += 1.0;
                if (turn[axis] != 0) {
                    double[] full = v.clone();
                    for (int part = 0; part < 2; part++) {
                        double[] least = new double[size];
                        least[own + part] = -turn[axis];
                        double[] most = new double[size];
                        for (int c = 0; c < size; c++) most[c] = -turn[axis] * full[c];
                        most[own + part] += turn[axis];
                        out.more.add(least);
                        out.more.add(most);
                    }
                    p[own] += 1.0;
                    Arrays.fill(v, 0.0);
                    v[own + 1] = like.keep;
                    own += 2;
                    out.at[2 * k + axis] = p.clone();
                    continue;
                }
                for (int c = 0; c < size; c++) p[c] += v[c];
                if (shapes[k].mixed) {
                    if (shapes[k].stops[axis]) {
                        out.extra[k][axis] = own;
                        p[own] -= 1.0;
                        v[own + 1] -= 1.0;
                        double fast = shapes[k].fast;
                        if (side[axis] == 0) {
                            for (int part = 0; part < 2; part++) for (int sign = -1; sign < 2; sign += 2) out.more.add(row(size, own + part, sign, -1, 0, -fast));
                        } else {
                            out.more.add(row(size, own, -side[axis], -1, 0, 0.0));
                            out.more.add(row(size, own, side[axis], own + 1, -side[axis], 0.0));
                            out.more.add(row(size, own + 1, side[axis], -1, 0, -fast));
                        }
                        own += 2;
                    }
                    out.at[2 * k + axis] = p.clone();
                    for (int c = 0; c < size; c++) v[c] *= like.keep;
                    out.kept[2 * k + axis] = v.clone();
                    continue;
                }
                out.at[2 * k + axis] = p.clone();
                boolean held = k < n && !Double.isNaN(stop[axis]);
                for (int c = 0; c < size; c++) v[c] = held ? 0.0 : v[c] * like.keep;
                if (!held) continue;
                if (side[axis] != 0) {
                    double[] over = new double[size];
                    for (int c = 0; c < size; c++) over[c] = -side[axis] * p[c];
                    over[size - 1] += side[axis] * stop[axis];
                    out.more.add(over);
                }
                Arrays.fill(p, 0.0);
                p[size - 1] = stop[axis];
            }
        }
        return out;
    }

    private static double[] row(int size, int a, double x, int b, double y, double constant) {
        double[] out = new double[size];
        out[a] += x;
        if (b >= 0) out[b] += y;
        out[size - 1] = constant;
        return out;
    }

    private double[] values(Frame frame) {
        double[] value = new double[frame.size];
        System.arraycopy(prices, 0, value, 0, frame.size - 1);
        value[0] += middle(0);
        value[1] += middle(1);
        value[frame.size - 1] = 1.0;
        return value;
    }

    private double middle(int axis) {
        return mid[axis];
    }

    private static double[] cut(Frame frame, List<List<Link>> way, int k, int i) {
        double[] row = ROWS[i];
        double[] out = new double[frame.size];
        for (int r = 0; r < 4; r++) if (row[r] != 0.0) for (int c = 0; c < frame.size; c++) out[c] += row[r] * frame.after[4 * k + r][c];
        double most = Double.NEGATIVE_INFINITY;
        for (Link link : way.get(k)) most = Math.max(most, link.made[i]);
        out[frame.size - 1] -= most;
        return out;
    }

    private static List<int[]> cuts(Frame frame, List<List<Link>> way, int n, double[] value) {
        List<int[]> out = new ArrayList<int[]>();
        double[] state = new double[4];
        for (int k = 1; k < n; k++) {
            for (int r = 0; r < 4; r++) state[r] = dot(frame.after[4 * k + r], value);
            int worst = -1;
            double miss = DEEP;
            for (int i = 0; i < ExactLongBox.SIZE; i++) {
                double[] row = ROWS[i];
                double sum = 0.0;
                for (int r = 0; r < 4; r++) sum += row[r] * state[r];
                double most = Double.NEGATIVE_INFINITY;
                for (Link link : way.get(k)) most = Math.max(most, link.made[i]);
                if (sum - most <= miss) continue;
                miss = sum - most;
                worst = i;
            }
            if (worst >= 0) out.add(new int[] {k, worst});
        }
        return out;
    }

    private static final class Node {
        Frame frame;
        ExactLongProgram program;
        double[] like;
        double[] real;
        double[] prices;
        double sure;
        int fixed;
        double[] push;

        void real(int c, double value) {
            if (c >= real.length) real = Arrays.copyOf(real, 2 * c + 16);
            real[c] = value;
        }
    }

    private double[] like(List<List<Link>> way, int n) {
        double[] out = new double[11 * n];
        for (int k = 1; k <= n; k++) {
            Shape own = shape(way.get(k), k == n);
            Link like = own.like;
            boolean at = !own.mixed && !(k == n);
            int c = 11 * (k - 1);
            out[c] = own.mixed ? 1 : 0;
            out[c + 1] = own.mixed && own.stops[0] ? 1 : 0;
            out[c + 2] = own.mixed && own.stops[1] ? 1 : 0;
            out[c + 3] = own.mixed ? own.side[0] : at ? like.sideX : 0;
            out[c + 4] = own.mixed ? own.side[1] : at ? like.sideZ : 0;
            out[c + 5] = at ? like.atX : Double.NaN;
            out[c + 6] = at ? like.atZ : Double.NaN;
            out[c + 7] = like.turnX;
            out[c + 8] = like.turnZ;
            out[c + 9] = like.clamp;
            out[c + 10] = like.keep;
        }
        return out;
    }

    private Node node(List<List<Link>> way, int n, List<int[]> cuts, Node parent) {
        Node node = new Node();
        Frame frame = node.frame = frame(way, n);
        node.like = like(way, n);
        List<double[]> more = frame.more;
        double[] start = hull(way.get(0));
        int size = frame.size;
        int box = ExactLongBox.SIZE;
        int round = ExactLongLines.ROUND;
        node.fixed = box + 4 * n + more.size() + round * n;
        boolean warm = parent != null && parent.program.n == node.fixed + cuts.size() && Arrays.equals(node.like, parent.like);
        ExactLongProgram p = node.program = warm ? parent.program.copy() : new ExactLongProgram(size, node.fixed + cuts.size() + 2 * size);
        node.real = new double[p.cost.length];
        int c = 0;
        for (int i = 0; i < box; i++, c++) {
            double[] row = ROWS[i];
            node.real(c, start[i]);
            double cost = start[i] - row[0] * middle(0) - row[1] * middle(1);
            if (warm) p.cost[c] = cost;
            else {
                double[] own = new double[size];
                System.arraycopy(row, 0, own, 0, 4);
                p.put(own, cost);
            }
        }
        node.push = new double[n + 1];
        for (int k = 1; k <= n; k++) {
            double[] far = around(way.get(k), shape(way.get(k), k == n).mixed);
            for (Link link : way.get(k)) node.push[k] = Math.max(node.push[k], link.push);
            for (int i = 0; i < 4; i++, c++) {
                double[] row = frame.at[2 * k + (i >> 1)];
                double sign = i % 2 == 0 ? 1.0 : -1.0;
                node.real(c, far[i] - sign * row[size - 1]);
                double cost = node.real[c] - sign * (row[0] * middle(0) + row[1] * middle(1));
                if (warm) p.cost[c] = cost;
                else {
                    double[] own = new double[size];
                    for (int r = 0; r < size - 1; r++) own[r] = sign * row[r];
                    own[size - 1] = 1.0;
                    p.put(own, cost);
                }
            }
        }
        for (double[] row : more) line(node, row, c++, warm, false);
        for (int k = 1; k <= n; k++) for (int d = 0; d < round; d++, c++) {
            if (warm) p.cost[c] = node.push[k];
            else {
                double[] own = new double[size];
                own[4 + 2 * (k - 1)] = ExactLongLines.TURN_X[d];
                own[5 + 2 * (k - 1)] = ExactLongLines.TURN_Z[d];
                p.put(own, node.push[k]);
            }
        }
        for (int[] cut : cuts) line(node, cut(frame, way, cut[0], cut[1]), c++, warm, false);
        programs++;
        rate(node, n, warm ? p.again() : p.start(size - 1));
        if (node.prices == null && node.sure >= 0.0 && warm) return node(way, n, cuts, null);
        return node;
    }

    private void line(Node node, double[] row, int c, boolean warm, boolean later) {
        int size = node.frame.size;
        node.real(c, CREEP - row[size - 1]);
        double cost = node.real[c] - row[0] * middle(0) - row[1] * middle(1);
        if (warm) {
            node.program.cost[c] = cost;
            return;
        }
        double[] own = row.clone();
        own[size - 1] = 1.0;
        if (later) node.program.add(own, cost);
        else node.program.put(own, cost);
    }

    private void rate(Node node, int n, boolean solved) {
        node.prices = null;
        node.sure = 0.0;
        if (!solved) return;
        ExactLongProgram p = node.program;
        double[] found = p.shares();
        double sum = 0.0;
        for (int c = 0; c < p.n; c++) sum += found[c] * p.cost[c];
        if (sum >= -SAFE) {
            node.prices = p.prices();
            node.sure = Math.max(0.0, sum);
            return;
        }
        int size = p.m;
        int round = node.fixed - ExactLongLines.ROUND * n;
        double sure = 0.0;
        double[] line = new double[size];
        for (int c = 0; c < p.n; c++) {
            if (found[c] <= 0.0 || c >= round && c < node.fixed) continue;
            sure += found[c] * node.real[c];
            for (int r = 0; r < size; r++) line[r] += found[c] * p.column[c][r];
        }
        for (int r = 0; r < 4; r++) sure += Math.abs(line[r]) * (r < 2 ? 1.0e5 : 100.0);
        for (int k = 1; k <= n; k++) sure += node.push[k] * Math.hypot(line[4 + 2 * (k - 1)], line[5 + 2 * (k - 1)]) * (1.0 + 1.0e-12);
        for (int r = 4 + 2 * n; r < size - 1; r++) sure += Math.abs(line[r]) * 100.0;
        if (sure < -SAFE) node.sure = sure;
    }
}
