package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class PlanEdge {

    static final byte FREE = 0;
    static final byte REST = 1;
    static final byte UP = 2;
    static final byte DOWN = 3;
    private static final double INERTIA = 0.005;
    private static final double SLOW = INERTIA - 1.0e-7;
    private static final double SLIDE = 0.15F - 1.0e-9;
    private static final boolean GLIDES = PlanMovesRare.on("edgeGlides");
    private static final double SNEAKING = 0.3 * 0.98 * Math.sqrt(2.0);
    private static final double GROUND_DRAG = 0.546;
    private static final double AIR_DRAG = 0.91;
    private static final double RUNNING = 0.13;
    private static final double WALK_FACTOR = 0.16277136;
    private static final double LEAP_PUSH = 0.2;
    private static final double STRAIGHT = 0.98;
    private static final double LEAST = 1.0e-7;
    private static final double SAME = 1.0e-7;
    private static final int PASSES = 8;
    private static final int STEPS_PER_WORK = 5;
    private static final double HALF = 0.3F;
    private static final double REACH = 0.8;
    private static final double FAR_OFF = 0.5;
    private static final int PRESS_ROUNDS = 4;
    private static final double PRESS = 1.0e-3;
    private static final double TOUCH = 1.0e-4;
    private static final double ASIDE = 0.01;

    static final class Part {
        final WindowRollout rollout;
        final WindowRows rows;
        final WindowPlan plan;
        final WindowScene scene;
        int from;

        Part(WindowScene scene, WindowRollout rollout, WindowRows rows, WindowPlan plan) {
            this.scene = scene;
            this.rollout = rollout;
            this.rows = rows;
            this.plan = plan;
            rows.margin = 0.0;
        }
    }

    static final class Found {
        double room = -Double.MAX_VALUE;
        double[] thrustX;
        double[] thrustZ;
        double[] pullX;
        double[] pullZ;
        double[] x;
        double[] z;
        double[] motionX;
        double[] motionZ;
        byte[] cuts;
        double[] weight;
    }

    final List<Part> parts;
    final int n;
    final PlanEdgeCone cone;
    final double[] radius;
    final double[] straight;
    private final double[] dragX;
    private final double[] dragZ;
    private final boolean[] stopX;
    private final boolean[] stopZ;
    private final double[] wallX;
    private final double[] wallZ;
    private final boolean[] slides;
    private final double[] into;
    private final double[] full;
    private final double[] before;
    private final boolean[] chosen;
    private final double[] homeX;
    private final double[] homeZ;

    PlanEdge(List<Part> parts) {
        this.parts = parts;
        int ticks = 0;
        for (Part p : parts) {
            p.from = ticks;
            ticks += p.rollout.length;
        }
        n = ticks;
        cone = new PlanEdgeCone(n);
        radius = cone.radius;
        straight = new double[n];
        dragX = new double[n];
        dragZ = new double[n];
        stopX = cone.stop[0];
        stopZ = cone.stop[1];
        wallX = cone.wall[0];
        wallZ = cone.wall[1];
        slides = new boolean[n];
        into = new double[n];
        full = new double[n];
        before = new double[n];
        chosen = new boolean[n];
        homeX = new double[n + 1];
        homeZ = new double[n + 1];
        FastPlayer s = parts.get(0).rollout.states[0];
        cone.start[0] = s.posX;
        cone.start[1] = s.posZ;
        cone.speed[0] = Math.abs(s.motionX) < INERTIA ? 0.0 : s.motionX;
        cone.speed[1] = Math.abs(s.motionZ) < INERTIA ? 0.0 : s.motionZ;
        double[] link = new double[6];
        for (Part part : parts) {
            WindowRollout r = part.rollout;
            for (int i = 0; i < r.length; i++) {
                int g = part.from + i;
                FastPlayer a = r.states[i];
                FastPlayer b = r.states[i + 1];
                r.link(i, link);
                stopX[g] = link[2] == 0.0;
                stopZ[g] = link[3] == 0.0;
                wallX[g] = b.posX;
                wallZ[g] = b.posZ;
                slides[g] = (b.medium & Movement189.MEDIUM_LADDER) != 0;
                dragX[g] = drag(a, a.posX, b.posX, b.motionX, stopX[g]);
                dragZ[g] = drag(a, a.posZ, b.posZ, b.motionZ, stopZ[g]);
                push(r, i, g, Far.of(link[4], link[5]));
                full[g] = radius[g];
                cone.glide[0][g] = glide(g, a.motionX, b.posX - a.posX, stopX[g]);
                cone.glide[1][g] = glide(g, a.motionZ, b.posZ - a.posZ, stopZ[g]);
                if (stopX[g] != stopZ[g] && !slides[g] && straight[g] == 0.0) {
                    before[g] = stopX[g] ? a.posX : a.posZ;
                    chosen[g] = r.stop != null;
                    into(g, stopX[g] ? link[4] : link[5], stopX[g] ? b.posX - a.posX - a.motionX : b.posZ - a.posZ - a.motionZ);
                }
            }
        }
        places(homeX, homeZ);
    }

    void along(double[] x, double[] z) {
        System.arraycopy(x, 0, homeX, 0, n + 1);
        System.arraycopy(z, 0, homeZ, 0, n + 1);
    }

    private void into(int g, double push, double rest) {
        into[g] = Math.signum(push);
        if (!chosen[g]) {
            return;
        }
        double needed = Math.max(0.0, into[g] * rest) + (g == 0 ? TOUCH : ASIDE);
        radius[g] = into[g] == 0.0 || needed >= full[g] ? radius[g] : Math.sqrt(full[g] * full[g] - needed * needed);
    }

    private void staysNear(int g, double from) {
        if (chosen[g] && into[g] != 0.0 && g > 0 && !(stopX[g] ? stopX : stopZ)[g - 1]) {
            cone.row(g, stopX[g] ? 0 : 1, false, -into[g], ASIDE - into[g] * from);
        }
    }

    double wayIntoWall(Found f, int j) {
        if (into[j] == 0.0) {
            return Double.NaN;
        }
        double along = stopX[j] ? f.thrustZ[j] : f.thrustX[j];
        double against = into[j] * Math.sqrt(Math.max(0.0, full[j] * full[j] - along * along));
        return Angles.deg(stopX[j] ? Math.atan2(-against, along) : Math.atan2(-along, against));
    }

    boolean onLadder() {
        for (int g = 0; g < n; g++) {
            if (slides[g]) {
                return true;
            }
        }
        return false;
    }

    private double glide(int g, double motion, double move, boolean stops) {
        boolean glides = GLIDES && slides[g] && !stops && Math.abs(move) >= SLIDE && Math.abs(motion) >= SLIDE + radius[g];
        return glides ? Math.copySign(0.15F, motion) : 0.0;
    }

    private void staysFast(int g, int axis) {
        double glide = cone.glide[axis][g];
        if (glide != 0.0 && g > 0) {
            speed(g - 1, axis, -Math.signum(glide), -(SLIDE + radius[g]) / (axis == 0 ? dragX : dragZ)[g - 1]);
        }
    }

    private static double drag(FastPlayer a, double from, double to, double motion, boolean stops) {
        double plain = a.onGround ? 0.6F * 0.91F : 0.91F;
        double seen = Math.abs(to - from) > 1.0e-3 ? motion / (to - from) : plain;
        return stops || Math.abs(seen - plain) < 1.0e-3 ? plain : seen;
    }

    private void push(WindowRollout r, int i, int g, double seen) {
        FastPlayer a = r.states[i];
        int keys = r.keys[i];
        boolean moves = (keys & (FastMovement.W | FastMovement.A)) != 0;
        double part = (keys & FastMovement.SNEAK) != 0 ? SNEAKING : (keys & FastMovement.A) != 0 && (keys & FastMovement.W) != 0 ? 1.0 : STRAIGHT;
        double push;
        if (!moves) {
            push = 0.0;
        } else if (a.onGround) {
            double drag = stopX[g] ? dragZ[g] : dragX[g];
            push = part * RUNNING * WALK_FACTOR / (drag * drag * drag);
            if ((keys & FastMovement.JUMP) != 0) {
                straight[g] = LEAP_PUSH;
                push += LEAP_PUSH;
            }
            boolean free = !stopX[g] && !stopZ[g];
            push = free && Math.abs(push - seen) > 1.0e-3 ? seen : push;
        } else {
            push = part * a.jumpMovementFactor;
        }
        radius[g] = Math.max(LEAST, push);
    }

    private void places(double[] x, double[] z) {
        for (Part p : parts) {
            for (int i = 0; i <= p.rollout.length; i++) {
                x[p.from + i] = p.rollout.states[i].posX;
                z[p.from + i] = p.rollout.states[i].posZ;
            }
        }
    }

    private void show(double[] x, double[] z) {
        for (Part p : parts) {
            for (int i = 0; i <= p.rollout.length; i++) {
                p.rollout.states[i].posX = x[p.from + i];
                p.rollout.states[i].posZ = z[p.from + i];
            }
        }
    }

    private void chain(byte[] cuts) {
        for (int g = 0; g < n; g++) {
            cone.keep[0][g] = g == 0 || stopX[g - 1] || cuts[2 * g] == REST ? 0.0 : dragX[g - 1];
            cone.keep[1][g] = g == 0 || stopZ[g - 1] || cuts[2 * g + 1] == REST ? 0.0 : dragZ[g - 1];
        }
    }

    private void rows(byte[] cuts) {
        cone.begin();
        for (int g = 0; g < n; g++) {
            if (slides[g]) {
                speed(g, 0, 1.0, SLIDE);
                speed(g, 0, -1.0, SLIDE);
                speed(g, 1, 1.0, SLIDE);
                speed(g, 1, -1.0, SLIDE);
                staysFast(g, 0);
                staysFast(g, 1);
            }
        }
        for (int g = 1; g < n; g++) {
            for (int axis = 0; axis < 2; axis++) {
                byte cut = cuts[2 * g + axis];
                double drag = (axis == 0 ? dragX : dragZ)[g - 1];
                if (cut == REST) {
                    speed(g - 1, axis, 1.0, SLOW / drag);
                    speed(g - 1, axis, -1.0, SLOW / drag);
                } else if (cut == UP) {
                    speed(g - 1, axis, -1.0, -INERTIA / drag);
                } else if (cut == DOWN) {
                    speed(g - 1, axis, 1.0, -INERTIA / drag);
                }
            }
        }
        for (int g = 0; g < n; g++) {
            staysNear(g, before[g]);
        }
        for (Part p : parts) {
            keepsOff(p);
            p.rows.collect(p.plan);
            for (int k = 0; k < p.rows.count; k++) {
                int t = p.from + p.rows.tick[k];
                boolean x = p.rows.normalX[k] != 0.0;
                double normal = x ? p.rows.normalX[k] : p.rows.normalZ[k];
                FastPlayer at = p.rollout.states[p.rows.tick[k]];
                double bound = normal * (x ? at.posX : at.posZ) - p.rows.value[k];
                if (t < 1 || (x ? stopX : stopZ)[t - 1]) {
                    continue;
                }
                cone.row(t, x ? 0 : 1, false, normal, bound);
            }
        }
    }

    private static boolean climbs(Part p, int t) {
        int now = p.rollout.climbsTo[t];
        int before = p.rollout.climbsTo[t - 1];
        return (now >= 0 || before >= 0) && p.plan.contact(now >= 0 ? now : before).climbedTo;
    }

    private void keepsOff(Part p) {
        for (int t = 1; t <= p.rollout.length; t++) {
            if (!climbs(p, t)) {
                continue;
            }
            FastPlayer a = p.rollout.states[t - 1];
            FastPlayer b = p.rollout.states[t];
            FastWorld world = p.scene.at(p.rows.offset + t - 1);
            int low = WindowScene.floor(b.posY) - 1;
            int high = WindowScene.floor(b.posY + WindowScene.BODY);
            for (int bx = WindowScene.floor(b.posX - REACH); bx <= WindowScene.floor(b.posX + REACH); bx++) {
                for (int bz = WindowScene.floor(b.posZ - REACH); bz <= WindowScene.floor(b.posZ + REACH); bz++) {
                    for (int by = low; by <= high; by++) {
                        BlockKind kind = world.at(bx, by, bz);
                        for (int k = 0; k < kind.boxCount; k++) {
                            double[] c = kind.boxes;
                            if (by + c[6 * k + 1] < b.posY + WindowScene.BODY - 1.0e-6 && by + c[6 * k + 4] > b.posY + 1.0e-6) {
                                keepsOff(p, t, a, b, bx + c[6 * k] - HALF, bx + c[6 * k + 3] + HALF, bz + c[6 * k + 2] - HALF, bz + c[6 * k + 5] + HALF);
                            }
                        }
                    }
                }
            }
        }
    }

    private void keepsOff(Part p, int t, FastPlayer a, FastPlayer b, double west, double east, double north, double south) {
        double alongX = Math.max(west - b.posX, b.posX - east);
        if (alongX < Math.max(north - a.posZ, a.posZ - south)) {
            keepsOff(p, t - 1, a, false, north, south);
        } else {
            keepsOff(p, t, b, true, west, east);
        }
        if (alongX < Math.max(north - b.posZ, b.posZ - south)) {
            keepsOff(p, t, b, false, north, south);
        } else {
            keepsOff(p, t, b, true, west, east);
        }
    }

    private void keepsOff(Part p, int t, FastPlayer at, boolean x, double low, double high) {
        double here = x ? at.posX : at.posZ;
        boolean under = low - here > here - high;
        if ((under ? low - here : here - high) > FAR_OFF || t == 0 || (x ? stopX : stopZ)[p.from + t - 1]) {
            return;
        }
        double normal = under ? 1.0 : -1.0;
        if (measures) {
            off = Math.max(off, normal * (here - (under ? low : high)));
            return;
        }
        int g = p.from + t;
        cone.row(g, x ? 0 : 1, false, normal, normal * (under ? low : high));
    }

    private double off;
    private boolean measures;

    private void speed(int g, int axis, double sign, double most) {
        if ((axis == 0 ? stopX : stopZ)[g] || cone.glide[axis][g] != 0.0) {
            return;
        }
        cone.row(g + 1, axis, true, sign, most);
    }

    private double shown() {
        off = -Double.MAX_VALUE;
        measures = true;
        for (Part p : parts) {
            keepsOff(p);
        }
        measures = false;
        double most = off;
        for (Part p : parts) {
            p.rows.collect(p.plan);
            for (int k = 0; k < p.rows.count; k++) {
                boolean x = p.rows.normalX[k] != 0.0;
                if (!(x ? stopX : stopZ)[p.from + p.rows.tick[k] - 1]) {
                    most = Math.max(most, p.rows.value[k]);
                }
            }
        }
        return -most;
    }

    Found settle(byte[] cuts, double[] fromX, double[] fromZ, double giveUpUnder) {
        chain(cuts);
        show(fromX == null ? homeX : fromX, fromZ == null ? homeZ : fromZ);
        Found best = new Found();
        int gaveUp = 0;
        double[] x = new double[n + 1];
        double[] z = new double[n + 1];
        for (int pass = 0; pass < PASSES; pass++) {
            rows(cuts);
            double room = cone.solve(giveUpUnder);
            System.arraycopy(cone.places()[0], 0, x, 0, n + 1);
            System.arraycopy(cone.places()[1], 0, z, 0, n + 1);
            show(x, z);
            double real = Math.min(room, shown());
            if (real > best.room) {
                best.room = real;
                best.thrustX = cone.thrust[0].clone();
                best.thrustZ = cone.thrust[1].clone();
                double[][] pulls = cone.pulls();
                best.pullX = pulls[0];
                best.pullZ = pulls[1];
                best.x = x.clone();
                best.z = z.clone();
                best.cuts = cuts.clone();
                best.weight = Arrays.copyOf(cone.weight, cone.rows);
                best.motionX = motions(cone.moves()[0], dragX);
                best.motionZ = motions(cone.moves()[1], dragZ);
            }
            gaveUp += cone.gaveUp ? 1 : 0;
            if (real >= room - SAME || gaveUp > 1) {
                break;
            }
        }
        return best;
    }

    Found pressed(Found f, double keep) {
        Found best = f;
        for (int round = 0; round < PRESS_ROUNDS; round++) {
            for (int j = 0; j < n; j++) {
                double size = Far.of(best.thrustX[j], best.thrustZ[j]);
                cone.aim[0][j] = size < LEAST ? 0.0 : PRESS * best.thrustX[j] / size;
                cone.aim[1][j] = size < LEAST ? 0.0 : PRESS * best.thrustZ[j] / size;
            }
            cone.mostRoom = keep * f.room;
            Found next = settle(f.cuts, best.x, best.z, -1.0);
            if (next.thrustX == null || next.room < 0.0) {
                break;
            }
            best = next;
        }
        Arrays.fill(cone.aim[0], 0.0);
        Arrays.fill(cone.aim[1], 0.0);
        cone.mostRoom = PlanEdgeCone.MOST_ROOM;
        return best;
    }

    double share(Found f, int j) {
        return Far.of(f.thrustX[j], f.thrustZ[j]) / radius[j];
    }

    private double[] motions(double[] move, double[] drag) {
        double[] out = new double[n + 1];
        for (int g = 0; g < n; g++) {
            out[g + 1] = drag[g] * move[g + 1];
        }
        return out;
    }

    long work() {
        return (long) cone.steps * n / STEPS_PER_WORK;
    }

    List<int[]> slow(Found f, double under) {
        List<int[]> out = new ArrayList<int[]>();
        for (int g = 1; g < n; g++) {
            for (int axis = 0; axis < 2; axis++) {
                double v = Math.abs((axis == 0 ? f.motionX : f.motionZ)[g]);
                boolean stops = (axis == 0 ? stopX : stopZ)[g - 1] || (axis == 0 ? stopX : stopZ)[g];
                if (!stops && f.cuts[2 * g + axis] == FREE && v < under) {
                    out.add(new int[]{g, axis});
                }
            }
        }
        return out;
    }

    boolean moves(Found f, int g, int axis) {
        return Math.abs((axis == 0 ? f.motionX : f.motionZ)[g]) >= INERTIA;
    }
}
