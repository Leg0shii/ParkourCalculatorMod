package de.legoshi.parkourcalc.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import de.legoshi.parkourcalc.core.io.AtomicFiles;
import de.legoshi.parkourcalc.core.save.FileSystemSaveStore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.function.Supplier;

public final class TurnProfileStore {

    public static final String DIRECTORY = ".onejump";
    public static final String LEGACY_DIRECTORY = "parkourcalculator-onejump";
    public static final String EXTENSION = ".jsonl";
    private static final int IO_BUFFER_BYTES = 64 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().create();

    public static final class Delta {
        public static final String OP_FAV = "fav";
        public static final String OP_DEEP = "deep";

        public final String op;
        public final int number;
        public final boolean favourite;
        public final double[] solvedOffset;

        private Delta(String op, int number, boolean favourite, double[] solvedOffset) {
            this.op = op;
            this.number = number;
            this.favourite = favourite;
            this.solvedOffset = solvedOffset;
        }

        public static Delta fav(int number, boolean favourite) {
            return new Delta(OP_FAV, number, favourite, null);
        }

        public static Delta deep(int number, double[] solvedOffset) {
            return new Delta(OP_DEEP, number, false, solvedOffset);
        }
    }

    public static final class LoadedData {
        public final boolean exists;
        public final TurnReference reference;
        public final List<TurnAttempt> attempts;
        public final int skippedLines;
        public final String error;

        LoadedData(boolean exists, TurnReference reference, List<TurnAttempt> attempts, int skippedLines, String error) {
            this.exists = exists;
            this.reference = reference;
            this.attempts = attempts;
            this.skippedLines = skippedLines;
            this.error = error;
        }
    }

    static final class RowData {
        String keys;
        Double yaw;
        boolean checkKeys;
        boolean checkYaw;
        boolean still;
        String optional;
    }

    static final class LandingData {
        int tick;
        Double xLo;
        Double xHi;
        Double zLo;
        Double zHi;
    }

    static final class HeaderData {
        int version = 2;
        Integer tasFirstTick;
        List<RowData> rows = new ArrayList<RowData>();
        LandingData landing;
    }

    static final class AttemptData {
        int number;
        int firstTick;
        double[] yaws;
        int recorded;
        boolean complete;
        boolean landed;
        boolean inputFailure;
        String verdict;
        Double margin;
        int worstTick;
        int failTick;
        String failKeys;
        String expectedKeys;
        int macro;
        float[] turnStart;
        float[] turnEnd;
        boolean turnFailure;
        Double failTurn;
        ForecastData forecast;
        boolean favourite;
        Integer tasFirstTick;
        Double[] solvedOffset;
        int[] pressed;
        boolean[] keysFailed;
    }

    static final class ForecastData {
        Double[] held;
        Double[] best;
        Double[] bestOffset;
        @SerializedName(value = "failedTick", alternate = "lostTick")
        int failedTick = -1;
        Double[] x;
        Double[] z;
        Double[] vx;
        Double[] vz;
        boolean[] ground;
    }

    private static final float NO_TURN = -1f;

    private final Supplier<FileSystemSaveStore> store;
    private volatile String lastError;
    private volatile int skippedLines;

    public TurnProfileStore(Supplier<FileSystemSaveStore> store) {
        this.store = store;
    }

    public String lastError() {
        return lastError;
    }

    public int skippedLines() {
        return skippedLines;
    }

    public Path fileFor(String name) {
        FileSystemSaveStore s = store.get();
        if (s == null || name == null || name.isEmpty()) return null;
        Path dir = s.getSaveDir().toAbsolutePath().normalize().resolve(DIRECTORY);
        Path p = dir.resolve(name.replace('\\', '/') + EXTENSION).normalize();
        return p.startsWith(dir) ? p : null;
    }

