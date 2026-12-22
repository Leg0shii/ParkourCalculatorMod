package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import org.junit.Ignore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlanWholeWallsTest {

    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, new double[]{0, 0, 0, 1, 1, 1});
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[]{0, 0, 0, 1, 0.5, 1});
    private static final BlockKind POST = BlockKind.of("minecraft:post", 0, 0.6F, new double[]{0.375, 0, 0.375, 0.625, 1, 0.625});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 4, 0.6F, new double[]{0.875, 0, 0, 1, 1, 1});
    private static final int RUN = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
    private static final int LEAP = FastMovement.W | FastMovement.JUMP | FastMovement.SPRINT;
    private static final int LONGEST = 15;
    private static final long SPREAD = 7919L;
    private static final double RESTING = -0.0784000015258789;
    private static final double CLAMP = 0.005;
    private static final double BODY = 1.8;
    private static final double LOST = -1.0e3;
    private static final double NARROW = 3.0e-4;
    private static final double BACK = 2.0e-3;
    private static final Pattern OPEN = Pattern.compile("(\\d+) open");
    private static final Pattern UNSETTLED = Pattern.compile("unsettled (\\d+)");

    private static final class Scene {
        final FastWorld world = new FastWorld(-20, -10, -20, 30, 30, 20);
        final List<double[]> boxes = new ArrayList<double[]>();
        final List<String> blocks = new ArrayList<String>();

        Scene(String... blocks) {
            for (String block : blocks) {
                add(block.charAt(0), block.substring(1).split(","));
            }
        }

        private void add(char kind, String[] at) {
            add(kind, Integer.parseInt(at[0]), Integer.parseInt(at[1]), Integer.parseInt(at[2]));
        }

        void add(char letter, int x, int y, int z) {
            BlockKind kind = letter == 'S' ? STONE : letter == 'H' ? SLAB : letter == 'L' ? LADDER : POST;
            world.set(x, y, z, kind);
            blocks.add(letter + "" + x + "," + y + "," + z);
            double[] r = Arrays.copyOf(WindowScene.grown(kind.boxes, 0, x, z), 6);
            r[4] = y + kind.boxes[1];
            r[5] = y + kind.boxes[4];
            boxes.add(r);
        }

        double[] under(FastPlayer p) {
            for (double[] r : boxes) {
                if (Math.abs(r[5] - p.posY) < 1.0e-9 && holds(r, p)) {
                    return r;
                }
            }
            return null;
        }

        boolean hits(FastPlayer p) {
            for (double[] r : boxes) {
                if (r[4] < p.posY + BODY && r[5] > p.posY + 1.0e-9 && holds(r, p)) {
                    return true;
                }
            }
            return false;
        }

        double back(double at, int low) {
            for (double[] r : boxes) {
                if (Math.abs(r[low] - at) < 1.0e-4 || Math.abs(r[low + 1] - at) < 1.0e-4) {
                    return BACK;
                }
            }
            return 0.0;
        }

        private static boolean holds(double[] r, FastPlayer p) {
            return p.posX > r[0] && p.posX < r[1] && p.posZ > r[2] && p.posZ < r[3];
        }
    }

    private static final class Played {
        final Scene scene;
        final FastPlayer from;
        final Movement189 movement;
        final int least;
        final int most;
        final double dirX;
        final double dirZ;
        final int[] keys;
        final double[] headings;
        int ticks;
        double feet;
        FastPlayer end;

        Played(Scene scene, FastPlayer from, int longest, int least, int most, double way) {
            this.scene = scene;
            this.from = from;
            this.least = least;
            this.most = most;
            movement = new Movement189(scene.world);
            keys = new int[longest];
            headings = new double[longest];
            dirX = Math.rint(1.0e9 * Math.cos(way)) / 1.0e9;
            dirZ = Math.rint(1.0e9 * Math.sin(way)) / 1.0e9;
        }

        void step(FastPlayer p, int t) {
            p.yaw = (float) (headings[t] + (keys[t] == RUN ? 45.0 : 0.0));
            movement.tick(p, keys[t]);
        }

        private static boolean touches(FastPlayer p) {
            return p.collidedHorizontally && (p.medium & Movement189.MEDIUM_LADDER) == 0 && !(p.motionY > 0.117 && p.motionY < 0.118);
        }

        private static boolean stops(FastPlayer p) {
            return p.motionX != 0.0 && Math.abs(p.motionX) < CLAMP || p.motionZ != 0.0 && Math.abs(p.motionZ) < CLAMP;
        }

        boolean tries(Random random, double toX, double toZ, int shortest) {
            FastPlayer p = from.copy();
            double lean = 60.0 * (random.nextDouble() - 0.5);
            for (int t = 0; t < headings.length; t++) {
                if (random.nextInt(4) == 0) {
                    lean = 90.0 * (random.nextDouble() - 0.5);
                }
                headings[t] = Math.toDegrees(Math.atan2(p.posX - toX, toZ - p.posZ)) + lean;
                keys[t] = p.onGround && random.nextInt(2) == 0 ? LEAP : RUN;
                boolean stood = p.onGround;
                step(p, t);
                if (p.posY < -3.0) {
                    return false;
                }
                if (t + 1 >= shortest && p.onGround && !stood) {
                    ticks = t + 1;
                    feet = p.posY;
                    return true;
                }
            }
            return false;
        }

        double reached() {
            FastPlayer p = from.copy();
            int touched = 0;
            for (int t = 0; t < ticks; t++) {
                boolean over = p.onGround && scene.under(p) == null;
                if (stops(p)) {
                    return LOST;
                }
                step(p, t);
                touched += touches(p) ? 1 : 0;
                if (over && p.onGround || touched > most) {
                    return LOST;
                }
            }
            end = p;
            boolean landed = p.onGround && Math.abs(p.posY - feet) < 1.0e-9 && scene.under(p) != null;
            return landed && touched >= least ? dirX * p.posX + dirZ * p.posZ : LOST;
        }

        boolean climbs(Random random, int rounds) {
            double best = reached();
            for (int k = 0; k < rounds; k++) {
                double wide = 40.0 * Math.pow(2.0e-4, (double) k / rounds);
                double[] before = headings.clone();
                int at = random.nextInt(ticks);
                int to = random.nextBoolean() ? at + 1 : Math.min(ticks, at + 1 + random.nextInt(8));
                double by = wide * random.nextGaussian();
                for (int t = at; t < to; t++) {
                    headings[t] += by;
                }
                double now = reached();
                if (now >= best) {
                    best = now;
                } else {
                    System.arraycopy(before, 0, headings, 0, headings.length);
                }
            }
            return reached() > LOST;
        }

        boolean couldStayClear() {
            FastPlayer p = from.copy();
            for (int t = 0; t < ticks; t++) {
                FastPlayer before = p.copy();
                step(p, t);
                if (touches(p)) {
                    boolean alongX = p.motionX == 0.0;
                    return alongX != (p.motionZ == 0.0) && staysClear(t, alongX ? -before.motionX : 0.0, alongX ? 0.0 : -before.motionZ);
                }
            }
            return true;
        }

        private boolean staysClear(int last, double awayX, double awayZ) {
            FastPlayer p = from.copy();
            double heading = Math.toDegrees(Math.atan2(-awayX, awayZ));
            for (int t = 0; t <= last; t++) {
                p.yaw = (float) (heading + (keys[t] == RUN ? 45.0 : 0.0));
                movement.tick(p, keys[t]);
                if (touches(p)) {
                    return false;
                }
            }
            return true;
        }

        ConstraintGoal goal() {
            double[] top = scene.under(end);
            double x = scene.back(end.posX, 0);
            double z = scene.back(end.posZ, 2);
            return box(dirX > 0.0 ? Math.min(top[1] - NARROW, end.posX - x) : top[0], dirX < 0.0 ? Math.max(top[0] + NARROW, end.posX + x) : top[1],
                    dirZ > 0.0 ? Math.min(top[3] - NARROW, end.posZ - z) : top[2], dirZ < 0.0 ? Math.max(top[2] + NARROW, end.posZ + z) : top[3], feet);
        }
    }

    private static ConstraintGoal box(double lowX, double highX, double lowZ, double highZ, double y) {
        List<Constraint> box = new ArrayList<Constraint>();
        box.add(Constraint.range(Constraint.Field.X, lowX, highX, true, true));
        box.add(Constraint.range(Constraint.Field.Z, lowZ, highZ, true, true));
        box.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, y));
        return new ConstraintGoal(box, y);
    }

    private static PlanWhole.Config config(int ticks, int touches) {
        PlanWhole.Config config = new PlanWhole.Config();
        config.maxTicks = ticks;
        config.mostTouches = touches;
        config.onlyWithLadder = false;
        config.walls = true;
        return config;
    }

    private static void isPossible(String text, Scene scene, FastPlayer from, ConstraintGoal goal, int ticks, int touches) {
        isPossible(text, scene, from, goal, ticks, touches, false);
    }

    private static void isPossible(String text, Scene scene, FastPlayer from, ConstraintGoal goal, int ticks, int touches, boolean twice) {
        PlanWhole.Config config = config(ticks, touches);
        config.twoWalls = twice;
        PlanWhole.Misses misses = new PlanWhole(scene.world, null, from, goal, config).misses(ticks, () -> false);
        assertTrue("refused by misses: " + text, !misses.open.isEmpty() || misses.unsettled > 0 || misses.cut);
        List<String> notes = notes(scene, from, goal, ticks, touches, true, twice);
        assertTrue("refused by run: " + text + " " + notes, possible(notes));
    }

    private static List<String> notes(Scene scene, FastPlayer from, ConstraintGoal goal, int ticks, int touches, boolean walls, boolean twice) {
        PlanWhole.Config config = config(ticks, touches);
        config.twoWalls = twice;
        config.leastTicks = ticks;
        config.lands = false;
        config.walls = walls;
        return new PlanWhole(scene.world, null, from, goal, config).run().notes;
    }

    private static boolean possible(List<String> notes) {
        boolean possible = false;
        for (String note : notes) {
            possible |= note.contains("list cut") || count(OPEN, note) + count(UNSETTLED, note) > 0;
        }
        return possible;
    }

    private static boolean open(List<String> notes) {
        boolean open = false;
        for (String note : notes) {
            open |= note.contains("list cut") || count(OPEN, note) > 0;
        }
        return open;
    }

    private static int count(Pattern pattern, String note) {
        Matcher matcher = pattern.matcher(note);
        int sum = 0;
        while (matcher.find()) {
            sum += Integer.parseInt(matcher.group(1));
        }
        return sum;
    }

    private static FastPlayer standing(Scene scene, double x, double z) {
        FastPlayer from = new FastPlayer();
        new Movement189(scene.world).setPosition(from, x, 1.0, z);
        from.motionY = RESTING;
        from.onGround = true;
        return from;
    }

    private static int asks(long seed, int worlds, String kinds, int least, int most, int rounds) {
        int asked = 0;
        for (int k = 0; k < worlds; k++) {
            Random random = new Random(seed + SPREAD * k);
            Scene scene = new Scene();
            int run = random.nextInt(3);
            for (int x = 0; x <= run; x++) {
                scene.add('S', x, 0, 0);
            }
            for (int i = 2 + random.nextInt(6); i > 0; i--) {
                int x = random.nextInt(run + 6) - 1;
                int y = random.nextInt(4) == 0 ? 2 : random.nextInt(3) == 0 ? 1 : 0;
                int z = random.nextInt(6) - 2;
                if (z != 0 || x < 0 || x > run) {
                    scene.add(kinds.charAt(random.nextInt(kinds.length())), x, y, z);
                }
            }
            FastPlayer from = standing(scene, 0.2 + 0.6 * random.nextDouble(), 0.2 + 0.6 * random.nextDouble());
            Played played = new Played(scene, from, LONGEST, least, most, random.nextInt(3) == 0 ? 0.5 * Math.PI * random.nextInt(4) : 2.0 * Math.PI * random.nextDouble());
            if (!scene.hits(from) && lands(played, random) && played.climbs(random, rounds)) {
                isPossible(scene.blocks + " world " + k + " ticks " + played.ticks, scene, from, played.goal(), played.ticks, 1, most > 1);
                asked++;
            }
        }
        return asked;
    }

    private static int brakes(long seed, int worlds, int rounds) {
        int needed = 0;
        for (int k = 0; k < worlds; k++) {
            Random random = new Random(seed + SPREAD * k);
            int side = random.nextInt(4);
            int x = side == 0 ? 1 : side == 1 ? -1 : 0;
            int z = side == 2 ? 1 : side == 3 ? -1 : 0;
            Scene scene = new Scene("S0,0,0");
            for (int along = 0; along <= 5; along++) {
                scene.add('S', x + z * along, 1, z + x * along);
                scene.add('S', x + z * along, 2, z + x * along);
            }
            int gap = 2 + random.nextInt(3);
            scene.add('S', z * gap, 0, x * gap);
            double speed = 0.1 + 0.25 * random.nextDouble();
            double aside = 0.1 * (random.nextDouble() - 0.5);
            FastPlayer from = moving(scene, 0.2 + 0.6 * random.nextDouble(), 1.0, 0.2 + 0.6 * random.nextDouble(), x * speed + z * aside, RESTING, z * speed + x * aside, true);
            Played played = new Played(scene, from, LONGEST, 1, 1, Math.atan2(x, z) + 0.2 * random.nextGaussian());
            if (scene.hits(from) || !lands(played, random) || !played.climbs(random, rounds)) {
                continue;
            }
            List<String> without = notes(scene, from, played.goal(), played.ticks, 1, false, false);
            assertTrue(scene.blocks + " brakes " + k, possible(without));
            if (!open(without)) {
                isPossible(scene.blocks + " brakes " + k + " ticks " + played.ticks, scene, from, played.goal(), played.ticks, 1);
                needed++;
            }
        }
        return needed;
    }

    private static int brakesTwice(long seed, int worlds, int rounds) {
        int needed = 0;
        for (int k = 0; k < worlds; k++) {
            Random random = new Random(seed + SPREAD * k);
            int gap = 2 + random.nextInt(2);
            Scene scene = new Scene("S0,0,0", "S" + gap + ",0,0");
            for (int y = 1; y <= 2; y++) {
                for (int x = -1; x <= gap + 1; x++) {
                    scene.add('S', x, y, 1);
                }
                for (int z = -2; z <= 0; z++) {
                    scene.add('S', gap + 1, y, z);
                }
            }
            FastPlayer from = moving(scene, 0.2 + 0.4 * random.nextDouble(), 1.0, 0.2 + 0.6 * random.nextDouble(), 0.35 * gap + 0.2 * random.nextDouble(), RESTING, 0.5 + 0.2 * random.nextDouble(), true);
            Played played = new Played(scene, from, LONGEST, 2, 2, 2.0 * Math.PI * random.nextDouble());
            if (scene.hits(from) || !lands(played, random) || !played.climbs(random, rounds)) {
                continue;
            }
            if (!possible(notes(scene, from, played.goal(), played.ticks, 1, true, false))) {
                isPossible(scene.blocks + " brakes twice " + k + " ticks " + played.ticks, scene, from, played.goal(), played.ticks, 1, true);
                needed++;
            }
        }
        return needed;
    }

    private static boolean lands(Played played, Random random) {
        for (int k = 0; k < 200; k++) {
            double[] to = played.scene.boxes.get(random.nextInt(played.scene.boxes.size()));
            if (played.tries(random, 0.5 * (to[0] + to[1]), 0.5 * (to[2] + to[3]), 6 + random.nextInt(LONGEST - 6)) && played.reached() > LOST) {
                return true;
            }
        }
        return false;
    }

    private static int climbsTowers(long seed, int worlds, int most, int rounds) {
        int asked = 0;
        for (int k = 0; k < worlds; k++) {
            Random random = new Random(seed + SPREAD * k);
            int x = 2 + random.nextInt(2);
            int z = random.nextInt(3) - 1;
            Scene scene = new Scene("S0,0,0", "S" + x + ",0," + z, "S" + x + ",1," + z, "L" + (x - 1) + ",0," + z, "L" + (x - 1) + ",1," + z);
            if (random.nextBoolean()) {
                scene.add('S', x - 1, random.nextInt(3), z + 1);
            }
            FastPlayer from = standing(scene, 0.2 + 0.6 * random.nextDouble(), 0.2 + 0.6 * random.nextDouble());
            Played played = new Played(scene, from, LONGEST, 0, most, 2.0 * Math.PI * random.nextDouble());
            boolean found = false;
            for (int i = 0; i < 400 && !found && !scene.hits(from); i++) {
                found = played.tries(random, x + 0.5, z + 0.5, 6) && played.feet == 2.0 && played.reached() > LOST;
            }
            if (found && played.climbs(random, rounds)) {
                isPossible(scene.blocks + " world " + k + " ticks " + played.ticks, scene, from, played.goal(), played.ticks, 2);
                asked++;
            }
        }
        return asked;
    }

    @Test
    public void allowsPlayedJumpsWithoutAWall() {
        int asked = asks(1000L, 32, "SSSH", 0, 0, 800);
        assertTrue("asked " + asked, asked >= 20);
    }

    @Test
    public void allowsPlayedJumpsThatRunIntoOneWall() {
        int asked = asks(4000L, 60, "SSSP", 1, 1, 800);
        assertTrue("asked " + asked, asked >= 20);
    }

    @Test
    public void allowsStopsAtTwoWallsThatOneStopDoesNotReplace() {
        int needed = brakesTwice(11000L, 80, 700);
        assertTrue("needed " + needed, needed >= 3);
    }

    @Test
    public void allowsStopsAtAWallThatNothingElseReplaces() {
        int needed = brakes(9000L, 100, 700);
        assertTrue("needed " + needed, needed >= 5);
    }

    @Test
    public void allowsPlayedLadderTowers() {
        int asked = climbsTowers(7000L, 14, 1, 800);
        assertTrue("asked " + asked, asked >= 6);
    }

    private static FastPlayer moving(Scene scene, double x, double y, double z, double motionX, double motionY, double motionZ, boolean onGround) {
        FastPlayer from = standing(scene, x, z);
        new Movement189(scene.world).setPosition(from, x, y, z);
        from.motionX = motionX;
        from.motionY = motionY;
        from.motionZ = motionZ;
        from.onGround = onGround;
        from.sprinting = true;
        from.sprintingTicksLeft = 500;
        from.jumpMovementFactor = 0.025999999F;
        from.prevMoveForward = 1.0F;
        return from;
    }

    private static FastPlayer replayed(Scene scene, FastPlayer from, double endX, double endZ, String keys, double... headings) {
        Played played = new Played(scene, from, headings.length, 0, 1, 0.0);
        FastPlayer p = from.copy();
        for (int t = 0; t < headings.length; t++) {
            played.keys[t] = keys.charAt(t) == 'J' ? LEAP : RUN;
            played.headings[t] = headings[t];
            played.step(p, t);
        }
        assertTrue(p.onGround);
        assertEquals(endX, p.posX, 2.0e-3);
        assertEquals(endZ, p.posZ, 2.0e-3);
        return p;
    }

    private static void reduced(Scene scene, FastPlayer from, double endX, double endZ, int signX, int signZ, String keys, double... headings) {
        FastPlayer p = replayed(scene, from, endX, endZ, keys, headings);
        double[] top = scene.under(p);
        ConstraintGoal goal = box(signX > 0 ? p.posX : top[0], signX < 0 ? p.posX : top[1], signZ > 0 ? p.posZ : top[2], signZ < 0 ? p.posZ : top[3], p.posY);
        isPossible("reduced " + scene.blocks, scene, from, goal, headings.length, 1);
    }

    @Test
    public void allowsAWallThatCannotBeAvoided() {
        Scene scene = new Scene("S0,0,0", "S0,2,1");
        FastPlayer from = moving(scene, 0.722829698975622, 2.087889434191408, 0.6968047309465658, -0.15189527927095176, -0.039289308172685944, 0.38198132319632633, false);
        reduced(scene, from, 0.3013, 0.4310, 1, -1, "RRRRRR", -90.0, -145.78, -145.78, -145.78, -145.78, -145.78);
    }

    @Ignore("the relaxed problem carries on a speed under 0.005 that the game sets to zero")
    @Test
    public void allowsASpeedTheGameStops() {
        Scene scene = new Scene("S0,0,0");
        FastPlayer from = moving(scene, 0.25403296643946194, 1.0, 0.2686556817578648, 0.18216158174101338, RESTING, -0.004749807881138102, true);
        reduced(scene, from, 0.4619, 0.3961, 1, 1, "R", -11.41);
    }

    @Ignore("WindowRows.stepsBack demands support under a step the player takes over the gap")
    @Test
    public void allowsAStepAfterTheEdge() {
        Scene scene = new Scene("S0,0,0", "H-1,1,-1");
        FastPlayer from = moving(scene, 0.45615422264390676, 1.0, -0.155082371477961, -0.04899407713377019, RESTING, -0.1161305452730963, true);
        reduced(scene, from, 0.3, -0.6459, 1, -1, "RR", 154.51, 182.69);
    }

    @Ignore("PlanMap.START_SPILL is one cell, a diagonal needs two")
    @Test
    public void allowsAStepAcrossTheCellsOfTheStart() {
        Scene scene = new Scene("S0,0,0", "H1,1,0");
        FastPlayer from = moving(scene, 0.49282436541503494, 1.0, 0.23201795853197565, 0.15111122703946758, RESTING, -0.04489179230968298, true);
        reduced(scene, from, 0.7032, 0.0714, 1, -1, "R", -152.91);
    }

    @Test
    public void allowsAGoalReachedBeforeLeavingTheOldBlock() {
        Scene scene = new Scene("S0,0,0", "P-1,0,0");
        FastPlayer from = moving(scene, 0.11596628479375128, 1.0, 0.6980367960324565, -0.07021860294558024, RESTING, 0.010390867888860011, true);
        FastPlayer p = replayed(scene, from, -0.3201, 0.7620, "RR", 81.74, 81.60);
        isPossible("reduced " + scene.blocks, scene, from, box(-0.925, p.posX, p.posZ, 0.925, 1.0), 2, 1);
    }

    @Ignore("PlanReach.moved keeps the spill of a cell set that was clipped, reachable cells go missing")
    @Test
    public void allowsTwoLowJumpsAcrossAGap() {
        Scene scene = new Scene("S0,0,0", "S2,0,0", "S0,3,0");
        FastPlayer from = standing(scene, 0.5287679943193433, 0.4162816431108404);
        reduced(scene, from, 2.4117, 0.3701, 1, -1, "JRRJRR", -92.17659317120597, -90.5651593594647, -90.5712895840206, -90.56987882458266, -90.9228568193589, -90.56533410041753);
    }

    @Ignore("PlanReach.duck wants the player under the ceiling after the tick, the sweep only grazes its corner")
    @Test
    public void allowsAJumpCutShortByTheCornerOfACeiling() {
        Scene scene = new Scene("S2,0,1", "S2,3,0");
        FastPlayer from = moving(scene, 1.4063821249686028, 1.0, 1.2999933580772833, 0.124620842196544, RESTING, 0.055370073148651534, true);
        reduced(scene, from, 1.9297, 1.8026, 1, 1, "JR", -38.41369633586371, -38.394770678755286);
    }

    @Test
    public void allowsAStopInACorner() {
        Scene scene = new Scene("S0,0,0", "S0,2,1", "S-1,1,0");
        FastPlayer from = moving(scene, 0.5559362308937983, 1.301993340044973, 0.5557168051682053, -0.3552726961748505, 0.16879683968715442, 0.17511587207308008, false);
        reduced(scene, from, 0.7361, 0.6065, 1, -1, "RRRRRRR", 204.8923673753926, -102.20239805202002, -101.85974674353794, -102.03552254241066, -102.19482441778835, -102.20578265623801, -102.18933140500742);
    }
}
