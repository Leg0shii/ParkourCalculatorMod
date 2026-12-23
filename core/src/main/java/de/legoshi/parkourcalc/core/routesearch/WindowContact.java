package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class WindowContact implements Cloneable {

    enum Exit { JUMP, WALK, STEP, END }

    static final class Ceiling {
        final double feet;
        final List<double[]> rects;
        final FastWorld phantom;
        final FastWorld real;

        Ceiling(double feet, List<double[]> rects, FastWorld phantom, FastWorld real) {
            this.feet = feet;
            this.rects = rects;
            this.phantom = phantom;
            this.real = real;
        }
    }

    static final class Ladder {
        final int normalX;
        final int normalZ;
        final double wall;
        final double[] cell;
        final FastWorld approach;
        final FastWorld threshold;
        final FastWorld rising;
        final FastWorld falling;
        final int entry;
        final boolean[] sneaks;
        Ladder freeEntry;
        FastWorld bare;
        PlanLadder plan;
        PlanPool water;
        int key = FastMovement.SNEAK;
        int since;
        double touchHeight;
        double[] dry;

        Ladder(int normalX, int normalZ, double wall, double[] cell, FastWorld approach, FastWorld threshold,
               FastWorld rising, FastWorld falling, int entry, boolean[] sneaks) {
            this.normalX = normalX;
            this.normalZ = normalZ;
            this.wall = wall;
            this.cell = cell;
            this.approach = approach;
            this.threshold = threshold;
            this.rising = rising;
            this.falling = falling;
            this.entry = entry;
            this.sneaks = sneaks;
        }

        Ladder sneaking(boolean[] pattern) {
            Ladder out = new Ladder(normalX, normalZ, wall, cell, approach, threshold, rising, falling, entry, pattern);
            out.freeEntry = freeEntry;
            return out;
        }

        boolean wet() {
            return plan != null && plan.wet();
        }

        double[] touch() {
            if (plan == null) {
                return cell;
            }
            double[] t = plan.wholeAt(touchHeight);
            return new double[]{t[0], t[1], t[0], t[1]};
        }

        boolean entersFreely() {
            return freeEntry == null;
        }

        boolean sneaksAt(int tick) {
            return sneaks.length > 0 && sneaks[Math.min(tick, sneaks.length - 1)];
        }
    }

    final double height;
    final double x;
    final double z;
    List<double[]> rects = new ArrayList<double[]>();
    final List<double[]> bounces = new ArrayList<double[]>();
    BlockKind kind;
    float slip = PlanGrip.PLAIN;
    List<double[]> foreign;
    FastWorld roofed;
    int cell;
    int ground;
    Exit exit = Exit.END;
    FastWorld plane;
    FastWorld planeInReal;
    FastWorld planeOverReal;
    FastWorld open;
    Ceiling ceiling;
    Ladder ladder;
    WindowContact lower;
    boolean endsAtGrab;
    boolean climbedTo;
    int release;
    int slack = -1;
    int slipAt = -1;
    int slipTo = -1;
    boolean[] jumps = new boolean[0];
    boolean[] kicks = new boolean[0];
    PlanLadder kicked;
    PlanLadder grip;
    PlanLadder beside;
    PlanLadder then;
    PlanLadder[] sides;
    int turn = Integer.MAX_VALUE;
    int thenTurn = Integer.MAX_VALUE;
    FastWorld drained;
    FastWorld flooded;
    double bumpHeight = Double.NaN;
    double bumpMotion;
    PlanHop hop;
    long brushed;
    long sneaked;
    long strokes;
    boolean wades;
    boolean quiet;
    boolean passes;
    double[] rung;
    FastWorld rungs;

    WindowContact(double x, double height, double z) {
        this.x = x;
        this.height = height;
        this.z = z;
    }

    boolean supported() {
        return kind != null || endsAtGrab;
    }

    boolean grabsBare() {
        return ladder != null && ladder.bare != null;
    }

    boolean catchesDry() {
        return climbedTo && endsAtGrab && !ladder.wet();
    }

    boolean bumpsAtTakeoff() {
        return !Double.isNaN(bumpHeight);
    }

    boolean brushes(int tick) {
        return tick < Long.SIZE && (brushed >> tick & 1L) != 0L;
    }

    boolean swims(int tick) {
        return tick < Long.SIZE && (strokes >> tick & 1L) != 0L;
    }

    boolean sneaks(int tick) {
        return tick < Long.SIZE && (sneaked >> tick & 1L) != 0L;
    }

    PlanLadder faceAt(int tick) {
        return then != null && tick >= thenTurn ? then : beside != null && tick >= turn ? beside : grip;
    }

    PlanLadder fallsPast(FastPlayer p) {
        for (int i = -1; sides != null && i < sides.length; i++) {
            PlanLadder ladder = i < 0 ? beside : sides[i];
            if (ladder != null && !ladder.wet() && ladder.covers(p)) {
                return ladder;
            }
        }
        return null;
    }

    boolean slippery() {
        return slip != PlanGrip.PLAIN;
    }

    WindowContact copy() {
        try {
            return (WindowContact) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
