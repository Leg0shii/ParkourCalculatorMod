package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RouteBenchSuite;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PathOracleRoutes {

    private static final int BEFORE = 4;
    private static final int AFTER = 3;
    private static final Map<InputRow.Key, Integer> MASKS = new EnumMap<InputRow.Key, Integer>(InputRow.Key.class);

    static {
        MASKS.put(InputRow.Key.W, FastMovement.W);
        MASKS.put(InputRow.Key.A, FastMovement.A);
        MASKS.put(InputRow.Key.S, FastMovement.S);
        MASKS.put(InputRow.Key.D, FastMovement.D);
        MASKS.put(InputRow.Key.JUMP, FastMovement.JUMP);
        MASKS.put(InputRow.Key.SNEAK, FastMovement.SNEAK);
        MASKS.put(InputRow.Key.SPRINT, FastMovement.SPRINT);
    }

    private final String label;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final boolean solves = !"false".equals(System.getProperty("pkc.oracle.solves"));
    private final boolean tells = Boolean.getBoolean("pkc.oracle.ticks");

    public PathOracleRoutes(String label, FastWorld[] timeline, FastPlayer start, RouteGoal goal) {
        this.label = label;
        this.timeline = timeline;
        this.start = start;
        this.goal = goal;
    }

    private static String[] names(String keys) {
        if (!keys.matches("\\d+")) {
            return keys.split("\\+");
        }
        int mask = Integer.parseInt(keys);
        List<String> out = new ArrayList<String>();
        for (Map.Entry<InputRow.Key, Integer> key : MASKS.entrySet()) {
            if ((mask & key.getValue()) != 0) {
                out.add(key.getKey().name());
            }
        }
        return out.toArray(new String[0]);
    }

    public static List<InputRow> read(String path) throws IOException {
        List<String> lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
        if (lines.get(0).trim().startsWith("{")) {
            List<InputRow> rows = RouteBenchSuite.loadRows(path);
            if (!lines.toString().contains("\"locked\"")) {
                rows.forEach(row -> row.setYawLocked(true));
            }
            return rows;
        }
        List<InputRow> out = new ArrayList<InputRow>();
        for (String line : lines) {
            String[] f = line.trim().split("\\s+");
            InputRow row = new InputRow();
            for (String name : f.length < 2 ? new String[0] : names(f[0])) {
                for (InputRow.Key key : InputRow.Key.values()) {
                    if (key.name().equals(name)) {
                        row.setKeyActive(key, true);
                    }
                }
            }
            row.setYaw(Float.parseFloat(f[f.length - 1]));
            row.setYawLocked(true);
            out.add(row);
        }
        return out;
    }

    public static long work(PlanSearch search) {
        return search.work();
    }

    private FastWorld at(int tick) {
        return timeline[Math.min(tick, timeline.length - 1)];
    }

    private static int keys(InputRow row) {
        return (row.isKeyActive(InputRow.Key.W) ? FastMovement.W : 0) | (row.isKeyActive(InputRow.Key.S) ? FastMovement.S : 0)
                | (row.isKeyActive(InputRow.Key.A) ? FastMovement.A : 0) | (row.isKeyActive(InputRow.Key.D) ? FastMovement.D : 0)
                | (row.isKeyActive(InputRow.Key.JUMP) ? FastMovement.JUMP : 0) | (row.isKeyActive(InputRow.Key.SNEAK) ? FastMovement.SNEAK : 0)
                | (row.isKeyActive(InputRow.Key.SPRINT) ? FastMovement.SPRINT : 0);
    }

    private PathOracleMaker.Path replay(List<InputRow> rows, StringBuilder near) {
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        Movement189 movement = new Movement189(at(0));
        PathOracleMaker.Path out = new PathOracleMaker.Path();
        out.world = at(0);
        out.name = label;
        out.start = start.copy();
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        FastPlayer[] states = new FastPlayer[rows.size() + 1];
        FastPlayer p = start.copy();
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            InputRow row = rows.get(t);
            if (row.getYaw() != null) {
                p.yaw = row.isYawLocked() ? row.getYaw() : p.yaw + row.getYaw();
            }
            keys[t] = keys(row);
            yaws[t] = p.yaw;
            movement.world(at(t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
            if (reach.reached(p)) {
                out.keys = Arrays.copyOf(keys, t + 1);
                out.yaws = Arrays.copyOf(yaws, t + 1);
                out.states = Arrays.copyOf(states, t + 2);
                return out;
            }
        }
        near.append(String.format(Locale.ROOT, "%d rows end at %.3f %.3f %.3f %s", keys.length, p.posX, p.posY, p.posZ, p.onGround ? "ground" : "air"));
        return null;
    }

    public void trial(String name, List<InputRow> rows) {
        StringBuilder near = new StringBuilder();
        PathOracleMaker.Path path = replay(rows, near);
        System.out.println("TRIAL\t" + label + "\t" + name + "\t" + (path == null ? "NO_REPLAY " + near : path.keys.length + " ticks"));
        if (path != null) {
            new PathOracleTrial(label + "/" + name, path, this::at).run();
        }
    }

    public void check(String name, List<InputRow> rows) {
        StringBuilder near = new StringBuilder();
        PathOracleMaker.Path path = replay(rows, near);
        if (path == null) {
            System.out.println("ORACLE\t" + label + "\t" + name + "\t-\tNO_REPLAY\t" + near + "\t-");
            return;
        }
        if (path.keys.length > WindowRollout.MAX_TICKS) {
            System.out.println("ORACLE\t" + label + "\t" + name + "\t" + path.keys.length + "\tTOO_LONG\t-\t-");
            return;
        }
        PathOracleCheck check = new PathOracleCheck(path, solves, goal, this::at);
        List<PathOracleCheck.Answer> parts = check.everyPart();
        double worst = 0.0;
        PathOracleCheck.Verdict verdict = PathOracleCheck.Verdict.LANDS;
        PathOracleCheck.Answer first = null;
        for (PathOracleCheck.Answer a : parts) {
            worst = Double.isNaN(a.miss) ? worst : Math.max(worst, a.miss);
            boolean stops = a.stuck >= 0 || a.verdict == PathOracleCheck.Verdict.NO_START || a.verdict == PathOracleCheck.Verdict.NO_GOAL;
            if (stops && first == null) {
                first = a;
                verdict = a.verdict;
            } else if (first == null && verdict == PathOracleCheck.Verdict.LANDS) {
                verdict = a.verdict;
            }
        }
        String event = first == null ? "-" : first.stuck < 0 ? first.cause : "tick " + first.stuck + " " + check.event(first.stuck, 0) + ", " + first.cause;
        System.out.println(String.format(Locale.ROOT, "ORACLE\t%s\t%s\t%d\t%s\t%s\t%.4g%s", label, name, path.keys.length, verdict, event, worst, slime(path, check) ? "\tslime" : ""));
        for (PathOracleCheck.Answer a : parts) {
            System.out.println(String.format(Locale.ROOT, "  PART %s %s %d-%d ladder %d first %d miss %.4g nearest %.4g own %d of %d | %s |%s", label, a.verdict, a.from, a.to, a.ladder, a.firstPossible, a.miss, a.nearest, a.same, a.to - a.from, a.cause,
                    a.text.length() == 0 ? "\n    plan" + a.plan : a.text));
            if (a.stuck >= 0) {
                show(path, check, Math.max(a.from, a.stuck - BEFORE), Math.min(path.keys.length, a.stuck + AFTER));
                if (tells) {
                    PrintWriter log = new PrintWriter(System.out);
                    PathOracle.blocks(log, path, a.stuck);
                    log.flush();
                }
            }
        }
        if (tells) {
            show(path, check, 0, path.keys.length);
        }
    }

    private static boolean slime(PathOracleMaker.Path path, PathOracleCheck check) {
        for (FastPlayer p : path.states) {
            if (p.onGround && check.stands(p).startsWith("slime")) {
                return true;
            }
        }
        return false;
    }

    private void show(PathOracleMaker.Path path, PathOracleCheck check, int from, int to) {
        for (int t = from; t <= to; t++) {
            FastPlayer p = path.states[t];
            System.out.println(String.format(Locale.ROOT, "      %d %.4f %.4f %.4f v %.4f %.4f %.4f %s%s%s m %d%s %s%s%s", t, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "a",
                    p.collidedHorizontally ? "H" : "", p.collidedVertically ? "V" : "", p.medium, p.inWater ? "w" : "", p.onGround ? check.stands(p) : "", t == 0 ? "" : " " + check.event(t, 0),
                    t < path.keys.length ? " keys" + names(path.keys[t]) : ""));
        }
    }

    private static String names(int keys) {
        return ((keys & FastMovement.W) != 0 ? " W" : "") + ((keys & FastMovement.S) != 0 ? " S" : "") + ((keys & FastMovement.A) != 0 ? " A" : "") + ((keys & FastMovement.D) != 0 ? " D" : "")
                + ((keys & FastMovement.JUMP) != 0 ? " JUMP" : "") + ((keys & FastMovement.SNEAK) != 0 ? " SNEAK" : "") + ((keys & FastMovement.SPRINT) != 0 ? " SPRINT" : "");
    }
}
