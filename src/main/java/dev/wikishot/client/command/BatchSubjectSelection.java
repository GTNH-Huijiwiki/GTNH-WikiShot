package dev.wikishot.client.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import dev.wikishot.client.gui.contract.ExportFormat;
import dev.wikishot.client.gui.contract.RenderModule;
import dev.wikishot.client.gui.contract.RenderSubjectDescriptor;
import dev.wikishot.client.gui.contract.SubjectSearch;

/** The {@code <all|mod <modId>|id <subjectId...>|search <query...>>} tail shared by batch selections. */
public final class BatchSubjectSelection {

    private static final String USAGE = "Selection must be: all | mod <modId> | id <subjectId...> | search <query...>";

    private BatchSubjectSelection() {}

    /** The words {@code /wiki batch export} and an autorun job accept for what to write. */
    public static final String FORMAT_WORDS = "png|webp|json|png+json|webp+json";

    /** {@code both} is kept as the short form of {@code png+json}. */
    public static List<ExportFormat> formats(RenderModule module, String requested) {
        String word = requested.toLowerCase(java.util.Locale.ROOT);
        List<ExportFormat> formats = new ArrayList<>();
        for (String part : ("both".equals(word) ? "png+json" : word).split("\\+", -1)) {
            ExportFormat format = switch (part) {
                case "png" -> ExportFormat.PNG;
                case "webp" -> ExportFormat.WEBP;
                case "json" -> ExportFormat.LIGHTNING_SCENE;
                default -> throw new IllegalArgumentException("Format must be one of: " + FORMAT_WORDS);
            };
            if (!formats.contains(format)) formats.add(format);
        }
        if (formats.contains(ExportFormat.LIGHTNING_SCENE) && !module.supportsStructureExport()) {
            throw new IllegalArgumentException(
                "Module '" + module.descriptor().id + "' has no block structures to write as JSON");
        }
        return formats;
    }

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
