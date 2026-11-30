package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

import cpw.mods.fml.common.FMLCommonHandler;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectParameters;

/**
 * Previews GregTech multiblock machines by building their real structures in an isolated world.
 *
 * <p>
 * The whole module is four steps and no machine knowledge: GregTech's registry says which controllers can
 * describe themselves, the construction driver asks a chosen one to build itself inside
 * {@link MultiblockPreviewWorld}, the result is frozen into a {@link BlockScene}, and the existing
 * {@link RegionRenderSession} draws it with the same native {@code RenderBlocks} and TESR dispatcher every other
 * block in WikiShot goes through. There is no machine-to-renderer table anywhere, and adding a machine to the
 * pack adds it to this module for free.
 * </p>
 *
 * <p>
 * A machine's <em>running effect</em> is part of this module rather than a separate one: a stopped structure and a
 * running one are the same preview, and the effects live behind {@link MultiblockRunningEffect} where each one
 * applies only the difference. What used to be a second, experimental module for asking "show me this machine's
 * effect and nothing else" answered a question nobody was asking, and is gone.
 * </p>
 */
public final class GtMultiblockModule implements RenderModule {

    public static final String ID = "gregtech_multiblock";
    /** Built scenes are large; only the few most recently used are kept. */
    private static final int MAX_CACHED_SCENES = 4;

