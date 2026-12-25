package de.legoshi.parkourcalc.core.route.hop;

final class HopNode {

    enum Kind { START, FLY, JUMP, LAND, BUMP, STEP, SLIDE, CLIMB, HANG }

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
    double drag;
    double wall = Double.NaN;
    int side = -1;
    boolean clamps;
    boolean jumps;
    boolean holds;
    boolean hits;
    boolean slow;
    boolean ends;
    HopRung left;
    boolean climbed;
    boolean coasts;
    int[] near;
    boolean fresh;
    int score;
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
            out.append(at.kind.name().charAt(0));
        }
        return out.toString();
    }
}
