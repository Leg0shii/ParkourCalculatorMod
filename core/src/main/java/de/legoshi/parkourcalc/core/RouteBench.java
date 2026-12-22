package de.legoshi.parkourcalc.core;

import com.google.gson.Gson;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.save.Result;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

public final class RouteBench {

    public static final String PROPERTY = "pkc.routeBench";
    private static final List<String> CONTROLLER_KEYS = Arrays.asList("sliceMs", "fast", "fastBeam", "threads");

    private enum Phase { WAIT_WORLD, LOADED, SEARCHING, IDLE, DONE }

    static final class Spec {
        String world;
        String worldSource;
        String tasFile;
        int startTick;
        double[] x;
        double[] z;
        Double y;
        int referenceTicks;
        double timeoutSec = 120.0;
        int settleFrames = 60;
        String output;
        String label;
        List<Map<String, Object>> variants;
        int[] dumpBlocks;
        boolean watch;
        boolean quit;
        double stallSec;
        double sliceMs;
        String exportWorld;
        int traceDepth;
        int[] exportBox;
        int[] shorten;
        String dumpRows;
        double warmupSec;
        double aheadSec;
    }

    private Spec spec;
    private long warmupAt;
    private long aheadAt;
    private long lastFrame;
    private long secondEnds;
    private final List<Double> frameMillis = new ArrayList<Double>();
    private final Path specPath;
    private long specModified;
    private double bestEver;
    private long lastImprove;
    private int tracedDepth = -1;
    private final SaveController saves;
    private final InputData inputData;
    private final AngleSolverState solverState;
    private final RouteSearchController routes;
    private final IntConsumer onUserChange;
    private final MinecraftAccess mc;
    private Phase phase = Phase.WAIT_WORLD;
    private int frames;
    private long searchStart;
    private long lastLog;
    private int variant;

    private RouteBench(Spec spec, Path specPath, SaveController saves, InputData inputData,
                       AngleSolverState solverState, RouteSearchController routes, IntConsumer onUserChange,
                       MinecraftAccess mc) {
        this.specPath = specPath;
        this.specModified = modified(specPath);
        this.mc = mc;
        this.spec = spec;
        this.saves = saves;
        this.inputData = inputData;
        this.solverState = solverState;
        this.routes = routes;
        routes.keepSearch();
        this.onUserChange = onUserChange;
    }

    static RouteBench fromSystemProperty(SaveController saves, InputData inputData, AngleSolverState solverState,
                                         RouteSearchController routes, IntConsumer onUserChange,
                                         MinecraftAccess mc) {
        String path = System.getProperty(PROPERTY);
        if (path == null || path.isEmpty()) return null;
        Path specPath = Paths.get(path);
        Spec spec = readSpec(specPath);
        if (spec == null || spec.world == null || spec.tasFile == null) return null;
        return new RouteBench(spec, specPath, saves, inputData, solverState, routes, onUserChange, mc);
    }

    private static Spec readSpec(Path path) {
        try {
            String json = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            return new Gson().fromJson(json, Spec.class);
        } catch (IOException | RuntimeException e) {
            System.out.println("[ROUTE-BENCH] cannot read spec " + path + ": " + e.getMessage());
            return null;
        }
    }

    private static long modified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    public String worldName() {
        return spec.world;
    }

    public String worldSource() {
        return spec.worldSource;
    }

    public String exportWorld() {
        return spec.exportWorld;
    }

    public int[] exportBox() {
        return spec.exportBox;
    }

    public boolean isFinished() {
        return phase == Phase.DONE;
    }

    private int variantCount() {
        return spec.variants == null || spec.variants.isEmpty() ? 1 : spec.variants.size();
    }

    private Map<String, Object> currentVariant() {
        return spec.variants == null || spec.variants.isEmpty() ? Collections.<String, Object>emptyMap()
                : spec.variants.get(variant);
    }

