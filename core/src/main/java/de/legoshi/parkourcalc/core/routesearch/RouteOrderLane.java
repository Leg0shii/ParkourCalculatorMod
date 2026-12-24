package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;

final class RouteOrderLane {

    private static final int BATCH = 16;
    private static final int SPARE = 4;
    private static final double EVERY = Double.parseDouble(System.getProperty("pkc.order.steerEvery", "3"));
    private static final int FEW = 1;
    private static final int WINDOWS = Integer.getInteger("pkc.order.windows", 12);
    private static final int LANDED_EACH = 6;
    private static final int NEAR = 4;
    private static final int WORTH = 2;
    private static final boolean REPAIRS = Boolean.getBoolean("pkc.order.repairs");
    private static final int SOON = Integer.getInteger("pkc.order.soon", 3);
    private static final double SOON_MISS = 0.06;
    private static final boolean SPREADS = !"false".equals(System.getProperty("pkc.order.spreads"));
    private static final boolean DEEP_LOOPS = !"false".equals(System.getProperty("pkc.order.deepLoops"));
    private static final boolean DEEP = !"false".equals(System.getProperty("pkc.order.deep"));
    private static final int BEYOND_ROUNDS = Integer.getInteger("pkc.order.beyondRounds", 4);
    private static final int BEYOND_EACH = 4;
    private static final int BEYOND_APART = 12;
    private static final int BEYOND_PATIENCE = 40;
    private static final boolean ONWARDS = !"false".equals(System.getProperty("pkc.order.onwards"));
    private static final int ONWARDS_BACK = Integer.getInteger("pkc.order.onwardsBack", 2);
    private static final int LEVEL_NEAR = Integer.getInteger("pkc.order.levelNear", 6);
    private static final double LEVEL_MISS = Double.parseDouble(System.getProperty("pkc.order.levelMiss", "0.1"));
    private static final int LEVELS = Integer.getInteger("pkc.order.levels", 4);
    private static final double REREAD_MISS = Double.parseDouble(System.getProperty("pkc.order.rereadMiss", "0.005"));
    private static final int LONGER = Integer.getInteger("pkc.order.longer", 1);
    private final Set<String> levels = new HashSet<String>();
    private final List<RouteOrderLabel> others = new ArrayList<RouteOrderLabel>();
    private static final int CLOSER = 2;
    private static final boolean RACES = !"false".equals(System.getProperty("pkc.order.races"));
    private static final long WAITS_NANOS = 200000000L;
    private static final double SLACK = 1.0;
    private static final boolean RESTS = "true".equals(System.getProperty("pkc.order.loopsRest"));
    private static final int PATIENCE = Integer.getInteger("pkc.order.patience", 100);
    private static final boolean TUNES_FIRST = !"false".equals(System.getProperty("pkc.order.tunesFirst"));
    private static final int SWAPS = Integer.getInteger("pkc.order.swaps", 80);
    private static final boolean CUTS = !"false".equals(System.getProperty("pkc.order.loops"));

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final RouteChainMap map;
    private final int threads;
    private final BooleanSupplier stopped;
    Consumer<String> note;
    Consumer<PlanSearch.Given> found = route -> { };
    IntConsumer planned = ticks -> { };
    Runnable read = () -> {
    };
    RouteOrder.Config config = new RouteOrder.Config();
    RouteOrder search;
    double[][] known;
    FastPlayer[] states;
    private RouteOrderPast past;
    private volatile int keeps;
    private volatile Landed landed;
    private List<RouteOrderLabel> traced = Collections.<RouteOrderLabel>emptyList();
    boolean wide;
    boolean fresh;
    BooleanSupplier rereads = () -> false;
    boolean again;
    RouteOrderWindows windows;
    private PlanSearch.Given best;
    private long steered;
    private ForkJoinPool helpers;
    private int plannedTicks;
    private final Set<String> seen = new HashSet<String>();
    private final Map<String, Integer> fails = new ConcurrentHashMap<String, Integer>();

    RouteOrderLane(IntFunction<FastWorld> worlds, RouteGoal goal, RouteChainMap map, int threads, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.goal = goal;
        this.map = map;
        this.threads = threads;
        this.stopped = stopped;
    }

