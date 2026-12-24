package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;

final class ProofMap {

    static final int NEVER = 1 << 20;
    private static final double STEP = 0.6F;
    static final double EDGE = 1.0e-5;
    private static final double CLIMB = 0.1177;
    private static final double RUNG = 0.1181;
    private static final double AIR_PUSH = 0.02601;
    private static final int LONGEST = 200;
    private static final double LARGEST_FALL = 4.0;
    static final double WEB_FALL = 0.2;
    private static final double[] DROP = arc(-0.0784000015258789);
    private static final double[] HANG = arc(CLIMB);
    private static final double[] SLIP = arc(-0.15D);
    private static final double[] STAY = arc(0.0D);

    private static final double[] NOTHING = new double[0];
    private static final int PARTS = 6;
    private static final double[] SPEEDS = speeds();
    private static final boolean JOINS = Boolean.getBoolean("pkc.map.joins");
    private static final boolean SEALS = !"false".equals(System.getProperty("pkc.map.seals"));
    private static final boolean LEDGES = !"false".equals(System.getProperty("pkc.map.ledges"));
    int ledges;
    private static final boolean FEED = Boolean.getBoolean("pkc.proof.feed");
    private static final int ROUNDS = 80;

    static final List<double[]> FACTS = facts(System.getProperty("pkc.long.facts", ""));
    private static final Pad[] DRY = new Pad[0];
    private static final boolean WOVEN = ExactWater.ON && !"false".equals(System.getProperty("pkc.map.woven"));

    static final class Pad {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double low;
        double high;
        double foot;
        boolean trips;
        double brushes;
        double ledge;
        boolean sealed;
        boolean straight;
        double hang = Double.NEGATIVE_INFINITY;
        double cap = Double.POSITIVE_INFINITY;
        double reach = Double.POSITIVE_INFINITY;
        boolean snags;
        boolean risen;
        boolean sunk;
        final boolean ladder;
        final boolean slime;
        double slowest;
        double fed = Double.POSITIVE_INFINITY;
        double swiftest = LARGEST_FALL;
        double[] springs;
        double[] weakest;
        double[][] between;
        int above = -1;
        Map<Pad, Long> only;
        long beyond;
        double[] near = NOTHING;
        boolean goal;
        boolean pool;
        boolean web;
        double[] sink;
        Pad[] soaks = DRY;
        int toGoal = NEVER;
        int toWater = NEVER;
        int fromStart = NEVER;
        Bumps bumps;
        int kind;
        int spot = -1;
        Head[] roof;
        boolean slick;
        Pace pace;
        double[] soar;

        Pad(double x0, double x1, double z0, double z1, double low, double high, boolean ladder, boolean slime) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.low = low;
            this.high = high;
            this.foot = low;
            this.ladder = ladder;
            this.slime = slime;
        }

        boolean plain() {
            return near.length == 0 && foot >= low && !goal && !touch();
        }

