package dev.wikishot.client.module;

import java.lang.reflect.Method;
import java.nio.FloatBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CaptureEnvironment;

/**
 * Aligns Thaumcraft's Aura Node billboard renderer ({@code TileNodeRenderer} / {@code UtilsFX.renderFacingStrip})
 * with WikiShot's offscreen orthographic camera.
 *
 * <p>
 * {@code TileNodeRenderer} bypasses the {@code (x, y, z)} offsets passed to {@code renderTileEntityAt}: it queries
 * {@code Minecraft.renderViewEntity}'s live world position, culls nodes farther than 64 blocks from the player, hides
 * full node aspects unless the player wears Goggles of Revealing ({@code IRevealer}), and builds billboard quads from
 * {@code ActiveRenderInfo.rotation*}. Without this bridge, a synthetic node at {@code (0, 64, 0)} is culled whenever
 * the live player stands elsewhere, or renders angled toward the live world's camera instead of the preview camera.
 * </p>
 *
 * <p>
 * Both {@code Minecraft.renderViewEntity} and {@code ActiveRenderInfo.rotation*} are restored unconditionally in
 * {@code finally}. {@code Minecraft.theWorld} is never touched.
 * </p>
 */
final class ThaumcraftNodeRenderHelper {

    private static final String TILE_NODE_CLASS = "thaumcraft.common.tiles.TileNode";
    private static final String TILE_JAR_NODE_CLASS = "thaumcraft.common.tiles.TileJarNode";
    private static final String RENDERER_CLASS = "thaumcraft.client.renderers.tile.TileNodeRenderer";
    private static final String INODE_CLASS = "thaumcraft.api.nodes.INode";
    private static final String ASPECT_LIST_CLASS = "thaumcraft.api.aspects.AspectList";
    private static final String NODE_TYPE_CLASS = "thaumcraft.api.nodes.NodeType";
    private static final String NODE_MODIFIER_CLASS = "thaumcraft.api.nodes.NodeModifier";
    private static final double NODE_VIEWER_DISTANCE = 1.5D;
    private static final double RECORDING_BILLBOARD_YAW = 135.0D;
    private static final double RECORDING_BILLBOARD_PITCH = 35.0D;

    private static volatile boolean resolved;
    private static volatile Class<?> tileNodeClass;
    private static volatile Class<?> tileJarNodeClass;
    private static volatile Method renderNodeMethod;
    private static volatile Method getAspectsMethod;
    private static volatile Method getNodeTypeMethod;
    private static volatile Method getNodeModifierMethod;
    private static boolean warnedFailure;

    private ThaumcraftNodeRenderHelper() {}

    static boolean isAuraNode(TileEntity tileEntity) {
        return tileEntity != null && ensureResolved() && tileNodeClass.isInstance(tileEntity);
    }

    static boolean isJarNode(TileEntity tileEntity) {
        return tileEntity != null && ensureResolved()
            && tileJarNodeClass != null
            && tileJarNodeClass.isInstance(tileEntity);
    }

    /**
     * Renders a bare {@code TileNode} through Thaumcraft's own {@code TileNodeRenderer.renderNode} with full aspect
     * visibility and billboard orientation matched to {@code modelView}.
     */
    static boolean renderAuraNode(Minecraft minecraft, World snapshotWorld, TileEntity tileEntity, BlockScene scene,
        FloatBuffer modelView) {
        if (!isAuraNode(tileEntity) || renderNodeMethod == null || modelView == null) return false;
        EntityLivingBase previousViewer = minecraft.renderViewEntity;
        float prevRotX = ActiveRenderInfo.rotationX;
        float prevRotZ = ActiveRenderInfo.rotationZ;
        float prevRotYZ = ActiveRenderInfo.rotationYZ;
        float prevRotXZ = ActiveRenderInfo.rotationXZ;
        float prevRotXY = ActiveRenderInfo.rotationXY;
        try {
            Object aspects = getAspectsMethod.invoke(tileEntity);
            if (aspects == null) return false;
            Object nodeType = getNodeTypeMethod.invoke(tileEntity);
            Object nodeModifier = getNodeModifierMethod.invoke(tileEntity);

            // Column-major OpenGL modelView rows: row 0 = camera right, row 1 = camera up, row 2 = toward camera.
            float rightX = modelView.get(0);
            float rightZ = modelView.get(8);
            float upX = modelView.get(1);
            float upY = modelView.get(5);
            float upZ = modelView.get(9);
            float eyeX = modelView.get(2);
            float eyeY = modelView.get(6);
            float eyeZ = modelView.get(10);

            double dummyX = tileEntity.xCoord + 0.5D + eyeX * NODE_VIEWER_DISTANCE;
            double dummyY = tileEntity.yCoord + 0.5D + eyeY * NODE_VIEWER_DISTANCE;
            double dummyZ = tileEntity.zCoord + 0.5D + eyeZ * NODE_VIEWER_DISTANCE;

            MultiblockPreviewPlayer dummy = createViewer(
                snapshotWorld,
                dummyX,
                dummyY,
                dummyZ,
                tileEntity.xCoord + 0.5D,
                tileEntity.yCoord + 0.5D,
                tileEntity.zCoord + 0.5D);
            minecraft.renderViewEntity = dummy;
            ActiveRenderInfo.rotationX = rightX;
            ActiveRenderInfo.rotationZ = rightZ;
            ActiveRenderInfo.rotationYZ = upX;
            ActiveRenderInfo.rotationXZ = upY;
            ActiveRenderInfo.rotationXY = upZ;

            GL11.glPushMatrix();
            try {
                // UtilsFX.renderFacingStrip translates by (-dummy) and emits quads around (tile + 0.5).
                // Translating here by (dummy - contentMin) places the node cleanly at (tile - contentMin + 0.5).
                GL11.glTranslated(
                    dummyX - scene.contentMinimumX(),
                    dummyY - scene.contentMinimumY(),
                    dummyZ - scene.contentMinimumZ());
                renderNodeMethod.invoke(
                    null,
                    dummy,
                    Double.valueOf(64.0D),
                    Boolean.TRUE,
                    Boolean.FALSE,
                    Float.valueOf(1.0F),
                    Integer.valueOf(tileEntity.xCoord),
                    Integer.valueOf(tileEntity.yCoord),
                    Integer.valueOf(tileEntity.zCoord),
                    Float.valueOf(0.0F),
                    aspects,
                    nodeType,
                    nodeModifier);
            } finally {
                GL11.glPopMatrix();
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!warnedFailure) {
                warnedFailure = true;
                WikiShot.LOG.warn("Thaumcraft Aura Node preview bridge failed; falling back to default TESR", failure);
            }
            return false;
        } finally {
            minecraft.renderViewEntity = previousViewer;
            ActiveRenderInfo.rotationX = prevRotX;
            ActiveRenderInfo.rotationZ = prevRotZ;
            ActiveRenderInfo.rotationYZ = prevRotYZ;
            ActiveRenderInfo.rotationXZ = prevRotXZ;
            ActiveRenderInfo.rotationXY = prevRotXY;
        }
    }

