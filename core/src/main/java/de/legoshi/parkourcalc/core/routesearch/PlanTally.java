package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class PlanTally {

    static final int LISTED = 0;
    static final int PASSED = 1;
    static final int REFUSED = 2;
    static final int TRIED = 3;
    static final int LANDED = 4;
    private static final int KINDS = 5;

    private static final class Row {
        final int[] counts = new int[KINDS];
        double screened = Double.MAX_VALUE;
        double tried = Double.MAX_VALUE;
    }

    private final Map<Integer, Map<List<Integer>, Row>> levels = new TreeMap<Integer, Map<List<Integer>, Row>>();
    private final Map<Integer, Map<List<Integer>, Row>> guided = new TreeMap<Integer, Map<List<Integer>, Row>>();
    private final List<List<int[]>> given = new ArrayList<List<int[]>>();
    private final StringBuilder text = new StringBuilder();

    synchronized void given(List<int[]> contacts, PlanMap map) {
        given.add(contacts);
        text.append("GIVEN");
        for (int[] c : contacts) {
            text.append(c[0] >= 0 ? String.format(Locale.ROOT, " s%d(y%.2f)@%d", c[0], map.surfaces[c[0]].height, c[1]) : " L" + (-2 - c[0]) + "@" + c[1]);
        }
        text.append('\n');
    }

    synchronized void count(int target, List<Integer> order, int what, double miss, int offset, PlanDraft draft, boolean guide) {
        Row row = (guide ? guided : levels).computeIfAbsent(target, k -> new HashMap<List<Integer>, Row>()).computeIfAbsent(order, k -> new Row());
        row.counts[what]++;
        if (what == TRIED || what == LANDED) {
            row.tried = Math.min(row.tried, miss);
        } else if (what != LISTED && !Double.isNaN(miss)) {
            row.screened = Math.min(row.screened, miss);
        }
    }

    public synchronized String describe() {
        StringBuilder out = new StringBuilder(text);
        for (Map.Entry<Integer, Map<List<Integer>, Row>> e : levels.entrySet()) {
            int[] sum = new int[KINDS];
            int[] orders = new int[KINDS];
            int most = 0;
            for (Row r : e.getValue().values()) {
                for (int k = 0; k < KINDS; k++) {
                    sum[k] += r.counts[k];
                    orders[k] += r.counts[k] > 0 ? 1 : 0;
                }
                most = Math.max(most, r.counts[TRIED]);
            }
            out.append(String.format(Locale.ROOT, "OWN %d: listed %d in %d orders, passed %d in %d, tries %d in %d (most %d), landed %d in %d%n", e.getKey(), sum[LISTED], orders[LISTED],
                    sum[PASSED], orders[PASSED], sum[TRIED], orders[TRIED], most, sum[LANDED], orders[LANDED]));
            if (Boolean.getBoolean("pkc.tally.orders")) {
                for (Map.Entry<List<Integer>, Row> o : e.getValue().entrySet()) {
                    out.append("   ORDER ").append(o.getKey()).append(' ').append(java.util.Arrays.toString(o.getValue().counts)).append(String.format(" %.4f %.4f%n", Math.min(9, o.getValue().screened), Math.min(9, o.getValue().tried)));
                }
            }
        }
        for (int g = 0; g < given.size(); g++) {
            List<Integer> order = PlanOrders.order(given.get(g));
            for (int n = 1; n <= order.size(); n++) {
                if (n < order.size() && order.get(n - 1) >= 0) {
                    continue;
                }
                known(out, "KNOWN own", levels, order.subList(0, n));
                known(out, "KNOWN guided", guided, order.subList(0, n));
            }
        }
        return out.toString();
    }

    private static void known(StringBuilder out, String name, Map<Integer, Map<List<Integer>, Row>> levels, List<Integer> order) {
        for (Map.Entry<Integer, Map<List<Integer>, Row>> e : levels.entrySet()) {
            Row r = e.getValue().get(order);
            if (r != null) {
                out.append(String.format(Locale.ROOT, "%s first %d contacts, %d ticks: listed %d, passed %d (miss %.3f), tries %d, landed %d (nearest %.4f)%n", name, order.size(), e.getKey(),
                        r.counts[LISTED], r.counts[PASSED], r.screened > 9 ? 9 : r.screened, r.counts[TRIED], r.counts[LANDED], r.tried > 9 ? 9 : r.tried));
            }
        }
    }
}
