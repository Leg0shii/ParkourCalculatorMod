package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlanCatchChainsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final int LIMIT = 50;

    private final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
    private final FastPlayer origin = new FastPlayer();

    private PlanWholeMap tower() {
        new Movement189(world).setPosition(origin, 0.5, 1.0, 0.5);
        origin.motionY = -0.0784000015258789;
        origin.onGround = true;
        for (int x = 0; x <= 2; x++) {
            world.set(x, 0, 0, STONE);
        }
        for (int y = 1; y <= 4; y++) {
            world.set(6, y, 0, STONE);
            world.set(5, y, 0, LADDER);
        }
        AABB goal = new AABB(new Vec3dCore(5.7, 5.0, -0.3), new Vec3dCore(7.3, 5.0, 1.3));
        PlanMap map = new PlanMap(world, origin, goal, false);
        return new PlanWholeMap(map, new PlanForward(map, LIMIT, () -> false), () -> false);
    }

    @Test
    public void aPlaceOfAShorterRouteGoesBeforeOneWithMoreWays() {
        PlanWholeMap whole = tower();
        FastPlayer end = origin.copy();
        end.posX = 6.5;
        end.posY = 5.0;
        WindowScene scene = new WindowScene(t -> world, new FastPlayer[]{origin, end});
        WindowRows.Target target = new WindowRows.Target(new double[]{5.7, 7.3, -0.3, 1.3});
        PlanCatchChains chains = new PlanCatchChains(scene, target, origin, whole, false, 1, () -> LIMIT + 1, () -> false);
        PlanTree tree = new PlanTree(whole.map, whole.forward.remaining(LIMIT), whole.forward.remainingWithoutLadders(LIMIT), LIMIT, whole.forward.climbs,
                new PlanDeadEnds(), new HashSet<PlanKey>(), grab -> false, 10, 1_000_000L, () -> false);
        tree.grow();
        List<PlanCandidate> ways = new ArrayList<PlanCandidate>();
        for (PlanDraft draft : tree.grabs) {
            WindowPlan plan = PlanCandidate.plan(draft, whole.map, scene);
            if (plan != null) {
                ways.add(new PlanCandidate(plan, draft, whole.map));
            }
        }
        Map<Double, List<PlanCandidate>> places = ways.stream().collect(Collectors.groupingBy(way -> whole.forward.height(way.grab)));
        assertTrue(places.size() > 1);
        double few = Collections.min(places.keySet(), Comparator.comparingInt(height -> places.get(height).size()));
        for (PlanCandidate way : ways) {
            chains.ask(way, whole.forward.height(way.grab) == few ? LIMIT - 2 : LIMIT);
        }
        chains.run(1_000_000_000L, true, false, (keys, yaws) -> false, () -> true);
        assertTrue(chains.toString(), chains.toString().contains(String.format(Locale.ROOT, " s, ladder %d at %.2f from %d ticks", places.get(few).get(0).grab.ladder, few, LIMIT - 2)));
    }

    @Test
    public void looksNoFurtherThanTheMapGoes() {
        PlanWholeMap whole = tower();
        assertEquals(LIMIT, whole.last());
        FastPlayer end = origin.copy();
        end.posX = 6.5;
        end.posY = 5.0;
        WindowScene scene = new WindowScene(t -> world, new FastPlayer[]{origin, end});
        WindowRows.Target target = new WindowRows.Target(new double[]{5.7, 7.3, -0.3, 1.3});
        PlanCatchChains chains = new PlanCatchChains(scene, target, origin, whole, false, 1, () -> LIMIT + 1, () -> false);
        PlanTree tree = new PlanTree(whole.map, whole.forward.remaining(LIMIT), whole.forward.remainingWithoutLadders(LIMIT), LIMIT, whole.forward.climbs,
                new PlanDeadEnds(), new HashSet<PlanKey>(), grab -> false, 10, 1_000_000L, () -> false);
        tree.grow();
        assertFalse(tree.grabs.isEmpty());
        for (PlanDraft draft : tree.grabs) {
            WindowPlan plan = PlanCandidate.plan(draft, whole.map, scene);
            if (plan != null) {
                chains.ask(new PlanCandidate(plan, draft, whole.map), LIMIT);
            }
        }
        long until = System.nanoTime() + 1_000_000_000L;
        chains.run(1_000_000_000L, true, false, (keys, yaws) -> false, () -> System.nanoTime() > until);
        assertTrue(chains.leads());
    }
}
