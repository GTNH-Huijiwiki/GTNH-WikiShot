package dev.wikishot.client.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectSearch;

/** The {@code <all|mod <modId>|id <subjectId...>|search <query...>>} tail shared by batch selections. */
public final class BatchSubjectSelection {

    private static final String USAGE = "Selection must be: all | mod <modId> | id <subjectId...> | search <query...>";

    private BatchSubjectSelection() {}

    public static List<RenderSubjectDescriptor> select(List<RenderSubjectDescriptor> catalog, String[] selection) {
        if (selection.length == 0) throw new IllegalArgumentException(USAGE);
        List<RenderSubjectDescriptor> matches = new ArrayList<>();
        String scope = selection[0].toLowerCase(java.util.Locale.ROOT);
        String[] operands = Arrays.copyOfRange(selection, 1, selection.length);
        switch (scope) {
            case "all" -> {
                if (operands.length != 0) throw new IllegalArgumentException(USAGE);
                matches.addAll(catalog);
            }
            case "mod" -> {
                if (operands.length != 1) throw new IllegalArgumentException(USAGE);
                for (RenderSubjectDescriptor subject : catalog) {
                    if (subject.modId.equalsIgnoreCase(operands[0])) matches.add(subject);
                }
            }
            case "id" -> {
                if (operands.length == 0) throw new IllegalArgumentException(USAGE);
                for (String requested : operands) {
                    RenderSubjectDescriptor found = null;
                    for (RenderSubjectDescriptor subject : catalog) {
                        if (subject.id.equalsIgnoreCase(requested)) found = subject;
                    }
                    if (found == null) throw new IllegalArgumentException("No subject with id '" + requested + "'");
                    matches.add(found);
                }
            }
            case "search" -> {
                if (operands.length == 0) throw new IllegalArgumentException(USAGE);
                String query = String.join(" ", operands);
                for (RenderSubjectDescriptor subject : catalog) {
                    if (SubjectSearch.matches(subject, query)) matches.add(subject);
                }
            }
            default -> throw new IllegalArgumentException(USAGE);
        }
        return matches;
    }
}
