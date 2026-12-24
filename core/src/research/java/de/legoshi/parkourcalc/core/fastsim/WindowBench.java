package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.WindowProbe;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

final class WindowBench {

    private WindowBench() {
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p) {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        String known = System.getProperty("pkc.window.known");
        if (known != null) {
            return known(p, start, known);
        }
        int n = Math.min(p.target > 0 ? p.target : Integer.getInteger("pkc.window.ticks", 150), p.reference.size());
        int[] keys = new int[n];
        float[] yaws = new float[n];
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        for (int i = 0; i < n; i++) {
            InputRow row = p.reference.get(i);
            for (InputRow.Key key : InputRow.Key.values()) {
                keys[i] |= row.isKeyActive(key) ? OrderBench.bit(key.name()) : 0;
            }
            sim.applyInput(row);
            yaws[i] = sim.player().yaw;
            sim.tick();
        }
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        new WindowProbe(world, p.timeline, start, p.goal.region(), keys, yaws).run();
        return new RouteBenchSuite.Result();
    }

    private static RouteBenchSuite.Result known(RouteBenchSuite.Problem p, FastPlayer start, String path) {
        List<String> rows;
        try {
            rows = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            String[] row = rows.get(i).trim().split("\\s+");
            keys[i] = Integer.parseInt(row[0]);
            yaws[i] = Float.parseFloat(row[1]);
        }
        new WindowProbe(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, p.goal.region(), keys, yaws).run();
        return new RouteBenchSuite.Result();
    }
}
