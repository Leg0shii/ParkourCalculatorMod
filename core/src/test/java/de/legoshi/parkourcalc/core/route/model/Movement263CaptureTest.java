package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.McVersion;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import org.junit.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class Movement263CaptureTest {

    private static final double CLOSE = 1.0e-9;
    private static final double HALF = 0.3F;

    private enum Need {
        NOTHING, FLOOR, WALL, UNKNOWN
    }

    private static final class Tally {
        int judged;
        int exact;
        int close;
        int wrong;
        final List<String> lines = new ArrayList<String>();

        void add(double error, String flags, int tick) {
            judged++;
            if (error == 0.0D && flags.isEmpty()) {
                exact++;
                return;
            }
            if (error < CLOSE && flags.isEmpty()) {
                close++;
            } else {
                wrong++;
            }
            lines.add(String.format(Locale.ROOT, "tick %d off by %.3g%s", tick, error, flags));
        }

        String describe() {
            return "judged " + judged + ", exact " + exact + ", under 1e-9 " + close + ", wrong " + wrong;
        }
    }

    private static final class Report {
        final Tally free = new Tally();
        final Tally floor = new Tally();
        final Tally wall = new Tally();
        int unknown;
        int ticks;
        int refused;
        int corners;

        int exact() {
            return free.exact + floor.exact + wall.exact;
        }

        int judged() {
            return free.judged + floor.judged + wall.judged;
        }
    }

    @Test
    public void everyRecordedTickOfTheNewestVersionsReplaysExactly() throws Exception {
        int captures = 0;
        int corners = 0;
        for (Path path : captures()) {
            SaveFile file = read(path);
            if (file == null || file.debug == null || file.debug.isEmpty() || !McVersion.isYearVersioned(file.mcVersion)) continue;
            captures++;
            for (boolean always : new boolean[] {false, true}) {
                Report r = replay(file, new Movement263(emptyWorld()), always);
                print(path.getFileName() + " " + file.mcVersion + (always ? " put back on the record every tick" : ""), r);
                assertEquals(r.ticks, r.judged());
                assertEquals(r.ticks, r.exact());
                assertEquals(0, r.refused);
                corners += r.corners;
            }
            Report old = replay(file, MovementRules.V1_12_2.movement(emptyWorld()), true);
            print("  the same ticks on the 1.12.2 rules", old);
            assertTrue(old.exact() < old.judged() / 2);
        }
        System.out.println("captures " + captures + ", ticks that slide past the end of the wall they touched " + corners);
        assertTrue(captures > 0);
        assertTrue(corners > 0);
    }

    @Test
    public void theVersionBeforeTheNewSineTableIsNotReplayedByTheseRules() throws Exception {
        for (Path path : captures()) {
            SaveFile file = read(path);
            if (file == null || file.debug == null || file.debug.isEmpty() || !McVersion.atLeast(file.mcVersion, 20, 5)
                    || McVersion.isYearVersioned(file.mcVersion)) {
                continue;
            }
            Report r = replay(file, new Movement263(emptyWorld()), true);
            print(path.getFileName() + " " + file.mcVersion, r);
            assertTrue(r.exact() < r.judged());
        }
    }

    private static Report replay(SaveFile file, Movement189 movement, boolean always) {
        Report out = new Report();
        FastPlayer p = new FastPlayer();
        SaveFile.DebugTick start = file.debug.get(0);
        movement.world(worldOf(start, start, Need.FLOOR));
        movement.reset(p, start.pos[0], start.pos[1], start.pos[2], start.vel[0], start.vel[1], start.vel[2], start.yaw);
        putBack(movement, p, start);
        int count = Math.min(file.rows.size(), file.debug.size() - 1);
        for (int i = 0; i < count; i++) {
            SaveFile.Row row = file.rows.get(i);
            SaveFile.DebugTick before = file.debug.get(i);
            SaveFile.DebugTick after = file.debug.get(i + 1);
            p.yaw = after.yaw;
            p.speed = row.speedAmplifier;
            p.jumpBoost = row.jumpBoostAmplifier;
            p.slowness = row.slownessAmplifier;
            Need need = needOf(before, after);
            FastWorld world = worldOf(before, after, need);
            if (i > 0 && need == Need.FLOOR && corner(world, file.debug.get(i - 1), before, after)) out.corners++;
            movement.world(world);
            movement.tick(p, keysOf(row));
            out.ticks++;
            if (Movement263.refused(p)) out.refused++;
            if (need == Need.UNKNOWN || row.teleport) {
                out.unknown++;
                putBack(movement, p, after);
                continue;
            }
            double error = error(p, after);
            String flags = flags(movement, p, after);
            (need == Need.NOTHING ? out.free : need == Need.FLOOR ? out.floor : out.wall).add(error, flags, i + 1);
            if (always || error != 0.0D || !flags.isEmpty()) putBack(movement, p, after);
        }
        return out;
    }

    private static String flags(Movement189 movement, FastPlayer p, SaveFile.DebugTick d) {
        boolean newest = movement instanceof Movement263;
        float scale = newest ? 1.0F : 0.98F;
        return (p.onGround == d.onGround ? "" : " ground") + (p.sprinting == d.sprinting ? "" : " sprint")
                + (p.sneaking == d.sneaking ? "" : " sneak") + (p.collidedHorizontally == d.wallCollision ? "" : " wall")
                + (!newest || Movement263.softWall(p) == d.softCollision ? "" : " soft")
                + (p.moveForward * scale == d.moveForward ? "" : " forward")
                + (p.moveStrafe * scale == d.moveStrafe ? "" : " strafe");
    }

    private static int keysOf(SaveFile.Row row) {
        if (row.teleport || row.keys == null) return 0;
        return (row.keys.contains("W") ? FastMovement.W : 0) | (row.keys.contains("S") ? FastMovement.S : 0)
                | (row.keys.contains("A") ? FastMovement.A : 0) | (row.keys.contains("D") ? FastMovement.D : 0)
                | (row.keys.contains("JUMP") ? FastMovement.JUMP : 0) | (row.keys.contains("SNEAK") ? FastMovement.SNEAK : 0)
                | (row.keys.contains("SPRINT") ? FastMovement.SPRINT : 0);
    }

    private static Need needOf(SaveFile.DebugTick before, SaveFile.DebugTick after) {
        if (before.onGround && after.onGround && before.pos[1] != after.pos[1]) return Need.UNKNOWN;
        if (after.wallCollision) {
            boolean x = after.vel[0] == 0.0D && !Double.isNaN(face(before, after, 0));
            boolean z = after.vel[2] == 0.0D && !Double.isNaN(face(before, after, 2));
            return x || z ? Need.WALL : Need.UNKNOWN;
        }
        return before.onGround || after.onGround ? Need.FLOOR : Need.NOTHING;
    }

    private static int side(SaveFile.DebugTick before, SaveFile.DebugTick after, int axis) {
        double yaw = Math.toRadians(after.yaw);
        double push = axis == 0 ? after.moveStrafe * Math.cos(yaw) - after.moveForward * Math.sin(yaw)
                : after.moveForward * Math.cos(yaw) + after.moveStrafe * Math.sin(yaw);
        return before.vel[axis] + 0.1D * push > 0.0D ? 1 : -1;
    }

    private static double face(SaveFile.DebugTick before, SaveFile.DebugTick after, int axis) {
        double at = after.pos[axis] + side(before, after, axis) * HALF;
        double grid = Math.rint(at * 16.0D) / 16.0D;
        return Math.abs(at - grid) < CLOSE ? grid : Double.NaN;
    }

    private static FastWorld emptyWorld() {
        return new FastWorld(0, 0, 0, 0, 0, 0);
    }

    private static FastWorld worldOf(SaveFile.DebugTick before, SaveFile.DebugTick after, Need need) {
        if (need == Need.NOTHING || need == Need.UNKNOWN) return emptyWorld();
        SaveFile.DebugTick stands = after.onGround ? after : before;
        if (!after.onGround && after.pos[1] < before.pos[1]) return emptyWorld();
        double y = stands.pos[1];
        int bx = (int) Math.floor(stands.pos[0]);
        int by = (int) Math.ceil(y) - 1;
        int bz = (int) Math.floor(stands.pos[2]);
        FastWorld world = new FastWorld(bx - 3, by - 2, bz - 3, bx + 3, by + 4, bz + 3);
        BlockKind floor = stone(new double[] {0.0D, 0.0D, 0.0D, 1.0D, y - by, 1.0D});
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                world.set(bx + dx, by, bz + dz, floor);
            }
        }
        if (need == Need.WALL) {
            for (int axis = 0; axis <= 2; axis += 2) {
                double face = face(before, after, axis);
                if (after.vel[axis] == 0.0D && !Double.isNaN(face)) wall(world, axis, side(before, after, axis), face, bx, by, bz);
            }
        }
        return world;
    }

    private static boolean corner(FastWorld world, SaveFile.DebugTick earlier, SaveFile.DebugTick before, SaveFile.DebugTick after) {
        if (!before.wallCollision || !before.onGround || !after.onGround) return false;
        boolean placed = false;
        for (int axis = 0; axis <= 2; axis += 2) {
            int other = 2 - axis;
            double face = face(earlier, before, axis);
            int side = side(earlier, before, axis);
            if (before.vel[axis] != 0.0D || Double.isNaN(face) || !((after.pos[axis] - before.pos[axis]) * side > 0.0D)) continue;
            int cell = side > 0 ? (int) Math.floor(face) : (int) Math.ceil(face) - 1;
            for (int at = low(before, other); at <= high(before, other); at++) {
                if (at >= low(after, other) && at <= high(after, other)) continue;
                for (int up = 0; up < 3; up++) {
                    int y = (int) Math.ceil(before.pos[1]) + up;
                    world.set(axis == 0 ? cell : at, y, axis == 0 ? at : cell, stone(plate(axis, side, face - cell)));
                }
                placed = true;
            }
        }
        return placed;
    }

    private static int low(SaveFile.DebugTick d, int axis) {
        return (int) Math.floor(d.pos[axis] - HALF);
    }

    private static int high(SaveFile.DebugTick d, int axis) {
        return (int) Math.floor(d.pos[axis] + HALF);
    }

    private static double[] plate(int axis, int side, double at) {
        double[] box = {0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D};
        box[side > 0 ? axis : axis + 3] = at;
        return box;
    }

    private static void wall(FastWorld world, int axis, int side, double face, int bx, int by, int bz) {
        int cell = side > 0 ? (int) Math.floor(face) : (int) Math.ceil(face) - 1;
        BlockKind kind = stone(plate(axis, side, face - cell));
        for (int along = -3; along <= 3; along++) {
            for (int up = 1; up <= 4; up++) {
                world.set(axis == 0 ? cell : bx + along, by + up, axis == 0 ? bz + along : cell, kind);
            }
        }
    }

    private static BlockKind stone(double[] box) {
        return Movement263.kind("minecraft:stone", 0, 0.6F, box, false);
    }

    private static void putBack(Movement189 movement, FastPlayer p, SaveFile.DebugTick d) {
        movement.setPosition(p, d.pos[0], d.pos[1], d.pos[2]);
        p.motionX = d.vel[0];
        p.motionY = d.vel[1];
        p.motionZ = d.vel[2];
        p.onGround = d.onGround;
        p.sprinting = d.sprinting;
        p.collidedHorizontally = d.wallCollision;
        if (movement instanceof Movement263) p.medium = d.softCollision ? Movement263.MEDIUM_SOFT_WALL : 0;
    }

    private static double error(FastPlayer p, SaveFile.DebugTick d) {
        double pos = Math.max(Math.abs(p.posX - d.pos[0]), Math.max(Math.abs(p.posY - d.pos[1]), Math.abs(p.posZ - d.pos[2])));
        double vel = Math.max(Math.abs(p.motionX - d.vel[0]), Math.max(Math.abs(p.motionY - d.vel[1]), Math.abs(p.motionZ - d.vel[2])));
        return Math.max(pos, vel);
    }

    private static void print(String name, Report r) {
        System.out.println(name + ": ticks " + r.ticks + " | free flight " + r.free.describe() + " | inferred floor "
                + r.floor.describe() + " | inferred wall " + r.wall.describe() + " | not judged " + r.unknown);
        List<String> lines = new ArrayList<String>(r.free.lines);
        lines.addAll(r.floor.lines);
        lines.addAll(r.wall.lines);
        for (int i = 0; i < Math.min(5, lines.size()); i++) System.out.println("    " + lines.get(i));
    }

    private static List<Path> captures() throws IOException, URISyntaxException {
        Path root = Paths.get(Movement263CaptureTest.class.getResource("/captures").toURI()).getParent();
        List<Path> out = new ArrayList<Path>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(p -> p.toString().endsWith(".json")).forEach(out::add);
        }
        Collections.sort(out);
        return out;
    }

    private static SaveFile read(Path path) throws IOException {
        String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        return text.contains("\"debug\"") && !text.contains("\"mcVersion\":\"1.8") ? SaveIO.parseSafe(text) : null;
    }
}
