package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintDeriver;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockHit;
import de.legoshi.parkourcalc.core.sim.Face;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

public final class ConstraintKeyController {

    private static final double LIMIT_REACH = 0.5;

    private final MinecraftAccess mc;
    private final AngleSolverState state;
    private final SelectionManager selection;
    private final ConstraintSelection constraintSelection;
    private final Runnable onChanged;
    private final boolean modernCollision;
    private final IntSupplier rowCount;
    private final Settings settings;
    private final Consumer<String> hudMessage;
    private IntPredicate heightRow;
    private GoalRow goalRow;

    public interface GoalRow {
        int rowForMark(Set<Integer> selectedRows, boolean plain);

        default boolean marksBlocks(boolean plain) {
            return false;
        }

        default boolean refusesMark(Set<Integer> selectedRows) {
            return false;
        }

        default void marked(boolean goal, int row) {
        }

        default void nothingToMark() {
        }
    }

    public ConstraintKeyController(MinecraftAccess mc, AngleSolverState state, SelectionManager selection,
                                   ConstraintSelection constraintSelection, Runnable onChanged,
                                   boolean modernCollision, IntSupplier rowCount, Settings settings,
                                   Consumer<String> hudMessage) {
        this.mc = mc;
        this.state = state;
        this.selection = selection;
        this.constraintSelection = constraintSelection;
        this.onChanged = onChanged;
        this.modernCollision = modernCollision;
        this.rowCount = rowCount;
        this.settings = settings;
        this.hudMessage = hudMessage;
    }

    public void setHeightRow(IntPredicate heightRow) {
        this.heightRow = heightRow;
    }

    public void setGoalRow(GoalRow goalRow) {
        this.goalRow = goalRow;
    }

    private double height(int tick, double surfaceY) {
        return heightRow != null && heightRow.test(tick) ? surfaceY : Double.NaN;
    }

    public void onKey(boolean enter, boolean remove) {
        onKey(enter, remove, mc.isAltDown(), selection.getSelectedRows(), false);
    }

    public void onGoalKey() {
        onKey(false, false, false, Collections.<Integer>emptySet(), true);
    }

