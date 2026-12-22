package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public final class PlanMaskGhosts {

    private static final double TOLERANCE = 1e-6;
    private static final int STATES = Integer.getInteger("pkc.ghosts.states", 60);
    private static final int TURNS = Integer.getInteger("pkc.ghosts.turns", 24);
    private static final int[] KEYS = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.A | FastMovement.SPRINT, FastMovement.W, 0,
            FastMovement.W | FastMovement.SPRINT | FastMovement.SNEAK, FastMovement.S};

    private static final class Child {
        final ProofNode node;
        final String branch;
        boolean hit;
        double nearest = Double.POSITIVE_INFINITY;

        Child(ProofNode node, String branch) {
            this.node = node;
            this.branch = branch;
        }
    }

    private final Random random = new Random(5);
    private final Map<String, int[]> branches = new TreeMap<String, int[]>();
    private final Map<String, String> samples = new TreeMap<String, String>();
    private int empty;
    private int late;

    public static void main(String[] args) throws Exception {
        int horizon = Integer.parseInt(args[0]);
        ExactCase c = ProofMain.problem(ProofMain.load(), horizon);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(args[1]) * 1e9);
        ProofRules rules = c.rules();
        ProofTiles tiles = rules.tiles;
        ProofTrail trail = null;
        ProofSearch.Result kept = null;
        for (ExactRun.Pass pass : ExactRun.passes()) {
            ProofSearch search = new ProofSearch(c::rules, c.reach, c.goal, horizon, Integer.getInteger("pkc.proof.threads", 2), pass.sets, pass.near, true, deadline - System.nanoTime(), null);
            search.map = c.map;
            search.liquids = c.liquids;
            search.trail = trail;
            search.tiles = pass.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, pass.tile);
            search.wide = ProofReach.WIDEST * pass.coarse;
            search.through = true;
            ProofSearch.Result r = search.run(c.first(rules, pass.box, pass.paired, pass.shape));
            System.out.println("PASS " + (pass.box ? "b" : pass.paired ? "p" : "") + pass.sets + " first " + r.goalTick + " stopped " + r.stopped + " nodes " + r.nodes + " seconds " + r.seconds);
            if (r.stopped) break;
            trail = new ProofTrail(r.layers);
            kept = r;
            System.out.println("KEPT " + trail.kept);
        }
        if (kept != null) new PlanMaskGhosts().look(c, rules, kept, trail);
    }

    private void look(ExactCase c, ProofRules rules, ProofSearch.Result r, ProofTrail trail) {
        Movement189 model = new Movement189(c.world);
        long end = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.ghosts.seconds", "40")) * 1e9);
        for (int t = 0; t < r.layers.size() && System.nanoTime() < end; t++) {
            for (ProofSearch.Entry e : r.layers.get(t)) {
                if (!e.alive) continue;
                for (double y : e.low == e.high ? new double[]{e.low} : new double[]{e.low, e.high}) node(c, rules, model, trail, e.node, y);
            }
        }
        System.out.println("sources without a state " + empty + " hit only when aimed at " + late);
        for (Map.Entry<String, int[]> b : branches.entrySet()) {
            int[] n = b.getValue();
            System.out.println(String.format(Locale.ROOT, "BRANCH never %5d sliver %5d of %5d  %s", n[1], n[2], n[0], b.getKey()));
            if (samples.containsKey(b.getKey())) System.out.println("    " + samples.get(b.getKey()));
        }
    }

    private void node(ExactCase c, ProofRules rules, Movement189 model, ProofTrail trail, ProofNode from, double y) {
        ProofNode n = new ProofNode(from.tick, y, from.vy, from.ground, from.cellX, from.cellZ, from.gait, from.set, from.tile);
        List<Child> children = new ArrayList<Child>();
        rules.wanted = null;
        rules.step(n, m -> {
            if (m.set == null || m.set.empty() || !trail.meets(m.tick, m.y, m.y, m.vy, m.ground, m.set)) return;
            children.add(new Child(m, branch(n, m)));
        });
        if (children.isEmpty()) return;
        int found = 0;
        int open = children.size();
        FastWorld world = rules.worldAt(n.tick);
        for (int i = 0; i < STATES && open > 0; i++) {
            double[] s = sample(rules, n);
            if (s == null) continue;
            found++;
            for (int k = 0; k < TURNS && open > 0; k++) {
                float yaw = (float) (random.nextDouble() * 360.0 - 180.0);
                for (int keys : KEYS) {
                    for (int jump = 0; jump <= (n.ground ? FastMovement.JUMP : 0); jump += FastMovement.JUMP) {
                        FastPlayer p = play(c, model, world, n, s, yaw, keys | jump);
                        for (Child child : children) {
                            if (!child.hit && reaches(rules, child, p)) {
                                child.hit = true;
                                open--;
                            }
                        }
                    }
                }
            }
        }
        if (found == 0) {
            empty++;
            return;
        }
        for (Child child : children) if (!child.hit) climb(c, rules, model, world, n, child);
        for (Child child : children) {
            int[] count = branches.computeIfAbsent(child.branch, k -> new int[3]);
            count[0]++;
            if (!child.hit) {
                if (sliver(child.node)) {
                    count[2]++;
                    continue;
                }
                count[1]++;
                if (!samples.containsKey(child.branch)) samples.put(child.branch, "tick " + n.tick + " " + show(n) + " -> " + show(child.node) + " nearest " + child.nearest);
            }
        }
    }

    private static FastPlayer play(ExactCase c, Movement189 model, FastWorld world, ProofNode n, double[] s, float yaw, int keys) {
        FastPlayer p = c.start.copy();
        model.world(world);
        model.setPosition(p, s[0], n.y, s[1]);
        p.motionX = s[2];
        p.motionZ = s[3];
        p.motionY = n.vy;
        p.onGround = n.ground;
        p.sprinting = (keys & FastMovement.SPRINT) != 0;
        p.collidedHorizontally = n.contact();
        p.jumpMovementFactor = n.slow() ? 0.02F : p.sprinting ? 0.026F : 0.02F;
        p.jumpTicks = 0;
        p.sneaking = false;
        p.prevSneak = false;
        p.yaw = yaw;
        model.tick(p, keys);
        return p;
    }

    private void climb(ExactCase c, ProofRules rules, Movement189 model, FastWorld world, ProofNode n, Child child) {
        ProofSet set = child.node.set;
        ProofTiles.Tile tile = rules.tile(child.node);
        double[] box = {Math.max(tile.x0, -set.support(-1, 0, 0)), Math.min(tile.x1, set.support(1, 0, 0)), Math.max(tile.z0, -set.support(0, -1, 0)), Math.min(tile.z1, set.support(0, 1, 0)),
                -set.supportSpeed(-1, 0), set.supportSpeed(1, 0), -set.supportSpeed(0, -1), set.supportSpeed(0, 1)};
        for (int turn = 0; turn < 5 && !child.hit; turn++) {
            double[] at = null;
            float yaw = 0.0F;
            int keys = 0;
            double best = Double.POSITIVE_INFINITY;
            double size = 1.0;
            for (int i = 0; i < 500 && !child.hit; i++) {
                double[] s = at == null || i < 60 ? sample(rules, n) : at.clone();
                if (s == null) continue;
                float turned = (float) (random.nextDouble() * 360.0 - 180.0);
                int pressed = KEYS[random.nextInt(KEYS.length)] | (n.ground && random.nextBoolean() ? FastMovement.JUMP : 0);
                if (at != null && i >= 60) {
                    for (int k = 0; k < 4; k++) s[k] += random.nextGaussian() * size * (k < 2 ? 0.1 : 0.03);
                    s = project(rules, n, s);
                    if (s == null) continue;
                    if (random.nextInt(4) != 0) turned = (float) (yaw + random.nextGaussian() * 60.0 * size);
                    if (random.nextInt(4) != 0) pressed = keys;
                }
                FastPlayer p = play(c, model, world, n, s, turned, pressed);
                if (reaches(rules, child, p)) {
                    child.hit = true;
                    late++;
                    return;
                }
                double far = over(p.posX, box[0], box[1]) + over(p.posZ, box[2], box[3]) + 0.5 * over(p.motionX, box[4], box[5]) + 0.5 * over(p.motionZ, box[6], box[7]);
                ProofNode m = child.node;
                boolean same = Math.abs(m.y - p.posY) <= 1e-7 && Math.abs(m.vy - p.motionY) <= 1e-7 && m.ground == p.onGround;
                if (same) child.nearest = Math.min(child.nearest, far);
                else far += 0.05 + (m.vy > 0.3 != p.motionY > 0.3 ? 1.0 : 0.0);
                if (far < best) {
                    best = far;
                    at = s;
                    yaw = turned;
                    keys = pressed;
                } else if (i >= 60) {
                    size = Math.max(1e-7, size * 0.97);
                }
            }
        }
    }

    private static double over(double v, double low, double high) {
        return Math.max(0.0, Math.max(low - v, v - high));
    }

    private static boolean sliver(ProofNode m) {
        double x = m.set.support(1, 0, 0) + m.set.support(-1, 0, 0);
        double z = m.set.support(0, 1, 0) + m.set.support(0, -1, 0);
        return x > 5e-9 && x < 5e-7 || z > 5e-9 && z < 5e-7;
    }

    private static boolean reaches(ProofRules rules, Child child, FastPlayer p) {
        ProofNode m = child.node;
        return Math.abs(m.y - p.posY) <= 1e-7 && Math.abs(m.vy - p.motionY) <= 1e-7 && m.ground == p.onGround && rules.inTile(m, p)
                && m.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, TOLERANCE);
    }

    private double[] sample(ProofRules rules, ProofNode n) {
        return project(rules, n, null);
    }

    private double[] project(ProofRules rules, ProofNode n, double[] from) {
        ProofTiles.Tile t = rules.tile(n);
        ProofSet set = n.set;
        double[] s = from == null ? new double[4] : from;
        double[] low = {-set.support(-1, 0, 0), -set.support(0, -1, 0), -set.supportSpeed(-1, 0), -set.supportSpeed(0, -1)};
        double[] high = {set.support(1, 0, 0), set.support(0, 1, 0), set.supportSpeed(1, 0), set.supportSpeed(0, 1)};
        low[0] = Math.max(low[0], t.x0);
        low[1] = Math.max(low[1], t.z0);
        high[0] = Math.min(high[0], t.x1);
        high[1] = Math.min(high[1], t.z1);
        if (from == null) for (int i = 0; i < 4; i++) s[i] = low[i] + (high[i] - low[i]) * (1.4 * random.nextDouble() - 0.2);
        for (int round = 0; round < 60; round++) {
            for (int i = 0; i < 4; i++) s[i] = Math.max(low[i], Math.min(high[i], s[i]));
            if (set.contains(s[0], s[1], s[2], s[3], 1e-7)) return s;
            for (int p = 0; p < ProofSet.ANGLES; p++) {
                double px = ProofSet.PX[p];
                double pz = ProofSet.PZ[p];
                for (int k = 0; k < ProofSet.COUNT; k++) {
                    double lead = ProofSet.LEADS[k];
                    double over = px * s[0] + pz * s[1] + lead * (px * s[2] + pz * s[3]) - set.at(p, lead);
                    if (over <= 0.0) continue;
                    double part = 1.0001 * over / (1.0 + lead * lead);
                    s[0] -= part * px;
                    s[1] -= part * pz;
                    s[2] -= part * lead * px;
                    s[3] -= part * lead * pz;
                }
            }
        }
        return null;
    }

    private static String branch(ProofNode n, ProofNode m) {
        StringBuilder out = new StringBuilder(n.ground ? "ground " : "air ").append(m.ground ? "-> ground" : "-> air").append(m.contact() ? " wall" : "").append(" :");
        for (StackTraceElement x : new Throwable().getStackTrace()) {
            if (x.getClassName().endsWith("ProofRuleStep")) out.append(' ').append(x.getMethodName()).append(':').append(x.getLineNumber());
        }
        return out.toString();
    }

    private static String show(ProofNode n) {
        return String.format(Locale.ROOT, "%s y %.6f vy %.4f x %.7f..%.7f z %.7f..%.7f vx %.4f..%.4f vz %.4f..%.4f", n.ground ? "ground" : "air", n.y, n.vy, -n.set.support(-1, 0, 0), n.set.support(1, 0, 0),
                -n.set.support(0, -1, 0), n.set.support(0, 1, 0), -n.set.supportSpeed(-1, 0), n.set.supportSpeed(1, 0), -n.set.supportSpeed(0, -1), n.set.supportSpeed(0, 1));
    }
}
