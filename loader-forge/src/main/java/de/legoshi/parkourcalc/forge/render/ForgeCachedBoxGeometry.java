package de.legoshi.parkourcalc.forge.render;

import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.SelectionPatchSpec;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

@SuppressWarnings("DuplicatedCode")
public final class ForgeCachedBoxGeometry {

    private static final int STRIDE = 16;
    private static final int INTS_PER_VERTEX = STRIDE / 4;
    private static final int CHUNK = 1024;
    private static final int MAX_RESIDENT_CHUNKS = 32;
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
        VertexBuffer lines;
        int lineVerts;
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
                faces.deleteGlBuffers();
                faces = null;
            }
            if (lines != null) {
                lines.deleteGlBuffers();
                lines = null;
            }
            faceVerts = 0;
            lineVerts = 0;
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
            if (from == 0) {
                Vec3dCore first = boxController.getPosition(0);
                if (!built || Math.abs(first.x - anchorX) > ANCHOR_RANGE || Math.abs(first.y - anchorY) > ANCHOR_RANGE
                        || Math.abs(first.z - anchorZ) > ANCHOR_RANGE) {
                    anchorX = first.x;
                    anchorY = first.y;
                    anchorZ = first.z;
                    geometryChanged = true;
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
                c.dirty = true;
                if (geometryChanged) {
                    c.boundsReady = false;
                    if (c.ready) {
                        c.ready = false;
                        residentChunks--;
                    }
                }
            }
            if (geometryChanged) {
                tail.ready = false;
            }
            pendingTail = true;
        } else if (plan.structuralHash != bakedStructuralHash) {
            pendingTail = true;
        }
        if (!plan.selection.equals(bakedSelection)) {
            markChangedSelectionChunks(plan.selection, n);
            bakedSelection = new HashSet<Integer>(plan.selection);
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

    private void bakeChunk(final BoxController boxController, PathRenderPlan plan, Settings settings,
                           Chunk chunk, int k, int n) {
        final int from = k * CHUNK;
        final int to = Math.min(n, from + CHUNK);
        final SelectionPatchSpec patch = plan.patch;
        final boolean hitbox = patch.hitboxEdges() != 0;
        final int arrowTo = Math.min(to, n - 1);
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
        chunk.faces = bake(GL11.GL_TRIANGLES, BoxRenderer.Mode.FACES, faceEmitter);
        chunk.faceVerts = lastBakeVertices;
        chunk.lines = bake(GL11.GL_LINES, BoxRenderer.Mode.LINES, lineEmitter);
        chunk.lineVerts = lastBakeVertices;
    }

    private VertexBuffer bake(int glMode, BoxRenderer.Mode mode, Consumer<BoxRenderer> emitter) {
        CountingBoxRenderer counter = new CountingBoxRenderer(mode);
        emitter.accept(counter);
        long vertices = counter.vertexCount();
        lastBakeVertices = (int) vertices;
        if (vertices == 0) return null;

        //? if >=1.12 {
        BufferBuilder builder = scratch((int) vertices);
        //?} else {
        /*WorldRenderer builder = scratch((int) vertices);
        *///?}
        builder.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        emitter.accept(new ForgeBoxRenderer(builder, anchorX, anchorY, anchorZ, mode));
        builder.finishDrawing();
        VertexBuffer vbo = new VertexBuffer(DefaultVertexFormats.POSITION_COLOR);
        vbo.bufferData(builder.getByteBuffer());
        builder.reset();
        return vbo;
    }

    public void draw(double camX, double camY, double camZ, double maxDistanceSq) {
        if (!built) return;
        visibleChunks.clear();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk c = chunks.get(i);
            if (c.ready && (maxDistanceSq == Double.POSITIVE_INFINITY || c.distanceSq(camX, camY, camZ) <= maxDistanceSq)) {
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
