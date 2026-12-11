package dev.wikishot.client.module;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.shader.TesselatorVertexState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Facing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CaptureEnvironment;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.StructureCapture;
import dev.wikishot.client.render.Bounds3d;
import dev.wikishot.client.render.CameraState;
import dev.wikishot.client.render.OrthographicCameraFitter;
import dev.wikishot.client.render.RenderStateGuard;
import dev.wikishot.client.render.WarmLighting;
import dev.wikishot.selection.BlockPosition;

/**
 * Native RenderBlocks and isolated TESR session for one immutable {@link BlockScene}.
 *
 * <p>
 * The session is deliberately scene-agnostic. A cuboid imported from the live world and a scene a module
 * assembled from native blocks reach exactly the same face culling, translucent quad sorting, lighting profile
 * and per-TileEntity TESR isolation, because there is only one implementation of all of it.
 * </p>
 */
final class RegionRenderSession implements RenderSubjectSession {

    private static final double CAMERA_PADDING = 1.10D;
    private final Minecraft minecraft;
    private final BlockScene scene;
    private final RegionLightingProfile lighting;
    private final RegionLightmap lightmap;
    private final RegionBlockAccess blockAccess;
    private final RegionSnapshotWorld snapshotWorld;
    private final List<TileEntity> tileEntities;
    /** Rebuilt entities in draw order, roots before their mounts. Empty when the parameter is off. */
    private final List<Entity> entities;
    private final int entityRestoreFailures;
    /** What the one-shot snapshot state preparation did, for the debug drawer. Empty when nothing matched. */
    private final List<SnapshotStatePreparation.Report> preparationReports;
    private final Bounds3d bounds;
    private final Set<String> warnedEmptyRenderers = new HashSet<>();
    private final Set<String> tileEntityFailures = new LinkedHashSet<>();
    private final Set<String> entityFailures = new LinkedHashSet<>();
    private int lastOpaqueRendered;
    private int lastTranslucentRendered;
    private int lastTileEntitiesRendered;
    private int lastTileEntitiesEligible;
    /** Per pass, never summed: one entity may legitimately be drawn in both, and is not two entities. */
    private final int[] lastEntitiesEligible = new int[2];
    private final int[] lastEntitiesRendered = new int[2];
    private int lastEntityRenderFailures;
    private final RegionDrawOrder drawOrder = new RegionDrawOrder();
    private int lastTranslucentQuads;
    private int lastMultiQuadBlocks;
    private int lastMaxQuadsPerBlock;
    private int lastCulledInteriorFaces;
    private boolean warnedQuadSortUnavailable;
    /** Camera position expressed in region-local model space; the origin used to sort translucent quads. */
    private double[] cameraModelSpace = { 0.0D, 0.0D, 0.0D };
    private long lastRenderNanos;
    private PreviewBlockGeometry previewGeometry;
    private int previewAmbientOcclusion;
    private boolean previewAnaglyph;
    private boolean closed;

    RegionRenderSession(Minecraft minecraft, BlockScene scene, RegionLightingProfile lighting) {
        this(minecraft, scene, lighting, true);
    }

    /**
     * @param includeEntities whether the scene's captured entities are rebuilt and drawn. Off produces exactly
     *                        the blocks-and-TESRs scene this module produced before entities existed: nothing is
     *                        reconstructed, so nothing can change the picture.
     */
    RegionRenderSession(Minecraft minecraft, BlockScene scene, RegionLightingProfile lighting,
        boolean includeEntities) {
        if (minecraft == null || scene == null || lighting == null)
            throw new IllegalArgumentException("Minecraft, scene and lighting profile required");
        this.minecraft = minecraft;
        this.scene = scene;
        this.lighting = lighting;
        this.lightmap = new RegionLightmap(lighting);
        Map<BlockPosition, TileEntity> tileEntitiesByPosition = new LinkedHashMap<>();
        World sourceWorld = minecraft.theWorld;
        if (sourceWorld == null) throw new IllegalStateException("A client world is required to open a region session");
        this.snapshotWorld = new RegionSnapshotWorld(sourceWorld, scene, lighting, tileEntitiesByPosition);
        List<TileEntity> selectedTileEntities = new ArrayList<>();
        Set<BlockPosition> contentPositions = new LinkedHashSet<>();
        for (RegionTileEntitySnapshot tileSnapshot : scene.tileEntities()) {
            try {
                TileEntity tileEntity = tileSnapshot.createCopy();
                tileEntity.setWorldObj(snapshotWorld);
                tileEntitiesByPosition.put(tileSnapshot.position, tileEntity);
                if (tileSnapshot.selectedContent) {
                    selectedTileEntities.add(tileEntity);
                    contentPositions.add(tileSnapshot.position);
                }
            } catch (RuntimeException | LinkageError failure) {
                WikiShot.LOG.error(
                    "Region TileEntity restore failed: subject={}, stage=restore-tile-entity, id={}, pos={}",
                    subjectId(),
                    tileSnapshot.tileEntityId(),
                    tileSnapshot.position,
                    failure);
            }
        }
        this.tileEntities = Collections.unmodifiableList(selectedTileEntities);
        // Once, here, and never from render(): every tile is now built, has its world and coordinates, and is in
        // the map the snapshot world answers getTileEntity from, which is exactly the precondition a structure
        // rebuild needs. See SnapshotStatePreparation for why NBT alone is not enough for some mods.
        this.preparationReports = Collections.unmodifiableList(
            SnapshotStatePreparation.Registry.runAll(
                new SnapshotStatePreparation.Context(
                    snapshotWorld,
                    tileEntitiesByPosition,
                    contentPositions,
                    scene.sceneId())));
        for (SnapshotStatePreparation.Report report : preparationReports) {
            if (report.quiet()) continue;
            WikiShot.LOG.info("Snapshot state prepared: subject={}, {}", scene.sceneId(), report);
        }
        RegionEntityCapture.Restored restored = RegionEntityCapture
            .restoreAll(scene.entities(), snapshotWorld, includeEntities, scene.sceneId());
        this.entities = restored.entities;
        this.entityRestoreFailures = restored.failures;
        // The geometry view is the one object third-party block renderers are handed, and a renderer that keeps
        // state per world asks it which world it is. It is given the session's own snapshot world — the same
        // instance the TileEntities and the TESR dispatcher were given — because such tables compare world keys by
        // identity, and an equal-but-different world would be a silent miss.
        this.blockAccess = new RegionBlockAccess(scene, lighting, tileEntitiesByPosition, snapshotWorld);
        this.bounds = scene.renderBounds();
        WikiShot.LOG.info(
            "Block scene render session opened: subject={}, dimension={}, min=({},{},{}), max=({},{},{}), "
                + "lighting={}, nativeLightmap={}, skyLevel={}, blockLevel={}, fillLight={}, tileEntities={}, "
                + "bounds=({},{},{})-({},{},{}), detail={}",
            subjectId(),
            scene.dimensionId(),
            scene.contentMinimumX(),
            scene.contentMinimumY(),
            scene.contentMinimumZ(),
            scene.contentMaximumX(),
            scene.contentMaximumY(),
            scene.contentMaximumZ(),
            lighting.id,
            lighting.nativeLightmap,
            lighting.skyLevel,
            lighting.blockLevel,
            lighting.fillLight,
            selectedTileEntities.size(),
            decimal(bounds.minX),
            decimal(bounds.minY),
            decimal(bounds.minZ),
            decimal(bounds.maxX),
            decimal(bounds.maxY),
            decimal(bounds.maxZ),
            scene.debugLines());
        RegionRenderBlocks.logCeleritasHookState(subjectId());
    }

