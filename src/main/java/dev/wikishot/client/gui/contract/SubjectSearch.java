package dev.wikishot.client.gui.contract;

import java.util.Locale;

/** Shared subject matching for the GUI catalog and command-driven batch dumps. */
public final class SubjectSearch {

    private SubjectSearch() {}

    public static boolean matches(RenderSubjectDescriptor subject, String query) {
        String[] terms = normalize(query).split("\\s+");
        StringBuilder searchable = new StringBuilder().append(subject.displayName())
            .append(' ')
            .append(subject.fallbackName)
            .append(' ')
            .append(subject.id)
            .append(' ')
            .append(subject.modId)
            .append(' ')
            .append(subject.implementationClass);
        for (String alias : subject.searchAliases) searchable.append(' ')
            .append(alias);
        for (String tag : subject.tags) searchable.append(' ')
            .append(tag);
        String haystack = normalize(searchable.toString());
        for (String term : terms) {
            if (!term.isEmpty() && !haystack.contains(term)) return false;
        }
        return true;
    }

    private static String normalize(String value) {
        return value == null ? ""
            : value.trim()
                .toLowerCase(Locale.ROOT);
    }
}
