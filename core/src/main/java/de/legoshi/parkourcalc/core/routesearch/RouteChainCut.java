package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.ExactCut;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainCut {

    interface Door {
        boolean joins(int[] keys, float[] yaws, FastPlayer at, int onto, int[] overKeys, float[] overYaws, FastPlayer[] over);

        boolean found(int[] keys, float[] yaws);

        void arrives(int[] keys, float[] yaws);

        double left(FastPlayer at);
    }

    static final boolean ON = Boolean.getBoolean("pkc.route.cut");
    private static final int[] LESS = steps(System.getProperty("pkc.cut.less", "10,5,3,1"));
    private static final int[] SPANS = steps(System.getProperty("pkc.cut.spans", "50,72,100"));
    private static final int[] MILLIS = steps(System.getProperty("pkc.cut.millis", "5000,15000"));
    private static final double CHASE_SECONDS = 6.0;
    private static final double WIDE = Double.parseDouble(System.getProperty("pkc.cut.wide", "2"));
    private static final double CHASE_WIDE = 1.2;
    private static final int LEAST = 12;
    private static final int GAP = 30;
    private static final int CHASES = 3;
    private static final int CHASE_MOST = 45;
    private static final double UNKNOWN = 0.4;
    private static final double SECOND = 1.0e9;

    private final FastWorld world;
    private final IntFunction<FastWorld[]> later;
    private final double[] goal;
    private final BooleanSupplier stopped;
    private final Door door;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private final Map<List<Object>, String> answers = new HashMap<List<Object>, String>();
    private final List<Ask> chases = new ArrayList<Ask>();
    private final List<int[]> refused = new ArrayList<int[]>();
    private int[] keys;
    private float[] yaws;
    private FastPlayer[] states;
    private List<Integer> marks = new ArrayList<Integer>();
    private List<Ask> open = new ArrayList<Ask>();
    private int busy;
    private long nanos;
    private int asked;
    private int found;
    private int taken;

    RouteChainCut(FastWorld world, IntFunction<FastWorld[]> later, double[] goal, BooleanSupplier stopped, Door door) {
        this.world = world;
        this.later = later;
        this.goal = goal;
        this.stopped = stopped;
        this.door = door;
    }

    private static int[] steps(String text) {
        return Arrays.stream(text.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static final class Ask {
        final int from;
        final int onto;
        final int less;
        final double seconds;
        final List<Object> key;
        int[] headKeys;
        float[] headYaws;
        FastPlayer at;
        int left;
        int gain;
        double worth;
        volatile boolean lost;

        Ask(int from, int onto, int less, double seconds, List<Object> key) {
            this.from = from;
            this.onto = onto;
            this.less = less;
            this.seconds = seconds;
            this.key = key;
        }
    }

    synchronized void route(int[] keys, float[] yaws, FastPlayer[] states) {
        if (this.keys != null && keys.length >= this.keys.length || world.rules() != MovementRules.V1_8_9) {
            return;
        }
        this.keys = keys;
        this.yaws = yaws;
        this.states = states;
        chases.clear();
        refused.clear();
        marks = marks();
        for (Ask ask : running) {
            ask.lost = !holds(ask);
        }
        list();
    }

    private final List<Ask> running = new ArrayList<Ask>();

    private boolean holds(Ask ask) {
        return false;
    }

    private List<Integer> marks() {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0);
        int last = keys.length;
        for (int t = 1; t < last; t++) {
            FastPlayer p = states[t];
            if (!p.onGround || p.inWater) {
                continue;
            }
            boolean lands = !states[t - 1].onGround;
            int before = out.get(out.size() - 1);
            if (lands && t - before >= 1 && p.motionY < PlanReach.BOUNCE || t - before >= GAP) {
                out.add(t);
            }
        }
        out.add(last);
        return out;
    }

    private void list() {
        double[] left = new double[keys.length + 1];
        for (int m : marks) {
            left[m] = m == keys.length ? 0.0 : door.left(states[m]);
        }
        open = new ArrayList<Ask>();
        for (int k = 0; k < SPANS.length; k++) {
            for (int millis : MILLIS) {
                for (int less : LESS) {
                    windows(k, less, millis / 1000.0, left);
                }
            }
        }
        open.sort(Comparator.comparingDouble((Ask ask) -> -ask.worth));
    }

    private void windows(int k, int less, double seconds, double[] left) {
        int least = k == 0 ? least(less) : SPANS[k - 1] + 1;
        int reached = -1;
        for (int from : marks) {
            int onto = -1;
            for (int m : marks) {
                onto = m - from >= least && m - from <= SPANS[k] ? m : onto;
            }
            if (onto <= reached) {
                continue;
            }
            reached = onto;
            double span = onto - from;
            double spare = left[from] - left[onto];
            double waste = Double.isNaN(spare) || Double.isInfinite(spare) ? UNKNOWN * span : span - spare;
            if (waste >= less) {
                Ask ask = new Ask(from, onto, less, seconds, key(from, onto, less, seconds));
                ask.worth = less * (waste - less + 1.0) / (span * span * seconds);
                open.add(ask);
            }
        }
    }

    private static int least(int less) {
        return Math.max(LEAST, 2 * less);
    }

    private synchronized void smaller(Ask ask, int[] over) {
        int first = marks.indexOf(ask.from);
        int last = marks.indexOf(ask.onto);
        if (keys != over || ask.lost || first < 0 || last < 0) {
            return;
        }
        if (first + 1 < last) {
            begin(marks.get(first + 1), ask.onto, ask);
        }
        if (last - 1 > first) {
            begin(ask.from, marks.get(last - 1), ask);
        }
    }

    private void begin(int from, int onto, Ask by) {
        if (onto - from >= least(by.less)) {
            open.add(0, new Ask(from, onto, by.less, by.seconds, key(from, onto, by.less, by.seconds)));
        }
    }

    private List<Object> key(int from, int onto, int less, double seconds) {
        FastPlayer p = states[from];
        FastPlayer q = states[onto];
        return Arrays.<Object>asList(p.posX, p.posY, p.posZ, p.motionX, p.motionZ, q.posX, q.posY, q.posZ, onto - from, less, seconds, later.apply(from) == null ? 0 : from);
    }

    private boolean covered(Ask ask) {
        for (int[] no : refused) {
            if (no[0] <= ask.from && no[1] >= ask.onto && no[2] <= ask.less) {
                return true;
            }
        }
        return false;
    }

    private synchronized Ask take() {
        if (keys == null || stopped.getAsBoolean()) {
            return null;
        }
        Ask next = null;
        while (next == null && !chases.isEmpty()) {
            next = chases.remove(0);
        }
        while (next == null && !open.isEmpty()) {
            Ask ask = open.remove(0);
            String known = answers.get(ask.key);
            if (known != null) {
                if (ExactCut.NO.equals(known)) {
                    refused.add(new int[]{ask.from, ask.onto, ask.less});
                }
                continue;
            }
            next = covered(ask) ? null : ask;
            if (next != null) {
                answers.put(ask.key, "asked");
            }
        }
        if (next != null) {
            busy++;
            running.add(next);
        }
        return next;
    }

    synchronized boolean busy() {
        return busy > 0;
    }

    boolean slice() {
        Ask ask = take();
        if (ask == null) {
            return false;
        }
        long t0 = System.nanoTime();
        try {
            run(ask);
        } catch (CancellationException e) {
            ask.lost = true;
        } catch (Exception e) {
            note(String.format(Locale.ROOT, "%d to %d failed %s", ask.from, ask.onto, e));
        } finally {
            synchronized (this) {
                busy--;
                running.remove(ask);
                nanos += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private void run(Ask ask) throws Exception {
        int[] ownKeys;
        float[] ownYaws;
        FastPlayer[] own;
        synchronized (this) {
            ownKeys = keys;
            ownYaws = yaws;
            own = states;
            asked++;
        }
        if (ask.onto > ownKeys.length) {
            return;
        }
        List<FastPlayer> path = new ArrayList<FastPlayer>(Arrays.asList(own).subList(ask.from, ask.onto + 1));
        int start = ask.from;
        if (ask.at != null) {
            path.set(0, ask.at);
            start = ask.headKeys.length;
        }
        FastWorld[] times = later.apply(start);
        BooleanSupplier stop = () -> ask.lost || stopped.getAsBoolean();
        ExactCut cut = new ExactCut(times, times == null ? world : times[0], path, ask.less, ask.at == null ? WIDE : CHASE_WIDE, ask.at == null ? WIDE : CHASE_WIDE, stop);
        double[] box = ask.onto == ownKeys.length ? new double[]{goal[0], goal[1], goal[2], goal[3], own[ask.onto].posY} : ExactCut.landing(own[ask.onto - 1], own[ask.onto]);
        boolean hit = cut.ask(box, (long) (ask.seconds * SECOND));
        synchronized (this) {
            if (!ask.lost && ask.at == null && !hit) {
                answers.put(ask.key, cut.said);
                if (ExactCut.NO.equals(cut.said) && keys == ownKeys) {
                    refused.add(new int[]{ask.from, ask.onto, ask.less});
                }
            }
        }
        note(String.format(Locale.ROOT, "%s%d to %d (%d) %d less %s %.1f s%s", ask.at == null ? "" : "on ", ask.from, ask.onto, ask.onto - ask.from, ask.at == null ? ask.less : ask.gain, cut.said, cut.seconds, ask.lost ? " lost" : ""));
        if (!hit) {
            if (ask.at != null && !ask.lost) {
                lower(ask);
            } else if (ask.at == null && !ExactCut.NO.equals(cut.said)) {
                smaller(ask, ownKeys);
            }
            return;
        }
        synchronized (this) {
            found++;
        }
        int[] headKeys = ask.at == null ? Arrays.copyOf(ownKeys, ask.from) : ask.headKeys;
        float[] headYaws = ask.at == null ? Arrays.copyOf(ownYaws, ask.from) : ask.headYaws;
        int[] whole = Arrays.copyOf(headKeys, headKeys.length + cut.keys.length);
        float[] turns = Arrays.copyOf(headYaws, whole.length);
        System.arraycopy(cut.keys, 0, whole, headKeys.length, cut.keys.length);
        System.arraycopy(cut.yaws, 0, turns, headYaws.length, cut.yaws.length);
        FastPlayer at = cut.states[cut.states.length - 1];
        boolean joined = ask.onto == ownKeys.length ? door.found(whole, turns) : door.joins(whole, turns, at, ask.onto, ownKeys, ownYaws, own);
        note(String.format(Locale.ROOT, "   %d ticks at %d, %s", whole.length, ask.onto, joined ? "joined" : "not joined"));
        if (joined) {
            synchronized (this) {
                taken++;
            }
            return;
        }
        door.arrives(whole, turns);
        chase(whole, turns, at, ask.onto, ask.onto - whole.length, ask.at == null ? CHASES : ask.left - 1, ownKeys);
    }

    private void lower(Ask ask) {
        int next = ask.gain > 4 ? ask.gain / 2 : ask.gain - 1;
        if (next > 0) {
            add(chasing(ask.headKeys, ask.headYaws, ask.at, ask.from, ask.onto, ask.from - ask.headKeys.length, next, ask.left), null);
        }
    }

    private void chase(int[] headKeys, float[] headYaws, FastPlayer at, int from, int saved, int left, int[] over) {
        if (left <= 0 || saved <= 0) {
            return;
        }
        int onto = -1;
        synchronized (this) {
            if (keys != over) {
                return;
            }
            for (int m : marks) {
                if (m - from >= LEAST && (onto < 0 || m - from <= CHASE_MOST && onto - from < LEAST)) {
                    onto = m;
                }
            }
            if (onto < 0) {
                onto = keys.length;
            }
        }
        if (onto > from) {
            add(chasing(headKeys, headYaws, at, from, onto, saved, saved, left), over);
        }
    }

    private Ask chasing(int[] headKeys, float[] headYaws, FastPlayer at, int from, int onto, int saved, int gain, int left) {
        Ask ask = new Ask(from, onto, gain - saved, CHASE_SECONDS, null);
        ask.headKeys = headKeys;
        ask.headYaws = headYaws;
        ask.at = at;
        ask.left = left;
        ask.gain = gain;
        return ask;
    }

    private synchronized void add(Ask ask, int[] over) {
        if (over == null || keys == over) {
            chases.add(0, ask);
        }
    }

    private synchronized void note(String text) {
        note.append(String.format(Locale.ROOT, "%n     %5.1f %s", (System.nanoTime() - began) / SECOND, text));
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "cut %.1f s, %d asked, %d found, %d joined", nanos / SECOND, asked, found, taken) + note;
    }
}
