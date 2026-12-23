package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

final class ExactAttackPress implements ExactWorldsModes.Press {

    private static final double ARM = 4.5;
    private static final double EYE = 1.62;

    private final Random random;
    private final FastWorld shut;
    private final FastWorld open;
    private final FastWorld later;
    private final int ticks;
    private final int[] clicks;
    private final int[] narrow;
    private int[] button;
    private ExactWorldsSight sight;
    private boolean faced;

    ExactAttackPress(Random random, FastWorld shut) {
        this.random = random;
        this.shut = shut;
        narrow = random.nextInt(3) == 0 ? null : new int[] {shut.minX() + 2 + random.nextInt(ProofWalks.SIZE - 1), shut.minZ() + 2 + random.nextInt(ProofWalks.SIZE - 1)};
        open = moved(3 + random.nextInt(10));
        later = random.nextInt(4) == 0 ? moved(1 + random.nextInt(4)) : shut;
        ticks = 2 + random.nextInt(9);
        clicks = random.nextInt(3) == 0 ? new int[] {random.nextInt(6), 0} : new int[] {random.nextInt(10)};
        if (clicks.length == 2) clicks[1] = clicks[0] + ticks + random.nextInt(4);
    }

    private FastWorld moved(int blocks) {
        FastWorld out = shut.copy();
        for (int i = 0; i < blocks; i++) {
            int x = narrow == null ? shut.minX() + 2 + random.nextInt(ProofWalks.SIZE) : narrow[0] + random.nextInt(2);
            int z = narrow == null ? shut.minZ() + 2 + random.nextInt(ProofWalks.SIZE) : narrow[1] + random.nextInt(2);
            int y = ProofWalks.FLOOR - 1 + random.nextInt(4);
            boolean free = shut.at(x, y, z).has(BlockKind.AIR);
            out.set(x, y, z, !free || random.nextInt(8) == 0 ? BlockKind.of("minecraft:air", 0, 0.6F, new double[0]) : random.nextBoolean() ? ProofWalks.STONE : ProofWalks.SHAPES[random.nextInt(ProofWalks.SHAPES.length)]);
        }
        return out;
    }

    FastWorld[] times(int many) {
        FastWorld[] out = new FastWorld[many];
        for (int t = 0; t < many; t++) {
            out[t] = shut;
            for (int click : clicks) if (t >= click) out[t] = t < click + ticks ? open : later;
        }
        return out;
    }

    boolean near(ExactAttackWitness w) {
        List<FastPlayer> path = w.path();
        for (int attempt = 0; attempt < 200; attempt++) {
            FastPlayer from = path.get(Math.min(clicks[0], w.ticks()));
            int[] at = {(int) Math.floor(from.posX) - 5 + random.nextInt(11), (int) Math.floor(from.posY) - 4 + random.nextInt(11), (int) Math.floor(from.posZ) - 5 + random.nextInt(11)};
            if ((attempt < 120 || Boolean.getBoolean("pkc.attack.clicks")) && clicks[0] < w.ticks()) {
                double yaw = Math.toRadians(w.yaws[clicks[0]]);
                double pitch = Math.toRadians(-60 + random.nextInt(120));
                double far = 0.6 + 3.7 * random.nextDouble();
                at = new int[] {(int) Math.floor(from.posX - Math.sin(yaw) * Math.cos(pitch) * far), (int) Math.floor(from.posY + EYE - Math.sin(pitch) * far), (int) Math.floor(from.posZ + Math.cos(yaw) * Math.cos(pitch) * far)};
            }
            boolean all = true;
            for (int click : clicks) all &= click >= w.ticks() || gap(path.get(click), at) <= ARM;
            if (!all) continue;
            sight = null;
            faced = false;
            if (attempt < 150 && !sighted(w, path, at)) continue;
            if (Boolean.getBoolean("pkc.attack.clicks") && !faced) continue;
            button = at;
            w.shut = shut;
            w.presses = Collections.<ExactWorldsModes.Press>singletonList(this);
            return true;
        }
        return false;
    }

    private boolean sighted(ExactAttackWitness w, List<FastPlayer> path, int[] at) {
        BlockKind kind = BlockKind.of("minecraft:stone_button", 1 + random.nextInt(4), 0.6F, new double[0]);
        List<FastWorld> worlds = Arrays.asList(shut, open, later);
        BlockKind[] had = new BlockKind[3];
        for (int i = 0; i < 3; i++) {
            if (!worlds.get(i).contains(at[0], at[1], at[2])) return false;
            had[i] = worlds.get(i).at(at[0], at[1], at[2]);
            if (had[i] != BlockKind.EMPTY && !had[i].id.endsWith(":air") && !had[i].id.endsWith("_button")) return false;
        }
        for (FastWorld world : worlds) world.set(at[0], at[1], at[2], kind);
        boolean all = true;
        for (int i = 0; i < clicks.length; i++) all &= clicks[i] >= w.ticks() || hit(i == 0 ? shut : later, path.get(clicks[i]), at, kind.sight);
        if (all) {
            sight = new ExactWorldsSight(worlds, at);
            faced = true;
            for (int i = 0; i < clicks.length; i++) faced &= clicks[i] >= w.ticks() || !Double.isNaN(ButtonRay.pitch(i == 0 ? shut : later, path.get(clicks[i]), at, w.yaws[clicks[i]], w.yaws[clicks[i]]));
        } else {
            for (int i = 0; i < 3; i++) worlds.get(i).set(at[0], at[1], at[2], had[i]);
        }
        return all;
    }

    private boolean hit(FastWorld world, FastPlayer from, int[] at, double[] shape) {
        for (int ray = 0; ray < 60; ray++) {
            double[] way = new double[3];
            for (int axis = 0; axis < 3; axis++) way[axis] = at[axis] + shape[axis] + random.nextDouble() * (shape[axis + 3] - shape[axis]) - (axis == 0 ? from.posX : axis == 1 ? from.posY + EYE : from.posZ);
            if (ButtonRay.hits(world, from, (float) Math.toDegrees(Math.atan2(-way[0], way[2])), -Math.toDegrees(Math.atan2(way[1], Math.hypot(way[0], way[2]))), at)) return true;
        }
        return false;
    }

    @Override
    public double[][] places(double minX, double minFeet, double minZ, double maxX, double maxFeet, double maxZ) {
        return sight == null ? new double[][] {{minX, maxX, minZ, maxZ}} : sight.places(minX, minFeet, minZ, maxX, maxFeet, maxZ);
    }

    @Override
    public double[] target() {
        return faced ? sight.target() : null;
    }

    @Override
    public double[] views(double[] place, double[] room, double feet, double middle) {
        return faced ? sight.views(place, room, feet, middle) : null;
    }

    int[] clicks() {
        return clicks;
    }

    boolean faces() {
        return faced;
    }

    boolean looks() {
        return sight != null;
    }

    private static double gap(FastPlayer p, int[] at) {
        double x = gap(p.posX, at[0]);
        double y = gap(p.posY + EYE, at[1]);
        double z = gap(p.posZ, at[2]);
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static double gap(double v, int block) {
        return Math.max(0.0, Math.max(block - v, v - block - 1));
    }

    @Override
    public int[] button() {
        return button;
    }

    @Override
    public int ticks() {
        return ticks;
    }

    @Override
    public FastWorld opened(FastWorld world) {
        return open;
    }

    @Override
    public FastWorld used(FastWorld world) {
        return later;
    }
}
