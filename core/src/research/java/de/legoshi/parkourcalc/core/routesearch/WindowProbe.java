package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class WindowProbe {

    private static final int MOST_TICKS = 100;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final AABB region;
    private final int[] keys;
    private final float[] yaws;
    private final FastPlayer[] at;
    private final double seconds = Double.parseDouble(System.getProperty("pkc.window.seconds", "5"));
    private final int corridor = Integer.getInteger("pkc.window.corridor", 25);
    private final long slice = Long.getLong("pkc.window.slice", 30_000L);
    private final boolean tally = Boolean.getBoolean("pkc.window.tally");
    private final boolean notes = Boolean.getBoolean("pkc.window.note");
    private final boolean carry = Boolean.getBoolean("pkc.window.carry");
    private RouteChainMap map;

    public WindowProbe(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB region, int[] keys, float[] yaws) {
        this.world = world;
        this.timeline = timeline;
        this.region = region;
        this.keys = keys;
        this.yaws = yaws;
        this.at = new FastPlayer[keys.length + 1];
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        at[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            at[i + 1] = p.copy();
        }
    }

    public void run() {
        long began = System.nanoTime();
        map = RouteChainMap.withPerches(world, null, at[0], Collections.singletonList(region), 1, () -> false);
        map.aim(region);
        System.out.printf(Locale.ROOT, "MAP %s %.1f s%n", map, (System.nanoTime() - began) / 1.0e9);
        List<Integer> contacts = contacts();
        StringBuilder way = new StringBuilder("CONTACTS");
        for (int tick : contacts) {
            way.append(String.format(Locale.ROOT, " %d:(%.1f %.2f %.1f)%s", tick, at[tick].posX, at[tick].posY, at[tick].posZ, at[tick].motionY > 0.0 ? "^" : ""));
        }
        System.out.println(way);
        String state = System.getProperty("pkc.window.state");
        if (state != null) {
            String[] v = state.split(",");
            FastPlayer p = at[Integer.parseInt(v[0])];
            double byX = Double.parseDouble(v[1]) - p.posX;
            double byZ = Double.parseDouble(v[2]) - p.posZ;
            p.posX += byX;
            p.minX += byX;
            p.maxX += byX;
            p.posZ += byZ;
            p.minZ += byZ;
            p.maxZ += byZ;
            p.motionX = Double.parseDouble(v[3]);
            p.motionZ = Double.parseDouble(v[4]);
        }
        String[] sets = System.getProperty("pkc.window.set", "spare=12/24").split(";");
        for (int[] window : windows(contacts)) {
            if (Boolean.getBoolean("pkc.window.rows")) {
                rows(window[0], window[1]);
            }
            for (String set : sets) {
                System.out.println(probe(window[0], window[1], set));
            }
        }
    }

    private List<Integer> contacts() {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0);
        for (int i = 1; i < at.length; i++) {
            if (at[i].onGround && !at[i - 1].onGround) {
                out.add(i);
            }
        }
        return out;
    }

    private List<int[]> windows(List<Integer> contacts) {
        List<int[]> out = new ArrayList<int[]>();
        String given = System.getProperty("pkc.window.at", "");
        for (String pair : given.isEmpty() ? new String[0] : given.split(",")) {
            String[] ends = pair.split("-");
            out.add(new int[]{Integer.parseInt(ends[0]), Integer.parseInt(ends[1])});
        }
        int step = Integer.getInteger("pkc.window.step", 1);
        for (int i = 0; given.isEmpty() && i + step < contacts.size(); i++) {
            out.add(new int[]{contacts.get(i), contacts.get(i + step)});
        }
        return out;
    }

    private FastWorld worldAt(int tick) {
        return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private RouteChainMap.Node node(FastPlayer p) {
        return map.on(map.map.surfaceUnder(p), p.posX, p.posZ);
    }

    private void rows(int from, int to) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i <= to; i++) {
            FastPlayer p = at[i];
            int ladder = map.map.ladderUnder(p);
            out.append(String.format(Locale.ROOT, "  %d (+%d) %.4f %.4f %.4f v %.4f %.4f %.4f %s%s%s surface %d ladder %s keys %d yaw %.1f%n", i, i - from, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ,
                    p.onGround ? "G" : "-", WindowScene.holds(p) ? "H" : "-", p.collidedHorizontally ? "C" : "-", p.onGround ? map.map.surfaceUnder(p) : -1,
                    ladder < 0 ? "-" : ladder + ":" + map.map.ladders[ladder].x + "/" + map.map.ladders[ladder].z + "n" + map.map.ladders[ladder].normalX + "/" + map.map.ladders[ladder].normalZ, i < to ? keys[i] : 0, i < to ? yaws[i] : 0f));
        }
        System.out.print(out);
    }

    private FastPlayer after(int from, int[] rows, float[] turns) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = at[from].copy();
        for (int i = 0; i < rows.length; i++) {
            p.yaw = turns[i];
            movement.world(worldAt(from + i));
            movement.tick(p, rows[i]);
        }
        return p;
    }

    private RouteChainMap.Node stood(int tick) {
        int i = tick;
        while (i > 0 && !at[i].onGround) {
            i--;
        }
        return i == 0 ? map.start : node(at[i]);
    }

    private String probe(int from, int to, String set) {
        RouteChainMap.Node start = stood(from);
        RouteChainMap.Node end = node(at[to]);
        String head = String.format(Locale.ROOT, "WINDOW %d-%d %s %s hand %d [%s]", from, to, start == null ? "none" : map.name(start), end == null ? "none" : map.name(end), to - from, set);
        if (start == null || end == null) {
            return head + " no tile";
        }
        Landing aim = new Landing(map.place(end));
        PlanSearch.Config base = new PlanSearch.Config();
        String spares = "12/24";
        int wide = corridor;
        base.eagerMiss = 0.15;
        base.byOrder = false;
        base.dive = 0.1;
        base.ways = true;
        base.spread = 1.0;
        base.mostRepeats = 0;
        base.coarse = true;
        base.mostAlike = 6;
        base.listWork = 100_000L;
        boolean guide = false;
        int most = MOST_TICKS;
        for (String part : set.split(",")) {
            String[] kv = part.split("=");
            switch (kv[0]) {
                case "spare": spares = kv[1]; break;
                case "miss": base.eagerMiss = Double.parseDouble(kv[1]); break;
                case "order": base.byOrder = Boolean.parseBoolean(kv[1]); break;
                case "dive": base.dive = Double.parseDouble(kv[1]); break;
                case "ways": base.ways = Boolean.parseBoolean(kv[1]); break;
                case "spread": base.spread = Double.parseDouble(kv[1]); break;
                case "repeats": base.mostRepeats = Integer.parseInt(kv[1]); break;
                case "coarse": base.coarse = Boolean.parseBoolean(kv[1]); break;
                case "alike": base.mostAlike = Integer.parseInt(kv[1]); break;
                case "list": base.listWork = Long.parseLong(kv[1]); break;
                case "entry": base.byEntry = Boolean.parseBoolean(kv[1]); break;
                case "plans": base.mostPlans = Integer.parseInt(kv[1]); break;
                case "corridor": wide = Integer.parseInt(kv[1]); break;
                case "guide": guide = Boolean.parseBoolean(kv[1]); break;
                case "shares": base.shares = Boolean.parseBoolean(kv[1]); break;
                case "limit": most = Integer.parseInt(kv[1]); break;
                case "first": base.firstAttempts = Integer.parseInt(kv[1]); break;
                default: throw new IllegalArgumentException(part);
            }
        }
        long t0 = System.nanoTime();
        PlanMap window = map.window(at[from], start, end, aim.region(), wide);
        PlanForward forward = new PlanForward(window, most, () -> System.nanoTime() - t0 > seconds * 1.0e9);
        int least = forward.seekGoal();
        double opened = (System.nanoTime() - t0) / 1.0e9;
        long work = forward.work();
        head += String.format(Locale.ROOT, " possible %d (%.2f s, %d surfaces, %d ladders)", least, opened, window.surfaces.length, window.ladders.length);
        if (least < 0) {
            return head + " IMPOSSIBLE";
        }
        List<PlanSearch> turns = new ArrayList<PlanSearch>();
        List<PlanSearch> all = new ArrayList<PlanSearch>();
        List<PlanTally> tallies = new ArrayList<PlanTally>();
        List<String> names = new ArrayList<String>();
        int[] handKeys = Arrays.copyOfRange(keys, from, to);
        float[] handYaws = Arrays.copyOfRange(yaws, from, to);
        for (String spare : spares.split("/")) {
            PlanSearch.Config c = new PlanSearch.Config();
            c.eagerMiss = base.eagerMiss;
            c.byOrder = base.byOrder;
            c.dive = base.dive;
            c.ways = base.ways;
            c.spread = base.spread;
            c.mostRepeats = base.mostRepeats;
            c.coarse = base.coarse;
            c.mostAlike = base.mostAlike;
            c.byEntry = base.byEntry;
            c.listWork = base.listWork;
            c.mostPlans = base.mostPlans;
            c.firstAttempts = base.firstAttempts;
            c.maxTicks = MOST_TICKS;
            c.leastTicks = MOST_TICKS;
            c.spare = Integer.parseInt(spare.replace("h", "")) + (spare.endsWith("h") ? to - from - least : 0);
            c.extraTicks = MOST_TICKS;
            c.shares = base.shares;
            c.eager = true;
            c.slices = true;
            c.mapped = forward;
            c.cancelled = () -> System.nanoTime() - t0 > seconds * 1.0e9;
            if (tally) {
                c.tally = new PlanTally();
                c.tally.given(PlanOrders.contacts(window, world, t -> worldAt(from + t), at[from], handKeys, handYaws), window);
                tallies.add(c.tally);
            }
            if (guide) {
                c.given.add(new PlanSearch.Given(handKeys, handYaws));
            }
            FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
            PlanSearch search = new PlanSearch(worldAt(from), later, at[from], aim, c);
            turns.add(search);
            all.add(search);
            names.add(spare);
        }
        String out = head;
        boolean found = false;
        for (int i = 0; !turns.isEmpty() && !found && System.nanoTime() - t0 < seconds * 1.0e9; i++) {
            PlanSearch search = turns.get(i % turns.size());
            long before = search.work();
            PlanSearch.Result hit = search.slice(slice);
            work += search.work() - before;
            if (hit.found) {
                found = true;
                if (carry) {
                    at[to] = after(from, hit.keys, hit.yaws);
                    out += String.format(Locale.ROOT, " at (%.3f %.3f %.3f) speed (%.3f %.3f %.3f)", at[to].posX, at[to].posY, at[to].posZ, at[to].motionX, at[to].motionY, at[to].motionZ);
                }
                out += String.format(Locale.ROOT, " LANDS %d ticks by spare %s in %.2f s", hit.keys.length, names.get(all.indexOf(search)), (System.nanoTime() - t0) / 1.0e9);
            } else if (search.idle()) {
                turns.remove(search);
            }
        }
        out += found ? "" : String.format(Locale.ROOT, " NONE%s in %.2f s", turns.isEmpty() ? " (idle)" : "", (System.nanoTime() - t0) / 1.0e9);
        out += String.format(Locale.ROOT, ", %.2fM work", work / 1.0e6);
        for (int i = 0; i < all.size(); i++) {
            if (notes) {
                out += "\n    spare " + names.get(i) + ": " + all.get(i).note();
            }
            if (tally) {
                out += "\n    spare " + names.get(i) + ": " + tallies.get(i).describe().replace("\n", "\n    ");
            }
        }
        return out;
    }

    private static final class Landing implements RouteGoal {
        private final AABB region;

        Landing(AABB region) {
            this.region = region;
        }

        @Override
        public boolean reached(RouteProbe probe) {
            return probe.onGround && Math.abs(probe.position.y - region.min.y) < 1.0e-3 && probe.position.x >= region.min.x && probe.position.x <= region.max.x
                    && probe.position.z >= region.min.z && probe.position.z <= region.max.z;
        }

        @Override
        public boolean needsGround() {
            return true;
        }

        @Override
        public AABB region() {
            return region;
        }
    }
}
