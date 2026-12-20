package de.legoshi.parkourcalc.core.fastsim;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverEngine;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.graph.BuiltinGraphs;
import de.legoshi.parkourcalc.core.anglesolver.graph.SolverGraph;
import de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnProblem;
import de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnResult;
import de.legoshi.parkourcalc.core.anglesolver.noturn.StructurePoolDriver;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.save.DebugBoxes;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Assume;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class NeoHandoffProbe {

    static final double HALF = 0.3;
    static final double JUMP_TOP = 1.2523;
    static final double HEIGHT = 1.8;

    static final class Box {
        double x0, z0, x1, z1;

        Box(double x0, double z0, double x1, double z1) {
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
        }

        boolean overlaps(Box o) {
            return x0 <= o.x1 && o.x0 <= x1 && z0 <= o.z1 && o.z0 <= z1;
        }

        boolean contains(double x, double z) {
            return x > x0 && x < x1 && z > z0 && z < z1;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "[x %.4f..%.4f z %.4f..%.4f]", x0, x1, z0, z1);
        }
    }

    static final class Cut {
        final int tick;
        final String field;
        final String op;
        final double value;

        Cut(int tick, String field, String op, double value) {
            this.tick = tick;
            this.field = field;
            this.op = op;
            this.value = value;
        }
    }

    JsonObject template;
    FastWorld world;
    double sx, sy, sz, syaw;
    double svx, svz;
    double[] phase2Start;
    String phase2Keys;
    int dropStops;
    double gx0, gx1, gz0, gz1;
    Box footprint;
    List<Box> clusters = new ArrayList<Box>();
    ExactJumpModel model = ExactJumpModel.forMcVersion("1.8.9");

    @Test
    public void dump() throws Exception {
        String path = System.getProperty("pkc.neo.dump");
        Assume.assumeTrue(path != null);
        SaveFile file = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8));
        InputData inputs = new InputData();
        SaveIO.applyRowsTo(file, inputs);
        AngleSolverState state = new AngleSolverState();
        SaveIO.applyAngleSolverTo(file, state);
        AngleSolverEngine engine = new AngleSolverEngine(state, DebugBoxes.of(file), inputs, t -> {
        }, model);
        JumpSpec spec = engine.debugBuildSpec();
        JumpPhysicsInputs sc = spec.asScenario();
        System.out.println("n=" + sc.numTicks + " start=" + NoTurnProblem.refStart(sc) + " free=" + (sc.startBox != null && sc.startBox.startFree()));
        for (int t = 0; t < sc.numTicks; t++) {
            System.out.println(String.format(Locale.ROOT, "%d J%s slip=%.4f spr=%s f=%.2f s=%.2f", t, sc.jumpAt(t), sc.slipAt(t), sc.sprintAt(t), sc.forwardAt(t), sc.strafeInputAt(t)));
        }
        for (de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint c : spec.constraints) {
            System.out.println("    " + c.mode + " t1=" + c.t1 + " " + c.cmp + " " + c.rhs);
        }
    }

    @Test
    public void probe() throws Exception {
        String tas = System.getProperty("pkc.neo.tas");
        Assume.assumeTrue(tas != null);
        template = new JsonParser().parse(new String(Files.readAllBytes(Paths.get(tas)), StandardCharsets.UTF_8)).getAsJsonObject();
        world = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.neo.world")));
        String goalProp = System.getProperty("pkc.neo.goal", "");
        if (goalProp.isEmpty()) {
            gx0 = Double.NaN;
            for (com.google.gson.JsonElement te : template.getAsJsonObject("angleSolver").getAsJsonArray("ticks")) {
                for (com.google.gson.JsonElement ce : te.getAsJsonObject().getAsJsonArray("constraints")) {
                    JsonObject c = ce.getAsJsonObject();
                    if (!c.get("range").getAsBoolean()) continue;
                    if (c.get("field").getAsString().equals("X")) {
                        gx0 = c.get("lo").getAsDouble();
                        gx1 = c.get("hi").getAsDouble();
                    } else if (c.get("field").getAsString().equals("Z")) {
                        gz0 = c.get("lo").getAsDouble();
                        gz1 = c.get("hi").getAsDouble();
                    }
                }
            }
            Assume.assumeTrue(!Double.isNaN(gx0));
        } else {
            String[] g = goalProp.split(",");
            gx0 = Double.parseDouble(g[0]);
            gx1 = Double.parseDouble(g[1]);
            gz0 = Double.parseDouble(g[2]);
            gz1 = Double.parseDouble(g[3]);
        }
        System.out.println(String.format(Locale.ROOT, "goal x %.4f..%.4f z %.4f..%.4f", gx0, gx1, gz0, gz1));
        JsonObject start = template.getAsJsonObject("start");
        sx = start.getAsJsonArray("pos").get(0).getAsDouble();
        sy = start.getAsJsonArray("pos").get(1).getAsDouble();
        sz = start.getAsJsonArray("pos").get(2).getAsDouble();
        syaw = start.get("yaw").getAsDouble();
        int maxTicks = Integer.getInteger("pkc.neo.maxTicks", 30);
        int maxLoops = Integer.getInteger("pkc.neo.maxLoops", 2);
        long solveNanos = (long) (Double.parseDouble(System.getProperty("pkc.neo.solveSec", "6")) * 1e9);
        int rounds = Integer.getInteger("pkc.neo.rounds", 10);
        geometry();
        System.out.println("footprint " + footprint);
        for (Box c : clusters) System.out.println("cluster " + c);
        long t0 = System.nanoTime();
        List<int[]> patterns = patterns(maxTicks, maxLoops);
        System.out.println("patterns " + patterns.size());
        String phase2 = System.getProperty("pkc.neo.phase2", "");
        if (!phase2.isEmpty()) {
            String[] q = phase2.split(",");
            landed = new Solved();
            phase2Start = new double[]{Double.parseDouble(q[0]), Double.parseDouble(q[1])};
            phase2Keys = System.getProperty("pkc.neo.keys");
            System.clearProperty("pkc.neo.keys");
            landedJumps = patterns.get(0);
            landedSide = Integer.parseInt(q[2]);
            landedWindow = new int[]{Integer.parseInt(q[3]), Integer.parseInt(q[4])};
            Box main = null;
            for (Box c : clusters) {
                int ax = alongAxis(c);
                if (ax < 0) continue;
                if (main == null || hi(c, ax) - lo(c, ax) > hi(main, alongAxis(main)) - lo(main, alongAxis(main))) main = c;
            }
            mainCluster = main;
            twoPhase(t0, solveNanos, rounds);
            return;
        }
        String ladder = System.getProperty("pkc.neo.ladder", "");
        double[] passes = ladder.isEmpty() ? new double[]{solveNanos / 1e9} : parseDoubles(ladder);
        List<int[]> todo = new ArrayList<int[]>();
        for (int i = 0; i < patterns.size(); i++) {
            for (int side : parseList(System.getProperty("pkc.neo.sides", "0,1"))) todo.add(new int[]{i, side, 0});
        }
        for (int pass = 0; pass < passes.length; pass++) {
            long passNanos = (long) (passes[pass] * 1e9);
            if (pass > 0) java.util.Collections.sort(todo, (x, y) -> Integer.compare(y[2], x[2]));
            for (int[] item : todo) {
                int[] jumps = patterns.get(item[0]);
                int side = item[1];
                if (jumps[jumps.length - 1] + 11 >= bestLanding) continue;
                if (System.nanoTime() - t0 > (long) (Double.parseDouble(System.getProperty("pkc.neo.totalSec", "1e9")) * 1e9)) break;
                long a = System.nanoTime();
                String out = attempt(jumps, side, passNanos, rounds);
                item[2] = Math.max(item[2], progress(out));
                System.out.println(String.format(Locale.ROOT, "pass %d pattern %s side %s: %s (%.1f s, total %.1f s)", pass,
                        java.util.Arrays.toString(jumps), side == 0 ? "+" : "-", out, (System.nanoTime() - a) / 1e9,
                        (System.nanoTime() - t0) / 1e9));
                if (out.startsWith("LANDED")) {
                    bestLanding = jumps[jumps.length - 1] + 11;
                    bestText = out;
                    System.out.println(String.format(Locale.ROOT, "BEST %d ticks at %.1f s", bestLanding + 1, (System.nanoTime() - t0) / 1e9));
                    if (Boolean.getBoolean("pkc.neo.stopOnFirst")) return;
                }
            }
        }
        if (Boolean.getBoolean("pkc.neo.twoPhase") && landed != null) {
            twoPhase(t0, solveNanos, rounds);
            return;
        }
        System.out.println(String.format(Locale.ROOT, "DONE best %s after %.1f s: %s", bestLanding == Integer.MAX_VALUE ? "-" : String.valueOf(bestLanding + 1),
                (System.nanoTime() - t0) / 1e9, bestText));
    }

    List<int[]> patterns(int maxTicks, int maxLoops) {
        List<int[]> out = new ArrayList<int[]>();
        int air = 12;
        String fixed = System.getProperty("pkc.neo.patterns", "");
        if (!fixed.isEmpty()) {
            for (String p : fixed.split(";")) {
                String[] k = p.split(",");
                int[] j = new int[k.length];
                for (int i = 0; i < k.length; i++) j[i] = Integer.parseInt(k[i].trim());
                out.add(j);
            }
            return out;
        }
        for (int loops = Integer.getInteger("pkc.neo.minLoops", 0); loops <= maxLoops; loops++) {
            addPatterns(out, new int[loops + 1], 0, 0, air, maxTicks);
        }
        java.util.Collections.sort(out, (x, y) -> Integer.compare(x[x.length - 1], y[y.length - 1]));
        return out;
    }

    void addPatterns(List<int[]> out, int[] jumps, int index, int earliest, int air, int maxTicks) {
        int maxGap = Integer.getInteger("pkc.neo.maxGap", 3);
        int maxFirst = Integer.getInteger("pkc.neo.maxFirst", 4);
        for (int j = earliest; j <= (index == 0 ? maxFirst : earliest + maxGap); j++) {
            if (j + air * (jumps.length - index) > maxTicks) break;
            jumps[index] = j;
            if (index == jumps.length - 1) {
                out.add(jumps.clone());
            } else {
                addPatterns(out, jumps, index + 1, j + air, air, maxTicks);
            }
        }
    }

    void geometry() {
        double ex = (gx0 + gx1) / 2;
        double ez = (gz0 + gz1) / 2;
        int bx0 = (int) Math.floor(Math.min(sx, ex)) - 3;
        int bx1 = (int) Math.floor(Math.max(sx, ex)) + 3;
        int bz0 = (int) Math.floor(Math.min(sz, ez)) - 3;
        int bz1 = (int) Math.floor(Math.max(sz, ez)) + 3;
        double lo = sy;
        double hi = sy + JUMP_TOP + HEIGHT;
        List<Box> raw = new ArrayList<Box>();
        for (int x = bx0; x <= bx1; x++) {
            for (int y = (int) Math.floor(lo) - 1; y <= (int) Math.floor(hi); y++) {
                for (int z = bz0; z <= bz1; z++) {
                    BlockKind k = world.at(x, y, z);
                    for (int i = 0; i < k.boxCount; i++) {
                        double y0 = y + k.boxes[i * 6 + 1];
                        double y1 = y + k.boxes[i * 6 + 4];
                        if (y1 <= lo + 1e-6 || y0 >= hi) continue;
                        raw.add(new Box(x + k.boxes[i * 6] - HALF, z + k.boxes[i * 6 + 2] - HALF,
                                x + k.boxes[i * 6 + 3] + HALF, z + k.boxes[i * 6 + 5] + HALF));
                    }
                }
            }
        }
        boolean merged = true;
        while (merged) {
            merged = false;
            outer:
            for (int i = 0; i < raw.size(); i++) {
                for (int j = i + 1; j < raw.size(); j++) {
                    Box a = raw.get(i);
                    Box b = raw.get(j);
                    if (a.x0 >= b.x0 && a.x1 <= b.x1 && a.z0 >= b.z0 && a.z1 <= b.z1) {
                        raw.remove(i);
                        merged = true;
                        break outer;
                    }
                    if (b.x0 >= a.x0 && b.x1 <= a.x1 && b.z0 >= a.z0 && b.z1 <= a.z1) {
                        raw.remove(j);
                        merged = true;
                        break outer;
                    }
                    if (Boolean.getBoolean("pkc.neo.mergeBoxes") && a.overlaps(b)) {
                        raw.set(i, new Box(Math.min(a.x0, b.x0), Math.min(a.z0, b.z0), Math.max(a.x1, b.x1), Math.max(a.z1, b.z1)));
                        raw.remove(j);
                        merged = true;
                        break outer;
                    }
                }
            }
        }
        clusters = raw;
        int fx = (int) Math.floor(sx);
        int fz = (int) Math.floor(sz);
        footprint = new Box(fx - HALF, fz - HALF, fx + 1 + HALF, fz + 1 + HALF);
        for (Box c : clusters) {
            if (!c.overlaps(footprint)) continue;
            if (sz <= c.z0) footprint.z1 = Math.min(footprint.z1, c.z0);
            else if (sz >= c.z1) footprint.z0 = Math.max(footprint.z0, c.z1);
            else if (sx <= c.x0) footprint.x1 = Math.min(footprint.x1, c.x0);
            else if (sx >= c.x1) footprint.x0 = Math.max(footprint.x0, c.x1);
        }
    }

    String attempt(int[] jumps, int side, long solveNanos, int rounds) {
        int last = jumps[jumps.length - 1];
        int landing = last + 11;
        Box main = null;
        for (Box c : clusters) {
            int ax = alongAxis(c);
            if (ax < 0) continue;
            if (main == null || hi(c, ax) - lo(c, ax) > hi(main, alongAxis(main)) - lo(main, alongAxis(main))) main = c;
        }
        mainCluster = main;
        boolean any = main != null;
        int[] enters = parseList(System.getProperty("pkc.neo.enter", "1,2"));
        int[] spans = parseList(System.getProperty("pkc.neo.span", "4,5,6"));
        StringBuilder out = new StringBuilder();
        for (int e : enters) {
            for (int span : spans) {
                int a = last + e;
                int b = a + span - 1;
                if (!any || b >= landing) continue;
                List<Cut> cuts = new ArrayList<Cut>();
                int ax = alongAxis(main);
                for (int t = last + 1; t <= landing; t++) {
                    if (t < a) cuts.add(beforeCut(main, ax, t));
                    else if (t <= b) cuts.add(sideCut(main, side, t));
                    else if (t < landing) cuts.add(afterCut(main, ax, t));
                }
                for (String e2 : System.getProperty("pkc.neo.extra", "").split(";")) {
                    if (e2.trim().isEmpty()) continue;
                    String[] k = e2.split(":");
                    cuts.add(new Cut(Integer.parseInt(k[0]), k[1], k[2], Double.parseDouble(k[3])));
                }
                String r = lazy(jumps, landing, side, cuts, solveNanos, rounds, a, b);
                out.append(String.format(Locale.ROOT, " [%d..%d] %s;", a, b, r));
                if (r.startsWith("LANDED")) return "LANDED" + out;
            }
        }
        return out.toString();
    }

    void twoPhase(long t0, long solveNanos, int rounds) {
        Solved s = landed;
        int[] jumps = landedJumps.clone();
        double tx = phase2Start != null ? phase2Start[0] : Double.isNaN(s.result.startX) ? sx : s.result.startX;
        double tz = phase2Start != null ? phase2Start[1] : Double.isNaN(s.result.startZ) ? sz : s.result.startZ;
        String keys = phase2Keys != null ? phase2Keys : s.result.keysText();
        dropStops = Integer.getInteger("pkc.neo.dropStops", 0);
        List<InputRow> walk = walkTo(tx, tz);
        if (walk == null) {
            System.out.println("DONE twoPhase: no walk to " + tx + " " + tz);
            return;
        }
        FastSimulator sim = startSim(sx, sz);
        float yaw = (float) syaw;
        for (InputRow r : walk) {
            if (r.getYaw() != null) yaw += r.getYaw();
            sim.applyInput(r);
            sim.tick();
        }
        Vec3dCore at = sim.getCurrentPosition();
        Vec3dCore v = sim.getCurrentVelocity();
        svx = v.x;
        svz = v.z;
        System.out.println(String.format(Locale.ROOT, "walk %d ticks to %.6f %.6f (target %.6f %.6f) vel %.6f %.6f ground %s %.1f s",
                walk.size(), at.x, at.z, tx, tz, v.x, v.z, sim.isCurrentOnGround(), (System.nanoTime() - t0) / 1e9));
        setStart(at.x, at.z);
        System.clearProperty("pkc.neo.freeStart");
        System.setProperty("pkc.neo.keys", keys);
        landed = null;
        String out = lazyFor(jumps, landedSide, solveNanos, rounds);
        System.out.println(String.format(Locale.ROOT, "DONE twoPhase %s total %d ticks after %.1f s: %s", landed != null ? "LANDED" : "missed",
                walk.size() + jumps[jumps.length - 1] + 12, (System.nanoTime() - t0) / 1e9, out));
        StringBuilder w = new StringBuilder("  walk rows:");
        for (InputRow r : walk) w.append(' ').append(r.isKeyActive(InputRow.Key.W) ? (r.isKeyActive(InputRow.Key.SNEAK) ? "W+N" : "W") : r.isKeyActive(InputRow.Key.S) ? "S" : "-").append(r.getYaw() == null ? "" : String.format(Locale.ROOT, "@%+.4f", r.getYaw()));
        System.out.println(w);
    }

    String lazyFor(int[] jumps, int side, long solveNanos, int rounds) {
        int last = jumps[jumps.length - 1];
        int a = landedWindow[0];
        int b = landedWindow[1];
        int landing = last + 11;
        Box main = mainCluster;
        List<Cut> cuts = new ArrayList<Cut>();
        int ax = alongAxis(main);
        for (int t = last + 1; t <= landing; t++) {
            if (t < a) cuts.add(beforeCut(main, ax, t));
            else if (t <= b) cuts.add(sideCut(main, side, t));
            else if (t < landing) cuts.add(afterCut(main, ax, t));
        }
        for (String e2 : System.getProperty("pkc.neo.extra", "").split(";")) {
            if (e2.trim().isEmpty()) continue;
            String[] k = e2.split(":");
            cuts.add(new Cut(Integer.parseInt(k[0]), k[1], k[2], Double.parseDouble(k[3])));
        }
        return lazy(jumps, landing, side, cuts, solveNanos, rounds, a, b);
    }

    void setStart(double x, double z) {
        sx = x;
        sz = z;
        JsonArray pos = new JsonArray();
        pos.add(x);
        pos.add(sy);
        pos.add(z);
        template.getAsJsonObject("start").add("pos", pos);
        template.getAsJsonObject("angleSolver").getAsJsonObject("seed").add("pos", pos);
        JsonArray vel = new JsonArray();
        vel.add(svx);
        vel.add(-0.0784000015258789);
        vel.add(svz);
        template.getAsJsonObject("start").add("vel", vel);
        template.getAsJsonObject("angleSolver").getAsJsonObject("seed").add("vel", vel);
    }

    FastSimulator startSim(double x, double z) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        sim.setStartPosition(new Vec3dCore(x, sy, z));
        sim.setStartVelocity(new Vec3dCore(0.0, -0.0784000015258789, 0.0));
        sim.setStartYaw((float) syaw);
        sim.resetToStart();
        FastPlayer fp = sim.player();
        fp.onGround = true;
        fp.sprinting = false;
        return sim;
    }

    double[] move(boolean sneak, int n, int brake, float yaw, int[] stopOut) {
        FastSimulator sim = startSim(sx, sz);
        double x0 = sx;
        double z0 = sz;
        for (int t = 0; t < n; t++) {
            InputRow r = new InputRow();
            r.setKeyActive(InputRow.Key.W, true);
            if (sneak) r.setKeyActive(InputRow.Key.SNEAK, true);
            if (t == 0) r.setYaw(yaw - (float) syaw);
            sim.applyInput(r);
            sim.tick();
        }
        for (int t = 0; t < brake; t++) {
            InputRow r = new InputRow();
            r.setKeyActive(InputRow.Key.S, true);
            sim.applyInput(r);
            sim.tick();
        }
        int m = 0;
        while (m < 20) {
            Vec3dCore v = sim.getCurrentVelocity();
            if (v.x == 0 && v.z == 0) break;
            sim.applyInput(new InputRow());
            sim.tick();
            m++;
        }
        stopOut[0] = m;
        Vec3dCore p = sim.getCurrentPosition();
        return new double[]{p.x - x0, p.z - z0};
    }

    List<InputRow> walkTo(double tx, double tz) {
        double dx = tx - sx;
        double dz = tz - sz;
        double dist = Math.hypot(dx, dz);
        double targetAng = Math.atan2(dz, dx);
        List<double[]> moves = new ArrayList<double[]>();
        for (int sn = 0; sn < 2; sn++) {
            for (int n = 1; n <= 8; n++) {
                for (int k = 0; k <= 3; k++) {
                    int[] m = new int[1];
                    double[] d = move(sn == 1, n, k, yawFor(targetAng), m);
                    if (m[0] >= 20) continue;
                    moves.add(new double[]{sn, n + k, m[0], Math.hypot(d[0], d[1]), Math.atan2(d[1], d[0]) - targetAng, k});
                }
            }
        }
        List<double[]> plans = new ArrayList<double[]>();
        for (int i = 0; i < moves.size(); i++) {
            double[] m1 = moves.get(i);
            plans.add(new double[]{m1[1] + m1[2], i, -1, targetAng - m1[4], Double.NaN});
            for (int k = 0; k < moves.size(); k++) {
                double[] m2 = moves.get(k);
                double a = m1[3];
                double b = m2[3];
                if (dist > a + b || dist < Math.abs(a - b)) continue;
                double cosA = (a * a + dist * dist - b * b) / (2 * a * dist);
                double ang = Math.acos(Math.max(-1, Math.min(1, cosA)));
                for (int sign = -1; sign <= 1; sign += 2) {
                    double dir1 = targetAng + sign * ang;
                    double px = sx + a * Math.cos(dir1);
                    double pz = sz + a * Math.sin(dir1);
                    if (!footprint.contains(px, pz)) continue;
                    double dir2 = Math.atan2(tz - pz, tx - px);
                    plans.add(new double[]{m1[1] + m1[2] + m2[1] + m2[2], i, k, dir1 - m1[4], dir2 - m2[4]});
                }
            }
        }
        java.util.Collections.sort(plans, (p1, p2) -> Double.compare(p1[0], p2[0]));
        for (double[] plan : plans) {
            double[] m1 = moves.get((int) plan[1]);
            double[] m2 = plan[2] < 0 ? null : moves.get((int) plan[2]);
            double[] y = m2 == null ? new double[]{yawFor(plan[3])} : new double[]{yawFor(plan[3]), yawFor(plan[4])};
            for (int it = 0; it < 30; it++) {
                double[] e = walkError(m1, m2, y, tx, tz);
                if (e == null) break;
                if (Math.hypot(e[0], e[1]) < 2e-4) {
                    List<InputRow> rows = new ArrayList<InputRow>();
                    float cur = appendMove(rows, m1, (float) y[0], (float) syaw, m2 == null);
                    if (m2 != null) appendMove(rows, m2, (float) y[1], cur, true);
                    return rows;
                }
                if (m2 == null) {
                    double[] e2 = walkError(m1, null, new double[]{y[0] + 0.01}, tx, tz);
                    if (e2 == null) break;
                    double g = (e2[0] - e[0]) * e[0] + (e2[1] - e[1]) * e[1];
                    double h = (e2[0] - e[0]) * (e2[0] - e[0]) + (e2[1] - e[1]) * (e2[1] - e[1]);
                    if (h == 0) break;
                    y[0] -= 0.01 * g / h;
                    continue;
                }
                double[] ea = walkError(m1, m2, new double[]{y[0] + 0.01, y[1]}, tx, tz);
                double[] eb = walkError(m1, m2, new double[]{y[0], y[1] + 0.01}, tx, tz);
                if (ea == null || eb == null) break;
                double j11 = (ea[0] - e[0]) / 0.01, j21 = (ea[1] - e[1]) / 0.01;
                double j12 = (eb[0] - e[0]) / 0.01, j22 = (eb[1] - e[1]) / 0.01;
                double det = j11 * j22 - j12 * j21;
                if (Math.abs(det) < 1e-12) break;
                y[0] -= (j22 * e[0] - j12 * e[1]) / det;
                y[1] -= (-j21 * e[0] + j11 * e[1]) / det;
            }
        }
        return null;
    }

    double[] walkError(double[] m1, double[] m2, double[] y, double tx, double tz) {
        List<InputRow> rows = new ArrayList<InputRow>();
        float cur = appendMove(rows, m1, (float) y[0], (float) syaw, m2 == null);
        if (m2 != null) appendMove(rows, m2, (float) y[1], cur, true);
        FastSimulator sim = startSim(sx, sz);
        for (InputRow r : rows) {
            sim.applyInput(r);
            sim.tick();
        }
        Vec3dCore p = sim.getCurrentPosition();
        Vec3dCore v = sim.getCurrentVelocity();
        if (!sim.isCurrentOnGround() || p.y != sy || (dropStops == 0 && (v.x != 0 || v.z != 0))) return null;
        return new double[]{p.x - tx, p.z - tz};
    }

    float yawFor(double theta) {
        double y = Math.toDegrees(Math.atan2(-Math.cos(theta), Math.sin(theta)));
        while (y - syaw > 180) y -= 360;
        while (y - syaw < -180) y += 360;
        return (float) y;
    }

    float appendMove(List<InputRow> rows, double[] m, float target, float current, boolean last) {
        int brake = (int) m[5];
        for (int t = 0; t < (int) m[1]; t++) {
            InputRow r = new InputRow();
            if (t >= (int) m[1] - brake) {
                r.setKeyActive(InputRow.Key.S, true);
                rows.add(r);
                continue;
            }
            r.setKeyActive(InputRow.Key.W, true);
            if (m[0] == 1) r.setKeyActive(InputRow.Key.SNEAK, true);
            if (t == 0) r.setYaw(target - current);
            rows.add(r);
        }
        int stops = (int) m[2];
        if (last) stops = Math.max(0, stops - dropStops);
        for (int t = 0; t < stops; t++) rows.add(new InputRow());
        return target;
    }

    static int progress(String out) {
        int best = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(none|rounds)( r(\\d+))?").matcher(out);
        while (m.find()) best = Math.max(best, m.group(1).equals("rounds") ? 100 : m.group(3) == null ? 0 : Integer.parseInt(m.group(3)));
        return best;
    }

    static double[] parseDoubles(String s) {
        String[] k = s.split(",");
        double[] v = new double[k.length];
        for (int i = 0; i < k.length; i++) v[i] = Double.parseDouble(k[i].trim());
        return v;
    }

    static int[] parseList(String s) {
        String[] k = s.split(",");
        int[] v = new int[k.length];
        for (int i = 0; i < k.length; i++) v[i] = Integer.parseInt(k[i].trim());
        return v;
    }

    String lazy(int[] jumps, int landing, int side, List<Cut> cuts, long solveNanos, int rounds, int a, int b) {
        int last = jumps[jumps.length - 1];
        for (int round = 0; round < rounds; round++) {
            long t0 = System.nanoTime();
            Solved s = solve(jumps, landing, cuts, solveNanos);
            double sec = (System.nanoTime() - t0) / 1e9;
            if (s == null) return String.format(Locale.ROOT, "none r%d %.1fs", round, sec);
            List<Cut> add = new ArrayList<Cut>();
            ForwardPath fp = s.path;
            lastPath = fp;
            for (int t = 1; t <= landing; t++) {
                for (Box c : clusters) {
                    if (c.contains(fp.posX[t], fp.posZ[t])) add.add(t <= last ? stayCut(c, t) : windowCut(c, side, t, a, b));
                }
            }
            if (Boolean.getBoolean("pkc.neo.verbose")) {
                StringBuilder pb = new StringBuilder(String.format(Locale.ROOT, "  r%d %.1fs keys %s add %d path:", round, sec, s.result.keysText(), add.size()));
                for (Cut c : add) pb.append(String.format(Locale.ROOT, " [t%d %s%s%.4f]", c.tick, c.field, c.op, c.value));
                for (int t = 0; t <= landing; t++) pb.append(String.format(Locale.ROOT, " %d(%.3f,%.3f)", t, fp.posX[t], fp.posZ[t]));
                System.out.println(pb);
            }
            if (!add.isEmpty()) {
                cuts.addAll(add);
                continue;
            }
            String replay = replay(s, landing, side, cuts, jumps);
            if (replay == null) {
                StringBuilder cb = new StringBuilder("CUTS ");
                for (Cut c : cuts) cb.append(String.format(Locale.ROOT, "%d:%s:%s:%.10f;", c.tick, c.field, c.op, c.value));
                System.out.println(cb);
                landed = s;
                landedJumps = jumps;
                landedSide = side;
                landedWindow = new int[]{a, b};
                return String.format(Locale.ROOT, "LANDED ticks=%d keys=%s start %.5f %.5f r%d %.1fs", landing, s.result.keysText(),
                        Double.isNaN(s.result.startX) ? sx : s.result.startX, Double.isNaN(s.result.startZ) ? sz : s.result.startZ, round, sec);
            }
            if (Boolean.getBoolean("pkc.neo.verbose")) System.out.println("  replay: " + replay);
            if (replay.startsWith("STOP")) return replay;
        }
        return "rounds";
    }

    static String field(int ax) {
        return ax == 0 ? "X" : "Z";
    }

    static double lo(Box c, int ax) {
        return ax == 0 ? c.x0 : c.z0;
    }

    static double hi(Box c, int ax) {
        return ax == 0 ? c.x1 : c.z1;
    }

    static double coord(int ax, double x, double z) {
        return ax == 0 ? x : z;
    }

    double startOn(int ax) {
        return coord(ax, sx, sz);
    }

    double goalOn(int ax) {
        return coord(ax, (gx0 + gx1) / 2, (gz0 + gz1) / 2);
    }

    boolean separatesOn(Box c, int ax) {
        double st = startOn(ax);
        double en = goalOn(ax);
        return (st <= lo(c, ax) && en >= hi(c, ax)) || (st >= hi(c, ax) && en <= lo(c, ax));
    }

    int alongAxis(Box c) {
        boolean x = separatesOn(c, 0);
        boolean z = separatesOn(c, 1);
        if (x && z) return Math.abs(goalOn(0) - startOn(0)) >= Math.abs(goalOn(1) - startOn(1)) ? 0 : 1;
        if (x) return 0;
        if (z) return 1;
        return -1;
    }

    boolean separates(Box c) {
        return alongAxis(c) >= 0;
    }

    Cut beforeCut(Box c, int ax, int tick) {
        return goalOn(ax) > startOn(ax) ? new Cut(tick, field(ax), "LE", lo(c, ax)) : new Cut(tick, field(ax), "GE", hi(c, ax));
    }

    Cut afterCut(Box c, int ax, int tick) {
        return goalOn(ax) > startOn(ax) ? new Cut(tick, field(ax), "GE", hi(c, ax)) : new Cut(tick, field(ax), "LE", lo(c, ax));
    }

    Cut sideCut(Box c, int side, int tick) {
        int ax = 1 - alongAxis(c);
        return side == 0 ? new Cut(tick, field(ax), "GE", hi(c, ax)) : new Cut(tick, field(ax), "LE", lo(c, ax));
    }

    int nearSide(Box c, double x, double z) {
        int ax = 1 - alongAxis(c);
        double v = coord(ax, x, z);
        return hi(c, ax) - v <= v - lo(c, ax) ? 0 : 1;
    }

    Cut windowCut(Box c, int side, int tick, int a, int b) {
        int ax = alongAxis(c);
        if (ax < 0) return stayCut(c, tick);
        if (c != mainCluster) side = nearSide(c, lastPath.posX[tick], lastPath.posZ[tick]);
        if (c == mainCluster && tick < a) return beforeCut(c, ax, tick);
        if (c == mainCluster && tick > b) return afterCut(c, ax, tick);
        int sa = 1 - ax;
        double x = lastPath.posX[tick];
        double z = lastPath.posZ[tick];
        double v = coord(ax, x, z);
        double w = coord(sa, x, z);
        boolean plus = goalOn(ax) > startOn(ax);
        boolean firstInBand = tick == 0 || !c.contains(lastPath.posX[tick - 1], lastPath.posZ[tick - 1]);
        double before = plus ? v - lo(c, ax) : hi(c, ax) - v;
        double after = plus ? hi(c, ax) - v : v - lo(c, ax);
        double aside = side == 0 ? hi(c, sa) - w : w - lo(c, sa);
        if (firstInBand && before <= aside) return beforeCut(c, ax, tick);
        if (after < 0.1 && after < aside) return afterCut(c, ax, tick);
        return sideCut(c, side, tick);
    }

    ForwardPath lastPath;
    Box mainCluster;
    int bestLanding = Integer.MAX_VALUE;
    Solved landed;
    int[] landedJumps;
    int landedSide;
    int[] landedWindow;
    String bestText = "";

    Cut stayCut(Box c, int tick) {
        int ax = alongAxis(c);
        if (ax >= 0) return beforeCut(c, ax, tick);
        double dx = Math.min(Math.abs(sx - c.x0), Math.abs(sx - c.x1));
        double dz = Math.min(Math.abs(sz - c.z0), Math.abs(sz - c.z1));
        boolean outX = sx <= c.x0 || sx >= c.x1;
        boolean outZ = sz <= c.z0 || sz >= c.z1;
        int k = outX && (!outZ || dx <= dz) ? 0 : 1;
        double st = startOn(k);
        return st <= lo(c, k) ? new Cut(tick, field(k), "LE", lo(c, k)) : new Cut(tick, field(k), "GE", hi(c, k));
    }

    static boolean isAir(int[] jumps, int t) {
        for (int j : jumps) {
            if (t > j && t < j + 12) return true;
        }
        return false;
    }

    static final class Solved {
        NoTurnResult result;
        NoTurnProblem problem;
        JumpPhysicsInputs scenario;
        ForwardPath path;
        double[] gf;
    }

    Solved solve(int[] jumps, int landing, List<Cut> cuts, long solveNanos) {
        JsonObject f = new JsonParser().parse(template.toString()).getAsJsonObject();
        int n = landing + 2;
        JsonArray rows = new JsonArray();
        JsonArray debug = new JsonArray();
        JsonObject proto = f.getAsJsonArray("rows").get(0).getAsJsonObject();
        for (int t = 0; t < n; t++) {
            JsonObject r = new JsonParser().parse(proto.toString()).getAsJsonObject();
            JsonArray keys = new JsonArray();
            keys.add("W");
            keys.add("SPRINT");
            for (int j : jumps) {
                if (j == t) keys.add("JUMP");
            }
            r.add("keys", keys);
            rows.add(r);
            JsonObject d = new JsonObject();
            boolean air = isAir(jumps, t);
            JsonArray pos = new JsonArray();
            pos.add(sx);
            pos.add(air ? sy + 0.5 : sy);
            pos.add(sz);
            d.add("pos", pos);
            JsonArray vel = new JsonArray();
            vel.add(t == 0 ? svx : 0.0);
            vel.add(-0.0784000015258789);
            vel.add(t == 0 ? svz : 0.0);
            d.add("vel", vel);
            d.addProperty("yaw", syaw);
            d.addProperty("onGround", !air);
            d.addProperty("sneaking", false);
            d.addProperty("sprinting", false);
            d.addProperty("wallCollision", false);
            d.addProperty("softCollision", false);
            debug.add(d);
        }
        f.add("rows", rows);
        f.add("debug", debug);
        JsonObject as = f.getAsJsonObject("angleSolver");
        as.addProperty("startTick", 0);
        as.addProperty("landingTick", landing);
        boolean zMain = Math.abs((gz0 + gz1) / 2 - sz) >= Math.abs((gx0 + gx1) / 2 - sx);
        as.addProperty("axis", zMain ? "Z" : "X");
        as.addProperty("goal", (zMain ? (gz0 + gz1) / 2 - sz : (gx0 + gx1) / 2 - sx) > 0 ? "MAX" : "MIN");
        as.addProperty("defaultInputs", "KEEP");
        as.addProperty("defaultSprint", "DERIVE");
        JsonObject seed = new JsonObject();
        seed.add("pos", f.getAsJsonObject("start").get("pos"));
        seed.add("vel", f.getAsJsonObject("start").get("vel"));
        seed.addProperty("yaw", syaw);
        as.add("seed", seed);
        java.util.Map<Integer, JsonArray> perTick = new java.util.TreeMap<Integer, JsonArray>();
        int last = jumps[jumps.length - 1];
        for (int t = 0; t <= landing; t++) {
            if (t > Integer.getInteger("pkc.neo.setupTicks", 0) && t < last) add(perTick, t, scalar("DF", "EQ", 0.0));
            boolean ground = !isAir(jumps, t + 1);
            if (ground && (t > 0 || Boolean.getBoolean("pkc.neo.freeStart")) && t < last) {
                double rad = t == 0 ? Double.parseDouble(System.getProperty("pkc.neo.startRadius", "1e9")) : 1e9;
                add(perTick, t, range("X", Math.max(footprint.x0, sx - rad), Math.min(footprint.x1, sx + rad)));
                add(perTick, t, range("Z", Math.max(footprint.z0, sz - rad), Math.min(footprint.z1, sz + rad)));
            }
        }
        add(perTick, landing, range("X", gx0, gx1));
        add(perTick, landing, range("Z", gz0, gz1));
        for (Cut c : cuts) add(perTick, c.tick, scalar(c.field, c.op, c.value));
        for (int t = 0; t <= last; t++) {
            if (!isAir(jumps, t) && !perTick.containsKey(t)) perTick.put(t, new JsonArray());
        }
        JsonArray ticks = new JsonArray();
        for (java.util.Map.Entry<Integer, JsonArray> e : perTick.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("tick", e.getKey());
            o.add("constraints", e.getValue());
            if (e.getKey() <= last && !isAir(jumps, e.getKey())) {
                JsonObject ov = new JsonObject();
                ov.addProperty("slipperiness", "DEFAULT");
                ov.add("added", new JsonArray());
                ov.add("removed", new JsonArray());
                o.add("override", ov);
            }
            ticks.add(o);
        }
        as.add("ticks", ticks);
        if (System.getProperty("pkc.neo.save") != null) {
            try {
                Files.write(Paths.get(System.getProperty("pkc.neo.save")), f.toString().getBytes(StandardCharsets.UTF_8));
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
        SaveFile file = SaveIO.parseSafe(f.toString());
        InputData inputs = new InputData();
        SaveIO.applyRowsTo(file, inputs);
        AngleSolverState state = new AngleSolverState();
        SaveIO.applyAngleSolverTo(file, state);
        AngleSolverEngine engine = new AngleSolverEngine(state, DebugBoxes.of(file), inputs, t -> {
        }, model);
        JumpSpec spec = engine.debugBuildSpec();
        if (spec == null) {
            System.out.println("  no spec");
            return null;
        }
        NoTurnProblem p = NoTurnProblem.from(spec, model);
        if (p.issue != null) {
            System.out.println("  issue " + p.issue);
            return null;
        }
        if (Boolean.getBoolean("pkc.neo.verbose")) {
            System.out.println("  spec constraints " + spec.constraints.size() + " walls " + p.walls.size() + " n " + p.n
                    + " setupEnd " + p.setupEnd + " jumps " + java.util.Arrays.toString(p.jumpTicks) + " startTick " + state.getStartTick()
                    + " landing " + state.getLandingTick() + " stateTicks " + state.tickConstraints(landing).getConstraints().size());
            JumpPhysicsInputs sc0 = spec.asScenario();
            StringBuilder sb = new StringBuilder("  scen n=" + sc0.numTicks + " start=" + NoTurnProblem.refStart(sc0) + " free=" + (sc0.startBox != null && sc0.startBox.startFree()) + ":");
            for (int t = 0; t < sc0.numTicks; t++) sb.append(" ").append(t).append(sc0.jumpAt(t) ? "J" : "").append(sc0.contactAt(t) ? "g" : "a").append(sc0.sprintAt(t) ? "r" : "");
            System.out.println(sb);
            for (de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint c : spec.constraints) {
                System.out.println("    " + c.mode + " t1=" + c.t1 + " " + c.cmp + " " + c.rhs);
            }
        }
        String fixedKeys = System.getProperty("pkc.neo.keys");
        if (fixedKeys != null) {
            int[] combos = de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnKeys.parse(fixedKeys, p.n);
            boolean[] spr = de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnKeys.latchSprint(combos, 0);
            JumpSpec ks = p.buildSpec(combos, spr, 0, false);
            de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier cert = new de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier(model);
            long c0 = System.nanoTime();
            de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier.Result cr = cert.certify(ks, Boolean.getBoolean("pkc.neo.optimize") ? BuiltinGraphs.optimize((int) (solveNanos / 1_000_000_000L)) : BuiltinGraphs.fast(), solveNanos, new AtomicBoolean());
            System.out.println(String.format(Locale.ROOT, "  fixed keys certify ok=%s viol=%.5f %.1fs", cr.feasible, cr.violation, (System.nanoTime() - c0) / 1e9));
            if (!cr.feasible) return null;
            NoTurnResult fr = NoTurnResult.of(combos, spr, 0, false, cr);
            Solved fs = new Solved();
            fs.result = fr;
            fs.problem = p;
            fs.scenario = ks.asScenario();
            fs.gf = new double[fs.scenario.numTicks];
            fs.path = de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier.forwardAt(model, fs.scenario, fr.yaws, fr.startX, fr.startZ, fs.gf);
            return fs;
        }
        StructurePoolDriver.Config cfg = new StructurePoolDriver.Config();
        cfg.allowJa = true;
        cfg.jaAllPass = true;
        cfg.familyStage = true;
        cfg.momentumStage = Boolean.parseBoolean(System.getProperty("pkc.neo.momentum", "true"));
        cfg.momentumMemoryShare = 1.0 / 24.0;
        cfg.certifyBudgetNanos = 0L;
        cfg.extraCertify = 0;
        cfg.extraCertifyNanos = 0L;
        cfg.totalBudgetNanos = solveNanos;
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final NoTurnResult[] first = {null};
        StructurePoolDriver drv = new StructurePoolDriver(model, cfg, cancel, new StructurePoolDriver.Progress() {
            @Override
            public void update(String s, double fr) {
            }

            @Override
            public void found(NoTurnResult r) {
                synchronized (first) {
                    if (first[0] == null) first[0] = r;
                }
                cancel.set(true);
            }
        });
        SolverGraph graph = BuiltinGraphs.fast();
        NoTurnResult r = drv.run(p, graph);
        if (r == null) r = first[0];
        if (r == null || r.yaws == null) return null;
        Solved s = new Solved();
        s.result = r;
        s.problem = p;
        s.scenario = p.buildSpec(r.combos, r.sprint, r.turnCombo, r.ja).asScenario();
        s.gf = new double[s.scenario.numTicks];
        s.path = de.legoshi.parkourcalc.core.anglesolver.noturn.NoTurnCertifier.forwardAt(model, s.scenario, r.yaws,
                Double.isNaN(r.startX) ? sx : r.startX, Double.isNaN(r.startZ) ? sz : r.startZ, s.gf);
        return s;
    }

    String replay(Solved s, int landing, int side, List<Cut> cuts, int[] jumps) {
        FastSimulator sim = new FastSimulator(new Movement189(world));
        double rx = Double.isNaN(s.result.startX) ? sx : s.result.startX;
        double rz = Double.isNaN(s.result.startZ) ? sz : s.result.startZ;
        sim.setStartPosition(new Vec3dCore(rx, sy, rz));
        sim.setStartVelocity(new Vec3dCore(svx, -0.0784000015258789, svz));
        sim.setStartYaw((float) syaw);
        sim.resetToStart();
        FastPlayer fp = sim.player();
        fp.onGround = true;
        fp.sprinting = false;
        fp.jumpMovementFactor = 0.02F;
        JumpPhysicsInputs sc = s.scenario;
        float yaw = (float) syaw;
        StringBuilder trace = new StringBuilder();
        Vec3dCore atLanding = null;
        for (int t = 0; t <= landing; t++) {
            if (t == landing) atLanding = sim.getCurrentPosition();
            int k = Math.min(t, sc.numTicks - 1);
            InputRow row = new InputRow();
            float fw = sc.forwardAt(k);
            float st = sc.strafeInputAt(k);
            if (fw > 0) row.setKeyActive(InputRow.Key.W, true);
            if (fw < 0) row.setKeyActive(InputRow.Key.S, true);
            if (st > 0) row.setKeyActive(InputRow.Key.A, true);
            if (st < 0) row.setKeyActive(InputRow.Key.D, true);
            if (sc.sprintAt(k)) row.setKeyActive(InputRow.Key.SPRINT, true);
            if ((t == k && sc.jumpAt(k))) row.setKeyActive(InputRow.Key.JUMP, true);
            float want = (float) s.gf[k];
            float delta = want - yaw;
            row.setYaw(delta == 0f ? null : Float.valueOf(delta));
            yaw = yaw + delta;
            sim.applyInput(row);
            sim.tick();
            Vec3dCore p = sim.getCurrentPosition();
            if (t == landing) break;
            double dx = p.x - s.path.posX[t + 1];
            double dz = p.z - s.path.posZ[t + 1];
            if (Math.abs(dx) > 1e-6 || Math.abs(dz) > 1e-6) {
                int tick = t + 1;
                for (Box c : clusters) {
                    double mx = s.path.posX[tick];
                    double mz = s.path.posZ[tick];
                    if (c.contains(mx, mz) || near(c, mx, mz)) {
                        cuts.add(tick > jumps[jumps.length - 1] && separates(c) ? sideCut(c, side, tick) : stayCut(c, tick));
                        cuts.add(tick - 1 > jumps[jumps.length - 1] && separates(c) ? sideCut(c, side, tick - 1) : stayCut(c, tick - 1));
                        return String.format(Locale.ROOT, "diverged at %d sim %.4f %.4f %.4f model %.4f %.4f", tick, p.x, p.y, p.z, s.path.posX[tick], s.path.posZ[tick]);
                    }
                }
                return "STOP diverged at " + tick + String.format(Locale.ROOT, " sim %.5f %.5f model %.5f %.5f", p.x, p.z,
                        s.path.posX[tick], s.path.posZ[tick]);
            }
        }
        Vec3dCore p = sim.getCurrentPosition();
        boolean ok = sim.isCurrentOnGround() && atLanding.x >= gx0 && atLanding.x <= gx1 && atLanding.z >= gz0 && atLanding.z <= gz1 && Math.abs(p.y - sy) < 1e-9;
        return ok ? null : "STOP replay misses at landing " + atLanding + " -> " + p + " ground " + sim.isCurrentOnGround();
    }

    static boolean near(Box c, double x, double z) {
        return x > c.x0 - 0.35 && x < c.x1 + 0.35 && z > c.z0 - 0.35 && z < c.z1 + 0.35;
    }

    static void add(java.util.Map<Integer, JsonArray> m, int t, JsonObject c) {
        JsonArray a = m.get(t);
        if (a == null) {
            a = new JsonArray();
            m.put(t, a);
        }
        a.add(c);
    }

    static JsonObject scalar(String field, String op, double v) {
        JsonObject o = new JsonObject();
        o.addProperty("range", false);
        o.addProperty("field", field);
        o.addProperty("op", op);
        o.addProperty("value", v);
        o.addProperty("lo", 0.0);
        o.addProperty("hi", 0.0);
        o.addProperty("loInclusive", false);
        o.addProperty("hiInclusive", false);
        o.addProperty("disabled", false);
        o.addProperty("vsDz", false);
        return o;
    }

    static JsonObject range(String field, double lo, double hi) {
        JsonObject o = scalar(field, "IN", 0.0);
        o.addProperty("range", true);
        o.addProperty("lo", lo);
        o.addProperty("hi", hi);
        o.addProperty("loInclusive", true);
        o.addProperty("hiInclusive", true);
        return o;
    }
}
