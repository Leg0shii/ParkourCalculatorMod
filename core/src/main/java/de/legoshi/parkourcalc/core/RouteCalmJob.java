package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

final class RouteCalmJob {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.calmsOutside"));

    static final class Answer {
        double before;
        double after;
        List<InputRow> rows;
    }

    private final WaveRoute build;
    private final List<InputRow> known;
    private final boolean quick;
    private volatile boolean stopped;

    private RouteCalmJob(WaveRoute build, List<InputRow> known, boolean quick) {
        this.build = build;
        this.known = known;
        this.quick = quick;
    }

    static Answer outside(RouteKeeper.Ask ask, FastWorld base, List<InputRow> known, boolean quick, BooleanSupplier stopped) throws IOException {
        if (!ON || Sines.kind() == Sines.Kind.ASKED) return null;
        DataInputStream in = RouteHelper.calm(job(ask, base, known, quick), stopped);
        return in == null ? null : answer(in);
    }

    static RouteHelperWire.Writer job(RouteKeeper.Ask ask, FastWorld base, List<InputRow> known, boolean quick) {
        return b -> {
            RouteHelperWire.world(b, base);
            RouteHelperWire.start(b, ask.from);
            RouteHelperWire.rows(b, ask.before == null ? Collections.<InputRow>emptyList() : Collections.singletonList(ask.before));
            List<Constraint> all = ask.where.constraints();
            b.writeInt(all.size());
            for (Constraint c : all) RouteHelperWire.constraint(b, c);
            AABB region = ask.where.region();
            b.writeDouble(region.min.y == region.max.y ? region.min.y : Double.NaN);
            RouteHelperWire.rows(b, known);
            b.writeBoolean(quick);
        };
    }

    static Answer answer(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        Answer a = new Answer();
        a.before = in.readDouble();
        a.after = in.readDouble();
        a.rows = RouteHelperWire.rows(in);
        return a;
    }

    static RouteCalmJob read(DataInputStream in) throws IOException {
        FastWorld base = RouteHelperWire.world(in);
        FastRoute.Start start = RouteHelperWire.start(in);
        List<InputRow> before = RouteHelperWire.rows(in);
        int count = in.readInt();
        List<Constraint> all = new ArrayList<Constraint>(count);
        for (int i = 0; i < count; i++) all.add(RouteHelperWire.constraint(in));
        ConstraintGoal where = new ConstraintGoal(all, in.readDouble());
        List<InputRow> known = RouteHelperWire.rows(in);
        WaveRoute build = new WaveRoute(base, FastRoute.standing(base, start), where, null, before.isEmpty() ? null : before.get(0)).timeline(null);
        return new RouteCalmJob(build.threads(RouteWay.THREADS), known, in.readBoolean());
    }

    byte[] work(int id) {
        Answer a = null;
        try {
            a = answer();
        } catch (RuntimeException e) {
            System.out.println("[PKC-ROUTE] not calmed in the own process: " + e);
        }
        final Answer found = a;
        return RouteHelperWire.pack(b -> {
            b.writeInt(id);
            b.writeBoolean(found != null);
            if (found == null) return;
            b.writeDouble(found.before);
            b.writeDouble(found.after);
            RouteHelperWire.rows(b, found.rows);
        });
    }

    private Answer answer() {
        if (stopped || !build.lands(known)) return null;
        Answer a = new Answer();
        a.before = build.rank(known);
        List<InputRow> calm = build.calm(known, quick);
        boolean same = calm != null && calm.size() == known.size() && build.lands(calm);
        a.rows = same ? calm : known;
        a.after = same ? build.rank(calm) : a.before;
        return a;
    }

    void stop() {
        stopped = true;
        build.cancel();
    }
}
