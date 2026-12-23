package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.List;

final class RouteJointCatch {

    static final class Way {
        final RouteJointScript.Step[] steps;
        final double[][] path;
        final double[][] thrust;
        int enters;
        int first;
        int last;
        int held;
        double top;

        Way(RouteJointScript.Step[] steps, double[][] path, double[][] thrust) {
            this.steps = steps;
            this.path = path;
            this.thrust = thrust;
        }
    }

    private static final int SOONER = 3;
    private static final int LATER = 3;
    private static final int FALLS = 2;
    private static final int HOLDS = 5;
    private static final int MORE_HOLDS = 2;
    private static final int COASTS = 5;
    private static final double SAME = 1.0e-7;
    private static final double LOWEST = 8.0;

    private final FastWorld world;
    private final RouteJointScript.Step[] like;
    private final double[][] path;
    private final double[][] thrust;
    private final double height;
    private final List<Way> out = new ArrayList<Way>();
    private int entry = -1;
    private int hit = -1;
    private int wall = -1;
    private final List<RouteJointScript.Step> walls = new ArrayList<RouteJointScript.Step>();
    private int coasts;
    private final double startFall;

    private RouteJointCatch(FastWorld world, RouteJointScript.Step[] like, double[][] path, double[][] thrust, double startFall) {
        this.world = world;
        this.like = like;
        this.path = path;
        this.thrust = thrust;
        this.startFall = startFall;
        height = like.length == 0 ? 0.0 : like[like.length - 1].to;
    }

    static List<Way> others(FastWorld world, RouteJointScript.Step[] like, double[][] path, double[][] thrust, double startFall, int longest) {
        RouteJointCatch c = new RouteJointCatch(world, like, path, thrust, startFall);
        if (like.length > 2 && like[like.length - 1].stands && !like[like.length - 1].bounces && c.reads()) {
            c.fill(longest);
            if (like[0].jump) {
                for (double roof : RouteJointHop.roofs(world, like[0].from, path)) {
                    c.roofed(roof - MovementRules.HEIGHT, longest);
                }
            }
        }
        return c.front();
    }

    private List<Way> front() {
        List<Way> best = new ArrayList<Way>();
        for (int i = 0; i < out.size(); i++) {
            Way a = out.get(i);
            boolean beaten = false;
            for (int j = 0; j < out.size() && !beaten; j++) {
                Way b = out.get(j);
                beaten = j != i && a.steps.length == b.steps.length && b.top == a.top && b.enters == a.enters && b.first >= a.first && b.last <= a.last && b.held <= a.held
                        && (j < i || b.first > a.first || b.last < a.last || b.held < a.held);
            }
            if (!beaten) {
                best.add(a);
            }
        }
        best.sort((a, b) -> a.steps.length - b.steps.length);
        return best;
    }

    static List<Way> holds(RouteJointScript.Step[] like, double[][] path, double[][] thrust) {
        List<Way> out = new ArrayList<Way>();
        for (int a = 0; a < like.length; a++) {
            if (!floats(like, a) || a > 0 && floats(like, a - 1)) {
                continue;
            }
            int b = a;
            while (floats(like, b + 1)) {
                b++;
            }
            boolean caught = b + 1 < like.length && like[b + 1].sneaks;
            for (int more = a - b - (caught ? 1 : 0); more <= MORE_HOLDS; more++) {
                if (more == 0) {
                    continue;
                }
                int n = like.length + more;
                RouteJointScript.Step[] steps = new RouteJointScript.Step[n];
                double[][] places = new double[n + 1][];
                double[][] pushes = new double[n][];
                for (int t = 0; t <= n; t++) {
                    int k = t < a ? t : Math.max(t - more, a);
                    places[t] = path[k];
                    if (t == n) {
                        continue;
                    }
                    pushes[t] = thrust[k];
                    steps[t] = like[k];
                    if (t == a && k != a || t > a && k == a) {
                        steps[t] = like[k].copy();
                        steps[t].radius = t == a ? like[a].radius : RouteJointScript.SNEAK_PART * MovementRules.AIR_PUSH;
                    }
                }
                out.add(new Way(steps, places, pushes));
            }
        }
        return out;
    }

