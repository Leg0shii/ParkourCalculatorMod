package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.RouteAsk.Route;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.PistonMove;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;

final class RouteTas {

    private static final double REACH = 0.1;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int MOST_LEAD = 30;
    private static final int MOST_WRITTEN = 4;

    private final InputData inputs;
    private final AngleSolverState state;
    private final Simulator simulator;
    private final Deque<List<InputRow>> written = new ArrayDeque<List<InputRow>>();
    private RouteAsk ask;
    private List<BlockOverride> blocksWere;
    private int lead;
    private int ticks;

    RouteTas(InputData inputs, AngleSolverState state, Simulator simulator) {
        this.inputs = inputs;
        this.state = state;
        this.simulator = simulator;
    }

    boolean isIdle(int index) {
        InputRow row = inputs.get(index);
        for (InputRow.Key key : InputRow.Key.ALL) {
            if (row.isKeyActive(key)) return false;
        }
        return !row.isYawLocked() && !row.isPitchLocked() && !row.isTeleportEnabled();
    }

    boolean isBlankLanding(int index) {
        return isIdle(index) && !new ConstraintGoal(constraints(index)).isEmpty();
    }

    boolean isClosing(int index) {
        return index == inputs.size() - 1 && isIdle(index);
    }

    private List<Constraint> constraints(int row) {
        TickConstraints at = row < 0 || row >= inputs.size() ? null : state.tickConstraintsOrNull(row);
        return at == null ? Collections.<Constraint>emptyList() : at.getConstraints();
    }

    List<Constraint> goal(int row) {
        List<Constraint> own = new ArrayList<Constraint>();
        for (Constraint c : constraints(row)) if (ConstraintGoal.counts(c)) own.add(c.copy());
        return own;
    }

    String refusal(int first, int last, boolean presses, boolean smooths) {
        for (int i = first; i <= last; i++) {
            InputRow r = inputs.get(i);
            boolean button = r.isKeyActive(InputRow.Key.RIGHT_CLICK) && !pressedIn(i, i).isEmpty();
            if (smooths && RouteRows.clicks(r)) {
                return String.format(Locale.ROOT, "Tick %d has a click. Set Start after it or End before it", i + 1);
            }
            if (button && !presses) {
                return String.format(Locale.ROOT, "Tick %d clicks a button. Set Clicks to Allowed, or leave that tick out", i + 1);
            }
            if (RouteRows.clicks(r) && !(button && !r.isKeyActive(InputRow.Key.LEFT_CLICK) && !r.isKeyActive(InputRow.Key.CLOSE_INVENTORY))) {
                return String.format(Locale.ROOT, "Tick %d has a click Route can't redo. Set Start after it or End before it", i + 1);
            }
            if (r.isTeleportEnabled()) return String.format(Locale.ROOT, "Tick %d teleports. Set Start after it or End before it", i + 1);
            if (!r.sameEffects(inputs.get(first)) || r.getHotbarSlot() != inputs.get(first).getHotbarSlot()) {
                return String.format(Locale.ROOT, "Tick %d changes effects or the hotbar slot. Set Start after it or End before it", i + 1);
            }
        }
        return null;
    }

    List<BlockOverride> pressedIn(int first, int last) {
        Set<Integer> levers = new HashSet<Integer>();
        List<BlockOverride> pistons = new ArrayList<BlockOverride>();
        for (BlockOverride o : inputs.getBlockOverrides().all()) {
            if (PressedBlocks.isPiston(o.block) && clickedAt(first, last, o.startTick - PistonMove.OUT)) pistons.add(o);
            if (PressedBlocks.isLever(o.block)) levers.add(o.startTick);
        }
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        for (BlockOverride o : inputs.getBlockOverrides().all()) {
            if (o.button() != null) {
                if (!o.waits() && clickedAt(first, last, o.startTick)) out.add(o);
                continue;
            }
            if (pistons.stream().anyMatch(piston -> movedWith(piston, o))) out.add(o);
            if (!PressedBlocks.isHatch(o.block) && !PressedBlocks.isLever(o.block)) continue;
            boolean cutOff = o.block.contains("open=true") && o.startTick + PressedBlocks.WOODEN_TICKS > inputs.size();
            boolean atTheClick = o.endTick != BlockOverride.NO_END || cutOff || o.player || levers.contains(o.startTick);
            if (atTheClick ? clickedAt(first, last, o.startTick)
                    : clickedAt(first, last, o.startTick - PressedBlocks.STONE_TICKS) || clickedAt(first, last, o.startTick - PressedBlocks.WOODEN_TICKS)) out.add(o);
        }
        return out;
    }

