package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PlanLevel {

    private static final int BEHIND_RANK = 8;

    final PlanRoot root;
    final int target;
    final int rank;
    final int extra;
    final int lane;
    final PlanAlive.Aim aim;
    int listed;
    final Set<PlanKey> shared = new HashSet<PlanKey>();
    int left;
    int attempts;
    int kicks;
    long work;
    long before;
    boolean cut;
    boolean all;
    boolean late;
    int lag;
    final List<PlanDraft> refused = new ArrayList<PlanDraft>();
    final List<PlanDraft> far = new ArrayList<PlanDraft>();
    final List<PlanDraft> slow = new ArrayList<PlanDraft>();
    final List<PlanDraft> beyond = new ArrayList<PlanDraft>();
    final List<PlanDraft> behind = new ArrayList<PlanDraft>();
    boolean again;
    final PlanWays ways = new PlanWays();
    final List<PlanCandidate> passed = new ArrayList<PlanCandidate>();
    final Set<List<Integer>> orders = new HashSet<List<Integer>>();
    PlanLeaves leaves;
    final List<PlanCandidate> nearest = new ArrayList<PlanCandidate>();

    PlanLevel(PlanRoot root, int target, int extra, int lane) {
        this(root, target, extra, lane, PlanAlive.Aim.ALL);
    }

    List<PlanDraft> fresh(PlanTree tree) {
        if (shared.isEmpty() && !tree.cut) {
            return tree.plans;
        }
        List<PlanDraft> fresh = new ArrayList<PlanDraft>();
        List<PlanKey> names = new ArrayList<PlanKey>();
        for (PlanDraft draft : tree.plans) {
            PlanKey name = PlanDeadEnds.whole(draft.path);
            if (!shared.contains(name)) {
                fresh.add(draft);
                names.add(name);
            }
        }
        shared.addAll(names);
        return fresh;
    }

    PlanLevel(PlanRoot root, int target, int extra, int lane, PlanAlive.Aim aim) {
        this.aim = aim;
        this.root = root;
        this.lane = lane;
        this.target = target;
        this.rank = target + extra + (root.kick != null && root.kick.behind ? BEHIND_RANK : 0);
        this.extra = extra;
    }

    boolean leaps() {
        return lane == PlanSearch.LEAP || root.leapt;
    }

    int leapLane() {
        return PlanLeaps.CATCHES && (root.leapt || root.offset > 0 || aim == PlanAlive.Aim.TO_LADDER) ? PlanSearch.CLIMB_LEAP : PlanSearch.LEAP;
    }

    double nearest() {
        double out = Double.MAX_VALUE;
        for (PlanCandidate c : passed) {
            out = Math.min(out, c.nearest());
        }
        return out;
    }
}
