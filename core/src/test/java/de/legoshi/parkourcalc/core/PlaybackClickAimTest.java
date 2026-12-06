package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.sim.SimulationRunner;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.Settings;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlaybackClickAimTest {

    private static final long MS = 1_000_000L;

    private long now = 1_000 * MS;

    private PlaybackController controller(FakePlaybackBridge bridge, Settings settings) {
        InputData data = new InputData();
        for (int t = 0; t < 4; t++) {
            InputRow row = new InputRow();
            if (t == 1) {
                row.setYaw(30f);
                row.setPitch(20f);
            }
            data.getRows().add(row);
        }
        settings.replayStartDelayTicks = 0;
        PlaybackController pc = new PlaybackController(data, new SimulationRunner(new FakeSimulator()), settings);
        pc.setBridge(bridge);
        pc.setClock(() -> now);
        return pc;
    }

    private void tickUntil(PlaybackController pc, int tick) {
        for (int i = 0; i < 10 && pc.currentTick() != tick; i++) {
            pc.tick();
            if (pc.currentTick() != tick) pc.postTick();
            now += 50 * MS;
        }
        assertEquals(tick, pc.currentTick());
    }

    @Test
    public void theHeadKeepsLastTicksYawWhereTheGameAimsClicksWithIt() {
        FakePlaybackBridge bridge = new FakePlaybackBridge();
        PlaybackController pc = controller(bridge, new Settings());
        pc.setClickAimsWithLastTickYaw(true);
        pc.start();
        tickUntil(pc, 1);
        assertEquals(30f, bridge.yaw, 0f);
        assertEquals(0f, bridge.headYaw, 0f);
        tickUntil(pc, 2);
        assertEquals(30f, bridge.headYaw, 0f);
    }

    @Test
    public void theHeadTakesThisTicksYawWhereTheGameAimsWithTheCurrentYaw() {
        FakePlaybackBridge bridge = new FakePlaybackBridge();
        PlaybackController pc = controller(bridge, new Settings());
        pc.start();
        tickUntil(pc, 1);
        assertEquals(30f, bridge.headYaw, 0f);
    }

    @Test
    public void theExactCameraShowsTheTicksYawAndPitchWithoutEasing() {
        FakePlaybackBridge bridge = new FakePlaybackBridge();
        Settings settings = new Settings();
        settings.exactReplayCamera = true;
        settings.yawFlickSpeed = Settings.MIN_YAW_FLICK_SPEED;
        settings.pitchFlickSpeed = Settings.MIN_YAW_FLICK_SPEED;
        PlaybackController pc = controller(bridge, settings);
        pc.start();
        tickUntil(pc, 1);
        pc.postTick();
        assertEquals(30f, bridge.yaw, 0f);
        assertEquals(60f, bridge.pitch, 0f);
        pc.renderFrame();
        now += 10 * MS;
        pc.renderFrame();
        assertEquals(30f, bridge.yaw, 0f);
        assertEquals(60f, bridge.pitch, 0f);
    }

    @Test
    public void theEasedCameraRestoresTheShownViewAfterTheTick() {
        FakePlaybackBridge bridge = new FakePlaybackBridge();
        PlaybackController pc = controller(bridge, new Settings());
        pc.start();
        tickUntil(pc, 1);
        pc.postTick();
        assertEquals(0f, bridge.yaw, 0f);
    }

    @Test
    public void pitchEasesAtItsOwnRate() {
        FakePlaybackBridge bridge = new FakePlaybackBridge();
        Settings settings = new Settings();
        settings.yawFlickSpeed = 1.0e6f;
        settings.pitchFlickSpeed = 100f;
        PlaybackController pc = controller(bridge, settings);
        pc.start();
        tickUntil(pc, 1);
        pc.postTick();
        pc.renderFrame();
        now += 50 * MS;
        pc.renderFrame();
        assertEquals(30f, bridge.yaw, 1.0e-3f);
        assertEquals(45f, bridge.pitch, 1.0e-3f);
        assertTrue(bridge.pitch < 60f);
    }
}
