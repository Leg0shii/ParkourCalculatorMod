package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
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
        final FastWorld rising;
        final FastWorld falling;

        Ladder(int normalX, int normalZ, double wall, double[] cell, FastWorld rising, FastWorld falling) {
            this.normalX = normalX;
            this.normalZ = normalZ;
            this.wall = wall;
            this.cell = cell;
            this.rising = rising;
            this.falling = falling;
        }
    }

    final double height;
    final double x;
    final double z;
    final List<double[]> rects = new ArrayList<double[]>();
    BlockKind kind;
    int cell;
    int ground;
    Exit exit = Exit.END;
    FastWorld plane;
    FastWorld planeInReal;
    FastWorld open;
    Ceiling ceiling;
    Ladder ladder;
    WindowContact lower;
    double bumpHeight = Double.NaN;
    double bumpMotion;

    WindowContact(double x, double height, double z) {
        this.x = x;
        this.height = height;
        this.z = z;
    }

    boolean supported() {
        return kind != null;
    }

    boolean bumpsAtTakeoff() {
        return !Double.isNaN(bumpHeight);
    }

    boolean slippery() {
        return kind.slipperiness != 0.6F;
    }

    WindowContact copy() {
        try {
            return (WindowContact) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
