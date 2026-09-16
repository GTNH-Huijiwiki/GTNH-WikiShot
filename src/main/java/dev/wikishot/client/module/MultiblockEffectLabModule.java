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
 * Experimental module that renders a GregTech multiblock's own running effect through the mod's own renderer.
 *
 * <p>
 * Each subject is a {@link MultiblockEffectProvider} that prepares native state inside a bounded
 * {@link PreviewActivationHarness} and hands back a {@link BlockScene}. The scene then goes through exactly the
 * same {@link RegionRenderSession} an imported region uses, so these effects reach the offscreen framebuffer
 * with the same pass layering, translucency handling, lighting profile and per-TileEntity failure isolation as
 * every other block WikiShot draws. Nothing about a star, a cable or a nano forge exists in the render layer.
 * </p>
 *
 * <p>
 * Subjects stay in the catalog even when the mod that owns them is missing. A subject that cannot be produced
 * says so in its own row and in the exception raised on opening it, which is far more useful than a list that
 * silently shrinks; and a single failing subject can never take the module, the GUI or another module with it.
 * </p>
 */
public final class MultiblockEffectLabModule implements RenderModule {

    public static final String ID = "gregtech_multiblock_effect_lab";
    private static final AtomicLong CATALOG_REVISION = new AtomicLong();

    private final List<MultiblockEffectProvider> providers;
    private final Map<String, MultiblockEffectProvider> providersBySubjectId;

    public MultiblockEffectLabModule() {
        this(
            Arrays.asList(
                new SpaceElevatorEffectProvider(),
                new NanoForgeEffectProvider(),
                ForgeOfGodsEffectProvider.active(),
                ForgeOfGodsEffectProvider.baseStructure(),
                ForgeOfGodsEffectProvider.secondRing(),
                ForgeOfGodsEffectProvider.thirdRing()));
    }

    MultiblockEffectLabModule(List<MultiblockEffectProvider> providers) {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalArgumentException("At least one multiblock effect provider is required");
        }
        Map<String, MultiblockEffectProvider> indexed = new LinkedHashMap<>();
        for (MultiblockEffectProvider provider : providers) {
            String subjectId = provider.descriptor()
                .subjectId();
            if (indexed.put(subjectId, provider) != null) {
                throw new IllegalArgumentException("Duplicate multiblock effect subject id: " + subjectId);
            }
        }
        this.providers = Collections.unmodifiableList(new ArrayList<>(providers));
        this.providersBySubjectId = Collections.unmodifiableMap(indexed);
    }

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.gregtech_multiblock_effect_lab"),
            I18n.format("gui.wikishot.module.gregtech_multiblock_effect_lab.description"),
            ModuleDescriptor.PreviewCost.EXPENSIVE);
    }

    @Override
    public SubjectCatalog snapshotSubjects() {
        return MultiblockEffectSubjectCatalog.capture(CATALOG_REVISION.incrementAndGet(), providers);
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) throws Exception {
        MultiblockEffectProvider provider = providersBySubjectId.get(subjectId);
        if (provider == null) throw new IllegalArgumentException("Unknown multiblock effect subject: " + subjectId);
        String unavailable = provider.unavailableReason();
        if (unavailable != null) {
            throw new IllegalStateException(
                I18n.format(
                    "gui.wikishot.multiblock_effect.unavailable",
                    provider.descriptor()
                        .englishName(),
                    unavailable));
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld == null) {
            throw new IllegalStateException("A client world is required to open a multiblock effect subject");
        }
        try (PreviewActivationHarness harness = new PreviewActivationHarness(subjectId, minecraft.theWorld)) {
            try {
                BlockScene scene = provider.buildScene(harness);
                return new RegionRenderSession(minecraft, scene, RegionLightingProfile.BRIGHT_STUDIO);
            } catch (RuntimeException | LinkageError failure) {
                logActivationFailure(provider, harness.stage(), failure);
                throw new IllegalStateException(
                    I18n.format(
                        "gui.wikishot.multiblock_effect.failed",
                        provider.descriptor()
                            .englishName(),
                        harness.stage(),
                        String.valueOf(failure.getMessage())),
                    failure);
            }
        }
    }

    private static void logActivationFailure(MultiblockEffectProvider provider, String stage, Throwable failure) {
        MultiblockEffectDescriptor descriptor = provider.descriptor();
        WikiShot.LOG.error(
            "GT multiblock effect activation failed: module={}, subject={}, stage={}, controller={}, "
                + "effectTileEntity={}, renderer={}, provider={}",
            ID,
            descriptor.subjectId(),
            stage,
            descriptor.controllerClassName(),
            descriptor.effectTileEntityClassName(),
            descriptor.rendererClassName(),
            provider.getClass()
                .getName(),
            failure);
    }

    @Override
    public String exportFileStem(String subjectId) {
        MultiblockEffectProvider provider = providersBySubjectId.get(subjectId);
        return provider == null ? subjectId
            : provider.descriptor()
                .exportFileStem();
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
}