    PlanSearch.Given better(FastPlayer start, double[][] real) {
        AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = rects(region);
        config.target = real.length - 1 + SPARE;
        config.stopped = stopped;
        config.threads = threads;
        config.note = config.note == null ? note : config.note;
        PlanMap begun = same(start, map.map.origin) ? map.map : RouteOrder.begun(map.map, start);
        search = new RouteOrder(map, begun, region, config);
        search.from = same(start, map.map.origin) || begun != map.map ? begun.origin : start;
        search.scene.worlds = worlds;
        search.scene.rich = config.rich;
        RouteOrderLabel end = search.trace(real);
        read.run();
        if (end == null || !end.ends) {
            return null;
        }
        search.ends.add(end);
        landed = null;
        past = states == null || states.length != real.length ? null : new RouteOrderPast(states, worlds);
        traced = end.settled().chain();
        ForkJoinPool crew = new ForkJoinPool(threads);
        helpers = crew;
        try {
            if (wide) {
                land(crew, start, rects, real.length - 1);
            }
            RouteOrderLabel dry = null;
            boolean rests = false;
            double closest = Double.POSITIVE_INFINITY;
            if (fresh) {
                land(start, rects, end, end.tick);
            }
            end = LOOPS_LEAD && CUTS ? straight(start, rects, end) : end;
            while (end != null && !stopped.getAsBoolean()) {
                if (end == dry && closest < REREAD_MISS * REREAD_MISS && rereads.getAsBoolean()) {
                    again = true;
                    break;
                }
                boolean tunes = TUNES_FIRST && end != dry;
                end = tunes ? end : without(start, rects, end, real, rests);
                tunes |= TUNES_FIRST && (end != dry || rests);
                int was = end.tick;
                steers(start, rects, was - 1);
                search.nearly.clear();
                search.ends.clear();
                search.ends.add(end);
                boolean around = Boolean.getBoolean("pkc.order.around");
                if (tunes) {
                    int before = search.tuned;
                    config.brief = true;
                    config.patience = end == dry ? Integer.MAX_VALUE : PATIENCE;
                    config.briefSeconds = end == dry ? Double.POSITIVE_INFINITY : TUNED_SECONDS;
                    long t0 = System.nanoTime();
                    search.tune();
                    rests = search.tuned - before > config.patience || System.nanoTime() - t0 > config.briefSeconds * 1.0e9;
                    config.briefSeconds = Double.POSITIVE_INFINITY;
                    config.brief = false;
                    config.patience = Integer.MAX_VALUE;
                    if (note != null) {
                        note.accept("TUNED FIRST " + was + " to " + search.shortest() + " with " + search.tuned + " solves");
                    }
                    closest = search.shortfall;
                    land(crew, start, rects, was - 1);
                    dry = end;
                    for (RouteOrderLabel next : search.ends) {
                        dry = next.tick < dry.tick ? next : dry;
                    }
                    end = dry;
                    continue;
                }
                if (!around && SWAPS > 0 && LEVELS > 0 && !TUNES_FIRST) {
                    config.cheap = true;
                    search.tune();
                    config.cheap = false;
                    if (note != null) {
                        note.accept("CHEAPLY " + was + " to " + search.shortest() + " with " + search.tuned + " solves");
                    }
                    if (search.shortest() >= was && !stopped.getAsBoolean()) {
                        config.brief = true;
                        search.tune();
                        config.brief = false;
                        if (note != null) {
                            note.accept("BRIEFLY " + was + " to " + search.shortest() + " with " + search.tuned + " solves");
                        }
                    }
                }
                if (!around && SWAPS > 0 && LEVELS > 0) {
                    if (search.shortest() >= was && !stopped.getAsBoolean()) {
                        level(start, rects, end, was, 0);
                    }
                    if (search.shortest() >= was && !stopped.getAsBoolean()) {
                        RouteOrderLabel next = closer(start, rects, end);
                        if (next != end) {
                            end = next;
                            continue;
                        }
                        search.nearly.clear();
                        search.ends.clear();
                        search.ends.add(end);
                        if (RouteOrder.BEYOND > 0 && (DEEP || !near.isEmpty() || !search.apart.isEmpty()) && !stopped.getAsBoolean()) {
                            search.deep(DEEP);
                            RouteOrderLabel sooner = DEEP ? closer(start, rects, end) : end;
                            sooner = DEEP && sooner == end && !stopped.getAsBoolean() ? looser(start, rects, end) : sooner;
                            if (sooner != end) {
                                search.deep(false);
                                end = sooner;
                                continue;
                            }
                            search.nearly.clear();
                            search.ends.clear();
                            search.ends.add(end);
                            if (!stopped.getAsBoolean()) {
                                beyond(start, rects, end);
                            }
                            search.deep(false);
                        }
                    }
                }
                if (!around && search.shortest() >= was && !stopped.getAsBoolean()) {
                    steers(start, rects, was - 1);
                    search.nearly.clear();
                    search.ends.clear();
                    search.ends.add(end);
                    search.tune();
                }
                if (note != null) {
                    note.accept("TUNED " + was + " to " + search.shortest() + " with " + search.tuned + " solves");
                }
                if (search.shortest() >= was && !stopped.getAsBoolean()) {
                    for (int longer = 1; longer <= LONGER && search.shortest() >= was && !stopped.getAsBoolean(); longer++) {
                        level(start, rects, end, was, longer);
                    }
                    if (search.shortest() >= was && !stopped.getAsBoolean()) {
                        nearly(end, was);
                    }
                }
                if (wide && search.shortest() >= was) {
                    search.detours(end);
                    if (note != null) {
                        note.accept("DETOURS of " + was + ": " + search.ends.size() + " shorter, " + search.nearly.size() + " near, " + search.joins + " joined " + search.wholes + " solved, shortest " + search.shortest());
                    }
                    if (note != null) {
                        search.nearly.values().forEach(near -> note.accept("NEARLY " + near.tick + " " + Math.sqrt(near.miss) + search.ticks(near) + search.order(near)));
                    }
                    if (search.ends.isEmpty()) {
                        search.tune();
                    }
                }
                land(crew, start, rects, was - 1);
                end = null;
                for (RouteOrderLabel next : search.ends) {
                    end = next.tick < was && (end == null || next.tick < end.tick) ? next : end;
                }
            }
        } finally {
            crew.shutdown();
        }
        return best;
    }

