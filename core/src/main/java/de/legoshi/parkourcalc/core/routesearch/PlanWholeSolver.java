package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

final class PlanWholeSolver {

    interface Judge {
        boolean lands(int[] keys, float[] yaws);
    }

    static final class Piece {
        final WindowRollout rollout;
        final WindowRows rows;
        PlanCandidate plan;
        int from;
        double[] headings = new double[WindowRollout.MAX_TICKS];

        final PlanWholeSides sides = new PlanWholeSides();

        Piece(WindowScene scene, WindowRows.Target target, FastPlayer origin, PlanWholeWorlds worlds) {
            rollout = new WindowRollout(origin, scene);
            rows = new WindowRows(scene, rollout, target);
            rows.margin = MARGIN;
            rows.stepsFromEdge = true;
            rows.chosen = sides;
            rollout.whole = worlds;
        }
    }

    private static final double MARGIN = 2.0e-5;
    private static final double STILL = 0.005;
    private static final double CLAMPED = 0.15F - 5.0e-10;
    private static final double INSET = 1.0e-4;
    private static final double DRAG = 0.91F;
    private static final double SOLVED = 2.0e-9;
    private static final double[] HOLDS = {3.0, 1.0, 0.3, 0.1, 0.03, 0.01, 0.003, 0.001, 1.0e-4, 1.0e-5, 1.0e-5, 1.0e-5};
    private static final double[] SHORT = {1.0e-3, 1.0e-4, 1.0e-5, 1.0e-5, 1.0e-5};
    private static final int MOST_NODES = Integer.getInteger("pkc.whole.nodes", 200);
    private static final int LEANS = Integer.getInteger("pkc.whole.leans", 8);
    private static final int AHEAD = 3;
    private static final double ASIDE = 0.3;
    private static final double FREE = 1.0e-4;
    private static final double HURRY = 1.0e-6;
    private static final double FAR = 0.5;
    private static final double LAST = 0.999;
    private static final double DEPTH = 1.0e-5;
    private static final double DONE = 3.0e-5;
    private static final double SETTLED = 1.0e-6;
    private static final int OUTER = 4;
    private static final double SAME_MISS = 0.95;
    private static final double FULL = 0.995;
    private static final double PRESSED = 0.98;
    private static final double MOST_TURN = 0.5;
    private static final int TRIES = 8;
    private static final int MOST_STALLS = 12;
    private static final double POLISH_BELOW = 3.0e-4;
    private static final int POLISH_ROUNDS = 200;
    private static final int POLISH_STALL = 60;
    private static final double SINE_CELL = 360.0 / 65536.0;
    private static final double FAILED = Double.MAX_VALUE;

    final PlanWholeChain chain = new PlanWholeChain(WindowRollout.MAX_TICKS);
    double worst;
    int nodes;
    boolean proven;
    private boolean leaf;
    private final List<PlanWholeSides.Choice> fixed = new ArrayList<PlanWholeSides.Choice>();
    String failed;
    private int stop;
    private double least;
    private final List<PlanWholeSides.Choice> kept = new ArrayList<PlanWholeSides.Choice>();
    double[] known;
    long plays;
    private final WindowScene scene;
    private final PlanWholeWorlds worlds;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final Movement189 movement;
    private final List<Piece> pool = new ArrayList<Piece>();
    private final Judge judge;
    private final double[] link = new double[6];
    private final double[] bestX = new double[WindowRollout.MAX_TICKS];
    private final double[] baseX = new double[WindowRollout.MAX_TICKS];
    private final double[] baseZ = new double[WindowRollout.MAX_TICKS];
    private final double[] thrownX = new double[WindowRollout.MAX_TICKS];
    private final double[] thrownZ = new double[WindowRollout.MAX_TICKS];
    private boolean coasting;
    private final double[] bestZ = new double[WindowRollout.MAX_TICKS];
    private int count;
    private int ticks;

