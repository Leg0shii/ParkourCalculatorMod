package de.legoshi.parkourcalc.forge.render;

import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.PathVertexLayout;
import de.legoshi.parkourcalc.core.render.SelectionPatchSpec;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.forge.core.render.CountingBoxRenderer;
//? if >=1.12
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
//? if <1.12
//import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

@SuppressWarnings("DuplicatedCode")
public final class ForgeCachedBoxGeometry {

    private static final int STRIDE = 16;
    private static final int INTS_PER_VERTEX = STRIDE / 4;
    private static final int CHUNK = 512;
    private static final int MAX_RESIDENT_CHUNKS = 128;
    private static final int MAX_SINGLE_BOX_SELECTION_PATCHES = 64;
    private static final double CHUNK_MARGIN = 1.5;
    private static final double ANCHOR_RANGE = 1024.0;
    private static final long FRAME_BUDGET_NANOS = 3_000_000L;

    private final List<Chunk> chunks = new ArrayList<Chunk>();
    private final List<Chunk> visibleChunks = new ArrayList<Chunk>();
    private final Chunk tail = new Chunk();
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private long bakedGeometryRev = -1;
    private int bakedChunkHash;
    private int bakedStructuralHash;
    private Set<Integer> bakedSelection = new HashSet<Integer>();
    private boolean built;
    private boolean pendingTail;
    private int residentChunks;
    private int lastBakeVertices;
    //? if >=1.12 {
    private BufferBuilder scratch;
    //?} else {
    /*private WorldRenderer scratch;
    *///?}
    private int scratchInts;

    private static final class Chunk {
        VertexBuffer faces;
        int faceVerts;
        int faceCapacityVerts;
        VertexBuffer lines;
        int lineVerts;
        int lineCapacityVerts;
        int boxCount;
        int arrowCount;
        int hitboxEdges;
        int arrowsPerBox;
        boolean useSubtick;
        boolean hasReach;
        int dirtyFromLocal = Integer.MAX_VALUE;
        boolean fullDirty = true;
        boolean boundsReady;
        boolean ready;
        boolean dirty = true;
        double minX;
        double minY;
        double minZ;
        double maxX;
        double maxY;
        double maxZ;

        boolean canSubDataPatch(int len, int arrows, SelectionPatchSpec patch, boolean reach) {
            return ready && !fullDirty && !useSubtick && !hasReach && !patch.showSubtick && !reach
                    && faces != null && lines != null
                    && boxCount == len && arrowCount == arrows
                    && hitboxEdges == patch.hitboxEdges()
                    && arrowsPerBox == patch.arrowsPerBox;
        }

