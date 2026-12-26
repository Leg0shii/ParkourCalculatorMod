package de.legoshi.parkourcalc.core.save;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.BlockSelection;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.FlowDirection;
import de.legoshi.parkourcalc.core.anglesolver.FlowVector;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.Potion;
import de.legoshi.parkourcalc.core.anglesolver.PotionDose;
import de.legoshi.parkourcalc.core.anglesolver.Slipperiness;
import de.legoshi.parkourcalc.core.anglesolver.SolveResult;
import de.legoshi.parkourcalc.core.anglesolver.StateOverride;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.anglesolver.runticks.RunTicksSettings;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;

/** Pure save/load logic; Gson stays within the 2.2.4 subset (MC 1.8.9 ships it). */
public final class SaveIO {

    public static Result<String> save(FileSystemSaveStore store, String rawName, InputData inputData, Vec3dCore startPos, Vec3dCore startVel, float startYaw, float startPitch, AngleSolverState angleSolver, List<TickState> states, boolean fullDebug) {
        return save(store, rawName, inputData, startPos, startVel, startYaw, startPitch, null, angleSolver, states, fullDebug);
    }

    public static Result<String> save(FileSystemSaveStore store, String rawName, InputData inputData, Vec3dCore startPos, Vec3dCore startVel, float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver, List<TickState> states, boolean fullDebug) {
        String name = sanitizeRelative(rawName);
        if (name == null) {
            return Result.failure("Invalid save name. Use letters, numbers, dashes, or underscores.");
        }

        SaveFile file = buildFile(store, inputData, startPos, startVel, startYaw, startPitch, resume, angleSolver, states, fullDebug);

        try {
            writeSaveFile(store, name, file);
        } catch (IOException e) {
            return Result.failure("Failed to write save: " + e.getMessage());
        }
        return Result.success(name);
    }

    public static void writeSaveFile(FileSystemSaveStore store, String name, SaveFile file) throws IOException {
        store.writeStream(name, w -> PRETTY_GSON.toJson(file, w));
    }

    public static SaveFile buildSaveFile(FileSystemSaveStore store, InputData inputData, Vec3dCore startPos, Vec3dCore startVel, float startYaw, float startPitch, AngleSolverState angleSolver, List<TickState> states, boolean fullDebug) {
        return buildFile(store, inputData, startPos, startVel, startYaw, startPitch, null, angleSolver, states, fullDebug);
    }

    public static SaveFile buildSaveFile(FileSystemSaveStore store, InputData inputData, Vec3dCore startPos, Vec3dCore startVel, float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver, List<TickState> states, boolean fullDebug) {
        return buildFile(store, inputData, startPos, startVel, startYaw, startPitch, resume, angleSolver, states, fullDebug);
    }

    public static String saveJson(SaveFile file) {
        return PRETTY_GSON.toJson(file);
    }

    public static String snapshotJson(FileSystemSaveStore store, InputData inputData, Vec3dCore startPos,
                                      Vec3dCore startVel, float startYaw, float startPitch,
                                      AngleSolverState angleSolver, List<TickState> states) {
        return snapshotJson(store, inputData, startPos, startVel, startYaw, startPitch, null, angleSolver, states);
    }

    public static String snapshotJson(FileSystemSaveStore store, InputData inputData, Vec3dCore startPos,
                                      Vec3dCore startVel, float startYaw, float startPitch,
                                      StartResumeState resume, AngleSolverState angleSolver, List<TickState> states) {
        SaveFile file = buildFile(store, inputData, startPos, startVel, startYaw, startPitch, resume, angleSolver, states, false);
        return PRETTY_GSON.toJson(file);
    }

    public static String undoSnapshotJson(InputData inputData, Vec3dCore startPos, Vec3dCore startVel,
                                          float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver) {
        return undoJson(buildUndoSnapshot(inputData, startPos, startVel, startYaw, startPitch, resume, angleSolver));
    }

    public static SaveFile buildUndoSnapshot(InputData inputData, Vec3dCore startPos, Vec3dCore startVel,
                                             float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver) {
        SaveFile file = new SaveFile();
        file.version = SaveFile.FORMAT_VERSION;
        SaveFile.Start start = new SaveFile.Start();
        start.pos = new double[] { startPos.x, startPos.y, startPos.z };
        start.vel = new double[] { startVel.x, startVel.y, startVel.z };
        start.yaw = startYaw;
        start.pitch = startPitch;
        start.resume = toSaveResume(resume);
        file.start = start;
        List<SaveFile.Row> rows = new ArrayList<>(inputData.size());
        for (InputRow row : inputData.getRows()) {
            rows.add(toSaveRow(row));
        }
        file.rows = rows;
        file.blockOverrides = toSaveBlockOverrides(inputData.getBlockOverrides());
        file.angleSolver = toSaveAngleSolver(angleSolver);
        return file;
    }

    public static String undoJson(SaveFile file) {
        return COMPACT_GSON.toJson(file);
    }

    public static String undoSignature(InputData inputData, Vec3dCore startPos, Vec3dCore startVel,
                                       float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver) {
        long h = inputData.rowSignatureHash();
        StringBuilder sb = new StringBuilder(160);
        sb.append(inputData.size()).append('#').append(h)
                .append('#').append(startPos.x).append(',').append(startPos.y).append(',').append(startPos.z)
                .append('#').append(startVel.x).append(',').append(startVel.y).append(',').append(startVel.z)
                .append('#').append(startYaw).append('#').append(startPitch)
                .append('#').append(Long.toHexString(StructuralHash.of(toSaveResume(resume))))
                .append('#').append(Long.toHexString(StructuralHash.of(toSaveBlockOverrides(inputData.getBlockOverrides()))))
                .append('#').append(Long.toHexString(StructuralHash.of(toSaveAngleSolver(angleSolver))));
        return sb.toString();
    }

