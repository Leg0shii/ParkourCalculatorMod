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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Movement263WalksTest {

    @Test
    public void randomWalksOfTheRealPlayerReplayToTheLastBit() throws Exception {
        replayAll(MovementRules.V26_3);
    }

    @Test
    public void walksOfTheRealPlayerOf1213ReplayToTheLastBit() throws Exception {
        replayAll(MovementRules.V1_21_3);
    }

    @Test
    public void walksOfTheRealPlayerOf1204ReplayToTheLastBit() throws Exception {
        replayAll(MovementRules.V1_20_4);
    }

    private static void replayAll(MovementRules rules) throws Exception {
        JsonObject file = read(rules.version);
        List<BlockKind> kinds = new ArrayList<BlockKind>();
        for (JsonElement e : file.getAsJsonArray("kinds")) {
            JsonObject k = e.getAsJsonObject();
            kinds.add(Movement263.kind("minecraft:" + k.get("id").getAsString(), k.get("meta").getAsInt(), k.get("slip").getAsFloat(),
                    doubles(k.getAsJsonArray("boxes")), k.get("wet").getAsBoolean()));
        }
        JsonArray walks = file.getAsJsonArray("walks");
        assertTrue(walks.size() >= 40);
        for (int i = 0; i < walks.size(); i++) {
            replay(i, walks.get(i).getAsJsonObject(), kinds, rules);
        }
    }

    private static void replay(int walk, JsonObject json, List<BlockKind> kinds, MovementRules rules) {
        FastWorld world = new FastWorld(-8, -4, -8, 8, 12, 8).play(rules);
        double[] blocks = doubles(json.getAsJsonArray("blocks"));
        for (int i = 0; i < blocks.length; i += 4) {
            world.set((int) blocks[i], (int) blocks[i + 1], (int) blocks[i + 2], kinds.get((int) blocks[i + 3]));
        }
        double[] start = doubles(json.getAsJsonArray("start"));
        double[] path = doubles(json.getAsJsonArray("path"));
        JsonArray keys = json.getAsJsonArray("keys");
        JsonArray yaws = json.getAsJsonArray("yaws");
        Movement189 movement = Movement189.on(world);
        FastPlayer p = new FastPlayer();
        movement.reset(p, start[0], start[1], start[2], start[3], start[4], start[5], (float) start[8]);
        p.onGround = start[6] != 0.0D;
        p.fallDistance = (float) start[7];
        for (int t = 0; t < path.length / 3; t++) {
            p.yaw = yaws.get(t).getAsFloat();
            movement.tick(p, keys.get(t).getAsInt());
            String at = "walk " + walk + " of set " + json.get("set") + " tick " + t;
            assertFalse(at, Movement263.refused(p));
            assertEquals(at + " x", path[3 * t], p.posX, 0.0D);
            assertEquals(at + " y", path[3 * t + 1], p.posY, 0.0D);
            assertEquals(at + " z", path[3 * t + 2], p.posZ, 0.0D);
        }
    }

    private static double[] doubles(JsonArray array) {
        double[] out = new double[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsDouble();
        }
        return out;
    }

    private static JsonObject read(String version) throws IOException {
        Path file = Paths.get("src/test/resources/movement/walks-" + version + ".json");
        Path path = Files.exists(file) ? file : Paths.get("core").resolve(file);
        return new JsonParser().parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
