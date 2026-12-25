package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

final class StepRuns {

    static final int RUN = FastMovement.W | FastMovement.SPRINT;
    static final int CREEP = FastMovement.W | FastMovement.SNEAK;
    static final int HEADINGS = 24;
    private static final int HANGS = 256;
    private static final int PLACES = 2;
    private static final float ASIDE = 45.0F;
    private static final int LONGEST = 48;
    private static final int EVERY = 2;
    private static final double DEEPEST = 24.0;
    private static final double TURNS_ABOVE = 12.0;
    private static final double AHEAD = 4.0;
    private static final double PER_TICK = 0.28;

    private static final class Run {
        private int ticks;
        private final int turn;
        private final float firstYaw;
        private final int firstKeys;
        private final float yaw;
        private final int keys;
        private double speed;

        private Run(int turn, float firstYaw, int firstKeys, float yaw, int keys) {
            this.turn = turn;
            this.firstYaw = firstYaw;
            this.firstKeys = firstKeys;
            this.yaw = yaw;
            this.keys = keys;
        }
    }

    private static final class Ends {
        private Run soonest;
        private Run fastest;
        private Run closest;
        private double off = Double.MAX_VALUE;
        private final RouteChainMap.Node next;

        private Ends(RouteChainMap.Node next) {
            this.next = next;
        }

        private void offer(Run run, FastPlayer p) {
            double away = next == null ? Double.MAX_VALUE : run.ticks + Math.hypot(next.x - p.posX - AHEAD * p.motionX, next.z - p.posZ - AHEAD * p.motionZ) / PER_TICK;
            if (away < off) {
                off = away;
                closest = run;
            }
            if (soonest == null || run.ticks < soonest.ticks || run.ticks == soonest.ticks && run.speed > soonest.speed) {
                soonest = run;
            }
            if (fastest == null || run.speed > fastest.speed) {
                fastest = run;
            }
        }
    }

    private final StepBoard board;
    private final Set<StepArrival> known = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<StepArrival, Boolean>()));

    StepRuns(StepBoard board) {
        this.board = board;
    }

    static float heading(int i) {
        return i * 360.0F / HEADINGS - 180.0F;
    }

    void search(StepArrival from) {
        FastPlayer p = from.player;
        boolean wet = board.worlds.wet(from);
        boolean jumps = p.onGround && !wet;
        if (jumps && from.crowd > 1 || !known.add(from)) {
            return;
        }
        boolean hangs = !from.node.stands() && from.node.ladder >= 0 && !p.onGround;
        PlanLadder ladder = hangs ? board.map.map.ladders[from.node.ladder] : null;
        int ownX = hangs ? ladder.x : (int) Math.floor(p.posX);
        int ownZ = hangs ? ladder.z : (int) Math.floor(p.posZ);
        int[] styles = wet ? new int[]{RUN, RUN | FastMovement.JUMP} : hangs ? new int[]{RUN, RUN | HANGS} : new int[]{RUN};
        Map<Object, Ends> found = new HashMap<Object, Ends>();
        for (int style : styles) {
            for (int i = 0; i < HEADINGS && !board.task.over(); i++) {
                fan(from, heading(i), style, styles, jumps, ownX, ownZ, found);
            }
        }
        for (Ends ends : found.values()) {
            plays(from, ends.soonest, jumps);
            if (ends.fastest != ends.soonest) {
                plays(from, ends.fastest, jumps);
            }
            if (ends.closest != null && ends.closest != ends.soonest && ends.closest != ends.fastest) {
                plays(from, ends.closest, jumps);
            }
        }
    }

    private void fan(StepArrival from, float firstYaw, int firstKeys, int[] styles, boolean jumps, int ownX, int ownZ, Map<Object, Ends> found) {
        FastPlayer p = from.player.copy();
        FastPlayer q = from.player.copy();
        Movement189 movement = new Movement189(board.worlds.at(from.tick));
        for (int tick = 0; tick < LONGEST; tick++) {
            if (tick == 0 && !jumps) {
                q.copyFrom(p);
                flies(from, movement, q, new Run(0, firstYaw, firstKeys, firstYaw, firstKeys), ownX, ownZ, found);
            }
            for (int style : tick > 0 && tick % EVERY == 0 ? styles : new int[0]) {
                for (int k = 0; k < HEADINGS; k++) {
                    q.copyFrom(p);
                    flies(from, movement, q, new Run(tick, firstYaw, firstKeys, heading(k), style), ownX, ownZ, found);
                }
            }
            int keys = pressed(firstKeys, p, tick == 0 && jumps);
            board.worlds.tick(movement, p, from.tick + tick, keys, faces(keys, firstYaw));
            if (p.onGround || p.posY < from.player.posY - TURNS_ABOVE) {
                return;
            }
        }
    }

    private void flies(StepArrival from, Movement189 movement, FastPlayer p, Run run, int ownX, int ownZ, Map<Object, Ends> found) {
        for (int tick = run.turn; tick < LONGEST && p.posY >= from.player.posY - DEEPEST; tick++) {
            int keys = pressed(run.keys, p, false);
            board.worlds.tick(movement, p, from.tick + tick, keys, faces(keys, run.yaw));
            FastWorld world = board.worlds.at(from.tick + tick);
            boolean own = !p.onGround && (int) Math.floor(p.posX) == ownX && (int) Math.floor(p.posZ) == ownZ;
            RouteChainMap.Node node = own ? null : board.ground.under(p, world);
            boolean dries = p.onGround && board.worlds.wet(from) && !board.worlds.wet(p, from.tick + tick + 1);
            if (node != null && (node != from.node || node.stands() && (dries || !from.near(p)))) {
                run.ticks = tick + 1;
                run.speed = Math.hypot(p.motionX, p.motionZ);
                Object place = node != from.node ? node : StepGround.cell((int) Math.floor(p.posX / PLACES), 0, (int) Math.floor(p.posZ / PLACES));
                found.computeIfAbsent(place, k -> new Ends(board.after(node, from.tick + run.ticks))).offer(run, p);
            }
            if (p.onGround ? dries || !p.inWater : node != null) {
                return;
            }
        }
    }

    private void plays(StepArrival from, Run run, boolean jumps) {
        int[] keys = new int[run.ticks];
        float[] yaws = new float[run.ticks];
        FastPlayer p = from.player.copy();
        Movement189 movement = new Movement189(board.worlds.at(from.tick));
        for (int tick = 0; tick < run.ticks; tick++) {
            boolean first = tick < run.turn;
            keys[tick] = pressed(first ? run.firstKeys : run.keys, p, tick == 0 && jumps);
            yaws[tick] = faces(keys[tick], first ? run.firstYaw : run.yaw);
            board.worlds.tick(movement, p, from.tick + tick, keys[tick], yaws[tick]);
        }
        board.plays(from, keys, yaws);
    }

    private static int pressed(int keys, FastPlayer p, boolean jumps) {
        if ((keys & HANGS) != 0) {
            return p.collidedHorizontally ? RUN : CREEP;
        }
        return jumps ? keys | FastMovement.JUMP : keys == RUN ? RUN | FastMovement.A : keys;
    }

    private static float faces(int keys, float yaw) {
        return (keys & FastMovement.A) == 0 ? yaw : yaw + ASIDE;
    }
}
