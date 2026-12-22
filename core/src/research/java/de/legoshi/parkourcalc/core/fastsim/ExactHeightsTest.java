package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

public final class ExactHeightsTest {

    private static final boolean LIFTS = !"false".equals(System.getProperty("pkc.heights.lifts"));
    private static final double TIGHT = 1.0e-11;
    private static final double TOLERANCE = 1.0e-7;
    private static final double SAME = Double.parseDouble(System.getProperty("pkc.heights.same", "1.0e-9"));
    private static final int PLAIN = Integer.getInteger("pkc.heights.plain", 2);

    private final Random random;
    private final Map<String, Long> counts = new LinkedHashMap<String, Long>();
    private int shown;
    private boolean plain;

    private ExactHeightsTest(long seed) {
        random = new Random(seed);
    }

    private static final class Spot {
        final ProofNode node;
        final ExactHeights shape;

        Spot(ProofNode node, ExactHeights shape) {
            this.node = node;
            this.shape = shape;
        }
    }

    private void count(String name, long n) {
        counts.merge(name, n, Long::sum);
    }

    private void count(String name) {
        counts.merge(name, 1L, Long::sum);
    }

    private double near(double value, double spread) {
        return value + (random.nextDouble() - 0.5) * spread;
    }

    private ExactHeights spread(ExactHeights own, double y, double v) {
        double wide = random.nextInt(4) == 0 ? 0.0 : Math.pow(10.0, -3.0 * random.nextDouble());
        for (int i = random.nextInt(4); i > 0; i--) {
            double at = near(y, wide);
            double speed = random.nextInt(3) == 0 ? v : near(v, wide / 2);
            own = own.join(random.nextBoolean() ? ExactHeights.point(at, speed) : ExactHeights.span(at, at + 0.1 * random.nextDouble(), speed));
        }
        return own;
    }

    private FastWorld world(String kind) {
        int x = 4800;
        int z = 8450;
        if (kind.equals("ladders")) return ProofWalks.ladderArena(random, x, z);
        if (kind.equals("thin")) return ProofWalks.thinArena(random, x, z);
        if (kind.equals("posts")) return ProofWalks.postArena(random, x, z);
        if (ExactWaterArena.builds(kind)) return ExactWaterArena.build(random, x, z, kind);
        if (kind.equals("webs")) return ExactBlocksArena.webs(random, x, z);
        if (kind.equals("bounce")) return ProofWalks.bounceArena(random, x, z);
        return ProofWalks.arena(random, x, z);
    }

