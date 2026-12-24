package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteOrderWater {

    static final boolean ON = "true".equals(System.getProperty("pkc.route.orderWater"));

    private static final int MOST = Integer.getInteger("pkc.water.most", 60000);
    private static final int SHARE = MOST / 6;
    private static final int TABLE = 1 << 19;
    private static final int HEADINGS = Integer.getInteger("pkc.water.headings", 16);
    private static final boolean SINKS = "true".equals(System.getProperty("pkc.water.sinks"));
    private static final int RUN = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    private static final int LONGEST = 80;
    private static final int RUN_IN = Integer.getInteger("pkc.water.runIn", 1);
    private static final double PLACE = Double.parseDouble(System.getProperty("pkc.water.place", "0.03"));
    private static final double SPEED = Double.parseDouble(System.getProperty("pkc.water.speed", "0.03"));
    private static final double HEIGHT = Double.parseDouble(System.getProperty("pkc.water.height", "0.06"));
    private static final double RISE = Double.parseDouble(System.getProperty("pkc.water.rise", "0.05"));
    private static final int BEHIND = Integer.getInteger("pkc.water.behind", 13);
    private static final int AHEAD = 7;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.water.near", "1.0"));
    private static final double ALIKE = 0.05;
    private static final double DEEP = Double.parseDouble(System.getProperty("pkc.water.deep", "0.6"));
    private static final double BESIDE = Double.parseDouble(System.getProperty("pkc.water.beside", "0.05"));
    private static final double FALLS = 4.0;
    private static final double LIFTS = Double.parseDouble(System.getProperty("pkc.water.lifts", "4"));
    private static final int PROBES = 64;
    private static final int KNOWN = -1;
    private static final double WIDER = 1.15;
    private static final double RISES = 0.1;
    private static final double AROUND = 1.0;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final double LESS_BOUNCE = 0.02;

    interface Found {
        void accept(int[] keys, float[] yaws);
    }

    static final class Way {
        final int from;
        final int until;

        Way(int from, int until) {
            this.from = from;
            this.until = until;
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] states;
    private final int threads;
    private final BooleanSupplier over;
    private final Object[] locks = new Object[1024];
    final StringBuilder note = new StringBuilder();
    private int least;
    private int dries;
    private double low = Double.MAX_VALUE;
    private final List<FastPlayer> wet = new ArrayList<FastPlayer>();
    private int landings;
    private long ticks;

    RouteOrderWater(IntFunction<FastWorld> worlds, int[] keys, float[] yaws, FastPlayer[] states, int threads, BooleanSupplier over) {
        this.worlds = worlds;
        this.keys = keys;
        this.yaws = yaws;
        this.states = states;
        this.threads = threads;
        this.over = over;
        Arrays.setAll(locks, i -> new Object());
    }

    static List<Way> ways(FastPlayer[] states) {
        List<Way> out = new ArrayList<Way>();
        for (int t = 1; t < states.length; t++) {
            if (!states[t].inWater) {
                continue;
            }
            int from = t;
            while (from > 0 && !states[from].onGround) {
                from--;
            }
            int until = t;
            while (until < states.length - 1 && !(states[until].onGround && !states[until].inWater)) {
                until++;
            }
            if (states[from].onGround && states[until].onGround && until - from <= LONGEST) {
                out.add(new Way(from, until));
            }
            t = until;
        }
        return out;
    }

    private final class Row {
        final FastPlayer[] players = new FastPlayer[MOST];
        final AtomicInteger size = new AtomicInteger();
        final double[] merits = new double[MOST];
        final int[] at = new int[TABLE];
        final AtomicInteger[] levels = new AtomicInteger[BEHIND + AHEAD + 1];

        Row() {
            for (int i = 0; i < levels.length; i++) {
                levels[i] = new AtomicInteger();
            }
        }

        int next(int level) {
            if (levels[level].getAndIncrement() >= SHARE) {
                levels[level].decrementAndGet();
                return -1;
            }
            int index = size.getAndIncrement();
            if (index >= MOST) {
                size.decrementAndGet();
                return -1;
            }
            players[index] = players[index] == null ? new FastPlayer() : players[index];
            return index;
        }

        void clear() {
            Arrays.fill(at, 0);
            size.set(0);
            for (AtomicInteger level : levels) {
                level.set(0);
            }
        }
    }

    private static final class Past {
        final int[] before = new int[MOST];
        final byte[] press = new byte[MOST];
        final float[] turn = new float[MOST];
    }

    void search(Way way, Found found) {
        least = way.until;
        for (dries = way.until; dries > way.from && !states[dries].inWater; dries--) {
        }
        for (int t = way.from; t <= dries; t++) {
            if (states[t].inWater) {
                wet.add(states[t]);
                low = Math.min(low, states[t].posY);
            }
        }
        Row now = new Row();
        Row next = new Row();
        int from = Math.max(0, way.from - RUN_IN);
        now.players[0] = states[from].copy();
        now.size.set(1);
        List<Past> pasts = new ArrayList<Past>();
        AtomicLongArray seen = new AtomicLongArray(TABLE);
        ForkJoinPool crew = new ForkJoinPool(threads);
        double wide = 1.0;
        long t0 = System.nanoTime();
        try {
            for (int t = from; t < least && now.size.get() > 0 && !over.getAsBoolean(); t++) {
                Past past = new Past();
                pasts.add(past);
                next.clear();
                for (int i = 0; i < TABLE; i++) {
                    seen.lazySet(i, 0L);
                }
                put(seen, key(states[t + 1], wide), states[t + 1], Double.MAX_VALUE, BEHIND, next, new AtomicInteger(), KNOWN, keys[t], yaws[t], past);
                int pieces = threads * 8;
                int tick = t;
                Row old = now;
                Row fresh = next;
                double cell = wide;
                AtomicInteger dropped = new AtomicInteger();
                RouteOrder.run(crew, pieces, piece -> grow(way, from, tick, old, fresh, past, pasts, seen, cell, piece, pieces, dropped, found));
                note.append(String.format(Locale.ROOT, " %d:%d/%s%s", t + 1, next.size.get(), Arrays.stream(next.levels, BEHIND, next.levels.length).mapToInt(AtomicInteger::get).sum() + "/" + next.levels[next.levels.length - 1] + best(next), wide > 1.0 ? String.format(Locale.ROOT, "x%.1f", wide) : ""));
                if (t + 1 == Integer.getInteger("pkc.water.map", -1)) {
                    note.append(map(next));
                }
                wide = dropped.get() > 0 ? wide * (dropped.get() > MOST ? WIDER * WIDER : WIDER) : Math.max(1.0, next.size.get() < MOST / 2 ? wide / WIDER : wide);
                now = fresh;
                next = old;
            }
        } finally {
            crew.shutdown();
        }
        note.append(String.format(Locale.ROOT, " | water %d to %d: landed at %d, %d landings, %.1f M ticks, %.2f s", way.from, way.until, least, landings, ticks / 1.0e6, (System.nanoTime() - t0) / 1.0e9));
    }

    private void grow(Way way, int from, int t, Row old, Row fresh, Past past, List<Past> pasts, AtomicLongArray seen, double cell, int piece, int pieces, AtomicInteger dropped, Found found) {
        Movement189 movement = Movement189.on(worlds.apply(t));
        FastPlayer p = new FastPlayer();
        long made = 0L;
        for (int i = piece; i < old.size.get() && !over.getAsBoolean(); i += pieces) {
            FastPlayer at = old.players[i];
            boolean wet = at.inWater;
            int jumps = at.onGround || wet && SINKS ? 2 : 1;
            for (int way1 = 0; way1 <= HEADINGS; way1++) {
                for (int jump = 0; jump < jumps; jump++) {
                    int press = (way1 == 0 ? 0 : RUN) | (jump == 1 ? 0 : FastMovement.JUMP);
                    float yaw = way1 == 0 ? at.yaw : (float) (-180.0 + 360.0 * way1 / HEADINGS);
                    p.copyFrom(at);
                    p.yaw = yaw;
                    movement.tick(p, press);
                    made++;
                    if (p.posY < states[way.until].posY - SAME_HEIGHT) {
                        continue;
                    }
                    if (p.onGround && !p.inWater && !at.onGround) {
                        if (lands(way, p)) {
                            landed(way, from, t + 1, i, press, yaw, p, pasts, found);
                        }
                        continue;
                    }
                    int alike = like(way, p);
                    int level = Math.min(AHEAD, alike - t - 1) + BEHIND;
                    if (level < 0 || !p.inWater && !p.onGround && alike <= dries && !swims(p)) {
                        continue;
                    }
                    int index = put(seen, key(p, cell), p, merit(way, p, alike), level, fresh, dropped, i, press, yaw, past);
                    if (index < 0) {
                        continue;
                    }
                }
            }
        }
        synchronized (this) {
            ticks += made;
        }
    }

    private boolean swims(FastPlayer p) {
        double y = p.posY;
        double motion = p.motionY;
        double kept = 0.0;
        double spread = 0.0;
        double fades = 1.0;
        for (int k = 0; k < LONGEST && y > low - DEEP; k++) {
            for (FastPlayer q : wet) {
                if (y > q.posY - DEEP && y < q.posY + DEEP && Math.abs(q.posX - p.posX - kept * p.motionX) <= BESIDE + spread && Math.abs(q.posZ - p.posZ - kept * p.motionZ) <= BESIDE + spread) {
                    return true;
                }
            }
            y += motion;
            motion = PlanReach.falling(motion);
            kept += fades;
            fades *= PlanReach.DRAG;
            spread += PlanReach.AIR_PUSH * kept;
        }
        return false;
    }

    private int like(Way way, FastPlayer p) {
        double nearest = NEAR * NEAR;
        int out = -LONGEST;
        for (int t = Math.max(0, way.from - RUN_IN); t <= way.until; t++) {
            FastPlayer q = states[t];
            double dx = p.posX - q.posX;
            double dy = p.posY - q.posY;
            double dz = p.posZ - q.posZ;
            double fall = p.inWater || q.inWater ? 0.0 : FALLS * (p.motionY - q.motionY);
            double away = dx * dx + dy * dy + dz * dz + fall * fall;
            if (away < nearest) {
                nearest = away;
                out = t;
            }
        }
        double alike = Math.sqrt(nearest) + ALIKE;
        for (int t = way.until; t > out && out >= 0; t--) {
            FastPlayer q = states[t];
            double dx = p.posX - q.posX;
            double dy = p.posY - q.posY;
            double dz = p.posZ - q.posZ;
            double fall = p.inWater || q.inWater ? 0.0 : FALLS * (p.motionY - q.motionY);
            if (dx * dx + dy * dy + dz * dz + fall * fall < alike * alike) {
                return t;
            }
        }
        return out;
    }

    private boolean lands(Way way, FastPlayer p) {
        FastPlayer to = states[way.until];
        return Math.abs(p.posY - to.posY) < SAME_HEIGHT && Math.max(Math.abs(p.posX - to.posX), Math.abs(p.posZ - to.posZ)) < AROUND && p.motionY > to.motionY - LESS_BOUNCE;
    }

    private synchronized void landed(Way way, int from, int t, int before, int press, float turn, FastPlayer end, List<Past> pasts, Found found) {
        landings++;
        if (t >= least) {
            return;
        }
        least = t;
        int[] k = Arrays.copyOf(keys, t);
        float[] y = Arrays.copyOf(yaws, t);
        k[t - 1] = press;
        y[t - 1] = turn;
        for (int back = t - 2, i = before; back >= from; back--) {
            if (i == KNOWN) {
                break;
            }
            Past past = pasts.get(back - from);
            k[back] = past.press[i];
            y[back] = past.turn[i];
            i = past.before[i];
        }
        RowsJoin.Result back = RowsJoin.join(worlds, states, keys, yaws, end, k.length, way.until, keys.length);
        note.append(String.format(Locale.ROOT, " LANDED %d for %d at %.3f %.3f %.3f v %.3f %.3f %.3f, was %.3f %.3f v %.3f %.3f %.3f, join %s", k.length, way.until, end.posX, end.posY, end.posZ, end.motionX, end.motionY, end.motionZ, states[way.until].posX, states[way.until].posZ,
                states[way.until].motionX, states[way.until].motionY, states[way.until].motionZ, back.keys == null ? "none" : "" + (k.length + back.keys.length)));
        if (back.keys != null && k.length + back.keys.length < keys.length) {
            int[] all = Arrays.copyOf(k, k.length + back.keys.length);
            float[] face = Arrays.copyOf(y, all.length);
            System.arraycopy(back.keys, 0, all, k.length, back.keys.length);
            System.arraycopy(back.yaws, 0, face, k.length, back.yaws.length);
            found.accept(all, face);
        }
    }

    private static long key(FastPlayer p, double cell) {
        long h = Math.round(p.posX / (PLACE * cell));
        h = h * 1000003L + Math.round(p.posZ / (PLACE * cell));
        h = h * 1000003L + Math.round(p.posY / (HEIGHT * cell));
        h = h * 1000003L + Math.round(p.motionX / (SPEED * cell));
        h = h * 1000003L + Math.round(p.motionZ / (SPEED * cell));
        h = h * 1000003L + Math.round(p.motionY / (RISE * cell));
        h = h * 31L + (p.inWater ? 1 : 0) + (p.collidedHorizontally ? 2 : 0) + (p.onGround ? 4 : 0);
        h ^= h >>> 32;
        h *= 0x9E3779B97F4A7C15L;
        return h == 0L ? 1L : h;
    }

    private int put(AtomicLongArray seen, long key, FastPlayer p, double merit, int level, Row fresh, AtomicInteger dropped, int before, int press, float yaw, Past past) {
        int at = (int) (key >>> 45) & TABLE - 1;
        for (int i = 0; i < PROBES; i++, at = at + 1 & TABLE - 1) {
            long there = seen.get(at);
            if (there == 0L && seen.compareAndSet(at, 0L, key)) {
                there = 0L;
            } else if (seen.get(at) != key) {
                continue;
            } else {
                there = key;
            }
            synchronized (locks[at & locks.length - 1]) {
                int index = fresh.at[at] - 1;
                if (there == 0L || index < 0) {
                    index = index < 0 ? fresh.next(level) : index;
                    if (index < 0) {
                        dropped.incrementAndGet();
                        return -1;
                    }
                    fresh.at[at] = index + 1;
                } else if (fresh.merits[index] >= merit) {
                    return -1;
                }
                fresh.players[index].copyFrom(p);
                fresh.merits[index] = merit;
                past.before[index] = before;
                past.press[index] = (byte) press;
                past.turn[index] = yaw;
                return index;
            }
        }
        return -1;
    }

    private String map(Row row) {
        java.util.TreeMap<String, Integer> count = new java.util.TreeMap<String, Integer>();
        for (int i = 0; i < row.size.get(); i++) {
            FastPlayer p = row.players[i];
            count.merge(String.format(Locale.ROOT, "y%.1f z%.1f x%.1f%s", Math.floor(p.posY * 4) / 4, Math.floor(p.posZ * 4) / 4, Math.floor(p.posX * 4) / 4, p.inWater ? "w" : ""), 1, Integer::sum);
        }
        StringBuilder out = new StringBuilder(" MAP");
        count.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(24).forEach(e -> out.append(" [").append(e.getKey()).append(' ').append(e.getValue()).append(']'));
        return out.toString();
    }

    private String best(Row row) {
        double high = -1.0e9;
        FastPlayer top = null;
        for (int i = 0; i < row.size.get(); i++) {
            FastPlayer p = row.players[i];
            if (merit(p) > high) {
                high = merit(p);
                top = p;
            }
        }
        return top == null ? "" : String.format(Locale.ROOT, "(%.2f %.2f %.2f v %.2f)", top.posX, top.posY, top.posZ, top.motionY);
    }

    private double merit(Way way, FastPlayer p, int alike) {
        if (p.inWater || alike <= dries) {
            return merit(p);
        }
        FastPlayer to = states[way.until];
        double kept = 0.0;
        for (double y = p.posY, motion = p.motionY; y > to.posY || motion > 0.0; motion = PlanReach.falling(motion)) {
            y += motion;
            kept = kept * PlanReach.DRAG + 1.0;
        }
        return -Far.of(to.posX - p.posX - p.motionX * kept, to.posZ - p.posZ - p.motionZ * kept);
    }

    private static double merit(FastPlayer p) {
        return p.posY + LIFTS * p.motionY;
    }
}
