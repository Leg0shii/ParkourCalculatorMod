package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;
import java.util.SplittableRandom;

final class WildWay {

    static final int LONGEST = 48;
    static final int MOST = 200;
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int[] HELD = {RUN, RUN, RUN, RUN, RUN, RUN, FastMovement.W, 0, FastMovement.S, RUN | FastMovement.A};

    int[] keys = new int[MOST];
    float[] yaws = new float[MOST];
    int size;

    static int held(SplittableRandom random) {
        return HELD[random.nextInt(HELD.length)];
    }

    int[] keys(int size) {
        return Arrays.copyOf(keys, size);
    }

    float[] yaws(int size) {
        return Arrays.copyOf(yaws, size);
    }

    void takes(WildWay other) {
        size = 0;
        adds(other.keys, other.yaws, other.size);
    }

    void adds(int[] keys, float[] yaws, int count) {
        System.arraycopy(keys, 0, this.keys, size, count);
        System.arraycopy(yaws, 0, this.yaws, size, count);
        size += count;
    }

    void put(int at, int keys, float yaw) {
        this.keys[at] = keys;
        this.yaws[at] = yaw;
    }

    void ends(int size) {
        for (int i = this.size; i < size; i++) {
            put(i, keys[this.size - 1], yaws[this.size - 1]);
        }
        this.size = size;
    }

    void drops(int at) {
        shifts(at + 1, at, size - at - 1);
        size--;
    }

    int changes(SplittableRandom random) {
        int at = random.nextInt(size);
        float turn = (float) ((random.nextDouble() * 2.0 - 1.0) * Math.pow(10.0, random.nextDouble() * 3.0 - 1.0));
        switch (random.nextInt(10)) {
            case 0:
            case 1:
            case 2:
                yaws[at] += turn;
                break;
            case 3:
            case 4:
                for (int i = at, end = end(at, 1 + random.nextInt(12)); i < end; i++) {
                    yaws[i] += turn;
                }
                break;
            case 5:
                int held = held(random);
                for (int i = at, end = end(at, 1 + random.nextInt(6)); i < end; i++) {
                    keys[i] = held | keys[i] & FastMovement.JUMP;
                }
                break;
            case 6:
                keys[at] ^= FastMovement.JUMP;
                break;
            case 7:
                shifts(at, at + 1, size - at - 1);
                break;
            case 8:
                shifts(at + 1, at, size - at - 1);
                break;
            default:
                int end = end(at, 2 + random.nextInt(8));
                float first = yaws[at];
                float last = yaws[end - 1];
                for (int i = at; i < end; i++) {
                    put(i, keys[i] & FastMovement.JUMP | RUN, first + (last - first) * (i - at) / Math.max(1, end - 1 - at));
                }
        }
        return at;
    }

    private int end(int at, int count) {
        return Math.min(size, at + count);
    }

    private void shifts(int from, int to, int count) {
        System.arraycopy(keys, from, keys, to, count);
        System.arraycopy(yaws, from, yaws, to, count);
    }

    static float toward(FastPlayer p, double x, double z) {
        return (float) Math.toDegrees(Math.atan2(p.posX - x, z - p.posZ));
    }
}
