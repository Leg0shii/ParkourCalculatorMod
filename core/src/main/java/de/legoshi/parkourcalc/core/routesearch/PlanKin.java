package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class PlanKin {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.kin"));
    private static final int MOST = 400;

    static final class Way {
        private final double[][] places;
        private final int[] marks;

        private Way(double[][] places, int[] marks) {
            this.places = places;
            this.marks = marks;
        }

        double[][] at(PlanDraft draft) {
            int[] own = marks(draft);
            double[][] out = new double[draft.ticks + 1][];
            for (int leg = 0; leg + 1 < own.length; leg++) {
                double pace = own[leg + 1] == own[leg] ? 0.0 : (double) (marks[leg + 1] - marks[leg]) / (own[leg + 1] - own[leg]);
                for (int t = own[leg]; t <= own[leg + 1]; t++) {
                    double from = marks[leg] + pace * (t - own[leg]);
                    int low = Math.min((int) from, places.length - 1);
                    double part = from - low;
                    double[] a = places[low];
                    double[] b = places[Math.min(low + 1, places.length - 1)];
                    out[t] = new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1]), a[2] + part * (b[2] - a[2])};
                }
            }
            return out;
        }
    }

    private static final class Family {
        final List<PlanDraft> drafts = new ArrayList<PlanDraft>();
        final Set<List<Object>> known = new HashSet<List<Object>>();
        Way way;
        int ticks;
    }

    private final Map<List<Object>, Family> families = new HashMap<List<Object>, Family>();

    static double[] place(FastPlayer p) {
        return new double[]{p.posX, p.posZ, p.posY};
    }

    synchronized Way joins(PlanSearch.Root root, PlanDraft draft) {
        Family family = families.computeIfAbsent(name(root, draft), k -> new Family());
        if (family.drafts.size() < MOST && family.known.add(Arrays.<Object>asList(draft.ticks, PlanDeadEnds.whole(draft.path)))) {
            family.drafts.add(draft);
        }
        return family.way;
    }

    synchronized Map<Integer, List<PlanDraft>> shorter(PlanSearch.Root root, PlanDraft landed, double[][] places) {
        Map<Integer, List<PlanDraft>> out = new TreeMap<Integer, List<PlanDraft>>();
        Family family = families.computeIfAbsent(name(root, landed), k -> new Family());
        if (family.way != null && family.ticks <= landed.ticks) {
            return out;
        }
        family.way = new Way(places, marks(landed));
        family.ticks = landed.ticks;
        for (PlanDraft draft : family.drafts) {
            if (draft.ticks < landed.ticks) {
                out.computeIfAbsent(draft.ticks, k -> new ArrayList<PlanDraft>()).add(draft);
            }
        }
        return out;
    }

    synchronized Way way(PlanSearch.Root root, PlanDraft draft) {
        Family family = families.get(name(root, draft));
        return family == null ? null : family.way;
    }

    private static List<Object> name(PlanSearch.Root root, PlanDraft draft) {
        List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(System.identityHashCode(root.start), root.offset));
        for (PlanTree.Landing landing : draft.path) {
            out.add(landing.surface);
            out.add(landing.leg.exit);
            out.add(landing.leg.floor);
        }
        return out;
    }

    private static int[] marks(PlanDraft draft) {
        int[] out = new int[2 * draft.path.size() + 2];
        int n = 1;
        for (PlanTree.Landing landing : draft.path) {
            out[n++] = landing.leg.leave;
            out[n++] = landing.tick;
        }
        out[n] = draft.ticks;
        return out;
    }
}
