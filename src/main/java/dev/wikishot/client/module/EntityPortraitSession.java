package dev.wikishot.client.module;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.BossStatus;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;

import org.lwjgl.opengl.GL11;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OrthographicCameraFitter;
import dev.wikishot.client.render.WarmLighting;

/** Prepared, frozen entity portrait shared by preview and final export paths. */
public final class EntityPortraitSession implements RenderSubjectSession {

    public static final double DEFAULT_PADDING = 1.18D;
    private static final double VANILLA_DRAGON_PADDING = 1.02D;
    private static final float MODEL_FRONT_YAW = 180.0F;
    private static final float PARTIAL_TICKS = 0.0F;

    private final Minecraft minecraft;
    private final String subjectId;
    private final Entity entity;
    private final Render renderer;
    private final CompositeSubjectAdapter.Prepared composite;
    private final World constructionWorld;
    private final Set<Entity> constructionSpawnedEntities;
    private final Bounds3d bounds;
    private boolean closed;

    private EntityPortraitSession(Minecraft minecraft, String subjectId, Entity entity, Render renderer,
        CompositeSubjectAdapter.Prepared composite, World constructionWorld, Set<Entity> constructionSpawnedEntities) {
        this.minecraft = minecraft;
        this.subjectId = subjectId;
        this.entity = entity;
        this.renderer = renderer;
        this.composite = composite;
        this.constructionWorld = constructionWorld;
        this.constructionSpawnedEntities = constructionSpawnedEntities;
        this.bounds = boundsOf(entity, composite.declaredParts());
    }

    public static EntityPortraitSession open(Minecraft minecraft, String subjectId) throws Exception {
        if (minecraft == null || minecraft.theWorld == null) {
            throw new IllegalStateException("Enter a world before preparing an entity portrait");
        }
        Class<? extends Entity> entityClass = resolveEntityClass(subjectId);
        return open(minecraft, subjectId, entityClass);
    }

    public static EntityPortraitSession open(Minecraft minecraft, String subjectId, Class<? extends Entity> entityClass)
        throws Exception {
        return open(minecraft, subjectId, entityClass, CompositeSubjectAdapter.automatic());
    }

    /**
     * Opens a portrait with an optional module-owned multipart preparation hook. The generic default only uses
     * Entity/IEntityMultiPart and can intentionally reject a child layout which has not been initialized by its
     * native lifecycle.
     */
    public static EntityPortraitSession open(Minecraft minecraft, String subjectId, Class<? extends Entity> entityClass,
        CompositeSubjectAdapter compositeAdapter) throws Exception {
        return open(minecraft, subjectId, entityClass, compositeAdapter, null);
    }

    /**
     * Opens a portrait whose entity receives one deterministic module-owned initialization step. The variant is
     * applied to the freshly constructed entity before pose freezing, the renderer lookup and the first bounds
     * measurement, so framing and the native renderer already observe the final entity state.
     */
    static EntityPortraitSession openVariant(Minecraft minecraft, String subjectId, String baseEntityId,
        EntityInitializer initializer) throws Exception {
        if (initializer == null) throw new IllegalArgumentException("initializer cannot be null");
        if (minecraft == null || minecraft.theWorld == null) {
            throw new IllegalStateException("Enter a world before preparing an entity portrait");
        }
        return open(
            minecraft,
            subjectId,
            resolveEntityClass(baseEntityId),
            CompositeSubjectAdapter.automatic(),
            initializer);
    }