    private final GtMultiblockParameterStore parameters = new GtMultiblockParameterStore();
    private final AtomicLong catalogRevision = new AtomicLong();
    /**
     * Built scenes, keyed by subject and by every parameter that shaped the structure.
     *
     * <p>
     * Two sessions of the same machine and parameters get the <em>same</em> object from this map, so whatever is
     * stored here has to be safe to share. A layer that remembers something about one session — above all, a world
     * — belongs in {@link #open} instead.
     * </p>
     */
    private final Map<String, BlockScene> sceneCache = new LinkedHashMap<String, BlockScene>(16, 0.75F, true) {

        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BlockScene> eldest) {
            return size() > MAX_CACHED_SCENES;
        }
    };
    private volatile GtMultiblockCatalog.Scan scan;
    private volatile Map<String, GtMultiblockEntry> entriesBySubjectId = Collections.emptyMap();

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.gregtech_multiblock"),
            I18n.format("gui.wikishot.module.gregtech_multiblock.description"),
            ModuleDescriptor.PreviewCost.EXPENSIVE);
    }

    /**
     * Metadata only.
     *
     * <p>
     * The registry scan is cached because it is the same on every call within a session — GregTech's registry is
     * filled during mod load and never afterwards — while the descriptors are rebuilt each time so a parameter
     * change is carried out through {@code contentRevision}, which is what makes the GUI reopen the session.
     * </p>
     */
    @Override
    public SubjectCatalog snapshotSubjects() {
        Map<String, GtMultiblockEntry> entries = entries();
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        for (GtMultiblockEntry entry : entries.values()) {
            subjects.add(describe(entry));
        }
        long revision = catalogRevision.incrementAndGet();
        return new SubjectCatalog(revision, subjects);
    }

    private RenderSubjectDescriptor describe(GtMultiblockEntry entry) {
        List<String> aliases = new ArrayList<>(entry.searchAliases);
        List<String> tags = new ArrayList<>(Arrays.asList("gregtech", "multiblock", "structure"));
        if (entry.survivalCapable) tags.add("survival");
        return new RenderSubjectDescriptor(
            entry.subjectId,
            entry.displayName(),
            entry.metaName.isEmpty() ? entry.subjectId : entry.metaName,
            "gregtech",
            entry.implementationClass,
            entry.metaName.isEmpty() ? entry.subjectId : entry.metaName,
            isChinese() ? entry.localizedName : "",
            aliases,
            tags,
            parameters.contentRevision(entry.subjectId));
    }

    private Map<String, GtMultiblockEntry> entries() {
        GtMultiblockCatalog.Scan current = scan;
        if (current != null) return entriesBySubjectId;
        synchronized (this) {
            if (scan == null) {
                GtMultiblockCatalog.Scan scanned = GtMultiblockCatalog.scan();
                Map<String, GtMultiblockEntry> indexed = new LinkedHashMap<>();
                for (GtMultiblockEntry entry : scanned.entries) indexed.put(entry.subjectId, entry);
                entriesBySubjectId = Collections.unmodifiableMap(indexed);
                scan = scanned;
            }
            return entriesBySubjectId;
        }
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) {
        return openSession(subjectId, null);
    }

    @Override
    public RenderSubjectSession openSession(String subjectId, Map<String, String> parameterOverrides) {
        GtMultiblockEntry entry = entries().get(subjectId);
        if (entry == null) throw new IllegalArgumentException("Unknown multiblock subject: " + subjectId);
        if (GtMultiblockAccess.resolved() == null) {
            throw new IllegalStateException(
                I18n.format("gui.wikishot.multiblock.unavailable", GtMultiblockAccess.unavailableReason()));
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld == null) {
            throw new IllegalStateException("A client world is required to build a multiblock preview");
        }
        parameters.ensureMeasured(minecraft.theWorld, entry);
        // The whole snapshot, not just the variant: two coil tiers produce different structures and must not
        // share a cache entry.
        MultiblockStructureParameters structureParameters = parameters
            .structureParameters(subjectId, parameterOverrides);
        String cacheKey = subjectId + '@' + structureParameters.cacheKey();
        BlockScene cached;
        synchronized (sceneCache) {
            cached = sceneCache.get(cacheKey);
        }
        if (cached != null) {
            return open(minecraft, cached, entry, structureParameters);
        }
        try {
            MultiblockConstructionDriver.Result result = MultiblockConstructionDriver
                .build(minecraft.theWorld, entry, structureParameters);
            synchronized (sceneCache) {
                sceneCache.put(cacheKey, result.scene);
            }
            return open(minecraft, result.scene, entry, structureParameters);
        } catch (MultiblockConstructionDriver.StageFailure failure) {
            WikiShot.LOG.error(
                "GT multiblock preview failed: module={}, subject={}, stage={}, controller={}, parameters={}, "
                    + "budgets={}",
                ID,
                subjectId,
                failure.stage,
                entry.implementationClass,
                structureParameters,
                MultiblockConstructionDriver.describeBudgets(),
                failure);
            throw new IllegalStateException(
                I18n.format(
                    "gui.wikishot.multiblock.failed",
                    entry.displayName(),
                    failure.stage,
                    String.valueOf(failure.getMessage())),
                failure);
        }
    }

    /**
     * Opens a session on a cached scene, adding the layers that must not live in the cache.
     *
     * <p>
     * The cached scene is shared: a GUI preview and a queue export of the same machine and parameters hold the same
     * object. So a layer that carries per-session state has to be put on here rather than baked into it, and the
     * rotor overlay is exactly that — it registers nine cells into a table that is global and indexed by world
     * instance, and therefore remembers which world it wrote to. Sharing that memory across two sessions on two
     * different worlds would make the second session mistake the first session's registration for its own, skip its
     * own, and then unregister the first session's world on close. That reads as a preview with blades and an export
     * without them.
     * </p>
     *
     * <p>
     * The other layers stay where they are because they keep no such memory: the beam layer writes only into the
     * session's own TileEntities, which are rebuilt per session.
     * </p>
     */
    private static RegionRenderSession open(Minecraft minecraft, BlockScene scene, GtMultiblockEntry entry,
        MultiblockStructureParameters structureParameters) {
        GtRotorOverlayCapability rotor = rotorCapability(entry);
        BlockScene sessionScene = rotor == null ? scene
            : new GtRotorOverlayScene(scene, rotor, structureParameters.rotorState);
        return new RegionRenderSession(minecraft, sessionScene, RegionLightingProfile.BRIGHT_STUDIO);
    }

    /**
     * The rotor family the machine an entry builds belongs to, or {@code null} when it is in none.
     *
     * <p>
     * The live registry object is re-read and its class taken, the same way the build resolves a prototype, so a slot
     * that has been replaced since the catalog was taken yields no capability rather than another machine's.
     * {@code null} is the common answer: most multiblocks have no rotor overlay at all.
     * </p>
     */
    private static GtRotorOverlayCapability rotorCapability(GtMultiblockEntry entry) {
        GtMultiblockAccess.Resolved access = GtMultiblockAccess.resolved();
        if (access == null) return null;
        Object prototype = entry.prototype(access);
        return prototype == null ? null : GtRotorOverlayCapability.of(prototype.getClass());
    }

    @Override
    public SubjectParameters subjectParameters(String subjectId) {
        return parameters.parameters(subjectId);
    }

    @Override
    public ModuleActionResult applySubjectParameter(String subjectId, String parameterId, String value) {
        if (!entries().containsKey(subjectId)) {
            return ModuleActionResult.failure("Unknown multiblock subject: " + subjectId);
        }
        if (!parameters.apply(subjectId, parameterId, value)) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_rejected", value));
        }
        return ModuleActionResult
            .success(I18n.format("gui.wikishot.multiblock.parameter_applied", parameterId, value), true);
    }

    @Override
    public ModuleActionResult resetSubjectParameters(String subjectId) {
        if (!parameters.hasParameters(subjectId)) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_none"));
        }
        if (!parameters.reset(subjectId)) {
            return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_already_default"), false);
        }
        return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_reset"), true);
    }

    /**
     * The export stem, carrying a short summary of every parameter that shaped the structure.
     *
     * <p>
     * Without it two exports of the same machine at different glass or coil tiers would land on the same file
     * name and the second would be renamed by the collision suffix, leaving a folder where nothing says which
     * PNG is which. The summary is deliberately readable rather than a hash.
     * </p>
     */
    @Override
    public String exportFileStem(String subjectId) {
        return exportFileStem(subjectId, null);
    }

    @Override
    public String exportFileStem(String subjectId, Map<String, String> parameterOverrides) {
        GtMultiblockEntry entry = entries().get(subjectId);
        if (entry == null) return subjectId;
        if (!parameters.hasParameters(subjectId)) return entry.subjectId;
        return entry.subjectId + "-"
            + parameters.structureParameters(subjectId, parameterOverrides)
                .exportSummary();
    }

    @Override
    public boolean supportsStructureExport() {
        return true;
    }

    @Override
    public CameraInteractionState defaultCamera() {
        return CameraInteractionState.orthographic(-45.0F, 35.0F);
    }

    @Override
    public List<CameraPreset> builtInCameraPresets() {
        return Collections.unmodifiableList(
            Arrays.asList(
                preset("front", "gui.wikishot.preset.front", 0.0F, 8.0F),
                preset("back", "gui.wikishot.preset.back", 180.0F, 8.0F),
                preset("left", "gui.wikishot.preset.left", -90.0F, 8.0F),
                preset("right", "gui.wikishot.preset.right", 90.0F, 8.0F),
                preset("top", "gui.wikishot.preset.top", 0.0F, 85.0F),
                preset("bottom", "gui.wikishot.preset.bottom", 0.0F, -85.0F),
                preset("front_left_vertex", "gui.wikishot.preset.front_left_vertex", -45.0F, 35.0F),
                preset("front_right_vertex", "gui.wikishot.preset.front_right_vertex", 45.0F, 35.0F),
                preset("back_left_vertex", "gui.wikishot.preset.back_left_vertex", -135.0F, 35.0F),
                preset("back_right_vertex", "gui.wikishot.preset.back_right_vertex", 135.0F, 35.0F)));
    }

    private static CameraPreset preset(String id, String translationKey, float azimuth, float elevation) {
        return new CameraPreset(
            ID + "." + id,
            ID,
            I18n.format(translationKey),
            CameraPreset.Source.BUILT_IN,
            CameraInteractionState.orthographic(azimuth, elevation));
    }

    private static boolean isChinese() {
        String language = FMLCommonHandler.instance()
            .getCurrentLanguage();
        return language != null && language.equalsIgnoreCase("zh_CN");
    }
}
