package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;
import java.util.List;

final class HopNode {

    enum Kind { START, FLY, JUMP, LAND, BUMP, STEP, EDGE, SLIDE, CLIMB, HANG, PRESS, SWIM }

    static final class Anchor {
        final FastPlayer player;
        final int[] keys;
        final float[] yaws;

        Anchor(FastPlayer player, int[] keys, float[] yaws) {
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    final HopNode before;
    final Kind kind;
    final int tick;
    final double y;
    final double vy;
    final boolean ground;
    final HopPad pad;
    final HopRung rung;
    final HopShade shade;
    HopScene scene;
    HopNode home;
    double[][] over;
    double[][] into;
    double push;
    double calm;
    double drag;
    double wall = Double.NaN;
    int side = -1;
    boolean clamps;
    boolean jumps;
    boolean holds;
    boolean rises;
    double[] flow;
    double[] shore;
    boolean caught;
    boolean hits;
    boolean slow;
    boolean ends;
    HopRung left;
    boolean climbed;
    boolean coasts;
    int[] near;
    boolean fresh;
    int bumps;
    int late;
    int doubt;
    final int odd;
    boolean shut;
    int tight;
    int held;
    boolean taken;
    boolean rests;
    int score;
    int far;
    HopSides sides;
    boolean vague;
    volatile List<double[][]> proofs;
    private final HopNode root;
    HopTimes.State[] times;
    Anchor anchor;
    int asked;

    HopNode(HopNode before, Kind kind, double y, double vy, boolean ground, HopPad pad, HopRung rung, HopShade shade) {
        this.before = before;
        this.kind = kind;
        this.tick = before == null ? 0 : before.tick + 1;
        this.y = y;
        this.vy = vy;
        this.ground = ground;
        this.pad = pad;
        this.rung = rung;
        this.shade = shade;
        this.held = before == null ? 0 : before.held;
        boolean touches = kind == Kind.PRESS && before.kind != Kind.PRESS;
        this.odd = (before == null ? 0 : before.odd) + (touches || kind == Kind.EDGE ? 1 : 0);
        this.times = before == null ? null : before.times;
        this.root = before == null || before.anchor != null ? before : before.root;
    }

    int rank() {
        return score + late + doubt;
    }

    HopNode copy(HopShade other) {
        HopNode out = new HopNode(before, kind, y, vy, ground, pad, rung, other);
        out.scene = scene;
        out.home = home;
        out.over = over;
        out.into = into;
        out.push = push;
        out.calm = calm;
        out.drag = drag;
        out.wall = wall;
        out.side = side;
        out.clamps = clamps;
        out.jumps = jumps;
        out.holds = holds;
        out.rises = rises;
        out.flow = flow;
        out.shore = shore;
        out.caught = caught;
        out.hits = hits;
        out.slow = slow;
        out.left = left;
        out.climbed = climbed;
        out.coasts = coasts;
        out.fresh = fresh;
        out.bumps = bumps;
        out.late = late;
        out.times = times;
        out.anchor = anchor;
        return out;
    }

    int place() {
        return ground && pad != null ? pad.id : rung != null ? rung.id : flow != null ? HopWater.PLACE : HopPad.NONE;
    }

    HopNode root() {
        return root;
    }

    HopNode home() {
        boolean touches = ground && pad != null || rung != null || flow != null;
        return before == null || touches && place() != before.home.place() ? this : before.home;
    }

    boolean stays() {
        return rung != null && before != null && before.rung != null && before.rung.id == rung.id;
    }

    private boolean drifts() {
        for (HopNode at = this; at != null && (at.flow != null || !at.ground && at.rung == null); at = at.before) {
            if (at.flow != null) {
                return true;
            }
        }
        return false;
    }

    List<Object> state() {
        return Arrays.<Object>asList(tick, drifts() ? Math.round(y * 4) : (Object) (float) y, drifts() ? Math.round(vy * 5) : (Object) (float) vy, ground, hits, slow, caught, climbed, coasts, pad, rung, left, ends, before == null ? null : before.scene, root == null ? null : root.anchor);
    }

    int tight() {
        int out = 0;
        for (HopNode at = this; at != null; at = at.before) {
            out += at.tight;
        }
        return out;
    }

    boolean isShut() {
        for (HopNode at = this; at != null; at = at.before) {
            if (at.shut) {
                return true;
            }
        }
        return false;
    }

    HopNode[] line() {
        HopNode[] out = new HopNode[tick + 1];
        for (HopNode at = this; at != null; at = at.before) {
            out[at.tick] = at;
        }
        return out;
    }

    String text() {
        StringBuilder out = new StringBuilder();
        for (HopNode at : line()) {
            out.append(at.kind.name().charAt(at.kind == Kind.PRESS ? 1 : 0));
        }
        return out.toString();
    }
}