    private void steers(FastPlayer start, List<double[]> rects, int most) {
        search.breaks = this::broke;
        search.steers = (label, must) -> due(label) || must ? land(start, rects, label, most) : RouteOrderTune.OPEN;
    }

    private final Map<String, RouteOrderLabel> near = new HashMap<String, RouteOrderLabel>();
    private final Set<String> repaired = new HashSet<String>();

    private RouteOrderLabel looped;

    private static final boolean LOOPS_LEAD = !"false".equals(System.getProperty("pkc.order.loopsLead"));

    private RouteOrderLabel straight(FastPlayer start, List<double[]> rects, RouteOrderLabel end) {
        RouteOrderLabel out = end;
        while (out != looped && !stopped.getAsBoolean()) {
            looped = out;
            near.clear();
            search.anew();
            search.loops(out);
            near.putAll(search.nearly);
            out = landed(start, rects, out, "LOOPS FIRST");
        }
        return out;
    }

    private RouteOrderLabel without(FastPlayer start, List<double[]> rects, RouteOrderLabel end, double[][] real, boolean rests) {
        RouteOrderLabel out = end;
        while (!stopped.getAsBoolean()) {
            out = hung(start, rects, out);
            RouteOrderLabel was = out;
            boolean again = was == looped;
            if (!again) {
                near.clear();
            }
            search.anew();
            if (CUTS && !again) {
                search.loops(was);
                near.putAll(search.nearly);
                out = landed(start, rects, was, "LOOPS");
                out = out == was && !CLOSE_LATE ? fitted(start, rects, was, near.values(), CLOSELY, CLOSE_SECONDS, "CLOSE") : out;
                looped = was;
            }
            if (out == was && rests && RESTS && !stopped.getAsBoolean()) {
                return out;
            }
            if (out == was && windows != null && windows.size() > 0 && !stopped.getAsBoolean()) {
                List<List<RouteOrderLabel>> chains = windows.chains(search, real, traced, was.chain(), WINDOWS, stopped);
                search.meets(was, chains);
                near.putAll(search.nearly);
                out = landed(start, rects, was, "WINDOWS " + chains.size() + " of " + windows.size());
            }
            if (out == was && SWAPS > 0 && !stopped.getAsBoolean()) {
                long t0 = System.nanoTime();
                RouteOrderLabel[] closer = {was};
                search.closes = fresh -> {
                    closer[0] = fitted(start, rects, was, fresh, CLOSELY, CLOSE_SECONDS, "CLOSE NOW");
                    return closer[0] != was;
                };
                int count = search.swaps(was, SWAPS, SLACK);
                search.closes = null;
                double took = (System.nanoTime() - t0) / 1.0e9;
                near.putAll(search.nearly);
                out = closer[0] != was ? closer[0] : landed(start, rects, was, String.format(Locale.ROOT, "SWAPS %d, %.1f s,", count, took));
                out = out == was && CLOSE_LATE ? fitted(start, rects, was, near.values(), CLOSELY, CLOSE_SECONDS, "CLOSE") : out;
                boolean close = near.values().stream().anyMatch(label -> label.tick <= was.tick - SOON && label.miss < SOON_MISS * SOON_MISS);
                out = out == was && SOON > 0 && close ? spread(start, rects, was) : out;
            }
            if (out == was) {
                return out;
            }
        }
        return out;
    }

    private final Set<List<Object>> hangs = new HashSet<List<Object>>();

    private RouteOrderLabel hung(FastPlayer start, List<double[]> rects, RouteOrderLabel was) {
        List<RouteOrderLabel> chain = was.chain();
        boolean asks = false;
        for (int i = 0; RouteOrderTune.HANGS > 0 && i < chain.size(); i++) {
            PlanReach.Leg leg = chain.get(i).leg;
            if (leg != null && leg.climb != null && leg.climb.touch - leg.climb.enter >= RouteOrderTune.HANGS) {
                List<Object> key = new ArrayList<Object>();
                for (RouteOrderLabel to : chain.subList(Math.max(0, i - 2), Math.min(chain.size(), i + 2))) {
                    key.addAll(Arrays.<Object>asList(to.surface, to.run, to.tick - to.leaves()));
                }
                asks |= hangs.add(key);
            }
        }
        if (!asks || stopped.getAsBoolean()) {
            return was;
        }
        steers(start, rects, was.tick - 1);
        search.nearly.clear();
        search.ends.clear();
        search.ends.add(was);
        config.hangs = true;
        search.tune();
        config.hangs = false;
        search.ends.removeIf(label -> label.tick >= was.tick);
        return landed(start, rects, was, "HANGS");
    }

    private static final boolean CLOSE_LATE = !"false".equals(System.getProperty("pkc.order.closeLate"));

