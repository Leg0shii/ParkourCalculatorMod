package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.ConstraintBoxSource;
import de.legoshi.parkourcalc.core.render.ConstraintPalette;
import de.legoshi.parkourcalc.core.render.ConstraintPlate;
import de.legoshi.parkourcalc.core.render.CountingBoxRenderer;
import de.legoshi.parkourcalc.core.render.PathVertexLayout;
import de.legoshi.parkourcalc.core.render.ReachProbe;
import de.legoshi.parkourcalc.core.render.TickFocus;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Loader-agnostic owner of the simulated-path boxes. Loaders populate via add()
 * after each runSimulation, then drive draws by calling render(BoxRenderer, BoxColorPicker)
 * from their world-render hook. Drag pick logic lives in BoxDragController.
 */
public final class BoxController {

    private static final double PICK_REACH = 128.0;
    private static final double PICK_EPS = 1.0e-3;

    private static final double ARROW_SHAFT_LEN = 0.29;
    private static final double ARROW_HEAD_LEN = 0.12;
    private static final double ARROW_HEAD_HALF_WIDTH = 0.065;
    private static final double ARROW_THICKNESS = 0.016;

    private static final int GIZMO_SEGMENTS = 48;


    private static final int SPAN = 0;
    private static final int INSET_LO = 1;
    private static final int INSET_HI = 2;

    private final List<Vec3dCore> positions = new ArrayList<>();
    private final List<TickState> states = new ArrayList<>();
    private final List<AABB> tickAabbs = new ArrayList<>();
    private float[] pitches = new float[0];

    private double boxSize = BoxStyle.BOX_SIZE;
    private TickFocus focus = TickFocus.NONE;
    private long geometryRev = 1;
    private int dirtyFrom = Integer.MAX_VALUE;
    private long dirtyBaseRev = 1;
    private long subtickWalkTotal;

    private void bumpGeometry(int from) {
        geometryRev++;
        if (from < dirtyFrom) dirtyFrom = from;
        if (from < pickDirtyFrom) pickDirtyFrom = from;
    }

    public int takeDirtyFrom(long sinceRev) {
        int result;
        if (sinceRev >= geometryRev) {
            result = positions.size();
        } else if (sinceRev >= dirtyBaseRev) {
            result = Math.min(dirtyFrom, positions.size());
        } else {
            result = 0;
        }
        dirtyFrom = Integer.MAX_VALUE;
        dirtyBaseRev = geometryRev;
        return result;
    }

    public void add(TickState state) {
        positions.add(state.position);
        states.add(state);
        tickAabbs.add(AABB.ofCenteredXZ(state.position, boxSize));
        subtickWalkTotal += state.subtickPath.isEmpty() ? 1 : state.subtickPath.size();
        bumpGeometry(positions.size() - 1);
    }

    public void replaceFrom(int from, List<TickState> tail) {
        while (positions.size() > from) {
            int last = positions.size() - 1;
            positions.remove(last);
            TickState removed = states.remove(last);
            subtickWalkTotal -= removed.subtickPath.isEmpty() ? 1 : removed.subtickPath.size();
            tickAabbs.remove(last);
        }
        for (int i = 0; i < tail.size(); i++) {
            TickState state = tail.get(i);
            positions.add(state.position);
            states.add(state);
            subtickWalkTotal += state.subtickPath.isEmpty() ? 1 : state.subtickPath.size();
            tickAabbs.add(AABB.ofCenteredXZ(state.position, boxSize));
        }
        bumpGeometry(from);
    }

    public void clearAll() {
        positions.clear();
        states.clear();
        tickAabbs.clear();
        pitches = new float[0];
        subtickWalkTotal = 0;
        bumpGeometry(0);
    }

    public void setPitches(float[] pitches) {
        float[] next = pitches != null ? pitches : new float[0];
        int firstDiff = -1;
        if (next.length != this.pitches.length) {
            firstDiff = Math.min(next.length, this.pitches.length);
        }
        int common = Math.min(next.length, this.pitches.length);
        for (int i = 0; i < common; i++) {
            if (Float.compare(next[i], this.pitches[i]) != 0) {
                firstDiff = firstDiff < 0 ? i : Math.min(firstDiff, i);
                break;
            }
        }
        this.pitches = next;
        if (firstDiff >= 0) {
            bumpGeometry(firstDiff);
        }
    }

    public void updatePitchesFrom(int from, int totalCount, float startPitch, List<InputRow> rows) {
        if (totalCount <= 0) {
            setPitches(new float[0]);
            return;
        }
        int start = Math.max(0, Math.min(from, this.pitches.length));
        float[] next = this.pitches.length == totalCount ? this.pitches : new float[totalCount];
        if (next != this.pitches && start > 0) {
            System.arraycopy(this.pitches, 0, next, 0, Math.min(start, totalCount));
        }
        int firstDiff = this.pitches.length != totalCount ? Math.min(this.pitches.length, totalCount) : -1;
        int rowCount = rows.size();
        for (int i = start; i < totalCount; i++) {
            float val;
            if (i == 0) {
                val = startPitch;
            } else {
                val = i - 1 < rowCount
                        ? de.legoshi.parkourcalc.core.PlaybackController.applyPitch(next[i - 1], rows.get(i - 1))
                        : next[i - 1];
            }
            if (i < this.pitches.length && Float.compare(val, this.pitches[i]) != 0) {
                if (firstDiff < 0 || i < firstDiff) firstDiff = i;
            }
            next[i] = val;
        }
        this.pitches = next;
        if (firstDiff >= 0) {
            bumpGeometry(firstDiff);
        }
    }

