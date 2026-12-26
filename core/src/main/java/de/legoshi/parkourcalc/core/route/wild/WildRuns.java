package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

public final class WildRuns {

    private static final double EVOLVES = 0.3;
    private static final double REPAIRS = 0.35;
    private static final int STARTS = 32;
    private static final int SHORTEST = 10;
    private static final int SPREAD = 21;
    private static final int CHANGES = 64;
    private static final int REPAIR_CHANGES = 150;
    private static final int LATER = 3;
    private static final int STEPS = 12;
    private static final float NUDGE = 0.4F;
    private static final double SMOOTH = 0.05;
    private static final double STIFF = 1.0e-6;
    private static final double INSIDE = 1.0e-5;
    private static final double MOST_TURN = 40.0;
    private static final double FAR = 9.0;

    private final WildSearch search;
    private final SplittableRandom random;
    private final Movement189 movement;
    private final FastPlayer p = new FastPlayer();
    private final FastPlayer[] at = new FastPlayer[WildWay.MOST + 1];
    private final WildWay way = new WildWay();
    private final WildWay next = new WildWay();
    private final double[] off = new double[2];

    public WildRuns(WildSearch search, long seed) {
        this.search = search;
        this.random = new SplittableRandom(seed);
        this.movement = Movement189.on(search.world(0));
        for (int i = 0; i < at.length; i++) {
            at[i] = new FastPlayer();
        }
    }

    public void run(long nanos) {
        long until = System.nanoTime() + nanos;
        while (System.nanoTime() < until && !search.over()) {
            double dice = random.nextDouble();
            WildSearch.Pick pick = dice < EVOLVES || dice > EVOLVES + REPAIRS ? null : search.miss();
            if (pick != null) {
                repairs(pick);
                continue;
            }
            WildArrival from = search.next();
            if (from == null) {
                return;
            }
            if (dice < EVOLVES && from.before != null) {
                evolves(from);
            } else {
                explores(from);
            }
        }
    }

    private void tick(FastPlayer p, WildArrival from, WildWay way, int i) {
        if (!search.still()) {
            movement.world(search.world(from.tick + i));
        }
        if (p.inWeb && i > 0) {
            way.put(i, way.keys[i - 1], way.yaws[i - 1]);
        } else if (p.inWeb && from.before != null) {
            way.put(i, from.keys[from.keys.length - 1], from.yaws[from.yaws.length - 1]);
        }
        p.yaw = way.yaws[i];
        movement.tick(p, way.keys[i]);
    }

    private void explores(WildArrival from) {
        for (int run = 0; run < STARTS; run++) {
            p.copyFrom(from.player);
            next.size = 0;
            float yaw = random.nextInt(3) > 0 ? turned() : WildWay.toward(p, between(search.goal.min.x, search.goal.max.x), between(search.goal.min.z, search.goal.max.z));
            int keys = WildWay.held(random);
            boolean jumps = random.nextInt(4) == 0;
            for (int i = 0, ticks = SHORTEST + random.nextInt(SPREAD); i < ticks; i++) {
                ticks = p.inWeb ? Math.min(ticks + 1, WildWay.MOST) : ticks;
                yaw = random.nextInt(5) == 0 ? turned() : yaw + (float) (random.nextDouble() * 20.0 - 10.0);
                if (random.nextInt(5) == 0) {
                    keys = WildWay.held(random);
                    jumps = random.nextInt(4) == 0;
                }
                next.put(i, keys | (jumps || random.nextInt(8) == 0 ? FastMovement.JUMP : 0), yaw);
                next.size = i + 1;
                if (!plays(from, i)) {
                    break;
                }
            }
        }
    }

