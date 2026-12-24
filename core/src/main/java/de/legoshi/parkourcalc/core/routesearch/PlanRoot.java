package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

final class PlanRoot {

    private static final boolean FROM_EDGE = !"false".equals(System.getProperty("pkc.plan.opensFromEdge"));
    private static final int MOST_KICKS = 3;
    private static final int KICK_SPAN = 3;
    static final double PLACES = 50.0;

    final FastPlayer start;
    final int offset;
    final int[] keys;
    final float[] yaws;
    final PlanMap map;
    final PlanMapped ways;
    boolean wades;
    boolean springs;
    boolean rare;
    boolean strange;
    PlanDeadEnds deadEnds = new PlanDeadEnds();
    PlanTimings timings = new PlanTimings();
    PlanNearby nearby = new PlanNearby();
    Map<Object, PlanAlive> alive = new HashMap<Object, PlanAlive>();
    final Map<List<Integer>, PlanRoot> byOrder = new HashMap<List<Integer>, PlanRoot>();
    final PlanOrders.Guide guide;
    final List<Integer> order;
    private PlanOpening opening;
    private int openedTo;
    PlanOffer offer;
    Map<Integer, Double> misses = new ConcurrentHashMap<Integer, Double>();
    volatile int lag;
    volatile boolean waited;
    PlanLeads.Lead lead = PlanLeads.NONE;
    volatile int barrenLag;
    final AtomicLong listed = new AtomicLong();
    final AtomicLong plainCuts = new AtomicLong();
    final AtomicInteger landed = new AtomicInteger();
    PlanKicks.Kick kick;
    double turn;
    int pools;
    PlanLevel under;
    PlanCandidate by;
    PlanTouch touch;
    int pulls;
    private final Map<List<Integer>, int[]> kicks = new HashMap<List<Integer>, int[]>();
    private int from = Integer.MAX_VALUE;
    private final Set<Integer> asked = new HashSet<Integer>();
    final PlanGrabs grabs = new PlanGrabs();
    PlanLeaps leaps = PlanLeaps.SHARE > 0 ? new PlanLeaps() : null;
    PlanRoot plain = this;
    int hopped;
    boolean leapt;
    PlanTwins twins = new PlanTwins();

    PlanRoot(FastPlayer start, int[] keys, float[] yaws, PlanMapped ways, PlanMap map, PlanOrders.Guide guide, List<Integer> order) {
        this.guide = guide;
        this.order = order;
        this.start = start;
        this.offset = keys.length;
        this.keys = keys;
        this.yaws = yaws;
        this.ways = ways;
        this.map = map;
    }

    boolean climbs() {
        return map.held != null && (touch != null || offset == 0);
    }

    PlanCells[][] remaining(int ticks) {
        return wades ? ways.forward.remainingByWater(ticks) : ways.forward.remaining(ticks);
    }

    synchronized PlanRoot along(List<Integer> contacts) {
        PlanRoot known = byOrder.get(contacts);
        if (known == null) {
            known = new PlanRoot(start, keys, yaws, ways, map, new PlanOrders.Guide(contacts, 0), order);
            known.deadEnds = deadEnds;
            known.timings = timings;
            known.nearby = nearby;
            known.twins = twins;
            known.misses = misses;
            known.lead = lead;
            known.kick = kick;
            known.leaps = leaps;
            known.plain = plain;
            known.leapt = leapt;
            known.turn = turn;
            known.wades = wades;
            known.springs = springs;
            known.rare = rare;
            known.strange = strange;
            known.alive = offset == 0 ? alive : known.alive;
            known.pools = pools;
            byOrder.put(contacts, known);
        }
        return known;
    }

    synchronized boolean shorter(int target) {
        boolean out = target < from;
        from = Math.min(from, target);
        return out;
    }

    synchronized boolean asks(int target) {
        return asked.add(target);
    }

    synchronized boolean possible(int last, int ticks, PlanCells[][] remaining, AtomicLong work) {
        if (FROM_EDGE && offset == 0 && map.origin.onGround && map.start >= 0) {
            PlanCells open = remaining[ticks][map.start];
            if (open != null && ways.forward.meets(map.origin(), open)) {
                return true;
            }
        }
        if (opening == null || last > openedTo) {
            openedTo = last;
            opening = new PlanOpening(map, last - offset);
            work.addAndGet(opening.work());
        }
        return opening.possible(remaining, ways.forward.climbs, ticks, offset + ticks);
    }

    private List<Integer> place(PlanReach.Climb grab) {
        PlanLadder ladder = map.ladders[grab.ladder];
        return Arrays.asList(ladder.dry() ? ladder.pool : -1 - ladder.pool, ladder.normalX, ladder.normalZ, (int) Math.round(ladder.wall * PLACES), grab.height / KICK_SPAN);
    }

    synchronized void kicked(PlanReach.Climb grab) {
        int[] earliest = kicks.computeIfAbsent(place(grab), k -> filled(MOST_KICKS));
        for (int i = 0, tick = grab.touch; i < earliest.length; i++) {
            if (tick < earliest[i]) {
                int later = earliest[i];
                earliest[i] = tick;
                tick = later;
            }
        }
    }

    private static int[] filled(int n) {
        int[] out = new int[n];
        Arrays.fill(out, Integer.MAX_VALUE);
        return out;
    }

    boolean refuses(PlanReach.Climb grab) {
        return map.held != null && !map.ladders[map.held.ladder].wet() && (map.held.ladder == grab.ladder || map.ladders[map.held.ladder].sameColumn(map.ladders[grab.ladder])) || kickedBefore(grab);
    }

    synchronized boolean kickedBefore(PlanReach.Climb grab) {
        if (grab == null || !map.ladders[grab.ladder].wet()) {
            return false;
        }
        int[] earliest = kicks.get(place(grab));
        return earliest != null && earliest[MOST_KICKS - 1] <= grab.touch;
    }
}
