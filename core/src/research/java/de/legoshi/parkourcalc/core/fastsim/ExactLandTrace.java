package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactLandTrace {

    private static final double SLOW = 0.005;
    private static final boolean SAY = Boolean.getBoolean("pkc.land.say");

    private ExactLandTrace() {
    }

    static ProofRules rules(FastWorld world, FastPlayer a, FastPlayer b) {
        double[] region = new double[6];
        double[] from = {a.posX, a.posY, a.posZ};
        double[] to = {b.posX, b.posY, b.posZ};
        for (int i = 0; i < 3; i++) {
            region[i] = Math.min(from[i], to[i]) - 4.0;
            region[i + 3] = Math.max(from[i], to[i]) + 4.0;
        }
        return new ProofRules(null, world, region, a);
    }

    static ProofRules rules(RouteBenchSuite.Problem p, List<FastPlayer> path) {
        double[] region = {1.0e9, 1.0e9, 1.0e9, -1.0e9, -1.0e9, -1.0e9};
        for (FastPlayer q : path) {
            double[] at = {q.posX, q.posY, q.posZ};
            for (int i = 0; i < 3; i++) {
                region[i] = Math.min(region[i], at[i] - 4.0);
                region[i + 3] = Math.max(region[i + 3], at[i] + 4.0);
            }
        }
        return new ProofRules(p.timeline, p.world, region, path.get(0));
    }

    static ExactLandWay along(ProofRules rules, List<FastPlayer> path) {
        ExactLandWay way = new ExactLandWay();
        FastPlayer start = path.get(0);
        ProofNode at = new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start),
                ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), null);
        way.nodes.add(at);
        for (int t = 1; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            ProofNode[] best = new ProofNode[1];
            int[] score = {Integer.MAX_VALUE};
            int[] seen = new int[2];
            ProofNode from = ExactLandWay.wrapped(at);
            rules.step(from, next -> {
                if (Math.abs(next.y - q.posY) > 1.0e-9 || Math.abs(next.vy - q.motionY) > 1.0e-9 || next.ground != q.onGround || !next.carries(q)) return;
                seen[0]++;
                if (!next.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-6) || !rules.inTile(next, q)) return;
                seen[1]++;
                ExactLandStep step = ExactLandSet.step(next.set);
                int wrong = step == null ? 8 : 0;
                if (step != null) {
                    if (step.free(0) == (q.motionX == 0.0)) wrong += 4;
                    if (step.free(1) == (q.motionZ == 0.0)) wrong += 4;
                    if (best[0] != null && ExactLandSet.step(best[0].set) != null && step.push < ExactLandSet.step(best[0].set).push) wrong++;
                }
                if (wrong >= score[0]) return;
                score[0] = wrong;
                best[0] = next;
            });
            if (best[0] == null) {
                System.out.println("WAY LOST at " + t + " same level " + seen[0] + " holding " + seen[1] + " " + q.describe());
                return null;
            }
            way.steps.add(ExactLandWay.step(best[0]));
            at = ExactLandWay.unwrapped(best[0]);
            way.nodes.add(at);
        }
        way.free();
        for (int t = 0; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            if (q.motionX != 0.0 && Math.abs(q.motionX) < 0.005) way.rests[0][t] = ExactLandWay.RESTS;
            if (q.motionZ != 0.0 && Math.abs(q.motionZ) < 0.005) way.rests[1][t] = ExactLandWay.RESTS;
        }
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep step = way.steps.get(t);
            if (step.clamp == ExactLandStep.FAR) continue;
            FastPlayer p = path.get(t);
            FastPlayer q = path.get(t + 1);
            for (int axis = 0; axis < 2; axis++) {
                double moved = axis == 0 ? q.posX - p.posX : q.posZ - p.posZ;
                double speed = axis == 0 ? p.motionX : p.motionZ;
                if (Math.abs(Math.abs(moved) - step.clamp) < 1.0e-9 || Math.abs(speed) > step.clamp + step.push) way.slides[axis][t] = speed > 0.0 ? 1 : -1;
            }
        }
        return way;
    }

    private static void check(ExactLand land, ExactLandWay way, List<FastPlayer> path) {
        for (int t = 0; t < way.ticks(); t++) {
            FastPlayer p = path.get(t);
            FastPlayer q = path.get(t + 1);
            ExactLandStep step = way.steps.get(t);
            double vx = Math.abs(p.motionX) < SLOW ? 0.0 : p.motionX;
            double vz = Math.abs(p.motionZ) < SLOW ? 0.0 : p.motionZ;
            double ux = q.posX - p.posX - vx;
            double uz = q.posZ - p.posZ - vz;
            double size = Math.hypot(step.free(0) ? ux : 0.0, step.free(1) ? uz : 0.0);
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "CHECK %d push %.5f of %.5f u %.5f %.5f", t, size, land.radius[t], ux, uz));
            if (size > step.push) line.append(" OVER");
            if (vx != p.motionX || vz != p.motionZ) line.append(" SLOW ").append(p.motionX).append(' ').append(p.motionZ);
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis)) continue;
                double at = axis == 0 ? q.posX : q.posZ;
                double left = Math.min(Math.min(at - step.next[2 * axis], step.next[2 * axis + 1] - at), Math.min(at - step.after[2 * axis], step.after[2 * axis + 1] - at));
                if (t + 1 < way.ticks()) left = Math.min(left, Math.min(at - land.places[t + 1][2 * axis], land.places[t + 1][2 * axis + 1] - at));
                if (left < 0.005) line.append(String.format(Locale.ROOT, " axis %d left %.6f", axis, left));
            }
            System.out.println(line);
        }
    }

    private static void strengths(ExactLandWay way, List<FastPlayer> path) {
        double worst = 0.0;
        double pulled = 0.0;
        int seen = 0;
        int crept = 0;
        boolean walked = false;
        for (int t = 0; t < way.ticks(); t++) {
            FastPlayer p = path.get(t);
            FastPlayer q = path.get(t + 1);
            ExactLandStep step = way.steps.get(t);
            boolean walks = walked;
            walked = false;
            if (step.unknown || !step.free(0) || !step.free(1) || way.slides[0][t] != 0 || way.slides[1][t] != 0 || step.clamp != ExactLandStep.FAR) continue;
            double goX = q.motionX / step.keep[0];
            double goZ = q.motionZ / step.keep[1];
            double size = Math.hypot(goX - (Math.abs(p.motionX) < SLOW ? 0.0 : p.motionX), goZ - (Math.abs(p.motionZ) < SLOW ? 0.0 : p.motionZ));
            double off = 1.0;
            for (double one : step.strengths()) off = Math.min(off, Math.abs(size - one) / Math.max(one, 0.005));
            seen++;
            boolean air = Math.abs(step.push / 1.00006 - 0.026) < 1.0e-5 && walks && size > 0.02 * 1.0002;
            walked = size <= step.walks() * 1.0004;
            if (off > 2.0e-4 || air) System.out.println(String.format(Locale.ROOT, "STRENGTH %d %.7f of %.7f off %.6f%s", t, size, step.push, off, air ? " AFTER A WALK" : ""));
            worst = Math.max(worst, off);
            if (!step.crept) continue;
            crept++;
            double[] back = {goX - (q.posX - p.posX), goZ - (q.posZ - p.posZ)};
            double[] moved = {q.posX - p.posX, q.posZ - p.posZ};
            for (int axis = 0; axis < 2; axis++) {
                double wrong = Math.min(Math.abs(moved[axis]), Math.abs(back[axis] - 0.05 * Math.rint(back[axis] / 0.05)));
                pulled = Math.max(pulled, wrong);
                int sides = step.backs >> 2 * axis & 3;
                double wish = (axis == 0 ? p.posX : p.posZ) + (axis == 0 ? goX : goZ);
                double out = Math.max(Math.max(step.past[2 * axis] - wish, wish - step.past[2 * axis + 1]), Math.max((sides & 1) == 0 ? -back[axis] : 0.0, (sides & 2) == 0 ? back[axis] : 0.0));
                System.out.println("BACKS " + t + " " + axis + " " + sides + " " + back[axis] + " " + moved[axis] + (out > 2.0e-6 ? " OUTSIDE " + out : ""));
                if (wrong > 1.0e-7) System.out.println("PULLED " + t + " " + axis + " " + back[axis] + " " + moved[axis]);
            }
        }
        System.out.println(String.format(Locale.ROOT, "STRENGTHS seen %d worst %.7f crept %d worst %.9f", seen, worst, crept, pulled));
    }

    static ProofSearch.Goal goal(de.legoshi.parkourcalc.core.sim.AABB box) {
        return new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, System.getProperty("pkc.proof.route"));
        int n = path.size() - 1;
        System.out.println("PATH " + n + " lands " + ProofMain.goalHolds(p.goal.region(), path.get(n)) + " " + path.get(n).onGround);
        ProofRules rules = rules(p, path);
        ExactLandWay way = along(rules, path);
        if (way == null) return;
        strengths(way, path);
        if (Boolean.getBoolean("pkc.land.strengths")) return;
        ExactLand land = new ExactLand(rules, path.get(0), goal(p.goal.region()), way);
        if (SAY) land.say = System.out::println;
        for (int t = 0; t < n; t++) {
            ExactLandStep s = way.steps.get(t);
            FastPlayer q = path.get(t + 1);
            if (SAY) System.out.println(String.format(Locale.ROOT, "STEP %d push %.4f stop %s keep %.3f clamp %.2f crept %s place %s next %s after %s", t, s.push, java.util.Arrays.toString(s.stop), s.keep[0],
                    s.clamp, s.crept, java.util.Arrays.toString(s.place), java.util.Arrays.toString(s.next), java.util.Arrays.toString(s.after)));
        }
        if (SAY) check(land, way, path);
        long before = System.nanoTime();
        double room = land.room(path.get(0), 0, -1.0);
        System.out.println(String.format(Locale.ROOT, "SETTLED %.6f choices %d open %d", land.settled(path.get(0), 0), land.choices, land.now.tick));
        System.out.println(String.format(Locale.ROOT, "ROOM %.6f bound %.6f steps %d in %.2f ms", room, land.last.bound, land.last.steps, (System.nanoTime() - before) / 1e6));
        before = System.nanoTime();
        if (Boolean.getBoolean("pkc.land.only")) return;
        List<ExactLand.Move> out = land.land(-1.0e-4);
        System.out.println(String.format(Locale.ROOT, "LANDED %s reached %d of %d room %.6f solves %d played %d seconds %.2f", out != null, land.reached, n, land.bestRoom, land.solves,
                land.played, (System.nanoTime() - before) / 1e9));
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
