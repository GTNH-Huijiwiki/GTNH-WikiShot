package dev.wikishot.client.gui.contract;

import java.util.Locale;

/**
 * Shared subject matching for the GUI catalog and command-driven batch dumps.
 *
 * <p>
 * Every module's search box reaches this one method, so a match rule added here covers GT multiblocks,
 * entities, entity variants and imported regions alike. Nothing in the GUI branches on module id.
 * </p>
 */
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
            if (term.isEmpty()) continue;
            if (haystack.contains(term)) continue;
            // Additive only. A term that already matched is never re-examined, and a term that matches
            // neither way still rejects the subject, so term semantics, AND-ing and result order are
            // unchanged -- this can only widen what counts as a hit. See PinyinSearch for the optional
            // hook and its fallback.
            if (PinyinSearch.matches(subject, term)) continue;
            return false;
        }
        return true;
    }

    private static String normalize(String value) {
        return value == null ? ""
            : value.trim()
                .toLowerCase(Locale.ROOT);
    }
}
