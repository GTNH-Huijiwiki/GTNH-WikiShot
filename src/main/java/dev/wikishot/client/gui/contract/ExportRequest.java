package dev.wikishot.client.gui.contract;

/** Immutable export snapshot; it intentionally has no preview quality limits. */
public final class ExportRequest {

    public final String moduleId;
    public final String subjectId;
    public final CameraInteractionState camera;
    public final OutputSettings output;

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output) {
        this.moduleId = Contracts.requireIdentifier(moduleId, "export module id");
        this.subjectId = Contracts.requireText(subjectId, "export subject id");
        if (camera == null || output == null) {
            throw new IllegalArgumentException("Export camera and output are required");
        }
        this.camera = camera;
        this.output = output;
    }
}
