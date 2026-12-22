package de.legoshi.parkourcalc.core.fastsim;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactRivalLand {

    private static final double SAME = 1.0e-4;

    private ExactRivalLand() {
    }

    private static double off(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
    }

    static ExactLandWay way(ExactCase c, ProofRules rules, List<double[]> chain) {
        ExactLandWay way = new ExactLandWay();
        FastPlayer start = c.start;
        ProofNode at = new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start),
                ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), null);
        way.nodes.add(at);
        for (int t = 0; t < chain.size(); t++) {
            final double[] p = chain.get(t);
            final double[] q = t + 1 < chain.size() ? chain.get(t + 1) : null;
            final ProofNode[] best = new ProofNode[1];
            final double[] score = {Double.POSITIVE_INFINITY};
            final int[] seen = new int[2];
            rules.step(ExactLandWay.wrapped(at), next -> {
                if (next.set == null || next.set.empty()) return;
                if (q == null) {
                    if (!c.goal.possible(next, next.y, next.y)) return;
                } else if (Math.abs(next.y - q[4]) > 1.0e-3 || Math.abs(next.vy - q[5]) > 1.0e-3 || next.ground != q[6] > 0) return;
                seen[0]++;
                ExactLandStep step = ExactLandSet.step(next.set);
                double wrong = 0.0;
                if (step == null) wrong += 0.01;
                else {
                    for (int a = 0; a < 2; a++) {
                        wrong += off(p[a], step.place[2 * a], step.place[2 * a + 1]);
                        if (q == null) continue;
                        if (step.free(a)) wrong += off(q[a], Math.max(step.next[2 * a], step.after[2 * a]), Math.min(step.next[2 * a + 1], step.after[2 * a + 1])) + (q[2 + a] == 0 ? 1.0e-5 : 0.0);
                        else wrong += Math.abs(step.stop[a] - q[a]) + Math.abs(q[2 + a]);
                    }
                    wrong -= 1.0e-7 * step.push;
                }
                if (q != null) {
                    ProofTiles.Tile tile = rules.tile(next);
                    wrong += off(q[0], tile.x0, tile.x1) + off(q[1], tile.z0, tile.z1);
                    if (!next.set.contains(q[0], q[1], q[2], q[3], 1.0e-3)) wrong += 1.0e-3;
                }
                if (wrong >= score[0]) return;
                score[0] = wrong;
                best[0] = next;
            });
            System.out.println(String.format(Locale.ROOT, "STEP %d same level %d off %.6f %s", t, seen[0], score[0], best[0] == null ? "LOST" : "gait " + best[0].gait + " tile " + rules.tile(best[0])));
            if (best[0] == null || score[0] > 0.02) return null;
            way.steps.add(ExactLandWay.step(best[0]));
            at = ExactLandWay.unwrapped(best[0]);
            way.nodes.add(at);
        }
        way.free();
        return way;
    }

    public static void main(String[] args) throws Exception {
        List<double[]> chain = new ArrayList<double[]>();
        for (String line : Files.readAllLines(Paths.get(args[0]))) {
            String[] w = line.trim().split("\\s+");
            double[] v = new double[w.length];
            for (int i = 0; i < v.length; i++) v[i] = Double.parseDouble(w[i]);
            chain.add(v);
        }
        ExactCase c = ProofMain.problem(ProofMain.load(), chain.size());
        for (double[] v : chain) {
            v[0] += c.start.posX;
            v[1] += c.start.posZ;
        }
        ProofRules rules = c.rules();
        rules.horizon = c.horizon;
        rules.liquids = c.liquids;
        ExactLandWay way = way(c, rules, chain);
        if (way == null) return;
        ExactLand land = new ExactLand(rules, c.start, c.goal, way);
        double room = land.settled(c.start, 0);
        System.out.println(String.format(Locale.ROOT, "ROOM %.7f choices %d", room, land.choices));
        if (room < -1.0e-3) return;
        List<ExactLand.Move> out = land.land(-1.0e-4);
        System.out.println(String.format(Locale.ROOT, "LANDED %s reached %d last room %.7f", out != null, land.reached, land.bestRoom));
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
