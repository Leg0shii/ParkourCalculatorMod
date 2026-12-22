package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ExactLongTape {

    private static final int SLOW = 0;
    private static final int PUSH = 1;
    private static final int CLAMP = 2;
    private static final int CUT = 3;
    private static final int GO = 4;
    private static final int CREEP = 5;
    private static final int JOIN = 6;

    static final class Edge {
        final ExactLong.Place target;
        final int op;
        final int gait;
        final int until;
        boolean seen;
        volatile ExactLongLines.Move[] moves;

        Edge(ExactLong.Place target, int op, int gait, int until) {
            this.target = target;
            this.op = op;
            this.gait = gait;
            this.until = until;
        }
    }

    private static final class Op {
        final int kind;
        final int parent;
        final int column;
        final double[] args;

        Op(int kind, int parent, int column, double[] args) {
            this.kind = kind;
            this.parent = parent;
            this.column = column;
            this.args = args;
        }

        @Override
        public boolean equals(Object o) {
            Op p = (Op) o;
            return kind == p.kind && parent == p.parent && column == p.column && Arrays.equals(args, p.args);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * kind + parent) + column) + Arrays.hashCode(args);
        }
    }

    static final class Book {
        final List<Op> ops = new ArrayList<Op>();
        final List<double[]> values = new ArrayList<double[]>();
        final Map<Op, Integer> known = new HashMap<Op, Integer>();
        final List<Edge> edges = new ArrayList<Edge>();
        private final double[] scratch = new double[ExactLongBox.SIZE];
        int crept = -1;
        double keep;
        long root;

        Pen start(double[] cover) {
            ops.clear();
            values.clear();
            known.clear();
            edges.clear();
            crept = -1;
            keep = 0.0;
            ops.add(new Op(-1, -1, 0, new double[0]));
            values.add(cover);
            return new Pen(this, 0);
        }

        private Pen add(int kind, int parent, int column, double... args) {
            Op op = new Op(kind, parent, column, args);
            Integer id = known.get(op);
            if (id == null) {
                if (!apply(kind, column, args, 0, values.get(parent), scratch)) id = -1;
                else {
                    id = ops.size();
                    ops.add(op);
                    values.add(scratch.clone());
                }
                known.put(op, id);
            }
            return id < 0 ? null : new Pen(this, id);
        }

        int joined(int a, int b) {
            Op op = new Op(JOIN, a, 0, new double[] {b});
            Integer id = known.get(op);
            if (id != null) return id;
            double[] made = values.get(a).clone();
            ExactLongBox.join(made, values.get(b));
            id = ops.size();
            ops.add(op);
            values.add(made);
            known.put(op, id);
            return id;
        }

        Pen creep(ProofSet made) {
            int from = crept;
            while (from > 0 && ops.get(from).kind == CUT) from = ops.get(from).parent;
            double[] most = ExactLongBox.of(made);
            double[] args = new double[1 + most.length];
            args[0] = keep;
            System.arraycopy(most, 0, args, 1, most.length);
            return add(CREEP, from, 0, args);
        }

        void edge(ExactLong.Place target, int op, int gait, int until) {
            for (Edge e : edges) {
                if (e.target == target && e.op == op && e.gait == gait && e.until == until) return;
            }
            edges.add(new Edge(target, op, gait, until));
        }
    }

    static final class Pen extends ProofSet {
        final Book book;
        int id;
        double[] value;

        Pen(Book book, int id) {
            super(null);
            this.book = book;
            this.id = id;
            value = book.values.get(id);
        }

        @Override
        ProofSet copy() {
            return new Pen(book, id);
        }

        @Override
        boolean empty() {
            return ExactLongBox.empty(value);
        }

        @Override
        boolean isPaired() {
            return false;
        }

        @Override
        boolean contains(double x, double z, double vx, double vz, double tolerance) {
            return ExactLongBox.contains(value, x, z, vx, vz, tolerance);
        }

        @Override
        double support(double dx, double dz, double lead) {
            return ExactLongBox.support(value, dx, dz, lead, false);
        }

        @Override
        double supportSpeed(double dx, double dz) {
            book.crept = id;
            return ExactLongBox.support(value, dx, dz, 0.0, true);
        }

        @Override
        double at(int p, double lead) {
            return support(PX[p], PZ[p], lead);
        }

        @Override
        boolean join(ProofSet other) {
            Pen b = (Pen) other;
            if (b.id == id) return false;
            id = book.joined(id, b.id);
            value = book.values.get(id);
            return true;
        }

        @Override
        ProofSet stopSlow(double limit) {
            return book.add(SLOW, id, 0, limit);
        }

        @Override
        ProofSet push(double radius) {
            return book.add(PUSH, id, 0, radius);
        }

        @Override
        ProofSet clampSpeed(double limit) {
            return book.add(CLAMP, id, 0, limit);
        }

        @Override
        ProofSet cutPlace(int axis, double low, double high) {
            return cut(0, axis, low, high);
        }

        @Override
        ProofSet cutNext(int axis, double low, double high) {
            return cut(ExactLongBox.NEXT, axis, low, high);
        }

        @Override
        ProofSet cutSpeed(int axis, double low, double high) {
            return cut(ExactLongBox.SPEED, axis, low, high);
        }

        private ProofSet cut(int column, int axis, double low, double high) {
            if (ExactLongBox.untouched(value, column, axis, low, high)) return this;
            return book.add(CUT, id, column + axis, low, high);
        }

        @Override
        ProofSet advance(double stopX, double stopZ, double keepX, double keepZ) {
            return book.add(GO, id, 0, stopX, stopZ, keepX, keepZ);
        }
    }

    private static boolean apply(int kind, int column, double[] args, int at, double[] a, double[] o) {
        switch (kind) {
            case SLOW:
                ExactLongBox.slow(a, o, args[at]);
                return true;
            case PUSH:
                ExactLongBox.push(a, o, args[at]);
                return true;
            case CLAMP:
                ExactLongBox.clamp(a, o, args[at]);
                return true;
            case CUT:
                return ExactLongBox.cut(a, o, column & -ExactLongBox.SIDES, column & 1, args[at], args[at + 1]);
            case GO:
                ExactLongBox.advance(a, o, args[at], args[at + 1], args[at + 2], args[at + 3]);
                return true;
            default:
                return ExactLongBox.creep(a, o, args[at], args, at + 1);
        }
    }

    static final class Desk {
        double[][] own = new double[0][];
        double[][] value = new double[0][];

        void room(int n) {
            if (own.length >= n) return;
            int old = own.length;
            own = Arrays.copyOf(own, 2 * n);
            value = new double[2 * n][];
            for (int i = old; i < own.length; i++) own[i] = new double[ExactLongBox.SIZE];
        }
    }

    final byte[] kind;
    final short[] column;
    final short[] parent;
    final int[] at;
    final double[] args;
    final Edge[] edges;
    final int gait;
    final double fastest;
    boolean risky;

    ExactLongTape(Book book, int gait, double fastest) {
        this.gait = gait;
        this.fastest = fastest;
        int n = book.ops.size();
        boolean[] used = new boolean[n];
        used[0] = true;
        for (Edge e : book.edges) used[e.op] = true;
        for (int i = n - 1; i > 0; i--) {
            if (!used[i]) continue;
            used[book.ops.get(i).parent] = true;
            if (book.ops.get(i).kind == JOIN) used[(int) book.ops.get(i).args[0]] = true;
        }
        int[] now = new int[n];
        int count = 0;
        int size = 0;
        for (int i = 0; i < n; i++) {
            if (!used[i]) continue;
            now[i] = count++;
            size += book.ops.get(i).args.length;
        }
        kind = new byte[count];
        column = new short[count];
        parent = new short[count];
        at = new int[count];
        args = new double[size];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (!used[i]) continue;
            Op op = book.ops.get(i);
            int k = now[i];
            kind[k] = (byte) op.kind;
            column[k] = (short) op.column;
            parent[k] = (short) (i == 0 ? 0 : now[op.parent]);
            at[k] = m;
            System.arraycopy(op.args, 0, args, m, op.args.length);
            if (op.kind == JOIN) args[m] = now[(int) op.args[0]];
            m += op.args.length;
        }
        edges = new Edge[book.edges.size()];
        for (int i = 0; i < edges.length; i++) {
            Edge e = book.edges.get(i);
            edges[i] = new Edge(e.target, now[e.op], e.gait, e.until);
        }
    }

    ExactLongLines.Move[] moves(int op) {
        List<ExactLongLines.Move> out = new ArrayList<ExactLongLines.Move>();
        ExactLongLines.Move first = new ExactLongLines.Move();
        first.plain = true;
        first.before = -1;
        trace(op, first, out);
        return out.toArray(new ExactLongLines.Move[0]);
    }

    private void trace(int op, ExactLongLines.Move move, List<ExactLongLines.Move> out) {
        while (op > 0) {
            int from = at[op];
            switch (kind[op]) {
                case JOIN:
                    trace((int) args[from], move.copy(), out);
                    break;
                case GO:
                    if (move.before >= 0) move.plain = false;
                    move.before = parent[op];
                    move.stopX = !Double.isNaN(args[from]);
                    move.stopZ = !Double.isNaN(args[from + 1]);
                    move.atX = args[from];
                    move.atZ = args[from + 1];
                    move.keepX = args[from + 2];
                    move.keepZ = args[from + 3];
                    break;
                case PUSH:
                    if (move.before < 0) move.plain = false;
                    move.push += args[from];
                    break;
                case CREEP:
                    if (move.before >= 0) move.plain = false;
                    move.before = parent[op];
                    move.creeps = true;
                    move.keepX = move.keepZ = args[from];
                    break;
                case SLOW:
                    if (move.before < 0 || args[from] > ExactLongLines.SLOW) move.plain = false;
                    move.slow = true;
                    break;
                case CLAMP:
                    if (move.before < 0 || move.push != 0.0 || move.slow) move.plain = false;
                    move.clamp = args[from];
                    break;
                case CUT:
                    break;
                default:
                    move.plain = false;
            }
            op = parent[op];
        }
        if (move.before < 0) move.plain = false;
        out.add(move);
    }

    String path(int op) {
        StringBuilder out = new StringBuilder();
        String[] names = {"slow", "push", "clamp", "cut", "go", "creep", "join"};
        while (op > 0) {
            out.append(names[kind[op]]).append(column[op]);
            for (int i = at[op]; i < Math.min(at[op] + 4, op + 1 < at.length ? at[op + 1] : args.length); i++) out.append(String.format(java.util.Locale.ROOT, " %.3f", args[i]));
            out.append(", ");
            op = parent[op];
        }
        return out.toString();
    }

    void play(double[] set, Desk desk) {
        int n = kind.length;
        desk.room(n);
        double[][] value = desk.value;
        value[0] = set;
        for (int i = 1; i < n; i++) {
            double[] a = value[parent[i]];
            if (kind[i] == JOIN) {
                double[] b = value[(int) args[at[i]]];
                if (a == null || b == null) {
                    value[i] = a == null ? b : a;
                    continue;
                }
                System.arraycopy(a, 0, desk.own[i], 0, a.length);
                ExactLongBox.join(desk.own[i], b);
                value[i] = desk.own[i];
                continue;
            }
            if (a == null) {
                value[i] = null;
                continue;
            }
            int c = column[i];
            if (kind[i] == CUT && ExactLongBox.untouched(a, c & -ExactLongBox.SIDES, c & 1, args[at[i]], args[at[i] + 1])) {
                value[i] = a;
                continue;
            }
            value[i] = apply(kind[i], c, args, at[i], a, desk.own[i]) ? desk.own[i] : null;
        }
    }
}
