package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.ArgbColor;
import de.legoshi.parkourcalc.core.render.BoxGeometry;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.PathVertexLayout;
import de.legoshi.parkourcalc.core.render.SelectionPatchSpec;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.ConstraintSelection;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.anglesolver.AngleSolverConstraintSource;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class RouteShowBench {

    private static final int STRIDE = 16;
    private static final int ROUNDS = Integer.getInteger("pkc.show.rounds", 12);

    private RouteShowBench() {
    }

    private static final class Buffer implements BoxRenderer {
        private final Mode mode;
        private final ByteBuffer bytes;
        private final double x0;
        private final double y0;
        private final double z0;
        private int count;
        private final BoxGeometry.VertexEmitter out = this::emit;

        Buffer(Mode mode, ByteBuffer bytes, Vec3dCore anchor) {
            this.mode = mode;
            this.bytes = bytes;
            x0 = anchor.x;
            y0 = anchor.y;
            z0 = anchor.z;
        }

        private void emit(double x, double y, double z, int argb) {
            int at = count * STRIDE;
            bytes.putFloat(at, (float) x);
            bytes.putFloat(at + 4, (float) y);
            bytes.putFloat(at + 8, (float) z);
            bytes.put(at + 12, (byte) (int) (ArgbColor.red(argb) * 255.0F));
            bytes.put(at + 13, (byte) (int) (ArgbColor.green(argb) * 255.0F));
            bytes.put(at + 14, (byte) (int) (ArgbColor.blue(argb) * 255.0F));
            bytes.put(at + 15, (byte) (int) (ArgbColor.alpha(argb) * 255.0F));
            count++;
        }

        @Override
        public void drawBox(AABB box, int argb) {
            if (mode == Mode.LINES) BoxGeometry.emitEdges(box, x0, y0, z0, argb, out);
            else BoxGeometry.emitFaces(box, x0, y0, z0, argb, out);
        }

        @Override
        public void drawLine(double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
            if (mode != Mode.LINES) return;
            emit(x1 - x0, y1 - y0, z1 - z0, argb);
            emit(x2 - x0, y2 - y0, z2 - z0, argb);
        }

        @Override
        public void drawTriangle(double x1, double y1, double z1, double x2, double y2, double z2,
                                 double x3, double y3, double z3, int argb) {
            if (mode != Mode.FACES) return;
            emit(x1 - x0, y1 - y0, z1 - z0, argb);
            emit(x2 - x0, y2 - y0, z2 - z0, argb);
            emit(x3 - x0, y3 - y0, z3 - z0, argb);
        }
    }

    private static TickState state(SaveFile.DebugTick d) {
        return new TickState(new Vec3dCore(d.pos[0], d.pos[1], d.pos[2]), d.onGround, false, d.wallCollision, d.yaw,
                new ArrayList<Vec3dCore>(), new Vec3dCore(d.vel[0], d.vel[1], d.vel[2]), false, Double.NaN);
    }

    private static void time(String what, Runnable body) {
        double first = 0.0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < ROUNDS; i++) {
            long t = System.nanoTime();
            body.run();
            double took = (System.nanoTime() - t) / 1e6;
            if (i == 0) first = took;
            best = Math.min(best, took);
        }
        System.out.println(String.format(Locale.ROOT, "%-62s first %7.1f ms, best %7.2f ms", what, first, best));
    }

    private static void bake(BoxController boxes, SelectionPatchSpec patch, int from, int to) {
        int n = boxes.size();
        int len = to - from;
        int edges = patch.hitboxEdges();
        int arrowTo = Math.min(to, n - 1);
        int faces = len * PathVertexLayout.FACE_VERTS_PER_BOX + len * edges * PathVertexLayout.THICK_EDGE_VERTS
                + Math.max(0, arrowTo - from) * patch.arrowsPerBox * PathVertexLayout.ARROW_VERTS_PER_BOX;
        ByteBuffer buffer = ByteBuffer.allocateDirect(faces * STRIDE + STRIDE).order(ByteOrder.nativeOrder());
        Vec3dCore anchor = boxes.getPosition(0);
        Consumer<BoxRenderer> all = r -> {
            boxes.render(r, patch.facePicker, from, to);
            if (edges != 0 && patch.showFullHitbox) boxes.renderHitboxFullWireframe(r, patch.hitboxPicker, false, from, to);
            else if (edges != 0) boxes.renderHitboxFloorOutline(r, patch.hitboxPicker, false, from, to);
            if (patch.arrowsPerBox > 0) boxes.renderFacingArrows(r, patch.drawYawArrows, patch.drawCombinedArrows, patch.yawArrowArgb, patch.combinedArrowArgb, from, arrowTo);
        };
        all.accept(new Buffer(BoxRenderer.Mode.FACES, buffer, anchor));
        boxes.render(new Buffer(BoxRenderer.Mode.LINES, buffer, anchor), patch.linePicker, from, to);
    }

    public static void main(String[] args) throws Exception {
        String path = System.getProperty("pkc.probe.tas", "/mnt/project-files/route-search/full/3.json");
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8));
        InputData inputs = new InputData();
        SaveIO.applyRowsTo(tas, inputs);
        AngleSolverState solver = new AngleSolverState();
        SaveIO.applyAngleSolverTo(tas, solver, inputs.size());
        BoxController boxes = new BoxController();
        for (SaveFile.DebugTick d : tas.debug) boxes.add(state(d));
        int n = boxes.size();
        Settings settings = new Settings();
        settings.viewAngleSolver = true;
        SelectionManager selection = new SelectionManager(null);
        PathRenderPlan.setConstraintSource(new AngleSolverConstraintSource(solver, boxes, () -> true, settings, selection, new ConstraintSelection()));
        System.out.println(n + " boxes");
        int from = Integer.getInteger("pkc.show.from", 3600);
        List<TickState> tail = new ArrayList<TickState>(boxes.getStates().subList(from, n));
        time("boxes replaced behind row " + from, () -> {
            boxes.replaceFrom(from, tail);
            boxes.updatePitchesFrom(from, n, 0f, inputs.getRows());
        });
        time("plan of the drawing with constraints", () -> {
            boxes.replaceFrom(from, tail);
            PathRenderPlan.build(boxes, settings, selection);
        });
        time("signature of all rows after a change", () -> {
            inputs.get(0).setKeyActive(de.legoshi.parkourcalc.core.ui.InputRow.Key.W, inputs.get(0).isKeyActive(de.legoshi.parkourcalc.core.ui.InputRow.Key.W));
            inputs.getRows().get(5).setYaw(inputs.getRows().get(5).getYaw());
            inputs.rowSignatureHash();
        });
        time("undo snapshot", () -> SaveIO.buildUndoSnapshot(inputs, Vec3dCore.ZERO, Vec3dCore.ZERO, 0f, 0f, null, solver));
        time("undo signature", () -> SaveIO.undoSignature(inputs, Vec3dCore.ZERO, Vec3dCore.ZERO, 0f, 0f, null, solver));
        for (int mode = 0; mode < 4; mode++) {
            settings.showYawArrows = mode > 0;
            settings.showHitbox = mode > 1;
            settings.showFullHitbox = mode > 2;
            SelectionPatchSpec patch = PathRenderPlan.build(boxes, settings, selection).patch;
            String what = mode == 0 ? "boxes" : mode == 1 ? "boxes, arrows" : mode == 2 ? "boxes, arrows, hitbox" : "boxes, arrows, full hitbox";
            time("bake of one part of 4096: " + what, () -> bake(boxes, patch, 0, 4096));
            time("bake of one part of 256: " + what, () -> bake(boxes, patch, 3584, 3840));
        }
    }
}
