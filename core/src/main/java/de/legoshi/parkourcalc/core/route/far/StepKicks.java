package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class StepKicks {

    private static final int KEYS = FastMovement.W | FastMovement.A | FastMovement.SPRINT | FastMovement.JUMP;
    private static final float ASIDE = 45.0F;
    private static final int LONGEST = 44;
    private static final int EVERY = 2;
    private static final int LONGEST_FLIGHT = 24;
    private static final int TARGETS = 6;
    private static final int LATER = 6;
    private static final double KICK = 0.3;
    private static final double[] LEADS = {0.0, 3.0, 6.0};
    private static final double INSET = 0.02;
    private static final double NEARLY = 1.0e-3;
    private static final double NEAR = 0.6;
    private static final int TRIES = 1200;
    private static final int MOVED = 2;
    private static final double TURNED = 12.0;

    private static final class Swim {
        private final double[] headings;
        private final int[] turns;
        private final double lead;

        private Swim(double lead, int[] turns, double... headings) {
            this.headings = headings;
            this.turns = turns;
            this.lead = lead;
        }

        private float yaw(int tick) {
            int part = 0;
            while (part < turns.length && tick >= turns[part]) {
                part++;
            }
            return (float) headings[part] + ASIDE;
        }

        private Swim moved(Random random) {
            double[] headings = this.headings.length > 2 ? this.headings.clone() : new double[]{this.headings[0], this.headings[1], this.headings[1]};
            int[] turns = this.turns.length > 1 ? this.turns.clone() : new int[]{this.turns[0], this.turns[0] + EVERY};
            double wide = TURNED * random.nextDouble();
            for (int i = 0; i < headings.length; i++) {
                headings[i] += random.nextBoolean() ? wide * random.nextGaussian() : 0.0;
            }
            for (int i = 0; i < turns.length; i++) {
                turns[i] = Math.max(i == 0 ? 0 : turns[i - 1], turns[i] + (random.nextBoolean() ? random.nextInt(2 * MOVED + 1) - MOVED : 0));
            }
            return new Swim(random.nextBoolean() ? lead : Math.max(0.0, lead + random.nextGaussian()), turns, headings);
        }
    }

    private static final class Kick {
        private final Swim swim;
        private final int ticks;
        private final int flight;
        private final double spare;

        private Kick(Swim swim, int ticks, int flight, double spare) {
            this.swim = swim;
            this.ticks = ticks;
            this.flight = flight;
            this.spare = spare;
        }

        private int total() {
            return ticks + flight;
        }
    }

    private static final class Flown {
        private Kick soonest;
        private Kick roomiest;
        private Kick nearest;

        private void takes(Kick kick, boolean lands, boolean dips) {
            if (!lands) {
                nearest = nearest == null || kick.spare > nearest.spare ? kick : nearest;
                return;
            }
            soonest = soonest == null || kick.total() < soonest.total() ? kick : soonest;
            boolean better = roomiest == null || kick.spare > roomiest.spare && kick.total() <= soonest.total() + LATER;
            roomiest = better && dips ? kick : roomiest;
        }
    }

    private final StepBoard board;
    private final Set<StepArrival> known = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<StepArrival, Boolean>()));

    StepKicks(StepBoard board) {
        this.board = board;
    }

    void searchSoaked() {
        for (StepArrival from = board.soaked(); from != null; from = board.soaked()) {
            search(from);
        }
    }

    void search(StepArrival from) {
        if (!from.player.onGround && board.worlds.wet(from) && known.add(from)) {
            new Search(from).run();
        }
    }

    private final class Search {
        private final StepArrival from;
        private final Movement189 movement;
        private final Map<StepLand.Node, List<StepMap.Step>> onward = new HashMap<StepLand.Node, List<StepMap.Step>>();
        private final Map<StepMap.Step, Kick[]> kept = new LinkedHashMap<StepMap.Step, Kick[]>();
        private final Map<StepLand.Node, Flown> flown = new LinkedHashMap<StepLand.Node, Flown>();

        private Search(StepArrival from) {
            this.from = from;
            this.movement = Movement189.on(board.worlds.at(from.tick));
        }

        private void run() {
            for (int first = 0; first < StepRuns.HEADINGS && !board.task.over(); first++) {
                FastPlayer p = from.player.copy();
                for (int turn = 0; turn < LONGEST && (turn == 0 || p.inWater); turn++) {
                    for (int then = 0; turn % EVERY == 0 && then < StepRuns.HEADINGS; then++) {
                        if (turn == 0 || then != first) {
                            swims(new Swim(0.0, new int[]{turn}, StepRuns.heading(first), StepRuns.heading(then)), p.copy(), turn, null);
                        }
                    }
                    board.worlds.tick(movement, p, from.tick + turn, KEYS, StepRuns.heading(first) + ASIDE);
                }
            }
            flown.forEach(this::closes);
            kept.forEach((step, kicks) -> board.steps.from(from.node).stream().filter(own -> own.to == step.to && !own.beside)
                    .forEach(own -> from.expected.merge(board.slot(own), kicks[0].total(), Math::max)));
            Map<Kick, Set<StepMap.Step>> leads = new LinkedHashMap<Kick, Set<StepMap.Step>>();
            kept.forEach((step, kicks) -> Arrays.stream(kicks).forEach(kick -> leads.computeIfAbsent(kick, k -> Collections.newSetFromMap(new IdentityHashMap<StepMap.Step, Boolean>())).add(step)));
            leads.forEach(this::plays);
            flown.forEach((to, own) -> Stream.of(own.soonest, own.roomiest).filter(Objects::nonNull).distinct().forEach(kick -> lands(kick, to)));
        }

        private void closes(StepLand.Node to, Flown own) {
            Random random = new Random(to.id);
            for (int i = 0; i < TRIES && own.soonest == null && own.nearest != null && own.nearest.spare > -NEAR && !board.task.over(); i++) {
                swims(own.nearest.swim.moved(random), from.player.copy(), 0, to);
            }
        }

        private void swims(Swim swim, FastPlayer p, int begin, StepLand.Node only) {
            for (int tick = begin; tick < LONGEST; tick++) {
                board.worlds.tick(movement, p, from.tick + tick, KEYS, swim.yaw(tick));
                if (p.onGround || !p.inWater) {
                    return;
                }
                if (p.collidedHorizontally && Math.abs(p.motionY - KICK) < NEARLY) {
                    kicks(swim, p, tick + 1, only);
                }
            }
        }

        private void kicks(Swim swim, FastPlayer p, int ticks, StepLand.Node only) {
            if (only != null) {
                flies(swim, swim.lead, p, ticks, only);
                return;
            }
            StepLand.Node pool = board.ground.under(p, board.worlds.at(from.tick + ticks - 1));
            if (pool == null || !pool.swims()) {
                return;
            }
            for (StepMap.Step step : onward.computeIfAbsent(pool, this::onward)) {
                Kick kick = kicked(p, step.to, swim, ticks);
                if (kick.spare < 0.0) {
                    flown.computeIfAbsent(step.to, k -> new Flown()).takes(kick, false, step.to.dips());
                } else {
                    keeps(step, kick);
                    for (double lead : LEADS) {
                        flies(swim, lead, p, ticks, step.to);
                    }
                }
            }
        }

        private void flies(Swim swim, double lead, FastPlayer kicked, int ticks, StepLand.Node to) {
            Flown own = flown.computeIfAbsent(to, k -> new Flown());
            FastPlayer p = kicked.copy();
            double misses = Double.MAX_VALUE;
            for (int tick = 0; tick < LONGEST_FLIGHT && !p.onGround; tick++) {
                int at = from.tick + ticks + tick;
                board.worlds.tick(movement, p, at, KEYS, toward(p, to, lead));
                if (to.dips() ? StepTrial.dip(board.ground.goal(to), to).soaks(p, board.worlds.at(at)) : board.ground.under(p, board.worlds.at(at)) == to) {
                    own.takes(new Kick(new Swim(lead, swim.turns, swim.headings), ticks, tick + 1, p.posY), true, to.dips());
                    return;
                }
                misses = Math.min(misses, misses(p, to));
            }
            if (own.soonest == null) {
                own.takes(new Kick(new Swim(lead, swim.turns, swim.headings), ticks, LONGEST_FLIGHT, -misses), false, to.dips());
            }
        }

        private void lands(Kick kick, StepLand.Node to) {
            int[] keys = new int[kick.total()];
            float[] yaws = new float[kick.total()];
            Arrays.fill(keys, KEYS);
            FastPlayer p = from.player.copy();
            for (int tick = 0; tick < kick.total(); tick++) {
                yaws[tick] = tick < kick.ticks ? kick.swim.yaw(tick) : toward(p, to, kick.swim.lead);
                board.worlds.tick(movement, p, from.tick + tick, KEYS, yaws[tick]);
            }
            board.plays(from, keys, yaws);
        }

        private List<StepMap.Step> onward(StepLand.Node pool) {
            return board.leading(pool).stream().filter(step -> !step.to.swims() && step.to != pool.dip && !step.beside).limit(TARGETS).collect(Collectors.toList());
        }

        private void keeps(StepMap.Step step, Kick kick) {
            Kick[] two = kept.computeIfAbsent(step, k -> new Kick[]{kick, kick});
            two[0] = kick.ticks < two[0].ticks || kick.ticks == two[0].ticks && kick.spare > two[0].spare ? kick : two[0];
            boolean late = two[1].ticks > two[0].ticks + LATER;
            two[1] = late || kick.spare > two[1].spare && kick.ticks <= two[0].ticks + LATER ? kick : two[1];
        }

        private void plays(Kick kick, Set<StepMap.Step> steps) {
            int[] keys = new int[kick.ticks];
            float[] yaws = new float[kick.ticks];
            Arrays.fill(keys, KEYS);
            for (int tick = 0; tick < kick.ticks; tick++) {
                yaws[tick] = kick.swim.yaw(tick);
            }
            FastPlayer p = board.worlds.plays(from, keys, yaws);
            StepLand.Node pool = board.ground.under(p, board.worlds.at(from.tick + kick.ticks - 1));
            if (pool != null) {
                StepArrival next = new StepArrival(from, pool, p, keys, yaws);
                next.toward = steps;
                board.takes(next);
            }
        }
    }

    private static double misses(FastPlayer p, StepLand.Node to) {
        double y = p.posY;
        if (p.motionY > 0.0 || to.dips() && y > to.height + 1.0 - StepBlocks.WET) {
            return Double.MAX_VALUE;
        }
        for (double vy = p.motionY; to.dips() && vy < 0.0; ) {
            vy = (vy + StepFlight.LEAP) * MovementRules.WATER_DRAG - MovementRules.WATER_GRAVITY;
            y += Math.min(vy, 0.0);
        }
        double least = to.dips() ? to.height - to.deep - StepBlocks.SOAKED : to.height;
        return HopRects.gap(HopRects.hull(to.rects), new double[]{p.posX, p.posX, p.posZ, p.posZ}) + Math.max(0.0, least - y);
    }

    private static float toward(FastPlayer p, StepLand.Node to, double lead) {
        double[] box = HopRects.hull(to.rects);
        double x = p.posX + lead * p.motionX;
        double z = p.posZ + lead * p.motionZ;
        double east = Math.max(box[0] + INSET, Math.min(box[1] - INSET, x)) - x;
        double south = Math.max(box[2] + INSET, Math.min(box[3] - INSET, z)) - z;
        boolean there = east == 0.0 && south == 0.0;
        return (float) Math.toDegrees(Math.atan2(there ? x - to.x : -east, there ? to.z - z : south)) + ASIDE;
    }

    private static Kick kicked(FastPlayer p, StepLand.Node to, Swim swim, int ticks) {
        double[] box = HopRects.hull(to.rects);
        double x = Math.max(box[0] - p.posX, Math.min(0.0, box[1] - p.posX));
        double z = Math.max(box[2] - p.posZ, Math.min(0.0, box[3] - p.posZ));
        double gap = Far.of(x, z);
        double speed = gap > 0.0 ? (x * p.motionX + z * p.motionZ) / gap : 0.0;
        double y = p.posY;
        double vy = p.motionY + StepFlight.LEAP;
        int tick = 0;
        for (; tick < LONGEST_FLIGHT && (gap > 0.0 || vy > 0.0); tick++) {
            speed += tick == 0 ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
            gap -= speed;
            speed *= tick == 0 ? MovementRules.WATER_DRAG : MovementRules.AIR_DRAG;
            y += vy;
            vy = StepFlight.falling(vy);
        }
        double spare = y - to.height + (to.dips() ? StepFlight.DIPS : 0.0);
        return new Kick(swim, ticks, tick, Math.min(spare, gap > 0.0 ? -gap : spare));
    }
}
