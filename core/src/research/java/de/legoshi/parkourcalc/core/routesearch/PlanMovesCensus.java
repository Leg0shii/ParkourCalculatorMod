package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastParityRun;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.PathOracleTas;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

public final class PlanMovesCensus {

    private static final int PIECE = 40;
    private static final double SAME = 1.0e-9;

    private final Map<String, TreeSet<Integer>> seen = new TreeMap<String, TreeSet<Integer>>();

    private void add(String move, int tick) {
        seen.computeIfAbsent(move, k -> new TreeSet<Integer>()).add(tick);
    }

    private static boolean onRungs(FastPlayer p) {
        return (p.medium & Movement189.MEDIUM_LADDER) != 0;
    }

    private void pressed(FastWorld world, FastPlayer p, int tick) {
        int[] low = {WindowScene.floor(p.posX), WindowScene.floor(p.posY) - 2, WindowScene.floor(p.posZ)};
        int[] high = {low[0], low[1] + 4, low[2]};
        boolean corner = false;
        for (PlanLadder face : PlanLadder.collect(world, low, high, true)) {
            if (face.holds(p) && !face.narrow()) {
                return;
            }
            corner |= face.holds(p);
        }
        add(corner ? "CORNER" : "HELD BY NOTHING KNOWN", tick);
    }

    private void count(FastWorld world, FastPlayer[] s, int from) {
        String flight = "START";
        boolean climbed = false;
        boolean brushed = false;
        for (int t = 1; t < s.length; t++) {
            FastPlayer a = s[t - 1];
            FastPlayer b = s[t];
            int tick = from + t - 1;
            boolean level = Math.abs(a.posY - b.posY) < SAME;
            if (a.onGround && b.onGround && level && !PathOracleMaker.held(world, a)) {
                add(PathOracleMaker.held(world, b) ? t > 1 && !s[t - 2].onGround ? "OVER at landing" : "OVER later" : "KEEP", tick);
            }
            if (a.onGround && !b.onGround) {
                flight = b.posY > a.posY ? "JUMP" : "WALK";
                climbed = false;
                brushed = false;
            }
            if (!a.onGround && a.motionY > 0.0 && b.collidedVertically) {
                flight = b.motionY > 0.0 ? "SOLE" : "BUMP";
                add("HEAD in flight " + flight, tick);
            }
            if (WindowScene.holds(b) && !b.onGround) {
                pressed(world, b, tick);
            }
            if (onRungs(b) && !b.onGround) {
                boolean climbs = b.motionY > 0.1 && b.collidedHorizontally;
                climbed |= climbs;
                brushed |= !climbs && a.motionY < -0.151;
            } else if (brushed && !climbed) {
                add("RUNG in " + flight, tick);
                brushed = false;
            } else if (climbed && !b.onGround) {
                flight = "CLIMB";
                climbed = false;
                brushed = false;
            }
            if (a.inWater && !b.inWater) {
                flight = "WATER";
            }
            if (!a.onGround && b.onGround) {
                if (level) {
                    add("HELD in " + flight, tick);
                } else if (b.posY > a.posY + SAME) {
                    add(a.motionY < -0.6 ? "LIFT fast" : "LIFT", tick);
                }
            }
            if (a.onGround && b.onGround && b.posY - a.posY > 0.52) {
                add("STEP over 0.52", tick);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (int i = 0; i + 2 < args.length; i += 3) {
            SaveFile file = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(args[i])), StandardCharsets.UTF_8));
            int ticks = Math.min(file.rows.size(), file.debug.size() - 1);
            StringBuilder cuts = new StringBuilder();
            for (int from = 1; from + PIECE < ticks; from += PIECE - 5) {
                cuts.append(cuts.length() == 0 ? "" : ",").append(from).append(':').append(PIECE);
            }
            System.setProperty("pkc.oracle.cuts", cuts.toString());
            List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(args[i + 2]);
            PlanMovesCensus census = new PlanMovesCensus();
            for (PathOracleTas.Stretch s : PathOracleTas.stretches(file, FastParityRun.loadWorld(Paths.get(args[i + 1])), overrides)) {
                census.count(s.world, PathOracleMaker.play(s.world, s.start, s.keys, s.yaws), s.from);
            }
            System.out.println("== " + Paths.get(args[i]).getFileName() + " " + ticks + " ticks");
            for (Map.Entry<String, TreeSet<Integer>> e : census.seen.entrySet()) {
                System.out.println("  " + e.getKey() + " " + e.getValue().size() + ": " + e.getValue().toString().replaceAll("(.{220}).*", "$1 ..."));
            }
        }
    }
}