    @Override
    public String subjectId() {
        return scene.sceneId();
    }

    @Override
    public String rendererName() {
        // The actual class, so the debug drawer shows the Celeritas-neutralised subclass that really renders.
        return RegionRenderBlocks.class.getName();
    }

    @Override
    public List<String> debugLines() {
        List<String> lines = new ArrayList<>(scene.debugLines());
        lines.add(
            "Passes: opaque=" + lastOpaqueRendered
                + ", translucent="
                + lastTranslucentRendered
                + ", TESR="
                + lastTileEntitiesRendered
                + "/"
                + lastTileEntitiesEligible
                + ", renderMs="
                + millis(lastRenderNanos));
        if (!entities.isEmpty() || entityRestoreFailures > 0) {
            lines.add(
                "Entities: pass0=" + lastEntitiesRendered[0]
                    + "/"
                    + lastEntitiesEligible[0]
                    + ", pass1="
                    + lastEntitiesRendered[1]
                    + "/"
                    + lastEntitiesEligible[1]
                    + ", restoreFailures="
                    + entityRestoreFailures
                    + ", renderFailures="
                    + lastEntityRenderFailures);
        }
        lines.add(
            "Translucent: quads=" + lastTranslucentQuads
                + ", multiQuadBlocks="
                + lastMultiQuadBlocks
                + ", maxQuads/block="
                + lastMaxQuadsPerBlock
                + ", culledInteriorFaces="
                + lastCulledInteriorFaces);
        for (SnapshotStatePreparation.Report report : preparationReports) {
            if (report.quiet()) continue;
            lines.add("Compat " + report);
        }
        int shown = 0;
        for (String failure : tileEntityFailures) {
            if (shown++ >= 3) {
                lines.add("TESR failures: +" + (tileEntityFailures.size() - 3) + " more (see log)");
                break;
            }
            lines.add("TESR skipped: " + failure);
        }
        return Collections.unmodifiableList(lines);
    }

    @Override
    public StructureCapture structureCapture() {
        ensureOpen();
        // The same re-freeze every drawn frame gets, so a structure export sees the state a picture would.
        scene.prepareFrame(tileEntities);
        EffectCarrierClock.prepare(snapshotWorld, tileEntities);
        return new StructureCapture(
            snapshotWorld,
            scene.contentMinimumX(),
            scene.contentMinimumY(),
            scene.contentMinimumZ(),
            scene.contentMaximumX(),
            scene.contentMaximumY(),
            scene.contentMaximumZ(),
            this::enterCaptureEnvironment);
    }

    /**
     * What geometry recording needs that the world cannot give.
     *
     * <p>
     * An aura node's billboard is placed from the viewing entity rather than from the coordinates the renderer is
     * handed, so during a recording the viewer has to stand where that recording puts its origin. A scene holds one
     * node in every structure WikiShot builds; in an imported region with several, only the first can be right.
     * </p>
     */
    private CaptureEnvironment enterCaptureEnvironment() {
        for (TileEntity tileEntity : tileEntities) {
            if (ThaumcraftNodeRenderHelper.isAuraNode(tileEntity) || ThaumcraftNodeRenderHelper.isJarNode(tileEntity)) {
                return ThaumcraftNodeRenderHelper.enterRecordingViewer(minecraft, snapshotWorld, tileEntity);
            }
        }
        return () -> {};
    }

    @Override
    public CameraState resolveCamera(CameraInteractionState camera, int width, int height) {
        ensureOpen();
        if (camera.projection != CameraState.Projection.ORTHOGRAPHIC) {
            throw new IllegalArgumentException("Region preview currently supports orthographic cameras only");
        }
        CameraState fitted = OrthographicCameraFitter
            .fit(bounds, width, height, normalizeDegrees(camera.azimuth), camera.elevation, CAMERA_PADDING);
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
        render(null);
    }

    @Override
    public void renderPreview() {
        ensureOpen();
        int ao = lighting.forceSmoothAmbientOcclusion ? 2 : minecraft.gameSettings.ambientOcclusion;
        boolean anaglyph = EntityRenderer.anaglyphEnable;
        if (previewGeometry == null || previewAmbientOcclusion != ao || previewAnaglyph != anaglyph) {
            if (previewGeometry != null) previewGeometry.close();
            previewGeometry = new PreviewBlockGeometry(scene, blockAccess);
            previewAmbientOcclusion = ao;
            previewAnaglyph = anaglyph;
        }
        render(previewGeometry);
    }