    private void applyVariant(RouteSearchConfig config) {
        for (Map.Entry<String, Object> e : currentVariant().entrySet()) {
            try {
                Field f = RouteSearchConfig.class.getField(e.getKey());
                Object v = e.getValue();
                Class<?> t = f.getType();
                if (t == int.class) {
                    f.setInt(config, ((Number) v).intValue());
                } else if (t == double.class) {
                    f.setDouble(config, ((Number) v).doubleValue());
                } else if (t == boolean.class) {
                    f.setBoolean(config, (Boolean) v);
                } else if (t == int[].class) {
                    List<?> list = (List<?>) v;
                    int[] arr = new int[list.size()];
                    for (int i = 0; i < arr.length; i++) arr[i] = ((Number) list.get(i)).intValue();
                    f.set(config, arr);
                } else if (t == double[].class) {
                    List<?> list = (List<?>) v;
                    double[] arr = new double[list.size()];
                    for (int i = 0; i < arr.length; i++) arr[i] = ((Number) list.get(i)).doubleValue();
                    f.set(config, arr);
                } else if (t == float[].class) {
                    List<?> list = (List<?>) v;
                    float[] arr = new float[list.size()];
                    for (int i = 0; i < arr.length; i++) {
                        Object item = list.get(i);
                        arr[i] = item instanceof Number ? ((Number) item).floatValue() : Float.parseFloat(item.toString());
                    }
                    f.set(config, arr);
                }
            } catch (NoSuchFieldException ex) {
                if (!CONTROLLER_KEYS.contains(e.getKey())) log("unknown variant field " + e.getKey());
            } catch (ReflectiveOperationException | ClassCastException ex) {
                log("bad variant field " + e.getKey() + ": " + ex);
            }
        }
    }

    void tick() {
        switch (phase) {
            case WAIT_WORLD:
                if (++frames >= (variant == 0 && specPathFresh() ? spec.settleFrames : 20)) load();
                return;
            case LOADED:
                if (spec.warmupSec > 0 && variant == 0) {
                    if (warmupAt == 0L) {
                        warmupAt = System.nanoTime();
                        routes.windowShown(false);
                        log("warm-up started, waiting " + spec.warmupSec + " s");
                        return;
                    }
                    if (System.nanoTime() - warmupAt < (long) (spec.warmupSec * 1e9)) return;
                }
                if (waitsAhead()) return;
                startSearch();
                return;
            case SEARCHING:
                watch();
                return;
            case IDLE:
                pollSpec();
                return;
            default:
        }
    }

    private boolean waitsAhead() {
        long now = System.nanoTime();
        if (spec.aheadSec <= 0) return false;
        if (aheadAt == 0L) {
            aheadAt = now;
            secondEnds = now + 1_000_000_000L;
            frameMillis.clear();
        } else {
            frameMillis.add((now - lastFrame) / 1.0e6);
        }
        lastFrame = now;
        if (now >= secondEnds && !frameMillis.isEmpty()) {
            Collections.sort(frameMillis);
            int n = frameMillis.size();
            log(String.format(Locale.ROOT, "ahead second %d (%d threads at work, heap %d MB): %d frames, median %.1f ms, slowest hundredth %.1f ms, longest %.1f ms",
                    (secondEnds - aheadAt) / 1_000_000_000L, aheadThreads(),
                    (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20, n, frameMillis.get(n / 2), frameMillis.get(n - 1 - n / 100), frameMillis.get(n - 1)));
            frameMillis.clear();
            secondEnds += 1_000_000_000L;
        }
        if (now - aheadAt < (long) (spec.aheadSec * 1.0e9)) return true;
        aheadAt = 0L;
        return false;
    }

    private static int aheadThreads() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();
        while (group.getParent() != null) group = group.getParent();
        Thread[] threads = new Thread[2 * group.activeCount() + 16];
        int working = 0;
        for (int i = group.enumerate(threads, true) - 1; i >= 0; i--) {
            String name = threads[i].getName();
            if (name.startsWith("pkc-route-ahead") || name.startsWith("pkc-route-plan")) working++;
        }
        return working;
    }

