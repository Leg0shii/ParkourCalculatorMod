package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.Comparator;

final class PlanShadow {

    static final int TRIES = Integer.getInteger("pkc.plan.shadowTries", 3);
    private static final int WIDTH = Integer.getInteger("pkc.plan.shadowWidth", 32);
    private static final int CHOICES = 7;
    private static final double GROUND_DRAG = 0.546;
    private static final double INERTIA = 0.005;
    private static final double FULL = 0.99;
    private static final double AHEAD = 5.0;
    private static final double FORGETS = 0.8;
    private static final double SAME = 1.0e-3;
    private static final byte[] KEYS = {0, WindowRollout.SIDEWAYS, WindowRollout.RELEASED};

    private static final class Trace {
        final WindowRollout.Mark mark = new WindowRollout.Mark();
        final double[] headings = new double[WindowRollout.MAX_TICKS];
        final byte[] eased = new byte[WindowRollout.MAX_TICKS + 1];
        double off;
        double x;
        double z;
        double moveX;
        double moveZ;
    }

    private final WindowRollout rollout;
    private final double[] placeX = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] placeZ = new double[WindowRollout.MAX_TICKS + 1];
    private final double[] radius = new double[WindowRollout.MAX_TICKS];
    private Trace[] now = new Trace[0];
    private Trace[] next = new Trace[0];
    private int ticks;
    private int count;

    PlanShadow(WindowRollout rollout) {
        this.rollout = rollout;
    }

    boolean aims(PlanRelax relaxed, double[] shares, int ticks) {
        this.ticks = ticks;
        System.arraycopy(relaxed.placeX, 0, placeX, 0, ticks + 1);
        System.arraycopy(relaxed.placeZ, 0, placeZ, 0, ticks + 1);
        System.arraycopy(relaxed.radius, 0, radius, 0, ticks);
        for (int t = 0; t < ticks; t++) {
            if (shares[t] < FULL) {
                return true;
            }
        }
        return false;
    }

    int run(WindowPlan plan) {
        room();
        rollout.begin(plan);
        rollout.mark(now[0].mark);
        now[0].off = 0.0;
        count = 1;
        for (int t = 0; t < ticks && count > 0; t++) {
            int found = 0;
            for (int i = 0; i < count; i++) {
                for (byte key : KEYS) {
                    for (int side = -1; side <= 1; side++) {
                        if (key == WindowRollout.RELEASED && side != 0) {
                            continue;
                        }
                        rollout.resume(now[i].mark);
                        double heading = heading(rollout.player(), t, side, key);
                        if (Double.isNaN(heading)) {
                            continue;
                        }
                        Arrays.fill(rollout.eased, (byte) 0);
                        rollout.eased[t] = key;
                        if (rollout.step(plan, heading)) {
                            found = keep(found, now[i], t, heading, key);
                        }
                    }
                }
            }
            Arrays.sort(next, 0, found, Comparator.comparingDouble(a -> a.off));
            count = 0;
            for (int i = 0; i < found && count < WIDTH; i++) {
                if (!known(next[i])) {
                    Trace left = now[count];
                    now[count++] = next[i];
                    next[i] = left;
                }
            }
        }
        return count;
    }

    private boolean known(Trace trace) {
        for (int i = 0; i < count; i++) {
            Trace o = now[i];
            if (Math.abs(o.x - trace.x) + Math.abs(o.z - trace.z) < SAME && Math.abs(o.moveX - trace.moveX) + Math.abs(o.moveZ - trace.moveZ) < SAME) {
                return true;
            }
        }
        return false;
    }

    double[] headings(int i, byte[] eased) {
        System.arraycopy(now[i].eased, 0, eased, 0, eased.length);
        double[] out = now[i].headings.clone();
        Arrays.fill(out, ticks, out.length, out[ticks - 1]);
        return out;
    }

    private double heading(FastPlayer p, int t, int side, byte key) {
        double x = placeX[t + 1] - p.posX - (Math.abs(p.motionX) < INERTIA ? 0.0 : p.motionX);
        double z = placeZ[t + 1] - p.posZ - (Math.abs(p.motionZ) < INERTIA ? 0.0 : p.motionZ);
        double share = Math.hypot(x, z) / Math.max(1.0e-9, radius[t]);
        if ((side != 0 || key != 0) && share >= FULL) {
            return Double.NaN;
        }
        return Math.toDegrees(Math.atan2(-x, z)) + side * Math.toDegrees(Math.acos(Math.min(1.0, share)));
    }

    private int keep(int found, Trace from, int t, double heading, byte key) {
        FastPlayer p = rollout.player();
        double drag = p.onGround ? GROUND_DRAG : PlanReach.DRAG;
        double x = p.posX - placeX[t + 1];
        double z = p.posZ - placeZ[t + 1];
        double left = Math.min(AHEAD, ticks - t - 1);
        double moveX = p.motionX - drag * (placeX[t + 1] - placeX[t]);
        double moveZ = p.motionZ - drag * (placeZ[t + 1] - placeZ[t]);
        double off = FORGETS * from.off + Math.hypot(x, z) + Math.hypot(x + left * moveX, z + left * moveZ);
        Trace out = next[found];
        System.arraycopy(from.headings, 0, out.headings, 0, t);
        System.arraycopy(from.eased, 0, out.eased, 0, t);
        Arrays.fill(out.eased, t, out.eased.length, (byte) 0);
        out.headings[t] = heading;
        out.eased[t] = key;
        out.off = off;
        out.x = p.posX;
        out.z = p.posZ;
        out.moveX = p.motionX;
        out.moveZ = p.motionZ;
        rollout.mark(out.mark);
        return found + 1;
    }

    private void room() {
        if (now.length > 0) {
            return;
        }
        now = traces(WIDTH);
        next = traces(WIDTH * CHOICES);
    }

    private static Trace[] traces(int n) {
        Trace[] out = new Trace[n];
        for (int i = 0; i < n; i++) {
            out[i] = new Trace();
        }
        return out;
    }
}