    private static boolean floats(RouteJointScript.Step[] steps, int t) {
        return t < steps.length && steps[t].sneaks && !steps[t].climbs;
    }

    static Way bare(RouteJointScript.Step[] like, double[][] path, double[][] thrust) {
        RouteJointScript.Step[] steps = like.clone();
        boolean any = false;
        for (int t = 0; t < like.length; t++) {
            RouteJointScript.Step s = like[t];
            if (s.wet || s.ladder || s.climbs || s.slips || s.rises || s.grounded && !s.jump) {
                return null;
            }
            boolean slowed = t > 1 && !s.grounded && (like[t - 2].stopX || like[t - 2].stopZ);
            if (!s.stopX && !s.stopZ && !slowed) {
                continue;
            }
            any |= s.stopX || s.stopZ;
            RouteJointScript.Step out = loose(s);
            out.grounded = s.grounded;
            out.jump = s.jump;
            out.stands = s.stands;
            out.bumps = s.bumps;
            out.bounces = s.bounces;
            out.slime = s.slime;
            if (s.grounded) {
                out.radius = s.radius;
            }
            steps[t] = out;
        }
        return any ? new Way(steps, path, thrust) : null;
    }

    private boolean reads() {
        for (int t = 0; t < like.length; t++) {
            RouteJointScript.Step s = like[t];
            if (s.ladder) {
                entry = entry < 0 ? t : entry;
                if (s.cell[0] != like[entry].cell[0] || s.cell[2] != like[entry].cell[2]) {
                    return false;
                }
            }
            if (s.climbs) {
                hit = hit < 0 ? t : hit;
                walls.add(s);
                wall = wall < 0 ? t : wall;
                coasts = Math.max(COASTS, like.length - t + 1);
            }
        }
        return (entry > 0 || entry == 0 && !Double.isNaN(startFall)) && wall >= 0 && hit >= entry - 1;
    }