    private static final Gson COMPACT_GSON = new Gson();
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Result<SaveFile> load(FileSystemSaveStore store, String rawName) {
        String name = sanitizeRelative(rawName);
        if (name == null) {
            return Result.failure("Invalid save name.");
        }

        SaveFile file;
        try (java.io.BufferedReader reader = store.openReader(name)) {
            file = COMPACT_GSON.fromJson(reader, SaveFile.class);
        } catch (IOException e) {
            return Result.failure("Failed to read save: " + e.getMessage());
        } catch (JsonSyntaxException e) {
            return Result.failure("Save file is not valid JSON.");
        }

        if (file == null || file.start == null || file.start.pos == null || file.start.pos.length < 3) {
            return Result.failure("Save file is missing required fields.");
        }
        if (file.version != SaveFile.FORMAT_VERSION) {
            return Result.failure("Unsupported save format version: " + file.version);
        }

        return Result.success(file);
    }

    public static void applyRowsTo(SaveFile file, InputData inputData) {
        List<InputRow> rows = inputData.getRows();
        rows.clear();
        if (file.rows != null) {
            for (SaveFile.Row r : file.rows) {
                rows.add(toInputRow(r));
            }
        }
    }

    public static void applyBlockOverridesTo(SaveFile file, InputData inputData) {
        inputData.getBlockOverrides().replaceAll(blockOverridesOf(file));
    }

    public static boolean blockOverridesMatch(SaveFile file, InputData inputData) {
        return blockOverridesOf(file).equals(inputData.getBlockOverrides().all());
    }

    public static List<BlockOverride> blockOverridesOf(SaveFile file) {
        List<BlockOverride> out = new ArrayList<>();
        if (file == null || file.blockOverrides == null) return out;
        for (SaveFile.BlockOverride g : file.blockOverrides) {
            if (g == null) continue;
            BlockOverride row = new BlockOverride(g.startTick, g.endTick, g.x, g.y, g.z, g.block, g.before,
                    BlockOverride.PLAYER.equals(g.placedBy));
            boolean button = BlockOverride.BUTTON.equals(g.placedBy) && g.button != null && g.button.length == 3;
            out.add(button ? row.withButton(g.button) : row);
        }
        return BlockOverrides.sorted(out);
    }

    private static List<SaveFile.BlockOverride> toSaveBlockOverrides(BlockOverrides blocks) {
        if (blocks == null || blocks.isEmpty()) return null;
        List<SaveFile.BlockOverride> out = new ArrayList<>(blocks.size());
        for (BlockOverride b : blocks.all()) {
            SaveFile.BlockOverride g = new SaveFile.BlockOverride();
            g.startTick = b.startTick;
            g.endTick = b.endTick;
            g.x = b.x;
            g.y = b.y;
            g.z = b.z;
            g.block = b.block;
            g.before = b.before.isEmpty() ? null : b.before;
            g.button = b.button();
            g.placedBy = b.player ? BlockOverride.PLAYER : g.button != null ? BlockOverride.BUTTON : null;
            out.add(g);
        }
        return out;
    }

    /** Rebuilds the Angle Solver problem from the save. Always resets first, so a pre-feature save yields an empty solver. */
    public static void applyAngleSolverTo(SaveFile file, AngleSolverState state) {
        applyAngleSolverTo(file, state, 0);
    }

    public static void applyAngleSolverTo(SaveFile file, AngleSolverState state, int rowCount) {
        if (state == null) return;
        state.reset();
        SaveFile.AngleSolver a = file.angleSolver;
        if (a == null) return;

        state.setStartTick(a.startTick);
        state.setLandingTick(a.landingTick);
        if (a.objectiveTick != null) state.setObjectiveTick(a.objectiveTick);
        if (a.routeStart != null) state.setRouteStartTick(a.routeStart);
        if (a.routeEnd != null) state.setRouteEndTick(a.routeEnd);
        state.setRouteSeams(a.routeSeams);
        state.setAxis(parseEnum(AngleSolverState.Axis.class, a.axis, AngleSolverState.Axis.X));
        state.setGoal(parseEnum(AngleSolverState.Goal.class, a.goal, AngleSolverState.Goal.MAX));
        state.setCustomAngle(a.customAngle != null && a.customAngle);
        if (a.customAngleDeg != null) state.setCustomAngleDeg(a.customAngleDeg);
        state.setCustomAngleType(parseEnum(AngleSolverState.CustomAngleType.class, a.customAngleType, AngleSolverState.CustomAngleType.POSITION));
        AngleSolverState.Effort effort = parseEnum(AngleSolverState.Effort.class, a.effort, AngleSolverState.Effort.FAST);
        state.setEffort(effort);
        state.setStopOnFeasible(a.stopOnFeasible != null && a.stopOnFeasible);
        state.setLegalMode(a.legalMode != null && a.legalMode);
        state.setFullTurnStart(a.fullTurnStart != null && a.fullTurnStart);
        if (a.budgetMs != null) state.setBudgetMs(a.budgetMs);
        else if (a.optimizeSeconds != null && effort != AngleSolverState.Effort.FAST) state.setOptimizeSeconds(a.optimizeSeconds);
        state.setSmoothGiveBack(a.smoothGiveBack != null ? a.smoothGiveBack : 1.0);
        state.setRepeatable(a.repeatable != null && a.repeatable);
        state.setSeed(a.solveSeed != null ? a.solveSeed : 0L);
        applyCustomBudget(a.customBudget, state.getSolveBudget());
        state.setGraphPresetName(a.graphPreset);
        state.setDefaultInputs(parseEnum(AngleSolverState.InputMode.class, a.defaultInputs, AngleSolverState.InputMode.FORCE_45));
        state.setStrafeSide(parseEnum(AngleSolverState.StrafeSide.class, a.strafeSide, AngleSolverState.StrafeSide.A));
        state.setSmoothMode(parseEnum(AngleSolverState.SmoothMode.class, a.smoothMode, AngleSolverState.SmoothMode.TURN));
        state.setSmoothKeepSprint(a.smoothKeepSprint != null && a.smoothKeepSprint);
        state.setDefaultSprint(parseEnum(AngleSolverState.SprintMode.class, a.defaultSprint, AngleSolverState.SprintMode.ALWAYS));
        state.setDefaultSlipperiness(parseEnum(Slipperiness.class, a.defaultSlipperiness, Slipperiness.AIR));

        if (rowCount > 0) state.clampTicks(rowCount);

        if (a.ticks != null) {
            for (SaveFile.Tick t : a.ticks) {
                if (t == null) continue;
                int tick = rowCount > 0 ? Math.min(Math.max(t.tick, 0), rowCount - 1) : t.tick;
                TickConstraints tc = state.tickConstraints(tick);
                if (t.constraints != null) {
                    for (SaveFile.Constraint c : t.constraints) {
                        Constraint constraint = toConstraint(c);
                        if (constraint != null) tc.getConstraints().add(constraint);
                    }
                }
                applyOverride(t.override, tc.getOverride());
            }
        }

        if (a.selectedBlocks != null) {
            for (SaveFile.BlockSel b : a.selectedBlocks) {
                state.addBlock(toBlockSelection(b));
            }
        }

        state.setResult(toResult(a.result));
        state.setApplyDeviation(a.deviation,
                parseEnum(AngleSolverState.DeviationKind.class, a.deviationKind, AngleSolverState.DeviationKind.OTHER));

        RunTicksSettings runTicks = state.getRunTicks();
        if (a.runTicksEnabled != null) runTicks.setEnabled(a.runTicksEnabled);
        if (a.runTicksMax != null) runTicks.setMaxTicks(a.runTicksMax);
        if (a.runTicksTimeoutMs != null) runTicks.setTimeoutMs(a.runTicksTimeoutMs);
        if (a.runTicksAdaptiveTimeout != null) runTicks.setAdaptiveTimeout(a.runTicksAdaptiveTimeout);
        if (a.runTicksAddPerJumpMs != null) runTicks.setAddPerJumpMs(a.runTicksAddPerJumpMs);
        if (a.runTicksSafetyMult != null) runTicks.setSafetyMult(a.runTicksSafetyMult);
        if (a.runTicksSafetyMarginMs != null) runTicks.setSafetyMarginMs(a.runTicksSafetyMarginMs);
        if (a.runTicksMinimize != null) runTicks.setMinimize(a.runTicksMinimize);
    }

