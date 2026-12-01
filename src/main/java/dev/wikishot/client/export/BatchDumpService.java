package dev.wikishot.client.export;

import java.util.ArrayList;
import java.util.HashSet;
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
        if (module == null || subjects == null
            || camera == null
            || output == null
            || format == null
            || source == null) {
            throw new IllegalArgumentException("Batch dump parameters are required");
        }
        BatchExportController queue = BatchExportController.INSTANCE;
        List<BatchExportJob> existing = queue.snapshot();
        List<RenderSubjectDescriptor> additions = new ArrayList<>();
        List<ExportRequest> requests = new ArrayList<>();
        Set<String> seenSubjects = new HashSet<>();
        int matched = 0;
        int duplicates = 0;
        boolean usesStructureWebp = format != ExportFormat.PNG && module.supportsStructureExport();
        for (RenderSubjectDescriptor subject : subjects) {
            matched++;
            Map<String, String> subjectParameters = module.subjectParameters(subject.id)
                .values();
            ExportRequest request = new ExportRequest(
                module.descriptor().id,
                subject.id,
                camera,
                output,
                subjectParameters,
                format);
            if (!seenSubjects.add(subject.id)) {
                duplicates++;
                continue;
            }
            for (ExportRequest variant : request.variants(module)) {
                if (contains(existing, variant, usesStructureWebp)) {
                    duplicates++;
                } else {
                    additions.add(subject);
                    requests.add(variant);
                }
            }
        }
        if (matched == 0) throw new IllegalArgumentException("Batch dump matched no subjects");
        int remaining = BatchExportController.MAX_JOBS - queue.size();
        if (additions.size() > remaining) {
            throw new IllegalStateException(
                "Batch dump needs " + additions.size() + " free queue slots, but only " + remaining + " remain");
        }
        for (int index = 0; index < additions.size(); index++) {
            queue.enqueueDump(requests.get(index), additions.get(index), source);
        }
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
        return left.moduleId.equals(right.moduleId) && left.subjectId.equals(right.subjectId)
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
