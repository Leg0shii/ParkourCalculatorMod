package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Ledge;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class RouteOrderReach {

    private static final double TINY = 1.0e-6;
    private static final double STILL = 0.005;
    private static final double STEADY = 2.0e-5;
    private static final double SEEN = 1.0e-4;
    private static final double WET = 0.299;
    private static final double TOUCH = 0.03;
    private static final double SLOWED = 0.02;
    private static final double FAR = 0.8;
    private static final double TALL = 1.8;
    private static final double HALF = 0.30000001192092896;
    private static final double INPUT = 0.98;
    private static final double SNEAKS = 0.3;
    private static final double SMOOTH = 1.0e-4;
    private static final double FAINT = 1.0e-4;
    private static final double[] SOFT = {1.0e-1, 1.0e-2, 1.0e-3, 1.0e-4, 1.0e-5, 1.0e-6};
    private static final int STEPS = 14;
    private static final int HALVES = 24;

    private final FastWorld[] worlds;
    private final FastPlayer[] at;
    private final int[] keys;
    private final float[] yaws;
    private final int length;
    private final double rim;
    private final boolean stops;
    private final double[][] loses;
    private final boolean keeps;
    private final double[] lostX;
    private final double[] lostZ;
    private final double[] push;
    private final double[] off;
    private final double[] nowX;
    private final double[] nowZ;
    private final double[] wallX;
    private final double[] wallZ;
    private final double[][] gainX;
    private final double[][] gainZ;
    private final List<Bar> bars = new ArrayList<Bar>();
    private final double[] toX;
    private final double[] toZ;
    double room;

    private static final class Bar {
        final double[] byX;
        final double[] byZ;
        double left;

        private Bar(double[] byX, double[] byZ, double left) {
            this.byX = byX;
            this.byZ = byZ;
            this.left = left;
        }
    }

    RouteOrderReach(FastWorld[] worlds, FastPlayer[] at, int[] keys, float[] yaws, int length, double rim, boolean stops, double[][] loses, boolean keeps) {
        this.stops = stops;
        this.loses = loses;
        this.keeps = keeps;
        this.lostX = new double[length];
        this.lostZ = new double[length];
        this.rim = rim;
        this.worlds = worlds;
        this.at = at;
        this.keys = keys;
        this.yaws = yaws;
        this.length = length;
        this.push = new double[length];
        this.off = new double[length];
        this.nowX = new double[length];
        this.nowZ = new double[length];
        this.wallX = new double[length];
        this.wallZ = new double[length];
        this.gainX = new double[length][];
        this.gainZ = new double[length][];
        this.toX = new double[length];
        this.toZ = new double[length];
        double[] dragX = new double[length];
        double[] dragZ = new double[length];
        for (int t = 0; t < length; t++) {
            reads(t, dragX, dragZ);
        }
        for (int t = 0; t < length; t++) {
            gainX[t] = gains(t, dragX, wallX, lostX);
            gainZ[t] = gains(t, dragZ, wallZ, lostZ);
        }
        for (int k = 1; k <= length; k++) {
            stands(k);
            soaks(k);
            climbs(k);
            beside(k);
        }
        for (int t = 0; t < length; t++) {
            meets(t, wallX, dragX, true);
            meets(t, wallZ, dragZ, false);
        }
        for (int t = 1; t < length && loses != null; t++) {
            slows(t, loses[0][t], keeps, dragX, true);
            slows(t, loses[1][t], keeps, dragZ, false);
        }
        bars.removeIf(bar -> most(bar) == 0.0);
        for (Bar bar : bars) {
            bar.left += used(bar) - freed(bar);
        }
    }

    private void slows(int t, double lost, boolean keeps, double[] drag, boolean alongX) {
        if (lost == 0.0) {
            return;
        }
        double speed = alongX ? at[t].motionX : at[t].motionZ;
        double side = Math.signum(lost);
        double[] by = new double[length];
        double[] back = new double[length];
        for (int from = 0; from < t; from++) {
            double[] far = alongX ? gainX[from] : gainZ[from];
            by[from] = (far[t] - (from < t - 1 ? far[t - 1] : 0.0)) * drag[t - 1] * (keeps ? 1.0 : -side);
            back[from] = -by[from];
        }
        double[] none = new double[length];
        if (!keeps) {
            bars.add(new Bar(alongX ? by : none, alongX ? none : by, side * speed - STILL - STEADY));
            return;
        }
        bars.add(new Bar(alongX ? by : none, alongX ? none : by, STILL - STEADY - speed));
        bars.add(new Bar(alongX ? back : none, alongX ? none : back, STILL - STEADY + speed));
    }

    private void meets(int t, double[] wall, double[] drag, boolean alongX) {
        if (wall[t] == 0.0) {
            return;
        }
        double[] by = new double[length];
        for (int from = 0; from < t; from++) {
            double[] far = alongX ? gainX[from] : gainZ[from];
            by[from] = -wall[t] * (far[t] + (far[t] - (t - 1 > from ? far[t - 1] : 0.0)) * drag[t - 1]);
        }
        by[t] = -wall[t];
        FastPlayer p = at[t];
        double push = this.push[t] * (alongX ? nowX[t] : nowZ[t]);
        double beyond = alongX ? p.posX + p.motionX + push - at[t + 1].posX : p.posZ + p.motionZ + push - at[t + 1].posZ;
        double left = wall[t] * beyond;
        left -= Math.min(rim, left / 2.0);
        if (left > 0.0) {
            bars.add(alongX ? new Bar(by, new double[length], left) : new Bar(new double[length], by, left));
        }
    }

    private Bar bar(int k, double alongX, double alongZ, double left) {
        double[] byX = new double[length];
        double[] byZ = new double[length];
        for (int t = 0; t < k; t++) {
            byX[t] = alongX * gainX[t][k];
            byZ[t] = alongZ * gainZ[t][k];
        }
        return new Bar(byX, byZ, left);
    }

    private void beside(int k) {
        FastPlayer p = at[k];
        double[] free = {p.posX - FAR, p.posX + FAR, p.posZ - FAR, p.posZ + FAR};
        int y = (int) Math.floor(p.posY);
        for (int x = (int) Math.floor(p.posX) - 1; x <= Math.floor(p.posX) + 1; x++) {
            for (int z = (int) Math.floor(p.posZ) - 1; z <= Math.floor(p.posZ) + 1; z++) {
                for (int h = y - 1; h <= y + 2; h++) {
                    BlockKind kind = worlds[k - 1].at(x, h, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        narrows(p, kind.boxes, 6 * i, x, h, z, free);
                    }
                }
            }
        }
        if (wallX[k - 1] == 0.0 && free[1] < p.posX + FAR) {
            bars.add(bar(k, 1.0, 0.0, free[1] - rim - p.posX));
        }
        if (wallX[k - 1] == 0.0 && free[0] > p.posX - FAR) {
            bars.add(bar(k, -1.0, 0.0, p.posX - free[0] - rim));
        }
        if (wallZ[k - 1] == 0.0 && free[3] < p.posZ + FAR) {
            bars.add(bar(k, 0.0, 1.0, free[3] - rim - p.posZ));
        }
        if (wallZ[k - 1] == 0.0 && free[2] > p.posZ - FAR) {
            bars.add(bar(k, 0.0, -1.0, p.posZ - free[2] - rim));
        }
    }

    private static void narrows(FastPlayer p, double[] box, int i, int x, int y, int z, double[] free) {
        if (y + box[i + 1] > p.posY + TALL - TINY || y + box[i + 4] < p.posY + TINY) {
            return;
        }
        double lowX = x + box[i] - HALF;
        double highX = x + box[i + 3] + HALF;
        double lowZ = z + box[i + 2] - HALF;
        double highZ = z + box[i + 5] + HALF;
        boolean overX = p.posX > lowX + TINY && p.posX < highX - TINY;
        boolean overZ = p.posZ > lowZ + TINY && p.posZ < highZ - TINY;
        double besideX = Math.max(lowX - p.posX, p.posX - highX);
        double besideZ = Math.max(lowZ - p.posZ, p.posZ - highZ);
        boolean apart = !overX && !overZ;
        if (overZ && !overX || apart && besideX >= besideZ) {
            free[1] = p.posX <= lowX + TINY ? Math.min(free[1], lowX) : free[1];
            free[0] = p.posX >= highX - TINY ? Math.max(free[0], highX) : free[0];
        }
        if (overX && !overZ || apart && besideX < besideZ) {
            free[3] = p.posZ <= lowZ + TINY ? Math.min(free[3], lowZ) : free[3];
            free[2] = p.posZ >= highZ - TINY ? Math.max(free[2], highZ) : free[2];
        }
    }

    private void climbs(int k) {
        FastPlayer p = at[k];
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        if (k < length && !p.onGround && worlds[k - 1].at(x, (int) Math.floor(p.posY), z).has(BlockKind.LADDER)) {
            box(k, x + rim, x + 1.0 - rim, z + rim, z + 1.0 - rim);
        }
    }

    private void reads(int t, double[] dragX, double[] dragZ) {
        FastPlayer a = at[t];
        FastPlayer b = at[t + 1];
        lostX[t] = a.motionX - speed(a.motionX);
        lostZ[t] = a.motionZ - speed(a.motionZ);
        double goesX = b.posX - a.posX;
        double goesZ = b.posZ - a.posZ;
        double slow = a.onGround ? MovementRules.AIR_DRAG * 0.6 : b.inWater ? MovementRules.WATER_DRAG : MovementRules.AIR_DRAG;
        wallX[t] = b.collidedHorizontally && b.motionX == 0.0 ? 1.0 : 0.0;
        wallZ[t] = b.collidedHorizontally && b.motionZ == 0.0 ? 1.0 : 0.0;
        dragX[t] = Math.abs(goesX) > SEEN * 100.0 && b.motionX != 0.0 ? b.motionX / goesX : slow;
        dragZ[t] = Math.abs(goesZ) > SEEN * 100.0 && b.motionZ != 0.0 ? b.motionZ / goesZ : slow;
        int ahead = ((keys[t] & FastMovement.W) != 0 ? 1 : 0) - ((keys[t] & FastMovement.S) != 0 ? 1 : 0);
        int left = ((keys[t] & FastMovement.A) != 0 ? 1 : 0) - ((keys[t] & FastMovement.D) != 0 ? 1 : 0);
        if (ahead == 0 && left == 0) {
            return;
        }
        off[t] = Angles.deg(StrictMath.atan2(left, ahead));
        double angle = Angles.rad(yaws[t] - off[t]);
        nowX[t] = -StrictMath.sin(angle);
        nowZ[t] = StrictMath.cos(angle);
        push[t] = (at[t].onGround ? MovementRules.SPRINT_AIR_PUSH : SLOWED) * Math.min(1.0, INPUT * Far.of(ahead, left) * ((keys[t] & FastMovement.SNEAK) != 0 ? SNEAKS : 1.0));
        double pushX = goesX - speed(a.motionX);
        double pushZ = goesZ - speed(a.motionZ);
        double much = Far.of(pushX, pushZ);
        if (!b.collidedHorizontally && much > SEEN) {
            push[t] = much;
            nowX[t] = pushX / much;
            nowZ[t] = pushZ / much;
            off[t] = yaws[t] - Angles.deg(StrictMath.atan2(-pushX, pushZ));
        }
        wallX[t] *= side(a.motionX + push[t] * nowX[t], goesX);
        wallZ[t] *= side(a.motionZ + push[t] * nowZ[t], goesZ);
    }

    private static double speed(double v) {
        return Math.abs(v) < STILL ? 0.0 : v;
    }

    private static double side(double wished, double went) {
        return Math.abs(wished - went) < TINY ? 0.0 : Math.signum(wished - went);
    }

    private double[] gains(int from, double[] drag, double[] wall, double[] lost) {
        double[] out = new double[length + 1];
        double far = wall[from] != 0.0 ? 0.0 : 1.0;
        double speed = far * drag[from];
        out[from + 1] = far;
        for (int t = from + 1; t < length; t++) {
            if (wall[t] != 0.0) {
                return out;
            }
            speed = stops && lost[t] != 0.0 ? 0.0 : speed;
            far += speed;
            speed *= drag[t];
            out[t + 1] = far;
        }
        return out;
    }

    private void stands(int k) {
        if (!at[k].onGround || k == 1) {
            return;
        }
        FastPlayer before = at[k - 1].copy();
        before.posY = at[k].posY;
        double[] top = Ledge.under(worlds[k - 1], before, before);
        if (top != null) {
            box(k - 1, top[0] + rim, top[1] - rim, top[2] + rim, top[3] - rim);
        }
    }

    private void box(int k, double lowX, double highX, double lowZ, double highZ) {
        FastPlayer p = at[k];
        bars.add(bar(k, 1.0, 0.0, highX - p.posX));
        bars.add(bar(k, -1.0, 0.0, p.posX - lowX));
        bars.add(bar(k, 0.0, 1.0, highZ - p.posZ));
        bars.add(bar(k, 0.0, -1.0, p.posZ - lowZ));
    }

    private void soaks(int k) {
        FastPlayer p = at[k];
        if (!p.inWater) {
            return;
        }
        int x = (int) Math.floor(p.posX);
        int z = (int) Math.floor(p.posZ);
        double lowX = Double.POSITIVE_INFINITY;
        double highX = Double.NEGATIVE_INFINITY;
        double lowZ = lowX;
        double highZ = highX;
        for (int wx = x - 1; wx <= x + 1; wx++) {
            for (int wz = z - 1; wz <= z + 1; wz++) {
                if (wet(k, wx, p.posY, wz) && p.posX > wx - WET && p.posX < wx + 1.0 + WET && p.posZ > wz - WET && p.posZ < wz + 1.0 + WET) {
                    lowX = Math.min(lowX, wx - WET);
                    highX = Math.max(highX, wx + 1.0 + WET);
                    lowZ = Math.min(lowZ, wz - WET);
                    highZ = Math.max(highZ, wz + 1.0 + WET);
                }
            }
        }
        if (lowX < highX) {
            box(k, lowX, highX, lowZ, highZ);
        }
    }

    private boolean wet(int k, int x, double y, int z) {
        for (int h = (int) Math.floor(y + 0.4); h <= (int) Math.floor(y + 1.4); h++) {
            if (worlds[k - 1].at(x, h, z).has(BlockKind.WATER)) {
                return true;
            }
        }
        return false;
    }

    private double most(Bar bar) {
        double out = 0.0;
        for (int t = 0; t < length; t++) {
            out += push[t] * (Math.abs(bar.byX[t]) + Math.abs(bar.byZ[t]));
        }
        return out;
    }

    private double freed(Bar bar) {
        double out = 0.0;
        for (int t = 0; t < length && !stops; t++) {
            out += bar.byX[t] * (lostX[t] - (loses == null || !keeps ? 0.0 : loses[0][t])) + bar.byZ[t] * (lostZ[t] - (loses == null || !keeps ? 0.0 : loses[1][t]));
        }
        return out;
    }

    private double used(Bar bar) {
        double out = 0.0;
        for (int t = 0; t < length; t++) {
            out += push[t] * (bar.byX[t] * nowX[t] + bar.byZ[t] * nowZ[t]);
        }
        return out;
    }

    float[] towards(double lowX, double highX, double lowZ, double highZ) {
        FastPlayer p = at[length];
        double centreX = (lowX + highX) / 2.0 - p.posX;
        double centreZ = (lowZ + highZ) / 2.0 - p.posZ;
        Bar wishX = bar(length, Math.signum(centreX), 0.0, Math.max(lowX - p.posX, p.posX - highX));
        Bar wishZ = bar(length, 0.0, Math.signum(centreZ), Math.max(lowZ - p.posZ, p.posZ - highZ));
        wishX.left += used(wishX) - freed(wishX);
        wishZ.left += used(wishZ) - freed(wishZ);
        double[] by = solved(wishX, wishZ);
        room = value(by, 0.0, wishX, wishZ);
        float[] out = yaws.clone();
        for (int t = 0; t < length; t++) {
            double far = Far.of(toX[t], toZ[t]);
            if (push[t] == 0.0 || far < TINY * TINY || far < TINY && wallX[t] == 0.0 && wallZ[t] == 0.0) {
                continue;
            }
            boolean leans = wallX[t] == 0.0 != (wallZ[t] == 0.0);
            double much = leans ? Math.sqrt(far * far + SMOOTH * SMOOTH) : far;
            double x = wallX[t] == 0.0 ? toX[t] / much : wallX[t] * Math.max(TOUCH, leans ? rest(toZ[t] / much) : wallX[t] * toX[t] / far);
            double z = wallZ[t] == 0.0 ? toZ[t] / much : wallZ[t] * Math.max(TOUCH, leans ? rest(toX[t] / much) : wallZ[t] * toZ[t] / far);
            out[t] = (float) (Angles.deg(StrictMath.atan2(-x, z)) + off[t]);
        }
        return out;
    }

    private static double rest(double along) {
        return Math.sqrt(Math.max(0.0, 1.0 - along * along));
    }

    private double[] solved(Bar wishX, Bar wishZ) {
        int size = bars.size() + 1;
        double[] by = new double[size];
        Arrays.fill(by, 0.05);
        by[0] = 0.5;
        double[][] rowsX = new double[length][];
        double[][] rowsZ = new double[length][];
        for (int t = 0; t < length; t++) {
            if (push[t] > 0.0) {
                rowsX[t] = new double[size];
                rowsZ[t] = new double[size];
                rows(t, wishX, wishZ, rowsX[t], rowsZ[t]);
            }
        }
        double[] slope = new double[size];
        double[] move = new double[size];
        double[] tried = new double[size];
        double[] free = new double[size];
        double[] pairs = new double[4 * length];
        double[][] lines = new double[size][2 * length];
        double[][] knit = new double[2 * length][2 * length];
        double[] at = new double[2 * length];
        int[] upto = new int[length + 1];
        int[] ends = ends(rowsX, rowsZ, size);
        for (double soft : SOFT) {
            for (int step = 0; step < STEPS; step++) {
                double value = value(by, soft, wishX, wishZ);
                slopes(by, soft, wishX, wishZ, rowsX, rowsZ, slope, free);
                int count = pairs(free, rowsX, rowsZ, pairs, upto);
                lines(pairs, upto, rowsX, rowsZ, lines);
                solve(free, lines, ends, upto, count, slope, knit, at, move);
                double fall = 0.0;
                double part = 1.0;
                for (int k = 0; k < size; k++) {
                    fall += move[k] * slope[k];
                    part = move[k] < 0.0 ? Math.min(part, -0.95 * by[k] / move[k]) : k == 0 && move[k] > 0.0 ? Math.min(part, 0.95 * (1.0 - by[k]) / move[k]) : part;
                }
                boolean gains = false;
                for (int cut = 0; cut < HALVES && !gains; cut++) {
                    for (int k = 0; k < size; k++) {
                        tried[k] = by[k] + part * move[k];
                    }
                    gains = value(tried, soft, wishX, wishZ) <= value + 1.0e-4 * part * fall;
                    part /= 2.0;
                }
                if (!gains) {
                    break;
                }
                double[] spent = by;
                by = tried;
                tried = spent;
                if (-fall < soft * 1.0e-2) {
                    break;
                }
            }
        }
        return by;
    }

    private void pulls(double[] by, Bar wishX, Bar wishZ) {
        for (int t = 0; t < length; t++) {
            toX[t] = by[0] * wishX.byX[t];
            toZ[t] = (1.0 - by[0]) * wishZ.byZ[t];
        }
        for (int k = 1; k < by.length; k++) {
            Bar bar = bars.get(k - 1);
            takes(toX, bar.byX, by[k], 0, length);
            takes(toZ, bar.byZ, by[k], 0, length);
        }
    }

    private static void takes(double[] from, double[] line, double times, int first, int end) {
        for (int j = first; j < end; j++) {
            from[j] -= times * line[j];
        }
    }

    private double value(double[] by, double soft, Bar wishX, Bar wishZ) {
        pulls(by, wishX, wishZ);
        double out = -by[0] * wishX.left - (1.0 - by[0]) * wishZ.left;
        for (int t = 0; t < length; t++) {
            out += push[t] * Math.sqrt(toX[t] * toX[t] + toZ[t] * toZ[t] + SMOOTH * SMOOTH);
        }
        for (int k = 1; k < by.length; k++) {
            out += by[k] * bars.get(k - 1).left;
        }
        if (soft > 0.0) {
            out -= soft * Math.log(1.0 - by[0]);
            for (double each : by) {
                out -= soft * Math.log(each);
            }
        }
        return out;
    }

    private void slopes(double[] by, double soft, Bar wishX, Bar wishZ, double[][] rowsX, double[][] rowsZ, double[] slope, double[] free) {
        int size = by.length;
        slope[0] = wishZ.left - wishX.left + soft / (1.0 - by[0]) - soft / by[0];
        free[0] = 1.0 / (soft / ((1.0 - by[0]) * (1.0 - by[0])) + soft / (by[0] * by[0]));
        for (int k = 1; k < size; k++) {
            slope[k] = bars.get(k - 1).left - soft / by[k];
            free[k] = by[k] * by[k] / soft;
        }
        for (int t = 0; t < length; t++) {
            if (push[t] > 0.0) {
                double far = push[t] / Math.sqrt(toX[t] * toX[t] + toZ[t] * toZ[t] + SMOOTH * SMOOTH);
                takes(slope, rowsX[t], -far * toX[t], 0, size);
                takes(slope, rowsZ[t], -far * toZ[t], 0, size);
            }
        }
    }

    private void rows(int t, Bar wishX, Bar wishZ, double[] rowX, double[] rowZ) {
        rowX[0] = wishX.byX[t];
        rowZ[0] = -wishZ.byZ[t];
        for (int k = 1; k < rowX.length; k++) {
            Bar bar = bars.get(k - 1);
            rowX[k] = -bar.byX[t];
            rowZ[k] = -bar.byZ[t];
        }
    }

    private int pairs(double[] free, double[][] rowsX, double[][] rowsZ, double[] pairs, int[] upto) {
        int count = 0;
        for (int t = 0; t < length; t++) {
            upto[t] = count;
            if (push[t] > 0.0) {
                double flat = Math.sqrt(toX[t] * toX[t] + toZ[t] * toZ[t]);
                double far = Math.sqrt(toX[t] * toX[t] + toZ[t] * toZ[t] + SMOOTH * SMOOTH);
                double x = flat == 0.0 ? 1.0 : toX[t] / flat;
                double z = flat == 0.0 ? 0.0 : toZ[t] / flat;
                double across = Math.sqrt(push[t] / far);
                double along = across * SMOOTH / far;
                pairs[2 * count] = -across * z;
                pairs[2 * count + 1] = across * x;
                count++;
                if (weight(free, rowsX[t], rowsZ[t], along * x, along * z) > FAINT) {
                    pairs[2 * count] = along * x;
                    pairs[2 * count + 1] = along * z;
                    count++;
                }
            }
        }
        upto[length] = count;
        return count;
    }

    private static double weight(double[] free, double[] rowX, double[] rowZ, double x, double z) {
        double much = 0.0;
        for (int k = 0; k < free.length; k++) {
            double by = x * rowX[k] + z * rowZ[k];
            much += by * by * free[k];
        }
        return much;
    }

    private void lines(double[] pairs, int[] upto, double[][] rowsX, double[][] rowsZ, double[][] lines) {
        for (int t = 0; t < length; t++) {
            for (int i = upto[t]; i < upto[t + 1]; i++) {
                line(pairs[2 * i], pairs[2 * i + 1], rowsX[t], rowsZ[t], lines, i);
            }
        }
    }

    private static void line(double x, double z, double[] rowX, double[] rowZ, double[][] lines, int i) {
        for (int k = 0; k < rowX.length; k++) {
            lines[k][i] = x * rowX[k] + z * rowZ[k];
        }
    }

    private int[] ends(double[][] rowsX, double[][] rowsZ, int size) {
        int[] out = new int[size];
        for (int t = 0; t < length; t++) {
            for (int k = 0; k < size && rowsX[t] != null; k++) {
                out[k] = rowsX[t][k] != 0.0 || rowsZ[t][k] != 0.0 ? t + 1 : out[k];
            }
        }
        return out;
    }

    private static void solve(double[] free, double[][] lines, int[] ends, int[] upto, int count, double[] slope, double[][] knit, double[] at, double[] out) {
        for (int i = 0; i < count; i++) {
            Arrays.fill(knit[i], 0, i + 1, 0.0);
            knit[i][i] = 1.0;
            at[i] = 0.0;
        }
        for (int k = 0; k < ends.length; k++) {
            takes(at, lines[k], slope[k] * free[k], 0, upto[ends[k]]);
            knits(knit, lines[k], free[k], upto[ends[k]]);
        }
        halves(knit, count);
        backs(knit, count, at);
        for (int k = 0; k < ends.length; k++) {
            double left = -slope[k];
            for (int i = 0; i < upto[ends[k]]; i++) {
                left -= lines[k][i] * at[i];
            }
            out[k] = left * free[k];
        }
    }

    private static void knits(double[][] knit, double[] line, double much, int end) {
        for (int i = 0; i < end; i++) {
            if (line[i] != 0.0) {
                takes(knit[i], line, -much * line[i], 0, i + 1);
            }
        }
    }

    private static void halves(double[][] knit, int count) {
        for (int c = count - 1; c >= 0; c--) {
            double[] line = knit[c];
            double root = 1.0 / Math.sqrt(line[c]);
            for (int j = 0; j <= c; j++) {
                line[j] *= root;
            }
            for (int r = 0; r < c; r++) {
                if (line[r] != 0.0) {
                    takes(knit[r], line, line[r], 0, r + 1);
                }
            }
        }
    }

    private static void backs(double[][] knit, int count, double[] at) {
        for (int c = count - 1; c >= 0; c--) {
            at[c] /= knit[c][c];
            takes(at, knit[c], at[c], 0, c);
        }
        for (int r = 0; r < count; r++) {
            double left = at[r];
            for (int j = 0; j < r; j++) {
                left -= knit[r][j] * at[j];
            }
            at[r] = left / knit[r][r];
        }
    }
}