    private void render(PreviewBlockGeometry preview) {
        ensureOpen();
        int previousRenderPass = MinecraftForgeClient.getRenderPass();
        int previousWorldRenderPass = ForgeHooksClient.getWorldRenderPass();
        int previousAmbientOcclusion = minecraft.gameSettings.ambientOcclusion;
        boolean lightmapEnabled = false;
        RenderBlocks renderer = new RegionRenderBlocks(blockAccess);
        long started = System.nanoTime();
        tileEntityFailures.clear();
        try {
            // Native effect renderers advance their own TileEntity while drawing it, so a synthetic scene
            // re-applies its frozen state here. A captured region does nothing.
            scene.prepareFrame(tileEntities);
            EffectCarrierClock.prepare(snapshotWorld, tileEntities);
            setupRenderState();
            if (lighting.forceSmoothAmbientOcclusion) minecraft.gameSettings.ambientOcclusion = 2;
            minecraft.entityRenderer.enableLightmap(0.0D);
            lightmapEnabled = true;
            lightmap.bindIfCustom();
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            // A DynamicTexture allocates/uploads on the currently active unit during its first bind. Rebind the
            // atlas afterwards so the first frame after changing profiles uses block textures, not the lightmap.
            minecraft.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            ForgeHooksClient.setWorldRendererRB(renderer);
            FloatBuffer modelView = captureModelView();
            cameraModelSpace = cameraPositionInModelSpace(modelView);
            List<TranslucentBlock> translucentBlocks = collectTranslucentBlocks(modelView, preview);
            List<TileEntityDepth> sortedTileEntities = sortTileEntities(modelView);
            lastTileEntitiesEligible = 0;
            lastTranslucentQuads = 0;
            lastMultiQuadBlocks = 0;
            lastMaxQuadsPerBlock = 0;
            lastEntityRenderFailures = 0;
            // The stage sequence is declared once, in RegionDrawOrder.Stage, and asserted as it runs. Entities
            // share the blocks' framebuffer, camera and lighting, and split across the two render passes at the
            // positions EntityRenderer.renderWorld puts them: pass 0 while depth writes are still on and before
            // any translucent colour is blended, pass 1 inside the translucent window.
            drawOrder.reset();
            drawOrder.begin(RegionDrawOrder.Stage.OPAQUE_BLOCKS);
            RegionForgeRenderPass.set(0);
            int opaqueRendered = preview == null ? renderOpaqueBlocks(renderer, null)
                : preview.renderOpaque((positions, access) -> {
                    renderer.blockAccess = access;
                    try {
                        return renderOpaqueBlocks(renderer, positions);
                    } finally {
                        renderer.blockAccess = blockAccess;
                    }
                });
            drawOrder.begin(RegionDrawOrder.Stage.TILE_ENTITIES_PASS_0);
            int tileEntitiesRendered = renderTileEntities(sortedTileEntities, modelView, 0);
            drawOrder.begin(RegionDrawOrder.Stage.ENTITIES_PASS_0);
            renderEntities(modelView, 0);
            drawOrder.begin(RegionDrawOrder.Stage.TRANSLUCENT_BLOCKS);
            int translucentRendered = renderTranslucentPass(renderer, translucentBlocks);
            drawOrder.begin(RegionDrawOrder.Stage.TILE_ENTITIES_PASS_1);
            tileEntitiesRendered += renderTileEntities(sortedTileEntities, modelView, 1);
            drawOrder.begin(RegionDrawOrder.Stage.ENTITIES_PASS_1);
            renderEntities(modelView, 1);
            drawOrder.begin(RegionDrawOrder.Stage.TRANSLUCENT_DEPTH_MASK);
            renderTranslucentDepthMask(renderer, translucentBlocks);
            lastOpaqueRendered = opaqueRendered;
            lastTranslucentRendered = translucentRendered;
            lastTileEntitiesRendered = tileEntitiesRendered;
            drawOrder.begin(RegionDrawOrder.Stage.FILL_LIGHT);
            applyFillLight(lighting.fillLight);
            lastRenderNanos = System.nanoTime() - started;
            if (WikiShot.LOG.isDebugEnabled()) {
                WikiShot.LOG.debug(
                    "Region render complete: subject={}, opaque={}, translucent={}, tileEntities={}, "
                        + "tileEntitySkipped={}, sceneTiles={}, lighting={}, skyLevel={}, blockLevel={}, fillLight={}, "
                        + "renderMs={}",
                    subjectId(),
                    opaqueRendered,
                    translucentRendered,
                    tileEntitiesRendered,
                    lastTileEntitiesEligible - tileEntitiesRendered,
                    tileEntities.size(),
                    lighting.id,
                    lighting.skyLevel,
                    lighting.blockLevel,
                    lighting.fillLight,
                    millis(lastRenderNanos));
                if (!entities.isEmpty() || entityRestoreFailures > 0) {
                    WikiShot.LOG.debug(
                        "Region entity render: subject={}, sceneEntities={}, restored={}, "
                            + "pass0Eligible={}, pass0Rendered={}, pass1Eligible={}, pass1Rendered={}, "
                            + "restoreFailures={}, renderFailures={}",
                        subjectId(),
                        scene.entities()
                            .size(),
                        entities.size(),
                        lastEntitiesEligible[0],
                        lastEntitiesRendered[0],
                        lastEntitiesEligible[1],
                        lastEntitiesRendered[1],
                        entityRestoreFailures,
                        lastEntityRenderFailures);
                }
                WikiShot.LOG.debug(
                    "Region translucent detail: subject={}, blocks={}, quads={}, multiQuadBlocks={}, "
                        + "maxQuadsPerBlock={}, culledInteriorFaces={}, cameraModelSpace=({},{},{})",
                    subjectId(),
                    translucentBlocks.size(),
                    lastTranslucentQuads,
                    lastMultiQuadBlocks,
                    lastMaxQuadsPerBlock,
                    lastCulledInteriorFaces,
                    decimal(cameraModelSpace[0]),
                    decimal(cameraModelSpace[1]),
                    decimal(cameraModelSpace[2]));
            }
        } finally {
            minecraft.gameSettings.ambientOcclusion = previousAmbientOcclusion;
            renderer.renderAllFaces = false;
            ForgeHooksClient.setWorldRendererRB(null);
            RegionForgeRenderPass.restore(previousRenderPass, previousWorldRenderPass);
            if (lightmapEnabled) minecraft.entityRenderer.disableLightmap(0.0D);
        }
    }

    @Override
    public void close() {
        closed = true;
        if (previewGeometry != null) previewGeometry.close();
        warnedEmptyRenderers.clear();
        tileEntityFailures.clear();
        entityFailures.clear();
        // The scene may have registered something outside itself, against the world this session owns — a native
        // renderer's per-world table, for instance. It is told before the session lets go of that world. The hook
        // defaults to nothing, so a scene that only holds data is unaffected, and a scene that fails to release
        // something costs a log line rather than a session that cannot be shut.
        try {
            scene.closeScene();
        } catch (RuntimeException | LinkageError failure) {
            WikiShot.LOG.error(
                "Block scene cleanup failed: subject={}, stage=close-scene, scene={}",
                subjectId(),
                scene.getClass()
                    .getName(),
                failure);
        }
        lightmap.close();
    }

