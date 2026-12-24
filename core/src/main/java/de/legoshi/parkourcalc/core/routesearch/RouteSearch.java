package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.InputRow.Key;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RouteSearch {

    public interface Patches {
        Patches NONE = new Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return Collections.emptyList();
            }
        };

        List<BlockPatch> at(int row);
    }

    private static final Set<Key> CLIMB = RouteAction.combo(Key.W);
    private static final Set<Key> CREEP = RouteAction.combo(Key.W, Key.SNEAK);
    private static final Set<Key> CREEP_LEFT = RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK);
    private static final Set<Key> CREEP_RIGHT = RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK);
    private static final Set<Key> RUN = RouteAction.combo(Key.W, Key.SPRINT);
    private static final Set<Key> LEAP = RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP);

    private final Simulator sim;
    private final RouteGoal goal;
    private final RouteSearchConfig config;
    private final List<RouteAction> actions;
    private final java.util.ArrayDeque<List<Node>> held = new java.util.ArrayDeque<List<Node>>();
    private boolean lazyProbes;
    private final double cellScale;
    private final double horizontalScale;
    private final double verticalScale;
    private final boolean novelSlotsWanted;
    private final List<Expander> expanders = new ArrayList<Expander>();
    private final InputRow template;
    private final int startRow;
    private final Patches patches;
    private final CellShards visited = new CellShards();
    private final List<RouteProbe> referenceProbes = new ArrayList<RouteProbe>();
    private final List<Double> referenceTurn = new ArrayList<Double>();

    private List<Node> layer = new ArrayList<Node>();
    private final RouteBeamRoom<Chunk> room = RouteBeamRoom.ofRun(CHUNK * 76);
    private final List<RouteAction> holds;

    public RouteSearch(Simulator sim, Checkpoint start, int startRow, InputRow template,
                       RouteGoal goal, RouteSearchConfig config, Patches patches) {
        this.sim = sim;
        this.goal = goal;
        goal.region();
        this.config = config;
        this.actions = config.actions();
        this.holds = config.holdActions();
        indexCombos();
        this.template = template;
        this.startRow = startRow;
        this.patches = patches == null ? Patches.NONE : patches;
        config.keyCombos();
        int longest = Math.max(1, config.randomHoldMax);
        for (int h : config.holdTicks) longest = Math.max(longest, h);
        int plain = 1;
        for (int h : config.holdTicks) plain = Math.max(plain, h);
        int climb = 0;
        for (int c : config.ladderClimbTicks) climb = Math.max(climb, c);
        int entryHold = 0;
        for (int h : config.ladderEntryHolds) entryHold = Math.max(entryHold, h);
        Math.max(Math.max(longest, config.ladderEntryTicks + entryHold), config.ladderApproachTicks + climb);
        expanders.add(new Expander(sim));
        sim.restoreCheckpoint(start);
        RouteProbe probe = RouteProbe.read(sim);
        Node root = new Node(start, null, null, 0f, 0.0, probe, 0L, 1);
        if (config.reference != null && !config.reference.isEmpty()) {
            traceReference(start, config.reference);
        }
        this.cellScale = exactScale(config.cellSize);
        this.horizontalScale = exactScale(config.horizontalVelocityCell);
        this.verticalScale = exactScale(config.verticalVelocityCell);
        this.novelSlotsWanted = (int) Math.round(config.beamWidth * config.noveltyShare) > 0;
        this.lazyProbes = referenceProbes.isEmpty()
                && (int) Math.round(config.beamWidth * config.noveltyShare) <= 0;
        if (goal.reached(probe)) {
        } else {
            layer.add(root);
            held.addLast(layer);
            visited.add(cellOf(probe));
        }
    }

    private final Map<RouteAction, Integer> comboOf = new java.util.IdentityHashMap<RouteAction, Integer>();
    private int[] actionCombo;
    private double[] comboHeading;

    private void indexCombos() {
        actionCombo = new int[actions.size()];
        comboHeading = new double[64];
        Map<Set<Key>, Integer> known = new HashMap<Set<Key>, Integer>();
        for (int i = 0; i < actions.size(); i++) {
            RouteAction a = actions.get(i);
            Integer c = known.get(a.keys());
            if (c == null) {
                c = known.size();
                known.put(a.keys(), c);
                double forward = (a.keys().contains(Key.W) ? 1 : 0) - (a.keys().contains(Key.S) ? 1 : 0);
                double strafe = (a.keys().contains(Key.D) ? 1 : 0) - (a.keys().contains(Key.A) ? 1 : 0);
                comboHeading[c] = forward == 0.0 && strafe == 0.0 ? Double.NaN : Angles.deg(StrictMath.atan2(strafe, forward));
            }
            actionCombo[i] = c;
            comboOf.put(a, c);
        }
    }



    private static final Medium[] MEDIUMS = Medium.values();



    private void traceReference(Checkpoint start, List<InputRow> rows) {
        sim.restoreCheckpoint(start);
        double turn = 0.0;
        try {
            for (int i = 0; i < rows.size(); i++) {
                InputRow r = rows.get(i);
                sim.setBlockPatches(patches.at(startRow + i));
                sim.applyInput(r);
                sim.tick();
                Float yaw = r.getYaw();
                if (yaw != null && !r.isYawLocked()) turn += Math.abs(yaw) * config.turnCostPerDegree;
                RouteProbe p = RouteProbe.read(sim);
                referenceProbes.add(p);
                referenceTurn.add(turn);
                if (goal.reached(p)) {
                    break;
                }
            }
        } finally {
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.restoreCheckpoint(start);
        }
    }


    private static final java.lang.management.ThreadMXBean LAP_CLOCK = java.lang.management.ManagementFactory.getThreadMXBean();


    private final class Expander {
        final FastSimulator fast;
        final boolean lean;
        final boolean screened;
        final InputRow scratch = new InputRow();
        private final boolean prune;
        private final int[] singleMasks;
        private final int[] holdMasks;

        Expander(Simulator sim) {
            this.fast = sim instanceof FastSimulator ? (FastSimulator) sim : null;
            this.lean = fast != null && goal.needsGround();
            this.screened = fast != null && !goal.needsGround();
            boolean rising = true;
            for (int k = 1; k < config.holdTicks.length; k++) {
                if (config.holdTicks[k] <= config.holdTicks[k - 1]) rising = false;
            }
            this.prune = fast != null && fast.model() instanceof Movement189;
            this.singleMasks = masksOf(actions);
            stillOf(actions, singleMasks);
            twinOf(actions, singleMasks);
            this.holdMasks = masksOf(holds);
            stillOf(holds, holdMasks);
            twinOf(holds, holdMasks);
            if (template != null) {
                scratch.copyEffectsFrom(template);
                scratch.setHotbarSlot(template.getHotbarSlot());
            }
        }

        private int[] masksOf(List<RouteAction> list) {
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) out[i] = mask(list.get(i).keys());
            return out;
        }

        private int[] stillOf(List<RouteAction> list, int[] masks) {
            int moving = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D;
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = -1;
                RouteAction a = list.get(i);
                if ((masks[i] & moving) != 0) continue;
                if (!a.facesGoal() && a.turn() == 0f) continue;
                for (int j = 0; j < i; j++) {
                    RouteAction b = list.get(j);
                    if (masks[j] == masks[i] && !b.facesGoal() && b.turn() == 0f) {
                        out[i] = j;
                        break;
                    }
                }
            }
            return out;
        }

        private int[] twinOf(List<RouteAction> list, int[] masks) {
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = -1;
                if ((masks[i] & FastMovement.JUMP) == 0) continue;
                RouteAction a = list.get(i);
                for (int j = 0; j < i; j++) {
                    RouteAction b = list.get(j);
                    if (masks[j] == (masks[i] & ~FastMovement.JUMP)
                            && Float.floatToIntBits(a.turn()) == Float.floatToIntBits(b.turn())) {
                        out[i] = j;
                        break;
                    }
                }
            }
            return out;
        }




        private int mask(Set<Key> keys) {
            int m = 0;
            if (keys.contains(Key.W)) m |= FastMovement.W;
            if (keys.contains(Key.S)) m |= FastMovement.S;
            if (keys.contains(Key.A)) m |= FastMovement.A;
            if (keys.contains(Key.D)) m |= FastMovement.D;
            if (keys.contains(Key.JUMP)) m |= FastMovement.JUMP;
            if (keys.contains(Key.SNEAK)) m |= FastMovement.SNEAK;
            if (keys.contains(Key.SPRINT)) m |= FastMovement.SPRINT;
            return m;
        }

    }


    private Cell cellOf(RouteProbe p) {
        Vec3dCore pos = p.position;
        Vec3dCore vel = p.velocity;
        int flags = (p.onGround ? 1 : 0) | (p.sprinting ? 2 : 0) | (p.sneaking ? 4 : 0) | (p.medium.ordinal() << 3);
        return new Cell(
                (int) cellIndex(pos.x, config.cellSize, cellScale),
                (int) cellIndex(pos.y, config.cellSize, cellScale),
                (int) cellIndex(pos.z, config.cellSize, cellScale),
                (int) cellIndex(vel.x, config.horizontalVelocityCell, horizontalScale),
                (int) cellIndex(vel.y, config.verticalVelocityCell, verticalScale),
                (int) cellIndex(vel.z, config.horizontalVelocityCell, horizontalScale),
                flags);
    }

    private static double cellIndex(double v, double size, double scale) {
        return scale != 0.0 ? Math.floor(v * scale) : Math.floor(v / size);
    }

    private static double exactScale(double size) {
        long bits = Double.doubleToLongBits(size);
        int exponent = (int) (bits >>> 52);
        if (bits <= 0L || (bits & 0x000FFFFFFFFFFFFFL) != 0L || exponent < 523 || exponent > 1523) return 0.0;
        return 1.0 / size;
    }

    private static final int CHUNK_BITS = 10;
    private static final int CHUNK = 1 << CHUNK_BITS;

    private static final class Chunk {

        Chunk(int rows) {
        }

    }

    private static int spreadBits(int h) {
        return h ^ (h >>> 16);
    }

    private static final class CellShards {
        static final int COUNT = 16;
        final CellSet[] sets = new CellSet[COUNT];

        CellShards() {
            for (int k = 0; k < COUNT; k++) sets[k] = new CellSet();
        }

        void add(Cell c) {
            sets[c.hash >>> 28].add(c);
        }
    }

    private static final class CellSet {
        private int[] data = new int[8 * 256];
        private long[] seen = new long[1 << 6];
        private int size;

        boolean contains(Cell c) {
            return contains(c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
        }

        boolean contains(int x, int y, int z, int vx, int vy, int vz, int flags, int hash) {
            long[] bits = seen;
            int bit = spreadBits(hash | 1) & ((bits.length << 6) - 1);
            if ((bits[bit >>> 6] & (1L << (bit & 63))) == 0L) return false;
            int[] d = data;
            int mask = (d.length >>> 3) - 1;
            int at = spreadBits(hash) & mask;
            while (true) {
                int o = at << 3;
                if (d[o + 7] == 0) return false;
                if (d[o] == x && d[o + 1] == y && d[o + 2] == z && d[o + 3] == vx && d[o + 4] == vy
                        && d[o + 5] == vz && d[o + 6] == flags) {
                    return true;
                }
                at = (at + 1) & mask;
            }
        }

        void add(Cell c) {
            if (contains(c)) return;
            if ((size + 1) * 2 > data.length >>> 3) grow();
            insert(data, c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
            size++;
            if (size * 16 > seen.length << 6) {
                seen = new long[seen.length * 2];
                int[] d = data;
                for (int o = 0; o < d.length; o += 8) {
                    if (d[o + 7] != 0) mark(d[o + 7]);
                }
            } else {
                mark(c.hash | 1);
            }
        }

        private void mark(int odd) {
            int bit = spreadBits(odd) & ((seen.length << 6) - 1);
            seen[bit >>> 6] |= 1L << (bit & 63);
        }

        private static void insert(int[] d, int x, int y, int z, int vx, int vy, int vz, int flags, int hash) {
            int mask = (d.length >>> 3) - 1;
            int at = spreadBits(hash) & mask;
            while (d[(at << 3) + 7] != 0) at = (at + 1) & mask;
            int o = at << 3;
            d[o] = x;
            d[o + 1] = y;
            d[o + 2] = z;
            d[o + 3] = vx;
            d[o + 4] = vy;
            d[o + 5] = vz;
            d[o + 6] = flags;
            d[o + 7] = hash | 1;
        }

        private void grow() {
            int[] old = data;
            int[] next = new int[old.length * 2];
            for (int o = 0; o < old.length; o += 8) {
                if (old[o + 7] == 0) continue;
                Cell c = new Cell(old[o], old[o + 1], old[o + 2], old[o + 3], old[o + 4], old[o + 5], old[o + 6]);
                insert(next, c.x, c.y, c.z, c.vx, c.vy, c.vz, c.flags, c.hash);
            }
            data = next;
        }
    }

    private static final class Node {

        Node(Checkpoint checkpoint, Node parent, RouteAction action, float yawDelta, double turnCost,
             RouteProbe probe, long seq, int hold) {
        }
    }

    private static final class Cell {
        final int x;
        final int y;
        final int z;
        final int vx;
        final int vy;
        final int vz;
        final int flags;
        final int hash;

        Cell(int x, int y, int z, int vx, int vy, int vz, int flags) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.flags = flags;
            this.hash = hashOf(x, y, z, vx, vy, vz, flags);
        }

        static int hashOf(int x, int y, int z, int vx, int vy, int vz, int flags) {
            long h = x;
            h = h * 0x9E3779B97F4A7C15L + y;
            h = h * 0x9E3779B97F4A7C15L + z;
            h = h * 0x9E3779B97F4A7C15L + vx;
            h = h * 0x9E3779B97F4A7C15L + vy;
            h = h * 0x9E3779B97F4A7C15L + vz;
            h = h * 0x9E3779B97F4A7C15L + flags;
            h ^= h >>> 33;
            h *= 0xFF51AFD7ED558CCDL;
            h ^= h >>> 33;
            return (int) h;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Cell)) return false;
            Cell c = (Cell) o;
            return x == c.x && y == c.y && z == c.z && vx == c.vx && vy == c.vy && vz == c.vz && flags == c.flags;
        }
    }
}
