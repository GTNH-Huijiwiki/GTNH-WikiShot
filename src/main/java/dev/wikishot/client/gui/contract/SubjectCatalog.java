package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable catalog snapshot suitable for filtering without touching live entities. */
public final class SubjectCatalog {

    public final long revision;
    public final List<RenderSubjectDescriptor> entries;

    public SubjectCatalog(long revision, List<RenderSubjectDescriptor> entries) {
        if (revision < 0L) throw new IllegalArgumentException("Catalog revision cannot be negative");
        if (entries == null) throw new IllegalArgumentException("Catalog entries are required");
        this.revision = revision;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
    }
}
