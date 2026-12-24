package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

final class RouteKept {

    static final int SETTLED = 100;
    private static final byte[] NONE = new byte[0];

    long goal;
    long after;
    long blocks;
    int[] box;
    boolean finished;
    String build = "";
    String rules = "";
    long[] states;
    double rough;
    byte[] start = NONE;
    double[] region;
    boolean derived;
    byte[] route;
    byte[] state;
    byte[] joint = NONE;
    long jointStart;
    int passes;

    int ticks() {
        return states.length;
    }

    boolean loose() {
        return states.length > 1 && states[1] == 0L && joint.length == 0;
    }

    int at(long wanted) {
        for (int i = 0; i < states.length; i++) {
            if (states[i] == wanted) return i;
        }
        return -1;
    }

    FastRoute.Start start() {
        try {
            return start.length == 0 ? null : RouteHelperWire.start(in(start));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean around(Vec3dCore from, double[] goal, double reach) {
        if (from.x < box[0] || from.y < box[1] || from.z < box[2] || from.x > box[3] + 1 || from.y > box[4] + 1 || from.z > box[5] + 1) return false;
        for (int i = 0; i < 6; i++) {
            double apart = region[i] == goal[i] ? 0.0 : Math.abs(region[i] - goal[i]);
            boolean open = Double.isNaN(apart) || Double.isInfinite(apart);
            if (open ? i % 3 != 1 : apart > reach) return false;
        }
        return true;
    }

    boolean holds(double[] goal) {
        return goal[0] >= region[0] && goal[2] >= region[2] && goal[3] <= region[3] && goal[5] <= region[5] && goal[1] == region[1] && goal[4] == region[4];
    }

    static double[] region(AABB r) {
        return new double[]{r.min.x, r.min.y, r.min.z, r.max.x, r.max.y, r.max.z};
    }

    RouteHelperWire.Route route() {
        try {
            return RouteHelperWire.route(in(route));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    RouteHelperWire.Route joint() {
        if (joint.length == 0) return null;
        try {
            return RouteHelperWire.route(in(joint));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    RouteHelperWire.State state() {
        try {
            return RouteHelperWire.state(in(state));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean replaces(RouteKept old) {
        return goal == old.goal && after == old.after && states[0] == old.states[0] && rules.equals(old.rules);
    }

    boolean better(RouteKept old) {
        if (ticks() != old.ticks()) return ticks() < old.ticks();
        if (finished != old.finished) return finished;
        if (derived != old.derived) return !derived;
        if (passes > old.passes && build.equals(old.build)) return true;
        if (joint.length > 0) return true;
        return rough <= old.rough || !build.equals(old.build);
    }

    byte[] pack() {
        return RouteHelperWire.pack(out -> {
            out.writeLong(goal);
            out.writeLong(after);
            out.writeLong(blocks);
            for (int i = 0; i < 6; i++) out.writeInt(box[i]);
            out.writeBoolean(finished);
            out.writeUTF(build);
            out.writeUTF(rules);
            out.writeDouble(rough);
            out.writeInt(states.length);
            for (long s : states) out.writeLong(s);
            bytes(out, start);
            for (int i = 0; i < 6; i++) out.writeDouble(region[i]);
            out.writeBoolean(derived);
            bytes(out, route);
            bytes(out, state);
            bytes(out, joint);
            out.writeLong(jointStart);
            out.writeInt(passes);
        });
    }

    RouteKept settled() {
        try {
            RouteKept k = read(pack());
            k.passes = SETTLED;
            return k;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static RouteKept read(byte[] payload) throws IOException {
        DataInputStream in = in(payload);
        RouteKept k = new RouteKept();
        k.goal = in.readLong();
        k.after = in.readLong();
        k.blocks = in.readLong();
        k.box = new int[6];
        for (int i = 0; i < 6; i++) k.box[i] = in.readInt();
        k.finished = in.readBoolean();
        k.build = in.readUTF().intern();
        k.rules = in.readUTF().intern();
        k.rough = in.readDouble();
        k.states = new long[count(in, 8)];
        for (int i = 0; i < k.states.length; i++) k.states[i] = in.readLong();
        k.start = bytes(in);
        k.region = new double[6];
        for (int i = 0; i < 6; i++) k.region[i] = in.readDouble();
        k.derived = in.readBoolean();
        k.route = bytes(in);
        k.state = bytes(in);
        k.joint = bytes(in);
        k.jointStart = in.readLong();
        k.passes = in.readInt();
        if (k.states.length == 0) throw new IOException("empty route");
        return k;
    }

    static long mixed(long h, long v) {
        long z = (h ^ v) * 0x9E3779B97F4A7C15L;
        z = (z ^ z >>> 32) * 0xD6E8FEB86659FD93L;
        return z ^ z >>> 29;
    }

    static long mixed(long h, byte[] bytes) {
        long out = mixed(h, bytes.length);
        long part = 0L;
        for (int i = 0; i < bytes.length; i++) {
            part = part << 8 | bytes[i] & 0xFFL;
            if ((i & 7) == 7) out = mixed(out, part);
        }
        return mixed(out, part);
    }

    static long mixed(long h, String text) {
        long out = mixed(h, text.length());
        for (int i = 0; i < text.length(); i++) out = mixed(out, text.charAt(i));
        return out;
    }

    static long startHash(FastRoute.Start start, InputRow before) {
        long h = mixed(1L, RouteHelperWire.pack(out -> RouteHelperWire.start(out, start)));
        return before == null ? h : mixed(h, Arrays.hashCode(before.getEffectLevels()));
    }

    static long goalHash(ConstraintGoal goal) {
        List<Constraint> all = goal.constraints();
        return mixed(2L, RouteHelperWire.pack(out -> {
            for (Constraint c : all) RouteHelperWire.constraint(out, c);
        }));
    }

    static long rowsHash(List<InputRow> rows) {
        return rows.isEmpty() ? 0L : mixed(3L, RouteHelperWire.pack(out -> RouteHelperWire.rows(out, rows)));
    }

    private static DataInputStream in(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static void bytes(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static byte[] bytes(DataInputStream in) throws IOException {
        byte[] out = new byte[count(in, 1)];
        in.readFully(out);
        return out;
    }

    private static int count(DataInputStream in, int size) throws IOException {
        int count = in.readInt();
        if (count < 0 || (long) count * size > in.available()) throw new IOException("bad length " + count);
        return count;
    }
}