    private double fall(int t) {
        if (t == 0) {
            return startFall;
        }
        double moved = like[t - 1].to - like[t - 1].from;
        if (like[t - 1].bumps || like[t - 1].stands || like[t - 1].climbs) {
            return Double.NaN;
        }
        return (moved - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    }

    private boolean ladder(double y) {
        return world.at((int) like[entry].cell[0], RouteJointScript.floor(y), (int) like[entry].cell[2]).has(BlockKind.LADDER);
    }

    private void fill(int longest) {
        for (int e = Math.max(entry == 0 ? 0 : 1, entry - SOONER); e <= entry + LATER; e++) {
            List<RouteJointScript.Step> steps = new ArrayList<RouteJointScript.Step>();
            int same = Math.min(e, entry);
            for (int t = 0; t < same; t++) {
                steps.add(like[t].grounded || like[t].bumps || like[t].wet || !like[t].stopX && !like[t].stopZ ? like[t] : loose(like[t]));
            }
            double vy = fall(same);
            double y = like[same].from;
            if (Double.isNaN(vy) || like[same].grounded) {
                continue;
            }
            for (int t = same; t < e; t++) {
                RouteJointScript.Step s = step(steps, y, vy, false);
                steps.add(s);
                y = s.to;
                vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            }
            if (ladder(y)) {
                arrive(steps, e, y, vy, 0, 0, 0, longest);
            }
            if (e > 0 && ladder(y + vy)) {
                hang(steps, e, y, vy, false, true, longest);
            }
        }
    }

    private void roofed(double top, int longest) {
        List<RouteJointScript.Step> steps = new ArrayList<RouteJointScript.Step>();
        double y = like[0].from;
        double vy = (double) 0.42F;
        boolean hits = false;
        for (int t = 0; t <= entry + LATER && steps.size() < longest; t++) {
            if (hits && ladder(y)) {
                arrive(steps, t, y, vy, 0, 0, 0, longest);
            }
            if (hits && ladder(y + vy)) {
                hang(steps, t, y, vy, false, true, longest);
            }
            RouteJointScript.Step s = t == 0 ? loose(like[0]) : step(steps, y, vy, false);
            if (t == 0) {
                s.grounded = true;
                s.jump = true;
                s.radius = like[0].radius;
                s.to = y + vy;
            }
            s.bumps = vy > 0.0 && y + vy > top;
            hits |= s.bumps;
            s.to = s.bumps ? top : s.to;
            s.floor = s.to;
            steps.add(s);
            vy = ((s.bumps ? 0.0 : vy) - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            y = s.to;
            if (y < height - LOWEST) {
                return;
            }
        }
    }

    private RouteJointScript.Step step(List<RouteJointScript.Step> before, double y, double vy, boolean on) {
        int t = before.size();
        RouteJointScript.Step last = t == 0 ? null : before.get(t - 1);
        RouteJointScript.Step s = new RouteJointScript.Step();
        s.tick = like[Math.min(t, like.length - 1)].tick;
        s.from = y;
        s.to = y + vy;
        s.floor = s.to;
        s.drag = like[wall].drag;
        s.carry = like[wall].drag;
        s.ladder = on;
        boolean slow = last == null || last.sneaks || last.soft || t > 1 && (before.get(t - 2).stopX || before.get(t - 2).stopZ);
        s.radius = slow ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
        if (on) {
            s.cell = like[entry].cell;
        }
        return s;
    }

    private static RouteJointScript.Step loose(RouteJointScript.Step s) {
        RouteJointScript.Step out = new RouteJointScript.Step();
        out.tick = s.tick;
        out.from = s.from;
        out.to = s.to;
        out.floor = s.floor;
        out.drag = s.drag;
        out.carry = s.carry;
        out.radius = Math.max(s.radius, MovementRules.SPRINT_AIR_PUSH);
        return out;
    }

    private void arrive(List<RouteJointScript.Step> steps, int e, double y, double vy, int fell, int held, int slid, int longest) {
        if (steps.size() + 2 > longest || !ladder(y)) {
            return;
        }
        double down = Math.max(vy, -MovementRules.LADDER_FALL);
        hang(steps, e, y, down, false, false, longest);
        if (down < 0.0) {
            hang(steps, e, y, 0.0, true, false, longest);
        }
        if (held == 0 && (down >= 0.0 || fell < FALLS) || held > 0 && slid == 0) {
            RouteJointScript.Step s = step(steps, y, down, true);
            steps.add(s);
            arrive(steps, e, s.to, (down - MovementRules.GRAVITY) * MovementRules.FALL_DRAG, fell + (down < 0.0 ? 1 : 0), held, held > 0 ? 1 : 0, longest);
            steps.remove(steps.size() - 1);
        }
        if (down < 0.0 && held < HOLDS) {
            RouteJointScript.Step s = step(steps, y, 0.0, true);
            s.sneaks = true;
            s.radius *= RouteJointScript.SNEAK_PART;
            steps.add(s);
            arrive(steps, e, y, -MovementRules.GRAVITY * MovementRules.FALL_DRAG, fell, held + 1, slid, longest);
            steps.remove(steps.size() - 1);
        }
    }

    private void hang(List<RouteJointScript.Step> steps, int e, double y, double vy, boolean sneaks, boolean air, int longest) {
        int size = steps.size();
        double at = y;
        double go = vy;
        for (int hits = 1; steps.size() + 2 <= longest; hits++) {
            if (!ladder(at) && !(air && hits == 1) || !ladder(at + go)) {
                break;
            }
            RouteJointScript.Step s = step(steps, at, go, !(air && hits == 1));
            if (hits == 1 && sneaks) {
                s.sneaks = true;
                s.radius *= RouteJointScript.SNEAK_PART;
            }
            RouteJointScript.Step w = walls.get(Math.min(hits, walls.size()) - 1);
            s.climbs = true;
            s.cellAfter = w.cellAfter;
            s.stopX = w.stopX;
            s.stopZ = w.stopZ;
            s.signX = w.signX;
            s.signZ = w.signZ;
            s.wallX = w.wallX;
            s.wallZ = w.wallZ;
            steps.add(s);
            at = s.to;
            go = (MovementRules.LADDER_CLIMB - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (coast(steps, e, at, go, longest) || at > height + 1.0) {
                break;
            }
            int had = steps.size();
            RouteJointScript.Step gap = step(steps, at, go, ladder(at));
            steps.add(gap);
            double falls = (go - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (gap.ladder && ladder(gap.to) && steps.size() + 2 <= longest && ladder(gap.to + falls)) {
                RouteJointScript.Step again = step(steps, gap.to, falls, true);
                again.climbs = true;
                again.cellAfter = w.cellAfter;
                again.stopX = w.stopX;
                again.stopZ = w.stopZ;
                again.signX = w.signX;
                again.signZ = w.signZ;
                again.wallX = w.wallX;
                again.wallZ = w.wallZ;
                steps.add(again);
                coast(steps, e, again.to, go, longest);
            }
            while (steps.size() > had) {
                steps.remove(steps.size() - 1);
            }
        }
        while (steps.size() > size) {
            steps.remove(steps.size() - 1);
        }
    }

    private boolean coast(List<RouteJointScript.Step> steps, int e, double y, double vy, int longest) {
        int size = steps.size();
        boolean lands = false;
        for (int i = 0; i < coasts && !lands && steps.size() < longest; i++) {
            boolean on = ladder(y);
            double go = on ? Math.max(vy, -MovementRules.LADDER_FALL) : vy;
            lands = go < 0.0 && y >= height - SAME && y + go <= height;
            if (!lands && y + go < height && go < 0.0) {
                break;
            }
            RouteJointScript.Step s = step(steps, y, go, on);
            if (lands) {
                s.to = height;
                s.floor = height;
                s.stands = true;
            }
            steps.add(s);
            y = s.to;
            vy = (go - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
        }
        if (lands) {
            keep(steps, e);
        }
        while (steps.size() > size) {
            steps.remove(steps.size() - 1);
        }
        return lands;
    }

    private void keep(List<RouteJointScript.Step> steps, int e) {
        int n = steps.size();
        int m = like.length;
        double[][] at = new double[n + 1][];
        double[][] push = new double[n][];
        for (int t = 0; t <= n; t++) {
            double from = t < e || e >= n ? (double) t * entry / Math.max(1, Math.min(e, n)) : entry + (double) (t - e) * (m - entry) / (n - e);
            int low = Math.min(m - 1, (int) from);
            double part = from - low;
            at[t] = new double[]{path[low][0] + part * (path[low + 1][0] - path[low][0]), path[low][1] + part * (path[low + 1][1] - path[low][1])};
            if (t < n) {
                push[t] = thrust[Math.min(m - 1, low)].clone();
            }
        }
        Way way = new Way(steps.toArray(new RouteJointScript.Step[0]), at, push);
        way.enters = e;
        way.first = -1;
        for (int t = e; t < n; t++) {
            way.first = steps.get(t).climbs && way.first < 0 ? t : way.first;
            way.last = steps.get(t).climbs ? t : way.last;
            way.held += steps.get(t).sneaks ? 1 : 0;
        }
        for (RouteJointScript.Step s : way.steps) {
            way.top = s.bumps ? s.to : way.top;
        }
        out.add(way);
    }
}
