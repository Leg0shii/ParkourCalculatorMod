package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.WorkClock;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class RouteAtlasFeed {

    static final boolean ON = Boolean.getBoolean("pkc.route.atlasFeed");
    private static final double FIRST = Double.parseDouble(System.getProperty("pkc.atlas.feedFirst", "4"));
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.atlas.feedShare", "0.5"));
    private static final double TIRED = Double.parseDouble(System.getProperty("pkc.atlas.feedTired", "0.15"));
    private static final double QUIET = Double.parseDouble(System.getProperty("pkc.atlas.feedQuiet", "5"));
    static final int FRONT_TURN = Integer.getInteger("pkc.atlas.frontTurn", 3);
    static final double FRONT_WIDE = Double.parseDouble(System.getProperty("pkc.atlas.frontWide", "0"));
    static final double FRONT_TIRED = Double.parseDouble(System.getProperty("pkc.atlas.frontTired", "4"));
    static final double FRONT_PRICE = Double.parseDouble(System.getProperty("pkc.atlas.frontPrice", "20"));
    static final double FRONT_TRIED = Double.parseDouble(System.getProperty("pkc.atlas.frontTried", "4"));
    private static final boolean READS = Boolean.getBoolean("pkc.atlas.reads");
    private static final boolean ROOTS = !"false".equals(System.getProperty("pkc.atlas.roots"));
    private static final boolean CATCHES = !"false".equals(System.getProperty("pkc.atlas.catches"));
    private static final int BACK = Integer.getInteger("pkc.atlas.catchBack", 2);
    private static final double[] UPS = {0.0, 1.0, 2.0, -1.0};
    private static final boolean HOPS = Boolean.getBoolean("pkc.atlas.catchHops");
    static final double WANTED = Double.parseDouble(System.getProperty("pkc.atlas.wanted", "60"));
    private final Set<List<Integer>> wanted = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final boolean HASTENS = !"false".equals(System.getProperty("pkc.atlas.hastens"));
    private int hastened;
    private static final boolean TIES = !"false".equals(System.getProperty("pkc.atlas.ties"));
    private static final double HELD = 0.005;
    private static final long CATCH_NANOS = 1_000_000L * Long.getLong("pkc.atlas.catchMs", 160L);
    private static final long CATCH_WORK = Long.getLong("pkc.atlas.catchWork", 400000L);
    private static final long SLICE = 200_000_000L;
    private static final int TARGET = 400;
    private static final double AROUND = 0.4;
    private static final int[] TRIES = {0, 4};

    interface Taker {
        void take(FastPlayer player, int[] keys, float[] yaws);
    }

    private final RouteChain chain;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final Taker taker;
    private final Consumer<String> note;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Map<RouteChain.Stop, RouteOrderLabel> read = new IdentityHashMap<RouteChain.Stop, RouteOrderLabel>();
    private final Map<RouteOrderLabel, RouteChain.Stop> roots = new IdentityHashMap<RouteOrderLabel, RouteChain.Stop>();
    private final AABB region;
    private RouteOrder search;
    private RouteAtlasClimb climb;
    private volatile long until;
    private volatile long spent;
    private volatile long moved;
    private volatile boolean beaten;
    private volatile boolean dry;
    private double nearest = Double.POSITIVE_INFINITY;
    private int fed;
    private int lost;
    private int given;
    private long landing;
    private long reading;

    RouteAtlasFeed(RouteChain chain, FastPlayer origin, RouteGoal goal, BooleanSupplier over, Taker taker, Consumer<String> note) {
        this.chain = chain;
        this.origin = origin;
        this.goal = goal;
        this.over = over;
        this.taker = taker;
        this.note = note;
        this.region = PlanArea.closed(goal.region(), origin);
    }

    boolean due(long others) {
        double share = !beaten || spent - moved < QUIET * 1.0e9 ? SHARE : TIRED;
        return !dry && !busy.get() && spent < FIRST * 1.0e9 + share / (1.0 - share) * others;
    }

    boolean rests() {
        return !dry && !busy.get();
    }

    double nearest() {
        return nearest;
    }

    private volatile boolean broken;

    boolean slice(RouteChain.Stop ahead, RouteChainMap map) {
        if (broken || !busy.compareAndSet(false, true)) {
            return false;
        }
        long t0 = WorkClock.nanos();
        try {
            until = t0 + SLICE;
            if (climb == null) {
                begins(map);
            }
            if (ahead != null) {
                follows(ahead);
            }
            climb.end = null;
            climb.goes();
            boolean was = dry;
            dry = climb.dry() && ahead == null;
            if (dry && !was) {
                note.accept(String.format(Locale.ROOT, "atlas dry after %.2f s", (spent + WorkClock.nanos() - t0) / 1.0e9));
            }
            return true;
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            broken = true;
            note.accept("atlas broke: " + e + " at " + (e.getStackTrace().length == 0 ? "" : e.getStackTrace()[0]));
            return false;
        } finally {
            spent += WorkClock.nanos() - t0;
            busy.set(false);
        }
    }

    private void begins(RouteChainMap map) {
        RouteChainMap own = new RouteChainMap(map);
        RouteOrder.Config config = new RouteOrder.Config();
        config.target = TARGET;
        config.threads = 1;
        config.stopped = over;
        search = new RouteOrder(own, region, config);
        search.from = own.map.origin;
        search.scene.worlds = chain::worldAt;
        search.scene.tells = READS;
        climb = new RouteAtlasClimb(search, own);
        climb.stopped = () -> over.getAsBoolean() || WorkClock.nanos() > until;
        climb.further = label -> {
            long t1 = WorkClock.nanos();
            boolean lands = feeds(label);
            landing += WorkClock.nanos() - t1;
            fed += lands ? 1 : 0;
            lost += lands ? 0 : 1;
            nearest = Math.min(nearest, label.left);
            moved = spent;
            beaten = false;
            note.accept(String.format(Locale.ROOT, "atlas %s %d left %.0f after %.2f s%s", lands ? "feeds" : "loses", label.tick, label.left, spent / 1.0e9, search.ticks(label)) + climb.onward(label.node));
        };
        climb.names = READS;
        climb.note = Boolean.getBoolean("pkc.atlas.asks") ? note : null;
        climb.ends = this::feeds;
        climb.catches = CATCHES ? this::catches : null;
        climb.begins();
    }

    private void follows(RouteChain.Stop ahead) {
        long t0 = WorkClock.nanos();
        nearest = Math.min(nearest, ahead.node.bare);
        given++;
        beaten = true;
        moved = spent;
        RouteChain.Stop known = ahead;
        while (known != null && !read.containsKey(known)) {
            known = known.before;
        }
        int[] keys = RouteChain.keys(ahead);
        float[] yaws = RouteChain.yaws(ahead);
        double[][] places = new double[keys.length + 1][];
        FastPlayer at = origin.copy();
        Movement189 movement = Movement189.on(chain.worldAt(0));
        places[0] = place(at);
        for (int t = 0; t < keys.length; t++) {
            at.yaw = yaws[t];
            movement.world(chain.worldAt(t));
            movement.tick(at, keys[t]);
            places[t + 1] = place(at);
        }
        RouteOrderLabel label = search.traced(places, known == null ? null : read.get(known));
        reading += WorkClock.nanos() - t0;
        note.accept(String.format(Locale.ROOT, "atlas reads %d of %d left %.0f in %.2f s after %.2f s%s", label == null ? 0 : label.tick, ahead.tick, ahead.node.bare, (WorkClock.nanos() - t0) / 1.0e9, spent / 1.0e9, label == null ? "" : search.ticks(label)));
        if (ROOTS && (label == null || label.tick < ahead.tick)) {
            RouteOrderLabel root = search.stands(at, places);
            if (root != null) {
                root.node = climb.chain.on(root.surface, at.posX, at.posZ);
                root.node = root.node == null ? ahead.node : root.node;
                root.left = root.node.left;
                roots.put(root, ahead);
                climb.nearest = Math.min(climb.nearest, root.left);
                climb.joins(root);
                return;
            }
        }
        if (label == null) {
            return;
        }
        if (READS) {
            climb.note = note;
            climb.replays(label);
            climb.note = Boolean.getBoolean("pkc.atlas.asks") ? note : null;
        }
        if (label.tick == ahead.tick) {
            read.put(ahead, label);
        }
        climb.nearest = Math.min(climb.nearest, label.left);
        climb.joins(label);
    }

    private static double[] place(FastPlayer p) {
        return new double[]{p.posX, p.posY, p.posZ, p.onGround ? 1.0 : 0.0};
    }

    String note() {
        return String.format(Locale.ROOT, "atlas spent %.2f s, fed %d lost %d given %d, caught %d of %d in %.2f s, landing %.2f s reading %.2f s, %s", spent / 1.0e9, fed, lost, given, hangs, catching, catchNanos / 1.0e9, landing / 1.0e9, reading / 1.0e9, climb == null ? "" : climb.text());
    }

    private static final class Landed {
        final FastPlayer player;
        final int[] keys;
        final float[] yaws;

        Landed(FastPlayer player, int[] keys, float[] yaws) {
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private final Map<RouteOrderLabel, Landed> landed = new IdentityHashMap<RouteOrderLabel, Landed>();
    private final Set<List<Object>> caught = new HashSet<List<Object>>();
    private int catching;
    private int hangs;
    private long catchNanos;

    private Landed landed(RouteOrderLabel label) {
        Landed known = landed.get(label);
        if (known == null && !landed.containsKey(label)) {
            known = lands(label);
            landed.put(label, known);
        }
        return known;
    }

    boolean wants(PlanLadder ladder) {
        return !wanted.isEmpty() && wanted.contains(Arrays.asList(ladder.x, ladder.z));
    }

    private void catches(RouteOrderLabel at, RouteOrder.Step step) {
        PlanLadder ladder = search.scene.map.ladders[step.ladder];
        if (at.surface < 0 || at.bounce > 0.0 || !caught.add(Arrays.<Object>asList(at, ladder.x, ladder.z))) {
            return;
        }
        long t0 = WorkClock.nanos();
        catching++;
        double height = search.scene.map.surfaces[at.surface].height;
        boolean hangs = false;
        RouteOrderLabel from = at;
        List<AABB> pads = new ArrayList<AABB>();
        RouteOrderLabel quick = HASTENS ? climb.hastens(at, ladder.x + 0.5, ladder.z + 0.5) : null;
        Landed there = quick == null || quick.node == null ? null : lands(quick);
        if (there != null) {
            hangs = catches(there, Collections.singletonList(holding(RouteTailSpeed.grown(climb.chain.place(quick.node), climb.chain.together(quick.node)), there.player)), ladder, height);
            hastened += hangs ? 1 : 0;
            if (READS) {
                note.accept(String.format(Locale.ROOT, "hastened %d v %.3f %.3f %s", at.tick, there.player.motionX, there.player.motionZ, hangs));
            }
        }
        for (int back = 0; back < BACK && !hangs && from != null && from.node != null && from.surface >= 0 && from.bounce <= 0.0 && !over.getAsBoolean(); back++) {
            there = from.before == null ? starts(from) : landed(from);
            pads.add(0, RouteTailSpeed.grown(climb.chain.place(from.node), climb.chain.together(from.node)));
            if (there != null) {
                List<AABB> own = new ArrayList<AABB>(pads);
                own.set(0, holding(pads.get(0), there.player));
                hangs = catches(there, own, ladder, height);
                if (HOPS && !hangs && back == 0) {
                    own.add(0, own.get(0));
                    hangs = catches(there, own, ladder, height);
                }
            }
            from = from.before;
        }
        this.hangs += hangs ? 1 : 0;
        if (!hangs) {
            wanted.add(Arrays.asList(ladder.x, ladder.z));
        }
        moved = hangs ? spent : moved;
        catchNanos += WorkClock.nanos() - t0;
        note.accept(String.format(Locale.ROOT, "atlas %s ladder %d %d from %d in %.2f s%s", hangs ? "hangs on" : "misses", ladder.x, ladder.z, at.tick, (WorkClock.nanos() - t0) / 1.0e9, search.ticks(at)));
    }

    private Landed starts(RouteOrderLabel from) {
        RouteChain.Stop root = root(from.x);
        return root == null ? new Landed(origin, new int[0], new float[0]) : new Landed(root.player, RouteChain.keys(root), RouteChain.yaws(root));
    }

    private static AABB holding(AABB pad, FastPlayer p) {
        if (!p.onGround) {
            return pad;
        }
        return new AABB(new Vec3dCore(Math.min(pad.min.x, p.posX - HELD), pad.min.y, Math.min(pad.min.z, p.posZ - HELD)), new Vec3dCore(Math.max(pad.max.x, p.posX + HELD), pad.max.y, Math.max(pad.max.z, p.posZ + HELD)));
    }

    private boolean catches(Landed from, List<AABB> pads, PlanLadder ladder, double height) {
        boolean[] out = new boolean[1];
        int tick = from.keys.length;
        for (int up = 0; up < UPS.length && !out[0]; up++) {
            double floor = Math.floor(height) + UPS[up];
            if (search.scene.map.ladders.length == 0 || !ladder(ladder, floor)) {
                continue;
            }
            List<AABB> all = new ArrayList<AABB>(pads);
            all.add(new AABB(new Vec3dCore(ladder.x, floor, ladder.z), new Vec3dCore(ladder.x + 1.0, floor + 1.0, ladder.z + 1.0)));
            long ends = WorkClock.nanos() + CATCH_NANOS;
            RouteTailSpeed run = new RouteTailSpeed(t -> chain.worldAt(tick + t), from.player, all, 0, CATCH_WORK, () -> over.getAsBoolean() || WorkClock.nanos() > ends).against(ladder);
            run.landings(1, arrival -> {
                out[0] = true;
                if (READS) {
                    note.accept(String.format(Locale.ROOT, "caught at %.3f %.3f %.3f v %.3f %.3f %.3f after %d", arrival.player.posX, arrival.player.posY, arrival.player.posZ, arrival.player.motionX, arrival.player.motionY, arrival.player.motionZ, arrival.keys.length));
                }
                taker.take(arrival.player, joined(from.keys, arrival.keys), joined(from.yaws, arrival.yaws));
            });
            if (READS) {
                note.accept(String.format(Locale.ROOT, "catch from %d at %.3f %.3f %.3f v %.3f %.3f floor %.0f pads %d: %s miss %.3f bound %.3f asked %d work %d own %.3f %.3f %.3f %.3f y %.2f", tick, from.player.posX, from.player.posY, from.player.posZ, from.player.motionX, from.player.motionZ, floor, all.size(), out[0], run.miss, run.bound, run.asked, run.work, pads.get(0).min.x, pads.get(0).max.x, pads.get(0).min.z, pads.get(0).max.z, pads.get(0).max.y));
            }
        }
        return out[0];
    }

    private boolean ladder(PlanLadder ladder, double floor) {
        for (PlanLadder other : search.scene.map.ladders) {
            if (other.x == ladder.x && other.z == ladder.z && other.low <= floor && other.high >= floor) {
                return true;
            }
        }
        return false;
    }

    private boolean feeds(RouteOrderLabel label) {
        Landed found = lands(label);
        landed.put(label, found);
        if (found == null) {
            return false;
        }
        taker.take(found.player, found.keys, found.yaws);
        return true;
    }

    private Landed lands(RouteOrderLabel label) {
        List<RouteOrderLabel> way = label.settled().chain();
        RouteOrderLabel first = way.get(0).before;
        RouteChain.Stop root = root(first.x);
        FastPlayer from = root == null ? origin : root.player;
        int since = root == null ? 0 : root.tick;
        RouteGoal there = label.ends ? goal : landing(label);
        AABB r = label.ends ? region : there.region();
        List<double[]> rects = Collections.singletonList(new double[]{r.min.x, r.max.x, r.min.z, r.max.z});
        RouteOrderFlight flight = new RouteOrderFlight(search.scene, search.longest);
        flight.shuns = true;
        flight.ties = TIES;
        flight.since = since;
        flight.follows = new double[label.tick - since + 1][];
        for (int t = since; t <= label.tick; t++) {
            flight.follows[t - since] = new double[]{label.x[t], label.z[t]};
        }
        RouteOrderExact exact = new RouteOrderExact(flight, chain::worldAt, there, rects);
        exact.stopped = over;
        exact.tries = TRIES;
        PlanSearch.Given found = exact.land(from, since, first, way);
        if (found == null) {
            note.accept("atlas exact" + exact.note().replace(',', ' ').replace(';', ' '));
            return null;
        }
        int[] keys = root == null ? found.keys : joined(RouteChain.keys(root), found.keys);
        float[] yaws = root == null ? found.yaws : joined(RouteChain.yaws(root), found.yaws);
        FastPlayer at = origin.copy();
        Movement189 movement = Movement189.on(chain.worldAt(0));
        for (int t = 0; t < keys.length; t++) {
            at.yaw = yaws[t];
            movement.world(chain.worldAt(t));
            movement.tick(at, keys[t]);
        }
        return new Landed(at, keys, yaws);
    }

    private RouteChain.Stop root(double[] x) {
        for (Map.Entry<RouteOrderLabel, RouteChain.Stop> root : roots.entrySet()) {
            if (root.getKey().x == x) {
                return root.getValue();
            }
        }
        return null;
    }

    private static int[] joined(int[] first, int[] then) {
        int[] out = Arrays.copyOf(first, first.length + then.length);
        System.arraycopy(then, 0, out, first.length, then.length);
        return out;
    }

    private static float[] joined(float[] first, float[] then) {
        float[] out = Arrays.copyOf(first, first.length + then.length);
        System.arraycopy(then, 0, out, first.length, then.length);
        return out;
    }

    private RouteGoal landing(RouteOrderLabel label) {
        double x = label.x[label.tick];
        double z = label.z[label.tick];
        double height = search.scene.map.surfaces[label.surface].height;
        AABB box = new AABB(new Vec3dCore(x - AROUND, height, z - AROUND), new Vec3dCore(x + AROUND, height, z + AROUND));
        return new RouteChain.Landing(box);
    }
}
