package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

import java.nio.ByteBuffer;
import java.util.function.Function;
import java.util.zip.CRC32;

public final class Sines {

    public enum Kind {EXACT, COARSE, COARSE_CENTERED, ASKED}

    private static final int COARSE_MASK = 4095;
    private static final float COARSE_STEPS = 651.8986F;
    private static final float QUARTER = (float) Math.PI / 2.0F;
    private static final int PROBES = 32;
    private static final float FIRST_ASKED = -9.3F;
    private static final float ASKED_STEP = 0.6137F;

    private static Kind kind = Kind.EXACT;
    private static boolean table = true;
    private static Function<Float, float[]> game;

    private Sines() {
    }

    public static Kind kind() {
        return kind;
    }

    public static void use(Kind wanted) {
        kind = wanted;
        table = wanted == Kind.EXACT;
    }

    public static long mark() {
        CRC32 sum = new CRC32();
        for (float[] values : new float[][]{McSineTable.TABLE, McSineTable.TABLE_262, Coarse.ROUNDED, Coarse.CENTERED}) {
            ByteBuffer bytes = ByteBuffer.allocate(values.length * 4);
            bytes.asFloatBuffer().put(values);
            sum.update(bytes.array(), 0, bytes.capacity());
        }
        return sum.getValue();
    }

    public static void follow(Function<Float, float[]> played) {
        if (played.apply(FIRST_ASKED) == null) return;
        if (kind != Kind.ASKED && same(played)) return;
        game = played;
        for (Kind other : Kind.values()) {
            use(other);
            if (other == Kind.ASKED || same(played)) return;
        }
    }

    private static boolean same(Function<Float, float[]> played) {
        for (int i = 0; i < PROBES; i++) {
            float rad = FIRST_ASKED + i * ASKED_STEP;
            float[] of = played.apply(rad);
            if (of[0] != sin(rad) || of[1] != cos(rad)) return false;
        }
        return true;
    }

    public static float sin(float rad) {
        return table ? McSineTable.TABLE[(int) (rad * 10430.378F) & 65535] : otherSin(rad);
    }

    public static float cos(float rad) {
        return table ? McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535] : otherCos(rad);
    }

    private static float otherSin(float rad) {
        if (kind == Kind.ASKED) return game.apply(rad)[0];
        return (kind == Kind.COARSE ? Coarse.ROUNDED : Coarse.CENTERED)[(int) (rad * COARSE_STEPS) & COARSE_MASK];
    }

    private static float otherCos(float rad) {
        if (kind == Kind.ASKED) return game.apply(rad)[1];
        return kind == Kind.COARSE ? Coarse.ROUNDED[(int) (rad * COARSE_STEPS + 1024.0F) & COARSE_MASK]
                : Coarse.CENTERED[(int) ((rad + QUARTER) * COARSE_STEPS) & COARSE_MASK];
    }

    private static final class Coarse {

        static final float[] ROUNDED = new float[4096];
        static final float[] CENTERED = new float[4096];

        static {
            for (int i = 0; i < ROUNDED.length; i++) {
                ROUNDED[i] = (float) (Math.round(Math.sin(i * Math.PI * 2.0D / 4096.0D) * 1.0E8D) / 1.0E8D);
                CENTERED[i] = (float) Math.sin((i + 0.5F) / 4096.0F * ((float) Math.PI * 2.0F));
            }
            for (int degrees = 0; degrees < 360; degrees += 90) {
                CENTERED[(int) (degrees * 11.377778F) & COARSE_MASK] = (float) Math.sin(degrees * 0.017453292F);
            }
        }
    }
}
