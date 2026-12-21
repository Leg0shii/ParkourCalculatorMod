package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.routesearch.BlockGrid;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.DistanceField;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.RouteShortener;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Assume;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RouteOfflineProbe {

    @Test
    public void probe() throws Exception {
        String tasPath = System.getProperty("pkc.probe.tas");
        Assume.assumeTrue(tasPath != null);
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        final FastWorld world = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        int tick = Integer.getInteger("pkc.probe.tick");
        int skip = Integer.getInteger("pkc.probe.skip", 0);
        FastParityRun.applyOverrides(world, FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides")), tick);
        String[] g = System.getProperty("pkc.probe.goal").split(",");
        double gx0 = Double.parseDouble(g[0]), gx1 = Double.parseDouble(g[1]);
        double gz0 = Double.parseDouble(g[2]), gz1 = Double.parseDouble(g[3]), gy = Double.parseDouble(g[4]);
        Movement189 model = new Movement189(world);
        FastSimulator sim = new FastSimulator(model);
        SaveFile.DebugTick d = tas.debug.get(tick - 1);
        sim.setStartPosition(new Vec3dCore(d.pos[0], d.pos[1], d.pos[2]));
        sim.setStartVelocity(new Vec3dCore(d.vel[0], d.vel[1], d.vel[2]));
        sim.setStartYaw(d.yaw);
        sim.resetToStart();
        FastPlayer p = sim.player();
        p.onGround = d.onGround;
        p.sprinting = d.sprinting;
        p.collidedHorizontally = d.wallCollision;
        p.jumpMovementFactor = d.sprinting ? 0.026F : 0.02F;
        List<InputRow> reference = new ArrayList<InputRow>();
        for (int i = tick - 1; i < Math.min(tas.rows.size(), tick - 1 + 120); i++) reference.add(row(tas.rows.get(i)));
        for (int i = 0; i < skip; i++) {
            sim.applyInput(reference.get(0));
            sim.tick();
            reference.remove(0);
        }
        List<Constraint> cs = new ArrayList<Constraint>();
        cs.add(Constraint.range(Constraint.Field.X, gx0, gx1, true, true));
        cs.add(Constraint.range(Constraint.Field.Z, gz0, gz1, true, true));
        cs.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, gy));
        ConstraintGoal goal = new ConstraintGoal(cs, gy);
        Vec3dCore start = sim.getCurrentPosition();
        BlockGrid grid = new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                if (k.has(BlockKind.LADDER)) return Kind.CLIMB;
                if (k.has(BlockKind.LAVA)) return Kind.SOLID;
                List<AABB> b = boxes(x, y, z);
                if (!b.isEmpty()) return BlockGrid.classify(b, x, y, z);
                if (k.has(BlockKind.WATER)) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                List<AABB> out = new ArrayList<AABB>();
                for (int i = 0; i < k.boxCount; i++) {
                    out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                            new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
                }
                return out;
            }
        };
        RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = 200;
        config.beamWidth = Integer.getInteger("pkc.probe.beam", 2000);
        config.holdTicks = new int[]{4, 8};
        config.groupMargin = 15;
        config.reference = reference;
        apply(config, System.getProperty("pkc.probe.cfg", ""), true);
        DistanceField.Costs fieldCosts = new DistanceField.Costs();
        fieldCosts.drift = Integer.getInteger("pkc.probe.drift", 0);
        config.field = DistanceField.build(grid, start, goal.region(), 16, 24, fieldCosts);
        final de.legoshi.parkourcalc.core.sim.Checkpoint root = sim.saveCheckpoint();
        RouteSearch search = new RouteSearch(sim, root, tick - 1 + skip, new InputRow(), goal, config, null);
        System.out.println("reference goal tick " + search.referenceGoalTick() + " of " + search.referenceProbes().size());
        int threads = Integer.getInteger("pkc.probe.threads", Runtime.getRuntime().availableProcessors() - 1);
        if (threads > 1) {
            List<de.legoshi.parkourcalc.core.ports.Simulator> workers = new ArrayList<de.legoshi.parkourcalc.core.ports.Simulator>();
            for (int i = 0; i < threads; i++) workers.add(new FastSimulator(new Movement189(world)));
            search.setWorkers(workers);
        }
        System.out.println("threads " + threads + " random " + config.randomContinuations);
        int inspect = Integer.getInteger("pkc.probe.inspect", -1);
        if (inspect > 0) {
            while (search.depth() < inspect && search.status() == RouteSearch.Status.RUNNING) search.step(1_000_000L);
            RouteProbe ref = search.referenceProbes().get(inspect - 1);
            System.out.println(String.format(Locale.ROOT, "REF depth %d pos %.4f %.4f %.4f v %.4f %.4f %.4f yaw %.2f g%s s%s sn%s w%s %s",
                    inspect, ref.position.x, ref.position.y, ref.position.z, ref.velocity.x, ref.velocity.y, ref.velocity.z,
                    ref.yaw, ref.onGround, ref.sprinting, ref.sneaking, ref.wallCollision, ref.medium));
            for (RouteProbe q : search.layerProbes()) {
                double dd = Math.max(Math.abs(q.position.x - ref.position.x), Math.max(Math.abs(q.position.y - ref.position.y), Math.abs(q.position.z - ref.position.z)));
                if (dd > Double.parseDouble(System.getProperty("pkc.probe.inspectRadius", "0.03"))) continue;
                System.out.println(String.format(Locale.ROOT, "  kept pos %.4f %.4f %.4f v %.4f %.4f %.4f yaw %.2f g%s s%s sn%s w%s %s f %.2f",
                        q.position.x, q.position.y, q.position.z, q.velocity.x, q.velocity.y, q.velocity.z, q.yaw,
                        q.onGround, q.sprinting, q.sneaking, q.wallCollision, q.medium, config.field.distance(q)));
            }
            for (int k = 0; k < 14; k++) {
                RouteProbe r = search.referenceProbes().get(k);
                System.out.println(String.format(Locale.ROOT, "ref %d pos %.4f %.4f %.4f v %.4f %.4f %.4f yaw %.2f w%s", k + 1,
                        r.position.x, r.position.y, r.position.z, r.velocity.x, r.velocity.y, r.velocity.z, r.yaw, r.wallCollision));
            }
            return;
        }
        long t0 = System.nanoTime();
        RouteSearch.Status st = search.run(Long.getLong("pkc.probe.seconds", 30L) * 1_000_000_000L);
        System.out.println(String.format(Locale.ROOT, "status %s ticks %d depth %d expanded %d in %.1f s, %.0f steps/s",
                st, search.rows().size(), search.depth(), search.expanded(), (System.nanoTime() - t0) / 1e9,
                search.simTicks() / ((System.nanoTime() - t0) / 1e9)));
        RouteProbe lb = search.layerBest();
        System.out.println(String.format(Locale.ROOT, "kept %d best %s score %.3f", search.layerSize(),
                lb == null ? "-" : String.format(Locale.ROOT, "%.3f %.3f %.3f %s", lb.position.x, lb.position.y, lb.position.z, lb.medium),
                search.layerBestScore()));
        List<InputRow> rows = search.rows();
        long shortenSec = Long.getLong("pkc.probe.shorten", 0L);
        if (st == RouteSearch.Status.FOUND && shortenSec > 0) {
            final DistanceField field = config.field;
            final String cfgText = System.getProperty("pkc.probe.cfg", "");
            final int beam = config.beamWidth;
            final int nThreads = threads;
            final FastWorld wld = world;
            final ConstraintGoal sg = goal;
            RouteShortener shortener = new RouteShortener(sim, root, tick - 1 + skip, null, () -> {
                RouteSearchConfig c = new RouteSearchConfig();
                c.beamWidth = beam;
                c.holdTicks = new int[]{4, 8};
                c.groupMargin = 15;
                try {
                    apply(c, cfgText, false);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                c.field = field;
                return c;
            }, (from, row, c) -> {
                RouteSearch rs = new RouteSearch(sim, from, row, new InputRow(), sg, c, null);
                if (nThreads > 1) {
                    List<de.legoshi.parkourcalc.core.ports.Simulator> ws = new ArrayList<de.legoshi.parkourcalc.core.ports.Simulator>();
                    for (int i = 0; i < nThreads; i++) ws.add(new FastSimulator(new Movement189(wld)));
                    rs.setWorkers(ws);
                }
                return rs;
            });
            String variants = System.getProperty("pkc.probe.variants", "");
            for (String v : variants.split("\\|")) {
                if (v.trim().isEmpty()) continue;
                final String vt = v;
                shortener.variant(c -> {
                    try {
                        apply(c, vt, false);
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                });
            }
            String tweak = System.getProperty("pkc.probe.suffixCfg", "");
            if (!tweak.isEmpty()) {
                shortener.suffixTweak(c -> {
                    try {
                        apply(c, tweak, false);
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                });
            }
            shortener.suffix(Integer.getInteger("pkc.probe.suffixMin", 8), Integer.getInteger("pkc.probe.suffixStep", 4),
                    Integer.getInteger("pkc.probe.suffixWider", 3));
            long s0 = System.nanoTime();
            rows = shortener.shorten(rows, shortenSec * 1_000_000_000L);
            for (String h : shortener.history()) System.out.println("  " + h);
            System.out.println(String.format(Locale.ROOT, "shortened %d -> %d ticks in %.1f s, %d searches, %d improvements",
                    search.rows().size(), rows.size(), (System.nanoTime() - s0) / 1e9, shortener.searchCount(), shortener.improvements()));
        }
        StringBuilder route = new StringBuilder();
        for (InputRow r : rows) {
            for (InputRow.Key k : InputRow.Key.ALL) if (r.isKeyActive(k)) route.append(k.name().charAt(0));
            if (r.getYaw() != null) route.append(String.format(Locale.ROOT, "%+.1f", r.getYaw()));
            route.append(' ');
        }
        System.out.println("route hash " + Integer.toHexString(route.toString().hashCode()) + " rows " + route);
        int sampleDepth = Integer.getInteger("pkc.probe.samples", 40);
        for (RouteSearch.ReferenceSample r : search.referenceSamples()) {
            if (r.depth > sampleDepth) break;
            System.out.println(String.format(Locale.ROOT, "ref depth=%d pos=%.3f %.3f %.3f %s rank=%d/%d nearest=%.3f", r.depth,
                    r.reference.position.x, r.reference.position.y, r.reference.position.z,
                    r.reference.medium, r.rank, r.candidates, r.nearestKept));
        }
    }

    static void applyCfg(RouteSearchConfig config, String cfg) {
        try {
            apply(config, cfg, false);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void apply(RouteSearchConfig config, String cfg, boolean print) throws Exception {
        for (String kv : cfg.split(";")) {
            if (kv.trim().isEmpty()) continue;
            String[] p2 = kv.split("=");
            java.lang.reflect.Field f = RouteSearchConfig.class.getField(p2[0].trim());
            if (f.getType() == double.class) f.setDouble(config, Double.parseDouble(p2[1]));
            else if (f.getType() == int.class) f.setInt(config, Integer.parseInt(p2[1]));
            else if (f.getType() == long.class) f.setLong(config, Long.parseLong(p2[1]));
            else if (f.getType() == boolean.class) f.setBoolean(config, Boolean.parseBoolean(p2[1]));
            else if (f.getType() == float[].class) {
                String[] parts = p2[1].isEmpty() ? new String[0] : p2[1].split(",");
                float[] arr = new float[parts.length];
                for (int i = 0; i < arr.length; i++) arr[i] = Float.parseFloat(parts[i]);
                f.set(config, arr);
            } else if (f.getType() == int[].class) {
                String[] parts = p2[1].isEmpty() ? new String[0] : p2[1].split(",");
                int[] arr = new int[parts.length];
                for (int i = 0; i < arr.length; i++) arr[i] = Integer.parseInt(parts[i]);
                f.set(config, arr);
            }
            if (print) System.out.println("cfg " + p2[0] + "=" + p2[1]);
        }
    }

    private static InputRow row(SaveFile.Row r) {
        InputRow out = new InputRow();
        if (r.keys != null) {
            for (String k : r.keys) out.setKeyActive(InputRow.Key.valueOf(k), true);
        }
        if (r.yaw != null) {
            out.setYaw(r.yaw);
            out.setYawLocked(r.yawLocked);
        }
        return out;
    }
}
