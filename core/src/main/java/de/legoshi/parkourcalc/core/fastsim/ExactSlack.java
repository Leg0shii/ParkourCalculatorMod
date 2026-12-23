package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

final class ExactSlack {

    private static final int WIDE = 45;
    private static final int STEP = 15;
    private static final int SHORT = 20;
    private static final double ROOM = 6.0;
    private static final long PATIENCE_NANOS = Long.getLong("pkc.route.exactSlackMs", 500L) * 1_000_000L;
    private static final int SHARE = Integer.getInteger("pkc.route.exactSlackShare", 10);
    private static final double SAME = 0.3;
    private static final double FADE = 0.7;
    private static final int LESS = 4;
    private static final int NARROW = 30;
    private static final double APART = 0.2;

    static final class Spot {
        int from;
        int to;
        double ratio = 1.0;
        double left = 1.0;
        int less = LESS;
        int wide = NARROW;
        double open = 1.0;
        boolean busy;
        boolean measured;

        double overlap(int a, int b) {
            return (Math.min(b, to) - Math.max(a, from)) / (double) Math.max(1, Math.max(b, to) - Math.min(a, from));
        }
    }

    private final List<Spot> spots = new ArrayList<Spot>();
    private List<FastPlayer> route = Collections.emptyList();
    long patience = PATIENCE_NANOS;
    int share = SHARE;
    private long begun;
    private long spent;

    void follow(List<FastPlayer> way, FastWorld[] timeline, FastWorld world, int hands, BooleanSupplier stop) throws InterruptedException {
        if (way == route && settled()) return;
        int last = way.size() - 1;
        int shift = route.size() - way.size();
        int same = 0;
        while (same < Math.min(route.size(), way.size()) && near(route.get(same), way.get(same))) same++;
        int again = last + 1;
        while (again > same && again - 1 + shift >= 0 && again - 1 + shift < route.size() && near(route.get(again - 1 + shift), way.get(again - 1))) again--;
        List<Spot> kept = new ArrayList<Spot>();
        for (Spot s : spots) {
            if (s.to >= same && s.from - shift < again) continue;
            if (s.to >= same) {
                s.from -= shift;
                s.to -= shift;
            }
            kept.add(s);
        }
        List<Spot> open = new ArrayList<Spot>();
        for (int at = 0; at + SHORT <= last; at += STEP) {
            if (way == route) break;
            Spot s = new Spot();
            s.from = at;
            s.to = ExactWindow.end(way, at, WIDE);
            boolean known = false;
            for (Spot k : kept) known |= k.overlap(s.from, s.to) > FADE;
            if (!known) open.add(s);
        }
        List<Spot> asked = new ArrayList<Spot>(open);
        for (Spot s : kept) if (!s.measured) asked.add(s);
        long since = System.nanoTime();
        if (begun == 0L) begun = since;
        boolean rest = spent > patience && spent * share > since - begun;
        BooleanSupplier over = () -> rest || stop.getAsBoolean() || System.nanoTime() - since > patience;
        AtomicInteger next = new AtomicInteger();
        Runnable work = () -> {
            for (int i = next.getAndIncrement(); i < asked.size() && !over.getAsBoolean(); i = next.getAndIncrement()) measure(asked.get(i), way, timeline, world, stop, over);
        };
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 1; i < (rest ? 1 : Math.min(hands, asked.size())); i++) {
            Thread helper = new Thread(work, "route-exact-slack-" + i);
            helper.setDaemon(true);
            helper.setPriority(Thread.currentThread().getPriority());
            helper.start();
            helpers.add(helper);
        }
        work.run();
        for (Thread helper : helpers) helper.join();
        spent += System.nanoTime() - since;
        spots.clear();
        spots.addAll(kept);
        spots.addAll(open);
        route = way;
    }

    boolean settled() {
        return spots.stream().allMatch(s -> s.measured);
    }

    private static boolean near(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posX - b.posX) < SAME && Math.abs(a.posZ - b.posZ) < SAME && Math.abs(a.posY - b.posY) < SAME;
    }

    private void measure(Spot s, List<FastPlayer> way, FastWorld[] timeline, FastWorld world, BooleanSupplier stop, BooleanSupplier over) {
        long since = System.nanoTime();
        try {
            int least = new ExactRail(timeline, world, way, s.from, s.to, 1, over, ROOM, null).window.least();
            s.ratio = (s.to - s.from) / (double) Math.max(1, least);
            s.measured = true;
        } catch (CancellationException e) {
            s.ratio = 1.0;
            s.measured = !stop.getAsBoolean() && System.nanoTime() - since > patience / 2;
        } catch (RuntimeException e) {
            s.ratio = 1.0;
            s.measured = true;
        }
    }

    double worth(int from, int to) {
        Spot s = at(from, to);
        return s == null ? 1.0 : s.ratio * s.left;
    }

    Spot take() {
        Spot best = null;
        for (Spot s : spots) {
            if (s.busy || s.open <= 0.0 || best != null && s.ratio * s.open <= best.ratio * best.open) continue;
            boolean apart = true;
            for (Spot o : spots) apart &= !o.busy || o.overlap(s.from, s.to) < APART;
            if (apart) best = s;
        }
        if (best != null) best.busy = true;
        return best;
    }

    void answered(Spot s, boolean won, boolean spent) {
        s.busy = false;
        if (won || !spent) return;
        s.open *= FADE;
        s.less /= 2;
        if (s.less > 0) return;
        if (s.wide >= WIDE) s.open = 0.0;
        s.wide = WIDE;
        s.less = LESS;
    }

    void missed(int from, int to) {
        Spot s = at(from, to);
        if (s != null) s.left *= FADE;
    }

    private Spot at(int from, int to) {
        Spot best = null;
        for (Spot s : spots) if (best == null || s.overlap(from, to) > best.overlap(from, to)) best = s;
        return best;
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        for (Spot s : spots) out.append(out.length() > 0 ? " " : "").append(s.from).append(':').append(Math.round(10.0 * s.ratio * s.left) / 10.0);
        return out.toString();
    }
}
