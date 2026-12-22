package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.IdentityHashMap;
import java.util.Map;

final class PlanWholeWorlds {

    static final boolean APART = !"false".equals(System.getProperty("pkc.whole.apart"));
    private static final int SPREAD = 3;
    private static final int BODY = 3;
    private static final double INSIDE = 1.0e-3;

    boolean flights;
    private final WindowScene scene;
    private final Map<PlanLadder, Map<PlanLadder, FastWorld>> walls = new IdentityHashMap<PlanLadder, Map<PlanLadder, FastWorld>>();
    private final Map<PlanLadder, FastWorld> rungs = new IdentityHashMap<PlanLadder, FastWorld>();
    private final Map<PlanLadder, FastWorld> pools = new IdentityHashMap<PlanLadder, FastWorld>();

    PlanWholeWorlds(WindowScene scene) {
        this.scene = scene;
    }

    FastWorld at(WindowContact contact, int tick) {
        if (contact.kicked != null) {
            return tick < contact.release ? flights ? water(contact.kicked) : beside(contact.kicked) : !contact.endsAtGrab || tick < contact.ladder.since ? scene.empty : contact.ladder.wet() ? water(contact.ladder.plan) : scene.rungs(contact.ladder.plan);
        }
        return tick < contact.release ? wall(contact.grip, contact.beside) : rungs(contact.grip);
    }

    boolean covers(WindowContact contact) {
        return contact.climbedTo && contact.grip != null && !contact.endsAtGrab || swims(contact);
    }

    static boolean swims(WindowContact contact) {
        return contact.climbedTo && contact.kicked != null;
    }

    private FastWorld water(PlanLadder l) {
        FastWorld known = rungs.get(l);
        if (known == null) {
            known = scene.empty.copy();
            double[] pool = l.column();
            for (int y = l.low; y <= l.high; y++) {
                for (int x = WindowScene.floor(pool[0]) - SPREAD; x <= WindowScene.floor(pool[1]) + SPREAD; x++) {
                    for (int z = WindowScene.floor(pool[2]) - SPREAD; z <= WindowScene.floor(pool[3]) + SPREAD; z++) {
                        known.set(x, y, z, bare(scene.real.at(l.x, y, l.z)));
                    }
                }
            }
            rungs.put(l, known);
        }
        return known;
    }

    private FastWorld beside(PlanLadder l) {
        FastWorld known = pools.get(l);
        if (known == null) {
            known = water(l).copy();
            boolean alongX = l.normalX == 0;
            double[] whole = l.whole();
            int face = WindowScene.floor(l.wall + (l.normalX + l.normalZ) * (WindowScene.HALF_WIDTH + INSIDE));
            for (int y = WindowScene.floor(l.bottom + INSIDE); y < l.top - INSIDE; y++) {
                for (int i = WindowScene.floor(whole[0]); i <= WindowScene.floor(whole[1]); i++) {
                    int x = alongX ? i : face;
                    int z = alongX ? face : i;
                    if (scene.real.at(x, y, z).boxCount > 0) {
                        known.set(x, y, z, scene.real.at(x, y, z));
                    }
                }
            }
            pools.put(l, known);
        }
        return known;
    }

    boolean flies(WindowContact contact) {
        return flights && contact.climbedTo && contact.grip != null && contact.endsAtGrab && !contact.ladder.wet();
    }

    FastWorld flight(WindowContact contact, int tick) {
        return tick <= contact.release ? at(contact, tick) : tick >= contact.ladder.since ? scene.rungs(contact.ladder.plan) : scene.empty;
    }

    boolean waits(WindowContact contact, int tick) {
        return APART && contact.climbedTo && contact.grip != null && tick < contact.release;
    }

    private FastWorld wall(PlanLadder l, PlanLadder beside) {
        Map<PlanLadder, FastWorld> pairs = walls.get(l);
        if (pairs == null) {
            pairs = new IdentityHashMap<PlanLadder, FastWorld>();
            walls.put(l, pairs);
        }
        FastWorld known = pairs.get(beside);
        if (known == null) {
            known = beside == null ? along(l) : corner(l, beside);
            pairs.put(beside, known);
        }
        return known;
    }

    private FastWorld along(PlanLadder l) {
        FastWorld out = scene.empty.copy();
        for (int y = l.low - BODY; y <= l.high + BODY; y++) {
            for (int away = -SPREAD; away <= SPREAD; away++) {
                int x = l.x + (l.normalX == 0 ? away : 0);
                int z = l.z + (l.normalZ == 0 ? away : 0);
                out.set(x, y, z, scene.real.at(l.x, y, l.z));
                out.set(x + l.normalX, y, z + l.normalZ, scene.real.at(l.x + l.normalX, y, l.z + l.normalZ));
            }
        }
        return out;
    }

    private FastWorld corner(PlanLadder l, PlanLadder beside) {
        FastWorld out = scene.empty.copy();
        for (int y = l.low - BODY; y <= l.high + BODY; y++) {
            BlockKind own = scene.real.at(l.x, y, l.z);
            boolean thinX = own.boxCount > 0 && own.boxes[3] - own.boxes[0] < own.boxes[5] - own.boxes[2];
            for (int i = 0; i <= SPREAD; i++) {
                for (int j = 0; j <= SPREAD; j++) {
                    int x = l.x - i * beside.normalX - j * l.normalX;
                    int z = l.z - i * beside.normalZ - j * l.normalZ;
                    boolean same = thinX ? x == l.x : z == l.z;
                    out.set(x, y, z, same ? own : bare(own));
                    if (j == 0) {
                        out.set(x + l.normalX, y, z + l.normalZ, scene.real.at(l.x + l.normalX, y, l.z + l.normalZ));
                    }
                    if (i == 0) {
                        out.set(x + beside.normalX, y, z + beside.normalZ, scene.real.at(l.x + beside.normalX, y, l.z + beside.normalZ));
                    }
                }
            }
        }
        return out;
    }

    private static BlockKind bare(BlockKind own) {
        return new BlockKind(own.id, own.meta, own.flags, own.slipperiness, new double[0]);
    }

    private FastWorld rungs(PlanLadder l) {
        FastWorld known = rungs.get(l);
        if (known == null) {
            known = scene.empty.copy();
            for (int y = l.low; y <= l.high; y++) {
                known.set(l.x, y, l.z, bare(scene.real.at(l.x, y, l.z)));
            }
            rungs.put(l, known);
        }
        return known;
    }
}
