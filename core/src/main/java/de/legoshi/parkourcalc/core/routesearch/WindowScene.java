package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class WindowScene {

    static final double HALF_WIDTH = 0.3F;
    static final double BODY = 1.8F;
    private static final int SUPPORT_REACH = 3;
    private static final int SUPPORT_CELLS = 2 * SUPPORT_REACH + 1;
    private static final int LADDER_SPREAD = 5;
    private static final int MARGIN = 10;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final double FAR = 1.0e9;
    private static final double CENTER_PULL = 1.0e-3;
    private static final double CLIMB_MOTION = 0.1;
    private static final double CLIMB_SPEED = (0.2 - 0.08) * 0.98;
    private static final int MEDIUM_BLOCKS = BlockKind.LADDER | BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB;

    private enum Rungs { NONE, OWN, WIDE }

    interface Timeline {
        FastWorld at(int tick);
    }

    final FastWorld real;
    final FastWorld empty;
    private final Timeline timeline;
    final WindowShuts shuts;
    private final PlanTimed timed;
    private final Map<List<Object>, FastWorld[]> planes = new HashMap<List<Object>, FastWorld[]>();
    private final Map<Spot, WindowContact> contacts = new HashMap<Spot, WindowContact>();
    private final Map<List<Object>, FastWorld> roofs = new HashMap<List<Object>, FastWorld>();
    private final Map<List<Object>, WindowContact.Ceiling> ceilings = new HashMap<List<Object>, WindowContact.Ceiling>();
    private final Map<FastWorld, FastWorld> stills = new IdentityHashMap<FastWorld, FastWorld>();
    private final Map<List<Object>, FastWorld> rungs = new HashMap<List<Object>, FastWorld>();
    private final int minX, minY, minZ, maxX, maxY, maxZ;

    WindowScene(Timeline timeline, FastPlayer[] trace) {
        this(timeline, trace, null);
    }

    WindowScene(Timeline timeline, FastPlayer[] trace, PlanTimed timed) {
        this.timeline = timeline;
        this.timed = timed;
        double x0 = FAR, y0 = FAR, z0 = FAR, x1 = -FAR, y1 = -FAR, z1 = -FAR;
        for (FastPlayer p : trace) {
            x0 = Math.min(x0, p.posX);
            y0 = Math.min(y0, p.posY);
            z0 = Math.min(z0, p.posZ);
            x1 = Math.max(x1, p.posX);
            y1 = Math.max(y1, p.posY);
            z1 = Math.max(z1, p.posZ);
        }
        minX = floor(x0) - MARGIN;
        minY = floor(y0) - MARGIN;
        minZ = floor(z0) - MARGIN;
        maxX = floor(x1) + MARGIN;
        maxY = floor(y1) + MARGIN;
        maxZ = floor(z1) + MARGIN;
        empty = blank();
        real = blank();
        shuts = WindowShuts.of(timeline, timed == null ? null : timed.loose, new int[]{minX, minY, minZ}, new int[]{maxX, maxY, maxZ});
        FastWorld world = timed == null ? at(0) : timed.loose;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    BlockKind kind = world.at(x, y, z);
                    if (!kind.has(BlockKind.AIR)) {
                        real.set(x, y, z, kind);
                    }
                }
            }
        }
    }

    FastWorld at(int tick) {
        return timeline.at(Math.max(0, tick));
    }

    static int floor(double v) {
        return (int) Math.floor(v);
    }

    static double distance(double[] rect, double x, double z) {
        double dx = Math.max(0.0, Math.max(rect[0] - x, x - rect[1]));
        double dz = Math.max(0.0, Math.max(rect[2] - z, z - rect[3]));
        return Far.of(dx, dz) + CENTER_PULL * Far.of(x - (rect[0] + rect[1]) / 2.0, z - (rect[2] + rect[3]) / 2.0);
    }

    WindowPlan read(FastPlayer[] states, int[] keys) {
        WindowPlan plan = new WindowPlan(states[0].onGround);
        WindowContact current = null;
        if (plan.startsOnGround) {
            current = contact(states[0].posX, states[0].posY, states[0].posZ, 0);
            plan.contacts.add(current);
        }
        int bumped = -1;
        int airborne = 0;
        for (int i = 0; i < keys.length; i++) {
            FastPlayer a = states[i];
            FastPlayer b = states[i + 1];
            if (!b.onGround && b.collidedVertically && b.posY > a.posY) {
                bumped = i;
            }
            if (a.onGround) {
                current.ground++;
                airborne = i;
                if (b.onGround) {
                    if (Math.abs(b.posY - a.posY) > SAME_HEIGHT) {
                        current.exit = WindowContact.Exit.STEP;
                        current = contact(b.posX, b.posY, b.posZ, i);
                        plan.contacts.add(current);
                    }
                } else if (takeOff(current, a, b, keys[i])) {
                    bumped = -1;
                }
            } else if (b.onGround) {
                current = landing(a, b, i);
                if (current.supported()) {
                    if (b.posY > a.posY + SAME_HEIGHT && a.medium == 0) {
                        double top = topBelow(a, i);
                        current.lower = top < -FAR / 2.0 ? null : contact(a.posX, top, a.posZ, i);
                        if (current.lower == null || !current.lower.supported()) {
                            plan.gap += " step up at " + i;
                        }
                    }
                    if (bumped >= 0) {
                        current.ceiling = ceiling(states[bumped + 1].posY, states[bumped].posX, states[bumped].posZ, bumped);
                    }
                    current.ladder = ladder(current, states, keys, airborne, i + 1);
                    if (current.ladder != null) {
                        current.ceiling = null;
                    }
                }
                bumped = -1;
                plan.contacts.add(current);
            }
        }
        if (!states[keys.length].onGround) {
            WindowContact grab = new WindowContact(states[keys.length].posX, states[keys.length].posY, states[keys.length].posZ);
            grab.endsAtGrab = holds(states[keys.length]);
            grab.ladder = grab.endsAtGrab ? ladder(grab, states, keys, airborne, keys.length) : null;
            if (grab.ladder == null) {
                plan.gap += " ends in the air";
            } else {
                plan.contacts.add(grab);
            }
        }
        for (WindowContact c : plan.contacts) {
            if (!c.supported()) {
                plan.gap += " no support at " + c.height;
            }
        }
        return plan;
    }

    private boolean takeOff(WindowContact contact, FastPlayer before, FastPlayer after, int keys) {
        boolean jumps = (keys & FastMovement.JUMP) != 0;
        boolean bumps = jumps && after.motionY < 0.0 && before.motionY <= 0.0 && after.posY > before.posY - 1.0e-9;
        if (bumps) {
            contact.bumpHeight = after.posY;
            contact.bumpMotion = after.motionY;
        }
        contact.exit = bumps || jumps && after.posY > before.posY ? WindowContact.Exit.JUMP : WindowContact.Exit.WALK;
        return bumps;
    }

    private WindowContact landing(FastPlayer before, FastPlayer after, int tick) {
        boolean bounces = after.motionY > PlanReach.BOUNCE;
        WindowContact c = contact(before.posX, after.posY, before.posZ, tick, bounces);
        return c.supported() ? c : contact(after.posX, after.posY, after.posZ, tick, bounces);
    }

    private WindowContact contact(double x, double height, double z, int tick) {
        return contact(x, height, z, tick, false);
    }

    private WindowContact contact(double x, double height, double z, int tick, boolean bounces) {
        return contact(x, height, z, at(tick), bounces);
    }

    private WindowContact contact(double x, double height, double z, FastWorld world, boolean bounces) {
        return contact(x, height, z, world, bounces, Float.NaN);
    }

    private WindowContact contact(double x, double height, double z, FastWorld world, boolean bounces, float grip) {
        WindowContact c = new WindowContact(x, height, z);
        double best = FAR;
        int top = floor(height - SAME_HEIGHT);
        for (int by = top; by >= top - 1; by--) {
            for (int bx = floor(x) - SUPPORT_REACH; bx <= floor(x) + SUPPORT_REACH; bx++) {
                for (int bz = floor(z) - SUPPORT_REACH; bz <= floor(z) + SUPPORT_REACH; bz++) {
                    BlockKind kind = world.at(bx, by, bz);
                    for (int q = 0; q < kind.boxCount; q++) {
                        if (Math.abs(by + kind.boxes[q * 6 + 4] - height) > SAME_HEIGHT) {
                            continue;
                        }
                        double[] rect = grown(kind.boxes, q * 6, bx, bz);
                        c.rects.add(rect);
                        double d = distance(rect, x, z);
                        if (bounces && !PlanGrip.around(world, bx, by, height, bz).contains(PlanGrip.SLIME)) {
                            continue;
                        }
                        float under = PlanGrip.under(world, bx, height, bz);
                        if (d < best && (Float.isNaN(grip) || grip == under || PlanGrip.around(world, bx, by, height, bz).contains(grip))) {
                            best = d;
                            c.slip = !Float.isNaN(grip) ? grip : bounces ? PlanGrip.SLIME : under;
                            c.kind = PlanGrip.still(kind, c.slip);
                            c.cell = by;
                        }
                    }
                }
            }
        }
        for (int cell = 0; bounces && c.kind != null && cell < SUPPORT_CELLS * SUPPORT_CELLS; cell++) {
            int bx = floor(x) - SUPPORT_REACH + cell % SUPPORT_CELLS;
            int bz = floor(z) - SUPPORT_REACH + cell / SUPPORT_CELLS;
            if (PlanGrip.springsAt(world, bx, height, bz)) {
                c.bounces.add(new double[]{bx, bx + 1.0, bz, bz + 1.0});
            }
        }
        if (c.kind != null) {
            c.foreign = PlanGrip.foreign(world, x, height, z, c.slip);
            FastWorld[] shared = planes.computeIfAbsent(Arrays.<Object>asList(c.kind, height, c.slip), k -> planes(c));
            c.plane = shared[0];
            c.planeInReal = shared[1];
            c.planeOverReal = shared[2];
            c.open = shared[3];
        }
        return c;
    }

    private FastWorld[] planes(WindowContact c) {
        FastWorld plane = plane(c);
        return new FastWorld[]{plane, merged(real, plane, c.cell), carried(plane, c),
                c.slippery() ? slipperyAir(c.slip, PlanGrip.cell(c.height)) : empty};
    }

    synchronized WindowContact contactAt(double x, double height, double z, boolean bounces, float grip) {
        Spot key = new Spot(floor(x), height, floor(z), bounces, grip);
        WindowContact known = contacts.get(key);
        if (known == null) {
            known = widest(x, height, z, bounces, grip);
            contacts.put(key, known);
        }
        return known.copy();
    }

    private WindowContact widest(double x, double height, double z, boolean bounces, float grip) {
        WindowContact out = contact(x, height, z, at(0), bounces, grip);
        for (FastWorld version : timed == null ? Collections.<FastWorld>emptyList() : timed.versions()) {
            WindowContact other = contact(x, height, z, version, bounces, grip);
            out = other.kind != null && (out.kind == null || room(other.rects) > room(out.rects)) ? other : out;
        }
        return out;
    }

    private static double room(List<double[]> rects) {
        double out = 0.0;
        for (double[] r : rects) {
            out += (r[1] - r[0]) * (r[3] - r[2]);
        }
        return out;
    }

    private WindowContact.Ceiling lid(double feet, double x, double z) {
        WindowContact.Ceiling out = ceiling(feet, x, z, at(0));
        for (FastWorld version : timed == null ? Collections.<FastWorld>emptyList() : timed.versions()) {
            WindowContact.Ceiling other = ceiling(feet, x, z, version);
            out = other.rects.size() > out.rects.size() ? other : out;
        }
        return out;
    }

    synchronized FastWorld roofed(WindowContact.Ceiling ceiling, WindowContact from) {
        int under = PlanGrip.cell(from.height);
        return roofs.computeIfAbsent(Arrays.<Object>asList(ceiling.phantom, from.slip, under), k -> merged(ceiling.phantom, slipperyAir(from.slip, under), under));
    }

    synchronized WindowContact.Ceiling ceilingAt(double feet, double x, double z) {
        List<Object> key = Arrays.<Object>asList(floor(x), feet, floor(z));
        return ceilings.computeIfAbsent(key, k -> lid(feet, x, z));
    }

    static double[] grown(double[] boxes, int o, int x, int z) {
        return new double[]{x + boxes[o] - HALF_WIDTH, x + boxes[o + 3] + HALF_WIDTH,
                z + boxes[o + 2] - HALF_WIDTH, z + boxes[o + 5] + HALF_WIDTH};
    }

    private WindowContact.Ceiling ceiling(double feet, double x, double z, int tick) {
        return ceiling(feet, x, z, at(tick));
    }

    private WindowContact.Ceiling ceiling(double feet, double x, double z, FastWorld world) {
        double head = feet + BODY;
        int cell = floor(head + SAME_HEIGHT);
        List<double[]> rects = new ArrayList<double[]>();
        for (int bx = floor(x) - SUPPORT_REACH; bx <= floor(x) + SUPPORT_REACH; bx++) {
            for (int bz = floor(z) - SUPPORT_REACH; bz <= floor(z) + SUPPORT_REACH; bz++) {
                BlockKind kind = world.at(bx, cell, bz);
                for (int q = 0; q < kind.boxCount; q++) {
                    if (Math.abs(cell + kind.boxes[q * 6 + 1] - head) <= SAME_HEIGHT) {
                        rects.add(grown(kind.boxes, q * 6, bx, bz));
                    }
                }
            }
        }
        double low = head - cell;
        if (Math.abs(low) < SAME_HEIGHT) {
            low = 0.0;
        }
        BlockKind lid = new BlockKind("minecraft:stone", 0, BlockKind.SOLID | BlockKind.BLOCKS_MOVEMENT, 0.6F,
                new double[]{0, low, 0, 1, low + 0.1, 1});
        FastWorld phantom = layer(lid, cell);
        return new WindowContact.Ceiling(feet, rects, phantom, merged(real, phantom, cell));
    }

    private WindowContact.Ladder ladder(WindowContact contact, FastPlayer[] states, int[] keys, int from, int to) {
        int entry = -1;
        for (int i = from; i < to && entry < 0; i++) {
            if ((states[i + 1].medium & Movement189.MEDIUM_LADDER) != 0) {
                entry = i;
            }
        }
        if (entry < 0) {
            return null;
        }
        int x = floor(states[entry].posX);
        int y = floor(states[entry].posY);
        int z = floor(states[entry].posZ);
        FastWorld world = at(entry);
        BlockKind kind = world.at(x, y, z);
        if (!kind.has(BlockKind.LADDER) || kind.boxCount == 0) {
            return null;
        }
        double[] b = kind.boxes;
        int nx = 0;
        int nz = 0;
        if (b[3] - b[0] < 0.5) {
            nx = b[0] > 0.5 ? 1 : -1;
        } else {
            nz = b[2] > 0.5 ? 1 : -1;
        }
        int grab = -1;
        for (int i = Math.max(1, entry); i <= to && grab < 0; i++) {
            if (states[i].collidedHorizontally && states[i].motionY > CLIMB_MOTION) {
                grab = i;
            }
        }
        double wall = nx != 0 ? (nx > 0 ? x + b[0] - HALF_WIDTH : x + b[3] + HALF_WIDTH)
                : (nz > 0 ? z + b[2] - HALF_WIDTH : z + b[5] + HALF_WIDTH);
        if (grab >= 0) {
            FastPlayer held = states[grab];
            FastPlayer before = states[grab - 1];
            int hitX = held.motionX == 0.0 ? (int) Math.signum(before.motionX) : 0;
            int hitZ = held.motionZ == 0.0 && hitX == 0 ? (int) Math.signum(before.motionZ) : 0;
            if (hitX != 0 || hitZ != 0) {
                nx = hitX;
                nz = hitZ;
            }
            wall = nx != 0 ? held.posX : held.posZ;
        }
        return ladder(contact, new Rung(world, x, y, z, nx, nz, wall), states[from].onGround ? entry - from - 1 : entry - from,
                sneaks(states, keys, entry, to), new HashMap<List<Object>, FastWorld>());
    }

    private static final class Spot {
        final int x;
        final int z;
        final double height;
        final boolean bounces;
        final float grip;

        Spot(int x, double height, int z, boolean bounces, float grip) {
            this.x = x;
            this.z = z;
            this.height = height;
            this.bounces = bounces;
            this.grip = grip;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * (31 * x + z) + Double.hashCode(height)) + Float.hashCode(grip)) + (bounces ? 1 : 0);
        }

        @Override
        public boolean equals(Object o) {
            Spot s = o instanceof Spot ? (Spot) o : null;
            return s != null && s.x == x && s.z == z && s.bounces == bounces && Double.compare(s.height, height) == 0 && Float.compare(s.grip, grip) == 0;
        }
    }

    static final class Rung {
        final FastWorld world;
        final int x;
        final int y;
        final int z;
        final int normalX;
        final int normalZ;
        final double wall;

        Rung(FastWorld world, int x, int y, int z, int normalX, int normalZ, double wall) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.normalX = normalX;
            this.normalZ = normalZ;
            this.wall = wall;
        }
    }

    synchronized WindowContact.Ladder bareLadder(PlanLadder l, int entry, boolean[] presses) {
        WindowContact.Ladder out = new WindowContact.Ladder(l.normalX, l.normalZ, l.wall, l.column(), null, null, null, null, entry, presses);
        out.bare = rungs(l);
        return out;
    }

    synchronized FastWorld still(FastWorld world) {
        return stills.computeIfAbsent(world, k -> {
            FastWorld out = k.copy();
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        BlockKind kind = k.at(x, y, z);
                        if (kind.has(BlockKind.LADDER)) {
                            out.set(x, y, z, new BlockKind(kind.id, kind.meta, kind.flags & ~BlockKind.LADDER, kind.slipperiness, kind.boxes));
                        }
                    }
                }
            }
            return out;
        });
    }

    synchronized FastWorld rungs(PlanLadder l) {
        return rungs.computeIfAbsent(Arrays.<Object>asList(l.x, l.z, l.low, l.high, l.wet()), k -> bareRungs(l));
    }

    synchronized FastWorld drained(PlanPool pool) {
        return rungs.computeIfAbsent(Arrays.<Object>asList(pool, false), k -> poured(pool, 0, BlockKind.EMPTY));
    }

    synchronized FastWorld flooded(PlanPool pool) {
        return rungs.computeIfAbsent(Arrays.<Object>asList(pool, true), k -> poured(pool, LADDER_SPREAD, real.at(pool.west, pool.low, pool.north)));
    }

    synchronized FastWorld filled(PlanPool pool) {
        return rungs.computeIfAbsent(Arrays.<Object>asList(pool, "filled"), k -> {
            FastWorld out = empty.copy();
            BlockKind own = real.at(pool.west, pool.low, pool.north);
            for (int y = pool.low; y <= pool.high; y++) {
                for (int x = pool.west - LADDER_SPREAD; x <= pool.east + LADDER_SPREAD; x++) {
                    for (int z = pool.north - LADDER_SPREAD; z <= pool.south + LADDER_SPREAD; z++) {
                        out.set(x, y, z, own);
                    }
                }
            }
            return out;
        });
    }

    private FastWorld poured(PlanPool pool, int spread, BlockKind kind) {
        FastWorld out = real.copy();
        for (int y = pool.low; y <= pool.high; y++) {
            for (int x = pool.west - spread; x <= pool.east + spread; x++) {
                for (int z = pool.north - spread; z <= pool.south + spread; z++) {
                    if (out.at(x, y, z).boxCount == 0) {
                        out.set(x, y, z, kind);
                    }
                }
            }
        }
        return out;
    }

    private FastWorld bareRungs(PlanLadder l) {
        FastWorld out = empty.copy();
        for (int y = l.floored() ? l.low - 1 : l.low; y <= l.high; y++) {
            BlockKind own = real.at(l.x, y, l.z);
            BlockKind bare = y < l.low ? own : new BlockKind(own.id, own.meta, own.flags, own.slipperiness, new double[0]);
            for (int x = l.x - LADDER_SPREAD; x <= l.x + LADDER_SPREAD; x++) {
                for (int z = l.z - LADDER_SPREAD; z <= l.z + LADDER_SPREAD; z++) {
                    out.set(x, y, z, bare);
                }
            }
        }
        return out;
    }

    private WindowContact.Ladder ladder(WindowContact contact, Rung r, int entry, boolean[] sneaks, Map<List<Object>, FastWorld> known) {
        double[] cell = {r.x, r.x + 1, r.z, r.z + 1};
        FastWorld approach = widened(r, Rungs.NONE, known);
        FastWorld threshold = widened(r, Rungs.OWN, known);
        FastWorld rising = widened(r, Rungs.WIDE, known);
        WindowContact.Ladder out = new WindowContact.Ladder(r.normalX, r.normalZ, r.wall, cell, approach, threshold, rising,
                onto(contact, r, Rungs.WIDE, rising, known), entry, sneaks);
        double[] lane = r.normalX != 0 ? new double[]{-FAR, FAR, r.z, r.z + 1} : new double[]{r.x, r.x + 1, -FAR, FAR};
        out.freeEntry = new WindowContact.Ladder(r.normalX, r.normalZ, r.wall, lane, threshold, threshold, threshold,
                onto(contact, r, Rungs.OWN, threshold, known), 0, new boolean[0]);
        return out;
    }

    private FastWorld onto(WindowContact contact, Rung r, Rungs rungs, FastWorld ladder, Map<List<Object>, FastWorld> known) {
        return known.computeIfAbsent(Arrays.<Object>asList(r.x, r.y, r.z, r.normalX, r.normalZ, rungs, contact.kind, contact.height),
                k -> onto(contact, ladder));
    }

    private FastWorld widened(Rung r, Rungs rungs, Map<List<Object>, FastWorld> known) {
        return known.computeIfAbsent(Arrays.<Object>asList(r.x, r.y, r.z, r.normalX, r.normalZ, rungs),
                k -> widened(r.world, r.x, r.y, r.z, r.normalX, r.normalZ, rungs));
    }

    private FastWorld onto(WindowContact contact, FastWorld ladder) {
        return contact.plane == null ? ladder : merged(ladder, contact.plane, contact.cell);
    }

    static boolean holds(FastPlayer p) {
        return p.collidedHorizontally && Math.abs(p.motionY - CLIMB_SPEED) < 1.0e-6;
    }

    static boolean kicked(FastPlayer p) {
        return p.collidedHorizontally && p.motionY == PlanPool.KICK;
    }

    private static boolean[] sneaks(FastPlayer[] states, int[] keys, int entry, int to) {
        int end = entry;
        while (end < to && !holds(states[end])) {
            end++;
        }
        boolean[] out = new boolean[end - entry];
        for (int i = entry; i < end; i++) {
            out[i - entry] = (keys[i] & FastMovement.SNEAK) != 0;
        }
        return out;
    }

    private FastWorld widened(FastWorld world, int x, int y, int z, int nx, int nz, Rungs rungs) {
        int low = y;
        int high = y;
        while (world.at(x, low - 1, z).has(BlockKind.LADDER)) {
            low--;
        }
        while (world.at(x, high + 1, z).has(BlockKind.LADDER)) {
            high++;
        }
        FastWorld out = real.copy();
        BlockKind own = world.at(x, y, z);
        BlockKind bare = new BlockKind(own.id, own.meta, own.flags, own.slipperiness, new double[0]);
        BlockKind smooth = new BlockKind(own.id, own.meta, own.flags & ~BlockKind.LADDER, own.slipperiness, own.boxes);
        boolean flat = own.boxCount > 0 && (nx != 0 ? own.boxes[3] - own.boxes[0] < 0.5 : own.boxes[5] - own.boxes[2] < 0.5);
        int sideX = nx != 0 ? 0 : 1;
        int sideZ = nx != 0 ? 1 : 0;
        for (int by = low - 1; by <= high + 1; by++) {
            BlockKind behind = world.at(x + nx, by, z + nz);
            boolean rung = by >= low && by <= high;
            for (int d = -LADDER_SPREAD; d <= LADDER_SPREAD; d++) {
                if (d != 0) {
                    out.set(x + nx + d * sideX, by, z + nz + d * sideZ, behind);
                }
                for (int away = 0; rung && rungs == Rungs.WIDE && away <= LADDER_SPREAD; away++) {
                    int cx = x + d * sideX - away * nx;
                    int cz = z + d * sideZ - away * nz;
                    if ((d != 0 || away != 0) && out.at(cx, by, cz).boxCount == 0) {
                        out.set(cx, by, cz, away == 0 && flat ? own : bare);
                    }
                }
            }
            if (rung && rungs == Rungs.NONE) {
                out.set(x, by, z, smooth);
            }
        }
        return out;
    }

    private double topBelow(FastPlayer p, int tick) {
        double best = -FAR;
        FastWorld world = at(tick);
        for (int by = floor(p.posY) - 2; by <= floor(p.posY); by++) {
            for (int bx = floor(p.posX - HALF_WIDTH); bx <= floor(p.posX + HALF_WIDTH); bx++) {
                for (int bz = floor(p.posZ - HALF_WIDTH); bz <= floor(p.posZ + HALF_WIDTH); bz++) {
                    BlockKind kind = world.at(bx, by, bz);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] rect = grown(kind.boxes, q * 6, bx, bz);
                        double top = by + kind.boxes[q * 6 + 4];
                        if (p.posX > rect[0] && p.posX < rect[1] && p.posZ > rect[2] && p.posZ < rect[3] && top <= p.posY + 1.0e-9) {
                            best = Math.max(best, top);
                        }
                    }
                }
            }
        }
        return best;
    }

    private FastWorld blank() {
        return new FastWorld(minX, minY, minZ, maxX, maxY, maxZ).play(at(0).rules());
    }

    private FastWorld layer(BlockKind kind, int cell) {
        FastWorld out = blank();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                out.set(x, cell, z, kind);
            }
        }
        return out;
    }

    private FastWorld plane(WindowContact c) {
        double top = c.height - c.cell;
        FastWorld out = layer(new BlockKind(c.kind.id, c.kind.meta, c.kind.flags & ~MEDIUM_BLOCKS, c.slip,
                new double[]{0, Math.min(0.0, top - 0.1), 0, 1, top, 1}), c.cell);
        if (c.kind.has(BlockKind.SOUL_SAND)) {
            slowOnlyOnSoulSand(out, c.cell);
        }
        int under = PlanGrip.cell(c.height);
        return c.slippery() && under != c.cell ? merged(out, slipperyAir(c.slip, under), under) : out;
    }

    private void slowOnlyOnSoulSand(FastWorld plane, int cell) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockKind there = plane.at(x, cell, z);
                if (!real.at(x, cell, z).has(BlockKind.SOUL_SAND)) {
                    plane.set(x, cell, z, new BlockKind(there.id, there.meta, there.flags & ~BlockKind.SOUL_SAND, there.slipperiness, there.boxes));
                }
            }
        }
    }

    private FastWorld slipperyAir(float slipperiness, int cell) {
        return layer(new BlockKind("minecraft:air", 1, slipperiness == PlanGrip.SLIME ? BlockKind.SLIME : 0, slipperiness, new double[0]), cell);
    }

    private FastWorld carried(FastWorld plane, WindowContact c) {
        FastWorld out = real.copy();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockKind there = out.at(x, c.cell, z);
                boolean lower = true;
                for (int q = 0; q < there.boxCount; q++) {
                    lower &= c.cell + there.boxes[q * 6 + 4] <= c.height + SAME_HEIGHT;
                }
                if (lower) {
                    out.set(x, c.cell, z, plane.at(x, c.cell, z));
                }
            }
        }
        return out;
    }

    private FastWorld merged(FastWorld base, FastWorld layer, int cell) {
        FastWorld out = base.copy();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (out.at(x, cell, z).boxCount == 0) {
                    out.set(x, cell, z, layer.at(x, cell, z));
                }
            }
        }
        return out;
    }
}