    /**
     * Renders one Forge pass.
     *
     * <p>
     * {@code renderer.renderAllFaces} is deliberately never forced on. Cut faces are produced by
     * {@link RegionBlockAccess} reporting air outside the selection, which every {@code shouldSideBeRendered}
     * implementation resolves per face; forcing all faces instead would also emit the faces a block shares with
     * an identical neighbour. The {@code finally} reset stays because third-party render types toggle the flag
     * themselves.
     * </p>
     */
    private int renderOpaqueBlocks(RenderBlocks renderer, List<BlockPosition> positions) {
        Tessellator tessellator = Tessellator.instance;
        boolean drawing = false;
        Throwable renderFailure = null;
        int rendered = 0;
        try {
            tessellator.startDrawingQuads();
            drawing = true;
            tessellator.setTranslation(-scene.contentMinimumX(), -scene.contentMinimumY(), -scene.contentMinimumZ());
            if (positions != null) {
                for (BlockPosition p : positions) {
                    if (renderOpaqueBlock(renderer, p.x, p.y, p.z)) rendered++;
                }
            } else {
                for (int y = scene.contentMinimumY(); y <= scene.contentMaximumY(); y++) {
                    for (int z = scene.contentMinimumZ(); z <= scene.contentMaximumZ(); z++) {
                        for (int x = scene.contentMinimumX(); x <= scene.contentMaximumX(); x++) {
                            if (renderOpaqueBlock(renderer, x, y, z)) rendered++;
                        }
                    }
                }
            }
            tessellator.draw();
            drawing = false;
            return rendered;
        } catch (RuntimeException | LinkageError failure) {
            renderFailure = failure;
            throw failure;
        } finally {
            renderer.renderAllFaces = false;
            tessellator.setTranslation(0.0D, 0.0D, 0.0D);
            if (drawing) {
                try {
                    tessellator.draw();
                } catch (RuntimeException cleanupFailure) {
                    if (renderFailure == null) throw cleanupFailure;
                    WikiShot.LOG
                        .error("Region Tessellator cleanup failed after a block renderer exception", cleanupFailure);
                }
            }
        }
    }

    private boolean renderOpaqueBlock(RenderBlocks renderer, int x, int y, int z) {
        Block block = blockAccess.getBlock(x, y, z);
        try {
            if (block == null || block.getMaterial() == Material.air
                || blockAccess.isAirBlock(x, y, z)
                || !block.canRenderInPass(0)) return false;
            if (renderer.renderBlockByRenderType(block, x, y, z)) return true;
            warnEmptyRenderer(block, blockAccess.getBlockMetadata(x, y, z), x, y, z, 0);
            return false;
        } catch (RuntimeException | LinkageError failure) {
            logBlockFailure(block, blockAccess.getBlockMetadata(x, y, z), x, y, z, 0, failure);
            throw failure;
        }
    }

