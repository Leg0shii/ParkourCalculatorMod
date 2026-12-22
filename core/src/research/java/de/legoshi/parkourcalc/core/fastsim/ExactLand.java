package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactLand {

    private static final double SLOW = 0.005;
    private static final double SAME = 1.0e-6;
    private static final double RING = 0.3165;
    private static final double RING_HALF = 0.0108;
    private static final int TURNS = 12;
    private static final int LEAPS = 1;
    private static final int WALKS = 2;
    private static final double WALK = 0.1;
    private static final double WALK_AIR = 0.02F;
    private static final int MOST_CHOICES = 400;
    private static final double CLOSE = 1.0e-6;
    private static final int W = FastMovement.W;
    private static final int S = FastMovement.S;
    private static final int A = FastMovement.A;
    private static final int D = FastMovement.D;
    private static final int SPRINT = FastMovement.SPRINT;
    private static final int[] HELD = {0, W | SPRINT, W | A | SPRINT, W | D | SPRINT, W, W | A, A, S | A, S};
    private static final double[] NEAR = {0.0, 0.003, -0.003, 0.006, -0.006, 0.012, -0.012};
    private static final double[] ASIDE = {0.0, 0.1, -0.1, 1.0, -1.0, 4.0, -4.0};
    private static final double[] WIDE = {0.0, 2.0, -2.0, 5.0, -5.0, 10.0, -10.0, 16.0, -16.0, 25.0, -25.0, 50.0, -50.0, 90.0, -90.0, 135.0, -135.0, 180.0};

    static final class Move {
        final FastPlayer at;
        final Move from;
        final int keys;
        final float yaw;
        double room;
        double most;

        Move(FastPlayer at, Move from, int keys, float yaw) {
            this.at = at;
            this.from = from;
            this.keys = keys;
            this.yaw = yaw;
        }
    }

    private final FastPlayer start;
    private final ProofSearch.Goal goal;
    private final ExactLandWay way;
    private final ProofRules rules;
    private final Movement189 model;
    private final double[] radius;
    private final double[][] places;
    private Choice now;
    int choices;

    private static final class Choice {
        final int[][] rests;
        final int[] leaps;
        final double[] aimX;
        final double[] aimZ;
        double room;
        int tick = -1;
        int axis;

        Choice(int[][] rests, int[] leaps, double[] aimX, double[] aimZ) {
            this.rests = new int[][] {rests[0].clone(), rests[1].clone()};
            this.leaps = leaps.clone();
            this.aimX = aimX.clone();
            this.aimZ = aimZ.clone();
        }

        Choice copy() {
            return new Choice(rests, leaps, aimX, aimZ);
        }
    }
    int beam = Integer.getInteger("pkc.land.beam", 6);
    int solves;
    private ExactLandCone last;
    int played;
    int reached;
    double bestRoom;
    boolean say = Boolean.getBoolean("pkc.land.say");
    private double[] pushX = new double[0];
    private double[] pushZ = new double[0];

    ExactLand(ProofRules rules, FastPlayer start, ProofSearch.Goal goal, ExactLandWay way) {
        this.start = start;
        this.goal = goal;
        this.way = way;
        this.rules = rules;
        this.model = new Movement189(rules.worldAt(0));
        radius = new double[way.ticks()];
        now = new Choice(way.rests, new int[radius.length], new double[radius.length], new double[radius.length]);
        for (int t = 0; t < radius.length; t++) {
            ExactLandStep step = way.steps.get(t);
            radius[t] = step.crept ? 0.045 : step.push / 1.00006;
        }
        places = new double[radius.length][];
        for (int t = 0; t < radius.length; t++) {
            ProofTiles.Tile tile = rules.tile(way.nodes.get(t));
            double[] rows = way.steps.get(t).place;
            places[t] = new double[] {Math.max(rows[0], tile.x0), Math.min(rows[1], tile.x1), Math.max(rows[2], tile.z0), Math.min(rows[3], tile.z1)};
        }
    }

    double room(FastPlayer p, int from, double giveUpUnder) {
        int n = way.ticks() - from;
        ExactLandCone cone = new ExactLandCone(n);
        cone.start[0] = p.posX;
        cone.start[1] = p.posZ;
        cone.speed[0] = Math.abs(p.motionX) < SLOW ? 0.0 : p.motionX;
        cone.speed[1] = Math.abs(p.motionZ) < SLOW ? 0.0 : p.motionZ;
        cone.begin();
        for (int g = 0; g < n; g++) {
            int t = from + g;
            ExactLandStep step = way.steps.get(t);
            ExactLandStep last = g == 0 ? null : way.steps.get(t - 1);
            boolean leaps = now.leaps[t] == LEAPS;
            cone.radius[g] = leaps ? RING_HALF : now.leaps[t] == WALKS ? WALK : g == 0 ? able(p, t) : radius[t];
            if (g > 0 && now.leaps[t - 1] == WALKS) cone.radius[g] = Math.min(cone.radius[g], WALK_AIR);
            cone.centre[0][g] = leaps ? RING * now.aimX[t] : 0.0;
            cone.centre[1][g] = leaps ? RING * now.aimZ[t] : 0.0;
            for (int axis = 0; axis < 2; axis++) {
                cone.keep[axis][g] = kept(last, axis, t);
                cone.stop[axis][g] = last != null && !last.free(axis);
                if (cone.stop[axis][g]) cone.wall[axis][g] = last.stop[axis];
                int slides = way.slides[axis][t];
                double by = slides * step.clamp;
                cone.slide[axis][g] = last == null || way.slides[axis][t - 1] == 0 ? 0.0 : way.slides[axis][t - 1] * last.clamp;
                if (slides != 0) {
                    cone.row(g + 1, axis, true, -slides, -step.clamp);
                    if (g > 0 && !cone.stop[axis][g] && cone.slide[axis][g] == 0.0) {
                        box(cone, g, axis, moved(step.next, by), null);
                        if (step.free(axis)) box(cone, g, axis, moved(step.after, by), g + 1 < n ? moved(places[t + 1], by) : null);
                    }
                    continue;
                }
                box(cone, g + 1, axis, step.next, null);
                if (!step.free(axis)) continue;
                if (g + 1 < n) box(cone, g + 1, axis, step.after, places[t + 1]);
                if (step.clamp < ExactLandStep.FAR) {
                    cone.row(g + 1, axis, true, 1.0, step.clamp);
                    cone.row(g + 1, axis, true, -1.0, step.clamp);
                }
                double keep = step.keep[axis];
                int rest = now.rests[axis][t + 1];
                if (!step.crept && rest == ExactLandWay.RESTS) {
                    cone.row(g + 1, axis, true, 1.0, SLOW / keep);
                    cone.row(g + 1, axis, true, -1.0, SLOW / keep);
                } else if (rest == ExactLandWay.RISES) {
                    cone.row(g + 1, axis, true, -1.0, -SLOW / keep);
                } else if (rest == ExactLandWay.FALLS) {
                    cone.row(g + 1, axis, true, 1.0, -SLOW / keep);
                }
            }
        }
        ExactLandStep end = way.steps.get(way.ticks() - 1);
        double[] pad = {goal.minX, goal.maxX, goal.minZ, goal.maxZ};
        for (int axis = 0; axis < 2; axis++) if (end.free(axis) && way.slides[axis][way.ticks() - 1] == 0) box(cone, n, axis, pad, end.after);
        double room = cone.solve(giveUpUnder);
        last = cone;
        solves++;
        pushX = cone.thrust[0];
        pushZ = cone.thrust[1];
        return room;
    }

    private boolean turn(int from) {
        boolean turned = false;
        for (int g = 0; g < pushX.length; g++) {
            int t = from + g;
            if (now.leaps[t] != LEAPS) continue;
            double size = Math.hypot(pushX[g], pushZ[g]);
            double x = pushX[g] / size;
            double z = pushZ[g] / size;
            if (Math.abs(x - now.aimX[t]) + Math.abs(z - now.aimZ[t]) < 1.0e-3) continue;
            now.aimX[t] = x;
            now.aimZ[t] = z;
            turned = true;
        }
        return turned;
    }

    private void solve(Choice c, FastPlayer p, int from) {
        now = c;
        c.room = room(p, from, -1.0);
        for (int i = 0; i < TURNS && turn(from); i++) c.room = room(p, from, -1.0);
        c.tick = -1;
        for (int g = 0; g < pushX.length; g++) {
            int t = from + g;
            ExactLandStep step = way.steps.get(t);
            if (step.push > 0.2 && c.leaps[t] == 0 && Math.hypot(pushX[g], pushZ[g]) < RING - RING_HALF) {
                c.tick = t;
                c.axis = 2;
                return;
            }
            if (t + 1 == way.ticks()) return;
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis) || step.crept || way.slides[axis][t] != 0 || c.rests[axis][t + 1] != ExactLandWay.OPEN) continue;
                double speed = Math.abs(step.keep[axis] * last.moves()[axis][g + 1]);
                if (speed == 0.0 || speed >= SLOW - 1.0e-6) continue;
                c.tick = t + 1;
                c.axis = axis;
                return;
            }
        }
    }

    private void slide(Choice c, FastPlayer p, int from) {
        boolean better = true;
        while (better && c.room < 0.0) {
            better = false;
            for (int t = from; t < radius.length && c.room < 0.0; t++) {
                if (way.steps.get(t).clamp >= ExactLandStep.FAR) continue;
                for (int axis = 0; axis < 2; axis++) {
                    if (!way.steps.get(t).free(axis)) continue;
                    int was = way.slides[axis][t];
                    for (int side = -1; side <= 1; side++) {
                        if (side == was) continue;
                        double before = c.room;
                        way.slides[axis][t] = side;
                        solve(c, p, from);
                        if (c.room > before + 1.0e-7) {
                            was = side;
                            better = true;
                        } else {
                            way.slides[axis][t] = was;
                            c.room = before;
                        }
                    }
                }
            }
        }
        solve(c, p, from);
    }

    double settled(FastPlayer p, int from) {
        java.util.PriorityQueue<Choice> open = new java.util.PriorityQueue<Choice>((a, b) -> Double.compare(b.room, a.room));
        Choice first = now.copy();
        solve(first, p, from);
        slide(first, p, from);
        open.add(first);
        Choice best = first;
        for (choices = 0; choices < MOST_CHOICES && !open.isEmpty(); choices++) {
            Choice c = open.poll();
            best = c;
            if (c.tick < 0 || c.room < -1.0e-3) break;
            for (int k = c.axis == 2 ? LEAPS : ExactLandWay.RESTS; k <= (c.axis == 2 ? WALKS : ExactLandWay.FALLS); k++) {
                Choice next = c.copy();
                if (c.axis < 2) {
                    next.rests[c.axis][c.tick] = k;
                } else {
                    next.leaps[c.tick] = k;
                    if (k == LEAPS) {
                        now = c;
                        room(p, from, -1.0);
                        double size = Math.max(1.0e-9, Math.hypot(pushX[c.tick - from], pushZ[c.tick - from]));
                        next.aimX[c.tick] = pushX[c.tick - from] / size;
                        next.aimZ[c.tick] = pushZ[c.tick - from] / size;
                    }
                }
                solve(next, p, from);
                open.add(next);
            }
        }
        now = best;
        return room(p, from, -1.0);
    }

    private double able(FastPlayer p, int t) {
        if (p.onGround) return radius[t];
        return Math.min(radius[t], p.jumpMovementFactor);
    }

    private double kept(ExactLandStep last, int axis, int t) {
        if (last == null || !last.free(axis) || now.rests[axis][t] == ExactLandWay.RESTS) return 0.0;
        return last.crept ? 0.546 : last.keep[axis];
    }

    private static double[] moved(double[] rows, double by) {
        double[] out = rows.clone();
        for (int i = 0; i < 4; i++) out[i] -= by;
        return out;
    }

    private static void box(ExactLandCone cone, int state, int axis, double[] rows, double[] more) {
        double low = rows[2 * axis];
        double high = rows[2 * axis + 1];
        if (more != null) {
            low = Math.max(low, more[2 * axis]);
            high = Math.min(high, more[2 * axis + 1]);
        }
        if (low > -1.0e8) cone.row(state, axis, false, -1.0, -low);
        if (high < 1.0e8) cone.row(state, axis, false, 1.0, high);
    }

    String why() {
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < last.rows; r++) {
            if (last.weight[r] < 0.02) continue;
            int g = last.tick[r];
            int axis = last.axis[r];
            out.append(String.format(Locale.ROOT, " [%d %s %s %s %.4f x%.3f]", g, axis == 0 ? "x" : "z", last.onMove[r] ? "move" : "place", last.sign[r] > 0 ? "<" : ">", last.sign[r] * last.limit[r], last.weight[r]));
        }
        for (int t = 0; t < radius.length; t++) for (int axis = 0; axis < 2; axis++) if (way.slides[axis][t] != 0) out.append(" slide ").append(t).append(axis == 0 ? "x" : "z").append(way.slides[axis][t]);
        return out.toString();
    }

    double[] plan(int g) {
        return new double[] {pushX[g], pushZ[g]};
    }

    private boolean fits(FastPlayer q, int t) {
        if (t == way.ticks()) return true;
        ProofNode node = way.nodes.get(t);
        ExactLandStep step = way.steps.get(t - 1);
        if (q.posY != node.y || q.motionY != node.vy || q.onGround != node.ground || !node.carries(q)) return false;
        for (int axis = 0; axis < 2; axis++) {
            double at = axis == 0 ? q.posX : q.posZ;
            if (!step.free(axis) && (Math.abs(at - step.stop[axis]) > SAME || (axis == 0 ? q.motionX : q.motionZ) != 0.0)) return false;
            if (at < step.after[2 * axis] - SAME || at > step.after[2 * axis + 1] + SAME) return false;
        }
        return rules.inTile(node, q);
    }

    private List<Move> tries(Move from, int t) {
        List<Move> out = new ArrayList<Move>();
        FastPlayer p = from.at;
        ExactLandStep step = way.steps.get(t);
        double ux = pushX[0];
        double uz = pushZ[0];
        if (!step.free(0) || !step.free(1)) {
            double r = radius[t];
            if (!step.free(0) && step.free(1)) ux = Math.copySign(Math.sqrt(Math.max(0.0, r * r - uz * uz)), step.stop[0] - p.posX - p.motionX);
            else if (!step.free(1) && step.free(0)) uz = Math.copySign(Math.sqrt(Math.max(0.0, r * r - ux * ux)), step.stop[1] - p.posZ - p.motionZ);
            else {
                ux = Math.copySign(r, step.stop[0] - p.posX - p.motionX);
                uz = Math.copySign(r, step.stop[1] - p.posZ - p.motionZ);
            }
        }
        double size = Math.hypot(ux, uz);
        double wanted = Math.toDegrees(Math.atan2(-ux, uz));
        for (int held : HELD) {
            for (int more = 0; more < (p.onGround ? 4 : 2); more++) {
                int creep = more & 1;
                boolean leaps = more > 1;
                int keys = held | (creep == 1 ? FastMovement.SNEAK : 0) | (leaps ? FastMovement.JUMP : 0);
                if (held == 0 && creep == 1 && !p.onGround) continue;
                FastPlayer q = p.copy();
                model.world(rules.worldAt(t));
                model.tick(q, keys);
                double f = q.moveForward * 0.98F;
                double s = q.moveStrafe * 0.98F;
                double base = p.onGround ? ground(p, q, t) : p.jumpMovementFactor;
                double length = f * f + s * s;
                double ahead = 0.0;
                double left = 0.0;
                if (length >= 1.0e-4) {
                    double scale = base / Math.max(1.0, Math.sqrt(length));
                    ahead = f * scale;
                    left = s * scale;
                }
                if (leaps && q.sprinting) ahead += 0.2F;
                double ring = Math.hypot(ahead, left);
                if (ring < 1.0e-6) {
                    add(out, q, from, keys, t);
                    continue;
                }
                double lean = Math.toDegrees(Math.atan2(left, ahead));
                double turn = wanted + lean;
                boolean close = Math.abs(ring - size) < 0.02 * ring;
                for (double off : NEAR) play(out, from, keys, turn + off, t);
                if (!close) {
                    for (double off : WIDE) if (off != 0.0) play(out, from, keys, turn + off, t);
                    if (Math.abs(ux) < ring) {
                        double rest = Math.sqrt(ring * ring - ux * ux);
                        side(out, from, keys, lean, ux, rest, t);
                        side(out, from, keys, lean, ux, -rest, t);
                    }
                    if (Math.abs(uz) < ring) {
                        double rest = Math.sqrt(ring * ring - uz * uz);
                        side(out, from, keys, lean, rest, uz, t);
                        side(out, from, keys, lean, -rest, uz, t);
                    }
                }
            }
        }
        return out;
    }

    private void side(List<Move> out, Move from, int keys, double lean, double x, double z, int t) {
        double turn = Math.toDegrees(Math.atan2(-x, z)) + lean;
        for (double off : ASIDE) play(out, from, keys, turn + off, t);
    }

    private double ground(FastPlayer p, FastPlayer q, int t) {
        FastWorld world = rules.worldAt(t);
        double keep = world.at(ProofRules.floor(p.posX), ProofRules.floor(p.minY) - 1, ProofRules.floor(p.posZ)).slipperiness * 0.91F;
        return 0.1 * (q.sprinting ? 1.3 : 1.0) * 0.16277136 / (keep * keep * keep);
    }

    private void play(List<Move> out, Move from, int keys, double yaw, int t) {
        FastPlayer q = from.at.copy();
        double near = yaw - 360.0 * Math.rint((yaw - from.yaw) / 360.0);
        q.yaw = (float) near;
        model.tick(q, keys);
        add(out, q, from, keys, t);
    }

    private void add(List<Move> out, FastPlayer q, Move from, int keys, int t) {
        played++;
        if (fits(q, t + 1)) out.add(new Move(q, from, keys, q.yaw));
    }

    private boolean lands(FastPlayer p) {
        ProofSearch.Goal g = goal;
        return p.onGround && Math.abs(p.posY - g.y) < ExactCase.GOAL_TOLERANCE && p.posX >= g.minX && p.posX <= g.maxX && p.posZ >= g.minZ && p.posZ <= g.maxZ;
    }

    List<Move> land(double least) {
        List<Move> layer = new ArrayList<Move>();
        Move first = new Move(start.copy(), null, 0, start.yaw);
        first.room = settled(first.at, 0);
        layer.add(first);
        int n = way.ticks();
        for (int t = 0; t < n; t++) {
            List<Move> next = new ArrayList<Move>();
            int tried = 0;
            List<Move> waiting = new ArrayList<Move>();
            for (Move m : layer) {
                double own = room(m.at, t, -1.0);
                double[][] pull = last.pulls();
                double[] wanted = {pushX[0], pushZ[0]};
                double vx = Math.abs(m.at.motionX) < SLOW ? 0.0 : m.at.motionX;
                double vz = Math.abs(m.at.motionZ) < SLOW ? 0.0 : m.at.motionZ;
                boolean freeX = way.steps.get(t).free(0);
                boolean freeZ = way.steps.get(t).free(1);
                for (Move q : tries(m, t)) {
                    if (t + 1 == n) {
                        if (lands(q.at)) return chain(q);
                        continue;
                    }
                    q.most = own;
                    if (freeX) q.most += pull[0][0] * (q.at.posX - m.at.posX - vx - wanted[0]);
                    if (freeZ) q.most += pull[1][0] * (q.at.posZ - m.at.posZ - vz - wanted[1]);
                    waiting.add(q);
                }
            }
            tried = waiting.size();
            waiting.sort((a, b) -> Double.compare(b.most, a.most));
            for (Move q : waiting) {
                double bar = next.size() < beam ? least : Math.max(least, next.get(beam - 1).room);
                if (q.most < bar + (next.size() < beam ? 0.0 : CLOSE)) break;
                if (known(next, q)) continue;
                q.room = room(q.at, t + 1, bar);
                if (q.room < bar) continue;
                int at = next.size();
                while (at > 0 && next.get(at - 1).room < q.room) at--;
                next.add(at, q);
            }
            if (say && next.isEmpty() && t + 1 < n) lost(layer, t);
            layer = new ArrayList<Move>(next.subList(0, Math.min(beam, next.size())));
            reached = t + 1;
            bestRoom = layer.isEmpty() ? Double.NaN : layer.get(0).room;
            if (say) System.out.println(String.format(Locale.ROOT, "LAND %d fits %d kept %d room %.6f %s", t + 1, tried, layer.size(), bestRoom,
                    layer.isEmpty() ? "" : layer.get(0).keys + " " + layer.get(0).yaw));
            if (layer.isEmpty()) return null;
        }
        return null;
    }

    private static boolean known(List<Move> list, Move q) {
        for (Move o : list) {
            if (Math.abs(o.at.posX - q.at.posX) + Math.abs(o.at.posZ - q.at.posZ) + Math.abs(o.at.motionX - q.at.motionX) + Math.abs(o.at.motionZ - q.at.motionZ) < 1.0e-7
                    && o.at.sprinting == q.at.sprinting) return true;
        }
        return false;
    }

    private void lost(List<Move> layer, int t) {
        for (Move m : layer) {
            room(m.at, t, -1.0);
            System.out.println("LOST from " + m.at.describe() + " plan " + pushX[0] + " " + pushZ[0] + " size " + Math.hypot(pushX[0], pushZ[0]));
            ProofNode want = way.nodes.get(Math.min(t + 1, way.ticks() - 1));
            System.out.println("  wanted y " + want.y + " vy " + want.vy + " ground " + want.ground + " gait " + want.gait + " tile " + rules.tile(want));
            for (int keys : HELD) for (int k = 0; k < 4; k++) {
                FastPlayer q = m.at.copy();
                model.world(rules.worldAt(t));
                q.yaw = (float) (m.yaw + 90 * k);
                model.tick(q, keys);
                System.out.println("  keys " + keys + " turn " + k + " to " + q.describe() + " gait " + ProofNode.gait(q) + " carries " + want.carries(q) + " tile " + rules.inTile(want, q));
            }
            for (Move q : tries(m, t)) System.out.println(String.format(Locale.ROOT, "  keys %d yaw %.4f moved %.5f %.5f room %.5f", q.keys, q.yaw, q.at.posX - m.at.posX, q.at.posZ - m.at.posZ, room(q.at, t + 1, -1.0)));
            return;
        }
    }

    private static List<Move> chain(Move last) {
        List<Move> out = new ArrayList<Move>();
        for (Move m = last; m.from != null; m = m.from) out.add(0, m);
        return out;
    }

    private void check(List<FastPlayer> path) {
        for (int t = 0; t < way.ticks(); t++) {
            FastPlayer p = path.get(t);
            FastPlayer q = path.get(t + 1);
            ExactLandStep step = way.steps.get(t);
            double vx = Math.abs(p.motionX) < SLOW ? 0.0 : p.motionX;
            double vz = Math.abs(p.motionZ) < SLOW ? 0.0 : p.motionZ;
            double ux = q.posX - p.posX - vx;
            double uz = q.posZ - p.posZ - vz;
            double size = Math.hypot(step.free(0) ? ux : 0.0, step.free(1) ? uz : 0.0);
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "CHECK %d push %.5f of %.5f u %.5f %.5f", t, size, radius[t], ux, uz));
            if (size > step.push) line.append(" OVER");
            if (vx != p.motionX || vz != p.motionZ) line.append(" SLOW ").append(p.motionX).append(' ').append(p.motionZ);
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis)) continue;
                double at = axis == 0 ? q.posX : q.posZ;
                double left = Math.min(Math.min(at - step.next[2 * axis], step.next[2 * axis + 1] - at), Math.min(at - step.after[2 * axis], step.after[2 * axis + 1] - at));
                if (t + 1 < way.ticks()) left = Math.min(left, Math.min(at - places[t + 1][2 * axis], places[t + 1][2 * axis + 1] - at));
                if (left < 0.005) line.append(String.format(Locale.ROOT, " axis %d left %.6f", axis, left));
            }
            System.out.println(line);
        }
    }

    static ProofSearch.Goal goal(de.legoshi.parkourcalc.core.sim.AABB box) {
        return new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, System.getProperty("pkc.proof.route"));
        int n = path.size() - 1;
        System.out.println("PATH " + n + " lands " + ProofMain.goalHolds(p.goal.region(), path.get(n)) + " " + path.get(n).onGround);
        ProofRules rules = ExactLandWay.rules(p, path);
        ExactLandWay way = ExactLandWay.along(rules, path);
        if (way == null) return;
        ExactLand land = new ExactLand(rules, path.get(0), goal(p.goal.region()), way);
        for (int t = 0; t < n; t++) {
            ExactLandStep s = way.steps.get(t);
            FastPlayer q = path.get(t + 1);
            if (land.say) System.out.println(String.format(Locale.ROOT, "STEP %d push %.4f stop %s keep %.3f clamp %.2f crept %s place %s next %s after %s", t, s.push, java.util.Arrays.toString(s.stop), s.keep[0],
                    s.clamp, s.crept, java.util.Arrays.toString(s.place), java.util.Arrays.toString(s.next), java.util.Arrays.toString(s.after)));
        }
        if (land.say) land.check(path);
        long before = System.nanoTime();
        double room = land.room(path.get(0), 0, -1.0);
        System.out.println(String.format(Locale.ROOT, "SETTLED %.6f choices %d open %d", land.settled(path.get(0), 0), land.choices, land.now.tick));
        System.out.println(String.format(Locale.ROOT, "ROOM %.6f bound %.6f steps %d in %.2f ms", room, land.last.bound, land.last.steps, (System.nanoTime() - before) / 1e6));
        before = System.nanoTime();
        if (Boolean.getBoolean("pkc.land.only")) return;
        List<Move> out = land.land(-1.0e-4);
        System.out.println(String.format(Locale.ROOT, "LANDED %s reached %d of %d room %.6f solves %d played %d seconds %.2f", out != null, land.reached, n, land.bestRoom, land.solves,
                land.played, (System.nanoTime() - before) / 1e9));
        if (out != null) for (Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
