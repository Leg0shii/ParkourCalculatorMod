package de.legoshi.parkourcalc.core.anglesolver.solver;

import de.legoshi.parkourcalc.core.McVersion;
import de.legoshi.parkourcalc.core.anglesolver.FlowVector;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

/** Byte-exact MC sprint-jump forward: a direct port of the real movement float chain (hard
 *  thresholds + exact MathHelper sine table + per-axis momentum cancellation). Reproduces the live
 *  SimulatorEntity to the ULP in X/Z for collision-free motion, so the solver stages optimize
 *  and report against it directly.
 *
 *  <p>Ground/air is authored per tick by {@link JumpPhysicsInputs#slipPerTick} (a ground value = on a
 *  surface, NaN = airborne) and jumps by {@link JumpPhysicsInputs#jumpPerTick}: a JUMP tick fires only
 *  while grounded, so a window with any number of jumps and intermediate landings runs the same path as
 *  a single jump. It still never simulates collision (no wall clamp; SweptCollision checks that
 *  separately) and does not clamp Y onto a surface, so posY between jumps is not physical; X/Z (all the
 *  solver constrains) stay byte-exact.
 *
 *  <p>Tick order (both eras): zero any sub-threshold motion carry, jump() impulse + sprint boost,
 *  ground/air accel pick, rotated-input add, move, gravity, friction multiply. The {@code modern} flag
 *  switches each stage's arithmetic between the legacy 1.8.9 float chain and the modern double chain
 *  (movementInputToVelocity); threshold is 0.005 in 1.8.x and 0.003 in 1.9+, per-axis vs combined-XZ
 *  via {@link #perAxisInertia}. */
public final class ExactJumpModel implements ForwardModel {

    /** MC's player combined-XZ momentum gate literal (LivingEntity.tickMovement), not 0.003*0.003. */
    private static final double COMBINED_INERTIA_SQ = 9.0E-6;

    private static final double LADDER_XZ_CAP = (double) 0.15F;
    private static final double FLUID_JUMP_BOOST = (double) 0.04F;
    private static final double WATER_DRAG = (double) 0.8F;
    private static final double WATER_SPRINT_DRAG = (double) 0.9F;
    private static final double WATER_PUSH = 0.014;
    private static final double LAVA_PUSH = 0.0023333333333333335;
    private static final double MIN_FLOW_LENGTH_SQ_262 = (double) 1.0E-5F;
    private static final double LAVA_PUSH_ULTRAWARM = 0.007;
    private static final double MIN_FLUID_PUSH = 0.0045000000000000005;
    private static final double MIN_FLUID_PUSH_BELOW = 0.003;
    private static final double NORMALIZE_EPSILON = 1.0E-4;
    private static final double MODERN_FLUID_GRAVITY = Constants.GRAVITY / 16.0;
    private static final double WEB_Y_SCALE = (double) 0.05F;
    private static final double WEAVING_WEB_XZ_SCALE = 0.5;
    private static final double WEAVING_WEB_Y_SCALE = 0.25;
    private static final double DOLPHINS_GRACE_DRAG = (double) 0.96F;
    private static final double COLLIDE_EPSILON = 1.0E-7;

    private static final float SQUARE_DIAG_INPUT = squareDiagInput();
    private static final float RAW_DIAG_INPUT = rawDiagInput();

    private static float rawDiagInput() {
        float dist = (float) Math.sqrt(2.0F);
        float n = 1.0F / dist;
        return n * 0.98F;
    }

    private static float squareDiagInput() {
        float dist = (float) Math.sqrt(2.0F);
        float n = 1.0F / dist;
        float s = n * 0.98F;
        float len = (float) Math.sqrt(s * s + s * s);
        float dirComp = s * (1.0F / len);
        float tan = 1.0F;
        float dtus = (float) Math.sqrt(1.0F + tan * tan);
        float modLen = Math.min(len * dtus, 1.0F);
        return dirComp * modLen;
    }

