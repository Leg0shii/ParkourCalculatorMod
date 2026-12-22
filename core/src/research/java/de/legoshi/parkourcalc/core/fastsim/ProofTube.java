package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

final class ProofTube {
    private static final int ANGLES = 32;
    private static final double PLACE = Double.parseDouble(System.getProperty("pkc.tube.place", "0.04"));
    private static final double SPEED = Double.parseDouble(System.getProperty("pkc.tube.speed", "0.03"));
    private static final int KEEP = Integer.getInteger("pkc.tube.keep", 6000);
    private static final int TRIES = Integer.getInteger("pkc.tube.tries", 40);
    private final Movement189 model;
    private final ProofReach reach;
    private final ProofMap map;
    private final ProofSearch.Goal goal;
    private final int horizon;
    ProofTrail trail;
    private final double[] dirX = new double[ANGLES];
    private final double[] dirZ = new double[ANGLES];
    private final double[] least = new double[ANGLES];

    static final class Step {
        final FastPlayer at;
        final Step from;
        final int keys;
        double slack;

        Step(FastPlayer at, Step from, int keys) {
            this.at = at;
            this.from = from;
            this.keys = keys;
        }
    }

    ProofTube(FastWorld world, ProofReach reach, ProofMap map, ProofSearch.Goal goal, int horizon) {
        this.model = new Movement189(world);
        this.reach = reach;
        this.map = map;
        this.goal = goal;
        this.horizon = horizon;
        for (int i = 0; i < ANGLES; i++) {
            dirX[i] = StrictMath.cos(2.0 * Math.PI * i / ANGLES);
            dirZ[i] = StrictMath.sin(2.0 * Math.PI * i / ANGLES);
            least[i] = goal.least(dirX[i], dirZ[i]);
        }
    }

    private boolean alive(FastPlayer p, int left) {
        double[] lines = reach.ways(left, p.posY, p.motionY, p.onGround);
        for (int d = 0; d < ANGLES; d++) {
            double place = dirX[d] * p.posX + dirZ[d] * p.posZ;
            double speed = dirX[d] * p.motionX + dirZ[d] * p.motionZ;
            boolean fits = false;
            for (int i = 0; i < lines.length && !fits; i += 2) fits = place + lines[i] * speed + lines[i + 1] >= least[d] - 1.0e-6;
            if (!fits) return false;
        }
        return map == null || map.alive(ProofSet.point(p.posX, p.posZ, p.motionX, p.motionZ), p.posY, p.posY, p.motionY, p.onGround, left);
    }

