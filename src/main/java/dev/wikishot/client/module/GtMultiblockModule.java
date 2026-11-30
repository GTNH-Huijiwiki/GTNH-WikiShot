package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

import cpw.mods.fml.common.FMLCommonHandler;
import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameterOption;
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
    /** Which hatch builds a picture export writes. A structure scene is always the build with hatches. */
    private static final String HATCH_PARAMETER = "hatches";
    private static final String HATCHES_BOTH = "both";
    private static final String HATCHES_WITH = "with";
    private static final String HATCHES_WITHOUT = "without";
    private static final String NO_HATCH_NAME = "nohatch";
    /**
     * Whether the machine is shown working. Automatic shows the build with hatches switched off, because it doubles
     * as the picture a structure scene opens from, and the build without hatches working.
     */
    private static final String STATE_PARAMETER = "machine_state";
    private static final String STATE_AUTO = "auto";
    private static final String STATE_STOPPED = "stopped";
    private static final String STATE_RUNNING = "running";

    private final GtMultiblockParameterStore parameters = new GtMultiblockParameterStore();
    private final AtomicLong catalogRevision = new AtomicLong();
    /** Subjects whose hatch parameter was changed from its default. */
    private final Map<String, String> hatchModes = new ConcurrentHashMap<>();
    /** Subjects whose machine state parameter was changed from its default. */
    private final Map<String, String> stateModes = new ConcurrentHashMap<>();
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
        MultiblockStructureParameters structureParameters = structureParameters(subjectId, parameterOverrides);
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
            BlockScene withHatches = null;
            synchronized (sceneCache) {
                sceneCache.put(cacheKey, result.scene);
                // A running effect takes blocks away by design, so that build says nothing about hatches.
                if (!structureParameters.hatches && !structureParameters.runningEffect) {
                    withHatches = sceneCache.get(
                        subjectId + '@'
                            + structureParameters.withHatches(true)
                                .stopped(parameters.defaultParameters(subjectId).rotorState)
                                .cacheKey());
                }
            }
            if (withHatches != null) compareHatchBuilds(subjectId, withHatches, result.scene);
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
     * Reports how the build without hatches differs from the one with them. A position it leaves empty is one that
     * has no casing to fall back to, which would show as a hole in the picture, so that is a warning.
     */
    private static void compareHatchBuilds(String subjectId, BlockScene with, BlockScene without) {
        int changed = 0;
        int emptied = 0;
        for (int y = with.contentMinimumY(); y <= with.contentMaximumY(); y++) {
            for (int z = with.contentMinimumZ(); z <= with.contentMaximumZ(); z++) {
                for (int x = with.contentMinimumX(); x <= with.contentMaximumX(); x++) {
                    Block before = with.block(x, y, z);
                    if (isEmpty(before)) continue;
                    Block after = without.containsContent(x, y, z) ? without.block(x, y, z) : null;
                    if (isEmpty(after)) emptied++;
                    else if (after != before || without.metadata(x, y, z) != with.metadata(x, y, z)) changed++;
                }
            }
        }
        if (emptied > 0) {
            WikiShot.LOG.warn(
                "Hatch-free build leaves positions empty: module={}, subject={}, changed={}, emptied={}",
                ID,
                subjectId,
                Integer.valueOf(changed),
                Integer.valueOf(emptied));
        } else {
            WikiShot.LOG.info(
                "Hatch-free build compared: module={}, subject={}, changed={}, emptied=0",
                ID,
                subjectId,
                Integer.valueOf(changed));
        }
    }

    private static boolean isEmpty(Block block) {
        return block == null || block.getMaterial() == Material.air;
    }

    private String hatchMode(String subjectId, Map<String, String> overrides) {
        String requested = overrides == null ? null : overrides.get(HATCH_PARAMETER);
        if (requested == null) requested = hatchModes.get(subjectId);
        return HATCHES_WITH.equals(requested) || HATCHES_WITHOUT.equals(requested) ? requested : HATCHES_BOTH;
    }

    private String stateMode(String subjectId, Map<String, String> overrides) {
        String requested = overrides == null ? null : overrides.get(STATE_PARAMETER);
        if (requested == null) requested = stateModes.get(subjectId);
        return STATE_STOPPED.equals(requested) || STATE_RUNNING.equals(requested) ? requested : STATE_AUTO;
    }

    /** The structure to build. When both builds are wanted, a preview shows the one with hatches. */
    private MultiblockStructureParameters structureParameters(String subjectId, Map<String, String> overrides) {
        MultiblockStructureParameters chosen = parameters.structureParameters(subjectId, overrides)
            .withHatches(!HATCHES_WITHOUT.equals(hatchMode(subjectId, overrides)));
        String state = stateMode(subjectId, overrides);
        if (STATE_STOPPED.equals(state)) {
            return chosen.stopped(parameters.defaultParameters(subjectId).rotorState);
        }
        if (STATE_AUTO.equals(state) && chosen.hatches) return chosen;
        return chosen.running(parameters.effectSupports(entries().get(subjectId), chosen.triggerStackSize));
    }

    @Override
    public List<Map<String, String>> exportVariants(String subjectId, Map<String, String> snapshot,
        ExportFormat format) {
        String mode = hatchMode(subjectId, snapshot);
        List<Map<String, String>> variants = new ArrayList<>();
        // The 3D scene shows the machine as it is actually built, whatever the picture setting says.
        if (!format.isImage() || !HATCHES_WITHOUT.equals(mode)) variants.add(withHatchValue(snapshot, HATCHES_WITH));
        if (format.isImage() && !HATCHES_WITH.equals(mode)) variants.add(withHatchValue(snapshot, HATCHES_WITHOUT));
        return variants;
    }

    private static Map<String, String> withHatchValue(Map<String, String> snapshot, String value) {
        Map<String, String> copy = new LinkedHashMap<>(snapshot);
        copy.put(HATCH_PARAMETER, value);
        return copy;
    }

    private static SubjectParameter hatchParameter() {
        return choiceParameter(HATCH_PARAMETER, HATCHES_BOTH, HATCHES_WITH, HATCHES_WITHOUT);
    }

    private static SubjectParameter stateParameter() {
        return choiceParameter(STATE_PARAMETER, STATE_AUTO, STATE_STOPPED, STATE_RUNNING);
    }

    /** A parameter the module keeps itself; the first value is the default. */
    private static SubjectParameter choiceParameter(String id, String... values) {
        String key = "gui.wikishot.multiblock.parameter." + id;
        List<SubjectParameterOption> options = new ArrayList<>();
        for (String value : values) {
            options.add(new SubjectParameterOption(value, I18n.format(key + "." + value)));
        }
        return SubjectParameter.enumeration(id, I18n.format(key), I18n.format(key + ".tooltip"), options, values[0]);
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
        SubjectParameters measured = parameters.parameters(subjectId);
        if (!entries().containsKey(subjectId)) return measured;
        List<SubjectParameter> definitions = new ArrayList<>();
        definitions.add(hatchParameter());
        definitions.add(stateParameter());
        definitions.addAll(measured.definitions);
        Map<String, String> values = new LinkedHashMap<>();
        values.put(HATCH_PARAMETER, hatchMode(subjectId, null));
        values.put(STATE_PARAMETER, stateMode(subjectId, null));
        values.putAll(measured.values());
        return new SubjectParameters(subjectId, parameters.revision(), definitions, values);
    }

    @Override
    public ModuleActionResult applySubjectParameter(String subjectId, String parameterId, String value) {
        if (!entries().containsKey(subjectId)) {
            return ModuleActionResult.failure("Unknown multiblock subject: " + subjectId);
        }
        if (HATCH_PARAMETER.equals(parameterId)) {
            if (!HATCHES_BOTH.equals(value) && !HATCHES_WITH.equals(value) && !HATCHES_WITHOUT.equals(value)) {
                return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_rejected", value));
            }
            hatchModes.put(subjectId, value);
            parameters.touch(subjectId);
        } else if (STATE_PARAMETER.equals(parameterId)) {
            if (!STATE_AUTO.equals(value) && !STATE_STOPPED.equals(value) && !STATE_RUNNING.equals(value)) {
                return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_rejected", value));
            }
            stateModes.put(subjectId, value);
            parameters.touch(subjectId);
        } else if (!parameters.apply(subjectId, parameterId, value)) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_rejected", value));
        }
        return ModuleActionResult
            .success(I18n.format("gui.wikishot.multiblock.parameter_applied", parameterId, value), true);
    }

    @Override
    public ModuleActionResult resetSubjectParameters(String subjectId) {
        if (!entries().containsKey(subjectId)) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_none"));
        }
        boolean hatchesReset = hatchModes.remove(subjectId) != null | stateModes.remove(subjectId) != null;
        boolean measuredReset = parameters.reset(subjectId);
        if (hatchesReset && !measuredReset) parameters.touch(subjectId);
        if (!hatchesReset && !measuredReset) {
            return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_already_default"), false);
        }
        return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_reset"), true);
    }

    /**
     * The export stem: the controller's registry name, then whatever tells this build from the default one.
     *
     * <p>
     * A page can therefore name the default build of a machine from its registry name alone, and each other variant,
     * channel tier or hatch-free build by what differs. The working state is not named when it is the one the build
     * gets automatically.
     * </p>
     */
    /** The controller's item: GregTech's machine block, with the machine's registry number as its damage value. */
    @Override
    public String subjectItemKey(String subjectId) {
        GtMultiblockEntry entry = entries().get(subjectId);
        return entry == null ? null : "gregtech:gt.blockmachines:" + entry.registryIndex;
    }

    @Override
    public String exportFileStem(String subjectId) {
        return exportFileStem(subjectId, null);
    }

    @Override
    public String exportFileStem(String subjectId, Map<String, String> parameterOverrides) {
        GtMultiblockEntry entry = entries().get(subjectId);
        if (entry == null) return subjectId;
        MultiblockStructureParameters structure = structureParameters(subjectId, parameterOverrides);
        MultiblockStructureParameters defaults = parameters.defaultParameters(subjectId);
        StringBuilder stem = new StringBuilder(entry.subjectId);
        appendName(stem, structure.structureName(defaults));
        if (structure.controllerActive) {
            if (structure.hatches) appendName(stem, STATE_RUNNING);
        } else {
            appendName(stem, structure.runtimeName(defaults));
            if (!structure.hatches && STATE_STOPPED.equals(stateMode(subjectId, parameterOverrides))) {
                appendName(stem, STATE_STOPPED);
            }
        }
        if (!structure.hatches) appendName(stem, NO_HATCH_NAME);
        return stem.toString();
    }

    private static void appendName(StringBuilder stem, String part) {
        if (!part.isEmpty()) stem.append('_')
            .append(part);
    }

    @Override
    public boolean showsRunning(String subjectId, Map<String, String> parameterOverrides) {
        if (!entries().containsKey(subjectId)) return false;
        MultiblockStructureParameters structure = structureParameters(subjectId, parameterOverrides);
        return structure.controllerActive && !structure.hatches;
    }

    @Override
    public boolean reusableExports() {
        return true;
    }

    @Override
    public void prepareSubject(String subjectId) {
        GtMultiblockEntry entry = entries().get(subjectId);
        Minecraft minecraft = Minecraft.getMinecraft();
        if (entry != null && minecraft.theWorld != null) parameters.ensureMeasured(minecraft.theWorld, entry);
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
