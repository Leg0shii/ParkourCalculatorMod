package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class PlanTrial {

    private static final int PATHS = 600;
    private static final int CHECKS = 16;
    private static final int MOST_DRAFTS = 16;
    private static final int MOST_LISTED = 4000;
    private static final long LIST_WORK = 3_000_000L;
    private static final double AROUND = 0.12;
    private static final double SAME = 1.0e-6;
    private static final double LEAST_WAY = 0.4;
    private static final double TURN = 60.0;
    private static final int ELSEWHERE = Movement189.MEDIUM_LADDER | Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA | Movement189.MEDIUM_WEB;

    private final FastWorld world;
    private final FastPlayer origin;
    private final AABB goal;
    private final double held;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    int checked;

    PlanTrial(FastWorld world, FastPlayer origin, AABB goal, double held, BooleanSupplier stopped) {
        this.world = world;
        this.origin = origin;
        this.goal = goal;
        this.held = held;
        this.stopped = stopped;
        this.movement = new Movement189(world);
    }

    String refused(int under) {
        Random random = new Random(1L);
        Set<List<Integer>> seen = new HashSet<List<Integer>>();
        for (int i = 0; i < PATHS && checked < CHECKS && !stopped.getAsBoolean(); i++) {
            FastPlayer[] path = path(random, under);
            if (path != null && seen.add(shape(path))) {
                checked++;
                if (!holds(path)) {
                    FastPlayer end = path[path.length - 1];
                    return String.format(Locale.ROOT, ", a real path of %d ticks to %.2f %.2f %.2f is refused", path.length - 1, end.posX, end.posY, end.posZ);
                }
            }
        }
        return "";
    }

    private FastPlayer[] path(Random random, int under) {
        double heading = Angles.deg(Math.atan2(origin.posX - middle(goal.min.x, goal.max.x, origin.posX), middle(goal.min.z, goal.max.z, origin.posZ) - origin.posZ)) + random.nextGaussian() * TURN;
        double turn = random.nextGaussian() * 3.0;
        boolean strafes = random.nextBoolean();
        int jumps = random.nextInt(16);
        FastPlayer[] states = new FastPlayer[under];
        FastPlayer p = origin.copy();
        states[0] = origin;
        int last = 0;
        int ends = 0;
        boolean landed = origin.onGround;
        for (int t = 0; t + 1 < under; t++) {
            int keys = FastMovement.W | FastMovement.SPRINT;
            if (p.onGround && t >= jumps) {
                keys |= FastMovement.JUMP;
                jumps = t + 1 + random.nextInt(16);
            } else if (strafes) {
                keys |= FastMovement.A;
            }
            heading += turn;
            p.yaw = (float) (heading + WindowRollout.turn(keys));
            movement.tick(p, keys);
            landed |= p.onGround;
            if ((p.medium & ELSEWHERE) != 0 && (landed || !fallsThrough(p)) || p.inWater || p.inWeb) {
                break;
            }
            states[t + 1] = p.copy();
            if (p.onGround && Far.of(p.posX - origin.posX, p.posZ - origin.posZ) > LEAST_WAY && t + 1 + RouteBound.least(p, goal) < under && random.nextInt(++ends) == 0) {
                last = t + 1;
            }
        }
        return last == 0 ? null : Arrays.copyOf(states, last + 1);
    }

    private static boolean fallsThrough(FastPlayer p) {
        return (p.medium & ELSEWHERE) == Movement189.MEDIUM_LADDER && p.motionY < 0.0 && !p.collidedHorizontally;
    }

    private static double middle(double low, double high, double at) {
        return Double.isInfinite(low) || Double.isInfinite(high) ? at : (low + high) / 2.0;
    }

    private static List<Integer> shape(FastPlayer[] path) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < path.length; t++) {
            if (path[t].onGround != path[t - 1].onGround) {
                out.add(path[t].onGround ? (int) Math.floor(path[t].posY * 64.0) : -t);
            }
            if (path[t].collidedHorizontally && !path[t - 1].collidedHorizontally) {
                out.add(Integer.MAX_VALUE);
            }
        }
        return out;
    }

    private boolean holds(FastPlayer[] path) {
        int ticks = path.length - 1;
        FastPlayer end = path[ticks];
        AABB box = new AABB(new Vec3dCore(end.posX - AROUND, end.posY, end.posZ - AROUND), new Vec3dCore(end.posX + AROUND, end.posY, end.posZ + AROUND));
        PlanMap map = new PlanMap(world, origin, box, false);
        if (!map.hasGoal()) {
            return true;
        }
        PlanForward forward = new PlanForward(map, ticks + 2, stopped);
        forward.seekGoal();
        PlanTree tree = new PlanTree(map, forward.remaining(ticks), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, new Along(path, map),
                new HashSet<PlanKey>(), g -> false, MOST_LISTED, LIST_WORK, stopped);
        tree.grow();
        WindowScene scene = new WindowScene(t -> world, corners(path));
        WindowRows.Target target = new WindowRows.Target(new double[]{box.min.x, box.max.x, box.min.z, box.max.z});
        for (PlanDraft draft : tree.plans.subList(0, Math.min(MOST_DRAFTS, tree.plans.size()))) {
            WindowPlan plan = PlanCandidate.plan(draft, map, scene);
            if (plan != null) {
                PlanCandidate candidate = new PlanCandidate(plan, draft, map);
                PlanSolver solver = new PlanSolver(scene, origin, target, null, stopped);
                solver.startAt(origin, 0);
                if (solver.screen(candidate) || candidate.miss < held) {
                    return true;
                }
            }
        }
        return tree.cut || tree.plans.size() > MOST_DRAFTS || stopped.getAsBoolean();
    }

    private static FastPlayer[] corners(FastPlayer[] path) {
        FastPlayer low = path[0].copy();
        FastPlayer high = path[0].copy();
        for (FastPlayer s : path) {
            low.posX = Math.min(low.posX, s.posX - 3);
            low.posY = Math.min(low.posY, s.posY - 3);
            low.posZ = Math.min(low.posZ, s.posZ - 3);
            high.posX = Math.max(high.posX, s.posX + 3);
            high.posY = Math.max(high.posY, s.posY + 3);
            high.posZ = Math.max(high.posZ, s.posZ + 3);
        }
        return new FastPlayer[]{low, high};
    }

    private static final class Along extends PlanDeadEnds {
        private final FastPlayer[] states;
        private final PlanMap map;

        Along(FastPlayer[] states, PlanMap map) {
            this.states = states;
            this.map = map;
        }

        @Override
        boolean covers(Collection<PlanTree.Landing> path, int a, int b) {
            int before = 0;
            for (PlanTree.Landing l : path) {
                if (l.leg.grab != null || l.tick >= states.length || lands(before, l.tick)) {
                    return true;
                }
                FastPlayer s = states[l.tick];
                if (!s.onGround || Math.abs(s.posY - map.surfaces[l.surface].height) > SAME) {
                    return true;
                }
                boolean stood = before > 0 || states[0].onGround;
                if (stood && (!states[l.leg.leave].onGround || l.leg.exit != WindowContact.Exit.STEP && l.tick > l.leg.leave + 1 && states[l.leg.leave + 1].onGround)) {
                    return true;
                }
                before = l.tick;
            }
            return !path.isEmpty() && lands(before, Math.min(b, states.length));
        }

        private boolean lands(int before, int until) {
            for (int t = before + 1; t < until; t++) {
                if (states[t].onGround && !states[t - 1].onGround) {
                    return true;
                }
            }
            return false;
        }
    }
}
