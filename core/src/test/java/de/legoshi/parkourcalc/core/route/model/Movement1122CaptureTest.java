package de.legoshi.parkourcalc.core.route.model;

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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Movement1122CaptureTest {

    private static final String VERSION = "1.12.2";
    private static final double CLOSE = 1.0e-9;
    private static final double[] SLIME_BOX = {0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D};

    private enum Ground {
        NONE, INFERRED, UNKNOWN
    }

    private static final class Tally {
        int judged;
        int exact;
        int close;
        int wrong;
        final List<String> lines = new ArrayList<String>();

        void add(double error, boolean flags, String line) {
            judged++;
            if (error == 0.0D && flags) {
                exact++;
                return;
            }
            if (error < CLOSE && flags) {
                close++;
            } else {
                wrong++;
            }
            lines.add(line);
        }

        String describe() {
            return "judged " + judged + ", exact " + exact + ", under 1e-9 " + close + ", wrong " + wrong;
        }
    }

    private static final class Report {
        final Tally free = new Tally();
        final Tally ground = new Tally();
        int unknown;
        int ticks;
    }

    @Test
    public void everyRecordedTickThatNeedsNoWorldReplaysExactly() throws Exception {
        int captures = 0;
        Report all = new Report();
        for (Path path : captures()) {
            SaveFile file = read(path);
            if (file == null || !VERSION.equals(file.mcVersion) || file.debug == null || file.debug.isEmpty()) continue;
            captures++;
            Report one = replay(file, MovementRules.V1_12_2.movement(floor(0.0D, 0.0D, 0.0D, false)), false);
            print(path.getFileName().toString(), one);
            assertEquals(one.free.lines.toString(), one.free.judged, one.free.exact);
            assertEquals(one.ground.lines.toString(), 0, one.ground.wrong);
            Report forced = replay(file, MovementRules.V1_12_2.movement(floor(0.0D, 0.0D, 0.0D, false)), true);
            print("  put back on the record every tick", forced);
            assertEquals(forced.free.lines.toString(), 0, forced.free.wrong);
            assertEquals(forced.ground.lines.toString(), 0, forced.ground.wrong);
            Report old = replay(file, new Movement189(floor(0.0D, 0.0D, 0.0D, false)), false);
            print("  the same ticks on the 1.8.9 rules", old);
            assertTrue(old.free.wrong > 0);
            all.ticks += one.ticks;
            all.unknown += one.unknown;
        }
        System.out.println("captures " + captures + ", ticks " + all.ticks + ", not judged " + all.unknown);
        assertTrue(captures > 0);
        assertFalse(all.ticks == all.unknown);
    }

    private static Report replay(SaveFile file, Movement189 movement, boolean always) {
        Report out = new Report();
        FastPlayer p = new FastPlayer();
        SaveFile.DebugTick start = file.debug.get(0);
        movement.world(floor(start.pos[0], start.pos[1], start.pos[2], false));
        movement.reset(p, start.pos[0], start.pos[1], start.pos[2], start.vel[0], start.vel[1], start.vel[2], file.start.yaw);
        putBack(movement, p, start);
        int count = Math.min(file.rows.size(), file.debug.size() - 1);
        for (int i = 0; i < count; i++) {
            SaveFile.Row row = file.rows.get(i);
            SaveFile.DebugTick before = file.debug.get(i);
            SaveFile.DebugTick after = file.debug.get(i + 1);
            if (row.yaw != null) p.yaw = row.yawLocked ? row.yaw : p.yaw + row.yaw;
            p.speed = row.speedAmplifier;
            p.jumpBoost = row.jumpBoostAmplifier;
            p.slowness = row.slownessAmplifier;
            Ground ground = groundOf(before, after);
            movement.world(worldOf(before, after, ground));
            movement.tick(p, keysOf(row));
            out.ticks++;
            if (ground == Ground.UNKNOWN || row.teleport) {
                out.unknown++;
                putBack(movement, p, after);
                continue;
            }
            double error = error(p, after);
            boolean flags = p.onGround == after.onGround && p.sprinting == after.sprinting
                    && p.sneaking == after.sneaking && p.collidedHorizontally == after.wallCollision
                    && p.moveForward * 0.98F == after.moveForward && p.moveStrafe * 0.98F == after.moveStrafe
                    && p.yaw == after.yaw;
            (ground == Ground.NONE ? out.free : out.ground).add(error, flags,
                    String.format(Locale.ROOT, "tick %d off by %.3g, flags %s", i + 1, error, flags));
            if (always || error != 0.0D || !flags) putBack(movement, p, after);
        }
        return out;
    }

    private static int keysOf(SaveFile.Row row) {
        if (row.teleport || row.keys == null) return 0;
        return (row.keys.contains("W") ? FastMovement.W : 0) | (row.keys.contains("S") ? FastMovement.S : 0)
                | (row.keys.contains("A") ? FastMovement.A : 0) | (row.keys.contains("D") ? FastMovement.D : 0)
                | (row.keys.contains("JUMP") ? FastMovement.JUMP : 0) | (row.keys.contains("SNEAK") ? FastMovement.SNEAK : 0)
                | (row.keys.contains("SPRINT") ? FastMovement.SPRINT : 0);
    }

    private static Ground groundOf(SaveFile.DebugTick before, SaveFile.DebugTick after) {
        if (before.wallCollision || after.wallCollision || before.softCollision || after.softCollision) return Ground.UNKNOWN;
        if (before.onGround && after.onGround && before.pos[1] != after.pos[1]) return Ground.UNKNOWN;
        return before.onGround || after.onGround ? Ground.INFERRED : Ground.NONE;
    }

    private static FastWorld worldOf(SaveFile.DebugTick before, SaveFile.DebugTick after, Ground ground) {
        if (ground != Ground.INFERRED) return new FastWorld(0, 0, 0, 0, 0, 0);
        SaveFile.DebugTick stands = after.onGround ? after : before;
        return floor(stands.pos[0], stands.pos[1], stands.pos[2], after.onGround ? after.vel[1] > 0.0D : before.vel[1] > 0.0D);
    }

    private static FastWorld floor(double x, double y, double z, boolean slime) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.ceil(y) - 1;
        int bz = (int) Math.floor(z);
        FastWorld world = new FastWorld(bx - 3, by - 2, bz - 3, bx + 3, by + 4, bz + 3);
        BlockKind kind = slime ? BlockKind.of("minecraft:slime", 0, 0.8F, SLIME_BOX)
                : BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0.0D, 0.0D, 0.0D, 1.0D, y - by, 1.0D});
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                world.set(bx + dx, by, bz + dz, kind);
            }
        }
        return world;
    }

    private static void putBack(Movement189 movement, FastPlayer p, SaveFile.DebugTick d) {
        movement.setPosition(p, d.pos[0], d.pos[1], d.pos[2]);
        p.motionX = d.vel[0];
        p.motionY = d.vel[1];
        p.motionZ = d.vel[2];
        p.onGround = d.onGround;
        p.sprinting = d.sprinting;
        p.collidedHorizontally = d.wallCollision;
        p.yaw = d.yaw;
    }

    private static double error(FastPlayer p, SaveFile.DebugTick d) {
        double pos = Math.max(Math.abs(p.posX - d.pos[0]), Math.max(Math.abs(p.posY - d.pos[1]), Math.abs(p.posZ - d.pos[2])));
        double vel = Math.max(Math.abs(p.motionX - d.vel[0]), Math.max(Math.abs(p.motionY - d.vel[1]), Math.abs(p.motionZ - d.vel[2])));
        return Math.max(pos, vel);
    }

    private static void print(String name, Report r) {
        System.out.println(name + ": ticks " + r.ticks + " | free flight " + r.free.describe() + " | inferred floor "
                + r.ground.describe() + " | not judged " + r.unknown);
        for (String line : r.free.lines) System.out.println("    free " + line);
        for (String line : r.ground.lines) System.out.println("    floor " + line);
    }

    private static List<Path> captures() throws IOException, URISyntaxException {
        Path root = Paths.get(Movement1122CaptureTest.class.getResource("/captures").toURI()).getParent();
        List<Path> out = new ArrayList<Path>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(p -> p.toString().endsWith(".json")).forEach(out::add);
        }
        Collections.sort(out);
        return out;
    }

    private static SaveFile read(Path path) throws IOException {
        String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        return text.contains(VERSION) ? SaveIO.parseSafe(text) : null;
    }
}
