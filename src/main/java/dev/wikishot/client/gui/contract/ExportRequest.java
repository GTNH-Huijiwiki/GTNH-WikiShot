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
    private final ExportSubjectSnapshot capturedSubject;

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
        this.capturedSubject = null;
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

    private ExportRequest(ExportRequest source, String fileSuffix, ExportSubjectSnapshot capturedSubject) {
        moduleId = source.moduleId;
        subjectId = source.subjectId;
        camera = source.camera;
        output = source.output;
        subjectParameters = source.subjectParameters;
        format = source.format;
        this.fileSuffix = fileSuffix == null ? "" : fileSuffix;
        this.capturedSubject = capturedSubject;
    }

    public ExportRequest withFileSuffix(String suffix) {
        return new ExportRequest(this, suffix, capturedSubject);
    }

    /** Captures a concrete export on the selection thread, without allocating a render session. */
    public ExportRequest freezeSubject(RenderModule module) {
        if (capturedSubject != null) return this;
        ExportSubjectSnapshot captured = module.captureExportSubject(subjectId, subjectParameters);
        return captured == null ? this : new ExportRequest(this, fileSuffix, captured);
    }

    public boolean hasFrozenSubject() {
        return capturedSubject != null;
    }

    public RenderSubjectSession openSession(RenderModule module) throws Exception {
        return capturedSubject == null ? module.openSession(subjectId, subjectParameters)
            : capturedSubject.openSession();
    }

    public String exportFileStem(RenderModule module) {
        return capturedSubject == null ? module.exportFileStem(subjectId, subjectParameters) : capturedSubject.fileStem;
    }

    public String subjectLabel(RenderModule module) {
        if (capturedSubject != null) return capturedSubject.displayName;
        for (RenderSubjectDescriptor subject : module.snapshotSubjects().entries) {
            if (subject.id.equals(subjectId)) return subject.displayName();
        }
        return subjectId;
    }

    /** Also distinguishes two imports exposed under the same catalog ID. */
    public boolean sameSubjectContent(ExportRequest other) {
        if (!moduleId.equals(other.moduleId) || !subjectId.equals(other.subjectId)) return false;
        if (capturedSubject == null || other.capturedSubject == null) return capturedSubject == other.capturedSubject;
        return capturedSubject.contentKey.equals(other.capturedSubject.contentKey);
    }

    /** A completed queue row needs only identity and metadata for duplicate detection and reports. */
    public ExportRequest withoutSessionSource() {
        if (capturedSubject == null) return this;
        ExportSubjectSnapshot archived = capturedSubject.withoutSessionSource();
        return archived == capturedSubject ? this : new ExportRequest(this, fileSuffix, archived);
    }

    /** The requests that actually write files, in order; see {@link RenderModule#exportVariants}. */
    public List<ExportRequest> variants(RenderModule module) {
        List<ExportRequest> requests = new ArrayList<>();
        for (Map<String, String> parameters : module.exportVariants(subjectId, subjectParameters, format)) {
            ExportRequest variant = subjectParameters.equals(parameters) ? this
                : new ExportRequest(moduleId, subjectId, camera, output, parameters, format).withFileSuffix(fileSuffix);
            requests.add(variant.freezeSubject(module));
        }
        return requests;
    }
}
