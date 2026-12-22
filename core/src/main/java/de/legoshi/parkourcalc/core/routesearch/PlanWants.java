package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanWants {

    private static final double POOL_DEPTH = 2.0;

    private final PlanCells[][] remaining;
    private final int target;
    private final int[] lastSurface;
    private final int[] lastLadder;
    private final double[] surfaceFloor;
    private final double[] ladderFloor;
    private final double[] floor;

    PlanWants(PlanMap map, PlanCells[][] remaining, int target, PlanClimbs climbs) {
        this(map, remaining, remaining, target, climbs, Integer.MAX_VALUE);
    }

    PlanWants(PlanMap map, PlanCells[][] behind, PlanCells[][] remaining, int target, PlanClimbs climbs, int until) {
        this.remaining = remaining;
        this.target = target;
        this.lastSurface = new int[map.surfaces.length];
        this.lastLadder = climbs == null ? new int[map.ladders.length] : climbs.latest(behind, target, map.ladders.length, until);
        if (climbs == null) {
            Arrays.fill(lastLadder, -1);
        }
        this.surfaceFloor = new double[lastSurface.length];
        this.ladderFloor = new double[lastLadder.length];
        this.floor = new double[target + 2];
        Arrays.fill(floor, Double.MAX_VALUE);
        for (int s = 0; s < lastSurface.length; s++) {
            lastSurface[s] = -1;
            surfaceFloor[s] = map.surfaces[s].height;
            for (int left = Math.min(target, remaining.length - 1); left >= 0; left--) {
                lastSurface[s] = remaining[left][s] != null ? target - left : lastSurface[s];
            }
            lower(lastSurface[s], surfaceFloor[s]);
        }
        for (int i = 0; i < lastLadder.length; i++) {
            ladderFloor[i] = map.ladders[i].low - (map.ladders[i].wet() ? POOL_DEPTH : 0.0);
            lower(lastLadder[i], ladderFloor[i]);
        }
        for (int t = target; t >= 0; t--) {
            floor[t] = Math.min(floor[t], floor[t + 1]);
        }
    }

    private void lower(int last, double height) {
        if (last >= 0) {
            floor[Math.min(last, target)] = Math.min(floor[Math.min(last, target)], height);
        }
    }

    boolean contact(int contact, int tick) {
        return tick <= target && (contact < 0 ? lastLadder[PlanOrders.ladderOf(contact)] >= tick : remaining[target - tick][contact] != null);
    }

    double lowest(int tick) {
        return tick > target ? Double.MAX_VALUE : floor[tick];
    }

    double lowest(int contact, int tick) {
        int last = contact < 0 ? lastLadder[PlanOrders.ladderOf(contact)] : lastSurface[contact];
        return last < tick ? Double.MAX_VALUE : contact < 0 ? ladderFloor[PlanOrders.ladderOf(contact)] : surfaceFloor[contact];
    }
}