    private double slack(FastPlayer p, int left) {
        double[] lines = reach.ways(left, p.posY, p.motionY, p.onGround);
        double worst = Double.POSITIVE_INFINITY;
        for (int d = 0; d < ANGLES; d++) {
            double place = dirX[d] * p.posX + dirZ[d] * p.posZ;
            double speed = dirX[d] * p.motionX + dirZ[d] * p.motionZ;
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < lines.length; i += 2) most = Math.max(most, place + lines[i] * speed + lines[i + 1] - least[d]);
            worst = Math.min(worst, most);
        }
        return worst;
    }

    private List<Step> chosen(List<Step> all, int left) {
        List<Step> out = new ArrayList<Step>(all.subList(0, KEEP / 4));
        Map<Integer, List<Step>> levels = new HashMap<Integer, List<Step>>();
        for (Step s : all.subList(KEEP / 4, all.size())) {
            s.slack = slack(s.at, left);
            levels.computeIfAbsent((int) Math.round(s.at.posY / 0.02) * 2 + (s.at.motionY > 0 ? 1 : 0), k -> new ArrayList<Step>()).add(s);
        }
        List<List<Step>> each = new ArrayList<List<Step>>(levels.values());
        for (List<Step> level : each) level.sort((a, b) -> Double.compare(b.slack, a.slack));
        for (int i = 0; out.size() < KEEP; i++) {
            int before = out.size();
            for (List<Step> level : each) if (i < level.size() && out.size() < KEEP) out.add(level.get(i));
            if (out.size() == before) break;
        }
        return out;
    }

    private boolean lands(FastPlayer p) {
        return p.onGround && Math.abs(p.posY - goal.y) < 1.0e-6 && p.posX >= goal.minX && p.posX <= goal.maxX && p.posZ >= goal.minZ && p.posZ <= goal.maxZ;
    }

    private static int keys(Random random) {
        double r = random.nextDouble();
        if (r < 0.04) return random.nextInt(128);
        int keys = FastMovement.W | FastMovement.SPRINT;
        if (r > 0.6) keys |= FastMovement.A;
        if (random.nextInt(3) == 0) keys |= FastMovement.JUMP;
        if (random.nextInt(12) == 0) keys |= FastMovement.SNEAK;
        if (random.nextInt(12) == 0) keys &= ~FastMovement.SPRINT;
        return keys;
    }

    List<Step> run(FastPlayer start, long seed, long nanos) {
        Random random = new Random(seed);
        long end = System.nanoTime() + nanos;
        List<Step> layer = new ArrayList<Step>();
        layer.add(new Step(start, null, 0));
        for (int t = 0; t < horizon; t++) {
            Map<List<Long>, Step> next = new HashMap<List<Long>, Step>();
            int tries = Math.max(TRIES, Math.min(20000, 60000 / layer.size()));
            long until = System.nanoTime() + (end - System.nanoTime()) / Math.max(1, Math.min(horizon - t, 6));
            for (Step s : layer) {
                if (System.nanoTime() > until) break;
                for (int k = 0; k < tries; k++) {
                    FastPlayer p = s.at.copy();
                    int keys = keys(random);
                    p.yaw = random.nextInt(10) == 0 ? p.yaw : random.nextFloat() * 360f - 180f;
                    model.tick(p, keys);
                    if (lands(p)) {
                        List<Step> chain = new ArrayList<Step>();
                        for (Step e = new Step(p, s, keys); e != null; e = e.from) chain.add(0, e);
                        System.out.println("LANDS at " + (t + 1));
                        return chain;
                    }
                    List<Long> key = new ArrayList<Long>();
                    key.add(Math.round(p.posX / PLACE));
                    key.add(Math.round(p.posZ / PLACE));
                    key.add(Math.round(p.motionX / SPEED));
                    key.add(Math.round(p.motionZ / SPEED));
                    key.add(Math.round(p.posY / 0.01) * 4 + (p.onGround ? 1 : 0) + (p.sprinting ? 2 : 0));
                    key.add(Math.round(p.motionY / 0.01));
                    if (next.containsKey(key) || trail != null && !trail.meets(t + 1, p.posY, p.posY, p.motionY, p.onGround, ProofSet.point(p.posX, p.posZ, p.motionX, p.motionZ)) || !alive(p, horizon - t - 1)) continue;
                    next.put(key, new Step(p, s, keys));
                }
            }
            List<Step> all = new ArrayList<Step>(next.values());
            Collections.shuffle(all, random);
            double high = Double.NEGATIVE_INFINITY;
            for (Step s : all) high = Math.max(high, s.at.posY);
            if (all.size() < 400) {
                Step near = null;
                double best = Double.POSITIVE_INFINITY;
                for (Step s : all) {
                    double gap = Math.hypot(ProofMain.gap(s.at.posX, goal.minX, goal.maxX), ProofMain.gap(s.at.posZ, goal.minZ, goal.maxZ));
                    if (gap < best) {
                        best = gap;
                        near = s;
                    }
                }
                if (near != null) System.out.println("NEAREST " + best + " " + near.at.describe());
            }
            System.out.println(String.format(Locale.ROOT, "TUBE %d states %d highest %.3f", t + 1, all.size(), high));
            layer = all.size() > KEEP ? chosen(all, horizon - t - 1) : all;
            if (layer.isEmpty()) return null;
        }
        return null;
    }
}
