package de.legoshi.parkourcalc.core.anglesolver.noturn;

import de.legoshi.parkourcalc.core.anglesolver.noturn.StructurePoolDriver.Candidate;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

final class CertifyLadder {

    static final int SOURCE_CHANGE = 0;
    static final int SOURCE_COST = 1;
    static final int SOURCE_VALUE = 2;
    static final int SOURCE_MOMENTUM = 3;
    static final int SOURCES = 4;

    static final Comparator<Candidate> BY_VALUE = (a, b) -> {
        int byViol = Double.compare(a.byteViol, b.byteViol);
        if (byViol != 0) return byViol;
        if (a.familyCost != b.familyCost) return Integer.compare(a.familyCost, b.familyCost);
        return Integer.compare(a.presses, b.presses);
    };

    interface Gate {
        boolean closed(String key);
    }

    static final class Ticket {
        final Candidate candidate;
        final String key;
        final int pass;
        final int source;
        final long budget;

        Ticket(Candidate candidate, String key, int pass, int source, long budget) {
            this.candidate = candidate;
            this.key = key;
            this.pass = pass;
            this.source = source;
            this.budget = budget;
        }
    }

    private static final class Entry {
        final Candidate candidate;
        final long seq;

        Entry(Candidate candidate, long seq) {
            this.candidate = candidate;
            this.seq = seq;
        }
    }

    private final class Pass {
        final long budget;
        final double weight;
        final PriorityQueue<Entry> change;
        final PriorityQueue<Entry> byCost;
        final PriorityQueue<Entry> value;
        final PriorityQueue<Entry> momentum;
        final List<Candidate> extChange;
        final List<Candidate> extCost;
        final List<Candidate> extValue;
        final List<Candidate> extMomentum;
        boolean extDirty;
        int slot;
        double finish;
        int flown;

        Pass(long budget, double weight, List<Candidate> extChange, List<Candidate> extCost,
             List<Candidate> extValue, List<Candidate> extMomentum) {
            this.budget = budget;
            this.weight = weight;
            this.extChange = extChange;
            this.extCost = extCost;
            this.extValue = extValue;
            this.extMomentum = extMomentum;
            this.change = new PriorityQueue<>(rankEntry);
            this.byCost = new PriorityQueue<>(rankEntry);
            this.value = new PriorityQueue<>(valueEntry);
            this.momentum = new PriorityQueue<>(rankEntry);
            pullExternal();
        }

        void pullExternal() {
            if (extChange != null && !extChange.isEmpty()) {
                for (int i = 0; i < extChange.size(); i++) change.add(new Entry(extChange.get(i), nextSeq++));
                extChange.clear();
            }
            if (extCost != null && !extCost.isEmpty()) {
                for (int i = 0; i < extCost.size(); i++) byCost.add(new Entry(extCost.get(i), nextSeq++));
                extCost.clear();
            }
            if (extValue != null && !extValue.isEmpty()) {
                for (int i = 0; i < extValue.size(); i++) value.add(new Entry(extValue.get(i), nextSeq++));
                extValue.clear();
            }
            if (extMomentum != null && !extMomentum.isEmpty()) {
                for (int i = 0; i < extMomentum.size(); i++) momentum.add(new Entry(extMomentum.get(i), nextSeq++));
                extMomentum.clear();
            }
            extDirty = false;
        }

        void pushExternalSorted() {
            pullExternal();
            drainTo(change, extChange);
            drainTo(byCost, extCost);
            drainTo(value, extValue);
            drainTo(momentum, extMomentum);
            extDirty = true;
        }

        private void drainTo(PriorityQueue<Entry> pq, List<Candidate> dst) {
            if (dst == null) return;
            while (!pq.isEmpty()) dst.add(pq.poll().candidate);
        }

        void add(Candidate c) {
            if (extDirty) pullExternal();
            long s = nextSeq++;
            if (c.momentum && ownMomentumTurn) {
                momentum.add(new Entry(c, s));
            } else if (!c.family) {
                change.add(new Entry(c, s));
            } else {
                byCost.add(new Entry(c, s));
                if (StructurePoolDriver.certifyTier(cfg, c) == StructurePoolDriver.SCREEN_EXACT_TIER) {
                    value.add(new Entry(c, s));
                }
            }
        }

        PriorityQueue<Entry> queue(int source) {
            return source == SOURCE_CHANGE ? change : source == SOURCE_COST ? byCost : source == SOURCE_VALUE ? value
                    : momentum;
        }
    }

    private final StructurePoolDriver.Config cfg;
    private final Comparator<Candidate> rank;
    private final Comparator<Entry> rankEntry;
    private final Comparator<Entry> valueEntry;
    private final boolean ownMomentumTurn;
    private final Pass[] passes;
    private final Map<String, Integer> passesDone = new HashMap<>();
    private double clock;
    private long nextSeq;

    CertifyLadder(StructurePoolDriver.Config cfg, long[] budgets, double[] weights, boolean ownMomentumTurn,
                  List<Candidate> change, List<Candidate> byCost, List<Candidate> value, List<Candidate> momentum) {
        this.cfg = cfg;
        this.rank = StructurePoolDriver.rankOrder(cfg);
        this.rankEntry = (a, b) -> {
            int cmp = rank.compare(a.candidate, b.candidate);
            return cmp != 0 ? cmp : Long.compare(a.seq, b.seq);
        };
        this.valueEntry = (a, b) -> {
            int cmp = BY_VALUE.compare(a.candidate, b.candidate);
            return cmp != 0 ? cmp : Long.compare(a.seq, b.seq);
        };
        this.ownMomentumTurn = ownMomentumTurn;
        this.passes = new Pass[budgets.length];
        passes[0] = new Pass(budgets[0], weights[0], change, byCost, value, momentum);
        for (int index = 1; index < budgets.length; index++) {
            passes[index] = new Pass(budgets[index], weights[index], null, null, null, null);
        }
    }

