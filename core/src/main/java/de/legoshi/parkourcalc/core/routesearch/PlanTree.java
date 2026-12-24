package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

final class PlanTree implements PlanReach.Landings {

    static final class Landing {
        final PlanReach.Leg leg;
        final int surface;
        final int tick;
        final PlanCells cells;
        final double bounce;

        Landing(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            this.leg = leg;
            this.surface = surface;
            this.tick = tick;
            this.cells = cells;
            this.bounce = bounce;
        }

        Landing bare() {
            return new Landing(leg, surface, tick, null, bounce);
        }
    }

    private static final int GRABS_PER_PLAN = 4;
    private static final boolean HOPS_APART = !"false".equals(System.getProperty("pkc.plan.hopsApart"));
    private static final int[] WAITS = {0, 1, 2, 3, 4, 6, 8, 11, 14, 18, 23};
    private static final int TICK_SPAN = 1000;
    private static final double BOUNCE_SCALE = 1000.0;
    private static final long BOUNCE_SPAN = 1_000_000L;
    private static final long GUIDE_SPAN = 1L << 48;

    final List<PlanDraft> plans = new ArrayList<PlanDraft>();
    final List<PlanDraft> grabs = new ArrayList<PlanDraft>();
    boolean cut;
    int until = Integer.MAX_VALUE;
    PlanOrders.Guide guide;
    PlanLeaves leaves;
    PlanAlive alive;
    PlanWholeTrunks trunks;
    Predicate<List<Landing>> stems;
    int stemmed;
    Function<PlanDraft, PlanCandidate> whole;
    int mostRepeats = Integer.MAX_VALUE;
    boolean coarse;
    int mostAlike = Integer.MAX_VALUE;
    boolean byEntry;
    boolean shares;
    Collection<Integer> stood = Collections.emptyList();
    private int repeated;
    private int broken;
    private long budget;
    private final Map<List<Integer>, Integer> alike = new HashMap<List<Integer>, Integer>();
    private final PlanMap map;
    private final PlanCells[][] remaining;
    private final PlanCells[][] direct;
    private final int target;
    private final PlanClimbs climbs;
    private final PlanDeadEnds deadEnds;
    private final PlanGrabs.Listed grabbed;
    private final Predicate<PlanReach.Climb> known;
    private final int mostPlans;
    private final long mostWork;
    private static final boolean CUTS = Boolean.getBoolean("pkc.plan.listCuts");
    private final BooleanSupplier stopped;
    static final boolean HAD = !"false".equals(System.getProperty("pkc.plan.hadGrabs"));
    private static final int SLACK_GRABS = Integer.getInteger("pkc.route.slackGrabs", 64);
    private final PlanReach reach;
    private final PlanKeyed<long[]> arrivals = new PlanKeyed<long[]>();
    private final Map<Long, List<PlanCells>> fruitless = new HashMap<Long, List<PlanCells>>();
    Map<Long, List<PlanCells>> barren;
    private int revisited;
    private final Map<List<Long>, List<PlanCells>> touching = new HashMap<List<Long>, List<PlanCells>>();
    private final List<Landing> path = new ArrayList<Landing>();
    private List<Landing> found;
    private int refused;
    private int touched;
    private PlanWants wants;
    PlanCells[][] beyond;
    private boolean plunging;
    private PlanWants wantsBeyond;
    private PlanClimbs.Ends endsBeyond;
    private final PlanKeyed<long[]> arrivalsBeyond = new PlanKeyed<long[]>();
    private PlanClimbs.Ends ends;
    private PlanClimbs.Ends straight;
    private PlanReach.Leg shutLeg;
    private int shutAt;
    PlanEarlier.Late late;
    PlanCatches catches;
    PlanKept kept;
    int lastSpring = PlanMap.NONE;
    Predicate<PlanReach.Climb> only;
    boolean rare;
    int lastCatch = Integer.MAX_VALUE;
    boolean first;
    PlanLadder left;
    private long asked;

