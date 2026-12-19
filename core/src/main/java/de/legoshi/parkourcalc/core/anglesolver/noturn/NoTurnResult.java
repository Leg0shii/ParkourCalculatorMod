package de.legoshi.parkourcalc.core.anglesolver.noturn;

public final class NoTurnResult {

    public final int[] combos;
    public final boolean[] sprint;
    public final int turnCombo;
    public final boolean ja;
    public final int edges;
    public final int sprintEngage;
    public final double objective;
    public final double violation;
    public final double startX;
    public final double startZ;
    public final double[] yaws;
    public boolean warm = false;
    public boolean jaAll = false;
    public int pressCount = -1;
    public volatile boolean optimized = false;
    private String cachedKeysText;
    private int cachedInputChanges = -1;

    public String keysText() {
        String s = cachedKeysText;
        if (s == null) {
            s = NoTurnKeys.describe(combos);
            cachedKeysText = s;
        }
        return s;
    }

    public int cachedInputChanges() {
        int c = cachedInputChanges;
        if (c < 0) {
            c = NoTurnRanking.inputChanges(this);
            cachedInputChanges = c;
        }
        return c;
    }

    public NoTurnResult(int[] combos, boolean[] sprint, int turnCombo, boolean ja, int edges, int sprintEngage,
                        double objective, double violation, double startX, double startZ, double[] yaws) {
        this.combos = combos;
        this.sprint = sprint;
        this.turnCombo = turnCombo;
        this.ja = ja;
        this.edges = edges;
        this.sprintEngage = sprintEngage;
        this.objective = objective;
        this.violation = violation;
        this.startX = startX;
        this.startZ = startZ;
        this.yaws = yaws;
    }

    public static NoTurnResult of(int[] combos, boolean[] sprint, int turnCombo, boolean ja, NoTurnCertifier.Result cr) {
        return new NoTurnResult(combos.clone(), sprint.clone(), turnCombo, ja, NoTurnKeys.countEdges(combos),
                NoTurnKeys.firstSprint(sprint), cr.objective, cr.violation, cr.startX, cr.startZ, cr.yaws);
    }

    public NoTurnResult withCertified(NoTurnCertifier.Result cr) {
        NoTurnResult out = new NoTurnResult(combos.clone(), sprint.clone(), turnCombo, ja, edges, sprintEngage,
                cr.objective, cr.violation, cr.startX, cr.startZ, cr.yaws);
        out.warm = warm;
        out.jaAll = jaAll;
        out.pressCount = pressCount;
        out.optimized = optimized;
        return out;
    }

    public String describe() {
        return (jaAll ? "no-turn+ja(all jumps)" : ja ? "no-turn+ja" : "no-turn") + (warm ? " (from current inputs)" : " (cold)")
                + " | edges=" + edges + " | keys " + NoTurnKeys.describe(combos)
                + " | sprint@" + (sprintEngage >= 0 ? sprintEngage : "-")
                + " | obj=" + String.format(java.util.Locale.ROOT, "%.6f", objective);
    }
}
