package de.legoshi.parkourcalc.core.fastsim;

import java.util.Collections;
import java.util.Locale;
import java.util.Random;

public final class ExactWorldsLook {

    private static final int SIDE = 13;
    private static final int MIDDLE = 6;

    private ExactWorldsLook() {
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
        System.out.println(String.format(Locale.ROOT, "LOOK worlds %d boxes hidden %d seen %d of them no ray found %d rays %d hits %d faults %d", worlds, hidden, seen, blind, rays, hits, faults));
    }
}