    private RouteOrderLabel looser(FastPlayer start, List<double[]> rects, RouteOrderLabel was) {
        if (!CUTS || !DEEP_LOOPS) {
            return was;
        }
        search.anew();
        search.loops(was);
        near.putAll(search.nearly);
        return landed(start, rects, was, "DEAR LOOPS");
    }

    private RouteOrderLabel closer(FastPlayer start, List<double[]> rects, RouteOrderLabel was) {
        RouteOrderLabel out = spread(start, rects, was);
        if (out == was && !stopped.getAsBoolean()) {
            int count = search.swaps(was, CLOSER * SWAPS, 0.0);
            near.putAll(search.nearly);
            out = landed(start, rects, was, "CLOSE SWAPS " + count);
            out = out == was ? spread(start, rects, was) : out;
        }
        return out == was && REPAIRS ? early(start, rects, was, 0) : out;
    }

    private static final double TUNED_SECONDS = Double.parseDouble(System.getProperty("pkc.order.tunedSeconds", "3"));
    private static final int FITTED = Integer.getInteger("pkc.order.fittedSolves", 3000);
    private static final double FITTED_SECONDS = Double.parseDouble(System.getProperty("pkc.order.fittedSeconds", "8"));

    private RouteOrderLabel spread(FastPlayer start, List<double[]> rects, RouteOrderLabel was) {
        if (!SPREADS || near.isEmpty() || stopped.getAsBoolean()) {
            return was;
        }
        RouteOrderLabel sooner = fitted(start, rects, was, near.values(), CLOSE_FIRST ? RouteOrder.FITTED : CLOSELY, CLOSE_FIRST ? FITTED_SECONDS : CLOSE_SECONDS, "CLOSE");
        if (sooner != was || stopped.getAsBoolean()) {
            return sooner;
        }
        long t0 = System.nanoTime();
        int count = search.spread(was, near.values(), 0);
        double took = (System.nanoTime() - t0) / 1.0e9;
        RouteOrderLabel out = landed(start, rects, was, String.format(Locale.ROOT, "SPREADS %d, %.1f s,", count, took));
        return out != was ? out : fitted(start, rects, was, new ArrayList<RouteOrderLabel>(search.fitted.values()), RouteOrder.FITTED, FITTED_SECONDS, "FITTED");
    }

    private static final double CLOSELY = Double.parseDouble(System.getProperty("pkc.order.closely", "0.05"));
    private static final double CLOSE_SECONDS = Double.parseDouble(System.getProperty("pkc.order.closeSeconds", "3"));
    private static final boolean CLOSE_FIRST = Boolean.getBoolean("pkc.order.closeFirst");

    private RouteOrderLabel fitted(FastPlayer start, List<double[]> rects, RouteOrderLabel was, Collection<RouteOrderLabel> close, double most, double longest, String name) {
        List<RouteOrderLabel> all = close.stream().filter(label -> label.tick < was.tick && label.miss < most * most).sorted(Comparator.comparingDouble(label -> label.miss)).filter(label -> levels.add("fitted " + was.tick + " " + label.tick + search.order(label) + search.ticks(label))).limit(threads).collect(Collectors.toList());
        if (all.isEmpty() || stopped.getAsBoolean()) {
            return was;
        }
        Map<String, RouteOrderLabel> named = new HashMap<String, RouteOrderLabel>();
        all.forEach(label -> named.put(label.tick + search.order(label), label));
        long t0 = System.nanoTime();
        steers(start, rects, was.tick - 1);
        int quickly = config.quickly;
        double seconds = config.quickSeconds;
        config.once = true;
        config.quickly = FITTED;
        config.quickSeconds = longest;
        repaired(named, was.tick);
        config.quickly = quickly;
        config.quickSeconds = seconds;
        config.once = false;
        return landed(start, rects, was, String.format(Locale.ROOT, "%s %d, %.1f s,", name, all.size(), (System.nanoTime() - t0) / 1.0e9));
    }

    private RouteOrderLabel early(FastPlayer start, List<double[]> rects, RouteOrderLabel was, int worth) {
        Map<String, RouteOrderLabel> soon = new HashMap<String, RouteOrderLabel>(near);
        soon.values().removeIf(label -> search.hoped(label) >= was.tick - worth || repaired.contains(search.order(label)));
        if (soon.isEmpty() || stopped.getAsBoolean()) {
            return was;
        }
        steers(start, rects, was.tick - 1);
        config.once = true;
        repaired(soon, was.tick);
        search.asked.forEach(label -> repaired.add(search.order(label)));
        config.once = false;
        return landed(start, rects, was, "REPAIRED " + soon.size());
    }

    private void nearly(RouteOrderLabel end, int was) {
        repaired(near, was);
        search.nearly.clear();
        if (search.ends.isEmpty()) {
            search.ends.add(end);
        }
    }

