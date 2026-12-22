package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PathOracleTas {

    public static final class Stretch {
        public FastWorld world;
        public int from;
        public FastPlayer start;
        public int[] keys;
        public float[] yaws;
        public FastPlayer end;
    }

    private static final int[] LENGTHS = {6, 10, 14, 20, 26, 30};

    private PathOracleTas() {
    }

    public static List<Stretch> stretches(SaveFile tas, FastWorld base, List<FastParityRun.OverrideRow> overrides) {
        Movement189 model = new Movement189(base);
        FastPlayer p = new FastPlayer();
        double[] at = tas.start.pos;
        double[] speed = tas.start.vel;
        model.reset(p, at[0], at[1], at[2], speed[0], speed[1], speed[2], tas.start.yaw);
        int ticks = Math.min(tas.rows.size(), tas.debug.size() - 1);
        FastPlayer[] states = new FastPlayer[ticks + 1];
        FastWorld[] worlds = new FastWorld[ticks + 1];
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        boolean[] broken = new boolean[ticks];
        FastWorld world = null;
        String known = null;
        for (int i = 0; i < ticks; i++) {
            String active = active(overrides, i + 1);
            if (!active.equals(known)) {
                world = base.copy();
                FastParityRun.applyOverrides(world, overrides, i + 1);
                known = active;
                model.world(world);
            }
            SaveFile.Row row = tas.rows.get(i);
            SaveFile.DebugTick now = tas.debug.get(i);
            if (now.vel != null) {
                sync(model, p, now);
            }
            states[i] = p.copy();
            worlds[i] = world;
            broken[i] = row.teleport || now.vel == null;
            keys[i] = FastParityRun.keysOf(row);
            if (row.yaw != null) {
                p.yaw = row.yawLocked ? row.yaw : p.yaw + row.yaw;
            }
            yaws[i] = p.yaw;
            model.tick(p, keys[i]);
        }
        states[ticks] = p.copy();
        worlds[ticks] = world;
        List<Stretch> out = new ArrayList<Stretch>();
        for (int end = LENGTHS[0]; end <= ticks; end++) {
            FastPlayer e = states[end];
            if (!e.onGround || states[end - 1].onGround && states[end - 1].posY == e.posY) {
                continue;
            }
            for (int length : LENGTHS) {
                int from = end - length;
                if (from < 0 || !whole(broken, worlds, from, end)) {
                    continue;
                }
                Stretch s = new Stretch();
                s.world = worlds[from];
                s.from = from + 1;
                s.start = states[from].copy();
                s.keys = Arrays.copyOfRange(keys, from, end);
                s.yaws = Arrays.copyOfRange(yaws, from, end);
                s.end = e;
                out.add(s);
            }
        }
        return out;
    }

    private static boolean whole(boolean[] broken, FastWorld[] worlds, int from, int end) {
        for (int i = from; i < end; i++) {
            if (broken[i] || worlds[i] != worlds[from]) {
                return false;
            }
        }
        return true;
    }

    private static String active(List<FastParityRun.OverrideRow> overrides, int tick) {
        StringBuilder out = new StringBuilder();
        for (FastParityRun.OverrideRow r : overrides) {
            out.append(tick >= r.startTick && (r.endTick == 0 || tick <= r.endTick) ? '1' : tick < r.startTick ? '0' : '2');
        }
        return out.toString();
    }

    private static void sync(Movement189 model, FastPlayer p, SaveFile.DebugTick d) {
        model.setPosition(p, d.pos[0], d.pos[1], d.pos[2]);
        p.motionX = d.vel[0];
        p.motionY = d.vel[1];
        p.motionZ = d.vel[2];
        p.onGround = d.onGround;
        p.sprinting = d.sprinting;
        p.collidedHorizontally = d.wallCollision;
        if (d.inWater != null) {
            p.inWater = d.inWater;
        }
    }
}
