package dev.wikishot.client.export;

import java.io.File;

public final class ExportResult {

    public final boolean success;
    public final File output;
    public final String message;
    public final long elapsedNanos;
    final ExportFiles files;

    private ExportResult(ExportFiles files, String message, long elapsedNanos) {
        this.files = files;
        this.success = files != null;
        this.output = files == null ? null : files.main;
        this.message = message;
        this.elapsedNanos = elapsedNanos;
    }

    static ExportResult pictureSuccess(ExportFiles files, long elapsedNanos) {
        String kind = files.main.getName()
            .endsWith(".webp") ? "WebP: " : "PNG: ";
        return new ExportResult(files, kind + files.main.getAbsolutePath(), elapsedNanos);
    }

    static ExportResult structureSuccess(ExportFiles files, String summary, long elapsedNanos) {
        return new ExportResult(
            files,
            "Lightning scene (" + summary + "): " + files.main.getAbsolutePath(),
            elapsedNanos);
    }

    public static ExportResult failure(String message, long elapsedNanos) {
        return new ExportResult(null, "Export failed: " + message, elapsedNanos);
    }
}
