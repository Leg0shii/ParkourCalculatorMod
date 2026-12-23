package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(Parameterized.class)
public class PlanMovesWorldsTest {

    private static final long WORK = 4_000_000L;

    @Parameterized.Parameters(name = "{0}")
    public static Object[] names() {
        return new Object[]{"step-over-a-lower-block", "step-from-beyond-the-edge", "step-in-the-first-tick", "narrow-floors", "step-after-a-fall", "start-without-fall-speed",
                "walk-onto-another-grip", "sneak-onto-slime", "wall-while-landing", "hang-beside-a-floor", "hang-while-passing-a-ladder", "start-on-the-line-of-a-roof", "jump-past-a-roof-and-step-up", "over-a-gap-in-the-floor",
                "two-steps-from-beyond-the-edge", "over-a-low-slab-against-its-side", "off-a-ladder-sideways", "sneak-twice-past-a-ladder", "climb-on-a-plate-beside-the-ladder",
                "climb-on-a-pane-over-the-ladder", "stop-at-a-wall-and-jump-along-it", "stop-at-a-wall-and-pass-its-corner", "bump-into-a-pane-beside-the-way", "hang-until-past-a-corner", "kick-out-of-the-water-onto-a-ladder",
                "wall-on-the-floor-then-wall-in-the-jump", "stop-at-a-wall-and-jump-back", "slide-along-a-wall-onto-the-floor",
                "brush-the-ladder-before-its-cell", "climb-the-side-of-a-trapdoor", "jump-weaker-past-two-corners", "change-faces-twice-in-one-climb"};
    }

    @Parameterized.Parameter
    public String name;

    private FastWorld world;
    private final FastPlayer start = new FastPlayer();
    private double[] goal;
    private int known;

    private void read() throws IOException, ReflectiveOperationException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(getClass().getResourceAsStream("/route/worlds/" + name + ".txt"), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] p = line.trim().split(" ");
                if (p[0].equals("WORLD")) {
                    double[] size = numbers(p, 1);
                    world = new FastWorld((int) size[0], (int) size[1], (int) size[2], (int) size[3], (int) size[4], (int) size[5]);
                } else if (p[0].equals("BLOCK")) {
                    world.set(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), BlockKind.of(p[4], Integer.parseInt(p[5]), Float.parseFloat(p[6]), numbers(p, 7)));
                } else if (p[0].equals("START")) {
                    for (int i = 1; i < p.length; i++) {
                        put(p[i].substring(0, p[i].indexOf('=')), p[i].substring(p[i].indexOf('=') + 1));
                    }
                } else if (p[0].equals("KEYS")) {
                    known++;
                } else if (p[0].equals("GOAL")) {
                    goal = numbers(p, 1);
                }
            }
        }
    }

    private static double[] numbers(String[] parts, int from) {
        double[] out = new double[parts.length - from];
        for (int i = 0; i < out.length; i++) {
            out[i] = Double.parseDouble(parts[from + i]);
        }
        return out;
    }

    private void put(String field, String value) throws ReflectiveOperationException {
        Field f = FastPlayer.class.getDeclaredField(field);
        f.setAccessible(true);
        if (f.getType() == double.class) {
            f.setDouble(start, Double.parseDouble(value));
        } else if (f.getType() == float.class) {
            f.setFloat(start, Float.parseFloat(value));
        } else if (f.getType() == int.class) {
            f.setInt(start, Integer.parseInt(value));
        } else if (f.getType() == boolean.class) {
            f.setBoolean(start, Boolean.parseBoolean(value));
        }
    }

    @Test
    public void landsAsSoonAsTheKnownRoute() throws Exception {
        read();
        lands(new PlanSearch.Config());
    }

    @Test
    public void landsWhenNoLongerRouteIsAskedFor() throws Exception {
        read();
        PlanSearch.Config config = new PlanSearch.Config();
        config.maxTicks = known;
        lands(config);
    }

    private void lands(PlanSearch.Config config) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, goal[0], goal[1], true, true));
        box.add(Constraint.range(Constraint.Field.Z, goal[2], goal[3], true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, goal[4]));
        config.maxWork = WORK;
        config.proves = true;
        PlanSearch.Result r = new PlanSearch(world, null, start.copy(), new ConstraintGoal(box, goal[4]), config).run();
        assertTrue(r.note, r.found);
        assertTrue("ticks " + r.ticks + " instead of " + known + ", " + r.note, r.ticks <= known);
        FastPlayer p = start.copy();
        Movement189 movement = new Movement189(world);
        for (int i = 0; i < r.ticks; i++) {
            p.yaw = r.yaws[i];
            movement.tick(p, r.keys[i]);
        }
        assertTrue(p.onGround);
        assertEquals(goal[4], p.posY, 1.0e-9);
        assertTrue(p.posX >= goal[0] && p.posX <= goal[1] && p.posZ >= goal[2] && p.posZ <= goal[3]);
    }
}
