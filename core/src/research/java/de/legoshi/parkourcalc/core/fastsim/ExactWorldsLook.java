package de.legoshi.parkourcalc.core.fastsim;

import java.util.Collections;
import java.util.Locale;
import java.util.Random;

public final class ExactWorldsLook {

    private static final int SIDE = 13;
    private static final int MIDDLE = 6;

    private static final boolean EDGES = Boolean.getBoolean("pkc.look.edges");
    private static final double[] OFFS = {1.0e-4, -1.0e-5, -1.0e-4, -5.0e-4, -2.0e-3};
    private static final double CELL = 1.0 / 32.0;
    private static long slanted;
    private static long viewed;
    private static long missed;
    private static long regions;
    private static double shares;
    private static double wides;
    private static long beyond;
    private static long wrong;
    private static long touched;

    private ExactWorldsLook() {
    }

    private static void turned(FastWorld world, ExactWorldsSight sight, int[] button, double[] shape, Random random, double[] place, double feet) {
        double middle = Math.atan2(button[2] + 0.5 - place[2], button[0] + 0.5 - place[0]);
        double[] room = {place[0], place[1], place[2], place[3]};
        double[] view = sight.views(place, room, feet, middle);
        if (view == null) return;
        double most = 0.0;
        for (int tries = 0; tries < 400; tries++) {
            FastPlayer eye = new FastPlayer();
            double sum = 0.0;
            for (int i = 4; i < place.length; i += 2) {
                double part = -Math.log(random.nextDouble() + 1.0e-300);
                if (random.nextBoolean()) part *= 20.0;
                sum += part;
                eye.posX += part * place[i];
                eye.posZ += part * place[i + 1];
            }
            eye.posX /= sum;
            eye.posZ /= sum;
            eye.posY = feet;
            eye.sneaking = random.nextBoolean();
            double tall = eye.sneaking ? 1.54 : 1.62;
            double[] way = new double[3];
            for (int axis = 0; axis < 3; axis++) {
                double part = random.nextInt(3) == 0 ? random.nextBoolean() ? 1.0e-7 : 1.0 - 1.0e-7 : random.nextDouble();
                way[axis] = button[axis] + shape[axis] + part * (shape[axis + 3] - shape[axis]) - (axis == 0 ? eye.posX : axis == 1 ? eye.posY + tall : eye.posZ);
            }
            double yaw = Math.toDegrees(Math.atan2(-way[0], way[2]));
            double pitch = -Math.toDegrees(Math.atan2(way[1], Math.hypot(way[0], way[2])));
            if (!ButtonRay.hits(world, eye, (float) yaw, pitch, button)) continue;
            double off = Math.abs(Math.IEEEremainder(Math.toRadians(yaw) + 0.5 * Math.PI - view[0], 2.0 * Math.PI));
            viewed++;
            most = Math.max(most, off / view[1]);
            if (off <= view[1] + 1.0e-6) continue;
            missed++;
            if (missed < 6) System.out.println(String.format(Locale.ROOT, "MISSED eye %.6f %.6f %.6f yaw %.4f off %.6f of %.6f", eye.posX, eye.posY, eye.posZ, yaw, off, view[1]));
        }
        if (most > 0.0) {
            regions++;
            shares += most;
            wides += Math.toDegrees(view[1]);
        }
    }

