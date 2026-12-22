package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public final class ProofContainment {

    private static final double TOLERANCE = 1e-7;
    private static final int ANY_KEYS = 128;

    private final ProofWalks.Counters events = new ProofWalks.Counters();
    private final Map<String, Long> faults = new LinkedHashMap<String, Long>();
    private final Random random;
    private final long end;
    private final int show;
    private long paths;
    private long states;
    private long steps;
    private long outcomes;
    private long widest;
    private final List<double[]> slack = new ArrayList<double[]>();

    private ProofContainment(long seed, double seconds, int show) {
        this.random = new Random(seed);
        this.end = System.nanoTime() + (long) (seconds * 1e9);
        this.show = show;
    }

    public static void main(String[] args) throws Exception {
        String mode = args[0];
        long seed = Long.getLong("pkc.contain.seed", 1L);
        ProofContainment test = new ProofContainment(seed, Double.parseDouble(System.getProperty("pkc.contain.seconds", "15")),
                Integer.getInteger("pkc.contain.show", 6));
        Scene scene = System.getProperty("pkc.suite.segments") == null ? null : caseScene();
        if (mode.equals("walks")) test.walks(scene);
        else if (mode.equals("tick")) test.ticks(scene);
        else if (mode.equals("hunt")) test.hunt(scene);
        else if (mode.equals("paths")) test.wholePaths(scene);
        else if (mode.equals("sets")) test.sets();
        else if (mode.equals("reach")) test.reach(scene, false);
        else if (mode.equals("search")) test.reach(scene, true);
        else if (mode.equals("map")) test.map(scene);
        else if (mode.equals("best")) test.best(scene);
        else if (mode.equals("vertical")) test.vertical(scene);
        else if (mode.equals("layers")) test.layers(scene);
        else if (mode.equals("routes")) test.routes(scene);
        else throw new IllegalArgumentException(mode);
        test.report(mode, seed);
    }

    private static final class Scene {
        FastWorld[] timeline;
        FastWorld world;
        FastPlayer start;
        final FastPlayer levels = new FastPlayer();
        double[] region;
        final List<List<InputRow>> routes = new ArrayList<List<InputRow>>();
        final List<String> names = new ArrayList<String>();
        ProofRules rules;
        de.legoshi.parkourcalc.core.sim.AABB goal;

        FastWorld at(int tick) {
            return timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)];
        }

        ProofRules rules() {
            if (rules == null) rules = new ProofRules(timeline, world, region, levels);
            return rules;
        }

        boolean inside(FastPlayer p) {
            return p.posX > region[0] + 2 && p.posY > region[1] + 2 && p.posZ > region[2] + 2
                    && p.posX < region[3] - 2 && p.posY < region[4] - 3 && p.posZ < region[5] - 2;
        }
    }

    private Scene arenaScene() {
        Scene scene = new Scene();
        if (Boolean.getBoolean("pkc.contain.potions")) ExactBlocksArena.potions(random, scene.levels);
        int[][] offsets = {{4800, 8450}, {0, 0}, {-5, -5}, {-700, 123}, {4095, -4}};
        int[] offset = offsets[random.nextInt(offsets.length)];
        String kind = System.getProperty("pkc.contain.arena", "mixed");
        scene.world = kind.equals("later") ? ExactBlocksArena.later(random, offset[0], offset[1]) : kind.equals("webs") ? ExactBlocksArena.webs(random, offset[0], offset[1]) : ExactWaterArena.builds(kind) ? ExactWaterArena.build(random, offset[0], offset[1], kind) : kind.equals("water") ? ProofWalks.waterArena(random, offset[0], offset[1]) : kind.equals("ladders") ? ProofWalks.ladderArena(random, offset[0], offset[1]) : kind.equals("bounce") ? ProofWalks.bounceArena(random, offset[0], offset[1]) : kind.equals("posts") || kind.equals("mixed") && random.nextInt(5) == 0 ? ProofWalks.postArena(random, offset[0], offset[1])
                : kind.equals("thin") || kind.equals("mixed") && random.nextInt(3) == 0
                ? ProofWalks.thinArena(random, offset[0], offset[1]) : ProofWalks.arena(random, offset[0], offset[1]);
        if (kind.equals("webs") && random.nextInt(4) == 0 || kind.equals("changing") || kind.equals("mixed") && random.nextInt(4) == 0) scene.timeline = ProofWalks.changing(scene.world, random, 60);
        if ("1.12.2".equals(System.getProperty("pkc.contain.rules"))) for (FastWorld w : scene.timeline == null ? new FastWorld[] {scene.world} : scene.timeline) w.play(MovementRules.V1_12_2);
        scene.region = new double[] {scene.world.minX() - 3, scene.world.minY() - 3, scene.world.minZ() - 3,
                scene.world.maxX() + 4, scene.world.maxY() + 4, scene.world.maxZ() + 4};
        return scene;
    }

    private static Scene caseScene() throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        String line = Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8).get(0);
        RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, line.trim().split("\\s+"), 1);
        Scene scene = new Scene();
        scene.timeline = p.timeline;
        scene.world = p.world;
        scene.goal = p.goal.region();
        scene.start = ((FastSimulator.State) p.start).player.copy();
        if (p.target > 0) {
            scene.routes.add(new ArrayList<InputRow>(p.reference.subList(0, p.target)));
            scene.names.add("reference");
        }
        for (String path : System.getProperty("pkc.contain.rows", "").split(",")) {
            if (path.isEmpty()) continue;
            List<InputRow> rows = RouteBenchSuite.loadRows(path);
            boolean lands = p.replays(rows);
            System.out.println("ROWS " + path + " " + rows.size() + " lands " + lands);
            scene.routes.add(rows);
            scene.names.add(path);
        }
        double reach = Double.parseDouble(System.getProperty("pkc.contain.reach", "24"));
        FastPlayer s = scene.start;
        scene.region = new double[] {s.posX - reach, s.posY - 14, s.posZ - reach, s.posX + reach, s.posY + 14, s.posZ + reach};
        return scene;
    }

    private static final class Walker {
        final FastPlayer player;
        ProofWalks.Driver driver;
        ProofNode node;
        List<InputRow> route;
        int until;
        double noise;

        Walker(FastPlayer player) {
            this.player = player;
        }
    }

    private int choose(Scene scene, FastWorld world, Walker w, int tick) {
        if (w.route != null && tick < w.until && tick < w.route.size()) {
            InputRow row = w.route.get(tick);
            int keys = keysOf(row);
            if (w.noise > 0.0 && random.nextInt(30) == 0) keys ^= 1 << random.nextInt(7);
            Float yaw = row.getYaw();
            if (yaw != null) w.player.yaw = row.isYawLocked() ? yaw : w.player.yaw + yaw;
            w.player.yaw += (float) (random.nextGaussian() * w.noise);
            return keys;
        }
        int keys = w.driver.keys(world, w.player);
        w.player.yaw = w.driver.yaw();
        return keys;
    }

    private static int keysOf(InputRow row) {
        FastSimulator sim = new FastSimulator(new FastMovement() {
            @Override
            public void reset(FastPlayer p, double x, double y, double z, double vx, double vy, double vz, float yaw) {
            }

            @Override
            public void setPosition(FastPlayer p, double x, double y, double z) {
            }

            @Override
            public void tick(FastPlayer p, int keys) {
                p.medium = keys;
            }
        });
        sim.applyInput(row);
        sim.tick();
        return sim.player().medium;
    }

    private Walker newWalker(Scene scene, Movement189 model) {
        FastPlayer from = scene.start != null ? scene.start.copy() : ProofWalks.randomState(scene.world, model, random);
        if (from == null) return null;
        from.speed = scene.levels.speed;
        from.slowness = scene.levels.slowness;
        from.jumpBoost = scene.levels.jumpBoost;
        Walker w = new Walker(from);
        w.driver = new ProofWalks.Driver(random);
        if (!scene.routes.isEmpty() && random.nextInt(5) != 0) {
            w.route = scene.routes.get(random.nextInt(scene.routes.size()));
            w.until = random.nextInt(w.route.size() + 1);
            double[] noises = {0.0, 1e-4, 1e-2, 0.3, 3.0};
            w.noise = noises[random.nextInt(noises.length)];
        }
        return w;
    }

    private void walks(Scene fixed) {
        while (System.nanoTime() < end) {
            Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            for (int i = 0; i < 200; i++) {
                Walker w = newWalker(scene, model);
                if (w == null) break;
                paths++;
                int length = 10 + random.nextInt(41);
                for (int t = 0; t < length && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(t);
                    int keys = choose(scene, world, w, t);
                    FastPlayer before = w.player.copy();
                    model.world(world).tick(w.player, keys);
                    events.observe(world, before, keys, w.player);
                    states++;
                }
            }
        }
    }

    private static String key(ProofNode n) {
        return Double.doubleToLongBits(n.y) + " " + Double.doubleToLongBits(n.vy) + " " + n.ground + " " + n.cellX + " " + n.cellZ + " " + n.gait;
    }

    private static ProofSet spot(double x, double z, double vx, double vz) {
        return Boolean.getBoolean("pkc.contain.box") ? ProofBox.at(x, z, vx, vz) : ProofSet.point(x, z, vx, vz);
    }

    private ProofNode pointNode(ProofRules rules, FastPlayer p, int tick) {
        return new ProofNode(tick, p.posY, p.motionY, p.onGround, rules.cellX(p), rules.cellZ(p), ProofNode.gait(p),
                spot(p.posX, p.posZ, p.motionX, p.motionZ), null);
    }

    private List<ProofNode> step(ProofRules rules, ProofNode node) {
        List<ProofNode> out = new ArrayList<ProofNode>();
        rules.step(node, out::add);
        steps++;
        outcomes += out.size();
        widest = Math.max(widest, out.size());
        return out;
    }

    private static boolean vertical(ProofNode n, FastPlayer p) {
        return Math.abs(n.y - p.posY) <= 1e-9 && Math.abs(n.vy - p.motionY) <= 1e-9 && n.ground == p.onGround;
    }

    private static boolean cell(ProofRules rules, ProofNode n, FastPlayer p) {
        return rules.inTile(n, p) && ExactGaitMatch.matches(n.gait, p);
    }

    private static boolean holds(ProofRules rules, ProofNode n, FastPlayer p) {
        return vertical(n, p) && cell(rules, n, p) && n.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, TOLERANCE);
    }

    private ProofNode find(ProofRules rules, List<ProofNode> out, FastPlayer p) {
        ProofNode found = null;
        int seen = 0;
        for (ProofNode n : out) {
            if (n.crouched() == p.lowBox && holds(rules, n, p) && random.nextInt(++seen) == 0) found = n;
        }
        for (ProofNode n : found != null ? Collections.<ProofNode>emptyList() : out) {
            if (holds(rules, n, p) && random.nextInt(++seen) == 0) found = n;
        }
        return found;
    }

    private boolean check(Scene scene, ProofNode node, List<ProofNode> out, FastPlayer before, int keys, FastPlayer after, int tick) {
        states++;
        for (ProofNode n : out) if (holds(scene.rules(), n, after)) return true;
        FastWorld world = scene.at(tick);
        if (before.inWater || before.inWeb || (nearWet(world, before) || nearWet(world, after)) && flags(scene.rules(), node)) {
            count("beside a liquid, rules say unsupported");
            return true;
        }
        fault(scene, node, out, before, keys, after, tick);
        return false;
    }

    private void fault(Scene scene, ProofNode node, List<ProofNode> out, FastPlayer before, int keys, FastPlayer after, int tick) {
        ProofRules rules = scene.rules();
        FastWorld world = scene.at(tick);
        int height = 0;
        int place = 0;
        double miss = Double.POSITIVE_INFINITY;
        for (ProofNode n : out) {
            if (!vertical(n, after)) continue;
            height++;
            if (!cell(rules, n, after)) continue;
            place++;
            miss = Math.min(miss, miss(n, after));
        }
        String kind = out.isEmpty() ? "NO OUTCOME" : height == 0 ? "NO HEIGHT" : place == 0 ? "NO CELL" : "OUTSIDE SET";
        ProofWalks.Counters one = new ProofWalks.Counters();
        one.observe(world, before, keys, after);
        boolean point = find(rules, step(rules, pointNode(rules, before, tick)), after) == null;
        String signature = kind + (point ? " (point)" : " (set only)");
        Long count = faults.get(signature);
        faults.put(signature, count == null ? 1L : count + 1L);
        if (count != null && count >= show) return;
        System.out.println("FAULT " + signature + " miss " + miss + " tick " + tick);
        System.out.println("  before " + state(before) + " sprinting " + before.sprinting + " jumpTicks " + before.jumpTicks + " maxY " + before.maxY + " factor " + before.jumpMovementFactor);
        System.out.println("  input " + keyNames(keys) + " yaw " + after.yaw + "f");
        System.out.println("  after  " + state(after) + " cell " + rules.cellX(after) + " " + rules.cellZ(after));
        System.out.println("  events " + one.happened());
        System.out.println("  node y " + node.y + " vy " + node.vy + " ground " + node.ground + " cell " + node.cellX + " " + node.cellZ);
        for (int x = ProofWalks.floor(before.posX) - 1; x <= ProofWalks.floor(before.posX) + 1; x++) {
            for (int z = ProofWalks.floor(before.posZ) - 1; z <= ProofWalks.floor(before.posZ) + 1; z++) {
                BlockKind under = world.at(x, ProofWalks.floor(before.posY - 0.2), z);
                java.util.Set<String> all = new java.util.TreeSet<String>();
                for (FastWorld w : worlds(scene, 60)) all.add(w.at(x, ProofWalks.floor(before.posY - 0.2), z).id);
                System.out.println("    under " + x + " " + z + " " + under.id + " of " + all);
            }
        }
        int listed = 0;
        List<ProofNode> exact = step(rules, pointNode(rules, before, tick));
        for (ProofNode n : exact) {
            if (n.set.contains(after.posX, after.posZ, after.motionX, after.motionZ, 1e-3)) System.out.println("    exact y " + n.y + " vy " + n.vy + " ground " + n.ground + " gait " + n.gait + " of " + ProofNode.gait(after) + " in tile " + rules.inTile(n, after) + " miss " + miss(n, after) + " tile " + rules.tile(n).x0 + ".." + rules.tile(n).x1 + " " + rules.tile(n).z0 + ".." + rules.tile(n).z1
                    + " at " + rules.linesX.inside(rules.cellX(after), after.posX, after.posX) + " " + rules.linesZ.inside(rules.cellZ(after), after.posZ, after.posZ));
        }
        for (ProofNode n : out) {
            if (listed++ > 14) break;
            System.out.println("    out y " + n.y + " vy " + n.vy + " ground " + n.ground + " cell " + n.cellX + " " + n.cellZ + " x " + -n.set.support(-1, 0, 0) + ".." + n.set.support(1, 0, 0)
                    + " z " + -n.set.support(0, -1, 0) + ".." + n.set.support(0, 1, 0) + (vertical(n, after) ? " height" : "") + (cell(rules, n, after) ? " cell" : ""));
        }
        for (double[] b : ProofWalks.boxes(world, before.minX - 0.6, before.minY - 0.8, before.minZ - 0.6, before.maxX + 0.6, before.maxY + 0.7, before.maxZ + 0.6)) {
            System.out.println("    box " + Arrays.toString(b) + " " + world.at(ProofWalks.floor((b[0] + b[3]) / 2), ProofWalks.floor(b[1]), ProofWalks.floor((b[2] + b[5]) / 2)).id);
        }
    }

    private static double miss(ProofNode n, FastPlayer p) {
        double low = TOLERANCE;
        double high = 1e3;
        if (!n.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, high)) return Double.POSITIVE_INFINITY;
        for (int i = 0; i < 60; i++) {
            double middle = Math.sqrt(low * high);
            if (n.set.contains(p.posX, p.posZ, p.motionX, p.motionZ, middle)) high = middle;
            else low = middle;
        }
        return high;
    }

    private static String state(FastPlayer p) {
        return "x " + p.posX + " y " + p.posY + " z " + p.posZ + " vx " + p.motionX + " vy " + p.motionY + " vz " + p.motionZ + " ground " + p.onGround;
    }

    private static String keyNames(int keys) {
        String names = "WSADJNR";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < names.length(); i++) if ((keys & 1 << i) != 0) out.append(names.charAt(i));
        return out.length() == 0 ? "none" : out.toString();
    }

    private void ticks(Scene fixed) {
        while (System.nanoTime() < end) {
            Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            for (int i = 0; i < 60 && System.nanoTime() < end; i++) {
                Walker w = newWalker(scene, model);
                if (w == null) break;
                int lead = scene.start == null ? random.nextInt(16) : random.nextInt(50);
                int tick = 0;
                while (tick < lead && scene.inside(w.player)) {
                    int keys = choose(scene, scene.at(tick), w, tick);
                    model.world(scene.at(tick)).tick(w.player, keys);
                    tick++;
                }
                if (!scene.inside(w.player)) continue;
                paths++;
                oneTick(scene, model, w.player, tick);
            }
        }
    }

    private void hunt(Scene fixed) {
        ProofWalks.Counters seen = new ProofWalks.Counters();
        ProofWalks.Counters one = new ProofWalks.Counters();
        long most = Long.getLong("pkc.contain.each", 400L);
        while (System.nanoTime() < end) {
            Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            for (int i = 0; i < 3000 && System.nanoTime() < end; i++) {
                Walker w = newWalker(scene, model);
                if (w == null) break;
                int length = scene.start == null ? random.nextInt(20) : 50;
                for (int t = 0; t < length && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(t);
                    if (random.nextInt(8) == 0 && ProofWalks.free(world, w.player.posX, w.player.posY, w.player.posZ)) {
                        w.player.copyFrom(ProofWalks.jitter(world, w.player, model.world(world), random));
                    }
                    int keys = choose(scene, world, w, t);
                    FastPlayer before = w.player.copy();
                    model.world(world).tick(w.player, keys);
                    one.clear();
                    one.observe(world, before, keys, w.player);
                    seen.add(one);
                    if (!one.anyUnder(events, most)) continue;
                    events.add(one);
                    ProofRules rules = scene.rules();
                    ProofNode point = pointNode(rules, before, t);
                    check(scene, point, step(rules, point), before, keys, w.player, t);
                    paths++;
                }
            }
        }
        for (String name : ProofWalks.NAMES) {
            if (events.get(name) < 20L) System.out.println("RARE " + name + " happened " + seen.get(name) + " checked " + events.get(name));
        }
    }

    private void oneTick(Scene scene, Movement189 model, FastPlayer at, int tick) {
        FastWorld world = scene.at(tick);
        ProofRules rules = scene.rules();
        model.world(world);
        FastPlayer base = random.nextInt(3) == 0 ? at.copy() : ProofWalks.jitter(world, at, model, random);
        if (random.nextInt(2) == 0) {
            base.yaw = ProofWalks.longYaw(random);
            ProofWalks.aimAtLine(world, base, random.nextInt(ANY_KEYS), model, random);
        }
        ProofNode point = pointNode(rules, base, tick);
        List<ProofNode> out = step(rules, point);
        double[] best = new double[8];
        Arrays.fill(best, Double.NEGATIVE_INFINITY);
        tryInputs(scene, model, world, point, out, base, tick, 60, best);
        double worst = 0.0;
        for (int a = 0; a < best.length; a++) {
            double dx = Math.cos(a * Math.PI / 4);
            double dz = Math.sin(a * Math.PI / 4);
            double most = Double.NEGATIVE_INFINITY;
            for (ProofNode n : out) most = Math.max(most, n.set.support(dx, dz, 0.0));
            worst = Math.max(worst, most - best[a]);
        }
        slack.add(new double[] {worst});
        FastPlayer other = base.copy();
        double wide = random.nextInt(2) == 0 ? 1e-4 : 0.03;
        double shiftX = (random.nextDouble() - 0.5) * wide;
        double shiftZ = (random.nextDouble() - 0.5) * wide;
        double top = other.maxY;
        model.setPosition(other, base.posX + shiftX, base.posY, base.posZ + shiftZ);
        other.maxY = top;
        other.motionX += (random.nextDouble() - 0.5) * wide * 4;
        other.motionZ += (random.nextDouble() - 0.5) * wide * 4;
        if (!cell(rules, point, other) || !ProofWalks.free(world, other.posX, other.posY, other.posZ)) return;
        ProofSet set = point.set.copy();
        set.join(spot(other.posX, other.posZ, other.motionX, other.motionZ));
        ProofNode node = new ProofNode(tick, point.y, point.vy, point.ground, point.cellX, point.cellZ, point.gait, set, point.tile);
        List<ProofNode> both = step(rules, node);
        tryInputs(scene, model, world, node, both, base, tick, 12, null);
        tryInputs(scene, model, world, node, both, other, tick, 12, null);
        for (int i = 0; i < 4; i++) {
            double part = random.nextDouble();
            FastPlayer mixed = base.copy();
            model.setPosition(mixed, base.posX + part * (other.posX - base.posX), base.posY, base.posZ + part * (other.posZ - base.posZ));
            mixed.maxY = top;
            mixed.motionX = base.motionX + part * (other.motionX - base.motionX);
            mixed.motionZ = base.motionZ + part * (other.motionZ - base.motionZ);
            tryInputs(scene, model, world, node, both, mixed, tick, 8, null);
        }
    }

    private void tryInputs(Scene scene, Movement189 model, FastWorld world, ProofNode node, List<ProofNode> out, FastPlayer base, int tick, int count, double[] best) {
        base.inWeb = tick > 0 && ExactBlocks.sticks(scene.at(tick - 1), base.posX, base.posZ, base.posY, base.posY + (double) 1.8F);
        for (int i = 0; i < count; i++) {
            FastPlayer after = base.copy();
            after.yaw = random.nextInt(2) == 0 ? ProofWalks.longYaw(random) : random.nextInt(4) == 0 ? base.yaw : random.nextFloat() * 360.0F - 180.0F;
            int keys = random.nextInt(ANY_KEYS);
            if (random.nextInt(3) == 0) keys &= ~(FastMovement.S | FastMovement.SNEAK);
            if (random.nextInt(4) == 0) keys |= FastMovement.SNEAK;
            FastPlayer before = after.copy();
            model.world(world).tick(after, keys);
            events.observe(world, before, keys, after);
            check(scene, node, out, before, keys, after, tick);
            if (best != null) {
                for (int a = 0; a < best.length; a++) {
                    best[a] = Math.max(best[a], after.posX * Math.cos(a * Math.PI / 4) + after.posZ * Math.sin(a * Math.PI / 4));
                }
            }
        }
    }

    private static final class Place {
        final ProofNode node;
        ProofSet stepped;
        List<ProofNode> out;
        Place[] targets;

        Place(ProofNode node) {
            this.node = node;
        }
    }

    private void wholePaths(Scene fixed) {
        int crowd = Integer.getInteger("pkc.contain.crowd", 1000);
        int rounds = Integer.getInteger("pkc.contain.rounds", 12);
        int sources = Integer.getInteger("pkc.contain.sources", 2);
        int fresh = Integer.getInteger("pkc.contain.fresh", 600);
        while (System.nanoTime() < end) {
            Scene scene = fixed != null ? fixed : arenaScene();
            ProofRules rules = scene.rules();
            Movement189 model = Movement189.on(scene.world);
            List<FastPlayer> origins = new ArrayList<FastPlayer>();
            for (int i = 0; i < sources; i++) {
                Walker w = newWalker(scene, model);
                if (w != null) origins.add(w.player);
            }
            if (origins.isEmpty()) continue;
            List<Map<String, Place>> layers = new ArrayList<Map<String, Place>>();
            for (int t = 0; t <= 51; t++) layers.add(new java.util.HashMap<String, Place>());
            for (int round = 0; round < rounds && System.nanoTime() < end; round++) {
                for (int i = 0; i < crowd && System.nanoTime() < end; i++) {
                    Walker w = newWalker(scene, model);
                    if (w == null) continue;
                    w.player.copyFrom(origins.get(i % origins.size()));
                    walkOne(scene, rules, model, w, layers, fresh);
                }
            }
        }
    }

    private Place joined(Map<String, Place> layer, ProofNode found) {
        String k = key(found);
        Place place = layer.get(k);
        if (place == null) {
            place = new Place(new ProofNode(found.tick, found.y, found.vy, found.ground, found.cellX, found.cellZ, found.gait, found.set.copy(), found.tile));
            layer.put(k, place);
        } else {
            place.node.set.join(found.set);
        }
        return place;
    }

    private void walkOne(Scene scene, ProofRules rules, Movement189 model, Walker w, List<Map<String, Place>> layers, int fresh) {
        paths++;
        Place place = joined(layers.get(0), pointNode(rules, w.player, 0));
        int length = 10 + random.nextInt(41);
        for (int t = 0; t < length && scene.inside(w.player); t++) {
            FastWorld world = scene.at(t);
            if (random.nextInt(fresh) == 0) place = new Place(pointNode(rules, w.player, t));
            if (place.out == null || !place.stepped.contains(w.player.posX, w.player.posZ, w.player.motionX, w.player.motionZ, 1e-10)) {
                if (System.nanoTime() > end) return;
                place.stepped = place.node.set.copy();
                place.out = step(rules, place.node);
                place.targets = new Place[place.out.size()];
            }
            int keys = choose(scene, world, w, t);
            FastPlayer before = w.player.copy();
            model.world(world).tick(w.player, keys);
            events.observe(world, before, keys, w.player);
            if (!check(scene, place.node, place.out, before, keys, w.player, t)) return;
            ProofNode found = find(rules, place.out, w.player);
            if (found == null) return;
            if (found.tick != t + 1) throw new IllegalStateException("outcome tick " + found.tick + " after tick " + t);
            int index = place.out.indexOf(found);
            if (place.targets[index] == null) place.targets[index] = joined(layers.get(t + 1), found);
            place = place.targets[index];
        }
    }

    private void sets() {
        double[] keeps = {0.91F, 0.6F * 0.91F, 0.98F * 0.91F, 0.8F * 0.91F, 0.91F * 0.4};
        while (System.nanoTime() < end) {
            paths++;
            double span = random.nextInt(2) == 0 ? 1e-3 : 0.5;
            double atX = random.nextInt(3) * 2400.0 - 700.0;
            double atZ = random.nextInt(3) * 4200.0 - 3.0;
            List<double[]> cloud = new ArrayList<double[]>();
            ProofSet set = null;
            for (int i = 0; i < 1 + random.nextInt(5); i++) {
                double[] q = {atX + random.nextDouble() * span, atZ + random.nextDouble() * span,
                        (random.nextDouble() - 0.5) * 0.4, (random.nextDouble() - 0.5) * 0.4};
                cloud.add(q);
                ProofSet one = ProofSet.point(q[0], q[1], q[2], q[3]);
                if (set == null) set = one;
                else set.join(one);
            }
            StringBuilder done = new StringBuilder();
            for (int round = 0; round < 40 && set != null; round++) {
                set = mutate(set, cloud, done, keeps);
                if (cloud.isEmpty()) break;
                if (cloud.size() < 60) {
                    double[] a = cloud.get(random.nextInt(cloud.size()));
                    double[] b = cloud.get(random.nextInt(cloud.size()));
                    double part = random.nextDouble();
                    double[] mixed = new double[4];
                    for (int i = 0; i < 4; i++) mixed[i] = a[i] + part * (b[i] - a[i]);
                    cloud.add(mixed);
                }
                boolean broken = set == null || set.empty();
                for (double[] q : cloud) {
                    states++;
                    if (!broken && set.contains(q[0], q[1], q[2], q[3], TOLERANCE)) {
                        double angle = random.nextDouble() * 2 * Math.PI;
                        double lead = (random.nextDouble() - 0.3) * 20;
                        double value = Math.cos(angle) * (q[0] + lead * q[2]) + Math.sin(angle) * (q[1] + lead * q[3]);
                        if (value <= set.support(Math.cos(angle), Math.sin(angle), lead) + 1e-6) continue;
                    }
                    broken = true;
                }
                if (broken) {
                    String name = done.substring(done.lastIndexOf(";") + 1);
                    Long count = faults.get(name);
                    faults.put(name, count == null ? 1L : count + 1L);
                    if (count == null) System.out.println("SETFAULT after " + done);
                    break;
                }
            }
        }
    }

    private ProofSet mutate(ProofSet set, List<double[]> cloud, StringBuilder done, double[] keeps) {
        int kind = random.nextInt(9);
        if (kind == 8) {
            done.append(";meet");
            ProofSet one = set.copy();
            ProofSet two = set.copy();
            double[] far = cloud.get(0);
            for (ProofSet grown : new ProofSet[] {one, two}) {
                grown.join(ProofSet.point(far[0] + (random.nextDouble() - 0.5) * 0.2, far[1] + (random.nextDouble() - 0.5) * 0.2,
                        far[2] + (random.nextDouble() - 0.5) * 0.1, far[3] + (random.nextDouble() - 0.5) * 0.1));
            }
            return one.meets(two) ? one.meet(two) : null;
        }
        double[] pick = cloud.get(random.nextInt(cloud.size()));
        int axis = random.nextInt(2);
        if (kind == 0) {
            done.append(";stopSlow");
            ProofSet out = set.stopSlow(0.005);
            for (double[] q : cloud) {
                if (Math.abs(q[2]) < 0.005) q[2] = 0.0;
                if (Math.abs(q[3]) < 0.005) q[3] = 0.0;
            }
            return out;
        }
        if (kind == 1) {
            done.append(";push");
            double radius = random.nextInt(2) == 0 ? 0.026 : 0.33;
            for (double[] q : cloud) {
                double angle = random.nextDouble() * 2 * Math.PI;
                double r = random.nextInt(3) == 0 ? radius * random.nextDouble() : radius;
                q[2] += r * Math.cos(angle);
                q[3] += r * Math.sin(angle);
            }
            return set.push(radius);
        }
        if (kind == 2) {
            done.append(";clampSpeed");
            for (double[] q : cloud) {
                q[2] = Math.max(-0.15, Math.min(0.15, q[2]));
                q[3] = Math.max(-0.15, Math.min(0.15, q[3]));
            }
            return set.clampSpeed(0.15);
        }
        if (kind <= 5) {
            int what = kind - 3;
            double base = what == 0 ? pick[axis] : what == 1 ? pick[axis] + pick[2 + axis] : pick[2 + axis];
            double low = random.nextInt(3) == 0 ? Double.NEGATIVE_INFINITY : base - random.nextInt(2) * random.nextDouble() * 0.3;
            double high = random.nextInt(3) == 0 ? Double.POSITIVE_INFINITY : base + random.nextInt(2) * random.nextDouble() * 0.3;
            done.append(what == 0 ? ";cutPlace" : what == 1 ? ";cutNext" : ";cutSpeed");
            List<double[]> kept = new ArrayList<double[]>();
            for (double[] q : cloud) {
                double v = what == 0 ? q[axis] : what == 1 ? q[axis] + q[2 + axis] : q[2 + axis];
                if (v >= low && v <= high) kept.add(q);
            }
            cloud.clear();
            cloud.addAll(kept);
            return what == 0 ? set.cutPlace(axis, low, high) : what == 1 ? set.cutNext(axis, low, high) : set.cutSpeed(axis, low, high);
        }
        double keepX = keeps[random.nextInt(keeps.length)];
        double keepZ = random.nextInt(2) == 0 ? keepX : keeps[random.nextInt(keeps.length)];
        double stopX = random.nextInt(5) == 0 ? pick[0] + 0.1 : Double.NaN;
        double stopZ = random.nextInt(5) == 0 ? pick[1] - 0.1 : Double.NaN;
        done.append(keepX == keepZ ? ";advance" : ";advance uneven").append(Double.isNaN(stopX) && Double.isNaN(stopZ) ? "" : " stop");
        for (double[] q : cloud) {
            q[0] = Double.isNaN(stopX) ? q[0] + q[2] : stopX;
            q[1] = Double.isNaN(stopZ) ? q[1] + q[3] : stopZ;
            q[2] = Double.isNaN(stopX) ? q[2] * keepX : 0.0;
            q[3] = Double.isNaN(stopZ) ? q[3] * keepZ : 0.0;
        }
        return set.advance(stopX, stopZ, keepX, keepZ);
    }

    private void reach(Scene fixed, boolean whole) throws Exception {
        int longest = Integer.getInteger("pkc.contain.ticks", whole ? 12 : 45);
        int perScene = whole ? 3 : 40;
        while (System.nanoTime() < end) {
            boolean chain = fixed == null && Boolean.getBoolean("pkc.contain.chain");
            if (chain) {
                List<FastPlayer> path = new ArrayList<FastPlayer>();
                List<Integer> keys = new ArrayList<Integer>();
                Scene scene = chainScene(path, keys);
                int last = path.size() - 1;
                while (last > 0 && !(path.get(last).onGround && (Boolean.getBoolean("pkc.contain.floating") || standsOnTop(scene.at(last), path.get(last))))) last--;
                if (last < 3) continue;
                paths++;
                if (whole) searchPath(scene, path, keys, last);
                else reachPath(scene, path, keys, last);
                continue;
            }
            Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            for (int i = 0; i < perScene && System.nanoTime() < end; i++) {
                Walker w = newWalker(scene, model);
                if (w == null) break;
                List<FastPlayer> path = new ArrayList<FastPlayer>();
                List<Integer> keys = new ArrayList<Integer>();
                path.add(w.player.copy());
                for (int t = 0; t < longest && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(t);
                    FastPlayer before = w.player.copy();
                    keys.add(choose(scene, world, w, t));
                    model.world(world).tick(w.player, keys.get(t));
                    events.observe(world, before, keys.get(t), w.player);
                    path.add(w.player.copy());
                }
                int last = path.size() - 1;
                while (last > 0 && !(path.get(last).onGround && (Boolean.getBoolean("pkc.contain.floating") || standsOnTop(scene.at(last), path.get(last))))) last--;
                if (last < 3) continue;
                paths++;
                if (whole) searchPath(scene, path, keys, last);
                else reachPath(scene, path, keys, last);
            }
        }
    }

    private static List<FastWorld> worlds(Scene scene, int ticks) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        for (int t = 0; t <= ticks; t++) {
            boolean known = false;
            for (FastWorld w : out) known |= w == scene.at(t);
            if (!known) out.add(scene.at(t));
        }
        return out;
    }

    private static ProofSearch.Goal goal(FastPlayer at, double room) {
        return new ProofSearch.Goal(at.posX - room, at.posX + room, at.posZ - room, at.posZ + room, at.posY, 1e-4);
    }

    private Scene reachScene;
    private final Map<Double, ProofReach> reaches = new java.util.HashMap<Double, ProofReach>();
    private long pathsBack;

    private void reachPath(Scene scene, List<FastPlayer> path, List<Integer> keys, int last) {
        FastPlayer target = path.get(last);
        if (reachScene != scene) {
            reachScene = scene;
            reaches.clear();
        }
        ProofReach known = reaches.get(target.posY);
        if (known == null && reaches.size() >= Integer.getInteger("pkc.contain.goals", 3)) return;
        if (known == null) {
            known = new ProofReach(worlds(scene, 60), scene.region, target.posY, 1e-4, 60);
            reaches.put(target.posY, known);
        }
        ProofReach reach = known;
        pathsBack++;
        ProofSearch search = new ProofSearch(null, reach, goal(target, 1e-6), last, 1, 1, 0.02, true, 1L, null);
        for (int t = last; t >= 0 && System.nanoTime() < end; t--) {
            FastPlayer q = path.get(t);
            states++;
            ProofNode node = new ProofNode(t, q.posY, q.motionY, q.onGround, 0, 0, ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ));
            double[] lines = reach.ways(last - t, q.posY, q.motionY, q.onGround);
            if (search.alive(node, lines)) continue;
            String name = lines.length == 0 ? "PRUNED BY HEIGHT" : "PRUNED BY PLACE";
            Long count = faults.get(name);
            faults.put(name, count == null ? 1L : count + 1L);
            if (count == null || count < show) {
                System.out.println("FAULT " + name + " " + (last - t) + " ticks before the goal " + state(target));
                for (int k = t; k <= Math.min(last, t + 8); k++) {
                    System.out.println("  " + state(path.get(k)) + (k < last ? " keys " + keyNames(keys.get(k)) + " yaw " + path.get(k + 1).yaw : ""));
                }
            }
            break;
        }
    }

    private void searchPath(Scene scene, List<FastPlayer> path, List<Integer> keys, int last) throws Exception {
        FastPlayer target = path.get(last);
        FastPlayer first = path.get(0);
        ProofMap map = new ProofMap(worlds(scene, last), scene.region, goal(target, 1e-6), first);
        map.limit(last, new ProofNode(0, first.posY, first.motionY, first.onGround, 0, 0, ProofSet.point(first.posX, first.posZ, first.motionX, first.motionZ)));
        final ProofReach reach = new ProofReach(worlds(scene, last), scene.region, target.posY, 1e-4, last, Boolean.getBoolean("pkc.contain.nomapreach") ? null : map);
        final int[] lost = {-1, 0};
        final double[] miss = {Double.POSITIVE_INFINITY};
        ProofSearch.Watch watch = (tick, entries) -> {
            FastPlayer q = path.get(tick);
            states++;
            steps += entries.size();
            lost[1] = tick;
            if (lost[0] >= 0) return;
            for (ProofSearch.Entry e : entries) {
                if (q.posY < e.low - 1e-9 || q.posY > e.high + 1e-9 || Math.abs(e.node.vy - q.motionY) > 1e-9 || e.node.ground != q.onGround || !ExactGaitMatch.matches(e.node.gait, q)) continue;
                if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, TOLERANCE)) return;
                miss[0] = Math.min(miss[0], miss(e.node, q));
            }
            lost[0] = tick;
        };
        long nanos = (long) (Double.parseDouble(System.getProperty("pkc.contain.each", "3")) * 1e9);
        ProofSearch search = new ProofSearch(() -> new ProofRules(scene.timeline, scene.world, scene.region, scene.levels), reach, goal(target, 1e-6), last, 1,
                1 + random.nextInt(2) * 3, 0.02, !Boolean.getBoolean("pkc.contain.free"), nanos, watch);
        FastPlayer from = path.get(0);
        search.map = Boolean.getBoolean("pkc.contain.nomap") ? null : map;
        if ("webs".equals(System.getProperty("pkc.contain.arena"))) search.liquids = new ProofLiquids(worlds(scene, last), scene.region, goal(target, 1e-6), reach, first, last, map.slimes() > 0);
        ProofSearch.Result result = search.run(pointNode(scene.rules(), from, 0));
        if (result.stopped) {
            count("stopped by time");
            return;
        }
        if (result.goalTick >= 0 && lost[0] < 0) {
            count(result.goalTick == last ? "goal found at the path's own tick" : "goal found sooner");
            return;
        }
        if (search.unsupported) {
            count("lost, search says unsupported");
            return;
        }
        String name = lost[0] >= 0 ? "PATH LOST" : "GOAL NOT FOUND";
        Long known = faults.get(name);
        faults.put(name, known == null ? 1L : known + 1L);
        if (known != null && known >= show) return;
        System.out.println("FAULT " + name + " at " + lost[0] + " of " + last + " miss " + miss[0] + " goal " + state(target));
        for (int k = Math.max(0, lost[0] - 2); k <= Math.min(last, Math.max(0, lost[0] - 2) + 6); k++) {
            System.out.println("  " + state(path.get(k)) + (k < last ? " keys " + keyNames(keys.get(k)) + " yaw " + path.get(k + 1).yaw : ""));
        }
    }

    private final Map<String, Long> notes = new LinkedHashMap<String, Long>();

    private void count(String name) {
        Long known = notes.get(name);
        notes.put(name, known == null ? 1L : known + 1L);
    }

    private static boolean standsOnTop(FastWorld world, FastPlayer p) {
        for (double[] b : ProofWalks.boxes(world, p.minX, p.posY - 0.01, p.minZ, p.maxX, p.posY + 0.01, p.maxZ)) {
            if (Math.abs(b[4] - p.posY) < 1e-9) return true;
        }
        return false;
    }

    private void map(Scene fixed) {
        boolean chain = fixed == null && Boolean.parseBoolean(System.getProperty("pkc.contain.chain", "true"));
        int longest = Integer.getInteger("pkc.contain.ticks", 45);
        while (System.nanoTime() < end) {
            Scene scene = fixed;
            List<FastPlayer> path = new ArrayList<FastPlayer>();
            List<Integer> keys = new ArrayList<Integer>();
            if (chain) {
                scene = chainScene(path, keys);
            } else {
                if (scene == null) scene = arenaScene();
                Movement189 model = Movement189.on(scene.world);
                Walker w = newWalker(scene, model);
                if (w == null) continue;
                path.add(w.player.copy());
                for (int t = 0; t < longest && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(t);
                    keys.add(choose(scene, world, w, t));
                    model.world(world).tick(w.player, keys.get(t));
                    path.add(w.player.copy());
                }
            }
            int last = path.size() - 1;
            while (last > 0 && !(path.get(last).onGround && standsOnTop(scene.at(last), path.get(last)))) last--;
            if (last < 3) continue;
            paths++;
            mapPath(scene, path, keys, last);
        }
    }

    private Scene chainScene(List<FastPlayer> path, List<Integer> keys) {
        Scene scene = new Scene();
        scene.world = new FastWorld(-40, 50, -40, 40, 90, 40);
        scene.region = new double[] {-38, 52, -38, 38, 88, 38};
        double friction = random.nextInt(4) == 0 ? 0.98 : 0.6;
        boolean slime = random.nextInt(5) == 0 && Boolean.parseBoolean(System.getProperty("pkc.contain.slime", "true"));
        Movement189 model = Movement189.on(scene.world);
        FastPlayer p = new FastPlayer();
        model.setPosition(p, random.nextDouble() * 10 - 30, 70.0, random.nextDouble() * 10 - 30);
        p.motionY = ProofWalks.NORMAL_FALL;
        p.onGround = true;
        p.yaw = random.nextInt(4) == 0 ? -90.0F * random.nextInt(2) : -90.0F * random.nextFloat();
        p.sprinting = true;
        p.jumpMovementFactor = 0.026F;
        p.prevMoveForward = 1.0F;
        p.sprintingTicksLeft = 600;
        double speed = random.nextInt(2) * 0.35 * random.nextDouble();
        p.motionX = -Math.sin(Math.toRadians(p.yaw)) * speed;
        p.motionZ = Math.cos(Math.toRadians(p.yaw)) * speed;
        FastPlayer start = p.copy();
        boolean lips = Boolean.getBoolean("pkc.contain.lips");
        double room = new double[] {0.0, 0.0, 1.8125, 1.875, 2.0, 2.2, 2.5}[random.nextInt(7)];
        if (room > 0.0) {
            int y = (int) Math.floor(70.0 + room);
            BlockKind lid = BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 70.0 + room - y, 0, 1, 1, 1});
            for (int x = 0; x < 30; x++) for (int z = 0; z < 30; z++) scene.world.set((int) Math.floor(p.posX) - 1 + x, y, (int) Math.floor(p.posZ) - 1 + z, lid);
        }
        thinPad(scene.world, p, 70.0, slime, friction);
        int jumps = 2 + random.nextInt(4);
        int rests = random.nextInt(3) == 0 ? random.nextInt(4) : 0;
        double height = nextHeight(70.0);
        int length = 0;
        int rest = 0;
        List<Float> yaws = new ArrayList<Float>();
        for (; length < 60 && scene.inside(p); length++) {
            int press = FastMovement.W | FastMovement.SPRINT;
            if (random.nextInt(6) == 0) press |= random.nextBoolean() ? FastMovement.A : FastMovement.D;
            if (p.onGround && rest-- <= 0) press |= FastMovement.JUMP;
            if (p.onGround && (press & FastMovement.JUMP) == 0) thinPad(scene.world, p, p.posY, slime, friction);
            double fall = p.motionY;
            if (!p.onGround && fall < 0.0 && p.posY >= height && p.posY + fall <= height) {
                thinPad(scene.world, p, height, slime, friction);
                double left = p.posY - height;
                if (lips && left > 0.05) lip(scene.world, p, height + left * random.nextDouble() * 0.9);
            }
            p.yaw += (float) (random.nextGaussian() * (random.nextInt(8) == 0 ? 5.0 : 0.2));
            boolean air = !p.onGround;
            model.tick(p, press);
            keys.add(press);
            yaws.add(p.yaw);
            if (air && p.onGround) {
                if (--jumps <= 0) {
                    length++;
                    break;
                }
                height = nextHeight(p.posY);
                rest = rests;
            }
        }
        path.add(start.copy());
        FastPlayer q = start.copy();
        for (int t = 0; t < length; t++) {
            FastPlayer before = q.copy();
            q.yaw = yaws.get(t);
            model.tick(q, keys.get(t));
            events.observe(scene.world, before, keys.get(t), q);
            path.add(q.copy());
        }
        double[] box = {1e9, 1e9, 1e9, -1e9, -1e9, -1e9};
        for (FastPlayer at : path) {
            box[0] = Math.min(box[0], at.posX - 1.3);
            box[1] = Math.min(box[1], at.posY - 2.0);
            box[2] = Math.min(box[2], at.posZ - 1.3);
            box[3] = Math.max(box[3], at.posX + 1.3);
            box[4] = Math.max(box[4], at.posY + 3.0);
            box[5] = Math.max(box[5], at.posZ + 1.3);
        }
        scene.region = box;
        return scene;
    }

    private double nextHeight(double from) {
        double[] rises = {0.0, 0.0, 0.0, 0.0625, 0.5, 1.0, 1.0, 1.25, -0.5, -1.0, -2.0, -4.0};
        double next = from + rises[random.nextInt(rises.length)];
        return next < 55.0 ? 55.0 : next;
    }

    private void lip(FastWorld world, FastPlayer p, double top) {
        boolean alongX = Math.abs(p.motionX) > Math.abs(p.motionZ);
        double[] from = {p.posX - 0.2, p.posZ - 0.2};
        double[] to = {p.posX + 0.2, p.posZ + 0.2};
        int axis = alongX ? 0 : 1;
        double way = alongX ? p.motionX : p.motionZ;
        double face = (alongX ? p.posX : p.posZ) + Math.signum(way) * (0.301 + 0.5 * random.nextDouble() * Math.abs(way));
        from[axis] = Math.min(face, face + Math.signum(way) * 0.05);
        to[axis] = Math.max(face, face + Math.signum(way) * 0.05);
        int x = (int) Math.floor((from[0] + to[0]) / 2);
        int z = (int) Math.floor((from[1] + to[1]) / 2);
        int y = (int) Math.ceil(top) - 1;
        double[] box = {Math.max(0, from[0] - x), Math.max(0, top - y - 0.05), Math.max(0, from[1] - z), Math.min(1, to[0] - x), top - y, Math.min(1, to[1] - z)};
        BlockKind there = world.at(x, y, z);
        double[] boxes = java.util.Arrays.copyOf(there.boxes, there.boxCount * 6 + 6);
        System.arraycopy(box, 0, boxes, there.boxCount * 6, 6);
        world.set(x, y, z, BlockKind.of(there.boxCount == 0 ? "minecraft:stone" : there.id, 0, there.boxCount == 0 ? 0.6F : there.slipperiness, boxes));
    }

    private void thinPad(FastWorld world, FastPlayer p, double top, boolean slime, double friction) {
        double[] box = new double[6];
        int[] cell = new int[2];
        for (int axis = 0; axis < 2; axis++) {
            double at = axis == 0 ? p.posX : p.posZ;
            int pick = random.nextInt(3);
            double middle = at + (pick == 0 ? -0.29 : pick == 1 ? 0.29 : random.nextDouble() * 0.58 - 0.29);
            cell[axis] = (int) Math.floor(middle);
            box[axis * 2] = Math.max(0.0, middle - cell[axis] - 0.009);
            box[axis * 2 + 3] = Math.min(1.0, middle - cell[axis] + 0.009);
        }
        int y = (int) Math.ceil(top) - 1;
        box[1] = Math.max(0.0, top - y - 0.05);
        box[4] = top - y;
        if (world.at(cell[0], y, cell[1]).boxCount > 0) return;
        world.set(cell[0], y, cell[1], BlockKind.of(slime ? "minecraft:slime" : "minecraft:stone", 0, slime ? 0.8F : (float) friction, box));
    }

    private void mapPath(Scene scene, List<FastPlayer> path, List<Integer> keys, int last) {
        FastPlayer target = path.get(last);
        FastPlayer start = path.get(0);
        ProofMap map = new ProofMap(worlds(scene, last), scene.region, goal(target, 1e-6), start);
        map.limit(last, new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ)));
        boolean both = Boolean.parseBoolean(System.getProperty("pkc.contain.both", "true"));
        ProofReach reach = both ? new ProofReach(worlds(scene, last), scene.region, target.posY, 1e-4, last, map) : null;
        ProofSearch search = both ? new ProofSearch(null, reach, goal(target, 1e-6), last, 1, 1, 0.02, true, 1L, null) : null;
        boolean webs = "webs".equals(System.getProperty("pkc.contain.arena"));
        if (webs) {
            liquidsNow = new ProofLiquids(worlds(scene, last), scene.region, goal(target, 1e-6), reach, start, last, map.slimes() > 0);
        } else if ("water".equals(System.getProperty("pkc.contain.arena"))) {
            if (wet(scene.at(0), start) || !Boolean.getBoolean("pkc.contain.wetgoal") && target.posY < ProofWalks.FLOOR - 0.01) return;
            ProofReach any = reach != null ? reach : new ProofReach(worlds(scene, last), scene.region, target.posY, 1e-4, 1);
            liquidsNow = new ProofLiquids(worlds(scene, last), scene.region, goal(target, 1e-6), any, start, last, map.slimes() > 0);
        }
        if (ExactWater.ON) liquidsNow = new ProofLiquids(worlds(scene, last), scene.region, goal(target, 1e-6), reach, start, last, map.slimes() > 0, map);
        alongPath(scene, path, keys, last, goal(target, 1e-6), map, reach, search);
    }

    private void alongPath(Scene scene, List<FastPlayer> path, List<Integer> keys, int last, ProofSearch.Goal goal, ProofMap map, ProofReach reach, ProofSearch search) {
        FastPlayer target = path.get(last);
        boolean both = reach != null;
        int dry = last;
        if (liquidsNow != null && !ExactWater.ON && !"webs".equals(System.getProperty("pkc.contain.arena"))) {
            for (int t = last; t >= 0; t--) if (wet(scene.at(t), path.get(t))) dry = t;
            FastPlayer touch = path.get(dry);
            if (dry < last) count("paths through a liquid");
            if (dry < last && liquidsNow.late(touch.posX, touch.posZ, touch.posY, touch.posY, touch.motionY, last - dry)) {
                if (faults.merge("LIQUID CALLED LATE", 1L, Long::sum) <= show) {
                    System.out.println("FAULT LIQUID CALLED LATE " + (last - dry) + " ticks before the goal " + state(target));
                    for (int k = Math.max(0, dry - 1); k <= last; k++) System.out.println("  " + state(path.get(k)) + (k < last ? " keys " + keyNames(keys.get(k)) + " yaw " + path.get(k + 1).yaw : ""));
                    for (int x = ProofWalks.floor(touch.posX) - 1; x <= ProofWalks.floor(touch.posX) + 1; x++) {
                        for (int z = ProofWalks.floor(touch.posZ) - 1; z <= ProofWalks.floor(touch.posZ) + 1; z++) {
                            for (int y = ProofWalks.floor(touch.posY) - 1; y <= ProofWalks.floor(touch.posY) + 1; y++) System.out.println("    block " + x + " " + y + " " + z + " " + scene.at(dry).at(x, y, z).id);
                        }
                    }
                }
            }
        }
        for (int t = dry; t >= 0; t--) {
            FastPlayer q = path.get(t);
            states++;
            if (dry < last && t == dry) continue;
            ProofSet point = ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ);
            boolean pool = liquidsNow != null && liquidsNow.possible(new ProofNode(t, q.posY, q.motionY, q.onGround, 0, 0, point), q.posY, q.posY, last - t);
            if (pool && !ExactWater.ON) continue;
            boolean mapped = map.alive(point, q.posY, q.posY, q.motionY, q.onGround, last - t);
            double[] lines = both ? reach.ways(last - t, q.posY, q.motionY, q.onGround) : null;
            if (mapped && (!both || pool || search.alive(new ProofNode(t, q.posY, q.motionY, q.onGround, 0, 0, point), lines))) continue;
            String name = !mapped ? "PRUNED BY MAP" : lines.length == 0 ? "PRUNED BY HEIGHT WITH MAP" : "PRUNED BY PLACE WITH MAP";
            Long count = faults.get(name);
            faults.put(name, count == null ? 1L : count + 1L);
            if (count == null || count < show) {
                System.out.println("tops " + java.util.Arrays.toString(map.tops()) + " bounds " + java.util.Arrays.toString(map.bounds()));
                System.out.println("FAULT " + name + " " + (last - t) + " ticks before the goal, pads " + map.useful().length + " goal " + state(target));
                for (int k = map.useful().length == 0 ? 0 : t; k <= last; k++) {
                    double[] below = ProofWalks.boxes(scene.at(k), path.get(k).minX - 0.5, path.get(k).posY - 0.001, path.get(k).minZ - 0.5, path.get(k).maxX + 0.5, path.get(k).posY + 0.001, path.get(k).maxZ + 0.5)
                            .stream().findFirst().orElse(null);
                    System.out.println("  " + state(path.get(k)) + (k < last ? " keys " + keyNames(keys.get(k)) + " yaw " + path.get(k + 1).yaw : "") + (below == null ? "" : " pad " + java.util.Arrays.toString(below)));
                }
            }
            break;
        }
    }

    private static boolean onGoal(de.legoshi.parkourcalc.core.sim.AABB box, FastPlayer q) {
        return q.onGround && Math.abs(q.posY - box.min.y) < 1e-6 && q.posX >= box.min.x && q.posX <= box.max.x && q.posZ >= box.min.z && q.posZ <= box.max.z;
    }

    private ProofLiquids liquidsNow;

    private boolean flags(ProofRules rules, ProofNode node) {
        boolean before = rules.unsupported;
        rules.unsupported = false;
        rules.step(node, n -> { });
        boolean raised = rules.unsupported;
        rules.unsupported |= before;
        return raised;
    }

    private static boolean nearWet(FastWorld world, FastPlayer p) {
        int kinds = BlockKind.WATER | BlockKind.LAVA | BlockKind.WEB;
        double slack = 1.0e-6;
        for (int x = ProofWalks.floor(p.minX - slack); x <= ProofWalks.floor(p.maxX + slack); x++) {
            for (int y = ProofWalks.floor(p.minY); y <= ProofWalks.floor(p.maxY); y++) {
                for (int z = ProofWalks.floor(p.minZ - slack); z <= ProofWalks.floor(p.maxZ + slack); z++) if (world.at(x, y, z).has(kinds)) return true;
            }
        }
        return false;
    }

    private static boolean wet(FastWorld world, FastPlayer p) {
        for (int x = ProofWalks.floor(p.minX); x <= ProofWalks.floor(p.maxX); x++) {
            for (int z = ProofWalks.floor(p.minZ); z <= ProofWalks.floor(p.maxZ); z++) {
                for (int y = ProofWalks.floor(p.posY + 0.001); y <= ProofWalks.floor(p.maxY - 0.001); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.WEB)) return true;
                    if (kind.has(BlockKind.WATER | BlockKind.LAVA) && y >= ProofWalks.floor(p.posY + 0.401) && y <= ProofWalks.floor(p.maxY - 0.401)) return true;
                }
            }
        }
        return false;
    }

    private void best(Scene scene) {
        Map<Integer, ProofLiquids> pools = new java.util.TreeMap<Integer, ProofLiquids>();
        Movement189 model = Movement189.on(scene.world);
        de.legoshi.parkourcalc.core.sim.AABB box = scene.goal;
        FastPlayer start = scene.start;
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, 1e-4);
        ProofNode first = new ProofNode(0, start.posY, start.motionY, start.onGround, 0, 0, ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ));
        Map<Integer, ProofMap> maps = new java.util.TreeMap<Integer, ProofMap>();
        Map<Integer, ProofReach> reaches = new java.util.TreeMap<Integer, ProofReach>();
        double[] noises = {0.0, 1e-3, 0.02, 0.1, 0.5, 2.0};
        long misses = 0;
        for (int i = 0; System.nanoTime() < end; i++) {
            List<InputRow> route = scene.routes.get(i % scene.routes.size());
            double noise = i < scene.routes.size() ? 0.0 : noises[random.nextInt(noises.length)];
            int flips = i < scene.routes.size() || random.nextBoolean() ? 0 : 1 + random.nextInt(3);
            Walker w = new Walker(start.copy());
            w.route = route;
            w.until = route.size();
            w.noise = noise;
            boolean[] flip = new boolean[route.size()];
            for (int k = 0; k < flips; k++) flip[random.nextInt(flip.length)] = true;
            List<FastPlayer> path = new ArrayList<FastPlayer>();
            List<Integer> keys = new ArrayList<Integer>();
            path.add(w.player.copy());
            for (int t = 0; t < route.size() && !(t > 0 && onGoal(box, w.player)); t++) {
                InputRow row = route.get(t);
                int press = keysOf(row);
                if (flip[t]) press ^= 1 << random.nextInt(7);
                Float yaw = row.getYaw();
                if (yaw != null) w.player.yaw = row.isYawLocked() ? yaw : w.player.yaw + yaw;
                if (noise > 0.0) w.player.yaw += (float) (random.nextGaussian() * noise);
                FastPlayer before = w.player.copy();
                model.world(scene.at(t)).tick(w.player, press);
                events.observe(scene.at(t), before, press, w.player);
                keys.add(press);
                path.add(w.player.copy());
            }
            int last = path.size() - 1;
            if (!onGoal(box, path.get(last))) {
                misses++;
                if (i < scene.routes.size()) System.out.println("ROUTE " + scene.names.get(i) + " does not end on the goal box " + state(path.get(last)));
                continue;
            }
            if (!maps.containsKey(last)) {
                if (maps.size() >= Integer.getInteger("pkc.contain.goals", 3)) continue;
                List<FastWorld> worlds = worlds(scene, last + 1);
                double low = Math.max(scene.world.minY(), Math.min(start.posY, box.min.y) - 0.6 * last - 2.0);
                double high = Math.min(scene.world.maxY(), Math.max(start.posY, box.max.y) + 0.6 * last + 3.0);
                double[] wide = ProofMain.region(start, box, 0.3 * last, low, high);
                double length = new ProofReach(worlds, wide, box.min.y, 1e-4, 0).farthest(last, Math.hypot(start.motionX, start.motionZ));
                double gapX = ProofMain.gap(start.posX, box.min.x, box.max.x);
                double gapZ = ProofMain.gap(start.posZ, box.min.z, box.max.z);
                double margin = Math.max(0.0, (length - Math.hypot(gapX, gapZ)) / 2.0) + 1.0;
                wide = ProofMain.region(start, box, margin, low, high);
                ProofMap map = new ProofMap(worlds, wide, goal, start);
                map.limit(last, first);
                maps.put(last, map);
                reaches.put(last, new ProofReach(worlds, wide, box.min.y, 1e-4, last + 2, map));
                ProofLiquids found = new ProofLiquids(worlds, wide, goal, reaches.get(last), start, last, map.slimes() > 0);
                pools.put(last, found);
                System.out.println("GOAL TICK " + last + " liquids " + found.size() + " pads useful " + map.useful().length + " margin " + margin);
            }
            ProofReach reach = reaches.get(last);
            paths++;
            liquidsNow = pools.get(last);
            alongPath(scene, path, keys, last, goal, maps.get(last), reach, new ProofSearch(null, reach, goal, last, 1, 1, 0.02, true, 1L, null));
        }
        System.out.println("NEAR ROUTES that miss the goal " + misses);
    }

    private void vertical(Scene fixed) throws Exception {
        java.lang.reflect.Method hopeless = ProofReach.class.getDeclaredMethod("hopeless", int.class, double.class, double.class, boolean.class);
        hopeless.setAccessible(true);
        long backward = 0;
        while (System.nanoTime() < end) {
            Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            ProofReach any = new ProofReach(worlds(scene, 60), scene.region, 0.0, 1e-4, 1);
            Map<Double, ProofReach> byGoal = new java.util.HashMap<Double, ProofReach>();
            for (int i = 0; i < 400 && System.nanoTime() < end; i++) {
                Walker w = newWalker(scene, model);
                if (w == null) break;
                List<FastPlayer> path = new ArrayList<FastPlayer>();
                path.add(w.player.copy());
                paths++;
                for (int t = 0; t < 50 && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(t);
                    if (scene.start == null && random.nextInt(12) == 0 && ProofWalks.free(world, w.player.posX, w.player.posY, w.player.posZ)) {
                        w.player.copyFrom(ProofWalks.jitter(world, w.player, model.world(world), random));
                        path.clear();
                        path.add(w.player.copy());
                    }
                    int keys = choose(scene, world, w, t);
                    final FastPlayer before = w.player.copy();
                    model.world(world).tick(w.player, keys);
                    final FastPlayer q = w.player;
                    events.observe(world, before, keys, q);
                    path.add(q.copy());
                    states++;
                    final boolean[] held = {false};
                    ProofReach.Sink sink = (y, vy, ground, loose) -> held[0] |= ground == q.onGround && Math.abs(vy - q.motionY) < 1e-9
                            && q.posY >= y - 1.01e-6 && q.posY <= y + (loose ? ProofReach.RUNG : 0.0) + 1.01e-6;
                    any.next(before.posY, before.motionY, before.onGround, false, false, sink);
                    if (before.onGround) any.next(before.posY, before.motionY, true, false, true, sink);
                    if (held[0]) continue;
                    Long known = faults.get("HEIGHT NOT IN REACH");
                    faults.put("HEIGHT NOT IN REACH", known == null ? 1L : known + 1L);
                    if (known == null || known < show) {
                        System.out.println("FAULT HEIGHT NOT IN REACH " + state(before) + " keys " + keyNames(keys) + " yaw " + q.yaw + " -> " + state(q));
                    }
                }
                for (int goal = path.size() - 1; goal > 0; goal--) {
                    FastPlayer target = path.get(goal);
                    if (!target.onGround || random.nextInt(4) != 0 || !standsOnTop(scene.at(goal), target)) continue;
                    ProofReach reach = byGoal.get(target.posY);
                    if (reach == null) {
                        reach = new ProofReach(worlds(scene, 60), scene.region, target.posY, 1e-4, 60);
                        byGoal.put(target.posY, reach);
                    }
                    for (int t = goal; t >= 0; t--) {
                        FastPlayer q = path.get(t);
                        backward++;
                        if (!(Boolean) hopeless.invoke(reach, goal - t, q.posY, q.motionY, false)) continue;
                        Long known = faults.get("HOPELESS BUT REAL");
                        faults.put("HOPELESS BUT REAL", known == null ? 1L : known + 1L);
                        if (known == null || known < show) {
                            System.out.println("FAULT HOPELESS BUT REAL " + (goal - t) + " ticks before " + state(target));
                            for (int k = t; k <= goal; k++) System.out.println("  " + state(path.get(k)));
                        }
                        break;
                    }
                }
            }
        }
        System.out.println("HEIGHT PRUNING checked " + backward);
    }

    private void layers(Scene fixed) throws Exception {
        final int crowd = Integer.getInteger("pkc.contain.crowd", 20000);
        final int ticks = Integer.getInteger("pkc.contain.ticks", 14);
        double each = Double.parseDouble(System.getProperty("pkc.contain.each", "15"));
        while (System.nanoTime() < end) {
            final Scene scene = fixed != null ? fixed : arenaScene();
            Movement189 model = Movement189.on(scene.world);
            Walker origin = newWalker(scene, model);
            if (origin == null) continue;
            final int lead = origin.route == null ? random.nextInt(4) : random.nextInt(Math.max(1, origin.route.size() - ticks));
            origin.until = lead;
            origin.noise = 0.0;
            for (int t = 0; t < lead; t++) {
                int keys = choose(scene, scene.at(t), origin, t);
                model.world(scene.at(t)).tick(origin.player, keys);
            }
            if (!scene.inside(origin.player)) continue;
            final FastPlayer[][] states = new FastPlayer[ticks + 1][crowd];
            final byte[][] keysOf = new byte[ticks][crowd];
            for (int i = 0; i < crowd; i++) {
                Walker w = newWalker(scene, model);
                w.player.copyFrom(origin.player);
                states[0][i] = w.player.copy();
                for (int t = 0; t < ticks && scene.inside(w.player); t++) {
                    FastWorld world = scene.at(lead + t);
                    int keys = choose(scene, world, w, lead + t);
                    model.world(world).tick(w.player, keys);
                    events.observe(world, states[t][i], keys, w.player);
                    keysOf[t][i] = (byte) keys;
                    states[t + 1][i] = w.player.copy();
                }
            }
            final int[] done = {0};
            ProofSearch.Watch watch = (tick, entries) -> {
                Map<Long, List<ProofSearch.Entry>> bySpeed = new java.util.HashMap<Long, List<ProofSearch.Entry>>();
                for (ProofSearch.Entry e : entries) bySpeed.computeIfAbsent(Double.doubleToLongBits(e.node.vy + 0.0), k -> new ArrayList<ProofSearch.Entry>()).add(e);
                steps += entries.size();
                done[0] = tick;
                for (int i = 0; i < crowd; i++) {
                    FastPlayer q = states[tick][i];
                    if (q == null) continue;
                    this.states++;
                    int cellX = scene.rules().cellX(q);
                    int cellZ = scene.rules().cellZ(q);
                    boolean held = false;
                    List<ProofSearch.Entry> list = bySpeed.get(Double.doubleToLongBits(q.motionY + 0.0));
                    if (list != null) {
                        for (int k = 0; k < list.size() && !held; k++) {
                            ProofSearch.Entry e = list.get(k);
                            held = q.posY >= e.low - 1e-9 && q.posY <= e.high + 1e-9 && e.node.ground == q.onGround && scene.rules().inTile(e.node, q) && ExactGaitMatch.matches(e.node.gait, q)
                                    && e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, TOLERANCE);
                        }
                    }
                    if (held) continue;
                    Long known = faults.get("LOST FROM A LAYER");
                    faults.put("LOST FROM A LAYER", known == null ? 1L : known + 1L);
                    if (known == null || known < show) {
                        System.out.println("FAULT LOST FROM A LAYER tick " + (lead + tick) + " cell " + cellX + " " + cellZ + " same speed " + (list == null ? 0 : list.size()));
                        for (int k = Math.max(0, tick - 2); k <= tick; k++) {
                            System.out.println("  " + state(states[k][i]) + (k < tick ? " keys " + keyNames(keysOf[k][i]) + " yaw " + states[k + 1][i].yaw : ""));
                        }
                    }
                    for (int k = tick; k <= ticks; k++) states[k][i] = null;
                }
            };
            FastPlayer from = origin.player;
            ProofReach reach = new ProofReach(worlds(scene, ticks), scene.region, 0.0, 1e-4, 1);
            ProofSearch search = new ProofSearch(() -> new ProofRules(scene.timeline, scene.world, scene.region, scene.levels), reach, new ProofSearch.Goal(-1e9, -1e9, -1e9, -1e9, -1e9, 1e-4), ticks, 1,
                    Integer.getInteger("pkc.contain.sets", 1), 0.02, false, (long) (each * 1e9), watch);
            ProofSearch.Result result = search.run(pointNode(scene.rules(), from, lead));
            paths += crowd;
            System.out.println("LAYERS start tick " + lead + " layers checked " + done[0] + " of " + ticks + " nodes per layer " + result.perLayer + (search.unsupported ? " unsupported" : ""));
        }
    }

    private void routes(Scene scene) {
        ProofRules rules = scene.rules();
        for (int r = 0; r < scene.routes.size(); r++) {
            Walker w = new Walker(scene.start.copy());
            w.route = scene.routes.get(r);
            w.until = w.route.size();
            w.driver = new ProofWalks.Driver(random);
            w.node = pointNode(rules, w.player, 0);
            Movement189 model = Movement189.on(scene.world);
            long before = 0;
            for (Long f : faults.values()) before += f;
            paths++;
            int t = 0;
            for (; t < w.route.size(); t++) {
                List<ProofNode> out = step(rules, w.node);
                int keys = choose(scene, scene.at(t), w, t);
                FastPlayer from = w.player.copy();
                model.world(scene.at(t)).tick(w.player, keys);
                events.observe(scene.at(t), from, keys, w.player);
                w.node = check(scene, w.node, out, from, keys, w.player, t) ? find(rules, out, w.player) : null;
                if (w.node == null) w.node = pointNode(rules, w.player, t + 1);
            }
            long now = 0;
            for (Long f : faults.values()) now += f;
            System.out.println("ROUTE " + scene.names.get(r) + " ticks " + t + " end " + state(w.player) + " faults " + (now - before));
        }
    }

    private void report(String mode, long seed) {
        if (events.get("ticks") > 0L) events.print();
        if (!notes.isEmpty()) System.out.println("NOTES " + notes);
        double middle = 0.0;
        double high = 0.0;
        if (!slack.isEmpty()) {
            slack.sort((a, b) -> Double.compare(a[0], b[0]));
            middle = slack.get(slack.size() / 2)[0];
            high = slack.get(slack.size() * 95 / 100)[0];
        }
        System.out.println(String.format(Locale.ROOT, "RESULT %s seed %d paths %d states %d steps %d outcomes per step %.1f most %d slack median %.4f p95 %.4f faults %s",
                mode, seed, paths, states, steps, steps == 0 ? 0.0 : outcomes / (double) steps, widest, middle, high, faults.isEmpty() ? "none" : faults.toString()));
    }
}
