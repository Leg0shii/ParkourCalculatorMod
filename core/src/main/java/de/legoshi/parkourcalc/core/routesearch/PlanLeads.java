package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

final class PlanLeads {

    private static final double MOST = Double.parseDouble(System.getProperty("pkc.route.nearLead", "12"));
    private static final double STEP = 1.0;
    static final Near FAR = new Near();
    static final Lead NONE = new Lead(false, new AtomicInteger(-1));

    static final class Near {
        private double miss = PlanSolver.SCREEN;
        private volatile double ahead;

        double ahead() {
            return ahead;
        }

        private double wanted() {
            return MOST * (1.0 - miss / PlanSolver.SCREEN);
        }

        private boolean rises(double miss) {
            this.miss = Math.min(this.miss, miss);
            return wanted() >= ahead + STEP;
        }
    }

    static final class Lead {
        final boolean late;
        private final AtomicInteger landed;
        final Near best = new Near();
        private final Map<List<Object>, Near> kinds = new HashMap<List<Object>, Near>();

        private Lead(boolean late, AtomicInteger landed) {
            this.late = late;
            this.landed = landed;
        }

        void landed(int offset) {
            if (this != NONE) {
                landed.accumulateAndGet(offset, Math::max);
            }
        }

        boolean lands(int offset) {
            return landed.get() >= offset;
        }

        synchronized Near of(PlanDraft draft) {
            return this == NONE || draft.grab != null ? FAR : kinds.computeIfAbsent(kind(draft), k -> new Near());
        }

        synchronized boolean nearer(PlanDraft draft, double miss) {
            return this != NONE && of(draft).rises(miss) | best.rises(miss);
        }

        synchronized void raise(PlanDraft draft) {
            for (Near near : new Near[]{of(draft), best}) {
                near.ahead = Math.max(near.ahead, near.wanted());
            }
        }
    }

    private final Map<List<Integer>, Lead[]> columns = new HashMap<List<Integer>, Lead[]>();

    synchronized Lead of(PlanLadder ladder, boolean late) {
        return columns.computeIfAbsent(Arrays.asList(ladder.x, ladder.z), k -> column())[late ? 1 : 0];
    }

    private static Lead[] column() {
        AtomicInteger landed = new AtomicInteger(-1);
        return new Lead[]{new Lead(false, landed), new Lead(true, landed)};
    }

    private static List<Object> kind(PlanDraft draft) {
        List<Object> out = new ArrayList<Object>();
        for (PlanTree.Landing landing : draft.path) {
            out.add(landing.surface);
            out.add(landing.leg.exit);
        }
        return out;
    }
}
