package dev.wikishot.client.export;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;

/** Converts a lightweight catalog selection into immutable queue entries without opening entity sessions. */
public final class BatchDumpService {

    public static final class Result {

        public final int matched;
        public final int queued;
        public final int skippedDuplicates;

        private Result(int matched, int queued, int skippedDuplicates) {
            this.matched = matched;
            this.queued = queued;
            this.skippedDuplicates = skippedDuplicates;
        }
    }

    private BatchDumpService() {}

    public static Result enqueue(RenderModule module, Iterable<RenderSubjectDescriptor> subjects,
        CameraInteractionState camera, OutputSettings output, BatchExportJob.Source source) {
        return enqueue(module, subjects, camera, output, ExportFormat.PNG, source);
    }

    public static Result enqueue(RenderModule module, Iterable<RenderSubjectDescriptor> subjects,
        CameraInteractionState camera, OutputSettings output, ExportFormat format, BatchExportJob.Source source) {
        return enqueueFormats(
            BatchExportController.INSTANCE,
            module,
            subjects,
            camera,
            output,
            Collections.singletonList(format),
            source);
    }

    public static Result enqueueFormats(BatchExportController queue, RenderModule module,
        Iterable<RenderSubjectDescriptor> subjects, CameraInteractionState camera, OutputSettings output,
        List<ExportFormat> formats, BatchExportJob.Source source) {
        if (queue == null || module == null
            || subjects == null
            || camera == null
            || output == null
            || formats == null
            || source == null) {
            throw new IllegalArgumentException("Batch dump parameters are required");
        }
        Set<ExportFormat> uniqueFormats = new LinkedHashSet<>(formats);
        if (uniqueFormats.isEmpty() || uniqueFormats.contains(null)) {
            throw new IllegalArgumentException("Batch dump requires at least one format and every format must be set");
        }
        List<BatchExportJob> existing = queue.snapshot();
        List<BatchExportJob.Entry> additions = new ArrayList<>();
        List<RenderSubjectDescriptor> selected = new ArrayList<>();
        Set<String> seenSubjects = new HashSet<>();
        int matched = 0;
        int duplicates = 0;
        for (RenderSubjectDescriptor subject : subjects) {
            matched++;
            if (seenSubjects.add(subject.id)) selected.add(subject);
            else duplicates++;
        }
        if (selected.isEmpty()) throw new IllegalArgumentException("Batch dump matched no subjects");
        String moduleId = module.descriptor().id;
        for (ExportFormat format : uniqueFormats) {
            boolean usesStructureWebp = format != ExportFormat.PNG && module.supportsStructureExport();
            for (RenderSubjectDescriptor subject : selected) {
                Map<String, String> parameters = module.subjectParameters(subject.id)
                    .values();
                ExportRequest request = new ExportRequest(moduleId, subject.id, camera, output, parameters, format);
                for (ExportRequest variant : request.variants(module)) {
                    if (contains(existing, variant, usesStructureWebp)) duplicates++;
                    else additions.add(BatchExportJob.Entry.forDump(variant, subject));
                }
            }
        }
        queue.enqueueAll(additions, source);
        return new Result(matched, additions.size(), duplicates);
    }

    private static boolean contains(List<BatchExportJob> jobs, ExportRequest request, boolean usesStructureWebp) {
        for (BatchExportJob job : jobs) {
            if ((!usesStructureWebp || job.request.output.fastStructureWebp == request.output.fastStructureWebp)
                && sameRequest(job.request, request)) return true;
        }
        return false;
    }

    private static boolean sameRequest(ExportRequest left, ExportRequest right) {
        return left.sameSubjectContent(right) && left.fileSuffix.equals(right.fileSuffix)
            && left.format == right.format
            && left.subjectParameters.equals(right.subjectParameters)
            && left.output.width == right.output.width
            && left.output.height == right.output.height
            && left.output.background.red == right.output.background.red
            && left.output.background.green == right.output.background.green
            && left.output.background.blue == right.output.background.blue
            && left.output.background.transparent == right.output.background.transparent
            && left.camera.projection == right.camera.projection
            && Float.compare(left.camera.azimuth, right.camera.azimuth) == 0
            && Float.compare(left.camera.elevation, right.camera.elevation) == 0
            && Float.compare(left.camera.roll, right.camera.roll) == 0
            && Double.compare(left.camera.orthographicScale, right.camera.orthographicScale) == 0
            && Double.compare(left.camera.perspectiveDistanceScale, right.camera.perspectiveDistanceScale) == 0
            && Float.compare(left.camera.fieldOfView, right.camera.fieldOfView) == 0
            && Double.compare(left.camera.targetOffsetX, right.camera.targetOffsetX) == 0
            && Double.compare(left.camera.targetOffsetY, right.camera.targetOffsetY) == 0
            && Double.compare(left.camera.targetOffsetZ, right.camera.targetOffsetZ) == 0
            && Double.compare(left.camera.screenOffsetX, right.camera.screenOffsetX) == 0
            && Double.compare(left.camera.screenOffsetY, right.camera.screenOffsetY) == 0;
    }
}
