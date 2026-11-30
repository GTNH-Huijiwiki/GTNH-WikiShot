package dev.wikishot.client.export;

import java.io.File;

public final class ExportResult {

    public final boolean success;
    public final File output;
    public final String message;
    public final long elapsedNanos;

    private ExportResult(boolean success, File output, String message, long elapsedNanos) {
        this.success = success;
        this.output = output;
        this.message = message;
        this.elapsedNanos = elapsedNanos;
    }

    static ExportResult success(File output, long elapsedNanos) {
        String kind = output.getName()
            .endsWith(".webp") ? "WebP: " : "PNG: ";
        return new ExportResult(true, output, kind + output.getAbsolutePath(), elapsedNanos);
    }

    static ExportResult structureSuccess(File output, String summary, long elapsedNanos) {
        return new ExportResult(
            true,
            output,
            "Lightning scene (" + summary + "): " + output.getAbsolutePath(),
            elapsedNanos);
    }

    public static ExportResult failure(String message, long elapsedNanos) {
        return new ExportResult(false, null, "Export failed: " + message, elapsedNanos);
    }
}
