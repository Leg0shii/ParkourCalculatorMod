package de.legoshi.parkourcalc.core.fastsim;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactAttackWitness {

    String label = "";
    FastWorld[] times;
    FastWorld shut;
    List<ExactWorldsModes.Press> presses;
    List<int[]> hands = java.util.Collections.emptyList();
    FastPlayer start;
    int[] keys;
    float[] yaws;
    double minX;
    double maxX;
    double minZ;
    double maxZ;
    double y;

    ExactAttackWitness copy() {
        ExactAttackWitness w = new ExactAttackWitness();
        w.label = label;
        w.times = times.clone();
        w.shut = shut;
        w.presses = presses;
        w.hands = hands;
        w.start = start.copy();
        w.keys = keys.clone();
        w.yaws = yaws.clone();
        w.minX = minX;
        w.maxX = maxX;
        w.minZ = minZ;
        w.maxZ = maxZ;
        w.y = y;
        return w;
    }

    ExactCase problem() {
        if (presses != null) return new ExactCase(null, shut, start, goal(), ticks(), true, new ExactWorldsModes(null, shut, presses, hands, ticks()));
        return new ExactCase(times.length == 1 ? null : times, times[0], start, goal(), ticks(), true);
    }

    int ticks() {
        return keys.length;
    }

    FastWorld at(int tick) {
        return times[Math.min(tick, times.length - 1)];
    }

    boolean changing() {
        for (FastWorld w : times) if (w != times[0]) return true;
        return false;
    }

    ProofSearch.Goal goal() {
        return new ProofSearch.Goal(minX, maxX, minZ, maxZ, y, ExactCase.GOAL_TOLERANCE);
    }

    List<FastPlayer> path() {
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        Movement189 model = Movement189.on(times[0]);
        FastPlayer p = start.copy();
        out.add(p.copy());
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            model.world(at(t)).tick(p, keys[t]);
            out.add(p.copy());
        }
        return out;
    }

    boolean lands(FastPlayer p) {
        return p.onGround && Math.abs(p.posY - y) <= 1.0e-6 && p.posX >= minX && p.posX <= maxX && p.posZ >= minZ && p.posZ <= maxZ;
    }

    boolean lands() {
        List<FastPlayer> path = path();
        FastPlayer end = path.get(path.size() - 1);
        return lands(end) && stands(ticks(), end);
    }

    boolean stands(int tick, FastPlayer p) {
        for (double[] b : ProofWalks.boxes(at(tick - 1), p.minX, p.posY - 0.01, p.minZ, p.maxX, p.posY + 0.01, p.maxZ)) if (b[4] == p.posY) return true;
        return false;
    }

    List<String> lines() {
        List<String> out = new ArrayList<String>();
        FastWorld w = times[0];
        out.add("WITNESS " + label);
        out.add("WORLD " + w.minX() + " " + w.minY() + " " + w.minZ() + " " + w.maxX() + " " + w.maxY() + " " + w.maxZ());
        for (int t = 0; t < times.length; t++) {
            if (t > 0 && times[t] == times[t - 1]) continue;
            out.add("TIME " + t);
            w = times[t];
            for (int x = w.minX(); x <= w.maxX(); x++) {
                for (int y = w.minY(); y <= w.maxY(); y++) {
                    for (int z = w.minZ(); z <= w.maxZ(); z++) {
                        BlockKind k = w.at(x, y, z);
                        if (k.has(BlockKind.AIR)) continue;
                        StringBuilder line = new StringBuilder("BLOCK " + x + " " + y + " " + z + " " + k.id + " " + k.meta + " " + k.slipperiness);
                        for (int i = 0; i < k.boxCount * 6; i++) line.append(' ').append(k.boxes[i]);
                        out.add(line.toString());
                    }
                }
            }
        }
        StringBuilder from = new StringBuilder("START");
        for (Field f : fields()) {
            try {
                from.append(' ').append(f.getName()).append('=').append(f.get(start));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        out.add(from.toString());
        for (int t = 0; t < keys.length; t++) out.add("KEYS " + keys[t] + " " + yaws[t]);
        out.add("GOAL " + minX + " " + maxX + " " + minZ + " " + maxZ + " " + y);
        out.add("END");
        return out;
    }

    private static List<Field> fields() {
        List<Field> out = new ArrayList<Field>();
        for (Field f : FastPlayer.class.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) out.add(f);
        return out;
    }

    static List<ExactAttackWitness> read(Path file) throws IOException {
        List<ExactAttackWitness> out = new ArrayList<ExactAttackWitness>();
        ExactAttackWitness now = null;
        int[] size = null;
        List<FastWorld> times = null;
        List<Integer> keys = null;
        List<Float> yaws = null;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] p = line.trim().split(" ");
            if (p[0].equals("WITNESS")) {
                now = new ExactAttackWitness();
                now.label = line.trim().substring(Math.min(line.trim().length(), 8));
                times = new ArrayList<FastWorld>();
                keys = new ArrayList<Integer>();
                yaws = new ArrayList<Float>();
            } else if (p[0].equals("WORLD")) {
                size = new int[6];
                for (int i = 0; i < 6; i++) size[i] = Integer.parseInt(p[i + 1]);
            } else if (p[0].equals("TIME")) {
                int t = Integer.parseInt(p[1]);
                while (times.size() < t) times.add(times.get(times.size() - 1));
                times.add(new FastWorld(size[0], size[1], size[2], size[3], size[4], size[5]));
            } else if (p[0].equals("BLOCK")) {
                double[] boxes = new double[p.length - 7];
                for (int i = 0; i < boxes.length; i++) boxes[i] = Double.parseDouble(p[i + 7]);
                times.get(times.size() - 1).set(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                        BlockKind.of(p[4], Integer.parseInt(p[5]), Float.parseFloat(p[6]), boxes));
            } else if (p[0].equals("START")) {
                now.start = new FastPlayer();
                for (String part : Arrays.asList(p).subList(1, p.length)) put(now.start, part);
            } else if (p[0].equals("KEYS")) {
                keys.add(Integer.parseInt(p[1]));
                yaws.add(Float.parseFloat(p[2]));
            } else if (p[0].equals("GOAL")) {
                now.minX = Double.parseDouble(p[1]);
                now.maxX = Double.parseDouble(p[2]);
                now.minZ = Double.parseDouble(p[3]);
                now.maxZ = Double.parseDouble(p[4]);
                now.y = Double.parseDouble(p[5]);
            } else if (p[0].equals("END")) {
                now.times = times.toArray(new FastWorld[0]);
                now.keys = new int[keys.size()];
                now.yaws = new float[keys.size()];
                for (int i = 0; i < now.keys.length; i++) {
                    now.keys[i] = keys.get(i);
                    now.yaws[i] = yaws.get(i);
                }
                out.add(now);
            }
        }
        return out;
    }

    private static void put(FastPlayer p, String part) {
        int cut = part.indexOf('=');
        String value = part.substring(cut + 1);
        try {
            Field f = FastPlayer.class.getDeclaredField(part.substring(0, cut));
            if (f.getType() == double.class) f.setDouble(p, Double.parseDouble(value));
            else if (f.getType() == float.class) f.setFloat(p, Float.parseFloat(value));
            else if (f.getType() == int.class) f.setInt(p, Integer.parseInt(value));
            else if (f.getType() == boolean.class) f.setBoolean(p, Boolean.parseBoolean(value));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    ExactAttackWitness without(int x, int y, int z) {
        ExactAttackWitness w = copy();
        for (int t = 0; t < times.length; t++) {
            if (t > 0 && times[t] == times[t - 1]) {
                w.times[t] = w.times[t - 1];
                continue;
            }
            w.times[t] = times[t].copy();
            w.times[t].set(x, y, z, BlockKind.EMPTY);
        }
        return w;
    }

    ExactAttackWitness later() {
        if (keys.length < 2) return null;
        ExactAttackWitness w = copy();
        w.start = path().get(1);
        w.keys = Arrays.copyOfRange(keys, 1, keys.length);
        w.yaws = Arrays.copyOfRange(yaws, 1, yaws.length);
        if (times.length > 1) w.times = Arrays.copyOfRange(times, 1, times.length);
        return w;
    }

    ExactAttackWitness still() {
        ExactAttackWitness w = copy();
        w.times = new FastWorld[] {times[0]};
        return w;
    }
}
