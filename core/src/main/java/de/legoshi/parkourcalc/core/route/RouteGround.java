package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.goal.BlockGrid;
import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Collections;
import java.util.List;

final class RouteGround {

    private static final double HINT_SPAN = 16.0;
    private static final int HINT_DEPTH = 32;
    private static final double BODY_HEIGHT = 1.8;

    private final MinecraftAccess mc;
    private final Simulator simulator;

    RouteGround(MinecraftAccess mc, Simulator simulator) {
        this.mc = mc;
        this.simulator = simulator;
    }

    BlockGrid worldGrid() {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                String state = mc.describeBlockState(x, y, z);
                if ("minecraft:air".equals(state)) return Kind.OPEN;
                if (mc.isClimbable(x, y, z)) return Kind.CLIMB;
                if (state == null || state.contains("lava")) return Kind.SOLID;
                List<AABB> shape = mc.getBlockCollisionBoxes(x, y, z);
                if (shape != null && !shape.isEmpty()) return BlockGrid.classify(shape, x, y, z);
                if (state.contains("water")) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                return mc.getBlockCollisionBoxes(x, y, z);
            }
        };
    }

    double surfaceHint(AABB region, double startY) {
        if (Double.isInfinite(region.min.x) || Double.isInfinite(region.max.x)
                || Double.isInfinite(region.min.z) || Double.isInfinite(region.max.z)) return Double.NaN;
        if (region.max.x - region.min.x > HINT_SPAN || region.max.z - region.min.z > HINT_SPAN) return Double.NaN;
        double cx = (region.min.x + region.max.x) * 0.5;
        double cz = (region.min.z + region.max.z) * 0.5;
        int y0 = (int) Math.floor(startY) - HINT_DEPTH;
        int y1 = (int) Math.floor(startY) + HINT_DEPTH;
        List<AABB> boxes = mc.getCollisionBoxes((int) Math.floor(cx), y0, (int) Math.floor(cz),
                (int) Math.floor(cx), y1, (int) Math.floor(cz));
        double best = Double.NaN;
        for (AABB top : boxes) {
            if (!containsXz(top, cx, cz)) continue;
            double t = top.max.y;
            boolean open = true;
            for (AABB other : boxes) {
                if (containsXz(other, cx, cz) && other.min.y < t + BODY_HEIGHT - 1.0e-6 && other.max.y > t + 1.0e-6) {
                    open = false;
                    break;
                }
            }
            if (open && (Double.isNaN(best) || Math.abs(t - startY) < Math.abs(best - startY))) best = t;
        }
        return best;
    }

    private static boolean containsXz(AABB b, double x, double z) {
        return b.min.x <= x && x <= b.max.x && b.min.z <= z && z <= b.max.z;
    }

    boolean inAir(RouteProbe p) {
        if (p.onGround || p.medium != Medium.NONE) return false;
        Vec3dCore at = p.position;
        return !mc.isClimbable((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }

    Vec3dCore startPosition(Checkpoint cp) {
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return simulator.getCurrentPosition();
        });
    }

    RouteProbe played(List<InputRow> rows, Checkpoint cp, RoutePatches p, int first) {
        return mc.runOnServerThread(() -> {
            try {
                simulator.restoreCheckpoint(cp);
                for (int i = 0; i < rows.size(); i++) {
                    simulator.setBlockPatches(p.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
                return RouteProbe.read(simulator);
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
        });
    }
}
