package de.legoshi.parkourcalc.forge.render;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.BlockSelection;
import de.legoshi.parkourcalc.core.perf.Perf;
import de.legoshi.parkourcalc.core.ports.BoxRenderer;
import de.legoshi.parkourcalc.core.render.PathRenderPlan;
import de.legoshi.parkourcalc.core.render.ReachProbe;
import de.legoshi.parkourcalc.core.render.WorldMarks;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.SelectionManager;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.YawGizmoController;
import net.minecraft.client.Minecraft;
//? if >=1.12
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
//? if <1.12
//import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

import java.util.Set;
import java.util.function.Supplier;

/** Renders the cached path geometry during RenderWorldLastEvent; the yaw gizmo stays immediate. */
@SuppressWarnings("DuplicatedCode")
public final class ForgeWorldOverlayRenderer {

    private static final int MOMENTUM_OUTLINE = 0xFF36C957, MOMENTUM_FILL = 0x4036C957;
    private static final int LAND_OUTLINE = 0xFFE0463C, LAND_FILL = 0x40E0463C;
    private static final int COLLISION_OUTLINE = 0xFFB061F0, COLLISION_FILL = 0x40B061F0;
    private static final double SELECTION_GROW = 0.0025;

    private final BoxController boxController;
    private final Settings settings;
    private final SelectionManager selection;
    private final YawGizmoController yawGizmo;
    private final Supplier<AngleSolverState> angleSolver;
    private final WorldMarks marks;
    private final ForgeCachedBoxGeometry cached = new ForgeCachedBoxGeometry();

    public ForgeWorldOverlayRenderer(BoxController boxController, Settings settings, SelectionManager selection,
                                       YawGizmoController yawGizmo, Supplier<AngleSolverState> angleSolver,
                                       WorldMarks marks) {
        this.boxController = boxController;
        this.settings = settings;
        this.selection = selection;
        this.yawGizmo = yawGizmo;
        this.angleSolver = angleSolver;
        this.marks = marks;
    }

    public void close() {
        cached.close();
    }

    public void render(float partialTicks) {
        Entity view = Minecraft.getMinecraft().getRenderViewEntity();
        if (view == null) return;

        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;

        renderSelectionBlocks(camX, camY, camZ);

        if (boxController.isEmpty()) {
            cached.close();
            return;
        }

        long renderStart = Perf.now();
        boxController.setBoxSize(BoxStyle.tickBoxSize(settings));

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1.0F, -10.0F);
        //? if >=1.12 {
        GlStateManager.glLineWidth(BoxStyle.LINE_WIDTH);
        //?} else {
        /*GL11.glLineWidth(BoxStyle.LINE_WIDTH);
        *///?}

        PathRenderPlan plan = PathRenderPlan.build(boxController, settings, selection);
        double maxDistSq = BoxStyle.pathMaxDistanceSq(settings);
        cached.ensureBuilt(boxController, plan, settings, camX, camY, camZ, maxDistSq);

        GlStateManager.pushMatrix();
        GlStateManager.translate(cached.anchorX() - camX, cached.anchorY() - camY, cached.anchorZ() - camZ);
        cached.draw(camX, camY, camZ, maxDistSq);
        GlStateManager.popMatrix();

