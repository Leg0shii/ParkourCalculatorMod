package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.smooth.EvenTurns;
import de.legoshi.parkourcalc.core.route.smooth.EvenTurnsFit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class ButtonAim {

    public static final class Pressed {
        public final int[] keys;
        public final float[] yaws;
        public final int click;
        public final double pitch;
        public final double cost;
        public final PressedBlocks press;

        Pressed(int[] keys, float[] yaws, int click, double pitch, double cost, PressedBlocks press) {
            this.keys = keys;
            this.yaws = yaws;
            this.click = click;
            this.pitch = pitch;
            this.cost = cost + (click < CALM_CLICK ? TILT * Math.abs(pitch) * (CALM_CLICK - click) / CALM_CLICK : 0.0);
            this.press = press;
        }

        public Pressed as(int[] keys, float[] yaws) {
            return new Pressed(keys, yaws, click, pitch, cost, press);
        }
    }

    public static final class Start {
        public final int click;
        public final int[] keys;
        public final float[] yaws;
        public final FastPlayer after;
        public final double loss;

        Start(int click, int[] keys, float[] yaws, FastPlayer after, double loss) {
            this.click = click;
            this.keys = keys;
            this.yaws = yaws;
            this.after = after;
            this.loss = loss;
        }
    }

    public static final int ANY = -1;
    public static final int OPEN_FROM = 1;
    private static final int CALM_CLICK = 6;
    private static final double TILT = 0.5;

    private static final class Look {
        final int keys;
        final double yaw;
        final double loss;

        Look(int keys, double yaw, double loss) {
            this.keys = keys;
            this.yaw = yaw;
            this.loss = loss;
        }
    }

    private static final int MOVES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;
    private static final int[] SETS = {FastMovement.W, FastMovement.W | FastMovement.A, FastMovement.W | FastMovement.D, FastMovement.A, FastMovement.D,
            FastMovement.S, FastMovement.S | FastMovement.A, FastMovement.S | FastMovement.D, 0};
    private static final double[] LOSS = {0.0, 0.0, 0.0, 6.0, 6.0, 8.0, 8.0, 8.0, 25.0};
    private static final double SCAN = 1.0;
    private static final int LOOKS = 5;
    private static final int SPOTS = 16;
    private static final int[] LEADS = {0, 5, 12, 24};
    private static final int STEPS = 60;
    private static final double[][] BESIDE = {{0.0, 0.0}, {0.1, 0.0}, {-0.1, 0.0}, {0.0, 0.1}, {0.0, -0.1}};
    private static final double INSIDE = 0.2;
    private static final int EASED_BEFORE = 8;
    private static final int EASED_TICKS = 7;
    private static final int EASED_LATER = 5;
    private static final int EASED_WAYS = 24;
    private static final int EASED_EACH = 3;
    private static final double EASED_MOST = 58.0;
    private static final double EASED_INSIDE = 1.5;
    private static final double SPEED = 5.0;
    private static final double LEVEL = 1.0e-6;
    private static final int AS_BEFORE = -2;
    private static final int[] BACK = {4, 6, 9, 13, 18, 24, 32};

    private final FastPlayer origin;
    private final GoalReach goal;
    private final PressedBlocks press;

    public ButtonAim(FastPlayer origin, GoalReach goal, PressedBlocks press) {
        this.origin = origin;
        this.goal = goal;
        this.press = press;
    }

    public static FastPlayer[] play(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        Movement189 movement = new Movement189(worlds[0]);
        out[0] = from.copy();
        for (int i = 0; i < keys.length; i++) {
            out[i + 1] = out[i].copy();
            out[i + 1].yaw = yaws[i];
            movement.world(worlds[i]);
            movement.tick(out[i + 1], keys[i]);
        }
        return out;
    }

    public double pitch(FastWorld before, FastPlayer[] states, float[] yaws, int click) {
        float last = click == 0 ? origin.yaw : yaws[click - 1];
        return ButtonRay.pitch(before, states[click], press.button, last, yaws[click]);
    }

    public Pressed aim(FastWorld[] plain, int[] keys, float[] yaws, int planned, int most, BooleanSupplier stop) {
        FastWorld[] now = Arrays.copyOf(planned == ANY ? press.openFrom(plain, OPEN_FROM) : press.timeline(plain, planned), keys.length);
        FastPlayer[] old = play(now, origin, keys, yaws);
        if (!goal.reached(old[keys.length])) {
            return null;
        }
        int middle = planned == ANY ? keys.length / 2 : planned;
        List<Integer> clicks = new ArrayList<Integer>();
        for (int d = 0; d < keys.length; d++) {
            for (int click : d == 0 ? new int[]{middle} : new int[]{middle - d, middle + d}) {
                if (click >= 0 && click < keys.length && ButtonRay.near(old[click], press.button, 0.0)) {
                    clicks.add(click);
                }
            }
        }
        Pressed best = null;
        int tried = 0;
        for (int click : clicks) {
            if (stop.getAsBoolean() || tried >= most) {
                break;
            }
            FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, click), keys.length);
            FastPlayer[] states = click == planned ? old : play(worlds, origin, keys, yaws);
            if (!goal.reached(states[keys.length])) {
                continue;
            }
            double straight = pitch(plain[Math.max(0, click - 1)], states, yaws, click);
            Pressed kept = Double.isNaN(straight) ? null : new Pressed(keys, yaws, click, straight, EvenTurnsFit.whole(origin.yaw, keys, yaws), press);
            if (kept != null) {
                tried++;
                best = best == null || kept.cost < best.cost ? kept : best;
                continue;
            }
            Pressed next = turned(plain, worlds, states, keys, yaws, click, best == null ? Double.MAX_VALUE : best.cost);
            tried += next == null ? 0 : 1;
            best = next == null ? best : next;
        }
        return best;
    }

    public List<Start> starts(FastWorld[] plain, int[] keys, float[] yaws, int planned) {
        FastWorld[] now = Arrays.copyOf(planned == ANY ? press.openFrom(plain, OPEN_FROM) : press.timeline(plain, planned), keys.length);
        FastPlayer[] old = play(now, origin, keys, yaws);
        List<Start> out = new ArrayList<Start>();
        for (int click = 1; click < keys.length - 1; click++) {
            if (!ButtonRay.near(old[click], press.button, 0.0)) {
                continue;
            }
            FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, click), click + 1);
            FastPlayer[] states = play(worlds, origin, Arrays.copyOf(keys, click + 1), Arrays.copyOf(yaws, click + 1));
            if (Math.abs(states[click].posY - old[click].posY) + Math.abs(states[click].posX - old[click].posX) + Math.abs(states[click].posZ - old[click].posZ) > 1.0e-6) {
                break;
            }
            FastWorld seen = plain[click - 1];
            Start best = null;
            for (Look b : looks(seen, states[click], states[click - 1], keys[click - 1], yaws[click - 1])) {
                for (Look c : looks(seen, states[click], states[click], keys[click], yaws[click])) {
                    double loss = b.loss + c.loss;
                    if (best != null && loss >= best.loss) {
                        continue;
                    }
                    int[] k = Arrays.copyOf(keys, click + 1);
                    float[] y = Arrays.copyOf(yaws, click + 1);
                    k[click - 1] = b.keys;
                    k[click] = c.keys;
                    y[click - 1] = (float) (y[click - 1] + EvenTurnsFit.turn(y[click - 1], b.yaw));
                    y[click] = (float) (y[click - 1] + EvenTurnsFit.turn(y[click - 1], c.yaw));
                    FastPlayer[] played = play(worlds, origin, k, y);
                    if (!Double.isNaN(pitch(seen, played, y, click))) {
                        best = new Start(click, k, y, played[click + 1], loss);
                    }
                }
            }
            if (best != null) {
                out.add(best);
            }
        }
        Collections.sort(out, (x, y) -> Double.compare(x.loss, y.loss));
        return out;
    }

    public Start pressed(FastWorld[] plain, Pressed route) {
        int n = route.click + 1;
        int[] keys = Arrays.copyOf(route.keys, n);
        float[] yaws = Arrays.copyOf(route.yaws, n);
        return new Start(route.click, keys, yaws, play(Arrays.copyOf(press.timeline(plain, route.click), n), origin, keys, yaws)[n], 0.0);
    }

    public Pressed joined(FastWorld[] plain, Start start, int[] keys, float[] yaws) {
        int n = start.keys.length;
        int[] allKeys = Arrays.copyOf(start.keys, n + keys.length);
        float[] allYaws = Arrays.copyOf(start.yaws, n + keys.length);
        System.arraycopy(keys, 0, allKeys, n, keys.length);
        System.arraycopy(yaws, 0, allYaws, n, keys.length);
        FastPlayer[] played = play(Arrays.copyOf(press.timeline(plain, start.click), allKeys.length), origin, allKeys, allYaws);
        double pitch = pitch(plain[start.click - 1], played, allYaws, start.click);
        if (Double.isNaN(pitch) || !goal.reached(played[allKeys.length])) {
            return null;
        }
        return new Pressed(allKeys, allYaws, start.click, pitch, EvenTurnsFit.whole(origin.yaw, allKeys, allYaws), press);
    }

    public Pressed after(FastWorld[] plain, int[] keys, float[] yaws, Pressed later) {
        int n = keys.length;
        int[] allKeys = Arrays.copyOf(keys, n + later.keys.length);
        float[] allYaws = Arrays.copyOf(yaws, n + later.keys.length);
        System.arraycopy(later.keys, 0, allKeys, n, later.keys.length);
        System.arraycopy(later.yaws, 0, allYaws, n, later.keys.length);
        Pressed out = new Pressed(allKeys, allYaws, n + later.click, later.pitch, EvenTurnsFit.whole(origin.yaw, allKeys, allYaws), press);
        return holds(plain, out) ? out : null;
    }

    public double[] seenFrom(FastWorld world, double west, double east, double y, double north, double south) {
        double[] out = null;
        FastPlayer at = origin.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i <= SPOTS; i++) {
            for (int k = 0; k <= SPOTS; k++) {
                double x = west + (east - west) * i / SPOTS;
                double z = north + (south - north) * k / SPOTS;
                movement.setPosition(at, x, y, z);
                if (sees(world, at)) {
                    out = out == null ? new double[]{x, x, z, z} : new double[]{Math.min(out[0], x), Math.max(out[1], x), Math.min(out[2], z), Math.max(out[3], z)};
                }
            }
        }
        return out;
    }

    public List<Start> openings(FastWorld[] plain) {
        List<Start> out = new ArrayList<Start>();
        float ahead = origin.yaw;
        for (int before = 0; before <= 1; before++) {
            for (int jump = 0; jump <= before + 1; jump++) {
                for (int first = 0; first < SETS.length; first++) {
                    for (int second = 0; second < SETS.length; second++) {
                        int click = before + 1;
                        int[] keys = new int[click + 1];
                        float[] yaws = new float[click + 1];
                        Arrays.fill(yaws, ahead);
                        keys[0] = FastMovement.W | FastMovement.SPRINT;
                        keys[click - 1] = SETS[first] | FastMovement.SPRINT;
                        keys[click] = SETS[second] | FastMovement.SPRINT;
                        if ((keys[jump] & FastMovement.W) == 0) {
                            continue;
                        }
                        keys[jump] |= FastMovement.JUMP;
                        Start start = opening(plain, keys, yaws, click, before * SETS.length + LOSS[first] + LOSS[second] + first + second);
                        if (start != null) {
                            out.add(start);
                        }
                    }
                }
            }
        }
        Collections.sort(out, (x, y) -> Double.compare(x.loss, y.loss));
        return out;
    }

    private Start opening(FastWorld[] plain, int[] keys, float[] yaws, int click, double loss) {
        FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, click), click + 1);
        FastWorld seen = plain[click - 1];
        FastPlayer[] played = play(worlds, origin, keys, yaws);
        for (int again = 0; again < 2; again++) {
            double[] span = span(seen, played[click]);
            if (span == null) {
                return null;
            }
            yaws[click - 1] = (float) (yaws[click - 1] + EvenTurnsFit.turn(yaws[click - 1], (span[0] + span[1]) / 2.0));
            yaws[click] = yaws[click - 1];
            played = play(worlds, origin, keys, yaws);
        }
        return !played[0].onGround || Double.isNaN(pitch(seen, played, yaws, click)) ? null : new Start(click, keys, yaws, played[click + 1], loss);
    }

    public int easedParts(Pressed route) {
        return Math.min(EASED_BEFORE, Math.max(1, route.click));
    }

    public List<Start> eased(FastWorld[] plain, Pressed route, int ticks, int part) {
        int length = route.keys.length;
        FastPlayer[] states = play(Arrays.copyOf(press.timeline(plain, route.click), length), origin, route.keys, route.yaws);
        List<Start> out = new ArrayList<Start>();
        int from = Math.max(1, route.click) - 1 - part;
        for (int k = 1; k <= EASED_TICKS; k++) {
            int click = from + k;
            if (click > ticks - 2 || click > route.click + EASED_LATER) {
                break;
            }
            if (!ButtonRay.near(states[Math.min(length, click)], press.button, 1.0)) {
                continue;
            }
            FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, click), click + 1);
            for (int jump = AS_BEFORE; jump <= k; jump++) {
                List<Start> each = new ArrayList<Start>();
                Start same = eased(plain, worlds, route, states, ticks, from, click, jump, Double.NaN);
                if (same != null) {
                    out.add(same);
                }
                for (int way = 0; way < EASED_WAYS; way++) {
                    Start start = eased(plain, worlds, route, states, ticks, from, click, jump, way * 360.0 / EASED_WAYS);
                    if (start != null) {
                        each.add(start);
                    }
                }
                Collections.sort(each, (x, y) -> Double.compare(x.loss, y.loss));
                out.addAll(each.subList(0, Math.min(EASED_EACH, each.size())));
            }
        }
        return out;
    }

    private Start eased(FastWorld[] plain, FastWorld[] worlds, Pressed route, FastPlayer[] states, int ticks, int from, int click, int jump, double way) {
        FastWorld seen = plain[click - 1];
        int[] keys = Arrays.copyOf(route.keys, click + 1);
        float[] yaws = Arrays.copyOf(route.yaws, click + 1);
        double before = from == 0 ? origin.yaw : route.yaws[from - 1];
        double turn = 0.0;
        FastPlayer[] played = null;
        for (int again = 0; again < 3; again++) {
            for (int t = from; t <= click; t++) {
                double camera = before + turn * Math.min(1.0, (t - from + 1.0) / (click - from));
                yaws[t] = (float) camera;
                int row = Math.max(0, Math.min(route.keys.length - 1, t - ticks + route.keys.length));
                boolean jumps = jump == AS_BEFORE ? (route.keys[row] & FastMovement.JUMP) != 0 : t - from == jump;
                double heading = Double.isNaN(way) ? route.yaws[row] + EvenTurnsFit.side(route.keys[row]) : way;
                keys[t] = toward(camera, heading) | FastMovement.SPRINT | (jumps ? FastMovement.JUMP : 0);
            }
            played = play(worlds, origin, keys, yaws);
            if (again == 2) {
                break;
            }
            double[] span = again == 0 ? ButtonRay.facing(seen, played[click], press.button) : span(seen, played[click]);
            if (span == null) {
                return null;
            }
            double low = Math.min(span[0] + EASED_INSIDE, (span[0] + span[1]) / 2.0);
            double high = Math.max(span[1] - EASED_INSIDE, (span[0] + span[1]) / 2.0);
            double middle = EvenTurnsFit.turn(before, (low + high) / 2.0);
            double half = (high - low) / 2.0;
            turn = middle > half ? middle - half : middle < -half ? middle + half : 0.0;
            if (Math.abs(turn) > EASED_MOST * (click - from + 1 - again)) {
                return null;
            }
        }
        if (Double.isNaN(pitch(seen, played, yaws, click))) {
            return null;
        }
        double least = Double.POSITIVE_INFINITY;
        FastPlayer after = played[click + 1];
        for (int q = Math.max(1, route.keys.length - ticks + click + 1); q <= Math.min(route.keys.length, route.keys.length - ticks + click + 3); q++) {
            FastPlayer o = states[q];
            least = Math.min(least, Math.abs(after.posX - o.posX) + Math.abs(after.posY - o.posY) + Math.abs(after.posZ - o.posZ)
                    + SPEED * (Math.abs(after.motionX - o.motionX) + Math.abs(after.motionY - o.motionY) + Math.abs(after.motionZ - o.motionZ)));
        }
        return new Start(click, keys, yaws, after, least);
    }

    public Pressed rejoined(FastWorld[] plain, Pressed route, Start start, int ticks) {
        int length = route.keys.length;
        int shift = ticks - length;
        int a = start.keys.length;
        FastPlayer[] states = play(Arrays.copyOf(press.timeline(plain, route.click), length), origin, route.keys, route.yaws);
        FastPlayer there = states[Math.max(0, Math.min(length, a - shift))];
        if (a - shift < 0 || Math.abs(start.after.posY - there.posY) > LEVEL || Math.abs(start.after.motionY - there.motionY) > LEVEL || start.after.onGround != there.onGround) {
            return null;
        }
        FastPlayer[] aims = new FastPlayer[ticks + 1];
        int[] keys = Arrays.copyOf(start.keys, ticks);
        float[] yaws = Arrays.copyOf(start.yaws, ticks);
        for (int i = 0; i <= ticks; i++) {
            aims[i] = states[Math.max(0, i - shift)];
            if (i >= a && i < ticks) {
                keys[i] = route.keys[i - shift];
                yaws[i] = route.yaws[i - shift];
            }
        }
        FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, start.click), ticks);
        Pressed best = null;
        EvenTurnsFit fit = new EvenTurnsFit(worlds, aims);
        for (int k = 0; k <= BACK.length; k++) {
            int n = k == BACK.length || a + BACK[k] >= ticks ? ticks - a : BACK[k];
            if (n > EvenTurnsFit.MOST || n < 1) {
                break;
            }
            Pressed next = rejoined(plain, worlds, fit, start, keys, yaws, a, n);
            best = next == null || best != null && best.cost <= next.cost ? best : next;
            if (a + n >= ticks) {
                break;
            }
        }
        return best;
    }

    private Pressed rejoined(FastWorld[] plain, FastWorld[] worlds, EvenTurnsFit fit, Start start, int[] keys, float[] yaws, int a, int n) {
        int m = a + n;
        fit.goal = m == keys.length ? goal : null;
        fit.open = m == keys.length;
        fit.trace[0].copyFrom(start.after);
        double last = yaws[a - 1];
        for (int t = 0; t < n; t++) {
            fit.keys[t] = keys[a + t];
            fit.yaw[t] = last + EvenTurnsFit.turn(last, yaws[a + t]);
            last = fit.yaw[t];
        }
        int next = Math.min(m, keys.length - 1);
        if (!fit.fit(a, n, yaws[a - 1], keys[a - 1], yaws[next], keys[next], Double.MAX_VALUE, STEPS)) {
            return null;
        }
        int[] outKeys = keys.clone();
        float[] outYaws = yaws.clone();
        System.arraycopy(fit.keys, 0, outKeys, a, n);
        System.arraycopy(fit.cast, 0, outYaws, a, n);
        FastPlayer[] played = play(worlds, origin, outKeys, outYaws);
        double pitch = pitch(plain[start.click - 1], played, outYaws, start.click);
        if (Double.isNaN(pitch) || !goal.reached(played[keys.length])) {
            return null;
        }
        return new Pressed(outKeys, outYaws, start.click, pitch, EvenTurnsFit.whole(origin.yaw, outKeys, outYaws), press);
    }

    private static int toward(double camera, double way) {
        int best = SETS[0];
        double least = Double.POSITIVE_INFINITY;
        for (int k = 0; k < SETS.length - 1; k++) {
            double off = Math.abs(EvenTurnsFit.turn(camera + EvenTurnsFit.side(SETS[k]), way)) + LOSS[k];
            if (off < least) {
                least = off;
                best = SETS[k];
            }
        }
        return best;
    }

    private double[] span(FastWorld world, FastPlayer at) {
        double[] span = ButtonRay.facing(world, at, press.button);
        double[] out = null;
        for (double to = span[0]; to <= span[1]; to += SCAN) {
            if (!Double.isNaN(ButtonRay.pitch(world, at, press.button, (float) to, (float) to))) {
                out = out == null ? new double[]{to, to} : new double[]{out[0], to};
            }
        }
        return out;
    }

    public boolean seesOnTheWay(FastWorld[] plain, int[] keys, float[] yaws, int planned) {
        FastWorld[] now = Arrays.copyOf(planned == ANY ? press.openFrom(plain, OPEN_FROM) : press.timeline(plain, planned), keys.length);
        FastPlayer[] states = play(now, origin, keys, yaws);
        Movement189 movement = new Movement189(plain[0]);
        for (int click = 0; click < keys.length; click++) {
            if (!ButtonRay.near(states[click], press.button, 0.0)) {
                continue;
            }
            for (double[] off : BESIDE) {
                FastPlayer at = states[click].copy();
                movement.setPosition(at, at.posX + off[0], at.posY, at.posZ + off[1]);
                if (sees(plain[Math.max(0, click - 1)], at)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean sees(FastWorld world, FastPlayer at) {
        return span(world, at) != null;
    }

    private List<Look> looks(FastWorld world, FastPlayer at, FastPlayer moving, int keys, float yaw) {
        List<Look> out = new ArrayList<Look>();
        double[] span = ButtonRay.facing(world, at, press.button);
        int count = (int) Math.ceil((span[1] - span[0]) / SCAN) + 1;
        double heading = yaw + EvenTurnsFit.side(keys);
        boolean empty = (keys & MOVES) == 0;
        boolean jumps = moving.onGround && (keys & FastMovement.JUMP) != 0;
        boolean[] seen = new boolean[count];
        for (int i = 0; i < count; i++) {
            float to = (float) (span[0] + i * SCAN);
            seen[i] = !Double.isNaN(ButtonRay.pitch(world, at, press.button, to, to));
        }
        for (int k = 0; k < SETS.length; k++) {
            int set = SETS[k];
            if (empty ? set != 0 : jumps && set != (keys & MOVES)) {
                continue;
            }
            double wanted = empty ? yaw : heading - EvenTurnsFit.side(set);
            double least = Double.POSITIVE_INFINITY;
            double at1 = 0.0;
            for (int i = 0; i < count; i++) {
                if (!seen[i]) {
                    continue;
                }
                double to = span[0] + i * SCAN;
                double off = EvenTurnsFit.turn(to, wanted);
                double inside = to + Math.max(-INSIDE, Math.min(INSIDE, off));
                double far = Math.abs(EvenTurnsFit.turn(inside, wanted));
                if (far < least) {
                    least = far;
                    at1 = inside;
                }
            }
            if (least < Double.POSITIVE_INFINITY) {
                out.add(new Look(keys & ~MOVES | set, at1, (empty ? 0.0 : set == 0 ? 90.0 : least) + LOSS[k]));
            }
        }
        Collections.sort(out, (x, y) -> Double.compare(x.loss, y.loss));
        return out.size() > LOOKS ? out.subList(0, LOOKS) : out;
    }

    private Pressed turned(FastWorld[] plain, FastWorld[] worlds, FastPlayer[] states, int[] keys, float[] yaws, int click, double bar) {
        FastWorld seen = plain[Math.max(0, click - 1)];
        int first = Math.max(0, click - 1);
        List<Look> before = click == 0 ? Collections.singletonList(new Look(0, origin.yaw, 0.0)) : looks(seen, states[click], states[first], keys[first], yaws[first]);
        List<Look> now = looks(seen, states[click], states[click], keys[click], yaws[click]);
        Pressed best = null;
        for (int lead : LEADS) {
            for (Look b : before) {
                for (Look c : now) {
                    Pressed next = turned(seen, worlds, states, keys, yaws, click, Math.max(0, first - lead), b, c);
                    best = next == null || next.cost >= (best == null ? bar : best.cost) ? best : next;
                }
            }
            if (best != null || lead >= first) {
                break;
            }
        }
        return best;
    }

    private Pressed turned(FastWorld seen, FastWorld[] worlds, FastPlayer[] states, int[] keys, float[] yaws, int click, int a, Look before, Look now) {
        int m = Math.min(keys.length, a + EvenTurnsFit.MOST);
        int n = m - a;
        EvenTurnsFit fit = new EvenTurnsFit(worlds, states);
        fit.goal = m == keys.length ? goal : null;
        fit.open = m == keys.length;
        fit.trace[0].copyFrom(states[a]);
        double from = a == 0 ? origin.yaw : yaws[a - 1];
        double last = from;
        for (int t = 0; t < n; t++) {
            Look look = a + t == click - 1 ? before : a + t == click ? now : null;
            fit.keys[t] = look == null ? keys[a + t] : look.keys;
            fit.yaw[t] = last + EvenTurnsFit.turn(last, look == null ? yaws[a + t] : look.yaw);
            last = fit.yaw[t];
        }
        fit.stay = Arrays.copyOf(fit.yaw, n);
        fit.heldFrom = click - 1 - a;
        fit.heldTo = click - a;
        int next = Math.min(m, keys.length - 1);
        if (!fit.fit(a, n, from, a == 0 ? 0 : keys[a - 1], yaws[next], keys[next], Double.MAX_VALUE, STEPS)) {
            return null;
        }
        int[] outKeys = keys.clone();
        float[] outYaws = yaws.clone();
        System.arraycopy(fit.keys, 0, outKeys, a, n);
        System.arraycopy(fit.cast, 0, outYaws, a, n);
        FastPlayer[] played = play(worlds, origin, outKeys, outYaws);
        double pitch = pitch(seen, played, outYaws, click);
        if (Double.isNaN(pitch) || !goal.reached(played[keys.length])) {
            return null;
        }
        return new Pressed(outKeys, outYaws, click, pitch, EvenTurnsFit.whole(origin.yaw, outKeys, outYaws), press);
    }

    public Pressed calm(FastWorld[] plain, Pressed route, long nanos, int threads, BooleanSupplier stop) {
        FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, route.click), route.keys.length);
        FastWorld seen = plain[Math.max(0, route.click - 1)];
        EvenTurns.Result out = EvenTurns.calm(worlds, origin, route.keys, route.yaws, goal, nanos, threads, stop,
                (states, yaws) -> !Double.isNaN(pitch(seen, states, yaws, route.click)));
        if (!out.calmer) {
            return route;
        }
        FastPlayer[] played = play(worlds, origin, out.keys, out.yaws);
        double pitch = pitch(seen, played, out.yaws, route.click);
        if (Double.isNaN(pitch) || !goal.reached(played[out.keys.length])) {
            return route;
        }
        return new Pressed(out.keys, out.yaws, route.click, pitch, EvenTurnsFit.whole(origin.yaw, out.keys, out.yaws), press);
    }

    public boolean holds(FastWorld[] plain, Pressed route) {
        FastWorld[] worlds = Arrays.copyOf(press.timeline(plain, route.click), route.keys.length);
        FastPlayer[] played = play(worlds, origin, route.keys, route.yaws);
        FastWorld seen = plain[Math.max(0, route.click - 1)];
        float last = route.click == 0 ? origin.yaw : route.yaws[route.click - 1];
        return goal.reached(played[route.keys.length]) && ButtonRay.hits(seen, played[route.click], last, route.pitch, press.button)
                && ButtonRay.hits(seen, played[route.click], route.yaws[route.click], route.pitch, press.button);
    }
}