    private static void edges(FastWorld world, ExactWorldsSight sight, int[] button, double[] shape, Random random, int number) {
        for (int n = 0; n < 150; n++) {
            double feet = 2.0 + 7.0 * random.nextDouble();
            double x = CELL * Math.floor((2.0 + 9.0 * random.nextDouble()) / CELL);
            double z = CELL * Math.floor((2.0 + 9.0 * random.nextDouble()) / CELL);
            double[][] places = sight.places(x + 1.0e-3, feet, z + 1.0e-3, x + CELL - 1.0e-3, feet, z + CELL - 1.0e-3);
            if (places.length != 1 || places[0].length < 12) continue;
            double[] place = places[0];
            int many = place.length / 2 - 2;
            turned(world, sight, button, shape, random, place, feet);
            for (int i = 0; i < many; i++) {
                int next = (i + 1) % many;
                double alongX = place[4 + 2 * next] - place[4 + 2 * i];
                double alongZ = place[5 + 2 * next] - place[5 + 2 * i];
                double size = Math.hypot(alongX, alongZ);
                if (size < 2.0e-3 || Math.abs(alongX) < 1.0e-6 || Math.abs(alongZ) < 1.0e-6) continue;
                slanted++;
                boolean hit = false;
                for (int tries = 0; tries < 200; tries++) {
                    double off = OFFS[tries % OFFS.length];
                    double share = random.nextDouble();
                    FastPlayer eye = new FastPlayer();
                    eye.posX = place[4 + 2 * i] + share * alongX - off * alongZ / size;
                    eye.posZ = place[5 + 2 * i] + share * alongZ + off * alongX / size;
                    eye.posY = feet;
                    eye.sneaking = random.nextBoolean();
                    if (eye.posX < x || eye.posX > x + CELL || eye.posZ < z || eye.posZ > z + CELL) continue;
                    double tall = eye.sneaking ? 1.54 : 1.62;
                    double[] way = new double[3];
                    for (int axis = 0; axis < 3; axis++) {
                        double part = random.nextInt(3) > 0 ? random.nextBoolean() ? 1.0e-7 : 1.0 - 1.0e-7 : random.nextDouble();
                        way[axis] = button[axis] + shape[axis] + part * (shape[axis + 3] - shape[axis]) - (axis == 0 ? eye.posX : axis == 1 ? eye.posY + tall : eye.posZ);
                    }
                    double yaw = Math.toDegrees(Math.atan2(-way[0], way[2]));
                    double pitch = -Math.toDegrees(Math.atan2(way[1], Math.hypot(way[0], way[2])));
                    boolean reached = ButtonRay.hits(world, eye, (float) yaw, pitch, button);
                    if (off > 0.0) {
                        hit |= reached;
                        continue;
                    }
                    beyond++;
                    if (!reached) continue;
                    wrong++;
                    if (wrong < 6) System.out.println(String.format(Locale.ROOT, "BEYOND world %d eye %.6f %.6f %.6f off %.1e yaw %.4f pitch %.4f", number, eye.posX, feet + tall, eye.posZ, off, yaw, pitch));
                }
                if (hit) touched++;
            }
        }
    }

    private static boolean inside(double[][] places, FastPlayer eye) {
        for (double[] box : places) if (eye.posX >= box[0] && eye.posX <= box[1] && eye.posZ >= box[2] && eye.posZ <= box[3] && within(box, eye)) return true;
        return false;
    }

