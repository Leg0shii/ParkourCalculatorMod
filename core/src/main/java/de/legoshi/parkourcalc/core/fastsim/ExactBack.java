package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class ExactBack {

    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    private static final double STEP = 0.6F;
    private static final double SINE = 1.00006;
    private static final double AIR_KEEP = 0.91F;
    private static final double AIR_PUSH = 0.0260000006 * SINE + 1.0e-7;
    private static final double WALK_AIR_PUSH = 0.0200000006 * SINE + 1.0e-7;
    private static final double SNEAK = Math.sqrt(2.0) * 0.3 * 0.98 * 1.00001;
    private static final double SPRINT = 1.0D + 0.30000001192092896D;
    private static final double LOOSE = 1.0e-6;
    private static final int OWN_RULES = BlockKind.SOUL_SAND | BlockKind.WEB;
    private static final int LIQUID = BlockKind.WATER | BlockKind.LAVA;
    private static final double SWIM_PUSH = ExactWater.THRUST * SINE + 1.0e-7;
    private static final double CURRENT = ExactWater.FLOW * SINE;
    private static final int ANY = -1;
    private static final int CHUNK = 8;
    private static final Target UNREACHED = new Target(0.0, 0.0, 0.0, false, ANY, null);
    private static final ExactCrew.Join<Target[]> DONE = new ExactCrew.Join<Target[]>() {
        @Override
        public void shard(Target[] into, Target[] from, int shard) {
        }

        @Override
        public void rest(Target[] into, Target[] from) {
        }
    };

    private static final class Wall {
        final int axis;
        final double at;
        final double from;
        final double to;
        final double toward;

        Wall(int axis, double at, double toward, double from, double to) {
            this.toward = toward;
            this.axis = axis;
            this.at = at;
            this.from = from;
            this.to = to;
        }
    }

    private static final class Walls {
        final FastWorld world;
        final List<Wall> list;

        Walls(FastWorld world, List<Wall> list) {
            this.world = world;
            this.list = list;
        }
    }

    private static final class Target {
        final double low;
        final double high;
        final double vy;
        final boolean ground;
        final int gait;
        final double[] need;
        volatile Walls walls;
        volatile Target eased;

        Target(double low, double high, double vy, boolean ground, int gait, double[] need) {
            this.gait = gait;
            this.low = low;
            this.high = high;
            this.vy = vy;
            this.ground = ground;
            this.need = need;
        }
    }

    private final ProofRules rules;
    private final ProofSearch.Goal goal;
    private final Worker[] workers;
    private final int threads;
    final List<Integer> linked = new ArrayList<Integer>();
    final List<Integer> kept = new ArrayList<Integer>();
    long edges;
    int open;

    boolean rough;

    ExactBack(ProofRules rules, ProofSearch.Goal goal) {
        this(rules, goal, 1);
    }

    ExactBack(ProofRules rules, ProofSearch.Goal goal, int threads) {
        this.rules = rules;
        this.goal = goal;
        this.threads = Math.max(1, threads);
        workers = new Worker[this.threads];
        for (int i = 0; i < this.threads; i++) workers[i] = new Worker();
    }

    private static final class Worker {
        final ExactBackPull pull = new ExactBackPull();
        long edges;
        int open;
    }

    boolean tighten(List<List<ProofSearch.Entry>> layers, boolean unsupported) {
        try (ExactCrew crew = new ExactCrew(threads)) {
            boolean any = tighten(layers, unsupported, crew);
            for (Worker w : workers) {
                edges += w.edges;
                open += w.open;
                w.edges = 0;
                w.open = 0;
            }
            return any;
        }
    }

    private Target[] pulled(ExactCrew crew, List<ProofSearch.Entry> layer, Map<ProofSearch.Entry, List<Target>> children, boolean unsupported) {
        Target[] out = new Target[layer.size()];
        crew.run(out.length, CHUNK, 1, () -> out, (worker, index, into) -> into[index] = pulled(workers[worker], layer.get(index), children, unsupported), DONE, () -> false);
        return out;
    }

    private Target pulled(Worker worker, ProofSearch.Entry e, Map<ProofSearch.Entry, List<Target>> children, boolean unsupported) {
        List<Target> targets = children.get(e);
        boolean ends = e.alive;
        e.alive = false;
        if (targets == null && !ends) return null;
        double[] own = ExactBackPull.read(e.node.set);
        ProofSet need = ends && unsupported ? e.node.set : back(worker, e, ends, own, targets);
        if (need == null) return UNREACHED;
        e.alive = true;
        e.node.set = need;
        return new Target(e.low, e.high, e.node.vy, e.node.ground, e.node.gait, ExactBackPull.read(need));
    }

    private boolean tighten(List<List<ProofSearch.Entry>> layers, boolean unsupported, ExactCrew crew) {
        linked.clear();
        kept.clear();
        for (int t = 0; t < layers.size(); t++) {
            linked.add(0);
            kept.add(0);
        }
        Map<ProofSearch.Entry, List<Target>> children = new IdentityHashMap<ProofSearch.Entry, List<Target>>();
        for (int t = layers.size() - 1; t >= 0; t--) {
            Map<ProofSearch.Entry, List<Target>> parents = new IdentityHashMap<ProofSearch.Entry, List<Target>>();
            int links = 0;
            int left = 0;
            List<ProofSearch.Entry> layer = layers.get(t);
            Target[] made = pulled(crew, layer, children, unsupported);
            for (int i = 0; i < made.length; i++) {
                ProofSearch.Entry e = layer.get(i);
                Target target = made[i];
                if (target == null) continue;
                links++;
                if (target == UNREACHED) continue;
                left++;
                if (e.sources == null) continue;
                ProofSearch.Entry last = null;
                for (ProofSearch.Entry s : e.sources) {
                    if (s == null || s == last) continue;
                    last = s;
                    List<Target> to = parents.get(s);
                    if (to == null) {
                        to = new ArrayList<Target>(4);
                        parents.put(s, to);
                    }
                    if (to.isEmpty() || to.get(to.size() - 1) != target) to.add(target);
                }
            }
            linked.set(t, links);
            kept.set(t, left);
            children = parents;
        }
        for (List<ProofSearch.Entry> layer : layers) {
            for (ProofSearch.Entry e : layer) if (e.alive && e.sources != null) e.sources.removeIf(s -> s == null || !s.alive);
        }
        return !kept.isEmpty() && kept.get(0) > 0;
    }

    private ProofSet back(Worker worker, ProofSearch.Entry e, boolean ends, double[] own, List<Target> targets) {
        double[] sum = ExactBackPull.nothing();
        boolean any = false;
        if (rules.modes != null && rules.modes.crowded(e.node)) {
            worker.open++;
            return e.node.set;
        }
        for (FastWorld world : rules.worldsAt(e.node)) {
            Boolean found = gather(worker, sum, e, world, ends, own, targets);
            if (found == null) return e.node.set;
            any |= found;
        }
        if (!any) return null;
        ProofSet base = e.node.set instanceof ProofBox ? new ProofSet(own) : e.node.set.in(ExactSetShape.USUAL);
        return base.meet(new ProofSet(sum));
    }

    private Boolean gather(Worker worker, double[] sum, ProofSearch.Entry e, FastWorld world, boolean ends, double[] own, List<Target> targets) {
        ProofNode node = e.node;
        int deepest = floor(e.low + Math.min(0.0, e.shape == null ? node.vy : e.shape.slowest())) - 2;
        int tallest = floor(e.high + HEIGHT + STEP + Math.max(0.0, e.shape == null ? node.vy : e.shape.fastest())) + 1;
        int x0 = floor(ExactBackPull.low(own, 0, ExactBackPull.ZERO));
        int x1 = floor(ExactBackPull.high(own, 0, ExactBackPull.ZERO));
        int z0 = floor(ExactBackPull.low(own, 1, ExactBackPull.ZERO));
        int z1 = floor(ExactBackPull.high(own, 1, ExactBackPull.ZERO));
        int near = world.near(x0 - 2, deepest, z0 - 2, x1 + 2, tallest, z1 + 2);
        for (FastWorld before : rules.worldsBefore(node.tick)) if (before != world) near |= before.near(x0 - 2, deepest, z0 - 2, x1 + 2, tallest, z1 + 2) & BlockKind.WEB;
        boolean liquid = (near & LIQUID) != 0;
        if ((near & OWN_RULES) != 0 || liquid && rules.water == null) {
            worker.open++;
            return null;
        }
        int media = ExactWater.IN_AIR;
        boolean flows = false;
        if (liquid) {
            media = rules.water.media(world, ExactBackPull.low(own, 0, ExactBackPull.ZERO), ExactBackPull.high(own, 0, ExactBackPull.ZERO),
                    ExactBackPull.low(own, 1, ExactBackPull.ZERO), ExactBackPull.high(own, 1, ExactBackPull.ZERO), e.low, e.high, node.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL);
            flows = rules.water.flowing(world, x0 - 2, deepest, z0 - 2, x1 + 2, tallest, z1 + 2);
        }
        boolean ladder = false;
        List<Double> keeps = new ArrayList<Double>(2);
        if (!node.ground) keeps.add(AIR_KEEP);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = floor(e.low); y <= floor(e.high); y++) {
                    if (rules.game.grips(world.at(x, y, z))) ladder = true;
                    if (!node.ground) continue;
                    double keep = world.at(x, y - 1, z).slipperiness * 0.91F;
                    if (!keeps.contains(keep)) keeps.add(keep);
                }
            }
        }
        boolean slime = false;
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                for (int y = floor(e.low - 0.5); y <= floor(e.high + STEP); y++) slime |= world.at(x, y, z).has(BlockKind.SLIME);
            }
        }
        if (slime && (media != ExactWater.IN_AIR || e.shape != null)) {
            worker.open++;
            return null;
        }
        double vy = rules.game.cut(node.vy);
        double jump = rules.effects.leap;
        boolean any = false;
        if ((media & ExactWater.IN_WATER) != 0) any |= swum(worker, sum, own, e, ends, world, targets, (double) 0.8F, SWIM_PUSH + (flows ? CURRENT : 0.0D), flows);
        if ((media & ExactWater.IN_LAVA) != 0) any |= swum(worker, sum, own, e, ends, world, targets, 0.5D, SWIM_PUSH, flows);
        if ((media & ExactWater.IN_AIR) == 0) keeps.clear();
        for (double ground : keeps) {
            double stroll = node.ground ? walk(ground) : node.slow() ? WALK_AIR_PUSH : AIR_PUSH;
            double walk = node.ground && !node.contact() ? stroll * SPRINT : stroll;
            double creep = stroll * SNEAK;
            double leap = node.ground && !node.contact() ? Math.max(walk, Math.max(0.2000001 + 0.98 * walk, Math.sqrt(0.04000001 + walk * walk + 0.4000001 * walk * Math.sqrt(0.5)))) * SINE : walk;
            double[] factors = slime && Math.abs(vy) < 0.1D ? new double[] {1.0, 0.4D + Math.abs(vy) * 0.2D} : new double[] {1.0};
            for (double factor : factors) {
                double keep = ground * factor;
                if (targets != null) {
                    for (Target t : targets) {
                        boolean plain = t.ground || t.vy == (vy - 0.08D) * 0.9800000190734863D && vy != jump && vy != 0.0D;
                        link(worker, sum, own, e, world, flows ? eased(t) : t, keep, plain ? walk : leap, creep, ladder, false);
                        any = true;
                    }
                }
                if (ends) {
                    Target last = goal(own, keep, walk);
                    link(worker, sum, own, e, world, flows ? eased(last) : last, keep, walk, creep, ladder, false);
                    any = true;
                }
            }
        }
        return any;
    }

    private boolean swum(Worker worker, double[] sum, double[] own, ProofSearch.Entry e, boolean ends, FastWorld world, List<Target> targets, double keep, double push, boolean flows) {
        double creep = push * SNEAK + (flows ? CURRENT : 0.0D);
        worker.pull.rest = ExactBackPull.STOPPED + (flows ? CURRENT : 0.0D);
        if (targets != null) for (Target t : targets) link(worker, sum, own, e, world, flows ? eased(t) : t, keep, push, creep, false, true);
        if (ends) {
            Target last = goal(own, keep, push);
            link(worker, sum, own, e, world, flows ? eased(last) : last, keep, push, creep, false, true);
        }
        worker.pull.rest = ExactBackPull.STOPPED;
        return targets != null || ends;
    }

    private static Target eased(Target t) {
        Target known = t.eased;
        if (known != null) return known;
        double[] need = t.need.clone();
        for (int p = 0; p < ExactBackPull.ANGLES; p++) {
            int row = p * ExactBackPull.WIDTH;
            for (int k = 0; k < ExactBackPull.COUNT; k++) need[row + k] += Math.abs(ProofSet.LEADS[k]) * CURRENT;
            need[row + ExactBackPull.SPEED] += CURRENT;
        }
        return t.eased = new Target(t.low, t.high, t.vy, t.ground, t.gait, need);
    }

    private double walk(double keep) {
        int speed = Math.max(0, Math.min(rules.constants.speed, 15));
        int slow = Math.max(0, Math.min(rules.constants.slowness, 15));
        double value = 0.10000000149011612D * (1.0D + 0.20000000298023224D * speed) * (1.0D - 0.15000000596046448D * slow);
        return Math.max(0.0D, value) * 0.1627714 / (keep * keep * keep) * SINE + 1.0e-7;
    }

    private Target goal(double[] own, double keep, double push) {
        double[] fast = new double[4];
        for (int i = 0; i < 4; i++) {
            fast[i] = keep * Math.max(0.0, own[ExactBackPull.side(i / 2, i % 2 == 0 ? 1 : -1) * ExactBackPull.WIDTH + ExactBackPull.SPEED] + push + ExactBackPull.STOPPED);
        }
        double[] speed = new double[ExactBackPull.ANGLES];
        for (int p = 0; p < ExactBackPull.ANGLES; p++) {
            speed[p] = Math.abs(ProofSet.PX[p]) * fast[ProofSet.PX[p] >= 0 ? 0 : 1] + Math.abs(ProofSet.PZ[p]) * fast[ProofSet.PZ[p] >= 0 ? 2 : 3];
        }
        double[] need = new double[ExactBackPull.SIZE];
        for (int p = 0; p < ExactBackPull.ANGLES; p++) {
            int row = p * ExactBackPull.WIDTH;
            double place = Math.max(ProofSet.PX[p] * goal.minX, ProofSet.PX[p] * goal.maxX) + Math.max(ProofSet.PZ[p] * goal.minZ, ProofSet.PZ[p] * goal.maxZ) + LOOSE;
            for (int k = 0; k < ExactBackPull.COUNT; k++) {
                double lead = ProofSet.LEADS[k];
                need[row + k] = place + Math.abs(lead) * speed[lead >= 0 ? p : (p + ExactBackPull.HALF) % ExactBackPull.ANGLES];
            }
            need[row + ExactBackPull.SPEED] = speed[p];
        }
        return new Target(goal.y - goal.tolerance, goal.y + goal.tolerance, 0.0, true, ANY, need);
    }

    private void link(Worker worker, double[] sum, double[] own, ProofSearch.Entry e, FastWorld world, Target t, double keep, double push, double sneak, boolean ladder, boolean wet) {
        worker.edges++;
        ExactBackPull pull = worker.pull;
        boolean known = t.gait != ANY && !rough && !(e.node.set instanceof ProofBox);
        boolean slow = t.gait != ANY && (t.gait & ProofNode.SLOW) != 0;
        double creep = e.node.ground && (slow || t.ground || !known) ? sneak : 0.0;
        if (slow && !wet && !t.ground && !e.node.contact()) push = (t.gait / ProofNode.LEAP & 15) == 1 ? sneak / SNEAK : sneak;
        if (!known || (t.gait & ProofNode.CONTACT) == 0) {
            pull.free(sum, own, t.need, keep, push, ladder);
            if (creep > 0.0) pull.crept(sum, own, t.need, keep, creep, ladder);
            if (known) return;
        }
        boolean restX = ExactBackPull.low(t.need, 0, ExactBackPull.SPEED) <= LOOSE && ExactBackPull.high(t.need, 0, ExactBackPull.SPEED) >= -LOOSE;
        boolean restZ = ExactBackPull.low(t.need, 1, ExactBackPull.SPEED) <= LOOSE && ExactBackPull.high(t.need, 1, ExactBackPull.SPEED) >= -LOOSE;
        if (!restX && !restZ) return;
        Walls walls = t.walls;
        if (walls == null || walls.world != world) t.walls = walls = new Walls(world, walls(world, t));
        List<double[]> stopsX = new ArrayList<double[]>(2);
        List<double[]> stopsZ = new ArrayList<double[]>(2);
        for (Wall w : walls.list) {
            if (w.axis == 0 ? !restX : !restZ) continue;
            double[] cross = w.axis == 0 ? own : t.need;
            int beside = 1 - w.axis;
            if (ExactBackPull.low(cross, beside, ExactBackPull.ZERO) > w.to + LOOSE || ExactBackPull.high(cross, beside, ExactBackPull.ZERO) < w.from - LOOSE) continue;
            List<double[]> into = w.axis == 0 ? stopsX : stopsZ;
            boolean listed = false;
            for (double[] stop : into) listed |= stop[0] == w.at && stop[1] == w.toward;
            if (!listed) into.add(new double[] {w.at, w.toward});
        }
        for (double[] x : stopsX) {
            pull.blocked(sum, own, t.need, keep, push, creep, ladder, x, null);
            for (double[] z : stopsZ) pull.blocked(sum, own, t.need, keep, push, creep, ladder, x, z);
        }
        for (double[] z : stopsZ) pull.blocked(sum, own, t.need, keep, push, creep, ladder, null, z);
    }

    private List<Wall> walls(FastWorld world, Target t) {
        List<Wall> out = new ArrayList<Wall>();
        double[] low = {ExactBackPull.low(t.need, 0, ExactBackPull.ZERO), ExactBackPull.low(t.need, 1, ExactBackPull.ZERO)};
        double[] high = {ExactBackPull.high(t.need, 0, ExactBackPull.ZERO), ExactBackPull.high(t.need, 1, ExactBackPull.ZERO)};
        int y0 = floor(t.low) - 1;
        int y1 = floor(t.high + HEIGHT + STEP + LOOSE);
        for (int x = floor(low[0] - 1.6); x <= floor(high[0] + 1.6); x++) {
            for (int z = floor(low[1] - 1.6); z <= floor(high[1] + 1.6); z++) {
                for (int y = y0; y <= y1; y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = ProofRuleLines.box(kind, q, x, y, z);
                        if (b[4] <= t.low || b[1] >= t.high + HEIGHT + STEP + LOOSE) continue;
                        for (int axis = 0; axis < 2; axis++) {
                            int side = 2 * axis;
                            int cross = 2 - side;
                            for (int face = 0; face < 2; face++) {
                                double at = face == 0 ? b[side] - HALF : b[side + 3] + HALF;
                                if (at < low[axis] - LOOSE || at > high[axis] + LOOSE) continue;
                                out.add(new Wall(axis, at, face == 0 ? 1.0 : -1.0, b[cross] - HALF, b[cross + 3] + HALF));
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
