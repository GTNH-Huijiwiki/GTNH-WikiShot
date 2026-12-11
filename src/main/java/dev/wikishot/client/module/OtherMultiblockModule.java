package dev.wikishot.client.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

import cpw.mods.fml.common.FMLCommonHandler;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameters;

/**
 * Previews non-GregTech multiblock structures (Thaumcraft 4, Automagy, Thaumic Horizons, SGCraft and Blood Magic) by
 * constructing their real blocks and wand-triggered TileEntity states inside an isolated preview world.
 */
public final class OtherMultiblockModule implements RenderModule {

    public static final String ID = "other_multiblock";
    private static final int MAX_CACHED_SCENES = 16;

    private final List<OtherMultiblockDefinition> definitions = createAllDefinitions();
    private final Map<String, OtherMultiblockDefinition> definitionsById;
    private final Map<String, Map<String, String>> parameterValuesBySubject = new LinkedHashMap<>();
    private final Map<String, Long> parameterRevisionsBySubject = new LinkedHashMap<>();
    private final AtomicLong catalogRevision = new AtomicLong();
    private final Map<String, BlockScene> sceneCache = new LinkedHashMap<String, BlockScene>(16, 0.75F, true) {

        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BlockScene> eldest) {
            return size() > MAX_CACHED_SCENES;
        }
    };

    public OtherMultiblockModule() {
        Map<String, OtherMultiblockDefinition> indexed = new LinkedHashMap<>();
        for (OtherMultiblockDefinition definition : definitions) {
            indexed.put(definition.subjectId(), definition);
        }
        this.definitionsById = Collections.unmodifiableMap(indexed);
    }

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.other_multiblock"),
            I18n.format("gui.wikishot.module.other_multiblock.description"),
            ModuleDescriptor.PreviewCost.EXPENSIVE);
    }

    @Override
    public SubjectCatalog snapshotSubjects() {
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        boolean chinese = isChinese();
        for (OtherMultiblockDefinition definition : definitions) {
            if (!definition.isAvailable()) continue;
            String displayName = chinese ? definition.chineseName() : definition.englishName();
            long contentRevision = parameterRevision(definition.subjectId());
            subjects.add(
                new RenderSubjectDescriptor(
                    definition.subjectId(),
                    displayName,
                    definition.englishName(),
                    definition.modId(),
                    definition.implementationClass(),
                    definition.englishName(),
                    definition.chineseName(),
                    definition.searchAliases(),
                    definition.tags(),
                    contentRevision));
        }
        return new SubjectCatalog(catalogRevision.incrementAndGet(), subjects);
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) {
        return openSession(subjectId, null);
    }

    @Override
    public RenderSubjectSession openSession(String subjectId, Map<String, String> parameterOverrides) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        if (definition == null) throw new IllegalArgumentException("Unknown other multiblock subject: " + subjectId);
        if (!definition.isAvailable()) {
            throw new IllegalStateException(
                I18n.format("gui.wikishot.other_multiblock.unavailable", definition.modId()));
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld == null) {
            throw new IllegalStateException("A client world is required to build a multiblock preview");
        }
        Map<String, String> values = resolvedValues(definition, parameterOverrides);
        String cacheKey = subjectId + '@' + cacheKey(values);
        BlockScene cached;
        synchronized (sceneCache) {
            cached = sceneCache.get(cacheKey);
        }
        if (cached != null) {
            return new RegionRenderSession(minecraft, cached, RegionLightingProfile.BRIGHT_STUDIO);
        }
        BlockScene scene = OtherMultiblockSceneBuilder.build(minecraft.theWorld, definition, values);
        synchronized (sceneCache) {
            sceneCache.put(cacheKey, scene);
        }
        return new RegionRenderSession(minecraft, scene, RegionLightingProfile.BRIGHT_STUDIO);
    }

    @Override
    public SubjectParameters subjectParameters(String subjectId) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        if (definition == null || !definition.isAvailable()) return SubjectParameters.empty(subjectId);
        List<SubjectParameter> declared = definition.parameters();
        if (declared.isEmpty()) return SubjectParameters.empty(subjectId);
        return new SubjectParameters(subjectId, parameterRevision(subjectId), declared, resolvedValues(definition));
    }

    @Override
    public ModuleActionResult applySubjectParameter(String subjectId, String parameterId, String value) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        if (definition == null) return ModuleActionResult.failure("Unknown multiblock subject: " + subjectId);
        SubjectParameter target = findParameter(definition.parameters(), parameterId);
        if (target == null || !target.isLegal(value)) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_rejected", value));
        }
        synchronized (parameterValuesBySubject) {
            Map<String, String> current = parameterValuesBySubject.get(subjectId);
            if (current == null) {
                current = new LinkedHashMap<>();
                parameterValuesBySubject.put(subjectId, current);
            }
            String existing = target.sanitize(current.get(parameterId));
            if (existing.equals(value)) {
                return ModuleActionResult.success(
                    I18n.format(
                        "gui.wikishot.multiblock.parameter_applied",
                        target.displayName,
                        target.displayValue(value)),
                    false);
            }
            current.put(parameterId, value);
            bumpRevision(subjectId);
        }
        return ModuleActionResult.success(
            I18n.format("gui.wikishot.multiblock.parameter_applied", target.displayName, target.displayValue(value)),
            true);
    }

    @Override
    public ModuleActionResult resetSubjectParameters(String subjectId) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        if (definition == null || definition.parameters()
            .isEmpty()) {
            return ModuleActionResult.failure(I18n.format("gui.wikishot.multiblock.parameter_none"));
        }
        boolean changed;
        synchronized (parameterValuesBySubject) {
            Map<String, String> existing = parameterValuesBySubject.remove(subjectId);
            changed = existing != null && !existing.isEmpty();
            if (changed) bumpRevision(subjectId);
        }
        if (!changed) {
            return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_already_default"), false);
        }
        return ModuleActionResult.success(I18n.format("gui.wikishot.multiblock.parameter_reset"), true);
    }

    @Override
    public String exportFileStem(String subjectId) {
        return exportFileStem(subjectId, null);
    }

    @Override
    public String exportFileStem(String subjectId, Map<String, String> parameterOverrides) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        if (definition == null) return subjectId;
        String base = subjectId.replace('/', '-');
        List<SubjectParameter> declared = definition.parameters();
        if (declared.isEmpty()) return base;
        Map<String, String> values = resolvedValues(definition, parameterOverrides);
        StringBuilder suffix = new StringBuilder();
        for (SubjectParameter parameter : declared) {
            String value = values.get(parameter.id);
            if (value == null || value.equals(parameter.defaultValue)) continue;
            if (suffix.length() > 0) suffix.append('-');
            suffix.append(value.toLowerCase(Locale.ROOT));
        }
        return suffix.length() == 0 ? base : base + '-' + suffix;
    }

    @Override
    public boolean reusableExports() {
        return true;
    }

    @Override
    public boolean showsRunning(String subjectId, Map<String, String> parameterOverrides) {
        OtherMultiblockDefinition definition = definitionsById.get(subjectId);
        return definition != null && definition.showsRunning(parameterOverrides);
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

    private Map<String, String> resolvedValues(OtherMultiblockDefinition definition) {
        return resolvedValues(definition, null);
    }

    private Map<String, String> resolvedValues(OtherMultiblockDefinition definition,
        Map<String, String> parameterOverrides) {
        Map<String, String> stored;
        if (parameterOverrides != null && !parameterOverrides.isEmpty()) {
            stored = parameterOverrides;
        } else {
            synchronized (parameterValuesBySubject) {
                Map<String, String> current = parameterValuesBySubject.get(definition.subjectId());
                stored = current == null ? Collections.<String, String>emptyMap() : new LinkedHashMap<>(current);
            }
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (SubjectParameter parameter : definition.parameters()) {
            result.put(parameter.id, parameter.sanitize(stored.get(parameter.id)));
        }
        return result;
    }

    private static List<OtherMultiblockDefinition> createAllDefinitions() {
        List<OtherMultiblockDefinition> all = new ArrayList<>();
        all.addAll(ThaumcraftMultiblockDefinitions.createAll());
        all.addAll(SgCraftMultiblockDefinitions.createAll());
        all.addAll(BloodMagicMultiblockDefinitions.createAll());
        all.addAll(GtExtraStructureDefinitions.createAll());
        all.addAll(ModStructureDefinitions.createAll());
        return Collections.unmodifiableList(all);
    }

    private long parameterRevision(String subjectId) {
        synchronized (parameterValuesBySubject) {
            Long value = parameterRevisionsBySubject.get(subjectId);
            return value == null ? 0L : value.longValue();
        }
    }

    private void bumpRevision(String subjectId) {
        Long current = parameterRevisionsBySubject.get(subjectId);
        parameterRevisionsBySubject.put(subjectId, Long.valueOf(current == null ? 1L : current.longValue() + 1L));
    }

    private static SubjectParameter findParameter(List<SubjectParameter> declared, String parameterId) {
        for (SubjectParameter parameter : declared) {
            if (parameter.id.equals(parameterId)) return parameter;
        }
        return null;
    }

    private static String cacheKey(Map<String, String> values) {
        if (values.isEmpty()) return "default";
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (builder.length() > 0) builder.append('&');
            builder.append(entry.getKey())
                .append('=')
                .append(entry.getValue());
        }
        return builder.toString();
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