    private float turned() {
        return (float) (random.nextDouble() * 360.0 - 180.0);
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private boolean plays(WildArrival from, int i) {
        double x = p.posX;
        double y = p.posY;
        double z = p.posZ;
        int tick = from.tick + i;
        tick(p, from, next, i);
        if (search.leaves(p, tick + 1)) {
            return false;
        }
        for (WildTops.Top top : p.posY < y ? search.tops.around(x, z) : new WildTops.Top[0]) {
            if (!top.reached && top.crossed(y, p)) {
                double off = top.off(x, z, p);
                if (off < top.worst && !top.holds(p)) {
                    search.misses(top, from, next, i + 1, off);
                }
            }
        }
        if (p.onGround || p.inWater || (p.medium & Movement189.MEDIUM_LADDER) != 0) {
            search.lands(from, p, tick + 1, next, i + 1);
        }
        return !search.ends(p);
    }

    private void evolves(WildArrival last) {
        int most = 15 + random.nextInt(WildWay.LONGEST - 15);
        List<WildArrival> all = new ArrayList<WildArrival>();
        WildArrival from = last;
        for (int ticks = 0; from.before != null && ticks + from.keys.length <= (all.isEmpty() ? WildWay.MOST : most); from = from.before) {
            all.add(from);
            ticks += from.keys.length;
        }
        if (all.isEmpty()) {
            return;
        }
        Collections.reverse(all);
        way.size = 0;
        all.forEach(one -> way.adds(one.keys, one.yaws, one.keys.length));
        boolean whole = search.onward(last, way);
        states(from, 0);
        for (int run = 0; run < CHANGES; run++) {
            int i = way.size;
            next.takes(way);
            while (whole && next.size > 1 && from.tick + next.size >= search.most()) {
                int at = random.nextInt(next.size);
                next.drops(at);
                i = Math.min(i, at);
            }
            i = Math.min(i, whole && random.nextInt(3) == 0 ? i : changes());
            for (p.copyFrom(at[i]); i < next.size && plays(from, i); ) {
                i++;
            }
        }
    }

    private int changed() {
        next.takes(way);
        return changes();
    }

    private int changes() {
        int from = next.changes(random);
        return random.nextInt(2) == 0 ? from : Math.min(from, next.changes(random));
    }

    private void states(WildArrival from, int since) {
        if (since == 0) {
            at[0].copyFrom(from.player);
        }
        for (int i = since; i < way.size; i++) {
            at[i + 1].copyFrom(at[i]);
            tick(at[i + 1], from, way, i);
        }
    }

    private void repairs(WildSearch.Pick pick) {
        WildTops.Top top = pick.top;
        WildArrival from = pick.miss.from;
        way.size = 0;
        way.adds(pick.keys, pick.yaws, pick.keys.length);
        states(from, 0);
        double least = pick.off;
        if (pick.miss.tries < 4 || random.nextInt(3) > 0) {
            double now = steps(from, top, least);
            if (now < least) {
                least = now;
                search.closer(pick, way, least, top.holds(at[way.size]));
            }
            if (top.holds(at[way.size])) {
                search.lands(from, at[way.size], from.tick + way.size, way, way.size);
                return;
            }
        }
        for (int run = 0; run < REPAIR_CHANGES; run++) {
            int i = changed();
            next.ends(Math.min(WildWay.MOST, way.size + LATER));
            for (p.copyFrom(at[i]); i < next.size; i++) {
                double x = p.posX;
                double y = p.posY;
                double z = p.posZ;
                if (!plays(from, i)) {
                    if (top.holds(p)) {
                        return;
                    }
                    break;
                }
                if (!top.crossed(y, p)) {
                    continue;
                }
                double now = top.off(x, z, p);
                if (now < least || top.holds(p)) {
                    least = now;
                    way.size = 0;
                    way.adds(next.keys, next.yaws, i + 1);
                    search.closer(pick, way, least, top.holds(p));
                    if (top.holds(p)) {
                        return;
                    }
                    states(from, 0);
                }
                break;
            }
        }
    }

    private double steps(WildArrival from, WildTops.Top top, double least) {
        double[] x = new double[way.size];
        double[] z = new double[way.size];
        for (int step = 0; step < STEPS && misses(from, top, way, 0) < FAR && (off[0] != 0.0 || off[1] != 0.0); step++) {
            double offX = off[0];
            double offZ = off[1];
            double xx = STIFF;
            double xz = 0.0;
            double zz = STIFF;
            for (int i = 0; i < way.size; i++) {
                x[i] = z[i] = 0.0;
                next.takes(way);
                next.yaws[i] += NUDGE;
                boolean steady = way.keys[i] % FastMovement.JUMP != 0 && misses(from, top, next, i) < FAR && Math.abs(off[0] - offX) < SMOOTH && Math.abs(off[1] - offZ) < SMOOTH;
                if (steady) {
                    x[i] = (off[0] - offX) / NUDGE;
                    z[i] = (off[1] - offZ) / NUDGE;
                    xx += x[i] * x[i];
                    xz += x[i] * z[i];
                    zz += z[i] * z[i];
                }
            }
            double det = xx * zz - xz * xz;
            double byX = (zz * offX - xz * offZ) / det;
            double byZ = (xx * offZ - xz * offX) / det;
            double now = least;
            for (double size = 1.05; size > 0.01 && now >= least; size *= 0.45) {
                next.takes(way);
                for (int i = 0; i < way.size; i++) {
                    next.yaws[i] -= (float) Math.max(-MOST_TURN, Math.min(MOST_TURN, (x[i] * byX + z[i] * byZ) * size));
                }
                now = misses(from, top, next, 0);
            }
            if (now >= least) {
                return least;
            }
            least = now;
            way.takes(next);
            states(from, 0);
            if (top.holds(at[way.size])) {
                return least;
            }
        }
        return least;
    }

    private double misses(WildArrival from, WildTops.Top top, WildWay way, int since) {
        p.copyFrom(at[since]);
        double x = p.posX;
        double y = p.posY;
        double z = p.posZ;
        for (int i = since; i < way.size; i++) {
            x = p.posX;
            y = p.posY;
            z = p.posZ;
            tick(p, from, way, i);
        }
        if (!top.crossed(y, p) || search.leaves(p, from.tick + way.size)) {
            return FAR;
        }
        boolean over = top.off(x, z) > 0.0;
        off[0] = outside(over ? x : p.posX, top.rect[0], top.rect[1]);
        off[1] = outside(over ? z : p.posZ, top.rect[2], top.rect[3]);
        if (!over && !top.goal) {
            off[0] = off[1] = 0.0;
        }
        return top.off(x, z, p);
    }

    private static double outside(double at, double low, double high) {
        return at < low ? at - low - INSIDE : at > high ? at - high + INSIDE : 0.0;
    }
}
