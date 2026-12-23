package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class PlanWholeTrunks {

    private static final long OWN = Long.MAX_VALUE;

    static final boolean ROOT_FIRST = !"false".equals(System.getProperty("pkc.whole.rootFirst"));

    private static final class Visit {
        final int depth;
        final PlanKey key;
        final PlanCells cells;
        final int found;

        Visit(int depth, PlanKey key, PlanCells cells, int found) {
            this.depth = depth;
            this.key = key;
            this.cells = cells;
            this.found = found;
        }
    }

    private final PlanWholeSolver solver;
    private final double possible;
    private final BooleanSupplier stopped;
    private Map<PlanKey, Boolean> refused = new ConcurrentHashMap<PlanKey, Boolean>();
    private Map<PlanKey, Integer> stays = new ConcurrentHashMap<PlanKey, Integer>();
    private Map<PlanKey, PlanWholeSolver.Hint> hints = new ConcurrentHashMap<PlanKey, PlanWholeSolver.Hint>();
    private Set<PlanKey> doubtful = ConcurrentHashMap.newKeySet();
    private int[] like;
    int[] faces;
    boolean rootFirst = ROOT_FIRST;
    private int start;
    private PlanWholeTails tails;
    private FastPlayer from;
    private List<PlanCandidate> stem = Collections.emptyList();
    private PlanWholeTrunks under;
    private boolean grabs;
    private final Deque<Visit> open = new ArrayDeque<Visit>();
    private final Map<PlanKey, List<PlanCells>> barren = new HashMap<PlanKey, List<PlanCells>>();
    private final Map<PlanKey, Integer> same = new HashMap<PlanKey, Integer>();
    private final Map<PlanCandidate, Integer> kinds = new IdentityHashMap<PlanCandidate, Integer>();
    private int found;
    private int shut;

    PlanWholeTrunks(PlanWholeSolver solver, double possible, BooleanSupplier stopped) {
        this.stopped = stopped;
        this.solver = solver;
        this.possible = possible;
    }

    PlanWholeTrunks later(PlanWholeTails tails, FastPlayer from) {
        PlanWholeTrunks out = new PlanWholeTrunks(solver, possible, stopped);
        out.like = like;
        out.rootFirst = rootFirst;
        out.faces = faces;
        out.start = PlanMap.NONE;
        out.tails = tails;
        out.from = from;
        return out;
    }

    PlanWholeTrunks after(List<PlanCandidate> stem) {
        return after(stem, null);
    }

    PlanWholeTrunks after(List<PlanCandidate> stem, PlanWholeTrunks under) {
        PlanWholeTrunks out = later(null, null);
        out.stem = stem;
        out.under = under;
        return out;
    }

    PlanWholeTrunks beside(PlanWholeSolver solver, BooleanSupplier stopped) {
        PlanWholeTrunks out = new PlanWholeTrunks(solver, possible, stopped);
        out.like = like;
        out.rootFirst = rootFirst;
        out.start = start;
        out.refused = refused;
        out.stays = stays;
        out.hints = hints;
        out.doubtful = doubtful;
        return out;
    }

    void over(PlanMap map, WindowScene scene) {
        start = map.origin.onGround ? map.start : PlanMap.NONE;
        like = alike(map, scene);
    }

    private static int[] alike(PlanMap map, WindowScene scene) {
        int[] out = new int[map.surfaces.length];
        List<List<double[]>> all = new ArrayList<List<double[]>>();
        for (int s = 0; s < out.length; s++) {
            out[s] = s;
            all.add(ground(map.surfaces[s], scene));
            for (int o = 0; o < s && out[s] == s; o++) {
                boolean same = map.surfaces[o].height == map.surfaces[s].height && map.surfaces[o].slipperiness == map.surfaces[s].slipperiness;
                out[s] = same && out[o] == o && equal(all.get(o), all.get(s)) ? o : s;
            }
        }
        return out;
    }

    private static List<double[]> ground(PlanSurface surface, WindowScene scene) {
        List<double[]> out = null;
        for (double[] r : surface.bouncy || surface.perch ? Collections.<double[]>emptyList() : surface.rects) {
            for (int x = WindowScene.floor(r[0]); x <= WindowScene.floor(r[1]); x++) {
                for (int z = WindowScene.floor(r[2]); z <= WindowScene.floor(r[3]); z++) {
                    WindowContact at = scene.contactAt(x + 0.5, surface.height, z + 0.5, false, surface.slipperiness);
                    if (at.kind == null || at.foreign != null || out != null && !equal(out, at.rects)) {
                        return null;
                    }
                    out = at.rects;
                }
            }
        }
        return out;
    }

    private static boolean equal(List<double[]> a, List<double[]> b) {
        boolean out = a != null && b != null && a.size() == b.size();
        for (int i = 0; out && i < a.size(); i++) {
            out = Arrays.equals(a.get(i), b.get(i));
        }
        return out;
    }

    private PlanKey plain(List<PlanTree.Landing> path) {
        if (like == null) {
            return PlanDeadEnds.whole(path);
        }
        List<PlanTree.Landing> kept = new ArrayList<PlanTree.Landing>(path.size());
        int at = start;
        for (PlanTree.Landing landing : path) {
            PlanReach.Leg leg = landing.leg;
            boolean stays = at >= 0 && landing.surface >= 0 && like[at] == like[landing.surface] && leg.exit == WindowContact.Exit.STEP && !leg.bumped() && leg.floor == PlanMap.NONE && leg.climb == null;
            if (!stays) {
                kept.add(landing);
            }
            at = landing.surface;
        }
        return PlanDeadEnds.whole(kept, like, faces);
    }

    int kind(PlanCandidate piece) {
        Integer known = kinds.get(piece);
        if (known == null) {
            PlanKey.Ink key = plain(piece.path).more().add(piece.ticks);
            if (piece.held != null) {
                key.add(faces == null ? piece.held.ladder : faces[piece.held.ladder]).add(piece.held.presses).add(piece.held.kicks).add(piece.trail[0][2]);
                key.add(piece.held.release).add(piece.held.turn).add(piece.held.slack);
            }
            known = same.computeIfAbsent(key.key(), k -> same.size());
            kinds.put(piece, known);
        }
        return known;
    }

    boolean refuses(PlanCandidate way) {
        return way.held == null && way.grab != null && refuses(way.path, () -> way);
    }

    boolean refuses(List<PlanTree.Landing> path, Supplier<PlanCandidate> way) {
        boolean out = shuts(path, way);
        found += out || refuses(plain(path), path, path, path.get(path.size() - 1).tick, way) ? 0 : 1;
        return out;
    }

    private boolean shuts(List<PlanTree.Landing> path, Supplier<PlanCandidate> way) {
        PlanReach.Leg leg = path.get(path.size() - 1).leg;
        for (int i = 1; i < path.size(); i++) {
            int leave = path.get(i).leg.leave;
            List<PlanTree.Landing> stem = path.subList(0, i);
            PlanKey stay = plain(stem);
            PlanKey own = PlanDeadEnds.whole(stem).with(OWN);
            if (leave >= Math.min(stays.getOrDefault(stay, Integer.MAX_VALUE), stays.getOrDefault(own, Integer.MAX_VALUE))) {
                return true;
            }
            PlanKey key = stay.with(leave);
            if (refuses(key, stem, stem, leave, way)) {
                stays.merge(refused.containsKey(key) ? stay : own, leave, Math::min);
                return true;
            }
        }
        if (leg.climb != null || leg.grab == null || leg.grab.touch - leg.grab.enter < 2) {
            return false;
        }
        PlanKey.Ink trunk = plain(path.subList(0, path.size() - 1)).more().add(leg.leave).add(leg.exit).add(leg.roof);
        trunk.add(faces == null ? leg.grab.ladder : faces[leg.grab.ladder]).add(leg.grab.enter).add(leg.brushed).add(leg.floor);
        return refuses(trunk.key(), path.subList(0, path.size() - 1), path, leg.grab.enter, way);
    }

    void begin(boolean grabs) {
        this.grabs = grabs;
        open.clear();
        barren.clear();
    }

    boolean misses(List<PlanTree.Landing> path, int landed, Supplier<PlanCandidate> way) {
        while (!open.isEmpty() && open.peek().depth >= path.size()) {
            Visit done = open.pop();
            if (grabs && done.found == found && !stopped.getAsBoolean()) {
                barren.computeIfAbsent(done.key, k -> new ArrayList<PlanCells>()).add(done.cells);
            }
        }
        PlanTree.Landing last = path.get(path.size() - 1);
        PlanKey key = plain(path).with(landed);
        PlanKey at = key.with(last.surface);
        for (PlanCells known : barren.getOrDefault(at, Collections.<PlanCells>emptyList())) {
            if (last.cells.inside(known)) {
                return true;
            }
        }
        if (refuses(key, path, path, landed, way)) {
            return true;
        }
        open.push(new Visit(path.size(), at, last.cells, found));
        return false;
    }

    private boolean refuses(PlanKey key, List<PlanTree.Landing> stem, List<PlanTree.Landing> path, int until, Supplier<PlanCandidate> way) {
        Boolean known = refused.get(key);
        if (known != null) {
            return known;
        }
        PlanKey own = key.with(PlanDeadEnds.whole(stem));
        if (doubtful.contains(own)) {
            found++;
            return true;
        }
        if (stopped.getAsBoolean()) {
            return false;
        }
        if (under != null && under.refuses(key, stem, path, until, way)) {
            refused.put(key, true);
            return true;
        }
        PlanCandidate first = way.get();
        boolean out = first == null || !fits(first, path, until);
        if (out && first != null && stopped.getAsBoolean()) {
            return false;
        }
        shut += out ? 1 : 0;
        if (out && (first == null || tails == null && !solver.proven)) {
            doubtful.add(own);
            found++;
        } else {
            refused.put(key, out);
        }
        return out;
    }

    boolean fits(PlanCandidate way) {
        return !refuses(plain(way.path), way.path, way.path, way.ticks, () -> way);
    }

    private boolean fits(PlanCandidate way, List<PlanTree.Landing> path, int until) {
        if (tails != null) {
            return tails.fits(way, from, until);
        }
        PlanKey all = PlanDeadEnds.whole(path);
        PlanWholeSolver.Hint own = hints.get(all);
        PlanWholeSolver.Hint near = own != null ? own : hints.get(PlanDeadEnds.whole(path.subList(0, path.size() - 1)));
        List<PlanCandidate> alone = new ArrayList<PlanCandidate>(stem);
        int before = 0;
        for (PlanCandidate piece : stem) {
            before += piece.ticks;
        }
        alone.add(way);
        if (!solver.begin(alone)) {
            return false;
        }
        if (near != null && rootFirst) {
            double miss = solver.atRoot(before + until, possible);
            if (!Double.isNaN(miss)) {
                if (miss <= possible) {
                    hints.put(all, solver.hint());
                }
                return miss <= possible;
            }
        }
        boolean out = near != null && solver.fits(before + until, possible, near);
        if (!out) {
            out = (near == null || solver.begin(alone)) && solver.relaxTo(before + until, possible) <= possible;
        }
        if (out) {
            hints.put(all, solver.hint());
        }
        return out;
    }

    int shut() {
        return shut;
    }

    int size() {
        return refused.size();
    }
}
