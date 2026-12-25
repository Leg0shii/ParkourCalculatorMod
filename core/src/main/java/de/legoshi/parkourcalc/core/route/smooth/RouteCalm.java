package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class RouteCalm implements RouteSmoother {

    static double p(String name, double usual) {
        return Double.parseDouble(System.getProperty("rc." + name, "" + usual));
    }

    static final boolean TRACE = Boolean.getBoolean("rc.trace");
    private static final int STILL = PlanCalmModel.STILL;
    private static final double[] LIKED = {0.0, 0.0, 0.0, 0.9, 0.9, 1.2, 1.2, 1.2, 0.9};
    private static final int[] MIRRORED = {0, 2, 1, 4, 3, 5, 7, 6, 8};
    private static final double CLOSE = 1.0e-3;
    private static final double HOPELESS = 1.0e-2;
    private static final double LANDED = 1.0e-4;
    private static final int LANDS = 6;
    private static final double PIN = p("pin", 50.0);
    private static final double STILLED = p("stilled", 0.01);
    private static final int CELL_TURNS = 8;
    private static final double HEAT = p("heat", 2.0);
    private static final double WARM = p("warm", 0.4);
    private static final double COOL = p("cool", 0.02);
    private static final double FIRST_PRICE = p("price", 300.0);
    private static final double LAST_PRICE = p("last", 3.0e4);
    private static final int ROUGH = (int) p("rough", 5);
    private static final double RUN = p("run", 0.4);
    private static final double CORNERS = p("corners", 0.08);
    private static final double LADDERS = p("ladders", 0.05);
    private static final int KEPT = 6;
    private static final double FLICKS = p("flicks", 0.06);
    private static final int LOOKS = 200;
    private static final int WAYS = (int) p("ways", 24);
    private static final double SURVEY = p("survey", 0.1);

    private Task task;
    private Better better;
    private FastPlayer origin;
    private int n;
    private final Random random = new Random(5L);
    private final List<Way> landed = new ArrayList<Way>();
    private double best;
    private long drafts;
    private long taken;
    private double lastLanded;
    private boolean ladders;

    private final class Way {
        double[] yaw;
        int[] set;
        double style;
        double missed;
        double[][] place;
        Course course;

        double worth(double price) {
            return style + price * missed;
        }

        Way copy() {
            Way out = new Way();
            out.yaw = yaw.clone();
            out.set = set.clone();
            out.course = course;
            return out;
        }
    }

    private final class Course {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] trace;
        final PlanCalmModel model;
        final ThrustStep step;
        final PlanCalmModel.Path path;
        final PlanCalmModel.Path next;
        final RouteCells cells;
        final double[][] place;
        final Way given;

        Course(FastPlayer[] trace, int[] keys, float[] yaws, boolean guessed) {
            this.keys = keys;
            this.yaws = yaws;
            this.trace = trace;
            model = new PlanCalmModel(task.world, task.worlds, trace, keys, yaws, task.rect, null, guessed);
            model.viaTick = task.viaTick;
            model.via = task.via;
            model.measured = true;
            step = new ThrustStep(model, origin.yaw, origin.turnRate);
            step.looks = task.looks == null ? null : task;
            path = model.new Path();
            next = model.new Path();
            cells = new RouteCells(model);
            place = new double[2][n + 1];
            for (int t = 0; t <= n; t++) {
                place[0][t] = trace[t].posX;
                place[1][t] = trace[t].posZ;
            }
            given = new Way();
            given.course = this;
            given.yaw = new double[n];
            given.set = new int[n];
            double before = origin.yaw;
            for (int t = 0; t < n; t++) {
                before += PlanCalm.wrap(yaws[t] - before);
                given.yaw[t] = before;
                given.set[t] = PlanCalmModel.setOf(keys[t]);
            }
            if (model.gap.isEmpty()) {
                model.freeze(place);
                judge(given);
            }
        }

        void judge(Way way) {
            model.run(way.yaw, way.set, path);
            rate(way, path);
        }

        void rate(Way way, PlanCalmModel.Path at) {
            way.missed = at.missed;
            way.place = new double[][]{at.place[0].clone(), at.place[1].clone()};
            int[] pressed = new int[n];
            for (int t = 0; t < n; t++) {
                pressed[t] = model.keysOf(t, way.set[t]);
            }
            way.style = RouteStyle.whole(origin.yaw, origin.turnRate, way.yaw, pressed, way.place);
            for (int t = 0; t < n && task.looks != null; t++) {
                way.style += ThrustStep.ASTRAY * ThrustStep.square(task.astray(t, way.yaw[t]));
            }
        }

        Way ladder(Way from) {
            CalmLadder ladder = CalmLadder.next(task, trace, keys, yaws, from.place, random);
            if (ladder == null) {
                return null;
            }
            Course other = new Course(ladder.trace, ladder.keys, yaws, true);
            if (!other.model.gap.isEmpty()) {
                return null;
            }
            Way out = from.copy();
            out.course = other;
            other.refine(out, 30);
            return out;
        }

        void refine(Way way, int steps) {
            drafts++;
            step.shape(way.yaw, way.set);
            rate(way, step.refine(way.yaw, way.set, steps));
        }

        boolean land(Way way) {
            PlanCalmModel.Rows rows = model.rows();
            model.freeze(way.place);
            Way at = way.copy();
            refine(at, 20);
            if (at.missed > HOPELESS) {
                model.rows(rows);
                return false;
            }
            model.run(at.yaw, at.set, path);
            model.freeze(path.place);
            model.firm();
            model.hold(path);
            cells.remember();
            step.pin = PIN;
            boolean lands = false;
            for (int turn = 0; turn < LANDS && !lands && !task.over(); turn++) {
                refine(at, 30);
                model.run(at.yaw, at.set, path);
                if (path.missed > LANDED) {
                    if (!model.guards(path) && turn > 2) {
                        break;
                    }
                    continue;
                }
                int[] pressed = new int[n];
                float[] turned = new float[n];
                int[] leader = new int[n];
                for (int t = 0; t < n; t++) {
                    pressed[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, at.set[t]);
                    boolean still = Math.abs(at.yaw[t] - before(at, t)) < STILLED;
                    leader[t] = !still ? t : t == 0 ? -1 : leader[t - 1];
                    turned[t] = still ? t == 0 ? origin.yaw : turned[t - 1] : (float) at.yaw[t];
                }
                FastPlayer[] played = rounded(at, pressed, turned, leader);
                lands = lands(played, turned);
                if (lands) {
                    offer(pressed, turned, at);
                } else {
                    model.guards(path);
                    model.tighten(played, path);
                }
            }
            step.pin = 0.0;
            model.forget();
            model.rows(rows);
            return lands;
        }

        private boolean lands(FastPlayer[] played, float[] turned) {
            return task.goal.reached(played[n]) && model.breaks(played) == 0 && model.passesVia(played) && task.holds(played, turned);
        }

        private FastPlayer[] rounded(Way at, int[] pressed, float[] turned, int[] leader) {
            int[] moved = new int[n];
            FastPlayer[] played = null;
            for (int turn = 0; turn < CELL_TURNS; turn++) {
                model.known(turned, 0, 0);
                model.run(at.yaw, at.set, next);
                int changes = cells.fix(turned, played, next, moved, leader);
                if (played != null && changes == 0) {
                    break;
                }
                played = play(pressed, turned);
                if (lands(played, turned)) {
                    break;
                }
            }
            model.known(null, 0, 0);
            return played;
        }
    }

    private Way anneal(Way from, double first, long nanos, boolean whole) {
        long began = task.spentNanos();
        from.course.model.freeze(from.place);
        Way now = from.copy();
        now.course.refine(now, 20);
        Way least = now;
        Way safe = now.missed < CLOSE ? now : null;
        int rounds = 0;
        int switched = 0;
        while (!task.over()) {
            double done = (task.spentNanos() - began) / (double) nanos;
            if (done >= 1.0) {
                break;
            }
            Course course = now.course;
            double heat = first * Math.pow(COOL, done);
            double price = FIRST_PRICE * Math.pow(LAST_PRICE / FIRST_PRICE, done);
            double bar = now.worth(price) - heat * Math.log(1.0 - random.nextDouble());
            PlanCalmModel.Rows rows = null;
            Way way = now.copy();
            double dice = random.nextDouble();
            if (ladders && whole && dice < LADDERS) {
                way = course.ladder(now);
                if (way == null) {
                    continue;
                }
            } else if (dice > 1.0 - CORNERS) {
                double[][] across = PlanCalmCorner.across(course.model, now.place, random);
                if (across == null) {
                    continue;
                }
                rows = course.model.rows();
                course.model.freeze(across);
                if (course.model.same(rows)) {
                    course.model.rows(rows);
                    continue;
                }
                course.refine(way, 20);
            } else {
                change(way);
                aim(way);
                course.refine(way, ROUGH);
            }
            if (way.worth(price) < bar) {
                switched += way.course != course ? 1 : 0;
                now = way;
                taken++;
                least = now.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? now : least;
                safe = now.missed < CLOSE && (safe == null || now.style < safe.style) ? now : safe;
            } else if (rows != null) {
                course.model.rows(rows);
            }
            if (++rounds % 50 == 0 && now.missed < CLOSE) {
                now.course.model.freeze(now.place);
                now.course.judge(now);
            }
        }
        if (!whole) {
            return least;
        }
        lastLanded = -1.0;
        boolean lands = least.course.land(least);
        if (!lands && safe != null && safe != least) {
            lands = safe.course.land(safe);
        }
        say(String.format("anneal from %.2f heat %.2f rounds %d switched %d least %.2f missed %.1e lands %b %.2f best %.2f drafts %d taken %d", from.style, first, rounds, switched, least.style, least.missed, lands, lastLanded, best, drafts, taken));
        return least;
    }

    private void say(String line) {
        if (TRACE) {
            System.out.printf("%6.2f %s%n", task.spentNanos() / 1.0e9, line);
        }
    }

    @Override
    public void smooth(Task task, Better better) {
        Course course = begin(task, better, task.ticks());
        if (n == 0 || !course.model.gap.isEmpty()) {
            return;
        }
        ladders = CalmLadder.covers(course.trace);
        long run = (long) (RUN * 1.0e9 * n / 50.0);
        if (ladders) {
            survey(climbs(course), run);
        }
        anneals(course.given, run);
    }

    void longer(Task task, double share, Better better) {
        int ticks = task.ticks();
        Course old = begin(task, better, ticks);
        List<Way> ways = new ArrayList<Way>();
        double worth = share * best;
        for (int t = 0; t < ticks; t++) {
            if (!old.trace[t].onGround || t > 0 && old.trace[t - 1].onGround) {
                continue;
            }
            FastPlayer[] trace = new FastPlayer[ticks + 2];
            int[] keys = new int[ticks + 1];
            float[] yaws = new float[ticks + 1];
            for (int i = 0; i <= ticks + 1; i++) {
                trace[i] = old.trace[i <= t ? i : i - 1];
                if (i <= ticks) {
                    keys[i] = old.keys[i <= t ? i : i - 1] & ~(i == t ? FastMovement.JUMP : 0);
                    yaws[i] = old.yaws[i <= t ? i : i - 1];
                }
            }
            this.task = task.with(keys, yaws);
            n = ticks + 1;
            Course course = new Course(trace, keys, yaws, true);
            if (course.model.gap.isEmpty()) {
                ways.add(course.given);
            }
        }
        best = worth;
        if (!ways.isEmpty()) {
            long run = (long) (RUN * 1.0e9 * n / 50.0);
            survey(ways, run);
            anneals(ways.get(0), run);
        }
    }

    private Course begin(Task task, Better better, int ticks) {
        this.task = task;
        this.better = better;
        origin = task.origin();
        n = ticks;
        best = task.worth(task.keys(), task.yaws());
        return new Course(play(task.keys(), task.yaws()), task.keys(), task.yaws(), false);
    }

    private void anneals(Way given, long run) {
        for (int turn = 0; !task.over(); turn++) {
            boolean fresh = landed.isEmpty() || turn % 4 == 3;
            anneal(fresh ? given : landed.get(turn % 2 == 0 ? 0 : random.nextInt(landed.size())), fresh ? HEAT : WARM * Math.pow(4.0, random.nextDouble()), run, true);
        }
    }

    private List<Way> climbs(Course course) {
        List<Way> ways = new ArrayList<Way>();
        Set<String> known = new HashSet<String>();
        ways.add(course.given);
        for (int look = 0; look < LOOKS && ways.size() < WAYS && !task.over(); look++) {
            Way from = ways.get(random.nextInt(ways.size()));
            CalmLadder ladder = CalmLadder.next(task, from.course.trace, from.course.keys, from.course.yaws, from.course.place, random);
            if (ladder != null && known.add(ladder.way())) {
                Course other = new Course(ladder.trace, ladder.keys, from.course.yaws, true);
                if (other.model.gap.isEmpty()) {
                    ways.add(other.given);
                }
            }
        }
        return ways;
    }

    private void survey(List<Way> ways, long run) {
        for (double share = SURVEY; !task.over(); share *= 2.5) {
            for (int k = 0; k < ways.size(); k++) {
                ways.set(k, anneal(ways.get(k), HEAT, (long) (share * run), false));
            }
            ways.sort((a, b) -> Double.compare(a.worth(LAST_PRICE), b.worth(LAST_PRICE)));
            StringBuilder line = new StringBuilder("survey");
            for (Way way : ways) {
                line.append(String.format(" %.1f/%.0e", way.style, way.missed));
            }
            say(line.toString());
            if (ways.size() <= 3) {
                break;
            }
            ways.subList((ways.size() + 2) / 3, ways.size()).clear();
        }
        for (Way way : ways) {
            anneal(way, HEAT, run, true);
        }
    }

    private void offer(int[] keys, float[] yaws, Way at) {
        double now = task.worth(keys, yaws);
        at.style = now;
        lastLanded = now;
        int spot = 0;
        while (spot < landed.size() && landed.get(spot).style <= now) {
            spot++;
        }
        landed.add(spot, at);
        if (landed.size() > KEPT) {
            landed.remove(KEPT);
        }
        if (now < best && task.lands(keys, yaws) && better.take(keys, yaws)) {
            best = now;
        }
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(task.worldAt(0));
        FastPlayer[] out = new FastPlayer[n + 1];
        out[0] = p.copy();
        for (int t = 0; t < n; t++) {
            p.yaw = yaws[t];
            movement.world(task.worldAt(t));
            movement.tick(p, keys[t]);
            out[t + 1] = p.copy();
        }
        return out;
    }

    private double before(Way way, int t) {
        return t == 0 ? origin.yaw : way.yaw[t - 1];
    }

    private int turnAt(Way way) {
        double sum = 0.0;
        int out = 0;
        double was = 0.0;
        for (int t = 0; t < n; t++) {
            double d = PlanCalm.wrap(way.yaw[t] - before(way, t));
            double weight = 0.05 + Math.min(2.0, 0.05 * Math.abs(d) + 0.1 * Math.abs(d - was)) + (t > 0 && way.set[t] != way.set[t - 1] ? 0.3 : 0.0);
            was = d;
            sum += weight;
            if (random.nextDouble() * sum < weight) {
                out = t;
            }
        }
        return out;
    }

    private int edge(Way way) {
        int count = 0;
        int out = random.nextInt(n);
        for (int t = 1; t < n; t++) {
            if (way.set[t] != way.set[t - 1] && random.nextInt(++count) == 0) {
                out = t;
            }
        }
        return out;
    }

    private int size(int most) {
        return 1 + (int) (random.nextDouble() * random.nextDouble() * most);
    }

    private void change(Way way) {
        if (random.nextDouble() < FLICKS && flick(way)) {
            return;
        }
        double dice = random.nextDouble();
        if (dice < 0.1 && mix(way)) {
            return;
        }
        if (dice < 0.4) {
            int size = 1 + size(n);
            int first = Math.max(0, turnAt(way) - random.nextInt(size));
            straighten(way, first, Math.min(n, first + size));
        } else if (dice < 0.52) {
            steady(way);
        } else if (dice < 0.6) {
            int at = turnAt(way);
            for (int t = Math.max(0, at - random.nextInt(5)); t < Math.min(n, at + 1 + random.nextInt(5)); t++) {
                press(way, t, MIRRORED[way.set[t]]);
            }
        } else {
            for (int moves = 1 + random.nextInt(2); moves > 0; moves--) {
                keys(way);
            }
        }
    }

    private void aim(Way way) {
        for (int t = 0; t < n && task.looks != null; t++) {
            if (task.astray(t, way.yaw[t]) == 0.0) {
                continue;
            }
            double push = way.yaw[t] + PlanCalmModel.SIDE[way.set[t]];
            double off = Double.MAX_VALUE;
            for (int set = 0; set <= STILL; set++) {
                double yaw = set == STILL ? way.yaw[t] : push - PlanCalmModel.SIDE[set];
                double lost = task.astray(t, yaw);
                if (way.set[t] == STILL == (set == STILL) && Math.abs(lost) + LIKED[set] < off) {
                    off = Math.abs(lost) + LIKED[set];
                    way.yaw[t] = yaw - lost;
                    way.set[t] = set;
                }
            }
        }
    }

    private boolean flick(Way way) {
        int found = 0;
        int at = -1;
        for (int t = 0; t < n; t++) {
            if (way.course.model.jumps[t] && random.nextInt(++found) == 0) {
                at = t;
            }
        }
        if (at < 0) {
            return false;
        }
        press(way, at, (Math.min(2, way.set[at]) + 1 + random.nextInt(2)) % 3);
        return true;
    }

    private void press(Way way, int t, int set) {
        way.yaw[t] += PlanCalmModel.SIDE[way.set[t]] - PlanCalmModel.SIDE[set];
        way.set[t] = set;
    }

    private void keys(Way way) {
        double dice = random.nextDouble();
        int first;
        int until;
        int set = random.nextInt(4) > 0 ? random.nextInt(3) : random.nextInt(PlanCalmModel.SETS.length);
        double push = 0.0;
        if (dice < 0.15) {
            first = random.nextInt(n);
            until = first + 1;
            int held = way.set[first];
            while (first > 0 && way.set[first - 1] == held) {
                first--;
            }
            while (until < n && way.set[until] == held) {
                until++;
            }
        } else if (dice < 0.45) {
            int at = edge(way);
            int size = size(5);
            boolean back = random.nextBoolean();
            first = back ? Math.max(0, at - size) : at;
            until = back ? at : Math.min(n, at + size);
            set = way.set[back ? at : Math.max(0, at - 1)];
        } else if (dice < 0.8) {
            int at = turnAt(way);
            int size = size(10);
            first = random.nextBoolean() ? at : Math.max(0, at - size);
            until = first == at ? Math.min(n, at + size) : at;
        } else {
            first = random.nextInt(n);
            until = Math.min(n, first + size(n));
            push = random.nextInt(3) == 0 ? random.nextGaussian() * 30.0 : 0.0;
        }
        for (int t = first; t < until; t++) {
            press(way, t, set);
            way.yaw[t] += push;
        }
    }

    private void steady(Way way) {
        int size = 1 + size(24);
        int first = random.nextInt(3) == 0 ? random.nextInt(n) : Math.max(0, turnAt(way) - random.nextInt(size));
        int until = Math.min(n, first + size);
        int set = random.nextInt(4) - 1;
        double from = before(way, first);
        double to = until < n ? way.yaw[until] : from;
        int split = random.nextInt(3) > 0 ? until : first + random.nextInt(until - first + 1);
        for (int t = first; t < until; t++) {
            if (way.set[t] != STILL) {
                way.set[t] = set < 0 ? way.set[t] : set;
                way.yaw[t] = t < split ? from : to;
            }
        }
    }

    private void straighten(Way way, int first, int until) {
        double from = before(way, first);
        double over = until < n ? PlanCalm.wrap(way.yaw[until] - from) / (until - first + 1) : 0.0;
        for (int t = first; t < until; t++) {
            if (way.set[t] == STILL) {
                continue;
            }
            double push = way.yaw[t] + PlanCalmModel.SIDE[way.set[t]];
            double yaw = from + over * (t - first + 1);
            int least = 0;
            double off = Double.MAX_VALUE;
            for (int set = 0; set < STILL; set++) {
                double now = Math.abs(PlanCalm.wrap(push - PlanCalmModel.SIDE[set] - yaw)) + LIKED[set];
                if (now < off) {
                    off = now;
                    least = set;
                }
            }
            way.yaw[t] = push - PlanCalmModel.SIDE[least];
            way.set[t] = least;
        }
    }

    private boolean mix(Way way) {
        if (landed.size() < 2) {
            return false;
        }
        Way other = landed.get(random.nextInt(landed.size()));
        int first = random.nextInt(n);
        int until = Math.min(n, first + 2 + random.nextInt(Math.max(1, n / 2)));
        boolean differs = false;
        for (int t = first; t < until; t++) {
            differs |= way.set[t] != other.set[t] || Math.abs(PlanCalm.wrap(way.yaw[t] - other.yaw[t])) > 1.0;
            way.set[t] = other.set[t];
            way.yaw[t] = other.yaw[t];
        }
        return differs;
    }
}
