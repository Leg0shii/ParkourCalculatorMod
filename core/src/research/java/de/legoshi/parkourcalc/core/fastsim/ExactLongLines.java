package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ExactLongLines {

    static final double[] REFUSED = new double[0];
    private static final double OPEN = Double.POSITIVE_INFINITY;
    private static final double SAFE = 1.0e-6;
    private static final double WORTH = 2.0e-3;
    static final double SLOW = 0.005;
    private static final double SAME = 1.0e-9;
    static final int ROUND = 32;
    private static final boolean TOLD = Boolean.getBoolean("pkc.long.told");
    static final int[] WALL_X = {1, -1, 0, 0};
    static final int[] WALL_Z = {0, 0, 1, -1};

    static final double[] TURN_X = new double[ROUND];
    static final double[] TURN_Z = new double[ROUND];

    static {
        for (int d = 0; d < ROUND; d++) {
            TURN_X[d] = StrictMath.cos(2.0 * StrictMath.PI * d / ROUND);
            TURN_Z[d] = StrictMath.sin(2.0 * StrictMath.PI * d / ROUND);
        }
    }

    private static final class Chain {
        final int ticks;
        final long[] kind;
        final double[] keep;
        final double[][] walls;
        final double[][] line;
        final int[] slot;
        double[] start;
        double spare;

        Chain(int ticks) {
            this.ticks = ticks;
            kind = new long[ticks + 1];
            keep = new double[ticks + 1];
            walls = new double[ticks + 1][4];
            line = new double[ticks + 1][4];
            slot = new int[ticks + 1];
        }

        void close() {
            for (int k = ticks - 1; k >= 0; k--) {
                double[] after = line[k + 1];
                double[] own = line[k];
                double[] wall = walls[k + 1];
                own[0] = after[0] - wall[0] + wall[1];
                own[1] = after[1] - wall[2] + wall[3];
                own[2] = own[0] + keep[k + 1] * after[2];
                own[3] = own[1] + keep[k + 1] * after[3];
            }
        }
    }

    private static final class Level {
        final List<int[]> live = new ArrayList<int[]>();
        final List<int[]> ends = new ArrayList<int[]>();
        final List<int[]> begins = new ArrayList<int[]>();
    }

    private static final Level NONE = new Level();

    static final class Mark {
        final ExactLongLines owner;
        final int size;
        private final Level level;

        private Mark(ExactLongLines owner, int size, Level level) {
            this.owner = owner;
            this.size = size;
            this.level = level;
        }
    }

    static final class Move {
        double push;
        double keepX;
        double keepZ;
        boolean slow;
        boolean creeps;
        double clamp = Double.NaN;
        boolean plain;
        boolean stopX;
        boolean stopZ;
        double atX = Double.NaN;
        double atZ = Double.NaN;
        int before;

        boolean plain() {
            return plain && !creeps && Double.isNaN(clamp);
        }

        Move copy() {
            Move o = new Move();
            o.push = push;
            o.keepX = keepX;
            o.keepZ = keepZ;
            o.slow = slow;
            o.creeps = creeps;
            o.clamp = clamp;
            o.plain = plain;
            o.stopX = stopX;
            o.stopZ = stopZ;
            o.before = before;
            o.atX = atX;
            o.atZ = atZ;
            return o;
        }
    }

    private final List<Chain> chains = new ArrayList<Chain>();
    private final Map<Long, Level> levels = new HashMap<Long, Level>();
    private static final int PLAYS = 4000;
    private List<java.util.Set<ExactLong.Place>> useful;
    private int plays;
    private double room;
    long asked;
    int open;
    int shut;
    int given;

    private static long kind(ExactLong.Place p) {
        long h = p.key.y * 0x9E3779B97F4A7C15L + p.key.vy;
        h = (h ^ h >>> 29) * 0xBF58476D1CE4E5B9L + p.key.scale * 2L + (p.key.ground ? 1L : 0L);
        return h ^ h >>> 32;
    }

    int size() {
        return chains.size();
    }

    private Level level(ExactLong.Place p) {
        Mark mark = p.mark;
        if (mark != null && mark.owner == this && mark.size == chains.size()) return mark.level;
        Level found = levels.get(kind(p));
        mark = new Mark(this, chains.size(), found == null ? NONE : found);
        p.mark = mark;
        return mark.level;
    }

    boolean active(ExactLong.Place from) {
        Level level = level(from);
        return !level.live.isEmpty() || !level.begins.isEmpty();
    }

    private void add(Chain chain) {
        int id = chains.size();
        chains.add(chain);
        for (int k = 0; k <= chain.ticks; k++) {
            Level level = levels.computeIfAbsent(chain.kind[k], any -> new Level());
            if (k == 0) level.begins.add(new int[] {id, 0});
            else if (k == chain.ticks) level.ends.add(new int[] {id, k});
            else {
                chain.slot[k] = level.live.size();
                level.live.add(new int[] {id, k});
            }
        }
    }

    boolean within(ExactLong.Place to, double[] a, double[] b) {
        int n = level(to).live.size();
        for (int i = 0; i < n; i++) {
            double own = a == null || i >= a.length ? OPEN : a[i];
            double other = b == null || i >= b.length ? OPEN : b[i];
            if (own > other + 1.0e-12) return false;
        }
        return true;
    }

    static double[] join(double[] a, double[] b) {
        if (a == null || b == null) return null;
        double[] o = new double[Math.min(a.length, b.length)];
        for (int i = 0; i < o.length; i++) o[i] = Math.max(a[i], b[i]);
        return o;
    }

    static void inflate(double[] a, double slop) {
        if (a == null) return;
        for (int i = 0; i < a.length; i++) a[i] += slop;
    }

    double[] next(ExactLong.Place from, double[] set, double[] lines, ExactLongTape tape, ExactLongTape.Edge edge, ExactLongTape.Desk desk) {
        Level to = level(edge.target);
        if (to.live.isEmpty() && to.ends.isEmpty()) return null;
        level(from);
        double[] made = desk.value[edge.op];
        for (int[] end : to.ends) {
            if (value(from, set, lines, tape, edge, desk, made, chains.get(end[0]), end[1]) < -SAFE) return REFUSED;
        }
        if (to.live.isEmpty()) return null;
        double[] out = new double[to.live.size()];
        for (int i = 0; i < out.length; i++) {
            int[] own = to.live.get(i);
            Chain chain = chains.get(own[0]);
            out[i] = Math.min(value(from, set, lines, tape, edge, desk, made, chain, own[1]), split(made, chain.line[own[1]]));
        }
        return out;
    }

    private static double split(double[] set, double[] line) {
        double best = OPEN;
        for (double lead : ExactLongBox.LEAD) {
            double sum = ExactLongBox.support(set, line[0], line[1], lead, false) + ExactLongBox.support(set, line[2] - lead * line[0], line[3] - lead * line[1], 0.0, true);
            best = Math.min(best, sum);
        }
        return best;
    }

    private static double start(double[] set, Chain chain) {
        double best = split(set, chain.line[0]);
        double sum = chain.spare;
        for (int i = 0; i < chain.start.length; i++) if (chain.start[i] > 0.0) sum += chain.start[i] * set[i];
        return Math.min(best, sum);
    }

    private double value(ExactLong.Place from, double[] set, double[] lines, ExactLongTape tape, ExactLongTape.Edge edge, ExactLongTape.Desk desk, double[] made, Chain chain, int k) {
        if (chain.kind[k - 1] != kind(from)) return OPEN;
        double own;
        if (k == 1) own = start(set, chain);
        else {
            int slot = chain.slot[k - 1];
            own = lines == null || slot >= lines.length ? split(set, chain.line[k - 1]) : lines[slot];
        }
        if (own == OPEN) return OPEN;
        if (edge.moves == null) edge.moves = tape.moves(edge.op);
        double[] line = chain.line[k - 1];
        double[] wall = chain.walls[k];
        double size = Math.hypot(line[2], line[3]);
        double most = Double.NEGATIVE_INFINITY;
        for (Move move : edge.moves) {
            if (!move.plain()) return OPEN;
            double[] before = desk.value[move.before];
            if (before == null) continue;
            if (k < chain.ticks && (move.stopX || move.stopZ || Math.abs(move.keepX - chain.keep[k]) > SAME || Math.abs(move.keepZ - chain.keep[k]) > SAME)) return OPEN;
            double sum = own + move.push * size * (1.0 + 1.0e-12);
            if (move.slow) sum += SLOW * (slows(set, 0) ? Math.abs(line[2]) : 0.0) + SLOW * (slows(set, 1) ? Math.abs(line[3]) : 0.0);
            for (int w = 0; w < 4; w++) {
                if (wall[w] <= 0.0) continue;
                double far = ExactLongBox.support(before, WALL_X[w], WALL_Z[w], 1.0, false);
                if (!(w < 2 ? move.stopX : move.stopZ)) far = Math.min(far, ExactLongBox.support(made, WALL_X[w], WALL_Z[w], 0.0, false));
                sum += wall[w] * far;
            }
            most = Math.max(most, sum);
        }
        return most == Double.NEGATIVE_INFINITY ? OPEN : most;
    }

    static double pushed(Move move, double[] set) {
        if (!move.slow) return move.push;
        boolean x = slows(set, 0);
        boolean z = slows(set, 1);
        return move.push + (x && z ? 1.5 * SLOW : x || z ? SLOW : 0.0);
    }

    static double[] walls(Move move, double[] before, double[] made) {
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            out[i] = ExactLongBox.support(before, WALL_X[i], WALL_Z[i], 1.0, false);
            if (!(i < 2 ? move.stopX : move.stopZ)) out[i] = Math.min(out[i], ExactLongBox.support(made, WALL_X[i], WALL_Z[i], 0.0, false));
        }
        return out;
    }

    private static boolean slows(double[] set, int axis) {
        int up = ExactLongBox.SPEED + axis * ExactLongBox.QUARTER;
        return set[up] > -SLOW && set[up + 2 * ExactLongBox.QUARTER] > -SLOW;
    }

    private static final class Step {
        ExactLong.Place place;
        double[] set;
        double[] lines;
        int gait;
        Step before;
        ExactLongTape.Edge edge;
        final List<ExactLong.Place> after = new ArrayList<ExactLong.Place>();
    }

    int learn(ExactLong run, List<ExactLong.Place> ends, int tries) {
        ExactLong.Worker w = run.new Worker();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        int before = chains.size();
        for (ExactLong.Place end : ends) {
            List<ExactLong.Place> way = new ArrayList<ExactLong.Place>();
            for (ExactLong.Place at = end; at != null && way.size() < 1000; at = at.came) way.add(0, at);
            int from = 0;
            for (int i = 1; i < way.size(); i++) {
                ExactLong.Place at = way.get(i);
                boolean held = at.key.ground || run.climbs(at) && !run.climbs(way.get(i - 1));
                if (run.climbs(at) && run.climbs(way.get(i - 1))) {
                    from = i;
                    continue;
                }
                if (!held) continue;
                if (i - from > 1 && seen.add(System.identityHashCode(at) + " " + (i - from))) learn(run, w, at, tries);
                from = i;
            }
        }
        return chains.size() - before;
    }

    private int learn(ExactLong run, ExactLong.Worker w, ExactLong.Place to, int tries) {
        List<List<Step>> starts = new ArrayList<List<Step>>();
        java.util.Set<ExactLong.Place> now = java.util.Collections.newSetFromMap(new IdentityHashMap<ExactLong.Place, Boolean>());
        now.add(to);
        for (int back = 0; !now.isEmpty() && back < 60; back++) {
            java.util.Set<ExactLong.Place> then = java.util.Collections.newSetFromMap(new IdentityHashMap<ExactLong.Place, Boolean>());
            List<Step> own = new ArrayList<Step>();
            for (ExactLong.Place p : now) {
                boolean first = p.since == to.since - back;
                if (back == 0 || first && p.sources != null && !p.key.ground && !run.climbs(p)) {
                    then.addAll(p.sources);
                    continue;
                }
                Step step = new Step();
                step.place = p;
                step.set = first && p.early != null ? p.early : p.set;
                step.gait = p.gait;
                own.add(step);
            }
            starts.add(0, own);
            now = then;
        }
        starts.remove(starts.size() - 1);
        return learn(run, w, starts, to, starts.size(), tries);
    }

    private int learn(ExactLong run, ExactLong.Worker w, List<List<Step>> starts, ExactLong.Place to, int ticks, int tries) {
        given = 0;
        double before = Double.NaN;
        int same = 0;
        for (int i = 0; i < tries; i++) {
            Step last = reach(run, w, starts, to, ticks);
            if (last == null) {
                shut++;
                return told(starts, to, ticks, "closed");
            }
            plays = PLAYS;
            room = Double.NaN;
            Step own = null;
            for (int n = 0; n < ticks && own == null; n++) for (Step at : starts.get(n)) if (own == null && useful.get(n).contains(at.place)) own = follow(run, w, at, last, n, ticks);
            if (own == null && plays <= 0 && same > 2) {
                open++;
                return told(starts, to, ticks, "too many ways");
            }
            Chain made = prove(run, w, own == null ? last : own, ticks);
            if (made == null) {
                open++;
                return told(starts, to, ticks, own == null ? "blurred" : "open");
            }
            same = own == null && Math.abs(room - before) < 1.0e-6 ? same + 1 : 0;
            before = room;
            if (TOLD && same == 1) explain(run, w, own == null ? last : own);
            if (same > 2) {
                open++;
                return told(starts, to, ticks, "blurred");
            }
            add(made);
            given++;
        }
        open++;
        return told(starts, to, ticks, "out of tries");
    }

    private int told(List<List<Step>> starts, ExactLong.Place to, int ticks, String text) {
        if (TOLD) System.out.println("JUMP " + ticks + " ticks from " + starts.get(0).size() + " like " + name(starts.get(0).get(0).place) + " to " + name(to) + " " + text + " at " + to.since + " lines " + given + String.format(Locale.ROOT, " room %.4f", room));
        return given;
    }

    private void explain(ExactLong run, ExactLong.Worker w, Step last) {
        Chain chain = chains.get(chains.size() - 1);
        List<Step> way = new ArrayList<Step>();
        for (Step at = last; at != null; at = at.before) way.add(0, at);
        double own = Double.NaN;
        for (int i = 1; i < way.size(); i++) {
            Step at = way.get(i - 1);
            Step to = way.get(i);
            int k = 0;
            while (k <= chain.ticks && chain.kind[k] != kind(to.place)) k++;
            ExactLongTape tape = play(run, w, at);
            StringBuilder text = new StringBuilder("WHY " + i + " " + name(to.place) + " step " + k);
            if (k > 0 && k <= chain.ticks) {
                if (k == 1) text.append(String.format(Locale.ROOT, " start %.4f", start(at.set, chain)));
                if (k < chain.ticks) text.append(String.format(Locale.ROOT, " joined %.4f", to.lines == null ? OPEN : to.lines[chain.slot[k]]));
                for (ExactLongTape.Edge e : tape.edges) {
                    if (e.target != to.place || w.desk.value[e.op] == null) continue;
                    text.append(String.format(Locale.ROOT, " edge %.4f split %.4f walls %s", value(at.place, at.set, at.lines, tape, e, w.desk, w.desk.value[e.op], chain, k), split(w.desk.value[e.op], chain.line[k]), Arrays.toString(chain.walls[k])));
                    for (Move m : e.moves == null ? tape.moves(e.op) : e.moves) text.append(" ").append(m.plain()).append(m.stopX).append(m.stopZ).append(m.keepX);
                }
            }
            System.out.println(text);
        }
    }

    private Step follow(ExactLong run, ExactLong.Worker w, Step at, Step last, int n, int ticks) {
        if (n == ticks) return at;
        if (--plays <= 0) return null;
        ExactLongTape tape = play(run, w, at);
        List<Step> next = new ArrayList<Step>();
        for (ExactLongTape.Edge edge : tape.edges) {
            double[] made = w.desk.value[edge.op];
            if (made == null || edge.target == null || !useful.get(n + 1).contains(edge.target)) continue;
            double[] lines = next(at.place, at.set, at.lines, tape, edge, w.desk);
            if (lines == REFUSED) continue;
            Step step = new Step();
            step.place = edge.target;
            step.set = made.clone();
            step.lines = lines;
            step.before = at;
            step.edge = edge;
            step.gait = edge.gait;
            next.add(step);
        }
        for (Step step : next) {
            Step found = follow(run, w, step, last, n + 1, ticks);
            if (found != null || plays <= 0) return found;
        }
        return null;
    }

    private Step reach(ExactLong run, ExactLong.Worker w, List<List<Step>> starts, ExactLong.Place to, int ticks) {
        Map<ExactLong.Place, Step> layer = new IdentityHashMap<ExactLong.Place, Step>();
        for (Step at : starts.get(0)) layer.put(at.place, at);
        List<Map<ExactLong.Place, Step>> all = new ArrayList<Map<ExactLong.Place, Step>>();
        all.add(layer);
        for (int n = 1; n <= ticks; n++) {
            Map<ExactLong.Place, Step> then = new IdentityHashMap<ExactLong.Place, Step>();
            for (Step at : layer.values()) {
                at.after.clear();
                ExactLongTape tape = play(run, w, at);
                for (ExactLongTape.Edge edge : tape.edges) {
                    double[] made = w.desk.value[edge.op];
                    if (made == null || edge.target == null) continue;
                    boolean ends = edge.target == to;
                    if (n == ticks ? !ends : edge.target.key.ground) continue;
                    double[] lines = next(at.place, at.set, at.lines, tape, edge, w.desk);
                    if (lines == REFUSED) continue;
                    at.after.add(edge.target);
                    Step old = then.get(edge.target);
                    if (old == null) {
                        old = new Step();
                        old.place = edge.target;
                        old.set = made.clone();
                        old.lines = lines;
                        old.before = at;
                        old.edge = edge;
                        old.gait = edge.gait;
                        then.put(edge.target, old);
                    } else {
                        ExactLongBox.join(old.set, made);
                        old.gait &= edge.gait;
                        old.lines = join(old.lines, lines);
                    }
                }
            }
            if (n < ticks) {
                for (Step at : starts.get(n)) {
                    Step old = then.get(at.place);
                    if (old == null) {
                        then.put(at.place, at);
                        continue;
                    }
                    ExactLongBox.join(old.set, at.set);
                    old.gait &= at.gait;
                    old.lines = null;
                }
            }
            layer = then;
            all.add(layer);
        }
        Step last = all.size() > ticks ? layer.get(to) : null;
        if (last == null) return null;
        useful = new ArrayList<java.util.Set<ExactLong.Place>>();
        for (int n = 0; n <= ticks; n++) useful.add(java.util.Collections.newSetFromMap(new IdentityHashMap<ExactLong.Place, Boolean>()));
        useful.get(ticks).add(to);
        for (int n = ticks - 1; n >= 0; n--) {
            for (Step at : all.get(n).values()) {
                for (ExactLong.Place p : at.after) {
                    if (!useful.get(n + 1).contains(p)) continue;
                    useful.get(n).add(at.place);
                    break;
                }
            }
        }
        return last;
    }

    private ExactLongTape play(ExactLong run, ExactLong.Worker w, Step at) {
        double speed = 0.0;
        for (int d = 0; d < ExactLongBox.SIDES; d += ExactLongBox.QUARTER) speed = Math.max(speed, at.set[ExactLongBox.SPEED + d]);
        ExactLongTape tape = run.tape(w, at.place, at.gait, speed, 0);
        tape.play(at.set, w.desk);
        return tape;
    }

    private Chain prove(ExactLong run, ExactLong.Worker w, Step last, int ticks) {
        int length = 0;
        for (Step at = last; at.before != null; at = at.before) length++;
        ticks = length;
        Step[] way = new Step[ticks + 1];
        Step s = last;
        for (int k = ticks; k >= 0; k--) {
            way[k] = s;
            s = s.before;
        }
        double[][] far = new double[ticks + 1][4];
        double[] push = new double[ticks + 1];
        double[] keep = new double[ticks + 1];
        double[] first = way[0].set;
        int base = 0;
        for (int k = 1; k <= ticks; k++) {
            Step at = new Step();
            at.place = way[k - 1].place;
            at.set = way[k - 1].set;
            at.gait = way[k - 1].gait;
            ExactLongTape tape = play(run, w, at);
            int op = -1;
            for (ExactLongTape.Edge e : tape.edges) if (e.target == way[k].edge.target && w.desk.value[e.op] != null && (op < 0 || e == way[k].edge)) op = e.op;
            if (op < 0) return why(k, "no edge");
            double[] made = way[k].set;
            Arrays.fill(far[k], Double.NEGATIVE_INFINITY);
            keep[k] = Double.NaN;
            boolean plain = true;
            for (Move move : tape.moves(op)) {
                double[] before = move.before < 0 ? null : w.desk.value[move.before];
                plain &= move.plain();
                if (before == null) continue;
                if (k < ticks && (move.stopX || move.stopZ || move.keepX != move.keepZ || keep[k] == keep[k] && keep[k] != move.keepX)) plain = false;
                keep[k] = move.keepX;
                push[k] = Math.max(push[k], pushed(move, at.set));
                for (int i = 0; i < 4; i++) {
                    double most = ExactLongBox.support(before, WALL_X[i], WALL_Z[i], 1.0, false);
                    if (!(i < 2 ? move.stopX : move.stopZ)) most = Math.min(most, ExactLongBox.support(made, WALL_X[i], WALL_Z[i], 0.0, false));
                    far[k][i] = Math.max(far[k][i], most);
                }
            }
            for (int j = base; j < k; j++) plain &= kind(way[j].place) != kind(way[k].place);
            if (plain) continue;
            base = k;
            first = made;
        }
        if (ticks - base < 2) return why(base, "nothing plain left");
        Chain chain = new Chain(ticks - base);
        for (int k = 0; k <= chain.ticks; k++) {
            chain.kind[k] = kind(way[base + k].place);
            chain.keep[k] = keep[base + k];
        }
        return solve(chain, first, Arrays.copyOfRange(far, base, ticks + 1), Arrays.copyOfRange(push, base, ticks + 1)) ? chain : null;
    }

    private static String name(ExactLong.Place p) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f%s", p.tile.x0, p.low, p.tile.z0, p.key.ground ? "g" : "");
    }

    private static Chain why(int tick, String text) {
        if (TOLD) System.out.println("LINE none at " + tick + " " + text);
        return null;
    }

    private boolean solve(Chain chain, double[] set, double[][] far, double[] push) {
        asked++;
        double sum = program(chain, set, far, push);
        if (Double.isNaN(sum)) {
            why(chain.ticks, "no answer");
            return false;
        }
        room = sum;
        return sum <= -WORTH && chain.spare < WORTH / 4;
    }

    static double room(int ticks, double[] keep, double[] set, double[][] far, double[] push) {
        Chain chain = new Chain(ticks);
        System.arraycopy(keep, 0, chain.keep, 0, ticks + 1);
        double sum = program(chain, set, far, push);
        if (Double.isNaN(sum)) return 0.0;
        if (sum >= 0.0) return sum;
        double sure = start(set, chain);
        for (int k = 1; k <= ticks; k++) {
            sure += push[k] * Math.hypot(chain.line[k - 1][2], chain.line[k - 1][3]) * (1.0 + 1.0e-12);
            for (int i = 0; i < 4; i++) if (chain.walls[k][i] > 0.0) sure += chain.walls[k][i] * far[k][i];
        }
        return sure < -SAFE ? sure : 0.0;
    }

    private static double program(Chain chain, double[] set, double[][] far, double[] push) {
        int n = chain.ticks;
        int rows = 5 + 2 * n;
        int size = ExactLongBox.SIZE;
        int columns = size + 4 * n + ROUND * n;
        double ox = (ExactLongBox.support(set, 1, 0, 0.0, false) - ExactLongBox.support(set, -1, 0, 0.0, false)) / 2;
        double oz = (ExactLongBox.support(set, 0, 1, 0.0, false) - ExactLongBox.support(set, 0, -1, 0.0, false)) / 2;
        double[][] a = new double[rows][columns];
        double[] cost = new double[columns];
        for (int i = 0; i < size; i++) {
            double[] row = row(i);
            for (int r = 0; r < 4; r++) a[r][i] = row[r];
            cost[i] = set[i] - row[0] * ox - row[1] * oz;
        }
        for (int k = 1; k <= n; k++) {
            for (int j = k; j >= 0; j--) {
                double share = 0.0;
                double left = 1.0;
                for (int m = Math.max(1, j); m <= k; m++) {
                    share += left;
                    left *= chain.keep[m];
                }
                int row = j == 0 ? 2 : 4 + 2 * (j - 1);
                for (int i = 0; i < 4; i++) {
                    int c = size + 4 * (k - 1) + i;
                    a[row][c] = share * WALL_X[i];
                    a[row + 1][c] = share * WALL_Z[i];
                }
            }
            for (int i = 0; i < 4; i++) {
                int c = size + 4 * (k - 1) + i;
                a[0][c] = WALL_X[i];
                a[1][c] = WALL_Z[i];
                a[rows - 1][c] = 1.0;
                cost[c] = far[k][i] - WALL_X[i] * ox - WALL_Z[i] * oz;
            }
            for (int d = 0; d < ROUND; d++) {
                int c = size + 4 * n + ROUND * (k - 1) + d;
                a[4 + 2 * (k - 1)][c] = TURN_X[d];
                a[5 + 2 * (k - 1)][c] = TURN_Z[d];
                cost[c] = push[k];
            }
        }
        double[] found = ExactLongSimplex.solve(a, cost, rows - 1);
        if (found == null) return Double.NaN;
        double sum = 0.0;
        for (int c = 0; c < columns; c++) sum += found[c] * cost[c];
        for (int k = 1; k <= n; k++) for (int i = 0; i < 4; i++) chain.walls[k][i] = Math.max(0.0, found[size + 4 * (k - 1) + i]);
        chain.close();
        chain.start = Arrays.copyOf(found, size);
        spare(chain);
        return sum;
    }

    static double[] row(int i) {
        int d = i % ExactLongBox.SIDES;
        int c = i - d;
        if (c == ExactLongBox.SPEED) return new double[] {0.0, 0.0, ExactLongBox.DX[d], ExactLongBox.DZ[d]};
        double lead = 0.0;
        for (int j = 0; j < ExactLongBox.LEAD.length; j++) if (ExactLongBox.COLUMN[j] == c) lead = ExactLongBox.LEAD[j];
        return new double[] {ExactLongBox.DX[d], ExactLongBox.DZ[d], lead * ExactLongBox.DX[d], lead * ExactLongBox.DZ[d]};
    }

    void save(String path) throws java.io.IOException {
        List<String> out = new ArrayList<String>();
        for (Chain chain : chains) {
            StringBuilder text = new StringBuilder();
            text.append(chain.ticks).append(' ').append(ExactLongBox.SIZE);
            for (long kind : chain.kind) text.append(' ').append(kind);
            for (int k = 1; k <= chain.ticks; k++) {
                text.append(' ').append(Double.doubleToLongBits(chain.keep[k]));
                for (double wall : chain.walls[k]) text.append(' ').append(Double.doubleToLongBits(wall));
            }
            for (double start : chain.start) text.append(' ').append(Double.doubleToLongBits(start));
            out.add(text.toString());
        }
        java.nio.file.Files.write(java.nio.file.Paths.get(path), out, java.nio.charset.StandardCharsets.UTF_8);
    }

    void load(String path) throws java.io.IOException {
        for (String text : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(path), java.nio.charset.StandardCharsets.UTF_8)) {
            String[] part = text.split(" ");
            int size = Integer.parseInt(part[1]);
            if (size != ExactLongBox.SIZE) continue;
            Chain chain = new Chain(Integer.parseInt(part[0]));
            int at = 2;
            for (int k = 0; k <= chain.ticks; k++) chain.kind[k] = Long.parseLong(part[at++]);
            for (int k = 1; k <= chain.ticks; k++) {
                chain.keep[k] = Double.longBitsToDouble(Long.parseLong(part[at++]));
                for (int i = 0; i < 4; i++) chain.walls[k][i] = Double.longBitsToDouble(Long.parseLong(part[at++]));
            }
            chain.start = new double[size];
            for (int i = 0; i < size; i++) chain.start[i] = Double.longBitsToDouble(Long.parseLong(part[at++]));
            chain.close();
            spare(chain);
            add(chain);
        }
    }

    private static void spare(Chain chain) {
        double[] made = new double[4];
        for (int i = 0; i < chain.start.length; i++) {
            if (chain.start[i] < 0.0) chain.start[i] = 0.0;
            double[] row = row(i);
            for (int r = 0; r < 4; r++) made[r] += chain.start[i] * row[r];
        }
        chain.spare = SAFE / 10;
        for (int r = 0; r < 4; r++) chain.spare += Math.abs(made[r] - chain.line[0][r]) * (r < 2 ? 1.0e5 : 100.0);
    }

    String told() {
        return String.format(Locale.ROOT, "lines %d programs %d jumps closed %d open %d", chains.size(), asked, shut, open);
    }
}
