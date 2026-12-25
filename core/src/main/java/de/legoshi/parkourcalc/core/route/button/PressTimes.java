package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.hop.HopSearch;
import de.legoshi.parkourcalc.core.route.hop.HopTimes;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

final class PressTimes {

    private static final class Click {
        final int which;
        final int first;
        final int last;
        final int at;

        Click(int which, int first, int last, int at) {
            this.which = which;
            this.first = first;
            this.last = last;
            this.at = at;
        }
    }

    private static final int MOST = 5;
    private static final int LOOKS = 3;
    private static final int SOONER = 12;
    private static final int WIDER = 12;
    private static final double GRID = 0.05;
    private static final long WAY_NANOS = 2_000_000_000L;

    private final FastWorld[] plain;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final IntSupplier limit;
    private final Predicate<PressWay> lands;
    private final List<PressedBlocks> switches = new ArrayList<PressedBlocks>();
    private final Map<List<Object>, Boolean> seen = new ConcurrentHashMap<List<Object>, Boolean>();
    private final Set<List<Integer>> failed = ConcurrentHashMap.newKeySet();
    private volatile List<Click> found;

    PressTimes(FastWorld[] plain, FastPlayer origin, RouteGoal goal, List<PressedBlocks> near, BooleanSupplier over, IntSupplier limit, Predicate<PressWay> lands) {
        this.plain = plain;
        this.origin = origin;
        this.goal = goal;
        this.over = over;
        this.limit = limit;
        this.lands = lands;
        for (PressedBlocks press : near) {
            if (switches.size() < MOST && press.after == 0 && !press.opened(plain[0]).equals(plain[0]) && switches.stream().noneMatch(other -> meet(other, press))) {
                switches.add(press);
            }
        }
    }

    boolean helps() {
        return switches.size() > 1 && switches.stream().anyMatch(press -> !press.stays()) && Arrays.stream(plain).allMatch(world -> world == plain[0]);
    }

    private static boolean meet(PressedBlocks one, PressedBlocks other) {
        return one.hatches.stream().anyMatch(a -> other.hatches.stream().anyMatch(b -> Arrays.equals(a, b)));
    }

    void run(IntSupplier hands, int threads, Function<Runnable, Thread> crew) {
        List<HopTimes.Switch> all = new ArrayList<HopTimes.Switch>();
        for (PressedBlocks press : switches) {
            all.add(new HopTimes.Switch(boxes(press), press.stays() ? 0 : press.ticks));
        }
        List<HopTimes.Click> only = Collections.emptyList();
        for (boolean spent = false; !spent && !over.getAsBoolean(); ) {
            found = null;
            HopSearch search = new HopSearch(new HopTimes(all, this::moved, this::sees, only), origin.copy(), goal());
            search.shorterThan(limit.getAsInt());
            spent = search.run(() -> over.getAsBoolean() || found != null, hands, threads, crew, (keys, yaws, way) -> {
                List<Click> plan = new ArrayList<Click>();
                way.clicks().forEach(click -> plan.add(new Click(click.which, click.first, click.last, (click.first + click.last) / 2)));
                return finishes(way, new PressWay(origin, plain), plan, 0, keys, yaws, System.nanoTime() + WAY_NANOS);
            });
            only = new ArrayList<HopTimes.Click>();
            for (Click click : found == null ? Collections.<Click>emptyList() : found) {
                only.add(new HopTimes.Click(click.which, click.at - SOONER, click.at + 1));
            }
            spent &= found == null;
        }
    }

    private boolean finishes(HopSearch.Way way, PressWay at, List<Click> plan, int next, int[] keys, float[] yaws, long until) {
        int past = at.keys.length;
        if (next == plan.size()) {
            PressWay last = at.walk(keys, yaws);
            boolean lands = GoalReach.of(goal).reached(last.player) && this.lands.test(last);
            found = lands ? plan : found;
            return lands;
        }
        Click click = wider(at, plan, next, keys, yaws);
        int first = Math.max(1, click.first - past);
        PressedBlocks press = first >= at.worlds.length ? null : now(at.worlds[first - 1], switches.get(click.which));
        List<PressLook.Start> starts = press == null ? Collections.<PressLook.Start>emptyList() : PressLook.along(at.worlds, worlds(plan, past), press, at.player, keys, yaws, first, click.last - past);
        FastPlayer[] old = PressLook.play(worlds(plan, past), at.player, keys, yaws);
        for (PressLook.Start start : starts.subList(0, Math.min(LOOKS, starts.size()))) {
            List<Click> fixed = new ArrayList<Click>(plan);
            fixed.set(next, new Click(click.which, click.first, click.last, past + start.click));
            if (failed.contains(ticks(fixed, next))) {
                continue;
            }
            boolean[] done = {false};
            HopSearch.Keys goesOn = (k, y) -> {
                int[] allKeys = keys.clone();
                float[] allYaws = yaws.clone();
                System.arraycopy(k, 0, allKeys, 0, k.length);
                System.arraycopy(y, 0, allYaws, 0, k.length);
                int from = start.click + 1;
                PressWay then = !reached(worlds(fixed, past), at.player, allKeys, allYaws) ? null
                        : at.press(press, start.click, Arrays.copyOf(allKeys, from), Arrays.copyOf(allYaws, from));
                done[0] = then != null && then.isSeen() && finishes(way, then, fixed, next + 1, Arrays.copyOfRange(allKeys, from, keys.length), Arrays.copyOfRange(allYaws, from, keys.length), until);
                return done[0];
            };
            if (!goesOn.take(start.keys, start.yaws)) {
                way.joins(past, old, start.keys, start.yaws, until, goesOn);
            }
            if (done[0]) {
                return true;
            }
            if (System.nanoTime() >= until) {
                break;
            }
            failed.add(ticks(fixed, next));
        }
        way.stuck(plan.get(next).last);
        return false;
    }

