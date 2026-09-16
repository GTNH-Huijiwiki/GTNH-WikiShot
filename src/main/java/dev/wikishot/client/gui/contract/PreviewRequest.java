package dev.wikishot.client.gui.contract;

/** Immutable UI snapshot. A scheduler may discard its result when a newer revision exists. */
public final class PreviewRequest {

    public final long revision;
    public final String moduleId;
    public final String subjectId;
    public final CameraInteractionState camera;
    public final OutputSettings output;
    public final PreviewQualityPolicy quality;

    public PreviewRequest(long revision, String moduleId, String subjectId, CameraInteractionState camera,
        OutputSettings output, PreviewQualityPolicy quality) {
        if (revision < 0L) throw new IllegalArgumentException("Preview revision cannot be negative");
        this.revision = revision;
        this.moduleId = Contracts.requireIdentifier(moduleId, "preview module id");
        this.subjectId = Contracts.requireText(subjectId, "preview subject id");
        if (camera == null || output == null || quality == null) {
            throw new IllegalArgumentException("Preview camera, output and quality are required");
        }
        this.camera = camera;
        this.output = output;
        this.quality = quality;
    }

    public int renderWidth() {
        return quality.previewWidth(output);
    }

    public int renderHeight() {
        return quality.previewHeight(output);
    }
}