    /**
     * Wraps {@code TileJarRenderer} for a {@code TileJarNode} so the inner node billboard aligns with {@code modelView}
     * and stays centered inside the jar regardless of the live player's position.
     */
    static void renderJarNode(Minecraft minecraft, World snapshotWorld, TileEntityRendererDispatcher dispatcher,
        TileEntity tileEntity, BlockScene scene, FloatBuffer modelView) {
        if (modelView == null) {
            dispatcher.renderTileEntityAt(
                tileEntity,
                tileEntity.xCoord - scene.contentMinimumX(),
                tileEntity.yCoord - scene.contentMinimumY(),
                tileEntity.zCoord - scene.contentMinimumZ(),
                0.0F);
            return;
        }
        EntityLivingBase previousViewer = minecraft.renderViewEntity;
        float prevRotX = ActiveRenderInfo.rotationX;
        float prevRotZ = ActiveRenderInfo.rotationZ;
        float prevRotYZ = ActiveRenderInfo.rotationYZ;
        float prevRotXZ = ActiveRenderInfo.rotationXZ;
        float prevRotXY = ActiveRenderInfo.rotationXY;
        try {
            // Setting viewer at (contentMin) makes (-viewer + tile + 0.5) equal (tile - contentMin + 0.5), matching
            // the jar body translation passed to dispatcher.renderTileEntityAt.
            MultiblockPreviewPlayer dummy = createViewer(
                snapshotWorld,
                scene.contentMinimumX(),
                scene.contentMinimumY(),
                scene.contentMinimumZ(),
                tileEntity.xCoord + 0.5D,
                tileEntity.yCoord + 0.5D,
                tileEntity.zCoord + 0.5D);
            minecraft.renderViewEntity = dummy;
            ActiveRenderInfo.rotationX = modelView.get(0);
            ActiveRenderInfo.rotationZ = modelView.get(8);
            ActiveRenderInfo.rotationYZ = modelView.get(1);
            ActiveRenderInfo.rotationXZ = modelView.get(5);
            ActiveRenderInfo.rotationXY = modelView.get(9);
            dispatcher.renderTileEntityAt(
                tileEntity,
                tileEntity.xCoord - scene.contentMinimumX(),
                tileEntity.yCoord - scene.contentMinimumY(),
                tileEntity.zCoord - scene.contentMinimumZ(),
                0.0F);
        } finally {
            minecraft.renderViewEntity = previousViewer;
            ActiveRenderInfo.rotationX = prevRotX;
            ActiveRenderInfo.rotationZ = prevRotZ;
            ActiveRenderInfo.rotationYZ = prevRotYZ;
            ActiveRenderInfo.rotationXZ = prevRotXZ;
            ActiveRenderInfo.rotationXY = prevRotXY;
        }
    }

