package de.legoshi.parkourcalc.core.fastsim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import org.junit.Assume;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public class FastParityRun {

    private static final int REPORT = Integer.getInteger("pkc.parity.report", 40);

    @Test
    public void run() throws IOException {
        String tasPath = System.getProperty("pkc.parity.tas");
        String worldPath = System.getProperty("pkc.parity.world");
        Assume.assumeTrue("set -Dpkc.parity.tas and -Dpkc.parity.world", tasPath != null && worldPath != null);
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        FastWorld world = loadWorld(Paths.get(worldPath));
        List<OverrideRow> overrides = loadOverrides(System.getProperty("pkc.parity.overrides"));
        Movement189 model = new Movement189(world);
        report(run(tas, world, overrides, model));
    }

    public static FastWorld loadWorld(Path path) throws IOException {
        FastWorld world = null;
        int flowChecked = 0;
        int flowWrong = 0;
        List<double[]> flows = new ArrayList<double[]>();
        List<int[]> flowAt = new ArrayList<int[]>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                JsonObject o = new JsonParser().parse(line).getAsJsonObject();
                if (o.has("box")) {
                    JsonArray b = o.getAsJsonArray("box");
                    world = new FastWorld(b.get(0).getAsInt(), b.get(1).getAsInt(), b.get(2).getAsInt(),
                            b.get(3).getAsInt(), b.get(4).getAsInt(), b.get(5).getAsInt());
                    continue;
                }
                int x = o.get("x").getAsInt();
                int y = o.get("y").getAsInt();
                int z = o.get("z").getAsInt();
                JsonArray boxes = o.getAsJsonArray("boxes");
                double[] rel = new double[boxes.size() * 6];
                for (int i = 0; i < boxes.size(); i++) {
                    JsonArray bb = boxes.get(i).getAsJsonArray();
                    rel[i * 6] = bb.get(0).getAsDouble() - x;
                    rel[i * 6 + 1] = bb.get(1).getAsDouble() - y;
                    rel[i * 6 + 2] = bb.get(2).getAsDouble() - z;
                    rel[i * 6 + 3] = bb.get(3).getAsDouble() - x;
                    rel[i * 6 + 4] = bb.get(4).getAsDouble() - y;
                    rel[i * 6 + 5] = bb.get(5).getAsDouble() - z;
                }
                int meta = o.get("meta").getAsInt();
                if (o.has("liquid")) {
                    JsonObject liquid = o.getAsJsonObject("liquid");
                    meta = liquid.get("level").getAsInt();
                    JsonArray f = liquid.getAsJsonArray("flow");
                    flows.add(new double[] {f.get(0).getAsDouble(), f.get(1).getAsDouble(), f.get(2).getAsDouble()});
                    flowAt.add(new int[] {x, y, z});
                }
                world.set(x, y, z, BlockKind.of(o.get("id").getAsString(), meta, o.get("slipperiness").getAsFloat(), rel));
            }
        }
        Movement189 probe = new Movement189(world);
        for (int i = 0; i < flows.size(); i++) {
            int[] at = flowAt.get(i);
            BlockKind k = world.at(at[0], at[1], at[2]);
            int material = k.has(BlockKind.LAVA) ? BlockKind.LAVA : BlockKind.WATER;
            double[] mine = probe.flowVector(at[0], at[1], at[2], material);
            double[] theirs = flows.get(i);
            flowChecked++;
            if (Math.abs(mine[0] - theirs[0]) > 1e-9 || Math.abs(mine[1] - theirs[1]) > 1e-9 || Math.abs(mine[2] - theirs[2]) > 1e-9) {
                flowWrong++;
            }
        }
        System.out.println("world " + world.minX() + ".." + world.maxX() + " palette " + world.paletteSize()
                + ", flow vectors checked " + flowChecked + ", wrong " + flowWrong);
        return world;
    }

    public static final class OverrideRow {
        public int startTick;
        public int endTick;
        public int x, y, z;
        public String block;
        public String before;
    }

    public static List<OverrideRow> loadOverrides(String path) throws IOException {
        List<OverrideRow> out = new ArrayList<OverrideRow>();
        if (path == null) return out;
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8)).getAsJsonObject();
        for (JsonElement e : o.getAsJsonArray("rows")) {
            JsonObject r = e.getAsJsonObject();
            OverrideRow row = new OverrideRow();
            row.startTick = r.get("startTick").getAsInt();
            row.endTick = r.get("endTick").getAsInt();
            row.x = r.get("x").getAsInt();
            row.y = r.get("y").getAsInt();
            row.z = r.get("z").getAsInt();
            row.block = r.get("block").getAsString();
            row.before = r.get("before").getAsString();
            out.add(row);
        }
        return out;
    }

    public static BlockKind kindOf(String state) {
        String id = state.contains("[") ? state.substring(0, state.indexOf('[')) : state;
        Map<String, String> props = new HashMap<String, String>();
        if (state.contains("[")) {
            for (String kv : state.substring(state.indexOf('[') + 1, state.length() - 1).split(",")) {
                String[] p = kv.split("=");
                props.put(p[0], p[1]);
            }
        }
        double f = 0.1875D;
        double[] box;
        if (id.endsWith("trapdoor")) {
            boolean top = "top".equals(props.get("half"));
            box = top ? new double[] {0, 1 - f, 0, 1, 1, 1} : new double[] {0, 0, 0, 1, f, 1};
            if ("true".equals(props.get("open"))) {
                String facing = props.get("facing");
                if ("north".equals(facing)) box = new double[] {0, 0, 1 - f, 1, 1, 1};
                if ("south".equals(facing)) box = new double[] {0, 0, 0, 1, 1, f};
                if ("west".equals(facing)) box = new double[] {1 - f, 0, 0, 1, 1, 1};
                if ("east".equals(facing)) box = new double[] {0, 0, 0, f, 1, 1};
            }
        } else if (id.endsWith("door")) {
            box = doorBox(props.get("facing"), "true".equals(props.get("open")), "left".equals(props.get("hinge")));
        } else if (id.endsWith("lever")) {
            int side = java.util.Arrays.asList("down_x", "east", "west", "south", "north", "up_z", "up_x", "down_z").indexOf(props.get("facing"));
            return BlockKind.of(id, side | ("true".equals(props.get("powered")) ? 8 : 0), 0.6F, new double[0]);
        } else {
            box = new double[] {0, 0, 0, 1, 1, 1};
        }
        return BlockKind.of(id, id.endsWith("trapdoor") ? trapdoorMeta(props) : 0, 0.6F, box);
    }

    private static int trapdoorMeta(Map<String, String> props) {
        int facing = Math.max(0, java.util.Arrays.asList("north", "south", "west", "east").indexOf(props.get("facing")));
        return facing | ("true".equals(props.get("open")) ? 4 : 0) | ("top".equals(props.get("half")) ? 8 : 0);
    }

    static double[] doorBox(String facing, boolean open, boolean flipped) {
        double f = 0.1875D;
        if ("east".equals(facing)) {
            if (!open) return new double[] {0, 0, 0, f, 1, 1};
            return flipped ? new double[] {0, 0, 1 - f, 1, 1, 1} : new double[] {0, 0, 0, 1, 1, f};
        }
        if ("south".equals(facing)) {
            if (!open) return new double[] {0, 0, 0, 1, 1, f};
            return flipped ? new double[] {0, 0, 0, f, 1, 1} : new double[] {1 - f, 0, 0, 1, 1, 1};
        }
        if ("west".equals(facing)) {
            if (!open) return new double[] {1 - f, 0, 0, 1, 1, 1};
            return flipped ? new double[] {0, 0, 0, 1, 1, f} : new double[] {0, 0, 1 - f, 1, 1, 1};
        }
        if (!open) return new double[] {0, 0, 1 - f, 1, 1, 1};
        return flipped ? new double[] {1 - f, 0, 0, 1, 1, 1} : new double[] {0, 0, 0, f, 1, 1};
    }

    public static void applyOverrides(FastWorld world, List<OverrideRow> rows, int tick) {
        Map<Long, OverrideRow> latest = new HashMap<Long, OverrideRow>();
        Map<Long, OverrideRow> earliest = new HashMap<Long, OverrideRow>();
        for (OverrideRow r : rows) {
            long key = ((long) r.x << 40) ^ ((long) (r.y & 0xFFFF) << 24) ^ (r.z & 0xFFFFFFL);
            OverrideRow e = earliest.get(key);
            if (e == null || r.startTick < e.startTick) earliest.put(key, r);
            boolean active = tick >= r.startTick && (r.endTick == 0 || tick <= r.endTick);
            if (!active) continue;
            OverrideRow l = latest.get(key);
            if (l == null || r.startTick > l.startTick) latest.put(key, r);
        }
        for (Map.Entry<Long, OverrideRow> e : earliest.entrySet()) {
            OverrideRow r = latest.get(e.getKey());
            String state = r != null ? r.block : e.getValue().before;
            OverrideRow any = e.getValue();
            BlockKind kind = kindOf(state);
            world.set(any.x, any.y, any.z, kind);
            if (state.contains("door") && !state.contains("trapdoor") && state.contains("half=lower")) {
                world.set(any.x, any.y + 1, any.z, kind);
            }
        }
    }

    static int keysOf(SaveFile.Row row) {
        int k = 0;
        if (row.keys == null) return 0;
        for (String key : row.keys) {
            if ("W".equals(key)) k |= FastMovement.W;
            if ("S".equals(key)) k |= FastMovement.S;
            if ("A".equals(key)) k |= FastMovement.A;
            if ("D".equals(key)) k |= FastMovement.D;
            if ("JUMP".equals(key)) k |= FastMovement.JUMP;
            if ("SNEAK".equals(key)) k |= FastMovement.SNEAK;
            if ("SPRINT".equals(key)) k |= FastMovement.SPRINT;
        }
        return k;
    }

    static final class Result {
        int ticks;
        int exact;
        int close;
        int firstDiverge = -1;
        final List<String> lines = new ArrayList<String>();
        long nanos;
    }

    static Result run(SaveFile tas, FastWorld world, List<OverrideRow> overrides, Movement189 model) {
        Result res = new Result();
        FastPlayer p = new FastPlayer();
        applyOverrides(world, overrides, 1);
        double[] sp = tas.start.pos;
        double[] sv = tas.start.vel;
        model.reset(p, sp[0], sp[1], sp[2], sv[0], sv[1], sv[2], tas.start.yaw);
        if (tas.start.resume != null) applyResume(p, tas.start.resume);
        long t0 = System.nanoTime();
        for (int i = 0; i < tas.rows.size(); i++) {
            if (!overrides.isEmpty()) applyOverrides(world, overrides, i + 1);
            SaveFile.Row row = tas.rows.get(i);
            int keys = keysOf(row);
            if (row.teleport) {
                model.setPosition(p, row.teleportX, row.teleportY, row.teleportZ);
                p.motionX = 0.0D;
                p.motionY = -(0.08 * 0.98F);
                p.motionZ = 0.0D;
                p.onGround = true;
                p.collidedHorizontally = false;
                p.sprinting = false;
                p.sneaking = false;
                p.prevSneak = false;
                p.prevMoveForward = 0.0F;
                p.sprintToggleTimer = 0;
                p.sprintingTicksLeft = 0;
                p.jumpTicks = 0;
                p.inWeb = false;
                p.fallDistance = 0.0F;
                keys = 0;
            } else if (row.yaw != null) {
                if (row.yawLocked) p.yaw = row.yaw;
                else p.yaw += row.yaw;
            }
            p.speed = effect(row, "speed", row.speedAmplifier);
            p.jumpBoost = effect(row, "jump_boost", row.jumpBoostAmplifier);
            p.slowness = effect(row, "slowness", row.slownessAmplifier);
            model.tick(p, keys);
            res.ticks++;
            if (tas.debug == null || i + 1 >= tas.debug.size()) continue;
            SaveFile.DebugTick d = tas.debug.get(i + 1);
            double ex = Math.max(Math.abs(p.posX - d.pos[0]), Math.max(Math.abs(p.posY - d.pos[1]), Math.abs(p.posZ - d.pos[2])));
            double ev = d.vel == null ? 0.0D : Math.max(Math.abs(p.motionX - d.vel[0]), Math.max(Math.abs(p.motionY - d.vel[1]), Math.abs(p.motionZ - d.vel[2])));
            boolean flags = p.onGround == d.onGround && p.sprinting == d.sprinting && p.sneaking == d.sneaking
                    && p.collidedHorizontally == d.wallCollision;
            if (ex == 0.0D && ev == 0.0D && flags) {
                res.exact++;
                continue;
            }
            if (ex < 1e-9 && ev < 1e-9 && flags) res.close++;
            if (res.firstDiverge < 0) res.firstDiverge = i + 1;
            if (res.lines.size() < REPORT) {
                res.lines.add(String.format(Locale.ROOT,
                        "tick %d keys %s yaw %.4f: pos err %.3g vel err %.3g | mine %.6f %.6f %.6f v %.6f %.6f %.6f g%s s%s w%s water%s | game %.6f %.6f %.6f v %s g%s s%s w%s water%s",
                        i + 1, row.keys, p.yaw, ex, ev, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ,
                        b(p.onGround), b(p.sprinting), b(p.collidedHorizontally), b(p.inWater),
                        d.pos[0], d.pos[1], d.pos[2], d.vel == null ? "-" : String.format(Locale.ROOT, "%.6f %.6f %.6f", d.vel[0], d.vel[1], d.vel[2]),
                        b(d.onGround), b(d.sprinting), b(d.wallCollision), d.inWater == null ? "?" : b(d.inWater)));
            }
            model.setPosition(p, d.pos[0], d.pos[1], d.pos[2]);
            if (d.vel != null) {
                p.motionX = d.vel[0];
                p.motionY = d.vel[1];
                p.motionZ = d.vel[2];
            }
            p.onGround = d.onGround;
            p.sprinting = d.sprinting;
            p.collidedHorizontally = d.wallCollision;
            if (d.inWater != null) p.inWater = d.inWater;
        }
        res.nanos = System.nanoTime() - t0;
        return res;
    }

    private static String b(boolean v) {
        return v ? "1" : "0";
    }

    private static int effect(SaveFile.Row row, String id, int legacy) {
        if (row.effects != null && row.effects.get(id) != null) return row.effects.get(id);
        return legacy;
    }

    private static void applyResume(FastPlayer p, SaveFile.Resume r) {
        p.onGround = r.onGround;
        p.collidedHorizontally = r.wall;
        p.sprinting = r.sprinting;
        p.jumpTicks = r.jumpCooldown;
        p.inWeb = r.stuck != null;
        p.jumpMovementFactor = r.airSprintFactor != null ? r.airSprintFactor : (r.sprinting ? 0.026F : 0.02F);
        boolean sneak = r.heldLastTick != null && r.heldLastTick.contains("SNEAK");
        float fwd = (r.heldLastTick != null && r.heldLastTick.contains("W") ? 1.0F : 0.0F)
                - (r.heldLastTick != null && r.heldLastTick.contains("S") ? 1.0F : 0.0F);
        if (sneak) fwd *= 0.3F;
        p.prevSneak = sneak;
        p.prevMoveForward = fwd;
        p.sprintToggleTimer = r.sprintWindow;
        p.sprintingTicksLeft = r.sprintTicksLeft;
    }

    static void report(Result r) {
        for (String l : r.lines) System.out.println(l);
        System.out.println(String.format(Locale.ROOT,
                "ticks %d, byte-exact %d, within 1e-9 %d, first divergence %d, %.1f us per tick",
                r.ticks, r.exact, r.close, r.firstDiverge, r.nanos / 1000.0 / Math.max(1, r.ticks)));
    }
}