    public static AngleSolverState sliceAngleSolverState(AngleSolverState source, List<Integer> sourceRows) {
        if (source == null || sourceRows == null || sourceRows.isEmpty()) return null;
        SaveFile.AngleSolver a = toSaveAngleSolver(source);
        if (a == null) return null;

        Map<Integer, Integer> remap = new HashMap<>();
        int maxRow = Integer.MIN_VALUE;
        for (int j = 0; j < sourceRows.size(); j++) {
            remap.put(sourceRows.get(j), j);
            maxRow = Math.max(maxRow, sourceRows.get(j));
        }
        remap.put(maxRow + 1, sourceRows.size());

        List<SaveFile.Tick> kept = new ArrayList<>();
        if (a.ticks != null) {
            for (SaveFile.Tick t : a.ticks) {
                if (t == null) continue;
                Integer mapped = remap.get(t.tick);
                if (mapped != null) {
                    t.tick = mapped;
                    kept.add(t);
                }
            }
        }
        a.ticks = kept;

        Integer start = remap.get(a.startTick);
        Integer landing = remap.get(a.landingTick);
        a.startTick = start != null ? start : 0;
        a.landingTick = start != null && landing != null ? landing : 0;
        Integer objective = a.objectiveTick != null ? remap.get(a.objectiveTick) : null;
        a.objectiveTick = start != null && objective != null ? objective : null;
        a.routeStart = a.routeStart != null ? remap.get(a.routeStart) : null;
        a.routeEnd = a.routeEnd != null ? remap.get(a.routeEnd) : null;
        a.routeSeams = sliceSeams(a.routeSeams, remap);
        a.result = null;
        a.deviation = null;
        a.deviationKind = null;
        a.seed = null;

        SaveFile holder = new SaveFile();
        holder.angleSolver = a;
        AngleSolverState out = new AngleSolverState();
        applyAngleSolverTo(holder, out);
        return out;
    }

    public static Vec3dCore posOf(SaveFile.Start s) {
        return new Vec3dCore(s.pos[0], s.pos[1], s.pos[2]);
    }

    public static Vec3dCore velOf(SaveFile.Start s) {
        if (s.vel == null || s.vel.length < 3) return Vec3dCore.GROUND_REST_VELOCITY;
        Vec3dCore v = new Vec3dCore(s.vel[0], s.vel[1], s.vel[2]);
        if (s.resume != null) return v;
        return v.equals(Vec3dCore.ZERO) ? Vec3dCore.GROUND_REST_VELOCITY : v;
    }

