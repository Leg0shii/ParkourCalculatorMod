package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Ledge;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class RouteOrderDives {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.orderDives"));
    private static final int AHEAD = 60;
    private static final int LONGEST = 50;
    private static final int SOONER = 12;
    private static final double RISES = 0.05;
    private static final double[] TURNS = {0.0, 8.0, -8.0, 20.0, -20.0, 40.0, -40.0};

    private static final boolean FINISHES = !"false".equals(System.getProperty("pkc.route.orderDiveFinishes"));
    private static final boolean ARRIVES = !"false".equals(System.getProperty("pkc.route.orderDiveArrives"));
    private static final boolean FINISH_ON = !"false".equals(System.getProperty("pkc.route.orderDiveOn"));
    private static final boolean HIGHER = !"false".equals(System.getProperty("pkc.route.orderDiveHigher"));
    private static final int MOST_HIGHER = 3;
    private static final int HIGHER_TRIES = 3;
    private static final int WAYS = 16;
    private static final boolean DRY = "true".equals(System.getProperty("pkc.route.orderDiveDry"));
    private static final double FINE = 20.0;
    private static final double FINER = 50.0;
    private static final int PLACE = 5;
    private static final int MOST_FINISHES = 3;
    private static final double HEIGHTS = 10.0;
    private static final long FINISH_WORK = 2_000_000L;
    private static final long FINISH_NANOS = 2_500_000_000L;
    private static final double CLIMB = 0.1176;
    private static final double NEAR = 0.3;

    static final class Catch {
        final FastPlayer player;
        final int[] keys;
        final float[] yaws;
        private int[] allKeys;
        private float[] allYaws;

        private Catch(FastPlayer player, int[] keys, float[] yaws) {
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
        }

        private Catch behind(int[] pressed, float[] turned) {
            allKeys = pressed;
            allYaws = turned;
            return this;
        }
    }

    private final List<Catch> held = new ArrayList<Catch>();

    static final class Fall {
        final int from;
        final int caught;
        final int until;
        final List<Integer> key;
        final List<Integer> place;
        final boolean wet;

        private Fall(int from, int caught, int until, FastPlayer at, FastPlayer on, boolean wet) {
            this.wet = wet;
            this.from = from;
            this.caught = caught;
            this.until = until;
            this.key = Arrays.asList((int) Math.floor(at.posX), (int) Math.floor(at.posZ), (int) Math.floor(on.posX), (int) Math.floor(on.posY), (int) Math.floor(on.posZ), until - from, (int) Math.round(at.posX * FINE), (int) Math.round(at.posZ * FINE), (int) Math.round(at.motionX * FINER), (int) Math.round(at.motionZ * FINER));
            this.place = key.subList(0, PLACE);
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final WaveSearch.Goal reach;
    private int[] keys;
    private float[] yaws;
    private final FastPlayer[] states;
    private final BooleanSupplier over;
    private final float[] given;
    private final int[] pressed;
    private String arrived = "";
    private final StringBuilder rests = new StringBuilder();
    private int[] bestKeys;
    private float[] bestYaws;
    Map<List<Object>, List<Catch>> known = new ConcurrentHashMap<List<Object>, List<Catch>>();
    int catches;
    boolean rich = true;

    RouteOrderDives(IntFunction<FastWorld> worlds, RouteGoal goal, int[] keys, float[] yaws, FastPlayer[] states, BooleanSupplier over) {
        this.worlds = worlds;
        this.goal = goal;
        this.reach = WaveRoute.reach(goal);
        this.keys = keys;
        this.yaws = yaws;
        this.given = yaws;
        this.pressed = keys;
        this.states = states;
        this.over = over;
    }

    static List<Fall> falls(FastPlayer[] states) {
        return falls(states, DRY);
    }

    static List<Fall> falls(FastPlayer[] states, boolean dry) {
        List<Fall> out = new ArrayList<Fall>();
        int landed = 0;
        boolean wet = false;
        for (int t = 1; t < states.length; t++) {
            if (states[t].onGround) {
                landed = t;
                wet = false;
                continue;
            }
            wet |= states[t].inWater;
            boolean caught = !states[t].inWater && climbs(states[t]) && !climbs(states[t - 1]);
            if (caught && (wet || dry) && t - landed <= LONGEST) {
                int until = t;
                while (until < states.length - 1 && !states[until].onGround) {
                    until++;
                }
                int from = landed;
                while (from > 0 && states[from - 1].onGround) {
                    from--;
                }
                out.add(new Fall(from, t, until, states[from], states[t], wet));
                wet = false;
            }
        }
        return out;
    }

    private static boolean climbs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    void search(Fall fall, BiConsumer<int[], float[]> found) {
        if (ARRIVES && arrives(fall, found) || !fall.wet) {
            return;
        }
        yaws = given;
        keys = pressed;
        FastPlayer ladder = states[fall.caught];
        FastWorld[] later = new FastWorld[AHEAD];
        for (int i = 0; i < AHEAD; i++) {
            later[i] = worlds.apply(fall.from + i);
        }
        List<Object> same = place(states[fall.from], fall.from, ladder);
        List<Catch> before = known.get(same);
        if (before != null) {
            for (Catch at : before) {
                catches++;
                held.add(new Catch(at.player.copy(), at.keys, at.yaws));
                tried(fall, at.player, at.keys, at.yaws);
            }
        } else {
            RouteChainDive dive = new RouteChainDive(later, states[fall.from].copy(), (int) Math.floor(ladder.posX), (int) Math.floor(ladder.posY), (int) Math.floor(ladder.posZ));
            if (!dive.possible()) {
                return;
            }
            dive.search(over, (player, pressed, turned) -> {
                catches++;
                held.add(new Catch(player.copy(), pressed.clone(), turned.clone()));
                tried(fall, player, pressed, turned);
            });
            if (!over.getAsBoolean()) {
                known.put(same, new ArrayList<Catch>(held));
            }
        }
        if (bestKeys != null) {
            found.accept(bestKeys, bestYaws);
        }
        if (FINISHES) {
            finishes(fall, found);
        }
    }

    static final boolean ONWARDS = Boolean.parseBoolean(System.getProperty("pkc.route.orderOnwards", String.valueOf(RouteOrder.LEDGES)));
    private static final int DROPS = 3;
    private static final boolean SURE_FIRST = !"false".equals(System.getProperty("pkc.route.orderSureFirst"));
    private static final double ONWARDS_SECONDS = Double.parseDouble(System.getProperty("pkc.route.orderOnwardsSeconds", "20"));
    private boolean quick;
    private List<Long> ended = new ArrayList<Long>();
    private boolean fresh;

    static int[] onwards(IntFunction<FastWorld> worlds, RouteGoal goal, int[] keys, float[] yaws, FastPlayer[] states, int[] head, float[] turned, FastPlayer at, BooleanSupplier over, StringBuilder note, BiConsumer<int[], float[]> found) {
        long began = System.nanoTime();
        BooleanSupplier stops = () -> over.getAsBoolean() || System.nanoTime() - began > ONWARDS_SECONDS * 1.0e9;
        int landed = states.length;
        int[] best = {keys.length};
        for (Fall fall : falls(states, true)) {
            landed = fall.from >= head.length && fall.from < landed && states[fall.from].posY == at.posY ? fall.from : landed;
        }
        for (Fall fall : falls(states, true)) {
            if (fall.from != landed) {
                continue;
            }
            int leaves = fall.from;
            while (leaves < fall.caught && states[leaves].onGround) {
                leaves++;
            }
            int sooner = fall.from - head.length;
            for (int pass = 0; pass < 2; pass++) {
                for (int drop : drops(Math.min(DROPS, leaves - 1 - fall.from), sooner)) {
                    if (stops.getAsBoolean() || keys.length - sooner - drop >= best[0] || pass > 0 && best[0] < keys.length) {
                        continue;
                    }
                    List<RouteOrderArrive> ways = new ArrayList<RouteOrderArrive>();
                    List<RouteOrderDives> all = new ArrayList<RouteOrderDives>();
                    Fall now = new Fall(head.length, fall.caught - sooner - drop, fall.until - sooner - drop, at, states[fall.caught], fall.wet);
                    for (int way = 0; way < 2 * WAYS; way++) {
                        RouteOrderDives next = behind(worlds, goal, keys, yaws, states, head, turned, at, stops, fall, now, leaves, way);
                        if (next != null) {
                            next.quick = pass == 0;
                            all.add(next);
                            ways.add(new RouteOrderArrive(worlds, next.states, next.keys, next.yaws, now, states[fall.caught], stops));
                        }
                    }
                    List<Integer> turns = IntStream.range(0, ways.size()).boxed().sorted(Comparator.comparingDouble(i -> ways.get(i).misses())).limit(pass == 0 ? WAYS : HIGHER_TRIES).collect(Collectors.toList());
                    note.append(String.format(Locale.ROOT, " %.2f %d dropped: %d ways", (System.nanoTime() - began) / 1.0e9, drop, ways.size()));
                    Set<List<Long>> ended = new HashSet<List<Long>>();
                    boolean same = false;
                    for (int i : turns) {
                        if (!same && keys.length - sooner - drop < best[0] && !stops.getAsBoolean()) {
                            RouteOrderDives next = all.get(i);
                            next.arrives(now, (pressed, faced) -> {
                                best[0] = Math.min(best[0], pressed.length);
                                found.accept(pressed, faced);
                            });
                            same = !ended.add(next.ended);
                            note.append(String.format(Locale.ROOT, " [miss %.3f%s]", ways.get(i).misses(), next.held()));
                        }
                    }
                }
            }
        }
        return best;
    }

    private static int[] drops(int most, int sooner) {
        IntStream down = IntStream.iterate(most, drop -> drop - 1).limit(Math.max(0, most + sooner));
        return SURE_FIRST ? IntStream.concat(IntStream.of(0).filter(drop -> most >= 0 && sooner > 0), down.filter(drop -> drop != 0)).toArray() : down.toArray();
    }

    private static RouteOrderDives behind(IntFunction<FastWorld> worlds, RouteGoal goal, int[] keys, float[] yaws, FastPlayer[] states, int[] head, float[] turned, FastPlayer at, BooleanSupplier over, Fall was, Fall now, int leaves, int way) {
        int less = was.caught - now.caught;
        int[] nextKeys = Arrays.copyOf(head, keys.length - less);
        float[] nextYaws = Arrays.copyOf(turned, nextKeys.length);
        FastPlayer[] walks = new FastPlayer[nextKeys.length + 1];
        FastPlayer p = states[0].copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        walks[0] = p.copy();
        int jumps = leaves - 1 - less;
        for (int t = 0; t < now.caught; t++) {
            int row = t < jumps ? Math.max(was.from, Math.min(leaves - 2, t + less)) : t + less;
            if (t >= head.length) {
                nextKeys[t] = keys[row];
                nextYaws[t] = yaws[row] + (t < jumps ? (way < WAYS ? 1.0F : (jumps - t) / (float) (jumps - head.length)) * (float) Math.IEEEremainder(way * 360.0 / WAYS, 360.0) : 0.0F);
            }
            movement.world(worlds.apply(t));
            p.yaw = nextYaws[t];
            movement.tick(p, nextKeys[t]);
            walks[t + 1] = p.copy();
            if (t >= head.length && p.onGround != t + 1 <= jumps) {
                return null;
            }
        }
        System.arraycopy(keys, was.caught, nextKeys, now.caught, keys.length - was.caught);
        System.arraycopy(yaws, was.caught, nextYaws, now.caught, keys.length - was.caught);
        System.arraycopy(states, was.caught, walks, now.caught, keys.length - was.caught + 1);
        RouteOrderDives out = new RouteOrderDives(worlds, goal, nextKeys, nextYaws, walks, over);
        out.fresh = true;
        return out;
    }

    private static List<Object> place(FastPlayer p, int from, FastPlayer ladder) {
        return Arrays.<Object>asList(from, p.toString(), p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.sprinting, (int) Math.floor(ladder.posX), (int) Math.floor(ladder.posY), (int) Math.floor(ladder.posZ));
    }

    private boolean arrives(Fall fall, BiConsumer<int[], float[]> found) {
        FastPlayer ladder = states[fall.caught];
        RouteOrderArrive arrive = new RouteOrderArrive(worlds, states, keys, yaws, fall, ladder, over);
        arrive.quick = quick;
        boolean some = arrives(fall, arrive, fall.caught - (fresh ? 0 : 1));
        ended = Arrays.asList((long) held.size(), Math.round(arrive.solved * 1.0e2), Math.round(arrive.room * 1.0e2));
        arrived = String.format(Locale.ROOT, ", %d catches, was %.3f off, next %.3f off, solved %.3f, room %.3f", held.size(), arrive.first, arrive.left, arrive.solved, arrive.room);
        FastPlayer[] now = states;
        int[] pressed = keys;
        float[] turned = yaws;
        for (int more = 0; HIGHER && rich && !quick && more < MOST_HIGHER && !over.getAsBoolean(); more++) {
            RouteOrderArrive higher = null;
            for (RouteOrderArrive tried : higher(fall, now, pressed, turned, ladder)) {
                if (higher == null && !over.getAsBoolean()) {
                    higher = arrives(fall, tried, fall.caught - 1) ? tried : null;
                    arrived += String.format(Locale.ROOT, " higher %.3f off, solved %.3f, room %.3f", tried.left, tried.solved, tried.room);
                }
            }
            if (higher == null) {
                break;
            }
            some = true;
            pressed = higher.keys;
            turned = higher.turned;
            now = walked(fall, pressed, turned);
        }
        if (some) {
            finishes(fall, found);
        }
        held.clear();
        return bestKeys != null;
    }

    private boolean arrives(Fall fall, RouteOrderArrive arrive, int latest) {
        boolean some = false;
        int tick = latest;
        for (float[] now = arrive.by(tick); now != null; now = arrive.by(tick)) {
            some = true;
            arrive.turned = now;
            catches++;
            held.add(new Catch(arrive.reached(tick), Arrays.copyOfRange(arrive.keys, fall.from, tick), Arrays.copyOfRange(now, fall.from, tick)).behind(arrive.keys, now));
            tick--;
        }
        return some;
    }

    private FastPlayer[] walked(Fall fall, int[] pressed, float[] turned) {
        FastPlayer[] out = states.clone();
        Movement189 movement = Movement189.on(worlds.apply(0));
        int from = Math.max(0, fall.from - AHEAD);
        for (int t = from; t < fall.caught; t++) {
            out[t + 1] = out[t].copy();
            out[t + 1].yaw = turned[t];
            movement.world(worlds.apply(t));
            movement.tick(out[t + 1], pressed[t]);
        }
        return out;
    }

    private List<RouteOrderArrive> higher(Fall fall, FastPlayer[] now, int[] pressed, float[] turned, FastPlayer ladder) {
        List<RouteOrderArrive> free = new ArrayList<RouteOrderArrive>();
        List<RouteOrderArrive> pressing = new ArrayList<RouteOrderArrive>();
        for (int way = 0; way < WAYS; way++) {
            int[] nextKeys = pressed.clone();
            float[] nextYaws = turned.clone();
            System.arraycopy(pressed, fall.from, nextKeys, fall.from + 1, fall.caught - fall.from - 1);
            System.arraycopy(turned, fall.from, nextYaws, fall.from + 1, fall.caught - fall.from - 1);
            nextKeys[fall.from] = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
            nextYaws[fall.from] = turned[fall.from] + way * 360.0F / WAYS;
            FastPlayer[] walks = walked(fall, nextKeys, nextYaws);
            boolean same = true;
            for (int t = fall.from; t < fall.caught && same; t++) {
                same = walks[t + 1].onGround == now[t].onGround;
            }
            if (same) {
                (walks[fall.from + 1].collidedHorizontally ? pressing : free).add(new RouteOrderArrive(worlds, walks, nextKeys, nextYaws, fall, ladder, over));
            }
        }
        free.sort(Comparator.comparingDouble(RouteOrderArrive::misses));
        pressing.sort(Comparator.comparingDouble(RouteOrderArrive::misses));
        free.addAll(pressing);
        return free.subList(0, Math.min(HIGHER_TRIES, free.size()));
    }

    private void finishes(Fall fall, BiConsumer<int[], float[]> found) {
        double top = states[fall.until].posY;
        held.sort(Comparator.comparingDouble(at -> at.keys.length + Math.max(0.0, top - at.player.posY) / CLIMB));
        Set<List<Long>> asked = new HashSet<List<Long>>();
        for (Catch at : held) {
            keys = at.allKeys == null ? pressed : at.allKeys;
            yaws = at.allYaws == null ? given : at.allYaws;
            int most = best() - 1 - (keys.length - fall.until) - fall.from - at.keys.length;
            if (most > 0 && asked.size() < MOST_FINISHES && asked.add(Arrays.asList((long) at.keys.length, Math.round(at.player.posY * HEIGHTS))) && !over.getAsBoolean()) {
                int was = best();
                Catch on = FINISH_ON && rich ? onwards(fall, at) : null;
                if (on != null) {
                    finish(fall, on, most - 1, found);
                }
                if (best() == was) {
                    finish(fall, at, most, found);
                }
            }
        }
    }

    private Catch onwards(Fall fall, Catch at) {
        int tick = fall.from + at.keys.length;
        FastPlayer p = at.player.copy();
        if (tick >= keys.length || climbs(p)) {
            return null;
        }
        p.yaw = yaws[tick];
        Movement189.on(worlds.apply(tick)).tick(p, keys[tick]);
        if (!climbs(p) || p.onGround) {
            return null;
        }
        int[] pressed = Arrays.copyOf(at.keys, at.keys.length + 1);
        float[] turned = Arrays.copyOf(at.yaws, pressed.length);
        pressed[at.keys.length] = keys[tick];
        turned[at.keys.length] = yaws[tick];
        return new Catch(p, pressed, turned).behind(at.allKeys, at.allYaws);
    }

    String held() {
        StringBuilder out = new StringBuilder(arrived).append(rests);
        for (Catch at : held) {
            out.append(String.format(Locale.ROOT, " %d:%.2f", at.keys.length, at.player.posY));
        }
        return out.toString();
    }

    private int best() {
        return bestKeys == null ? keys.length + (fresh ? 1 : 0) : bestKeys.length;
    }

    private void finish(Fall fall, Catch at, int most, BiConsumer<int[], float[]> found) {
        int tick = fall.from + at.keys.length;
        long began = System.nanoTime();
        FastWorld[] later = new FastWorld[AHEAD];
        for (int i = 0; i < AHEAD; i++) {
            later[i] = worlds.apply(tick + i);
        }
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = most;
        c.maxWork = FINISH_WORK;
        c.cancelled = () -> over.getAsBoolean() || System.nanoTime() - began > FINISH_NANOS;
        c.onRoute = (pressed, turned) -> {
            int was = best();
            finished(fall, at, pressed, turned);
            if (best() < was) {
                found.accept(bestKeys, bestYaws);
            }
        };
        int before = best();
        new PlanSearch(later[0], later, at.player.copy(), fall.until == keys.length ? goal : landing(fall), c).run();
        rests.append(String.format(Locale.ROOT, " rest from %d (%.3f %.3f %.3f v %.3f %.3f) %d to %d in %.2f s", tick, at.player.posX, at.player.posY, at.player.posZ, at.player.motionX, at.player.motionZ, before, best(), (System.nanoTime() - began) / 1.0e9));
    }

    private void finished(Fall fall, Catch at, int[] pressed, float[] turned) {
        int tick = fall.from + at.keys.length;
        int end = tick + pressed.length;
        if (end + keys.length - fall.until >= best()) {
            return;
        }
        int[] nextKeys = Arrays.copyOf(keys, end);
        float[] nextYaws = Arrays.copyOf(yaws, end);
        System.arraycopy(at.keys, 0, nextKeys, fall.from, at.keys.length);
        System.arraycopy(at.yaws, 0, nextYaws, fall.from, at.yaws.length);
        System.arraycopy(pressed, 0, nextKeys, tick, pressed.length);
        System.arraycopy(turned, 0, nextYaws, tick, turned.length);
        if (fall.until == keys.length) {
            bestKeys = nextKeys;
            bestYaws = nextYaws;
            return;
        }
        FastPlayer p = at.player.copy();
        Movement189 movement = Movement189.on(worlds.apply(tick));
        for (int t = tick; t < end; t++) {
            movement.world(worlds.apply(t));
            p.yaw = nextYaws[t];
            movement.tick(p, nextKeys[t]);
        }
        joined(fall, p, nextKeys, nextYaws, end, best() - 1);
    }

    private RouteGoal landing(Fall fall) {
        FastPlayer p = states[fall.until];
        double[] top = Ledge.under(worlds.apply(fall.until - 1), p, states[fall.until - 1]);
        double[] area = top == null ? new double[]{p.posX - NEAR, p.posX + NEAR, p.posZ - NEAR, p.posZ + NEAR} : top;
        return new RouteChainSeams.Landing(new AABB(new Vec3dCore(Math.min(area[0], p.posX), p.posY, Math.min(area[2], p.posZ)), new Vec3dCore(Math.max(area[1], p.posX), p.posY, Math.max(area[3], p.posZ))));
    }

    private void tried(Fall fall, FastPlayer player, int[] pressed, float[] turned) {
        int at = fall.from + pressed.length;
        int[] climb = climb(fall);
        for (int less = Math.min(climb[1] - climb[0], fall.caught + SOONER - at + climb[1] - climb[0]); less >= 0; less--) {
            for (double turn : TURNS) {
                if (at + fall.until - fall.caught - less >= (bestKeys == null ? keys.length : bestKeys.length) - keys.length + fall.until || over.getAsBoolean()) {
                    return;
                }
                rest(fall, player, pressed, turned, climb[0], less, (float) turn);
            }
        }
    }

    private int[] climb(Fall fall) {
        int from = fall.caught;
        while (from < fall.until && states[from + 1].posY - states[from].posY < RISES) {
            from++;
        }
        int to = from;
        while (to < fall.until && states[to + 1].posY - states[to].posY >= RISES && climbs(states[to])) {
            to++;
        }
        return new int[]{from, to};
    }

    private void rest(Fall fall, FastPlayer player, int[] pressed, float[] turned, int climbs, int less, float turn) {
        int at = fall.from + pressed.length;
        int most = (bestKeys == null ? keys.length : bestKeys.length) - 1;
        int[] nextKeys = Arrays.copyOf(keys, at + fall.until - fall.caught);
        float[] nextYaws = Arrays.copyOf(yaws, nextKeys.length);
        System.arraycopy(pressed, 0, nextKeys, fall.from, pressed.length);
        System.arraycopy(turned, 0, nextYaws, fall.from, turned.length);
        FastPlayer p = player.copy();
        Movement189 movement = Movement189.on(worlds.apply(at));
        for (int t = at, row = fall.caught; row < fall.until; row++, t++) {
            row = row == climbs ? row + less : row;
            if (row >= fall.until) {
                return;
            }
            nextKeys[t] = keys[row];
            nextYaws[t] = yaws[row] + turn;
            movement.world(worlds.apply(t));
            p.yaw = nextYaws[t];
            movement.tick(p, nextKeys[t]);
            if (reach.reached(p)) {
                if (t + 1 <= most) {
                    bestKeys = Arrays.copyOf(nextKeys, t + 1);
                    bestYaws = Arrays.copyOf(nextYaws, t + 1);
                }
                return;
            }
            if (p.onGround) {
                joined(fall, p, nextKeys, nextYaws, t + 1, most);
                return;
            }
        }
    }

    private void joined(Fall fall, FastPlayer p, int[] nextKeys, float[] nextYaws, int at, int most) {
        if (fall.until >= keys.length || !states[fall.until].onGround || Math.abs(p.posY - states[fall.until].posY) > RISES) {
            return;
        }
        RowsJoin.Result back = RowsJoin.join(worlds, states, keys, yaws, p, at, fall.until, keys.length);
        if (back.keys == null || at + back.keys.length > most) {
            return;
        }
        bestKeys = Arrays.copyOf(nextKeys, at + back.keys.length);
        bestYaws = Arrays.copyOf(nextYaws, bestKeys.length);
        System.arraycopy(back.keys, 0, bestKeys, at, back.keys.length);
        System.arraycopy(back.yaws, 0, bestYaws, at, back.yaws.length);
    }
}
