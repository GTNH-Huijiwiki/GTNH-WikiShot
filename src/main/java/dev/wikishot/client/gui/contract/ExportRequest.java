package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable export snapshot; it intentionally has no preview quality limits. */
public final class ExportRequest {

    public final String moduleId;
    public final String subjectId;
    public final CameraInteractionState camera;
    public final OutputSettings output;
    public final Map<String, String> subjectParameters;
    public final ExportFormat format;
    /** Appended to the module's file stem; empty for ordinary exports. */
    public final String fileSuffix;

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output) {
        this(moduleId, subjectId, camera, output, Collections.<String, String>emptyMap());
    }

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output,
        Map<String, String> subjectParameters) {
        this(moduleId, subjectId, camera, output, subjectParameters, ExportFormat.PNG);
    }

    public ExportRequest(String moduleId, String subjectId, CameraInteractionState camera, OutputSettings output,
        Map<String, String> subjectParameters, ExportFormat format) {
        if (format == null) throw new IllegalArgumentException("Export format is required");
        this.format = format;
        this.fileSuffix = "";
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

    private ExportRequest(ExportRequest source, String fileSuffix) {
        moduleId = source.moduleId;
        subjectId = source.subjectId;
        camera = source.camera;
        output = source.output;
        subjectParameters = source.subjectParameters;
        format = source.format;
        this.fileSuffix = fileSuffix == null ? "" : fileSuffix;
    }

    public ExportRequest withFileSuffix(String suffix) {
        return new ExportRequest(this, suffix);
    }

    /** The requests that actually write files, in order; see {@link RenderModule#exportVariants}. */
    public List<ExportRequest> variants(RenderModule module) {
        List<ExportRequest> requests = new ArrayList<>();
        for (Map<String, String> parameters : module.exportVariants(subjectId, subjectParameters, format)) {
            requests.add(
                new ExportRequest(moduleId, subjectId, camera, output, parameters, format).withFileSuffix(fileSuffix));
        }
        return requests;
    }
}