    private void onKey(boolean enter, boolean remove, boolean merge, Set<Integer> rows, boolean onlyGoal) {
        if (!mc.isReady()) return;
        if (goalRow != null && goalRow.refusesMark(rows)) return;
        BlockHit look = mc.getLookedAtHit();
        if (look == null || look.face == null) {
            if (goalRow != null) goalRow.nothingToMark();
            return;
        }
        Face face = look.face;
        Vec3dCore hit = look.hitVec;
        int bx = look.x, by = look.y, bz = look.z;
        AABB cobweb = mc.getCobwebContactBox(bx, by, bz);
        if (cobweb != null && !ConstraintDeriver.isSide(face)) return;
        boolean plain = !enter && !remove && !merge;
        boolean blocks = goalRow != null && goalRow.marksBlocks(plain);
        boolean marks = !remove && hit != null && (face == Face.POS_Y || ConstraintDeriver.isSide(face) || blocks && plain);
        int goal = marks && goalRow != null ? goalRow.rowForMark(rows, plain) : -1;
        if (goal < 0 && onlyGoal) return;
        int tick = goal >= 0 ? goal : selectedTick();
        if (tick < 0) return;

        if (merge) remove = false;

        if (remove) {
            double[] plate = mc.getPressurePlateFootprint(bx, by, bz);
            if (plate != null) {
                double[] r = pressurePlateFootprint(bx, bz, plate);
                state.setFootprint(tick, r[0], r[1], r[2], r[3]);
                changed(goal >= 0, tick);
                return;
            }
        }

        if (remove && mc.isClimbable(bx, by, bz)) {
            List<AABB> obstacles = mc.getCollisionBoxes(bx - 1, by, bz - 1, bx + 1, by + 1, bz + 1);
            double[] r = ConstraintDeriver.deriveCell(bx, bz, by, bx + 0.5, bz + 0.5, obstacles);
            state.setFootprint(tick, r[0], r[1], r[2], r[3]);
            changed(goal >= 0, tick);
            return;
        }
        if (remove && face == Face.POS_Y && (mc.isSlimeBlock(bx, by, bz) || mc.isIce(bx, by, bz))) {
            if (hit == null) return;
            List<AABB> obstacles = mc.getCollisionBoxes(bx - 1, by + 1, bz - 1, bx + 1, by + 2, bz + 1);
            double[] r = ConstraintDeriver.deriveCell(bx, bz, by + 1.0, hit.x, hit.z, obstacles);
            state.setFootprint(tick, r[0], r[1], r[2], r[3], height(tick, by + 1.0));
            changed(goal >= 0, tick);
            return;
        }

        GoalBlock block = goal >= 0 && cobweb == null ? goalBlock(goal, blocks && plain, onlyGoal, look) : null;
        if (block != null) {
            face = Face.POS_Y;
            hit = block.spot;
        }

        if (face == Face.POS_Y) {
            if (remove) {
                state.clearFootprint(tick);
            } else {
                if (hit == null) return;
                AABB support = block != null ? block.support : supportBox(bx, by, bz, hit);
                List<AABB> obstacles = block != null ? GoalBlock.obstacles(mc, block.x, block.y, block.z)
                        : mc.getCollisionBoxes(bx - 1, by, bz - 1, bx + 1, by + 2, bz + 1);
                double[] r = ConstraintDeriver.deriveFootprint(support, hit.x, hit.z, obstacles, modernCollision,
                        mc.getPlayerYaw());
                if (merge) {
                    double[] merged = mergedFootprint(tick, r, support.max.y, hit);
                    state.setFootprint(tick, merged[0], merged[1], merged[2], merged[3], height(tick, support.max.y));
                } else {
                    state.setFootprint(tick, r[0], r[1], r[2], r[3], height(tick, support.max.y));
                    if (goal >= 0 && blocks) dropLimitsAwayFrom(tick, r);
                }
            }
        } else if (ConstraintDeriver.isSide(face)) {
            if (remove) {
                state.clearWall(tick, ConstraintDeriver.axisOf(face), ConstraintDeriver.wallIsLowerBound(face, enter));
            } else {
                if (hit == null) return;
                List<AABB> boxes = cobweb != null
                        ? Collections.singletonList(cobweb)
                        : mc.getBlockCollisionBoxes(bx, by, bz);
                Constraint wall = ConstraintDeriver.deriveWall(face, boxes, hit, enter);
                if (merge) {
                    state.mergeWall(tick, wall);
                } else {
                    state.putScalarReplacingDirection(tick, wall);
                }
            }
        } else {
            return;
        }
        changed(goal >= 0, tick);
    }

    private void changed(boolean goal, int tick) {
        onChanged.run();
        if (goalRow != null) goalRow.marked(goal, tick);
    }

    public int countSelected() {
        return selectedConstraints().size();
    }

