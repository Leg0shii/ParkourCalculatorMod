package de.legoshi.parkourcalc.core.record;

import de.legoshi.parkourcalc.core.TurnReference;
import de.legoshi.parkourcalc.core.anglesolver.profile.TurnProfile;
import de.legoshi.parkourcalc.core.save.FileSystemSaveStore;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

public final class HumanRecorder {

    public static final String FORMAT = "pkc-human-recording";
    public static final int FORMAT_VERSION = 3;
    public static final String DIRECTORY = "recordings";
    public static final String EXTENSION = ".jsonl";

    private static final long FLUSH_INTERVAL_NANOS = 1_000_000_000L;

    private static final int KIND_TICK = 1;
    private static final int KIND_TICK_END = 2;
    private static final int KIND_MOUSE = 3;
    private static final int KIND_FRAME = 4;
    private static final int KIND_KEY = 5;
    private static final int KIND_BUTTON = 6;
    private static final int KIND_END = 7;

    private static final class Event {
        final int kind;
        final long us;
        final long eventNs;
        final int i1;
        final int i2;
        final boolean b1;
        final double d1;
        final double d2;
        final double d3;
        final float f1;
        final float f2;

        Event(int kind, long us, long eventNs, int i1, int i2, boolean b1,
              double d1, double d2, double d3, float f1, float f2) {
            this.kind = kind;
            this.us = us;
            this.eventNs = eventNs;
            this.i1 = i1;
            this.i2 = i2;
            this.b1 = b1;
            this.d1 = d1;
            this.d2 = d2;
            this.d3 = d3;
            this.f1 = f1;
            this.f2 = f2;
        }
    }

    private final Supplier<FileSystemSaveStore> store;
    private final Supplier<Float> sensitivity;
    private volatile boolean recording;
    private Writer out;
    private Path file;
    private volatile long startNanos;
    private long startedAtEpochMs;
    private int tick = -1;
    private boolean tickOpen;
    private final AtomicInteger tickCount = new AtomicInteger();
    private final AtomicInteger mouseCount = new AtomicInteger();
    private final AtomicInteger keyCount = new AtomicInteger();
    private final AtomicInteger frameCount = new AtomicInteger();
    private boolean frameSeen;
    private float frameYaw;
    private float framePitch;
    private volatile Path lastFile;
    private volatile String lastError;
    private volatile String keyCodes = "unknown";
    private ConcurrentLinkedQueue<Event> queue;
    private Thread writerThread;

    public HumanRecorder(Supplier<FileSystemSaveStore> store, Supplier<Float> sensitivity) {
        this.store = store;
        this.sensitivity = sensitivity;
    }

    public boolean isRecording() {
        return recording;
    }

    public void setKeyCodes(String keyCodes) {
        this.keyCodes = keyCodes;
    }

    public int tickCount() {
        return tickCount.get();
    }

    public int mouseCount() {
        return mouseCount.get();
    }

    public int keyCount() {
        return keyCount.get();
    }

    public int frameCount() {
        return frameCount.get();
    }

    public Path lastFile() {
        return lastFile;
    }

    public String lastError() {
        return lastError;
    }

    public long elapsedMs() {
        return recording ? (System.nanoTime() - startNanos) / 1_000_000L : 0L;
    }

    public Path directory() {
        FileSystemSaveStore s = store.get();
        return s == null ? null : s.getSaveDir().resolve(DIRECTORY);
    }

