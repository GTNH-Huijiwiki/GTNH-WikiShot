package dev.wikishot.client.gui.contract;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** GUI-facing feature module. It owns subjects and framing policy, while render targets remain generic. */
public interface RenderModule {

    ModuleDescriptor descriptor();

    /** Returns metadata only; implementations must not instantiate every renderable object. */
    SubjectCatalog snapshotSubjects();

    /** Opens only the selected subject. Calls must remain on the Minecraft render thread. */
    RenderSubjectSession openSession(String subjectId) throws Exception;

    /**
     * Opens the selected subject using an explicit snapshot of parameter values instead of the module's live GUI
     * selection.
     *
     * <p>
     * Queued exports call this overload so multiple jobs for the same subject with different presets render their
     * own snapshotted state without mutating the live preview.
     * </p>
     */
    default RenderSubjectSession openSession(String subjectId, Map<String, String> parameterOverrides)
        throws Exception {
        return openSession(subjectId);
    }

    /** Retains replaceable content for a later export. Registry-backed subjects can be opened directly by ID. */
    default ExportSubjectSnapshot captureExportSubject(String subjectId, Map<String, String> parameterOverrides) {
        return null;
    }

    /** Suggested file stem before sanitization; the path policy adds extension and collision suffixes. */
    String exportFileStem(String subjectId);

    /**
     * The key of the item that stands for a subject, as GTNH-Dumper writes item keys, or {@code null} when no one item
     * does. A catalog lists it so that a page about the item can find the subject's exports.
     */
    default String subjectItemKey(String subjectId) {
        return null;
    }

    /**
     * Whether a picture of this build shows the subject working, so that an export also looks for movement in it and
     * writes an animation when there is some.
     */
    default boolean showsRunning(String subjectId, Map<String, String> parameterOverrides) {
        return false;
    }

    /** Whether a subject is fully described by its identifier and parameters, so a queued export may be reused. */
    default boolean reusableExports() {
        return false;
    }

    /**
     * Does whatever {@link #subjectParameters} needs before it can list every parameter of a subject, for callers
     * that set parameters without having previewed the subject. Needs a loaded client world.
     */
    default void prepareSubject(String subjectId) {}

    /** Suggested file stem computed from an explicit parameter snapshot (used by queued exports). */
    default String exportFileStem(String subjectId, Map<String, String> parameterOverrides) {
        return exportFileStem(subjectId);
    }

    /**
     * Whether this module's subjects are block structures, so that its sessions answer
     * {@link RenderSubjectSession#structureCapture()}. Answered per module so the GUI can offer structure export
     * without opening a subject.
     */
    default boolean supportsStructureExport() {
        return false;
    }

    /**
     * The parameter snapshots one export of a subject stands for, each of which writes its own file. A module whose
     * subjects come in several builds that a page shows side by side answers with one snapshot per build; every
     * other module answers with the snapshot it was given.
     */
    default List<Map<String, String>> exportVariants(String subjectId, Map<String, String> parameters,
        ExportFormat format) {
        return Collections.singletonList(parameters);
    }

    CameraInteractionState defaultCamera();

    /** Built-in presets are immutable and must use {@link CameraPreset.Source#BUILT_IN}. */
    List<CameraPreset> builtInCameraPresets();

    /** Browser features are opt-in so modules do not show irrelevant favorite/filter controls. */
    default SubjectBrowserFeatures subjectBrowserFeatures() {
        return SubjectBrowserFeatures.RECENT_ONLY;
    }

    /** Module-specific import/acquisition actions rendered by the generic GUI. */
    default List<ModuleAction> moduleActions() {
        return Collections.emptyList();
    }

    /**
     * Adjustable inputs for one subject, or an empty set when the subject has none.
     *
     * <p>
     * Must be cheap and side-effect free: the GUI calls it every frame. A module that needs work to answer it
     * caches the answer itself.
     * </p>
     */
    default SubjectParameters subjectParameters(String subjectId) {
        return SubjectParameters.empty(subjectId);
    }

    /**
     * Applies one new parameter value.
     *
     * <p>
     * A module that changes what a subject renders must also advance that subject's
     * {@link RenderSubjectDescriptor#contentRevision} and return {@code refreshSubjects}, because that pair is
     * what makes the GUI close the open session and open a new one. Returning success without doing both leaves
     * the user looking at the previous structure.
     * </p>
     */
    default ModuleActionResult applySubjectParameter(String subjectId, String parameterId, String value) {
        return ModuleActionResult.failure("This module has no adjustable subject parameters");
    }

    /** Restores every parameter of one subject to its declared default; same refresh contract as apply. */
    default ModuleActionResult resetSubjectParameters(String subjectId) {
        return ModuleActionResult.failure("This module has no adjustable subject parameters");
    }
}
