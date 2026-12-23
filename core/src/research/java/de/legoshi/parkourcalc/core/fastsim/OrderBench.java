package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.PlanTally;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.function.BiConsumer;

final class OrderBench {

    private static final String GIVEN = System.getProperty("pkc.orders.given", "");
    private static final String OFFERED = System.getProperty("pkc.orders.offered", "");

    private OrderBench() {
    }

    static void prepare(RouteBenchSuite.Problem p, PlanSearch.Config c) {
        c.ownOrders = !"false".equals(System.getProperty("pkc.orders.own"));
        if (Boolean.getBoolean("pkc.orders.tally")) {
            c.tally = new PlanTally();
        }
        for (String name : GIVEN.split(",")) {
            if (name.equals("human")) {
                c.given.add(human(p));
            } else if (!name.isEmpty()) {
                rows(name.replace("{label}", p.label), (keys, yaws) -> c.given.add(new PlanSearch.Given(keys, yaws)));
            }
        }
    }

    static void offer(PlanSearch search) {
        for (String name : OFFERED.split(",")) {
            if (!name.isEmpty()) {
                rows(name, search::offer);
            }
        }
    }

    static void report(PlanSearch.Config c) {
        if (c.tally != null) {
            System.out.print(c.tally.describe());
        }
    }

    private static PlanSearch.Given human(RouteBenchSuite.Problem p) {
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        int n = Math.max(0, p.target);
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int i = 0; i < n; i++) {
            InputRow row = p.reference.get(i);
            for (InputRow.Key key : InputRow.Key.values()) {
                keys[i] |= row.isKeyActive(key) ? bit(key.name()) : 0;
            }
            if (p.patches != null) {
                sim.setBlockPatches(p.patches.at(p.startRow + i));
            }
            sim.applyInput(row);
            yaws[i] = sim.player().yaw;
            sim.tick();
        }
        return new PlanSearch.Given(keys, yaws);
    }

    private static void rows(String path, BiConsumer<int[], float[]> known) {
        try {
            List<String> lines = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
            int[] keys = new int[lines.size()];
            float[] yaws = new float[keys.length];
            for (int i = 0; i < keys.length; i++) {
                String[] parts = lines.get(i).split(" ");
                for (String name : parts[0].split("\\+")) {
                    keys[i] |= bit(name);
                }
                yaws[i] = Float.parseFloat(parts[1]);
            }
            known.accept(keys, yaws);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static int bit(String name) {
        return name.equals("W") ? FastMovement.W : name.equals("A") ? FastMovement.A : name.equals("S") ? FastMovement.S : name.equals("D") ? FastMovement.D
                : name.equals("SPRINT") ? FastMovement.SPRINT : name.equals("SNEAK") ? FastMovement.SNEAK : name.equals("JUMP") ? FastMovement.JUMP : 0;
    }
}
