package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PressLook {

    static final class Start {
        final int click;
        final int[] keys;
        final float[] yaws;
        final double loss;

        Start(int click, int[] keys, float[] yaws, double loss) {
            this.click = click;
            this.keys = keys;
            this.yaws = yaws;
            this.loss = loss;
        }
    }

    private static final class Look {
        final int keys;
        final float yaw;
        final double loss;

        Look(int keys, double yaw, double loss) {
            this.keys = keys;
            this.yaw = (float) yaw;
            this.loss = loss;
        }
    }

    private static final int MOVES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;
    private static final int[] SETS = {FastMovement.W, FastMovement.W | FastMovement.A, FastMovement.W | FastMovement.D, FastMovement.A, FastMovement.D,
            FastMovement.S, FastMovement.S | FastMovement.A, FastMovement.S | FastMovement.D, 0};
    private static final double[] LOSS = {0.0, 0.0, 0.0, 6.0, 6.0, 8.0, 8.0, 8.0, 25.0};
    private static final double SCAN = 1.0;
    private static final double INSIDE = 0.2;
    private static final int LOOKS = 5;
    private static final int SPOTS = 12;
    private static final double SAME = 1.0e-6;

    private PressLook() {
    }

    static double side(int keys) {
        int ahead = ((keys & FastMovement.W) != 0 ? 1 : 0) - ((keys & FastMovement.S) != 0 ? 1 : 0);
        int left = ((keys & FastMovement.A) != 0 ? 1 : 0) - ((keys & FastMovement.D) != 0 ? 1 : 0);
        return -Math.toDegrees(Math.atan2(left, ahead));
    }

    static FastPlayer[] play(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        Movement189 movement = Movement189.on(worlds[0]);
        out[0] = from;
        for (int i = 0; i < keys.length; i++) {
            out[i + 1] = out[i].copy();
            out[i + 1].yaw = yaws[i];
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(out[i + 1], keys[i]);
        }
        return out;
    }

    static int apart(FastWorld[] one, FastWorld[] other, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer[] a = play(one, from, keys, yaws);
        FastPlayer[] b = play(other, from, keys, yaws);
        for (int t = 1; t < a.length; t++) {
            if (far(a[t], b[t])) {
                return t;
            }
        }
        return -1;
    }

    private static boolean far(FastPlayer a, FastPlayer b) {
        return Math.abs(a.posX - b.posX) + Math.abs(a.posY - b.posY) + Math.abs(a.posZ - b.posZ) > SAME;
    }

    static List<Start> along(FastWorld[] plain, FastWorld[] open, PressedBlocks press, FastPlayer from, int[] keys, float[] yaws) {
        return along(plain, open, press, from, keys, yaws, 1, keys.length - 1);
    }

    static List<Start> along(FastWorld[] plain, FastWorld[] open, PressedBlocks press, FastPlayer from, int[] keys, float[] yaws, int first, int last) {
        FastPlayer[] old = play(open, from, keys, yaws);
        List<Start> out = new ArrayList<Start>();
        for (int click = first; click <= Math.min(last, keys.length - 1); click++) {
            if (!ButtonRay.near(old[click], press.button, 0.0)) {
                continue;
            }
            int[] k = Arrays.copyOf(keys, click + 1);
            float[] y = Arrays.copyOf(yaws, click + 1);
            FastWorld[] worlds = press.timeline(plain, click);
            FastPlayer[] states = play(worlds, from, k, y);
            if (far(states[click], old[click])) {
                break;
            }
            Start best = holds(plain, press, states, y, click) ? new Start(click, k, y, 0.0) : null;
            if (best == null) {
                double[] seen = seen(plain[click - 1], states[click], press.button);
                List<Look> now = looks(seen, states[click], keys[click], yaws[click]);
                for (Look b : looks(seen, states[click - 1], keys[click - 1], yaws[click - 1])) {
                    for (Look c : now) {
                        if (best != null && b.loss + c.loss >= best.loss) {
                            continue;
                        }
                        int[] nextKeys = k.clone();
                        float[] nextYaws = y.clone();
                        nextKeys[click - 1] = b.keys;
                        nextKeys[click] = c.keys;
                        nextYaws[click - 1] = FacingTurn.follow(click == 1 ? from.yaw : y[click - 2], b.yaw);
                        nextYaws[click] = FacingTurn.follow(nextYaws[click - 1], c.yaw);
                        if (holds(plain, press, play(worlds, from, nextKeys, nextYaws), nextYaws, click)) {
                            best = new Start(click, nextKeys, nextYaws, b.loss + c.loss);
                        }
                    }
                }
            }
            if (best != null) {
                out.add(best);
            }
        }
        Collections.sort(out, (a, b) -> Double.compare(a.loss, b.loss));
        return out;
    }

    static List<Start> atOnce(FastWorld[] plain, PressedBlocks press, FastPlayer from) {
        List<Start> out = new ArrayList<Start>();
        if (!ButtonRay.near(from, press.button, 1.0)) {
            return out;
        }
        for (int click = 1; click <= 2; click++) {
            for (int jump = from.onGround ? -1 : click; jump <= click; jump++) {
                for (int set = 0; set < SETS.length; set++) {
                    int[] keys = new int[click + 1];
                    float[] yaws = new float[click + 1];
                    Arrays.fill(keys, SETS[set] | FastMovement.SPRINT);
                    Arrays.fill(yaws, from.yaw);
                    if (jump >= 0 && jump <= click && from.onGround) {
                        keys[jump] |= FastMovement.JUMP;
                    }
                    FastPlayer[] played = play(press.timeline(plain, click), from, keys, yaws);
                    for (int again = 0; again < 2; again++) {
                        double yaw = nearest(plain[click - 1], played[click], press.button, from.yaw);
                        if (!Double.isNaN(yaw)) {
                            Arrays.fill(yaws, FacingTurn.follow(from.yaw, (float) yaw));
                            played = play(press.timeline(plain, click), from, keys, yaws);
                        }
                    }
                    if (holds(plain, press, played, yaws, click)) {
                        out.add(new Start(click, keys, yaws, LOSS[set]));
                    }
                }
            }
        }
        return out;
    }

    static double pitch(FastWorld[] plain, PressedBlocks press, FastPlayer[] states, float[] yaws, int click) {
        return ButtonRay.pitch(plain[Math.max(0, click - 1)], states[click], press.button, click == 0 ? states[0].yaw : yaws[click - 1], yaws[click]);
    }

    private static boolean holds(FastWorld[] plain, PressedBlocks press, FastPlayer[] states, float[] yaws, int click) {
        return !Double.isNaN(pitch(plain, press, states, yaws, click));
    }

    static double[] seenFrom(FastWorld world, FastPlayer from, int[] button, double west, double east, double y, double north, double south) {
        double[] out = null;
        FastPlayer at = from.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i <= SPOTS; i++) {
            for (int k = 0; k <= SPOTS; k++) {
                double x = west + (east - west) * i / SPOTS;
                double z = north + (south - north) * k / SPOTS;
                movement.setPosition(at, x, y, z);
                if (!Double.isNaN(nearest(world, at, button, at.yaw))) {
                    out = out == null ? new double[]{x, x, z, z} : new double[]{Math.min(out[0], x), Math.max(out[1], x), Math.min(out[2], z), Math.max(out[3], z)};
                }
            }
        }
        return out;
    }

    static double[] seen(FastWorld world, FastPlayer at, int[] button) {
        double[] span = ButtonRay.facing(world, at, button);
        double[] out = new double[(int) Math.ceil((span[1] - span[0]) / SCAN) + 1];
        int count = 0;
        for (int i = 0; i < out.length; i++) {
            float to = (float) (span[0] + i * SCAN);
            if (!Double.isNaN(ButtonRay.pitch(world, at, button, to, to))) {
                out[count++] = to;
            }
        }
        return Arrays.copyOf(out, count);
    }

    private static double nearest(FastWorld world, FastPlayer at, int[] button, double wanted) {
        if (!ButtonRay.near(at, button, 0.0)) {
            return Double.NaN;
        }
        double[] span = ButtonRay.facing(world, at, button);
        double[] far = new double[(int) Math.ceil((span[1] - span[0]) / SCAN) + 1];
        Arrays.setAll(far, i -> Math.abs(FacingTurn.least(wanted - (float) (span[0] + i * SCAN))));
        for (int tries = 0; tries < far.length; tries++) {
            int next = 0;
            for (int i = 1; i < far.length; i++) {
                next = far[i] < far[next] ? i : next;
            }
            float to = (float) (span[0] + next * SCAN);
            if (!Double.isNaN(ButtonRay.pitch(world, at, button, to, to))) {
                return nearest(new double[]{to}, wanted);
            }
            far[next] = Double.POSITIVE_INFINITY;
        }
        return Double.NaN;
    }

    private static double nearest(double[] seen, double wanted) {
        double best = Double.NaN;
        double least = Double.POSITIVE_INFINITY;
        for (double to : seen) {
            double inside = to + Math.max(-INSIDE, Math.min(INSIDE, FacingTurn.least(wanted - to)));
            double far = Math.abs(FacingTurn.least(wanted - inside));
            if (far < least) {
                least = far;
                best = inside;
            }
        }
        return best;
    }

    private static List<Look> looks(double[] seen, FastPlayer moving, int keys, float yaw) {
        List<Look> out = new ArrayList<Look>();
        boolean empty = (keys & MOVES) == 0;
        boolean jumps = moving.onGround && (keys & FastMovement.JUMP) != 0;
        for (int i = 0; i < SETS.length && seen.length > 0; i++) {
            int set = SETS[i];
            if (empty ? set != 0 : jumps && set != (keys & MOVES)) {
                continue;
            }
            double wanted = empty ? yaw : yaw + side(keys) - side(set);
            double to = nearest(seen, wanted);
            out.add(new Look(keys & ~MOVES | set, to, (empty ? 0.0 : set == 0 ? 90.0 : Math.abs(FacingTurn.least(wanted - to))) + LOSS[i]));
        }
        Collections.sort(out, (a, b) -> Double.compare(a.loss, b.loss));
        return out.subList(0, Math.min(LOOKS, out.size()));
    }
}
