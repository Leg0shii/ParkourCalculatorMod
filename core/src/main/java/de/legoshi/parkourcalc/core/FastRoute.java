package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.ExactLane;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.RouteGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class FastRoute {

    static final int MARGIN = 24;
    static final int ABOVE = 16;
    static final int BELOW = 24;
    static final int WIDE_MARGIN = Integer.getInteger("pkc.route.wide", ExactLane.WORDS ? 40 : MARGIN);
    static final int WIDE_BELOW = Integer.getInteger("pkc.route.below", ExactLane.WORDS ? 48 : BELOW);
    private static final double PART = 1.0e-9;
    private static final long MOST_CELLS = 32_000_000L;
    private static final int MOST_SIDE = 1024;
    private static final int TRIAL_TICKS = 26;
    private static final int SINE_TICKS = 3;
    private static final int TRIAL_JUMP_EVERY = 14;
    private static final int TRIAL_JUMP_AT = 3;
    private static final float TRIAL_TURN = 7.0F;
    private static final Set<MovementEffect> KNOWN_EFFECTS = EnumSet.of(MovementEffect.SPEED, MovementEffect.SLOWNESS, MovementEffect.JUMP_BOOST);
    private static final InputRow.Key[][] TRIAL_WALKS = {
            {InputRow.Key.W, InputRow.Key.SPRINT},
            {InputRow.Key.W, InputRow.Key.A, InputRow.Key.SPRINT},
            {InputRow.Key.S, InputRow.Key.D},
            {InputRow.Key.W, InputRow.Key.D, InputRow.Key.SNEAK}
    };

    private static final InputRow.Key[] SINE_WALK = {InputRow.Key.S, InputRow.Key.D};

    final FastSimulator sim;
    final FastWorld world;
    Checkpoint start;
    long snapshotNanos;
    private final List<List<BlockPatch>> lists = new ArrayList<List<BlockPatch>>();
    private final List<FastWorld> overlays = new ArrayList<FastWorld>();
    private final Map<Integer, FastWorld> merged = new HashMap<Integer, FastWorld>();
    private int[] cells = new int[0];

    private FastRoute(FastWorld world) {
        this.world = world;
        this.sim = new FastSimulator(Movement189.on(world));
    }

    static final class Start {
        final Vec3dCore position;
        final Vec3dCore velocity;
        final float yaw;
        final StartResumeState resume;

        Start(Vec3dCore position, Vec3dCore velocity, float yaw, StartResumeState resume) {
            this.position = position;
            this.velocity = velocity;
            this.yaw = yaw;
            this.resume = resume;
        }

        static Start read(Simulator real, Checkpoint cp) {
            real.restoreCheckpoint(cp);
            return new Start(real.getCurrentPosition(), real.getCurrentVelocity(), real.getCurrentYaw(),
                    real.describeCheckpoint(cp));
        }
    }

    static FastRoute build(MinecraftAccess mc, Simulator real, Checkpoint cp, AABB goal, RouteSearch.Patches patches,
                           int startRow, int rows) {
        return build(mc, Start.read(real, cp), goal, patches, startRow, rows);
    }

    static FastRoute build(MinecraftAccess mc, Start from, AABB goal, RouteSearch.Patches patches, int startRow, int rows) {
        long begin = System.nanoTime();
        Vec3dCore pos = from.position;
        int[] box = box(pos, goal);
        if (box == null) return null;
        FastWorld world = mc.snapshotFastWorld(box[0], box[1], box[2], box[3], box[4], box[5], patches.at(startRow));
        if (world == null) return null;
        FastRoute route = new FastRoute(world);
        route.collectOverlays(mc, patches, startRow, rows);
        FastSimulator sim = route.sim;
        sim.setStartPosition(pos);
        sim.setStartVelocity(from.velocity);
        sim.setStartYaw(from.yaw);
        sim.resetToStart();
        if (from.resume != null) resume(sim.player(), from.resume);
        route.start = sim.saveCheckpoint();
        route.snapshotNanos = System.nanoTime() - begin;
        sim.setPatchHandler(route.applier(world));
        return route;
    }

    static Checkpoint standing(FastWorld world, Start from) {
        FastSimulator sim = new FastSimulator(Movement189.on(world));
        sim.setStartPosition(from.position);
        sim.setStartVelocity(from.velocity);
        sim.setStartYaw(from.yaw);
        sim.resetToStart();
        if (from.resume != null) resume(sim.player(), from.resume);
        return sim.saveCheckpoint();
    }

    private void collectOverlays(MinecraftAccess mc, RouteSearch.Patches patches, int startRow, int rows) {
        List<List<BlockPatch>> distinct = new ArrayList<List<BlockPatch>>();
        List<BlockPatch> last = null;
        for (int r = startRow; r <= startRow + rows; r++) {
            List<BlockPatch> l = patches.at(r);
            if (l == last || l.isEmpty()) continue;
            last = l;
            if (!distinct.contains(l)) distinct.add(l);
        }
        if (distinct.size() < 2) return;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (List<BlockPatch> l : distinct) {
            for (BlockPatch p : l) {
                if (!world.contains(p.x, p.y, p.z)) continue;
                x0 = Math.min(x0, p.x - 1);
                y0 = Math.min(y0, p.y - 1);
                z0 = Math.min(z0, p.z - 1);
                x1 = Math.max(x1, p.x + 1);
                y1 = Math.max(y1, p.y + 1);
                z1 = Math.max(z1, p.z + 1);
            }
        }
        if (x0 > x1) return;
        java.util.Set<Long> seen = new java.util.HashSet<Long>();
        List<int[]> around = new ArrayList<int[]>();
        for (List<BlockPatch> l : distinct) {
            for (BlockPatch p : l) {
                if (!world.contains(p.x, p.y, p.z)) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int cx = p.x + dx;
                            int cy = p.y + dy;
                            int cz = p.z + dz;
                            long key = ((long) (cx - x0) << 42) | ((long) (cy - y0) << 21) | (long) (cz - z0);
                            if (world.contains(cx, cy, cz) && seen.add(key)) around.add(new int[]{cx, cy, cz});
                        }
                    }
                }
            }
        }
        int[] flat = new int[around.size() * 3];
        for (int i = 0; i < around.size(); i++) {
            flat[i * 3] = around.get(i)[0];
            flat[i * 3 + 1] = around.get(i)[1];
            flat[i * 3 + 2] = around.get(i)[2];
        }
        for (List<BlockPatch> l : distinct) {
            FastWorld o = mc.snapshotFastWorld(x0, y0, z0, x1, y1, z1, l);
            if (o == null) {
                lists.clear();
                overlays.clear();
                return;
            }
            lists.add(l);
            overlays.add(o);
        }
        cells = flat;
    }

    FastWorld[] timeline(RouteSearch.Patches patches, int startRow, int rows) {
        if (overlays.isEmpty()) {
            return null;
        }
        FastWorld[] out = new FastWorld[rows + 1];
        FastWorld last = null;
        for (int i = 0; i <= rows; i++) {
            int at = lists.indexOf(patches.at(startRow + i));
            if (at >= 0) {
                last = merged(at);
            } else if (last == null) {
                last = merged(0);
            }
            out[i] = last;
        }
        return out;
    }

    private synchronized FastWorld merged(int at) {
        FastWorld out = merged.get(at);
        if (out == null) {
            out = merge(overlays.get(at));
            merged.put(at, out);
        }
        return out;
    }

    private FastWorld merge(FastWorld overlay) {
        FastWorld out = world.copy();
        for (int y = overlay.minY(); y <= overlay.maxY(); y++) {
            for (int z = overlay.minZ(); z <= overlay.maxZ(); z++) {
                for (int x = overlay.minX(); x <= overlay.maxX(); x++) {
                    out.set(x, y, z, overlay.at(x, y, z));
                }
            }
        }
        return out;
    }

    List<Simulator> workers(int count) {
        List<Simulator> out = new ArrayList<Simulator>();
        for (int i = 0; i < count; i++) {
            FastWorld w = overlays.isEmpty() ? world : world.copy();
            FastSimulator worker = new FastSimulator(Movement189.on(w));
            worker.setPatchHandler(applier(w));
            out.add(worker);
        }
        return out;
    }

    private Consumer<List<BlockPatch>> applier(final FastWorld target) {
        return new Consumer<List<BlockPatch>>() {
            private final Map<List<BlockPatch>, FastWorld> byIdentity = new IdentityHashMap<List<BlockPatch>, FastWorld>();
            private FastWorld applied;

            @Override
            public void accept(List<BlockPatch> patches) {
                if (overlays.isEmpty() || patches == null || patches.isEmpty()) return;
                FastWorld o = byIdentity.get(patches);
                if (o == null) {
                    int i = lists.indexOf(patches);
                    if (i < 0) return;
                    o = overlays.get(i);
                    byIdentity.put(patches, o);
                }
                if (o == applied) return;
                applied = o;
                int[] c = cells;
                for (int i = 0; i < c.length; i += 3) {
                    target.set(c[i], c[i + 1], c[i + 2], o.at(c[i], c[i + 1], c[i + 2]));
                }
            }
        };
    }

    String verify(Simulator real, Checkpoint realStart, List<InputRow> rows, RouteSearch.Patches patches, int startRow,
                  RouteGoal goal) {
        Check check = new Check(realStart, rows, patches, startRow, goal);
        check.step(real, Long.MAX_VALUE);
        return check.failed();
    }

    final class Check {
        final List<InputRow> rows;
        private final RouteSearch.Patches patches;
        private final int startRow;
        private final RouteGoal goal;
        private Checkpoint realAt;
        private Checkpoint simAt;
        private int tick;
        private int parted = -1;
        private double gap;
        private boolean done;
        private String failed;

        Check(Checkpoint realStart, List<InputRow> rows, RouteSearch.Patches patches, int startRow, RouteGoal goal) {
            this.realAt = realStart;
            this.simAt = start;
            this.rows = rows;
            this.patches = patches;
            this.startRow = startRow;
            this.goal = goal;
        }

        boolean done() {
            return done;
        }

        String failed() {
            return failed;
        }

        boolean step(Simulator real, long nanos) {
            if (done) return true;
            long began = System.nanoTime();
            real.restoreCheckpoint(realAt);
            sim.restoreCheckpoint(simAt);
            try {
                while (tick < rows.size()) {
                    play(real);
                    if (tick < rows.size() && System.nanoTime() - began >= nanos) {
                        realAt = real.saveCheckpoint();
                        simAt = sim.saveCheckpoint();
                        return false;
                    }
                }
            } finally {
                real.setBlockPatches(Collections.<BlockPatch>emptyList());
                sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            done = true;
            if (goal.reached(RouteProbe.read(real))) return true;
            failed = parted < 0 ? "The game does not reach the End row on the found route"
                    : String.format(Locale.ROOT, "The found route parts from the game at tick %d (%.4f blocks)", parted, gap);
            return true;
        }

        private void play(Simulator real) {
            List<BlockPatch> p = patches.at(startRow + tick);
            real.setBlockPatches(p);
            sim.setBlockPatches(p);
            real.applyInput(rows.get(tick));
            sim.applyInput(rows.get(tick));
            real.tick();
            sim.tick();
            tick++;
            if (parted >= 0) return;
            double d = apart(real.getCurrentPosition(), sim.getCurrentPosition());
            if (d <= PART) return;
            parted = tick;
            gap = d;
        }
    }

    boolean playsLikeTheGame(Simulator real, Checkpoint realStart, InputRow template, RouteSearch.Patches patches, int startRow) {
        if (world.rules() == MovementRules.V1_8_9 || world.rules() == MovementRules.V1_12_2) {
            findSines(real, realStart, template, patches, startRow);
        }
        boolean unknown = hasUnknownEffect(template);
        if (world.rules() == MovementRules.V1_8_9 && !unknown) return true;
        int parted = 0;
        for (InputRow.Key[] walk : TRIAL_WALKS) {
            if (partsOnWalk(real, realStart, template, walk, TRIAL_TICKS, patches, startRow)) parted++;
        }
        return unknown ? parted == 0 : 2 * parted <= TRIAL_WALKS.length;
    }

    private void findSines(Simulator real, Checkpoint realStart, InputRow template, RouteSearch.Patches patches, int startRow) {
        if (!partsOnWalk(real, realStart, template, SINE_WALK, SINE_TICKS, patches, startRow)) return;
        Sines.Kind before = Sines.kind();
        for (Sines.Kind kind : Sines.Kind.values()) {
            Sines.use(kind);
            if (kind != before && !partsOnWalk(real, realStart, template, SINE_WALK, TRIAL_TICKS, patches, startRow)) return;
        }
        Sines.use(Sines.Kind.EXACT);
    }

    private static boolean hasUnknownEffect(InputRow row) {
        for (MovementEffect effect : MovementEffect.all()) {
            if (!KNOWN_EFFECTS.contains(effect) && row.getEffectLevel(effect) > 0) return true;
        }
        return false;
    }

    private boolean partsOnWalk(Simulator real, Checkpoint realStart, InputRow template, InputRow.Key[] keys,
                                int ticks, RouteSearch.Patches patches, int startRow) {
        real.restoreCheckpoint(realStart);
        sim.restoreCheckpoint(start);
        try {
            for (int i = 0; i < ticks; i++) {
                InputRow row = trialRow(template, keys, i);
                List<BlockPatch> p = patches.at(startRow + i);
                real.setBlockPatches(p);
                sim.setBlockPatches(p);
                real.applyInput(row);
                sim.applyInput(row);
                real.tick();
                sim.tick();
                if (apart(real.getCurrentPosition(), sim.getCurrentPosition()) > PART) return true;
            }
            return false;
        } finally {
            real.setBlockPatches(Collections.<BlockPatch>emptyList());
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
        }
    }

    private static InputRow trialRow(InputRow template, InputRow.Key[] keys, int tick) {
        InputRow row = new InputRow();
        row.copyEffectsFrom(template);
        row.setHotbarSlot(template.getHotbarSlot());
        for (InputRow.Key key : keys) row.setKeyActive(key, true);
        row.setKeyActive(InputRow.Key.JUMP, tick % TRIAL_JUMP_EVERY == TRIAL_JUMP_AT);
        row.setYaw(TRIAL_TURN);
        return row;
    }

    private static double apart(Vec3dCore a, Vec3dCore b) {
        return Math.max(Math.abs(a.x - b.x), Math.max(Math.abs(a.y - b.y), Math.abs(a.z - b.z)));
    }

    FastPlayer startPlayer() {
        return ((FastSimulator.State) start).player.copy();
    }

    static boolean inReach(Vec3dCore pos, AABB goal) {
        return box(pos, goal) != null;
    }

    static int[] box(Vec3dCore pos, AABB goal) {
        int[] wide = box(pos, goal, WIDE_MARGIN, WIDE_BELOW);
        return wide != null ? wide : box(pos, goal, MARGIN, BELOW);
    }

    private static int[] box(Vec3dCore pos, AABB goal, int margin, int below) {
        double[] x = side(pos.x, goal.min.x, goal.max.x, margin, margin);
        double[] y = side(pos.y, goal.min.y, goal.max.y, below, ABOVE);
        double[] z = side(pos.z, goal.min.z, goal.max.z, margin, margin);
        double dx = x[1] - x[0] + 1.0;
        double dy = y[1] - y[0] + 1.0;
        double dz = z[1] - z[0] + 1.0;
        if (!(dx <= MOST_SIDE && dy <= MOST_SIDE && dz <= MOST_SIDE && dx * dy * dz <= MOST_CELLS)) return null;
        return new int[] {(int) x[0], (int) y[0], (int) z[0], (int) x[1], (int) y[1], (int) z[1]};
    }

    private static double[] side(double from, double lo, double hi, int below, int above) {
        double a = finite(lo, finite(hi, from));
        double b = finite(hi, finite(lo, from));
        return new double[] {Math.floor(Math.min(from, Math.min(a, b))) - below, Math.floor(Math.max(from, Math.max(a, b))) + above};
    }

    private static double finite(double v, double fallback) {
        return Double.isInfinite(v) || Double.isNaN(v) ? fallback : v;
    }

    static void resume(FastPlayer p, StartResumeState r) {
        p.onGround = r.onGround;
        p.collidedHorizontally = r.wallContact;
        p.sprinting = r.sprinting;
        p.jumpTicks = r.jumpCooldown;
        p.inWeb = r.stuckMultiplier != null;
        p.jumpMovementFactor = !Float.isNaN(r.airSprintFactor) ? r.airSprintFactor : (r.sprinting ? 0.026F : 0.02F);
        boolean sneak = r.heldLastTick.contains(InputRow.Key.SNEAK);
        float forward = (r.heldLastTick.contains(InputRow.Key.W) ? 1.0F : 0.0F)
                - (r.heldLastTick.contains(InputRow.Key.S) ? 1.0F : 0.0F);
        if (sneak) forward *= 0.3F;
        p.sneaking = sneak;
        p.prevSneak = sneak;
        p.prevMoveForward = forward;
        p.sprintToggleTimer = r.sprintWindow;
        p.sprintingTicksLeft = r.sprintTicksLeft;
    }
}
