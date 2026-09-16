package dev.wikishot.client.gui.contract;

import java.util.Collections;
import java.util.List;

/** GUI-facing feature module. It owns subjects and framing policy, while render targets remain generic. */
public interface RenderModule {

    ModuleDescriptor descriptor();

    /** Returns metadata only; implementations must not instantiate every renderable object. */
    SubjectCatalog snapshotSubjects();

    /** Opens only the selected subject. Calls must remain on the Minecraft render thread. */
    RenderSubjectSession openSession(String subjectId) throws Exception;

    /** Suggested file stem before sanitization; the path policy adds extension and collision suffixes. */
    String exportFileStem(String subjectId);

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
