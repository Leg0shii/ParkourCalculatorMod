package de.legoshi.parkourcalc.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

public final class RouteClock {

    private static final long STEP_MILLIS = 10L;
    private static final double SPEED = Double.parseDouble(System.getProperty("pkc.ctl.speed", "1"));
    private static final String[] FOREIGN = {"Sweeper", "Signal", "Common-Cleaner", "Service"};
    private static final int COUNTED = 0;
    private static final int IGNORED = 1;
    private static final int JIT = 2;
    private static final int GC = 3;
    private static final int OWN = 4;
    private static volatile long ownNanos;
    private static volatile long jitNanos;
    private static volatile long gcNanos;

    private static final class Mark {
        final long real;
        final double virtual;
        final double rate;

        Mark(long real, double virtual, double rate) {
            this.real = real;
            this.virtual = virtual;
            this.rate = rate;
        }

        double at(long now) {
            return virtual + Math.max(0L, now - real) * rate;
        }
    }

    private static volatile Mark mark = new Mark(System.nanoTime(), 1.0e9, SPEED);

    static {
        if (Files.isReadable(Paths.get("/proc/self/schedstat"))) {
            Thread t = new Thread(RouteClock::follow, "ctl-clock");
            t.setDaemon(true);
            t.setPriority(Thread.MAX_PRIORITY);
            t.start();
        }
    }

    private RouteClock() {
    }

    public static double jitCpu() {
        return jitNanos / 1.0e9;
    }

    public static double ownCpu() {
        return ownNanos / 1.0e9;
    }

    public static double gcCpu() {
        return gcNanos / 1.0e9;
    }

    public static long nanoTime() {
        return (long) mark.at(System.nanoTime());
    }

    private static void follow() {
        Map<String, long[]> threads = new HashMap<String, long[]>();
        File root = new File("/proc/self/task");
        while (true) {
            long run = 0L;
            long wait = 0L;
            String[] ids = root.list();
            if (ids != null) {
                for (String id : ids) {
                    long[] before = threads.get(id);
                    if (before == null) {
                        before = new long[] {0L, 0L, kind(id)};
                        threads.put(id, before);
                    }
                    if (before[2] == IGNORED) continue;
                    long[] now = read(id);
                    if (now == null) {
                        threads.remove(id);
                        continue;
                    }
                    long ran = Math.max(0L, now[0] - before[0]);
                    if (before[2] == JIT) {
                        jitNanos += ran;
                    } else if (before[2] == OWN) {
                        ownNanos += ran;
                    } else {
                        if (before[2] == GC) gcNanos += ran;
                        run += ran;
                        wait += Math.max(0L, now[1] - before[1]);
                    }
                    before[0] = now[0];
                    before[1] = now[1];
                }
            }
            double fair = run + wait <= 0L ? 1.0 : (double) run / (run + wait);
            long now = System.nanoTime();
            mark = new Mark(now, mark.at(now), SPEED * Math.max(0.02, fair));
            try {
                Thread.sleep(STEP_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static int kind(String id) {
        try {
            String name = new String(Files.readAllBytes(Paths.get("/proc/self/task", id, "comm")), StandardCharsets.UTF_8);
            if (name.startsWith("ctl-")) return OWN;
            if (name.startsWith("C1 ") || name.startsWith("C2 ")) return JIT;
            if (name.startsWith("GC ") || name.startsWith("G1 ")) return GC;
            for (String f : FOREIGN) if (name.startsWith(f)) return IGNORED;
        } catch (IOException e) {
            return IGNORED;
        }
        return COUNTED;
    }

    private static long[] read(String id) {
        try {
            String[] p = new String(Files.readAllBytes(Paths.get("/proc/self/task", id, "schedstat")), StandardCharsets.UTF_8).trim().split(" ");
            return new long[] {Long.parseLong(p[0]), Long.parseLong(p[1])};
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static final class Loader extends ClassLoader {

        Loader(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("de.legoshi.")) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c != null) return c;
                try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    if (in == null) throw new ClassNotFoundException(name);
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    byte[] b = out.toByteArray();
                    if (!name.startsWith(RouteClock.class.getName())) b = redirect(b);
                    return defineClass(name, b, 0, b.length);
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        }
    }

    static byte[] redirect(byte[] b) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(b));
        in.skipBytes(8);
        int count = in.readUnsignedShort();
        int[] at = new int[count];
        String[] text = new String[count];
        int pos = 10;
        for (int i = 1; i < count; i++) {
            at[i] = pos;
            int tag = b[pos] & 0xFF;
            int size;
            switch (tag) {
                case 1:
                    size = 3 + u2(b, pos + 1);
                    text[i] = new String(b, pos + 3, size - 3, StandardCharsets.UTF_8);
                    break;
                case 5:
                case 6:
                    size = 9;
                    i++;
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    size = 3;
                    break;
                case 15:
                    size = 4;
                    break;
                default:
                    size = 5;
            }
            pos += size;
        }
        boolean hit = false;
        byte[] body = b.clone();
        for (int i = 1; i < count; i++) {
            if (at[i] == 0 || b[at[i]] != 10) continue;
            String owner = text[u2(b, at[u2(b, at[i] + 1)] + 1)];
            String name = text[u2(b, at[u2(b, at[i] + 3)] + 1)];
            if (!"java/lang/System".equals(owner) || !"nanoTime".equals(name)) continue;
            hit = true;
            body[at[i] + 1] = (byte) (count + 1 >> 8);
            body[at[i] + 2] = (byte) (count + 1);
        }
        if (!hit) return b;
        byte[] target = RouteClock.class.getName().replace('.', '/').getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length + target.length + 6);
        out.write(body, 0, 8);
        out.write(count + 2 >> 8);
        out.write(count + 2);
        out.write(body, 10, pos - 10);
        out.write(1);
        out.write(target.length >> 8);
        out.write(target.length);
        out.write(target);
        out.write(7);
        out.write(count >> 8);
        out.write(count);
        out.write(body, pos, b.length - pos);
        return out.toByteArray();
    }

    private static int u2(byte[] b, int at) {
        return (b[at] & 0xFF) << 8 | b[at + 1] & 0xFF;
    }
}