    public float getPitch(int index) {
        if (index < 0 || index >= pitches.length) return 0f;
        return pitches[index];
    }

    public boolean isEmpty() {
        return positions.isEmpty();
    }

    public int size() {
        return positions.size();
    }

    public void setBoxSize(double size) {
        if (size == this.boxSize) return;
        this.boxSize = size;
        tickAabbs.clear();
        for (Vec3dCore position : positions) {
            tickAabbs.add(AABB.ofCenteredXZ(position, size));
        }
        bumpGeometry(0);
    }

    /** Monotonic counter; loaders snapshot it and rebuild cached buffers when it changes. */
    public long getGeometryRev() {
        return geometryRev;
    }

    /** First box's AABB, or null if empty. Used loader-side for start-position drag. */
    public AABB getFirst() {
        return positions.isEmpty() ? null : AABB.ofCenteredXZ(positions.get(0), boxSize);
    }

    public AABB getBox(int index) {
        if (index < 0 || index >= positions.size()) return null;
        return AABB.ofCenteredXZ(positions.get(index), boxSize);
    }

    public Vec3dCore getCenter(int index) {
        if (index < 0 || index >= positions.size()) return null;
        Vec3dCore p = positions.get(index);
        return new Vec3dCore(p.x, p.y + boxSize * 0.5, p.z);
    }

    /** Yaw recorded on the simulator/InputRow at this index. */
    public float getYaw(int index) {
        return states.get(index).yaw;
    }

    public float getAppliedYaw(int index) {
        if (index < 0 || index >= states.size()) return 0f;
        return states.get(index + 1 < states.size() ? index + 1 : index).yaw;
    }

    public float getAppliedPitch(int index) {
        if (index < 0) return 0f;
        return getPitch(index + 1 < pitches.length ? index + 1 : index);
    }

    /** Unmodifiable view of recorded per-tick states; index aligned with positions. */
    public List<TickState> getStates() {
        return Collections.unmodifiableList(states);
    }

    private static final int PICK_CHUNK = 256;
    private long pickChunksRev = -1L;
    private int pickDirtyFrom = 0;
    private double[] pickChunkBounds = new double[0];

    private void ensurePickChunkBounds() {
        if (pickChunksRev == geometryRev) return;
        int n = positions.size();
        int chunks = (n + PICK_CHUNK - 1) / PICK_CHUNK;
        int startChunk = pickChunksRev < 0 ? 0 : Math.max(0, pickDirtyFrom / PICK_CHUNK);
        if (pickChunkBounds.length < chunks * 6) {
            double[] grown = new double[chunks * 6];
            if (startChunk > 0 && pickChunkBounds.length > 0) {
                System.arraycopy(pickChunkBounds, 0, grown, 0, Math.min(pickChunkBounds.length, startChunk * 6));
            }
            pickChunkBounds = grown;
        }
        double pad = boxSize * 0.5 + PICK_EPS;
        for (int c = startChunk; c < chunks; c++) {
            int from = c * PICK_CHUNK;
            int to = Math.min(n, from + PICK_CHUNK);
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (int i = from; i < to; i++) {
                Vec3dCore p = positions.get(i);
                if (p.x < minX) minX = p.x;
                if (p.y < minY) minY = p.y;
                if (p.z < minZ) minZ = p.z;
                if (p.x > maxX) maxX = p.x;
                if (p.y > maxY) maxY = p.y;
                if (p.z > maxZ) maxZ = p.z;
            }
            int base = c * 6;
            pickChunkBounds[base] = minX - pad;
            pickChunkBounds[base + 1] = minY - PICK_EPS;
            pickChunkBounds[base + 2] = minZ - pad;
            pickChunkBounds[base + 3] = maxX + pad;
            pickChunkBounds[base + 4] = maxY + boxSize + PICK_EPS;
            pickChunkBounds[base + 5] = maxZ + pad;
        }
        pickDirtyFrom = Integer.MAX_VALUE;
        pickChunksRev = geometryRev;
    }

