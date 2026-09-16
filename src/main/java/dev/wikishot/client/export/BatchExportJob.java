package dev.wikishot.client.export;

import java.io.File;

import dev.wikishot.client.gui.contract.ExportRequest;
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

    public final long id;
    public final ExportRequest request;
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

    BatchExportJob(long id, ExportRequest request, String displayName, Source source) {
        this(id, request, displayName, source, null);
    }

    BatchExportJob(long id, ExportRequest request, String displayName, Source source,
        RenderSubjectDescriptor dumpSubject) {
        this.id = id;
        this.request = request;
        this.displayName = displayName == null || displayName.trim()
            .isEmpty() ? request.subjectId : displayName.trim();
        this.source = source;
        dumpIndexEntry = dumpSubject != null;
        implementationClass = dumpSubject == null ? "" : dumpSubject.implementationClass;
        englishName = dumpSubject == null ? "" : dumpSubject.englishName;
        chineseName = dumpSubject == null ? "" : dumpSubject.chineseName;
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
