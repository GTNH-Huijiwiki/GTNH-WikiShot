package dev.wikishot.client.module;

import java.nio.FloatBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.BossStatus;
import net.minecraft.world.World;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;

/**
 * The Java-side globals a native entity renderer reads, swapped for the region's and put back afterwards.
 *
 * <p>
 * {@code RenderManager} keeps a handful of mutable statics and instance fields that are not part of the OpenGL
 * state, so a GL guard alone does not cover them. A renderer may also recurse — a mount draws its rider, a
 * multipart creature draws its own children — so these have to be installed for the whole callback rather than
 * per draw, and restored even when a third-party renderer throws.
 * </p>
 *
 * <p>
 * This is deliberately <em>not</em> shared with {@link EntityPortraitSession}'s own context, although the field
 * list overlaps. A portrait puts one subject at the origin and forces the viewer there with it, because a
 * portrait has no world and no camera to speak of. A region has both: its entities sit at real model-space
 * coordinates and the camera is somewhere specific, so distance-based renderers and billboarded sprites have to
 * be told where that camera actually is. Sharing one context would mean one of the two lying about its viewer.
 * </p>
 *
 * <h2>Boss health bar</h2>
 *
 * <p>
 * {@code BossStatus} is four mutable statics that a renderer can write while drawing a boss, and the live HUD
 * reads them on the very next frame. The portrait module has guarded them since it started rendering arbitrary
 * entities; a region draws arbitrary entities too, so it needs the same guard or a captured wither would leave a
 * boss bar across the player's screen after the preview closed.
 * </p>
 *
 * <h2>Name tags</h2>
 *
 * <p>
 * Suppressed through the game's own switch. {@code RendererLivingEntity.func_110813_b} — the predicate every
 * vanilla and almost every modded living renderer consults before drawing a label — begins with
 * {@code Minecraft.isGuiEnabled()}, which is simply {@code !gameSettings.hideGUI}. Setting that flag for the
 * duration of the entity pass turns labels off the way pressing F1 does, rather than by intercepting a renderer.
 * Nothing else is drawn during the pass, so the flag reaches nothing but the entities.
 * </p>
 */
final class RegionEntityRenderContext implements AutoCloseable {

    private final RenderManager renderManager;
    private final Minecraft minecraft;
    private final World snapshotWorld;
    private final EntityLivingBase viewEntity;
    private final double viewerX;
    private final double viewerY;
    private final double viewerZ;
    private final float viewYaw;
    private final float viewPitch;

    private final World previousWorld;
    private final net.minecraft.client.renderer.texture.TextureManager previousRenderEngine;
    private final EntityLivingBase previousLivingPlayer;
    private final Entity previousRenderViewEntity;
    private final net.minecraft.client.settings.GameSettings previousOptions;
    private final double previousViewerX;
    private final double previousViewerY;
    private final double previousViewerZ;
    private final double previousRenderPosX;
    private final double previousRenderPosY;
    private final double previousRenderPosZ;
    private final float previousPlayerViewY;
    private final float previousPlayerViewX;
    private final boolean previousDebugBoundingBox;
    private final boolean previousHideGui;
    private final float previousBossHealthScale;
    private final int previousBossStatusBarTime;
    private final String previousBossName;
    private final boolean previousBossHasColorModifier;
    private final int previousRenderPass;
    private boolean closed;

    RegionEntityRenderContext(Minecraft minecraft, RenderManager renderManager, World snapshotWorld,
        EntityLivingBase viewEntity, double[] cameraModelSpace, FloatBuffer modelView) {
        this.minecraft = minecraft;
        this.renderManager = renderManager;
        this.snapshotWorld = snapshotWorld;
        this.viewEntity = viewEntity;
        this.viewerX = cameraModelSpace[0];
        this.viewerY = cameraModelSpace[1];
        this.viewerZ = cameraModelSpace[2];
        float[] angles = viewAngles(modelView);
        this.viewYaw = angles[0];
        this.viewPitch = angles[1];

        previousWorld = renderManager.worldObj;
        previousRenderEngine = renderManager.renderEngine;
        previousLivingPlayer = renderManager.livingPlayer;
        previousRenderViewEntity = renderManager.field_147941_i;
        previousOptions = renderManager.options;
        previousViewerX = renderManager.viewerPosX;
        previousViewerY = renderManager.viewerPosY;
        previousViewerZ = renderManager.viewerPosZ;
        previousRenderPosX = RenderManager.renderPosX;
        previousRenderPosY = RenderManager.renderPosY;
        previousRenderPosZ = RenderManager.renderPosZ;
        previousPlayerViewY = renderManager.playerViewY;
        previousPlayerViewX = renderManager.playerViewX;
        previousDebugBoundingBox = RenderManager.debugBoundingBox;
        previousHideGui = minecraft.gameSettings.hideGUI;
        previousBossHealthScale = BossStatus.healthScale;
        previousBossStatusBarTime = BossStatus.statusBarTime;
        previousBossName = BossStatus.bossName;
        previousBossHasColorModifier = BossStatus.hasColorModifier;
        previousRenderPass = MinecraftForgeClient.getRenderPass();
    }

