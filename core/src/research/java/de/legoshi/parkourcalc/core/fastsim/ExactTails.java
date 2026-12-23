package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

final class ExactTails {

    private static final InputRow.Key[] KEYS = {InputRow.Key.W, InputRow.Key.S, InputRow.Key.A, InputRow.Key.D, InputRow.Key.JUMP, InputRow.Key.SNEAK, InputRow.Key.SPRINT};
    private static final int[] BITS = {FastMovement.W, FastMovement.S, FastMovement.A, FastMovement.D, FastMovement.JUMP, FastMovement.SNEAK, FastMovement.SPRINT};

    private ExactTails() {
    }

    private static List<InputRow> rows(int[] keys, float[] yaws, FastPlayer start) {
        List<InputRow> rows = new ArrayList<InputRow>();
        for (int t = 0; t < keys.length; t++) {
            InputRow row = new InputRow();
            for (int i = 0; i < KEYS.length; i++) row.setKeyActive(KEYS[i], (keys[t] & BITS[i]) != 0);
            row.setYaw(yaws[t]);
            row.setYawLocked(true);
            row.setSpeedAmplifier(start.speed);
            row.setSlownessAmplifier(start.slowness);
            row.setJumpBoostAmplifier(start.jumpBoost);
            rows.add(row);
        }
        return rows;
    }

    public static void main(String[] args) throws Exception {
        List<String> lines = new ArrayList<String>();
        for (String line : Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8)) if (!line.trim().isEmpty()) lines.add(line.trim());
        int[] keys = new int[lines.size()];
        float[] yaws = new float[keys.length];
        for (int t = 0; t < keys.length; t++) {
            String[] f = lines.get(t).split("\\s+");
            keys[t] = Integer.parseInt(f[0]);
            yaws[t] = Float.parseFloat(f[1]);
        }
        RouteBenchSuite.Problem p = ProofMain.load();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        AtomicReference<List<InputRow>> best = new AtomicReference<List<InputRow>>(rows(keys, yaws, start));
        ExactLane.Config config = new ExactLane.Config();
        config.climbs = false;
        config.longest = Integer.getInteger("pkc.route.exactLongest", 70);
        config.nanos = (long) (Double.parseDouble(System.getProperty("pkc.tails.seconds", "60")) * 1e9);
        config.tailNanos = (long) (Double.parseDouble(System.getProperty("pkc.tails.each", "8")) * 1e9);
        config.alone = Integer.getInteger("pkc.probe.threads", 2);
        config.freeNanos = Long.getLong("pkc.route.exactFreeMs", 12_000L) * 1_000_000L;
        config.nearNanos = Long.getLong("pkc.route.exactNearMs", 8_000L) * 1_000_000L;
        config.thinNanos = Long.getLong("pkc.route.exactThinMs", 24_000L) * 1_000_000L;
        long begin = System.nanoTime();
        config.bytes = Runtime.getRuntime().maxMemory() / 3;
        AtomicReference<ExactLane> lane = new AtomicReference<ExactLane>();
        config.door = (found, turned) -> {
            List<InputRow> rows = rows(found, turned, start);
            if (!lane.get().arrives(rows)) {
                System.out.println("TAILS replay failed " + rows.size());
                return false;
            }
            synchronized (best) {
                if (rows.size() >= best.get().size()) return false;
                best.set(rows);
            }
            System.out.println(String.format(java.util.Locale.ROOT, "TAILS %d at %.1f s", rows.size(), (System.nanoTime() - begin) / 1.0e9));
            return true;
        };
        lane.set(new ExactLane(p.timeline == null ? p.world : p.timeline[0], p.timeline, start, p.goal.region(), best::get, config));
        lane.get().run();
        System.out.println("TAILS from " + keys.length + " to " + best.get().size() + " " + lane.get().note());
        if (best.get().size() == keys.length || args.length < 2) return;
        StringBuilder out = new StringBuilder();
        for (InputRow row : best.get()) {
            int mask = 0;
            for (int i = 0; i < KEYS.length; i++) if (row.isKeyActive(KEYS[i])) mask |= BITS[i];
            out.append(mask).append(' ').append(row.getYaw()).append('\n');
        }
        Files.write(Paths.get(args[1]), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
