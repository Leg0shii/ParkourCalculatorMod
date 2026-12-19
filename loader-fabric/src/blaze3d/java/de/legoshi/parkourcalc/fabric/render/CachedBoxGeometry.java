package de.legoshi.parkourcalc.fabric.render;

import com.mojang.blaze3d.systems.RenderSystem;
//? if >=1.21 {
import com.mojang.blaze3d.buffers.BufferUsage;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
//?}
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexBuffer;
//? if >=1.21 {
import net.minecraft.client.renderer.FogParameters;
//?}
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.SelectionPatchSpec;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class CachedBoxGeometry {

    private static final int CHUNK = 1024;
    private static final int MAX_RESIDENT_CHUNKS = 32;
    private static final double CHUNK_MARGIN = 1.5;
    private static final double ANCHOR_RANGE = 1024.0;
    private static final long FRAME_BUDGET_NANOS = 3_000_000L;
    private static final int INITIAL_BYTES = 1 << 20;

    //? if >=1.21 {
    private ByteBufferBuilder faceBytes;
    private ByteBufferBuilder lineBytes;
    //?} else {
    /*private BufferBuilder faceBuilder;
    private BufferBuilder lineBuilder;
    *///?}

    private final List<Chunk> chunks = new ArrayList<>();
    private final List<Chunk> visibleChunks = new ArrayList<>();
    private final Chunk tail = new Chunk();
    private final List<Chunk> tailList = Collections.singletonList(tail);
    private final Matrix4f scratchModel = new Matrix4f();
    private final Matrix4f scratchModelView = new Matrix4f();
    private final Matrix4f scratchProjection = new Matrix4f();
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private long bakedGeometryRev = -1;
    private int bakedChunkHash;
    private int bakedStructuralHash;
    private Set<Integer> bakedSelection = new HashSet<>();
    private boolean built;
    private boolean lateReady;
    private float latePlateAlphaScale = 1.0f;
    private final Matrix4f lateModelView = new Matrix4f();
    private final Matrix4f lateProjection = new Matrix4f();
    private boolean pendingTail;
    private int residentChunks;

    private static final class Chunk {
        VertexBuffer faces;
        VertexBuffer lines;
        boolean hasFaces;
        boolean hasLines;
        boolean boundsReady;
        boolean ready;
        boolean dirty = true;
        double minX;
        double minY;
        double minZ;
        double maxX;
        double maxY;
        double maxZ;

        void releaseGpu() {
            if (faces != null) {
                faces.close();
                faces = null;
            }
            if (lines != null) {
                lines.close();
                lines = null;
            }
            hasFaces = false;
            hasLines = false;
            ready = false;
            dirty = true;
        }

        void close() {
            releaseGpu();
            boundsReady = false;
        }

        double distanceSq(double x, double y, double z) {
            double dx = Math.max(Math.max(minX - x, 0.0), x - maxX);
            double dy = Math.max(Math.max(minY - y, 0.0), y - maxY);
            double dz = Math.max(Math.max(minZ - z, 0.0), z - maxZ);
            return dx * dx + dy * dy + dz * dz;
        }
    }

    public void ensureBuilt(BoxController boxController, PathRenderPlan plan, Settings settings,
                            double camX, double camY, double camZ, double maxDistanceSq) {
        int n = boxController.size();
        if (n == 0) {
            close();
            return;
        }
        long rev = boxController.getGeometryRev();
        int from;
        if (!built || plan.chunkHash != bakedChunkHash) {
            from = 0;
            boxController.takeDirtyFrom(rev);
        } else if (rev != bakedGeometryRev) {
            from = Math.max(0, boxController.takeDirtyFrom(bakedGeometryRev) - 1);
        } else {
            from = -1;
        }
        if (from >= 0) {
            boolean geometryChanged = rev != bakedGeometryRev;
            boolean hasConstraints = plan.constraintFaceVerts > 0 || plan.constraintLineVerts > 0
                    || tail.hasFaces || tail.hasLines;
            boolean anchorMoved = false;
            if (from == 0) {
                Vec3dCore first = boxController.getPosition(0);
                if (!built || Math.abs(first.x - anchorX) > ANCHOR_RANGE || Math.abs(first.y - anchorY) > ANCHOR_RANGE
                        || Math.abs(first.z - anchorZ) > ANCHOR_RANGE) {
                    anchorX = first.x;
                    anchorY = first.y;
                    anchorZ = first.z;
                    geometryChanged = true;
                    anchorMoved = true;
                }
            }
            int chunkCount = (n + CHUNK - 1) / CHUNK;
            while (chunks.size() > chunkCount) {
                Chunk removed = chunks.remove(chunks.size() - 1);
                if (removed.ready) residentChunks--;
                removed.close();
            }
            while (chunks.size() < chunkCount) {
                chunks.add(new Chunk());
            }
            int firstChunk = from / CHUNK;
            for (int k = firstChunk; k < chunkCount; k++) {
                Chunk c = chunks.get(k);
                if (anchorMoved) {
                    if (c.ready) residentChunks--;
                    c.releaseGpu();
                }
                c.dirty = true;
                if (geometryChanged) {
                    c.boundsReady = false;
                }
            }
            if (hasConstraints) {
                pendingTail = true;
            }
        } else if (plan.structuralHash != bakedStructuralHash
                && (plan.constraintFaceVerts > 0 || plan.constraintLineVerts > 0 || tail.hasFaces || tail.hasLines)) {
            pendingTail = true;
        }
        if (!plan.selection.equals(bakedSelection)) {
            markChangedSelectionChunks(plan.selection, n);
            bakedSelection = new HashSet<>(plan.selection);
        }
        bakedGeometryRev = rev;
        bakedChunkHash = plan.chunkHash;
        bakedStructuralHash = plan.structuralHash;
        built = true;
        work(boxController, plan, settings, camX, camY, camZ, maxDistanceSq);
    }

    private void work(BoxController boxController, PathRenderPlan plan, Settings settings,
                      double camX, double camY, double camZ, double maxDistanceSq) {
        long start = Perf.now();
        long deadline = System.nanoTime() + FRAME_BUDGET_NANOS;
        boolean didWork = false;
        if (pendingTail) {
            bakeTail(plan);
            pendingTail = false;
            didWork = true;
        }
        int n = boxController.size();
        int chunkCount = chunks.size();
        boolean bounded = maxDistanceSq < Double.POSITIVE_INFINITY;
        double evictDistSq = bounded ? maxDistanceSq * 4.0 : Double.POSITIVE_INFINITY;
        for (int k = 0; k < chunkCount; k++) {
            Chunk chunk = chunks.get(k);
            if (!chunk.boundsReady) {
                computeBounds(boxController, chunk, k, n);
            }
            boolean inRange = !bounded || chunk.distanceSq(camX, camY, camZ) <= maxDistanceSq;
            if (inRange && (chunk.dirty || !chunk.ready)) {
                if (didWork && System.nanoTime() >= deadline) {
                    continue;
                }
                boolean wasReady = chunk.ready;
                bakeChunk(boxController, plan, settings, chunk, k, n);
                if (!wasReady && chunk.ready) residentChunks++;
                didWork = true;
            } else if (bounded && residentChunks > MAX_RESIDENT_CHUNKS && chunk.ready
                    && chunk.distanceSq(camX, camY, camZ) > evictDistSq) {
                chunk.releaseGpu();
                residentChunks--;
            }
        }
        if (didWork) {
            Perf.stop("geomRebuild", start);
        }
    }

    private void markChangedSelectionChunks(Set<Integer> selection, int n) {
        for (int i : selection) {
            if (!bakedSelection.contains(i) && i >= 0 && i < n) {
                int k = i / CHUNK;
                if (k < chunks.size()) chunks.get(k).dirty = true;
            }
        }
        for (int i : bakedSelection) {
            if (!selection.contains(i) && i >= 0 && i < n) {
                int k = i / CHUNK;
                if (k < chunks.size()) chunks.get(k).dirty = true;
            }
        }
    }

    private static void computeBounds(BoxController boxController, Chunk chunk, int k, int n) {
        int from = k * CHUNK;
        int to = Math.min(n, from + CHUNK);
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = from; i < to; i++) {
            Vec3dCore p = boxController.getPosition(i);
            if (p.x < minX) minX = p.x;
            if (p.y < minY) minY = p.y;
            if (p.z < minZ) minZ = p.z;
            if (p.x > maxX) maxX = p.x;
            if (p.y > maxY) maxY = p.y;
            if (p.z > maxZ) maxZ = p.z;
        }
        chunk.minX = minX - CHUNK_MARGIN;
        chunk.minY = minY - CHUNK_MARGIN;
        chunk.minZ = minZ - CHUNK_MARGIN;
        chunk.maxX = maxX + CHUNK_MARGIN;
        chunk.maxY = maxY + CHUNK_MARGIN;
        chunk.maxZ = maxZ + CHUNK_MARGIN;
        chunk.boundsReady = true;
    }

    private void bakeChunk(BoxController boxController, PathRenderPlan plan, Settings settings, Chunk chunk, int k, int n) {
        int from = k * CHUNK;
        int to = Math.min(n, from + CHUNK);
        SelectionPatchSpec patch = plan.patch;
        boolean hitbox = patch.hitboxEdges() != 0;
        int arrowTo = Math.min(to, n - 1);
        int subtickArgb = BoxStyle.subtickPathArgb(settings);
        boolean reach = plan.reachLineVerts > 0 && arrowTo > from;
        int missArgb = reach ? BoxStyle.hitDistanceMissArgb(settings) : 0;
        int hitArgb = reach ? BoxStyle.hitDistanceHitArgb(settings) : 0;

        Consumer<BoxRenderer> faces = r -> {
            boxController.render(r, patch.facePicker, from, to);
            if (hitbox && patch.showFullHitbox) {
                boxController.renderHitboxFullWireframe(r, patch.hitboxPicker, patch.showSubtick, from, to);
            } else if (hitbox) {
                boxController.renderHitboxFloorOutline(r, patch.hitboxPicker, patch.showSubtick, from, to);
            }
            if (patch.arrowsPerBox > 0 && arrowTo > from) {
                boxController.renderFacingArrows(r, patch.drawYawArrows, patch.drawCombinedArrows,
                        patch.yawArrowArgb, patch.combinedArrowArgb, from, arrowTo);
            }
        };
        Consumer<BoxRenderer> lines = r -> {
            boxController.render(r, patch.linePicker, from, to);
            if (patch.showSubtick) {
                boxController.renderPath(r, subtickArgb, from, to);
            }
            if (reach) {
                boxController.renderHitDistanceLines(r, PathRenderPlan.reachProbe(), missArgb, hitArgb, from, arrowTo);
            }
        };
        bakeInto(chunk, faces, lines);
        chunk.ready = true;
        chunk.dirty = false;
    }

    private void bakeTail(PathRenderPlan plan) {
        bakeInto(tail, plan.constraintFaceEmitter, plan.constraintLineEmitter);
        tail.minX = Double.NEGATIVE_INFINITY;
        tail.minY = Double.NEGATIVE_INFINITY;
        tail.minZ = Double.NEGATIVE_INFINITY;
        tail.maxX = Double.POSITIVE_INFINITY;
        tail.maxY = Double.POSITIVE_INFINITY;
        tail.maxZ = Double.POSITIVE_INFINITY;
        tail.boundsReady = true;
        tail.ready = true;
        tail.dirty = false;
    }

    private void ensureScratchBuilders() {
        //? if >=1.21 {
        if (faceBytes == null) faceBytes = new ByteBufferBuilder(INITIAL_BYTES);
        if (lineBytes == null) lineBytes = new ByteBufferBuilder(INITIAL_BYTES);
        //?} else {
        /*if (faceBuilder == null) faceBuilder = new BufferBuilder(INITIAL_BYTES);
        if (lineBuilder == null) lineBuilder = new BufferBuilder(INITIAL_BYTES);
        *///?}
    }

    private void bakeInto(Chunk chunk, Consumer<BoxRenderer> faces, Consumer<BoxRenderer> lines) {
        ensureScratchBuilders();
        if (chunk.faces == null) {
            chunk.faces = newBuffer();
            chunk.lines = newBuffer();
        }
        //? if >=1.21 {
        chunk.hasFaces = bake(chunk.faces, faceBytes, FabricRenderLayers.TRANSLUCENT_FACES, BoxRenderer.Mode.FACES, faces);
        chunk.hasLines = bake(chunk.lines, lineBytes, FabricRenderLayers.LINES, BoxRenderer.Mode.LINES, lines);
        //?} else {
        /*chunk.hasFaces = bake(chunk.faces, faceBuilder, FabricRenderLayers.TRANSLUCENT_FACES, BoxRenderer.Mode.FACES, faces);
        chunk.hasLines = bake(chunk.lines, lineBuilder, FabricRenderLayers.LINES, BoxRenderer.Mode.LINES, lines);
        *///?}
    }

    //? if >=1.21 {
    private static VertexBuffer newBuffer() {
        return new VertexBuffer(BufferUsage.DYNAMIC_WRITE);
    }

    private boolean bake(VertexBuffer buffer, ByteBufferBuilder bytes, RenderType type, BoxRenderer.Mode mode, Consumer<BoxRenderer> emitter) {
        BufferBuilder builder = new BufferBuilder(bytes, type.mode(), type.format());
        emitter.accept(new FabricBoxRenderer(null, builder, mode, anchorX, anchorY, anchorZ));
        MeshData mesh = builder.build();
        if (mesh == null) {
            return false;
        }
        buffer.bind();
        buffer.upload(mesh);
        VertexBuffer.unbind();
        return true;
    }
    //?} else {
    /*private static VertexBuffer newBuffer() {
        return new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
    }

    private boolean bake(VertexBuffer buffer, BufferBuilder builder, RenderType type, BoxRenderer.Mode mode, Consumer<BoxRenderer> emitter) {
        builder.begin(type.mode(), type.format());
        emitter.accept(new FabricBoxRenderer(null, builder, mode, anchorX, anchorY, anchorZ));
        BufferBuilder.RenderedBuffer rendered = builder.endOrDiscardIfEmpty();
        if (rendered == null) {
            return false;
        }
        buffer.bind();
        buffer.upload(rendered);
        VertexBuffer.unbind();
        return true;
    }
    *///?}

    public void draw(Matrix4f cameraPose, double camX, double camY, double camZ, double maxDistanceSq,
                     boolean platesAfterTranslucent, float plateAlphaScale) {
        lateReady = false;
        if (!built) {
            return;
        }
        scratchModel.set(cameraPose).translate(
                (float) (anchorX - camX),
                (float) (anchorY - camY),
                (float) (anchorZ - camZ)
        );
        visibleChunks.clear();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk chunk = chunks.get(i);
            if (chunk.ready && (maxDistanceSq == Double.POSITIVE_INFINITY || chunk.distanceSq(camX, camY, camZ) <= maxDistanceSq)) {
                visibleChunks.add(chunk);
            }
        }
        scratchModelView.set(RenderSystem.getModelViewMatrix()).mul(scratchModel);
        scratchProjection.set(RenderSystem.getProjectionMatrix());
        if (!visibleChunks.isEmpty()) {
            drawPass(FabricRenderLayers.LINES, false, scratchModelView, scratchProjection, visibleChunks);
            drawPass(FabricRenderLayers.TRANSLUCENT_FACES, true, scratchModelView, scratchProjection, visibleChunks);
            drawPass(FabricRenderLayers.FACE_DEPTH, true, scratchModelView, scratchProjection, visibleChunks);
            drawPass(FabricRenderLayers.LINE_DEPTH, false, scratchModelView, scratchProjection, visibleChunks);
        }
        if (tail.ready && (tail.hasFaces || tail.hasLines)) {
            if (tail.hasFaces) drawPlateFill(scratchModelView, scratchProjection, plateAlphaScale);
            if (tail.hasLines) drawPass(FabricRenderLayers.LINES, false, scratchModelView, scratchProjection, tailList);
            lateReady = platesAfterTranslucent && tail.hasFaces;
            if (lateReady) {
                latePlateAlphaScale = plateAlphaScale;
                lateModelView.set(scratchModelView);
                lateProjection.set(scratchProjection);
            }
        }
    }

    public void drawAfterTranslucent() {
        if (!lateReady || !tail.ready || !tail.hasFaces) {
            return;
        }
        lateReady = false;
        drawPlateFill(lateModelView, lateProjection, latePlateAlphaScale);
        drawPass(FabricRenderLayers.FACE_DEPTH, true, lateModelView, lateProjection, tailList);
    }

    private void drawPlateFill(Matrix4f modelView, Matrix4f projection, float alphaScale) {
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, alphaScale);
        drawPass(FabricRenderLayers.TRANSLUCENT_FACES, true, modelView, projection, tailList);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static void drawPass(RenderType type, boolean faces, Matrix4f modelView, Matrix4f projection, List<Chunk> visible) {
        boolean any = false;
        for (int i = 0; i < visible.size(); i++) {
            Chunk chunk = visible.get(i);
            if (faces ? (chunk.faces != null && chunk.hasFaces) : (chunk.lines != null && chunk.hasLines)) {
                any = true;
                break;
            }
        }
        if (!any) return;
        type.setupRenderState();
        //? if >=1.21 {
        FogParameters fog = RenderSystem.getShaderFog();
        if (!faces) {
            RenderSystem.setShaderFog(FogParameters.NO_FOG);
        }
        //?} else {
        /*float fogStart = RenderSystem.getShaderFogStart();
        if (!faces) {
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
        }
        *///?}
        var shader = RenderSystem.getShader();
        if (shader != null) {
            boolean bound = false;
            for (int i = 0; i < visible.size(); i++) {
                Chunk chunk = visible.get(i);
                VertexBuffer buffer = faces ? chunk.faces : chunk.lines;
                if (buffer == null || !(faces ? chunk.hasFaces : chunk.hasLines)) {
                    continue;
                }
                buffer.bind();
                buffer.drawWithShader(modelView, projection, shader);
                bound = true;
            }
            if (bound) {
                VertexBuffer.unbind();
            }
        }
        //? if >=1.21 {
        RenderSystem.setShaderFog(fog);
        //?} else {
        /*RenderSystem.setShaderFogStart(fogStart);
        *///?}
        type.clearRenderState();
    }

    public void close() {
        for (Chunk chunk : chunks) {
            chunk.close();
        }
        chunks.clear();
        visibleChunks.clear();
        tail.close();
        //? if >=1.21 {
        if (faceBytes != null) {
            faceBytes.close();
            faceBytes = null;
        }
        if (lineBytes != null) {
            lineBytes.close();
            lineBytes = null;
        }
        //?} else {
        /*if (faceBuilder != null) {
            faceBuilder.release();
            faceBuilder = null;
        }
        if (lineBuilder != null) {
            lineBuilder.release();
            lineBuilder = null;
        }
        *///?}
        lateReady = false;
        bakedGeometryRev = -1;
        pendingTail = false;
        residentChunks = 0;
        built = false;
    }
}