    /**
     * @param pass the Forge render pass the following draws belong to. Stated here rather than at the call site
     *             because a renderer may read it back through {@code MinecraftForgeClient.getRenderPass()} to
     *             decide which half of a split model to emit, and because the previous value captured in the
     *             constructor is what {@link #close()} restores whichever pass installed it.
     */
    void install(int pass) {
        renderManager.worldObj = snapshotWorld;
        renderManager.renderEngine = minecraft.getTextureManager();
        renderManager.options = minecraft.gameSettings;
        // Kept as the live view entity on purpose. It is dereferenced by renderers for distance checks and by
        // Forge events, and substituting a snapshot entity would hand third-party code an object with no
        // inventory, no profile and a world it cannot tick.
        renderManager.livingPlayer = viewEntity;
        renderManager.field_147941_i = viewEntity;
        // The region draws in model space, so the render origin is zero and every entity is passed coordinates
        // already relative to the scene minimum — the same translation the block and TESR passes use.
        RenderManager.renderPosX = 0.0D;
        RenderManager.renderPosY = 0.0D;
        RenderManager.renderPosZ = 0.0D;
        // ...but the viewer is where the camera actually is, in that same model space. RenderItem and several
        // mob renderers billboard against these, so a stale live-world viewer would tilt dropped items away
        // from the preview camera.
        renderManager.viewerPosX = viewerX;
        renderManager.viewerPosY = viewerY;
        renderManager.viewerPosZ = viewerZ;
        renderManager.playerViewY = viewYaw;
        renderManager.playerViewX = viewPitch;
        RenderManager.debugBoundingBox = false;
        // The game's own "no HUD, no labels" switch; see the class comment.
        minecraft.gameSettings.hideGUI = true;
        ForgeHooksClient.setRenderPass(pass);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        renderManager.worldObj = previousWorld;
        renderManager.renderEngine = previousRenderEngine;
        renderManager.livingPlayer = previousLivingPlayer;
        renderManager.field_147941_i = previousRenderViewEntity;
        renderManager.options = previousOptions;
        renderManager.viewerPosX = previousViewerX;
        renderManager.viewerPosY = previousViewerY;
        renderManager.viewerPosZ = previousViewerZ;
        RenderManager.renderPosX = previousRenderPosX;
        RenderManager.renderPosY = previousRenderPosY;
        RenderManager.renderPosZ = previousRenderPosZ;
        renderManager.playerViewY = previousPlayerViewY;
        renderManager.playerViewX = previousPlayerViewX;
        RenderManager.debugBoundingBox = previousDebugBoundingBox;
        minecraft.gameSettings.hideGUI = previousHideGui;
        BossStatus.healthScale = previousBossHealthScale;
        BossStatus.statusBarTime = previousBossStatusBarTime;
        BossStatus.bossName = previousBossName;
        BossStatus.hasColorModifier = previousBossHasColorModifier;
        ForgeHooksClient.setRenderPass(previousRenderPass);
    }

    /**
     * Camera yaw and pitch in Minecraft's own convention, read off the modelview matrix already in effect.
     *
     * <p>
     * The region camera is an orthographic rig, not a player looking around, so there is no view entity to ask.
     * The matrix is the authority on where the camera ended up, and taking the angles from it is what keeps a
     * billboarded sprite square to the picture the user is actually looking at.
     * </p>
     *
     * <p>
     * For a view matrix the third column of the rotation part is the camera's backward axis in model space, so
     * forward is its negation. Yaw is measured from -Z and grows towards -X, which is the convention
     * {@code playerViewY} uses.
     * </p>
     */
    static float[] viewAngles(FloatBuffer modelView) {
        float backwardX = modelView.get(2);
        float backwardY = modelView.get(6);
        float backwardZ = modelView.get(10);
        double forwardX = -backwardX;
        double forwardY = -backwardY;
        double forwardZ = -backwardZ;
        double horizontal = Math.sqrt(forwardX * forwardX + forwardZ * forwardZ);
        float yaw = (float) Math.toDegrees(Math.atan2(-forwardX, forwardZ));
        float pitch = (float) Math.toDegrees(Math.atan2(-forwardY, horizontal));
        return new float[] { yaw, pitch };
    }
}
