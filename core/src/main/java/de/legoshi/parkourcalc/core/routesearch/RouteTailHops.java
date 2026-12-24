package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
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

    private static final double LATE = 0.1;
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int LEAP = RUN | FastMovement.JUMP;
    private static final float SLANT = 45.0F;
    private static final double SAME = 0.01;
    private static final double LEAST = 1.0e-6;
    private static final boolean FIRM = !"false".equals(System.getProperty("pkc.route.hopsFirm"));
    private static final int SETTLES = 6;
    private static final double SLIPPED = 0.1;
    private static final double OUTSIDE = 0.05;
    private static final int HOLDS = 8;
    private static final boolean BENDS_ON = !"false".equals(System.getProperty("pkc.route.chainBends"));
    private static final double CELL = 0.015;
    private static final double DEEP = 1.0;
    private static final double SHORT = 10.0;
    private static final double TICK = 4.0e-4;
    private static final double FASTER = 1.0e6;
    private static final int LONGEST = 160;
    private static final int LONGEST_RUN = 14;
    private static final int MOST_STAY = 8;
    private static final int THROWS = 1500;
    private static final int MOST_PLAIN = 2;
    private static final int PARENTS = 40;
    private static final int CHILDREN = 40;
    private static final int MOST_ALIKE = 8;
    private static final int ROUNDS = 40;
    private static final int AFTER = 8;
    private static final int WIDE_ALIKE = 2;
    private static final int WIDE_ROUNDS = 10;
    private static final int MOST_IDLE = 8;
    private static final double LEAST_GAIN = 0.01;
    private static final double[] WIDTHS = {24.0, 8.0, 2.5, 0.8};
    private static final double WIDE = 50.0;
    private static final double[] BENT = {12.0, 4.0, 1.2, 0.4};
    private static final double BENT_NEAR = 0.3;
    private static final int MOST_BENT = 4;
    private static final int BENDS = 3000;
    private static final int LANDS_BENT = 200;

    private static final double MOST_TURNS = 2.0 / 3.0;

    private static final int BACK = 0;
    private static final int FORTH = 1;
    private static final int LEAP_HEADING = 2;
    private static final int LEAP_BEND = 3;
    private static final int GROUND = 4;

    private static final int BACK_TICKS = 0;
    private static final int FORTH_TICKS = 1;
    private static final int BENDS_AFTER = 2;
    private static final int BENDS_FOR = 3;
    private static final int STAY = 4;
    private static final int PER_LEAP = 3;
    private static final int LATEST_BEND = 10;
    private static final int LONGEST_BEND = 14;

    private static final class Try {
        final double[] angles;
        final int[] counts;
        final boolean[] slants;
        double miss = Double.POSITIVE_INFINITY;
        float[] bent;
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
    private final List<List<AABB>> aims = new ArrayList<List<AABB>>();
    private final List<AABB> last;
    private final AABB rung;
    private AABB wall;
    private final int leaps;
    private final int[] longest;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final Random random;
    private final int[] keys = new int[LONGEST];
    private final float[] yaws = new float[LONGEST];
    private final double[] onward;
    private final long most;
    private float[] bending;
    private double needed = Double.NEGATIVE_INFINITY;
    private int ticks;
    private double takeoffX;
    private double takeoffZ;
    long work;
    double miss = Double.POSITIVE_INFINITY;
    RouteTailRun.Arrival closest;
    private double until = Double.POSITIVE_INFINITY;

    RouteTailHops(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> between, AABB target, int seed, long most, BooleanSupplier stopped) {
        this(worlds, origin, target, Collections.singletonList(between), null, 2, seed, most, stopped);
    }

    static RouteTailHops over(IntFunction<FastWorld> worlds, FastPlayer origin, List<List<AABB>> between, AABB target, int seed, long most, BooleanSupplier stopped) {
        return new RouteTailHops(worlds, origin, target, between, null, between.size() + 1, seed, most, stopped);
    }

    RouteTailHops(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> between, AABB target, AABB rung, int leaps, int seed, long most, BooleanSupplier stopped) {
        this(worlds, origin, target, Collections.nCopies(Math.max(1, leaps - 1), between), rung, leaps, seed, most, stopped);
    }

    private RouteTailHops(IntFunction<FastWorld> worlds, FastPlayer origin, AABB target, List<List<AABB>> places, AABB rung, int leaps, int seed, long most, BooleanSupplier stopped) {
        this.rung = rung;
        this.leaps = leaps;
        this.longest = new int[1 + PER_LEAP * leaps];
        longest[BACK_TICKS] = LONGEST_RUN;
        longest[FORTH_TICKS] = LONGEST_RUN;
        for (int i = 0; i < leaps; i++) {
            longest[BENDS_AFTER + PER_LEAP * i] = LATEST_BEND;
            longest[BENDS_FOR + PER_LEAP * i] = LONGEST_BEND;
            if (i + 1 < leaps) {
                longest[STAY + PER_LEAP * i] = MOST_STAY;
            }
        }
        this.worlds = worlds;
        this.origin = origin;
        this.between = places.get(0);
        this.target = target;
        for (List<AABB> place : places) {
            aims.add(inside(place));
        }
        this.last = inside(Collections.singletonList(target));
        this.stopped = stopped;
        this.most = most;
        this.movement = Movement189.on(worlds.apply(0));
        this.random = new Random(seed);
        this.onward = new double[places.size() + 1];
        double x = origin.posX;
        double z = origin.posZ;
        for (int i = 0; i <= places.size(); i++) {
            AABB next = i < places.size() ? places.get(i).get(0) : rung == null ? target : rung;
            onward[i] = toward(x, z, next);
            x = (next.min.x + next.max.x) / 2.0;
            z = (next.min.z + next.max.z) / 2.0;
        }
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
        return BENDS_ON ? bent(best) : best;
    }

    private List<Try> bent(List<Try> best) {
        List<Try> out = new ArrayList<Try>(best);
        for (int k = 0; k < Math.min(MOST_BENT, best.size()) && best.get(k).miss > 0.0 && best.get(k).miss < BENT_NEAR; k++) {
            Try one = best.get(k);
            int left = BENDS;
            while (left-- > 0 && !stops()) {
                Try next = new Try(one.angles, one.counts, one.slants);
                next.bent = one.bent == null ? new float[LONGEST] : one.bent.clone();
                int from = random.nextInt(Math.max(1, one.ticks));
                int to = from + 1 + random.nextInt(Math.max(1, one.ticks - from));
                double by = BENT[random.nextInt(BENT.length)] * random.nextGaussian();
                for (int t = from; t < Math.min(to, LONGEST); t++) {
                    next.bent[t] += (float) by;
                }
                flown(next);
                if (next.miss == 0.0 && one.miss > 0.0) {
                    left = Math.min(left, LANDS_BENT);
                }
                one = next.value() <= one.value() ? next : one;
            }
            if (one != best.get(k)) {
                out.add(one);
            }
        }
        out.sort((a, b) -> Double.compare(a.value(), b.value()));
        return out;
    }

    private Try thrown() {
        double[] angles = new double[longest.length];
        angles[BACK] = random.nextInt(3) == 0 ? 360.0 * random.nextDouble() : onward[leaps > 1 ? 0 : 1] + WIDE * random.nextGaussian();
        angles[FORTH] = onward[leaps > 1 ? 0 : 1] + WIDE * random.nextGaussian();
        for (int i = LEAP_HEADING; i < angles.length; i++) {
            int part = (i - LEAP_HEADING) % PER_LEAP + LEAP_HEADING;
            int leap = (i - LEAP_HEADING) / PER_LEAP;
            double mean = part == LEAP_BEND ? 0.0 : onward[Math.min(onward.length - 1, part == GROUND || leaps == 1 ? leap + 1 : leap)];
            angles[i] = mean + WIDE * random.nextGaussian();
        }
        int[] counts = new int[longest.length];
        for (int i = 0; i < counts.length; i++) {
            counts[i] = random.nextInt(longest[i] + 1);
        }
        counts[BACK_TICKS] = random.nextBoolean() ? 0 : counts[BACK_TICKS];
        for (int i = STAY; leaps > MOST_PLAIN && i < counts.length; i += PER_LEAP) {
            counts[i] = random.nextInt(4) > 0 ? 0 : counts[i];
        }
        boolean[] slants = new boolean[leaps];
        for (int i = 0; i < leaps; i++) {
            slants[i] = random.nextBoolean();
        }
        return new Try(angles, counts, slants);
    }

    private Try beside(Try one, double wide) {
        double[] angles = one.angles.clone();
        for (int i = 0; i < angles.length; i++) {
            angles[i] += random.nextDouble() >= MOST_TURNS ? 0.0 : wide * random.nextGaussian();
        }
        int[] counts = one.counts.clone();
        for (int i = 0; i < counts.length; i++) {
            counts[i] = random.nextInt(4) > 0 ? counts[i] : Math.max(0, Math.min(longest[i], counts[i] + random.nextInt(3) - 1));
        }
        boolean[] slants = one.slants.clone();
        slants[random.nextInt(leaps)] ^= random.nextInt(8) == 0;
        return new Try(angles, counts, slants);
    }

    private Try along(Try one, Try a, Try b, double share) {
        double[] angles = one.angles.clone();
        for (int i = 0; i < angles.length; i++) {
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
            if (known.merge(Arrays.asList(Math.round(2.0 * one.takeoffX), Math.round(2.0 * one.takeoffZ), one.counts[one.counts.length - PER_LEAP]), 1, Integer::sum) <= alike) {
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
        bending = one.bent;
        takeoffX = p.posX;
        takeoffZ = p.posZ;
        if (!runs(p, one.counts[BACK_TICKS], one.angles[BACK]) || !runs(p, one.counts[FORTH_TICKS], one.angles[FORTH]) || !p.onGround) {
            return leaps * SHORT + away(p, between);
        }
        for (int i = 0; i + 1 < leaps; i++) {
            double off = leaps(p, one, i, aims.get(i));
            if (off > 0.0) {
                return (leaps - 1 - i) * SHORT + off;
            }
            if (p.motionY <= PlanReach.BOUNCE && !runs(p, one.counts[STAY + PER_LEAP * i], one.angles[GROUND + PER_LEAP * i])) {
                return (leaps - 1 - i) * SHORT;
            }
            takeoffX = p.posX;
            takeoffZ = p.posZ;
        }
        double off = rung == null ? leaps(p, one, leaps - 1, last) : catches(p, one, leaps - 1);
        return off > 0.0 ? off + Math.max(0.0, LATE * (ticks - until)) : off;
    }

    private static float heading(Try one, int leap, int flown) {
        int at = PER_LEAP * leap;
        double bent = (flown - one.counts[BENDS_AFTER + at]) / (1.0 + one.counts[BENDS_FOR + at]);
        float yaw = (float) (one.angles[LEAP_HEADING + at] + one.angles[LEAP_BEND + at] * Math.max(0.0, Math.min(1.0, bent)));
        return one.slants[leap] ? yaw + SLANT : yaw;
    }

    private double catches(FastPlayer p, Try one, int leap) {
        int key = one.slants[leap] ? RUN | FastMovement.A : RUN;
        List<AABB> onto = Collections.singletonList(rung);
        tick(p, p.motionY > PlanReach.BOUNCE ? RUN : LEAP, (float) one.angles[LEAP_HEADING + PER_LEAP * leap]);
        double nearest = SHORT;
        double slipping = Double.POSITIVE_INFINITY;
        for (int flown = 1; ticks < LONGEST && (p.posY >= rung.min.y || p.motionY > 0.0); flown++) {
            tick(p, key, heading(one, leap, flown));
            if (inside(p) && (climbs(p) || holds(p, yaws[Math.min(ticks, LONGEST) - 1]))) {
                double slips = FIRM ? slips(p) : 0.0;
                if (slips == 0.0) {
                    return 0.0;
                }
                slipping = Math.min(slipping, slips);
            }
            double above = Math.max(0.0, p.posY - rung.max.y);
            if (p.posY >= rung.min.y + MovementRules.LADDER_FALL) {
                nearest = Math.min(nearest, away(p, onto) + above);
            }
            if (p.posY >= rung.min.y && wall != null) {
                nearest = Math.min(nearest, away(p, Collections.singletonList(wall)) + above);
            }
            if (p.onGround) {
                break;
            }
        }
        return Math.max(LEAST, slipping < Double.POSITIVE_INFINITY ? SLIPPED * slipping : FIRM ? OUTSIDE + nearest : nearest);
    }

    RouteTailHops until(double until) {
        this.until = until;
        return this;
    }

    RouteTailHops springs(double bounce) {
        this.needed = bounce;
        return this;
    }

    RouteTailHops against(PlanLadder ladder) {
        double x = ladder.normalX == 0 ? rung.min.x : ladder.wall;
        double z = ladder.normalZ == 0 ? rung.min.z : ladder.wall;
        this.wall = new AABB(new Vec3dCore(x, rung.min.y, z), new Vec3dCore(ladder.normalX == 0 ? rung.max.x : x, rung.max.y, ladder.normalZ == 0 ? rung.max.z : z));
        return this;
    }

    private boolean inside(FastPlayer p) {
        return p.posY >= rung.min.y && p.posY < rung.max.y && away(p, Collections.singletonList(rung)) == 0.0;
    }

    private static boolean climbs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0 || p.collidedHorizontally && p.motionY > 0.0;
    }

    private double slips(FastPlayer p) {
        FastPlayer q = p.copy();
        List<AABB> onto = Collections.singletonList(rung);
        double middleX = (rung.min.x + rung.max.x) / 2.0;
        double middleZ = (rung.min.z + rung.max.z) / 2.0;
        double most = 0.0;
        int began = ticks;
        for (int i = 0; i < SETTLES && ticks < LONGEST && !q.collidedHorizontally; i++) {
            tick(q, RUN, (float) Angles.deg(Math.atan2(q.posX - middleX, middleZ - q.posZ)));
            most = Math.max(most, away(q, onto));
        }
        ticks = began;
        return most;
    }

    private boolean holds(FastPlayer p, float yaw) {
        for (int i = 0; i < HOLDS && ticks < LONGEST; i++) {
            float turned = yaw + 360.0F * i / HOLDS;
            FastPlayer q = p.copy();
            tick(q, RUN, turned);
            ticks--;
            if (inside(q)) {
                tick(p, RUN, turned);
                return true;
            }
        }
        return false;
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

    private double leaps(FastPlayer p, Try one, int leap, List<AABB> onto) {
        int key = one.slants[leap] ? RUN | FastMovement.A : RUN;
        tick(p, p.motionY > PlanReach.BOUNCE ? RUN : LEAP, (float) one.angles[LEAP_HEADING + PER_LEAP * leap]);
        double low = Math.min(p.posY, onto.get(0).min.y) - DEEP;
        double nearest = Double.POSITIVE_INFINITY;
        double before = away(p, onto);
        boolean above = p.posY > onto.get(0).min.y + SAME;
        for (int flown = 1; ticks < LONGEST; flown++) {
            tick(p, key, heading(one, leap, flown));
            double off = away(p, onto);
            boolean over = p.posY > onto.get(0).min.y + SAME;
            if (p.onGround) {
                boolean on = (off < 2.0 * CELL || leap + 1 < leaps && before < 2.0 * CELL) && Math.abs(p.posY - onto.get(0).min.y) < SAME || (leap + 1 < leaps || needed == Double.NEGATIVE_INFINITY) && RouteTailRun.steps(p, onto.get(0), off, worlds.apply(ticks));
                if (on && leap + 1 == leaps && p.motionY < needed) {
                    return RouteTailRun.WEAK * (1.0 + needed - p.motionY);
                }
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
        yaws[at] = bending == null ? yaw : yaw + bending[at];
        p.yaw = yaws[at];
        movement.world(worlds.apply(at));
        movement.tick(p, key);
        ticks++;
        work++;
    }
}