    private final double inertiaThreshold;
    private final boolean perAxisInertia;
    /** Modern arithmetic: double-pipeline movementInputToVelocity, 0.21600002F ground factor,
     *  double sprint-jump boost, Math.max'd jump impulse. False = the legacy 1.8.9 float moveFlying chain. */
    private final boolean modern;
    /** 26.x Mth.sin/cos: double-indexed lookup into the regenerated table (see McSineTable.sinStep262). */
    private final boolean sine262;
    private final boolean foldedInputRad;
    private final boolean floatSprintBoost;
    private final boolean byteAmplifier;
    private final VelocityPacketCodec velocityCodec;
    private final PhysicsVariant variant;

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern) {
        this(inertiaThreshold, perAxisInertia, modern, false);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262) {
        this(inertiaThreshold, perAxisInertia, modern, sine262, false);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262,
                          boolean foldedInputRad) {
        this(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, !modern);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262,
                          boolean foldedInputRad, boolean floatSprintBoost) {
        this(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, floatSprintBoost, false);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262,
                          boolean foldedInputRad, boolean floatSprintBoost, boolean byteAmplifier) {
        this(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, floatSprintBoost, byteAmplifier,
                VelocityPacketCodec.FIXED_POINT);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262,
                          boolean foldedInputRad, boolean floatSprintBoost, boolean byteAmplifier,
                          VelocityPacketCodec velocityCodec) {
        this(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, floatSprintBoost, byteAmplifier,
                velocityCodec, PhysicsVariant.VANILLA);
    }

    public ExactJumpModel(double inertiaThreshold, boolean perAxisInertia, boolean modern, boolean sine262,
                          boolean foldedInputRad, boolean floatSprintBoost, boolean byteAmplifier,
                          VelocityPacketCodec velocityCodec, PhysicsVariant variant) {
        this.inertiaThreshold = inertiaThreshold;
        this.perAxisInertia = perAxisInertia;
        this.modern = modern;
        this.sine262 = sine262;
        this.foldedInputRad = foldedInputRad;
        this.floatSprintBoost = floatSprintBoost;
        this.byteAmplifier = byteAmplifier;
        this.velocityCodec = velocityCodec == null ? VelocityPacketCodec.FIXED_POINT : velocityCodec;
        this.variant = variant;
    }

    public ExactJumpModel withByteAmplifier(boolean byteAmplifier) {
        return new ExactJumpModel(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, floatSprintBoost,
                byteAmplifier, velocityCodec, variant);
    }

    public ExactJumpModel withVelocityCodec(VelocityPacketCodec codec) {
        return new ExactJumpModel(inertiaThreshold, perAxisInertia, modern, sine262, foldedInputRad, floatSprintBoost,
                byteAmplifier, codec, variant);
    }

    public boolean byteAmplifier() {
        return byteAmplifier;
    }

    public VelocityPacketCodec velocityCodec() {
        return velocityCodec;
    }

    public ExactJumpModel withVariant(PhysicsVariant variant) {
        if (variant == null || variant.isVanilla()) return this;
        double thr = variant.inertiaThreshold != null ? variant.inertiaThreshold : inertiaThreshold;
        boolean perAxis = variant.perAxisInertia != null ? variant.perAxisInertia : perAxisInertia;
        return new ExactJumpModel(thr, perAxis, modern, sine262, foldedInputRad, floatSprintBoost, byteAmplifier,
                velocityCodec, variant);
    }

    private float tableSin(float rad) {
        return sine262 ? McSineTable.sinStep262(rad) : McSineTable.sinStep(rad);
    }

    private float tableCos(float rad) {
        return sine262 ? McSineTable.cosStep262(rad) : McSineTable.cosStep(rad);
    }

    public double inertiaThreshold() {
        return inertiaThreshold;
    }

    public boolean perAxisInertia() {
        return perAxisInertia;
    }

    public double combinedInertiaBound() {
        return Math.sqrt(COMBINED_INERTIA_SQ);
    }

    public Vec3dCore zeroSubThresholdVelocity(Vec3dCore v) {
        double vx = v.x;
        double vz = v.z;
        if (perAxisInertia) {
            if (Math.abs(vx) < inertiaThreshold) vx = 0.0;
            if (Math.abs(vz) < inertiaThreshold) vz = 0.0;
        } else if (vx * vx + vz * vz < COMBINED_INERTIA_SQ) {
            vx = 0.0;
            vz = 0.0;
        }
        return vx == v.x && vz == v.z ? v : new Vec3dCore(vx, v.y, vz);
    }

    public boolean modern() {
        return modern;
    }

    public boolean sine262() {
        return sine262;
    }

    public boolean airTapSprint() {
        return sine262;
    }

    public boolean foldedInputRad() {
        return modern || foldedInputRad;
    }

    public boolean floatSprintBoost() {
        return floatSprintBoost;
    }

    public boolean strafeBoost() {
        return variant.strafeBoost;
    }

    @Override
    public PhysicsVariant variant() {
        return variant;
    }

    public static float rawDiagonalInput() {
        return RAW_DIAG_INPUT;
    }

    public static float squareDiagonalInput() {
        return SQUARE_DIAG_INPUT;
    }

    public static boolean isTypedDiagonal(float forward, float strafe) {
        return Math.abs(forward) == 0.98F && Math.abs(strafe) == 0.98F;
    }

    /** Inertia rule for a loader's MC version. 1.8.x: per-axis 0.005, legacy float chain.
     *  1.12.x: per-axis 0.003, legacy float chain. 1.9 to 1.21.4: per-axis 0.003 on the modern
     *  double pipeline (1.21.5 is where the player switched to the combined-XZ gate); up to 1.20.4
     *  the sprint-jump boost is still the float product sin * 0.2F. 1.21.5+
     *  players (the modern default here): combined-XZ |v|^2 &lt; 9.0E-6. Year-versioned MC (26.x
     *  onward) additionally runs the rewritten double-indexed sine lookup. */
    public static ExactJumpModel forMcVersion(String mcVersion) {
        return eraModel(mcVersion).withByteAmplifier(McVersion.atMost(mcVersion, 20, 4))
                .withVelocityCodec(VelocityPacketCodec.forMcVersion(mcVersion));
    }

    private static ExactJumpModel eraModel(String mcVersion) {
        if (mcVersion != null && mcVersion.startsWith("1.8")) return new ExactJumpModel(0.005, true, false);
        if (mcVersion != null && mcVersion.startsWith("1.12")) return new ExactJumpModel(0.003, true, false, false, true);
        if (isPerAxisModernEra(mcVersion)) {
            return new ExactJumpModel(0.003, true, true, false, false, isFloatSprintBoostEra(mcVersion));
        }
        return new ExactJumpModel(0.003, false, true, McVersion.isYearVersioned(mcVersion));
    }

    static boolean isPerAxisModernEra(String mcVersion) {
        return McVersion.atMost(mcVersion, 21, 4) && McVersion.atLeast(mcVersion, 9, 0);
    }

    static boolean isFloatSprintBoostEra(String mcVersion) {
        return McVersion.atMost(mcVersion, 20, 4);
    }

    public static ExactJumpModel forMcVersion(String mcVersion, PhysicsVariant variant) {
        return forMcVersion(mcVersion).withVariant(variant);
    }

    @Override
    public ForwardPath forward(JumpPhysicsInputs scenario, double[] yawAbsDeg) {
        int n = yawAbsDeg.length;
        double[] posX = new double[n + 1];
        double[] posY = new double[n + 1];
        double[] posZ = new double[n + 1];
        double[] velX = new double[n + 1];
        double[] velY = new double[n + 1];
        double[] velZ = new double[n + 1];

        posX[0] = scenario.startPos.x;
        posY[0] = scenario.startPos.y;
        posZ[0] = scenario.startPos.z;
        velX[0] = scenario.initialVelocity.x;
        velY[0] = scenario.initialVelocity.y;
        velZ[0] = scenario.initialVelocity.z;

        ForwardPath path = new ForwardPath(posX, posY, posZ, velX, velY, velZ);
        stepRange(scenario, yawAbsDeg, 0, path);
        return path;
    }

    public static final class Plan {
        final JumpPhysicsInputs scenario;
        final int n;
        final boolean fastNormal;
        final boolean[] isJump;
        final boolean[] isSprintJump;
        final boolean[] hasInput;
        final boolean[] shapesBelow;
        final float[] f4;
        final double[] sw;
        final double[] fw;
        final float[] strafeF;
        final float[] forwardF;

        Plan(JumpPhysicsInputs scenario, int n, boolean fastNormal, boolean[] isJump, boolean[] isSprintJump,
             boolean[] hasInput, boolean[] shapesBelow, float[] f4, double[] sw, double[] fw,
             float[] strafeF, float[] forwardF) {
            this.scenario = scenario;
            this.n = n;
            this.fastNormal = fastNormal;
            this.isJump = isJump;
            this.isSprintJump = isSprintJump;
            this.hasInput = hasInput;
            this.shapesBelow = shapesBelow;
            this.f4 = f4;
            this.sw = sw;
            this.fw = fw;
            this.strafeF = strafeF;
            this.forwardF = forwardF;
        }
    }

    public Plan compilePlan(JumpPhysicsInputs scenario) {
        int n = scenario.numTicks;
        boolean fast = scenario.lastDamageTick() < 0
                && isPlainNormal(scenario.surfacePerTick, scenario.flowPerTick, scenario.endFlowPerTick, 0, n);
        if (!fast) {
            return new Plan(scenario, n, false, null, null, null, null, null, null, null, null, null);
        }
        boolean[] isJump = new boolean[n];
        boolean[] isSprintJump = new boolean[n];
        boolean[] hasInput = new boolean[n];
        boolean[] shapesBelow = new boolean[n];
        float[] f4Arr = new float[n];
        double[] swArr = modern ? new double[n] : null;
        double[] fwArr = modern ? new double[n] : null;
        float[] strArr = modern ? null : new float[n];
        float[] fwdArr = modern ? null : new float[n];
        boolean liveAir = modern || scenario.variant.liveAirSprintFactor;
        for (int t = 0; t < n; t++) {
            double slipOv = scenario.slipAt(t);
            boolean contact = !Double.isNaN(slipOv);
            float slipF = contact ? (float) slipOv : Constants.SLIP_F;
            boolean jumpTick = scenario.jumpAt(t) && contact;
            boolean sprint = scenario.sprintAt(t);
            isJump[t] = jumpTick;
            isSprintJump[t] = jumpTick && sprint;
            shapesBelow[t] = modern && contact && !jumpTick;
            float f4;
            float accelSpeed;
            if (contact) {
                f4 = slipF * 0.91F;
                float ground = modern ? 0.21600002F / (slipF * slipF * slipF) : 0.16277136F / (f4 * f4 * f4);
                accelSpeed = Constants.attrValueF(scenario.factorAmpAt(t), scenario.factorSlownessAt(t), sprint) * ground;
            } else {
                f4 = 0.91F;
                boolean airSprint = liveAir ? sprint : scenario.factorSprintAt(t);
                accelSpeed = airSprint ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
            }
            f4Arr[t] = f4;
            float forward = scenario.forwardAt(t);
            float strafe;
            if (scenario.strafeAt(t) && !jumpTick) {
                if (!variant.strafeBoost) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = scenario.strafeSignAt(t) * RAW_DIAG_INPUT;
                } else if (sine262) {
                    forward = Math.signum(forward) * SQUARE_DIAG_INPUT;
                    strafe = scenario.strafeSignAt(t) * SQUARE_DIAG_INPUT;
                } else {
                    strafe = scenario.strafeSignAt(t) * 1.0F * 0.98F;
                }
            } else {
                strafe = scenario.strafeInputAt(t);
                if (!variant.strafeBoost && isTypedDiagonal(forward, strafe)) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = Math.signum(strafe) * RAW_DIAG_INPUT;
                }
            }
            if (modern) {
                double sw = (double) strafe;
                double fw = (double) forward;
                double lenSq = sw * sw + fw * fw;
                if (lenSq >= 1.0E-7) {
                    if (lenSq > 1.0) {
                        double len = Math.sqrt(lenSq);
                        sw /= len;
                        fw /= len;
                    }
                    swArr[t] = sw * (double) accelSpeed;
                    fwArr[t] = fw * (double) accelSpeed;
                    hasInput[t] = true;
                }
            } else {
                float fm = strafe * strafe + forward * forward;
                if (fm >= 1.0E-4F) {
                    fm = (float) Math.sqrt((double) fm);
                    if (fm < 1.0F) fm = 1.0F;
                    fm = accelSpeed / fm;
                    strafe *= fm;
                    forward *= fm;
                    if (variant.newTouch && BpkNewTouch.applies(strafe, forward)) {
                        float s = strafe;
                        strafe = BpkNewTouch.strafeAfter(s, forward);
                        forward = BpkNewTouch.forwardAfter(s, forward);
                    }
                    strArr[t] = strafe;
                    fwdArr[t] = forward;
                    hasInput[t] = true;
                }
            }
        }
        return new Plan(scenario, n, true, isJump, isSprintJump, hasInput, shapesBelow, f4Arr,
                swArr, fwArr, strArr, fwdArr);
    }

    public void stepRange(Plan plan, double[] yawAbsDeg, int from, ForwardPath path) {
        if (!plan.fastNormal || yawAbsDeg.length != plan.n) {
            stepRange(plan.scenario, yawAbsDeg, from, path);
            return;
        }
        int n = plan.n;
        SolveClock.charge(SolveClock.TICK, n - from);
        double[] posX = path.posX, posY = path.posY, posZ = path.posZ;
        double[] velX = path.velX, velY = path.velY, velZ = path.velZ;
        double thr = inertiaThreshold;
        boolean perAxis = perAxisInertia;
        boolean[] isJump = plan.isJump;
        boolean[] isSprintJump = plan.isSprintJump;
        boolean[] hasInput = plan.hasInput;
        float[] f4Arr = plan.f4;
        if (modern) {
            boolean[] shapesBelow = plan.shapesBelow;
            double[] swArr = plan.sw;
            double[] fwArr = plan.fw;
            boolean fltBoost = floatSprintBoost;
            for (int t = from; t < n; t++) {
                double vx = velX[t];
                double vy = velY[t];
                double vz = velZ[t];
                if (perAxis) {
                    if (Math.abs(vx) < thr) vx = 0.0;
                    if (Math.abs(vy) < thr) vy = 0.0;
                    if (Math.abs(vz) < thr) vz = 0.0;
                } else {
                    if (vx * vx + vz * vz < COMBINED_INERTIA_SQ) { vx = 0.0; vz = 0.0; }
                    if (Math.abs(vy) < thr) vy = 0.0;
                }
                float yawF = (float) yawAbsDeg[t];
                if (isJump[t]) vy = Math.max((double) Constants.JUMP_VEL_F, vy);
                boolean sj = isSprintJump[t];
                boolean hi = hasInput[t];
                if (sj || hi) {
                    float rad = yawF * (float) (Math.PI / 180.0);
                    float sinD = tableSin(rad);
                    float cosD = tableCos(rad);
                    if (sj) {
                        if (fltBoost) {
                            vx -= sinD * 0.2F;
                            vz += cosD * 0.2F;
                        } else {
                            vx += -sinD * 0.2;
                            vz += cosD * 0.2;
                        }
                    }
                    if (hi) {
                        double sw = swArr[t];
                        double fw = fwArr[t];
                        vx += sw * (double) cosD - fw * (double) sinD;
                        vz += fw * (double) cosD + sw * (double) sinD;
                    }
                }
                if (shapesBelow[t]) {
                    posX[t + 1] = posX[t] + (Math.abs(vx) < COLLIDE_EPSILON ? 0.0 : vx);
                    posZ[t + 1] = posZ[t] + (Math.abs(vz) < COLLIDE_EPSILON ? 0.0 : vz);
                } else {
                    posX[t + 1] = posX[t] + vx;
                    posZ[t + 1] = posZ[t] + vz;
                }
                posY[t + 1] = posY[t] + vy;
                double f = (double) f4Arr[t];
                velX[t + 1] = vx * f;
                velZ[t + 1] = vz * f;
                velY[t + 1] = (vy - Constants.GRAVITY) * (double) Constants.Y_DRAG_F;
            }
        } else {
            float[] strArr = plan.strafeF;
            float[] fwdArr = plan.forwardF;
            boolean folded = foldedInputRad;
            for (int t = from; t < n; t++) {
                double vx = velX[t];
                double vy = velY[t];
                double vz = velZ[t];
                if (perAxis) {
                    if (Math.abs(vx) < thr) vx = 0.0;
                    if (Math.abs(vy) < thr) vy = 0.0;
                    if (Math.abs(vz) < thr) vz = 0.0;
                } else {
                    if (vx * vx + vz * vz < COMBINED_INERTIA_SQ) { vx = 0.0; vz = 0.0; }
                    if (Math.abs(vy) < thr) vy = 0.0;
                }
                float yawF = (float) yawAbsDeg[t];
                if (isJump[t]) vy = (double) Constants.JUMP_VEL_F;
                boolean sj = isSprintJump[t];
                boolean hi = hasInput[t];
                if (folded) {
                    if (sj || hi) {
                        float rad = yawF * (float) (Math.PI / 180.0);
                        float sinD = tableSin(rad);
                        float cosD = tableCos(rad);
                        if (sj) {
                            vx -= sinD * 0.2F;
                            vz += cosD * 0.2F;
                        }
                        if (hi) {
                            float strafe = strArr[t];
                            float forward = fwdArr[t];
                            vx += (double) (strafe * cosD - forward * sinD);
                            vz += (double) (forward * cosD + strafe * sinD);
                        }
                    }
                } else {
                    if (sj) {
                        float fj = yawF * (float) (Math.PI / 180.0);
                        vx -= tableSin(fj) * 0.2F;
                        vz += tableCos(fj) * 0.2F;
                    }
                    if (hi) {
                        float rad = yawF * (float) Math.PI / 180.0F;
                        float sinD = tableSin(rad);
                        float cosD = tableCos(rad);
                        float strafe = strArr[t];
                        float forward = fwdArr[t];
                        vx += (double) (strafe * cosD - forward * sinD);
                        vz += (double) (forward * cosD + strafe * sinD);
                    }
                }
                posX[t + 1] = posX[t] + vx;
                posY[t + 1] = posY[t] + vy;
                posZ[t + 1] = posZ[t] + vz;
                double f = (double) f4Arr[t];
                velX[t + 1] = vx * f;
                velZ[t + 1] = vz * f;
                velY[t + 1] = (vy - Constants.GRAVITY) * (double) Constants.Y_DRAG_F;
            }
        }
    }

    private static boolean isPlainNormal(SurfaceKind[] surf, FlowVector[] flow, FlowVector[] endFlow, int from, int n) {
        if (surf != null) {
            int lim = Math.min(n, surf.length);
            for (int t = from; t < lim; t++) {
                SurfaceKind k = surf[t];
                if (k != null && k != SurfaceKind.NORMAL) return false;
            }
        }
        if (flow != null) {
            int lim = Math.min(n, flow.length);
            for (int t = from; t < lim; t++) {
                FlowVector f = flow[t];
                if (f != null && f != FlowVector.NONE && f.pushes()) return false;
            }
        }
        if (endFlow != null) {
            int lim = Math.min(n, endFlow.length);
            for (int t = from; t < lim; t++) {
                FlowVector f = endFlow[t];
                if (f != null && f != FlowVector.NONE && f.pushes()) return false;
            }
        }
        return true;
    }

    private void stepRangePlain(JumpPhysicsInputs scenario, double[] yawAbsDeg, int from, ForwardPath path) {
        int n = yawAbsDeg.length;
        double[] posX = path.posX, posY = path.posY, posZ = path.posZ;
        double[] velX = path.velX, velY = path.velY, velZ = path.velZ;
        double thr = inertiaThreshold;
        boolean perAxis = perAxisInertia;
        boolean liveAir = modern || scenario.variant.liveAirSprintFactor;
        double[] slipArr = scenario.slipPerTick;
        boolean[] jumpArr = scenario.jumpPerTick;
        int jumpTick = scenario.jumpTick;
        boolean[] sprintArr = scenario.sprintPerTick;
        boolean[] strafeMask = scenario.strafePerTick;
        int[] strafeSignArr = scenario.strafeSignPerTick;
        int defaultStrafeSign = scenario.strafeSign;
        float[] fwdArr = scenario.forwardInputPerTick;
        float[] strArr = scenario.strafeInputPerTick;
        boolean boostAllowed = variant.strafeBoost;
        boolean newTouch = variant.newTouch;
        for (int t = from; t < n; t++) {
            double vx = velX[t];
            double vy = velY[t];
            double vz = velZ[t];
            if (perAxis) {
                if (Math.abs(vx) < thr) vx = 0.0;
                if (Math.abs(vy) < thr) vy = 0.0;
                if (Math.abs(vz) < thr) vz = 0.0;
            } else {
                if (vx * vx + vz * vz < COMBINED_INERTIA_SQ) { vx = 0.0; vz = 0.0; }
                if (Math.abs(vy) < thr) vy = 0.0;
            }
            float yawF = (float) yawAbsDeg[t];
            double slipOv = (slipArr == null || t >= slipArr.length) ? Double.NaN : slipArr[t];
            boolean contact = !Double.isNaN(slipOv);
            boolean jump = jumpArr != null ? (t < jumpArr.length && jumpArr[t]) : (jumpTick >= 0 && t == jumpTick);
            boolean isJumpTick = jump && contact;
            boolean sprint = sprintArr == null || (t < sprintArr.length && sprintArr[t]);
            boolean hasJumpTrig = false;
            float jSin = 0.0F;
            float jCos = 0.0F;
            if (isJumpTick) {
                if (modern) {
                    vy = Math.max((double) Constants.JUMP_VEL_F, vy);
                    if (sprint) {
                        float fj = yawF * (float) (Math.PI / 180.0);
                        jSin = tableSin(fj);
                        jCos = tableCos(fj);
                        hasJumpTrig = true;
                        if (floatSprintBoost) {
                            vx -= jSin * 0.2F;
                            vz += jCos * 0.2F;
                        } else {
                            vx += -jSin * 0.2;
                            vz += jCos * 0.2;
                        }
                    }
                } else {
                    vy = (double) Constants.JUMP_VEL_F;
                    if (sprint) {
                        float fj = yawF * (float) (Math.PI / 180.0);
                        jSin = tableSin(fj);
                        jCos = tableCos(fj);
                        hasJumpTrig = foldedInputRad;
                        vx -= jSin * 0.2F;
                        vz += jCos * 0.2F;
                    }
                }
            }
            float f4;
            float accelSpeed;
            if (contact) {
                float slipF = (float) slipOv;
                f4 = slipF * 0.91F;
                float ground = modern ? 0.21600002F / (slipF * slipF * slipF) : 0.16277136F / (f4 * f4 * f4);
                accelSpeed = Constants.attrValueF(scenario.factorAmpAt(t), scenario.factorSlownessAt(t), sprint) * ground;
            } else {
                f4 = 0.91F;
                boolean airSprint = liveAir ? sprint : scenario.factorSprintAt(t);
                accelSpeed = airSprint ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
            }
            float forward = (fwdArr == null || t >= fwdArr.length) ? 0.98F : fwdArr[t];
            float strafe;
            if (strafeMask != null && t < strafeMask.length && strafeMask[t] && !isJumpTick) {
                int sgn = (strafeSignArr == null || t >= strafeSignArr.length) ? defaultStrafeSign : strafeSignArr[t];
                if (!boostAllowed) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = sgn * RAW_DIAG_INPUT;
                } else if (sine262) {
                    forward = Math.signum(forward) * SQUARE_DIAG_INPUT;
                    strafe = sgn * SQUARE_DIAG_INPUT;
                } else {
                    strafe = sgn * 0.98F;
                }
            } else {
                strafe = (strArr == null || t >= strArr.length) ? 0.0F : strArr[t];
                if (!boostAllowed && isTypedDiagonal(forward, strafe)) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = Math.signum(strafe) * RAW_DIAG_INPUT;
                }
            }
            if (modern) {
                double sw = (double) strafe;
                double fw = (double) forward;
                double lenSq = sw * sw + fw * fw;
                if (lenSq >= 1.0E-7) {
                    if (lenSq > 1.0) {
                        double len = Math.sqrt(lenSq);
                        sw /= len;
                        fw /= len;
                    }
                    sw *= (double) accelSpeed;
                    fw *= (double) accelSpeed;
                    float sinD;
                    float cosD;
                    if (hasJumpTrig) {
                        sinD = jSin;
                        cosD = jCos;
                    } else {
                        float rad = yawF * (float) (Math.PI / 180.0);
                        sinD = tableSin(rad);
                        cosD = tableCos(rad);
                    }
                    vx += sw * (double) cosD - fw * (double) sinD;
                    vz += fw * (double) cosD + sw * (double) sinD;
                }
                if (contact && !isJumpTick) {
                    posX[t + 1] = posX[t] + (Math.abs(vx) < COLLIDE_EPSILON ? 0.0 : vx);
                    posZ[t + 1] = posZ[t] + (Math.abs(vz) < COLLIDE_EPSILON ? 0.0 : vz);
                } else {
                    posX[t + 1] = posX[t] + vx;
                    posZ[t + 1] = posZ[t] + vz;
                }
            } else {
                float fm = strafe * strafe + forward * forward;
                if (fm >= 1.0E-4F) {
                    fm = (float) Math.sqrt((double) fm);
                    if (fm < 1.0F) fm = 1.0F;
                    fm = accelSpeed / fm;
                    strafe *= fm;
                    forward *= fm;
                    if (newTouch && BpkNewTouch.applies(strafe, forward)) {
                        float s = strafe;
                        strafe = BpkNewTouch.strafeAfter(s, forward);
                        forward = BpkNewTouch.forwardAfter(s, forward);
                    }
                    float sinD;
                    float cosD;
                    if (hasJumpTrig) {
                        sinD = jSin;
                        cosD = jCos;
                    } else {
                        float rad = foldedInputRad ? yawF * (float) (Math.PI / 180.0) : yawF * (float) Math.PI / 180.0F;
                        sinD = tableSin(rad);
                        cosD = tableCos(rad);
                    }
                    vx += (double) (strafe * cosD - forward * sinD);
                    vz += (double) (forward * cosD + strafe * sinD);
                }
                posX[t + 1] = posX[t] + vx;
                posZ[t + 1] = posZ[t] + vz;
            }
            posY[t + 1] = posY[t] + vy;
            double f = (double) f4;
            velX[t + 1] = vx * f;
            velZ[t + 1] = vz * f;
            velY[t + 1] = (vy - Constants.GRAVITY) * (double) Constants.Y_DRAG_F;
        }
    }

    /** Recompute {@code path} in place for ticks {@code [from, n)}, reusing the existing pos/vel at index
     *  {@code from} as the seed. The single-tick step depends only on the velocity carried into the tick, so
     *  a change to {@code yawAbsDeg[from]} (or any later facing) leaves indices {@code <= from} untouched and
     *  this recomputes exactly the affected tail. Lets a local search re-evaluate a one-facing perturbation
     *  in {@code O(n - from)} instead of {@code O(n)}; the full {@link #forward} is {@code stepRange(.,.,0,.)}.
     *  {@code path} must carry velocity arrays (built by {@link #forward}). Byte-identical to a full forward. */
    @Override
    public void stepRange(JumpPhysicsInputs scenario, double[] yawAbsDeg, int from, ForwardPath path) {
        int n = yawAbsDeg.length;
        SolveClock.charge(SolveClock.TICK, n - from);
        int lastDamage = scenario.lastDamageTick();
        if (lastDamage < from && isPlainNormal(scenario.surfacePerTick, scenario.flowPerTick, scenario.endFlowPerTick, from, n)) {
            stepRangePlain(scenario, yawAbsDeg, from, path);
            return;
        }
        double[] posX = path.posX, posY = path.posY, posZ = path.posZ;
        double[] velX = path.velX, velY = path.velY, velZ = path.velZ;
        double thr = inertiaThreshold;
        double[] server = lastDamage >= from ? serverCarry(scenario, yawAbsDeg, from) : null;

        for (int t = from; t < n; t++) {
            double vx = velX[t];
            double vy = velY[t];
            double vz = velZ[t];

            SurfaceKind kind = scenario.surfaceAt(t);
            boolean water = kind == SurfaceKind.WATER;
            boolean fluid = water || kind == SurfaceKind.LAVA;
            FlowVector flow = scenario.flowAt(t);
            if (flow != FlowVector.NONE && flow.pushes() && (modern || water)) {
                boolean lavaFlow = kind == SurfaceKind.LAVA || (!water && flow.lava);
                double[] push = fluidPush(flow, lavaFlow, scenario.ultrawarm, vx, vz);
                vx += push[0];
                vz += push[1];
            }

            // (1) momentum cancellation, top of tick, on the post-friction carry from last tick.
            if (perAxisInertia) {
                if (Math.abs(vx) < thr) vx = 0.0;
                if (Math.abs(vy) < thr) vy = 0.0;
                if (Math.abs(vz) < thr) vz = 0.0;
            } else {
                if (vx * vx + vz * vz < COMBINED_INERTIA_SQ) { vx = 0.0; vz = 0.0; }
                if (Math.abs(vy) < thr) vy = 0.0;
            }

            float yawF = (float) yawAbsDeg[t];

            // (2) ground/air + jump, authored per tick (see class doc). jump() uses (float)(Math.PI/180.0)
            // for its rad cast (distinct from moveFlying's in step (4)).
            int amp = scenario.factorAmpAt(t);
            int slow = scenario.factorSlownessAt(t);
            double slipOv = scenario.slipAt(t);
            boolean contact = !Double.isNaN(slipOv);
            float slipF = contact ? (float) slipOv : Constants.SLIP_F;
            boolean fluidGroundJump = modern && fluid && contact && scenario.jumpAt(t);
            boolean isJumpTick = fluidGroundJump || (!fluid && scenario.jumpAt(t) && contact);
            boolean sprint = scenario.sprintAt(t);
            boolean airSprint = modern || scenario.variant.liveAirSprintFactor ? sprint : scenario.factorSprintAt(t);
            if (modern && water && scenario.sneakAt(t)) {
                vy -= FLUID_JUMP_BOOST;
            }
            if (fluid && scenario.jumpAt(t) && !fluidGroundJump) {
                vy += FLUID_JUMP_BOOST;
            }
            if (isJumpTick) {
                if (modern) {
                    // jump(): Math.max'd impulse; the sprint boost is double (float sin widened, * 0.2)
                    // from 1.20.5 on and the float product sin * 0.2F (then widened) up to 1.20.4.
                    vy = Math.max((double) Constants.JUMP_VEL_F, vy);
                    if (sprint) {
                        float fj = yawF * (float) (Math.PI / 180.0);
                        if (floatSprintBoost) {
                            vx -= tableSin(fj) * 0.2F;
                            vz += tableCos(fj) * 0.2F;
                        } else {
                            vx += -tableSin(fj) * 0.2;
                            vz += tableCos(fj) * 0.2;
                        }
                    }
                } else {
                    vy = (double) Constants.JUMP_VEL_F;
                    if (sprint) {
                        float fj = yawF * (float) (Math.PI / 180.0);
                        vx -= tableSin(fj) * 0.2F;
                        vz += tableCos(fj) * 0.2F;
                    }
                }
            }

            // (3) accel regime; sprint is authored per tick (gh-120). Modern ground factor divides by the
            // raw slipperiness cube (getMovementSpeed(slipperiness)); legacy by the friction (slip*0.91) cube.
            float f4;
            float accelSpeed;
            if (fluid) {
                f4 = 0.91F;
                accelSpeed = 0.02F;
            } else if (contact) {
                f4 = slipF * 0.91F;
                float ground = modern ? 0.21600002F / (slipF * slipF * slipF) : 0.16277136F / (f4 * f4 * f4);
                accelSpeed = Constants.attrValueF(amp, slow, sprint) * ground;
            } else {
                f4 = 0.91F;
                accelSpeed = airSprint ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
            }

            // (4) input acceleration. Inputs are authored per tick (gh-102): force-45 ticks carry the W+A
            // assumption (W-only on the grounded jump tick), every other tick runs the user's own keys.
            float forward = scenario.forwardAt(t);
            float strafe;
            if (scenario.strafeAt(t) && !isJumpTick) {
                if (!variant.strafeBoost) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = scenario.strafeSignAt(t) * RAW_DIAG_INPUT;
                } else if (sine262) {
                    forward = Math.signum(forward) * SQUARE_DIAG_INPUT;
                    strafe = scenario.strafeSignAt(t) * SQUARE_DIAG_INPUT;
                } else {
                    strafe = scenario.strafeSignAt(t) * 1.0F * 0.98F;
                }
            } else {
                strafe = scenario.strafeInputAt(t);
                if (!variant.strafeBoost && isTypedDiagonal(forward, strafe)) {
                    forward = Math.signum(forward) * RAW_DIAG_INPUT;
                    strafe = Math.signum(strafe) * RAW_DIAG_INPUT;
                }
            }
            if (modern) {
                // Entity.movementInputToVelocity: double pipeline, double 1e-7 gate, Vec3d.normalize only
                // above unit length, multiply(speed) and the rotation all in double with widened float trig.
                double sw = (double) strafe;
                double fw = (double) forward;
                double lenSq = sw * sw + fw * fw;
                if (lenSq >= 1.0E-7) {
                    if (lenSq > 1.0) {
                        double len = Math.sqrt(lenSq);
                        sw /= len;
                        fw /= len;
                    }
                    sw *= (double) accelSpeed;
                    fw *= (double) accelSpeed;
                    float rad = yawF * (float) (Math.PI / 180.0);
                    float sinD = tableSin(rad);
                    float cosD = tableCos(rad);
                    vx += sw * (double) cosD - fw * (double) sinD;
                    vz += fw * (double) cosD + sw * (double) sinD;
                }
            } else {
                // Legacy moveFlying(strafe, forward, accelSpeed), in float. moveFlying uses
                // rotationYaw*(float)PI/180F for its rad cast (distinct from jump()'s cast).
                float fm = strafe * strafe + forward * forward;
                if (fm >= 1.0E-4F) {
                    fm = (float) Math.sqrt((double) fm);
                    if (fm < 1.0F) fm = 1.0F;
                    fm = accelSpeed / fm;
                    strafe *= fm;
                    forward *= fm;
                    if (variant.newTouch && BpkNewTouch.applies(strafe, forward)) {
                        float s = strafe;
                        strafe = BpkNewTouch.strafeAfter(s, forward);
                        forward = BpkNewTouch.forwardAfter(s, forward);
                    }
                    float rad = foldedInputRad ? yawF * (float) (Math.PI / 180.0) : yawF * (float) Math.PI / 180.0F;
                    float sinD = tableSin(rad);
                    float cosD = tableCos(rad);
                    vx += (double) (strafe * cosD - forward * sinD);
                    vz += (double) (forward * cosD + strafe * sinD);
                }
            }

            if (kind == SurfaceKind.LADDER) {
                if (vx < -LADDER_XZ_CAP) vx = -LADDER_XZ_CAP;
                else if (vx > LADDER_XZ_CAP) vx = LADDER_XZ_CAP;
                if (vz < -LADDER_XZ_CAP) vz = -LADDER_XZ_CAP;
                else if (vz > LADDER_XZ_CAP) vz = LADDER_XZ_CAP;
                double ladderFloor = modern ? (double) -0.15F : -0.15;
                if (vy < ladderFloor) vy = ladderFloor;
                if (scenario.sneakAt(t) && vy < 0.0) vy = 0.0;
            }

            // (5) move (collision-free): position uses pre-gravity velocity.
            if (kind == SurfaceKind.COBWEB) {
                boolean weaving = scenario.weavingAt(t);
                double webXz = weaving ? WEAVING_WEB_XZ_SCALE : 0.25;
                posX[t + 1] = posX[t] + vx * webXz;
                posY[t + 1] = posY[t] + vy * (weaving ? WEAVING_WEB_Y_SCALE : WEB_Y_SCALE);
                posZ[t + 1] = posZ[t] + vz * webXz;
                vx = 0.0;
                vy = 0.0;
                vz = 0.0;
            } else {
                boolean shapesBelow = modern && contact && !fluid && !isJumpTick;
                posX[t + 1] = posX[t] + (shapesBelow && Math.abs(vx) < COLLIDE_EPSILON ? 0.0 : vx);
                posY[t + 1] = posY[t] + vy;
                posZ[t + 1] = posZ[t] + (shapesBelow && Math.abs(vz) < COLLIDE_EPSILON ? 0.0 : vz);
            }

            if (modern && kind == SurfaceKind.LADDER && scenario.jumpAt(t)) {
                vy = 0.2;
            }

            if (kind == SurfaceKind.SOULSAND) {
                if (modern) {
                    double soulFactor = (double) 0.4F;
                    vx *= soulFactor;
                    vz *= soulFactor;
                } else {
                    int cells = scenario.soulsandCellsAt(t);
                    for (int c = 0; c < cells; c++) {
                        vx *= 0.4;
                        vz *= 0.4;
                    }
                }
            }

            FlowVector endFlow = scenario.endFlowAt(t);
            if (endFlow.pushes() && (modern || !endFlow.lava)) {
                double[] push = fluidPush(endFlow, endFlow.lava, scenario.ultrawarm, vx, vz);
                vx += push[0];
                vz += push[1];
            }

            // (6) gravity then friction multiply, carried into next tick.
            if (fluid) {
                if (!modern) {
                    double fluidDrag = water ? WATER_DRAG : 0.5;
                    velX[t + 1] = vx * fluidDrag;
                    velZ[t + 1] = vz * fluidDrag;
                    velY[t + 1] = vy * fluidDrag - 0.02;
                } else if (water) {
                    double hDrag = scenario.dolphinsGraceAt(t) ? DOLPHINS_GRACE_DRAG : sprint ? WATER_SPRINT_DRAG : WATER_DRAG;
                    double yd = vy * WATER_DRAG;
                    if (!sprint) {
                        yd -= MODERN_FLUID_GRAVITY;
                    }
                    velX[t + 1] = vx * hDrag;
                    velZ[t + 1] = vz * hDrag;
                    velY[t + 1] = yd;
                } else if (contact) {
                    double yd = vy * WATER_DRAG;
                    if (!sprint) {
                        yd -= MODERN_FLUID_GRAVITY;
                    }
                    velX[t + 1] = vx * 0.5;
                    velZ[t + 1] = vz * 0.5;
                    velY[t + 1] = yd - 0.02;
                } else {
                    velX[t + 1] = vx * 0.5;
                    velZ[t + 1] = vz * 0.5;
                    velY[t + 1] = vy * 0.5 - 0.02;
                }
            } else {
                velX[t + 1] = vx * (double) f4;
                velZ[t + 1] = vz * (double) f4;
                velY[t + 1] = (vy - Constants.GRAVITY) * (double) Constants.Y_DRAG_F;
            }

            if (server != null && t <= lastDamage) {
                serverImpulse(scenario, yawAbsDeg, t, server);
                if (scenario.damageAt(t)) {
                    Vec3dCore packet = velocityCodec.quantize(new Vec3dCore(server[0], scenario.packetYOrRestAt(t), server[1]));
                    velX[t + 1] = packet.x;
                    velY[t + 1] = packet.y;
                    velZ[t + 1] = packet.z;
                }
                serverTravel(scenario, t, server);
            }
        }
    }

    private double[] fluidPush(FlowVector flow, boolean lavaFlow, boolean ultrawarm, double vx, double vz) {
        double scale = !lavaFlow ? WATER_PUSH : ultrawarm ? LAVA_PUSH_ULTRAWARM : LAVA_PUSH;
        double px;
        double pz;
        if (modern) {
            if (sine262 && flow.x * flow.x + flow.z * flow.z < MIN_FLOW_LENGTH_SQ_262) return new double[] {0.0, 0.0};
            px = flow.x * scale;
            pz = flow.z * scale;
            if (Math.abs(vx) < MIN_FLUID_PUSH_BELOW && Math.abs(vz) < MIN_FLUID_PUSH_BELOW) {
                double len = Math.sqrt(px * px + pz * pz);
                if (len < MIN_FLUID_PUSH) {
                    if (len < NORMALIZE_EPSILON) {
                        px = 0.0;
                        pz = 0.0;
                    } else {
                        px = px / len * MIN_FLUID_PUSH;
                        pz = pz / len * MIN_FLUID_PUSH;
                    }
                }
            }
        } else {
            double len = Math.sqrt(flow.x * flow.x + flow.z * flow.z);
            if (len < NORMALIZE_EPSILON) {
                px = 0.0;
                pz = 0.0;
            } else {
                px = flow.x / len * scale;
                pz = flow.z / len * scale;
            }
        }
        return new double[] {px, pz};
    }

    public double[] serverCarry(JumpPhysicsInputs scenario, double[] yawAbsDeg, int upTo) {
        double[] server = {scenario.incomingServerX(), scenario.incomingServerZ()};
        for (int t = 0; t < upTo; t++) {
            serverImpulse(scenario, yawAbsDeg, t, server);
            serverTravel(scenario, t, server);
        }
        return server;
    }

    private void serverImpulse(JumpPhysicsInputs scenario, double[] yawAbsDeg, int t, double[] server) {
        if (!scenario.serverBoostAt(t)) return;
        float yawPrev = t > 0 ? (float) yawAbsDeg[t - 1] : scenario.startYaw;
        float fj = yawPrev * (float) (Math.PI / 180.0);
        if (modern && !floatSprintBoost) {
            server[0] += -tableSin(fj) * 0.2;
            server[1] += tableCos(fj) * 0.2;
        } else {
            server[0] -= tableSin(fj) * 0.2F;
            server[1] += tableCos(fj) * 0.2F;
        }
    }

    private void serverTravel(JumpPhysicsInputs scenario, int t, double[] server) {
        double sx = server[0];
        double sz = server[1];
        if (perAxisInertia) {
            if (Math.abs(sx) < inertiaThreshold) sx = 0.0;
            if (Math.abs(sz) < inertiaThreshold) sz = 0.0;
        } else if (sx * sx + sz * sz < COMBINED_INERTIA_SQ) {
            sx = 0.0;
            sz = 0.0;
        }
        float f = scenario.serverFrictionAt(t);
        server[0] = sx * (double) f;
        server[1] = sz * (double) f;
    }
}
