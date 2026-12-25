package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

import static de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteShownInSlicesTest {

    private static final int ROWS = 2400;
    private static final int SHOWN = 300;

    private Application application;
    private InputData data;
    private BoxController boxes;
    private SimulationRunner runner;

    @Before
    public void open() throws Exception {
        application = new Application(new MediumWorldFakeSimulator(new World()), new FakeMinecraftAccess());
        application.setupUi();
        data = (InputData) field("inputData");
        boxes = (BoxController) field("boxController");
        runner = (SimulationRunner) field("runner");
        Field session = SaveController.class.getDeclaredField("sessionActive");
        session.setAccessible(true);
        session.set(field("saveController"), true);
        runner.setStartPosition(new Vec3dCore(0, 64, 0));
        for (int i = 0; i < ROWS; i++) data.getRows().add(row(i));
        application.runSimulation();
        assertEquals(ROWS + 1, boxes.size());
    }

    private static InputRow row(int i) {
        InputRow r = new InputRow();
        r.setKeyActive(InputRow.Key.W, i % 7 != 0);
        r.setKeyActive(InputRow.Key.JUMP, i % 13 == 0);
        r.setYaw((float) (i % 3 - 1));
        return r;
    }

    private Object field(String name) throws Exception {
        Field f = Application.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(application);
    }

    private void call(String name, Object... with) throws Exception {
        for (Method m : Application.class.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != with.length) continue;
            m.setAccessible(true);
            try {
                m.invoke(application, with);
            } catch (InvocationTargetException e) {
                throw (Exception) e.getCause();
            }
            return;
        }
        throw new NoSuchMethodException(name);
    }

    private void same() {
        SimulationRunner whole = new SimulationRunner(new MediumWorldFakeSimulator(new World()));
        whole.setStartPosition(new Vec3dCore(0, 64, 0));
        whole.setStartVelocity(runner.getStartVelocity());
        whole.setStartYaw(runner.getStartYaw());
        List<TickState> expected = whole.simulate(data);
        assertEquals(expected.size(), boxes.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals("tick " + i, expected.get(i).position.x, boxes.getState(i).position.x, 0.0);
            assertEquals("tick " + i, expected.get(i).position.z, boxes.getState(i).position.z, 0.0);
        }
    }

    @Test
    public void theRowsBehindARouteFollowInSlices() throws Exception {
        data.getRows().get(SHOWN).setKeyActive(InputRow.Key.S, true);
        call("onRouteShown", SHOWN);
        assertTrue(runner.isProgressiveActive());
        assertTrue(boxes.size() > SHOWN + 1 && boxes.size() < ROWS);
        for (int i = 0; i < 10_000 && runner.isProgressiveActive(); i++) call("tickProgressiveSimulation");
        assertFalse(runner.isProgressiveActive());
        same();
    }

    @Test
    public void whoNeedsTheWholePathGetsItAtOnce() throws Exception {
        data.getRows().get(SHOWN).setKeyActive(InputRow.Key.S, true);
        call("onRouteShown", SHOWN);
        call("tickProgressiveSimulation");
        call("finishProgressiveSimulationNow");
        same();
    }

    @Test
    public void anEditDuringTheSlicesLosesNothing() throws Exception {
        data.getRows().get(SHOWN).setKeyActive(InputRow.Key.S, true);
        call("onRouteShown", SHOWN);
        data.getRows().get(ROWS - 5).setKeyActive(InputRow.Key.S, true);
        call("onUserChange", ROWS - 5);
        call("finishProgressiveSimulationNow");
        same();
    }

    @Test
    public void aShorterRouteDuringTheSlicesReplacesThem() throws Exception {
        data.getRows().get(SHOWN).setKeyActive(InputRow.Key.S, true);
        call("onRouteShown", SHOWN);
        call("tickProgressiveSimulation");
        data.getRows().remove(SHOWN + 3);
        call("onRouteShown", SHOWN);
        assertTrue(runner.isProgressiveActive());
        call("finishProgressiveSimulationNow");
        same();
    }

    @Test
    public void editsOfALongTasFollowInSlicesToo() throws Exception {
        for (int i = ROWS; i < 2 * ROWS; i++) data.getRows().add(row(i));
        application.runSimulation();
        call("finishProgressiveSimulationNow");
        same();
        for (int row : new int[] {40, 900, 30}) {
            data.getRows().get(row).setKeyActive(InputRow.Key.S, true);
            call("onUserChange", row);
            assertTrue(runner.isProgressiveActive());
            assertTrue(boxes.size() > row + 100 && boxes.size() < row + 1000);
            call("tickProgressiveSimulation");
        }
        for (int i = 0; i < 10_000 && runner.isProgressiveActive(); i++) call("tickProgressiveSimulation");
        same();
    }
}
