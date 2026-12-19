package de.legoshi.parkourcalc.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TurnProfileDocument {

    public static final int TOP = 10;
    public static final int MISS_BANDS = 4;
    public static final int RECENT_DETAIL_WINDOW = 500;

    public static final class Stats {
        public final int attempts;
        public final int landings;
        public final int inputFailures;
        public final int turnFailures;
        public final double closest;
        public final int mouseAttempts;
        public final int mouseClears;
        public final int inputAttempts;
        public final int inputClears;
        public final int[] missBands;
        public final int[] failedAt;
        public final int failedTotal;

        Stats(int attempts, int landings, int inputFailures, int turnFailures, double closest, int mouseAttempts,
              int mouseClears, int inputAttempts, int inputClears, int[] missBands, int[] failedAt, int failedTotal) {
            this.missBands = missBands;
            this.failedAt = failedAt;
            this.failedTotal = failedTotal;
            this.attempts = attempts;
            this.landings = landings;
            this.inputFailures = inputFailures;
            this.turnFailures = turnFailures;
            this.closest = closest;
            this.mouseAttempts = mouseAttempts;
            this.mouseClears = mouseClears;
            this.inputAttempts = inputAttempts;
            this.inputClears = inputClears;
        }

        public boolean hasClosest() {
            return !Double.isNaN(closest);
        }
    }

    private final TurnReference reference = new TurnReference();
    private final List<TurnAttempt> attempts = new ArrayList<>();
    private final List<TurnAttempt> view = Collections.unmodifiableList(attempts);
    private final List<TurnAttempt> top = new ArrayList<>();
    private final List<TurnAttempt> topView = Collections.unmodifiableList(top);
    private final List<TurnAttempt> favourites = new ArrayList<>();
    private final List<TurnAttempt> favouritesView = Collections.unmodifiableList(favourites);
    private final int[] missBands = new int[MISS_BANDS];
    private final List<TurnAttempt> pending = new ArrayList<>();
    private final List<TurnProfileStore.Delta> pendingDeltas = new ArrayList<>();
    private boolean fullSaveRequired;
    private int real;
    private int landings;
    private int inputFailures;
    private int turnFailures;
    private double closest = Double.NaN;
    private int mouseAttempts;
    private int mouseClears;
    private int inputAttempts;
    private int inputClears;
    private int[] failedAt = new int[0];
    private int failedTotal;
    private volatile Stats stats = new Stats(0, 0, 0, 0, Double.NaN, 0, 0, 0, 0, new int[MISS_BANDS], new int[0], 0);
    private volatile int version;
    private int maxNumber;

    public TurnReference reference() {
        return reference;
    }

    public List<TurnAttempt> attempts() {
        return view;
    }

    public List<TurnAttempt> top() {
        return topView;
    }

    public List<TurnAttempt> favourites() {
        return favouritesView;
    }

    public void setFavourite(TurnAttempt a, boolean favourite) {
        if (a.favourite == favourite) return;
        a.favourite = favourite;
        if (favourite) {
            int at = favourites.size();
            while (at > 0 && favourites.get(at - 1).number > a.number) at--;
            favourites.add(at, a);
        } else {
            favourites.remove(a);
        }
        pendingDeltas.add(TurnProfileStore.Delta.fav(a.number, favourite));
    }

    public Stats stats() {
        return stats;
    }

    public int version() {
        return version;
    }

    public int nextNumber() {
        return maxNumber + 1;
    }

    public void add(TurnAttempt attempt) {
        attempts.add(attempt);
        pending.add(attempt);
        account(attempt);
        int agedIndex = attempts.size() - RECENT_DETAIL_WINDOW - 1;
        if (agedIndex >= 0) compactIfHistorical(attempts.get(agedIndex));
        stats = snapshot();
        version++;
    }

    public void recordSolvedOffset(TurnAttempt a, double[] result) {
        int oldFailed = a.failedTick();
        a.solvedOffset = result;
        int newFailed = a.failedTick();
        if (!a.isMacro() && a.judged() && !a.landed && oldFailed != newFailed) {
            if (oldFailed >= 0 && oldFailed < failedAt.length && failedAt[oldFailed] > 0) {
                failedAt[oldFailed]--;
                failedTotal--;
            }
            if (newFailed >= 0) {
                if (newFailed >= failedAt.length) failedAt = java.util.Arrays.copyOf(failedAt, newFailed + 1);
                failedAt[newFailed]++;
                failedTotal++;
            }
            stats = snapshot();
        }
        pendingDeltas.add(TurnProfileStore.Delta.deep(a.number, result));
    }

    private void compactIfHistorical(TurnAttempt a) {
        if (a == null || a.favourite || top.contains(a)) return;
        a.compactHistorical();
    }

    private Stats snapshot() {
        return new Stats(real, landings, inputFailures, turnFailures, closest, mouseAttempts, mouseClears, inputAttempts,
                inputClears, missBands.clone(), failedAt.clone(), failedTotal);
    }

    private void accountFailed(TurnAttempt a) {
        if (!a.judged() || a.landed) return;
        int lt = a.failedTick();
        if (lt < 0) return;
        if (lt >= failedAt.length) failedAt = java.util.Arrays.copyOf(failedAt, lt + 1);
        failedAt[lt]++;
        failedTotal++;
    }

    public void recountFailed() {
        failedAt = new int[0];
        failedTotal = 0;
        for (TurnAttempt a : attempts) if (!a.isMacro()) accountFailed(a);
        stats = snapshot();
    }

    private void zero() {
        real = 0;
        landings = 0;
        inputFailures = 0;
        turnFailures = 0;
        closest = Double.NaN;
        mouseAttempts = 0;
        mouseClears = 0;
        inputAttempts = 0;
        inputClears = 0;
        maxNumber = 0;
        java.util.Arrays.fill(missBands, 0);
        failedAt = new int[0];
        failedTotal = 0;
    }

    public void clearAttempts() {
        attempts.clear();
        pending.clear();
        pendingDeltas.clear();
        top.clear();
        favourites.clear();
        zero();
        stats = snapshot();
        fullSaveRequired = true;
        version++;
    }

    public void touch() {
        fullSaveRequired = true;
        version++;
    }

    public void markDirty() {
        fullSaveRequired = true;
    }

    public boolean isReferenceDirty() {
        return fullSaveRequired || !pendingDeltas.isEmpty();
    }

    public boolean isFullSaveRequired() {
        return fullSaveRequired;
    }

    public boolean hasPending() {
        return !pending.isEmpty();
    }

    public boolean hasPendingDeltas() {
        return !pendingDeltas.isEmpty();
    }

    public List<TurnAttempt> drainPending() {
        List<TurnAttempt> out = new ArrayList<>(pending);
        pending.clear();
        return out;
    }

    public List<TurnProfileStore.Delta> drainPendingDeltas() {
        List<TurnProfileStore.Delta> out = new ArrayList<>(pendingDeltas);
        pendingDeltas.clear();
        return out;
    }

    public void markClean() {
        fullSaveRequired = false;
        pending.clear();
        pendingDeltas.clear();
    }

    public void reset() {
        load(new TurnReference(), Collections.<TurnAttempt>emptyList());
    }

    public void load(TurnReference ref, List<TurnAttempt> list) {
        reference.copyFrom(ref);
        attempts.clear();
        pending.clear();
        pendingDeltas.clear();
        top.clear();
        favourites.clear();
        zero();
        for (TurnAttempt a : list) {
            attempts.add(a);
            account(a);
        }
        int compactEnd = attempts.size() - RECENT_DETAIL_WINDOW;
        for (int i = 0; i < compactEnd; i++) {
            compactIfHistorical(attempts.get(i));
        }
        stats = snapshot();
        fullSaveRequired = false;
        version++;
    }

    private void account(TurnAttempt a) {
        maxNumber = Math.max(maxNumber, a.number);
        if (a.favourite) favourites.add(a);
        if (a.macro == PracticeMacro.INPUTS) {
            a.ordinal = ++mouseAttempts;
            if (a.landed) mouseClears++;
            return;
        }
        if (a.macro == PracticeMacro.TURN) {
            a.ordinal = ++inputAttempts;
            if (a.landed) inputClears++;
            return;
        }
        a.ordinal = ++real;
        accountFailed(a);
        int band = a.missBand();
        if (band >= 0) missBands[band]++;
        if (a.inputFailure) inputFailures++;
        if (a.turnFailure) turnFailures++;
        if (a.landed) landings++;
        if (!a.hasMargin()) return;
        if (Double.isNaN(closest) || a.margin < closest) closest = a.margin;
        int at = top.size();
        while (at > 0 && top.get(at - 1).margin > a.margin) at--;
        if (at >= TOP) return;
        top.add(at, a);
        if (top.size() > TOP) {
            TurnAttempt evicted = top.remove(top.size() - 1);
            if (attempts.size() > RECENT_DETAIL_WINDOW && !evicted.favourite) {
                int recentStart = attempts.size() - RECENT_DETAIL_WINDOW;
                if (evicted.number < attempts.get(recentStart).number) {
                    evicted.compactHistorical();
                }
            }
        }
    }
}
