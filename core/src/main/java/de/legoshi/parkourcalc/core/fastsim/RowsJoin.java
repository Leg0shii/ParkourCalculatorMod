package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

public final class RowsJoin {

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public String note = "";
    }

    private static final int TICKS = Integer.getInteger("pkc.join.ticks", 70);
    private static final double MOTION_WEIGHT = 5.0;
    private static final double HEIGHT = 1.0e-6;
    private static final int HOPS = Integer.getInteger("pkc.join.hops", 4);
    private static final int LONGEST_HOP = 45;
    private static final int LEAST_HOP = 3;
    private static final int LONGEST_RUN = 12;
    private static final int KEPT = Integer.getInteger("pkc.join.kept", 6);
    private static final int SPARE = 10;
    private static final int WIDTH = Integer.getInteger("pkc.join.width", 16);
    private static final int PLACES = 3;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.join.near", "1.5"));
    private static final int HOPPED = Integer.getInteger("pkc.join.hopped", 3);
    private static final int LONGEST_SPARE_HOP = 16;
    private static final int HOP_TURN = 6;
    private static final int[] HOP = {FastMovement.W | FastMovement.SPRINT, FastMovement.S, 0};
    private static final int HEADINGS = 24;
    private static final double CLOSER = 0.85;
    private static final double ALIKE = 0.02;
    private static final long NANOS = Long.getLong("pkc.join.nanos", 150_000_000L);
    private static final double[] BENDS = {0.0, -8.0, 8.0, -20.0, 20.0, -40.0, 40.0, -75.0, 75.0};
    private static final int FINER = 3;
    private static final double GLIDE = 2.0;
    private static final double SAME_END = 1.0e-3;
    private static final int[] GROUND = {FastMovement.W | FastMovement.SPRINT, FastMovement.W, FastMovement.S, 0};

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer[] states;
    private final int[] keys;
    private final float[] yaws;
    private final int tick;
    private final int under;
    private final Movement189 movement;
    private final FastPlayer trial = new FastPlayer();
    private final Result out = new Result();
    private long until;

    private RowsJoin(IntFunction<FastWorld> worlds, FastPlayer[] states, int[] keys, float[] yaws, int tick, int under) {
        this.worlds = worlds;
        this.movement = Movement189.on(worlds.apply(tick));
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
        this.tick = tick;
        this.under = under;
    }

    public static Result join(IntFunction<FastWorld> worlds, FastPlayer[] states, int[] keys, float[] yaws, FastPlayer at, int tick, int onto, int under) {
        RowsJoin own = new RowsJoin(worlds, states, keys, yaws, tick, under);
        own.run(at, onto);
        return own.out;
    }

    private void run(FastPlayer at, int onto) {
        until = RowsReturn.cpu() + NANOS;
        if (onto + 1 >= keys.length || !same(at, states[onto])) {
            out.note = "far";
            return;
        }
        List<Integer> places = new ArrayList<Integer>();
        for (int t = onto; t > 0 && places.size() < PLACES && tick + keys.length - t - LONGEST_RUN < under; t--) {
            if (t == onto || lands(t) && same(at, states[t]) && apart(at, states[t]) < Math.max(NEAR, apart(at, states[onto]))) {
                places.add(t);
            }
        }
        places.sort((a, b) -> Double.compare(apart(at, states[a]), apart(at, states[b])));
        List<Stand> roots = new ArrayList<Stand>();
        roots.add(new Stand(at, null, new int[0], new float[0], 0, 0.0));
        List<Integer> marks = new ArrayList<Integer>();
        List<List<Stand>> levels = new ArrayList<List<Stand>>();
        for (int place : places) {
            if (late() || direct(roots, place, levels, marks)) {
                return;
            }
        }
        for (int i = 0; i < levels.size(); i++) {
            int leaves = leaves(marks.get(i));
            if (late() || spare(levels.get(i), marks.get(i)) || leaves > marks.get(i) && spare(levels.get(i), leaves)) {
                return;
            }
        }
        for (int i = 0; i < levels.size() && !late(); i++) {
            List<Stand> hopped = hops(levels.get(i), marks.get(i));
            for (int k = 0; k < Math.min(HOPPED, hopped.size()); k++) {
                if (back(hopped.get(k), marks.get(i))) {
                    return;
                }
            }
            if (!hopped.isEmpty() && spare(hopped, marks.get(i))) {
                return;
            }
        }
    }

    private boolean direct(List<Stand> roots, int onto, List<List<Stand>> levels, List<Integer> marks) {
        List<Stand> beam = roots;
        int mark = onto;
        for (int hop = 0; !beam.isEmpty(); hop++) {
            int leaves = leaves(mark);
            Stand first = beam.get(0);
            if (leaves > mark && back(first, leaves) || back(first, mark)) {
                return true;
            }
            levels.add(beam);
            marks.add(mark);
            int next = landing(leaves);
            if (hop == HOPS || next < 0 || late()) {
                return false;
            }
            beam = follow(beam, mark, leaves, next);
            mark = next;
        }
        return false;
    }

    private boolean lands(int t) {
        return states[t].onGround && !states[t - 1].onGround;
    }

    private int leaves(int mark) {
        int t = mark;
        while (t + 1 < keys.length - 1 && t < mark + LONGEST_RUN && same(states[t + 1], states[mark])) {
            t++;
        }
        return t;
    }

    private boolean late() {
        return RowsReturn.cpu() > until;
    }

    private int landing(int mark) {
        for (int t = mark + LEAST_HOP; t < Math.min(keys.length - 1, mark + LONGEST_HOP); t++) {
            if (lands(t)) {
                return t;
            }
        }
        return -1;
    }

    private List<Stand> follow(List<Stand> beam, int mark, int leaves, int to) {
        List<Stand> found = new ArrayList<Stand>();
        for (Stand s : beam) {
            follow(s, mark, to, found);
            if (leaves > mark) {
                follow(s, leaves, to, found);
            }
        }
        found.sort((a, b) -> Double.compare(a.off, b.off));
        return thin(found, KEPT);
    }

    private void follow(Stand s, int mark, int to, List<Stand> found) {
        double[] best = {Double.POSITIVE_INFINITY, 0.0, 0.0};
        for (double a : BENDS) {
            for (double b : BENDS) {
                bent(s, mark, to, a, b, best, found);
            }
        }
        double step = 6.0;
        for (int fine = 0; fine < FINER && best[0] < Double.POSITIVE_INFINITY; fine++) {
            double a = best[1];
            double b = best[2];
            for (int k = 0; k < 9; k++) {
                if (k != 4) {
                    bent(s, mark, to, a + step * (k % 3 - 1), b + step * (k / 3 - 1), best, found);
                }
            }
            step *= 0.4;
        }
    }

    private void bent(Stand s, int mark, int to, double first, double second, double[] best, List<Stand> found) {
        int ticks = to - mark;
        FastPlayer p = trial;
        p.copyFrom(s.at);
        for (int t = 0; t < ticks; t++) {
            p.yaw = turned(mark, t, ticks, first, second);
            movement.world(worlds.apply(tick + s.ticks + t));
            movement.tick(p, keys[mark + t]);
            FastPlayer o = states[mark + t + 1];
            if (p.onGround != o.onGround || Math.abs(p.posY - o.posY) > HEIGHT || Math.abs(p.motionY - o.motionY) > HEIGHT || p.inWater != o.inWater) {
                return;
            }
        }
        double off = apart(p, states[to]);
        if (off < best[0]) {
            best[0] = off;
            best[1] = first;
            best[2] = second;
            float[] y = new float[ticks];
            for (int t = 0; t < ticks; t++) {
                y[t] = turned(mark, t, ticks, first, second);
            }
            found.add(new Stand(p.copy(), s, Arrays.copyOfRange(keys, mark, to), y, s.ticks + ticks, off));
        }
    }

    private float turned(int mark, int t, int ticks, double first, double second) {
        return (float) (yaws[mark + t] + (2 * t < ticks ? first : second));
    }

    private List<Stand> hops(List<Stand> roots, int mark) {
        FastPlayer aim = states[mark];
        List<Stand> found = new ArrayList<Stand>();
        for (Stand s : roots.subList(0, Math.min(HOPPED, roots.size()))) {
            int most = Math.min(LONGEST_SPARE_HOP, under - 1 - tick - s.ticks - keys.length + mark);
            double toward = Math.toDegrees(Math.atan2(s.at.posX - aim.posX, aim.posZ - s.at.posZ));
            for (double a : BENDS) {
                for (double b : BENDS) {
                    for (int key : HOP) {
                        hop(s, aim, most, (float) (toward + a), (float) (toward + b), key, found);
                    }
                }
            }
        }
        found.sort((a, b) -> Double.compare(a.off, b.off));
        return thin(found, WIDTH);
    }

    private void hop(Stand s, FastPlayer aim, int most, float first, float second, int then, List<Stand> found) {
        FastPlayer p = trial;
        p.copyFrom(s.at);
        int[] k = new int[Math.max(0, most)];
        float[] y = new float[k.length];
        for (int t = 0; t < most; t++) {
            boolean early = t < HOP_TURN;
            k[t] = t == 0 ? HOP[0] | FastMovement.JUMP : early ? HOP[0] : then;
            y[t] = early ? first : second;
            p.yaw = y[t];
            movement.world(worlds.apply(tick + s.ticks + t));
            movement.tick(p, k[t]);
            if (p.onGround) {
                if (t > 0 && same(p, aim)) {
                    found.add(new Stand(p.copy(), s, Arrays.copyOf(k, t + 1), Arrays.copyOf(y, t + 1), s.ticks + t + 1, apart(p, aim)));
                }
                return;
            }
        }
    }

    private boolean spare(List<Stand> roots, int mark) {
        FastPlayer aim = states[mark];
        List<Stand> beam = roots;
        double near = Double.POSITIVE_INFINITY;
        for (Stand s : roots) {
            near = Math.min(near, apart(s.at, aim));
        }
        for (int k = 0; k < SPARE && !beam.isEmpty(); k++) {
            List<Stand> next = new ArrayList<Stand>();
            for (Stand s : beam) {
                if (tick + s.ticks + 1 + keys.length - mark >= under) {
                    continue;
                }
                movement.world(worlds.apply(tick + s.ticks));
                for (int key : GROUND) {
                    for (int h = 0; h < (key == 0 ? 1 : HEADINGS); h++) {
                        float yaw = key == 0 ? s.at.yaw : (float) (h * 360.0 / HEADINGS - 180.0);
                        FastPlayer p = s.at.copy();
                        p.yaw = yaw;
                        movement.tick(p, key);
                        if (same(p, aim)) {
                            next.add(new Stand(p, s, new int[]{key}, new float[]{yaw}, s.ticks + 1, apart(p, aim)));
                        }
                    }
                }
            }
            next.sort((a, b) -> Double.compare(a.off, b.off));
            beam = thin(next, WIDTH);
            next.sort((a, b) -> Double.compare(before(a.at, aim), before(b.at, aim)));
            for (Stand s : thin(next, WIDTH)) {
                if (!beam.contains(s)) {
                    beam.add(s);
                }
            }
            for (Stand s : beam) {
                if (s.at.sprinting == aim.sprinting) {
                    if (s.off < CLOSER * near) {
                        near = s.off;
                        if (back(s, mark)) {
                            out.note += " spare " + (k + 1);
                            return true;
                        }
                    }
                    break;
                }
            }
            if (late()) {
                return false;
            }
        }
        return false;
    }

    private static List<Stand> thin(List<Stand> all, int most) {
        List<Stand> out = new ArrayList<Stand>();
        for (Stand s : all) {
            boolean fresh = true;
            for (Stand o : out) {
                fresh &= apart(o.at, s.at) > ALIKE || o.at.sprinting != s.at.sprinting;
            }
            if (fresh) {
                out.add(s);
            }
            if (out.size() == most) {
                break;
            }
        }
        return out;
    }

    private boolean back(Stand s, int to) {
        if (tick + s.ticks + keys.length - to >= under) {
            return false;
        }
        int most = Math.min(TICKS, keys.length - to - 1);
        FastWorld[] later = new FastWorld[most];
        for (int i = 0; i < most; i++) {
            later[i] = worlds.apply(tick + s.ticks + i);
        }
        RowsReturn.Result hit = RowsReturn.back(later, s.at.copy(), Arrays.copyOfRange(keys, to, to + most), Arrays.copyOfRange(yaws, to, to + most), Arrays.copyOfRange(states, to, to + most + 1), 1, most, Math.max(0L, until - RowsReturn.cpu()));
        out.note += (out.note.isEmpty() ? "" : " | ") + String.format(Locale.ROOT, "%d %.2f ", to, apart(s.at, states[to])) + hit.note;
        if (hit.keys == null && hit.closeKeys != null) {
            hit.keys = hit.closeKeys;
            hit.yaws = hit.closeYaws;
            hit.ticks = hit.closeKeys.length;
        }
        if (hit.keys == null) {
            return false;
        }
        out.keys = new int[s.ticks + keys.length - to];
        out.yaws = new float[out.keys.length];
        System.arraycopy(keys, to, out.keys, s.ticks, keys.length - to);
        System.arraycopy(yaws, to, out.yaws, s.ticks, keys.length - to);
        System.arraycopy(hit.keys, 0, out.keys, s.ticks, hit.ticks);
        System.arraycopy(hit.yaws, 0, out.yaws, s.ticks, hit.ticks);
        for (Stand p = s; p.before != null; p = p.before) {
            System.arraycopy(p.keys, 0, out.keys, p.before.ticks, p.keys.length);
            System.arraycopy(p.yaws, 0, out.yaws, p.before.ticks, p.keys.length);
        }
        return lands(s.at, s.ticks);
    }

    private boolean lands(FastPlayer from, int since) {
        FastPlayer p = trial;
        p.copyFrom(from);
        for (int t = since; t < out.keys.length; t++) {
            p.yaw = out.yaws[t];
            movement.world(worlds.apply(tick + t));
            movement.tick(p, out.keys[t]);
        }
        FastPlayer end = states[keys.length];
        if (Math.hypot(p.posX - end.posX, p.posZ - end.posZ) < SAME_END && Math.abs(p.posY - end.posY) < SAME_END) {
            return true;
        }
        out.keys = null;
        out.yaws = null;
        return false;
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) < HEIGHT && Math.abs(a.motionY - b.motionY) < HEIGHT;
    }

    private static double apart(FastPlayer a, FastPlayer b) {
        return Math.hypot(a.posX - b.posX, a.posZ - b.posZ) + MOTION_WEIGHT * Math.hypot(a.motionX - b.motionX, a.motionZ - b.motionZ);
    }

    private static double before(FastPlayer a, FastPlayer b) {
        return Math.hypot(a.posX + GLIDE * a.motionX - b.posX, a.posZ + GLIDE * a.motionZ - b.posZ);
    }

    private static final class Stand {
        final FastPlayer at;
        final Stand before;
        final int[] keys;
        final float[] yaws;
        final int ticks;
        final double off;

        Stand(FastPlayer at, Stand before, int[] keys, float[] yaws, int ticks, double off) {
            this.at = at;
            this.before = before;
            this.keys = keys;
            this.yaws = yaws;
            this.ticks = ticks;
            this.off = off;
        }
    }
}
