package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ExactWorldsPresses implements ExactWorldsModes.Press {

    private static final double ARM = 5.1;
    private static final double BESIDE = 1.31;
    private static final double TALL = 1.8;
    private static final int AROUND = 16;

    private final PressedBlocks blocks;
    private ExactWorldsSight sight;

    private ExactWorldsPresses(PressedBlocks blocks) {
        this.blocks = blocks;
    }

    @Override
    public double[][] places(double minX, double minFeet, double minZ, double maxX, double maxFeet, double maxZ) {
        return sight == null ? new double[][] {{minX, maxX, minZ, maxZ}} : sight.places(minX, minFeet, minZ, maxX, maxFeet, maxZ);
    }

    @Override
    public double[] target() {
        return sight == null ? null : sight.target();
    }

    @Override
    public double[] views(double[] place, double[] room, double feet, double middle) {
        return sight == null ? null : sight.views(place, room, feet, middle);
    }

    private static List<FastWorld> worlds(FastWorld[] timeline, FastWorld world, List<ExactWorldsModes.Press> presses, int horizon) {
        List<FastWorld> out = new ArrayList<FastWorld>();
        for (FastWorld plain : ExactWorlds.distinct(timeline, world, null, horizon + 1)) {
            out.add(plain);
            for (ExactWorldsModes.Press press : presses) {
                out.add(press.opened(plain));
                out.add(press.used(plain));
            }
        }
        return out;
    }

    @Override
    public int[] button() {
        return blocks.button;
    }

    @Override
    public int ticks() {
        return blocks.ticks;
    }

    @Override
    public FastWorld opened(FastWorld world) {
        return blocks.opened(world);
    }

    @Override
    public FastWorld used(FastWorld world) {
        return blocks.staysOpen() ? blocks.openFor(new FastWorld[] {world, world}, 1)[1] : world;
    }

    static ExactWorldsModes modes(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        return modes(timeline, world, start, goal, horizon, false);
    }

    static ExactWorldsModes modes(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean byHand) {
        List<ExactWorldsModes.Press> out = new ArrayList<ExactWorldsModes.Press>();
        for (PressedBlocks press : near(timeline, world, start, goal, horizon)) out.add(new ExactWorldsPresses(press));
        if (!Boolean.getBoolean("pkc.press.blind") && !out.isEmpty()) {
            List<FastWorld> worlds = worlds(timeline, world, out, horizon);
            for (ExactWorldsModes.Press press : out) ((ExactWorldsPresses) press).sight = new ExactWorldsSight(worlds, press.button());
        }
        List<PressedBlocks> free = new ArrayList<PressedBlocks>(held(timeline, world, start, goal, horizon));
        if (byHand) free.addAll(near(timeline, world, start, goal, horizon, true));
        List<int[]> hands = ExactWorldsHands.of(free);
        return out.isEmpty() && hands.isEmpty() ? null : new ExactWorldsModes(timeline, world, out, hands, horizon);
    }

    static List<PressedBlocks> near(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        return near(timeline, world, start, goal, horizon, false);
    }

    static boolean others(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        return near(timeline, world, start, goal, horizon, true).size() > near(timeline, world, start, goal, horizon, false).size();
    }

    static List<PressedBlocks> near(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon, boolean all) {
        FastWorld first = ExactWorlds.at(timeline, world, 0);
        int[][] box = box(start, goal, horizon);
        return met(all ? PressedBlocks.findAll(first, box[0], box[1]) : PressedBlocks.find(first, box[0], box[1]), true, timeline, world, start, goal, horizon);
    }

    static List<PressedBlocks> held(FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        int[][] box = box(start, goal, horizon);
        return met(PressedBlocks.findHeld(ExactWorlds.at(timeline, world, 0), box[0], box[1]), false, timeline, world, start, goal, horizon);
    }

    private static int[][] box(FastPlayer start, ProofSearch.Goal goal, int horizon) {
        int around = Math.max(AROUND, horizon);
        return new int[][] {
                {floor(Math.min(start.posX, goal.minX)) - around, floor(Math.min(start.posY, goal.y)) - around, floor(Math.min(start.posZ, goal.minZ)) - around},
                {floor(Math.max(start.posX, goal.maxX)) + around, floor(Math.max(start.posY, goal.y)) + around, floor(Math.max(start.posZ, goal.maxZ)) + around}};
    }

    private static List<PressedBlocks> met(List<PressedBlocks> found, boolean clicked, FastWorld[] timeline, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        if (found.isEmpty()) return out;
        ExactBlocksEffects effects = ExactBlocksEffects.of(start, ExactWorlds.at(timeline, world, 0));
        double wide = effects.stride * horizon;
        double bottom = Math.min(start.posY, goal.y) - Math.max(0.6, -0.5 * start.motionY) * horizon - 2.0;
        double top = Math.max(start.posY, goal.y) + Math.max(effects.climb, start.motionY) * horizon + 3.0;
        double[] box = {Math.min(start.posX, goal.minX) - wide, bottom, Math.min(start.posZ, goal.minZ) - wide,
                Math.max(start.posX, goal.maxX) + wide, top, Math.max(start.posZ, goal.maxZ) + wide};
        double far = new ProofReach(ExactWorlds.distinct(timeline, world, null, horizon + 1), box, goal.y, ExactCase.GOAL_TOLERANCE, 0, null, effects)
                .farthest(horizon, Math.hypot(start.motionX, start.motionZ));
        for (PressedBlocks press : found) {
            if (clicked && (gap(start, press.button) - ARM > far || !level(bottom, top, press.button, ARM + TALL))) continue;
            boolean met = false;
            for (int[] at : press.hatches) met |= gap(start, at) + gap(goal, at) - 2 * BESIDE <= far && level(bottom, top, at, TALL + 1.0);
            if (met || press.staysOpen()) out.add(press);
        }
        return out;
    }

    private static boolean level(double bottom, double top, int[] at, double room) {
        return at[1] + 1 + room >= bottom && at[1] - room <= top;
    }

    private static double gap(FastPlayer p, int[] at) {
        return gap(p.posX, p.posX, p.posZ, p.posZ, at);
    }

    private static double gap(ProofSearch.Goal goal, int[] at) {
        return gap(goal.minX, goal.maxX, goal.minZ, goal.maxZ, at);
    }

    private static double gap(double minX, double maxX, double minZ, double maxZ, int[] at) {
        double x = Math.max(0.0, Math.max(at[0] - maxX, minX - at[0] - 1));
        double z = Math.max(0.0, Math.max(at[2] - maxZ, minZ - at[2] - 1));
        return Math.hypot(x, z);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
