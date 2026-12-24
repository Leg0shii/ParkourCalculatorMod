package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
    private static final int RUN_IN = Integer.getInteger("pkc.water.runIn", 4);
    private static final double PLACE = Double.parseDouble(System.getProperty("pkc.water.place", "0.03"));
    private static final double SPEED = Double.parseDouble(System.getProperty("pkc.water.speed", "0.03"));
    private static final double HEIGHT = Double.parseDouble(System.getProperty("pkc.water.height", "0.06"));
    private static final double RISE = Double.parseDouble(System.getProperty("pkc.water.rise", "0.05"));
    private static final int BEHIND = Integer.getInteger("pkc.water.behind", 13);
    private static final int AHEAD = 7;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.water.near", "1.0"));
    private static final double ALIKE = 0.05;
    private static final double EDGE = Double.parseDouble(System.getProperty("pkc.water.edge", "0.01"));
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
    private static final double SIDEWAYS = 0.3;
    private static final int TRIED = 6;
    private static final int TOUCH = -1;
    private static final int FLIGHT = -2;
    private static final int CORNERS = -3;
    private static final boolean BANDS = !"false".equals(System.getProperty("pkc.water.bands"));
    private static final double BAND = Double.parseDouble(System.getProperty("pkc.water.band", "0.25"));
    private static final double CORNER = Double.parseDouble(System.getProperty("pkc.water.corner", "0.05"));
    private static final double WIDEST = Double.parseDouble(System.getProperty("pkc.water.widest", "100"));
    private static final int CORNER_MORE = Integer.getInteger("pkc.water.cornerMore", 1);
    private static final int AIMED = -4;
    private static final boolean AIMS = !"false".equals(System.getProperty("pkc.water.aims"));
    private static final int SPOTS = 1 << 15;
    private static final int SPOT = Integer.getInteger("pkc.water.spot", 250);
    private static final double WIDTH = Double.parseDouble(System.getProperty("pkc.water.spotWide", "0.1"));
    private static final double TALL = Double.parseDouble(System.getProperty("pkc.water.spotTall", "0.25"));
    private static final int FLIGHTS = 20000;
    private static final int TOUCHES = Integer.getInteger("pkc.water.touches", 30000);
    private static final double CLOSE = Double.parseDouble(System.getProperty("pkc.water.close", "0.004"));
    private static final double SLOWLY = Double.parseDouble(System.getProperty("pkc.water.slowly", "0.004"));
    private static final double LEVEL = Double.parseDouble(System.getProperty("pkc.water.level", "0.12"));
    private static final double KICKED = 0.29;
    private static final double BESIDE_EDGE = Double.parseDouble(System.getProperty("pkc.water.besideEdge", "0.12"));
    private static final double COARSER = Double.parseDouble(System.getProperty("pkc.water.coarser", "6"));
    private static final double LIFT = Double.parseDouble(System.getProperty("pkc.water.lift", "0.2"));
    private static final int GAIN = Integer.getInteger("pkc.water.gain", 2);
    private static final double AT = 0.3;
    private static final double SLIME = 0.8;
    private static final double GROUND_PUSH = 0.13 * 0.16277136;
    private static final double SHORT = 0.05;
    private static final double LOWER = Double.parseDouble(System.getProperty("pkc.water.lower", "0.3"));
    private static final double FINE = Double.parseDouble(System.getProperty("pkc.water.fine", "0.05"));
    private static final double SLOW = Double.parseDouble(System.getProperty("pkc.water.slow", "0.3"));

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
    private final double[] drifts = new double[LONGEST + 1];
    private final double[] pushes = new double[LONGEST + 1];
    private double[] box;
    private boolean bounces;
    private double leaves;
    private int flies;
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
        final FastPlayer[] players = new FastPlayer[MOST + TOUCHES + 2 * FLIGHTS];
        final AtomicInteger size = new AtomicInteger();
        final double[] merits = new double[MOST + TOUCHES + 2 * FLIGHTS];
        final AtomicInteger touching = new AtomicInteger();
        final AtomicInteger others = new AtomicInteger();
        final AtomicInteger flights = new AtomicInteger();
        final AtomicInteger corners = new AtomicInteger();
        final int[] at = new int[TABLE];
        final AtomicInteger[] levels = new AtomicInteger[BEHIND + AHEAD + 1];

        Row() {
            for (int i = 0; i < levels.length; i++) {
                levels[i] = new AtomicInteger();
            }
        }

        final AtomicInteger[] spots = new AtomicInteger[SPOTS];
        {
            Arrays.setAll(spots, i -> new AtomicInteger());
        }

        int next(int level, FastPlayer p) {
            if (SPOT > 0) {
                int kind = level == TOUCH ? 1 : level == FLIGHT ? 2 : level == CORNERS ? 3 : level == AIMED ? 4 : 0;
                long spot = (Math.round(p.posX / WIDTH) * 1000003L + Math.round(p.posZ / WIDTH)) * 1000003L + Math.round(p.posY / TALL);
                AtomicInteger count = spots[(int) ((spot * 0x9E3779B97F4A7C15L >>> 40) & SPOTS / 8 - 1) * 8 + kind];
                if (count.get() >= (kind == 3 ? CORNER_MORE * SPOT : SPOT) || size.get() >= players.length - 64) {
                    return -1;
                }
                count.incrementAndGet();
                (level == TOUCH ? touching : level == FLIGHT ? flights : level == CORNERS ? corners : others).incrementAndGet();
                int index = size.getAndIncrement();
                players[index] = players[index] == null ? new FastPlayer() : players[index];
                return index;
            }
            return next(level);
        }

        int next(int level) {
            level = level == AIMED ? 0 : level;
            AtomicInteger count = level == TOUCH ? touching : level == FLIGHT ? flights : level == CORNERS ? corners : levels[level];
            if (count.getAndIncrement() >= (level == TOUCH ? TOUCHES : level == FLIGHT || level == CORNERS ? FLIGHTS : SHARE)) {
                count.decrementAndGet();
                return -1;
            }
            if (level >= 0 && others.getAndIncrement() >= MOST) {
                others.decrementAndGet();
                return -1;
            }
            int index = size.getAndIncrement();
            players[index] = players[index] == null ? new FastPlayer() : players[index];
            return index;
        }

        void clear() {
            Arrays.fill(at, 0);
            size.set(0);
            touching.set(0);
            for (AtomicInteger spot : spots) {
                spot.set(0);
            }
            others.set(0);
            flights.set(0);
            corners.set(0);
            for (AtomicInteger level : levels) {
                level.set(0);
            }
        }
    }

    private static final class Past {
        final int[] before = new int[MOST + TOUCHES + 2 * FLIGHTS];
        final byte[] press = new byte[MOST + TOUCHES + 2 * FLIGHTS];
        final float[] turn = new float[MOST + TOUCHES + 2 * FLIGHTS];
    }

    void search(Way way, Found found) {
        least = way.until;
        aims(way);
        throwsOf(way);
        for (dries = way.until; dries > way.from && !states[dries].inWater; dries--) {
        }
        int last = way.until;
        while (last > way.from && !(states[last].motionY > KICKED && states[last - 1].inWater)) {
            last--;
        }
        last = last == way.from ? dries : last;
        leaves = states[last].posY;
        FastPlayer out = states[last].copy();
        out.posY -= LOWER;
        flies = falls(way, out);
        note.append(String.format(Locale.ROOT, " leaves at %d %.3f v %.3f flies %d;", last, leaves, out.motionY, flies));
        for (int t = way.from; t <= dries; t++) {
            if (states[t].inWater) {
                wet.add(states[t]);
                low = Math.min(low, states[t].posY);
            }
        }
        pools(way);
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
                RouteOrder.run(crew, pieces, piece -> grow(way, tick, old, fresh, past, seen, cell, piece, pieces, dropped));
                note.append(String.format(Locale.ROOT, " %d:%d/%s%s", t + 1, next.size.get(), Arrays.stream(next.levels, BEHIND, next.levels.length).mapToInt(AtomicInteger::get).sum() + "/" + next.levels[next.levels.length - 1] + "/" + next.touching + "/" + next.flights + "/" + next.corners, wide > 1.0 ? String.format(Locale.ROOT, "x%.1f", wide) : ""));
                if (joins(way, from, pasts, found)) {
                    least = soonest;
                }
                wide = dropped.get() > 0 ? wide * (dropped.get() > MOST ? WIDER * WIDER : WIDER) : Math.max(1.0, next.others.get() < MOST / 2 ? wide / WIDER : wide);
                wide = Math.min(wide, WIDEST);
                now = fresh;
                next = old;
            }
            refined(way, from, crew);
        } finally {
            crew.shutdown();
        }
        note.append(String.format(Locale.ROOT, " | water %d to %d: landed at %d, %d landings, %.1f M ticks, %.2f s", way.from, way.until, least, landings, ticks / 1.0e6, (System.nanoTime() - t0) / 1.0e9));
    }

    private void grow(Way way, int t, Row old, Row fresh, Past past, AtomicLongArray seen, double cell, int piece, int pieces, AtomicInteger dropped) {
        Movement189 movement = Movement189.on(worlds.apply(t));
        FastPlayer p = new FastPlayer();
        long made = 0L;
        for (int i = piece; i < old.size.get() && !over.getAsBoolean(); i += pieces) {
            FastPlayer at = old.players[i];
            boolean wet = at.inWater;
            int jumps = at.onGround || wet && SINKS ? 2 : 1;
            int headings = wet && at.collidedHorizontally || near(at.posX, CORNER) && near(at.posZ, CORNER) ? 2 * HEADINGS : HEADINGS;
            List<float[]> aimed = AIMS && !wet && !at.onGround ? aimed(at) : Collections.<float[]>emptyList();
            for (int step = -aimed.size(); step <= headings; step++) {
                for (int jump = 0; jump < jumps; jump++) {
                    float[] aim = step < 0 ? aimed.get(-step - 1) : null;
                    int press = (step == 0 || aim != null && aim[1] == 0.0F ? 0 : RUN) | (jump == 1 ? 0 : FastMovement.JUMP);
                    float yaw = aim != null ? aim[0] : step == 0 ? at.yaw : (float) (-180.0 + 360.0 * step / headings);
                    p.copyFrom(at);
                    p.yaw = yaw;
                    movement.tick(p, press);
                    made++;
                    if (p.posY < states[way.until].posY - SAME_HEIGHT) {
                        continue;
                    }
                    if (p.onGround && !p.inWater && !at.onGround) {
                        if (lands(way, p)) {
                            landed(way, t + 1, i, press, yaw, p);
                        }
                        continue;
                    }
                    int alike = like(way, p);
                    int level = alike < 0 ? -1 : BANDS ? (int) Math.max(0.0, Math.min(BEHIND + AHEAD, (p.posY - states[way.from].posY) / BAND)) : Math.min(AHEAD, alike - t - 1) + BEHIND;
                    if (level < 0) {
                        continue;
                    }
                    if (bounces && !p.inWater && !p.onGround) {
                        int flies = falls(way, p);
                        double lacks = SPOT > 0 ? lacks(way, p) : needs(way, p, flies);
                        if (t + 1 + flies <= way.until - GAIN && lacks <= SHORT) {
                            put(seen, key(p, 1.0) ^ (flies + 1) * 0x9E3779B97F4A7C15L, p, -lacks, FLIGHT, fresh, dropped, i, press, yaw, past);
                        }
                        if (!swims(p)) {
                            continue;
                        }
                    }
                    if (FLIES && bounces && p.motionY > KICKED && at.inWater && lacks(way, p) < TRIES && t + 1 + falls(way, p) < way.until) {
                        flown(way, t + 1, i, press, yaw, p);
                    }
                    boolean dry = !p.inWater && !p.onGround && !swims(p);
                    if (!dry && t + 1 + Math.max(0, (int) Math.ceil((leaves - LOWER - p.posY) / LIFT)) + flies > way.until - GAIN) {
                        continue;
                    }
                    int falls = dry ? falls(way, p) : 0;
                    if (dry && (t + 1 + falls > way.until - GAIN || !reaches(way, p, falls) || bounces && needs(way, p, falls) > SHORT)) {
                        continue;
                    }
                    boolean touches = !dry && p.collidedHorizontally && at.inWater;
                    boolean corner = !touches && !dry && !p.onGround && near(p.posX, CORNER) && near(p.posZ, CORNER);
                    long hash = touches || corner ? touched(way, p) : key(p, wet(p) ? Math.min(cell, 1.0) : cell) ^ falls * 0x9E3779B97F4A7C15L;
                    int index = put(seen, hash, p, dry ? -needs(way, p, falls) : merit(way, p, alike), touches ? TOUCH : corner ? CORNERS : aim != null ? AIMED : level, fresh, dropped, i, press, yaw, past);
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

    private int falls(Way way, FastPlayer p) {
        int falls = 0;
        double motion = p.motionY;
        for (double y = p.posY; y > states[way.until].posY + SAME_HEIGHT && falls < LONGEST; falls++) {
            y += motion;
            motion = PlanReach.falling(motion);
        }
        return falls;
    }

    private boolean reaches(Way way, FastPlayer p, int falls) {
        double kept = 0.0;
        double push = 0.0;
        for (int k = 0; k < falls; k++) {
            push += PlanReach.AIR_PUSH * kept;
            kept = kept * PlanReach.DRAG + 1.0;
        }
        push += PlanReach.AIR_PUSH * kept;
        FastPlayer to = states[way.until];
        return Math.max(Math.abs(to.posX - p.posX - p.motionX * kept), Math.abs(to.posZ - p.posZ - p.motionZ * kept)) < AROUND + push;
    }

    private boolean swims(FastPlayer p) {
        double y = p.posY;
        double motion = p.motionY;
        double kept = 0.0;
        double spread = 0.0;
        double fades = 1.0;
        for (int k = 0; k < LONGEST && y > low - DEEP; k++) {
            for (int[] block : pools) {
                if (y + 0.401 < block[1] + 1.0 && y + 1.399 > block[1] && Math.abs(block[0] + 0.5 - p.posX - kept * p.motionX) <= 0.799 + spread && Math.abs(block[2] + 0.5 - p.posZ - kept * p.motionZ) <= 0.799 + spread) {
                    return true;
                }
            }
            for (FastPlayer q : wet) {
                if (!POOLS && y > q.posY - DEEP && y < q.posY + DEEP && Math.abs(q.posX - p.posX - kept * p.motionX) <= BESIDE + spread && Math.abs(q.posZ - p.posZ - kept * p.motionZ) <= BESIDE + spread) {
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

    static final class Early {
        final int tick;
        final int before;
        final int press;
        final float turn;
        FastPlayer end;
        double apart;
        int[] keys;
        float[] yaws;
        int thrown;
        float[] turns;

        Early(int tick, int before, int press, float turn, FastPlayer end, double apart) {
            this.tick = tick;
            this.before = before;
            this.press = press;
            this.turn = turn;
            this.end = end;
            this.apart = apart;
        }
    }

    final List<Early> earlier = new ArrayList<Early>();
    private final List<Early> now = new ArrayList<Early>();

    private double apart(Way way, FastPlayer p) {
        return needs(way, p, 0);
    }

    private double sides(Way way, FastPlayer p, int falls) {
        if (box == null || !bounces) {
            return -1.0;
        }
        double drift = 0.0;
        double push = 0.0;
        for (int k = 0; k < falls; k++) {
            drift = 1.0 + PlanReach.DRAG * drift;
            push += PlanReach.AIR_PUSH * drift;
        }
        double[] off = off(way, p, drift);
        return Far.of(off[0], off[1]) - push;
    }

    private double[] off(Way way, FastPlayer p, double drift) {
        double x = p.posX + drift * p.motionX;
        double z = p.posZ + drift * p.motionZ;
        double lowX = Math.floor(states[way.until].posX) + 0.01;
        double lowZ = Math.floor(states[way.until].posZ) + 0.01;
        return new double[]{Math.max(lowX - x, 0.0) - Math.max(x - lowX - 0.98, 0.0), Math.max(lowZ - z, 0.0) - Math.max(z - lowZ - 0.98, 0.0)};
    }

    private final List<double[]> throwsAt = new ArrayList<double[]>();

    private void throwsOf(Way way) {
        for (int t = way.from + 1; t <= way.until; t++) {
            if (states[t].motionY > KICKED && states[t - 1].inWater && states[t].collidedHorizontally) {
                double[] place = {states[t].posX, states[t].posZ, INSIDE * Math.signum(states[t - 1].posX - states[t].posX), INSIDE * Math.signum(states[t - 1].posZ - states[t].posZ)};
                boolean other = true;
                for (double[] old : throwsAt) {
                    other &= Math.abs(old[0] - place[0]) + Math.abs(old[1] - place[1]) > 0.1;
                }
                if (other) {
                    throwsAt.add(place);
                    note.append(String.format(Locale.ROOT, " THROW %d at %.3f %.3f %.3f", t, place[0], states[t].posY, place[1]));
                }
            }
        }
    }

    private static final double AROUND_THROW = Double.parseDouble(System.getProperty("pkc.water.aroundThrow", "0.5"));

    private boolean wet(FastPlayer p) {
        if (!p.inWater || throwsAt.isEmpty() || AROUND_THROW == 0.0) {
            return false;
        }
        double[] last = throwsAt.get(throwsAt.size() - 1);
        return Math.max(Math.abs(p.posX - last[0]), Math.abs(p.posZ - last[1])) < AROUND_THROW;
    }

    private static final boolean POOLS = !"false".equals(System.getProperty("pkc.water.pools"));
    private final List<int[]> pools = new ArrayList<int[]>();

    private void pools(Way way) {
        if (!POOLS) {
            return;
        }
        Set<List<Integer>> seen = new HashSet<List<Integer>>();
        FastWorld world = worlds.apply(way.from);
        for (FastPlayer q : wet) {
            for (int x = (int) Math.floor(q.posX - 0.3); x <= Math.floor(q.posX + 0.3); x++) {
                for (int z = (int) Math.floor(q.posZ - 0.3); z <= Math.floor(q.posZ + 0.3); z++) {
                    for (int y = (int) Math.floor(q.posY) - 2; y <= Math.floor(q.posY) + 3; y++) {
                        if (world.at(x, y, z).has(BlockKind.WATER) && seen.add(Arrays.asList(x, y, z))) {
                            pools.add(new int[]{x, y, z});
                        }
                    }
                }
            }
        }
        note.append(" POOLS " + seen);
    }

    private static final double PULLS = Double.parseDouble(System.getProperty("pkc.water.pulls", "2"));
    private static final double AHEAD_TICKS = Double.parseDouble(System.getProperty("pkc.water.aheadTicks", "5"));

    private double away(FastPlayer p) {
        if (PULLS == 0.0 || throwsAt.isEmpty()) {
            return 0.0;
        }
        double[] last = throwsAt.get(throwsAt.size() - 1);
        return Far.of(last[0] - p.posX, last[1] - p.posZ) < 0.15 ? 0.0 : Far.of(last[0] - p.posX - AHEAD_TICKS * p.motionX, last[1] - p.posZ - AHEAD_TICKS * p.motionZ);
    }

    private List<float[]> aimed(FastPlayer at) {
        List<float[]> out = new ArrayList<float[]>();
        for (double[] place : throwsAt) {
            double x = steer(place[0] + place[2] - at.posX, at.motionX);
            double z = steer(place[1] + place[3] - at.posZ, at.motionZ);
            steered(x, z, out);
            if (Math.abs(place[0] - at.posX) > Math.abs(place[1] - at.posZ)) {
                steered(x, 0.0, out);
            } else {
                steered(0.0, z, out);
            }
        }
        return out;
    }

    private static void steered(double x, double z, List<float[]> out) {
        out.add(new float[]{(float) (Math.toDegrees(StrictMath.atan2(-x, z)) + 45.0), Math.max(Math.abs(x), Math.abs(z)) < 0.25 ? 0.0F : 1.0F});
    }

    private static final double INSIDE = Double.parseDouble(System.getProperty("pkc.water.inside", "0.012"));

    private static double steer(double away, double motion) {
        double stop = 0.0;
        double v = Math.abs(motion);
        while (v > 0.0) {
            stop += v;
            v = v * PlanReach.DRAG - BRAKE;
        }
        double left = away - Math.signum(motion) * stop;
        return Math.abs(left) < 0.004 ? 0.0 : Math.max(-1.0, Math.min(1.0, left / BRAKE));
    }

    private static final double BRAKE = 0.022;

    private double lacks(Way way, FastPlayer p) {
        int falls = falls(way, p);
        return Math.max(needs(way, p, falls), sides(way, p, falls));
    }

    private double needs(Way way, FastPlayer p, int falls) {
        int n = Math.min(falls, LONGEST);
        double x = p.posX + drifts[n] * p.motionX;
        double z = p.posZ + drifts[n] * p.motionZ;
        return Math.hypot(Math.max(0.0, Math.max(box[0] - x, x - box[1])), Math.max(0.0, Math.max(box[2] - z, z - box[3]))) - pushes[n];
    }

    private void aims(Way way) {
        FastPlayer to = states[way.until];
        int next = way.until + 1;
        while (next < states.length - 1 && !states[next].onGround && !WindowScene.holds(states[next])) {
            next++;
        }
        bounces = to.motionY > KICKED && !states[Math.min(next, way.until + 1)].onGround;
        FastPlayer at = states[Math.min(next, states.length - 1)];
        boolean holds = WindowScene.holds(at);
        box = holds ? new double[]{Math.floor(at.posX), Math.floor(at.posX) + 1.0, Math.floor(at.posZ), Math.floor(at.posZ) + 1.0} : new double[]{at.posX - AT, at.posX + AT, at.posZ - AT, at.posZ + AT};
        while (holds && next - 1 > way.until && Math.floor(states[next - 1].posX) == box[0] && Math.floor(states[next - 1].posZ) == box[2] && Math.floor(states[next - 1].posY) == Math.floor(at.posY)) {
            next--;
        }
        double drift = 0.0;
        double push = 0.0;
        for (int k = 0; k < next - way.until - 1; k++) {
            drift = 1.0 + PlanReach.DRAG * drift;
            push += PlanReach.AIR_PUSH * drift;
        }
        double drag = PlanReach.DRAG * SLIME;
        drift = 1.0 + drag * drift;
        push += GROUND_PUSH / (drag * drag * drag) * drift;
        for (int k = 0; k <= LONGEST; k++) {
            drifts[k] = drift;
            pushes[k] = push;
            drift = 1.0 + PlanReach.DRAG * drift;
            push += PlanReach.AIR_PUSH * drift;
        }
        note.append(String.format(Locale.ROOT, " next contact at %d, the known landing has %.3f to spare, bounces %s", next, -needs(way, to, 0), bounces));
    }

    private void landed(Way way, int t, int before, int press, float turn, FastPlayer end) {
        double apart = apart(way, end);
        synchronized (this) {
            landings++;
            if (t >= way.until || now.size() >= TRIED && now.get(now.size() - 1).apart <= apart) {
                return;
            }
            now.add(new Early(t, before, press, turn, end.copy(), apart));
            now.sort(Comparator.comparingDouble((Early early) -> early.apart).thenComparingInt(early -> early.before));
            if (now.size() > TRIED) {
                now.remove(TRIED);
            }
        }
    }

    private static final boolean FLIES = !"false".equals(System.getProperty("pkc.water.flies"));
    private static final double TRIES = Double.parseDouble(System.getProperty("pkc.water.tries", "0.03"));

    private static final double REFINES = Double.parseDouble(System.getProperty("pkc.water.refines", "4"));
    private static final double ENOUGH = Double.parseDouble(System.getProperty("pkc.water.enough", "-0.14"));
    private static final double WORTH = 0.45;

    private void refined(Way way, int from, ForkJoinPool crew) {
        if (REFINES == 0.0) {
            return;
        }
        earlier.sort(Comparator.comparingInt((Early early) -> early.tick).thenComparingDouble(early -> early.apart));
        List<Early> all = new ArrayList<Early>(earlier);
        List<Early> chosen = new ArrayList<Early>();
        for (Early early : earlier) {
            if (early.apart < WORTH && early.tick < least && (chosen.isEmpty() || chosen.get(chosen.size() - 1).tick < early.tick)) {
                chosen.add(early);
            }
        }
        earlier.clear();
        for (Early early : chosen) {
            double was = early.apart;
            long until = System.nanoTime() + (long) (REFINES * 1.0e9);
            AtomicInteger tries = new AtomicInteger();
            List<Early> group = new ArrayList<Early>(all);
            group.removeIf(other -> other.tick != early.tick);
            List<Early> starts = new ArrayList<Early>();
            for (Early other : group) {
                Early copy = new Early(other.tick, other.before, other.press, other.turn, other.end, other.apart);
                copy.keys = other.keys;
                copy.yaws = other.yaws;
                starts.add(copy);
            }
            RouteOrder.run(crew, threads, piece -> refine(way, from, early, starts.get(piece * starts.size() / threads), until, piece, tries));
            note.append(" from ").append(starts.size()).append(" starts");
            note.append(String.format(Locale.ROOT, "\nREFINED %d from %.3f to %.3f in %d tries", early.tick, was, early.apart, tries.get()));
            earlier.add(early);
        }
    }

    private void refine(Way way, int from, Early early, Early start, long until, int piece, AtomicInteger tries) {
        java.util.Random random = new java.util.Random(piece + 31L * early.tick);
        float[] best = start.yaws.clone();
        int[] pressed = start.keys.clone();
        FastPlayer[] kept = new FastPlayer[early.tick + 1];
        double value = value(way, from, from, early, pressed, best, kept);
        if (value > 1.0e8) {
            return;
        }
        long began = System.nanoTime();
        int since = 0;
        double lowest = value;
        while (System.nanoTime() < until && early.apart > ENOUGH && !over.getAsBoolean()) {
            double warm = HEAT * Math.max(0.0, 1.0 - 1.25 * (System.nanoTime() - began) / (double) (until - began));
            float[] yaws = best.clone();
            int[] keys = pressed.clone();
            int first = early.tick;
            if (random.nextInt(8) == 0) {
                first = moved(random, from, early.tick, keys, yaws);
            }
            for (int left = first < early.tick ? random.nextInt(3) : 1 + random.nextInt(3); left > 0; left--) {
                first = Math.min(first, turned(random, from, early.tick, keys, yaws));
            }
            FastPlayer[] walked = kept.clone();
            double now = value(way, from, first, early, keys, yaws, walked);
            tries.incrementAndGet();
            since++;
            if (now < value - warm * Math.log(1.0 - random.nextDouble())) {
                value = now;
                best = yaws;
                pressed = keys;
                kept = walked;
            }
            if (value < lowest) {
                lowest = value;
                since = 0;
                better(early, value, pressed, best, kept[early.tick]);
            }
            if (since > PATIENCE) {
                synchronized (early) {
                    best = early.yaws.clone();
                    pressed = early.keys.clone();
                }
                kept = new FastPlayer[early.tick + 1];
                value = value(way, from, from, early, pressed, best, kept);
                lowest = value;
                since = 0;
            }
        }
    }

    private static final int PATIENCE = Integer.getInteger("pkc.water.patience", 60000);
    private static final double HEAT = Double.parseDouble(System.getProperty("pkc.water.heat", "0.003"));

    private static void better(Early early, double value, int[] keys, float[] yaws, FastPlayer end) {
        synchronized (early) {
            if (value < early.apart) {
                early.apart = value;
                early.yaws = yaws;
                early.keys = keys;
                early.end = end.copy();
            }
        }
    }

    private static int turned(java.util.Random random, int from, int until, int[] keys, float[] yaws) {
        int t = from + random.nextInt(until - from);
        double turn = random.nextGaussian() * WILDEST * Math.pow(10.0, -2.5 * random.nextDouble());
        int run = random.nextInt(4) == 0 ? 1 + random.nextInt(6) : 1;
        for (int i = t; i < Math.min(until, t + run); i++) {
            yaws[i] += (float) turn;
        }
        if (random.nextInt(12) == 0) {
            keys[t] = (keys[t] & RUN) == 0 ? keys[t] | RUN : keys[t] & ~RUN;
        }
        return t;
    }

    private static final double WILDEST = 40.0;

    private static int moved(java.util.Random random, int from, int until, int[] keys, float[] yaws) {
        int out = from + random.nextInt(until - from);
        int in = from + random.nextInt(until - from);
        int like = random.nextBoolean() ? out : in;
        int key = keys[like];
        float yaw = yaws[like];
        int step = out < in ? 1 : -1;
        for (int i = out; i != in; i += step) {
            keys[i] = keys[i + step];
            yaws[i] = yaws[i + step];
        }
        keys[in] = key;
        yaws[in] = yaw;
        return Math.min(out, in);
    }

    private double value(Way way, int from, int first, Early early, int[] keys, float[] yaws, FastPlayer[] walked) {
        FastPlayer p = first == from ? states[from].copy() : walked[first].copy();
        Movement189 movement = Movement189.on(worlds.apply(first));
        for (int t = first; t < early.tick; t++) {
            movement.world(worlds.apply(t));
            boolean flew = !p.onGround;
            p.yaw = yaws[t];
            movement.tick(p, keys[t]);
            if (p.onGround && flew && t + 1 < early.tick || p.posY < states[way.until].posY - SAME_HEIGHT) {
                return 1.0e9;
            }
            walked[t + 1] = p.copy();
        }
        return p.onGround && lands(way, p) ? apart(way, p) : 1.0e9;
    }

    private static final double[] LEANS = {0.0, 0.15, 0.3, 0.5, 0.75, 1.0, 1.5, 2.5, 5.0, 20.0};

    private void flown(Way way, int t, int before, int press, float turn, FastPlayer kicked) {
        FastPlayer best = null;
        float[] turned = null;
        double least = 1.0e9;
        for (double lean : LEANS) {
            float[] turns = new float[LONGEST];
            FastPlayer p = kicked.copy();
            int ticks = flown(way, t, p, lean, turns);
            if (p.onGround && lands(way, p) && apart(way, p) < least) {
                least = apart(way, p);
                best = p;
                turned = Arrays.copyOf(turns, ticks);
            }
        }
        if (best != null) {
            flown(way, t, before, press, turn, best, turned);
        }
    }

    private int flown(Way way, int t, FastPlayer p, double lean, float[] turns) {
        Movement189 movement = Movement189.on(worlds.apply(t));
        double[] off = off(way, p, drift(falls(way, p)));
        double size = Math.max(1.0e-9, Far.of(off[0], off[1]));
        int ticks = 0;
        while (ticks < LONGEST && !p.onGround && t + ticks < way.until && p.posY > states[way.until].posY - SAME_HEIGHT) {
            int n = Math.min(LONGEST, falls(way, p));
            double dx = (box[0] + box[1]) / 2.0 - p.posX - drifts[n] * p.motionX;
            double dz = (box[2] + box[3]) / 2.0 - p.posZ - drifts[n] * p.motionZ;
            double far = Math.max(1.0e-9, Far.of(dx, dz));
            double soon = lean * drift(n);
            double x = off[0] / size * soon + dx / far * drifts[n];
            double z = off[1] / size * soon + dz / far * drifts[n];
            turns[ticks] = (float) (Math.toDegrees(StrictMath.atan2(-x, z)) + 45.0);
            movement.world(worlds.apply(t + ticks));
            p.yaw = turns[ticks];
            movement.tick(p, RUN);
            ticks++;
        }
        return ticks;
    }

    private static double drift(int falls) {
        double drift = 0.0;
        for (int k = 0; k < falls; k++) {
            drift = 1.0 + PlanReach.DRAG * drift;
        }
        return drift;
    }

    private void flown(Way way, int t, int before, int press, float turn, FastPlayer p, float[] turns) {
        int ticks = turns.length;
        double apart = apart(way, p);
        synchronized (this) {
            landings++;
            if (t + ticks >= way.until || now.size() >= TRIED && now.get(now.size() - 1).apart <= apart) {
                return;
            }
            Early early = new Early(t + ticks, before, press, turn, p.copy(), apart);
            early.thrown = t;
            early.turns = Arrays.copyOf(turns, ticks);
            if (now.stream().anyMatch(one -> one.before == before && one.tick == early.tick && one.apart <= apart)) {
                return;
            }
            now.removeIf(one -> one.before == before && one.tick == early.tick);
            now.add(early);
            now.sort(Comparator.comparingDouble((Early one) -> one.apart).thenComparingInt(one -> one.before));
            if (now.size() > TRIED) {
                now.remove(TRIED);
            }
        }
    }

    private boolean joins(Way way, int from, List<Past> pasts, Found found) {
        for (Early early : now) {
            written(early, from, pasts);
            RowsJoin.Result back = RowsJoin.join(worlds, states, keys, yaws, early.end, early.tick, way.until, keys.length);
            FastPlayer end = early.end;
            FastPlayer to = states[way.until];
            note.append(String.format(Locale.ROOT, " LANDED %d for %d apart %.2f at %.3f %.3f %.3f v %.3f %.3f %.3f, was %.3f %.3f v %.3f %.3f %.3f, join %s", early.tick, way.until, early.apart, end.posX, end.posY, end.posZ, end.motionX, end.motionY, end.motionZ, to.posX, to.posZ,
                    to.motionX, to.motionY, to.motionZ, back.keys == null ? "none" : "" + (early.tick + back.keys.length)));
            if (back.keys != null && early.tick + back.keys.length < keys.length) {
                int[] all = Arrays.copyOf(early.keys, early.tick + back.keys.length);
                float[] face = Arrays.copyOf(early.yaws, all.length);
                System.arraycopy(back.keys, 0, all, early.tick, back.keys.length);
                System.arraycopy(back.yaws, 0, face, early.tick, back.yaws.length);
                soonest = early.tick;
                now.clear();
                found.accept(all, face);
                return true;
            }
        }
        if (!now.isEmpty()) {
            earlier.addAll(now);
            now.clear();
        }
        return false;
    }

    private void written(Early early, int from, List<Past> pasts) {
        int[] k = Arrays.copyOf(keys, early.tick);
        float[] y = Arrays.copyOf(yaws, early.tick);
        int ends = early.turns == null ? early.tick : early.thrown;
        for (int at = ends; at < early.tick; at++) {
            k[at] = RUN;
            y[at] = early.turns[at - ends];
        }
        k[ends - 1] = early.press;
        y[ends - 1] = early.turn;
        for (int back = ends - 2, i = early.before; back >= from && i != KNOWN; back--) {
            Past past = pasts.get(back - from);
            k[back] = past.press[i];
            y[back] = past.turn[i];
            i = past.before[i];
        }
        early.keys = k;
        early.yaws = y;
    }

    private int soonest;

    private static int edge(double at) {
        double part = Math.abs(at - Math.floor(at) - 0.5) - 0.2;
        return Math.abs(part) > EDGE ? 0 : part < 0.0 ? 1 : 2;
    }

    private static long key(FastPlayer p, double cell) {
        int edgeX = p.inWater ? edge(p.posX) : 0;
        int edgeZ = p.inWater ? edge(p.posZ) : 0;
        double fineX = edgeX == 0 ? cell : FINE;
        double fineZ = edgeZ == 0 ? cell : FINE;
        long h = Math.round(p.posX / (PLACE * fineX));
        h = h * 1000003L + Math.round(p.posZ / (PLACE * fineZ));
        h = h * 1000003L + Math.round(p.posY / (HEIGHT * cell));
        h = h * 1000003L + Math.round(p.motionX / (SPEED * (edgeX == 0 ? cell : SLOW)));
        h = h * 1000003L + Math.round(p.motionZ / (SPEED * cell));
        h = h * 1000003L + Math.round(p.motionY / (RISE * cell));
        h = h * 31L + (p.inWater ? 1 : 0) + (p.collidedHorizontally ? 2 : 0) + (p.onGround ? 4 : 0);
        h = h * 31L + edgeX + 3 * edgeZ;
        h ^= h >>> 32;
        h *= 0x9E3779B97F4A7C15L;
        return h == 0L ? 1L : h;
    }

    private static boolean near(double at) {
        return near(at, BESIDE_EDGE);
    }

    private static boolean near(double at, double most) {
        return Math.abs(Math.abs(at - Math.floor(at) - 0.5) - 0.2) < most;
    }

    private long touched(Way way, FastPlayer p) {
        double partX = near(p.posX) ? 1.0 : COARSER;
        double partZ = near(p.posZ) ? 1.0 : COARSER;
        long h = Math.round(p.posX / (CLOSE * partX));
        h = h * 1000003L + Math.round(p.posZ / (CLOSE * partZ));
        h = h * 1000003L + Math.round(p.motionX / (SLOWLY * partX));
        h = h * 1000003L + Math.round(p.motionZ / (SLOWLY * partZ));
        h = h * 1000003L + Math.round(p.posY / LEVEL);
        h = h * 1000003L + Math.round(p.motionY / RISE);
        if (p.motionY > KICKED) {
            double peak = p.posY;
            for (double motion = p.motionY; motion > 0.0; motion = PlanReach.falling(motion)) {
                peak += motion;
            }
            h = h * 1000003L + falls(way, p) * 1000L + (long) Math.floor(peak);
        }
        h = h * 31L + (p.inWater ? 1 : 0) + 7;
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
                    index = index < 0 ? fresh.next(level, p) : index;
                    if (index < 0) {
                        dropped.addAndGet(level < 0 ? 0 : 1);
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

    private double merit(Way way, FastPlayer p, int alike) {
        if (p.inWater || alike <= dries) {
            return merit(p) - PULLS * away(p);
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