    PlanWholeSolver(WindowScene scene, WindowRows.Target target, FastPlayer origin, Judge judge) {
        this.scene = scene;
        this.worlds = new PlanWholeWorlds(scene);
        this.target = target;
        this.origin = origin;
        this.judge = judge;
        this.movement = new Movement189(scene.empty);
    }

    long sims() {
        long sum = 0L;
        for (Piece piece : pool) {
            sum += piece.rollout.ticks;
        }
        return sum;
    }

    void take(List<PlanCandidate> plans) {
        count = plans.size();
        ticks = 0;
        for (int i = 0; i < count; i++) {
            if (pool.size() == i) {
                pool.add(new Piece(scene, target, origin, worlds));
            }
            Piece piece = pool.get(i);
            piece.plan = plans.get(i);
            piece.from = ticks;
            piece.rows.offset = ticks;
            piece.sides.from = ticks;
            piece.sides.made.clear();
            piece.sides.open = false;
            piece.rows.anyMotion = piece.plan.grab != null;
            Arrays.fill(piece.rollout.eased, (byte) 0);
            piece.rollout.realWalls = false;
            if (known != null) {
                System.arraycopy(known, ticks, piece.headings, 0, piece.plan.ticks);
            }
            ticks += piece.plan.ticks;
        }
    }

    boolean begin(List<PlanCandidate> plans) {
        take(plans);
        if (known == null) {
            for (int i = 0; i < count; i++) {
                toward(pool.get(i));
            }
        }
        return play();
    }

    private static void toward(Piece piece) {
        double[][] trail = piece.plan.trail;
        PlanReach.Climb held = piece.plan.held;
        for (int t = 0; t < piece.plan.ticks; t++) {
            double[] to = trail[Math.min(piece.plan.ticks, t + AHEAD)];
            double x = to[0] - trail[t][0];
            double z = to[1] - trail[t][1];
            if (held != null && t < held.release) {
                PlanLadder on = piece.plan.ladder;
                PlanLadder beside = piece.plan.beside;
                boolean turned = beside != null && t >= held.turn;
                x = beside == null ? on.normalX : turned ? beside.normalX + ASIDE * on.normalX : ASIDE * on.normalX + beside.normalX;
                z = beside == null ? on.normalZ : turned ? beside.normalZ + ASIDE * on.normalZ : ASIDE * on.normalZ + beside.normalZ;
            }
            piece.headings[t] = Math.toDegrees(Math.atan2(-x, z));
        }
    }

    int ticks() {
        return ticks;
    }