    private void pollSpec() {
        if (++frames % 20 != 0) return;
        long m = modified(specPath);
        if (m == specModified) return;
        Spec next = readSpec(specPath);
        if (next == null) return;
        specModified = m;
        if (next.quit) {
            phase = Phase.DONE;
            return;
        }
        spec = next;
        variant = 0;
        frames = 0;
        phase = Phase.WAIT_WORLD;
    }

    private void dumpBlocks() {
        int[] b = spec.dumpBlocks;
        if (b == null || b.length < 6 || variant > 0) return;
        for (int x = b[0]; x <= b[3]; x++) {
            for (int y = b[1]; y <= b[4]; y++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    String state = mc.describeBlockState(x, y, z);
                    if (state == null || state.equals("minecraft:air")) continue;
                    StringBuilder sb = new StringBuilder();
                    for (AABB box : mc.getCollisionBoxes(x, y, z, x, y, z)) {
                        sb.append(String.format(Locale.ROOT, " [%.4f %.4f %.4f .. %.4f %.4f %.4f]", box.min.x, box.min.y,
                                box.min.z, box.max.x, box.max.y, box.max.z));
                    }
                    log(String.format(Locale.ROOT, "block %d %d %d %s%s%s", x, y, z, state,
                            mc.isClimbable(x, y, z) ? " climbable" : "", sb));
                }
            }
        }
    }

    private boolean firstLoadDone;

    private boolean specPathFresh() {
        return !firstLoadDone;
    }

    private void load() {
        firstLoadDone = true;
        dumpBlocks();
        Result<String> imported = saves.importFromPath(Paths.get(spec.tasFile));
        if (!imported.ok) {
            finish("FAIL load " + imported.error);
            return;
        }
        List<InputRow> rows = inputData.getRows();
        if (spec.shorten != null && spec.shorten.length == 2) {
            log(String.format(Locale.ROOT, "loaded %s rows=%d shorten=%d..%d", imported.value, inputData.size(),
                    spec.shorten[0], spec.shorten[1]));
            phase = Phase.LOADED;
            return;
        }
        int keep = Math.min(spec.startTick, rows.size());
        List<InputRow> reference = new ArrayList<InputRow>();
        for (int i = keep; i < Math.min(rows.size(), keep + spec.referenceTicks); i++) {
            reference.add(rows.get(i).copy());
        }
        List<Integer> drop = new ArrayList<Integer>();
        for (int i = rows.size() - 1; i >= keep; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
        onUserChange.accept(keep);
        int end = routes.addEnd();
        if (end < 0) {
            finish("FAIL addEnd");
            return;
        }
        solverState.setFootprint(end, spec.x[0], spec.x[1], spec.z[0], spec.z[1],
                spec.y == null ? Double.NaN : spec.y);
        onUserChange.accept(end);
        routes.setReference(reference);
        routes.setTuning(this::applyVariant);
        Object slice = currentVariant().get("sliceMs");
        double ms = slice instanceof Number ? ((Number) slice).doubleValue() : spec.sliceMs;
        if (ms > 0) routes.setSliceNanos((long) (ms * 1.0e6));
        Object fast = currentVariant().get("fast");
        routes.setFastModel(!(fast instanceof Boolean) || (Boolean) fast);
        Object fastBeam = currentVariant().get("fastBeam");
        routes.setFastBeam(fastBeam instanceof Number ? ((Number) fastBeam).intValue() : 0);
        Object threads = currentVariant().get("threads");
        routes.setFastThreads(threads instanceof Number ? ((Number) threads).intValue() : 0);
        Object shorten = currentVariant().get("shortenSec");
        routes.setShortenNanos(shorten instanceof Number ? (long) (((Number) shorten).doubleValue() * 1.0e9) : 30_000_000_000L);
        log("variant " + variant + " " + currentVariant());
        log(String.format(Locale.ROOT, "loaded %s rows=%d end=%d reference=%d", imported.value, inputData.size(),
                end, reference.size()));
        phase = Phase.LOADED;
    }

    private void startSearch() {
        searchStart = System.nanoTime();
        lastLog = searchStart;
        lastImprove = searchStart;
        bestEver = Double.POSITIVE_INFINITY;
        earlyTicks = 0;
        timedOut = false;
        tracedDepth = -1;
        if (spec.shorten != null && spec.shorten.length == 2) {
            routes.shorten(spec.shorten[0], spec.shorten[1]);
            phase = Phase.SEARCHING;
            watch();
            return;
        }
        routes.search();
        phase = Phase.SEARCHING;
        RouteSearch s = routes.lastSearch();
        if (s != null) {
            log("reference reaches goal at tick " + s.referenceGoalTick() + " of " + s.referenceProbes().size()
                    + String.format(Locale.ROOT, ", field built in %.0f ms", routes.fieldNanos() / 1.0e6)
                    + (routes.usesFastModel() ? String.format(Locale.ROOT, ", fast model, snapshot in %.0f ms",
                    routes.fastSnapshotNanos() / 1.0e6) : ", game simulator"));
        }
        watch();
    }

    private static List<RouteProbe> probes(RouteSearch s) {
        try {
            return s.layerProbes();
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    private static double[] candidateStats(RouteSearch s) {
        try {
            return s.candidateStats(Medium.LADDER);
        } catch (RuntimeException e) {
            return new double[] {Double.NaN, Double.NaN, Double.NaN};
        }
    }

    private void watch() {
        long now = System.nanoTime();
        double elapsed = (now - searchStart) / 1.0e9;
        if (routes.isRunning()) {
            int early = routes.improvingTicks();
            if (early > 0 && early != earlyTicks) {
                earlyTicks = early;
                int at = routes.insertedAt();
                double largest = 0.0;
                double sum = 0.0;
                for (int i = at; at >= 0 && i < Math.min(inputData.size(), at + early); i++) {
                    Float y = inputData.get(i).getYaw();
                    double yaw = y == null ? 0.0 : y;
                    largest = Math.max(largest, Math.abs(yaw));
                    sum += Math.abs(yaw);
                }
                log(String.format(Locale.ROOT, "EARLY t=%.1fs firstInsert=%.1fs ticks=%d largestTurn=%.2f summedTurn=%.2f", elapsed,
                        routes.firstInsertSeconds(), early, largest, sum));
            }
            if (elapsed > spec.timeoutSec && !timedOut) {
                timedOut = true;
                routes.cancel();
            }
            RouteSearch live = routes.lastSearch();
            double score = live == null ? Double.NaN : live.layerBestScore();
            if (!Double.isNaN(score) && score < bestEver - 0.01) {
                bestEver = score;
                lastImprove = now;
            }
            if (spec.stallSec > 0 && (now - lastImprove) / 1.0e9 > spec.stallSec) {
                log(String.format(Locale.ROOT, "stalled at best %.3f for %.0f s", bestEver, spec.stallSec));
                routes.cancel();
            }
            if (spec.traceDepth > 0 && live != null && live.depth() != tracedDepth && live.depth() <= spec.traceDepth) {
                tracedDepth = live.depth();
                int ladder = 0;
                int sneak = 0;
                int air = 0;
                for (RouteProbe p : probes(live)) {
                    if (p.medium == Medium.LADDER) {
                        ladder++;
                        if (p.sneaking) sneak++;
                    }
                    if (!p.onGround && p.medium == Medium.NONE) air++;
                }
                double[] cs = candidateStats(live);
                log(String.format(Locale.ROOT, "  depth %d layer=%d ladder=%d sneakLadder=%d air=%d best=%s score=%.3f cand=%.0f candLadder=%.0f candLadderBest=%.3f",
                        tracedDepth, live.layerSize(), ladder, sneak, air, describe(live.layerBest()), live.layerBestScore(),
                        cs[0], cs[1], cs[2]));
            }
            if (now - lastLog >= 1_000_000_000L) {
                lastLog = now;
                RouteSearch s = routes.lastSearch();
                RouteProbe best = s == null ? null : s.layerBest();
                log(String.format(Locale.ROOT, "t=%.1fs beam=%d depth=%d layer=%d expanded=%d best=%s score=%.3f",
                        elapsed, routes.beamWidth(), routes.depth(), s == null ? 0 : s.layerSize(),
                        routes.expanded(), describe(best), s == null ? Double.NaN : s.layerBestScore()));
                RouteSearch rs = routes.lastSearch();
                if (rs != null && rs.elapsedNanos() > 0) {
                    log(String.format(Locale.ROOT, "  steps/s=%.0f duty=%.2f us/step=%.1f",
                            rs.simTicks() / elapsed, rs.elapsedNanos() / 1.0e9 / elapsed,
                            rs.elapsedNanos() / 1.0e3 / Math.max(1, rs.simTicks())));
                }
                if (rs != null) {
                    int ladder = 0;
                    RouteProbe top = null;
                    for (RouteProbe p : probes(rs)) {
                        if (p.medium != Medium.LADDER) continue;
                        ladder++;
                        if (top == null || p.position.y > top.position.y) top = p;
                    }
                    if (ladder > 0) log("  ladder states=" + ladder + " highest=" + describe(top));
                }
            }
            return;
        }
        RouteSearch s = routes.lastSearch();
        if (s != null) {
            for (RouteSearch.ReferenceSample r : s.referenceSamples()) {
                log(String.format(Locale.ROOT,
                        "ref depth=%d pos=%s score=%.3f rank=%d/%d kept=%d cutoff=%.3f nearest=%.3f",
                        r.depth, describe(r.reference), r.score, r.rank, r.candidates, r.kept, r.greedyCutoff,
                        r.nearestKept));
            }
        }
        double first = routes.firstFoundSeconds();
        log(String.format(Locale.ROOT, "TIMING first=%.1fs inserted=%.1fs total=%.1fs states=%d states/s=%.0f", first,
                routes.firstInsertSeconds(), elapsed, routes.expanded(), routes.expanded() / Math.max(1e-9, elapsed)));
        if (routes.phase() == RouteSearchController.Phase.FOUND) insertedStats();
        if (routes.mode() == RouteSearchController.Mode.SHORTEN) {
            finish(routes.phase() == RouteSearchController.Phase.FOUND
                    ? String.format(Locale.ROOT, "RESULT %s shorten %d -> %d time=%.1fs", label(), routes.trimFrom(),
                    routes.foundTicks(), elapsed)
                    : String.format(Locale.ROOT, "RESULT %s shorten failed (%s) from=%d time=%.1fs", label(),
                    routes.failure(), routes.trimFrom(), elapsed));
            return;
        }
        if (routes.phase() == RouteSearchController.Phase.FOUND) {
            StringBuilder sb = new StringBuilder();
            if (s != null) {
                for (InputRow r : s.rows()) {
                    for (InputRow.Key k : InputRow.Key.ALL) {
                        if (r.isKeyActive(k)) sb.append(k.name().charAt(0));
                    }
                    sb.append(r.getYaw() == null ? "" : String.format(Locale.ROOT, "%+.0f", r.getYaw())).append(' ');
                }
            }
            finish(String.format(Locale.ROOT, "RESULT %s v%d found ticks=%d from=%d time=%.1fs expanded=%d rows=%s",
                    label(), variant, routes.foundTicks(), routes.shortenedFrom(), elapsed, routes.expanded(), sb.toString().trim()));
        } else {
            finish(String.format(Locale.ROOT, "RESULT %s v%d failed (%s) time=%.1fs depth=%d expanded=%d",
                    label(), variant, routes.failure(), elapsed, routes.depth(), routes.expanded()));
        }
    }

    private int earlyTicks;
    private boolean timedOut;

    private Double facingBefore(int at) {
        Double facing = null;
        for (int i = 0; i < Math.min(at, inputData.size()); i++) {
            InputRow r = inputData.get(i);
            double yaw = r.getYaw() == null ? 0.0 : r.getYaw();
            if (r.isYawLocked()) {
                facing = yaw;
            } else if (facing != null) {
                facing += yaw;
            }
        }
        return facing;
    }

    private void insertedStats() {
        int at = routes.insertedAt();
        int n = routes.foundTicks();
        if (at < 0) return;
        double largest = 0.0;
        double sum = 0.0;
        int space = 0;
        Double facing = facingBefore(at);
        StringBuilder sb = new StringBuilder();
        for (int i = at; i < Math.min(inputData.size(), at + n); i++) {
            InputRow r = inputData.get(i);
            double yaw = r.getYaw() == null ? 0.0 : r.getYaw();
            if (r.isYawLocked()) {
                double turn = facing == null ? 0.0 : Math.IEEEremainder(yaw - facing, 360.0);
                facing = yaw;
                yaw = turn;
            } else if (facing != null) {
                facing += yaw;
            }
            largest = Math.max(largest, Math.abs(yaw));
            sum += Math.abs(yaw);
            if (r.isKeyActive(InputRow.Key.JUMP)) space++;
            for (InputRow.Key k : InputRow.Key.ALL) {
                if (r.isKeyActive(k)) sb.append(k.name().charAt(0));
            }
            sb.append(yaw == 0.0 ? "" : String.format(Locale.ROOT, "%+.1f", yaw)).append(' ');
        }
        log("CALM " + routes.calmNote());
        log("STAGES " + routes.stageTimeline());
        log("START " + routes.fastStart());
        if (spec.dumpRows != null) {
            de.legoshi.parkourcalc.core.fastsim.FastWorld[] tl = routes.calmTimeline();
            if (tl != null) {
                for (int i : new int[] {0, 30}) {
                    try {
                        Files.write(Paths.get(spec.dumpRows + ".world" + i), tl[Math.min(i, tl.length - 1)].dump(4785, 65, 8440, 4815, 90, 8470), StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        log("world dump failed " + e.getMessage());
                    }
                }
            }
        }
        if (spec.dumpRows != null) {
            StringBuilder js = new StringBuilder("{\"label\":\"").append(label()).append("\",\"at\":").append(at).append(",\"rows\":[");
            for (int i = at; i < Math.min(inputData.size(), at + n); i++) {
                InputRow r = inputData.get(i);
                if (i > at) js.append(',');
                js.append("{\"keys\":[");
                boolean firstKey = true;
                for (InputRow.Key k : InputRow.Key.ALL) {
                    if (!r.isKeyActive(k)) continue;
                    if (!firstKey) js.append(',');
                    firstKey = false;
                    js.append('"').append(k.name()).append('"');
                }
                js.append("],\"yaw\":").append(r.getYaw() == null ? "0" : Double.toString(r.getYaw()))
                        .append(",\"pitch\":").append(r.getPitch() == null ? "0" : Double.toString(r.getPitch()))
                        .append(r.isYawLocked() ? ",\"locked\":true}" : "}");
            }
            js.append("]}");
            try {
                Files.write(Paths.get(spec.dumpRows), Collections.singletonList(js.toString()), StandardCharsets.UTF_8);
            } catch (IOException e) {
                log("dump failed " + e.getMessage());
            }
        }
        log(String.format(Locale.ROOT, "INSERTED at=%d ticks=%d largestTurn=%.2f summedTurn=%.2f space=%d verified=true rows=%s",
                at, n, largest, sum, space, sb.toString().trim()));
    }

    private String label() {
        return spec.label == null ? "route" : spec.label;
    }

    private void finish(String line) {
        log(line);
        if (line.startsWith("RESULT") && variant + 1 < variantCount()) {
            variant++;
            frames = 0;
            phase = Phase.WAIT_WORLD;
            return;
        }
        log("DONE");
        phase = spec.watch ? Phase.IDLE : Phase.DONE;
        frames = 0;
    }

    private static String describe(RouteProbe p) {
        if (p == null) return "-";
        return String.format(Locale.ROOT, "(%.3f %.3f %.3f %s%s%s)", p.position.x, p.position.y, p.position.z,
                p.onGround ? "G" : "", p.wallCollision ? "W" : "", p.medium.name().charAt(0));
    }

    private void log(String line) {
        System.out.println("[ROUTE-BENCH] " + line);
        if (spec.output == null) return;
        try {
            Path out = Paths.get(spec.output);
            Files.write(out, Collections.singletonList(line), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