    int passCount() {
        return passes.length;
    }

    long budget(int pass) {
        return passes[pass].budget;
    }

    int flown(int pass) {
        return passes[pass].flown;
    }

    int waiting(int pass) {
        Pass p = passes[pass];
        if (p.extDirty) p.pullExternal();
        return p.change.size() + p.byCost.size() + p.momentum.size();
    }

    void offer(Candidate c) {
        passes[0].add(c);
    }

    void touchFirst() {
        passes[0].extDirty = true;
    }

    void sortFirst() {
        passes[0].pushExternalSorted();
    }

    void sort() {
        if (passes[0].extDirty) passes[0].pullExternal();
    }

    Ticket next(Gate gate, boolean changeOpen) {
        if (passes[0].extDirty) passes[0].pullExternal();
        boolean[] asked = new boolean[passes.length];
        for (int k = 0; k < passes.length; k++) {
            int pick = -1;
            double start = 0.0;
            for (int index = 0; index < passes.length; index++) {
                if (asked[index]) continue;
                double at = Math.max(passes[index].finish, clock);
                if (pick < 0 || at < start) {
                    pick = index;
                    start = at;
                }
            }
            asked[pick] = true;
            Ticket t = from(pick, gate, changeOpen);
            if (t == null) continue;
            Pass pass = passes[pick];
            clock = start;
            pass.finish = start + t.budget / pass.weight;
            pass.flown++;
            return t;
        }
        return null;
    }

    Ticket anyOfFirst(Gate gate, boolean family) {
        if (passes[0].extDirty) passes[0].pullExternal();
        int source = family ? SOURCE_COST : SOURCE_CHANGE;
        Candidate c = poll(passes[0].queue(source), false, 0, gate);
        if (c == null) return null;
        passes[0].flown++;
        return ticket(c, 0, source);
    }

    private Ticket from(int index, Gate gate, boolean changeOpen) {
        Pass pass = passes[index];
        for (int k = 0; k < SOURCES; k++) {
            int source = pass.slot;
            pass.slot = (pass.slot + 1) % SOURCES;
            if (source == SOURCE_CHANGE && index == 0 && !changeOpen) continue;
            boolean goodOnly = index == 0 && (source == SOURCE_CHANGE || source == SOURCE_COST);
            Candidate c = poll(pass.queue(source), goodOnly, index, gate);
            if (c != null) return ticket(c, index, source);
        }
        return null;
    }

    private Ticket ticket(Candidate c, int index, int source) {
        long budget = passes[index].budget;
        if (index == 0 && c.flash && cfg.repairFlashNanos > 0) budget = Math.min(budget, cfg.repairFlashNanos);
        return new Ticket(c, PoolCertifier.scheduleKey(c.combos, c.engage, false), index, source, budget);
    }

    private Candidate poll(PriorityQueue<Entry> from, boolean goodOnly, int index, Gate gate) {
        while (!from.isEmpty()) {
            Entry e = from.peek();
            Candidate c = e.candidate;
            if (goodOnly && StructurePoolDriver.certifyTier(cfg, c) >= StructurePoolDriver.SCREEN_MISS_TIER) break;
            from.poll();
            String key = PoolCertifier.scheduleKey(c.combos, c.engage, false);
            if (gate.closed(key)) continue;
            Integer done = passesDone.get(key);
            if (done != null && done > index) continue;
            return c;
        }
        return null;
    }

    boolean missed(Ticket t) {
        int next = t.pass + 1;
        passesDone.put(t.key, next);
        if (next >= passes.length) return false;
        passes[next].add(t.candidate);
        return true;
    }

    boolean settle(long shortBudget, List<Candidate> change, List<Candidate> family, List<Candidate> retry) {
        Pass first = passes[0];
        first.pushExternalSorted();
        java.util.Set<Candidate> queued = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        queued.addAll(change);
        queued.addAll(family);
        if (first.extMomentum != null && first.extMomentum != family) {
            for (Candidate c : first.extMomentum) if (queued.add(c)) family.add(c);
            first.extMomentum.clear();
        }
        boolean retried = false;
        for (int index = 1; index < passes.length; index++) {
            Pass pass = passes[index];
            if (pass.budget > shortBudget) {
                int before = retry.size();
                while (!pass.change.isEmpty()) retry.add(pass.change.poll().candidate);
                while (!pass.byCost.isEmpty()) retry.add(pass.byCost.poll().candidate);
                while (!pass.momentum.isEmpty()) retry.add(pass.momentum.poll().candidate);
                retried |= retry.size() > before;
            } else {
                while (!pass.change.isEmpty()) {
                    Candidate c = pass.change.poll().candidate;
                    if (queued.add(c)) change.add(c);
                }
                while (!pass.byCost.isEmpty()) {
                    Candidate c = pass.byCost.poll().candidate;
                    if (queued.add(c)) family.add(c);
                }
                while (!pass.momentum.isEmpty()) {
                    Candidate c = pass.momentum.poll().candidate;
                    if (queued.add(c)) family.add(c);
                }
            }
            pass.value.clear();
        }
        first.extDirty = true;
        return retried;
    }
}