    private static boolean movedWith(BlockOverride piston, BlockOverride o) {
        int same = (piston.x == o.x ? 1 : 0) + (piston.y == o.y ? 1 : 0) + (piston.z == o.z ? 1 : 0);
        return !o.player && same >= 2 && (o.startTick == piston.startTick || o.startTick == piston.endTick + 1);
    }

    private boolean clickedAt(int first, int last, int startTick) {
        for (int i = Math.max(first, startTick - 2); i <= Math.min(last, startTick - 1); i++) {
            if (inputs.get(i).isKeyActive(InputRow.Key.RIGHT_CLICK)) return true;
        }
        return false;
    }

    List<Constraint> goal(int next, RouteProbe end, boolean rows) {
        List<Constraint> own = goal(next);
        ConstraintGoal marked = new ConstraintGoal(own);
        if (marked.hasPlace() && !(rows && marked.reached(end))) return own;
        if (!marked.hasPlace()) {
            if (!rows || !end.onGround) return null;
            own.add(Constraint.range(Constraint.Field.X, end.position.x - REACH, end.position.x + REACH, true, true));
            own.add(Constraint.range(Constraint.Field.Z, end.position.z - REACH, end.position.z + REACH, true, true));
        }
        if (!ConstraintGoal.hasHeight(own)) {
            own.add(Constraint.range(Constraint.Field.Y, end.position.y - SAME_HEIGHT, end.position.y + SAME_HEIGHT, true, true));
        }
        return own;
    }

    RouteAsk read(int first, int last, IntFunction<Vec3dCore> placeAt) {
        RouteAsk a = new RouteAsk();
        int next = last + 1;
        a.first = first;
        a.template = inputs.get(last >= first ? first : Math.max(0, first - 1)).copy();
        a.old = RouteRows.copies(inputs.getRows().subList(first, next));
        a.lead = isClosing(next) && first <= last ? lead(first) : 0;
        a.before = RouteRows.copies(inputs.getRows().subList(Math.max(0, first - Math.max(1, a.lead)), first));
        a.between = new ArrayList<Constraint>(constraints(first));
        for (int i = next; !isClosing(next) && i < Math.min(inputs.size(), next + RouteAsk.MOST_TICKS); i++) {
            Vec3dCore place = placeAt.apply(i + 1);
            if (place == null || inputs.get(i).isTeleportEnabled()) break;
            a.later.add(inputs.get(i).copy());
            a.places.add(place);
        }
        List<BlockOverride> all = new ArrayList<BlockOverride>(inputs.getBlockOverrides().all());
        List<BlockOverride> pressed = first <= last ? pressedIn(first, last) : Collections.<BlockOverride>emptyList();
        a.blocksNow = all;
        a.blocksLater = new ArrayList<BlockOverride>();
        for (BlockOverride o : all) a.blocksLater.add(pressed.contains(o) ? o.withTicks(BlockOverride.WAITS, BlockOverride.WAITS) : o);
        a.blocks = RouteRows.shifted(a.blocksLater, first, last, RouteAsk.MOST_TICKS);
        blocksWere = new ArrayList<BlockOverride>(all);
        blocksWere.removeAll(pressed);
        blocksWere.removeIf(BlockOverride::waits);
        ask = a;
        lead = 0;
        ticks = a.old.size();
        return a;
    }

