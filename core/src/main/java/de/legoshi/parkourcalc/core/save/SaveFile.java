package de.legoshi.parkourcalc.core.save;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SaveFile {

    public static final int FORMAT_VERSION = 1;

    public int version;
    public String createdAt;
    public String modVersion;
    public String mcVersion;
    public World world;
    public Start start;
    public List<Row> rows = new ArrayList<Row>();
    public List<BlockOverride> blockOverrides;
    public AngleSolver angleSolver;
    public List<DebugTick> debug;

    public static final class World {
        public String dimension;
        public String worldName;
        public String serverAddress;
    }

    public static final class Start {
        public double[] pos;
        public double[] vel;
        public float yaw;
        public Float pitch;
        public Resume resume;
    }

    public static final class Resume {
        public boolean onGround;
        public boolean wall;
        public boolean softWall;
        public boolean sprinting;
        public int sprintWindow;
        public int sprintTicksLeft;
        public int jumpCooldown;
        public Float airSprintFactor;
        public double[] stuck;
        public List<String> heldLastTick;
    }

    public static final class Row {
        public List<String> keys = new ArrayList<String>();
        public Float yaw;
        public boolean yawLocked;
        public Float pitch;
        public boolean pitchLocked;
        public int speedAmplifier;
        public int jumpBoostAmplifier;
        public int slownessAmplifier;
        public Map<String, Integer> effects;
        public int hotbarSlot;
        public boolean teleport;
        public double teleportX;
        public double teleportY;
        public double teleportZ;
        public boolean onejumpKeys;
        public int onejumpFace;
        public boolean onejumpLand;
        public List<String> onejumpOptional;
    }

    public static final class BlockOverride {
        public int startTick;
        public int endTick;
        public int x;
        public int y;
        public int z;
        public String block;
        public String before;
        public String placedBy;
        public int[] button;
    }

    /** Angle Solver problem: defaults, per-tick constraints/overrides, and last solve result. */
    public static final class AngleSolver {
        public int startTick;
        public int landingTick;
        public Integer objectiveTick;
        public Integer routeStart;
        public Integer routeEnd;
        public int[] routeSeams;
        public String axis;
        public String goal;
        public Boolean customAngle;
        public Double customAngleDeg;
        public String customAngleType;
        public String effort;                            // absent in old files -> FAST
        public Boolean stopOnFeasible;                   // absent in old files -> false
        public Boolean legalMode;                        // absent in old files -> false
        public Boolean fullTurnStart;
        public Integer optimizeSeconds;                  // absent in old files -> default
        public Integer budgetMs;                         // absent in old files -> from optimizeSeconds
        public Double smoothGiveBack;
        public Boolean repeatable;
        public Long solveSeed;
        public SolveBudget customBudget;
        public String graphPreset;
        public String defaultInputs;
        public String strafeSide;
        public String smoothMode;
        public Boolean smoothKeepSprint;
        public String defaultSprint;                     // absent in old files -> ALWAYS
        public String defaultSlipperiness;
        public List<Tick> ticks = new ArrayList<Tick>();
        public List<BlockSel> selectedBlocks = new ArrayList<BlockSel>();
        public Start seed;                               // launch state (pos/vel/yaw) at startTick; what a solve begins from
        public Result result;                            // null = no solve yet
        public Boolean runTicksEnabled;
        public Integer runTicksMax;
        public Integer runTicksTimeoutMs;
        public Boolean runTicksAdaptiveTimeout;
        public Integer runTicksAddPerJumpMs;
        public Double runTicksSafetyMult;
        public Integer runTicksSafetyMarginMs;
        public Boolean runTicksMinimize;
        public String deviation;
        public String deviationKind;
    }

    /** Nested (not flattened) so an absent block in an old save stays distinct from a real timeBudgetSeconds = 0. */
    public static final class SolveBudget {
        public int timeBudgetSeconds;
        public int window;
        public int commit;
        public Boolean useWindowSolver;
        public Boolean ilsExhaustive;
    }

    /** A picked start / collision / land block: its role, integer coords, and captured world-space hitbox. */
    public static final class BlockSel {
        public String kind;
        public int x;
        public int y;
        public int z;
        public double[] box;                             // [minX,minY,minZ,maxX,maxY,maxZ]
        public double[][] boxes;
    }

    public static final class Tick {
        public int tick;                                 // 0-based index into the route
        public List<Constraint> constraints = new ArrayList<Constraint>();
        public Override override;
    }

    public static final class Constraint {
        public boolean range;                            // true = range (IN), false = scalar
        public String field;
        public String op;                                // scalar only
        public double value;
        public double lo;
        public double hi;
        public boolean loInclusive;
        public boolean hiInclusive;
        public boolean disabled;                         // absent in old saves = enabled
        public Integer refTick;                          // X/Z only; absent = absolute
        public boolean vsDz;                             // dX only; true = right side is dZ + value
    }

    public static final class Override {
        public String inputs;                            // null = inherit
        public String sprint;                            // null = inherit
        public String slipperiness;                      // null = inherit
        public String medium;                            // null = inherit
        public Integer soulsandCells;                    // null = 1
        public String flow;
        public Double flowX;
        public Double flowZ;
        public Boolean flowLava;
        public Boolean damage;
        public List<Dose> added = new ArrayList<Dose>();
        public List<String> removed = new ArrayList<String>(); // Potion enum names
    }

    public static final class Dose {
        public String potion;
        public int level;
    }

    public static final class Result {
        public boolean success;
        public int met;
        public int total;
        public int startTick;                            // 1-based for display
        public int landingTick;                          // 1-based for display
        public long durationMs;
        public long durationNanos;                       // precise solve compute time; 0 = legacy save
        public String finishedAt;                        // formatted clock time, null if unset
        public String solver;                            // algorithm label, null = legacy save
        public String notice;
        public String noticeLabel;
        public String verdict;
        public double objectiveValue;
        public boolean hasObjective;
        public String smoothStop;
        public long smoothNanos;
        public List<Outcome> outcomes = new ArrayList<Outcome>();
        public List<Yaw> yaws = new ArrayList<Yaw>();
        public List<Detail> details = new ArrayList<Detail>();
        public List<Integer> unmetTicks = new ArrayList<Integer>();
    }

    public static final class Detail {
        public String label;
        public String value;
    }

    public static final class Outcome {
        public String field;
        public String tick;
        public String relation;
        public String found;
        public String margin;
        public Boolean met; // absent in old files -> met (true), so old results never render red
    }

    public static final class Yaw {
        public int tick;                                 // 1-based for display
        public double yaw;
    }

    /** Optional full per-tick dump, written ONLY when "save debug values" is on (absent otherwise). Purely for
     *  inspection; the solver does not use it (it re-solves from {@code rows} and {@code angleSolver.seed}). */
    public static final class DebugTick {
        public double[] pos;
        public double[] vel;                             // post-tick motion (per-axis collision-clamped)
        public float yaw;
        public boolean onGround;
        public boolean sneaking;
        public boolean sprinting;
        public boolean wallCollision;
        public boolean softCollision;
        public Double collisionAngle;                    // degrees; null = not modelled / NaN
        public Float moveForward;                        // moveFlying inputs the tick ran with; null = unsampled
        public Float moveStrafe;
        public double[] serverVel;
        public Boolean serverJump;
        public double[] serverPacket;
        public Double flowX;
        public Double flowZ;
        public Boolean flowLava;
        public Boolean inWater;
    }
}
