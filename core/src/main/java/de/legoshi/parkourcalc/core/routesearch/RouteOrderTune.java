package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.DoubleAccumulator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class RouteOrderTune {

    private static final int MOVES = 12;
    private static final int STARTS = 3;
    double closest = Double.POSITIVE_INFINITY;
    private static final int EXCHANGES = 10;
    private static final int WAYS_EACH = 2;
    private static final int TOUCHES = 1000;
    private static final int NEAR_BY = 300;
    private static final boolean SHIFTS_FIRST = !"false".equals(System.getProperty("pkc.order.shiftsFirst"));
    private static final int MOST_TRIED = 20000;
    static final int NEAR = 1;
    private static final int ROOMY = 3;
    private static final double EASES = 0.9;
    private static final int GIVEN = 5;
    private static final int CLIMBS_SOONER = Integer.getInteger("pkc.order.climbsSooner", 16);
    private static final int IDLE = 3;
    private static final int CORNERED = 12;
    private static final boolean WHOLE_FIRST = !"false".equals(System.getProperty("pkc.order.wholeFirst"));
    private static final boolean SAME_SIDES = !"false".equals(System.getProperty("pkc.order.sameSides"));
    private static final int LOOKED = 60;
    private static final int EDGY = 2;
    private static final double ROOM = 5.0e-4;
    private static final int RETURNS = 4;
    private static final int RETURNS_EACH = 8;
    private static final int LEAPS = Integer.getInteger("pkc.order.leaps", 8);
    private static final double PER_BLOCK = 100.0;
    private static final int LOOKED_EACH = 6;
    private static final int HEIGHTS_EACH = 2;
    private static final int MOST_BEFORE = 2;
    private static final int CATCH_BEFORE = Integer.getInteger("pkc.order.catchBefore", 2);
    private static final int GRABS = 16;
    private static final boolean TELLS_GRABS = Boolean.getBoolean("pkc.order.tellsGrabs");
    private static final int TOLD_EACH = 12;
    private static final int WAITS = Integer.getInteger("pkc.order.waits", 0);
    static final int HANGS = Integer.getInteger("pkc.order.hangsFirst", 6);
    private static final int HANG_ROUNDS = 4;
    private static final int WAIT_KINDS = 4;
    private static final int WAIT_MORE = 3;
    private static final int RELEASES_EACH = Integer.getInteger("pkc.order.releases", 8);
    private static final int LISTED = 240;
    private static final int BEFORE = 4;
    private static final int AFTER = 3;
    private static final double FAR = 1.0;
    private static final double FURTHEST = Double.parseDouble(System.getProperty("pkc.order.furthest", "0.01"));
    private static final double SHIFTED = 0.05;
    private static final int BEST = Integer.getInteger("pkc.order.best", 60);
    private static final boolean WORTHS = BEST > 0;
    private static final double WORTH = 0.9;
    private static final double NEARLY = 0.03 * 0.03;
    private static final double CLOSE = 0.02 * 0.02;
    private static final int CLOSE_EACH = 4;
    private static final int FITS = 24;
    private static final int JOINED = 6;
    private static final int LESS = 3;
    private static final int ASIDE = 1;
    private static final boolean JOINS = !"false".equals(System.getProperty("pkc.order.joins"));
    private static final boolean STREAKS = !"false".equals(System.getProperty("pkc.order.streaks"));
    private static final boolean LATELY = !"false".equals(System.getProperty("pkc.order.lately"));
    private static final boolean CLIMBS_FIRST = !"false".equals(System.getProperty("pkc.order.climbsFirst"));

    private final ConcurrentLinkedQueue<RouteOrderFlight> flights = new ConcurrentLinkedQueue<RouteOrderFlight>();
    private final Supplier<RouteOrderFlight> fresh;
    Consumer<String> note;
    BooleanSupplier stopped = () -> false;
    static final int OPEN = -2;
    static final int LANDS = -1;
    ToIntBiFunction<RouteOrderLabel, Boolean> steers = (label, must) -> LANDS;
    Function<RouteOrderLabel, List<RouteOrderLabel>> siblings = label -> Collections.<RouteOrderLabel>emptyList();
    ToIntFunction<RouteOrderLabel> breaks = label -> 0;
    private static final int SIBLINGS = Integer.getInteger("pkc.order.siblingsAsked", RouteOrder.LEDGES ? 4 : 0);
    private final Map<List<Integer>, List<Integer>> kins = new HashMap<List<Integer>, List<Integer>>();
    private final Set<List<Integer>> grown = new HashSet<List<Integer>>();
    private final Set<List<Integer>> refused = ConcurrentHashMap.newKeySet();
    private Plan good;
    private final List<double[]> goal;
    private final double most;
    private final Map<List<Integer>, RouteOrderLabel> known = new ConcurrentHashMap<List<Integer>, RouteOrderLabel>();
    private final List<List<RouteOrderLabel>> ways = new ArrayList<List<RouteOrderLabel>>();
    Function<RouteOrderLabel, List<RouteOrderLabel>> others = label -> Collections.<RouteOrderLabel>emptyList();
    private RouteOrderLabel start;
    private List<RouteOrderLabel> first;
    private boolean wide;
    private int hops;
    private List<List<RouteOrderLabel.Turn>> sides;
    private Map<Plan, Double> near = Collections.emptyMap();
    private final AtomicInteger asked = new AtomicInteger();
    int tried;

    private final class Plan {
        final int[] runs;
        final int[] legs;
        RouteOrderLabel end;

        private Plan(int[] runs, int[] legs) {
            this.runs = runs;
            this.legs = legs;
        }

        private double miss() {
            return end.miss;
        }

        private Plan with(int hop, int leg, int less, int more) {
            int[] now = runs.clone();
            int[] to = legs.clone();
            if (hop >= 0) {
                now[less >= 0 ? less : 0] -= less >= 0 ? time(hop, leg) - time(hop, legs[hop]) : 0;
                to[hop] = leg;
            } else {
                now[less >= 0 ? less : more] -= less >= 0 ? 1 : 0;
                now[more >= 0 ? more : less] += more >= 0 ? 1 : 0;
            }
            return checked(now, to);
        }

        private Plan later(int hop, int leg, int before) {
            int[] now = runs.clone();
            int[] to = legs.clone();
            to[hop] = leg;
            now[hop] += before;
            return checked(now, to);
        }

        private Plan beside(int hop, int leg, int before, int free) {
            int[] now = runs.clone();
            int[] to = legs.clone();
            to[hop] = leg;
            now[hop] += before;
            now[hop + 1] += free - before;
            return checked(now, to);
        }

        private Plan checked(int[] now, int[] to) {
            for (int k = 0; k < hops; k++) {
                RouteOrderLabel from = ways.get(k).get(0).before;
                if (now[k] < 0 || now[k] > 0 && (from.surface < 0 || from.bounce > 0.0)) {
                    return null;
                }
            }
            return new Plan(now, to);
        }

        private Plan solved() {
            return solved(Double.POSITIVE_INFINITY);
        }

        private Plan solved(double cut) {
            end = end == null || end.miss > end.cut && cut > end.cut ? at(runs, legs, cut) : end;
            return this;
        }
    }

    int limit = MOST_TRIED;
    boolean cheap;
    boolean brief;
    boolean hangs;
    private static final int EARNS = Integer.getInteger("pkc.order.earns", 10);
    private static final int EARNS_BEFORE = 3;
    private static final int EARNS_MORE = 5;
    private static final double EARNS_BLOCK = 20.0;
    private List<Grab> grabbed = Collections.emptyList();
    private Plan grabbedOf;
    int patience = Integer.MAX_VALUE;
    private static final boolean SCREENS = !"false".equals(System.getProperty("pkc.order.screens"));
    private static final double SCREEN_PLACE = 0.02;
    private static final double SCREEN_SPEED = 0.01;
    private final Map<List<Integer>, double[]> screens = new ConcurrentHashMap<List<Integer>, double[]>();
    private final Map<Plan, Double> judged = new ConcurrentHashMap<Plan, Double>();
    private final Set<String> bent = new HashSet<String>();
    private final Set<String> swings = new HashSet<String>();
    private static final int AROUNDS = Integer.getInteger("pkc.order.arounds", 8);
    private static final double AROUND_WORTH = 0.5;
    private static final int SWINGS = Integer.getInteger("pkc.order.swings", 48);
    private static final int SWUNG_OVER = 2;

    private boolean goes() {
        return asked.get() <= limit && !stopped.getAsBoolean();
    }

    private List<Plan> solved(List<Plan> all) {
        return all.parallelStream().filter(this::fine).map(plan -> goes() ? plan.solved() : null).filter(plan -> plan != null).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList());
    }

    private List<Plan> improved(List<Plan> all, double cut) {
        DoubleAccumulator least = new DoubleAccumulator(Math::min, cut);
        return all.parallelStream().filter(this::fine).map(plan -> {
            if (!goes()) {
                return null;
            }
            Plan out = plan.solved(least.get());
            least.accumulate(Math.max(most, out.miss()));
            return out;
        }).filter(plan -> plan != null).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList());
    }

    RouteOrderTune(Supplier<RouteOrderFlight> fresh, List<double[]> goal, double most) {
        this.fresh = fresh;
        this.goal = goal;
        this.most = most;
    }

    private int total(Plan plan) {
        return IntStream.range(0, hops).map(i -> plan.runs[i] + time(i, plan.legs[i])).sum();
    }

    private int time(int hop, int leg) {
        RouteOrderLabel to = ways.get(hop).get(leg);
        return to.tick - to.leaves();
    }

    RouteOrderLabel shortest(RouteOrderLabel end, int spare) {
        RouteOrderLabel out = tuned(end, spare);
        tried = asked.get();
        return out;
    }

    private final long begun = System.nanoTime();

    private RouteOrderLabel tuned(RouteOrderLabel end, int spare) {
        List<RouteOrderLabel> chain = end.settled().chain();
        start = chain.get(0).before;
        hops = chain.size();
        known.clear();
        ways.clear();
        first = chain;
        sides = chain.stream().map(to -> to.turns).collect(Collectors.toList());
        wide = false;
        widened.clear();
        int[] runs = new int[hops];
        for (int i = 0; i < hops; i++) {
            RouteOrderLabel to = chain.get(i);
            runs[i] = to.run;
            ways.add(new ArrayList<RouteOrderLabel>(Collections.singletonList(to)));
        }
        Plan best = new Plan(runs, new int[hops]).solved();
        double was = best.miss();
        best = best.miss() > most ? cornered(Collections.singletonList(best)).get(0) : best;
        double turned = best.miss();
        int given = 0;
        while (best.miss() > most && spare - given >= ROOMY && goes()) {
            Plan base = best;
            double[] worths = base.end.worths;
            List<Plan> more = IntStream.range(0, hops).mapToObj(i -> base.with(-1, 0, -1, i)).filter(plan -> plan != null).collect(Collectors.toList());
            if (worths != null) {
                more.sort(Comparator.comparingDouble(plan -> gain(plan, base, worths)));
                more = more.subList(0, Math.min(GIVEN, more.size()));
            }
            List<Plan> next = solved(more);
            if (next.isEmpty() || next.get(0).miss() >= EASES * best.miss()) {
                break;
            }
            best = next.get(0);
            given++;
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "GIVES %d %.4f %s%s", best.end.tick, Math.sqrt(best.miss()), Arrays.toString(best.runs), best.end.why.substring(0, Math.min(120, best.end.why.length()))));
            }
        }
        best = settled(adopted(best));
        best = best.miss() > most ? cornered(Collections.singletonList(best)).get(0) : best;
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "NEAR %d was %.4f cornered %.4f shifted %.4f %s%s", best.end.tick, Math.sqrt(was), Math.sqrt(turned), Math.sqrt(best.miss()), Arrays.toString(best.runs), best.end.why));
        }
        int idle = 0;
        for (int more = given; more < spare && idle < IDLE && best.miss() > most && goes(); more++) {
            double before = best.miss();
            widened();
            List<Plan> next = solved(moved(best, false));
            Plan base = best;
            if (note != null) {
                note.accept("ADDS to " + best.end.tick + Arrays.toString(best.runs) + ": " + next.stream().limit(8).map(plan -> IntStream.range(0, hops).filter(i -> plan.runs[i] != base.runs[i]).mapToObj(i -> "r" + i).collect(Collectors.joining()) + String.format(Locale.ROOT, " %.4f%s", Math.sqrt(plan.miss()), plan.end.why.substring(0, Math.min(90, plan.end.why.length())))).collect(Collectors.joining("; ")));
            }
            if (next.isEmpty()) {
                return best.end;
            }
            best = settled(next.get(0));
            best = adopted(best.miss() > most ? cornered(Collections.singletonList(best)).get(0) : best);
            idle = best.miss() < WORTH * before ? 0 : idle + 1;
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "SPARE %d %.4f then %.4f %s%s", best.end.tick, Math.sqrt(next.get(0).miss()), Math.sqrt(best.miss()), Arrays.toString(best.runs), best.end.why));
            }
        }
        if (best.miss() > most) {
            return best.end;
        }
        good = best;
        best = hung(best);
        if (hangs) {
            return checked(best, true).end;
        }
        List<Plan> ranked = null;
        Plan rankedOf = null;
        Plan base = null;
        boolean streak = false;
        while (goes()) {
            best = adopted(checked(best, false));
            Plan next = null;
            Plan from = best;
            List<Plan> starts = streak ? new ArrayList<Plan>() : improved(moved(best, true).stream().filter(plan -> Arrays.equals(plan.legs, from.legs)).collect(Collectors.toList()), Double.POSITIVE_INFINITY);
            Plan quick = together(best, starts);
            if (quick != null) {
                best = further(best, quick);
                continue;
            }
            Plan sure = streak ? best : checked(best, true);
            if (sure != best) {
                best = sure;
                continue;
            }
            if (cheap) {
                return best.end;
            }
            if (brief && asked.get() > patience) {
                return best.end;
            }
            widened();
            Plan soon = !streak && WAITS > 0 && best.end.x != null ? waited(best) : null;
            if (soon != null) {
                best = further(best, soon);
                continue;
            }
            Plan before = base;
            base = best;
            if (LATELY && before != null && best.end.x != null) {
                Plan now = best;
                List<Plan> same = IntStream.range(0, hops).filter(i -> before.legs[i] != now.legs[i]).boxed().flatMap(i -> IntStream.range(0, ways.get(i).size()).filter(leg -> time(i, leg) < time(i, now.legs[i]) && time(i, leg) >= time(i, now.legs[i]) - LESS && beside(i, leg, now.legs[i])).mapToObj(leg -> now.later(i, leg, 0))).filter(plan -> plan != null).collect(Collectors.toList());
                if (!same.isEmpty()) {
                    long begins = System.nanoTime();
                    judged.clear();
                    int listed = same.size();
                    same = ranked(best, same);
                    long looked = System.nanoTime();
                    List<Plan> tried = improved(same.stream().filter(plan -> judged.getOrDefault(plan, FAR) <= NEARLY).limit(FITS).collect(Collectors.toList()), Double.POSITIVE_INFINITY);
                    Plan less = together(best, tried);
                    if (note != null) {
                        note.accept(String.format(Locale.ROOT, "SAME HOPS %d ways in %.2f s, %d fit, %d land, in %.2f s, now %d", listed, (looked - begins) / 1.0e9, tried.size(), tried.stream().filter(plan -> plan.miss() <= most).count(), (System.nanoTime() - looked) / 1.0e9, less == null ? 0 : total(less)));
                    }
                    if (less != null) {
                        best = further(best, less);
                        streak = STREAKS;
                        continue;
                    }
                }
            }
            if (streak) {
                streak = false;
                continue;
            }
            long t0 = System.nanoTime();
            boolean again = ranked != null && same(best, rankedOf);
            List<Plan> sooner = again ? ranked : moved(best, true);
            if (!again) {
                judged.clear();
                List<Plan> climbs = climbed(best, IntStream.range(0, hops).boxed().collect(Collectors.toList()));
                if (CLIMBS_FIRST && !climbs.isEmpty() && sooner.size() + climbs.size() > LOOKED && best.end.x != null) {
                    Plan climb = caught(best, climbs, t0);
                    climbs = new ArrayList<Plan>(near.keySet());
                    if (climb != null) {
                        best = further(best, climb);
                        continue;
                    }
                }
                sooner.addAll(climbs);
            }
            ranked = again ? ranked : promising(best, sooner);
            rankedOf = best;
            long t1 = System.nanoTime();
            starts = improved(ranked, Double.POSITIVE_INFINITY);
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "RANKED %d of %d in %.2f s, solved in %.2f s", ranked.size(), sooner.size(), (t1 - t0) / 1.0e9, (System.nanoTime() - t1) / 1.0e9));
            }
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "%.1f s, %d solves ", (System.nanoTime() - begun) / 1.0e9, asked.get()) + "FEWER of " + best.end.tick + ": " + starts.stream().limit(5).map(plan -> String.format(Locale.ROOT, "%d %.4f", plan.end.tick, Math.sqrt(plan.miss()))).collect(Collectors.joining(", ")) + (starts.isEmpty() ? "" : " WHY" + Arrays.toString(starts.get(0).runs) + Arrays.toString(starts.get(0).legs) + starts.get(0).end.why));
            }
            closest = starts.stream().mapToDouble(Plan::miss).min().orElse(Double.POSITIVE_INFINITY);
            Plan all = given(starts, best, together(best, starts));
            if (all != null) {
                best = further(best, all);
                continue;
            }
            List<Plan> leaps = leaps(best);
            all = together(best, leaps);
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "LEAPS %.1f s ", (System.nanoTime() - begun) / 1.0e9) + leaps.stream().map(plan -> String.format(Locale.ROOT, "%d %.4f", plan.end.tick, Math.sqrt(plan.miss()))).collect(Collectors.joining(", ")));
            }
            starts.addAll(leaps);
            if (all != null) {
                best = further(best, all);
                continue;
            }
            if (RouteOrderAround.ON) {
                List<Plan> around = around(starts);
                all = given(around, best, together(best, around));
                if (note != null && !around.isEmpty()) {
                    note.accept(String.format(Locale.ROOT, "AROUND %d of %d, best %.4f, now %d", around.size(), starts.size(), Math.sqrt(around.get(0).miss()), all == null ? 0 : total(all)));
                }
                if (all != null) {
                    best = further(best, all);
                    continue;
                }
                starts.addAll(around);
                starts.sort(Comparator.comparingDouble(Plan::miss));
            }
            if (SWINGS > 0) {
                long begins = System.nanoTime();
                List<Plan> swung = improved(swung(best), Double.POSITIVE_INFINITY);
                all = given(swung, best, together(best, swung));
                if (all == null && !swung.isEmpty() && swung.get(0).miss() < NEARLY) {
                    Plan bends = settled(swung.get(0));
                    all = bends.miss() <= most ? bends : null;
                }
                if (note != null && !swung.isEmpty()) {
                    note.accept(String.format(Locale.ROOT, "SWINGS %d in %.2f s, best %.4f, now %d", swung.size(), (System.nanoTime() - begins) / 1.0e9, Math.sqrt(swung.get(0).miss()), all == null ? 0 : total(all)));
                }
                if (all != null) {
                    best = further(best, all);
                    continue;
                }
            }
            if (BRAKES) {
                long begins = System.nanoTime();
                List<Plan> braked = improved(braked(best), Double.POSITIVE_INFINITY);
                all = given(braked, best, together(best, braked));
                for (int i = 0; all == null && i < Math.min(BRAKES_EACH, braked.size()) && braked.get(i).miss() < BRAKES_MISS; i++) {
                    Plan bends = settled(braked.get(i));
                    all = bends.miss() <= most ? bends : null;
                }
                if (note != null && !braked.isEmpty()) {
                    note.accept(String.format(Locale.ROOT, "BRAKED %d in %.2f s, best %s, now %d", braked.size(), (System.nanoTime() - begins) / 1.0e9, braked.stream().limit(4).map(plan -> total(plan) + String.format(Locale.ROOT, " %.4f ", Math.sqrt(plan.miss())) + told(plan)).collect(Collectors.joining(", ")), all == null ? 0 : total(all)));
                }
                if (all != null) {
                    best = further(best, all);
                    continue;
                }
            }
            Plan now = best;
            List<Plan> close = starts.stream().filter(plan -> plan.miss() > most && plan.miss() < CLOSE && total(plan) < total(now) - 1 && bent.add(Arrays.toString(plan.runs) + Arrays.toString(plan.legs))).sorted(Comparator.comparingDouble(plan -> total(plan) + PER_BLOCK * Math.sqrt(plan.miss()))).limit(CLOSE_EACH).collect(Collectors.toList());
            all = close.isEmpty() ? null : together(best, cornered(close));
            if (all != null) {
                best = further(best, all);
                continue;
            }
            if (EARNS > 0) {
                List<Plan> earned = improved(earned(best), Double.POSITIVE_INFINITY);
                all = given(earned, best, together(best, earned));
                if (all != null) {
                    best = further(best, all);
                    continue;
                }
            }
            if (brief) {
                return best.end;
            }
            if (WHOLE_FIRST && !starts.isEmpty()) {
                starts = cornered(starts, true);
                all = together(best, starts);
                if (note != null) {
                    note.accept(String.format(Locale.ROOT, "CORNERS FIRST %.1f s, now %d", (System.nanoTime() - begun) / 1.0e9, all == null ? 0 : total(all)));
                }
                if (all != null) {
                    best = further(best, all);
                    continue;
                }
            }
            List<Plan> shifted = new ArrayList<Plan>();
            for (int i = 0; SHIFTS_FIRST && i < Math.min(STARTS, starts.size()) && (next == null || next.miss() > most) && goes(); i++) {
                next = starts.get(i);
                if (next.miss() < NEARLY) {
                    next = cornered(Collections.singletonList(next)).get(0);
                    next = next.miss() > most ? adopted(next) : next;
                }
                double cornered = next.miss();
                next = settled(next);
                if (next.miss() > most && next.miss() < NEARLY && next.miss() < cornered) {
                    next = cornered(Collections.singletonList(next)).get(0);
                    next = next.miss() > most ? settled(adopted(next)) : next;
                    if (note != null) {
                        note.accept(String.format(Locale.ROOT, "%.1f s, NEARLY %.4f %s", (System.nanoTime() - begun) / 1.0e9, Math.sqrt(next.miss()), told(next)));
                    }
                }
                shifted.add(next);
            }
            if (next != null && next.miss() <= most) {
                best = next;
                continue;
            }
            next = null;
            shifted.addAll(starts);
            starts = cornered(shifted.stream().sorted(Comparator.comparingDouble(Plan::miss)).distinct().collect(Collectors.toList()));
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "CORNERED %.1f s, %d solves %d wholes %d settles %d rounds ", (System.nanoTime() - begun) / 1.0e9, asked.get(), flights.stream().mapToLong(f -> f.wholes).sum(), flights.stream().mapToLong(f -> f.solved).sum(), flights.stream().mapToLong(RouteOrderFlight::rounds).sum()) + starts.stream().limit(5).map(plan -> String.format(Locale.ROOT, "%d %.4f", plan.end.tick, Math.sqrt(plan.miss()))).collect(Collectors.joining(", ")));
            }
            for (int i = 0; i < Math.min(STARTS, starts.size()) && (next == null || next.miss() > most) && goes(); i++) {
                next = settled(starts.get(i).miss() > most ? adopted(starts.get(i)) : starts.get(i));
            }
            if (next == null || next.miss() > most) {
                return best.end;
            }
            best = next;
        }
        return best.end;
    }

    private Plan checked(Plan plan, boolean must) {
        Plan now = plan;
        while (!same(now, good)) {
            int tick = goes() ? steers.applyAsInt(now.end, must) : OPEN;
            if (tick == OPEN) {
                return now;
            }
            if (tick == LANDS) {
                good = now;
                return now;
            }
            if (sibling(now, must)) {
                return good;
            }
            List<RouteOrderLabel> chain = now.end.settled().chain();
            int at = 0;
            while (at < hops - 1 && chain.get(at).tick < tick) {
                at++;
            }
            boolean first = true;
            do {
                int changed = -1;
                for (int i = 0; i < hops; i++) {
                    if ((now.runs[i] != good.runs[i] || now.legs[i] != good.legs[i]) && (changed < 0 || Math.abs(i - at) < Math.abs(changed - at))) {
                        changed = i;
                    }
                }
                if (changed < 0) {
                    return good;
                }
                if (first) {
                    refused.add(around(now, changed));
                    Integer base = bases.get(Arrays.asList(changed, now.legs[changed]));
                    if (base != null) {
                        int[] legs = now.legs.clone();
                        legs[changed] = base;
                        spent.add(around(new Plan(now.runs, legs), changed));
                    }
                }
                if (note != null) {
                    note.accept("REFUSED " + now.end.tick + " at " + tick + " hop " + at + " for hop " + changed);
                }
                first = false;
                int[] runs = now.runs.clone();
                int[] legs = now.legs.clone();
                runs[changed] = good.runs[changed];
                legs[changed] = good.legs[changed];
                now = same(new Plan(runs, legs), good) ? good : new Plan(runs, legs).solved();
            } while (now != good && (now.miss() > most || !fine(now)) && goes());
        }
        return good;
    }

    private boolean sibling(Plan now, boolean must) {
        int broken = breaks.applyAsInt(now.end);
        List<RouteOrderLabel> chain = now.end.settled().chain();
        int hop = 0;
        while (hop < hops - 1 && chain.get(hop).tick < broken) {
            hop++;
        }
        PlanReach.Leg leg = ways.get(hop).get(now.legs[hop]).leg;
        List<Integer> key = new ArrayList<Integer>(Arrays.asList(hop));
        Arrays.stream(now.runs).forEach(key::add);
        Arrays.stream(now.legs).forEach(key::add);
        if (SIBLINGS <= 0 || broken <= 0 || leg == null || leg.climb == null || !goes() || !grown.add(key)) {
            return false;
        }
        List<Plan> all = new ArrayList<Plan>();
        int at = hop;
        List<Integer> kin = kins.computeIfAbsent(Arrays.asList(hop, now.legs[hop]), k -> siblings.apply(chain.get(at)).stream().map(way -> place(at, way)).collect(Collectors.toList()));
        for (int way : kin) {
            int[] legs = now.legs.clone();
            legs[hop] = way;
            for (int less = 0; less <= SIBLINGS && (less == 0 || hop + 1 < hops && now.runs[hop + 1] >= less); less++) {
                int[] runs = now.runs.clone();
                if (less > 0) {
                    runs[hop + 1] -= less;
                }
                Plan plan = new Plan(runs, legs);
                if (total(plan) < total(good)) {
                    all.add(plan);
                }
            }
        }
        List<Plan> solved = solved(all);
        if (!solved.isEmpty() && solved.get(0).miss() > most) {
            solved = cornered(solved.stream().filter(plan -> plan.miss() < NEARLY).collect(Collectors.toList()));
        }
        List<Plan> fits = solved.stream().filter(plan -> plan.miss() <= most).sorted(Comparator.comparingInt(plan -> total(plan))).limit(SIBLINGS).collect(Collectors.toList());
        boolean lands = false;
        for (int i = 0; i < fits.size() && !lands && goes(); i++) {
            lands = steers.applyAsInt(fits.get(i).end, must) == LANDS;
            good = lands ? adopted(fits.get(i)) : good;
        }
        if (note != null) {
            note.accept("SIBLINGS of " + now.end.tick + " at hop " + hop + " broken " + broken + ": " + all.size() + ", fit " + fits.stream().map(plan -> plan.end.tick).collect(Collectors.toList()) + (lands ? " LANDS " + good.end.tick : ""));
        }
        return lands;
    }

    private int place(int hop, RouteOrderLabel way) {
        List<RouteOrderLabel> all = ways.get(hop);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).leg != null && all.get(i).surface == way.surface && all.get(i).tick - all.get(i).leaves() == way.tick - way.leaves() && all.get(i).leg.same(way.leg)) {
                return i;
            }
        }
        all.add(way);
        return all.size() - 1;
    }

    private static boolean same(Plan a, Plan b) {
        return Arrays.equals(a.runs, b.runs) && Arrays.equals(a.legs, b.legs);
    }

    private List<Integer> around(Plan plan, int hop) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(hop);
        for (int i = Math.max(0, hop - 1); i <= Math.min(hops - 1, hop + 1); i++) {
            out.add(plan.runs[i]);
            out.add(plan.legs[i]);
        }
        return out;
    }

    private boolean fine(Plan plan) {
        for (int i = 0; i < hops && !refused.isEmpty(); i++) {
            if (refused.contains(around(plan, i))) {
                return false;
            }
        }
        return true;
    }

    private Plan adopted(Plan plan) {
        if (plan.end.sides == null) {
            return plan;
        }
        List<RouteOrderLabel> chain = plan.end.settled().chain();
        for (int i = 0; i < hops; i++) {
            ways.get(i).set(plan.legs[i], chain.get(i));
            sides.set(i, chain.get(i).turns);
        }
        known.clear();
        return plan;
    }

    private void widened() {
        if (wide || limit < MOST_TRIED || !goes()) {
            return;
        }
        wide = true;
        long t0 = System.nanoTime();
        IntStream.range(0, hops).filter(i -> widened.add(i)).boxed().collect(Collectors.toList()).parallelStream().forEach(this::widened);
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "WAYS %d of %d hops in %.2f s", ways.stream().mapToInt(List::size).sum(), hops, (System.nanoTime() - t0) / 1.0e9));
        }
    }

    private void widened(int hop) {
        RouteOrderLabel to = first.get(hop);
        int sooner = Math.max(CLIMBS_SOONER, to.leg == null || to.leg.climb == null ? 0 : to.leg.climb.touch - to.leg.climb.enter);
        for (RouteOrderLabel way : goes() ? others.apply(to) : Collections.<RouteOrderLabel>emptyList()) {
            int longer = way.tick - way.leaves() - to.tick + to.leaves();
            if (longer <= NEAR && longer >= (way.leg != null && way.leg.climb != null ? -sooner : -NEAR)) {
                ways.get(hop).add(way);
            }
        }
    }

    private Plan hung(Plan from) {
        Plan best = from;
        long t0 = System.nanoTime();
        int before = asked.get();
        List<Integer> hangs = HANGS == 0 || best.end.x == null ? Collections.<Integer>emptyList() : IntStream.range(0, hops).filter(i -> hangs(from, i) >= HANGS).boxed().sorted(Comparator.comparingInt(i -> -hangs(from, i))).collect(Collectors.toList());
        for (int i : hangs) {
            if (widened.add(i)) {
                widened(i);
            }
            for (int round = 0; round < HANG_ROUNDS && goes() && hangs(best, i) >= HANGS; round++) {
                int was = total(best);
                Plan soon = waits.add(around(best, i)) ? waited(best, i, ways.get(i).get(best.legs[i]).leg) : null;
                best = soon == null ? best : further(best, soon);
                long begins = System.nanoTime();
                judged.clear();
                List<Plan> climbs = climbed(best, Collections.singletonList(i));
                soon = climbs.isEmpty() ? null : caught(best, climbs, begins);
                best = soon == null ? best : further(best, soon);
                if (total(best) >= was) {
                    break;
                }
            }
        }
        if (note != null && !hangs.isEmpty()) {
            note.accept(String.format(Locale.ROOT, "HANGS %s of %d now %d with %d solves in %.2f s", hangs, total(from), total(best), asked.get() - before, (System.nanoTime() - t0) / 1.0e9));
        }
        return best;
    }

    private Plan together(Plan from, List<Plan> starts) {
        List<Plan> lands = starts.stream().filter(plan -> plan.miss() <= most && total(plan) < total(from)).collect(Collectors.toList());
        List<Plan> all = new ArrayList<Plan>();
        for (int count = 1; count <= lands.size(); count++) {
            int[] runs = from.runs.clone();
            int[] legs = from.legs.clone();
            boolean fits = true;
            for (Plan plan : lands.subList(0, count)) {
                for (int i = 0; i < hops; i++) {
                    fits &= plan.legs[i] == from.legs[i] || legs[i] == from.legs[i];
                    runs[i] += plan.runs[i] - from.runs[i];
                    legs[i] = plan.legs[i] == from.legs[i] ? legs[i] : plan.legs[i];
                    fits &= runs[i] >= 0;
                }
            }
            if (fits) {
                all.add(new Plan(runs, legs));
            }
        }
        all.addAll(lands);
        List<Plan> sure = solved(all).stream().filter(plan -> plan.miss() <= most && total(plan) < total(from)).sorted(Comparator.comparingInt(plan -> plan.end.tick)).collect(Collectors.toList());
        for (Plan plan : sure) {
            if (goes() && plan.end.tick <= sure.get(0).end.tick + EDGY && plan.end.tick < from.end.tick && holds(plan)) {
                return joined(from, plan, lands);
            }
        }
        return sure.isEmpty() ? null : joined(from, sure.get(0), lands);
    }

    private boolean beside(int hop, int leg, int now) {
        PlanReach.Leg a = ways.get(hop).get(leg).leg;
        PlanReach.Leg b = ways.get(hop).get(now).leg;
        if (a == null || b == null || a.climb == null || b.climb == null) {
            return (a == null || a.climb == null) == (b == null || b.climb == null);
        }
        return a.climb.ladder == b.climb.ladder && a.exit == b.exit && Math.abs(a.climb.touch - b.climb.touch) <= ASIDE && Math.abs(a.climb.enter - b.climb.enter) <= ASIDE;
    }

    private Plan joined(Plan from, Plan to, List<Plan> lands) {
        Plan out = to;
        int tried = 0;
        for (Plan plan : lands) {
            if (!JOINS || tried >= JOINED || !goes()) {
                return out;
            }
            int[] runs = out.runs.clone();
            int[] legs = out.legs.clone();
            boolean fits = false;
            boolean clash = false;
            for (int i = 0; i < hops; i++) {
                boolean changes = plan.legs[i] != from.legs[i] || plan.runs[i] < from.runs[i];
                clash |= changes && (out.legs[i] != from.legs[i] || out.runs[i] < from.runs[i]);
                fits |= changes;
                runs[i] += plan.runs[i] - from.runs[i];
                legs[i] = plan.legs[i] != from.legs[i] ? plan.legs[i] : legs[i];
                clash |= runs[i] < 0;
            }
            Plan next = new Plan(runs, legs);
            if (!fits || clash || total(next) >= total(out) || !fine(next)) {
                continue;
            }
            tried++;
            next = next.solved();
            out = next.miss() <= most ? next : out;
        }
        return out;
    }

    private boolean holds(Plan plan) {
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? fresh.get() : used;
        boolean out = flight.holds(plan.end, goal, ROOM);
        flights.add(flight);
        return out;
    }

    private Plan further(Plan from, Plan to) {
        Plan before = from;
        Plan now = to;
        while (goes()) {
            int[] runs = now.runs.clone();
            for (int i = 0; i < hops; i++) {
                runs[i] = now.legs[i] == before.legs[i] ? Math.max(0, 2 * now.runs[i] - before.runs[i]) : now.runs[i];
            }
            if (Arrays.equals(runs, now.runs)) {
                return now;
            }
            Plan next = new Plan(runs, now.legs);
            if (total(next) >= total(now) || !fine(next) || next.solved().miss() > most) {
                return now;
            }
            before = now;
            now = next;
        }
        return now;
    }

    private List<Plan> around(List<Plan> starts) {
        AtomicBoolean lands = new AtomicBoolean();
        return starts.stream().filter(plan -> plan.miss() > most && plan.end.sides != null).limit(AROUNDS).collect(Collectors.toList()).parallelStream().map(plan -> {
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? fresh.get() : used;
            Plan out = new Plan(plan.runs, plan.legs);
            out.end = flight.around(plan.end, goal, () -> lands.get() || !goes());
            if (out.miss() <= most) {
                lands.set(true);
            }
            flights.add(flight);
            return out.miss() < AROUND_WORTH * plan.miss() ? out : null;
        }).filter(plan -> plan != null).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList());
    }

    private List<Plan> cornered(List<Plan> all) {
        return cornered(all, false);
    }

    private List<Plan> cornered(List<Plan> all, boolean quick) {
        AtomicBoolean lands = new AtomicBoolean();
        List<Plan> whole = WHOLE_FIRST ? all.parallelStream().map(plan -> goes() ? plan.solved() : plan).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList()) : all;
        return whole.subList(0, Math.min(CORNERED, whole.size())).parallelStream().map(plan -> {
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? fresh.get() : used;
            Plan out = new Plan(plan.runs, plan.legs);
            out.end = flight.cornered(plan.end, goal, quick, () -> lands.get() || !goes());
            if (out.end.miss <= most) {
                lands.set(true);
            }
            flights.add(flight);
            return out;
        }).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList());
    }

    private List<Plan> moved(Plan best, boolean fewer) {
        List<Plan> out = new ArrayList<Plan>();
        for (int i = 0; i < hops; i++) {
            out.add(fewer ? best.with(-1, 0, i, -1) : best.with(-1, 0, -1, i));
            for (int leg = 0; leg < ways.get(i).size(); leg++) {
                if (time(i, leg) == time(i, best.legs[i]) + (fewer ? -1 : 1)) {
                    out.add(best.with(i, leg, -1, -1));
                }
            }
        }
        out.removeIf(plan -> plan == null);
        return out;
    }

    private Plan given(List<Plan> starts, Plan from, Plan found) {
        Plan out = found;
        int bar = total(out == null ? from : out);
        List<Plan> all = starts.stream().filter(plan -> plan.miss() > most && plan.miss() < NEARLY).sorted(Comparator.comparingDouble(plan -> total(plan) + PER_BLOCK * Math.sqrt(plan.miss()))).limit(RETURNS).collect(Collectors.toList());
        for (Plan plan : all) {
            Plan now = plan;
            while (now.miss() > most && total(now) + 1 < bar && goes()) {
                Plan base = now;
                double[] worths = now.end.worths;
                List<Plan> more = moved(now, false).stream().filter(to -> Arrays.equals(to.legs, base.legs)).sorted(Comparator.comparingDouble(to -> worths == null ? 0.0 : gain(to, base, worths))).limit(RETURNS_EACH).collect(Collectors.toList());
                List<Plan> next = improved(more, now.miss());
                if (next.isEmpty() || next.get(0).miss() > WORTH * now.miss()) {
                    break;
                }
                now = next.get(0);
            }
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "GIVEN %d %.4f to %d %.4f", total(plan), Math.sqrt(plan.miss()), total(now), Math.sqrt(now.miss())));
            }
            if (now.miss() <= most && total(now) < bar) {
                out = now;
                bar = total(now);
            }
        }
        return out;
    }

    private List<Plan> leaps(Plan from) {
        List<Plan> all = near.entrySet().stream().filter(e -> !spent.contains(around(e.getKey(), changed(e.getKey(), from)))).sorted(Comparator.comparingDouble(e -> total(e.getKey()) + PER_BLOCK * Math.sqrt(e.getValue()))).limit(LEAPS).map(Map.Entry::getKey).collect(Collectors.toList());
        Map<Plan, RouteOrderLabel> lands = new ConcurrentHashMap<Plan, RouteOrderLabel>();
        all.parallelStream().forEach(plan -> {
            int hop = changed(plan, from);
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? fresh.get() : used;
            int anchor = Math.max(-1, hop - BEFORE);
            RouteOrderLabel to = built(plan.runs, plan.legs, hop + 1, anchor, from.end);
            flight.coarse();
            flight.hard = true;
            long t0 = System.nanoTime();
            if (goes() && flight.solve(to, hop - anchor, 0.0, 0.0, hop + 1 == hops ? goal : null, most)) {
                lands.put(plan, to);
            }
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "LEAP %d r%d of %d at hop %d l%d-%d+%d was %.4f now %.4f in %.2f s", total(plan), plan.runs[hop], from.runs[hop], hop, to.leg.climb.touch, to.leg.climb.release, time(hop, plan.legs[hop]), Math.sqrt(near.get(plan)), Math.sqrt(to.miss), (System.nanoTime() - t0) / 1.0e9));
            }
            flight.hard = false;
            flights.add(flight);
        });
        List<Plan> out = new ArrayList<Plan>();
        for (Map.Entry<Plan, RouteOrderLabel> e : lands.entrySet()) {
            int hop = changed(e.getKey(), from);
            int[] legs = e.getKey().legs.clone();
            bases.put(Arrays.asList(hop, ways.get(hop).size()), legs[hop]);
            legs[hop] = ways.get(hop).size();
            ways.get(hop).add(e.getValue());
            out.add(new Plan(e.getKey().runs, legs));
        }
        return solved(out);
    }

    private int changed(Plan plan, Plan from) {
        int changed = 0;
        while (changed < hops - 1 && plan.legs[changed] == from.legs[changed]) {
            changed++;
        }
        return changed;
    }

    private static final class Grab {
        final int hop;
        final int leg;
        final int before;
        final List<Integer> legs;
        double miss = FAR;
        boolean free;

        private Grab(int hop, int before, List<Integer> legs) {
            this.hop = hop;
            this.leg = legs.get(0);
            this.before = before;
            this.legs = legs;
        }
    }

    private final Map<List<Integer>, Integer> bases = new HashMap<List<Integer>, Integer>();
    private final Set<List<Integer>> spent = new HashSet<List<Integer>>();

    private int freed(int hop, int leg) {
        RouteOrderLabel way = ways.get(hop).get(leg);
        RouteOrderLabel out = new RouteOrderLabel(way.before, way.surface, way.tick, way.run, way.leg, way.cells, way.bounce, way.ends).like(way);
        out.node = way.node;
        out.left = way.left;
        out.free = true;
        bases.put(Arrays.asList(hop, ways.get(hop).size()), leg);
        ways.get(hop).add(out);
        return ways.get(hop).size() - 1;
    }

    private final Set<Integer> widened = ConcurrentHashMap.newKeySet();
    private final Set<List<Integer>> waits = new HashSet<List<Integer>>();

    private Plan waited(Plan best) {
        long t0 = System.nanoTime();
        int before = asked.get();
        Plan out = null;
        List<Integer> hangs = IntStream.range(0, hops).filter(i -> hangs(best, i) >= WAITS).boxed().sorted(Comparator.comparingInt(i -> -hangs(best, i))).collect(Collectors.toList());
        for (int i : hangs) {
            if (out == null && goes() && waits.add(around(best, i))) {
                out = waited(best, i, ways.get(i).get(best.legs[i]).leg);
            }
        }
        if (note != null && asked.get() > before) {
            note.accept(String.format(Locale.ROOT, "WAITS of %d now %d with %d solves in %.2f s", total(best), out == null ? 0 : total(out), asked.get() - before, (System.nanoTime() - t0) / 1.0e9));
        }
        return out;
    }

    private int hangs(Plan best, int hop) {
        PlanReach.Leg leg = ways.get(hop).get(best.legs[hop]).leg;
        return leg == null || leg.climb == null ? 0 : leg.climb.touch - leg.climb.enter;
    }

    private Plan waited(Plan best, int hop, PlanReach.Leg was) {
        int now = time(hop, best.legs[hop]);
        Map<List<Object>, List<Integer>> kinds = new HashMap<List<Object>, List<Integer>>();
        IntStream.range(0, ways.get(hop).size()).filter(leg -> climbsAs(ways.get(hop).get(leg), was) && time(hop, leg) < now - 1).boxed().sorted(Comparator.comparingInt(leg -> time(hop, leg))).forEach(leg -> {
            PlanReach.Climb climb = ways.get(hop).get(leg).leg.climb;
            kinds.computeIfAbsent(Arrays.<Object>asList(climb.enter, climb.presses, climb.height), k -> new ArrayList<Integer>()).add(leg);
        });
        List<List<Integer>> groups = kinds.values().stream().sorted(Comparator.comparingInt((List<Integer> legs) -> Math.abs(ways.get(hop).get(legs.get(0)).leg.climb.enter - was.climb.enter)).thenComparingInt(legs -> time(hop, legs.get(0)))).limit(WAIT_KINDS).collect(Collectors.toList());
        List<int[]> ways = new ArrayList<int[]>();
        for (int kind = 0; kind < groups.size(); kind++) {
            for (int at = hop; at >= Math.max(0, hop - 1); at--) {
                for (int more = at == hop ? 0 : 1; more <= WAIT_MORE; more++) {
                    ways.add(new int[]{kind, at, more});
                }
            }
        }
        AtomicInteger least = new AtomicInteger(total(best));
        List<Plan> lands = ways.parallelStream().map(way -> sooner(best, hop, groups.get(way[0]), way[1], way[2], least)).filter(plan -> plan != null).sorted(Comparator.comparingInt(this::total)).collect(Collectors.toList());
        return lands.isEmpty() ? null : lands.get(0);
    }

    private static boolean climbsAs(RouteOrderLabel way, PlanReach.Leg was) {
        return way.leg != null && way.leg.climb != null && way.leg.climb.ladder == was.climb.ladder && way.leg.exit == was.exit;
    }

    private Plan sooner(Plan best, int hop, List<Integer> legs, int at, int more, AtomicInteger least) {
        int low = 0;
        int high = legs.size();
        Plan out = null;
        while (low < high && goes()) {
            int middle = (low + high) / 2;
            int[] runs = best.runs.clone();
            int[] to = best.legs.clone();
            runs[at] += more;
            to[hop] = legs.get(middle);
            Plan plan = best.checked(runs, to);
            if (plan == null) {
                return out;
            }
            if (total(plan) >= least.get() || !fine(plan)) {
                high = middle;
                continue;
            }
            plan.solved(NEARLY);
            if (note != null && TELLS_GRABS) {
                PlanReach.Climb climb = ways.get(hop).get(to[hop]).leg.climb;
                note.accept(String.format(Locale.ROOT, "WAIT hop %d run %d+%d takes %d enters %d touches %d total %d miss %.4f%s", hop, at, more, time(hop, to[hop]), climb.enter, climb.touch, total(plan), Math.sqrt(plan.miss()), plan.end.why));
            }
            if (plan.miss() <= most) {
                out = plan;
                least.accumulateAndGet(total(plan), Math::min);
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return out;
    }

    private Plan caught(Plan best, List<Plan> climbs, long t0) {
        ranked(best, climbs);
        List<Plan> fits = near.keySet().stream().filter(plan -> judged.get(plan) <= NEARLY).sorted(Comparator.comparingDouble(plan -> total(plan) + PER_BLOCK * Math.sqrt(judged.get(plan)))).limit(FITS).collect(Collectors.toList());
        List<Plan> tried = improved(fits, Double.POSITIVE_INFINITY);
        Plan climb = given(tried, best, together(best, tried));
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "CLIMBS FIRST %d of %d fit in %.2f s, now %d", fits.size(), near.size(), (System.nanoTime() - t0) / 1.0e9, climb == null ? 0 : total(climb)));
        }
        return climb;
    }

    private List<Plan> climbed(Plan best, List<Integer> asks) {
        if (best.end.x == null) {
            return new ArrayList<Plan>();
        }
        long t0 = System.nanoTime();
        List<Grab> grabs = new ArrayList<Grab>();
        RouteOrderFlight flight = fresh.get();
        flights.add(flight);
        for (int i : asks) {
            int hop = i;
            PlanReach.Leg was = ways.get(i).get(best.legs[i]).leg;
            if (was == null || was.climb == null) {
                continue;
            }
            int now = time(hop, best.legs[hop]);
            Map<List<Object>, Map<List<Object>, List<Integer>>> places = new LinkedHashMap<List<Object>, Map<List<Object>, List<Integer>>>();
            IntStream.range(0, ways.get(i).size()).filter(leg -> ways.get(hop).get(leg).leg != null && ways.get(hop).get(leg).leg.climb != null && time(hop, leg) < now - 1).boxed().sorted(Comparator.comparingInt(leg -> time(hop, leg))).forEach(leg -> {
                PlanReach.Leg way = ways.get(hop).get(leg).leg;
                PlanReach.Climb climb = way.climb;
                places.computeIfAbsent(Arrays.<Object>asList(climb.ladder, climb.enter, climb.touch, way.exit, flight.roofs(ways.get(hop).get(leg))), k -> new LinkedHashMap<List<Object>, List<Integer>>()).computeIfAbsent(Arrays.<Object>asList(climb.presses, climb.height), k -> new ArrayList<Integer>()).add(leg);
            });
            for (Map<List<Object>, List<Integer>> place : places.values()) {
                place.values().stream().limit(HEIGHTS_EACH).forEach(legs -> {
                    for (int before = 0; before <= MOST_BEFORE && time(hop, legs.get(0)) + before < now - 1; before += MOST_BEFORE) {
                        grabs.add(new Grab(hop, before, legs));
                    }
                });
            }
        }
        grabs.parallelStream().forEach(grab -> {
            if (!goes()) {
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight own = used == null ? fresh.get() : used;
            int anchor = Math.max(-1, grab.hop - CATCH_BEFORE);
            Plan plan = best.later(grab.hop, grab.leg, grab.before);
            if (plan != null) {
                for (int free = 0; free < 2 && grab.miss >= NEARLY; free++) {
                    RouteOrderLabel to = built(plan.runs, plan.legs, grab.hop + 1, anchor, best.end).caught();
                    to.turns = free > 0 ? Collections.<RouteOrderLabel.Turn>emptyList() : to.turns;
                    own.screen(to, grab.hop - anchor, null, NEARLY);
                    grab.miss = Math.min(grab.miss, to.miss);
                    grab.free = free > 0;
                }
            }
            flights.add(own);
        });
        List<Plan> out = new ArrayList<Plan>();
        grabbed = grabs;
        grabbedOf = best;
        Map<Integer, Integer> each = new HashMap<Integer, Integer>();
        grabs.stream().filter(grab -> grab.miss < NEARLY).sorted(Comparator.comparingDouble(grab -> time(grab.hop, grab.leg) + grab.before - time(grab.hop, best.legs[grab.hop]) + PER_BLOCK * Math.sqrt(grab.miss))).filter(grab -> each.merge(grab.hop, 1, Integer::sum) <= GRABS).forEach(grab -> {
            Set<List<Integer>> releases = new HashSet<List<Integer>>();
            for (int leg : grab.legs) {
                if (releases.size() < RELEASES_EACH && releases.add(released(ways.get(grab.hop).get(leg).leg)) && time(grab.hop, leg) + grab.before < time(grab.hop, best.legs[grab.hop]) - 1) {
                    out.add(best.later(grab.hop, grab.free ? freed(grab.hop, leg) : leg, grab.before));
                }
            }
        });
        out.removeIf(plan -> plan == null);
        if (note != null && TELLS_GRABS) {
            Map<Integer, Integer> told = new HashMap<Integer, Integer>();
            grabs.stream().sorted(Comparator.comparingDouble(grab -> grab.miss)).filter(grab -> told.merge(grab.hop, 1, Integer::sum) <= TOLD_EACH).forEach(grab -> {
                PlanReach.Climb climb = ways.get(grab.hop).get(grab.leg).leg.climb;
                note.accept(String.format(Locale.ROOT, "GRAB hop %d now %d takes %d+%d enters %d touches %d releases %d height %s miss %.4f", grab.hop, time(grab.hop, best.legs[grab.hop]), time(grab.hop, grab.leg), grab.before, climb.enter, climb.touch, climb.release, climb.height, Math.sqrt(grab.miss)));
            });
        }
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "CLIMBS %d of %d catches, %d near, in %.2f s", out.size(), grabs.size(), grabs.stream().filter(grab -> grab.miss < NEARLY).count(), (System.nanoTime() - t0) / 1.0e9));
        }
        return out;
    }

    private static final class Earned {
        final int hop;
        final List<Integer> legs;
        final Plan plan;
        double miss = FAR;
        boolean free;

        private Earned(int hop, List<Integer> legs, Plan plan) {
            this.hop = hop;
            this.legs = legs;
            this.plan = plan;
        }
    }

    private void paid(Plan best, int hop, int leg, int more, List<Integer> grab, List<Earned> out) {
        int sooner = time(hop, best.legs[hop]) - time(hop, leg) - more;
        for (int a = Math.max(0, hop - EARNS_BEFORE); a < hop; a++) {
            for (int b = a; b <= hop; b++) {
                int[] runs = best.runs.clone();
                int[] legs = best.legs.clone();
                legs[hop] = leg;
                runs[hop] += more;
                runs[a]++;
                if (b < hop) {
                    runs[b]++;
                }
                Plan plan = sooner - (b < hop ? 2 : 1) > 0 ? best.checked(runs, legs) : null;
                if (plan != null) {
                    out.add(new Earned(hop, grab, plan));
                }
            }
        }
    }

    private List<Plan> earned(Plan best) {
        if (best.end.x == null) {
            return new ArrayList<Plan>();
        }
        long t0 = System.nanoTime();
        List<Earned> all = new ArrayList<Earned>();
        if (grabbedOf != null && same(best, grabbedOf)) {
            Map<Integer, Integer> each = new HashMap<Integer, Integer>();
            grabbed.stream().filter(grab -> grab.miss >= NEARLY && grab.miss < FAR).sorted(Comparator.comparingDouble(grab -> time(grab.hop, grab.leg) + grab.before - time(grab.hop, best.legs[grab.hop]) + EARNS_BLOCK * Math.sqrt(grab.miss))).filter(grab -> each.merge(grab.hop, 1, Integer::sum) <= EARNS).forEach(grab -> {
                paid(best, grab.hop, grab.leg, grab.before, grab.legs, all);
                for (int more = 1; grab.before == 0 && more <= EARNS_MORE; more++) {
                    Plan plan = more != MOST_BEFORE && time(grab.hop, grab.leg) + more < time(grab.hop, best.legs[grab.hop]) ? best.later(grab.hop, grab.leg, more) : null;
                    if (plan != null) {
                        all.add(new Earned(grab.hop, grab.legs, plan));
                    }
                }
            });
        }
        for (int hop = 0; hop < hops; hop++) {
            int run = best.runs[hop];
            for (int less : new TreeSet<Integer>(Arrays.asList(run, run - 1, (run + 1) / 2, 2))) {
                if (less >= 2 && less <= run) {
                    paid(best, hop, best.legs[hop], -less, Collections.<Integer>emptyList(), all);
                }
            }
        }
        all.parallelStream().forEach(earned -> {
            if (!goes()) {
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight own = used == null ? fresh.get() : used;
            int anchor = Math.max(-1, earned.hop - EARNS_BEFORE - 1);
            PlanReach.Leg leg = ways.get(earned.hop).get(earned.plan.legs[earned.hop]).leg;
            boolean climbs = leg != null && leg.climb != null;
            int until = climbs ? earned.hop + 1 : Math.min(hops, earned.hop + 2);
            for (int free = 0; free < (earned.legs.isEmpty() ? 1 : 2) && earned.miss >= NEARLY; free++) {
                RouteOrderLabel to = built(earned.plan.runs, earned.plan.legs, until, anchor, best.end);
                to = climbs ? to.caught() : to;
                to.turns = free > 0 ? Collections.<RouteOrderLabel.Turn>emptyList() : to.turns;
                own.screen(to, until - 1 - anchor, !climbs && until == hops ? goal : null, NEARLY);
                earned.miss = Math.min(earned.miss, to.miss);
                earned.free = free > 0;
            }
            flights.add(own);
        });
        List<Plan> out = new ArrayList<Plan>();
        all.stream().filter(earned -> earned.miss < NEARLY).sorted(Comparator.comparingDouble(earned -> total(earned.plan) + PER_BLOCK * Math.sqrt(earned.miss))).limit(FITS).forEach(earned -> {
            Set<List<Integer>> releases = new HashSet<List<Integer>>();
            int hop = earned.hop;
            if (earned.legs.isEmpty()) {
                out.add(earned.plan);
            }
            for (int leg : earned.legs) {
                if (out.size() < FITS && releases.size() < RELEASES_EACH && releases.add(released(ways.get(hop).get(leg).leg))) {
                    int[] legs = earned.plan.legs.clone();
                    legs[hop] = leg;
                    if (earned.free && spent.contains(around(new Plan(earned.plan.runs, legs), hop))) {
                        continue;
                    }
                    legs[hop] = earned.free ? freed(hop, leg) : leg;
                    Plan plan = new Plan(earned.plan.runs, legs);
                    if (total(plan) < total(best)) {
                        out.add(plan);
                    }
                }
            }
        });
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "EARNED %d plans, %d of %d near, best %s, in %.2f s", out.size(), all.stream().filter(earned -> earned.miss < NEARLY).count(), all.size(), all.stream().sorted(Comparator.comparingDouble(earned -> earned.miss)).limit(4).map(earned -> total(earned.plan) + String.format(Locale.ROOT, " %.3f hop %d", Math.sqrt(earned.miss), earned.hop)).collect(Collectors.toList()), (System.nanoTime() - t0) / 1.0e9));
        }
        return out;
    }

    private List<Plan> swung(Plan from) {
        List<Plan> out = new ArrayList<Plan>();
        for (int i = 0; i + 1 < hops; i++) {
            for (int j = i + 1; j < Math.min(hops, i + 1 + SWUNG_OVER); j++) {
                int free = from.runs[i] + from.runs[j];
                for (int a = 0; a < free; a++) {
                    int[] runs = from.runs.clone();
                    runs[i] = a;
                    runs[j] = free - 1 - a;
                    Plan plan = Math.abs(a - from.runs[i]) < 2 || Math.abs(runs[j] - from.runs[j]) < 2 ? null : from.checked(runs, from.legs.clone());
                    if (plan != null && swings.add(Arrays.toString(plan.runs) + Arrays.toString(plan.legs))) {
                        out.add(plan);
                    }
                }
            }
        }
        double[] worths = from.end.worths;
        if (worths != null) {
            out.sort(Comparator.comparingDouble(plan -> gain(plan, from, worths)));
        }
        return out.subList(0, Math.min(SWINGS, out.size()));
    }

    private static final boolean BRAKES = !"false".equals(System.getProperty("pkc.order.brakes"));
    private static final int BRAKES_EACH = 1;
    private static final double BRAKES_MISS = 0.1 * 0.1;
    private static final int BRAKES_LATER = 1;
    private static final int BRAKES_SOONER = 2;
    private final Map<List<Object>, Integer> walled = new HashMap<List<Object>, Integer>();

    private List<Plan> braked(Plan from) {
        List<Plan> out = new ArrayList<Plan>();
        if (from.end.sides == null || from.end.x == null) {
            return out;
        }
        List<RouteOrderLabel> chain = from.end.settled().chain();
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? fresh.get() : used;
        for (int i = 0; i + 1 < hops; i++) {
            for (RouteOrderLabel.Bump bump : flight.brakes(chain.get(i), chain.get(i + 1), from.end.x, from.end.z)) {
                int leg = walled.computeIfAbsent(Arrays.asList(i, from.legs[i], bump.side, bump.wall), key -> braked((Integer) key.get(0), (Integer) key.get(1), bump));
                int next = walled.computeIfAbsent(Arrays.asList(i + 1, from.legs[i + 1]), key -> braked((Integer) key.get(0), (Integer) key.get(1), null));
                for (int more = -BRAKES_SOONER; more <= BRAKES_LATER; more++) {
                    for (int run = 0; run <= from.runs[i + 1] + 1; run++) {
                        int[] runs = from.runs.clone();
                        int[] legs = from.legs.clone();
                        runs[i] += more;
                        runs[i + 1] = run;
                        legs[i] = leg;
                        legs[i + 1] = next;
                        Plan plan = from.checked(runs, legs);
                        if (plan != null && total(plan) < total(from) && swings.add(Arrays.toString(runs) + Arrays.toString(legs))) {
                            out.add(plan);
                        }
                    }
                }
            }
        }
        flights.add(flight);
        return out;
    }

    private int braked(int hop, int leg, RouteOrderLabel.Bump bump) {
        int made = freed(hop, leg);
        RouteOrderLabel way = ways.get(hop).get(made);
        way.turns = Collections.emptyList();
        if (bump != null) {
            way.bumps = new ArrayList<RouteOrderLabel.Bump>(way.bumps);
            way.bumps.add(bump);
        }
        return made;
    }

    private Plan settled(Plan from) {
        Plan best = from;
        if (best.miss() > most) {
            widened();
        }
        for (int move = 0; move < MOVES && best.miss() > most && goes(); move++) {
            List<Plan> all = new ArrayList<Plan>();
            List<Plan> near = new ArrayList<Plan>();
            for (int i = 0; i < hops; i++) {
                for (int j = 0; j < hops; j++) {
                    all.add(i == j ? null : best.with(-1, 0, i, j));
                }
                for (int leg = 0; leg < ways.get(i).size(); leg++) {
                    boolean alike = time(i, leg) == time(i, best.legs[i]);
                    for (int j = 0; j < (alike ? 1 : hops) && leg != best.legs[i]; j++) {
                        all.add(best.with(i, leg, j, -1));
                    }
                    int free = time(i, best.legs[i]) - time(i, leg);
                    int same = catches(i, best.legs[i]) - catches(i, leg);
                    for (int before = same - 1; before <= same + 1 && leg != best.legs[i] && i + 1 < hops; before++) {
                        near.add(best.beside(i, leg, before, free));
                    }
                }
            }
            all.removeIf(plan -> plan == null);
            near.removeIf(plan -> plan == null);
            double[] worths = WORTHS ? best.end.worths : null;
            if (worths != null) {
                Plan now = best;
                all.sort(Comparator.comparingDouble(plan -> gain(plan, now, worths)));
                near.sort(Comparator.comparingDouble(plan -> gain(plan, now, worths)));
                all = apart(best, all, WAYS_EACH, BEST);
                near = kinds(near);
            }
            List<Plan> next = improved(all, best.miss());
            if (worths != null && (next.isEmpty() || next.get(0).miss() >= WORTH * best.miss())) {
                next = improved(near, best.miss());
            }
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "%.1f s, SHIFT %d of %.4f with %d: ", (System.nanoTime() - begun) / 1.0e9, move, Math.sqrt(best.miss()), all.size()) + next.stream().limit(4).map(plan -> String.format(Locale.ROOT, "%.4f %s", Math.sqrt(plan.miss()), told(plan))).collect(Collectors.joining(", ")));
            }
            if (next.isEmpty() || next.get(0).miss() >= WORTH * best.miss()) {
                return best;
            }
            best = next.get(0);
        }
        return best;
    }

    private List<Plan> apart(Plan from, List<Plan> all, int each, int most) {
        List<Plan> out = new ArrayList<Plan>();
        Set<List<Integer>> kinds = new HashSet<List<Integer>>();
        Map<List<Integer>, Integer> taken = new HashMap<List<Integer>, Integer>();
        for (Plan plan : all) {
            List<Integer> kind = new ArrayList<Integer>();
            for (int i = 0; i < hops; i++) {
                kind.add(plan.runs[i]);
                kind.add(time(i, plan.legs[i]));
                kind.add(touch(i, plan));
            }
            int changed = IntStream.range(0, hops).filter(i -> plan.legs[i] != from.legs[i]).findFirst().orElse(-1);
            List<Integer> share = changed < 0 ? Collections.singletonList(-1) : Arrays.asList(changed, touch(changed, plan));
            if (taken.getOrDefault(share, 0) < (changed < 0 ? EXCHANGES : each) && (each > WAYS_EACH || kinds.add(kind))) {
                taken.merge(share, 1, Integer::sum);
                out.add(plan);
            }
            if (out.size() == most) {
                return out;
            }
        }
        return out;
    }

    private List<Plan> kinds(List<Plan> near) {
        Map<List<Integer>, Plan> out = new LinkedHashMap<List<Integer>, Plan>();
        for (Plan plan : near) {
            List<Integer> kind = new ArrayList<Integer>();
            for (int i = 0; i < hops; i++) {
                kind.add(plan.runs[i]);
                kind.add(time(i, plan.legs[i]));
                kind.add(touch(i, plan));
            }
            out.putIfAbsent(kind, plan);
        }
        return new ArrayList<Plan>(out.values()).subList(0, Math.min(NEAR_BY, out.size()));
    }

    private static List<Integer> released(PlanReach.Leg leg) {
        PlanReach.Climb next = leg.next == null ? null : leg.next.climb;
        return next == null ? Collections.singletonList(leg.climb.release) : Arrays.asList(leg.climb.release, next.enter, next.presses, next.touch, next.release);
    }

    private int catches(int hop, int leg) {
        PlanReach.Leg way = ways.get(hop).get(leg).leg;
        return way == null || way.climb == null ? time(hop, leg) : way.climb.touch;
    }

    private int touch(int hop, Plan plan) {
        PlanReach.Leg leg = ways.get(hop).get(plan.legs[hop]).leg;
        return leg == null || leg.climb == null ? 0 : (leg.climb.touch * TOUCHES + leg.climb.release) * (leg.next == null ? 1 : TOUCHES) + (leg.next == null ? 0 : leg.next.climb.touch);
    }

    private String told(Plan plan) {
        return IntStream.range(0, hops).mapToObj(i -> "r" + plan.runs[i] + "+" + time(i, plan.legs[i])).collect(Collectors.joining(" "));
    }

    private double gain(Plan plan, Plan from, double[] worths) {
        double out = 0.0;
        for (int i = 0; i < hops; i++) {
            out -= (plan.runs[i] - from.runs[i] + time(i, plan.legs[i]) - time(i, from.legs[i])) * worths[i];
        }
        return out;
    }

    private RouteOrderLabel built(int[] runs, int[] legs, int until, int anchor, RouteOrderLabel solved) {
        RouteOrderLabel at = start;
        for (int i = 0; i < until; i++) {
            RouteOrderLabel to = ways.get(i).get(legs[i]);
            RouteOrderLabel next = new RouteOrderLabel(at, to.surface, at.tick + runs[i] + time(i, legs[i]), runs[i], to.leg, to.cells, to.bounce, to.ends).like(to);
            next.node = to.node;
            next.left = to.left;
            next.turns = SAME_SIDES && !next.free && next.turns.isEmpty() ? sides.get(i) : next.turns;
            at = next;
            if (i == anchor) {
                at.x = solved.x;
                at.z = solved.z;
                at.drag = PlanReach.DRAG;
            }
        }
        return at;
    }

    private List<Plan> promising(Plan from, List<Plan> all) {
        if (all.size() <= LOOKED || from.end.x == null) {
            return all;
        }
        return ranked(from, all);
    }

    private List<Plan> ranked(Plan from, List<Plan> all) {
        double[] worths = from.end.worths;
        if (worths != null) {
            all.sort(Comparator.comparingDouble(plan -> gain(plan, from, worths)));
            List<Plan> climbs = all.stream().filter(plan -> plan.end == null && total(plan) < total(from) - 1).collect(Collectors.toList());
            all.removeAll(climbs);
            all = apart(from, all, LOOKED_EACH, LISTED);
            all.addAll(climbs);
        }
        Map<Plan, Double> worth = new ConcurrentHashMap<Plan, Double>();
        near = Collections.emptyMap();
        Set<Plan> rounds = ConcurrentHashMap.newKeySet();
        all.parallelStream().forEach(plan -> {
            Double told = judged.get(plan);
            if (told != null) {
                worth.put(plan, told);
                return;
            }
            int changed = changed(plan, from);
            int until = Math.min(hops, changed + 1 + AFTER);
            int anchor = Math.max(-1, changed - BEFORE);
            RouteOrderLabel to = built(plan.runs, plan.legs, until, anchor, from.end);
            List<Integer> place = SCREENS ? place(plan, from, to, changed, anchor, until) : null;
            double[] screened = place == null ? null : screens.get(place);
            if (screened != null) {
                worth.put(plan, screened[0]);
                if (screened[1] > 0.0) {
                    rounds.add(plan);
                }
                return;
            }
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? fresh.get() : used;
            RouteOrderLabel way = ways.get(changed).get(plan.legs[changed]);
            if (goes()) {
                flight.screen(to, until - 1 - anchor, until == hops ? goal : null, FURTHEST);
            } else {
                to.miss = FAR;
            }
            if (goes() && to.miss > FURTHEST && !way.free && way.leg != null && way.leg.climb != null && plan.legs[changed] != from.legs[changed]) {
                RouteOrderLabel round = built(plan.runs, plan.legs, until, anchor, from.end);
                RouteOrderLabel at = round;
                for (int i = until - 1; i > changed; i--) {
                    at = at.before;
                }
                at.turns = Collections.<RouteOrderLabel.Turn>emptyList();
                flight.screen(round, until - 1 - anchor, until == hops ? goal : null, FURTHEST);
                if (round.miss < to.miss) {
                    to = round;
                    rounds.add(plan);
                }
            }
            flights.add(flight);
            double away = to.x == null || until == hops ? 0.0 : Far.of(to.x[to.tick] - from.end.x[to.tick + 1], to.z[to.tick] - from.end.z[to.tick + 1]);
            worth.put(plan, to.miss + SHIFTED * away * away);
            if (place != null && goes()) {
                screens.put(place, new double[]{to.miss + SHIFTED * away * away, rounds.contains(plan) ? 1.0 : 0.0});
            }
        });
        for (Plan plan : rounds) {
            int hop = changed(plan, from);
            int[] legs = plan.legs.clone();
            legs[hop] = freed(hop, legs[hop]);
            Plan to = new Plan(plan.runs, legs);
            worth.put(to, worth.remove(plan));
            all.set(all.indexOf(plan), to);
        }
        judged.putAll(worth);
        near = all.stream().filter(plan -> total(plan) < total(from) - 1).collect(Collectors.toMap(plan -> plan, worth::get));
        List<Plan> looked = all;
        return Stream.concat(looked.stream().sorted(Comparator.comparingDouble(worth::get)).limit(LOOKED / 2), looked.stream().sorted(Comparator.comparingDouble(plan -> total(plan) + PER_BLOCK * Math.sqrt(worth.get(plan)))).limit(LOOKED / 2)).distinct().collect(Collectors.toList());
    }

    private List<Integer> place(Plan plan, Plan from, RouteOrderLabel to, int changed, int anchor, int until) {
        double[] x = from.end.x;
        double[] z = from.end.z;
        RouteOrderLabel at = to;
        for (int i = until - 1; i > anchor; i--) {
            at = at.before;
        }
        int after = to.tick + 1;
        if (x == null || z == null || at.tick >= x.length || until < hops && after >= x.length) {
            return null;
        }
        List<Integer> out = new ArrayList<Integer>();
        out.add(changed);
        out.add(until);
        for (int i = anchor + 1; i < until; i++) {
            out.add(plan.runs[i]);
            out.add(plan.legs[i]);
        }
        out.add((int) Math.round(x[at.tick] / SCREEN_PLACE));
        out.add((int) Math.round(z[at.tick] / SCREEN_PLACE));
        if (at.tick > 0) {
            out.add((int) Math.round((x[at.tick] - x[at.tick - 1]) / SCREEN_SPEED));
            out.add((int) Math.round((z[at.tick] - z[at.tick - 1]) / SCREEN_SPEED));
        }
        if (until < hops) {
            out.add((int) Math.round(x[after] / SCREEN_PLACE));
            out.add((int) Math.round(z[after] / SCREEN_PLACE));
        }
        return out;
    }

    private RouteOrderLabel at(int[] runs, int[] legs, double cut) {
        List<Integer> key = new ArrayList<Integer>();
        Arrays.stream(runs).forEach(key::add);
        Arrays.stream(legs).forEach(key::add);
        RouteOrderLabel made = known.get(key);
        if (made != null && (made.miss <= made.cut || cut <= made.cut)) {
            return made;
        }
        asked.incrementAndGet();
        RouteOrderLabel at = built(runs, legs, hops, -1, null);
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? fresh.get() : used;
        at = flight.whole(at, goal, cut);
        flights.add(flight);
        known.put(key, at);
        return at;
    }
}