        void releaseGpu() {
            if (faces != null) {
                faces.deleteGlBuffers();
                faces = null;
            }
            if (lines != null) {
                lines.deleteGlBuffers();
                lines = null;
            }
            faceVerts = 0;
            faceCapacityVerts = 0;
            lineVerts = 0;
            lineCapacityVerts = 0;
            boxCount = 0;
            arrowCount = 0;
            dirtyFromLocal = Integer.MAX_VALUE;
            fullDirty = true;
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

    //? if >=1.12 {
    private BufferBuilder scratch(int vertexCount) {
    //?} else {
    /*private WorldRenderer scratch(int vertexCount) {
    *///?}
        int ints = vertexCount * INTS_PER_VERTEX + INTS_PER_VERTEX;
        if (scratch == null || ints > scratchInts) {
            ints += ints / 2;
            //? if >=1.12 {
            scratch = new BufferBuilder(ints);
            //?} else {
            /*scratch = new WorldRenderer(ints);
            *///?}
            scratchInts = ints;
        }
        return scratch;
    }

    public void ensureBuilt(BoxController boxController, PathRenderPlan plan, Settings settings,
                            double camX, double camY, double camZ, double maxDistanceSq) {
        int n = boxController.size();
        if (n == 0) {
            close();
            return;
        }
        long rev = boxController.getGeometryRev();
        boolean structuralRebuild = !built || plan.chunkHash != bakedChunkHash;
        int from;
        if (structuralRebuild) {
            from = 0;
            boxController.takeDirtyFrom(rev);
        } else if (rev != bakedGeometryRev) {
            from = Math.max(0, boxController.takeDirtyFrom(bakedGeometryRev) - 1);
        } else {
            from = -1;
        }
        boolean hasConstraints = plan.constraintFaceVerts > 0 || plan.constraintLineVerts > 0
                || tail.faceVerts > 0 || tail.lineVerts > 0;
        if (from >= 0) {
            boolean anchorMoved = false;
            if (from == 0) {
                Vec3dCore first = boxController.getPosition(0);
                if (!built || Math.abs(first.x - anchorX) > ANCHOR_RANGE || Math.abs(first.y - anchorY) > ANCHOR_RANGE
                        || Math.abs(first.z - anchorZ) > ANCHOR_RANGE) {
                    anchorX = first.x;
                    anchorY = first.y;
                    anchorZ = first.z;
                    anchorMoved = true;
                }
            }
            boolean forceFull = structuralRebuild || anchorMoved;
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
            boolean reach = plan.reachLineVerts > 0;
            for (int k = firstChunk; k < chunkCount; k++) {
                Chunk c = chunks.get(k);
                if (anchorMoved) {
                    if (c.ready) residentChunks--;
                    c.releaseGpu();
                }
                int chunkStart = k * CHUNK;
                int chunkEnd = Math.min(n, chunkStart + CHUNK);
                int len = chunkEnd - chunkStart;
                int arrows = Math.max(0, Math.min(chunkEnd, n - 1) - chunkStart);
                int localFrom = Math.max(0, from - chunkStart);
                c.dirty = true;
                c.boundsReady = false;
                if (!forceFull && c.canSubDataPatch(len, arrows, plan.patch, reach)) {
                    if (localFrom < c.dirtyFromLocal) {
                        c.dirtyFromLocal = localFrom;
                    }
                } else {
                    c.fullDirty = true;
                    c.dirtyFromLocal = 0;
                }
            }
            if (hasConstraints) {
                pendingTail = true;
            }
        } else if (plan.structuralHash != bakedStructuralHash && hasConstraints) {
            pendingTail = true;
        }
        if (!plan.selection.equals(bakedSelection)) {
            applySelectionDiff(boxController, plan, n);
            bakedSelection = new HashSet<Integer>(plan.selection);
        }
        bakedGeometryRev = rev;
        bakedChunkHash = plan.chunkHash;
        bakedStructuralHash = plan.structuralHash;
        built = true;
        work(boxController, plan, settings, camX, camY, camZ, maxDistanceSq);
    }

    private void applySelectionDiff(BoxController boxController, PathRenderPlan plan, int n) {
        List<Integer> changed = new ArrayList<Integer>();
        for (int i : plan.selection) {
            if (!bakedSelection.contains(i) && i >= 0 && i < n) changed.add(i);
        }
        for (int i : bakedSelection) {
            if (!plan.selection.contains(i) && i >= 0 && i < n) changed.add(i);
        }
        if (changed.isEmpty()) return;
        boolean reach = plan.reachLineVerts > 0;
        if (changed.size() > MAX_SINGLE_BOX_SELECTION_PATCHES) {
            for (int idx = 0; idx < changed.size(); idx++) {
                int k = changed.get(idx) / CHUNK;
                if (k < chunks.size()) {
                    Chunk c = chunks.get(k);
                    c.fullDirty = true;
                    c.dirty = true;
                }
            }
            return;
        }
        for (int idx = 0; idx < changed.size(); idx++) {
            int i = changed.get(idx);
            int k = i / CHUNK;
            if (k >= chunks.size()) continue;
            Chunk c = chunks.get(k);
            int chunkStart = k * CHUNK;
            int chunkEnd = Math.min(n, chunkStart + CHUNK);
            int len = chunkEnd - chunkStart;
            int arrows = Math.max(0, Math.min(chunkEnd, n - 1) - chunkStart);
            int local = i - chunkStart;
            if (c.canSubDataPatch(len, arrows, plan.patch, reach)) {
                if (!c.dirty || local < c.dirtyFromLocal) {
                    patchChunkBox(boxController, c, chunkStart, i, plan.patch);
                }
            } else {
                c.fullDirty = true;
                c.dirty = true;
            }
        }
    }

    private void work(BoxController boxController, PathRenderPlan plan, Settings settings,
                      double camX, double camY, double camZ, double maxDistanceSq) {
        long start = Perf.now();
        long deadline = System.nanoTime() + FRAME_BUDGET_NANOS;
        boolean didWork = false;
        boolean patchedOnly = true;
        if (pendingTail) {
            bakeTail(plan);
            pendingTail = false;
            didWork = true;
        }
        int n = boxController.size();
        int chunkCount = chunks.size();
        boolean bounded = maxDistanceSq < Double.POSITIVE_INFINITY;
        double evictDistSq = bounded ? maxDistanceSq * 4.0 : Double.POSITIVE_INFINITY;
        boolean reach = plan.reachLineVerts > 0;
        for (int k = 0; k < chunkCount; k++) {
            Chunk chunk = chunks.get(k);
            if (bounded && !chunk.boundsReady) {
                computeBounds(boxController, chunk, k, n);
            }
            boolean inRange = !bounded || chunk.distanceSq(camX, camY, camZ) <= maxDistanceSq;
            if (inRange && (chunk.dirty || !chunk.ready)) {
                int chunkStart = k * CHUNK;
                int chunkEnd = Math.min(n, chunkStart + CHUNK);
                int len = chunkEnd - chunkStart;
                int arrows = Math.max(0, Math.min(chunkEnd, n - 1) - chunkStart);
                if (chunk.canSubDataPatch(len, arrows, plan.patch, reach) && chunk.dirtyFromLocal < len) {
                    patchChunkTail(boxController, plan.patch, chunk, chunkStart, chunkEnd, n);
                    chunk.dirty = false;
                    chunk.dirtyFromLocal = Integer.MAX_VALUE;
                    didWork = true;
                    continue;
                }
                if (didWork && !patchedOnly && System.nanoTime() >= deadline) {
                    continue;
                }
                boolean wasReady = chunk.ready;
                bakeChunk(boxController, plan, settings, chunk, k, n);
                if (!wasReady && chunk.ready) residentChunks++;
                didWork = true;
                patchedOnly = false;
            } else if (bounded && residentChunks > MAX_RESIDENT_CHUNKS && chunk.ready
                    && chunk.distanceSq(camX, camY, camZ) > evictDistSq) {
                chunk.releaseGpu();
                residentChunks--;
            }
        }
        if (didWork) {
            Perf.stop(patchedOnly ? "geomPatchTail" : "geomRebuild", start);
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

    private void patchChunkTail(final BoxController boxController, final SelectionPatchSpec patch,
                                Chunk chunk, int chunkStart, int chunkEnd, int n) {
        final int localFrom = chunk.dirtyFromLocal;
        final int start = chunkStart + localFrom;
        final int count = chunkEnd - start;
        if (count <= 0) return;

        writeVerts(chunk.faces, localFrom * PathVertexLayout.FACE_VERTS_PER_BOX,
                GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                count * PathVertexLayout.FACE_VERTS_PER_BOX,
                r -> boxController.render(r, patch.facePicker, start, chunkEnd));

        int hitboxBase = chunk.boxCount * PathVertexLayout.FACE_VERTS_PER_BOX;
        int hitboxVertsPerBox = chunk.hitboxEdges * PathVertexLayout.THICK_EDGE_VERTS;
        if (chunk.hitboxEdges != 0) {
            final boolean full = patch.showFullHitbox;
            writeVerts(chunk.faces, hitboxBase + localFrom * hitboxVertsPerBox,
                    GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                    count * hitboxVertsPerBox,
                    r -> {
                        if (full) {
                            boxController.renderHitboxFullWireframe(r, patch.hitboxPicker, false, start, chunkEnd);
                        } else {
                            boxController.renderHitboxFloorOutline(r, patch.hitboxPicker, false, start, chunkEnd);
                        }
                    });
        }

        int arrowTo = Math.min(chunkEnd, n - 1);
        if (chunk.arrowsPerBox > 0 && arrowTo > start) {
            int arrowBase = hitboxBase + chunk.boxCount * hitboxVertsPerBox;
            int arrowStride = chunk.arrowsPerBox * PathVertexLayout.ARROW_VERTS_PER_BOX;
            writeVerts(chunk.faces, arrowBase + localFrom * arrowStride,
                    GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                    (arrowTo - start) * arrowStride,
                    r -> boxController.renderFacingArrows(r, patch.drawYawArrows, patch.drawCombinedArrows,
                            patch.yawArrowArgb, patch.combinedArrowArgb, start, arrowTo));
        }

        writeVerts(chunk.lines, localFrom * PathVertexLayout.LINE_VERTS_PER_BOX,
                GL11.GL_LINES, BoxRenderer.Mode.LINES,
                count * PathVertexLayout.LINE_VERTS_PER_BOX,
                r -> boxController.render(r, patch.linePicker, start, chunkEnd));
    }

    private void patchChunkBox(final BoxController boxController, Chunk chunk, int chunkStart,
                               final int i, SelectionPatchSpec patch) {
        int local = i - chunkStart;
        TickState state = boxController.getState(i);
        final int faceArgb = patch.facePicker.argbFor(i, state);
        writeVerts(chunk.faces, local * PathVertexLayout.FACE_VERTS_PER_BOX,
                GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                PathVertexLayout.FACE_VERTS_PER_BOX,
                r -> r.drawBox(boxController.getTickAabb(i), faceArgb));

        if (chunk.hitboxEdges != 0) {
            int hitboxBase = chunk.boxCount * PathVertexLayout.FACE_VERTS_PER_BOX;
            int hitboxVertsPerBox = chunk.hitboxEdges * PathVertexLayout.THICK_EDGE_VERTS;
            final int hitboxArgb = patch.hitboxPicker.argbFor(i, state);
            final boolean full = patch.showFullHitbox;
            writeVerts(chunk.faces, hitboxBase + local * hitboxVertsPerBox,
                    GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES, hitboxVertsPerBox,
                    r -> {
                        if (full) {
                            boxController.emitHitboxFullWireframeAt(r, hitboxArgb, false, i);
                        } else {
                            boxController.emitHitboxFloorOutlineAt(r, hitboxArgb, false, i);
                        }
                    });
        }

        final int lineArgb = patch.linePicker.argbFor(i, state);
        writeVerts(chunk.lines, local * PathVertexLayout.LINE_VERTS_PER_BOX,
                GL11.GL_LINES, BoxRenderer.Mode.LINES,
                PathVertexLayout.LINE_VERTS_PER_BOX,
                r -> r.drawBox(boxController.getTickAabb(i), lineArgb));
    }

    private void bakeChunk(final BoxController boxController, PathRenderPlan plan, Settings settings,
                           Chunk chunk, int k, int n) {
        final int from = k * CHUNK;
        final int to = Math.min(n, from + CHUNK);
        final int len = to - from;
        final SelectionPatchSpec patch = plan.patch;
        final int hitboxEdges = patch.hitboxEdges();
        final boolean hitbox = hitboxEdges != 0;
        final int arrowTo = Math.min(to, n - 1);
        final int arrowCount = Math.max(0, arrowTo - from);
        final int subtickArgb = BoxStyle.subtickPathArgb(settings);
        final boolean reach = plan.reachLineVerts > 0 && arrowTo > from;
        final int missArgb = reach ? BoxStyle.hitDistanceMissArgb(settings) : 0;
        final int hitArgb = reach ? BoxStyle.hitDistanceHitArgb(settings) : 0;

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

        int knownFaceVerts = patch.showSubtick && hitbox
                ? -1
                : len * PathVertexLayout.FACE_VERTS_PER_BOX
                + len * hitboxEdges * PathVertexLayout.THICK_EDGE_VERTS
                + arrowCount * patch.arrowsPerBox * PathVertexLayout.ARROW_VERTS_PER_BOX;
        int knownLineVerts = (patch.showSubtick || reach)
                ? -1
                : len * PathVertexLayout.LINE_VERTS_PER_BOX;

        chunk.faces = uploadVbo(chunk.faces, GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES, knownFaceVerts, faces);
        chunk.faceVerts = lastBakeVertices;
        chunk.faceCapacityVerts = lastBakeVertices;
        chunk.lines = uploadVbo(chunk.lines, GL11.GL_LINES, BoxRenderer.Mode.LINES, knownLineVerts, lines);
        chunk.lineVerts = lastBakeVertices;
        chunk.lineCapacityVerts = lastBakeVertices;

        chunk.boxCount = len;
        chunk.arrowCount = arrowCount;
        chunk.hitboxEdges = hitboxEdges;
        chunk.arrowsPerBox = patch.arrowsPerBox;
        chunk.useSubtick = patch.showSubtick;
        chunk.hasReach = plan.reachLineVerts > 0;
        chunk.dirtyFromLocal = Integer.MAX_VALUE;
        chunk.fullDirty = false;
        chunk.ready = true;
        chunk.dirty = false;
    }

    private void bakeTail(PathRenderPlan plan) {
        if (plan.constraintFaceVerts == 0) {
            tail.faceVerts = 0;
        } else if (tail.faces != null && tail.faceCapacityVerts == plan.constraintFaceVerts) {
            writeVerts(tail.faces, 0, GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                    plan.constraintFaceVerts, plan.constraintFaceEmitter);
            tail.faceVerts = plan.constraintFaceVerts;
        } else {
            tail.faces = uploadVbo(tail.faces, GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES,
                    plan.constraintFaceVerts, plan.constraintFaceEmitter);
            tail.faceVerts = lastBakeVertices;
            tail.faceCapacityVerts = lastBakeVertices;
        }

        if (plan.constraintLineVerts == 0) {
            tail.lineVerts = 0;
        } else if (tail.lines != null && tail.lineCapacityVerts == plan.constraintLineVerts) {
            writeVerts(tail.lines, 0, GL11.GL_LINES, BoxRenderer.Mode.LINES,
                    plan.constraintLineVerts, plan.constraintLineEmitter);
            tail.lineVerts = plan.constraintLineVerts;
        } else {
            tail.lines = uploadVbo(tail.lines, GL11.GL_LINES, BoxRenderer.Mode.LINES,
                    plan.constraintLineVerts, plan.constraintLineEmitter);
            tail.lineVerts = lastBakeVertices;
            tail.lineCapacityVerts = lastBakeVertices;
        }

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

    private VertexBuffer uploadVbo(VertexBuffer existing, int glMode, BoxRenderer.Mode mode,
                                   int knownVertices, Consumer<BoxRenderer> emitter) {
        int vertices = knownVertices;
        if (vertices < 0) {
            CountingBoxRenderer counter = new CountingBoxRenderer(mode);
            emitter.accept(counter);
            vertices = (int) counter.vertexCount();
        }
        lastBakeVertices = vertices;
        if (vertices == 0) return existing;

        //? if >=1.12 {
        BufferBuilder builder = scratch(vertices);
        //?} else {
        /*WorldRenderer builder = scratch(vertices);
        *///?}
        builder.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        emitter.accept(new ForgeBoxRenderer(builder, anchorX, anchorY, anchorZ, mode));
        builder.finishDrawing();
        VertexBuffer vbo = existing != null ? existing : new VertexBuffer(DefaultVertexFormats.POSITION_COLOR);
        vbo.bufferData(builder.getByteBuffer());
        builder.reset();
        return vbo;
    }

    private void writeVerts(VertexBuffer vbo, int vertexOffset, int glMode, BoxRenderer.Mode mode,
                            int vertexCount, Consumer<BoxRenderer> emit) {
        if (vbo == null || vertexCount == 0) return;
        //? if >=1.12 {
        BufferBuilder builder = scratch(vertexCount);
        //?} else {
        /*WorldRenderer builder = scratch(vertexCount);
        *///?}
        builder.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        emit.accept(new ForgeBoxRenderer(builder, anchorX, anchorY, anchorZ, mode));
        builder.finishDrawing();
        ByteBuffer bytes = builder.getByteBuffer();
        vbo.bindBuffer();
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, (long) vertexOffset * STRIDE, bytes);
        vbo.unbindBuffer();
        builder.reset();
    }

    public void draw(double camX, double camY, double camZ, double maxDistanceSq) {
        if (!built) return;
        visibleChunks.clear();
        boolean bounded = maxDistanceSq < Double.POSITIVE_INFINITY;
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            if (c.ready && (!bounded || (c.boundsReady && c.distanceSq(camX, camY, camZ) <= maxDistanceSq))) {
                visibleChunks.add(c);
            }
        }
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);

        GlStateManager.depthMask(false);
        for (int i = 0; i < visibleChunks.size(); i++) {
            Chunk c = visibleChunks.get(i);
            if (c.lines != null && c.lineVerts > 0) {
                drawVbo(c.lines, GL11.GL_LINES, c.lineVerts);
            }
        }
        if (tail.ready && tail.lines != null && tail.lineVerts > 0) {
            drawVbo(tail.lines, GL11.GL_LINES, tail.lineVerts);
        }

        GlStateManager.depthMask(true);
        for (int i = 0; i < visibleChunks.size(); i++) {
            Chunk c = visibleChunks.get(i);
            if (c.faces != null && c.faceVerts > 0) {
                drawVbo(c.faces, GL11.GL_TRIANGLES, c.faceVerts);
            }
        }
        if (tail.ready && tail.faces != null && tail.faceVerts > 0) {
            GlStateManager.depthMask(false);
            GlStateManager.enableCull();
            drawVbo(tail.faces, GL11.GL_TRIANGLES, tail.faceVerts);
            GlStateManager.disableCull();
            GlStateManager.depthMask(true);
        }

        GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
        GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
    }

    private static void drawVbo(VertexBuffer vbo, int glMode, int vertexCount) {
        vbo.bindBuffer();
        GL11.glVertexPointer(3, GL11.GL_FLOAT, STRIDE, 0L);
        GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, STRIDE, 12L);
        GL11.glDrawArrays(glMode, 0, vertexCount);
        vbo.unbindBuffer();
    }

    public double anchorX() { return anchorX; }
    public double anchorY() { return anchorY; }
    public double anchorZ() { return anchorZ; }

    public void close() {
        for (int i = 0; i < chunks.size(); i++) {
            chunks.get(i).close();
        }
        chunks.clear();
        visibleChunks.clear();
        tail.close();
        scratch = null;
        scratchInts = 0;
        built = false;
        pendingTail = false;
        residentChunks = 0;
        bakedGeometryRev = -1;
    }
}