    public void migrateLegacyFolder() {
        FileSystemSaveStore s = store.get();
        if (s == null) return;
        Path saveDir = s.getSaveDir().toAbsolutePath().normalize();
        Path legacy = saveDir.resolveSibling(LEGACY_DIRECTORY);
        Path target = saveDir.resolve(DIRECTORY);
        if (!Files.isDirectory(legacy) || Files.exists(target)) return;
        try {
            Files.createDirectories(saveDir);
            Files.move(legacy, target);
        } catch (Exception e) {
            lastError = e.getMessage();
        }
    }

    public boolean moveToTrash(String name) {
        Path p = fileFor(name);
        if (p == null || !Files.exists(p)) return false;
        Path trash = store.get().getSaveDir().toAbsolutePath().normalize().resolve(FileSystemSaveStore.TRASH_DIR);
        String flat = name.replace('/', '_').replace('\\', '_');
        try {
            Files.createDirectories(trash);
            Files.move(p, trash.resolve("onejump_" + flat + "_" + System.currentTimeMillis() + EXTENSION));
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            return false;
        }
    }

    public LoadedData loadData(String name) {
        Path p = fileFor(name);
        if (p == null || !Files.exists(p)) {
            return new LoadedData(false, new TurnReference(), new ArrayList<TurnAttempt>(), 0, null);
        }
        int skipped = 0;
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(Files.newInputStream(p), StandardCharsets.UTF_8), IO_BUFFER_BYTES)) {
            TurnReference ref = null;
            List<TurnAttempt> attempts = new ArrayList<TurnAttempt>();
            HashMap<Integer, TurnAttempt> byNumber = new HashMap<Integer, TurnAttempt>();
            LineParser parser = new LineParser();
            String line;
            while ((line = in.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                if (ref == null) {
                    HeaderData h = GSON.fromJson(line, HeaderData.class);
                    ref = toReference(h == null ? new HeaderData() : h);
                    continue;
                }
                if (!parser.parseLine(line, ref.tasFirstTick(), byNumber, attempts)) {
                    skipped++;
                }
            }
            return new LoadedData(true, ref == null ? new TurnReference() : ref, attempts, skipped, null);
        } catch (Exception e) {
            String msg = e.getMessage();
            return new LoadedData(true, new TurnReference(), new ArrayList<TurnAttempt>(), skipped,
                    msg == null ? e.getClass().getSimpleName() : msg);
        }
    }

    public boolean load(String name, TurnProfileDocument doc) {
        LoadedData data = loadData(name);
        skippedLines = data.skippedLines;
        lastError = data.error;
        if (!data.exists || data.error != null) {
            doc.reset();
            return false;
        }
        doc.load(data.reference, data.attempts);
        return true;
    }

    public boolean save(String name, TurnReference ref, List<TurnAttempt> attempts) {
        Path p = fileFor(name);
        if (p == null) return false;
        Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
        try {
            Files.createDirectories(p.getParent());
            try (BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(Files.newOutputStream(tmp), StandardCharsets.UTF_8), IO_BUFFER_BYTES)) {
                out.write(GSON.toJson(toHeader(ref)));
                out.write('\n');
                JsonWriter jw = new JsonWriter(out);
                jw.setLenient(true);
                for (int i = 0; i < attempts.size(); i++) {
                    writeAttempt(jw, attempts.get(i));
                    jw.flush();
                    out.write('\n');
                }
            }
            AtomicFiles.replace(tmp, p);
            lastError = null;
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            return false;
        }
    }

    public boolean append(String name, List<TurnAttempt> attempts) {
        Path p = fileFor(name);
        if (p == null || !Files.exists(p)) return false;
        try (BufferedWriter out = new BufferedWriter(
                new OutputStreamWriter(Files.newOutputStream(p, StandardOpenOption.APPEND), StandardCharsets.UTF_8), IO_BUFFER_BYTES)) {
            JsonWriter jw = new JsonWriter(out);
            jw.setLenient(true);
            for (int i = 0; i < attempts.size(); i++) {
                writeAttempt(jw, attempts.get(i));
                jw.flush();
                out.write('\n');
            }
            lastError = null;
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            return false;
        }
    }

    public boolean appendDeltas(String name, List<Delta> deltas) {
        Path p = fileFor(name);
        if (p == null || !Files.exists(p)) return false;
        try (BufferedWriter out = new BufferedWriter(
                new OutputStreamWriter(Files.newOutputStream(p, StandardOpenOption.APPEND), StandardCharsets.UTF_8), IO_BUFFER_BYTES)) {
            JsonWriter jw = new JsonWriter(out);
            jw.setLenient(true);
            for (int i = 0; i < deltas.size(); i++) {
                writeDelta(jw, deltas.get(i));
                jw.flush();
                out.write('\n');
            }
            lastError = null;
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            return false;
        }
    }

    private static void writeDelta(JsonWriter w, Delta d) throws IOException {
        w.beginObject();
        w.name("op").value(d.op);
        w.name("number").value(d.number);
        if (Delta.OP_FAV.equals(d.op)) {
            w.name("favourite").value(d.favourite);
        } else if (Delta.OP_DEEP.equals(d.op)) {
            writeNullableDoubleArray(w, "solvedOffset", d.solvedOffset);
        }
        w.endObject();
    }

    private static void writeAttempt(JsonWriter w, TurnAttempt a) throws IOException {
        w.beginObject();
        w.name("number").value(a.number);
        w.name("firstTick").value(a.firstTick);
        writeDoubleArray(w, "yaws", a.yaws);
        w.name("recorded").value(a.recorded);
        w.name("complete").value(a.complete);
        w.name("landed").value(a.landed);
        w.name("inputFailure").value(a.inputFailure);
        if (a.verdict != null) w.name("verdict").value(a.verdict);
        if (a.hasMargin()) w.name("margin").value(a.margin);
        w.name("worstTick").value(a.worstTick);
        w.name("failTick").value(a.failTick);
        w.name("failKeys").value(TurnReference.keysText(a.failKeys));
        w.name("expectedKeys").value(TurnReference.keysText(a.expectedKeys));
        w.name("macro").value(a.macro);
        writePackedPhases(w, "turnStart", a.turnStart);
        writePackedPhases(w, "turnEnd", a.turnEnd);
        w.name("turnFailure").value(a.turnFailure);
        if (!Double.isNaN(a.failTurn)) w.name("failTurn").value(a.failTurn);
        TurnAttempt.Forecast f = a.forecast;
        if (f != null) {
            w.name("forecast").beginObject();
            writeNullableDoubleArray(w, "held", f.held);
            writeNullableDoubleArray(w, "best", f.best);
            writeNullableDoubleArray(w, "bestOffset", f.bestOffset);
            w.name("failedTick").value(f.failedTick);
            writeNullableDoubleArray(w, "x", f.x);
            writeNullableDoubleArray(w, "z", f.z);
            writeNullableDoubleArray(w, "vx", f.vx);
            writeNullableDoubleArray(w, "vz", f.vz);
            writeBooleanArray(w, "ground", f.ground);
            w.endObject();
        }
        w.name("favourite").value(a.favourite);
        if (a.tasFirstTick >= 0) w.name("tasFirstTick").value(a.tasFirstTick);
        writeNullableDoubleArray(w, "solvedOffset", a.solvedOffset);
        writeIntArray(w, "pressed", a.pressedKeys);
        writeBooleanArray(w, "keysFailed", a.keysFailed);
        w.endObject();
    }

    private static void writeDoubleArray(JsonWriter w, String name, double[] arr) throws IOException {
        if (arr == null) return;
        w.name(name).beginArray();
        for (int i = 0; i < arr.length; i++) w.value(arr[i]);
        w.endArray();
    }

    private static void writeNullableDoubleArray(JsonWriter w, String name, double[] arr) throws IOException {
        if (arr == null) return;
        w.name(name).beginArray();
        for (int i = 0; i < arr.length; i++) {
            double v = arr[i];
            if (Double.isNaN(v)) w.nullValue();
            else w.value(v);
        }
        w.endArray();
    }

    private static void writePackedPhases(JsonWriter w, String name, float[] arr) throws IOException {
        if (arr == null) return;
        w.name(name).beginArray();
        for (int i = 0; i < arr.length; i++) {
            float v = arr[i];
            if (Float.isNaN(v)) w.value(-1);
            else w.value(Float.valueOf(v));
        }
        w.endArray();
    }

    private static void writeIntArray(JsonWriter w, String name, int[] arr) throws IOException {
        if (arr == null) return;
        w.name(name).beginArray();
        for (int i = 0; i < arr.length; i++) w.value(arr[i]);
        w.endArray();
    }

    private static void writeBooleanArray(JsonWriter w, String name, boolean[] arr) throws IOException {
        if (arr == null) return;
        w.name(name).beginArray();
        for (int i = 0; i < arr.length; i++) w.value(arr[i]);
        w.endArray();
    }

    private static final class LineParser {
        private double[] dBuf = new double[64];
        private float[] fBuf = new float[64];
        private int[] iBuf = new int[64];
        private boolean[] bBuf = new boolean[64];

        boolean parseLine(String line, int headerFirstTick, HashMap<Integer, TurnAttempt> byNumber,
                          List<TurnAttempt> attempts) {
            try {
                JsonReader r = new JsonReader(new StringReader(line));
                r.setLenient(true);
                if (r.peek() != JsonToken.BEGIN_OBJECT) return false;
                r.beginObject();
                String op = null;
                int number = 0;
                int firstTick = 0;
                double[] yaws = null;
                int recorded = 0;
                boolean complete = false;
                boolean landed = false;
                boolean inputFailure = false;
                String verdict = null;
                double margin = Double.NaN;
                int worstTick = 0;
                int failTick = 0;
                String failKeys = null;
                String expectedKeys = null;
                int macro = 0;
                float[] turnStart = null;
                float[] turnEnd = null;
                boolean turnFailure = false;
                double failTurn = Double.NaN;
                boolean favourite = false;
                int tasFirstTick = headerFirstTick;
                double[] solvedOffset = null;
                int[] pressed = null;
                boolean[] keysFailed = null;
                boolean hasForecast = false;
                double[] fcHeld = null;
                double[] fcBest = null;
                double[] fcBestOffset = null;
                int fcFailedTick = -1;
                double[] fcX = null;
                double[] fcZ = null;
                double[] fcVx = null;
                double[] fcVz = null;
                boolean[] fcGround = null;

                while (r.hasNext()) {
                    String key = r.nextName();
                    if (r.peek() == JsonToken.NULL) {
                        r.nextNull();
                        continue;
                    }
                    switch (key) {
                        case "op": op = r.nextString(); break;
                        case "number": number = r.nextInt(); break;
                        case "firstTick": firstTick = r.nextInt(); break;
                        case "yaws": yaws = readDoubleArray(r); break;
                        case "recorded": recorded = r.nextInt(); break;
                        case "complete": complete = r.nextBoolean(); break;
                        case "landed": landed = r.nextBoolean(); break;
                        case "inputFailure": inputFailure = r.nextBoolean(); break;
                        case "verdict": verdict = r.nextString(); break;
                        case "margin": margin = r.nextDouble(); break;
                        case "worstTick": worstTick = r.nextInt(); break;
                        case "failTick": failTick = r.nextInt(); break;
                        case "failKeys": failKeys = r.nextString(); break;
                        case "expectedKeys": expectedKeys = r.nextString(); break;
                        case "macro": macro = r.nextInt(); break;
                        case "turnStart": turnStart = readFloatArray(r); break;
                        case "turnEnd": turnEnd = readFloatArray(r); break;
                        case "turnFailure": turnFailure = r.nextBoolean(); break;
                        case "failTurn": failTurn = r.nextDouble(); break;
                        case "favourite": favourite = r.nextBoolean(); break;
                        case "tasFirstTick": tasFirstTick = r.nextInt(); break;
                        case "solvedOffset": solvedOffset = readDoubleArray(r); break;
                        case "pressed": pressed = readIntArray(r); break;
                        case "keysFailed": keysFailed = readBooleanArray(r); break;
                        case "forecast":
                            hasForecast = true;
                            r.beginObject();
                            while (r.hasNext()) {
                                String fk = r.nextName();
                                if (r.peek() == JsonToken.NULL) {
                                    r.nextNull();
                                    continue;
                                }
                                switch (fk) {
                                    case "held": fcHeld = readDoubleArray(r); break;
                                    case "best": fcBest = readDoubleArray(r); break;
                                    case "bestOffset": fcBestOffset = readDoubleArray(r); break;
                                    case "failedTick":
                                    case "lostTick": fcFailedTick = r.nextInt(); break;
                                    case "x": fcX = readDoubleArray(r); break;
                                    case "z": fcZ = readDoubleArray(r); break;
                                    case "vx": fcVx = readDoubleArray(r); break;
                                    case "vz": fcVz = readDoubleArray(r); break;
                                    case "ground": fcGround = readBooleanArray(r); break;
                                    default: r.skipValue(); break;
                                }
                            }
                            r.endObject();
                            break;
                        default:
                            r.skipValue();
                            break;
                    }
                }
                r.endObject();

                if (op != null) {
                    TurnAttempt target = byNumber.get(number);
                    if (target != null) {
                        if (Delta.OP_FAV.equals(op)) {
                            target.favourite = favourite;
                        } else if (Delta.OP_DEEP.equals(op)) {
                            target.solvedOffset = solvedOffset == null ? null : fitDoubles(solvedOffset, target.yaws.length);
                        }
                    }
                    return true;
                }

                if (yaws == null) return false;
                int n = yaws.length;
                boolean timed = turnStart != null && turnEnd != null;
                TurnAttempt.Forecast fc = hasForecast
                        ? new TurnAttempt.Forecast(fitDoubles(fcHeld, n), fitDoubles(fcBest, n), fitDoubles(fcBestOffset, n),
                                fcFailedTick, fitDoubles(fcX, n), fitDoubles(fcZ, n), fitDoubles(fcVx, n), fitDoubles(fcVz, n),
                                fcGround)
                        : null;
                TurnAttempt a = new TurnAttempt(number, firstTick, yaws, Math.min(recorded, n), complete, landed,
                        inputFailure, verdict == null ? "" : TurnAttempt.internVerdict(verdict), margin, worstTick,
                        failTick, TurnReference.parseKeys(failKeys == null ? "" : failKeys),
                        TurnReference.parseKeys(expectedKeys == null ? "" : expectedKeys), macro,
                        timed ? unpackPhases(turnStart, n) : null,
                        timed ? unpackPhases(turnEnd, n) : null, null, turnFailure, failTurn, fc);
                a.favourite = favourite;
                a.tasFirstTick = tasFirstTick;
                a.solvedOffset = fitDoubles(solvedOffset, n);
                a.pressedKeys = pressed;
                a.keysFailed = keysFailed;
                attempts.add(a);
                byNumber.put(a.number, a);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        private double[] readDoubleArray(JsonReader r) throws IOException {
            r.beginArray();
            int len = 0;
            while (r.hasNext()) {
                if (len == dBuf.length) dBuf = Arrays.copyOf(dBuf, dBuf.length << 1);
                if (r.peek() == JsonToken.NULL) {
                    r.nextNull();
                    dBuf[len++] = Double.NaN;
                } else {
                    dBuf[len++] = r.nextDouble();
                }
            }
            r.endArray();
            return Arrays.copyOf(dBuf, len);
        }

        private float[] readFloatArray(JsonReader r) throws IOException {
            r.beginArray();
            int len = 0;
            while (r.hasNext()) {
                if (len == fBuf.length) fBuf = Arrays.copyOf(fBuf, fBuf.length << 1);
                if (r.peek() == JsonToken.NULL) {
                    r.nextNull();
                    fBuf[len++] = NO_TURN;
                } else {
                    fBuf[len++] = (float) r.nextDouble();
                }
            }
            r.endArray();
            return Arrays.copyOf(fBuf, len);
        }

        private int[] readIntArray(JsonReader r) throws IOException {
            r.beginArray();
            int len = 0;
            while (r.hasNext()) {
                if (len == iBuf.length) iBuf = Arrays.copyOf(iBuf, iBuf.length << 1);
                iBuf[len++] = r.nextInt();
            }
            r.endArray();
            return Arrays.copyOf(iBuf, len);
        }

        private boolean[] readBooleanArray(JsonReader r) throws IOException {
            r.beginArray();
            int len = 0;
            while (r.hasNext()) {
                if (len == bBuf.length) bBuf = Arrays.copyOf(bBuf, bBuf.length << 1);
                bBuf[len++] = r.nextBoolean();
            }
            r.endArray();
            return Arrays.copyOf(bBuf, len);
        }
    }

    private static double[] fitDoubles(double[] v, int n) {
        if (v == null) return null;
        if (v.length == n) return v;
        double[] out = new double[n];
        int copy = Math.min(v.length, n);
        System.arraycopy(v, 0, out, 0, copy);
        for (int i = copy; i < n; i++) out[i] = Double.NaN;
        return out;
    }

    static HeaderData toHeader(TurnReference ref) {
        HeaderData h = new HeaderData();
        h.tasFirstTick = ref.tasFirstTick() < 0 ? null : ref.tasFirstTick();
        for (int i = 0; i < ref.size(); i++) {
            InputRow r = ref.row(i);
            RowData d = new RowData();
            d.keys = TurnReference.keysText(TurnReference.mask(r));
            d.yaw = box(ref.facing(i));
            d.checkKeys = ref.checkKeys(r);
            d.checkYaw = ref.checkYaw(r);
            d.still = ref.still(r);
            int optional = ref.optionalKeys(r);
            d.optional = optional == 0 ? null : TurnReference.keysText(optional);
            h.rows.add(d);
        }
        TurnReference.Landing l = ref.landing();
        if (l != null) {
            h.landing = new LandingData();
            h.landing.tick = l.tick;
            h.landing.xLo = box(l.xLo);
            h.landing.xHi = box(l.xHi);
            h.landing.zLo = box(l.zLo);
            h.landing.zHi = box(l.zHi);
        }
        return h;
    }

    static AttemptData toData(TurnAttempt a) {
        AttemptData d = new AttemptData();
        d.number = a.number;
        d.firstTick = a.firstTick;
        d.yaws = a.yaws;
        d.recorded = a.recorded;
        d.complete = a.complete;
        d.landed = a.landed;
        d.inputFailure = a.inputFailure;
        d.verdict = a.verdict;
        d.margin = a.hasMargin() ? a.margin : null;
        d.worstTick = a.worstTick;
        d.failTick = a.failTick;
        d.failKeys = TurnReference.keysText(a.failKeys);
        d.expectedKeys = TurnReference.keysText(a.expectedKeys);
        d.macro = a.macro;
        d.turnStart = packPhases(a.turnStart);
        d.turnEnd = packPhases(a.turnEnd);
        d.turnFailure = a.turnFailure;
        d.failTurn = Double.isNaN(a.failTurn) ? null : a.failTurn;
        d.favourite = a.favourite;
        d.tasFirstTick = a.tasFirstTick < 0 ? null : a.tasFirstTick;
        d.solvedOffset = boxAll(a.solvedOffset);
        d.pressed = a.pressedKeys;
        d.keysFailed = a.keysFailed;
        if (a.forecast != null) {
            ForecastData f = new ForecastData();
            f.held = boxAll(a.forecast.held);
            f.best = boxAll(a.forecast.best);
            f.bestOffset = boxAll(a.forecast.bestOffset);
            f.failedTick = a.forecast.failedTick;
            f.x = boxAll(a.forecast.x);
            f.z = boxAll(a.forecast.z);
            f.vx = boxAll(a.forecast.vx);
            f.vz = boxAll(a.forecast.vz);
            f.ground = a.forecast.ground;
            d.forecast = f;
        }
        return d;
    }

    private static TurnAttempt.Forecast toForecast(ForecastData f, int n) {
        if (f == null) return null;
        return new TurnAttempt.Forecast(unboxAll(f.held, n), unboxAll(f.best, n), unboxAll(f.bestOffset, n),
                f.failedTick, unboxAll(f.x, n), unboxAll(f.z, n), unboxAll(f.vx, n), unboxAll(f.vz, n), f.ground);
    }

    private static Double[] boxAll(double[] v) {
        if (v == null) return null;
        Double[] out = new Double[v.length];
        for (int i = 0; i < v.length; i++) out[i] = box(v[i]);
        return out;
    }

    private static double[] unboxAll(Double[] v, int n) {
        if (v == null) return null;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = i < v.length ? unbox(v[i]) : Double.NaN;
        return out;
    }

    private static float[] packPhases(float[] phases) {
        if (phases == null) return null;
        float[] out = new float[phases.length];
        for (int i = 0; i < phases.length; i++) out[i] = Float.isNaN(phases[i]) ? NO_TURN : phases[i];
        return out;
    }

    private static float[] unpackPhases(float[] packed, int n) {
        if (packed == null) return null;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = i < packed.length && packed[i] >= 0f ? packed[i] : Float.NaN;
        return out;
    }

    static TurnReference toReference(HeaderData h) {
        TurnReference ref = new TurnReference();
        List<InputRow> rows = new ArrayList<InputRow>();
        List<Double> yaws = new ArrayList<Double>();
        if (h.rows != null) {
            for (RowData d : h.rows) {
                if (d == null) continue;
                InputRow r = new InputRow();
                TurnReference.applyKeys(r, TurnReference.parseKeys(d.keys == null ? "" : d.keys));
                if (d.optional != null) TurnReference.applyOptional(r, TurnReference.parseKeys(d.optional));
                r.setOnejumpKeys(d.checkKeys);
                r.setOnejumpFace(d.still ? InputRow.ONEJUMP_FACE_STILL
                        : d.checkYaw ? InputRow.ONEJUMP_FACE_CHECK : InputRow.ONEJUMP_FACE_OFF);
                rows.add(r);
                yaws.add(d.yaw);
            }
        }
        double[] facings = new double[rows.size()];
        for (int i = 0; i < rows.size(); i++) facings[i] = unbox(yaws.get(i));
        ref.replace(rows, facings);
        ref.setTasFirstTick(h.tasFirstTick == null ? -1 : h.tasFirstTick);
        if (h.landing != null) {
            ref.setLanding(new TurnReference.Landing(h.landing.tick, unbox(h.landing.xLo), unbox(h.landing.xHi),
                    unbox(h.landing.zLo), unbox(h.landing.zHi)));
        }
        return ref;
    }

    static TurnAttempt toAttempt(AttemptData d, int headerFirstTick) {
        if (d == null || d.yaws == null) return null;
        boolean timed = d.turnStart != null && d.turnEnd != null;
        TurnAttempt a = new TurnAttempt(d.number, d.firstTick, d.yaws, Math.min(d.recorded, d.yaws.length), d.complete,
                d.landed, d.inputFailure, d.verdict == null ? "" : d.verdict,
                d.margin == null ? Double.NaN : d.margin, d.worstTick, d.failTick,
                TurnReference.parseKeys(d.failKeys == null ? "" : d.failKeys),
                TurnReference.parseKeys(d.expectedKeys == null ? "" : d.expectedKeys), d.macro,
                timed ? unpackPhases(d.turnStart, d.yaws.length) : null,
                timed ? unpackPhases(d.turnEnd, d.yaws.length) : null, null, d.turnFailure,
                d.failTurn == null ? Double.NaN : d.failTurn, toForecast(d.forecast, d.yaws.length));
        a.favourite = d.favourite;
        a.tasFirstTick = d.tasFirstTick == null ? headerFirstTick : d.tasFirstTick;
        a.solvedOffset = unboxAll(d.solvedOffset, d.yaws.length);
        a.pressedKeys = d.pressed;
        a.keysFailed = d.keysFailed;
        return a;
    }

    private static Double box(double v) {
        return Double.isNaN(v) ? null : v;
    }

    private static double unbox(Double v) {
        return v == null ? Double.NaN : v;
    }
}