    public static StartResumeState resumeOf(SaveFile.Start s) {
        SaveFile.Resume r = s != null ? s.resume : null;
        if (r == null) return null;
        StartResumeState resume = new StartResumeState();
        resume.onGround = r.onGround;
        resume.wallContact = r.wall;
        resume.softWallContact = r.softWall;
        resume.sprinting = r.sprinting;
        resume.sprintWindow = r.sprintWindow;
        resume.sprintTicksLeft = r.sprintTicksLeft;
        resume.jumpCooldown = r.jumpCooldown;
        resume.airSprintFactor = r.airSprintFactor != null ? r.airSprintFactor : Float.NaN;
        if (r.stuck != null && r.stuck.length >= 3) {
            resume.stuckMultiplier = new Vec3dCore(r.stuck[0], r.stuck[1], r.stuck[2]);
        }
        if (r.heldLastTick != null) {
            for (String key : r.heldLastTick) {
                try {
                    resume.heldLastTick.add(InputRow.Key.valueOf(key));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return resume;
    }

    public static SaveFile.Resume toSaveResume(StartResumeState resume) {
        if (resume == null) return null;
        SaveFile.Resume r = new SaveFile.Resume();
        r.onGround = resume.onGround;
        r.wall = resume.wallContact;
        r.softWall = resume.softWallContact;
        r.sprinting = resume.sprinting;
        r.sprintWindow = resume.sprintWindow;
        r.sprintTicksLeft = resume.sprintTicksLeft;
        r.jumpCooldown = resume.jumpCooldown;
        r.airSprintFactor = Float.isNaN(resume.airSprintFactor) ? null : resume.airSprintFactor;
        if (resume.stuckMultiplier != null) {
            r.stuck = new double[] { resume.stuckMultiplier.x, resume.stuckMultiplier.y, resume.stuckMultiplier.z };
        }
        if (!resume.heldLastTick.isEmpty()) {
            List<String> held = new ArrayList<>(resume.heldLastTick.size());
            for (InputRow.Key key : resume.heldLastTick) held.add(key.name());
            r.heldLastTick = held;
        }
        return r;
    }

    public static SaveFile parseSafe(String contents) {
        try {
            return COMPACT_GSON.fromJson(contents, SaveFile.class);
        } catch (JsonSyntaxException e) {
            return null;
        }
    }

    public static SaveInfo parseInfoHeader(Path path, String name, long lastModifiedMs) {
        String mcVersion = null;
        SaveFile.World world = null;
        boolean seenMc = false;
        boolean seenWorld = false;
        try (Reader fileReader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
             JsonReader reader = new JsonReader(fileReader)) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                return new SaveInfo(name, lastModifiedMs, null, null);
            }
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if ("mcVersion".equals(key)) {
                    if (reader.peek() == JsonToken.NULL) reader.nextNull();
                    else mcVersion = reader.nextString();
                    seenMc = true;
                } else if ("world".equals(key)) {
                    if (reader.peek() == JsonToken.NULL) {
                        reader.nextNull();
                    } else if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        world = readWorldHeader(reader);
                    } else {
                        reader.skipValue();
                    }
                    seenWorld = true;
                } else {
                    reader.skipValue();
                }
                if (seenMc && seenWorld) break;
            }
            return new SaveInfo(name, lastModifiedMs, mcVersion, WorldDescriptor.displayOf(world));
        } catch (Exception e) {
            return new SaveInfo(name, lastModifiedMs, null, null);
        }
    }

    private static SaveFile.World readWorldHeader(JsonReader reader) throws IOException {
        SaveFile.World w = new SaveFile.World();
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            if (reader.peek() == JsonToken.NULL) {
                reader.nextNull();
                continue;
            }
            if ("dimension".equals(key)) w.dimension = reader.nextString();
            else if ("worldName".equals(key)) w.worldName = reader.nextString();
            else if ("serverAddress".equals(key)) w.serverAddress = reader.nextString();
            else reader.skipValue();
        }
        reader.endObject();
        return w;
    }

    public static String sanitize(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.contains("/") || trimmed.contains("\\")) return null;
        if (trimmed.equals(".") || trimmed.equals("..")) return null;
        if (trimmed.contains("..")) return null;

        StringBuilder out = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.') {
                out.append(c);
            } else {
                out.append('_');
            }
        }
        String cleaned = out.toString();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) return null;
        return cleaned;
    }

    public static String sanitizeRelative(String raw) {
        if (raw == null) return null;
        String unified = raw.replace('\\', '/').trim();
        if (unified.isEmpty()) return null;
        String[] segments = unified.split("/");
        StringBuilder out = new StringBuilder(unified.length());
        for (String segment : segments) {
            if (segment.isEmpty()) continue;
            String clean = sanitize(segment);
            if (clean == null) return null;
            if (out.length() > 0) out.append('/');
            out.append(clean);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static SaveFile buildFile(FileSystemSaveStore store, InputData inputData, Vec3dCore startPos, Vec3dCore startVel, float startYaw, float startPitch, StartResumeState resume, AngleSolverState angleSolver, List<TickState> states, boolean fullDebug) {
        SaveFile file = new SaveFile();
        file.version = SaveFile.FORMAT_VERSION;
        file.createdAt = nowIso8601();
        file.modVersion = store.getModVersion();
        file.mcVersion = store.getMcVersion();
        file.world = toWorld(store.getWorldDescriptor());

        SaveFile.Start start = new SaveFile.Start();
        start.pos = new double[] { startPos.x, startPos.y, startPos.z };
        start.vel = new double[] { startVel.x, startVel.y, startVel.z };
        start.yaw = startYaw;
        start.pitch = startPitch;
        start.resume = toSaveResume(resume);
        file.start = start;

        List<SaveFile.Row> rows = new ArrayList<>(inputData.size());
        for (InputRow row : inputData.getRows()) {
            rows.add(toSaveRow(row));
        }
        file.rows = rows;
        file.blockOverrides = toSaveBlockOverrides(inputData.getBlockOverrides());

        file.angleSolver = toSaveAngleSolver(angleSolver);

        if (file.angleSolver != null && states != null) {
            int seedIndex = angleSolver != null ? angleSolver.getStartTick() : 0;
            if (seedIndex >= 0 && seedIndex < states.size()) {
                TickState s = states.get(seedIndex);
                SaveFile.Start seed = new SaveFile.Start();
                seed.pos = new double[] { s.position.x, s.position.y, s.position.z };
                seed.vel = new double[] { s.velocity.x, s.velocity.y, s.velocity.z };
                seed.yaw = s.yaw;
                file.angleSolver.seed = seed;
            }
        }

        if (fullDebug && states != null) {
            List<SaveFile.DebugTick> dbg = new ArrayList<>(states.size());
            for (TickState s : states) dbg.add(toDebugTick(s));
            file.debug = dbg;
        }

        return file;
    }

    private static SaveFile.DebugTick toDebugTick(TickState s) {
        SaveFile.DebugTick d = new SaveFile.DebugTick();
        d.pos = new double[] { s.position.x, s.position.y, s.position.z };
        d.vel = new double[] { s.velocity.x, s.velocity.y, s.velocity.z };
        d.yaw = s.yaw;
        d.onGround = s.onGround;
        d.sneaking = s.sneaking;
        d.sprinting = s.sprinting;
        d.wallCollision = s.wallCollision;
        d.softCollision = s.softCollision;
        double angle = s.collisionAngleDegrees;
        d.collisionAngle = (Double.isNaN(angle) || Double.isInfinite(angle)) ? null : angle;
        if (s.hasMovementSample()) {
            d.moveForward = s.moveForward;
            d.moveStrafe = s.moveStrafe;
        }
        if (s.flow.pushes()) {
            d.flowX = s.flow.x;
            d.flowZ = s.flow.z;
            d.flowLava = s.flow.lava ? Boolean.TRUE : null;
        }
        d.inWater = s.inWater ? Boolean.TRUE : null;
        if (s.server != null) {
            d.serverVel = new double[] { s.server.velocity.x, s.server.velocity.y, s.server.velocity.z };
            d.serverJump = s.server.jumpedOnPreviousMove;
            if (s.server.packet != null) {
                d.serverPacket = new double[] { s.server.packet.x, s.server.packet.y, s.server.packet.z };
            }
        }
        return d;
    }

    private static SaveFile.World toWorld(WorldDescriptor desc) {
        if (desc == null) return null;
        SaveFile.World w = new SaveFile.World();
        w.dimension = desc.dimension;
        w.worldName = desc.worldName;
        w.serverAddress = desc.serverAddress;
        return w;
    }

    private static SaveFile.Row toSaveRow(InputRow row) {
        SaveFile.Row r = new SaveFile.Row();
        List<String> keys = new ArrayList<String>();
        for (InputRow.Key k : InputRow.Key.ALL) {
            if (row.isKeyActive(k)) keys.add(k.name());
        }
        r.keys = keys;
        r.yaw = row.getYaw();
        r.yawLocked = row.isYawLocked();
        r.pitch = row.getPitch();
        r.pitchLocked = row.isPitchLocked();
        r.speedAmplifier = row.getSpeedAmplifier();
        r.jumpBoostAmplifier = row.getJumpBoostAmplifier();
        r.slownessAmplifier = row.getSlownessAmplifier();
        r.effects = extraEffects(row);
        r.hotbarSlot = row.getHotbarSlot();
        r.teleport = row.isTeleportEnabled();
        r.teleportX = row.getTeleportX();
        r.teleportY = row.getTeleportY();
        r.teleportZ = row.getTeleportZ();
        r.onejumpKeys = row.isOnejumpKeys();
        r.onejumpFace = row.getOnejumpFace();
        r.onejumpLand = row.isOnejumpLand();
        if (row.hasOnejumpOptional()) {
            List<String> optional = new ArrayList<String>();
            for (InputRow.Key k : InputRow.Key.ALL) if (row.isOnejumpOptional(k)) optional.add(k.name());
            r.onejumpOptional = optional;
        }
        return r;
    }

    private static Map<String, Integer> extraEffects(InputRow row) {
        Map<String, Integer> out = null;
        for (MovementEffect effect : MovementEffect.all()) {
            int level = row.getEffectLevel(effect);
            if (isLegacyEffect(effect) || level <= 0) continue;
            if (out == null) out = new LinkedHashMap<String, Integer>();
            out.put(effect.id, level);
        }
        return out;
    }

    private static boolean isLegacyEffect(MovementEffect effect) {
        return effect == MovementEffect.SPEED || effect == MovementEffect.JUMP_BOOST || effect == MovementEffect.SLOWNESS;
    }

    public static boolean rowMatches(SaveFile.Row r, InputRow row) {
        if (r == null) return false;
        for (InputRow.Key k : InputRow.Key.ALL) {
            boolean saved = r.keys != null && r.keys.contains(k.name());
            if (saved != row.isKeyActive(k)) return false;
        }
        return Objects.equals(r.yaw, row.getYaw())
                && r.yawLocked == row.isYawLocked()
                && Objects.equals(r.pitch, row.getPitch())
                && r.pitchLocked == row.isPitchLocked()
                && r.speedAmplifier == row.getSpeedAmplifier()
                && r.jumpBoostAmplifier == row.getJumpBoostAmplifier()
                && r.slownessAmplifier == row.getSlownessAmplifier()
                && Objects.equals(r.effects, extraEffects(row))
                && r.hotbarSlot == row.getHotbarSlot()
                && r.teleport == row.isTeleportEnabled()
                && r.teleportX == row.getTeleportX()
                && r.teleportY == row.getTeleportY()
                && r.teleportZ == row.getTeleportZ()
                && r.onejumpKeys == row.isOnejumpKeys()
                && r.onejumpFace == row.getOnejumpFace()
                && r.onejumpLand == row.isOnejumpLand()
                && optionalMatches(r, row);
    }

    private static boolean optionalMatches(SaveFile.Row r, InputRow row) {
        for (InputRow.Key k : InputRow.Key.values()) {
            boolean saved = r.onejumpOptional != null && r.onejumpOptional.contains(k.name());
            if (saved != row.isOnejumpOptional(k)) return false;
        }
        return true;
    }

    private static InputRow toInputRow(SaveFile.Row r) {
        InputRow row = new InputRow();
        if (r != null && r.keys != null) {
            for (String name : r.keys) {
                try {
                    row.setKeyActive(InputRow.Key.valueOf(name), true);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (r != null) row.setYaw(r.yaw);
        if (r != null) row.setYawLocked(r.yawLocked);
        if (r != null) row.setPitch(r.pitch);
        if (r != null) row.setPitchLocked(r.pitchLocked);
        if (r != null) {
            row.setSpeedAmplifier(r.speedAmplifier);
            row.setJumpBoostAmplifier(r.jumpBoostAmplifier);
            row.setSlownessAmplifier(r.slownessAmplifier);
            if (r.effects != null) {
                for (Map.Entry<String, Integer> entry : r.effects.entrySet()) {
                    MovementEffect effect = MovementEffect.byId(entry.getKey());
                    if (effect != null && !isLegacyEffect(effect) && entry.getValue() != null) {
                        row.setEffectLevel(effect, entry.getValue());
                    }
                }
            }
            row.setHotbarSlot(r.hotbarSlot);
            row.setTeleportDestination(r.teleportX, r.teleportY, r.teleportZ);
            row.setTeleportEnabled(r.teleport);
            row.setOnejumpKeys(r.onejumpKeys);
            row.setOnejumpFace(r.onejumpFace);
            row.setOnejumpLand(r.onejumpLand);
            if (r.onejumpOptional != null) {
                for (String name : r.onejumpOptional) {
                    try {
                        row.setOnejumpOptional(InputRow.Key.valueOf(name), true);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        }
        return row;
    }

    private static int[] sliceSeams(int[] seams, Map<Integer, Integer> remap) {
        if (seams == null) return null;
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i + 1 < seams.length; i += 2) {
            Integer tick = remap.get(seams[i]);
            if (tick == null) continue;
            kept.add(tick);
            kept.add(seams[i + 1]);
        }
        return kept.stream().mapToInt(Integer::intValue).toArray();
    }

    private static SaveFile.AngleSolver toSaveAngleSolver(AngleSolverState s) {
        if (s == null) return null;
        SaveFile.AngleSolver a = new SaveFile.AngleSolver();
        a.startTick = s.getStartTick();
        a.landingTick = s.getLandingTick();
        a.objectiveTick = s.hasObjectiveTick() ? s.getObjectiveTick() : null;
        a.routeStart = s.getRouteStartTick() >= 0 ? s.getRouteStartTick() : null;
        a.routeEnd = s.getRouteEndTick() >= 0 ? s.getRouteEndTick() : null;
        a.routeSeams = s.getRouteSeams().length > 0 ? s.getRouteSeams() : null;
        a.axis = s.getAxis().name();
        a.goal = s.getGoal().name();
        a.customAngle = s.isCustomAngle();
        a.customAngleDeg = s.getCustomAngleDeg();
        a.customAngleType = s.getCustomAngleType().name();
        a.effort = s.getEffort().name();
        a.stopOnFeasible = s.isStopOnFeasible();
        a.legalMode = s.isLegalMode();
        a.fullTurnStart = s.isFullTurnStart() ? Boolean.TRUE : null;
        a.optimizeSeconds = s.getOptimizeSeconds();
        a.budgetMs = s.getBudgetMs();
        a.smoothGiveBack = s.getSmoothGiveBack() < 1.0 ? s.getSmoothGiveBack() : null;
        a.repeatable = s.isRepeatable() ? Boolean.TRUE : null;
        a.solveSeed = s.getSeed() != 0L ? Long.valueOf(s.getSeed()) : null;
        a.customBudget = toSaveCustomBudget(s.getSolveBudget());
        a.graphPreset = s.getGraphPresetName();
        a.defaultInputs = s.getDefaultInputs().name();
        a.strafeSide = s.getStrafeSide() != AngleSolverState.StrafeSide.A ? s.getStrafeSide().name() : null;
        a.smoothMode = s.getSmoothMode() != AngleSolverState.SmoothMode.TURN ? s.getSmoothMode().name() : null;
        a.smoothKeepSprint = s.isSmoothKeepSprint() ? Boolean.TRUE : null;
        a.defaultSprint = s.getDefaultSprint().name();
        a.defaultSlipperiness = s.getDefaultSlipperiness().name();
        for (Integer tick : s.populatedTicks()) {
            TickConstraints tc = s.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            if (tc.getConstraints().isEmpty() && tc.getOverride().isEmpty()) continue;
            SaveFile.Tick t = new SaveFile.Tick();
            t.tick = tick;
            for (Constraint c : tc.getConstraints()) {
                t.constraints.add(toSaveConstraint(c));
            }
            StateOverride ov = tc.getOverride();
            if (!ov.isEmpty()) t.override = toSaveOverride(ov);
            a.ticks.add(t);
        }
        for (BlockSelection b : s.getMomentumBlocks()) a.selectedBlocks.add(toSaveBlock(b));
        for (BlockSelection b : s.getCollisionBlocks()) a.selectedBlocks.add(toSaveBlock(b));
        for (BlockSelection b : s.getLandBlocks()) a.selectedBlocks.add(toSaveBlock(b));
        a.result = toSaveResult(s.getResult());
        RunTicksSettings runTicks = s.getRunTicks();
        a.runTicksEnabled = runTicks.isEnabled();
        a.runTicksMax = runTicks.getMaxTicks();
        a.runTicksTimeoutMs = runTicks.getTimeoutMs();
        a.runTicksAdaptiveTimeout = runTicks.isAdaptiveTimeout();
        a.runTicksAddPerJumpMs = runTicks.getAddPerJumpMs();
        a.runTicksSafetyMult = runTicks.getSafetyMult();
        a.runTicksSafetyMarginMs = runTicks.getSafetyMarginMs();
        a.runTicksMinimize = runTicks.isMinimize();
        a.deviation = s.getApplyDeviation();
        a.deviationKind = s.getApplyDeviationKind() != null ? s.getApplyDeviationKind().name() : null;
        return a;
    }

    private static void applyCustomBudget(SaveFile.SolveBudget src, AngleSolverState.SolveBudget dst) {
        dst.resetToDefaults();
        if (src == null) return;
        dst.setTimeBudgetSeconds(src.timeBudgetSeconds);
        dst.setWindow(src.window);   // before commit: commit's clamp depends on window
        dst.setCommit(src.commit);
        if (src.useWindowSolver != null) dst.setUseWindowSolver(src.useWindowSolver);
        if (src.ilsExhaustive != null) dst.setIlsExhaustive(src.ilsExhaustive);
    }

    private static SaveFile.SolveBudget toSaveCustomBudget(AngleSolverState.SolveBudget b) {
        SaveFile.SolveBudget out = new SaveFile.SolveBudget();
        out.timeBudgetSeconds = b.getTimeBudgetSeconds();
        out.window = b.getWindow();
        out.commit = b.getCommit();
        out.useWindowSolver = b.getUseWindowSolver();
        out.ilsExhaustive = b.isIlsExhaustive();
        return out;
    }

    private static SaveFile.BlockSel toSaveBlock(BlockSelection b) {
        SaveFile.BlockSel out = new SaveFile.BlockSel();
        out.kind = b.kind.name();
        out.x = b.x;
        out.y = b.y;
        out.z = b.z;
        out.box = toBoxArray(b.box);
        out.boxes = new double[b.boxes.size()][];
        for (int i = 0; i < b.boxes.size(); i++) out.boxes[i] = toBoxArray(b.boxes.get(i));
        return out;
    }

    private static BlockSelection toBlockSelection(SaveFile.BlockSel b) {
        if (b == null) return null;
        String kindName = "START".equals(b.kind) ? BlockSelection.Kind.MOMENTUM.name() : b.kind;
        BlockSelection.Kind kind = parseEnumOrNull(BlockSelection.Kind.class, kindName);
        if (kind == null) return null;
        AABB hull = b.box != null && b.box.length >= 6 ? toAabb(b.box) : null;
        if (b.boxes != null) {
            List<AABB> boxes = new ArrayList<AABB>(b.boxes.length);
            for (double[] sub : b.boxes) if (sub != null && sub.length >= 6) boxes.add(toAabb(sub));
            if (hull == null) hull = boxes.isEmpty() ? BlockSelection.cube(kind, b.x, b.y, b.z).box : hullOf(boxes);
            return new BlockSelection(kind, b.x, b.y, b.z, hull, boxes);
        }
        if (hull != null) {
            return new BlockSelection(kind, b.x, b.y, b.z, hull);
        }
        return BlockSelection.cube(kind, b.x, b.y, b.z);
    }

    private static double[] toBoxArray(AABB box) {
        return new double[] {
                box.min.x, box.min.y, box.min.z,
                box.max.x, box.max.y, box.max.z
        };
    }

    private static AABB toAabb(double[] box) {
        return new AABB(
                new Vec3dCore(box[0], box[1], box[2]),
                new Vec3dCore(box[3], box[4], box[5]));
    }

    private static AABB hullOf(List<AABB> boxes) {
        AABB h = boxes.get(0);
        for (int i = 1; i < boxes.size(); i++) {
            AABB b = boxes.get(i);
            h = new AABB(
                    new Vec3dCore(Math.min(h.min.x, b.min.x), Math.min(h.min.y, b.min.y), Math.min(h.min.z, b.min.z)),
                    new Vec3dCore(Math.max(h.max.x, b.max.x), Math.max(h.max.y, b.max.y), Math.max(h.max.z, b.max.z)));
        }
        return h;
    }

    private static SaveFile.Constraint toSaveConstraint(Constraint c) {
        SaveFile.Constraint out = new SaveFile.Constraint();
        out.range = c.isRange();
        out.field = c.getField().name();
        out.op = c.getOp().name();
        out.value = c.getValue();
        out.lo = c.getLo();
        out.hi = c.getHi();
        out.loInclusive = c.isLoInclusive();
        out.hiInclusive = c.isHiInclusive();
        out.disabled = !c.isEnabled();
        out.refTick = c.getRefTick();
        out.vsDz = c.isVsDz();
        return out;
    }

    private static Constraint toConstraint(SaveFile.Constraint c) {
        if (c == null) return null;
        Constraint.Field field = parseEnum(Constraint.Field.class, c.field, Constraint.Field.X);
        Constraint out;
        if (c.range) {
            out = Constraint.range(field, c.lo, c.hi, c.loInclusive, c.hiInclusive);
        } else {
            Constraint.Op op = parseEnum(Constraint.Op.class, c.op, Constraint.Op.GT);
            out = Constraint.scalar(field, op, c.value);
        }
        out.setEnabled(!c.disabled);
        if (c.refTick != null && c.refTick >= 0) out.setRefTick(c.refTick);
        if (c.vsDz) out.setVsDz(true);
        return out;
    }

    private static SaveFile.Override toSaveOverride(StateOverride ov) {
        SaveFile.Override out = new SaveFile.Override();
        out.inputs = ov.overridesInputs() ? ov.getInputs().name() : null;
        out.sprint = ov.overridesSprint() ? ov.getSprint().name() : null;
        out.slipperiness = ov.overridesSlipperiness() ? ov.getSlipperiness().name() : null;
        out.medium = ov.overridesMedium() ? ov.getMedium().name() : null;
        out.soulsandCells = ov.getMedium() == Medium.SOULSAND && ov.getSoulsandCells() > 1 ? ov.getSoulsandCells() : null;
        out.flow = ov.overridesFlow() ? ov.getFlow().name() : null;
        FlowVector flowVector = ov.getFlowVector();
        boolean unitFlow = !ov.overridesFlow() || flowVector.isUnitOf(ov.getFlow());
        out.flowX = unitFlow ? null : flowVector.x;
        out.flowZ = unitFlow ? null : flowVector.z;
        out.flowLava = flowVector.lava ? Boolean.TRUE : null;
        out.damage = ov.overridesDamage() ? Boolean.TRUE : null;
        for (PotionDose d : ov.getAdded()) {
            out.added.add(toSaveDose(d));
        }
        for (Potion p : ov.getRemoved()) {
            out.removed.add(p.name());
        }
        return out;
    }

    private static void applyOverride(SaveFile.Override src, StateOverride dst) {
        if (src == null) return;
        AngleSolverState.InputMode inputs = parseEnumOrNull(AngleSolverState.InputMode.class, src.inputs);
        if (inputs != null) dst.setInputs(inputs);
        AngleSolverState.SprintMode sprint = parseEnumOrNull(AngleSolverState.SprintMode.class, src.sprint);
        if (sprint != null) dst.setSprint(sprint);
        Slipperiness slip = parseEnumOrNull(Slipperiness.class, src.slipperiness);
        if (slip != null) dst.setSlipperiness(slip);
        else if (src.slipperiness != null) applyFusedSlipperiness(src.slipperiness, dst);
        Medium medium = parseEnumOrNull(Medium.class, src.medium);
        if (medium != null && medium != Medium.NONE) dst.setMedium(medium);
        if (src.soulsandCells != null && dst.getMedium() == Medium.SOULSAND) dst.setSoulsandCells(src.soulsandCells);
        FlowDirection flow = parseEnumOrNull(FlowDirection.class, src.flow);
        if (src.flowX != null && src.flowZ != null) {
            dst.setFlowVector(new FlowVector(src.flowX, src.flowZ, src.flowLava != null && src.flowLava));
        } else if (flow != null) {
            dst.setFlow(flow);
        }
        if (src.damage != null && src.damage) dst.setDamage(true);
        if (src.added != null) {
            for (SaveFile.Dose d : src.added) {
                PotionDose dose = toDose(d);
                if (dose != null) dst.getAdded().add(dose);
            }
        }
        if (src.removed != null) {
            for (String name : src.removed) {
                Potion p = parseEnumOrNull(Potion.class, name);
                if (p != null) dst.getRemoved().add(p);
            }
        }
    }

    private static void applyFusedSlipperiness(String name, StateOverride dst) {
        switch (name) {
            case "LADDER":
                dst.setSlipperiness(Slipperiness.AIR);
                dst.setMedium(Medium.LADDER);
                break;
            case "SOULSAND":
                dst.setSlipperiness(Slipperiness.DEFAULT);
                dst.setMedium(Medium.SOULSAND);
                break;
            case "SOULSAND_ICE":
                dst.setSlipperiness(Slipperiness.ICE);
                dst.setMedium(Medium.SOULSAND);
                break;
            case "WATER":
                dst.setSlipperiness(Slipperiness.AIR);
                dst.setMedium(Medium.WATER);
                break;
            case "WATER_SHALLOW":
                dst.setSlipperiness(Slipperiness.DEFAULT);
                dst.setMedium(Medium.WATER);
                break;
            case "LAVA":
                dst.setSlipperiness(Slipperiness.AIR);
                dst.setMedium(Medium.LAVA);
                break;
            case "LAVA_SHALLOW":
                dst.setSlipperiness(Slipperiness.DEFAULT);
                dst.setMedium(Medium.LAVA);
                break;
            case "COBWEB":
                dst.setSlipperiness(Slipperiness.DEFAULT);
                dst.setMedium(Medium.COBWEB);
                break;
            case "COBWEB_AIR":
                dst.setSlipperiness(Slipperiness.AIR);
                dst.setMedium(Medium.COBWEB);
                break;
            default:
                break;
        }
    }

    private static SaveFile.Dose toSaveDose(PotionDose d) {
        SaveFile.Dose out = new SaveFile.Dose();
        out.potion = d.potion.name();
        out.level = d.level;
        return out;
    }

    private static PotionDose toDose(SaveFile.Dose d) {
        if (d == null) return null;
        Potion p = parseEnumOrNull(Potion.class, d.potion);
        if (p == null) return null;
        return new PotionDose(p, d.level);
    }

    private static SaveFile.Result toSaveResult(SolveResult r) {
        if (r == null) return null;
        SaveFile.Result out = new SaveFile.Result();
        out.success = r.isSuccess();
        out.met = r.getMet();
        out.total = r.getTotal();
        out.startTick = r.getStartTick();
        out.landingTick = r.getLandingTick();
        out.durationMs = r.getDurationMs();
        out.durationNanos = r.getDurationNanos();
        out.finishedAt = r.getFinishedAt();
        out.solver = r.getSolver();
        out.notice = r.getNotice();
        out.noticeLabel = r.getNoticeLabel();
        out.verdict = r.getVerdict().name();
        out.objectiveValue = r.getObjectiveValue();
        out.hasObjective = r.hasObjective();
        out.smoothStop = r.getSmoothStop();
        out.smoothNanos = r.getSmoothNanos();
        for (SolveResult.Outcome o : r.getOutcomes()) {
            SaveFile.Outcome so = new SaveFile.Outcome();
            so.field = o.field;
            so.tick = o.tick;
            so.relation = o.relation;
            so.found = o.found;
            so.margin = o.margin;
            so.met = o.met;
            out.outcomes.add(so);
        }
        for (SolveResult.YawEntry y : r.getYaws()) {
            SaveFile.Yaw sy = new SaveFile.Yaw();
            sy.tick = y.tick;
            sy.yaw = y.yaw;
            out.yaws.add(sy);
        }
        for (SolveResult.Detail d : r.getDetails()) {
            SaveFile.Detail sd = new SaveFile.Detail();
            sd.label = d.label;
            sd.value = d.value;
            out.details.add(sd);
        }
        out.unmetTicks.addAll(r.getUnmetTicks());
        return out;
    }

    private static SolveResult toResult(SaveFile.Result rd) {
        if (rd == null) return null;
        SolveResult r = new SolveResult(rd.success, rd.met, rd.total, rd.startTick, rd.landingTick);
        r.setDurationMs(rd.durationMs);
        r.setDurationNanos(rd.durationNanos);
        r.setFinishedAt(rd.finishedAt);
        r.setSolver(rd.solver);
        r.setNotice(rd.notice);
        r.setNoticeLabel(rd.noticeLabel);
        if (SolveResult.Verdict.parse(rd.verdict, rd.success) == SolveResult.Verdict.INFEASIBLE) {
            r.markCertifiedInfeasible();
        }
        if (rd.hasObjective) r.setObjective(rd.objectiveValue);
        if (rd.smoothStop != null) r.setSmoothing(rd.smoothStop, rd.smoothNanos);
        if (rd.outcomes != null) {
            for (SaveFile.Outcome o : rd.outcomes) {
                r.getOutcomes().add(new SolveResult.Outcome(o.field, o.tick, o.relation, o.found, o.margin, o.met == null || o.met));
            }
        }
        if (rd.yaws != null) {
            for (SaveFile.Yaw y : rd.yaws) {
                r.getYaws().add(new SolveResult.YawEntry(y.tick, y.yaw));
            }
        }
        if (rd.details != null) {
            for (SaveFile.Detail d : rd.details) r.addDetail(d.label, d.value);
        }
        if (rd.unmetTicks != null) {
            for (Integer t : rd.unmetTicks) {
                if (t != null) r.addUnmetTick(t);
            }
        }
        return r;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String name, E fallback) {
        E parsed = parseEnumOrNull(type, name);
        return parsed != null ? parsed : fallback;
    }

    private static <E extends Enum<E>> E parseEnumOrNull(Class<E> type, String name) {
        if (name == null) return null;
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String nowIso8601() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date());
    }
}