    private void path(FastWorld world, ProofRules rules, Movement189 model, String kind) {
        FastPlayer p = ProofWalks.randomState(world, model, random);
        if (p == null) return;
        boolean plunge = kind.equals("springs") && random.nextInt(8) > 0;
        if (plunge) ExactWaterArena.plunge(world, model, random, p);
        ProofWalks.Driver driver = new ProofWalks.Driver(random);
        ProofSet set = ProofBox.at(p.posX, p.posZ, p.motionX, p.motionZ);
        Spot at = new Spot(new ProofNode(0, p.posY, p.motionY, p.onGround, rules.cellX(p), rules.cellZ(p), ProofNode.gait(p), set, null),
                ExactHeights.point(p.posY, p.motionY));
        count("paths");
        for (int tick = 0; tick < (plunge ? 4 : 40); tick++) {
            ProofNode n = at.node;
            if (p.posX < rules.region[0] + 2 || p.posX > rules.region[3] - 2 || p.posZ < rules.region[2] + 2 || p.posZ > rules.region[5] - 2
                    || p.posY < rules.region[1] + 2 || p.posY > rules.region[4] - 3) return;
            ExactHeights shape = n.ground && random.nextInt(4) != 0 ? at.shape : spread(at.shape, p.posY, p.motionY);
            if (!shape.holds(p.posY, p.motionY, SAME)) {
                count("FAULT join");
                return;
            }
            int keys = driver.keys(world, p);
            p.yaw = driver.yaw();
            FastPlayer before = p.copy();
            model.world(world).tick(p, keys);
            if (before.motionY < -0.15 && p.motionY > 0.25 && !before.onGround) count(p.motionY < 0.31 && p.motionY > 0.29 ? "lifts out of a fall" : "bounces");
            List<Spot> next = step(rules, world, n, shape);
            if (next == null) return;
            count("steps");
            if (!shape.exact()) count("wide steps");
            count("outs", next.size());
            Spot found = null;
            boolean tight = false;
            boolean level = false;
            for (Spot s : next) {
                if (s.node.ground != p.onGround || !s.shape.holds(p.posY, p.motionY, SAME) || !listed(s.shape, p.motionY)) continue;
                level = true;
                if (!s.node.carries(p) || !rules.inTile(s.node, p) || !s.node.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, TOLERANCE)) continue;
                boolean own = s.shape.holds(p.posY, p.motionY, TIGHT);
                if (tight && !own) continue;
                if (found == null || own && !tight || random.nextBoolean()) found = s;
                tight |= own;
            }
            if (found == null) {
                boolean own = plain;
                boolean point = false;
                for (Spot s : step(rules, world, n, ExactHeights.point(before.posY, before.motionY))) {
                    point |= s.node.ground == p.onGround && s.shape.holds(p.posY, p.motionY, 1.0e-9) && rules.inTile(s.node, p)
                            && s.node.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, TOLERANCE);
                }
                count("FAULT " + (level ? "place" : "height") + (point ? " only the shape" : " also the point"));
                if (shown++ < 6) {
                    System.out.println("FAULT " + kind + " tick " + tick + " before y " + before.posY + " vy " + before.motionY + " g " + before.onGround + " after y " + p.posY + " vy " + p.motionY
                            + " g " + p.onGround + " x " + p.posX + " z " + p.posZ + " point " + point + (own ? " plain" : "") + "\n  shape " + shape);
                    ProofHeights heights = new ProofHeights(world, n.set, shape.low(), shape.high(), shape.slowest(), shape.fastest(), n.ground, rules.effects);
                    for (ExactHeights.Piece piece : shape.pieces(heights, ExactHeights.pulls(n.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL, rules.water, world, n.set, rules.tile(n)))) {
                        System.out.println("  piece " + piece.y + " " + piece.v + " thin " + ExactHeights.thin(piece) + " grazes " + heights.grazes(rules.tile(n), piece.y) + " slime " + heights.slime()
                                + " " + piece.shape + " " + Arrays.toString(piece.shape.speeds()));
                    }
                    for (Spot s : next) System.out.println("  out " + s.shape + " g " + s.node.ground + " holds " + s.shape.holds(p.posY, p.motionY, 1.0e-9)
                            + " speeds " + Arrays.toString(s.shape.speeds()) + " of " + Arrays.toString(shape.speeds()));
                }
                return;
            }
            if (!tight) {
                count("loose steps");
                System.out.println("LOOSE " + kind + " tick " + tick + " before y " + before.posY + " vy " + before.motionY + " after y " + p.posY + " vy " + p.motionY + " g " + p.onGround
                        + " held before " + shape.holds(before.posY, before.motionY, TIGHT) + "\n  shape " + shape + "\n  out " + found.shape + " speeds " + Arrays.toString(found.shape.speeds()));
            }
            at = found;
        }
    }

    private static boolean listed(ExactHeights shape, double speed) {
        if (shape.speeds() == null) return true;
        for (double own : shape.speeds()) if (Math.abs(own - speed) < 1.0e-9) return true;
        return false;
    }

    private List<Spot> step(final ProofRules rules, FastWorld world, ProofNode n, ExactHeights shape) {
        final List<Spot> out = new ArrayList<Spot>();
        final boolean[] lost = {false};
        final ProofHeights heights = new ProofHeights(world, n.set, shape.low(), shape.high(), shape.slowest(), shape.fastest(), n.ground, rules.effects);
        rules.unsupported = false;
        plain = false;
        if (shape.width(0.0, 1.0) == 0.0 && shape.speeds() != null && shape.speeds().length == 1 && shape.width(1.0, 0.0) > 0.0 && random.nextInt(3) < PLAIN) {
            count("plain steps");
            plain = true;
            for (final double[] part : heights.parts(shape.low(), shape.high(), shape.speeds()[0], ExactHeights.pulls(n.crouched() ? ExactBlocksGame.LOW : ExactWater.TALL, rules.water, world, n.set, rules.tile(n)))) {
                count("plain parts");
                if (part[1] - part[0] < 1.0e-8 && heights.grazes(rules.tile(n), part[2])) continue;
                rules.step(new ProofNode(n.tick, part[2], shape.speeds()[0], n.ground, n.cellX, n.cellZ, n.gait, n.set, n.tile), new Consumer<ProofNode>() {
                    @Override
                    public void accept(ProofNode o) {
                        if (o.set == null || o.set.empty()) return;
                        double[] range = ProofHeights.moved(part, o.y, heights.fixed(o.y, o.byV), o.ground, 1.0e-9);
                        out.add(new Spot(o, ExactHeights.span(range[0], range[1], o.vy)));
                    }
                });
            }
            if (rules.unsupported) count("unsupported");
            return rules.unsupported ? null : out;
        }
        List<ExactHeights.Turn> turns = shape.turns(rules, world, n, rules.tile(n), LIFTS && !shape.exact() && random.nextInt(4) > 0);
        if (turns.size() > 1) count("lifted steps");
        for (final ExactHeights.Turn turn : turns) for (final ExactHeights.Piece piece : turn.pieces) {
            count("pieces");
            if (ExactHeights.thin(piece) && turn.heights.grazes(rules.tile(n), piece.y)) continue;
            rules.heightMode = turn.mode;
            final Map<String, Spot> joined = new LinkedHashMap<String, Spot>();
            for (double soft : piece.turns()) {
                if (soft != 0.0) count("soft steps");
                rules.soft = soft;
                rules.step(new ProofNode(n.tick, piece.y, piece.v, n.ground, n.cellX, n.cellZ, n.gait, n.set, n.tile), new Consumer<ProofNode>() {
                    @Override
                    public void accept(ProofNode o) {
                        if (o.set == null || o.set.empty()) return;
                        ExactHeights after = ExactHeights.after(piece, o.y, o.vy, turn.heights.fixed(o.y, o.byV), o.ground, o.byV, o.keepV);
                        if (after == null) {
                            lost[0] = true;
                            return;
                        }
                        Spot spot = new Spot(o, after);
                        if (!piece.soft) {
                            out.add(spot);
                            return;
                        }
                        Spot same = joined.putIfAbsent(o.y + " " + o.vy + " " + o.ground + " " + o.cellX + " " + o.cellZ + " " + o.gait + " " + o.byV + " " + o.keepV, spot);
                        if (same == null) return;
                        same.node.set = same.node.set.copy();
                        same.node.set.join(o.set);
                    }
                });
            }
            rules.soft = 0.0;
            out.addAll(joined.values());
        }
        rules.heightMode = 0;
        if (lost[0]) count("not ranged");
        if (rules.unsupported) count("unsupported");
        return lost[0] || rules.unsupported ? null : out;
    }

    public static void main(String[] args) {
        long end = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.heights.seconds", "40")) * 1e9);
        ExactHeightsTest test = new ExactHeightsTest(Long.getLong("pkc.heights.seed", 1L));
        String[] kinds = System.getProperty("pkc.heights.arenas", "mixed,ladders,thin,posts,bounce").split(",");
        for (int i = 0; System.nanoTime() < end; i++) {
            String kind = kinds[i % kinds.length];
            FastWorld world = test.world(kind);
            double[] region = {world.minX() - 3, world.minY() - 3, world.minZ() - 3, world.maxX() + 4, world.maxY() + 4, world.maxZ() + 4};
            ProofRules rules = new ProofRules(null, world, region);
            Movement189 model = Movement189.on(world);
            for (int k = 0; k < 40; k++) test.path(world, rules, model, kind);
        }
        System.out.println("HEIGHTS " + test.counts);
    }
}
