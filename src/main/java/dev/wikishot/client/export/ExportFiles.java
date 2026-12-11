package dev.wikishot.client.export;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Files produced by one export. A cache hit allocates a new name from the original, unnumbered stem. */
final class ExportFiles {

    final String requestedStem;
    final File main;
    final List<File> companions;
    /** False when a requested animation failed and a subsequent export should retry it. */
    final boolean complete;

    ExportFiles(String requestedStem, File main, List<File> companions) {
        this(requestedStem, main, companions, true);
    }

    private ExportFiles(String requestedStem, File main, List<File> companions, boolean complete) {
        this.requestedStem = requestedStem;
        this.main = main;
        this.companions = Collections.unmodifiableList(new ArrayList<>(companions));
        this.complete = complete;
    }

    static ExportFiles written(String requestedStem, File main, File companion) {
        return new ExportFiles(
            requestedStem,
            main,
            companion == null ? Collections.emptyList() : Collections.singletonList(companion));
    }

    static ExportFiles stillAfterAnimationFailure(String requestedStem, File main) {
        return new ExportFiles(requestedStem, main, Collections.emptyList(), false);
    }
}