    private static List<Integer> ticks(List<Click> plan, int last) {
        List<Integer> out = new ArrayList<Integer>();
        for (Click click : plan.subList(0, last + 1)) {
            out.add(click.which);
            out.add(click.at);
        }
        return out;
    }

    private Click wider(PressWay at, List<Click> plan, int next, int[] keys, float[] yaws) {
        int past = at.keys.length;
        Click click = plan.get(next);
        int[] ends = {click.first, click.last};
        for (int side = 0; side < 2; side++) {
            for (int i = 1; i <= WIDER; i++) {
                List<Click> other = new ArrayList<Click>(plan);
                other.set(next, new Click(click.which, 0, 0, ends[side] + 2 * side - 1));
                if (ends[side] + 2 * side - 1 <= past || !fits(other, next) || !reached(worlds(other, past), at.player, keys, yaws)) {
                    break;
                }
                ends[side] += 2 * side - 1;
            }
        }
        return new Click(click.which, ends[0], ends[1], click.at);
    }

    private boolean fits(List<Click> plan, int which) {
        Click click = plan.get(which);
        boolean out = which + 1 >= plan.size() || click.at < plan.get(which + 1).first - 1;
        for (Click other : plan) {
            out &= other == click || other.which != click.which || switches.get(click.which).stays() || Math.abs(other.at - click.at) >= switches.get(click.which).ticks;
        }
        return out;
    }

    private boolean reached(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws) {
        return GoalReach.of(goal).reached(PressLook.play(worlds, from, keys, yaws)[keys.length]);
    }

    private FastWorld[] worlds(List<Click> plan, int from) {
        FastWorld[] out = new FastWorld[plain.length - from];
        for (int t = 0; t < out.length; t++) {
            int mask = 0;
            for (Click click : plan) {
                PressedBlocks press = switches.get(click.which);
                int since = t + from - click.at;
                mask ^= since >= 0 && since < press.ticks ? 1 << click.which : 0;
            }
            out[t] = moved(mask);
        }
        return out;
    }

    private static PressedBlocks now(FastWorld world, PressedBlocks press) {
        int[] at = press.button;
        List<PressedBlocks> found = press.byHand() ? PressedBlocks.findByHand(world, at, at) : PressedBlocks.findSwitches(world, at, at);
        return found.isEmpty() ? null : found.get(0);
    }

    private FastWorld moved(int mask) {
        FastWorld out = plain[0];
        for (int i = 0; i < switches.size(); i++) {
            out = (mask & 1 << i) == 0 ? out : switches.get(i).opened(out);
        }
        return out;
    }

    private List<double[]> boxes(PressedBlocks press) {
        List<double[]> out = new ArrayList<double[]>();
        for (FastWorld world : new FastWorld[]{plain[0], press.opened(plain[0])}) {
            for (int[] at : press.hatches) {
                BlockKind k = world.at(at[0], at[1], at[2]);
                for (int i = 0; i < k.boxCount; i++) {
                    double[] box = Arrays.copyOfRange(k.boxes, 6 * i, 6 * i + 6);
                    Arrays.setAll(box, side -> box[side] + at[side % 3]);
                    out.add(box);
                }
            }
        }
        return out;
    }

    private boolean sees(int which, double[] box, double y, FastWorld world) {
        int[] button = switches.get(which).button;
        double[] xs = {Math.max(box[0], Math.min(box[1], button[0] + 0.5)), box[0], box[1]};
        double[] zs = {Math.max(box[2], Math.min(box[3], button[2] + 0.5)), box[2], box[3]};
        for (int i = 0; i < 9; i++) {
            long x = Math.round(xs[i / 3] / GRID);
            long z = Math.round(zs[i % 3] / GRID);
            if (seen.computeIfAbsent(Arrays.<Object>asList(which, x, z, (float) y, world), key -> sees(button, x * GRID, y, z * GRID, world))) {
                return true;
            }
        }
        return false;
    }

    private boolean sees(int[] button, double x, double y, double z, FastWorld world) {
        FastPlayer at = origin.copy();
        Movement189.on(world).setPosition(at, x, y, z);
        return ButtonRay.near(at, button, 0.0) && PressLook.seen(world, at, button).length > 0;
    }

    private HopGoal goal() {
        AABB r = GoalArea.closed(goal.region(), origin);
        return HopGoal.stand(r.min.x, r.max.x, r.min.z, r.max.z, r.min.y);
    }
}
