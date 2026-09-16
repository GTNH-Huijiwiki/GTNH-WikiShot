package dev.wikishot.client.gui.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lightweight searchable metadata. Creating the actual render subject is deliberately deferred. */
public final class RenderSubjectDescriptor {

    public final String id;
    public final String localizedName;
    public final String fallbackName;
    public final String modId;
    public final String implementationClass;
    public final String englishName;
    public final String chineseName;
    /** Changes when stable subject identity points at newly imported or otherwise replaced content. */
    public final long contentRevision;
    public final List<String> searchAliases;
    public final List<String> tags;

    public RenderSubjectDescriptor(String id, String localizedName, String fallbackName, String modId,
        String implementationClass, String englishName, String chineseName, List<String> searchAliases,
        List<String> tags) {
        this(
            id,
            localizedName,
            fallbackName,
            modId,
            implementationClass,
            englishName,
            chineseName,
            searchAliases,
            tags,
            0L);
    }

    public RenderSubjectDescriptor(String id, String localizedName, String fallbackName, String modId,
        String implementationClass, String englishName, String chineseName, List<String> searchAliases,
        List<String> tags, long contentRevision) {
        // Registry names are supplied by third-party 1.7.10 mods and are not guaranteed to follow
        // WikiShot's stricter internal identifier grammar.
        this.id = Contracts.requireText(id, "subject id");
        this.localizedName = Contracts.optionalText(localizedName);
        this.fallbackName = Contracts.requireText(fallbackName, "subject fallback name");
        this.modId = Contracts.optionalText(modId);
        this.implementationClass = Contracts.optionalText(implementationClass);
        this.englishName = Contracts.optionalText(englishName);
        this.chineseName = Contracts.optionalText(chineseName);
        if (contentRevision < 0L) throw new IllegalArgumentException("Subject content revision cannot be negative");
        this.contentRevision = contentRevision;
        this.searchAliases = immutableStrings(searchAliases);
        this.tags = immutableStrings(tags);
    }

    public String displayName() {
        return localizedName.isEmpty() ? fallbackName : localizedName;
    }

    private static List<String> immutableStrings(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> copy = new ArrayList<>();
        for (String value : values) {
            String normalized = Contracts.optionalText(value);
            if (!normalized.isEmpty()) copy.add(normalized);
        }
        return Collections.unmodifiableList(copy);
    }
}
