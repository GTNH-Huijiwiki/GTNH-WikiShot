package dev.wikishot.client.module;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;

import dev.wikishot.WikiShot;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ExportSubjectSnapshot;
import dev.wikishot.client.gui.contract.ModuleAction;
import dev.wikishot.client.gui.contract.ModuleActionDescriptor;
import dev.wikishot.client.gui.contract.ModuleActionResult;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectBrowserFeatures;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameters;
import dev.wikishot.client.selection.SelectionAnchorGrant;
import dev.wikishot.client.selection.SelectionWandGrant;
import dev.wikishot.selection.RegionSelection;
import dev.wikishot.selection.RegionSelectionService;

/** Region snapshot catalog, import actions and native static-block render sessions. */
public final class RegionRenderModule implements RenderModule {

    public static final String ID = "region_render";
    private static final String CURRENT_SUBJECT_ID = "current_region";

    /**
     * The one adjustable input this module publishes.
     *
     * <p>
     * A plain module parameter, which is why {@code GuiWikiShot} needs no change and has no idea the region
     * module has entities: it renders whatever the contract describes, exactly as it does for the multiblock
     * module's channel tiers.
     * </p>
     */
    static final String INCLUDE_ENTITIES_PARAMETER = "include_entities";
    static final String BEACON_BEAM_PARAMETER = "beacon_beam";

    @FunctionalInterface
    interface SessionFactory {

        RenderSubjectSession open(BlockScene scene, RegionLightingProfile lighting, boolean includeEntities);
    }

    private final SessionFactory sessions;
    private RegionSnapshot importedSnapshot;
    private RegionLightingProfile lighting = RegionLightingProfile.BRIGHT_STUDIO;
    private boolean includeEntities = true;
    private boolean beaconBeam;
    private BeaconBeamPlan beaconPlan = BeaconBeamPlan.empty();
    private long catalogRevision;
    private long importRevision;

    public RegionRenderModule() {
        this((scene, profile, entities) -> new RegionRenderSession(Minecraft.getMinecraft(), scene, profile, entities));
    }

    RegionRenderModule(SessionFactory sessions) {
        this.sessions = sessions;
    }

    @Override
    public ModuleDescriptor descriptor() {
        return new ModuleDescriptor(
            ID,
            I18n.format("gui.wikishot.module.region_render"),
            I18n.format("gui.wikishot.module.region_render.description"),
            ModuleDescriptor.PreviewCost.MODERATE);
    }

    @Override
    public SubjectCatalog snapshotSubjects() {
        if (importedSnapshot == null) return new SubjectCatalog(catalogRevision, Collections.emptyList());
        RegionSelection region = importedSnapshot.selection;
        String localized = regionName(importedSnapshot);
        String fallback = "Region dim " + region.dimensionId
            + " "
            + region.sizeX
            + "x"
            + region.sizeY
            + "x"
            + region.sizeZ;
        List<String> aliases = Arrays.asList(
            "region",
            "selection",
            "dimension " + region.dimensionId,
            region.minimum.toString(),
            region.maximum.toString());
        RenderSubjectDescriptor subject = new RenderSubjectDescriptor(
            CURRENT_SUBJECT_ID,
            localized,
            fallback,
            WikiShot.MODID,
            RegionSnapshot.class.getName(),
            fallback,
            localized,
            aliases,
            Arrays.asList("region", "selection", "blocks"),
            catalogRevision);
        return new SubjectCatalog(catalogRevision, Collections.singletonList(subject));
    }

    @Override
    public RenderSubjectSession openSession(String subjectId) {
        return openSession(subjectId, null);
    }

    @Override
    public RenderSubjectSession openSession(String subjectId, Map<String, String> parameterOverrides) {
        return captureExportSubject(subjectId, parameterOverrides).openSession();
    }

    @Override
    public ExportSubjectSnapshot captureExportSubject(String subjectId, Map<String, String> parameterOverrides) {
        RegionSnapshot snapshot = importedSnapshot;
        if (!CURRENT_SUBJECT_ID.equals(subjectId) || snapshot == null) {
            throw new IllegalArgumentException("Unknown imported region: " + subjectId);
        }
        boolean entities = booleanParameter(parameterOverrides, INCLUDE_ENTITIES_PARAMETER, includeEntities);
        BeaconBeamPlan beams = booleanParameter(parameterOverrides, BEACON_BEAM_PARAMETER, beaconBeam) ? beaconPlan
            : BeaconBeamPlan.empty();
        RegionLightingProfile profile = lighting;
        String key = importRevision + "/" + profile.id + "/entities=" + entities + "/beams=" + beams.supported();
        SessionFactory factory = sessions;
        return new ExportSubjectSnapshot(key, fileStem(snapshot.selection), regionName(snapshot), () -> {
            BlockScene scene = beams.supported() ? new BeaconBeamScene(snapshot, beams, BeaconBeamState.ON) : snapshot;
            return factory.open(scene, profile, entities);
        });
    }