        boolean touch() {
            return ladder || pool || web;
        }
    }

    private final class Pace {
        final double fast;
        final double overrun;
        final double past;
        final double[] walked = new double[LONGEST + 1];
        final double[] waded = new double[LONGEST + 1];

        Pace(double fast, double keep) {
            this.fast = fast;
            overrun = fast + AIR_PUSH + 0.001;
            past = Math.max(overrun, (fast + AIR_PUSH) * 0.9101 + Math.max(0.1313, (effects.jumpPush - 0.2) * 1.03) + 0.001);
            double speed = fast + effects.jumpPush;
            double wade = fast + ExactWater.PUSH;
            for (int n = 1; n <= LONGEST; n++) {
                walked[n] = walked[n - 1] + speed;
                speed = speed * (n == 1 ? keep : 0.9101) + AIR_PUSH;
                waded[n] = waded[n - 1] + wade;
                wade = n == 1 ? wade * 0.8001 : wade * 0.9101 + AIR_PUSH;
                wade = n == 1 ? wade + AIR_PUSH : wade;
            }
        }
    }

    private static final class Head {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double y;
        final boolean sticky;

        Head(double x0, double x1, double z0, double z1, double y, boolean sticky) {
            this.sticky = sticky;
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.y = y;
        }
    }

    private static final class Bumps {
        final double foot;
        final double high;
        final Pace pace;
        final Bump[] all;

        Bumps(double foot, double high, Pace pace, Bump[] all) {
            this.pace = pace;
            this.foot = foot;
            this.high = high;
            this.all = all;
        }
    }

    private static final class Bump {
        final Head head;
        final int tick;
        long[] lands;

        Bump(Head head, int tick) {
            this.head = head;
            this.tick = tick;
        }
    }

    private static final class Level {
        final double y;
        final boolean sticky;
        Head[] heads = {};
        long[] falls;

        Level(double y, boolean sticky) {
            this.y = y;
            this.sticky = sticky;
        }

        void add(Head head) {
            heads = Arrays.copyOf(heads, heads.length + 1);
            heads[heads.length - 1] = head;
        }
    }

    private static final class Hit {
        final Level level;
        final int tick;

        Hit(Level level, int tick) {
            this.level = level;
            this.tick = tick;
        }

        long falls(int pad) {
            long ways = shifted(level.falls[pad]);
            return ways == 0 || !level.sticky ? ways : later(Long.numberOfTrailingZeros(ways));
        }

        private long shifted(long ways) {
            int more = tick - 1;
            if (more == 0 || ways == 0) return ways;
            if (more >= BITS) return 1L << BITS;
            return ways >>> BITS - more == 0 ? ways << more : ways << more | 1L << BITS;
        }
    }

    private static final int BITS = 63;
    private static final double HAIR = 0.01;
    private static final double POOL_RISE = 2.01;
    private static final int MOST_RISES = 12;
    private static final boolean RISES = !"false".equals(System.getProperty("pkc.map.rises"));
    private static final double BODY = 1.8F;
    private static final double WET = 0.31;
    private static final double SAG = 0.0785;
    private static final double PIECE = 1.6;
    private static final double SPRING = 0.2;
    private static final double SOAKED = 0.001;
    private static final int SLICES = Integer.getInteger("pkc.back.slices", 8);
    private static final double LOW = 1.65F;
    private static final Bump[] FREE = new Bump[0];
    private static final Hit[] CLEAR = new Hit[0];
    private Level[] levels;
    private static final double ROOMY = 2.0e-6;
    private static final boolean ROOM = !"false".equals(System.getProperty("pkc.proof.room"));
    private final List<Head> heads = new ArrayList<Head>();
    private final List<Head> media = new ArrayList<Head>();
    private final List<Pad> woven = new ArrayList<Pad>();
    final ExactBlocksEffects effects;
    private final double[] jump;
    private final double[] walked = new double[LONGEST + 1];
    private final double[] hung = new double[LONGEST + 1];
    private final double[] waded = new double[LONGEST + 1];
    private double[] soar;
    private double lift;
    private final double launch;
    private final boolean paced;
    private final Pace loose;
    private final Pace dry;
    private final Set<List<Integer>> slick = new HashSet<List<Integer>>();
    private final double[] dryLeads = new double[LONGEST + 1];
    private final double[] dryPushes = new double[LONGEST + 1];
    private double entry;
    private int pools;
    ExactWaterBodies bodies;
    private double highest;
    double apex;
    double lowStart;
    private final double[] far = new double[LONGEST + 1];
    private final ProofSearch.Goal goal;
    private final double keep;
    private final double overrun;
    final double fastest;
    private final double past;
    private List<Pad> pads = new ArrayList<Pad>();
    private static final double LEAP = 6.0;
    private final Map<Long, List<Head>> over = new HashMap<Long, List<Head>>();
    private BooleanSupplier stop;
    private final FastPlayer begin;
    private double rise;
    private Head[] webs = new Head[0];
    private int[][] webWays = new int[0][];
    private ExactPads grid;
    private long[][] flights;
    private double[][] swift;
    private long[][] drops;
    private long[][] leapt;
    private final Map<List<Object>, long[]> bumped = new ConcurrentHashMap<List<Object>, long[]>();
    private Pad[] useful = new Pad[0];
    private static final int MOST_WINDOWS = 20000;
    private static final double HEIGHT_GRID = 64.0D;
    private static final double SPEED_GRID = 256.0D;
    private final Map<Window, Window> windows = new ConcurrentHashMap<Window, Window>();
    private final double[] airLeads = new double[LONGEST + 1];
    private final double[] airPushes = new double[LONGEST + 1];
    private final double[] groundLeads = new double[LONGEST + 1];
    private final double[] groundPushes = new double[LONGEST + 1];

    private static double[] arc(double speed) {
        return arc(speed, MovementRules.SPEED_CUT_1_8);
    }

    private static double[] arc(double speed, double cut) {
        double[] out = new double[LONGEST + 1];
        double y = 0.0;
        double v = speed;
        for (int n = 1; n <= LONGEST; n++) {
            y += v;
            out[n] = y;
            v = (v - 0.08D) * 0.9800000190734863D;
            if (Math.abs(v) < cut) v = 0.0D;
        }
        return out;
    }

    ProofMap(List<FastWorld> worlds, double[] region, ProofSearch.Goal goal, FastPlayer start) {
        this(worlds, region, goal, start, null);
    }

    ProofMap(List<FastWorld> worlds, double[] region, ProofSearch.Goal goal, FastPlayer start, BooleanSupplier stop) {
        this.stop = stop;
        effects = ExactBlocksEffects.of(start, worlds.get(0));
        jump = arc(effects.leap, effects.game.speedCut);
        begin = start;
        boolean ice = false;
        double top = region[4];
        for (int x = floor(region[0]); x <= floor(region[3]); x++) {
            for (int z = floor(region[2]); z <= floor(region[5]); z++) {
                if (stop != null && stop.getAsBoolean()) throw new CancellationException();
                for (int y = floor(region[1]); y <= floor(region[4]); y++) {
                    ice |= read(worlds, x, y, z);
                }
            }
        }
        if (start.inWeb) {
            int x = floor(start.posX);
            int z = floor(start.posZ);
            media.add(new Head(x - WET, x + 1 + WET, z - WET, z + 1 + WET, floor(start.posY), false));
        }
        if (!within(worlds, start)) {
            pads = open(worlds, pads);
            if (ROOM) roomy(worlds, effects.game.lowSneak ? LOW : BODY);
        }
        if (ExactWater.ON) for (double[] b : ExactWater.pools(worlds, region)) {
            Pad pool = new Pad(b[0], b[3], b[2], b[5], b[1], b[4], false, false);
            pool.pool = true;
            pads.add(pool);
        }
        if (ExactWater.ON && ExactWaterBodies.ON && worlds.get(0).rules() == MovementRules.V1_8_9) bodies = new ExactWaterBodies(worlds, pads);
        highest = Math.max(top + Math.max(2.0, effects.apex + 0.5), start.posY + fallen(start.motionY));
        this.goal = goal;
        double fast = Math.max(effects.topSpeed, ExactStart.speed(start));
        boolean slippery = slippery();
        launch = fast;
        paced = !ice && (slippery || launch > effects.topSpeed);
        keep = ice ? 0.8919 : slippery ? 0.7281 : 0.5461;
        if (slippery) fast = Math.max(fast, effects.slimeSpeed);
        if (ice) fast = Math.max(fast, effects.iceSpeed);
        fastest = fast;
        loose = new Pace(fast, keep);
        dry = ice ? loose : new Pace(effects.topSpeed, 0.5461);
        overrun = loose.overrun;
        past = loose.past;
        System.arraycopy(loose.walked, 0, walked, 0, walked.length);
        System.arraycopy(loose.waded, 0, waded, 0, waded.length);
        double hang = 0.2122;
        for (int n = 1; n <= LONGEST; n++) {
            hung[n] = hung[n - 1] + hang;
            hang = hang * 0.9101 + AIR_PUSH;
        }
        entry = start.motionY;
        lift = Math.max(start.motionY, (effects.leap - 0.08D) * 0.9801D);
        soar = ExactWater.soar(LONGEST, slippery ? 4.0 : lift, effects.game.speedCut);
        reach(false, keep, airLeads, airPushes);
        reach(true, keep, groundLeads, groundPushes);
        reach(true, ice ? keep : 0.5461, dryLeads, dryPushes);
        List<Pad> goals = new ArrayList<Pad>();
        for (Pad p : pads) {
            if (p.touch() || Math.abs(p.low - goal.y) > goal.tolerance + EDGE) continue;
            Pad g = atGoal(p);
            if (g != null) goals.add(g);
        }
        pads.addAll(goals);
        far(fast);
        markSteps();
        if (SEALS && !within(worlds, start)) seal(worlds, effects.game.lowSneak ? LOW : BODY);
        slip(worlds, effects.game.lowSneak ? LOW : BODY);
        rise();
        lift();
        if (LEDGES) hover(worlds, effects.game.lowSneak ? LOW : BODY, !within(worlds, start));
        List<Pad> held = new ArrayList<Pad>();
        for (Pad p : pads) {
            if (p.touch() || p.goal || p.low >= goal.y - goal.tolerance - EDGE || !reachesGoal(p)) continue;
            Pad g = atGoal(p);
            if (g != null) held.add(g);
        }
        pads.addAll(held);
        for (double[] f : FACTS) if (f[5] >= NEVER) pads.removeIf(p -> !p.touch() && !p.goal && told(p, f));
        if (FEED) pads = bySpeed(pads);
        if (WOVEN && !media.isEmpty()) {
            for (Head m : media) for (int k = 0; k < SLICES; k++) woven.add(slice(m, k));
            pads.addAll(woven);
            lift();
        }
        loosen();
        grid = new ExactPads(pads, stop);
        overhead();
        if (JOINS) join();
    }

    private void join() {
        List<Pad> out = new ArrayList<Pad>();
        Map<List<Object>, List<Pad>> floors = new LinkedHashMap<List<Object>, List<Pad>>();
        for (Pad p : pads) {
            if (plain(p)) floors.computeIfAbsent(Arrays.<Object>asList(p.low, p.high, p.sealed), any -> new ArrayList<Pad>()).add(p);
            else out.add(p);
        }
        int before = pads.size();
        for (List<Pad> floor : floors.values()) out.addAll(joined(joined(floor, true), false));
        if (out.size() == before) return;
        pads = out;
        grid = new ExactPads(pads, stop);
    }

    private boolean plain(Pad p) {
        return !p.touch() && !p.goal && !p.slime && p.straight && !p.snags && !p.trips && p.near.length == 0 && p.hang <= p.low && p.foot >= p.low && !slick(p) && bumps(p).length == 0;
    }

    private static List<Pad> joined(List<Pad> all, boolean wide) {
        Map<List<Double>, List<Pad>> rows = new LinkedHashMap<List<Double>, List<Pad>>();
        for (Pad p : all) rows.computeIfAbsent(wide ? Arrays.asList(p.z0, p.z1) : Arrays.asList(p.x0, p.x1), any -> new ArrayList<Pad>()).add(p);
        List<Pad> out = new ArrayList<Pad>();
        for (List<Pad> row : rows.values()) {
            row.sort((a, b) -> Double.compare(wide ? a.x0 : a.z0, wide ? b.x0 : b.z0));
            Pad last = null;
            for (Pad p : row) {
                if (last == null || (wide ? p.x0 > last.x1 : p.z0 > last.z1)) {
                    if (last != null) out.add(last);
                    last = p;
                    continue;
                }
                Pad made = new Pad(Math.min(last.x0, p.x0), Math.max(last.x1, p.x1), Math.min(last.z0, p.z0), Math.max(last.z1, p.z1), p.low, p.high, false, false);
                made.sealed = p.sealed;
                made.straight = true;
                made.foot = p.foot;
                made.pace = p.pace;
                made.soar = p.soar;
                last = made;
            }
            if (last != null) out.add(last);
        }
        return out;
    }

    private void reach(boolean ground, double keep, double[] leads, double[] pushes) {
        double carry = 1.0;
        double speed = 0.0;
        for (int n = 1; n <= LONGEST; n++) {
            speed += n == 1 && ground ? effects.jumpPush : AIR_PUSH;
            leads[n] = leads[n - 1] + carry;
            pushes[n] = pushes[n - 1] + speed;
            double kept = n == 1 && ground ? keep : 0.9101;
            carry *= kept;
            speed *= kept;
        }
    }

    static List<double[]> facts(String text) {
        List<double[]> out = new ArrayList<double[]>();
        for (String part : text.split(",")) {
            if (part.trim().isEmpty()) continue;
            String[] numbers = part.trim().split(":");
            double[] fact = new double[6];
            for (int i = 0; i < fact.length; i++) fact[i] = i == 5 && numbers[i].equals("never") ? NEVER : Double.parseDouble(numbers[i]);
            out.add(fact);
        }
        return out;
    }

    private boolean told(Pad p, double[] f) {
        return p.x0 - past >= f[0] && p.x1 + past <= f[1] && p.z0 - past >= f[2] && p.z1 + past <= f[3] && p.low >= f[4] - EDGE && p.high <= f[4] + EDGE;
    }

    private static List<Pad> bySpeed(List<Pad> all) {
        List<Pad> out = new ArrayList<Pad>();
        for (Pad p : all) {
            if (!p.slime || p.touch() || p.goal) {
                out.add(p);
                continue;
            }
            for (int i = 0; i + 1 < SPEEDS.length; i++) {
                Pad made = new Pad(p.x0, p.x1, p.z0, p.z1, p.low, p.high, false, true);
                made.near = p.near;
                double[][] between = new double[PARTS + 1][];
                for (int k = 0; k <= PARTS; k++) between[k] = arc(sprung(k == PARTS ? SPEEDS[i + 1] : SPEEDS[i] + k * (SPEEDS[i + 1] - SPEEDS[i]) / PARTS));
                made.sealed = p.sealed;
                made.straight = p.straight;
                made.hang = p.hang;
                made.cap = p.cap;
                made.snags = p.snags;
                made.risen = p.risen;
                made.sunk = p.sunk;
                made.slowest = SPEEDS[i];
                made.swiftest = SPEEDS[i + 1];
                made.springs = arc(sprung(SPEEDS[i + 1]));
                made.weakest = arc(sprung(SPEEDS[i]));
                made.between = between;
                out.add(made);
            }
        }
        return out;
    }

    private static double[] speeds() {
        List<Double> out = new ArrayList<Double>();
        out.add(0.0);
        for (double v = 0.12; v < LARGEST_FALL; v += v < 0.9 ? 0.03 : v < 2.1 ? 0.06 : 0.2) out.add(v);
        out.add(LARGEST_FALL);
        double[] all = new double[out.size()];
        for (int i = 0; i < all.length; i++) all[i] = out.get(i);
        return all;
    }

    private static double sprung(double speed) {
        return Math.max(0.0, (speed - 0.08D) * 0.9800000190734863D);
    }

    private static double swiftest(double[] flight, double[] slower, double high, Pad to) {
        double bottom = to.low;
        for (double floor : to.near) bottom = Math.min(bottom, floor);
        double best = 0.0;
        for (int n = 1; n <= LONGEST; n++) {
            if (flight[n] >= flight[n - 1]) continue;
            if (high + flight[n - 1] < bottom - EDGE) return best + EDGE;
            best = Math.max(best, slower[n - 1] - slower[n]);
        }
        return LARGEST_FALL;
    }

    private static double nextTick(double[] flight, double high, Pad to) {
        double bottom = to.low;
        for (double floor : to.near) bottom = Math.min(bottom, floor);
        double best = 0.0;
        for (int n = 1; n < LONGEST; n++) {
            if (flight[n] >= flight[n - 1]) continue;
            if (high + flight[n - 1] < bottom - EDGE) return best + EDGE;
            best = Math.max(best, flight[n] - flight[n + 1]);
        }
        return LARGEST_FALL;
    }

    private double swiftest(Pad from, Pad to) {
        double[] row = swift[from.kind];
        if (row == null) row = swift[from.kind] = new double[swift.length];
        if (row[to.kind] == 0.0) row[to.kind] = fastest(from, to);
        return row[to.kind];
    }

    private double bouncing(Pad from, Pad to) {
        double best = 0.0;
        if (above(from) > 0) {
            for (double up : from.springs) best = Math.max(best, up);
            best = swiftest(DROP, DROP, from.high + best, to);
        }
        for (int i = 0; i + 1 < from.between.length; i++) best = Math.max(best, swiftest(from.between[i + 1], from.between[i], from.high, to));
        return best;
    }

    private double fastest(Pad from, Pad to) {
        if (from.pool) return highest < Double.POSITIVE_INFINITY ? nextTick(DROP, Math.max(highest, from.high), to) : LARGEST_FALL;
        if (from.ladder) return Math.max(nextTick(HANG, from.high, to), nextTick(SLIP, from.high, to));
        double best = Math.max(swiftest(jump, jump, from.high, to), swiftest(DROP, DROP, from.high + Math.max(effects.apex, 2 * STEP), to));
        if (to.low <= from.high + STEP + EDGE && to.high >= from.foot - EDGE) best = Math.max(best, stepped());
        return from.slime ? from.springs == null ? LARGEST_FALL : Math.max(best, bouncing(from, to)) : best;
    }

    private double swiftest(double[] flight, double high, boolean ground, Pad to) {
        double best = nextTick(flight, high, to);
        if (!ground) return best;
        if (to.low <= high + STEP + EDGE) best = Math.max(best, stepped());
        return Math.max(best, Math.max(swiftest(jump, jump, high, to), swiftest(DROP, DROP, high + Math.max(effects.apex, 2 * STEP), to)));
    }

    private double stepped() {
        return effects.leap / 0.98 + 0.0801;
    }

    private boolean tooSlow(Pad from, Pad to) {
        return to.slowest > 0.0 && swiftest(from, to) < to.slowest;
    }

    static boolean springs(Pad p, double vy) {
        return p.slowest <= 0.0 || vy / 0.98 + 0.0801 >= p.slowest;
    }

    private Pad atGoal(Pad p) {
        double x0 = Math.max(p.x0 - past, goal.minX);
        double x1 = Math.min(p.x1 + past, goal.maxX);
        double z0 = Math.max(p.z0 - past, goal.minZ);
        double z1 = Math.min(p.z1 + past, goal.maxZ);
        if (x0 > x1 + EDGE || z0 > z1 + EDGE) return null;
        Pad g = new Pad(x0, x1, z0, z1, p.low, p.high, false, p.slime);
        g.near = p.near;
        g.hang = p.hang;
        g.cap = p.cap;
        g.snags = p.snags;
        g.risen = p.risen;
        g.sunk = p.sunk;
        g.foot = p.foot;
        g.trips = p.trips;
        g.kind = p.kind;
        g.toGoal = 0;
        g.goal = true;
        return g;
    }

    private boolean reachesGoal(Pad p) {
        return p.high >= goal.y - goal.tolerance - EDGE;
    }

    private static double fallen(double vy) {
        int n = 1;
        while (n < LONGEST && DROP[n - 1] - DROP[n] < -vy) n++;
        return vy < DROP[1] ? -DROP[n] : 0.0;
    }

    private void far(double fast) {
        double walk = Math.max(0.1301, (effects.jumpPush - 0.2) * 1.03);
        double air = fast;
        double run = fast;
        double airWay = 0.0;
        double runWay = 0.0;
        for (int n = 1; n <= LONGEST; n++) {
            double fly = air + AIR_PUSH;
            double leap = run + effects.jumpPush;
            double step = run + walk;
            double nextAirWay = Math.max(airWay + fly, runWay + leap);
            double nextRunWay = Math.max(airWay + fly, runWay + step);
            air = Math.max(fly * 0.9101, leap * keep);
            run = Math.max(fly * 0.9101, step * keep);
            airWay = nextAirWay;
            runWay = nextRunWay;
            far[n] = Math.max(airWay, runWay);
        }
    }

    private boolean slippery() {
        if (!slick.isEmpty()) return true;
        for (Pad p : pads) if (p.slime) return true;
        return false;
    }

    private boolean slick(double x0, double x1, double z0, double z1, double low, double high) {
        if (slick.isEmpty()) return false;
        int left = floor(x0 - EDGE);
        int right = floor(x1 + EDGE);
        int back = floor(z0 - EDGE);
        int front = floor(z1 + EDGE);
        int down = floor(low - EDGE) - 1;
        int up = floor(high + EDGE) - 1;
        if ((right - left + 1.0) * (front - back + 1.0) * (up - down + 1.0) > slick.size()) {
            for (List<Integer> c : slick) {
                if (c.get(0) >= left && c.get(0) <= right && c.get(1) >= down && c.get(1) <= up && c.get(2) >= back && c.get(2) <= front) return true;
            }
            return false;
        }
        for (int x = left; x <= right; x++) {
            for (int z = back; z <= front; z++) {
                for (int y = down; y <= up; y++) if (slick.contains(Arrays.asList(x, y, z))) return true;
            }
        }
        return false;
    }

    private boolean slick(Pad p) {
        if (p.touch()) return false;
        if (p.slime) return true;
        double low = Math.min(p.low, p.foot);
        double high = p.high;
        for (double floor : p.near) {
            low = Math.min(low, floor);
            high = Math.max(high, floor);
        }
        return slick(p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past, low, high);
    }

    private void loosen() {
        for (Pad p : pads) {
            p.pace = loose;
            p.soar = soar;
            p.bumps = null;
        }
    }

    private boolean pace(int horizon) {
        if (!paced) return false;
        int[] first = new int[pads.size()];
        List<Pad> springs = new ArrayList<Pad>();
        for (int i = 0; i < first.length; i++) {
            Pad p = pads.get(i);
            p.slick = slick(p);
            boolean open = p.fromStart + p.toGoal <= horizon;
            first[i] = open && p.slick ? 0 : NEVER;
            if (open && p.slime) springs.add(p);
        }
        int[] apart = new int[first.length];
        for (int i = 0; i < apart.length; i++) apart[i] = pads.get(i).toGoal > horizon ? NEVER : 0;
        int[] age = grid.spread(first, apart, horizon, onward());
        double base = effects.topSpeed;
        double begun = Math.max(0.0, launch - base);
        double push = 0.201 + (effects.jumpPush - 0.2) * 0.43;
        double slid = fastest - base;
        Pace sliding = loose;
        for (int turn = 0; turn < 4; turn++) {
            double back = faded(again(horizon) - 2);
            double next = begun;
            for (int round = 0; round < 200; round++) next = Math.max(begun, back * ((base + next + push) * 0.7281 - base));
            next += 1.0e-6;
            if (next >= slid - 1.0e-3) break;
            slid = next;
            sliding = new Pace(base + slid, 0.7281);
            for (Pad p : pads) {
                if (!p.slick) continue;
                p.pace = sliding;
                p.bumps = null;
            }
        }
        double left = Math.max(0.0, (base + slid + push) * 0.7281 - base);
        Map<Double, Pace> known = new HashMap<Double, Pace>();
        Map<Double, double[]> rises = new HashMap<Double, double[]>();
        for (int i = 0; i < age.length; i++) {
            Pad p = pads.get(i);
            if (p.slick) {
                p.pace = sliding;
                continue;
            }
            double more = begun * faded(Math.min(LONGEST, p.fromStart) - 1);
            if (age[i] < NEVER) more = Math.max(more, left * faded(Math.min(LONGEST, age[i]) - 2));
            p.pace = known.computeIfAbsent(Math.min(fastest, base + more), fast -> new Pace(fast, 0.5461));
            if (p.pool) p.soar = rises.computeIfAbsent(thrown(springs, p.low), up -> ExactWater.soar(LONGEST, up, effects.game.speedCut));
        }
        return true;
    }

    private int again(int horizon) {
        List<Pad> open = new ArrayList<Pad>();
        List<Pad> slides = new ArrayList<Pad>();
        int[] first = new int[pads.size()];
        int[] apart = new int[first.length];
        for (int i = 0; i < first.length; i++) {
            Pad p = pads.get(i);
            boolean used = p.fromStart + p.toGoal <= horizon;
            first[i] = used && p.slick ? 0 : NEVER;
            apart[i] = used ? 0 : NEVER;
            if (used && p.slick) slides.add(p);
        }
        if (slides.isEmpty()) return LONGEST;
        int[] left = grid.spread(first, apart, horizon, homeward());
        int[] rest = new int[first.length];
        int count = 0;
        for (int i = 0; i < first.length; i++) {
            if (apart[i] == NEVER || pads.get(i).ladder || left[i] >= LONGEST) continue;
            rest[count++] = left[i];
            open.add(pads.get(i));
        }
        int least = LONGEST;
        for (Pad p : slides) {
            double low = p.foot > p.low - STEP || chained(p, open, past + walked[1]) ? p.foot : p.low;
            List<Pad> lips = lips(p, low, open);
            for (int i = 0; i < count; i++) if (rest[i] + 1 < least) least = Math.min(least, rest[i] + leapt(p, open.get(i), low, lips));
        }
        return Math.max(2, least);
    }

    private List<Pad> lips(Pad from, double low, List<Pad> open) {
        List<Pad> out = new ArrayList<Pad>();
        for (Pad q : open) {
            if (q.touch() || q.low <= low + Math.min(effects.leap, STEP) - 0.02 || q.low > from.high + STEP + EDGE) continue;
            if (gap(from, q.x0, q.x1, q.z0, q.z1) <= past + walked[1]) out.add(q);
        }
        return out;
    }

    private int leapt(Pad from, Pad to, double low, List<Pad> lips) {
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE - from.pace.overrun;
        int need = 1;
        while (need < LONGEST && from.pace.walked[need] < gap) need++;
        if (need >= LONGEST) return LONGEST;
        long ways = leaps(low, from.high, to, false);
        for (Bump b : bumps(from)) ways |= flight(b, to);
        for (Pad q : lips) ways |= lands(DROP, 1, q.low, q.low, to);
        ways &= later(need);
        return ways == 0 ? LONGEST : Long.numberOfTrailingZeros(ways);
    }

    private static boolean chained(Pad from, List<Pad> open, double margin) {
        if (from.near.length > 0) return true;
        for (Pad q : open) {
            if (q.touch() || q.foot >= q.low || q.low >= from.low || q.low < from.low - STEP - EDGE) continue;
            if (gap(from, q.x0, q.x1, q.z0, q.z1) <= margin) return true;
        }
        return false;
    }

    private static double faded(int ticks) {
        double out = 1.0;
        for (int n = 0; n < ticks; n++) out *= 0.9101;
        return out;
    }

    private double thrown(List<Pad> springs, double level) {
        double most = lift;
        for (Pad p : springs) {
            int n = 1;
            while (n < LONGEST && DROP[n] > p.low - highest) n++;
            double speed = fall(DROP, n);
            double y = p.high;
            while (speed > most) {
                y += speed;
                if (y >= level - EDGE) most = Math.max(most, speed);
                speed = Math.max((speed - 0.08D) * 0.98001D, speed * 0.80001D + 0.0201D);
            }
        }
        return Math.min(4.0, most);
    }

    private ExactPads.Hop homeward() {
        return new Hops() {
            @Override
            public int ticks(int known, int open, int most) {
                return ProofMap.this.ticks(pads.get(open), pads.get(known), most + 1);
            }

            @Override
            public boolean rises(double knownLow, double knownHigh, double openLow, double openHigh, boolean springs) {
                return springs || knownLow - STEP <= openHigh + effects.apex + EDGE;
            }
        };
    }

    private ExactPads.Hop onward() {
        return new Hops() {
            @Override
            public int ticks(int known, int open, int most) {
                return ProofMap.this.ticks(pads.get(known), pads.get(open), most + 1);
            }

            @Override
            public boolean rises(double knownLow, double knownHigh, double openLow, double openHigh, boolean springs) {
                return springs || openLow - STEP <= knownHigh + effects.apex + EDGE;
            }
        };
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private boolean read(List<FastWorld> worlds, int x, int y, int z) {
        boolean ice = false;
        boolean covered = true;
        boolean held = true;
        for (FastWorld w : worlds) {
            covered &= full(w.at(x, y + 1, z));
            held &= full(w.at(x, y - 1, z));
        }
        Set<BlockKind> seen = new HashSet<BlockKind>();
        for (FastWorld w : worlds) {
            BlockKind kind = w.at(x, y, z);
            if (!seen.add(kind) && !effects.game.hatchLadders) continue;
            if (kind.slipperiness > 0.81F) ice = true;
            else if (kind.slipperiness > 0.61F) slick.add(Arrays.asList(x, y, z));
            if (kind.has(ExactWater.ON ? BlockKind.WEB : BlockKind.WEB | BlockKind.WATER | BlockKind.LAVA)) media.add(new Head(x - WET, x + 1 + WET, z - WET, z + 1 + WET, y, false));
            if (effects.game.climbs(w, x, y, z)) {
                for (double at = y; at < y + 1; at += RUNG) {
                    pads.add(new Pad(x, x + 1, z, z + 1, at, Math.min(y + 1, at + RUNG), true, false));
                }
            }
            double half = ProofRuleLines.HALF;
            for (int i = 0; i < kind.boxCount; i++) {
                double[] b = ProofRuleLines.box(kind, i, x, y, z);
                if (!(held && b[1] <= y)) heads.add(new Head(b[0] - half, b[3] + half, b[2] - half, b[5] + half, b[1] - BODY, slimeUnder(worlds, x, floor(b[1] - BODY - 0.20000000298023224D), z)));
                if (effects.game.lowSneak && !(held && b[1] <= y)) heads.add(new Head(b[0] - half, b[3] + half, b[2] - half, b[5] + half, b[1] - LOW, slimeUnder(worlds, x, floor(b[1] - LOW - 0.20000000298023224D), z)));
                if (covered && b[4] >= y + 1) continue;
                pads.add(new Pad(b[0] - half, b[3] + half, b[2] - half, b[5] + half, b[4], b[4], false, slimeUnder(worlds, x, floor(b[4] - 0.20000000298023224D), z)));
            }
        }
        return ice;
    }

    private static boolean within(List<FastWorld> worlds, FastPlayer start) {
        double half = ProofRuleLines.HALF - 1.0e-6;
        for (int x = floor(start.posX - half); x <= floor(start.posX + half); x++) {
            for (int z = floor(start.posZ - half); z <= floor(start.posZ + half); z++) {
                for (int y = floor(start.posY) - 1; y <= floor(start.posY + BODY); y++) {
                    for (FastWorld w : worlds) {
                        BlockKind kind = w.at(x, y, z);
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = ProofRuleLines.box(kind, i, x, y, z);
                            if (b[0] < start.posX + half && b[3] > start.posX - half && b[2] < start.posZ + half && b[5] > start.posZ - half
                                    && b[1] < start.posY + BODY - EDGE && b[4] > start.posY + EDGE) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static List<Pad> open(List<FastWorld> worlds, List<Pad> pads) {
        List<Pad> out = new ArrayList<Pad>();
        for (Pad p : pads) {
            Pad cut = open(worlds, p);
            if (cut != null) out.add(cut);
        }
        return out;
    }

    private static Pad open(List<FastWorld> worlds, Pad p) {
        double[] at = {p.x0, p.x1, p.z0, p.z1};
        double half = p.ladder ? 0.0 : ProofRuleLines.HALF;
        int x0 = floor(p.x0 + half);
        int x1 = floor(p.x1 - half - EDGE);
        int z0 = floor(p.z0 + half);
        int z1 = floor(p.z1 - half - EDGE);
        int y0 = floor(p.low);
        boolean cut = false;
        for (int round = 0; round < 2; round++) {
            for (int x = x0 - 1; x <= x1 + 1; x++) {
                for (int z = z0 - 1; z <= z1 + 1; z++) {
                    for (int y = y0 - 1; y <= y0 + 2; y++) {
                        BlockKind kind = worlds.get(0).at(x, y, z);
                        if (kind.boxCount == 0) continue;
                        boolean always = true;
                        for (FastWorld w : worlds) always &= w.at(x, y, z) == kind;
                        if (!always) continue;
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = ProofRuleLines.box(kind, i, x, y, z);
                            if (b[1] >= p.low + BODY - EDGE || (p.ladder ? b[4] < p.high - 1.0e-9 : b[4] <= p.low + EDGE)) continue;
                            boolean wideX = across(b[0], b[3], at[0], at[1]) || !p.ladder && b[0] <= p.x0 + half + 1.0e-9 && b[3] >= p.x1 - half - 1.0e-9;
                            boolean wideZ = across(b[2], b[5], at[2], at[3]) || !p.ladder && b[2] <= p.z0 + half + 1.0e-9 && b[5] >= p.z1 - half - 1.0e-9;
                            if (wideX && wideZ) return null;
                            if (wideZ) cut |= shorten(at, 0, b[0], b[3]);
                            if (wideX) cut |= shorten(at, 2, b[2], b[5]);
                            if (at[0] >= at[1] || at[2] >= at[3]) return null;
                        }
                    }
                }
            }
        }
        return cut ? new Pad(at[0], at[1], at[2], at[3], p.low, p.high, p.ladder, p.slime) : p;
    }

    private static boolean across(double low, double high, double from, double to) {
        double half = ProofRuleLines.HALF - 2.0e-6;
        return low - half <= from && high + half >= to;
    }

    private static boolean shorten(double[] at, int side, double low, double high) {
        double half = ProofRuleLines.HALF - 2.0e-6;
        boolean cut = false;
        if (low - half <= at[side] && high + half > at[side]) {
            at[side] = high + half;
            cut = true;
        }
        if (high + half >= at[side + 1] && low - half < at[side + 1]) {
            at[side + 1] = low - half;
            cut = true;
        }
        return cut;
    }

    private static boolean full(BlockKind kind) {
        return kind.boxCount == 1 && kind.boxes[0] <= 0 && kind.boxes[1] <= 0 && kind.boxes[2] <= 0
                && kind.boxes[3] >= 1 && kind.boxes[4] >= 1 && kind.boxes[5] >= 1;
    }

    private boolean slimeUnder(List<FastWorld> worlds, int x, int y, int z) {
        for (FastWorld w : worlds) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) if (effects.game.bounces(w.at(x + dx, y, z + dz))) return true;
            }
        }
        return false;
    }

    private static List<double[]> beside(List<FastWorld> worlds, double x0, double x1, double z0, double z1, double low, double high) {
        List<double[]> out = new ArrayList<double[]>();
        double half = ProofRuleLines.HALF;
        for (int x = floor(x0 - 1.0); x <= floor(x1 + 1.0); x++) {
            for (int z = floor(z0 - 1.0); z <= floor(z1 + 1.0); z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind kind = worlds.get(0).at(x, y, z);
                    boolean always = kind.boxCount > 0;
                    for (int w = 1; w < worlds.size() && always; w++) always = worlds.get(w).at(x, y, z) == kind;
                    for (int i = 0; i < kind.boxCount && always; i++) {
                        double[] b = ProofRuleLines.box(kind, i, x, y, z);
                        if (b[1] < high - EDGE && b[4] > low + EDGE) out.add(new double[] {b[0] - half, b[3] + half, b[2] - half, b[5] + half});
                    }
                }
            }
        }
        return out;
    }

    private void seal(List<FastWorld> worlds, double body) {
        for (Pad p : pads) {
            if (p.touch()) continue;
            double[] own = {p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past};
            p.sealed = covered(own, beside(worlds, own[0], own[1], own[2], own[3], p.low - 2 * EDGE, p.low - STEP + body));
            p.straight = p.sealed || !varies(worlds, own, p.low, body) && !cornered(own, beside(worlds, own[0], own[1], own[2], own[3], p.low - 2 * EDGE, p.low - STEP + body), overrun);
        }
    }

    private static boolean varies(List<FastWorld> worlds, double[] own, double low, double body) {
        double half = ProofRuleLines.HALF;
        for (int x = floor(own[0] - 1.0); x <= floor(own[1] + 1.0); x++) {
            for (int z = floor(own[2] - 1.0); z <= floor(own[3] + 1.0); z++) {
                for (int y = floor(low - STEP) - 1; y <= floor(low + BODY); y++) {
                    BlockKind first = worlds.get(0).at(x, y, z);
                    boolean always = true;
                    for (FastWorld w : worlds) always &= w.at(x, y, z) == first;
                    for (FastWorld w : worlds) {
                        BlockKind kind = w.at(x, y, z);
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = ProofRuleLines.box(kind, i, x, y, z);
                            if (b[4] <= low - STEP - EDGE || b[1] >= low + BODY + EDGE) continue;
                            if (b[0] - half >= own[1] || b[3] + half <= own[0] || b[2] - half >= own[3] || b[5] + half <= own[2]) continue;
                            if (!always || b[4] <= low - EDGE || b[1] >= low - STEP + body - EDGE) return true;
                        }
                        if (always) break;
                    }
                }
            }
        }
        return false;
    }

    private static boolean cornered(double[] own, List<double[]> walls, double move) {
        Double[] xs = cuts(own, walls, 0).toArray(new Double[0]);
        Double[] zs = cuts(own, walls, 2).toArray(new Double[0]);
        boolean[][] open = new boolean[xs.length - 1][zs.length - 1];
        for (int i = 0; i < open.length; i++) for (int k = 0; k < open[i].length; k++) open[i][k] = !closed(walls, xs[i], xs[i + 1], zs[k], zs[k + 1]);
        List<int[]> rooms = new ArrayList<int[]>();
        for (int i = 0; i < open.length; i++) {
            for (int k = 0; k < open[i].length; k++) {
                if (!open[i][k]) continue;
                int right = i;
                while (right + 1 < open.length && open[right + 1][k]) right++;
                int front = k;
                while (front + 1 < open[i].length && open[i][front + 1]) front++;
                for (int a = i; a <= right; a++) {
                    for (int c = k; c <= front; c++) {
                        if (!open[a][c]) return true;
                        open[a][c] = false;
                    }
                }
                rooms.add(new int[] {i, right + 1, k, front + 1});
            }
        }
        for (int i = 0; i < rooms.size(); i++) {
            for (int k = i + 1; k < rooms.size(); k++) {
                int[] a = rooms.get(i);
                int[] b = rooms.get(k);
                double wide = Math.max(xs[a[0]] - xs[b[1]], xs[b[0]] - xs[a[1]]);
                double deep = Math.max(zs[a[2]] - zs[b[3]], zs[b[2]] - zs[a[3]]);
                if (Math.max(wide, deep) <= move) return true;
            }
        }
        return false;
    }

    private static boolean closed(List<double[]> walls, double x0, double x1, double z0, double z1) {
        for (double[] b : walls) if (b[0] + ROOMY <= x0 && b[1] - ROOMY >= x1 && b[2] + ROOMY <= z0 && b[3] - ROOMY >= z1) return true;
        return false;
    }

    private static boolean covered(double[] own, List<double[]> walls) {
        TreeSet<Double> xs = cuts(own, walls, 0);
        TreeSet<Double> zs = cuts(own, walls, 2);
        for (double x0 : xs) {
            Double x1 = xs.higher(x0);
            if (x1 == null) break;
            for (double z0 : zs) {
                Double z1 = zs.higher(z0);
                if (z1 == null) break;
                if (!closed(walls, x0, x1, z0, z1)) return false;
            }
        }
        return true;
    }

    private static TreeSet<Double> cuts(double[] own, List<double[]> walls, int axis) {
        TreeSet<Double> out = new TreeSet<Double>();
        out.add(own[axis]);
        out.add(own[axis + 1]);
        for (double[] b : walls) {
            double low = b[axis] + ROOMY;
            double high = b[axis + 1] - ROOMY;
            if (low > own[axis] && low < own[axis + 1]) out.add(low);
            if (high > own[axis] && high < own[axis + 1]) out.add(high);
        }
        return out;
    }

    private void roomy(List<FastWorld> worlds, double body) {
        List<Head> open = new ArrayList<Head>(heads.size());
        for (Head h : heads) {
            double[] own = {h.x0, h.x1, h.z0, h.z1};
            if (roomy(own, beside(worlds, h.x0, h.x1, h.z0, h.z1, h.y, h.y + body))) open.add(new Head(own[0], own[1], own[2], own[3], h.y, h.sticky));
        }
        heads.clear();
        roofs = -1;
        heads.addAll(open);
    }

    private static boolean roomy(double[] own, List<double[]> walls) {
        for (boolean again = true; again;) {
            again = false;
            for (double[] b : walls) {
                if (b[0] <= own[0] && b[1] >= own[1] && b[2] <= own[2] && b[3] >= own[3]) return false;
                for (int axis = 0; axis < 4; axis += 2) {
                    int cross = 2 - axis;
                    if (b[cross] > own[cross] || b[cross + 1] < own[cross + 1]) continue;
                    double low = b[axis] + ROOMY;
                    double high = b[axis + 1] - ROOMY;
                    if (low <= own[axis] && high >= own[axis + 1]) return false;
                    if (low <= own[axis] && high > own[axis]) {
                        own[axis] = high;
                        again = true;
                    } else if (high >= own[axis + 1] && low < own[axis + 1]) {
                        own[axis + 1] = low;
                        again = true;
                    }
                }
            }
        }
        return true;
    }

    private void markSteps() {
        ExactPads near = new ExactPads(pads, stop);
        for (Pad p : pads) {
            if (p.touch()) continue;
            TreeSet<Double> found = new TreeSet<Double>();
            for (Pad q : near.around(p, past, p.low - STEP - 3.92, p.low)) {
                if (q.touch() || q == p || q.low >= p.low - EDGE || q.low < p.low - STEP - 3.92 || gap(p, q.x0, q.x1, q.z0, q.z1) > past) continue;
                found.add(q.low);
            }
            p.near = new double[found.size()];
            int n = 0;
            for (double y : found) p.near[n++] = y;
        }
    }

    private void trip(ExactPads around) {
        if (footed != pads || footedCount != pads.size()) footing(around);
        footed = pads;
        footedCount = pads.size();
        for (Pad p : pads) p.trips = !p.touch() && (p.snags || p.foot < p.low - EDGE || p.brushes <= p.high + jump[1] + EDGE || p.ledge <= p.high + STEP + EDGE);
    }

    private List<Pad> footed;
    private int footedCount;
    private int roofs = -1;

    private void footing(ExactPads around) {
        for (Pad p : pads) {
            p.foot = p.low;
            p.trips = false;
            if (p.touch()) continue;
            if (p.sunk || !p.sealed && (!p.straight && p.near.length > 0 || beside(around, p))) p.foot = p.low - STEP - EDGE;
            else if (begin.onGround && above(p, begin.posY, begin.posY) && gap(p, begin.posX, begin.posX, begin.posZ, begin.posZ) <= walked[1]) p.foot = begin.posY;
        }
        around.bound();
        boolean more = true;
        while (more) {
            more = false;
            for (Pad p : pads) {
                if (p.touch() || p.sealed || p.straight || p.foot < p.low) continue;
                for (Pad q : around.around(p, past + walked[1], Double.NEGATIVE_INFINITY, p.low + STEP + EDGE)) {
                    if (q.foot >= p.low - EDGE || q.touch() || gap(p, q.x0, q.x1, q.z0, q.z1) > past + walked[1]) continue;
                    p.foot = p.low - STEP - EDGE;
                    more = true;
                    break;
                }
            }
        }
        for (Pad p : pads) {
            if (p.touch()) continue;
            double away = past + walked[1];
            p.brushes = Double.POSITIVE_INFINITY;
            p.ledge = Double.POSITIVE_INFINITY;
            for (Head h : away <= LEAP ? roofed(p) : heads) if (h.y >= p.foot - EDGE && h.y < p.brushes && gap(h, p.x0, p.x1, p.z0, p.z1) <= away) p.brushes = h.y;
            for (Pad q : around.around(p, away, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
                if (q == p || q.goal || q.touch() || q.low <= p.foot + EDGE || q.low >= p.ledge || gap(p, q.x0, q.x1, q.z0, q.z1) > away) continue;
                p.ledge = q.low;
            }
        }
    }

    private boolean beside(ExactPads around, Pad p) {
        for (Pad q : around.around(p, past + walked[1], Double.NEGATIVE_INFINITY, p.low)) {
            if (!q.touch() && q.low < p.low - EDGE && q.low >= p.low - STEP - EDGE && gap(p, q.x0, q.x1, q.z0, q.z1) <= past + walked[1]) return true;
        }
        return false;
    }

    private static boolean above(Pad q, double low, double high) {
        return !q.touch() && q.low > low + EDGE && q.low <= high + STEP + EDGE;
    }

    private boolean under(double x0, double x1, double z0, double z1, double low, double high, double away) {
        for (Head h : heads) if (brushed(h, low, high) && gap(h, x0, x1, z0, z1) <= away) return true;
        return false;
    }

    private boolean brushed(Head h, double low, double high) {
        return h.y >= low - EDGE && h.y <= high + jump[1] + EDGE;
    }

    private static boolean snagged(Pad q, double low, double high) {
        return q.snags && low <= q.high + EDGE && high >= q.foot - EDGE;
    }

    private boolean trips(double low, double high) {
        for (Head h : heads) if (brushed(h, low, high)) return true;
        for (Pad q : pads) if (above(q, low, high) || snagged(q, low, high)) return true;
        return false;
    }

    boolean trips(ProofNode node, double x0, double x1, double z0, double z1) {
        if (!node.ground) return false;
        if (node.slow == node.fast) {
            for (Pad q : view(node).over(this)) if (gap(q, x0, x1, z0, z1) <= walked[1] + EDGE) return true;
        } else {
            for (Pad q : pads) if ((above(q, node.low, node.high) || snagged(q, node.low, node.high)) && gap(q, x0, x1, z0, z1) <= walked[1] + EDGE) return true;
        }
        return under(x0, x1, z0, z1, node.low, node.high, walked[1] + EDGE);
    }

    private double dropped(Pad p, double floor) {
        if (p.fed < Double.POSITIVE_INFINITY) return blip(Math.min(highest, p.fed), floor);
        int n = 1;
        while (n < LONGEST && DROP[n] > floor - highest) n++;
        return fall(DROP, n);
    }

    private void slip(List<FastWorld> worlds, double body) {
        double move = Math.max(overrun, walked[1]) + EDGE;
        for (Pad p : pads) {
            if (p.touch()) continue;
            double[] top = {p.x0, p.x1, p.z0, p.z1};
            double[] from = {p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past};
            double[] own = {from[0] - move, from[1] + move, from[2] - move, from[3] + move};
            List<double[]> roofs = bodies(worlds, own, p.low - SAG + body - EDGE, p.low + LARGEST_FALL + STEP + BODY + EDGE, true);
            if (roofs.isEmpty()) continue;
            List<double[]> walls = bodies(worlds, own, p.low + EDGE, p.low + BODY + effects.leap, false);
            List<double[]> stood = beside(worlds, own[0], own[1], own[2], own[3], p.low, p.low + body);
            List<double[]> leapt = beside(worlds, own[0], own[1], own[2], own[3], p.low + effects.leap, p.low + effects.leap + body);
            for (double[] a : roofs) {
                boolean snags = a[4] < p.low + STEP + BODY + EDGE;
                double[][][] near = new double[2][][];
                double[][][] close = new double[2][][];
                for (double[] b : walls) {
                    if (a[5] > p.hang && slips(top, a, b, move, stood, roofs, null, close, body, true)) p.hang = a[5];
                    if (snags && !p.snags) p.snags = slips(from, a, b, move, leapt, roofs, null, near, body, true);
                }
            }
        }
    }

    private void hover(List<FastWorld> worlds, double body, boolean outside) {
        double move = Math.max(overrun, walked[1]) + EDGE;
        List<Pad> tops = new ArrayList<Pad>();
        for (Pad p : pads) if (!p.touch() && !p.goal) tops.add(p);
        ExactPads around = new ExactPads(tops, stop);
        around.bound();
        List<Pad> made = new ArrayList<Pad>();
        Map<Double, List<Pad>> lines = new HashMap<Double, List<Pad>>();
        for (Pad p : tops) {
            if (stop != null && stop.getAsBoolean()) throw new CancellationException();
            List<List<double[]>> held = Arrays.<List<double[]>>asList(null, null);
            List<double[]> open = new ArrayList<double[]>();
            open.add(new double[] {p.x0 - past, p.x1 + past, p.z0 - past, p.z1 + past, Math.min(p.low, p.foot), Math.max(p.high, p.low + SAG)});
            for (int i = 0; i < open.size(); i++) {
                for (double[] place : ledges(worlds, open.get(i), move, body, outside, begun(open.get(i)))) {
                    boolean slimy = slimy(worlds, place, Math.min(p.low, p.foot) - SAG, p.high + SAG + SPRING);
                    boolean risen = p.risen && slimy;
                    double high = p.risen && !slimy && p.near.length == 0 && p.hang <= p.low ? Math.min(p.high, p.low + SAG) : p.high;
                    double cap = place[5] >= Math.max(p.high, p.low + SAG) ? Double.POSITIVE_INFINITY : Math.max(p.low, place[5]);
                    high = Math.min(high, cap);
                    if (held.get(slimy ? 1 : 0) == null) held.set(slimy ? 1 : 0, held(around, p, slimy, risen));
                    trim(place, held.get(slimy ? 1 : 0), high);
                    if (place[3] <= place[2] || inside(open, place)) continue;
                    List<Pad> line = lines.computeIfAbsent(place[0], any -> new ArrayList<Pad>());
                    if (twin(line, p, place, high, cap, slimy, risen)) continue;
                    Pad ledge = new Pad(place[0], place[1], place[2], place[3], p.low, high, false, slimy);
                    ledge.near = p.near;
                    ledge.hang = p.hang;
                    ledge.cap = cap;
                    ledge.reach = place[5];
                    ledge.snags = true;
                    ledge.risen = risen;
                    ledge.sunk = p.foot < p.low;
                    made.add(ledge);
                    line.add(ledge);
                    open.add(place);
                }
            }
        }
        made = pieces(apart(strung(made)));
        ledges = made.size();
        if (made.isEmpty()) return;
        pads.addAll(made);
        for (Pad p : made) {
            if (Math.abs(p.low - goal.y) > goal.tolerance + EDGE) continue;
            Pad g = atGoal(p);
            if (g != null) pads.add(g);
        }
        lift();
    }

    private boolean slimy(List<FastWorld> worlds, double[] place, double low, double high) {
        for (int x = floor(place[0] - EDGE); x <= floor(place[1] + EDGE); x++) {
            for (int z = floor(place[2] - EDGE); z <= floor(place[3] + EDGE); z++) {
                for (int y = floor(low - 0.20000000298023224D); y <= floor(high - 0.20000000298023224D); y++) {
                    for (FastWorld w : worlds) if (effects.game.bounces(w.at(x, y, z))) return true;
                }
            }
        }
        return false;
    }

    private static boolean twin(List<Pad> made, Pad p, double[] place, double high, double cap, boolean slimy, boolean risen) {
        for (Pad q : made) {
            if (q.low != p.low || q.high < high || q.cap < cap || q.reach < place[5] || q.hang < p.hang || q.slime != slimy || !q.sunk && p.foot < p.low || risen && !q.risen || !Arrays.equals(q.near, p.near)) continue;
            if (place[0] >= q.x0 && place[1] <= q.x1 && place[2] >= q.z0 && place[3] <= q.z1) return true;
        }
        return false;
    }

    private static List<Pad> strung(List<Pad> made) {
        Map<List<Object>, List<Pad>> lines = new LinkedHashMap<List<Object>, List<Pad>>();
        for (Pad p : made) lines.computeIfAbsent(Arrays.<Object>asList(p.x0, p.x1, p.low, p.high, p.hang, p.cap, p.slime, p.risen, p.sunk, Arrays.hashCode(p.near)), any -> new ArrayList<Pad>()).add(p);
        List<Pad> out = new ArrayList<Pad>();
        for (List<Pad> line : lines.values()) {
            line.sort((a, b) -> Double.compare(a.z0, b.z0));
            Pad last = null;
            for (Pad p : line) {
                if (last == null || p.z0 > last.z1 || !Arrays.equals(p.near, last.near)) {
                    out.add(p);
                    last = p;
                    continue;
                }
                if (p.z1 <= last.z1) continue;
                Pad joined = new Pad(last.x0, last.x1, last.z0, p.z1, p.low, p.high, false, p.slime);
                joined.near = p.near;
                joined.hang = p.hang;
                joined.cap = p.cap;
                joined.snags = true;
                joined.risen = p.risen;
                joined.sunk = p.sunk;
                out.set(out.size() - 1, joined);
                last = joined;
            }
        }
        return out;
    }

    private static List<Pad> apart(List<Pad> made) {
        Map<List<Object>, List<Pad>> lines = new LinkedHashMap<List<Object>, List<Pad>>();
        for (Pad p : made) lines.computeIfAbsent(Arrays.<Object>asList(p.x0, p.x1, p.low, p.slime, Arrays.hashCode(p.near)), any -> new ArrayList<Pad>()).add(p);
        List<Pad> out = new ArrayList<Pad>();
        for (List<Pad> line : lines.values()) {
            line.sort((a, b) -> Double.compare(b.z1 - b.z0, a.z1 - a.z0));
            List<Pad> kept = new ArrayList<Pad>();
            for (Pad p : line) {
                boolean told = false;
                for (Pad q : kept) {
                    told = q.z0 <= p.z0 && q.z1 >= p.z1 && q.high >= p.high && q.cap >= p.cap && q.hang >= p.hang && (q.risen || !p.risen) && (q.sunk || !p.sunk) && Arrays.equals(q.near, p.near);
                    if (told) break;
                }
                if (!told) kept.add(p);
            }
            out.addAll(kept);
        }
        return out;
    }

    private static List<Pad> pieces(List<Pad> made) {
        List<Pad> out = new ArrayList<Pad>();
        for (Pad p : made) {
            int count = (int) Math.ceil((p.z1 - p.z0) / PIECE - EDGE);
            if (count <= 1) {
                out.add(p);
                continue;
            }
            for (int i = 0; i < count; i++) {
                double from = i == 0 ? p.z0 : p.z0 + (p.z1 - p.z0) * i / count - EDGE;
                double to = i == count - 1 ? p.z1 : p.z0 + (p.z1 - p.z0) * (i + 1) / count + EDGE;
                Pad part = new Pad(p.x0, p.x1, from, to, p.low, p.high, false, p.slime);
                part.near = p.near;
                part.hang = p.hang;
                part.cap = p.cap;
                part.snags = true;
                part.risen = p.risen;
                part.sunk = p.sunk;
                out.add(part);
            }
        }
        return out;
    }

    private static void widen(List<double[]> places, double[] place) {
        for (int i = places.size() - 1; i >= 0; i--) {
            double[] had = places.get(i);
            if (had[0] == place[0] && had[1] == place[1] && had[2] <= place[2] && had[3] >= place[3] && had[4] <= place[4] && had[5] >= place[5]) return;
            if (had[0] != place[0] || had[1] != place[1] || had[4] != place[4] || had[5] != place[5] || had[2] > place[3] || had[3] < place[2]) continue;
            place[2] = Math.min(place[2], had[2]);
            place[3] = Math.max(place[3], had[3]);
            places.remove(i);
        }
        places.add(place);
    }

    private static boolean inside(List<double[]> all, double[] a) {
        for (double[] b : all) if (a[0] >= b[0] && a[1] <= b[1] && a[2] >= b[2] && a[3] <= b[3] && a[4] >= b[4] && a[5] <= b[5]) return true;
        return false;
    }

    private static void trim(double[] place, List<double[]> held, double high) {
        boolean more = true;
        while (more && place[3] > place[2]) {
            more = false;
            for (double[] h : held) {
                if (h[4] < high || h[0] > place[0] || h[1] < place[1]) continue;
                if (h[2] <= place[2] && h[3] > place[2]) {
                    place[2] = h[3];
                    more = true;
                }
                if (h[3] >= place[3] && h[2] < place[3]) {
                    place[3] = h[2];
                    more = true;
                }
            }
        }
    }

    private List<double[]> held(ExactPads around, Pad p, boolean slimy, boolean risen) {
        List<double[]> out = new ArrayList<double[]>();
        double reach = 2 * past + 4 * Math.max(overrun, walked[1]);
        for (Pad q : around.around(p, reach, p.low - STEP - 2 * EDGE, p.low + STEP + 2 * EDGE)) {
            if (q.touch() || Math.min(q.low, q.foot) > Math.min(p.low, p.foot) || slimy && !q.slime) continue;
            if (p.hang > p.low && q.hang < p.hang || risen && !q.risen || p.near.length > 0 && !Arrays.equals(q.near, p.near)) continue;
            if (!q.snags && q.low != p.low) continue;
            out.add(new double[] {q.x0 - dry.past, q.x1 + dry.past, q.z0 - dry.past, q.z1 + dry.past, q.high});
        }
        return out;
    }

    private boolean begun(double[] from) {
        double[] own = ExactStart.top == null ? new double[] {begin.posX, begin.posX, begin.posZ, begin.posZ} : ExactStart.top.area();
        return own[1] >= from[0] - EDGE && own[0] <= from[1] + EDGE && own[3] >= from[2] - EDGE && own[2] <= from[3] + EDGE;
    }

    private static List<double[]> ledges(List<FastWorld> worlds, double[] from, double move, double body, boolean outside, boolean begun) {
        double low = from[4];
        double high = from[5];
        List<double[]> out = new ArrayList<double[]>();
        double[] own = {from[0] - move, from[1] + move, from[2] - move, from[3] + move};
        List<double[]> roofs = bodies(worlds, own, low - SAG + body - EDGE, high + STEP + BODY + EDGE, true);
        if (roofs.isEmpty()) return out;
        List<double[]> walls = bodies(worlds, own, low - SAG - EDGE, high + BODY + EDGE, false);
        List<double[]> solid = new ArrayList<double[]>();
        List<double[]> made = new ArrayList<double[]>();
        for (double[] a : roofs) {
            if (!reaches(from, a, move)) continue;
            double least = Math.max(low, a[4] - STEP - BODY - 2 * EDGE);
            double most = Math.min(high, a[4] - body + SAG + 2 * EDGE);
            if (least > most) continue;
            solid.clear();
            made.clear();
            if (outside) for (double[] c : walls) {
                if (c[6] <= 0 || c[4] >= least - SAG + body - EDGE || c[5] <= most + EDGE) continue;
                solid.add(c);
            }
            double[][][] beside = new double[2][][];
            for (double[] b : walls) slips(from, a, b, move, solid, roofs, made, beside, body, begun);
            if (made.isEmpty()) continue;
            List<double[]> closed = new ArrayList<double[]>(solid.size());
            for (double[] c : solid) closed.add(new double[] {c[0] + ROOMY, c[1] - ROOMY, c[2] + ROOMY, c[3] - ROOMY, 0.0});
            for (double[] place : made) {
                trim(place, closed, 0.0);
                if (place[3] > place[2]) widen(out, place);
            }
        }
        return out;
    }

    private static boolean reaches(double[] p, double[] a, double move) {
        if (Math.min(p[3], a[3]) - Math.max(p[2], a[2]) <= EDGE) return false;
        return p[0] <= a[0] + EDGE && p[1] >= a[0] - move || p[0] <= a[1] + move && p[1] >= a[1] - EDGE;
    }

    private static boolean slips(double[] p, double[] a, double[] b, double move, List<double[]> solid, List<double[]> roofs, List<double[]> places, double[][][] beside, double body, boolean begun) {
        double low = places == null ? 0.0 : Math.max(p[4], Math.max(a[4] - STEP, b[4]) - BODY - 2 * EDGE);
        double high = places == null ? 0.0 : Math.min(p[5], Math.min(a[4] - body, b[5]) + SAG + 2 * EDGE);
        if (low > high) return false;
        for (int x = 0; x < 2; x++) {
            double turn = x == 0 ? 1.0 : -1.0;
            double stop = a[x];
            double past = turn * (b[x] - stop);
            if (past < -EDGE || past > move) continue;
            double x0 = turn > 0 ? stop - move : stop - EDGE;
            double x1 = turn > 0 ? stop + EDGE : stop + move;
            if (p[0] > x1 - EDGE || p[1] < x0 + EDGE) continue;
            for (int z = 0; z < 2; z++) {
                double side = b[2 + z];
                double z0 = Math.max(p[2], Math.max(a[2], z == 0 ? side - move : side));
                double z1 = Math.min(p[3], Math.min(a[3], z == 0 ? side : side + move));
                if (z1 - z0 <= EDGE) continue;
                if (beside[x] == null) beside[x] = on(solid, roofs, a, stop + turn * EDGE, stop - turn * EDGE);
                if (!passes(beside[x], z0, z1)) continue;
                if (places == null) return true;
                if (!begun && flush(solid, b, x, z0, z1)) continue;
                double[] place = {stop - EDGE, stop + EDGE, z == 0 ? side - EDGE : z0 - move, z == 0 ? z1 + move : side + EDGE, p[4], high};
                widen(places, place);
            }
        }
        return false;
    }

    private static boolean flush(List<double[]> solid, double[] b, int x, double z0, double z1) {
        for (double[] c : solid) {
            if (x == 0 ? c[0] > b[0] || c[1] < b[0] : c[1] < b[1] || c[0] > b[1]) continue;
            if (c[2] + ROOMY < z0 && c[3] - ROOMY > z1) return true;
        }
        return false;
    }

    private static double[][] on(List<double[]> solid, List<double[]> roofs, double[] a, double after, double before) {
        List<double[]> on = new ArrayList<double[]>();
        for (double[] c : solid) if (c[0] + ROOMY < after && c[1] - ROOMY > after || c[0] + ROOMY < before && c[1] - ROOMY > before) on.add(c);
        for (double[] c : roofs) if (c[6] > 0 && c[4] <= a[4] && c[5] >= a[5] && c[0] + ROOMY < before && c[1] - ROOMY > before) on.add(c);
        on.sort((c, d) -> Double.compare(c[2], d[2]));
        return on.toArray(new double[0][]);
    }

    private static boolean passes(double[][] on, double z0, double z1) {
        double free = z0;
        for (double[] c : on) if (c[2] + ROOMY <= free) free = Math.max(free, c[3] - ROOMY);
        return z1 - free > EDGE;
    }

    private static List<double[]> bodies(List<FastWorld> worlds, double[] own, double low, double high, boolean bottom) {
        List<double[]> seen = new ArrayList<double[]>();
        double half = ProofRuleLines.HALF;
        for (int x = floor(own[0] - 1.0); x <= floor(own[1] + 1.0); x++) {
            for (int z = floor(own[2] - 1.0); z <= floor(own[3] + 1.0); z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind last = null;
                    BlockKind first = worlds.get(0).at(x, y, z);
                    boolean always = true;
                    for (int w = 0; w < worlds.size() && always; w++) always = worlds.get(w).at(x, y, z) == first;
                    for (int w = 0; w < (always ? 1 : worlds.size()); w++) {
                        BlockKind kind = worlds.get(w).at(x, y, z);
                        if (kind == last) continue;
                        last = kind;
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = ProofRuleLines.box(kind, i, x, y, z);
                            if (bottom ? b[1] < low || b[1] > high : b[1] > high || b[4] < low) continue;
                            if (b[0] - half >= own[1] || b[3] + half <= own[0] || b[2] - half >= own[3] || b[5] + half <= own[2]) continue;
                            add(seen, new double[] {b[0] - half, b[3] + half, b[2] - half, b[5] + half, b[1], b[4], always ? 1.0 : 0.0});
                        }
                    }
                }
            }
        }
        return seen;
    }

    private static void add(List<double[]> seen, double[] body) {
        for (int i = 0; i < seen.size(); i++) if (Arrays.equals(seen.get(i), body)) return;
        seen.add(body);
    }

    private void rise() {
        ExactPads around = null;
        for (Pad p : pads) {
            if (p.touch() || !p.slime) continue;
            if (around == null) {
                around = new ExactPads(pads, stop);
                around.bound();
            }
            for (Pad q : around.around(p, past, p.low - SPRING - EDGE, p.low + SPRING + STEP + EDGE)) {
                if (q == p || q.touch() || q.low < p.low - SPRING - EDGE || q.low > p.low + SPRING + STEP + EDGE || gap(p, q.x0, q.x1, q.z0, q.z1) > past) continue;
                if (q.low <= p.low + EDGE && q.hang <= q.low) continue;
                p.risen = true;
                break;
            }
        }
    }

    private void lift() {
        for (Pad p : pads) if (p.bumps != null) for (Bump b : p.bumps.all) b.lands = null;
        for (Pad p : pads) {
            if (p.pool) p.sink = ExactWater.sink(LONGEST, Math.min(entry, 0.0D) + fallen(p), effects.game.speedCut);
            if (p.touch()) continue;
            if (p.risen) p.high = Math.max(p.high, p.low + SPRING + EDGE);
            if (p.near.length == 0 && p.hang <= p.low) continue;
            double most = p.hang <= p.low ? p.low : Math.max(p.low, Math.min(p.hang, p.low + dropped(p, p.low)));
            for (double floor : p.near) {
                most = Math.max(most, floor + dropped(p, floor));
            }
            p.high = Math.min(highest, p.risen ? Math.max(most, p.low + SPRING + EDGE) : most);
            if (p.high > p.cap) p.high = p.cap;
        }
        ExactPads around = grid != null ? grid : new ExactPads(pads, stop);
        boolean more = true;
        while (more) {
            more = false;
            around.bound();
            for (Pad p : pads) {
                if (p.touch()) continue;
                double reach = Math.min(p.low + SAG, p.cap);
                if (p.high >= reach) continue;
                for (Pad q : around.around(p, past, p.high, reach)) {
                    if (q.touch() || q.low > reach || q.high <= p.high + EDGE || p.high >= reach || gap(p, q.x0, q.x1, q.z0, q.z1) > past) continue;
                    p.high = Math.min(q.high, reach);
                    more = true;
                }
            }
        }
        trip(around);
        Map<List<Object>, Integer> kinds = new HashMap<List<Object>, Integer>();
        for (Pad p : pads) {
            List<Object> kind = Arrays.<Object>asList(p.low, p.high, p.foot, p.trips, p.ladder, p.slime, p.swiftest, p.springs == null ? 0 : above(p), p.pool, p.web, Arrays.toString(p.near));
            Integer known = kinds.get(kind);
            if (known == null) {
                known = kinds.size();
                kinds.put(kind, known);
            }
            p.kind = known;
        }
        flights = new long[kinds.size()][];
        swift = new double[kinds.size()][];
        drops = new long[kinds.size()][];
        leapt = new long[kinds.size()][];
        bumped.clear();
        rise = Math.max(fastestRise(), entry);
        for (Pad p : pads) p.soaks = p.web || p.goal ? DRY : soaks(p);
    }

    private Pad[] soaks(Pad p) {
        List<Pad> out = null;
        for (Pad w : woven) {
            if (w.low > p.high + EDGE || w.high < Math.min(p.low, p.foot) - EDGE) continue;
            if (w.x0 > p.x1 + past + EDGE || w.x1 < p.x0 - past - EDGE || w.z0 > p.z1 + past + EDGE || w.z1 < p.z0 - past - EDGE) continue;
            if (out == null) out = new ArrayList<Pad>();
            out.add(w);
        }
        return out == null ? DRY : out.toArray(new Pad[0]);
    }

    private long flight(Pad from, Pad to) {
        long[] row = flights[from.kind];
        if (row == null) row = flights[from.kind] = new long[flights.length];
        if (row[to.kind] == 0) row[to.kind] = 1L | leaps(from.foot, from.high, to, from.trips) | lands(DROP, 0, from.foot, from.high, to);
        return row[to.kind] & -2L;
    }

    private long dropped(Pad from, Pad to) {
        if (from.web || to.web) return lands(DROP, 0, from.foot, from.high, to);
        long[] row = drops[from.kind];
        if (row == null) row = drops[from.kind] = new long[drops.length];
        if (row[to.kind] == 0) row[to.kind] = 1L | lands(DROP, 0, from.foot, from.high, to);
        return row[to.kind] & -2L;
    }

    private long leapt(Pad from, Pad to) {
        if (from.web || to.web) return leaps(from.foot, from.high, to, from.trips);
        long[] row = leapt[from.kind];
        if (row == null) row = leapt[from.kind] = new long[leapt.length];
        if (row[to.kind] == 0) row[to.kind] = 1L | leaps(from.foot, from.high, to, from.trips);
        return row[to.kind] & -2L;
    }

    private long leaps(double low, double high, Pad to, boolean trips) {
        long out = lands(jump, 0, low, high, to);
        if (!trips) return out;
        out |= lands(DROP, 1, low, high, to);
        if (to.touch()) return out;
        if (to.low <= high + STEP + EDGE && to.high >= low - EDGE) out |= 4L;
        for (double floor : to.near) if (floor <= high + STEP + EDGE && floor >= Math.max(low, to.low - STEP) - EDGE) out |= 4L;
        return out;
    }

    private long flight(Bump from, Pad to) {
        if (from.lands == null) from.lands = bumped.computeIfAbsent(Arrays.<Object>asList(from.head.y, from.tick, from.head.sticky), any -> new long[flights.length]);
        if (from.lands[to.kind] == 0) from.lands[to.kind] = 1L | lands(from, to);
        return from.lands[to.kind] & -2L;
    }

    private int above(Pad from) {
        if (from.above >= 0) return from.above;
        int peak = 1;
        while (peak < LONGEST && from.springs[peak + 1] > from.springs[peak]) peak++;
        double top = Math.max(from.low + STEP, from.high) + Math.max(from.springs[peak], effects.apex);
        double way = Math.max(Math.max(walked[peak], walked[effects.rises.length]), hung[peak]) + overrun + EDGE;
        int out = 0;
        for (Head h : heads) {
            if (h.y < from.low - STEP - EDGE || h.y > top + EDGE || gap(from, h.x0, h.x1, h.z0, h.z1) > way) continue;
            out = Math.max(out, h.sticky ? 2 : 1);
        }
        return from.above = out;
    }

    private long bounced(Pad from, Pad to) {
        if (to.low > highest) return 0L;
        int first = bounce(from, to);
        if (first != NEVER && to.high < from.foot) first = Math.max(first, falls(DROP, from.foot, to.high));
        long any = first == NEVER ? 0L : later(Math.min(BITS, first));
        if (from.springs == null || to.web || above(from) == 2) return any;
        if (to.slowest > 0.0 && bouncing(from, to) < to.slowest) return 0L;
        long free = lands(from.springs, from.weakest, 0, from.foot, from.high, to);
        if (above(from) == 0) return free;
        return free == 0L ? any & upTo(lasting(from.springs, from.high, to)) : any & upTo(63 - Long.numberOfLeadingZeros(free));
    }

    private static int lasting(double[] arc, double high, Pad to) {
        double bottom = to.low;
        for (double floor : to.near) bottom = Math.min(bottom, floor);
        for (int n = 1; n <= LONGEST; n++) if (arc[n] < arc[n - 1] && high + arc[n - 1] < bottom - EDGE) return n;
        return LONGEST;
    }

    private long softly(Pad from, Pad to) {
        if (to.slowest > 0.0 && Math.max(swiftest(jump, jump, from.high, to), swiftest(DROP, DROP, from.high + Math.max(effects.apex, 2 * STEP), to)) < to.slowest) return 0L;
        return dropped(from, to) | leapt(from, to);
    }

    private long window(Pad from, Pad to) {
        long[] row = flights[from.kind];
        if (row == null) row = flights[from.kind] = new long[flights.length];
        if (row[to.kind] != 0) return row[to.kind];
        int first;
        int last;
        if (from.slime) {
            long ticks = bounced(from, to) | softly(from, to);
            if (from.springs == null || above(from) > 0) {
                first = to.low > highest ? NEVER : bounce(from, to);
                if (first < NEVER && to.high < from.foot) first = Math.max(first, falls(DROP, from.foot, to.high));
            } else {
                first = ticks == 0L ? NEVER : Math.max(1, Long.numberOfTrailingZeros(ticks));
            }
            last = ticks == 0L ? 0 : 63 - Long.numberOfLeadingZeros(ticks);
            if (last >= BITS) last = LONGEST;
        } else {
            first = earliest(HANG, from.low, from.high, to, 0.0);
            last = latest(HANG, from.high, to, 0.0);
            int step = Math.min(steps(HANG, SLIP, from.low, from.high, to), steps(SLIP, SLIP, from.low, from.high, to));
            if (step < NEVER) {
                first = Math.min(first, Math.max(step, earliest(HANG, from.low, from.high, to, STEP)));
                last = Math.max(last, latest(HANG, from.high, to, STEP));
            }
        }
        return row[to.kind] = (long) first << 32 | last;
    }

    private static double fall(double[] arc, int n) {
        return n < LONGEST ? arc[n] - arc[n + 1] : arc[n - 1] - arc[n] + 0.0785;
    }

    private double fallen(Pad pool) {
        int n = 1;
        while (n < LONGEST && DROP[n] > pool.low - highest) n++;
        return Math.min(-0.0784000015258789, DROP[n] - DROP[n - 1]);
    }

    private static int steps(double[] arc, double[] drop, double low, double high, Pad to) {
        int best = NEVER;
        for (double floor : to.near) {
            double needed = to.low - STEP - floor - EDGE;
            if (low <= floor + EDGE && high >= floor - EDGE && needed <= 0.0) return 1;
            for (int n = 1; n <= LONGEST; n++) {
                if (high + arc[n] > floor + EDGE || arc[n] >= arc[n - 1] && arc[n] != 0.0) continue;
                if (fall(arc, n) < needed) break;
                int fall = 1;
                while (fall < n && fall(drop, fall) < needed && fall(arc, fall) < needed) fall++;
                best = Math.min(best, fall);
                break;
            }
        }
        return best;
    }

    private static double gap(Pad p, double x0, double x1, double z0, double z1) {
        double dx = Math.max(0.0, Math.max(p.x0 - x1, x0 - p.x1));
        double dz = Math.max(0.0, Math.max(p.z0 - z1, z0 - p.z1));
        return dx == 0.0 ? dz : dz == 0.0 ? dx : Math.sqrt(dx * dx + dz * dz);
    }

    private int earliest(double[] arc, double from, double high, Pad to, double step) {
        double rise = to.low - step - high - EDGE;
        if (rise > 0.0) {
            for (int n = 1; n <= LONGEST && arc[n] > arc[n - 1]; n++) if (arc[n] >= rise) return to.touch() ? n : n + 1;
            return NEVER;
        }
        if (arc[1] > 0.0 && arc != jump && arc != HANG) {
            for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to.high + EDGE) return Math.min(n, falls(DROP, from, to.high));
            return NEVER;
        }
        if (arc == jump) return falls(DROP, from, to.high);
        if (arc == HANG || arc == STAY) return falls(SLIP, from, to.high);
        for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to.high + EDGE) return n;
        return NEVER;
    }

    private static int falls(double[] arc, double from, double to) {
        for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to + EDGE) return n;
        return NEVER;
    }

    private static int latest(double[] arc, double high, Pad to, double step) {
        for (int n = 1; n <= LONGEST; n++) if (high + arc[n] < to.low - step - EDGE && arc[n] <= arc[n - 1]) return n;
        return LONGEST;
    }

    private static int soars(double[] soar, double rise) {
        for (int n = 1; n <= LONGEST && soar[n] > soar[n - 1]; n++) if (soar[n] >= rise) return n;
        return NEVER;
    }

    private int[] swim(Pad from, Pad to) {
        double[] soar = from.soar;
        double rise = to.low - from.high - EDGE;
        int first = NEVER;
        if (rise > 0.0) {
            for (int n = 1; n <= LONGEST && soar[n] > soar[n - 1]; n++) if (soar[n] >= rise) {
                first = to.touch() ? n : n + 1;
                break;
            }
        } else {
            first = falls(from.sink, from.low, to.high);
        }
        int last = latest(soar, from.high, to, 0.0);
        int step = Math.min(steps(soar, from.sink, from.low, from.high, to), steps(from.sink, from.sink, from.low, from.high, to));
        if (step < NEVER) {
            first = Math.min(first, Math.max(step, rise <= 0.0 ? first : soars(soar, rise - STEP)));
            last = Math.max(last, latest(soar, from.high, to, STEP));
        }
        return new int[] {first, last};
    }

    private int swims(Pad from, Pad to) {
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE;
        int[] when = swim(from, to);
        for (int n = when[0]; n <= when[1] && n <= LONGEST; n++) if (from.pace.waded[to.plain() ? n - 1 : n] >= gap) return n;
        return NEVER;
    }

    private long swum(Pad from, Pad to) {
        int first = swims(from, to);
        return first >= NEVER ? 0L : later(Math.min(BITS, first)) & upTo(swim(from, to)[1]);
    }

    private int ticks(Pad from, Pad to, int limit) {
        int best = from.web ? free(from, to, limit) : dry(from, to, limit);
        for (Pad w : from.soaks) best = Math.min(best, free(w, to, limit));
        return best;
    }

    private int free(Pad web, Pad to, int limit) {
        long ways = freed(web, to);
        int n = ways == 0 ? NEVER : Long.numberOfTrailingZeros(ways);
        return n >= limit ? NEVER : n;
    }

    private int dry(Pad from, Pad to, int limit) {
        if (limit <= 1 || !from.slime && to.low - STEP > from.high + effects.apex + EDGE) return NEVER;
        if (limit <= LONGEST && !from.pool && !from.ladder && from.only == null && beyond(from, to, from.pace.walked[Math.max(1, limit - (to.plain() ? 2 : 1))] + from.pace.overrun + 2 * EDGE)) return NEVER;
        if (tooSlow(from, to)) return NEVER;
        if (from.pool) return swims(from, to);
        if (from.only != null) {
            if (from.only.getOrDefault(to, from.beyond) == 0) return NEVER;
            long[] masks = new long[2];
            ways(from, to, masks);
            int n = Long.numberOfTrailingZeros(masks[0] | masks[1]);
            return n < Math.min(limit, 64) ? n : NEVER;
        }
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE - (from.ladder ? 0.0 : from.pace.overrun);
        double[] reach = from.ladder ? hung : from.pace.walked;
        if (!from.ladder && !to.touch() && to.slowest <= stepped() && to.low <= from.high + STEP + EDGE && to.high >= from.foot - EDGE && gap <= reach[1]) return 1;
        if (!from.ladder && !from.slime) {
            int shift = to.plain() ? 1 : 0;
            int need = shift;
            while (need < LONGEST && from.pace.walked[need - shift] < gap) need++;
            if (need >= limit) return NEVER;
            long after = later(Math.max(1, need));
            long way = flight(from, to) & after;
            int best = way == 0 ? limit : Math.min(limit, Long.numberOfTrailingZeros(way));
            for (Bump b : bumps(from)) {
                if (b.tick + (to.touch() ? 0 : 1) >= best || !b.head.sticky && b.head.y < to.low - STEP - EDGE) continue;
                double rest = gap(to, b.head.x0, b.head.x1, b.head.z0, b.head.z1) - from.pace.overrun - EDGE;
                int more = 0;
                while (more < LONGEST && b.tick + more < best && from.pace.walked[Math.max(1, more)] < rest) more++;
                if (b.tick + more >= best) continue;
                long bumped = flight(b, to) & after & later(b.tick + more);
                if (bumped != 0) best = Math.min(best, Long.numberOfTrailingZeros(bumped));
            }
            return best >= limit ? NEVER : best;
        }
        long window = window(from, to);
        int first = (int) (window >>> 32);
        int last = (int) window;
        for (int n = first; n <= last && n <= LONGEST; n++) if (reach[to.plain() ? n - 1 : n] >= gap) return n;
        return NEVER;
    }

    private static boolean beyond(Pad p, Pad q, double far) {
        double dx = Math.max(p.x0 - q.x1, q.x0 - p.x1);
        double dz = Math.max(p.z0 - q.z1, q.z0 - p.z1);
        return dx > far || dz > far || dx > 0.0 && dz > 0.0 && dx * dx + dz * dz > far * far;
    }

    private static long later(int n) {
        return n >= BITS ? 1L << BITS : -1L << n;
    }

    private static long lands(double[] arc, int shift, double low, double high, Pad to) {
        return lands(arc, arc, shift, low, high, to);
    }

    private static long lands(double[] arc, double[] under, int shift, double low, double high, Pad to) {
        long out = 0;
        if (to.touch()) {
            for (int n = shift > 0 ? 0 : 1; n <= LONGEST; n++) {
                if (high + arc[n] < to.low - EDGE && n > 0 && arc[n] < arc[n - 1]) break;
                if (low + under[n] <= to.high + EDGE && high + arc[n] >= to.low - EDGE) out |= 1L << Math.min(BITS, n + shift);
            }
            return out;
        }
        double bottom = to.low;
        for (double floor : to.near) bottom = Math.min(bottom, floor);
        for (int n = 1; n <= LONGEST; n++) {
            if (under[n] >= under[n - 1]) continue;
            if (high + arc[n - 1] < bottom - EDGE) {
                if (arc[n] < arc[n - 1]) break;
                continue;
            }
            boolean hit = Math.max(low, to.low - EDGE - arc[n - 1]) <= Math.min(high, to.low + EDGE - under[n]);
            for (int i = 0; i < to.near.length && !hit; i++) {
                hit = Math.max(low, Math.max(to.near[i], to.low - STEP) - EDGE - arc[n - 1]) <= Math.min(high, to.near[i] + EDGE - under[n]);
            }
            if (hit) out |= 1L << Math.min(BITS, n + shift);
        }
        return out;
    }

    private static long lands(Bump b, Pad to) {
        long ways = lands(DROP, b.tick, b.head.y, b.head.y, to);
        return ways == 0 || !b.head.sticky ? ways : later(Long.numberOfTrailingZeros(ways));
    }

    private static boolean bumps(double[] arc, double[] under, int n, double low, double high, double head) {
        return arc[n] > arc[n - 1] && Math.max(low, head - EDGE - arc[n]) <= Math.min(high, head + EDGE - under[n - 1]);
    }

    private void hits(List<Hit> out, double[] arc, double[] under, double low, double high) {
        for (Level level : levels()) {
            if (level.y < low - EDGE) continue;
            for (int n = 1; n < LONGEST && arc[n] > arc[n - 1]; n++) if (bumps(arc, under, n, low, high, level.y)) out.add(new Hit(level, n));
        }
    }

    private Level[] levels() {
        if (levels != null) return levels;
        Map<Double, Level> free = new TreeMap<Double, Level>();
        Map<Double, Level> sticky = new TreeMap<Double, Level>();
        for (Head h : heads) {
            Map<Double, Level> own = h.sticky ? sticky : free;
            Level level = own.get(h.y);
            if (level == null) own.put(h.y, level = new Level(h.y, h.sticky));
            level.add(h);
        }
        List<Level> all = new ArrayList<Level>(free.values());
        all.addAll(sticky.values());
        return levels = all.toArray(new Level[0]);
    }

    private Bump[] bumps(Pad from) {
        Bumps found = from.bumps;
        if (found != null && found.foot == from.foot && found.high == from.high && found.pace == from.pace) return found.all;
        List<Bump> out = new ArrayList<Bump>();
        for (Head h : roof(from)) {
            if (h.y < from.foot - EDGE || h.y > from.high + effects.apex) continue;
            double way = gap(from, h.x0, h.x1, h.z0, h.z1) - from.pace.overrun - EDGE;
            for (int n = 1; n < LONGEST && jump[n] > jump[n - 1]; n++) {
                if (from.pace.walked[n] >= way && bumps(jump, jump, n, from.foot, from.high, h.y)) out.add(new Bump(h, n));
            }
        }
        found = new Bumps(from.foot, from.high, from.pace, out.isEmpty() ? FREE : out.toArray(new Bump[0]));
        from.bumps = found;
        return found.all;
    }

    private int bounce(Pad from, Pad to) {
        double rise = to.low - STEP - from.high - EDGE;
        if (from.springs != null) return Math.min(sprung(from.springs, rise), lifted(effects.leap, rise));
        int n = 1;
        while (n < LONGEST && DROP[n] > from.high - highest) n++;
        return lifted(Math.max(effects.leap, fall(DROP, n)), rise);
    }

    private static int sprung(double[] flight, double rise) {
        for (int t = 1; t <= LONGEST; t++) {
            if (flight[t] >= rise) return t;
            if (flight[t] < flight[t - 1] || flight[t] == flight[t - 1] && t > 1) return NEVER;
        }
        return NEVER;
    }

    private static int lifted(double speed, double rise) {
        double up = 0.0;
        for (int t = 1; t <= LONGEST; t++) {
            up += speed;
            if (up >= rise) return t;
            speed = (speed - 0.08D) * 0.98001D;
            if (speed <= 0.0) return NEVER;
        }
        return NEVER;
    }

    private int distance(double gap) {
        for (int n = 0; n <= LONGEST; n++) if (far[n] >= gap - EDGE) return n;
        return LONGEST;
    }

    private void overhead() {
        if (roofs == heads.size()) return;
        over.clear();
        for (Head h : heads) spread(h);
        roofs = heads.size();
    }

    private Collection<Head> roofed(Pad p) {
        overhead();
        int x0 = floor(p.x0 / LEAP);
        int x1 = floor(p.x1 / LEAP);
        int z0 = floor(p.z0 / LEAP);
        int z1 = floor(p.z1 / LEAP);
        if (x0 == x1 && z0 == z1) return over.getOrDefault(cell(x0, z0), Collections.<Head>emptyList());
        Set<Head> out = new LinkedHashSet<Head>();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) out.addAll(over.getOrDefault(cell(x, z), Collections.<Head>emptyList()));
        return out;
    }

    private void spread(Head h) {
        for (int x = floor((h.x0 - LEAP) / LEAP); x <= floor((h.x1 + LEAP) / LEAP); x++) {
            for (int z = floor((h.z0 - LEAP) / LEAP); z <= floor((h.z1 + LEAP) / LEAP); z++) {
                over.computeIfAbsent(cell(x, z), any -> new ArrayList<Head>()).add(h);
            }
        }
    }

    private static long cell(int x, int z) {
        return (long) x << 32 ^ z & 0xFFFFFFFFL;
    }

    private Head[] roof(Pad p) {
        Head[] out = p.roof;
        if (out != null) return out;
        List<Head> near = new ArrayList<Head>();
        double reach = walked[effects.rises.length] + overrun + EDGE;
        for (Head h : over(p)) if (gap(p, h.x0, h.x1, h.z0, h.z1) <= reach) near.add(h);
        near.sort((a, b) -> Double.compare(a.y, b.y));
        return p.roof = near.toArray(new Head[0]);
    }

    private Collection<Head> over(Pad p) {
        if (walked[effects.rises.length] + overrun + EDGE > LEAP) return heads;
        Set<Head> out = new LinkedHashSet<Head>();
        for (int x = floor(p.x0 / LEAP); x <= floor(p.x1 / LEAP); x++) {
            for (int z = floor(p.z0 / LEAP); z <= floor(p.z1 / LEAP); z++) out.addAll(over.getOrDefault(cell(x, z), Collections.<Head>emptyList()));
        }
        return out;
    }

    private abstract class Hops implements ExactPads.Hop {

        @Override
        public int least(double gap) {
            double way = gap - EDGE - overrun - (woven.isEmpty() ? 0.0 : past);
            for (int n = 1; n <= LONGEST; n++) if (Math.max(Math.max(walked[n], hung[n]), waded[n]) >= way) return n;
            return NEVER;
        }

        @Override
        public double[] reach() {
            double[] out = new double[LONGEST];
            for (int n = 1; n < LONGEST; n++) out[n] = Math.max(Math.max(walked[n], hung[n]), waded[n]) + 2 * EDGE + overrun + (woven.isEmpty() ? 0.0 : past);
            return out;
        }
    }

    private void backward(int horizon) {
        int[] least = backward(horizon, false);
        for (int i = 0; i < least.length; i++) pads.get(i).toGoal = least[i];
        boolean wet = false;
        for (Pad p : pads) wet |= p.pool && p.toGoal <= horizon;
        if (wet) least = backward(horizon, true);
        for (int i = 0; i < least.length; i++) pads.get(i).toWater = wet ? least[i] : NEVER;
    }

    private int[] backward(int horizon, boolean wet) {
        int[] first = new int[pads.size()];
        int[] apart = new int[first.length];
        int[] last = new int[first.length];
        for (int i = 0; i < first.length; i++) {
            Pad p = pads.get(i);
            first[i] = wet && !p.pool ? NEVER : p.toGoal;
            if (!p.goal) apart[i] = distance(gap(p, goal.minX, goal.maxX, goal.minZ, goal.maxZ) - (p.touch() ? 0.0 : overrun));
            last[i] = horizon - (early == null || !WOVEN ? 0 : early[i]);
        }
        return grid.spread(first, apart, last, horizon, homeward());
    }

    int over(double level, int most, ProofNode start) {
        int first = apex(start) >= level ? 0 : NEVER;
        int slowed = NEVER;
        for (Head m : media) slowed = Math.min(slowed, passing(m, start.set));
        for (Pad p : pads) {
            p.fromStart = NEVER;
            p.toGoal = 0;
        }
        grid.bound();
        forward(most, start);
        for (Pad p : pads) if (p.high + effects.apex + EDGE >= level) first = Math.min(first, p.fromStart);
        return Math.min(slowed, first >= NEVER ? NEVER : first + falls(DROP, level, goal.y + goal.tolerance));
    }

    private int passing(Head m, ProofSet from) {
        double there = gap(m, -from.support(-1, 0, 0), from.support(1, 0, 0), -from.support(0, -1, 0), from.support(0, 1, 0));
        return Math.max(0, distance(there) + distance(gap(m, goal.minX, goal.maxX, goal.minZ, goal.maxZ)) - 1);
    }

    private double apex(ProofNode start) {
        double apex = start.y + fallen(start.vy);
        double[] own = arc(Math.max(start.ground ? effects.leap : 0.0, start.vy), effects.game.speedCut);
        for (int n = 1; n < LONGEST; n++) apex = Math.max(apex, start.y + own[n]);
        return apex;
    }

    private int fedFor = -1;

    private int[] early;

    void limit(int horizon, ProofNode start) {
        early = null;
        lowStart = start.y;
        apex = apex(start);
        int rounds = 6;
        if (feeds() && fedFor != horizon) {
            Heights known = shared;
            if (known != null && known.horizon >= horizon) {
                known.give(pads);
                highest = Math.min(highest, Math.max(known.highest, apex + 0.01));
                rounds = 2;
            } else {
                feed(horizon, start);
                if (share) {
                    shared = new Heights(this, horizon);
                    rounds = 0;
                }
            }
            fedFor = horizon;
        }
        for (int round = 0; round < rounds; round++) {
            round(horizon, start, null);
            double top = topmost();
            if (top >= highest) break;
            highest = top;
        }
        if (RISES && !feeds() && slimes() > 0) rises(horizon, start);
    }

    private boolean feeds() {
        return FEED && media.isEmpty();
    }

    private void rises(int horizon, ProofNode start) {
        int[] home = new int[pads.size()];
        for (int i = 0; i < home.length; i++) home[i] = pads.get(i).toGoal;
        double over = highest;
        highest = apex + HAIR;
        for (int round = 0; round < MOST_RISES && highest < over; round++) {
            round(horizon, start, home);
            double top = topmost();
            if (top <= highest) {
                round(horizon, start, null);
                return;
            }
            highest = top;
        }
        highest = over;
        round(horizon, start, null);
    }

    private void round(int horizon, ProofNode start, int[] home) {
        for (int i = 0; i < pads.size(); i++) {
            Pad p = pads.get(i);
            p.fromStart = NEVER;
            if (home != null) p.toGoal = home[i];
            else if (!p.goal) p.toGoal = NEVER;
        }
        lift();
        loosen();
        if (home != null) {
            grid.bound();
            forward(horizon, start);
            return;
        }
        if (early == null) early = nearest(horizon, start);
        around(horizon, start);
        soonest();
        if (!pace(horizon)) return;
        for (Pad p : pads) p.bumps = null;
        around(horizon, start);
        soonest();
    }

    private int[] nearest(int horizon, ProofNode start) {
        double x0 = -start.set.support(-1, 0, 0);
        double x1 = start.set.support(1, 0, 0);
        double z0 = -start.set.support(0, -1, 0);
        double z1 = start.set.support(0, 1, 0);
        int[] out = new int[pads.size()];
        for (int i = 0; i < out.length; i++) out[i] = Math.min(horizon + 1, distance(gap(pads.get(i), x0, x1, z0, z1)));
        return out;
    }

    private void soonest() {
        for (int i = 0; i < early.length; i++) early[i] = Math.max(early[i], Math.min(NEVER, pads.get(i).fromStart));
    }

    private double topmost() {
        double top = apex;
        for (Pad p : useful) top = Math.max(top, p.high + (p.pool ? Math.max(effects.apex, POOL_RISE) : effects.apex));
        return top + HAIR;
    }

    static volatile Heights shared;
    static volatile boolean share;

    static final class Heights {
        final int horizon;
        final double highest;
        private final Map<Double, List<double[]>> known = new HashMap<Double, List<double[]>>();

        Heights(ProofMap map, int horizon) {
            this.horizon = horizon;
            highest = map.highest;
            for (Pad p : map.pads) {
                if (!p.touch()) known.computeIfAbsent(p.low, any -> new ArrayList<double[]>()).add(new double[] {p.x0, p.x1, p.z0, p.z1, p.fed});
            }
        }

        private void give(List<Pad> pads) {
            for (Pad p : pads) {
                double most = Double.NEGATIVE_INFINITY;
                List<double[]> same = known.get(p.low);
                if (!p.touch() && same != null) for (double[] k : same) {
                    if (k[0] <= p.x1 && p.x0 <= k[1] && k[2] <= p.z1 && p.z0 <= k[3]) most = Math.max(most, k[4]);
                }
                p.fed = most == Double.NEGATIVE_INFINITY ? Double.POSITIVE_INFINITY : most;
            }
        }
    }

    private boolean feeding;

    private void feed(int horizon, ProofNode start) {
        loosen();
        double before = highest;
        highest = apex + 0.01;
        for (Pad p : pads) p.fed = apex;
        for (int round = 0; round < ROUNDS; round++) {
            soaring();
            lift();
            for (Pad p : pads) {
                p.fromStart = NEVER;
                p.toGoal = 0;
            }
            grid.bound();
            feeding = true;
            forward(horizon, start);
            feeding = false;
            final double[] all = new double[useful.length];
            Integer[] order = new Integer[all.length];
            for (int i = 0; i < all.length; i++) {
                all[i] = top(useful[i]);
                order[i] = i;
            }
            Arrays.sort(order, (a, b) -> Double.compare(all[b], all[a]));
            double most = highest;
            if (all.length > 0) most = Math.max(most, all[order[0]] + 0.01);
            boolean moved = most > highest + 1.0e-3;
            highest = most;
            for (Pad p : pads) {
                if (p.touch() && !p.pool) continue;
                double best = p.fed;
                for (int i : order) {
                    if (all[i] + 0.01 <= best) break;
                    int n = Math.min(LONGEST, 34 + sinks(all[i] - p.low + 4.0));
                    if (gap(p, useful[i].x0, useful[i].x1, useful[i].z0, useful[i].z1) <= walked[n] + 2 * overrun) {
                        best = all[i] + 0.01;
                        break;
                    }
                }
                if (best > p.fed) {
                    p.fed = best;
                    moved = true;
                }
            }
            if (!moved) return;
        }
        highest = before;
        for (Pad p : pads) p.fed = Double.POSITIVE_INFINITY;
    }

    private void soaring() {
        Map<Double, Pad> springs = new HashMap<Double, Pad>();
        for (Pad p : pads) if (p.slime && !p.touch()) springs.merge(p.low, p, (a, b) -> a.high >= b.high ? a : b);
        Map<Double, double[]> rises = new HashMap<Double, double[]>();
        for (Pad p : pads) if (p.pool) p.soar = rises.computeIfAbsent(p.low, level -> ExactWater.soar(LONGEST, thrown(new ArrayList<Pad>(springs.values()), level), effects.game.speedCut));
    }

    private double top(Pad p) {
        double base = p.high + effects.apex;
        if (p.goal) return p.high;
        if (p.pool) return Math.max(p.fed - 0.01, p.high + Math.max(effects.apex, POOL_RISE));
        if (p.ladder) return base + 0.3;
        if (!p.slime) return base;
        if (p.springs == null) return before(p);
        double most = 0.0;
        for (double y : p.springs) most = Math.max(most, y);
        return Math.max(base, p.high + most);
    }

    private double before(Pad p) {
        return p.high + 60.0;
    }

    private static double blip(double from, double floor) {
        double most = 0.0;
        for (int n = 0; n < LONGEST - 1 && from + DROP[n] > floor; n++) most = Math.max(most, Math.min(from + DROP[n] - floor, DROP[n] - DROP[n + 1] + 0.08));
        return most;
    }

    private static int sinks(double depth) {
        int n = 1;
        while (n < LONGEST && DROP[n] > -depth) n++;
        return n;
    }

    private void around(int horizon, ProofNode start) {
        for (Pad p : pads) {
            p.fromStart = NEVER;
            p.toGoal = p.goal && reachesGoal(p) ? 0 : NEVER;
        }
        grid.bound();
        backward(horizon);
        forward(horizon, start);
    }

    private void forward(int horizon, ProofNode start) {
        double x0 = -start.set.support(-1, 0, 0);
        double x1 = start.set.support(1, 0, 0);
        double z0 = -start.set.support(0, -1, 0);
        double z1 = start.set.support(0, 1, 0);
        if (!WOVEN) slowed(horizon, x0, x1, z0, z1);
        Window window = new Window(start.y, start.y, start.vy, start.vy, start.ground);
        window.open(this, 0);
        int[] first = new int[pads.size()];
        int[] apart = new int[first.length];
        int[] last = new int[first.length];
        for (int i = 0; i < first.length; i++) {
            Pad p = pads.get(i);
            boolean idle = p.toGoal > horizon;
            first[i] = idle ? NEVER : arrive(start.set, window, p, horizon);
            apart[i] = idle ? NEVER : distance(gap(p, x0, x1, z0, z1));
            if (first[i] < NEVER) first[i] = Math.max(first[i], apart[i]);
            last[i] = WOVEN ? horizon - Math.min(horizon + 1, p.toGoal) : horizon;
        }
        int[] least = grid.spread(first, apart, last, horizon, onward());
        for (int i = 0; i < least.length; i++) pads.get(i).fromStart = least[i];
        for (double[] f : FACTS) for (Pad p : pads) if (!p.touch() && !p.web && !p.goal && told(p, f)) p.fromStart = Math.max(p.fromStart, (int) f[5]);
        if (WOVEN) weave(horizon);
        else soaked();
        List<Pad> kept = new ArrayList<Pad>();
        for (Pad p : pads) if (!p.web && p.fromStart + p.toGoal <= horizon) kept.add(p);
        kept.sort((a, b) -> Integer.compare(a.toGoal, b.toGoal));
        useful = kept.toArray(new Pad[0]);
        windows.clear();
        if (!feeding) drops();
        pools = 0;
        for (Pad p : useful) if (p.pool) pools++;
    }

    private void drops() {
        for (Level level : levels()) {
            level.falls = new long[useful.length];
            for (int i = 0; i < useful.length; i++) level.falls[i] = lands(DROP, 1, level.y, level.y, useful[i]);
        }
    }

    private void slowed(int horizon, double x0, double x1, double z0, double z1) {
        rise = Math.max(fastestRise(), entry);
        List<Head> wet = new ArrayList<Head>();
        List<int[]> ways = new ArrayList<int[]>();
        for (Head m : media) {
            int there = distance(gap(m, x0, x1, z0, z1) - overrun);
            int back = Math.max(distance(gap(m, goal.minX, goal.maxX, goal.minZ, goal.maxZ) - overrun), Math.max(rising(goal.y - goal.tolerance - m.y - 1.0), sinking(m.y - BODY - goal.y - goal.tolerance)));
            if (there + back > horizon) continue;
            wet.add(m);
            ways.add(new int[] {there, back});
        }
        webs = wet.toArray(new Head[0]);
        webWays = ways.toArray(new int[0][]);
        for (Pad p : pads) {
            for (int i = 0; i < webs.length; i++) {
                Head m = webs[i];
                double down = p.low - m.y - 1.0;
                int way = distance(gap(p, m.x0, m.x1, m.z0, m.z1) - overrun);
                p.toGoal = Math.min(p.toGoal, webWays[i][1] + Math.max(way, down > 0.0 ? falls(p.ladder ? SLIP : DROP, down, 0.0) : rising(m.y - BODY - p.high)));
            }
            if (webs.length > 0) p.toWater = p.toGoal;
        }
    }

    private void weave(int horizon) {
        for (Pad p : pads) for (Pad w : p.soaks) w.fromStart = Math.min(w.fromStart, p.fromStart);
        List<Head> wet = new ArrayList<Head>();
        List<int[]> ways = new ArrayList<int[]>();
        for (int i = 0; i < woven.size(); i += SLICES) {
            int there = NEVER;
            int back = NEVER;
            for (Pad p : woven.subList(i, i + SLICES)) {
                if (p.fromStart + p.toGoal > horizon) continue;
                there = Math.min(there, p.fromStart);
                back = Math.min(back, p.toGoal);
            }
            if (there == NEVER) continue;
            wet.add(media.get(i / SLICES));
            ways.add(new int[] {there, back});
        }
        webs = wet.toArray(new Head[0]);
        webWays = ways.toArray(new int[0][]);
    }

    private static Pad slice(Head m, int k) {
        Pad p = new Pad(m.x0, m.x1, m.z0, m.z1, m.y - BODY + (1.0 + BODY) * k / SLICES, m.y - BODY + (1.0 + BODY) * (k + 1) / SLICES, false, false);
        p.web = true;
        return p;
    }

    private void soaked() {
        for (Pad p : pads) {
            for (int i = 0; i < webs.length; i++) {
                Head m = webs[i];
                int way = distance(gap(p, m.x0, m.x1, m.z0, m.z1) - overrun);
                p.fromStart = Math.min(p.fromStart, webWays[i][0] + Math.max(way, Math.max(rising(p.low - m.y - 1.0), sinking(m.y - BODY - p.high))));
            }
        }
    }

    boolean webbed() {
        return webs.length > 0;
    }

    Pad[] webPads(int horizon) {
        List<Pad> out = new ArrayList<Pad>();
        if (WOVEN) {
            for (Pad p : woven) if (p.fromStart + p.toGoal <= horizon) out.add(p);
            return out.toArray(new Pad[0]);
        }
        for (int i = 0; i < webs.length; i++) {
            Head m = webs[i];
            for (int k = 0; k < SLICES; k++) {
                Pad p = slice(m, k);
                p.fromStart = webWays[i][0];
                p.toGoal = Math.max(webWays[i][1], Math.max(rising(goal.y - goal.tolerance - p.high), sinking(p.low - goal.y - goal.tolerance)));
                if (p.fromStart + p.toGoal <= horizon) out.add(p);
            }
        }
        return out.toArray(new Pad[0]);
    }

    long freed(Pad web, Pad to) {
        double top = web.high + ExactBlocks.WEB_FALL * rise + SOAKED;
        double step = to.touch() ? 0.0 : STEP;
        if (to.low > top + step + EDGE) return 0;
        if (to.slowest > 0.0 && nextTick(DROP, top, to) < to.slowest) return 0;
        int first = Math.max(1, sinking(web.low - to.high));
        double gap = gap(web, to.x0, to.x1, to.z0, to.z1) - EDGE - overrun;
        while (first < LONGEST && walked[first] < gap) first++;
        int last = first;
        while (last < LONGEST && top + DROP[Math.max(0, last - 1)] >= to.low - step - EDGE) last++;
        if (last == first && top + DROP[Math.max(0, first - 2)] < to.low - step - EDGE) return 0;
        return later(first) & upTo(last);
    }

    void caught(Pad web, ProofNode node, boolean trips, long[] out) {
        Window window = window(node.low, node.high, node.slow, node.fast, node.ground);
        out[0] = lands(window.arc, window.under, 0, window.low, window.high, web);
        out[1] = 0;
        if (node.ground) {
            out[0] |= lands(DROP, 0, node.low, node.high, web);
            out[1] |= leaps(node.low, node.high, web, trips);
        }
        for (Hit hit : window.hits) {
            long own = lands(DROP, hit.tick, hit.level.y, hit.level.y, web);
            out[node.ground ? 1 : 0] |= own == 0 || !hit.level.sticky ? own : later(Long.numberOfTrailingZeros(own));
        }
    }

    private boolean webbed(Window window, double low, double high, double vy, int ticks, double x0, double x1, double z0, double z1) {
        for (int i = 0; i < webs.length; i++) {
            Head m = webs[i];
            int left = ticks - webWays[i][1];
            if (left < 0 || distance(gap(m, x0, x1, z0, z1) - overrun) > left) continue;
            double up = m.y - BODY - high;
            if (up > 0.0 && up > Math.max(rise, vy) * left + EDGE) continue;
            int n = Math.min(LONGEST, left);
            if (low + Math.min(0.0, Math.min(window.under[n], DROP[n])) > m.y + 1.0 + EDGE) continue;
            return true;
        }
        return false;
    }

    private static int sinking(double down) {
        if (!ExactWater.ON || down <= WEB_FALL) return 0;
        int n = 1;
        while (n < LONGEST && DROP[n] > WEB_FALL - down + EDGE) n++;
        return n + 1;
    }

    private int rising(double up) {
        return up <= 0.0 ? 0 : (int) Math.ceil(up / rise - 1.0e-6);
    }

    private double fastestRise() {
        double most = effects.climb;
        for (Pad p : pads) {
            if (!p.slime) continue;
            int n = 1;
            while (n < LONGEST && DROP[n] > p.low - highest) n++;
            most = Math.max(most, fall(DROP, n));
        }
        return most;
    }

    private static double gap(Head m, double x0, double x1, double z0, double z1) {
        double dx = Math.max(0.0, Math.max(m.x0 - x1, x0 - m.x1));
        double dz = Math.max(0.0, Math.max(m.z0 - z1, z0 - m.z1));
        return Math.sqrt(dx * dx + dz * dz);
    }

    double fastest() {
        return overrun - AIR_PUSH - 0.001;
    }

    double past() {
        return past;
    }

    double past(Pad p) {
        return paced(p).past;
    }

    double fastest(Pad p) {
        return paced(p).fast;
    }

    private Pace paced(Pad p) {
        return p.pace == null ? loose : p.pace;
    }

    private boolean slick(ProofSet set, double low, double high) {
        return dry != loose && slick(-set.support(-1, 0, 0), set.support(1, 0, 0), -set.support(0, -1, 0), set.support(0, 1, 0), low, high);
    }

    double keep() {
        return keep;
    }

    boolean close(Pad from, Pad to, int ticks) {
        return ticks >= 1 && gap(from, to.x0, to.x1, to.z0, to.z1) <= paced(from).walked[Math.min(LONGEST, ticks)] + paced(from).overrun + EDGE;
    }

    void ways(Pad from, Pad to, long[] out) {
        out[0] = 0;
        out[1] = 0;
        if (from.pool) {
            out[0] = swum(from, to);
            return;
        }
        if (!from.slime && to.low - STEP > from.high + effects.apex + EDGE || tooSlow(from, to)) return;
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE - (from.ladder ? 0.0 : from.pace.overrun);
        double[] reach = from.ladder ? hung : from.pace.walked;
        int shift = to.plain() ? 1 : 0;
        int need = shift;
        while (need < LONGEST && reach[need - shift] < gap) need++;
        long after = later(Math.max(1, need));
        if (!from.ladder && !to.touch() && to.slowest <= stepped() && to.low <= from.high + STEP + EDGE && to.high >= from.foot - EDGE && gap <= reach[1]) {
            out[0] |= 2L;
        }
        if (from.ladder) {
            int first = earliest(STAY, from.low, from.high, to, 0.0);
            int last = latest(STAY, from.high, to, 0.0);
            int step = Math.min(steps(STAY, SLIP, from.low, from.high, to), steps(SLIP, SLIP, from.low, from.high, to));
            if (step < NEVER) {
                first = Math.min(first, Math.max(step, earliest(STAY, from.low, from.high, to, STEP)));
                last = Math.max(last, latest(STAY, from.high, to, STEP));
            }
            if (first <= last) out[0] |= later(Math.min(BITS, first)) & upTo(last) & after;
            out[1] |= lands(HANG, 0, from.low, from.high, to) & after & ~out[0];
            return;
        }
        if (from.slime) {
            if (to.low > highest) return;
            out[1] |= bounced(from, to) & after;
        }
        if (!from.slime || softly(from, to) != 0L) {
            out[0] |= dropped(from, to) & after;
            out[1] |= leapt(from, to) & after;
        }
        for (Bump b : bumps(from)) {
            if (!b.head.sticky && b.head.y < to.low - STEP - EDGE) continue;
            double rest = gap(to, b.head.x0, b.head.x1, b.head.z0, b.head.z1) - from.pace.overrun - EDGE;
            int more = 0;
            while (more < LONGEST && from.pace.walked[Math.max(1, more)] < rest) more++;
            out[1] |= (to.web ? lands(b, to) : flight(b, to)) & after & later(Math.min(BITS, b.tick + more));
        }
        if (from.only == null) return;
        long kept = from.only.getOrDefault(to, from.beyond);
        out[0] &= kept;
        out[1] &= kept;
    }

    double overrun() {
        return overrun;
    }

    private static long upTo(int n) {
        return n >= BITS ? -1L : (1L << n + 1) - 1L;
    }

    long[] ways(int index, ProofNode node, boolean trips) {
        Window window = window(node.low, node.high, node.slow, node.fast, node.ground);
        int slot = 2 * index + (trips ? 1 : 0);
        long[] out = window.own.get(slot);
        if (out == null) window.own.set(slot, out = ways(window, index, node, trips));
        return out;
    }

    Window view(ProofNode node) {
        return window(node.low, node.high, node.slow, node.fast, node.ground);
    }

    private long[] ways(Window window, int index, ProofNode node, boolean trips) {
        return ways(window, index, node.ground, trips, new long[2]);
    }

    long[] ways(Window window, int index, boolean ground, boolean trips, long[] out) {
        Pad to = useful[index];
        if (to.slowest > 0.0 && swiftest(window.arc, window.high, ground, to) < to.slowest) return out;
        out[0] = lands(window.arc, window.under, 0, window.low, window.high, to);
        out[1] = 0;
        if (ground) {
            out[0] |= lands(DROP, 0, window.low, window.high, to);
            if (!to.touch() && to.low <= window.high + STEP + EDGE && to.high >= window.low - EDGE) {
                out[0] |= 2L;
            }
            out[1] |= leaps(window.low, window.high, to, trips);
        }
        for (Hit hit : window.hits) out[ground ? 1 : 0] |= hit.falls(index);
        return out;
    }

    static boolean holds(Pad p, ProofNode node, double x0, double x1, double z0, double z1) {
        return inside(p, node.low, node.high, node.ground, x0, x1, z0, z1);
    }

    Pad[] useful() {
        return useful;
    }

    int size() {
        return pads.size();
    }

    boolean alive(ProofSet set, double low, double high, double vy, boolean ground, int ticks) {
        return arrives(set, low, high, vy, vy, ground, ticks, false);
    }

    boolean alive(ProofSet set, double low, double high, double slow, double fast, boolean ground, int ticks) {
        return arrives(set, low, high, slow, fast, ground, ticks, false);
    }

    boolean near(ProofSet set, double low, double high, double slow, double fast, boolean ground, int ticks) {
        return arrives(set, low, high, slow, fast, ground, ticks, false, false);
    }

    boolean wets(ProofSet set, double low, double high, double slow, double fast, boolean ground, int ticks) {
        return pools > 0 && arrives(set, low, high, slow, fast, ground, ticks, true);
    }

    private boolean arrives(ProofSet set, double low, double high, double slow, double vy, boolean ground, int ticks, boolean wet) {
        return arrives(set, low, high, slow, vy, ground, ticks, wet, true);
    }

    private boolean arrives(ProofSet set, double low, double high, double slow, double vy, boolean ground, int ticks, boolean wet, boolean whole) {
        double x0 = -set.support(-1, 0, 0);
        double x1 = set.support(1, 0, 0);
        double z0 = -set.support(0, -1, 0);
        double z1 = set.support(0, 1, 0);
        double left = Math.max(0.0, set.supportSpeed(-1, 0));
        double right = Math.max(0.0, set.supportSpeed(1, 0));
        double back = Math.max(0.0, set.supportSpeed(0, -1));
        double forth = Math.max(0.0, set.supportSpeed(0, 1));
        if (webs.length > 0 && webbed(window(low, high, slow, vy, ground), low, high, vy, ticks, x0, x1, z0, z1)) return true;
        if (bodies != null && !wet && pools > 0) {
            for (int i = 0; ground && i < useful.length && useful[i].toGoal <= ticks; i++) {
                if (!useful[i].pool && inside(useful[i], low, high, true, x0, x1, z0, z1)) return true;
            }
            Boolean out = bodies.arrives(useful, new double[] {x1, -x0, z1, -z0}, new double[] {right, left, forth, back}, low, high, slow, vy, ground, ticks);
            if (out != null) return out;
        }
        Window window = window(low, high, slow, vy, ground);
        boolean slides = ground && slick(set, low, high);
        double[] leads = !ground ? airLeads : slides ? groundLeads : dryLeads;
        double[] pushes = !ground ? airPushes : slides ? groundPushes : dryPushes;
        Pace pace = slides || Math.hypot(Math.max(left, right), Math.max(back, forth)) > dry.fast ? loose : dry;
        Entry entry = null;
        if (bodies != null && !wet && pools > 0 && ticks < LONGEST - 2) {
            double[] place = {x1, -x0, z1, -z0};
            double[] speed = {right, left, forth, back};
            if (bodies.soaked(useful, place, speed, low, high, slow, vy, ground, ticks)) return true;
            if (whole) entry = new Entry(window, place, speed, ticks, leads, pushes);
        }
        for (int i = 0; i < useful.length; i++) {
            Pad p = useful[i];
            if (p.toGoal > ticks) break;
            int rest = wet ? p.toWater : p.toGoal;
            if (rest > ticks) continue;
            if (inside(p, low, high, ground, x0, x1, z0, z1) && springs(p, vy) && !(p.pool && entry != null && bodies.body(p) != null)) return true;
            int most = Math.min(LONGEST, ticks - rest);
            if (!near(p, most, leads, pushes, x0, x1, z0, z1, left, right, back, forth)) continue;
            if (i >= window.ready) window.fill(this, i);
            if (p.slowest > 0.0 && swiftest(window.arc, high, ground, p) < p.slowest) continue;
            if (near(p, last(window.ways[i], most), leads, pushes, x0, x1, z0, z1, left, right, back, forth) && !(p.pool && entry != null && entry.refuses(p))) return true;
            if (window.hits.length == 0 || !near(p, last(window.falls[i], most), leads, pushes, x0, x1, z0, z1, left, right, back, forth)) continue;
            for (Hit hit : window.hits) {
                if (hit.tick > most) break;
                int last = last(hit.falls(i), most);
                if (last < hit.tick || !near(p, last, leads, pushes, x0, x1, z0, z1, left, right, back, forth)) continue;
                double lead = leads[hit.tick];
                double push = pushes[hit.tick] + EDGE;
                double way = pace.walked[Math.max(1, last - hit.tick)] + pace.overrun + EDGE;
                for (Head h : hit.level.heads) {
                    if (x1 + lead * right + push < h.x0 || x0 - lead * left - push > h.x1) continue;
                    if (z1 + lead * forth + push < h.z0 || z0 - lead * back - push > h.z1) continue;
                    if (way >= gap(p, h.x0, h.x1, h.z0, h.z1) && !(p.pool && entry != null && entry.refuses(p))) return true;
                }
            }
        }
        return false;
    }

    private final class Entry implements ExactWaterBodies.Flight {
        private final Window window;
        private final double[] place;
        private final double[] speed;
        private final int ticks;
        private final double[] leads;
        private final double[] pushes;
        private double[] highest;
        private double[] lowest;
        private List<Object> refused;

        Entry(Window window, double[] place, double[] speed, int ticks, double[] leads, double[] pushes) {
            this.window = window;
            this.place = place;
            this.speed = speed;
            this.ticks = ticks;
            this.leads = leads;
            this.pushes = pushes;
        }

        boolean refuses(Pad pool) {
            Object body = bodies.body(pool);
            if (body == null) return false;
            if (refused != null && refused.contains(body)) return true;
            if (highest == null) heights();
            if (bodies.through(useful, body, this, highest, lowest, ticks, 1)) return false;
            if (refused == null) refused = new ArrayList<Object>(2);
            refused.add(body);
            return true;
        }

        private void heights() {
            highest = new double[ticks + 2];
            lowest = new double[ticks + 2];
            for (int n = 0; n < highest.length; n++) {
                double most = window.arc[n];
                double least = Math.min(window.under[n], DROP[n]);
                if (window.ground) most = Math.max(Math.max(most, jump[n]), STEP);
                highest[n] = window.high + most;
                lowest[n] = window.low + least;
            }
        }

        @Override
        public double most(int side, int n) {
            return place[side] + leads[n] * speed[side] + pushes[n] + EDGE;
        }

        @Override
        public boolean wet() {
            return false;
        }

        @Override
        public double fastest(int n) {
            double most = window.arc[n + 1] - window.arc[n];
            return window.ground ? Math.max(most, jump[n + 1] - jump[n]) : most;
        }

        @Override
        public double slowest(int n) {
            return Math.min(window.under[n + 1] - window.under[n], DROP[n + 1] - DROP[n]);
        }

        @Override
        public double speed(int side, int n) {
            double kept = n == 0 ? 0.0 : pushes[n + 1] - pushes[n] - AIR_PUSH;
            return (leads[n + 1] - leads[n]) * speed[side] + kept + EDGE;
        }
    }

    int pools() {
        return pools;
    }

    double[] heights() {
        double low = Math.min(goal.y, lowStart);
        double high = Math.max(goal.y, highest);
        for (Pad p : useful) {
            low = Math.min(low, p.low);
            high = Math.max(high, p.high + effects.apex);
        }
        return new double[] {low - LARGEST_FALL, high + 0.1, 0};
    }

    double top() {
        return highest;
    }

    private static int last(long ways, int most) {
        if (most >= BITS && ways < 0) return most;
        long kept = most >= BITS ? ways : ways & (1L << most + 1) - 1L;
        return kept == 0 ? 0 : BITS - Long.numberOfLeadingZeros(kept);
    }

    private static boolean near(Pad p, int last, double[] leads, double[] pushes, double x0, double x1, double z0, double z1,
                                double left, double right, double back, double forth) {
        if (last < 1) return false;
        double lead = leads[last];
        double push = pushes[last] + EDGE;
        return x1 + lead * right + push >= p.x0 && x0 - lead * left - push <= p.x1 && z1 + lead * forth + push >= p.z0 && z0 - lead * back - push <= p.z1;
    }

    private Window window(double low, double high, double slow, double vy, boolean ground) {
        if (slow != vy) {
            low = Math.floor(low * HEIGHT_GRID) / HEIGHT_GRID;
            high = Math.ceil(high * HEIGHT_GRID) / HEIGHT_GRID;
            slow = Math.floor(slow * SPEED_GRID) / SPEED_GRID;
            vy = Math.ceil(vy * SPEED_GRID) / SPEED_GRID;
        }
        Window wanted = new Window(low, high, slow, vy, ground);
        Window found = windows.get(wanted);
        if (found != null) return found;
        wanted.open(this, useful.length);
        if (windows.size() >= MOST_WINDOWS) windows.clear();
        windows.put(wanted, wanted);
        return wanted;
    }

    static final class Window {
        final double low;
        final double high;
        final double slow;
        final double vy;
        final boolean ground;
        double[] arc;
        double[] under;
        boolean trips;
        long[] ways;
        long[] falls;
        Hit[] hits = CLEAR;
        volatile int ready;
        AtomicReferenceArray<long[]> own;
        private volatile Pad[] over;

        Window(double low, double high, double slow, double vy, boolean ground) {
            this.slow = slow;
            this.low = low;
            this.high = high;
            this.vy = vy;
            this.ground = ground;
        }

        void open(ProofMap map, int pads) {
            double cut = map.effects.game.speedCut;
            arc = arc(Math.abs(vy) >= cut ? vy : slow == vy ? 0.0D : Math.max(vy, 0.0D), cut);
            under = slow == vy ? arc : arc(Math.abs(slow) < cut ? Math.min(slow, 0.0D) : slow, cut);
            trips = ground && map.trips(low, high);
            ways = new long[pads];
            own = new AtomicReferenceArray<long[]>(2 * pads);
            List<Hit> out = new ArrayList<Hit>();
            if (arc[1] > 0.0) map.hits(out, arc, under, low, high);
            if (ground) map.hits(out, map.jump, map.jump, low, high);
            if (out.isEmpty()) return;
            falls = new long[pads];
            out.sort((a, b) -> Integer.compare(a.tick, b.tick));
            hits = out.toArray(new Hit[0]);
        }

        Pad[] over(ProofMap map) {
            Pad[] out = over;
            if (out != null) return out;
            List<Pad> found = new ArrayList<Pad>();
            for (Pad q : map.pads) if (map.above(q, low, high) || map.snagged(q, low, high)) found.add(q);
            return over = found.toArray(new Pad[0]);
        }

        synchronized void fill(ProofMap map, int until) {
            for (int i = ready; i <= until; i++) {
                ways[i] = map.ways(map.useful[i], arc, under, low, high, ground, trips);
                for (Hit hit : hits) falls[i] |= hit.falls(i);
                ready = i + 1;
            }
        }

        @Override
        public boolean equals(Object o) {
            Window w = (Window) o;
            return low == w.low && high == w.high && slow == w.slow && vy == w.vy && ground == w.ground;
        }

        @Override
        public int hashCode() {
            long h = (Double.doubleToLongBits(low + 0.0) * 31 + Double.doubleToLongBits(high + 0.0)) * 0x9E3779B97F4A7C15L + Double.doubleToLongBits(vy + 0.0) + 17 * Double.doubleToLongBits(slow + 0.0);
            h = (h ^ h >>> 29) * 0xBF58476D1CE4E5B9L;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    private static boolean inside(Pad p, double low, double high, boolean ground, double x0, double x1, double z0, double z1) {
        return (p.touch() || ground) && p.low <= high + EDGE && p.high >= low - EDGE
                && p.x0 <= x1 + EDGE && p.x1 >= x0 - EDGE && p.z0 <= z1 + EDGE && p.z1 >= z0 - EDGE;
    }

    private int arrive(ProofSet set, Window window, Pad to, int ticks) {
        double x0 = -set.support(-1, 0, 0);
        double x1 = set.support(1, 0, 0);
        double z0 = -set.support(0, -1, 0);
        double z1 = set.support(0, 1, 0);
        if (inside(to, window.low, window.high, window.ground, x0, x1, z0, z1) && springs(to, window.vy)) return 0;
        if (to.slowest > 0.0 && swiftest(window.arc, window.high, window.ground, to) < to.slowest) return NEVER;
        long ways = ways(to, window.arc, window.under, window.low, window.high, window.ground, window.trips);
        for (Hit hit : window.hits) {
            long own = lands(DROP, hit.tick, hit.level.y, hit.level.y, to);
            ways |= own == 0 || !hit.level.sticky ? own : later(Long.numberOfTrailingZeros(own));
        }
        boolean slides = window.ground && slick(set, window.low, window.high);
        double[] leads = !window.ground ? airLeads : slides ? groundLeads : dryLeads;
        double[] pushes = !window.ground ? airPushes : slides ? groundPushes : dryPushes;
        double left = Math.max(0.0, set.supportSpeed(-1, 0));
        double right = Math.max(0.0, set.supportSpeed(1, 0));
        double back = Math.max(0.0, set.supportSpeed(0, -1));
        double forth = Math.max(0.0, set.supportSpeed(0, 1));
        for (int n = 1; n <= Math.min(LONGEST, ticks); n++) {
            if ((ways >>> Math.min(BITS, n) & 1L) != 0 && near(to, n, leads, pushes, x0, x1, z0, z1, left, right, back, forth)) return n;
        }
        return NEVER;
    }

    private long ways(Pad to, double[] arc, double[] under, double low, double high, boolean ground, boolean trips) {
        long out = lands(arc, under, 0, low, high, to);
        if (!ground) return out;
        out |= leaps(low, high, to, trips) | lands(DROP, 0, low, high, to);
        if (!to.touch() && to.low <= high + STEP + EDGE && to.high >= low - EDGE) out |= 2L;
        return out;
    }

    double[] bounds() {
        double[] out = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (Pad p : useful) {
            out[0] = Math.min(out[0], p.x0);
            out[1] = Math.min(out[1], p.low);
            out[2] = Math.min(out[2], p.z0);
            out[3] = Math.max(out[3], p.x1);
            out[4] = Math.max(out[4], p.high);
            out[5] = Math.max(out[5], p.z1);
        }
        return out;
    }

    double[] tops() {
        double[] out = new double[useful.length];
        int n = 0;
        for (Pad p : useful) if (!p.touch()) out[n++] = p.low;
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        int m = 0;
        for (int i = 0; i < n; i++) if (m == 0 || out[m - 1] != out[i]) out[m++] = out[i];
        return Arrays.copyOf(out, m);
    }

    double[][] floors() {
        java.util.TreeMap<Double, Double> found = new java.util.TreeMap<Double, Double>();
        for (Pad p : useful) {
            if (p.touch()) continue;
            for (double floor : p.near) found.merge(floor, p.low, Math::min);
        }
        double[][] out = new double[2][found.size()];
        int n = 0;
        for (java.util.Map.Entry<Double, Double> e : found.entrySet()) {
            out[0][n] = e.getKey();
            out[1][n++] = e.getValue();
        }
        return out;
    }

    double[] peaks(double[] tops) {
        double[] out = tops.clone();
        for (Pad p : useful) {
            if (p.touch()) continue;
            int i = Arrays.binarySearch(tops, p.low);
            out[i] = Math.max(out[i], p.high);
        }
        return out;
    }

    void ready() {
        stop = null;
    }

    int least(double low, double high, boolean ladder) {
        if (stop != null) grid.check();
        for (Pad p : useful) if (!p.pool && p.ladder == ladder && p.low <= high + EDGE && p.high >= low - EDGE) return p.toGoal;
        return NEVER;
    }

    String describe() {
        StringBuilder out = new StringBuilder(bodies == null ? "" : bodies.describe());
        for (Pad p : useful) {
            out.append(String.format(java.util.Locale.ROOT, "PAD %s y %.3f x %.2f..%.2f z %.2f..%.2f start %d goal %d%s%n", p.pool ? "pool" : p.ladder ? "ladder" : "top", p.low,
                    p.x0, p.x1, p.z0, p.z1, p.fromStart, p.toGoal, p.near.length > 0 ? " near" : ""));
        }
        return out.toString();
    }

    int slimes() {
        int n = 0;
        for (Pad p : useful) if (p.slime) n++;
        return n;
    }

    int[] slimeRows() {
        int[] out = new int[useful.length];
        int n = 0;
        for (Pad p : useful) if (p.slime) out[n++] = floor(p.low - 0.20000000298023224D);
        return Arrays.copyOf(out, n);
    }

    double[] slimeTops() {
        double[] out = new double[useful.length];
        int n = 0;
        for (Pad p : useful) if (p.slime) out[n++] = p.low;
        return Arrays.copyOf(out, n);
    }

    int[] ladderRows() {
        int[] out = new int[useful.length];
        int n = 0;
        for (Pad p : useful) if (p.ladder) out[n++] = floor(p.low + EDGE);
        return Arrays.copyOf(out, n);
    }
}
