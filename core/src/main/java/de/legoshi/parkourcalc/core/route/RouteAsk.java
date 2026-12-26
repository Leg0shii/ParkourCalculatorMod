package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.ButtonHint;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;

final class RouteAsk {

    static final int MOST_TICKS = 1000;

    boolean shortens;
    boolean smooths;
    boolean alone;
    boolean presses;
    boolean startsInAir;
    int threads;
    int first;
    int most = MOST_TICKS;
    long budget = 120_000_000_000L;
    int lead;
    float pitch;
    InputRow template;
    State start;
    State leadStart;
    State end;
    List<InputRow> before = new ArrayList<InputRow>();
    List<InputRow> old = new ArrayList<InputRow>();
    List<InputRow> later = new ArrayList<InputRow>();
    List<Vec3dCore> places = new ArrayList<Vec3dCore>();
    List<Constraint> goal;
    List<Constraint> between;
    double surface;
    List<BlockOverride> blocks;
    List<BlockOverride> blocksNow;
    List<BlockOverride> blocksLater;
    List<ButtonHint> hints = new ArrayList<ButtonHint>();
    List<InputRow> known;

    ConstraintGoal goal() {
        return new ConstraintGoal(goal, surface);
    }

    int next() {
        return first + old.size();
    }

    static final class State {
        final Vec3dCore position;
        private final Vec3dCore velocity;
        final float yaw;
        private final StartResumeState resume;

        private State(Vec3dCore position, Vec3dCore velocity, float yaw, StartResumeState resume) {
            this.position = position;
            this.velocity = velocity;
            this.yaw = yaw;
            this.resume = resume;
        }

        static State read(Simulator real, Checkpoint at) {
            real.restoreCheckpoint(at);
            return new State(real.getCurrentPosition(), real.getCurrentVelocity(), real.getCurrentYaw(), real.describeCheckpoint(at));
        }

        FastPlayer player(FastWorld world, InputRow effects) {
            FastSimulator sim = new FastSimulator(Movement189.on(world));
            sim.setStartPosition(position);
            sim.setStartVelocity(velocity);
            sim.setStartYaw(yaw);
            sim.resetToStart();
            FastPlayer p = sim.player();
            if (resume != null) resume(p, resume);
            if (effects != null) RouteRows.affect(p, effects);
            return p;
        }

        private static void resume(FastPlayer p, StartResumeState r) {
            p.onGround = r.onGround;
            p.collidedHorizontally = r.wallContact;
            p.sprinting = r.sprinting;
            p.jumpTicks = r.jumpCooldown;
            p.inWeb = r.stuckMultiplier != null;
            p.jumpMovementFactor = !Float.isNaN(r.airSprintFactor) ? r.airSprintFactor : r.sprinting ? 0.026F : 0.02F;
            float forward = (r.heldLastTick.contains(InputRow.Key.W) ? 1.0F : 0.0F) - (r.heldLastTick.contains(InputRow.Key.S) ? 1.0F : 0.0F);
            p.sneaking = r.heldLastTick.contains(InputRow.Key.SNEAK);
            p.prevSneak = p.sneaking;
            p.prevMoveForward = p.sneaking ? forward * 0.3F : forward;
            p.sprintToggleTimer = r.sprintWindow;
            p.sprintingTicksLeft = r.sprintTicksLeft;
        }
    }

    static final class Route {
        int lead;
        List<InputRow> rows;
        List<InputRow> after = new ArrayList<InputRow>();
        int back;
        int[] clicks = {};
        List<BlockOverride> blocks = new ArrayList<BlockOverride>();

        int ticks() {
            return rows.size() - lead;
        }
    }

    static final class Progress {
        boolean over;
        boolean smoothing;
        boolean searched;
        boolean nothingToPress;
        boolean rough;
        int missed;
        double closest = Double.NaN;
        double[] way = {};
        String failure;
    }
}
