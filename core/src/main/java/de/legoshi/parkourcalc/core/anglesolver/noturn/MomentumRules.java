package de.legoshi.parkourcalc.core.anglesolver.noturn;

public final class MomentumRules {

    static final int NO_KEYS_YET = NoTurnKeys.COUNT;
    public static final int SPRINT_VARIANTS = 3;

    final int n;
    final int maxEdges;
    final int minDwell;
    final int[] alphabet;
    final int states;
    private final int holds;
    private final int strideHold;
    private final int stridePrev;
    private final boolean[] jump;
    private final boolean[] takeoff = new boolean[NoTurnKeys.COUNT];
    private final boolean[] isRunCombo = new boolean[NoTurnKeys.COUNT];
    private final boolean[] anchorAt;
    private final int[] holdAtTick;
    private final int[] stateEdges;
    private final int[] stateHold;
    private final int[] statePrev;

    public MomentumRules(NoTurnProblem problem, StructurePoolDriver.Config cfg, int maxEdges, int minDwell) {
        this.n = problem.n;
        this.jump = problem.jump;
        this.maxEdges = maxEdges;
        this.minDwell = minDwell;
        this.alphabet = cfg.alphabet;
        for (int c : cfg.takeoffCombos) takeoff[c] = true;
        for (int c = 0; c < NoTurnKeys.COUNT; c++) isRunCombo[c] = NoTurnKeys.isRun(c);
        this.holds = Math.max(1, minDwell);
        this.strideHold = (maxEdges + 1) * 4;
        this.stridePrev = holds * strideHold;
        this.states = (NoTurnKeys.COUNT + 1) * stridePrev;
        this.anchorAt = new boolean[n];
        this.holdAtTick = new int[n];
        for (int t = 0; t < n; t++) {
            boolean anc = jump[t] || (t > 0 && jump[t - 1]);
            anchorAt[t] = anc;
            boolean shortHold = anc || t == 0 || (t + 1 < n && jump[t + 1]);
            holdAtTick[t] = (shortHold ? 1 : Math.min(minDwell, n - t)) - 1;
        }
        this.stateEdges = new int[states];
        this.stateHold = new int[states];
        this.statePrev = new int[states];
        for (int st = 0; st < states; st++) {
            int rest = st >> 2;
            stateEdges[st] = rest % (maxEdges + 1);
            rest /= maxEdges + 1;
            stateHold[st] = rest % holds;
            statePrev[st] = rest / holds;
        }
    }

    int state(int previous, int hold, int edges, int phase) {
        return previous * stridePrev + hold * strideHold + (edges << 2) + phase;
    }

    public int startState() {
        return state(NO_KEYS_YET, 0, 0, 0);
    }

    int edgesOf(int state) {
        return stateEdges[state];
    }

    int previousOf(int state) {
        return statePrev[state];
    }

    static int phaseOf(int state) {
        return state & 3;
    }

    private boolean freeChange(int t, int combo) {
        return combo == NoTurnKeys.NONE ? jump[t] : takeoff[combo];
    }

    public int next(int t, int state, int combo, int variant, int[] keyOut) {
        int previous = statePrev[state];
        int edges = stateEdges[state];
        int nextHold;
        if (previous == NO_KEYS_YET) {
            nextHold = holdAtTick[t];
        } else if (combo == previous) {
            int h = stateHold[state];
            nextHold = h > 0 ? h - 1 : 0;
        } else {
            if (stateHold[state] != 0) return -1;
            if (!(anchorAt[t] && freeChange(t, combo))) {
                if (++edges > maxEdges) return -1;
            }
            nextHold = holdAtTick[t];
        }
        int phase = state & 3;
        boolean run = isRunCombo[combo];
        int nextPhase = phase == 0 ? (run ? 1 : 0) : (phase < 3 ? phase + 1 : 3);
        boolean sprint = run && nextPhase > variant;
        boolean before = previous == NO_KEYS_YET ? sprint : isRunCombo[previous] && phase > variant;
        keyOut[0] = FreeAirExact.Tables.key(combo, sprint, before);
        return combo * stridePrev + nextHold * strideHold + (edges << 2) + nextPhase;
    }

    public boolean accepts(int[] combos) {
        int state = startState();
        int[] key = new int[1];
        for (int t = 0; t < n && state >= 0; t++) state = next(t, state, combos[t], 0, key);
        return state >= 0;
    }

    public static void sprintOf(int[] combos, int variant, boolean[] sprint) {
        int phase = 0;
        for (int t = 0; t < combos.length; t++) {
            boolean run = NoTurnKeys.isRun(combos[t]);
            phase = phase == 0 ? (run ? 1 : 0) : Math.min(phase + 1, 3);
            sprint[t] = run && phase > variant;
        }
    }
}
