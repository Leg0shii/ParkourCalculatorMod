package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class UnknownEffectTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final Vec3dCore START = new Vec3dCore(0.5, 0.0, 0.5);
    private static final Vec3dCore STILL = new Vec3dCore(0.0, -0.0784000015258789, 0.0);

    @Test
    public void aBlindRowIsLeftToTheGameOnEveryVersion() {
        for (MovementRules rules : new MovementRules[]{MovementRules.V1_8_9, MovementRules.V1_12_2, MovementRules.V1_21_3}) {
            assertEquals(rules + " blind", false, plays(rules, MovementEffect.BLINDNESS));
            assertEquals(rules + " slow", true, plays(rules, MovementEffect.SLOWNESS));
            assertEquals(rules + " plain", true, plays(rules, null));
        }
    }

    private static boolean plays(MovementRules rules, MovementEffect effect) {
        FastWorld world = floor().play(rules);
        MinecraftAccess game = as(MinecraftAccess.class, (proxy, method, args) -> method.getName().equals("snapshotFastWorld") ? world : null);
        FastRoute route = FastRoute.build(game, new FastRoute.Start(START, STILL, 0.0F, null), new AABB(START, new Vec3dCore(1.5, 0.0, 9.5)),
                row -> Collections.emptyList(), 0, 20);
        FastSimulator sim = new FastSimulator(Movement189.on(world));
        sim.setStartPosition(START);
        sim.setStartVelocity(STILL);
        sim.resetToStart();
        InputRow row = new InputRow();
        if (effect != null) row.setEffectLevel(effect, 1);
        return route.playsLikeTheGame(blinded(sim), sim.saveCheckpoint(), row, at -> Collections.emptyList(), 0);
    }

    private static Simulator blinded(FastSimulator sim) {
        return as(Simulator.class, (proxy, method, args) -> {
            if (method.getName().equals("applyInput") && ((InputRow) args[0]).getEffectLevel(MovementEffect.BLINDNESS) > 0) {
                ((InputRow) args[0]).setKeyActive(InputRow.Key.SPRINT, false);
                sim.applyInput((InputRow) args[0]);
                ((InputRow) args[0]).setKeyActive(InputRow.Key.SPRINT, true);
                return null;
            }
            return method.invoke(sim, args);
        });
    }

    private static <T> T as(Class<T> port, InvocationHandler handler) {
        return port.cast(Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[]{port}, handler));
    }

    private static FastWorld floor() {
        FastWorld world = new FastWorld(-60, -4, -60, 60, 8, 60);
        for (int x = -60; x <= 60; x++) {
            for (int z = -60; z <= 60; z++) world.set(x, -1, z, STONE);
        }
        return world;
    }
}
