package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ExactAsked {

    static final int NEW = 0;
    static final int CUT = 1;
    static final int DONE = 2;

    private static final class Window {
        String[] marks;
        int[] ticks;
        int wide;
        int answer;
    }

    private static final class Span {
        int at;
        int to;
        int wide;
        int answer;
    }

    private final Map<String, List<Window>> windows = new HashMap<String, List<Window>>();
    private final List<Span> spans = new ArrayList<Span>();
    private String[] route = new String[0];

    void follow(List<FastPlayer> states, int worlds) {
        route = new String[states.size()];
        for (int t = 0; t < route.length; t++) route[t] = Math.min(t, worlds - 1) + " " + ExactMemory.state(states.get(t));
        spans.clear();
        for (int t = 0; t < route.length; t++) {
            for (Window w : windows.getOrDefault(route[t], new ArrayList<Window>())) if (holds(w, t)) span(w, t);
        }
    }

    void answered(int from, int at, int to, int reach, int wide, boolean no, boolean again) {
        Window w = new Window();
        w.ticks = new int[] {0, at - from, to - from, reach - from};
        w.marks = new String[w.ticks.length];
        for (int i = 0; i < w.marks.length; i++) w.marks[i] = route[from + w.ticks[i]];
        w.wide = wide;
        w.answer = no || again ? DONE : CUT;
        windows.computeIfAbsent(w.marks[0], k -> new ArrayList<Window>()).add(w);
        span(w, from);
    }

    int answer(int at, int wide) {
        Span best = best(at, wide);
        return best == null ? NEW : best.answer;
    }

    int next(int at, int wide) {
        Span best = best(at, wide);
        int last = route.length - 1;
        if (best == null) return at + wide * 2 / 3;
        return best.to >= last ? last : Math.max(at + 1, best.to - wide / 3);
    }

    private Span best(int at, int wide) {
        Span best = null;
        int need = Math.min(route.length - 1, at + wide / 3);
        for (Span s : spans) {
            if (s.at > at || s.to < need || s.wide < wide) continue;
            if (best == null || s.answer > best.answer || s.answer == best.answer && s.to > best.to) best = s;
        }
        return best;
    }

    private boolean holds(Window w, int from) {
        if (from + w.ticks[w.ticks.length - 1] >= route.length) return false;
        for (int i = 1; i < w.marks.length; i++) if (!w.marks[i].equals(route[from + w.ticks[i]])) return false;
        return true;
    }

    private void span(Window w, int from) {
        Span s = new Span();
        s.at = from + w.ticks[1];
        s.to = from + w.ticks[2];
        s.wide = w.wide;
        s.answer = w.answer;
        spans.add(s);
    }
}