    private boolean play() {
        plays++;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            if (i > 0) {
                Piece before = pool.get(i - 1);
                piece.rollout.startAt(touching(before.rollout.states[before.plan.ticks], wall(before)));
            }
            if (!piece.rollout.play(piece.plan.plan, piece.headings) || piece.rollout.length != piece.plan.ticks) {
                failed = i + ":" + piece.rollout.player().describe();
                return false;
            }
        }
        return true;
    }

    private static PlanLadder wall(Piece piece) {
        return piece.plan.plan.contact(piece.plan.plan.size() - 1).ladder.plan;
    }

    private FastPlayer touching(FastPlayer end, PlanLadder wall) {
        FastPlayer p = end.copy();
        double[] side = wall.tangent();
        p.posX = wall.normalX != 0 ? p.posX : Math.max(side[0] + INSET, Math.min(side[1] - INSET, p.posX));
        p.posZ = wall.normalZ != 0 ? p.posZ : Math.max(side[0] + INSET, Math.min(side[1] - INSET, p.posZ));
        movement.setPosition(p, wall.normalX != 0 ? wall.wall : p.posX, p.posY, wall.normalZ != 0 ? wall.wall : p.posZ);
        p.motionX = wall.normalX != 0 ? 0.0 : p.motionX;
        p.motionZ = wall.normalZ != 0 ? 0.0 : p.motionZ;
        p.motionY = PlanReach.CLIMB;
        p.collidedHorizontally = true;
        return p;
    }

    private void load(boolean free, boolean planned) {
        chain.n = ticks;
        double moveX = 0.0;
        double moveZ = 0.0;
        double x = 0.0;
        double z = 0.0;
        int t = 0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRollout r = piece.rollout;
            PlanLadder wall = i == 0 ? null : wall(pool.get(i - 1));
            for (int j = 0; j < r.length; j++, t++) {
                FastPlayer a = r.states[j];
                FastPlayer b = r.states[j + 1];
                r.ignoreInertia = free;
                r.link(j, link);
                r.ignoreInertia = false;
                boolean joint = i > 0 && j == 0;
                chain.keepX[t] = joint && wall.normalX != 0 ? 0.0 : 1.0;
                chain.keepZ[t] = joint && wall.normalZ != 0 ? 0.0 : 1.0;
                chain.carryX[t] = joint ? wall.normalX != 0 ? 0.0 : link[2] * carried(a.motionX) : link[0];
                chain.carryZ[t] = joint ? wall.normalZ != 0 ? 0.0 : link[3] * carried(a.motionZ) : link[1];
                chain.pushX[t] = link[2];
                chain.pushZ[t] = link[3];
                chain.nearX[t] = link[4];
                chain.nearZ[t] = link[5];
                chain.radius[t] = Math.sqrt(link[4] * link[4] + link[5] * link[5]);
                boolean ladder = (b.medium & Movement189.MEDIUM_LADDER) != 0;
                if (!free && ladder && Math.abs(b.posX - a.posX) >= CLAMPED) {
                    chain.carryX[t] = 0.0;
                    chain.pushX[t] = 0.0;
                }
                if (!free && ladder && Math.abs(b.posZ - a.posZ) >= CLAMPED) {
                    chain.carryZ[t] = 0.0;
                    chain.pushZ[t] = 0.0;
                }
                chain.slides[t] = ladder;
                if (planned && piece.plan.held != null && j < piece.plan.held.release) {
                    climbing(piece, j, t, link);
                }
                if (t == 0) {
                    chain.freeX[0] = a.posX;
                    chain.freeZ[0] = a.posZ;
                }
                moveX = chain.carryX[t] * moveX + chain.pushX[t] * chain.nearX[t];
                moveZ = chain.carryZ[t] * moveZ + chain.pushZ[t] * chain.nearZ[t];
                x = chain.keepX[t] * x + moveX;
                z = chain.keepZ[t] * z + moveZ;
                chain.freeX[t + 1] = b.posX - x;
                chain.freeZ[t + 1] = b.posZ - z;
            }
        }
    }

    private void coast(Node node) {
        System.arraycopy(baseX, 0, chain.carryX, 0, ticks);
        System.arraycopy(baseZ, 0, chain.carryZ, 0, ticks);
        System.arraycopy(thrownX, 0, chain.pushX, 0, ticks);
        System.arraycopy(thrownZ, 0, chain.pushZ, 0, ticks);
        FastPlayer start = pool.get(0).rollout.states[0];
        chain.freeX[0] = start.posX;
        chain.freeZ[0] = start.posZ;
        double x = 0.0;
        double z = 0.0;
        for (int t = 0; t < ticks; t++) {
            x = t == 0 ? start.motionX : chain.carryX[t] * x;
            z = t == 0 ? start.motionZ : chain.carryZ[t] * z;
            for (Node at = node; at.before != null; at = at.before) {
                PlanWholeSides.Choice c = at.choice;
                if (c.rect == null && c.tick == t) {
                    if (c.side < PlanWholeSides.NORTH) {
                        chain.carryX[t] = 0.0;
                        chain.pushX[t] = 0.0;
                        x = c.side == PlanWholeSides.WEST ? -PlanWholeChain.SLIDE : PlanWholeChain.SLIDE;
                    } else {
                        chain.carryZ[t] = 0.0;
                        chain.pushZ[t] = 0.0;
                        z = c.side == PlanWholeSides.NORTH ? -PlanWholeChain.SLIDE : PlanWholeChain.SLIDE;
                    }
                }
            }
            chain.freeX[t + 1] = chain.keepX[t] == 0.0 ? walls(t).posX : chain.freeX[t] + x;
            chain.freeZ[t + 1] = chain.keepZ[t] == 0.0 ? walls(t).posZ : chain.freeZ[t] + z;
        }
    }

    private FastPlayer walls(int t) {
        for (int i = count - 1; i >= 0; i--) {
            Piece piece = pool.get(i);
            if (t >= piece.from) {
                return piece.rollout.states[t - piece.from + 1];
            }
        }
        throw new IllegalStateException("no piece at " + t);
    }

    private PlanWholeSides.Choice tooFast() {
        for (int t = 1; coasting && t < ticks; t++) {
            if (chain.slides[t]) {
                double x = chain.pushX[t] == 0.0 ? 0.0 : chain.placeX[t + 1] - chain.placeX[t];
                double z = chain.pushZ[t] == 0.0 ? 0.0 : chain.placeZ[t + 1] - chain.placeZ[t];
                if (Math.max(Math.abs(x), Math.abs(z)) > PlanWholeChain.SLIDE - HURRY) {
                    return new PlanWholeSides.Choice(t, null, Math.abs(x) > Math.abs(z) ? x < 0.0 ? PlanWholeSides.WEST : PlanWholeSides.EAST : z < 0.0 ? PlanWholeSides.NORTH : PlanWholeSides.SOUTH);
                }
            }
        }
        return null;
    }

    private void climbing(Piece piece, int j, int t, double[] link) {
        PlanLadder on = piece.plan.ladder;
        PlanLadder beside = piece.plan.beside;
        boolean turned = beside != null && j >= piece.plan.held.turn;
        boolean fixedX = (turned ? beside : on).normalX != 0;
        chain.pushX[t] = fixedX ? 0.0 : 1.0;
        chain.pushZ[t] = fixedX ? 1.0 : 0.0;
        chain.carryX[t] = fixedX ? 0.0 : link[0] == 0.0 ? DRAG : link[0];
        chain.carryZ[t] = !fixedX ? 0.0 : link[1] == 0.0 ? DRAG : link[1];
        if (j == 0) {
            chain.carryX[t] = fixedX ? 0.0 : DRAG;
            chain.carryZ[t] = fixedX ? DRAG : 0.0;
        }
        if (turned && fixedX) {
            chain.keepX[t] = 0.0;
        } else if (turned) {
            chain.keepZ[t] = 0.0;
        }
    }

    private static double carried(double motion) {
        return Math.abs(motion) < STILL ? 0.0 : DRAG;
    }

    private double collect() {
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            piece.sides.forget();
            piece.rows.collect(piece.plan.plan);
            keepOnRungs(piece);
            sum += piece.rows.cost();
        }
        return sum;
    }

    private static void keepOnRungs(Piece piece) {
        if (piece.plan.held == null) {
            return;
        }
        PlanLadder ladder = piece.plan.ladder;
        double[] cell = ladder.column();
        PlanLadder beside = piece.plan.beside;
        for (int t = 1; beside != null && t < Math.min(piece.plan.held.turn, piece.plan.ticks); t++) {
            FastPlayer p = piece.rollout.states[t];
            piece.rows.add(t, beside.normalX, beside.normalZ, beside.normalX != 0 ? beside.normalX * (p.posX - beside.wall) - piece.rows.margin : beside.normalZ * (p.posZ - beside.wall) - piece.rows.margin);
        }
        for (int t = 1; t <= Math.min(piece.plan.held.release, piece.plan.ticks - 1); t++) {
            FastPlayer p = piece.rollout.states[t];
            if (ladder.normalX == 0 || piece.plan.beside != null) {
                piece.rows.add(t, -1, 0, cell[0] - p.posX);
                piece.rows.add(t, 1, 0, p.posX - cell[1]);
            }
            if (ladder.normalZ == 0 || piece.plan.beside != null) {
                piece.rows.add(t, 0, -1, cell[2] - p.posZ);
                piece.rows.add(t, 0, 1, p.posZ - cell[3]);
            }
        }
    }

    private void limits() {
        chain.open();
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRows rows = piece.rows;
            for (int k = 0; k < rows.count; k++) {
                if (rows.lead[k] != 0.0) {
                    continue;
                }
                FastPlayer p = piece.rollout.states[rows.tick[k]];
                boolean alongX = rows.normalX[k] != 0.0;
                double normal = alongX ? rows.normalX[k] : rows.normalZ[k];
                chain.limit(piece.from + rows.tick[k], alongX, normal > 0.0, normal * (alongX ? p.posX : p.posZ) - rows.value[k]);
            }
        }
    }

    private void place() {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int t = 1; t <= piece.plan.ticks; t++) {
                piece.rollout.states[t].posX = chain.placeX[piece.from + t];
                piece.rollout.states[t].posZ = chain.placeZ[piece.from + t];
            }
            if (i + 1 < count) {
                PlanLadder wall = wall(piece);
                FastPlayer next = pool.get(i + 1).rollout.states[0];
                next.posX = wall.normalX != 0 ? wall.wall : chain.placeX[piece.from + piece.plan.ticks];
                next.posZ = wall.normalZ != 0 ? wall.wall : chain.placeZ[piece.from + piece.plan.ticks];
            }
        }
    }

    double relax() {
        return relax(Math.sqrt(FAILED));
    }

    double relax(double most) {
        double best = FAILED;
        nodes = 0;
        least = FAILED;
        kept.clear();
        for (int outer = 0; outer < OUTER; outer++) {
            if (!play()) {
                return best;
            }
            coasting = outer == 0 && known == null;
            load(coasting, true);
            System.arraycopy(chain.carryX, 0, baseX, 0, ticks);
            System.arraycopy(chain.carryZ, 0, baseZ, 0, ticks);
            System.arraycopy(chain.pushX, 0, thrownX, 0, ticks);
            System.arraycopy(chain.pushZ, 0, thrownZ, 0, ticks);
            opened(true);
            fixed.clear();
            fixed.addAll(kept);
            choose(new Node(null, null));
            collect();
            chain.afresh();
            if (coasting) {
                chain.follow();
                place();
                collect();
            }
            least = most * most;
            stop = nodes + MOST_NODES;
            leaf = false;
            branch(settle(HOLDS));
            double miss = Math.sqrt(least);
            if (!leaf) {
                opened(false);
                return best;
            }
            for (Piece piece : pool) {
                piece.sides.made.clear();
            }
            for (PlanWholeSides.Choice c : kept) {
                pieceAt(c.tick).sides.made.add(c);
            }
            opened(false);
            boolean done = miss > SAME_MISS * best || miss < DONE;
            best = Math.min(best, miss);
            for (int i = 0; i < count; i++) {
                steer(pool.get(i), 0);
            }
            if (done) {
                break;
            }
        }
        return best;
    }

    private void opened(boolean open) {
        for (int i = 0; i < count; i++) {
            pool.get(i).sides.open = open;
        }
    }

    private Piece pieceAt(int tick) {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            if (tick <= piece.from + piece.plan.ticks) {
                return piece;
            }
        }
        throw new IllegalStateException("no piece at " + tick);
    }

    private static final class Node {
        final Node before;
        final PlanWholeSides.Choice choice;
        final int depth;
        double cost;
        double[] thrustX;
        double[] thrustZ;
        PlanWholeSides.Choice[] children;

        Node(Node before, PlanWholeSides.Choice choice) {
            this.before = before;
            this.choice = choice;
            this.depth = before == null ? 0 : before.depth + 1;
        }
    }

    private void branch(double cost) {
        PriorityQueue<Node> open = new PriorityQueue<Node>(16, (a, b) -> a.cost != b.cost ? Double.compare(a.cost, b.cost) : b.depth - a.depth);
        look(new Node(null, null), cost, open);
        proven = false;
        while (!open.isEmpty()) {
            if (nodes >= stop) {
                return;
            }
            Node node = open.poll();
            if (node.cost > least || least < DONE * DONE) {
                break;
            }
            for (PlanWholeSides.Choice c : node.children) {
                Node next = new Node(node, c);
                choose(next);
                System.arraycopy(node.thrustX, 0, chain.thrustX, 0, ticks);
                System.arraycopy(node.thrustZ, 0, chain.thrustZ, 0, ticks);
                chain.follow();
                place();
                collect();
                look(next, settle(HOLDS), open);
                if (least < DONE * DONE) {
                    break;
                }
            }
        }
        proven = true;
    }

    private void choose(Node node) {
        for (int i = 0; i < count; i++) {
            pool.get(i).sides.made.clear();
        }
        for (PlanWholeSides.Choice c : fixed) {
            pieceAt(c.tick).sides.made.add(c);
        }
        for (Node at = node; at.before != null; at = at.before) {
            if (at.choice.rect != null) {
                pieceAt(at.choice.tick).sides.made.add(at.choice);
            }
        }
        if (coasting) {
            coast(node);
        }
    }

    private void look(Node node, double cost, PriorityQueue<Node> open) {
        nodes++;
        if (Boolean.getBoolean("pkc.whole.tree")) {
            StringBuilder b = new StringBuilder("node " + Math.sqrt(cost));
            for (Node a = node; a.before != null; a = a.before) {
                b.append(" ").append(a.choice.tick).append("WENS".charAt(a.choice.side)).append(a.choice.rect == null ? "fast" : String.format("%.2f/%.2f/%.2f/%.2f", a.choice.rect[0] % 100, a.choice.rect[1] % 100, a.choice.rect[2] % 100, a.choice.rect[3] % 100));
            }
            for (int i = 0; i < count; i++) {
                b.append(" | deep ").append(pool.get(i).sides.deepest).append("@").append(pool.get(i).sides.deepestTick);
            }
            System.out.println(b + trace());
        }
        if (cost >= least) {
            PlanWholeSides.Choice hurried = cost < FAR * FAR ? tooFast() : null;
            if (hurried != null) {
                node.cost = LAST * least;
                node.thrustX = Arrays.copyOf(chain.thrustX, ticks);
                node.thrustZ = Arrays.copyOf(chain.thrustZ, ticks);
                node.children = new PlanWholeSides.Choice[]{hurried};
                open.add(node);
            }
            return;
        }
        PlanWholeSides deepest = null;
        for (int i = 0; i < count; i++) {
            PlanWholeSides sides = pool.get(i).sides;
            if (sides.deepest > DEPTH && (deepest == null || sides.deepest > deepest.deepest)) {
                deepest = sides;
            }
        }
        PlanWholeSides.Choice fast = cost > DONE * DONE ? tooFast() : null;
        if (deepest == null) {
            least = cost;
            leaf = true;
            kept.clear();
            for (int i = 0; i < count; i++) {
                kept.addAll(pool.get(i).sides.made);
            }
            System.arraycopy(chain.thrustX, 0, bestX, 0, ticks);
            System.arraycopy(chain.thrustZ, 0, bestZ, 0, ticks);
            if (fast == null) {
                return;
            }
        }
        node.cost = cost < FREE * FREE ? 0.0 : cost;
        node.thrustX = Arrays.copyOf(chain.thrustX, ticks);
        node.thrustZ = Arrays.copyOf(chain.thrustZ, ticks);
        node.children = deepest == null ? new PlanWholeSides.Choice[0] : deepest.children();
        if (fast != null) {
            node.children = Arrays.copyOf(node.children, node.children.length + 1);
            node.children[node.children.length - 1] = fast;
        }
        open.add(node);
    }

    private double settle(double[] holds) {
        double cost = FAILED;
        for (int pass = 0; pass < holds.length; pass++) {
            limits();
            chain.hold = holds[pass];
            double inside = chain.relax();
            place();
            cost = collect();
            for (int j = 0; j < ticks; j++) {
                cost += chain.over(j);
            }
            cost = Math.max(cost, 0.0);
            if (pass >= holds.length - 4 && Math.abs(cost - inside) < SETTLED * SETTLED || pass > 0 && cost < SETTLED * SETTLED) {
                break;
            }
        }
        return cost;
    }

    private void steer(Piece piece, int lean) {
        int side = lean % 2 == 0 ? 1 : -1;
        int same = 0;
        for (int j = 0; j < piece.plan.ticks; j++) {
            int t = piece.from + j;
            double radius = chain.radius[t];
            if (radius <= 0.0) {
                continue;
            }
            double x = bestX[t];
            double z = bestZ[t];
            boolean stopsX = chain.pushX[t] == 0.0;
            boolean stopsZ = chain.pushZ[t] == 0.0;
            if (stopsX && stopsZ) {
                continue;
            }
            if (stopsX || stopsZ) {
                double free = Math.max(-PRESSED * radius, Math.min(PRESSED * radius, stopsX ? z : x));
                double press = Math.copySign(Math.sqrt(radius * radius - free * free), stopsX ? chain.nearX[t] : chain.nearZ[t]);
                piece.headings[j] = Math.toDegrees(stopsX ? Math.atan2(-press, free) : Math.atan2(-free, press));
                continue;
            }
            double length = Math.sqrt(x * x + z * z);
            double heading = Math.toDegrees(Math.atan2(-x, z));
            if (length < FULL * radius) {
                heading += side * Math.toDegrees(Math.acos(length / radius));
                same++;
                if (same > lean / 2) {
                    side = -side;
                    same = 0;
                }
            }
            piece.headings[j] = heading;
        }
    }

    private double most() {
        double out = 0.0;
        for (int i = 0; i < count; i++) {
            out = Math.max(out, pool.get(i).rows.worst());
        }
        return out;
    }

    private double measured() {
        return play() ? collect() : FAILED;
    }

    private double[] all() {
        double[] out = new double[ticks];
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(piece.headings, 0, out, piece.from, piece.plan.ticks);
        }
        return out;
    }

    private void set(double[] headings) {
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(headings, piece.from, piece.headings, 0, piece.plan.ticks);
        }
    }

    private void rows(double beyond) {
        chain.rows = 0;
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            WindowRows rows = piece.rows;
            for (int k = 0; k < rows.count; k++) {
                double back = rows.lead[k];
                chain.row(piece.from + rows.tick[k], rows.normalX[k] * (1.0 - back), rows.normalX[k] * back,
                        rows.normalZ[k] * (1.0 - back), rows.normalZ[k] * back, rows.value[k] + (rows.value[k] > 0.0 ? beyond : 0.0));
            }
        }
    }

    boolean land(int most) {
        double nearest = FAILED;
        for (int lean = 0; lean < LEANS; lean++) {
            for (int i = 0; i < count; i++) {
                steer(pool.get(i), lean);
            }
            if (descend(most)) {
                return true;
            }
            nearest = Math.min(nearest, worst);
        }
        worst = nearest;
        return false;
    }

    boolean touchAt(int tick) {
        for (int i = 0; i + 1 < count; i++) {
            if (tick == pool.get(i + 1).from) {
                return true;
            }
        }
        return false;
    }

    FastPlayer at(int tick) {
        Piece piece = pieceAt(tick);
        return piece.rollout.states[tick - piece.from];
    }

    boolean descend(int most) {
        double cost = measured();
        worst = FAILED;
        if (cost == FAILED) {
            return false;
        }
        double[] best = all();
        double damping = 1.0e-4;
        int stalls = 0;
        for (int round = 0; round < most; round++) {
            if (most() <= SOLVED) {
                if (lands()) {
                    worst = 0.0;
                    return true;
                }
                worst = most();
                return false;
            }
            load(false, false);
            rows(0.0);
            boolean gained = false;
            for (int attempt = 0; attempt < TRIES && !gained; attempt++) {
                set(turned(best, chain.headings(damping)));
                double now = measured();
                if (now < cost * (1.0 - 1.0e-6)) {
                    stalls = now > 0.98 * cost ? stalls + 1 : 0;
                    cost = now;
                    best = all();
                    damping = Math.max(1.0e-9, 0.2 * damping);
                    gained = true;
                } else {
                    damping *= 6.0;
                }
            }
            if (!gained || stalls > MOST_STALLS) {
                set(best);
                measured();
                break;
            }
        }
        worst = most();
        return worst <= SOLVED ? lands() : worst < POLISH_BELOW && polish();
    }

    private static double[] turned(double[] from, double[] step) {
        double most = 0.0;
        for (double v : step) {
            most = Math.max(most, Math.abs(v));
        }
        double scale = most > MOST_TURN ? MOST_TURN / most : 1.0;
        double[] out = from.clone();
        for (int j = 0; j < out.length; j++) {
            out[j] += Math.toDegrees(scale * step[j]);
        }
        return out;
    }

    private void margins(double margin) {
        for (int i = 0; i < count; i++) {
            pool.get(i).rows.margin = margin;
        }
    }

    private boolean polish() {
        margins(0.0);
        try {
            double[] best = all();
            double cost = measured();
            Random random = new Random(7L);
            int since = 0;
            for (int round = 0; round < POLISH_ROUNDS && since < POLISH_STALL; round++) {
                if (most() <= SOLVED) {
                    boolean landed = lands();
                    worst = landed ? 0.0 : worst;
                    return landed;
                }
                if (round % 3 != 2) {
                    load(false, false);
                    rows(1.0e-7 + random.nextDouble() * 5.0e-6);
                    set(turned(best, chain.headings(1.0e-7)));
                } else {
                    double[] next = best.clone();
                    for (int i = random.nextInt(3); i >= 0; i--) {
                        next[random.nextInt(ticks)] += (random.nextInt(9) - 4) * SINE_CELL * (random.nextInt(3) == 0 ? 20.0 : 1.0);
                    }
                    set(next);
                }
                double now = measured();
                if (now < cost) {
                    cost = now;
                    best = all();
                    worst = Math.min(worst, most());
                    since = 0;
                } else {
                    since++;
                    set(best);
                    measured();
                }
            }
            return false;
        } finally {
            margins(MARGIN);
        }
    }

    private boolean lands() {
        int[] keys = new int[ticks];
        float[] yaws = new float[ticks];
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            System.arraycopy(piece.rollout.keys, 0, keys, piece.from, piece.plan.ticks);
            System.arraycopy(piece.rollout.yaws, 0, yaws, piece.from, piece.plan.ticks);
        }
        return judge.lands(keys, yaws);
    }

    String trace() {
        StringBuilder out = new StringBuilder();
        if (Boolean.getBoolean("pkc.whole.trace")) {
            place();
            for (int t = 0; t <= ticks; t++) {
                FastPlayer p = at(t);
                out.append(String.format(java.util.Locale.ROOT, "\n%d %.4f %.4f %.4f u %.4f/%.4f", t, p.posX, p.posY, p.posZ, t < ticks ? Math.hypot(chain.thrustX[t], chain.thrustZ[t]) : 0.0, t < ticks ? chain.radius[t] : 0.0));
                for (PlanWholeSides.Choice c : kept) {
                    if (c.tick == t) {
                        out.append(" ").append("WENS".charAt(c.side)).append(java.util.Arrays.toString(c.rect));
                    }
                }
            }
        }
        for (int i = 0; i < count; i++) {
            Piece piece = pool.get(i);
            for (int k = 0; k < piece.rows.count; k++) {
                if (piece.rows.value[k] > 1.0e-4) {
                    out.append(String.format(java.util.Locale.ROOT, " [%d: %s%s %.4f]", piece.from + piece.rows.tick[k], piece.rows.normalX[k] != 0.0 ? "x" : "z",
                            piece.rows.normalX[k] + piece.rows.normalZ[k] > 0.0 ? "<" : ">", piece.rows.value[k]));
                }
            }
        }
        return out.toString();
    }
}