    PlanTree(PlanMap map, PlanCells[][] remaining, PlanCells[][] direct, int target, PlanClimbs climbs, PlanDeadEnds deadEnds, Set<PlanKey> grabbed, Predicate<PlanReach.Climb> known, int mostPlans, long mostWork, BooleanSupplier stopped) {
        this(map, remaining, direct, target, climbs, deadEnds, PlanGrabs.in(grabbed), known, mostPlans, mostWork, stopped);
    }

    PlanTree(PlanMap map, PlanCells[][] remaining, PlanCells[][] direct, int target, PlanClimbs climbs, PlanDeadEnds deadEnds, PlanGrabs.Listed grabbed, Predicate<PlanReach.Climb> known, int mostPlans, long mostWork, BooleanSupplier stopped) {
        this.known = known;
        this.map = map;
        this.remaining = remaining;
        this.direct = direct;
        this.target = target;
        this.climbs = climbs;
        this.deadEnds = deadEnds;
        this.grabbed = grabbed;
        this.mostPlans = mostPlans;
        this.mostWork = mostWork;
        this.stopped = stopped;
        this.reach = new PlanReach(map, this, true);
    }

    long work() {
        return reach.work() + asked;
    }

    private boolean arrives(PlanReach.Climb climb) {
        if (catches == null) {
            return true;
        }
        long before = catches.work();
        boolean out = catches.arrives(climb, target - climb.touch);
        asked += catches.work() - before;
        return out;
    }

    void grow() {
        try {
            grows();
        } finally {
            reach.rest();
        }
    }

    private void grows() {
        budget = mostWork;
        wants = alive == null ? new PlanWants(map, remaining, remaining, target, climbs, until) : alive.wants();
        wantsBeyond = beyond == null ? null : new PlanWants(map, beyond, beyond, target, climbs, until);
        if (map.origin.onGround) {
            descend(map.start, 0, map.origin(), Math.max(0.0, map.origin.motionY));
            return;
        }
        found = new ArrayList<Landing>();
        List<Landing> landings = found;
        reach.start(target);
        follow(landings);
    }

    private int room(PlanCells end) {
        int least = end.count();
        for (Landing landing : path) {
            least = Math.min(least, landing.cells.count());
        }
        return least;
    }

    @Override
    public void plunging(boolean on) {
        plunging = on && beyond != null;
    }

    private PlanWants wanted() {
        return plunging ? wantsBeyond : wants;
    }

    private PlanCells useful(int surface, int tick, PlanCells cells) {
        PlanCells left = tick > target ? null : remaining[target - tick][surface];
        return reach.within(cells, left);
    }

    private PlanCells stays(int surface, int tick, PlanCells now) {
        PlanCells there = reach.stay(surface, now);
        PlanCells out = useful(surface, tick, there);
        if (out != there) {
            reach.back(there);
        }
        return out;
    }

    private void follow(List<Landing> landings) {
        long whole = budget;
        int left = landings.size();
        for (Landing landing : landings) {
            budget = shares && left > 1 ? reach.work() + (whole - reach.work()) / left : whole;
            left--;
            int before = path.isEmpty() ? 0 : path.get(path.size() - 1).tick;
            shutLeg = null;
            if (kept != null && !kept.lands(path, landing)) {
                continue;
            }
            path.add(landing);
            if (mostRepeats < path.size() && PlanSpread.repeats(stood, path) > mostRepeats) {
                cut = true;
                refused += shares ? 0 : 1;
                repeated++;
                path.remove(path.size() - 1);
                continue;
            }
            if (deadEnds.covers(path, before, landing.tick)) {
                refused++;
                path.remove(path.size() - 1);
                continue;
            }
            if (stems != null && path.size() > 1 && stems.test(path)) {
                stemmed++;
                refused++;
                path.remove(path.size() - 1);
                continue;
            }
            if (trunks != null && missed(landing)) {
                refused++;
                path.remove(path.size() - 1);
                continue;
            }
            descend(landing.surface, landing.tick, landing.cells, landing.bounce);
            path.remove(path.size() - 1);
        }
        budget = whole;
    }

