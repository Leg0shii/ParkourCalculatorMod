package de.legoshi.parkourcalc.core.ui;

public final class Settings {

    public static final float[] PRESET_SCALES = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f};
    public static final int DEFAULT_SCALE_INDEX = 3;
    public static final int AUTO_SCALE_INDEX = -1;

    private static final float[] DEFAULT_TICK_DEFAULT = {0.949f, 0.957f, 1.000f, 0.50f};        // near-white #f2f4ff
    private static final float[] DEFAULT_TICK_SELECTED = {0.145f, 0.388f, 0.922f, 0.50f};       // dark blue  #2563eb
    private static final float[] DEFAULT_TICK_AIR = {0.184f, 0.831f, 0.941f, 0.50f};            // sky        #2fd4f0
    private static final float[] DEFAULT_TICK_SNEAK = {1.000f, 0.604f, 0.239f, 0.50f};          // orange     #ff9a3d
    private static final float[] DEFAULT_TICK_WALL = {1.000f, 0.231f, 0.361f, 0.50f};           // red        #ff3b5c
    private static final float[] DEFAULT_TICK_SOFT_COLLISION = {1.000f, 0.435f, 0.529f, 0.50f}; // rose       #ff6f87
    private static final float[] DEFAULT_TICK_SOLVER_START = {0.651f, 0.890f, 0.631f, 0.60f};   // green      #a6e3a1
    private static final float[] DEFAULT_TICK_SOLVER_GOAL = {0.976f, 0.886f, 0.686f, 0.60f};    // yellow     #f9e2af
    private static final float[] DEFAULT_TICK_DEVIATION = {1.000f, 0.184f, 0.831f, 0.60f};      // magenta    #ff2fd4
    private static final float[] DEFAULT_SUBTICK_PATH = {0.976f, 0.886f, 0.686f, 0.80f};        // yellow     #f9e2af
    private static final float[] DEFAULT_YAW_ARROW = {0.831f, 0.929f, 0.976f, 0.529f};           // #D4EDF987
    private static final float[] DEFAULT_PITCH_ARROW = {0.976f, 0.886f, 0.686f, 0.529f};         // yellow     #f9e2af
    private static final float[] DEFAULT_HIT_DISTANCE_LINE = {0.804f, 0.839f, 0.957f, 0.40f};
    private static final float[] DEFAULT_HIT_DISTANCE_LINE_HIT = {0.651f, 0.890f, 0.631f, 0.90f};
    private static final float[] DEFAULT_YAW_GIZMO_CIRCLE = {0.804f, 0.839f, 0.957f, 0.70f};    // text       #cdd6f4
    private static final float[] DEFAULT_YAW_GIZMO_DIRECTION = {0.976f, 0.886f, 0.686f, 1.00f}; // yellow     #f9e2af
    private static final float[] DEFAULT_HITBOX_DEFAULT = {0.804f, 0.839f, 0.957f, 0.80f};      // text       #cdd6f4
    private static final float[] DEFAULT_HITBOX_SELECTED = {0.651f, 0.890f, 0.631f, 0.80f};     // green      #a6e3a1
    private static final float[] DEFAULT_TICK_GROUND_HIGHLIGHT = {0.541f, 0.576f, 0.941f, 0.22f}; // periwinkle #8a93f0
    private static final float[] DEFAULT_TICK_SELECTED_HIGHLIGHT = {0.537f, 0.706f, 0.980f, 0.38f};
    private static final float[] DEFAULT_CONSTRAINT_OUTLINE = {0.322f, 0.000f, 0.298f, 1.000f};   // #52004cff
    private static final float[] DEFAULT_CONSTRAINT_FILL = {0.329f, 0.000f, 0.255f, 0.451f};      // #54004173
    private static final float[] DEFAULT_CONSTRAINT_BACK = {0.627f, 0.008f, 0.627f, 0.118f};
    private static final float[] DEFAULT_CONSTRAINT_HIGHLIGHT = {0.996f, 0.996f, 0.996f, 1.000f};
    private static final float[] DEFAULT_BLOCK_OVERRIDE_PLACED = {0.796f, 0.651f, 0.969f, 0.55f};
    private static final float[] DEFAULT_BLOCK_OVERRIDE_AHEAD = {0.796f, 0.651f, 0.969f, 0.80f};
    private static final float[] DEFAULT_ROUTE_SEARCH = {0.298f, 0.616f, 1.000f, 1.000f};
    private static final float[] DEFAULT_ROUTE_BUTTON = {0.976f, 0.780f, 0.310f, 1.000f};
    private static final float[] DEFAULT_ROUTE_QUIRK = {0.976f, 0.780f, 0.310f, 1.000f};
    private static final float[] DEFAULT_ROUTE_STUCK = {1.000f, 0.239f, 0.369f, 1.000f};
    private static final float[] DEFAULT_ROUTE_FOUND = {0.373f, 0.839f, 0.420f, 1.000f};
    private static final float[] DEFAULT_ROUTE_IMPROVE = {0.725f, 0.514f, 1.000f, 1.000f};
    private static final float[] DEFAULT_ROUTE_SMOOTH = {0.184f, 0.839f, 0.765f, 1.000f};
    private static final float[] DEFAULT_ROUTE_TURN = {1.000f, 0.604f, 0.239f, 1.000f};
    private static final float[] DEFAULT_BLOCK_OVERRIDE_SELECTED = {0.976f, 0.886f, 0.686f, 0.95f};
    private static final float[] DEFAULT_BLOCK_OVERRIDE_SELECTED_ROW = {0.976f, 0.886f, 0.686f, 0.30f};
    public static final float DEFAULT_BLOCK_OVERRIDE_OUTLINE_WIDTH = 0.015f;
    public static final float MIN_BLOCK_OVERRIDE_OUTLINE_WIDTH = 0.01f;
    public static final float MAX_BLOCK_OVERRIDE_OUTLINE_WIDTH = 0.15f;

    private static final boolean DEFAULT_CONSTRAINT_EXPAND_BY_HITBOX = true;
    private static final boolean DEFAULT_PRESSURE_PLATE_FULL_BLOCK = false;
    private static final float DEFAULT_CONSTRAINT_FRONT_WIDTH = 0.6f;
    private static final float DEFAULT_CONSTRAINT_FRONT_HEIGHT = 0.15f;
    private static final float DEFAULT_CONSTRAINT_FRONT_LENGTH = 0.01f;
    private static final float DEFAULT_CONSTRAINT_BACK_WIDTH = 0.6f;
    private static final float DEFAULT_CONSTRAINT_BACK_HEIGHT = 0.0f;
    private static final float DEFAULT_CONSTRAINT_BACK_LENGTH = 1.0f;

    public static final float CONSTRAINT_MIN_DIM = 0.0f;
    public static final float CONSTRAINT_MAX_WIDTH = 3.0f;
    public static final float CONSTRAINT_MAX_HEIGHT = 2.0f;
    public static final float CONSTRAINT_MAX_FRONT_LENGTH = 1.0f;
    public static final float CONSTRAINT_MAX_BACK_LENGTH = 16.0f;

    public static final int ARROW_MODE_YAW = 0;
    public static final int ARROW_MODE_COMBINED = 1;

    private static final boolean DEFAULT_SHOW_YAW_ARROWS = true;
    private static final int DEFAULT_ARROW_MODE = ARROW_MODE_YAW;
    private static final boolean DEFAULT_SHOW_HIT_DISTANCE_LINES = false;
    private static final boolean DEFAULT_HIT_DISTANCE_SELECTED_ONLY = false;
    private static final boolean DEFAULT_HIT_DISTANCE_GAME_REACH = false;
    private static final boolean DEFAULT_SHOW_HITBOX = false;
    private static final boolean DEFAULT_SHOW_FULL_HITBOX = false;
    private static final boolean DEFAULT_SHOW_SUBTICK = false;
    private static final boolean DEFAULT_SHOW_COL_EFFECTS = false;
    private static final boolean DEFAULT_SHOW_COL_HOTBAR = false;
    private static final boolean DEFAULT_SHOW_CONSTRAINTS = true;
    private static final boolean DEFAULT_HIGHLIGHT_ON_GROUND_ROWS = true;

    private static final boolean DEFAULT_SHOW_COL_A = true;
    private static final boolean DEFAULT_SHOW_COL_S = true;
    private static final boolean DEFAULT_SHOW_COL_D = true;
    private static final boolean DEFAULT_SHOW_COL_SPRINT = true;
    private static final boolean DEFAULT_SHOW_COL_SNEAK = true;
    private static final boolean DEFAULT_SHOW_COL_JUMP = true;
    private static final boolean DEFAULT_SHOW_COL_YAW = true;
    private static final boolean DEFAULT_SHOW_COL_PITCH = false;
    private static final boolean DEFAULT_SHOW_COL_LEFT_CLICK = false;
    private static final boolean DEFAULT_SHOW_COL_RIGHT_CLICK = false;
    private static final boolean DEFAULT_SHOW_COL_CLOSE_INVENTORY = false;
    private static final boolean DEFAULT_SHOW_COL_TELEPORT = false;

    private static final boolean DEFAULT_VIEW_TICK_INFO = true;
    private static final boolean DEFAULT_VIEW_SERVER_EVENTS = true;
    private static final boolean DEFAULT_VIEW_PERF_INFO = false;
    private static final boolean DEFAULT_VIEW_ANGLE_SOLVER = false;
    private static final boolean DEFAULT_VIEW_VELOCITY_MAP = false;
    private static final boolean DEFAULT_VIEW_TURN_PROFILE = false;
    private static final boolean DEFAULT_VIEW_SENSE_FINDER = false;
    private static final boolean DEFAULT_VIEW_ROUTE = false;
    private static final int DEFAULT_ROUTE_BUDGET_MS = 120_000;
    private static final boolean DEFAULT_SENSE_FINDER_COUNT_VIEW = false;
    private static final boolean DEFAULT_VIEW_RECORDER = false;
    private static final boolean DEFAULT_VIEW_BLOCK_OVERRIDES = false;
    private static final boolean DEFAULT_BLOCK_OVERRIDE_OUTLINES_DURING_REPLAY = false;
    private static final boolean DEFAULT_VIEW_KEYSTROKES = false;
    private static final int DEFAULT_TURN_PROFILE_ATTEMPTS = 20_000;
    private static final int DEFAULT_ONEJUMP_SPREAD_ATTEMPTS = 1000;
    private static final boolean DEFAULT_SAVE_DEBUG_VALUES = false;
    private static final boolean DEFAULT_EXPERIMENTAL_BLOCK_CAPTURE = false;

    private static final boolean DEFAULT_KEEP_INPUT_TABLE_OPEN = false;
    private static final boolean DEFAULT_KEEP_TICK_INFO_OPEN = false;
    private static final boolean DEFAULT_KEEP_SERVER_EVENTS_OPEN = false;
    private static final boolean DEFAULT_UNDO_REDO_WITHOUT_UI = true;

    private static final float[] DEFAULT_HUD_MESSAGE_COLOR = {0.804f, 0.839f, 0.957f, 1.00f}; // text #cdd6f4
    private static final int DEFAULT_HUD_MESSAGE_COUNT = 4;
    public static final int MIN_HUD_MESSAGE_COUNT = 1;
    public static final int MAX_HUD_MESSAGE_COUNT = 10;
    private static final float DEFAULT_HUD_MESSAGE_SCALE = 1.0f;
    public static final float MIN_HUD_MESSAGE_SCALE = 0.5f;
    public static final float MAX_HUD_MESSAGE_SCALE = 2.0f;

    public static final int HUD_MESSAGE_ORDER_DOWNWARDS = 0;
    public static final int HUD_MESSAGE_ORDER_UPWARDS = 1;
    private static final int DEFAULT_HUD_MESSAGE_ORDER = HUD_MESSAGE_ORDER_DOWNWARDS;

    private static final boolean DEFAULT_KEEP_BOXES_DURING_PLAYBACK = false;
    private static final boolean DEFAULT_DISABLE_FLIGHT_DURING_PLAYBACK = true;
    private static final boolean DEFAULT_PAIRED_SIMULATION = false;
    private static final boolean DEFAULT_PAIRED_DAMAGE = true;
    private static final boolean DEFAULT_LOCKSTEP_REPLAY = false;

    private static final float DEFAULT_YAW_FLICK_SPEED = 7200.0f;
    public static final float MIN_YAW_FLICK_SPEED = 30.0f;
    public static final float MAX_YAW_FLICK_SPEED = 7200.0f;

    private static final int DEFAULT_PATH_RENDER_DISTANCE = 128;
    private static final int DEFAULT_DIM_OUTSIDE_RANGE = 50;
    public static final int MAX_DIM_OUTSIDE_RANGE = 90;
    public static final int MIN_PATH_RENDER_DISTANCE = 16;
    public static final int MAX_PATH_RENDER_DISTANCE = 512;
    private static final boolean DEFAULT_UNLIMITED_PATH_RENDER = false;
    private static final boolean DEFAULT_SHOW_PATH = true;

    private static final int DEFAULT_REPLAY_START_DELAY_TICKS = 0;
    public static final int MIN_REPLAY_START_DELAY_TICKS = 0;
    public static final int MAX_REPLAY_START_DELAY_TICKS = 20;

    private static final boolean DEFAULT_REPLAY_KEYSTROKES_SCROLL = false;

    private static final int DEFAULT_TICK_INFO_PRECISION = 5;
    public static final int DEFAULT_SOLVER_STATS_PRECISION = 5;
    public static final int MIN_STAT_PRECISION = 1;
    public static final int MAX_STAT_PRECISION = 12;

    // px @1x; ImGui scales by the active UI scale. Thickness = ScrollbarSize, grab = GrabMinSize.
    private static final float DEFAULT_SCROLLBAR_SIZE = 9.0f;
    public static final float MIN_SCROLLBAR_SIZE = 4.0f;
    public static final float MAX_SCROLLBAR_SIZE = 30.0f;
    private static final float DEFAULT_SCROLLBAR_GRAB_MIN_SIZE = 12.0f;
    public static final float MIN_SCROLLBAR_GRAB_MIN_SIZE = 4.0f;
    public static final float MAX_SCROLLBAR_GRAB_MIN_SIZE = 80.0f;

    public final float[] tickDefault = DEFAULT_TICK_DEFAULT.clone();
    public final float[] tickSelected = DEFAULT_TICK_SELECTED.clone();
    public final float[] tickAir = DEFAULT_TICK_AIR.clone();
    public final float[] tickSneak = DEFAULT_TICK_SNEAK.clone();
    public final float[] tickWall = DEFAULT_TICK_WALL.clone();
    public final float[] tickSoftCollision = DEFAULT_TICK_SOFT_COLLISION.clone();
    public final float[] tickSolverStart = DEFAULT_TICK_SOLVER_START.clone();
    public final float[] tickSolverGoal = DEFAULT_TICK_SOLVER_GOAL.clone();
    public final float[] tickDeviation = DEFAULT_TICK_DEVIATION.clone();
    public final float[] subtickPath = DEFAULT_SUBTICK_PATH.clone();
    public final float[] yawArrow = DEFAULT_YAW_ARROW.clone();
    public final float[] pitchArrow = DEFAULT_PITCH_ARROW.clone();
    public final float[] hitDistanceLine = DEFAULT_HIT_DISTANCE_LINE.clone();
    public final float[] hitDistanceLineHit = DEFAULT_HIT_DISTANCE_LINE_HIT.clone();
    public final float[] yawGizmoCircle = DEFAULT_YAW_GIZMO_CIRCLE.clone();
    public final float[] yawGizmoDirection = DEFAULT_YAW_GIZMO_DIRECTION.clone();
    public final float[] hitboxDefault = DEFAULT_HITBOX_DEFAULT.clone();
    public final float[] hitboxSelected = DEFAULT_HITBOX_SELECTED.clone();
    public final float[] tickGroundHighlight = DEFAULT_TICK_GROUND_HIGHLIGHT.clone();
    public final float[] tickSelectedHighlight = DEFAULT_TICK_SELECTED_HIGHLIGHT.clone();
    public final float[] constraintOutline = DEFAULT_CONSTRAINT_OUTLINE.clone();
    public final float[] constraintFill = DEFAULT_CONSTRAINT_FILL.clone();
    public final float[] constraintBack = DEFAULT_CONSTRAINT_BACK.clone();
    public final float[] constraintHighlight = DEFAULT_CONSTRAINT_HIGHLIGHT.clone();
    public final float[] blockOverridePlaced = DEFAULT_BLOCK_OVERRIDE_PLACED.clone();
    public final float[] blockOverrideAhead = DEFAULT_BLOCK_OVERRIDE_AHEAD.clone();
    public final float[] routeSearch = DEFAULT_ROUTE_SEARCH.clone();
    public final float[] routeButton = DEFAULT_ROUTE_BUTTON.clone();
    public final float[] routeQuirk = DEFAULT_ROUTE_QUIRK.clone();
    public final float[] routeStuck = DEFAULT_ROUTE_STUCK.clone();
    public final float[] routeFound = DEFAULT_ROUTE_FOUND.clone();
    public final float[] routeImprove = DEFAULT_ROUTE_IMPROVE.clone();
    public final float[] routeSmooth = DEFAULT_ROUTE_SMOOTH.clone();
    public final float[] routeTurn = DEFAULT_ROUTE_TURN.clone();
    public final float[] blockOverrideSelected = DEFAULT_BLOCK_OVERRIDE_SELECTED.clone();
    public final float[] blockOverrideSelectedRow = DEFAULT_BLOCK_OVERRIDE_SELECTED_ROW.clone();
    public float blockOverrideOutlineWidth = DEFAULT_BLOCK_OVERRIDE_OUTLINE_WIDTH;

    public boolean constraintExpandByHitbox = DEFAULT_CONSTRAINT_EXPAND_BY_HITBOX;
    public boolean pressurePlateFullBlock = DEFAULT_PRESSURE_PLATE_FULL_BLOCK;
    public float constraintFrontWidth = DEFAULT_CONSTRAINT_FRONT_WIDTH;
    public float constraintFrontHeight = DEFAULT_CONSTRAINT_FRONT_HEIGHT;
    public float constraintFrontLength = DEFAULT_CONSTRAINT_FRONT_LENGTH;
    public float constraintBackWidth = DEFAULT_CONSTRAINT_BACK_WIDTH;
    public float constraintBackHeight = DEFAULT_CONSTRAINT_BACK_HEIGHT;
    public float constraintBackLength = DEFAULT_CONSTRAINT_BACK_LENGTH;

    public boolean showYawArrows = DEFAULT_SHOW_YAW_ARROWS;
    public int arrowMode = DEFAULT_ARROW_MODE;
    public boolean showHitDistanceLines = DEFAULT_SHOW_HIT_DISTANCE_LINES;
    public boolean hitDistanceSelectedOnly = DEFAULT_HIT_DISTANCE_SELECTED_ONLY;
    public boolean hitDistanceGameReach = DEFAULT_HIT_DISTANCE_GAME_REACH;
    public boolean showHitbox = DEFAULT_SHOW_HITBOX;
    public boolean showFullHitbox = DEFAULT_SHOW_FULL_HITBOX;
    public boolean showSubtick = DEFAULT_SHOW_SUBTICK;
    public boolean showColEffects = DEFAULT_SHOW_COL_EFFECTS;
    public boolean showColHotbar = DEFAULT_SHOW_COL_HOTBAR;
    public boolean showConstraints = DEFAULT_SHOW_CONSTRAINTS;
    public boolean highlightOnGroundRows = DEFAULT_HIGHLIGHT_ON_GROUND_ROWS;

    public boolean showColA = DEFAULT_SHOW_COL_A;
    public boolean showColS = DEFAULT_SHOW_COL_S;
    public boolean showColD = DEFAULT_SHOW_COL_D;
    public boolean showColSprint = DEFAULT_SHOW_COL_SPRINT;
    public boolean showColSneak = DEFAULT_SHOW_COL_SNEAK;
    public boolean showColJump = DEFAULT_SHOW_COL_JUMP;
    public boolean showColYaw = DEFAULT_SHOW_COL_YAW;
    public boolean showColPitch = DEFAULT_SHOW_COL_PITCH;
    public boolean showColLeftClick = DEFAULT_SHOW_COL_LEFT_CLICK;
    public boolean showColRightClick = DEFAULT_SHOW_COL_RIGHT_CLICK;
    public boolean showColCloseInventory = DEFAULT_SHOW_COL_CLOSE_INVENTORY;
    public boolean showColTeleport = DEFAULT_SHOW_COL_TELEPORT;

    public float yawFlickSpeed = DEFAULT_YAW_FLICK_SPEED;

    public int pathRenderDistance = DEFAULT_PATH_RENDER_DISTANCE;
    public int dimOutsideRange = DEFAULT_DIM_OUTSIDE_RANGE;
    public boolean unlimitedPathRender = DEFAULT_UNLIMITED_PATH_RENDER;
    public boolean showPath = DEFAULT_SHOW_PATH;

    public float scrollbarSize = DEFAULT_SCROLLBAR_SIZE;
    public float scrollbarGrabMinSize = DEFAULT_SCROLLBAR_GRAB_MIN_SIZE;

    public int tickInfoPrecision = DEFAULT_TICK_INFO_PRECISION;
    public int solverStatsPrecision = DEFAULT_SOLVER_STATS_PRECISION;

    public TickInfoConfig tickInfoStats = TickInfoConfig.defaultConfig(DEFAULT_TICK_INFO_PRECISION);

    public int scaleIndex = AUTO_SCALE_INDEX; // resolved from display on first run; concrete once chosen

    public String[] recentFiles = new String[0];
    public boolean viewTickInfo = DEFAULT_VIEW_TICK_INFO;
    public boolean viewServerEvents = DEFAULT_VIEW_SERVER_EVENTS;
    public boolean viewPerf = DEFAULT_VIEW_PERF_INFO;
    public boolean viewAngleSolver = DEFAULT_VIEW_ANGLE_SOLVER;
    public boolean viewVelocityMap = DEFAULT_VIEW_VELOCITY_MAP;
    public boolean viewTurnProfile = DEFAULT_VIEW_TURN_PROFILE;
    public boolean viewSenseFinder = DEFAULT_VIEW_SENSE_FINDER;
    public boolean viewRoute = DEFAULT_VIEW_ROUTE;
    public boolean routeButtons = false;
    public int routeBudgetMs = DEFAULT_ROUTE_BUDGET_MS;
    public boolean senseFinderCountView = DEFAULT_SENSE_FINDER_COUNT_VIEW;
    public boolean viewOnejumpSetup = false;
    public boolean viewOnejumpKeys = false;
    public int onejumpMacroMode = 0;
    public int onejumpMacroDelayMs = 1000;
    public boolean onejumpTurnTiming = true;
    public boolean stratfinderGpu = false;
    public boolean onejumpOffsetLive = true;
    public boolean onejumpOffsetHover = true;
    public boolean onejumpStopKeysOnFail = false;
    public boolean onejumpStopTurnOnFail = false;
    public boolean viewRecorder = DEFAULT_VIEW_RECORDER;
    public boolean viewBlockOverrides = DEFAULT_VIEW_BLOCK_OVERRIDES;
    public boolean blockOverrideOutlinesDuringReplay = DEFAULT_BLOCK_OVERRIDE_OUTLINES_DURING_REPLAY;
    public boolean viewKeystrokes = DEFAULT_VIEW_KEYSTROKES;
    public boolean viewMouseStrokes = DEFAULT_VIEW_KEYSTROKES;
    public boolean viewMouseMovement = DEFAULT_VIEW_KEYSTROKES;
    public int turnProfileAttempts = DEFAULT_TURN_PROFILE_ATTEMPTS;
    public int onejumpSpreadAttempts = DEFAULT_ONEJUMP_SPREAD_ATTEMPTS;
    public boolean turnProfileShowRating = true;

    // When on, each Save also writes the full per-tick SimulatorEntity state to the file (debug only).
    public boolean saveDebugValues = DEFAULT_SAVE_DEBUG_VALUES;

    public boolean experimentalBlockCapture = DEFAULT_EXPERIMENTAL_BLOCK_CAPTURE;

    // Keep these windows drawn (display-only) while the main UI is closed.
    public boolean keepInputTableOpen = DEFAULT_KEEP_INPUT_TABLE_OPEN;
    public boolean keepTickInfoOpen = DEFAULT_KEEP_TICK_INFO_OPEN;
    public boolean keepServerEventsOpen = DEFAULT_KEEP_SERVER_EVENTS_OPEN;

    public boolean undoRedoWithoutUi = DEFAULT_UNDO_REDO_WITHOUT_UI;

    public final float[] hudMessageColor = DEFAULT_HUD_MESSAGE_COLOR.clone();
    public int hudMessageCount = DEFAULT_HUD_MESSAGE_COUNT;
    public float hudMessageScale = DEFAULT_HUD_MESSAGE_SCALE;
    public int hudMessageOrder = DEFAULT_HUD_MESSAGE_ORDER;

    // Keep the tick-box path overlay drawn in-world during playback.
    public boolean keepBoxesDuringPlayback = DEFAULT_KEEP_BOXES_DURING_PLAYBACK;

    public boolean disableFlightDuringPlayback = DEFAULT_DISABLE_FLIGHT_DURING_PLAYBACK;
    public boolean pairedSimulation = DEFAULT_PAIRED_SIMULATION;
    public boolean pairedDamage = DEFAULT_PAIRED_DAMAGE;
    public boolean lockstepReplay = DEFAULT_LOCKSTEP_REPLAY;
    public int replayStartDelayTicks = DEFAULT_REPLAY_START_DELAY_TICKS;
    public boolean replayKeystrokesScroll = DEFAULT_REPLAY_KEYSTROKES_SCROLL;

    public static int defaultTickInfoPrecision() {
        return DEFAULT_TICK_INFO_PRECISION;
    }

    // First-run default: bigger displays start at a larger preset so 4K isn't a sliver.
    public static int resolveAutoScaleIndex(int displayHeightPx) {
        if (displayHeightPx < 1000) return 1; // 1.0x
        if (displayHeightPx < 1600) return 3; // 1.5x
        if (displayHeightPx < 2300) return 4; // 2.0x
        return 5;                             // 2.5x
    }

    public void reset() {
        System.arraycopy(DEFAULT_TICK_DEFAULT, 0, tickDefault, 0, 4);
        System.arraycopy(DEFAULT_TICK_SELECTED, 0, tickSelected, 0, 4);
        System.arraycopy(DEFAULT_TICK_AIR, 0, tickAir, 0, 4);
        System.arraycopy(DEFAULT_TICK_SNEAK, 0, tickSneak, 0, 4);
        System.arraycopy(DEFAULT_TICK_WALL, 0, tickWall, 0, 4);
        System.arraycopy(DEFAULT_TICK_SOFT_COLLISION, 0, tickSoftCollision, 0, 4);
        System.arraycopy(DEFAULT_TICK_SOLVER_START, 0, tickSolverStart, 0, 4);
        System.arraycopy(DEFAULT_TICK_SOLVER_GOAL, 0, tickSolverGoal, 0, 4);
        System.arraycopy(DEFAULT_TICK_DEVIATION, 0, tickDeviation, 0, 4);
        System.arraycopy(DEFAULT_SUBTICK_PATH, 0, subtickPath, 0, 4);
        System.arraycopy(DEFAULT_YAW_ARROW, 0, yawArrow, 0, 4);
        System.arraycopy(DEFAULT_PITCH_ARROW, 0, pitchArrow, 0, 4);
        System.arraycopy(DEFAULT_HIT_DISTANCE_LINE, 0, hitDistanceLine, 0, 4);
        System.arraycopy(DEFAULT_HIT_DISTANCE_LINE_HIT, 0, hitDistanceLineHit, 0, 4);
        System.arraycopy(DEFAULT_YAW_GIZMO_CIRCLE, 0, yawGizmoCircle, 0, 4);
        System.arraycopy(DEFAULT_YAW_GIZMO_DIRECTION, 0, yawGizmoDirection, 0, 4);
        System.arraycopy(DEFAULT_HITBOX_DEFAULT, 0, hitboxDefault, 0, 4);
        System.arraycopy(DEFAULT_HITBOX_SELECTED, 0, hitboxSelected, 0, 4);
        System.arraycopy(DEFAULT_TICK_GROUND_HIGHLIGHT, 0, tickGroundHighlight, 0, 4);
        System.arraycopy(DEFAULT_TICK_SELECTED_HIGHLIGHT, 0, tickSelectedHighlight, 0, 4);
        System.arraycopy(DEFAULT_CONSTRAINT_OUTLINE, 0, constraintOutline, 0, 4);
        System.arraycopy(DEFAULT_CONSTRAINT_FILL, 0, constraintFill, 0, 4);
        System.arraycopy(DEFAULT_CONSTRAINT_BACK, 0, constraintBack, 0, 4);
        System.arraycopy(DEFAULT_CONSTRAINT_HIGHLIGHT, 0, constraintHighlight, 0, 4);
        System.arraycopy(DEFAULT_BLOCK_OVERRIDE_PLACED, 0, blockOverridePlaced, 0, 4);
        System.arraycopy(DEFAULT_BLOCK_OVERRIDE_AHEAD, 0, blockOverrideAhead, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_SEARCH, 0, routeSearch, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_BUTTON, 0, routeButton, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_QUIRK, 0, routeQuirk, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_STUCK, 0, routeStuck, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_FOUND, 0, routeFound, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_IMPROVE, 0, routeImprove, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_SMOOTH, 0, routeSmooth, 0, 4);
        System.arraycopy(DEFAULT_ROUTE_TURN, 0, routeTurn, 0, 4);
        System.arraycopy(DEFAULT_BLOCK_OVERRIDE_SELECTED, 0, blockOverrideSelected, 0, 4);
        System.arraycopy(DEFAULT_BLOCK_OVERRIDE_SELECTED_ROW, 0, blockOverrideSelectedRow, 0, 4);
        blockOverrideOutlineWidth = DEFAULT_BLOCK_OVERRIDE_OUTLINE_WIDTH;
        constraintExpandByHitbox = DEFAULT_CONSTRAINT_EXPAND_BY_HITBOX;
        pressurePlateFullBlock = DEFAULT_PRESSURE_PLATE_FULL_BLOCK;
        constraintFrontWidth = DEFAULT_CONSTRAINT_FRONT_WIDTH;
        constraintFrontHeight = DEFAULT_CONSTRAINT_FRONT_HEIGHT;
        constraintFrontLength = DEFAULT_CONSTRAINT_FRONT_LENGTH;
        constraintBackWidth = DEFAULT_CONSTRAINT_BACK_WIDTH;
        constraintBackHeight = DEFAULT_CONSTRAINT_BACK_HEIGHT;
        constraintBackLength = DEFAULT_CONSTRAINT_BACK_LENGTH;
        showYawArrows = DEFAULT_SHOW_YAW_ARROWS;
        arrowMode = DEFAULT_ARROW_MODE;
        showHitDistanceLines = DEFAULT_SHOW_HIT_DISTANCE_LINES;
        hitDistanceSelectedOnly = DEFAULT_HIT_DISTANCE_SELECTED_ONLY;
        hitDistanceGameReach = DEFAULT_HIT_DISTANCE_GAME_REACH;
        showHitbox = DEFAULT_SHOW_HITBOX;
        showFullHitbox = DEFAULT_SHOW_FULL_HITBOX;
        showSubtick = DEFAULT_SHOW_SUBTICK;
        showColEffects = DEFAULT_SHOW_COL_EFFECTS;
        showColHotbar = DEFAULT_SHOW_COL_HOTBAR;
        showConstraints = DEFAULT_SHOW_CONSTRAINTS;
        highlightOnGroundRows = DEFAULT_HIGHLIGHT_ON_GROUND_ROWS;
        showColA = DEFAULT_SHOW_COL_A;
        showColS = DEFAULT_SHOW_COL_S;
        showColD = DEFAULT_SHOW_COL_D;
        showColSprint = DEFAULT_SHOW_COL_SPRINT;
        showColSneak = DEFAULT_SHOW_COL_SNEAK;
        showColJump = DEFAULT_SHOW_COL_JUMP;
        showColYaw = DEFAULT_SHOW_COL_YAW;
        showColPitch = DEFAULT_SHOW_COL_PITCH;
        showColLeftClick = DEFAULT_SHOW_COL_LEFT_CLICK;
        showColRightClick = DEFAULT_SHOW_COL_RIGHT_CLICK;
        showColCloseInventory = DEFAULT_SHOW_COL_CLOSE_INVENTORY;
        showColTeleport = DEFAULT_SHOW_COL_TELEPORT;
        yawFlickSpeed = DEFAULT_YAW_FLICK_SPEED;
        pathRenderDistance = DEFAULT_PATH_RENDER_DISTANCE;
        dimOutsideRange = DEFAULT_DIM_OUTSIDE_RANGE;
        unlimitedPathRender = DEFAULT_UNLIMITED_PATH_RENDER;
        showPath = DEFAULT_SHOW_PATH;
        scrollbarSize = DEFAULT_SCROLLBAR_SIZE;
        scrollbarGrabMinSize = DEFAULT_SCROLLBAR_GRAB_MIN_SIZE;
        tickInfoPrecision = DEFAULT_TICK_INFO_PRECISION;
        solverStatsPrecision = DEFAULT_SOLVER_STATS_PRECISION;
        tickInfoStats = TickInfoConfig.defaultConfig(DEFAULT_TICK_INFO_PRECISION);
        scaleIndex = DEFAULT_SCALE_INDEX;
        recentFiles = new String[0];
        viewTickInfo = DEFAULT_VIEW_TICK_INFO;
        viewServerEvents = DEFAULT_VIEW_SERVER_EVENTS;
        viewPerf = DEFAULT_VIEW_PERF_INFO;
        viewAngleSolver = DEFAULT_VIEW_ANGLE_SOLVER;
        viewVelocityMap = DEFAULT_VIEW_VELOCITY_MAP;
        viewTurnProfile = DEFAULT_VIEW_TURN_PROFILE;
        viewSenseFinder = DEFAULT_VIEW_SENSE_FINDER;
        viewRoute = DEFAULT_VIEW_ROUTE;
        routeButtons = false;
        routeBudgetMs = DEFAULT_ROUTE_BUDGET_MS;
        senseFinderCountView = DEFAULT_SENSE_FINDER_COUNT_VIEW;
        viewOnejumpSetup = false;
        viewOnejumpKeys = false;
        onejumpMacroMode = 0;
        onejumpMacroDelayMs = 1000;
        onejumpTurnTiming = true;
        stratfinderGpu = false;
        onejumpOffsetLive = true;
        onejumpOffsetHover = true;
        onejumpStopKeysOnFail = false;
        onejumpStopTurnOnFail = false;
        viewRecorder = DEFAULT_VIEW_RECORDER;
        viewBlockOverrides = DEFAULT_VIEW_BLOCK_OVERRIDES;
        blockOverrideOutlinesDuringReplay = DEFAULT_BLOCK_OVERRIDE_OUTLINES_DURING_REPLAY;
        viewKeystrokes = DEFAULT_VIEW_KEYSTROKES;
        viewMouseStrokes = DEFAULT_VIEW_KEYSTROKES;
        viewMouseMovement = DEFAULT_VIEW_KEYSTROKES;
        turnProfileAttempts = DEFAULT_TURN_PROFILE_ATTEMPTS;
        onejumpSpreadAttempts = DEFAULT_ONEJUMP_SPREAD_ATTEMPTS;
        turnProfileShowRating = true;
        saveDebugValues = DEFAULT_SAVE_DEBUG_VALUES;
        experimentalBlockCapture = DEFAULT_EXPERIMENTAL_BLOCK_CAPTURE;
        keepInputTableOpen = DEFAULT_KEEP_INPUT_TABLE_OPEN;
        keepTickInfoOpen = DEFAULT_KEEP_TICK_INFO_OPEN;
        keepServerEventsOpen = DEFAULT_KEEP_SERVER_EVENTS_OPEN;
        undoRedoWithoutUi = DEFAULT_UNDO_REDO_WITHOUT_UI;
        System.arraycopy(DEFAULT_HUD_MESSAGE_COLOR, 0, hudMessageColor, 0, 4);
        hudMessageCount = DEFAULT_HUD_MESSAGE_COUNT;
        hudMessageScale = DEFAULT_HUD_MESSAGE_SCALE;
        hudMessageOrder = DEFAULT_HUD_MESSAGE_ORDER;
        keepBoxesDuringPlayback = DEFAULT_KEEP_BOXES_DURING_PLAYBACK;
        disableFlightDuringPlayback = DEFAULT_DISABLE_FLIGHT_DURING_PLAYBACK;
        pairedSimulation = DEFAULT_PAIRED_SIMULATION;
        pairedDamage = DEFAULT_PAIRED_DAMAGE;
        lockstepReplay = DEFAULT_LOCKSTEP_REPLAY;
        replayStartDelayTicks = DEFAULT_REPLAY_START_DELAY_TICKS;
        replayKeystrokesScroll = DEFAULT_REPLAY_KEYSTROKES_SCROLL;
    }
}
