package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.FakeMinecraftAccess;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Mode;
import de.legoshi.parkourcalc.core.ui.anglesolver.RouteWindow.Panel;
import org.junit.Before;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public abstract class RouteBench implements RouteGame {

    static final Set<Integer> NOTHING = Collections.emptySet();
    static final long SECOND = 1_000_000_000L;

    final InputData inputs = new InputData();
    final AngleSolverState state = new AngleSolverState();
    final Settings settings = new Settings();
    final FakeMinecraftAccess mc = new FakeMinecraftAccess();
    final SelectionManager selection = new SelectionManager(mc);
    final Map<Key, String> names = new EnumMap<Key, String>(Key.class);
    final List<String> said = new ArrayList<String>();
    int stored;
    int simulations;
    String blocker;
    boolean simulated = true;
    boolean floatsAtTheEnd;
    long now;
    RouteSearchController search;
    RouteSpan span;
    RouteKeys keys;
    private FastSimulator sim;

    @Before
    public void twoIdleTicksOnAFloor() {
        FastWorld world = ArrayWorldAccess.floor(30);
        sim = new FastSimulator(Movement189.on(world));
        sim.setStartPosition(new Vec3dCore(0.5, 0.0, 0.5));
        sim.setStartVelocity(Vec3dCore.GROUND_REST_VELOCITY);
        sim.setStartYaw(-90f);
        inputs.getRows().add(new InputRow());
        inputs.getRows().add(new InputRow());
        names.put(Key.MARK, "B");
        names.put(Key.START, "N");
        names.put(Key.END, "M");
        names.put(Key.SEARCH, "R");
        names.put(Key.UI, "L");
        search = new RouteSearchController(inputs, state, sim, new ArrayWorldAccess(world, sim), row -> {
            play(row);
            return sim.saveCheckpoint();
        }, () -> { }, t -> { });
        settings.viewRoute = true;
        span = new RouteSpan(inputs, state, search, settings, selection, this);
        keys = new RouteKeys(span, search, settings, selection, inputs::rowSignatureHash, this);
        keys.setClock(() -> now);
    }

    @Override
    public TickState stateAt(int row) {
        if (!simulated || row < 0 || row > inputs.size()) return null;
        play(row);
        return new TickState(sim.getCurrentPosition(), sim.isCurrentOnGround() && !(floatsAtTheEnd && row == inputs.size()), false, false,
                sim.getCurrentYaw(), null, sim.getCurrentVelocity(), false, Double.NaN);
    }

    @Override
    public Float pitchAt(int row) {
        return 0f;
    }

    @Override
    public String keyName(Key key) {
        return names.get(key);
    }

    @Override
    public void simulateTo(int row) {
        simulations++;
    }

    @Override
    public String blocker() {
        return blocker;
    }

    @Override
    public void storeUndo() {
        stored++;
    }

    @Override
    public void say(String slot, String text, int color) {
        said.add(text);
    }

    String lastSaid() {
        return said.isEmpty() ? "" : said.get(said.size() - 1);
    }

    private void play(int rows) {
        sim.resetToStart();
        for (int i = 0; i < rows; i++) {
            sim.applyInput(inputs.get(i));
            sim.tick();
        }
    }

    Panel panel() {
        now += SECOND;
        keys.panel();
        now += SECOND;
        return keys.panel();
    }

    String box() {
        return panel().toString();
    }

    void rows(int count) {
        while (inputs.size() < count) inputs.getRows().add(new InputRow());
    }

    void walk(int count) {
        while (inputs.size() < count) {
            InputRow row = new InputRow();
            row.setKeyActive(InputRow.Key.W, true);
            inputs.getRows().add(row);
        }
    }

    void twentyRows() {
        rows(20);
        span.setMode(Mode.IMPROVE);
    }

    static Constraint x(double from) {
        return Constraint.range(Constraint.Field.X, from, from + 1.0, true, true);
    }

    int mark(double from) {
        int row = span.rowForMark(NOTHING, true);
        state.tickConstraints(row).getConstraints().add(x(from));
        return row;
    }

    void untilDone() {
        ArrayWorldAccess.untilDone(search);
        search.poll();
        keys.poll();
    }

    void searchToTheEnd() {
        now += 10 * SECOND;
        keys.press();
        untilDone();
    }

    int route(double to) {
        mark(to);
        searchToTheEnd();
        return search.foundTicks();
    }
}