    private boolean missed(Landing landing) {
        PlanCells after = landing.bounce > PlanReach.BOUNCE ? null : reach.stay(landing.surface, landing.cells);
        return after != null && trunks.misses(path, landing.tick, () -> whole.apply(new PlanDraft(path, landing.tick + 1, after)));
    }

    private void descend(int surface, int landed, PlanCells cells, double bounce) {
        if (plans.size() >= mostPlans || grabs.size() >= mostPlans * GRABS_PER_PLAN || (CUTS ? reach.work() + asked : reach.work()) > budget || over()) {
            cut = true;
            broken++;
            return;
        }
        long key = surface * (long) TICK_SPAN + landed + Math.round(bounce * BOUNCE_SCALE) * BOUNCE_SPAN + (guide == null && kept == null ? 0L : path.size() * GUIDE_SPAN);
        boolean plain = rare && !PlanMovesRare.uses(map, path);
        key = plain ? ~key : key;
        List<PlanCells> never = barren == null ? null : barren.computeIfAbsent(key + target - 2L * landed, k -> new CopyOnWriteArrayList<PlanCells>());
        if (never != null && covers(never, cells)) {
            return;
        }
        int revisitedBefore = revisited;
        List<PlanCells> known = fruitless.computeIfAbsent(key, k -> new ArrayList<PlanCells>());
        if (covers(known, cells)) {
            revisited++;
            return;
        }
        List<PlanCells> sameWay = map.ladders.length > 0 || shares && mostRepeats < Integer.MAX_VALUE ? touching.computeIfAbsent(way(key), k -> new ArrayList<PlanCells>()) : known;
        if (covers(sameWay, cells)) {
            revisited++;
            return;
        }
        int before = plans.size();
        int refusedBefore = refused;
        int touchedBefore = touched;
        int repeatedBefore = repeated;
        int brokenBefore = broken;
        found = new ArrayList<Landing>();
        List<Landing> landings = found;
        PlanCells now = cells;
        BitSet allowed = leaves == null ? null : leaves.from(path.size(), landed);
        for (int t = landed; t <= target && now != null; t++) {
            if (t == target && bounce < 0.0 && t == landed) {
                break;
            }
            if (t == target) {
                PlanCells end = map.goals[surface] && (kept == null || kept.ends(path)) && (alive == null || alive.aim.goals()) && (guide == null || guide.ends(path.size())) ? reach.within(now, map.goalCells) : null;
                end = plain ? null : end;
                if (end != null && deadEnds.covers(path, landed, target)) {
                    refused++;
                } else if (end != null) {
                    PlanDraft draft = new PlanDraft(path, target, end);
                    draft.room = room(end);
                    plans.add(draft);
                }
                break;
            }
            if (leaves != null && t < target && (leaves.ends(path.size()) ? !map.goals[surface] : t >= allowed.length())) {
                break;
            }
            if (t >= lastCatch) {
                break;
            }
            if (bounce > PlanReach.BOUNCE) {
                reach.bounce(surface, t, now, bounce, target);
                break;
            }
            if (PlanMovesHovers.leaves(bounce, t - landed) && (alive == null || alive.leaves(surface, t)) && (kept == null || kept.leaves(path, t)) && (leaves == null || allowed.get(t))) {
                if (coarse && Arrays.binarySearch(WAITS, t - landed) < 0) {
                    cut = true;
                } else {
                    reach.leave(surface, t, now, target);
                }
            }
            PlanCells next = map.landsAt(surface, t + 1) ? stays(surface, t + 1, now) : null;
            if (now != cells) {
                reach.back(now);
            }
            now = next;
        }
        follow(landings);
        if ((shares ? broken == brokenBefore : !cut) && plans.size() == before && refused == refusedBefore) {
            List<PlanCells> closed = touched == touchedBefore && (!shares || repeated == repeatedBefore) ? known : sameWay;
            closed.removeIf(dead -> dead.inside(cells));
            closed.add(cells);
            if (never != null && !cut && touched == touchedBefore && revisited == revisitedBefore) {
                never.add(cells);
            }
        }
    }