    /**
     * Stands the viewing entity at a node's own block position for a per-cell geometry recording.
     *
     * <p>
     * Such a recording asks each renderer to draw its block at the origin, treating the block's position as the
     * camera's. The node renderer subtracts the viewing entity's position instead, so the two only agree when the
     * viewer is exactly there. The billboard, which cannot follow a 3D viewer's camera, is turned towards the usual
     * isometric angle.
     * </p>
     */
    static CaptureEnvironment enterRecordingViewer(Minecraft minecraft, World snapshotWorld, TileEntity tileEntity) {
        EntityLivingBase previousViewer = minecraft.renderViewEntity;
        float prevRotX = ActiveRenderInfo.rotationX;
        float prevRotZ = ActiveRenderInfo.rotationZ;
        float prevRotYZ = ActiveRenderInfo.rotationYZ;
        float prevRotXZ = ActiveRenderInfo.rotationXZ;
        float prevRotXY = ActiveRenderInfo.rotationXY;
        minecraft.renderViewEntity = createViewer(
            snapshotWorld,
            tileEntity.xCoord,
            tileEntity.yCoord,
            tileEntity.zCoord,
            tileEntity.xCoord + 0.5D,
            tileEntity.yCoord + 0.5D,
            tileEntity.zCoord + 0.5D);
        // The same five values EntityRenderer derives from a viewer's yaw and pitch.
        double yaw = Math.toRadians(RECORDING_BILLBOARD_YAW);
        double pitch = Math.toRadians(RECORDING_BILLBOARD_PITCH);
        ActiveRenderInfo.rotationX = (float) Math.cos(yaw);
        ActiveRenderInfo.rotationZ = (float) Math.sin(yaw);
        ActiveRenderInfo.rotationYZ = (float) (-Math.sin(yaw) * Math.sin(pitch));
        ActiveRenderInfo.rotationXY = (float) (Math.cos(yaw) * Math.sin(pitch));
        ActiveRenderInfo.rotationXZ = (float) Math.cos(pitch);
        return () -> {
            minecraft.renderViewEntity = previousViewer;
            ActiveRenderInfo.rotationX = prevRotX;
            ActiveRenderInfo.rotationZ = prevRotZ;
            ActiveRenderInfo.rotationYZ = prevRotYZ;
            ActiveRenderInfo.rotationXZ = prevRotXZ;
            ActiveRenderInfo.rotationXY = prevRotXY;
        };
    }

    private static MultiblockPreviewPlayer createViewer(World snapshotWorld, double x, double y, double z,
        double targetX, double targetY, double targetZ) {
        MultiblockPreviewPlayer viewer = new MultiblockPreviewPlayer(snapshotWorld);
        viewer.posX = x;
        viewer.posY = y;
        viewer.posZ = z;
        viewer.prevPosX = x;
        viewer.prevPosY = y;
        viewer.prevPosZ = z;
        viewer.lastTickPosX = x;
        viewer.lastTickPosY = y;
        viewer.lastTickPosZ = z;
        double dx = targetX - x;
        double dy = targetY - y;
        double dz = targetZ - z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
        viewer.rotationYaw = yaw;
        viewer.prevRotationYaw = yaw;
        viewer.rotationYawHead = yaw;
        viewer.prevRotationYawHead = yaw;
        viewer.rotationPitch = pitch;
        viewer.prevRotationPitch = pitch;
        return viewer;
    }

    private static boolean ensureResolved() {
        if (resolved) return tileNodeClass != null;
        synchronized (ThaumcraftNodeRenderHelper.class) {
            if (!resolved) {
                try {
                    ClassLoader loader = ThaumcraftNodeRenderHelper.class.getClassLoader();
                    Class<?> nodeCls = Class.forName(TILE_NODE_CLASS, false, loader);
                    Class<?> jarNodeCls = Class.forName(TILE_JAR_NODE_CLASS, false, loader);
                    Class<?> rendererCls = Class.forName(RENDERER_CLASS, false, loader);
                    Class<?> iNodeCls = Class.forName(INODE_CLASS, false, loader);
                    Class<?> aspectListCls = Class.forName(ASPECT_LIST_CLASS, false, loader);
                    Class<?> nodeTypeCls = Class.forName(NODE_TYPE_CLASS, false, loader);
                    Class<?> nodeModifierCls = Class.forName(NODE_MODIFIER_CLASS, false, loader);
                    Method renderNode = rendererCls.getMethod(
                        "renderNode",
                        EntityLivingBase.class,
                        double.class,
                        boolean.class,
                        boolean.class,
                        float.class,
                        int.class,
                        int.class,
                        int.class,
                        float.class,
                        aspectListCls,
                        nodeTypeCls,
                        nodeModifierCls);
                    tileNodeClass = nodeCls;
                    tileJarNodeClass = jarNodeCls;
                    renderNodeMethod = renderNode;
                    getAspectsMethod = iNodeCls.getMethod("getAspects");
                    getNodeTypeMethod = iNodeCls.getMethod("getNodeType");
                    getNodeModifierMethod = iNodeCls.getMethod("getNodeModifier");
                } catch (ClassNotFoundException | NoSuchMethodException | RuntimeException | LinkageError ignored) {
                    tileNodeClass = null;
                    tileJarNodeClass = null;
                    renderNodeMethod = null;
                } finally {
                    resolved = true;
                }
            }
            return tileNodeClass != null;
        }
    }
}
