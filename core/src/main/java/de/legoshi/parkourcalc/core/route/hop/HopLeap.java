package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class HopLeap {

    interface Arrived {
        void at(HopNode node, double y, int ticks);
    }

    private static final int BEFORE = 2;
    private static final double ANYWHERE = 50.0;
    private static final double FASTEST = 0.34;
    private static final int LONGEST = 30;
    private static final int TWINS = 2;
    private static final int TRIES = 12;
    private static final int MOST = 1000;

    private final HopScene scene;
    private final HopTree tree;
    private final FastPlayer start;
    private final HopGoal goal;

    HopLeap(HopScene scene, FastPlayer start, HopGoal goal) {
        this.scene = scene;
        this.start = start;
        this.goal = goal;
        this.tree = new HopTree(goal, start);
    }

    void from(HopPad pad, double run, Arrived arrived) {
        double fastest = FASTEST * HopTree.scale(run);
        double rest = -MovementRules.GRAVITY * MovementRules.FALL_DRAG;
        double[] hull = HopRects.hull(pad.rects());
        FastPlayer middle = start.copy();
        middle.posX = (hull[0] + hull[1]) / 2.0;
        middle.posZ = (hull[2] + hull[3]) / 2.0;
        middle.motionX = 0.0;
        middle.motionZ = 0.0;
        HopNode node = null;
        for (int i = 0; i <= BEFORE; i++) {
            HopNode next = new HopNode(node, i == 0 ? HopNode.Kind.START : HopNode.Kind.LAND, pad.height, rest, true, pad, null, new HopShade(hull, fastest));
            next.scene = scene;
            next.home = next;
            next.push = i == 1 ? ANYWHERE : fastest;
            next.drag = i == 1 ? 0.0 : 1.0;
            node = next;
        }
        node.into = pad.rects();
        HopPath path = new HopPath(any -> scene, middle, goal, () -> false);
        path.first = BEFORE;
        Map<Object, Integer> found = new HashMap<Object, Integer>();
        Map<List<Object>, List<HopNode>> seen = new HashMap<List<Object>, List<HopNode>>();
        List<HopNode> open = new ArrayList<HopNode>();
        open.add(node);
        int all = 0;
        for (int ticks = 1; ticks <= LONGEST && !open.isEmpty() && all < MOST; ticks++) {
            List<HopNode> next = new ArrayList<HopNode>();
            for (HopNode from : open) {
                tree.grow(from, scene, to -> {
                    if (!to.ends && !to.caught && to.flow == null && !(to.ground && to.pad != null && to.pad.id == pad.id) && isNew(to, seen)) {
                        next.add(to);
                    }
                });
            }
            open = new ArrayList<HopNode>();
            for (HopNode to : next) {
                all++;
                to.home = to;
                if (!to.ground && to.rung == null) {
                    open.add(to);
                    continue;
                }
                boolean slides = to.rung != null && to.kind != HopNode.Kind.CLIMB;
                double y = slides ? to.before.y : to.y;
                Object key = to.ground ? (Object) to.pad.id : to.rung.id + " " + Math.floor(y * HopGuide.PARTS);
                int tried = found.getOrDefault(key, 0);
                if (tried < 0 || tried >= TRIES) {
                    continue;
                }
                boolean opens = path.opens(to, null);
                found.put(key, opens ? -1 : tried + 1);
                if (opens) {
                    arrived.at(to, y, slides ? ticks - 1 : ticks);
                }
            }
        }
    }

    private static boolean isNew(HopNode node, Map<List<Object>, List<HopNode>> seen) {
        List<HopNode> known = seen.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (HopNode other : known) {
            same += node.shade.inside(other.shade) ? 1 : 0;
        }
        known.add(node);
        return same < TWINS;
    }
}