    private static boolean covers(List<PlanCells> dead, PlanCells cells) {
        for (PlanCells known : dead) {
            if (cells.inside(known)) {
                return true;
            }
        }
        return false;
    }

    private List<Long> way(long key) {
        List<Long> way = new ArrayList<Long>();
        way.add(key);
        PlanReach.Climb climb = grabs.size() < SLACK_GRABS && !path.isEmpty() ? path.get(0).leg.climb : null;
        way.add(climb == null ? 0L : climb.then < 0 ? climb.slack : climb.slack + 1000L * climb.thenTurn + 1000000L * (climb.then + 1));
        if (shares && mostRepeats < Integer.MAX_VALUE) {
            way.add(-1L - PlanSpread.repeats(stood, path));
        }
        if (HOPS_APART) {
            way.add(-1000L - path.size());
        }
        int last = PlanMap.NONE;
        for (Landing landing : path) {
            if (landing.surface != last) {
                way.add((long) landing.surface);
            }
            last = landing.surface;
        }
        return way;
    }

    private boolean guided(int contact) {
        int next = guide.next(path.size());
        return next == contact || next != PlanMap.NONE && map.kin(next) == map.kin(contact);
    }

    private double guidedLowest(int tick) {
        int next = guide.next(path.size());
        double out = wanted().lowest(next, tick);
        for (int i = 0; next <= PlanOrders.ladder(0) && i < map.ladders.length; i++) {
            out = map.ladders[i].kin(map.ladders[PlanOrders.ladderOf(next)]) ? Math.min(out, wanted().lowest(PlanOrders.ladder(i), tick)) : out;
        }
        return out;
    }

    private boolean returns(int contact) {
        return left != null && !path.isEmpty() && contact <= PlanOrders.ladder(0) && PlanOrders.ladderOf(contact) < map.ladders.length && left.sameColumn(map.ladders[PlanOrders.ladderOf(contact)]);
    }

    @Override
    public boolean wants(int contact, int tick) {
        return tick <= lastCatch && !returns(contact) && (guide == null || guided(contact)) && (kept == null || kept.wants(path, contact, tick)) && (lastSpring == PlanMap.NONE || PlanSprings.wants(map, path, contact, tick, lastSpring)) && (leaves == null || (contact < 0 && PlanLeaps.CATCHES ? leaves.landsFrom(path.size() + 1, tick) : leaves.lands(path.size() + 1, tick))) && (contact < 0 || map.landsAt(contact, tick)) && wanted().contact(contact, tick);
    }

    @Override
    public boolean falls(PlanReach reach, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion) {
        return tick >= lastCatch;
    }

    @Override
    public boolean over() {
        if (stopped.getAsBoolean() || first && !(plans.isEmpty() && grabs.isEmpty()) || CUTS && reach.work() + asked > budget) {
            cut = true;
            return true;
        }
        return false;
    }

    @Override
    public double lowest(int tick) {
        if (tick > lastCatch) {
            return Double.MAX_VALUE;
        }
        if (guide != null && guide.next(path.size()) == PlanMap.NONE) {
            return Double.MAX_VALUE;
        }
        double out = guide == null ? wanted().lowest(tick) : guidedLowest(tick);
        return beyond == null || plunging ? out : Math.min(out, PlanMovesPlunges.lowest(map, wantsBeyond, tick));
    }

    @Override
    public boolean expects(PlanReach.Climb climb) {
        return (only == null || only.test(climb)) && (alive == null || alive.aim.ladders()) && (leaves == null || !PlanLeaps.CATCHES || leaves.lands(path.size() + 1, climb.touch)) && (kept == null || kept.catches(path, climb)) && (guide == null || guided(PlanOrders.ladder(climb.ladder)))
                && climb.touch <= target && PlanTicks.has(later(climb.ladder, climb.height), target - climb.touch) && !known.test(climb)
                && (late == null || !late.test(climb)) && arrives(climb);
    }

    private PlanClimbs.Ends ends() {
        ends = alive == null ? climbs.fresh(ends, remaining, until) : alive.ends();
        return ends;
    }