    private static EntityPortraitSession open(Minecraft minecraft, String subjectId,
        Class<? extends Entity> entityClass, CompositeSubjectAdapter compositeAdapter, EntityInitializer initializer)
        throws Exception {
        if (minecraft == null || minecraft.theWorld == null) {
            throw new IllegalStateException("Enter a world before preparing an entity portrait");
        }
        if (compositeAdapter == null) throw new IllegalArgumentException("compositeAdapter cannot be null");
        World world = minecraft.theWorld;
        Set<Entity> entitiesBeforeConstruction = snapshotWorldEntities(world);
        Set<Entity> constructionSpawnedEntities = newIdentityEntitySet();
        Entity entity = null;
        try {
            entity = createEntity(entityClass, world);
            collectNewWorldEntities(world, entitiesBeforeConstruction, constructionSpawnedEntities);
            if (entity == null)
                throw new IllegalStateException("Entity constructor returned null for " + entityClass.getName());
            if (initializer != null) initializer.initialize(entity);
            prepareEntity(entity);
            RenderManager renderManager = RenderManager.instance;
            Render renderer = renderManager.getEntityRenderObject(entity);
            if (renderer == null) throw new IllegalStateException("No renderer for " + entityClass.getName());
            if (renderManager.renderEngine == null) {
                throw new IllegalStateException("RenderManager has no TextureManager; enter a world before rendering");
            }
            CompositeSubjectAdapter.Prepared composite = compositeAdapter.prepare(entity, renderManager);
            collectNewWorldEntities(world, entitiesBeforeConstruction, constructionSpawnedEntities);
            if (!composite.layoutReady()) {
                throw new IllegalStateException(
                    "Multipart subject " + entityClass.getName() + " is not render-ready: " + composite.diagnostic());
            }
            // Some legacy multipart constructors spawn their children directly into the supplied client world.
            // The session retains the child objects, so remove only the identity-tracked additions immediately.
            cleanupConstructionEntities(world, constructionSpawnedEntities, subjectId);
            WikiShot.LOG.info(
                "Entity portrait session opened: subject={}, renderer={}, multipartDeclared={}, multipartRenderable={}, "
                    + "constructorSpawned={}",
                subjectId,
                renderer.getClass()
                    .getName(),
                composite.declaredParts()
                    .size(),
                composite.renderableParts()
                    .size(),
                constructionSpawnedEntities.size());
            return new EntityPortraitSession(
                minecraft,
                subjectId,
                entity,
                renderer,
                composite,
                world,
                constructionSpawnedEntities);
        } catch (Exception failure) {
            collectNewWorldEntities(world, entitiesBeforeConstruction, constructionSpawnedEntities);
            cleanupConstructionEntities(world, constructionSpawnedEntities, subjectId);
            throw failure;
        }
    }

    @Override
    public String subjectId() {
        return subjectId;
    }

    @Override
    public String rendererName() {
        return renderer.getClass()
            .getName();
    }

    public Class<?> rendererClass() {
        return renderer.getClass();
    }

    public Entity entity() {
        return entity;
    }

    public Bounds3d bounds() {
        return bounds;
    }

    @Override
    public CameraState resolveCamera(CameraInteractionState camera, int width, int height) {
        ensureOpen();
        if (camera.projection != CameraState.Projection.ORTHOGRAPHIC) {
            throw new IllegalArgumentException("Entity portrait preview currently supports orthographic cameras only");
        }
        float yaw = normalizeDegrees(MODEL_FRONT_YAW + composite.cameraYawOffset() + camera.azimuth);
        CameraState fitted = OrthographicCameraFitter
            .fit(bounds, width, height, yaw, camera.elevation, framingPadding(entity));
        return CameraState.orthographic(
            fitted.targetX + camera.targetOffsetX * bounds.sizeX(),
            fitted.targetY + camera.targetOffsetY * bounds.sizeY(),
            fitted.targetZ + camera.targetOffsetZ * bounds.sizeZ(),
            fitted.yaw,
            fitted.pitch,
            fitted.distance,
            fitted.orthographicHalfHeight * camera.orthographicScale,
            fitted.nearPlane,
            fitted.farPlane);
    }

    @Override
    public void render() {
        ensureOpen();
        EntityRenderGlobals globals = new EntityRenderGlobals();
        RenderManager renderManager = RenderManager.instance;
        EntityRenderContext context = new EntityRenderContext(renderManager, entity);
        boolean lightmapEnabled = false;
        boolean modelViewPushed = false;
        boolean scissorWasEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        WikiShot.LOG.debug(
            "Entity portrait renderer context: subject={}, entityClass={}, renderer={}, worldMatch={}, "
                + "forgePassBefore={}, viewerBefore=({},{},{}), scissorBefore={}, multipartRenderable={}",
            subjectId,
            entity.getClass()
                .getName(),
            renderer.getClass()
                .getName(),
            entity.worldObj == minecraft.theWorld,
            context.previousRenderPass,
            decimal(context.viewerPosX),
            decimal(context.viewerPosY),
            decimal(context.viewerPosZ),
            scissorWasEnabled,
            composite.renderableParts()
                .size());
        try {
            context.install();
            setupRenderState();
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            minecraft.entityRenderer.enableLightmap(0.0D);
            lightmapEnabled = true;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            modelViewPushed = true;

            // Keep the renderer's native doRender path, but provide the same globals that the world path
            // establishes. RenderManager.renderEntityStatic() is deliberately not used: it also renders
            // shadow/fire post-processing, which is a second, non-portrait draw into the transparent FBO.
            renderer.doRender(entity, 0.0D, 0.0D, 0.0D, 0.0F, PARTIAL_TICKS);
            for (CompositeSubjectAdapter.Part part : composite.renderableParts()) {
                renderPart(part);
            }
        } finally {
            if (modelViewPushed) {
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
            }
            if (scissorWasEnabled) GL11.glEnable(GL11.GL_SCISSOR_TEST);
            else GL11.glDisable(GL11.GL_SCISSOR_TEST);
            context.close();
            globals.close();
            if (lightmapEnabled) minecraft.entityRenderer.disableLightmap(0.0D);
        }
        WikiShot.LOG.debug(
            "Entity portrait renderer context restored: subject={}, forgePass={}, viewer=({},{},{}), scissor={}",
            subjectId,
            MinecraftForgeClient.getRenderPass(),
            decimal(renderManager.viewerPosX),
            decimal(renderManager.viewerPosY),
            decimal(renderManager.viewerPosZ),
            GL11.glIsEnabled(GL11.GL_SCISSOR_TEST));
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        cleanupConstructionEntities(constructionWorld, constructionSpawnedEntities, subjectId);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Entity portrait session is closed");
    }

