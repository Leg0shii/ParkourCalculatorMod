package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.route.model.Sines;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CoarseSineTest {

    private static final Sines.Kind[] KNOWN = {Sines.Kind.EXACT, Sines.Kind.COARSE, Sines.Kind.COARSE_CENTERED};
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final Vec3dCore START = new Vec3dCore(0.5, 0.0, 0.5);
    private static final Vec3dCore STILL = new Vec3dCore(0.0, -0.0784000015258789, 0.0);

    @After
    public void exactAgain() {
        Sines.use(Sines.Kind.EXACT);
    }

    @Test
    public void theModelTakesTheSineOfTheGame() {
        for (MovementRules rules : new MovementRules[]{MovementRules.V1_8_9, MovementRules.V1_12_2, MovementRules.V1_20_4, MovementRules.V1_21_3}) {
            for (Sines.Kind before : KNOWN) {
                for (Sines.Kind game : KNOWN) {
                    Sines.use(before);
                    assertTrue(rules + " from " + before + " to " + game, plays(rules, game));
                    assertEquals(rules + " from " + before, game, Sines.kind());
                }
            }
        }
    }

    @Test
    public void aSineNobodyKnowsIsAskedForEveryTime() {
        Sines.follow(rad -> new float[] {(float) StrictMath.sin(rad), (float) StrictMath.cos(rad)});
        assertEquals(Sines.Kind.ASKED, Sines.kind());
        assertEquals((float) StrictMath.sin(1.234F), Sines.sin(1.234F), 0.0F);
        assertEquals((float) StrictMath.cos(1.234F), Sines.cos(1.234F), 0.0F);
        Sines.follow(rad -> null);
        assertEquals(Sines.Kind.ASKED, Sines.kind());
        Sines.follow(rad -> sineAndCosine(Sines.Kind.COARSE, rad));
        assertEquals(Sines.Kind.COARSE, Sines.kind());
    }

    @Test
    public void theOwnProcessTakesTheSineWithTheWorld() throws IOException {
        Sines.use(Sines.Kind.COARSE_CENTERED);
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        RouteHelperWire.world(new DataOutputStream(sent), floor());
        Sines.use(Sines.Kind.EXACT);
        RouteHelperWire.world(new DataInputStream(new ByteArrayInputStream(sent.toByteArray())));
        assertEquals(Sines.Kind.COARSE_CENTERED, Sines.kind());
    }

    private static boolean plays(MovementRules rules, Sines.Kind game) {
        FastWorld world = floor().play(rules);
        MinecraftAccess access = as(MinecraftAccess.class, (proxy, method, args) -> {
            if (method.getName().equals("snapshotFastWorld")) return world;
            return method.getName().equals("sineAndCosine") ? sineAndCosine(game, (Float) args[0]) : null;
        });
        FastRoute route = FastRoute.build(access, new FastRoute.Start(START, STILL, 0.0F, null), new AABB(START, new Vec3dCore(1.5, 0.0, 9.5)),
                row -> Collections.emptyList(), 0, 20);
        FastSimulator sim = new FastSimulator(Movement189.on(world));
        sim.setStartPosition(START);
        sim.setStartVelocity(STILL);
        sim.resetToStart();
        return route.playsLikeTheGame(turning(sim, game), sim.saveCheckpoint(), new InputRow(), at -> Collections.emptyList(), 0);
    }

    private static Simulator turning(FastSimulator sim, Sines.Kind game) {
        return as(Simulator.class, (proxy, method, args) -> {
            Sines.Kind model = Sines.kind();
            Sines.use(game);
            try {
                return method.invoke(sim, args);
            } finally {
                Sines.use(model);
            }
        });
    }

    private static float[] sineAndCosine(Sines.Kind game, float rad) {
        Sines.Kind model = Sines.kind();
        Sines.use(game);
        try {
            return new float[] {Sines.sin(rad), Sines.cos(rad)};
        } finally {
            Sines.use(model);
        }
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