    private void beyond(FastPlayer start, List<double[]> rects, RouteOrderLabel end) {
        search.ends.clear();
        Map<String, RouteOrderLabel> all = new HashMap<String, RouteOrderLabel>(near);
        search.apart.values().stream().sorted(Comparator.comparingDouble(search::hoped)).limit(BEYOND_APART).forEach(label -> all.put(label.tick + search.order(label), label));
        search.spread(end, all.values(), RouteOrder.BEYOND);
        search.ends.removeIf(label -> !levels.add(label.tick + search.order(label)));
        for (int round = 0; !search.ends.isEmpty() && !stopped.getAsBoolean(); round++) {
            String ticks = search.ends.stream().map(label -> label.tick).collect(Collectors.toList()).toString();
            tuned(start, rects, end.tick, RouteOrder.BEYOND, Math.min(BEYOND_EACH, search.ends.size()), false);
            if (note != null) {
                note.accept("BEYOND " + round + " of " + end.tick + ": " + ticks + ", shortest " + search.shortest());
            }
            if (search.ends.isEmpty() || search.shortest() < end.tick || round >= BEYOND_ROUNDS) {
                break;
            }
            RouteOrderLabel other = search.ends.get(0);
            search.nearly.clear();
            search.ends.clear();
            search.swaps(other, SWAPS, 0.0);
            if (search.ends.isEmpty() && !stopped.getAsBoolean()) {
                List<RouteOrderLabel> close = new ArrayList<RouteOrderLabel>(search.nearly.values());
                close.addAll(search.apart.values());
                search.spread(other, close, 0);
            }
            search.ends.removeIf(label -> label.tick >= other.tick || !levels.add(label.tick + search.order(label)));
        }
        search.nearly.clear();
        search.ends.removeIf(label -> label.tick >= end.tick);
        if (search.ends.isEmpty()) {
            search.ends.add(end);
        }
    }

    private void tuned(FastPlayer start, List<double[]> rects, int was, int longer, int count, boolean once) {
        steers(start, rects, was - 1);
        config.once = once;
        config.brief = !once;
        config.patience = once ? Integer.MAX_VALUE : BEYOND_PATIENCE;
        int tuned = config.tuned;
        int target = config.target;
        config.tuned = count;
        config.target = was + longer + config.spare;
        config.sooner = was - 1;
        search.tune();
        config.tuned = tuned;
        config.target = target;
        config.sooner = Integer.MAX_VALUE;
        config.once = false;
        config.brief = false;
        config.patience = Integer.MAX_VALUE;
    }

    private static final int EVENLY = Integer.getInteger("pkc.order.evenly", 600);
    private static final double EVENLY_SECONDS = Double.parseDouble(System.getProperty("pkc.order.evenlySeconds", "3"));

