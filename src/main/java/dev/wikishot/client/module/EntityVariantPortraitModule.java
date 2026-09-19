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

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;

/**
 * Portraits of deterministic entity variants.
 *
 * <p>
 * The module owns nothing but variant identity: the catalog is metadata built from {@link EntityVariantProvider}
 * declarations, and the selected subject reuses the standard {@link EntityPortraitSession} entity, camera,
 * preview and export pipeline. Entities are created only when a variant is selected.
 * </p>
 */
public final class EntityVariantPortraitModule implements RenderModule {

    public static final String ID = "entity_variant_portrait";
    private static final AtomicLong CATALOG_REVISION = new AtomicLong();

    private final List<EntityVariantProvider> providers;
    private volatile Map<String, VariantBinding> bindingsBySubjectId = Collections.emptyMap();

    public EntityVariantPortraitModule() {
        this(
            Arrays.asList(
                new VanillaVillagerVariantProvider(),
                new VanillaSheepVariantProvider(),
                new VanillaSlimeVariantProvider(),
                new VanillaHorseVariantProvider(),
                new VanillaSkeletonVariantProvider(),
                new VanillaZombieVariantProvider(),
                new VanillaCreeperVariantProvider(),
                new VanillaOcelotVariantProvider(),
                new VanillaWolfVariantProvider(),
                new VanillaPigVariantProvider()));
    }

    EntityVariantPortraitModule(List<EntityVariantProvider> providers) {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalArgumentException("At least one entity variant provider is required");
        }
        this.providers = Collections.unmodifiableList(new ArrayList<>(providers));
    }

    /**
     * The declared providers plus the ones that have to be read from a registry.
     *
     * <p>
     * Resolved on every use rather than in the constructor, for the same reason the villager professions are:
     * {@code EntityList} is still being filled while mods initialise, so binding these at construction time would
     * make the catalog depend on whenever this class first happened to be loaded. They are appended, which keeps
     * the order of the declared providers unchanged.
     * </p>
     */
    private List<EntityVariantProvider> activeProviders() {
        List<EntityVariantProvider> active = new ArrayList<>(providers);
        active.addAll(VanillaSkeletonVariantProvider.skeletonSubclassProviders());
        return active;
    }

    /**
     * Rebuilds the subject index from a live {@code variants()} call.
     *
     * <p>
     * It is deliberately not frozen in the constructor. A provider may enumerate a Forge registry that other mods
     * are still filling — the villager professions do — so binding at construction time would make the catalog
     * depend on whenever this class first happened to be loaded. Refreshing on every catalog snapshot, and again
     * on a session miss, removes that dependency on load order.
     * </p>
     *
     * <p>
     * A duplicate or mis-declared subject id is skipped with a structured log instead of throwing: modded
     * profession ids are outside this module's control, and one bad entry must not take the module down.
     * </p>
     */
    private Map<String, VariantBinding> refreshBindings() {
        Map<String, VariantBinding> bindings = new LinkedHashMap<>();
        for (EntityVariantProvider provider : activeProviders()) {
            List<EntityVariantDescriptor> variants;
            try {
                variants = provider.variants();
            } catch (RuntimeException | LinkageError failure) {
                WikiShot.LOG.error(
                    "Entity variant provider enumeration failed: module={}, provider={}, stage=enumerate-variants",
                    ID,
                    provider.getClass()
                        .getName(),
                    failure);
                continue;
            }
            for (EntityVariantDescriptor variant : variants) {
                if (!variant.baseEntityId()
                    .equals(provider.baseEntityId())) {
                    WikiShot.LOG.error(
                        "Skipping entity variant declared under the wrong base entity: module={}, subject={}, "
                            + "providerBase={}, stage=index-variants",
                        ID,
                        variant.subjectId(),
                        provider.baseEntityId());
                    continue;
                }
                if (bindings.put(variant.subjectId(), new VariantBinding(provider, variant)) != null) {
                    WikiShot.LOG.error(
                        "Duplicate entity variant subject id, keeping the last one: module={}, subject={}, "
                            + "provider={}, stage=index-variants",
                        ID,
                        variant.subjectId(),
                        provider.getClass()
                            .getName());
                }
            }
        }
        Map<String, VariantBinding> indexed = Collections.unmodifiableMap(bindings);
        bindingsBySubjectId = indexed;
        return indexed;
    }

    /** Uses the current index, refreshing once when a subject is missing from it. */
    private VariantBinding binding(String subjectId) {
        VariantBinding binding = bindingsBySubjectId.get(subjectId);
        return binding != null ? binding : refreshBindings().get(subjectId);
    }

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.entity_variant_portrait"),
            I18n.format("gui.wikishot.module.entity_variant_portrait.description"),
            ModuleDescriptor.PreviewCost.LIGHT);
    }

    @Override
    public SubjectCatalog snapshotSubjects() {
        refreshBindings();
        return EntityVariantSubjectCatalog.capture(CATALOG_REVISION.incrementAndGet(), activeProviders());
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) throws Exception {
        VariantBinding binding = binding(subjectId);
        if (binding == null) throw new IllegalArgumentException("Unknown entity variant: " + subjectId);
        return EntityVariantPortraitSession.open(Minecraft.getMinecraft(), binding.provider, binding.variant);
    }

    @Override
    public String exportFileStem(String subjectId) {
        VariantBinding binding = binding(subjectId);
        return binding == null ? subjectId : binding.variant.exportFileStem();
    }

    @Override
    public CameraInteractionState defaultCamera() {
        return CameraInteractionState.orthographic(-35.0F, 15.0F);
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

    private static final class VariantBinding {

        private final EntityVariantProvider provider;
        private final EntityVariantDescriptor variant;

        private VariantBinding(EntityVariantProvider provider, EntityVariantDescriptor variant) {
            this.provider = provider;
            this.variant = variant;
        }
    }
}
