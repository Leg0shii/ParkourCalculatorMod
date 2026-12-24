package de.legoshi.parkourcalc.core.route.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class Movement1122WalksTest {

    @Test
    public void randomWalksOfTheRealPlayerReplayToTheLastBit() throws Exception {
        replay("mixes", 40);
    }

    @Test
    public void aSprintOfTheRealPlayerDoesNotEndAfterSixHundredTicks() throws Exception {
        replay("sprint", 1);
    }

    @Test
    public void thePistonArmReachesIntoTheCellBehindIt() throws Exception {
        replay("pistons", 2);
    }

    @Test
    public void aChorusFlowerDoesNotPullFallingWaterDown() throws Exception {
        replay("falls", 3);
    }

    private static void replay(String name, int least) throws IOException {
        JsonObject file = read(name);
        List<BlockKind> kinds = new ArrayList<BlockKind>();
        for (JsonElement e : file.getAsJsonArray("kinds")) {
            JsonObject k = e.getAsJsonObject();
            kinds.add(BlockKind.of("minecraft:" + k.get("id").getAsString(), k.get("meta").getAsInt(), k.get("slip").getAsFloat(),
                    doubles(k.getAsJsonArray("boxes"))));
        }
        JsonArray walks = file.getAsJsonArray("walks");
        assertTrue(walks.size() >= least);
        for (int i = 0; i < walks.size(); i++) {
            replay(i, walks.get(i).getAsJsonObject(), kinds);
        }
    }

    private static void replay(int walk, JsonObject json, List<BlockKind> kinds) {
        double[] base = doubles(json.getAsJsonArray("base"));
        int ox = (int) base[0], oy = (int) base[1], oz = (int) base[2];
        FastWorld world = new FastWorld(ox - 8, oy, oz - 8, ox + 8, oy + 16, oz + 8).play(MovementRules.V1_12_2);
        double[] blocks = doubles(json.getAsJsonArray("blocks"));
        for (int i = 0; i < blocks.length; i += 4) {
            world.set((int) blocks[i], (int) blocks[i + 1], (int) blocks[i + 2], kinds.get((int) blocks[i + 3]));
        }
        double[] start = doubles(json.getAsJsonArray("start"));
        double[] path = doubles(json.getAsJsonArray("path"));
        double[] end = doubles(json.getAsJsonArray("end"));
        JsonArray keys = json.getAsJsonArray("keys");
        JsonArray yaws = json.getAsJsonArray("yaws");
        JsonArray flags = json.getAsJsonArray("flags");
        Movement189 movement = Movement189.on(world);
        FastPlayer p = new FastPlayer();
        movement.reset(p, start[0], start[1], start[2], start[3], start[4], start[5], (float) start[8]);
        p.onGround = start[6] != 0.0D;
        p.fallDistance = (float) start[7];
        if (json.has("effects")) {
            JsonArray effects = json.getAsJsonArray("effects");
            p.speed = effects.get(0).getAsInt();
            p.slowness = effects.get(1).getAsInt();
            p.jumpBoost = effects.get(2).getAsInt();
        }
        for (int t = 0; t < path.length / 3; t++) {
            p.yaw = yaws.get(t).getAsFloat();
            movement.tick(p, keys.get(t).getAsInt());
            String at = "walk " + walk + " of set " + json.get("set") + " tick " + t;
            assertEquals(at + " x", path[3 * t], p.posX, 0.0D);
            assertEquals(at + " y", path[3 * t + 1], p.posY, 0.0D);
            assertEquals(at + " z", path[3 * t + 2], p.posZ, 0.0D);
            assertEquals(at + " flags", flags.get(t).getAsInt(), flags(p));
        }
        assertEquals("walk " + walk + " vx", end[0], p.motionX, 0.0D);
        assertEquals("walk " + walk + " vy", end[1], p.motionY, 0.0D);
        assertEquals("walk " + walk + " vz", end[2], p.motionZ, 0.0D);
    }

    private static int flags(FastPlayer p) {
        return (p.onGround ? 1 : 0) | (p.collidedHorizontally ? 2 : 0) | (p.collidedVertically ? 4 : 0) | (p.sprinting ? 8 : 0)
                | (p.lowBox ? 16 : 0) | (p.inWater ? 32 : 0) | (p.inWeb ? 64 : 0);
    }

    private static double[] doubles(JsonArray array) {
        double[] out = new double[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsDouble();
        }
        return out;
    }

    private static JsonObject read(String name) throws IOException {
        Path file = Paths.get("src/test/resources/movement/walks-1.12.2-" + name + ".json");
        Path path = Files.exists(file) ? file : Paths.get("core").resolve(file);
        return new JsonParser().parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
