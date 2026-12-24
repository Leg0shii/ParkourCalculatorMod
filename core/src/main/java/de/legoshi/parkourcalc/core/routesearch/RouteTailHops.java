package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteTailHops {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int LEAP = RUN | FastMovement.JUMP;
    private static final float SLANT = 45.0F;
    private static final double SAME = 0.01;
    private static final double LEAST = 1.0e-6;
    private static final double CELL = 0.015;
    private static final double DEEP = 1.0;
    private static final double SHORT = 10.0;
    private static final double TICK = 4.0e-4;
    private static final double FASTER = 1.0e6;
    private static final int LONGEST = 160;
    private static final int LONGEST_RUN = 14;
    private static final int MOST_STAY = 8;
    private static final int THROWS = Integer.getInteger("hx.THROWS", 1500);
    private static final int PARENTS = Integer.getInteger("hx.PARENTS", 40);
    private static final int CHILDREN = Integer.getInteger("hx.CHILDREN", 40);
    private static final int MOST_ALIKE = Integer.getInteger("hx.MOST_ALIKE", 8);
    private static final int ROUNDS = 40;
    private static final int AFTER = 8;
    private static final int WIDE_ALIKE = Integer.getInteger("hx.WIDE_ALIKE", 8);
    private static final int WIDE_ROUNDS = Integer.getInteger("hx.WIDE_ROUNDS", 0);
    private static final int MOST_IDLE = Integer.getInteger("hx.MOST_IDLE", 8);
    private static final double LEAST_GAIN = 0.01;
    private static final double[] WIDTHS = Boolean.getBoolean("hx.fine") ? new double[]{24.0, 8.0, 2.5, 0.8, 0.2} : new double[]{24.0, 8.0, 2.5, 0.8};
    private static final double WIDE = 50.0;

    private static final int BACK = 0;
    private static final int FORTH = 1;
    private static final int FIRST = 2;
    private static final int FIRST_BEND = 3;
    private static final int GROUND = 4;
    private static final int SECOND = 5;
    private static final int SECOND_BEND = 6;
    private static final int ANGLES = 7;

    private static final int BACK_TICKS = 0;
    private static final int FORTH_TICKS = 1;
    private static final int FIRST_BEGINS = 2;
    private static final int FIRST_LASTS = 3;
    private static final int STAY = 4;
    private static final int SECOND_BEGINS = 5;
    private static final int SECOND_LASTS = 6;
    private static final int COUNTS = 7;
    private static final int[] MOST = {LONGEST_RUN, LONGEST_RUN, 10, 14, MOST_STAY, 10, 14};

    private static final class Try {
        final double[] angles;
        final int[] counts;
        final boolean[] slants;
        double miss = Double.POSITIVE_INFINITY;
        int ticks;
        double takeoffX;
        double takeoffZ;

        Try(double[] angles, int[] counts, boolean[] slants) {
            this.angles = angles;
            this.counts = counts;
            this.slants = slants;
        }

        double value() {
            return miss == 0.0 ? ticks - FASTER : miss + TICK * ticks;
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final List<AABB> between;
    private final AABB target;
    private final List<AABB> aims;
    private final List<AABB> last;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final Random random;
    private final int[] keys = new int[LONGEST];
    private final float[] yaws = new float[LONGEST];
    private final double[] onward;
    private final long most;
    private int ticks;
    private double takeoffX;
    private double takeoffZ;
    long work;
    double miss = Double.POSITIVE_INFINITY;
    RouteTailRun.Arrival closest;

    RouteTailHops(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> between, AABB target, int seed, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.between = between;
        this.target = target;
        this.aims = inside(between);
        this.last = inside(Collections.singletonList(target));
        this.stopped = stopped;
        this.most = most;
        this.movement = Movement189.on(worlds.apply(0));
        this.random = new Random(seed);
        AABB middle = between.get(0);
        this.onward = new double[]{toward(origin.posX, origin.posZ, middle), toward((middle.min.x + middle.max.x) / 2.0, (middle.min.z + middle.max.z) / 2.0, target)};
    }

    private static List<AABB> inside(List<AABB> tops) {
        List<AABB> out = new ArrayList<AABB>();
        for (AABB top : tops) {
            double x = Math.min(CELL, (top.max.x - top.min.x) / 4.0);
            double z = Math.min(CELL, (top.max.z - top.min.z) / 4.0);
            out.add(new AABB(new Vec3dCore(top.min.x + x, top.min.y, top.min.z + z), new Vec3dCore(top.max.x - x, top.max.y, top.max.z - z)));
        }
        return out;
    }

    private static double toward(double x, double z, AABB to) {
        return Angles.deg(Math.atan2(x - (to.min.x + to.max.x) / 2.0, (to.min.z + to.max.z) / 2.0 - z));
    }

    private boolean stops() {
        return work > most || stopped.getAsBoolean();
    }

    void landings(int count, Consumer<RouteTailRun.Arrival> found) {
        List<Try> best = search();
        miss = best.isEmpty() ? miss : best.get(0).miss;
        int told = 0;
        if (!best.isEmpty()) {
            FastPlayer p = origin.copy();
            fly(p, best.get(0));
            closest = new RouteTailRun.Arrival(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks), p);
        }
        for (Try one : best) {
            if (one.miss == 0.0 && told++ < count) {
                FastPlayer p = origin.copy();
                fly(p, one);
                found.accept(new RouteTailRun.Arrival(Arrays.copyOf(keys, ticks), Arrays.copyOf(yaws, ticks), p));
            }
        }
    }

    private List<Try> search() {
        List<Try> all = new ArrayList<Try>();
        for (int i = 0; i < THROWS && !stops(); i++) {
            all.add(flown(thrown()));
        }
        List<Try> best = nearest(all, WIDE_ALIKE);
        int landed = 0;
        int idle = 0;
        for (int round = 0; round < ROUNDS && landed < AFTER && idle < MOST_IDLE && !best.isEmpty() && !stops(); round++) {
            double before = best.get(0).value();
            boolean lands = best.get(0).miss == 0.0;
            List<Try> more = new ArrayList<Try>(best);
            for (Try one : best) {
                for (int i = 0; i < CHILDREN && !stops(); i++) {
                    more.add(flown(i % 2 == 0 ? beside(one, WIDTHS[i / 2 % WIDTHS.length]) : along(one, best.get(random.nextInt(best.size())), best.get(random.nextInt(best.size())), random.nextDouble())));
                }
            }
            best = nearest(more, round >= WIDE_ROUNDS ? MOST_ALIKE : WIDE_ALIKE);
            landed = !lands ? 0 : best.get(0).value() < before ? 1 : landed + 1;
            idle = round < WIDE_ROUNDS || lands || before - best.get(0).value() > LEAST_GAIN * Math.abs(before) ? 0 : idle + 1;
        }
        return best;
    }

    private Try thrown() {
        double[] angles = new double[ANGLES];
        angles[BACK] = random.nextInt(3) == 0 ? 360.0 * random.nextDouble() : onward[0] + WIDE * random.nextGaussian();
        angles[FORTH] = onward[0] + WIDE * random.nextGaussian();
        angles[FIRST] = onward[0] + WIDE * random.nextGaussian();
        angles[FIRST_BEND] = WIDE * random.nextGaussian();
        angles[GROUND] = onward[1] + WIDE * random.nextGaussian();
        angles[SECOND] = onward[1] + WIDE * random.nextGaussian();
        angles[SECOND_BEND] = WIDE * random.nextGaussian();
        int[] counts = new int[COUNTS];
        for (int i = 0; i < COUNTS; i++) {
            counts[i] = random.nextInt(MOST[i] + 1);
        }
        counts[BACK_TICKS] = random.nextBoolean() ? 0 : counts[BACK_TICKS];
        return new Try(angles, counts, new boolean[]{random.nextBoolean(), random.nextBoolean()});
    }

    private Try beside(Try one, double wide) {
        double[] angles = one.angles.clone();
        for (int i = 0; i < ANGLES; i++) {
            angles[i] += random.nextInt(3) == 0 ? 0.0 : wide * random.nextGaussian();
        }
        int[] counts = one.counts.clone();
        for (int i = 0; i < COUNTS; i++) {
            counts[i] = random.nextInt(4) > 0 ? counts[i] : Math.max(0, Math.min(MOST[i], counts[i] + random.nextInt(3) - 1));
        }
        boolean[] slants = one.slants.clone();
        slants[random.nextInt(2)] ^= random.nextInt(8) == 0;
        return new Try(angles, counts, slants);
    }

    private Try along(Try one, Try a, Try b, double share) {
        double[] angles = one.angles.clone();
        for (int i = 0; i < ANGLES; i++) {
            angles[i] += share * (a.angles[i] - b.angles[i]);
        }
        return new Try(angles, one.counts.clone(), one.slants.clone());
    }

    private static List<Try> nearest(List<Try> all, int alike) {
        all.sort((a, b) -> Double.compare(a.value(), b.value()));
        List<Try> out = new ArrayList<Try>();
        Map<Object, Integer> known = new HashMap<Object, Integer>();
        for (int i = 0; i < all.size() && out.size() < PARENTS; i++) {
            Try one = all.get(i);
            if (known.merge(Arrays.asList(Math.round(2.0 * one.takeoffX), Math.round(2.0 * one.takeoffZ), one.counts[STAY]), 1, Integer::sum) <= alike) {
                out.add(one);
            }
        }
        return out;
    }

    private Try flown(Try one) {
        one.miss = fly(origin.copy(), one);
        one.ticks = ticks;
        one.takeoffX = takeoffX;
        one.takeoffZ = takeoffZ;
        return one;
    }

    private double fly(FastPlayer p, Try one) {
        ticks = 0;
        takeoffX = p.posX;
        takeoffZ = p.posZ;
        if (!runs(p, one.counts[BACK_TICKS], one.angles[BACK]) || !runs(p, one.counts[FORTH_TICKS], one.angles[FORTH]) || !p.onGround) {
            return 2.0 * SHORT + away(p, between);
        }
        double first = leaps(p, one, FIRST, FIRST_BEGINS, one.slants[0], aims);
        if (first > 0.0) {
            return SHORT + first;
        }
        if (p.motionY <= PlanReach.BOUNCE && !runs(p, one.counts[STAY], one.angles[GROUND])) {
            return SHORT;
        }
        takeoffX = p.posX;
        takeoffZ = p.posZ;
        return leaps(p, one, SECOND, SECOND_BEGINS, one.slants[1], last);
    }

    private boolean runs(FastPlayer p, int count, double heading) {
        for (int i = 0; i < count; i++) {
            tick(p, RUN, (float) heading);
            if (!p.onGround) {
                return false;
            }
        }
        return true;
    }

    private double leaps(FastPlayer p, Try one, int heading, int begins, boolean slants, List<AABB> onto) {
        tick(p, p.motionY > PlanReach.BOUNCE ? RUN : LEAP, (float) one.angles[heading]);
        double low = Math.min(p.posY, onto.get(0).min.y) - DEEP;
        double nearest = Double.POSITIVE_INFINITY;
        double before = away(p, onto);
        boolean above = p.posY > onto.get(0).min.y + SAME;
        for (int flown = 1; ticks < LONGEST; flown++) {
            float yaw = (float) (one.angles[heading] + one.angles[heading + 1] * Math.max(0.0, Math.min(1.0, (flown - one.counts[begins]) / (1.0 + one.counts[begins + 1]))));
            tick(p, slants ? RUN | FastMovement.A : RUN, slants ? yaw + SLANT : yaw);
            double off = away(p, onto);
            boolean over = p.posY > onto.get(0).min.y + SAME;
            if (p.onGround) {
                boolean on = off < 2.0 * CELL && Math.abs(p.posY - onto.get(0).min.y) < SAME || RouteTailRun.steps(p, onto.get(0), off, worlds.apply(ticks));
                return on ? 0.0 : Math.max(LEAST, Math.min(nearest, off + Math.abs(p.posY - onto.get(0).min.y)));
            }
            nearest = over ? Double.POSITIVE_INFINITY : Math.min(nearest, above ? before : off + onto.get(0).min.y - p.posY);
            if (p.posY < low) {
                return Math.max(LEAST, nearest);
            }
            above = over;
            before = off;
        }
        return Math.max(LEAST, Math.min(nearest, SHORT));
    }

    private static double away(FastPlayer p, List<AABB> onto) {
        double least = Double.POSITIVE_INFINITY;
        for (AABB top : onto) {
            double x = Math.max(0.0, Math.max(top.min.x - p.posX, p.posX - top.max.x));
            double z = Math.max(0.0, Math.max(top.min.z - p.posZ, p.posZ - top.max.z));
            least = Math.min(least, Math.sqrt(x * x + z * z));
        }
        return least;
    }

    private void tick(FastPlayer p, int key, float yaw) {
        int at = Math.min(ticks, LONGEST - 1);
        keys[at] = key;
        yaws[at] = yaw;
        p.yaw = yaw;
        movement.world(worlds.apply(at));
        movement.tick(p, key);
        ticks++;
        work++;
    }
}