    public int pickBoxIndex(Vec3dCore rayOrigin, Vec3dCore rayDirection) {
        int n = positions.size();
        if (n == 0) return -1;
        int best = -1;
        double bestT = PICK_REACH;
        double ox = rayOrigin.x, oy = rayOrigin.y, oz = rayOrigin.z;
        double dx = rayDirection.x, dy = rayDirection.y, dz = rayDirection.z;
        double maxDistSq = (PICK_REACH + boxSize + 1.0) * (PICK_REACH + boxSize + 1.0);
        if (n > PICK_CHUNK) {
            ensurePickChunkBounds();
            int chunks = (n + PICK_CHUNK - 1) / PICK_CHUNK;
            for (int c = 0; c < chunks; c++) {
                int base = c * 6;
                if (rayHitT(ox, oy, oz, dx, dy, dz,
                        pickChunkBounds[base], pickChunkBounds[base + 1], pickChunkBounds[base + 2],
                        pickChunkBounds[base + 3], pickChunkBounds[base + 4], pickChunkBounds[base + 5],
                        bestT) < 0) {
                    continue;
                }
                int from = c * PICK_CHUNK;
                int to = Math.min(n, from + PICK_CHUNK);
                for (int i = from; i < to; i++) {
                    Vec3dCore p = positions.get(i);
                    double rx = p.x - ox;
                    double ry = p.y - oy;
                    double rz = p.z - oz;
                    if (rx * rx + ry * ry + rz * rz > maxDistSq) continue;
                    AABB centered = tickAabbs.get(i);
                    double t = rayHitT(ox, oy, oz, dx, dy, dz,
                            centered.min.x - PICK_EPS, centered.min.y - PICK_EPS, centered.min.z - PICK_EPS,
                            centered.max.x + PICK_EPS, centered.max.y + PICK_EPS, centered.max.z + PICK_EPS,
                            bestT);
                    if (t >= 0 && t < bestT) {
                        bestT = t;
                        best = i;
                    }
                }
            }
            return best;
        }
        for (int i = 0; i < n; i++) {
            Vec3dCore p = positions.get(i);
            double rx = p.x - ox;
            double ry = p.y - oy;
            double rz = p.z - oz;
            if (rx * rx + ry * ry + rz * rz > maxDistSq) continue;
            AABB centered = tickAabbs.get(i);
            double t = rayHitT(ox, oy, oz, dx, dy, dz,
                    centered.min.x - PICK_EPS, centered.min.y - PICK_EPS, centered.min.z - PICK_EPS,
                    centered.max.x + PICK_EPS, centered.max.y + PICK_EPS, centered.max.z + PICK_EPS,
                    bestT);
            if (t >= 0 && t < bestT) {
                bestT = t;
                best = i;
            }
        }
        return best;
    }

    private static double rayHitT(Vec3dCore o, Vec3dCore d, AABB box, double maxT) {
        return rayHitT(o.x, o.y, o.z, d.x, d.y, d.z,
                box.min.x, box.min.y, box.min.z, box.max.x, box.max.y, box.max.z, maxT);
    }

    private static double rayHitT(double ox, double oy, double oz, double dx, double dy, double dz,
                                  double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                  double maxT) {
        double tmin = 0.0;
        double tmax = maxT;

        if (Math.abs(dx) < 1.0e-12) {
            if (ox < minX || ox > maxX) return -1;
        } else {
            double inv = 1.0 / dx;
            double t1 = (minX - ox) * inv;
            double t2 = (maxX - ox) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmax < tmin) return -1;
        }

