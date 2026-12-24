package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.routesearch.RouteNear;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

final class NearSurvey {

    private static final int ROWS = 400;

    private NearSurvey() {
    }

    static void run(Supplier<ControllerBench.Rig> rigs, String name) {
        List<String> changes = new ArrayList<String>();
        for (String c : System.getProperty("pkc.ctl.survey").split(",")) {
            if (c.contains(":")) changes.add(c);
        }
        if (changes.isEmpty()) {
            for (int back : new int[]{1, 2, 4, 8}) for (double d : new double[]{0.5, -2, 5, -12, 30}) changes.add("nudge=" + back + ":" + d);
            for (double d : new double[]{0.05, -0.1, 0.2, -0.4, 0.7, -1.0}) changes.addAll(Arrays.asList("goalMove=" + d + ":0", "goalMove=0:" + d));
        }
        int bent = 0;
        int same = 0;
        double seconds = 0.0;
        for (String change : changes) {
            String[] part = change.split("=");
            System.clearProperty("pkc.ctl.nudge");
            System.clearProperty("pkc.ctl.goalMove");
            System.setProperty("pkc.ctl." + part[0], part[1]);
            ControllerBench.Rig rig = rigs.get();
            rig.change();
            RouteKeeper.Ask ask = rig.controller.endAsk();
            if (ask == null) {
                System.out.println("SURVEY " + name + " " + change + " | no start or goal");
                continue;
            }
            List<RouteKept> near = rig.controller.keeper().near(ask);
            RouteWay here = RouteWay.read(ask, rig.access, ROWS);
            RouteNear search = new RouteNear(here.base, here.timeline, here.start, ask.where);
            for (RouteKept k : near) {
                Checkpoint from = FastRoute.standing(here.base, k.start());
                List<InputRow> known = k.route().rows;
                int[] keys = new int[known.size()];
                float[] yaws = new float[known.size()];
                new WaveRoute(here.base, from, ask.where, null, ask.before).timeline(here.timeline).played(known, keys, yaws);
                search.add(here.player(from), keys, yaws, true);
            }
            long began = System.nanoTime();
            RouteMemory.Route out = search.bent();
            double took = (System.nanoTime() - began) / 1.0e9;
            seconds += took;
            if (out != null) bent++;
            if (out != null && out.keys.length <= search.expected()) same++;
            System.out.println(String.format(Locale.ROOT, "SURVEY %s %s | %s, %d known", name, change, search.note(), near.size()));
        }
        System.out.println(String.format(Locale.ROOT, "SURVEY %s: %d of %d bent, %d as short, %.2f s", name, bent, changes.size(), same, seconds));
    }
}
