package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteJointProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteJointRows;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;

import java.io.BufferedWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

public final class RouteJointFeed {

    private RouteJointFeed() {
    }

    public static synchronized void write(Path file, FastPlayer from, int[] keys, float[] yaws) throws Exception {
        StringBuilder out = new StringBuilder();
        for (Field f : FastPlayer.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                out.append(f.get(from)).append(' ');
            }
        }
        out.append("| ");
        for (int i = 0; i < keys.length; i++) {
            out.append(keys[i]).append(' ').append(yaws[i]).append(' ');
        }
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            w.write(out.append('\n').toString());
        }
    }

    public static int feed(Path file, FastWorld world, FastPlayer start, List<double[]> spots, RouteGoal goal, RouteJointRows rows) throws Exception {
        List<Field> fields = new ArrayList<Field>();
        for (Field f : FastPlayer.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                fields.add(f);
            }
        }
        int[] fed = new int[1];
        try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                int bar = line.indexOf('|');
                String[] told = line.substring(0, bar).trim().split(" ");
                FastPlayer p = new FastPlayer();
                for (int i = 0; i < told.length; i++) {
                    Field f = fields.get(i);
                    Class<?> kind = f.getType();
                    f.set(p, kind == double.class ? (Object) Double.valueOf(told[i]) : kind == float.class ? (Object) Float.valueOf(told[i]) : kind == int.class ? (Object) Integer.valueOf(told[i]) : (Object) Boolean.valueOf(told[i]));
                }
                String[] pressed = line.substring(bar + 2).trim().split(" ");
                int[] keys = new int[pressed.length / 2];
                float[] yaws = new float[keys.length];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = Integer.parseInt(pressed[2 * i]);
                    yaws[i] = Float.parseFloat(pressed[2 * i + 1]);
                }
                if (near(world, p, keys, yaws, spots)) {
                    p.speed = 0;
                    p.slowness = 0;
                    p.jumpBoost = 0;
                    int n = arrives(world, RouteJointProbe.worlds(rows), p, keys, yaws, goal);
                    rows.beside(p, n < 0 ? keys : Arrays.copyOf(keys, n), n < 0 ? yaws : Arrays.copyOf(yaws, n), n >= 0);
                    fed[0]++;
                }
            }
        }
        return fed[0];
    }

    static int arrives(FastWorld world, FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, RouteGoal goal) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            if (RouteJointProbe.arrives(goal, p)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static boolean near(FastWorld world, FastPlayer from, int[] keys, float[] yaws, List<double[]> spots) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        movement.world(world);
        int hits = 0;
        boolean was = true;
        for (int i = 0; i < keys.length && hits < 2; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            if (p.onGround && !was) {
                for (double[] s : spots) {
                    if (Math.abs(p.posY - s[1]) < 1.0e-6 && Math.hypot(p.posX - s[0], p.posZ - s[2]) < 2.5) {
                        hits++;
                        break;
                    }
                }
            }
            was = p.onGround;
        }
        return hits >= 2;
    }

    public static List<double[]> spots(FastWorld world, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        movement.world(world);
        List<double[]> out = new ArrayList<double[]>();
        boolean was = false;
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.tick(p, keys[i]);
            if (p.onGround && !was) {
                out.add(new double[]{p.posX, p.posY, p.posZ});
            }
            was = p.onGround;
        }
        return out;
    }
}
