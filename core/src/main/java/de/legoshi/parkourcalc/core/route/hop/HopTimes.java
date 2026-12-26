package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class HopTimes {

    private static final double ROOM = 0.05;
    private static final int PER_CLICK = 2;
    private static final int APART = 5;

    public static final class Click {
        public final int which;
        public final int first;
        public final int last;
        public final int at;

        public Click(int which, int first, int last, int at) {
            this.which = which;
            this.first = first;
            this.last = last;
            this.at = at;
        }

        private Click(int which, int first, int last) {
            this(which, first, last, (first + last) / 2);
        }
    }

    public interface Near {
        boolean at(int which, double[] box, double y, FastWorld world);
    }

    static final class State {
        private final boolean moved;
        private final int first;
        private final int last;
        private final int[] click;

        private State(boolean moved, int first, int last, int[] click) {
            this.moved = moved;
            this.first = first;
            this.last = last;
            this.click = click;
        }
    }

    final FastWorld[] worlds;
    Map<FastWorld, HopScene> scenes;
    private final List<List<double[]>> boxes;
    private final int[] lasts;
    private final Near near;
    private final List<Click> only;

    public HopTimes(List<List<double[]>> boxes, int[] lasts, IntFunction<FastWorld> moved, Near near, List<Click> only) {
        this.only = only;
        this.boxes = boxes;
        this.lasts = lasts;
        this.near = near;
        this.worlds = new FastWorld[1 << lasts.length];
        Arrays.setAll(worlds, moved);
    }

    State[] still() {
        State[] out = new State[lasts.length];
        Arrays.setAll(out, i -> lasts[i] == 0 ? new State(false, 0, 0, null) : new State(false, 1, Integer.MAX_VALUE, null));
        return out;
    }

    static int moved(State[] states) {
        int out = 0;
        for (int i = 0; i < states.length; i++) {
            out |= states[i].moved ? 1 << i : 0;
        }
        return out;
    }

    boolean covers(State[] some, State[] others) {
        for (int i = 0; i < some.length; i++) {
            if (some[i].moved != others[i].moved || lasts[i] > 0 && (some[i].first > others[i].first || some[i].last < others[i].last)) {
                return false;
            }
        }
        return true;
    }

    void grow(HopNode node, BiConsumer<HopNode, HopScene> out) {
        chooses(node, 0, 0, node.times, 0, out);
    }

    private void chooses(HopNode node, int which, int mask, State[] states, int clicks, BiConsumer<HopNode, HopScene> out) {
        if (which == lasts.length) {
            if (clicks > 0 && !fits(states)) {
                return;
            }
            HopNode as = node.copy(node.shade);
            as.sides = node.sides;
            as.near = node.near;
            as.score = node.score;
            as.late += clicks * PER_CLICK;
            as.times = states;
            out.accept(as, scenes.get(worlds[mask]));
            return;
        }
        int now = node.tick;
        int ticks = lasts[which];
        int bit = 1 << which;
        State state = states[which];
        if (!matters(node, boxes.get(which))) {
            chooses(node, which + 1, state.moved && (ticks == 0 || now < state.first + ticks) ? mask | bit : mask, states, clicks, out);
        } else if (ticks == 0) {
            chooses(node, which + 1, state.moved ? mask | bit : mask, with(states, which, new State(state.moved, now, now, state.click)), clicks, out);
            State click = pressed(node, which, state.first + 1, now);
            if (click != null) {
                chooses(node, which + 1, state.moved ? mask : mask | bit, with(states, which, new State(!state.moved, now, now, click.click)), clicks + 1, out);
            }
        } else {
            int first = Math.max(state.first, now - ticks + 1);
            int last = Math.min(state.last, now);
            if (state.moved && first <= last) {
                chooses(node, which + 1, mask | bit, with(states, which, new State(true, first, last, new int[]{first, last})), clicks, out);
            }
            if (!state.moved || state.first + ticks <= now) {
                int free = state.moved ? state.first + ticks : state.first;
                State again = pressed(node, which, Math.max(free, now - ticks + 1), now);
                if (again != null) {
                    chooses(node, which + 1, mask | bit, with(states, which, again), clicks + 1, out);
                }
                chooses(node, which + 1, mask, with(states, which, new State(false, Math.max(now, free), Integer.MAX_VALUE, state.click)), clicks, out);
            }
        }
    }

    private static boolean fits(State[] states) {
        int free = 0;
        for (int[] click : Arrays.stream(states).map(state -> state.click).filter(Objects::nonNull).sorted(Comparator.comparingInt((int[] click) -> click[1])).toArray(int[][]::new)) {
            free = Math.max(free, click[0]);
            if (free > click[1]) {
                return false;
            }
            free += APART;
        }
        return true;
    }

    private static State[] with(State[] states, int which, State state) {
        State[] out = states.clone();
        out[which] = state;
        return out;
    }

    private boolean allows(int which, int tick) {
        return only.isEmpty() || only.stream().anyMatch(click -> click.which == which && tick >= click.first && tick <= click.last);
    }

    private State pressed(HopNode from, int which, int first, int last) {
        int low = 0;
        int high = 0;
        for (HopNode at = from; at != null && at.tick >= Math.max(1, first); at = at.before) {
            if (at.tick <= last && allows(which, at.tick) && near.at(which, at.shade.box(), at.y, at.before.scene.world)) {
                low = at.tick;
                high = Math.max(high, low);
            }
        }
        return high == 0 ? null : new State(true, low, high, new int[]{low, high});
    }

    private static boolean matters(HopNode node, List<double[]> boxes) {
        double[] at = node.shade.box();
        double wide = HopScene.HALF + ROOM + (node.ground ? HopTree.RUN_PUSH + MovementRules.SPRINT_JUMP_PUSH : MovementRules.SPRINT_AIR_PUSH);
        double x = wide + node.shade.fastest(0);
        double z = wide + node.shade.fastest(1);
        double low = node.y + Math.min(node.vy, 0.0) - ROOM;
        double high = node.y + HopScene.TALL + Math.max(node.vy, node.ground ? MovementRules.STEP_HEIGHT : 0.0) + ROOM;
        for (double[] box : boxes) {
            if (at[0] - x < box[3] && at[1] + x > box[0] && at[2] - z < box[5] && at[3] + z > box[2] && low < box[4] && high > box[1]) {
                return true;
            }
        }
        return false;
    }

    List<Integer> plan(HopNode end) {
        return clicks(end).stream().flatMap(click -> Stream.of(click.which, click.first, click.last)).collect(Collectors.toList());
    }

    List<Click> clicks(HopNode end) {
        List<Click> out = new ArrayList<Click>();
        HopNode[] line = end.line();
        for (int i = 0; i < lasts.length; i++) {
            int ticks = lasts[i];
            State held = null;
            State was = still()[i];
            for (int t = 0; t < end.tick; t++) {
                State now = line[t].times[i];
                if (ticks == 0 && was.moved != now.moved) {
                    State click = pressed(line[t], i, was.first + 1, t);
                    out.add(new Click(i, click.first, click.last));
                } else if (ticks > 0) {
                    boolean fresh = now.moved && was.moved && now.first >= was.first + ticks;
                    if (held != null && (fresh || !now.moved)) {
                        out.add(new Click(i, held.first, Math.min(held.last, t - ticks)));
                    }
                    held = now.moved ? now : null;
                }
                was = now;
            }
            if (held != null) {
                out.add(new Click(i, held.first, held.last));
            }
        }
        out.sort(Comparator.comparingInt((Click click) -> click.first + click.last));
        return Collections.unmodifiableList(out);
    }
}
