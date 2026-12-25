package de.legoshi.parkourcalc.core.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import de.legoshi.parkourcalc.core.io.AtomicFiles;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Persistence for Settings using Gson. The JSON key for each value is the Java
 * field name discovered via reflection: there is no separate string-to-field
 * mapping to drift. Renaming a Settings field is therefore a backward-incompatible
 * change to existing config files. API is restricted to the Gson 2.2.4 subset since
 * Minecraft 1.8.9 ships that version on the classpath.
 */
public final class SettingsIO {

    private static final Gson COMPACT_GSON = new Gson();
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ExecutorService saveExecutor;

    private SettingsIO() {}

    public static void load(Path file, Settings settings) {
        if (!Files.exists(file)) return;

        JsonObject json;
        try (Reader reader = Files.newBufferedReader(file)) {
            JsonElement root = new JsonParser().parse(reader);
            if (root == null || !root.isJsonObject()) return;
            json = root.getAsJsonObject();
        } catch (Exception e) {
            return;
        }

        for (Field field : Settings.class.getDeclaredFields()) {
            if (!isPersistable(field)) continue;
            JsonElement element = json.get(jsonKey(field));
            if (element == null || element.isJsonNull()) continue;
            try {
                mergeField(COMPACT_GSON, field, settings, element);
            } catch (Exception ignored) {
            }
        }

        migrateHitDistanceGameReach(json, settings);
        clampScaleIndex(settings);
        clampArrowMode(settings);
        clampHitDistanceReach(settings);
        clampReplayStartDelay(settings);
        normalizeTickInfoStats(settings);
    }

    public static void save(Path file, Settings settings) {
        if (file == null) return;
        writeText(file, PRETTY_GSON.toJson(settings));
    }

    public static void saveAsync(final Path file, Settings settings) {
        if (file == null) return;
        final String json = PRETTY_GSON.toJson(settings);
        saveExecutor().submit(new Runnable() {
            @Override
            public void run() {
                writeText(file, json);
            }
        });
    }

    private static void writeText(Path file, String json) {
        try {
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            AtomicFiles.replace(tmp, file);
        } catch (IOException ignored) {
        }
    }

    private static synchronized ExecutorService saveExecutor() {
        if (saveExecutor == null) {
            final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "pkc-settings-writer");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                executor.shutdown();
                try {
                    executor.awaitTermination(2, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            }, "pkc-settings-flush"));
            saveExecutor = executor;
        }
        return saveExecutor;
    }

    private static boolean isPersistable(Field field) {
        int modifiers = field.getModifiers();
        return !Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers);
    }

    private static String jsonKey(Field field) {
        SerializedName annotation = field.getAnnotation(SerializedName.class);
        return annotation != null ? annotation.value() : field.getName();
    }

    private static void mergeField(Gson gson, Field field, Settings settings, JsonElement element) throws IllegalAccessException {
        Class<?> type = field.getType();
        if (type.isArray() && type.getComponentType().isPrimitive()) {
            Object deserialized = gson.fromJson(element, type);
            Object existing = field.get(settings);
            if (deserialized != null && existing != null) {
                int copyLength = Math.min(Array.getLength(deserialized), Array.getLength(existing));
                System.arraycopy(deserialized, 0, existing, 0, copyLength);
            }
        } else {
            field.set(settings, gson.fromJson(element, type));
        }
    }

    private static void clampScaleIndex(Settings settings) {
        if (settings.scaleIndex == Settings.AUTO_SCALE_INDEX) return;
        if (settings.scaleIndex < 0 || settings.scaleIndex >= Settings.PRESET_SCALES.length) {
            settings.scaleIndex = Settings.DEFAULT_SCALE_INDEX;
        }
    }

    private static void clampArrowMode(Settings settings) {
        if (settings.arrowMode < Settings.ARROW_MODE_YAW || settings.arrowMode > Settings.ARROW_MODE_COMBINED) {
            settings.arrowMode = Settings.ARROW_MODE_YAW;
        }
    }

    private static void migrateHitDistanceGameReach(JsonObject json, Settings settings) {
        if (json.has("hitDistanceReachMode")) return;
        JsonElement legacy = json.get("hitDistanceGameReach");
        if (legacy == null || legacy.isJsonNull()) return;
        try {
            if (legacy.getAsBoolean()) settings.hitDistanceReachMode = Settings.HIT_DISTANCE_REACH_GAME_MODE;
        } catch (Exception ignored) {
        }
    }

    private static void clampHitDistanceReach(Settings settings) {
        if (settings.hitDistanceReachMode < Settings.HIT_DISTANCE_REACH_SURVIVAL
                || settings.hitDistanceReachMode > Settings.HIT_DISTANCE_REACH_CUSTOM) {
            settings.hitDistanceReachMode = Settings.HIT_DISTANCE_REACH_SURVIVAL;
        }
        if (!(settings.hitDistanceCustomReach >= Settings.MIN_HIT_DISTANCE_CUSTOM_REACH)) {
            settings.hitDistanceCustomReach = Settings.MIN_HIT_DISTANCE_CUSTOM_REACH;
        } else if (settings.hitDistanceCustomReach > Settings.MAX_HIT_DISTANCE_CUSTOM_REACH) {
            settings.hitDistanceCustomReach = Settings.MAX_HIT_DISTANCE_CUSTOM_REACH;
        }
    }

    private static void clampReplayStartDelay(Settings settings) {
        if (settings.replayStartDelayTicks < Settings.MIN_REPLAY_START_DELAY_TICKS) {
            settings.replayStartDelayTicks = Settings.MIN_REPLAY_START_DELAY_TICKS;
        } else if (settings.replayStartDelayTicks > Settings.MAX_REPLAY_START_DELAY_TICKS) {
            settings.replayStartDelayTicks = Settings.MAX_REPLAY_START_DELAY_TICKS;
        }
    }

    private static void normalizeTickInfoStats(Settings settings) {
        if (settings.tickInfoStats == null) {
            settings.tickInfoStats = TickInfoConfig.defaultConfig(Settings.defaultTickInfoPrecision());
            return;
        }
        settings.tickInfoStats.normalize(
                Settings.defaultTickInfoPrecision(),
                Settings.MIN_STAT_PRECISION,
                Settings.MAX_STAT_PRECISION);
    }
}
