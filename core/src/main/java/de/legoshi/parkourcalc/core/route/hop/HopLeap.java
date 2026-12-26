package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class HopLeap {

    static final double CALM = 0.16;
    private static final double LANDED = 0.34;
    private static final double RUNS = 0.257;
    private static final double SLIPS = 0.6 * MovementRules.AIR_DRAG;
    private static final int BEFORE = 2;
    private static final int STAY = 3;
    private static final int GRIP = 8;
    private static final int FEW = 3;
    private static final int TEST = 10;
    private static final double FINE = 16.0;
    private static final double ANYWHERE = 50.0;

    interface Hope {
        int left(HopNode node);

        int left(HopNode node, double y, boolean grips);

        void arrived(HopNode node, double y, int ticks, boolean grips);
    }

    enum Effort {
        QUICK(30, 1000, 12, 2),
        SURE(HopGuide.NEVER, 20000, 100, 1);

        private final int longest;
        private final int nodes;
        private final int tries;
        private final int twins;

        Effort(int longest, int nodes, int tries, int twins) {
            this.longest = longest;
            this.nodes = nodes;
            this.tries = tries;
            this.twins = twins;
        }
    }

    private final HopScene scene;
    private final HopTree tree;
    private final FastPlayer start;
    private final HopGoal goal;
    private final Effort effort;
    private final Hope hope;
    private final BooleanSupplier stopped;
    private final int most;
    private final boolean slips;
    private final HopPad pad;
    private final HopRung rung;
    private final Map<Object, Integer> found = new HashMap<Object, Integer>();
    private final Map<List<Object>, List<HopNode>> seen = new HashMap<List<Object>, List<HopNode>>();
    private final Map<Object, Integer> settling = new HashMap<Object, Integer>();
    private HopPath path;
    private int lost;
    int work;

    HopLeap(HopScene scene, FastPlayer start, HopGoal goal, HopPad pad, HopRung rung, Effort effort, int most, boolean slips, Hope hope, BooleanSupplier stopped) {
        this.scene = scene;
        this.start = start;
        this.goal = goal;
        this.pad = pad;
        this.rung = rung;
        this.effort = effort;
        this.most = most;
        this.slips = slips && rung == null;
        this.hope = hope;
        this.stopped = stopped;
        this.tree = new HopTree(goal, start);
    }

    int stand(boolean calm, double scale) {
        if (effort != Effort.SURE) {
            return stand(scale * (calm ? CALM : LANDED), slips && !calm ? MovementRules.AIR_DRAG : 1.0);
        }
        int ran = stand(scale * (calm ? CALM : RUNS), SLIPS);
        return calm ? ran : Math.min(ran, stand(scale * LANDED, MovementRules.AIR_DRAG));
    }

    private int stand(double fastest, double keeps) {
        return from(pad.height, -MovementRules.GRAVITY * MovementRules.FALL_DRAG, pad.rects(), fastest, keeps);
    }

    int hang(double y, double vy) {
        double[] cell = rung.cell();
        for (int side = 0; side < cell.length; side++) {
            double wall = scene.wall(rung, side, y);
            if (wall == wall) {
                cell[side] = side % 2 == 0 ? Math.max(cell[side], wall) : Math.min(cell[side], wall);
            }
        }
        return from(y, vy, new double[][]{cell}, MovementRules.LADDER_SPEED, 1.0);
    }

    private int from(double height, double vy, double[][] tops, double fastest, double keeps) {
        found.clear();
        seen.clear();
        settling.clear();
        lost = most + 1;
        List<HopNode> open = new ArrayList<HopNode>();
        open.add(lead(height, vy, tops, fastest, keeps));
        int all = 0;
        int last = Math.min(most, effort.longest);
        for (int ticks = 1; ticks <= last && !open.isEmpty(); ticks++) {
            if (all > effort.nodes) {
                return Math.min(lost, ticks);
            }
            List<HopNode> next = new ArrayList<HopNode>();
            int at = ticks;
            for (HopNode from : open) {
                tree.grow(from, scene, to -> {
                    if (goesOn(from, to, at)) {
                        next.add(to);
                    }
                });
            }
            all += next.size();
            work += next.size();
            open = new ArrayList<HopNode>();
            for (HopNode to : next) {
                if (stopped.getAsBoolean()) {
                    return Math.min(lost, ticks);
                }
                if (!to.ground && (to.rung == null || to.rung == rung) || arrives(to, ticks)) {
                    open.add(to);
                }
            }
        }
        return lost;
    }

    private HopNode lead(double height, double vy, double[][] tops, double fastest, double keeps) {
        double[] hull = HopRects.hull(tops);
        FastPlayer middle = start.copy();
        middle.posX = (hull[0] + hull[1]) / 2.0;
        middle.posZ = (hull[2] + hull[3]) / 2.0;
        middle.motionX = 0.0;
        middle.motionZ = 0.0;
        double past = slips ? fastest / keeps : 0.0;
        double[] wide = {hull[0] - past, hull[1] + past, hull[2] - past, hull[3] + past};
        HopNode node = null;
        for (int i = 0; i <= BEFORE; i++) {
            HopNode next = new HopNode(node, i == 0 ? HopNode.Kind.START : rung == null ? HopNode.Kind.LAND : HopNode.Kind.SLIDE, height, vy, rung == null, pad, rung, new HopShade(i == BEFORE ? wide : hull, fastest));
            next.scene = scene;
            next.home = next;
            next.push = i == 1 ? ANYWHERE : fastest / keeps;
            next.drag = i == 1 ? 0.0 : keeps;
            node = next;
        }
        if (slips) {
            node.over = tops;
        } else {
            node.into = tops;
        }
        path = new HopPath(any -> scene, middle, goal, stopped);
        path.first = BEFORE;
        return node;
    }

    private boolean goesOn(HopNode from, HopNode to, int ticks) {
        if (to.caught || to.flow != null) {
            lost = Math.min(lost, ticks);
            return false;
        }
        if (to.ends || from.rung != null && from.rung != rung && to.rung != from.rung) {
            return false;
        }
        if (pad != null && to.ground && to.pad != null && to.pad.id == pad.id) {
            return false;
        }
        if (rung != null && to.rung == rung && (ticks > STAY || to.kind != HopNode.Kind.SLIDE)) {
            return false;
        }
        to.home = to;
        if (!to.ground && to.rung == null) {
            int left = hope.left(to);
            to.score = to.tick + left;
            if (ticks + left > most) {
                return false;
            }
        }
        return isNew(to);
    }

    private boolean arrives(HopNode to, int ticks) {
        if (to.rung == null) {
            test(to.pad.id, to, to.y, ticks, false);
            return false;
        }
        boolean slides = to.kind != HopNode.Kind.CLIMB;
        int held = 0;
        for (HopNode touch = to; touch.before.rung == to.rung; touch = touch.before) {
            held++;
        }
        if (!slides) {
            test("grips " + part(to, to.y), to, to.y, ticks, true);
        }
        if (held == 0) {
            double y = slides ? to.before.y : to.y;
            test(part(to, y), to, y, slides ? ticks - 1 : ticks, false);
        }
        return slides && held < GRIP && settling.merge(Arrays.<Object>asList(ticks, to.rung.id, to.kind, Math.floor(to.y * FINE)), 1, Integer::sum) <= FEW;
    }

    private static String part(HopNode node, double y) {
        return node.rung.id + " " + Math.floor(y * HopGuide.PARTS);
    }

    private void test(Object key, HopNode to, double y, int ticks, boolean grips) {
        int tried = found.getOrDefault(key, 0);
        if (tried < 0 || tried >= effort.tries || ticks + hope.left(to, y, grips) > most) {
            return;
        }
        work += TEST;
        boolean opens = effort == Effort.QUICK ? path.opens(to, null) : !path.isBlamed(to, false);
        found.put(key, opens ? -1 : tried + 1);
        if (opens || effort != Effort.QUICK && tried + 1 == effort.tries) {
            hope.arrived(to, y, ticks, grips);
        }
    }

    private boolean isNew(HopNode node) {
        List<HopNode> known = seen.computeIfAbsent(node.state(), key -> new ArrayList<HopNode>());
        int same = 0;
        for (HopNode other : known) {
            same += node.shade.inside(other.shade) ? 1 : 0;
        }
        known.add(node);
        return same < effort.twins;
    }
}
