package de.legoshi.parkourcalc.core.fastsim;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExactSlackTest {

    private static final int RUN = 60;
    private static final int LOOP = 40;
    private static final int AHEAD = FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP;

    private final FastWorld world = new FastWorld(-20, -10, -50, 20, 20, 50);

    @Before
    public void aLongFloor() {
        for (int x = -10; x <= 10; x++) {
            for (int z = -45; z <= 45; z++) world.set(x, 0, z, BlockKind.of("minecraft:stone", 0, 0.6F, new double[] {0, 0, 0, 1, 1, 1}));
        }
    }

    private List<FastPlayer> way(int loop) {
        Movement189 model = new Movement189(world);
        FastPlayer q = new FastPlayer();
        model.setPosition(q, 0.5, 1.0, -30.0);
        q.onGround = true;
        q.motionY = -0.0784000015258789;
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        out.add(q.copy());
        for (int t = 0; t < 2 * RUN + loop; t++) {
            boolean back = t >= RUN && t < RUN + loop / 2;
            q.yaw = back ? 180.0F : 0.0F;
            model.tick(q, AHEAD);
            out.add(q.copy());
        }
        return out;
    }

    private ExactSlack along(List<FastPlayer> way) throws Exception {
        ExactSlack slack = new ExactSlack();
        slack.follow(way, null, world, 2, () -> false);
        return slack;
    }

    @Test
    public void aLoopStandsOutAgainstAStraightRun() throws Exception {
        ExactSlack slack = along(way(LOOP));
        double loop = slack.worth(RUN, RUN + 45);
        assertTrue(slack.toString(), loop > 1.5 * slack.worth(0, 45));
        assertTrue(slack.toString(), loop > 1.5 * slack.worth(RUN + LOOP + 10, 2 * RUN + LOOP));
    }

    @Test
    public void aMissLowersAStretchUntilTheRouteChangesThere() throws Exception {
        ExactSlack slack = along(way(LOOP));
        double loop = slack.worth(RUN, RUN + 45);
        double run = slack.worth(0, 45);
        slack.missed(RUN, RUN + 45);
        slack.missed(0, 45);
        assertTrue(slack.worth(RUN, RUN + 45) < loop);
        double missed = slack.worth(0, 45);
        assertTrue(missed < run);
        slack.follow(way(LOOP - 4), null, world, 1, () -> false);
        assertEquals(missed, slack.worth(0, 45), 1.0e-9);
        assertTrue(slack.toString(), slack.worth(RUN, RUN + 45) > slack.worth(0, 45));
    }

    @Test
    public void theWorstStretchIsAskedFirstForFourLessThenTwoThenOne() throws Exception {
        ExactSlack slack = along(way(LOOP));
        ExactSlack.Spot worst = slack.take();
        assertTrue(slack.toString(), worst.from < RUN + LOOP && worst.to > RUN);
        assertEquals(4, worst.less);
        ExactSlack.Spot other = slack.take();
        assertTrue(other == null || other.overlap(worst.from, worst.to) < 0.2);
        slack.answered(worst, false, true);
        assertEquals(2, worst.less);
        slack.answered(worst, false, false);
        assertEquals(2, worst.less);
        slack.answered(worst, true, true);
        assertEquals(2, worst.less);
        slack.answered(worst, false, true);
        assertEquals(1, worst.less);
    }

    @Test
    public void aStretchIsLeftAloneAfterAllItsQuestions() throws Exception {
        ExactSlack slack = along(way(LOOP));
        int asked = 0;
        for (ExactSlack.Spot next = slack.take(); next != null && asked < 1000; next = slack.take(), asked++) slack.answered(next, false, true);
        assertTrue(asked > 6 && asked < 1000);
    }

    @Test
    public void runTicksAreAskedLateOnesFirstAndRefusedOnesNotAgain() {
        List<FastPlayer> way = new ArrayList<FastPlayer>();
        Movement189 model = new Movement189(world);
        FastPlayer q = way(0).get(0).copy();
        way.add(q.copy());
        for (int t = 0; t < 60; t++) {
            model.tick(q, t % 20 < 6 ? FastMovement.W | FastMovement.SPRINT : AHEAD);
            way.add(q.copy());
        }
        List<Integer> runs = ExactTimed.runs(way);
        assertTrue(runs.toString(), runs.size() >= 2);
        List<int[]> sets = ExactTimed.sets(way, place -> 0, 1);
        assertEquals((int) runs.get(runs.size() - 1), sets.get(0)[0]);
        String last = ExactTimed.place(way, runs.get(runs.size() - 1));
        List<int[]> rest = ExactTimed.sets(way, place -> place.equals(last) ? 1 : 0, 1);
        assertEquals((int) runs.get(runs.size() - 2), rest.get(0)[0]);
        assertEquals(way.size() - 1, ExactTimed.without(way, rest.get(0)).size());
    }
}