    private PlanClimbs.Ends endsBeyond() {
        endsBeyond = climbs.fresh(endsBeyond, beyond, until);
        return endsBeyond;
    }

    @Override
    public long[] later(int ladder, int height) {
        long key = PlanClimbs.key(ladder, height);
        PlanKeyed<long[]> asked = plunging ? arrivalsBeyond : arrivals;
        long[] ticks = asked.get(key);
        if (ticks == null) {
            long[] found = climbs.arrivals(plunging ? endsBeyond() : ends(), ladder, height);
            ticks = found == null ? PlanTicks.none() : found;
            asked.put(key, ticks);
        }
        return ticks;
    }

    @Override
    public boolean had(PlanReach.Leg leg, PlanReach.Climb climb) {
        if (!HAD || mostAlike != Integer.MAX_VALUE || map.held != null && path.isEmpty() && leg.climb == null) {
            return false;
        }
        if (!expects(climb)) {
            return true;
        }
        path.add(new Landing(leg.into(climb), PlanMap.NONE, climb.touch, null, 0.0));
        boolean had = grabbed.has(PlanDeadEnds.whole(path));
        path.remove(path.size() - 1);
        touched += had ? 1 : 0;
        return had;
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        if (map.held != null && path.isEmpty() && leg.climb == null) {
            return true;
        }
        if (over() || !expects(climb)) {
            return false;
        }
        boolean again = trunks != null && shutAt == path.size() && shutLeg != null && shutLeg.leave == leg.leave && shutLeg.exit == leg.exit && Double.compare(shutLeg.roof, leg.roof) == 0 && shutLeg.grab.ladder == climb.ladder && shutLeg.grab.enter == climb.enter;
        if (again && climb.touch - climb.enter >= 2) {
            refused++;
            return false;
        }
        if (rare && !PlanMovesRare.uses(map, climb) && !PlanMovesRare.uses(map, leg) && !PlanMovesRare.uses(map, path)) {
            return false;
        }
        touched++;
        int before = path.isEmpty() ? 0 : path.get(path.size() - 1).tick;
        path.add(new Landing(leg.into(climb), PlanMap.NONE, climb.touch, cells, 0.0));
        List<Integer> like = mostAlike == Integer.MAX_VALUE ? null : PlanSpread.alike(path);
        if (like != null && byEntry) {
            like.add(leg.leave);
            like.add(climb.enter);
        }
        if (like != null && alike.merge(like, 1, Integer::sum) > mostAlike) {
            refused++;
            cut = true;
            path.remove(path.size() - 1);
            return false;
        }
        if (deadEnds.covers(path, before, climb.touch)) {
            refused++;
        } else if (trunks != null && trunks.refuses(path, () -> whole.apply(new PlanDraft(path, climb.touch, cells)))) {
            refused++;
            shutLeg = leg.into(climb);
            shutAt = path.size() - 1;
        } else if (grabbed.add(PlanDeadEnds.whole(path))) {
            PlanDraft draft = new PlanDraft(path, climb.touch, cells);
            draft.room = cells.count();
            straight = climbs.fresh(straight, direct, until);
            draft.climbsAgain = !climbs.arrives(straight, climb, target);
            grabs.add(draft);
        }
        path.remove(path.size() - 1);
        return false;
    }

    @Override
    public boolean keepsLanded() {
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        PlanCells kept = guide != null && !guide.allows(path.size(), surface) ? null : useful(surface, tick, cells);
        if (kept == null) {
            return;
        }
        for (Landing o : found) {
            if (o.surface == surface && o.tick == tick && o.bounce == bounce && o.leg.same(leg) && leavesTheWaterAlike(o.leg, leg)) {
                o.cells.add(kept);
                reach.back(kept);
                return;
            }
        }
        found.add(new Landing(leg, surface, tick, kept, bounce));
    }

    private boolean leavesTheWaterAlike(PlanReach.Leg a, PlanReach.Leg b) {
        return a.climb == null || !map.ladders[a.climb.ladder].wet() || a.climb.release == b.climb.release;
    }
}