    private static boolean booleanParameter(Map<String, String> overrides, String key, boolean fallback) {
        String value = overrides == null ? null : overrides.get(key);
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        return fallback;
    }

    private static String regionName(RegionSnapshot snapshot) {
        RegionSelection region = snapshot.selection;
        return I18n.format(
            "gui.wikishot.region.subject_snapshot",
            region.dimensionId,
            region.sizeX,
            region.sizeY,
            region.sizeZ,
            snapshot.nonAirBlocks);
    }

    /**
     * The entity switch, published only once a region has actually been imported.
     *
     * <p>
     * Offering it with no snapshot would be a control over nothing. Once there is one, the row is shown even for
     * a region that captured no entities, because "this picture has no entities in it" is worth being able to
     * read off the panel rather than inferring from an empty scene.
     * </p>
     */
    @Override
    public SubjectParameters subjectParameters(String subjectId) {
        if (!CURRENT_SUBJECT_ID.equals(subjectId) || importedSnapshot == null) {
            return SubjectParameters.empty(subjectId);
        }
        List<SubjectParameter> definitions = new java.util.ArrayList<>();
        SubjectParameter definition = SubjectParameter.bool(
            INCLUDE_ENTITIES_PARAMETER,
            I18n.format("gui.wikishot.region.parameter.include_entities"),
            I18n.format("gui.wikishot.region.parameter.include_entities.tooltip", importedSnapshot.entityCount),
            true);
        definitions.add(definition);
        Map<String, String> current = new LinkedHashMap<>();
        current.put(INCLUDE_ENTITIES_PARAMETER, Boolean.toString(includeEntities));
        if (beaconPlan.supported()) {
            definitions.add(
                SubjectParameter.bool(
                    BEACON_BEAM_PARAMETER,
                    I18n.format("gui.wikishot.region.parameter.beacon_beam"),
                    I18n.format(
                        "gui.wikishot.region.parameter.beacon_beam.tooltip",
                        beaconPlan.size(),
                        beaconPlan.blockedCount()),
                    false));
            current.put(BEACON_BEAM_PARAMETER, Boolean.toString(beaconBeam));
        }
        return new SubjectParameters(subjectId, catalogRevision, definitions, current);
    }

    @Override
    public ModuleActionResult applySubjectParameter(String subjectId, String parameterId, String value) {
        if (!CURRENT_SUBJECT_ID.equals(subjectId) || importedSnapshot == null) {
            return ModuleActionResult.failure("Unknown imported region: " + subjectId);
        }
        if (!INCLUDE_ENTITIES_PARAMETER.equals(parameterId) && !BEACON_BEAM_PARAMETER.equals(parameterId)) {
            return ModuleActionResult.failure("Unknown region parameter: " + parameterId);
        }
        boolean requested;
        if ("true".equalsIgnoreCase(value)) requested = true;
        else if ("false".equalsIgnoreCase(value)) requested = false;
        else return ModuleActionResult.failure("Not a boolean: " + value);
        if (BEACON_BEAM_PARAMETER.equals(parameterId)) {
            if (!beaconPlan.supported()) return ModuleActionResult.failure("Imported region contains no beacons");
            if (requested == beaconBeam) {
                return ModuleActionResult.success(I18n.format("gui.wikishot.region.parameter.unchanged"), false);
            }
            beaconBeam = requested;
            catalogRevision++;
            WikiShot.LOG.info(
                "Region beacon parameter changed: stage=parameter, enabled={}, beacons={}, covered={}, revision={}",
                beaconBeam,
                beaconPlan.size(),
                beaconPlan.blockedCount(),
                catalogRevision);
            return ModuleActionResult.success(
                I18n.format(
                    beaconBeam ? "gui.wikishot.region.parameter.beacon_beam.on"
                        : "gui.wikishot.region.parameter.beacon_beam.off"),
                true);
        }
        if (requested == includeEntities) {
            return ModuleActionResult
                .success(I18n.format("gui.wikishot.region.parameter.include_entities.unchanged"), false);
        }
        includeEntities = requested;
        // The catalog revision is the descriptor's content revision, so bumping it is what makes the GUI drop
        // the open session and build a new scene. Switching off rebuilds with no entities restored at all,
        // which is the blocks-and-TESRs scene this module produced before they existed.
        catalogRevision++;
        WikiShot.LOG.info(
            "Region entity parameter changed: stage=parameter, includeEntities={}, capturedEntities={}, revision={}",
            includeEntities,
            importedSnapshot.entityCount,
            catalogRevision);
        return ModuleActionResult.success(
            I18n.format(
                includeEntities ? "gui.wikishot.region.parameter.include_entities.on"
                    : "gui.wikishot.region.parameter.include_entities.off"),
            true);
    }

