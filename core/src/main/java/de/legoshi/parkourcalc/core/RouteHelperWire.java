package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class RouteHelperWire {

    static final int VERSION = 7;
    static final int READY = 1;
    static final int WARM = 2;
    static final int PRESS = 3;
    static final int STOP = 4;
    static final int FORGET = 5;
    static final int ASK_WORLD = 6;
    static final int WORLD = 7;
    static final int ROUTE = 8;
    static final int STATE = 9;
    static final int LINE = 10;
    static final int ALIVE = 11;
    static final int FREE = 12;
    static final int PAUSE = 13;
    static final int CALM = 14;
    static final int CALMED = 15;
    static final int CALM_STOP = 16;
    private static final int MOST_BYTES = 1 << 28;

    interface Writer {
        void to(DataOutputStream out) throws IOException;
    }

    static final class Message {
        final int type;
        final DataInputStream in;

        Message(int type, byte[] body) {
            this.type = type;
            in = new DataInputStream(new ByteArrayInputStream(body));
        }
    }

    static final class Press {
        int run;
        int first;
        int start;
        int end;
        int spanRows;
        int threads;
        int most;
        int lead;
        boolean span;
        boolean trims;
        boolean keepsLater;
        boolean fewer;
        boolean goalAtEnd;
        boolean presses;
        int[] box;
        List<InputRow> rows = new ArrayList<InputRow>();
        List<Float> pitches = new ArrayList<Float>();
        List<List<Constraint>> constraints = new ArrayList<List<Constraint>>();
        List<BlockOverride> overrides = new ArrayList<BlockOverride>();
        List<FastRoute.Start> starts = new ArrayList<FastRoute.Start>();
        FastRoute.Start after;
        List<InputRow> hint = new ArrayList<InputRow>();
    }

    static final class Route {
        int run;
        int first;
        int lead;
        String source = "";
        List<InputRow> rows;
        List<InputRow> after = new ArrayList<InputRow>();
        int back;
        int[] clicks = new int[0];
        List<BlockOverride> blocks = new ArrayList<BlockOverride>();
    }

    static final class State {
        int run;
        boolean over;
        boolean done;
        boolean checks;
        boolean calming;
        boolean choosing;
        boolean nothingToPress;
        String failure;
        long expanded;
        int depth;
        double coreSeconds;
        ExactVerdict verdict;
        int lead;
        List<InputRow> longer;
        List<InputRow> longerAfter = new ArrayList<InputRow>();
        int longerBack;
        double[] longerTurns;
        double[] shortTurns;
    }

    private RouteHelperWire() {
    }

    static byte[] pack(Writer body) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
            DataOutputStream out = new DataOutputStream(bytes);
            body.to(out);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void send(DataOutputStream out, int type, byte[] body) throws IOException {
        synchronized (out) {
            out.writeInt(body.length);
            out.writeByte(type);
            out.write(body);
            out.flush();
        }
    }

    static Message receive(DataInputStream in) throws IOException {
        int length = in.readInt();
        int type = in.readByte();
        if (length < 0 || length > MOST_BYTES) throw new IOException("message of " + length + " bytes");
        byte[] body = new byte[length];
        in.readFully(body);
        return new Message(type, body);
    }

    static void press(DataOutputStream out, Press p) throws IOException {
        out.writeInt(p.run);
        out.writeInt(p.first);
        out.writeInt(p.start);
        out.writeInt(p.end);
        out.writeInt(p.spanRows);
        out.writeInt(p.threads);
        out.writeInt(p.lead);
        out.writeBoolean(p.span);
        out.writeBoolean(p.trims);
        out.writeBoolean(p.keepsLater);
        out.writeBoolean(p.fewer);
        out.writeBoolean(p.presses);
        for (int i = 0; i < 6; i++) out.writeInt(p.box[i]);
        rows(out, p.rows);
        out.writeInt(p.pitches.size());
        for (Float f : p.pitches) number(out, f);
        out.writeInt(p.constraints.size());
        for (List<Constraint> at : p.constraints) {
            out.writeInt(at.size());
            for (Constraint c : at) constraint(out, c);
        }
        overrides(out, p.overrides);
        out.writeInt(p.starts.size());
        for (FastRoute.Start s : p.starts) start(out, s);
        start(out, p.after);
        out.writeBoolean(p.goalAtEnd);
        rows(out, p.hint);
        out.writeInt(p.most);
    }

    static Press press(DataInputStream in) throws IOException {
        Press p = new Press();
        p.run = in.readInt();
        p.first = in.readInt();
        p.start = in.readInt();
        p.end = in.readInt();
        p.spanRows = in.readInt();
        p.threads = in.readInt();
        p.lead = in.readInt();
        p.span = in.readBoolean();
        p.trims = in.readBoolean();
        p.keepsLater = in.readBoolean();
        p.fewer = in.readBoolean();
        p.presses = in.readBoolean();
        p.box = new int[6];
        for (int i = 0; i < 6; i++) p.box[i] = in.readInt();
        p.rows = rows(in);
        int pitches = in.readInt();
        for (int i = 0; i < pitches; i++) p.pitches.add(number(in));
        int ticks = in.readInt();
        for (int i = 0; i < ticks; i++) {
            int count = in.readInt();
            List<Constraint> at = new ArrayList<Constraint>(count);
            for (int k = 0; k < count; k++) at.add(constraint(in));
            p.constraints.add(at);
        }
        p.overrides = overrides(in);
        int starts = in.readInt();
        for (int i = 0; i < starts; i++) p.starts.add(start(in));
        p.after = start(in);
        p.goalAtEnd = in.readBoolean();
        p.hint = rows(in);
        p.most = in.readInt();
        return p;
    }

    static void route(DataOutputStream out, Route r) throws IOException {
        out.writeInt(r.run);
        out.writeInt(r.first);
        out.writeInt(r.lead);
        out.writeUTF(r.source);
        rows(out, r.rows);
        rows(out, r.after);
        out.writeInt(r.back);
        out.writeInt(r.clicks.length);
        for (int c : r.clicks) out.writeInt(c);
        overrides(out, r.blocks);
    }

    static Route route(DataInputStream in) throws IOException {
        Route r = new Route();
        r.run = in.readInt();
        r.first = in.readInt();
        r.lead = in.readInt();
        r.source = in.readUTF();
        r.rows = rows(in);
        r.after = rows(in);
        r.back = in.readInt();
        r.clicks = new int[in.readInt()];
        for (int i = 0; i < r.clicks.length; i++) r.clicks[i] = in.readInt();
        r.blocks = overrides(in);
        return r;
    }

    static void state(DataOutputStream out, State s) throws IOException {
        out.writeInt(s.run);
        out.writeBoolean(s.over);
        out.writeBoolean(s.done);
        out.writeBoolean(s.checks);
        out.writeBoolean(s.calming);
        out.writeBoolean(s.choosing);
        out.writeBoolean(s.nothingToPress);
        text(out, s.failure);
        out.writeLong(s.expanded);
        out.writeInt(s.depth);
        out.writeDouble(s.coreSeconds);
        out.writeBoolean(s.verdict != null);
        if (s.verdict != null) {
            out.writeInt(s.verdict.state.ordinal());
            out.writeInt(s.verdict.ticks);
            out.writeInt(s.verdict.refused);
            text(out, s.verdict.why);
            out.writeDouble(s.verdict.seconds);
        }
        out.writeBoolean(s.longer != null);
        if (s.longer != null) {
            out.writeInt(s.lead);
            rows(out, s.longer);
            rows(out, s.longerAfter);
            out.writeInt(s.longerBack);
            numbers(out, s.longerTurns);
            numbers(out, s.shortTurns);
        }
    }

    static State state(DataInputStream in) throws IOException {
        State s = new State();
        s.run = in.readInt();
        s.over = in.readBoolean();
        s.done = in.readBoolean();
        s.checks = in.readBoolean();
        s.calming = in.readBoolean();
        s.choosing = in.readBoolean();
        s.nothingToPress = in.readBoolean();
        s.failure = text(in);
        s.expanded = in.readLong();
        s.depth = in.readInt();
        s.coreSeconds = in.readDouble();
        if (in.readBoolean()) {
            ExactVerdict.State at = ExactVerdict.State.values()[in.readInt()];
            int ticks = in.readInt();
            int refused = in.readInt();
            String why = text(in);
            s.verdict = new ExactVerdict(at, ticks, refused, why == null ? "" : why, in.readDouble());
        }
        if (in.readBoolean()) {
            s.lead = in.readInt();
            s.longer = rows(in);
            s.longerAfter = rows(in);
            s.longerBack = in.readInt();
            s.longerTurns = numbers(in);
            s.shortTurns = numbers(in);
        }
        return s;
    }

    static void ask(DataOutputStream out, int id, int[] box, List<BlockPatch> patches) throws IOException {
        out.writeInt(id);
        for (int i = 0; i < 6; i++) out.writeInt(box[i]);
        out.writeInt(patches.size());
        for (BlockPatch p : patches) {
            out.writeInt(p.x);
            out.writeInt(p.y);
            out.writeInt(p.z);
            text(out, p.block);
            text(out, p.replaces);
        }
    }

    static int[] box(DataInputStream in) throws IOException {
        int[] box = new int[6];
        for (int i = 0; i < 6; i++) box[i] = in.readInt();
        return box;
    }

    static List<BlockPatch> patches(DataInputStream in) throws IOException {
        int count = in.readInt();
        List<BlockPatch> out = new ArrayList<BlockPatch>(count);
        for (int i = 0; i < count; i++) {
            int x = in.readInt();
            int y = in.readInt();
            int z = in.readInt();
            String block = text(in);
            out.add(new BlockPatch(x, y, z, block, text(in)));
        }
        return out;
    }

    static void world(DataOutputStream out, FastWorld w) throws IOException {
        out.writeBoolean(w != null);
        if (w == null) return;
        out.writeUTF(w.rules().version);
        out.writeUTF(Sines.kind().name());
        out.writeInt(w.minX());
        out.writeInt(w.minY());
        out.writeInt(w.minZ());
        out.writeInt(w.maxX());
        out.writeInt(w.maxY());
        out.writeInt(w.maxZ());
        Map<BlockKind, Integer> known = new IdentityHashMap<BlockKind, Integer>();
        BlockKind now = null;
        int run = 0;
        for (int y = w.minY(); y <= w.maxY(); y++) {
            for (int z = w.minZ(); z <= w.maxZ(); z++) {
                for (int x = w.minX(); x <= w.maxX(); x++) {
                    BlockKind k = w.at(x, y, z);
                    if (k == now) {
                        run++;
                        continue;
                    }
                    if (run > 0) cells(out, known, now, run);
                    now = k;
                    run = 1;
                }
            }
        }
        if (run > 0) cells(out, known, now, run);
        out.writeInt(0);
    }

    private static void cells(DataOutputStream out, Map<BlockKind, Integer> known, BlockKind k, int run) throws IOException {
        out.writeInt(run);
        Integer at = known.get(k);
        out.writeInt(at == null ? known.size() : at);
        if (at != null) return;
        known.put(k, known.size());
        out.writeUTF(k.id);
        out.writeInt(k.meta);
        out.writeInt(k.flags);
        out.writeFloat(k.slipperiness);
        numbers(out, k.boxes);
    }

    static FastWorld world(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        MovementRules rules = MovementRules.forVersion(in.readUTF());
        Sines.use(Sines.Kind.valueOf(in.readUTF()));
        int x0 = in.readInt();
        int y0 = in.readInt();
        int z0 = in.readInt();
        int x1 = in.readInt();
        int y1 = in.readInt();
        int z1 = in.readInt();
        FastWorld w = new FastWorld(x0, y0, z0, x1, y1, z1).play(rules);
        List<BlockKind> known = new ArrayList<BlockKind>();
        int x = x0;
        int y = y0;
        int z = z0;
        int run;
        while ((run = in.readInt()) > 0) {
            int at = in.readInt();
            if (at == known.size()) {
                String id = in.readUTF();
                int meta = in.readInt();
                int flags = in.readInt();
                float slip = in.readFloat();
                BlockKind k = new BlockKind(id, meta, flags, slip, numbers(in));
                known.add(k.equals(BlockKind.EMPTY) ? BlockKind.EMPTY : k);
            }
            BlockKind k = known.get(at);
            for (int i = 0; i < run; i++) {
                if (k != BlockKind.EMPTY) w.set(x, y, z, k);
                if (++x > x1) {
                    x = x0;
                    if (++z > z1) {
                        z = z0;
                        y++;
                    }
                }
            }
        }
        return w;
    }

    static void rows(DataOutputStream out, List<InputRow> rows) throws IOException {
        out.writeInt(rows.size());
        for (InputRow r : rows) row(out, r);
    }

    static List<InputRow> rows(DataInputStream in) throws IOException {
        int count = in.readInt();
        List<InputRow> out = new ArrayList<InputRow>(count);
        for (int i = 0; i < count; i++) out.add(row(in));
        return out;
    }

    private static void row(DataOutputStream out, InputRow r) throws IOException {
        int keys = 0;
        for (InputRow.Key k : InputRow.Key.ALL) if (r.isKeyActive(k)) keys |= 1 << k.ordinal();
        out.writeInt(keys);
        out.writeByte((r.isYawLocked() ? 1 : 0) | (r.isPitchLocked() ? 2 : 0) | (r.isTeleportEnabled() ? 4 : 0));
        number(out, r.getYaw());
        number(out, r.getPitch());
        out.writeInt(r.getHotbarSlot());
        for (MovementEffect e : MovementEffect.all()) out.writeInt(r.getEffectLevel(e));
    }

    private static InputRow row(DataInputStream in) throws IOException {
        InputRow r = new InputRow();
        int keys = in.readInt();
        for (InputRow.Key k : InputRow.Key.ALL) if ((keys & 1 << k.ordinal()) != 0) r.setKeyActive(k, true);
        int flags = in.readByte();
        r.setYawLocked((flags & 1) != 0);
        r.setPitchLocked((flags & 2) != 0);
        r.setTeleportEnabled((flags & 4) != 0);
        r.setYaw(number(in));
        r.setPitch(number(in));
        r.setHotbarSlot(in.readInt());
        for (MovementEffect e : MovementEffect.all()) r.setEffectLevel(e, in.readInt());
        return r;
    }

    static void constraint(DataOutputStream out, Constraint c) throws IOException {
        out.writeInt(c.getField().ordinal());
        out.writeInt(c.getOp().ordinal());
        out.writeDouble(c.getValue());
        out.writeDouble(c.getTypedLo());
        out.writeDouble(c.getTypedHi());
        out.writeBoolean(c.isLoInclusive());
        out.writeBoolean(c.isHiInclusive());
        out.writeBoolean(c.isEnabled());
        out.writeBoolean(c.isVsOther());
        out.writeBoolean(c.getRefTick() != null);
        if (c.getRefTick() != null) out.writeInt(c.getRefTick());
    }

    static Constraint constraint(DataInputStream in) throws IOException {
        Constraint.Field field = Constraint.Field.values()[in.readInt()];
        Constraint.Op op = Constraint.Op.values()[in.readInt()];
        double value = in.readDouble();
        double lo = in.readDouble();
        double hi = in.readDouble();
        boolean loInclusive = in.readBoolean();
        boolean hiInclusive = in.readBoolean();
        Constraint c = op == Constraint.Op.IN ? Constraint.range(field, lo, hi, loInclusive, hiInclusive) : Constraint.scalar(field, op, value);
        c.setEnabled(in.readBoolean());
        c.setVsOther(in.readBoolean());
        if (in.readBoolean()) c.setRefTick(in.readInt());
        return c;
    }

    private static void overrides(DataOutputStream out, List<BlockOverride> all) throws IOException {
        out.writeInt(all.size());
        for (BlockOverride o : all) {
            out.writeInt(o.startTick);
            out.writeInt(o.endTick);
            out.writeInt(o.x);
            out.writeInt(o.y);
            out.writeInt(o.z);
            out.writeUTF(o.block);
            out.writeUTF(o.before);
            out.writeBoolean(o.player);
        }
    }

    private static List<BlockOverride> overrides(DataInputStream in) throws IOException {
        int count = in.readInt();
        List<BlockOverride> out = new ArrayList<BlockOverride>(count);
        for (int i = 0; i < count; i++) {
            int start = in.readInt();
            int end = in.readInt();
            int x = in.readInt();
            int y = in.readInt();
            int z = in.readInt();
            String block = in.readUTF();
            String before = in.readUTF();
            out.add(new BlockOverride(start, end, x, y, z, block, before, in.readBoolean()));
        }
        return out;
    }

    static void start(DataOutputStream out, FastRoute.Start s) throws IOException {
        out.writeBoolean(s != null);
        if (s == null) return;
        vector(out, s.position);
        vector(out, s.velocity);
        out.writeFloat(s.yaw);
        StartResumeState r = s.resume;
        out.writeBoolean(r != null);
        if (r == null) return;
        out.writeBoolean(r.onGround);
        out.writeBoolean(r.wallContact);
        out.writeBoolean(r.softWallContact);
        out.writeBoolean(r.sprinting);
        out.writeInt(r.sprintWindow);
        out.writeInt(r.sprintTicksLeft);
        out.writeInt(r.jumpCooldown);
        out.writeFloat(r.airSprintFactor);
        out.writeBoolean(r.stuckMultiplier != null);
        if (r.stuckMultiplier != null) vector(out, r.stuckMultiplier);
        int held = 0;
        for (InputRow.Key k : r.heldLastTick) held |= 1 << k.ordinal();
        out.writeInt(held);
    }

    static FastRoute.Start start(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        Vec3dCore position = vector(in);
        Vec3dCore velocity = vector(in);
        float yaw = in.readFloat();
        if (!in.readBoolean()) return new FastRoute.Start(position, velocity, yaw, null);
        StartResumeState r = new StartResumeState();
        r.onGround = in.readBoolean();
        r.wallContact = in.readBoolean();
        r.softWallContact = in.readBoolean();
        r.sprinting = in.readBoolean();
        r.sprintWindow = in.readInt();
        r.sprintTicksLeft = in.readInt();
        r.jumpCooldown = in.readInt();
        r.airSprintFactor = in.readFloat();
        if (in.readBoolean()) r.stuckMultiplier = vector(in);
        int held = in.readInt();
        for (InputRow.Key k : InputRow.Key.ALL) if ((held & 1 << k.ordinal()) != 0) r.heldLastTick.add(k);
        return new FastRoute.Start(position, velocity, yaw, r);
    }

    private static void vector(DataOutputStream out, Vec3dCore v) throws IOException {
        out.writeDouble(v.x);
        out.writeDouble(v.y);
        out.writeDouble(v.z);
    }

    private static Vec3dCore vector(DataInputStream in) throws IOException {
        double x = in.readDouble();
        double y = in.readDouble();
        return new Vec3dCore(x, y, in.readDouble());
    }

    private static void number(DataOutputStream out, Float f) throws IOException {
        out.writeBoolean(f != null);
        if (f != null) out.writeFloat(f);
    }

    private static Float number(DataInputStream in) throws IOException {
        return in.readBoolean() ? (Float) in.readFloat() : null;
    }

    private static void numbers(DataOutputStream out, double[] values) throws IOException {
        out.writeInt(values.length);
        for (double v : values) out.writeDouble(v);
    }

    private static double[] numbers(DataInputStream in) throws IOException {
        double[] out = new double[in.readInt()];
        for (int i = 0; i < out.length; i++) out[i] = in.readDouble();
        return out;
    }

    static void text(DataOutputStream out, String s) throws IOException {
        out.writeBoolean(s != null);
        if (s == null) return;
        byte[] bytes = s.getBytes("UTF-8");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static String text(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        return new String(bytes, "UTF-8");
    }
}
