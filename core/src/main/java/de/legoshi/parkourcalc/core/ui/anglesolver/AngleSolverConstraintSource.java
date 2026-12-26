package de.legoshi.parkourcalc.core.ui.anglesolver;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.SolveResult;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.render.ConstraintBoxSource;
import de.legoshi.parkourcalc.core.render.ConstraintPlate;
import de.legoshi.parkourcalc.core.render.ConstraintShapes;
import de.legoshi.parkourcalc.core.render.ConstraintStyle;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns the angle-solver's per-tick constraints into world plates for the overlay (gh-145), bridging
 * {@link AngleSolverState} to the loader-agnostic {@link ConstraintBoxSource} port. Each constraint is
 * anchored at its tick's simulated foot position (the {@link BoxController} index equals the absolute
 * tick index the constraint is keyed by), so the constraint->tick mapping is explicit.
 *
 * <p>Only enabled, spatial (X/Z) constraints produce geometry; facing/velocity constraints have no
 * world extent and are skipped (see {@link ConstraintShapes}). A relative X/Z constraint resolves to
 * absolute bounds against its reference tick's simulated position before shaping, so its plate floats
 * with the current path (and vanishes while the reference tick has no simulated position); the
 * geometry cache keys on the path revision, so a resim re-resolves it. A co-tick bounded X range and Z range
 * merge into a single landing pad; lone bounded ranges, equalities, and open-ended comparisons each
 * become their own plate. Each plate carries the indices (into the tick's constraint list) it came from
 * and whether it is highlighted by the current selection. Plates render only while the gate is open.
 */
public final class AngleSolverConstraintSource implements ConstraintBoxSource {

    private final AngleSolverState state;
    private final BoxController boxController;
    private final ActiveGate active;
    private final Settings settings;
    private final SelectionManager selection;
    private final ConstraintSelection constraintSelection;

    private List<Integer> ticks = Collections.emptyList();
    private final Map<Integer, List<ConstraintPlate>> plates = new HashMap<>();
    private boolean ticked;
    private boolean stale = true;
    private boolean shown;
    private long revision;
    private long seenContent;
    private ConstraintStyle plateStyle;
    private long seenGeometry;
    private long seenSelection;
    private long seenFocus;
    private int seenStyle;
    private SolveResult seenResult;

    public interface ActiveGate {
        boolean isActive();
    }

    public AngleSolverConstraintSource(AngleSolverState state, BoxController boxController, ActiveGate active,
                                       Settings settings, SelectionManager selection, ConstraintSelection constraintSelection) {
        this.state = state;
        this.boxController = boxController;
        this.active = active;
        this.settings = settings;
        this.selection = selection;
        this.constraintSelection = constraintSelection;
    }

    public void onClientTick() {
        ticked = true;
        stale = true;
    }

    @Override
    public Iterable<Integer> populatedTicks() {
        refresh();
        return ticks;
    }

    @Override
    public List<ConstraintPlate> platesAt(int tickIndex) {
        if (!ticked) refresh();
        if (!shown) return Collections.emptyList();
        List<ConstraintPlate> known = plates.get(tickIndex);
        if (known == null) {
            known = buildPlates(tickIndex);
            plates.put(tickIndex, known);
        }
        return known;
    }

    private void refresh() {
        if (!active.isActive()) {
            if (shown) clear();
            return;
        }
        long geometry = boxController.getGeometryRev();
        long selected = selection.revision();
        long focus = constraintSelection.revision();
        int style = styleHash();
        SolveResult result = state.getResult();
        boolean moved = !shown || geometry != seenGeometry || style != seenStyle;
        boolean marked = selected != seenSelection || focus != seenFocus;
        if (ticked && !stale && !moved && !marked && result == seenResult) return;
        stale = false;
        shown = true;
        seenGeometry = geometry;
        seenSelection = selected;
        seenFocus = focus;
        seenStyle = style;
        seenResult = result;
        long content = hashContent();
        boolean edited = content != seenContent;
        if (!moved && !edited && !marked) return;
        if (edited) ticks = drawableTicks();
        if (moved || edited) {
            plates.clear();
            plateStyle = BoxStyle.constraintStyle(settings);
        } else {
            for (List<ConstraintPlate> at : plates.values()) at.forEach(this::mark);
        }
        seenContent = content;
        revision = 31 * content + hashMarks();
    }

    private void clear() {
        shown = false;
        stale = true;
        revision = 0L;
        seenContent = 0L;
        seenResult = null;
        ticks = Collections.emptyList();
        plates.clear();
    }

    private int styleHash() {
        int h = settings.constraintExpandByHitbox ? 1 : 0;
        h = 31 * h + Float.hashCode(settings.constraintFrontWidth);
        h = 31 * h + Float.hashCode(settings.constraintFrontHeight);
        h = 31 * h + Float.hashCode(settings.constraintFrontLength);
        h = 31 * h + Float.hashCode(settings.constraintBackWidth);
        h = 31 * h + Float.hashCode(settings.constraintBackHeight);
        h = 31 * h + Float.hashCode(settings.constraintBackLength);
        return h;
    }

    private List<ConstraintPlate> buildPlates(int tickIndex) {
        TickConstraints tc = state.tickConstraintsOrNull(tickIndex);
        if (tc == null || tc.getConstraints().isEmpty()) return Collections.emptyList();
        Vec3dCore foot = boxController.getPosition(tickIndex);
        if (foot == null) return Collections.emptyList();
        foot = atOwnHeight(foot, tc.getConstraints());

        List<Constraint> all = tc.getConstraints();
        List<Integer> drawable = new ArrayList<>();
        Constraint[] resolved = new Constraint[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Constraint c = all.get(i);
            if (!c.isEnabled() || !ConstraintShapes.isDrawable(c)) continue;
            Constraint r = resolveRelative(c);
            if (r == null) continue;
            resolved[i] = r;
            drawable.add(i);
        }
        if (drawable.isEmpty()) return Collections.emptyList();

        ConstraintStyle style = plateStyle;
        int xIdx = firstBoundedRangeIndex(all, drawable, Constraint.Field.X);
        int zIdx = firstBoundedRangeIndex(all, drawable, Constraint.Field.Z);
        boolean merged = xIdx >= 0 && zIdx >= 0;

        boolean solverUnmet = solverUnmetTicks().contains(tickIndex);
        List<ConstraintPlate> out = new ArrayList<>();
        if (merged) {
            out.add(tagged(ConstraintShapes.pad(resolved[xIdx], resolved[zIdx], foot, style, tickIndex, new int[]{xIdx, zIdx}), solverUnmet));
        }
        for (int idx : drawable) {
            if (merged && (idx == xIdx || idx == zIdx)) continue;
            Constraint c = resolved[idx];
            int[] one = {idx};
            ConstraintPlate plate;
            if (ConstraintShapes.sense(c.getOp()) == ConstraintShapes.Sense.EXCLUDE) {
                plate = ConstraintShapes.exclude(c, foot, style, tickIndex, one);
            } else if (c.isRange()) {
                plate = ConstraintShapes.strip(c, foot, style, tickIndex, one);
            } else {
                plate = ConstraintShapes.plane(c, foot, style, tickIndex, one);
            }
            out.add(tagged(plate, solverUnmet));
        }
        return out;
    }

    private static Vec3dCore atOwnHeight(Vec3dCore foot, List<Constraint> all) {
        for (Constraint c : all) {
            if (c.getField() == Constraint.Field.Y && c.isEnabled() && !c.isRelative() && c.getOp() == Constraint.Op.EQ) {
                return new Vec3dCore(foot.x, c.getValue(), foot.z);
            }
        }
        return foot;
    }

    private Set<Integer> solverUnmetTicks() {
        SolveResult r = state.getResult();
        return r == null ? Collections.emptySet() : r.getUnmetTicks();
    }

    private Constraint resolveRelative(Constraint c) {
        if (!c.isRelative()) return c;
        Vec3dCore ref = boxController.getPosition(c.getRefTick());
        if (ref == null) return null;
        return c.resolvedAgainst(c.getField() == Constraint.Field.X ? ref.x : ref.z);
    }

    private ConstraintPlate tagged(ConstraintPlate plate, boolean solverUnmet) {
        if (solverUnmet && plate.satisfied) {
            ConstraintPlate unmet = new ConstraintPlate(plate.sense, false, plate.front, plate.back,
                    plate.tick, plate.constraintIndices, plate.pickable);
            plate = unmet;
        }
        mark(plate);
        return plate;
    }

    private void mark(ConstraintPlate plate) {
        plate.highlighted = false;
        for (int idx : plate.constraintIndices) {
            if (constraintSelection.highlights(plate.tick, idx, selection)) {
                plate.highlighted = true;
                break;
            }
        }
    }

    private static int firstBoundedRangeIndex(List<Constraint> all, List<Integer> drawable, Constraint.Field field) {
        for (int idx : drawable) {
            Constraint c = all.get(idx);
            if (c.isRange() && c.getField() == field) return idx;
        }
        return -1;
    }

    /**
     * Content stamp over the drawable constraints, their anchor-tick selection, and the focused
     * constraint. Folded into the cached geometry's structural hash so editing a constraint, or
     * selecting/focusing a constrained tick (which recolours the plate), rebuilds the buffers even
     * though the path positions are unchanged. Selecting a tick with no constraints does not change it,
     * so the cheaper in-place box-selection patch still applies there.
     */
    @Override
    public long revision() {
        refresh();
        return revision;
    }

    private List<Integer> drawableTicks() {
        List<Integer> found = new ArrayList<>();
        for (Map.Entry<Integer, TickConstraints> entry : state.ticksView().entrySet()) {
            for (Constraint c : entry.getValue().getConstraints()) {
                if (!c.isEnabled() || !ConstraintShapes.isDrawable(c)) continue;
                found.add(entry.getKey());
                break;
            }
        }
        return found;
    }

    private long hashContent() {
        long h = 1L;
        for (Map.Entry<Integer, TickConstraints> entry : state.ticksView().entrySet()) {
            int tick = entry.getKey();
            List<Constraint> constraints = entry.getValue().getConstraints();
            for (int i = 0; i < constraints.size(); i++) {
                Constraint c = constraints.get(i);
                if (!c.isEnabled() || !ConstraintShapes.isDrawable(c)) continue;
                h = 31 * h + tick;
                h = 31 * h + i;
                h = 31 * h + c.getField().ordinal();
                h = 31 * h + c.getOp().ordinal();
                h = 31 * h + Double.hashCode(c.getValue());
                h = 31 * h + Double.hashCode(c.getLo());
                h = 31 * h + Double.hashCode(c.getHi());
                h = 31 * h + (c.isLoInclusive() ? 1 : 0);
                h = 31 * h + (c.isHiInclusive() ? 1 : 0);
                h = 31 * h + (c.getRefTick() == null ? -1 : c.getRefTick());
            }
        }
        h = 31 * h + solverUnmetTicks().hashCode();
        return h;
    }

    private long hashMarks() {
        long h = Long.hashCode(constraintSelection.revision());
        if (selection.isEmpty()) return h;
        for (int tick : ticks) {
            if (selection.isSelected(tick + 1)) h = 31 * h + tick + 1;
        }
        return h;
    }
}
