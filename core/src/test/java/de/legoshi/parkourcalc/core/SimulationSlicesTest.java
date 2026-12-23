package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static de.legoshi.parkourcalc.core.MediumWorldFakeSimulator.World;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SimulationSlicesTest {

    private static final int ROWS = 600;
    private static final int CHANGED = 120;

    private static InputData rows() {
        InputData data = new InputData();
        for (int i = 0; i < ROWS; i++) {
            InputRow r = new InputRow();
            r.setKeyActive(InputRow.Key.W, i % 7 != 0);
            r.setKeyActive(InputRow.Key.JUMP, i % 13 == 0);
            r.setKeyActive(InputRow.Key.A, i % 5 == 0);
            r.setYaw((float) (i % 3 - 1));
            data.getRows().add(r);
        }
        return data;
    }

    private static SimulationRunner runner(MediumWorldFakeSimulator simulator) {
        SimulationRunner runner = new SimulationRunner(simulator);
        runner.setStartPosition(new Vec3dCore(0, 64, 0));
        runner.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        return runner;
    }

    private static String text(List<TickState> path) {
        StringBuilder sb = new StringBuilder();
        for (TickState s : path) {
            sb.append(s.position.x).append(' ').append(s.position.y).append(' ').append(s.position.z).append(' ')
                    .append(s.velocity.x).append(' ').append(s.velocity.z).append(' ').append(s.yaw).append(' ').append(s.onGround).append('\n');
        }
        return sb.toString();
    }

    @Test
    public void slicesGiveTheSamePathAlsoWhenTheSimulatorIsUsedInBetween() {
        InputData data = rows();
        SimulationRunner whole = runner(new MediumWorldFakeSimulator(new World()));
        whole.simulate(data);
        MediumWorldFakeSimulator simulator = new MediumWorldFakeSimulator(new World());
        SimulationRunner sliced = runner(simulator);
        sliced.simulate(data);

        data.getRows().get(CHANGED).setKeyActive(InputRow.Key.S, true);
        List<TickState> expected = new ArrayList<>(whole.simulateFrom(CHANGED, data));
        sliced.beginProgressive(CHANGED, data, 30);
        assertTrue(sliced.isProgressiveActive());
        assertEquals(CHANGED + 31, sliced.getPath().size());
        int slices = 0;
        while (sliced.isProgressiveActive()) {
            simulator.restoreCheckpoint(sliced.getCheckpoint(slices));
            simulator.applyInput(data.getRows().get(0));
            simulator.tick();
            if (slices % 2 == 0) {
                sliced.stepProgressiveFor(0L);
            } else {
                sliced.stepProgressive(10);
            }
            slices++;
        }
        assertTrue(slices > 20);
        assertEquals(text(expected), text(sliced.getPath()));
    }

    @Test
    public void aChangeDuringTheSlicesStartsFromTheLastFinishedTick() {
        InputData data = rows();
        SimulationRunner sliced = runner(new MediumWorldFakeSimulator(new World()));
        sliced.simulate(data);
        data.getRows().get(CHANGED).setKeyActive(InputRow.Key.S, true);
        sliced.beginProgressive(CHANGED, data, 30);
        sliced.stepProgressiveFor(0L);
        int done = sliced.progressiveCompletedTicks();
        data.getRows().get(done + 50).setKeyActive(InputRow.Key.D, true);
        sliced.beginProgressive(Math.min(done, done + 50), data, 30);
        while (sliced.isProgressiveActive()) sliced.stepProgressiveFor(1_000_000L);
        SimulationRunner whole = runner(new MediumWorldFakeSimulator(new World()));
        assertEquals(text(whole.simulate(data)), text(sliced.getPath()));
    }
}
