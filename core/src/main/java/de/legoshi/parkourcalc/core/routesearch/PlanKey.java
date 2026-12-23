package de.legoshi.parkourcalc.core.routesearch;

final class PlanKey {

    static final class Ink {
        private long a = 0x243F6A8885A308D3L;
        private long b = 0x13198A2E03707344L;

        Ink add(long v) {
            a = (a ^ v) * 0x9E3779B97F4A7C15L;
            a ^= a >>> 32;
            b = (Long.rotateLeft(b, 23) + v * 0xC2B2AE3D27D4EB4FL) * 0x165667B19E3779F9L;
            b ^= b >>> 29;
            return this;
        }

        Ink add(double v) {
            return add(Double.doubleToLongBits(v));
        }

        Ink add(boolean v) {
            return add(v ? 1L : 0L);
        }

        Ink add(Enum<?> v) {
            return add(v == null ? -1L : v.ordinal());
        }

        PlanKey key() {
            return new PlanKey(a, b);
        }
    }

    private final long a;
    private final long b;

    private PlanKey(long a, long b) {
        this.a = a;
        this.b = b;
    }

    Ink more() {
        Ink out = new Ink();
        out.a = a;
        out.b = b;
        return out;
    }

    PlanKey with(long v) {
        return more().add(v).key();
    }

    PlanKey with(PlanKey other) {
        return more().add(other.a).add(other.b).key();
    }

    @Override
    public int hashCode() {
        return (int) (a ^ a >>> 32);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PlanKey && ((PlanKey) o).a == a && ((PlanKey) o).b == b;
    }
}
