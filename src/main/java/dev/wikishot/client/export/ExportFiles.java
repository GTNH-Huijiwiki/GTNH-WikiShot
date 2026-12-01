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

    ExportFiles(String requestedStem, File main, List<File> companions) {
        this.requestedStem = requestedStem;
        this.main = main;
        this.companions = Collections.unmodifiableList(new ArrayList<>(companions));
    }

    static ExportFiles written(String requestedStem, File main, File companion) {
        return new ExportFiles(
            requestedStem,
            main,
            companion == null ? Collections.emptyList() : Collections.singletonList(companion));
    }
}
