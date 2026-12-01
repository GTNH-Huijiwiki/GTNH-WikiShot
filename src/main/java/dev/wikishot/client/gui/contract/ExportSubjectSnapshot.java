package dev.wikishot.client.gui.contract;

import java.util.Objects;
import java.util.function.Supplier;

/** In-memory subject data retained by an export when the module's live selection can be replaced. */
public final class ExportSubjectSnapshot {

    final String contentKey;
    final String fileStem;
    final String displayName;
    private final Supplier<RenderSubjectSession> sessionSource;

    /** The lightweight key identifies this content and its rendering settings within the module. */
    public ExportSubjectSnapshot(String contentKey, String fileStem, String displayName,
        Supplier<RenderSubjectSession> sessionSource) {
        this.contentKey = Contracts.requireText(contentKey, "export content key");
        this.fileStem = Contracts.requireText(fileStem, "export file stem");
        this.displayName = Contracts.requireText(displayName, "export subject name");
        this.sessionSource = Objects.requireNonNull(sessionSource, "export session source");
    }

    private ExportSubjectSnapshot(ExportSubjectSnapshot source) {
        contentKey = source.contentKey;
        fileStem = source.fileStem;
        displayName = source.displayName;
        sessionSource = null;
    }

    public RenderSubjectSession openSession() {
        if (sessionSource == null) throw new IllegalStateException("Completed export has released its subject");
        return sessionSource.get();
    }

    ExportSubjectSnapshot withoutSessionSource() {
        return sessionSource == null ? this : new ExportSubjectSnapshot(this);
    }
}
