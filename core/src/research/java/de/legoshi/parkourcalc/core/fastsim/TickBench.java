package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import org.junit.Assume;
import org.junit.Test;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class TickBench {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private FastWorld world;
    private FastPlayer[] seeds;
    private int[] keys;
    private float[] yaws;
    private int[] speeds;
    private int[] boosts;
    private int[] slows;

    @Test
    public void run() throws IOException {
        String tasPath = System.getProperty("pkc.parity.tas");
        String worldPath = System.getProperty("pkc.parity.world");
        Assume.assumeTrue("set -Dpkc.parity.tas and -Dpkc.parity.world", tasPath != null && worldPath != null);
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        world = FastParityRun.loadWorld(Paths.get(worldPath));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.parity.overrides"));
        int overrideTick = Integer.getInteger("pkc.tick.overrideTick", 1);
        if (!overrides.isEmpty()) FastParityRun.applyOverrides(world, overrides, overrideTick);
        record(tas);
        String mode = System.getProperty("pkc.tick.mode", "diff,speed");
        if (mode.contains("diff")) {
            long cases = Long.getLong("pkc.tick.cases", 400000L);
            differential(cases, Long.getLong("pkc.tick.seed", 1L));
        }
        if (mode.contains("speed")) {
            long ticks = Long.getLong("pkc.tick.ticks", 4000000L);
            int rounds = Integer.getInteger("pkc.tick.rounds", 3);
            speedNew(ticks / 2);
            speedRef(ticks / 2);
            for (int r = 0; r < rounds; r++) {
                double a = speedRef(ticks);
                double b = speedNew(ticks);
                System.out.println(String.format(Locale.ROOT, "SPEED round %d ref %.1f ns/tick new %.1f ns/tick factor %.2f sum %d %d",
                        r, a, b, a / b, sumRef, sumNew));
            }
        }
        if (mode.contains("jfr")) {
            long ticks = Long.getLong("pkc.tick.ticks", 4000000L);
            for (int r = 0; r < 6; r++) {
                System.out.println(String.format(Locale.ROOT, "JFRLOOP %.1f ns/tick", speedNew(ticks)));
            }
        }
    }

    private void record(SaveFile tas) {
        Movement189Ref model = new Movement189Ref(world);
        FastPlayer p = new FastPlayer();
        double[] sp = tas.start.pos;
        double[] sv = tas.start.vel;
        model.reset(p, sp[0], sp[1], sp[2], sv[0], sv[1], sv[2], tas.start.yaw);
        int n = tas.rows.size();
        List<FastPlayer> states = new ArrayList<FastPlayer>();
        keys = new int[n];
        yaws = new float[n];
        speeds = new int[n];
        boosts = new int[n];
        slows = new int[n];
        for (int i = 0; i < n; i++) {
            SaveFile.Row row = tas.rows.get(i);
            int k = FastParityRun.keysOf(row);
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
                k = 0;
            } else if (row.yaw != null) {
                if (row.yawLocked) p.yaw = row.yaw;
                else p.yaw += row.yaw;
            }
            p.speed = effect(row, "speed", row.speedAmplifier);
            p.jumpBoost = effect(row, "jump_boost", row.jumpBoostAmplifier);
            p.slowness = effect(row, "slowness", row.slownessAmplifier);
            keys[i] = k;
            yaws[i] = p.yaw;
            speeds[i] = p.speed;
            boosts[i] = p.jumpBoost;
            slows[i] = p.slowness;
            states.add(p.copy());
            model.tick(p, k);
            if (tas.debug != null && i + 1 < tas.debug.size()) {
                SaveFile.DebugTick d = tas.debug.get(i + 1);
                boolean same = p.posX == d.pos[0] && p.posY == d.pos[1] && p.posZ == d.pos[2];
                if (!same) {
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
            }
        }
        seeds = states.toArray(new FastPlayer[0]);
        int ground = 0, water = 0, ladder = 0, wall = 0;
        for (FastPlayer s : seeds) {
            if (s.onGround) ground++;
            if (s.inWater) water++;
            if ((s.medium & Movement189.MEDIUM_LADDER) != 0) ladder++;
            if (s.collidedHorizontally) wall++;
        }
        System.out.println("seeds " + seeds.length + " ground " + ground + " water " + water + " ladder " + ladder + " wall " + wall);
    }

    private static int effect(SaveFile.Row row, String id, int legacy) {
        if (row.effects != null && row.effects.get(id) != null) return row.effects.get(id);
        return legacy;
    }

    private static final int[] COMBOS = {0, 1, 1 | 64, 1 | 4, 1 | 8, 1 | 4 | 64, 1 | 8 | 64, 2, 4, 8, 2 | 4, 2 | 8, 1 | 32, 32, 1 | 4 | 32, 1 | 2, 4 | 8};

    private void differential(long cases, long seed) {
        FastWorld world = this.world.copy();
        Movement189Ref ref = new Movement189Ref(world);
        Movement189 fresh = new Movement189(world);
        Random rnd = new Random(seed);
        int sprinkle = Integer.getInteger("pkc.tick.sprinkle", 0);
        BlockKind[] kinds = {
                BlockKind.EMPTY,
                BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1}),
                BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1}),
                BlockKind.of("minecraft:ice", 0, 0.98F, new double[] {0, 0, 0, 1, 1, 1}),
                BlockKind.of("minecraft:slime", 0, 0.8F, new double[] {0, 0, 0, 1, 1, 1}),
                BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[] {0, 0, 0, 1, 0.875, 1}),
                BlockKind.of("minecraft:web", 0, 0.6F, new double[0]),
                BlockKind.of("minecraft:lava", 0, 0.6F, new double[0]),
                BlockKind.of("minecraft:water", 0, 0.6F, new double[0]),
                BlockKind.of("minecraft:flowing_water", 3, 0.6F, new double[0]),
                BlockKind.of("minecraft:ladder", 2, 0.6F, new double[] {0, 0, 0.875, 1, 1, 1}),
                BlockKind.of("minecraft:fence", 0, 0.6F, new double[] {0.375, 0, 0.375, 0.625, 1.5, 0.625}),
                BlockKind.of("minecraft:stone_stairs", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1, 0.5, 0.5, 0, 1, 1, 1}),
        };
        long sets = 0;
        FastPlayer a = new FastPlayer();
        FastPlayer b = new FastPlayer();
        long ticks = 0;
        long mismatches = 0;
        long ground = 0, water = 0, ladder = 0, wall = 0, web = 0, lava = 0, sneakEdge = 0, soul = 0;
        for (long c = 0; c < cases; c++) {
            FastPlayer s = seeds[rnd.nextInt(seeds.length)];
            if (sprinkle > 0 && c % sprinkle == 0) {
                for (int n = 0; n < 3; n++) {
                    int bx = (int) Math.floor(s.posX) + rnd.nextInt(5) - 2;
                    int by = (int) Math.floor(s.posY) + rnd.nextInt(5) - 2;
                    int bz = (int) Math.floor(s.posZ) + rnd.nextInt(5) - 2;
                    world.set(bx, by, bz, kinds[rnd.nextInt(kinds.length)]);
                    sets++;
                }
            }
            a.copyFrom(s);
            int kind = rnd.nextInt(10);
            if (kind >= 3) {
                double spread = kind < 6 ? 0.05D : (kind < 9 ? 0.6D : 3.0D);
                double x = a.posX + (rnd.nextDouble() - 0.5D) * 2.0D * spread;
                double y = a.posY + (kind < 6 ? 0.0D : (rnd.nextDouble() - 0.3D) * spread);
                double z = a.posZ + (rnd.nextDouble() - 0.5D) * 2.0D * spread;
                ref.setPosition(a, x, y, z);
                if (kind >= 6) {
                    a.motionX += (rnd.nextDouble() - 0.5D) * 0.6D;
                    a.motionZ += (rnd.nextDouble() - 0.5D) * 0.6D;
                    a.motionY += (rnd.nextDouble() - 0.5D) * 0.8D;
                    if (rnd.nextInt(4) == 0) a.onGround = !a.onGround;
                    if (rnd.nextInt(8) == 0) a.sprinting = !a.sprinting;
                    if (rnd.nextInt(8) == 0) a.collidedHorizontally = !a.collidedHorizontally;
                    if (rnd.nextInt(16) == 0) a.inWeb = !a.inWeb;
                    if (rnd.nextInt(16) == 0) a.inWater = !a.inWater;
                    if (rnd.nextInt(8) == 0) a.jumpBoost = rnd.nextInt(4);
                    if (rnd.nextInt(8) == 0) a.speed = rnd.nextInt(4);
                    if (rnd.nextInt(16) == 0) a.slowness = rnd.nextInt(3);
                }
            }
            a.yaw = rnd.nextInt(3) == 0 ? a.yaw : (rnd.nextFloat() - 0.5F) * 720.0F;
            b.copyFrom(a);
            int len = 1 + rnd.nextInt(40);
            int k = COMBOS[rnd.nextInt(COMBOS.length)] | (rnd.nextInt(3) == 0 ? 16 : 0);
            for (int t = 0; t < len; t++) {
                if (rnd.nextInt(4) == 0) {
                    k = COMBOS[rnd.nextInt(COMBOS.length)] | (rnd.nextInt(3) == 0 ? 16 : 0);
                }
                if (rnd.nextInt(3) == 0) {
                    float turn = (rnd.nextFloat() - 0.5F) * (rnd.nextInt(4) == 0 ? 180.0F : 20.0F);
                    a.yaw += turn;
                    b.yaw += turn;
                }
                boolean edge = a.onGround && (k & 32) != 0;
                if (sprinkle > 0 && rnd.nextInt(64) == 0) {
                    int bx = (int) Math.floor(a.posX) + rnd.nextInt(3) - 1;
                    int by = (int) Math.floor(a.posY) + rnd.nextInt(4) - 1;
                    int bz = (int) Math.floor(a.posZ) + rnd.nextInt(3) - 1;
                    world.set(bx, by, bz, kinds[rnd.nextInt(kinds.length)]);
                    sets++;
                }
                ref.tick(a, k);
                fresh.tick(b, k);
                ticks++;
                if (a.onGround) ground++;
                if (a.inWater) water++;
                if ((a.medium & Movement189.MEDIUM_LADDER) != 0) ladder++;
                if ((a.medium & Movement189.MEDIUM_LAVA) != 0) lava++;
                if ((a.medium & Movement189.MEDIUM_SOUL_SAND) != 0) soul++;
                if (a.collidedHorizontally) wall++;
                if (a.inWeb) web++;
                if (edge) sneakEdge++;
                if (!same(a, b)) {
                    mismatches++;
                    if (mismatches <= 5) {
                        System.out.println("MISMATCH case " + c + " tick " + t + " keys " + k + "\n ref " + a.describe() + "\n new " + b.describe());
                    }
                    break;
                }
            }
        }
        System.out.println("DIFF cases " + cases + " ticks " + ticks + " mismatches " + mismatches + " | ground " + ground + " wall " + wall
                + " water " + water + " ladder " + ladder + " lava " + lava + " web " + web + " soulSand " + soul + " sneakOnGround " + sneakEdge + " worldSets " + sets);
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return bits(a.posX) == bits(b.posX) && bits(a.posY) == bits(b.posY) && bits(a.posZ) == bits(b.posZ)
                && bits(a.minX) == bits(b.minX) && bits(a.minY) == bits(b.minY) && bits(a.minZ) == bits(b.minZ)
                && bits(a.maxX) == bits(b.maxX) && bits(a.maxY) == bits(b.maxY) && bits(a.maxZ) == bits(b.maxZ)
                && bits(a.motionX) == bits(b.motionX) && bits(a.motionY) == bits(b.motionY) && bits(a.motionZ) == bits(b.motionZ)
                && Float.floatToRawIntBits(a.yaw) == Float.floatToRawIntBits(b.yaw)
                && a.onGround == b.onGround && a.collidedHorizontally == b.collidedHorizontally
                && a.collidedVertically == b.collidedVertically && a.inWater == b.inWater && a.inWeb == b.inWeb
                && a.sprinting == b.sprinting && a.sneaking == b.sneaking && a.jumpTicks == b.jumpTicks
                && Float.floatToRawIntBits(a.jumpMovementFactor) == Float.floatToRawIntBits(b.jumpMovementFactor)
                && Float.floatToRawIntBits(a.fallDistance) == Float.floatToRawIntBits(b.fallDistance)
                && a.prevSneak == b.prevSneak
                && Float.floatToRawIntBits(a.prevMoveForward) == Float.floatToRawIntBits(b.prevMoveForward)
                && a.sprintToggleTimer == b.sprintToggleTimer && a.sprintingTicksLeft == b.sprintingTicksLeft
                && a.speed == b.speed && a.slowness == b.slowness && a.jumpBoost == b.jumpBoost
                && Float.floatToRawIntBits(a.moveForward) == Float.floatToRawIntBits(b.moveForward)
                && Float.floatToRawIntBits(a.moveStrafe) == Float.floatToRawIntBits(b.moveStrafe)
                && a.medium == b.medium
                && Float.floatToRawIntBits(a.turnCost) == Float.floatToRawIntBits(b.turnCost)
                && Float.floatToRawIntBits(a.turnRate) == Float.floatToRawIntBits(b.turnRate);
    }

    private static long bits(double v) {
        return Double.doubleToRawLongBits(v);
    }

    private long sumRef;
    private long sumNew;

    private static final int RUN = 24;
    private static final boolean HOLD_YAW = Boolean.getBoolean("pkc.tick.holdYaw");

    private double speedRef(long ticks) {
        Movement189Ref model = new Movement189Ref(world);
        FastPlayer p = new FastPlayer();
        long done = 0;
        long sum = 0;
        long t0 = THREADS.getCurrentThreadCpuTime();
        int n = seeds.length;
        int s = 0;
        while (done < ticks) {
            p.copyFrom(seeds[s]);
            int end = Math.min(n, s + RUN);
            for (int t = s; t < end; t++) {
                p.yaw = HOLD_YAW ? yaws[s] : yaws[t];
                p.speed = speeds[t];
                p.jumpBoost = boosts[t];
                p.slowness = slows[t];
                model.tick(p, keys[t]);
            }
            done += end - s;
            sum += Double.doubleToRawLongBits(p.posX) ^ Double.doubleToRawLongBits(p.posY) ^ Double.doubleToRawLongBits(p.motionZ);
            s += 7;
            if (s >= n) s -= n;
        }
        long t1 = THREADS.getCurrentThreadCpuTime();
        sumRef = sum;
        return (t1 - t0) / (double) done;
    }

    private double speedNew(long ticks) {
        Movement189 model = new Movement189(world);
        FastPlayer p = new FastPlayer();
        long done = 0;
        long sum = 0;
        long t0 = THREADS.getCurrentThreadCpuTime();
        int n = seeds.length;
        int s = 0;
        while (done < ticks) {
            p.copyFrom(seeds[s]);
            int end = Math.min(n, s + RUN);
            for (int t = s; t < end; t++) {
                p.yaw = HOLD_YAW ? yaws[s] : yaws[t];
                p.speed = speeds[t];
                p.jumpBoost = boosts[t];
                p.slowness = slows[t];
                model.tick(p, keys[t]);
            }
            done += end - s;
            sum += Double.doubleToRawLongBits(p.posX) ^ Double.doubleToRawLongBits(p.posY) ^ Double.doubleToRawLongBits(p.motionZ);
            s += 7;
            if (s >= n) s -= n;
        }
        long t1 = THREADS.getCurrentThreadCpuTime();
        sumNew = sum;
        return (t1 - t0) / (double) done;
    }
}