    @Override
    public ModuleActionResult resetSubjectParameters(String subjectId) {
        if (!CURRENT_SUBJECT_ID.equals(subjectId) || importedSnapshot == null) {
            return ModuleActionResult.failure("Unknown imported region: " + subjectId);
        }
        if (includeEntities && !beaconBeam) {
            return ModuleActionResult
                .success(I18n.format("gui.wikishot.region.parameter.include_entities.unchanged"), false);
        }
        includeEntities = true;
        beaconBeam = false;
        catalogRevision++;
        return ModuleActionResult.success(I18n.format("gui.wikishot.region.parameter.include_entities.on"), true);
    }

    @Override
    public String exportFileStem(String subjectId) {
        return importedSnapshot == null ? "region" : fileStem(importedSnapshot.selection);
    }

    private static String fileStem(RegionSelection region) {
        return "region-dim" + region.dimensionId
            + "-"
            + region.minimum.x
            + "_"
            + region.minimum.y
            + "_"
            + region.minimum.z
            + "-"
            + region.maximum.x
            + "_"
            + region.maximum.y
            + "_"
            + region.maximum.z;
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

    /**
     * Four actions, which is exactly the generic panel's fixed capacity. Keeping the anchor grant on this
     * contributor list is what lets {@code GuiWikiShot} render it without knowing anything about regions.
     */
    @Override
    public List<ModuleAction> moduleActions() {
        return Arrays.asList(
            new GiveWandAction(),
            new GiveAnchorAction(),
            new ImportSelectionAction(),
            new CycleLightingAction());
    }

    @Override
    public SubjectBrowserFeatures subjectBrowserFeatures() {
        return SubjectBrowserFeatures.NONE;
    }

    RegionSelection importedSelection() {
        return importedSnapshot == null ? null : importedSnapshot.selection;
    }

    void importSnapshot(RegionSnapshot snapshot) {
        BeaconBeamPlan beams = BeaconBeamAdapter.plan(snapshot);
        importedSnapshot = snapshot;
        beaconPlan = beams;
        beaconBeam = false;
        importRevision = ++catalogRevision;
    }

    private CameraPreset preset(String id, String translationKey, float azimuth, float elevation) {
        return new CameraPreset(
            ID + "." + id,
            ID,
            I18n.format(translationKey),
            CameraPreset.Source.BUILT_IN,
            CameraInteractionState.orthographic(azimuth, elevation));
    }

    private final class GiveWandAction implements ModuleAction {

        @Override
        public ModuleActionDescriptor descriptor() {
            return new ModuleActionDescriptor(
                "give_wand",
                I18n.format("gui.wikishot.region.give_wand"),
                I18n.format("gui.wikishot.region.give_wand.tooltip"));
        }

        @Override
        public boolean isEnabled() {
            return Minecraft.getMinecraft().thePlayer != null;
        }

        @Override
        public String disabledReason() {
            return I18n.format("gui.wikishot.region.no_world");
        }

        @Override
        public ModuleActionResult execute() {
            return SelectionWandGrant.request()
                ? ModuleActionResult.success(I18n.format("gui.wikishot.region.wand_requested"), false)
                : ModuleActionResult.failure(disabledReason());
        }
    }

    private final class GiveAnchorAction implements ModuleAction {

        @Override
        public ModuleActionDescriptor descriptor() {
            return new ModuleActionDescriptor(
                "give_anchor",
                I18n.format("gui.wikishot.region.give_anchor"),
                I18n.format("gui.wikishot.region.give_anchor.tooltip"));
        }

        @Override
        public boolean isEnabled() {
            return Minecraft.getMinecraft().thePlayer != null;
        }

        @Override
        public String disabledReason() {
            return I18n.format("gui.wikishot.region.no_world_anchor");
        }

        @Override
        public ModuleActionResult execute() {
            return SelectionAnchorGrant.request()
                ? ModuleActionResult.success(I18n.format("gui.wikishot.region.anchor_requested"), false)
                : ModuleActionResult.failure(disabledReason());
        }
    }

    private final class ImportSelectionAction implements ModuleAction {

        /** How long an armed confirmation stays valid; letting it lapse is the cancel path. */
        private static final long CONFIRM_WINDOW_NANOS = 15L * 1_000_000_000L;

        private RegionCostEstimate pendingEstimate;
        private long pendingArmedAtNanos;

        /** The live armed estimate, or null once it has expired. Expiry is the zero-allocation cancel. */
        private RegionCostEstimate armedEstimate() {
            if (pendingEstimate == null) return null;
            if (System.nanoTime() - pendingArmedAtNanos > CONFIRM_WINDOW_NANOS) {
                disarm("confirm-expired");
                return null;
            }
            return pendingEstimate;
        }

        private static String describe(RuntimeException failure) {
            String reason = failure.getMessage();
            return reason == null || reason.isEmpty() ? failure.getClass()
                .getSimpleName() : reason;
        }

        private void disarm(String reason) {
            if (pendingEstimate == null) return;
            WikiShot.LOG.info(
                "Region import confirmation dropped: stage=cancel, reason={}, size={}x{}x{}, volume={}",
                reason,
                pendingEstimate.sizeX,
                pendingEstimate.sizeY,
                pendingEstimate.sizeZ,
                pendingEstimate.volume);
            pendingEstimate = null;
        }

        /**
         * The generic action panel re-reads this every frame, so an armed confirmation can show itself through
         * the label and tooltip without GuiWikiShot knowing anything about regions.
         */
        @Override
        public ModuleActionDescriptor descriptor() {
            RegionCostEstimate armed = armedEstimate();
            if (armed == null) {
                return new ModuleActionDescriptor(
                    "import_selection",
                    I18n.format("gui.wikishot.region.import_selection"),
                    I18n.format("gui.wikishot.region.import_selection.tooltip"));
            }
            return new ModuleActionDescriptor(
                "import_selection",
                I18n.format("gui.wikishot.region.import_confirm"),
                I18n.format("gui.wikishot.region.import_confirm.tooltip", armed.summary()));
        }

        @Override
        public boolean isEnabled() {
            RegionSelection selection = RegionSelectionService.INSTANCE.selection();
            Minecraft minecraft = Minecraft.getMinecraft();
            return selection != null && minecraft.theWorld != null
                && selection.dimensionId == minecraft.theWorld.provider.dimensionId;
        }

        @Override
        public String disabledReason() {
            return I18n.format("gui.wikishot.region.no_selection");
        }

        @Override
        public ModuleActionResult execute() {
            RegionSelection selection = RegionSelectionService.INSTANCE.selection();
            if (!isEnabled() || selection == null) {
                disarm("selection-unavailable");
                return ModuleActionResult.failure(disabledReason());
            }

            RegionCostEstimate armed = armedEstimate();
            if (armed == null || !armed.matches(selection)) {
                // Nothing armed, or the selection moved since the estimate was taken: measure first.
                RegionCostEstimate estimate;
                try {
                    estimate = RegionPreflight.estimate(Minecraft.getMinecraft().theWorld, selection);
                } catch (RegionBudgetExceededException overBudget) {
                    // A hard limit: the request is well-formed but too large, and the user can act on that.
                    disarm("preflight-rejected");
                    WikiShot.LOG.warn(
                        "Region import rejected: stage=reject-hard, dimension={}, min={}, max={}, size={}x{}x{}, "
                            + "volume={}, reason={}",
                        selection.dimensionId,
                        selection.minimum,
                        selection.maximum,
                        selection.sizeX,
                        selection.sizeY,
                        selection.sizeZ,
                        selection.volume,
                        overBudget.getMessage());
                    return ModuleActionResult
                        .failure(I18n.format("gui.wikishot.region.import_rejected", describe(overBudget)));
                } catch (RuntimeException failure) {
                    // Anything else: unloaded chunks, an invalid Y span, a misbehaving block. Telling the user
                    // to shrink a selection that was never too large would be wrong.
                    disarm("preflight-failed");
                    WikiShot.LOG.error(
                        "Region import preflight failed: stage=preflight-failed, dimension={}, min={}, max={}, "
                            + "size={}x{}x{}, volume={}",
                        selection.dimensionId,
                        selection.minimum,
                        selection.maximum,
                        selection.sizeX,
                        selection.sizeY,
                        selection.sizeZ,
                        selection.volume,
                        failure);
                    return ModuleActionResult
                        .failure(I18n.format("gui.wikishot.region.import_failed", describe(failure)));
                }
                List<String> breaches = RegionBudget.softLimitBreaches(estimate);
                if (!breaches.isEmpty()) {
                    pendingEstimate = estimate;
                    pendingArmedAtNanos = System.nanoTime();
                    WikiShot.LOG.info(
                        "Region import awaiting confirmation: stage=await-confirm, size={}x{}x{}, volume={}, "
                            + "nonAir={}, tileEntities={}, breaches={}",
                        estimate.sizeX,
                        estimate.sizeY,
                        estimate.sizeZ,
                        estimate.volume,
                        estimate.nonAirBlocks,
                        estimate.tileEntities,
                        breaches);
                    return ModuleActionResult.failure(
                        I18n.format(
                            "gui.wikishot.region.import_over_budget",
                            estimate.summary(),
                            String.join("; ", breaches)));
                }
                // Inside every soft budget: import without asking.
                pendingEstimate = null;
            } else {
                WikiShot.LOG.info(
                    "Region import confirmed: stage=confirm, size={}x{}x{}, volume={}, nonAir={}, tileEntities={}",
                    armed.sizeX,
                    armed.sizeY,
                    armed.sizeZ,
                    armed.volume,
                    armed.nonAirBlocks,
                    armed.tileEntities);
                pendingEstimate = null;
            }

            RegionSnapshot candidate;
            try {
                candidate = RegionSnapshot.capture(Minecraft.getMinecraft().theWorld, selection);
            } catch (RuntimeException failure) {
                WikiShot.LOG.error(
                    "Region snapshot import failed: stage=capture, dimension={}, min={}, max={}, size={}x{}x{}, volume={}",
                    selection.dimensionId,
                    selection.minimum,
                    selection.maximum,
                    selection.sizeX,
                    selection.sizeY,
                    selection.sizeZ,
                    selection.volume,
                    failure);
                String reason = failure.getMessage();
                return ModuleActionResult.failure(
                    I18n.format(
                        "gui.wikishot.region.import_failed",
                        reason == null || reason.isEmpty() ? failure.getClass()
                            .getSimpleName() : reason));
            }
            importSnapshot(candidate);
            WikiShot.LOG.info(
                "Region snapshot imported into GUI catalog: stage=capture, revision={}, dimension={}, min={}, max={}, size={}x{}x{}, "
                    + "volume={}, nonAir={}, anchors={}, extendedMetadata={}, maxMetadata={}, entities={}, "
                    + "entitiesSkipped={}, snapshotMs={}",
                catalogRevision,
                selection.dimensionId,
                selection.minimum,
                selection.maximum,
                selection.sizeX,
                selection.sizeY,
                selection.sizeZ,
                selection.volume,
                candidate.nonAirBlocks,
                candidate.anchorBlocks,
                candidate.extendedMetadataBlocks,
                candidate.maximumMetadata,
                candidate.entityCount,
                candidate.entityCaptureFailures,
                String.format(java.util.Locale.ROOT, "%.3f", candidate.captureNanos / 1_000_000.0D));
            return ModuleActionResult.success(
                I18n.format(
                    "gui.wikishot.region.imported_snapshot",
                    selection.sizeX,
                    selection.sizeY,
                    selection.sizeZ,
                    candidate.nonAirBlocks,
                    String.format(java.util.Locale.ROOT, "%.1f", candidate.captureNanos / 1_000_000.0D)),
                true);
        }
    }

    private final class CycleLightingAction implements ModuleAction {

        @Override
        public ModuleActionDescriptor descriptor() {
            return new ModuleActionDescriptor(
                "cycle_lighting",
                I18n.format("gui.wikishot.region.lighting.button", I18n.format(lighting.translationKey)),
                I18n.format("gui.wikishot.region.lighting.tooltip"));
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String disabledReason() {
            return "";
        }

        @Override
        public ModuleActionResult execute() {
            lighting = lighting.next();
            catalogRevision++;
            WikiShot.LOG.info(
                "Region lighting profile selected: id={}, nativeLightmap={}, smoothAO={}",
                lighting.id,
                lighting.nativeLightmap,
                lighting.forceSmoothAmbientOcclusion);
            return ModuleActionResult.success(
                I18n.format("gui.wikishot.region.lighting.selected", I18n.format(lighting.translationKey)),
                true);
        }
    }
}
