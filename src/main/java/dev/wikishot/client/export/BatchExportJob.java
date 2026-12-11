package dev.wikishot.client.export;

import java.io.File;

import dev.wikishot.client.gui.contract.ExportRequest;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;

/** One immutable render request plus mutable execution status owned by the shared queue. */
public final class BatchExportJob {

    public enum Source {
        GUI,
        COMMAND
    }

    public enum State {
        WAITING,
        RUNNING,
        SUCCEEDED,
        FAILED
    }

    /** A fully planned job. Its queue ID is assigned when the whole submission is accepted. */
    public static final class Entry {

        final ExportRequest request;
        private final String displayName;
        private final RenderSubjectDescriptor dumpSubject;

        public Entry(ExportRequest request, String displayName) {
            this(request, displayName, null);
        }

        static Entry forDump(ExportRequest request, RenderSubjectDescriptor subject) {
            if (subject == null || request == null || !subject.id.equals(request.subjectId)) {
                throw new IllegalArgumentException("Dump subject metadata does not match the export request");
            }
            return new Entry(request, subject.displayName(), subject);
        }

        private Entry(ExportRequest request, String displayName, RenderSubjectDescriptor dumpSubject) {
            if (request == null) throw new IllegalArgumentException("Batch request is required");
            this.request = request;
            this.displayName = displayName;
            this.dumpSubject = dumpSubject;
        }
    }

    public final long id;
    /** The queue and reports need only this lightweight description, even after a job finishes. */
    public final ExportRequest request;
    private ExportRequest renderRequest;
    public final String displayName;
    public final Source source;
    public final boolean dumpIndexEntry;
    public final String implementationClass;
    public final String englishName;
    public final String chineseName;
    private State state = State.WAITING;
    private File output;
    private String error = "";
    private long elapsedNanos;

    BatchExportJob(long id, Entry entry, Source source, RenderModule module) {
        this.id = id;
        renderRequest = module == null ? entry.request : entry.request.freezeSubject(module);
        this.request = renderRequest.withoutSessionSource();
        this.displayName = entry.displayName == null || entry.displayName.trim()
            .isEmpty() ? request.subjectId : entry.displayName.trim();
        this.source = source;
        RenderSubjectDescriptor dumpSubject = entry.dumpSubject;
        dumpIndexEntry = dumpSubject != null;
        implementationClass = dumpSubject == null ? "" : dumpSubject.implementationClass;
        englishName = dumpSubject == null ? "" : dumpSubject.englishName;
        chineseName = dumpSubject == null ? "" : dumpSubject.chineseName;
    }

    ExportRequest renderRequest() {
        return renderRequest;
    }

    public State state() {
        return state;
    }

    public File output() {
        return output;
    }

    public String error() {
        return error;
    }

    public long elapsedNanos() {
        return elapsedNanos;
    }

    void running() {
        state = State.RUNNING;
        output = null;
        error = "";
        elapsedNanos = 0L;
    }

    void complete(ExportResult result) {
        elapsedNanos = result.elapsedNanos;
        if (result.success) {
            renderRequest = null;
            state = State.SUCCEEDED;
            output = result.output;
            error = "";
        } else {
            state = State.FAILED;
            output = null;
            error = result.message;
        }
    }

    void retry() {
        if (state == State.FAILED) {
            state = State.WAITING;
            error = "";
            elapsedNanos = 0L;
        }
    }
}