    private static Class<? extends Entity> resolveEntityClass(String subjectId) {
        Object exact = EntityList.stringToClassMapping.get(subjectId);
        if (exact instanceof Class && Entity.class.isAssignableFrom((Class<?>) exact)) {
            return castEntityClass((Class<?>) exact);
        }
        for (Object rawEntry : EntityList.stringToClassMapping.entrySet()) {
            Map.Entry<?, ?> mapping = (Map.Entry<?, ?>) rawEntry;
            if (mapping.getKey() instanceof String && ((String) mapping.getKey()).equalsIgnoreCase(subjectId)
                && mapping.getValue() instanceof Class
                && Entity.class.isAssignableFrom((Class<?>) mapping.getValue())) {
                return castEntityClass((Class<?>) mapping.getValue());
            }
        }
        throw new IllegalArgumentException("Entity registry does not contain '" + subjectId + "'");
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Entity> castEntityClass(Class<?> entityClass) {
        return (Class<? extends Entity>) entityClass;
    }

    private static Entity createEntity(Class<? extends Entity> entityClass, World world) throws Exception {
        Constructor<? extends Entity> constructor = entityClass.getConstructor(World.class);
        return constructor.newInstance(world);
    }

    private static void prepareEntity(Entity entity) {
        entity.setPosition(0.0D, 0.0D, 0.0D);
        freezePartEntity(entity);
        float portraitYaw = entity instanceof EntityDragon ? 0.0F : 180.0F;
        entity.prevRotationYaw = entity.rotationYaw = portraitYaw;
        entity.prevRotationPitch = entity.rotationPitch = 0.0F;
        if (entity instanceof EntityLivingBase living) {
            living.prevRenderYawOffset = living.renderYawOffset = portraitYaw;
            living.prevRotationYawHead = living.rotationYawHead = portraitYaw;
            living.prevLimbSwingAmount = living.limbSwingAmount = living.limbSwing = 0.0F;
            living.hurtTime = living.deathTime = 0;
        }
        if (entity instanceof EntityDragon dragon) {
            prepareDragonPose(dragon);
        }
    }

    private static void prepareDragonPose(EntityDragon dragon) {
        dragon.prevAnimTime = dragon.animTime = 0.25F;
        dragon.ringBufferIndex = 0;
        for (double[] movementSample : dragon.ringBuffer) {
            movementSample[0] = movementSample[1] = movementSample[2] = 0.0D;
        }
    }

    /**
     * Freeze interpolation without moving a child away from its parent-relative native position.
     *
     * <p>
     * The body now lives in {@link EntityPoseFreeze}, unchanged apart from also freezing swing progress, so the
     * region module can reach the same routine without depending on this session.
     * </p>
     */
    public static void freezePartEntity(Entity entity) {
        EntityPoseFreeze.freeze(entity);
    }

    private static Bounds3d boundsOf(Entity entity, java.util.List<Entity> declaredParts) {
        BoundsAccumulator accumulator = new BoundsAccumulator(entity);
        for (Entity part : declaredParts) {
            accumulator.include(part);
        }
        return accumulator.toBounds();
    }

    private void renderPart(CompositeSubjectAdapter.Part part) {
        Entity child = part.entity();
        double offsetX = child.posX - entity.posX;
        double offsetY = child.posY - entity.posY;
        double offsetZ = child.posZ - entity.posZ;
        float childYaw = child.prevRotationYaw + (child.rotationYaw - child.prevRotationYaw) * PARTIAL_TICKS;
        WikiShot.LOG.debug(
            "Rendering multipart child: subject={}, childClass={}, renderer={}, offset=({},{},{})",
            subjectId,
            child.getClass()
                .getName(),
            part.renderer()
                .getClass()
                .getName(),
            decimal(offsetX),
            decimal(offsetY),
            decimal(offsetZ));
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            part.renderer()
                .doRender(child, offsetX, offsetY, offsetZ, childYaw, PARTIAL_TICKS);
        } finally {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
        }
    }

