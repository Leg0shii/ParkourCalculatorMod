package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteFewTurns;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

public final class FewTurnsBench {

    private FewTurnsBench() {
    }

    public static void main(String[] args) throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        String[] f = Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments"))).get(0).trim().split("\\s+");
        RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, f, 1);
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        long nanos = Long.getLong("pkc.few.ms", 200L) * 1_000_000L;
        float yaw = ((FastSimulator.State) p.start).player.yaw;
        for (String path : args) {
            List<InputRow> rows = RouteBenchSuite.loadRows(path);
            WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            String saved = path + ".calm";
            if (Boolean.getBoolean("pkc.few.calm")) {
                if (Files.exists(Paths.get(saved))) {
                    rows = RouteBenchSuite.loadRows(saved);
                } else {
                    List<InputRow> calm = wave.threads(2).calm(rows, Boolean.getBoolean("pkc.few.quick"));
                    System.out.println(path + " " + wave.calmNote);
                    rows = calm == null ? rows : calm;
                    RouteBenchSuite.saveRows(saved, rows);
                }
            }
            System.out.println(path + " replays " + p.replays(rows) + " lands " + wave.lands(rows));
            for (int i = 0; i < Integer.getInteger("pkc.few.runs", 4); i++) {
                long began = System.nanoTime();
                List<InputRow> out = RouteFewTurns.fewer(world, p.timeline, p.start, p.goal, rows, nanos, () -> false);
                double took = (System.nanoTime() - began) / 1e6;
                show(yaw, "  before", rows, 0.0, true);
                if (out == null) {
                    System.out.printf(Locale.ROOT, "  null in %.0f ms%n", took);
                } else {
                    show(yaw, "  after ", out, took, p.replays(out) && wave.lands(out));
                    if (Boolean.getBoolean("pkc.few.dump")) {
                        StringBuilder sb = new StringBuilder("   ");
                        for (int t = 0; t < out.size(); t++) {
                            sb.append(String.format(Locale.ROOT, " %.2f>%.2f", rows.get(t).getYaw() == null ? 0f : rows.get(t).getYaw(),
                                    out.get(t).getYaw() == null ? 0f : out.get(t).getYaw()));
                        }
                        System.out.println(sb);
                    }
                }
            }
        }
        System.exit(0);
    }

    private static double[] measure(float from, List<InputRow> rows) {
        double sum = 0.0;
        double most = 0.0;
        int turns = 0;
        float yaw = from;
        float[] yaws = new float[rows.size()];
        for (int t = 0; t < rows.size(); t++) {
            float before = yaw;
            Float turn = rows.get(t).getYaw();
            if (turn != null) {
                yaw = rows.get(t).isYawLocked() ? turn : yaw + turn;
            }
            double d = Math.abs(Math.IEEEremainder(yaw - before, 360.0));
            turns += yaw != before ? 1 : 0;
            sum += d;
            most = Math.max(most, d);
            yaws[t] = yaw;
        }
        return new double[]{turns, sum, most, TurnSmooth.watch(from, yaws)};
    }

    private static void show(float yaw, String what, List<InputRow> rows, double took, boolean lands) {
        double[] m = measure(yaw, rows);
        System.out.printf(Locale.ROOT, "%s ticks %d turns %.0f sum %.1f largest %.1f watch %.2f lands %b in %.0f ms%n", what, rows.size(), m[0], m[1],
                m[2], m[3], lands, took);
    }
}