    private static FloatBuffer captureModelView() {
        FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelView);
        return modelView;
    }

    /**
     * Recovers the camera position in the space the geometry is submitted in.
     *
     * <p>
     * {@code OffscreenRenderer.applyCamera} builds the model-view from translate/rotate/translate only, so its
     * upper-left 3x3 is a pure rotation and the camera position is {@code -R^T * t}. Column-major element
     * {@code (row r, column c)} is {@code m[c * 4 + r]}.
     * </p>
     */
    private static double[] cameraPositionInModelSpace(FloatBuffer m) {
        float tx = m.get(12);
        float ty = m.get(13);
        float tz = m.get(14);
        return new double[] { -(m.get(0) * tx + m.get(1) * ty + m.get(2) * tz),
            -(m.get(4) * tx + m.get(5) * ty + m.get(6) * tz), -(m.get(8) * tx + m.get(9) * ty + m.get(10) * tz) };
    }

    /**
     * Re-orders the quads a single translucent block just wrote into the Tessellator, back to front.
     *
     * <p>
     * This is the fix for the water artifacts. A block renderer emits its faces in a fixed, camera-independent
     * order — {@code renderBlockLiquid} always writes the top surface (two opposite-winding quads), then the
     * bottom, then the four sides — and the translucent pass runs with depth writes disabled, so whatever is
     * submitted last composites over everything submitted earlier. Sorting whole blocks cannot help, because the
     * conflicting faces belong to the <em>same</em> block.
     * </p>
     *
     * <p>
     * {@code Tessellator.getVertexState(x, y, z)} is vanilla's own translucency sorter (the one
     * {@code WorldRenderer} uses for the sorted chunk pass). It groups the raw buffer into 32-int strides — one
     * quad each — orders them by squared distance from the supplied point with {@code QuadComparator}
     * (farthest first), and copies the result back into the Tessellator's buffer, so the following
     * {@code draw()} emits the sorted order. Because it moves whole strides it carries position, UV, colour,
     * normal and brightness untouched, which is what makes it safe for third-party renderers rather than only
     * for vanilla water vertices.
     * </p>
     *
     * <p>
     * The eye is passed in pre-translation coordinates: {@code addVertex} bakes {@code x + xOffset} into the
     * buffer and {@code getVertexState} adds the same offset to the comparator origin.
     * </p>
     */
    private void sortTranslucentQuadsBackToFront(Tessellator tessellator) {
        try {
            TesselatorVertexState state = tessellator.getVertexState(
                (float) (cameraModelSpace[0] + scene.contentMinimumX()),
                (float) (cameraModelSpace[1] + scene.contentMinimumY()),
                (float) (cameraModelSpace[2] + scene.contentMinimumZ()));
            int quads = state.getVertexCount() / 4;
            lastTranslucentQuads += quads;
            if (quads > 1) lastMultiQuadBlocks++;
            if (quads > lastMaxQuadsPerBlock) lastMaxQuadsPerBlock = quads;
        } catch (RuntimeException | LinkageError failure) {
            // Degrade to the renderer's native submission order rather than dropping the block. Logged once so a
            // Tessellator replacement cannot spam the log every frame.
            if (!warnedQuadSortUnavailable) {
                warnedQuadSortUnavailable = true;
                WikiShot.LOG.warn(
                    "Region translucent quad sorting unavailable, falling back to submission order: subject={}, "
                        + "tessellator={}",
                    subjectId(),
                    tessellator.getClass()
                        .getName(),
                    failure);
            }
        }
    }

    private List<TranslucentBlock> collectTranslucentBlocks(FloatBuffer modelView, PreviewBlockGeometry preview) {
        List<TranslucentBlock> blocks = new ArrayList<>();
        lastCulledInteriorFaces = 0;
        RegionForgeRenderPass.set(1);
        if (preview != null) {
            for (BlockPosition p : preview.passOneCandidates) {
                addTranslucentBlock(blocks, modelView, p.x, p.y, p.z);
            }
        } else {
            for (int y = scene.contentMinimumY(); y <= scene.contentMaximumY(); y++) {
                for (int z = scene.contentMinimumZ(); z <= scene.contentMaximumZ(); z++) {
                    for (int x = scene.contentMinimumX(); x <= scene.contentMaximumX(); x++) {
                        addTranslucentBlock(blocks, modelView, x, y, z);
                    }
                }
            }
        }
        Collections.sort(blocks, TranslucentBlock.BACK_TO_FRONT);
        return blocks;
    }

    private void addTranslucentBlock(List<TranslucentBlock> blocks, FloatBuffer modelView, int x, int y, int z) {
        Block block = blockAccess.getBlock(x, y, z);
        if (block == null || block.getMaterial() == Material.air
            || blockAccess.isAirBlock(x, y, z)
            || !block.canRenderInPass(1)) return;
        double localX = x - scene.contentMinimumX() + 0.5D;
        double localY = y - scene.contentMinimumY() + 0.5D;
        double localZ = z - scene.contentMinimumZ() + 0.5D;
        double eyeZ = modelView.get(2) * localX + modelView.get(6) * localY
            + modelView.get(10) * localZ
            + modelView.get(14);
        blocks.add(new TranslucentBlock(x, y, z, eyeZ));
        lastCulledInteriorFaces += countCulledInteriorFaces(block, x, y, z);
    }

    /**
     * Counts the faces the native visibility rule removes between this block and a neighbour that is also inside
     * the selection.
     *
     * <p>
     * Purely diagnostic, and deliberately generic: it asks the block itself through
     * {@code shouldSideBeRendered}, the same predicate {@code RenderBlocks} uses. A healthy continuous liquid or
     * glass body reports a large count here; a count of zero next to a large translucent block count would mean
     * interior faces are still being emitted.
     * </p>
     */
    private int countCulledInteriorFaces(Block block, int x, int y, int z) {
        int culled = 0;
        for (int side = 0; side < 6; side++) {
            int nx = x + Facing.offsetsXForSide[side];
            int ny = y + Facing.offsetsYForSide[side];
            int nz = z + Facing.offsetsZForSide[side];
            if (!scene.containsContent(nx, ny, nz)) continue;
            try {
                if (!block.shouldSideBeRendered(blockAccess, nx, ny, nz, side)) culled++;
            } catch (RuntimeException | LinkageError ignored) {
                // A third-party visibility rule that throws is the renderer's problem, not the diagnostic's.
                return culled;
            }
        }
        return culled;
    }

    private int renderTranslucentPass(RenderBlocks renderer, List<TranslucentBlock> blocks) {
        RegionForgeRenderPass.set(1);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper
            .glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(false);
        int rendered = 0;
        try {
            for (TranslucentBlock entry : blocks) {
                if (renderSingleTranslucentBlock(renderer, entry, "render-block", true)) rendered++;
            }
            return rendered;
        } finally {
            renderer.renderAllFaces = false;
            GL11.glDepthMask(true);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /**
     * Single entry point for both translucent sub-passes. The colour pass and the depth-mask pass call this with
     * the same renderer, the same block access and the same (unforced) face rules, so the mask can never cover a
     * face the colour pass did not draw, and can never reintroduce an interior face.
     *
     * <p>
     * Only {@code sortQuads} differs between the two. The depth-mask pass writes depth with colour fully masked
     * and {@code GL_LEQUAL}, so the resulting depth buffer is the per-pixel minimum regardless of submission
     * order; sorting it would change nothing and only cost an extra sort per block. Face selection — the part
     * that has to stay identical — is unaffected either way.
     * </p>
     */
    private boolean renderSingleTranslucentBlock(RenderBlocks renderer, TranslucentBlock entry, String stage,
        boolean sortQuads) {
        Tessellator tessellator = Tessellator.instance;
        Block block = blockAccess.getBlock(entry.x, entry.y, entry.z);
        int metadata = blockAccess.getBlockMetadata(entry.x, entry.y, entry.z);
        boolean drawing = false;
        try {
            // Re-state the pass immediately before handing the block to its renderer, the way
            // WorldRenderer.updateRenderer does (WorldRenderer.java:204 then :208). Block.canRenderInPass is a
            // public hook and a renderer is free to record which pass it was last offered in; pass 0 above
            // already calls it, so by the time this sub-pass runs that recorded value sits at 0. A renderer that
            // gates its own geometry on the recorded pass — as Thaumcraft's BlockCosmeticOpaqueRenderer does for
            // warded glass — then emits nothing at all. Re-stating it is a no-op for every block that ignores the
            // hook, and it is the same predicate collection already answered yes to, so the block set is
            // unchanged.
            if (!block.canRenderInPass(1)) return false;
            tessellator.startDrawingQuads();
            drawing = true;
            tessellator.setTranslation(-scene.contentMinimumX(), -scene.contentMinimumY(), -scene.contentMinimumZ());
            boolean rendered = renderer.renderBlockByRenderType(block, entry.x, entry.y, entry.z);
            // Only sort when the renderer reported geometry: getVertexState builds a PriorityQueue sized by the
            // buffer length and rejects an empty buffer.
            if (rendered && sortQuads) sortTranslucentQuadsBackToFront(tessellator);
            tessellator.draw();
            drawing = false;
            if (!rendered) warnEmptyRenderer(block, metadata, entry.x, entry.y, entry.z, 1);
            return rendered;
        } catch (RuntimeException | LinkageError failure) {
            logBlockFailure(block, metadata, entry.x, entry.y, entry.z, 1, stage, failure);
            return false;
        } finally {
            renderer.renderAllFaces = false;
            tessellator.setTranslation(0.0D, 0.0D, 0.0D);
            if (drawing) {
                try {
                    tessellator.draw();
                } catch (RuntimeException cleanupFailure) {
                    WikiShot.LOG.error(
                        "Region translucent Tessellator cleanup failed: subject={}, stage={}",
                        subjectId(),
                        stage,
                        cleanupFailure);
                }
            }
        }
    }

    private void renderTranslucentDepthMask(RenderBlocks renderer, List<TranslucentBlock> blocks) {
        if (lighting.fillLight <= 0.0F || blocks.isEmpty()) return;
        RegionForgeRenderPass.set(1);
        GL11.glColorMask(false, false, false, false);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        GL11.glDisable(GL11.GL_BLEND);
        try {
            for (TranslucentBlock entry : blocks) {
                renderSingleTranslucentBlock(renderer, entry, "render-translucent-depth-mask", false);
            }
        } finally {
            renderer.renderAllFaces = false;
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private List<TileEntityDepth> sortTileEntities(FloatBuffer modelView) {
        if (tileEntities.isEmpty()) return Collections.emptyList();
        List<TileEntityDepth> sorted = new ArrayList<>();
        for (TileEntity tileEntity : tileEntities) {
            double localX = tileEntity.xCoord - scene.contentMinimumX() + 0.5D;
            double localY = tileEntity.yCoord - scene.contentMinimumY() + 0.5D;
            double localZ = tileEntity.zCoord - scene.contentMinimumZ() + 0.5D;
            double eyeZ = modelView.get(2) * localX + modelView.get(6) * localY
                + modelView.get(10) * localZ
                + modelView.get(14);
            sorted.add(new TileEntityDepth(tileEntity, eyeZ));
        }
        Collections.sort(sorted, TileEntityDepth.BACK_TO_FRONT);
        return sorted;
    }

    private int renderTileEntities(List<TileEntityDepth> sorted, FloatBuffer modelView, int pass) {
        if (sorted.isEmpty()) return 0;
        RegionForgeRenderPass.set(pass);
        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        World liveWorld = minecraft.theWorld;
        EntityLivingBase viewEntity = minecraft.renderViewEntity;
        if (viewEntity == null) viewEntity = minecraft.thePlayer;
        if (viewEntity == null) {
            WikiShot.LOG.warn("Region TESRs skipped: subject={}, reason=no render-view entity", subjectId());
            return 0;
        }

        int rendered = 0;
        try (OffscreenViewPoint viewPoint = new OffscreenViewPoint(modelView)) {
            dispatcher.cacheActiveRenderInfo(
                snapshotWorld,
                minecraft.getTextureManager(),
                minecraft.fontRenderer,
                viewEntity,
                0.0F);
            for (TileEntityDepth entry : sorted) {
                TileEntity tileEntity = entry.tileEntity;
                try (RenderStateGuard ignored = new RenderStateGuard()) {
                    if (!dispatcher.hasSpecialRenderer(tileEntity) || !tileEntity.shouldRenderInPass(pass)) continue;
                    lastTileEntitiesEligible++;
                    setupRenderState();
                    if (pass == 1) {
                        GL11.glEnable(GL11.GL_BLEND);
                        OpenGlHelper.glBlendFunc(
                            GL11.GL_SRC_ALPHA,
                            GL11.GL_ONE_MINUS_SRC_ALPHA,
                            GL11.GL_ONE,
                            GL11.GL_ONE_MINUS_SRC_ALPHA);
                        GL11.glDepthMask(false);
                    }
                    RenderHelper.enableStandardItemLighting();
                    WarmLighting.applyDefaultWhiteBalance();
                    minecraft.entityRenderer.enableLightmap(0.0D);
                    lightmap.bindIfCustom();
                    int packed = blockAccess
                        .getLightBrightnessForSkyBlocks(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord, 0);
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, packed & 65535, packed >>> 16);
                    if (ThaumcraftNodeRenderHelper.isAuraNode(tileEntity) && ThaumcraftNodeRenderHelper
                        .renderAuraNode(minecraft, snapshotWorld, tileEntity, scene, modelView)) {
                        rendered++;
                        continue;
                    }
                    if (ThaumcraftNodeRenderHelper.isJarNode(tileEntity)) {
                        ThaumcraftNodeRenderHelper
                            .renderJarNode(minecraft, snapshotWorld, dispatcher, tileEntity, scene, modelView);
                        rendered++;
                        continue;
                    }
                    viewPoint.lookAt(
                        tileEntity.xCoord - scene.contentMinimumX() + 0.5D,
                        tileEntity.yCoord - scene.contentMinimumY() + 0.5D,
                        tileEntity.zCoord - scene.contentMinimumZ() + 0.5D);
                    try (CarrierEmphasis emphasis = CarrierEmphasis.of(
                        tileEntity,
                        tileEntity.xCoord - scene.contentMinimumX() + 0.5D,
                        tileEntity.yCoord - scene.contentMinimumY() + 0.5D,
                        tileEntity.zCoord - scene.contentMinimumZ() + 0.5D)) {
                        dispatcher.renderTileEntityAt(
                            tileEntity,
                            tileEntity.xCoord - scene.contentMinimumX(),
                            tileEntity.yCoord - scene.contentMinimumY(),
                            tileEntity.zCoord - scene.contentMinimumZ(),
                            0.0F);
                        DraconicReactorEffects.drawBeam(
                            tileEntity,
                            tileEntity.xCoord - scene.contentMinimumX() + 0.5D,
                            tileEntity.yCoord - scene.contentMinimumY() + 0.5D,
                            tileEntity.zCoord - scene.contentMinimumZ() + 0.5D);
                    }
                    rendered++;
                } catch (RuntimeException | LinkageError failure) {
                    logTileEntityFailure(tileEntity, pass, failure);
                }
            }
        } catch (RuntimeException | LinkageError dispatcherFailure) {
            WikiShot.LOG.error(
                "Region TESR dispatcher setup failed: subject={}, stage=prepare-tesr-dispatcher, snapshotWorld={}",
                subjectId(),
                snapshotWorld.getClass()
                    .getName(),
                dispatcherFailure);
        } finally {
            if (liveWorld != null) {
                try {
                    dispatcher.cacheActiveRenderInfo(
                        liveWorld,
                        minecraft.getTextureManager(),
                        minecraft.fontRenderer,
                        viewEntity,
                        0.0F);
                } catch (RuntimeException | LinkageError restoreFailure) {
                    WikiShot.LOG.error("Region TESR dispatcher world restore failed", restoreFailure);
                }
            }
            setupRenderState();
            lightmap.bindIfCustom();
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            minecraft.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
        }
        return rendered;
    }

    /**
     * Draws the rebuilt entities through their own native renderers.
     *
     * <p>
     * {@code RenderManager.renderEntityWithPosYaw} is deliberately not used. Read out of 1.7.10's
     * {@code RenderManager.func_147939_a}, it follows {@code doRender} with {@code doRenderShadowAndFire} and a
     * debug hitbox — a blob shadow and a fire overlay are a second, non-wiki draw into a transparent
     * framebuffer. Calling {@code doRender} on the renderer the manager resolves keeps the model and drops the
     * post-processing, which is the same decision {@link EntityPortraitSession} already made.
     * </p>
     *
     * <p>
     * Coordinates are the scene's model space, identical to the block and TESR passes: world position minus the
     * content minimum, with {@code RenderManager.renderPos*} at zero. Mounts are drawn by their rider's renderer
     * where the mount renderer does that itself, and otherwise as ordinary members of the list — either way each
     * rebuilt entity is offered exactly once.
     * </p>
     *
     * <p>
     * One entity that throws is logged and skipped. The region is blocks first and scenery second, and losing a
     * picture entirely because one modded creature's renderer dislikes a world it cannot tick would be a worse
     * trade than a picture missing that creature and saying so.
     * </p>
     *
     * <p>
     * Called once per render pass, at the position {@link RegionDrawOrder} declares. Membership is the entity's
     * own {@code shouldRenderInPass} and nothing else, so an entity that belongs to neither pass is never handed
     * to a renderer at all, and one that belongs to both is drawn once in each — the counts are therefore kept
     * per pass and never added together.
     * </p>
     */
    private int renderEntities(FloatBuffer modelView, int pass) {
        lastEntitiesEligible[pass] = 0;
        lastEntitiesRendered[pass] = 0;
        if (entities.isEmpty()) return 0;
        Map<Entity, Throwable> predicateFailures = new LinkedHashMap<>();
        List<Entity> forPass = RegionDrawOrder.entitiesForPass(entities, pass, predicateFailures);
        for (Map.Entry<Entity, Throwable> broken : predicateFailures.entrySet()) {
            logEntityFailure(broken.getKey(), pass, "entity-pass-predicate", broken.getValue());
        }
        lastEntitiesEligible[pass] = forPass.size();
        if (forPass.isEmpty()) return 0;
        RenderManager renderManager = RenderManager.instance;
        if (renderManager == null || renderManager.renderEngine == null) {
            WikiShot.LOG.warn("Region entities skipped: subject={}, reason=no RenderManager", subjectId());
            return 0;
        }
        EntityLivingBase viewEntity = minecraft.renderViewEntity instanceof EntityLivingBase
            ? (EntityLivingBase) minecraft.renderViewEntity
            : minecraft.thePlayer;
        if (viewEntity == null) {
            WikiShot.LOG.warn("Region entities skipped: subject={}, reason=no render-view entity", subjectId());
            return 0;
        }
        int rendered = 0;
        RegionEntityRenderContext context = new RegionEntityRenderContext(
            minecraft,
            renderManager,
            snapshotWorld,
            viewEntity,
            cameraModelSpace,
            modelView);
        try {
            context.install(pass);
            for (Entity entity : forPass) {
                try (RenderStateGuard ignored = new RenderStateGuard()) {
                    Render render = renderManager.getEntityRenderObject(entity);
                    if (render == null) continue;
                    // setupRenderState leaves depth writes on; pass 1 turns them off again the way
                    // EntityRenderer.renderWorld does, and the per-entity RenderStateGuard plus the finally
                    // below put them back, so neither pass can leak its depth state into the next stage.
                    setupRenderState();
                    GL11.glEnable(GL11.GL_BLEND);
                    OpenGlHelper.glBlendFunc(
                        GL11.GL_SRC_ALPHA,
                        GL11.GL_ONE_MINUS_SRC_ALPHA,
                        GL11.GL_ONE,
                        GL11.GL_ONE_MINUS_SRC_ALPHA);
                    GL11.glDepthMask(RegionDrawOrder.writesDepth(pass));
                    RenderHelper.enableStandardItemLighting();
                    WarmLighting.applyDefaultWhiteBalance();
                    minecraft.entityRenderer.enableLightmap(0.0D);
                    lightmap.bindIfCustom();
                    int packed = blockAccess.getLightBrightnessForSkyBlocks(
                        MathHelper.floor_double(entity.posX),
                        MathHelper.floor_double(entity.posY),
                        MathHelper.floor_double(entity.posZ),
                        0);
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, packed & 65535, packed >>> 16);
                    // PARTIAL_TICKS is zero throughout: every prev/current pair was frozen equal at restore, so
                    // an interpolating renderer lands on the frozen pose whatever the frame timer is doing.
                    render.doRender(
                        entity,
                        entity.posX - scene.contentMinimumX(),
                        entity.posY - scene.contentMinimumY(),
                        entity.posZ - scene.contentMinimumZ(),
                        entity.rotationYaw,
                        0.0F);
                    rendered++;
                } catch (RuntimeException | LinkageError failure) {
                    logEntityFailure(entity, pass, "render-entity", failure);
                }
            }
        } catch (RuntimeException | LinkageError setupFailure) {
            WikiShot.LOG.error(
                "Region entity pass failed: subject={}, stage=prepare-entity-pass, pass={}",
                subjectId(),
                pass,
                setupFailure);
        } finally {
            context.close();
            setupRenderState();
            lightmap.bindIfCustom();
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            minecraft.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
        }
        lastEntitiesRendered[pass] = rendered;
        return rendered;
    }

    private void logEntityFailure(Entity entity, int pass, String stage, Throwable failure) {
        lastEntityRenderFailures++;
        String key = stage + '/'
            + entity.getClass()
                .getName();
        if (!entityFailures.add(key)) return;
        WikiShot.LOG.error(
            "Region entity render failed: subject={}, stage={}, pass={}, entityClass={}, registryId={}, "
                + "pos=({},{},{})",
            subjectId(),
            stage,
            pass,
            entity.getClass()
                .getName(),
            String.valueOf(net.minecraft.entity.EntityList.getEntityString(entity)),
            decimal(entity.posX),
            decimal(entity.posY),
            decimal(entity.posZ),
            failure);
    }

    /** Applies a screen-style fill only where region geometry has already written depth; alpha remains untouched. */
    private static void applyFillLight(float strength) {
        if (strength <= 0.0F) return;
        int previousMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        boolean projectionPushed = false;
        boolean modelViewPushed = false;
        boolean drawing = false;
        try {
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);

            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_NOTEQUAL);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper.glBlendFunc(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
            GL11.glColorMask(true, true, true, false);

            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPushMatrix();
            projectionPushed = true;
            GL11.glLoadIdentity();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            modelViewPushed = true;
            GL11.glLoadIdentity();

            Tessellator tessellator = Tessellator.instance;
            tessellator.startDrawingQuads();
            drawing = true;
            tessellator.setColorRGBA_F(strength, strength, strength, 1.0F);
            tessellator.addVertex(-1.0D, -1.0D, 1.0D);
            tessellator.addVertex(1.0D, -1.0D, 1.0D);
            tessellator.addVertex(1.0D, 1.0D, 1.0D);
            tessellator.addVertex(-1.0D, 1.0D, 1.0D);
            tessellator.draw();
            drawing = false;
        } finally {
            if (drawing) {
                try {
                    Tessellator.instance.draw();
                } catch (RuntimeException cleanupFailure) {
                    WikiShot.LOG.error("Region fill-light Tessellator cleanup failed", cleanupFailure);
                }
            }
            if (modelViewPushed) {
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
            }
            if (projectionPushed) {
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPopMatrix();
            }
            GL11.glMatrixMode(previousMatrixMode);

            GL11.glColorMask(true, true, true, true);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_CULL_FACE);
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /**
     * Reports a block that produced no geometry, except when it never intended to.
     *
     * <p>
     * Render type {@code -1} is the vanilla convention for a block with no block model at all — the visible part
     * lives entirely in a TileEntitySpecialRenderer. {@code renderBlockByRenderType} correctly returns false for
     * those, so warning about them would file the normal case as a fault, once per pass, for every such block.
     * </p>
     */
    private void warnEmptyRenderer(Block block, int metadata, int x, int y, int z, int pass) {
        if (block.getRenderType() < 0) return;
        int declaredPass;
        try {
            declaredPass = block.getRenderBlockPass();
        } catch (RuntimeException | LinkageError failure) {
            declaredPass = -1;
        }
        String key = blockName(block) + '@' + metadata + ':' + block.getRenderType() + ':' + pass;
        if (!warnedEmptyRenderers.add(key)) return;
        WikiShot.LOG.warn(
            "Region block renderer returned no geometry: subject={}, block={}, class={}, meta={}, pos=({},{},{}), "
                + "renderType={}, pass={}, declaredPass={}. A renderer that returns false produced no vertices; the "
                + "caller had already accepted this block for the pass through canRenderInPass.",
            subjectId(),
            blockName(block),
            block.getClass()
                .getName(),
            metadata,
            x,
            y,
            z,
            block.getRenderType(),
            pass,
            declaredPass);
    }

    private void logBlockFailure(Block block, int metadata, int x, int y, int z, int pass, Throwable failure) {
        logBlockFailure(block, metadata, x, y, z, pass, "render-block", failure);
    }

    private void logBlockFailure(Block block, int metadata, int x, int y, int z, int pass, String stage,
        Throwable failure) {
        WikiShot.LOG.error(
            "Region block render failed: subject={}, stage={}, block={}, class={}, meta={}, "
                + "pos=({},{},{}), renderType={}, pass={}",
            subjectId(),
            stage,
            blockName(block),
            block.getClass()
                .getName(),
            metadata,
            x,
            y,
            z,
            block.getRenderType(),
            pass,
            failure);
    }

    private void logTileEntityFailure(TileEntity tileEntity, int pass, Throwable failure) {
        tileEntityFailures.add(
            tileEntity.getClass()
                .getSimpleName() + "@"
                + tileEntity.xCoord
                + ","
                + tileEntity.yCoord
                + ","
                + tileEntity.zCoord);
        WikiShot.LOG.error(
            "Region TileEntity render skipped: subject={}, stage=render-tesr, pass={}, class={}, block={}, meta={}, "
                + "pos=({},{},{}), snapshotWorld={}, compatibilityHint={}",
            subjectId(),
            pass,
            tileEntity.getClass()
                .getName(),
            blockName(blockAccess.getBlock(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord)),
            blockAccess.getBlockMetadata(tileEntity.xCoord, tileEntity.yCoord, tileEntity.zCoord),
            tileEntity.xCoord,
            tileEntity.yCoord,
            tileEntity.zCoord,
            snapshotWorld.getClass()
                .getName(),
            "TESRs that require WorldClient, live chunks, entities or out-of-snapshot data are unsupported",
            failure);
    }

    private static final class TranslucentBlock {

        private static final Comparator<TranslucentBlock> BACK_TO_FRONT = (left, right) -> {
            int depth = Double.compare(left.eyeZ, right.eyeZ);
            if (depth != 0) return depth;
            int y = Integer.compare(left.y, right.y);
            if (y != 0) return y;
            int z = Integer.compare(left.z, right.z);
            return z != 0 ? z : Integer.compare(left.x, right.x);
        };

        private final int x;
        private final int y;
        private final int z;
        private final double eyeZ;

        private TranslucentBlock(int x, int y, int z, double eyeZ) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.eyeZ = eyeZ;
        }
    }

    private static final class TileEntityDepth {

        private static final Comparator<TileEntityDepth> BACK_TO_FRONT = (left, right) -> {
            int depth = Double.compare(left.eyeZ, right.eyeZ);
            if (depth != 0) return depth;
            TileEntity leftTile = left.tileEntity;
            TileEntity rightTile = right.tileEntity;
            int y = Integer.compare(leftTile.yCoord, rightTile.yCoord);
            if (y != 0) return y;
            int z = Integer.compare(leftTile.zCoord, rightTile.zCoord);
            return z != 0 ? z : Integer.compare(leftTile.xCoord, rightTile.xCoord);
        };

        private final TileEntity tileEntity;
        private final double eyeZ;

        private TileEntityDepth(TileEntity tileEntity, double eyeZ) {
            this.tileEntity = tileEntity;
            this.eyeZ = eyeZ;
        }
    }

    private static void setupRenderState() {
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_BACK);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.disableStandardItemLighting();
    }

    private static String blockName(Block block) {
        String name = Block.blockRegistry.getNameForObject(block);
        return name == null || name.isEmpty() ? block.getUnlocalizedName() : name;
    }

    private static float normalizeDegrees(float angle) {
        float normalized = angle % 360.0F;
        return normalized < 0.0F ? normalized + 360.0F : normalized;
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0D);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Region render session is closed");
    }
}