    private void evenly(FastPlayer start, List<double[]> rects, int was, int longer) {
        if (EVENLY <= 0 || longer > 0 || search.shortest() < was || stopped.getAsBoolean()) {
            return;
        }
        List<RouteOrderLabel> all = new ArrayList<RouteOrderLabel>(search.ends);
        List<RouteOrderLabel> same = all.stream().filter(label -> label.tick == was && label.miss <= RouteOrder.SOLVED).limit(threads).collect(Collectors.toList());
        if (same.isEmpty()) {
            return;
        }
        long t0 = System.nanoTime();
        int quickly = config.quickly;
        double seconds = config.quickSeconds;
        search.nearly.clear();
        search.ends.clear();
        search.ends.addAll(same);
        config.quickly = EVENLY;
        config.quickSeconds = EVENLY_SECONDS;
        tuned(start, rects, was, 0, same.size(), true);
        config.quickly = quickly;
        config.quickSeconds = seconds;
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "EVENLY %d of %d in %.1f s, shortest %d", same.size(), was, (System.nanoTime() - t0) / 1.0e9, search.shortest()));
        }
        if (search.shortest() >= was) {
            search.ends.clear();
            search.ends.addAll(all);
        }
    }

    private void level(FastPlayer start, List<double[]> rects, RouteOrderLabel end, int was, int longer) {
        for (int round = 0; round < LEVELS && search.shortest() >= was && !stopped.getAsBoolean(); round++) {
            RouteOrderLabel from = round == 0 ? end : others.get(round - 1);
            if (round == 0) {
                others.clear();
            }
            search.level(from, SWAPS, longer);
            search.ends.removeIf(label -> !levels.add(label.tick + search.order(label)));
            others.addAll(search.ends);
            List<RouteOrderLabel> close = search.nearly.values().stream().filter(label -> label.tick <= was + longer && label.miss < LEVEL_MISS * LEVEL_MISS).sorted(Comparator.comparingDouble(label -> label.miss)).filter(label -> levels.add("near " + label.tick + search.order(label))).limit(LEVEL_NEAR).collect(Collectors.toList());
            search.nearly.clear();
            int count = search.ends.size();
            if (count > 0) {
                tuned(start, rects, was, longer, count, true);
                evenly(start, rects, was, longer);
            }
            if (!close.isEmpty() && search.shortest() >= was && !stopped.getAsBoolean()) {
                List<RouteOrderLabel> before = new ArrayList<RouteOrderLabel>(search.ends);
                search.ends.clear();
                close.forEach(label -> search.nearly.put(label.tick + search.order(label), label));
                tuned(start, rects, was, longer, close.size(), true);
                evenly(start, rects, was, longer);
                search.nearly.clear();
                List<RouteOrderLabel> settled = search.ends.stream().filter(label -> levels.add(label.tick + search.order(label))).collect(Collectors.toList());
                others.addAll(settled);
                if (note != null) {
                    note.accept("LEVEL NEAR " + round + " of " + was + ": " + close.stream().map(label -> String.format(Locale.ROOT, "%.3f", Math.sqrt(label.miss))).collect(Collectors.toList()) + ", " + settled.size() + " settled, shortest " + search.shortest());
                }
                search.ends.addAll(before);
            }
            if (note != null) {
                note.accept("LEVEL " + round + " of " + was + (longer > 0 ? " and " + longer : "") + ": " + count + " orders, shortest " + search.shortest());
            }
            if (round >= others.size()) {
                break;
            }
        }
        search.ends.removeIf(label -> label.tick >= was);
        if (search.ends.isEmpty()) {
            search.ends.add(end);
        }
    }

    private void repaired(Map<String, RouteOrderLabel> near, int was) {
        search.ends.clear();
        search.nearly.clear();
        for (RouteOrderLabel label : near.values()) {
            search.nearly.merge(search.order(label), label, (a, b) -> search.hoped(b) < search.hoped(a) ? b : a);
        }
        int target = config.target;
        int tuned = config.tuned;
        config.target = was - 1;
        config.tuned = NEAR;
        if (!near.isEmpty() && !stopped.getAsBoolean()) {
            search.tune();
        }
        if (note != null) {
            note.accept("NEAR ORDERS of " + was + ": " + near.size() + ", now " + search.ends.stream().map(next -> next.tick).collect(Collectors.toList()));
        }
        config.target = target;
        config.tuned = tuned;
    }

    private static final boolean HOLDS = !"false".equals(System.getProperty("pkc.order.holds"));

    private RouteOrderLabel landed(FastPlayer start, List<double[]> rects, RouteOrderLabel was, String name) {
        RouteOrderLabel out = was;
        List<RouteOrderLabel> shorter = new ArrayList<RouteOrderLabel>(search.ends);
        shorter.sort(Comparator.comparingInt((RouteOrderLabel l) -> l.tick).thenComparingDouble(l -> l.miss));
        if (HOLDS && !shorter.isEmpty() && shorter.get(0).tick < was.tick) {
            planned.accept(shorter.get(0).tick);
        }
        for (int i = 0; i < Math.min(LANDED_EACH, shorter.size()) && out == was && !stopped.getAsBoolean(); i++) {
            out = land(start, rects, shorter.get(i), was.tick - 1) == RouteOrderTune.LANDS ? shorter.get(i) : was;
        }
        if (note != null) {
            note.accept(name + " in " + was.tick + ": " + shorter.size() + " shorter, now " + out.tick + ", near " + search.nearly.values().stream().map(near -> near.tick + " " + Math.sqrt(near.miss)).collect(Collectors.toList()));
        }
        return out;
    }

    private boolean due(RouteOrderLabel end) {
        synchronized (seen) {
            long now = System.nanoTime();
            boolean due = steered == 0L || now - steered > EVERY * 1.0e9 || plannedTicks - end.tick <= FEW;
            plannedTicks = end.tick;
            planned.accept(end.tick);
            steered = due ? now : steered;
            return due;
        }
    }

    private static List<double[]> rects(AABB region) {
        return Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return a.posX == b.posX && a.posY == b.posY && a.posZ == b.posZ && a.motionX == b.motionX && a.motionZ == b.motionZ;
    }

    PlanSearch.Given within(FastPlayer start, int most) {
        AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = rects(region);
        config.target = most + SPARE;
        config.spare = SPARE;
        config.threads = threads;
        config.stopped = stopped;
        search = new RouteOrder(map, region, config);
        search.from = same(start, map.map.origin) ? map.map.origin : start;
        search.scene.worlds = worlds;
        search.known = known;
        ForkJoinPool crew = new ForkJoinPool(threads);
        try {
            search.reached = () -> {
                land(crew, start, rects, most);
                return best != null;
            };
            search.search();
            land(crew, start, rects, most);
            if (best == null || best.keys.length > search.shortest()) {
                if (note != null) {
                    note.accept("lands without tuning: " + (best == null ? 0 : best.keys.length));
                }
                search.tune();
                land(crew, start, rects, most);
            }
        } finally {
            crew.shutdown();
        }
        return best;
    }

    private RouteOrderExact exact(List<double[]> rects) {
        RouteOrderExact exact = new RouteOrderExact(new RouteOrderFlight(search.scene, search.longest), worlds, goal, rects);
        exact.stopped = stopped;
        return exact;
    }

    private final Map<String, Integer> broken = new HashMap<String, Integer>();

    private int broke(RouteOrderLabel end) {
        synchronized (seen) {
            return broken.getOrDefault(search.ticks(end) + search.order(end), 0);
        }
    }

    private int land(FastPlayer start, List<double[]> rects, RouteOrderLabel end, int most) {
        String name = search.ticks(end) + search.order(end);
        synchronized (seen) {
            if (end.tick > most || best != null && best.keys.length <= end.tick || !seen.add(name)) {
                return fails.getOrDefault(name, RouteOrderTune.LANDS);
            }
        }
        List<RouteOrderLabel> chain = end.settled().chain();
        int from = after(chain, keeps);
        int failed = keeps;
        int kept = keeps;
        int broke = 0;
        RouteOrderExact exact = null;
        PlanSearch.Given way = onwards(rects, chain, end);
        while (way == null && exact == null || way == null && from >= 0 && !stopped.getAsBoolean()) {
            RouteOrderLabel at = from < 0 ? chain.get(0).before : chain.get(from);
            if (note != null && exact != null) {
                note.accept("KEEPS the first " + at.tick + " of " + end.tick + " after a miss at " + failed + ": " + exact.note().replaceAll("(?s).*steering ends", "steering ends"));
            }
            Raced raced = raced(rects, tick -> after(chain, at.tick + tick) >= 0, from < 0 ? start : past.at(at.tick), at, chain.subList(from + 1, chain.size()));
            exact = raced.exact;
            way = raced.way;
            way = way == null || from < 0 ? way : past.before(at.tick, way);
            failed = Math.max(at.tick + 1, at.tick + exact.reached);
            broke = way == null && broke == 0 ? failed : broke;
            from = after(chain, failed);
            kept = way == null && from >= 0 ? failed : kept;
        }
        boolean onwards = exact == null;
        keeps = onwards ? keeps : way == null ? keeps : Math.max(keeps, kept);
        if (note != null && !onwards) {
            note.accept("at once: " + exact.note() + " of" + search.ticks(end) + search.order(end));
        }
        synchronized (seen) {
            if (way != null && way.keys.length <= most && (best == null || way.keys.length < best.keys.length)) {
                best = way;
                landed = new Landed(chain, states(start, way), way);
                found.accept(way);
            }
        }
        if (way == null) {
            synchronized (seen) {
                broken.put(name, broke);
            }
            fails.put(name, Math.max(0, failed));
            return stopped.getAsBoolean() ? RouteOrderTune.OPEN : fails.get(name);
        }
        return RouteOrderTune.LANDS;
    }

    private static final boolean ONWARDS_ONCE = !"false".equals(System.getProperty("pkc.order.onwardsOnce"));

    private PlanSearch.Given onwards(List<double[]> rects, List<RouteOrderLabel> chain, RouteOrderLabel end) {
        Landed known = landed;
        int same = 0;
        while (known != null && same < Math.min(chain.size(), known.chain.size()) - 1 && same(chain.get(same), known.chain.get(same))) {
            same++;
        }
        int broke = -1;
        for (int back = ONWARDS_BACK, i = same - 1 - back; ONWARDS && i >= 0 && !stopped.getAsBoolean(); i--) {
            RouteOrderLabel at = chain.get(i);
            FastPlayer from = known.states[at.tick];
            if (at.surface < 0 || at.bounce > 0.0 || !from.onGround || Math.abs(from.posY - map.map.surfaces[at.surface].height) >= PlanReach.SAME) {
                continue;
            }
            RouteOrderExact exact = exact(rects);
            exact.tries = new int[] {0, 1};
            PlanSearch.Given way = exact.land(from, at.tick, at, chain.subList(i + 1, chain.size()));
            if (note != null) {
                note.accept((way == null ? "ONWARDS misses" : "ONWARDS lands") + " from " + at.tick + " of " + end.tick + ": " + exact.note().replaceAll("(?s).*steering ends", "steering ends"));
            }
            if (way != null) {
                return known.before(at.tick, way);
            }
            if (ONWARDS_ONCE && broke == at.tick + exact.reached) {
                return null;
            }
            broke = at.tick + exact.reached;
            i -= back;
            back *= 2;
        }
        return null;
    }

    private static boolean same(RouteOrderLabel a, RouteOrderLabel b) {
        return a.surface == b.surface && a.tick == b.tick && a.run == b.run;
    }

    private FastPlayer[] states(FastPlayer start, PlanSearch.Given way) {
        return states(worlds, start, way);
    }

    static FastPlayer[] states(IntFunction<FastWorld> worlds, FastPlayer start, PlanSearch.Given way) {
        FastPlayer[] out = new FastPlayer[way.keys.length + 1];
        Movement189 movement = Movement189.on(worlds.apply(0));
        out[0] = start.copy();
        for (int t = 0; t < way.keys.length; t++) {
            movement.world(worlds.apply(t));
            out[t + 1] = out[t].copy();
            out[t + 1].yaw = way.yaws[t];
            movement.tick(out[t + 1], way.keys[t]);
        }
        return out;
    }

    private static final class Landed {
        private final List<RouteOrderLabel> chain;
        private final FastPlayer[] states;
        private final PlanSearch.Given way;

        private Landed(List<RouteOrderLabel> chain, FastPlayer[] states, PlanSearch.Given way) {
            this.chain = chain;
            this.states = states;
            this.way = way;
        }

        private PlanSearch.Given before(int tick, PlanSearch.Given then) {
            int[] keys = Arrays.copyOf(way.keys, tick + then.keys.length);
            float[] yaws = Arrays.copyOf(way.yaws, tick + then.keys.length);
            System.arraycopy(then.keys, 0, keys, tick, then.keys.length);
            System.arraycopy(then.yaws, 0, yaws, tick, then.yaws.length);
            return new PlanSearch.Given(keys, yaws);
        }
    }

    private static final class Raced {
        RouteOrderExact exact;
        PlanSearch.Given way;
        boolean ends;
        int reached;

        synchronized void told(RouteOrderExact by, PlanSearch.Given found) {
            boolean first = exact == null || way == null && found != null;
            boolean stops = by.ends && !ends;
            reached = stops ? by.reached : ends ? reached : Math.max(reached, by.reached);
            exact = first || stops && way == null ? by : exact;
            way = way == null ? found : way;
            ends |= found != null || by.ends;
            exact.reached = reached;
            notifyAll();
        }

        synchronized boolean over() {
            return ends;
        }

        synchronized void waits(int least, AtomicInteger done, long nanos) {
            long until = System.nanoTime() + nanos;
            long left = nanos;
            while (!ends && done.get() < least && left > 0L) {
                try {
                    wait(Math.max(1L, left / 1000000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                left = until - System.nanoTime();
            }
        }
    }

    private Raced raced(List<double[]> rects, IntPredicate quits, FastPlayer from, RouteOrderLabel at, List<RouteOrderLabel> chain) {
        Raced out = new Raced();
        int[][] shares = RouteOrderExact.shares(RACES && helpers != null ? threads : 1);
        AtomicInteger next = new AtomicInteger(1);
        AtomicInteger done = new AtomicInteger();
        for (int i = 1; i < shares.length; i++) {
            long after = i * WAITS_NANOS;
            helpers.execute(() -> {
                out.waits(1, done, after);
                races(out, shares, next, done, rects, quits, from, at, chain);
            });
        }
        race(out, shares[0], done, rects, quits, from, at, chain);
        races(out, shares, next, done, rects, quits, from, at, chain);
        out.waits(shares.length, done, Long.MAX_VALUE / 2);
        return out;
    }

    private void races(Raced out, int[][] shares, AtomicInteger next, AtomicInteger done, List<double[]> rects, IntPredicate quits, FastPlayer from, RouteOrderLabel at, List<RouteOrderLabel> chain) {
        int i = out.over() ? shares.length : next.getAndIncrement();
        while (i < shares.length) {
            race(out, shares[i], done, rects, quits, from, at, chain);
            i = out.over() ? shares.length : next.getAndIncrement();
        }
    }

    private void race(Raced out, int[] tries, AtomicInteger done, List<double[]> rects, IntPredicate quits, FastPlayer from, RouteOrderLabel at, List<RouteOrderLabel> chain) {
        RouteOrderExact exact = exact(rects);
        exact.tries = tries;
        exact.quits = quits;
        exact.stopped = () -> stopped.getAsBoolean() || out.over();
        PlanSearch.Given way = null;
        try {
            way = exact.land(from, at.tick, at, chain);
        } finally {
            done.incrementAndGet();
            out.told(exact, way);
        }
    }

    private int after(List<RouteOrderLabel> chain, int failed) {
        if (failed <= 0) {
            return -1;
        }
        for (int i = 0; past != null && i < Math.min(chain.size(), traced.size()) - 1; i++) {
            RouteOrderLabel to = chain.get(i);
            RouteOrderLabel was = traced.get(i);
            if (to.tick != was.tick || to.surface != was.surface || to.run != was.run) {
                return -1;
            }
            if (to.tick >= failed && to.surface >= 0 && past.at(to.tick).onGround && Math.abs(past.at(to.tick).posY - map.map.surfaces[to.surface].height) < PlanReach.SAME) {
                return i;
            }
        }
        return -1;
    }

    private void land(ForkJoinPool crew, FastPlayer start, List<double[]> rects, int most) {
        List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel end : search.ends) {
            if (seen.add(search.ticks(end) + search.order(end))) {
                ends.add(end);
            }
        }
        ends.sort(Comparator.comparingInt((RouteOrderLabel l) -> l.tick).thenComparingDouble(l -> l.miss));
        for (int from = 0; from < ends.size() && !stopped.getAsBoolean(); ) {
            int tick = ends.get(from).tick;
            if (best != null && best.keys.length <= tick) {
                return;
            }
            int to = from;
            while (to < ends.size() && ends.get(to).tick == tick && to - from < BATCH) {
                to++;
            }
            List<RouteOrderLabel> now = ends.subList(from, to);
            PlanSearch.Given[] ways = new PlanSearch.Given[now.size()];
            RouteOrder.run(crew, now.size(), i -> {
                List<RouteOrderLabel> chain = now.get(i).settled().chain();
                RouteOrderExact exact = exact(rects);
                ways[i] = exact.land(start, 0, chain.get(0).before, chain);
                if (note != null) {
                    note.accept("exact: " + exact.note() + " of" + search.ticks(now.get(i)) + search.order(now.get(i)));
                }
            });
            for (PlanSearch.Given way : ways) {
                if (way != null && way.keys.length <= most && (best == null || way.keys.length < best.keys.length)) {
                    best = way;
                    found.accept(way);
                }
            }
            from = to;
        }
    }
}
