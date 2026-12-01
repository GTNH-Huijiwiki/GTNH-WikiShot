package dev.wikishot.client.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.google.gson.Gson;

import dev.wikishot.client.gui.contract.BackgroundSettings;
import dev.wikishot.client.gui.contract.CameraInteractionState;
import dev.wikishot.client.gui.contract.CameraPreset;
import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.ExportSubjectSnapshot;
import dev.wikishot.client.gui.contract.ModuleDescriptor;
import dev.wikishot.client.gui.contract.OutputSettings;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.RenderSubjectSession;
import dev.wikishot.client.gui.contract.SubjectCatalog;
import dev.wikishot.client.gui.contract.SubjectParameter;
import dev.wikishot.client.gui.contract.SubjectParameters;

class BatchSubmissionTest {

    private final RenderModule module = new TwoMachines();
    private final BatchExportController queue = new BatchExportController(id -> module);

    @Test
    void invalidParameterOnSecondSubjectRejectsTheWholeEntry() {
        AutorunJob.Entry entry = new Gson()
            .fromJson("{\"select\":[\"all\"],\"parameters\":{\"active\":\"true\"}}", AutorunJob.Entry.class);
        IllegalArgumentException error = assertThrows(
            IllegalArgumentException.class,
            () -> AutorunController.enqueue(queue, module, entry));
        assertTrue(
            error.getMessage()
                .contains("second"));
        assertEquals(0, queue.size());

        AutorunJob.Entry retry = new Gson()
            .fromJson("{\"select\":[\"id\",\"first\"],\"parameters\":{\"active\":\"true\"}}", AutorunJob.Entry.class);
        AutorunController.enqueue(queue, module, retry);
        BatchExportJob accepted = queue.snapshot()
            .get(0);
        assertEquals(1L, accepted.id);
        assertEquals("true", accepted.request.subjectParameters.get("active"));
    }

    @Test
    void insufficientCapacityPreservesTheQueueAndNextId() {
        ExportRequest request = new ExportRequest(
            "test",
            "first",
            module.defaultCamera(),
            new OutputSettings(32, 32, BackgroundSettings.transparent()));
        BatchExportJob original = queue.enqueue(request, "original", BatchExportJob.Source.GUI);
        List<BatchExportJob.Entry> tooMany = Collections
            .nCopies(BatchExportController.MAX_JOBS, new BatchExportJob.Entry(request, "another"));
        assertThrows(IllegalStateException.class, () -> queue.enqueueAll(tooMany, BatchExportJob.Source.GUI));
        assertEquals(Collections.singletonList(original), queue.snapshot());
        assertEquals(original.id + 1, queue.enqueue(request, "retry", BatchExportJob.Source.GUI).id);
    }

    @Test
    void multiFormatSelectionMustFitInTheQueueAsAWhole() {
        List<RenderSubjectDescriptor> subjects = new ArrayList<>();
        for (int i = 0; i <= BatchExportController.MAX_JOBS / 2; i++) {
            subjects.add(TwoMachines.subject("machine-" + i));
        }
        assertThrows(
            IllegalStateException.class,
            () -> dump(subjects, Arrays.asList(ExportFormat.PNG, ExportFormat.WEBP)));
        assertEquals(0, queue.size());
        assertEquals(1, dump(subjects.subList(0, 1), Collections.singletonList(ExportFormat.PNG)).queued);
        assertEquals(
            1L,
            queue.snapshot()
                .get(0).id);
    }

    @Test
    void repeatedFormatsPreserveFirstOccurrenceAndEachRequestIsQueuedOnce() {
        List<RenderSubjectDescriptor> subjects = Collections.singletonList(TwoMachines.subject("first"));
        assertThrows(IllegalArgumentException.class, () -> dump(subjects, Arrays.asList(ExportFormat.PNG, null)));
        List<ExportFormat> formats = Arrays.asList(ExportFormat.WEBP, ExportFormat.PNG, ExportFormat.WEBP);
        assertEquals(2, dump(subjects, formats).queued);
        List<BatchExportJob> jobs = queue.snapshot();
        assertEquals(1L, jobs.get(0).id);
        assertEquals(ExportFormat.WEBP, jobs.get(0).request.format);
        assertEquals(ExportFormat.PNG, jobs.get(1).request.format);
        assertEquals(2, dump(subjects, formats).skippedDuplicates);
        assertEquals(2, queue.size());
    }

