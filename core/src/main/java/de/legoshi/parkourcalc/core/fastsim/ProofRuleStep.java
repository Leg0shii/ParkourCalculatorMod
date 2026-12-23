package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

final class ProofRuleStep {

    private static final double HALF = ProofRuleLines.HALF;
    private static final double HEIGHT = 1.8F;
    private static final double LOW = 1.65F;
    private static final double FALL = 0.081D;
    private static final double EITHER = 2.0e-5;
    private static final int TALL = 1;
    private static final int SHORT = 2;
    static final boolean CROUCH_ALWAYS = Boolean.getBoolean("pkc.proof.crouch");
    private static final double STEP = 0.6F;
    private static final boolean STEP_HIDES = !"false".equals(System.getProperty("pkc.proof.stephides"));
    static final boolean EXACT_HITS = !"false".equals(System.getProperty("pkc.proof.exacthits"));
    private static final double SLACK = 1.0e-7;
    private static final double INNER = 1.0e-8;
    private static final double FASTEST = 0.6F * 0.91F * (0.6F * 0.91F) * (0.6F * 0.91F);
    private static final double SINE = 1.00006;
    private static final double SLIP = 1.0002;
    private static final double SNEAK_INPUT = Math.sqrt(2.0) * 0.3 * 0.98 * 1.000001;
    private static final double BOOST = 0.2F;
    private static final int LEAP = ProofNode.LEAP;
    private static final double AIR = (float) ((double) 0.02F + (double) 0.02F * 0.3D);
    private static final double WALK_AIR = 0.02F;
    private static final double SNEAK_BACK = 0.0501;
    private static final double[] FREE = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};

    private final ProofRules rules;
    private final ProofNode node;
    private final Consumer<ProofNode> out;
    private final FastWorld world;
    private ProofRuleLines[] lines;
    private final List<double[]> boxes = new ArrayList<double[]>();
    private final double[] placeLow = new double[2];
    private final double[] placeHigh = new double[2];
    private final double[] nextLow = new double[2];
    private final double[] nextHigh = new double[2];
    private final double[] from = new double[2];
    private final int[] cells = new int[2];
    private final List<Held> held = new ArrayList<Held>();
    private final Map<String, ProofRuleSpread> spreads = new HashMap<String, ProofRuleSpread>();
    private double[] reachLow;
    private double[] reachHigh;
    private double[] baseX;
    private double baseLow;
    private double baseHigh;
    private int pace;
    private ProofSet crept;
    private int backs = 15;
    private double[] past;
    private ProofRuleSpread whole;
    private boolean floating;
    private double feet;
    private double head;
    private double friction;
    private boolean slime;
    private final ExactBlocksGame game;
    private boolean crouched;
    private boolean crouching;
    private boolean ceiling;
    private boolean special;
    private boolean slower;
    private boolean strolls;
    private boolean sprung;
    private boolean web;
    private boolean bounced;
    private ExactWater.Medium medium = ExactWater.DRY;
    private double[] entry;
    private ExactWater.Run hop;
    private boolean own;
    private double thrown;
    private double turns;
    private double byV;
    private double keepV;
    private int branch;

    private static final class Branch {
        final ProofSet set;
        final int gait;

        Branch(ProofSet set, int gait) {
            this.set = set;
            this.gait = gait;
        }
    }

    private static final class Part {
        final ProofSet set;
        final int cell;
        final double rep;
        final double stop;
        final int side;

        Part(ProofSet set, int cell, double rep, double stop, int side) {
            this.set = set;
            this.cell = cell;
            this.rep = rep;
            this.stop = stop;
            this.side = side;
        }

        boolean free() {
            return side == 0;
        }

        boolean noFurther(double wall) {
            return side > 0 ? stop <= wall : side < 0 && stop >= wall;
        }
    }

    private static final class Held {
        final double[][] both;
        final Part x;
        final Part z;
        final double low;
        final double high;
        final double after;
        final boolean ground;
        final double[] past;
        int backs;

        Held(double[][] both, Part x, Part z, double low, double high, double after, boolean ground, int backs, double[] past) {
            this.both = both;
            this.backs = backs;
            this.past = past;
            this.x = x;
            this.z = z;
            this.low = low;
            this.high = high;
            this.after = after;
            this.ground = ground;
        }

        boolean same(Part ox, Part oz, double otherLow, double otherAfter, boolean otherGround) {
            return x.cell == ox.cell && z.cell == oz.cell && x.side == ox.side && z.side == oz.side
                    && low == otherLow && after == otherAfter && ground == otherGround;
        }
    }

    ProofRuleStep(ProofRules rules, ProofNode node, Consumer<ProofNode> out) {
        this.rules = rules;
        this.game = rules.game;
        this.node = node;
        this.out = out;
        this.world = rules.worldAt(node.tick);
    }

    static boolean strolled(int gait) {
        return (gait / LEAP & 15) == 1;
    }

    void run() {
        ProofSet set = node.set;
        range(set);
        double[] region = rules.region;
        double room = ProofRules.PAD - 2;
        if (placeLow[0] < region[0] - room || placeLow[1] < region[2] - room || placeHigh[0] > region[3] + room || placeHigh[1] > region[5] + room
                || node.y < region[1] - room || node.y > region[4] + room) {
            rules.leftRegion = true;
            rules.unsupported = true;
            return;
        }
        feet = node.y;
        crouched = game.lowSneak && node.crouched();
        head = node.y + (crouched ? LOW : HEIGHT);
        cutLines(set);
        ProofTiles.Tile tile = rules.tile(node);
        int[] first = new int[2];
        int[] last = new int[2];
        for (int axis = 0; axis < 2; axis++) {
            ProofRuleLines own = lines[axis];
            double low = Math.max(placeLow[axis], tile.low(axis));
            double high = Math.min(placeHigh[axis], tile.high(axis));
            if (low > high) low = high = Math.max(tile.low(axis), Math.min(tile.high(axis), (low + high) / 2));
            first[axis] = 0;
            while (first[axis] < own.cells() - 1 && own.high(first[axis]) <= Math.max(tile.low(axis) + INNER, low - INNER)) first[axis]++;
            last[axis] = own.cells() - 1;
            while (last[axis] > first[axis] && own.low(last[axis]) >= Math.min(tile.high(axis) - INNER, high + INNER)) last[axis]--;
        }
        for (int x = first[0]; x <= last[0]; x++) {
            ProofSet strip = first[0] == last[0] ? set : set.cutPlace(0, lines[0].low(x) - SLACK, lines[0].high(x) + SLACK);
            if (strip == null) continue;
            for (int z = first[1]; z <= last[1]; z++) {
                ProofSet piece = first[1] == last[1] ? strip : strip.cutPlace(1, lines[1].low(z) - SLACK, lines[1].high(z) + SLACK);
                if (piece == null) continue;
                cells[0] = x;
                cells[1] = z;
                start(piece, tile);
            }
        }
    }

    private void range(ProofSet set) {
        for (int axis = 0; axis < 2; axis++) {
            placeLow[axis] = -set.support(axis == 0 ? -1 : 0, axis == 0 ? 0 : -1, 0);
            placeHigh[axis] = set.support(axis == 0 ? 1 : 0, axis == 0 ? 0 : 1, 0);
        }
    }

    private void cutLines(ProofSet set) {
        double push = AIR;
        double leap = 0.0;
        if (node.ground) {
            push = walkSpeed() * (1.0D + 0.30000001192092896D) * (0.16277136F / FASTEST) + BOOST;
            leap = leap();
        }
        push = push * SINE + 0.005D + 1.0e-6 + (rules.water == null ? 0.0D : ExactWater.FLOW);
        double[] from = placeLow.clone();
        double[] to = placeHigh.clone();
        for (int axis = 0; axis < 2; axis++) {
            from[axis] = Math.min(from[axis], low(set, axis)) - push;
            to[axis] = Math.max(to[axis], high(set, axis)) + push;
        }
        double fall = Math.min(node.vy, 0.0D);
        double flow = rules.water == null ? 0.0D : ExactWater.FLOW + ExactWater.SWIM;
        fall -= flow;
        double least = node.ground ? Math.min(feet - 1.0D, feet + fall) : feet + fall;
        double most = feet + HEIGHT + Math.max(leap, Math.max(node.vy, 0.0D)) + flow;
        boolean step = node.ground;
        if (!step && fall < 0.0D) {
            for (int x = floor(from[0] - HALF); x <= floor(to[0] + HALF) && !step; x++) {
                for (int z = floor(from[1] - HALF); z <= floor(to[1] + HALF) && !step; z++) {
                    for (int y = floor(least - SLACK) - 1; y <= floor(feet + SLACK) && !step; y++) {
                        BlockKind kind = world.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            double top = y + kind.boxes[q * 6 + 4];
                            if (top >= least - SLACK && top <= feet + SLACK) step = true;
                        }
                    }
                }
            }
        }
        if (step) most = Math.max(most, feet + HEIGHT + STEP);
        lines = rules.tiles.near(from, to, feet, least, most, node.ground);
    }

    private double leap() {
        return ExactBlocksEffects.leap(rules.constants.jumpBoost);
    }

    private void start(ProofSet set, ProofTiles.Tile tile) {
        range(set);
        for (int axis = 0; axis < 2; axis++) {
            ProofRuleLines own = lines[axis];
            double a = Math.max(own.low(cell(axis)), tile.low(axis));
            double b = Math.min(own.high(cell(axis)), tile.high(axis));
            from[axis] = ProofRuleLines.within(a, b, placeLow[axis], placeHigh[axis]);
        }
        FastWorld before = rules.worldAt(Math.max(0, node.tick - 1));
        if (node.tick == 0) {
            tick(set, rules.constants.inWeb);
            return;
        }
        if (!ExactBlocks.webNear(before, placeLow[0], placeHigh[0], placeLow[1], placeHigh[1], feet, feet + HEIGHT)) {
            tick(set, false);
            return;
        }
        double[] cutsX = ExactBlocks.strips(Math.max(lines[0].low(cell(0)), placeLow[0] - SLACK), Math.min(lines[0].high(cell(0)), placeHigh[0] + SLACK));
        double[] cutsZ = ExactBlocks.strips(Math.max(lines[1].low(cell(1)), placeLow[1] - SLACK), Math.min(lines[1].high(cell(1)), placeHigh[1] + SLACK));
        List<List<ProofSet>> both = Arrays.<List<ProofSet>>asList(new ArrayList<ProofSet>(1), new ArrayList<ProofSet>(1));
        for (int i = 0; i + 1 < cutsX.length; i++) {
            ProofSet row = cutsX.length > 2 ? set.cutPlace(0, cutsX[i] - SLACK, cutsX[i + 1] + SLACK) : set;
            if (row == null) continue;
            for (int j = 0; j + 1 < cutsZ.length; j++) {
                ProofSet part = cutsZ.length > 2 ? row.cutPlace(1, cutsZ[j] - SLACK, cutsZ[j + 1] + SLACK) : row;
                if (part == null) continue;
                double midX = (cutsX[i] + cutsX[i + 1]) / 2;
                double midZ = (cutsZ[j] + cutsZ[j + 1]) / 2;
                boolean tall = ExactBlocks.sticks(before, midX, midZ, feet, feet + HEIGHT);
                boolean small = game.lowSneak ? ExactBlocks.sticks(before, midX, midZ, feet, feet + LOW) : tall;
                for (int side = 0; side < 2; side++) {
                    if (tall != (side == 1) && small != (side == 1)) continue;
                    List<ProofSet> parts = both.get(side);
                    if (parts.isEmpty() || part instanceof ExactLandSet) parts.add(part.copy());
                    else parts.get(0).join(part);
                }
            }
        }
        for (int side = 0; side < 2; side++) {
            for (ProofSet one : both.get(side)) {
                range(one);
                tick(one, side == 1);
            }
        }
    }

    private void tick(ProofSet set, boolean web) {
        this.web = web;
        if (rules.buried.any() && rules.buried.pushed(world, placeLow, placeHigh, feet)) rules.unsupported = true;
        if (!touchesMedium(from[0], from[1], feet, head)) {
            if (rules.heightMode != ExactHeights.LIFTED) dry(set);
            return;
        }
        if (rules.water == null) {
            rules.unsupported = true;
            return;
        }
        double[] cellX = {lines[0].low(cell(0)), lines[0].high(cell(0))};
        double[] cellZ = {lines[1].low(cell(1)), lines[1].high(cell(1))};
        for (ExactWater.Piece piece : rules.water.pieces(world, set, cellX, cellZ, placeLow.clone(), placeHigh.clone(), feet, head - feet)) {
            if (rules.heightMode == (piece.medium.wet() ? ExactHeights.DRY : ExactHeights.LIFTED)) continue;
            medium = piece.medium;
            range(piece.set);
            if (medium.wet()) swim(piece.set);
            else dry(piece.set);
            medium = ExactWater.DRY;
        }
    }

    private void swim(ProofSet set) {
        friction = medium.keep;
        ProofSet carried = medium.flows() ? set.push(ExactWater.FLOW * SINE) : set;
        double vy = node.vy + medium.flow[1];
        vy = game.cut(vy);
        double sneakPush = ExactWater.THRUST * SNEAK_INPUT;
        pace = ExactLandStep.WALKS;
        if (rules.heightMode == ExactHeights.LIFTED) {
            own = true;
            for (Branch part : stopped(carried)) {
                branch = part.gait;
                go(part.set, ExactWater.THRUST, sneakPush, node.vy, false);
            }
            return;
        }
        own = vy != 0.0D;
        for (Branch part : stopped(carried)) {
            branch = part.gait;
            go(part.set, ExactWater.THRUST, sneakPush, vy, false);
            go(part.set, ExactWater.THRUST, sneakPush, vy + ExactWater.SWIM, false);
        }
    }

    private void dry(ProofSet set) {
        boolean ladder = game.climbs(world, floor(from[0]), floor(feet), floor(from[1]));
        float keep = 0.91F;
        double walk = 0;
        double stroll = 0;
        if (node.ground) {
            keep = at(from[0], floor(feet) - 1, from[1]).slipperiness * 0.91F;
            stroll = walkSpeed() * (0.16277136F / (keep * keep * keep));
            walk = node.contact() ? stroll : stroll * (1.0D + 0.30000001192092896D);
        }
        friction = (double) keep;
        double vy = game.cut(node.vy);
        double push = node.ground ? walk : node.slow() ? WALK_AIR : AIR;
        double sneakPush = (node.ground ? stroll : push) * SNEAK_INPUT;
        for (Branch part : stopped(set)) {
            branch = part.gait;
            own = vy != 0.0D;
            int usual = node.ground && !node.contact() ? ExactLandStep.RUNS : node.ground || node.slow() ? ExactLandStep.WALKS : ExactLandStep.ANY;
            pace = usual;
            go(part.set, push, sneakPush, vy, ladder);
            if (node.ground) {
                own = false;
                double straight = BOOST + 0.98 * push;
                double side = Math.sqrt(BOOST * BOOST + push * push + 2 * BOOST * push * Math.sqrt(0.5));
                if (rules.branches && rules.sectors > 2 && rules.modes == null && !node.contact() && !(set instanceof ProofBox)) {
                    branch = part.gait + LEAP;
                    strolls = true;
                    pace = ExactLandStep.WALKS;
                    go(part.set, stroll, sneakPush, leap(), ladder);
                    strolls = false;
                    sprung = true;
                    for (int i = 0; i < rules.sectors; i++) {
                        branch = part.gait + LEAP * (i + 2);
                        leap(part.set, new ExactSector(Math.min(straight, side) / SLIP, Math.max(straight, side) * SINE + 1.0e-9, i, rules.sectors), ladder);
                    }
                    sprung = false;
                    continue;
                }
                sprung = !node.contact();
                pace = sprung ? ExactLandStep.ANY : ExactLandStep.WALKS;
                go(part.set, node.contact() ? push : Math.max(push, Math.max(straight, side)), sneakPush, leap(), ladder);
                sprung = false;
            }
        }
    }

    private static final boolean APART = Boolean.getBoolean("pkc.proof.apart");

    private List<Branch> stopped(ProofSet set) {
        if (!rules.branches || set instanceof ProofBox) return Collections.singletonList(new Branch(set.stopSlow(game.speedCut), 0));
        List<Branch> parts = Collections.singletonList(new Branch(set, 0));
        for (int axis = 0; axis < 2; axis++) {
            List<Branch> next = new ArrayList<Branch>();
            for (Branch part : parts) {
                double low = -part.set.support(0, 0, axis == 0 ? -1 : 0, axis == 0 ? 0 : -1);
                double high = part.set.support(0, 0, axis == 0 ? 1 : 0, axis == 0 ? 0 : 1);
                for (int side = -1; side <= 1; side++) {
                    double least = side > 0 ? game.speedCut : side < 0 ? Double.NEGATIVE_INFINITY : -game.speedCut;
                    double most = side < 0 ? -game.speedCut : side > 0 ? Double.POSITIVE_INFINITY : game.speedCut;
                    if (high < least || low > most) continue;
                    ProofSet own = part.set.cutSpeed(axis, least, most);
                    if (own != null) next.add(new Branch(own, part.gait + (APART ? ProofNode.BRANCH * (side + 1) * (axis == 0 ? 1 : 3) : 0)));
                }
            }
            parts = next;
        }
        List<Branch> out = new ArrayList<Branch>();
        for (Branch part : parts) out.add(new Branch(part.set.stopSlow(game.speedCut), part.gait));
        return out;
    }

    private int cell(int axis) {
        return cells[axis];
    }

    private double walkSpeed() {
        return ExactBlocksEffects.walkSpeed(rules.constants.speed, rules.constants.slowness);
    }

    private void leap(ProofSet slow, ExactSector sector, boolean ladder) {
        ProofSet moved = hindered(slow.push(sector), ladder);
        double vy = web ? leap() * ExactBlocks.WEB_FALL : leap();
        turns = 0.0D;
        ranges(moved);
        gather(vy);
        thrown = vy;
        walk(moved, vy, false);
    }

    private void go(ProofSet slow, double push, double sneakPush, double vy, boolean ladder) {
        ProofSet moved = pushed(slow, push, ladder);
        ExactLandSet.pace(moved, pace);
        double plain = ladder && vy < -0.15D ? -0.15D : vy;
        turns = own && plain == vy ? web ? ExactBlocks.WEB_FALL : 1.0D : 0.0D;
        if (web) plain *= ExactBlocks.WEB_FALL;
        ranges(moved);
        gather(plain);
        thrown = plain;
        ceiling = game.lowSneak && ceiling(moved, plain);
        walk(moved, plain, false);
        boolean holds = ladder && plain < 0.0D;
        boolean full = holds || slime || ceiling;
        if (!full && !node.ground) return;
        ProofSet crept = pushed(slow, sneakPush, ladder);
        ExactLandSet.pace(crept, ExactLandStep.SNEAKS);
        double held = holds ? 0.0D : plain;
        ranges(crept);
        thrown = held;
        if (holds) turns = 0.0D;
        if (full) walk(crept, held, true);
        if (node.ground) edge(crept, held);
    }

    private ProofSet pushed(ProofSet slow, double radius, boolean ladder) {
        return hindered(slow.push(radius * SINE + 1.0e-9), ladder);
    }

    private ProofSet hindered(ProofSet moved, boolean ladder) {
        if (ladder) moved = moved.clampSpeed((double) 0.15F);
        return web ? ExactBlocks.slowed(moved) : moved;
    }

    private void ranges(ProofSet moved) {
        for (int axis = 0; axis < 2; axis++) {
            nextLow[axis] = low(moved, axis);
            nextHigh[axis] = high(moved, axis);
        }
    }

    private static double low(ProofSet set, int axis) {
        return -set.support(axis == 0 ? -1 : 0, axis == 0 ? 0 : -1, 1);
    }

    private static double high(ProofSet set, int axis) {
        return set.support(axis == 0 ? 1 : 0, axis == 0 ? 0 : 1, 1);
    }

    private void gather(double vy) {
        boxes.clear();
        slime = false;
        double wide = medium.wet() ? 1.0D : 0.2D;
        int x0 = floor(Math.min(placeLow[0], nextLow[0]) - HALF - wide);
        int x1 = floor(Math.max(placeHigh[0], nextHigh[0]) + HALF + wide);
        int z0 = floor(Math.min(placeLow[1], nextLow[1]) - HALF - wide);
        int z1 = floor(Math.max(placeHigh[1], nextHigh[1]) + HALF + wide);
        int y0 = floor(feet + Math.min(vy, 0) - 1.0) - 1;
        int y1 = floor(head + Math.max(vy, STEP) + 0.01 + (medium.wet() ? Math.max(vy, 0.0D) : 0.0D));
        int near = world.near(x0, y0, z0, x1, y1, z1);
        special = (near & (BlockKind.WATER | BlockKind.LAVA | BlockKind.SOUL_SAND)) != 0;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockKind kind = world.at(x, y, z);
                    if (game.bounces(kind)) slime = true;
                    for (int q = 0; q < kind.boxCount; q++) boxes.add(ProofRuleLines.box(kind, q, x, y, z));
                }
            }
        }
    }

    private static boolean over(double[] box, double x, double z) {
        return x + HALF > box[0] && x - HALF < box[3] && z + HALF > box[2] && z - HALF < box[5];
    }

    private double rise(double x, double z, double low, double high, double dy) {
        for (double[] b : boxes) {
            if (!over(b, x, z)) continue;
            if (dy > 0.0D && (high <= b[1] || high - b[1] < ProofRuleLines.SAME)) {
                double d = Math.max(0.0D, b[1] - high);
                if (d < dy) dy = d;
            } else if (dy < 0.0D && low >= b[4]) {
                double d = b[4] - low;
                if (d > dy) dy = d;
            }
        }
        return dy;
    }

    private double[] walls(int axis, double own, double cross, double low, double high) {
        double[] stops = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
        int a = axis == 0 ? 0 : 2;
        int c = 2 - a;
        for (double[] b : boxes) {
            if (!(high > b[1] + ProofRuleLines.SAME && low < b[4] && cross + HALF > b[c] && cross - HALF < b[c + 3])) continue;
            double up = b[a] - HALF;
            double down = b[a + 3] + HALF;
            if (own <= up) stops[1] = Math.min(stops[1], up);
            else if (own >= down) stops[0] = Math.max(stops[0], down);
        }
        return stops;
    }

    private List<Part> split(ProofSet set, int axis, double[] stops) {
        List<Part> parts = new ArrayList<Part>(4);
        ProofRuleLines own = lines[axis];
        double low = low(set, axis);
        double high = high(set, axis);
        int first = 0;
        int last = own.cells() - 1;
        if (stops[1] < Double.POSITIVE_INFINITY) {
            last = own.cell(stops[1] - 3 * ProofRuleLines.SAME);
            if (high >= stops[1] - SLACK) {
                ProofSet part = set.cutNext(axis, stops[1] - SLACK, Double.POSITIVE_INFINITY);
                if (part != null) parts.add(new Part(part, last, own.inside(last, stops[1], stops[1]), stops[1], 1));
            }
        }
        if (stops[0] > Double.NEGATIVE_INFINITY) {
            first = own.cell(stops[0] + 3 * ProofRuleLines.SAME);
            if (low <= stops[0] + SLACK) {
                ProofSet part = set.cutNext(axis, Double.NEGATIVE_INFINITY, stops[0] + SLACK);
                if (part != null) parts.add(new Part(part, first, own.inside(first, stops[0], stops[0]), stops[0], -1));
            }
        }
        double bottom = Math.max(low, stops[0] - SLACK);
        double top = Math.min(high, stops[1] + SLACK);
        for (int cell = Math.max(first, own.cell(bottom - 2 * SLACK)); cell <= last; cell++) {
            double a = Math.max(own.low(cell), stops[0]) - SLACK;
            double b = Math.min(own.high(cell), stops[1]) + SLACK;
            if (a > top) break;
            if (b < bottom) continue;
            ProofSet part = low >= a && high <= b ? set : set.cutNext(axis, a, b);
            if (part != null) parts.add(new Part(part, cell, own.inside(cell, Math.max(a, bottom), Math.min(b, top)), Double.NaN, 0));
        }
        return parts;
    }

    private void walk(ProofSet moved, double vy, boolean sneaking) {
        slower = sneaking || strolls || node.contact();
        crouching = sneaking;
        double dy = rise(from[0], from[1], feet, head, vy);
        double low = feet + dy;
        double high = head + dy;
        boolean canStep = node.ground || vy != dy && vy < 0.0D;
        double[] wallsX = walls(0, from[0], from[1], low, high);
        for (Part x : split(moved, 0, wallsX)) {
            double[] wallsZ = walls(1, from[1], x.rep, low, high);
            for (Part z : split(x.set, 1, wallsZ)) {
                ProofSet met = canStep && !x.free() && hides(z.set, 0, x.stop, from[1], low, high) ? barely(z.set, 0, x.stop) : z.set;
                if (met != null && canStep && !z.free() && hides(z.set, 1, z.stop, x.rep, low, high)) met = barely(met, 1, z.stop);
                if (met != null) land(met, x, z, low, high, dy, vy, sneaking);
                if (canStep && x.free() && !z.free()) {
                    climb(z.set, x, z.side > 0 ? new double[] {Double.NEGATIVE_INFINITY, z.stop} : new double[] {z.stop, Double.POSITIVE_INFINITY}, vy, sneaking);
                }
            }
            if (canStep && !x.free()) climb(x.set, x, wallsZ, vy, sneaking);
        }
    }

    private static ProofSet barely(ProofSet set, int axis, double stop) {
        return EXACT_HITS ? set.cutNext(axis, stop - SLACK, stop + SLACK) : null;
    }

    private boolean hides(ProofSet set, int axis, double stop, double cross, double low, double high) {
        if (!STEP_HIDES) return false;
        double most = bottom(axis, stop, cross, low, high) - head;
        if (most < ProofRuleLines.SAME) most = STEP;
        for (double lift : lifts()) if (lift <= most + ProofRuleLines.SAME && !passes(set, feet + lift - ProofRuleLines.SAME, head + lift)) return false;
        return true;
    }

    private double bottom(int axis, double stop, double cross, double low, double high) {
        int a = axis == 0 ? 0 : 2;
        int c = 2 - a;
        double least = Double.POSITIVE_INFINITY;
        for (double[] b : boxes) {
            if (!(high > b[1] + ProofRuleLines.SAME && low < b[4] && cross + HALF > b[c] && cross - HALF < b[c + 3])) continue;
            if (b[a] - HALF == stop || b[a + 3] + HALF == stop) least = Math.min(least, b[1]);
        }
        return least;
    }

    private boolean passes(ProofSet set, double low, double high) {
        for (Part x : split(set, 0, walls(0, from[0], from[1], low, high))) {
            if (!x.free()) return false;
            double[] stops = walls(1, from[1], x.rep, low, high);
            if (low(x.set, 1) < stops[0] || high(x.set, 1) > stops[1]) return false;
        }
        return true;
    }

    private TreeSet<Double> lifts() {
        TreeSet<Double> lifts = new TreeSet<Double>();
        double own = rise(from[0], from[1], feet, head, STEP);
        lifts.add(own);
        double x0 = Math.min(placeLow[0], nextLow[0]) - HALF - SLACK;
        double x1 = Math.max(placeHigh[0], nextHigh[0]) + HALF + SLACK;
        double z0 = Math.min(placeLow[1], nextLow[1]) - HALF - SLACK;
        double z1 = Math.max(placeHigh[1], nextHigh[1]) + HALF + SLACK;
        for (double[] b : boxes) {
            if (b[3] <= x0 || b[0] >= x1 || b[5] <= z0 || b[2] >= z1 || head > b[1] + ProofRuleLines.SAME) continue;
            double d = Math.max(0.0D, b[1] - head);
            if (d < own) lifts.add(d);
        }
        return lifts;
    }

    private void climb(ProofSet piece, Part firstX, double[] firstZ, double vy, boolean sneaking) {
        for (double lift : lifts()) {
            double low = feet + lift;
            double high = head + lift;
            for (Part x : split(piece, 0, walls(0, from[0], from[1], low, high))) {
                if (firstX.free() && x.free() && x.cell != firstX.cell) continue;
                boolean shortX = firstX.free() || x.side == firstX.side && x.noFurther(firstX.stop)
                        || x.free() && (firstX.side > 0 ? lines[0].high(x.cell) <= firstX.stop + SLACK / 2 : lines[0].low(x.cell) >= firstX.stop - SLACK / 2);
                double[] wallsZ = walls(1, from[1], x.rep, low, high);
                if (!shortX) {
                    for (Part z : split(x.set, 1, wallsZ)) settle(z.set, x, z, low, high, lift, vy, sneaking);
                    continue;
                }
                for (int side = 0; side < 2; side++) {
                    double wall = firstZ[side];
                    if (Double.isInfinite(wall)) continue;
                    ProofSet beyond = side == 0 ? x.set.cutNext(1, Double.NEGATIVE_INFINITY, wall + SLACK) : x.set.cutNext(1, wall - SLACK, Double.POSITIVE_INFINITY);
                    if (beyond == null) continue;
                    for (Part z : split(beyond, 1, wallsZ)) {
                        if (z.side == (side == 0 ? -1 : 1) && z.noFurther(wall)) continue;
                        if (z.free() && (side == 0 ? lines[1].low(z.cell) >= wall - SLACK / 2 : lines[1].high(z.cell) <= wall + SLACK / 2)) continue;
                        settle(z.set, x, z, low, high, lift, vy, sneaking);
                    }
                }
            }
        }
    }

    private void settle(ProofSet set, Part x, Part z, double low, double high, double lift, double vy, boolean sneaking) {
        double down = rise(x.rep, z.rep, low, high, -lift);
        land(set, x, z, low + down, high + down, down, vy, sneaking);
    }

    private void land(ProofSet set, Part x, Part z, double low, double high, double dy, double vy, boolean sneaking) {
        boolean stopped = vy != dy;
        boolean ground = stopped && vy < 0.0D;
        BlockKind below = at(x.rep, floor(low - 0.20000000298023224D), z.rep);
        boolean onSlime = stopped && below.has(BlockKind.SLIME);
        double after = vy;
        bounced = !sneaking && game.bounces(below);
        if (stopped) after = !bounced ? 0.0D : vy > 0.0D ? vy : -vy * game.bounce(below);
        double keep = 1.0D;
        double soft = Math.max(0.0D, Math.abs(after) + rules.soft);
        if (ground && onSlime && !sneaking && soft < 0.1D) keep = 0.4D + soft * 0.2D;
        if (web) after = 0.0D;
        emit(set, null, x, z, low, high, after, ground, keep);
    }

    private void emit(ProofSet set, double[][] spread, Part x, Part z, double low, double high, double after, boolean ground, double keep) {
        boolean soul = false;
        byV = low == feet + thrown ? turns : 0.0D;
        double keptV = after == thrown ? turns : after == -thrown ? -turns : 0.0D;
        keepV = keptV;
        if (special) {
            boolean met = touchesMedium(x.rep, z.rep, low, high);
            if (met && rules.water == null) {
                rules.unsupported |= rules.liquids == null || !rules.liquids.late(x.rep, z.rep, low, high, after, rules.horizon - node.tick - 1);
                return;
            }
            soul = count(BlockKind.SOUL_SAND, x.rep, z.rep, HALF, floor(low + 0.001D), floor(high - 0.001D)) > 0;
            if (met && medium.keep != (double) 0.8F) {
                double[] spanX = x.free() ? new double[] {lines[0].low(x.cell), lines[0].high(x.cell)} : new double[] {x.stop, x.stop};
                double[] spanZ = z.free() ? new double[] {lines[1].low(z.cell), lines[1].high(z.cell)} : new double[] {z.stop, z.stop};
                for (double[] flow : rules.water.entries(world, spanX, spanZ, x.rep, z.rep, low, head - feet)) {
                    if (bounced && flow[1] != 0.0D) {
                        rules.unsupported = true;
                        continue;
                    }
                    entry = flow;
                    keepV = keptV;
                    fade(set, spread, x, z, low, high, after, ground, keep, soul);
                    keepV = keptV;
                    if (flow[1] != 0.0D) fade(set, spread, x, z, low, high, after + flow[1], ground, keep, soul);
                }
                entry = null;
                return;
            }
        }
        fade(set, spread, x, z, low, high, after, ground, keep, soul);
    }

    private void fade(ProofSet set, double[][] spread, Part x, Part z, double low, double high, double after, boolean ground, double keep, boolean soul) {
        if (medium.wet()) {
            keep *= friction;
            after = medium.sinks(after);
            keepV *= medium.gain;
            double faded = keepV;
            if (x.free() && z.free()) {
                last(set, spread, x, z, low, high, after, ground, keep, soul);
                return;
            }
            boolean loose = set == null || soul;
            double held = web ? 0.0D : keep;
            double[] lowest = {x.stop, z.stop};
            double[] highest = {x.stop, z.stop};
            for (int axis = 0; axis < 2; axis++) {
                Part own = axis == 0 ? x : z;
                if (!own.free()) continue;
                if (set == null) {
                    double most = 0.0D;
                    for (int i = axis; i < spread[1].length; i += 2) most = Math.max(most, Math.abs(spread[1][i]) * held);
                    lowest[axis] = reachLow[axis] - most;
                    highest[axis] = reachHigh[axis] + most;
                } else {
                    lowest[axis] = -set.support(axis == 0 ? -1 : 0, axis == 0 ? 0 : -1, 1.0D + held);
                    highest[axis] = set.support(axis == 0 ? 1 : 0, axis == 0 ? 0 : 1, 1.0D + held);
                    if (soul) {
                        lowest[axis] = Math.min(lowest[axis], low(set, axis));
                        highest[axis] = Math.max(highest[axis], high(set, axis));
                    }
                }
                if (entry != null) {
                    lowest[axis] += Math.min(0.0D, entry[2 * axis] * keep);
                    highest[axis] += Math.max(0.0D, entry[2 * axis] * keep);
                }
                if (highest[axis] < lowest[axis]) lowest[axis] = highest[axis] = (lowest[axis] + highest[axis]) / 2;
            }
            for (ExactWater.Run run : rules.water.runs(world, boxes, lowest, highest, feet + after + ExactWater.LIFT, head - feet)) {
                hop = loose ? null : run;
                keepV = run.hop ? 0.0D : faded;
                last(set, spread, x, z, low, high, run.hop ? ExactWater.HOP : after, ground, keep, soul);
            }
            hop = null;
            return;
        }
        if ((!x.free() || !z.free()) && game.climbs(world, floor(x.rep), floor(low), floor(z.rep))) {
            after = 0.2D;
            keepV = 0.0D;
        }
        after -= 0.08D;
        after *= 0.9800000190734863D;
        keepV *= 0.9800000190734863D;
        last(set, spread, x, z, low, high, after, ground, keep * friction, soul);
    }

    private void last(ProofSet set, double[][] spread, Part x, Part z, double low, double high, double after, boolean ground, double keep, boolean soul) {
        if (!soul) {
            finish(set, spread, x, z, low, after, ground, keep);
            return;
        }
        double[] cutsX = shallow(0, x);
        double[] cutsZ = shallow(1, z);
        for (int i = 0; i + 1 < cutsX.length; i++) {
            for (int j = 0; j + 1 < cutsZ.length; j++) {
                ProofSet part = set;
                if (set != null) {
                    if (cutsX.length > 2) part = part.cutNext(0, cutsX[i] - SLACK, cutsX[i + 1] + SLACK);
                    if (part != null && cutsZ.length > 2) part = part.cutNext(1, cutsZ[j] - SLACK, cutsZ[j + 1] + SLACK);
                    if (part == null) continue;
                }
                double atX = x.free() ? middle(cutsX[i], cutsX[i + 1], x.rep) : x.stop;
                double atZ = z.free() ? middle(cutsZ[j], cutsZ[j + 1], z.rep) : z.stop;
                finish(part, spread, x, z, low, after, ground, keep * soul(atX, atZ, low, high));
            }
        }
    }

    private static double middle(double low, double high, double inside) {
        if (Double.isInfinite(low) || Double.isInfinite(high)) return inside < low || inside > high ? Double.isInfinite(low) ? high - 1.0e-5 : low + 1.0e-5 : inside;
        return (low + high) / 2;
    }

    private double[] shallow(int axis, Part part) {
        double[] out = {lines[axis].low(part.cell), lines[axis].high(part.cell)};
        if (!part.free()) return out;
        double low = out[0];
        double high = out[1];
        double fromLow = Math.floor(low + HALF + 0.5) - HALF;
        double fromHigh = Math.floor(high - HALF + 0.5) + HALF;
        boolean cutLow = Math.abs(fromLow - low) < SLACK && low + ProofRuleLines.INSET < high;
        boolean cutHigh = Math.abs(fromHigh - high) < SLACK && high - ProofRuleLines.INSET > low;
        if (cutLow && cutHigh && low + ProofRuleLines.INSET < high - ProofRuleLines.INSET) {
            return new double[] {low, low + ProofRuleLines.INSET, high - ProofRuleLines.INSET, high};
        }
        if (cutLow) return new double[] {low, low + ProofRuleLines.INSET, high};
        if (cutHigh) return new double[] {low, high - ProofRuleLines.INSET, high};
        return out;
    }

    private void finish(ProofSet set, double[][] spread, Part x, Part z, double low, double after, boolean ground, double keep) {
        if (rules.wanted != null && !rules.wanted.level(low, after, ground)) return;
        double own = web ? 0.0D : keep;
        ProofSet next = spread == null ? set.advance(x.stop, z.stop, own, own) : ProofRuleSpread.product(spread[0], spread[1], own, node.set);
        if (next != null && entry != null && (entry[0] != 0.0D || entry[2] != 0.0D)) next = next.push(ExactWater.FLOW * SINE * keep);
        if (hop != null) next = hop.cut(next);
        if (next == null) return;
        if (node.set.isPaired() && !next.isPaired()) next = next.paired();
        int gait = (x.free() && z.free() ? 0 : ProofNode.CONTACT) | (slower && !ground ? ProofNode.SLOW : 0) | branch;
        int bodies = game.lowSneak ? bodies(x, z, low) : TALL;
        ProofTiles.Partition partition = rules.tiles.of(low, after, ground);
        double[] spanX = span(0, x, next);
        double[] spanZ = span(1, z, next);
        List<ProofTiles.Tile> tiles = partition.touching(spanX[0], spanX[1], spanZ[0], spanZ[1]);
        for (ProofTiles.Tile t : tiles) {
            if (game.lowSneak && beyond(x, z, t, low)) continue;
            ProofSet part = next;
            if (tiles.size() > 1) {
                if (x.free() && z.free()) part = part.cutPlaces(t.x0 - SLACK, t.x1 + SLACK, t.z0 - SLACK, t.z1 + SLACK);
                else if (x.free()) part = part.cutPlace(0, t.x0 - SLACK, t.x1 + SLACK);
                else if (z.free()) part = part.cutPlace(1, t.z0 - SLACK, t.z1 + SLACK);
                if (part == null) continue;
            }
            for (int body = TALL; body <= SHORT; body++) {
                if ((bodies & body) == 0) continue;
                ProofNode made = new ProofNode(node.tick + 1, low, after, ground, t.id, partition.id, rules.gait(body == SHORT ? gait | ProofNode.LOW : gait, node.tick + 1), part, t);
                made.byV = byV;
                made.sprung = sprung && !crouching;
                made.crouching = crouching;
                made.backs = backs;
                made.past = past;
                made.keepV = keepV;
                out.accept(made);
            }
        }
    }

    private int bodies(Part x, Part z, double low) {
        if (crouching) return crouched ? SHORT : ceiling ? TALL | SHORT : TALL;
        if (!crouched) return TALL;
        int out = x.free() && z.free() ? TALL : TALL | SHORT;
        for (double[] b : boxes) {
            if (!over(b, x.rep, z.rep) || b[4] <= low + ProofRuleLines.SAME || b[1] >= low + HEIGHT + ProofRuleLines.SAME) continue;
            if (b[1] < low + HEIGHT - ProofRuleLines.SAME) return SHORT;
            out = TALL | SHORT;
        }
        return out;
    }

    private boolean beyond(Part x, Part z, ProofTiles.Tile t, double low) {
        double atX = beside(x, t.x0, t.x1);
        double atZ = beside(z, t.z0, t.z1);
        if (atX == x.rep && atZ == z.rep) return false;
        for (double[] b : boxes) if (b[4] > low + ProofRuleLines.SAME && b[1] < low + LOW - ProofRuleLines.SAME && over(b, atX, atZ) && !over(b, x.rep, z.rep)) return true;
        return false;
    }

    private static double beside(Part part, double low, double high) {
        if (part.free() || part.rep >= low && part.rep <= high) return part.rep;
        return part.rep < low ? part.stop + EITHER / 2 : part.stop - EITHER / 2;
    }

    private boolean ceiling(ProofSet moved, double vy) {
        if (CROUCH_ALWAYS) return true;
        double[] low = new double[2];
        double[] high = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            double wide = Math.max(high(moved, axis) - placeLow[axis], placeHigh[axis] - low(moved, axis)) + rules.effects.jumpPush + SLACK;
            low[axis] = Math.min(placeLow[axis], low(moved, axis)) - wide;
            high[axis] = Math.max(placeHigh[axis], high(moved, axis)) + wide;
        }
        double up = Math.max(Math.max(vy, STEP), rules.effects.leap);
        double fall = 2.0D * Math.min(0.0D, vy) - FALL;
        if (rules.water != null && rules.water.near(low, high, feet + fall, feet + HEIGHT + 2.0D * up)) return true;
        return rules.tiles.ceiling(low[0], high[0], low[1], high[1], feet + fall + LOW, feet + HEIGHT + 2.0D * up + SLACK);
    }

    private double[] span(int axis, Part part, ProofSet next) {
        if (!part.free()) return game.lowSneak ? new double[] {part.stop - EITHER, part.stop + EITHER} : new double[] {part.rep, part.rep};
        double low = Math.max(lines[axis].low(part.cell), -next.support(axis == 0 ? -1 : 0, axis == 0 ? 0 : -1, 0));
        double high = Math.min(lines[axis].high(part.cell), next.support(axis == 0 ? 1 : 0, axis == 0 ? 0 : 1, 0));
        return low > high ? new double[] {part.rep, part.rep} : new double[] {low, high};
    }

    private void edge(ProofSet crept, double vy) {
        slower = true;
        bounced = false;
        crouching = true;
        double[] reachLow = {Math.min(placeLow[0], nextLow[0]), Math.min(placeLow[1], nextLow[1])};
        double[] reachHigh = {Math.max(placeHigh[0], nextHigh[0]), Math.max(placeHigh[1], nextHigh[1])};
        if (!openIn(reachLow[0], reachHigh[0], reachLow[1], reachHigh[1])) return;
        spreads.clear();
        this.reachLow = reachLow;
        this.reachHigh = reachHigh;
        this.crept = crept;
        whole = new ProofRuleSpread(crept, -1);
        floating = open(from[0], from[1]);
        double dy = rise(from[0], from[1], feet, head, vy);
        boolean wall = edgeAt(feet + dy, head + dy, dy, vy, false);
        if (wall) for (double lift : lifts()) edgeAt(feet + lift, head + lift, lift, vy, true);
        for (Held h : held) {
            backs = h.backs;
            past = h.past;
            reaches(0, h.x);
            reaches(1, h.z);
            emit(null, h.both, h.x, h.z, h.low, h.high, h.after, h.ground, 1.0D);
        }
        backs = 15;
        past = null;
        held.clear();
    }

    private void reaches(int axis, Part part) {
        if (part.side > 0) past[2 * axis] = part.stop - SLACK;
        if (part.side < 0) past[2 * axis + 1] = part.stop + SLACK;
    }

    private ProofRuleSpread touching(Part x, Part z) {
        if (x.free() && z.free()) return whole;
        int axis = x.free() ? 1 : 0;
        Part part = x.free() ? z : x;
        String key = "wall " + axis + " " + part.side + " " + part.stop;
        if (spreads.containsKey(key)) return spreads.get(key);
        ProofSet cut = part.side < 0 ? crept.cutNext(axis, Double.NEGATIVE_INFINITY, part.stop + SLACK) : crept.cutNext(axis, part.stop - SLACK, Double.POSITIVE_INFINITY);
        ProofRuleSpread spread = cut == null ? null : new ProofRuleSpread(cut, -1);
        spreads.put(key, spread);
        return spread;
    }

    private boolean edgeAt(double low, double high, double dy, double vy, boolean lifted) {
        boolean wall = false;
        double[] wallsX = walls(0, from[0], from[1], low, high);
        if (!lifted) baseX = wallsX;
        for (Part x : drift(0, reachLow[0], reachHigh[0], wallsX)) {
            double[] wallsZ = walls(1, from[1], x.rep, low, high);
            double[] baseZ = lifted ? walls(1, from[1], x.rep, baseLow, baseHigh) : wallsZ;
            for (Part z : drift(1, reachLow[1], reachHigh[1], wallsZ)) {
                if (!x.free() || !z.free()) wall = true;
                if (!x.free() && !z.free()) continue;
                if (lifted && unlifted(0, x, baseX) && unlifted(1, z, baseZ)) continue;
                double moved = lifted ? rise(x.rep, z.rep, low, high, -dy) : dy;
                double bottom = lifted ? low + moved : low;
                double top = lifted ? high + moved : high;
                boolean stopped = vy != moved;
                double after = stopped || web ? 0.0D : vy;
                boolean ground = stopped && vy < 0.0D;
                double[] box = {x.free() ? Math.max(Math.max(lines[0].low(x.cell), wallsX[0]), reachLow[0]) - SLACK : x.stop,
                        x.free() ? Math.min(Math.min(lines[0].high(x.cell), wallsX[1]), reachHigh[0]) + SLACK : x.stop,
                        z.free() ? Math.max(Math.max(lines[1].low(z.cell), wallsZ[0]), reachLow[1]) - SLACK : z.stop,
                        z.free() ? Math.min(Math.min(lines[1].high(z.cell), wallsZ[1]), reachHigh[1]) + SLACK : z.stop};
                if (box[0] > box[1] || box[2] > box[3]) continue;
                edgeCell(x, z, box, bottom, top, after, ground);
            }
        }
        if (!lifted) {
            baseLow = low;
            baseHigh = high;
        }
        return wall;
    }

    private boolean unlifted(int axis, Part part, double[] base) {
        if (part.free()) {
            return (reachHigh[axis] <= base[1] || lines[axis].high(part.cell) <= base[1] + SLACK / 2)
                    && (reachLow[axis] >= base[0] || lines[axis].low(part.cell) >= base[0] - SLACK / 2);
        }
        double stop = base[part.side > 0 ? 1 : 0];
        return axis == 0 ? part.stop == stop : part.noFurther(stop);
    }

    private void edgeCell(Part x, Part z, double[] box, double low, double high, double after, boolean ground) {
        boolean free = x.free() && z.free();
        ProofRuleSpread whole = touching(x, z);
        if (whole == null) return;
        if (floating || free && open(x.rep, z.rep)) {
            if (floating || z.cell == cells[1] && bridged(0, x.cell, reachLow[0], reachHigh[0])
                    || x.cell == cells[0] && bridged(1, z.cell, reachLow[1], reachHigh[1])) {
                edgeOut(whole, x, z, box, low, high, after, ground);
            }
            return;
        }
        if (!free) {
            Part blocked = x.free() ? z : x;
            int axis = x.free() ? 1 : 0;
            double a = blocked.side > 0 ? blocked.stop + 1.0e-5 : reachLow[axis];
            double b = blocked.side > 0 ? reachHigh[axis] : blocked.stop - 1.0e-5;
            if (a > b || (axis == 0 ? openIn(a, b, reachLow[1], reachHigh[1]) : openIn(reachLow[0], reachHigh[0], a, b))) {
                edgeOut(whole, x, z, box, low, high, after, ground);
                return;
            }
        }
        for (int axis = 0; axis < 2; axis++) {
            Part own = axis == 0 ? x : z;
            Part other = axis == 0 ? z : x;
            if (!own.free()) continue;
            int cross = 1 - axis;
            double c0 = (other.free() ? Math.min(box[2 * cross], placeLow[cross]) : reachLow[cross]) - SNEAK_BACK;
            double c1 = (other.free() ? Math.max(box[2 * cross + 1], placeHigh[cross]) : reachHigh[cross]) + SNEAK_BACK;
            for (int side = -1; side <= 1; side += 2) {
                double line = side < 0 ? lines[axis].low(own.cell) : lines[axis].high(own.cell);
                if (Double.isInfinite(line)) continue;
                double a = side < 0 ? line - SNEAK_BACK : line;
                double b = side < 0 ? line : line + SNEAK_BACK;
                if (!(axis == 0 ? openIn(a, b, c0, c1) : openIn(c0, c1, a, b))) continue;
                ProofRuleSpread spread = beyond(axis, side, line);
                if (spread == null) continue;
                double[] strip = box.clone();
                if (side < 0) strip[2 * axis + 1] = Math.min(strip[2 * axis + 1], line + SNEAK_BACK);
                else strip[2 * axis] = Math.max(strip[2 * axis], line - SNEAK_BACK);
                double[] past = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
                past[2 * axis + (side < 0 ? 1 : 0)] = side < 0 ? line + SLACK : line - SLACK;
                edgeOut(spread, x, z, strip, low, high, after, ground, (side < 0 ? 1 : 2) << 2 * axis | (spread.whole() ? 0 : 3 << 2 * cross), past);
            }
        }
    }

    private ProofRuleSpread beyond(int axis, int side, double line) {
        String key = axis + " " + side + " " + line;
        if (spreads.containsKey(key)) return spreads.get(key);
        ProofSet part = side < 0 ? crept.cutNext(axis, Double.NEGATIVE_INFINITY, line + SLACK) : crept.cutNext(axis, line - SLACK, Double.POSITIVE_INFINITY);
        ProofRuleSpread spread = part == null ? null : new ProofRuleSpread(part, crossIsWhole(part, axis, side, line) ? 1 - axis : -1);
        spreads.put(key, spread);
        return spread;
    }

    private boolean crossIsWhole(ProofSet part, int axis, int side, double line) {
        int cross = 1 - axis;
        ProofRuleLines own = lines[axis];
        for (int cell = own.cell(line + side * 1.0e-6); cell >= 0 && cell < own.cells() && own.low(cell) <= reachHigh[axis] && own.high(cell) >= reachLow[axis]; cell += side) {
            double rep = own.inside(cell, reachLow[axis], reachHigh[axis]);
            if (axis == 0 ? !open(rep, from[1]) : !open(from[0], rep)) return false;
        }
        double c0 = Math.min(low(part, cross), -part.support(cross == 0 ? -1 : 0, cross == 0 ? 0 : -1, 0));
        double c1 = Math.max(high(part, cross), part.support(cross == 0 ? 1 : 0, cross == 0 ? 0 : 1, 0));
        double a = side < 0 ? line + 1.0e-5 : placeLow[axis];
        double b = side < 0 ? placeHigh[axis] : line - 1.0e-5;
        return a <= b && !(axis == 0 ? openIn(a, b, c0, c1) : openIn(c0, c1, a, b));
    }

    private boolean bridged(int axis, int cell, double low, double high) {
        int source = cell(axis);
        int side = Integer.compare(cell, source);
        if (side == 0) return true;
        ProofRuleLines own = lines[axis];
        for (int i = cell + side; i >= 0 && i < own.cells() && own.low(i) <= high && own.high(i) >= low; i += side) {
            double rep = own.inside(i, low, high);
            if (axis == 0 ? !open(rep, from[1]) : !open(from[0], rep)) return true;
        }
        return false;
    }

    private void edgeOut(ProofRuleSpread spread, Part x, Part z, double[] box, double low, double high, double after, boolean ground) {
        edgeOut(spread, x, z, box, low, high, after, ground, 15, new double[] {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY});
    }

    private void edgeOut(ProofRuleSpread spread, Part x, Part z, double[] box, double low, double high, double after, boolean ground, int backs, double[] past) {
        if (box[0] > box[1] || box[2] > box[3]) return;
        double[][] both = spread.polygons(box[0], box[1], box[2], box[3], !x.free(), !z.free());
        if (both == null) return;
        for (Held other : held) {
            if (!other.same(x, z, low, after, ground)) continue;
            if (!Arrays.equals(other.both[1], both[1])) continue;
            double[] all = Arrays.copyOf(other.both[0], other.both[0].length + both[0].length);
            System.arraycopy(both[0], 0, all, other.both[0].length, both[0].length);
            other.both[0] = all;
            other.backs |= backs;
            for (int i = 0; i < 4; i += 2) {
                other.past[i] = Math.min(other.past[i], past[i]);
                other.past[i + 1] = Math.max(other.past[i + 1], past[i + 1]);
            }
            return;
        }
        held.add(new Held(both, x, z, low, high, after, ground, backs, past));
    }

    private List<Part> drift(int axis, double low, double high, double[] stops) {
        List<Part> parts = new ArrayList<Part>(4);
        ProofRuleLines own = lines[axis];
        int first = 0;
        int last = own.cells() - 1;
        if (stops[1] < Double.POSITIVE_INFINITY) {
            last = own.cell(stops[1] - 3 * ProofRuleLines.SAME);
            if (high >= stops[1] - SLACK) parts.add(new Part(null, last, own.inside(last, stops[1], stops[1]), stops[1], 1));
        }
        if (stops[0] > Double.NEGATIVE_INFINITY) {
            first = own.cell(stops[0] + 3 * ProofRuleLines.SAME);
            if (low <= stops[0] + SLACK) parts.add(new Part(null, first, own.inside(first, stops[0], stops[0]), stops[0], -1));
        }
        for (int cell = Math.max(first, own.cell(low - 2 * SLACK)); cell <= last && own.low(cell) - SLACK <= high; cell++) {
            if (own.high(cell) + SLACK < low) continue;
            parts.add(new Part(null, cell, own.inside(cell, low, high), Double.NaN, 0));
        }
        return parts;
    }

    private boolean openIn(double x0, double x1, double z0, double z1) {
        if (Double.isInfinite(x0) || Double.isInfinite(x1) || Double.isInfinite(z0) || Double.isInfinite(z1)) return false;
        for (int i = lines[0].cell(x0 - SLACK); i < lines[0].cells() && lines[0].low(i) <= x1; i++) {
            for (int j = lines[1].cell(z0 - SLACK); j < lines[1].cells() && lines[1].low(j) <= z1; j++) {
                if (open(lines[0].inside(i, x0, x1), lines[1].inside(j, z0, z1))) return true;
            }
        }
        return false;
    }

    private boolean open(double x, double z) {
        double low = feet - game.sneakProbe;
        double high = head - game.sneakProbe;
        for (double[] b : boxes) if (b[4] > low && b[1] < high && over(b, x, z)) return false;
        return true;
    }

    private boolean touchesMedium(double x, double z, double low, double high) {
        int bx0 = floor(x - HALF);
        int bx1 = floor(x + HALF);
        int bz0 = floor(z - HALF);
        int bz1 = floor(z + HALF);
        int near = world.near(bx0, floor(low), bz0, bx1, floor(high), bz1);
        if ((near & (BlockKind.WATER | BlockKind.LAVA)) == 0) return false;
        double lowWet = low + 0.4000000059604645D;
        double highWet = high - 0.4000000059604645D;
        return meets(BlockKind.WATER, x, z, HALF, floor(lowWet + 0.001D - ExactWater.TIE), floor(highWet - 0.001D + 1.0D + ExactWater.TIE) - 1)
                || meets(BlockKind.LAVA, x, z, HALF - 0.10000000149011612D, floor(lowWet - ExactWater.TIE), floor(highWet + 1.0D + ExactWater.TIE) - 1);
    }

    private boolean meets(int flag, double x, double z, double half, int y0, int y1) {
        return count(flag, x, z, half, y0, y1) > 0;
    }

    private int count(int flag, double x, double z, double half, int y0, int y1) {
        int n = 0;
        for (int bx = floor(x - half); bx <= floor(x + half); bx++) {
            for (int bz = floor(z - half); bz <= floor(z + half); bz++) {
                for (int y = y0; y <= y1; y++) if (world.at(bx, y, bz).has(flag)) n++;
            }
        }
        return n;
    }

    private double soul(double x, double z, double low, double high) {
        double keep = 1.0D;
        for (int n = count(BlockKind.SOUL_SAND, x, z, HALF - 0.001D, floor(low + 0.001D), floor(high - 0.001D)); n > 0; n--) keep *= 0.4D;
        return keep;
    }

    private BlockKind at(double x, int y, double z) {
        return world.at(floor(x), y, floor(z));
    }

    private static int floor(double v) {
        return ProofRules.floor(v);
    }
}