    List<BlockOverride> hints() {
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        for (BlockOverride o : ask.blocksNow) if (o.button() != null) addMissing(out, o);
        return out;
    }

    private static void addMissing(List<BlockOverride> rows, BlockOverride hint) {
        if (rows.stream().noneMatch(hint::sameChange)) rows.add(hint.startingAt(BlockOverride.WAITS));
    }

    private int lead(int end) {
        if (!isBlankLanding(end)) return 0;
        int most = 0;
        for (List<InputRow> route : written) {
            int count = 0;
            while (count < Math.min(MOST_LEAD, Math.min(route.size(), end)) && RouteRows.same(inputs.get(end - 1 - count), route.get(route.size() - 1 - count))) {
                InputRow row = inputs.get(end - 1 - count);
                boolean looks = row.getPitch() != null && row.getPitch() != 0f;
                if (looks || row.isYawLocked() || RouteRows.clicks(row) || !row.sameEffects(inputs.get(end)) || count > 0 && !constraints(end - count).isEmpty()) break;
                count++;
            }
            most = Math.max(most, count);
        }
        return most;
    }

    void write(Route route) {
        int first = ask.first;
        List<InputRow> all = inputs.getRows();
        List<InputRow> fresh = RouteRows.copies(route.rows.subList(route.lead, route.rows.size()));
        for (int i = 1; i <= Math.max(lead, route.lead); i++) {
            all.set(first - i, (i <= route.lead ? route.rows.get(route.lead - i) : ask.before.get(ask.before.size() - i)).copy());
        }
        lead = route.lead;
        if (ticks > 0) state.clearConstraintsInRange(ticks == 1 && isBlankLanding(first) ? first : first + 1, first + ticks - 1);
        int same = Math.min(ticks, fresh.size());
        for (int i = 0; i < same; i++) all.set(first + i, fresh.get(i));
        if (fresh.size() > same) {
            all.addAll(first + same, fresh.subList(same, fresh.size()));
            state.onRowsInserted(first + same, fresh.size() - same, inputs.size());
        } else if (ticks > same) {
            List<Integer> drop = new ArrayList<Integer>();
            for (int i = first + ticks - 1; i >= first + same; i--) drop.add(i);
            inputs.removeRows(drop);
            state.onRowsRemoved(drop);
        }
        ticks = fresh.size();
        for (int i = 0; i < Math.min(ask.later.size(), RowsBack.MOST + 1); i++) {
            RouteRows.steer(inputs.get(first + ticks + i), i < route.after.size() ? route.after.get(i) : ask.later.get(i));
        }
        List<BlockOverride> blocks = RouteRows.shifted(blocksWere, first, first + ask.old.size() - 1, ticks);
        blocks.addAll(route.blocks);
        for (BlockOverride hint : hints()) addMissing(blocks, hint);
        if (!blocks.equals(inputs.getBlockOverrides().all())) inputs.getBlockOverrides().replaceAll(blocks);
    }

    void remember() {
        written.addFirst(RouteRows.copies(inputs.getRows().subList(ask.first, ask.first + ticks)));
        while (written.size() > MOST_WRITTEN) written.removeLast();
    }

    void clear() {
        written.clear();
    }

    long signature() {
        Vec3dCore at = simulator.getStartPosition();
        Vec3dCore speed = simulator.getStartVelocity();
        long h = inputs.rowSignatureHash() * 31 + inputs.getBlockOverrides().modCount();
        h = h * 31 + Arrays.hashCode(new double[]{at.x, at.y, at.z, speed.x, speed.y, speed.z, simulator.getStartYaw()});
        for (Constraint c : ask == null ? Collections.<Constraint>emptyList() : goal(ask.first + ticks)) {
            h = h * 31 + Arrays.hashCode(new double[]{c.getField().ordinal(), c.getOp().ordinal(), c.getValue(),
                    c.getLo(), c.getHi(), c.isLoInclusive() ? 1 : 0, c.isHiInclusive() ? 1 : 0});
        }
        return h;
    }
}