        if (Math.abs(dy) < 1.0e-12) {
            if (oy < minY || oy > maxY) return -1;
        } else {
            double inv = 1.0 / dy;
            double t1 = (minY - oy) * inv;
            double t2 = (maxY - oy) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmax < tmin) return -1;
        }

        if (Math.abs(dz) < 1.0e-12) {
            if (oz < minZ || oz > maxZ) return -1;
        } else {
            double inv = 1.0 / dz;
            double t1 = (minZ - oz) * inv;
            double t2 = (maxZ - oz) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmax < tmin) return -1;
        }

        return tmin;
    }

    public boolean isCursorOverConstraint(Vec3dCore rayOrigin, Vec3dCore rayDirection, ConstraintBoxSource source) {
        int n = positions.size();
        Iterable<Integer> sparse = source.populatedTicks();
        if (sparse != null) {
            for (int i : sparse) {
                if (i < 0 || i >= n) continue;
                for (ConstraintPlate plate : source.platesAt(i)) {
                    if (!plate.pickable) continue;
                    if (closestPlateFace(plate, rayOrigin, rayDirection) >= 0) return true;
                }
            }
            return false;
        }
        for (int i = 0; i < n; i++) {
            for (ConstraintPlate plate : source.platesAt(i)) {
                if (!plate.pickable) continue;
                if (closestPlateFace(plate, rayOrigin, rayDirection) >= 0) return true;
            }
        }
        return false;
    }

    public WorldPick pickWorld(Vec3dCore rayOrigin, Vec3dCore rayDirection, ConstraintBoxSource source) {
        int n = positions.size();
        int box = pickBoxIndex(rayOrigin, rayDirection);
        if (box >= 0 && box < n - 1) return WorldPick.box(box);

        double bestT = PICK_REACH;
        int bestTick = -1;
        int[] bestIndices = null;
        Iterable<Integer> sparse = source.populatedTicks();
        if (sparse != null) {
            for (int i : sparse) {
                if (i < 0 || i >= n) continue;
                for (ConstraintPlate plate : source.platesAt(i)) {
                    if (!plate.pickable) continue;
                    double t = closestPlateFace(plate, rayOrigin, rayDirection);
                    if (t >= 0 && t < bestT) {
                        bestT = t;
                        bestTick = plate.tick;
                        bestIndices = plate.constraintIndices;
                    }
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                for (ConstraintPlate plate : source.platesAt(i)) {
                    if (!plate.pickable) continue;
                    double t = closestPlateFace(plate, rayOrigin, rayDirection);
                    if (t >= 0 && t < bestT) {
                        bestT = t;
                        bestTick = plate.tick;
                        bestIndices = plate.constraintIndices;
                    }
                }
            }
        }
        if (bestTick >= 0) return WorldPick.constraint(bestTick, bestIndices);
        return null;
    }

    private double closestPlateFace(ConstraintPlate plate, Vec3dCore rayOrigin, Vec3dCore rayDirection) {
        double best = -1;
        for (AABB face : plate.front) {
            double t = rayHitT(rayOrigin, rayDirection, face, PICK_REACH);
            if (t >= 0 && (best < 0 || t < best)) best = t;
        }
        for (AABB face : plate.back) {
            double t = rayHitT(rayOrigin, rayDirection, face, PICK_REACH);
            if (t >= 0 && (best < 0 || t < best)) best = t;
        }
        return best;
    }

    public void render(BoxRenderer renderer, BoxColorPicker picker,
                       double camX, double camY, double camZ, double maxDistanceSq) {
        for (int i = 0; i < positions.size(); i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
            renderer.drawBox(tickAabbs.get(i), picker.argbFor(i, states.get(i)));
        }
    }

    public void setFocus(TickFocus focus) {
        this.focus = focus;
    }

    public void render(BoxRenderer renderer, BoxColorPicker picker, int from, int to) {
        for (int i = from; i < to; i++) {
            renderer.drawBox(tickAabbs.get(i), picker.argbFor(i, states.get(i)));
        }
    }

    public void renderConstraints(BoxRenderer renderer, ConstraintBoxSource source, ConstraintPalette palette,
                                  boolean outlinePass, double camX, double camY, double camZ, double maxDistanceSq) {
        int n = positions.size();
        Iterable<Integer> sparse = source.populatedTicks();
        if (sparse != null) {
            for (int i : sparse) {
                if (i < 0 || i >= n || !inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
                emitConstraintPlates(renderer, source.platesAt(i), palette, outlinePass, i);
            }
            return;
        }
        for (int i = 0; i < n; i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
            emitConstraintPlates(renderer, source.platesAt(i), palette, outlinePass, i);
        }
    }

    private void emitConstraintPlates(BoxRenderer renderer, List<ConstraintPlate> plates,
                                      ConstraintPalette palette, boolean outlinePass, int tick) {
        for (ConstraintPlate plate : plates) {
            if (outlinePass) {
                int outline = plate.highlighted ? palette.highlightArgb() : focus.argbAt(tick, palette.outlineArgb(plate.satisfied));
                for (AABB box : plate.front) {
                    renderer.drawBox(box, outline);
                }
                for (AABB box : plate.back) {
                    renderer.drawBox(box, outline);
                }
            } else {
                for (AABB box : plate.front) {
                    renderer.drawBox(box, focus.argbAt(tick, palette.frontArgb()));
                }
                for (AABB box : plate.back) {
                    renderer.drawBox(box, focus.argbAt(tick, palette.backArgb()));
                }
            }
        }
    }

    public int constraintFaceVertexCount(ConstraintBoxSource source, ConstraintPalette palette) {
        CountingBoxRenderer counter = new CountingBoxRenderer(BoxRenderer.Mode.FACES);
        renderConstraints(counter, source, palette, false, 0, 0, 0, Double.POSITIVE_INFINITY);
        return (int) counter.vertexCount();
    }

    public int constraintLineVertexCount(ConstraintBoxSource source, ConstraintPalette palette) {
        CountingBoxRenderer counter = new CountingBoxRenderer(BoxRenderer.Mode.LINES);
        renderConstraints(counter, source, palette, true, 0, 0, 0, Double.POSITIVE_INFINITY);
        return (int) counter.vertexCount();
    }

    /** Cached AABB at index i, in the simulator's world coords. Null if out of range. */
    public AABB getTickAabb(int index) {
        if (index < 0 || index >= tickAabbs.size()) return null;
        return tickAabbs.get(index);
    }

    public Vec3dCore getPosition(int index) {
        if (index < 0 || index >= positions.size()) return null;
        return positions.get(index);
    }

    public TickState getState(int index) {
        if (index < 0 || index >= states.size()) return null;
        return states.get(index);
    }

    public void renderHitboxFloorOutline(BoxRenderer renderer, BoxColorPicker picker, boolean useSubtickPositions,
                                         double camX, double camY, double camZ, double maxDistanceSq) {
        for (int i = 0; i < states.size(); i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
            emitHitboxFloorOutlineAt(renderer, picker.argbFor(i, states.get(i)), useSubtickPositions, i);
        }
    }

    public void renderHitboxFloorOutline(BoxRenderer renderer, BoxColorPicker picker, boolean useSubtickPositions,
                                         int from, int to) {
        for (int i = from; i < to; i++) {
            emitHitboxFloorOutlineAt(renderer, picker.argbFor(i, states.get(i)), useSubtickPositions, i);
        }
    }

    /** Emits one tick's hitbox floor outline; used both by the full-pass loop and by selection patching. */
    public void emitHitboxFloorOutlineAt(BoxRenderer renderer, int argb, boolean useSubtickPositions, int i) {
        double t = BoxStyle.HITBOX_EDGE_THICKNESS;
        List<Vec3dCore> walk = walkFor(i, states.get(i), useSubtickPositions);
        for (int k = 0; k < walk.size(); k++) {
            Vec3dCore p = walk.get(k);
            double x0 = p.x - BoxStyle.HITBOX_HALF_WIDTH;
            double z0 = p.z - BoxStyle.HITBOX_HALF_WIDTH;
            double x1 = p.x + BoxStyle.HITBOX_HALF_WIDTH;
            double z1 = p.z + BoxStyle.HITBOX_HALF_WIDTH;
            double y = p.y;
            emitInsetEdge(renderer, x0, y, z0, x1, y, z1, SPAN, INSET_LO, INSET_LO, t, argb);
            emitInsetEdge(renderer, x0, y, z0, x1, y, z1, SPAN, INSET_LO, INSET_HI, t, argb);
            emitInsetEdge(renderer, x0, y, z0, x1, y, z1, INSET_LO, INSET_LO, SPAN, t, argb);
            emitInsetEdge(renderer, x0, y, z0, x1, y, z1, INSET_HI, INSET_LO, SPAN, t, argb);
        }
    }

    /** Number of walk positions (sub-tick samples) for this tick; hitbox geometry scales by this. */
    public int hitboxWalkCount(int index, boolean useSubtickPositions) {
        if (!useSubtickPositions) return 1;
        List<Vec3dCore> path = states.get(index).subtickPath;
        return path.isEmpty() ? 1 : path.size();
    }

    private long totalHitboxWalk(boolean useSubtickPositions) {
        return useSubtickPositions ? subtickWalkTotal : states.size();
    }

    /** Whether the faces pass fits one buffer; loaders drop the hitbox (not the path) when it doesn't. */
    public boolean facePassFitsBudget(int hitboxEdges, boolean useSubtickPositions, int arrowsPerBox) {
        if (hitboxEdges == 0) return true;
        long n = positions.size();
        long faceVerts = n * PathVertexLayout.FACE_VERTS_PER_BOX
                + (long) hitboxEdges * PathVertexLayout.THICK_EDGE_VERTS * totalHitboxWalk(useSubtickPositions)
                + (arrowsPerBox > 0 && n > 0 ? (n - 1) * (long) arrowsPerBox * PathVertexLayout.ARROW_VERTS_PER_BOX : 0);
        return faceVerts <= PathVertexLayout.MAX_PASS_VERTICES;
    }

    public void renderHitboxFullWireframe(BoxRenderer renderer, BoxColorPicker picker, boolean useSubtickPositions,
                                          double camX, double camY, double camZ, double maxDistanceSq) {
        for (int i = 0; i < states.size(); i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
            emitHitboxFullWireframeAt(renderer, picker.argbFor(i, states.get(i)), useSubtickPositions, i);
        }
    }

    public void renderHitboxFullWireframe(BoxRenderer renderer, BoxColorPicker picker, boolean useSubtickPositions,
                                          int from, int to) {
        for (int i = from; i < to; i++) {
            emitHitboxFullWireframeAt(renderer, picker.argbFor(i, states.get(i)), useSubtickPositions, i);
        }
    }

    /** Emits one tick's full hitbox wireframe; used both by the full-pass loop and by selection patching. */
    public void emitHitboxFullWireframeAt(BoxRenderer renderer, int argb, boolean useSubtickPositions, int i) {
        double t = BoxStyle.HITBOX_EDGE_THICKNESS;
        TickState s = states.get(i);
        List<Vec3dCore> walk = walkFor(i, s, useSubtickPositions);
        for (int k = 0; k < walk.size(); k++) {
            AABB hb = BoxStyle.hitboxAabbAt(walk.get(k), s.sneaking);
            double x0 = hb.min.x, y0 = hb.min.y, z0 = hb.min.z;
            double x1 = hb.max.x, y1 = hb.max.y, z1 = hb.max.z;
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, SPAN, INSET_LO, INSET_LO, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, SPAN, INSET_LO, INSET_HI, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_LO, INSET_LO, SPAN, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_HI, INSET_LO, SPAN, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, SPAN, INSET_HI, INSET_LO, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, SPAN, INSET_HI, INSET_HI, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_LO, INSET_HI, SPAN, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_HI, INSET_HI, SPAN, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_LO, SPAN, INSET_LO, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_HI, SPAN, INSET_LO, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_LO, SPAN, INSET_HI, t, argb);
            emitInsetEdge(renderer, x0, y0, z0, x1, y1, z1, INSET_HI, SPAN, INSET_HI, t, argb);
        }
    }

    private static void emitInsetEdge(BoxRenderer renderer,
                                      double minX, double minY, double minZ,
                                      double maxX, double maxY, double maxZ,
                                      int modeX, int modeY, int modeZ, double thickness, int argb) {
        double x0 = (modeX == INSET_HI) ? maxX - thickness : minX;
        double x1 = (modeX == INSET_LO) ? minX + thickness : maxX;
        double y0 = (modeY == INSET_HI) ? maxY - thickness : minY;
        double y1 = (modeY == INSET_LO) ? minY + thickness : maxY;
        double z0 = (modeZ == INSET_HI) ? maxZ - thickness : minZ;
        double z1 = (modeZ == INSET_LO) ? minZ + thickness : maxZ;
        renderer.drawBox(new AABB(new Vec3dCore(x0, y0, z0), new Vec3dCore(x1, y1, z1)), argb);
    }

    /** Contiguous in-range tick runs as flattened [start0,end0,start1,end1,...]; {0,size} when maxSq is infinite. */
    public int[] inRangeRuns(double camX, double camY, double camZ, double maxSq) {
        int n = positions.size();
        if (maxSq == Double.POSITIVE_INFINITY) {
            return new int[]{0, n};
        }
        List<Integer> bounds = new ArrayList<Integer>();
        boolean inRun = false;
        for (int i = 0; i < n; i++) {
            boolean in = inRange(i, camX, camY, camZ, maxSq);
            if (in && !inRun) {
                bounds.add(i);
                inRun = true;
            } else if (!in && inRun) {
                bounds.add(i);
                inRun = false;
            }
        }
        if (inRun) bounds.add(n);
        int[] runs = new int[bounds.size()];
        for (int i = 0; i < runs.length; i++) {
            runs[i] = bounds.get(i);
        }
        return runs;
    }

    private boolean inRange(int i, double camX, double camY, double camZ, double maxSq) {
        if (maxSq == Double.POSITIVE_INFINITY) return true;
        Vec3dCore p = positions.get(i);
        double dx = p.x - camX;
        double dy = p.y - camY;
        double dz = p.z - camZ;
        return dx * dx + dy * dy + dz * dz <= maxSq;
    }

    private List<Vec3dCore> walkFor(int tickIndex, TickState s, boolean useSubtickPositions) {
        if (useSubtickPositions && !s.subtickPath.isEmpty()) {
            return s.subtickPath;
        }
        return Collections.singletonList(positions.get(tickIndex));
    }

    public void renderFacingArrows(BoxRenderer renderer, boolean drawYaw, boolean drawCombined, int yawArgb, int combinedArgb, double camX, double camY, double camZ, double maxDistanceSq) {
        if (positions.isEmpty()) return;
        // Arrow at box i is the outgoing facing: states[i+1].yaw is the look direction used
        // during the tick that leaves box i. The final box has no outgoing tick, so it gets no arrow.
        for (int i = 0; i + 1 < states.size(); i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) continue;
            emitFacingArrowAt(renderer, drawYaw, drawCombined, focus.argbAt(i, yawArgb), focus.argbAt(i, combinedArgb), i);
        }
    }

    public void renderFacingArrows(BoxRenderer renderer, boolean drawYaw, boolean drawCombined, int yawArgb, int combinedArgb, int from, int to) {
        for (int i = from; i < to; i++) {
            emitFacingArrowAt(renderer, drawYaw, drawCombined, focus.argbAt(i, yawArgb), focus.argbAt(i, combinedArgb), i);
        }
    }

    private void emitFacingArrowAt(BoxRenderer renderer, boolean drawYaw, boolean drawCombined, int yawArgb, int combinedArgb, int i) {
        double half = boxSize * 0.5;
        Vec3dCore p = positions.get(i);

        double yawRad = Math.toRadians(states.get(i + 1).yaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);

        if (drawYaw) {
            emitArrow(renderer, p.x, p.y + half, p.z, fx, 0.0, fz, -fz, 0.0, fx, 0.0, 1.0, 0.0, yawArgb);
        }
        if (drawCombined) {
            double pitchRad = Math.toRadians(getPitch(i + 1));
            double cosP = Math.cos(pitchRad);
            double sinP = Math.sin(pitchRad);
            emitArrow(renderer, p.x, p.y + half, p.z,
                    fx * cosP, -sinP, fz * cosP,
                    -fz, 0.0, fx,
                    fx * sinP, cosP, fz * sinP, combinedArgb);
        }
    }

    public void renderHitDistanceLines(BoxRenderer renderer, ReachProbe probe, int missArgb, int hitArgb) {
        renderHitDistanceLines(renderer, probe, missArgb, hitArgb, 0, states.size() - 1);
    }

    public void renderHitDistanceLines(BoxRenderer renderer, ReachProbe probe, int missArgb, int hitArgb, int from, int to) {
        int end = Math.min(to, states.size() - 1);
        for (int i = Math.max(0, from); i < end; i++) {
            renderHitDistanceLineAt(renderer, probe, i, focus.argbAt(i, missArgb), focus.argbAt(i, hitArgb));
        }
    }

    public void renderHitDistanceLineAt(BoxRenderer renderer, ReachProbe probe, int i, int missArgb, int hitArgb) {
        if (i < 0 || i + 1 >= states.size()) return;
        Vec3dCore p = positions.get(i);
        double eyeY = p.y + probe.eyeHeight(states.get(i).sneaking);
        double[] look = probe.lookDirection(states.get(i + 1).yaw, getPitch(i + 1));
        double dx = look[0];
        double dy = look[1];
        double dz = look[2];
        double reach = probe.blockReach();
        double hit = probe.hitDistance(p.x, eyeY, p.z, dx, dy, dz, reach);
        double len = hit >= 0 ? hit : reach;
        renderer.drawLine(p.x, eyeY, p.z,
                p.x + dx * len, eyeY + dy * len, p.z + dz * len,
                hit >= 0 ? hitArgb : missArgb);
    }

    private static void emitArrow(BoxRenderer renderer, double cx, double cy, double cz,
                                  double dx, double dy, double dz,
                                  double rx, double ry, double rz,
                                  double ux, double uy, double uz, int argb) {
        double h = ARROW_THICKNESS * 0.5;
        double tipX = cx + dx * ARROW_SHAFT_LEN, tipY = cy + dy * ARROW_SHAFT_LEN, tipZ = cz + dz * ARROW_SHAFT_LEN;
        double baseX = tipX - dx * ARROW_HEAD_LEN, baseY = tipY - dy * ARROW_HEAD_LEN, baseZ = tipZ - dz * ARROW_HEAD_LEN;
        double ox = ux * h, oy = uy * h, oz = uz * h;

        // Shaft: oriented thin box from box center to the base of the head.
        double p0x = cx - rx * h, p0y = cy - ry * h, p0z = cz - rz * h;
        double p1x = cx + rx * h, p1y = cy + ry * h, p1z = cz + rz * h;
        double p2x = baseX + rx * h, p2y = baseY + ry * h, p2z = baseZ + rz * h;
        double p3x = baseX - rx * h, p3y = baseY - ry * h, p3z = baseZ - rz * h;
        renderer.drawTriangle(p0x - ox, p0y - oy, p0z - oz, p1x - ox, p1y - oy, p1z - oz, p2x - ox, p2y - oy, p2z - oz, argb);
        renderer.drawTriangle(p0x - ox, p0y - oy, p0z - oz, p2x - ox, p2y - oy, p2z - oz, p3x - ox, p3y - oy, p3z - oz, argb);
        renderer.drawTriangle(p0x + ox, p0y + oy, p0z + oz, p2x + ox, p2y + oy, p2z + oz, p1x + ox, p1y + oy, p1z + oz, argb);
        renderer.drawTriangle(p0x + ox, p0y + oy, p0z + oz, p3x + ox, p3y + oy, p3z + oz, p2x + ox, p2y + oy, p2z + oz, argb);
        renderer.drawTriangle(p0x - ox, p0y - oy, p0z - oz, p1x + ox, p1y + oy, p1z + oz, p0x + ox, p0y + oy, p0z + oz, argb);
        renderer.drawTriangle(p0x - ox, p0y - oy, p0z - oz, p1x - ox, p1y - oy, p1z - oz, p1x + ox, p1y + oy, p1z + oz, argb);
        renderer.drawTriangle(p1x - ox, p1y - oy, p1z - oz, p2x + ox, p2y + oy, p2z + oz, p1x + ox, p1y + oy, p1z + oz, argb);
        renderer.drawTriangle(p1x - ox, p1y - oy, p1z - oz, p2x - ox, p2y - oy, p2z - oz, p2x + ox, p2y + oy, p2z + oz, argb);
        renderer.drawTriangle(p2x - ox, p2y - oy, p2z - oz, p3x + ox, p3y + oy, p3z + oz, p2x + ox, p2y + oy, p2z + oz, argb);
        renderer.drawTriangle(p2x - ox, p2y - oy, p2z - oz, p3x - ox, p3y - oy, p3z - oz, p3x + ox, p3y + oy, p3z + oz, argb);
        renderer.drawTriangle(p3x - ox, p3y - oy, p3z - oz, p0x + ox, p0y + oy, p0z + oz, p3x + ox, p3y + oy, p3z + oz, argb);
        renderer.drawTriangle(p3x - ox, p3y - oy, p3z - oz, p0x - ox, p0y - oy, p0z - oz, p0x + ox, p0y + oy, p0z + oz, argb);

        // Head: filled triangle, drawn as two coincident triangles for a slight Y extent so it reads from above/below.
        double c1x = baseX + rx * ARROW_HEAD_HALF_WIDTH, c1y = baseY + ry * ARROW_HEAD_HALF_WIDTH, c1z = baseZ + rz * ARROW_HEAD_HALF_WIDTH;
        double c2x = baseX - rx * ARROW_HEAD_HALF_WIDTH, c2y = baseY - ry * ARROW_HEAD_HALF_WIDTH, c2z = baseZ - rz * ARROW_HEAD_HALF_WIDTH;
        renderer.drawTriangle(tipX - ox, tipY - oy, tipZ - oz, c1x - ox, c1y - oy, c1z - oz, c2x - ox, c2y - oy, c2z - oz, argb);
        renderer.drawTriangle(tipX + ox, tipY + oy, tipZ + oz, c2x + ox, c2y + oy, c2z + oz, c1x + ox, c1y + oy, c1z + oz, argb);
        // Side walls so the head has thickness when viewed edge-on.
        renderer.drawTriangle(tipX - ox, tipY - oy, tipZ - oz, c1x + ox, c1y + oy, c1z + oz, tipX + ox, tipY + oy, tipZ + oz, argb);
        renderer.drawTriangle(tipX - ox, tipY - oy, tipZ - oz, c1x - ox, c1y - oy, c1z - oz, c1x + ox, c1y + oy, c1z + oz, argb);
        renderer.drawTriangle(tipX - ox, tipY - oy, tipZ - oz, tipX + ox, tipY + oy, tipZ + oz, c2x + ox, c2y + oy, c2z + oz, argb);
        renderer.drawTriangle(tipX - ox, tipY - oy, tipZ - oz, c2x + ox, c2y + oy, c2z + oz, c2x - ox, c2y - oy, c2z - oz, argb);
        renderer.drawTriangle(c1x - ox, c1y - oy, c1z - oz, c2x + ox, c2y + oy, c2z + oz, c1x + ox, c1y + oy, c1z + oz, argb);
        renderer.drawTriangle(c1x - ox, c1y - oy, c1z - oz, c2x - ox, c2y - oy, c2z - oz, c2x + ox, c2y + oy, c2z + oz, argb);
    }

    public void renderYawGizmo(BoxRenderer renderer, Vec3dCore center, double yawDegrees, double radius, int circleArgb, int directionArgb) {
        double yawRad = Math.toRadians(yawDegrees);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);

        double prevX = center.x + radius;
        double prevZ = center.z;
        for (int i = 1; i <= GIZMO_SEGMENTS; i++) {
            double a = (i / (double) GIZMO_SEGMENTS) * Math.PI * 2.0;
            double nx = center.x + Math.cos(a) * radius;
            double nz = center.z + Math.sin(a) * radius;
            renderer.drawLine(prevX, center.y, prevZ, nx, center.y, nz, circleArgb);
            prevX = nx;
            prevZ = nz;
        }

        double tipX = center.x + fx * radius;
        double tipZ = center.z + fz * radius;
        renderer.drawLine(center.x, center.y, center.z, tipX, center.y, tipZ, directionArgb);

        double headLen = radius * 0.25;
        double headHalfWidth = radius * 0.15;
        double baseX = tipX - fx * headLen;
        double baseZ = tipZ - fz * headLen;
        double perpX = -fz * headHalfWidth;
        double perpZ = fx * headHalfWidth;
        renderer.drawLine(tipX, center.y, tipZ, baseX + perpX, center.y, baseZ + perpZ, directionArgb);
        renderer.drawLine(tipX, center.y, tipZ, baseX - perpX, center.y, baseZ - perpZ, directionArgb);
    }

    public void renderPitchGizmo(BoxRenderer renderer, Vec3dCore center, double yawDegrees, double pitchDegrees, double radius, int circleArgb, int directionArgb) {
        double yawRad = Math.toRadians(yawDegrees);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);

        double prevX = center.x + fx * radius;
        double prevY = center.y;
        double prevZ = center.z + fz * radius;
        for (int i = 1; i <= GIZMO_SEGMENTS; i++) {
            double a = (i / (double) GIZMO_SEGMENTS) * Math.PI * 2.0;
            double along = Math.cos(a) * radius;
            double up = Math.sin(a) * radius;
            double nx = center.x + fx * along;
            double ny = center.y + up;
            double nz = center.z + fz * along;
            renderer.drawLine(prevX, prevY, prevZ, nx, ny, nz, circleArgb);
            prevX = nx;
            prevY = ny;
            prevZ = nz;
        }

        double pitchRad = Math.toRadians(pitchDegrees);
        double da = Math.cos(pitchRad);
        double db = -Math.sin(pitchRad);
        double tipX = center.x + fx * da * radius;
        double tipY = center.y + db * radius;
        double tipZ = center.z + fz * da * radius;
        renderer.drawLine(center.x, center.y, center.z, tipX, tipY, tipZ, directionArgb);

        double headLen = radius * 0.25;
        double headHalfWidth = radius * 0.15;
        double baseA = da * (radius - headLen);
        double baseB = db * (radius - headLen);
        double perpA = db * headHalfWidth;
        double perpB = -da * headHalfWidth;
        renderer.drawLine(tipX, tipY, tipZ,
                center.x + fx * (baseA + perpA), center.y + baseB + perpB, center.z + fz * (baseA + perpA), directionArgb);
        renderer.drawLine(tipX, tipY, tipZ,
                center.x + fx * (baseA - perpA), center.y + baseB - perpB, center.z + fz * (baseA - perpA), directionArgb);
    }

    /** Per-box subtick vertex offsets, mirroring renderPath's emission exactly; starts[n] is the total. */
    public int[] subtickVertexStarts() {
        int n = states.size();
        int[] starts = new int[n + 1];
        if (n < 2) return starts;
        int acc = 0;
        Vec3dCore prev = null;
        for (int i = 0; i < n; i++) {
            starts[i] = acc;
            List<Vec3dCore> path = states.get(i).subtickPath;
            if (path == null || path.isEmpty()) {
                Vec3dCore cur = positions.get(i);
                if (prev != null && !prev.equals(cur)) acc += 2;
                prev = cur;
            } else {
                for (Vec3dCore cur : path) {
                    if (prev != null && !prev.equals(cur)) acc += 2;
                    prev = cur;
                }
            }
        }
        starts[n] = acc;
        return starts;
    }

    public void renderPath(BoxRenderer renderer, int argb, int from, int to) {
        if (states.size() < 2) return;
        double half = boxSize * 0.5;
        Vec3dCore prev = from > 0 ? lastPathPoint(from - 1) : null;
        for (int i = from; i < to; i++) {
            List<Vec3dCore> path = states.get(i).subtickPath;
            List<Vec3dCore> points = (path == null || path.isEmpty()) ? Collections.singletonList(positions.get(i)) : path;
            for (Vec3dCore cur : points) {
                if (prev != null && !prev.equals(cur)) {
                    renderer.drawLine(
                            prev.x, prev.y + half, prev.z,
                            cur.x, cur.y + half, cur.z,
                            focus.argbOnTheWayTo(i, argb));
                }
                prev = cur;
            }
        }
    }

    private Vec3dCore lastPathPoint(int i) {
        List<Vec3dCore> path = states.get(i).subtickPath;
        return (path == null || path.isEmpty()) ? positions.get(i) : path.get(path.size() - 1);
    }

    public void renderPath(BoxRenderer renderer, int argb, double camX, double camY, double camZ, double maxDistanceSq) {
        if (states.size() < 2) return;
        double half = boxSize * 0.5;
        Vec3dCore prev = null;
        for (int i = 0; i < states.size(); i++) {
            if (!inRange(i, camX, camY, camZ, maxDistanceSq)) {
                prev = null;
                continue;
            }
            List<Vec3dCore> path = states.get(i).subtickPath;
            if (path == null || path.isEmpty()) {
                Vec3dCore cur = positions.get(i);
                if (prev != null && !prev.equals(cur)) {
                    renderer.drawLine(
                            prev.x, prev.y + half, prev.z,
                            cur.x, cur.y + half, cur.z,
                            focus.argbOnTheWayTo(i, argb));
                }
                prev = cur;
            } else {
                for (Vec3dCore cur : path) {
                    if (prev != null && !prev.equals(cur)) {
                        renderer.drawLine(
                                prev.x, prev.y + half, prev.z,
                                cur.x, cur.y + half, cur.z,
                                focus.argbOnTheWayTo(i, argb));
                    }
                    prev = cur;
                }
            }
        }
    }
}
