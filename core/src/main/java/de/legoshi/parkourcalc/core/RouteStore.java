package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

final class RouteStore {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.kept"));
    static final String PLACE = ".cache";
    private static final String NAME = "routes.bin";
    private static final int MARK = 0x504B4352;
    private static final int VERSION = 3;
    private static final int HEAD = 8;
    private static final long MOST_BYTES = Long.getLong("pkc.route.keptBytes", 16L << 20);
    private static final int MOST_WORLDS = 3;
    private static final int MOST_RECORD = 1 << 20;

    private final Path file;
    private final String build;
    private final Map<Long, List<RouteKept>> byGoal = new HashMap<Long, List<RouteKept>>();
    private final ArrayDeque<RouteKept> order = new ArrayDeque<RouteKept>();
    private final ArrayDeque<RouteKept> unsaved = new ArrayDeque<RouteKept>();
    private long held;
    private long written;
    private boolean loading;
    private boolean loaded;
    private boolean writing;

    RouteStore(Path folder, String build) {
        file = folder == null ? null : folder.resolve(PLACE).resolve(NAME);
        this.build = build;
        loaded = file == null;
    }

    String build() {
        return build;
    }

    synchronized void open() {
        if (loaded || loading) return;
        loading = true;
        background("pkc-route-kept-read", this::load);
    }

    void openNow() {
        synchronized (this) {
            if (loaded || loading) return;
            loading = true;
        }
        load();
    }

    synchronized boolean ready() {
        return loaded;
    }

    synchronized int size() {
        return order.size();
    }

    synchronized long bytes() {
        return held;
    }

    synchronized List<RouteKept> to(long goal) {
        List<RouteKept> known = byGoal.get(goal);
        return known == null ? new ArrayList<RouteKept>() : new ArrayList<RouteKept>(known);
    }

    synchronized List<RouteKept> near(Vec3dCore from, double[] goal, String rules, double reach, int most) {
        List<RouteKept> out = new ArrayList<RouteKept>();
        java.util.Iterator<RouteKept> last = order.descendingIterator();
        while (last.hasNext() && out.size() < most) {
            RouteKept k = last.next();
            if (k.start.length > 0 && k.rules.equals(rules) && k.around(from, goal, reach)) out.add(k);
        }
        return out;
    }

    synchronized boolean keep(RouteKept fresh) {
        if (!put(fresh)) return false;
        trim();
        if (file != null) {
            unsaved.add(fresh);
            if (loaded) save();
        }
        return true;
    }

    synchronized void drop(RouteKept old) {
        List<RouteKept> known = byGoal.get(old.goal);
        if (known == null || !known.remove(old)) return;
        if (known.isEmpty()) byGoal.remove(old.goal);
        order.remove(old);
        held -= size(old);
    }

    private boolean put(RouteKept fresh) {
        List<RouteKept> others = new ArrayList<RouteKept>();
        for (RouteKept old : to(fresh.goal)) {
            if (!fresh.replaces(old)) continue;
            if (fresh.blocks != old.blocks || !java.util.Arrays.equals(fresh.box, old.box)) {
                others.add(old);
                continue;
            }
            if (!fresh.better(old)) return false;
            drop(old);
        }
        while (others.size() >= MOST_WORLDS) drop(others.remove(0));
        byGoal.computeIfAbsent(fresh.goal, g -> new ArrayList<RouteKept>()).add(fresh);
        order.add(fresh);
        held += size(fresh);
        return true;
    }

    private void trim() {
        while (held > MOST_BYTES / 2 && order.size() > 1) drop(order.peek());
    }

    private static long size(RouteKept k) {
        return 320L + k.start.length + 8L * k.states.length + k.route.length + k.state.length + k.joint.length;
    }

    private void load() {
        List<RouteKept> read = new ArrayList<RouteKept>();
        long good = 0L;
        try {
            good = read(read);
        } catch (Throwable e) {
            System.out.println("[PKC-ROUTE] kept routes not read: " + e);
        }
        synchronized (this) {
            List<RouteKept> since = new ArrayList<RouteKept>(order);
            order.clear();
            byGoal.clear();
            held = 0L;
            for (RouteKept k : read) put(k);
            for (RouteKept k : since) put(k);
            trim();
            written = good;
            loaded = true;
            loading = false;
            if (!unsaved.isEmpty()) save();
        }
    }

    private long read(List<RouteKept> into) throws IOException {
        if (!Files.isRegularFile(file)) return 0L;
        long good = 0L;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != MARK || in.readInt() != VERSION) return 0L;
            good = HEAD;
            while (true) {
                int length = in.readInt();
                long sum = in.readLong();
                if (length <= 0 || length > MOST_RECORD) break;
                byte[] payload = new byte[length];
                in.readFully(payload);
                if (sum(payload) != sum) break;
                into.add(RouteKept.read(payload));
                good += 12L + length;
            }
        } catch (EOFException end) {
            return good;
        }
        return good;
    }

    private void save() {
        if (writing) return;
        writing = true;
        background("pkc-route-kept-write", this::write);
    }

    private void write() {
        while (true) {
            List<RouteKept> fresh;
            List<RouteKept> all = null;
            long from;
            synchronized (this) {
                if (unsaved.isEmpty()) {
                    writing = false;
                    return;
                }
                fresh = new ArrayList<RouteKept>(unsaved);
                unsaved.clear();
                from = written;
                if (from < HEAD || from > MOST_BYTES) all = new ArrayList<RouteKept>(order);
            }
            try {
                long end = all != null ? rewrite(all) : append(fresh, from);
                synchronized (this) {
                    written = end;
                }
            } catch (Throwable e) {
                System.out.println("[PKC-ROUTE] kept routes not written: " + e);
                synchronized (this) {
                    written = 0L;
                }
            }
        }
    }

    private long append(List<RouteKept> fresh, long from) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) < from) return rewriteAll();
        byte[] bytes = records(fresh);
        try (java.nio.channels.FileChannel to = java.nio.channels.FileChannel.open(file, StandardOpenOption.WRITE)) {
            to.truncate(from);
            to.position(from);
            java.nio.ByteBuffer left = java.nio.ByteBuffer.wrap(bytes);
            while (left.hasRemaining()) to.write(left);
        }
        return from + bytes.length;
    }

    private long rewriteAll() throws IOException {
        List<RouteKept> all;
        synchronized (this) {
            all = new ArrayList<RouteKept>(order);
        }
        return rewrite(all);
    }

    private long rewrite(List<RouteKept> all) throws IOException {
        Files.createDirectories(file.getParent());
        Path fresh = file.resolveSibling(NAME + ".tmp");
        byte[] bytes = records(all);
        ByteArrayOutputStream whole = new ByteArrayOutputStream(bytes.length + HEAD);
        DataOutputStream out = new DataOutputStream(whole);
        out.writeInt(MARK);
        out.writeInt(VERSION);
        out.write(bytes);
        Files.write(fresh, whole.toByteArray());
        Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        return whole.size();
    }

    private static byte[] records(List<RouteKept> all) {
        return RouteHelperWire.pack(out -> {
            for (RouteKept k : all) {
                byte[] payload = k.pack();
                if (payload.length > MOST_RECORD) continue;
                out.writeInt(payload.length);
                out.writeLong(sum(payload));
                out.write(payload);
            }
        });
    }

    private static long sum(byte[] payload) {
        CRC32 crc = new CRC32();
        crc.update(payload, 0, payload.length);
        return crc.getValue();
    }

    private static void background(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }
}
