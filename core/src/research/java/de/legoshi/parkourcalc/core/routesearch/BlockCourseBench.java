package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class BlockCourseBench {

    private static final int WIDTH = Integer.getInteger("pkc.blocks.width", 12000);
    private static final int MOST_TICKS = 70;
    private static final boolean TRACE = Boolean.getBoolean("pkc.blocks.trace");
    private static final double SECONDS = Double.parseDouble(System.getProperty("pkc.blocks.seconds", "8"));
    private static final int[] AIR_KEYS = {FastMovement.W | FastMovement.SPRINT, 0, FastMovement.W | FastMovement.SNEAK};

    private static final class State {
        final FastPlayer player;
        final State before;
        final int keys;
        double rank;

        State(FastPlayer player, State before, int keys) {
            this.player = player;
            this.before = before;
            this.keys = keys;
        }
    }

    public static void main(String[] args) throws Exception {
        String only = System.getProperty("pkc.blocks.only", "");
        ExecutorService crew = Executors.newFixedThreadPool(Integer.getInteger("pkc.blocks.threads", 4));
        List<java.util.concurrent.Future<String>> rows = new ArrayList<java.util.concurrent.Future<String>>();
        List<BlockCourses.Course> courses = Integer.getInteger("pkc.blocks.mixed", 0) == 0 ? BlockCourses.all() : new ArrayList<BlockCourses.Course>();
        for (int i = 0; i < Integer.getInteger("pkc.blocks.mixed", 0); i++) {
            int seed = Integer.getInteger("pkc.blocks.from", 1) + i;
            courses.add(Boolean.getBoolean("pkc.blocks.changing") ? BlockCourses.changing(seed) : Boolean.getBoolean("pkc.blocks.odd") ? BlockCourses.odd(seed) : Boolean.getBoolean("pkc.blocks.wild") ? BlockCourses.wild(seed) : BlockCourses.mixed(seed));
        }
        for (BlockCourses.Course c : courses) {
            if (only.isEmpty() || java.util.Arrays.asList(only.split(",")).contains(c.name)) {
                rows.add(crew.submit(() -> row(c)));
            }
        }
        for (java.util.concurrent.Future<String> row : rows) {
            System.out.println(row.get());
        }
        crew.shutdown();
        crew.awaitTermination(1, TimeUnit.MINUTES);
    }

    private static String row(BlockCourses.Course c) {
        long began = System.nanoTime();
        PlanSearch.Config config = new PlanSearch.Config();
        double[] at = {0.0, 0.0};
        config.onRoute = (keys, yaws) -> {
            at[1] = (System.nanoTime() - began) / 1.0e9;
            at[0] = at[0] == 0.0 ? at[1] : at[0];
        };
        config.cancelled = () -> System.nanoTime() - began > SECONDS * 1.0e9;
        String plan;
        int ticks = 0;
        try {
            PlanSearch.Result r = new PlanSearch(c.world, c.timeline, c.start.copy(), c.goal, config).run();
            ticks = r.found ? r.ticks : 0;
            if (TRACE) {
                for (String block : c.world.dump(-1, -2, -5, 23, 9, 5)) {
                    System.out.println(c.name + " block " + (block.contains("air") ? "" : block));
                }
                System.out.println(c.name + " goal " + java.util.Arrays.toString(c.target) + " " + r.note);
                trace(c, r.found ? r.keys : new int[0], r.yaws);
            }
            String broken = r.found && !lands(c, r.keys, r.yaws) ? " DOES NOT REPLAY" : "";
            plan = r.found ? String.format(Locale.ROOT, "%d at %.2f s%s", r.ticks, at[1], broken) : r.covered ? "nothing" : r.note;
        } catch (RuntimeException e) {
            plan = "crash " + e + " " + e.getStackTrace()[0];
        }
        int wide = Boolean.getBoolean("pkc.blocks.planOnly") ? -1 : beam(c);
        String verdict = wide < 0 ? "" : wide == 0 ? ticks == 0 ? "both nothing" : "ok, beam nothing" : ticks == 0 ? "MISSING" : ticks > wide ? "LONGER" : ticks < wide ? "ok, shorter" : "ok";
        return String.format(Locale.ROOT, "%-15s beam %3d plan %-34s %s", c.name, wide, plan, verdict);
    }

    private static void trace(BlockCourses.Course c, int[] keys, float[] yaws) {
        State at = new State(c.start.copy(), null, 0);
        Movement189 movement = new Movement189(c.world);
        for (int i = 0; i < keys.length; i++) {
            FastPlayer p = at.player.copy();
            p.yaw = yaws[i];
            movement.world(c.at(i));
            movement.tick(p, keys[i]);
            at = new State(p, at, keys[i]);
        }
        told(c, at);
    }

    private static void told(BlockCourses.Course c, State last) {
        StringBuilder out = new StringBuilder(c.name);
        for (State s = last; s.before != null; s = s.before) {
            out.insert(c.name.length(), String.format(Locale.ROOT, "%n  x %.3f y %.3f z %.3f vx %.4f %s%s", s.player.posX, s.player.posY, s.player.posZ, s.player.motionX,
                    s.player.onGround ? "ground" : "air", (s.keys & FastMovement.JUMP) != 0 ? " jump" : ""));
        }
        System.out.println(out);
    }

    static boolean lands(BlockCourses.Course c, int[] keys, float[] yaws) {
        FastPlayer p = c.start.copy();
        Movement189 movement = new Movement189(c.world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(c.at(i));
            movement.tick(p, keys[i]);
        }
        return reached(c, p);
    }

    private static boolean reached(BlockCourses.Course c, FastPlayer p) {
        return c.goal.reached(new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ), p.onGround, p.sprinting, false, false, Medium.NONE, p.yaw));
    }

    private static int beam(BlockCourses.Course c) {
        Movement189 movement = new Movement189(c.world);
        List<State> layer = new ArrayList<State>();
        layer.add(new State(c.start.copy(), null, 0));
        for (int t = 0; t < MOST_TICKS && !layer.isEmpty(); t++) {
            Map<Long, State> next = new HashMap<Long, State>();
            movement.world(c.at(t));
            for (State s : layer) {
                for (int k = 0; k < 2 * AIR_KEYS.length; k++) {
                    int keys = AIR_KEYS[k >> 1] | ((k & 1) != 0 ? FastMovement.JUMP : 0);
                    if ((k & 1) != 0 && !s.player.onGround && !s.player.inWater && (s.player.medium & Movement189.MEDIUM_LAVA) == 0) {
                        continue;
                    }
                    int turns = AIR_KEYS[k >> 1] == 0 ? 0 : 8;
                    for (int turn = -turns; turn <= turns; turn++) {
                        FastPlayer p = s.player.copy();
                        p.yaw = -90.0F + turn * 7.5F;
                        movement.tick(p, keys);
                        if (reached(c, p)) {
                            if (TRACE) {
                                told(c, new State(p, s, keys));
                            }
                            return t + 1;
                        }
                        if (p.posY < Math.min(c.target[1], 0.0) - 2.0) {
                            continue;
                        }
                        State made = new State(p, s, keys);
                        double dx = c.target[0] - p.posX - 6.0 * p.motionX;
                        double dz = c.target[2] - p.posZ - 6.0 * p.motionZ;
                        made.rank = Math.hypot(Math.max(0.0, dx), dz) + 1.5 * Math.max(0.0, c.target[1] - p.posY);
                        next.merge(cell(p), made, (a, b) -> a.rank <= b.rank ? a : b);
                    }
                }
            }
            layer = new ArrayList<State>(next.values());
            if (layer.size() > WIDTH) {
                layer = thinned(layer);
            }
        }
        return 0;
    }

    private static List<State> thinned(List<State> all) {
        Map<Integer, List<State>> bands = new HashMap<Integer, List<State>>();
        for (State s : all) {
            bands.computeIfAbsent((int) Math.floor(s.player.posX) * 64 + (int) Math.floor(2.0 * s.player.posY), k -> new ArrayList<State>()).add(s);
        }
        List<State> out = new ArrayList<State>();
        for (List<State> band : bands.values()) {
            band.sort(Comparator.comparingDouble(s -> s.rank));
            out.addAll(band.subList(0, Math.min(band.size(), Math.max(200, WIDTH / bands.size()))));
        }
        return out;
    }

    private static long cell(FastPlayer p) {
        long out = Math.round(p.posX * 16.0);
        out = out * 1021 + Math.round(p.posY * 50.0);
        out = out * 1021 + Math.round(p.posZ * 8.0);
        out = out * 257 + Math.round(p.motionX * 32.0);
        out = out * 257 + Math.round(p.motionZ * 16.0);
        out = out * 257 + Math.round(p.motionY * 40.0);
        return out * 8 + (p.onGround ? 1 : 0) + (p.sprinting ? 2 : 0) + (p.jumpTicks > 0 ? 4 : 0);
    }

    private BlockCourseBench() {
    }
}
