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
        slack.patience = Long.MAX_VALUE;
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
    public void aRankingCutShortGoesOnAtTheNextCall() throws Exception {
        List<FastPlayer> way = way(LOOP);
        String whole = along(way).toString();
        ExactSlack slack = new ExactSlack();
        slack.patience = 0L;
        slack.follow(way, null, world, 2, () -> false);
        assertEquals(1.0, slack.worth(RUN, RUN + 45), 0.0);
        slack.patience = Long.MAX_VALUE;
        slack.follow(way, null, world, 2, () -> false);
        assertEquals(whole, slack.toString());
    }

    @Test
    public void aStretchTooSlowToRankIsNotTriedForEver() throws Exception {
        List<FastPlayer> way = way(LOOP);
        ExactSlack slack = new ExactSlack();
        slack.patience = 2_000_000L;
        slack.share = 0;
        int calls = 0;
        while (calls == 0 || !slack.settled() && calls < 200) {
            slack.follow(way, null, world, 1, () -> false);
            calls++;
        }
        assertTrue(slack.settled());
    }
}
