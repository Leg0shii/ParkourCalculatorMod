package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class WindowSides {

    static final class Side {
        private final int edge;
        private final double at;
        private final Side also;
        private final int first;
        private final int last;

        Side(int edge, double at) {
            this(edge, at, null, 0, Integer.MAX_VALUE);
        }

        Side(int edge, double at, Side also, int first, int last) {
            this.edge = edge;
            this.at = at;
            this.also = also;
            this.first = first;
            this.last = last;
        }

        void stops(FastWorld world, FastPlayer p, double fromX, double fromZ, int tick) {
            hits(true, world, p, fromX, fromZ, tick);
            hits(false, world, p, fromX, fromZ, tick);
        }

        boolean faces(int[] side) {
            return edge == (side[0] != 0 ? side[0] > 0 ? 0 : 1 : side[1] > 0 ? 2 : 3);
        }

        private boolean during(int tick) {
            return tick >= first && tick <= last;
        }

        private void hits(boolean alongX, FastWorld world, FastPlayer p, double fromX, double fromZ, int tick) {
            for (Side side = this; side != null; side = side.also) {
                if (side.edge < 2 == alongX && side.during(tick)) {
                    side.hit(world, p, fromX, fromZ);
                }
            }
        }

        private boolean opens(double[] obstacles, int at, FastPlayer p, boolean anywhere, int tick) {
            return during(tick) && Math.abs(obstacles[at + edge] - this.at) < SAME && (anywhere || past(edge < 2 ? p.posX : p.posZ) <= SAME)
                    || also != null && also.opens(obstacles, at, p, anywhere, tick);
        }

        private double past(double place) {
            return edge % 2 == 0 ? place - this.at : this.at - place;
        }

        private void hit(FastWorld world, FastPlayer p, double fromX, double fromZ) {
            boolean alongX = edge < 2;
            double from = alongX ? fromX : fromZ;
            double to = alongX ? p.posX : p.posZ;
            boolean crosses = edge % 2 == 0 ? from <= at + SAME && to > at : from >= at - SAME && to < at;
            if (!crosses || !stands(world, p.posY, alongX ? fromZ : p.posX)) {
                return;
            }
            p.collidedHorizontally = true;
            if (alongX) {
                p.posX = at;
                p.motionX = 0.0;
            } else {
                p.posZ = at;
                p.motionZ = 0.0;
            }
        }

        private boolean stands(FastWorld world, double feet, double across) {
            int near = WindowScene.floor(edge % 2 == 0 ? at + BODY_HALF : at - BODY_HALF);
            for (int y = WindowScene.floor(feet) - 1; y <= WindowScene.floor(feet + WindowScene.BODY); y++) {
                for (int along = near - 1; along <= near + 1; along++) {
                    for (int side = -1; side <= 1; side++) {
                        int beside = WindowScene.floor(across) + side;
                        int x = edge < 2 ? along : beside;
                        int z = edge < 2 ? beside : along;
                        BlockKind kind = world.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            double[] rect = WindowScene.grown(kind.boxes, q * 6, x, z);
                            if (Math.abs(rect[edge] - at) < SAME && y + kind.boxes[q * 6 + 1] < feet + WindowScene.BODY - SAME && y + kind.boxes[q * 6 + 4] > feet + SAME
                                    && across > rect[edge < 2 ? 2 : 0] && across < rect[edge < 2 ? 3 : 1]) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }
    }

    private static final double TOUCHES = 0.02;
    private static final double SAME = 1.0e-7;
    private static final double BODY_HALF = 0.3;
    private static final int MOST = 4;
    private static final int[] BOUND = {1, 0, 3, 2};
    private final List<Side> found = new ArrayList<Side>();
    boolean recording;
    boolean relaxed;
    Side passed;

    static Side joined(int edge, double at, Side also) {
        return joined(edge, at, also, 0, Integer.MAX_VALUE);
    }

    static Side joined(int edge, double at, Side also, int first, int last) {
        for (Side s = also; s != null; s = s.also) {
            if (s.edge == edge && Math.abs(s.at - at) < SAME && s.first <= last && first <= s.last) {
                return also;
            }
        }
        return new Side(edge, at, also, first, last);
    }

    List<Side> touched(WindowRows rows, WindowPlan plan) {
        found.clear();
        recording = true;
        try {
            rows.collect(plan);
        } finally {
            recording = false;
        }
        return new ArrayList<Side>(found);
    }

    void record(double[] obstacles, int count, double[] box, FastPlayer p) {
        for (int edge = 0; edge < BOUND.length; edge++) {
            double bound = box[BOUND[edge]];
            double at = edge < 2 ? p.posX : p.posZ;
            double left = edge % 2 == 0 ? bound - at : at - bound;
            for (int i = 0; i < count && left < TOUCHES; i++) {
                if (obstacles[i * 4 + edge] == bound) {
                    add(edge, bound);
                    break;
                }
            }
        }
    }

    private void add(int edge, double at) {
        for (Side s : found) {
            if (s.edge == edge && s.at == at) {
                return;
            }
        }
        if (found.size() < MOST) {
            found.add(new Side(edge, at));
        }
    }

    int without(double[] obstacles, boolean[] atFeet, int count, FastPlayer p, boolean stopped, int tick) {
        if (passed == null) {
            return count;
        }
        int kept = 0;
        for (int i = 0; i < count; i++) {
            if (!passed.opens(obstacles, i * 4, p, relaxed || !stopped, tick)) {
                System.arraycopy(obstacles, i * 4, obstacles, kept * 4, 4);
                atFeet[kept++] = atFeet[i];
            }
        }
        return kept;
    }
}
