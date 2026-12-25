package de.legoshi.parkourcalc.core.route;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class RouteWire {

    static final int READY = 1;
    static final int PRESS = 2;
    static final int STOP = 3;
    static final int FORGET = 4;
    static final int ALIVE = 5;
    static final int ROUTE = 6;
    static final int PROGRESS = 7;
    static final int LINE = 8;

    private static final List<String> OWN = Arrays.asList("id", "owner", "modCount");
    private static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().setExclusionStrategies(new ExclusionStrategy() {
        @Override
        public boolean shouldSkipField(FieldAttributes f) {
            return f.getDeclaringClass() == InputRow.class && OWN.contains(f.getName());
        }

        @Override
        public boolean shouldSkipClass(Class<?> c) {
            return false;
        }
    }).create();

    private RouteWire() {
    }

    static String json(Object value) {
        return GSON.toJson(value);
    }

    static <T> T read(String json, Class<T> type) {
        return GSON.fromJson(json, type);
    }

    static void send(DataOutputStream out, int type, int run, Object value) throws IOException {
        synchronized (out) {
            out.writeByte(type);
            out.writeInt(run);
            text(out, value == null ? "" : value instanceof String ? (String) value : json(value));
            out.flush();
        }
    }

    static void press(DataOutputStream out, int run, RouteAsk ask, RouteJob.Worlds worlds) throws IOException {
        synchronized (out) {
            send(out, PRESS, run, ask);
            world(out, worlds.search);
            world(out, worlds.now);
            world(out, worlds.later);
            out.flush();
        }
    }

    static RouteJob.Worlds worlds(DataInputStream in) throws IOException {
        RouteJob.Worlds worlds = new RouteJob.Worlds();
        worlds.search = world(in);
        worlds.now = world(in);
        worlds.later = world(in);
        return worlds;
    }

    private static void text(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static String text(DataInputStream in) throws IOException {
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void world(DataOutputStream out, RouteWorld world) throws IOException {
        out.writeBoolean(world != null);
        if (world == null) return;
        blocks(out, world.base);
        text(out, json(world.changeAt));
        out.writeInt(world.changes.size());
        for (FastWorld change : world.changes) blocks(out, change);
    }

    private static RouteWorld world(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        RouteWorld world = new RouteWorld(blocks(in));
        world.changeAt = read(text(in), int[].class);
        for (int i = in.readInt(); i > 0; i--) world.changes.add(blocks(in));
        return world;
    }

    private static final class Head {
        String rules;
        Sines.Kind sines;
        int[] box;
        List<Kind> kinds = new ArrayList<Kind>();
    }

    private static final class Kind {
        String id;
        int meta;
        int flags;
        float slipperiness;
        double[] boxes;
    }

    private static void blocks(DataOutputStream out, FastWorld w) throws IOException {
        Head head = new Head();
        head.rules = w.rules().version;
        head.sines = Sines.kind();
        head.box = new int[]{w.minX(), w.minY(), w.minZ(), w.maxX(), w.maxY(), w.maxZ()};
        Map<BlockKind, Integer> known = new IdentityHashMap<BlockKind, Integer>();
        List<int[]> runs = new ArrayList<int[]>();
        int[] run = {-1, 0};
        for (int y = w.minY(); y <= w.maxY(); y++) {
            for (int z = w.minZ(); z <= w.maxZ(); z++) {
                for (int x = w.minX(); x <= w.maxX(); x++) {
                    BlockKind k = w.at(x, y, z);
                    Integer at = known.get(k);
                    if (at == null) {
                        at = known.size();
                        known.put(k, at);
                        head.kinds.add(kind(k));
                    }
                    if (at != run[0]) runs.add(run = new int[]{at, 0});
                    run[1]++;
                }
            }
        }
        text(out, json(head));
        out.writeInt(runs.size());
        for (int[] r : runs) {
            out.writeInt(r[0]);
            out.writeInt(r[1]);
        }
    }

    private static Kind kind(BlockKind k) {
        Kind out = new Kind();
        out.id = k.id;
        out.meta = k.meta;
        out.flags = k.flags;
        out.slipperiness = k.slipperiness;
        out.boxes = k.boxes;
        return out;
    }

    private static FastWorld blocks(DataInputStream in) throws IOException {
        Head head = read(text(in), Head.class);
        Sines.use(head.sines);
        int[] b = head.box;
        FastWorld w = new FastWorld(b[0], b[1], b[2], b[3], b[4], b[5]).play(MovementRules.forVersion(head.rules));
        List<BlockKind> kinds = new ArrayList<BlockKind>();
        for (Kind k : head.kinds) {
            BlockKind made = new BlockKind(k.id, k.meta, k.flags, k.slipperiness, k.boxes);
            kinds.add(made.equals(BlockKind.EMPTY) ? BlockKind.EMPTY : made);
        }
        int wide = b[3] - b[0] + 1;
        int deep = b[5] - b[2] + 1;
        int cell = 0;
        for (int i = in.readInt(); i > 0; i--) {
            BlockKind k = kinds.get(in.readInt());
            int end = cell + in.readInt();
            if (k == BlockKind.EMPTY) cell = end;
            for (; cell < end; cell++) w.set(b[0] + cell % wide, b[1] + cell / (wide * deep), b[2] + cell / wide % deep, k);
        }
        return w;
    }
}