    public synchronized boolean start() {
        if (recording) return false;
        Path dir = directory();
        lastError = null;
        if (dir == null) {
            lastError = "no save folder";
            return false;
        }
        startNanos = System.nanoTime();
        startedAtEpochMs = System.currentTimeMillis();
        tick = -1;
        tickOpen = false;
        tickCount.set(0);
        mouseCount.set(0);
        keyCount.set(0);
        frameCount.set(0);
        frameSeen = false;
        try {
            Files.createDirectories(dir);
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date(startedAtEpochMs));
            file = dir.resolve("recording_" + stamp + EXTENSION);
            for (int i = 2; Files.exists(file); i++) file = dir.resolve("recording_" + stamp + "_" + i + EXTENSION);
            out = new BufferedWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE), 1 << 16);
            out.write(header());
            out.write('\n');
        } catch (IOException e) {
            lastError = e.getMessage();
            closeQuietly(out);
            out = null;
            return false;
        }
        ConcurrentLinkedQueue<Event> q = new ConcurrentLinkedQueue<>();
        this.queue = q;
        final Writer targetOut = this.out;
        Thread t = new Thread(() -> drainLoop(q, targetOut), "pkc-recorder-io");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        this.writerThread = t;
        recording = true;
        t.start();
        return true;
    }

    public synchronized Path stop() {
        if (!recording) return null;
        ConcurrentLinkedQueue<Event> q = this.queue;
        Thread t = this.writerThread;
        if (q != null) {
            q.add(new Event(KIND_END, micros(), 0L, tickCount.get(), mouseCount.get(), false,
                    keyCount.get(), frameCount.get(), 0.0, 0f, 0f));
        }
        recording = false;
        if (t != null) {
            LockSupport.unpark(t);
            try {
                t.join(5000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        this.writerThread = null;
        this.queue = null;
        this.out = null;
        if (lastError != null) return null;
        lastFile = file;
        return file;
    }

    public void tickStart(double x, double y, double z, float yaw, float pitch, boolean ground) {
        if (!recording) return;
        int t = ++tick;
        tickOpen = true;
        tickCount.incrementAndGet();
        enqueue(new Event(KIND_TICK, micros(), 0L, t, 0, ground, x, y, z, yaw, pitch));
    }

    public void tickEnd(boolean w, boolean a, boolean s, boolean d, boolean jump, boolean sneak,
                        boolean sprintKey, boolean sprinting) {
        if (!recording || !tickOpen) return;
        tickOpen = false;
        int mask = TurnReference.mask(w, a, s, d, jump, sneak, sprintKey);
        enqueue(new Event(KIND_TICK_END, micros(), 0L, tick, mask, sprinting, 0.0, 0.0, 0.0, 0f, 0f));
    }

    public void mouse(long eventNs, double dx, double dy, float yaw, float pitch) {
        if (!recording || (dx == 0.0 && dy == 0.0)) return;
        mouseCount.incrementAndGet();
        enqueue(new Event(KIND_MOUSE, micros(), eventNs, 0, 0, false, dx, dy, 0.0, yaw, pitch));
    }

    public void frame(float yaw, float pitch) {
        if (!recording || (frameSeen && yaw == frameYaw && pitch == framePitch)) return;
        frameSeen = true;
        frameYaw = yaw;
        framePitch = pitch;
        frameCount.incrementAndGet();
        enqueue(new Event(KIND_FRAME, micros(), 0L, 0, 0, false, 0.0, 0.0, 0.0, yaw, pitch));
    }

    public void key(long eventNs, int code, boolean down) {
        if (!recording) return;
        keyCount.incrementAndGet();
        enqueue(new Event(KIND_KEY, micros(), eventNs, code, 0, down, 0.0, 0.0, 0.0, 0f, 0f));
    }

    public void button(long eventNs, int button, boolean down) {
        if (!recording) return;
        keyCount.incrementAndGet();
        enqueue(new Event(KIND_BUTTON, micros(), eventNs, button, 0, down, 0.0, 0.0, 0.0, 0f, 0f));
    }

    private void enqueue(Event e) {
        ConcurrentLinkedQueue<Event> q = this.queue;
        if (q == null) return;
        q.add(e);
        Thread t = this.writerThread;
        if (t != null) LockSupport.unpark(t);
    }

    private void drainLoop(ConcurrentLinkedQueue<Event> q, Writer target) {
        StringBuilder sb = new StringBuilder(256);
        long lastFlush = System.nanoTime();
        boolean dirty = false;
        try {
            while (true) {
                Event e = q.poll();
                if (e == null) {
                    long now = System.nanoTime();
                    if (dirty && now - lastFlush >= FLUSH_INTERVAL_NANOS) {
                        target.flush();
                        lastFlush = now;
                        dirty = false;
                    }
                    if (!recording && q.isEmpty()) break;
                    LockSupport.parkNanos(10_000_000L);
                    continue;
                }
                sb.setLength(0);
                formatEvent(sb, e);
                sb.append('\n');
                target.write(sb.toString());
                dirty = true;
                if (e.kind == KIND_END) break;
                long now = System.nanoTime();
                if (now - lastFlush >= FLUSH_INTERVAL_NANOS) {
                    target.flush();
                    lastFlush = now;
                    dirty = false;
                }
            }
            target.flush();
            target.close();
        } catch (IOException ex) {
            lastError = ex.getMessage();
            recording = false;
            closeQuietly(target);
        }
    }

    private static void formatEvent(StringBuilder sb, Event e) {
        switch (e.kind) {
            case KIND_TICK:
                sb.append("{\"e\":\"tick\",\"t\":").append(e.i1).append(",\"us\":").append(e.us)
                        .append(",\"x\":"); appendNum(sb, e.d1);
                sb.append(",\"y\":"); appendNum(sb, e.d2);
                sb.append(",\"z\":"); appendNum(sb, e.d3);
                sb.append(",\"yaw\":"); appendNum(sb, e.f1);
                sb.append(",\"pitch\":"); appendNum(sb, e.f2);
                sb.append(",\"ground\":").append(e.b1).append('}');
                break;
            case KIND_TICK_END:
                String k = e.i2 == 0 ? "" : TurnReference.keysText(e.i2);
                sb.append("{\"e\":\"tickEnd\",\"t\":").append(e.i1).append(",\"us\":").append(e.us)
                        .append(",\"keys\":\"").append(k).append("\",\"sprinting\":").append(e.b1).append('}');
                break;
            case KIND_MOUSE:
                sb.append("{\"e\":\"mouse\",\"us\":").append(e.us);
                if (e.eventNs != 0L) sb.append(",\"eventNs\":").append(e.eventNs);
                sb.append(",\"dx\":"); appendNum(sb, e.d1);
                sb.append(",\"dy\":"); appendNum(sb, e.d2);
                sb.append(",\"yaw\":"); appendNum(sb, e.f1);
                sb.append(",\"pitch\":"); appendNum(sb, e.f2);
                sb.append('}');
                break;
            case KIND_FRAME:
                sb.append("{\"e\":\"frame\",\"us\":").append(e.us)
                        .append(",\"yaw\":"); appendNum(sb, e.f1);
                sb.append(",\"pitch\":"); appendNum(sb, e.f2);
                sb.append('}');
                break;
            case KIND_KEY:
                sb.append("{\"e\":\"key\",\"us\":").append(e.us);
                if (e.eventNs != 0L) sb.append(",\"eventNs\":").append(e.eventNs);
                sb.append(",\"code\":").append(e.i1).append(",\"down\":").append(e.b1).append('}');
                break;
            case KIND_BUTTON:
                sb.append("{\"e\":\"button\",\"us\":").append(e.us);
                if (e.eventNs != 0L) sb.append(",\"eventNs\":").append(e.eventNs);
                sb.append(",\"button\":").append(e.i1).append(",\"down\":").append(e.b1).append('}');
                break;
            case KIND_END:
                sb.append("{\"e\":\"end\",\"us\":").append(e.us)
                        .append(",\"ticks\":").append(e.i1)
                        .append(",\"mouse\":").append(e.i2)
                        .append(",\"keys\":").append((int) e.d1)
                        .append(",\"frames\":").append((int) e.d2).append('}');
                break;
            default:
                break;
        }
    }

    private String header() {
        FileSystemSaveStore s = store.get();
        float sens = sensitivity.get();
        return "{\"e\":\"header\",\"format\":\"" + FORMAT + "\",\"version\":" + FORMAT_VERSION
                + ",\"modVersion\":" + quote(s == null ? null : s.getModVersion())
                + ",\"mcVersion\":" + quote(s == null ? null : s.getMcVersion())
                + ",\"startedAtEpochMs\":" + startedAtEpochMs
                + ",\"sensitivity\":" + fmt(sens) + ",\"pixelDeg\":" + fmt(TurnProfile.pixelDeg(sens))
                + ",\"keyCodes\":" + quote(keyCodes)
                + ",\"timeUnit\":\"us since start\""
                + ",\"frameRows\":\"yaw and pitch after each frame's mouse update, written when changed\"}";
    }

    private static void closeQuietly(Writer w) {
        if (w == null) return;
        try {
            w.close();
        } catch (IOException ignored) {
        }
    }

    private long micros() {
        return (System.nanoTime() - startNanos) / 1000L;
    }

    private static void appendNum(StringBuilder sb, double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) sb.append("null");
        else sb.append(v);
    }

    private static String fmt(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "null";
        return Double.toString(v);
    }

    private static String quote(String s) {
        if (s == null) return "null";
        return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
