package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.InputRow.Key;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class RouteSearchConfig {

    public static final boolean ADAPTIVE_EXPAND = Boolean.getBoolean("pkc.route.adaptiveExpand");

    public int maxTicks = 200;
    public int beamWidth = 300;
    public double spreadCell = 0.5;
    public double spreadVelocity = 0.0;
    public int nearMisses = 0;
    public double nearMissRadius = 0.3;
    public double groupMargin = Double.POSITIVE_INFINITY;
    public double cellSize = 1.0 / 256.0;
    public double horizontalVelocityCell = 1.0 / 64.0;
    public double verticalVelocityCell = 1.0 / 16.0;
    public double topHorizontalSpeed = 0.4;
    public double topClimbSpeed = 0.5;
    public double momentumWeight = 0.0;
    public double phaseShare = 0.0;
    public double climbShare = 0.05;
    public int phaseDepth = 64;
    public double phaseHeight = 0.25;
    public double phaseVelocity = 0.1;
    public double turnCostPerDegree = 1.0e-3;
    public double revisitCost = 0.0;
    public double noveltyShare = 0.0;
    public double noveltyCell = 0.125;
    public double maxDrop = 64.0;
    public boolean allowSneak = true;
    public float[] turns = {0f, 15f, -15f, 45f, -45f, RouteAction.FACE_GOAL};
    public int[] holdTicks = {};
    public int ladderApproachTicks = 24;
    public int[] ladderClimbTicks = {0, 4};
    public double[] ladderCounterDrift = {0.5, 1.0, 2.0};
    public int ladderEntryTicks = 8;
    public double ladderEntryReach = 3.0;
    public int[] ladderEntryHolds = {0, 1, 2, 3};
    public float[] holdTurns = {0f, RouteAction.FACE_GOAL};
    public boolean adaptiveExpand = ADAPTIVE_EXPAND;
    public double adaptiveWidth = 3.0;
    public boolean archive = false;
    public double archiveCell = 1.0 / 32.0;
    public double archiveVelocityCell = 1.0 / 32.0;
    public int archiveWindow = 20;
    public double archiveGreedy = 0.5;
    public int archiveTournament = 3;
    public int archiveTrialTicks = 12;
    public double archiveTurnRate = 20.0;
    public double archiveYawNoise = 4.0;
    public double archiveKeySwitch = 0.25;
    public double archiveBigTurn = 0.02;
    public double archiveFaceGoal = 0.3;
    public double archiveLadder = 0.3;
    public int archiveExtraRounds = 100;
    public int archiveMaxEntries = 4_000_000;
    public long archiveMaxTrials = 100_000_000L;
    public long archiveSeed = 0L;
    public int randomContinuations = 0;
    public int randomHoldMax = 6;
    public double randomTurnRate = 15.0;
    public double randomYawStep = 3.0;
    public long randomSeed = 0L;
    public List<InputRow> reference = Collections.emptyList();
    public DistanceField field;
    public BooleanSupplier rests = () -> false;
    public RouteCost cost;
    public double costWeight = 1.0;
    public boolean useField = true;
    public double unreachableCost = 100.0;
    public boolean landingValue = false;
    public int landingTicks = 40;
    public double landingThrust = 0.026;
    public double landingTickCost = 1.0;
    public double landingSteerCost = 1.0;
    public int landingExtraLayers = 2;
    public boolean landingAudit = false;
    public boolean landingDrop = false;
    public double landingDeadCost = 10.0;
    public boolean goalFunnel = false;
    public int funnelTicks = 30;
    public boolean landingGoalArea = false;
    public double landingLiveCap = 0.0;
    public boolean takeoffValue = false;
    public int takeoffTicks = 8;
    public double takeoffTie = 0.02;
    public double takeoffSlack = 0.2;
    public double takeoffSteerCost = 1.0;
    public double takeoffMinSpeed = 0.03;

    public List<Set<Key>> keyCombos() {
        List<Set<Key>> combos = new ArrayList<Set<Key>>();
        combos.add(RouteAction.combo(Key.W, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo());
        combos.add(RouteAction.combo(Key.JUMP));
        combos.add(RouteAction.combo(Key.S));
        combos.add(RouteAction.combo(Key.S, Key.JUMP));
        combos.add(RouteAction.combo(Key.A));
        combos.add(RouteAction.combo(Key.D));
        if (allowSneak) {
            combos.add(RouteAction.combo(Key.SNEAK));
            combos.add(RouteAction.combo(Key.W, Key.SNEAK));
            combos.add(RouteAction.combo(Key.S, Key.SNEAK));
            combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.SNEAK));
            combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.SNEAK));
        }
        return combos;
    }

    public List<RouteAction> holdActions() {
        List<RouteAction> out = new ArrayList<RouteAction>();
        if (holdTicks.length == 0) return out;
        List<Set<Key>> combos = new ArrayList<Set<Key>>();
        combos.add(RouteAction.combo(Key.W, Key.SPRINT));
        combos.add(RouteAction.combo(Key.W, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.A, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.W, Key.D, Key.SPRINT, Key.JUMP));
        combos.add(RouteAction.combo(Key.JUMP));
        for (Set<Key> combo : combos) {
            for (float turn : holdTurns) {
                out.add(new RouteAction(combo, turn));
            }
        }
        return Collections.unmodifiableList(out);
    }

    public List<RouteAction> actions() {
        List<RouteAction> out = new ArrayList<RouteAction>();
        List<Set<Key>> combos = keyCombos();
        for (Set<Key> combo : combos) {
            for (float turn : turns) {
                out.add(new RouteAction(combo, turn));
            }
        }
        return Collections.unmodifiableList(out);
    }
}
