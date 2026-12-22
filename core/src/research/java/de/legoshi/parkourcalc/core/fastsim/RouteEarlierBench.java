package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteEarlier;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class RouteEarlierBench {

    private RouteEarlierBench() {
    }

    public static void main(String[] args) throws Exception {
        String[] segment = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8).trim().split("\\s+");
        int best = Integer.parseInt(args[1]);
        long budget = (long) (Double.parseDouble(args[3]) * 1.0e9);
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        int row = Integer.parseInt(segment[1]);
        if (args.length > 4) {
            swaps(tas, base, overrides, segment, row, best, args[2], budget, Paths.get(args[4]));
            System.exit(0);
        }
        for (String step : args[2].split(",")) {
            int back = Integer.parseInt(step);
            segment[1] = String.valueOf(row - back);
            RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, segment, 1);
            run(p, segment[0], row, back, best, budget);
        }
        System.exit(0);
    }

    private static void run(RouteBenchSuite.Problem p, String name, int row, int back, int best, long budget) throws Exception {
        FastPlayer start = start(p);
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        long began = System.nanoTime();
        StringBuilder steps = new StringBuilder();
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = best + back - (back == 0 ? 0 : 1);
        c.maxWork = Long.getLong("pkc.plan.work", 1_000_000_000L);
        c.cancelled = () -> System.nanoTime() - began > budget;
        c.onRoute = (keys, yaws) -> steps.append(String.format(Locale.ROOT, " %+d at %.1f", keys.length - back - best, (System.nanoTime() - began) / 1.0e9));
        PlanSearch.Result hit = new PlanSearch(world, p.timeline, start, p.goal, c).run();
        double seconds = (System.nanoTime() - began) / 1.0e9;
        String state = "";
        if (hit.found) {
            List<InputRow> rows = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
            boolean lands = rows != null && p.replays(rows);
            state = lands ? "ok" : "NO REPLAY";
            if (lands && back > 0) {
                RouteBenchSuite.saveRows(System.getProperty("pkc.earlier.out", "/tmp") + "/" + name + "-" + back + "." + hit.ticks, rows);
            }
        }
        System.out.println(String.format(Locale.ROOT, "ROW %s back %d start %s possible %s arrival %s %s | %.1f s%s | %s", name, back,
                p.start == null ? "" : start.onGround ? "ground" : (start.medium & Movement189.MEDIUM_LADDER) != 0 ? "ladder" : "air",
                hit.firstPossibleTick < 0 ? "none" : String.format(Locale.ROOT, "%+d", hit.firstPossibleTick - back - best),
                hit.found ? String.format(Locale.ROOT, "%+d", hit.ticks - back - best) : "-", state, seconds, steps, hit.covered ? String.format(Locale.ROOT, "%.1fM", hit.work / 1.0e6) : hit.note));
    }

    private static void swaps(SaveFile tas, FastWorld base, List<FastParityRun.OverrideRow> overrides, String[] segment, int row, int best, String steps, long budget, Path known) throws Exception {
        if (!Files.exists(known)) {
            int lead = 40;
            segment[1] = String.valueOf(row - lead);
            RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, segment, 1);
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            for (int i = 0; i < lead; i++) {
                if (p.patches != null) {
                    sim.setBlockPatches(p.patches.at(p.startRow + i));
                }
                sim.applyInput(p.reference.get(i));
                sim.tick();
            }
            FastPlayer from = sim.player().copy();
            from.speed = 0;
            from.slowness = 0;
            from.jumpBoost = 0;
            FastWorld[] worlds = p.timeline != null ? Arrays.copyOfRange(p.timeline, lead, p.timeline.length) : null;
            long began = System.nanoTime();
            PlanSearch.Config c = new PlanSearch.Config();
            c.maxTicks = best + 3;
            c.maxWork = 1_000_000_000L;
            boolean[] there = {false};
            c.cancelled = () -> there[0] || System.nanoTime() - began > 40_000_000_000L;
            c.onRoute = (keys, yaws) -> there[0] = keys.length <= best;
            PlanSearch.Result hit = new PlanSearch(worlds != null ? worlds[0] : p.world, worlds, from, p.goal, c).run();
            if (!hit.found) {
                System.out.println("SWAP " + segment[0] + " no route of " + best);
                return;
            }
            List<String> lines = new ArrayList<String>();
            for (int i = 0; i < hit.ticks; i++) {
                lines.add(hit.keys[i] + " " + hit.yaws[i]);
            }
            Files.write(known, lines, StandardCharsets.UTF_8);
        }
        List<String> route = Files.readAllLines(known, StandardCharsets.UTF_8);
        for (String step : steps.split(",")) {
            int back = Integer.parseInt(step);
            segment[1] = String.valueOf(row - back);
            RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, segment, 1);
            int[] keys = new int[back + route.size()];
            float[] yaws = new float[keys.length];
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            for (int i = 0; i < back; i++) {
                InputRow r = p.reference.get(i);
                if (p.patches != null) {
                    sim.setBlockPatches(p.patches.at(p.startRow + i));
                }
                keys[i] = keys(r);
                sim.applyInput(r);
                yaws[i] = sim.player().yaw;
                sim.tick();
            }
            FastPlayer here = sim.player();
            double[] was = tas.debug.get(row - 1).pos;
            double off = Math.max(Math.abs(here.posX - was[0]), Math.max(Math.abs(here.posY - was[1]), Math.abs(here.posZ - was[2])));
            if (off > 1.0e-9) {
                System.out.println("OFF " + segment[0] + " " + off + " after " + back);
            }
            for (int i = 0; i < route.size(); i++) {
                String[] f = route.get(i).split(" ");
                keys[back + i] = Integer.parseInt(f[0]);
                yaws[back + i] = Float.parseFloat(f[1]);
            }
            long began = System.nanoTime();
            StringBuilder said = new StringBuilder();
            RouteEarlier.Config c = new RouteEarlier.Config();
            c.threads = Integer.getInteger("pkc.probe.threads", 2);
            c.plans = !Boolean.getBoolean("pkc.probe.noPlans");
            c.cancelled = () -> System.nanoTime() - began > budget;
            c.onOffer = o -> said.append(String.format(Locale.ROOT, " %+d from -%d at %.1f", -o.sooner, o.rowsBack, (System.nanoTime() - began) / 1.0e9));
            FastWorld[] worlds = p.timeline != null ? p.timeline : new FastWorld[]{p.world};
            RouteEarlier search = new RouteEarlier(worlds, start(p), keys, yaws, back, p.goal, c);
            RouteEarlier.Offer offer = search.search();
            String lands = "";
            if (offer != null) {
                int[] k = search.keys(offer);
                float[] y = search.yaws(offer);
                List<InputRow> rows = new WaveRoute(worlds[0], p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(k, y);
                lands = rows != null && p.replays(rows) ? " ok" : " NO REPLAY";
                if (rows != null) {
                    RouteBenchSuite.saveRows(System.getProperty("pkc.earlier.out", "/tmp") + "/" + segment[0] + "-swap" + back + "." + k.length, rows);
                }
            }
            if (offer != null) {
                System.out.println("SKIP " + segment[0] + " " + search.skipped(offer) + " places");
                WaveRoute tail = search.changed(offer, new InputRow());
                List<InputRow> raw = tail.rows(offer.keys, offer.yaws);
                double[] was0 = tail.turns(raw);
                for (boolean quick : Boolean.getBoolean("pkc.probe.calm") ? new boolean[]{true, false} : new boolean[0]) {
                    long t0 = System.nanoTime();
                    tail.threads(4).calm(raw, quick);
                    List<InputRow> calm = tail.calmChoices.isEmpty() ? raw : tail.calmChoices.get(0);
                    System.out.println(String.format(Locale.ROOT, "CALM %s quick %b %s to %s, %d to %d ticks, %.1f s, lands %b", segment[0], quick, Arrays.toString(was0), Arrays.toString(tail.turns(calm)), raw.size(), calm.size(), (System.nanoTime() - t0) / 1.0e9, tail.lands(calm)));
                }
            }
            System.out.println(String.format(Locale.ROOT, "SWAP %s back %d%s%s | %.1f s | %s", segment[0], back, offer == null ? " nothing" : said.toString(), lands,
                    (System.nanoTime() - began) / 1.0e9, search.note().replace('\n', ' ')));
        }
    }

    private static int keys(InputRow row) {
        int out = 0;
        for (InputRow.Key key : InputRow.Key.values()) {
            if (row.isKeyActive(key)) {
                String name = key.name();
                out |= name.equals("W") ? FastMovement.W : name.equals("A") ? FastMovement.A : name.equals("S") ? FastMovement.S
                        : name.equals("D") ? FastMovement.D : name.equals("SPRINT") ? FastMovement.SPRINT : name.equals("SNEAK") ? FastMovement.SNEAK
                        : name.equals("JUMP") ? FastMovement.JUMP : 0;
            }
        }
        return out;
    }

    static FastPlayer start(RouteBenchSuite.Problem p) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        return start;
    }
}