        int gizmoIdx = yawGizmo.getSelectedIndex();
        if (gizmoIdx >= 0) {
            Vec3dCore center = boxController.getCenter(gizmoIdx);
            boolean pitchMode = yawGizmo.isPitchMode();
            Float liveYaw = yawGizmo.getCurrentYawDegrees();
            double yawDeg = pitchMode ? yawGizmo.getPlaneYawDegrees()
                    : (liveYaw != null ? liveYaw : boxController.getYaw(gizmoIdx));
            if (center != null) {
                Tessellator tess = Tessellator.getInstance();
                //? if >=1.12 {
                BufferBuilder buf = tess.getBuffer();
                //?} else {
                /*WorldRenderer buf = tess.getWorldRenderer();
                *///?}
                buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                ForgeBoxRenderer linesRenderer = new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.LINES);
                double radius = BoxStyle.yawGizmoRadius(camX - center.x, camY - center.y, camZ - center.z);
                if (pitchMode) {
                    boxController.renderPitchGizmo(linesRenderer, center, yawDeg, yawGizmo.getGizmoPitchDegrees(), radius,
                            BoxStyle.yawGizmoCircleArgb(settings),
                            BoxStyle.yawGizmoDirectionArgb(settings));
                } else {
                    boxController.renderYawGizmo(linesRenderer, center, yawDeg, radius,
                            BoxStyle.yawGizmoCircleArgb(settings),
                            BoxStyle.yawGizmoDirectionArgb(settings));
                }
                tess.draw();
            }
        }

        if (marks.shown()) {
            Tessellator tess = Tessellator.getInstance();
            //? if >=1.12 {
            BufferBuilder buf = tess.getBuffer();
            //?} else {
            /*WorldRenderer buf = tess.getWorldRenderer();
            *///?}
            buf.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
            marks.render(new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.FACES));
            tess.draw();
        }

        if (marks.glows()) {
            Tessellator tess = Tessellator.getInstance();
            //? if >=1.12 {
            BufferBuilder buf = tess.getBuffer();
            //?} else {
            /*WorldRenderer buf = tess.getWorldRenderer();
            *///?}
            GlStateManager.depthMask(false);
            GlStateManager.disableAlpha();
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            buf.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
            marks.renderGlow(new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.FACES), camX, camY, camZ);
            tess.draw();
            GlStateManager.shadeModel(GL11.GL_FLAT);
            GlStateManager.enableAlpha();
            GlStateManager.depthMask(true);
        }

        if (settings.showHitDistanceLines && settings.hitDistanceSelectedOnly) {
            Set<Integer> selected = selection.getSelectedBoxes();
            if (!selected.isEmpty()) {
                Tessellator tess = Tessellator.getInstance();
                //? if >=1.12 {
                BufferBuilder buf = tess.getBuffer();
                //?} else {
                /*WorldRenderer buf = tess.getWorldRenderer();
                *///?}
                buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                ForgeBoxRenderer linesRenderer = new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.LINES);
                ReachProbe probe = PathRenderPlan.reachProbe();
                int miss = BoxStyle.hitDistanceMissArgb(settings);
                int hit = BoxStyle.hitDistanceHitArgb(settings);
                for (int i : selected) {
                    boxController.renderHitDistanceLineAt(linesRenderer, probe, i, miss, hit);
                }
                tess.draw();
            }
        }

        GlStateManager.doPolygonOffset(0.0F, 0.0F);
        GlStateManager.disablePolygonOffset();
        //? if >=1.12 {
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        GlStateManager.enableLighting();
        //?} else {
        /*GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        // Don't re-enable lighting: it's already off here, and forcing it on made the HUD hotbar draw lit,
        // which dropped its alpha and rendered see-through in F5.
        *///?}
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
        Perf.stop("worldOverlay", renderStart);
        Perf.addBoxes(boxController.size());
    }

    private void renderSelectionBlocks(double camX, double camY, double camZ) {
        if (!settings.experimentalBlockCapture) return;
        AngleSolverState st = angleSolver != null ? angleSolver.get() : null;
        if (st == null || !st.hasAnyBlocks()) return;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        Tessellator tess = Tessellator.getInstance();
        //? if >=1.12 {
        BufferBuilder buf = tess.getBuffer();
        //?} else {
        /*WorldRenderer buf = tess.getWorldRenderer();
        *///?}

        buf.begin(GL11.GL_TRIANGLES, DefaultVertexFormats.POSITION_COLOR);
        emitSelections(st, new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.FACES), true);
        tess.draw();

        //? if >=1.12 {
        GlStateManager.glLineWidth(BoxStyle.LINE_WIDTH);
        //?} else {
        /*GL11.glLineWidth(BoxStyle.LINE_WIDTH);
        *///?}
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        emitSelections(st, new ForgeBoxRenderer(buf, camX, camY, camZ, BoxRenderer.Mode.LINES), false);
        tess.draw();

        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        GlStateManager.enableTexture2D();
        //? if >=1.12 {
        GlStateManager.enableLighting();
        //?}
        GlStateManager.popMatrix();
    }

    private void emitSelections(AngleSolverState st, ForgeBoxRenderer r, boolean fill) {
        for (BlockSelection b : st.getMomentumBlocks()) drawBlock(r, b, fill ? MOMENTUM_FILL : MOMENTUM_OUTLINE);
        for (BlockSelection b : st.getCollisionBlocks()) drawBlock(r, b, fill ? COLLISION_FILL : COLLISION_OUTLINE);
        for (BlockSelection b : st.getLandBlocks()) drawBlock(r, b, fill ? LAND_FILL : LAND_OUTLINE);
    }

    private void drawBlock(ForgeBoxRenderer r, BlockSelection b, int argb) {
        for (AABB box : b.boxes) r.drawBox(grow(box), argb);
    }

    private static AABB grow(AABB b) {
        return new AABB(
                new Vec3dCore(b.min.x - SELECTION_GROW, b.min.y - SELECTION_GROW, b.min.z - SELECTION_GROW),
                new Vec3dCore(b.max.x + SELECTION_GROW, b.max.y + SELECTION_GROW, b.max.z + SELECTION_GROW));
    }
}
