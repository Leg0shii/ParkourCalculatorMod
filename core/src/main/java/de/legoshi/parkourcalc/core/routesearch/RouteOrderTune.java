package de.legoshi.parkourcalc.core.routesearch;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.DoubleAccumulator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class RouteOrderTune {

    private static final int MOVES = 12;
    private static final int STARTS = 3;
    private static final int EXCHANGES = 10;
    private static final int WAYS_EACH = 2;
    private static final int TOUCHES = 1000;
    private static final int NEAR_BY = 300;
    private static final boolean SHIFTS_FIRST = !"false".equals(System.getProperty("pkc.order.shiftsFirst"));
    private static final int MOST_TRIED = 20000;
    static final int NEAR = 1;
    private static final int CLIMBS_SOONER = Integer.getInteger("pkc.order.climbsSooner", 6);
    private static final int IDLE = 3;
    private static final int CORNERED = 12;
    private static final int BEST = Integer.getInteger("pkc.order.best", 60);
    private static final boolean WORTHS = BEST > 0;
    private static final double WORTH = 0.9;
    private static final double NEARLY = 0.03 * 0.03;

    private final ConcurrentLinkedQueue<RouteOrderFlight> flights = new ConcurrentLinkedQueue<RouteOrderFlight>();
    private final Supplier<RouteOrderFlight> fresh;
    Consumer<String> note;
    BooleanSupplier stopped = () -> false;
    Runnable slower = () -> { };
    private final List<double[]> goal;
    private final double most;
    private final Map<List<Integer>, RouteOrderLabel> known = new ConcurrentHashMap<List<Integer>, RouteOrderLabel>();
    private final List<List<RouteOrderLabel>> ways = new ArrayList<List<RouteOrderLabel>>();
    Function<RouteOrderLabel, List<RouteOrderLabel>> others = label -> Collections.<RouteOrderLabel>emptyList();
    private RouteOrderLabel start;
    private List<RouteOrderLabel> first;
    private boolean wide;
    private int hops;
    private final AtomicInteger asked = new AtomicInteger();
    int tried;
    Consumer<RouteOrderLabel> found = label -> { };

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

    private boolean goes() {
        return asked.get() <= MOST_TRIED && !stopped.getAsBoolean();
    }

    private List<Plan> solved(List<Plan> all) {
        return all.parallelStream().map(plan -> goes() ? plan.solved() : null).filter(plan -> plan != null).sorted(Comparator.comparingDouble(Plan::miss)).collect(Collectors.toList());
    }

    private List<Plan> improved(List<Plan> all, double cut) {
        DoubleAccumulator least = new DoubleAccumulator(Math::min, cut);
        return all.parallelStream().map(plan -> {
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
        wide = false;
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
        best = settled(adopted(best));
        best = best.miss() > most ? cornered(Collections.singletonList(best)).get(0) : best;
        if (note != null) {
            note.accept(String.format(Locale.ROOT, "NEAR %d was %.4f cornered %.4f shifted %.4f %s%s", best.end.tick, Math.sqrt(was), Math.sqrt(turned), Math.sqrt(best.miss()), Arrays.toString(best.runs), best.end.why));
        }
        int idle = 0;
        for (int more = 0; more < spare && idle < IDLE && best.miss() > most && goes(); more++) {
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
        while (goes()) {
            found.accept(best.end);
            best = adopted(best);
            Plan next = null;
            Plan from = best;
            List<Plan> starts = solved(moved(best, true).stream().filter(plan -> Arrays.equals(plan.legs, from.legs)).collect(Collectors.toList()));
            Plan quick = together(best, starts);
            if (quick != null) {
                best = further(best, quick);
                continue;
            }
            slower.run();
            widened();
            starts = solved(moved(best, true));
            if (note != null) {
                note.accept(String.format(Locale.ROOT, "%.1f s, %d solves ", (System.nanoTime() - begun) / 1.0e9, asked.get()) + "FEWER of " + best.end.tick + ": " + starts.stream().limit(5).map(plan -> String.format(Locale.ROOT, "%d %.4f", plan.end.tick, Math.sqrt(plan.miss()))).collect(Collectors.joining(", ")) + (starts.isEmpty() ? "" : " WHY" + Arrays.toString(starts.get(0).runs) + Arrays.toString(starts.get(0).legs) + starts.get(0).end.why));
            }
            Plan all = together(best, starts);
            if (all != null) {
                best = further(best, all);
                continue;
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
        found.accept(best.end);
        return best.end;
    }

    private Plan adopted(Plan plan) {
        if (plan.end.sides == null) {
            return plan;
        }
        List<RouteOrderLabel> chain = plan.end.settled().chain();
        for (int i = 0; i < hops; i++) {
            ways.get(i).set(plan.legs[i], chain.get(i));
        }
        known.clear();
        return plan;
    }

    private void widened() {
        if (wide || !goes()) {
            return;
        }
        wide = true;
        IntStream.range(0, hops).parallel().forEach(i -> {
            RouteOrderLabel to = first.get(i);
            for (RouteOrderLabel way : goes() ? others.apply(to) : Collections.<RouteOrderLabel>emptyList()) {
                int longer = way.tick - way.leaves() - to.tick + to.leaves();
                if (longer <= NEAR && longer >= (way.leg != null && way.leg.climb != null ? -CLIMBS_SOONER : -NEAR)) {
                    ways.get(i).add(way);
                }
            }
        });
        if (note != null) {
            note.accept("WAYS " + IntStream.range(0, hops).mapToObj(i -> i + ": " + ways.get(i).stream().map(way -> (way.tick - way.leaves()) + (way.leg != null && way.leg.climb != null ? "L" + way.leg.climb.touch : "")).collect(Collectors.joining(" "))).collect(Collectors.joining(", ")));
        }
    }

    private Plan together(Plan from, List<Plan> starts) {
        List<Plan> lands = starts.stream().filter(plan -> plan.miss() <= most).collect(Collectors.toList());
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
        return solved(all).stream().filter(plan -> plan.miss() <= most).min(Comparator.comparingInt(plan -> plan.end.tick)).orElse(null);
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
            Plan next = new Plan(runs, now.legs).solved();
            if (next.miss() > most) {
                return now;
            }
            before = now;
            now = next;
        }
        return now;
    }

    private List<Plan> cornered(List<Plan> all) {
        AtomicBoolean lands = new AtomicBoolean();
        return all.subList(0, Math.min(CORNERED, all.size())).parallelStream().map(plan -> {
            RouteOrderFlight used = flights.poll();
            RouteOrderFlight flight = used == null ? fresh.get() : used;
            Plan out = new Plan(plan.runs, plan.legs);
            out.end = flight.cornered(plan.end, goal, () -> lands.get() || !goes());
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
                all = apart(best, all);
                all.addAll(kinds(near));
            }
            List<Plan> next = improved(all, best.miss());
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

    private List<Plan> apart(Plan from, List<Plan> all) {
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
            if (taken.getOrDefault(share, 0) < (changed < 0 ? EXCHANGES : WAYS_EACH) && kinds.add(kind)) {
                taken.merge(share, 1, Integer::sum);
                out.add(plan);
            }
            if (out.size() == BEST) {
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

    private int catches(int hop, int leg) {
        PlanReach.Leg way = ways.get(hop).get(leg).leg;
        return way == null || way.climb == null ? time(hop, leg) : way.climb.touch;
    }

    private int touch(int hop, Plan plan) {
        PlanReach.Leg leg = ways.get(hop).get(plan.legs[hop]).leg;
        return leg == null || leg.climb == null ? 0 : leg.climb.touch * TOUCHES + leg.climb.release;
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

    private RouteOrderLabel at(int[] runs, int[] legs, double cut) {
        List<Integer> key = new ArrayList<Integer>();
        Arrays.stream(runs).forEach(key::add);
        Arrays.stream(legs).forEach(key::add);
        RouteOrderLabel made = known.get(key);
        if (made != null && (made.miss <= made.cut || cut <= made.cut)) {
            return made;
        }
        asked.incrementAndGet();
        RouteOrderLabel at = start;
        for (int i = 0; i < hops; i++) {
            RouteOrderLabel to = ways.get(i).get(legs[i]);
            RouteOrderLabel next = new RouteOrderLabel(at, to.surface, at.tick + runs[i] + time(i, legs[i]), runs[i], to.leg, to.cells, to.bounce, to.ends).like(to);
            next.node = to.node;
            next.left = to.left;
            at = next;
        }
        RouteOrderFlight used = flights.poll();
        RouteOrderFlight flight = used == null ? fresh.get() : used;
        at = flight.whole(at, goal, cut);
        flights.add(flight);
        known.put(key, at);
        return at;
    }
}
