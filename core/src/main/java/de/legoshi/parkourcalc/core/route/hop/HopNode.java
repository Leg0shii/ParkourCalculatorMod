package de.legoshi.parkourcalc.core.route.hop;

import java.util.Arrays;
import java.util.List;

final class HopNode {

    enum Kind { START, FLY, JUMP, LAND, BUMP, STEP, SLIDE, CLIMB, HANG, PRESS }

    final HopNode before;
    final Kind kind;
    final int tick;
    final double y;
    final double vy;
    final boolean ground;
    final HopPad pad;
    final HopRung rung;
    final HopShade shade;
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
    boolean shut;
    int tight;
    int held;
    boolean taken;
    int score;
    int far;
    HopSides sides;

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
    }

    HopNode copy(HopShade other) {
        HopNode out = new HopNode(before, kind, y, vy, ground, pad, rung, other);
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
        out.caught = caught;
        out.hits = hits;
        out.slow = slow;
        out.left = left;
        out.climbed = climbed;
        out.coasts = coasts;
        out.fresh = fresh;
        out.bumps = bumps;
        out.late = late;
        return out;
    }

    List<Object> state() {
        return Arrays.<Object>asList(tick, (float) y, (float) vy, ground, hits, slow, caught, climbed, coasts, pad, rung, left, ends);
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
