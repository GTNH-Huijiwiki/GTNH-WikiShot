package dev.wikishot.client.gui.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable export snapshot; it intentionally has no preview quality limits. */
public final class ExportRequest {

    public final String moduleId;
    public final String subjectId;
    public final CameraInteractionState camera;
    public final OutputSettings output;
    public final Map<String, String> subjectParameters;

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output) {
        this(moduleId, subjectId, camera, output, Collections.<String, String>emptyMap());
    }

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output,
        Map<String, String> subjectParameters) {
        this.moduleId = Contracts.requireIdentifier(moduleId, "export module id");
        this.subjectId = Contracts.requireText(subjectId, "export subject id");
        if (camera == null || output == null) {
            throw new IllegalArgumentException("Export camera and output are required");
        }
        this.camera = camera;
        this.output = output;
        if (subjectParameters == null || subjectParameters.isEmpty()) {
            this.subjectParameters = Collections.emptyMap();
        } else {
            Map<String, String> copied = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : subjectParameters.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                copied.put(entry.getKey(), entry.getValue());
            }
            this.subjectParameters = Collections.unmodifiableMap(copied);
        }
    }
}