    private static boolean within(double[] place, FastPlayer eye) {
        for (int d = 0; d < 32 && place.length > 4; d++) {
            double x = Math.cos(d * Math.PI / 16.0);
            double z = Math.sin(d * Math.PI / 16.0);
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 4; i < place.length; i += 2) most = Math.max(most, x * place[i] + z * place[i + 1]);
            if (x * eye.posX + z * eye.posZ > most + 1.0e-9) return false;
        }
        return true;
    }

    public static void main(String[] args) {
        int worlds = Integer.parseInt(args[0]);
        Random random = new Random(Long.getLong("pkc.look.seed", 1L));
        long hidden = 0;
        long seen = 0;
        long hits = 0;
        long rays = 0;
        long faults = 0;
        long blind = 0;
        for (int w = 0; w < worlds; w++) {
            FastWorld world = new FastWorld(0, 0, 0, SIDE - 1, SIDE - 1, SIDE - 1);
            double fill = 0.02 + 0.3 * random.nextDouble();
            for (int x = 0; x < SIDE; x++) {
                for (int y = 0; y < SIDE; y++) {
                    for (int z = 0; z < SIDE; z++) {
                        if (random.nextDouble() < fill) world.set(x, y, z, random.nextInt(4) == 0 ? ProofWalks.SHAPES[random.nextInt(ProofWalks.SHAPES.length)] : ProofWalks.STONE);
                    }
                }
            }
            int meta = 1 + random.nextInt(4);
            int[] button = {MIDDLE, MIDDLE, MIDDLE};
            world.set(MIDDLE, MIDDLE, MIDDLE, BlockKind.of("minecraft:stone_button", meta, 0.6F, new double[0]));
            world.set(MIDDLE + (meta == 1 ? -1 : meta == 2 ? 1 : 0), MIDDLE, MIDDLE + (meta == 3 ? -1 : meta == 4 ? 1 : 0), ProofWalks.STONE);
            ExactWorldsSight sight = new ExactWorldsSight(Collections.singletonList(world), button);
            double[] shape = world.at(MIDDLE, MIDDLE, MIDDLE).sight;
            if (EDGES) {
                edges(world, sight, button, shape, random, w);
                continue;
            }
            for (int n = 0; n < 400; n++) {
                double[] low = new double[3];
                double[] high = new double[3];
                for (int axis = 0; axis < 3; axis++) {
                    low[axis] = 2.0 + 9.0 * random.nextDouble();
                    high[axis] = low[axis] + (random.nextInt(3) == 0 ? 0.5 : 0.05) * random.nextDouble();
                }
                if (random.nextInt(3) > 0) high[1] = low[1];
                double[][] places = sight.places(low[0], low[1] - 1.62, low[2], high[0], high[1] - 1.62, high[2]);
                boolean open = places.length > 0;
                if (open) seen++;
                else hidden++;
                boolean hit = false;
                for (int ray = 0; ray < 60; ray++) {
                    FastPlayer eye = new FastPlayer();
                    eye.posX = low[0] + random.nextDouble() * (high[0] - low[0]);
                    eye.posY = low[1] + random.nextDouble() * (high[1] - low[1]) - 1.62;
                    eye.posZ = low[2] + random.nextDouble() * (high[2] - low[2]);
                    eye.sneaking = random.nextInt(3) == 0;
                    double tall = eye.sneaking ? 1.54 : 1.62;
                    double[] way = new double[3];
                    for (int axis = 0; axis < 3; axis++) way[axis] = MIDDLE + shape[axis] + random.nextDouble() * (shape[axis + 3] - shape[axis]) - (axis == 0 ? eye.posX : axis == 1 ? eye.posY + tall : eye.posZ);
                    float yaw = (float) Math.toDegrees(Math.atan2(-way[0], way[2]));
                    double pitch = -Math.toDegrees(Math.atan2(way[1], Math.hypot(way[0], way[2])));
                    rays++;
                    if (!ButtonRay.hits(world, eye, yaw, pitch, button)) continue;
                    hits++;
                    hit = true;
                    if (!inside(places, eye)) {
                        faults++;
                        if (faults < 6) System.out.println(String.format(Locale.ROOT, "FAULT world %d eye %.5f %.5f %.5f yaw %.4f pitch %.4f", w, eye.posX, eye.posY + 1.62, eye.posZ, yaw, pitch));
                    }
                }
                if (open && !hit) blind++;
            }
        }
        if (EDGES) System.out.println(String.format(Locale.ROOT, "VIEWS regions %d hits %d outside %d, mean half width %.3f deg, of it used %.2f", regions, viewed, missed, wides / regions, shares / regions));
        if (EDGES) System.out.println(String.format(Locale.ROOT, "EDGES worlds %d slanted %d rays beyond %d hits beyond %d, edges with a hit %.0e b inside %d", worlds, slanted, beyond, wrong, OFFS[0], touched));
        else System.out.println(String.format(Locale.ROOT, "LOOK worlds %d boxes hidden %d seen %d of them no ray found %d rays %d hits %d faults %d", worlds, hidden, seen, blind, rays, hits, faults));
    }
}
