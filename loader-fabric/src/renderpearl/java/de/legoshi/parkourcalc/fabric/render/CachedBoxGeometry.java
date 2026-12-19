package de.legoshi.parkourcalc.fabric.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.SelectionPatchSpec;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class CachedBoxGeometry implements AutoCloseable {

    private static final int CHUNK = 1024;
    private static final int MAX_RESIDENT_CHUNKS = 32;
    private static final double CHUNK_MARGIN = 1.5;
    private static final double ANCHOR_RANGE = 1024.0;
    private static final long FRAME_BUDGET_NANOS = 3_000_000L;
    private static final int MAX_SEGMENT_VERTICES = 12_000_000;
    private static final int INITIAL_BYTES = 1 << 18;

    private final List<Chunk> chunks = new ArrayList<>();
    private final List<Chunk> visibleChunks = new ArrayList<>();
    private final Chunk tail = new Chunk();
    private final List<Chunk> tailList = Collections.singletonList(tail);

    private final Matrix4f scratchModelView = new Matrix4f();
    private final Vector4f scratchWhite = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private final Vector4f scratchPlateColor = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private final Vector3f scratchZeroVec = new Vector3f();
    private final Matrix4f scratchIdentityMat = new Matrix4f();

    private double anchorX;
    private double anchorY;
    private double anchorZ;

    private long bakedGeometryRev = -1;
    private int bakedChunkHash;
    private int bakedStructuralHash;
    private Set<Integer> bakedSelection = new HashSet<>();
    private boolean built;
    private boolean pendingTail;
    private int residentChunks;

    private GpuBuffer noFogBuffer;
    private GpuBufferSlice frameTransforms;
    private GpuBufferSlice plateTransforms;
    private boolean frameReady;

    private record Segment(GpuBuffer buffer, int vertexCount) {
    }

    private static final class Chunk {
        List<Segment> faces = Collections.emptyList();
        List<Segment> lines = Collections.emptyList();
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
            for (Segment s : faces) s.buffer().close();
            for (Segment s : lines) s.buffer().close();
            faces = Collections.emptyList();
            lines = Collections.emptyList();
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
                    || !tail.faces.isEmpty() || !tail.lines.isEmpty();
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
                && (plan.constraintFaceVerts > 0 || plan.constraintLineVerts > 0
                || !tail.faces.isEmpty() || !tail.lines.isEmpty())) {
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

    private void bakeInto(Chunk chunk, Consumer<BoxRenderer> faceEmitter, Consumer<BoxRenderer> lineEmitter) {
        chunk.releaseGpu();
        chunk.faces = bake(BoxRenderer.Mode.FACES, PrimitiveTopology.TRIANGLES, "parkourcalc chunk faces", faceEmitter);
        chunk.lines = bake(BoxRenderer.Mode.LINES, PrimitiveTopology.LINES, "parkourcalc chunk lines", lineEmitter);
        reserveIndexBuffer(PrimitiveTopology.TRIANGLES, chunk.faces);
        reserveIndexBuffer(PrimitiveTopology.LINES, chunk.lines);
    }

    private List<Segment> bake(BoxRenderer.Mode mode, PrimitiveTopology drawMode, String label, Consumer<BoxRenderer> emitter) {
        SegmentedSink sink = new SegmentedSink(drawMode, label, INITIAL_BYTES);
        emitter.accept(new BakingBoxRenderer(sink, mode, anchorX, anchorY, anchorZ));
        return sink.finish();
    }

    private static void reserveIndexBuffer(PrimitiveTopology drawMode, List<Segment> segments) {
        int largest = 0;
        for (Segment segment : segments) {
            largest = Math.max(largest, segment.vertexCount());
        }
        if (largest > 0) {
            RenderSystem.getSequentialBuffer(drawMode).getBuffer(drawMode.indexCount(largest));
        }
    }

    public void prepareFrame(Matrix4f viewRotation, double camX, double camY, double camZ,
                             double maxDistanceSq, float plateAlphaScale) {
        if (!built) {
            frameReady = false;
            return;
        }
        scratchModelView.set(viewRotation).translate(
                (float) (anchorX - camX),
                (float) (anchorY - camY),
                (float) (anchorZ - camZ)
        );
        scratchPlateColor.set(1.0f, 1.0f, 1.0f, plateAlphaScale);
        frameTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                scratchModelView, scratchWhite, scratchZeroVec, scratchIdentityMat);
        plateTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                scratchModelView, scratchPlateColor, scratchZeroVec, scratchIdentityMat);

        visibleChunks.clear();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            if (c.ready && (maxDistanceSq == Double.POSITIVE_INFINITY || c.distanceSq(camX, camY, camZ) <= maxDistanceSq)) {
                visibleChunks.add(c);
            }
        }

        RenderSystem.getCompiledPipeline(FabricRenderLayers.wideLinesPipeline());
        RenderSystem.getCompiledPipeline(FabricRenderLayers.lineDepthPipeline());
        RenderSystem.getCompiledPipeline(FabricRenderLayers.translucentBoxPipeline());
        RenderSystem.getCompiledPipeline(FabricRenderLayers.boxDepthPipeline());
        RenderSystem.getCompiledPipeline(FabricRenderLayers.constraintFillPipeline());
        RenderSystem.getCompiledPipeline(FabricRenderLayers.constraintDepthPipeline());
        frameReady = true;
    }

    public boolean frameReady() {
        return frameReady;
    }

    public void finishFrame() {
        frameReady = false;
    }

    public void drawPathLines(RenderPass pass) {
        drawChunkPass(pass, FabricRenderLayers.wideLinesPipeline(), PrimitiveTopology.LINES, frameTransforms, visibleChunks, false);
    }

    public void drawLineDepth(RenderPass pass) {
        drawChunkPass(pass, FabricRenderLayers.lineDepthPipeline(), PrimitiveTopology.LINES, frameTransforms, visibleChunks, false);
    }

    public void drawFaces(RenderPass pass) {
        drawChunkPass(pass, FabricRenderLayers.translucentBoxPipeline(), PrimitiveTopology.TRIANGLES, frameTransforms, visibleChunks, true);
    }

    public void drawFaceDepth(RenderPass pass) {
        drawChunkPass(pass, FabricRenderLayers.boxDepthPipeline(), PrimitiveTopology.TRIANGLES, frameTransforms, visibleChunks, true);
    }

    public void drawConstraintFill(RenderPass pass) {
        if (tail.ready && !tail.faces.isEmpty()) {
            drawChunkPass(pass, FabricRenderLayers.constraintFillPipeline(), PrimitiveTopology.TRIANGLES, plateTransforms, tailList, true);
        }
    }

    public void drawConstraintDepth(RenderPass pass) {
        if (tail.ready && !tail.faces.isEmpty()) {
            drawChunkPass(pass, FabricRenderLayers.constraintDepthPipeline(), PrimitiveTopology.TRIANGLES, frameTransforms, tailList, true);
        }
    }

    public void drawConstraintLines(RenderPass pass) {
        if (tail.ready && !tail.lines.isEmpty()) {
            drawChunkPass(pass, FabricRenderLayers.wideLinesPipeline(), PrimitiveTopology.LINES, frameTransforms, tailList, false);
        }
    }

    private void drawChunkPass(RenderPass pass, RenderPipeline pipeline, PrimitiveTopology drawMode,
                               GpuBufferSlice transforms, List<Chunk> list, boolean faces) {
        boolean any = false;
        for (int i = 0; i < list.size(); i++) {
            List<Segment> segs = faces ? list.get(i).faces : list.get(i).lines;
            if (!segs.isEmpty()) {
                any = true;
                break;
            }
        }
        if (!any) return;

        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
        RenderSystem.bindDefaultUniforms(pass);
        if (drawMode == PrimitiveTopology.LINES) {
            pass.setUniform("Fog", noFog());
        }
        pass.setUniform("DynamicTransforms", transforms);
        RenderSystem.AutoStorageIndexBuffer indexBuffer = RenderSystem.getSequentialBuffer(drawMode);

        for (int i = 0; i < list.size(); i++) {
            List<Segment> segs = faces ? list.get(i).faces : list.get(i).lines;
            for (int j = 0; j < segs.size(); j++) {
                Segment seg = segs.get(j);
                int count = seg.vertexCount();
                if (count <= 0) continue;
                int indices = drawMode.indexCount(count);
                GpuBuffer ibo = indexBuffer.getBuffer(indices);
                pass.setVertexBuffer(0, seg.buffer().slice());
                pass.setIndexBuffer(ibo, indexBuffer.type());
                pass.drawIndexed(indices, 1, 0, 0, 0);
            }
        }
    }

    public double anchorX() {
        return anchorX;
    }

    public double anchorY() {
        return anchorY;
    }

    public double anchorZ() {
        return anchorZ;
    }

    private GpuBufferSlice noFog() {
        if (noFogBuffer == null) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer data = stack.malloc(FogRenderer.FOG_UBO_SIZE);
                for (int i = 0; i < 4; i++) {
                    data.putFloat(0.0f);
                }
                while (data.remaining() >= 4) {
                    data.putFloat(Float.MAX_VALUE);
                }
                data.flip();
                noFogBuffer = RenderSystem.getDevice().createBuffer(() -> "parkourcalc no fog", GpuBuffer.USAGE_UNIFORM, data);
            }
        }
        return noFogBuffer.slice(0L, FogRenderer.FOG_UBO_SIZE);
    }

    private static VertexFormat formatFor(PrimitiveTopology drawMode) {
        return drawMode == PrimitiveTopology.LINES ? DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH : DefaultVertexFormat.POSITION_COLOR;
    }

    private static int verticesPerLogical(PrimitiveTopology drawMode) {
        return drawMode == PrimitiveTopology.LINES ? 2 : 1;
    }

    @Override
    public void close() {
        if (noFogBuffer != null) {
            noFogBuffer.close();
            noFogBuffer = null;
        }
        for (Chunk c : chunks) {
            c.close();
        }
        chunks.clear();
        visibleChunks.clear();
        tail.close();
        built = false;
        frameReady = false;
        pendingTail = false;
        residentChunks = 0;
        bakedGeometryRev = -1;
    }

    private static final class VertexWriter {

        private final BufferBuilder builder;
        private final boolean lines;
        private boolean pending;
        private float px;
        private float py;
        private float pz;
        private int pargb;

        VertexWriter(BufferBuilder builder, PrimitiveTopology drawMode) {
            this.builder = builder;
            this.lines = drawMode == PrimitiveTopology.LINES;
        }

        void vertex(float x, float y, float z, int argb) {
            if (!lines) {
                builder.addVertex(x, y, z).setColor(red(argb), green(argb), blue(argb), alpha(argb));
                return;
            }
            if (!pending) {
                px = x;
                py = y;
                pz = z;
                pargb = argb;
                pending = true;
                return;
            }
            pending = false;
            float dx = x - px;
            float dy = y - py;
            float dz = z - pz;
            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (length > 0.0f) {
                dx /= length;
                dy /= length;
                dz /= length;
            } else {
                dy = 1.0f;
            }
            lineVertex(px, py, pz, pargb, dx, dy, dz);
            lineVertex(x, y, z, argb, dx, dy, dz);
        }

        private void lineVertex(float x, float y, float z, int argb, float nx, float ny, float nz) {
            builder.addVertex(x, y, z)
                    .setColor(red(argb), green(argb), blue(argb), alpha(argb))
                    .setNormal(nx, ny, nz)
                    .setLineWidth(BoxStyle.LINE_WIDTH);
        }

        private static float alpha(int argb) {
            return ((argb >>> 24) & 0xFF) / 255.0f;
        }

        private static float red(int argb) {
            return ((argb >>> 16) & 0xFF) / 255.0f;
        }

        private static float green(int argb) {
            return ((argb >>> 8) & 0xFF) / 255.0f;
        }

        private static float blue(int argb) {
            return (argb & 0xFF) / 255.0f;
        }
    }

    private static final class SegmentedSink implements BakingBoxRenderer.VertexSink {

        private final PrimitiveTopology drawMode;
        private final String label;
        private final int estBytes;
        private final List<Segment> segments = new ArrayList<>();

        private ByteBufferBuilder allocator;
        private BufferBuilder builder;
        private VertexWriter writer;
        private int currentVertices;

        SegmentedSink(PrimitiveTopology drawMode, String label, int estBytes) {
            this.drawMode = drawMode;
            this.label = label;
            this.estBytes = estBytes;
        }

        @Override
        public void beginPrimitive(int vertexCount) {
            int physical = vertexCount * verticesPerLogical(drawMode);
            if (builder != null && currentVertices + physical > MAX_SEGMENT_VERTICES) {
                flush();
            }
            if (builder == null) {
                allocator = new ByteBufferBuilder(estBytes);
                builder = new BufferBuilder(allocator, drawMode, formatFor(drawMode));
                writer = new VertexWriter(builder, drawMode);
                currentVertices = 0;
            }
        }

        @Override
        public void vertex(float x, float y, float z, int argb) {
            writer.vertex(x, y, z, argb);
            currentVertices += verticesPerLogical(drawMode);
        }

        private void flush() {
            if (builder == null) return;
            try {
                MeshData builtBuffer = builder.build();
                if (builtBuffer != null) {
                    try {
                        int vertexCount = builtBuffer.drawState().vertexCount();
                        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> label,
                                GpuBuffer.USAGE_VERTEX, builtBuffer.vertexBuffer());
                        segments.add(new Segment(buffer, vertexCount));
                    } finally {
                        builtBuffer.close();
                    }
                }
            } finally {
                allocator.close();
                allocator = null;
                builder = null;
                writer = null;
                currentVertices = 0;
            }
        }

        List<Segment> finish() {
            flush();
            return segments;
        }
    }
}
