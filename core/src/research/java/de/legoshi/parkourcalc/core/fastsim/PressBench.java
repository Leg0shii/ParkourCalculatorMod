package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.ButtonRoutes;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class PressBench {

    private PressBench() {
    }

    public static void main(String[] a) throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(a[1]));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(a[2]);
        for (String line : Files.readAllLines(Paths.get(a[3]), StandardCharsets.UTF_8)) {
            one(RouteBenchSuite.problem(tas, base, overrides, line.trim().split("\\s+"), 1), Double.parseDouble(a[4]), Integer.parseInt(a[5]));
        }
        System.exit(0);
    }

    private static void one(RouteBenchSuite.Problem p, double seconds, int threads) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        long t0 = System.nanoTime();
        List<PressedBlocks> found = ButtonRoutes.buttons(w0, start, p.goal);
        System.out.println("CASE " + p.label + " own " + p.target + " start " + start.posX + " " + start.posY + " " + start.posZ + ", buttons "
                + found.stream().map(b -> Arrays.toString(b.button)).reduce("", String::concat) + String.format(Locale.ROOT, " in %.1f ms", (System.nanoTime() - t0) / 1e6));
        if (Boolean.getBoolean("btn.plain")) {
            PlanSearch.Config plan = new PlanSearch.Config();
            long end = System.nanoTime() + (long) (seconds * 1e9);
            plan.threads = threads;
            plan.maxWork = Long.MAX_VALUE / 4;
            plan.cancelled = () -> System.nanoTime() > end;
            long t1 = System.nanoTime();
            plan.onRoute = (keys, yaws) -> System.out.println(String.format(Locale.ROOT, "  plain %d at %.2fs", keys.length, (System.nanoTime() - t1) / 1e9));
            PlanSearch.Result r = new PlanSearch(w0, p.timeline, start, p.goal, plan).run();
            System.out.println(String.format(Locale.ROOT, "  plain %s %d, %.1fM work, %s", r.found, r.ticks, r.work / 1e6, r.note.substring(0, Math.min(200, r.note.length()))));
            return;
        }
        ButtonRoutes.Config c = new ButtonRoutes.Config();
        c.threads = threads;
        long until = System.nanoTime() + (long) (seconds * 1e9);
        c.cancelled = () -> System.nanoTime() > until;
        ButtonRoutes routes = new ButtonRoutes(w0, p.timeline, start, p.goal, c);
        ButtonAim.Pressed best = routes.run(found);
        System.out.println("  " + routes.note());
        if (best == null) {
            return;
        }
        show("found", best, start);
        c.cancelled = () -> false;
        ButtonAim.Pressed calm = routes.calm(best, 2_000_000_000L, threads);
        show("calm", calm, start);
        for (int more = 0; more <= Integer.getInteger("btn.more", 1); more++) {
            long t2 = System.nanoTime();
            ButtonAim.Pressed easy = routes.easier(calm, calm.keys.length + more, (long) (Double.parseDouble(System.getProperty("btn.easy", "4")) * 1e9), threads);
            System.out.println(String.format(Locale.ROOT, "  %.1fs %s", (System.nanoTime() - t2) / 1e9, routes.note().replaceAll(".*easier", "easier")));
            if (easy != null) {
                show("easier", easy, start);
                easy = routes.calm(easy, 1_500_000_000L, threads);
                show("easier calm", easy, start);
                System.out.println("  holds " + routes.holds(easy));
            }
        }
        System.out.println("  holds " + routes.holds(best) + " " + routes.holds(calm));
    }

    private static void show(String name, ButtonAim.Pressed r, FastPlayer start) {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "  %s: %d ticks, button %s, click %d, pitch %.1f, cost %.0f:", name, r.keys.length, Arrays.toString(r.press.button), r.click, r.pitch, r.cost));
        double last = start.yaw;
        for (int i = 0; i < r.keys.length; i++) {
            int k = r.keys[i];
            out.append(i == r.click ? " [" : " ").append((k & FastMovement.W) != 0 ? "W" : "").append((k & FastMovement.A) != 0 ? "A" : "").append((k & FastMovement.S) != 0 ? "S" : "")
                    .append((k & FastMovement.D) != 0 ? "D" : "").append((k & FastMovement.JUMP) != 0 ? "^" : "").append(String.format(Locale.ROOT, "%+.0f", Math.IEEEremainder(r.yaws[i] - last, 360.0))).append(i == r.click ? "]" : "");
            last = r.yaws[i];
        }
        System.out.println(out);
    }
}