    public void removeSelected() {
        List<int[]> toDelete = selectedConstraints();
        if (toDelete.isEmpty()) return;
        toDelete.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(b[1], a[1]));
        for (int[] ti : toDelete) state.deleteConstraint(ti[0], ti[1]);
        constraintSelection.clear();
        onChanged.run();
    }

    private List<int[]> selectedConstraints() {
        List<int[]> selected = new ArrayList<>();
        for (int tick : state.populatedTicks()) {
            TickConstraints tc = state.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            List<Constraint> list = tc.getConstraints();
            for (int i = 0; i < list.size(); i++) {
                if (constraintSelection.highlights(tick, i, selection)) selected.add(new int[] {tick, i});
            }
        }
        return selected;
    }

    private double[] mergedFootprint(int tick, double[] fresh, double footY, Vec3dCore hit) {
        double[] existing = state.footprintOrNull(tick);
        if (existing == null) return fresh;
        double[] union = {
                Math.min(fresh[0], existing[0]), Math.max(fresh[1], existing[1]),
                Math.min(fresh[2], existing[2]), Math.max(fresh[3], existing[3])};
        double h = ConstraintDeriver.HALF;
        int by = (int) Math.floor(footY);
        List<AABB> obstacles = mc.getCollisionBoxes(
                (int) Math.floor(union[0] - h), by, (int) Math.floor(union[2] - h),
                (int) Math.ceil(union[1] + h), by + 2, (int) Math.ceil(union[3] + h));
        double[] clipped = ConstraintDeriver.clipMergedFootprint(union, existing, footY, hit.x, hit.z, obstacles);
        if (clipped != null) return clipped;
        if (hudMessage != null) {
            hudMessage.accept("Merged footprint at T" + (tick + 1) + " spans a block; kept the plain union");
        }
        return union;
    }

    private AABB supportBox(int bx, int by, int bz, Vec3dCore hit) {
        List<AABB> boxes = mc.getBlockCollisionBoxes(bx, by, bz);
        AABB best = null;
        double bestGap = Double.POSITIVE_INFINITY;
        for (AABB b : boxes) {
            double gap = Math.abs(b.max.y - hit.y);
            if (gap < bestGap) {
                bestGap = gap;
                best = b;
            }
        }
        if (best != null) return ConstraintDeriver.mergeCoplanarSupport(best, boxes);
        return new AABB(new Vec3dCore(bx, by, bz), new Vec3dCore(bx + 1.0, by + 1.0, bz + 1.0));
    }

    private GoalBlock goalBlock(int row, boolean anyFace, boolean whole, BlockHit look) {
        boolean takes = look.face == Face.POS_Y ? mc.getBlockCollisionBoxes(look.x, look.y, look.z).isEmpty()
                : anyFace && (whole || !limitsGoal(row, look));
        return takes ? GoalBlock.at(mc, look.x, look.y, look.z, look.face, look.hitVec) : null;
    }

    private boolean limitsGoal(int row, BlockHit look) {
        TickConstraints at = state.tickConstraintsOrNull(row);
        ConstraintGoal goal = new ConstraintGoal(at == null ? null : at.getConstraints());
        if (!goal.hasPlace() || !ConstraintDeriver.isSide(look.face)) return false;
        Constraint wall = ConstraintDeriver.deriveWall(look.face, mc.getBlockCollisionBoxes(look.x, look.y, look.z), look.hitVec, false);
        AABB region = goal.region();
        boolean alongX = wall.getField() == Constraint.Field.X;
        double lo = alongX ? region.min.x : region.min.z;
        double hi = alongX ? region.max.x : region.max.z;
        double value = wall.getValue();
        return ConstraintDeriver.wallIsLowerBound(look.face, false) ? value < hi && value > lo - LIMIT_REACH
                : value > lo && value < hi + LIMIT_REACH;
    }

    private void dropLimitsAwayFrom(int tick, double[] r) {
        state.tickConstraints(tick).getConstraints().removeIf(c -> {
            boolean alongX = c.getField() == Constraint.Field.X;
            if (c.isRange() || !ConstraintGoal.counts(c) || c.getField() == Constraint.Field.Y) return false;
            AABB kept = new ConstraintGoal(Collections.singletonList(c)).region();
            return alongX ? kept.min.x >= r[1] || kept.max.x <= r[0] : kept.min.z >= r[3] || kept.max.z <= r[2];
        });
    }

    private double[] pressurePlateFootprint(int bx, int bz, double[] interaction) {
        double h = ConstraintDeriver.HALF;
        if (settings != null && settings.pressurePlateFullBlock) {
            return new double[] {bx - h, bx + 1.0 + h, bz - h, bz + 1.0 + h};
        }
        return new double[] {interaction[0] - h, interaction[1] + h, interaction[2] - h, interaction[3] + h};
    }

    private int selectedTick() {
        Set<Integer> rows = selection.getSelectedRows();
        int tick = rows.isEmpty() ? state.getLandingTick() : rows.iterator().next();
        return Math.min(tick, rowCount.getAsInt() - 1);
    }
}