    private BatchDumpService.Result dump(List<RenderSubjectDescriptor> subjects, List<ExportFormat> formats) {
        return BatchDumpService.enqueueFormats(
            queue,
            module,
            subjects,
            module.defaultCamera(),
            new OutputSettings(32, 32, BackgroundSettings.transparent()),
            formats,
            BatchExportJob.Source.COMMAND);
    }

    @Test
    void directlyQueuedSubjectsStayFrozenForRetriesAndReleaseTheirSceneOnSuccess() {
        MutableSelection selection = new MutableSelection();
        BatchExportController exports = new BatchExportController(id -> selection);
        ExportRequest request = new ExportRequest(
            "test",
            "current",
            selection.defaultCamera(),
            new OutputSettings(32, 32, BackgroundSettings.transparent()));
        BatchExportJob job = exports.enqueue(request, "selected A", BatchExportJob.Source.GUI);
        ExportRequest frozen = job.renderRequest();
        selection.current = "B";
        job.running();
        job.complete(ExportResult.failure("retry", 0));
        assertEquals(1, exports.retryFailed());
        assertSame(frozen, job.renderRequest());
        assertEquals("A", frozen.exportFileStem(selection));

        job.running();
        job.complete(ExportResult.pictureSuccess(ExportFiles.written("A", new File("A.png"), null), 0));
        assertNull(job.renderRequest());
        assertTrue(job.request.sameSubjectContent(frozen));
        assertEquals("A", job.request.subjectLabel(selection));
    }

    @Test
    void dumpQueuesAReplacementSelectionEvenWithTheSameCatalogId() {
        MutableSelection selection = new MutableSelection();
        BatchExportController exports = new BatchExportController(id -> selection);
        List<RenderSubjectDescriptor> subjects = Collections.singletonList(TwoMachines.subject("current"));
        List<ExportFormat> formats = Collections.singletonList(ExportFormat.PNG);
        OutputSettings output = new OutputSettings(32, 32, BackgroundSettings.transparent());
        Supplier<BatchDumpService.Result> submit = () -> BatchDumpService.enqueueFormats(
            exports,
            selection,
            subjects,
            selection.defaultCamera(),
            output,
            formats,
            BatchExportJob.Source.COMMAND);
        assertEquals(1, submit.get().queued);
        selection.current = "B";
        assertEquals(1, submit.get().queued);
        assertEquals(1, submit.get().skippedDuplicates);
        assertEquals(2, exports.size());
    }

    private static final class MutableSelection extends TwoMachines {

        String current = "A";

        @Override
        public ExportSubjectSnapshot captureExportSubject(String id, Map<String, String> parameters) {
            return new ExportSubjectSnapshot(current, current, current, () -> openSession(id));
        }
    }

    private static class TwoMachines implements RenderModule {

        @Override
        public ModuleDescriptor descriptor() {
            return new ModuleDescriptor("test", "Test", "", ModuleDescriptor.PreviewCost.LIGHT);
        }

        @Override
        public SubjectCatalog snapshotSubjects() {
            return new SubjectCatalog(1, Arrays.asList(subject("first"), subject("second")));
        }

        private static RenderSubjectDescriptor subject(String id) {
            return new RenderSubjectDescriptor(id, id, id, "test", "", "", "", null, null);
        }

        @Override
        public SubjectParameters subjectParameters(String id) {
            if (!id.equals("first")) return SubjectParameters.empty(id);
            return new SubjectParameters(
                id,
                1,
                Collections.singletonList(SubjectParameter.bool("active", "Active", "", false)),
                null);
        }

        @Override
        public CameraInteractionState defaultCamera() {
            return CameraInteractionState.orthographic(0, 0);
        }

        @Override
        public List<CameraPreset> builtInCameraPresets() {
            return Collections.emptyList();
        }

        @Override
        public String exportFileStem(String id) {
            return id;
        }

        @Override
        public RenderSubjectSession openSession(String id) {
            throw new AssertionError("Submitting jobs must not open a render session");
        }
    }
}