    private static Set<Entity> newIdentityEntitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
    }

    private static Set<Entity> snapshotWorldEntities(World world) {
        Set<Entity> snapshot = newIdentityEntitySet();
        for (Entity candidate : world.loadedEntityList) {
            if (candidate != null) snapshot.add(candidate);
        }
        return snapshot;
    }

    private static void collectNewWorldEntities(World world, Set<Entity> before, Set<Entity> spawned) {
        for (Entity candidate : world.loadedEntityList) {
            if (candidate != null && !before.contains(candidate)) spawned.add(candidate);
        }
    }

    private static void cleanupConstructionEntities(World world, Set<Entity> spawned, String subjectId) {
        if (world == null || spawned == null || spawned.isEmpty()) return;
        int removed = 0;
        for (Entity candidate : new ArrayList<>(spawned)) {
            if (!world.loadedEntityList.contains(candidate)) continue;
            try {
                world.removePlayerEntityDangerously(candidate);
                removed++;
            } catch (RuntimeException failure) {
                WikiShot.LOG.warn(
                    "Could not remove constructor-spawned entity: subject={}, entityClass={}, error={}",
                    subjectId,
                    candidate.getClass()
                        .getName(),
                    failure.toString());
            }
        }
        spawned.clear();
        WikiShot.LOG.info("Cleaned constructor-spawned portrait entities: subject={}, removed={}", subjectId, removed);
    }

    private static final class BoundsAccumulator {

        private final Entity origin;
        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double minZ = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;
        private double maxZ = Double.NEGATIVE_INFINITY;

        private BoundsAccumulator(Entity origin) {
            this.origin = origin;
            include(origin);
        }

        private void include(Entity candidate) {
            AxisAlignedBB box = candidate.boundingBox;
            if (box != null && box.maxX > box.minX && box.maxY > box.minY && box.maxZ > box.minZ) {
                include(
                    box.minX - origin.posX,
                    box.minY - origin.posY,
                    box.minZ - origin.posZ,
                    box.maxX - origin.posX,
                    box.maxY - origin.posY,
                    box.maxZ - origin.posZ);
                return;
            }
            double halfWidth = Math.max(0.25D, candidate.width * 0.5D);
            double offsetX = candidate.posX - origin.posX;
            double offsetY = candidate.posY - origin.posY;
            double offsetZ = candidate.posZ - origin.posZ;
            include(
                offsetX - halfWidth,
                offsetY,
                offsetZ - halfWidth,
                offsetX + halfWidth,
                offsetY + Math.max(0.5D, candidate.height),
                offsetZ + halfWidth);
        }

        private void include(double candidateMinX, double candidateMinY, double candidateMinZ, double candidateMaxX,
            double candidateMaxY, double candidateMaxZ) {
            minX = Math.min(minX, candidateMinX);
            minY = Math.min(minY, candidateMinY);
            minZ = Math.min(minZ, candidateMinZ);
            maxX = Math.max(maxX, candidateMaxX);
            maxY = Math.max(maxY, candidateMaxY);
            maxZ = Math.max(maxZ, candidateMaxZ);
        }

        private Bounds3d toBounds() {
            return new Bounds3d(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    private static double framingPadding(Entity entity) {
        // The vanilla dragon's very broad collision box makes an otherwise useful portrait look noticeably undersized.
        // Keep this narrow: modded dragon renderers have their own scale conventions and already validated correctly.
        return entity.getClass() == EntityDragon.class ? VANILLA_DRAGON_PADDING : DEFAULT_PADDING;
    }

    private static void setupRenderState() {
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.003921569F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_BACK);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper
            .glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.enableStandardItemLighting();
        WarmLighting.applyDefaultWhiteBalance();
    }

    private static float normalizeDegrees(float angle) {
        float normalized = angle % 360.0F;
        return normalized < 0.0F ? normalized + 360.0F : normalized;
    }

    private static String decimal(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    /**
     * RenderManager and Forge keep a small amount of Java-side state outside the GL state guard. A native
     * renderer can recurse through RenderManager for multipart children, so the temporary origin/world/pass must
     * be installed for the whole callback and restored even when a third-party renderer throws.
     */
    private static final class EntityRenderContext implements AutoCloseable {

        private final RenderManager renderManager;
        private final Entity entity;
        private final World entityWorld;
        private final net.minecraft.client.renderer.texture.TextureManager renderEngine;
        private final EntityLivingBase livingPlayer;
        private final Entity renderViewEntity;
        private final net.minecraft.client.settings.GameSettings options;
        private final double viewerPosX;
        private final double viewerPosY;
        private final double viewerPosZ;
        private final double previousRenderPosX;
        private final double previousRenderPosY;
        private final double previousRenderPosZ;
        private final float playerViewY;
        private final float playerViewX;
        private final boolean debugBoundingBox;
        private final int previousRenderPass;
        private boolean closed;

        private EntityRenderContext(RenderManager renderManager, Entity entity) {
            this.renderManager = renderManager;
            this.entity = entity;
            entityWorld = renderManager.worldObj;
            renderEngine = renderManager.renderEngine;
            livingPlayer = renderManager.livingPlayer;
            renderViewEntity = renderManager.field_147941_i;
            options = renderManager.options;
            viewerPosX = renderManager.viewerPosX;
            viewerPosY = renderManager.viewerPosY;
            viewerPosZ = renderManager.viewerPosZ;
            previousRenderPosX = RenderManager.renderPosX;
            previousRenderPosY = RenderManager.renderPosY;
            previousRenderPosZ = RenderManager.renderPosZ;
            playerViewY = renderManager.playerViewY;
            playerViewX = renderManager.playerViewX;
            debugBoundingBox = RenderManager.debugBoundingBox;
            previousRenderPass = MinecraftForgeClient.getRenderPass();
        }

        private void install() {
            renderManager.worldObj = entity.worldObj;
            // A synthetic portrait is at the origin. Recursive multipart renderers use these values for distance
            // checks and child renderer offsets; retaining the live-world viewer would make them view-dependent.
            renderManager.viewerPosX = 0.0D;
            renderManager.viewerPosY = 0.0D;
            renderManager.viewerPosZ = 0.0D;
            RenderManager.renderPosX = 0.0D;
            RenderManager.renderPosY = 0.0D;
            RenderManager.renderPosZ = 0.0D;
            // Keep the native renderer's standard facing context. The model itself receives the portrait yaw via
            // entity rotation; billboard/special render code must not inherit the player's current view.
            renderManager.playerViewY = 180.0F;
            renderManager.playerViewX = 0.0F;
            RenderManager.debugBoundingBox = false;
            ForgeHooksClient.setRenderPass(0);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            renderManager.worldObj = entityWorld;
            renderManager.renderEngine = renderEngine;
            renderManager.livingPlayer = livingPlayer;
            renderManager.field_147941_i = renderViewEntity;
            renderManager.options = options;
            renderManager.viewerPosX = viewerPosX;
            renderManager.viewerPosY = viewerPosY;
            renderManager.viewerPosZ = viewerPosZ;
            RenderManager.renderPosX = previousRenderPosX;
            RenderManager.renderPosY = previousRenderPosY;
            RenderManager.renderPosZ = previousRenderPosZ;
            renderManager.playerViewY = playerViewY;
            renderManager.playerViewX = playerViewX;
            RenderManager.debugBoundingBox = debugBoundingBox;
            ForgeHooksClient.setRenderPass(previousRenderPass);
        }
    }

    /**
     * Module-owned deterministic entity configuration hook. Implementations may only write reproducible state and
     * must never advance AI, world ticks or animation timelines.
     */
    interface EntityInitializer {

        void initialize(Entity entity) throws Exception;
    }

    private static final class EntityRenderGlobals implements AutoCloseable {

        private final float healthScale = BossStatus.healthScale;
        private final int statusBarTime = BossStatus.statusBarTime;
        private final String bossName = BossStatus.bossName;
        private final boolean hasColorModifier = BossStatus.hasColorModifier;

        @Override
        public void close() {
            BossStatus.healthScale = healthScale;
            BossStatus.statusBarTime = statusBarTime;
            BossStatus.bossName = bossName;
            BossStatus.hasColorModifier = hasColorModifier;
        }
    }
}
