package de.legoshi.parkourcalc.core.routesearch;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class RouteCourseFile {

    private static final String ENDING = ".json";
    private static final int MARGIN = 8;
    private static final int CALM_RUNS = 3;

    final FastWorld world;
    final FastPlayer start = new FastPlayer();
    final ConstraintGoal goal;
    final WaveSearch.Goal reach;
    final double[] box;
    final long work;
    final boolean calms;
    final int[] keys;
    final float[] yaws;
    final Map<String, Integer> versions = new TreeMap<String, Integer>();
    final double[] end;

    static List<String> names() {
        File[] files = folder().listFiles();
        List<String> names = new ArrayList<String>();
        if (files != null) {
            for (File file : files) {
                if (file.getName().endsWith(ENDING)) {
                    names.add(file.getName().substring(0, file.getName().length() - ENDING.length()));
                }
            }
        }
        if (names.isEmpty()) {
            throw new IllegalStateException("no courses in " + folder());
        }
        names.sort(null);
        return names;
    }

    static RouteCourseFile named(String name) {
        return new RouteCourseFile(text(name));
    }

    RouteCourseFile on(String version) {
        world.play(MovementRules.forVersion(version));
        return this;
    }

    static String text(String name) {
        try {
            return new String(Files.readAllBytes(new File(folder(), name + ENDING).toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static File folder() {
        URL url = RouteCourseFile.class.getResource("/route");
        if (url == null) {
            throw new IllegalStateException("no folder /route in the test resources");
        }
        try {
            return new File(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(url.toString(), e);
        }
    }

    RouteCourseFile(String text) {
        JsonObject json = new JsonParser().parse(text).getAsJsonObject();
        Map<String, BlockKind> kinds = new HashMap<String, BlockKind>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("kinds").entrySet()) {
            JsonObject kind = e.getValue().getAsJsonObject();
            kinds.put(e.getKey(), BlockKind.of(kind.get("id").getAsString(), kind.get("meta").getAsInt(),
                    kind.get("slipperiness").getAsFloat(), numbers(kind.get("boxes"))));
        }
        JsonObject from = json.getAsJsonObject("start");
        double[] at = numbers(from.get("at"));
        JsonObject to = json.getAsJsonObject("goal");
        box = numbers(to.get("box"));
        double top = to.get("top").getAsDouble();
        world = around(json.getAsJsonArray("blocks"), at, new double[]{box[0], top, box[2]}, new double[]{box[1], top, box[3]});
        for (JsonElement e : json.getAsJsonArray("blocks")) {
            put(e.getAsJsonArray(), kinds);
        }
        Movement189.on(world).setPosition(start, at[0], at[1], at[2]);
        double[] motion = numbers(from.get("motion"));
        start.motionX = motion[0];
        start.motionY = motion[1];
        start.motionZ = motion[2];
        start.yaw = from.get("yaw").getAsFloat();
        start.onGround = from.get("ground").getAsBoolean();
        start.sprinting = from.get("sprinting").getAsBoolean();
        if (start.sprinting) {
            start.sprintingTicksLeft = 600;
            start.prevMoveForward = 1.0F;
            start.moveForward = 1.0F;
            start.jumpMovementFactor = (float) ((double) 0.02F + (double) 0.02F * 0.3D);
        }
        start.collidedHorizontally = from.has("collided") && from.get("collided").getAsBoolean();
        start.medium = from.has("medium") ? from.get("medium").getAsInt() : 0;
        List<Constraint> rows = new ArrayList<Constraint>();
        rows.add(Constraint.range(Constraint.Field.X, box[0], box[1], true, true));
        rows.add(Constraint.range(Constraint.Field.Z, box[2], box[3], true, true));
        rows.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, top));
        goal = new ConstraintGoal(rows, top);
        reach = WaveRoute.reach(goal);
        work = json.get("work").getAsLong();
        calms = json.get("calms").getAsBoolean();
        double[] pressed = json.has("keys") ? numbers(json.get("keys")) : new double[0];
        keys = new int[pressed.length];
        yaws = new float[pressed.length];
        for (int i = 0; i < pressed.length; i++) {
            keys[i] = (int) pressed[i];
            yaws[i] = json.getAsJsonArray("yaws").get(i).getAsFloat();
        }
        if (json.has("versions")) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("versions").entrySet()) {
                versions.put(e.getKey(), e.getValue().getAsInt());
            }
        }
        end = json.has("end") ? numbers(json.get("end")) : null;
    }

    PlanSearch.Result plan() {
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxWork = work;
        return new PlanSearch(world, null, start.copy(), goal, config).run();
    }

    PlanCalm.Result calm(int[] keys, float[] yaws) {
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = Long.MAX_VALUE;
        config.runs = CALM_RUNS;
        return PlanCalm.solve(world, null, start.copy(), keys, yaws, reach, box, config);
    }

    int landsAt(int[] keys, float[] yaws) {
        FastPlayer player = start.copy();
        for (int i = 0; i < keys.length; i++) {
            step(player, keys[i], yaws[i]);
            if (reach.reached(player)) {
                return i + 1;
            }
        }
        return -1;
    }

    double[] endOf(int[] keys, float[] yaws) {
        FastPlayer player = start.copy();
        for (int i = 0; i < keys.length; i++) {
            step(player, keys[i], yaws[i]);
        }
        return new double[]{player.posX, player.posY, player.posZ};
    }

    private void step(FastPlayer player, int pressed, float yaw) {
        player.yaw = yaw;
        Movement189.on(world).tick(player, pressed);
    }

    private void put(JsonArray row, Map<String, BlockKind> kinds) {
        BlockKind kind = kinds.get(row.get(0).getAsString());
        for (int x = row.get(1).getAsInt(); x <= row.get(4).getAsInt(); x++) {
            for (int y = row.get(2).getAsInt(); y <= row.get(5).getAsInt(); y++) {
                for (int z = row.get(3).getAsInt(); z <= row.get(6).getAsInt(); z++) {
                    world.set(x, y, z, kind);
                }
            }
        }
    }

    private static FastWorld around(JsonArray blocks, double[]... points) {
        int[] low = new int[3];
        int[] high = new int[3];
        Arrays.fill(low, Integer.MAX_VALUE);
        Arrays.fill(high, Integer.MIN_VALUE);
        for (double[] point : points) {
            for (int i = 0; i < 3; i++) {
                low[i] = Math.min(low[i], (int) Math.floor(point[i]));
                high[i] = Math.max(high[i], (int) Math.floor(point[i]));
            }
        }
        for (JsonElement e : blocks) {
            for (int i = 0; i < 3; i++) {
                low[i] = Math.min(low[i], e.getAsJsonArray().get(1 + i).getAsInt());
                high[i] = Math.max(high[i], e.getAsJsonArray().get(4 + i).getAsInt());
            }
        }
        return new FastWorld(low[0] - MARGIN, low[1] - MARGIN, low[2] - MARGIN, high[0] + MARGIN, high[1] + MARGIN, high[2] + MARGIN);
    }

    private static double[] numbers(JsonElement list) {
        JsonArray array = list.getAsJsonArray();
        double[] out = new double[array.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsDouble();
        }
        return out;
    }
}
